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

export function computeSignalStats(arr: number[]): SignalStats | null {
  if (arr.length === 0) return null;
  let min = arr[0];
  let max = arr[0];
  let sum = 0;
  let sumSq = 0;
  for (let i = 0; i < arr.length; i++) {
    const v = arr[i];
    if (v < min) min = v;
    if (v > max) max = v;
    sum += v;
    sumSq += v * v;
  }
  const mean = sum / arr.length;
  return { min, max, pkpk: max - min, mean, rms: Math.sqrt(sumSq / arr.length) };
}

/**
 * Determines whether a signal name represents a circuit ground reference node
 * (e.g. '0', '/0', 'gnd', '/gnd', 'ground', '/ground'). Reference ground has no
 * dynamic voltage variation (identically 0 V) and should not be displayed as an
 * oscilloscope waveform trace or measurement channel.
 */
export function isGroundSignal(name: string): boolean {
  if (!name) return false;
  const normalized = name.startsWith('/') ? name.substring(1) : name;
  const lower = normalized.toLowerCase().trim();
  return lower === '0' || lower === 'gnd' || lower === 'ground';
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
  time: number[],
  values: number[],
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
