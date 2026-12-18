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
});
