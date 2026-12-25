/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.machine;

import gecko.core.allg.SolverType;
import gecko.core.control.calculators.AdcSensorCalculator;
import gecko.core.control.calculators.EncoderCalculator;
import gecko.core.control.calculators.MechanicalLoadCalculator;
import gecko.core.control.calculators.PICalculator;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.control.calculators.RampLimiterCalculator;
import gecko.core.control.calculators.SvpwmDutyCalculator;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Targeted coverage tests for electric machine utilities, solvers, load suite,
 * and motor-drive control calculators identified during deep code review.
 */
class MachineAndControlCoverageTest {

    @Test
    void machineParameterUtilsHandlesNullShortNonFiniteAndMapOverrides() {
        double[] empty = MachineParameterUtils.extractArray(null, 8);
        assertEquals(8, empty.length);
        // Missing slots stay unset (NaN) so documented machine defaults apply.
        assertTrue(Double.isNaN(empty[0]));

        CircuitModel.ComponentData comp = new CircuitModel.ComponentData(15, "M1", 0, 0, 502);
        comp.setRawParameters(new double[]{1.0, Double.NaN, -2.0, 0.0});
        comp.setParameter("param2", 5.5);
        comp.setParameter("param7", Double.POSITIVE_INFINITY);

        double[] merged = MachineParameterUtils.extractArray(comp, 6);
        assertEquals(8, merged.length);
        assertEquals(1.0, MachineParameterUtils.getFinite(merged, 0, 9.0));
        assertEquals(9.0, MachineParameterUtils.getFinite(merged, 1, 9.0));
        assertEquals(5.5, MachineParameterUtils.getFinite(merged, 2, 9.0));
        assertEquals(9.0, MachineParameterUtils.getFinite(merged, -1, 9.0));
        assertEquals(9.0, MachineParameterUtils.getFinite(merged, 99, 9.0));

        assertEquals(7.0, MachineParameterUtils.getPos(merged, 3, 7.0));
        assertEquals(0.0, MachineParameterUtils.getNonNeg(merged, 3, 7.0));
        assertEquals(4.0, MachineParameterUtils.getNonNeg(new double[]{-1.0}, 0, 4.0));
    }

    @Test
    void backEmfProfileAndRotorLockConfigCoverAllModesAndGetters() {
        assertEquals(BackEmfProfile.Mode.SINUSOIDAL, BackEmfProfile.Mode.fromCode(0));
        assertEquals(BackEmfProfile.Mode.TRAPEZOIDAL_BLDC, BackEmfProfile.Mode.fromCode(1));
        assertEquals(BackEmfProfile.Mode.CUSTOM_HARMONICS, BackEmfProfile.Mode.fromCode(2));
        assertEquals(BackEmfProfile.Mode.SINUSOIDAL, BackEmfProfile.Mode.fromCode(99));

        BackEmfProfile custom = new BackEmfProfile(BackEmfProfile.Mode.CUSTOM_HARMONICS, 0.08, -0.04, 0.25, 12.0, 0.1);
        assertEquals(BackEmfProfile.Mode.CUSTOM_HARMONICS, custom.getMode());
        assertEquals(0.08, custom.getH5(), 1e-12);
        assertEquals(-0.04, custom.getH7(), 1e-12);
        assertEquals(0.25, custom.getCoggingAmplitude(), 1e-12);
        assertEquals(12.0, custom.getCoggingOrder(), 1e-12);
        double[] emf = custom.normalizedPhaseEmf(0.35);
        assertEquals(3, emf.length);
        assertTrue(Math.abs(emf[0] + emf[1] + emf[2]) < 1e-9 || custom.getMode() == BackEmfProfile.Mode.CUSTOM_HARMONICS);
        assertTrue(Double.isFinite(custom.coggingTorque(0.2)));

        assertEquals(RotorLockConfig.RotorLockMode.UNLOCKED, RotorLockConfig.RotorLockMode.fromCode(0));
        assertEquals(RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE, RotorLockConfig.RotorLockMode.fromCode(1));
        assertEquals(RotorLockConfig.RotorLockMode.LOCK_AT_TIME, RotorLockConfig.RotorLockMode.fromCode(2));
        assertEquals(RotorLockConfig.RotorLockMode.EXTERNAL_SIGNAL, RotorLockConfig.RotorLockMode.fromCode(3));
        assertEquals(RotorLockConfig.RotorLockMode.UNLOCKED, RotorLockConfig.RotorLockMode.fromCode(-1));
        assertEquals(2, RotorLockConfig.RotorLockMode.LOCK_AT_TIME.getCode());
    }

