// @vitest-environment jsdom
import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen, fireEvent, cleanup } from '@testing-library/react';
import { SimulationPropertiesPanel } from '../src/properties/SimulationPropertiesPanel';
import type { EditorComponent, SimRunSettings } from '../src/model/types';
import { LkComponentType, ControlComponentType } from '../src/model/constants';

describe('SimulationPropertiesPanel Component', () => {
  afterEach(() => {
    cleanup();
  });

  const dummyComponents: EditorComponent[] = [
    {
      type: LkComponentType.RESISTOR,
      family: 'LK',
      name: 'R.1',
      position: [10, 10],
      orientation: 502,
      parameters: { R: '10' },
      inputLabels: [],
      outputLabels: [],
    },
    {
      type: ControlComponentType.SCOPE,
      family: 'CONTROL',
      name: 'SCOPE.1',
      position: [20, 10],
      orientation: 503,
      parameters: { no_signals: '1' },
      inputLabels: ['in'],
      outputLabels: [],
    },
  ];

  it('renders simulation time and step inputs with defaults and triggers run', () => {
    const onRun = vi.fn();
    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.01, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={onRun}
      />,
    );

    expect(screen.getByText('Simulation Settings')).not.toBeNull();
    const runBtn = screen.getByRole('button', { name: /Run Simulation/i });
    expect(runBtn).not.toBeNull();

    // First click triggers circuit validation warnings
    fireEvent.click(runBtn);
    expect(screen.getByText(/Check before running:/i)).not.toBeNull();

    // Second click on 'Run Anyway' proceeds with simulation
    const runAnywayBtn = screen.getByRole('button', { name: /Run Anyway/i });
    fireEvent.click(runAnywayBtn);

    expect(onRun).toHaveBeenCalledWith(
      expect.objectContaining({
        simulationTime: 0.01,
        timeStep: 1e-6,
      }),
    );
  });

  it('displays error message when simulation fails', () => {
    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="FAILED"
        progress={0}
        errorMessage="Matrix singular in Newton-Raphson iteration"
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    expect(screen.getByText(/Matrix singular in Newton-Raphson iteration/i)).not.toBeNull();
  });

  it('provides pause, resume, and cancel buttons when running or paused', () => {
    const onPause = vi.fn();
    const onCancel = vi.fn();

    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="RUNNING"
        progress={0.45}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onPauseSimulation={onPause}
        onCancelSimulation={onCancel}
      />,
    );

    const pauseBtn = screen.getByRole('button', { name: /Pause/i });
    fireEvent.click(pauseBtn);
    expect(onPause).toHaveBeenCalledTimes(1);

    const cancelBtn = screen.getByRole('button', { name: /Cancel/i });
    fireEvent.click(cancelBtn);
    expect(onCancel).toHaveBeenCalledTimes(1);

    const onResume = vi.fn();
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="PAUSED"
        progress={0.45}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onResumeSimulation={onResume}
      />,
    );

    const resumeBtn = screen.getByRole('button', { name: /Resume/i });
    fireEvent.click(resumeBtn);
    expect(onResume).toHaveBeenCalledTimes(1);
  });

  it('switches display layout between overlay and stacked', () => {
    const onLayoutChange = vi.fn();

    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="COMPLETED"
        progress={1.0}
        components={dummyComponents}
        results={{ time: [0, 1], 'R.1:i': [0, 2] }}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={onLayoutChange}
        onRunSimulation={vi.fn()}
      />,
    );

    const stackedBtn = screen.getByRole('button', { name: /Stacked/i });
    fireEvent.click(stackedBtn);
    expect(onLayoutChange).toHaveBeenCalledWith('stacked');
  });

  it('switches selected scope and allows csv export', () => {
    const onSelectScope = vi.fn();
    const onExportCsv = vi.fn();

    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="COMPLETED"
        progress={1.0}
        components={dummyComponents}
        results={{ time: [0, 1], 'R.1:i': [0, 2] }}
        selectedScope="SCOPE.1"
        onSelectScope={onSelectScope}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onExportCsv={onExportCsv}
      />,
    );

    const exportBtn = screen.getByRole('button', { name: /Export CSV/i });
    fireEvent.click(exportBtn);
    expect(onExportCsv).toHaveBeenCalledTimes(1);
  });

  it('handles panel collapse button', () => {
    const onCollapse = vi.fn();
    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onCollapse={onCollapse}
      />,
    );

    const collapseBtn = screen.getByTitle(/Collapse simulation/i);
    fireEvent.click(collapseBtn);
    expect(onCollapse).toHaveBeenCalledTimes(1);
  });

  it('keeps user-edited settings when the defaults object changes identity', () => {
    // Regression: a server refresh re-creates the defaults object, which used
    // to re-sync the inputs and wipe the user's edits (e.g. after switching
    // workspace tabs or applying a script edit)
    const defaults = { duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] };
    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={defaults}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    const tEnd = screen.getByLabelText(/Duration \(tEnd\)/i) as HTMLInputElement;
    const dt = screen.getByLabelText(/Time Step \(dt\)/i) as HTMLInputElement;
    fireEvent.change(tEnd, { target: { value: '5m' } });
    fireEvent.change(dt, { target: { value: '500n' } });
    expect(tEnd.value).toBe('5m');
    expect(dt.value).toBe('500n');

    // New defaults object (same values, new identity as after a refresh)
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ ...defaults }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    expect((screen.getByLabelText(/Duration \(tEnd\)/i) as HTMLInputElement).value).toBe('5m');
    expect((screen.getByLabelText(/Time Step \(dt\)/i) as HTMLInputElement).value).toBe('500n');
  });

  it('reports edited settings upward and displays lifted settings', () => {
    const onSettingsChange = vi.fn();
    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={null}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    fireEvent.change(screen.getByLabelText(/Duration \(tEnd\)/i), { target: { value: '5m' } });
    expect(onSettingsChange).toHaveBeenCalledWith({
      tEnd: '5m',
      dt: expect.any(String),
      solver: 'backward-euler',
    });

    // Editor state applies the change: the lifted settings come back down
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={{ tEnd: '5m', dt: '500n', solver: 'trapezoidal' }}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    expect((screen.getByLabelText(/Duration \(tEnd\)/i) as HTMLInputElement).value).toBe('5m');
    expect((screen.getByLabelText(/Time Step \(dt\)/i) as HTMLInputElement).value).toBe('500n');
    expect((screen.getByLabelText(/Integration Method/i) as HTMLSelectElement).value).toBe('trapezoidal');
  });

  it('resets to new circuit defaults when switching circuits', () => {
    let currentSettings: SimRunSettings | null = null;
    const onSettingsChange = vi.fn((next: SimRunSettings) => {
      currentSettings = next;
    });

    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit-1"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={currentSettings}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    fireEvent.change(screen.getByLabelText(/Duration \(tEnd\)/i), { target: { value: '5m' } });
    expect(onSettingsChange).toHaveBeenCalled();

    // In useEditor, loading a new circuit calls resetSimulationState() -> setSimSettings(null)
    currentSettings = null;
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit-2"
        status={null}
        progress={0}
        defaults={{ duration: 0.1, timeStep: 5e-6, solverType: 'trapezoidal', signals: [] }}
        settings={currentSettings}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    expect((screen.getByLabelText(/Duration \(tEnd\)/i) as HTMLInputElement).value).toBe('0.1 s');
  });

  it('passes recordStartTime, clamped maxPoints, timeoutSeconds, and supports Continue controls', () => {
    const onRunSimulation = vi.fn();
    const onContinueSimulation = vi.fn();

    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="COMPLETED"
        progress={1}
        canContinue={true}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={onRunSimulation}
        onContinueSimulation={onContinueSimulation}
      />,
    );

    fireEvent.change(screen.getByLabelText(/Record From \(s\)/i), { target: { value: '2m' } });
    fireEvent.change(screen.getByLabelText(/Max Points/i), { target: { value: '10' } });
    fireEvent.change(screen.getByLabelText(/Timeout \(s\)/i), { target: { value: '300' } });
    fireEvent.click(screen.getByRole('button', { name: /Run Simulation/i }));
    fireEvent.click(screen.getByRole('button', { name: /Run Anyway/i }));

    expect(onRunSimulation).toHaveBeenCalledWith(
      expect.objectContaining({
        recordStartTime: 0.002,
        maxPoints: 100, // clamped from 10 to MIN_MAX_POINTS
        timeoutSeconds: 300,
      }),
    );

    const continueInput = screen.getByLabelText(/Additional continuation time/i) as HTMLInputElement;
    fireEvent.change(continueInput, { target: { value: '5m' } });
    fireEvent.click(screen.getByRole('button', { name: /Continue/i }));
    expect(onContinueSimulation).toHaveBeenCalledWith(0.005, 300);
  });

  it('shows timeout banner, Resume to target, and repeatable Continue on TIMED_OUT', () => {
    const onContinueSimulation = vi.fn();

    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="TIMED_OUT"
        progress={0.5}
        canContinue={true}
        simulatedTime={0.01}
        targetTime={0.02}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler', timeoutSeconds: '240' }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onContinueSimulation={onContinueSimulation}
      />,
    );

    expect(screen.getByTestId('sim-timeout-banner')).toBeTruthy();
    fireEvent.click(screen.getByTestId('insp-resume-timeout-btn'));
    expect(onContinueSimulation).toHaveBeenCalledWith(undefined, 240);

    fireEvent.click(screen.getByTestId('insp-continue-btn'));
    expect(onContinueSimulation).toHaveBeenCalledWith(0.02, 240);
  });

  it('hides Resume and Continue controls when canContinue is false or omitted', () => {
    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="TIMED_OUT"
        progress={0.5}
        canContinue={false}
        simulatedTime={0.01}
        targetTime={0.02}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onContinueSimulation={vi.fn()}
      />,
    );

    expect(screen.getByTestId('sim-timeout-banner')).toBeTruthy();
    expect(screen.queryByTestId('insp-resume-timeout-btn')).toBeNull();
    expect(screen.queryByTestId('insp-continue-btn')).toBeNull();

    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status="TIMED_OUT"
        progress={0.5}
        simulatedTime={0.01}
        targetTime={0.02}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
        onContinueSimulation={vi.fn()}
      />,
    );

    expect(screen.getByTestId('sim-timeout-banner')).toBeTruthy();
    expect(screen.queryByTestId('insp-resume-timeout-btn')).toBeNull();
    expect(screen.queryByTestId('insp-continue-btn')).toBeNull();
  });

  it('preserves optional settings when editing tEnd, dt, or solver', () => {
    const onSettingsChange = vi.fn();
    const initial: SimRunSettings = {
      tEnd: '20m',
      dt: '1u',
      solver: 'backward-euler',
      recordStartTime: '2m',
      maxPoints: '10000',
      timeoutSeconds: '240',
    };

    render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={initial}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    fireEvent.change(screen.getByLabelText(/Duration \(tEnd\)/i), { target: { value: '50m' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '50m',
      dt: '1u',
      solver: 'backward-euler',
      recordStartTime: '2m',
      maxPoints: '10000',
      timeoutSeconds: '240',
    });

    fireEvent.change(screen.getByLabelText(/Time Step \(dt\)/i), { target: { value: '500n' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '500n',
      solver: 'backward-euler',
      recordStartTime: '2m',
      maxPoints: '10000',
      timeoutSeconds: '240',
    });

    fireEvent.change(screen.getByLabelText(/Integration Method/i), { target: { value: 'trapezoidal' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '1u',
      solver: 'trapezoidal',
      recordStartTime: '2m',
      maxPoints: '10000',
      timeoutSeconds: '240',
    });
  });

  it('commits timeout, maxPoints, and recordStartTime edits and clears when deleted', () => {
    const onSettingsChange = vi.fn();
    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler', timeoutSeconds: '180' }}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    const timeoutInput = screen.getByLabelText(/Timeout \(s\)/i) as HTMLInputElement;
    expect(timeoutInput.value).toBe('180');

    fireEvent.change(timeoutInput, { target: { value: '300' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '1u',
      solver: 'backward-euler',
      timeoutSeconds: '300',
    });

    // Clearing via prop clears the input
    rerender(
      <SimulationPropertiesPanel
        circuitId="test-circuit"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        settings={{ tEnd: '20m', dt: '1u', solver: 'backward-euler' }}
        onSettingsChange={onSettingsChange}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );
    expect(timeoutInput.value).toBe('');

    // Clearing in input deletes the key from committed settings
    fireEvent.change(screen.getByLabelText(/Max Points/i), { target: { value: '5000' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '1u',
      solver: 'backward-euler',
      maxPoints: '5000',
    });
    fireEvent.change(screen.getByLabelText(/Max Points/i), { target: { value: '' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith({
      tEnd: '20m',
      dt: '1u',
      solver: 'backward-euler',
    });
  });

  it('clears local drafts when switching circuitId with unlifted settings', () => {
    const { rerender } = render(
      <SimulationPropertiesPanel
        circuitId="circuit-a"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    const recordStartInput = screen.getByLabelText(/Record From \(s\)/i) as HTMLInputElement;
    const maxPointsInput = screen.getByLabelText(/Max Points/i) as HTMLInputElement;
    const timeoutInput = screen.getByLabelText(/Timeout \(s\)/i) as HTMLInputElement;

    fireEvent.change(recordStartInput, { target: { value: '1m' } });
    fireEvent.change(maxPointsInput, { target: { value: '12345' } });
    fireEvent.change(timeoutInput, { target: { value: '99' } });

    expect(recordStartInput.value).toBe('1m');
    expect(maxPointsInput.value).toBe('12345');
    expect(timeoutInput.value).toBe('99');

    rerender(
      <SimulationPropertiesPanel
        circuitId="circuit-b"
        status={null}
        progress={0}
        defaults={{ duration: 0.02, timeStep: 1e-6, solverType: 'backward-euler', signals: [] }}
        components={dummyComponents}
        results={null}
        selectedScope="SCOPE.1"
        onSelectScope={vi.fn()}
        displayLayout="overlay"
        onDisplayLayoutChange={vi.fn()}
        onRunSimulation={vi.fn()}
      />,
    );

    expect(recordStartInput.value).toBe('');
    expect(maxPointsInput.value).toBe('');
    expect(timeoutInput.value).toBe('');
  });
});

