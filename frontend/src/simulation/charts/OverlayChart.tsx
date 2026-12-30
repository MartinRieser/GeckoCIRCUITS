/**
 * Full-Screen Overlay Waveform Chart extracted from ScopeViewTab.
 */
import { useCallback, useMemo, useRef, useState } from 'react';
import type { MouseEvent as ReactMouseEvent } from 'react';
import { computeAxisTicks, formatSignificant, type ReadoutDigits } from '../axisFormat';
import { buildEnvelopeSvgPath, computeReferenceWindow } from '../chartData';
import {
  CanvasTraceLayer,
  isCanvasTraceActive,
  type CanvasTraceSpec,
  type TraceRendererMode,
} from './CanvasTraceLayer';
import {
  clientToSvgCoords,
  sampleIndexAt,
  useChartInteractions,
  useChartWheelZoom,
} from './useChartInteractions';
import { WaveformTooltip } from './WaveformTooltip';

export interface OverlayChartProps {
  width?: number;
  height?: number;
  time: number[];
  signals: Record<string, number[]>;
  activeSignals: string[];
  colorOf: (name: string) => string;
  theme: 'dark' | 'light';
  hoverIndex: number | null;
  onHoverIndex: (idx: number | null) => void;
  cursorA: number | null;
  cursorB: number | null;
  cursorsEnabled?: boolean;
  activeCursor?: 'A' | 'B';
  onSetActiveCursor?: (c: 'A' | 'B') => void;
  onSetCursor: (type: 'A' | 'B', idx: number) => void;
  viewStart: number;
  viewEnd: number;
  onZoomAt: (factor: number, anchor: number) => void;
  onZoomRange: (start: number, end: number) => void;
  onResetZoom: () => void;
  onPanSeconds: (delta: number) => void;
  yScaleMode: 'fixed' | 'auto';
  yZoomRange: { min: number; max: number } | null;
  onZoomYRange: (range: { min: number; max: number } | null) => void;
  hoveredSignal?: string | null;
  onHoverSignal?: (name: string | null) => void;
  onToggleSignal?: (name: string) => void;
  onOpenContextMenu?: (x: number, y: number, sampleIdx: number | null) => void;
  referenceSignals?: Record<string, number[]> | null;
  referenceTime?: number[] | null;
  digits?: ReadoutDigits;
  rendererMode?: TraceRendererMode;
  onDropSignal?: (signal: string) => void;
}