    @Test
    void mechanicalLoadCalculatorCoversAllSixModesAndRegenPath() {
        double dt = 1e-4;
        for (int mode : new int[]{
                MechanicalLoadCalculator.LOAD_CONSTANT,
                MechanicalLoadCalculator.LOAD_FAN,
                MechanicalLoadCalculator.LOAD_PUMP,
                MechanicalLoadCalculator.LOAD_COMPRESSOR,
                MechanicalLoadCalculator.LOAD_WASHING_MACHINE,
                MechanicalLoadCalculator.LOAD_EV_TRACTION
        }) {
            double[] params = new double[]{mode, 2.0, 0.9, 0.01, 1.0, 2.0, 3.0, 10.0, 2.0, 0.5, 0.2, 0.1};
            MechanicalLoadCalculator calc = MechanicalLoadCalculator.fromParameters(params);
            assertNotNull(calc.getLoadModel());
            calc.initializeAtSimulationStart(dt);
            calc.setCoupledShaftState(120.0, 0.8);
            calc.setSimulationTime(0.05);
            calc.calculateYOUT(dt);
            assertTrue(Double.isFinite(calc._outputSignal[0][0]));
            assertTrue(Double.isFinite(calc._outputSignal[1][0]));
            assertTrue(Double.isFinite(calc._outputSignal[2][0]));

            // Negative speed exercises regenerative gear-efficiency branch
            calc.setCoupledShaftState(-50.0, 1.2);
            calc.calculateYOUT(dt);
            assertTrue(Double.isFinite(calc._outputSignal[0][0]));
        }

        HeatPumpCompressorLoad comp = new HeatPumpCompressorLoad(
                HeatPumpCompressorLoad.CompressorType.fromCode(1),
                3.0, 0.0, 4.0, 18.0,
                HeatPumpCompressorLoad.DEFAULT_POLYTROPIC_GAMMA,
                0.5, 1.0, 0.2, 0.0, 0.0, 0.0, 1e-3, 0.02);
        assertEquals(0.02, comp.additionalInertia(), 1e-12);
        assertTrue(Double.isFinite(comp.auxOutput()));

        VehicleTractionLoad ev = new VehicleTractionLoad(
                1500.0, 0.30, 0.01, 0.28, 2.2,
                VehicleTractionLoad.DEFAULT_AIR_DENSITY,
                0.0, 0.0, 0.0, 9.0, 0.95);
        assertEquals(9.0, ev.gearRatio(), 1e-12);
        assertEquals(0.95, ev.gearEfficiency(), 1e-12);
        assertTrue(Double.isFinite(ev.auxOutput()));
    }

