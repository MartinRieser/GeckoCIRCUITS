/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control;

import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ControlBlockConfig.PinConfig;
import gecko.core.control.calculators.ControlBlockConfig.TaskConfig;
import gecko.core.control.calculators.ControlTaskScheduler;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.control.calculators.SignalCalculatorTriangle;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlTaskSchedulerAndScriptTest {

    @Test
    void blockConfigJsonRoundTrip() {
        ControlBlockConfig original = new ControlBlockConfig(
                List.of(new PinConfig("i_a", false), new PinConfig("", false)),
                List.of(new PinConfig("d_u", false), new PinConfig("dbg_cnt", true)),
                List.of(
                        new TaskConfig("speed_loop", ControlBlockConfig.TRIGGER_TASK_DIVIDER,
                                0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "", ControlBlockConfig.PWM_VALLEY, 0, 10, "current_loop", 0,
                                "iq_ref = in.i_a * 2.0;\n// \"quoted\" \\ backslash"),
                        new TaskConfig("current_loop", ControlBlockConfig.TRIGGER_PWM_EVENT,
                                0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "PWM1", ControlBlockConfig.PWM_VALLEY, 0.25, 1, "", 1,
                                "out.d_u = iq_ref;")
                ),
                3,
                "ctrl_gecko.h",
                true
        );

        String json = original.toJson();
        ControlBlockConfig parsed = ControlBlockConfig.fromJson(json);

        assertEquals(original.boxHalfWidth(), parsed.boxHalfWidth());
        assertEquals(original.headerPath(), parsed.headerPath());
        assertEquals(original.headerAutoSync(), parsed.headerAutoSync());
        assertEquals(2, parsed.inputPins().size());
        assertEquals("i_a", parsed.inputPins().get(0).alias());
        assertTrue(parsed.outputPins().get(1).immediate());
        assertEquals(2, parsed.tasks().size());
        assertEquals("speed_loop", parsed.tasks().get(0).name());
        assertEquals(10, parsed.tasks().get(0).divider());
        assertEquals("current_loop", parsed.tasks().get(0).parentTask());
        assertEquals(original.tasks().get(0).code(), parsed.tasks().get(0).code());
        assertEquals("PWM1", parsed.tasks().get(1).pwmBlock());
        assertEquals(1, parsed.tasks().get(1).pipelineDelay());
    }

    @Test
    void scriptBlockSupportsNamespacedPortsWithoutCollidingWithReservedNames() {
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new PinConfig("e", false), new PinConfig("t", false)),
                List.of(new PinConfig("dt", false), new PinConfig("sum", false)),
                List.of(),
                0, "", false);

        ScriptBlockCalculator calc = new ScriptBlockCalculator(
                2, 2,
                "out.dt = in.e * 2.0;\nout.sum = in.e + in.t + dt;",
                "", "",
                cfg,
                new String[]{"net_a", "net_b"},
                new String[]{"net_c", "net_d"});

        assertTrue(calc.isCompiled(), () -> "Compile error: " + calc.getCompileError());
        calc._inputSignal[0] = new double[]{3.5};
        calc._inputSignal[1] = new double[]{1.25};
        calc.initializeAtSimulationStart(0.5);
        calc.setSimulationTime(0.0);
        calc.calculateYOUT(0.5);

        assertEquals(7.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(5.25, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void multiTaskChildAboveParentExecutesTopToBottomWithPipelineAndImmediateBypass() {
        // speed_loop is placed ABOVE current_loop and divides current_loop by 2.
        // On shared ticks (tick 0, 2, ...), speed_loop MUST run BEFORE current_loop!
        ControlBlockConfig cfg = new ControlBlockConfig(
                List.of(new PinConfig("ref", false)),
                List.of(new PinConfig("delayed_out", false), new PinConfig("imm_out", true)),
                List.of(
                        new TaskConfig("speed_loop", ControlBlockConfig.TRIGGER_TASK_DIVIDER,
                                0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "", ControlBlockConfig.PWM_VALLEY, 0, 2, "current_loop", 0,
                                "slow_cnt = slow_cnt + 1; ref_cmd = slow_cnt * 10;"),
                        new TaskConfig("current_loop", ControlBlockConfig.TRIGGER_EVERY_STEP,
                                0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                                "", ControlBlockConfig.PWM_VALLEY, 0, 1, "", 1,
                                "fast_cnt = fast_cnt + 1; out.delayed_out = ref_cmd + fast_cnt; out.imm_out = ref_cmd + fast_cnt;")
                ),
                0, "", false);

        ScriptBlockCalculator calc = new ScriptBlockCalculator(
                1, 2, "", "", "double slow_cnt = 0; double fast_cnt = 0; double ref_cmd = 0;",
                cfg, new String[]{"ref"}, new String[]{"delayed_out", "imm_out"});
        assertTrue(calc.isCompiled(), () -> "Compile error: " + calc.getCompileError());

        double dt = 1e-4;
        calc.initializeAtSimulationStart(dt);

        // Tick 0: speed_loop runs first (slow_cnt=1, ref_cmd=10), then current_loop (fast_cnt=1, computed=11).
        // delayed_out has 1-tick pipeline delay (emits 0), imm_out bypasses delay (emits 11).
        calc.setSimulationTime(0.0);
        calc.calculateYOUT(dt);
        assertEquals(0.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(11.0, calc._outputSignal[1][0], 1e-12);

        // Tick 1: only current_loop runs (fast_cnt=2, ref_cmd still 10, computed=12).
        // delayed_out emits tick 0's value (11), imm_out emits 12.
        calc.setSimulationTime(dt);
        calc.calculateYOUT(dt);
        assertEquals(11.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(12.0, calc._outputSignal[1][0], 1e-12);

        // Tick 2: speed_loop runs first (slow_cnt=2, ref_cmd=20), then current_loop (fast_cnt=3, computed=23).
        // delayed_out emits tick 1's value (12), imm_out emits 23.
        calc.setSimulationTime(2 * dt);
        calc.calculateYOUT(dt);
        assertEquals(12.0, calc._outputSignal[0][0], 1e-12);
        assertEquals(23.0, calc._outputSignal[1][0], 1e-12);
    }

    @Test
    void pwmEventTriggerWorksWithPwmThreePhaseAndTriangleCarrier() {
        PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(10_000.0, 0, 0.0, 0, 0.0, 1, 0);
        SignalCalculatorTriangle tri = new SignalCalculatorTriangle(0, 1.0, 10_000.0, 0.0, 0.0, 0.5);
        pwm.initializeAtSimulationStart(1e-5);
        tri.initializeAtSimulationStart(1e-5);

        ControlTaskScheduler sched = new ControlTaskScheduler(List.of(
                new TaskConfig("on_pwm", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "PWM1", ControlBlockConfig.PWM_VALLEY, 0.0, 1, "", 0, ""),
                new TaskConfig("on_tri", ControlBlockConfig.TRIGGER_PWM_EVENT,
                        0, 0, 0, "", ControlBlockConfig.EDGE_RISING, 0.5,
                        "TRI1", ControlBlockConfig.PWM_PEAK, 0.0, 1, "", 0, "")
        ));
        sched.bindPwmSource("PWM1", pwm);
        sched.bindPwmSource("TRI1", tri);
        sched.reset(1);

        int pwmFires = 0;
        int triFires = 0;
        double dt = 1e-5; // 10 steps per 100us PWM period
        for (int k = 0; k < 50; k++) {
            double t = k * dt;
            pwm.setSimulationTime(t);
            tri.setSimulationTime(t);
            pwm.calculateYOUT(dt);
            tri.calculateYOUT(dt);
            boolean[] due = sched.evaluateDueTasks(t, new double[0][]);
            if (due[0]) {
                pwmFires++;
            }
            if (due[1]) {
                triFires++;
            }
        }
        assertEquals(5, pwmFires);
        assertEquals(5, triFires);
    }

    @Test
    void pinEdgeTriggerSupportsFallingEdgeAndDivider() {
        ControlTaskScheduler sched = new ControlTaskScheduler(List.of(
                new TaskConfig("fall_div2", ControlBlockConfig.TRIGGER_PIN_EDGE,
                        0, 0, 1, "", ControlBlockConfig.EDGE_FALLING, 0.5,
                        "", ControlBlockConfig.PWM_VALLEY, 0, 2, "", 0, "")
        ));
        sched.reset(1);
        double[][] in = {new double[]{0.0}, new double[]{0.0}};
        int fires = 0;
        double[] samples = {0, 1, 0, 1, 0, 1, 0, 1, 0};
        for (int i = 0; i < samples.length; i++) {
            in[1][0] = samples[i];
            if (sched.evaluateDueTasks(i * 1e-4, in)[0]) {
                fires++;
            }
        }
        // 4 falling edges with divider 2 => 2 fires
        assertEquals(2, fires);
    }

    @Test
    void bshWasherLockedPmsmDraftExercisesAllThreePwmModes() throws Exception {
        Path ipesPath = Path.of("..", "..", "examples", "bsh_washer_locked_pmsm", "bsh_washer_locked_pmsm.ipes")
                .toAbsolutePath().normalize();
        org.junit.jupiter.api.Assumptions.assumeTrue(
                java.nio.file.Files.exists(ipesPath),
                "Optional local BSH draft circuit not present");
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationResult res = engine.runSimulation(
                SimulationConfig.builder()
                        .circuitFile(ipesPath.toString())
                        .simulationDuration(0.015)
                        .stepWidth(5e-7)
                        .build());
        assertTrue(res.isSuccess(), "Simulation failed: " + res.getErrorMessage());
        double[] time = res.getTimeArray();
        String[] names = res.getSignalNames();
        java.util.Map<String, float[]> sigs = new java.util.HashMap<>();
        for (int i = 0; i < names.length; i++) {
            sigs.put(names[i], res.getSignalData(i));
        }
        System.out.println("BSH signals: " + java.util.Arrays.toString(names));
        float[] ghU = sigs.get("gh_u");
        float[] glU = sigs.get("gl_u");
        float[] mode = sigs.get("pwm_mode");
        float[] omega = sigs.get("M_BSH.omega_m");
        float[] iu = sigs.get("i_u");
        float[] vdc = sigs.get("v_dc");
        assertTrue(ghU != null && glU != null && mode != null && iu != null && vdc != null,
                "Missing expected signals: " + sigs.keySet());

        // Check state windows:
        // 0..2 ms: ALL 6 OFF (gh_u == 0, gl_u == 0)
        // 2.5..4.8 ms: LOW-SIDES ONLY (gh_u == 0, gl_u == 1)
        // 5.5..11.5 ms: PWM ACTIVE (both gh_u=1 and gl_u=1 occur, locked-rotor current flows, shoot-through NEVER occurs)
        // 12.5..14.8 ms: ALL 6 OFF (gh_u == 0, gl_u == 0)
        int pwmHighHits = 0;
        int pwmLowHits = 0;
        double maxAbsIu = 0.0;
        double maxAbsOmega = 0.0;
        for (int k = 0; k < time.length; k++) {
            double t = time[k];
            assertTrue(!(ghU[k] > 0.5 && glU[k] > 0.5),
                    "SHOOT-THROUGH detected at t=" + t + " (gh_u=" + ghU[k] + ", gl_u=" + glU[k] + ")");
            if (omega != null) {
                maxAbsOmega = Math.max(maxAbsOmega, Math.abs(omega[k]));
            }
            if (t >= 0.0001 && t < 0.0019) {
                assertEquals(0.0, ghU[k], 1e-6, "gh_u must be OFF in initial window at t=" + t);
                assertEquals(0.0, glU[k], 1e-6, "gl_u must be OFF in initial window at t=" + t);
            } else if (t >= 0.0021 && t < 0.0049) {
                assertEquals(0.0, ghU[k], 1e-6, "gh_u must be OFF in low-only window at t=" + t);
                assertEquals(1.0, glU[k], 1e-6, "gl_u must be ON in low-only window at t=" + t);
            } else if (t >= 0.0055 && t < 0.0115) {
                if (ghU[k] > 0.5) pwmHighHits++;
                if (glU[k] > 0.5) pwmLowHits++;
                maxAbsIu = Math.max(maxAbsIu, Math.abs(iu[k]));
            } else if (t >= 0.0121 && t < 0.0149) {
                assertEquals(0.0, ghU[k], 1e-6, "gh_u must be OFF in final window at t=" + t);
                assertEquals(0.0, glU[k], 1e-6, "gl_u must be OFF in final window at t=" + t);
            }
        }
        System.out.printf("BSH results: pwmHighHits=%d pwmLowHits=%d maxAbsIu=%.3f A maxAbsOmega=%.6f rad/s vdc_end=%.2f V%n",
                pwmHighHits, pwmLowHits, maxAbsIu, maxAbsOmega, vdc[vdc.length - 1]);
        assertTrue(pwmHighHits > 10 && pwmLowHits > 10, "PWM must toggle both high and low sides");
        assertTrue(maxAbsIu > 0.1, "Locked-rotor test excitation must produce measurable phase current, got " + maxAbsIu);
        assertTrue(maxAbsOmega < 1e-3, "Rotor must stay rigidly locked, got max |omega|=" + maxAbsOmega);
    }

    @Test
    void pwmThreePhaseSupportsAllOffLowOnlyWithDeadTimeAndPercentDuty() {
        double dt = 1e-6;
        PwmThreePhaseCalculator pwm = new PwmThreePhaseCalculator(
                10_000.0,
                PwmThreePhaseCalculator.CARRIER_CENTER_ALIGNED,
                2e-6, // 2 us dead-time
                PwmThreePhaseCalculator.SAMPLE_VALLEY,
                0.0,
                1,
                PwmThreePhaseCalculator.UPDATE_IMMEDIATE,
                0.75,
                PwmThreePhaseCalculator.COMPARE_ACTIVE_HIGH,
                PwmThreePhaseCalculator.DUTY_SCALE_PERCENT);
        pwm._inputSignal[0] = new double[]{80.0}; // 80%
        pwm._inputSignal[1] = new double[]{50.0}; // 50%
        pwm._inputSignal[2] = new double[]{20.0}; // 20%
        pwm._inputSignal[3] = new double[]{0.0};  // Initial: ALL OFF
        pwm.initializeAtSimulationStart(dt);

        // Initial state (mode 0): all 6 switches strictly OFF
        pwm.setSimulationTime(0.0);
        pwm.calculateYOUT(dt);
        for (int out = 0; out < 6; out++) {
            assertEquals(0.0, pwm._outputSignal[out][0], 1e-12, "switch " + out + " must be OFF at startup");
        }

        // Switch to PWM active (mode 1) at valley (carrier = 0, so 80%/50%/20% all demand high-side ON)
        pwm._inputSignal[3][0] = 1.0;
        pwm.setSimulationTime(1e-6);
        pwm.calculateYOUT(dt);
        // Dead-time blanking: high-side not ON yet on first step
        assertEquals(0.0, pwm._outputSignal[0][0], 1e-12);
        // After 2 us dead-time, all high-sides are ON
        pwm.setSimulationTime(2e-6);
        pwm.calculateYOUT(dt);
        pwm.setSimulationTime(3e-6);
        pwm.calculateYOUT(dt);
        assertEquals(1.0, pwm._outputSignal[0][0], 1e-12);
        assertEquals(0.0, pwm._outputSignal[1][0], 1e-12);

        // Switch directly from PWM active to static low-sides ON (mode 2):
        // High sides MUST drop immediately; low sides MUST wait 2 us dead-time before turning ON!
        pwm._inputSignal[3][0] = 2.0;
        pwm.setSimulationTime(4e-6);
        pwm.calculateYOUT(dt);
        assertEquals(0.0, pwm._outputSignal[0][0], 1e-12, "GH_U must drop immediately");
        assertEquals(0.0, pwm._outputSignal[1][0], 1e-12, "GL_U must blank during dead-time");
        assertEquals(0.0, pwm._outputSignal[2][0], 1e-12, "GH_V must drop immediately");
        assertEquals(0.0, pwm._outputSignal[4][0], 1e-12, "GH_W must drop immediately");

        pwm.setSimulationTime(5e-6);
        pwm.calculateYOUT(dt);
        pwm.setSimulationTime(6e-6);
        pwm.calculateYOUT(dt);
        assertEquals(0.0, pwm._outputSignal[0][0], 1e-12);
        assertEquals(1.0, pwm._outputSignal[1][0], 1e-12, "GL_U must be ON after dead-time");
        assertEquals(0.0, pwm._outputSignal[2][0], 1e-12);
        assertEquals(1.0, pwm._outputSignal[3][0], 1e-12, "GL_V must be ON after dead-time");
        assertEquals(0.0, pwm._outputSignal[4][0], 1e-12);
        assertEquals(1.0, pwm._outputSignal[5][0], 1e-12, "GL_W must be ON after dead-time");

        // Switch back to ALL OFF (mode 0)
        pwm._inputSignal[3][0] = 0.0;
        pwm.setSimulationTime(7e-6);
        pwm.calculateYOUT(dt);
        for (int out = 0; out < 6; out++) {
            assertEquals(0.0, pwm._outputSignal[out][0], 1e-12, "switch " + out + " must return OFF");
        }
    }

    @Test
    void closedLoopBuckExampleRegulatesTo12VWithMultiTaskScriptBlock() throws Exception {
        Path ipesPath = Path.of("..", "..", "examples", "closed_loop_buck.ipes").toAbsolutePath().normalize();
        CircuitModel model = new CircuitFileParser().parse(ipesPath.toString());
        CircuitModel.ComponentData mcu = model.getControlComponents().stream()
                .filter(c -> "CTRL_MCU".equals(c.getName()))
                .findFirst()
                .orElseThrow();
        ControlBlockConfig parsedCfg = ControlBlockConfig.fromJson(
                String.valueOf(mcu.getParameters().getOrDefault(ControlBlockConfig.NAMED_PARAM_KEY, "")));
        assertEquals(2, parsedCfg.tasks().size(), "CTRL_MCU must persist 2 scheduled tasks");
        assertEquals("voltage_pi", parsedCfg.tasks().get(0).name());
        assertEquals("pwm_mod", parsedCfg.tasks().get(1).name());

        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        SimulationConfig config = SimulationConfig.builder()
                .circuitFile(ipesPath.toString())
                .build();
        SimulationResult result = engine.runSimulation(config);
        assertTrue(result.isSuccess(), "Simulation failed: " + result.getErrorMessage());
        String[] names = result.getSignalNames();
        int sigIdx = -1;
        for (int i = 0; i < names.length; i++) {
            if ("v_out_scope".equals(names[i])) {
                sigIdx = i;
                break;
            }
        }
        assertTrue(sigIdx >= 0, "v_out_scope signal must exist, got: " + List.of(names));
        float[] vOut = result.getSignalData(sigIdx);
        assertTrue(vOut != null && vOut.length > 100, "v_out_scope signal must exist");
        int tailStart = (int) (vOut.length * 0.8);
        double sum = 0.0;
        for (int i = tailStart; i < vOut.length; i++) {
            sum += vOut[i];
        }
        double mean = sum / (vOut.length - tailStart);
        assertEquals(12.0, mean, 1.5, "closed_loop_buck steady-state mean output should regulate near 12 V, got " + mean);
    }

    @Test
    void allMigratedScriptExamplesSimulateCleanly() throws Exception {
        record Expect(String file, String signal, double tailFrac, double minMean, double maxMean) {}
        List<Expect> checks = List.of(
                new Expect("closed_loop_buck.ipes", "v_out_scope", 0.5, 11.0, 13.0),
                new Expect("pfc_boost.ipes", "v_dc_meas", 0.6, 48.0, 52.0),
                new Expect("dc_motor_closed_loop_cascade.ipes", "M1.omega_m", 0.2, 185.0, 215.0),
                new Expect("asm_closed_loop_slip_speed.ipes", "M1.omega_m", 0.2, 112.0, 128.0),
                new Expect("asm_open_loop_vf_inverter.ipes", "f_cmd", 0.2, 39.0, 41.0),
                new Expect("eesm_closed_loop_field_foc.ipes", "M1.omega_m", 0.2, 114.0, 126.0),
                new Expect("pmsm_closed_loop_foc_sensored.ipes", "M1.omega_m", 0.2, 114.0, 126.0),
                new Expect("pmsm_closed_loop_foc_sensorless.ipes", "w_est", 0.2, 142.0, 158.0),
                new Expect("pmsm_open_loop_vf.ipes", "M1.omega_m", 0.2, 92.0, 108.0),
                new Expect("synrm_closed_loop_mtpa.ipes", "M1.omega_m", 0.2, 114.0, 126.0),
                new Expect("synrm_open_loop_reluctance.ipes", "M1.omega_m", 0.2, 92.0, 108.0),
                new Expect("universal_motor_ac_triac.ipes", "M1.omega_m", 0.2, 40.0, 500.0)
        );
        HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
        List<String> failures = new java.util.ArrayList<>();
        for (Expect ex : checks) {
            Path ipesPath = Path.of("..", "..", "examples", ex.file()).toAbsolutePath().normalize();
            String ipesText = java.nio.file.Files.readString(ipesPath);
            double tDur = parseIpesDouble(ipesText, "tDURATION", 0.02);
            double dt = parseIpesDouble(ipesText, "dt", 1e-6);
            SimulationResult res = engine.runSimulation(
                    SimulationConfig.builder()
                            .circuitFile(ipesPath.toString())
                            .simulationDuration(tDur)
                            .stepWidth(dt)
                            .build());
            if (!res.isSuccess()) {
                failures.add(ex.file() + " FAILED: " + res.getErrorMessage());
                continue;
            }
            String[] names = res.getSignalNames();
            int idx = -1;
            for (int i = 0; i < names.length; i++) {
                if (ex.signal().equals(names[i])) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                failures.add(ex.file() + " missing " + ex.signal() + " in " + List.of(names));
                continue;
            }
            float[] data = res.getSignalData(idx);
            int start = (int) (data.length * (1.0 - ex.tailFrac()));
            double sum = 0.0;
            boolean finite = true;
            for (int i = start; i < data.length; i++) {
                if (!Float.isFinite(data[i])) {
                    finite = false;
                    break;
                }
                sum += data[i];
            }
            double mean = sum / (data.length - start);
            System.out.printf("EXAMPLE %-38s %-12s mean=%.4f (expect [%.2f, %.2f])%n",
                    ex.file(), ex.signal(), mean, ex.minMean(), ex.maxMean());
            if (!finite || mean < ex.minMean() || mean > ex.maxMean()) {
                failures.add(ex.file() + " " + ex.signal() + " mean=" + mean
                        + " outside [" + ex.minMean() + ", " + ex.maxMean() + "]");
            }
        }
        assertTrue(failures.isEmpty(), "Failures:\n" + String.join("\n", failures));
    }

    private static double parseIpesDouble(String text, String key, double fallback) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?m)^" + java.util.regex.Pattern.quote(key) + "\\s+([0-9eE.+\\-]+)")
                .matcher(text);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
