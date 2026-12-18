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

  it('handles empty and invalid spans cleanly', () => {
    expect(computePixelColumns([], [], 0, 1, 200)).toEqual([]);
    expect(computePixelColumns([0, 1], [1, 2], 1, 1, 200)).toEqual([]);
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
});
