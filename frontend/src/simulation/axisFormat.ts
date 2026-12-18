/**
 * Significant-digit engineering formatting and base+offset axis tick computation.
 * Prevents identical repeated axis tick labels when inspecting small ripples on
 * large DC offsets (e.g. 50 mV ripple on a 400 V bus).
 */
import { formatEngineeringValue } from '../model/componentSchema';

/** Supported readout precision settings (`'auto'` or 3–9 significant digits). */
export type ReadoutDigits = 'auto' | 3 | 4 | 5 | 6 | 7 | 8 | 9;

const SI_PREFIXES: { exp: number; prefix: string }[] = [
  { exp: 12, prefix: 'T' },
  { exp: 9, prefix: 'G' },
  { exp: 6, prefix: 'M' },
  { exp: 3, prefix: 'k' },
  { exp: 0, prefix: '' },
  { exp: -3, prefix: 'm' },
  { exp: -6, prefix: 'µ' },
  { exp: -9, prefix: 'n' },
  { exp: -12, prefix: 'p' },
  { exp: -15, prefix: 'f' },
];

/** Parses a persisted readout precision string (`'auto'` or integer 3..9). */
export function parseReadoutDigits(raw: string | null | undefined): ReadoutDigits {
  if (!raw || raw === 'auto') return 'auto';
  const n = Number(raw);
  if (Number.isInteger(n) && n >= 3 && n <= 9) {
    return n as ReadoutDigits;
  }
  return 'auto';
}

/**
 * Formats a number using SI prefixes and `digits` significant figures.
 * Handles SI decade rollover (e.g. `999.99` -> `1 kV` at 3 digits) and falls
 * back to plain scientific notation outside `[1e-15, 1e12]` without mixing SI prefixes.
 */
export function formatSignificant(
  value: number,
  unit = '',
  digits: ReadoutDigits = 'auto',
): string {
  if (!Number.isFinite(value)) return '—';
  if (digits === 'auto') {
    return formatEngineeringValue(value, unit);
  }
  const clean = value === 0 ? 0 : value; // normalize -0
  if (clean === 0) {
    return unit ? `0 ${unit}` : '0';
  }
  const abs = Math.abs(clean);
  if (abs < 1e-15 || abs >= 1e15) {
    const expStr = Number(clean.toPrecision(digits)).toExponential(Math.max(0, digits - 1));
    return unit ? `${expStr} ${unit}` : expStr;
  }

  let exp3 = Math.floor(Math.log10(abs) / 3) * 3;
  exp3 = Math.max(-15, Math.min(12, exp3));
  let scaled = clean / Math.pow(10, exp3);
  let rounded = Number(scaled.toPrecision(digits));

  // Handle SI boundary rollover when rounding bumps e.g. 999.99 -> 1000
  if (Math.abs(rounded) >= 1000 && exp3 < 12) {
    exp3 += 3;
    scaled = clean / Math.pow(10, exp3);
    rounded = Number(scaled.toPrecision(digits));
  }

  const entry = SI_PREFIXES.find((p) => p.exp === exp3) ?? SI_PREFIXES[4];
  const numStr = rounded.toString();
  const suffix = `${entry.prefix}${unit}`;
  return suffix ? `${numStr} ${suffix}` : numStr;
}

/** Single axis tick position and formatted label. */
export interface AxisTick {
  /** Numeric axis coordinate value. */
  val: number;
  /** Formatted tick label (either absolute or `+delta` / `-delta` / `0` relative to `baseValue`). */
  label: string;
}

/** Axis tick collection, optionally decomposed into a `baseLabel` + offset ticks. */
export interface AxisTicksResult {
  /** Formatted DC base value when `maxAbs / span > 20`, or null for standard ticks. */
  baseLabel: string | null;
  /** Numeric DC base offset corresponding to `baseLabel`. */
  baseValue: number;
  /** Ordered tick array from `min` to `max`. */
  ticks: AxisTick[];
}

/**
 * Computes evenly spaced axis ticks over `[min, max]`.
 * Switches to `base + offset` mode whenever `maxAbs / span > 20` so small
 * ripples on large DC buses remain distinguishable, scaling `baseDigits` dynamically.
 */
export function computeAxisTicks(
  min: number,
  max: number,
  tickCount: number,
  unit = '',
  digits: ReadoutDigits = 'auto',
): AxisTicksResult {
  const count = Math.max(1, Math.floor(tickCount));
  const span = max - min;
  const maxAbs = Math.max(Math.abs(min), Math.abs(max));
  const ticks: AxisTick[] = [];

  if (Number.isFinite(span) && span > 0 && maxAbs / span > 20) {
    const mid = (min + max) / 2;
    const step = Math.pow(10, Math.ceil(Math.log10(span)));
    let baseValue = Math.round(mid / step) * step;
    if (baseValue === 0 || Math.abs(mid - baseValue) > span * 2) {
      baseValue = mid;
    }
    const neededDigits = Math.min(9, Math.max(6, Math.ceil(Math.log10(maxAbs / span)) + 2));
    const baseDigits: ReadoutDigits =
      digits === 'auto' ? (neededDigits as ReadoutDigits) : (Math.max(digits, neededDigits) as ReadoutDigits);
    const baseLabel = formatSignificant(baseValue, unit, baseDigits);

    for (let i = 0; i <= count; i++) {
      const val = min + (i / count) * span;
      const delta = val - baseValue;
      const nearZero = Math.abs(delta) < span * 1e-9;
      let label: string;
      if (nearZero) {
        label = '0';
      } else {
        const formatted = formatSignificant(Math.abs(delta), unit, digits === 'auto' ? 3 : digits);
        label = `${delta > 0 ? '+' : '-'}${formatted}`;
      }
      ticks.push({ val, label });
    }
    return { baseLabel, baseValue, ticks };
  }

  for (let i = 0; i <= count; i++) {
    const val = min + (i / count) * span;
    ticks.push({ val, label: formatSignificant(val, unit, digits) });
  }
  return { baseLabel: null, baseValue: 0, ticks };
}
