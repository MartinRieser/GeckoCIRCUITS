/**
 * Full-Screen Multi-Graph (2 or 3 subplots) Waveform Chart extracted from ScopeViewTab.
 */
import { useMemo, useRef, useState } from 'react';
import type { PointerEvent as ReactPointerEvent } from 'react';
import { computeAxisTicks, formatSignificant, type ReadoutDigits } from '../axisFormat';
import { buildEnvelopeSvgPath, computeReferenceWindow } from '../chartData';
import {
  CanvasTraceLayer,
  isCanvasTraceActive,
  type CanvasTraceSpec,
  type TraceRendererMode,
} from './CanvasTraceLayer';
import { resolveSignalGraph } from '../scopes';
import {
  clientToSvgCoords,
  inferSignalUnit,
  sampleIndexAt,
  useChartInteractions,
  useChartWheelZoom,
} from './useChartInteractions';
import { WaveformTooltip } from './WaveformTooltip';

export interface MultiGraphChartProps {
  numGraphs: 2 | 3;
  width?: number;
  height?: number;
  time: number[];
  signals: Record<string, number[]>;
  activeSignals: string[];
  signalGraphs: Record<string, number>;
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
  hoveredSignal?: string | null;
  onHoverSignal?: (s: string | null) => void;
  onToggleSignal?: (s: string) => void;
  onOpenContextMenu?: (x: number, y: number, sampleIdx: number | null) => void;
  referenceSignals?: Record<string, number[]> | null;
  referenceTime?: number[] | null;
  digits?: ReadoutDigits;
  rendererMode?: TraceRendererMode;
  onDropSignalToGraph?: (signal: string, targetGraph: number) => void;
}

