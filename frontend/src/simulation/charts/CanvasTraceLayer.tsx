/**
 * High-speed DPR-scaled Canvas2D trace renderer using O(N) pixel-column
 * min/max decimation. Gracefully detects lack of 2D canvas support (e.g. jsdom)
 * so charts automatically fall back to SVG trace paths.
 */
import { useEffect, useRef } from 'react';
import { computePixelColumns } from '../chartData';

export type TraceRendererMode = 'auto' | 'canvas' | 'svg';

export interface CanvasTraceSpec {
  name: string;
  values: number[];
  time?: number[];
  minY: number;
  maxY: number;
  laneTop?: number;
  laneHeight?: number;
  color: string;
  strokeWidth?: number;
  opacity?: number;
  dashed?: boolean;
}

let cachedCanvas2DSupport: boolean | null = null;

export function supportsCanvas2D(): boolean {
  if (cachedCanvas2DSupport !== null) return cachedCanvas2DSupport;
  if (typeof document === 'undefined') {
    cachedCanvas2DSupport = false;
    return false;
  }
  try {
    const c = document.createElement('canvas');
    cachedCanvas2DSupport = typeof c.getContext === 'function' && c.getContext('2d') !== null;
  } catch {
    cachedCanvas2DSupport = false;
  }
  return cachedCanvas2DSupport;
}

export function isCanvasTraceActive(mode: TraceRendererMode = 'auto'): boolean {
  if (mode === 'svg') return false;
  return supportsCanvas2D();
}

export interface CanvasTraceLayerProps {
  width: number;
  height: number;
  padLeft: number;
  padTop: number;
  plotW: number;
  plotH: number;
  time: number[];
  viewStart: number;
  viewEnd: number;
  traces: CanvasTraceSpec[];
  rendererMode?: TraceRendererMode;
}

export function CanvasTraceLayer({
  width,
  height,
  padLeft,
  padTop,
  plotW,
  plotH,
  time,
  viewStart,
  viewEnd,
  traces,
  rendererMode = 'auto',
}: CanvasTraceLayerProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const active = isCanvasTraceActive(rendererMode);

  useEffect(() => {
    if (!active) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = typeof window !== 'undefined' ? Math.max(1, window.devicePixelRatio || 1) : 1;
    canvas.width = Math.max(1, Math.round(width * dpr));
    canvas.height = Math.max(1, Math.round(height * dpr));
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, width, height);

    for (const tr of traces) {
      const trTime = tr.time && tr.time.length > 0 ? tr.time : time;
      if (!trTime.length || !tr.values.length) continue;

      const laneTop = tr.laneTop ?? padTop;
      const laneH = tr.laneHeight ?? plotH;
      const cols = computePixelColumns(trTime, tr.values, viewStart, viewEnd, plotW);
      if (cols.length === 0) continue;

      const spanY = tr.maxY - tr.minY || 1;
      const mapY = (v: number) => laneTop + laneH - ((v - tr.minY) / spanY) * laneH;

      ctx.save();
      ctx.beginPath();
      ctx.rect(padLeft, laneTop, plotW, laneH);
      ctx.clip();

      ctx.strokeStyle = tr.color;
      ctx.lineWidth = tr.strokeWidth ?? 2;
      ctx.globalAlpha = tr.opacity ?? 1;
      ctx.lineJoin = 'round';
      ctx.setLineDash(tr.dashed ? [5, 4] : []);

      ctx.beginPath();
      for (let i = 0; i < cols.length; i++) {
        const c = cols[i];
        const px = padLeft + c.x + 0.5;
        const yFirst = mapY(c.firstV);
        const yMin = mapY(c.minV);
        const yMax = mapY(c.maxV);
        const yLast = mapY(c.lastV);
        if (i === 0) {
          ctx.moveTo(px, yFirst);
        } else {
          ctx.lineTo(px, yFirst);
        }
        if (Math.abs(yMax - yMin) > 0.5) {
          ctx.lineTo(px, yMax);
          ctx.lineTo(px, yMin);
        }
        ctx.lineTo(px, yLast);
      }
      ctx.stroke();
      ctx.restore();
    }
  }, [active, width, height, padLeft, padTop, plotW, plotH, time, viewStart, viewEnd, traces]);

  if (!active) return null;

  return (
    <canvas
      ref={canvasRef}
      data-testid="waveform-canvas-layer"
      className="waveform-canvas-layer"
      style={{
        position: 'absolute',
        inset: 0,
        width: '100%',
        height: '100%',
        pointerEvents: 'none',
      }}
    />
  );
}