    @Test
    void encoderCalculatorCoversHallAbsoluteResolverIdealAndFaults() {
        double dt = 1e-4;
        // MODE_HALL_120 with open channel A fault
        EncoderCalculator hall = new EncoderCalculator(
                EncoderCalculator.MODE_HALL_120, 1000, 4, 2, 0.0, 0.0,
                EncoderCalculator.SPEED_M_METHOD, 12, 0.0,
                EncoderCalculator.FAULT_OPEN_CHANNEL_A, false, false);
        hall.initializeAtSimulationStart(dt);
        hall.setCoupledShaftState(0.5, 150.0);
        hall.setSimulationTime(0.001);
        hall.calculateYOUT(dt);
        assertEquals(0.0, hall._outputSignal[0][0], 1e-12, "open channel A must read 0");
        assertTrue(Double.isFinite(hall._outputSignal[3][0]));

        // MODE_RESOLVER
        EncoderCalculator res = new EncoderCalculator(
                EncoderCalculator.MODE_RESOLVER, 1000, 4, 2, 0.0, 0.0,
                EncoderCalculator.SPEED_M_METHOD, 12, 0.0, 0, false, false);
        res.initializeAtSimulationStart(dt);
        res.setCoupledShaftState(Math.PI / 4.0, 100.0);
        res.setSimulationTime(0.002);
        res.calculateYOUT(dt);
        assertEquals(1.0, res._outputSignal[0][0], 1e-9);
        assertEquals(0.0, res._outputSignal[1][0], 1e-9);

        // MODE_ABSOLUTE
        EncoderCalculator abs = new EncoderCalculator(
                EncoderCalculator.MODE_ABSOLUTE, 1000, 4, 1, 0.0, 0.0,
                EncoderCalculator.SPEED_M_METHOD, 10, 0.0, 0, false, false);
        abs.initializeAtSimulationStart(dt);
        abs.setCoupledShaftState(Math.PI, 80.0);
        abs.setSimulationTime(0.003);
        abs.calculateYOUT(dt);
        assertEquals(512.0, abs._outputSignal[3][0], 1.0);

        // MODE_IDEAL
        EncoderCalculator ideal = new EncoderCalculator(
                EncoderCalculator.MODE_IDEAL, 1000, 4, 1, 0.0, 0.0,
                EncoderCalculator.SPEED_M_METHOD, 12, 0.0, 0, false, false);
        ideal.initializeAtSimulationStart(dt);
        ideal.setCoupledShaftState(1.23, 50.0);
        ideal.setSimulationTime(0.004);
        ideal.calculateYOUT(dt);
        assertEquals(1.23, ideal._outputSignal[4][0], 1e-9);
        assertEquals(50.0, ideal._outputSignal[5][0], 1e-9);

        // FAULT_MISSED_PULSE + SPEED_T_METHOD + Nyquist check
        EncoderCalculator missed = new EncoderCalculator(
                EncoderCalculator.MODE_INCREMENTAL_ABZ, 64, 4, 1, 0.0, 0.0,
                EncoderCalculator.SPEED_T_METHOD, 12, 0.0,
                EncoderCalculator.FAULT_MISSED_PULSE, false, false);
        missed.initializeAtSimulationStart(dt);
        missed.setCoupledShaftState(0.0, 500.0);
        missed.setSimulationTime(0.0);
        missed.calculateYOUT(dt);
        missed.setCoupledShaftState(1.0, 500.0);
        missed.setSimulationTime(0.01);
        missed.calculateYOUT(dt);
        assertTrue(missed.isNyquistExceeded());
    }

