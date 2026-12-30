/**
 * Dedicated Oscilloscope Properties & Configuration Panel.
 * Rendered in the right sidebar (Inspector) when an individual Scope tab (e.g. SCOPE.1) is active.
 *
 * Strictly scoped to the active oscilloscope block:
 * - Shows ONLY settings and channels belonging to this instrument.
 * - Does NOT display global solver parameters or duplicate simulation run buttons.
 * - Remembers layout (overlay / 2-graphs / 3-graphs / stacked), vertical scale mode, and channel visibility
 *   per scope and saves them with the circuit project (.ipes).
 */
import { useEffect, useMemo, useRef, useState } from 'react';
import type { EditorComponent, GraphRegister } from '../model/types';
import { formatEngineeringValue, type AvailableSignalMetadata } from '../model/componentSchema';
import { buildCleanSignalCatalog, isSignalFlatZero } from '../simulation/signalCatalog';
import { isGroundSignal } from '../simulation/chartData';
import {
  strictScopeChannels,
  parseSignalGraphs,
  serializeSignalGraphs,
  defaultGraphForSignal,
  resolveSignalGraph,
} from '../simulation/scopes';
import { SCOPE_SETTING_KEYS, SENTINEL_UNSET } from '../model/constants';
import type { ScopeDisplayLayout } from '../model/constants';
import type { ScopeController } from '../simulation/useScopeController';
import { isVoltmeterComponent, isAmmeterComponent } from '../model/componentSchema';
import { inferSignalUnit } from '../simulation/charts/useChartInteractions';
import {
  IconAutoGroup,
  IconClock,
  IconCursors,
  IconEye,
  IconEyeOff,
  IconFft,
  IconFit,
  IconGrid1,
  IconGrid2,
  IconGrid3,
  IconInfo,
  IconLosses,
  IconMetrics,
  IconStacked,
} from '../icons';

export interface ScopePropertiesPanelProps {
  /** The oscilloscope component currently inspected (for legacy scope tabs). */
  scopeComponent?: EditorComponent | null;
  /** Active project-level Graph Register (when viewing an Osci / Graph tab). */
  graphRegister?: GraphRegister | null;
  /** Callback to update graph register state. */
  onUpdateGraphRegister?: (patch: Partial<GraphRegister>) => void;
  /** All schematic components (optional). */
  allComponents?: EditorComponent[];
  /** Circuit connection wires (optional). */
  wires?: { points: number[][]; label?: string; type?: string; domain?: string }[];
  /** Simulation results time-series mapping, if available. */
  results: Record<string, number[]> | null;
  /** Waveform chart display layout mode for this scope ('overlay', '2-graphs', '3-graphs', or 'stacked'). */
  displayLayout: ScopeDisplayLayout;
  /** Callback to change waveform display layout mode. */
  onDisplayLayoutChange: (layout: ScopeDisplayLayout) => void;
  /** Oscilloscope controller instance. */
  scope: ScopeController;
  /** Callback to persist component parameter updates into the circuit model. */
  onSetParameter?: (name: string, key: string, value: number | string | boolean) => void;
  /** Callback to set a channel / pin label. */
  onSetLabel?: (name: string, side: 'x' | 'y', index: number, label: string) => void;
  /** Callback to remove a channel / pin label. */
  onRemoveLabel?: (name: string, side: 'x' | 'y', index: number) => void;
  /** Callback to collapse the scope properties panel. */
  onCollapse?: () => void;
  /** Whether duplicate wire aliases and unrecorded domain signals are hidden. */
  hideDuplicatesAndSpeculative?: boolean;
}

const SIGNALS_HEIGHT_STORAGE_KEY = 'gecko-scope-signals-height';
const DEFAULT_SIGNALS_LIST_HEIGHT = 260;
const MIN_SIGNALS_LIST_HEIGHT = 80;
const MAX_SIGNALS_LIST_HEIGHT = 1200;
const SIGNALS_HEIGHT_KEY_STEP = 24;

function clampSignalsHeight(value: number): number {
  return Math.max(MIN_SIGNALS_LIST_HEIGHT, Math.min(MAX_SIGNALS_LIST_HEIGHT, Math.round(value)));
}

function readStoredSignalsHeight(): number {
  try {
    const raw = localStorage.getItem(SIGNALS_HEIGHT_STORAGE_KEY);
    if (raw) {
      const parsed = Number(raw);
      if (Number.isFinite(parsed)) {
        return clampSignalsHeight(parsed);
      }
    }
  } catch (err) {
    console.debug('Failed to read scope signals list height:', err);
  }
  return DEFAULT_SIGNALS_LIST_HEIGHT;
}

/**
 * Inspector panel displaying solely the settings and channels for a specific oscilloscope instrument.
 */
