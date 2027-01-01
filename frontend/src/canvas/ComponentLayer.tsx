/**
 * Memoized schematic components rendering layer.
 * Preserves exact SVG markup, class names, data-testids, selection/hover/bypass/
 * AI-pulse/warning badges, note resize manipulators, and pointer/context-menu
 * handlers extracted from Sheet.tsx.
 */
import { memo } from 'react';
import type { Dispatch, MouseEvent as ReactMouseEvent } from 'react';
import type { Action } from '../model/store';
import type { EditorComponent, EditorWire, Point } from '../model/types';
import type { SheetActions } from './Sheet';
import type { ContextMenuTarget } from './ContextMenu';
import type { ElectricalNet, analyzeElectricalNets } from './netHighlight';
type NetAnalysis = ReturnType<typeof analyzeElectricalNets>;
import { terminalPositions } from '../model/geometry';
import {
  cleanNetLabel,
  getCodeBlockHalfWidth,
  getTriggeredInputPins,
  isCodeBlockComponent,
  parseControlBlockConfig,
  resolvePortNames,
} from '../model/controlBlockConfig';
import {
  getComponentMeta,
  getCoupledComponentName,
  getMutualCouplingUids,
  isAmmeterComponent,
  isCoupledInductor,
  isGateDriver,
  isMutualCoupler,
  isTextboxComponent,
  isVoltmeterComponent,
} from '../model/componentSchema';
import {
  DEFAULT_CONSTANT_VALUE,
  isConstantBlock,
  parseConstantEnumOptions,
  resolveActiveConstantEnumOption,
} from '../model/constantEnum';
import {
  ControlComponentType,
  LkComponentType,
  Orientation,
} from '../model/constants';
import { isScopeComponent, isScriptComponent } from '../simulation/scopes';
import { densePoints, routeAvoidingObstacles, routingBlockedCells } from './WireRouter';
import { ComponentSymbol } from './symbols';
import { SchematicNoteCard } from './SchematicNoteCard';

export type NoteResizeHandle = 'nw' | 'n' | 'ne' | 'e' | 'se' | 's' | 'sw' | 'w';

export interface NoteResizeState {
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

export const RESIZE_HANDLES: {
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

export interface ComponentLayerProps {
  components: EditorComponent[];
  wires: EditorWire[];
  dpix: number;
  mode: string;
  selection: string[];
  wireDraft: { start: Point; preferHorizontal: boolean | null } | null;
  probeRefNet: string | null;
  noteResize: NoteResizeState | null;
  highlightedComponent: string | null;
  hoveredComponentName: string | null;
  bypassedComponents?: Record<string, { mode: 'open' | 'short' }>;
  aiHighlightedComponents: string[];
  showPinIndices: boolean;
  connectedTerminalKeys: Set<string>;
  activeNet: ElectricalNet | null;
  netAnalysis: NetAnalysis;
  probeFirstPoint: { net: string; coord: Point } | null;
  componentWarnings: Map<string, string>;
  dispatch: Dispatch<Action>;
  actions: SheetActions;
  toGrid: (e: ReactMouseEvent) => Point;
  findNextAvailableNetLabel: (wires: EditorWire[], components: EditorComponent[]) => string;
  setHoveredComponentName: (
    value: string | null | ((curr: string | null) => string | null),
  ) => void;
  setHoveredTerminal: (
    value:
      | (Point & { label?: string; desc?: string; compName?: string })
      | null
      | ((
          cur: (Point & { label?: string; desc?: string; compName?: string }) | null,
        ) => (Point & { label?: string; desc?: string; compName?: string }) | null),
  ) => void;
  setProbeFirstPoint: (value: { net: string; coord: Point } | null) => void;
  setContextMenu: (
    value: { x: number; y: number; target: ContextMenuTarget } | null,
  ) => void;
  handleCrossProbeComponent: (component: EditorComponent) => void;
  handleProbeComponentClick: (component: EditorComponent, e: ReactMouseEvent) => void;
  startNoteResize: (
    e: ReactMouseEvent,
    component: EditorComponent,
    handle: NoteResizeHandle,
  ) => void;
}

export const ComponentLayer = memo(function ComponentLayer({
  components,
  wires,
  dpix,
  mode,
  selection,
  wireDraft,
  probeRefNet,
  noteResize,
  highlightedComponent,
  hoveredComponentName,
  bypassedComponents,
  aiHighlightedComponents,
  showPinIndices,
  connectedTerminalKeys,
  activeNet,
  netAnalysis,
  probeFirstPoint,
  componentWarnings,
  dispatch,
  actions,
  toGrid,
  findNextAvailableNetLabel,
  setHoveredComponentName,
  setHoveredTerminal,
  setProbeFirstPoint,
  setContextMenu,
  handleCrossProbeComponent,
  handleProbeComponentClick,
  startNoteResize,
}: ComponentLayerProps) {
  return (
    <g className="components" pointerEvents={mode === 'placing' ? 'none' : 'auto'}>
      {components.map((component) => {
        const selected = selection.includes(component.name);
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
              if (e.altKey && mode === 'idle') {
                e.stopPropagation();
                handleCrossProbeComponent(component);
                return;
              }
              if (mode === 'probing') {
                e.stopPropagation();
                handleProbeComponentClick(component, e);
                return;
              }
              if (mode !== 'idle') return;
              e.stopPropagation();
              // note: while placing/dragging the components layer has
              // pointer-events none, so this only fires in idle mode
              const grid = toGrid(e);
              dispatch({ type: 'SELECT', name: component.name, additive: e.shiftKey });
              dispatch({ type: 'PANEL_FOR', name: component.name });
              const names = selection.includes(component.name)
                ? selection
                : e.shiftKey
                  ? [...selection, component.name]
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
                    style={{ cursor: mode === 'probing' ? 'inherit' : 'pointer' }}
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
                          style={{ cursor: mode === 'probing' ? 'inherit' : 'crosshair', pointerEvents: 'all' }}
                          onMouseEnter={() => setHoveredTerminal({ x: t.x, y: t.y, label: termLabel, desc: termDesc, compName: component.name })}
                          onMouseLeave={() => setHoveredTerminal((cur) => (cur && cur.x === t.x && cur.y === t.y ? null : cur))}
                          onMouseDown={(e) => {
                            if (e.button !== 0) return;
                            e.stopPropagation();
                            if (mode === 'probing') {
                              const termKey = `${t.x},${t.y}`;
                              const net = netAnalysis.terminalKeyToNet.get(termKey);
                              let netLabel = net?.label;
                              if (!netLabel) {
                                const wireIdx = net?.wireIndices ? Array.from(net.wireIndices)[0] : undefined;
                                const autoLabel = findNextAvailableNetLabel(wires, components);
                                if (typeof wireIdx === 'number') {
                                  actions.labelWire?.(wireIdx, autoLabel);
                                }
                                netLabel = autoLabel;
                              }
                              if (probeFirstPoint || probeRefNet) {
                                const ref = probeFirstPoint?.net || probeRefNet!;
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
                            if (mode === 'wiring' && wireDraft) {
                              const end = { x: t.x, y: t.y };
                              const route = routeAvoidingObstacles(
                                wireDraft.start, end,
                                routingBlockedCells(components),
                                wireDraft.preferHorizontal);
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
                      const tA = components.find(
                        (c) => c.uid === uidA && isCoupledInductor(c),
                      );
                      const tB = components.find(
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
  );
});
