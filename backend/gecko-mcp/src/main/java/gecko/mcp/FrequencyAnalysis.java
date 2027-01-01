/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY
 *  WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 *  PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.SimulationResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Frequency-domain analysis tools for power electronics:
 * <ul>
 *   <li>{@link #fftAnalysis(Map)}: radix-2 FFT, THD %, harmonic table, and IEC 61000-3-2 Class A check</li>
 *   <li>{@link #bodeSweep(Map)}: stepped-sine small-signal Bode sweep across switching circuits</li>
 * </ul>
 */
final class FrequencyAnalysis {

    private static final double SQRT2 = Math.sqrt(2.0);

    /** IEC 61000-3-2 Class A odd/even harmonic current limits (Amperes RMS, H2..H40). */
    private static final Map<Integer, Double> IEC_61000_3_2_CLASS_A = Map.ofEntries(
            Map.entry(2, 1.08), Map.entry(3, 2.30), Map.entry(4, 0.43), Map.entry(5, 1.14),
            Map.entry(6, 0.30), Map.entry(7, 0.77), Map.entry(8, 0.23), Map.entry(9, 0.40),
            Map.entry(10, 0.184), Map.entry(11, 0.33), Map.entry(13, 0.21)
    );

    private FrequencyAnalysis() {
    }

    /**
     * Simulates the circuit and computes a steady-state radix-2 FFT with harmonic
     * magnitudes (H1..H40), THD %, and optional standard compliance check.
     *
     * @param args tool arguments containing {@code circuit_path}, {@code signal}, and optional FFT settings
     * @return map containing DC offset, fundamental, THD %, harmonics, and optional violations
     */
    static Map<String, Object> fftAnalysis(Map<String, Object> args) {
        Path path = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        String signalName = args.get("signal") != null ? String.valueOf(args.get("signal")) : null;
        if (signalName == null || signalName.isBlank()) {
            throw new IllegalArgumentException("signal is required");
        }
        double startFrac = args.get("window_start_frac") instanceof Number n
                ? Math.max(0.0, Math.min(0.95, n.doubleValue())) : 0.5;
        String windowType = args.get("window") != null ? String.valueOf(args.get("window")).toLowerCase(Locale.ROOT) : "hann";
        String standard = args.get("standard") != null ? String.valueOf(args.get("standard")).toLowerCase(Locale.ROOT) : null;
        int requestedN = args.get("fft_size") instanceof Number n ? n.intValue() : 2048;
        int nFft = nearestPow2(Math.max(256, Math.min(16384, requestedN)));

        SimulationResult res = RunOptions.runRaw(path, args);
        if (!res.isSuccess()) {
            throw new IllegalStateException("Simulation failed: " + res.getErrorMessage());
        }
        int sigIdx = findSignalIndex(res.getSignalNames(), signalName);
        if (sigIdx < 0) {
            throw new IllegalArgumentException("Signal '" + signalName + "' not found. Available: " + List.of(res.getSignalNames()));
        }
        double[] time = res.getTimeArray();
        float[] raw = res.getSignalData(sigIdx);
        double reqStart = args.get("start_time") instanceof Number n ? n.doubleValue() : Double.NaN;
        double reqEnd = args.get("end_time") instanceof Number n ? n.doubleValue() : Double.NaN;
        if (Double.isFinite(reqStart) || Double.isFinite(reqEnd)) {
            int total = Math.min(time.length, raw.length);
            int i0 = 0;
            int i1 = total;
            if (Double.isFinite(reqStart) && reqStart > 0.0) {
                for (int i = 0; i < total; i++) {
                    if (time[i] >= reqStart) {
                        i0 = i;
                        break;
                    }
                }
            }
            if (Double.isFinite(reqEnd) && reqEnd > 0.0) {
                for (int i = total - 1; i >= i0; i--) {
                    if (time[i] <= reqEnd) {
                        i1 = i + 1;
                        break;
                    }
                }
            }
            if (i1 > i0 + 16) {
                double[] subT = java.util.Arrays.copyOfRange(time, i0, i1);
                float[] subR = java.util.Arrays.copyOfRange(raw, i0, i1);
                return computeFftMetrics(subT, subR, signalName, 0.0, nFft, windowType, standard);
            }
        }
        return computeFftMetrics(time, raw, signalName, startFrac, nFft, windowType, standard);
    }

    /**
     * Computes radix-2 FFT metrics on sampled time-series arrays. Uses Parseval-compensated
     * energy summation across adjacent bins when Hann-windowed so non-coherent signals stay accurate.
     *
     * @param time       monotonic time vector (s)
     * @param raw        sampled signal values
     * @param signalName display label for the analyzed signal
     * @param startFrac  fraction (0..0.95) where the steady-state window begins
     * @param nFft       power-of-2 FFT length
     * @param windowType window function ({@code "hann"} or {@code "rect"})
     * @param standard   optional compliance standard ({@code "iec61000-3-2"})
     * @return structured FFT result map
     */
    static Map<String, Object> computeFftMetrics(
            double[] time, float[] raw, String signalName,
            double startFrac, int nFft, String windowType, String standard) {
        int total = Math.min(time.length, raw.length);
        int i0 = Math.max(0, Math.min(total - 2, (int) Math.floor(total * startFrac)));
        int rawWindowSamples = total - i0;
        double t0 = time[i0];
        double t1 = time[total - 1];
        double span = Math.max(1e-18, t1 - t0);
        double fs = nFft / span;
        double rawFs = rawWindowSamples > 1 ? ((rawWindowSamples - 1) / span) : fs;
        double sourceNyquistHz = rawFs * 0.5;
        boolean downsampled = rawWindowSamples > nFft;

        double[] re = new double[nFft];
        double[] im = new double[nFft];
        double mean = 0;
        int cursor = i0;
        if (downsampled) {
            // Boxcar bin-average over each output sample period to reduce aliasing before FFT
            double binWidth = span / nFft;
            int left = i0;
            for (int k = 0; k < nFft; k++) {
                double bStart = t0 + k * binWidth;
                double bEnd = bStart + binWidth;
                while (left < total - 1 && time[left] < bStart) {
                    left++;
                }
                int right = left;
                double sum = 0.0;
                int cnt = 0;
                while (right < total && time[right] < bEnd) {
                    double v = raw[right];
                    if (Double.isFinite(v)) {
                        sum += v;
                        cnt++;
                    }
                    right++;
                }
                if (cnt > 0) {
                    re[k] = sum / cnt;
                } else {
                    int idx = Math.min(total - 1, left);
                    double v = raw[idx];
                    re[k] = Double.isFinite(v) ? v : 0.0;
                }
                mean += re[k];
                left = Math.max(i0, right - 1);
            }
        } else {
            for (int k = 0; k < nFft; k++) {
                double targetT = t0 + (k / (double) nFft) * span;
                while (cursor < total - 2 && time[cursor + 1] < targetT) {
                    cursor++;
                }
                double dtSeg = time[cursor + 1] - time[cursor];
                double alpha = dtSeg > 0 ? Math.max(0, Math.min(1, (targetT - time[cursor]) / dtSeg)) : 0;
                double v = raw[cursor] + alpha * (raw[cursor + 1] - raw[cursor]);
                re[k] = Double.isFinite(v) ? v : 0;
                mean += re[k];
            }
        }
        mean /= nFft;

        double[] centered = new double[nFft];
        for (int k = 0; k < nFft; k++) {
            centered[k] = re[k] - mean;
        }
        String effectiveWindow = windowType;
        String windowWarning = null;

        double winSum = 0;
        double winSqSum = 0;
        for (int k = 0; k < nFft; k++) {
            double w = "hann".equals(effectiveWindow) ? 0.5 * (1.0 - Math.cos((2.0 * Math.PI * k) / nFft)) : 1.0;
            re[k] = centered[k] * w;
            im[k] = 0.0;
            winSum += w;
            winSqSum += w * w;
        }
        double enbw = winSum > 0.0 ? (nFft * winSqSum) / (winSum * winSum) : 1.0;
        radix2Fft(re, im);

        int half = nFft / 2;
        double[] mag = new double[half];
        double norm = winSum > 0 ? (2.0 / winSum) : 1.0;
        int fundBin = 1;
        double fundMag = 0;
        for (int b = 1; b < half; b++) {
            mag[b] = Math.hypot(re[b], im[b]) * norm;
            if (mag[b] > fundMag) {
                fundMag = mag[b];
                fundBin = b;
            }
        }
        // A Hann window on a single-cycle window (fundBin == 1) spreads 50% of H1 into bin 2 (H2),
        // producing ~50% phantom THD on a pure sine wave. Fall back to rectangular windowing.
        if ("hann".equals(effectiveWindow) && fundBin < 2) {
            effectiveWindow = "rect";
            windowWarning = "Window covers fewer than 2 fundamental cycles (fundBin=" + fundBin
                    + "); switched from Hann to rectangular window to avoid H1 mainlobe leakage into H2. "
                    + "Use >= 2 cycles (longer duration or smaller window_start_frac) for Hann-windowed FFT.";
            System.arraycopy(centered, 0, re, 0, nFft);
            java.util.Arrays.fill(im, 0.0);
            radix2Fft(re, im);
            norm = 2.0 / nFft;
            fundBin = 1;
            fundMag = 0;
            for (int b = 1; b < half; b++) {
                mag[b] = Math.hypot(re[b], im[b]) * norm;
                if (mag[b] > fundMag) {
                    fundMag = mag[b];
                    fundBin = b;
                }
            }
        }
        double fundFreq = (fundBin * fs) / nFft;

        List<Map<String, Object>> harmonics = new ArrayList<>();
        List<Map<String, Object>> violations = new ArrayList<>();
        double harmSqSum = 0;
        // Clamp Hann energy-summing radius so adjacent harmonic windows never overlap
        // (e.g. a 2-cycle window places H1 at bin 2 and H2 at bin 4; ±2 would pull H1 into H2).
        int hannRadius = (fundBin >= 5) ? 2 : (fundBin >= 3) ? 1 : 0;
        for (int h = 1; h <= 40; h++) {
            int centerBin = fundBin * h;
            if (centerBin >= half) break;
            double hMag = mag[centerBin];
            if ("hann".equals(effectiveWindow) && hannRadius > 0) {
                int lo = Math.max(1, centerBin - hannRadius);
                int hi = Math.min(half - 1, centerBin + hannRadius);
                if (hi > lo) {
                    double pSum = 0;
                    for (int b = lo; b <= hi; b++) {
                        pSum += mag[b] * mag[b];
                    }
                    // For a Hann window (ENBW = 1.5), compensate only when summing sidelobes.
                    // If a boundary bin clamps off one side, subtract that missing 0.25 sidelobe weight.
                    double effEnbw = enbw;
                    if (lo > centerBin - 1) effEnbw -= 0.25;
                    if (hi < centerBin + 1) effEnbw -= 0.25;
                    hMag = Math.sqrt(pSum / Math.max(1.0, effEnbw));
                    if (h == 1) {
                        fundMag = hMag;
                    }
                }
            }
            double hRms = hMag / SQRT2;
            if (h >= 2) harmSqSum += hMag * hMag;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("order", h);
            row.put("frequency_hz", fundFreq * h);
            row.put("magnitude_peak", hMag);
            row.put("magnitude_rms", hRms);
            row.put("pct_of_fundamental", fundMag > 0 ? (hMag / fundMag) * 100.0 : 0.0);
            if ("iec61000-3-2".equals(standard) && h >= 2) {
                double limit = iecLimit(h);
                row.put("limit_rms", limit);
                boolean pass = hRms <= limit;
                row.put("pass", pass);
                if (!pass) {
                    violations.add(Map.of("order", h, "measured_rms", hRms, "limit_rms", limit));
                }
            }
            harmonics.add(row);
        }
        double thdPct = fundMag > 1e-12 ? (Math.sqrt(harmSqSum) / fundMag) * 100.0 : 0.0;

        // Conducted EMI peak above 150 kHz (CISPR-11/32 band start) when Nyquist >= 150 kHz
        double nyquistHz = fs * 0.5;
        Double emiPeakDbua = null;
        Double emiPeakHz = null;
        if (nyquistHz >= 150_000.0) {
            double peakRmsA = 0.0;
            double peakFreq = 150_000.0;
            double df = fs / nFft;
            for (int b = 1; b < half; b++) {
                double f = b * df;
                if (f >= 150_000.0) {
                    double rmsA = mag[b] / SQRT2;
                    if (rmsA > peakRmsA) {
                        peakRmsA = rmsA;
                        peakFreq = f;
                    }
                }
            }
            emiPeakDbua = 20.0 * Math.log10(Math.max(peakRmsA * 1e6, 1.0));
            emiPeakHz = peakFreq;
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("signal", signalName);
        out.put("fft_size", nFft);
        out.put("window", effectiveWindow);
        if (windowWarning != null) {
            out.put("window_warning", windowWarning);
        }
        out.put("nyquist_hz", nyquistHz);
        out.put("raw_sample_count", rawWindowSamples);
        out.put("source_nyquist_hz", sourceNyquistHz);
        if (downsampled && sourceNyquistHz > nyquistHz * 1.05) {
            out.put("aliasing_warning", String.format(Locale.ROOT,
                    "Downsampled %d raw samples to %d FFT points (Nyquist %.1f Hz -> %.1f Hz). "
                            + "Applied boxcar bin-averaging; increase fft_size or shorten window to inspect higher frequencies.",
                    rawWindowSamples, nFft, sourceNyquistHz, nyquistHz));
        }
        out.put("dc_component", mean);
        out.put("fundamental_hz", fundFreq);
        out.put("fundamental_peak", fundMag);
        out.put("fundamental_rms", fundMag / SQRT2);
        out.put("thd_pct", thdPct);
        out.put("harmonics", harmonics);
        if (emiPeakDbua != null) {
            out.put("emi_peak_150khz_plus_dbua", Math.round(emiPeakDbua * 10.0) / 10.0);
            out.put("emi_peak_150khz_plus_hz", emiPeakHz);
        }
        if (standard != null) {
            out.put("standard", standard);
            out.put("standard_pass", violations.isEmpty());
            out.put("violations", violations);
        }
        return out;
    }

    /**
     * Executes a parallel stepped-sine small-signal Bode sweep across switching or
     * linear circuits. Resolves the target source component's real catalog parameter
     * slots (so both LK AC voltage sources and CONTROL signal sources sweep properly).
     *
     * @param args tool arguments containing {@code circuit_path}, {@code source_component},
     *             {@code output_signal}, and optional sweep configuration
     * @return Bode magnitude/phase points plus estimated crossover, phase margin, gain margin, and -3 dB bandwidth
     * @throws Exception if parsing or parallel execution fails
     */
    static Map<String, Object> bodeSweep(Map<String, Object> args) throws Exception {
        Path path = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        String sourceComp = args.get("source_component") != null ? String.valueOf(args.get("source_component")) : null;
        String outputSig = args.get("output_signal") != null ? String.valueOf(args.get("output_signal")) : null;
        String inputSig = args.get("input_signal") != null ? String.valueOf(args.get("input_signal")) : null;
        if (sourceComp == null || outputSig == null) {
            throw new IllegalArgumentException("source_component and output_signal are required");
        }
        CircuitModel model = new CircuitFileParser().parse(path.toString());
        CircuitModel.ComponentData srcComponent = CircuitPatcher.findComponent(model, sourceComp);
        if (srcComponent == null) {
            throw new IllegalArgumentException("source_component '" + sourceComp + "' not found in circuit");
        }
        Integer freqSlot = CircuitPatcher.catalogSlot(srcComponent, "frequency");
        String freqKey = freqSlot != null ? "param" + freqSlot : "frequency";
        Integer ampSlot = CircuitPatcher.catalogSlot(srcComponent, "amplitude");
        String ampKey = ampSlot != null ? "param" + ampSlot : "amplitude";

        double fStart = args.get("f_start") instanceof Number n ? n.doubleValue() : 100.0;
        double fStop = args.get("f_stop") instanceof Number n ? n.doubleValue() : 50_000.0;
        if (!Double.isFinite(fStart) || !Double.isFinite(fStop) || fStart <= 0.0 || fStop <= fStart) {
            throw new IllegalArgumentException("bode_sweep requires 0 < f_start < f_stop, got f_start="
                    + fStart + ", f_stop=" + fStop);
        }
        int numPoints = args.get("num_points") instanceof Number n ? Math.max(2, Math.min(40, n.intValue())) : 10;
        int cycles = args.get("cycles_per_point") instanceof Number n ? Math.max(3, Math.min(20, n.intValue())) : 6;
        double settlingTime = args.get("settling_time") instanceof Number n ? Math.max(0.0, n.doubleValue()) : 0.0;
        double userDt = args.get("dt") instanceof Number n ? n.doubleValue() : 1e-6;
        Double amplitude = args.get("amplitude") instanceof Number n ? n.doubleValue() : null;
        int maxParallel = args.get("max_parallel") instanceof Number n ? Math.max(1, Math.min(8, n.intValue())) : 4;

        List<Double> freqs = new ArrayList<>(numPoints);
        double lMin = Math.log10(Math.max(1e-3, fStart));
        double lMax = Math.log10(Math.max(fStart * 1.01, fStop));
        for (int i = 0; i < numPoints; i++) {
            freqs.add(Math.pow(10, lMin + (lMax - lMin) * (i / (double) (numPoints - 1))));
        }

        Semaphore sem = new Semaphore(maxParallel);
        List<Map<String, Object>> points = new ArrayList<>(numPoints);
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Map<String, Object>>> futures = new ArrayList<>(numPoints);
            for (double f : freqs) {
                futures.add(exec.submit(() -> {
                    sem.acquire();
                    try {
                        double dt = Math.min(userDt, 1.0 / (40.0 * f));
                        double duration = settlingTime + cycles / f;
                        double startFrac = duration > 0 ? Math.max(0.5, settlingTime / duration) : 0.5;
                        Map<String, Object> runArgs = new LinkedHashMap<>();
                        runArgs.put("duration", duration);
                        runArgs.put("dt", dt);
                        Map<String, Object> overrides = new LinkedHashMap<>();
                        overrides.put(sourceComp + "." + freqKey, f);
                        if (amplitude != null) overrides.put(sourceComp + "." + ampKey, amplitude);
                        runArgs.put("parameter_overrides", overrides);
                        SimulationResult res = RunOptions.runRaw(path, runArgs);
                        if (!res.isSuccess()) {
                            return Map.of("frequency_hz", f, "status", "FAILED", "error", String.valueOf(res.getErrorMessage()));
                        }
                        int outIdx = findSignalIndex(res.getSignalNames(), outputSig);
                        if (outIdx < 0) {
                            return Map.of("frequency_hz", f, "status", "FAILED", "error", "output_signal not found");
                        }
                        double[] outPhasor = singleBinDft(res.getTimeArray(), res.getSignalData(outIdx), f, startFrac);
                        double inMag = amplitude != null ? amplitude : 1.0;
                        double inPhase = 0.0;
                        if (inputSig != null) {
                            int inIdx = findSignalIndex(res.getSignalNames(), inputSig);
                            if (inIdx >= 0) {
                                double[] inPhasor = singleBinDft(res.getTimeArray(), res.getSignalData(inIdx), f, startFrac);
                                inMag = Math.max(1e-12, inPhasor[0]);
                                inPhase = inPhasor[1];
                            }
                        }
                        double gainDb = 20.0 * Math.log10(Math.max(1e-12, outPhasor[0] / inMag));
                        double phaseDeg = normalizePhaseDeg(Math.toDegrees(outPhasor[1] - inPhase));
                        Map<String, Object> pt = new LinkedHashMap<>();
                        pt.put("status", "OK");
                        pt.put("frequency_hz", f);
                        pt.put("gain_db", round2(gainDb));
                        pt.put("phase_deg", round2(phaseDeg));
                        return pt;
                    } finally {
                        sem.release();
                    }
                }));
            }
            for (Future<Map<String, Object>> f : futures) {
                points.add(f.get());
            }
        }

        Map<String, Object> margins = computeStabilityMargins(points);

        long okCount = points.stream().filter(p -> "OK".equals(p.get("status"))).count();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", okCount == points.size() ? "COMPLETED" : (okCount > 0 ? "PARTIAL" : "FAILED"));
        out.put("succeeded", okCount);
        out.put("failed", points.size() - okCount);
        out.put("source_component", sourceComp);
        out.put("output_signal", outputSig);
        out.put("points", points);
        out.putAll(margins);
        return out;
    }

    /**
     * Unwraps a sequence of phase angles (degrees) across ±180° discontinuities so
     * interpolation and stability-margin checks operate on continuous phase curves.
     */
    static double[] unwrapPhaseDeg(double[] wrappedDeg) {
        if (wrappedDeg.length == 0) {
            return new double[0];
        }
        double[] out = new double[wrappedDeg.length];
        out[0] = wrappedDeg[0];
        for (int i = 1; i < wrappedDeg.length; i++) {
            double delta = wrappedDeg[i] - wrappedDeg[i - 1];
            while (delta > 180.0) {
                delta -= 360.0;
            }
            while (delta < -180.0) {
                delta += 360.0;
            }
            out[i] = out[i - 1] + delta;
        }
        return out;
    }

    /**
     * Extracts crossover frequency, phase margin, gain margin, and -3 dB bandwidth
     * from Bode sweep points after unwrapping phase across ±180°.
     */
    static Map<String, Object> computeStabilityMargins(List<Map<String, Object>> points) {
        List<Map<String, Object>> okPts = new ArrayList<>();
        for (Map<String, Object> p : points) {
            if ("OK".equals(p.get("status"))) {
                okPts.add(p);
            }
        }
        double[] wrapped = new double[okPts.size()];
        for (int i = 0; i < okPts.size(); i++) {
            wrapped[i] = ((Number) okPts.get(i).get("phase_deg")).doubleValue();
        }
        double[] unwrapped = unwrapPhaseDeg(wrapped);

        Double crossoverHz = null;
        Double phaseMarginDeg = null;
        Double gainMarginDb = null;
        Double bw3dbHz = null;
        double refGain = Double.NaN;
        for (int i = 0; i < okPts.size(); i++) {
            Map<String, Object> p = okPts.get(i);
            double g = ((Number) p.get("gain_db")).doubleValue();
            double ph = unwrapped[i];
            double f = ((Number) p.get("frequency_hz")).doubleValue();
            if (Double.isNaN(refGain)) refGain = g;
            if (bw3dbHz == null && g <= refGain - 3.0) {
                bw3dbHz = f;
            }
            if (i > 0) {
                Map<String, Object> prev = okPts.get(i - 1);
                double pg = ((Number) prev.get("gain_db")).doubleValue();
                double pph = unwrapped[i - 1];
                double pf = ((Number) prev.get("frequency_hz")).doubleValue();
                if (crossoverHz == null && pg >= 0.0 && g < 0.0) {
                    double frac = pg / Math.max(1e-9, pg - g);
                    crossoverHz = pf * Math.pow(f / pf, frac);
                    phaseMarginDeg = round2(180.0 + (pph + frac * (ph - pph)));
                }
                if (gainMarginDb == null && pph > -180.0 && ph <= -180.0) {
                    double frac = (pph - (-180.0)) / Math.max(1e-9, pph - ph);
                    double gAt180 = pg + frac * (g - pg);
                    gainMarginDb = round2(-gAt180);
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (crossoverHz != null) out.put("crossover_hz", round2(crossoverHz));
        if (phaseMarginDeg != null) out.put("phase_margin_deg", phaseMarginDeg);
        if (gainMarginDb != null) out.put("gain_margin_db", gainMarginDb);
        if (bw3dbHz != null) out.put("bandwidth_3db_hz", round2(bw3dbHz));
        return out;
    }

    private static double[] singleBinDft(double[] time, float[] vals, double freqHz, double startFrac) {
        int n = Math.min(time.length, vals.length);
        int i0 = Math.max(0, Math.min(n - 2, (int) Math.floor(n * startFrac)));
        double tEnd = time[n - 1];
        double period = 1.0 / Math.max(1e-12, freqHz);
        double availSpan = Math.max(0.0, tEnd - time[i0]);
        int wholeCycles = (int) Math.floor(availSpan / period);
        if (wholeCycles >= 1) {
            double tStart = tEnd - wholeCycles * period;
            while (i0 < n - 2 && time[i0] < tStart) {
                i0++;
            }
        }
        // Exclude exact closing endpoint sample when it matches an integer number of cycles
        int iEnd = (wholeCycles >= 1 && n > i0 + 2) ? n - 1 : n;
        int len = iEnd - i0;
        if (len <= 0) return new double[]{0, 0};

        double sumV = 0.0;
        double sumT = 0.0;
        int cnt = 0;
        for (int i = i0; i < iEnd; i++) {
            double v = vals[i];
            if (!Double.isFinite(v)) continue;
            sumV += v;
            sumT += time[i];
            cnt++;
        }
        if (cnt == 0) return new double[]{0, 0};
        double meanV = sumV / cnt;
        double meanT = sumT / cnt;

        // Subtract DC mean and linear drift so large DC bias / slow startup ramps do not leak into f
        double covTV = 0.0;
        double varT = 0.0;
        for (int i = i0; i < iEnd; i++) {
            double v = vals[i];
            if (!Double.isFinite(v)) continue;
            double dt = time[i] - meanT;
            covTV += dt * (v - meanV);
            varT += dt * dt;
        }
        double slope = varT > 1e-30 ? (covTV / varT) : 0.0;

        double sumRe = 0.0;
        double sumIm = 0.0;
        double winSum = 0.0;
        double omega = 2.0 * Math.PI * freqHz;
        for (int i = i0; i < iEnd; i++) {
            double v = vals[i];
            if (!Double.isFinite(v)) continue;
            double detrended = (v - meanV) - slope * (time[i] - meanT);
            double w = 0.5 * (1.0 - Math.cos((2.0 * Math.PI * (i - i0)) / len));
            double ang = omega * time[i];
            sumRe += detrended * w * Math.cos(ang);
            sumIm -= detrended * w * Math.sin(ang);
            winSum += w;
        }
        if (winSum <= 0.0) return new double[]{0, 0};
        double re = (2.0 * sumRe) / winSum;
        double im = (2.0 * sumIm) / winSum;
        return new double[]{Math.hypot(re, im), Math.atan2(im, re)};
    }

    private static void radix2Fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = re[i];
                re[i] = re[j];
                re[j] = tr;
                double ti = im[i];
                im[i] = im[j];
                im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = (-2.0 * Math.PI) / len;
            double wlenRe = Math.cos(ang);
            double wlenIm = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wRe = 1.0;
                double wIm = 0.0;
                for (int j = 0; j < len / 2; j++) {
                    double uRe = re[i + j];
                    double uIm = im[i + j];
                    double vRe = re[i + j + len / 2] * wRe - im[i + j + len / 2] * wIm;
                    double vIm = re[i + j + len / 2] * wIm + im[i + j + len / 2] * wRe;
                    re[i + j] = uRe + vRe;
                    im[i + j] = uIm + vIm;
                    re[i + j + len / 2] = uRe - vRe;
                    im[i + j + len / 2] = uIm - vIm;
                    double nextWRe = wRe * wlenRe - wIm * wlenIm;
                    wIm = wRe * wlenIm + wIm * wlenRe;
                    wRe = nextWRe;
                }
            }
        }
    }

    private static double iecLimit(int order) {
        Double explicit = IEC_61000_3_2_CLASS_A.get(order);
        if (explicit != null) return explicit;
        // IEC 61000-3-2 Class A: odd n in 15..39 -> 0.15*(15/n); even n in 8..40 -> 0.23*(8/n)
        return order % 2 == 1 ? 0.15 * (15.0 / order) : 0.23 * (8.0 / order);
    }

    static int nearestPow2(int n) {
        if (n >= (1 << 30)) {
            return 1 << 30;
        }
        int p = 1;
        while (p < n) p <<= 1;
        return p;
    }

    private static int findSignalIndex(String[] names, String query) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equalsIgnoreCase(query)) return i;
        }
        return -1;
    }

    private static double normalizePhaseDeg(double deg) {
        double p = deg % 360.0;
        if (p > 180.0) p -= 360.0;
        if (p < -180.0) p += 360.0;
        return p;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
