// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, fireEvent, waitFor } from '@testing-library/react';
import {
  FftPanel,
  cisprLimitDbuv,
  isLisnSignalName,
  thdPercent,
} from '../src/simulation/FftPanel';
import * as client from '../src/api/client';

const fetchMock = vi.fn();
vi.stubGlobal('fetch', fetchMock);

// pure 50 Hz sine sampled at 10 kHz over one visible window of 40 ms
const TIME: number[] = [];
const SINE: number[] = [];
for (let i = 0; i < 400; i++) {
  TIME.push(i * 1e-4);
  SINE.push(100 * Math.sin(2 * Math.PI * 50 * (i * 1e-4)));
}

function fourierResponse() {
  // ideal sine: only the fundamental is nonzero
  return {
    baseFrequency: 25,
    harmonics: 40,
    signalName: 'u_out',
    anCoefficients: new Array(41).fill(0),
    bnCoefficients: new Array(41).fill(0).map((_, i) => (i === 1 ? 100 : 0)),
    cnAmplitudes: new Array(41).fill(0).map((_, i) => (i === 1 ? 100 : 0)),
    jnPhases: new Array(41).fill(0),
    dcComponent: 0,
    fundamentalAmplitude: 100,
    fundamentalPhaseDegrees: 0,
  };
}

afterEach(() => cleanup());

describe('thdPercent', () => {
  it('is zero for a pure fundamental', () => {
    expect(thdPercent([100, 100, 0, 0])).toBe(0);
  });

  it('computes sqrt of harmonic sum over fundamental', () => {
    // harmonics 3 V and 4 V over 100 V fundamental -> 5 %
    expect(thdPercent([100, 100, 3, 4])).toBeCloseTo(5, 6);
  });

  it('guards missing fundamental', () => {
    expect(thdPercent([100])).toBe(0);
    expect(thdPercent([100, 0])).toBe(0);
  });
});

