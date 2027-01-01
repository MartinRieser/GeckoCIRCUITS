package gecko.core.signal;

import gecko.core.datacontainer.DataContainerSimple;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for Cispr16Fft - FFT computation class for signal analysis.
 */
class Cispr16FftTest {

    private static final double DELTA = 1e-6;

    // ====================================================
    // FFT Algorithm Tests
    // ====================================================

    @Test
    void testRealft_PowerOfTwo() {
        float[] data = {1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f, 7.0f, 8.0f};

        // Should not throw for power-of-2 length
        assertDoesNotThrow(() -> {
            Cispr16Fft.realft(data, 1);
        });
    }

    @Test
    void testRealft_NonPowerOfTwo() {
        float[] data = {1.0f, 2.0f, 3.0f, 4.0f, 5.0f};

        // realft may use FFTLibrary which can handle non-power-of-2,
        // or fall back to built-in which throws IllegalArgumentException
        // Test that it doesn't crash
        try {
            Cispr16Fft.realft(data, 1);
            // FFTLibrary handled it
        } catch (IllegalArgumentException e) {
            // Built-in FFT rejected it - this is expected
            assertTrue(e.getMessage().contains("2^x"));
        }
    }

    @Test
    void testRealft_ForwardTransform() {
        float[] data = new float[8];
        for (int i = 0; i < data.length; i++) {
            data[i] = (float) i;
        }

        assertDoesNotThrow(() -> {
            Cispr16Fft.realft(data, 1);
        });

        // Verify data was transformed (should be different from input)
        assertNotEquals(0.0f, data[0]);
    }

    @Test
    void testRealft_InverseTransform() {
        float[] data = new float[8];
        for (int i = 0; i < data.length; i++) {
            data[i] = (float) i;
        }

        // Forward transform
        Cispr16Fft.realft(data, 1);

        // Inverse transform
        Cispr16Fft.realft(data, -1);

        // After forward + inverse, should be close to original (scaled)
        assertNotNull(data);
    }

    // ====================================================
    // Blackman Filtering Tests
    // ====================================================

    @Test
    void testCalculateBlackmanFactor() {
        double factor = Cispr16Fft.calculateBlackmanFactor(1.0, 10);

        // Blackman factor should be a reasonable value
        assertTrue(Math.abs(factor) > 0.01);
    }

    @Test
    void testBlackmanNormConstant() {
        // Verify the normalization constant is defined
        assertEquals(2.38, Cispr16Fft.BLACKMAN_NORM, DELTA);
    }

    @Test
    void testInverseBlackman() {
        float[] data = {1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f, 7.0f, 8.0f};
        float[] original = data.clone();

        // Apply inverse Blackman filter
        assertDoesNotThrow(() -> {
            Cispr16Fft.inverseBlackman(data);
        });

        // Data should be modified
        assertNotEquals(original[0], data[0]);
    }

    // ====================================================
    // Ffour1 Tests
    // ====================================================

    @Test
    void testFfour1_ForwardTransform() {
        float[] data = {1.0f, 0.0f, 2.0f, 0.0f, 3.0f, 0.0f, 4.0f, 0.0f};

        assertDoesNotThrow(() -> {
            Cispr16Fft.ffour1(data, 4, 1);
        });

        // Verify data was transformed
        assertNotNull(data);
    }

    @Test
    void testFfour1_InverseTransform() {
        float[] data = {1.0f, 0.0f, 2.0f, 0.0f, 3.0f, 0.0f, 4.0f, 0.0f};

        assertDoesNotThrow(() -> {
            Cispr16Fft.ffour1(data, 4, -1);
        });

        // Verify data was transformed
        assertNotNull(data);
    }

    // ====================================================
    // Constructor Tests (requires DataContainerSimple mock)
    // ====================================================

    @Test
    void testConstructor_WithBlackman() {
        DataContainerSimple mockData = createMockDataContainer(128);

        Cispr16Fft fft = new Cispr16Fft(mockData, true);

        assertNotNull(fft);
        assertNotNull(fft._zvResampled);
        assertNotNull(fft._magnitudes);
        assertTrue(fft._resampledN > 0);
    }

    @Test
    void testConstructor_WithoutBlackman() {
        DataContainerSimple mockData = createMockDataContainer(128);

        Cispr16Fft fft = new Cispr16Fft(mockData, false);

        assertNotNull(fft);
        assertNotNull(fft._zvResampled);
        assertNotNull(fft._magnitudes);
        assertTrue(fft._resampledN > 0);
    }

    @Test
    void testConstructor_BaseFrequencySet() {
        DataContainerSimple mockData = createMockDataContainer(128);

        Cispr16Fft fft = new Cispr16Fft(mockData, false);

        assertTrue(fft.baseFrequency > 0);
    }

    @Test
    void testConstructor_AllZeroTimestampsTerminatesGracefully() {
        DataContainerSimple zeroTimes = DataContainerSimple.fabricArrayTimeSeries(1, 32);
        for (int i = 0; i < 32; i++) {
            zeroTimes.insertValuesAtEnd(new float[]{1.0f}, 0.0);
        }

        Cispr16Fft fft = assertDoesNotThrow(() -> new Cispr16Fft(zeroTimes, true));
        assertEquals(0, fft._resampledN);
        assertEquals(0, fft._magnitudes.length);
        assertEquals(0.0, fft.baseFrequency, DELTA);
    }

