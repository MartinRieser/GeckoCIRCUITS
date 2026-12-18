/**
 * Interactive Schematic Overview Minimap.
 * Renders a compact bird's-eye view of components, wires, and the current
 * viewport rectangle; supports click and drag to pan the schematic sheet.
 */
import { useEffect, useMemo, useRef, type MouseEvent as ReactMouseEvent } from 'react';
import type { EditorComponent, EditorWire } from '../model/types';
import { isTextboxComponent } from '../model/componentSchema';

/** Props for the interactive {@link Minimap} overview widget. */
export interface MinimapProps {
  /** Components currently placed on the schematic sheet. */
  components: EditorComponent[];
  /** Wires currently placed on the schematic sheet. */
  wires: EditorWire[];
  /** Pixels per grid cell in the schematic coordinate system. */
  dpix: number;
  /** Current canvas pan offset in screen pixels. */
  pan: { x: number; y: number };
  /** Current canvas zoom multiplier. */
  zoom: number;
  /** Visible sheet viewport dimensions in screen pixels. */
  viewportSize: { width: number; height: number };
  /** Updates the canvas pan offset when clicking or dragging inside the minimap. */
  onPanChange: (nextPan: { x: number; y: number }) => void;
}

const MAP_W = 160;
const MAP_H = 108;
const PAD = 8;

interface MinimapBounds {
  minX: number;
  minY: number;
  scale: number;
  offX: number;
  offY: number;
  viewLeft: number;
  viewTop: number;
  viewRight: number;
  viewBottom: number;
}

/**
 * Interactive bird's-eye overview of the schematic canvas with click-and-drag panning.
 */
