import { describe, it, expect } from 'vitest';
import {
  mapSimulationResults,
  computeSignalStats,
  buildEnvelopeSvgPath,
  computePixelColumns,
  computePixelColumnsInto,
  createPixelColumnScratch,
  type PixelColumnSample,
  type PixelColumnScratch,
} from '../src/simulation/chartData';

describe('mapSimulationResults', () => {
  it('returns empty chart data for null or empty results', () => {
    expect(mapSimulationResults(null)).toEqual({
      signalNames: [],
      timeArray: [],
      signalStats: {},
    });
    expect(mapSimulationResults({})).toEqual({
      signalNames: [],
      timeArray: [],
      signalStats: {},
    });
  });

  it('splits the time vector from signal traces and keeps insertion order', () => {
    const { signalNames, timeArray } = mapSimulationResults({
      time: [0, 1e-6, 2e-6],
      V_out: [0.0, 0.5, 1.0],
      I_in: [1.0, 1.0, 1.0],
    });

    expect(signalNames).toEqual(['V_out', 'I_in']);
    expect(timeArray).toEqual([0, 1e-6, 2e-6]);
  });

  it('computes min/max/pkpk/rms per signal', () => {
    const { signalStats } = mapSimulationResults({
      time: [0, 1, 2, 3],
      sine: [0, 1, 0, -1],
      const: [2, 2, 2, 2],
    });

    expect(signalStats['sine']).toEqual({
      min: -1,
      max: 1,
      pkpk: 2,
      mean: 0,
      rms: Math.sqrt(0.5),
    });
    expect(signalStats['const']).toMatchObject({ min: 2, max: 2, pkpk: 0, rms: 2 });
  });

  it('skips statistics for empty signal arrays', () => {
    const { signalStats } = mapSimulationResults({
      time: [0],
      ghost: [],
    });

    expect(signalStats['ghost']).toBeUndefined();
    expect(computeSignalStats([])).toBeNull();
  });

  it('excludes reference ground signals like /0, 0, and gnd', () => {
    const { signalNames } = mapSimulationResults({
      time: [0, 1],
      '/0': [0, 0],
      '0': [0, 0],
      '/gnd': [0, 0],
      'GND': [0, 0],
      v_out: [10, 10],
      i_L: [5, 5],
    });

    expect(signalNames).toEqual(['v_out', 'i_L']);
  });
});

describe('buildEnvelopeSvgPath', () => {
  it('returns empty string for empty or inverted ranges', () => {
    expect(buildEnvelopeSvgPath([], [], 0, 0, (t) => t, (v) => v)).toBe('');
    expect(buildEnvelopeSvgPath([0, 1], [10, 20], 1, 0, (t) => t, (v) => v)).toBe('');
  });

  it('emits exact samples when slice length is within twice maxBuckets', () => {
    const path = buildEnvelopeSvgPath([0, 1, 2], [10, 25, 15], 0, 2, (t) => t * 10, (v) => v, 50);
    expect(path).toBe('M 0 10 L 10 25 L 20 15');
  });

  it('preserves narrow 1-sample switching spikes and valleys in chronological order while bounding path size', () => {
    const n = 50_000;
    const time = Array.from({ length: n }, (_, i) => i);
    const values = new Array<number>(n).fill(12);
    // Inject a 1-sample positive overshoot spike and negative dip inside the same bucket
    values[12_345] = 1000;
    values[12_340] = -40;

    const path = buildEnvelopeSvgPath(time, values, 0, n - 1, (t) => t, (v) => v, 500);
    const segments = path.split(' L ');
    expect(segments.length).toBeLessThanOrEqual(500 * 2 + 2);
    expect(path).toContain('12340 -40');
    expect(path).toContain('12345 1000');
    // Chronological order preserved: negative valley (12340) appears before positive spike (12345)
    expect(path.indexOf('12340 -40')).toBeLessThan(path.indexOf('12345 1000'));
  });
});

function materializeScratch(scratch: PixelColumnScratch, plotWidth: number): PixelColumnSample[] {
  const w = Math.max(1, Math.floor(plotWidth));
  const out: PixelColumnSample[] = [];
  for (let c = 0; c < w; c++) {
    if (scratch.occupied[c] === 1) {
      out.push({
        x: c,
        minV: scratch.minV[c],
        maxV: scratch.maxV[c],
        firstV: scratch.firstV[c],
        lastV: scratch.lastV[c],
      });
    }
  }
  return out;
}

