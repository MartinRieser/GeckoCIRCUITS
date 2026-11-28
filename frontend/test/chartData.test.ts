import { describe, it, expect } from 'vitest';
import { mapSimulationResults, computeSignalStats, buildEnvelopeSvgPath } from '../src/simulation/chartData';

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
