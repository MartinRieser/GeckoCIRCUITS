// @vitest-environment jsdom
import { useReducer } from 'react';
import { describe, expect, it, vi, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { computeSchematicOverlay } from '../src/canvas/schematicOverlay';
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
});
