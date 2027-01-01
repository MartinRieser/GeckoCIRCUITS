// @vitest-environment jsdom
import { describe, expect, it, afterEach } from 'vitest';
import { cleanup, render } from '@testing-library/react';
import { computePixelColumns } from '../src/simulation/chartData';
import {
  CanvasTraceLayer,
  isCanvasTraceActive,
} from '../src/simulation/charts/CanvasTraceLayer';

afterEach(cleanup);

describe('computePixelColumns & CanvasTraceLayer', () => {
  it('decimates dense waveforms into per-pixel min/max envelopes preserving peaks', () => {
    const n = 2000;
    const time = Array.from({ length: n }, (_, i) => i * 1e-6);
    const values = time.map((_, i) => {
      if (i === 405) return 99.5;
      if (i === 408) return -42.5;
      return Math.sin(i * 0.05) * 5;
    });

    const cols = computePixelColumns(time, values, 0, (n - 1) * 1e-6, 100);
    expect(cols.length).toBeGreaterThan(10);
    expect(cols.length).toBeLessThanOrEqual(100);

    const bucket = cols.find((c) => c.maxV > 90);
    expect(bucket).toBeDefined();
    expect(bucket!.maxV).toBeCloseTo(99.5, 4);
    expect(bucket!.minV).toBeCloseTo(-42.5, 4);
  });

  it('handles empty and invalid spans cleanly, non-overlapping windows, and boundary interpolation', async () => {
    const { computeReferenceWindow } = await import('../src/simulation/chartData');
    expect(computePixelColumns([], [], 0, 1, 200)).toEqual([]);
    expect(computePixelColumns([0, 1], [1, 2], 1, 1, 200)).toEqual([]);
    // Non-overlapping window returns empty array instead of clamping edge points
    expect(computePixelColumns([0, 1, 2], [0, 5, 10], 5, 6, 200)).toEqual([]);

    // Zoomed interior window interpolates boundary crossings linearly
    const cols = computePixelColumns([0, 1, 2], [0, 10, 20], 0.5, 1.5, 100);
    expect(cols.length).toBeGreaterThan(0);
    expect(cols[0].minV).toBeCloseTo(5, 1);
    expect(cols[cols.length - 1].maxV).toBeCloseTo(15, 1);

    // computeReferenceWindow returns overlapping index bounds or null
    expect(computeReferenceWindow([0, 1, 2], 0.5, 1.5)).toEqual({ i0: 0, i1: 2 });
    expect(computeReferenceWindow([0, 1, 2], 3, 4)).toBeNull();
    expect(computeReferenceWindow([0, 1, 2], 1, 1)).toBeNull();
  });

  it('falls back to SVG safely in jsdom and honors explicit svg renderer mode', () => {
    expect(isCanvasTraceActive('svg')).toBe(false);
    // jsdom has no 2D context implementation by default, so auto/canvas fall back cleanly
    expect(isCanvasTraceActive('auto')).toBe(false);

    const { container } = render(
      <CanvasTraceLayer
        width={400}
        height={200}
        padLeft={40}
        padTop={10}
        plotW={340}
        plotH={160}
        time={[0, 1, 2]}
        viewStart={0}
        viewEnd={2}
        traces={[
          {
            name: 'V_out',
            values: [0, 5, 10],
            minY: 0,
            maxY: 10,
            color: '#60a5fa',
          },
        ]}
        rendererMode="svg"
      />,
    );
    expect(container.querySelector('canvas')).toBeNull();
  });

  it('scales DPR, clips, draws dashed reference traces, and avoids reallocating canvas dimensions on redraw', async () => {
    const { vi } = await import('vitest');
    const mockCtx = {
      setTransform: vi.fn(),
      clearRect: vi.fn(),
      fillRect: vi.fn(),
      save: vi.fn(),
      restore: vi.fn(),
      beginPath: vi.fn(),
      rect: vi.fn(),
      clip: vi.fn(),
      moveTo: vi.fn(),
      lineTo: vi.fn(),
      stroke: vi.fn(),
      setLineDash: vi.fn(),
      fillStyle: '',
      strokeStyle: '',
      lineWidth: 1,
      globalAlpha: 1,
      lineJoin: 'round',
      lineCap: 'round',
    };

    const origGetContext = HTMLCanvasElement.prototype.getContext;
    const origDpr = window.devicePixelRatio;
    const origWidthDesc = Object.getOwnPropertyDescriptor(HTMLCanvasElement.prototype, 'width');
    let widthWrites = 0;

    try {
      Object.defineProperty(window, 'devicePixelRatio', { value: 2, configurable: true });
      HTMLCanvasElement.prototype.getContext = vi.fn(
        () => mockCtx as unknown as CanvasRenderingContext2D,
      ) as unknown as typeof HTMLCanvasElement.prototype.getContext;

      if (origWidthDesc?.set && origWidthDesc?.get) {
        Object.defineProperty(HTMLCanvasElement.prototype, 'width', {
          configurable: true,
          get() {
            return origWidthDesc.get!.call(this);
          },
          set(val: number) {
            widthWrites++;
            origWidthDesc.set!.call(this, val);
          },
        });
      }

      vi.resetModules();
      const mod = await import('../src/simulation/charts/CanvasTraceLayer');
      expect(mod.isCanvasTraceActive('auto')).toBe(true);

      const props = {
        width: 400,
        height: 200,
        padLeft: 40,
        padTop: 10,
        plotW: 340,
        plotH: 160,
        time: [0, 1, 2],
        viewStart: 0,
        viewEnd: 2,
        plotRects: [{ x: 40, y: 10, w: 340, h: 160 }],
        traces: [
          {
            name: 'V_out',
            values: [0, 5, 10],
            minY: 0,
            maxY: 10,
            color: '#60a5fa',
            dashed: true,
          },
        ],
        rendererMode: 'auto' as const,
      };

      const { container, rerender } = render(<mod.CanvasTraceLayer {...props} />);
      const canvas = container.querySelector('canvas') as HTMLCanvasElement;
      expect(canvas).toBeTruthy();
      expect(canvas.width).toBe(800);
      expect(canvas.height).toBe(400);
      expect(mockCtx.setTransform).toHaveBeenCalledWith(2, 0, 0, 2, 0, 0);
      expect(mockCtx.clip).toHaveBeenCalled();
      expect(mockCtx.setLineDash).toHaveBeenCalled();
      expect(mockCtx.fillRect).toHaveBeenCalledWith(40, 10, 340, 160);

      const writesAfterFirstRender = widthWrites;
      rerender(
        <mod.CanvasTraceLayer
          {...props}
          traces={[{ ...props.traces[0], values: [0, 6, 12] }]}
        />,
      );
      expect(widthWrites).toBe(writesAfterFirstRender);

      // Typed-array inputs (Float64Array / Float32Array) render directly via scratch buffer
      mockCtx.moveTo.mockClear();
      mockCtx.lineTo.mockClear();
      rerender(
        <mod.CanvasTraceLayer
          {...props}
          time={new Float64Array([0, 1, 2])}
          traces={[
            {
              ...props.traces[0],
              values: new Float32Array([0, 6, 12]),
            },
          ]}
        />,
      );
      expect(mockCtx.moveTo).toHaveBeenCalledTimes(1);
      expect(mockCtx.lineTo.mock.calls.length).toBeGreaterThan(0);
      expect(widthWrites).toBe(writesAfterFirstRender);
    } finally {
      HTMLCanvasElement.prototype.getContext = origGetContext;
      Object.defineProperty(window, 'devicePixelRatio', { value: origDpr, configurable: true });
      if (origWidthDesc) {
        Object.defineProperty(HTMLCanvasElement.prototype, 'width', origWidthDesc);
      }
      vi.resetModules();
    }
  });
});