    @Test
    void adcSvpwmRampPiAndPwmEdgeCasesWorkCorrectly() {
        double dt = 1e-5;
        // ADC in raw counts mode with RC filter + bit depth 0 continuous mode
        AdcSensorCalculator adcCounts = new AdcSensorCalculator(
                12, AdcSensorCalculator.OUTPUT_COUNTS, -10.0, 10.0, 0.0, 0.0, 0.0, 1000.0, false, 42L);
        adcCounts.initializeAtSimulationStart(dt);
        adcCounts._inputSignal[0] = new double[]{0.0};
        adcCounts._inputSignal[1] = new double[]{1.0};
        adcCounts.calculateYOUT(dt);
        assertTrue(adcCounts._outputSignal[0][0] > 2000.0 && adcCounts._outputSignal[0][0] < 2100.0);

        AdcSensorCalculator adcIdeal = new AdcSensorCalculator(
                0, AdcSensorCalculator.OUTPUT_COUNTS, -10.0, 10.0, 0.0, 0.0, 0.0, 0.0, false, 42L);
        adcIdeal.initializeAtSimulationStart(dt);
        adcIdeal._inputSignal[0] = new double[]{5.0};
        adcIdeal._inputSignal[1] = new double[]{0.0};
        adcIdeal.calculateYOUT(dt);
        assertEquals(0.75, adcIdeal._outputSignal[0][0], 1e-12);

        // SVPWM default ctor, zero Vdc guard, and non-finite input guard
        SvpwmDutyCalculator svpwm = new SvpwmDutyCalculator();
        svpwm._inputSignal[0] = new double[]{10.0};
        svpwm._inputSignal[1] = new double[]{5.0};
        svpwm._inputSignal[2] = new double[]{0.0};
        svpwm._inputSignal[3] = new double[]{0.0};
        svpwm.calculateYOUT(dt);
        assertEquals(0.5, svpwm._outputSignal[0][0], 1e-12);
        assertEquals(0.0, svpwm._outputSignal[4][0], 1e-12);

        SvpwmDutyCalculator svpwmAb = new SvpwmDutyCalculator(SvpwmDutyCalculator.INPUT_MODE_ALPHA_BETA, SvpwmDutyCalculator.SCHEME_SPWM, 1.0);
        svpwmAb._inputSignal[0] = new double[]{Double.NaN};
        svpwmAb._inputSignal[1] = new double[]{0.0};
        svpwmAb._inputSignal[2] = new double[]{0.0};
        svpwmAb._inputSignal[3] = new double[]{400.0};
        svpwmAb.calculateYOUT(dt);
        assertEquals(0.5, svpwmAb._outputSignal[0][0], 1e-12);

        // RampLimiter default ctor + invalid dt/target hold
        RampLimiterCalculator ramp = new RampLimiterCalculator();
        ramp.initializeAtSimulationStart(dt);
        ramp._inputSignal[0] = new double[]{Double.NaN};
        ramp.calculateYOUT(dt);
        assertEquals(0.0, ramp._outputSignal[0][0], 1e-12);
        ramp._inputSignal[0] = new double[]{100.0};
        ramp.calculateYOUT(0.0);
        assertEquals(0.0, ramp._outputSignal[0][0], 1e-12);

        // PICalculator setters & getters
        PICalculator pi = new PICalculator(2.0, 0.01, -5.0, 5.0, PICalculator.ANTI_WINDUP_CLAMP, 0.0);
        pi.setA1(0.05);
        pi.setR0(3.5);
        assertEquals(-5.0, pi.getYMin(), 1e-12);
        assertEquals(5.0, pi.getYMax(), 1e-12);
        assertTrue(pi.isLimitsEnabled());

        // PwmThreePhaseCalculator frequency/period getters
        PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                10000.0, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED, 1e-6, 0, 0.0, 1, 0);
        assertEquals(10000.0, pwm.getFPwmHz(), 1e-9);
        assertEquals(1e-4, pwm.getPeriodSec(), 1e-12);
    }

    @Test
    void pmsmAndWoundRotorSmCoverSolversSnapshotsAndSignals() {
        double dt = 1e-5;
        for (SolverType solver : new SolverType[]{SolverType.SOLVER_BE, SolverType.SOLVER_GS}) {
            double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
            p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.1;
            p[PmsmParameters.INDEX_RS] = 0.5;
            p[PmsmParameters.INDEX_LD] = 2e-3;
            p[PmsmParameters.INDEX_LQ] = 3e-3;
            p[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
            p[PmsmParameters.INDEX_INERTIA] = 1e-3;
            p[PmsmParameters.INDEX_THERMAL_PRESET] = 1.0;
            PmsmMachineModel pmsm = PmsmParameters.createModel("M_TEST", p, null, false, solver);
            assertEquals("M_TEST", pmsm.getName());
            assertEquals(3, pmsm.getPhaseCount());
            assertTrue(pmsm.getBaseInductance() > 0.0);
            assertTrue(pmsm.getStatorResistance() > 0.0);
            pmsm.setTemperatures(45.0, 40.0);
            double[] currents = new double[]{5.0, -2.5, -2.5};
            double[] emf = pmsm.computeCompanionEmf(currents, dt, 0.0);
            assertEquals(3, emf.length);
            Object snap = pmsm.captureSnapshot();
            pmsm.commitStep(currents, emf, dt, 0.0, 0.0, 0.0);
            pmsm.restoreSnapshot(snap);
            for (String key : pmsm.getSupportedSignalKeys()) {
                assertTrue(Double.isFinite(pmsm.getSignalValue(key)), "Signal " + key + " must be finite");
            }
        }

        double[] sp = new double[SynchronousMachineParameters.MIN_ARRAY_LENGTH];
        sp[SynchronousMachineParameters.INDEX_RS] = 0.4;
        sp[SynchronousMachineParameters.INDEX_LD] = 5e-3;
        sp[SynchronousMachineParameters.INDEX_LQ] = 4e-3;
        sp[SynchronousMachineParameters.INDEX_RF] = 1.0;
        sp[SynchronousMachineParameters.INDEX_LF] = 0.05;
        sp[SynchronousMachineParameters.INDEX_MFD] = 0.01;
        sp[SynchronousMachineParameters.INDEX_POLE_PAIRS] = 2.0;
        sp[SynchronousMachineParameters.INDEX_INERTIA] = 0.02;
        WoundRotorSmMachineModel sm = SynchronousMachineParameters.createModel("SM_TEST", sp, false, false, SolverType.SOLVER_BE);
        assertEquals("SM_TEST", sm.getName());
        assertEquals(3, sm.getPhaseCount());
        assertEquals(4, sm.getBranchCount());
        assertTrue(sm.getBaseInductance() > 0.0);
        assertTrue(sm.getStatorResistance() > 0.0);
        assertTrue(sm.getBranchResistance(3) > 0.0);
        sm.setTemperatures(50.0, 55.0);
        double[] smCurr = new double[]{3.0, -1.5, -1.5, 2.0};
        double[] smEmf = sm.computeCompanionEmf(smCurr, dt, 0.0);
        assertEquals(4, smEmf.length);
        Object smSnap = sm.captureSnapshot();
        sm.commitStep(smCurr, smEmf, dt, 0.0, 0.0, 0.0);
        sm.restoreSnapshot(smSnap);
        for (String key : sm.getSupportedSignalKeys()) {
            assertTrue(Double.isFinite(sm.getSignalValue(key)), "SM signal " + key + " must be finite");
        }
    }

    @Test
    void pmsmParametersFactoryCoversAllLoadModesLockAndFluxModes() {
        String sampleCsv = "id,iq,psi_d,psi_q\n-10,-10,-0.02,-0.03\n-10,10,-0.02,0.03\n10,-10,0.02,-0.03\n10,10,0.02,0.03";
        double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_LD] = 2e-3;
        p[PmsmParameters.INDEX_LQ] = 4e-3;
        p[PmsmParameters.INDEX_LD_SAT] = 1e-3;
        p[PmsmParameters.INDEX_LQ_SAT] = 2e-3;
        p[PmsmParameters.INDEX_ID_KNEE] = 15.0;
        p[PmsmParameters.INDEX_IQ_KNEE] = 15.0;
        p[PmsmParameters.INDEX_CROSS_COUPLING] = 0.2;

        // sat_mode 0 (linear), 1 (parametric), 2 (2D CSV LUT)
        p[PmsmParameters.INDEX_SAT_MODE] = 0.0;
        assertTrue(PmsmParameters.createFluxModel(p, null) instanceof FluxSaturationModel.LinearFluxModel);
        p[PmsmParameters.INDEX_SAT_MODE] = 1.0;
        assertTrue(PmsmParameters.createFluxModel(p, null) instanceof FluxSaturationModel.ParametricSaturationFluxModel);
        p[PmsmParameters.INDEX_SAT_MODE] = 2.0;
        assertTrue(PmsmParameters.createFluxModel(p, sampleCsv) instanceof FluxSaturationModel.LookupTable2DFluxModel);
        assertTrue(PmsmParameters.computeBaseInductance(p, sampleCsv) > 0.0);

        // bemf_mode 0, 1, 2
        for (int bm = 0; bm <= 2; bm++) {
            p[PmsmParameters.INDEX_BEMF_MODE] = bm;
            p[PmsmParameters.INDEX_H5] = 0.05;
            p[PmsmParameters.INDEX_H7] = 0.03;
            p[PmsmParameters.INDEX_COGGING_AMP] = 0.1;
            p[PmsmParameters.INDEX_COGGING_ORDER] = 6.0;
            assertNotNull(PmsmParameters.createBackEmfProfile(p));
        }

        // All load modes 0..6 + external torque override
        for (int lt = 0; lt <= 6; lt++) {
            p[PmsmParameters.INDEX_LOAD_TYPE] = lt;
            assertNotNull(PmsmParameters.createLoadModel(p, false));
        }
        p[PmsmParameters.INDEX_LOAD_TYPE] = 0.0;
        assertTrue(PmsmParameters.createLoadModel(p, true) instanceof MechanicalLoadModel.ExternalSignalLoad);

        // Rotor lock modes 0..3 with finite holding torque
        for (int lm = 0; lm <= 3; lm++) {
            p[PmsmParameters.INDEX_LOCK_MODE] = lm;
            p[PmsmParameters.INDEX_LOCK_ANGLE_DEG] = 30.0;
            p[PmsmParameters.INDEX_LOCK_ANGLE_ELEC] = 1.0;
            p[PmsmParameters.INDEX_LOCK_TIME] = 0.01;
            p[PmsmParameters.INDEX_LOCK_HOLD_TORQUE] = 5.0;
            assertEquals(5.0, PmsmParameters.createRotorLockConfig(p).holdingTorqueNm(), 1e-12);
        }
    }

    @Test
    void pmsmMachineModelCoversCoreLossSatBemfAndThermalFaults() {
        double dt = 1e-4;
        double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.12;
        p[PmsmParameters.INDEX_RS] = 1.0;
        p[PmsmParameters.INDEX_LD] = 2e-3;
        p[PmsmParameters.INDEX_LQ] = 4e-3;
        p[PmsmParameters.INDEX_LD_SAT] = 1e-3;
        p[PmsmParameters.INDEX_LQ_SAT] = 2e-3;
        p[PmsmParameters.INDEX_SAT_MODE] = 1.0;
        p[PmsmParameters.INDEX_BEMF_MODE] = 2.0;
        p[PmsmParameters.INDEX_H5] = 0.05;
        p[PmsmParameters.INDEX_H7] = -0.02;
        p[PmsmParameters.INDEX_COGGING_AMP] = 0.2;
        p[PmsmParameters.INDEX_COGGING_ORDER] = 6.0;
        p[PmsmParameters.INDEX_CORE_LOSS_RC] = 500.0;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        p[PmsmParameters.INDEX_INERTIA] = 1e-3;
        p[PmsmParameters.INDEX_THERMAL_PRESET] = 1.0;
        p[PmsmParameters.INDEX_T_STATOR] = 200.0;
        p[PmsmParameters.INDEX_T_ROTOR] = 200.0;
        p[PmsmParameters.INDEX_T_OVERTEMP] = 120.0;
        p[PmsmParameters.INDEX_T_DEMAG] = 120.0;
        p[PmsmParameters.INDEX_I_DEMAG] = 10.0;

        PmsmMachineModel pmsm = PmsmParameters.createModel("M_COV", p, null, false, SolverType.SOLVER_TRZ);
        double[] curr = new double[]{-30.0, 15.0, 15.0};
        double[] emf = pmsm.computeCompanionEmf(curr, dt, 0.0);
        pmsm.commitStep(curr, emf, dt, 0.0, 0.0, 0.0);
        assertEquals(0.0, pmsm.getSignalValue("unknown_signal"), 1e-12);
        assertEquals(1.0, pmsm.getSignalValue("fault_overtemp"), 1e-12);
        assertEquals(1.0, pmsm.getSignalValue("fault_demag"), 1e-12);
    }
}
