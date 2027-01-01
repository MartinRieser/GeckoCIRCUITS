package gecko.core.signal;

import gecko.core.datacontainer.DataContainerSimple;
import gecko.core.GeckoInvalidArgumentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for CharacteristicsCalculator - signal analysis for RMS, THD, AVG, MIN/MAX.
 */
class CharacteristicsCalculatorTest {

    private DataContainerSimple dataContainer;
    private static final double DELTA = 1e-6;

    @BeforeEach
    void setUp() {
        dataContainer = DataContainerSimple.fabricArrayTimeSeries(1, 200);
    }

    // ====================================================
    // Basic Characteristics Tests
    // ====================================================

    @Test
    void testCalculateFabric_BasicSignal() {
        // Create a simple DC signal at 5V
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertNotNull(calc);
        assertTrue(calc.isValid());
    }

    @Test
    void testGetAVGValue_DCSignal() {
        // DC signal at 5V
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertEquals(5.0, calc.getAVGValue(0), DELTA);
    }

    @Test
    void testGetRMS2Value_DCSignal() {
        // DC signal at 5V - RMS should equal DC value
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertEquals(5.0, calc.getRMS2Value(0), DELTA);
    }

    @Test
    void testGetMinMaxValue_VariableSignal() {
        // Signal varying from -10 to +10
        setRampSignal(dataContainer, 0, -10.0, 10.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertEquals(-10.0, calc.getMinValue(0), 0.3);
        assertEquals(10.0, calc.getMaxValue(0), 0.3);
    }

    @Test
    void testGetPeakToPeakValue() {
        // Signal varying from -10 to +10, peak-to-peak = 20
        setRampSignal(dataContainer, 0, -10.0, 10.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertEquals(20.0, calc.getPeakToPeakValue(0), 0.3);
    }

    // ====================================================
    // Caching Tests
    // ====================================================

    @Test
    void testCalculateFabric_Caching() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc1 = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);
        CharacteristicsCalculator calc2 = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        // Should return cached instance
        assertSame(calc1, calc2);
    }