/** Splits traces across 2 or 3 independent Y-axis subplots sharing a synchronized X-axis. */
export function FullScreenMultiGraphChart({
  numGraphs,
  width = 1000,
  height = 480,
  time,
  signals,
  activeSignals,
  signalGraphs,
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
  hoveredSignal,
  onOpenContextMenu,
  referenceSignals,
  referenceTime,
  digits = 'auto',
  rendererMode = 'auto',
  onDropSignalToGraph,
}: MultiGraphChartProps) {
  const canvasActive = isCanvasTraceActive(rendererMode);
  const svgRef = useRef<SVGSVGElement | null>(null);
  const [dragBox, setDragBox] = useState<{ startX: number; currentX: number } | null>(null);

  const padLeft = 72;
  const padRight = 24;
  const padTop = 22;
  const padBottom = 34;
  const laneGap = 14;
  const count = numGraphs;
  const availableH = height - padTop - padBottom;
  const laneH = Math.max(42, Math.floor((availableH - (count - 1) * laneGap) / count));
  const totalH = Math.max(height, padTop + padBottom + count * (laneH + laneGap) - laneGap);
  const plotW = Math.max(100, width - padLeft - padRight);

  const textColor = theme === 'light' ? '#64748b' : '#94a3b8';
  const gridColor = theme === 'light' ? 'rgba(0, 0, 0, 0.06)' : 'rgba(255, 255, 255, 0.07)';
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

  const handlePointerDown = (e: ReactPointerEvent<SVGSVGElement>) => {
    if (e.button === 2) {
      startPanDrag(e.currentTarget, e.clientX, true);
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

  const layoutMode = numGraphs === 2 ? '2-graphs' : '3-graphs';
  const { graphData, timeTicks } = useMemo(() => {
    const iWin0 = sampleIndexAt(time, t0);
    const iWin1 = Math.min(sampleIndexAt(time, t1), time.length - 1);
    const refT = referenceTime && referenceTime.length > 0 ? referenceTime : time;
    const refWin = referenceSignals ? computeReferenceWindow(refT, t0, t1) : null;
    const maxBuckets = Math.max(400, Math.round(plotW));

    const data: {
      graphIdx: number;
      signals: string[];
      minY: number;
      maxY: number;
      paths: Record<string, string>;
      refPaths: Record<string, string>;
      primaryUnit: string;
      laneY: number;
      mapLaneY: (v: number) => number;
    }[] = [];

    for (let g = 1; g <= numGraphs; g++) {
      const gSignals = activeSignals.filter((s) => resolveSignalGraph(s, layoutMode, signalGraphs) === g);
      let y0 = Infinity;
      let y1 = -Infinity;
      const unitsCount: Record<string, number> = {};

      for (const name of gSignals) {
        const u = inferSignalUnit(name);
        if (u) unitsCount[u] = (unitsCount[u] || 0) + 1;
        const arr = signals[name] || [];
        for (let i = iWin0; i <= iWin1; i++) {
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
      const yPad = (y1 - y0) * 0.12;
      const minY = y0 - yPad;
      const maxY = y1 + yPad;

      const laneY = padTop + (g - 1) * (laneH + laneGap);
      const mapLaneY = (v: number) => laneY + laneH - ((v - minY) / (maxY - minY || 1)) * laneH;

      const paths: Record<string, string> = {};
      const refPaths: Record<string, string> = {};
      if (!canvasActive) {
        for (const name of gSignals) {
          const arr = signals[name] || [];
          paths[name] = buildEnvelopeSvgPath(time, arr, iWin0, iWin1, mapX, mapLaneY, maxBuckets);
          const refArr = referenceSignals?.[name];
          if (refArr && refArr.length > 0 && refWin) {
            refPaths[name] = buildEnvelopeSvgPath(refT, refArr, refWin.i0, refWin.i1, mapX, mapLaneY, maxBuckets);
          }
        }
      }

      let primaryUnit = '';
      let maxUnitCount = 0;
      for (const [u, cnt] of Object.entries(unitsCount)) {
        if (cnt > maxUnitCount) {
          maxUnitCount = cnt;
          primaryUnit = u;
        }
      }

      data.push({
        graphIdx: g,
        signals: gSignals,
        minY,
        maxY,
        paths,
        refPaths,
        primaryUnit,
        laneY,
        mapLaneY,
      });
    }

    const numTimeTicks = Math.max(4, Math.floor(plotW / 120));
    const ticks: number[] = [];
    for (let i = 0; i <= numTimeTicks; i++) {
      ticks.push(t0 + (i / numTimeTicks) * (t1 - t0));
    }

    return { graphData: data, timeTicks: ticks };
  }, [canvasActive, time, signals, referenceSignals, referenceTime, activeSignals, signalGraphs, layoutMode, numGraphs, t0, t1, plotW, padLeft, padTop, laneH, laneGap]);

  const staticMultiLayer = useMemo(
    () => (
      <>
        <rect width={width} height={totalH} className="waveform-bg" rx={8} />

        <defs>
          {graphData.map((gd) => (
            <clipPath key={`clip-${gd.graphIdx}`} id={`multi-graph-clip-${gd.graphIdx}`}>
              <rect x={padLeft} y={gd.laneY} width={plotW} height={laneH} />
            </clipPath>
          ))}
        </defs>

        {graphData.map((gd) => {
          const zeroY = gd.minY <= 0 && gd.maxY >= 0 ? gd.mapLaneY(0) : null;
          const yAxis = computeAxisTicks(gd.minY, gd.maxY, 2, gd.primaryUnit, digits);
          const minTickLabel = yAxis.ticks[0]?.label ?? formatSignificant(gd.minY, gd.primaryUnit, digits);
          const midTickLabel = yAxis.ticks[1]?.label ?? formatSignificant((gd.minY + gd.maxY) / 2, gd.primaryUnit, digits);
          const maxTickLabel = yAxis.ticks[yAxis.ticks.length - 1]?.label ?? formatSignificant(gd.maxY, gd.primaryUnit, digits);

          return (
            <g key={`graph-${gd.graphIdx}`} className="multi-graph-subplot">
              <rect
                x={padLeft}
                y={gd.laneY}
                width={plotW}
                height={laneH}
                className="waveform-plot-area"
                rx={4}
              />

              {[0.25, 0.5, 0.75].map((pct) => (
                <line
                  key={pct}
                  x1={padLeft}
                  y1={gd.laneY + pct * laneH}
                  x2={width - padRight}
                  y2={gd.laneY + pct * laneH}
                  stroke={gridColor}
                  strokeWidth={1}
                  strokeDasharray="2 3"
                />
              ))}

              {timeTicks.map((t, idx) => (
                <line
                  key={idx}
                  x1={mapX(t)}
                  y1={gd.laneY}
                  x2={mapX(t)}
                  y2={gd.laneY + laneH}
                  stroke={gridColor}
                  strokeWidth={1}
                  strokeDasharray="2 3"
                />
              ))}

              {zeroY !== null && (
                <line
                  x1={padLeft}
                  y1={zeroY}
                  x2={width - padRight}
                  y2={zeroY}
                  stroke={zeroColor}
                  strokeWidth={1}
                  strokeDasharray="3 3"
                />
              )}

              {yAxis.baseLabel && (
                <text
                  x={padLeft - 8}
                  y={gd.laneY - 3}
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
                y={gd.laneY + 12}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {maxTickLabel}
              </text>
              <text
                x={padLeft - 8}
                y={gd.laneY + laneH / 2 + 4}
                textAnchor="end"
                fill={textColor}
                fontSize={9.5}
                fontFamily="monospace"
              >
                {midTickLabel}
              </text>
              <text
                x={padLeft - 8}
                y={gd.laneY + laneH - 4}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {minTickLabel}
              </text>

              {!canvasActive &&
                gd.signals.map((name) => {
                  const color = colorOf(name);
                  const isHovered = hoveredSignal === name;
                  const refPath = gd.refPaths[name];
                  return (
                    <g key={name}>
                      {refPath && (
                        <path
                          d={refPath}
                          fill="none"
                          stroke={color}
                          strokeWidth={1.5}
                          strokeDasharray="5 4"
                          opacity={0.45}
                          clipPath={`url(#multi-graph-clip-${gd.graphIdx})`}
                          className="waveform-ref-trace"
                        />
                      )}
                      <path
                        d={gd.paths[name] || ''}
                        fill="none"
                        stroke={color}
                        strokeWidth={isHovered ? 2.6 : 1.8}
                        clipPath={`url(#multi-graph-clip-${gd.graphIdx})`}
                        style={{
                          transition: 'stroke-width 0.15s ease',
                          filter: isHovered ? `drop-shadow(0 0 4px ${color})` : undefined,
                        }}
                      />
                    </g>
                  );
                })}

              <text
                x={14}
                y={gd.laneY + 12}
                fill={textColor}
                fontSize={9}
                fontWeight={700}
                opacity={0.6}
              >
                G{gd.graphIdx}
              </text>

              {gd.signals.length === 0 && (
                <text
                  x={padLeft + plotW / 2}
                  y={gd.laneY + laneH / 2}
                  textAnchor="middle"
                  fill={textColor}
                  fontSize={11}
                  fontStyle="italic"
                >
                  (No traces in Graph {gd.graphIdx})
                </text>
              )}
            </g>
          );
        })}

        <g className="time-axis" pointerEvents="none">
          <line
            x1={padLeft}
            y1={totalH - padBottom}
            x2={width - padRight}
            y2={totalH - padBottom}
            stroke={gridColor}
            strokeWidth={1.5}
          />
          {timeTicks.map((t, idx) => (
            <g key={idx} transform={`translate(${mapX(t)}, ${totalH - padBottom})`}>
              <line x1={0} y1={0} x2={0} y2={4} stroke={textColor} strokeWidth={1} />
              <text
                x={0}
                y={15}
                textAnchor="middle"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {formatSignificant(t, 's', digits)}
              </text>
            </g>
          ))}
        </g>
      </>
    ),
    [
      width,
      totalH,
      padLeft,
      padRight,
      padBottom,
      plotW,
      laneH,
      graphData,
      timeTicks,
      gridColor,
      zeroColor,
      textColor,
      colorOf,
      hoveredSignal,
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
    for (const gd of graphData) {
      for (const name of gd.signals) {
        const color = colorOf(name);
        const isHovered = hoveredSignal === name;
        const refArr = referenceSignals?.[name];
        if (refArr && refArr.length > 0) {
          list.push({
            name: `ref-${name}`,
            values: refArr,
            time: refT,
            minY: gd.minY,
            maxY: gd.maxY,
            laneTop: gd.laneY,
            laneHeight: laneH,
            color,
            strokeWidth: 1.5,
            opacity: 0.45,
            dashed: true,
          });
        }
        list.push({
          name,
          values: signals[name] || [],
          time,
          minY: gd.minY,
          maxY: gd.maxY,
          laneTop: gd.laneY,
          laneHeight: laneH,
          color,
          strokeWidth: isHovered ? 2.6 : 1.8,
        });
      }
    }
    return list;
  }, [canvasActive, graphData, referenceSignals, referenceTime, time, colorOf, hoveredSignal, laneH, signals]);

  return (
    <div
      className="full-waveform-wrap"
      onDragOver={(e) => {
        if (e.dataTransfer.types.includes('text/gecko-signal')) {
          e.preventDefault();
          e.dataTransfer.dropEffect = 'copy';
        }
      }}
      onDrop={(e) => {
        const sig = e.dataTransfer.getData('text/gecko-signal');
        if (!sig) return;
        e.preventDefault();
        const svg = svgRef.current;
        if (!svg) return;
        const pt = clientToSvgCoords(svg, e.clientX, e.clientY, width, totalH);
        let targetG = 1;
        for (const gd of graphData) {
          if (pt.y >= gd.laneY && pt.y <= gd.laneY + laneH) {
            targetG = gd.graphIdx;
            break;
          }
        }
        onDropSignalToGraph?.(sig, targetG);
      }}
    >
      <CanvasTraceLayer
        width={width}
        height={totalH}
        padLeft={padLeft}
        padTop={padTop}
        plotW={plotW}
        plotH={Math.max(100, totalH - padTop - padBottom)}
        time={time}
        viewStart={t0}
        viewEnd={t1}
        traces={canvasTraces}
        plotRects={graphData.map((gd) => ({ x: padLeft, y: gd.laneY, w: plotW, h: laneH }))}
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
        onContextMenu={(e) => handleContextMenu(e, false)}
        onPointerDown={handlePointerDown}
      >
        {staticMultiLayer}

        {cursorsEnabled && cursorA !== null && cursorA >= 0 && cursorA < time.length && (
          <g className="cursor-a-group">
            <line
              x1={mapX(time[cursorA])}
              y1={padTop}
              x2={mapX(time[cursorA])}
              y2={totalH - padBottom}
              stroke="#0ea5e9"
              strokeWidth={1.5}
              pointerEvents="none"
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
                fill="#0ea5e9"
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

        {cursorsEnabled && cursorB !== null && cursorB >= 0 && cursorB < time.length && (
          <g className="cursor-b-group">
            <line
              x1={mapX(time[cursorB])}
              y1={padTop}
              x2={mapX(time[cursorB])}
              y2={totalH - padBottom}
              stroke="#e11d48"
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
              height={totalH - padTop - padBottom}
              fill="rgba(56, 189, 248, 0.22)"
              style={{ stroke: 'var(--accent)' }}
              strokeWidth={1.5}
              strokeDasharray="4 3"
            />
            <rect
              x={Math.min(dragBox.startX, dragBox.currentX)}
              y={padTop + 2}
              width={120}
              height={18}
              rx={3}
              style={{ fill: 'var(--accent)' }}
              opacity={0.9}
            />
            <text
              x={Math.min(dragBox.startX, dragBox.currentX) + 6}
              y={padTop + 15}
              fill="#ffffff"
              fontSize={10}
              fontWeight={700}
            >
              Time Zoom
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

            {graphData.map((gd) =>
              gd.signals.map((name) => {
                const val = signals[name]?.[hoverIndex];
                if (val === undefined) return null;
                const dotY = gd.mapLaneY(val);
                const color = colorOf(name);
                return (
                  <circle
                    key={name}
                    cx={mapX(time[hoverIndex])}
                    cy={dotY}
                    r={4}
                    fill={color}
                    stroke="#ffffff"
                    strokeWidth={1.5}
                  />
                );
              }),
            )}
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