export function Minimap({
  components,
  wires,
  dpix,
  pan,
  zoom,
  viewportSize,
  onPanChange,
}: MinimapProps) {
  const svgRef = useRef<SVGSVGElement>(null);
  const dragCleanupRef = useRef<(() => void) | null>(null);

  useEffect(() => {
    return () => {
      dragCleanupRef.current?.();
      dragCleanupRef.current = null;
    };
  }, []);

  const bounds = useMemo<MinimapBounds>(() => {
    let minX = Infinity;
    let minY = Infinity;
    let maxX = -Infinity;
    let maxY = -Infinity;

    for (const c of components) {
      const w = isTextboxComponent(c) ? Number(c.parameters?.width) || 26 : 3;
      const h = isTextboxComponent(c) ? Number(c.parameters?.height) || 14 : 3;
      minX = Math.min(minX, (c.position[0] - 2) * dpix);
      minY = Math.min(minY, (c.position[1] - 2) * dpix);
      maxX = Math.max(maxX, (c.position[0] + w + 2) * dpix);
      maxY = Math.max(maxY, (c.position[1] + h + 2) * dpix);
    }

    for (const w of wires) {
      for (const [gx, gy] of w.points || []) {
        minX = Math.min(minX, gx * dpix);
        minY = Math.min(minY, gy * dpix);
        maxX = Math.max(maxX, gx * dpix);
        maxY = Math.max(maxY, gy * dpix);
      }
    }

    const viewLeft = -pan.x / zoom;
    const viewTop = -pan.y / zoom;
    const viewRight = viewLeft + viewportSize.width / zoom;
    const viewBottom = viewTop + viewportSize.height / zoom;

    if (!Number.isFinite(minX)) {
      minX = viewLeft;
      minY = viewTop;
      maxX = viewRight;
      maxY = viewBottom;
    } else {
      minX = Math.min(minX, viewLeft);
      minY = Math.min(minY, viewTop);
      maxX = Math.max(maxX, viewRight);
      maxY = Math.max(maxY, viewBottom);
    }

    const worldW = Math.max(200, maxX - minX);
    const worldH = Math.max(150, maxY - minY);
    const scale = Math.min((MAP_W - PAD * 2) / worldW, (MAP_H - PAD * 2) / worldH);
    const offX = (MAP_W - worldW * scale) / 2;
    const offY = (MAP_H - worldH * scale) / 2;

    return { minX, minY, scale, offX, offY, viewLeft, viewTop, viewRight, viewBottom };
  }, [components, wires, dpix, pan.x, pan.y, zoom, viewportSize.width, viewportSize.height]);

  const toMapX = (wx: number) => bounds.offX + (wx - bounds.minX) * bounds.scale;
  const toMapY = (wy: number) => bounds.offY + (wy - bounds.minY) * bounds.scale;

  const panToClientPos = (clientX: number, clientY: number, snap: MinimapBounds) => {
    const svg = svgRef.current;
    if (!svg) return;
    const rect = svg.getBoundingClientRect();
    const mx = ((clientX - rect.left) / Math.max(1, rect.width)) * MAP_W;
    const my = ((clientY - rect.top) / Math.max(1, rect.height)) * MAP_H;
    const worldX = snap.minX + (mx - snap.offX) / snap.scale;
    const worldY = snap.minY + (my - snap.offY) / snap.scale;
    onPanChange({
      x: Math.round(viewportSize.width / 2 - worldX * zoom),
      y: Math.round(viewportSize.height / 2 - worldY * zoom),
    });
  };

  const handleMouseDown = (e: ReactMouseEvent<SVGSVGElement>) => {
    if (e.button !== 0) return;
    e.stopPropagation();
    e.preventDefault();
    dragCleanupRef.current?.();
    // Freeze the coordinate projection at mousedown so edge panning does not shift scale mid-drag
    const dragBounds = bounds;
    panToClientPos(e.clientX, e.clientY, dragBounds);

    const onMove = (ev: MouseEvent) => panToClientPos(ev.clientX, ev.clientY, dragBounds);
    const cleanup = () => {
      window.removeEventListener('mousemove', onMove);
      window.removeEventListener('mouseup', cleanup);
      if (dragCleanupRef.current === cleanup) {
        dragCleanupRef.current = null;
      }
    };
    dragCleanupRef.current = cleanup;
    window.addEventListener('mousemove', onMove);
    window.addEventListener('mouseup', cleanup);
  };

  const vx = toMapX(bounds.viewLeft);
  const vy = toMapY(bounds.viewTop);
  const vw = Math.max(10, (bounds.viewRight - bounds.viewLeft) * bounds.scale);
  const vh = Math.max(8, (bounds.viewBottom - bounds.viewTop) * bounds.scale);

  return (
    <div
      className="canvas-minimap"
      data-testid="canvas-minimap"
      role="region"
      aria-label="Schematic minimap"
      onMouseDown={(e) => e.stopPropagation()}
      onWheel={(e) => e.stopPropagation()}
      title="Schematic Minimap — click or drag to pan"
    >
      <svg
        ref={svgRef}
        width={MAP_W}
        height={MAP_H}
        viewBox={`0 0 ${MAP_W} ${MAP_H}`}
        aria-label="Schematic overview canvas"
        onMouseDown={handleMouseDown}
      >
        <rect width={MAP_W} height={MAP_H} className="minimap-bg" rx={3} />
        {wires.map((w) => {
          const pts = (w.points || [])
            .map(([gx, gy]) => `${toMapX(gx * dpix)},${toMapY(gy * dpix)}`)
            .join(' ');
          return (
            <polyline
              key={w.index}
              points={pts}
              fill="none"
              className={`minimap-wire ${w.type === 'CONTROL' ? 'ctrl' : 'lk'}`}
            />
          );
        })}
        {components.map((c) => {
          if (isTextboxComponent(c)) {
            const boxW = Math.max(6, (Number(c.parameters?.width) || 26) * dpix * bounds.scale);
            const boxH = Math.max(4, (Number(c.parameters?.height) || 14) * dpix * bounds.scale);
            return (
              <rect
                key={c.name}
                x={toMapX(c.position[0] * dpix)}
                y={toMapY(c.position[1] * dpix)}
                width={boxW}
                height={boxH}
                rx={1}
                className="minimap-comp"
              />
            );
          }
          return (
            <rect
              key={c.name}
              x={toMapX(c.position[0] * dpix) - 3}
              y={toMapY(c.position[1] * dpix) - 3}
              width={6}
              height={6}
              rx={1}
              className="minimap-comp"
            />
          );
        })}
        <rect
          x={vx}
          y={vy}
          width={vw}
          height={vh}
          className="minimap-viewport-rect"
          rx={1.5}
        />
      </svg>
    </div>
  );
}
