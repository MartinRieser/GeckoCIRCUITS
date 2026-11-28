/**
 * Full-Screen Stacked Subplots Waveform Chart extracted from ScopeViewTab.
 */
import { useMemo, useRef, useState } from 'react';
import type { MouseEvent as ReactMouseEvent } from 'react';
import { formatEngineeringValue } from '../../model/componentSchema';
import { buildEnvelopeSvgPath } from '../chartData';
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
}: StackedChartProps) {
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

  const { signalMinMax, lanePaths } = useMemo(() => {
    const mm: Record<string, { min: number; max: number }> = {};
    const paths: Record<string, string> = {};

    const iWin0 = sampleIndexAt(time, t0);
    const iWin1 = Math.min(sampleIndexAt(time, t1), time.length - 1);
    const maxBuckets = Math.max(400, Math.round(plotW));

    for (let k = 0; k < activeSignals.length; k++) {
      const name = activeSignals[k];
      const arr = signals[name] || [];
      const laneY = padTop + k * (laneH + laneGap);

      let y0 = Infinity;
      let y1 = -Infinity;
      for (let i = iWin0; i <= iWin1; i++) {
        const v = arr[i];
        if (v !== undefined) {
          if (v < y0) y0 = v;
          if (v > y1) y1 = v;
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

      const mapLaneY = (v: number) =>
        laneY + laneH - ((v - minY) / (maxY - minY || 1)) * laneH;

      paths[name] = buildEnvelopeSvgPath(time, arr, iWin0, iWin1, mapX, mapLaneY, maxBuckets);
    }

    return { signalMinMax: mm, lanePaths: paths };
  }, [time, signals, activeSignals, t0, t1, plotW, padLeft, padTop, laneH, laneGap]);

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

              <text
                x={padLeft - 8}
                y={laneY + 12}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {formatEngineeringValue(mm.max, '')}
              </text>
              <text
                x={padLeft - 8}
                y={laneY + laneH - 2}
                textAnchor="end"
                fill={textColor}
                fontSize={10}
                fontFamily="monospace"
              >
                {formatEngineeringValue(mm.min, '')}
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

              <g clipPath="url(#stacked-plot-clip)">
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
          {formatEngineeringValue(t0, 's')}
        </text>
        <text
          x={padLeft + plotW / 2}
          y={totalH - 12}
          textAnchor="middle"
          fill={textColor}
          fontSize={11}
          fontFamily="monospace"
        >
          {formatEngineeringValue((t0 + t1) / 2, 's')}
        </text>
        <text
          x={width - padRight}
          y={totalH - 12}
          textAnchor="end"
          fill={textColor}
          fontSize={11}
          fontFamily="monospace"
        >
          {formatEngineeringValue(t1, 's')}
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
      signalMinMax,
      zeroColor,
      textColor,
      theme,
      t0,
      t1,
    ],
  );

  return (
    <div className="full-waveform-wrap">
      <svg
        ref={svgRef}
        viewBox={`0 0 ${width} ${totalH}`}
        className="full-waveform-svg"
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
              {formatEngineeringValue(time[hoverIndex], 's')}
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
        />
      )}
    </div>
  );
}
