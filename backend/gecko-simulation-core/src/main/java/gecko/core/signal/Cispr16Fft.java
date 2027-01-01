/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.signal;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import gecko.core.datacontainer.AbstractDataContainer;
import gecko.core.datacontainer.DataContainerSimple;
import gecko.core.math.FFTLibrary;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

@SuppressFBWarnings(value = "PA_PUBLIC_PRIMITIVE_ATTRIBUTE",
        justification = "FFT computation class with public fields for direct data access during signal processing")
public final class Cispr16Fft {
    private static final Logger LOGGER = LogManager.getLogger(Cispr16Fft.class);


    public float[] _zvResampled;
    public float[] _magnitudes;
    public int _maximumNN;
    public int _resampledN = 0;
    private static final double BLACKMAN_A0 = 0.42;
    private static final double BLACKMAN_A1 = 0.5;
    private static final double BLACKMAN_A2 = 0.08;
    private static final double TWO_PI = Math.PI * 2;
    private static final double COEFF_1 = 0.5;
    private static final double UNIFORM_DT_REL_TOL = 1e-6;
    private static final double BLACKMAN_INV_EPS = 1e-12;
    public double baseFrequency;

    public Cispr16Fft(final DataContainerSimple data, final boolean useBlackman) {
        final double[] zvDouble = doResampling(data);
        data.deleteDataReference();
        // Note: System.gc() removed - explicit GC calls are discouraged as the JVM manages memory automatically

        if (zvDouble.length == 0) {
            _zvResampled = new float[0];
            _magnitudes = new float[0];
            return;
        }

        rescaleAmplitudeToRMS(zvDouble);

        if (useBlackman) {
            blackmanFiltering(zvDouble);
        }

        realft(zvDouble, 1);
        normalizeFFTArray(zvDouble);

        _zvResampled = new float[zvDouble.length];
        for (int i = 0; i < zvDouble.length; i++) {
            _zvResampled[i] = (float) zvDouble[i];
        }

        _magnitudes = new float[zvDouble.length / 2];
        for (int i = 0; i < _magnitudes.length; i++) {
            _magnitudes[i] = (float) Math.hypot(zvDouble[2 * i], zvDouble[2 * i + 1]);
        }
    }

    /**
     * Extracts the latest power-of-two sample window supported by the input
     * container because the built-in FFT requires {@code 2^N} samples.
     *
     * <p>Guards against trailing zero-time entries and linearly resamples onto
     * a uniform {@code 2^N} grid whenever the input timestamps are non-uniform.
     *
     * @param data input container holding the time-series waveform in row 0
     * @return double-precision resampled window of length {@code _resampledN}, or empty array
     */
    private double[] doResampling(final AbstractDataContainer data) {
        final int maxIndex = data.getMaximumTimeIndex(0);
        if (maxIndex < 1) {
            _resampledN = 0;
            _maximumNN = 0;
            baseFrequency = 0.0;
            return new double[0];
        }

        // Skip trailing uninitialized / zero-time entries with a strict lower bound.
        int endShift = 0;
        while (endShift <= maxIndex && data.getTimeValue(maxIndex - endShift, 0) == 0.0) {
            endShift++;
        }
        final int lastValidIndex = maxIndex - endShift;
        if (lastValidIndex < 1) {
            _resampledN = 0;
            _maximumNN = 0;
            baseFrequency = 0.0;
            return new double[0];
        }

        _resampledN = 1;
        while (_resampledN < lastValidIndex / 2 && _resampledN * 2 <= lastValidIndex + 1) {
            _resampledN *= 2;
        }
        if (_resampledN < 2) {
            _resampledN = (lastValidIndex + 1 >= 2) ? 2 : 0;
        }
        _maximumNN = _resampledN;
        if (_resampledN == 0) {
            baseFrequency = 0.0;
            return new double[0];
        }

        final int startIndex = Math.max(0, lastValidIndex - _resampledN);
        final double resampledStart = data.getTimeValue(startIndex, 0);
        final double lastTime = data.getTimeValue(lastValidIndex, 0);
        final double span = lastTime - resampledStart;
        if (!(span > 0.0) || !Double.isFinite(span)) {
            _resampledN = 0;
            _maximumNN = 0;
            baseFrequency = 0.0;
            return new double[0];
        }

        baseFrequency = 1.0 / span;
        final double[] out = new double[_resampledN];
        final int rawIntervals = lastValidIndex - startIndex;

        boolean uniform = (rawIntervals == _resampledN);
        if (uniform) {
            final double expectedDt = span / _resampledN;
            final double tol = UNIFORM_DT_REL_TOL * expectedDt;
            for (int i = startIndex; i < lastValidIndex; i++) {
                final double dt = data.getTimeValue(i + 1, 0) - data.getTimeValue(i, 0);
                if (Math.abs(dt - expectedDt) > tol) {
                    uniform = false;
                    break;
                }
            }
        }

        if (uniform) {
            for (int i = 0; i < _resampledN; i++) {
                out[i] = data.getValue(0, startIndex + i);
            }
        } else {
            // Linearly interpolate onto a uniform 2^N grid [resampledStart, lastTime).
            final double targetDt = span / _resampledN;
            int cursor = startIndex;
            for (int i = 0; i < _resampledN; i++) {
                final double tTarget = resampledStart + i * targetDt;
                while (cursor < lastValidIndex - 1 && data.getTimeValue(cursor + 1, 0) < tTarget) {
                    cursor++;
                }
                final double t0 = data.getTimeValue(cursor, 0);
                final double t1 = data.getTimeValue(cursor + 1, 0);
                final double v0 = data.getValue(0, cursor);
                final double v1 = data.getValue(0, cursor + 1);
                final double dt = t1 - t0;
                if (dt > 0.0) {
                    final double alpha = Math.max(0.0, Math.min(1.0, (tTarget - t0) / dt));
                    out[i] = v0 + (v1 - v0) * alpha;
                } else {
                    out[i] = v0;
                }
            }
        }

        return out;
    }
    public static final double BLACKMAN_NORM = 2.38;

