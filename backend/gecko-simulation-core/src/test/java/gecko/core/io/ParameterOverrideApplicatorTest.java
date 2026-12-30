package gecko.core.io;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for ParameterOverrideApplicator.
 */
class ParameterOverrideApplicatorTest {

    private CircuitModel model;

    @BeforeEach
    void setUp() {
        model = new CircuitModel();

        CircuitModel.ComponentData r1 = new CircuitModel.ComponentData(1, "R1");
        r1.setParameter("resistance", 10.0);
        r1.setParameter("temperature", 25.0);
        model.addCircuitComponent(r1);

        CircuitModel.ComponentData c1 = new CircuitModel.ComponentData(2, "C1");
        c1.setParameter("capacitance", 1e-6);
        model.addCircuitComponent(c1);

        CircuitModel.ComponentData pi1 = new CircuitModel.ComponentData(3, "PI1");
        pi1.setParameter("gain", 1.0);
        pi1.setParameter("timeConstant", 0.01);
        model.addControlComponent(pi1);

        CircuitModel.ComponentData th1 = new CircuitModel.ComponentData(4, "TH1");
        th1.setParameter("thermalResistance", 5.0);
        model.addThermalComponent(th1);
    }

    @Test
    void applyOverrides_nullModel_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> ParameterOverrideApplicator.applyOverrides(null, Map.of("R1.resistance", 20.0)));
    }

    @Test
    void applyOverrides_nullOverrides_returnsEmptyResult() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, null);
        assertEquals(0, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertTrue(result.allApplied());
    }

    @Test
    void applyOverrides_emptyOverrides_returnsEmptyResult() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of());
        assertEquals(0, result.appliedCount());
        assertEquals(0, result.failedCount());
    }

    @Test
    void applyOverrides_singleCircuitComponent_appliesValue() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("R1.resistance", 100.0));
        assertEquals(1, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertTrue(result.allApplied());
        assertEquals(100.0, (Double) model.getCircuitComponents().get(0).getParameters().get("resistance"), 1e-12);
    }

    @Test
    void applyOverrides_controlComponent_appliesValue() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("PI1.gain", 2.5));
        assertEquals(1, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertEquals(2.5, (Double) model.getControlComponents().get(0).getParameters().get("gain"), 1e-12);
    }

    @Test
    void applyOverrides_thermalComponent_appliesValue() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("TH1.thermalResistance", 3.0));
        assertEquals(1, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertEquals(3.0, (Double) model.getThermalComponents().get(0).getParameters().get("thermalResistance"), 1e-12);
    }

    @Test
    void applyOverrides_multipleComponents_appliesAll() {
        Map<String, Double> overrides = new HashMap<>();
        overrides.put("R1.resistance", 50.0);
        overrides.put("C1.capacitance", 2e-6);
        overrides.put("PI1.gain", 5.0);

        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, overrides);
        assertEquals(3, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertTrue(result.allApplied());
    }

    @Test
    void applyOverrides_unknownComponent_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("UNKNOWN.resistance", 10.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
        assertTrue(result.unmatchedPaths().contains("UNKNOWN.resistance"));
    }

    @Test
    void applyOverrides_unknownParameter_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("R1.unknownParam", 99.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
        assertTrue(result.unmatchedPaths().contains("R1.unknownParam"));
    }

    @Test
    void applyOverrides_noDotInPath_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("resistance", 10.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
        assertTrue(result.unmatchedPaths().contains("resistance"));
    }

    @Test
    void applyOverrides_nullPath_recordsUnmatched() {
        Map<String, Double> overrides = new HashMap<>();
        overrides.put(null, 10.0);
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, overrides);
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
    }

    @Test
    void applyOverrides_emptyComponentName_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of(".resistance", 10.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
    }

    @Test
    void applyOverrides_emptyParameterKey_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("R1.", 10.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
    }

    @Test
    void applyOverrides_doesNotModifyUnchangedComponents() {
        ParameterOverrideApplicator.applyOverrides(model, Map.of("R1.resistance", 50.0));
        // C1 and PI1 should be unchanged
        assertEquals(1e-6, (Double) model.getCircuitComponents().get(1).getParameters().get("capacitance"), 1e-12);
        assertEquals(1.0, (Double) model.getControlComponents().get(0).getParameters().get("gain"), 1e-12);
    }

    @Test
    void applyOverrides_appliedPathsListPopulated() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("R1.resistance", 20.0));
        assertTrue(result.appliedPaths().contains("R1.resistance"));
        assertTrue(result.unmatchedPaths().isEmpty());
    }

    @Test
    void applyOverridesForce_nullModel_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> ParameterOverrideApplicator.applyOverridesForce(null, Map.of("R1.resistance", 20.0)));
    }

    @Test
    void applyOverridesForce_newParameterKey_isCreated() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverridesForce(model, Map.of("R1.newParam", 42.0));
        assertEquals(1, result.appliedCount());
        assertEquals(0, result.failedCount());
        assertEquals(42.0, (Double) model.getCircuitComponents().get(0).getParameters().get("newParam"), 1e-12);
    }

    @Test
    void applyOverridesForce_unknownComponent_recordsUnmatched() {
        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverridesForce(model, Map.of("MISSING.param", 1.0));
        assertEquals(0, result.appliedCount());
        assertEquals(1, result.failedCount());
    }

    @Test
    void overrideResult_allApplied_trueWhenNoFailures() {
        ParameterOverrideApplicator.OverrideResult ok =
                new ParameterOverrideApplicator.OverrideResult(3, 0, java.util.List.of(), java.util.List.of());
        assertTrue(ok.allApplied());

        ParameterOverrideApplicator.OverrideResult partial =
                new ParameterOverrideApplicator.OverrideResult(2, 1, java.util.List.of(), java.util.List.of("x"));
        assertFalse(partial.allApplied());
    }

    @Test
    void applyOverrides_mixedSuccessAndFailure_correctCounts() {
        Map<String, Double> overrides = new HashMap<>();
        overrides.put("R1.resistance", 20.0);      // valid
        overrides.put("R1.unknownKey", 1.0);        // bad key
        overrides.put("MISSING.resistance", 1.0);   // bad component

        ParameterOverrideApplicator.OverrideResult result =
                ParameterOverrideApplicator.applyOverrides(model, overrides);
        assertEquals(1, result.appliedCount());
        assertEquals(2, result.failedCount());
    }

    @Test
    void applyOverrides_diodeParameters_updateTrueSlotsWithoutClobberingSlot0() {
        CircuitModel.ComponentData d1 = new CircuitModel.ComponentData(6, "D1");
        d1.setFamily("LK");
        d1.setRawParameters(new double[]{1e7, 0.7, 0.01, 1e7, 0.0, 0.0});
        model.addCircuitComponent(d1);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("D1.u_forward", 1.8, "D1.r_on", 0.05, "D1.r_off", 2e6));
        assertTrue(res.allApplied(), "unmatched: " + res.unmatchedPaths());
        assertEquals(3, res.appliedCount());
        double[] raw = d1.getRawParameters();
        assertEquals(2e6, raw[0], 1e-12, "slot 0 (dynamic rD) tracks updated blocking resistance r_off");
        assertEquals(1.8, raw[1], 1e-12, "u_forward must map to slot 1");
        assertEquals(0.05, raw[2], 1e-12, "r_on must map to slot 2");
        assertEquals(2e6, raw[3], 1e-12, "r_off must map to slot 3");

        ParameterOverrideApplicator.OverrideResult res2 = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("D1.forwardVoltage", 1.2));
        assertTrue(res2.allApplied());
        assertEquals(1.2, d1.getRawParameters()[1], 1e-12);
        assertEquals(2e6, d1.getRawParameters()[0], 1e-12, "forwardVoltage must NOT clobber slot 0");
    }

    @Test
    void applyOverrides_mosfetParameters_updateSlots2And3() {
        CircuitModel.ComponentData q1 = new CircuitModel.ComponentData(28, "Q1");
        q1.setFamily("LK");
        q1.setRawParameters(new double[]{1e7, 0.0, 0.01, 1e7, 0.0, 0.0});
        model.addCircuitComponent(q1);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("Q1.r_on", 0.25, "Q1.r_off", 5e6));
        assertTrue(res.allApplied(), "unmatched: " + res.unmatchedPaths());
        assertEquals(0.25, q1.getRawParameters()[2], 1e-12);
        assertEquals(5e6, q1.getRawParameters()[3], 1e-12);

        ParameterOverrideApplicator.OverrideResult res2 = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("Q1.rds_on", 0.5));
        assertTrue(res2.allApplied());
        assertEquals(0.5, q1.getRawParameters()[2], 1e-12);
    }

    @Test
    void applyOverrides_igbtAndThyristor_growShortArrayWhenNeeded() {
        CircuitModel.ComponentData igbt = new CircuitModel.ComponentData(10, "T1");
        igbt.setFamily("LK");
        igbt.setRawParameters(new double[]{1e7, 1.2, 0.01, 1e7});
        model.addCircuitComponent(igbt);

        CircuitModel.ComponentData thyr = new CircuitModel.ComponentData(8, "TH1_SCR");
        thyr.setFamily("LK");
        thyr.setRawParameters(new double[]{1e7, 0.8, 0.01, 1e7});
        model.addCircuitComponent(thyr);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "T1.u_forward", 2.0,
                        "T1.r_on", 0.04,
                        "T1.r_off", 1e6,
                        "TH1_SCR.turn_off_delay", 25e-6));
        assertTrue(res.allApplied(), "unmatched: " + res.unmatchedPaths());
        assertEquals(2.0, igbt.getRawParameters()[1], 1e-12);
        assertEquals(0.04, igbt.getRawParameters()[2], 1e-12);
        assertEquals(1e6, igbt.getRawParameters()[3], 1e-12);
        assertTrue(thyr.getRawParameters().length >= 10);
        assertEquals(25e-6, thyr.getRawParameters()[9], 1e-15);
    }

    @Test
    void applyOverrides_idealSwitch_mapsROnAndROffWithoutClobberingSlot0() {
        CircuitModel.ComponentData sw = new CircuitModel.ComponentData(7, "SW1");
        sw.setFamily("LK");
        sw.setRawParameters(new double[]{1e6, 0.005, 1e6});
        model.addCircuitComponent(sw);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("SW1.r_on", 0.12, "SW1.r_off", 2e6));
        assertTrue(res.allApplied());
        assertEquals(2e6, sw.getRawParameters()[0], 1e-12, "slot 0 tracks initial blocking state, not r_on");
        assertEquals(0.12, sw.getRawParameters()[1], 1e-12);
        assertEquals(2e6, sw.getRawParameters()[2], 1e-12);

        ParameterOverrideApplicator.OverrideResult res2 = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("SW1.resistance", 0.2));
        assertTrue(res2.allApplied());
        assertEquals(0.2, sw.getRawParameters()[1], 1e-12);
        assertEquals(2e6, sw.getRawParameters()[0], 1e-12);
    }

    @Test
    void applyOverrides_capacitorAndAcSource_syncCompanionSlotsAndPreserveSourceType() {
        CircuitModel.ComponentData cap = new CircuitModel.ComponentData(3, "C_BUS");
        cap.setFamily("LK");
        cap.setRawParameters(new double[]{100e-6, 0.0, 0.0, 0.0, 0.0, 0.0, 100e-6, 100e-6});
        model.addCircuitComponent(cap);

        CircuitModel.ComponentData vac = new CircuitModel.ComponentData(4, "V_AC");
        vac.setFamily("LK");
        vac.setRawParameters(new double[]{402.0, 325.0, 50.0, 0.0, 0.0});
        model.addCircuitComponent(vac);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of(
                        "C_BUS.capacitance", 470e-6,
                        "V_AC.amplitude", 311.0,
                        "V_AC.frequency", 60.0,
                        "V_AC.phase_deg", 120.0));
        assertTrue(res.allApplied(), "unmatched: " + res.unmatchedPaths());
        assertEquals(470e-6, cap.getRawParameters()[0], 1e-12);
        assertEquals(470e-6, cap.getRawParameters()[6], 1e-12);
        assertEquals(470e-6, cap.getRawParameters()[7], 1e-12);

        assertEquals(402.0, vac.getRawParameters()[0], 1e-12, "source_type at slot 0 must be preserved");
        assertEquals(311.0, vac.getRawParameters()[1], 1e-12);
        assertTrue(vac.getRawParameters().length >= 21);
        assertEquals(311.0, vac.getRawParameters()[20], 1e-12, "SIN amplitude companion slot 20 must sync");
        assertEquals(60.0, vac.getRawParameters()[2], 1e-12);
        assertEquals(120.0, vac.getRawParameters()[4], 1e-12);
    }

    @Test
    void applyOverrides_rawParamSlotPastArrayLength_isApplied() {
        CircuitModel.ComponentData r = new CircuitModel.ComponentData(1, "R_SHORT");
        r.setFamily("LK");
        r.setRawParameters(new double[]{10.0});
        model.addCircuitComponent(r);

        ParameterOverrideApplicator.OverrideResult res = ParameterOverrideApplicator.applyOverrides(
                model, Map.of("R_SHORT.param3", 42.0));
        assertTrue(res.allApplied());
        assertTrue(r.getRawParameters().length >= 4);
        assertEquals(42.0, r.getRawParameters()[3], 1e-12);
    }

    @Test
    void applyOverrides_constantValueAndEnumOptionsGuard() {
        String enumJson = "[{\"value\":0,\"label\":\"A\"},{\"value\":1,\"label\":\"B\"}]";

        for (int constType : new int[]{3, 1005}) {
            CircuitModel.ComponentData k = new CircuitModel.ComponentData(constType, "K_" + constType);
            k.setFamily("CONTROL");
            k.setRawParameters(new double[]{0.0});
            k.setParameter("enumOptions", enumJson);
            model.addControlComponent(k);

            // Reject numeric override of enumOptions JSON on Constant blocks
            ParameterOverrideApplicator.OverrideResult rReject =
                    ParameterOverrideApplicator.applyOverrides(model, Map.of(k.getName() + ".enumOptions", 1.0));
            assertEquals(0, rReject.appliedCount());
            assertEquals(1, rReject.failedCount());
            assertEquals(enumJson, k.getParameters().get("enumOptions"));

            ParameterOverrideApplicator.OverrideResult rForceReject =
                    ParameterOverrideApplicator.applyOverridesForce(model, Map.of(k.getName() + ".enumOptions", 1.0));
            assertEquals(0, rForceReject.appliedCount());
            assertEquals(1, rForceReject.failedCount());
            assertEquals(enumJson, k.getParameters().get("enumOptions"));

            // Semantic .value override updates rawParameters[0] for both 3 and 1005
            ParameterOverrideApplicator.OverrideResult rValue =
                    ParameterOverrideApplicator.applyOverrides(model, Map.of(k.getName() + ".value", 2.0));
            assertTrue(rValue.allApplied());
            assertEquals(2.0, k.getRawParameters()[0], 1e-12);
        }

        // Script / NativeC blocks may still override a user-declared variable named enumOptions
        CircuitModel.ComponentData script = new CircuitModel.ComponentData(1016, "SCR_ENUM");
        script.setFamily("CONTROL");
        script.setParameter("staticVariables", "double enumOptions = 0.0;");
        model.addControlComponent(script);
        ParameterOverrideApplicator.OverrideResult rScript =
                ParameterOverrideApplicator.applyOverrides(model, Map.of("SCR_ENUM.enumOptions", 3.0));
        assertTrue(rScript.allApplied());
    }
}