/** Plots all active signals on a single shared vertical axis with 2D box zoom & cursors. */
export function FullScreenOverlayChart({
  width = 1000,
  height = 480,
  time,
  signals,
  activeSignals,
  colorOf,
  theme,
  hoverIndex,
  onHoverIndex,
  cursorA,
  cursorB,
  cursorsEnabled,
  activeCursor,
  onSetActiveCursor,
  onSetCursor,
  viewStart,
  viewEnd,
  onZoomAt,
  onZoomRange,
  onResetZoom,
  onPanSeconds,
  yScaleMode,
  yZoomRange,
  onZoomYRange,
  hoveredSignal,
  onHoverSignal,
  onToggleSignal,
  onOpenContextMenu,
  referenceSignals,
  referenceTime,
  digits = 'auto',
  rendererMode = 'auto',
  onDropSignal,
}: OverlayChartProps) {
  const canvasActive = isCanvasTraceActive(rendererMode);
  const padLeft = 68;
  const padRight = 24;
  const padTop = 20;
  const padBottom = 34;

  const [internalHoveredSignal, setInternalHoveredSignal] = useState<string | null>(null);
  const currentHoveredSignal = hoveredSignal !== undefined ? hoveredSignal : internalHoveredSignal;
  const setHovered = onHoverSignal || setInternalHoveredSignal;

  const plotW = Math.max(100, width - padLeft - padRight);
  const plotH = Math.max(100, height - padTop - padBottom);

  const svgRef = useRef<SVGSVGElement | null>(null);
  const [dragBox, setDragBox] = useState<{
    startX: number;
    startY: number;
    currentX: number;
    currentY: number;
  } | null>(null);

  const gridColor = theme === 'light' ? '#e2e8f0' : '#334155';
  const textColor = theme === 'light' ? '#64748b' : '#94a3b8';
  const zeroColor = theme === 'light' ? '#94a3b8' : '#64748b';
  const crosshairColor = theme === 'light' ? '#334155' : '#cbd5e1';

  const minT = viewStart;
  const maxT = viewEnd;

  const { globalMinY, globalMaxY } = useMemo(() => {
    let y0 = Infinity;
    let y1 = -Infinity;
    for (const name of activeSignals) {
      const arr = signals[name] || [];
      for (let i = 0; i < arr.length; i++) {
        const v = arr[i];
        if (v !== undefined && Number.isFinite(v)) {
          if (v < y0) y0 = v;
          if (v > y1) y1 = v;
        }
      }
      const refArr = referenceSignals?.[name];
      if (refArr) {
        for (let i = 0; i < refArr.length; i++) {
          const v = refArr[i];
          if (v !== undefined && Number.isFinite(v)) {
            if (v < y0) y0 = v;
            if (v > y1) y1 = v;
          }
        }
      }
    }
    if (!Number.isFinite(y0) || !Number.isFinite(y1)) {
      y0 = -1;
      y1 = 1;
    }
    if (y0 === y1) {
      y0 -= 1;
      y1 += 1;
    }
    const yPad = (y1 - y0) * 0.08;
    return { globalMinY: y0 - yPad, globalMaxY: y1 + yPad };
  }, [activeSignals, signals, referenceSignals]);

  const { sliceMinY, sliceMaxY } = useMemo(() => {
    let y0 = Infinity;
    let y1 = -Infinity;
    const i0 = sampleIndexAt(time, minT);
    const i1 = sampleIndexAt(time, maxT);
    const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
    const refWin = referenceSignals ? computeReferenceWindow(refT, minT, maxT) : null;
    for (const name of activeSignals) {
      const arr = signals[name] || [];
      for (let i = i0; i <= i1 && i < arr.length; i++) {
        const v = arr[i];
        if (v !== undefined && Number.isFinite(v)) {
          if (v < y0) y0 = v;
          if (v > y1) y1 = v;
        }
      }
      const refArr = referenceSignals?.[name];
      if (refArr && refWin) {
        for (let i = refWin.i0; i <= refWin.i1 && i < refArr.length; i++) {
          const v = refArr[i];
          if (v !== undefined && Number.isFinite(v)) {
            if (v < y0) y0 = v;
            if (v > y1) y1 = v;
          }
        }
      }
    }
    if (!Number.isFinite(y0) || !Number.isFinite(y1)) {
      y0 = -1;
      y1 = 1;
    }
    if (y0 === y1) {
      y0 -= 1;
      y1 += 1;
    }
    const yPad = (y1 - y0) * 0.08;
    return { sliceMinY: y0 - yPad, sliceMaxY: y1 + yPad };
  }, [time, signals, referenceSignals, referenceTime, activeSignals, minT, maxT]);

  const { minY, maxY } = useMemo(() => {
    if (yZoomRange) {
      return { minY: yZoomRange.min, maxY: yZoomRange.max };
    }
    if (yScaleMode === 'auto') {
      return { minY: sliceMinY, maxY: sliceMaxY };
    }
    return { minY: globalMinY, maxY: globalMaxY };
  }, [yZoomRange, yScaleMode, sliceMinY, sliceMaxY, globalMinY, globalMaxY]);

  useChartWheelZoom({
    svgRef,
    width,
    viewHeight: height,
    padLeft,
    plotW,
    t0: minT,
    t1: maxT,
    onZoomAt,
  });

  const {
    suppressClickRef,
    handleMouseMove,
    handleCursorDragStart,
    handleClick,
    handleContextMenu,
    startPanDrag,
  } = useChartInteractions({
    svgRef,
    width,
    viewHeight: height,
    padLeft,
    padRight,
    plotW,
    t0: minT,
    t1: maxT,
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
  });

  const mapX = useCallback(
    (t: number) => padLeft + ((t - minT) / (maxT - minT || 1)) * plotW,
    [padLeft, minT, maxT, plotW],
  );
  const mapY = useCallback(
    (v: number) => padTop + plotH - ((v - minY) / (maxY - minY || 1)) * plotH,
    [padTop, plotH, minY, maxY],
  );

  const { yTicks, yBaseLabel } = useMemo(() => {
    const res = computeAxisTicks(minY, maxY, 8, '', digits);
    return {
      yBaseLabel: res.baseLabel,
      yTicks: res.ticks.map((t) => ({ val: t.val, label: t.label, y: mapY(t.val) })),
    };
  }, [minY, maxY, mapY, digits]);

  const xTicks = useMemo(() => {
    const count = 10;
    const ticks = [];
    for (let i = 0; i <= count; i++) {
      const val = minT + (i / count) * (maxT - minT);
      ticks.push({ val, label: formatSignificant(val, 's', digits), x: mapX(val) });
    }
    return ticks;
  }, [minT, maxT, mapX, digits]);

  const centerTicks = useMemo(() => {
    const xMid = padLeft + plotW / 2;
    const yMid = padTop + plotH / 2;
    const ticks: { x1: number; y1: number; x2: number; y2: number }[] = [];

    for (let div = 0; div < 10; div++) {
      for (let sub = 1; sub < 5; sub++) {
        const x = padLeft + ((div + sub / 5) / 10) * plotW;
        ticks.push({ x1: x, y1: yMid - 3, x2: x, y2: yMid + 3 });
      }
    }

    for (let div = 0; div < 8; div++) {
      for (let sub = 1; sub < 5; sub++) {
        const y = padTop + ((div + sub / 5) / 8) * plotH;
        ticks.push({ x1: xMid - 3, y1: y, x2: xMid + 3, y2: y });
      }
    }

    return ticks;
  }, [padLeft, padTop, plotW, plotH]);

  const tracePaths = useMemo(() => {
    if (canvasActive) return [];
    const i0 = sampleIndexAt(time, minT);
    const i1 = sampleIndexAt(time, maxT);
    const maxBuckets = Math.max(400, Math.round(plotW));
    return activeSignals.map((name) => {
      const arr = signals[name] || [];
      return {
        name,
        path: buildEnvelopeSvgPath(time, arr, i0, i1, mapX, mapY, maxBuckets),
      };
    });
  }, [canvasActive, activeSignals, time, signals, minT, maxT, mapX, mapY, plotW]);

  const referencePaths = useMemo(() => {
    if (canvasActive || !referenceSignals) return [];
    const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
    const refWin = computeReferenceWindow(refT, minT, maxT);
    if (!refWin) return [];
    const maxBuckets = Math.max(400, Math.round(plotW));
    return activeSignals
      .filter((name) => Array.isArray(referenceSignals[name]) && referenceSignals[name].length > 0)
      .map((name) => ({
        name,
        path: buildEnvelopeSvgPath(refT, referenceSignals[name], refWin.i0, refWin.i1, mapX, mapY, maxBuckets),
      }));
  }, [canvasActive, referenceSignals, referenceTime, activeSignals, time, minT, maxT, mapX, mapY, plotW]);

  const traceBadges = useMemo(() => {
    if (activeSignals.length === 0 || time.length === 0) return [];
    const iEnd = sampleIndexAt(time, maxT);

    const list = activeSignals.map((name) => {
      const arr = signals[name] || [];
      let val = 0;
      if (arr.length > 0) {
        const startIdx = iEnd >= 0 && iEnd < arr.length ? iEnd : arr.length - 1;
        const candidate = arr[startIdx];
        if (Number.isFinite(candidate)) {
          val = candidate;
        } else {
          for (let j = startIdx - 1; j >= 0; j--) {
            if (Number.isFinite(arr[j])) {
              val = arr[j];
              break;
            }
          }
        }
      }
      const rawY = mapY(val);
      const clampedY = Math.max(padTop + 10, Math.min(height - padBottom - 10, rawY));
      return {
        name,
        color: colorOf(name),
        val,
        y: clampedY,
        targetY: clampedY,
      };
    });

    list.sort((a, b) => a.y - b.y);

    const minSpacing = 20;
    for (let i = 1; i < list.length; i++) {
      if (list[i].y - list[i - 1].y < minSpacing) {
        list[i].y = list[i - 1].y + minSpacing;
      }
    }
    const bottomBound = height - padBottom - 10;
    if (list.length > 0 && list[list.length - 1].y > bottomBound) {
      list[list.length - 1].y = bottomBound;
      for (let i = list.length - 2; i >= 0; i--) {
        if (list[i + 1].y - list[i].y < minSpacing) {
          list[i].y = list[i + 1].y - minSpacing;
        }
      }
    }

    return list;
  }, [activeSignals, signals, time, maxT, padTop, height, padBottom, mapY, colorOf]);

  const handlePointerDown = (e: ReactMouseEvent<SVGSVGElement>) => {
    if (e.button === 1 || (e.button === 0 && e.altKey)) {
      e.preventDefault();
      startPanDrag(e.currentTarget, e.clientX, false);
      return;
    }

    if (e.button === 0) {
      const svg = svgRef.current;
      if (!svg) return;
      const getSvgCoords = (clientX: number, clientY: number) => {
        const pt = clientToSvgCoords(svg, clientX, clientY, width, height);
        return {
          x: Math.max(padLeft, Math.min(width - padRight, pt.x)),
          y: Math.max(padTop, Math.min(height - padBottom, pt.y)),
        };
      };

      const startPt = getSvgCoords(e.clientX, e.clientY);
      const startSvgX = startPt.x;
      const startSvgY = startPt.y;
      let currentSvgX = startSvgX;
      let currentSvgY = startSvgY;
      suppressClickRef.current = false;

      const onMove = (ev: PointerEvent) => {
        const pt = getSvgCoords(ev.clientX, ev.clientY);
        currentSvgX = pt.x;
        currentSvgY = pt.y;
        if (Math.abs(currentSvgX - startSvgX) > 5 || Math.abs(currentSvgY - startSvgY) > 5) {
          suppressClickRef.current = true;
          setDragBox({
            startX: startSvgX,
            startY: startSvgY,
            currentX: currentSvgX,
            currentY: currentSvgY,
          });
        }
      };

      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        const dx = Math.abs(currentSvgX - startSvgX);
        const dy = Math.abs(currentSvgY - startSvgY);
        if (dx > 6 || dy > 6) {
          if (dx > 6) {
            const xA = Math.min(startSvgX, currentSvgX);
            const xB = Math.max(startSvgX, currentSvgX);
            const tA = minT + ((xA - padLeft) / plotW) * (maxT - minT);
            const tB = minT + ((xB - padLeft) / plotW) * (maxT - minT);
            onZoomRange(tA, tB);
          }
          if (dy > 12) {
            const yA = Math.min(startSvgY, currentSvgY);
            const yB = Math.max(startSvgY, currentSvgY);
            const vTop = maxY - ((yA - padTop) / plotH) * (maxY - minY);
            const vBottom = maxY - ((yB - padTop) / plotH) * (maxY - minY);
            const vMin = Math.min(vTop, vBottom);
            const vMax = Math.max(vTop, vBottom);
            if (vMax - vMin > 1e-12) {
              onZoomYRange({ min: vMin, max: vMax });
            }
          }
        }
        setDragBox(null);
      };

      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
    }
  };

  const canvasTraces = useMemo<CanvasTraceSpec[]>(() => {
    if (!canvasActive) return [];
    const list: CanvasTraceSpec[] = [];
    if (referenceSignals) {
      const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
      for (const name of activeSignals) {
        const refArr = referenceSignals[name];
        if (refArr && refArr.length > 0) {
          list.push({
            name: `ref-${name}`,
            values: refArr,
            time: refT,
            minY,
            maxY,
            color: colorOf(name),
            strokeWidth: 1.6,
            opacity: 0.45,
            dashed: true,
          });
        }
      }
    }
    for (const name of activeSignals) {
      const arr = signals[name] || [];
      const isHighlighted = currentHoveredSignal === name;
      const isDimmed = currentHoveredSignal !== null && !isHighlighted;
      list.push({
        name,
        values: arr,
        time,
        minY,
        maxY,
        color: colorOf(name),
        strokeWidth: isHighlighted ? 3.2 : 2.2,
        opacity: isDimmed ? 0.25 : 1,
      });
    }
    return list;
  }, [canvasActive, referenceSignals, referenceTime, activeSignals, signals, time, minY, maxY, colorOf, currentHoveredSignal]);

  const staticOverlayLayer = useMemo(
    () => (
      <>
        <rect width={width} height={height} className="waveform-bg" rx={8} />
        <rect
          x={padLeft}
          y={padTop}
          width={plotW}
          height={plotH}
          className="waveform-plot-area"
          rx={4}
        />

        <defs>
          <clipPath id="overlay-plot-clip">
            <rect x={padLeft} y={padTop} width={plotW} height={plotH} />
          </clipPath>
        </defs>

        {yBaseLabel && (
          <g className="axis-base-label" data-testid="axis-base-label">
            <rect
              x={2}
              y={Math.max(2, padTop - 16)}
              width={Math.min(padLeft - 6, Math.max(44, yBaseLabel.length * 6.0 + 8))}
              height={15}
              rx={3}
              fill="var(--chart-badge-bg)"
              stroke="var(--border)"
              strokeWidth={1}
            />
            <text
              x={6}
              y={Math.max(12, padTop - 5)}
              fill="var(--accent)"
              fontSize={9}
              fontWeight={700}
              fontFamily="monospace"
            >
              {yBaseLabel}
            </text>
          </g>
        )}

        {yTicks.map(({ label, y }, i) => (
          <g key={i}>
            <line
              x1={padLeft}
              y1={y}
              x2={width - padRight}
              y2={y}
              stroke={gridColor}
              strokeDasharray="2 3"
              strokeWidth={i === 4 ? 1.2 : 0.75}
            />
            <text
              x={padLeft - 8}
              y={y + 4}
              textAnchor="end"
              fill={textColor}
              fontSize={10}
              fontFamily="monospace"
            >
              {label}
            </text>
          </g>
        ))}

        {xTicks.map(({ label, x }, i) => (
          <g key={i}>
            <line
              x1={x}
              y1={padTop}
              x2={x}
              y2={height - padBottom}
              stroke={gridColor}
              strokeDasharray="2 3"
              strokeWidth={i === 5 ? 1.2 : 0.75}
            />
            <text
              x={x}
              y={height - padBottom + 16}
              fill={textColor}
              fontSize={10}
              fontWeight={600}
              textAnchor="middle"
              fontFamily="monospace"
            >
              {label}
            </text>
          </g>
        ))}

        {centerTicks.map((t, idx) => (
          <line
            key={`ct-${idx}`}
            x1={t.x1}
            y1={t.y1}
            x2={t.x2}
            y2={t.y2}
            stroke={gridColor}
            strokeWidth={1}
            opacity={0.65}
          />
        ))}

        {minY <= 0 && maxY >= 0 && (
          <line
            x1={padLeft}
            y1={mapY(0)}
            x2={width - padRight}
            y2={mapY(0)}
            stroke={zeroColor}
            strokeWidth={1.2}
          />
        )}

        {!canvasActive && (
          <g clipPath="url(#overlay-plot-clip)">
            {referencePaths.map(({ name, path }) => (
              <path
                key={`ref-${name}`}
                d={path}
                fill="none"
                stroke={colorOf(name)}
                strokeWidth={1.6}
                strokeDasharray="5 4"
                opacity={0.45}
                className="waveform-ref-trace"
              />
            ))}
            {tracePaths.map(({ name, path }) => {
              const color = colorOf(name);
              const isHighlighted = currentHoveredSignal === name;
              const isDimmed = currentHoveredSignal !== null && !isHighlighted;
              return (
                <path
                  key={name}
                  d={path}
                  fill="none"
                  stroke={color}
                  strokeWidth={isHighlighted ? 3.2 : 2.2}
                  opacity={isDimmed ? 0.25 : 1}
                  strokeLinejoin="round"
                  style={{ transition: 'opacity 0.15s ease, stroke-width 0.15s ease' }}
                />
              );
            })}
          </g>
        )}

        {traceBadges.map(({ name, color, y, targetY, val }) => {
          const isHovered = currentHoveredSignal === name;
          const isDimmed = currentHoveredSignal !== null && !isHovered;
          const displayName = name.length > 20 ? `${name.slice(0, 19)}…` : name;
          const badgeWidth = Math.max(46, Math.min(165, displayName.length * 7.2 + 20));
          const badgeHeight = 18;
          const badgeX = width - padRight - badgeWidth - 4;
          const badgeY = y - badgeHeight / 2;

          return (
            <g
              key={`trace-badge-${name}`}
              className={`trace-end-badge ${isHovered ? 'hovered' : ''}`}
              style={{ cursor: 'pointer', transition: 'opacity 0.15s ease' }}
              opacity={isDimmed ? 0.35 : 1}
              onMouseEnter={() => setHovered(name)}
              onMouseLeave={() => setHovered(null)}
              onClick={(e) => {
                e.stopPropagation();
                onToggleSignal?.(name);
              }}
            >
              <title>{`${name}: ${formatSignificant(val, '', digits)} (Click to toggle)`}</title>
              {Math.abs(y - targetY) > 2 && (
                <line
                  x1={width - padRight}
                  y1={targetY}
                  x2={width - padRight - 4}
                  y2={y}
                  stroke={color}
                  strokeWidth={1.2}
                  strokeDasharray="2 2"
                  opacity={0.7}
                />
              )}
              <polygon
                points={`${width - padRight},${targetY} ${width - padRight - 5},${targetY - 3} ${width - padRight - 5},${targetY + 3}`}
                fill={color}
              />
              <rect
                x={badgeX}
                y={badgeY}
                width={badgeWidth}
                height={badgeHeight}
                rx={4}
                fill={theme === 'light' ? 'rgba(255, 255, 255, 0.92)' : 'rgba(15, 23, 42, 0.92)'}
                stroke={color}
                strokeWidth={isHovered ? 2 : 1.2}
              />
              <circle cx={badgeX + 8} cy={y} r={3} fill={color} />
              <text
                x={badgeX + 15}
                y={y + 3.5}
                fill={color}
                fontSize={10}
                fontWeight={700}
                fontFamily="sans-serif"
              >
                {displayName}
              </text>
            </g>
          );
        })}
      </>
    ),
    [
      width,
      height,
      padLeft,
      padTop,
      padRight,
      padBottom,
      plotW,
      plotH,
      yTicks,
      yBaseLabel,
      xTicks,
      centerTicks,
      gridColor,
      textColor,
      zeroColor,
      minY,
      maxY,
      mapY,
      tracePaths,
      referencePaths,
      traceBadges,
      colorOf,
      currentHoveredSignal,
      setHovered,
      onToggleSignal,
      canvasActive,
      theme,
      digits,
    ],
  );

  const plotRects = useMemo(
    () => [{ x: padLeft, y: padTop, w: plotW, h: plotH }],
    [padLeft, padTop, plotW, plotH],
  );

  return (
    <div
      className="full-waveform-wrap"
      onDragOver={(e) => {
        if (onDropSignal && e.dataTransfer.types.includes('text/gecko-signal')) {
          e.preventDefault();
          e.dataTransfer.dropEffect = 'copy';
        }
      }}
      onDrop={(e) => {
        if (!onDropSignal) return;
        const sig = e.dataTransfer.getData('text/gecko-signal');
        if (sig) {
          e.preventDefault();
          onDropSignal(sig);
        }
      }}
    >
      <CanvasTraceLayer
        width={width}
        height={height}
        padLeft={padLeft}
        padTop={padTop}
        plotW={plotW}
        plotH={plotH}
        time={time}
        viewStart={minT}
        viewEnd={maxT}
        traces={canvasTraces}
        plotRects={plotRects}
        theme={theme}
        rendererMode={rendererMode}
      />
      <svg
        ref={svgRef}
        viewBox={`0 0 ${width} ${height}`}
        className={`full-waveform-svg${canvasActive ? ' canvas-traces-active' : ''}`}
        onMouseMove={handleMouseMove}
        onMouseLeave={() => onHoverIndex(null)}
        onClick={handleClick}
        onDoubleClick={onResetZoom}
        onContextMenu={(e) => handleContextMenu(e, true)}
        onPointerDown={handlePointerDown}
      >
        {staticOverlayLayer}

        {cursorsEnabled && cursorA !== null && time[cursorA] !== undefined && (
          <g className="cursor-line-a">
            <line
              x1={mapX(time[cursorA])}
              y1={padTop}
              x2={mapX(time[cursorA])}
              y2={height - padBottom}
              strokeWidth={1.5}
              pointerEvents="none"
              style={{ stroke: 'var(--accent)' }}
            />
            <line
              x1={mapX(time[cursorA])}
              y1={padTop}
              x2={mapX(time[cursorA])}
              y2={height - padBottom}
              stroke="transparent"
              strokeWidth={16}
              style={{ cursor: 'ew-resize', pointerEvents: 'auto' }}
              onPointerDown={(e) => handleCursorDragStart(e, 'A')}
            />
            <g
              className="cursor-handle cursor-handle-a"
              style={{ cursor: 'ew-resize', pointerEvents: 'auto', userSelect: 'none' }}
              onPointerDown={(e) => handleCursorDragStart(e, 'A')}
            >
              <rect
                x={mapX(time[cursorA]) - 16}
                y={padTop - 20}
                width={32}
                height={18}
                rx={4}
                style={{ fill: 'var(--accent)' }}
              />
              <text
                x={mapX(time[cursorA])}
                y={padTop - 7}
                fill="#ffffff"
                fontSize={10}
                fontWeight={800}
                textAnchor="middle"
              >
                A
              </text>
            </g>
          </g>
        )}

        {cursorsEnabled && cursorB !== null && time[cursorB] !== undefined && (
          <g className="cursor-line-b">
            <line
              x1={mapX(time[cursorB])}
              y1={padTop}
              x2={mapX(time[cursorB])}
              y2={height - padBottom}
              stroke="#f43f5e"
              strokeWidth={1.5}
              pointerEvents="none"
            />
            <line
              x1={mapX(time[cursorB])}
              y1={padTop}
              x2={mapX(time[cursorB])}
              y2={height - padBottom}
              stroke="transparent"
              strokeWidth={16}
              style={{ cursor: 'ew-resize', pointerEvents: 'auto' }}
              onPointerDown={(e) => handleCursorDragStart(e, 'B')}
            />
            <g
              className="cursor-handle cursor-handle-b"
              style={{ cursor: 'ew-resize', pointerEvents: 'auto', userSelect: 'none' }}
              onPointerDown={(e) => handleCursorDragStart(e, 'B')}
            >
              <rect
                x={mapX(time[cursorB]) - 16}
                y={padTop - 20}
                width={32}
                height={18}
                rx={4}
                fill="#e11d48"
              />
              <text
                x={mapX(time[cursorB])}
                y={padTop - 7}
                fill="#ffffff"
                fontSize={10}
                fontWeight={800}
                textAnchor="middle"
              >
                B
              </text>
            </g>
          </g>
        )}

        {dragBox &&
          (Math.abs(dragBox.currentX - dragBox.startX) > 5 ||
            Math.abs(dragBox.currentY - dragBox.startY) > 5) &&
          (() => {
            const bx = Math.min(dragBox.startX, dragBox.currentX);
            const by = Math.min(dragBox.startY, dragBox.currentY);
            const bw = Math.abs(dragBox.currentX - dragBox.startX);
            const bh = Math.abs(dragBox.currentY - dragBox.startY);
            const is2D = bh > 12;
            const tA = minT + ((bx - padLeft) / plotW) * (maxT - minT);
            const tB = minT + ((bx + bw - padLeft) / plotW) * (maxT - minT);
            const dt = tB - tA;

            return (
              <g pointerEvents="none">
                <rect
                  x={bx}
                  y={is2D ? by : padTop}
                  width={bw}
                  height={is2D ? bh : plotH}
                  fill="rgba(56, 189, 248, 0.22)"
                  style={{ stroke: 'var(--accent)' }}
                  strokeWidth={1.5}
                  strokeDasharray="4 3"
                />
                <rect
                  x={bx}
                  y={Math.max(padTop, (is2D ? by : padTop) - 22)}
                  width={is2D ? 160 : 130}
                  height={18}
                  rx={3}
                  style={{ fill: 'var(--accent)' }}
                  opacity={0.95}
                />
                <text
                  x={bx + 6}
                  y={Math.max(padTop, (is2D ? by : padTop) - 22) + 13}
                  fill="#ffffff"
                  fontSize={10}
                  fontWeight={700}
                >
                  {is2D ? '2D Box Zoom' : 'Time Zoom'} ({formatSignificant(dt, 's', digits)})
                </text>
              </g>
            );
          })()}

        {hoverIndex !== null && hoverIndex >= 0 && hoverIndex < time.length && (
          <g className="hover-crosshair" pointerEvents="none">
            <line
              x1={mapX(time[hoverIndex])}
              y1={padTop}
              x2={mapX(time[hoverIndex])}
              y2={height - padBottom}
              stroke={crosshairColor}
              strokeWidth={1}
              strokeDasharray="3 3"
            />
            <rect
              x={Math.max(padLeft, Math.min(width - padRight - 72, mapX(time[hoverIndex]) - 36))}
              y={height - padBottom + 4}
              width={72}
              height={18}
              rx={4}
              fill="#0f172a"
              stroke="#38bdf8"
              strokeWidth={1.2}
              className="hover-pill"
            />
            <text
              x={Math.max(padLeft + 36, Math.min(width - padRight - 36, mapX(time[hoverIndex])))}
              y={height - padBottom + 17}
              textAnchor="middle"
              fill="#38bdf8"
              fontSize={10.5}
              fontWeight={700}
              fontFamily="monospace"
              className="hover-text"
            >
              {formatSignificant(time[hoverIndex], 's', digits)}
            </text>
            {activeSignals.map((name) => {
              const val = signals[name]?.[hoverIndex];
              if (val === undefined) return null;
              const color = colorOf(name);
              return (
                <circle
                  key={name}
                  cx={mapX(time[hoverIndex])}
                  cy={mapY(val)}
                  r={4.5}
                  fill={color}
                  stroke="#ffffff"
                  strokeWidth={1.5}
                />
              );
            })}
          </g>
        )}
      </svg>

      {hoverIndex !== null && hoverIndex >= 0 && hoverIndex < time.length && (
        <WaveformTooltip
          time={time}
          hoverIndex={hoverIndex}
          activeSignals={activeSignals}
          signals={signals}
          colorOf={colorOf}
          digits={digits}
        />
      )}
    </div>
  );
}
