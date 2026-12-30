/**
 * Application Shell: top navigation bar with file menus & built-in examples,
 * simulation actions, command palette (Ctrl+K), component palette,
 * interactive schematic canvas, structured properties inspector, and workspace tabs.
 *
 * Central keyboard interaction layer powered by keybindings.ts.
 */
import { lazy, useEffect, useRef, useState, useCallback, useMemo } from 'react';
import { LazyBoundary } from './LazyBoundary';
import type { EditorComponent } from './model/types';
import { LkComponentType } from './model/constants';
import { useEditor } from './hooks/useEditor';
import { Sheet, type SheetFocusTarget } from './canvas/Sheet';
import { Palette } from './palette/Palette';
import { PropertiesPanel } from './properties/PropertiesPanel';
import { useScopeController } from './simulation/useScopeController';
import { resolveShortcut, KEYBINDINGS } from './model/keybindings';
import { routeAvoidingObstacles, routingBlockedCells, densePoints } from './canvas/WireRouter';
import {
  isWireEndPointConnected,
  buildCircuitDiagnostics,
  type DiagnosticItem,
  type DiagnosticQuickFix,
} from './model/validation';
import {
  registerOpenFileHandler,
  isDesktop,
  hasNativeFileSystemAccess,
  canUseNativeLibraryDialog,
  openFileNative,
  openNativeLibraryNative,
  probeLocalFsBridge,
  confirmDialogNative,
  setWindowTitleNative,
} from './desktop';
import { getAiLock, getEngineVersion, getRawCircuit, setAiLock } from './api/client';
import { findScopeBlocks, findScriptBlocks, isScopeComponent, isScriptComponent } from './simulation/scopes';
import { SimToolbarStrip } from './simulation/SimToolbarStrip';
import { ConfirmDialog } from './modals/ConfirmDialog';
import {
  IconUndo,
  IconRedo,
  IconRotateCw,
  IconRotateCcw,
  IconCopy,
  IconTrash,
  IconClear,
  IconCurves,
  IconEdit,
  IconGrid1,
  IconGrid2,
  IconLocate,
  IconPlay,
  IconPlus,
  IconSchematic,
  IconScope,
  IconScript,
  IconSearch,
  IconSettings,
  IconThemeDark,
  IconThemeLight,
} from './icons';
import { DiagnosticsBadge, DiagnosticsDrawer } from './simulation/DiagnosticsDrawer';
import { useAutoUpdater } from './tools/useAutoUpdater';
import { formatVersionBadge } from './tools/releaseNotes';
import { captureSchematicSvgSnapshot } from './tools/htmlReport';
import { addExample } from './model/examplesService';
import { FileMenu } from './nav/FileMenu';
import { ViewMenu } from './nav/ViewMenu';
import { AgentPresenceBar } from './canvas/AgentPresenceBar';
import { supportsComponentBypass } from './model/componentSchema';
import {
  clampUiZoom,
  isLightTheme,
  nextTheme,
  normalizeTheme,
  type ThemeId,
  type UiZoomLevel,
} from './model/theme';

const LazyExamplesModal = lazy(() =>
  import('./modals/ExamplesModal').then((m) => ({ default: m.ExamplesModal })),
);
const LazyScriptViewTab = lazy(() =>
  import('./properties/ScriptViewTab').then((m) => ({ default: m.ScriptViewTab })),
);
const LazyNativeCViewTab = lazy(() =>
  import('./properties/NativeCViewTab').then((m) => ({ default: m.NativeCViewTab })),
);
const LazyScopeViewTab = lazy(() =>
  import('./simulation/ScopeViewTab').then((m) => ({ default: m.ScopeViewTab })),
);
const LazyScopePropertiesPanel = lazy(() =>
  import('./properties/ScopePropertiesPanel').then((m) => ({ default: m.ScopePropertiesPanel })),
);
const LazySimulationPropertiesPanel = lazy(() =>
  import('./properties/SimulationPropertiesPanel').then((m) => ({ default: m.SimulationPropertiesPanel })),
);
const LazyCommandPalette = lazy(() =>
  import('./palette/CommandPalette').then((m) => ({ default: m.CommandPalette })),
);
const LazySimConfigModal = lazy(() =>
  import('./simulation/SimConfigModal').then((m) => ({ default: m.SimConfigModal })),
);
const LazySaveAsModal = lazy(() =>
  import('./modals/SaveAsModal').then((m) => ({ default: m.SaveAsModal })),
);
const LazySaveAsExampleModal = lazy(() =>
  import('./modals/SaveAsExampleModal').then((m) => ({ default: m.SaveAsExampleModal })),
);
const LazyCalculatorsModal = lazy(() =>
  import('./modals/CalculatorsModal').then((m) => ({ default: m.CalculatorsModal })),
);
const LazyReportModal = lazy(() =>
  import('./modals/ReportModal').then((m) => ({ default: m.ReportModal })),
);
const LazyMcpSetupModal = lazy(() =>
  import('./modals/McpSetupModal').then((m) => ({ default: m.McpSetupModal })),
);
const LazyReleaseNotesModal = lazy(() =>
  import('./modals/ReleaseNotesModal').then((m) => ({ default: m.ReleaseNotesModal })),
);
import {
  resolveActiveSimSettings,
  suggestAutoTimeStep,
  type FrequencyInspectableComponent,
} from './simulation/simSettings';
import { SCOPE_SETTING_KEYS, ScopeDisplayLayout } from './model/constants';
import {
  SCOPE_TAB_PREFIX,
  SCRIPT_TAB_PREFIX,
  OSCI_TAB_PREFIX,
  makeOsciTabId,
  parseOsciTabId,
  isOsciTab,
  scopeTabId,
  scriptTabId,
  tabTargetName,
  detectRename,
} from './model/workspaceTabs';

