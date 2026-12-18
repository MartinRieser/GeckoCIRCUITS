// @vitest-environment jsdom
import { describe, expect, it, afterEach, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { suggestKeySignals } from '../src/simulation/probeSuggestions';
import { SignalListPanel } from '../src/simulation/SignalListPanel';
import { ScopeViewTab } from '../src/simulation/ScopeViewTab';
import type { EditorComponent, EditorWire, GraphRegister } from '../src/model/types';

afterEach(cleanup);

const comps: EditorComponent[] = [
  {
    type: 2,
    name: 'L1',
    family: 'LK',
    position: [10, 10],
    orientation: 0,
    parameters: {},
    inputLabels: [],
    outputLabels: [],
  },
  {
    type: 1003,
    name: 'SCOPE.1',
    family: 'SCOPE',
    position: [20, 10],
    orientation: 0,
    parameters: {},
    inputLabels: [],
    outputLabels: [],
  },
];

const wires: EditorWire[] = [
  { index: 0, type: 'LK', label: 'v_out', points: [[0, 0], [5, 0]] },
  { index: 1, type: 'LK', label: 'GND', points: [[0, 5], [5, 5]] },
  { index: 2, type: 'CONTROL', label: 'pwm_gate', points: [[6, 0], [8, 0]] },
];

describe('SignalListPanel & Smart Probe Suggestions', () => {
  it('prioritizes output voltages and inductor currents while skipping ground', () => {
    const suggestions = suggestKeySignals(
      comps,
      wires,
      {
        time: [0, 1e-3],
        'V(v_out)': [0, 12],
        'I(L1)': [0, 2.5],
        pwm_gate: [0, 1],
        'V(GND)': [0, 0],
      },
      3,
    );
    expect(suggestions[0]).toBe('V(v_out)');
    expect(suggestions).not.toContain('V(GND)');
    expect(suggestions.length).toBeLessThanOrEqual(3);
  });

  it('filters by domain and search query and toggles channel selection', () => {
    const onToggle = vi.fn();
    render(
      <SignalListPanel
        signalNames={['V(v_out)', 'I(L1)', 'pwm_gate']}
        activeChannels={['V(v_out)']}
        results={{
          time: [0, 1e-3],
          'V(v_out)': [0, 12.34],
          'I(L1)': [0, 3.21],
          pwm_gate: [0, 1],
        }}
        timeArray={[0, 1e-3]}
        hoverIndex={null}
        cursorIndex={null}
        colorOf={() => '#60a5fa'}
        onToggleChannel={onToggle}
      />,
    );

    expect(screen.getByText('All Signals (3)')).toBeTruthy();

    fireEvent.click(screen.getByTestId('signal-domain-I'));
    expect(screen.getByText('I(L1)')).toBeTruthy();
    expect(screen.queryByText('V(v_out)')).toBeNull();

    fireEvent.click(screen.getByTestId('signal-domain-all'));
    fireEvent.change(screen.getByTestId('signal-rail-search'), { target: { value: 'pwm' } });
    expect(screen.getByText('pwm_gate')).toBeTruthy();
    expect(screen.queryByText('I(L1)')).toBeNull();

    fireEvent.click(screen.getByTestId('signal-rail-row-pwm_gate'));
    expect(onToggle).toHaveBeenCalledWith('pwm_gate');
  });

  it('shows All Signals rail toggle and empty-scope Suggested Probes card in ScopeViewTab', () => {
    const emptyRegister: GraphRegister = {
      id: 'reg1',
      name: 'Osci 1',
      numGraphs: 1,
      signals: [],
      signalGraphs: {},
      hiddenSignals: [],
      yScaleMode: 'auto',
      cursorsEnabled: false,
    };
    const onUpdateGraphRegister = vi.fn();

    const { rerender } = render(
      <ScopeViewTab
        selectedScope="Osci 1"
        components={comps}
        wires={wires}
        displayLayout="overlay"
        graphRegister={emptyRegister}
        results={{
          time: [0, 1e-3, 2e-3],
          'V(v_out)': [0, 12, 12],
          'I(L1)': [0, 1.5, 2.0],
        }}
        onUpdateGraphRegister={onUpdateGraphRegister}
      />,
    );

    expect(screen.getByTestId('scope-suggested-probes')).toBeTruthy();
    // All Signals rail is also available when scope has zero assigned channels
    fireEvent.click(screen.getByTestId('scope-all-signals-btn'));
    expect(screen.getByTestId('scope-signal-rail')).toBeTruthy();
    fireEvent.click(screen.getByTestId('scope-all-signals-btn'));

    fireEvent.click(screen.getByTestId('scope-add-suggested-btn'));
    expect(onUpdateGraphRegister).toHaveBeenCalledWith({
      signals: expect.arrayContaining(['V(v_out)', 'I(L1)']),
    });

    // Ensure non-electrical control blocks are never suggested as electrical current probes
    const nonElecComps: EditorComponent[] = [
      ...comps,
      {
        type: 1,
        name: 'LOAD_CTRL',
        family: 'CONTROL',
        position: [30, 30],
        orientation: 0,
        parameters: {},
        inputLabels: ['in'],
        outputLabels: ['out'],
      },
    ];
    const suggestions = suggestKeySignals(nonElecComps, wires, null);
    expect(suggestions).not.toContain('I(LOAD_CTRL)');

    rerender(
      <ScopeViewTab
        selectedScope="Osci 1"
        components={comps}
        wires={wires}
        displayLayout="overlay"
        graphRegister={{
          ...emptyRegister,
          signals: ['V(v_out)'],
          signalGraphs: { 'V(v_out)': 1 },
        }}
        results={{
          time: [0, 1e-3, 2e-3],
          'V(v_out)': [0, 12, 12],
          'I(L1)': [0, 1.5, 2.0],
        }}
        onUpdateGraphRegister={onUpdateGraphRegister}
      />,
    );

    fireEvent.click(screen.getByTestId('scope-all-signals-btn'));
    expect(screen.getByTestId('scope-signal-rail')).toBeTruthy();
  });
});
