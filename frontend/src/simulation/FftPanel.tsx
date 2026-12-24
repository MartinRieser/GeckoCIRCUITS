/**
 * FFT spectrum panel for the scope view: harmonic decomposition of the
 * currently visible signal window via the REST analysis endpoint
 * (/analysis/fourier), with spectrum bars, harmonic table, and THD.
 */
import { useState } from 'react';
import { computeCispr16, computeFourier, type Cispr16Result, type FourierResult } from '../api/client';
import { formatEngineeringValue } from '../model/componentSchema';

/** Total harmonic distortion from the Cn amplitude series (n >= 2), in %. */
export function thdPercent(cnAmplitudes: number[]): number {
  if (cnAmplitudes.length < 2 || cnAmplitudes[1] <= 0) return 0;
  let sumSquares = 0;
  for (let i = 2; i < cnAmplitudes.length; i++) {
    sumSquares += cnAmplitudes[i] * cnAmplitudes[i];
  }
  return (Math.sqrt(sumSquares) / cnAmplitudes[1]) * 100;
}

export type EmiLimitStandard =
  | 'none'
  | 'cispr16-class-b'
  | 'cispr16-class-a'
  | 'cispr25-class-3'
  | 'cispr25-class-5';

/** Returns true when a signal name looks like a LISN conducted-EMI measurement port. */
export function isLisnSignalName(name: string): boolean {
  return /_meas$/i.test(name.trim());
}

/**
 * Returns the quasi-peak conducted-EMI limit [dBµV] over 150 kHz – 30 MHz for
 * the selected CISPR standard, or `null` when out of band or disabled.
 */
export function cisprLimitDbuv(freqHz: number, standard: EmiLimitStandard): number | null {
  if (standard === 'none' || !Number.isFinite(freqHz) || freqHz < 150e3 || freqHz > 30e6) {
    return null;
  }
  switch (standard) {
    case 'cispr16-class-b': {
      if (freqHz <= 500e3) {
        const t = Math.log10(freqHz / 150e3) / Math.log10(500e3 / 150e3);
        return 66 - 10 * t;
      }
      return freqHz <= 5e6 ? 56 : 60;
    }
    case 'cispr16-class-a':
      return freqHz <= 500e3 ? 79 : 73;
    case 'cispr25-class-3':
      if (freqHz <= 300e3) return 70;
      if (freqHz <= 530e3) return 66;
      if (freqHz <= 2e6) return 54;
      return 50;
    case 'cispr25-class-5':
      if (freqHz <= 300e3) return 58;
      if (freqHz <= 530e3) return 54;
      if (freqHz <= 2e6) return 42;
      return 38;
  }
}

