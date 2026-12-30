/**
 * Simulation Properties & Settings Panel.
 * Rendered in the right sidebar (Inspector) when the Simulation workspace tab is active.
 * Houses all simulation controls, solver parameters, display layout options,
 * scope instrument selectors, and CSV export.
 */
import { useState, useEffect, useMemo } from 'react';
import type { EditorComponent, EditorWire, SimulationDefaults, SimulationStatus, SimRunSettings } from '../model/types';
import { validateCircuitForSimulation } from '../model/validation';
import {
  parseEngineeringValue,
  formatEngineeringValue,
} from '../model/componentSchema';
import { CircuitEnumInputsSection } from '../simulation/CircuitEnumInputsSection';
import { mapSimulationResults } from '../simulation/chartData';
import { findScopeBlocks } from '../simulation/scopes';
import {
  estimateStepCount,
  isHighStepCount,
  STEP_WARNING_THRESHOLD,
} from '../simulation/simSteps';
import { hasRemainingTargetTime } from '../simulation/simSettings';
import type { ScopeController } from '../simulation/useScopeController';
import { SIMULATION_DEFAULTS, type ScopeDisplayLayout } from '../model/constants';
import {
  IconChannels,
  IconClock,
  IconCursors,
  IconFft,
  IconFit,
  IconGrid1,
  IconGrid2,
  IconGrid3,
  IconInfo,
  IconLosses,
  IconMetrics,
  IconPause,
  IconPlay,
  IconScope,
  IconStacked,
  IconStop,
  IconWarning,
} from '../icons';

/**
 * Properties for the {@link SimulationPropertiesPanel} sidebar component.
 */
export interface SimulationPropertiesPanelProps {
  /** Identifier of the currently loaded circuit workspace, or null. */
  circuitId: string | null;
  /** Current simulation execution status (e.g. RUNNING, FINISHED, FAILED). */
  status: SimulationStatus | null;
  /** Simulation progress from 0.0 to 1.0. */
  progress: number;
  /** Engine simulation defaults (tend, dt, etc.). */
  defaults?: SimulationDefaults | null;
  /** User-edited run settings (lifted to the editor state so they survive tab
   *  switches and panel remounts); null when the user has not overridden the
   *  circuit defaults yet. */
  settings?: SimRunSettings | null;
  /** Called when the user edits duration, time step, or solver. */
  onSettingsChange?: (settings: SimRunSettings) => void;
  /** Error message if simulation failed. */
  errorMessage?: string | null;
  /** Circuit validation warnings produced before running. */
  engineWarnings?: string[];
  /** Schematic components. */
  components: EditorComponent[];
  /** Schematic wires. */
  wires?: EditorWire[];
  /** Simulation results time-series mapping, if available. */
  results: Record<string, number[]> | null;
  /** Currently selected scope block identifier. */
  selectedScope: string;
  /** Callback when user changes the active oscilloscope block. */
  onSelectScope: (scope: string) => void;
  /** Waveform chart display layout mode. */
  displayLayout: ScopeDisplayLayout;
  /** Callback to change waveform display layout mode. */
  onDisplayLayoutChange: (layout: ScopeDisplayLayout) => void;
  /** Optional oscilloscope controller instance. */
  scope?: ScopeController;
  /** Callback invoked to start simulation run with specified configuration parameters. */
  onRunSimulation: (config: {
    simulationTime: number;
    timeStep: number;
    solverType: string;
    backend?: string;
    maxPoints?: number;
    recordStartTime?: number;
    timeoutSeconds?: number;
  }) => void;
  /** Callback to pause simulation. */
  onPauseSimulation?: () => void;
  /** Callback to resume simulation. */
  onResumeSimulation?: () => void;
  /** Callback to continue a completed or timed-out simulation. Omit additionalTime on TIMED_OUT to resume to targetTime. */
  onContinueSimulation?: (additionalTime?: number, timeoutSeconds?: number) => void;
  /** True when the backend retained solver state and can resume or continue. */
  canContinue?: boolean;
  /** Last simulated time reached in seconds. */
  simulatedTime?: number | null;
  /** Target simulation end time in seconds. */
  targetTime?: number | null;
  /** Callback to cancel running simulation. */
  onCancelSimulation?: () => void;
  /** Callback to export results as CSV. */
  onExportCsv?: () => void;
  /** Callback to collapse the simulation panel. */
  onCollapse?: () => void;
  /** Optional callback to update component parameters (e.g. enum Constant modes). */
  onSetParameter?: (name: string, key: string, value: number | string) => void;
}

