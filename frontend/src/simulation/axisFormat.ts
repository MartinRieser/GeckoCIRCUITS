/**
 * Significant-digit engineering formatting and base+offset axis tick computation.
 * Prevents identical repeated axis tick labels when inspecting small ripples on
 * large DC offsets (e.g. 50 mV ripple on a 400 V bus).
 */
import { formatEngineeringValue } from '../model/componentSchema';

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

export function parseReadoutDigits(raw: string | null | undefined): ReadoutDigits {
  if (!raw || raw === 'auto') return 'auto';
  const n = Number(raw);
  if (Number.isInteger(n) && n >= 3 && n <= 9) {
    return n as ReadoutDigits;
  }
  return 'auto';
}

export function formatSignificant(
  value: number,
  unit = '',
  digits: ReadoutDigits = 'auto',
): string {
  if (!Number.isFinite(value)) return '—';
  if (digits === 'auto') {
    return formatEngineeringValue(value, unit);
  }
  if (value === 0) {
    return unit ? `0 ${unit}` : '0';
  }
  const abs = Math.abs(value);
  const exp3 = Math.floor(Math.log10(abs) / 3) * 3;
  const clampedExp = Math.max(-15, Math.min(12, exp3));
  const entry = SI_PREFIXES.find((p) => p.exp === clampedExp) ?? SI_PREFIXES[4];
  const scaled = value / Math.pow(10, entry.exp);
  // Format with requested significant digits without scientific notation inside scaled decade
  const numStr = Number(scaled.toPrecision(digits)).toString();
  const suffix = `${entry.prefix}${unit}`;
  return suffix ? `${numStr} ${suffix}` : numStr;
}

export interface AxisTick {
  val: number;
  label: string;
}

export interface AxisTicksResult {
  baseLabel: string | null;
  baseValue: number;
  ticks: AxisTick[];
}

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
    const baseDigits: ReadoutDigits = digits === 'auto' ? 6 : digits;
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
