/**
 * Pure mapping from a simulation results payload (signal name -> samples)
 * to chart inputs: trace order, the time vector and per-signal statistics.
 */

export interface SignalStats {
  min: number;
  max: number;
  pkpk: number;
  mean: number;
  rms: number;
}

export interface ChartData {
  signalNames: string[];
  timeArray: number[];
  signalStats: Record<string, SignalStats>;
}

export function computeSignalStats(arr: ArrayLike<number>): SignalStats | null {
  if (arr.length === 0) return null;
  let min = Infinity;
  let max = -Infinity;
  let sum = 0;
  let sumSq = 0;
  let count = 0;
  for (let i = 0; i < arr.length; i++) {
    const v = arr[i];
    if (!Number.isFinite(v)) continue;
    if (v < min) min = v;
    if (v > max) max = v;
    sum += v;
    sumSq += v * v;
    count++;
  }
  if (count === 0) return null;
  const mean = sum / count;
  return { min, max, pkpk: max - min, mean, rms: Math.sqrt(sumSq / count) };
}

/**
 * Determines whether a signal name represents a circuit ground reference node
 * (e.g. '0', '/0', 'gnd', '/gnd', 'ground', '/ground'). Reference ground has no
 * dynamic voltage variation (identically 0 V) and should not be displayed as an
 * oscilloscope waveform trace or measurement channel.
 */
export function isGroundSignal(name: string): boolean {
  if (!name) return false;
  const trimmed = name.trim();
  const unwrapped = /^v\(([^)]+)\)$/i.exec(trimmed)?.[1] ?? trimmed;
  const normalized = unwrapped.trim().replace(/^\/+/, '');
  const lower = normalized.toLowerCase();
  return lower === '0' || lower === 'gnd' || lower === 'ground' || lower.startsWith('gnd.');
}

export function mapSimulationResults(results: Record<string, number[]> | null): ChartData {
  if (!results || Object.keys(results).length === 0) {
    return { signalNames: [], timeArray: [], signalStats: {} };
  }
  const timeArray = results['time'] || [];
  const signalNames = Object.keys(results).filter((k) => k !== 'time' && !isGroundSignal(k));
  const signalStats: Record<string, SignalStats> = {};
  for (const name of signalNames) {
    const stats = computeSignalStats(results[name] || []);
    if (stats) signalStats[name] = stats;
  }
  return { signalNames, timeArray, signalStats };
}

/**
 * Builds an SVG polyline path using min/max envelope bucketing when a visible
 * slice contains more points than twice the pixel bucket budget. Preserves
 * narrow switching spikes and valleys in chronological order.
 */
export function buildEnvelopeSvgPath(
  time: ArrayLike<number>,
  values: ArrayLike<number>,
  startIdx: number,
  endIdx: number,
  mapX: (t: number) => number,
  mapY: (v: number) => number,
  maxBuckets = 1200,
): string {
  const maxValid = Math.min(time.length, values.length) - 1;
  if (maxValid < 0) return '';

  const i0 = Math.max(0, startIdx);
  const i1 = Math.min(endIdx, maxValid);
  if (i0 > i1) return '';

  const len = i1 - i0 + 1;
  const buckets = Math.max(1, Math.floor(maxBuckets));

  const appendPoint = (idx: number, parts: string[]): void => {
    const v = values[idx];
    const t = time[idx];
    if (v === undefined || t === undefined || !Number.isFinite(v) || !Number.isFinite(t)) return;
    const cmd = parts.length === 0 ? 'M' : 'L';
    parts.push(`${cmd} ${mapX(t)} ${mapY(v)}`);
  };

  const parts: string[] = [];
  if (len <= buckets * 2) {
    for (let i = i0; i <= i1; i++) {
      appendPoint(i, parts);
    }
    return parts.join(' ');
  }

  let lastEmitted = -1;
  const emitUnique = (idx: number) => {
    if (idx === lastEmitted) return;
    const before = parts.length;
    appendPoint(idx, parts);
    if (parts.length > before) lastEmitted = idx;
  };

  emitUnique(i0);
  const bucketSpan = len / buckets;
  for (let b = 0; b < buckets; b++) {
    const bStart = i0 + Math.floor(b * bucketSpan);
    const bEnd = b === buckets - 1 ? i1 : Math.min(i1, i0 + Math.floor((b + 1) * bucketSpan) - 1);
    if (bStart > bEnd) continue;

    let minVal = Infinity;
    let maxVal = -Infinity;
    let minIdx = -1;
    let maxIdx = -1;
    for (let i = bStart; i <= bEnd; i++) {
      const v = values[i];
      if (v === undefined || !Number.isFinite(v)) continue;
      if (v < minVal) {
        minVal = v;
        minIdx = i;
      }
      if (v > maxVal) {
        maxVal = v;
        maxIdx = i;
      }
    }

    if (minIdx === -1) continue;
    if (minIdx === maxIdx) {
      emitUnique(minIdx);
    } else if (minIdx < maxIdx) {
      emitUnique(minIdx);
      emitUnique(maxIdx);
    } else {
      emitUnique(maxIdx);
      emitUnique(minIdx);
    }
  }
  emitUnique(i1);

  return parts.join(' ');
}