/**
 * Inspector panel for simulation configuration, solver selection, scope instrument switching,
 * time-step warnings, and run/pause/resume/cancel controls.
 */
export function SimulationPropertiesPanel({
  circuitId,
  status,
  progress,
  defaults,
  settings: liftedSettings,
  onSettingsChange,
  errorMessage,
  engineWarnings,
  components,
  wires,
  results,
  selectedScope,
  onSelectScope,
  displayLayout,
  onDisplayLayoutChange,
  scope,
  onRunSimulation,
  onPauseSimulation,
  onResumeSimulation,
  onContinueSimulation,
  canContinue,
  simulatedTime,
  targetTime,
  onCancelSimulation,
  onExportCsv,
  onCollapse,
  onSetParameter,
}: SimulationPropertiesPanelProps) {
  // User-edited run settings. When the settings are lifted to the editor
  // state (onSettingsChange provided), they survive tab switches and panel
  // remounts; otherwise they fall back to local component state. Editing
  // never re-syncs from `defaults` - the defaults only apply while the user
  // has not overridden them.
  const [localSettings, setLocalSettings] = useState<SimRunSettings | null>(null);
  const settings = liftedSettings !== undefined ? liftedSettings : localSettings;

  const effTEnd = settings?.tEnd
    ?? (defaults?.duration !== undefined ? formatEngineeringValue(defaults.duration, 's') : '20m');
  const effDt = settings?.dt
    ?? (defaults?.timeStep !== undefined ? formatEngineeringValue(defaults.timeStep, 's') : '1u');
  const effSolver = settings?.solver ?? defaults?.solverType ?? 'backward-euler';

  const commitSettings = (patch: Partial<SimRunSettings>) => {
    const next: SimRunSettings = {
      tEnd: effTEnd,
      dt: effDt,
      solver: effSolver,
      ...(settings?.recordStartTime ? { recordStartTime: settings.recordStartTime } : {}),
      ...(settings?.maxPoints ? { maxPoints: settings.maxPoints } : {}),
      ...(settings?.timeoutSeconds ? { timeoutSeconds: settings.timeoutSeconds } : {}),
      ...patch,
    };
    if (!next.recordStartTime?.trim()) delete next.recordStartTime;
    if (!next.maxPoints?.trim()) delete next.maxPoints;
    if (!next.timeoutSeconds?.trim()) delete next.timeoutSeconds;
    setLocalSettings(next);
    onSettingsChange?.(next);
  };

  const scopeBlocks = useMemo(() => findScopeBlocks(components), [components]);

  const { signalNames, timeArray, signalStats } = useMemo(
    () => mapSimulationResults(results),
    [results],
  );

  const isRunning = status === 'PENDING' || status === 'RUNNING';
  const isPaused = status === 'PAUSED';

  const tEndNum = parseEngineeringValue(effTEnd);
  const dtNum = parseEngineeringValue(effDt);
  const estSteps = estimateStepCount(tEndNum ?? 0.02, dtNum ?? 1e-6);
  const isHeavyRun = isHighStepCount(estSteps);

  // Pre-run validation: first click on "Run Simulation" surfaces likely circuit
  // mistakes (dangling wires, missing source, unsupported components); a second
  // click ("Run Anyway") starts the run regardless.
  const [pendingWarnings, setPendingWarnings] = useState<string[] | null>(null);
  const [maxPointsStr, setMaxPointsStr] = useState<string>(settings?.maxPoints ?? '');
  const [recordStartStr, setRecordStartStr] = useState<string>(settings?.recordStartTime ?? '');
  const [timeoutSecStr, setTimeoutSecStr] = useState<string>(settings?.timeoutSeconds ?? '');
  const [continueTimeStr, setContinueTimeStr] = useState<string>('');

  useEffect(() => {
    setTimeoutSecStr(settings?.timeoutSeconds ?? '');
  }, [settings?.timeoutSeconds]);

  useEffect(() => {
    setMaxPointsStr(settings?.maxPoints ?? '');
  }, [settings?.maxPoints]);

  useEffect(() => {
    setRecordStartStr(settings?.recordStartTime ?? '');
  }, [settings?.recordStartTime]);

  useEffect(() => {
    setPendingWarnings(null);
    setLocalSettings(null);
    setContinueTimeStr('');
    if (liftedSettings === undefined) {
      setTimeoutSecStr('');
      setMaxPointsStr('');
      setRecordStartStr('');
    }
  }, [circuitId]);

  const parsedMaxPoints = maxPointsStr.trim() ? Math.round(Number(maxPointsStr.trim())) : undefined;
  const parsedRecordStart = recordStartStr.trim() ? parseEngineeringValue(recordStartStr.trim()) : undefined;
  const parsedTimeoutSec = timeoutSecStr.trim() ? Math.round(Number(timeoutSecStr.trim())) : undefined;
  const effectiveTimeoutSec =
    parsedTimeoutSec && Number.isFinite(parsedTimeoutSec) && parsedTimeoutSec > 0
      ? parsedTimeoutSec
      : undefined;
  const parsedContinueTime = continueTimeStr.trim() ? parseEngineeringValue(continueTimeStr.trim()) : undefined;
  const effectiveContinueTime =
    parsedContinueTime !== undefined && parsedContinueTime !== null && Number.isFinite(parsedContinueTime) && parsedContinueTime > 0
      ? parsedContinueTime
      : (tEndNum !== null && !isNaN(tEndNum) && tEndNum > 0 ? tEndNum : 0.02);
  const isResumable =
    (status === 'COMPLETED' || status === 'TIMED_OUT') &&
    canContinue === true &&
    Boolean(onContinueSimulation);
  const hasRemainingToTarget = hasRemainingTargetTime(
    status,
    simulatedTime,
    targetTime,
    dtNum,
  );

  const handleRun = () => {
    const warnings = validateCircuitForSimulation(components, wires ?? []);
    if (warnings.length > 0 && pendingWarnings === null) {
      setPendingWarnings(warnings);
      return;
    }
    setPendingWarnings(null);
    const dur = tEndNum !== null && !isNaN(tEndNum) && tEndNum > 0 ? tEndNum : 0.02;
    const step = dtNum !== null && !isNaN(dtNum) && dtNum > 0 ? dtNum : 1e-6;
    onRunSimulation({
      simulationTime: dur,
      timeStep: step,
      solverType: effSolver,
      backend: 'headless',
      ...(parsedMaxPoints && Number.isFinite(parsedMaxPoints) && parsedMaxPoints > 0
        ? {
            maxPoints: Math.min(
              SIMULATION_DEFAULTS.MAX_MAX_POINTS,
              Math.max(SIMULATION_DEFAULTS.MIN_MAX_POINTS, parsedMaxPoints),
            ),
          }
        : {}),
      ...(parsedRecordStart !== undefined && parsedRecordStart !== null && Number.isFinite(parsedRecordStart) && parsedRecordStart >= 0
        ? { recordStartTime: parsedRecordStart }
        : {}),
      ...(parsedTimeoutSec && Number.isFinite(parsedTimeoutSec) && parsedTimeoutSec > 0
        ? { timeoutSeconds: parsedTimeoutSec }
        : {}),
    });
  };

  const handleExportCsv = () => {
    if (onExportCsv) {
      onExportCsv();
      return;
    }
    if (!results || !timeArray.length) return;
    const headers = ['time', ...signalNames];
    const rows = [headers.join(',')];

    for (let i = 0; i < timeArray.length; i++) {
      const row = [timeArray[i], ...signalNames.map((s) => results[s]?.[i] ?? 0)];
      rows.push(row.join(','));
    }

    const blob = new Blob([rows.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${selectedScope}_results_${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="properties-container sim-properties-panel">
      {/* Header */}
      <div className="properties-header-bar">
        <span className="properties-title">Simulation Settings</span>
        <div className="properties-header-actions" style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
          {status && (
            <span className={`sim-status-badge ${status.toLowerCase()}`}>
              {status}
            </span>
          )}
          {onCollapse && (
            <button
              type="button"
              className="action-icon-btn collapse-btn"
              onClick={onCollapse}
              title="Collapse simulation settings (Ctrl+I)"
            >
              ▶
            </button>
          )}
        </div>
      </div>

      <div className="properties-body">
        {/* Run Controls Box */}
        <div className="prop-section" style={{ marginBottom: 12 }}>
          <div className="sim-run-actions-vertical" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            {!isRunning && !isPaused && (
              <button
                type="button"
                className="sim-btn run"
                onClick={handleRun}
                disabled={!circuitId}
                style={{ width: '100%', justifyContent: 'center', padding: '9px 12px', fontSize: '13px' }}
                title="Run circuit simulation"
              >
                <IconPlay size={12} /> Run Simulation
              </button>
            )}

            {pendingWarnings && pendingWarnings.length > 0 && !isRunning && (
              <div className="sim-warnings" role="alert">
                <div className="sim-warnings-title">Check before running:</div>
                <ul>
                  {pendingWarnings.map((w) => (
                    <li key={w}>{w}</li>
                  ))}
                </ul>
                <button
                  type="button"
                  className="sim-btn run"
                  onClick={handleRun}
                  style={{ width: '100%', justifyContent: 'center', padding: '7px 12px', fontSize: '12px' }}
                  title="Ignore the warnings above and start the simulation"
                >
                  Run Anyway
                </button>
              </div>
            )}

            {status === 'TIMED_OUT' && (
              <div className="sim-timeout-banner" data-testid="sim-timeout-banner" role="status">
                <div className="sim-timeout-banner-text">
                  <IconWarning size={12} />{' '}
                  <span>
                    Timed out
                    {simulatedTime != null ? ` at ${formatEngineeringValue(simulatedTime, 's')}` : ''}
                    {targetTime != null ? ` of ${formatEngineeringValue(targetTime, 's')}` : ''}.
                    Solver state is preserved.
                  </span>
                </div>
                {isResumable && hasRemainingToTarget && onContinueSimulation && (
                  <button
                    type="button"
                    data-testid="insp-resume-timeout-btn"
                    className="sim-btn toolbar-resume-btn"
                    onClick={() => onContinueSimulation(undefined, effectiveTimeoutSec)}
                    style={{ width: '100%', justifyContent: 'center', marginTop: 6 }}
                    title={`Resume remaining simulation time up to ${formatEngineeringValue(targetTime!, 's')}`}
                  >
                    <IconPlay size={11} /> Resume to {formatEngineeringValue(targetTime!, 's')}
                  </button>
                )}
              </div>
            )}

            {isResumable && onContinueSimulation && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 4, marginTop: 6 }}>
                {simulatedTime != null && (
                  <div style={{ fontSize: '10px', color: 'var(--text-muted)' }}>
                    Simulated up to: <strong>{formatEngineeringValue(simulatedTime, 's')}</strong>
                  </div>
                )}
                <div style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                  <input
                    id="insp-continue-time"
                    aria-label="Additional continuation time in seconds"
                    className="prop-input"
                    value={continueTimeStr}
                    onChange={(e) => setContinueTimeStr(e.target.value)}
                    placeholder={effTEnd}
                    style={{ width: 78 }}
                    title="Additional duration to simulate (e.g. 50m, 0.2). Unlimited repeats."
                  />
                  <button
                    type="button"
                    data-testid="insp-continue-btn"
                    className="sim-btn resume"
                    onClick={() => onContinueSimulation(effectiveContinueTime, effectiveTimeoutSec)}
                    style={{ flex: 1, justifyContent: 'center' }}
                    title={`Continue simulation from retained state by +${formatEngineeringValue(effectiveContinueTime, 's')} (no limit on repeats)`}
                  >
                    <IconPlay size={11} /> Continue (+{formatEngineeringValue(effectiveContinueTime, 's')})
                  </button>
                </div>
              </div>
            )}

            {isRunning && (
              <div style={{ display: 'flex', gap: 6 }}>
                {onPauseSimulation && (
                  <button
                    type="button"
                    className="sim-btn pause"
                    onClick={onPauseSimulation}
                    style={{ flex: 1, justifyContent: 'center' }}
                    title="Pause simulation"
                  >
                    <IconPause size={12} /> Pause
                  </button>
                )}
                {onCancelSimulation && (
                  <button
                    type="button"
                    className="sim-btn cancel"
                    onClick={onCancelSimulation}
                    style={{ flex: 1, justifyContent: 'center' }}
                    title="Cancel simulation"
                  >
                    <IconStop size={11} /> Cancel
                  </button>
                )}
              </div>
            )}

            {isPaused && (
              <div style={{ display: 'flex', gap: 6 }}>
                {onResumeSimulation && (
                  <button
                    type="button"
                    className="sim-btn resume"
                    onClick={onResumeSimulation}
                    style={{ flex: 1, justifyContent: 'center' }}
                    title="Resume simulation"
                  >
                    <IconPlay size={12} /> Resume
                  </button>
                )}
                {onCancelSimulation && (
                  <button
                    type="button"
                    className="sim-btn cancel"
                    onClick={onCancelSimulation}
                    style={{ flex: 1, justifyContent: 'center' }}
                    title="Cancel simulation"
                  >
                    <IconStop size={11} /> Cancel
                  </button>
                )}
              </div>
            )}

            {isRunning && (
              <div className="sim-progress-track" style={{ marginTop: 4 }}>
                <div
                  className="sim-progress-bar"
                  style={{ width: `${Math.max(5, Math.min(100, progress * 100))}%` }}
                />
              </div>
            )}

            {errorMessage && (
              <div className="sim-error-banner" style={{ marginTop: 6, fontSize: '11px' }}>
                <span className="error-icon">✕</span>
                <span className="error-text">{errorMessage}</span>
              </div>
            )}

            {!isRunning && engineWarnings && engineWarnings.length > 0 && (
              <div className="sim-warnings" style={{ marginTop: 6 }}>
                <div style={{ fontWeight: 600, marginBottom: 4 }}>
                  <IconWarning size={12} /> Simulation ran, but:
                </div>
                <ul style={{ margin: '0 0 0 16px', padding: 0 }}>
                  {engineWarnings.map((w, i) => (
                    <li key={i} style={{ fontSize: '11px' }}>{w}</li>
                  ))}
                </ul>
              </div>
            )}
          </div>
        </div>

        {/* Circuit Mode Inputs (enum-configured Constant blocks) */}
        <CircuitEnumInputsSection
          components={components}
          onSetParameter={onSetParameter}
          idPrefix="insp-enum"
          testId="sim-panel-enum-inputs"
          title="Circuit Mode Inputs"
          sectionClassName="prop-section"
          titleClassName="prop-section-title"
          disabled={isRunning}
        />

        {/* Solver Parameters Section */}
        <div className="prop-section">
          <div className="prop-section-title">Solver Parameters</div>
          <div className="prop-fields-list">
            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-tend">
                Duration (tEnd)
              </label>
              <input
                id="insp-tend"
                type="text"
                className="prop-input"
                value={effTEnd}
                onChange={(e) => commitSettings({ tEnd: e.target.value })}
                placeholder="e.g. 20m, 0.05"
                disabled={isRunning}
              />
            </div>

            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-dt">
                Time Step (dt)
              </label>
              <input
                id="insp-dt"
                type="text"
                className="prop-input"
                value={effDt}
                onChange={(e) => commitSettings({ dt: e.target.value })}
                placeholder="e.g. 1u, 1e-6"
                disabled={isRunning}
              />
            </div>

            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-solver">
                Integration Method
              </label>
              <select
                id="insp-solver"
                className="prop-select"
                value={effSolver}
                onChange={(e) => commitSettings({ solver: e.target.value })}
                disabled={isRunning}
              >
                <option value="backward-euler">Backward Euler</option>
                <option value="trapezoidal">Trapezoidal</option>
                <option value="gear-shichman">Gear-Shichman</option>
              </select>
            </div>

            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-record-start">
                Record From (s)
              </label>
              <input
                id="insp-record-start"
                className="prop-input"
                value={recordStartStr}
                onChange={(e) => {
                  const val = e.target.value;
                  setRecordStartStr(val);
                  const trimmed = val.trim();
                  if (!trimmed) {
                    commitSettings({ recordStartTime: '' });
                  } else {
                    const parsed = parseEngineeringValue(trimmed);
                    if (parsed !== null && Number.isFinite(parsed) && parsed >= 0) {
                      commitSettings({ recordStartTime: trimmed });
                    }
                  }
                }}
                placeholder="0 (full run)"
                disabled={isRunning}
              />
            </div>

            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-max-points">
                Max Points
              </label>
              <input
                id="insp-max-points"
                className="prop-input"
                value={maxPointsStr}
                onChange={(e) => {
                  const val = e.target.value;
                  setMaxPointsStr(val);
                  const trimmed = val.trim();
                  if (!trimmed) {
                    commitSettings({ maxPoints: '' });
                  } else {
                    const parsed = Number(trimmed);
                    if (Number.isFinite(parsed) && parsed > 0) {
                      commitSettings({ maxPoints: trimmed });
                    }
                  }
                }}
                placeholder="50000 (100..2000000)"
                disabled={isRunning}
              />
            </div>

            <div className="prop-field">
              <label className="prop-label" htmlFor="insp-timeout-sec">
                Timeout (s)
              </label>
              <input
                id="insp-timeout-sec"
                className="prop-input"
                value={timeoutSecStr}
                onChange={(e) => {
                  const val = e.target.value;
                  setTimeoutSecStr(val);
                  const trimmed = val.trim();
                  if (!trimmed) {
                    commitSettings({ timeoutSeconds: '' });
                  } else {
                    const parsed = Number(trimmed);
                    if (Number.isFinite(parsed) && parsed > 0) {
                      commitSettings({ timeoutSeconds: trimmed });
                    }
                  }
                }}
                placeholder="120 (up to 3600)"
                disabled={isRunning}
              />
            </div>

            <div className="prop-field" style={{ marginTop: 4 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: '11px', color: 'var(--text-muted)' }}>
                <span>Estimated Steps:</span>
                <strong style={{ color: isHeavyRun ? 'var(--wire)' : 'var(--text)' }}>
                  {estSteps.toLocaleString()}
                </strong>
              </div>
              {isHeavyRun && (
                <div style={{ fontSize: '10px', color: 'var(--wire)', marginTop: 2 }}>
                  <IconWarning size={11} /> ≥ {STEP_WARNING_THRESHOLD.toLocaleString()} steps may take noticeable runtime depending on circuit complexity.
                </div>
              )}
            </div>
          </div>
        </div>

        {/* Display Layout Mode Section */}
        <div className="prop-section">
          <div className="prop-section-title">Display Layout</div>
          <div className="segmented-control scope-layout-grid-4">
            <button
              type="button"
              className={`segmented-btn scope-layout-btn ${displayLayout === 'overlay' ? 'active' : ''}`}
              onClick={() => onDisplayLayoutChange('overlay')}
              title="Overlay all channels on a single combined graph"
            >
              <IconGrid1 size={12} /> 1 Graph
            </button>
            <button
              type="button"
              className={`segmented-btn scope-layout-btn ${displayLayout === '2-graphs' ? 'active' : ''}`}
              onClick={() => onDisplayLayoutChange('2-graphs')}
              title="Split channels across 2 separate subplots"
            >
              <IconGrid2 size={12} /> 2 Graphs
            </button>
            <button
              type="button"
              className={`segmented-btn scope-layout-btn ${displayLayout === '3-graphs' ? 'active' : ''}`}
              onClick={() => onDisplayLayoutChange('3-graphs')}
              title="Split channels across 3 separate subplots"
            >
              <IconGrid3 size={12} /> 3 Graphs
            </button>
            <button
              type="button"
              className={`segmented-btn scope-layout-btn ${displayLayout === 'stacked' ? 'active' : ''}`}
              onClick={() => onDisplayLayoutChange('stacked')}
              title="Stack each channel in its own subplot lane"
            >
              <IconStacked size={12} /> Stacked
            </button>
          </div>
        </div>

        {/* Scope Selection & Instruments Section */}
        <div className="prop-section">
          <div className="prop-section-title">Scope Instrument</div>
          {/* Scope Dropdown */}
          <div style={{ marginBottom: 8 }}>
            <select
              id="insp-scope-select"
              className="prop-select"
              value={selectedScope}
              onChange={(e) => onSelectScope(e.target.value)}
              title="Select Scope instrument to view"
            >
              <option value="all">All Scopes & Signals ({signalNames.length})</option>
              {scopeBlocks.map((sb) => {
                const chCount = sb.inputLabels.filter(Boolean).length;
                const labels = sb.inputLabels.filter(Boolean).join(', ');
                return (
                  <option key={sb.name} value={sb.name}>
                    {sb.name} ({chCount} ch{labels ? `: ${labels}` : ''})
                  </option>
                );
              })}
            </select>
          </div>

          {/* Scope List Item Buttons */}
          <div className="prop-scopes-list">
            <button
              type="button"
              className={`scope-nav-item ${selectedScope === 'all' ? 'active' : ''}`}
              onClick={() => onSelectScope('all')}
            >
              <span><IconChannels size={12} /> All Scopes & Signals</span>
              <span className="workspace-tab-badge">{signalNames.length}</span>
            </button>

            {scopeBlocks.map((sb) => {
              const chCount = sb.inputLabels.filter(Boolean).length;
              const isSelected = selectedScope === sb.name;
              return (
                <button
                  key={sb.name}
                  type="button"
                  className={`scope-nav-item ${isSelected ? 'active' : ''}`}
                  onClick={() => onSelectScope(sb.name)}
                >
                  <span><IconScope size={12} /> {sb.name}</span>
                  <span className="workspace-tab-badge">{chCount} ch</span>
                </button>
              );
            })}
          </div>
        </div>

        {/* Oscilloscope Settings & Controls */}
        {scope && (
          <div className="prop-section sim-oszi-section" data-testid="sidebar-oszi-controls">
            <div className="prop-section-title">Oscilloscope Controls</div>

            {/* Horizontal / Timebase */}
            <div className="sim-sub-heading">Horizontal (Timebase)</div>
            <div className="sim-oszi-row">
              <span className="sim-oszi-badge" title="Time per major division">
                <IconClock size={12} /> <strong>{formatEngineeringValue(scope.timePerDiv, 's')}/div</strong>
              </span>
              <button
                type="button"
                className="sim-mini-btn"
                onClick={scope.fit}
                title="Fit Full Simulation Waveform"
              >
                <IconFit size={12} /> Fit
              </button>
            </div>

            <div className="sim-btn-row" style={{ marginTop: 6 }}>
              <div className="sim-btn-group-2">
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={() => scope.zoomAt(0.7, (scope.dataT0 + scope.dataT1) / 2)}
                  title="Zoom In Timebase (+)"
                >
                  Zoom +
                </button>
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={() => scope.zoomAt(1.4, (scope.dataT0 + scope.dataT1) / 2)}
                  title="Zoom Out Timebase (−)"
                >
                  Zoom −
                </button>
              </div>
              <div className="sim-btn-group-2">
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={() => scope.pan(-0.2)}
                  title="Pan Left (◀)"
                >
                  ◀ Pan
                </button>
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={() => scope.pan(0.2)}
                  title="Pan Right (▶)"
                >
                  Pan ▶
                </button>
              </div>
            </div>

            {/* Vertical & Channels */}
            <div className="sim-sub-heading" style={{ marginTop: 12 }}>Vertical (Scale & Channels)</div>
            <div style={{ display: 'flex', gap: 6, marginBottom: 6 }}>
              <button
                type="button"
                className={`sim-toggle-btn ${scope.yScaleMode === 'fixed' ? 'active' : ''}`}
                onClick={() => scope.setYScaleMode((prev) => (prev === 'fixed' ? 'auto' : 'fixed'))}
                title={scope.yScaleMode === 'fixed' ? 'Locked: Zooming time preserves voltage scale' : 'Auto: Rescales voltage to fit visible points'}
                style={{ flex: 1 }}
              >
                ↕ Scale: {scope.yScaleMode === 'fixed' ? 'Fixed' : 'Auto'}
              </button>
            </div>

            {/* Channel toggles */}
            <div className="sim-channels-list">
              {scope.scopeChannelNames.map((name) => {
                const color = scope.colorOf(name);
                const isHidden = !!scope.hiddenSignals[name];
                return (
                  <button
                    key={name}
                    type="button"
                    className={`sim-channel-badge ${isHidden ? 'hidden' : 'active'}`}
                    onClick={() => scope.toggleSignal(name)}
                    style={{
                      borderColor: color,
                      color: isHidden ? 'var(--text-dim)' : color,
                    }}
                    title={isHidden ? `Show ${name}` : `Hide ${name}`}
                  >
                    <span className="sim-ch-led" style={{ backgroundColor: color }} />
                    {name}
                  </button>
                );
              })}
            </div>

            <div className="sim-sub-heading" style={{ marginTop: 12 }}>Cursors & Measurement</div>
            <div style={{ display: 'flex', gap: 6, marginBottom: 6 }}>
              <button
                type="button"
                className={`sim-toggle-btn ${scope.cursorsEnabled ? 'active' : ''}`}
                onClick={() => {
                  if (scope.cursorsEnabled) {
                    scope.clearCursors();
                  } else {
                    scope.setCursorPreset();
                  }
                }}
                style={{ flex: 1 }}
              >
                <IconCursors size={12} /> Cursors: {scope.cursorsEnabled ? 'ON' : 'OFF'}
              </button>
            </div>

            {scope.cursorsEnabled && (
              <div className="sim-cursor-controls-box">
                <div style={{ display: 'flex', gap: 4, marginBottom: 8 }}>
                  <button
                    type="button"
                    className={`sim-mini-btn ${scope.activeCursor === 'A' ? 'active' : ''}`}
                    onClick={() => scope.setActiveCursor('A')}
                    style={{ flex: 1 }}
                    title="Select Cursor A"
                  >
                    [A]
                  </button>
                  <button
                    type="button"
                    className={`sim-mini-btn ${scope.activeCursor === 'B' ? 'active' : ''}`}
                    onClick={() => scope.setActiveCursor('B')}
                    style={{ flex: 1 }}
                    title="Select Cursor B"
                  >
                    [B]
                  </button>
                  <button
                    type="button"
                    className="sim-mini-btn"
                    onClick={scope.setCursorPreset}
                    title="Snap to 25% and 75% of waveform"
                  >
                    25/75%
                  </button>
                  <button
                    type="button"
                    className="sim-mini-btn"
                    onClick={scope.clearCursors}
                    title="Clear Cursors"
                  >
                    ✕
                  </button>
                </div>

                <div className="sim-hint-text">
                  <IconInfo size={12} /> Drag [A] / [B] handles on plot, or click plot to position active cursor.
                </div>

                {scope.cursorMeasurements && (
                  <div className="sim-cursor-card">
                    <div className="sim-cursor-time-grid">
                      <div className="sim-cursor-time-item">
                        <span className="sim-cursor-lbl">tA:</span>
                        <span className="sim-cursor-val">
                          {scope.cursorMeasurements.timeA !== null
                            ? formatEngineeringValue(scope.cursorMeasurements.timeA, 's')
                            : '—'}
                        </span>
                      </div>
                      <div className="sim-cursor-time-item">
                        <span className="sim-cursor-lbl">tB:</span>
                        <span className="sim-cursor-val">
                          {scope.cursorMeasurements.timeB !== null
                            ? formatEngineeringValue(scope.cursorMeasurements.timeB, 's')
                            : '—'}
                        </span>
                      </div>
                    </div>

                    {scope.cursorMeasurements.dt !== null && (
                      <div className="sim-cursor-delta-row">
                        <div>
                          <span className="sim-cursor-lbl">Δt: </span>
                          <strong className="sim-cursor-highlight">
                            {formatEngineeringValue(scope.cursorMeasurements.dt, 's')}
                          </strong>
                        </div>
                        <div>
                          <span className="sim-cursor-lbl">1/Δt: </span>
                          <strong className="sim-cursor-highlight">
                            {scope.cursorMeasurements.freq !== null
                              ? formatEngineeringValue(scope.cursorMeasurements.freq, 'Hz')
                              : '—'}
                          </strong>
                        </div>
                      </div>
                    )}

                    {scope.cursorMeasurements.channels.length > 0 && (
                      <div className="sim-cursor-table-wrap">
                        <table className="sim-cursor-table">
                          <thead>
                            <tr>
                              <th>Ch</th>
                              <th>A</th>
                              <th>B</th>
                              <th>Δ</th>
                            </tr>
                          </thead>
                          <tbody>
                            {scope.cursorMeasurements.channels.map((ch) => {
                              const isCurrent = ch.name.toLowerCase().startsWith('i');
                              const unit = isCurrent ? 'A' : 'V';
                              return (
                                <tr key={ch.name}>
                                  <td style={{ color: ch.color, fontWeight: 600 }}>
                                    <span
                                      className="sim-ch-led-mini"
                                      style={{ backgroundColor: ch.color }}
                                    />
                                    {ch.name}
                                  </td>
                                  <td>{ch.valA !== null ? formatEngineeringValue(ch.valA, unit) : '—'}</td>
                                  <td>{ch.valB !== null ? formatEngineeringValue(ch.valB, unit) : '—'}</td>
                                  <td className="sim-delta-col">
                                    {ch.delta !== null
                                      ? `${ch.delta >= 0 ? '+' : ''}${formatEngineeringValue(ch.delta, unit)}`
                                      : '—'}
                                  </td>
                                </tr>
                              );
                            })}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )}

            {/* Detailed Analysis Tools */}
            <div className="sim-sub-heading" style={{ marginTop: 12 }}>Detailed Analysis</div>
            <div className="sim-tools-row">
              <button
                type="button"
                className={`sim-mini-btn ${scope.drawerTab === 'metrics' ? 'active' : ''}`}
                onClick={() => scope.setDrawerTab((prev) => (prev === 'metrics' ? null : 'metrics'))}
                title="View detailed signal statistics table in bottom drawer"
              >
                <IconMetrics size={12} /> Statistics
              </button>
              <button
                type="button"
                className={`sim-mini-btn ${scope.drawerTab === 'fft' ? 'active' : ''}`}
                onClick={() => scope.setDrawerTab((prev) => (prev === 'fft' ? null : 'fft'))}
                title="FFT Harmonic Spectrum Analyzer in bottom drawer"
              >
                <IconFft size={12} /> FFT
              </button>
              <button
                type="button"
                className={`sim-mini-btn ${scope.drawerTab === 'losses' ? 'active' : ''}`}
                onClick={() => scope.setDrawerTab((prev) => (prev === 'losses' ? null : 'losses'))}
                title="Waveform Power (p = v · i) and Semiconductor Loss Analysis in bottom drawer"
              >
                <IconLosses size={12} /> Power & Losses
              </button>
            </div>
          </div>
        )}

        {/* Results & Export Summary */}
        {results && signalNames.length > 0 && (
          <div className="prop-section">
            <div className="prop-section-title">Signals & Export</div>
            <div style={{ fontSize: '11px', color: 'var(--text-muted)', marginBottom: 8 }}>
              {signalNames.length} signals recorded ({Object.keys(signalStats).length} computed)
            </div>
            <button
              type="button"
              className="sim-btn export"
              onClick={handleExportCsv}
              style={{ width: '100%', justifyContent: 'center' }}
              title="Export waveform data to CSV"
            >
              Export CSV File
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