export function ScopePropertiesPanel({
  scopeComponent,
  graphRegister,
  onUpdateGraphRegister,
  allComponents = [],
  wires = [],
  results,
  displayLayout,
  onDisplayLayoutChange,
  scope,
  onSetParameter,
  onSetLabel,
  onRemoveLabel,
  onCollapse,
  hideDuplicatesAndSpeculative = true,
}: ScopePropertiesPanelProps) {
  const [signalSearch, setSignalSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState<'all' | 'electrical' | 'control' | 'motor'>('all');
  const [showAdvancedSignals, setShowAdvancedSignals] = useState(!hideDuplicatesAndSpeculative);
  const [hideFlatZero, setHideFlatZero] = useState(false);
  const [groupOpenOverrides, setGroupOpenOverrides] = useState<Record<string, boolean>>({});
  const [signalsListHeight, setSignalsListHeight] = useState<number>(readStoredSignalsHeight);
  const [isResizingSignals, setIsResizingSignals] = useState(false);
  const resizeStartYRef = useRef(0);
  const resizeStartHeightRef = useRef(DEFAULT_SIGNALS_LIST_HEIGHT);
  const latestSignalsHeightRef = useRef(signalsListHeight);

  useEffect(() => {
    latestSignalsHeightRef.current = signalsListHeight;
  }, [signalsListHeight]);

  const persistSignalsHeight = (value: number) => {
    try {
      localStorage.setItem(SIGNALS_HEIGHT_STORAGE_KEY, String(value));
    } catch (err) {
      console.debug('Failed to persist scope signals list height:', err);
    }
  };

  const updateSignalsHeight = (next: number, persist = false) => {
    const clamped = clampSignalsHeight(next);
    latestSignalsHeightRef.current = clamped;
    setSignalsListHeight(clamped);
    if (persist) {
      persistSignalsHeight(clamped);
    }
  };

  const handleStartResizeSignals = (e: React.PointerEvent<HTMLDivElement>) => {
    e.preventDefault();
    resizeStartYRef.current = e.clientY;
    resizeStartHeightRef.current = latestSignalsHeightRef.current;
    if (typeof e.currentTarget.setPointerCapture === 'function') {
      try {
        e.currentTarget.setPointerCapture(e.pointerId);
      } catch (err) {
        console.debug('Pointer capture unavailable during scope resize:', err);
      }
    }
    setIsResizingSignals(true);
  };

  const handleResetSignalsHeight = () => {
    updateSignalsHeight(DEFAULT_SIGNALS_LIST_HEIGHT, true);
  };

  const handleSignalsResizerKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      e.preventDefault();
      const delta = e.key === 'ArrowUp' ? -SIGNALS_HEIGHT_KEY_STEP : SIGNALS_HEIGHT_KEY_STEP;
      updateSignalsHeight(latestSignalsHeightRef.current + delta, true);
    }
  };

  useEffect(() => {
    if (!isResizingSignals) return;

    const prevCursor = document.body.style.cursor;
    const prevUserSelect = document.body.style.userSelect;
    document.body.style.cursor = 'ns-resize';
    document.body.style.userSelect = 'none';

    const handlePointerMove = (e: PointerEvent) => {
      const deltaY = e.clientY - resizeStartYRef.current;
      updateSignalsHeight(resizeStartHeightRef.current + deltaY);
    };

    const stopResizing = () => {
      setIsResizingSignals(false);
      persistSignalsHeight(latestSignalsHeightRef.current);
    };

    window.addEventListener('pointermove', handlePointerMove);
    window.addEventListener('pointerup', stopResizing);
    window.addEventListener('pointercancel', stopResizing);
    window.addEventListener('blur', stopResizing);
    return () => {
      document.body.style.cursor = prevCursor;
      document.body.style.userSelect = prevUserSelect;
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', stopResizing);
      window.removeEventListener('pointercancel', stopResizing);
      window.removeEventListener('blur', stopResizing);
    };
  }, [isResizingSignals]);

  useEffect(() => {
    setShowAdvancedSignals(!hideDuplicatesAndSpeculative);
  }, [hideDuplicatesAndSpeculative]);

  useEffect(() => {
    setGroupOpenOverrides({});
  }, [signalSearch, categoryFilter, showAdvancedSignals]);

  const channels = useMemo(
    () => (scopeComponent ? strictScopeChannels(scopeComponent, scope.signalNames, allComponents, wires) : []),
    [scopeComponent, scope.signalNames, allComponents, wires],
  );

  const signalGraphsRaw = scopeComponent?.parameters?.[SCOPE_SETTING_KEYS.signalGraphs] as string | undefined;
  const signalGraphs = useMemo(() => parseSignalGraphs(signalGraphsRaw), [signalGraphsRaw]);

  // Unified, deduplicated available signal metadata across schematic and simulation results
  const allAvailableSignalDetails = useMemo(
    () =>
      buildCleanSignalCatalog({
        components: allComponents,
        wires,
        results,
        extraSignalNames: scope.signalNames,
        assignedChannels: graphRegister?.signals ?? channels,
        hideDuplicatesAndSpeculative: !showAdvancedSignals,
      }),
    [allComponents, wires, results, scope.signalNames, graphRegister?.signals, channels, showAdvancedSignals],
  );

  const hasMotorSignals = useMemo(
    () => allAvailableSignalDetails.some((s) => Boolean(s.isMotorSignal)),
    [allAvailableSignalDetails],
  );

  useEffect(() => {
    if (categoryFilter === 'motor' && !hasMotorSignals) {
      setCategoryFilter('all');
    }
  }, [categoryFilter, hasMotorSignals]);

  const selectedSignalSet = useMemo(
    () => new Set(graphRegister?.signals ?? channels),
    [graphRegister?.signals, channels],
  );

  const flatZeroSignalSet = useMemo(() => {
    const set = new Set<string>();
    if (!hideFlatZero || !results) return set;
    for (const [key, values] of Object.entries(results)) {
      if (key !== 'time' && isSignalFlatZero(values)) {
        set.add(key);
      }
    }
    return set;
  }, [hideFlatZero, results]);

  const filteredSignalDetails = useMemo(() => {
    const q = signalSearch.trim().toLowerCase();
    return allAvailableSignalDetails.filter((sig) => {
      if (categoryFilter === 'electrical') {
        if (sig.domain !== 'electrical' && sig.category !== 'voltage' && sig.category !== 'current') {
          return false;
        }
      } else if (categoryFilter === 'control') {
        if (sig.domain !== 'control' || sig.isUserProbe) return false;
      } else if (categoryFilter === 'motor') {
        if (!sig.isMotorSignal) return false;
      }

      if (hideFlatZero && results && !selectedSignalSet.has(sig.name)) {
        if (flatZeroSignalSet.has(sig.name)) return false;
      }

      if (q) {
        return (
          sig.name.toLowerCase().includes(q) ||
          Boolean(sig.subtitle?.toLowerCase().includes(q)) ||
          sig.sourceDescription.toLowerCase().includes(q) ||
          Boolean(sig.componentName?.toLowerCase().includes(q))
        );
      }
      return true;
    });
  }, [allAvailableSignalDetails, categoryFilter, flatZeroSignalSet, hideFlatZero, results, selectedSignalSet, signalSearch]);

  const signalGroups = useMemo(() => {
    const active: AvailableSignalMetadata[] = [];
    const probesControl: AvailableSignalMetadata[] = [];
    const motors = new Map<string, AvailableSignalMetadata[]>();
    const nets: AvailableSignalMetadata[] = [];
    const components: AvailableSignalMetadata[] = [];
    const thermalMagnetic: AvailableSignalMetadata[] = [];

    for (const sig of filteredSignalDetails) {
      if (selectedSignalSet.has(sig.name)) {
        active.push(sig);
      } else if (sig.isMotorSignal) {
        const key = sig.componentName || 'Motor';
        const list = motors.get(key);
        if (list) list.push(sig);
        else motors.set(key, [sig]);
      } else if (sig.isUserProbe || sig.group === 'control') {
        probesControl.push(sig);
      } else if (sig.group === 'nets') {
        nets.push(sig);
      } else if (sig.group === 'thermal_magnetic') {
        thermalMagnetic.push(sig);
      } else {
        components.push(sig);
      }
    }

    const groups: Array<{
      id: string;
      title: string;
      signals: AvailableSignalMetadata[];
      defaultOpen: boolean;
      useShortLabel?: boolean;
    }> = [];

    if (active.length > 0) {
      groups.push({ id: 'active', title: 'Active / Plotted', signals: active, defaultOpen: true });
    }
    if (probesControl.length > 0) {
      groups.push({ id: 'probes_control', title: 'Probes & Control', signals: probesControl, defaultOpen: true });
    }
    const sortedMotorEntries = Array.from(motors.entries()).sort(([a], [b]) =>
      a.localeCompare(b, undefined, { numeric: true }),
    );
    for (const [compName, sigs] of sortedMotorEntries) {
      groups.push({
        id: `motor:${compName}`,
        title: `Motor: ${compName}`,
        signals: sigs,
        defaultOpen: false,
        useShortLabel: true,
      });
    }
    if (nets.length > 0) {
      groups.push({ id: 'nets', title: 'Node Voltages', signals: nets, defaultOpen: false });
    }
    if (components.length > 0) {
      groups.push({ id: 'components', title: 'Component Probes', signals: components, defaultOpen: false });
    }
    if (thermalMagnetic.length > 0) {
      groups.push({
        id: 'thermal_magnetic',
        title: 'Thermal & Magnetic',
        signals: thermalMagnetic,
        defaultOpen: false,
      });
    }

    return groups;
  }, [filteredSignalDetails, selectedSignalSet]);

  const isSearchOrFilterActive = signalSearch.trim().length > 0 || categoryFilter !== 'all';
  const autoExpandSecondaryGroups =
    isSearchOrFilterActive ||
    showAdvancedSignals ||
    allAvailableSignalDetails.length <= 15;

  const handleLayoutChange = (next: ScopeDisplayLayout) => {
    onDisplayLayoutChange(next);
    if (scopeComponent) {
      onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.scopeLayout, next);
    }
    if (graphRegister) {
      const numGraphs = next === 'overlay' ? 1 : next === '2-graphs' ? 2 : 3;
      onUpdateGraphRegister?.({ numGraphs });
    }
  };

  const handleMoveSignalToGraph = (signal: string, targetGraph: number) => {
    if (graphRegister) {
      let nextSignals = graphRegister.signals;
      if (!nextSignals.includes(signal)) {
        nextSignals = [...nextSignals, signal];
      }
      const nextGraphs = { ...graphRegister.signalGraphs, [signal]: targetGraph as 1 | 2 | 3 };
      onUpdateGraphRegister?.({ signals: nextSignals, signalGraphs: nextGraphs });
      return;
    }
    if (scopeComponent) {
      const current = { ...signalGraphs };
      current[signal] = targetGraph;
      const serialized = serializeSignalGraphs(current);
      onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.signalGraphs, serialized);
    }
  };

  const handleAutoGroupSignals = () => {
    const targetSignals = graphRegister ? graphRegister.signals : channels;
    const layout = graphRegister
      ? graphRegister.numGraphs === 2
        ? '2-graphs'
        : '3-graphs'
      : displayLayout;
    const mapping: Record<string, number> = {};
    for (const sig of targetSignals) {
      mapping[sig] = defaultGraphForSignal(sig, layout);
    }
    if (graphRegister) {
      onUpdateGraphRegister?.({ signalGraphs: mapping as Record<string, 1 | 2 | 3> });
    } else if (scopeComponent) {
      const serialized = serializeSignalGraphs(mapping);
      onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.signalGraphs, serialized);
    }
  };

  const handleYScaleToggle = () => {
    const currentMode = graphRegister ? graphRegister.yScaleMode : scope.yScaleMode;
    const next = currentMode === 'fixed' ? 'auto' : 'fixed';
    scope.setYScaleMode(next);
    if (graphRegister) {
      onUpdateGraphRegister?.({ yScaleMode: next });
    }
    if (scopeComponent) {
      onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.yScaleMode, next);
    }
  };

  const [nameDraft, setNameDraft] = useState(graphRegister?.name ?? '');
  useEffect(() => {
    if (graphRegister) {
      setNameDraft(graphRegister.name);
    }
  }, [graphRegister?.id, graphRegister?.name]);

  const handleToggleChannel = (name: string) => {
    scope.toggleSignal(name);
    if (graphRegister) {
      const isHidden = graphRegister.hiddenSignals.includes(name);
      const nextArr = isHidden
        ? graphRegister.hiddenSignals.filter((s) => s !== name)
        : [...graphRegister.hiddenSignals, name];
      onUpdateGraphRegister?.({ hiddenSignals: nextArr });
      return;
    }
    const nextHidden = { ...scope.hiddenSignals, [name]: !scope.hiddenSignals[name] };
    if (scopeComponent) {
      const serialized = Object.entries(nextHidden)
        .filter(([, hidden]) => hidden)
        .map(([n]) => n)
        .join(',');
      onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.hiddenSignals, serialized);
    }
  };

  const availableUnaddedSignals = useMemo(() => {
    return scope.signalNames.filter((s) => !channels.includes(s) && !isGroundSignal(s));
  }, [scope.signalNames, channels]);

  const handleAutoAddProbes = () => {
    if (graphRegister) {
      const probeSignals: string[] = [];
      allComponents?.forEach((comp) => {
        if (isVoltmeterComponent(comp) || isAmmeterComponent(comp)) {
          comp.outputLabels?.forEach((lbl) => {
            if (lbl && lbl.trim() && lbl !== SENTINEL_UNSET && !isGroundSignal(lbl.trim()) && !probeSignals.includes(lbl.trim())) {
              probeSignals.push(lbl.trim());
            }
          });
        }
      });
      scope.signalNames.forEach((sig) => {
        const lower = sig.toLowerCase();
        if ((lower.startsWith('u_') || lower.startsWith('v_') || lower.startsWith('i_')) && !isGroundSignal(sig) && !probeSignals.includes(sig)) {
          probeSignals.push(sig);
        }
      });
      const nextSignals = Array.from(new Set([...graphRegister.signals, ...probeSignals]));
      onUpdateGraphRegister?.({ signals: nextSignals });
      return;
    }

    if (!onSetLabel || !scopeComponent) return;
    const current = [...(scopeComponent.inputLabels || [])];
    const probeSignals: string[] = [];
    allComponents?.forEach((comp) => {
      if (isVoltmeterComponent(comp) || isAmmeterComponent(comp)) {
        comp.outputLabels?.forEach((lbl) => {
          if (lbl && lbl.trim() && lbl !== SENTINEL_UNSET && !isGroundSignal(lbl.trim()) && !probeSignals.includes(lbl.trim())) {
            probeSignals.push(lbl.trim());
          }
        });
      }
    });
    scope.signalNames.forEach((sig) => {
      const lower = sig.toLowerCase();
      if ((lower.startsWith('u_') || lower.startsWith('v_') || lower.startsWith('i_')) && !isGroundSignal(sig) && !probeSignals.includes(sig)) {
        probeSignals.push(sig);
      }
    });
    let nextIdx = current.length;
    probeSignals.forEach((sig) => {
      if (!current.includes(sig)) {
        onSetLabel(scopeComponent.name, 'x', nextIdx, sig);
        current.push(sig);
        nextIdx++;
      }
    });
  };

  const handleToggleCursors = () => {
    const curEnabled = graphRegister ? graphRegister.cursorsEnabled : scope.cursorsEnabled;
    if (curEnabled) {
      scope.clearCursors();
      if (graphRegister) onUpdateGraphRegister?.({ cursorsEnabled: false });
      if (scopeComponent) onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.cursorsEnabled, false);
    } else {
      scope.setCursorPreset();
      if (graphRegister) onUpdateGraphRegister?.({ cursorsEnabled: true });
      if (scopeComponent) onSetParameter?.(scopeComponent.name, SCOPE_SETTING_KEYS.cursorsEnabled, true);
    }
  };

  const handleExportCsv = () => {
    const sigList = graphRegister ? graphRegister.signals : channels;
    if (!results || !scope.timeArray.length || sigList.length === 0) return;
    const headers = ['time', ...sigList];
    const rows = [headers.join(',')];

    for (let i = 0; i < scope.timeArray.length; i++) {
      const row = [scope.timeArray[i], ...sigList.map((s) => results[s]?.[i] ?? 0)];
      rows.push(row.join(','));
    }

    const blob = new Blob([rows.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${graphRegister?.name || scopeComponent?.name || 'scope'}_results_${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  // Cursor measurements restricted strictly to active channels (plus enabled math channels)
  const filteredCursorChannels = useMemo(() => {
    if (!scope.cursorMeasurements) return [];
    const activeSigList = graphRegister ? graphRegister.signals : channels;
    const activeSet = new Set(activeSigList);
    for (const ch of scope.mathChannels ?? []) {
      if (ch.enabled && ch.name.trim()) activeSet.add(ch.name.trim());
    }
    return scope.cursorMeasurements.channels.filter((ch) => activeSet.has(ch.name));
  }, [scope.cursorMeasurements, graphRegister?.signals, channels, scope.mathChannels]);

  const effectiveNumGraphs: 1 | 2 | 3 = graphRegister
    ? graphRegister.numGraphs
    : displayLayout === 'overlay'
      ? 1
      : displayLayout === '2-graphs'
        ? 2
        : 3;

  return (
    <div className="properties-container scope-properties-panel" data-testid="scope-properties-panel">
      {/* Scope Header */}
      <div className="properties-header-bar">
        {graphRegister ? (
          <div style={{ display: 'flex', alignItems: 'center', gap: 6, flex: 1, minWidth: 0 }}>
            <span className="properties-title" style={{ whiteSpace: 'nowrap', fontSize: '12px' }}>
              Register:
            </span>
            <input
              type="text"
              className="prop-input"
              value={nameDraft}
              onChange={(e) => {
                const val = e.target.value;
                setNameDraft(val);
                if (val.trim().length > 0) {
                  onUpdateGraphRegister?.({ name: val });
                }
              }}
              onBlur={() => {
                if (!nameDraft.trim()) {
                  setNameDraft(graphRegister.name);
                }
              }}
              style={{ fontWeight: 600, fontSize: '12px', padding: '2px 6px', flex: 1, minWidth: 60 }}
              aria-label="Graph Register Name"
            />
            <span className="workspace-tab-badge" title="Number of signals in this register">
              {graphRegister.signals.length} sigs
            </span>
          </div>
        ) : (
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <span className="properties-title">Scope Settings: {scopeComponent?.name}</span>
            <span className="workspace-tab-badge" title="Number of channels wired to this scope">
              {channels.length} ch
            </span>
          </div>
        )}
        <div className="properties-header-actions" style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
          {onCollapse && (
            <button
              type="button"
              className="action-icon-btn collapse-btn"
              onClick={onCollapse}
              title="Collapse scope settings (Ctrl+I)"
            >
              ▶
            </button>
          )}
        </div>
      </div>

      <div className="properties-body">
        {/* Display Layout Mode Section */}
        <div className="prop-section">
          <div className="prop-section-title">Display Layout</div>
          {graphRegister ? (
            <div className="segmented-control scope-layout-grid-3">
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${graphRegister.numGraphs === 1 ? 'active' : ''}`}
                onClick={() => {
                  onUpdateGraphRegister?.({ numGraphs: 1 });
                  onDisplayLayoutChange('overlay');
                }}
                title="Overlay all channels on 1 combined graph"
              >
                <IconGrid1 size={12} /> 1 Graph
              </button>
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${graphRegister.numGraphs === 2 ? 'active' : ''}`}
                onClick={() => {
                  onUpdateGraphRegister?.({ numGraphs: 2 });
                  onDisplayLayoutChange('2-graphs');
                }}
                title="Split channels across 2 separate subplots"
              >
                <IconGrid2 size={12} /> 2 Graphs
              </button>
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${graphRegister.numGraphs === 3 ? 'active' : ''}`}
                onClick={() => {
                  onUpdateGraphRegister?.({ numGraphs: 3 });
                  onDisplayLayoutChange('3-graphs');
                }}
                title="Split channels across 3 separate subplots"
              >
                <IconGrid3 size={12} /> 3 Graphs
              </button>
            </div>
          ) : (
            <div className="segmented-control scope-layout-grid-4">
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${displayLayout === 'overlay' ? 'active' : ''}`}
                onClick={() => handleLayoutChange('overlay')}
                title="Overlay all channels of this scope on a single combined graph"
              >
                <IconGrid1 size={12} /> 1 Graph
              </button>
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${displayLayout === '2-graphs' ? 'active' : ''}`}
                onClick={() => handleLayoutChange('2-graphs')}
                title="Split channels across 2 separate subplots"
              >
                <IconGrid2 size={12} /> 2 Graphs
              </button>
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${displayLayout === '3-graphs' ? 'active' : ''}`}
                onClick={() => handleLayoutChange('3-graphs')}
                title="Split channels across 3 separate subplots"
              >
                <IconGrid3 size={12} /> 3 Graphs
              </button>
              <button
                type="button"
                className={`segmented-btn scope-layout-btn ${displayLayout === 'stacked' ? 'active' : ''}`}
                onClick={() => handleLayoutChange('stacked')}
                title="Stack each channel of this scope in its own subplot lane"
              >
                <IconStacked size={12} /> Stacked
              </button>
            </div>
          )}
        </div>

        {/* Labeled Signals Matrix for GraphRegister */}
        {graphRegister && (
          <div className="prop-section" data-testid="scope-signals-matrix">
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                marginBottom: 6,
              }}
            >
              <div className="prop-section-title" style={{ margin: 0 }}>
                Signals & Subplots
              </div>
              {effectiveNumGraphs > 1 && graphRegister.signals.length > 0 && (
                <button
                  type="button"
                  className="sim-mini-btn"
                  onClick={handleAutoGroupSignals}
                  title="Auto-organize: Voltages -> Graph 1, Currents -> Graph 2, Control -> Graph 3"
                  style={{ fontSize: '10px', padding: '1px 6px' }}
                >
                  <IconAutoGroup size={11} /> Auto-Group
                </button>
              )}
            </div>

            {/* Search & Domain Filter Pills */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginBottom: 8 }}>
              <input
                type="search"
                className="prop-input"
                placeholder="Search labeled signals..."
                value={signalSearch}
                onChange={(e) => setSignalSearch(e.target.value)}
                style={{ fontSize: '11px', padding: '3px 8px' }}
                aria-label="Search signals"
              />
              <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap' }}>
                {(['all', 'electrical', 'control', ...(hasMotorSignals ? (['motor'] as const) : [])] as const).map((cat) => (
                  <button
                    key={cat}
                    type="button"
                    className={`sim-mini-btn ${categoryFilter === cat ? 'active' : ''}`}
                    onClick={() => setCategoryFilter(cat)}
                    style={{
                      flex: 1,
                      fontSize: '10px',
                      padding: '2px 4px',
                      textAlign: 'center',
                    }}
                  >
                    {cat === 'all'
                      ? 'All'
                      : cat === 'electrical'
                        ? 'Electrical (V/I)'
                        : cat === 'control'
                          ? 'Control (CTRL)'
                          : 'Motor'}
                  </button>
                ))}
              </div>
              <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
                <label
                  style={{
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: 5,
                    fontSize: '10px',
                    color: 'var(--text-muted)',
                    cursor: 'pointer',
                    userSelect: 'none',
                  }}
                  title="Include duplicate wire/probe aliases and unrecorded Ploss/Tj/Phi signals"
                >
                  <input
                    type="checkbox"
                    data-testid="scope-props-show-advanced-signals"
                    checked={showAdvancedSignals}
                    onChange={(e) => setShowAdvancedSignals(e.target.checked)}
                  />
                  <span>Show advanced signals</span>
                </label>
                {results && (
                  <label
                    style={{
                      display: 'inline-flex',
                      alignItems: 'center',
                      gap: 5,
                      fontSize: '10px',
                      color: 'var(--text-muted)',
                      cursor: 'pointer',
                      userSelect: 'none',
                    }}
                    title="Hide unselected signals that remain flat zero throughout the simulation"
                  >
                    <input
                      type="checkbox"
                      data-testid="scope-props-hide-flat-zero"
                      checked={hideFlatZero}
                      onChange={(e) => setHideFlatZero(e.target.checked)}
                    />
                    <span>Hide flat/zero</span>
                  </label>
                )}
              </div>
            </div>

            {/* Available Signals Scrollable List */}
            <div
              className="sim-signals-scroll"
              style={{
                height: signalsListHeight,
                overflowY: 'auto',
                display: 'flex',
                flexDirection: 'column',
                gap: 4,
                paddingRight: 2,
              }}
            >
              {signalGroups.length === 0 ? (
                <div
                  style={{
                    fontSize: '11px',
                    color: 'var(--text-muted)',
                    fontStyle: 'italic',
                    padding: '8px 0',
                  }}
                >
                  No matching signals found.
                </div>
              ) : (
                signalGroups.map((group) => {
                  const isGroupOpen =
                    groupOpenOverrides[group.id] ??
                    (group.defaultOpen || autoExpandSecondaryGroups);

                  return (
                    <div key={group.id} className="sim-signal-group">
                      <button
                        type="button"
                        className="sim-signal-group-header"
                        data-testid={`scope-signal-group-${group.id}`}
                        aria-expanded={isGroupOpen}
                        onClick={() =>
                          setGroupOpenOverrides((prev) => ({
                            ...prev,
                            [group.id]: !isGroupOpen,
                          }))
                        }
                      >
                        <span className="sim-signal-group-caret">{isGroupOpen ? '▾' : '▸'}</span>
                        <span className="sim-signal-group-title">{group.title}</span>
                        <span className="sim-signal-group-count">{group.signals.length}</span>
                      </button>

                      {isGroupOpen &&
                        group.signals.map((sig) => {
                          const isSelected = graphRegister.signals.includes(sig.name);
                          const color = scope.colorOf(sig.name);
                          const isHidden = graphRegister.hiddenSignals.includes(sig.name);
                          const assignedG = graphRegister.signalGraphs[sig.name] ?? 1;
                          const displayName =
                            group.useShortLabel && sig.shortLabel ? sig.shortLabel : sig.name;
                          const badgeText =
                            sig.unit !== undefined && sig.unit !== ''
                              ? sig.unit
                              : sig.category === 'voltage'
                                ? 'V'
                                : sig.category === 'current'
                                  ? 'A'
                                  : sig.domain === 'control'
                                    ? 'CTRL'
                                    : sig.unit === ''
                                      ? ''
                                      : 'SIG';
                          const badgeClass =
                            badgeText === 'Flag'
                              ? 'fault'
                              : sig.isMotorSignal && sig.category === 'other'
                                ? 'motor'
                                : sig.category === 'voltage'
                                  ? 'voltage'
                                  : sig.category === 'current'
                                    ? 'current'
                                    : sig.domain === 'control'
                                      ? 'control'
                                      : 'power';

                          return (
                            <div
                              key={sig.name}
                              className={`sim-signal-row ${isSelected ? 'selected' : ''}`}
                            >
                              {/* Checkbox to include/exclude */}
                              <input
                                type="checkbox"
                                checked={isSelected}
                                onChange={() => {
                                  const nextSignals = isSelected
                                    ? graphRegister.signals.filter((s) => s !== sig.name)
                                    : [...graphRegister.signals, sig.name];
                                  const nextGraphs = { ...graphRegister.signalGraphs };
                                  if (!isSelected && !nextGraphs[sig.name]) {
                                    nextGraphs[sig.name] =
                                      graphRegister.numGraphs > 1
                                        ? (defaultGraphForSignal(
                                            sig.name,
                                            graphRegister.numGraphs === 2 ? '2-graphs' : '3-graphs',
                                          ) as 1 | 2 | 3)
                                        : 1;
                                  }
                                  onUpdateGraphRegister?.({
                                    signals: nextSignals,
                                    signalGraphs: nextGraphs,
                                  });
                                }}
                                title={
                                  isSelected
                                    ? `Remove ${sig.name} from register`
                                    : `Add ${sig.name} to register`
                                }
                                className="sim-signal-checkbox"
                                aria-label={`Toggle ${sig.name}`}
                              />

                              {/* Color dot */}
                              <span
                                className="sim-signal-dot"
                                style={{ backgroundColor: color }}
                              />

                              {/* Name, Unit Badge & Inline Subtitle */}
                              <div
                                className="sim-signal-text-col"
                                title={`${sig.name} — ${sig.sourceDescription}`}
                              >
                                <div className="sim-signal-main-line">
                                  <span
                                    className={`sim-signal-label ${isSelected ? 'selected' : ''} ${isHidden ? 'hidden' : ''}`}
                                  >
                                    {displayName}
                                  </span>
                                  {badgeText && (
                                    <span className={`sim-signal-domain-tag ${badgeClass}`}>
                                      {badgeText}
                                    </span>
                                  )}
                                </div>
                                {sig.subtitle && (
                                  <span className="sim-signal-subtitle">{sig.subtitle}</span>
                                )}
                              </div>

                              {/* Quick G1 / G2 / G3 Buttons */}
                              {graphRegister.numGraphs > 1 && (
                                <div className="sim-signal-graph-btns">
                                  {([1, 2, ...(graphRegister.numGraphs === 3 ? [3] : [])] as const).map(
                                    (g) => {
                                      const isActive = assignedG === g && isSelected;
                                      return (
                                        <button
                                          key={g}
                                          type="button"
                                          onClick={() => {
                                            let nextSignals = graphRegister.signals;
                                            if (!nextSignals.includes(sig.name)) {
                                              nextSignals = [...nextSignals, sig.name];
                                            }
                                            const nextGraphs = {
                                              ...graphRegister.signalGraphs,
                                              [sig.name]: g as 1 | 2 | 3,
                                            };
                                            onUpdateGraphRegister?.({
                                              signals: nextSignals,
                                              signalGraphs: nextGraphs,
                                            });
                                          }}
                                          title={`Assign ${sig.name} to Graph ${g}`}
                                          className={`sim-signal-graph-btn ${isActive ? 'active' : ''}`}
                                        >
                                          G{g}
                                        </button>
                                      );
                                    },
                                  )}
                                </div>
                              )}

                              {/* Visibility Eye Toggle */}
                              {isSelected && (
                                <button
                                  type="button"
                                  onClick={() => handleToggleChannel(sig.name)}
                                  title={isHidden ? `Show ${sig.name}` : `Mute / Hide ${sig.name}`}
                                  className={`sim-signal-vis-btn ${isHidden ? 'hidden' : ''}`}
                                >
                                  {isHidden ? <IconEyeOff size={12} /> : <IconEye size={12} />}
                                </button>
                              )}
                            </div>
                          );
                        })}
                    </div>
                  );
                })
              )}
            </div>
          </div>
        )}

        {/* Draggable horizontal divider above Oscilloscope Controls */}
        {graphRegister && (
          <div
            className={`scope-section-resizer${isResizingSignals ? ' resizing' : ''}`}
            data-testid="scope-signals-resizer"
            role="separator"
            aria-orientation="horizontal"
            aria-label="Resize signals list"
            aria-valuemin={MIN_SIGNALS_LIST_HEIGHT}
            aria-valuemax={MAX_SIGNALS_LIST_HEIGHT}
            aria-valuenow={signalsListHeight}
            tabIndex={0}
            title="Drag or use Up/Down arrows to resize signals list (double-click to reset)"
            onPointerDown={handleStartResizeSignals}
            onKeyDown={handleSignalsResizerKeyDown}
            onDoubleClick={handleResetSignalsHeight}
          />
        )}

        {/* Oscilloscope Controls */}
        <div className="prop-section sim-oszi-section" data-testid="scope-oszi-controls">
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

          {/* Vertical & Scale */}
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginTop: 12 }}>
            <div className="sim-sub-heading" style={{ margin: 0 }}>
              Vertical (Scale)
            </div>
          </div>
          <div style={{ display: 'flex', gap: 6, marginBottom: 6 }}>
            <button
              type="button"
              className={`sim-toggle-btn ${(graphRegister ? graphRegister.yScaleMode : scope.yScaleMode) === 'fixed' ? 'active' : ''}`}
              onClick={handleYScaleToggle}
              title={
                (graphRegister ? graphRegister.yScaleMode : scope.yScaleMode) === 'fixed'
                  ? 'Locked: Zooming time preserves voltage scale'
                  : 'Auto: Rescales voltage to fit visible points'
              }
              style={{ flex: 1 }}
            >
              ↕ Scale: {(graphRegister ? graphRegister.yScaleMode : scope.yScaleMode) === 'fixed' ? 'Fixed' : 'Auto'}
            </button>
          </div>

          {/* Legacy Scope Component Channels List */}
          {!graphRegister && scopeComponent && (
            <>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginTop: 8 }}>
                <div className="sim-sub-heading" style={{ margin: 0 }}>
                  Channels
                </div>
                {(displayLayout === '2-graphs' || displayLayout === '3-graphs') && channels.length > 0 && (
                  <button
                    type="button"
                    className="sim-mini-btn"
                    onClick={handleAutoGroupSignals}
                    title="Automatically organize: Voltages -> Graph 1, Currents -> Graph 2, Control -> Graph 3"
                    style={{ fontSize: '10px', padding: '1px 6px' }}
                  >
                    <IconAutoGroup size={11} /> Auto-Group
                  </button>
                )}
              </div>
              {channels.length === 0 ? (
                <div style={{ fontSize: '11px', color: 'var(--text-muted)', padding: '6px 0', fontStyle: 'italic' }}>
                  No signals assigned to this scope.
                </div>
              ) : (
                <div className="sim-channels-list">
                  {channels.map((name, idx) => {
                    const color = scope.colorOf(name);
                    const isHidden = !!scope.hiddenSignals[name];
                    return (
                      <div key={name} style={{ display: 'flex', alignItems: 'center', gap: 4, width: '100%' }}>
                        <button
                          type="button"
                          className={`sim-channel-badge ${isHidden ? 'hidden' : 'active'}`}
                          onClick={() => handleToggleChannel(name)}
                          style={{
                            flex: 1,
                            borderColor: color,
                            color: isHidden ? 'var(--text-dim)' : color,
                            justifyContent: 'flex-start',
                          }}
                          title={isHidden ? `Show ${name}` : `Hide ${name}`}
                        >
                          <span className="sim-ch-led" style={{ backgroundColor: color }} />
                          <span style={{ fontSize: '10px', opacity: 0.8, marginRight: 4 }}>CH{idx + 1}:</span>
                          {name}
                        </button>
                        {(displayLayout === '2-graphs' || displayLayout === '3-graphs') && (
                          <div style={{ display: 'inline-flex', gap: 2 }}>
                            {[1, 2, ...(displayLayout === '3-graphs' ? [3] : [])].map((g) => {
                              const currentG = resolveSignalGraph(name, displayLayout, signalGraphs);
                              const isSelected = currentG === g;
                              return (
                                <button
                                  key={g}
                                  type="button"
                                  onClick={() => handleMoveSignalToGraph(name, g)}
                                  title={`Move ${name} to Graph ${g}`}
                                  style={{
                                    border: isSelected ? '1px solid var(--accent, #38bdf8)' : '1px solid var(--border)',
                                    background: isSelected ? 'var(--accent, #38bdf8)' : 'transparent',
                                    color: isSelected ? '#ffffff' : 'var(--text-muted)',
                                    borderRadius: '3px',
                                    fontSize: '9px',
                                    padding: '1px 3px',
                                    cursor: 'pointer',
                                    fontWeight: isSelected ? 700 : 500,
                                  }}
                                >
                                  G{g}
                                </button>
                              );
                            })}
                          </div>
                        )}
                        {onRemoveLabel && (
                          <button
                            type="button"
                            className="action-icon-btn"
                            onClick={() => {
                              const lblIdx = scopeComponent.inputLabels?.indexOf(name);
                              if (lblIdx !== undefined && lblIdx >= 0) {
                                onRemoveLabel(scopeComponent.name, 'x', lblIdx);
                              }
                            }}
                            title={`Remove ${name} from ${scopeComponent.name}`}
                            style={{ fontSize: '11px', padding: '2px 6px', color: 'var(--text-muted)' }}
                          >
                            ✕
                          </button>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}

              {/* Quick Signal Add & Probes */}
              <div style={{ display: 'flex', gap: 6, marginTop: 8 }}>
                {availableUnaddedSignals.length > 0 && onSetLabel && (
                  <select
                    className="prop-input"
                    style={{ flex: 1, fontSize: '11px', padding: '3px 6px' }}
                    value=""
                    onChange={(e) => {
                      if (e.target.value) {
                        const nextIdx = scopeComponent.inputLabels?.length || 0;
                        onSetLabel(scopeComponent.name, 'x', nextIdx, e.target.value);
                      }
                    }}
                  >
                    <option value="" disabled>+ Add Signal to Scope...</option>
                    {availableUnaddedSignals.map((sig) => (
                      <option key={sig} value={sig}>{sig}</option>
                    ))}
                  </select>
                )}
                {onSetLabel && (
                  <button
                    type="button"
                    className="sim-mini-btn"
                    onClick={handleAutoAddProbes}
                    title="Auto-add all probes (voltmeters, ammeters) from the circuit"
                    style={{ whiteSpace: 'nowrap', fontSize: '11px' }}
                  >
                    <IconAutoGroup size={11} /> Auto Probes
                  </button>
                )}
              </div>
            </>
          )}

          {/* Cursors & Measurements */}
          <div className="sim-sub-heading" style={{ marginTop: 12 }}>
            Cursors & Measurement
          </div>
          <div style={{ display: 'flex', gap: 6, marginBottom: 6 }}>
            <button
              type="button"
              className={`sim-toggle-btn ${scope.cursorsEnabled ? 'active' : ''}`}
              onClick={handleToggleCursors}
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

                  {filteredCursorChannels.length > 0 && (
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
                          {filteredCursorChannels.map((ch) => {
                            const unit = inferSignalUnit(ch.name);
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
          <div className="sim-sub-heading" style={{ marginTop: 12 }}>
            Detailed Analysis
          </div>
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

        {/* Results & CSV Export for THIS Scope / Register */}
        {results && ((graphRegister ? graphRegister.signals.length : channels.length) > 0) && (
          <div className="prop-section">
            <div className="prop-section-title">Signals & Export</div>
            <div style={{ fontSize: '11px', color: 'var(--text-muted)', marginBottom: 8 }}>
              {(graphRegister ? graphRegister.signals.length : channels.length)} channel
              {(graphRegister ? graphRegister.signals.length : channels.length) !== 1 ? 's' : ''} in {graphRegister?.name || scopeComponent?.name || 'Scope'}
            </div>
            <button
              type="button"
              className="sim-btn export"
              onClick={handleExportCsv}
              style={{ width: '100%', justifyContent: 'center' }}
              title={`Export waveform data for ${graphRegister?.name || scopeComponent?.name || 'Scope'} to CSV`}
            >
              Export CSV File
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
