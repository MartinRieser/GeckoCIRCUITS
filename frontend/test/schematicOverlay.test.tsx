// @vitest-environment jsdom
import { useReducer } from 'react';
import { describe, expect, it, vi, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import {
  applySchematicOverlayCursor,
  computeSchematicOverlay,
  computeSchematicOverlayBase,
} from '../src/canvas/schematicOverlay';
import { Sheet, type SheetActions } from '../src/canvas/Sheet';
import { editorReducer, initialState } from '../src/model/store';
import type { EditorSnapshot } from '../src/model/types';

afterEach(cleanup);

const snapshot: EditorSnapshot = {
  circuitId: 'c1',
  modelVersion: 0,
  filename: 'buck.ipes',
  dpix: 16,
  worksheetSize: '600x600',
  components: [
    {
      type: 4,
      name: 'V_in',
      family: 'LK',
      position: [5, 10],
      orientation: 500,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    },
    {
      type: 1,
      name: 'R_load',
      family: 'LK',
      position: [15, 10],
      orientation: 500,
      parameters: { R: 10 },
      inputLabels: [],
      outputLabels: [],
    },
  ],
  connections: [
    {
      index: 0,
      type: 'LK',
      label: 'v_out',
      points: [
        [5, 8],
        [15, 8],
      ],
    },
  ],
};

const simResults: Record<string, number[]> = {
  time: [0, 1e-3, 2e-3],
  'V(v_out)': [10, 10, 10],
  'V(V_in)': [20, 20, 20],
  'I(V_in)': [1, 1, 1],
  'I(R_load)': [1, 1, 1],
};

describe('Post-Simulation Schematic Readout Overlay & Energy View', () => {
  it('computes net voltages, resistor power, and energy ledger efficiency', () => {
    const data = computeSchematicOverlay(snapshot.components, snapshot.connections ?? [], simResults, 1);
    expect(data.netReadouts.get('v_out')?.instantV).toBeCloseTo(10, 6);
    expect(data.componentReadouts.get('R_load')?.powerAvgW).toBeCloseTo(10, 6);
    expect(data.energyLedger.totalInputW).toBeCloseTo(20, 6);
    expect(data.energyLedger.totalOutputW).toBeCloseTo(10, 6);
    expect(data.energyLedger.efficiencyPct).toBeCloseTo(50, 4);
  });

  it('toggles readout overlay pills and Energy Ledger card on Sheet', () => {
    const actions: SheetActions = {
      placeGhost: vi.fn(),
      finishWire: vi.fn(),
      commitMove: vi.fn(),
    };
    function Harness() {
      const [state, dispatch] = useReducer(editorReducer, initialState, (init) =>
        editorReducer(init, { type: 'SNAPSHOT', snapshot }),
      );
      return <Sheet state={state} dispatch={dispatch} actions={actions} simResults={simResults} />;
    }

    const { container } = render(<Harness />);
    expect(screen.queryByTestId('schematic-readout-overlay')).toBeNull();
    expect(screen.queryByTestId('energy-ledger-card')).toBeNull();

    fireEvent.click(screen.getByTestId('canvas-toggle-readouts-btn'));
    expect(screen.getByTestId('schematic-readout-overlay').textContent).toContain('v_out: 10 V');

    fireEvent.click(screen.getByTestId('canvas-toggle-energy-btn'));
    expect(screen.getByTestId('energy-ledger-card').textContent).toContain('Energy & Power Ledger');
    expect(container.querySelectorAll('.energy-flow-band').length).toBeGreaterThanOrEqual(1);
  });

  it('isolates wirePowerW to connected nets, matches Ploss_/Tj_, excludes reactive L/C from losses, and supports O(1) cursor updates', () => {
    const multiSnap: EditorSnapshot = {
      circuitId: 'c2',
      modelVersion: 0,
      filename: 'multi.ipes',
      dpix: 16,
      worksheetSize: '600x600',
      components: [
        ...snapshot.components,
        {
          type: 2, // INDUCTOR
          name: 'L.1',
          family: 'LK',
          position: [25, 10],
          orientation: 500,
          parameters: { param0: 100e-6 },
          inputLabels: [],
          outputLabels: [],
        },
        {
          type: 10, // IGBT
          name: 'S.1',
          family: 'LK',
          position: [35, 10],
          orientation: 500,
          parameters: {},
          inputLabels: [],
          outputLabels: [],
        },
      ],
      connections: [
        {
          index: 0,
          type: 'LK',
          label: 'v_out',
          // Connects V_in/R_load area (y=8..10)
          points: [
            [5, 8],
            [15, 8],
          ],
        },
        {
          index: 1,
          type: 'LK',
          label: 'aux',
          // Separate disconnected net far from V_in/R_load/L.1/S.1
          points: [
            [50, 50],
            [55, 50],
          ],
        },
      ],
    };
    const multiResults: Record<string, number[]> = {
      time: [0, 1e-3, 2e-3],
      'V(v_out)': [10, 12, 14],
      'V(V_in)': [20, 20, 20],
      'I(V_in)': [1, 1, 1],
      'I(R_load)': [1, 1, 1],
      'V(L.1)': [5, 5, 5],
      'I(L.1)': [2, 2, 2],
      Ploss_S: [2, 2, 2],
      'Ploss_S.1': [3, 3, 3],
      'Tj_S.1': [55, 65, 75],
    };

    const base = computeSchematicOverlayBase(multiSnap.components, multiSnap.connections ?? [], multiResults);
    // Disconnected wire #1 must NOT inherit V_in's 20W power!
    expect(base.wirePowerW.get(1)).toBeUndefined();
    // S.1 uses Ploss_S.1 and Tj_S.1; L.1 is classified as 'reactive' and excluded from totalLossW
    expect(base.componentReadouts.get('S.1')?.powerAvgW).toBeCloseTo(3, 6);
    expect(base.energyLedger.entries.find((e) => e.name === 'L.1')?.kind).toBe('reactive');
    expect(base.energyLedger.totalLossW).toBeCloseTo(3, 6);

    const atZero = applySchematicOverlayCursor(base, 0);
    expect(atZero.netReadouts.get('v_out')?.instantV).toBeCloseTo(10, 6);
    expect(atZero.componentReadouts.get('S.1')?.tempC).toBeCloseTo(55, 6);

    const atOne = applySchematicOverlayCursor(base, 1);
    expect(atOne.netReadouts.get('v_out')?.instantV).toBeCloseTo(12, 6);
    expect(atOne.componentReadouts.get('S.1')?.tempC).toBeCloseTo(65, 6);
  });

  it('flags apparent efficiency > 100% as transient on overlay data and renders badge in Energy View', () => {
    const normalOverlay = computeSchematicOverlay(snapshot.components, snapshot.connections ?? [], simResults);
    expect(normalOverlay.energyLedger.isTransientEfficiency).toBe(false);

    const transientResults: Record<string, number[]> = {
      time: [0, 1e-3, 2e-3],
      'V(v_out)': [10, 10, 10],
      'V(V_in)': [10, 10, 10],
      'I(V_in)': [1, 1, 1], // 10 W input
      'V(R_load)': [10, 10, 10],
      'I(R_load)': [1.5, 1.5, 1.5], // 15 W output -> 150% transient
    };
    const transientOverlay = computeSchematicOverlay(
      snapshot.components,
      snapshot.connections ?? [],
      transientResults,
    );
    expect(transientOverlay.energyLedger.efficiencyPct).toBeCloseTo(150, 1);
    expect(transientOverlay.energyLedger.isTransientEfficiency).toBe(true);

    const actions: SheetActions = {
      placeGhost: vi.fn(),
      finishWire: vi.fn(),
      commitMove: vi.fn(),
      labelWire: vi.fn(),
      addSignalToScope: vi.fn(),
      removeSignalFromScope: vi.fn(),
      setSelectMode: vi.fn(),
    };
    function Harness() {
      const [state, dispatch] = useReducer(editorReducer, initialState, (init) =>
        editorReducer(init, { type: 'SNAPSHOT', snapshot }),
      );
      return <Sheet state={state} dispatch={dispatch} actions={actions} simResults={transientResults} />;
    }

    render(<Harness />);
    fireEvent.click(screen.getByTestId('canvas-toggle-energy-btn'));
    expect(screen.getByTestId('energy-transient-badge').textContent).toBe('transient');
  });

  it('classifies transformer/reluctance coil as reactive, magnetic core as magnetic, and sorts source/load first', () => {
    const components = [
      { name: 'D1', type: 6, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'D2', type: 6, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'TR1', type: 23, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'Lrel1', type: 25, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'LISN1', type: 13, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'OP1', type: 22, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'Rm1', type: 24, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'RmNL1', type: 52, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'MMF1', type: 26, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'R_load', type: 1, family: 'LK', position: [0, 0], orientation: 502, parameters: { param0: 10 }, inputLabels: [], outputLabels: [] },
      { name: 'U_grid', type: 4, family: 'LK', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
    ] as Parameters<typeof computeSchematicOverlay>[0];
    const results: Record<string, number[]> = {
      time: [0, 1e-3],
      'V(D1)': [1, 1], 'I(D1)': [1.5, 1.5],
      'V(D2)': [1, 1], 'I(D2)': [2.0, 2.0],
      'V(TR1)': [10, 10], 'I(TR1)': [5, 5],
      'V(Lrel1)': [5, 5], 'I(Lrel1)': [2, 2],
      'V(LISN1)': [0.2, 0.2], 'I(LISN1)': [3, 3],
      'V(OP1)': [5, 5], 'I(OP1)': [0.05, 0.05],
      'V(Rm1)': [10, 10], 'I(Rm1)': [0.01, 0.01],
      'V(RmNL1)': [12, 12], 'I(RmNL1)': [0.01, 0.01],
      'V(MMF1)': [22, 22], 'I(MMF1)': [0.01, 0.01],
      'I(R_load)': [3, 3], // 90 W load
      'V(U_grid)': [100, 100], 'I(U_grid)': [-1, -1], // 100 W source
    };

    const overlay = computeSchematicOverlay(components, [], results);
    const byName = new Map(overlay.energyLedger.entries.map((e) => [e.name, e.kind]));
    expect(byName.get('TR1')).toBe('reactive');
    expect(byName.get('Lrel1')).toBe('reactive');
    expect(byName.get('LISN1')).toBe('reactive');
    expect(byName.get('OP1')).toBe('auxiliary');
    expect(byName.get('Rm1')).toBe('magnetic');
    expect(byName.get('RmNL1')).toBe('magnetic');
    expect(byName.get('MMF1')).toBe('magnetic');
    // Losses include ONLY D1 (1.5 W) + D2 (2.0 W) = 3.5 W
    expect(overlay.energyLedger.totalLossW).toBeCloseTo(3.5, 6);
    // Source and load always appear at the very top
    expect(overlay.energyLedger.entries[0].name).toBe('U_grid');
    expect(overlay.energyLedger.entries[1].name).toBe('R_load');
    expect(overlay.energyLedger.entries[2].name).toBe('D2');
    expect(overlay.energyLedger.thermalChipCount).toBe(0);
    expect(overlay.energyLedger.thermalInjectedW).toBeNull();
  });

  it('aggregates coupled TH_PvCHIP heat power into the Energy View ledger', () => {
    const components = [
      { name: 'Pv.1', type: 41, family: 'THERM', position: [0, 0], orientation: 502, parameters: {}, inputLabels: [], outputLabels: [] },
      { name: 'Pv.2', type: 41, family: 'THERM', position: [0, 4], orientation: 502, parameters: { coupledComponent: 'D.1' }, inputLabels: [], outputLabels: [] },
      { name: 'Pv.3', type: 41, family: 'THERM', position: [0, 8], orientation: 502, parameters: { coupledComponent: 'M.1' }, inputLabels: [], outputLabels: [] },
    ] as Parameters<typeof computeSchematicOverlay>[0];
    const results: Record<string, number[]> = {
      time: [0, 1e-3],
      'I(Pv.1)': [3.5, 4.5],
      'Ploss_D.1': [2.0, 2.0],
      'P_loss_M.1': [1.5, 2.5],
    };
    const overlay = computeSchematicOverlay(components, [], results);
    expect(overlay.energyLedger.thermalChipCount).toBe(3);
    expect(overlay.energyLedger.thermalInjectedW).toBeCloseTo(8.0, 6);
  });
});
