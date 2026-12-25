/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.AdcSensorCalculator;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitFileWriter;
import gecko.core.io.CircuitModel;
import gecko.core.io.GraphRegisterData;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlErgonomicsTest {

    private static CircuitModel.ComponentData ctrlComp(int type, String name, long uid, int x, int y) {
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(type, name, x, y, 503);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        return c;
    }

    @Test
    void pwmComparePolarityInvertsValleyToV0() {
        PwmThreePhaseCalculator activeLow = new PwmThreePhaseCalculator(
                10_000.0, PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED,
                0.0, PwmThreePhaseCalculator.SAMPLE_VALLEY, 0.0, 1,
                PwmThreePhaseCalculator.UPDATE_IMMEDIATE, 0.75,
                PwmThreePhaseCalculator.COMPARE_ACTIVE_LOW);
        activeLow.initializeAtSimulationStart(1e-6);
        for (int i = 0; i < 6; i++) {
            activeLow._inputSignal[i] = new double[]{i < 3 ? 0.5 : 1.0};
        }

        // At t=0 (Valley, carrier=0 -> effCarrier=1.0), d=0.5 < 1.0 => all low-side ON (V0)
        activeLow.setSimulationTime(0.0);
        activeLow.calculateYOUT(1e-6);
        assertEquals(0.0, activeLow._outputSignal[0][0], "GH_U should be OFF at Valley in active-low mode");
        assertEquals(1.0, activeLow._outputSignal[1][0], "GL_U should be ON at Valley in active-low mode");

        // At t=50us (Peak, carrier=1 -> effCarrier=0.0), d=0.5 > 0.0 => all high-side ON (V7)
        activeLow.setSimulationTime(50e-6);
        activeLow.calculateYOUT(1e-6);
        assertEquals(1.0, activeLow._outputSignal[0][0], "GH_U should be ON at Peak in active-low mode");
        assertEquals(0.0, activeLow._outputSignal[1][0], "GL_U should be OFF at Peak in active-low mode");
    }

    @Test
    void deterministicCycleBreakingPlacesPwmBeforeAdcRegardlessOfDeclarationOrder() {
        CircuitModel model = new CircuitModel();

        // Declare ADC_U FIRST, PWM_3PH SECOND, connected in a feedback loop
        CircuitModel.ComponentData adc = ctrlComp(CircuitTypCore.CTRL_ADC_SENSOR.getTypeNumber(), "ADC_U", 1L, 10, 10);
        adc.setRawParameters(new double[]{0, 0, -10, 10, 0, 0, 0, 0, 1, 1});
        adc.setTerminalXLabels(new String[]{"sig_in", "adc_trig"});
        adc.setTerminalYLabels(new String[]{"d_u"});

        CircuitModel.ComponentData pwm = ctrlComp(CircuitTypCore.CTRL_PWM_3PH.getTypeNumber(), "PWM_1", 2L, 20, 10);
        pwm.setRawParameters(new double[]{10_000, 0, 0, 1, 0.5, 1, 0, 0.75, 0});
        pwm.setTerminalXLabels(new String[]{"d_u", "NIX_NIX_NIX", "NIX_NIX_NIX", "NIX_NIX_NIX", "NIX_NIX_NIX", "NIX_NIX_NIX"});
        pwm.setTerminalYLabels(new String[]{"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w", "adc_trig", "NIX_NIX_NIX"});

        model.addControlComponent(adc);
        model.addControlComponent(pwm);

        ControlCalculatorBuilder.ControlCoupling coupling = ControlCalculatorBuilder.build(model, null);
        List<AbstractControlCalculatable> ordered = coupling.calculators();
        int pwmIdx = -1;
        int adcIdx = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i) instanceof PwmThreePhaseCalculator) {
                pwmIdx = i;
            } else if (ordered.get(i) instanceof AdcSensorCalculator) {
                adcIdx = i;
            }
        }
        assertTrue(pwmIdx >= 0 && adcIdx >= 0);
        assertTrue(pwmIdx < adcIdx, "PWM_3PH must execute before triggered ADC_SENSOR even when declared later");
    }

    @Test
    void gotoAndFromAliasSignalsExportTapAndWarnOnOrphan() {
        CircuitModel model = new CircuitModel();

        CircuitModel.ComponentData src = ctrlComp(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "C1", 10L, 4, 10);
        src.setRawParameters(new double[]{7.5});

        CircuitModel.ComponentData go = ctrlComp(CircuitTypCore.CTRL_GOTO.getTypeNumber(), "GO1", 11L, 8, 10);
        go.setParameterStrings(new String[]{"my_tag"});

        CircuitModel.ComponentData fr = ctrlComp(CircuitTypCore.CTRL_FROM.getTypeNumber(), "FR1", 12L, 30, 10);
        fr.setParameterStrings(new String[]{"my_tag"});

        CircuitModel.ComponentData gain = ctrlComp(CircuitTypCore.CTRL_GAIN.getTypeNumber(), "G1", 13L, 34, 10);
        gain.setRawParameters(new double[]{2.0});

        CircuitModel.ComponentData orphanFrom = ctrlComp(CircuitTypCore.CTRL_FROM.getTypeNumber(), "FR_BAD", 14L, 30, 20);
        orphanFrom.setParameterStrings(new String[]{"missing_tag"});

        model.addControlComponent(src);
        model.addControlComponent(go);
        model.addControlComponent(fr);
        model.addControlComponent(gain);
        model.addControlComponent(orphanFrom);

        ControlCalculatorBuilder.ControlCoupling coupling = ControlCalculatorBuilder.build(model, null);
        coupling.initialize(1e-6);
        for (AbstractControlCalculatable c : coupling.calculators()) {
            c.calculateYOUT(1e-6);
        }

        // my_tag exported as SignalTap with value 7.5
        ControlCalculatorBuilder.SignalTap tap = coupling.signalTaps().stream()
                .filter(t -> "my_tag".equals(t.name()))
                .findFirst().orElse(null);
        assertTrue(tap != null, "GOTO tag 'my_tag' should be exported as a SignalTap");
        assertEquals(7.5, tap.source()._outputSignal[tap.outputIndex()][0], 1e-12);

        // Gain received 7.5 via FROM and outputted 15.0
        AbstractControlCalculatable gainCalc = coupling.calculators().get(coupling.calculators().size() - 1);
        assertEquals(15.0, gainCalc._outputSignal[0][0], 1e-12);

        // Orphan FROM emitted DRC warning
        assertTrue(coupling.warnings().stream().anyMatch(w -> w.contains("missing_tag")),
                "Expected DRC warning for orphaned FROM tag 'missing_tag'");
    }

    @Test
    void gotoAndFromMatchCaseInsensitively() {
        CircuitModel model = new CircuitModel();

        CircuitModel.ComponentData src = ctrlComp(CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "C1", 20L, 4, 10);
        src.setRawParameters(new double[]{3.25});

        CircuitModel.ComponentData go = ctrlComp(CircuitTypCore.CTRL_GOTO.getTypeNumber(), "GO1", 21L, 8, 10);
        go.setParameterStrings(new String[]{"/THETA_EST"});

        CircuitModel.ComponentData fr = ctrlComp(CircuitTypCore.CTRL_FROM.getTypeNumber(), "FR1", 22L, 30, 10);
        fr.setParameterStrings(new String[]{"theta_est"});

        CircuitModel.ComponentData gain = ctrlComp(CircuitTypCore.CTRL_GAIN.getTypeNumber(), "G1", 23L, 34, 10);
        gain.setRawParameters(new double[]{2.0});

        model.addControlComponent(src);
        model.addControlComponent(go);
        model.addControlComponent(fr);
        model.addControlComponent(gain);

        ControlCalculatorBuilder.ControlCoupling coupling = ControlCalculatorBuilder.build(model, null);
        coupling.initialize(1e-6);
        for (AbstractControlCalculatable c : coupling.calculators()) {
            c.calculateYOUT(1e-6);
        }

        assertTrue(coupling.warnings().stream().noneMatch(w -> w.contains("theta_est")),
                "Case-mismatched GOTO/FROM pair should not emit an orphan warning");
        AbstractControlCalculatable gainCalc = coupling.calculators().get(coupling.calculators().size() - 1);
        assertEquals(6.5, gainCalc._outputSignal[0][0], 1e-12,
                "FR1 theta_est must receive the value from GO1 /THETA_EST case-insensitively");
    }

    @Test
    void namedComponentParamsRoundTripWithoutMutatingModel() throws Exception {
        CircuitModel model = new CircuitModel();
        model.setSimulationDuration(0.01);
        model.setTimeStep(1e-5);

        CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "M1", 10, 10, 503);
        motor.setFamily("LK");
        motor.setUniqueObjectIdentifier(1L);
        motor.setRawParameters(new double[]{0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.045});
        motor.setParameter("extTorqueSignal", "/T_ext");
        motor.setParameter("extLockSignal", "lock_ext");
        motor.setParameter("lutCsv", "id,iq,psi_d,psi_q\n0,0,0,0\n0,10,0,0.04\n10,0,0.02,0\n10,10,0.02,0.04");
        String[] motorStringsBefore = motor.getParameterStrings().clone();
        model.addCircuitComponent(motor);

        CircuitModel.ComponentData inv = new CircuitModel.ComponentData(
                CircuitTypCore.LK_INV_AVG.getTypeNumber(), "INV1", 20, 10, 503);
        inv.setFamily("LK");
        inv.setUniqueObjectIdentifier(2L);
        inv.setRawParameters(new double[]{0.01, 0.0, 10000.0});
        inv.setParameter("dutySignalU", "d_u");
        inv.setParameter("dutySignalV", "d_v");
        inv.setParameter("dutySignalW", "d_w");
        inv.setParameter("enableSignal", "pwm_en");
        model.addCircuitComponent(inv);

        CircuitModel.ComponentData encoder = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_ENCODER.getTypeNumber(), "ENC1", 30, 10, 503);
        encoder.setFamily("CONTROL");
        encoder.setUniqueObjectIdentifier(3L);
        encoder.setParameter("machineName", "M1");
        model.addControlComponent(encoder);

        String saved = CircuitFileWriter.writeToString(model);
        // Serialization must not mutate the live model.
        assertEquals(String.join(",", motorStringsBefore), String.join(",", motor.getParameterStrings()));

        CircuitModel parsed = new CircuitFileParser().parse(new BufferedReader(new StringReader(saved)), "named.ipes");
        CircuitModel.ComponentData motorOut = parsed.getCircuitComponents().stream()
                .filter(c -> "M1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("T_ext", motorOut.getParameterStrings()[0]);
        assertEquals("lock_ext", motorOut.getParameterStrings()[1]);
        assertEquals("T_ext", motorOut.getParameters().get("extTorqueSignal"));
        assertEquals("lock_ext", motorOut.getParameters().get("extLockSignal"));
        assertTrue(String.valueOf(motorOut.getParameters().get("lutCsv")).contains("id,iq,psi_d,psi_q"));

        CircuitModel.ComponentData invOut = parsed.getCircuitComponents().stream()
                .filter(c -> "INV1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("d_u", invOut.getParameterStrings()[0]);
        assertEquals("d_v", invOut.getParameterStrings()[1]);
        assertEquals("d_w", invOut.getParameterStrings()[2]);
        assertEquals("pwm_en", invOut.getParameterStrings()[3]);

        CircuitModel.ComponentData encOut = parsed.getControlComponents().stream()
                .filter(c -> "ENC1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("M1", encOut.getParameterStrings()[0]);
        assertEquals("M1", encOut.getParameters().get("machineName"));
    }

    @Test
    void graphRegisterDefaultZoomWindowRoundTripsThroughParserAndWriter() throws Exception {
        CircuitModel model = new CircuitModel();
        model.setSimulationDuration(0.25);
        model.setTimeStep(2e-6);
        model.setGraphRegisters(List.of(
                new GraphRegisterData("osci_1", "Overview", 1, List.of("M1.omega_m"),
                        Map.of("M1.omega_m", 1), List.of(), "auto", false),
                new GraphRegisterData("osci_2", "Switching", 2, List.of("V(ph_u)"),
                        Map.of("V(ph_u)", 1), List.of(), "auto", true, 0.200, 0.2005)
        ));

        String ipes = CircuitFileWriter.writeToString(model);
        CircuitModel parsed = new CircuitFileParser().parse(new BufferedReader(new StringReader(ipes)), "test.ipes");

        assertEquals(2, parsed.getGraphRegisters().size());
        GraphRegisterData r1 = parsed.getGraphRegisters().get(0);
        assertNull(r1.defaultTStart());
        assertNull(r1.defaultTEnd());

        GraphRegisterData r2 = parsed.getGraphRegisters().get(1);
        assertEquals(0.200, r2.defaultTStart(), 1e-12);
        assertEquals(0.2005, r2.defaultTEnd(), 1e-12);
    }
}
