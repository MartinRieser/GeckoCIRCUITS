/**
 * Structured Properties Inspector: component header with live symbol preview,
 * semantic engineering parameters with SI prefix notation (10k, 4.7u, 100n, 1M),
 * unit badges, terminal net label manager, and quick actions (Rotate, Delete, Duplicate).
 */
import { useCallback, useEffect, useState, useMemo, useRef } from 'react';
import type { EditorComponent, EditorWire, SimulationStatus } from '../model/types';
import type { ScriptDebugSnapshot, ScriptDebugState } from '../api/client';
import {
  buildScriptWatchRows,
  clampInputTerminalCount,
  clampOutputTerminalCount,
  isDebugPausedAnywhere,
  resolveScriptPauseSnapshot,
  resolveScriptWatchSnapshot,
  useScriptBlockEditorState,
} from './scriptBlockShared';
import { ScriptCodeEditor } from './ScriptCodeEditor';
import { ControlBlockPinsEditor } from './ControlBlockPinsEditor';
import { FemFluxMapModal } from './FemFluxMapModal';
import {
  canUseNativeLibraryDialog,
  openNativeLibraryNative,
  resolveNativeLibraryPath,
  type OpenFilePayload,
} from '../desktop';
import { NativeCHeaderModal } from './NativeCHeaderModal';
import { ConstantBlockEditor } from './ConstantBlockEditor';
import { isConstantBlock } from '../model/constantEnum';
import {
  BLOCK_CONFIG_PARAM_KEY,
  isCodeBlockComponent,
  parseControlBlockConfig,
  resolvePortNames,
  serializeControlBlockConfig,
  type ControlBlockConfig,
} from '../model/controlBlockConfig';
import {
  CTRL_TYPE,
  getComponentMeta,
  resolveComponentPinCounts,
  parseEngineeringValue,
  formatEngineeringValue,
  isGateDriver,
  isSwitchComponent,
  isAmmeterComponent,
  isVoltmeterComponent,
  isMutualCoupler,
  isCoupledInductor,
  getMutualCouplingUids,
  getCoupledComponentName,
  extractAvailableSignals,
  isParameterVisible,
  resolveParameterDef,
  isTextboxComponent,
  isReluctanceCoil,
  isNonlinearReluctance,
  isLisnComponent,
  isOpAmpComponent,
  isThermalLossChip,
  isThermalModule,
  isCircuitPowerComponent,
  supportsComponentBypass,
  type ParameterDef,
} from '../model/componentSchema';
import type { GraphRegister } from '../model/types';
import { isScopeComponent } from '../simulation/scopes';
import { CHANNEL_TRACE_COLORS, CHANNEL_TRACE_COLORS_LIGHT } from '../simulation/traceColors';
import { terminalPositions } from '../model/geometry';
import { SymbolPreview } from '../canvas/symbols';
import { computeCurrentDirectionHint } from '../canvas/sheetGuides';
import { LkComponentType, SENTINEL_UNSET } from '../model/constants';
import { stepEngineeringValue, type StepMode } from './valueStep';
import { groupComponentParameters } from './paramGroups';

// Same palette the scope view uses for its traces, so a channel's badge
// color matches its waveform color everywhere.
const CHANNEL_COLORS_DARK = CHANNEL_TRACE_COLORS;

/**
 * Script debug session state and actions shared with the script block editor:
 * breakpoints per block, the paused-at-breakpoint snapshot, and the polled
 * watch state of the active run. Optional; the editor hides its debug UI
 * when absent.
 */
export interface ScriptDebugPanelState {
  /** Current simulation status (null when no run was started yet). */
  status: SimulationStatus | null;
  /** Breakpoint source lines per script block (component) name. */
  breakpoints: Record<string, number[]>;
  /** Snapshot of the current breakpoint pause (SSE), or null. */
  debugPause: ScriptDebugSnapshot | null;
  /** Polled script debug/watch state of the active run, or null. */
  debugState: ScriptDebugState | null;
  /** Toggles a breakpoint line of a script block. */
  onToggleBreakpoint: (blockName: string, line: number) => void;
  /** Continues the paused run to the next breakpoint. */
  onDebugResume: () => void;
  /** Executes one statement of the paused block, then pauses again. */
  onDebugStep: () => void;
}

/**
 * Properties for the {@link PropertiesPanel} inspector sidebar.
 */
export interface PropertiesPanelProps {
  /** The currently selected schematic component, or null if none selected. */
  component: EditorComponent | null;
  /** Complete list of schematic components for coupling and signal reference resolution. */
  allComponents?: EditorComponent[];
  /** Schematic wires for signal extraction. */
  wires?: EditorWire[];
  /** Script debug session state; omit to hide the script debugging UI. */
  scriptDebug?: ScriptDebugPanelState;
  /** Active project graph registers for scope waveform probing. */
  graphRegisters?: GraphRegister[];
  /** Optional ID of the currently active graph register. */
  activeGraphRegisterId?: string;
  /** Callback to update a graph register. */
  onUpdateGraphRegister?: (id: string, patch: Partial<GraphRegister>) => void;
  /** Callback to add a new graph register if none exists. */
  onAddGraphRegister?: (initial?: Partial<GraphRegister>) => void;
  /** Callback to rename a component. */
  onRename: (name: string, newName: string) => void;
  /** Callback to set or update a component parameter value. */
  onSetParameter: (name: string, key: string, value: number | string) => void;
  /** Callback to update a terminal net label. */
  onSetLabel: (component: string, side: 'x' | 'y', indexOrLabel: number | string, maybeLabel?: string) => void;
  /** Callback to remove a terminal label entirely, shrinking the label array (scope channels). */
  onRemoveLabel?: (component: string, side: 'x' | 'y', index: number) => void;
  /** Callback to select a coupled or referenced component. */
  onSelectComponent?: (name: string) => void;
  /** Callback to rotate the currently selected component. */
  onRotate?: (name: string) => void;
  /** Callback to delete the currently selected component. */
  onDelete?: (name: string) => void;
  /** Callback to switch to the Oscilloscope view tab for a specific scope block. */
  onOpenScopeTab?: (scopeName: string) => void;
  /** Callback to collapse the properties panel. */
  onCollapse?: () => void;
  /** Callback to attach/upload a NativeC shared library file (.dll/.so/.dylib). */
  onAttachNativeLibrary?: (
    componentName: string,
    file: File | OpenFilePayload,
  ) => boolean | void | Promise<boolean | void>;
  /** Full disk path of the open `.ipes` circuit (desktop mode). */
  circuitFilePath?: string | null;
  /** Active UI theme; picks the light-calibrated channel badge palette. */
  theme?: 'dark' | 'light';
  /** Monotonic counter requesting focus/selection of the Component Identifier field. */
  focusNameSeq?: number;
  /** Active bypass state ('open' | 'short') for the selected component, if bypassed. */
  bypassMode?: 'open' | 'short' | null;
  /** Callback to set or clear bypass state for a component. */
  onSetBypass?: (name: string, mode: 'open' | 'short' | null) => void;
}

/**
 * Structured Properties Inspector panel for viewing and editing schematic component parameters,
 * terminal labels, switch coupling, probe bindings, and engineering notations.
 */
