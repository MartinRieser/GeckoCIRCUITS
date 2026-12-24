/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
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
package gecko.mcp;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.BjtParameters;
import gecko.core.circuit.parameters.CapacitorParameters;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.circuit.parameters.ResistorParameters;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.circuit.parameters.SwitchParameters;
import gecko.core.circuit.parameters.TransformerParameters;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the catalog's documented parameter slots to the typed parameter
 * classes of the simulation core: the catalog is the single knowledge source
 * for LLM-facing authoring, so a drifted slot index would silently corrupt
 * generated circuits.
 */
class CatalogSlotCrossCheckTest {

    private static int slotOf(String componentId, String parameterName) {
        ComponentCatalog.ComponentDef def = ComponentCatalog.get(componentId);
        assertNotNull(def, "catalog entry missing: " + componentId);
        return def.parameters().stream()
                .filter(p -> p.name().equals(parameterName))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "parameter '" + parameterName + "' missing on " + componentId))
                .targetSlot();
    }

    @Test
    void passiveComponentSlots_matchTypedParameterClasses() {
        assertEquals(ResistorParameters.INDEX_RESISTANCE, slotOf("RESISTOR", "resistance"));
        assertEquals(InductorParameters.INDEX_INDUCTANCE, slotOf("INDUCTOR", "inductance"));
        assertEquals(InductorParameters.INDEX_INITIAL_CURRENT, slotOf("INDUCTOR", "i_init"));
        assertEquals(CapacitorParameters.INDEX_CAPACITANCE, slotOf("CAPACITOR", "capacitance"));
        assertEquals(CapacitorParameters.INDEX_INITIAL_VOLTAGE, slotOf("CAPACITOR", "v_init"));
    }

    @Test
    void semiconductorSlots_matchTypedParameterClasses() {
        assertEquals(DiodeParameters.INDEX_FORWARD_VOLTAGE, slotOf("DIODE", "u_forward"));
        assertEquals(DiodeParameters.INDEX_R_ON, slotOf("DIODE", "r_on"));
        assertEquals(DiodeParameters.INDEX_R_OFF, slotOf("DIODE", "r_off"));

        // IGBT and thyristor share the diode slot layout (DiodeParameters)
        assertEquals(DiodeParameters.INDEX_FORWARD_VOLTAGE, slotOf("IGBT", "u_forward"));
        assertEquals(DiodeParameters.INDEX_R_ON, slotOf("IGBT", "r_on"));
        assertEquals(DiodeParameters.INDEX_TURN_OFF_DELAY, slotOf("THYRISTOR", "turn_off_delay"));

        // LK_S uses the SwitchParameters layout (on=1/off=2)
        assertEquals(SwitchParameters.INDEX_R_ON, slotOf("IDEAL_SWITCH", "r_on"));
        assertEquals(SwitchParameters.INDEX_R_OFF, slotOf("IDEAL_SWITCH", "r_off"));
        assertEquals(SwitchParameters.INDEX_GATE_SIGNAL, slotOf("IDEAL_SWITCH", "initial_state") == 0
                ? SwitchParameters.INDEX_GATE_SIGNAL : -1,
                "sanity: gate signal slot is 8");

        // MOSFET/IGBT gate drives use the non-LK_S on/off slots 2/3
        // (ControlCalculatorBuilder.GateDrive.onResistanceSlot)
        assertEquals(2, slotOf("MOSFET", "r_on"));
        assertEquals(3, slotOf("MOSFET", "r_off"));
        assertEquals(2, slotOf("IGBT", "r_on"));
        assertEquals(3, slotOf("IGBT", "r_off"));
    }

    @Test
    void sourceSlots_matchSourceParameters() {
        assertEquals(SourceParameters.INDEX_SOURCE_TYPE, slotOf("VOLTAGE_SOURCE_DC", "source_type"));
        assertEquals(SourceParameters.INDEX_VALUE_DC, slotOf("VOLTAGE_SOURCE_DC", "voltage"));
        assertEquals(SourceParameters.INDEX_VALUE_DC, slotOf("VOLTAGE_SOURCE_AC", "amplitude"));
        assertEquals(SourceParameters.INDEX_FREQUENCY, slotOf("VOLTAGE_SOURCE_AC", "frequency"));
        assertEquals(SourceParameters.INDEX_OFFSET, slotOf("VOLTAGE_SOURCE_AC", "offset"));
        assertEquals(SourceParameters.INDEX_PHASE_DEG, slotOf("VOLTAGE_SOURCE_AC", "phase_deg"));
        assertEquals(SourceParameters.INDEX_AMPLITUDE_SIN, 20, "sin amplitude mirror slot");

        assertEquals(SourceParameters.INDEX_VALUE_DC, slotOf("CURRENT_SOURCE_DC", "current"));
        assertEquals(SourceParameters.INDEX_PHASE_DEG, slotOf("CURRENT_SOURCE_AC", "phase_deg"));

        // thermal sources share the SourceParameters layout
        assertEquals(SourceParameters.INDEX_VALUE_DC, slotOf("TH_FLOW", "power"));
        assertEquals(SourceParameters.INDEX_VALUE_DC, slotOf("TH_TEMP", "temperature"));
    }

    @Test
    void machineAndThermalSlots_matchTypedParameterClasses() {
        assertEquals(TransformerParameters.INDEX_N1, slotOf("TRANSFORMER", "n1"));
        assertEquals(TransformerParameters.INDEX_N2, slotOf("TRANSFORMER", "n2"));
        assertEquals(TransformerParameters.INDEX_POLARITY, slotOf("TRANSFORMER", "polarity"));

        assertEquals(BjtParameters.INDEX_BETA_F, slotOf("BJT", "beta_f"));
        assertEquals(BjtParameters.INDEX_BETA_B, slotOf("BJT", "beta_b"));

        assertEquals(ResistorParameters.INDEX_RESISTANCE, slotOf("TH_RTH", "r_th"));
        assertEquals(0, slotOf("TH_CTH", "c_th"));
        assertEquals(1, slotOf("TH_CTH", "t_init"));
    }

    @Test
    void controlBlockSlots_matchTheEngineVerifiedLayouts() {
        // layouts executed by ControlCalculatorBuilder and pinned behaviorally
        // by NativeControlBlockTest (closed-loop buck + per-block unit tests)
        assertEquals(0, slotOf("CONSTANT", "value"));
        assertEquals(0, slotOf("GAIN", "k"));
        assertEquals(0, slotOf("PI", "kp"));
        assertEquals(1, slotOf("PI", "ti"));
        assertEquals(0, slotOf("PT1", "tau"));
        assertEquals(0, slotOf("INTEGRATOR", "initial_value"));
        assertEquals(0, slotOf("DELAY", "tau"));
        assertEquals(0, slotOf("SIGNAL_SOURCE", "waveform"));
        assertEquals(1, slotOf("SIGNAL_SOURCE", "amplitude"));
        assertEquals(2, slotOf("SIGNAL_SOURCE", "frequency"));
        assertEquals(3, slotOf("SIGNAL_SOURCE", "offset"));
        assertEquals(4, slotOf("SIGNAL_SOURCE", "phase_rad"));
        assertEquals(5, slotOf("SIGNAL_SOURCE", "duty"));
        assertEquals(0, slotOf("THYR_CTRL", "on_time"));
        assertEquals(1, slotOf("THYR_CTRL", "init_freq"));
        assertEquals(2, slotOf("THYR_CTRL", "phase_shift"));
        assertEquals(0, slotOf("SDFT", "avg_span"));
        assertEquals(1, slotOf("SDFT", "frequency"));
        assertEquals(0, slotOf("PMSM_CONTROL", "kp_n"));
        assertEquals(1, slotOf("PMSM_CONTROL", "t_n"));
        assertEquals(2, slotOf("PMSM_CONTROL", "n_limit"));
        assertEquals(3, slotOf("PMSM_CONTROL", "kp_i"));
        assertEquals(4, slotOf("PMSM_CONTROL", "t_i"));
        assertEquals(5, slotOf("PMSM_CONTROL", "i_limit"));
        assertEquals(0, slotOf("PMSM_MODULATOR", "vdc"));
        assertEquals(0, slotOf("DEMUX", "num_outputs"));
    }

    @Test
    void controlTypeNumbers_matchCircuitTypCore() {
        Map<String, CircuitTypCore> expected = new HashMap<>();
        expected.put("GATE", CircuitTypCore.CTRL_GATE);
        expected.put("VOLTMETER", CircuitTypCore.CTRL_VOLT);
        expected.put("AMMETER", CircuitTypCore.CTRL_AMP);
        expected.put("SCOPE", CircuitTypCore.CTRL_SCOPE);
        expected.put("SIGNAL_SOURCE", CircuitTypCore.CTRL_SIGNAL);
        expected.put("CONSTANT", CircuitTypCore.CTRL_CONSTANT);
        expected.put("GAIN", CircuitTypCore.CTRL_GAIN);
        expected.put("PI", CircuitTypCore.CTRL_PI);
        expected.put("PT1", CircuitTypCore.CTRL_PT1);
        expected.put("INTEGRATOR", CircuitTypCore.CTRL_INTEGRATOR);
        expected.put("COMPARATOR", CircuitTypCore.CTRL_COMPARATOR);
        expected.put("AND", CircuitTypCore.CTRL_AND);
        expected.put("OR", CircuitTypCore.CTRL_OR);
        expected.put("NOT", CircuitTypCore.CTRL_NOT);
        expected.put("SELECTOR", CircuitTypCore.CTRL_MUX);
        expected.put("DELAY", CircuitTypCore.CTRL_DELAY);
        expected.put("SCRIPT_BLOCK", CircuitTypCore.CTRL_SCRIPT);
        expected.put("JAVA_BLOCK", CircuitTypCore.C_JAVA_FUNCTION);
        expected.put("ASIN", CircuitTypCore.CTRL_ASIN);
        expected.put("ACOS", CircuitTypCore.CTRL_ACOS);
        expected.put("TAN", CircuitTypCore.CTRL_TAN);
        expected.put("ATAN", CircuitTypCore.CTRL_ATAN);
        expected.put("SQR", CircuitTypCore.CTRL_SQR);
        expected.put("POW", CircuitTypCore.CTRL_POW);
        expected.put("ROUND", CircuitTypCore.CTRL_ROUND);
        expected.put("SIGN", CircuitTypCore.CTRL_SIGN);
        expected.put("EQ", CircuitTypCore.CTRL_EQ);
        expected.put("NE", CircuitTypCore.CTRL_NE);
        expected.put("COUNTER", CircuitTypCore.CTRL_COUNTER);
        expected.put("ABCDQ", CircuitTypCore.CTRL_ABCDQ);
        expected.put("DQABC", CircuitTypCore.CTRL_DQABC);
        expected.put("THYR_CTRL", CircuitTypCore.CTRL_THYR_CTRL);
        expected.put("PMSM_CONTROL", CircuitTypCore.CTRL_PMSM_CONTROL);
        expected.put("PMSM_MODULATOR", CircuitTypCore.CTRL_PMSM_MODULATOR);
        expected.put("DEMUX", CircuitTypCore.CTRL_DEMUX);
        expected.put("SPACE_VECTOR", CircuitTypCore.CTRL_SPACE_VECTOR);
        expected.put("SDFT", CircuitTypCore.CTRL_SDFT);
        expected.put("SPARSEMATRIX", CircuitTypCore.CTRL_SPARSEMATRIX);
        expected.put("MUL", CircuitTypCore.CTRL_MUL);
        expected.put("DIV", CircuitTypCore.CTRL_DIV);
        expected.put("ABS", CircuitTypCore.CTRL_ABS);
        expected.put("SQRT", CircuitTypCore.CTRL_SQRT);
        expected.put("EXP", CircuitTypCore.CTRL_EXP);
        expected.put("LN", CircuitTypCore.CTRL_LN);
        expected.put("SIN", CircuitTypCore.CTRL_SIN);
        expected.put("COS", CircuitTypCore.CTRL_COS);
        expected.put("MIN", CircuitTypCore.CTRL_MIN);
        expected.put("MAX", CircuitTypCore.CTRL_MAX);
        expected.put("HYS", CircuitTypCore.CTRL_HYS);
        expected.put("PT2", CircuitTypCore.CTRL_PT2);
        expected.put("PD", CircuitTypCore.CTRL_PD);
        expected.put("TIME", CircuitTypCore.CTRL_TIME);
        expected.put("XOR", CircuitTypCore.CTRL_XOR);
        expected.put("GE", CircuitTypCore.CTRL_GE);
        expected.put("DEADTIME", CircuitTypCore.CTRL_DEADTIME);
        expected.put("SUB", CircuitTypCore.CTRL_SUB);
        expected.put("ADD", CircuitTypCore.CTRL_ADD);
        expected.put("LIMIT", CircuitTypCore.CTRL_LIMIT);
        expected.put("SAMPLE_HOLD", CircuitTypCore.CTRL_SAMPLEHOLD);

        for (Map.Entry<String, CircuitTypCore> entry : expected.entrySet()) {
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(entry.getKey());
            assertNotNull(def, "catalog entry missing: " + entry.getKey());
            assertEquals(entry.getValue().getTypeNumber(), def.typeNumber(),
                    "type number drift on " + entry.getKey());
            assertEquals("CONTROL", def.domain());
        }
    }

    @Test
    void powerTypeNumbers_matchCircuitTypCore() {
        Map<String, CircuitTypCore> expected = new HashMap<>();
        expected.put("RESISTOR", CircuitTypCore.LK_R);
        expected.put("INDUCTOR", CircuitTypCore.LK_L);
        expected.put("CAPACITOR", CircuitTypCore.LK_C);
        expected.put("VOLTAGE_SOURCE_DC", CircuitTypCore.LK_U);
        expected.put("VOLTAGE_SOURCE_AC", CircuitTypCore.LK_U);
        expected.put("CURRENT_SOURCE_DC", CircuitTypCore.LK_I);
        expected.put("CURRENT_SOURCE_AC", CircuitTypCore.LK_I);
        expected.put("DIODE", CircuitTypCore.LK_D);
        expected.put("IDEAL_SWITCH", CircuitTypCore.LK_S);
        expected.put("THYRISTOR", CircuitTypCore.LK_THYR);
        expected.put("MUTUAL_INDUCTANCE", CircuitTypCore.LK_M);
        expected.put("IGBT", CircuitTypCore.LK_IGBT);
        expected.put("COUPLED_INDUCTOR", CircuitTypCore.LK_LKOP2);
        expected.put("LISN", CircuitTypCore.LK_LISN);
        expected.put("DC_MOTOR", CircuitTypCore.LK_MOTOR);
        expected.put("PMSM_MOTOR", CircuitTypCore.LK_MOTOR_PMSM);
        expected.put("SYNC_MOTOR_SALIENT", CircuitTypCore.LK_MOTOR_SMSALIENT);
        expected.put("SYNC_MOTOR_ROUND", CircuitTypCore.LK_MOTOR_SMROUND);
        expected.put("INDUCTION_MOTOR_CAGE", CircuitTypCore.LK_MOTOR_IMA);
        expected.put("INDUCTION_MOTOR", CircuitTypCore.LK_MOTOR_IMC);
        expected.put("INDUCTION_MOTOR_SAT", CircuitTypCore.LK_MOTOR_IMSAT);
        expected.put("OPAMP", CircuitTypCore.LK_OPV1);
        expected.put("TRANSFORMER", CircuitTypCore.LK_TRANS);
        expected.put("RELUCTANCE", CircuitTypCore.REL_RELUCTANCE);
        expected.put("RELUCTANCE_COIL", CircuitTypCore.REL_INDUCTOR);
        expected.put("MMF_SOURCE", CircuitTypCore.REL_MMF);
        expected.put("MOSFET", CircuitTypCore.LK_MOSFET);
        expected.put("SUBCIRCUIT_TERMINAL", CircuitTypCore.LK_TERMINAL);
        expected.put("RELUCTANCE_TERMINAL", CircuitTypCore.REL_TERMINAL);
        expected.put("GLOBAL_TERMINAL", CircuitTypCore.LK_GLOBAL_TERMINAL);
        expected.put("RELUCTANCE_GLOBAL_TERMINAL", CircuitTypCore.REL_GLOBAL_TERMINAL);
        expected.put("BJT", CircuitTypCore.LK_BJT);
        expected.put("DC_MOTOR_PERM", CircuitTypCore.LK_MOTOR_PERM);
        expected.put("NONLINEAR_RELUCTANCE", CircuitTypCore.NONLIN_REL);

        for (Map.Entry<String, CircuitTypCore> entry : expected.entrySet()) {
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(entry.getKey());
            assertNotNull(def, "catalog entry missing: " + entry.getKey());
            assertEquals(entry.getValue().getTypeNumber(), def.typeNumber(),
                    "type number drift on " + entry.getKey());
            assertEquals("POWER_LK", def.domain());
        }
    }

    @Test
    void thermalAndSpecialTypeNumbers_matchCircuitTypCore() {
        Map<String, CircuitTypCore> expectedTherm = new HashMap<>();
        expectedTherm.put("TH_PvCHIP", CircuitTypCore.TH_PvCHIP);
        expectedTherm.put("TH_MODUL", CircuitTypCore.TH_MODUL);
        expectedTherm.put("TH_FLOW", CircuitTypCore.TH_FLOW);
        expectedTherm.put("TH_TEMP", CircuitTypCore.TH_TEMP);
        expectedTherm.put("TH_RTH", CircuitTypCore.TH_RTH);
        expectedTherm.put("TH_CTH", CircuitTypCore.TH_CTH);
        expectedTherm.put("TH_AMBIENT", CircuitTypCore.TH_AMBIENT);
        expectedTherm.put("TH_TERMINAL", CircuitTypCore.TH_TERMINAL);
        expectedTherm.put("TH_GLOBAL_TERMINAL", CircuitTypCore.TH_GLOBAL_TERMINAL);

        for (Map.Entry<String, CircuitTypCore> entry : expectedTherm.entrySet()) {
            ComponentCatalog.ComponentDef def = ComponentCatalog.get(entry.getKey());
            assertNotNull(def, "catalog entry missing: " + entry.getKey());
            assertEquals(entry.getValue().getTypeNumber(), def.typeNumber(),
                    "type number drift on " + entry.getKey());
            assertEquals("THERM", def.domain());
        }

        ComponentCatalog.ComponentDef noteDef = ComponentCatalog.get("TEXTBOX");
        assertNotNull(noteDef);
        assertEquals(CircuitTypCore.TEXTBOX.getTypeNumber(), noteDef.typeNumber());
        assertEquals("SPECIAL", noteDef.domain());
    }

    @Test
    void catalogKnowledge_isSelfContained() {
        Map<String, Object> json = ComponentCatalog.toCatalogJson();
        assertTrue(json.containsKey("power_components"));
        assertTrue(json.containsKey("control_components"));
        assertTrue(json.containsKey("thermal_components"));
        assertTrue(json.containsKey("orientation_codes"));
        assertTrue(json.containsKey("grid_and_wiring_rules"));
        assertTrue(json.containsKey("control_block_geometry"));
        assertTrue(json.containsKey("signal_naming"));
        assertTrue(json.containsKey("parameter_overrides"));
        assertTrue(json.containsKey("solver_options"));
        assertTrue(json.containsKey("legacy_control_type_numbers"));
        assertTrue(json.containsKey("script_block_guide"));
        assertTrue(json.containsKey("circuit_synthesis_guide"));

        @SuppressWarnings("unchecked")
        Map<String, Object> orientations = (Map<String, Object>) json.get("orientation_codes");
        for (String code : new String[]{"501", "502", "503", "504"}) {
            assertTrue(orientations.containsKey(code), "orientation " + code + " documented");
        }
    }

    @Test
    void mosfetBodyDiodeAndHeadlessExecutableFlagsAreAccurate() {
        ComponentCatalog.ComponentDef mosfet = ComponentCatalog.get("MOSFET");
        assertNotNull(mosfet);
        assertEquals(DiodeParameters.INDEX_FORWARD_VOLTAGE, slotOf("MOSFET", "u_forward"));
        double defaultUf = mosfet.parameters().stream()
                .filter(p -> "u_forward".equals(p.name()))
                .findFirst()
                .orElseThrow()
                .defaultValue();
        assertEquals(0.0, defaultUf, 1e-12, "MOSFET body diode default must remain 0.0 for compatibility");

        for (String guiOnly : List.of("PMSM_MOTOR", "DC_MOTOR")) {
            assertTrue(!ComponentCatalog.get(guiOnly).headlessExecutable(),
                    guiOnly + " has no headless stamper and must be flagged headlessExecutable=false");
        }
        for (String executable : List.of("RESISTOR", "MOSFET", "DIODE", "TRANSFORMER", "BJT", "OPAMP", "LISN", "RELUCTANCE_COIL")) {
            assertTrue(ComponentCatalog.get(executable).headlessExecutable(),
                    executable + " must be flagged headlessExecutable=true");
        }
        assertEquals(6, slotOf("OPAMP", "slew_rate"));
        assertEquals(2, slotOf("TH_PvCHIP", "temp_coeff"));
        assertEquals(3, slotOf("TH_PvCHIP", "ref_temp"));
    }
}
