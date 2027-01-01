/**
 * The schematic sheet: SVG rendering of grid, components, wires, ghost preview,
 * wire draft and rubber band, with pan/zoom, terminal snap indicators, wire junction
 * connection dots, context menu, and floating canvas controls.
 */
import { useRef, useState, useMemo, useEffect, useCallback, useDeferredValue } from 'react';
import type { Dispatch, MouseEvent as ReactMouseEvent, WheelEvent as ReactWheelEvent, DragEvent as ReactDragEvent } from 'react';
import type { EditorState, Action } from '../model/store';
import { terminalPositions, terminalNear, findPlacementConflict } from '../model/geometry';
import {
  cleanNetLabel,
  getCodeBlockHalfWidth,
  getTriggeredInputPins,
  isCodeBlockComponent,
  parseControlBlockConfig,
  resolvePortNames,
} from '../model/controlBlockConfig';
import { routeAvoidingObstacles, routingBlockedCells, densePoints, denseCellsOf, orthogonalizePolyline, simplifyCorners, translateWireSegment } from './WireRouter';
import { isWireEndPointConnected, findWireGeometryWarnings, buildCircuitDiagnostics } from '../model/validation';
import { ComponentSymbol } from './symbols';
import { isScopeComponent, isScriptComponent } from '../simulation/scopes';
import { channelColorByIndex } from '../simulation/traceColors';
import {
  isGateDriver,
  isAmmeterComponent,
  isVoltmeterComponent,
  isTextboxComponent,
  isCircuitPowerComponent,
  getCoupledComponentName,
  getComponentMeta,
} from '../model/componentSchema';
import {
  DEFAULT_CONSTANT_VALUE,
  isConstantBlock,
  parseConstantEnumOptions,
  resolveActiveConstantEnumOption,
} from '../model/constantEnum';
import { SchematicNoteCard } from './SchematicNoteCard';
import {
  buildCouplingPairs,
  buildCurrentDirectionHints,
  buildMutualCouplingGuides,
  buildNetTerminalPoints,
  buildVoltmeterGuides,
  buildSignalEmitters,
  buildSignalDescriptions,
  buildNetWirePoints,
  buildScopeGuides,
  buildTerminalLabelItems,
  layoutProbeBadges,
  type ActiveProbeItem,
} from './sheetGuides';
import { analyzeElectricalNets } from './netHighlight';
import {
  computeSchematicOverlayBase,
  applySchematicOverlayCursor,
} from './schematicOverlay';
import { Minimap } from './Minimap';
import { formatEngineeringValue } from '../model/componentSchema';
import type { Point, EditorComponent, EditorWire } from '../model/types';
import { ContextMenu } from './ContextMenu';
import {
  IconGrip,
  SymCapacitor,
  SymDiode,
  SymGnd,
  SymInductor,
  SymMosfet,
  SymNote,
  SymResistor,
  SymVoltageSource,
} from '../icons';
import type { ContextMenuTarget } from './ContextMenu';
import {
  Orientation,
  CANVAS_METRICS,
  ControlComponentType,
  LkComponentType,
  SpecialComponentType,
  SENTINEL_UNSET,
} from '../model/constants';
import {
  isMutualCoupler,
  isCoupledInductor,
  getMutualCouplingUids,
} from '../model/componentSchema';

/** Action callbacks exposed by the parent editor container to the interactive schematic Sheet. */
export interface SheetActions {
  /** Places the armed ghost component or an explicit override component at grid coordinates `(x, y)`. */
  placeGhost(
    x: number,
    y: number,
    orientation?: number,
    typeOverride?: number,
    familyOverride?: string,
  ): void;
  /** Commits a completed orthogonal wire polyline to the circuit model. */
  finishWire(points: number[][]): void;
  /** Assigns or clears the net label of an existing wire by index. */
  labelWire?(index: number, label: string): void;
  /** Replaces polyline vertices of an existing wire by index. */
  patchWirePoints?(index: number, points: number[][]): void;
  /** Flips the orthogonal L-corner elbow of an existing wire by index. */
  flipWire?(index: number): void;
  /** Commits dragged component positions and any attached rubber-banded wires. */
  commitMove(
    moves: { name: string; x: number; y: number }[],
    wirePatches?: { index: number; points: number[][] }[],
    postStatus?: string,
  ): void;
  /** Resizes an annotation component (e.g. Schematic Note) in grid units. */
  resizeComponent?: (name: string, width: number, height: number, x?: number, y?: number) => void;
  /** Rotates a component 90° clockwise or counter-clockwise (`ccw = true`). */
  rotateComponent?: (name: string, ccw?: boolean) => void;
  /** Duplicates the current schematic selection. */
  duplicateSelection?: () => void;
  /** Deletes a component by name. */
  deleteComponent?: (name: string) => void;
  /** Deletes a wire by index. */
  deleteWire?: (index: number) => void;
  /** Deletes all currently selected components and wires. */
  deleteSelection?: () => void;
  /** Opens and focuses the right-hand Properties panel for a component. */
  openProperties?: (name: string) => void;
  /** Initiates interactive renaming of a component. */
  renameComponent?: (name: string) => void;
  /** Updates a single parameter on a component. */
  setParameter?: (name: string, key: string, value: number | string) => void;
  /** Switches workspace focus to a dedicated Oscilloscope tab. */
  openScopeTab?: (name: string) => void;
  /** Switches workspace focus to a dedicated Script IDE tab. */
  openScriptTab?: (name: string) => void;
  /** Updates a component terminal input/output signal label. */
  setLabel?: (name: string, side: 'x' | 'y', index: number, label: string) => void;
  /** Toggles interactive wire routing mode. */
  toggleWireMode?: () => void;
  /** Returns canvas mode to idle Select/Move tool. */
  setSelectMode?: () => void;
  /** Arms the placement ghost for a component type from quick-place buttons. */
  armQuickComponent?: (type: number, family: string) => void;
  /** Opens the Ctrl+K Command Palette modal. */
  openCommandPalette?: () => void;
  /** Toggles interactive Oscilloscope voltage/current Probe mode. */
  toggleProbeMode?: () => void;
  /** Dispatches a simulation run with active timing parameters. */
  runSimulation?: () => void;
  /** Opens the Circuit Check / Diagnostics drawer. */
  runDrcCheck?: () => void;
  /** Opens the Simulation Configuration modal. */
  openSimConfig?: () => void;
  /** Adds a signal trace to the active Oscilloscope register and graph index. */
  addSignalToScope?: (signalName: string, targetGraph?: number) => void | Promise<void>;
  /** Removes a signal trace from the active Oscilloscope register. */
  removeSignalFromScope?: (signalName: string) => void | Promise<void>;
  /** Sets or clears the differential voltage probe reference net. */
  setProbeRefNet?: (netName: string | null) => void;
}

export const VOLTAGE_PROBE_CURSOR = `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='28' height='28' viewBox='0 0 28 28' fill='none'%3E%3Cpath d='M6 22 L18 10' stroke='%2338bdf8' stroke-width='2.5' stroke-linecap='round'/%3E%3Cpath d='M4 24 L7 21' stroke='%2338bdf8' stroke-width='2' stroke-linecap='round'/%3E%3Ccircle cx='20' cy='8' r='3.5' fill='%2338bdf8' stroke='%230f172a' stroke-width='1.5'/%3E%3Ctext x='17' y='11' font-size='8' font-weight='bold' fill='%230f172a' font-family='sans-serif'%3EV%3C/text%3E%3C/svg%3E") 4 24, crosshair`;

export const CURRENT_CLAMP_CURSOR = `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='28' height='28' viewBox='0 0 28 28' fill='none'%3E%3Ccircle cx='14' cy='14' r='8' stroke='%23fb923c' stroke-width='2.5' stroke-dasharray='38 12' stroke-linecap='round'/%3E%3Cpath d='M14 6 L14 2' stroke='%23fb923c' stroke-width='2' stroke-linecap='round'/%3E%3Cpath d='M14 22 L14 26' stroke='%23fb923c' stroke-width='2' stroke-linecap='round'/%3E%3Cpath d='M14 8 L17 13 L11 13 Z' fill='%23fb923c'/%3E%3Ctext x='12' y='18' font-size='8' font-weight='bold' fill='%23fb923c' font-family='sans-serif'%3EI%3C/text%3E%3C/svg%3E") 14 14, crosshair`;

/**
 * Finds next unique net label like n1, n2, n3 avoiding existing wire and component names.
 */
export function findNextAvailableNetLabel(wires: EditorWire[], components: EditorComponent[]): string {
  const existingNames = new Set<string>();
  for (const w of wires) {
    if (w.label && w.label !== SENTINEL_UNSET) {
      existingNames.add(w.label.trim().toLowerCase());
    }
  }
  for (const c of components) {
    existingNames.add(c.name.trim().toLowerCase());
    if (c.inputLabels) c.inputLabels.forEach((l) => l && existingNames.add(l.trim().toLowerCase()));
    if (c.outputLabels) c.outputLabels.forEach((l) => l && existingNames.add(l.trim().toLowerCase()));
  }
  let counter = 1;
  while (existingNames.has(`n${counter}`)) {
    counter++;
  }
  return `n${counter}`;
}

export type NoteResizeHandle = 'nw' | 'n' | 'ne' | 'e' | 'se' | 's' | 'sw' | 'w';

export function getResizeCursor(handle: NoteResizeHandle): string {
  switch (handle) {
    case 'nw':
    case 'se':
      return 'nwse-resize';
    case 'ne':
    case 'sw':
      return 'nesw-resize';
    case 'n':
    case 's':
      return 'ns-resize';
    case 'e':
    case 'w':
      return 'ew-resize';
  }
}

const RESIZE_HANDLES: {
  id: NoteResizeHandle;
  cursor: string;
  getPos: (w: number, h: number) => [number, number];
}[] = [
  { id: 'nw', cursor: 'nwse-resize', getPos: () => [0, 0] },
  { id: 'n', cursor: 'ns-resize', getPos: (w) => [w / 2, 0] },
  { id: 'ne', cursor: 'nesw-resize', getPos: (w) => [w, 0] },
  { id: 'e', cursor: 'ew-resize', getPos: (w, h) => [w, h / 2] },
  { id: 'se', cursor: 'nwse-resize', getPos: (w, h) => [w, h] },
  { id: 's', cursor: 'ns-resize', getPos: (w, h) => [w / 2, h] },
  { id: 'sw', cursor: 'nesw-resize', getPos: (_w, h) => [0, h] },
  { id: 'w', cursor: 'ew-resize', getPos: (_w, h) => [0, h / 2] },
];

interface NoteResizeState {
  name: string;
  handle: NoteResizeHandle;
  startMouseGrid: Point;
  startPos: [number, number];
  startWidth: number;
  startHeight: number;
  currentPos: [number, number];
  currentWidth: number;
  currentHeight: number;
}

/** Grid target passed by App diagnostics / click-to-locate to pan the canvas onto an issue. */
export interface SheetFocusTarget {
  /** Target schematic grid X coordinate. */
  x: number;
  /** Target schematic grid Y coordinate. */
  y: number;
  /** Monotonic trigger counter so clicking the same diagnostic twice still re-centers the viewport. */
  seq: number;
}

/**
 * One-click components pinned in the floating, movable quick-place bar.
 * The scope block is intentionally NOT offered here (it was removed from the part
 * palette in favour of Osci tabs / probes).
 */
const QUICK_PLACE_TOOLBAR_ITEMS = [
  { label: 'GND', Icon: SymGnd, title: 'Place Ground (G)', type: LkComponentType.GLOBAL_TERMINAL, family: 'LK' },
  { label: 'R', Icon: SymResistor, title: 'Place Resistor', type: LkComponentType.RESISTOR, family: 'LK' },
  { label: 'L', Icon: SymInductor, title: 'Place Inductor', type: LkComponentType.INDUCTOR, family: 'LK' },
  { label: 'C', Icon: SymCapacitor, title: 'Place Capacitor', type: LkComponentType.CAPACITOR, family: 'LK' },
  { label: 'D', Icon: SymDiode, title: 'Place Diode', type: LkComponentType.DIODE, family: 'LK' },
  { label: 'MOSFET', Icon: SymMosfet, title: 'Place MOSFET', type: LkComponentType.MOSFET, family: 'LK' },
  { label: 'V', Icon: SymVoltageSource, title: 'Place Voltage Source', type: LkComponentType.VOLTAGE_SOURCE, family: 'LK' },
  { label: 'Note', Icon: SymNote, title: 'Place Schematic Note', type: SpecialComponentType.TEXTBOX, family: 'ANNOTATION' },
] as const;

const QUICK_PLACE_POS_KEY = 'gecko_quickplace_pos';
const QUICK_PLACE_COLLAPSED_KEY = 'gecko_quickplace_collapsed';
const VIEW_CTRL_POS_KEY = 'gecko_viewctrl_pos';

/**
 * Manages a draggable floating toolbar whose position is persisted in `localStorage`.
 */
function useMovableToolbar(storageKey: string) {
  const ref = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ x: number; y: number } | null>(() => {
    try {
      const raw = localStorage.getItem(storageKey);
      if (!raw) return null;
      const p = JSON.parse(raw) as { x?: unknown; y?: unknown };
      return typeof p.x === 'number' && typeof p.y === 'number' ? { x: p.x, y: p.y } : null;
    } catch {
      return null;
    }
  });
  const onDragStart = useCallback(
    (e: ReactMouseEvent) => {
      e.preventDefault();
      e.stopPropagation();
      const el = ref.current;
      if (!el) return;
      const parent = (el.offsetParent as HTMLElement | null) ?? el.parentElement;
      const parentRect = parent?.getBoundingClientRect() ?? { left: 0, top: 0 };
      const rect = el.getBoundingClientRect();
      const offX = e.clientX - rect.left;
      const offY = e.clientY - rect.top;
      let last: { x: number; y: number } | null = null;
      const onMove = (ev: MouseEvent) => {
        last = {
          x: Math.max(0, ev.clientX - parentRect.left - offX),
          y: Math.max(0, ev.clientY - parentRect.top - offY),
        };
        setPos(last);
      };
      const onUp = () => {
        window.removeEventListener('mousemove', onMove);
        window.removeEventListener('mouseup', onUp);
        if (last) {
          try {
            localStorage.setItem(storageKey, JSON.stringify(last));
          } catch {
            /* storage unavailable */
          }
        }
      };
      window.addEventListener('mousemove', onMove);
      window.addEventListener('mouseup', onUp);
    },
    [storageKey],
  );
  return { ref, pos, onDragStart };
}

interface SheetProps {
  state: EditorState;
  dispatch: Dispatch<Action>;
  actions: SheetActions;
  focusTarget?: SheetFocusTarget | null;
  /** Component name highlighted via Scope cross-probing hover. */
  highlightedComponent?: string | null;
  /** Net label highlighted via Scope cross-probing hover. */
  highlightedNet?: string | null;
  /** Latest simulation results for post-sim schematic readouts and Energy View. */
  simResults?: Record<string, number[]> | null;
  /** Active scope cursor sample index for instantaneous overlay readouts. */
  cursorIndex?: number | null;
  /** Controlled toggle for post-simulation readout overlay pills. */
  showReadoutOverlay?: boolean;
  /** Controlled toggle for Energy & Power-Flow view. */
  showEnergyView?: boolean;
  /** Callback invoked when the user toggles the Readouts toolbar button. */
  onToggleReadoutOverlay?: () => void;
  /** Callback invoked when the user toggles the Energy toolbar button. */
  onToggleEnergyView?: () => void;
  /** Map of component names currently bypassed (`open` or `short`). */
  bypassedComponents?: Record<string, { mode: 'open' | 'short' }>;
  /** Callback to toggle Open/Short/Restore bypass on a component. */
  onSetBypass?: (name: string, mode: 'open' | 'short' | null) => void;
  /** Whether the interactive schematic minimap is shown. */
  showMinimap?: boolean;
  /** Component names recently touched by an external/MCP edit (pulse highlight). */
  aiHighlightedComponents?: string[];
}

