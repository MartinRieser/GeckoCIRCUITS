/**
 * Full-Viewport Scope Instrument & Simulation View Tab.
 * Provides high-resolution waveform plotting, simulation configuration,
 * cursor measurements, stacked / overlay modes, channel toggles, and signal metrics.
 * Fully styled for both Dark and Light themes.
 */
import { lazy, Suspense, useState, useMemo, useEffect, useRef, useCallback } from 'react';
import type { EditorComponent, EditorWire, SimulationStatus, GraphRegister } from '../model/types';
import { formatEngineeringValue } from '../model/componentSchema';
import {
  effectiveWindow,
  panWindow,
  zoomWindow,
  clampWindow,
  MIN_SPAN,
} from './viewWindow';
const LazyFftPanel = lazy(() =>
  import('./FftPanel').then((m) => ({ default: m.FftPanel })),
);
const LazyLossPanel = lazy(() =>
  import('./LossPanel').then((m) => ({ default: m.LossPanel })),
);
import type { ScopeController } from './useScopeController';
import { useScopeController } from './useScopeController';
import { ScopeChannelManager } from './ScopeChannelManager';
import { isVoltmeterComponent, isAmmeterComponent } from '../model/componentSchema';
import { isGroundSignal } from './chartData';
import { SCOPE_SETTING_KEYS, SENTINEL_UNSET } from '../model/constants';
import type { ScopeDisplayLayout } from '../model/constants';
import {
  parseSignalGraphs,
  serializeSignalGraphs,
  defaultGraphForSignal,
} from './scopes';
import {
  IconAutoGroup,
  IconChannels,
  IconClock,
  IconCurves,
  IconCursors,
  IconFft,
  IconFit,
  IconFocus,
  IconGrid1,
  IconGrid2,
  IconGrid3,
  IconLosses,
  IconMetrics,
  IconPlay,
  IconPlus,
  IconScope,
  IconSidebar,
  IconStacked,
  IconWarning,
} from '../icons';
import { sampleIndexAt, inferSignalUnit } from './charts/useChartInteractions';
import { FullScreenOverlayChart } from './charts/OverlayChart';
import { FullScreenMultiGraphChart } from './charts/MultiGraphChart';
import { FullScreenStackedChart } from './charts/StackedChart';
import { ScopeContextMenu } from './charts/ScopeContextMenu';

export { sampleIndexAt, inferSignalUnit };

/**
 * Properties for the {@link ScopeViewTab} full-viewport oscilloscope view.
 */
export interface ScopeViewTabProps {
  /** Identifier of the selected scope ('all' or specific scope block name). */
  selectedScope: string;
  /** Schematic components. */
  components: EditorComponent[];
  /** Results time series dictionary. */
  results: Record<string, number[]> | null;
  /** Waveform chart display layout ('overlay', '2-graphs', '3-graphs', or 'stacked'). */
  displayLayout: ScopeDisplayLayout;
  /** UI theme ('dark' or 'light'). */
  theme?: 'dark' | 'light';
  /** Callback to change display layout. */
  onDisplayLayoutChange?: (layout: ScopeDisplayLayout) => void;
  /** Optional current simulation execution status. */
  status?: SimulationStatus | null;
  /** Optional simulation error message when a run fails. */
  errorMessage?: string | null;
  /** Optional engine warnings from the simulation run. */
  warnings?: string[];
  /** Optional loaded circuit filename. */
  filename?: string | null;
  /** Optional scope controller instance. */
  scope?: ScopeController;
  /** Optional callback to persist scope parameters to circuit components. */
  onSetParameter?: (name: string, key: string, value: number | string | boolean) => void;
  /** Optional callback to set a terminal/channel label on a component. */
  onSetLabel?: (name: string, side: 'x' | 'y', index: number, label: string) => void;
  /** Optional callback to remove a terminal/channel label from a component. */
  onRemoveLabel?: (name: string, side: 'x' | 'y', index: number) => void;
  /** Whether the right sidebar is currently open. */
  isSidebarOpen?: boolean;
  /** Callback to toggle the right sidebar for full-width focus mode. */
  onToggleSidebar?: () => void;
  /** Optional active project-level Graph Register. */
  graphRegister?: GraphRegister | null;
  /** Optional callback to update the active graph register. */
  onUpdateGraphRegister?: (patch: Partial<GraphRegister>) => void;
  /** Optional callback to trigger a simulation run. */
  onRunSimulation?: () => void;
  /** Schematic wires for net discovery and active net highlighting. */
  wires?: EditorWire[];
  /** Optional hover callback to highlight a schematic component. */
  onHighlightComponent?: (componentName: string | null) => void;
  /** Optional hover callback to highlight an electrical net. */
  onHighlightNet?: (netLabelOrId: string | null) => void;
}

/** Responsive container dimensions hook */
function useContainerDimensions<T extends HTMLElement>() {
  const ref = useRef<T | null>(null);
  const [dimensions, setDimensions] = useState<{ width: number; height: number }>({
    width: 1000,
    height: 480,
  });

  useEffect(() => {
    const el = ref.current;
    if (!el) return;

    const update = () => {
      const rect = el.getBoundingClientRect();
      if (rect.width > 50 && rect.height > 50) {
        setDimensions({
          width: Math.round(rect.width),
          height: Math.round(rect.height),
        });
      }
    };

    update();

    if (typeof ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver((entries) => {
        for (const entry of entries) {
          const { width, height } = entry.contentRect;
          if (width > 50 && height > 50) {
            setDimensions({
              width: Math.round(width),
              height: Math.round(height),
            });
          }
        }
      });
      observer.observe(el);
      return () => observer.disconnect();
    } else {
      window.addEventListener('resize', update);
      return () => window.removeEventListener('resize', update);
    }
  }, []);

  return [ref, dimensions] as const;
}

