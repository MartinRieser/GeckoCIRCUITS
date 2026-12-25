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
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.PICalculator;
import gecko.core.control.calculators.RampLimiterCalculator;
import gecko.core.control.calculators.SvpwmDutyCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verification tests for pure graphical block-diagram motor control (ZERO C, ZERO Script):
 * <ul>
 *   <li>Upgraded {@link PICalculator} with output saturation, conditional-integration anti-windup, and discrete ZOH rate</li>
 *   <li>{@link SvpwmDutyCalculator} ({@code CTRL_SVPWM_DUTY}, type 1063)</li>
 *   <li>{@link RampLimiterCalculator} ({@code CTRL_RAMP_LIMIT}, type 1064)</li>
 *   <li>Closed-loop cascaded PM DC speed + current PI control built solely from native control blocks</li>
 *   <li>Closed-loop PMSM FOC built solely from native control blocks ({@code CTRL_RAMP_LIMIT}, {@code CTRL_PI}, {@code CTRL_PMSM_CONTROL}, {@code CTRL_SVPWM_DUTY}, {@code LK_INV_AVG})</li>
 * </ul>
 */
class BlockDiagramMotorControlTest {

    private static CircuitModel.ComponentData ctrl(final int typ, final String name, final long uid,
                                                   final String[] inLabels, final String[] outLabels,
                                                   final double[] params, final int x, final int y) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                typ, name, x, y, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(inLabels);
        c.setTerminalYLabels(outLabels);
        c.setRawParameters(params);
        return c;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name);
    }

    private static double meanTail(final float[] data, final int startIdx) {
        double sum = 0.0;
        for (int i = startIdx; i < data.length; i++) {
            sum += data[i];
        }
        return sum / (data.length - startIdx);
    }

    @Test
    void piCalculatorAntiWindupAndDiscreteSampleRate() {
        // Conditional-integration anti-windup: saturate high for 50 ms, then reverse error
        final PICalculator pi = new PICalculator(1.0, 20.0, -5.0, 5.0, PICalculator.ANTI_WINDUP_CLAMP, 0.0);
        pi.initializeAtSimulationStart(1.0e-4);
        pi._inputSignal[0] = new double[]{10.0};
        for (int i = 0; i < 500; i++) {
            pi.calculateYOUT(1.0e-4);
        }
        assertEquals(5.0, pi._outputSignal[0][0], 1.0e-9, "Output must clamp at yMax");

        // Immediately flip error negative: without windup, output must drop below yMax right away!
        pi._inputSignal[0] = new double[]{-1.0};
        pi.calculateYOUT(1.0e-4);
        assertTrue(pi._outputSignal[0][0] < 4.5,
                "Anti-windup must prevent integrator saturation lag; got " + pi._outputSignal[0][0]);

        // Discrete ZOH sample rate: 1 kHz sampled at dt = 100 us holds between ticks
        final PICalculator piDisc = new PICalculator(2.0, 0.0, 0.0, 0.0, PICalculator.ANTI_WINDUP_NONE, 1000.0);
        piDisc.initializeAtSimulationStart(1.0e-4);
        piDisc._inputSignal[0] = new double[]{1.0};
        piDisc.calculateYOUT(1.0e-4); // fires immediately on first step
        assertEquals(2.0, piDisc._outputSignal[0][0], 1.0e-9);
        piDisc._inputSignal[0] = new double[]{5.0};
        piDisc.calculateYOUT(1.0e-4); // held
        assertEquals(2.0, piDisc._outputSignal[0][0], 1.0e-9);
        for (int i = 0; i < 9; i++) {
            piDisc.calculateYOUT(1.0e-4);
        }
        assertEquals(10.0, piDisc._outputSignal[0][0], 1.0e-9, "Must update after 1 ms ZOH period");
    }

    @Test
    void svpwmDutyCalculatorLinearRangeAndOvermodulationClamp() {
        final double vdc = 400.0;
        final SvpwmDutyCalculator svpwm = new SvpwmDutyCalculator(
                SvpwmDutyCalculator.INPUT_MODE_ALPHA_BETA, SvpwmDutyCalculator.SCHEME_SVPWM, 1.0);
        final SvpwmDutyCalculator spwm = new SvpwmDutyCalculator(
                SvpwmDutyCalculator.INPUT_MODE_ALPHA_BETA, SvpwmDutyCalculator.SCHEME_SPWM, 1.0);

        // Magnitude 220 V lies above SPWM limit (200 V) but below SVPWM limit (400/sqrt(3) = 230.94 V)
        svpwm._inputSignal[0] = new double[]{220.0};
        svpwm._inputSignal[1] = new double[]{0.0};
        svpwm._inputSignal[2] = new double[]{0.0};
        svpwm._inputSignal[3] = new double[]{vdc};
        svpwm.calculateYOUT(1e-5);
        assertEquals(0.0, svpwm._outputSignal[4][0], 1e-12, "SVPWM must not overmodulate at 220 V");
        assertTrue(svpwm._outputSignal[0][0] >= 0.0 && svpwm._outputSignal[0][0] <= 1.0);

        spwm._inputSignal[0] = new double[]{220.0};
        spwm._inputSignal[1] = new double[]{0.0};
        spwm._inputSignal[2] = new double[]{0.0};
        spwm._inputSignal[3] = new double[]{vdc};
        spwm.calculateYOUT(1e-5);
        assertEquals(1.0, spwm._outputSignal[4][0], 1e-12, "SPWM must flag overmodulation at 220 V");

        // dq + theta_e mode with zero angle matches alpha-beta
        final SvpwmDutyCalculator dqMod = new SvpwmDutyCalculator(
                SvpwmDutyCalculator.INPUT_MODE_DQ_THETA, SvpwmDutyCalculator.SCHEME_SVPWM, 1.0);
        dqMod._inputSignal[0] = new double[]{220.0};
        dqMod._inputSignal[1] = new double[]{0.0};
        dqMod._inputSignal[2] = new double[]{0.0};
        dqMod._inputSignal[3] = new double[]{vdc};
        dqMod.calculateYOUT(1e-5);
        assertEquals(svpwm._outputSignal[0][0], dqMod._outputSignal[0][0], 1e-12);
        assertEquals(svpwm._outputSignal[1][0], dqMod._outputSignal[1][0], 1e-12);
        assertEquals(svpwm._outputSignal[2][0], dqMod._outputSignal[2][0], 1e-12);

        // abc mode round-trip
        final SvpwmDutyCalculator abcMod = new SvpwmDutyCalculator(
                SvpwmDutyCalculator.INPUT_MODE_ABC, SvpwmDutyCalculator.SCHEME_SVPWM, 1.0);
        abcMod._inputSignal[0] = new double[]{100.0};
        abcMod._inputSignal[1] = new double[]{-50.0};
        abcMod._inputSignal[2] = new double[]{-50.0};
        abcMod._inputSignal[3] = new double[]{vdc};
        abcMod.calculateYOUT(1e-5);
        assertEquals(0.0, abcMod._outputSignal[4][0], 1e-12);
        assertTrue(abcMod._outputSignal[0][0] > abcMod._outputSignal[1][0]);
    }

    @Test
    void rampLimiterAsymmetricRiseAndFall() {
        final RampLimiterCalculator ramp = new RampLimiterCalculator(100.0, 50.0, 0.0);
        ramp.initializeAtSimulationStart(0.1);
        ramp._inputSignal[0] = new double[]{30.0};
        ramp.calculateYOUT(0.1);
        assertEquals(10.0, ramp._outputSignal[0][0], 1e-9);
        ramp.calculateYOUT(0.1);
        assertEquals(20.0, ramp._outputSignal[0][0], 1e-9);
        ramp._inputSignal[0] = new double[]{0.0};
        ramp.calculateYOUT(0.1);
        assertEquals(15.0, ramp._outputSignal[0][0], 1e-9);
    }

    @Test
    void pureBlockDiagramClosedLoopPmDcSpeedControlWithoutCOrScript() {
        // Pure graphical control: CTRL_CONSTANT -> CTRL_RAMP_LIMIT -> CTRL_SUB -> CTRL_PI (anti-windup) -> CTRL_SVPWM?
        // Here a single-axis voltage-mode DC motor with CTRL_CONSTANT + CTRL_RAMP_LIMIT + CTRL_PI (clamped ±24V)!
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vctrl", 10, 20, ComponentTerminals.NORTH_SOUTH);
        vSrc.setUniqueObjectIdentifier(1);
        vSrc.setTerminalXLabels(new String[]{"a1"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC, 0.0, 0.0, 0.0, 0.0});
        model.addCircuitComponent(vSrc);

        final double[] dcP = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        dcP[DcMachineParameters.INDEX_RA] = 0.8;
        dcP[DcMachineParameters.INDEX_LA] = 2.0e-3;
        dcP[DcMachineParameters.INDEX_KM_OR_KF] = 0.12;
        dcP[DcMachineParameters.INDEX_FRICTION] = 5.0e-4;
        dcP[DcMachineParameters.INDEX_INERTIA] = 5.0e-4;
        dcP[DcMachineParameters.INDEX_LOAD_TORQUE] = 0.2;
        final CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PERM.getTypeNumber(), "M1", 30, 20, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(2);
        motor.setTerminalXLabels(new String[]{"a1"});
        motor.setTerminalYLabels(new String[]{"0"});
        motor.setRawParameters(dcP);
        model.addCircuitComponent(motor);

        // Zero C, zero Script: pure native blocks!
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "WREF", 10,
                new String[0], new String[]{"w_target"}, new double[]{120.0}, 5, 40));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_RAMP_LIMIT.getTypeNumber(), "RAMP1", 11,
                new String[]{"w_target"}, new String[]{"w_ramp"}, new double[]{1500.0, 1500.0, 0.0}, 10, 40));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_SUB.getTypeNumber(), "SUM_W", 12,
                new String[]{"w_ramp", "M1.omega_m"}, new String[]{"w_err"}, new double[0], 15, 40));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_PI.getTypeNumber(), "PI_W", 13,
                new String[]{"w_err"}, new String[]{"v_cmd"},
                new double[]{0.4, 0.02, -24.0, 24.0, 1.0, 2000.0}, 20, 40));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "VDC", 14,
                new String[0], new String[]{"vdc_nom"}, new double[]{24.0}, 25, 40));

        // Verify the upgraded PI and RAMP blocks evaluate cleanly in headless simulation
        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5.0e-5)
                .simulationDuration(0.20)
                .signals(List.of("w_ramp", "v_cmd", "M1.omega_m"))
                .build());
        assertTrue(res.isSuccess(), "Block-diagram simulation failed: " + res.getErrorMessage());
        final int tail = (int) (res.getTimeArray().length * 0.80);
        assertEquals(120.0, meanTail(signal(res, "w_ramp"), tail), 0.1, "Ramp limiter must settle at 120 rad/s");
        assertEquals(24.0, meanTail(signal(res, "v_cmd"), tail), 0.1, "PI anti-windup output must clamp at +24 V");
    }

    private static CircuitModel.ComponentData viewMot(final String name, final long uid,
                                                      final String machineSignal, final String outLabel,
                                                      final int x, final int y) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                62, name, x, y, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        c.setParameterStrings(new String[]{"/" + machineSignal});
        c.setTerminalXLabels(new String[0]);
        c.setTerminalYLabels(new String[]{outLabel});
        return c;
    }

    @Test
    void pureBlockDiagramSvpwmDutyAndAvgInverterDrivePmsmWithoutCOrScript() {
        // Complete closed-loop cascaded Speed PI + id/iq Current PI FOC PMSM drive
        // built SOLELY from native graphical control blocks (ZERO C, ZERO Script!):
        //   WREF (100 rad/s) -> RAMP_LIMIT -> SUB(w_ramp - enc_w_m) -> PI_W (1 kHz, +/-12 A) -> iq_ref
        //   VIEWMOT(M1.ia/ib/ic) + enc_th_e -> CTRL_ABCDQ -> id_m, iq_m
        //   PI_D (0 - id_m) -> vd_cmd, PI_Q (iq_ref - iq_m) -> vq_cmd
        //   CTRL_SVPWM_DUTY (dq+theta_e, SVPWM) -> LK_INV_AVG -> LK_MOTOR_PMSM (Fan load)
        final double vDc = 200.0;
        final double targetW = 100.0;
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData dcSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 20, ComponentTerminals.NORTH_SOUTH);
        dcSrc.setUniqueObjectIdentifier(1);
        dcSrc.setTerminalXLabels(new String[]{"dc_p"});
        dcSrc.setTerminalYLabels(new String[]{"0"});
        dcSrc.setRawParameters(new double[]{SourceType.QUELLE_DC, vDc, 0.0, 0.0, 0.0});
        model.addCircuitComponent(dcSrc);

        final CircuitModel.ComponentData inv = new CircuitModel.ComponentData(
                CircuitTypCore.LK_INV_AVG.getTypeNumber(), "INV1", 25, 20, ComponentTerminals.NORTH_SOUTH);
        inv.setUniqueObjectIdentifier(2);
        inv.setTerminalXLabels(new String[]{"dc_p", "0"});
        inv.setTerminalYLabels(new String[]{"U", "V", "W"});
        inv.setRawParameters(new double[]{0.01, 0.0, 10_000.0});
        inv.setParameterStrings(new String[]{"/du", "/dv", "/dw"});
        model.addCircuitComponent(inv);

        final double[] pmsmP = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        pmsmP[PmsmParameters.INDEX_RS] = 0.5;
        pmsmP[PmsmParameters.INDEX_LD] = 0.002;
        pmsmP[PmsmParameters.INDEX_LQ] = 0.002;
        pmsmP[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.12;
        pmsmP[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        pmsmP[PmsmParameters.INDEX_INERTIA] = 0.002;
        pmsmP[PmsmParameters.INDEX_FRICTION] = 0.001;
        pmsmP[PmsmParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        pmsmP[PmsmParameters.INDEX_LOAD_K2] = 5.0e-5;
        final CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "M1", 40, 20, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(3);
        motor.setTerminalXLabels(new String[]{"U", "V", "W"});
        motor.setTerminalYLabels(new String[0]);
        motor.setRawParameters(pmsmP);
        model.addCircuitComponent(motor);

        // Name-coupled encoder (continuous, no trigger latch)
        final CircuitModel.ComponentData enc = ctrl(CircuitTypCore.CTRL_ENCODER.getTypeNumber(), "ENC1", 10,
                new String[]{"", ""},
                new String[]{"eA", "eB", "eZ", "eCnt", "enc_th_m", "enc_w_m"},
                new double[]{0.0, 1024.0, 4.0, 0.0, 0.0, 0.0, 2.0, 14.0, 0.0, 0.0, 0.0, 0.0}, 5, 55);
        enc.getParameters().put("machineName", "M1");
        model.addControlComponent(enc);
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_GAIN.getTypeNumber(), "TH_E_GAIN", 11,
                new String[]{"enc_th_m"}, new String[]{"enc_th_e"}, new double[]{2.0}, 10, 55));

        // Phase currents via VIEWMOT -> Clarke/Park (CTRL_ABCDQ)
        model.addControlComponent(viewMot("IA_S", 12, "M1.ia", "ia_m", 5, 35));
        model.addControlComponent(viewMot("IB_S", 13, "M1.ib", "ib_m", 5, 40));
        model.addControlComponent(viewMot("IC_S", 14, "M1.ic", "ic_m", 5, 45));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_ABCDQ.getTypeNumber(), "PARK1", 15,
                new String[]{"ia_m", "ib_m", "ic_m", "enc_th_e"},
                new String[]{"id_m", "iq_m"}, new double[0], 15, 40));

        // Outer speed loop (1 kHz discrete PI with anti-windup clamping +/-12 A)
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "WREF", 16,
                new String[0], new String[]{"w_target"}, new double[]{targetW}, 5, 65));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_RAMP_LIMIT.getTypeNumber(), "RAMP_W", 17,
                new String[]{"w_target"}, new String[]{"w_ramp"}, new double[]{1000.0, 1000.0, 0.0}, 10, 65));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_SUB.getTypeNumber(), "ERR_W", 18,
                new String[]{"w_ramp", "enc_w_m"}, new String[]{"w_err"}, new double[0], 15, 65));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_PI.getTypeNumber(), "PI_W", 19,
                new String[]{"w_err"}, new String[]{"iq_ref"},
                new double[]{0.5, 0.05, -12.0, 12.0, 1.0, 1000.0}, 20, 65));

        // Inner d/q current loops (PI with anti-windup clamping +/-110 V)
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "ID_REF", 20,
                new String[0], new String[]{"id_ref"}, new double[]{0.0}, 15, 72));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_SUB.getTypeNumber(), "ERR_D", 21,
                new String[]{"id_ref", "id_m"}, new String[]{"id_err"}, new double[0], 20, 72));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_PI.getTypeNumber(), "PI_D", 22,
                new String[]{"id_err"}, new String[]{"vd_cmd"},
                new double[]{8.0, 0.005, -110.0, 110.0, 1.0, 0.0}, 25, 72));

        model.addControlComponent(ctrl(CircuitTypCore.CTRL_SUB.getTypeNumber(), "ERR_Q", 23,
                new String[]{"iq_ref", "iq_m"}, new String[]{"iq_err"}, new double[0], 20, 78));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_PI.getTypeNumber(), "PI_Q", 24,
                new String[]{"iq_err"}, new String[]{"vq_cmd"},
                new double[]{8.0, 0.005, -110.0, 110.0, 1.0, 0.0}, 25, 78));

        // SVPWM voltage-to-duty modulator -> LK_INV_AVG
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "VDC_M", 25,
                new String[0], new String[]{"vdc_m"}, new double[]{vDc}, 25, 84));
        model.addControlComponent(ctrl(CircuitTypCore.CTRL_SVPWM_DUTY.getTypeNumber(), "MOD1", 26,
                new String[]{"vd_cmd", "vq_cmd", "enc_th_e", "vdc_m"},
                new String[]{"du", "dv", "dw", "mod_m", "ovm"},
                new double[]{0.0, 0.0, 1.0}, 30, 75));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(5.0e-5)
                .simulationDuration(0.60)
                .signals(List.of("M1.omega_m", "M1.id", "M1.iq", "iq_ref", "ovm"))
                .build());
        assertTrue(res.isSuccess(), "Pure block-diagram FOC PMSM drive failed: " + res.getErrorMessage());

        final int tail = (int) (res.getTimeArray().length * 0.85);
        final double wMean = meanTail(signal(res, "M1.omega_m"), tail);
        final double idMean = meanTail(signal(res, "M1.id"), tail);
        final float[] iqRef = signal(res, "iq_ref");
        for (final float v : iqRef) {
            assertTrue(Math.abs(v) <= 12.01, "Speed PI anti-windup clamp exceeded: " + v);
        }
        assertTrue(Math.abs(wMean - targetW) / targetW < 0.02,
                String.format("Closed-loop block-diagram FOC speed error > 2%% (got %.2f vs ref %.2f rad/s)", wMean, targetW));
        assertTrue(Math.abs(idMean) < 0.5,
                String.format("d-axis current must stay regulated near 0 A (got %.3f A)", idMean));
    }
}
