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
  formatSignificant,
  parseReadoutDigits,
  type ReadoutDigits,
} from './axisFormat';
import { type TraceRendererMode } from './charts/CanvasTraceLayer';
import { SignalListPanel } from './SignalListPanel';
import { suggestKeySignals } from './probeSuggestions';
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
  IconExport,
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
import { hasRemainingTargetTime } from './simSettings';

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
  /** True when the simulation retained solver state and can resume or continue. */
  canContinue?: boolean;
  /** Last simulated time reached in seconds. */
  simulatedTime?: number | null;
  /** Target simulation end time in seconds. */
  targetTime?: number | null;
  /** Optional callback to resume or continue a timed-out/completed simulation. */
  onContinueSimulation?: (additionalTime?: number, timeoutSeconds?: number) => void;
  /** Display string for default +Continue duration (e.g. "20m"). */
  continueDurationStr?: string;
  /** Numeric default +Continue duration in seconds. */
  continueDurationSec?: number;
  /** Active wall-clock timeout in seconds, if configured. */
  timeoutSeconds?: number;
  /** Active simulation time step in seconds, used for remaining-time threshold checks. */
  timeStepSec?: number;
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
  canContinue,
  simulatedTime,
  targetTime,
  onContinueSimulation,
  continueDurationStr,
  continueDurationSec,
  timeoutSeconds,
  timeStepSec,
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

  const referenceResults = ctrl.referenceResults ?? null;
  const referenceLabel = ctrl.referenceLabel ?? null;
  const pinReference = ctrl.pinReference;
  const clearReference = ctrl.clearReference;
  const mathChannels = ctrl.mathChannels ?? [];
  const mathErrors = ctrl.mathErrors ?? {};
  const addMathChannel = ctrl.addMathChannel;
  const updateMathChannel = ctrl.updateMathChannel;
  const removeMathChannel = ctrl.removeMathChannel;
  const effectiveResults = ctrl.effectiveResults ?? results;

  const [isChannelManagerOpen, setIsChannelManagerOpen] = useState(false);
  const [mathBarOpen, setMathBarOpen] = useState(false);
  const [mathNameDraft, setMathNameDraft] = useState('P_math');
  const [mathExprDraft, setMathExprDraft] = useState('');
  const [digits, setDigits] = useState<ReadoutDigits>(() => {
    try {
      return parseReadoutDigits(localStorage.getItem('gecko-readout-digits'));
    } catch {
      return 'auto';
    }
  });
  const [rendererMode, setRendererMode] = useState<TraceRendererMode>(() => {
    try {
      const v = localStorage.getItem('gecko-trace-renderer');
      return v === 'svg' || v === 'canvas' ? v : 'auto';
    } catch {
      return 'auto';
    }
  });
  const [allSignalsOpen, setAllSignalsOpen] = useState(false);
  const [suggestionsDismissed, setSuggestionsDismissed] = useState(false);
  const [editingMathId, setEditingMathId] = useState<string | null>(null);

  const nextMathName = useCallback(
    (existing: { name: string }[]) => {
      const taken = new Set([
        ...existing.map((c) => c.name.trim().toLowerCase()),
        ...signalNames.map((s) => s.toLowerCase()),
      ]);
      let idx = 1;
      while (taken.has(`math_${idx}`)) idx++;
      return `math_${idx}`;
    },
    [signalNames],
  );

  const formatMathRef = useCallback((sig: string) => {
    if (/^[VI]\([^)]+\)$/i.test(sig) || /^[a-zA-Z_$][a-zA-Z0-9_.|$]*$/.test(sig)) {
      return sig;
    }
    return `[${sig}]`;
  }, []);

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
  const hadHoverSignalRef = useRef(false);

  useEffect(() => {
    if (!hoveredSignal) {
      if (hadHoverSignalRef.current) {
        hadHoverSignalRef.current = false;
        onHighlightComponent?.(null);
        onHighlightNet?.(null);
      }
      return;
    }
    hadHoverSignalRef.current = true;
    const vCompMatch = /^V\(([^|)]+)\)$/.exec(hoveredSignal);
    const iCompMatch = /^I\(([^)]+)\)$/.exec(hoveredSignal);
    if (iCompMatch) {
      onHighlightComponent?.(iCompMatch[1].trim());
      onHighlightNet?.(null);
    } else if (vCompMatch) {
      const inner = vCompMatch[1].trim();
      const comp = components.find((c) => c.name === inner);
      if (comp) {
        onHighlightComponent?.(comp.name);
        onHighlightNet?.(null);
      } else {
        onHighlightComponent?.(null);
        onHighlightNet?.(inner);
      }
    } else {
      onHighlightComponent?.(null);
      onHighlightNet?.(hoveredSignal);
    }
  }, [hoveredSignal, components, onHighlightComponent, onHighlightNet]);

  useEffect(() => {
    return () => {
      if (hadHoverSignalRef.current) {
        onHighlightComponent?.(null);
        onHighlightNet?.(null);
      }
    };
  }, [onHighlightComponent, onHighlightNet]);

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

  const activeMathNames = useMemo(
    () =>
      mathChannels
        .filter((ch) => ch.enabled && ch.name.trim() && effectiveResults?.[ch.name.trim()])
        .map((ch) => ch.name.trim()),
    [mathChannels, effectiveResults],
  );

  const filteredChannels = useMemo(() => {
    const base = graphRegister ? graphRegister.signals : scopeChannelNames;
    if (activeMathNames.length === 0) return base;
    const set = new Set(base);
    for (const m of activeMathNames) set.add(m);
    return Array.from(set);
  }, [graphRegister, scopeChannelNames, activeMathNames]);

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
    if (!effectiveResults || timeArray.length === 0) return;
    const cols = visibleSignals.length > 0 ? visibleSignals : signalNames;
    const rows: string[] = [['t', ...cols].join(',')];
    for (let i = 0; i < timeArray.length; i++) {
      rows.push([String(timeArray[i]), ...cols.map((c) => String(effectiveResults[c]?.[i] ?? ''))].join(','));
    }
    const blob = new Blob([rows.join('\n')], { type: 'text/csv' });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `${(filename || 'gecko-scope').replace(/\s+/g, '_')}.csv`;
    anchor.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }, [effectiveResults, timeArray, visibleSignals, signalNames, filename]);

  const handleExportPng = useCallback(() => {
    const container = chartContainerRef.current;
    if (!container) return;

    const parsePixelAttr = (raw: string | null): number => {
      if (!raw || raw.includes('%')) return 0;
      const val = parseFloat(raw);
      return Number.isFinite(val) && val > 0 ? val : 0;
    };

    const resolveSvgDimensions = (svg: SVGSVGElement): { w: number; h: number } => {
      const rect = svg.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        return { w: rect.width, h: rect.height };
      }
      const attrW = parsePixelAttr(svg.getAttribute('width'));
      const attrH = parsePixelAttr(svg.getAttribute('height'));
      if (attrW > 0 && attrH > 0) {
        return { w: attrW, h: attrH };
      }
      const vb = svg.viewBox?.baseVal;
      if (vb && vb.width > 0 && vb.height > 0) {
        return { w: vb.width, h: vb.height };
      }
      const vbAttr = svg.getAttribute('viewBox');
      if (vbAttr) {
        const parts = vbAttr.trim().split(/[\s,]+/).map(Number);
        if (parts.length === 4 && parts[2]! > 0 && parts[3]! > 0) {
          return { w: parts[2]!, h: parts[3]! };
        }
      }
      return { w: 0, h: 0 };
    };

    const layers = Array.from(container.querySelectorAll('canvas, svg')).filter((el) => {
      if (el instanceof HTMLCanvasElement) {
        return el.width > 0 && el.height > 0;
      }
      if (el instanceof SVGSVGElement) {
        if (el.closest('button')) return false;
        const dim = resolveSvgDimensions(el);
        return dim.w > 0 && dim.h > 0;
      }
      return false;
    });
    if (layers.length === 0) {
      console.warn('Scope PNG export found no chart canvas or SVG layers to export.');
      return;
    }

    const serializeStyledSvg = (svg: SVGSVGElement, w: number, h: number): string => {
      const clone = svg.cloneNode(true) as SVGSVGElement;
      if (!clone.getAttribute('xmlns')) {
        clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
      }
      clone.setAttribute('width', String(w));
      clone.setAttribute('height', String(h));

      if (typeof window !== 'undefined' && typeof getComputedStyle === 'function') {
        const srcNodes = [svg, ...Array.from(svg.querySelectorAll('*'))];
        const dstNodes = [clone, ...Array.from(clone.querySelectorAll('*'))];
        const styleProps = [
          'fill',
          'stroke',
          'stroke-width',
          'stroke-dasharray',
          'stroke-linecap',
          'stroke-linejoin',
          'opacity',
          'font-family',
          'font-size',
          'font-weight',
          'text-anchor',
          'dominant-baseline',
        ];
        const count = Math.min(srcNodes.length, dstNodes.length);
        for (let i = 0; i < count; i++) {
          const src = srcNodes[i]!;
          const dst = dstNodes[i]!;
          const computed = getComputedStyle(src);
          for (const prop of styleProps) {
            const val = computed.getPropertyValue(prop)?.trim();
            if (val) {
              dst.setAttribute(prop, val);
            }
          }
        }
      }
      return new XMLSerializer().serializeToString(clone);
    };

    const loadSvgImage = (svgMarkup: string): Promise<HTMLImageElement | null> =>
      new Promise((resolve) => {
        if (typeof Image === 'undefined' || typeof URL.createObjectURL !== 'function') {
          resolve(null);
          return;
        }
        const svgBlob = new Blob([svgMarkup], { type: 'image/svg+xml;charset=utf-8' });
        const svgUrl = URL.createObjectURL(svgBlob);
        const img = new Image();
        img.onload = () => {
          URL.revokeObjectURL(svgUrl);
          resolve(img);
        };
        img.onerror = (err) => {
          URL.revokeObjectURL(svgUrl);
          console.warn('Scope PNG export failed to rasterize SVG layer:', err);
          resolve(null);
        };
        img.src = svgUrl;
      });

    void (async () => {
      try {
        const containerRect = container.getBoundingClientRect();
        const scale = typeof window !== 'undefined' ? Math.max(1, window.devicePixelRatio || 1) : 1;
        const hasContainerBox = containerRect.width > 0 && containerRect.height > 0;
        let outW = hasContainerBox ? Math.max(1, Math.round(containerRect.width * scale)) : 0;
        let outH = hasContainerBox ? Math.max(1, Math.round(containerRect.height * scale)) : 0;
        if (outW === 0 || outH === 0) {
          for (const el of layers) {
            if (el instanceof HTMLCanvasElement) {
              outW = Math.max(outW, el.width);
              outH = Math.max(outH, el.height);
            } else if (el instanceof SVGSVGElement) {
              const dim = resolveSvgDimensions(el);
              outW = Math.max(outW, Math.round(dim.w * scale));
              outH = Math.max(outH, Math.round(dim.h * scale));
            }
          }
        }
        if (outW <= 0 || outH <= 0) return;

        const outCanvas = document.createElement('canvas');
        outCanvas.width = outW;
        outCanvas.height = outH;
        const ctx = outCanvas.getContext?.('2d');
        if (!ctx) return;

        let bgColor = '';
        if (typeof window !== 'undefined' && typeof getComputedStyle === 'function') {
          const rootStyle = getComputedStyle(document.documentElement);
          bgColor =
            rootStyle.getPropertyValue('--chart-plot-bg').trim() ||
            rootStyle.getPropertyValue('--chart-bg').trim() ||
            rootStyle.getPropertyValue('--bg').trim() ||
            getComputedStyle(container).backgroundColor ||
            '';
        }
        if (bgColor && bgColor !== 'transparent') {
          ctx.fillStyle = bgColor;
          ctx.fillRect(0, 0, outW, outH);
        }

        for (const el of layers) {
          const elRect = el.getBoundingClientRect();
          const hasElBox = hasContainerBox && elRect.width > 0 && elRect.height > 0;
          const dx = hasElBox ? Math.round((elRect.left - containerRect.left) * scale) : 0;
          const dy = hasElBox ? Math.round((elRect.top - containerRect.top) * scale) : 0;
          const dw = hasElBox ? Math.round(elRect.width * scale) : outW;
          const dh = hasElBox ? Math.round(elRect.height * scale) : outH;

          if (el instanceof HTMLCanvasElement) {
            ctx.drawImage(el, dx, dy, dw, dh);
          } else if (el instanceof SVGSVGElement) {
            const dim = resolveSvgDimensions(el);
            if (dim.w <= 0 || dim.h <= 0) continue;
            const markup = serializeStyledSvg(el, dim.w, dim.h);
            const img = await loadSvgImage(markup);
            if (img) {
              ctx.drawImage(img, dx, dy, dw, dh);
            }
          }
        }

        if (typeof outCanvas.toBlob === 'function') {
          const baseName = (filename || 'gecko-scope').replace(/\s+/g, '_');
          outCanvas.toBlob((blob) => {
            if (!blob) {
              console.warn('Scope PNG export produced an empty image blob.');
              return;
            }
            const url = URL.createObjectURL(blob);
            const anchor = document.createElement('a');
            anchor.href = url;
            anchor.download = `${baseName}.png`;
            anchor.click();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
          }, 'image/png');
        }
      } catch (err) {
        console.warn('Scope PNG export failed:', err);
      }
    })();
  }, [chartContainerRef, filename]);

  const handleOpenChartContextMenu = useCallback(
    (x: number, y: number, sampleIdx: number | null) => {
      setScopeContextMenu({ x, y, sampleIdx });
    },
    [],
  );

  const suggestedProbes = useMemo(() => {
    if (suggestionsDismissed) return [];
    return suggestKeySignals(components, wires ?? [], effectiveResults);
  }, [suggestionsDismissed, components, wires, effectiveResults]);

  const handleDropSignalToNewGraph = useCallback(
    (sig: string) => {
      if (!graphRegister) {
        handleAddChannel(sig);
        return;
      }
      const nextNum = Math.min(3, Math.max(2, graphRegister.numGraphs + 1)) as 2 | 3;
      const nextSignals = graphRegister.signals.includes(sig)
        ? graphRegister.signals
        : [...graphRegister.signals, sig];
      const nextGraphs = { ...graphRegister.signalGraphs, [sig]: nextNum };
      onUpdateGraphRegister?.({
        numGraphs: nextNum,
        signals: nextSignals,
        signalGraphs: nextGraphs,
      });
    },
    [graphRegister, handleAddChannel, onUpdateGraphRegister],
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

          {effectiveResults && signalNames.length > 0 && (
            <button
              type="button"
              className={`sim-mini-btn ${allSignalsOpen ? 'active' : ''}`}
              data-testid="scope-all-signals-btn"
              onClick={() => setAllSignalsOpen((p) => !p)}
              title="Toggle searchable All Signals side panel with drag-to-graph"
            >
              All Signals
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
          <div
            className={`dso-status-pill ${
              isRunning
                ? 'running'
                : status === 'TIMED_OUT'
                  ? 'timed-out'
                  : status === 'FAILED' || errorMessage
                    ? 'stop'
                    : results
                      ? 'auto'
                      : 'stop'
            }`}
          >
            <span className="dso-status-dot" />
            {isRunning
              ? 'RUNNING'
              : status === 'TIMED_OUT'
                ? 'TIMED OUT'
                : status === 'FAILED' || errorMessage
                  ? 'FAILED'
                  : results
                    ? 'AUTO'
                    : 'STOP'}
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

            {/* Keep as Reference Toggle */}
            {referenceResults && (
              <span className="scope-ref-pill" data-testid="scope-ref-pill" title={`Pinned reference run: ${referenceLabel || 'Pinned'}`}>
                Ref: {referenceLabel || 'Pinned'}
              </span>
            )}
            {effectiveResults && (
              <button
                type="button"
                className={`sim-mini-btn scope-ctrl-btn ${referenceResults ? 'active' : ''}`}
                data-testid="scope-pin-ref-btn"
                onClick={() => {
                  if (referenceResults) {
                    clearReference?.();
                  } else {
                    pinReference?.(filename || 'Pinned');
                  }
                }}
                title={
                  referenceResults
                    ? `Clear reference ghost overlay (${referenceLabel || 'Pinned'})`
                    : 'Pin current waveforms as dashed ghost reference for comparison'
                }
              >
                {referenceResults ? 'Clear Ref' : 'Pin Ref'}
              </button>
            )}

            {/* Save / clear per-tab default zoom window on GraphRegister */}
            {graphRegister && view && onUpdateGraphRegister && (
              <button
                type="button"
                className="sim-mini-btn scope-ctrl-btn"
                data-testid="scope-save-zoom-btn"
                onClick={() =>
                  onUpdateGraphRegister({
                    defaultTStart: view.start,
                    defaultTEnd: view.end,
                  })
                }
                title="Save the current zoom window as this tab's default view"
              >
                Set Zoom Default
              </button>
            )}
            {graphRegister &&
              graphRegister.defaultTStart != null &&
              graphRegister.defaultTEnd != null &&
              onUpdateGraphRegister && (
                <button
                  type="button"
                  className="sim-mini-btn scope-ctrl-btn"
                  data-testid="scope-clear-zoom-btn"
                  onClick={() =>
                    onUpdateGraphRegister({
                      defaultTStart: null,
                      defaultTEnd: null,
                    })
                  }
                  title="Clear this tab's saved default zoom window (fit full run)"
                >
                  Clear Default
                </button>
              )}

            {/* Waveform Math Toggle */}
            <button
              type="button"
              className={`sim-mini-btn scope-ctrl-btn ${mathBarOpen || mathChannels.length > 0 ? 'active' : ''}`}
              data-testid="scope-math-toggle-btn"
              onClick={() => setMathBarOpen((prev) => !prev)}
              title="Open Waveform Math expression builder (fx)"
            >
              fx Math{mathChannels.length > 0 ? ` (${mathChannels.length})` : ''}
            </button>

            {/* Trace Renderer Mode (Canvas2D / SVG) */}
            <button
              type="button"
              className={`sim-mini-btn scope-ctrl-btn ${rendererMode === 'svg' ? '' : 'active'}`}
              data-testid="scope-renderer-toggle"
              onClick={() => {
                const next: TraceRendererMode = rendererMode === 'svg' ? 'auto' : 'svg';
                setRendererMode(next);
                try {
                  localStorage.setItem('gecko-trace-renderer', next);
                } catch {
                  /* storage unavailable */
                }
              }}
              title={
                rendererMode === 'svg'
                  ? 'Currently forcing SVG traces — click to enable Canvas2D fast mode'
                  : 'Canvas2D fast trace mode (auto SVG fallback) — click to force SVG'
              }
            >
              {rendererMode === 'svg' ? 'SVG' : 'Canvas'}
            </button>

            {/* Digits precision selector */}
            <label className="scope-digits-wrap" title="Significant digits for axis & waveform readouts">
              <span className="scope-digits-label">Digits</span>
              <select
                className="scope-digits-select"
                data-testid="scope-digits-select"
                aria-label="Readout significant digits"
                value={String(digits)}
                onChange={(e) => {
                  const next = parseReadoutDigits(e.target.value);
                  setDigits(next);
                  try {
                    localStorage.setItem('gecko-readout-digits', String(next));
                  } catch {
                    // ALLOWED: localStorage may be unavailable in private or restricted browsers
                  }
                }}
              >
                <option value="auto">Auto</option>
                <option value="3">3</option>
                <option value="4">4</option>
                <option value="5">5</option>
                <option value="6">6</option>
                <option value="7">7</option>
                <option value="8">8</option>
                <option value="9">9</option>
              </select>
            </label>

            {/* Export PNG */}
            <button
              type="button"
              className="sim-mini-btn scope-ctrl-btn"
              data-testid="scope-export-png-btn"
              disabled={!effectiveResults || timeArray.length === 0}
              onClick={handleExportPng}
              title="Export active scope chart canvas as a PNG image"
            >
              <IconExport size={12} /> Export PNG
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

      {/* Collapsible Waveform Math Bar */}
      {drawerTab === null && mathBarOpen && (
        <div className="scope-math-bar" data-testid="scope-math-bar">
          <div className="scope-math-form">
            <span className="scope-math-label">fx</span>
            <input
              type="text"
              className="scope-math-name-input"
              aria-label="Math channel name"
              placeholder="Name"
              value={mathNameDraft}
              onChange={(e) => setMathNameDraft(e.target.value)}
            />
            <span className="scope-math-eq">=</span>
            <input
              type="text"
              className="scope-math-expr-input"
              aria-label="Math expression"
              placeholder="e.g. V_out * I_L or deriv(V_out)"
              value={mathExprDraft}
              onChange={(e) => setMathExprDraft(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && mathNameDraft.trim() && mathExprDraft.trim()) {
                  if (editingMathId) {
                    updateMathChannel?.(editingMathId, {
                      name: mathNameDraft.trim(),
                      expr: mathExprDraft.trim(),
                    });
                    setEditingMathId(null);
                    setMathExprDraft('');
                    setMathNameDraft(nextMathName(mathChannels));
                  } else {
                    const nextChs = [...mathChannels, { name: mathNameDraft.trim() }];
                    addMathChannel?.(mathNameDraft, mathExprDraft);
                    setMathExprDraft('');
                    setMathNameDraft(nextMathName(nextChs));
                  }
                } else if (e.key === 'Escape' && editingMathId) {
                  setEditingMathId(null);
                  setMathExprDraft('');
                  setMathNameDraft(nextMathName(mathChannels));
                }
              }}
            />
            <button
              type="button"
              className="sim-mini-btn active"
              data-testid="scope-math-add-btn"
              disabled={!mathNameDraft.trim() || !mathExprDraft.trim()}
              onClick={() => {
                if (!mathNameDraft.trim() || !mathExprDraft.trim()) return;
                if (editingMathId) {
                  updateMathChannel?.(editingMathId, {
                    name: mathNameDraft.trim(),
                    expr: mathExprDraft.trim(),
                  });
                  setEditingMathId(null);
                  setMathExprDraft('');
                  setMathNameDraft(nextMathName(mathChannels));
                } else {
                  const nextChs = [...mathChannels, { name: mathNameDraft.trim() }];
                  addMathChannel?.(mathNameDraft, mathExprDraft);
                  setMathExprDraft('');
                  setMathNameDraft(nextMathName(nextChs));
                }
              }}
            >
              {editingMathId ? 'Save Trace' : 'Add Trace'}
            </button>
            {editingMathId && (
              <button
                type="button"
                className="sim-mini-btn"
                onClick={() => {
                  setEditingMathId(null);
                  setMathExprDraft('');
                  setMathNameDraft(nextMathName(mathChannels));
                }}
              >
                Cancel
              </button>
            )}
            {signalNames.length >= 2 && (
              <div className="scope-math-presets">
                <button
                  type="button"
                  className="scope-math-preset-btn"
                  onClick={() =>
                    setMathExprDraft(`${formatMathRef(signalNames[0])} * ${formatMathRef(signalNames[1])}`)
                  }
                  title="Multiply first two signals"
                >
                  A*B
                </button>
                <button
                  type="button"
                  className="scope-math-preset-btn"
                  onClick={() =>
                    setMathExprDraft(`${formatMathRef(signalNames[0])} - ${formatMathRef(signalNames[1])}`)
                  }
                  title="Difference of first two signals"
                >
                  A-B
                </button>
                <button
                  type="button"
                  className="scope-math-preset-btn"
                  onClick={() => setMathExprDraft(`deriv(${formatMathRef(signalNames[0])})`)}
                  title="Time derivative of first signal"
                >
                  d/dt
                </button>
              </div>
            )}
          </div>
          {mathChannels.length > 0 && (
            <div className="scope-math-chips">
              {mathChannels.map((ch) => {
                const err = mathErrors[ch.id];
                return (
                  <div
                    key={ch.id}
                    className={`scope-math-chip${err ? ' error' : ''}`}
                    title={err || `${ch.name} = ${ch.expr}`}
                  >
                    <input
                      type="checkbox"
                      checked={ch.enabled}
                      onChange={(e) => updateMathChannel?.(ch.id, { enabled: e.target.checked })}
                      aria-label={`Enable math channel ${ch.name}`}
                    />
                    <span className="scope-math-chip-name">{ch.name}</span>
                    <span className="scope-math-chip-expr">= {ch.expr}</span>
                    {err && <span className="scope-math-chip-err">! {err}</span>}
                    <button
                      type="button"
                      className="scope-math-chip-edit"
                      onClick={() => {
                        setEditingMathId(ch.id);
                        setMathNameDraft(ch.name);
                        setMathExprDraft(ch.expr);
                      }}
                      aria-label={`Edit math channel ${ch.name}`}
                      title="Edit math expression"
                    >
                      ✎
                    </button>
                    <button
                      type="button"
                      className="scope-math-chip-del"
                      onClick={() => {
                        if (editingMathId === ch.id) {
                          setEditingMathId(null);
                          setMathExprDraft('');
                        }
                        removeMathChannel?.(ch.id);
                      }}
                      aria-label={`Remove math channel ${ch.name}`}
                    >
                      ×
                    </button>
                  </div>
                );
              })}
            </div>
          )}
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
        {!effectiveResults || signalNames.length === 0 ? (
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
          <div className="dso-bezel-main-row" style={{ flex: 1 }}>
            <div className="scope-empty-state" data-testid="scope-no-channels-state" style={{ flex: 1 }}>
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
              {suggestedProbes.length > 0 && (
                <div className="scope-suggested-probes" data-testid="scope-suggested-probes">
                  <div className="scope-suggested-title">Suggested key signals:</div>
                  <div className="scope-suggested-chips">
                    {suggestedProbes.map((sig) => (
                      <span key={sig} className="scope-suggested-chip">
                        {sig}
                      </span>
                    ))}
                  </div>
                  <div className="scope-suggested-actions">
                    <button
                      type="button"
                      className="sim-mini-btn active"
                      data-testid="scope-add-suggested-btn"
                      onClick={() => {
                        if (graphRegister) {
                          const nextSignals = Array.from(
                            new Set([...graphRegister.signals, ...suggestedProbes]),
                          );
                          onUpdateGraphRegister?.({ signals: nextSignals });
                        } else if (activeScopeBlock && onSetLabel) {
                          const existing = [...(activeScopeBlock.inputLabels || [])];
                          let nextIdx = existing.length;
                          for (const sig of suggestedProbes) {
                            if (!existing.includes(sig)) {
                              onSetLabel(activeScopeBlock.name, 'x', nextIdx, sig);
                              existing.push(sig);
                              nextIdx++;
                            }
                          }
                        }
                      }}
                    >
                      Add Suggested
                    </button>
                    <button
                      type="button"
                      className="sim-mini-btn"
                      data-testid="scope-dismiss-suggested-btn"
                      onClick={() => setSuggestionsDismissed(true)}
                    >
                      Dismiss
                    </button>
                  </div>
                </div>
              )}
            </div>
            {allSignalsOpen && (
              <div className="dso-signal-rail-slot">
                <SignalListPanel
                  signalNames={signalNames}
                  activeChannels={filteredChannels}
                  results={effectiveResults}
                  timeArray={timeArray}
                  hoverIndex={hoverIndex}
                  cursorIndex={cursorA}
                  colorOf={colorOf}
                  digits={digits}
                  onToggleChannel={(sig) => {
                    const mathMatch = mathChannels.find((ch) => ch.name.trim() === sig);
                    if (mathMatch) {
                      updateMathChannel?.(mathMatch.id, { enabled: !mathMatch.enabled });
                    } else if (filteredChannels.includes(sig)) {
                      handleRemoveChannel(sig);
                    } else {
                      handleAddChannel(sig);
                    }
                  }}
                  onHoverSignal={setHoveredSignal}
                  onClose={() => setAllSignalsOpen(false)}
                />
              </div>
            )}
          </div>
        ) : drawerTab === null ? (
          <>
            {status === 'TIMED_OUT' && (
              <div className="sim-timeout-banner scope-timeout-banner" data-testid="scope-timeout-banner" role="status">
                <div className="sim-timeout-banner-text">
                  <IconWarning size={12} />{' '}
                  <span>
                    Simulation timed out
                    {simulatedTime != null ? ` at ${formatEngineeringValue(simulatedTime, 's')}` : ''}
                    {targetTime != null ? ` of ${formatEngineeringValue(targetTime, 's')}` : ''} — partial waveforms shown.
                  </span>
                </div>
                {canContinue === true && onContinueSimulation && (
                  <div className="scope-timeout-actions">
                    {hasRemainingTargetTime(status, simulatedTime, targetTime, timeStepSec) && (
                      <button
                        type="button"
                        data-testid="scope-resume-timeout-btn"
                        className="sim-btn toolbar-resume-btn"
                        onClick={() => onContinueSimulation(undefined, timeoutSeconds)}
                      >
                        <IconPlay size={11} /> Resume
                      </button>
                    )}
                    <button
                      type="button"
                      data-testid="scope-continue-btn"
                      className="sim-btn resume"
                      onClick={() => onContinueSimulation(continueDurationSec, timeoutSeconds)}
                    >
                      <IconPlay size={11} /> +Continue{continueDurationStr ? ` +${continueDurationStr}` : ''}
                    </button>
                  </div>
                )}
              </div>
            )}
            {/* The Oscilloscope Screen Bezel */}
            <div className="dso-screen-bezel">
              <div className="dso-bezel-main-row">
              {/* Central Chart Viewport with responsive ResizeObserver */}
              <div className="dso-chart-container" ref={chartContainerRef}>
                {effectiveDisplayLayout === 'stacked' ? (
                  <FullScreenStackedChart
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={effectiveResults!}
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
                    referenceSignals={referenceResults}
                    referenceTime={referenceResults?.time ?? null}
                    digits={digits}
                    rendererMode={rendererMode}
                    onDropSignal={handleAddChannel}
                  />
                ) : effectiveDisplayLayout === '2-graphs' || effectiveDisplayLayout === '3-graphs' ? (
                  <FullScreenMultiGraphChart
                    numGraphs={effectiveDisplayLayout === '2-graphs' ? 2 : 3}
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={effectiveResults!}
                    activeSignals={visibleSignals}
                    signalGraphs={effectiveSignalGraphs}
                    onDropSignalToGraph={(sig, targetG) => {
                      if (graphRegister && !graphRegister.signals.includes(sig)) {
                        onUpdateGraphRegister?.({
                          signals: [...graphRegister.signals, sig],
                          signalGraphs: { ...graphRegister.signalGraphs, [sig]: targetG as 1 | 2 | 3 },
                        });
                      } else if (!graphRegister && !assignedChannels.includes(sig)) {
                        handleAddChannel(sig, targetG);
                        handleMoveSignalToGraph(sig, targetG);
                      } else {
                        handleMoveSignalToGraph(sig, targetG);
                      }
                    }}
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
                    referenceSignals={referenceResults}
                    referenceTime={referenceResults?.time ?? null}
                    digits={digits}
                    rendererMode={rendererMode}
                  />
                ) : (
                  <FullScreenOverlayChart
                    width={chartDimensions.width}
                    height={chartDimensions.height}
                    time={timeArray}
                    signals={effectiveResults!}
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
                    referenceSignals={referenceResults}
                    referenceTime={referenceResults?.time ?? null}
                    digits={digits}
                    rendererMode={rendererMode}
                    onDropSignal={handleAddChannel}
                  />
                )}
              </div>

              {allSignalsOpen && (
                <div className="dso-signal-rail-slot">
                  <SignalListPanel
                    signalNames={signalNames}
                    activeChannels={filteredChannels}
                    results={effectiveResults}
                    timeArray={timeArray}
                    hoverIndex={hoverIndex}
                    cursorIndex={cursorA}
                    colorOf={colorOf}
                    digits={digits}
                    onToggleChannel={(sig) => {
                      const mathMatch = mathChannels.find((ch) => ch.name.trim() === sig);
                      if (mathMatch) {
                        updateMathChannel?.(mathMatch.id, { enabled: !mathMatch.enabled });
                      } else if (filteredChannels.includes(sig)) {
                        handleRemoveChannel(sig);
                      } else {
                        handleAddChannel(sig);
                      }
                    }}
                    onHoverSignal={setHoveredSignal}
                    onClose={() => setAllSignalsOpen(false)}
                  />
                  {(!graphRegister || graphRegister.numGraphs < 3) && (
                    <div
                      className="signal-rail-new-graph-drop"
                      data-testid="signal-new-graph-drop"
                      onDragOver={(e) => {
                        if (e.dataTransfer.types.includes('text/gecko-signal')) {
                          e.preventDefault();
                        }
                      }}
                      onDrop={(e) => {
                        const sig = e.dataTransfer.getData('text/gecko-signal');
                        if (sig) {
                          e.preventDefault();
                          handleDropSignalToNewGraph(sig);
                        }
                      }}
                    >
                      + Drop here for New Graph
                    </div>
                  )}
                </div>
              )}
              </div>

              {/* Screen Bottom Quick-Measurement Strip */}
              <div className="dso-quick-measure-bar">
                <div className="dso-quick-tiles">
                  {cursorsEnabled && ctrl.cursorMeasurements && (
                    <div
                      className="dso-measure-tile dso-cursor-tile"
                      data-testid="dso-quick-cursor-tile"
                    >
                      {ctrl.cursorMeasurements.timeA !== null && (
                        <span>
                          A: <strong className="dso-measure-tile-val">{formatSignificant(ctrl.cursorMeasurements.timeA, 's', digits)}</strong>
                        </span>
                      )}
                      {ctrl.cursorMeasurements.timeB !== null && (
                        <span>
                          B: <strong className="dso-measure-tile-val">{formatSignificant(ctrl.cursorMeasurements.timeB, 's', digits)}</strong>
                        </span>
                      )}
                      {ctrl.cursorMeasurements.dt !== null && (
                        <>
                          <span>
                            Δt: <strong className="dso-measure-tile-val">{formatSignificant(ctrl.cursorMeasurements.dt, 's', digits)}</strong>
                          </span>
                          {ctrl.cursorMeasurements.freq !== null && (
                            <span>
                              1/Δt: <strong className="dso-measure-tile-val">{formatSignificant(ctrl.cursorMeasurements.freq, 'Hz', digits)}</strong>
                            </span>
                          )}
                        </>
                      )}
                    </div>
                  )}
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
                        <span>{unit === 'V' ? 'Vpp' : unit === 'A' ? 'Ipp' : 'Pk-Pk'}: <strong className="dso-measure-tile-val">{formatSignificant(st.pkpk, unit, digits)}</strong></span>
                        <span>{unit === 'V' ? 'Vrms' : unit === 'A' ? 'Irms' : 'RMS'}: <strong className="dso-measure-tile-val">{formatSignificant(st.rms, unit, digits)}</strong></span>
                        <span>Mean: <strong className="dso-measure-tile-val">{formatSignificant(st.pkpk > 0 && Math.abs(st.mean) < st.pkpk * 1e-11 ? 0 : st.mean, unit, digits)}</strong></span>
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
                        <td>{formatSignificant(st.min, unit, digits)}</td>
                        <td>{formatSignificant(st.max, unit, digits)}</td>
                        <td>{formatSignificant(st.pkpk, unit, digits)}</td>
                        <td>{formatSignificant(st.rms, unit, digits)}</td>
                        <td>{formatSignificant(st.mean, unit, digits)}</td>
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
                  signals={effectiveResults}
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
                  signals={effectiveResults || undefined}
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
          results={effectiveResults}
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
          onExportPng={handleExportPng}
          onClose={() => setScopeContextMenu(null)}
        />
      )}
    </div>
  );
}