    private static void blackmanFiltering(final double[] data) {
        assert data.length % 2 == 0 : "Error: data array must be even length!";
        final int n = data.length;
        // Periodic Blackman window: w[k] uses 2*pi*k/N (not N-1) for DFT periodicity.
        final double const1 = TWO_PI / n;
        data[0] *= calculateBlackmanFactor(const1, 0);
        for (int ii = 1; ii < n / 2; ii++) {
            final double factor = calculateBlackmanFactor(const1, ii);
            data[ii] *= factor;
            data[n - ii] *= factor;
        }
        data[n / 2] *= calculateBlackmanFactor(const1, n / 2);
    }

    static double calculateBlackmanFactor(final double constValue, final int index) {
        final double cosX = Math.cos(index * constValue);

        // the cos calculation is quite expensive. We need cos (2* x) here, which can be
        // calculated via the cosine addition theorem!
        final double cos2X = 2 * cosX * cosX -1;
        return BLACKMAN_NORM * (BLACKMAN_A0 - BLACKMAN_A1 * cosX + BLACKMAN_A2 * cos2X);
    }


    public static void inverseBlackman(final float[] data) {
        assert data.length % 2 == 0 : "Error: data array must be even length!";
        final int n = data.length;
        final double const1 = TWO_PI / n;
        final double f0 = calculateBlackmanFactor(const1, 0);
        data[0] = Math.abs(f0) > BLACKMAN_INV_EPS ? (float) (data[0] / f0) : 0.0f;
        for (int ii = 1; ii < n / 2; ii++) {
            final double factor = calculateBlackmanFactor(const1, ii);
            if (Math.abs(factor) > BLACKMAN_INV_EPS) {
                data[ii] = (float) (data[ii] / factor);
                data[n - ii] = (float) (data[n - ii] / factor);
            } else {
                data[ii] = 0.0f;
                data[n - ii] = 0.0f;
            }
        }
        final double fHalf = calculateBlackmanFactor(const1, n / 2);
        data[n / 2] = Math.abs(fHalf) > BLACKMAN_INV_EPS ? (float) (data[n / 2] / fHalf) : 0.0f;
    }

    private static void realft(final double[] data, final int isign) {
        try {
            if (isign > 0) {
                FFTLibrary.calculateForwardFFT(data);
            } else {
                FFTLibrary.calculateInverseFFT(data);
            }
            return;
        } catch (NoClassDefFoundError error) {
            LOGGER.error("Could not find JTransforms class library!\n"
                    + "Continue with built-in FFT algorithm.", error);
        }

        final float[] fallback = new float[data.length];
        for (int i = 0; i < data.length; i++) {
            fallback[i] = (float) data[i];
        }
        realft(fallback, isign);
        for (int i = 0; i < data.length; i++) {
            data[i] = fallback[i];
        }
    }