    @Test
    void testCalculateFabric_CachingInvalidatedByDifferentRange() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc1 = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);
        CharacteristicsCalculator calc2 = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.5, 0.99);

        // Different range - should return new instance
        assertNotSame(calc1, calc2);
    }

    // ====================================================
    // Exception Tests
    // ====================================================

    @Test
    void testGetChannelCharacteristics_InvalidChannel() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertThrows(GeckoInvalidArgumentException.class, () -> {
            calc.getChannelCharacteristics(999);
        });
    }

    @Test
    void testCalculateFabric_NegativeStartThrowsIndexOutOfBounds() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        IndexOutOfBoundsException ex = assertThrows(IndexOutOfBoundsException.class,
                () -> CharacteristicsCalculator.calculateFabric(dataContainer, -0.05, 0.5));
        assertTrue(ex.getMessage().contains("lower bound"));
    }

    @Test
    void testCalculateFabric_EndPastMaxTimePlusToleranceThrowsIndexOutOfBounds() {
        setConstantSignal(dataContainer, 0, 5.0, 100); // maxTime = 0.99

        IndexOutOfBoundsException ex = assertThrows(IndexOutOfBoundsException.class,
                () -> CharacteristicsCalculator.calculateFabric(dataContainer, 0.0, 1.5));
        assertTrue(ex.getMessage().contains("upper bound"));
    }

    @Test
    void testGetChannelCharacteristics_ValidChannel() throws GeckoInvalidArgumentException {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        double[] characteristics = calc.getChannelCharacteristics(0);

        assertNotNull(characteristics);
        assertEquals(9, characteristics.length);  // 9 total channels
        assertEquals(5.0, characteristics[0], DELTA);  // AVG
        assertEquals(5.0, characteristics[1], DELTA);  // RMS
    }

    // ====================================================
    // Validity Tests
    // ====================================================

    @Test
    void testIsValid_AfterCalculation() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        assertTrue(calc.isValid());
    }

    @Test
    void testSetInvalid() {
        setConstantSignal(dataContainer, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(
            dataContainer, 0.0, 0.99);

        calc.setInvalid();
        assertFalse(calc.isValid());
    }

    @Test
    void testDCSignal_ShapeFactorAndNoNaN() {
        DataContainerSimple dc = DataContainerSimple.fabricArrayTimeSeries(1, 200);
        setConstantSignal(dc, 0, 5.0, 100);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(dc, 0.0, 0.99);

        assertEquals(5.0, calc.getAVGValue(0), 1e-6);
        assertEquals(5.0, calc.getRMS2Value(0), 1e-6);
        assertEquals(1.0, calc.getShapeValue(0), 1e-6, "DC shape factor must be dimensionless ~1.0");
        assertEquals(0.0, calc.getTHDValue(0), 1e-6, "DC THD must be 0, never NaN");
        assertEquals(0.0, calc.getKlirrValue(0), 1e-6, "DC Klirr must be 0, never NaN");
        assertEquals(0.0, calc.getRippleValue(0), 1e-6, "DC ripple must be 0, never NaN");
        assertFalse(Double.isNaN(calc.getTHDValue(0)));
        assertFalse(Double.isNaN(calc.getKlirrValue(0)));
        assertFalse(Double.isNaN(calc.getRippleValue(0)));
    }

    @Test
    void testZeroSignal_NoNaN() {
        DataContainerSimple zero = DataContainerSimple.fabricArrayTimeSeries(1, 100);
        setConstantSignal(zero, 0, 0.0, 50);

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(zero, 0.0, 0.49);

        assertEquals(0.0, calc.getAVGValue(0), 1e-12);
        assertEquals(0.0, calc.getRMS2Value(0), 1e-12);
        assertEquals(0.0, calc.getShapeValue(0), 1e-12);
        assertEquals(0.0, calc.getTHDValue(0), 1e-12);
        assertEquals(0.0, calc.getKlirrValue(0), 1e-12);
        assertEquals(0.0, calc.getRippleValue(0), 1e-12);
    }

    @Test
    void testPureSine_ExactShapeFactorAndZeroTHD() {
        final int intervals = 400;
        final double period = 0.02; // 50 Hz
        final double amp = 10.0;
        DataContainerSimple sine = DataContainerSimple.fabricArrayTimeSeries(1, intervals + 1);
        for (int i = 0; i <= intervals; i++) {
            double t = period * i / intervals;
            sine.insertValuesAtEnd(new float[]{(float) (amp * Math.sin(2.0 * Math.PI * t / period))}, t);
        }

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(sine, 0.0, period);

        assertEquals(0.0, calc.getAVGValue(0), 1e-5);
        assertEquals(amp / Math.sqrt(2.0), calc.getRMS2Value(0), 1e-4);
        assertEquals(Math.PI / (2.0 * Math.sqrt(2.0)), calc.getShapeValue(0), 1e-4,
                "Pure sine shape factor must be pi / (2 * sqrt(2)) ~ 1.1107");
        assertEquals(0.0, calc.getTHDValue(0), 1e-3, "Pure sine THD must be ~0 and never NaN");
        assertEquals(0.0, calc.getKlirrValue(0), 1e-3, "Pure sine Klirr must be ~0 and never NaN");
        assertFalse(Double.isNaN(calc.getTHDValue(0)));
        assertFalse(Double.isNaN(calc.getKlirrValue(0)));
        assertEquals(-amp, calc.getMinValue(0), 1e-4);
        assertEquals(amp, calc.getMaxValue(0), 1e-4);
        assertEquals(2.0 * amp, calc.getPeakToPeakValue(0), 1e-4);
    }

    @Test
    void testTwoTone_ExactRMSAndTHD() {
        final int intervals = 512;
        final double period = 0.02;
        final double a1 = 10.0;
        final double a3 = 3.0;
        DataContainerSimple twoTone = DataContainerSimple.fabricArrayTimeSeries(1, intervals + 1);
        for (int i = 0; i <= intervals; i++) {
            double t = period * i / intervals;
            double omega = 2.0 * Math.PI / period;
            float v = (float) (a1 * Math.sin(omega * t) + a3 * Math.sin(3.0 * omega * t));
            twoTone.insertValuesAtEnd(new float[]{v}, t);
        }

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(twoTone, 0.0, period);

        double expectedRms = Math.sqrt((a1 * a1 + a3 * a3) / 2.0);
        double expectedThd = a3 / a1;
        double expectedKlirr = a3 / Math.sqrt(a1 * a1 + a3 * a3);

        assertEquals(0.0, calc.getAVGValue(0), 1e-4);
        assertEquals(expectedRms, calc.getRMS2Value(0), 1e-3);
        assertEquals(expectedThd, calc.getTHDValue(0), 1e-3);
        assertEquals(expectedKlirr, calc.getKlirrValue(0), 1e-3);
    }

    @Test
    void testVariableStepWaveform_TrapezoidalExactness() {
        // Two-level piecewise-constant waveform over [0, 1.0]:
        //   [0.0, 0.25]: value = 10.0  (many fine samples)
        //   [0.25, 1.0]: value = 2.0   (just a few coarse samples)
        // True time-weighted mean = 0.25 * 10 + 0.75 * 2 = 4.0
        // True RMS = sqrt(0.25 * 100 + 0.75 * 4) = sqrt(28)
        // True shape = RMS / mean = sqrt(28) / 4
        DataContainerSimple varStep = DataContainerSimple.fabricArrayTimeSeries(1, 200);
        double[] fineTimes = {0.0, 0.02, 0.04, 0.06, 0.08, 0.10, 0.12, 0.14, 0.16, 0.18, 0.20, 0.22, 0.24, 0.25};
        for (double t : fineTimes) {
            varStep.insertValuesAtEnd(new float[]{10.0f}, t);
        }
        double[] coarseTimes = {0.2501, 0.5, 0.75, 1.0};
        for (double t : coarseTimes) {
            varStep.insertValuesAtEnd(new float[]{2.0f}, t);
        }
        CharacteristicsCalculator pulseCalc = CharacteristicsCalculator.calculateFabric(varStep, 0.0, 1.0);
        assertEquals(4.0, pulseCalc.getAVGValue(0), 0.01, "Time-weighted mean must not be biased by sample density");
        assertEquals(Math.sqrt(28.0), pulseCalc.getRMS2Value(0), 0.02);
        assertEquals(Math.sqrt(28.0) / 4.0, pulseCalc.getShapeValue(0), 0.01);

        // Linear ramp y(t) = 10 * t on [0, 1.0], heavily clustered near t=0 and sparse near t=1
        DataContainerSimple ramp = DataContainerSimple.fabricArrayTimeSeries(1, 60);
        // y(t) = 10 * t on [0, 1.0], heavily clustered near t=0 and sparse near t=1
        double[] ts = {0.0, 0.001, 0.002, 0.005, 0.01, 0.02, 0.03, 0.05, 0.1, 0.5, 1.0};
        for (double t : ts) {
            ramp.insertValuesAtEnd(new float[]{(float) (10.0 * t)}, t);
        }

        CharacteristicsCalculator calc = CharacteristicsCalculator.calculateFabric(ramp, 0.0, 1.0);
        // Exact trapezoidal integral of y(t)^2 = (10*t)^2 on ts
        double trapSq = 0.0;
        for (int i = 0; i < ts.length - 1; i++) {
            double y0 = 10.0 * ts[i];
            double y1 = 10.0 * ts[i + 1];
            trapSq += 0.5 * (y0 * y0 + y1 * y1) * (ts[i + 1] - ts[i]);
        }
        assertEquals(5.0, calc.getAVGValue(0), 1e-4, "Trapezoidal mean on linear ramp must be exact");
        assertEquals(Math.sqrt(trapSq), calc.getRMS2Value(0), 1e-4, "Non-uniform RMS must match trapezoidal integral");
        assertEquals(0.0, calc.getMinValue(0), 1e-6);
        assertEquals(10.0, calc.getMaxValue(0), 1e-6, "Endpoint sample at rng2 must be included in max");
        assertEquals(10.0, calc.getPeakToPeakValue(0), 1e-6);
        assertEquals(calc.getRMS2Value(0) / 5.0, calc.getShapeValue(0), 1e-5);

        // Sub-step window [0.25, 0.75] interpolated inside the [0.1, 0.5] and [0.5, 1.0] segments:
        // y(0.25) = 2.5, y(0.5) = 5.0, y(0.75) = 7.5 -> mean = 5.0, min = 2.5, max = 7.5
        CharacteristicsCalculator sub = CharacteristicsCalculator.calculateFabric(ramp, 0.25, 0.75);
        double subTrapSq = (0.5 * (2.5 * 2.5 + 5.0 * 5.0) * 0.25 + 0.5 * (5.0 * 5.0 + 7.5 * 7.5) * 0.25) / 0.5;
        assertEquals(5.0, sub.getAVGValue(0), 1e-4);
        assertEquals(2.5, sub.getMinValue(0), 1e-4);
        assertEquals(7.5, sub.getMaxValue(0), 1e-4);
        assertEquals(5.0, sub.getPeakToPeakValue(0), 1e-4);
        assertEquals(Math.sqrt(subTrapSq), sub.getRMS2Value(0), 1e-4);
    }

    // ====================================================
    // Helper Methods for Creating Test Data
    // ====================================================

    private void setConstantSignal(DataContainerSimple container, int row, double value, int samples) {
        for (int i = 0; i < samples; i++) {
            container.insertValuesAtEnd(new float[]{(float) value}, i * 0.01);
        }
    }

    private void setRampSignal(DataContainerSimple container, int row, double min, double max, int samples) {
        for (int i = 0; i < samples; i++) {
            double fraction = (double) i / (samples - 1);
            float val = (float) (min + (max - min) * fraction);
            container.insertValuesAtEnd(new float[]{val}, i * 0.01);
        }
    }
}
