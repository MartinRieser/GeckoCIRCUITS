// @vitest-environment jsdom
import { describe, expect, it, afterEach } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ScopeViewTab } from '../src/simulation/ScopeViewTab';
import type { EditorComponent } from '../src/model/types';

afterEach(cleanup);

const comps: EditorComponent[] = [
  {
    type: 1003,
    name: 'SCOPE.1',
    family: 'SCOPE',
    position: [10, 10],
    orientation: 0,
    parameters: {},
    inputLabels: ['V_out', 'I_L'],
    outputLabels: [],
  },
];

const resultsRun1 = {
  time: [0, 1e-3, 2e-3, 3e-3],
  V_out: [0, 10, 20, 30],
  I_L: [1, 2, 3, 4],
};

const resultsRun2 = {
  time: [0, 1e-3, 2e-3, 3e-3],
  V_out: [0, 15, 25, 35],
  I_L: [2, 3, 4, 5],
};

describe('Scope Pin Reference & Waveform Math', () => {
  it('pins current simulation results as dashed reference traces across reruns', () => {
    const { container, rerender } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={comps}
        results={resultsRun1}
        displayLayout="overlay"
      />,
    );

    expect(container.querySelectorAll('.waveform-ref-trace').length).toBe(0);

    fireEvent.click(screen.getByTestId('scope-pin-ref-btn'));
    expect(screen.getByTestId('scope-pin-ref-btn').textContent).toContain('Clear Ref');
    expect(container.querySelectorAll('.waveform-ref-trace').length).toBe(2);

    // Rerun with updated results: reference ghost stays pinned
    rerender(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={comps}
        results={resultsRun2}
        displayLayout="overlay"
      />,
    );
    expect(container.querySelectorAll('.waveform-ref-trace').length).toBe(2);

    // Clear reference
    fireEvent.click(screen.getByTestId('scope-pin-ref-btn'));
    expect(container.querySelectorAll('.waveform-ref-trace').length).toBe(0);
  });

  it('adds and removes waveform math channels via the fx Math bar', () => {
    const { container } = render(
      <ScopeViewTab
        selectedScope="SCOPE.1"
        components={comps}
        results={resultsRun1}
        displayLayout="overlay"
      />,
    );

    fireEvent.click(screen.getByTestId('scope-math-toggle-btn'));
    expect(screen.getByTestId('scope-math-bar')).toBeTruthy();

    // Verify reference badge pill renders while pinned, wait - check before or via math test
    fireEvent.change(screen.getByLabelText('Math channel name'), { target: { value: 'P_out' } });
    fireEvent.change(screen.getByLabelText('Math expression'), { target: { value: 'V_out * I_L' } });
    fireEvent.click(screen.getByTestId('scope-math-add-btn'));

    expect(container.querySelector('.dso-screen-osd')?.textContent).toContain('P_out');
    expect(container.querySelector('.dso-quick-measure-bar')?.textContent).toContain('P_out');

    // Inline edit existing math channel
    fireEvent.click(screen.getByLabelText('Edit math channel P_out'));
    fireEvent.change(screen.getByLabelText('Math expression'), { target: { value: 'V_out + I_L' } });
    fireEvent.click(screen.getByTestId('scope-math-add-btn'));
    expect(container.textContent).toContain('= V_out + I_L');

    // Reject reserved name 'time' and signal collision 'V_out'
    fireEvent.change(screen.getByLabelText('Math channel name'), { target: { value: 'time' } });
    fireEvent.change(screen.getByLabelText('Math expression'), { target: { value: '1' } });
    fireEvent.click(screen.getByTestId('scope-math-add-btn'));
    expect(container.textContent).toContain('Cannot name a math channel "time"');

    fireEvent.change(screen.getByLabelText('Math channel name'), { target: { value: 'V_out' } });
    fireEvent.change(screen.getByLabelText('Math expression'), { target: { value: '1' } });
    fireEvent.click(screen.getByTestId('scope-math-add-btn'));
    expect(container.textContent).toContain('collides with an existing signal');

    // Pin reference trace again and assert reference badge pill renders
    fireEvent.click(screen.getByTestId('scope-pin-ref-btn'));
    expect(screen.getByTestId('scope-ref-pill').textContent).toContain('Ref:');

    // Remove math channel
    fireEvent.click(screen.getByLabelText('Remove math channel P_out'));
    expect(container.querySelector('.dso-screen-osd')?.textContent).not.toContain('P_out');
  });
});