export interface PixelColumnSample {
  x: number;
  minV: number;
  maxV: number;
  firstV: number;
  lastV: number;
}

/**
 * Reusable typed-array scratch buffer for allocation-free pixel-column
 * decimation in Canvas2D hot paths.
 */
export interface PixelColumnScratch {
  minV: Float64Array;
  maxV: Float64Array;
  firstV: Float64Array;
  lastV: Float64Array;
  occupied: Uint8Array;
  count: number;
}

const MAX_SHARED_SCRATCH_WIDTH = 4096;
let sharedPixelColumnScratch: PixelColumnScratch | null = null;

/**
 * Allocates a {@link PixelColumnScratch} sized for at least `width` pixel columns.
 */
export function createPixelColumnScratch(width: number): PixelColumnScratch {
  const cap = Math.max(1, Math.floor(width));
  return {
    minV: new Float64Array(cap),
    maxV: new Float64Array(cap),
    firstV: new Float64Array(cap),
    lastV: new Float64Array(cap),
    occupied: new Uint8Array(cap),
    count: 0,
  };
}

function ensurePixelColumnScratch(scratch: PixelColumnScratch, width: number): PixelColumnScratch {
  const cap = Math.max(1, Math.floor(width));
  if (scratch.occupied.length < cap) {
    scratch.minV = new Float64Array(cap);
    scratch.maxV = new Float64Array(cap);
    scratch.firstV = new Float64Array(cap);
    scratch.lastV = new Float64Array(cap);
    scratch.occupied = new Uint8Array(cap);
  }
  return scratch;
}

/**
 * Computes the overlapping `[i0, i1]` sample index window for a reference time vector
 * against `[viewStart, viewEnd]`, returning `null` if the reference run does not overlap.
 */
export function computeReferenceWindow(
  refTime: ArrayLike<number>,
  viewStart: number,
  viewEnd: number,
): { i0: number; i1: number } | null {
  const n = refTime.length;
  if (n === 0 || !Number.isFinite(viewStart) || !Number.isFinite(viewEnd) || viewEnd <= viewStart) {
    return null;
  }
  if (refTime[n - 1] < viewStart || refTime[0] > viewEnd) {
    return null;
  }
  let lo = 0;
  let hi = n - 1;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (refTime[mid] < viewStart) lo = mid + 1;
    else hi = mid;
  }
  const i0 = Math.max(0, lo - 1);

  lo = i0;
  hi = n - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (refTime[mid] > viewEnd) hi = mid - 1;
    else lo = mid;
  }
  const i1 = Math.min(n - 1, lo + 1);
  return i1 >= i0 ? { i0, i1 } : null;
}

/**
 * Single-pass O(N) min/max pixel-column decimation written directly into a
 * reusable {@link PixelColumnScratch} typed-array buffer without per-column
 * object allocations.
 *
 * Returns the number of populated columns (stored at indices `0 <= c < w` where
 * `w = Math.max(1, Math.floor(plotWidth))` and `scratch.occupied[c] === 1`).
 * Also records that count on `scratch.count`.
 *
 * Grows `scratch` backing arrays automatically when `w` exceeds their length.
 * Output values are bit-identical to {@link computePixelColumns}.
 */
