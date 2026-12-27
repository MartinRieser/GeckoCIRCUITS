package gecko.mcp;

import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for electric motor drive authoring, validation, signal
 * discovery, and headless simulation through the MCP server stack.
 */
class MotorDriveMcpTest {

    @Test
    void avgInverterAndPmsmBindSignalsAndCompileAndSimulate(@TempDir Path tempDir) throws Exception {
        Path out = tempDir.resolve("pmsm_20v_foc.ipes");
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.05, "dt", 2e-5, "solver", 1),
                "components", List.of(
                        Map.of("name", "V_DC", "type", "DC_VOLTAGE", "nodes", List.of("dc_p", "0"),
                                "parameters", Map.of("voltage", 20.0)),
                        Map.of("name", "INV", "type", "AVG_INVERTER",
                                "nodes", List.of("dc_p", "0", "u_inv", "v_inv", "w_inv"),
                                "parameters", Map.of("r_on", 1e-3, "duty_signals", List.of("d_u", "d_v", "d_w"))),
                        Map.of("name", "R_SH_U", "type", "RESISTOR", "nodes", List.of("u_inv", "u_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_SH_V", "type", "RESISTOR", "nodes", List.of("v_inv", "v_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "R_SH_W", "type", "RESISTOR", "nodes", List.of("w_inv", "w_m"),
                                "parameters", Map.of("resistance", 1e-3)),
                        Map.of("name", "M1", "type", "PMSM_MOTOR", "nodes", List.of("u_m", "v_m", "w_m"),
                                "parameters", Map.of(
                                        "flux_linkage", 0.008, "friction", 1e-5, "inertia", 2e-5,
                                        "pole_pairs", 7.0, "rs", 0.08, "ld", 120e-6, "lq", 120e-6))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "AM_U", "type", "AMMETER", "target_component", "R_SH_U", "signal_name", "i_u"),
                                Map.of("name", "AM_V", "type", "AMMETER", "target_component", "R_SH_V", "signal_name", "i_v"),
                                Map.of("name", "MP_TH", "type", "MOTOR_PROBE", "target_component", "M1",
                                        "signal_key", "theta_m", "signal_name", "th_m"),
                                Map.of("name", "MP_W", "type", "MOTOR_PROBE", "target_component", "M1",
                                        "signal_key", "omega_m", "signal_name", "w_m_fb")),
                        "script_blocks", List.of(Map.of(
                                "name", "FOC_CTRL",
                                "in_signals", List.of("i_u", "i_v", "th_m", "w_m_fb"),
                                "out_signals", List.of("d_u", "d_v", "d_w"),
                                "static_variables", "double int_w = 0.0; double int_d = 0.0; double int_q = 0.0;",
                                "code", "double ia = xIN[0]; double ib = xIN[1]; double th_e = 7.0 * xIN[2]; "
                                        + "double ct = cos(th_e); double st = sin(th_e); "
                                        + "double ial = ia; double ibe = (ia + 2.0 * ib) * 0.5773502691896258; "
                                        + "double id = ial * ct + ibe * st; double iq = -ial * st + ibe * ct; "
                                        + "double w_err = 100.0 - xIN[3]; double iq_u = 0.02 * w_err + int_w; "
                                        + "double iq_ref = max(-6.0, min(6.0, iq_u)); "
                                        + "if (iq_u == iq_ref) { int_w = max(-6.0, min(6.0, int_w + 0.4 * w_err * dt)); } "
                                        + "double v_lim = 20.0 * 0.5773502691896258; "
                                        + "double ed = -id; double eq = iq_ref - iq; "
                                        + "double vd = 0.19 * ed + int_d - (7.0 * xIN[3]) * 1.2e-4 * iq; "
                                        + "double vq = 0.19 * eq + int_q + (7.0 * xIN[3]) * (1.2e-4 * id + 0.008); "
                                        + "double vm = sqrt(vd * vd + vq * vq); "
                                        + "if (vm > v_lim && vm > 1e-9) { double s = v_lim / vm; vd = vd * s; vq = vq * s; } "
                                        + "else { int_d = max(-v_lim, min(v_lim, int_d + 125.0 * ed * dt)); int_q = max(-v_lim, min(v_lim, int_q + 125.0 * eq * dt)); } "
                                        + "double val = vd * ct - vq * st; double vbe = vd * st + vq * ct; "
                                        + "double va = val; double vb = -0.5 * val + 0.8660254037844386 * vbe; "
                                        + "double vc = -0.5 * val - 0.8660254037844386 * vbe; "
                                        + "double vhi = max(va, max(vb, vc)); double vlo = min(va, min(vb, vc)); double v0 = -0.5 * (vhi + vlo); "
                                        + "yOUT[0] = max(0.0, min(1.0, 0.5 + (va + v0) / 20.0)); "
                                        + "yOUT[1] = max(0.0, min(1.0, 0.5 + (vb + v0) / 20.0)); "
                                        + "yOUT[2] = max(0.0, min(1.0, 0.5 + (vc + v0) / 20.0)); return yOUT;"))));

        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        assertNull(created.get("warnings"), () -> "Unexpected build warnings: " + created.get("warnings"));

        CircuitModel model = new CircuitFileParser().parse(
                new ByteArrayInputStream(Files.readAllBytes(out)), "pmsm_20v_foc.ipes");
        CircuitModel.ComponentData inv = model.getCircuitComponents().stream()
                .filter(c -> "INV".equals(c.getName())).findFirst().orElseThrow();
        String[] invStrings = inv.getParameterStrings();
        assertEquals("d_u", invStrings[0]);
        assertEquals("d_v", invStrings[1]);
        assertEquals("d_w", invStrings[2]);

        CircuitModel.ComponentData mpTh = model.getControlComponents().stream()
                .filter(c -> "MP_TH".equals(c.getName())).findFirst().orElseThrow();
        assertEquals(62, mpTh.getType());
        assertEquals("M1.theta_m", mpTh.getParameterStrings()[0]);

        Map<String, Object> report = CircuitValidator.validate(out);
        assertEquals(Boolean.TRUE, report.get("valid"), () -> "Compile check failed: " + report);

        Set<String> sigNames = RunOptions.listSignals(out, Map.of()).stream()
                .map(s -> String.valueOf(s.get("name"))).collect(Collectors.toSet());
        assertTrue(sigNames.contains("M1.omega_m"));
        assertTrue(sigNames.contains("M1.Te"));
        assertTrue(sigNames.contains("M1.T_stator_w"));
        assertTrue(sigNames.contains("M1.fault_overtemp"));

        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(out, Map.of(
                "duration", 0.05, "dt", 2e-5, "solver", 1, "signals", List.of("M1.omega_m", "M1.Te", "d_u", "th_m", "w_m_fb")));
        List<Double> omega = csv.columns().get("M1.omega_m");
        assertNotNull(omega);
        assertFalse(omega.isEmpty());
        assertTrue(omega.get(omega.size() - 1) > 20.0,
                "omega[0]=" + omega.get(0) + ", mid=" + omega.get(omega.size() / 2)
                        + ", end=" + omega.get(omega.size() - 1)
                        + ", du[1]=" + csv.columns().get("d_u").get(1)
                        + ", th[10]=" + csv.columns().get("th_m").get(10)
                        + ", wm_fb[10]=" + csv.columns().get("w_m_fb").get(10)
                        + ", wm_fb_end=" + csv.columns().get("w_m_fb").get(omega.size() - 1));
    }

    @Test
    void supportsFourPinStarNeutralAndEncoderBindingAndNativePi(@TempDir Path tempDir) throws Exception {
        Path out = tempDir.resolve("pmsm_4pin_enc.ipes");
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "components", List.of(
                        Map.of("name", "V_A", "type", "DC_VOLTAGE", "nodes", List.of("a", "0"),
                                "parameters", Map.of("voltage", 12.0)),
                        Map.of("name", "M1", "type", "PMSM_MOTOR", "nodes", List.of("a", "0", "0", "0"),
                                "parameters", Map.of("winding_connection", 1.0))),
                "control", Map.of(
                        "blocks", List.of(
                                Map.of("name", "ENC1", "type", "ENCODER",
                                        "parameters", Map.of("machine_name", "M1", "ppr", 1024.0)),
                                Map.of("name", "PI_SPD", "type", "PI",
                                        "in_signals", List.of("err"),
                                        "out_signals", List.of("u_out"),
                                        "parameters", Map.of("kp", 0.5, "ti", 0.01, "y_min", -10.0, "y_max", 10.0)))));

        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));
        assertNull(created.get("warnings"), () -> "Unexpected build warnings: " + created.get("warnings"));

        CircuitModel model = new CircuitFileParser().parse(
                new ByteArrayInputStream(Files.readAllBytes(out)), "pmsm_4pin_enc.ipes");
        CircuitModel.ComponentData enc = model.getControlComponents().stream()
                .filter(c -> "ENC1".equals(c.getName())).findFirst().orElseThrow();
        assertEquals(1061, enc.getType());
        assertEquals("M1", enc.getParameterStrings()[0]);

        CircuitModel.ComponentData pi = model.getControlComponents().stream()
                .filter(c -> "PI_SPD".equals(c.getName())).findFirst().orElseThrow();
        assertEquals(1007, pi.getType(), "1-input PI must remain native CTRL_PI (1007), not ScriptBlock");
    }

    @Test
    void avgInverterEnableToggleUpdatesMatrixAAndBlocksCurrent(@TempDir Path tempDir) throws Exception {
        Path out = tempDir.resolve("avg_inv_enable_toggle.ipes");
        Map<String, Object> spec = Map.of(
                "output_path", out.toString(),
                "simulation", Map.of("duration", 0.006, "dt", 1e-5, "solver", 0),
                "components", List.of(
                        Map.of("name", "V_DC", "type", "DC_VOLTAGE", "nodes", List.of("dc_p", "0"),
                                "parameters", Map.of("voltage", 100.0)),
                        Map.of("name", "INV", "type", "AVG_INVERTER",
                                "nodes", List.of("dc_p", "0", "u_inv", "v_inv", "w_inv"),
                                "parameters", Map.of("r_on", 0.1,
                                        "duty_signals", List.of("d_u", "d_v", "d_w"),
                                        "enable_signal", "inv_en")),
                        Map.of("name", "R_U", "type", "RESISTOR", "nodes", List.of("u_inv", "n_star"),
                                "parameters", Map.of("resistance", 10.0)),
                        Map.of("name", "R_V", "type", "RESISTOR", "nodes", List.of("v_inv", "n_star"),
                                "parameters", Map.of("resistance", 10.0)),
                        Map.of("name", "R_W", "type", "RESISTOR", "nodes", List.of("w_inv", "n_star"),
                                "parameters", Map.of("resistance", 10.0))),
                "control", Map.of(
                        "probes", List.of(
                                Map.of("name", "AM_U", "type", "AMMETER", "target_component", "R_U", "signal_name", "i_u")),
                        "script_blocks", List.of(Map.of(
                                "name", "CTRL",
                                "in_signals", List.of(),
                                "out_signals", List.of("d_u", "d_v", "d_w", "inv_en"),
                                "code", "yOUT[0] = 0.8; yOUT[1] = 0.2; yOUT[2] = 0.5; "
                                        + "yOUT[3] = (t >= 0.002 && t < 0.004) ? 0.0 : 1.0; return yOUT;"))));

        Map<String, Object> created = CircuitBuilder.create(spec);
        assertEquals("CREATED", created.get("status"));

        // Verify enable_signal actually bound to parameterStrings[3]
        CircuitModel model = new CircuitFileParser().parse(
                new ByteArrayInputStream(Files.readAllBytes(out)), "avg_inv_enable_toggle.ipes");
        CircuitModel.ComponentData inv = model.getCircuitComponents().stream()
                .filter(c -> "INV".equals(c.getName())).findFirst().orElseThrow();
        assertEquals("inv_en", inv.getParameterStrings()[3], "enable_signal must bind to parameterStrings[3]");

        SimulationService.ParsedCsv csv = SimulationService.simulateToCsv(out, Map.of(
                "duration", 0.006, "dt", 1e-5, "solver", 0, "signals", List.of("i_u", "inv_en")));
        List<Double> time = csv.columns().get("time");
        List<Double> iu = csv.columns().get("i_u");
        assertNotNull(iu);

        double maxOn1 = 0.0, maxOff = 0.0, maxOn2 = 0.0;
        for (int i = 0; i < time.size(); i++) {
            double t = time.get(i);
            double ai = Math.abs(iu.get(i));
            if (t >= 0.0005 && t < 0.0019) maxOn1 = Math.max(maxOn1, ai);
            else if (t >= 0.0022 && t < 0.0038) maxOff = Math.max(maxOff, ai);
            else if (t >= 0.0042 && t < 0.0058) maxOn2 = Math.max(maxOn2, ai);
        }
        assertTrue(maxOn1 > 2.0, "Expected significant current when enabled (window 1), got " + maxOn1);
        assertTrue(maxOff < 1e-2, "Expected near-zero current when disabled (r_on->1e6 in Matrix A), got " + maxOff);
        assertTrue(maxOn2 > 2.0, "Expected current to resume when re-enabled (window 2), got " + maxOn2);
    }
}
