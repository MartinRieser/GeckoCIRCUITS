/**
 * High-speed DPR-scaled Canvas2D trace renderer using O(N) pixel-column
 * min/max decimation. Gracefully detects lack of 2D canvas support (e.g. jsdom)
 * so charts automatically fall back to SVG trace paths.
 */
import { useEffect, useRef, useState } from 'react';
import {
  computePixelColumnsInto,
  createPixelColumnScratch,
  type PixelColumnScratch,
} from '../chartData';

/** Trace rendering backend selection (`'auto'` uses Canvas2D when supported, else SVG). */
export type TraceRendererMode = 'auto' | 'canvas' | 'svg';

/** Single trace description rendered by {@link CanvasTraceLayer}. */
export interface CanvasTraceSpec {
  /** Signal or reference trace identifier. */
  name: string;
  /** Sample amplitude array. */
  values: ArrayLike<number>;
  /** Optional override time vector (e.g., for pinned reference runs). */
  time?: ArrayLike<number>;
  /** Lower Y-axis bound for this trace's lane. */
  minY: number;
  /** Upper Y-axis bound for this trace's lane. */
  maxY: number;
  /** Top Y pixel offset in the SVG viewBox (defaults to `padTop`). */
  laneTop?: number;
  /** Pixel height of the trace lane (defaults to `plotH`). */
  laneHeight?: number;
  /** Stroke CSS color. */
  color: string;
  /** Stroke width in logical SVG pixels (defaults to 2). */
  strokeWidth?: number;
  /** Trace opacity (defaults to 1). */
  opacity?: number;
  /** Whether to draw a dashed reference trace. */
  dashed?: boolean;
}

/** Rectangular plot-area descriptor painted behind traces on the Canvas2D layer. */
export interface CanvasPlotRect {
  x: number;
  y: number;
  w: number;
  h: number;
}

let cachedCanvas2DSupport: boolean | null = null;

/** Returns true when the current environment supports HTML5 Canvas 2D rendering. */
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

/** Returns true when Canvas2D trace rendering should be active for the requested mode. */
export function isCanvasTraceActive(mode: TraceRendererMode = 'auto'): boolean {
  if (mode === 'svg') return false;
  return supportsCanvas2D();
}

/** Props for {@link CanvasTraceLayer}. */
export interface CanvasTraceLayerProps {
  /** Logical SVG viewBox width in pixels. */
  width: number;
  /** Logical SVG viewBox height in pixels. */
  height: number;
  /** Left plot margin in logical pixels. */
  padLeft: number;
  /** Top plot margin in logical pixels. */
  padTop: number;
  /** Plot width in logical pixels. */
  plotW: number;
  /** Plot height in logical pixels. */
  plotH: number;
  /** Primary simulation time vector. */
  time: ArrayLike<number>;
  /** Visible horizontal window start time (s). */
  viewStart: number;
  /** Visible horizontal window end time (s). */
  viewEnd: number;
  /** Traces (including optional reference traces) to paint. */
  traces: CanvasTraceSpec[];
  /** Optional plot-area rectangles painted underneath traces so the SVG layer can stay transparent above. */
  plotRects?: CanvasPlotRect[];
  /** Theme ground used for plot-area fill fallback. */
  theme?: 'dark' | 'light';
  /** Renderer selection (`'auto'`, `'canvas'`, or `'svg'`). */
  rendererMode?: TraceRendererMode;
}

/**
 * DPR-scaled Canvas2D waveform layer synchronized to the parent SVG's viewBox
 * aspect-ratio box (`objectFit: 'contain'`, `zIndex: 1`), sitting beneath the
 * interactive SVG grid/cursor/crosshair layer (`zIndex: 2`).
 */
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
  plotRects,
  theme = 'dark',
  rendererMode = 'auto',
}: CanvasTraceLayerProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const scratchRef = useRef<PixelColumnScratch | null>(null);
  const active = isCanvasTraceActive(rendererMode);
  const [dpr, setDpr] = useState<number>(() =>
    typeof window !== 'undefined' ? Math.max(1, window.devicePixelRatio || 1) : 1,
  );

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;
    let mql: MediaQueryList | null = null;
    const onChange = () => {
      setDpr(Math.max(1, window.devicePixelRatio || 1));
    };
    try {
      mql = window.matchMedia(`(resolution: ${dpr}dppx)`);
      mql.addEventListener?.('change', onChange);
    } catch {
      /* matchMedia unsupported */
    }
    return () => {
      mql?.removeEventListener?.('change', onChange);
    };
  }, [dpr]);

  useEffect(() => {
    if (!active) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const targetW = Math.max(1, Math.round(width * dpr));
    const targetH = Math.max(1, Math.round(height * dpr));
    if (canvas.width !== targetW || canvas.height !== targetH) {
      canvas.width = targetW;
      canvas.height = targetH;
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.clearRect(0, 0, width, height);

    if (plotRects && plotRects.length > 0) {
      let plotFill = theme === 'light' ? '#ffffff' : '#080d1a';
      if (typeof window !== 'undefined' && typeof getComputedStyle === 'function') {
        const cssVal = getComputedStyle(document.documentElement)
          .getPropertyValue('--chart-plot-bg')
          .trim();
        if (cssVal) plotFill = cssVal;
      }
      ctx.save();
      ctx.fillStyle = plotFill;
      for (const r of plotRects) {
        ctx.fillRect(r.x, r.y, r.w, r.h);
      }
      ctx.restore();
    }

    const safePlotW = Number.isFinite(plotW) ? plotW : 1;
    const w = Math.max(1, Math.floor(safePlotW));
    if (!scratchRef.current) {
      scratchRef.current = createPixelColumnScratch(w);
    }
    const scratch = scratchRef.current;

    for (const tr of traces) {
      const trTime = tr.time && tr.time.length > 0 ? tr.time : time;
      if (!trTime.length || !tr.values.length) continue;

      const laneTop = tr.laneTop ?? padTop;
      const laneH = tr.laneHeight ?? plotH;
      const count = computePixelColumnsInto(trTime, tr.values, viewStart, viewEnd, w, scratch);
      if (count === 0) continue;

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

      const { minV, maxV, firstV, lastV, occupied } = scratch;
      ctx.beginPath();
      let started = false;
      for (let c = 0; c < w; c++) {
        if (occupied[c] === 0) continue;
        const px = padLeft + c + 0.5;
        const yFirst = mapY(firstV[c]);
        const yMin = mapY(minV[c]);
        const yMax = mapY(maxV[c]);
        const yLast = mapY(lastV[c]);
        if (!started) {
          ctx.moveTo(px, yFirst);
          started = true;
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
  }, [active, dpr, width, height, padLeft, padTop, plotW, plotH, time, viewStart, viewEnd, traces, plotRects, theme]);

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
        objectFit: 'contain',
        objectPosition: 'center',
        zIndex: 1,
        pointerEvents: 'none',
      }}
    />
  );
}