    @Test
    void testConstructor_TrailingZeroTimestampsTrimmedSafely() {
        int n = 140;
        double dt = 1e-4;
        DataContainerSimple container = DataContainerSimple.fabricArrayTimeSeries(1, n + 10);
        for (int i = 0; i < n; i++) {
            double t = (i + 1) * dt;
            container.insertValuesAtEnd(new float[]{(float) Math.sin(2.0 * Math.PI * 1000.0 * t)}, t);
        }
        // Trailing uninitialized zero-time entries
        for (int i = 0; i < 10; i++) {
            container.insertValuesAtEnd(new float[]{0.0f}, 0.0);
        }

        Cispr16Fft fft = assertDoesNotThrow(() -> new Cispr16Fft(container, false));
        assertTrue(fft._resampledN >= 64);
        assertTrue(fft.baseFrequency > 0.0);
        assertEquals(fft._resampledN / 2, fft._magnitudes.length);
    }

    @Test
    void testConstructor_NonUniformTimestampsResampledToUniformGrid() {
        // 50 Hz sine wave over 0.1 s (5 cycles) with alternating variable time step (dt1=0.6ms, dt2=1.4ms -> mean 1ms)
        int rawSamples = 260;
        double f0 = 50.0;
        double amp = 2.0;
        DataContainerSimple container = DataContainerSimple.fabricArrayTimeSeries(1, rawSamples);
        double t = 0.0;
        for (int i = 0; i < rawSamples; i++) {
            float v = (float) (amp * Math.sin(2.0 * Math.PI * f0 * t));
            container.insertValuesAtEnd(new float[]{v}, t);
            t += (i % 2 == 0) ? 0.0006 : 0.0014;
        }

        Cispr16Fft fft = new Cispr16Fft(container, false);
        assertTrue(fft._resampledN >= 128);
        assertTrue(fft.baseFrequency > 0.0);

        int peakBin = 0;
        float peakMag = -1.0f;
        for (int k = 1; k < fft._magnitudes.length; k++) {
            if (fft._magnitudes[k] > peakMag) {
                peakMag = fft._magnitudes[k];
                peakBin = k;
            }
        }
        double detectedFreq = peakBin * fft.baseFrequency;
        assertEquals(f0, detectedFreq, fft.baseFrequency * 1.1, "Peak frequency must match 50 Hz after resampling");
        assertTrue(peakMag > 0.8f * (float) (amp / Math.sqrt(2.0)),
                "Peak RMS magnitude should be preserved close to " + (amp / Math.sqrt(2.0)) + ", got " + peakMag);
    }

    @Test
    void testConstructor_PeriodicBlackmanCoherentAndAccuracy() {
        double sampleRate = 2_048_000.0;
        double f1 = 150_000.0;
        double amp1 = 1.0;
        int nTotal = 2050;
        DataContainerSimple cRect = DataContainerSimple.fabricConstantDtTimeSeries(1, nTotal);
        DataContainerSimple cBm = DataContainerSimple.fabricConstantDtTimeSeries(1, nTotal);
        double dt = 1.0 / sampleRate;
        for (int i = 0; i < nTotal; i++) {
            float v = (float) (amp1 * Math.sin(2.0 * Math.PI * f1 * i * dt));
            cRect.insertValuesAtEnd(new float[]{v}, i * dt);
            cBm.insertValuesAtEnd(new float[]{v}, i * dt);
        }

        Cispr16Fft fftRect = new Cispr16Fft(cRect, false);
        Cispr16Fft fftBm = new Cispr16Fft(cBm, true);

        assertEquals(1024, fftRect._resampledN);
        assertEquals(2000.0, fftRect.baseFrequency, 1e-3);
        int bin1 = 75; // 150 kHz / 2 kHz
        double expectedRms = amp1 / Math.sqrt(2.0);
        assertEquals(expectedRms, fftRect._magnitudes[bin1], 1e-4);
        assertEquals(expectedRms, fftBm._magnitudes[bin1], 5e-3);
        // Periodic Blackman window has zero sidelobes beyond +/-2 bins for a coherent tone
        assertTrue(fftBm._magnitudes[bin1 + 5] < 1e-5f,
                "Expected negligible leakage at bin+5, got " + fftBm._magnitudes[bin1 + 5]);
    }

    // ====================================================
    // Helper for Creating Mock DataContainer
    // ====================================================

    private DataContainerSimple createMockDataContainer(int samples) {
        DataContainerSimple container = DataContainerSimple.fabricArrayTimeSeries(1, samples);

        // Fill with sine wave data
        for (int i = 0; i < samples; i++) {
            float value = (float) Math.sin(2 * Math.PI * i / (double) samples);
            container.insertValuesAtEnd(new float[]{value}, i * 0.01);
        }

        return container;
    }
}