export function Sheet({
  state,
  dispatch,
  actions,
  focusTarget,
  highlightedComponent,
  highlightedNet,
  simResults = null,
  cursorIndex = null,
  showReadoutOverlay: showReadoutOverlayProp,
  showEnergyView: showEnergyViewProp,
  onToggleReadoutOverlay,
  onToggleEnergyView,
  bypassedComponents,
  onSetBypass,
  showMinimap = true,
  aiHighlightedComponents = [],
}: SheetProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const svgRef = useRef<SVGSVGElement>(null);

  const dpix = state.dpix;
  const rawWidth = state.sheetWidth * dpix;
  const rawHeight = state.sheetHeight * dpix;

  // Movable / collapsible quick-place toolbar & bottom view controls bar
  const {
    ref: quickStripRef,
    pos: quickStripPos,
    onDragStart: handleQuickStripDragStart,
  } = useMovableToolbar(QUICK_PLACE_POS_KEY);
  const [quickCollapsed, setQuickCollapsed] = useState<boolean>(() => {
    try {
      return localStorage.getItem(QUICK_PLACE_COLLAPSED_KEY) === 'true';
    } catch {
      return false;
    }
  });
  const toggleQuickCollapsed = useCallback(() => {
    setQuickCollapsed((prev) => {
      try {
        localStorage.setItem(QUICK_PLACE_COLLAPSED_KEY, String(!prev));
      } catch {
        /* storage unavailable */
      }
      return !prev;
    });
  }, []);
  const {
    ref: viewCtrlRef,
    pos: viewCtrlPos,
    onDragStart: handleViewCtrlDragStart,
  } = useMovableToolbar(VIEW_CTRL_POS_KEY);

  // Viewport zoom & pan
  const [zoom, setZoom] = useState(1.0);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const [isPanning, setIsPanning] = useState(false);
  const [panStart, setPanStart] = useState({ x: 0, y: 0 });
  const [isSpacePressed, setIsSpacePressed] = useState(false);
  const [showGrid, setShowGrid] = useState(true);
  const [internalReadoutOverlay, setInternalReadoutOverlay] = useState(false);
  const [internalEnergyView, setInternalEnergyView] = useState(false);
  const showReadoutOverlay = showReadoutOverlayProp ?? internalReadoutOverlay;
  const showEnergyView = showEnergyViewProp ?? internalEnergyView;
  const toggleReadoutOverlay = onToggleReadoutOverlay ?? (() => setInternalReadoutOverlay((p) => !p));
  const toggleEnergyView = onToggleEnergyView ?? (() => setInternalEnergyView((p) => !p));

  // Probe markers visibility on schematic (persisted in localStorage)
  const [showProbes, setShowProbes] = useState<boolean>(() => {
    try {
      const val = localStorage.getItem('gecko_show_probes');
      return val !== 'false';
    } catch {
      return true;
    }
  });

  const toggleShowProbes = useCallback(() => {
    setShowProbes((prev) => {
      const next = !prev;
      try {
        localStorage.setItem('gecko_show_probes', String(next));
      } catch {
        // ignore
      }
      return next;
    });
  }, []);

  const ensureProbesVisible = useCallback(() => {
    setShowProbes(true);
    try {
      localStorage.setItem('gecko_show_probes', 'true');
    } catch {
      // ignore
    }
  }, []);

  // Viewport container dimensions for scrollbar metrics
  const [viewportSize, setViewportSize] = useState({ width: 800, height: 600 });
  const [scrollDrag, setScrollDrag] = useState<{
    axis: 'x' | 'y';
    startMouse: number;
    startPan: number;
  } | null>(null);

  // Measure and track container viewport size
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    const updateSize = () => {
      const rect = container.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        setViewportSize({ width: rect.width, height: rect.height });
      }
    };

    updateSize();

    if (typeof ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver(() => updateSize());
      observer.observe(container);
      return () => observer.disconnect();
    } else {
      window.addEventListener('resize', updateSize);
      return () => window.removeEventListener('resize', updateSize);
    }
  }, []);

  // Circuit content bounds in grid units, including components, note cards, and wires
  const contentBounds = useMemo(() => {
    let minX = 0;
    let minY = 0;
    let maxX = 40;
    let maxY = 30;

    let hasElements = false;

    for (const comp of state.components) {
      const w = isTextboxComponent(comp) ? Number(comp.parameters?.width) || 26 : 6;
      const h = isTextboxComponent(comp) ? Number(comp.parameters?.height) || 14 : 6;
      if (!hasElements) {
        minX = comp.position[0];
        minY = comp.position[1];
        maxX = comp.position[0] + w;
        maxY = comp.position[1] + h;
        hasElements = true;
      } else {
        minX = Math.min(minX, comp.position[0]);
        minY = Math.min(minY, comp.position[1]);
        maxX = Math.max(maxX, comp.position[0] + w);
        maxY = Math.max(maxY, comp.position[1] + h);
      }
    }

    for (const wire of state.wires) {
      if (!wire.points) continue;
      for (const [px, py] of wire.points) {
        if (!hasElements) {
          minX = px;
          maxX = px;
          minY = py;
          maxY = py;
          hasElements = true;
        } else {
          minX = Math.min(minX, px);
          maxX = Math.max(maxX, px);
          minY = Math.min(minY, py);
          maxY = Math.max(maxY, py);
        }
      }
    }

    const MARGIN = 6;
    if (!hasElements) {
      return {
        minGridX: 0,
        minGridY: 0,
        maxGridX: 40,
        maxGridY: 30,
      };
    }
    return {
      minGridX: minX - MARGIN,
      minGridY: minY - MARGIN,
      maxGridX: maxX + MARGIN,
      maxGridY: maxY + MARGIN,
    };
  }, [state.components, state.wires]);

  // Near-terminal hover snap halo and tooltip info
  const [hoveredTerminal, setHoveredTerminal] = useState<(Point & { label?: string; desc?: string; compName?: string }) | null>(null);

  // Live cursor grid coordinate
  const [cursorCoord, setCursorCoord] = useState<Point | null>(null);

  // Hovered component for guideline emphasis
  const [hoveredComponentName, setHoveredComponentName] = useState<string | null>(null);

  // Hovered wire index for whole-net highlighting
  const [hoveredWireIndex, setHoveredWireIndex] = useState<number | null>(null);

  // Electrical net topological analysis for net highlighting
  const netAnalysis = useMemo(
    () => analyzeElectricalNets(state.wires, state.components),
    [state.wires, state.components],
  );

  const overlayBase = useMemo(
    () =>
      (showReadoutOverlay || showEnergyView) && simResults
        ? computeSchematicOverlayBase(state.components, state.wires, simResults, netAnalysis)
        : null,
    [showReadoutOverlay, showEnergyView, simResults, state.components, state.wires, netAnalysis],
  );

  const overlayData = useMemo(
    () => (overlayBase ? applySchematicOverlayCursor(overlayBase, cursorIndex) : null),
    [overlayBase, cursorIndex],
  );

  // Currently active electrical net to highlight across schematic
  const activeNet = useMemo(() => {
    if (hoveredWireIndex !== null) {
      return netAnalysis.wireIndexToNet.get(hoveredWireIndex) || null;
    }
    if (state.selectedWire !== null) {
      return netAnalysis.wireIndexToNet.get(state.selectedWire) || null;
    }
    if (hoveredTerminal !== null) {
      return netAnalysis.terminalKeyToNet.get(`${hoveredTerminal.x},${hoveredTerminal.y}`) || null;
    }
    if (state.focusedTerminal !== null) {
      return netAnalysis.terminalKeyToNet.get(`${state.focusedTerminal.x},${state.focusedTerminal.y}`) || null;
    }
    if (highlightedNet) {
      const target = highlightedNet.trim().toLowerCase();
      for (const net of netAnalysis.nets) {
        if (net.label && net.label.trim().toLowerCase() === target) {
          return net;
        }
      }
    }
    return null;
  }, [hoveredWireIndex, state.selectedWire, hoveredTerminal, state.focusedTerminal, highlightedNet, netAnalysis]);

  // Net label visibility mode: 'smart' (virtual always show; wired on hover/selection), 'all' (always show all), or 'hover' (only on hover/selection)
  const [labelDisplayMode, setLabelDisplayMode] = useState<'smart' | 'all' | 'hover'>(() => {
    try {
      return (localStorage.getItem('gecko_label_mode') as 'smart' | 'all' | 'hover') || 'smart';
    } catch {
      return 'smart';
    }
  });

  const cycleLabelDisplayMode = useCallback(() => {
    setLabelDisplayMode((prev) => {
      const next = prev === 'smart' ? 'all' : prev === 'all' ? 'hover' : 'smart';
      try {
        localStorage.setItem('gecko_label_mode', next);
      } catch {
        // ignore
      }
      return next;
    });
  }, []);

  // Pin index overlay toggle (x0, x1... / y0, y1... on Script & NativeC blocks)
  const [showPinIndices, setShowPinIndices] = useState<boolean>(() => {
    try {
      return localStorage.getItem('gecko_show_pin_indices') === '1';
    } catch {
      return false;
    }
  });

  const toggleShowPinIndices = useCallback(() => {
    setShowPinIndices((prev) => {
      const next = !prev;
      try {
        localStorage.setItem('gecko_show_pin_indices', next ? '1' : '0');
      } catch {
        // ignore
      }
      return next;
    });
  }, []);

  // Pan and gently normalize zoom when a diagnostic issue locates a target
  const focusViewportRef = useRef({ zoom, viewportSize, dpix });
  focusViewportRef.current = { zoom, viewportSize, dpix };
  useEffect(() => {
    if (!focusTarget) return;
    const { zoom: curZoom, viewportSize: vp, dpix: curDpix } = focusViewportRef.current;
    const nextZoom = curZoom < 0.8 ? 1.0 : curZoom;
    const targetPanX = Math.round(vp.width / 2 - focusTarget.x * curDpix * nextZoom);
    const targetPanY = Math.round(vp.height / 2 - focusTarget.y * curDpix * nextZoom);
    setZoom(nextZoom);
    setPan({ x: targetPanX, y: targetPanY });
  }, [focusTarget]);

  // Defer non-blocking DRC recomputation so drag/pan/zoom stays responsive on large circuits
  const deferredComponents = useDeferredValue(state.components);
  const deferredWires = useDeferredValue(state.wires);

  // Per-component DRC warnings for on-canvas amber warning badges
  const componentWarnings = useMemo(() => {
    const map = new Map<string, string>();
    const items = buildCircuitDiagnostics(deferredComponents, deferredWires);
    for (const item of items) {
      if (item.componentName && (item.severity === 'warning' || item.severity === 'error')) {
        const prev = map.get(item.componentName);
        map.set(item.componentName, prev ? `${prev}\n${item.detail}` : item.detail);
      }
    }
    return map;
  }, [deferredComponents, deferredWires]);

  const activeScopeSignals = useMemo(
    () => (state.graphRegisters ?? [])[0]?.signals ?? [],
    [state.graphRegisters],
  );

  const selectedSingleComponent = useMemo(() => {
    if (state.mode !== 'idle' || state.selection.length !== 1) return null;
    return state.components.find((c) => c.name === state.selection[0]) ?? null;
  }, [state.mode, state.selection, state.components]);

  // Active software coupling pairs (Gate Driver ➔ Switch, Ammeter ➔ Target Component)
  const couplingPairs = useMemo(
    () => buildCouplingPairs(state.components, state.selection, hoveredComponentName),
    [state.components, state.selection, hoveredComponentName],
  );

  // Ammeter reference current direction hints on measured components
  const currentDirectionHints = useMemo(
    () => buildCurrentDirectionHints(state.components, state.selection, hoveredComponentName),
    [state.components, state.selection, hoveredComponentName],
  );

  // Mutual couplers (LK_M) are pinless: their uid references to the two
  // coupled inductors are their only "wiring", so these guides stay visible
  // in the idle sheet, not just on hover.
  const mutualCouplingGuides = useMemo(
    () => buildMutualCouplingGuides(state.components, state.selection, hoveredComponentName),
    [state.components, state.selection, hoveredComponentName],
  );

  // First terminal position per net label — used to aim voltmeter
  // measurement guides at the nodes they measure.
  const netTerminalPoints = useMemo(
    () => buildNetTerminalPoints(state.components),
    [state.components],
  );

  // Keyboard modifiers for probing (Alt for component voltage)
  const [isAltDown, setIsAltDown] = useState(false);

  // 2-step Guided Voltage Probe state: anchor point (+) and net label
  const [probeFirstPoint, setProbeFirstPoint] = useState<{
    net: string;
    coord: Point;
  } | null>(null);

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Alt') setIsAltDown(true);
    };
    const handleKeyUp = (e: KeyboardEvent) => {
      if (e.key === 'Alt') setIsAltDown(false);
    };
    window.addEventListener('keydown', handleKeyDown);
    window.addEventListener('keyup', handleKeyUp);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
      window.removeEventListener('keyup', handleKeyUp);
    };
  }, []);

  const resolveControlComponentSignal = useCallback(
    (comp: EditorComponent): string | null => {
      if (isScopeComponent(comp)) return null;
      const outLbl = comp.outputLabels?.find((l) => l && l.trim() && l.trim() !== SENTINEL_UNSET);
      if (outLbl) return outLbl.trim();
      if (isGateDriver(comp)) {
        const inLbl = comp.inputLabels?.find((l) => l && l.trim() && l.trim() !== SENTINEL_UNSET);
        if (inLbl) return inLbl.trim();
      }
      const terms = terminalPositions(comp);
      const searchTerms = isGateDriver(comp) ? terms.input : terms.output;
      for (const pt of searchTerms) {
        const net = netAnalysis.terminalKeyToNet.get(`${pt.x},${pt.y}`);
        if (net?.label) return net.label;
      }
      return comp.name;
    },
    [netAnalysis],
  );

  const handleCrossProbeWire = useCallback(
    (wireIndex: number) => {
      const wire = state.wires.find((w) => w.index === wireIndex);
      const isControlWire = wire?.type === 'CONTROL';
      const net = netAnalysis.wireIndexToNet.get(wireIndex);
      let netLabel = net?.label;
      if (!netLabel) {
        const autoLabel = findNextAvailableNetLabel(state.wires, state.components);
        actions.labelWire?.(wireIndex, autoLabel);
        netLabel = autoLabel;
      }
      const sigName = isControlWire ? netLabel : `V(${netLabel})`;
      const targetGraph = isControlWire ? 3 : 1;
      if (activeScopeSignals.includes(sigName) && actions.removeSignalFromScope) {
        void actions.removeSignalFromScope(sigName);
        dispatch({ type: 'STATUS', status: `Removed ${sigName} from scope` });
      } else {
        void actions.addSignalToScope?.(sigName, targetGraph);
        ensureProbesVisible();
        dispatch({ type: 'STATUS', status: `Cross-probed ${sigName}` });
      }
    },
    [state.wires, state.components, netAnalysis, actions, activeScopeSignals, ensureProbesVisible, dispatch],
  );

  const handleCrossProbeComponent = useCallback(
    (comp: EditorComponent) => {
      let sigName: string | null = null;
      let targetGraph = 2;
      if (isCircuitPowerComponent(comp)) {
        sigName = `I(${comp.name})`;
        targetGraph = 2;
      } else if (comp.family === 'CONTROL') {
        sigName = resolveControlComponentSignal(comp);
        targetGraph = 3;
      }
      if (!sigName) return;
      if (activeScopeSignals.includes(sigName) && actions.removeSignalFromScope) {
        void actions.removeSignalFromScope(sigName);
        dispatch({ type: 'STATUS', status: `Removed ${sigName} from scope` });
      } else {
        void actions.addSignalToScope?.(sigName, targetGraph);
        ensureProbesVisible();
        dispatch({ type: 'STATUS', status: `Cross-probed ${sigName}` });
      }
    },
    [resolveControlComponentSignal, activeScopeSignals, actions, ensureProbesVisible, dispatch],
  );

  const handleProbeComponentClick = useCallback(
    (comp: EditorComponent, e: React.MouseEvent) => {
      if (isCircuitPowerComponent(comp)) {
        const useVolt = e.altKey || isAltDown;
        const sigName = useVolt ? `V(${comp.name})` : `I(${comp.name})`;
        const targetGraph = useVolt ? 1 : 2;
        actions.addSignalToScope?.(sigName, targetGraph);
        ensureProbesVisible();
        return;
      }
      if (comp.family === 'CONTROL') {
        const ctrlSig = resolveControlComponentSignal(comp);
        if (ctrlSig) {
          actions.addSignalToScope?.(ctrlSig, 3);
          ensureProbesVisible();
        }
      }
    },
    [isAltDown, actions, resolveControlComponentSignal, ensureProbesVisible],
  );

  const hoveredComponent = useMemo(
    () => (hoveredComponentName ? state.components.find((c) => c.name === hoveredComponentName) ?? null : null),
    [hoveredComponentName, state.components],
  );

  const probeTooltip = useMemo(() => {
    if (state.mode !== 'probing') return null;
    if (hoveredComponent) {
      if (isCircuitPowerComponent(hoveredComponent)) {
        const useVolt = isAltDown;
        return {
          text: useVolt ? `+ V(${hoveredComponent.name}) [Alt]` : `+ I(${hoveredComponent.name})`,
          color: useVolt ? '#38bdf8' : '#fb923c',
        };
      }
      if (hoveredComponent.family === 'CONTROL') {
        const ctrlSig = resolveControlComponentSignal(hoveredComponent);
        if (ctrlSig) {
          return {
            text: `+ ${ctrlSig} [Ctrl]`,
            color: '#4ade80',
          };
        }
      }
      return null;
    }
    if (activeNet) {
      const label = activeNet.label || 'auto';
      const firstWireIdx = activeNet.wireIndices.values().next().value;
      const firstWire = firstWireIdx !== undefined ? state.wires.find((w) => w.index === firstWireIdx) : undefined;
      const isCtrlNet = firstWire?.type === 'CONTROL';
      if (isCtrlNet) {
        return {
          text: `+ ${label} [Ctrl]`,
          color: '#4ade80',
        };
      }
      if (probeFirstPoint || state.probeRefNet) {
        const ref = probeFirstPoint?.net || state.probeRefNet!;
        if (ref === label) {
          return {
            text: `Measure V(${label}) referenced to GND (0)`,
            color: '#38bdf8',
          };
        }
        return {
          text: `Measure V(${ref}|${label}) [Diff]`,
          color: '#38bdf8',
        };
      }
      return {
        text: `+ V(+) at '${label}' (Click to pick V+)`,
        color: '#f87171',
      };
    }
    if (probeFirstPoint || state.probeRefNet) {
      const ref = probeFirstPoint?.net || state.probeRefNet!;
      return {
        text: `V(+) is '${ref}' — Click 2nd net for V(-), or press Enter for GND`,
        color: '#a78bfa',
      };
    }
    return {
      text: 'Probe Tool: Click wire for V, or component for I',
      color: '#38bdf8',
    };
  }, [state.mode, hoveredComponent, activeNet, isAltDown, probeFirstPoint, state.probeRefNet, state.wires, resolveControlComponentSignal]);

  // Voltmeter ➔ measured-node guides, shown on hover/selection instead of
  // the permanent badge text. Lines are coloured by polarity: red for the
  // positive node, brown for the negative node.
  const voltmeterGuides = useMemo(
    () =>
      buildVoltmeterGuides(
        state.components,
        state.selection,
        hoveredComponentName,
        netTerminalPoints,
      ),
    [state.components, state.selection, hoveredComponentName, netTerminalPoints],
  );

  // Emitted meter signal → the meter that emits it (for tracing scope channels
  // back to their measurement point)
  const signalEmitters = useMemo(
    () => buildSignalEmitters(state.components),
    [state.components],
  );

  // Emitted meter signal → human-readable measurement description, so scope
  // channel pills show WHAT is measured ("V(out)", "I(L.1)"), not just the
  // raw signal name. Nets that only exist on LK terminals are node voltages.
  const signalDescriptions = useMemo(
    () => buildSignalDescriptions(state.components),
    [state.components],
  );

  // Net label → all grid points of the wires carrying that net, so guides can
  // aim at the nearest point of the actual rail instead of an arbitrary pin
  // at the far end of the circuit.
  const netWirePoints = useMemo(
    () => buildNetWirePoints(state.wires),
    [state.wires],
  );

  // Scope ➔ measurement-point guides, shown on hover/selection, decided per
  // input pin: pins with a real wire show the connection already; unwired
  // pins bound by net name (bare power net, or a meter's emitted signal)
  // get a dashed line to the point they measure — aiming at the nearest
  // point of that net's wiring. Each line keeps its channel's trace color
  // and a label at the target so the fan of lines stays attributable.
  const scopeGuides = useMemo(
    () =>
      buildScopeGuides({
        components: state.components,
        wires: state.wires,
        selection: state.selection,
        hoveredComponentName,
        netTerminalPoints,
        netWirePoints,
        signalEmitters,
        signalDescriptions,
      }),
    [
      state.components,
      state.wires,
      state.selection,
      hoveredComponentName,
      netTerminalPoints,
      netWirePoints,
      signalEmitters,
      signalDescriptions,
    ],
  );

  // Pre-computed, deduplicated terminal net labels across all circuit components
  const terminalLabelItems = useMemo(
    () =>
      buildTerminalLabelItems(
        state.components,
        state.wires,
        signalDescriptions,
        netTerminalPoints,
      ),
    [state.components, state.wires, signalDescriptions, netTerminalPoints],
  );

  // Active oscilloscope probes for schematic visual overlay
  const activeProbes = useMemo<ActiveProbeItem[]>(() => {
    const list: ActiveProbeItem[] = [];

    const registers = state.graphRegisters || [];
    if (registers.length === 0) return list;

    // Use primary register signals
    const reg = registers[0];
    const signals = reg.signals || [];
    const signalGraphs = reg.signalGraphs || {};

    signals.forEach((sig, sIdx) => {
      const color = channelColorByIndex(sIdx);
      const graph = signalGraphs[sig] || 1;

      // 1. Differential Voltage: V(netA|netB)
      const diffMatch = /^V\(([^|]+)\|([^)]+)\)$/.exec(sig);
      if (diffMatch) {
        const netA = diffMatch[1].trim();
        const netB = diffMatch[2].trim();
        const ptA = netTerminalPoints.get(netA) || netWirePoints.get(netA)?.[0];
        const ptB = netTerminalPoints.get(netB) || netWirePoints.get(netB)?.[0];
        if (ptA) {
          list.push({
            key: `probe-diff-${sig}-${sIdx}`,
            rawSignal: sig,
            color,
            type: 'voltage-diff',
            graph,
            coord: ptA,
            refCoord: ptB,
            netName: netA,
            refNetName: netB,
          });
        }
        return;
      }

      // 2. Single-ended Voltage: V(net) or V(comp)
      const voltMatch = /^V\(([^)]+)\)$/.exec(sig);
      if (voltMatch) {
        const inner = voltMatch[1].trim();
        const comp = state.components.find((c) => c.name === inner);
        if (comp) {
          list.push({
            key: `probe-vcomp-${sig}-${sIdx}`,
            rawSignal: sig,
            color,
            type: 'voltage-single',
            graph,
            coord: { x: comp.position[0], y: comp.position[1] },
            compName: comp.name,
          });
        } else {
          const pt = netTerminalPoints.get(inner) || netWirePoints.get(inner)?.[0];
          if (pt) {
            list.push({
              key: `probe-vnet-${sig}-${sIdx}`,
              rawSignal: sig,
              color,
              type: 'voltage-single',
              graph,
              coord: pt,
              netName: inner,
            });
          }
        }
        return;
      }

      // 3. Current: I(comp)
      const currMatch = /^I\(([^)]+)\)$/.exec(sig);
      if (currMatch) {
        const cName = currMatch[1].trim();
        const comp = state.components.find((c) => c.name === cName);
        if (comp) {
          list.push({
            key: `probe-curr-${sig}-${sIdx}`,
            rawSignal: sig,
            color,
            type: 'current',
            graph,
            coord: { x: comp.position[0], y: comp.position[1] },
            compName: cName,
          });
        }
        return;
      }

      // 4. Control signal
      const pt = netTerminalPoints.get(sig) || netWirePoints.get(sig)?.[0];
      if (pt) {
        list.push({
          key: `probe-ctrl-${sig}-${sIdx}`,
          rawSignal: sig,
          color,
          type: 'control',
          graph,
          coord: pt,
          netName: sig,
        });
      }
    });

    return list;
  }, [state.graphRegisters, netTerminalPoints, netWirePoints, state.components]);

  // Collision-free layout coordinates and leader lines for schematic probe badges
  const positionedProbes = useMemo(
    () => layoutProbeBadges(activeProbes, dpix),
    [activeProbes, dpix],
  );

  // Wire segment and endpoint drag state
  const [wireDrag, setWireDrag] = useState<{
    wireIndex: number;
    segmentIndex?: number;
    endpointIndex?: 0 | 1;
    originalCorners: number[][];
    startGrid: Point;
    currentDensePoints?: number[][];
  } | null>(null);

  // Context menu state
  const [contextMenu, setContextMenu] = useState<{
    x: number;
    y: number;
    target: ContextMenuTarget;
  } | null>(null);

  // Inline wire label editing state (double-click wire to name)
  const [editingWireIndex, setEditingWireIndex] = useState<number | null>(null);
  const [editingWireText, setEditingWireText] = useState('');

  // Track spacebar for pan and Enter for probe GND completion
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (
        e.code === 'Space' &&
        !(e.target instanceof HTMLInputElement) &&
        !(e.target instanceof HTMLTextAreaElement)
      ) {
        setIsSpacePressed(true);
      }
      if (state.mode === 'probing' && (e.key === 'Enter' || e.code === 'Enter') && probeFirstPoint) {
        actions.addSignalToScope?.(`V(${probeFirstPoint.net})`, 1);
        setProbeFirstPoint(null);
        actions.setProbeRefNet?.(null);
      }
    };
    const handleKeyUp = (e: KeyboardEvent) => {
      if (e.code === 'Space') {
        setIsSpacePressed(false);
        setIsPanning(false);
      }
    };
    const handleGlobalMouseUp = () => {
      setIsPanning(false);
    };
    window.addEventListener('keydown', handleKeyDown);
    window.addEventListener('keyup', handleKeyUp);
    window.addEventListener('mouseup', handleGlobalMouseUp);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
      window.removeEventListener('keyup', handleKeyUp);
      window.removeEventListener('mouseup', handleGlobalMouseUp);
    };
  }, []);

  // Note resize drag state (Microsoft Word style 8-point resizing)
  const [noteResize, setNoteResize] = useState<NoteResizeState | null>(null);

  const clientToGrid = useCallback(
    (clientX: number, clientY: number): Point => {
      if (!svgRef.current) return { x: 0, y: 0 };
      const rect = svgRef.current.getBoundingClientRect();
      const x = (clientX - rect.left) / zoom;
      const y = (clientY - rect.top) / zoom;
      return {
        x: Math.round(x / dpix),
        y: Math.round(y / dpix),
      };
    },
    [dpix, zoom],
  );

  const toGrid = useCallback(
    (e: ReactMouseEvent): Point => clientToGrid(e.clientX, e.clientY),
    [clientToGrid],
  );

  const startNoteResize = useCallback(
    (e: ReactMouseEvent, comp: EditorComponent, handle: NoteResizeHandle) => {
      if (e.button !== 0) return;
      e.stopPropagation();
      e.preventDefault();

      const p = clientToGrid(e.clientX, e.clientY);
      const startW = Number(comp.parameters?.width) || 26;
      const startH = Number(comp.parameters?.height) || 14;

      if (!state.selection.includes(comp.name)) {
        dispatch({ type: 'SELECT', name: comp.name, additive: false });
      }

      setNoteResize({
        name: comp.name,
        handle,
        startMouseGrid: p,
        startPos: [comp.position[0], comp.position[1]],
        startWidth: startW,
        startHeight: startH,
        currentPos: [comp.position[0], comp.position[1]],
        currentWidth: startW,
        currentHeight: startH,
      });
    },
    [clientToGrid, state.selection, dispatch],
  );

  const handleProbeWireClick = useCallback(
    (wireIndex: number, e: React.MouseEvent) => {
      const wire = state.wires.find((w) => w.index === wireIndex);
      const isControlWire = wire?.type === 'CONTROL';
      const net = netAnalysis.wireIndexToNet.get(wireIndex);
      let netLabel = net?.label;

      if (!netLabel) {
        const autoLabel = findNextAvailableNetLabel(state.wires, state.components);
        actions.labelWire?.(wireIndex, autoLabel);
        netLabel = autoLabel;
      }

      if (isControlWire) {
        actions.addSignalToScope?.(netLabel, 3);
        ensureProbesVisible();
        setProbeFirstPoint(null);
        return;
      }

      const clickGrid = toGrid(e);

      // Step 2 of Voltage Probe: 2nd point clicked!
      if (probeFirstPoint || state.probeRefNet) {
        const ref = probeFirstPoint?.net || state.probeRefNet!;
        if (ref === netLabel) {
          actions.addSignalToScope?.(`V(${netLabel})`, 1);
        } else {
          actions.addSignalToScope?.(`V(${ref}|${netLabel})`, 1);
        }
        ensureProbesVisible();
        setProbeFirstPoint(null);
        actions.setProbeRefNet?.(null);
        return;
      }

      // Step 1 of Voltage Probe: first point clicked (+)
      setProbeFirstPoint({
        net: netLabel,
        coord: clickGrid,
      });
      actions.setProbeRefNet?.(netLabel);
    },
    [netAnalysis, state.wires, state.components, probeFirstPoint, state.probeRefNet, actions, toGrid, ensureProbesVisible],
  );

  const updateNoteResize = useCallback(
    (clientX: number, clientY: number) => {
      setNoteResize((prev) => {
        if (!prev) return null;
        const p = clientToGrid(clientX, clientY);
        const dx = p.x - prev.startMouseGrid.x;
        const dy = p.y - prev.startMouseGrid.y;

        const MIN_W = 8;
        const MIN_H = 4;
        const MAX_W = 100;
        const MAX_H = 80;

        const startX = prev.startPos[0];
        const startY = prev.startPos[1];
        const startW = prev.startWidth;
        const startH = prev.startHeight;

        let newX = startX;
        let newY = startY;
        let newW = startW;
        let newH = startH;

        const rightPinned = startX + startW;
        const bottomPinned = startY + startH;

        switch (prev.handle) {
          case 'e':
            newW = Math.max(MIN_W, Math.min(MAX_W, startW + dx));
            break;
          case 'se':
            newW = Math.max(MIN_W, Math.min(MAX_W, startW + dx));
            newH = Math.max(MIN_H, Math.min(MAX_H, startH + dy));
            break;
          case 's':
            newH = Math.max(MIN_H, Math.min(MAX_H, startH + dy));
            break;
          case 'sw': {
            const candX = startX + dx;
            const minAllowedX = Math.max(0, rightPinned - MAX_W);
            const maxAllowedX = rightPinned - MIN_W;
            newX = Math.max(minAllowedX, Math.min(maxAllowedX, candX));
            newW = rightPinned - newX;
            newH = Math.max(MIN_H, Math.min(MAX_H, startH + dy));
            break;
          }
          case 'w': {
            const candX = startX + dx;
            const minAllowedX = Math.max(0, rightPinned - MAX_W);
            const maxAllowedX = rightPinned - MIN_W;
            newX = Math.max(minAllowedX, Math.min(maxAllowedX, candX));
            newW = rightPinned - newX;
            break;
          }
          case 'nw': {
            const candX = startX + dx;
            const minAllowedX = Math.max(0, rightPinned - MAX_W);
            const maxAllowedX = rightPinned - MIN_W;
            newX = Math.max(minAllowedX, Math.min(maxAllowedX, candX));
            newW = rightPinned - newX;

            const candY = startY + dy;
            const minAllowedY = Math.max(0, bottomPinned - MAX_H);
            const maxAllowedY = bottomPinned - MIN_H;
            newY = Math.max(minAllowedY, Math.min(maxAllowedY, candY));
            newH = bottomPinned - newY;
            break;
          }
          case 'n': {
            const candY = startY + dy;
            const minAllowedY = Math.max(0, bottomPinned - MAX_H);
            const maxAllowedY = bottomPinned - MIN_H;
            newY = Math.max(minAllowedY, Math.min(maxAllowedY, candY));
            newH = bottomPinned - newY;
            break;
          }
          case 'ne': {
            newW = Math.max(MIN_W, Math.min(MAX_W, startW + dx));
            const candY = startY + dy;
            const minAllowedY = Math.max(0, bottomPinned - MAX_H);
            const maxAllowedY = bottomPinned - MIN_H;
            newY = Math.max(minAllowedY, Math.min(maxAllowedY, candY));
            newH = bottomPinned - newY;
            break;
          }
        }

        if (
          prev.currentWidth === newW &&
          prev.currentHeight === newH &&
          prev.currentPos[0] === newX &&
          prev.currentPos[1] === newY
        ) {
          return prev;
        }
        return {
          ...prev,
          currentPos: [newX, newY],
          currentWidth: newW,
          currentHeight: newH,
        };
      });
    },
    [clientToGrid],
  );

  const commitNoteResize = useCallback(() => {
    setNoteResize((prev) => {
      if (!prev) return null;
      const changed =
        prev.currentWidth !== prev.startWidth ||
        prev.currentHeight !== prev.startHeight ||
        prev.currentPos[0] !== prev.startPos[0] ||
        prev.currentPos[1] !== prev.startPos[1];

      if (changed) {
        actions.resizeComponent?.(
          prev.name,
          prev.currentWidth,
          prev.currentHeight,
          prev.currentPos[0],
          prev.currentPos[1],
        );
      }
      return null;
    });
  }, [actions]);

  useEffect(() => {
    if (!noteResize) return;

    const originalCursor = document.body.style.cursor;
    document.body.style.cursor = getResizeCursor(noteResize.handle);

    const handleWindowMouseMove = (e: MouseEvent) => {
      updateNoteResize(e.clientX, e.clientY);
    };

    const handleWindowMouseUp = () => {
      commitNoteResize();
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setNoteResize(null);
      }
    };

    window.addEventListener('mousemove', handleWindowMouseMove);
    window.addEventListener('mouseup', handleWindowMouseUp);
    window.addEventListener('keydown', handleKeyDown);

    return () => {
      document.body.style.cursor = originalCursor;
      window.removeEventListener('mousemove', handleWindowMouseMove);
      window.removeEventListener('mouseup', handleWindowMouseUp);
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [noteResize, updateNoteResize, commitNoteResize]);

  const snappedToTerminal = (point: Point): Point => {
    const near = terminalNear(state.components, point);
    return near ? near.point : point;
  };

  // Find wire junction connection dots:
  // - nodes where 3 or more wire points coincide (drawn junctions), and
  // - endpoint taps: a wire end lying on another wire's interior. Those are
  //   electrically junctions too, and after a move they are the only visible
  //   hint that two wires touch at all.
  const junctionDots = useMemo(() => {
    const pointCounts = new Map<string, { pt: Point; count: number }>();
    for (const wire of state.wires) {
      for (const p of wire.points) {
        const key = `${p[0]},${p[1]}`;
        const existing = pointCounts.get(key);
        if (existing) {
          existing.count += 1;
        } else {
          pointCounts.set(key, { pt: { x: p[0], y: p[1] }, count: 1 });
        }
      }
    }
    const dots: Point[] = [];
    const seen = new Set<string>();
    const addDot = (pt: Point) => {
      const key = `${pt.x},${pt.y}`;
      if (!seen.has(key)) {
        seen.add(key);
        dots.push(pt);
      }
    };
    for (const entry of pointCounts.values()) {
      if (entry.count >= 3) {
        addDot(entry.pt);
      }
    }
    // Endpoint-on-interior taps (endpoint-on-endpoint is a plain butt joint)
    const interiors = state.wires.map((w) => {
      const cells = denseCellsOf(w.points);
      if (w.points.length >= 2) {
        for (const end of [w.points[0], w.points[w.points.length - 1]]) {
          cells.delete(`${end[0]},${end[1]}`);
        }
      }
      return cells;
    });
    state.wires.forEach((w, i) => {
      if (!w.points || w.points.length < 2) return;
      for (const end of [w.points[0], w.points[w.points.length - 1]]) {
        const key = `${end[0]},${end[1]}`;
        if (interiors.some((cells, j) => j !== i && cells.has(key))) {
          addDot({ x: end[0], y: end[1] });
        }
      }
    });
    return dots;
  }, [state.wires]);

  // Set of terminal coordinates "x,y" that are connected (LTspice-style):
  // A terminal is connected if a wire touches it or another component's terminal is coincident.
  const connectedTerminalKeys = useMemo(() => {
    const keys = new Set<string>();
    // 1. All wire raster points
    for (const wire of state.wires) {
      if (!wire.points || wire.points.length === 0) continue;
      for (const p of wire.points) {
        keys.add(`${p[0]},${p[1]}`);
      }
    }
    // 2. Coincident component terminals (pin-to-pin abutment)
    const pinCounts = new Map<string, number>();
    for (const comp of state.components) {
      const terms = terminalPositions(comp);
      for (const t of [...terms.input, ...terms.output]) {
        const k = `${t.x},${t.y}`;
        pinCounts.set(k, (pinCounts.get(k) || 0) + 1);
      }
    }
    for (const [k, count] of pinCounts.entries()) {
      if (count > 1) {
        keys.add(k);
      }
    }
    return keys;
  }, [state.wires, state.components]);

  // Free (open-circuit) wire endpoints that touch neither a terminal nor any other wire.
  const danglingEndpoints = useMemo(() => {
    const terminalKeys = new Set<string>();
    for (const comp of state.components) {
      const terms = terminalPositions(comp);
      for (const t of [...terms.input, ...terms.output]) {
        terminalKeys.add(`${t.x},${t.y}`);
      }
    }

    const wireCells = state.wires.map((w) => denseCellsOf(w.points || []));
    const dangling: Point[] = [];
    const seen = new Set<string>();

    state.wires.forEach((w, i) => {
      if (!w.points || w.points.length < 2) return;
      const ends = [w.points[0], w.points[w.points.length - 1]];
      ends.forEach((end) => {
        const key = `${end[0]},${end[1]}`;
        if (terminalKeys.has(key)) return;
        const touchesOther = wireCells.some((cells, j) => j !== i && cells.has(key));
        if (!touchesOther && !seen.has(key)) {
          seen.add(key);
          dangling.push({ x: end[0], y: end[1] });
        }
      });
    });

    return dangling;
  }, [state.wires, state.components]);

  // CAD Scrollbar metrics (track sizes, thumb sizes, positions)
  const scrollMetrics = useMemo(() => {
    const SCROLLBAR_SIZE = 14;
    const STEPPER_SIZE = 14;
    const MIN_THUMB_SIZE = 28;

    const trackWidth = Math.max(20, viewportSize.width - SCROLLBAR_SIZE - 2 * STEPPER_SIZE);
    const trackHeight = Math.max(20, viewportSize.height - SCROLLBAR_SIZE - 2 * STEPPER_SIZE);

    const contentPixelWidth = Math.max(1, (contentBounds.maxGridX - contentBounds.minGridX) * dpix * zoom);
    const contentPixelHeight = Math.max(1, (contentBounds.maxGridY - contentBounds.minGridY) * dpix * zoom);

    const upperPanX = -contentBounds.minGridX * dpix * zoom + 40;
    const lowerPanX = Math.min(upperPanX, viewportSize.width - 40 - contentBounds.maxGridX * dpix * zoom);
    const spanX = Math.max(1, upperPanX - lowerPanX);

    const upperPanY = -contentBounds.minGridY * dpix * zoom + 40;
    const lowerPanY = Math.min(upperPanY, viewportSize.height - 40 - contentBounds.maxGridY * dpix * zoom);
    const spanY = Math.max(1, upperPanY - lowerPanY);

    const ratioX = Math.max(0, Math.min(1, (upperPanX - pan.x) / spanX));
    const ratioY = Math.max(0, Math.min(1, (upperPanY - pan.y) / spanY));

    const visibleFractionX = Math.min(1, viewportSize.width / Math.max(viewportSize.width, contentPixelWidth));
    const visibleFractionY = Math.min(1, viewportSize.height / Math.max(viewportSize.height, contentPixelHeight));

    const thumbWidth = Math.max(MIN_THUMB_SIZE, Math.min(trackWidth, visibleFractionX * trackWidth));
    const thumbHeight = Math.max(MIN_THUMB_SIZE, Math.min(trackHeight, visibleFractionY * trackHeight));

    const thumbLeft = ratioX * (trackWidth - thumbWidth);
    const thumbTop = ratioY * (trackHeight - thumbHeight);

    return {
      trackWidth,
      trackHeight,
      upperPanX,
      lowerPanX,
      spanX,
      upperPanY,
      lowerPanY,
      spanY,
      thumbWidth,
      thumbHeight,
      thumbLeft,
      thumbTop,
    };
  }, [contentBounds, dpix, zoom, pan.x, pan.y, viewportSize.width, viewportSize.height]);

  // Window drag listener for CAD scrollbar thumbs
  useEffect(() => {
    if (!scrollDrag) return;

    const handleWindowMouseMove = (e: MouseEvent) => {
      if (scrollDrag.axis === 'x') {
        const deltaClient = e.clientX - scrollDrag.startMouse;
        const availableTrack = scrollMetrics.trackWidth - scrollMetrics.thumbWidth;
        if (availableTrack > 0) {
          const deltaRatio = deltaClient / availableTrack;
          const newPanX = scrollDrag.startPan - deltaRatio * scrollMetrics.spanX;
          setPan((prev) => ({ ...prev, x: Math.round(newPanX) }));
        }
      } else {
        const deltaClient = e.clientY - scrollDrag.startMouse;
        const availableTrack = scrollMetrics.trackHeight - scrollMetrics.thumbHeight;
        if (availableTrack > 0) {
          const deltaRatio = deltaClient / availableTrack;
          const newPanY = scrollDrag.startPan - deltaRatio * scrollMetrics.spanY;
          setPan((prev) => ({ ...prev, y: Math.round(newPanY) }));
        }
      }
    };

    const handleWindowMouseUp = () => {
      setScrollDrag(null);
    };

    window.addEventListener('mousemove', handleWindowMouseMove);
    window.addEventListener('mouseup', handleWindowMouseUp);
    return () => {
      window.removeEventListener('mousemove', handleWindowMouseMove);
      window.removeEventListener('mouseup', handleWindowMouseUp);
    };
  }, [scrollDrag, scrollMetrics]);

  const handleHTrackClick = (e: ReactMouseEvent<HTMLDivElement>) => {
    if ((e.target as HTMLElement).classList.contains('scrollbar-thumb')) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const clickX = e.clientX - rect.left;
    const availableTrack = scrollMetrics.trackWidth - scrollMetrics.thumbWidth;
    if (availableTrack <= 0) return;
    const targetThumbLeft = Math.max(0, Math.min(availableTrack, clickX - scrollMetrics.thumbWidth / 2));
    const targetRatio = targetThumbLeft / availableTrack;
    setPan((prev) => ({
      ...prev,
      x: Math.round(scrollMetrics.upperPanX - targetRatio * scrollMetrics.spanX),
    }));
  };

  const handleVTrackClick = (e: ReactMouseEvent<HTMLDivElement>) => {
    if ((e.target as HTMLElement).classList.contains('scrollbar-thumb')) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const clickY = e.clientY - rect.top;
    const availableTrack = scrollMetrics.trackHeight - scrollMetrics.thumbHeight;
    if (availableTrack <= 0) return;
    const targetThumbTop = Math.max(0, Math.min(availableTrack, clickY - scrollMetrics.thumbHeight / 2));
    const targetRatio = targetThumbTop / availableTrack;
    setPan((prev) => ({
      ...prev,
      y: Math.round(scrollMetrics.upperPanY - targetRatio * scrollMetrics.spanY),
    }));
  };

  const handleWheel = (e: ReactWheelEvent) => {
    if (e.ctrlKey || e.metaKey) {
      e.preventDefault();
      const zoomFactor = e.deltaY < 0 ? 1.15 : 0.87;
      setZoom((prev) => Math.max(0.3, Math.min(3.0, prev * zoomFactor)));
    } else {
      // Mouse wheel / trackpad scrolling: pan the canvas
      e.preventDefault();
      const dx = e.shiftKey ? e.deltaY : e.deltaX;
      const dy = e.shiftKey ? 0 : e.deltaY;
      setPan((prev) => ({
        x: Math.round(prev.x - dx),
        y: Math.round(prev.y - dy),
      }));
    }
  };

  /**
   * Classic drop (mouseReleaseSelectedGroup): persist the dragged positions.
   */
  const commitDrag = () => {
    const drag = state.drag;
    if (!drag) return;
    // Same body-on-body guard as placement: dropping a moved component on top
    // of another one would silently short pins, so the move bounces back.
    const staticComponents = state.components.filter((c) => !drag.origins[c.name]);
    const conflicts = Object.keys(drag.origins).filter((name) => {
      const comp = state.components.find((c) => c.name === name);
      return comp ? findPlacementConflict(comp, staticComponents) !== null : false;
    });
    if (conflicts.length > 0) {
      dispatch({ type: 'CANCEL' }); // dragging mode: restores origins and original wires
      dispatch({
        type: 'STATUS',
        status: `⚠️ Move blocked — ${conflicts.join(', ')} would sit on top of another component`,
      });
      return;
    }
    const moves = Object.entries(drag.origins)
      .map(([name]) => {
        const comp = state.components.find((c) => c.name === name)!;
        return { name, x: comp.position[0], y: comp.position[1] };
      })
      .filter((m) => m.x !== drag.origins[m.name].x || m.y !== drag.origins[m.name].y);
    const wirePatches = (drag.draggedWires || [])
      .map((dw) => {
        const wire = state.wires.find((w) => w.index === dw.wireIndex);
        return wire ? { index: wire.index, points: wire.points } : null;
      })
      .filter((wp): wp is { index: number; points: number[][] } => wp !== null);

    // Residual geometry defects (e.g. a terminal the user dropped onto a wire)
    // become a sticky status warning instead of failing the move.
    const geometryWarnings = findWireGeometryWarnings(state.components, state.wires);
    const postStatus =
      geometryWarnings.length > 0
        ? `⚠️ ${geometryWarnings[0]}${geometryWarnings.length > 1 ? ` (+${geometryWarnings.length - 1} more)` : ''}`
        : undefined;

    dispatch({ type: 'DRAG_END' });
    if (moves.length) {
      actions.commitMove(moves, wirePatches, postStatus);
    }
  };

  const handleMouseDown = (e: ReactMouseEvent) => {
    // Close context menu if open
    if (contextMenu) setContextMenu(null);
    if (noteResize) return;

    // Middle-click pan OR Spacebar + Left-click pan
    if (e.button === 1 || (e.button === 0 && isSpacePressed)) {
      e.preventDefault();
      setIsPanning(true);
      setPanStart({ x: e.clientX - pan.x, y: e.clientY - pan.y });
      return;
    }

    if (e.button !== 0) return;
    const p = toGrid(e);

    switch (state.mode) {
      case 'placing':
        if (state.ghost) {
          actions.placeGhost(p.x, p.y, state.ghost.orientation);
        }
        return;
      case 'wiring':
        if (!state.wireDraft) {
          const snapped = snappedToTerminal(p);
          const near = terminalNear(state.components, p);
          let family = 'LK';
          if (near) {
            const comp = state.components.find((c) => c.name === near.component);
            if (comp) {
              family = comp.family;
            }
          }
          dispatch({ type: 'WIRE_START', x: snapped.x, y: snapped.y, family });
        } else {
          const end = snappedToTerminal(p);
          const route = routeAvoidingObstacles(
            state.wireDraft.start, end,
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
        break;
      case 'dragging':
        // classic behavior: a press while a grabbed group follows the cursor drops it
        commitDrag();
        dispatch({ type: 'CLEAR_SELECTION' });
        return;
      default:
        dispatch({ type: 'RUBBER_START', x: p.x, y: p.y });
        if (!e.shiftKey) {
          dispatch({ type: 'CLEAR_SELECTION' });
        }
        break;
    }
  };

  const handleMouseMove = (e: ReactMouseEvent) => {
    if (isPanning) {
      setPan({
        x: e.clientX - panStart.x,
        y: e.clientY - panStart.y,
      });
      return;
    }

    const p = toGrid(e);
    setCursorCoord(p);

    if (noteResize) {
      updateNoteResize(e.clientX, e.clientY);
      return;
    }

    // Update snap indicator while preserving rich pin hover callout metadata
    const near = terminalNear(state.components, p);
    setHoveredTerminal((cur) => {
      if (!near) return null;
      if (cur && cur.x === near.point.x && cur.y === near.point.y) return cur;
      return near.point;
    });

    if (wireDrag) {
      const dx = p.x - wireDrag.startGrid.x;
      const dy = p.y - wireDrag.startGrid.y;
      let newCorners: number[][];
      if (wireDrag.segmentIndex !== undefined) {
        newCorners = translateWireSegment(wireDrag.originalCorners, wireDrag.segmentIndex, { dx, dy });
      } else if (wireDrag.endpointIndex !== undefined) {
        const ep = wireDrag.endpointIndex;
        const target = snappedToTerminal(p);
        newCorners = wireDrag.originalCorners.map((pt) => [...pt]);
        if (ep === 0) {
          newCorners[0] = [target.x, target.y];
          if (newCorners.length > 2) {
            if (newCorners[1][1] === wireDrag.originalCorners[0][1]) {
              newCorners[1][1] = target.y;
            } else {
              newCorners[1][0] = target.x;
            }
          }
        } else {
          const lastIdx = newCorners.length - 1;
          newCorners[lastIdx] = [target.x, target.y];
          if (newCorners.length > 2) {
            if (newCorners[lastIdx - 1][1] === wireDrag.originalCorners[lastIdx][1]) {
              newCorners[lastIdx - 1][1] = target.y;
            } else {
              newCorners[lastIdx - 1][0] = target.x;
            }
          }
        }
        newCorners = simplifyCorners(newCorners);
      } else {
        newCorners = wireDrag.originalCorners;
      }
      const dense = densePoints(newCorners.map(([x, y]) => ({ x, y }))).map((pt) => [pt.x, pt.y]);
      setWireDrag((prev) => (prev ? { ...prev, currentDensePoints: dense } : null));
      dispatch({ type: 'WIRE_POINTS_UPDATE', index: wireDrag.wireIndex, points: dense });
      return;
    }

    switch (state.mode) {
      case 'placing':
        dispatch({ type: 'GHOST_MOVE', x: p.x, y: p.y });
        break;
      case 'wiring':
        if (state.wireDraft) {
          dispatch({ type: 'WIRE_CURSOR', ...snappedToTerminal(p) });
        }
        break;
      case 'rubber':
        dispatch({ type: 'RUBBER_MOVE', x: p.x, y: p.y });
        break;
      case 'dragging':
        dispatch({ type: 'DRAG_MOVE', x: p.x, y: p.y });
        break;
    }
  };

  const handleMouseUp = () => {
    if (noteResize) {
      commitNoteResize();
      return;
    }

    if (isPanning) {
      setIsPanning(false);
      return;
    }

    if (wireDrag) {
      if (wireDrag.currentDensePoints) {
        actions.patchWirePoints?.(wireDrag.wireIndex, wireDrag.currentDensePoints);
      }
      setWireDrag(null);
      return;
    }

    if (state.mode === 'placing') {
      // release after a press that started outside the sheet (palette drag)
      if (state.ghost) {
        actions.placeGhost(state.ghost.x, state.ghost.y, state.ghost.orientation);
      }
      return;
    }

    if (state.mode === 'rubber') {
      dispatch({ type: 'RUBBER_END' });
    } else if (state.mode === 'dragging') {
      // Dragging ends immediately when mouse button is released
      commitDrag();
    }
  };

  const handleContextMenu = (e: ReactMouseEvent) => {
    e.preventDefault();
    if (state.mode === 'placing') {
      dispatch({ type: 'GHOST_ROTATE' });
      return;
    }
    if (state.mode === 'wiring') {
      if (state.wireDraft) {
        dispatch({ type: 'WIRE_DRAFT_ABORT' });
      } else {
        actions.toggleWireMode?.();
      }
      return;
    }

    const p = toGrid(e);
    setContextMenu({
      x: e.clientX,
      y: e.clientY,
      target: {
        type: 'canvas',
        gridX: p.x,
        gridY: p.y,
      },
    });
  };

  const handleDragOver = (e: ReactDragEvent) => {
    e.preventDefault();
    e.dataTransfer.dropEffect = 'copy';
  };

  const handleDrop = (e: ReactDragEvent) => {
    e.preventDefault();
    try {
      const data = JSON.parse(e.dataTransfer.getData('text/plain'));
      if (data && data.type !== undefined) {
        const p = toGrid(e as unknown as ReactMouseEvent);
        actions.placeGhost(p.x, p.y, Orientation.NORTH_SOUTH, data.type, data.family || 'LK');
      }
    } catch (err) {
      console.debug('Ignoring non-component drop payload:', err);
    }
  };

  const handleZoomIn = () => setZoom((prev) => Math.min(CANVAS_METRICS.MAX_ZOOM, prev * CANVAS_METRICS.ZOOM_STEP_FACTOR));
  const handleZoomOut = () => setZoom((prev) => Math.max(CANVAS_METRICS.MIN_ZOOM, prev / CANVAS_METRICS.ZOOM_STEP_FACTOR));
  const handleZoomReset = () => {
    setZoom(1.0);
    setPan({ x: 0, y: 0 });
  };
  const handleZoomFit = () => {
    if (!containerRef.current) return;
    const container = containerRef.current.getBoundingClientRect();
    const width = container.width > 0 ? container.width : viewportSize.width;
    const height = container.height > 0 ? container.height : viewportSize.height;

    const cWidthPx = Math.max(200, (contentBounds.maxGridX - contentBounds.minGridX) * dpix);
    const cHeightPx = Math.max(150, (contentBounds.maxGridY - contentBounds.minGridY) * dpix);
    const availW = Math.max(100, width - 60);
    const availH = Math.max(100, height - 60);
    const fitZoom = Math.max(0.4, Math.min(2.0, Math.min(availW / cWidthPx, availH / cHeightPx)));

    // Center the content in the viewport:
    const contentCenterXPx = (contentBounds.minGridX + (contentBounds.maxGridX - contentBounds.minGridX) / 2) * dpix * fitZoom;
    const contentCenterYPx = (contentBounds.minGridY + (contentBounds.maxGridY - contentBounds.minGridY) / 2) * dpix * fitZoom;
    const targetPanX = (width / 2) - contentCenterXPx;
    const targetPanY = (height / 2) - contentCenterYPx;

    setZoom(fitZoom);
    setPan({ x: Math.round(targetPanX), y: Math.round(targetPanY) });
  };

  const selectedWireObj = useMemo(() => {
    if (state.selectedWire === null) return null;
    return state.wires.find((w) => w.index === state.selectedWire) || null;
  }, [state.selectedWire, state.wires]);

  const pillCoord = useMemo(() => {
    if (!selectedWireObj || !selectedWireObj.points || selectedWireObj.points.length === 0) return null;
    const corners = simplifyCorners(selectedWireObj.points);
    if (corners.length === 0) return null;
    const midCorner = corners[Math.floor(corners.length / 2)];
    return { x: midCorner[0], y: midCorner[1] };
  }, [selectedWireObj]);

  const wireDraftPoints = state.wireDraft
    ? routeAvoidingObstacles(
          state.wireDraft.start, state.wireDraft.cursor,
          routingBlockedCells(state.components),
          state.wireDraft.preferHorizontal)
        .map((p) => `${p.x * dpix},${p.y * dpix}`)
        .join(' ')
    : null;

  return (
    <div
      className={`sheet-scroll ${isSpacePressed ? 'space-grab' : ''} ${isPanning ? 'panning' : ''} ${state.mode === 'wiring' ? 'mode-wiring' : ''} ${state.mode === 'probing' ? 'mode-probing' : ''}`}
      ref={containerRef}
      onWheel={handleWheel}
      onDragOver={handleDragOver}
      onDrop={handleDrop}
      onMouseLeave={() => setCursorCoord(null)}
    >
      {/* Active Wire Mode Floating Banner */}
      {state.mode === 'wiring' && (
        <div className="canvas-wire-mode-banner">
          <span className="banner-icon">⚡</span>
          <span className="banner-text">
            {state.wireDraft ? 'Drafting Wire — Click destination terminal or wire' : 'Wire Tool Active — Click terminal to start wire'}
          </span>
          <button
            type="button"
            className="banner-exit-btn"
            onClick={() => {
              if (state.wireDraft) {
                dispatch({ type: 'WIRE_DRAFT_ABORT' });
              }
              actions.toggleWireMode?.();
            }}
            title="Exit Wire Tool (Esc)"
          >
            Exit (Esc)
          </button>
        </div>
      )}

      {/* Active Probe Mode Floating Banner */}
      {state.mode === 'probing' && (
        <div className="canvas-wire-mode-banner canvas-probe-mode-banner">
          <span className="banner-icon">📍</span>
          <span className="banner-text">
            {probeFirstPoint || state.probeRefNet
              ? `Voltage Probe: V(+) is '${probeFirstPoint?.net || state.probeRefNet}' — Click 2nd net for V(-), or click Reference/Enter for GND (0)`
              : 'Probe Mode: Click wire for Voltage V(net), or click component for Current I(comp)'}
          </span>
          {(probeFirstPoint || state.probeRefNet) && (
            <button
              type="button"
              className="banner-exit-btn banner-gnd-btn"
              onClick={() => {
                const ref = probeFirstPoint?.net || state.probeRefNet!;
                actions.addSignalToScope?.(`V(${ref})`, 1);
                setProbeFirstPoint(null);
                actions.setProbeRefNet?.(null);
              }}
              title="Reference to GND (0)"
            >
              Ref to GND (0)
            </button>
          )}
          <button
            type="button"
            className="banner-exit-btn"
            onClick={() => {
              setProbeFirstPoint(null);
              actions.setProbeRefNet?.(null);
              actions.toggleProbeMode?.();
            }}
            title="Exit Probe Tool (Esc)"
          >
            Exit (Esc)
          </button>
        </div>
      )}

      {/* Floating Canvas View Controls (movable) */}
      <div
        ref={viewCtrlRef}
        className="canvas-view-controls"
        data-testid="canvas-view-controls"
        style={
          viewCtrlPos
            ? { left: viewCtrlPos.x, top: viewCtrlPos.y, bottom: 'auto' }
            : undefined
        }
        onMouseDown={(e) => e.stopPropagation()}
        onDoubleClick={(e) => e.stopPropagation()}
      >
        <span
          className="quick-place-grip"
          data-testid="view-controls-grip"
          title="Drag to move this toolbar"
          onMouseDown={handleViewCtrlDragStart}
        >
          <IconGrip />
        </span>
        <button
          type="button"
          className="canvas-ctrl-btn"
          onClick={handleZoomIn}
          title="Zoom In (Ctrl + Scroll Up)"
        >
          +
        </button>
        <span className="canvas-zoom-text">{Math.round(zoom * 100)}%</span>
        <button
          type="button"
          className="canvas-ctrl-btn"
          onClick={handleZoomOut}
          title="Zoom Out (Ctrl + Scroll Down)"
        >
          −
        </button>
        <button
          type="button"
          className="canvas-ctrl-btn"
          onClick={handleZoomReset}
          title="Reset Zoom (100%)"
        >
          1:1
        </button>
        <button
          type="button"
          className="canvas-ctrl-btn"
          onClick={handleZoomFit}
          title="Fit to Screen"
        >
          Fit
        </button>
        <div className="canvas-ctrl-sep" />

        {/* Select / Move Tool Button */}
        <button
          type="button"
          data-testid="canvas-select-tool-btn"
          className={`canvas-ctrl-btn ${state.mode === 'idle' ? 'active' : ''}`}
          onClick={() => actions.setSelectMode?.()}
          title="Select / Move Tool (Esc) — Return to pointer selection mode."
        >
          <span className="canvas-ctrl-icon" aria-hidden="true">↖</span>
          <span className="canvas-ctrl-label">Select</span>
          <kbd className="canvas-ctrl-kbd">Esc</kbd>
        </button>

        {/* Wire Tool Button */}
        <button
          type="button"
          data-testid="canvas-wire-tool-btn"
          className={`canvas-ctrl-btn ${state.mode === 'wiring' ? 'active' : ''}`}
          onClick={actions.toggleWireMode}
          title="Wire Tool (W) — Connect component terminals and wires. Press Esc to exit."
        >
          <svg
            width="13"
            height="13"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.5"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="canvas-ctrl-icon"
          >
            <polyline points="3 19 8 8 16 14 21 5" />
            <circle cx="3" cy="19" r="2" fill="currentColor" />
            <circle cx="21" cy="5" r="2" fill="currentColor" />
          </svg>
          <span className="canvas-ctrl-label">Wire</span>
          <kbd className="canvas-ctrl-kbd">W</kbd>
        </button>

        {/* Scope Probe Tool Button */}
        <button
          type="button"
          data-testid="canvas-probe-tool-btn"
          className={`canvas-ctrl-btn ${state.mode === 'probing' ? 'active' : ''}`}
          onClick={actions.toggleProbeMode}
          title="Probe Tool (P) — Click wire for Voltage V(net), click 2 wires for Differential V(A|B), or click a component for Current I(comp). Esc to exit."
        >
          <svg
            width="13"
            height="13"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="canvas-ctrl-icon"
          >
            <circle cx="12" cy="5" r="3" fill="currentColor" />
            <path d="M12 8v13" />
            <path d="M9 18l3 3 3-3" />
          </svg>
          <span className="canvas-ctrl-label">Probe</span>
          <kbd className="canvas-ctrl-kbd">P</kbd>
        </button>

        {/* Probes Visibility Toggle Button */}
        <button
          type="button"
          data-testid="canvas-toggle-probes-btn"
          className={`canvas-ctrl-btn ${showProbes ? 'active' : 'dimmed'}`}
          onClick={toggleShowProbes}
          title={
            showProbes
              ? `Probes Visible on Schematic (${activeProbes.length} active) — Click to hide probe markers and differential arcs`
              : `Probes Hidden on Schematic (${activeProbes.length} active) — Click to show probe markers`
          }
        >
          {showProbes ? (
            <svg
              width="13"
              height="13"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
              className="canvas-ctrl-icon"
            >
              <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z" />
              <circle cx="12" cy="12" r="3" />
            </svg>
          ) : (
            <svg
              width="13"
              height="13"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeLinejoin="round"
              className="canvas-ctrl-icon"
            >
              <path d="M17.94 17.94A10.07 10.07 0 0 1 12 20c-7 0-11-8-11-8a18.45 18.45 0 0 1 5.06-5.94M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 8 11 8a18.5 18.5 0 0 1-2.16 3.19m-6.72-1.07a3 3 0 1 1-4.24-4.24" />
              <line x1="1" y1="1" x2="23" y2="23" />
            </svg>
          )}
          <span className="canvas-ctrl-label">Probes</span>
          <span className={`canvas-ctrl-badge ${showProbes ? 'on' : 'off'}`}>
            {showProbes ? (activeProbes.length > 0 ? activeProbes.length : 'ON') : 'OFF'}
          </span>
        </button>

        {/* Grid Alignment Toggle Button */}
        <button
          type="button"
          data-testid="canvas-grid-toggle-btn"
          className={`canvas-ctrl-btn ${showGrid ? 'active' : ''}`}
          onClick={() => setShowGrid(!showGrid)}
          title={`Toggle Grid (${showGrid ? 'Currently ON' : 'Currently OFF'}) — Click to show or hide the alignment grid dot pattern.`}
        >
          <svg
            width="13"
            height="13"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="canvas-ctrl-icon"
          >
            <rect x="3" y="3" width="18" height="18" rx="2" />
            <line x1="9" y1="3" x2="9" y2="21" />
            <line x1="15" y1="3" x2="15" y2="21" />
            <line x1="3" y1="9" x2="21" y2="9" />
            <line x1="3" y1="15" x2="21" y2="15" />
          </svg>
          <span className="canvas-ctrl-label">Grid</span>
          <kbd className="canvas-ctrl-kbd">#</kbd>
        </button>

        {/* Net Labels Mode Button */}
        <button
          type="button"
          data-testid="canvas-labels-mode-btn"
          className={`canvas-ctrl-btn ${labelDisplayMode === 'smart' ? 'active' : ''}`}
          onClick={cycleLabelDisplayMode}
          title={`Net Labels Mode — Cycle between Smart (labels on named/virtual nets), All (show labels on every net segment), and Hover (only when hovered or selected). Current: ${labelDisplayMode.toUpperCase()}. Click to cycle.`}
        >
          <svg
            width="13"
            height="13"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="canvas-ctrl-icon"
          >
            <path d="M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82z" />
            <line x1="7" y1="7" x2="7.01" y2="7" />
          </svg>
          <span className="canvas-ctrl-label">Labels</span>
          <span className="canvas-ctrl-badge mode">
            {labelDisplayMode === 'smart' ? 'Smart' : labelDisplayMode === 'all' ? 'All' : 'Hover'}
          </span>
        </button>

        {/* Script / NativeC Pin Index Toggle (x0, x1... / y0, y1...) */}
        <button
          type="button"
          data-testid="canvas-toggle-pin-indices-btn"
          aria-pressed={showPinIndices}
          className={`canvas-ctrl-btn ${showPinIndices ? 'active' : ''}`}
          onClick={toggleShowPinIndices}
          title="Always show pin indices (x0, x1… / y0, y1…) on Script and Native C blocks (also shown on hover/selection)"
        >
          <span className="canvas-ctrl-label">Pin #</span>
        </button>

        {/* Post-Simulation Readouts Overlay Toggle */}
        <button
          type="button"
          data-testid="canvas-toggle-readouts-btn"
          aria-pressed={showReadoutOverlay}
          className={`canvas-ctrl-btn ${showReadoutOverlay ? 'active' : ''}`}
          onClick={toggleReadoutOverlay}
          title="Toggle Post-Simulation Readout Overlay (Alt+V)"
        >
          <span className="canvas-ctrl-label">Readouts</span>
          <kbd className="canvas-ctrl-kbd">Alt+V</kbd>
        </button>

        {/* Energy & Power-Flow View Toggle */}
        <button
          type="button"
          data-testid="canvas-toggle-energy-btn"
          aria-pressed={showEnergyView}
          className={`canvas-ctrl-btn ${showEnergyView ? 'active' : ''}`}
          onClick={toggleEnergyView}
          title="Toggle Energy & Power-Flow View (Alt+E)"
        >
          <span className="canvas-ctrl-label">Energy</span>
          <kbd className="canvas-ctrl-kbd">Alt+E</kbd>
        </button>
        {cursorCoord && (
          <>
            <div className="canvas-ctrl-sep" />
            <span className="canvas-coord-badge" title="Cursor Grid Coordinate">
              X:{cursorCoord.x} Y:{cursorCoord.y}
            </span>
          </>
        )}
        {activeNet && (
          <>
            <div className="canvas-ctrl-sep" />
            <span
              className="canvas-net-badge"
              title={`Electrical Net: ${activeNet.label || activeNet.id} (${activeNet.wireIndices.size} wires, ${activeNet.terminalKeys.size} pins connected)`}
            >
              Net: {activeNet.label || activeNet.id}
            </span>
          </>
        )}
      </div>

      {/* Quick-Place Component Bar (movable, collapsible) */}
      <div
        ref={quickStripRef}
        className={`canvas-quick-place-strip${quickCollapsed ? ' collapsed' : ''}`}
        data-testid="canvas-quick-place-strip"
        style={quickStripPos ? { left: quickStripPos.x, top: quickStripPos.y } : undefined}
        onMouseDown={(e) => e.stopPropagation()}
        onDoubleClick={(e) => e.stopPropagation()}
        role="toolbar"
        aria-label="Quick place components"
      >
        <span
          className="quick-place-grip"
          data-testid="quick-place-grip"
          title="Drag to move this toolbar"
          onMouseDown={handleQuickStripDragStart}
        >
          <IconGrip />
        </span>
        <span className="quick-place-caption">Place:</span>
        {!quickCollapsed &&
          QUICK_PLACE_TOOLBAR_ITEMS.map((item) => {
            const isArmed =
              state.mode === 'placing' &&
              state.ghost?.type === item.type &&
              state.ghost?.family === item.family;
            return (
              <button
                key={`${item.family}-${item.type}`}
                type="button"
                data-testid={`quick-place-${item.label.toLowerCase()}`}
                className={`canvas-quick-place-btn${isArmed ? ' active' : ''}`}
                onClick={() => actions.armQuickComponent?.(item.type, item.family)}
                title={item.title}
              >
                <item.Icon size={16} />
                <span className="quick-place-label">{item.label}</span>
              </button>
            );
          })}
        <button
          type="button"
          className="canvas-quick-place-btn quick-place-collapse"
          data-testid="quick-place-collapse"
          onClick={toggleQuickCollapsed}
          title={quickCollapsed ? 'Show quick-place toolbar' : 'Collapse quick-place toolbar'}
          aria-label={quickCollapsed ? 'Expand quick-place toolbar' : 'Collapse quick-place toolbar'}
        >
          {quickCollapsed ? '▸' : '◂'}
        </button>
      </div>

      <div
        className="canvas-viewport"
        style={{
          transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})`,
          transformOrigin: '0 0',
        }}
      >
        <svg
          ref={svgRef}
          width={rawWidth}
          height={rawHeight}
          className="sheet"
          style={{
            cursor: noteResize
              ? getResizeCursor(noteResize.handle)
              : isPanning
                ? 'grabbing'
                : isSpacePressed
                  ? 'grab'
                  : state.mode === 'probing'
                    ? hoveredComponent && isCircuitPowerComponent(hoveredComponent)
                      ? isAltDown
                        ? VOLTAGE_PROBE_CURSOR
                        : CURRENT_CLAMP_CURSOR
                      : VOLTAGE_PROBE_CURSOR
                    : undefined,
          }}
          onMouseMove={handleMouseMove}
          onMouseDown={handleMouseDown}
          onMouseUp={handleMouseUp}
          onContextMenu={handleContextMenu}
        >
          <defs>
            <pattern
              id="grid-dots"
              width={dpix}
              height={dpix}
              patternUnits="userSpaceOnUse"
            >
              <circle cx={1} cy={1} r={1} />
            </pattern>
            <pattern
              id="bypass-hatch"
              width={8}
              height={8}
              patternUnits="userSpaceOnUse"
              patternTransform="rotate(45)"
            >
              <line x1={0} y1={0} x2={0} y2={8} stroke="var(--warning)" strokeWidth={2} opacity={0.55} />
            </pattern>
            <marker
              id="coupling-arrow"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1.5 L 9 5 L 0 8.5 z" style={{ fill: 'var(--accent)' }} />
            </marker>
            <marker
              id="mutual-coupling-arrow"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#a78bfa" />
            </marker>
            <marker
              id="coupling-dot"
              viewBox="0 0 10 10"
              refX="5"
              refY="5"
              markerWidth="6"
              markerHeight="6"
            >
              <circle cx="5" cy="5" r="4" style={{ fill: 'var(--accent)' }} />
            </marker>
            <marker
              id="current-direction-arrow"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#f59e0b" />
            </marker>
          </defs>

          {/* Grid Background */}
          <rect
            width={rawWidth}
            height={rawHeight}
            fill={showGrid ? 'url(#grid-dots)' : undefined}
            style={showGrid ? undefined : { fill: 'var(--bg)' }}
          />

          {/* Wires */}
          <g className="wires">
            {/* Energy View power-flow band underlay */}
            {showEnergyView &&
              overlayData &&
              state.wires.map((wire) => {
                const power = overlayData.wirePowerW.get(wire.index);
                if (!power || power <= 0) return null;
                const maxP = Math.max(1e-3, overlayData.energyLedger.maxAbsPowerW || power);
                const bandWidth = 5 + (power / maxP) * 9;
                const orthoPts = orthogonalizePolyline(wire.points);
                const pointsStr = orthoPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
                return (
                  <polyline
                    key={`energy-band-${wire.index}`}
                    points={pointsStr}
                    fill="none"
                    className="energy-flow-band"
                    strokeWidth={bandWidth}
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  />
                );
              })}
            {/* Casing pass: a sheet-colored underlay under every wire, so two
                wires that do overlap read as a stroke/casing/stroke sandwich
                instead of one line. Painted before all visible strokes. */}
            {state.wires.map((wire) => {
              const casingPts = orthogonalizePolyline(wire.points);
              const casingStr = casingPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
              const isNetHighlighted = activeNet?.wireIndices.has(wire.index) ?? false;
              return (
                <polyline
                  key={`casing-${wire.index}`}
                  points={casingStr}
                  className={`wire-casing${isNetHighlighted ? ' net-highlighted' : ''}`}
                />
              );
            })}
            {state.wires.map((wire) => {
              const orthoPts = orthogonalizePolyline(wire.points);
              const pointsStr = orthoPts.map((p) => `${p[0] * dpix},${p[1] * dpix}`).join(' ');
              const isSelected = wire.index === state.selectedWire;
              const isNetHighlighted = activeNet?.wireIndices.has(wire.index) ?? false;
              const corners = isSelected ? simplifyCorners(wire.points) : [];
              return (
                <g key={wire.index} className={`wire-group${isSelected ? ' selected' : ''}${isNetHighlighted ? ' net-highlighted' : ''}`}>
                  <polyline
                    points={pointsStr}
                    className={`wire wire-${wire.type || 'LK'}${isSelected ? ' selected' : ''}${isNetHighlighted ? ' net-highlighted' : ''}`}
                  />
                  <polyline
                    points={pointsStr}
                    className="wire-hit"
                    onMouseEnter={() => setHoveredWireIndex(wire.index)}
                    onMouseLeave={() => setHoveredWireIndex((cur) => (cur === wire.index ? null : cur))}
                    onMouseDown={(e) => {
                      if (e.button === 0) {
                        e.stopPropagation();
                        if (e.altKey && state.mode === 'idle') {
                          handleCrossProbeWire(wire.index);
                          return;
                        }
                        if (state.mode === 'probing') {
                          handleProbeWireClick(wire.index, e);
                          return;
                        }
                        if (state.mode === 'wiring' && state.wireDraft) {
                          const end = toGrid(e);
                          const route = routeAvoidingObstacles(
                            state.wireDraft.start, end,
                            routingBlockedCells(state.components),
                            state.wireDraft.preferHorizontal);
                          dispatch({ type: 'WIRE_DRAFT_END' });
                          actions.finishWire(densePoints(route).map((pt) => [pt.x, pt.y]));
                        } else {
                          dispatch({ type: 'SELECT_WIRE', index: wire.index });
                        }
                      }
                    }}
                    onDoubleClick={(e) => {
                      e.stopPropagation();
                      e.preventDefault();
                      dispatch({ type: 'SELECT_WIRE', index: wire.index });
                      setEditingWireIndex(wire.index);
                      setEditingWireText(wire.label && wire.label !== SENTINEL_UNSET ? wire.label : '');
                    }}
                    onContextMenu={(e) => {
                      e.preventDefault();
                      e.stopPropagation();
                      const p = toGrid(e);
                      const wNet = netAnalysis.wireIndexToNet.get(wire.index);
                      dispatch({ type: 'SELECT_WIRE', index: wire.index });
                      setContextMenu({
                        x: e.clientX,
                        y: e.clientY,
                        target: {
                          type: 'wire',
                          wireIndex: wire.index,
                          wireLabel: wire.label,
                          resolvedNetName: wNet?.label || undefined,
                          connectedPins: wNet?.terminalKeys.size,
                          gridX: p.x,
                          gridY: p.y,
                        },
                      });
                    }}
                  />

                  {/* Handles and Segment Drag Hit Bars for Selected Wire */}
                  {isSelected && corners.length >= 2 && (
                    <g className="wire-handles">
                      {/* Segment hit bars for sliding orthogonal segments */}
                      {corners.slice(0, -1).map((p1, segIdx) => {
                        const p2 = corners[segIdx + 1];
                        const isH = p1[1] === p2[1];
                        return (
                          <line
                            key={`seg-${segIdx}`}
                            x1={p1[0] * dpix}
                            y1={p1[1] * dpix}
                            x2={p2[0] * dpix}
                            y2={p2[1] * dpix}
                            className="wire-segment-drag-bar"
                            stroke="transparent"
                            strokeWidth={14}
                            style={{ cursor: isH ? 'ns-resize' : 'ew-resize' }}
                            onMouseDown={(e) => {
                              if (e.button !== 0) return;
                              e.stopPropagation();
                              const grid = toGrid(e);
                              setWireDrag({
                                wireIndex: wire.index,
                                segmentIndex: segIdx,
                                originalCorners: corners,
                                startGrid: grid,
                              });
                            }}
                          />
                        );
                      })}

                      {/* Start Endpoint handle */}
                      <circle
                        cx={corners[0][0] * dpix}
                        cy={corners[0][1] * dpix}
                        r={5.5}
                        className="wire-handle wire-endpoint-handle"
                        style={{ cursor: 'move' }}
                        onMouseDown={(e) => {
                          if (e.button !== 0) return;
                          e.stopPropagation();
                          const grid = toGrid(e);
                          setWireDrag({
                            wireIndex: wire.index,
                            endpointIndex: 0,
                            originalCorners: corners,
                            startGrid: grid,
                          });
                        }}
                      />

                      {/* End Endpoint handle */}
                      <circle
                        cx={corners[corners.length - 1][0] * dpix}
                        cy={corners[corners.length - 1][1] * dpix}
                        r={5.5}
                        className="wire-handle wire-endpoint-handle"
                        style={{ cursor: 'move' }}
                        onMouseDown={(e) => {
                          if (e.button !== 0) return;
                          e.stopPropagation();
                          const grid = toGrid(e);
                          setWireDrag({
                            wireIndex: wire.index,
                            endpointIndex: 1,
                            originalCorners: corners,
                            startGrid: grid,
                          });
                        }}
                      />
                    </g>
                  )}
                </g>
              );
            })}
          </g>

          {/* Wire Junction Connection Dots */}
          <g className="junction-dots" pointerEvents="none">
            {junctionDots.map((pt, i) => {
              const isNetHighlighted = activeNet?.pointKeys.has(`${pt.x},${pt.y}`) ?? false;
              return (
                <circle
                  key={i}
                  cx={pt.x * dpix}
                  cy={pt.y * dpix}
                  r={isNetHighlighted ? 4.5 : 3.6}
                  className={`junction-dot${isNetHighlighted ? ' net-highlighted' : ''}`}
                />
              );
            })}
          </g>

          {/* Dangling (Unconnected Open-Circuit) Wire Endpoints */}
          <g className="dangling-endpoints" pointerEvents="none">
            {danglingEndpoints.map((pt, i) => (
              <g key={`dangling-${i}`} transform={`translate(${pt.x * dpix}, ${pt.y * dpix})`}>
                <rect
                  x={-4}
                  y={-4}
                  width={8}
                  height={8}
                  rx={1.5}
                  className="wire-dangling-box"
                />
                <line x1={-2.5} y1={-2.5} x2={2.5} y2={2.5} className="wire-dangling-cross" />
                <line x1={-2.5} y1={2.5} x2={2.5} y2={-2.5} className="wire-dangling-cross" />
              </g>
            ))}
          </g>

          {/* Mutual coupler (LK_M) ➔ coupled inductor guides. Always visible:
              the coupler is pinless by design (SPICE K-statement semantics),
              so these dashed references are the only visualization of its
              "wiring". Violet distinguishes magnetic coupling from electrical
              wires and from the blue software-coupling guides. */}
          <g className="coupling-guides-layer mutual-coupling-guides" pointerEvents="none">
            {mutualCouplingGuides.map((guide) => {
              const sx = guide.source.position[0] * dpix;
              const sy = guide.source.position[1] * dpix;
              const stroke = guide.isHoveredOrSelected ? '#c084fc' : '#a78bfa';
              const halo = guide.isHoveredOrSelected ? 'rgba(192, 132, 252, 0.28)' : 'rgba(167, 139, 250, 0.14)';
              const warn = !guide.isResolved;

              return (
                <g key={`mutual-${guide.key}`}>
                  {guide.refs.map((ref) => {
                    if (!ref.target) return null;
                    const tx = ref.target.position[0] * dpix;
                    const ty = ref.target.position[1] * dpix;
                    // Trim both ends so the curve leaves the coupler below its
                    // badges and stops short of the target's name label.
                    const t0 = 0.18;
                    const t1 = 0.86;
                    const x1 = sx + (tx - sx) * t0;
                    const y1 = sy + (ty - sy) * t0;
                    const x2 = sx + (tx - sx) * t1;
                    const y2 = sy + (ty - sy) * t1;
                    const pathD = `M ${x1} ${y1} C ${x1 + (x2 - x1) * 0.4} ${y1}, ${x1 + (x2 - x1) * 0.6} ${y2}, ${x2} ${y2}`;
                    const pillW = Math.max(ref.target.name.length * 5.8 + 12, 34);
                    return (
                      <g key={`${guide.key}-${ref.uid}`}>
                        <path d={pathD} fill="none" stroke={halo} strokeWidth={8} strokeLinecap="round" />
                        <path
                          d={pathD}
                          fill="none"
                          stroke={stroke}
                          strokeWidth={guide.isHoveredOrSelected ? 2.5 : 1.8}
                          strokeDasharray="6 4"
                          className="coupling-guideline"
                          markerEnd="url(#mutual-coupling-arrow)"
                          style={guide.isHoveredOrSelected ? { animation: 'couplingDashFlow 1s linear infinite' } : undefined}
                        />
                        <g transform={`translate(${tx}, ${ty - 12})`}>
                          <rect
                            x={-pillW / 2}
                            y={-8}
                            width={pillW}
                            height={15}
                            rx={7}
                            style={{ fill: 'var(--pill-bg)' }}
                            stroke={stroke}
                            strokeWidth={1}
                          />
                          <text
                            x={0}
                            y={3}
                            textAnchor="middle"
                            fill={stroke}
                            fontSize={8.5}
                            fontWeight="700"
                            fontFamily="var(--font-mono, monospace)"
                          >
                            {ref.target.name}
                          </text>
                        </g>
                      </g>
                    );
                  })}

                  {/* k badge above the coupler (its guides leave downward);
                      amber when a reference is missing */}
                  <g transform={`translate(${sx}, ${sy - 2.2 * dpix})`}>
                    {(() => {
                      const text = warn
                        ? `k=${guide.k} · ⚠ assign inductors`
                        : `k=${guide.k}`;
                      const w = Math.max(text.length * 5.6 + 12, 40);
                      const c = warn ? '#f59e0b' : stroke;
                      return (
                        <>
                          <rect
                            x={-w / 2}
                            y={-8}
                            width={w}
                            height={15}
                            rx={7}
                            style={{ fill: 'var(--pill-bg)' }}
                            stroke={c}
                            strokeWidth={1}
                          />
                          <text
                            x={0}
                            y={3}
                            textAnchor="middle"
                            fill={c}
                            fontSize={8.5}
                            fontWeight="700"
                            fontFamily="var(--font-mono, monospace)"
                          >
                            {text}
                          </text>
                        </>
                      );
                    })()}
                  </g>
                </g>
              );
            })}
          </g>

          {/* Components */}
          <g className="components" pointerEvents={state.mode === 'placing' ? 'none' : 'auto'}>
            {state.components.map((component) => {
              const selected = state.selection.includes(component.name);
              const terminals = terminalPositions(component);
              const isResizingThis = noteResize?.name === component.name;
              const posX = isResizingThis ? noteResize.currentPos[0] : component.position[0];
              const posY = isResizingThis ? noteResize.currentPos[1] : component.position[1];
              return (
                <g
                  key={component.name}
                  transform={`translate(${posX * dpix}, ${posY * dpix})`}
                  data-name={component.name}
                  className={`component family-${component.family || 'LK'}${selected ? ' selected' : ''}${highlightedComponent === component.name ? ' scope-highlighted' : ''}${bypassedComponents?.[component.name] ? ' component-bypassed' : ''}`}
                  onMouseEnter={() => setHoveredComponentName(component.name)}
                  onMouseLeave={() => setHoveredComponentName((curr) => (curr === component.name ? null : curr))}
                  onMouseDown={(e) => {
                    if (e.button !== 0) return;
                    if (e.altKey && state.mode === 'idle') {
                      e.stopPropagation();
                      handleCrossProbeComponent(component);
                      return;
                    }
                    if (state.mode === 'probing') {
                      e.stopPropagation();
                      handleProbeComponentClick(component, e);
                      return;
                    }
                    if (state.mode !== 'idle') return;
                    e.stopPropagation();
                    // note: while placing/dragging the components layer has
                    // pointer-events none, so this only fires in idle mode
                    const grid = toGrid(e);
                    dispatch({ type: 'SELECT', name: component.name, additive: e.shiftKey });
                    dispatch({ type: 'PANEL_FOR', name: component.name });
                    const names = state.selection.includes(component.name)
                      ? state.selection
                      : e.shiftKey
                        ? [...state.selection, component.name]
                        : [component.name];
                    dispatch({ type: 'DRAG_START', names, x: grid.x, y: grid.y });
                  }}
                  onDoubleClick={() => {
                    if (isScopeComponent(component)) {
                      actions.openScopeTab?.(component.name);
                    } else if (isScriptComponent(component)) {
                      actions.openScriptTab?.(component.name);
                    } else {
                      dispatch({ type: 'PANEL_FOR', name: component.name });
                    }
                  }}
                  onContextMenu={(e) => {
                    e.preventDefault();
                    e.stopPropagation();
                    const p = toGrid(e);
                    dispatch({ type: 'SELECT', name: component.name, additive: false });
                    setContextMenu({
                      x: e.clientX,
                      y: e.clientY,
                      target: {
                        type: 'component',
                        name: component.name,
                        gridX: p.x,
                        gridY: p.y,
                      },
                    });
                  }}
                >
                  {/* Bounding dimensions sized to the drawn symbol (not the
                      terminal spread), so densely placed blocks do not
                      visually overlap. Multi-pin blocks are TOP-ANCHORED
                      (channel 1 on the anchor row, block grows downward), so
                      the bounding box extends asymmetrically downward. */}
                  {(() => {
                    const isTextbox = isTextboxComponent(component);
                    if (isTextbox) {
                      const widthGrid = isResizingThis
                        ? noteResize.currentWidth
                        : (Number(component.parameters?.width) || 26);
                      const heightGrid = isResizingThis
                        ? noteResize.currentHeight
                        : (Number(component.parameters?.height) || 14);
                      const boxW = widthGrid * dpix;
                      const boxH = heightGrid * dpix;
                      return (
                        <>
                          {/* Full-area hit target for note card (clicking/dragging moves the component) */}
                          <rect
                            x={0}
                            y={0}
                            width={boxW}
                            height={boxH}
                            className="component-hit-area textbox-hit-area"
                            fill="transparent"
                            stroke="none"
                            pointerEvents="all"
                            style={{ cursor: 'pointer' }}
                          />
                          <foreignObject
                            x={0}
                            y={0}
                            width={boxW}
                            height={boxH}
                            style={{ pointerEvents: 'none', overflow: 'hidden' }}
                          >
                            <SchematicNoteCard
                              name={component.name}
                              text={String(component.parameters?.text ?? '')}
                              selected={selected}
                              width={boxW}
                              height={boxH}
                            />
                          </foreignObject>
                          {/* Selection frame halo */}
                          {selected && (
                            <rect
                              x={-1}
                              y={-1}
                              width={boxW + 2}
                              height={boxH + 2}
                              className="selection-box textbox-selection-box"
                              stroke="#0284c7"
                              strokeWidth={1.5}
                              strokeDasharray={isResizingThis ? '4 3' : undefined}
                              fill="none"
                              rx={8}
                              pointerEvents="none"
                            />
                          )}
                          {/* 8 Resize handles (Microsoft Word style) */}
                          {selected &&
                            RESIZE_HANDLES.map((h) => {
                              const [hx, hy] = h.getPos(boxW, boxH);
                              return (
                                <g
                                  key={h.id}
                                  data-testid={`resize-handle-${h.id}`}
                                  className={`note-resize-handle note-resize-${h.id}`}
                                  transform={`translate(${hx}, ${hy})`}
                                  onMouseDown={(e) => startNoteResize(e, component, h.id)}
                                  onDoubleClick={(e) => e.stopPropagation()}
                                  style={{ cursor: h.cursor }}
                                >
                                  {/* Transparent 20x20 hit target for effortless grabbing */}
                                  <rect
                                    x={-10}
                                    y={-10}
                                    width={20}
                                    height={20}
                                    fill="transparent"
                                    stroke="none"
                                    pointerEvents="all"
                                    style={{ cursor: h.cursor }}
                                  />
                                  {/* Word-style knob: 9x9 white square with blue border and shadow */}
                                  <rect
                                    x={-4.5}
                                    y={-4.5}
                                    width={9}
                                    height={9}
                                    rx={1.5}
                                    fill="#ffffff"
                                    stroke="#0284c7"
                                    strokeWidth={1.5}
                                    className="resize-knob"
                                    style={{
                                      pointerEvents: 'none',
                                      filter: 'drop-shadow(0 1px 2px rgba(0,0,0,0.45))',
                                    }}
                                  />
                                </g>
                              );
                            })}
                          {/* Live dimension tooltip badge during resizing */}
                          {isResizingThis && (
                            <g
                              className="note-resize-dimension-badge"
                              transform={`translate(${boxW / 2}, ${boxH + 20})`}
                              style={{ pointerEvents: 'none', userSelect: 'none' }}
                            >
                              <rect
                                x={-36}
                                y={-11}
                                width={72}
                                height={22}
                                rx={5}
                                fill="#0f172a"
                                stroke="#38bdf8"
                                strokeWidth={1.2}
                                style={{ filter: 'drop-shadow(0 4px 8px rgba(0,0,0,0.5))' }}
                              />
                              <text
                                x={0}
                                y={4}
                                textAnchor="middle"
                                fontSize={11}
                                fontWeight={600}
                                fill="#38bdf8"
                                fontFamily="system-ui, -apple-system, sans-serif"
                              >
                                {widthGrid} × {heightGrid}
                              </text>
                            </g>
                          )}
                        </>
                      );
                    }

                    const isTransformer =
                      (component.family === 'LK' || !component.family) &&
                      (component.type === 23 || component.type === LkComponentType.TRANSFORMER);
                    const isScriptFunctionBox =
                      component.family === 'CONTROL' &&
                      (component.type === ControlComponentType.SCRIPT ||
                        component.type === ControlComponentType.LEGACY_JAVA_FUNCTION ||
                        component.type === ControlComponentType.NATIVE_C ||
                        component.type === ControlComponentType.ABCDQ ||
                        component.type === ControlComponentType.DQABC ||
                        component.type === ControlComponentType.THYR_CTRL ||
                        component.type === ControlComponentType.PMSM_CONTROL ||
                        component.type === ControlComponentType.PMSM_MODULATOR ||
                        component.type === ControlComponentType.DEMUX ||
                        component.type === ControlComponentType.SPACE_VECTOR ||
                        component.type === ControlComponentType.SPARSEMATRIX);
                    const maxPins = Math.max(terminals.input.length, terminals.output.length, 1);
                    // Hoist code-block config & port resolution once per component instead of per terminal pin
                    const codeBlockInfo = isCodeBlockComponent(component)
                      ? (() => {
                          const cfg = parseControlBlockConfig(component);
                          return {
                            cfg,
                            inPorts: resolvePortNames(
                              component.inputLabels,
                              cfg.inputPins,
                              terminals.input.length,
                              'in',
                            ),
                            outPorts: resolvePortNames(
                              component.outputLabels,
                              cfg.outputPins,
                              terminals.output.length,
                              'out',
                            ),
                            triggerPins: getTriggeredInputPins(cfg),
                          };
                        })()
                      : null;
                    // Single-pin blocks keep the classic symmetric extent
                    // (name label + coupling badge offsets depend on it);
                    // multi-pin script/function blocks include a top header bar.
                    const top = isTransformer
                      ? -2.2 * dpix
                      : isScriptFunctionBox && maxPins >= 2
                        ? -1.4 * dpix
                        : (maxPins > 1 ? -0.9 : -1.3) * dpix;
                    const bottom = isTransformer
                      ? 2.2 * dpix
                      : (maxPins > 1 ? maxPins - 1 + 0.9 : 1.3) * dpix;
                    const halfW = isTransformer
                      ? 2.2 * dpix
                      : isScriptFunctionBox
                        ? (getCodeBlockHalfWidth(component) - 0.3) * dpix
                        : 1.3 * dpix;
                    return (
                      <>
                        {/* Full-area hit target so clicking anywhere on the component bounding area selects it */}
                        <rect
                          x={-halfW}
                          y={top}
                          width={halfW * 2}
                          height={bottom - top}
                          className="component-hit-area"
                          fill="transparent"
                          stroke="none"
                          pointerEvents="all"
                          style={{ cursor: state.mode === 'probing' ? 'inherit' : 'pointer' }}
                        />

                        {/* Selection box halo */}
                        {(selected || highlightedComponent === component.name) && (
                          <rect
                            x={-halfW}
                            y={top}
                            width={halfW * 2}
                            height={bottom - top}
                            className={`selection-box${highlightedComponent === component.name && !selected ? ' scope-highlight-box' : ''}`}
                            rx={4}
                            pointerEvents="none"
                          />
                        )}
                        {aiHighlightedComponents.includes(component.name) && (
                          <rect
                            x={-halfW - 4}
                            y={top - 4}
                            width={halfW * 2 + 8}
                            height={bottom - top + 8}
                            className="ai-edit-pulse-box"
                            rx={6}
                            pointerEvents="none"
                          />
                        )}

                        <ComponentSymbol
                          component={component}
                          dpix={dpix}
                          showPinIndices={
                            showPinIndices || selected || hoveredComponentName === component.name
                          }
                        />

                        {bypassedComponents?.[component.name] && (
                          <g
                            className="component-bypass-overlay"
                            data-testid={`bypass-badge-${component.name}`}
                            pointerEvents="none"
                          >
                            <rect
                              x={-halfW + 2}
                              y={top + 2}
                              width={halfW * 2 - 4}
                              height={bottom - top - 4}
                              fill="url(#bypass-hatch)"
                              stroke="var(--warning)"
                              strokeWidth={1.2}
                              strokeDasharray="3 2"
                              rx={3}
                            />
                            <rect
                              x={-20}
                              y={-7}
                              width={40}
                              height={14}
                              rx={3}
                              fill="var(--bg)"
                              stroke="var(--warning)"
                              strokeWidth={1}
                            />
                            <text
                              x={0}
                              y={3}
                              textAnchor="middle"
                              fill="var(--warning)"
                              fontSize={8.5}
                              fontWeight="700"
                              fontFamily="monospace"
                            >
                              {bypassedComponents[component.name].mode.toUpperCase()}
                            </text>
                          </g>
                        )}

                        {/* Interactive Terminals with direct wire drafting */}
                        {[...terminals.input, ...terminals.output].map((t, i) => {
                          const cx = t.x * dpix - component.position[0] * dpix;
                          const cy = t.y * dpix - component.position[1] * dpix;
                          const isConnected = connectedTerminalKeys.has(`${t.x},${t.y}`);
                          const isNetHighlighted = activeNet?.terminalKeys.has(`${t.x},${t.y}`) ?? false;
                          const isInput = i < terminals.input.length;
                          const pinIdx = isInput ? i : i - terminals.input.length;
                          const meta = getComponentMeta(component.type, component.family, component.name);
                          const termDef = isInput ? meta?.terminals?.input?.[pinIdx] : meta?.terminals?.output?.[pinIdx];
                          let termLabel: string;
                          let termDesc: string | undefined;
                          let pinTitle: string;
                          if (codeBlockInfo) {
                            const pinCode = isInput ? `x${pinIdx}` : `y${pinIdx}`;
                            const portName = isInput
                              ? (codeBlockInfo.inPorts[pinIdx] ?? `in${pinIdx}`)
                              : (codeBlockInfo.outPorts[pinIdx] ?? `out${pinIdx}`);
                            const netLabel = cleanNetLabel(
                              isInput ? component.inputLabels?.[pinIdx] : component.outputLabels?.[pinIdx],
                            );
                            const alias = (
                              isInput
                                ? codeBlockInfo.cfg.inputPins[pinIdx]?.alias
                                : codeBlockInfo.cfg.outputPins[pinIdx]?.alias
                            )?.trim() ?? '';
                            const isTrig = isInput && codeBlockInfo.triggerPins.has(pinIdx);
                            const isImm = !isInput && Boolean(codeBlockInfo.cfg.outputPins[pinIdx]?.immediate);
                            termLabel = `${pinCode} · ${isInput ? 'in' : 'out'}.${portName}`;
                            const descParts: string[] = [];
                            if (alias && netLabel && alias !== netLabel) {
                              descParts.push(`net: ${netLabel}`);
                            }
                            if (isTrig) descParts.push('trigger');
                            if (isImm) descParts.push('immediate');
                            termDesc = descParts.length > 0 ? descParts.join(' · ') : undefined;
                            pinTitle = termDesc
                              ? `${component.name} · ${termLabel} (${termDesc})`
                              : `${component.name} · ${termLabel}`;
                          } else {
                            termLabel = isInput
                              ? (component.inputLabels?.[pinIdx] || termDef?.label || `In ${pinIdx + 1}`)
                              : (component.outputLabels?.[pinIdx] || termDef?.label || `Out ${pinIdx + 1}`);
                            termDesc = termDef?.description || `${isInput ? 'Input' : 'Output'} pin ${pinIdx + 1}`;
                            pinTitle = `${component.name} · ${termLabel}: ${termDesc} (${isInput ? 'Input' : 'Output'} ${pinIdx + 1})`;
                          }
                          return (
                            <g key={i} className={`terminal-pin-group ${isConnected ? 'connected' : 'unconnected'}${isNetHighlighted ? ' net-highlighted' : ''}`}>
                              <title>{pinTitle}</title>
                              <circle
                                cx={cx}
                                cy={cy}
                                r={isConnected ? 2.5 : 0}
                                className={`terminal ${isConnected ? 'terminal-connected' : 'terminal-unconnected'}`}
                              />
                              {!isConnected && (
                                <rect
                                  x={cx - 3.5}
                                  y={cy - 3.5}
                                  width={7}
                                  height={7}
                                  rx={1}
                                  className="terminal-open-box"
                                />
                              )}
                              <circle
                                cx={cx}
                                cy={cy}
                                r={8}
                                fill="none"
                                stroke="none"
                                className="terminal-hit"
                                style={{ cursor: state.mode === 'probing' ? 'inherit' : 'crosshair', pointerEvents: 'all' }}
                                onMouseEnter={() => setHoveredTerminal({ x: t.x, y: t.y, label: termLabel, desc: termDesc, compName: component.name })}
                                onMouseLeave={() => setHoveredTerminal((cur) => (cur && cur.x === t.x && cur.y === t.y ? null : cur))}
                                onMouseDown={(e) => {
                                  if (e.button !== 0) return;
                                  e.stopPropagation();
                                  if (state.mode === 'probing') {
                                    const termKey = `${t.x},${t.y}`;
                                    const net = netAnalysis.terminalKeyToNet.get(termKey);
                                    let netLabel = net?.label;
                                    if (!netLabel) {
                                      const wireIdx = net?.wireIndices ? Array.from(net.wireIndices)[0] : undefined;
                                      const autoLabel = findNextAvailableNetLabel(state.wires, state.components);
                                      if (wireIdx !== undefined) {
                                        actions.labelWire?.(wireIdx, autoLabel);
                                      }
                                      netLabel = autoLabel;
                                    }
                                    if (probeFirstPoint || state.probeRefNet) {
                                      const ref = probeFirstPoint?.net || state.probeRefNet!;
                                      if (ref === netLabel) {
                                        actions.addSignalToScope?.(`V(${netLabel})`, 1);
                                      } else {
                                        actions.addSignalToScope?.(`V(${ref}|${netLabel})`, 1);
                                      }
                                      setProbeFirstPoint(null);
                                      actions.setProbeRefNet?.(null);
                                    } else {
                                      setProbeFirstPoint({
                                        net: netLabel,
                                        coord: { x: t.x, y: t.y },
                                      });
                                      actions.setProbeRefNet?.(netLabel);
                                    }
                                    return;
                                  }
                                  if (state.mode === 'wiring' && state.wireDraft) {
                                    const end = { x: t.x, y: t.y };
                                    const route = routeAvoidingObstacles(
                                      state.wireDraft.start, end,
                                      routingBlockedCells(state.components),
                                      state.wireDraft.preferHorizontal);
                                    dispatch({ type: 'WIRE_DRAFT_END' });
                                    actions.finishWire(densePoints(route).map((pt) => [pt.x, pt.y]));
                                  } else {
                                    dispatch({
                                      type: 'WIRE_START',
                                      x: t.x,
                                      y: t.y,
                                      family: component.family,
                                      autoReturnToIdle: true,
                                    });
                                  }
                                }}
                              />
                            </g>
                          );
                        })}

                        {/* Interactive + Pin Button for selected Scope block */}
                        {isScopeComponent(component) && selected && terminals.input.length > 0 && actions.setLabel && (
                          <g
                            className="scope-add-pin-btn"
                            transform={`translate(${
                              terminals.input[terminals.input.length - 1].x * dpix - component.position[0] * dpix
                            }, ${
                              terminals.input[terminals.input.length - 1].y * dpix - component.position[1] * dpix + 16
                            })`}
                            style={{ cursor: 'pointer' }}
                            onMouseDown={(e) => {
                              e.stopPropagation();
                              const nextIdx = component.inputLabels?.length || 1;
                              actions.setLabel?.(component.name, 'x', nextIdx, '');
                            }}
                          >
                            <title>Add Input Channel (CH{(component.inputLabels?.length || 1) + 1})</title>
                            <circle r={7} fill="#1e293b" stroke="#38bdf8" strokeWidth={1.5} />
                            <text textAnchor="middle" dy={3.5} fill="#38bdf8" fontSize={11} fontWeight="bold">
                              +
                            </text>
                          </g>
                        )}

                        {/* Component identifier label */}
                        {(() => {
                          if (isTextboxComponent(component)) {
                            return null;
                          }
                          const isCtrlProbe = isVoltmeterComponent(component) || isAmmeterComponent(component);
                          const isControlBlock = component.family === 'CONTROL';
                          const isHorizontalTwoPort =
                            (component.orientation === Orientation.WEST_EAST ||
                              component.orientation === Orientation.EAST_WEST) &&
                            !isCtrlProbe;

                          if (isCtrlProbe) {
                            // Probes: place identifier to the left of the symbol so output labels to the right never collide
                            return (
                              <text x={-halfW - 6} y={4} textAnchor="end" className="component-name">
                                {component.name}
                              </text>
                            );
                          }
                          const isGround = component.type === 31;
                          if (!isGround && (isControlBlock || isHorizontalTwoPort)) {
                            // Control blocks (SIGNAL.1, etc.) & Horizontal components (L.1, horizontal resistors): place name centered above
                            return (
                              <text x={0} y={top - 5} textAnchor="middle" className="component-name">
                                {component.name}
                              </text>
                            );
                          }
                          // Vertical LK / default components: to the right
                          return (
                            <text x={halfW + 6} y={4} textAnchor="start" className="component-name">
                              {component.name}
                            </text>
                          );
                        })()}

                        {/* Mutual coupler badge: unlike the transient gate-driver
                            badges above, this one is permanent — the coupler has
                            no wires, so naming its two inductors here is the
                            at-a-glance answer to "what does this element do". */}
                        {isMutualCoupler(component) &&
                          (() => {
                            const [uidA, uidB] = getMutualCouplingUids(component);
                            const tA = state.components.find(
                              (c) => c.uid === uidA && isCoupledInductor(c),
                            );
                            const tB = state.components.find(
                              (c) => c.uid === uidB && isCoupledInductor(c),
                            );
                            const ok = !!tA && !!tB;
                            return (
                              <text
                                y={-2.2 * dpix - 16}
                                textAnchor="middle"
                                className="coupling-pill-text"
                                style={{ fill: ok ? '#a78bfa' : '#f59e0b', cursor: 'pointer' }}
                                onClick={(e) => {
                                  e.stopPropagation();
                                  dispatch({ type: 'SELECT', name: component.name, additive: false });
                                  dispatch({ type: 'PANEL_FOR', name: component.name });
                                }}
                              >
                                {ok ? `${tA!.name} ⟷ ${tB!.name}` : '⚠ assign inductors in Properties'}
                              </text>
                            );
                          })()}

                        {/* Constant Enum Mode Badge Pill */}
                        {isConstantBlock(component) &&
                          (() => {
                            const enumOpts = parseConstantEnumOptions(component);
                            if (enumOpts.length === 0) return null;
                            const active = resolveActiveConstantEnumOption(component, enumOpts);
                            const currentVal = Number(component.parameters?.param0 ?? DEFAULT_CONSTANT_VALUE);
                            const rawLabel = active ? active.label : `#${currentVal}`;
                            const displayLabel =
                              rawLabel.length > 24 ? `${rawLabel.slice(0, 23)}…` : rawLabel;
                            const pillText = `${displayLabel} ▾`;
                            const pillW = Math.max(pillText.length * 6 + 14, 48);
                            const tooltip = active
                              ? `${component.name}: ${active.label} (${active.value})${active.hint ? ` — ${active.hint}` : ''}`
                              : `${component.name}: Custom (${currentVal})`;
                            return (
                              <g
                                className="coupling-symbol-badge constant-enum-badge"
                                data-testid={`constant-enum-badge-${component.name}`}
                                transform={`translate(0, ${bottom + 12})`}
                                style={{ cursor: 'pointer' }}
                                onClick={(e) => {
                                  e.stopPropagation();
                                  dispatch({ type: 'SELECT', name: component.name, additive: false });
                                  dispatch({ type: 'PANEL_FOR', name: component.name });
                                }}
                              >
                                <title>{tooltip}</title>
                                <rect
                                  x={-pillW / 2}
                                  y={-8}
                                  width={pillW}
                                  height={16}
                                  rx={3}
                                  style={{ fill: 'var(--pill-bg)' }}
                                  stroke="rgba(74, 222, 128, 0.5)"
                                  strokeWidth={1}
                                />
                                <text
                                  x={0}
                                  y={3.5}
                                  textAnchor="middle"
                                  className="coupling-pill-text"
                                >
                                  {pillText}
                                </text>
                              </g>
                            );
                          })()}

                        {/* Coupling Badge Tag on Control Blocks (Gate Driver, Ammeter, Voltmeter) */}
                        {(() => {
                          const coupled = getCoupledComponentName(component);
                          const isGd = isGateDriver(component);
                          const isAm = isAmmeterComponent(component);
                          const isVm = isVoltmeterComponent(component);

                          if (!isGd && !isAm && !isVm) return null;

                          let badgeText = '';
                          const clickTarget: string | null = coupled || null;

                          if (isAm && coupled) {
                            badgeText = `➔ i(${coupled})`;
                          } else if (isGd && coupled) {
                            badgeText = `➔ ${coupled}`;
                          } else if (isVm) {
                            if (coupled) {
                              badgeText = `➔ u(${coupled})`;
                            } else {
                              const nodeA =
                                (component.parameters?.nodeA as string) ||
                                (component.parameters?.positiveNode as string);
                              const nodeB =
                                (component.parameters?.nodeB as string) ||
                                (component.parameters?.negativeNode as string) ||
                                '0';
                              if (nodeA) {
                                badgeText = `➔ V(${nodeA}, ${nodeB})`;
                              }
                            }
                          }

                          // Badge text is transient guidance: show it only
                          // while the block is hovered or selected, and rely
                          // on the dashed coupling lines otherwise.
                          const badgeVisible =
                            selected || hoveredComponentName === component.name;
                          if (!badgeText || !badgeVisible) return null;

                          const badgeTransform = `translate(0, ${bottom + 12})`;

                          return (
                            <g
                              className="coupling-symbol-badge"
                              transform={badgeTransform}
                              onClick={(e) => {
                                e.stopPropagation();
                                if (clickTarget) {
                                  dispatch({ type: 'SELECT', name: clickTarget, additive: false });
                                  dispatch({ type: 'PANEL_FOR', name: clickTarget });
                                } else {
                                  dispatch({ type: 'SELECT', name: component.name, additive: false });
                                  dispatch({ type: 'PANEL_FOR', name: component.name });
                                }
                              }}
                              style={{ cursor: 'pointer' }}
                            >
                              <rect
                                x={-Math.max(badgeText.length * 6.5 + 12, 36) / 2}
                                y={-8}
                                width={Math.max(badgeText.length * 6.5 + 12, 36)}
                                height={16}
                                rx={3}
                                style={{ fill: 'var(--pill-bg)' }}
                                stroke="rgba(56, 189, 248, 0.4)"
                                strokeWidth={1}
                              />
                              <text
                                x={0}
                                y={3.5}
                                textAnchor="middle"
                                className="coupling-pill-text"
                              >
                                {badgeText}
                              </text>
                            </g>
                          );
                        })()}

                        {/* On-canvas DRC / Uncoupled warning indicator badge */}
                        {(() => {
                          const compWarning = componentWarnings.get(component.name);
                          if (!compWarning) return null;
                          return (
                            <g
                              className="comp-warning-badge"
                              data-testid={`component-warning-badge-${component.name}`}
                              transform={`translate(${halfW - 4}, ${top + 4})`}
                              onClick={(e) => {
                                e.stopPropagation();
                                dispatch({ type: 'SELECT', name: component.name, additive: false });
                                dispatch({ type: 'PANEL_FOR', name: component.name });
                              }}
                              style={{ cursor: 'pointer' }}
                            >
                              <title>{compWarning}</title>
                              <circle r={7} fill="#f59e0b" stroke="#0f172a" strokeWidth={1.2} />
                              <text y={3.5} textAnchor="middle" fill="#0f172a" fontSize={10} fontWeight="bold">
                                !
                              </text>
                            </g>
                          );
                        })()}
                      </>
                    );
                  })()}
                </g>
              );
            })}
          </g>

          {/* Active Software Coupling Guidelines (Gate Driver ➔ Switch, Ammeter ➔ Component) */}
          <g className="coupling-guides-layer" pointerEvents="none">
            {couplingPairs.map(({ sourceComp, targetComp, label, isHoveredOrSelected }, i) => {
              // Guides are selection feedback: draw nothing for idle blocks
              if (!isHoveredOrSelected) return null;
              const x1 = sourceComp.position[0] * dpix;
              const y1 = sourceComp.position[1] * dpix;
              const x2 = targetComp.position[0] * dpix;
              const y2 = targetComp.position[1] * dpix;
              const dx = x2 - x1;
              const cx1 = x1 + dx * 0.4;
              const cy1 = y1;
              const cx2 = x1 + dx * 0.6;
              const cy2 = y2;
              const pathD = `M ${x1} ${y1} C ${cx1} ${cy1}, ${cx2} ${cy2}, ${x2} ${y2}`;
              const badgeW = Math.max(label.length * 6.5 + 16, 80);
              const isAm = isAmmeterComponent(sourceComp);

              return (
                <g key={`coupling-${i}`} className="coupling-guide-group active">
                  <path
                    d={pathD}
                    fill="none"
                    stroke="rgba(56, 189, 248, 0.25)"
                    strokeWidth={8}
                    strokeLinecap="round"
                  />
                  <path
                    d={pathD}
                    fill="none"
                    stroke="#38bdf8"
                    strokeWidth={2.5}
                    strokeDasharray="6 4"
                    className="coupling-guideline active"
                    markerEnd={isAm ? "url(#coupling-dot)" : "url(#coupling-arrow)"}
                  />
                  <g transform={`translate(${(x1 + x2) / 2}, ${(y1 + y2) / 2})`}>
                    <rect
                      x={-badgeW / 2}
                      y={-10}
                      width={badgeW}
                      height={20}
                      rx={4}
                      style={{ fill: 'var(--pill-bg)' }}
                      stroke="var(--accent)"
                      strokeWidth={1}
                    />
                    <text x={0} y={3.5} textAnchor="middle" fill="var(--accent)" fontSize={9} fontWeight="bold">
                      {label}
                    </text>
                  </g>
                </g>
              );
            })}
          </g>

          {/* Reference Current Direction Hint for Ammeters (Amber arrow alongside measured component) */}
          <g className="current-direction-layer" pointerEvents="none">
            {currentDirectionHints.map((hint) => {
              const x1 = hint.arrowStart.x * dpix;
              const y1 = hint.arrowStart.y * dpix;
              const x2 = hint.arrowEnd.x * dpix;
              const y2 = hint.arrowEnd.y * dpix;
              const midX = (x1 + x2) / 2;
              const midY = (y1 + y2) / 2;
              const len = Math.hypot(x2 - x1, y2 - y1) || 1;
              const nx = -(y2 - y1) / len;
              const ny = (x2 - x1) / len;
              const labelX = midX + nx * 10;
              const labelY = midY + ny * 10;
              const labelText = `+i(${hint.target.name})`;
              const badgeW = labelText.length * 6.5 + 10;

              return (
                <g key={`current-dir-${hint.key}`} className="current-direction-hint active">
                  {/* Glow underlay */}
                  <line
                    x1={x1}
                    y1={y1}
                    x2={x2}
                    y2={y2}
                    stroke="rgba(245, 158, 11, 0.3)"
                    strokeWidth={7}
                    strokeLinecap="round"
                  />
                  {/* Direction arrow line */}
                  <line
                    x1={x1}
                    y1={y1}
                    x2={x2}
                    y2={y2}
                    stroke="#f59e0b"
                    strokeWidth={2.5}
                    markerEnd="url(#current-direction-arrow)"
                  />
                  {/* Direction badge tag */}
                  <g transform={`translate(${labelX}, ${labelY})`}>
                    <rect
                      x={-badgeW / 2}
                      y={-8}
                      width={badgeW}
                      height={16}
                      rx={3}
                      style={{ fill: 'var(--pill-bg)' }}
                      stroke="#f59e0b"
                      strokeWidth={1}
                    />
                    <text
                      x={0}
                      y={3.5}
                      textAnchor="middle"
                      fill="#f59e0b"
                      fontSize={9}
                      fontWeight="bold"
                    >
                      {labelText}
                    </text>
                  </g>
                </g>
              );
            })}
          </g>

          {/* Voltmeter ➔ measured-node / measured-component guides (hover/selection only) */}
          {voltmeterGuides.map(({ key, source, points, isHoveredOrSelected }) => {
            if (!isHoveredOrSelected || points.length === 0) return null;
            const x1 = source.position[0] * dpix;
            const y1 = source.position[1] * dpix;
            return (
              <g key={`voltmeter-guide-${key}`} className="coupling-guide-group active">
                {points.map((p, j) => {
                  const x2 = p.x * dpix;
                  const y2 = p.y * dpix;
                  const dx = x2 - x1;
                  const cx1 = x1 + dx * 0.4;
                  const cy1 = y1;
                  const cx2 = x1 + dx * 0.6;
                  const cy2 = y2;
                  const pathD = `M ${x1} ${y1} C ${cx1} ${cy1}, ${cx2} ${cy2}, ${x2} ${y2}`;
                  const stroke = p.polarity === 'pos' ? '#f87171' : '#cd7f32';
                  const halo = p.polarity === 'pos' ? 'rgba(248, 113, 113, 0.25)' : 'rgba(205, 127, 50, 0.25)';
                  return (
                    <g key={`voltmeter-guide-${key}-${j}`}>
                      <path
                        d={pathD}
                        fill="none"
                        stroke={halo}
                        strokeWidth={8}
                        strokeLinecap="round"
                      />
                      <path
                        d={pathD}
                        fill="none"
                        stroke={stroke}
                        strokeWidth={2.5}
                        strokeDasharray="6 4"
                        className="coupling-guideline active"
                      />
                      {/* Polarity + / − indicator badge at target terminal */}
                      <g transform={`translate(${x2}, ${y2})`}>
                        <circle r={6.5} style={{ fill: 'var(--pill-bg)' }} stroke={stroke} strokeWidth={1.5} />
                        <text
                          x={0}
                          y={3.5}
                          textAnchor="middle"
                          fill={stroke}
                          fontSize={11}
                          fontWeight="bold"
                          fontFamily="monospace"
                        >
                          {p.polarity === 'pos' ? '+' : '−'}
                        </text>
                      </g>
                    </g>
                  );
                })}
              </g>
            );
          })}

          {/* Scope ➔ measurement-point guides (hover/selection only) */}
          {scopeGuides.map(({ key, lines, isHoveredOrSelected }) => {
            if (!isHoveredOrSelected || lines.length === 0) return null;
            return (
              <g key={`scope-guide-${key}`} className="coupling-guide-group active">
                {lines.map((line, j) => {
                  const x1 = line.origin.x * dpix;
                  const y1 = line.origin.y * dpix;
                  const x2 = line.target.x * dpix;
                  const y2 = line.target.y * dpix;
                  const dx = x2 - x1;
                  const cx1 = x1 + dx * 0.4;
                  const cy1 = y1;
                  const cx2 = x1 + dx * 0.6;
                  const cy2 = y2;
                  const pathD = `M ${x1} ${y1} C ${cx1} ${cy1}, ${cx2} ${cy2}, ${x2} ${y2}`;
                  const color = channelColorByIndex(
                    line.colorIndex,
                    typeof document !== 'undefined' &&
                      document.documentElement.getAttribute('data-ground') === 'light'
                      ? 'light'
                      : 'dark',
                  );
                  const m = color.match(/^#(..)(..)(..)$/);
                  const halo = m
                    ? `rgba(${parseInt(m[1], 16)}, ${parseInt(m[2], 16)}, ${parseInt(m[3], 16)}, 0.22)`
                    : 'rgba(56, 189, 248, 0.22)';
                  const pillW = Math.max(line.text.length * 5.8 + 10, 30);
                  // keep the label inside the sheet when the target is at the edge
                  const pillX = Math.min(Math.max(x2, pillW / 2 + 2), 600 * dpix - pillW / 2 - 2);
                  return (
                    <g key={`scope-guide-${key}-${j}`}>
                      <path
                        d={pathD}
                        fill="none"
                        stroke={halo}
                        strokeWidth={8}
                        strokeLinecap="round"
                      />
                      <path
                        d={pathD}
                        fill="none"
                        stroke={color}
                        strokeWidth={2.5}
                        strokeDasharray="6 4"
                        className="coupling-guideline active"
                      />
                      <circle cx={x2} cy={y2} r={3.5} fill={color} />
                      <g transform={`translate(${pillX}, ${y2 - 12})`}>
                        <rect
                          x={-pillW / 2}
                          y={-8}
                          width={pillW}
                          height={15}
                          rx={7}
                          style={{ fill: 'var(--pill-bg)' }}
                          stroke={color}
                          strokeWidth={1}
                        />
                        <text
                          x={0}
                          y={3}
                          textAnchor="middle"
                          fill={color}
                          fontSize={8.5}
                          fontWeight="700"
                          fontFamily="var(--font-mono, monospace)"
                        >
                          {line.text}
                        </text>
                      </g>
                    </g>
                  );
                })}
              </g>
            );
          })}

          {/* Deduplicated Terminal Net Labels Layer */}
          <g className="terminal-net-labels-layer" pointerEvents="none">
            {terminalLabelItems.map((item) => {
              const isCompHoveredOrSelected =
                state.selection.includes(item.componentName) ||
                hoveredComponentName === item.componentName;
              const isVisible =
                labelDisplayMode === 'all' ||
                (labelDisplayMode === 'smart' && !item.isWired) ||
                isCompHoveredOrSelected;
              if (!isVisible) return null;

              const px = item.gx * dpix;
              const py = item.gy * dpix;
              let textX = px + 4;
              let textY = py - 4;
              let anchor: 'start' | 'end' | 'middle' = 'start';

              if (item.dirX > 0) {
                // Terminal on the right of component
                textX = px + 4;
                textY = py + 3;
                anchor = 'start';
              } else if (item.dirX < 0) {
                // Terminal on the left of component
                textX = px - 4;
                textY = py + 3;
                anchor = 'end';
              } else if (item.dirY < 0) {
                // Terminal on top of component
                textX = px;
                textY = py - 6;
                anchor = 'middle';
              } else if (item.dirY > 0) {
                // Terminal on bottom of component
                textX = px;
                textY = py + 12;
                anchor = 'middle';
              }

              const shown = item.displayLabel || item.label;
              const rectW = Math.max(shown.length * 5.2 + 5, 14);
              const rectH = 11;
              const rectY = textY - 8;
              let rectX = textX - 2.5;
              if (anchor === 'end') {
                rectX = textX - rectW + 2.5;
              } else if (anchor === 'middle') {
                rectX = textX - rectW / 2;
              }

              const isNetHighlighted =
                activeNet !== null &&
                (activeNet.terminalKeys.has(`${item.gx},${item.gy}`) ||
                  (!!activeNet.label && activeNet.label === (item.displayLabel || item.label)));

              return (
                <g key={item.key} className={`terminal-net-label-pill${isNetHighlighted ? ' net-highlighted' : ''}`}>
                  <rect
                    x={rectX}
                    y={rectY}
                    width={rectW}
                    height={rectH}
                    rx={3}
                    className="node-label-pill-bg"
                  />
                  <text
                    x={textX}
                    y={textY}
                    textAnchor={anchor}
                    className="node-label"
                  >
                    {shown}
                  </text>
                </g>
              );
            })}
          </g>

          {/* Terminal Snap Hover Halo & Info Callout */}
          {hoveredTerminal && (
            <g className="hovered-terminal-callout" pointerEvents="none">
              <circle
                cx={hoveredTerminal.x * dpix}
                cy={hoveredTerminal.y * dpix}
                r={7}
                className="terminal-snap-halo"
              />
              {(hoveredTerminal.label || hoveredTerminal.desc) && (
                <g transform={`translate(${hoveredTerminal.x * dpix + 10}, ${hoveredTerminal.y * dpix - 20})`}>
                  <rect
                    x={-4}
                    y={-14}
                    width={Math.max(64, Math.min(260, (hoveredTerminal.label?.length ?? 0) * 8 + (hoveredTerminal.desc ? hoveredTerminal.desc.length * 5.8 : 0) + 16))}
                    height={hoveredTerminal.desc ? 30 : 20}
                    rx={4}
                    fill="#090d16"
                    stroke="var(--accent, #4ade80)"
                    strokeWidth={1.2}
                    filter="drop-shadow(0 3px 8px rgba(0,0,0,0.6))"
                  />
                  <text x={4} y={-1} fill="#4ade80" fontSize={11} fontWeight="bold" fontFamily="monospace">
                    {hoveredTerminal.label}
                  </text>
                  {hoveredTerminal.desc && (
                    <text x={4} y={11} fill="#94a3b8" fontSize={9.5} fontFamily="sans-serif">
                      {hoveredTerminal.desc.length > 38 ? hoveredTerminal.desc.slice(0, 36) + '…' : hoveredTerminal.desc}
                    </text>
                  )}
                </g>
              )}
            </g>
          )}

          {/* Focused Terminal indicator (Keyboard Tab navigation) */}
          {state.focusedTerminal && (
            <g
              className="focused-terminal-ring"
              transform={`translate(${state.focusedTerminal.x * dpix}, ${state.focusedTerminal.y * dpix})`}
              pointerEvents="none"
            >
              <circle r={8} fill="none" stroke="var(--accent)" strokeWidth={2} strokeDasharray="3 2" />
              <circle r={3} fill="var(--accent)" />
              <rect x={10} y={-8} width={24} height={15} rx={3} style={{ fill: 'var(--pill-bg)' }} stroke="var(--accent)" strokeWidth={1} />
              <text x={22} y={3} textAnchor="middle" fill="var(--accent)" fontSize={9} fontWeight="bold">
                {state.focusedTerminal.label}
              </text>
            </g>
          )}

          {/* Wire draft preview */}
          {wireDraftPoints && (
            <polyline
              points={wireDraftPoints}
              className={`wire-draft wire-${state.wireFamily || 'LK'}`}
              pointerEvents="none"
            />
          )}

          {/* Ghost preview while placing */}
          {state.ghost && state.mode === 'placing' && (
            <g
              transform={`translate(${state.ghost.x * dpix}, ${state.ghost.y * dpix})`}
              pointerEvents="none"
              className="ghost"
            >
              {isTextboxComponent(state.ghost) ? (
                <rect
                  x={0}
                  y={0}
                  width={26 * dpix}
                  height={14 * dpix}
                  rx={8}
                  fill="rgba(56, 189, 248, 0.15)"
                  stroke="#38bdf8"
                  strokeWidth={1.5}
                  strokeDasharray="4 3"
                />
              ) : (
                <ComponentSymbol
                  component={{
                    type: state.ghost.type,
                    name: '',
                    family: state.ghost.family,
                    position: [0, 0],
                    orientation: state.ghost.orientation,
                    parameters: {},
                    inputLabels: [],
                    outputLabels: [],
                  }}
                  dpix={dpix}
                />
              )}
            </g>
          )}

          {/* Rubber band selection */}
          {state.rubber && (
            <rect
              x={Math.min(state.rubber.x0, state.rubber.x1) * dpix}
              y={Math.min(state.rubber.y0, state.rubber.y1) * dpix}
              width={Math.abs(state.rubber.x1 - state.rubber.x0) * dpix}
              height={Math.abs(state.rubber.y1 - state.rubber.y0) * dpix}
              className="rubber-band"
              pointerEvents="none"
            />
          )}

          {/* Post-Simulation Readout Overlay Layer */}
          {showReadoutOverlay && overlayData && (
            <g
              className="schematic-readout-overlay"
              data-testid="schematic-readout-overlay"
              pointerEvents="none"
            >
              {Array.from(overlayData.netReadouts.values()).map((nr) => {
                const pts = netWirePoints.get(nr.netLabel);
                const anchor =
                  pts && pts.length === 2
                    ? { x: (pts[0].x + pts[1].x) / 2, y: (pts[0].y + pts[1].y) / 2 }
                    : pts?.[Math.floor(pts.length / 2)] ?? netTerminalPoints.get(nr.netLabel);
                if (!anchor) return null;
                const text = `${nr.netLabel}: ${formatEngineeringValue(nr.instantV, 'V')}`;
                const w = Math.max(54, text.length * 5.6 + 12);
                return (
                  <g
                    key={`nr-${nr.netLabel}`}
                    transform={`translate(${anchor.x * dpix}, ${anchor.y * dpix - 14})`}
                  >
                    <rect
                      x={-w / 2}
                      y={-9}
                      width={w}
                      height={16}
                      rx={4}
                      className="readout-pill-bg"
                    />
                    <text x={0} y={2.5} textAnchor="middle" className="readout-pill-text">
                      {text}
                    </text>
                  </g>
                );
              })}
              {state.components.map((comp) => {
                const cr = overlayData.componentReadouts.get(comp.name);
                if (!cr) return null;
                const parts: string[] = [];
                if (cr.currentRmsA !== undefined) parts.push(formatEngineeringValue(cr.currentRmsA, 'A'));
                if (cr.powerAvgW !== undefined) parts.push(formatEngineeringValue(cr.powerAvgW, 'W'));
                if (cr.tempC !== undefined) parts.push(`${cr.tempC.toFixed(1)} °C`);
                if (parts.length === 0) return null;
                const text = parts.join(' · ');
                const w = Math.max(50, text.length * 5.6 + 12);
                return (
                  <g
                    key={`cr-${comp.name}`}
                    transform={`translate(${comp.position[0] * dpix}, ${comp.position[1] * dpix + 26})`}
                  >
                    <rect
                      x={-w / 2}
                      y={-9}
                      width={w}
                      height={16}
                      rx={4}
                      className={`readout-pill-bg comp${cr.overstress ? ' overstress' : ''}`}
                    />
                    <text x={0} y={2.5} textAnchor="middle" className="readout-pill-text">
                      {text}
                    </text>
                  </g>
                );
              })}
            </g>
          )}

          {/* Active Probe Markers Layer on Schematic */}
          {showProbes && (
            <g className="active-probes-layer">
              {positionedProbes.map(
                ({ probe, px, py, badgeX, badgeY, badgeW, badgeH, badgeText, leaderLine }) => {
                  const isDiff = probe.type === 'voltage-diff' && probe.refCoord;
                  const isCurr = probe.type === 'current';

              return (
                <g key={probe.key} className="schematic-probe-marker-group">
                  {/* Differential probe curve linking V(+) to V(-) */}
                  {isDiff && probe.refCoord && (
                    <>
                      <path
                        d={`M ${px} ${py} Q ${(px + probe.refCoord.x * dpix) / 2} ${Math.min(py, probe.refCoord.y * dpix) - 24}, ${probe.refCoord.x * dpix} ${probe.refCoord.y * dpix}`}
                        fill="none"
                        stroke={probe.color}
                        strokeWidth={2}
                        strokeDasharray="4 3"
                        opacity={0.8}
                        pointerEvents="none"
                      />
                      {/* V(-) reference pin marker */}
                      <g
                        transform={`translate(${probe.refCoord.x * dpix}, ${probe.refCoord.y * dpix})`}
                        pointerEvents="none"
                      >
                        <circle r={5} fill="#0f172a" stroke={probe.color} strokeWidth={2} />
                        <text
                          y={3}
                          textAnchor="middle"
                          fill="#ffffff"
                          fontSize={8}
                          fontWeight="bold"
                          fontFamily="sans-serif"
                        >
                          -
                        </text>
                      </g>
                    </>
                  )}

                      {/* Leader line from anchor pin to badge (prevents visual confusion on crowded nodes) */}
                      {leaderLine && (
                        <line
                          x1={leaderLine.x1}
                          y1={leaderLine.y1}
                          x2={leaderLine.x2}
                          y2={leaderLine.y2}
                          stroke={probe.color}
                          strokeWidth={1.2}
                          strokeDasharray="3 2"
                          opacity={0.75}
                          pointerEvents="none"
                        />
                      )}

                      {/* Positive (+) probe anchor pin */}
                      <g transform={`translate(${px}, ${py})`}>
                        <circle
                          r={isCurr ? 6 : 5}
                          fill={isCurr ? '#fb923c' : probe.color}
                          stroke="#0f172a"
                          strokeWidth={1.5}
                        />
                        <text
                          y={isCurr ? 2.5 : 3}
                          textAnchor="middle"
                          fill="#0f172a"
                          fontSize={8}
                          fontWeight="bold"
                          fontFamily="sans-serif"
                        >
                          {isCurr ? 'I' : '+'}
                        </text>
                      </g>

                      {/* Marker badge with close button (positioned to prevent collisions) */}
                      <g
                        transform={`translate(${badgeX}, ${badgeY})`}
                        className="schematic-probe-badge"
                        style={{ cursor: 'pointer' }}
                      >
                        <rect
                          x={-2}
                          y={-12}
                          width={badgeW}
                          height={badgeH}
                          rx={4}
                      fill="rgba(15, 23, 42, 0.94)"
                      stroke={probe.color}
                      strokeWidth={1.2}
                      filter="drop-shadow(0 2px 6px rgba(0,0,0,0.5))"
                    />
                    <text
                      x={6}
                      y={1}
                      fill={probe.color}
                      fontSize={9.5}
                      fontWeight="bold"
                      fontFamily="var(--font-mono, monospace)"
                    >
                      {badgeText}
                    </text>
                    {/* Delete probe cross button */}
                    <g
                      className="probe-marker-close-btn"
                      transform={`translate(${badgeW - 12}, -3)`}
                      onClick={(e) => {
                        e.stopPropagation();
                        actions.removeSignalFromScope?.(probe.rawSignal);
                      }}
                    >
                      <circle r={6} fill="rgba(244, 63, 94, 0.2)" />
                      <line x1={-3} y1={-3} x2={3} y2={3} stroke="#fb7185" strokeWidth={1.5} strokeLinecap="round" />
                      <line x1={-3} y1={3} x2={3} y2={-3} stroke="#fb7185" strokeWidth={1.5} strokeLinecap="round" />
                    </g>
                  </g>
                </g>
              );
            })}
          </g>
          )}

          {/* Active 2-Step Voltage Probe in Progress: Rubberband & Anchor (+) */}
          {state.mode === 'probing' && probeFirstPoint && (
            <g className="probe-rubberband-layer" pointerEvents="none">
              {/* Anchor (+) at 1st point */}
              <g transform={`translate(${probeFirstPoint.coord.x * dpix}, ${probeFirstPoint.coord.y * dpix})`}>
                <circle r={9} fill="rgba(248, 113, 113, 0.2)" />
                <circle r={6} fill="#f87171" stroke="#0f172a" strokeWidth={1.5} />
                <text y={3} textAnchor="middle" fill="#0f172a" fontSize={9} fontWeight="bold">
                  +
                </text>
                <g transform="translate(12, -10)">
                  <rect x={-2} y={-10} width={Math.max(probeFirstPoint.net.length * 7 + 16, 50)} height={16} rx={3} fill="#0f172a" stroke="#f87171" strokeWidth={1} />
                  <text x={4} y={2} fill="#f87171" fontSize={9} fontWeight="bold" fontFamily="monospace">
                    V(+): {probeFirstPoint.net}
                  </text>
                </g>
              </g>

              {/* Rubberband line to mouse cursor */}
              {cursorCoord && (
                <line
                  x1={probeFirstPoint.coord.x * dpix}
                  y1={probeFirstPoint.coord.y * dpix}
                  x2={cursorCoord.x * dpix}
                  y2={cursorCoord.y * dpix}
                  stroke="#f87171"
                  strokeWidth={2}
                  strokeDasharray="5 3"
                />
              )}
            </g>
          )}

          {/* Probe cursor live SPICE badge */}
          {state.mode === 'probing' && cursorCoord && probeTooltip && (
            <g
              className="probe-cursor-badge"
              transform={`translate(${cursorCoord.x * dpix + 16}, ${cursorCoord.y * dpix + 16})`}
              pointerEvents="none"
            >
              <rect
                x={-4}
                y={-14}
                width={probeTooltip.text.length * 7.5 + 14}
                height={20}
                rx={4}
                fill="rgba(15, 23, 42, 0.92)"
                stroke={probeTooltip.color}
                strokeWidth={1.5}
              />
              <text
                x={3}
                y={0}
                fill={probeTooltip.color}
                fontSize={11}
                fontWeight="bold"
                fontFamily="monospace"
              >
                {probeTooltip.text}
              </text>
            </g>
          )}
        </svg>

        {/* Floating Wire Action Pill & Inline Label Editor */}
        {selectedWireObj && pillCoord && (
          <div
            className="wire-action-pill"
            style={{
              left: `${pillCoord.x * dpix}px`,
              top: `${pillCoord.y * dpix - 36}px`,
            }}
            onClick={(e) => e.stopPropagation()}
            onMouseDown={(e) => e.stopPropagation()}
          >
            {editingWireIndex === selectedWireObj.index ? (
              <form
                className="wire-inline-label-form"
                onSubmit={(e) => {
                  e.preventDefault();
                  actions.labelWire?.(selectedWireObj.index, editingWireText.trim());
                  setEditingWireIndex(null);
                }}
              >
                <input
                  type="text"
                  autoFocus
                  className="wire-inline-label-input"
                  placeholder="Net label (e.g. out, 0)"
                  value={editingWireText}
                  onChange={(e) => setEditingWireText(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') {
                      e.stopPropagation();
                      setEditingWireIndex(null);
                    }
                  }}
                  onBlur={() => {
                    actions.labelWire?.(selectedWireObj.index, editingWireText.trim());
                    setEditingWireIndex(null);
                  }}
                />
                <button type="submit" className="wire-action-btn primary" title="Save label (Enter)">
                  ✓
                </button>
              </form>
            ) : (
              <>
                <button
                  type="button"
                  className="wire-action-btn danger"
                  title="Delete Wire (Delete / Backspace)"
                  onClick={() => actions.deleteWire?.(selectedWireObj.index)}
                >
                  <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                    <polyline points="3 6 5 6 21 6" />
                    <path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" />
                  </svg>
                  <span>Delete</span>
                </button>
                <button
                  type="button"
                  className="wire-action-btn"
                  title="Flip Route Orientation (R)"
                  onClick={() => actions.flipWire?.(selectedWireObj.index)}
                >
                  <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                    <path d="M7 16V4m0 0L3 8m4-4l4 4m6 0v12m0 0l4-4m-4 4l-4-4" />
                  </svg>
                  <span>Flip</span>
                </button>
                <button
                  type="button"
                  className="wire-action-btn"
                  title="Set Net Label (Double-click wire)"
                  onClick={() => {
                    setEditingWireIndex(selectedWireObj.index);
                    setEditingWireText(selectedWireObj.label && selectedWireObj.label !== SENTINEL_UNSET ? selectedWireObj.label : '');
                  }}
                >
                  <span>🏷️ {selectedWireObj.label && selectedWireObj.label !== SENTINEL_UNSET ? selectedWireObj.label : 'Label'}</span>
                </button>
              </>
            )}
          </div>
        )}

        {/* Floating Component Selection Action Pill */}
        {selectedSingleComponent && (
          <div
            className="wire-action-pill component-action-pill"
            data-testid="component-action-pill"
            style={{
              left: `${selectedSingleComponent.position[0] * dpix}px`,
              top: `${
                selectedSingleComponent.position[1] < 4
                  ? selectedSingleComponent.position[1] * dpix + 48
                  : selectedSingleComponent.position[1] * dpix - 54
              }px`,
            }}
            onClick={(e) => e.stopPropagation()}
            onMouseDown={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              className="wire-action-btn"
              title="Rotate 90° CW (R)"
              onClick={() => actions.rotateComponent?.(selectedSingleComponent.name)}
            >
              <span>↻ Rotate</span>
            </button>
            <button
              type="button"
              className="wire-action-btn"
              title="Rotate 90° CCW (Shift+R)"
              onClick={() => actions.rotateComponent?.(selectedSingleComponent.name, true)}
            >
              <span>↺</span>
            </button>
            {actions.duplicateSelection && (
              <button
                type="button"
                className="wire-action-btn"
                title="Duplicate (Ctrl+D)"
                onClick={() => actions.duplicateSelection?.()}
              >
                <span>⧉ Copy</span>
              </button>
            )}
            {actions.addSignalToScope && !isScopeComponent(selectedSingleComponent) && (
              <>
                <button
                  type="button"
                  className="wire-action-btn"
                  title={
                    isCircuitPowerComponent(selectedSingleComponent)
                      ? `Plot Voltage V(${selectedSingleComponent.name})`
                      : `Plot Signal ${resolveControlComponentSignal(selectedSingleComponent) || selectedSingleComponent.name}`
                  }
                  onClick={() => {
                    const isPower = isCircuitPowerComponent(selectedSingleComponent);
                    const sig = isPower
                      ? `V(${selectedSingleComponent.name})`
                      : resolveControlComponentSignal(selectedSingleComponent) ||
                        selectedSingleComponent.name;
                    actions.addSignalToScope?.(sig, isPower ? 1 : 3);
                    ensureProbesVisible();
                  }}
                >
                  <span>📈 {isCircuitPowerComponent(selectedSingleComponent) ? 'V' : 'Plot'}</span>
                </button>
                {isCircuitPowerComponent(selectedSingleComponent) && (
                  <button
                    type="button"
                    className="wire-action-btn"
                    title={`Plot Current I(${selectedSingleComponent.name})`}
                    onClick={() => {
                      actions.addSignalToScope?.(`I(${selectedSingleComponent.name})`, 2);
                      ensureProbesVisible();
                    }}
                  >
                    <span>📈 I</span>
                  </button>
                )}
              </>
            )}
            {isScopeComponent(selectedSingleComponent) && actions.openScopeTab && (
              <button
                type="button"
                className="wire-action-btn primary"
                title="Open Oscilloscope Tab"
                onClick={() => actions.openScopeTab?.(selectedSingleComponent.name)}
              >
                <span>📺 Osci</span>
              </button>
            )}
            {isScriptComponent(selectedSingleComponent) && actions.openScriptTab && (
              <button
                type="button"
                className="wire-action-btn primary"
                title="Open Script Tab"
                onClick={() => actions.openScriptTab?.(selectedSingleComponent.name)}
              >
                <span>📝 Script</span>
              </button>
            )}
            {actions.openProperties && (
              <button
                type="button"
                className="wire-action-btn"
                title="Edit Properties (Enter)"
                onClick={() => actions.openProperties?.(selectedSingleComponent.name)}
              >
                <span>⚙</span>
              </button>
            )}
            <button
              type="button"
              className="wire-action-btn danger"
              title="Delete Component (Del)"
              onClick={() => actions.deleteComponent?.(selectedSingleComponent.name)}
            >
              <span>🗑</span>
            </button>
          </div>
        )}
      </div>

      {/* Floating Context Menu */}
      {contextMenu && (
        <ContextMenu
          x={contextMenu.x}
          y={contextMenu.y}
          target={contextMenu.target}
          component={
            contextMenu.target.type === 'component' && contextMenu.target.name
              ? state.components.find((c) => c.name === contextMenu.target.name)
              : undefined
          }
          components={state.components}
          activeScopeSignals={activeScopeSignals}
          onClose={() => setContextMenu(null)}
          onRotate={actions.rotateComponent}
          onDuplicate={(name) => {
            dispatch({ type: 'SELECT', name, additive: false });
            actions.duplicateSelection?.();
          }}
          onDeleteComponent={actions.deleteComponent}
          onDeleteWire={actions.deleteWire}
          onLabelWire={(index) => {
            dispatch({ type: 'SELECT_WIRE', index });
            const wire = state.wires.find((w) => w.index === index);
            setEditingWireIndex(index);
            setEditingWireText(
              wire?.label && wire.label !== SENTINEL_UNSET ? wire.label : '',
            );
          }}
          onSetWireGround={(index) => actions.labelWire?.(index, '0')}
          onFlipWire={actions.flipWire}
          onHighlightNet={(index) => dispatch({ type: 'SELECT_WIRE', index })}
          onPlotNetVoltage={(_index, netName) => {
            actions.addSignalToScope?.(`V(${netName})`, 1);
            ensureProbesVisible();
          }}
          onStartDiffProbe={(_index, netName) => {
            if (state.mode !== 'probing') actions.toggleProbeMode?.();
            actions.setProbeRefNet?.(netName);
          }}
          onOpenProperties={actions.openProperties}
          onRenameComponent={actions.renameComponent}
          onOpenScopeTab={actions.openScopeTab}
          onOpenScriptTab={actions.openScriptTab}
          onProbeSignal={(sig) => {
            actions.addSignalToScope?.(
              sig,
              sig.startsWith('I(') ? 2 : sig.startsWith('V(') ? 1 : 3,
            );
            ensureProbesVisible();
          }}
          onAssignCoupling={(sourceComp, targetComp) =>
            actions.setParameter?.(sourceComp, 'coupledComponent', targetComp)
          }
          onSetParameter={actions.setParameter}
          onSetSelectMode={actions.setSelectMode}
          onToggleWireMode={actions.toggleWireMode}
          onToggleProbeMode={actions.toggleProbeMode}
          onOpenCommandPalette={actions.openCommandPalette}
          onQuickPlaceAt={(type, family, gx, gy) =>
            actions.placeGhost(gx, gy, Orientation.NORTH_SOUTH, type, family)
          }
          onRunSimulation={actions.runSimulation}
          onRunDrcCheck={actions.runDrcCheck}
          onOpenSimConfig={actions.openSimConfig}
          onZoomFit={handleZoomFit}
          onResetZoom={handleZoomReset}
          onToggleGrid={() => setShowGrid((prev) => !prev)}
          onCycleNetLabels={cycleLabelDisplayMode}
          bypassMode={
            contextMenu.target.type === 'component' && contextMenu.target.name
              ? (bypassedComponents?.[contextMenu.target.name]?.mode ?? null)
              : null
          }
          onSetBypass={onSetBypass}
        />
      )}

      {/* Horizontal CAD Scrollbar */}
      <div className="canvas-scrollbar canvas-scrollbar-horizontal" data-testid="canvas-scrollbar-h">
        <button
          type="button"
          className="scrollbar-stepper"
          onClick={() => setPan((p) => ({ ...p, x: p.x + 80 }))}
          title="Scroll Left"
          aria-label="Scroll Left"
          data-testid="canvas-scrollbar-h-left"
        >
          ◀
        </button>
        <div
          className="scrollbar-track"
          onClick={handleHTrackClick}
          data-testid="canvas-scrollbar-track-h"
        >
          <div
            className={`scrollbar-thumb ${scrollDrag?.axis === 'x' ? 'active' : ''}`}
            data-testid="canvas-scrollbar-thumb-h"
            style={{
              left: `${scrollMetrics.thumbLeft}px`,
              width: `${scrollMetrics.thumbWidth}px`,
            }}
            onMouseDown={(e) => {
              e.stopPropagation();
              e.preventDefault();
              setScrollDrag({
                axis: 'x',
                startMouse: e.clientX,
                startPan: pan.x,
              });
            }}
          />
        </div>
        <button
          type="button"
          className="scrollbar-stepper"
          onClick={() => setPan((p) => ({ ...p, x: p.x - 80 }))}
          title="Scroll Right"
          aria-label="Scroll Right"
          data-testid="canvas-scrollbar-h-right"
        >
          ▶
        </button>
      </div>

      {/* Vertical CAD Scrollbar */}
      <div className="canvas-scrollbar canvas-scrollbar-vertical" data-testid="canvas-scrollbar-v">
        <button
          type="button"
          className="scrollbar-stepper"
          onClick={() => setPan((p) => ({ ...p, y: p.y + 80 }))}
          title="Scroll Up"
          aria-label="Scroll Up"
          data-testid="canvas-scrollbar-v-up"
        >
          ▲
        </button>
        <div
          className="scrollbar-track"
          onClick={handleVTrackClick}
          data-testid="canvas-scrollbar-track-v"
        >
          <div
            className={`scrollbar-thumb ${scrollDrag?.axis === 'y' ? 'active' : ''}`}
            data-testid="canvas-scrollbar-thumb-v"
            style={{
              top: `${scrollMetrics.thumbTop}px`,
              height: `${scrollMetrics.thumbHeight}px`,
            }}
            onMouseDown={(e) => {
              e.stopPropagation();
              e.preventDefault();
              setScrollDrag({
                axis: 'y',
                startMouse: e.clientY,
                startPan: pan.y,
              });
            }}
          />
        </div>
        <button
          type="button"
          className="scrollbar-stepper"
          onClick={() => setPan((p) => ({ ...p, y: p.y - 80 }))}
          title="Scroll Down"
          aria-label="Scroll Down"
          data-testid="canvas-scrollbar-v-down"
        >
          ▼
        </button>
      </div>

      {/* Bottom-right Corner junction */}
      <div className="canvas-scrollbar-corner" data-testid="canvas-scrollbar-corner" />

      {/* Bird's-eye Overview Minimap */}
      {showMinimap && (state.components.length > 0 || state.wires.length > 0) && (
        <Minimap
          components={state.components}
          wires={state.wires}
          dpix={dpix}
          pan={pan}
          zoom={zoom}
          viewportSize={viewportSize}
          onPanChange={setPan}
        />
      )}

      {/* Empty-state hint when Readouts or Energy View is enabled before simulating */}
      {(showReadoutOverlay || showEnergyView) && !simResults && (
        <div className="overlay-empty-hint" data-testid="overlay-empty-hint">
          Run simulation (F5) to view {showReadoutOverlay && showEnergyView ? 'readouts & energy flow' : showEnergyView ? 'energy flow' : 'readouts'}
        </div>
      )}

      {/* Floating Energy Ledger Card (Energy View Alt+E) */}
      {showEnergyView && overlayData && (
        <div
          className="energy-ledger-card"
          data-testid="energy-ledger-card"
          onMouseDown={(e) => e.stopPropagation()}
        >
          <div className="energy-ledger-header">
            <span>Energy &amp; Power Ledger</span>
            <button
              type="button"
              className="energy-ledger-close"
              onClick={toggleEnergyView}
              aria-label="Close Energy View"
            >
              ×
            </button>
          </div>
          <div className="energy-ledger-summary">
            <div>
              <span>Input</span>
              <strong>{formatEngineeringValue(overlayData.energyLedger.totalInputW, 'W')}</strong>
            </div>
            <div>
              <span>Output</span>
              <strong>{formatEngineeringValue(overlayData.energyLedger.totalOutputW, 'W')}</strong>
            </div>
            <div>
              <span>Losses</span>
              <strong>{formatEngineeringValue(overlayData.energyLedger.totalLossW, 'W')}</strong>
            </div>
            {overlayData.energyLedger.thermalChipCount > 0 &&
              overlayData.energyLedger.thermalInjectedW !== null && (
                <div>
                  <span>Thermal Heat</span>
                  <strong data-testid="energy-ledger-thermal-heat">
                    {formatEngineeringValue(overlayData.energyLedger.thermalInjectedW, 'W')}
                  </strong>
                </div>
              )}
            {overlayData.energyLedger.efficiencyPct !== null && (
              <div
                title={
                  overlayData.energyLedger.isTransientEfficiency
                    ? 'Apparent efficiency > 100%: stored inductor/capacitor energy is discharging into the load (not yet in steady state).'
                    : undefined
                }
              >
                <span>η</span>
                <strong>
                  {overlayData.energyLedger.efficiencyPct.toFixed(1)}%
                  {overlayData.energyLedger.isTransientEfficiency && (
                    <span className="energy-transient-badge" data-testid="energy-transient-badge">
                      transient
                    </span>
                  )}
                </strong>
              </div>
            )}
          </div>
          {overlayData.energyLedger.entries.length > 0 && (
            <div className="energy-ledger-list">
              {overlayData.energyLedger.entries.map((entry) => (
                <div key={entry.name} className={`energy-ledger-row ${entry.kind}`}>
                  <span>{entry.name}</span>
                  <span>{formatEngineeringValue(entry.powerW, 'W')}</span>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
