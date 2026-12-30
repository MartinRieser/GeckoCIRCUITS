/**
 * Shared math helpers and SVG interaction hooks for ScopeViewTab waveform charts
 * (Overlay, MultiGraph, Stacked).
 */
import { useEffect, useRef, type MouseEvent as ReactMouseEvent, type PointerEvent as ReactPointerEvent, type RefObject } from 'react';

/**
 * Binary-searches the sample index closest to time t (time must be sorted in ascending order).
 */
export function sampleIndexAt(time: number[], t: number): number {
  let low = 0;
  let high = time.length - 1;
  while (low < high) {
    const mid = Math.floor((low + high) / 2);
    if (time[mid] < t) low = mid + 1;
    else high = mid;
  }
  return low;
}

/**
 * Converts browser viewport `(clientX, clientY)` to exact SVG viewBox coordinates,
 * accounting for SVG `preserveAspectRatio` scaling/letterboxing via `getScreenCTM`.
 */
export function clientToSvgCoords(
  svg: SVGSVGElement,
  clientX: number,
  clientY: number,
  vbWidth: number,
  vbHeight: number,
): { x: number; y: number } {
  if (typeof svg.getScreenCTM === 'function') {
    const ctm = svg.getScreenCTM();
    if (ctm && ctm.a !== 0 && ctm.d !== 0) {
      const inv = ctm.inverse();
      return {
        x: inv.a * clientX + inv.c * clientY + inv.e,
        y: inv.b * clientX + inv.d * clientY + inv.f,
      };
    }
  }
  const rect = svg.getBoundingClientRect();
  return {
    x: ((clientX - rect.left) / (rect.width || 1)) * vbWidth,
    y: ((clientY - rect.top) / (rect.height || 1)) * vbHeight,
  };
}

/**
 * Infers physical SI engineering unit from the signal or probe name convention.
 */
export function inferSignalUnit(name: string): string {
  const lower = name.toLowerCase();
  if (lower.startsWith('phi')) return 'Wb';
  if (/^(pwm|phase|pulse|pos|duty|gate|err|ctrl|clk|en)(?:$|[^a-z])/.test(lower)) return '';
  if (lower.startsWith('v') || lower.startsWith('u') || lower.includes('_v') || lower.includes('volt')) return 'V';
  if (lower.startsWith('i') || lower.includes('_i') || lower.includes('curr') || lower.startsWith('amp')) return 'A';
  if (lower.startsWith('p') || lower.includes('watt') || lower.includes('power')) return 'W';
  if (lower.startsWith('temp') || lower.includes('th_') || lower.endsWith('_c') || lower.startsWith('tj')) return '°C';
  return '';
}

/** Attaches a non-passive wheel zoom listener anchored to cursor X position. */
export function useChartWheelZoom(params: {
  svgRef: RefObject<SVGSVGElement | null>;
  width: number;
  viewHeight: number;
  padLeft: number;
  plotW: number;
  t0: number;
  t1: number;
  onZoomAt: (factor: number, anchor: number) => void;
}) {
  const { svgRef, width, viewHeight, padLeft, plotW, t0, t1, onZoomAt } = params;
  useEffect(() => {
    const svg = svgRef.current;
    if (!svg) return;
    const onWheel = (e: WheelEvent) => {
      e.preventDefault();
      const svgX = clientToSvgCoords(svg, e.clientX, e.clientY, width, viewHeight).x;
      const anchor = t0 + ((svgX - padLeft) / plotW) * (t1 - t0);
      onZoomAt(Math.exp(e.deltaY / 500), anchor);
    };
    svg.addEventListener('wheel', onWheel, { passive: false });
    return () => svg.removeEventListener('wheel', onWheel);
  }, [svgRef, t0, t1, onZoomAt, width, viewHeight, padLeft, plotW]);
}