export function PropertiesPanel({
  component,
  allComponents,
  wires,
  scriptDebug,
  graphRegisters,
  activeGraphRegisterId,
  onUpdateGraphRegister,
  onAddGraphRegister,
  onRename,
  onSetParameter,
  onSetLabel,
  onRemoveLabel,
  onSelectComponent,
  onRotate,
  onDelete,
  onOpenScopeTab,
  onCollapse,
  onAttachNativeLibrary,
  circuitFilePath,
  theme = 'dark',
  focusNameSeq,
  bypassMode = null,
  onSetBypass,
}: PropertiesPanelProps) {
  const CHANNEL_COLORS = theme === 'light' ? CHANNEL_TRACE_COLORS_LIGHT : CHANNEL_COLORS_DARK;
  const [name, setName] = useState('');
  const nameInputRef = useRef<HTMLInputElement>(null);
  const [collapsedGroups, setCollapsedGroups] = useState<Record<string, boolean>>({});

  useEffect(() => {
    setName(component?.name ?? '');
  }, [component?.name]);
  const [femModalOpen, setFemModalOpen] = useState(false);

  useEffect(() => {
    if (!focusNameSeq) return;
    const timer = window.setTimeout(() => {
      nameInputRef.current?.focus();
      nameInputRef.current?.select();
    }, 20);
    return () => window.clearTimeout(timer);
  }, [focusNameSeq]);

  const meta = useMemo(() => {
    if (!component) return null;
    return getComponentMeta(component.type, component.family, component.name);
  }, [component]);

  const pinCounts = useMemo(
    () => (component ? resolveComponentPinCounts(component) : { inputCount: 1, outputCount: 1 }),
    [component],
  );

  const isGate = isGateDriver(component);
  const isSwitch = isSwitchComponent(component);
  const isAmmeter = isAmmeterComponent(component);
  const isVoltmeter = isVoltmeterComponent(component);
  const isCoupler = isMutualCoupler(component);
  const isScope = component ? isScopeComponent(component) : false;
  const isRelCoil = isReluctanceCoil(component);
  const isNonlinRel = isNonlinearReluctance(component);
  const isLisn = isLisnComponent(component);
  const isOpAmp = isOpAmpComponent(component);
  const isThermalPv = isThermalLossChip(component);
  const isThermalMod = isThermalModule(component);
  const isCircuitPower = isCircuitPowerComponent(component);

  const activeReg = useMemo(() => {
    if (!graphRegisters || graphRegisters.length === 0) return null;
    if (activeGraphRegisterId) {
      const found = graphRegisters.find((r) => r.id === activeGraphRegisterId);
      if (found) return found;
    }
    return graphRegisters[0];
  }, [graphRegisters, activeGraphRegisterId]);

  const currentSigName = component ? `I(${component.name})` : '';
  const voltageSigName = component ? `V(${component.name})` : '';

  const isCurrentPlotted = Boolean(
    activeReg && currentSigName && activeReg.signals.includes(currentSigName),
  );
  const isVoltagePlotted = Boolean(
    activeReg && voltageSigName && activeReg.signals.includes(voltageSigName),
  );
  const currentGraph = (activeReg?.signalGraphs?.[currentSigName] || 2) as 1 | 2 | 3;
  const voltageGraph = (activeReg?.signalGraphs?.[voltageSigName] || 1) as 1 | 2 | 3;

  const handleToggleSignal = (sigName: string, defaultGraph: 1 | 2, checked: boolean) => {
    if (!component || !sigName) return;

    if (!activeReg) {
      if (checked && onAddGraphRegister) {
        onAddGraphRegister({
          name: 'Scope',
          signals: [sigName],
          signalGraphs: { [sigName]: defaultGraph },
          numGraphs: defaultGraph === 2 ? 2 : 1,
        });
      }
      return;
    }

    if (!onUpdateGraphRegister) return;

    if (checked) {
      const nextSignals = activeReg.signals.includes(sigName)
        ? activeReg.signals
        : [...activeReg.signals, sigName];
      const nextSignalGraphs = {
        ...activeReg.signalGraphs,
        [sigName]: defaultGraph,
      };
      const nextNumGraphs = Math.max(activeReg.numGraphs, defaultGraph) as 1 | 2 | 3;
      onUpdateGraphRegister(activeReg.id, {
        signals: nextSignals,
        signalGraphs: nextSignalGraphs,
        numGraphs: nextNumGraphs,
      });
    } else {
      const nextSignals = activeReg.signals.filter((s) => s !== sigName);
      const nextSignalGraphs = { ...activeReg.signalGraphs };
      delete nextSignalGraphs[sigName];
      const nextHidden = activeReg.hiddenSignals.filter((s) => s !== sigName);
      onUpdateGraphRegister(activeReg.id, {
        signals: nextSignals,
        signalGraphs: nextSignalGraphs,
        hiddenSignals: nextHidden,
      });
    }
  };

  const coupledTarget = getCoupledComponentName(component);
  // A name reference that resolves to nothing on the sheet is dead (its
  // target was deleted): the pill must say so instead of showing green.
  const coupledTargetMissing =
    !!coupledTarget && !(allComponents || []).some((c) => c.name === coupledTarget);

  const availableSignals = useMemo(() => {
    return extractAvailableSignals(allComponents || [], wires || []);
  }, [allComponents, wires]);

  const availableNodeSignals = useMemo(() => {
    return availableSignals.filter((s) => !s.startsWith('I(') && !s.startsWith('V('));
  }, [availableSignals]);

  const availableSwitches = useMemo(() => {
    return (allComponents || []).filter((c) => isSwitchComponent(c) && c.name !== component?.name);
  }, [allComponents, component?.name]);

  const availableGateDrivers = useMemo(() => {
    return (allComponents || []).filter((c) => isGateDriver(c) && c.name !== component?.name);
  }, [allComponents, component?.name]);

  const availableCurrentTargets = useMemo(() => {
    return (allComponents || []).filter(
      (c) =>
        c.name !== component?.name &&
        (c.family === 'LK' ||
          c.family === 'CIRCUIT' ||
          c.family === 'THERMAL' ||
          (c.family !== 'CONTROL' && c.type < 100) ||
          isSwitchComponent(c)),
    );
  }, [allComponents, component?.name]);

  const currentDirectionHint = useMemo(() => {
    if (!isAmmeter || !component || !coupledTarget) return null;
    const targetComp = (allComponents || []).find((c) => c.name === coupledTarget);
    if (!targetComp) return null;
    return computeCurrentDirectionHint(component, targetComp);
  }, [isAmmeter, component, coupledTarget, allComponents]);

  const voltmeterTargetHint = useMemo(() => {
    if (!isVoltmeter || !component || !coupledTarget) return null;
    const targetComp = (allComponents || []).find((c) => c.name === coupledTarget);
    if (!targetComp) return null;
    return computeCurrentDirectionHint(component, targetComp);
  }, [isVoltmeter, component, coupledTarget, allComponents]);

  // LK_M couples exactly two coupled inductors (LK_LKOP2); both selects
  // below offer only those, keyed by their backend uid.
  const availableCoupledInductors = useMemo(() => {
    return (allComponents || []).filter((c) => isCoupledInductor(c) && c.uid != null);
  }, [allComponents]);

  if (!component || !meta) {
    return (
      <div className="properties-container">
        <div className="properties-header-bar">
          <span className="properties-title">Properties</span>
          {onCollapse && (
            <div className="properties-header-actions">
              <button
                type="button"
                className="action-icon-btn collapse-btn"
                onClick={onCollapse}
                title="Collapse properties panel (Ctrl+I)"
              >
                ▶
              </button>
            </div>
          )}
        </div>
        <div className="properties-empty-state">
          <div className="empty-icon">&#9671;</div>
          <span className="empty-title">No selection</span>
          <p className="empty-hint">
            Select a component on the schematic sheet to inspect and edit its parameters, or double-click to open.
          </p>
        </div>
      </div>
    );
  }

  const handleNameCommit = () => {
    const trimmed = name.trim();
    if (trimmed && trimmed !== component.name) {
      onRename(component.name, trimmed);
    } else {
      setName(component.name);
    }
  };

  return (
    <div className="properties-container">
      {/* Header with symbol thumbnail and quick actions */}
      <div className="properties-header-bar">
        <span className="properties-title">Properties</span>
        <div className="properties-header-actions">
          {onRotate && (
            <button
              type="button"
              className="action-icon-btn"
              onClick={() => onRotate(component.name)}
              title="Rotate 90° (R)"
            >
              ⟳
            </button>
          )}
          {onDelete && (
            <button
              type="button"
              className="action-icon-btn danger"
              onClick={() => onDelete(component.name)}
              title="Delete Component (Del)"
            >
              &#10005;
            </button>
          )}
          {onCollapse && (
            <button
              type="button"
              className="action-icon-btn collapse-btn"
              onClick={onCollapse}
              title="Collapse properties panel (Ctrl+I)"
            >
              ▶
            </button>
          )}
        </div>
      </div>

      <div className="properties-body">
        {/* Component summary card */}
        <div className="component-summary-card">
          <div className="summary-symbol-preview">
            <SymbolPreview type={component.type} family={component.family} size={48} />
          </div>
          <div className="summary-details">
            <div className="summary-type-name">{meta.displayName}</div>
            <div className="summary-badges">
              <span className="type-badge">{component.family} · Type {component.type}</span>
              <span className="pos-badge">
                ({component.position[0]}, {component.position[1]})
              </span>
            </div>
          </div>
        </div>

        {/* Informative component explanation & how-to-use hints */}
        {meta.description && (
          <div className="component-help-card">
            <div className="component-help-header">
              <span className="help-icon">💡</span>
              <span className="help-title">About this Component</span>
            </div>
            <div className="component-help-text">{meta.description}</div>
            {((meta.terminals?.input && meta.terminals.input.length > 0) ||
              (meta.terminals?.output && meta.terminals.output.length > 0)) && (
              <div className="component-help-pins">
                <div className="help-pins-title">Terminal Connections & Functions</div>
                <div className="help-pins-grid">
                  {meta.terminals?.input?.map((t, idx) => (
                    <div key={`help-in-${idx}`} className="help-pin-row">
                      <span className="help-pin-badge in">IN {t.label}</span>
                      <span className="help-pin-desc">{t.description || `Input ${idx + 1}`}</span>
                    </div>
                  ))}
                  {meta.terminals?.output?.map((t, idx) => (
                    <div key={`help-out-${idx}`} className="help-pin-row">
                      <span className="help-pin-badge out">OUT {t.label}</span>
                      <span className="help-pin-desc">{t.description || `Output ${idx + 1}`}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}

        {/* Scope Instrument Tab Action */}
        {onOpenScopeTab && isScopeComponent(component) && (
          <button
            type="button"
            className="sim-btn run"
            style={{ width: '100%', marginBottom: 12, display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 6 }}
            onClick={() => onOpenScopeTab(component.name)}
          >
            📺 Open {component.name} Scope Tab ↗
          </button>
        )}

        {/* Component Name Field */}
        <div className="prop-group">
          <label className="prop-label" htmlFor="comp-name-input">
            Component Identifier
          </label>
          <div className="prop-input-wrap">
            <input
              ref={nameInputRef}
              id="comp-name-input"
              data-testid="prop-component-name-input"
              type="text"
              className="prop-input name-input"
              value={name}
              onChange={(e) => setName(e.target.value)}
              onBlur={handleNameCommit}
              onKeyDown={(e) => e.key === 'Enter' && handleNameCommit()}
              placeholder="e.g. R1, C1, V_in"
            />
          </div>
        </div>

        {/* Bypass Toggle (In Circuit / Open / Short) */}
        {onSetBypass && supportsComponentBypass(component) && (
          <div className="prop-group" data-testid="prop-bypass-bar">
            <span className="prop-label">Simulation State (Ctrl+Shift+D)</span>
            <div className="prop-bypass-seg" role="group" aria-label="Component simulation bypass">
              {([
                { id: null, label: 'In Circuit' },
                { id: 'open', label: 'Open' },
                { id: 'short', label: 'Short' },
              ] as const).map((opt) => (
                <button
                  key={opt.label}
                  type="button"
                  data-testid={`prop-bypass-${opt.id ?? 'active'}`}
                  aria-pressed={bypassMode === opt.id}
                  className={`prop-bypass-btn${bypassMode === opt.id ? ' active' : ''}${opt.id && bypassMode === opt.id ? ' bypassed' : ''}`}
                  onClick={() => onSetBypass(component.name, opt.id)}
                >
                  {opt.label}
                </button>
              ))}
            </div>
          </div>
        )}

        {/* Gate Driver to Switch Coupling */}
        {isGate && (
          <div className="prop-section coupling-section">
            <div className="prop-section-title">
              <span>⚡ Switch Coupling</span>
              {coupledTarget && !coupledTargetMissing && onSelectComponent && (
                <button
                  type="button"
                  className="link-action-btn"
                  onClick={() => onSelectComponent(coupledTarget)}
                  title={`Select ${coupledTarget} on schematic`}
                >
                  Go to {coupledTarget} ↗
                </button>
              )}
            </div>
            <div className="prop-desc-hint">
              Select which semiconductor switch is controlled by this gate driver.
            </div>
            <div className="coupling-control-row">
              <select
                className="prop-input coupling-select"
                value={coupledTarget}
                onChange={(e) => {
                  const target = e.target.value;
                  onSetParameter(component.name, 'coupledComponent', target);
                  if (target) {
                    onSetParameter(target, 'coupledComponent', component.name);
                  }
                }}
              >
                <option value="">-- No Switch Coupled --</option>
                {availableSwitches.map((sw) => (
                  <option key={sw.name} value={sw.name}>
                    {sw.name} ({getComponentMeta(sw.type, sw.family, sw.name)?.displayName || 'Switch'})
                  </option>
                ))}
              </select>
            </div>
            {coupledTarget ? (
              coupledTargetMissing ? (
                <div className="coupling-status-pill warning">
                  <span>
                    ⚠️ References missing component <strong>{coupledTarget}</strong> (deleted?) — pick a switch above
                  </span>
                </div>
              ) : (
                <div className="coupling-status-pill active">
                  <span className="coupling-status-dot" />
                  <span>Controls switch <strong>{coupledTarget}</strong></span>
                </div>
              )
            ) : (
              <div className="coupling-status-pill warning">
                <span>⚠️ Gate driver is uncoupled (select a switch above)</span>
              </div>
            )}
          </div>
        )}

        {/* Switch to Gate Driver Coupling */}
        {isSwitch && (
          <div className="prop-section coupling-section">
            <div className="prop-section-title">
              <span>⚡ Gate Drive Coupling</span>
              {coupledTarget && !coupledTargetMissing && onSelectComponent && (
                <button
                  type="button"
                  className="link-action-btn"
                  onClick={() => onSelectComponent(coupledTarget)}
                  title={`Select ${coupledTarget} on schematic`}
                >
                  Go to {coupledTarget} ↗
                </button>
              )}
            </div>
            <div className="prop-desc-hint">
              Gate driver block that commands this switch's conduction state.
            </div>
            <div className="coupling-control-row">
              <select
                className="prop-input coupling-select"
                value={coupledTarget}
                onChange={(e) => {
                  const target = e.target.value;
                  onSetParameter(component.name, 'coupledComponent', target);
                  if (target) {
                    onSetParameter(target, 'coupledComponent', component.name);
                  }
                }}
              >
                <option value="">-- Direct / Uncoupled --</option>
                {availableGateDrivers.map((gd) => (
                  <option key={gd.name} value={gd.name}>
                    {gd.name} (Gate Driver)
                  </option>
                ))}
              </select>
            </div>
            {coupledTarget ? (
              coupledTargetMissing ? (
                <div className="coupling-status-pill warning">
                  <span>
                    ⚠️ Gate driver <strong>{coupledTarget}</strong> is gone (deleted?) — recouple this switch
                  </span>
                </div>
              ) : (
                <div className="coupling-status-pill active">
                  <span className="coupling-status-dot" />
                  <span>Driven by gate driver <strong>{coupledTarget}</strong></span>
                </div>
              )
            ) : (
              <div className="coupling-status-pill">
                <span>Direct switching (no gate driver block attached)</span>
              </div>
            )}
          </div>
        )}

        {/* Reluctance Coil (REL_INDUCTOR) Coupled Magnetic Core Selector */}
        {isRelCoil && (
          <div className="prop-section coupling-section" data-testid="rel-coil-coupling">
            <div className="prop-section-title">
              <span>Coupled Magnetic Core</span>
            </div>
            <div className="prop-row">
              <select
                className="prop-select"
                value={coupledTarget || ''}
                onChange={(e) => onSetParameter(component.name, 'coupledComponent', e.target.value)}
              >
                <option value="">-- Standalone Inductor --</option>
                {(allComponents || [])
                  .filter((c) => (c.type === 24 || c.type === 52) && c.family !== 'CONTROL')
                  .map((c) => (
                    <option key={c.name} value={c.name}>
                      {c.name}
                    </option>
                  ))}
              </select>
            </div>
          </div>
        )}

        {/* Brushed DC & Universal AC/DC Motor Presets & Hybrid Coupling */}
        {(component.type === LkComponentType.MOTOR_DC ||
          component.type === LkComponentType.MOTOR_DC_PERM) &&
          component.family !== 'CONTROL' && (() => {
            const isPm = component.type === LkComponentType.MOTOR_DC_PERM;
            const dcPresets: Array<{ label: string; values: Record<string, number> }> = isPm
              ? [
                  {
                    label: '24 V PM DC Servo',
                    values: { param0: 0.8, param1: 0.002, param2: 0.12, param20: 1.0, param8: 0.0005, param9: 0.001, param10: 0.5 },
                  },
                  {
                    label: '12 V Toy / Actuator DC',
                    values: { param0: 1.5, param1: 0.0008, param2: 0.03, param20: 0.6, param8: 0.0001, param9: 0.0001, param10: 0.05 },
                  },
                  { label: 'Custom', values: {} },
                ]
              : [
                  {
                    label: '230 V Universal Appliance',
                    values: { param3: 2, param0: 3.5, param1: 0.025, param2: 0.08, param4: 4.0, param5: 0.08, param20: 2.0, param23: 1, param24: 4.0, param31: 1200, param8: 0.0002, param9: 0.001, param33: 1, param35: 2e-6 },
                  },
                  {
                    label: '12 V Series Starter DC',
                    values: { param3: 1, param0: 0.08, param1: 0.0005, param2: 0.003, param4: 0.06, param5: 0.001, param20: 0.8, param23: 1, param24: 60.0, param8: 0.001, param9: 0.004 },
                  },
                  {
                    label: '220 V Shunt DC',
                    values: { param3: 3, param0: 1.2, param1: 0.01, param2: 0.8, param4: 180.0, param5: 1.5, param20: 2.0, param23: 3, param8: 0.001, param9: 0.02 },
                  },
                  {
                    label: 'Separately Excited Lab DC',
                    values: { param3: 0, param0: 0.6, param1: 0.008, param2: 0.5, param4: 25.0, param5: 0.4, param20: 1.5, param23: 1, param24: 3.0, param8: 0.001, param9: 0.015 },
                  },
                  { label: 'Custom', values: {} },
                ];
            return (
              <div className="prop-section coupling-section" data-testid="dc-presets">
                <div className="prop-section-title">
                  <span>DC &amp; Universal Motor Presets</span>
                </div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginBottom: 8 }}>
                  {dcPresets.map((p) => (
                    <button
                      key={p.label}
                      type="button"
                      className="btn-secondary"
                      style={{ fontSize: 11, padding: '2px 8px' }}
                      onClick={() => {
                        for (const [k, v] of Object.entries(p.values)) {
                          onSetParameter(component.name, k, v);
                        }
                      }}
                    >
                      {p.label}
                    </button>
                  ))}
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="dc-ext-torque">External Load Torque Signal (T_load)</label>
                  <input
                    id="dc-ext-torque"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extTorqueSignal ?? '')}
                    placeholder="Optional control signal name"
                    onChange={(e) => onSetParameter(component.name, 'extTorqueSignal', e.target.value)}
                  />
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="dc-ext-lock">External Rotor Lock Signal (lock_cmd)</label>
                  <input
                    id="dc-ext-lock"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extLockSignal ?? '')}
                    placeholder="Optional control signal (>0.5 locks)"
                    onChange={(e) => onSetParameter(component.name, 'extLockSignal', e.target.value)}
                  />
                </div>
              </div>
            );
          })()}

        {/* Induction Motor Presets & Hybrid Coupling */}
        {(component.type === LkComponentType.MOTOR_IM_CAGE ||
          component.type === LkComponentType.MOTOR_IM ||
          component.type === LkComponentType.MOTOR_IM_SAT) &&
          component.family !== 'CONTROL' && (() => {
            const imPresets: Array<{ label: string; values: Record<string, number> }> = [
              {
                label: '2.2 kW 4-Pole Cage IM',
                values: { param12: 2.5, param13: 0.012, param14: 0.012, param7: 0.24, param20: 1.8, param21: 0, param22: 0, param23: 1, param11: 2, param9: 0.012, param8: 0.0015 },
              },
              {
                label: '15 kW Deep-Bar IM',
                values: { param12: 0.35, param13: 0.003, param14: 0.004, param7: 0.065, param20: 0.25, param21: 0.9, param22: 0.0018, param23: 1, param11: 2, param9: 0.12, param8: 0.004 },
              },
              {
                label: 'Saturable IM (Main-Flux Sat.)',
                values: { param12: 1.2, param13: 0.008, param14: 0.008, param7: 0.15, param20: 1.0, param21: 0, param22: 0, param23: 2, param24: 0.85, param25: 0.045, param11: 2, param9: 0.02, param8: 0.001 },
              },
              {
                label: 'Custom',
                values: {},
              },
            ];
            return (
              <div className="prop-section coupling-section" data-testid="im-presets">
                <div className="prop-section-title">
                  <span>Induction Motor Presets &amp; Hybrid Coupling</span>
                </div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginBottom: 8 }}>
                  {imPresets.map((p) => (
                    <button
                      key={p.label}
                      type="button"
                      className="btn-secondary"
                      style={{ fontSize: 11, padding: '2px 8px' }}
                      onClick={() => {
                        for (const [k, v] of Object.entries(p.values)) {
                          onSetParameter(component.name, k, v);
                        }
                      }}
                    >
                      {p.label}
                    </button>
                  ))}
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="im-ext-torque">External Load Torque Signal (T_load)</label>
                  <input
                    id="im-ext-torque"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extTorqueSignal ?? '')}
                    placeholder="Optional control signal name"
                    onChange={(e) => onSetParameter(component.name, 'extTorqueSignal', e.target.value)}
                  />
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="im-ext-lock">External Rotor Lock Signal (lock_cmd)</label>
                  <input
                    id="im-ext-lock"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extLockSignal ?? '')}
                    placeholder="Optional control signal (>0.5 locks)"
                    onChange={(e) => onSetParameter(component.name, 'extLockSignal', e.target.value)}
                  />
                </div>
              </div>
            );
          })()}

        {/* PMSM Motor Presets, Hybrid Signal Coupling & 2D LUT CSV */}
        {component.type === LkComponentType.MOTOR_PMSM && component.family !== 'CONTROL' && (() => {
          const satMode = Math.round(Number(component.parameters?.param20 ?? 0));
          const pmsmPresets: Array<{ label: string; values: Record<string, number> }> = [
            {
              label: '2.2 kW SPMSM',
              values: { param12: 0.5, param13: 0.002, param14: 0.002, param7: 0.15, param11: 4, param9: 0.002, param8: 0.001, param20: 0, param26: 0 },
            },
            {
              label: 'EV IPMSM',
              values: { param12: 0.04, param13: 0.0003, param14: 0.0007, param7: 0.08, param11: 4, param9: 0.05, param8: 0.002, param20: 1, param21: 0.00022, param22: 0.00045, param23: 150, param24: 150, param25: 0.1, param26: 0 },
            },
            {
              label: 'Appliance BLDC',
              values: { param12: 1.2, param13: 0.0015, param14: 0.0015, param7: 0.06, param11: 4, param9: 0.0003, param8: 0.0005, param20: 0, param26: 1 },
            },
            {
              label: 'SynRM (Saturable)',
              values: { param12: 0.8, param13: 0.018, param14: 0.003, param7: 0.0, param11: 2, param9: 0.004, param8: 0.001, param20: 1, param21: 0.006, param22: 0.0022, param23: 25, param24: 25, param25: 0.15, param26: 0 },
            },
            {
              label: 'Custom',
              values: { param20: 0, param26: 0 },
            },
          ];
          return (
            <div className="prop-section coupling-section" data-testid="pmsm-presets">
              <div className="prop-section-title">
                <span>Motor Presets &amp; Hybrid Coupling</span>
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginBottom: 8 }}>
                {pmsmPresets.map((p) => (
                  <button
                    key={p.label}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      for (const [k, v] of Object.entries(p.values)) {
                        onSetParameter(component.name, k, v);
                      }
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
              <div className="prop-field">
                <label className="prop-label" htmlFor="pmsm-ext-torque">External Load Torque Signal (T_load)</label>
                <input
                  id="pmsm-ext-torque"
                  type="text"
                  className="prop-input"
                  value={String(component.parameters?.extTorqueSignal ?? '')}
                  placeholder="Optional control signal name"
                  onChange={(e) => onSetParameter(component.name, 'extTorqueSignal', e.target.value)}
                />
              </div>
              <div className="prop-field">
                <label className="prop-label" htmlFor="pmsm-ext-lock">External Rotor Lock Signal (lock_cmd)</label>
                <input
                  id="pmsm-ext-lock"
                  type="text"
                  className="prop-input"
                  value={String(component.parameters?.extLockSignal ?? '')}
                  placeholder="Optional control signal (>0.5 locks)"
                  onChange={(e) => onSetParameter(component.name, 'extLockSignal', e.target.value)}
                />
              </div>
              {satMode === 2 && (
                <div className="prop-field">
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 4 }}>
                    <label className="prop-label" htmlFor="pmsm-lut-csv" style={{ margin: 0 }}>2D Flux/Inductance LUT (CSV)</label>
                    <button
                      type="button"
                      className="btn-secondary"
                      style={{ fontSize: 11, padding: '2px 8px' }}
                      onClick={() => setFemModalOpen(true)}
                    >
                      FEM Import &amp; Preview...
                    </button>
                  </div>
                  <textarea
                    id="pmsm-lut-csv"
                    className="prop-input"
                    rows={4}
                    value={String(component.parameters?.lutCsv ?? '')}
                    placeholder="id,iq,psi_d,psi_q"
                    onChange={(e) => onSetParameter(component.name, 'lutCsv', e.target.value)}
                  />
                  {femModalOpen && (
                    <FemFluxMapModal
                      key={`${component.name}:${String(component.parameters?.lutCsv ?? '')}`}
                      initialCsv={String(component.parameters?.lutCsv ?? '')}
                      onApply={(csv) => onSetParameter(component.name, 'lutCsv', csv)}
                      onClose={() => setFemModalOpen(false)}
                    />
                  )}
                </div>
              )}
              <div className="prop-field" style={{ marginTop: 6 }}>
                <label className="prop-label" htmlFor="pmsm-thermal-preset">3-Node Electro-Thermal Preset</label>
                <select
                  id="pmsm-thermal-preset"
                  className="prop-input"
                  value={Math.round(Number(component.parameters?.param55 ?? 0))}
                  onChange={(e) => onSetParameter(component.name, 'param55', Number(e.target.value))}
                >
                  <option value={0}>Disabled (Static T_stator / T_rotor)</option>
                  <option value={1}>TEFC 2.2 kW Industrial (Class F, 155 °C)</option>
                  <option value={2}>EV Water-Cooled Traction (Class H, 180 °C)</option>
                  <option value={3}>Appliance Fan-Cooled (Class B, 130 °C)</option>
                </select>
              </div>
            </div>
          );
        })()}

        {/* Wound-Rotor / Electrically Excited Synchronous Machine Presets & Coupling */}
        {(component.type === LkComponentType.MOTOR_SM_SALIENT || component.type === LkComponentType.MOTOR_SM_ROUND) &&
          component.family !== 'CONTROL' && (() => {
            const smPresets: Array<{ label: string; values: Record<string, number> }> = [
              {
                label: 'EV EESM 100 kW',
                values: { param12: 0.03, param13: 0.0025, param14: 0.0018, param7: 0.015, param20: 2.5, param21: 0.08, param11: 2, param9: 0.06, param8: 0.002 },
              },
              {
                label: 'Industrial 10 kW Salient',
                values: { param12: 0.5, param13: 0.012, param14: 0.006, param7: 0.08, param20: 10.0, param21: 0.5, param11: 2, param9: 0.1, param8: 0.005, param23: 1.0, param24: 0.005, param26: 1.0, param27: 0.005 },
              },
              {
                label: 'Turbo Round-Rotor',
                values: { param12: 0.4, param13: 0.01, param14: 0.01, param7: 0.06, param20: 8.0, param21: 0.4, param11: 1, param9: 0.2, param8: 0.003 },
              },
              {
                label: 'Custom',
                values: {},
              },
            ];
            return (
              <div className="prop-section coupling-section" data-testid="sm-presets">
                <div className="prop-section-title">
                  <span>Synchronous Machine Presets</span>
                </div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginBottom: 8 }}>
                  {smPresets.map((p) => (
                    <button
                      key={p.label}
                      type="button"
                      className="btn-secondary"
                      style={{ fontSize: 11, padding: '2px 8px' }}
                      onClick={() => {
                        for (const [k, v] of Object.entries(p.values)) {
                          onSetParameter(component.name, k, v);
                        }
                      }}
                    >
                      {p.label}
                    </button>
                  ))}
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="sm-ext-torque">External Load Torque Signal (T_load)</label>
                  <input
                    id="sm-ext-torque"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extTorqueSignal ?? '')}
                    placeholder="Optional control signal name"
                    onChange={(e) => onSetParameter(component.name, 'extTorqueSignal', e.target.value)}
                  />
                </div>
                <div className="prop-field">
                  <label className="prop-label" htmlFor="sm-ext-lock">External Rotor Lock Signal (lock_cmd)</label>
                  <input
                    id="sm-ext-lock"
                    type="text"
                    className="prop-input"
                    value={String(component.parameters?.extLockSignal ?? '')}
                    placeholder="Optional control signal (>0.5 locks)"
                    onChange={(e) => onSetParameter(component.name, 'extLockSignal', e.target.value)}
                  />
                </div>
              </div>
            );
          })()}

        {/* Average 3-Phase Inverter Duty & Enable Signal Bindings */}
        {component.type === LkComponentType.INV_AVG && component.family !== 'CONTROL' && (
          <div className="prop-section coupling-section" data-testid="inv-avg-bindings">
            <div className="prop-section-title">
              <span>Duty &amp; Enable Signals</span>
            </div>
            {(['dutySignalU', 'dutySignalV', 'dutySignalW', 'enableSignal'] as const).map((key) => (
              <div className="prop-field" key={key}>
                <label className="prop-label" htmlFor={`inv-avg-${key}`}>{key}</label>
                <input
                  id={`inv-avg-${key}`}
                  type="text"
                  className="prop-input"
                  value={String(component.parameters?.[key] ?? '')}
                  placeholder={key === 'enableSignal' ? 'Optional (>0.5 enables)' : 'Control signal name'}
                  onChange={(e) => onSetParameter(component.name, key, e.target.value)}
                />
              </div>
            ))}
          </div>
        )}

        {/* Standalone Mechanical Load Shaft Coupling & Presets */}
        {component.type === CTRL_TYPE.MECH_LOAD && component.family === 'CONTROL' && (() => {
          const motors = (allComponents || []).filter(
            (c) => c.family !== 'CONTROL' && [14, 15, 16, 17, 18, 20, 21, 51].includes(c.type),
          );
          const currentMachine = String(component.parameters?.machineName ?? '');
          const loadPresets: Array<{ label: string; values: Record<string, number> }> = [
            { label: 'Fan', values: { param0: 1, param1: 1, param2: 1, param4: 0.05, param5: 0.002, param6: 5e-5 } },
            { label: 'Centrifugal Pump', values: { param0: 2, param1: 1, param2: 1, param4: 0, param5: 10, param6: 1e-3, param7: 5e5, param8: 5e5, param9: 0.7 } },
            { label: 'Heat Pump', values: { param0: 3, param1: 1, param2: 1, param4: 0, param5: 3.0, param6: 4.0, param7: 18.0 } },
            { label: 'Washing Machine', values: { param0: 4, param1: 10, param2: 0.92, param3: 0.8, param4: 1.5, param5: 0.05, param6: 0.5, param7: 0.25 } },
            { label: 'EV Traction', values: { param0: 5, param1: 9, param2: 0.96, param4: 1600, param5: 0.32, param6: 0.01, param7: 0.28, param8: 2.3 } },
          ];
          return (
            <div className="prop-section coupling-section" data-testid="mech-load-coupling">
              <div className="prop-section-title">
                <span>Mechanical Load Presets &amp; Shaft Coupling</span>
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginBottom: 8 }}>
                {loadPresets.map((p) => (
                  <button
                    key={p.label}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      for (const [k, v] of Object.entries(p.values)) {
                        onSetParameter(component.name, k, v);
                      }
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
              <div className="prop-field">
                <label className="prop-label" htmlFor="mech-load-machine-name">Motor Shaft Name</label>
                <select
                  id="mech-load-machine-name"
                  className="prop-input"
                  value={currentMachine}
                  onChange={(e) => onSetParameter(component.name, 'machineName', e.target.value)}
                >
                  <option value="">-- Use Wired w_m / th_m Inputs --</option>
                  {motors.map((m) => (
                    <option key={m.name} value={m.name}>{m.name}</option>
                  ))}
                  {currentMachine && !motors.some((m) => m.name === currentMachine) && (
                    <option value={currentMachine}>{currentMachine} (custom)</option>
                  )}
                </select>
              </div>
            </div>
          );
        })()}

        {/* Encoder Coupled Motor Shaft Selector */}
        {component.type === CTRL_TYPE.ENCODER && component.family === 'CONTROL' && (() => {
          const motors = (allComponents || []).filter(
            (c) => c.family !== 'CONTROL' && [14, 15, 16, 17, 18, 20, 21, 51].includes(c.type),
          );
          const currentMachine = String(component.parameters?.machineName ?? '');
          return (
            <div className="prop-section coupling-section" data-testid="encoder-shaft-coupling">
              <div className="prop-section-title">
                <span>Mechanical Shaft Coupling</span>
              </div>
              <div className="prop-field">
                <label className="prop-label" htmlFor="encoder-machine-name">Motor Name</label>
                <select
                  id="encoder-machine-name"
                  className="prop-input"
                  value={currentMachine}
                  onChange={(e) => onSetParameter(component.name, 'machineName', e.target.value)}
                >
                  <option value="">-- Select Motor Shaft --</option>
                  {motors.map((m) => (
                    <option key={m.name} value={m.name}>{m.name}</option>
                  ))}
                  {currentMachine && !motors.some((m) => m.name === currentMachine) && (
                    <option value={currentMachine}>{currentMachine} (custom)</option>
                  )}
                </select>
              </div>
            </div>
          );
        })()}

        {/* Non-linear Reluctance (NONLIN_REL) Core Presets & Live Permeance / Knee MMF */}
        {isNonlinRel && (() => {
          const rm0 = Number(component.parameters?.param0 ?? 100);
          const phiSat = Number(component.parameters?.param1 ?? 1e-2);
          const p0 = Number.isFinite(rm0) && rm0 > 0 ? 1 / rm0 : null;
          const fKnee = Number.isFinite(rm0) && Number.isFinite(phiSat) && rm0 > 0 && phiSat > 0 ? rm0 * phiSat : null;
          const presets = [
            { label: 'Ferrite N87', rm0: 1e5, phiSat: 5e-4, curve: 1 },
            { label: 'Silicon Steel', rm0: 1e4, phiSat: 1.5e-2, curve: 0 },
            { label: 'Powder Core', rm0: 5e5, phiSat: 1e-3, curve: 2 },
            { label: 'Linear Ref', rm0: 100, phiSat: 0, curve: 0 },
          ];
          return (
            <div className="prop-section coupling-section" data-testid="nonlin-rel-presets">
              <div className="prop-section-title">
                <span>Core Presets</span>
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                {presets.map((p) => (
                  <button
                    key={p.label}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      onSetParameter(component.name, 'param0', p.rm0);
                      onSetParameter(component.name, 'param1', p.phiSat);
                      onSetParameter(component.name, 'param2', p.curve);
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
              <div style={{ fontSize: 11, opacity: 0.85, marginTop: 6 }}>
                {p0 !== null ? `P0 = ${formatEngineeringValue(p0, 'H')}` : ''}
                {fKnee !== null ? ` · F_knee = ${formatEngineeringValue(fKnee, 'A')}` : ' · Linear mode'}
              </div>
            </div>
          );
        })()}

        {/* LISN (LK_LISN) Standard Preset Summary & Measurement Port */}
        {isLisn && (() => {
          const presetIdx = Number(component.parameters?.param0 ?? 0);
          const presetMap: Record<number, { label: string; l: number; cm: number; rm: number; cl: number; rd: number }> = {
            0: { label: 'CISPR 16-1-2', l: 50e-6, cm: 0.1e-6, rm: 50, cl: 1e-6, rd: 5 },
            1: { label: 'CISPR 25', l: 5e-6, cm: 0.1e-6, rm: 50, cl: 1e-6, rd: 1 },
            2: { label: 'MIL-STD-461', l: 50e-6, cm: 0.25e-6, rm: 50, cl: 8e-6, rd: 0.01 },
          };
          const active = presetMap[presetIdx];
          return (
            <div className="prop-section coupling-section" data-testid="lisn-summary">
              <div className="prop-section-title">
                <span>EMC Measurement Port</span>
                <code style={{ fontSize: 11 }}>{component.name}_meas</code>
              </div>
              {active && (
                <div style={{ fontSize: 11, opacity: 0.85, lineHeight: 1.5 }}>
                  {active.label}: L={formatEngineeringValue(active.l, 'H')}, Cmeas={formatEngineeringValue(active.cm, 'F')}, Rmeas={formatEngineeringValue(active.rm, 'Ω')}, Cline={formatEngineeringValue(active.cl, 'F')}, Rdamp={formatEngineeringValue(active.rd, 'Ω')}
                </div>
              )}
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginTop: 6 }}>
                {Object.entries(presetMap).map(([k, p]) => (
                  <button
                    key={k}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      onSetParameter(component.name, 'param0', Number(k));
                      onSetParameter(component.name, 'param1', p.l);
                      onSetParameter(component.name, 'param2', p.cm);
                      onSetParameter(component.name, 'param3', p.rm);
                      onSetParameter(component.name, 'param4', p.cl);
                      onSetParameter(component.name, 'param5', p.rd);
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
            </div>
          );
        })()}

        {/* Op-Amp (LK_OPV1) Quick Presets & Rail Validation */}
        {isOpAmp && (() => {
          const uMax = Number(component.parameters?.param7 ?? 12.0);
          const uMin = Number(component.parameters?.param8 ?? -12.0);
          const invalidRails = Number.isFinite(uMax) && Number.isFinite(uMin) && uMax <= uMin;
          const presets = [
            { label: 'Ideal-ish', rIn: 1e7, rOut: 0.01, fp: 0, av: 1e5, sr: 0, uMax: 15, uMin: -15 },
            { label: 'LM741', rIn: 2e6, rOut: 75, fp: 5, av: 2e5, sr: 5e5, uMax: 12, uMin: -12 },
            { label: 'TL072', rIn: 1e12, rOut: 100, fp: 30, av: 1e5, sr: 1.3e7, uMax: 15, uMin: -15 },
            { label: 'R2R 5V', rIn: 1e9, rOut: 1, fp: 1e4, av: 1e5, sr: 1e7, uMax: 5, uMin: 0 },
          ];
          return (
            <div className="prop-section coupling-section" data-testid="opamp-presets">
              <div className="prop-section-title">
                <span>Op-Amp Presets</span>
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                {presets.map((p) => (
                  <button
                    key={p.label}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      onSetParameter(component.name, 'param0', p.rIn);
                      onSetParameter(component.name, 'param1', p.rOut);
                      onSetParameter(component.name, 'param4', p.fp);
                      onSetParameter(component.name, 'param5', p.av);
                      onSetParameter(component.name, 'param6', p.sr);
                      onSetParameter(component.name, 'param7', p.uMax);
                      onSetParameter(component.name, 'param8', p.uMin);
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
              {invalidRails && (
                <div style={{ color: '#f87171', fontSize: 11, marginTop: 4 }}>
                  Warning: U_max must be greater than U_min.
                </div>
              )}
            </div>
          );
        })()}

        {/* Thermal Module (TH_MODUL) Quick Presets & Live Time Constant */}
        {isThermalMod && (() => {
          const rth = Number(component.parameters?.param0 ?? 1.0);
          const cth = Number(component.parameters?.param1 ?? 1.0);
          const tau = Number.isFinite(rth) && Number.isFinite(cth) && rth > 0 && cth > 0 ? rth * cth : null;
          const presets = [
            { label: 'TO-220', rth: 1.5, cth: 0.05 },
            { label: 'TO-247', rth: 0.8, cth: 0.12 },
            { label: 'IGBT Mod', rth: 0.35, cth: 0.25 },
            { label: 'SiC Mod', rth: 0.25, cth: 0.08 },
          ];
          return (
            <div className="prop-section coupling-section" data-testid="thermal-module-presets">
              <div className="prop-section-title">
                <span>Package Presets</span>
                {tau !== null && (
                  <span style={{ fontSize: 11, opacity: 0.8 }}>
                    τ = {formatEngineeringValue(tau, 's')}
                  </span>
                )}
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                {presets.map((p) => (
                  <button
                    key={p.label}
                    type="button"
                    className="btn-secondary"
                    style={{ fontSize: 11, padding: '2px 8px' }}
                    onClick={() => {
                      onSetParameter(component.name, 'param0', p.rth);
                      onSetParameter(component.name, 'param1', p.cth);
                    }}
                  >
                    {p.label}
                  </button>
                ))}
              </div>
            </div>
          );
        })()}

        {/* Thermal Loss Chip (TH_PvCHIP) Electrical Coupling Target */}
        {isThermalPv && Number(component.parameters?.param0 ?? 401) === 403 && (
          <div className="prop-section coupling-section" data-testid="thermal-pv-coupling">
            <div className="prop-section-title">
              <span>Loss Source Component</span>
            </div>
            <div className="prop-row">
              <select
                className="prop-select"
                value={coupledTarget || ''}
                onChange={(e) => onSetParameter(component.name, 'coupledComponent', e.target.value)}
              >
                <option value="">-- Select Electrical Component --</option>
                {(allComponents || [])
                  .filter(
                    (c) =>
                      (isCircuitPowerComponent(c) &&
                        [1, 6, 7, 8, 10, 28, 33].includes(c.type)) ||
                      c.name === coupledTarget,
                  )
                  .map((c) => (
                    <option key={c.name} value={c.name}>
                      {c.name}
                    </option>
                  ))}
              </select>
            </div>
          </div>
        )}

        {/* Ammeter Current Measurement Target Selection */}
        {isAmmeter && (
          <div className="prop-section coupling-section">
            <div className="prop-section-title">
              <span>⚡ Current Measurement Target</span>
              {coupledTarget && !coupledTargetMissing && onSelectComponent && (
                <button
                  type="button"
                  className="link-action-btn"
                  onClick={() => onSelectComponent(coupledTarget)}
                  title={`Select ${coupledTarget} on schematic`}
                >
                  Go to {coupledTarget} ↗
                </button>
              )}
            </div>
            <div className="prop-desc-hint">
              Select which circuit component this ammeter measures branch current through.
            </div>
            <div className="coupling-control-row">
              <select
                className="prop-input coupling-select"
                value={coupledTarget}
                onChange={(e) => {
                  const target = e.target.value;
                  onSetParameter(component.name, 'coupledComponent', target);
                  // Update signal label automatically if empty or starting with i
                  const currentOut = component.outputLabels?.[0] || '';
                  if (target && (!currentOut || currentOut.startsWith('i'))) {
                    const cleanTarget = target.replace(/[^a-zA-Z0-9]/g, '');
                    onSetLabel(component.name, 'y', 0, `i${cleanTarget}`);
                  }
                }}
              >
                <option value="">-- Select Component to Measure --</option>
                {availableCurrentTargets.map((comp) => {
                  const m = getComponentMeta(comp.type, comp.family, comp.name);
                  return (
                    <option key={comp.name} value={comp.name}>
                      {comp.name} ({m?.displayName || comp.family})
                    </option>
                  );
                })}
              </select>
            </div>
            {coupledTarget ? (
              coupledTargetMissing ? (
                <div className="coupling-status-pill warning">
                  <span>
                    ⚠️ Measured component <strong>{coupledTarget}</strong> is gone (deleted?) — exports 0
                  </span>
                </div>
              ) : (
                <div className="coupling-status-pill active" style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-start', gap: '4px' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                    <span className="coupling-status-dot" />
                    <span>
                      Measures branch current through <strong>{coupledTarget}</strong> (Signal: <code>{component.outputLabels?.[0] || 'i' + coupledTarget}</code>)
                    </span>
                  </div>
                  {currentDirectionHint && (
                    <div style={{ fontSize: '11px', color: '#cbd5e1', paddingLeft: '14px', display: 'flex', alignItems: 'center', gap: '5px' }}>
                      <span style={{ color: '#f59e0b', fontWeight: 'bold' }}>➔ Reference:</span>
                      <span>
                        Positive when flowing <strong>{currentDirectionHint.directionText}</strong> (pin 1 → pin 2)
                      </span>
                    </div>
                  )}
                </div>
              )
            ) : (
              <div className="coupling-status-pill warning">
                <span>⚠️ No component selected to measure (pick an inductor, resistor, diode, etc.)</span>
              </div>
            )}
          </div>
        )}

        {/* Voltmeter Measurement Target (Component vs Nodes) */}
        {isVoltmeter && (
          <div className="prop-section coupling-section">
            <div className="prop-section-title">
              <span>⚡ Voltage Measurement Target</span>
              {coupledTarget && !coupledTargetMissing && onSelectComponent && (
                <button
                  type="button"
                  className="link-action-btn"
                  onClick={() => onSelectComponent(coupledTarget)}
                  title={`Select ${coupledTarget} on schematic`}
                >
                  Go to {coupledTarget} ↗
                </button>
              )}
            </div>
            <div className="prop-desc-hint">
              Measure voltage across a circuit component or differentially between two named nodes.
            </div>

            {/* Mode Toggle: Component vs Differential Nodes */}
            <div style={{ display: 'flex', gap: '8px', marginBottom: '10px' }}>
              <button
                type="button"
                className={`secondary-btn ${!component.parameters?.nodeA && !component.parameters?.nodeB ? 'active' : ''}`}
                style={{
                  flex: 1,
                  padding: '5px 8px',
                  fontSize: '11px',
                  background: (!component.parameters?.nodeA && !component.parameters?.nodeB) ? '#1e293b' : 'transparent',
                  border: (!component.parameters?.nodeA && !component.parameters?.nodeB) ? '1px solid #38bdf8' : '1px solid #334155',
                  color: (!component.parameters?.nodeA && !component.parameters?.nodeB) ? '#38bdf8' : '#94a3b8',
                  borderRadius: '4px',
                  cursor: 'pointer',
                  fontWeight: (!component.parameters?.nodeA && !component.parameters?.nodeB) ? 'bold' : 'normal',
                }}
                onClick={() => {
                  onSetParameter(component.name, 'nodeA', '');
                  onSetParameter(component.name, 'nodeB', '');
                }}
              >
                Across Component
              </button>
              <button
                type="button"
                className={`secondary-btn ${(component.parameters?.nodeA || component.parameters?.nodeB) ? 'active' : ''}`}
                style={{
                  flex: 1,
                  padding: '5px 8px',
                  fontSize: '11px',
                  background: (component.parameters?.nodeA || component.parameters?.nodeB) ? '#1e293b' : 'transparent',
                  border: (component.parameters?.nodeA || component.parameters?.nodeB) ? '1px solid #38bdf8' : '1px solid #334155',
                  color: (component.parameters?.nodeA || component.parameters?.nodeB) ? '#38bdf8' : '#94a3b8',
                  borderRadius: '4px',
                  cursor: 'pointer',
                  fontWeight: (component.parameters?.nodeA || component.parameters?.nodeB) ? 'bold' : 'normal',
                }}
                onClick={() => {
                  onSetParameter(component.name, 'coupledComponent', '');
                  if (!component.parameters?.nodeA) {
                    const firstSig = availableNodeSignals.find((s) => s !== '0') || 'z1';
                    onSetParameter(component.name, 'nodeA', firstSig);
                  }
                  if (!component.parameters?.nodeB) {
                    onSetParameter(component.name, 'nodeB', '0');
                  }
                }}
              >
                Between Two Nodes
              </button>
            </div>

            {!(component.parameters?.nodeA || component.parameters?.nodeB) ? (
              /* Mode A: Across Component */
              <>
                <div className="coupling-control-row">
                  <select
                    className="prop-input coupling-select"
                    value={coupledTarget}
                    onChange={(e) => {
                      const target = e.target.value;
                      // The server's coupledComponent branch clears nodeA/nodeB
                      // itself; sending them here would race and wipe the target.
                      onSetParameter(component.name, 'coupledComponent', target);
                      const currentOut = component.outputLabels?.[0] || '';
                      if (target && (!currentOut || currentOut.startsWith('u') || currentOut.startsWith('v'))) {
                        const cleanTarget = target.replace(/[^a-zA-Z0-9]/g, '');
                        onSetLabel(component.name, 'y', 0, `u_${cleanTarget}`);
                      }
                    }}
                  >
                    <option value="">-- Select Component to Measure Across --</option>
                    {availableCurrentTargets.map((comp) => {
                      const m = getComponentMeta(comp.type, comp.family, comp.name);
                      return (
                        <option key={comp.name} value={comp.name}>
                          {comp.name} ({m?.displayName || comp.family})
                        </option>
                      );
                    })}
                  </select>
                </div>
                {coupledTarget ? (
                  coupledTargetMissing ? (
                    <div className="coupling-status-pill warning" style={{ marginTop: '8px' }}>
                      <span>
                        ⚠️ Measured component <strong>{coupledTarget}</strong> is gone (deleted?) — exports 0
                      </span>
                    </div>
                  ) : (
                    <div className="coupling-status-pill active" style={{ marginTop: '8px', display: 'flex', flexDirection: 'column', alignItems: 'flex-start', gap: '4px' }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                        <span className="coupling-status-dot" />
                        <span>
                          Measures voltage across <strong>{coupledTarget}</strong> (Signal: <code>{component.outputLabels?.[0] || 'u_' + coupledTarget}</code>)
                        </span>
                      </div>
                      {voltmeterTargetHint && (
                        <div style={{ fontSize: '11px', color: '#cbd5e1', paddingLeft: '14px', display: 'flex', alignItems: 'center', gap: '5px' }}>
                          <span style={{ color: '#f87171', fontWeight: 'bold' }}>+ at pin 1</span>
                          <span style={{ color: '#94a3b8' }}>➔</span>
                          <span style={{ color: '#cd7f32', fontWeight: 'bold' }}>− at pin 2</span>
                          <span style={{ color: '#94a3b8' }}>({voltmeterTargetHint.directionText})</span>
                        </div>
                      )}
                    </div>
                  )
                ) : (
                  <div className="coupling-status-pill warning" style={{ marginTop: '8px' }}>
                    <span>⚠️ Select a circuit component (e.g. R.Last, C.1, D.1)</span>
                  </div>
                )}
              </>
            ) : (
              /* Mode B: Between Nodes / Wire Labels */
              <>
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px', marginBottom: '8px' }}>
                  <div className="prop-field">
                    <label className="prop-label" style={{ fontSize: '11px' }}>Positive Node (+)</label>
                    <input
                      type="text"
                      className="prop-input"
                      list="circuit-node-signals"
                      placeholder="e.g. z1, in"
                      value={String(component.parameters?.nodeA ?? '')}
                      onChange={(e) => {
                        const val = e.target.value;
                        // The server's nodeA/nodeB branch clears any coupling itself;
                        // sending coupledComponent here too would race the nodeA patch.
                        onSetParameter(component.name, 'nodeA', val);
                        const currentOut = component.outputLabels?.[0] || '';
                        if (val && (!currentOut || currentOut.startsWith('u') || currentOut.startsWith('v'))) {
                          onSetLabel(component.name, 'y', 0, `u_${val}`);
                        }
                      }}
                    />
                  </div>
                  <div className="prop-field">
                    <label className="prop-label" style={{ fontSize: '11px' }}>Negative Node (-)</label>
                    <input
                      type="text"
                      className="prop-input"
                      list="circuit-node-signals"
                      placeholder="0 (GND)"
                      value={String(component.parameters?.nodeB ?? '0')}
                      onChange={(e) => {
                        // The server's nodeA/nodeB branch clears any coupling itself.
                        onSetParameter(component.name, 'nodeB', e.target.value);
                      }}
                    />
                  </div>
                </div>
                <div className="coupling-status-pill active">
                  <span className="coupling-status-dot" />
                  <span>
                    Measures V(<code>{String(component.parameters?.nodeA || '?')}</code>) − V(<code>{String(component.parameters?.nodeB || '0')}</code>) (Signal: <code>{component.outputLabels?.[0] || 'u_' + (component.parameters?.nodeA || 'meas')}</code>)
                  </span>
                </div>
              </>
            )}

            {/* Emitted Output Signal Name Field */}
            <div className="prop-field" style={{ marginTop: '10px' }}>
              <label className="prop-label" style={{ fontSize: '11px' }}>Emitted Signal Name</label>
              <input
                type="text"
                className="prop-input"
                placeholder="e.g. uOUT, u_RLast"
                value={component.outputLabels?.[0] || ''}
                onChange={(e) => {
                  onSetLabel(component.name, 'y', 0, e.target.value);
                }}
              />
            </div>
          </div>
        )}

        {/* Mutual Coupling (LK_M) target inductors. The coupler is pinless by
            design: it couples by uid reference, not by wires. */}
        {isCoupler &&
          (() => {
            const [uidA, uidB] = getMutualCouplingUids(component);
            const targetA = availableCoupledInductors.find((c) => c.uid === uidA);
            const targetB = availableCoupledInductors.find((c) => c.uid === uidB);
            const k = Number(component.parameters?.param0 ?? 0.98);
            const lA = Number(targetA?.parameters?.param0);
            const lB = Number(targetB?.parameters?.param0);
            const m =
              targetA && targetB && lA > 0 && lB > 0 ? k * Math.sqrt(lA * lB) : null;
            const resolved = !!targetA && !!targetB;

            const inductorSelect = (
              label: string,
              selected: number,
              onPick: (uid: number) => void,
            ) => (
              <div className="prop-field">
                <label className="prop-label" style={{ fontSize: '11px' }}>{label}</label>
                <select
                  className="prop-input coupling-select"
                  value={selected > 0 ? String(selected) : ''}
                  onChange={(e) => onPick(e.target.value === '' ? 0 : Number(e.target.value))}
                >
                  <option value="">-- Not assigned --</option>
                  {availableCoupledInductors.map((ind) => (
                    <option key={ind.name} value={String(ind.uid)}>
                      {ind.name} ({formatEngineeringValue(Number(ind.parameters?.param0 ?? 0))}H)
                    </option>
                  ))}
                </select>
              </div>
            );

            return (
              <div className="prop-section coupling-section">
                <div className="prop-section-title">
                  <span>🧲 Coupled Inductors</span>
                </div>
                <div className="prop-desc-hint">
                  This element is pinless by design — like a SPICE K statement it couples two
                  Coupled Inductors by reference, not by wires. The sheet draws the link as
                  dashed violet lines.
                </div>
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px', marginBottom: '8px' }}>
                  {inductorSelect('Inductor 1', uidA, (uid) =>
                    onSetParameter(component.name, 'param1', uid),
                  )}
                  {inductorSelect('Inductor 2', uidB, (uid) =>
                    onSetParameter(component.name, 'param2', uid),
                  )}
                </div>
                {resolved ? (
                  <div className="coupling-status-pill active">
                    <span className="coupling-status-dot" />
                    <span>
                      Couples <strong>{targetA!.name}</strong> ⟷ <strong>{targetB!.name}</strong>
                      {' '}with k = {k}
                      {m != null && <> · M = k·√(L₁·L₂) ≈ <strong>{formatEngineeringValue(m)}H</strong></>}
                    </span>
                  </div>
                ) : (
                  <div className="coupling-status-pill warning">
                    <span>
                      ⚠️ Both slots must reference Coupled Inductors — an unresolvable coupler is
                      ignored by the simulation
                      {availableCoupledInductors.length === 0 &&
                        ' (none on the sheet yet: place two LK_LKOP2 Coupled Inductors first)'}
                    </span>
                  </div>
                )}
              </div>
            );
          })()}

        {/* Dedicated Script / Function Block Editor */}
        {(component.type === CTRL_TYPE.SCRIPT ||
          component.type === CTRL_TYPE.LEGACY_JAVA_FUNCTION ||
          meta.name === 'CTRL_SCRIPT') ? (
          <ScriptBlockEditor
            component={component}
            onSetParameter={onSetParameter}
            onSetLabel={onSetLabel}
            debug={scriptDebug}
          />
        ) : (component.type === CTRL_TYPE.NATIVE_C || meta.name === 'C_NATIVE_C_FUNCTION') ? (
          <NativeCBlockEditor
            component={component}
            onSetParameter={onSetParameter}
            onSetLabel={onSetLabel}
            onAttachNativeLibrary={onAttachNativeLibrary}
            circuitFilePath={circuitFilePath}
          />
        ) : isTextboxComponent(component) ? (
          <TextboxEditor component={component} onSetParameter={onSetParameter} />
        ) : isConstantBlock(component) ? (() => {
          const valueDef: ParameterDef = meta.parameters[0] ?? {
            index: 0,
            key: 'param0',
            label: 'Value (k)',
            description: 'Constant output value',
            defaultValue: 1,
            unit: '',
          };
          const currentVal = (component.parameters[valueDef.key] as number) ?? valueDef.defaultValue;
          return (
            <ConstantBlockEditor
              component={component}
              valueDef={valueDef}
              onSetParameter={onSetParameter}
              renderNumericField={() => (
                <SemanticParameterField
                  key={`${component.name}:${valueDef.key}`}
                  componentName={component.name}
                  def={valueDef}
                  value={currentVal}
                  onCommit={(val) => onSetParameter(component.name, valueDef.key, val)}
                />
              )}
            />
          );
        })() : (
          meta.parameters.length > 0 && (() => {
            const visibleDefs = meta.parameters
              .filter((def) => isParameterVisible(def, component.parameters))
              .map((def) => resolveParameterDef(def, component.parameters));
            const groups = groupComponentParameters(visibleDefs);

            if (groups.length <= 1) {
              return (
                <div className="prop-section">
                  <div className="prop-section-title">
                    {component.family === 'CONTROL' ? 'Control Parameters' : component.family === 'THERM' ? 'Thermal Parameters' : 'Electrical Parameters'}
                  </div>
                  <div className="prop-fields-list">
                    {visibleDefs.map((resolved) => {
                      const currentVal =
                        (component.parameters[resolved.key] as number) ?? resolved.defaultValue;
                      return (
                        <SemanticParameterField
                          key={`${component.name}:${resolved.key}`}
                          componentName={component.name}
                          def={resolved}
                          value={currentVal}
                          onCommit={(val) => onSetParameter(component.name, resolved.key, val)}
                        />
                      );
                    })}
                  </div>
                </div>
              );
            }

            return (
              <div className="prop-section">
                <div className="prop-section-title">
                  {component.family === 'CONTROL' ? 'Control Parameters' : component.family === 'THERM' ? 'Thermal Parameters' : 'Electrical Parameters'}
                </div>
                <div className="prop-groups-stack">
                  {groups.map((grp) => {
                    const isCollapsed = Boolean(collapsedGroups[grp.id]);
                    return (
                      <div key={grp.id} className="prop-subgroup" data-testid={`prop-group-${grp.id}`}>
                        <button
                          type="button"
                          className="prop-subgroup-header"
                          aria-expanded={!isCollapsed}
                          onClick={() =>
                            setCollapsedGroups((prev) => ({ ...prev, [grp.id]: !prev[grp.id] }))
                          }
                        >
                          <span>{isCollapsed ? '▸' : '▾'} {grp.label}</span>
                          <span className="prop-subgroup-count">{grp.parameters.length}</span>
                        </button>
                        {!isCollapsed && (
                          <div className="prop-fields-list">
                            {grp.parameters.map((resolved) => {
                              const currentVal =
                                (component.parameters[resolved.key] as number) ?? resolved.defaultValue;
                              return (
                                <SemanticParameterField
                                  key={`${component.name}:${resolved.key}`}
                                  componentName={component.name}
                                  def={resolved}
                                  value={currentVal}
                                  onCommit={(val) => onSetParameter(component.name, resolved.key, val)}
                                />
                              );
                            })}
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </div>
            );
          })()
        )}

        {/* Oscilloscope Waveform Probing (meter-free virtual probes) */}
        {isCircuitPower && (
          <div className="prop-section virtual-probes-section">
            <div
              className="prop-section-title"
              style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}
            >
              <span>📈 Oscilloscope Probes</span>
              {onOpenScopeTab && (
                <button
                  type="button"
                  className="link-action-btn"
                  onClick={() => onOpenScopeTab(activeReg?.name || 'Scope')}
                  title="Open Oscilloscope View"
                >
                  View Scope ↗
                </button>
              )}
            </div>
            <div className="prop-desc-hint">
              Record and plot waveforms directly in the oscilloscope without canvas meters.
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, marginTop: 8 }}>
              <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontSize: 13 }}>
                <input
                  type="checkbox"
                  checked={isCurrentPlotted}
                  onChange={(e) => handleToggleSignal(currentSigName, 2, e.target.checked)}
                />
                <span>Plot Current: <strong>{currentSigName}</strong></span>
                {isCurrentPlotted && (
                  <span className="type-badge" style={{ marginLeft: 'auto', fontSize: 10 }}>Graph {currentGraph}</span>
                )}
              </label>
              <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontSize: 13 }}>
                <input
                  type="checkbox"
                  checked={isVoltagePlotted}
                  onChange={(e) => handleToggleSignal(voltageSigName, 1, e.target.checked)}
                />
                <span>Plot Voltage: <strong>{voltageSigName}</strong></span>
                {isVoltagePlotted && (
                  <span className="type-badge" style={{ marginLeft: 'auto', fontSize: 10 }}>Graph {voltageGraph}</span>
                )}
              </label>
            </div>
          </div>
        )}

        {/* Dedicated Scope Channels Inspector */}
        {isScope ? (
          <div className="prop-section scope-channels-section">
            <div className="prop-section-title">
              <span>Scope Channels ({component.inputLabels.length})</span>
              <div style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={() => {
                    const probeSignals: string[] = [];
                    allComponents?.forEach((comp) => {
                      if (isVoltmeterComponent(comp) || isAmmeterComponent(comp)) {
                        comp.outputLabels?.forEach((l) => {
                          if (l && l.trim() && l !== SENTINEL_UNSET && !probeSignals.includes(l.trim())) {
                            probeSignals.push(l.trim());
                          }
                        });
                      }
                    });
                    let nextIdx = component.inputLabels.length;
                    probeSignals.forEach((sig) => {
                      if (!component.inputLabels.includes(sig)) {
                        onSetLabel(component.name, 'x', nextIdx, sig);
                        nextIdx++;
                      }
                    });
                  }}
                  title="Auto-add all measurement probes to this scope"
                  style={{ fontSize: '11px', padding: '2px 6px' }}
                >
                  ⚡ Auto Probes
                </button>
                {onOpenScopeTab && (
                  <button
                    type="button"
                    className="link-action-btn"
                    onClick={() => onOpenScopeTab(component.name)}
                    title="Open Oscilloscope Viewer tab"
                  >
                    Open Scope Tab ↗
                  </button>
                )}
              </div>
            </div>
            <div className="prop-desc-hint">
              Select or type circuit signals recorded on each channel. Wires connected to scope pins bind signals automatically.
            </div>
            <div className="scope-channels-list">
              {(component.inputLabels.length > 0 ? component.inputLabels : ['']).map((lbl, idx) => {
                const color = CHANNEL_COLORS[idx % CHANNEL_COLORS.length];
                const terms = terminalPositions(component);
                const pin = terms.input[idx];
                const isWired = pin && wires
                  ? wires.some((w) => w.points.some((p) => Math.hypot(p[0] - pin.x, p[1] - pin.y) < 0.25))
                  : false;

                return (
                  <div key={idx} className="scope-channel-row">
                    <span
                      className="scope-channel-badge"
                      style={{ borderColor: color, color }}
                      title={`Oscilloscope Channel ${idx + 1}`}
                    >
                      CH{idx + 1}
                    </span>
                    <div className="terminal-input-wrap">
                      <input
                        type="text"
                        list="circuit-available-signals"
                        className="prop-input terminal-input"
                        value={lbl || ''}
                        placeholder={`Signal for CH${idx + 1} (e.g. uOUT, il1)`}
                        onChange={(e) => onSetLabel(component.name, 'x', idx, e.target.value)}
                      />
                      {isWired ? (
                        <span
                          style={{
                            fontSize: '9px',
                            color: '#38bdf8',
                            background: '#0f172a',
                            border: '1px solid #0284c7',
                            borderRadius: '3px',
                            padding: '1px 5px',
                            marginRight: '4px',
                            whiteSpace: 'nowrap',
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '2px',
                          }}
                          title="Physically wired on the schematic"
                        >
                          ⚡ Wired
                        </span>
                      ) : lbl ? (
                        <span
                          style={{
                            fontSize: '9px',
                            color: '#a78bfa',
                            background: '#1e1b4b',
                            border: '1px solid #6366f1',
                            borderRadius: '3px',
                            padding: '1px 5px',
                            marginRight: '4px',
                            whiteSpace: 'nowrap',
                            display: 'inline-flex',
                            alignItems: 'center',
                            gap: '2px',
                          }}
                          title="Virtual signal tap (no physical wire needed)"
                        >
                          📡 Virtual Tap
                        </span>
                      ) : null}
                      {lbl && (
                        <button
                          type="button"
                          className="terminal-clear-btn"
                          title="Clear channel signal"
                          onClick={() => onSetLabel(component.name, 'x', idx, '')}
                        >
                          ✕
                        </button>
                      )}
                    </div>
                    {component.inputLabels.length > 1 && onRemoveLabel && (
                      <button
                        type="button"
                        className="channel-remove-btn"
                        title={`Remove Channel ${idx + 1}`}
                        onClick={() => onRemoveLabel(component.name, 'x', idx)}
                      >
                        ✕
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
            <button
              type="button"
              className="add-channel-btn"
              onClick={() => {
                const nextIdx = component.inputLabels.length;
                onSetLabel(component.name, 'x', nextIdx, '');
              }}
            >
              + Add Channel (CH{component.inputLabels.length + 1})
            </button>
          </div>
        ) : !isTextboxComponent(component) && !isCodeBlockComponent(component) ? (
          /* General Component Terminal Net Labels */
          <div className="prop-section">
            <div className="prop-section-title">Terminal Net Labels</div>
            <div className="prop-desc-hint">
              Assign net names to connect terminals across the circuit without wires.
            </div>
            <div className="terminal-labels-list">
              {Array.from({
                length: Math.max(
                  pinCounts.inputCount,
                  meta.terminals?.input?.length ?? 0,
                  component.inputLabels.length,
                ),
              }).map((_, idx) => {
                const terminalDef = meta.terminals?.input?.[idx];
                const sideLabel =
                  terminalDef?.label ||
                  (pinCounts.inputCount > 1 ? `In ${idx + 1}` : 'Input / T1');
                const desc = terminalDef?.description || `Input Terminal ${idx + 1}`;
                const currentLabel = component.inputLabels[idx] || '';
                return (
                  <TerminalLabelRow
                    key={`in-${idx}`}
                    sideLabel={sideLabel}
                    desc={desc}
                    currentLabel={currentLabel}
                    datalistId="circuit-available-signals"
                    onCommit={(lbl) => onSetLabel(component.name, 'x', idx, lbl)}
                  />
                );
              })}
              {Array.from({
                length: Math.max(
                  pinCounts.outputCount,
                  meta.terminals?.output?.length ?? 0,
                  component.outputLabels.length,
                ),
              }).map((_, idx) => {
                const terminalDef = meta.terminals?.output?.[idx];
                const sideLabel =
                  terminalDef?.label ||
                  (pinCounts.outputCount > 1 ? `Out ${idx + 1}` : 'Output / T2');
                const desc = terminalDef?.description || `Output Terminal ${idx + 1}`;
                const currentLabel = component.outputLabels[idx] || '';
                return (
                  <TerminalLabelRow
                    key={`out-${idx}`}
                    sideLabel={sideLabel}
                    desc={desc}
                    currentLabel={currentLabel}
                    datalistId="circuit-available-signals"
                    onCommit={(lbl) => onSetLabel(component.name, 'y', idx, lbl)}
                  />
                );
              })}
            </div>
          </div>
        ) : null}

        <datalist id="circuit-available-signals">
          {availableSignals.map((sig) => (
            <option key={sig} value={sig} />
          ))}
        </datalist>

        <datalist id="circuit-node-signals">
          {availableNodeSignals.map((sig) => (
            <option key={sig} value={sig} />
          ))}
        </datalist>
      </div>
    </div>
  );
}

/**
 * Individual engineering parameter field with SI notation support.
 */
function SemanticParameterField({
  componentName,
  def,
  value,
  onCommit,
}: {
  componentName?: string;
  def: ParameterDef;
  value: number;
  onCommit: (val: number) => void;
}) {
  const [text, setText] = useState(() => formatEngineeringValue(value));
  const [isEditing, setIsEditing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [sliderOpen, setSliderOpen] = useState(false);
  const [sliderLog, setSliderLog] = useState<boolean>(() => {
    if (!componentName) return false;
    try {
      return localStorage.getItem(`gecko-slider-log:${componentName}:${def.key}`) === 'true';
    } catch {
      return false;
    }
  });
  const inputRef = useRef<HTMLInputElement>(null);
  const stepAnchorRef = useRef<number>(value);

  useEffect(() => {
    stepAnchorRef.current = value;
    if (!isEditing) {
      setText(formatEngineeringValue(value));
    }
  }, [value, isEditing]);

  const defaultNum = typeof def.defaultValue === 'number' ? def.defaultValue : Number(def.defaultValue);
  const isModified =
    Number.isFinite(defaultNum) &&
    Number.isFinite(value) &&
    Math.abs(value - defaultNum) > 1e-12 * Math.max(1, Math.abs(defaultNum));

  const applySteppedValue = useCallback(
    (
      dir: 1 | -1,
      mods: { shiftKey?: boolean; ctrlKey?: boolean; metaKey?: boolean; altKey?: boolean },
    ) => {
      const mode: StepMode = mods.altKey
        ? 'e24'
        : mods.shiftKey
          ? 'coarse'
          : mods.ctrlKey || mods.metaKey
            ? 'fine'
            : '125';
      const parsedText = parseEngineeringValue(text);
      const base =
        isEditing && parsedText !== null && Number.isFinite(parsedText)
          ? parsedText
          : Number.isFinite(stepAnchorRef.current)
            ? stepAnchorRef.current
            : value;
      const next = stepEngineeringValue(base, dir, mode, def.min, def.max);
      stepAnchorRef.current = next;
      setError(null);
      onCommit(next);
      setText(isEditing ? String(next) : formatEngineeringValue(next));
    },
    [def.max, def.min, isEditing, onCommit, text, value],
  );

  const applySteppedRef = useRef(applySteppedValue);
  applySteppedRef.current = applySteppedValue;

  useEffect(() => {
    const el = inputRef.current;
    if (!el) return;
    const onNativeWheel = (e: WheelEvent) => {
      if (document.activeElement !== el) return;
      e.preventDefault();
      applySteppedRef.current(e.deltaY < 0 ? 1 : -1, e);
    };
    el.addEventListener('wheel', onNativeWheel, { passive: false });
    return () => {
      el.removeEventListener('wheel', onNativeWheel);
    };
  }, []);

  const [sliderAnchorValue, setSliderAnchorValue] = useState<number>(value);

  const sliderBounds = useMemo(() => {
    const base =
      Number.isFinite(sliderAnchorValue) && sliderAnchorValue !== 0
        ? Math.abs(sliderAnchorValue)
        : Number.isFinite(defaultNum) && defaultNum !== 0
          ? Math.abs(defaultNum)
          : 1;
    const min = def.min !== undefined ? def.min : sliderLog ? Math.max(1e-12, base * 0.1) : 0;
    const max = def.max !== undefined ? def.max : Math.max(min + 1e-9, base * 5);
    return { min, max };
  }, [sliderAnchorValue, defaultNum, def.min, def.max, sliderLog]);

  const handleCommit = () => {
    setIsEditing(false);
    const parsed = parseEngineeringValue(text);
    if (parsed === null || !Number.isFinite(parsed)) {
      setError(`"${text}" is not a valid number — try e.g. 4.7, 10k, 4k7, 100n`);
      return;
    }
    if (def.min !== undefined && parsed < def.min) {
      setError(`Minimum is ${formatEngineeringValue(def.min)}${def.unit ? ' ' + def.unit : ''}`);
      return;
    }
    if (def.max !== undefined && parsed > def.max) {
      setError(`Maximum is ${formatEngineeringValue(def.max)}${def.unit ? ' ' + def.unit : ''}`);
      return;
    }
    setError(null);
    if (parsed !== value) {
      onCommit(parsed);
      setText(formatEngineeringValue(parsed));
    } else {
      setText(formatEngineeringValue(value));
    }
  };

  return (
    <div className="prop-field">
      <div className="prop-field-header">
        <label className="prop-label" title={def.description}>
          {def.label}
        </label>
        <div className="prop-field-header-right">
          {isModified && !def.options && (
            <button
              type="button"
              className="prop-reset-btn"
              data-testid={`prop-reset-${def.key}`}
              aria-label={`Reset ${def.label} to default`}
              onClick={() => {
                setError(null);
                onCommit(defaultNum);
              }}
              title={`Reset to default (${formatEngineeringValue(defaultNum)}${def.unit ? ' ' + def.unit : ''})`}
            >
              ↺
            </button>
          )}
          {!def.options && (
            <button
              type="button"
              className={`prop-slider-toggle-btn${sliderOpen ? ' active' : ''}`}
              data-testid={`prop-slider-toggle-${def.key}`}
              aria-expanded={sliderOpen}
              aria-label={`Toggle live tuning slider for ${def.label}`}
              onClick={() => {
                setSliderOpen((p) => {
                  const next = !p;
                  if (next) setSliderAnchorValue(value);
                  return next;
                });
              }}
              title="Toggle live tuning slider"
            >
              ⇕
            </button>
          )}
          {def.unit && <span className="prop-unit-badge">{def.unit}</span>}
        </div>
      </div>

      {def.options ? (
        <>
          <select
            className="prop-select"
            value={Number(value)}
            onChange={(e) => onCommit(Number(e.target.value))}
          >
            {def.options.map((opt) => (
              <option key={opt.value} value={opt.value} title={opt.hint}>
                {opt.label}
              </option>
            ))}
          </select>
          {(() => {
            const selected = def.options.find((opt) => opt.value === Number(value));
            return selected?.hint ? (
              <div className="prop-desc-hint" style={{ margin: '2px 0 0 0' }}>
                {selected.hint}
              </div>
            ) : null;
          })()}
        </>
      ) : (
        <>
          <div className="prop-input-wrap">
            <input
              ref={inputRef}
              type="text"
              className={error ? 'prop-input prop-input-error' : 'prop-input'}
              value={text}
              title={
                error ??
                'Type value (e.g. 10k, 4u7) · Arrow Up/Down or Wheel when focused: 1-2-5, Shift: ×10, Ctrl: ±1%, Alt: E24'
              }
              onFocus={() => {
                setIsEditing(true);
                setError(null);
                setText(String(value));
              }}
              onChange={(e) => setText(e.target.value)}
              onBlur={handleCommit}
              onKeyDown={(e) => {
                if (e.key === 'ArrowUp') {
                  e.preventDefault();
                  applySteppedValue(1, e);
                } else if (e.key === 'ArrowDown') {
                  e.preventDefault();
                  applySteppedValue(-1, e);
                } else if (e.key === 'Enter') {
                  handleCommit();
                } else if (e.key === 'Escape') {
                  setIsEditing(false);
                  setError(null);
                  setText(formatEngineeringValue(value));
                }
              }}
            />
            {/* Quick multiplier buttons */}
            <div className="prop-stepper-actions">
              <button
                type="button"
                className="step-btn"
                onClick={() => onCommit(value * 10)}
                title="Multiply by 10 (×10)"
              >
                ×10
              </button>
              <button
                type="button"
                className="step-btn"
                onClick={() => onCommit(value / 10)}
                title="Divide by 10 (÷10)"
              >
                ÷10
              </button>
            </div>
          </div>
          {sliderOpen && (
            <div className="prop-live-slider-row" data-testid={`prop-slider-${def.key}`}>
              <input
                type="range"
                aria-label={def.label}
                className="prop-live-slider"
                min={sliderLog ? Math.log10(Math.max(1e-12, sliderBounds.min)) : sliderBounds.min}
                max={
                  sliderLog
                    ? Math.log10(Math.max(Math.max(1e-12, sliderBounds.min) * 1.1, sliderBounds.max))
                    : sliderBounds.max
                }
                step={sliderLog ? 0.01 : Math.max(1e-12, (sliderBounds.max - sliderBounds.min) / 100)}
                value={
                  sliderLog
                    ? Math.log10(Math.max(1e-12, Math.min(sliderBounds.max, Math.max(sliderBounds.min, value || sliderBounds.min))))
                    : Math.min(sliderBounds.max, Math.max(sliderBounds.min, value))
                }
                onChange={(e) => {
                  const raw = Number(e.target.value);
                  let next = sliderLog ? Number(Math.pow(10, raw).toPrecision(4)) : Number(raw.toPrecision(4));
                  if (def.min !== undefined && next < def.min) next = def.min;
                  if (def.max !== undefined && next > def.max) next = def.max;
                  onCommit(next);
                }}
              />
              <button
                type="button"
                className={`prop-slider-mode-btn${sliderLog ? ' active' : ''}`}
                onClick={() => {
                  const next = !sliderLog;
                  setSliderLog(next);
                  if (componentName) {
                    try {
                      localStorage.setItem(`gecko-slider-log:${componentName}:${def.key}`, String(next));
                    } catch {
                      /* storage unavailable */
                    }
                  }
                }}
                title="Toggle Linear / Logarithmic slider scale"
              >
                {sliderLog ? 'Log' : 'Lin'}
              </button>
            </div>
          )}
          {error && <div className="prop-field-error">{error}</div>}
        </>
      )}
    </div>
  );
}

/**
 * Terminal Net Label Editor Row.
 */
function TerminalLabelRow({
  sideLabel,
  desc,
  currentLabel,
  datalistId,
  onCommit,
}: {
  sideLabel: string;
  desc: string;
  currentLabel: string;
  datalistId?: string;
  onCommit: (lbl: string) => void;
}) {
  const [label, setLabel] = useState(currentLabel);

  useEffect(() => {
    setLabel(currentLabel);
  }, [currentLabel]);

  const handleCommit = () => {
    const trimmed = label.trim();
    if (trimmed !== currentLabel) {
      onCommit(trimmed);
    }
  };

  return (
    <div className="terminal-row">
      <div className="terminal-meta" title={desc}>
        <span className="terminal-badge">{sideLabel}</span>
        {desc && desc !== sideLabel && (
          <span className="terminal-desc-text" title={desc}>
            {desc}
          </span>
        )}
      </div>
      <div className="terminal-input-wrap">
        <input
          type="text"
          list={datalistId}
          className="prop-input terminal-input"
          value={label}
          onChange={(e) => setLabel(e.target.value)}
          onBlur={handleCommit}
          onKeyDown={(e) => e.key === 'Enter' && handleCommit()}
          placeholder="Net name (e.g. V_out, GND)"
        />
        {label && (
          <button
            type="button"
            className="terminal-clear-btn"
            onClick={() => {
              setLabel('');
              onCommit('');
            }}
            title="Clear net label"
          >
            ✕
          </button>
        )}
      </div>
    </div>
  );
}

/**
 * Modern programmable Script / Function Block editor with syntax-highlighted
 * code editor, breakpoint gutter, debug toolbar (continue/step), variable
 * watch panel, terminal count adjustment, syntax quick-help, and live
 * validation. The debug parts are only rendered when a scriptDebug session
 * is provided.
 */
function ScriptBlockEditor({
  component,
  onSetParameter,
  onSetLabel,
  debug,
}: {
  component: EditorComponent;
  onSetParameter: (name: string, key: string, value: number | string) => void;
  onSetLabel: (component: string, side: 'x' | 'y', indexOrLabel: number | string, maybeLabel?: string) => void;
  debug?: ScriptDebugPanelState;
}) {
  const { code, setCode, inCount, setInCount, outCount, setOutCount } =
    useScriptBlockEditorState(component);
  const [syntaxOpen, setSyntaxOpen] = useState(false);
  const [isSaved, setIsSaved] = useState(false);
  const blockConfig = useMemo(() => parseControlBlockConfig(component), [component]);
  const handleChangeConfig = (next: ControlBlockConfig) => {
    onSetParameter(component.name, BLOCK_CONFIG_PARAM_KEY, serializeControlBlockConfig(next));
  };

  const breakpoints = debug?.breakpoints[component.name] ?? [];
  const simActive = debug?.status === 'RUNNING' || debug?.status === 'PAUSED';
  const debugPausedAnywhere = isDebugPausedAnywhere(debug);

  // This block's pause and watch snapshots resolved via the shared helpers
  // (SSE pause first, polled state as fallback)
  const pausedSnapshot: ScriptDebugSnapshot | null = resolveScriptPauseSnapshot(debug, component.name);
  const watchSnapshot: ScriptDebugSnapshot | null = resolveScriptWatchSnapshot(debug, component.name);

  const watchRows = useMemo(
    () => (watchSnapshot ? buildScriptWatchRows(watchSnapshot) : []),
    [watchSnapshot],
  );

  const handleInCountChange = (val: number) => {
    const clamped = clampInputTerminalCount(val);
    setInCount(clamped);
    onSetParameter(component.name, 'anzXIN', clamped);
  };

  const handleOutCountChange = (val: number) => {
    const clamped = clampOutputTerminalCount(val);
    setOutCount(clamped);
    onSetParameter(component.name, 'anzYOUT', clamped);
  };

  const handleApply = () => {
    onSetParameter(component.name, 'sourceCode', code);
    onSetParameter(component.name, 'anzXIN', inCount);
    onSetParameter(component.name, 'anzYOUT', outCount);
    setIsSaved(true);
    setTimeout(() => setIsSaved(false), 2000);
  };

  return (
    <div className="prop-section script-block-editor">
      <div className="prop-section-title" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span>Script / Function Logic</span>
        <button
          type="button"
          className="btn-script-syntax-help"
          onClick={() => setSyntaxOpen(!syntaxOpen)}
          style={{
            fontSize: '11px',
            background: 'none',
            border: '1px solid var(--border-subtle, #374151)',
            borderRadius: '4px',
            color: 'var(--accent-primary, #60a5fa)',
            cursor: 'pointer',
            padding: '2px 6px',
          }}
        >
          {syntaxOpen ? 'Hide Help' : 'Cheat Sheet'}
        </button>
      </div>

      {syntaxOpen && (
        <div
          className="script-syntax-cheatsheet"
          style={{
            background: 'var(--surface-sunken, #1e293b)',
            color: 'var(--text-primary, #f8fafc)',
            padding: '10px 12px',
            borderRadius: '6px',
            fontSize: '11px',
            marginBottom: '10px',
            border: '1px solid var(--border-subtle, #334155)',
            lineHeight: 1.6,
          }}
        >
          <div style={{ color: 'var(--text-primary, #f8fafc)' }}><strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Inputs:</strong> <code style={{ color: '#fbbf24', background: 'rgba(251,191,36,0.1)', padding: '1px 4px', borderRadius: '3px' }}>xIN[0]</code>, <code style={{ color: '#fbbf24', background: 'rgba(251,191,36,0.1)', padding: '1px 4px', borderRadius: '3px' }}>u1</code></div>
          <div style={{ color: 'var(--text-primary, #f8fafc)' }}><strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Outputs:</strong> <code style={{ color: '#4ade80', background: 'rgba(74,222,128,0.1)', padding: '1px 4px', borderRadius: '3px' }}>yOUT[0]</code>, <code style={{ color: '#4ade80', background: 'rgba(74,222,128,0.1)', padding: '1px 4px', borderRadius: '3px' }}>y1</code></div>
          <div style={{ color: 'var(--text-primary, #f8fafc)' }}><strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Time:</strong> <code style={{ color: '#a78bfa', background: 'rgba(167,139,250,0.1)', padding: '1px 4px', borderRadius: '3px' }}>t</code> (s), <code style={{ color: '#a78bfa', background: 'rgba(167,139,250,0.1)', padding: '1px 4px', borderRadius: '3px' }}>dt</code> (step)</div>
          <div style={{ color: 'var(--text-primary, #f8fafc)' }}><strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Math:</strong> <code style={{ color: '#38bdf8' }}>sin, cos, sqrt, abs, pow, min, max, PI</code></div>
          <div style={{ color: 'var(--text-primary, #f8fafc)' }}><strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Logic:</strong> <code style={{ color: '#38bdf8' }}>if (cond) &#123; ... &#125; else &#123; ... &#125;</code>, <code style={{ color: '#38bdf8' }}>? :</code></div>
          <div style={{ color: '#94a3b8', marginTop: '4px', fontStyle: 'italic' }}>State variables automatically persist across simulation time steps.</div>
        </div>
      )}

      <div style={{ marginBottom: '10px' }}>
        <ControlBlockPinsEditor
          compact
          component={component}
          inCount={inCount}
          outCount={outCount}
          config={blockConfig}
          onChangeConfig={handleChangeConfig}
          onInCountChange={handleInCountChange}
          onOutCountChange={handleOutCountChange}
          onInsertToken={(tok) => {
            const nextCode = code ? `${code}\n${tok}` : tok;
            setCode(nextCode);
            onSetParameter(component.name, 'sourceCode', nextCode);
          }}
          onSetLabel={onSetLabel}
        />
      </div>

      <div className="prop-field">
        <label className="prop-label">Formula / Code (executed each dt)</label>
        <ScriptCodeEditor
          value={code}
          onChange={setCode}
          breakpoints={breakpoints}
          onToggleBreakpoint={(line) => debug?.onToggleBreakpoint(component.name, line)}
          pausedLine={pausedSnapshot?.line ?? null}
          onBlur={handleApply}
        />
      </div>

      {debug && (
        <div className="script-debug-bar">
          <span
            className="script-debug-breakpoint-hint"
            title="Click a line number in the gutter to toggle a breakpoint"
          >
            {breakpoints.length > 0
              ? `⏺ ${breakpoints.length} breakpoint${breakpoints.length > 1 ? 's' : ''}`
              : 'Click a line number to add a breakpoint'}
          </span>
          {pausedSnapshot && (
            <span className="script-debug-paused-info">
              Paused at line {pausedSnapshot.line} · t = {formatEngineeringValue(pausedSnapshot.time)} s
            </span>
          )}
          <div className="script-debug-actions">
            <button
              type="button"
              className="script-debug-btn"
              onClick={debug.onDebugResume}
              disabled={!debugPausedAnywhere}
              title="Continue until the next breakpoint"
            >
              ▶ Continue
            </button>
            <button
              type="button"
              className="script-debug-btn"
              onClick={debug.onDebugStep}
              disabled={!debugPausedAnywhere}
              title="Execute one statement, then pause again"
            >
              ↳ Step
            </button>
          </div>
        </div>
      )}

      {debug && simActive && (
        <div className="script-watch-panel">
          <div className="script-watch-title">Watch</div>
          {watchRows.length > 0 ? (
            <div className="script-watch-table">
              {watchRows.map((row) => (
                <div key={row.name} className="script-watch-row" title={row.hint}>
                  <span className="script-watch-name">{row.name}</span>
                  <span className="script-watch-value">{formatEngineeringValue(row.value)}</span>
                </div>
              ))}
            </div>
          ) : (
            <div className="script-watch-empty">Waiting for simulation state…</div>
          )}
        </div>
      )}

      <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '6px' }}>
        <button
          type="button"
          onClick={handleApply}
          className="action-btn"
          style={{
            fontSize: '12px',
            padding: '4px 12px',
            backgroundColor: isSaved ? '#16a34a' : 'var(--accent-primary, #3b82f6)',
            color: '#fff',
            border: 'none',
            borderRadius: '4px',
            cursor: 'pointer',
            fontWeight: 500,
            transition: 'background-color 0.2s',
          }}
        >
          {isSaved ? '✓ Applied' : 'Apply Script'}
        </button>
      </div>
    </div>
  );
}

/**
 * Inspector and live editor for Markdown Documentation notes (TEXTBOX / NOTE).
 * Supports Markdown formatting, width/height grid sizing, and quick syntax insertion.
 */
export function TextboxEditor({
  component,
  onSetParameter,
}: {
  component: EditorComponent;
  onSetParameter: (name: string, key: string, value: number | string) => void;
}) {
  const initialText =
    typeof component.parameters?.text === 'string'
      ? component.parameters.text
      : '# Documentation\n\nEnter markdown notes here.';
  const [text, setText] = useState(initialText);
  const [isSaved, setIsSaved] = useState(false);
  const [cheatsheetOpen, setCheatsheetOpen] = useState(false);

  useEffect(() => {
    setText(
      typeof component.parameters?.text === 'string'
        ? component.parameters.text
        : '# Documentation\n\nEnter markdown notes here.',
    );
  }, [component.parameters?.text]);

  const width =
    typeof component.parameters?.width === 'number'
      ? component.parameters.width
      : 24;
  const height =
    typeof component.parameters?.height === 'number'
      ? component.parameters.height
      : 14;

  const handleApply = () => {
    onSetParameter(component.name, 'text', text);
    setIsSaved(true);
    setTimeout(() => setIsSaved(false), 2000);
  };

  const insertSnippet = (before: string, after: string = '') => {
    const textarea = document.getElementById('textbox-markdown-area') as HTMLTextAreaElement | null;
    if (!textarea) return;
    const start = textarea.selectionStart;
    const end = textarea.selectionEnd;
    const selected = text.substring(start, end);
    const replacement = `${before}${selected || 'text'}${after}`;
    const newText = text.substring(0, start) + replacement + text.substring(end);
    setText(newText);
    onSetParameter(component.name, 'text', newText);
    setTimeout(() => {
      textarea.focus();
      textarea.setSelectionRange(
        start + before.length,
        start + before.length + (selected ? selected.length : 4),
      );
    }, 0);
  };

  return (
    <div className="prop-section textbox-editor-section">
      <div
        className="prop-section-title"
        style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}
      >
        <span>📝 Markdown Documentation Note</span>
        <button
          type="button"
          className="link-action-btn"
          onClick={() => setCheatsheetOpen(!cheatsheetOpen)}
          style={{ fontSize: '11px' }}
        >
          {cheatsheetOpen ? 'Hide Help ▲' : 'Markdown Help ▼'}
        </button>
      </div>

      {cheatsheetOpen && (
        <div
          className="markdown-syntax-cheatsheet"
          style={{
            background: 'var(--surface-sunken, #1e293b)',
            color: 'var(--text-primary, #f8fafc)',
            padding: '10px 12px',
            borderRadius: '6px',
            fontSize: '11px',
            marginBottom: '10px',
            border: '1px solid var(--border-subtle, #334155)',
            lineHeight: 1.6,
          }}
        >
          <div>
            <strong style={{ color: 'var(--accent-primary, #38bdf8)' }}># Headings:</strong>{' '}
            <code># Title</code>, <code>## Section</code>, <code>### Subtitle</code>
          </div>
          <div>
            <strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Formatting:</strong>{' '}
            <code>**bold**</code>, <code>*italic*</code>, <code>`code`</code>
          </div>
          <div>
            <strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Lists:</strong>{' '}
            <code>- Bullet point</code> or <code>1. Numbered item</code>
          </div>
          <div>
            <strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Quotes & Rules:</strong>{' '}
            <code>&gt; Quote / Tip</code>, <code>---</code> for divider
          </div>
          <div>
            <strong style={{ color: 'var(--accent-primary, #38bdf8)' }}>Tables:</strong>{' '}
            <code>| Param | Value |</code> followed by <code>|---|---|</code>
          </div>
        </div>
      )}

      {/* Sizing Grid: Width & Height */}
      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px', marginBottom: '10px' }}>
        <div className="prop-field">
          <label className="prop-label">Box Width (grid units)</label>
          <input
            type="number"
            min={8}
            max={80}
            step={1}
            className="prop-input"
            value={width}
            onChange={(e) => {
              const val = Math.max(8, Math.min(80, parseInt(e.target.value, 10) || 24));
              onSetParameter(component.name, 'width', val);
            }}
          />
        </div>
        <div className="prop-field">
          <label className="prop-label">Box Height (grid units)</label>
          <input
            type="number"
            min={4}
            max={60}
            step={1}
            className="prop-input"
            value={height}
            onChange={(e) => {
              const val = Math.max(4, Math.min(60, parseInt(e.target.value, 10) || 14));
              onSetParameter(component.name, 'height', val);
            }}
          />
        </div>
      </div>

      {/* Quick Syntax Toolbar */}
      <div style={{ display: 'flex', gap: '4px', flexWrap: 'wrap', marginBottom: '6px' }}>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('## ', '')}
          title="Insert Heading"
        >
          H2
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('**', '**')}
          title="Bold text"
        >
          <b>B</b>
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('*', '*')}
          title="Italic text"
        >
          <i>I</i>
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('`', '`')}
          title="Inline code"
        >
          &lt;/&gt;
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('- ', '')}
          title="Bullet list"
        >
          • List
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('> ', '')}
          title="Blockquote / Note"
        >
          ❝ Note
        </button>
        <button
          type="button"
          className="secondary-btn"
          style={{ padding: '2px 6px', fontSize: '11px' }}
          onClick={() => insertSnippet('| Param | Value |\n|---|---|\n| ', ' |')}
          title="Table"
        >
          ⊞ Table
        </button>
      </div>

      <div className="prop-field">
        <label className="prop-label" htmlFor="textbox-markdown-area">
          Markdown Documentation Content
        </label>
        <textarea
          id="textbox-markdown-area"
          className="prop-input"
          style={{
            minHeight: '220px',
            fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
            fontSize: '12px',
            lineHeight: '1.5',
            resize: 'vertical',
            padding: '8px',
            whiteSpace: 'pre-wrap',
          }}
          value={text}
          onChange={(e) => {
            setText(e.target.value);
            onSetParameter(component.name, 'text', e.target.value);
          }}
          onBlur={handleApply}
          placeholder="# Circuit Description&#10;&#10;Explain topology, specs, control principles..."
        />
      </div>

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: '6px' }}>
        <span style={{ fontSize: '11px', color: '#94a3b8' }}>
          Rendered directly on schematic sheet
        </span>
        <button
          type="button"
          onClick={handleApply}
          className="action-btn"
          style={{
            fontSize: '12px',
            padding: '4px 12px',
            backgroundColor: isSaved ? '#16a34a' : 'var(--accent-primary, #3b82f6)',
            color: '#fff',
            border: 'none',
            borderRadius: '4px',
            cursor: 'pointer',
            fontWeight: 500,
            transition: 'background-color 0.2s',
          }}
        >
          {isSaved ? '✓ Applied' : 'Apply Text'}
        </button>
      </div>
    </div>
  );
}

/**
 * Dedicated inspector section for NativeC (typ 88) firmware-in-the-loop blocks:
 * string path to the compiled .dll/.so/.dylib and dynamic input/output pin counts.
 */
function NativeCBlockEditor({
  component,
  onSetParameter,
  onSetLabel,
  onAttachNativeLibrary,
  circuitFilePath,
}: {
  component: EditorComponent;
  onSetParameter: (componentName: string, paramKey: string, value: string | number) => void;
  onSetLabel: (component: string, side: 'x' | 'y', indexOrLabel: number | string, maybeLabel?: string) => void;
  onAttachNativeLibrary?: (
    componentName: string,
    file: File | OpenFilePayload,
  ) => boolean | void | Promise<boolean | void>;
  circuitFilePath?: string | null;
}) {
  const storedPath = String(
    component.parameters['libraryPath'] ?? component.parameters['nativeCLibrary'] ?? '',
  );
  const [libraryPath, setLibraryPath] = useState(storedPath);
  const { inputCount, outputCount } = resolveComponentPinCounts(component);
  const [inCount, setInCount] = useState(inputCount);
  const [outCount, setOutCount] = useState(outputCount);
  const [isSaved, setIsSaved] = useState(false);
  const [attachFeedback, setAttachFeedback] = useState(false);
  const [attachError, setAttachError] = useState<string | null>(null);
  const [headerModalOpen, setHeaderModalOpen] = useState(false);
  const libFileInputRef = useRef<HTMLInputElement>(null);
  const blockConfig = useMemo(() => parseControlBlockConfig(component), [component]);
  const handleChangeConfig = (next: ControlBlockConfig) => {
    onSetParameter(component.name, BLOCK_CONFIG_PARAM_KEY, serializeControlBlockConfig(next));
  };

  useEffect(() => {
    setLibraryPath(storedPath);
  }, [component.name, storedPath]);

  useEffect(() => {
    setInCount(inputCount);
    setOutCount(outputCount);
  }, [component.name, inputCount, outputCount]);

  const commitLibraryPath = () => {
    const trimmed = libraryPath.trim();
    setLibraryPath(trimmed);
    if (trimmed !== storedPath) {
      onSetParameter(component.name, 'libraryPath', trimmed);
    }
    setIsSaved(true);
    setTimeout(() => setIsSaved(false), 1200);
  };

  return (
    <div className="prop-section">
      <div className="prop-section-title" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span>Native C/C++ Shared Library</span>
        <button
          type="button"
          className="btn-secondary"
          style={{ fontSize: 11, padding: '2px 8px' }}
          onClick={() => setHeaderModalOpen(true)}
        >
          Generate .h...
        </button>
      </div>
      {headerModalOpen && (
        <NativeCHeaderModal
          blockName={component.name}
          inputLabels={resolvePortNames(component.inputLabels, blockConfig.inputPins, inCount, 'in')}
          outputLabels={resolvePortNames(component.outputLabels, blockConfig.outputPins, outCount, 'out')}
          execMode={Math.round(Number(component.parameters?.execMode ?? component.parameters?.param3 ?? 0))}
          slowTaskMode={Math.round(Number(component.parameters?.slowTaskMode ?? component.parameters?.param7 ?? 0))}
          blockConfig={blockConfig}
          onChangeConfig={handleChangeConfig}
          onClose={() => setHeaderModalOpen(false)}
        />
      )}

      <div className="prop-fields-list" style={{ marginBottom: '8px' }}>
        <div className="prop-field">
          <label className="prop-label" htmlFor="nativec-library-path">
            Library Path (.dll / .so / .dylib)
          </label>
          <div style={{ display: 'flex', gap: '6px', alignItems: 'center' }}>
            <input
              id="nativec-library-path"
              type="text"
              className="prop-input"
              style={{ flex: 1 }}
              value={libraryPath}
              placeholder="e.g. buck_ctrl.dll or C:/path/to/ctrl.dll"
              onChange={(e) => setLibraryPath(e.target.value)}
              onBlur={commitLibraryPath}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.currentTarget.blur();
                }
              }}
            />
            {onAttachNativeLibrary && (
              <>
                <button
                  type="button"
                  className="secondary-btn"
                  style={{ whiteSpace: 'nowrap', fontSize: '11px', padding: '5px 8px' }}
                  onClick={async () => {
                    setAttachError(null);
                    if (!canUseNativeLibraryDialog()) {
                      libFileInputRef.current?.click();
                      return;
                    }
                    if (onAttachNativeLibrary) {
                      const picked = await openNativeLibraryNative(circuitFilePath);
                      if (picked.status === 'cancelled') return;
                      if (picked.status === 'error') {
                        setAttachError(picked.message);
                        return;
                      }
                      if (picked.status === 'picked') {
                        const targetPath = resolveNativeLibraryPath(
                          circuitFilePath,
                          picked.payload.path,
                          picked.payload.name,
                        );
                        const ok = await onAttachNativeLibrary(component.name, picked.payload);
                        if (ok === false) {
                          setAttachError(`Failed to attach ${picked.payload.name}`);
                          return;
                        }
                        setLibraryPath(targetPath);
                        setAttachFeedback(true);
                        setTimeout(() => setAttachFeedback(false), 1600);
                        return;
                      }
                      // Command unavailable (remote browser or older desktop binary): use the file input fallback below.
                    }
                    libFileInputRef.current?.click();
                  }}
                  title="Upload / attach .dll, .so, or .dylib to this browser session"
                >
                  {attachFeedback ? '✓ Attached' : 'Attach…'}
                </button>
                <input
                  ref={libFileInputRef}
                  type="file"
                  accept=".dll,.so,.dylib"
                  hidden
                  onChange={async (e) => {
                    const file = e.target.files?.[0];
                    e.target.value = '';
                    if (!file) return;
                    setAttachError(null);
                    const ok = await onAttachNativeLibrary(component.name, file);
                    if (ok === false) {
                      setAttachError(`Failed to attach ${file.name}`);
                      return;
                    }
                    setLibraryPath(file.name);
                    setAttachFeedback(true);
                    setTimeout(() => setAttachFeedback(false), 1600);
                  }}
                />
              </>
            )}
          </div>
          {attachError && (
            <span style={{ fontSize: 11, color: '#f87171' }} role="alert">
              {attachError}
            </span>
          )}
          <span className="prop-desc">
            Relative paths resolve next to the <code>.ipes</code> file (desktop), or use <strong>Attach…</strong> in browser mode.
          </span>
        </div>

        <ControlBlockPinsEditor
          compact
          component={component}
          inCount={inCount}
          outCount={outCount}
          config={blockConfig}
          onChangeConfig={handleChangeConfig}
          onInCountChange={(next) => {
            const v = clampInputTerminalCount(next);
            setInCount(v);
            onSetParameter(component.name, 'anzXIN', v);
          }}
          onOutCountChange={(next) => {
            const v = clampOutputTerminalCount(next);
            setOutCount(v);
            onSetParameter(component.name, 'anzYOUT', v);
          }}
          onSetLabel={onSetLabel}
        />
      </div>

      {/* Multi-Rate Microcontroller SIL Scheduling */}
      <div className="prop-fields-list" style={{ marginBottom: '8px', borderTop: '1px solid rgba(148,163,184,0.2)', paddingTop: '8px' }}>
        <div className="prop-field">
          <label className="prop-label" htmlFor="nativec-exec-mode">Fast ISR Trigger (gecko_step)</label>
          <select
            id="nativec-exec-mode"
            className="prop-input"
            value={Math.round(Number(component.parameters?.execMode ?? 0))}
            onChange={(e) => onSetParameter(component.name, 'execMode', parseInt(e.target.value, 10))}
          >
            <option value={0}>Every Simulation Step</option>
            <option value={1}>Fixed Frequency [Hz]</option>
            <option value={2}>External Trigger (last xIN pin)</option>
          </select>
        </div>
        {Math.round(Number(component.parameters?.execMode ?? 0)) === 1 && (
          <div className="prop-field">
            <label className="prop-label" htmlFor="nativec-ctrl-freq">Fast ISR Frequency (Hz)</label>
            <input
              id="nativec-ctrl-freq"
              type="number"
              className="prop-input"
              min={1}
              value={Number(component.parameters?.ctrlFreqHz ?? 10000)}
              onChange={(e) => onSetParameter(component.name, 'ctrlFreqHz', parseFloat(e.target.value) || 0)}
            />
          </div>
        )}
        {Math.round(Number(component.parameters?.execMode ?? 0)) === 2 && (
          <div className="prop-field">
            <label className="prop-label" htmlFor="nativec-trig-div">Trigger Divider (N)</label>
            <input
              id="nativec-trig-div"
              type="number"
              className="prop-input"
              min={1}
              value={Math.round(Number(component.parameters?.triggerDivider ?? 1))}
              onChange={(e) => onSetParameter(component.name, 'triggerDivider', Math.max(1, parseInt(e.target.value, 10) || 1))}
            />
          </div>
        )}
        <div className="prop-field">
          <label className="prop-label" htmlFor="nativec-pipeline-delay">Pipeline Delay (ISR steps)</label>
          <select
            id="nativec-pipeline-delay"
            className="prop-input"
            value={Math.round(Number(component.parameters?.pipelineDelaySteps ?? 0))}
            onChange={(e) => onSetParameter(component.name, 'pipelineDelaySteps', parseInt(e.target.value, 10))}
          >
            <option value={0}>0 (Same-Step Output)</option>
            <option value={1}>1 (Next-ISR Shadow Reload)</option>
          </select>
        </div>

        <div className="prop-field">
          <label className="prop-label" htmlFor="nativec-slow-mode">Slow Task (gecko_slow_step)</label>
          <select
            id="nativec-slow-mode"
            className="prop-input"
            value={Math.round(Number(component.parameters?.slowTaskMode ?? 0))}
            onChange={(e) => onSetParameter(component.name, 'slowTaskMode', parseInt(e.target.value, 10))}
          >
            <option value={0}>Disabled</option>
            <option value={1}>Fixed Frequency [Hz]</option>
            <option value={2}>Divider M of Fast ISR</option>
          </select>
        </div>
        {Math.round(Number(component.parameters?.slowTaskMode ?? 0)) === 1 && (
          <div className="prop-field">
            <label className="prop-label" htmlFor="nativec-slow-freq">Slow Task Frequency (Hz)</label>
            <input
              id="nativec-slow-freq"
              type="number"
              className="prop-input"
              min={1}
              value={Number(component.parameters?.slowFreqHz ?? 1000)}
              onChange={(e) => onSetParameter(component.name, 'slowFreqHz', parseFloat(e.target.value) || 0)}
            />
          </div>
        )}
        {Math.round(Number(component.parameters?.slowTaskMode ?? 0)) === 2 && (
          <div className="prop-field">
            <label className="prop-label" htmlFor="nativec-slow-div">Slow Divider (M × Fast ISR)</label>
            <input
              id="nativec-slow-div"
              type="number"
              className="prop-input"
              min={1}
              value={Math.round(Number(component.parameters?.slowDividerM ?? 10))}
              onChange={(e) => onSetParameter(component.name, 'slowDividerM', Math.max(1, parseInt(e.target.value, 10) || 1))}
            />
          </div>
        )}
      </div>

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontSize: '11px', color: '#94a3b8' }}>
          ABI: <code>gecko_init</code>, <code>gecko_step</code>, <code>gecko_slow_step</code> (opt), <code>gecko_deinit</code>
        </span>
        <button
          type="button"
          onClick={commitLibraryPath}
          className="action-btn"
          style={{
            fontSize: '12px',
            padding: '4px 12px',
            backgroundColor: isSaved ? '#16a34a' : 'var(--accent-primary, #3b82f6)',
            color: '#fff',
            border: 'none',
            borderRadius: '4px',
            cursor: 'pointer',
            fontWeight: 500,
          }}
        >
          {isSaved ? '✓ Applied' : 'Apply Path'}
        </button>
      </div>
    </div>
  );
}