export function FftPanel({
  time,
  signals,
  activeSignals,
  viewStart,
  viewEnd,
}: {
  time: number[];
  signals: Record<string, number[]>;
  activeSignals: string[];
  viewStart: number;
  viewEnd: number;
}) {
  const [signalName, setSignalName] = useState(activeSignals[0] ?? '');
  const [harmonics, setHarmonics] = useState(40);
  const [mode, setMode] = useState<'linear' | 'emi-dbuv'>('linear');
  const [emiStandard, setEmiStandard] = useState<EmiLimitStandard>('cispr16-class-b');
  const [useBlackman, setUseBlackman] = useState(false);
  const [result, setResult] = useState<FourierResult | null>(null);
  const [cisprResult, setCisprResult] = useState<Cispr16Result | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const selected = signals[signalName] ?? signals[activeSignals[0]] ?? [];
  const detectedLisnSignal = activeSignals.find(isLisnSignalName) ?? null;

  const run = async () => {
    const i0 = Math.max(0, time.findIndex((t) => t >= viewStart));
    let i1 = time.length - 1;
    for (let i = i0; i < time.length; i++) {
      if (time[i] > viewEnd) {
        i1 = i - 1;
        break;
      }
    }
    const window = time.slice(i0, i1 + 1);
    if (window.length < 8) {
      setError('Not enough samples in the visible window');
      return;
    }
    const sampleRate = window.length >= 2 ? (window.length - 1) / (window[window.length - 1] - window[0]) : 0;
    if (sampleRate <= 0) {
      setError('Invalid sample rate in the visible window');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const name = signalName || activeSignals[0] || 'signal';
      const payload = {
        signalName: name,
        data: (signals[name] ?? selected).slice(i0, i1 + 1),
        sampleRate,
        startTime: window[0],
        endTime: window[window.length - 1],
      };
      if (mode === 'emi-dbuv') {
        setCisprResult(await computeCispr16(payload, useBlackman));
        setResult(null);
      } else {
        setResult(await computeFourier(payload, harmonics));
        setCisprResult(null);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const maxCn = result ? Math.max(...result.cnAmplitudes, 1e-12) : 1;
  const emiActive = mode === 'emi-dbuv';
  const MAX_EMI_BUCKETS = 250;
  const emiBins = emiActive && cisprResult ? cisprResult.frequencies.length : 0;

  let peakDbuv: number | null = null;
  let peakFreqHz: number | null = null;
  let worstMarginDb: number | null = null;
  const emiTopPeaks: Array<{ freq: number; volts: number; dbuv: number; limit: number | null; margin: number | null }> = [];
  if (emiActive && cisprResult && emiBins > 1) {
    const allPos: typeof emiTopPeaks = [];
    for (let idx = 1; idx < emiBins; idx++) {
      const freq = cisprResult.frequencies[idx];
      const volts = cisprResult.magnitudesVolts[idx];
      const dbuv = cisprResult.magnitudesDbuv[idx];
      const limit = cisprLimitDbuv(freq, emiStandard);
      const margin = limit !== null ? limit - dbuv : null;
      if (peakDbuv === null || dbuv > peakDbuv) {
        peakDbuv = dbuv;
        peakFreqHz = freq;
      }
      if (margin !== null) {
        worstMarginDb = worstMarginDb === null ? margin : Math.min(worstMarginDb, margin);
      }
      allPos.push({ freq, volts, dbuv, limit, margin });
    }
    allPos.sort((a, b) => b.dbuv - a.dbuv);
    emiTopPeaks.push(...allPos.slice(0, 12));
  }
  const emiScaleMax = Math.max(120, Math.ceil((peakDbuv ?? 0) / 20) * 20);

  // Positive-frequency bins only (exclude DC bin idx === 0)
  const fMin =
    emiActive && cisprResult && emiBins > 1
      ? Math.max(cisprResult.frequencies[1], 1e-6)
      : 1;
  const fMax =
    emiActive && cisprResult && emiBins > 1
      ? Math.max(cisprResult.frequencies[emiBins - 1], fMin)
      : 1;
  const useLogFreq = fMax > fMin && fMin > 0;
  const logMin = Math.log10(fMin);
  const logSpan = useLogFreq ? Math.log10(fMax) - logMin : 1;
  const freqToX = (freq: number): number => {
    if (!useLogFreq) return 0;
    const clamped = Math.max(fMin, Math.min(fMax, freq));
    return ((Math.log10(clamped) - logMin) / logSpan) * 500;
  };

  interface EmiBucket {
    x: number;
    w: number;
    maxDbuv: number;
    exceeds: boolean;
    freq: number;
  }
  const emiBuckets: EmiBucket[] = [];
  if (emiActive && cisprResult && emiBins > 1) {
    const posCount = emiBins - 1;
    const bucketCount = Math.min(MAX_EMI_BUCKETS, posCount);
    const bucketMap = new Map<number, EmiBucket>();
    for (let idx = 1; idx < emiBins; idx++) {
      const freq = cisprResult.frequencies[idx];
      if (!(freq > 0)) continue;
      const dbuv = cisprResult.magnitudesDbuv[idx];
      const limit = cisprLimitDbuv(freq, emiStandard);
      const exceeds = limit !== null && dbuv > limit;
      const xRaw = freqToX(freq);
      const bIdx = Math.min(bucketCount - 1, Math.max(0, Math.floor((xRaw / 500) * bucketCount)));
      const existing = bucketMap.get(bIdx);
      if (!existing || dbuv > existing.maxDbuv) {
        const bx = (bIdx / bucketCount) * 500;
        const bw = Math.max(1.5, 500 / bucketCount - 0.5);
        bucketMap.set(bIdx, {
          x: bx,
          w: bw,
          maxDbuv: dbuv,
          exceeds: (existing?.exceeds ?? false) || exceeds,
          freq,
        });
      } else if (exceeds) {
        existing.exceeds = true;
      }
    }
    for (const key of Array.from(bucketMap.keys()).sort((a, b) => a - b)) {
      emiBuckets.push(bucketMap.get(key)!);
    }
  }

  const emiLimitPoints: string[] = [];
  if (emiActive && cisprResult && useLogFreq && emiStandard !== 'none') {
    const bandLo = Math.max(150e3, fMin);
    const bandHi = Math.min(30e6, fMax);
    if (bandHi > bandLo) {
      const samples = 120;
      const l0 = Math.log10(bandLo);
      const l1 = Math.log10(bandHi);
      for (let i = 0; i <= samples; i++) {
        const f = 10 ** (l0 + ((l1 - l0) * i) / samples);
        const limit = cisprLimitDbuv(f, emiStandard);
        if (limit === null) continue;
        const x = freqToX(f);
        const y = 130 - (Math.max(0, Math.min(emiScaleMax, limit)) / emiScaleMax) * 120;
        emiLimitPoints.push(`${x.toFixed(1)},${y.toFixed(1)}`);
      }
    }
  }

  return (
    <div className="fft-panel" data-testid="fft-panel">
      <div className="fft-controls">
        <select
          aria-label="FFT signal"
          value={signalName}
          onChange={(e) => setSignalName(e.target.value)}
        >
          {activeSignals.map((name) => (
            <option key={name} value={name}>{name}</option>
          ))}
        </select>
        <select
          aria-label="FFT display mode"
          value={mode}
          onChange={(e) => setMode(e.target.value === 'emi-dbuv' ? 'emi-dbuv' : 'linear')}
        >
          <option value="linear">Linear</option>
          <option value="emi-dbuv">Conducted EMI (dBµV)</option>
        </select>
        {emiActive && (
          <>
            <select
              aria-label="EMI limit standard"
              value={emiStandard}
              onChange={(e) => setEmiStandard(e.target.value as EmiLimitStandard)}
            >
              <option value="cispr16-class-b">CISPR 16 Class B</option>
              <option value="cispr16-class-a">CISPR 16 Class A</option>
              <option value="cispr25-class-3">CISPR 25 Class 3</option>
              <option value="cispr25-class-5">CISPR 25 Class 5</option>
              <option value="none">No limit</option>
            </select>
            <label style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
              <input
                aria-label="Blackman window"
                type="checkbox"
                checked={useBlackman}
                onChange={(e) => setUseBlackman(e.target.checked)}
              />
              Blackman
            </label>
          </>
        )}
        {detectedLisnSignal && (
          <button
            type="button"
            data-testid="fft-lisn-emi-btn"
            onClick={() => {
              setSignalName(detectedLisnSignal);
              setMode('emi-dbuv');
            }}
          >
            LISN EMI (dBµV)
          </button>
        )}
        {!emiActive && (
          <label>
            harmonics
            <input
              aria-label="FFT harmonics"
              type="number"
              min={1}
              max={500}
              value={harmonics}
              onChange={(e) => setHarmonics(Math.max(1, Number(e.target.value) || 1))}
            />
          </label>
        )}
        <button type="button" onClick={() => void run()} disabled={busy}>
          {busy ? 'Computing…' : 'Compute FFT'}
        </button>
      </div>

      {error && <div className="fft-error" role="alert">{error}</div>}

      {emiActive && cisprResult && (
        <div className="fft-result">
          <div className="fft-summary" data-testid="fft-summary">
            <span>Base: {formatEngineeringValue(cisprResult.baseFrequency, 'Hz')}</span>
            <span>N: {cisprResult.sampleCount}</span>
            <span>Window: {cisprResult.useBlackman ? 'Blackman' : 'Rectangular'}</span>
            {peakDbuv !== null && (
              <span data-testid="fft-peak-dbuv">
                Peak: {peakDbuv.toFixed(1)} dBµV
                {peakFreqHz !== null ? ` @ ${formatEngineeringValue(peakFreqHz, 'Hz')}` : ''}
              </span>
            )}
            {worstMarginDb !== null && (
              <span
                data-testid="fft-emi-margin"
                style={{ color: worstMarginDb < 0 ? 'var(--color-danger, #ef4444)' : undefined }}
              >
                Margin: {worstMarginDb >= 0 ? '+' : ''}{worstMarginDb.toFixed(1)} dB
              </span>
            )}
          </div>

          <svg className="fft-spectrum" viewBox="0 0 500 140" role="img" aria-label="CISPR-16 EMI spectrum (log frequency)">
            {emiBuckets.map((bucket, idx) => {
              const h = (Math.max(0, Math.min(emiScaleMax, bucket.maxDbuv)) / emiScaleMax) * 120;
              return (
                <rect
                  key={idx}
                  x={bucket.x}
                  y={130 - h}
                  width={bucket.w}
                  height={Math.max(0, h)}
                  style={{
                    fill: bucket.exceeds
                      ? 'var(--color-danger, #ef4444)'
                      : 'var(--accent)',
                  }}
                />
              );
            })}
            {emiLimitPoints.length >= 2 && (
              <polyline
                data-testid="fft-emi-limit-line"
                points={emiLimitPoints.join(' ')}
                fill="none"
                stroke="#ef4444"
                strokeWidth="1.5"
                strokeDasharray="4 3"
              />
            )}
          </svg>

          {emiTopPeaks.length > 0 && (
            <table className="fft-table" data-testid="fft-emi-table">
              <thead>
                <tr>
                  <th>f (Hz)</th>
                  <th>V_rms</th>
                  <th>dBµV</th>
                  <th>Limit</th>
                  <th>Margin</th>
                </tr>
              </thead>
              <tbody>
                {emiTopPeaks.map((row, idx) => (
                  <tr key={idx}>
                    <td>{formatEngineeringValue(row.freq, 'Hz')}</td>
                    <td>{formatEngineeringValue(row.volts, 'V')}</td>
                    <td>{row.dbuv.toFixed(1)}</td>
                    <td>{row.limit !== null ? `${row.limit.toFixed(1)} dBµV` : '—'}</td>
                    <td style={{ color: row.margin !== null && row.margin < 0 ? 'var(--color-danger, #ef4444)' : undefined }}>
                      {row.margin !== null ? `${row.margin >= 0 ? '+' : ''}${row.margin.toFixed(1)} dB` : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {!emiActive && result && (
        <div className="fft-result">
          <div className="fft-summary" data-testid="fft-summary">
            <span>Base: {formatEngineeringValue(result.baseFrequency, 'Hz')}</span>
            <span>Fundamental: {formatEngineeringValue(result.fundamentalAmplitude)}</span>
            <span>DC: {formatEngineeringValue(result.dcComponent)}</span>
            <span data-testid="fft-thd">THD: {thdPercent(result.cnAmplitudes).toFixed(2)} %</span>
          </div>

          <svg className="fft-spectrum" viewBox="0 0 500 140" role="img" aria-label="Harmonic spectrum">
            {result.cnAmplitudes.map((amp, idx) => {
              const barW = 500 / result.cnAmplitudes.length - 2;
              const h = (amp / maxCn) * 120;
              return (
                <rect
                  key={idx}
                  x={idx * (500 / result.cnAmplitudes.length) + 1}
                  y={130 - h}
                  width={Math.max(1, barW)}
                  height={Math.max(0, h)}
                  style={{ fill: idx === 1 ? 'var(--accent)' : 'var(--text-dim)' }}
                />
              );
            })}
          </svg>

          <table className="fft-table">
            <thead>
              <tr>
                <th>n</th>
                <th>f (Hz)</th>
                <th>Amplitude</th>
                <th>% of fund.</th>
                <th>Phase (deg)</th>
              </tr>
            </thead>
            <tbody>
              {result.cnAmplitudes.map((amp, idx) => (
                <tr key={idx}>
                  <td>{idx}</td>
                  <td>{formatEngineeringValue(idx * result.baseFrequency, 'Hz')}</td>
                  <td>{formatEngineeringValue(amp)}</td>
                  <td>{result.fundamentalAmplitude > 0 ? ((amp / result.fundamentalAmplitude) * 100).toFixed(2) : '—'}</td>
                  <td>{result.jnPhases[idx] !== undefined ? result.jnPhases[idx].toFixed(1) : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
