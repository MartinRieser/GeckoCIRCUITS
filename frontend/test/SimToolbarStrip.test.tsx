import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import { SimToolbarStrip } from '../src/simulation/SimToolbarStrip';
import { ControlComponentType, LkComponentType } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

function makeComp(overrides: Partial<EditorComponent>): EditorComponent {
  return {
    type: LkComponentType.RESISTOR,
    name: 'R.1',
    family: 'LK',
    position: [10, 10],
    orientation: 503,
    parameters: {},
    inputLabels: [],
    outputLabels: [],
    ...overrides,
  };
}

describe('SimToolbarStrip', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders compact Run button and timing chip, expanding popover with dt, t_end, solver, and step pill', () => {
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[makeComp({ name: 'U.1', type: LkComponentType.VOLTAGE_SOURCE })]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    const chip = screen.getByTestId('toolbar-timing-chip');
    expect(chip.textContent).toContain('20m · 1u · BE');
    expect(screen.getByRole('button', { name: /Run/i })).toBeTruthy();

    fireEvent.click(chip);
    expect((screen.getByTestId('toolbar-dt-input') as HTMLInputElement).value).toBe('1u');
    expect((screen.getByTestId('toolbar-tend-input') as HTMLInputElement).value).toBe('20m');
    expect((screen.getByTestId('toolbar-solver-select') as HTMLSelectElement).value).toBe(
      'backward-euler',
    );
    expect(screen.getByTestId('toolbar-steps-pill').textContent).toContain('20k steps ✓');
  });

  it('commits valid inline dt edits and flags invalid input until blur', () => {
    const onSettingsChange = vi.fn();
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByTestId('toolbar-timing-chip'));
    const dtInput = screen.getByTestId('toolbar-dt-input') as HTMLInputElement;
    fireEvent.change(dtInput, { target: { value: '500n' } });
    expect(onSettingsChange).toHaveBeenCalledWith({
      tEnd: '20m',
      dt: '500n',
      solver: 'backward-euler',
    });

    onSettingsChange.mockClear();
    fireEvent.change(dtInput, { target: { value: 'invalid' } });
    expect(dtInput.className).toContain('invalid');
    expect(onSettingsChange).not.toHaveBeenCalled();

    fireEvent.blur(dtInput);
    expect(dtInput.value).toBe('1u');
  });

  it('auto-calculates time step (dt) from circuit switching frequency', () => {
    const onSettingsChange = vi.fn();
    const onStatusMessage = vi.fn();
    const pwmSource = makeComp({
      name: 'SIGNAL.1',
      type: ControlComponentType.SIGNAL_SOURCE,
      family: 'CONTROL',
      parameters: { param0: 403, param2: 100_000 }, // 100 kHz
    });

    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '10u', solver: 'backward-euler' }}
        components={[pwmSource]}
        onSettingsChange={onSettingsChange}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
        onStatusMessage={onStatusMessage}
      />,
    );

    // 10 us at 100 kHz is 1 step/period -> warning reflected directly on timing chip
    const chip = screen.getByTestId('toolbar-timing-chip');
    expect(chip.className).toContain('warn');
    expect(chip.querySelector('.sim-timing-warn')).not.toBeNull();

    fireEvent.click(chip);
    expect(screen.getByTestId('toolbar-steps-pill').className).toContain('warn');

    fireEvent.click(screen.getByTestId('toolbar-auto-dt-btn'));
    expect(onSettingsChange).toHaveBeenCalled();
    const updated = onSettingsChange.mock.calls[0][0];
    expect(updated.dt).toBe('50n');
    expect(onStatusMessage).toHaveBeenCalled();
  });

  it('applies dt/t_end presets, Auto-dt from dropdown, and solver changes', () => {
    const onSettingsChange = vi.fn();
    const onStatusMessage = vi.fn();
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
        onStatusMessage={onStatusMessage}
      />,
    );

    fireEvent.click(screen.getByTestId('toolbar-timing-chip'));

    fireEvent.change(screen.getByTestId('toolbar-dt-presets'), { target: { value: '100n' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '100n',
      solver: 'backward-euler',
    });

    fireEvent.change(screen.getByTestId('toolbar-tend-presets'), { target: { value: '50m' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '50m',
      dt: '1u',
      solver: 'backward-euler',
    });

    onSettingsChange.mockClear();
    fireEvent.change(screen.getByTestId('toolbar-dt-presets'), { target: { value: '__auto__' } });
    expect(onSettingsChange).toHaveBeenCalledTimes(1);
    expect(onStatusMessage).toHaveBeenCalled();

    fireEvent.change(screen.getByTestId('toolbar-solver-select'), {
      target: { value: 'trapezoidal' },
    });
    expect(onSettingsChange).toHaveBeenLastCalledWith(
      expect.objectContaining({ solver: 'trapezoidal' }),
    );
  });

  it('renders progress, pause, and cancel controls while simulation is running', () => {
    const onPause = vi.fn();
    const onCancel = vi.fn();
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={true}
        status="RUNNING"
        progress={0.42}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={onPause}
        onResume={vi.fn()}
        onCancel={onCancel}
        onOpenConfigModal={vi.fn()}
      />,
    );

    expect(screen.getByText('42%')).toBeTruthy();
    fireEvent.click(screen.getByTitle('Pause Simulation'));
    expect(onPause).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByTitle('Cancel Simulation'));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it('closes timing popover on Escape or outside mousedown, but keeps open on inside mousedown', () => {
    render(
      <div>
        <div data-testid="outside-area">Outside</div>
        <SimToolbarStrip
          circuitId="ckt-1"
          isRunning={false}
          status={null}
          progress={0}
          settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
          components={[]}
          onSettingsChange={vi.fn()}
          onQuickRun={vi.fn()}
          onPause={vi.fn()}
          onResume={vi.fn()}
          onCancel={vi.fn()}
          onOpenConfigModal={vi.fn()}
        />
      </div>,
    );

    const chip = screen.getByTestId('toolbar-timing-chip');
    fireEvent.click(chip);
    expect(screen.getByTestId('toolbar-timing-popover')).toBeTruthy();

    // Inside click keeps popover open
    fireEvent.mouseDown(screen.getByTestId('toolbar-dt-input'));
    expect(screen.getByTestId('toolbar-timing-popover')).toBeTruthy();

    // Outside click dismisses popover
    fireEvent.mouseDown(screen.getByTestId('outside-area'));
    expect(screen.queryByTestId('toolbar-timing-popover')).toBeNull();

    // Re-open and dismiss with Escape
    fireEvent.click(chip);
    expect(screen.getByTestId('toolbar-timing-popover')).toBeTruthy();
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByTestId('toolbar-timing-popover')).toBeNull();
  });

  it('handles t_end validation, dt > t_end error state, heavy step count warning, and Enter quick run', () => {
    const onSettingsChange = vi.fn();
    const onQuickRun = vi.fn();
    const onOpenConfigModal = vi.fn();

    const { rerender } = render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={onQuickRun}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={onOpenConfigModal}
      />,
    );

    fireEvent.click(screen.getByTestId('toolbar-timing-chip'));

    // Valid t_end change & Enter runs simulation
    const tEndInput = screen.getByTestId('toolbar-tend-input') as HTMLInputElement;
    fireEvent.change(tEndInput, { target: { value: '10m' } });
    expect(onSettingsChange).toHaveBeenCalledWith({
      tEnd: '10m',
      dt: '1u',
      solver: 'backward-euler',
    });
    fireEvent.keyDown(tEndInput, { key: 'Enter' });
    expect(onQuickRun).toHaveBeenCalledTimes(1);

    // Invalid t_end flags error, ignores Enter, and restores on blur
    onQuickRun.mockClear();
    fireEvent.change(tEndInput, { target: { value: 'bad' } });
    expect(tEndInput.className).toContain('invalid');
    expect(screen.getByTestId('toolbar-timing-chip').className).toContain('error');
    expect(screen.getByTestId('toolbar-steps-pill').textContent).toBe('Invalid');
    fireEvent.keyDown(tEndInput, { key: 'Enter' });
    expect(onQuickRun).not.toHaveBeenCalled();
    fireEvent.blur(tEndInput);
    expect(tEndInput.value).toBe('20m');

    // dt > t_end error state
    rerender(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '1u', dt: '10u', solver: 'trapezoidal' }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={onQuickRun}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={onOpenConfigModal}
      />,
    );
    expect(screen.getByTestId('toolbar-timing-chip').textContent).toContain('1u · 10u · Trap');
    expect(screen.getByTestId('toolbar-timing-chip').className).toContain('error');
    expect(screen.getByTestId('toolbar-steps-pill').textContent).toBe('dt > t_end');

    // Heavy step count (>= 10M steps) shows M steps warning
    rerender(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '1', dt: '50n', solver: 'gear-shichman' }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={onQuickRun}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={onOpenConfigModal}
      />,
    );
    expect(screen.getByTestId('toolbar-timing-chip').textContent).toContain('1 · 50n · Gear');
    expect(screen.getByTestId('toolbar-timing-chip').className).toContain('warn');
    expect(screen.getByTestId('toolbar-steps-pill').textContent).toContain('20M steps ⚠');

    // Clicking steps pill closes popover and opens full config modal
    fireEvent.click(screen.getByTestId('toolbar-steps-pill'));
    expect(onOpenConfigModal).toHaveBeenCalledTimes(1);
    expect(screen.queryByTestId('toolbar-timing-popover')).toBeNull();

    // Clicking "Full Simulation Setup…" link also opens config modal and closes popover
    fireEvent.click(screen.getByTestId('toolbar-timing-chip'));
    fireEvent.click(screen.getByTestId('toolbar-open-setup-btn'));
    expect(onOpenConfigModal).toHaveBeenCalledTimes(2);
    expect(screen.queryByTestId('toolbar-timing-popover')).toBeNull();
  });

  it('supports PAUSED resume/cancel controls and disables Run/timing chip when circuitId is null', () => {
    const onResume = vi.fn();
    const onCancel = vi.fn();
    const { rerender } = render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status="PAUSED"
        progress={0.75}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={onResume}
        onCancel={onCancel}
        onOpenConfigModal={vi.fn()}
      />,
    );

    expect(screen.getByText('75%')).toBeTruthy();
    fireEvent.click(screen.getByTitle('Resume Simulation'));
    expect(onResume).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByTitle('Cancel Simulation'));
    expect(onCancel).toHaveBeenCalledTimes(1);

    rerender(
      <SimToolbarStrip
        circuitId={null}
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={onResume}
        onCancel={onCancel}
        onOpenConfigModal={vi.fn()}
      />,
    );
    expect((screen.getByRole('button', { name: /Run/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByTestId('toolbar-timing-chip') as HTMLButtonElement).disabled).toBe(true);
  });

  it('closes timing popover and restores focus to timing chip on Escape', () => {
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status={null}
        progress={0}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    const chip = screen.getByTestId('toolbar-timing-chip');
    fireEvent.click(chip);
    expect(screen.getByTestId('toolbar-timing-popover')).toBeTruthy();

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByTestId('toolbar-timing-popover')).toBeNull();
    expect(document.activeElement).toBe(chip);
  });

  it('edits timeout in the timing popover and triggers +Continue when COMPLETED', () => {
    const onSettingsChange = vi.fn();
    const onContinue = vi.fn();

    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status="COMPLETED"
        progress={1}
        canContinue={true}
        settings={{
          tEnd: '20m',
          dt: '1u',
          solver: 'backward-euler',
          maxPoints: '200000',
          timeoutSeconds: '300',
        }}
        components={[]}
        onSettingsChange={onSettingsChange}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onContinue={onContinue}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByTestId('toolbar-continue-btn'));
    expect(onContinue).toHaveBeenCalledWith(0.02, 300);

    fireEvent.click(screen.getByTestId('toolbar-timing-chip'));
    const timeoutInput = screen.getByTestId('toolbar-timeout-input') as HTMLInputElement;
    expect(timeoutInput.value).toBe('300');
    fireEvent.change(timeoutInput, { target: { value: '600' } });
    expect(onSettingsChange).toHaveBeenCalledWith({
      tEnd: '20m',
      dt: '1u',
      solver: 'backward-euler',
      maxPoints: '200000',
      timeoutSeconds: '600',
    });
  });

  it('shows Resume and +Continue buttons when TIMED_OUT with remaining time', () => {
    const onContinue = vi.fn();

    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status="TIMED_OUT"
        progress={0.4}
        canContinue={true}
        simulatedTime={0.008}
        targetTime={0.02}
        settings={{
          tEnd: '20m',
          dt: '1u',
          solver: 'backward-euler',
          timeoutSeconds: '180',
        }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onContinue={onContinue}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    const resumeBtn = screen.getByTestId('toolbar-resume-timeout-btn');
    const continueBtn = screen.getByTestId('toolbar-continue-btn');
    expect(continueBtn.textContent).toContain('+20m');

    fireEvent.click(resumeBtn);
    expect(onContinue).toHaveBeenCalledWith(undefined, 180);

    fireEvent.click(continueBtn);
    expect(onContinue).toHaveBeenCalledWith(0.02, 180);
  });

  it('hides Resume and +Continue buttons when canContinue is false', () => {
    render(
      <SimToolbarStrip
        circuitId="ckt-1"
        isRunning={false}
        status="TIMED_OUT"
        progress={0.4}
        canContinue={false}
        simulatedTime={0.008}
        targetTime={0.02}
        settings={{
          tEnd: '20m',
          dt: '1u',
          solver: 'backward-euler',
        }}
        components={[]}
        onSettingsChange={vi.fn()}
        onQuickRun={vi.fn()}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onContinue={vi.fn()}
        onCancel={vi.fn()}
        onOpenConfigModal={vi.fn()}
      />,
    );

    expect(screen.queryByTestId('toolbar-resume-timeout-btn')).toBeNull();
    expect(screen.queryByTestId('toolbar-continue-btn')).toBeNull();
  });
});