/** Shared pointer, hover crosshair, cursor handle drag, pan, and click handlers for waveform SVGs. */
export function useChartInteractions(params: {
  svgRef: RefObject<SVGSVGElement | null>;
  width: number;
  viewHeight: number;
  padLeft: number;
  padRight: number;
  plotW: number;
  t0: number;
  t1: number;
  time: number[];
  cursorA: number | null;
  cursorB: number | null;
  cursorsEnabled?: boolean;
  activeCursor?: 'A' | 'B';
  onSetActiveCursor?: (c: 'A' | 'B') => void;
  onSetCursor: (type: 'A' | 'B', idx: number) => void;
  onHoverIndex: (idx: number | null) => void;
  onPanSeconds: (delta: number) => void;
  onOpenContextMenu?: (x: number, y: number, sampleIdx: number | null) => void;
}) {
  const {
    svgRef,
    width,
    viewHeight,
    padLeft,
    padRight,
    plotW,
    t0,
    t1,
    time,
    cursorA,
    cursorB,
    cursorsEnabled,
    activeCursor,
    onSetActiveCursor,
    onSetCursor,
    onHoverIndex,
    onPanSeconds,
    onOpenContextMenu,
  } = params;

  const suppressClickRef = useRef(false);
  const suppressContextMenuRef = useRef(false);

  const handleMouseMove = (e: ReactMouseEvent<SVGSVGElement>) => {
    const svgX = clientToSvgCoords(e.currentTarget, e.clientX, e.clientY, width, viewHeight).x;
    if (svgX < padLeft || svgX > width - padRight) {
      onHoverIndex(null);
      return;
    }
    const t = t0 + ((svgX - padLeft) / plotW) * (t1 - t0);
    onHoverIndex(sampleIndexAt(time, t));
  };

  const handleCursorDragStart = (e: ReactPointerEvent, type: 'A' | 'B') => {
    e.stopPropagation();
    e.preventDefault();
    onSetActiveCursor?.(type);
    const currentIdx = type === 'A' ? cursorA : cursorB;
    if (currentIdx !== null && currentIdx >= 0 && currentIdx < time.length) {
      onHoverIndex(currentIdx);
    }
    const svg = svgRef.current;
    if (!svg) return;

    const onMove = (ev: PointerEvent) => {
      const svgX = clientToSvgCoords(svg, ev.clientX, ev.clientY, width, viewHeight).x;
      const clampedX = Math.max(padLeft, Math.min(width - padRight, svgX));
      const t = t0 + ((clampedX - padLeft) / plotW) * (t1 - t0);
      const idx = sampleIndexAt(time, t);
      onSetCursor(type, idx);
      onHoverIndex(idx);
    };

    const onUp = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
    };

    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
  };

  const handleClick = (e: ReactMouseEvent<SVGSVGElement>) => {
    if (suppressClickRef.current) {
      suppressClickRef.current = false;
      return;
    }
    const svgX = clientToSvgCoords(e.currentTarget, e.clientX, e.clientY, width, viewHeight).x;
    if (svgX < padLeft || svgX > width - padRight) return;
    const t = t0 + ((svgX - padLeft) / plotW) * (t1 - t0);
    const targetIdx = sampleIndexAt(time, t);

    let targetCursor: 'A' | 'B' = 'A';
    if (e.shiftKey) {
      targetCursor = 'B';
      onSetActiveCursor?.('B');
    } else if (cursorA === null || !cursorsEnabled) {
      targetCursor = 'A';
      onSetActiveCursor?.('B');
    } else if (cursorB === null) {
      targetCursor = 'B';
      onSetActiveCursor?.('A');
    } else {
      targetCursor = activeCursor ?? 'A';
    }
    onSetCursor(targetCursor, targetIdx);
  };

  const handleContextMenu = (e: ReactMouseEvent<SVGSVGElement>, fallbackAssignCursor = false) => {
    e.preventDefault();
    if (suppressContextMenuRef.current) {
      suppressContextMenuRef.current = false;
      return;
    }
    const svgX = clientToSvgCoords(e.currentTarget, e.clientX, e.clientY, width, viewHeight).x;
    const inPlot = svgX >= padLeft && svgX <= width - padRight && time.length > 0;
    const targetIdx = inPlot
      ? sampleIndexAt(time, t0 + ((svgX - padLeft) / plotW) * (t1 - t0))
      : null;
    if (onOpenContextMenu) {
      onOpenContextMenu(e.clientX, e.clientY, targetIdx);
    } else if (fallbackAssignCursor && targetIdx !== null) {
      onSetCursor('B', targetIdx);
      onSetActiveCursor?.('B');
    }
  };

  const startPanDrag = (svg: SVGSVGElement, startClientX: number, trackRightDrag = false) => {
    let lastX = startClientX;
    const span = t1 - t0;
    const ctm = typeof svg.getScreenCTM === 'function' ? svg.getScreenCTM() : null;
    const rect = svg.getBoundingClientRect();
    const svgPerScreen = ctm && ctm.a !== 0 ? 1 / ctm.a : width / (rect.width || 1);
    if (trackRightDrag) {
      suppressContextMenuRef.current = false;
    } else {
      suppressClickRef.current = true;
    }

    const onMove = (ev: PointerEvent) => {
      if (trackRightDrag && Math.abs(ev.clientX - startClientX) > 4) {
        suppressContextMenuRef.current = true;
      }
      const dx = ev.clientX - lastX;
      lastX = ev.clientX;
      onPanSeconds(-(dx * svgPerScreen * span) / plotW);
    };

    const onUp = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
    };

    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
  };

  return {
    suppressClickRef,
    handleMouseMove,
    handleCursorDragStart,
    handleClick,
    handleContextMenu,
    startPanDrag,
  };
}
