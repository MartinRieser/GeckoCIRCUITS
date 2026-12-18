import { describe, expect, it } from 'vitest';
import { evaluateMathExpression } from '../src/simulation/mathExpr';

describe('evaluateMathExpression', () => {
  const time = [0, 0.001, 0.002, 0.003, 0.004];
  const signals: Record<string, number[]> = {
    'V(out)': [10, 12, 14, 16, 18],
    'I(L.1)': [2, 2, 3, 4, 5],
    v_in: [24, 24, 24, 24, 24],
    'V(a|b)': [1, -2, 3, -4, 5],
  };

  it('evaluates arithmetic with operator precedence, parentheses, and SI numbers', () => {
    const res = evaluateMathExpression('2 * V(out) + 1k * 1m', time, signals);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.values).toEqual([21, 25, 29, 33, 37]);
    }
  });

  it('multiplies voltage and current signals (instantaneous power)', () => {
    const res = evaluateMathExpression('V(out) * I(L.1)', time, signals);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.values).toEqual([20, 24, 42, 64, 90]);
    }
  });

  it('supports bracketed signal names and differential V(a|b)', () => {
    const res = evaluateMathExpression('abs([V(a|b)]) + v_in / 2', time, signals);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.values).toEqual([13, 14, 15, 16, 17]);
    }
  });

  it('supports avg, rms, deriv, and integ functions', () => {
    const avgRes = evaluateMathExpression('avg(V(out))', time, signals);
    expect(avgRes.ok).toBe(true);
    if (avgRes.ok) {
      expect(avgRes.values[0]).toBeCloseTo(14, 6);
    }

    const derivRes = evaluateMathExpression('deriv(V(out))', time, signals);
    expect(derivRes.ok).toBe(true);
    if (derivRes.ok) {
      // Slope of V(out) is +2 V per 1 ms = 2000 V/s
      expect(derivRes.values[2]).toBeCloseTo(2000, 3);
    }

    const integRes = evaluateMathExpression('integ(I(L.1))', time, signals);
    expect(integRes.ok).toBe(true);
    if (integRes.ok) {
      expect(integRes.values[0]).toBe(0);
      expect(integRes.values[1]).toBeCloseTo(0.002, 6);
    }
  });

  it('returns clear errors on empty, malformed, or unknown signal expressions', () => {
    expect(evaluateMathExpression('', time, signals).ok).toBe(false);
    expect(evaluateMathExpression('V(missing) + 1', time, signals).ok).toBe(false);
    expect(evaluateMathExpression('(1 + 2', time, signals).ok).toBe(false);
  });

  it('handles division by zero safely without NaN', () => {
    const res = evaluateMathExpression('V(out) / (I(L.1) - 2)', time, signals);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.values[0]).toBe(0);
      expect(Number.isFinite(res.values[0])).toBe(true);
      expect(res.values[2]).toBe(14);
    }
  });
});
