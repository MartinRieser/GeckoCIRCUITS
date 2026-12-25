/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PwmAdcEncoderControlTest {

    private static void setTime(final AbstractControlCalculatable calc, final double t) {
        calc.setSimulationTime(t);
    }

    @Test
    void pwm3phTriggersAtExactValleyPeakCustomAndDividerWithNoShootThrough() {
        final double fPwm = 10_000.0; // T = 100 us
        final double dt = 1e-6;
        final double[] dU = {0.2};
        final double[] dV = {0.5};
        final double[] dW = {0.8};
        final double[] en = {1.0};

        // 1. Valley trigger every 2nd period (0, 200, 400 us)
        final PwmThreePhaseCalculator pwmDiv2 = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 2e-6,
                PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 2,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        pwmDiv2.initializeAtSimulationStart(dt);
        pwmDiv2._inputSignal[0] = dU;
        pwmDiv2._inputSignal[1] = dV;
        pwmDiv2._inputSignal[2] = dW;
        pwmDiv2._inputSignal[3] = en;

        final List<Double> triggers = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            final double t = i * dt;
            setTime(pwmDiv2, t);
            pwmDiv2.calculateYOUT(dt);
            if (pwmDiv2._outputSignal[6][0] > 0.5) {
                triggers.add(t * 1e6);
            }
            // No shoot-through allowed on any leg!
            for (int k = 0; k < 3; k++) {
                assertFalse(pwmDiv2._outputSignal[2 * k][0] > 0.5
                        && pwmDiv2._outputSignal[2 * k + 1][0] > 0.5,
                        "Shoot-through detected on leg " + k + " at t=" + t);
            }
        }
        assertEquals(3, triggers.size());
        assertEquals(0.0, triggers.get(0), 1.0);
        assertEquals(200.0, triggers.get(1), 1.0);
        assertEquals(400.0, triggers.get(2), 1.0);

        // 2. Peak trigger (50, 150, 250 us)
        final PwmThreePhaseCalculator pwmPeak = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 1e-6,
                PwmThreePhaseCalculator.SAMPLE_PEAK, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_PEAK);
        pwmPeak.initializeAtSimulationStart(dt);
        pwmPeak._inputSignal[0] = dU;
        pwmPeak._inputSignal[1] = dV;
        pwmPeak._inputSignal[2] = dW;
        pwmPeak._inputSignal[3] = en;
        final List<Double> peakTrigs = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            final double t = i * dt;
            setTime(pwmPeak, t);
            pwmPeak.calculateYOUT(dt);
            if (pwmPeak._outputSignal[6][0] > 0.5) {
                peakTrigs.add(t * 1e6);
            }
        }
        assertEquals(3, peakTrigs.size());
        assertEquals(50.0, peakTrigs.get(0), 1.0);
        assertEquals(150.0, peakTrigs.get(1), 1.0);
        assertEquals(250.0, peakTrigs.get(2), 1.0);

        // 3. Double-update (Valley & Peak): 0, 50, 100, 150, 200, 250 us
        final PwmThreePhaseCalculator pwmDual = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 1e-6,
                PwmThreePhaseCalculator.SAMPLE_VALLEY_AND_PEAK, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_VALLEY_AND_PEAK);
        pwmDual.initializeAtSimulationStart(dt);
        pwmDual._inputSignal[0] = dU;
        pwmDual._inputSignal[1] = dV;
        pwmDual._inputSignal[2] = dW;
        pwmDual._inputSignal[3] = en;
        int dualCount = 0;
        for (int i = 0; i < 300; i++) {
            setTime(pwmDual, i * dt);
            pwmDual.calculateYOUT(dt);
            if (pwmDual._outputSignal[6][0] > 0.5) {
                dualCount++;
            }
        }
        assertEquals(6, dualCount);
    }

    @Test
    void pwm3phValleyAndPeakRespectsTriggerDividerAndEmitsPulsesAtCoarseDt() {
        final double fPwm = 10_000.0; // T = 100 us
        final double dt = 1e-6;
        final PwmThreePhaseCalculator dualDiv2 = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_VALLEY_AND_PEAK, 0.0, 2,
                PwmThreePhaseCalculator.UPDATE_VALLEY_AND_PEAK);
        dualDiv2.initializeAtSimulationStart(dt);
        dualDiv2._inputSignal[0] = new double[]{0.5};
        dualDiv2._inputSignal[1] = new double[]{0.5};
        dualDiv2._inputSignal[2] = new double[]{0.5};
        dualDiv2._inputSignal[3] = new double[]{1.0};
        int dividerCount = 0;
        for (int i = 0; i < 300; i++) {
            setTime(dualDiv2, i * dt);
            dualDiv2.calculateYOUT(dt);
            if (dualDiv2._outputSignal[6][0] > 0.5) {
                dividerCount++;
            }
        }
        assertEquals(4, dividerCount,
                "VALLEY_AND_PEAK with triggerEveryN=2 must fire on periods 0 and 2 only");

        // Coarse dt: every step contains a carrier crossing, yet the trigger must
        // remain an alternating one-step pulse instead of sticking high forever.
        final PwmThreePhaseCalculator coarse = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY);
        coarse.initializeAtSimulationStart(150e-6);
        coarse._inputSignal[0] = new double[]{0.5};
        coarse._inputSignal[1] = new double[]{0.5};
        coarse._inputSignal[2] = new double[]{0.5};
        coarse._inputSignal[3] = new double[]{1.0};
        int pulses = 0;
        boolean prevHigh = false;
        boolean stuckHigh = false;
        for (int i = 0; i < 6; i++) {
            setTime(coarse, i * 150e-6);
            coarse.calculateYOUT(150e-6);
            final boolean high = coarse._outputSignal[6][0] > 0.5;
            if (high && !prevHigh) {
                pulses++;
            }
            if (high && prevHigh) {
                stuckHigh = true;
            }
            prevHigh = high;
        }
        assertTrue(pulses >= 2, "Coarse-dt trigger must keep producing pulses");
        assertFalse(stuckHigh, "Coarse-dt trigger must never stay high for two consecutive steps");
    }

    @Test
    void adcSensorQuantizesCountsAndRespectsTriggerSampleAndHold() {
        final AdcSensorCalculator adc = new AdcSensorCalculator(
                12, AdcSensorCalculator.OUTPUT_COUNTS, -50.0, 50.0,
                0.0, 0.0, 0.0, 0.0, true, 42L);
        adc.initializeAtSimulationStart(1e-6);
        final double[] in = {0.0};
        final double[] trig = {0.0};
        adc._inputSignal[0] = in;
        adc._inputSignal[1] = trig;

        // First sample at 0.0 -> midscale (~2048 counts)
        setTime(adc, 0.0);
        adc.calculateYOUT(1e-6);
        assertEquals(2048.0, adc._outputSignal[0][0], 1.0);

        // Change input without trigger -> output stays held
        in[0] = 50.0;
        setTime(adc, 1e-6);
        adc.calculateYOUT(1e-6);
        assertEquals(2048.0, adc._outputSignal[0][0], 1.0);

        // Rising edge trigger -> samples 50.0 -> full-scale 4095 counts
        trig[0] = 1.0;
        setTime(adc, 2e-6);
        adc.calculateYOUT(1e-6);
        assertEquals(4095.0, adc._outputSignal[0][0], 0.5);
    }

    @Test
    void encoderCountsExactlyWithoutAliasingAtHighRpmAndCoarseDt() {
        final int ppr = 1000;
        final double dt = 50e-6; // coarse average-inverter timestep
        final double rpm = 6000.0; // 100 rev/s -> 400,000 counts/s (20 counts per 50 us step!)
        final double omega = rpm * 2.0 * Math.PI / 60.0;

        final EncoderCalculator enc = new EncoderCalculator(
                EncoderCalculator.MODE_INCREMENTAL_ABZ, ppr, 4, 4,
                0.0, 0.0, EncoderCalculator.SPEED_MT_HYBRID, 14, 0.0,
                EncoderCalculator.FAULT_NONE, false, false);
        enc.initializeAtSimulationStart(dt);
        final double[] thetaIn = {0.0};
        final double[] trigIn = {0.0};
        enc._inputSignal[0] = thetaIn;
        enc._inputSignal[1] = trigIn;

        final int steps = 200; // 10 ms = exactly 1.0 mechanical revolution
        for (int i = 0; i <= steps; i++) {
            final double t = i * dt;
            thetaIn[0] = omega * t;
            setTime(enc, t);
            enc.calculateYOUT(dt);
        }
        // Exactly 4 * PPR = 4000 counts after 1.0 rev, zero missed pulses!
        assertEquals(4000.0, enc._outputSignal[3][0], 1.0);
        assertEquals(omega, enc._outputSignal[5][0], omega * 0.005);
        assertTrue(enc.isNyquistExceeded(), "Raw A/B Nyquist flag should warn at 20 counts/step");
    }

    @Test
    void encoderHallSectorsAndNegativeDirectionWork() {
        final EncoderCalculator hall = new EncoderCalculator(
                EncoderCalculator.MODE_HALL_120, 100, 4, 2,
                0.0, 0.0, EncoderCalculator.SPEED_MT_HYBRID, 14, 0.0,
                EncoderCalculator.FAULT_NONE, false, false);
        hall.initializeAtSimulationStart(1e-4);
        final double[] thetaIn = {0.0};
        final double[] trigIn = {0.0};
        hall._inputSignal[0] = thetaIn;
        hall._inputSignal[1] = trigIn;

        int distinctSectors = 0;
        int prevSector = -1;
        for (int i = 0; i < 60; i++) {
            thetaIn[0] = (i / 60.0) * Math.PI; // 1 full electrical rev for p=2
            setTime(hall, i * 1e-4);
            hall.calculateYOUT(1e-4);
            final int s = (int) Math.round(hall._outputSignal[3][0]);
            if (s != prevSector) {
                distinctSectors++;
                prevSector = s;
            }
        }
        assertEquals(6, distinctSectors);

        // Negative speed gives negative count and negative speed
        final EncoderCalculator enc = new EncoderCalculator(
                EncoderCalculator.MODE_INCREMENTAL_ABZ, 100, 4, 1,
                0.0, 0.0, EncoderCalculator.SPEED_MT_HYBRID, 14, 0.0,
                EncoderCalculator.FAULT_NONE, false, false);
        enc.initializeAtSimulationStart(1e-4);
        enc._inputSignal[0] = thetaIn;
        enc._inputSignal[1] = trigIn;
        for (int i = 0; i <= 100; i++) {
            thetaIn[0] = -20.0 * (i * 1e-4);
            setTime(enc, i * 1e-4);
            enc.calculateYOUT(1e-4);
        }
        assertTrue(enc._outputSignal[3][0] < 0.0);
        assertEquals(-20.0, enc._outputSignal[5][0], 0.5);
    }

    @Test
    void encoderMtHybridDecaysSpeedToZeroOnRotorLock() {
        final double dt = 1e-4;
        final double omega = 100.0;
        final EncoderCalculator enc = new EncoderCalculator(
                EncoderCalculator.MODE_INCREMENTAL_ABZ, 1024, 4, 4,
                0.0, 0.0, EncoderCalculator.SPEED_MT_HYBRID, 14, 0.0,
                EncoderCalculator.FAULT_NONE, false, false);
        enc.initializeAtSimulationStart(dt);
        final double[] thetaIn = {0.0};
        final double[] trigIn = {0.0};
        enc._inputSignal[0] = thetaIn;
        enc._inputSignal[1] = trigIn;

        // Spin for 10 ms to reach steady ~100 rad/s
        double lockedTheta = 0.0;
        for (int i = 0; i <= 100; i++) {
            lockedTheta = omega * i * dt;
            thetaIn[0] = lockedTheta;
            setTime(enc, i * dt);
            enc.calculateYOUT(dt);
        }
        // Quantization bound for M-method at dt=100 us with 4096 cpr is 1 count / dt = 15.34 rad/s
        assertEquals(omega, enc._outputSignal[5][0], (2.0 * Math.PI / (1024.0 * 4.0)) / dt);

        // Lock shaft at constant angle and advance 10 ms -> speed must decay < 1.0 rad/s
        for (int i = 101; i <= 200; i++) {
            thetaIn[0] = lockedTheta;
            setTime(enc, i * dt);
            enc.calculateYOUT(dt);
        }
        assertTrue(Math.abs(enc._outputSignal[5][0]) < 1.0,
                "Expected decayed speed < 1.0 rad/s after 10 ms lock, got " + enc._outputSignal[5][0]);

        // Advance to 60 ms locked -> speed must drop to exact 0.0
        for (int i = 201; i <= 700; i++) {
            thetaIn[0] = lockedTheta;
            setTime(enc, i * dt);
            enc.calculateYOUT(dt);
        }
        assertEquals(0.0, enc._outputSignal[5][0], 1e-12);
    }

    @Test
    void pwmThreePhaseSingleShuntDualSampleTriggersDynamically() {
        final double fPwm = 10_000.0;
        final double dt = 1e-6; // 100 steps per PWM period
        final PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_SINGLE_SHUNT_DUAL, 0.20,
                1, PwmThreePhaseCalculator.UPDATE_NEXT_VALLEY, 0.70);
        pwm.initializeAtSimulationStart(dt);
        final double[] dU = {0.7};
        final double[] dV = {0.4};
        final double[] dW = {0.2};
        final double[] en = {1.0};
        final double[] phi1 = {0.20};
        final double[] phi2 = {0.65};
        pwm._inputSignal[0] = dU;
        pwm._inputSignal[1] = dV;
        pwm._inputSignal[2] = dW;
        pwm._inputSignal[3] = en;
        pwm._inputSignal[4] = phi1;
        pwm._inputSignal[5] = phi2;

        int trig1Count = 0;
        int trig2Count = 0;
        double lastT1 = -1.0;
        double lastT2 = -1.0;
        for (int i = 0; i < 300; i++) {
            final double t = i * dt;
            if (i == 100) {
                // Shift sample points dynamically in period 2
                phi1[0] = 0.30;
                phi2[0] = 0.80;
            }
            setTime(pwm, t);
            pwm.calculateYOUT(dt);
            if (pwm._outputSignal[6][0] > 0.5) {
                trig1Count++;
                lastT1 = t;
            }
            if (pwm._outputSignal[7][0] > 0.5) {
                trig2Count++;
                lastT2 = t;
            }
        }
        assertEquals(3, trig1Count, "SOCA must fire once per PWM period");
        assertEquals(3, trig2Count, "SOCB must fire once per PWM period");
        assertEquals(2.30e-4, lastT1, 2e-6, "SOCA must follow dynamic phi_s1=0.30 in period 3");
        assertEquals(2.80e-4, lastT2, 2e-6, "SOCB must follow dynamic phi_s2=0.80 in period 3");
    }

    @Test
    void singleShuntDcLinkCurrentReconstructionRecoversThreePhaseCurrents() {
        // Balanced 3-phase currents: ia = +10 A, ib = -4 A, ic = -6 A (sum = 0)
        final double iaTrue = 10.0;
        final double ibTrue = -4.0;
        final double icTrue = -6.0;
        // Center-aligned duties d_u > d_v > d_w:
        // Active vector 1 (1,0,0): only U high -> i_dc = +ia
        // Active vector 2 (1,1,0): U & V high -> i_dc = ia + ib = -ic
        final double fPwm = 10_000.0;
        final double dt = 1e-6;
        final PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                fPwm, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 0.0,
                PwmThreePhaseCalculator.SAMPLE_SINGLE_SHUNT_DUAL, 0.15,
                1, PwmThreePhaseCalculator.UPDATE_IMMEDIATE, 0.30);
        pwm.initializeAtSimulationStart(dt);
        pwm._inputSignal[0] = new double[]{0.8};
        pwm._inputSignal[1] = new double[]{0.5};
        pwm._inputSignal[2] = new double[]{0.2};
        pwm._inputSignal[3] = new double[]{1.0};
        pwm._inputSignal[4] = new double[]{0.15}; // carrier = 0.30 -> only V(0.5) & W(0.2) < 0.30 => U=1,V=1,W=0 (-ic)
        pwm._inputSignal[5] = new double[]{0.30}; // carrier = 0.60 -> only U(0.8) > 0.60 => U=1,V=0,W=0 (+ia)

        final AdcSensorCalculator adc1 = new AdcSensorCalculator(16, AdcSensorCalculator.OUTPUT_ENGINEERING,
                -50.0, 50.0, 0.0, 0.0, 0.0, 0.0, true, 1L);
        final AdcSensorCalculator adc2 = new AdcSensorCalculator(16, AdcSensorCalculator.OUTPUT_ENGINEERING,
                -50.0, 50.0, 0.0, 0.0, 0.0, 0.0, true, 2L);
        adc1.initializeAtSimulationStart(dt);
        adc2.initializeAtSimulationStart(dt);
        final double[] iDc = {0.0};
        adc1._inputSignal[0] = iDc;
        adc1._inputSignal[1] = pwm._outputSignal[6];
        adc2._inputSignal[0] = iDc;
        adc2._inputSignal[1] = pwm._outputSignal[7];

        for (int i = 0; i < 100; i++) {
            setTime(pwm, i * dt);
            pwm.calculateYOUT(dt);
            final double su = pwm._outputSignal[0][0];
            final double sv = pwm._outputSignal[2][0];
            final double sw = pwm._outputSignal[4][0];
            iDc[0] = su * iaTrue + sv * ibTrue + sw * icTrue;
            adc1.calculateYOUT(dt);
            adc2.calculateYOUT(dt);
        }

        // Reconstruct 3-phase currents from the two active-vector shunt samples
        final double icRec = -adc1._outputSignal[0][0];
        final double iaRec = adc2._outputSignal[0][0];
        final double ibRec = -(iaRec + icRec);
        assertEquals(iaTrue, iaRec, 0.05);
        assertEquals(ibTrue, ibRec, 0.05);
        assertEquals(icTrue, icRec, 0.05);
    }

    @Test
    void nativeCDualRateSlowStepRunsBeforeFastStepWithExactDt(@TempDir final Path tmp) throws Exception {
        final Path cFile = tmp.resolve("dual_rate.c");
        final Path dllFile = tmp.resolve("dual_rate.dll");
        final Path incDir = Path.of("src", "main", "resources", "gecko", "nativec").toAbsolutePath();

        Files.writeString(cFile, """
                #include "gecko_c_block.h"
                static double s_slow_count = 0.0;
                static double s_fast_count = 0.0;
                static double s_order_ok   = 1.0;
                static double s_last_dt_s  = 0.0;
                static double s_last_dt_f  = 0.0;
                static int    s_slow_ran_this_tick = 0;
                GECKO_EXPORT void gecko_init(void) {
                    s_slow_count = 0.0;
                    s_fast_count = 0.0;
                    s_order_ok = 1.0;
                    s_slow_ran_this_tick = 0;
                }
                GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in,
                                                  double* yOUT, int n_out,
                                                  double t, double dt_slow) {
                    (void)xIN; (void)n_in; (void)yOUT; (void)n_out; (void)t;
                    s_slow_count += 1.0;
                    s_last_dt_s = dt_slow;
                    s_slow_ran_this_tick = 1;
                }
                GECKO_EXPORT void gecko_step(const double* xIN, int n_in,
                                             double* yOUT, int n_out,
                                             double t, double dt) {
                    (void)xIN; (void)n_in; (void)t;
                    if (((int)s_fast_count % 5) == 0 && s_slow_ran_this_tick != 1) {
                        s_order_ok = 0.0;
                    }
                    s_slow_ran_this_tick = 0;
                    s_fast_count += 1.0;
                    s_last_dt_f = dt;
                    if (n_out >= 5) {
                        yOUT[0] = s_slow_count;
                        yOUT[1] = s_fast_count;
                        yOUT[2] = s_order_ok;
                        yOUT[3] = s_last_dt_s;
                        yOUT[4] = s_last_dt_f;
                    }
                }
                """);

        final Process proc = new ProcessBuilder("gcc", "-O2", "-shared",
                "-I" + incDir, cFile.toString(), "-o", dllFile.toString())
                .redirectErrorStream(true).start();
        final String out = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), "gcc failed: " + out);

        final CLibraryCalculator.ScheduleConfig sched = new CLibraryCalculator.ScheduleConfig(
                CLibraryCalculator.EXEC_FIXED_FREQUENCY, 10_000.0, 1, 0,
                CLibraryCalculator.SLOW_DIVIDER_OF_FAST, 0.0, 5);
        try (CLibraryCalculator calc = new CLibraryCalculator(1, 5, dllFile.toString(), null, null, sched)) {
            calc._inputSignal[0] = new double[]{0.0};
            calc.initializeAtSimulationStart(1e-6);
            assertNull(calc.getLoadError());

            for (int i = 0; i <= 1000; i++) {
                setTime(calc, i * 1e-6);
                calc.calculateYOUT(1e-6);
            }
            // Over 1 ms at 10 kHz -> 11 fast calls (t=0, 100, ..., 1000 us), 3 slow calls (0, 500, 1000 us)
            assertEquals(3.0, calc._outputSignal[0][0], 1e-6);
            assertEquals(11.0, calc._outputSignal[1][0], 1e-6);
            assertEquals(1.0, calc._outputSignal[2][0], 1e-6);
            assertEquals(5e-4, calc._outputSignal[3][0], 1e-6);
            assertEquals(1e-4, calc._outputSignal[4][0], 1e-6);
        }
    }
}