export function ScopeViewTab({
  selectedScope,
  components,
  results,
  displayLayout,
  onDisplayLayoutChange,
  theme = 'dark',
  status,
  errorMessage,
  warnings = [],
  filename,
  scope,
  onSetParameter,
  onSetLabel,
  onRemoveLabel,
  isSidebarOpen = true,
  onToggleSidebar,
  graphRegister,
  onUpdateGraphRegister,
  onRunSimulation,
  wires,
  onHighlightComponent,
  onHighlightNet,
}: ScopeViewTabProps) {
  const fallbackScope = useScopeController({
    results,
    components,
    selectedScope,
    graphRegister,
    theme,
    onSetParameter,
    onUpdateGraphRegister,
  });
  const ctrl = scope ?? fallbackScope;

  const {
    view,
    setView,
    timePerDiv,
    dataT0,
    dataT1,
    yScaleMode,
    setYScaleMode,
    yView,
    setYView,
    signalNames,
    timeArray,
    signalStats,
    scopeChannelNames,
    hiddenSignals,
    toggleSignal,
    colorOf,
    cursorsEnabled,
    setCursorsEnabled,
    cursorA,
    setCursorA,
    cursorB,
    setCursorB,
    activeCursor,
    setActiveCursor,
    setCursor,
    drawerTab,
    setDrawerTab,
  } = ctrl;

  const [isChannelManagerOpen, setIsChannelManagerOpen] = useState(false);

  const activeScopeBlock = useMemo(() => {
    if (selectedScope === 'all') return null;
    return components.find((c) => c.name === selectedScope) || null;
  }, [components, selectedScope]);

  const effectiveDisplayLayout: ScopeDisplayLayout = graphRegister
    ? graphRegister.numGraphs === 1
      ? 'overlay'
      : graphRegister.numGraphs === 2
        ? '2-graphs'
        : '3-graphs'
    : displayLayout;

  const assignedChannels = useMemo(() => {
    if (graphRegister) return graphRegister.signals;
    if (!activeScopeBlock) return [];
    return (activeScopeBlock.inputLabels || []).filter(
      (lbl) => lbl && lbl.trim() && lbl !== SENTINEL_UNSET,
    );
  }, [graphRegister, activeScopeBlock]);

  const handleAddChannel = useCallback(
    (signalName: string, targetGraph?: number) => {
      if (graphRegister) {
        if (graphRegister.signals.includes(signalName)) return;
        const nextSignals = [...graphRegister.signals, signalName];
        const assignedGraph =
          targetGraph && targetGraph >= 1 && targetGraph <= 3
            ? (targetGraph as 1 | 2 | 3)
            : ((graphRegister.signalGraphs[signalName] ||
                defaultGraphForSignal(signalName, effectiveDisplayLayout)) as 1 | 2 | 3);
        const nextGraphs: Record<string, 1 | 2 | 3> = {
          ...graphRegister.signalGraphs,
          [signalName]: assignedGraph,
        };
        onUpdateGraphRegister?.({ signals: nextSignals, signalGraphs: nextGraphs });
        return;
      }
      if (!activeScopeBlock || !onSetLabel) return;
      const currentLabels = activeScopeBlock.inputLabels || [];
      if (currentLabels.includes(signalName)) return;
      const nextIdx = currentLabels.length;
      onSetLabel(activeScopeBlock.name, 'x', nextIdx, signalName);
    },
    [graphRegister, onUpdateGraphRegister, effectiveDisplayLayout, activeScopeBlock, onSetLabel],
  );

  const handleRemoveChannel = useCallback(
    (signalName: string) => {
      if (graphRegister) {
        const nextSignals = graphRegister.signals.filter((s) => s !== signalName);
        const nextHidden = graphRegister.hiddenSignals.filter((s) => s !== signalName);
        onUpdateGraphRegister?.({ signals: nextSignals, hiddenSignals: nextHidden });
        return;
      }
      if (!activeScopeBlock || !onRemoveLabel) return;
      const currentLabels = activeScopeBlock.inputLabels || [];
      const idx = currentLabels.indexOf(signalName);
      if (idx >= 0) {
        onRemoveLabel(activeScopeBlock.name, 'x', idx);
      }
    },
    [graphRegister, onUpdateGraphRegister, activeScopeBlock, onRemoveLabel],
  );

  const handleAutoAddProbes = useCallback(() => {
    const probeSignals: string[] = [];

    // Find all measurement probes and labeled outputs from components
    components.forEach((comp) => {
      if (isVoltmeterComponent(comp) || isAmmeterComponent(comp)) {
        comp.outputLabels?.forEach((lbl) => {
          if (lbl && lbl.trim() && lbl !== SENTINEL_UNSET && !isGroundSignal(lbl.trim()) && !probeSignals.includes(lbl.trim())) {
            probeSignals.push(lbl.trim());
          }
        });
      }
    });

    // Also include signals from results matching common voltage/current probe patterns
    ctrl.signalNames.forEach((sig) => {
      const lower = sig.toLowerCase();
      if ((lower.startsWith('u_') || lower.startsWith('v_') || lower.startsWith('i_')) && !isGroundSignal(sig) && !probeSignals.includes(sig)) {
        probeSignals.push(sig);
      }
    });

    if (graphRegister) {
      const nextSignals = Array.from(new Set([...graphRegister.signals, ...probeSignals]));
      onUpdateGraphRegister?.({ signals: nextSignals });
      return;
    }

    if (!activeScopeBlock || !onSetLabel) return;
    const currentLabels = [...(activeScopeBlock.inputLabels || [])];
    let nextIdx = currentLabels.length;
    probeSignals.forEach((sig) => {
      if (!currentLabels.includes(sig)) {
        onSetLabel(activeScopeBlock.name, 'x', nextIdx, sig);
        currentLabels.push(sig);
        nextIdx++;
      }
    });
  }, [graphRegister, onUpdateGraphRegister, activeScopeBlock, onSetLabel, components, ctrl.signalNames]);

  const handleClearChannels = useCallback(() => {
    if (graphRegister) {
      onUpdateGraphRegister?.({ signals: [], hiddenSignals: [] });
      return;
    }
    if (!activeScopeBlock || !onRemoveLabel) return;
    const currentLabels = activeScopeBlock.inputLabels || [];
    for (let i = currentLabels.length - 1; i > 0; i--) {
      onRemoveLabel(activeScopeBlock.name, 'x', i);
    }
    if (onSetLabel && currentLabels.length > 0) {
      onSetLabel(activeScopeBlock.name, 'x', 0, '');
    }
  }, [graphRegister, onUpdateGraphRegister, activeScopeBlock, onRemoveLabel, onSetLabel]);

  const signalGraphsRaw = activeScopeBlock?.parameters?.[SCOPE_SETTING_KEYS.signalGraphs] as string | undefined;
  const legacySignalGraphs = useMemo(() => parseSignalGraphs(signalGraphsRaw), [signalGraphsRaw]);
  const effectiveSignalGraphs = useMemo(() => {
    if (graphRegister) {
      return graphRegister.signalGraphs;
    }
    return legacySignalGraphs;
  }, [graphRegister, legacySignalGraphs]);
  const signalGraphs = effectiveSignalGraphs;

  const handleMoveSignalToGraph = useCallback(
    (signal: string, targetGraph: number) => {
      if (graphRegister) {
        const next = { ...graphRegister.signalGraphs, [signal]: targetGraph as 1 | 2 | 3 };
        onUpdateGraphRegister?.({ signalGraphs: next });
        return;
      }
      if (!activeScopeBlock || !onSetParameter) return;
      const current = { ...legacySignalGraphs };
      current[signal] = targetGraph;
      const serialized = serializeSignalGraphs(current);
      onSetParameter(activeScopeBlock.name, SCOPE_SETTING_KEYS.signalGraphs, serialized);
    },
    [graphRegister, onUpdateGraphRegister, activeScopeBlock, onSetParameter, legacySignalGraphs],
  );

  const handleAutoGroupSignals = useCallback(() => {
    if (graphRegister) {
      const mapping: Record<string, 1 | 2 | 3> = {};
      const targets = graphRegister.signals;
      for (const sig of targets) {
        mapping[sig] = defaultGraphForSignal(sig, effectiveDisplayLayout) as 1 | 2 | 3;
      }
      onUpdateGraphRegister?.({ signalGraphs: mapping });
      return;
    }
    if (!activeScopeBlock || !onSetParameter) return;
    const mapping: Record<string, number> = {};
    const targets = assignedChannels.length > 0 ? assignedChannels : scopeChannelNames;
    for (const sig of targets) {
      mapping[sig] = defaultGraphForSignal(sig, displayLayout);
    }
    const serialized = serializeSignalGraphs(mapping);
    onSetParameter(activeScopeBlock.name, SCOPE_SETTING_KEYS.signalGraphs, serialized);
  }, [graphRegister, onUpdateGraphRegister, effectiveDisplayLayout, activeScopeBlock, onSetParameter, assignedChannels, scopeChannelNames, displayLayout]);

  const [hoverIndex, setHoverIndex] = useState<number | null>(null);
  const [hoveredSignal, setHoveredSignal] = useState<string | null>(null);
  const [chartContainerRef, chartDimensions] = useContainerDimensions<HTMLDivElement>();

  const win = effectiveWindow(view, dataT0, dataT1);

  const zoomAt = useCallback(
    (factor: number, anchor: number) => {
      setView(zoomWindow(effectiveWindow(view, dataT0, dataT1), factor, anchor, dataT0, dataT1));
    },
    [view, dataT0, dataT1, setView],
  );

  const zoomRange = useCallback(
    (start: number, end: number) => {
      const s = Math.min(start, end);
      const e = Math.max(start, end);
      if (e - s < MIN_SPAN) return;
      setView(clampWindow({ start: s, end: e }, dataT0, dataT1));
    },
    [dataT0, dataT1, setView],
  );

  const resetZoom = useCallback(() => {
    setView(null);
    setYView(null);
  }, [setView, setYView]);

  const filteredChannels = useMemo(() => {
    if (graphRegister) {
      return graphRegister.signals;
    }
    return scopeChannelNames;
  }, [graphRegister, scopeChannelNames]);

  const isSignalHidden = useCallback(
    (sig: string) => {
      if (graphRegister) {
        return graphRegister.hiddenSignals.includes(sig) || Boolean(hiddenSignals[sig]);
      }
      return Boolean(hiddenSignals[sig]);
    },
    [graphRegister, hiddenSignals],
  );

  const visibleSignals = useMemo(() => {
    return filteredChannels.filter((s) => !isSignalHidden(s));
  }, [filteredChannels, isSignalHidden]);

  const handleToggleSignal = useCallback(
    (sig: string) => {
      toggleSignal(sig);
      if (graphRegister) {
        const isH = graphRegister.hiddenSignals.includes(sig);
        const nextHidden = isH
          ? graphRegister.hiddenSignals.filter((s) => s !== sig)
          : [...graphRegister.hiddenSignals, sig];
        onUpdateGraphRegister?.({ hiddenSignals: nextHidden });
      }
    },
    [toggleSignal, graphRegister, onUpdateGraphRegister],
  );

  const isRunning = status === 'RUNNING' || status === 'PENDING';

  const [scopeContextMenu, setScopeContextMenu] = useState<{
    x: number;
    y: number;
    sampleIdx: number | null;
  } | null>(null);
  const scopeContextMenuRef = useRef<HTMLDivElement | null>(null);
  const [scopeContextLayoutOpen, setScopeContextLayoutOpen] = useState(false);

  useEffect(() => {
    if (!scopeContextMenu) {
      setScopeContextLayoutOpen(false);
      return;
    }
    const handleOutside = (e: MouseEvent) => {
      if (scopeContextMenuRef.current && !scopeContextMenuRef.current.contains(e.target as Node)) {
        setScopeContextMenu(null);
      }
    };
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setScopeContextMenu(null);
    };
    window.addEventListener('mousedown', handleOutside);
    window.addEventListener('keydown', handleKey);
    return () => {
      window.removeEventListener('mousedown', handleOutside);
      window.removeEventListener('keydown', handleKey);
    };
  }, [scopeContextMenu]);

  const placeCursorAtSample = useCallback(
    (type: 'A' | 'B', idx: number | null) => {
      if (setCursor) {
        setCursor(type, idx);
      } else {
        setCursorsEnabled(true);
        if (type === 'A') setCursorA(idx);
        else setCursorB(idx);
      }
      if (graphRegister && idx !== null) {
        onUpdateGraphRegister?.({ cursorsEnabled: true });
      }
    },
    [setCursor, setCursorsEnabled, setCursorA, setCursorB, graphRegister, onUpdateGraphRegister],
  );

  const setScopeLayout = useCallback(
    (layout: ScopeDisplayLayout) => {
      if (graphRegister) {
        const numGraphs = layout === 'overlay' ? 1 : layout === '2-graphs' ? 2 : 3;
        onUpdateGraphRegister?.({ numGraphs });
      }
      onDisplayLayoutChange?.(layout);
    },
    [graphRegister, onUpdateGraphRegister, onDisplayLayoutChange],
  );

  const handleExportCsv = useCallback(() => {
    if (!results || timeArray.length === 0) return;
    const cols = visibleSignals.length > 0 ? visibleSignals : signalNames;
    const rows: string[] = [['t', ...cols].join(',')];
    for (let i = 0; i < timeArray.length; i++) {
      rows.push([String(timeArray[i]), ...cols.map((c) => String(results[c]?.[i] ?? ''))].join(','));
    }
    const blob = new Blob([rows.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `${(filename || 'gecko-scope').replace(/\s+/g, '_')}.csv`;
    anchor.click();
    URL.revokeObjectURL(url);
  }, [results, timeArray, visibleSignals, signalNames, filename]);

  const handleOpenChartContextMenu = useCallback(
    (x: number, y: number, sampleIdx: number | null) => {
      setScopeContextMenu({ x, y, sampleIdx });
    },
    [],
  );

  const showRow2LayoutControls = !isSidebarOpen || !onToggleSidebar;

  return (
    <div className="scope-view-tab-container">
      {/* Row 1: Scope Title, Channels, Flat Result View Switcher & Status */}
      <div className="scope-tab-header dso-screen-osd">
        <div className="scope-tab-title-group">
          <div className="scope-badge-icon">
            {selectedScope === 'all' ? <IconChannels size={15} /> : <IconScope size={15} />}
          </div>
          <div className="scope-tab-title-wrap">
            <span className="scope-tab-title" title={filename ? `Circuit: ${filename}` : undefined}>
              {graphRegister
                ? (graphRegister.name.startsWith('SCOPE.') ? `Scope: ${graphRegister.name}` : graphRegister.name)
                : (selectedScope === 'all' ? 'All Signals' : `Scope: ${selectedScope}`)}
            </span>
            {filename && (
              <span className="scope-tab-subtitle">
                • {filename}
              </span>
            )}
          </div>

          {/* Active channel pills with color dots */}
          <div className="dso-channels-wrap">
            {filteredChannels.map((sig) => {
              const color = colorOf(sig);
              const isHovered = hoveredSignal === sig;
              const isHidden = isSignalHidden(sig);
              return (
                <button
                  key={sig}
                  type="button"
                  className={`dso-osd-channel-tag ${isHovered ? 'highlighted' : ''} ${isHidden ? 'muted' : ''}`}
                  style={{
                    borderColor: isHovered ? color : undefined,
                    color: isHovered ? color : undefined,
                    boxShadow: isHovered ? `0 0 6px ${color}60` : undefined,
                  }}
                  onMouseEnter={() => setHoveredSignal(sig)}
                  onMouseLeave={() => setHoveredSignal(null)}
                  onClick={() => handleToggleSignal(sig)}
                  title={`Click to ${isHidden ? 'show' : 'hide'} ${sig}. Hover to highlight trace.`}
                >
                  <span className="dso-osd-channel-dot" style={{ background: color }} />
                  <span>{sig}</span>
                </button>
              );
            })}
          </div>

          {/* Scope Channel Manager button */}
          {(Boolean(graphRegister) || selectedScope !== 'all') && (
            <button
              type="button"
              className="sim-mini-btn scope-manage-channels-btn"
              onClick={() => setIsChannelManagerOpen(true)}
              title="Add or remove signals on this scope"
              data-testid="scope-manage-channels-btn"
            >
              <IconPlus size={11} /> Channels ({graphRegister ? graphRegister.signals.length : (assignedChannels.length || scopeChannelNames.length)})
            </button>
          )}
        </div>

        {/* Right: Flat Result View Switcher & Acquisition Status */}
        <div className="scope-tab-actions">
          <div className="segmented-control scope-view-switcher" data-testid="scope-view-switcher">
            <button
              type="button"
              data-testid="scope-view-tab-curves"
              className={`segmented-btn ${drawerTab === null ? 'active' : ''}`}
              onClick={() => setDrawerTab(null)}
              title="Oscilloscope waveform traces"
            >
              <IconCurves size={12} /> Curves
            </button>
            <button
              type="button"
              data-testid="scope-view-tab-metrics"
              className={`segmented-btn ${drawerTab === 'metrics' ? 'active' : ''}`}
              onClick={() => setDrawerTab('metrics')}
              title="Signal statistics table (Min, Max, Pk-Pk, RMS, Mean)"
            >
              <IconMetrics size={12} /> Metrics
            </button>
            <button
              type="button"
              data-testid="scope-view-tab-fft"
              className={`segmented-btn ${drawerTab === 'fft' ? 'active' : ''}`}
              onClick={() => setDrawerTab('fft')}
              title="Harmonic FFT frequency spectrum"
            >
              <IconFft size={12} /> FFT
            </button>
            <button
              type="button"
              data-testid="scope-view-tab-losses"
              className={`segmented-btn ${drawerTab === 'losses' ? 'active' : ''}`}
              onClick={() => setDrawerTab('losses')}
              title="Waveform power (p = v · i) and semiconductor losses"
            >
              <IconLosses size={12} /> Losses
            </button>
          </div>

          {/* Acquisition Status Pill */}
          <div className={`dso-status-pill ${isRunning ? 'running' : status === 'FAILED' || errorMessage ? 'stop' : results ? 'auto' : 'stop'}`}>
            <span className="dso-status-dot" />
            {isRunning ? 'RUNNING' : status === 'FAILED' || errorMessage ? 'FAILED' : results ? 'AUTO' : 'STOP'}
          </div>
        </div>
      </div>

      {/* Row 2: Compact Chart Controls Bar (Layout, Timebase, Fit, Cursors, Focus) */}
      {drawerTab === null && (
        <div className="scope-controls-row" data-testid="scope-controls-row">
          {showRow2LayoutControls && (
            <div className="scope-controls-group">
              {graphRegister ? (
                <div className="segmented-control scope-segmented-flex" data-testid="scope-tab-layout-switcher">
                  <button
                    type="button"
                    className={`segmented-btn ${graphRegister.numGraphs === 1 ? 'active' : ''}`}
                    onClick={() => {
                      onUpdateGraphRegister?.({ numGraphs: 1 });
                      onDisplayLayoutChange?.('overlay');
                    }}
                    title="1 Graph: Overlay all traces on a single plot"
                  >
                    <IconGrid1 size={12} /> 1 Graph
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${graphRegister.numGraphs === 2 ? 'active' : ''}`}
                    onClick={() => {
                      onUpdateGraphRegister?.({ numGraphs: 2 });
                      onDisplayLayoutChange?.('2-graphs');
                    }}
                    title="2 Graphs: Split traces across 2 subplots"
                  >
                    <IconGrid2 size={12} /> 2 Graphs
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${graphRegister.numGraphs === 3 ? 'active' : ''}`}
                    onClick={() => {
                      onUpdateGraphRegister?.({ numGraphs: 3 });
                      onDisplayLayoutChange?.('3-graphs');
                    }}
                    title="3 Graphs: Split traces across 3 subplots"
                  >
                    <IconGrid3 size={12} /> 3 Graphs
                  </button>
                </div>
              ) : onDisplayLayoutChange && (
                <div className="segmented-control scope-segmented-flex" data-testid="scope-tab-layout-switcher">
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === 'overlay' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('overlay')}
                    title="1 Graph: Overlay all traces on a single plot"
                  >
                    <IconGrid1 size={12} /> 1 Graph
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === '2-graphs' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('2-graphs')}
                    title="2 Graphs: Split traces across 2 subplots"
                  >
                    <IconGrid2 size={12} /> 2 Graphs
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === '3-graphs' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('3-graphs')}
                    title="3 Graphs: Split traces across 3 subplots"
                  >
                    <IconGrid3 size={12} /> 3 Graphs
                  </button>
                  <button
                    type="button"
                    className={`segmented-btn ${displayLayout === 'stacked' ? 'active' : ''}`}
                    onClick={() => onDisplayLayoutChange('stacked')}
                    title="Stacked Lanes: Each trace in its own individual lane"
                  >
                    <IconStacked size={12} /> Stacked
                  </button>
                </div>
              )}

              {(effectiveDisplayLayout === '2-graphs' || effectiveDisplayLayout === '3-graphs') && (
                <button
                  type="button"
                  className="sim-mini-btn scope-ctrl-btn"
                  onClick={handleAutoGroupSignals}
                  title="Auto-organize traces: Voltages -> Graph 1, Currents -> Graph 2, Control -> Graph 3"
                >
                  <IconAutoGroup size={12} /> Auto-Group
                </button>
              )}
            </div>
          )}

          <div className="scope-controls-group scope-controls-group-right">
            {/* Timebase Badge */}
            <span
              className="dso-osd-item"
              title={`Timebase: ${formatEngineeringValue(timePerDiv, 's')}/div (Span: ${formatEngineeringValue(win.end - win.start, 's')})`}
            >
              <IconClock size={12} />
              <strong className="dso-osd-val">{formatEngineeringValue(timePerDiv, 's')}/div</strong>
            </span>

            {/* Fit Button */}
            <button
              type="button"
              className="sim-mini-btn scope-ctrl-btn"
              onClick={resetZoom}
              title="Reset zoom & pan to fit full waveform"
            >
              <IconFit size={12} /> Fit
            </button>

            {/* Cursors Toggle */}
            <button
              type="button"
              className={`sim-mini-btn scope-ctrl-btn scope-cursors-btn ${cursorsEnabled ? 'active' : ''}`}
              onClick={() => {
                if (cursorsEnabled) {
                  ctrl.clearCursors();
                  if (graphRegister) onUpdateGraphRegister?.({ cursorsEnabled: false });
                } else {
                  ctrl.setCursorPreset();
                  if (graphRegister) onUpdateGraphRegister?.({ cursorsEnabled: true });
                }
              }}
              title={cursorsEnabled ? 'Turn cursors OFF' : 'Turn cursors ON (places markers A & B)'}
            >
              <IconCursors size={12} /> Cursors{cursorsEnabled ? ' (ON)' : ''}
            </button>

            {/* Focus Mode (Sidebar Collapse/Restore) */}
            {onToggleSidebar && (
              <button
                type="button"
                className={`sim-mini-btn scope-ctrl-btn scope-focus-btn ${!isSidebarOpen ? 'active' : ''}`}
                onClick={onToggleSidebar}
                title={isSidebarOpen ? 'Full-Width Focus Mode (Hide Settings Sidebar)' : 'Restore Settings Sidebar'}
              >
                {isSidebarOpen ? <><IconFocus size={12} /> Focus</> : <><IconSidebar size={12} /> Sidebar</>}
              </button>
            )}
          </div>
        </div>
      )}

      {/* DSO Main Viewport */}
      <div className="dso-viewport">
        {(status === 'FAILED' || Boolean(errorMessage)) && (
          <div
            className="sim-error-box scope-error-banner"
            role="alert"
            data-testid="scope-sim-error"
          >
            <div className="scope-banner-title">
              <IconWarning size={14} /> Simulation Failed: {errorMessage || 'An error occurred during simulation.'}
            </div>
            {warnings.length > 0 && (
              <ul className="scope-banner-list">
                {warnings.map((w, idx) => (
                  <li key={idx}>{w}</li>
                ))}
              </ul>
            )}
          </div>
        )}
        {status !== 'FAILED' && !errorMessage && warnings.length > 0 && (
          <div
            className="sim-warning-box scope-warning-banner"
            role="status"
            data-testid="scope-sim-warnings"
          >
            <div className="scope-banner-title">
              <IconWarning size={14} /> Simulation Diagnostics ({warnings.length} {warnings.length === 1 ? 'warning' : 'warnings'}):
            </div>
            <ul className="scope-banner-list">
              {warnings.map((w, idx) => (
                <li key={idx}>{w}</li>
              ))}
            </ul>
          </div>
        )}
        {!results || signalNames.length === 0 ? (
          graphRegister ? (
            <div className="scope-empty-state pre-sim-screen" data-testid="scope-pre-sim-state">
              <div className="empty-icon"><IconCurves size={32} /></div>
              <h3>{graphRegister.name}</h3>
              <p>
                {status === 'COMPLETED'
                  ? 'Simulation completed, but 0 signals were recorded. Ensure probes (VOLT, AMP) and gates are coupled to circuit components or labeled nodes.'
                  : graphRegister.signals.length === 0
                    ? 'No signals selected yet. Pick labeled electrical or control signals in the right panel to plot.'
                    : `Configured for ${graphRegister.signals.length} signal${graphRegister.signals.length > 1 ? 's' : ''} across ${graphRegister.numGraphs} graph${graphRegister.numGraphs > 1 ? 's' : ''}.`}
              </p>
              {graphRegister.signals.length > 0 && (
                <div className="pre-sim-signals-preview">
                  {graphRegister.signals.map((sig) => {
                    const color = colorOf(sig);
                    const g = graphRegister.signalGraphs[sig] || 1;
                    return (
                      <span
                        key={sig}
                        className="dso-osd-channel-tag"
                        style={{ borderColor: color }}
                      >
                        <span className="dso-osd-channel-dot" style={{ background: color }} />
                        <span>{sig}</span>
                        {graphRegister.numGraphs > 1 && (
                          <span className="pre-sim-graph-tag">(G{g})</span>
                        )}
                      </span>
                    );
                  })}
                </div>
              )}
              {onRunSimulation && (
                <div className="scope-empty-actions">
                  <button
                    type="button"
                    className="sim-mini-btn active scope-primary-run-btn"
                    onClick={onRunSimulation}
                  >
                    <IconPlay size={13} /> Run Simulation (F5)
                  </button>
                </div>
              )}
            </div>
          ) : (
            <div className="scope-empty-state">
              <div className="empty-icon">
                {selectedScope === 'all' ? <IconChannels size={32} /> : <IconScope size={32} />}
              </div>
              <h3>{status === 'COMPLETED' ? 'No Observable Signals Recorded' : 'No simulation data available'}</h3>
              <p>
                {status === 'COMPLETED' ? (
                  <>
                    The simulation finished, but <strong>0 signals</strong> were recorded. Ensure Voltmeters, Ammeters, or net labels are connected to valid circuit nodes or components, then click <strong>Run Simulation</strong>.
                  </>
                ) : (
                  <>
                    Configure parameters in the <strong>Simulation Settings</strong> panel on the right and click <strong>Run Simulation</strong> to calculate waveforms.
                  </>
                )}
              </p>
            </div>
          )
        ) : (Boolean(graphRegister) || selectedScope !== 'all') && filteredChannels.length === 0 ? (
          <div className="scope-empty-state" data-testid="scope-no-channels-state">
            <div className="empty-icon"><IconScope size={32} /></div>
            <h3>No channels assigned to {graphRegister?.name || selectedScope}</h3>
            <p>Select labeled electrical or control signals in the right panel (or click Assign Signals below) to plot waveforms.</p>
            <div className="scope-empty-btn-row">
              <button
                type="button"
                className="sim-mini-btn active scope-empty-action-btn"
                onClick={() => setIsChannelManagerOpen(true)}
              >
                <IconPlus size={12} /> Assign Signals
              </button>
              <button
                type="button"
                className="sim-mini-btn scope-empty-action-btn"
                onClick={handleAutoAddProbes}
              >
                <IconAutoGroup size={12} /> Auto-Add Probes
              </button>
            </div>
          </div>
        ) : drawerTab === null ? (
          <>
            {/* The Oscilloscope Screen Bezel */}
            <div className="dso-screen-bezel">

              {/* Central Chart Viewport with responsive ResizeObserver */}
              <div className="dso-chart-container" ref={chartContainerRef}>
                {effectiveDisplayLayout === 'stacked' ? (
                  <FullScreenStackedChart
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={results}
                    activeSignals={visibleSignals}
                    colorOf={colorOf}
                    theme={theme}
                    hoverIndex={hoverIndex}
                    onHoverIndex={setHoverIndex}
                    cursorA={cursorA}
                    cursorB={cursorB}
                    cursorsEnabled={cursorsEnabled}
                    activeCursor={activeCursor}
                    onSetActiveCursor={setActiveCursor}
                    onSetCursor={placeCursorAtSample}
                    viewStart={win.start}
                    viewEnd={win.end}
                    onZoomAt={zoomAt}
                    onZoomRange={zoomRange}
                    onResetZoom={resetZoom}
                    onPanSeconds={(delta) => setView(panWindow(win, delta, dataT0, dataT1))}
                    onOpenContextMenu={handleOpenChartContextMenu}
                  />
                ) : effectiveDisplayLayout === '2-graphs' || effectiveDisplayLayout === '3-graphs' ? (
                  <FullScreenMultiGraphChart
                    numGraphs={effectiveDisplayLayout === '2-graphs' ? 2 : 3}
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={results}
                    activeSignals={visibleSignals}
                    signalGraphs={effectiveSignalGraphs}
                    onMoveSignalToGraph={handleMoveSignalToGraph}
                    colorOf={colorOf}
                    theme={theme}
                    hoverIndex={hoverIndex}
                    onHoverIndex={setHoverIndex}
                    cursorA={cursorA}
                    cursorB={cursorB}
                    cursorsEnabled={cursorsEnabled}
                    activeCursor={activeCursor}
                    onSetActiveCursor={setActiveCursor}
                    onSetCursor={placeCursorAtSample}
                    viewStart={win.start}
                    viewEnd={win.end}
                    onZoomAt={zoomAt}
                    onZoomRange={zoomRange}
                    onResetZoom={resetZoom}
                    onPanSeconds={(delta) => setView(panWindow(win, delta, dataT0, dataT1))}
                    hoveredSignal={hoveredSignal}
                    onHoverSignal={setHoveredSignal}
                    onToggleSignal={handleToggleSignal}
                    onOpenContextMenu={handleOpenChartContextMenu}
                  />
                ) : (
                  <FullScreenOverlayChart
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={results}
                    activeSignals={visibleSignals}
                    colorOf={colorOf}
                    theme={theme}
                    hoverIndex={hoverIndex}
                    onHoverIndex={setHoverIndex}
                    cursorA={cursorA}
                    cursorB={cursorB}
                    cursorsEnabled={cursorsEnabled}
                    activeCursor={activeCursor}
                    onSetActiveCursor={setActiveCursor}
                    onSetCursor={placeCursorAtSample}
                    viewStart={win.start}
                    viewEnd={win.end}
                    onZoomAt={zoomAt}
                    onZoomRange={zoomRange}
                    onResetZoom={resetZoom}
                    onPanSeconds={(delta) => setView(panWindow(win, delta, dataT0, dataT1))}
                    yScaleMode={yScaleMode}
                    yZoomRange={yView}
                    onZoomYRange={setYView}
                    hoveredSignal={hoveredSignal}
                    onHoverSignal={setHoveredSignal}
                    onToggleSignal={handleToggleSignal}
                    onOpenContextMenu={handleOpenChartContextMenu}
                  />
                )}
              </div>

              {/* Screen Bottom Quick-Measurement Strip */}
              <div className="dso-quick-measure-bar">
                <div className="dso-quick-tiles">
                  {visibleSignals.map((name) => {
                    const st = signalStats[name];
                    if (!st) return null;
                    const unit = inferSignalUnit(name);
                    const color = colorOf(name);
                    const isHovered = hoveredSignal === name;
                    return (
                      <div
                        key={name}
                        className={`dso-measure-tile ${isHovered ? 'highlighted' : ''}`}
                        style={{
                          borderLeft: `3px solid ${color}`,
                          boxShadow: isHovered ? `0 0 8px ${color}60` : undefined,
                        }}
                        onMouseEnter={() => setHoveredSignal(name)}
                        onMouseLeave={() => setHoveredSignal(null)}
                      >
                        <span style={{ color, fontWeight: 700 }}>{name}</span>
                        <span>Vpp: <strong className="dso-measure-tile-val">{formatEngineeringValue(st.pkpk, unit)}</strong></span>
                        <span>Vrms: <strong className="dso-measure-tile-val">{formatEngineeringValue(st.rms, unit)}</strong></span>
                        <span>Mean: <strong className="dso-measure-tile-val">{formatEngineeringValue(st.mean, unit)}</strong></span>
                      </div>
                    );
                  })}
                </div>
              </div>
            </div>
          </>
        ) : (
          <div className="dso-flat-panel" data-testid={`scope-flat-${drawerTab}`}>
            {drawerTab === 'metrics' && (
              <table className="scope-metrics-table">
                <thead>
                  <tr>
                    <th>Signal Trace</th>
                    <th>Minimum</th>
                    <th>Maximum</th>
                    <th>Peak-to-Peak</th>
                    <th>RMS</th>
                    <th>Mean (Avg)</th>
                    <th>Status</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredChannels.map((name) => {
                    const st = signalStats[name];
                    if (!st) return null;
                    const color = colorOf(name);
                    const isHidden = isSignalHidden(name);
                    const unit = inferSignalUnit(name);
                    return (
                      <tr
                        key={name}
                        onClick={() => handleToggleSignal(name)}
                        className={isHidden ? 'row-hidden' : ''}
                        title="Click row to toggle trace visibility"
                      >
                        <td style={{ color, fontWeight: 700 }}>
                          <span className="dso-ch-led" style={{ backgroundColor: color, color, marginRight: 6 }} />
                          {name}
                        </td>
                        <td>{formatEngineeringValue(st.min, unit)}</td>
                        <td>{formatEngineeringValue(st.max, unit)}</td>
                        <td>{formatEngineeringValue(st.pkpk, unit)}</td>
                        <td>{formatEngineeringValue(st.rms, unit)}</td>
                        <td>{formatEngineeringValue(st.mean, unit)}</td>
                        <td>
                          <span className={`channel-status-pill ${isHidden ? 'off' : 'on'}`}>
                            {isHidden ? 'Hidden' : 'Active'}
                          </span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            )}

            {drawerTab === 'fft' && (
              <Suspense fallback={<div className="dso-panel-loading">Loading FFT Spectrum…</div>}>
                <LazyFftPanel
                  time={timeArray}
                  signals={results}
                  activeSignals={visibleSignals}
                  viewStart={win.start}
                  viewEnd={win.end}
                />
              </Suspense>
            )}

            {drawerTab === 'losses' && (
              <Suspense fallback={<div className="dso-panel-loading">Loading Power &amp; Losses…</div>}>
                <LazyLossPanel
                  time={timeArray}
                  signals={results || undefined}
                  activeSignals={visibleSignals}
                  cursorA={cursorA}
                  cursorB={cursorB}
                  colorOf={colorOf}
                  components={components}
                />
              </Suspense>
            )}
          </div>
        )}
      </div>

      {/* Scope Channel Manager Modal */}
      {(Boolean(graphRegister) || selectedScope !== 'all') && (
        <ScopeChannelManager
          isOpen={isChannelManagerOpen}
          onClose={() => setIsChannelManagerOpen(false)}
          scopeName={graphRegister?.name || selectedScope}
          assignedChannels={assignedChannels}
          allAvailableSignals={signalNames}
          colorOf={colorOf}
          onAddChannel={handleAddChannel}
          onRemoveChannel={handleRemoveChannel}
          onAutoAddProbes={handleAutoAddProbes}
          onClearChannels={handleClearChannels}
          displayLayout={effectiveDisplayLayout}
          onDisplayLayoutChange={onDisplayLayoutChange}
          signalGraphs={signalGraphs}
          onSetSignalGraph={handleMoveSignalToGraph}
          onAutoGroupByCategory={handleAutoGroupSignals}
          components={components}
          wires={wires}
          results={results}
          onHighlightComponent={onHighlightComponent}
          onHighlightNet={onHighlightNet}
        />
      )}

      {/* Floating DSO Right-Click Context Menu */}
      {scopeContextMenu && (
        <ScopeContextMenu
          menuRef={scopeContextMenuRef}
          x={scopeContextMenu.x}
          y={scopeContextMenu.y}
          sampleIdx={scopeContextMenu.sampleIdx}
          timeArray={timeArray}
          graphRegister={graphRegister}
          selectedScope={selectedScope}
          effectiveDisplayLayout={effectiveDisplayLayout}
          yScaleMode={yScaleMode}
          drawerTab={drawerTab}
          layoutSubmenuOpen={scopeContextLayoutOpen}
          onLayoutSubmenuOpenChange={setScopeContextLayoutOpen}
          onPlaceCursor={(type, idx) => placeCursorAtSample(type, idx)}
          onSetActiveCursor={setActiveCursor}
          onClearCursors={() => {
            ctrl.clearCursors();
            if (graphRegister) onUpdateGraphRegister?.({ cursorsEnabled: false });
          }}
          onResetZoom={resetZoom}
          onToggleYScaleMode={() => setYScaleMode((prev) => (prev === 'auto' ? 'fixed' : 'auto'))}
          onAutoGroupSignals={handleAutoGroupSignals}
          onSetScopeLayout={setScopeLayout}
          onDisplayLayoutChange={onDisplayLayoutChange}
          onOpenChannelManager={() => setIsChannelManagerOpen(true)}
          onSetDrawerTab={setDrawerTab}
          onExportCsv={handleExportCsv}
          onClose={() => setScopeContextMenu(null)}
        />
      )}
    </div>
  );
}