describe('FftPanel', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    fetchMock.mockReset();
  });

  it('posts the visible window with derived sample rate and renders the spectrum', async () => {
    fetchMock.mockResolvedValue({
      ok: true,
      headers: new Headers({ 'content-type': 'application/json' }),
      json: () => Promise.resolve(fourierResponse()),
    });

    render(
      <FftPanel
        time={TIME}
        signals={{ u_out: SINE }}
        activeSignals={['u_out']}
        viewStart={TIME[0]}
        viewEnd={TIME[TIME.length - 1]}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Compute FFT' }));

    await waitFor(() => expect(screen.getByTestId('fft-thd')).toBeTruthy());
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe('/gecko/api/v1/analysis/fourier?harmonics=40');
    expect(init.method).toBe('POST');
    const body = JSON.parse(init.body);
    expect(body.signalName).toBe('u_out');
    expect(body.data).toHaveLength(400);
    expect(body.sampleRate).toBeCloseTo(10_000, 6);
    expect(body.startTime).toBeCloseTo(0, 12);
    expect(body.endTime).toBeCloseTo(399e-4, 12);

    expect(screen.getByTestId('fft-thd').textContent).toContain('0.00 %');
    const summary = screen.getByTestId('fft-summary').textContent ?? '';
    expect(summary).toContain('Fundamental');
    expect(summary).toContain('100');
  });

  it('reports server errors', async () => {
    fetchMock.mockResolvedValue({
      ok: false,
      status: 400,
      headers: new Headers(),
      json: () => Promise.reject(new Error('no json')),
    });

    render(
      <FftPanel
        time={TIME}
        signals={{ u_out: SINE }}
        activeSignals={['u_out']}
        viewStart={TIME[0]}
        viewEnd={TIME[TIME.length - 1]}
      />,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Compute FFT' }));
    await waitFor(() => expect(screen.getByRole('alert').textContent).toContain('HTTP 400'));
  });

  it('detects LISN measurement signals accurately', () => {
    expect(isLisnSignalName('LISN.1_meas')).toBe(true);
    expect(isLisnSignalName('LISN_A_meas')).toBe(true);
    expect(isLisnSignalName('V(v_out)')).toBe(false);
    expect(isLisnSignalName('I(L1)')).toBe(false);
  });

  it('computes CISPR 16 and CISPR 25 quasi-peak conducted-EMI limits', () => {
    expect(cisprLimitDbuv(100e3, 'cispr16-class-b')).toBeNull();
    expect(cisprLimitDbuv(150e3, 'cispr16-class-b')).toBeCloseTo(66, 3);
    expect(cisprLimitDbuv(500e3, 'cispr16-class-b')).toBeCloseTo(56, 3);
    expect(cisprLimitDbuv(2e6, 'cispr16-class-b')).toBeCloseTo(56, 3);
    expect(cisprLimitDbuv(10e6, 'cispr16-class-b')).toBeCloseTo(60, 3);
    expect(cisprLimitDbuv(200e3, 'cispr16-class-a')).toBeCloseTo(79, 3);
    expect(cisprLimitDbuv(200e3, 'cispr25-class-3')).toBeCloseTo(70, 3);
    expect(cisprLimitDbuv(200e3, 'cispr25-class-5')).toBeCloseTo(58, 3);
    expect(cisprLimitDbuv(1e6, 'none')).toBeNull();
  });

  it('switches to LISN EMI (dBuV) mode with CISPR limit overlay and Blackman toggle', async () => {
    const spy = vi.spyOn(client, 'computeCispr16').mockResolvedValue({
      signalName: 'LISN.1_meas',
      useBlackman: true,
      baseFrequency: 100e3,
      sampleCount: 16,
      frequencies: [0, 100e3, 200e3, 300e3, 400e3],
      magnitudesVolts: [0, 0.001, 0.005, 0.002, 0.0005],
      magnitudesDbuv: [0, 60.0, 73.98, 66.02, 53.98],
    });

    const time = Array.from({ length: 16 }, (_, i) => i * 1e-6);
    render(
      <FftPanel
        time={time}
        signals={{ 'V(v_out)': time.map(() => 12), 'LISN.1_meas': time.map(() => 0.01) }}
        activeSignals={['V(v_out)', 'LISN.1_meas']}
        viewStart={0}
        viewEnd={time[time.length - 1]}
      />,
    );

    const lisnBtn = screen.getByTestId('fft-lisn-emi-btn');
    fireEvent.click(lisnBtn);
    expect(screen.getByLabelText('EMI limit standard')).toBeDefined();
    fireEvent.click(screen.getByLabelText('Blackman window'));

    fireEvent.click(screen.getByRole('button', { name: 'Compute FFT' }));
    await waitFor(() => {
      expect(spy).toHaveBeenCalledWith(expect.objectContaining({ signalName: 'LISN.1_meas' }), true);
      expect(screen.queryByLabelText('FFT harmonics')).toBeNull();
      expect(screen.getByTestId('fft-peak-dbuv').textContent).toContain('200');
      expect(screen.getByTestId('fft-emi-margin')).toBeDefined();
      expect(screen.getByTestId('fft-emi-limit-line')).toBeDefined();
      expect(screen.getByTestId('fft-emi-table')).toBeDefined();
    });
  });

  it('auto-scales EMI Y-axis above 120 dBuV without clipping tall peaks', async () => {
    vi.spyOn(client, 'computeCispr16').mockResolvedValue({
      signalName: 'LISN.1_meas',
      useBlackman: false,
      baseFrequency: 100e3,
      sampleCount: 16,
      frequencies: [0, 100e3, 200e3, 300e3],
      magnitudesVolts: [0, 0.001, 5.62, 0.01],
      magnitudesDbuv: [0, 60.0, 135.0, 80.0],
    });

    const time = Array.from({ length: 16 }, (_, i) => i * 1e-6);
    const { container } = render(
      <FftPanel
        time={time}
        signals={{ 'LISN.1_meas': time.map(() => 1.0) }}
        activeSignals={['LISN.1_meas']}
        viewStart={0}
        viewEnd={time[time.length - 1]}
      />,
    );

    fireEvent.click(screen.getByTestId('fft-lisn-emi-btn'));
    fireEvent.click(screen.getByRole('button', { name: 'Compute FFT' }));
    await waitFor(() => {
      expect(screen.getByTestId('fft-peak-dbuv').textContent).toContain('135.0');
    });
    // Peak 135 dBuV -> emiScaleMax = 140 dBuV, so bar height = (135/140)*120 = 115.7 (< 120)
    const rects = Array.from(container.querySelectorAll('svg.fft-spectrum rect'));
    const maxHeight = Math.max(...rects.map((r) => Number(r.getAttribute('height'))));
    expect(maxHeight).toBeCloseTo((135 / 140) * 120, 1);
    expect(maxHeight).toBeLessThan(120);
  });

  it('downsamples large CISPR-16 spectra with max-hold buckets', async () => {
    const bins = 4096;
    const freqs = Array.from({ length: bins }, (_, k) => k * 1000);
    const volts = Array.from({ length: bins }, (_, k) => (k === 200 ? 0.01 : 1e-4));
    const dbuv = volts.map((v) => 20 * Math.log10(v * 1e6));
    vi.spyOn(client, 'computeCispr16').mockResolvedValue({
      signalName: 'LISN.1_meas',
      useBlackman: false,
      baseFrequency: 1000,
      sampleCount: bins * 2,
      frequencies: freqs,
      magnitudesVolts: volts,
      magnitudesDbuv: dbuv,
    });

    const time = Array.from({ length: 16 }, (_, i) => i * 1e-6);
    const { container } = render(
      <FftPanel
        time={time}
        signals={{ 'LISN.1_meas': time.map(() => 0.01) }}
        activeSignals={['LISN.1_meas']}
        viewStart={0}
        viewEnd={time[time.length - 1]}
      />,
    );

    fireEvent.click(screen.getByTestId('fft-lisn-emi-btn'));
    fireEvent.click(screen.getByRole('button', { name: 'Compute FFT' }));
    await waitFor(() => {
      expect(screen.getByTestId('fft-emi-table')).toBeDefined();
    });
    const rects = container.querySelectorAll('svg.fft-spectrum rect');
    expect(rects.length).toBeGreaterThan(0);
    expect(rects.length).toBeLessThanOrEqual(250);
  });
});
