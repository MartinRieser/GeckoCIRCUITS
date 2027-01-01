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
package gecko.core.signal;

import gecko.core.math.FFTLibrary;

import java.util.Locale;

/**
 * Reusable real-signal spectral analysis utility backed by JTransforms
 * ({@link FFTLibrary#calculateForwardFFT(double[])}).
 *
 * <p>Applies a periodic window function ({@link Window#RECT}, {@link Window#HANN},
 * or {@link Window#BLACKMAN}), computes the forward real FFT, and exposes single-sided
 * peak magnitudes, phases, complex bins, and the window's equivalent noise bandwidth (ENBW).
 */
public final class SpectralAnalyzer {

    private static final double SQRT2 = Math.sqrt(2.0);
    private static final double TWO_PI = 2.0 * Math.PI;
    private static final double FOUR_PI = 4.0 * Math.PI;

    private SpectralAnalyzer() {
    }

    /**
     * Supported periodic analysis windows.
     */
    public enum Window {
        RECT("rect"),
        HANN("hann"),
        BLACKMAN("blackman");

        private final String id;

        Window(String id) {
            this.id = id;
        }

        /**
         * Lower-case identifier suitable for serialization and diagnostics.
         */
        public String id() {
            return id;
        }

        /**
         * Resolves a window name (case-insensitive). Unknown or {@code null} names
         * default to {@link #RECT}.
         */
        public static Window fromName(String name) {
            if (name == null) {
                return RECT;
            }
            return switch (name.toLowerCase(Locale.ROOT)) {
                case "hann", "hanning" -> HANN;
                case "blackman" -> BLACKMAN;
                default -> RECT;
            };
        }

        /**
         * Evaluates the periodic window coefficient at sample {@code index} of {@code length}.
         */
        public double coefficient(int index, int length) {
            return switch (this) {
                case RECT -> 1.0;
                case HANN -> 0.5 * (1.0 - Math.cos((TWO_PI * index) / length));
                case BLACKMAN -> 0.42
                        - 0.5 * Math.cos((TWO_PI * index) / length)
                        + 0.08 * Math.cos((FOUR_PI * index) / length);
            };
        }
    }

    /**
     * Result of a real-signal FFT covering bins {@code 0 .. fftSize/2 - 1}.
     *
     * @param fftSize       input sample count
     * @param window        window applied before the FFT
     * @param windowSum     sum of window coefficients (coherent gain denominator)
     * @param windowSqSum   sum of squared window coefficients
     * @param enbw          equivalent noise bandwidth in bins ({@code N * sum(w^2) / sum(w)^2})
     * @param re            real part of each bin ({@code 0 .. fftSize/2 - 1})
     * @param im            imaginary part of each bin ({@code 0 .. fftSize/2 - 1})
     * @param magnitudePeak single-sided peak magnitude ({@code |Re[0]|/sum(w)} at DC,
     *                      {@code 2*|X[k]|/sum(w)} for {@code k >= 1})
     * @param phaseRad      phase angle {@code atan2(im[k], re[k])} in radians
     */
    public record Spectrum(
            int fftSize,
            Window window,
            double windowSum,
            double windowSqSum,
            double enbw,
            double[] re,
            double[] im,
            double[] magnitudePeak,
            double[] phaseRad) {

        /**
         * Number of positive-frequency bins returned ({@code fftSize / 2}).
         */
        public int binCount() {
            return magnitudePeak.length;
        }

        /**
         * Single-sided RMS magnitude at bin {@code k} ({@code magnitudePeak[k] / sqrt(2)}).
         */
        public double magnitudeRms(int bin) {
            return magnitudePeak[bin] / SQRT2;
        }
    }

    /**
     * Computes the windowed real-signal spectrum of {@code samples} using JTransforms.
     * Supports both power-of-2 and arbitrary lengths {@code >= 2}.
     *
     * @param samples real-valued time-domain signal (not modified)
     * @param window  window function to apply ({@code null} defaults to {@link Window#RECT})
     * @return computed {@link Spectrum}
     */
    public static Spectrum analyzeReal(double[] samples, Window window) {
        if (samples == null || samples.length < 2) {
            throw new IllegalArgumentException("samples must contain at least 2 elements");
        }
        Window effectiveWindow = window != null ? window : Window.RECT;
        int n = samples.length;
        double[] work = new double[n];
        double winSum = 0.0;
        double winSqSum = 0.0;
        for (int k = 0; k < n; k++) {
            double w = effectiveWindow.coefficient(k, n);
            work[k] = samples[k] * w;
            winSum += w;
            winSqSum += w * w;
        }
        double enbw = winSum > 0.0 ? (n * winSqSum) / (winSum * winSum) : 1.0;

        FFTLibrary.calculateForwardFFT(work);

        int half = n / 2;
        double[] re = new double[half];
        double[] im = new double[half];
        double[] magPeak = new double[half];
        double[] phaseRad = new double[half];

        double dcNorm = winSum > 0.0 ? (1.0 / winSum) : 1.0;
        double acNorm = winSum > 0.0 ? (2.0 / winSum) : 1.0;

        re[0] = work[0];
        im[0] = 0.0;
        magPeak[0] = Math.abs(re[0]) * dcNorm;
        phaseRad[0] = Math.atan2(im[0], re[0]);

        for (int k = 1; k < half; k++) {
            re[k] = work[2 * k];
            im[k] = work[2 * k + 1];
            magPeak[k] = Math.hypot(re[k], im[k]) * acNorm;
            phaseRad[k] = Math.atan2(im[k], re[k]);
        }
        return new Spectrum(n, effectiveWindow, winSum, winSqSum, enbw, re, im, magPeak, phaseRad);
    }
}
