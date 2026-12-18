/**
 * Engineering value stepping helpers for direct-manipulation numeric inputs:
 * - 1-2-5 decade sequence
 * - E24 standard component values
 * - Fine (±1%) and Coarse (×10 / ÷10) stepping
 */

/** Supported stepping precision modes for engineering value inputs. */
export type StepMode = '125' | 'fine' | 'coarse' | 'e24';

const SEQ_125 = [1, 2, 5];

/** Standard E24 preferred-number resistor/capacitor series (24 steps per decade). */
export const SEQ_E24 = [
  1.0, 1.1, 1.2, 1.3, 1.5, 1.6, 1.8, 2.0, 2.2, 2.4, 2.7, 3.0,
  3.3, 3.6, 3.9, 4.3, 4.7, 5.1, 5.6, 6.2, 6.8, 7.5, 8.2, 9.1,
];

/** Rounds a finite number to `sig` significant digits, returning 0 for non-finite or zero inputs. */
export function roundSig(n: number, sig = 6): number {
  if (!Number.isFinite(n) || n === 0) return 0;
  return Number(n.toPrecision(sig));
}

function stepInSeries(value: number, deltaDir: 1 | -1, series: number[]): number {
  if (value === 0) {
    return deltaDir > 0 ? series[0] : -series[0];
  }
  const sign = value < 0 ? -1 : 1;
  const effectiveDir = (sign * deltaDir) as 1 | -1;
  const abs = Math.abs(value);
  const exp = Math.floor(Math.log10(abs));
  const pow10 = Math.pow(10, exp);
  const norm = abs / pow10; // in [1, 10)
  const eps = 1e-6;

  if (effectiveDir > 0) {
    for (const s of series) {
      if (s > norm + eps) {
        return roundSig(sign * s * pow10);
      }
    }
    return roundSig(sign * series[0] * pow10 * 10);
  } else {
    for (let i = series.length - 1; i >= 0; i--) {
      if (series[i] < norm - eps) {
        return roundSig(sign * series[i] * pow10);
      }
    }
    return roundSig(sign * series[series.length - 1] * (pow10 / 10));
  }
}

/**
 * Steps an engineering value up (`deltaDir = 1`) or down (`deltaDir = -1`)
 * using 1-2-5 decade, E24, fine (±1%), or coarse (×10/÷10) increments,
 * respecting negative sign direction and optional `[min, max]` bounds.
 */
export function stepEngineeringValue(
  value: number,
  deltaDir: 1 | -1,
  mode: StepMode = '125',
  min?: number,
  max?: number,
): number {
  const cur = Number.isFinite(value) ? value : 0;
  let next: number;

  switch (mode) {
    case 'fine':
      next =
        cur === 0
          ? deltaDir * 0.01
          : cur > 0
            ? roundSig(cur * (1 + deltaDir * 0.01))
            : roundSig(cur * (1 - deltaDir * 0.01));
      break;
    case 'coarse':
      next =
        cur === 0
          ? deltaDir * 10
          : cur > 0
            ? roundSig(deltaDir > 0 ? cur * 10 : cur / 10)
            : roundSig(deltaDir > 0 ? cur / 10 : cur * 10);
      break;
    case 'e24':
      next = stepInSeries(cur, deltaDir, SEQ_E24);
      break;
    case '125':
    default:
      next = stepInSeries(cur, deltaDir, SEQ_125);
      break;
  }

  if (min !== undefined && next < min) next = min;
  if (max !== undefined && next > max) next = max;
  return next;
}
