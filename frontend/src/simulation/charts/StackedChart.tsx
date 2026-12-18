/**
 * Full-Screen Stacked Subplots Waveform Chart extracted from ScopeViewTab.
 */
import { useMemo, useRef, useState } from 'react';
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

export interface StackedChartProps {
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
  onOpenContextMenu?: (x: number, y: number, sampleIdx: number | null) => void;
  referenceSignals?: Record<string, number[]> | null;
  referenceTime?: number[] | null;
  digits?: ReadoutDigits;
  rendererMode?: TraceRendererMode;
  onDropSignal?: (signal: string) => void;
}

/** Plots each active signal in its own vertically stacked lane with independent auto-scaling. */
export function FullScreenStackedChart({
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
  onOpenContextMenu,
  referenceSignals,
  referenceTime,
  digits = 'auto',
  rendererMode = 'auto',
  onDropSignal,
}: StackedChartProps) {
  const canvasActive = isCanvasTraceActive(rendererMode);
  const svgRef = useRef<SVGSVGElement | null>(null);
  const [dragBox, setDragBox] = useState<{ startX: number; currentX: number } | null>(null);
  const padLeft = 68;
  const padRight = 24;
  const padTop = 20;
  const padBottom = 30;
  const laneGap = 12;
  const count = activeSignals.length || 1;
  const availableH = height - padTop - padBottom;
  const laneH = Math.max(64, Math.floor((availableH - (count - 1) * laneGap) / count));
  const totalH = Math.max(height, padTop + padBottom + count * (laneH + laneGap) - laneGap);
  const plotW = Math.max(100, width - padLeft - padRight);
  const plotH = totalH - padTop - padBottom;

  const textColor = theme === 'light' ? '#64748b' : '#94a3b8';
  const zeroColor = theme === 'light' ? '#cbd5e1' : '#475569';
  const crosshairColor = theme === 'light' ? '#334155' : '#cbd5e1';

  const t0 = viewStart;
  const t1 = viewEnd;
  const mapX = (t: number) => padLeft + ((t - t0) / (t1 - t0 || 1)) * plotW;

  useChartWheelZoom({
    svgRef,
    width,
    viewHeight: totalH,
    padLeft,
    plotW,
    t0,
    t1,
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
    viewHeight: totalH,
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
  });

  const handlePointerDown = (e: ReactMouseEvent<SVGSVGElement>) => {
    if (e.button === 1 || (e.button === 0 && e.altKey)) {
      e.preventDefault();
      startPanDrag(e.currentTarget, e.clientX, false);
      return;
    }

    if (e.button === 0) {
      const svg = svgRef.current;
      if (!svg) return;
      const getSvgX = (clientX: number, clientY: number) => {
        const sx = clientToSvgCoords(svg, clientX, clientY, width, totalH).x;
        return Math.max(padLeft, Math.min(width - padRight, sx));
      };

      const startSvgX = getSvgX(e.clientX, e.clientY);
      let currentSvgX = startSvgX;
      suppressClickRef.current = false;

      const onMove = (ev: PointerEvent) => {
        currentSvgX = getSvgX(ev.clientX, ev.clientY);
        if (Math.abs(currentSvgX - startSvgX) > 5) {
          suppressClickRef.current = true;
          setDragBox({ startX: startSvgX, currentX: currentSvgX });
        }
      };

      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        if (Math.abs(currentSvgX - startSvgX) > 5) {
          const xA = Math.min(startSvgX, currentSvgX);
          const xB = Math.max(startSvgX, currentSvgX);
          const tA = t0 + ((xA - padLeft) / plotW) * (t1 - t0);
          const tB = t0 + ((xB - padLeft) / plotW) * (t1 - t0);
          onZoomRange(tA, tB);
        }
        setDragBox(null);
      };

      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
    }
  };

  const { signalMinMax, lanePaths, refLanePaths } = useMemo(() => {
    const mm: Record<string, { min: number; max: number }> = {};
    const paths: Record<string, string> = {};
    const refPaths: Record<string, string> = {};

    const iWin0 = sampleIndexAt(time, t0);
    const iWin1 = Math.min(sampleIndexAt(time, t1), time.length - 1);
    const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
    const refWin = referenceSignals ? computeReferenceWindow(refT, t0, t1) : null;
    const maxBuckets = Math.max(400, Math.round(plotW));

    for (let k = 0; k < activeSignals.length; k++) {
      const name = activeSignals[k];
      const arr = signals[name] || [];
      const refArr = referenceSignals?.[name];
      const laneY = padTop + k * (laneH + laneGap);

      let y0 = Infinity;
      let y1 = -Infinity;
      for (let i = iWin0; i <= iWin1; i++) {
        const v = arr[i];
        if (v !== undefined && Number.isFinite(v)) {
          if (v < y0) y0 = v;
          if (v > y1) y1 = v;
        }
      }
      if (refArr && refWin) {
        for (let i = refWin.i0; i <= refWin.i1 && i < refArr.length; i++) {
          const v = refArr[i];
          if (v !== undefined && Number.isFinite(v)) {
            if (v < y0) y0 = v;
            if (v > y1) y1 = v;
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
      const yPad = (y1 - y0) * 0.1;
      const minY = y0 - yPad;
      const maxY = y1 + yPad;
      mm[name] = { min: minY, max: maxY };

      if (!canvasActive) {
        const mapLaneY = (v: number) =>
          laneY + laneH - ((v - minY) / (maxY - minY || 1)) * laneH;

        paths[name] = buildEnvelopeSvgPath(time, arr, iWin0, iWin1, mapX, mapLaneY, maxBuckets);
        if (refArr && refArr.length > 0 && refWin) {
          refPaths[name] = buildEnvelopeSvgPath(refT, refArr, refWin.i0, refWin.i1, mapX, mapLaneY, maxBuckets);
        }
      }
    }

    return { signalMinMax: mm, lanePaths: paths, refLanePaths: refPaths };
  }, [canvasActive, time, signals, referenceSignals, referenceTime, activeSignals, t0, t1, plotW, padLeft, padTop, laneH, laneGap]);

  const staticStackedLayer = useMemo(
    () => (
      <>
        <rect width={width} height={totalH} className="waveform-bg" rx={8} />

        <defs>
          <clipPath id="stacked-plot-clip">
            <rect x={padLeft} y={padTop} width={plotW} height={totalH - padTop - padBottom} />
          </clipPath>
        </defs>

        {activeSignals.map((name, i) => {
          const laneY = padTop + i * (laneH + laneGap);
          const color = colorOf(name);
          const path = lanePaths[name];
          const mm = signalMinMax[name] || { min: 0, max: 1 };
          const yAxis = computeAxisTicks(mm.min, mm.max, 2, '', digits);
          const minTickLabel = yAxis.ticks[0]?.label ?? formatSignificant(mm.min, '', digits);
          const maxTickLabel = yAxis.ticks[yAxis.ticks.length - 1]?.label ?? formatSignificant(mm.max, '', digits);
          const zeroY =
            mm.min <= 0 && mm.max >= 0
              ? laneY + laneH - ((0 - mm.min) / (mm.max - mm.min || 1)) * laneH
              : null;

          return (
            <g key={name} className="stacked-lane">
              <rect
                x={padLeft}
                y={laneY}
                width={plotW}
                height={laneH}
                className="waveform-plot-area"
                rx={4}
              />

              {zeroY !== null && (
                <line
                  x1={padLeft}
                  y1={zeroY}
                  x2={width - padRight}
                  y2={zeroY}
                  stroke={zeroColor}
                  strokeWidth={1}
                />
              )}

              {yAxis.baseLabel && (
                <text
                  x={padLeft - 8}
                  y={laneY - 3}
                  textAnchor="end"
                  fill="var(--accent)"
                  fontSize={8.5}
                  fontWeight={700}
                  fontFamily="monospace"
                >
                  {yAxis.baseLabel}
                </text>
              )}
              <text
                x={padLeft - 8}
                y={laneY + 12}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {maxTickLabel}
              </text>
              <text
                x={padLeft - 8}
                y={laneY + laneH - 2}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {minTickLabel}
              </text>

              <rect
                x={padLeft + 8}
                y={laneY + 8}
                width={Math.min(120, name.length * 8 + 16)}
                height={18}
                rx={3}
                fill={theme === 'light' ? 'rgba(255,255,255,0.85)' : 'rgba(15,23,42,0.85)'}
              />
              <text
                x={padLeft + 14}
                y={laneY + 21}
                fill={color}
                fontSize={11}
                fontWeight={700}
              >
                {name}
              </text>

              {!canvasActive && (
                <g clipPath="url(#stacked-plot-clip)">
                  {refLanePaths[name] && (
                    <path
                      d={refLanePaths[name]}
                      fill="none"
                      stroke={color}
                      strokeWidth={1.6}
                      strokeDasharray="5 4"
                      opacity={0.45}
                      className="waveform-ref-trace"
                    />
                  )}
                  {path && (
                    <path
                      d={path}
                      fill="none"
                      stroke={color}
                      strokeWidth={2.0}
                      strokeLinejoin="round"
                    />
                  )}
                </g>
              )}
            </g>
          );
        })}

        <text
          x={padLeft}
          y={totalH - 12}
          textAnchor="start"
          fill={textColor}
          fontSize={11}
          fontFamily="monospace"
        >
          {formatSignificant(t0, 's', digits)}
        </text>
        <text
          x={padLeft + plotW / 2}
          y={totalH - 12}
          textAnchor="middle"
          fill={textColor}
          fontSize={11}
          fontFamily="monospace"
        >
          {formatSignificant((t0 + t1) / 2, 's', digits)}
        </text>
        <text
          x={width - padRight}
          y={totalH - 12}
          textAnchor="end"
          fill={textColor}
          fontSize={11}
          fontFamily="monospace"
        >
          {formatSignificant(t1, 's', digits)}
        </text>
      </>
    ),
    [
      width,
      totalH,
      padLeft,
      padRight,
      padTop,
      padBottom,
      plotW,
      laneH,
      laneGap,
      activeSignals,
      colorOf,
      lanePaths,
      refLanePaths,
      signalMinMax,
      zeroColor,
      textColor,
      theme,
      digits,
      canvasActive,
      t0,
      t1,
    ],
  );

  const canvasTraces = useMemo<CanvasTraceSpec[]>(() => {
    if (!canvasActive) return [];
    const list: CanvasTraceSpec[] = [];
    const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
    activeSignals.forEach((name, k) => {
      const laneY = padTop + k * (laneH + laneGap);
      const mm = signalMinMax[name] || { min: 0, max: 1 };
      const color = colorOf(name);
      const refArr = referenceSignals?.[name];
      if (refArr && refArr.length > 0) {
        list.push({
          name: `ref-${name}`,
          values: refArr,
          time: refT,
          minY: mm.min,
          maxY: mm.max,
          laneTop: laneY,
          laneHeight: laneH,
          color,
          strokeWidth: 1.6,
          opacity: 0.45,
          dashed: true,
        });
      }
      list.push({
        name,
        values: signals[name] || [],
        time,
        minY: mm.min,
        maxY: mm.max,
        laneTop: laneY,
        laneHeight: laneH,
        color,
        strokeWidth: 2,
      });
    });
    return list;
  }, [canvasActive, referenceSignals, referenceTime, activeSignals, padTop, laneH, laneGap, signalMinMax, colorOf, signals, time]);

  const plotRects = useMemo(
    () =>
      activeSignals.map((_, i) => ({
        x: padLeft,
        y: padTop + i * (laneH + laneGap),
        w: plotW,
        h: laneH,
      })),
    [activeSignals, padLeft, padTop, laneH, laneGap, plotW],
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
        height={totalH}
        padLeft={padLeft}
        padTop={padTop}
        plotW={plotW}
        plotH={plotH}
        time={time}
        viewStart={t0}
        viewEnd={t1}
        traces={canvasTraces}
        plotRects={plotRects}
        theme={theme}
        rendererMode={rendererMode}
      />
      <svg
        ref={svgRef}
        viewBox={`0 0 ${width} ${totalH}`}
        className={`full-waveform-svg${canvasActive ? ' canvas-traces-active' : ''}`}
        onMouseMove={handleMouseMove}
        onMouseLeave={() => onHoverIndex(null)}
        onClick={handleClick}
        onDoubleClick={onResetZoom}
        onContextMenu={(e) => handleContextMenu(e, true)}
        onPointerDown={handlePointerDown}
      >
        {staticStackedLayer}

        {cursorsEnabled && cursorA !== null && time[cursorA] !== undefined && (
          <g className="cursor-line-a">
            <line
              x1={mapX(time[cursorA])}
              y1={padTop}
              x2={mapX(time[cursorA])}
              y2={totalH - padBottom}
              strokeWidth={1.5}
              pointerEvents="none"
              style={{ stroke: 'var(--accent)' }}
            />
            <line
              x1={mapX(time[cursorA])}
              y1={padTop}
              x2={mapX(time[cursorA])}
              y2={totalH - padBottom}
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
              y2={totalH - padBottom}
              stroke="#f43f5e"
              strokeWidth={1.5}
              pointerEvents="none"
            />
            <line
              x1={mapX(time[cursorB])}
              y1={padTop}
              x2={mapX(time[cursorB])}
              y2={totalH - padBottom}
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

        {dragBox && Math.abs(dragBox.currentX - dragBox.startX) > 5 && (
          <g pointerEvents="none">
            <rect
              x={Math.min(dragBox.startX, dragBox.currentX)}
              y={padTop}
              width={Math.abs(dragBox.currentX - dragBox.startX)}
              height={plotH}
              fill="rgba(56, 189, 248, 0.22)"
              style={{ stroke: 'var(--accent)' }}
              strokeWidth={1.5}
              strokeDasharray="4 3"
            />
            <rect
              x={Math.min(dragBox.startX, dragBox.currentX)}
              y={padTop + 4}
              width={Math.min(140, Math.abs(dragBox.currentX - dragBox.startX))}
              height={18}
              rx={3}
              style={{ fill: 'var(--accent)' }}
              opacity={0.9}
            />
            <text
              x={Math.min(dragBox.startX, dragBox.currentX) + 6}
              y={padTop + 16}
              fill="#ffffff"
              fontSize={10}
              fontWeight={700}
            >
              Drag to Zoom
            </text>
          </g>
        )}

        {hoverIndex !== null && hoverIndex >= 0 && hoverIndex < time.length && (
          <g className="hover-crosshair" pointerEvents="none">
            <line
              x1={mapX(time[hoverIndex])}
              y1={padTop}
              x2={mapX(time[hoverIndex])}
              y2={totalH - padBottom}
              stroke={crosshairColor}
              strokeWidth={1}
              strokeDasharray="3 3"
            />
            <rect
              x={Math.max(padLeft, Math.min(width - padRight - 72, mapX(time[hoverIndex]) - 36))}
              y={totalH - padBottom + 4}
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
              y={totalH - padBottom + 17}
              textAnchor="middle"
              fill="#38bdf8"
              fontSize={10.5}
              fontWeight={700}
              fontFamily="monospace"
              className="hover-text"
            >
              {formatSignificant(time[hoverIndex], 's', digits)}
            </text>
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