export function computePixelColumnsInto(
  time: ArrayLike<number>,
  values: ArrayLike<number>,
  viewStart: number,
  viewEnd: number,
  plotWidth: number,
  scratch: PixelColumnScratch,
): number {
  const n = Math.min(time.length, values.length);
  const safeWidth = Number.isFinite(plotWidth) ? plotWidth : 1;
  const w = Math.max(1, Math.floor(safeWidth));
  const target = ensurePixelColumnScratch(scratch, w);
  target.occupied.fill(0, 0, w);
  target.count = 0;

  const span = viewEnd - viewStart;
  if (n === 0 || !Number.isFinite(span) || span <= 0) return 0;
  if (time[n - 1] < viewStart || time[0] > viewEnd) return 0;

  // First sample >= viewStart
  let lo = 0;
  let hi = n - 1;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (time[mid] < viewStart) lo = mid + 1;
    else hi = mid;
  }
  const firstIn = lo;

  // Last sample <= viewEnd
  lo = 0;
  hi = n - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (time[mid] > viewEnd) hi = mid - 1;
    else lo = mid;
  }
  const lastIn = lo;

  const { minV, maxV, firstV, lastV, occupied } = target;
  let count = 0;
  const addToBucket = (col: number, v: number) => {
    if (!Number.isFinite(v)) return;
    if (occupied[col] === 0) {
      occupied[col] = 1;
      minV[col] = v;
      maxV[col] = v;
      firstV[col] = v;
      lastV[col] = v;
      count++;
    } else {
      if (v < minV[col]) minV[col] = v;
      if (v > maxV[col]) maxV[col] = v;
      lastV[col] = v;
    }
  };

  // Left boundary interpolation if a sample precedes viewStart
  if (firstIn > 0 && time[firstIn - 1] < viewStart && time[firstIn] >= viewStart) {
    const tA = time[firstIn - 1];
    const tB = time[firstIn];
    const vA = values[firstIn - 1];
    const vB = values[firstIn];
    if (Number.isFinite(tA) && Number.isFinite(tB) && Number.isFinite(vA) && Number.isFinite(vB) && tB > tA) {
      const frac = (viewStart - tA) / (tB - tA);
      addToBucket(0, vA + frac * (vB - vA));
    }
  }

  for (let i = firstIn; i <= lastIn; i++) {
    const t = time[i];
    const v = values[i];
    if (!Number.isFinite(t) || !Number.isFinite(v)) continue;
    const col = Math.max(0, Math.min(w - 1, Math.floor(((t - viewStart) / span) * w)));
    addToBucket(col, v);
  }

  // Right boundary interpolation if a sample follows viewEnd
  if (lastIn + 1 < n && time[lastIn] <= viewEnd && time[lastIn + 1] > viewEnd) {
    const tA = time[lastIn];
    const tB = time[lastIn + 1];
    const vA = values[lastIn];
    const vB = values[lastIn + 1];
    if (Number.isFinite(tA) && Number.isFinite(tB) && Number.isFinite(vA) && Number.isFinite(vB) && tB > tA) {
      const frac = (viewEnd - tA) / (tB - tA);
      addToBucket(w - 1, vA + frac * (vB - vA));
    }
  }

  target.count = count;
  return count;
}

/**
 * Single-pass O(N) min/max pixel-column decimation for high-speed Canvas2D
 * waveform rendering across `[viewStart, viewEnd]`.
 *
 * Returns `[]` when `[time[0], time[n - 1]]` does not overlap `[viewStart, viewEnd]`,
 * and linearly interpolates boundary crossings at `viewStart` / `viewEnd` instead of
 * clamping out-of-range sample values to edge columns.
 */
export function computePixelColumns(
  time: ArrayLike<number>,
  values: ArrayLike<number>,
  viewStart: number,
  viewEnd: number,
  plotWidth: number,
): PixelColumnSample[] {
  const safeWidth = Number.isFinite(plotWidth) ? plotWidth : 1;
  const w = Math.max(1, Math.floor(safeWidth));
  let scratch: PixelColumnScratch;
  if (w <= MAX_SHARED_SCRATCH_WIDTH) {
    if (!sharedPixelColumnScratch) {
      sharedPixelColumnScratch = createPixelColumnScratch(w);
    }
    scratch = sharedPixelColumnScratch;
  } else {
    scratch = createPixelColumnScratch(w);
  }

  const count = computePixelColumnsInto(time, values, viewStart, viewEnd, w, scratch);
  if (count === 0) return [];

  const out: PixelColumnSample[] = new Array(count);
  const { minV, maxV, firstV, lastV, occupied } = scratch;
  let k = 0;
  for (let c = 0; c < w; c++) {
    if (occupied[c] === 1) {
      out[k++] = {
        x: c,
        minV: minV[c],
        maxV: maxV[c],
        firstV: firstV[c],
        lastV: lastV[c],
      };
    }
  }
  return out;
}