    /**
     * Computes the real-valued FFT in place.
     *
     * @param data input-output array whose length must be a power of two
     * @param isign {@code 1} for time-domain to frequency-domain, {@code -1} for inverse
     */
    public static void realft(final float[] data, final int isign) {

        try {
            if (isign > 0) {
                FFTLibrary.calculateForwardFFT(data);
                return;
            } else {
                FFTLibrary.calculateInverseFFT(data);
                return;
            }
        } catch (NoClassDefFoundError error) {
            LOGGER.error("Could not find JTransforms class library!\n"
                    + "Continue with built-in FFT algorithm.", error);

        }

        assert isign == 1 || isign == -1;
        final int nnn = data.length;

        if (nnn % 2 != 0) {
            throw new IllegalArgumentException("Fast Fourier Transform (FFT) is only possible with n = 2^x  data size!");
        }

        int iii, index1, index2, index3, index4, np3;
        double coeff2, h1r, h1i, h2r, h2i;
        double wrValue, wiValue, wpr, wpi, wtemp, theta;

        theta = Math.PI / (double) (nnn >> 1);
        if (isign == 1) {
            coeff2 = -0.5;
            ffour1(data, nnn >> 1, 1);
        } else {
            coeff2 = 0.5;
            theta = -theta;
        }
        wtemp = Math.sin(0.5 * theta);
        wpr = -2.0 * wtemp * wtemp;
        wpi = Math.sin(theta);
        wrValue = 1.0 + wpr;
        wiValue = wpi;
        np3 = nnn + 3;
        for (iii = 2; iii <= (nnn >> 2); iii++) {
            index4 = 1 + (index3 = -2 + np3 - (index2 = 1 + (index1 = iii + iii - 2)));
            h1r = COEFF_1 * (data[index1] + data[index3]);
            h1i = COEFF_1 * (data[index2] - data[index4]);
            h2r = -coeff2 * (data[index2] + data[index4]);
            h2i = coeff2 * (data[index1] - data[index3]);
            data[index1] = (float) (h1r + wrValue * h2r - wiValue * h2i);
            data[index2] = (float) (h1i + wrValue * h2i + wiValue * h2r);
            data[index3] = (float) (h1r - wrValue * h2r + wiValue * h2i);
            data[index4] = (float) (-h1i + wrValue * h2i + wiValue * h2r);
            wrValue = (wtemp = wrValue) * wpr - wiValue * wpi + wrValue;
            wiValue = wiValue * wpr + wtemp * wpi + wiValue;
        }
        if (isign == 1) {
            data[-1 + 1] = (float) (h1r = data[-1 + 2]) + data[-1 + 2];
            data[-1 + 2] = (float) h1r - data[-1 + 2];
        } else {
            data[-1 + 1] = (float) (COEFF_1 * (h1r = data[-1 + 1] + data[-1 + 2]));
            data[-1 + 2] = (float) (COEFF_1 * (h1r - data[-1 + 2]));
            ffour1(data, nnn >> 1, -1);
        }
    }

    // Single-precision variant of four1()
    public static void ffour1(final float[] data, final int numberPoints, final int isign) {
        int mmm;
        int istep, iii;
        double wtemp, wrr, wpr, wpi, wiii, theta;  // float precision for the trigonometric recurrences.
        float tempr, tempi;
        final int nnn = numberPoints << 1;

        int jjj = 1;

        for (iii = 1; iii < nnn; iii += 2) {  // This is the bit-reversal section of the routine.
            if (jjj > iii) {  // Exchange the two complex numbers.
                float temp = data[jjj - 1];
                data[jjj - 1] = data[iii - 1];
                data[iii - 1] = temp;
                temp = data[jjj];
                data[jjj] = data[iii];
                data[iii] = temp;
            }
            //m = nn;
            mmm = nnn >> 1;
            while ((mmm >= 2) && (jjj > mmm)) {
                jjj -= mmm;
                mmm >>= 1;
            }
            jjj += mmm;
        }

        // Here begins the Danielson-Lanczos section of the routine.
        int mmax = 2;
        while (nnn > mmax) {  // Outer loop executed log2 nn times.
            istep = mmax << 1;
            theta = isign * (TWO_PI / mmax);  // Initialize the trigonometric recurrence.
            wtemp = Math.sin(theta / 2);
            wpr = -wtemp * wtemp * 2;
            wpi = Math.sin(theta);
            wrr = 1.0;
            wiii = 0.0;
            for (mmm = 1; mmm < mmax; mmm += 2) {  // Here are the two nested inner loops.
                for (iii = mmm; iii <= nnn; iii += istep) {
                    jjj = iii + mmax;  // This is the Danielson-Lanczos for mula:
                    tempr = (float) (wrr * data[jjj - 1] - wiii * data[jjj]);
                    tempi = (float) (wrr * data[jjj] + wiii * data[jjj - 1]);
                    data[jjj - 1] = data[iii - 1] - tempr;
                    data[jjj] = data[iii] - tempi;
                    data[iii - 1] += tempr;
                    data[iii] += tempi;
                }
                wrr = (wtemp = wrr) * wpr - wiii * wpi + wrr;  // Trigonometric recurrence.
                wiii = wiii * wpr + wtemp * wpi + wiii;
            }
            mmax = istep;
        }
    }

    private static void normalizeFFTArray(final double[] data) {
        final int dataSize = data.length;
        final double normalizeFactor = 2.0 / dataSize;
        for (int i = 0; i < dataSize; i++) {
            data[i] *= normalizeFactor;
        }
    }

    private static void rescaleAmplitudeToRMS(final double[] real) {
        final double sqrt2 = Math.sqrt(2.0);
        for (int i = 0; i < real.length; i++) {
            real[i] /= sqrt2;
        }
    }
}