export function App() {
  const { state, dispatch, catalog, wsConnected, simState, isDirty, agentActivity, scriptCompileErrors, actions } = useEditor();

  // Synchronize browser and desktop window title with current circuit file
  useEffect(() => {
    const dirtyPrefix = isDirty ? '*' : '';
    const title = state.filename ? `${dirtyPrefix}${state.filename} - GeckoCIRCUITS` : 'GeckoCIRCUITS';
    document.title = title;
    void setWindowTitleNative(title);
  }, [state.filename, isDirty]);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const nativeLibInputRef = useRef<HTMLInputElement>(null);
  const pendingNativeLibCompRef = useRef<string | null>(null);
  const [commandPaletteOpen, setCommandPaletteOpen] = useState(false);
  const [engineVersion, setEngineVersion] = useState<string | null>(null);
  const [releaseNotesOpen, setReleaseNotesOpen] = useState(false);
  const [releaseNotesTab, setReleaseNotesTab] = useState<'whats-new' | 'updates'>('whats-new');
  const updater = useAutoUpdater({ currentVersion: engineVersion });

  // Open "What's New" once automatically after upgrading to a new version
  useEffect(() => {
    if (updater.whatsNewPending) {
      setReleaseNotesTab('whats-new');
      setReleaseNotesOpen(true);
    }
  }, [updater.whatsNewPending]);

  // Shipped version from the engine's health endpoint (synced to the release
  // tag at build time); null while loading or when unreachable, in which case
  // the header simply shows no version badge.
  useEffect(() => {
    let cancelled = false;
    void getEngineVersion().then((version) => {
      if (!cancelled && version) setEngineVersion(version);
    });
    return () => {
      cancelled = true;
    };
  }, []);
  const [examplesModalOpen, setExamplesModalOpen] = useState(false);
  const [saveAsExampleOpen, setSaveAsExampleOpen] = useState(false);
  const [activeExample, setActiveExample] = useState<{ id: string; name: string } | null>(null);
  const [shortcutsHelpOpen, setShortcutsHelpOpen] = useState(false);
  const [leftSidebarOpen, setLeftSidebarOpen] = useState(true);
  const [rightSidebarOpen, setRightSidebarOpen] = useState(true);
  const [activeTabId, setActiveTabId] = useState<string>('schematic');
  const [simConfigOpen, setSimConfigOpen] = useState(false);
  const [diagnosticsOpen, setDiagnosticsOpen] = useState(false);
  const [confirmState, setConfirmState] = useState<{
    message: string;
    title: string;
    resolve: (ok: boolean) => void;
  } | null>(null);
  const [focusPropNameSeq, setFocusPropNameSeq] = useState(0);
  const [renamingRegId, setRenamingRegId] = useState<string | null>(null);
  const [renamingRegDraft, setRenamingRegDraft] = useState('');
  const regRenameInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!renamingRegId) return;
    regRenameInputRef.current?.focus();
    regRenameInputRef.current?.select();
  }, [renamingRegId]);
  /** Right-click context menu state for workspace tabs. */
  const [tabContextMenu, setTabContextMenu] = useState<{
    x: number;
    y: number;
    tabKind: 'schematic' | 'graph-register' | 'scope' | 'script';
    tabId: string;
  } | null>(null);
  const tabContextMenuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!tabContextMenu) return;
    const onDown = (e: MouseEvent) => {
      if (tabContextMenuRef.current && !tabContextMenuRef.current.contains(e.target as Node)) {
        setTabContextMenu(null);
      }
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setTabContextMenu(null);
    };
    window.addEventListener('mousedown', onDown);
    window.addEventListener('keydown', onKey);
    return () => {
      window.removeEventListener('mousedown', onDown);
      window.removeEventListener('keydown', onKey);
    };
  }, [tabContextMenu]);
  const [focusTarget, setFocusTarget] = useState<SheetFocusTarget | null>(null);
  const [saveAsOpen, setSaveAsOpen] = useState(false);
  const [calculatorsOpen, setCalculatorsOpen] = useState(false);
  const [reportModalOpen, setReportModalOpen] = useState(false);
  const [mcpSetupOpen, setMcpSetupOpen] = useState(false);
  const [aiLocked, setAiLockedState] = useState(false);

  useEffect(() => {
    if (!state.circuitId) {
      setAiLockedState(false);
      return;
    }
    let cancelled = false;
    getAiLock(state.circuitId)
      .then((resp) => {
        if (!cancelled) setAiLockedState(Boolean(resp.locked));
      })
      .catch(() => {
        if (!cancelled) setAiLockedState(false);
      });
    return () => {
      cancelled = true;
    };
  }, [state.circuitId]);
  const [selectedScope, setSelectedScope] = useState<string>('all');
  const [splitView, setSplitView] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko-split-view') === 'true';
    } catch {
      return false;
    }
  });
  const scopePaneVisible =
    !activeTabId.startsWith(SCRIPT_TAB_PREFIX) &&
    (splitView || isOsciTab(activeTabId) || activeTabId === 'simulation');
  const [hasVisitedScope, setHasVisitedScope] = useState<boolean>(scopePaneVisible);
  if (scopePaneVisible && !hasVisitedScope) {
    setHasVisitedScope(true);
  }
  const [hasVisitedNonSchematic, setHasVisitedNonSchematic] = useState<boolean>(
    activeTabId !== 'schematic',
  );
  if (activeTabId !== 'schematic' && !hasVisitedNonSchematic) {
    setHasVisitedNonSchematic(true);
  }
  const [splitRatio, setSplitRatio] = useState<number>(() => {
    try {
      const raw = parseFloat(localStorage.getItem('gecko-split-ratio') || '0.55');
      return Number.isFinite(raw) ? Math.max(0.25, Math.min(0.8, raw)) : 0.55;
    } catch {
      return 0.55;
    }
  });
  const [isResizingSplit, setIsResizingSplit] = useState(false);
  const sheetViewportRef = useRef<HTMLElement>(null);
  const [hoveredHighlightComp, setHoveredHighlightComp] = useState<string | null>(null);
  const [hoveredHighlightNet, setHoveredHighlightNet] = useState<string | null>(null);
  const [showReadoutOverlay, setShowReadoutOverlay] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko-show-readouts') === 'true';
    } catch {
      return false;
    }
  });
  const [showEnergyView, setShowEnergyView] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko-show-energy') === 'true';
    } catch {
      return false;
    }
  });
  const [bypassedComponents, setBypassedComponents] = useState<
    Record<string, { mode: 'open' | 'short'; savedParams: Record<string, number | string> }>
  >({});
  const [liveTweakEnabled, setLiveTweakEnabled] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko-live-tweak') === 'true';
    } catch {
      return false;
    }
  });
  const liveTweakTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pendingParamPromisesRef = useRef<Promise<void>[]>([]);
  const pendingLiveRerunRef = useRef(false);

  const handleQuickRun = useCallback(() => {
    if (!state.circuitId) return;
    if (simState.status === 'RUNNING' || simState.status === 'PENDING') return;
    const { tEnd, dt, solver, recordStartTime, maxPoints, timeoutSeconds } =
      resolveActiveSimSettings(simState.defaults, simState.simSettings);
    actions.runSimulation({
      simulationTime: tEnd,
      timeStep: dt,
      solverType: solver,
      backend: 'headless',
      ...(recordStartTime !== undefined ? { recordStartTime } : {}),
      ...(maxPoints !== undefined ? { maxPoints } : {}),
      ...(timeoutSeconds !== undefined ? { timeoutSeconds } : {}),
    });
  }, [state.circuitId, simState.status, simState.defaults, simState.simSettings, actions]);

  const simStatusRef = useRef(simState.status);
  simStatusRef.current = simState.status;
  const handleQuickRunRef = useRef(handleQuickRun);
  handleQuickRunRef.current = handleQuickRun;

  useEffect(() => {
    if (!liveTweakEnabled || !state.circuitId) {
      if (liveTweakTimerRef.current) {
        clearTimeout(liveTweakTimerRef.current);
        liveTweakTimerRef.current = null;
      }
      pendingLiveRerunRef.current = false;
    }
  }, [liveTweakEnabled, state.circuitId]);

  useEffect(() => {
    if (
      pendingLiveRerunRef.current &&
      liveTweakEnabled &&
      state.circuitId &&
      simState.status !== 'RUNNING' &&
      simState.status !== 'PENDING'
    ) {
      pendingLiveRerunRef.current = false;
      handleQuickRunRef.current();
    }
  }, [simState.status, liveTweakEnabled, state.circuitId]);

  useEffect(() => {
    setBypassedComponents({});
  }, [state.circuitId]);

  const handleParameterChange = useCallback(
    (name: string, key: string, value: number | string | boolean) => {
      const p = Promise.resolve(actions.setParameter(name, key, value)).then(() => undefined);
      pendingParamPromisesRef.current.push(p);
      void p.finally(() => {
        pendingParamPromisesRef.current = pendingParamPromisesRef.current.filter((item) => item !== p);
      });
      if (!liveTweakEnabled || !state.circuitId) return;
      if (liveTweakTimerRef.current) clearTimeout(liveTweakTimerRef.current);
      liveTweakTimerRef.current = setTimeout(() => {
        liveTweakTimerRef.current = null;
        void Promise.allSettled([...pendingParamPromisesRef.current]).then(() => {
          if (simStatusRef.current === 'RUNNING' || simStatusRef.current === 'PENDING') {
            pendingLiveRerunRef.current = true;
          } else {
            handleQuickRunRef.current();
          }
        });
      }, 250);
    },
    [actions, liveTweakEnabled, state.circuitId],
  );

  const handleSetBypass = useCallback(
    (compName: string, mode: 'open' | 'short' | null) => {
      const comp = state.components.find((c) => c.name === compName);
      if (!comp || !supportsComponentBypass(comp)) return;
      const existing = bypassedComponents[compName];

      if (mode === null) {
        if (existing) {
          for (const [k, v] of Object.entries(existing.savedParams)) {
            handleParameterChange(compName, k, v);
          }
        }
        setBypassedComponents((prev) => {
          const next = { ...prev };
          delete next[compName];
          return next;
        });
        dispatch({ type: 'STATUS', status: `Restored ${compName} to circuit` });
        return;
      }

      const savedParams: Record<string, number | string> = existing
        ? { ...existing.savedParams }
        : {};
      const params = comp.parameters || {};
      const targetKeys: Array<{ key: string; defaultVal: number | string }> = [];

      if (params.R !== undefined) targetKeys.push({ key: 'R', defaultVal: 1 });
      else if (params.r !== undefined) targetKeys.push({ key: 'r', defaultVal: 1 });
      else if (params.rON !== undefined) targetKeys.push({ key: 'rON', defaultVal: 1e-2 });
      else if (comp.type === LkComponentType.RESISTOR) {
        targetKeys.push({ key: 'param0', defaultVal: 1000 });
      } else if (comp.type === LkComponentType.IDEAL_SWITCH) {
        targetKeys.push({ key: 'param1', defaultVal: 10e-3 });
        targetKeys.push({ key: 'param2', defaultVal: 1e7 });
      }

      const nextImpedance = mode === 'open' ? 1e12 : 1e-6;
      for (const { key, defaultVal } of targetKeys) {
        if (savedParams[key] === undefined) {
          savedParams[key] = (params[key] as number | string) ?? defaultVal;
        }
        handleParameterChange(compName, key, nextImpedance);
      }

      setBypassedComponents((prev) => ({
        ...prev,
        [compName]: { mode, savedParams },
      }));
      dispatch({ type: 'STATUS', status: `${compName} bypassed (${mode.toUpperCase()})` });
    },
    [state.components, bypassedComponents, handleParameterChange, dispatch],
  );

  useEffect(() => {
    try {
      localStorage.setItem('gecko-show-readouts', String(showReadoutOverlay));
    } catch {
      /* storage unavailable */
    }
  }, [showReadoutOverlay]);

  useEffect(() => {
    try {
      localStorage.setItem('gecko-show-energy', String(showEnergyView));
    } catch {
      /* storage unavailable */
    }
  }, [showEnergyView]);
  const [displayLayout, setDisplayLayout] = useState<ScopeDisplayLayout>(() => {
    return (localStorage.getItem('gecko-display-layout') as ScopeDisplayLayout) || 'stacked';
  });
  const [theme, setTheme] = useState<ThemeId>(() => {
    try {
      return normalizeTheme(localStorage.getItem('gecko-theme'));
    } catch {
      return 'dark';
    }
  });
  const [uiZoom, setUiZoom] = useState<UiZoomLevel>(() => {
    try {
      const raw = Number(localStorage.getItem('gecko-ui-zoom') || '100');
      return Number.isFinite(raw) ? clampUiZoom(raw) : 100;
    } catch {
      return 100;
    }
  });
  const [showMinimap, setShowMinimap] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko-show-minimap') !== 'false';
    } catch {
      return true;
    }
  });
  const chartTheme: 'dark' | 'light' = isLightTheme(theme) ? 'light' : 'dark';

  // Desktop shell: circuits opened via double-click / "Open with" / second launch
  // Also probe loopback local-fs bridge once for run-gecko.bat (--app mode)
  useEffect(() => {
    void probeLocalFsBridge();
    registerOpenFileHandler((payload) => {
      setActiveTabId('schematic');
      setActiveExample(null);
      void actions.openBase64(payload.base64, payload.name, payload.path);
    });
  }, [actions.openBase64]);

  // Dynamic scope and script blocks discovered from schematic components
  const scopeBlocks = useMemo(() => findScopeBlocks(state.components), [state.components]);
  const scriptBlocks = useMemo(() => findScriptBlocks(state.components), [state.components]);

  const activeScriptComponent = useMemo(() => {
    const targetName = tabTargetName(activeTabId, SCRIPT_TAB_PREFIX);
    if (!targetName) return null;
    return state.components.find((c) => c.name === targetName) || null;
  }, [activeTabId, state.components]);

  const activeScopeComponent = useMemo(() => {
    const targetName = tabTargetName(activeTabId, SCOPE_TAB_PREFIX);
    if (!targetName) return null;
    return state.components.find((c) => c.name === targetName) || null;
  }, [activeTabId, state.components]);

  const activeRegId = parseOsciTabId(activeTabId);
  const activeGraphRegister = useMemo(() => {
    if (!state.graphRegisters || state.graphRegisters.length === 0) return null;
    if (activeRegId) {
      const match = state.graphRegisters.find(
        (r) => r.id === activeRegId || r.name === activeRegId,
      );
      if (match) return match;
    }
    if (isOsciTab(activeTabId) || activeTabId === 'simulation') {
      return state.graphRegisters[0];
    }
    return null;
  }, [activeRegId, activeTabId, state.graphRegisters]);

  const splitScopeGraphRegister =
    activeGraphRegister ?? (splitView ? state.graphRegisters?.[0] ?? null : null);

  // Derived value for "which scope is inspected": active register name, or legacy scope
  const activeSelectedScope =
    activeGraphRegister?.name ??
    tabTargetName(activeTabId, SCOPE_TAB_PREFIX) ??
    (splitView ? state.graphRegisters?.[0]?.name : undefined) ??
    selectedScope;

  const effectiveScopeRegister = splitScopeGraphRegister;

  const currentDisplayLayout: ScopeDisplayLayout =
    effectiveScopeRegister
      ? effectiveScopeRegister.numGraphs === 1
        ? 'overlay'
        : effectiveScopeRegister.numGraphs === 2
          ? '2-graphs'
          : '3-graphs'
      : (activeScopeComponent?.parameters?.[SCOPE_SETTING_KEYS.scopeLayout] as ScopeDisplayLayout) ||
        displayLayout;

  const handleDisplayLayoutChange = useCallback(
    (layout: ScopeDisplayLayout) => {
      setDisplayLayout(layout);
      localStorage.setItem('gecko-display-layout', layout);
      if (effectiveScopeRegister) {
        const numGraphs = layout === 'overlay' ? 1 : layout === '2-graphs' ? 2 : 3;
        actions.updateGraphRegister(effectiveScopeRegister.id, { numGraphs });
      }
      if (activeScopeComponent) {
        actions.setParameter(activeScopeComponent.name, SCOPE_SETTING_KEYS.scopeLayout, layout);
      }
    },
    [effectiveScopeRegister, activeScopeComponent, actions],
  );

  const activeInspectorComponent = useMemo(
    () =>
      state.components.find(
        (c) =>
          c.name === state.panelFor ||
          (state.selection.length === 1 && c.name === state.selection[0]),
      ) ?? null,
    [state.components, state.panelFor, state.selection],
  );

  useEffect(() => {
    const saved = activeScopeComponent?.parameters?.[SCOPE_SETTING_KEYS.scopeLayout];
    if (saved) {
      setDisplayLayout(saved as ScopeDisplayLayout);
    }
  }, [activeScopeComponent?.name, activeScopeComponent?.parameters?.[SCOPE_SETTING_KEYS.scopeLayout]]);

  // Follow component renames (keep the active tab on the renamed block) and
  // fall back to the schematic when the active tab's component was deleted.
  const prevComponentsRef = useRef<EditorComponent[]>(state.components);
  useEffect(() => {
    const rename = detectRename(
      prevComponentsRef.current.map((c) => c.name),
      state.components.map((c) => c.name),
    );
    if (rename) {
      const before = prevComponentsRef.current.find((c) => c.name === rename.from);
      const after = state.components.find((c) => c.name === rename.to);
      const sameKind =
        !!before &&
        !!after &&
        isScopeComponent(before) === isScopeComponent(after) &&
        isScriptComponent(before) === isScriptComponent(after);
      if (sameKind) {
        setActiveTabId((tab) =>
          tab === scopeTabId(rename.from)
            ? scopeTabId(rename.to)
            : tab === scriptTabId(rename.from)
              ? scriptTabId(rename.to)
              : tab,
        );
        setSelectedScope((s) => (s === rename.from ? rename.to : s));
        prevComponentsRef.current = state.components;
        return;
      }
    }
    prevComponentsRef.current = state.components;
    if (activeTabId.startsWith(SCRIPT_TAB_PREFIX) && !activeScriptComponent) {
      setActiveTabId('schematic');
    } else if (
      activeTabId.startsWith(SCOPE_TAB_PREFIX) &&
      !activeScopeComponent &&
      !state.graphRegisters?.some((r) => r.name === parseOsciTabId(activeTabId))
    ) {
      setActiveTabId('schematic');
    } else if (activeTabId.startsWith(OSCI_TAB_PREFIX)) {
      const regId = parseOsciTabId(activeTabId);
      if (!state.graphRegisters?.some((r) => r.id === regId || r.name === regId)) {
        setActiveTabId(
          state.graphRegisters && state.graphRegisters.length > 0
            ? makeOsciTabId(state.graphRegisters[0].id)
            : 'schematic',
        );
      }
    }
  }, [state.components, state.graphRegisters, activeTabId, activeScriptComponent, activeScopeComponent]);

  const handleUpdateActiveGraphRegister = useCallback(
    (patch: Partial<typeof activeGraphRegister extends infer T ? NonNullable<T> : never>) => {
      const target = activeGraphRegister ?? (splitView ? state.graphRegisters?.[0] ?? null : null);
      if (target) {
        void actions.updateGraphRegister(target.id, patch);
      }
    },
    [activeGraphRegister, splitView, state.graphRegisters, actions],
  );

  const scope = useScopeController({
    results: simState.results,
    components: state.components,
    selectedScope: activeSelectedScope,
    graphRegister: splitScopeGraphRegister,
    theme: chartTheme,
    circuitId: state.circuitId,
    onSetParameter: actions.setParameter,
    onUpdateGraphRegister: handleUpdateActiveGraphRegister,
  });

  useEffect(() => {
    try {
      localStorage.setItem('gecko-split-view', String(splitView));
    } catch {
      /* storage unavailable */
    }
  }, [splitView]);

  const splitRatioRef = useRef(splitRatio);
  splitRatioRef.current = splitRatio;

  const handleStartSplitResize = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    setIsResizingSplit(true);
  }, []);

  useEffect(() => {
    if (!isResizingSplit) return;
    const onMove = (e: MouseEvent) => {
      const el = sheetViewportRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      if (rect.height <= 120) return;
      const raw = (e.clientY - rect.top) / rect.height;
      const next = Math.max(0.25, Math.min(0.8, raw));
      splitRatioRef.current = next;
      setSplitRatio(next);
    };
    const onUp = () => {
      setIsResizingSplit(false);
      try {
        localStorage.setItem('gecko-split-ratio', String(splitRatioRef.current));
      } catch {
        /* storage unavailable */
      }
    };
    window.addEventListener('mousemove', onMove);
    window.addEventListener('mouseup', onUp);
    return () => {
      window.removeEventListener('mousemove', onMove);
      window.removeEventListener('mouseup', onUp);
    };
  }, [isResizingSplit]);
  const [rightSidebarWidth, setRightSidebarWidth] = useState<number>(() => {
    const saved = localStorage.getItem('gecko-right-sidebar-width');
    return saved ? Math.max(260, Math.min(800, Number(saved))) : 320;
  });
  const [isResizingRight, setIsResizingRight] = useState(false);

  // Resize handler for right properties sidebar
  const handleStartResizeRight = (e: React.MouseEvent) => {
    e.preventDefault();
    setIsResizingRight(true);
  };

  useEffect(() => {
    if (!isResizingRight) return;

    const handleMouseMove = (e: MouseEvent) => {
      const newWidth = window.innerWidth - e.clientX;
      const minW = 260;
      const maxW = Math.min(800, Math.max(300, window.innerWidth - 300));
      const clamped = Math.max(minW, Math.min(maxW, newWidth));
      setRightSidebarWidth(clamped);
    };

    const handleMouseUp = () => {
      setIsResizingRight(false);
      localStorage.setItem('gecko-right-sidebar-width', String(rightSidebarWidth));
    };

    window.addEventListener('mousemove', handleMouseMove);
    window.addEventListener('mouseup', handleMouseUp);
    return () => {
      window.removeEventListener('mousemove', handleMouseMove);
      window.removeEventListener('mouseup', handleMouseUp);
    };
  }, [isResizingRight, rightSidebarWidth]);

  const openScopeTab = (scopeName: string) => {
    const normalizedId = scopeName.toLowerCase().replace(/[^a-z0-9]+/g, '_');
    const matchingReg =
      state.graphRegisters?.find(
        (r) => r.name === scopeName || r.id === scopeName || r.id === normalizedId,
      ) ?? state.graphRegisters?.[0];
    if (matchingReg) {
      setSelectedScope(matchingReg.name);
      setActiveTabId(makeOsciTabId(matchingReg.id));
      return;
    }
    setSelectedScope(scopeName);
    setActiveTabId(scopeTabId(scopeName));
  };

  const openScriptTab = (scriptName: string) => {
    setActiveTabId(scriptTabId(scriptName));
  };

  const isSimRunning = simState.status === 'RUNNING' || simState.status === 'PENDING';

  const effectiveSim = useMemo(
    () => resolveActiveSimSettings(simState.defaults, simState.simSettings),
    [simState.defaults, simState.simSettings],
  );

  const diagnostics = useMemo(
    () =>
      buildCircuitDiagnostics(state.components, state.wires, {
        dt: effectiveSim.dtStr,
        tEnd: effectiveSim.tEndStr,
        simStatus: simState.status ?? undefined,
        simErrorMessage: simState.errorMessage,
        simWarnings: simState.warnings,
      }),
    [
      state.components,
      state.wires,
      effectiveSim.dtStr,
      effectiveSim.tEndStr,
      simState.status,
      simState.errorMessage,
      simState.warnings,
    ],
  );

  // Surface new simulation failures and engine warnings automatically regardless of active tab
  const lastSurfacedFailureRef = useRef<string>('');
  useEffect(() => {
    const err = simState.errorMessage || '';
    const warnsKey = (simState.warnings ?? []).join('|');
    const signature =
      simState.status === 'FAILED' || err || warnsKey
        ? `${simState.status}:${err}:${warnsKey}`
        : '';
    if (signature && signature !== lastSurfacedFailureRef.current) {
      lastSurfacedFailureRef.current = signature;
      setDiagnosticsOpen(true);
    } else if (!signature) {
      lastSurfacedFailureRef.current = '';
    }
  }, [simState.status, simState.errorMessage, simState.warnings]);

  const focusCanvasAt = useCallback((x: number, y: number) => {
    setFocusTarget((prev) => ({ x, y, seq: (prev?.seq ?? 0) + 1 }));
  }, []);

  const handleLocateDiagnostic = useCallback(
    (item: DiagnosticItem) => {
      setActiveTabId('schematic');
      if (item.componentName) {
        dispatch({ type: 'SELECT', name: item.componentName, additive: false });
        actions.openProperties(item.componentName);
        setRightSidebarOpen(true);
        const comp = state.components.find((c) => c.name === item.componentName);
        if (comp) {
          focusCanvasAt(comp.position[0], comp.position[1]);
        } else if (item.coord) {
          focusCanvasAt(item.coord.x, item.coord.y);
        }
        return;
      }
      if (item.wireIndex !== undefined) {
        dispatch({ type: 'SELECT_WIRE', index: item.wireIndex });
        const wire = state.wires.find((w) => w.index === item.wireIndex);
        const pt = wire?.points?.[0];
        if (pt) {
          focusCanvasAt(pt[0], pt[1]);
        } else if (item.coord) {
          focusCanvasAt(item.coord.x, item.coord.y);
        }
        return;
      }
      if (item.coord) {
        focusCanvasAt(item.coord.x, item.coord.y);
      }
    },
    [dispatch, actions, state.components, state.wires, focusCanvasAt],
  );

  const handleQuickFixDiagnostic = useCallback(
    (item: DiagnosticItem, fix: DiagnosticQuickFix) => {
      switch (fix.action) {
        case 'auto-dt': {
          const nextDt =
            fix.suggestedDt ||
            suggestAutoTimeStep(
              state.components as FrequencyInspectableComponent[],
              effectiveSim.tEnd,
            ).dtStr;
          actions.updateSimSettings({
            ...simState.simSettings,
            dt: nextDt,
            tEnd: effectiveSim.tEndStr,
            solver: effectiveSim.solver,
          });
          break;
        }
        case 'open-sim-config':
          setSimConfigOpen(true);
          break;
        case 'select-component':
        case 'focus-wire':
          handleLocateDiagnostic(item);
          break;
        case 'delete-wire':
          if (fix.wireIndex !== undefined) {
            actions.deleteWire(fix.wireIndex);
          }
          break;
        case 'attach-native-library':
          if (fix.componentName) {
            const targetComp = fix.componentName;
            handleLocateDiagnostic(item);
            if (!canUseNativeLibraryDialog()) {
              pendingNativeLibCompRef.current = targetComp;
              nativeLibInputRef.current?.click();
              return;
            }
            void (async () => {
              const picked = await openNativeLibraryNative(state.filePath);
              if (picked.status === 'cancelled') return;
              if (picked.status === 'error') {
                dispatch({ type: 'STATUS', status: `Error: ${picked.message}` });
                return;
              }
              if (picked.status === 'picked') {
                await actions.attachNativeLibrary(targetComp, picked.payload);
                return;
              }
              pendingNativeLibCompRef.current = targetComp;
              nativeLibInputRef.current?.click();
            })();
          }
          break;
      }
    },
    [
      state.components,
      state.filePath,
      dispatch,
      effectiveSim.tEnd,
      actions,
      simState.simSettings,
      handleLocateDiagnostic,
    ],
  );

  const armQuickComponent = useCallback(
    (type: number, family: string) => {
      const entry = catalog.find((c) => c.type === type && c.family === family);
      if (entry) {
        actions.arm(entry);
      } else {
        actions.arm({
          type,
          family,
          displayName: String(type),
          description: '',
          category: family,
        } as unknown as Parameters<typeof actions.arm>[0]);
      }
    },
    [catalog, actions],
  );

  const handleRenameComponent = useCallback(
    (name: string) => {
      actions.openProperties(name);
      setRightSidebarOpen(true);
      dispatch({ type: 'SELECT', name, additive: false });
      setFocusPropNameSeq((s) => s + 1);
    },
    [actions, dispatch],
  );

  useEffect(() => {
    try {
      localStorage.setItem('gecko-live-tweak', String(liveTweakEnabled));
    } catch {
      /* storage unavailable */
    }
  }, [liveTweakEnabled]);

  useEffect(() => {
    return () => {
      if (liveTweakTimerRef.current) clearTimeout(liveTweakTimerRef.current);
    };
  }, []);

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    document.documentElement.setAttribute('data-ground', isLightTheme(theme) ? 'light' : 'dark');
    try {
      localStorage.setItem('gecko-theme', theme);
    } catch {
      /* storage unavailable */
    }
  }, [theme]);

  useEffect(() => {
    document.documentElement.style.fontSize = `${(13 * uiZoom) / 100}px`;
    document.documentElement.style.setProperty('--ui-scale', String(uiZoom / 100));
    try {
      localStorage.setItem('gecko-ui-zoom', String(uiZoom));
    } catch {
      /* storage unavailable */
    }
  }, [uiZoom]);

  useEffect(() => {
    try {
      localStorage.setItem('gecko-show-minimap', String(showMinimap));
    } catch {
      /* storage unavailable */
    }
  }, [showMinimap]);

  // New / Open / Examples replace whatever is in the editor.
  const confirmDiscardCircuit = useCallback(async (): Promise<boolean> => {
    if (!isDirty) return true;
    if (state.components.length === 0 && state.wires.length === 0) return true;
    const message =
      'Replace the current circuit? Changes not saved as a .ipes file will be lost.';
    if (isDesktop()) {
      return await confirmDialogNative(message, 'GeckoCIRCUITS');
    }
    return await new Promise<boolean>((resolve) => {
      setConfirmState({ message, title: 'Replace Circuit', resolve });
    });
  }, [isDirty, state.components.length, state.wires.length]);

  const handleOpenCircuit = useCallback(async () => {
    if (hasNativeFileSystemAccess()) {
      try {
        const payload = await openFileNative(state.filePath);
        if (!payload) return;
        if (!(await confirmDiscardCircuit())) return;
        setActiveTabId('schematic');
        setActiveExample(null);
        void actions.openBase64(payload.base64, payload.name, payload.path);
      } catch (err) {
        dispatch({
          type: 'STATUS',
          status: `Error: ${(err as Error).message || 'Failed to open circuit'}`,
        });
      }
    } else {
      setActiveExample(null);
      fileInputRef.current?.click();
    }
  }, [confirmDiscardCircuit, state.filePath, actions, dispatch]);

  const handleSaveAs = useCallback(() => {
    if (hasNativeFileSystemAccess()) {
      void actions.saveAs();
    } else {
      setSaveAsOpen(true);
    }
  }, [actions]);

  const handleNewCircuit = useCallback(async () => {
    if (await confirmDiscardCircuit()) {
      setActiveTabId('schematic');
      setActiveExample(null);
      actions.newCircuit();
    }
  }, [confirmDiscardCircuit, actions]);

  // Global Keyboard Shortcuts (Central Dispatcher)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      // Modals manage their own keybindings; suspend global schematic shortcuts
      if (simConfigOpen || saveAsOpen || examplesModalOpen || saveAsExampleOpen || calculatorsOpen || reportModalOpen || mcpSetupOpen) {
        return;
      }
      if (shortcutsHelpOpen) {
        if (e.key === 'Escape') {
          e.preventDefault();
          setShortcutsHelpOpen(false);
        }
        return;
      }
      if (commandPaletteOpen) {
        return;
      }

      if (
        e.target instanceof HTMLInputElement ||
        e.target instanceof HTMLTextAreaElement ||
        e.target instanceof HTMLSelectElement
      ) {
        return;
      }

      if (
        e.key === 'Escape' &&
        agentActivity.isActive &&
        state.circuitId &&
        !aiLocked &&
        state.mode === 'idle' &&
        !state.wireDraft
      ) {
        setAiLockedState(true);
        void setAiLock(state.circuitId, true).catch(() => { /* ALLOWED: optimistic AI-lock UI toggle */ });
        dispatch({ type: 'STATUS', status: 'AI edits paused (Esc). Click Resume AI to allow MCP edits.' });
        return;
      }

      if (e.key === 'F5' || ((e.ctrlKey || e.metaKey) && e.key === 'Enter')) {
        e.preventDefault();
        handleQuickRun();
        return;
      }

      const hasSelection = state.selection.length > 0;
      const action = resolveShortcut(e, state.mode, hasSelection);
      if (!action) return;

      const step = e.shiftKey ? 5 : 1;

      switch (action) {
        case 'command-palette':
          e.preventDefault();
          setCommandPaletteOpen((prev) => !prev);
          break;
        case 'toggle-inspector':
          e.preventDefault();
          setRightSidebarOpen((prev) => !prev);
          break;
        case 'toggle-palette':
          e.preventDefault();
          setLeftSidebarOpen((prev) => !prev);
          break;
        case 'toggle-split-view':
          e.preventDefault();
          setSplitView((prev) => !prev);
          break;
        case 'toggle-energy-view':
          e.preventDefault();
          setShowEnergyView((prev) => !prev);
          break;
        case 'toggle-readout-overlay':
          e.preventDefault();
          setShowReadoutOverlay((prev) => !prev);
          break;
        case 'cycle-theme':
          e.preventDefault();
          setTheme((prev) => nextTheme(prev));
          break;
        case 'open-calculators':
          e.preventDefault();
          setCalculatorsOpen((prev) => !prev);
          break;
        case 'save':
          e.preventDefault();
          void actions.save();
          break;
        case 'save-as':
          e.preventDefault();
          handleSaveAs();
          break;
        case 'open':
          e.preventDefault();
          void handleOpenCircuit();
          break;
        case 'new-circuit':
          e.preventDefault();
          void handleNewCircuit();
          break;
        case 'show-shortcuts-help':
          e.preventDefault();
          setShortcutsHelpOpen((prev) => !prev);
          break;
        case 'undo':
          e.preventDefault();
          actions.undo();
          break;
        case 'redo':
          e.preventDefault();
          actions.redo();
          break;
        case 'delete':
          if (state.selection.length || state.selectedWire !== null || (state.selectedWires && state.selectedWires.length > 0)) {
            e.preventDefault();
            actions.deleteSelection();
          }
          break;
        case 'duplicate':
          e.preventDefault();
          actions.duplicateSelection();
          break;
        case 'bypass-selection':
          if (state.selection.length === 1) {
            const compName = state.selection[0];
            const comp = state.components.find((c) => c.name === compName);
            if (comp && supportsComponentBypass(comp)) {
              e.preventDefault();
              const isAlready = Boolean(bypassedComponents[compName]);
              handleSetBypass(compName, isAlready ? null : 'open');
            }
          }
          break;
        case 'rotate-selection':
          if (state.selection.length === 1) {
            actions.rotateComponent(state.selection[0]);
          } else if (state.selectedWire !== null) {
            actions.flipWire(state.selectedWire);
          }
          break;
        case 'rotate-selection-ccw':
          if (state.selection.length === 1) {
            actions.rotateComponent(state.selection[0], true);
          }
          break;
        case 'toggle-wire-mode':
          actions.toggleWireMode();
          break;
        case 'toggle-probe-mode':
          actions.toggleProbeMode();
          break;
        case 'ghost-move-up':
          e.preventDefault();
          dispatch({ type: 'GHOST_NUDGE', dx: 0, dy: -step });
          break;
        case 'ghost-move-down':
          e.preventDefault();
          dispatch({ type: 'GHOST_NUDGE', dx: 0, dy: step });
          break;
        case 'ghost-move-left':
          e.preventDefault();
          dispatch({ type: 'GHOST_NUDGE', dx: -step, dy: 0 });
          break;
        case 'ghost-move-right':
          e.preventDefault();
          dispatch({ type: 'GHOST_NUDGE', dx: step, dy: 0 });
          break;
        case 'ghost-rotate-cw':
          dispatch({ type: 'GHOST_ROTATE' });
          break;
        case 'ghost-rotate-ccw':
          dispatch({ type: 'GHOST_ROTATE', ccw: true });
          break;
        case 'ghost-place':
          if (state.ghost) {
            e.preventDefault();
            actions.placeGhost(state.ghost.x, state.ghost.y, state.ghost.orientation);
          }
          break;
        case 'ghost-cancel':
          actions.cancel();
          setExamplesModalOpen(false);
          setCommandPaletteOpen(false);
          setShortcutsHelpOpen(false);
          break;
        case 'terminal-cycle-next':
          e.preventDefault();
          dispatch({ type: 'TERMINAL_FOCUS_CYCLE', reverse: false });
          break;
        case 'terminal-cycle-prev':
          e.preventDefault();
          dispatch({ type: 'TERMINAL_FOCUS_CYCLE', reverse: true });
          break;
        case 'wire-start-or-commit':
          e.preventDefault();
          if (state.mode === 'wiring') {
            if (!state.wireDraft && state.focusedTerminal) {
              dispatch({ type: 'WIRE_START', x: state.focusedTerminal.x, y: state.focusedTerminal.y });
            } else if (state.wireDraft) {
              const route = routeAvoidingObstacles(
                state.wireDraft.start, state.wireDraft.cursor,
                routingBlockedCells(state.components),
                state.wireDraft.preferHorizontal);
              const dense = densePoints(route).map((pt) => [pt.x, pt.y] as [number, number]);
              dispatch({ type: 'WIRE_DRAFT_END' });
              actions.finishWire(dense);
              const endPoint = { x: dense[dense.length - 1][0], y: dense[dense.length - 1][1] };
              if (!isWireEndPointConnected(endPoint, state.components, state.wires)) {
                dispatch({
                  type: 'STATUS',
                  status: `⚠️ Wire end (${endPoint.x}, ${endPoint.y}) is not connected to a terminal or wire — it will not conduct`,
                });
              }
            }
          }
          break;
        case 'wire-step-up':
          e.preventDefault();
          dispatch({ type: 'WIRE_CURSOR_NUDGE', dx: 0, dy: -step });
          break;
        case 'wire-step-down':
          e.preventDefault();
          dispatch({ type: 'WIRE_CURSOR_NUDGE', dx: 0, dy: step });
          break;
        case 'wire-step-left':
          e.preventDefault();
          dispatch({ type: 'WIRE_CURSOR_NUDGE', dx: -step, dy: 0 });
          break;
        case 'wire-step-right':
          e.preventDefault();
          dispatch({ type: 'WIRE_CURSOR_NUDGE', dx: step, dy: 0 });
          break;
        case 'wire-abort':
          if (state.wireDraft) {
            dispatch({ type: 'WIRE_DRAFT_ABORT' });
          } else {
            actions.cancel();
          }
          break;
        case 'selection-nudge-up':
          e.preventDefault();
          actions.nudgeSelection(0, -step);
          break;
        case 'selection-nudge-down':
          e.preventDefault();
          actions.nudgeSelection(0, step);
          break;
        case 'selection-nudge-left':
          e.preventDefault();
          actions.nudgeSelection(-step, 0);
          break;
        case 'selection-nudge-right':
          e.preventDefault();
          actions.nudgeSelection(step, 0);
          break;
      }
    };

    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [actions, agentActivity.isActive, aiLocked, bypassedComponents, calculatorsOpen, commandPaletteOpen, dispatch, handleNewCircuit, handleOpenCircuit, handleQuickRun, handleSaveAs, handleSetBypass, mcpSetupOpen, reportModalOpen, shortcutsHelpOpen, simConfigOpen, saveAsOpen, examplesModalOpen, saveAsExampleOpen, state.circuitId, state.components, state.focusedTerminal, state.ghost, state.mode, state.selection, state.selectedWire, state.wireDraft]);

  const handleSelectExample = async (exampleId: string, customContent?: string, customName?: string) => {
    let content = customContent;
    let name = customName;
    if (!content) {
      const { EXAMPLES } = await import('./model/examples');
      const ex = EXAMPLES.find((e) => e.id === exampleId);
      if (ex) {
        content = ex.content;
        name = ex.name;
      }
    }
    if (content && (await confirmDiscardCircuit())) {
      setActiveTabId('schematic');
      actions.openContent(content, `${name || exampleId}.ipes`);
      setActiveExample({ id: exampleId, name: name || exampleId });
    }
    setExamplesModalOpen(false);
  };

  const handleSaveAsExample = useCallback(
    async (meta: {
      id?: string;
      name: string;
      category: string;
      description: string;
      overwrite?: boolean;
    }) => {
      if (!state.circuitId) return;
      let content = '';
      try {
        content = await getRawCircuit(state.circuitId);
      } catch (err) {
        console.warn('Failed to fetch raw circuit for example save:', err);
      }
      if (!content) {
        throw new Error('Unable to retrieve circuit schematic content');
      }
      const targetId = meta.id || (meta.overwrite && activeExample ? activeExample.id : undefined);
      const saved = await addExample({
        id: targetId,
        name: meta.name,
        category: meta.category,
        description: meta.description,
        content,
        overwrite: meta.overwrite,
      });
      setActiveExample({ id: saved.id, name: saved.name });
      dispatch({
        type: 'STATUS',
        status: meta.overwrite
          ? `Overwrote example "${saved.name}" in Examples library`
          : `Saved "${saved.name}" to Examples library`,
      });
    },
    [state.circuitId, activeExample, dispatch],
  );

  const handleGetActiveContent = useCallback(async (): Promise<string | undefined> => {
    if (!state.circuitId) return undefined;
    try {
      return await getRawCircuit(state.circuitId);
    } catch (err) {
      console.warn('Failed to fetch raw circuit content:', err);
      return undefined;
    }
  }, [state.circuitId]);

  return (
    <div className="app">
      {/* Top Main Navigation Bar */}
      <header className="navbar">
        <div className="nav-brand">
          <div className="nav-logo">
            <span className="logo-symbol">GeckoCIRCUITS</span>
          </div>
          {engineVersion && (
            <button
              type="button"
              className="nav-version-badge"
              data-testid="navbar-version-badge"
              title="View release notes & check for updates"
              onClick={() => {
                setReleaseNotesTab('whats-new');
                setReleaseNotesOpen(true);
              }}
            >
              v{engineVersion}
            </button>
          )}
          {updater.availableUpdate && (
            <button
              type="button"
              className="nav-update-pill"
              data-testid="navbar-update-pill"
              title="An update is available — click to view release notes and install"
              onClick={() => {
                setReleaseNotesTab('updates');
                setReleaseNotesOpen(true);
              }}
            >
              Update {formatVersionBadge(updater.availableUpdate.version)}
            </button>
          )}
        </div>

        {/* File & Edit Actions */}
        <div className="nav-actions">
          <FileMenu
            onNew={handleNewCircuit}
            onOpen={handleOpenCircuit}
            onOpenExamples={() => setExamplesModalOpen(true)}
            onSave={actions.save}
            onSaveAs={handleSaveAs}
            onSaveAsExample={() => setSaveAsExampleOpen(true)}
            onExportReport={() => setReportModalOpen(true)}
            activeExampleName={activeExample?.name}
            onOpenRecent={async (entry) => {
              if (await confirmDiscardCircuit()) {
                setActiveTabId('schematic');
                setActiveExample(null);
                actions.openRecent(entry);
              }
            }}
            canSave={!!state.circuitId}
            busy={state.busy}
          />
          <ViewMenu
            theme={theme}
            onSelectTheme={setTheme}
            uiZoom={uiZoom}
            onChangeUiZoom={setUiZoom}
            splitView={splitView}
            onToggleSplitView={() => setSplitView((p) => !p)}
            showMinimap={showMinimap}
            onToggleMinimap={() => setShowMinimap((p) => !p)}
            showReadoutOverlay={showReadoutOverlay}
            onToggleReadoutOverlay={() => setShowReadoutOverlay((p) => !p)}
            showEnergyView={showEnergyView}
            onToggleEnergyView={() => setShowEnergyView((p) => !p)}
            onOpenCalculators={() => setCalculatorsOpen(true)}
            onOpenMcpSetup={() => setMcpSetupOpen(true)}
          />
          <input
            ref={fileInputRef}
            type="file"
            accept=".ipes,.txt"
            hidden
            onChange={async (e) => {
              const file = e.target.files?.[0];
              if (file && (await confirmDiscardCircuit())) {
                setActiveTabId('schematic');
                setActiveExample(null);
                actions.open(file);
              }
              e.target.value = '';
            }}
          />
          <input
            ref={nativeLibInputRef}
            type="file"
            accept=".dll,.so,.dylib"
            hidden
            onChange={async (e) => {
              const file = e.target.files?.[0];
              const compName = pendingNativeLibCompRef.current;
              e.target.value = '';
              pendingNativeLibCompRef.current = null;
              if (file && compName) {
                await actions.attachNativeLibrary(compName, file);
              }
            }}
          />

          <span className="nav-separator" />

          <button
            type="button"
            className="nav-btn icon-only"
            onClick={actions.undo}
            disabled={!state.circuitId}
            title="Undo (Ctrl+Z)"
          >
            <IconUndo />
          </button>
          <button
            type="button"
            className="nav-btn icon-only"
            onClick={actions.redo}
            disabled={!state.circuitId}
            title="Redo (Ctrl+Y)"
          >
            <IconRedo />
          </button>

          <span className="nav-separator" />

          {/* Transform & Edit Buttons */}
          <button
            type="button"
            className="nav-btn icon-only"
            data-testid="nav-rotate-cw-btn"
            disabled={!state.circuitId || (state.selection.length !== 1 && state.selectedWire === null)}
            onClick={() => {
              if (state.selection.length === 1) {
                actions.rotateComponent(state.selection[0]);
              } else if (state.selectedWire !== null) {
                actions.flipWire(state.selectedWire);
              }
            }}
            title="Rotate 90° CW / Flip Wire (R)"
          >
            <IconRotateCw />
          </button>
          <button
            type="button"
            className="nav-btn icon-only"
            data-testid="nav-rotate-ccw-btn"
            disabled={!state.circuitId || state.selection.length !== 1}
            onClick={() => {
              if (state.selection.length === 1) {
                actions.rotateComponent(state.selection[0], true);
              }
            }}
            title="Rotate 90° CCW (Shift+R)"
          >
            <IconRotateCcw />
          </button>
          <button
            type="button"
            className="nav-btn icon-only"
            data-testid="nav-duplicate-btn"
            disabled={!state.circuitId || state.selection.length === 0}
            onClick={actions.duplicateSelection}
            title="Duplicate Selection (Ctrl+D)"
          >
            <IconCopy />
          </button>
          <button
            type="button"
            className="nav-btn icon-only"
            data-testid="nav-delete-btn"
            disabled={
              !state.circuitId ||
              (state.selection.length === 0 &&
                state.selectedWire === null &&
                !(state.selectedWires && state.selectedWires.length > 0))
            }
            onClick={actions.deleteSelection}
            title="Delete Selection (Del)"
          >
            <IconTrash />
          </button>

          <span className="nav-separator" />

          <SimToolbarStrip
            circuitId={state.circuitId}
            isRunning={isSimRunning}
            status={simState.status}
            progress={simState.progress}
            defaults={simState.defaults}
            settings={simState.simSettings}
            components={state.components}
            onSettingsChange={actions.updateSimSettings}
            onQuickRun={handleQuickRun}
            onPause={actions.pauseSimulation}
            onResume={actions.resumeSimulation}
            onContinue={actions.continueSimulation}
            canContinue={simState.canContinue}
            simulatedTime={simState.simulatedTime}
            targetTime={simState.targetTime}
            onCancel={actions.cancelSimulation}
            onOpenConfigModal={() => setSimConfigOpen(true)}
            onStatusMessage={(status) => dispatch({ type: 'STATUS', status })}
            liveTweakEnabled={liveTweakEnabled}
            onToggleLiveTweak={() => setLiveTweakEnabled((p) => !p)}
          />

          <span className="nav-separator" />

          {/* Panel Toggle Shortcuts */}
          <button
            type="button"
            className={`nav-btn ${leftSidebarOpen ? 'active' : ''}`}
            onClick={() => setLeftSidebarOpen(!leftSidebarOpen)}
            title="Toggle Components Palette (Ctrl+B)"
          >
            Palette <span className="kbd-shortcut">Ctrl+B</span>
          </button>
          <button
            type="button"
            className={`nav-btn ${rightSidebarOpen ? 'active' : ''}`}
            onClick={() => setRightSidebarOpen(!rightSidebarOpen)}
            title="Toggle Properties Panel (Ctrl+I)"
          >
            Properties <span className="kbd-shortcut">Ctrl+I</span>
          </button>

          <button
            type="button"
            className="nav-btn"
            onClick={() => setCommandPaletteOpen(true)}
            title="Search components & commands (Ctrl+K or /)"
          >
            Command Palette <span className="kbd-shortcut">Ctrl+K</span>
          </button>

          <button
            type="button"
            className="nav-btn"
            onClick={() => setShortcutsHelpOpen(true)}
            title="Keyboard Shortcuts Cheatsheet (?)"
          >
            Shortcuts <span className="kbd-shortcut">?</span>
          </button>
        </div>

        {/* Right Toolbar Actions */}
        <div className="nav-right">
          <DiagnosticsBadge
            diagnostics={diagnostics}
            isOpen={diagnosticsOpen}
            onToggle={() => setDiagnosticsOpen((prev) => !prev)}
            testId="navbar-diagnostics-badge"
          />

          <button
            type="button"
            className="nav-btn theme-toggle"
            onClick={() => setTheme((prev) => (isLightTheme(prev) ? 'dark' : 'light'))}
            title={`Switch to ${isLightTheme(theme) ? 'Dark' : 'Light'} theme`}
            aria-label={`Switch to ${isLightTheme(theme) ? 'Dark' : 'Light'} theme`}
          >
            {isLightTheme(theme) ? <IconThemeDark size={15} /> : <IconThemeLight size={15} />}
          </button>

          <div className="connection-badge" title={wsConnected ? 'WebSocket live' : 'Offline / Polling'}>
            <span className={`status-dot ${wsConnected ? 'connected' : 'disconnected'}`} />
            <span className="status-label">{wsConnected ? 'Live' : 'Polling'}</span>
          </div>
        </div>
      </header>

      {/* Global Workspace Tab Bar: Dynamically populated from circuit components */}
      <div className="workspace-tabs-bar">
        <button
          type="button"
          className={`workspace-tab ${activeTabId === 'schematic' ? 'active' : ''}`}
          onClick={() => setActiveTabId('schematic')}
          onContextMenu={(e) => {
            e.preventDefault();
            setTabContextMenu({ x: e.clientX, y: e.clientY, tabKind: 'schematic', tabId: 'schematic' });
          }}
          title="Circuit Diagram Schematic Editor"
        >
          <IconSchematic size={13} />
          <span>Schematic</span>
        </button>

        {state.graphRegisters && state.graphRegisters.length > 0 ? (
          state.graphRegisters.map((reg) => {
            const tabId = makeOsciTabId(reg.id);
            const isActive = activeTabId === tabId || activeTabId === scopeTabId(reg.name);
            const hasData = !!(
              simState.results &&
              (reg.signals || []).some((lbl) => lbl && simState.results?.[lbl])
            );
            const isRenaming = renamingRegId === reg.id;
            const commitRename = () => {
              const next = renamingRegDraft.trim();
              if (next && next !== reg.name) {
                void actions.updateGraphRegister(reg.id, { name: next });
              }
              setRenamingRegId(null);
            };
            return (
              <div key={reg.id} className="workspace-tab-wrap">
                {isRenaming ? (
                  <input
                    ref={regRenameInputRef}
                    type="text"
                    className="workspace-tab-rename-input"
                    data-testid="workspace-tab-rename-input"
                    aria-label={`Rename ${reg.name}`}
                    value={renamingRegDraft}
                    onChange={(e) => setRenamingRegDraft(e.target.value)}
                    onBlur={commitRename}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') {
                        e.preventDefault();
                        commitRename();
                      } else if (e.key === 'Escape') {
                        e.preventDefault();
                        setRenamingRegId(null);
                      }
                    }}
                  />
                ) : (
                  <button
                    key={tabId}
                    type="button"
                    className={`workspace-tab ${isActive ? 'active' : ''}`}
                    onClick={() => {
                      setSelectedScope(reg.name);
                      setActiveTabId(tabId);
                    }}
                    onDoubleClick={(e) => {
                      e.preventDefault();
                      setRenamingRegId(reg.id);
                      setRenamingRegDraft(reg.name);
                    }}
                    onContextMenu={(e) => {
                      e.preventDefault();
                      setTabContextMenu({
                        x: e.clientX,
                        y: e.clientY,
                        tabKind: 'graph-register',
                        tabId: reg.id,
                      });
                    }}
                    title={`Oscilloscope Register: ${reg.name} (${reg.numGraphs} graph${reg.numGraphs > 1 ? 's' : ''}, ${reg.signals.length} signals) — double-click to rename`}
                  >
                    <IconCurves size={13} />
                    <span>{reg.name}</span>
                    <span className="workspace-tab-badge">{reg.numGraphs}G</span>
                    {hasData && <span className="tab-data-dot" title="Waveform data available" />}
                  </button>
                )}
                {state.graphRegisters.length > 1 && (
                  <button
                    type="button"
                    className="workspace-tab-close"
                    title={`Close ${reg.name}`}
                    aria-label={`Close ${reg.name}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      actions.removeGraphRegister(reg.id);
                      if (isActive) {
                        const remaining = state.graphRegisters.filter((r) => r.id !== reg.id);
                        if (remaining.length > 0) {
                          setSelectedScope(remaining[0].name);
                          setActiveTabId(makeOsciTabId(remaining[0].id));
                        } else {
                          setActiveTabId('schematic');
                        }
                      }
                    }}
                  >
                    ×
                  </button>
                )}
              </div>
            );
          })
        ) : (
          scopeBlocks.map((sb) => {
            const tabId = scopeTabId(sb.name);
            const isActive = activeTabId === tabId;
            const hasData = !!(
              simState.results &&
              (sb.inputLabels || []).some((lbl) => lbl && simState.results?.[lbl])
            );
            return (
              <button
                key={tabId}
                type="button"
                className={`workspace-tab ${isActive ? 'active' : ''}`}
                onClick={() => {
                  setSelectedScope(sb.name);
                  setActiveTabId(tabId);
                }}
                onContextMenu={(e) => {
                  e.preventDefault();
                  setTabContextMenu({ x: e.clientX, y: e.clientY, tabKind: 'scope', tabId: sb.name });
                }}
                title={`Oscilloscope Instrument: ${sb.name}`}
              >
                <IconScope size={13} />
                <span>{sb.name}</span>
                {hasData && <span className="tab-data-dot" title="Waveform data available" />}
              </button>
            );
          })
        )}

        {/* Dedicated + Button to add a new Osci / Graph View Register */}
        <button
          type="button"
          className="workspace-add-tab-btn"
          onClick={() => {
            const currentRegs = state.graphRegisters || [];
            let idx = currentRegs.length + 1;
            while (
              currentRegs.some(
                (r) =>
                  r.name.toLowerCase() === `osci ${idx}` ||
                  r.id === `osci_${idx}`,
              )
            ) {
              idx++;
            }
            const newId = `osci_${Date.now()}_${idx}`;
            const newName = `Osci ${idx}`;
            void actions.addGraphRegister({
              id: newId,
              name: newName,
              numGraphs: 1,
              signals: [],
              signalGraphs: {},
              hiddenSignals: [],
              yScaleMode: 'auto',
              cursorsEnabled: false,
            });
            setSelectedScope(newName);
            setActiveTabId(makeOsciTabId(newId));
          }}
          title="Add Osci / Graph View Register"
          aria-label="Add Osci / Graph View Register"
        >
          + Add Osci
        </button>

        {scriptBlocks.map((scr) => {
          const tabId = scriptTabId(scr.name);
          const isActive = activeTabId === tabId;
          return (
            <button
              key={tabId}
              type="button"
              className={`workspace-tab ${isActive ? 'active' : ''}`}
              onClick={() => setActiveTabId(tabId)}
              onContextMenu={(e) => {
                e.preventDefault();
                setTabContextMenu({ x: e.clientX, y: e.clientY, tabKind: 'script', tabId: scr.name });
              }}
              title={`Script IDE Editor: ${scr.name}`}
            >
              <IconScript size={13} />
              <span>{scr.name}</span>
            </button>
          );
        })}

        {/* Generic simulation tab if results exist without registers or scope blocks */}
        {(!state.graphRegisters || state.graphRegisters.length === 0) && scopeBlocks.length === 0 && simState.results && (
          <button
            type="button"
            className={`workspace-tab ${activeTabId === 'simulation' ? 'active' : ''}`}
            onClick={() => {
              setSelectedScope('all');
              setActiveTabId('simulation');
            }}
            title="Circuit Simulation & Scope Waveforms"
          >
            <IconCurves size={13} />
            <span>Simulation</span>
          </button>
        )}

        <div className="workspace-tabs-spacer" />

        <button
          type="button"
          className={`workspace-split-btn ${splitView ? 'active' : ''}`}
          data-testid="split-view-toggle"
          aria-pressed={splitView}
          disabled={activeTabId.startsWith(SCRIPT_TAB_PREFIX)}
          onClick={() => setSplitView((prev) => !prev)}
          title={
            activeTabId.startsWith(SCRIPT_TAB_PREFIX)
              ? 'Split View unavailable on Script Editor tabs'
              : 'Toggle Split View: Schematic + Oscilloscope (Alt+S)'
          }
        >
          <IconGrid2 size={12} />
          <span>Split View</span>
        </button>
      </div>

      {/* Workspace tab right-click context menu */}
      {tabContextMenu && (() => {
        const close = () => setTabContextMenu(null);
        const act = (fn: () => void) => () => {
          fn();
          close();
        };
        const reg =
          tabContextMenu.tabKind === 'graph-register'
            ? state.graphRegisters?.find((r) => r.id === tabContextMenu.tabId)
            : undefined;
        const comp =
          tabContextMenu.tabKind === 'scope' || tabContextMenu.tabKind === 'script'
            ? state.components.find((c) => c.name === tabContextMenu.tabId)
            : undefined;
        return (
          <div
            ref={tabContextMenuRef}
            className="context-menu workspace-tab-context-menu"
            data-testid="workspace-tab-context-menu"
            style={{ left: tabContextMenu.x, top: tabContextMenu.y }}
            onContextMenu={(e) => e.preventDefault()}
          >
            {tabContextMenu.tabKind === 'schematic' && (
              <>
                <div className="context-menu-header"><span>Schematic</span></div>
                <button type="button" className="context-menu-item" onClick={act(handleQuickRun)}>
                  <IconPlay size={13} /> <span>Run Simulation (F5)</span>
                </button>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => setDiagnosticsOpen((o) => !o))}
                >
                  <IconSearch size={13} /> <span>Toggle Diagnostics Drawer</span>
                </button>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => {
                    void actions.addGraphRegister({ numGraphs: 1 });
                  })}
                >
                  <IconPlus size={13} /> <span>Add New Osci Tab</span>
                </button>
              </>
            )}
            {reg && (
              <>
                <div className="context-menu-header"><span>{reg.name}</span></div>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => {
                    setRenamingRegId(reg.id);
                    setRenamingRegDraft(reg.name);
                  })}
                >
                  <IconEdit size={13} /> <span>Rename Osci Tab...</span>
                </button>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => {
                    void actions.addGraphRegister({
                      name: `${reg.name} Copy`,
                      numGraphs: reg.numGraphs,
                      signals: [...reg.signals],
                      signalGraphs: { ...reg.signalGraphs },
                      hiddenSignals: [...(reg.hiddenSignals || [])],
                      yScaleMode: reg.yScaleMode,
                      cursorsEnabled: reg.cursorsEnabled,
                    });
                  })}
                >
                  <IconCopy size={13} /> <span>Duplicate Osci Tab</span>
                </button>
                <div className="context-menu-sep" />
                {([1, 2, 3] as const).map((n) => (
                  <button
                    key={n}
                    type="button"
                    className="context-menu-item"
                    onClick={act(() => {
                      void actions.updateGraphRegister(reg.id, { numGraphs: n });
                    })}
                  >
                    <IconGrid1 size={13} />
                    <span>
                      {reg.numGraphs === n ? '✓ ' : ''}Layout: {n} Graph{n > 1 ? 's' : ''}
                    </span>
                  </button>
                ))}
                <div className="context-menu-sep" />
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => {
                    void actions.updateGraphRegister(reg.id, {
                      signals: [],
                      signalGraphs: {},
                      hiddenSignals: [],
                    });
                  })}
                >
                  <IconClear size={13} /> <span>Clear All Signals</span>
                </button>
                {state.graphRegisters.length > 1 && (
                  <button
                    type="button"
                    className="context-menu-item danger"
                    onClick={act(() => {
                      void actions.removeGraphRegister(reg.id);
                    })}
                  >
                    <span>✕ Close Osci Tab</span>
                  </button>
                )}
              </>
            )}
            {comp && (
              <>
                <div className="context-menu-header"><span>{comp.name}</span></div>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => {
                    setActiveTabId('schematic');
                    dispatch({ type: 'SELECT', name: comp.name, additive: false });
                    actions.openProperties(comp.name);
                    setRightSidebarOpen(true);
                    focusCanvasAt(comp.position[0], comp.position[1]);
                  })}
                >
                  <IconLocate size={13} /> <span>Locate on Schematic</span>
                </button>
                <button
                  type="button"
                  className="context-menu-item"
                  onClick={act(() => handleRenameComponent(comp.name))}
                >
                  <IconEdit size={13} /> <span>Rename Component...</span>
                </button>
              </>
            )}
          </div>
        );
      })()}

      {/* Main Workspace (3-Column Layout) */}
      <div className="workspace">
        {/* Left Sidebar: Component Palette (Visible only in Schematic view) */}
        {activeTabId === 'schematic' && (
          <aside
            className={`sidebar left ${leftSidebarOpen ? '' : 'collapsed'}`}
            onClick={() => {
              if (!leftSidebarOpen) setLeftSidebarOpen(true);
            }}
          >
            {leftSidebarOpen ? (
              <Palette
                catalog={catalog}
                onArm={actions.arm}
                onCollapse={() => setLeftSidebarOpen(false)}
              />
            ) : (
              <div className="collapsed-strip" title="Click to expand Components Palette (Ctrl+B)">
                <span className="collapsed-strip-icon">⊞</span>
                <span className="collapsed-strip-text">COMPONENTS</span>
              </div>
            )}
          </aside>
        )}

        {/* Center: Canvas Schematic Sheet / Simulation Workspace */}
        <main
          ref={sheetViewportRef}
          className={`sheet-viewport${isResizingSplit ? ' split-resizing' : ''}`}
        >
          <AgentPresenceBar
            isActive={agentActivity.isActive}
            latestEntry={agentActivity.latestEntry}
            entries={agentActivity.entries}
            aiLocked={aiLocked}
            onToggleAiLock={() => {
              const next = !aiLocked;
              setAiLockedState(next);
              if (state.circuitId) {
                void setAiLock(state.circuitId, next).catch(() => { /* ALLOWED: optimistic AI-lock UI toggle */ });
              }
              dispatch({
                type: 'STATUS',
                status: next ? 'AI edits paused' : 'AI edits resumed',
              });
            }}
            onDismiss={agentActivity.dismissPresence}
            onClearLog={agentActivity.clearLog}
            onLocateComponent={(compName) => {
              const comp = state.components.find((c) => c.name === compName);
              if (comp) {
                setActiveTabId('schematic');
                dispatch({ type: 'SELECT', name: comp.name, additive: false });
                focusCanvasAt(comp.position[0], comp.position[1]);
              }
            }}
          />
          {/* Schematic Workspace Pane */}
          <div
            className="workspace-tab-pane"
            style={{
              display:
                !activeTabId.startsWith(SCRIPT_TAB_PREFIX) &&
                (activeTabId === 'schematic' || splitView)
                  ? 'flex'
                  : 'none',
              flexDirection: 'column',
              width: '100%',
              height:
                splitView && !activeTabId.startsWith(SCRIPT_TAB_PREFIX)
                  ? `${splitRatio * 100}%`
                  : '100%',
              flex: splitView && !activeTabId.startsWith(SCRIPT_TAB_PREFIX) ? 'none' : 1,
              minHeight: 0,
            }}
          >
            <Sheet
              state={state}
              dispatch={dispatch}
              focusTarget={focusTarget}
              highlightedComponent={hoveredHighlightComp}
              highlightedNet={hoveredHighlightNet}
              simResults={simState.results}
              cursorIndex={scope.cursorA}
              showReadoutOverlay={showReadoutOverlay}
              showEnergyView={showEnergyView}
              onToggleReadoutOverlay={() => setShowReadoutOverlay((p) => !p)}
              onToggleEnergyView={() => setShowEnergyView((p) => !p)}
              bypassedComponents={bypassedComponents}
              onSetBypass={handleSetBypass}
              showMinimap={showMinimap}
              aiHighlightedComponents={agentActivity.highlightedComponents}
              actions={{
                placeGhost: actions.placeGhost,
                finishWire: actions.finishWire,
                commitMove: actions.commitMove,
                resizeComponent: actions.resizeComponent,
                deleteSelection: actions.deleteSelection,
                duplicateSelection: actions.duplicateSelection,
                rotateComponent: actions.rotateComponent,
                deleteComponent: actions.deleteComponent,
                deleteWire: actions.deleteWire,
                patchWirePoints: actions.patchWirePoints,
                flipWire: actions.flipWire,
                labelWire: actions.labelWire,
                openProperties: (name: string) => {
                  actions.openProperties(name);
                  setRightSidebarOpen(true);
                },
                renameComponent: handleRenameComponent,
                setParameter: handleParameterChange,
                openScopeTab: (name: string) => openScopeTab(name),
                openScriptTab: (name: string) => openScriptTab(name),
                setLabel: actions.setLabel,
                toggleWireMode: actions.toggleWireMode,
                setSelectMode: actions.cancel,
                armQuickComponent,
                toggleProbeMode: actions.toggleProbeMode,
                runSimulation: handleQuickRun,
                runDrcCheck: () => setDiagnosticsOpen(true),
                openSimConfig: () => setSimConfigOpen(true),
                addSignalToScope: actions.addSignalToScope,
                removeSignalFromScope: actions.removeSignalFromScope,
                setProbeRefNet: actions.setProbeRefNet,
                openCommandPalette: () => setCommandPaletteOpen(true),
              }}
            />

            {/* Quick Status Bar */}
            <div className="status-bar">
              <div className="status-left">
                <span
                  className="status-circuit-name"
                  title={state.filePath || state.filename || 'No circuit open'}
                >
                  {state.filename ? `${isDirty ? '*' : ''}${state.filename}` : 'No circuit open'}
                </span>
                {state.modelVersion > 0 && (
                  <span className="status-version">v{state.modelVersion}</span>
                )}
                {state.mode !== 'idle' && (
                  <span className={`status-mode-pill ${state.mode}`}>
                    {state.mode.toUpperCase()}
                  </span>
                )}
              </div>
              <div className="status-msg">{state.status}</div>
              <div className="status-right">
                <DiagnosticsBadge
                  diagnostics={diagnostics}
                  isOpen={diagnosticsOpen}
                  onToggle={() => setDiagnosticsOpen((prev) => !prev)}
                  compact
                  testId="statusbar-diagnostics-badge"
                />
                <span className="status-components-count">
                  {state.components.length} components, {state.wires.length} wires
                </span>
              </div>
            </div>
          </div>

          {splitView && !activeTabId.startsWith(SCRIPT_TAB_PREFIX) && (
            <div
              className={`split-resizer${isResizingSplit ? ' resizing' : ''}`}
              data-testid="split-resizer"
              role="separator"
              aria-orientation="horizontal"
              aria-label="Resize schematic and scope split"
              aria-valuemin={25}
              aria-valuemax={80}
              aria-valuenow={Math.round(splitRatio * 100)}
              tabIndex={0}
              onMouseDown={handleStartSplitResize}
              onKeyDown={(e) => {
                if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
                  e.preventDefault();
                  const delta = e.key === 'ArrowUp' ? -0.05 : 0.05;
                  const next = Math.max(
                    0.25,
                    Math.min(0.8, Math.round((splitRatioRef.current + delta) * 100) / 100),
                  );
                  splitRatioRef.current = next;
                  setSplitRatio(next);
                  try {
                    localStorage.setItem('gecko-split-ratio', String(next));
                  } catch {
                    /* storage unavailable */
                  }
                }
              }}
              title="Drag or use Up/Down arrows to resize Schematic / Scope split"
            />
          )}

          {/* Simulation & Scope Workspace Pane */}
          {hasVisitedScope && (
            <div
              className="workspace-tab-pane"
              style={{
                display: scopePaneVisible ? 'flex' : 'none',
                flexDirection: 'column',
                width: '100%',
                height: splitView && !activeTabId.startsWith(SCRIPT_TAB_PREFIX) ? undefined : '100%',
                flex: 1,
                minHeight: 0,
              }}
            >
              <LazyBoundary label="Scope View" resetKey={activeSelectedScope}>
                <LazyScopeViewTab
                  selectedScope={activeSelectedScope}
                  components={state.components}
                  wires={state.wires}
                  results={simState.results}
                  displayLayout={currentDisplayLayout}
                  onDisplayLayoutChange={handleDisplayLayoutChange}
                  theme={chartTheme}
                  status={simState.status}
                  errorMessage={simState.errorMessage}
                  warnings={simState.warnings}
                  filename={state.filename}
                  scope={scope}
                  onSetParameter={actions.setParameter}
                  onSetLabel={actions.setLabel}
                  onRemoveLabel={actions.removeLabel}
                  isSidebarOpen={rightSidebarOpen}
                  onToggleSidebar={() => setRightSidebarOpen((prev) => !prev)}
                  graphRegister={splitScopeGraphRegister}
                  onUpdateGraphRegister={(patch) => {
                    if (splitScopeGraphRegister) {
                      actions.updateGraphRegister(splitScopeGraphRegister.id, patch);
                    }
                  }}
                  onRunSimulation={handleQuickRun}
                  canContinue={simState.canContinue}
                  simulatedTime={simState.simulatedTime}
                  targetTime={simState.targetTime}
                  onContinueSimulation={actions.continueSimulation}
                  continueDurationSec={effectiveSim.tEnd}
                  continueDurationStr={effectiveSim.tEndStr}
                  timeoutSeconds={effectiveSim.timeoutSeconds}
                  timeStepSec={effectiveSim.dt}
                  onHighlightComponent={setHoveredHighlightComp}
                  onHighlightNet={setHoveredHighlightNet}
                />
              </LazyBoundary>
            </div>
          )}

          {/* Dedicated Full-Viewport Script IDE Pane */}
          <div
            className="workspace-tab-pane"
            style={{
              display: activeTabId.startsWith(SCRIPT_TAB_PREFIX) ? 'flex' : 'none',
              flexDirection: 'column',
              width: '100%',
              height: '100%',
              flex: 1,
              minHeight: 0,
            }}
          >
            {activeTabId.startsWith(SCRIPT_TAB_PREFIX) && (
              activeScriptComponent?.type === 88 ? (
                <LazyBoundary label="NativeC Editor" resetKey={activeScriptComponent?.name}>
                  <LazyNativeCViewTab
                    component={activeScriptComponent}
                    allComponents={state.components}
                    wires={state.wires}
                    circuitFilePath={state.filePath}
                    onSetParameter={actions.setParameter}
                    onSetLabel={actions.setLabel}
                    onAttachNativeLibrary={actions.attachNativeLibrary}
                  />
                </LazyBoundary>
              ) : (
                <LazyBoundary label="Script Editor" resetKey={activeScriptComponent?.name}>
                  <LazyScriptViewTab
                    component={activeScriptComponent}
                    allComponents={state.components}
                    wires={state.wires}
                    circuitFilePath={state.filePath}
                    scriptDebug={{
                      status: simState.status,
                      breakpoints: simState.scriptBreakpoints,
                      debugPause: simState.debugPause,
                      debugState: simState.debugState,
                      onToggleBreakpoint: actions.toggleScriptBreakpoint,
                      onDebugResume: actions.debugResume,
                      onDebugStep: actions.debugStep,
                    }}
                    onSetParameter={actions.setParameter}
                    onPatchParameters={actions.patchParameters}
                    onSetLabel={actions.setLabel}
                    compileError={
                      activeScriptComponent
                        ? (scriptCompileErrors[activeScriptComponent.name] ?? null)
                        : null
                    }
                    theme={chartTheme}
                  />
                </LazyBoundary>
              )
            )}
          </div>

          <DiagnosticsDrawer
            diagnostics={diagnostics}
            isOpen={diagnosticsOpen}
            onClose={() => setDiagnosticsOpen(false)}
            onLocate={handleLocateDiagnostic}
            onQuickFix={handleQuickFixDiagnostic}
            onRunCheck={() => setDiagnosticsOpen(true)}
          />
        </main>

        {/* Right Sidebar: Shown in Schematic and Scope tabs (Script tab has full internal IDE layout) */}
        {!activeTabId.startsWith(SCRIPT_TAB_PREFIX) && (
          <>
            {/* Right Sidebar Resizer Handle (Active only when expanded) */}
            {rightSidebarOpen && (
              <div
                className={`sidebar-resizer right-resizer ${isResizingRight ? 'resizing' : ''}`}
                onMouseDown={handleStartResizeRight}
                title="Drag to resize properties panel"
              />
            )}

            {/* Right Sidebar: Component Properties or Simulation Properties Panel */}
            <aside
              className={`sidebar right ${rightSidebarOpen ? '' : 'collapsed'} ${isResizingRight ? 'resizing' : ''}`}
              style={{ width: rightSidebarOpen ? rightSidebarWidth : undefined }}
              onClick={() => {
                if (!rightSidebarOpen) setRightSidebarOpen(true);
              }}
            >
              {rightSidebarOpen ? (
                <>
                  <div
                    style={{
                      display: activeTabId === 'schematic' ? 'contents' : 'none',
                    }}
                  >
                    <PropertiesPanel
                      component={activeInspectorComponent}
                      allComponents={state.components}
                      wires={state.wires}
                      graphRegisters={state.graphRegisters}
                      activeGraphRegisterId={activeGraphRegister?.id}
                      onUpdateGraphRegister={(id, patch) => actions.updateGraphRegister(id, patch)}
                      onAddGraphRegister={(init) => actions.addGraphRegister(init)}
                      scriptDebug={{
                        status: simState.status,
                        breakpoints: simState.scriptBreakpoints,
                        debugPause: simState.debugPause,
                        debugState: simState.debugState,
                        onToggleBreakpoint: actions.toggleScriptBreakpoint,
                        onDebugResume: actions.debugResume,
                        onDebugStep: actions.debugStep,
                      }}
                      onRename={actions.rename}
                      onSetParameter={handleParameterChange}
                      onSetLabel={actions.setLabel}
                      onRemoveLabel={actions.removeLabel}
                      onSelectComponent={(targetName) => {
                        dispatch({ type: 'SELECT', name: targetName, additive: false });
                        dispatch({ type: 'PANEL_FOR', name: targetName });
                      }}
                      onRotate={actions.rotateComponent}
                      onDelete={actions.deleteComponent}
                      onOpenScopeTab={(name) => openScopeTab(name)}
                      onCollapse={() => setRightSidebarOpen(false)}
                      circuitFilePath={state.filePath}
                      onAttachNativeLibrary={actions.attachNativeLibrary}
                      focusNameSeq={focusPropNameSeq}
                      theme={chartTheme}
                      bypassMode={
                        activeInspectorComponent
                          ? (bypassedComponents[activeInspectorComponent.name]?.mode ?? null)
                          : null
                      }
                      onSetBypass={handleSetBypass}
                    />
                  </div>

                  {(activeGraphRegister || activeScopeComponent) ? (
                    <LazyBoundary
                      label="Scope Properties"
                      resetKey={activeGraphRegister?.id ?? activeScopeComponent?.name}
                    >
                      <LazyScopePropertiesPanel
                        scopeComponent={activeScopeComponent}
                        graphRegister={activeGraphRegister}
                        onUpdateGraphRegister={(patch) => {
                          if (activeGraphRegister) {
                            actions.updateGraphRegister(activeGraphRegister.id, patch);
                          }
                        }}
                        allComponents={state.components}
                        wires={state.wires}
                        results={simState.results}
                        displayLayout={currentDisplayLayout}
                        onDisplayLayoutChange={handleDisplayLayoutChange}
                        scope={scope}
                        onSetParameter={actions.setParameter}
                        onSetLabel={actions.setLabel}
                        onRemoveLabel={actions.removeLabel}
                        onCollapse={() => setRightSidebarOpen(false)}
                      />
                    </LazyBoundary>
                  ) : hasVisitedNonSchematic ? (
                    <div
                      style={{
                        display: activeTabId !== 'schematic' ? 'contents' : 'none',
                      }}
                    >
                      <LazyBoundary
                        label="Simulation Properties"
                        resetKey={state.circuitId ?? activeSelectedScope}
                      >
                        <LazySimulationPropertiesPanel
                          circuitId={state.circuitId}
                          status={simState.status}
                          progress={simState.progress}
                          defaults={simState.defaults}
                          settings={simState.simSettings}
                          onSettingsChange={actions.updateSimSettings}
                          errorMessage={simState.errorMessage}
                          engineWarnings={simState.warnings}
                          components={state.components}
                          wires={state.wires}
                          results={simState.results}
                          selectedScope={activeSelectedScope}
                          onSelectScope={(sc) => openScopeTab(sc)}
                          displayLayout={displayLayout}
                          onDisplayLayoutChange={handleDisplayLayoutChange}
                          scope={scope}
                          onSetParameter={handleParameterChange}
                          onRunSimulation={actions.runSimulation}
                          onPauseSimulation={actions.pauseSimulation}
                          onResumeSimulation={actions.resumeSimulation}
                          onContinueSimulation={actions.continueSimulation}
                          canContinue={simState.canContinue}
                          simulatedTime={simState.simulatedTime}
                          targetTime={simState.targetTime}
                          onCancelSimulation={actions.cancelSimulation}
                          onCollapse={() => setRightSidebarOpen(false)}
                        />
                      </LazyBoundary>
                    </div>
                  ) : null}
                </>
              ) : (
                <div className="collapsed-strip" title="Click to expand Properties (Ctrl+I)">
                  <button
                    type="button"
                    className="sidebar-toggle-btn"
                    onClick={(e) => {
                      e.stopPropagation();
                      setRightSidebarOpen(true);
                    }}
                    title="Expand Properties (Ctrl+I)"
                  >
                    ◀
                  </button>
                  <span className="collapsed-strip-icon"><IconSettings size={13} /></span>
                  <span className="collapsed-strip-text">
                    {activeTabId === 'schematic'
                      ? 'PROPERTIES'
                      : activeGraphRegister
                        ? `OSCI: ${activeGraphRegister.name}`
                        : activeScopeComponent
                          ? `SCOPE: ${activeScopeComponent.name}`
                          : 'SIMULATION'}
                  </span>
                </div>
              )}
            </aside>
          </>
        )}
      </div>

      {/* Command Palette (Ctrl+K) */}
      {commandPaletteOpen && (
        <LazyBoundary label="Command Palette" modal onClose={() => setCommandPaletteOpen(false)}>
          <LazyCommandPalette
            isOpen={commandPaletteOpen}
            onClose={() => setCommandPaletteOpen(false)}
            catalog={catalog}
            onSelect={(entry) => {
              actions.arm(entry);
              setCommandPaletteOpen(false);
            }}
          />
        </LazyBoundary>
      )}

      {/* Simulation Configuration Modal */}
      {simConfigOpen && (
        <LazyBoundary label="Simulation Configuration" modal onClose={() => setSimConfigOpen(false)}>
          <LazySimConfigModal
            isOpen={simConfigOpen}
            onClose={() => setSimConfigOpen(false)}
            circuitId={state.circuitId}
            defaults={simState.defaults}
            settings={simState.simSettings}
            onSettingsChange={actions.updateSimSettings}
            onRunSimulation={actions.runSimulation}
            onSetParameter={handleParameterChange}
            components={state.components}
            wires={state.wires}
            engineWarnings={simState.warnings}
          />
        </LazyBoundary>
      )}

      {/* Keyboard Shortcuts Help Modal */}
      {shortcutsHelpOpen && (
        <div
          className="modal-backdrop"
          onClick={(e) => {
            if (e.target === e.currentTarget) {
              setShortcutsHelpOpen(false);
            }
          }}
        >
          <div className="shortcuts-modal" onClick={(e) => e.stopPropagation()}>
            <div className="shortcuts-modal-header">
              <div className="shortcuts-modal-title">Keyboard Shortcuts Cheatsheet</div>
              <button
                type="button"
                className="shortcuts-modal-close"
                onClick={() => setShortcutsHelpOpen(false)}
              >
                ✕
              </button>
            </div>
            <div className="shortcuts-modal-body">
              {['General', 'Placement', 'Wiring', 'Editing', 'Navigation'].map((category) => (
                <div key={category} className="shortcut-category-group">
                  <div className="shortcut-category-title">{category}</div>
                  <div className="shortcut-category-items">
                    {KEYBINDINGS.filter((b) => b.category === category).map((b, i) => (
                      <div key={i} className="shortcut-row">
                        <span className="shortcut-desc">{b.description}</span>
                        <kbd className="shortcut-kbd">
                          {b.modifiers?.ctrlOrMeta ? 'Ctrl+' : ''}
                          {b.modifiers?.alt ? 'Alt+' : ''}
                          {b.modifiers?.shift ? 'Shift+' : ''}
                          {b.key}
                        </kbd>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Save As Modal Dialog */}
      {saveAsOpen && (
        <LazyBoundary label="Save As" modal onClose={() => setSaveAsOpen(false)}>
          <LazySaveAsModal
            isOpen={saveAsOpen}
            defaultFilename={state.filename || 'circuit.ipes'}
            onSave={(filename) => actions.saveAs(filename)}
            onClose={() => setSaveAsOpen(false)}
          />
        </LazyBoundary>
      )}

      {/* Examples Library Modal Dialog */}
      {examplesModalOpen && (
        <LazyBoundary label="Examples Library" modal onClose={() => setExamplesModalOpen(false)}>
          <LazyExamplesModal
            isOpen={examplesModalOpen}
            onClose={() => setExamplesModalOpen(false)}
            onSelectExample={handleSelectExample}
            onAddNewExample={() => setSaveAsExampleOpen(true)}
            canUpdateContent={!!state.circuitId}
            onGetActiveContent={handleGetActiveContent}
          />
        </LazyBoundary>
      )}

      {/* Save as Example Modal Dialog */}
      {saveAsExampleOpen && (
        <LazyBoundary label="Save as Example" modal onClose={() => setSaveAsExampleOpen(false)}>
          <LazySaveAsExampleModal
            isOpen={saveAsExampleOpen}
            defaultName={activeExample?.name || state.filename || 'Custom Circuit'}
            activeExampleId={activeExample?.id}
            onClose={() => setSaveAsExampleOpen(false)}
            onSave={handleSaveAsExample}
          />
        </LazyBoundary>
      )}

      <ConfirmDialog
        isOpen={confirmState !== null}
        title={confirmState?.title ?? 'Confirm'}
        message={confirmState?.message ?? ''}
        confirmLabel="Replace"
        danger
        onConfirm={() => {
          const r = confirmState?.resolve;
          setConfirmState(null);
          r?.(true);
        }}
        onCancel={() => {
          const r = confirmState?.resolve;
          setConfirmState(null);
          r?.(false);
        }}
      />

      {calculatorsOpen && (
        <LazyBoundary label="Calculators" modal onClose={() => setCalculatorsOpen(false)}>
          <LazyCalculatorsModal
            isOpen={calculatorsOpen}
            onClose={() => setCalculatorsOpen(false)}
            selectedComponent={activeInspectorComponent}
            onApplyValue={handleParameterChange}
          />
        </LazyBoundary>
      )}

      {reportModalOpen && (
        <LazyBoundary label="Report" modal onClose={() => setReportModalOpen(false)}>
          <LazyReportModal
            isOpen={reportModalOpen}
            onClose={() => setReportModalOpen(false)}
            circuitName={state.filename || 'Untitled Circuit'}
            tEndStr={effectiveSim.tEndStr}
            dtStr={effectiveSim.dtStr}
            solver={effectiveSim.solver}
            status={simState.status}
            components={state.components}
            wires={state.wires}
            results={simState.results}
            diagnostics={diagnostics}
            getSchematicSvg={() =>
              captureSchematicSvgSnapshot(sheetViewportRef.current?.querySelector('svg.sheet'))
            }
          />
        </LazyBoundary>
      )}

      {mcpSetupOpen && (
        <LazyBoundary label="MCP Setup" modal onClose={() => setMcpSetupOpen(false)}>
          <LazyMcpSetupModal
            isOpen={mcpSetupOpen}
            onClose={() => setMcpSetupOpen(false)}
          />
        </LazyBoundary>
      )}

      {releaseNotesOpen && (
        <LazyBoundary
          label="Release Notes"
          modal
          onClose={() => {
            setReleaseNotesOpen(false);
            updater.dismissWhatsNew();
          }}
        >
          <LazyReleaseNotesModal
            isOpen={releaseNotesOpen}
            currentVersion={engineVersion}
            initialTab={releaseNotesTab}
            updater={updater}
            onClose={() => {
              setReleaseNotesOpen(false);
              updater.dismissWhatsNew();
            }}
          />
        </LazyBoundary>
      )}
    </div>
  );
}
