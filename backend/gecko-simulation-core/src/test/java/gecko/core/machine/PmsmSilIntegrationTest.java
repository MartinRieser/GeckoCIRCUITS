/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.machine;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.control.calculators.CLibraryCalculator;
import gecko.core.control.calculators.EncoderCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end Software-in-the-Loop (SIL) integration tests for {@code LK_INV_AVG},
 * {@code CTRL_ENCODER}, dual-rate {@code NativeC} ({@code gecko_slow_step} +
 * {@code gecko_step}), and the reference C99 PMSM FOC controller in both sensored
 * and sensorless modes.
 */
class PmsmSilIntegrationTest {

    private static Path compileReferenceFoc(final Path tmpDir) throws Exception {
        final var srcUrl = PmsmSilIntegrationTest.class.getResource("/gecko/nativec/pmsm_foc.c");
        final var hdrUrl = PmsmSilIntegrationTest.class.getResource("/gecko/nativec/gecko_c_block.h");
        assertNotNull(srcUrl, "Missing test resource /gecko/nativec/pmsm_foc.c");
        assertNotNull(hdrUrl, "Missing main resource /gecko/nativec/gecko_c_block.h");
        final Path src = Path.of(srcUrl.toURI());
        final Path inc = Path.of(hdrUrl.toURI()).getParent();
        final Path dll = tmpDir.resolve("pmsm_foc.dll");

        final Process p = new ProcessBuilder("gcc", "-O2", "-shared", "-std=c99",
                "-I" + inc, src.toString(), "-o", dll.toString(), "-lm")
                .redirectErrorStream(true).start();
        final String log = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), "Failed to compile reference C99 FOC: " + log);
        return dll;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name + " in " + List.of(names));
    }

    private static CircuitModel.ComponentData dcSource(final String name, final long uid, final double v,
                                                       final String p, final String n, final int x) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 50, ComponentTerminals.EAST_WEST);
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{p});
        c.setTerminalYLabels(new String[]{n});
        c.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, v});
        return c;
    }

    private static CircuitModel.ComponentData avgInverter(final String name, final long uid,
                                                          final String dcP, final String dcM,
                                                          final String u, final String v, final String w,
                                                          final String dU, final String dV, final String dW,
                                                          final double rOn) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_INV_AVG.getTypeNumber(), name, 40, 10, ComponentTerminals.NORTH_SOUTH);
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{dcP, dcM});
        c.setTerminalYLabels(new String[]{u, v, w});
        c.setRawParameters(new double[]{rOn, 0.0, 10_000.0});
        c.setParameterStrings(new String[]{"/" + dU, "/" + dV, "/" + dW});
        return c;
    }

    private static CircuitModel.ComponentData pmsm(final String name, final long uid,
                                                   final String u, final String v, final String w) {
        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 0.5;
        p[PmsmParameters.INDEX_LD] = 0.002;
        p[PmsmParameters.INDEX_LQ] = 0.002;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.15;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 4.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.002;
        p[PmsmParameters.INDEX_FRICTION] = 0.002;
        p[PmsmParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        p[PmsmParameters.INDEX_LOAD_K2] = 5.0e-5;
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), name, 70, 10, ComponentTerminals.NORTH_SOUTH);
        c.setUniqueObjectIdentifier(uid);
        c.setTerminalXLabels(new String[]{u, v, w});
        c.setTerminalYLabels(new String[0]);
        c.setRawParameters(p);
        return c;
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

    private static CircuitModel.ComponentData constBlock(final String name, final long uid,
                                                         final double value, final String outLabel,
                                                         final int x, final int y) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        c.setRawParameters(new double[]{value});
        c.setTerminalXLabels(new String[0]);
        c.setTerminalYLabels(new String[]{outLabel});
        return c;
    }

    private static CircuitModel.ComponentData encoderBlock(final String name, final long uid,
                                                           final String machineName,
                                                           final String thetaOut, final String omegaOut,
                                                           final int x, final int y) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_ENCODER.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        c.getParameters().put("machineName", machineName);
        c.setRawParameters(new double[]{
                EncoderCalculator.MODE_INCREMENTAL_ABZ, 1024, 4, 4, 0, 0,
                EncoderCalculator.SPEED_MT_HYBRID, 14, 0, 0, 0, 0
        });
        c.setTerminalXLabels(new String[]{"", ""});
        c.setTerminalYLabels(new String[]{"", "", "", "", thetaOut, omegaOut});
        return c;
    }

    private static CircuitModel.ComponentData nativeCFoc(final String name, final long uid,
                                                         final Path dll, final boolean sensorless,
                                                         final double nRefRpm) {
        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber(), name, 120, 40, ComponentTerminals.NORTH_SOUTH);
        c.setFamily("CONTROL");
        c.setUniqueObjectIdentifier(uid);
        c.getParameters().put("libraryPath", dll.toString());
        c.getParameters().put("anzXIN", 8);
        c.getParameters().put("anzYOUT", 7);
        c.getParameters().put("execMode", CLibraryCalculator.EXEC_FIXED_FREQUENCY);
        c.getParameters().put("ctrlFreqHz", 10_000.0);
        c.getParameters().put("slowTaskMode", CLibraryCalculator.SLOW_DIVIDER_OF_FAST);
        c.getParameters().put("slowDividerM", 10);
        c.setTerminalXLabels(new String[]{"ia_m", "ib_m", "ic_m", "vdc_m", "n_ref", "th_m", "w_m", "mode"});
        c.setTerminalYLabels(new String[]{"d_u", "d_v", "d_w", "th_est", "iq_ref", "slow_cnt", "fast_cnt"});
        return c;
    }

    private static void addWireLabels(final CircuitModel model, final CircuitModel.ComponentData producer,
                                      final int outIdx, final CircuitModel.ComponentData consumer, final int inIdx) {
        final List<int[]> pTerms = ComponentTerminals.terminalsOf(producer, producer.getPosition(), producer.getOrientation());
        final List<int[]> cTerms = ComponentTerminals.terminalsOf(consumer, consumer.getPosition(), consumer.getOrientation());
        final int[] pInCount = gecko.core.control.ControlCalculatorBuilder.getTerminalLayout(producer);
        final int pOffset = pInCount != null ? pInCount[0] : 0;
        final int[] pPt = pTerms.get(pOffset + outIdx);
        final int[] cPt = cTerms.get(inIdx);
        final CircuitModel.ConnectionData conn = new CircuitModel.ConnectionData("CONTROL", new int[][]{pPt, cPt});
        model.addConnection(conn);
    }

    @Test
    void avgInverterConservesPowerAcrossDcAndAcSides() {
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(dcSource("Vdc", 1, 300.0, "DC_P", "0", 10));
        model.addCircuitComponent(avgInverter("INV", 2, "DC_P", "0", "U", "V", "W", "du", "dv", "dw", 0.01));
        model.addCircuitComponent(pmsm("PMSM1", 3, "U", "V", "W"));
        model.addControlComponent(constBlock("DU", 10, 0.7, "du", 10, 10));
        model.addControlComponent(constBlock("DV", 11, 0.3, "dv", 10, 20));
        model.addControlComponent(constBlock("DW", 12, 0.3, "dw", 10, 30));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model).stepWidth(5e-5).simulationDuration(0.02)
                .signals(List.of("PMSM1.ia", "PMSM1.P_elec", "I(Vdc)", "PMSM1.P_cu"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] pElec = signal(res, "PMSM1.P_elec");
        final float[] iVdc = signal(res, "I(Vdc)");
        final float[] ia = signal(res, "PMSM1.ia");
        final int last = pElec.length - 1;
        // Source delivers power: P_dc = -300 * I(Vdc) (current out of + terminal)
        final double pDc = Math.abs(300.0 * iVdc[last]);
        assertTrue(pDc > 10.0, "Expected non-trivial power draw through avg inverter");
        final double pLossRon = 0.01 * 1.5 * ia[last] * ia[last];
        assertEquals(pDc, pElec[last] + pLossRon, Math.max(5.0, pDc * 0.02));
    }

    @Test
    void compiledReferenceCFocTracksSpeedInSensoredAndSensorlessModes(@TempDir final Path tmp) throws Exception {
        final Path dll = compileReferenceFoc(tmp);

        final double targetRpm = 1000.0;
        final double sensoredRpm = runCFocClosedLoop(dll, false, targetRpm, 0.25);
        assertEquals(targetRpm, sensoredRpm, targetRpm * 0.05,
                "Sensored C-FOC (ABZ encoder + dual-rate slow/fast) should track 1000 RPM");

        final double sensorlessRpm = runCFocClosedLoop(dll, true, targetRpm, 0.25);
        assertEquals(targetRpm, sensorlessRpm, targetRpm * 0.12,
                "Sensorless C-FOC (active-flux observer) should track 1000 RPM");
    }

    private static double runCFocClosedLoop(final Path dll, final boolean sensorless,
                                            final double targetRpm, final double durationSec) {
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(dcSource("Vdc", 1, 300.0, "DC_P", "0", 10));
        model.addCircuitComponent(avgInverter("INV", 2, "DC_P", "0", "U", "V", "W", "d_u", "d_v", "d_w", 1e-3));
        model.addCircuitComponent(pmsm("PMSM1", 3, "U", "V", "W"));

        final var vmIa = viewMot("VM_IA", 10, "PMSM1.ia", "ia_m", 90, 10);
        final var vmIb = viewMot("VM_IB", 11, "PMSM1.ib", "ib_m", 90, 20);
        final var vmIc = viewMot("VM_IC", 12, "PMSM1.ic", "ic_m", 90, 30);
        final var cVdc = constBlock("C_VDC", 13, 300.0, "vdc_m", 90, 40);
        final var cRef = constBlock("C_REF", 14, targetRpm, "n_ref", 90, 50);
        final var enc = encoderBlock("ENC1", 15, "PMSM1", "th_m", "w_m", 90, 60);
        final var cMode = constBlock("C_MODE", 16, sensorless ? 1.0 : 0.0, "mode", 90, 70);
        final var foc = nativeCFoc("FOC", 20, dll, sensorless, targetRpm);

        model.addControlComponent(vmIa);
        model.addControlComponent(vmIb);
        model.addControlComponent(vmIc);
        model.addControlComponent(cVdc);
        model.addControlComponent(cRef);
        model.addControlComponent(enc);
        model.addControlComponent(cMode);
        model.addControlComponent(foc);

        addWireLabels(model, vmIa, 0, foc, 0);
        addWireLabels(model, vmIb, 0, foc, 1);
        addWireLabels(model, vmIc, 0, foc, 2);
        addWireLabels(model, cVdc, 0, foc, 3);
        addWireLabels(model, cRef, 0, foc, 4);
        addWireLabels(model, enc, 4, foc, 5);
        addWireLabels(model, enc, 5, foc, 6);
        addWireLabels(model, cMode, 0, foc, 7);

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(durationSec)
                .signals(List.of("PMSM1.n_rpm", "PMSM1.Te", "slow_cnt", "fast_cnt"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] rpm = signal(res, "PMSM1.n_rpm");
        final float[] slowCnt = signal(res, "slow_cnt");
        final float[] fastCnt = signal(res, "fast_cnt");
        assertTrue(slowCnt[slowCnt.length - 1] > 10.0f, "gecko_slow_step must have executed");
        assertTrue(fastCnt[fastCnt.length - 1] > 100.0f, "gecko_step must have executed");
        return rpm[rpm.length - 1];
    }

    private static CircuitModel.ComponentData mosfet(final String name, final long uid,
                                                       final String d, final String s,
                                                       final double rOn, final int x, final int y) {
        final CircuitModel.ComponentData sw = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOSFET.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        sw.setUniqueObjectIdentifier(uid);
        sw.setTerminalXLabels(new String[]{d});
        sw.setTerminalYLabels(new String[]{s});
        // MOSFET slots: [1]=u_forward body diode (0.7 V), [2]=r_on, [3]=r_off
        sw.setRawParameters(new double[]{1e6, 0.7, rOn, 1e6});
        return sw;
    }

    private static CircuitModel.ComponentData gate(final String name, final long uid,
                                                     final String targetSwitch, final int x, final int y) {
        final CircuitModel.ComponentData g = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_GATE.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        g.setFamily("CONTROL");
        g.setUniqueObjectIdentifier(uid);
        g.setParameterStrings(new String[]{"/" + targetSwitch});
        g.setTerminalXLabels(new String[]{""});
        g.setTerminalYLabels(new String[0]);
        return g;
    }

    private static CircuitModel.ComponentData pwm3ph(final String name, final long uid,
                                                       final double fPwm, final double deadTime,
                                                       final int x, final int y) {
        final CircuitModel.ComponentData b = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_PWM_3PH.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        b.setFamily("CONTROL");
        b.setUniqueObjectIdentifier(uid);
        // fPwm, carrier=CENTER_ALIGNED(0), deadTime, sample=VALLEY(0), customPhase=0, triggerEveryN=1, update=NEXT_VALLEY(0)
        b.setRawParameters(new double[]{fPwm, 0.0, deadTime, 0.0, 0.0, 1.0, 0.0});
        b.setTerminalXLabels(new String[]{"", "", "", ""});
        b.setTerminalYLabels(new String[]{"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w", "adc_trig"});
        return b;
    }

    private static CircuitModel.ComponentData adcSensor(final String name, final long uid,
                                                          final int x, final int y) {
        final CircuitModel.ComponentData b = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_ADC_SENSOR.getTypeNumber(), name, x, y, ComponentTerminals.NORTH_SOUTH);
        b.setFamily("CONTROL");
        b.setUniqueObjectIdentifier(uid);
        // Ideal continuous resolution (0=no quantization), eng units, [-100,100], offset/gain/noise/rc=0, sampleOnTrigger=1
        b.setRawParameters(new double[]{16.0, 0.0, -100.0, 100.0, 0.0, 0.0, 0.0, 0.0, 1.0, 42.0});
        b.setTerminalXLabels(new String[]{"", ""});
        b.setTerminalYLabels(new String[]{""});
        return b;
    }

    @Test
    void switchingInverterCFocMatchesAvgInverterFundamental(@TempDir final Path tmp) throws Exception {
        final Path dll = compileReferenceFoc(tmp);
        final double targetRpm = 600.0;
        final double duration = 0.25;

        // 1) Full 6-MOSFET (with body diodes) switching inverter + CTRL_PWM_3PH + 3x CTRL_ADC_SENSOR + CTRL_ENCODER + triggered C-FOC
        final CircuitModel swModel = new CircuitModel();
        swModel.addCircuitComponent(dcSource("Vdc", 1, 300.0, "DC_P", "0", 10));
        swModel.addCircuitComponent(mosfet("QU_H", 2, "DC_P", "U", 5e-3, 30, 10));
        swModel.addCircuitComponent(mosfet("QU_L", 3, "U", "0", 5e-3, 30, 30));
        swModel.addCircuitComponent(mosfet("QV_H", 4, "DC_P", "V", 5e-3, 45, 10));
        swModel.addCircuitComponent(mosfet("QV_L", 5, "V", "0", 5e-3, 45, 30));
        swModel.addCircuitComponent(mosfet("QW_H", 6, "DC_P", "W", 5e-3, 60, 10));
        swModel.addCircuitComponent(mosfet("QW_L", 7, "W", "0", 5e-3, 60, 30));
        swModel.addCircuitComponent(pmsm("PMSM1", 8, "U", "V", "W"));

        final var vmIa = viewMot("VM_IA", 10, "PMSM1.ia", "ia_raw", 90, 10);
        final var vmIb = viewMot("VM_IB", 11, "PMSM1.ib", "ib_raw", 90, 20);
        final var vmIc = viewMot("VM_IC", 12, "PMSM1.ic", "ic_raw", 90, 30);
        final var adcA = adcSensor("ADC_A", 13, 105, 10);
        final var adcB = adcSensor("ADC_B", 14, 105, 20);
        final var adcC = adcSensor("ADC_C", 15, 105, 30);
        final var cVdc = constBlock("C_VDC", 16, 300.0, "vdc_m", 90, 40);
        final var cRef = constBlock("C_REF", 17, targetRpm, "n_ref", 90, 50);
        final var cMode = constBlock("C_MODE", 18, 0.0, "mode", 90, 60);
        final var cEn = constBlock("C_EN", 19, 1.0, "pwm_en", 90, 70);
        final var enc = encoderBlock("ENC1", 20, "PMSM1", "th_m", "w_m", 90, 80);
        final double[] encParams = enc.getRawParameters().clone();
        encParams[10] = 1.0; // latch on adc_trig
        enc.setRawParameters(encParams);

        final var foc = new CircuitModel.ComponentData(
                CircuitTypCore.C_NATIVE_C_FUNCTION.getTypeNumber(), "FOC", 130, 40, ComponentTerminals.NORTH_SOUTH);
        foc.setFamily("CONTROL");
        foc.setUniqueObjectIdentifier(25);
        foc.getParameters().put("libraryPath", dll.toString());
        foc.getParameters().put("anzXIN", 9); // xIN[8] = adc_trig
        foc.getParameters().put("anzYOUT", 7);
        foc.getParameters().put("execMode", CLibraryCalculator.EXEC_EXTERNAL_TRIGGER);
        foc.getParameters().put("triggerDivider", 1);
        foc.getParameters().put("slowTaskMode", CLibraryCalculator.SLOW_DIVIDER_OF_FAST);
        foc.getParameters().put("slowDividerM", 10);
        foc.setTerminalXLabels(new String[]{"ia_m", "ib_m", "ic_m", "vdc_m", "n_ref", "th_m", "w_m", "mode", "adc_trig"});
        foc.setTerminalYLabels(new String[]{"d_u", "d_v", "d_w", "th_est", "iq_ref", "slow_cnt", "fast_cnt"});

        final var pwm = pwm3ph("PWM1", 30, 10_000.0, 0.5e-6, 160, 40);
        final var gUH = gate("G_UH", 31, "QU_H", 185, 10);
        final var gUL = gate("G_UL", 32, "QU_L", 185, 20);
        final var gVH = gate("G_VH", 33, "QV_H", 185, 30);
        final var gVL = gate("G_VL", 34, "QV_L", 185, 40);
        final var gWH = gate("G_WH", 35, "QW_H", 185, 50);
        final var gWL = gate("G_WL", 36, "QW_L", 185, 60);

        for (var c : List.of(vmIa, vmIb, vmIc, adcA, adcB, adcC, cVdc, cRef, cMode, cEn, enc, foc, pwm,
                gUH, gUL, gVH, gVL, gWH, gWL)) {
            swModel.addControlComponent(c);
        }

        // Sensor & ADC wiring
        addWireLabels(swModel, vmIa, 0, adcA, 0);
        addWireLabels(swModel, vmIb, 0, adcB, 0);
        addWireLabels(swModel, vmIc, 0, adcC, 0);
        addWireLabels(swModel, pwm, 6, adcA, 1);
        addWireLabels(swModel, pwm, 6, adcB, 1);
        addWireLabels(swModel, pwm, 6, adcC, 1);
        addWireLabels(swModel, pwm, 6, enc, 1);
        addWireLabels(swModel, pwm, 6, foc, 8);

        // FOC input wiring
        addWireLabels(swModel, adcA, 0, foc, 0);
        addWireLabels(swModel, adcB, 0, foc, 1);
        addWireLabels(swModel, adcC, 0, foc, 2);
        addWireLabels(swModel, cVdc, 0, foc, 3);
        addWireLabels(swModel, cRef, 0, foc, 4);
        addWireLabels(swModel, enc, 4, foc, 5);
        addWireLabels(swModel, enc, 5, foc, 6);
        addWireLabels(swModel, cMode, 0, foc, 7);

        // PWM input & gate wiring
        addWireLabels(swModel, foc, 0, pwm, 0);
        addWireLabels(swModel, foc, 1, pwm, 1);
        addWireLabels(swModel, foc, 2, pwm, 2);
        addWireLabels(swModel, cEn, 0, pwm, 3);
        addWireLabels(swModel, pwm, 0, gUH, 0);
        addWireLabels(swModel, pwm, 1, gUL, 0);
        addWireLabels(swModel, pwm, 2, gVH, 0);
        addWireLabels(swModel, pwm, 3, gVL, 0);
        addWireLabels(swModel, pwm, 4, gWH, 0);
        addWireLabels(swModel, pwm, 5, gWL, 0);

        final SimulationResult swRes = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(swModel)
                .stepWidth(2e-6)
                .simulationDuration(duration)
                .signals(List.of("PMSM1.n_rpm", "PMSM1.Te", "slow_cnt", "fast_cnt"))
                .build());
        assertTrue(swRes.isSuccess(), swRes.getErrorMessage());

        final float[] swRpm = signal(swRes, "PMSM1.n_rpm");
        final float[] swTe = signal(swRes, "PMSM1.Te");
        final float[] swFast = signal(swRes, "fast_cnt");
        assertTrue(swFast[swFast.length - 1] > 100.0f, "Triggered C-FOC must execute on PWM adc_trig");

        final int tailStart = (int) (swRpm.length * 0.85);
        double swRpmAvg = 0.0;
        double swTeAvg = 0.0;
        for (int i = tailStart; i < swRpm.length; i++) {
            swRpmAvg += swRpm[i];
            swTeAvg += swTe[i];
        }
        swRpmAvg /= (swRpm.length - tailStart);
        swTeAvg /= (swTe.length - tailStart);

        // 2) Identical average-value inverter run
        final double avgRpm = runCFocClosedLoop(dll, false, targetRpm, duration);

        assertEquals(targetRpm, swRpmAvg, targetRpm * 0.10,
                "6-IGBT switching C-FOC should track 600 RPM");
        assertEquals(avgRpm, swRpmAvg, Math.max(25.0, avgRpm * 0.10),
                "6-IGBT switching and LK_INV_AVG fundamental speed should agree within 10%");
        assertTrue(Double.isFinite(swTeAvg) && swTeAvg > 0.0, "Average torque should be positive and finite");
    }

    @Test
    void midRunRotorLockTriggersStallDetectionBehavior(@TempDir final Path tmp) throws Exception {
        final Path dll = compileReferenceFoc(tmp);
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(dcSource("Vdc", 1, 300.0, "DC_P", "0", 10));
        model.addCircuitComponent(avgInverter("INV", 2, "DC_P", "0", "U", "V", "W", "d_u", "d_v", "d_w", 1e-3));

        final var motor = pmsm("PMSM1", 3, "U", "V", "W");
        final double[] mp = motor.getRawParameters().clone();
        mp[PmsmParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.LOCK_AT_TIME.getCode();
        mp[PmsmParameters.INDEX_LOCK_TIME] = 0.08;
        mp[PmsmParameters.INDEX_LOCK_HOLD_TORQUE] = 0.0; // rigid lock
        motor.setRawParameters(mp);
        model.addCircuitComponent(motor);

        final var vmIa = viewMot("VM_IA", 10, "PMSM1.ia", "ia_m", 90, 10);
        final var vmIb = viewMot("VM_IB", 11, "PMSM1.ib", "ib_m", 90, 20);
        final var vmIc = viewMot("VM_IC", 12, "PMSM1.ic", "ic_m", 90, 30);
        final var cVdc = constBlock("C_VDC", 13, 300.0, "vdc_m", 90, 40);
        final var cRef = constBlock("C_REF", 14, 1000.0, "n_ref", 90, 50);
        final var enc = encoderBlock("ENC1", 15, "PMSM1", "th_m", "w_m", 90, 60);
        final var cMode = constBlock("C_MODE", 16, 0.0, "mode", 90, 70);
        final var foc = nativeCFoc("FOC", 20, dll, false, 1000.0);

        for (var c : List.of(vmIa, vmIb, vmIc, cVdc, cRef, enc, cMode, foc)) {
            model.addControlComponent(c);
        }

        addWireLabels(model, vmIa, 0, foc, 0);
        addWireLabels(model, vmIb, 0, foc, 1);
        addWireLabels(model, vmIc, 0, foc, 2);
        addWireLabels(model, cVdc, 0, foc, 3);
        addWireLabels(model, cRef, 0, foc, 4);
        addWireLabels(model, enc, 4, foc, 5);
        addWireLabels(model, enc, 5, foc, 6);
        addWireLabels(model, cMode, 0, foc, 7);

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(0.16)
                .signals(List.of("PMSM1.n_rpm", "iq_ref"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());

        final float[] rpm = signal(res, "PMSM1.n_rpm");
        final float[] iqRef = signal(res, "iq_ref");
        final int preLockIdx = Math.min(rpm.length - 1, (int) Math.round(0.075 / 5e-5));
        final int lastIdx = rpm.length - 1;
        assertTrue(rpm[preLockIdx] > 400.0f,
                "Motor should accelerate past 400 RPM before lock at t=0.08s, got " + rpm[preLockIdx]);
        assertTrue(Math.abs(rpm[lastIdx]) < 5.0f,
                "Motor speed should be held near 0 RPM after lock, got " + rpm[lastIdx]);
        assertTrue(Math.abs(iqRef[lastIdx]) > 5.0f,
                "Speed loop should saturate iq_ref during locked-rotor stall, got " + iqRef[lastIdx]);
    }
}