function assertBitIdenticalColumns(actual: PixelColumnSample[], expected: PixelColumnSample[]): void {
  expect(actual.length).toBe(expected.length);
  for (let i = 0; i < expected.length; i++) {
    expect(actual[i].x).toBe(expected[i].x);
    expect(Object.is(actual[i].minV, expected[i].minV)).toBe(true);
    expect(Object.is(actual[i].maxV, expected[i].maxV)).toBe(true);
    expect(Object.is(actual[i].firstV, expected[i].firstV)).toBe(true);
    expect(Object.is(actual[i].lastV, expected[i].lastV)).toBe(true);
  }
}

describe('computePixelColumnsInto & computePixelColumns', () => {
  it('matches bit-identically on constant signals including -0', () => {
    const time = [0, 1, 2, 3, 4, 5];
    const values = [42.25, 42.25, 42.25, 42.25, 42.25, 42.25];
    const scratch = createPixelColumnScratch(10);

    const count = computePixelColumnsInto(time, values, 0, 5, 10, scratch);
    const fromScratch = materializeScratch(scratch, 10);
    const fromWrapper = computePixelColumns(time, values, 0, 5, 10);

    expect(count).toBe(fromWrapper.length);
    expect(scratch.count).toBe(count);
    assertBitIdenticalColumns(fromScratch, fromWrapper);
    expect(fromScratch.every((c) => c.minV === 42.25 && c.maxV === 42.25)).toBe(true);

    // Negative zero bit pattern preserved identically in Float64Array
    const negZero = [0, 1, 2].map(() => -0);
    const countNeg = computePixelColumnsInto([0, 1, 2], negZero, 0, 2, 4, scratch);
    expect(countNeg).toBe(3);
    assertBitIdenticalColumns(
      materializeScratch(scratch, 4),
      computePixelColumns([0, 1, 2], negZero, 0, 2, 4),
    );
    expect(Object.is(scratch.minV[0], -0)).toBe(true);
  });

  it('matches bit-identically on ramp signals and zoomed boundary interpolation', () => {
    const n = 250;
    const time = Array.from({ length: n }, (_, i) => i * 0.01);
    const values = time.map((t) => t * 3.141592653589793 - 1.25);
    const scratch = createPixelColumnScratch(64);

    // Full span
    computePixelColumnsInto(time, values, 0, (n - 1) * 0.01, 64, scratch);
    assertBitIdenticalColumns(
      materializeScratch(scratch, 64),
      computePixelColumns(time, values, 0, (n - 1) * 0.01, 64),
    );

    // Interior zoomed span exercising left & right linear boundary interpolation
    computePixelColumnsInto(time, values, 0.333, 1.777, 64, scratch);
    const zoomedFromScratch = materializeScratch(scratch, 64);
    const zoomedFromWrapper = computePixelColumns(time, values, 0.333, 1.777, 64);
    assertBitIdenticalColumns(zoomedFromScratch, zoomedFromWrapper);
    expect(zoomedFromScratch[0].x).toBe(0);
    expect(zoomedFromScratch[zoomedFromScratch.length - 1].x).toBe(63);
  });

  it('matches bit-identically on multi-sample-per-pixel min/max envelopes', () => {
    const n = 10_000;
    const time = Array.from({ length: n }, (_, i) => i * 1e-6);
    const values = time.map((_, i) => {
      if (i === 1234) return 512.75;
      if (i === 1237) return -333.125;
      if (i === 5555) return 250.5;
      return Math.sin(i * 0.13) * 10;
    });
    const scratch = createPixelColumnScratch(120);

    const count = computePixelColumnsInto(time, values, 0, (n - 1) * 1e-6, 120, scratch);
    const fromScratch = materializeScratch(scratch, 120);
    const fromWrapper = computePixelColumns(time, values, 0, (n - 1) * 1e-6, 120);

    expect(count).toBe(120);
    assertBitIdenticalColumns(fromScratch, fromWrapper);

    const spikeBucket = fromScratch.find((c) => c.maxV > 500);
    expect(spikeBucket).toBeDefined();
    expect(spikeBucket!.maxV).toBe(512.75);
    expect(spikeBucket!.minV).toBe(-333.125);
  });

  it('skips NaN and Infinity gaps identically', () => {
    const time = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9];
    const values = [1, Number.NaN, 3, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY, 5, Number.NaN, Number.NaN, 9, 10];
    const scratch = createPixelColumnScratch(5);

    const count = computePixelColumnsInto(time, values, 0, 9, 5, scratch);
    const fromScratch = materializeScratch(scratch, 5);
    const fromWrapper = computePixelColumns(time, values, 0, 9, 5);

    expect(count).toBe(fromWrapper.length);
    assertBitIdenticalColumns(fromScratch, fromWrapper);
    // Bucket covering t=6,7 has only NaN values so it must remain unoccupied
    expect(fromScratch.find((c) => c.x === 3)).toBeUndefined();
  });

  it('reuses the same scratch typed-array instances across calls and grows cleanly when needed', () => {
    const scratch = createPixelColumnScratch(16);
    const initialMin = scratch.minV;
    const initialMax = scratch.maxV;
    const initialOccupied = scratch.occupied;

    // First call fills all 16 columns
    const count1 = computePixelColumnsInto([0, 1, 2, 3], [10, 20, 30, 40], 0, 3, 16, scratch);
    expect(count1).toBe(4);
    expect(scratch.minV).toBe(initialMin);
    expect(scratch.maxV).toBe(initialMax);
    expect(scratch.occupied).toBe(initialOccupied);

    // Second call with smaller width & non-overlapping window resets occupied cleanly and reuses buffers
    const count2 = computePixelColumnsInto([0, 1], [5, 6], 10, 20, 8, scratch);
    expect(count2).toBe(0);
    expect(scratch.count).toBe(0);
    expect(scratch.minV).toBe(initialMin);
    expect(scratch.occupied).toBe(initialOccupied);
    for (let c = 0; c < 8; c++) {
      expect(scratch.occupied[c]).toBe(0);
    }

    // Third call with wider plotWidth grows backing arrays automatically without losing exactness
    const time = Array.from({ length: 100 }, (_, i) => i);
    const values = time.map((i) => i * 2);
    const count3 = computePixelColumnsInto(time, values, 0, 99, 48, scratch);
    expect(count3).toBe(48);
    expect(scratch.occupied.length).toBeGreaterThanOrEqual(48);
    assertBitIdenticalColumns(
      materializeScratch(scratch, 48),
      computePixelColumns(time, values, 0, 99, 48),
    );
  });

  it('accepts Float64Array and Float32Array typed-array inputs identically to number[]', () => {
    const numTime = [0, 0.25, 0.5, 0.75, 1.0, 1.25, 1.5];
    const numVals = [0, 2, -1, 4, 1, -3, 2];
    const f64Time = Float64Array.from(numTime);
    const f64Vals = Float64Array.from(numVals);
    const f32Time = Float32Array.from(numTime);
    const f32Vals = Float32Array.from(numVals);

    const scratchNum = createPixelColumnScratch(5);
    const scratchF64 = createPixelColumnScratch(5);
    const scratchF32 = createPixelColumnScratch(5);

    const cNum = computePixelColumnsInto(numTime, numVals, 0.1, 1.4, 5, scratchNum);
    const cF64 = computePixelColumnsInto(f64Time, f64Vals, 0.1, 1.4, 5, scratchF64);
    const cF32 = computePixelColumnsInto(f32Time, f32Vals, 0.1, 1.4, 5, scratchF32);

    expect(cF64).toBe(cNum);
    expect(cF32).toBe(cNum);
    assertBitIdenticalColumns(
      materializeScratch(scratchF64, 5),
      materializeScratch(scratchNum, 5),
    );
    assertBitIdenticalColumns(
      materializeScratch(scratchF32, 5),
      materializeScratch(scratchNum, 5),
    );

    expect(computeSignalStats(f64Vals)).toEqual(computeSignalStats(numVals));
    expect(computeSignalStats(f32Vals)).toEqual(computeSignalStats(numVals));
    expect(buildEnvelopeSvgPath(f64Time, f64Vals, 0, numTime.length - 1, (t) => t, (v) => v)).toBe(
      buildEnvelopeSvgPath(numTime, numVals, 0, numTime.length - 1, (t) => t, (v) => v),
    );
  });
});
