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
package gecko.core.io;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.ControlBlockConfig;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComponentNamedParamsTest {

    private static List<CircuitTypCore> motorTypes() {
        return List.of(
                CircuitTypCore.LK_MOTOR,
                CircuitTypCore.LK_MOTOR_PMSM,
                CircuitTypCore.LK_MOTOR_SMSALIENT,
                CircuitTypCore.LK_MOTOR_SMROUND,
                CircuitTypCore.LK_MOTOR_IMA,
                CircuitTypCore.LK_MOTOR_IMC,
                CircuitTypCore.LK_MOTOR_IMSAT,
                CircuitTypCore.LK_MOTOR_PERM);
    }

    private static int type(CircuitTypCore typ) {
        return typ.getTypeNumber();
    }

    private static CircuitModel.ComponentData comp(CircuitTypCore typ) {
        return new CircuitModel.ComponentData(typ.getTypeNumber(), "X");
    }

    @Test
    void stringSlotCoversAllSupportedFamilies() {
        assertEquals(-1, ComponentNamedParams.stringSlot(99999, null));
        for (CircuitTypCore motor : motorTypes()) {
            int t = type(motor);
            assertEquals(0, ComponentNamedParams.stringSlot(t, ComponentNamedParams.EXT_TORQUE_SIGNAL));
            assertEquals(1, ComponentNamedParams.stringSlot(t, ComponentNamedParams.EXT_LOCK_SIGNAL));
            assertEquals(-1, ComponentNamedParams.stringSlot(t, ComponentNamedParams.DUTY_SIGNAL_U));
        }

        int inv = type(CircuitTypCore.LK_INV_AVG);
        assertEquals(0, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.DUTY_SIGNAL_U));
        assertEquals(1, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.DUTY_SIGNAL_V));
        assertEquals(2, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.DUTY_SIGNAL_W));
        assertEquals(3, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.ENABLE_SIGNAL));
        assertEquals(-1, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertEquals(-1, ComponentNamedParams.stringSlot(inv, ComponentNamedParams.MACHINE_NAME));

        for (CircuitTypCore t : List.of(CircuitTypCore.CTRL_ENCODER, CircuitTypCore.CTRL_MECH_LOAD)) {
            assertEquals(0, ComponentNamedParams.stringSlot(type(t), ComponentNamedParams.MACHINE_NAME));
            assertEquals(-1, ComponentNamedParams.stringSlot(type(t), ComponentNamedParams.SIGNAL_TAG));
        }

        for (CircuitTypCore t : List.of(CircuitTypCore.CTRL_GOTO, CircuitTypCore.CTRL_FROM)) {
            assertEquals(0, ComponentNamedParams.stringSlot(type(t), ComponentNamedParams.SIGNAL_TAG));
            assertEquals(-1, ComponentNamedParams.stringSlot(type(t), ComponentNamedParams.MACHINE_NAME));
        }

        assertEquals(-1, ComponentNamedParams.stringSlot(99999, ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertEquals(-1, ComponentNamedParams.stringSlot(99999, ComponentNamedParams.DUTY_SIGNAL_W));
    }

    @Test
    void isAllowedCoversNativeCAndMotorLutAndLabels() {
        int nativeC = type(CircuitTypCore.C_NATIVE_C_FUNCTION);
        assertFalse(ComponentNamedParams.isAllowed(nativeC, null));
        for (String key : ComponentNamedParams.NATIVE_C_SLOTS.keySet()) {
            assertTrue(ComponentNamedParams.isAllowed(nativeC, key));
        }
        assertFalse(ComponentNamedParams.isAllowed(nativeC, "unknown"));

        for (CircuitTypCore motor : motorTypes()) {
            int t = type(motor);
            assertTrue(ComponentNamedParams.isAllowed(t, ComponentNamedParams.LUT_CSV));
            assertTrue(ComponentNamedParams.isAllowed(t, ComponentNamedParams.EXT_TORQUE_SIGNAL));
            assertFalse(ComponentNamedParams.isAllowed(t, "unknown"));
        }

        int inv = type(CircuitTypCore.LK_INV_AVG);
        assertTrue(ComponentNamedParams.isAllowed(inv, ComponentNamedParams.ENABLE_SIGNAL));
        assertFalse(ComponentNamedParams.isAllowed(inv, ComponentNamedParams.LUT_CSV));

        int encoder = type(CircuitTypCore.CTRL_ENCODER);
        assertTrue(ComponentNamedParams.isAllowed(encoder, ComponentNamedParams.MACHINE_NAME));
        assertFalse(ComponentNamedParams.isAllowed(encoder, ComponentNamedParams.LUT_CSV));
        assertFalse(ComponentNamedParams.isAllowed(encoder, ComponentNamedParams.SIGNAL_TAG));

        assertTrue(ComponentNamedParams.isAllowed(type(CircuitTypCore.CTRL_GOTO), ComponentNamedParams.SIGNAL_TAG));
        assertFalse(ComponentNamedParams.isAllowed(99999, ComponentNamedParams.EXT_TORQUE_SIGNAL));
    }

    @Test
    void effectiveParameterStringsHandlesNullAndReturnsClone() {
        assertArrayEquals(new String[0], ComponentNamedParams.effectiveParameterStrings(null));

        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        motor.setParameterStrings(new String[]{ " legacy ", "lock", "csv" });
        String[] effective = ComponentNamedParams.effectiveParameterStrings(motor);
        assertArrayEquals(new String[]{ " legacy ", "lock", "csv" }, effective);
        assertNotSame(motor.getParameterStrings(), effective);
    }

    @Test
    void effectiveParameterStringsMergesNamedLabelsAndLut() {
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        motor.setParameter(ComponentNamedParams.EXT_TORQUE_SIGNAL, " /torque ");
        motor.setParameter(ComponentNamedParams.EXT_LOCK_SIGNAL, "NIX_NIX_NIX");
        motor.setParameter(ComponentNamedParams.LUT_CSV, "id,iq\n0,0");
        assertArrayEquals(new String[]{ "torque", "", "" },
                ComponentNamedParams.effectiveParameterStrings(motor));

        motor.getParameters().clear();
        motor.setParameter(ComponentNamedParams.EXT_TORQUE_SIGNAL, " t ");
        motor.setParameter(ComponentNamedParams.LUT_CSV, "a,b");
        assertArrayEquals(new String[]{ "t", "", "a,b" },
                ComponentNamedParams.effectiveParameterStrings(motor));

        motor.getParameters().clear();
        motor.setParameter(ComponentNamedParams.EXT_TORQUE_SIGNAL, null);
        motor.setParameter(ComponentNamedParams.LUT_CSV, "line1\rline2");
        assertArrayEquals(new String[]{ "", "", "" },
                ComponentNamedParams.effectiveParameterStrings(motor));

        motor.getParameters().clear();
        motor.setParameter(ComponentNamedParams.LUT_CSV, "   ");
        assertArrayEquals(new String[]{ "", "", "" },
                ComponentNamedParams.effectiveParameterStrings(motor));

        motor.getParameters().clear();
        motor.setParameter(ComponentNamedParams.LUT_CSV, 42);
        assertArrayEquals(new String[]{ "", "", "42" },
                ComponentNamedParams.effectiveParameterStrings(motor));
    }

    @Test
    void effectiveParameterStringsMergesInverterAndIgnoresUnsupportedKeys() {
        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        inv.setParameterStrings(new String[]{ "u", "v" });
        inv.setParameter(ComponentNamedParams.DUTY_SIGNAL_W, "w");
        assertArrayEquals(new String[]{ "u", "v", "w", "0" },
                ComponentNamedParams.effectiveParameterStrings(inv));

        CircuitModel.ComponentData encoder = comp(CircuitTypCore.CTRL_ENCODER);
        encoder.setParameterStrings(new String[]{ "", "", "" });
        encoder.setParameter(ComponentNamedParams.MACHINE_NAME, " /motor ");
        encoder.setParameter(ComponentNamedParams.LUT_CSV, "ignored");
        assertArrayEquals(new String[]{ "motor", "", "" },
                ComponentNamedParams.effectiveParameterStrings(encoder));
    }

    @Test
    void applyLegacyStringsMirrorsSlotsAndKeepsExistingNamedValues() {
        ComponentNamedParams.applyLegacyStrings(null);

        CircuitModel.ComponentData empty = comp(CircuitTypCore.LK_MOTOR);
        empty.setParameterStrings(new String[0]);
        ComponentNamedParams.applyLegacyStrings(empty);
        assertTrue(empty.getParameters().isEmpty());

        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        motor.setParameterStrings(new String[]{ " /legacyTorque ", " /legacyLock ", "  a,b  " });
        motor.getParameters().put(ComponentNamedParams.EXT_TORQUE_SIGNAL, "existing");
        ComponentNamedParams.applyLegacyStrings(motor);
        assertEquals("existing", motor.getParameters().get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertEquals("legacyLock", motor.getParameters().get(ComponentNamedParams.EXT_LOCK_SIGNAL));
        assertEquals("  a,b  ", motor.getParameters().get(ComponentNamedParams.LUT_CSV));
    }

    @Test
    void applyLegacyStringsFiltersIgnoredLutAndNullSlots() {
        for (String ignored : List.of("NIX_NIX_NIX", "nix_nix_nix", "0", "   ", "")) {
            CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
            motor.setParameterStrings(new String[]{ null, "", ignored });
            ComponentNamedParams.applyLegacyStrings(motor);
            assertFalse(motor.getParameters().containsKey(ComponentNamedParams.EXT_TORQUE_SIGNAL));
            assertFalse(motor.getParameters().containsKey(ComponentNamedParams.LUT_CSV),
                    "LUT should be ignored for value: " + ignored);
        }

        CircuitModel.ComponentData shortSlots = comp(CircuitTypCore.LK_MOTOR);
        shortSlots.setParameterStrings(new String[]{ "torque", "lock" });
        ComponentNamedParams.applyLegacyStrings(shortSlots);
        assertEquals("torque", shortSlots.getParameters().get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertFalse(shortSlots.getParameters().containsKey(ComponentNamedParams.LUT_CSV));

        CircuitModel.ComponentData nullLut = comp(CircuitTypCore.LK_MOTOR);
        nullLut.setParameterStrings(new String[]{ "torque", "lock", null });
        ComponentNamedParams.applyLegacyStrings(nullLut);
        assertFalse(nullLut.getParameters().containsKey(ComponentNamedParams.LUT_CSV));

        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        inv.setParameterStrings(new String[]{ " /u ", "v", "w", "en" });
        ComponentNamedParams.applyLegacyStrings(inv);
        assertEquals("u", inv.getParameters().get(ComponentNamedParams.DUTY_SIGNAL_U));
        assertEquals("v", inv.getParameters().get(ComponentNamedParams.DUTY_SIGNAL_V));
        assertEquals("w", inv.getParameters().get(ComponentNamedParams.DUTY_SIGNAL_W));
        assertEquals("en", inv.getParameters().get(ComponentNamedParams.ENABLE_SIGNAL));
        assertFalse(inv.getParameters().containsKey(ComponentNamedParams.LUT_CSV));
    }

    @Test
    void validateNumericPatchAcceptsValidValuesAndRejectsInvalidOnes() {
        ComponentNamedParams.validateNumericPatch(null);
        ComponentNamedParams.validateNumericPatch(Map.of());
        ComponentNamedParams.validateNumericPatch(Map.of("unknown", "not-a-number"));
        ComponentNamedParams.validateNumericPatch(Map.of(
                "ctrlFreqHz", 1000,
                "execMode", "2",
                "slowFreqHz", " 3.5 "));

        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "abc")));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "")));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "  ")));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", Double.NaN)));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(Map.of("ctrlFreqHz", "Infinity")));

        Map<String, Object> nullValue = new HashMap<>();
        nullValue.put("ctrlFreqHz", null);
        assertThrows(IllegalArgumentException.class,
                () -> ComponentNamedParams.validateNumericPatch(nullValue));
    }

    @Test
    void applyPatchRejectsNullEmptyAndUnknownKeys() {
        assertFalse(ComponentNamedParams.applyPatch(null, Map.of("x", 1)));

        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        assertFalse(ComponentNamedParams.applyPatch(motor, null));
        assertFalse(ComponentNamedParams.applyPatch(motor, Map.of()));
        assertFalse(ComponentNamedParams.applyPatch(motor, Map.of("unknown", "v")));
        assertFalse(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.DUTY_SIGNAL_U, "u")));
        assertTrue(motor.getParameters().isEmpty());

        assertFalse(ComponentNamedParams.applyPatch(
                comp(CircuitTypCore.C_NATIVE_C_FUNCTION),
                Map.of(ComponentNamedParams.SIGNAL_TAG, "x")));
    }

    @Test
    void applyPatchUpdatesNativeCNativeKeysAndSynchronizesRawSlots() {
        CircuitModel.ComponentData nativeC = comp(CircuitTypCore.C_NATIVE_C_FUNCTION);
        nativeC.setRawParameters(new double[]{ 1.0, 2.0 });

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("execMode", 2);
        patch.put("ctrlFreqHz", " 1000 ");
        patch.put("unknown", "ignored");

        assertTrue(ComponentNamedParams.applyPatch(nativeC, patch));
        assertArrayEquals(new double[]{ 1.0, 2.0, 0.0, 2.0, 1000.0 },
                nativeC.getRawParameters(), 0.0);
        assertEquals(1000.0, nativeC.getParameters().get("ctrlFreqHz"));
        assertEquals(2.0, nativeC.getParameters().get("execMode"));
        assertEquals(2.0, nativeC.getParameters().get("param3"));
        assertEquals(1000.0, nativeC.getParameters().get("param4"));
    }

    @Test
    void applyPatchValidatesAllNativeCValuesBeforeMutating() {
        CircuitModel.ComponentData nativeC = comp(CircuitTypCore.C_NATIVE_C_FUNCTION);
        nativeC.setRawParameters(new double[]{ 5.0 });

        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("execMode", 3);
        patch.put("ctrlFreqHz", "bad");

        assertThrows(IllegalArgumentException.class, () -> ComponentNamedParams.applyPatch(nativeC, patch));
        assertArrayEquals(new double[]{ 5.0 }, nativeC.getRawParameters(), 0.0);
        assertFalse(nativeC.getParameters().containsKey("execMode"));
        assertFalse(nativeC.getParameters().containsKey("ctrlFreqHz"));
    }

    @Test
    void applyPatchMirrorsShortLabelsForAllFamilies() {
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(
                ComponentNamedParams.EXT_TORQUE_SIGNAL, " /t ",
                ComponentNamedParams.EXT_LOCK_SIGNAL, "NIX_NIX_NIX")));
        assertEquals("t", motor.getParameters().get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertEquals("", motor.getParameters().get(ComponentNamedParams.EXT_LOCK_SIGNAL));
        assertArrayEquals(new String[]{ "t", "", "0" }, motor.getParameterStrings());

        Map<String, Object> nullValued = new HashMap<>();
        nullValued.put(ComponentNamedParams.EXT_TORQUE_SIGNAL, null);
        CircuitModel.ComponentData motorNull = comp(CircuitTypCore.LK_MOTOR);
        assertTrue(ComponentNamedParams.applyPatch(motorNull, nullValued));
        assertEquals("", motorNull.getParameters().get(ComponentNamedParams.EXT_TORQUE_SIGNAL));

        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        assertTrue(ComponentNamedParams.applyPatch(inv, Map.of(
                ComponentNamedParams.DUTY_SIGNAL_U, "u",
                ComponentNamedParams.DUTY_SIGNAL_V, "v",
                ComponentNamedParams.DUTY_SIGNAL_W, "w",
                ComponentNamedParams.ENABLE_SIGNAL, "en")));
        assertArrayEquals(new String[]{ "u", "v", "w", "en" }, inv.getParameterStrings());

        for (CircuitTypCore typ : List.of(CircuitTypCore.CTRL_ENCODER, CircuitTypCore.CTRL_MECH_LOAD)) {
            CircuitModel.ComponentData load = comp(typ);
            assertTrue(ComponentNamedParams.applyPatch(load, Map.of(ComponentNamedParams.MACHINE_NAME, "/motor1")));
            assertArrayEquals(new String[]{ "motor1", "", "0" }, load.getParameterStrings());
        }

        for (CircuitTypCore typ : List.of(CircuitTypCore.CTRL_GOTO, CircuitTypCore.CTRL_FROM)) {
            CircuitModel.ComponentData portal = comp(typ);
            assertTrue(ComponentNamedParams.applyPatch(portal, Map.of(ComponentNamedParams.SIGNAL_TAG, "/tag")));
            assertArrayEquals(new String[]{ "tag", "", "0" }, portal.getParameterStrings());
        }
    }

    @Test
    void applyPatchPreservesUnrelatedSlotsAndDoesNotMutateInputArray() {
        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        String[] original = new String[]{ "a", "b", "c", "d" };
        inv.setParameterStrings(original);

        assertTrue(ComponentNamedParams.applyPatch(inv, Map.of(ComponentNamedParams.DUTY_SIGNAL_V, "B")));
        assertArrayEquals(new String[]{ "a", "b", "c", "d" }, original);
        assertArrayEquals(new String[]{ "a", "B", "c", "d" }, inv.getParameterStrings());
    }

    @Test
    void applyPatchStoresMotorLutAndKeepsLegacySlotInSync() {
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        motor.setParameterStrings(new String[]{ "t", "l", "old" });

        String multiline = "id,iq\n0,0\n1,1";
        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.LUT_CSV, multiline)));
        assertEquals(multiline, motor.getParameters().get(ComponentNamedParams.LUT_CSV));
        assertArrayEquals(new String[]{ "t", "l", "" }, motor.getParameterStrings());

        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.LUT_CSV, "single,line")));
        assertEquals("single,line", motor.getParameterStrings()[2]);

        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.LUT_CSV, "  raw,space  ")));
        assertEquals("  raw,space  ", motor.getParameters().get(ComponentNamedParams.LUT_CSV));
        assertEquals("  raw,space  ", motor.getParameterStrings()[2]);

        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.LUT_CSV, "line1\rline2")));
        assertEquals("", motor.getParameterStrings()[2]);

        assertTrue(ComponentNamedParams.applyPatch(motor, Map.of(ComponentNamedParams.LUT_CSV, "   ")));
        assertEquals("   ", motor.getParameters().get(ComponentNamedParams.LUT_CSV));
        assertEquals("", motor.getParameterStrings()[2]);

        Map<String, Object> nullLut = new HashMap<>();
        nullLut.put(ComponentNamedParams.LUT_CSV, null);
        assertTrue(ComponentNamedParams.applyPatch(motor, nullLut));
        assertEquals("", motor.getParameters().get(ComponentNamedParams.LUT_CSV));
        assertEquals("", motor.getParameterStrings()[2]);

        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        assertFalse(ComponentNamedParams.applyPatch(inv, Map.of(ComponentNamedParams.LUT_CSV, "x")));
        assertTrue(inv.getParameters().isEmpty());
    }

    @Test
    void appendToDtoParamsHandlesNullAndUnsupportedTypes() {
        ComponentNamedParams.appendToDtoParams(null, new LinkedHashMap<>());
        ComponentNamedParams.appendToDtoParams(comp(CircuitTypCore.LK_MOTOR), null);

        Map<String, Object> params = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(new CircuitModel.ComponentData(99999, "X"), params);
        assertTrue(params.isEmpty());
    }

    @Test
    void appendToDtoParamsPrefersNamedValuesAndFallsBackToLegacySlots() {
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        motor.setParameter(ComponentNamedParams.EXT_TORQUE_SIGNAL, " /named ");
        motor.setParameter(ComponentNamedParams.EXT_LOCK_SIGNAL, "   ");
        motor.setParameterStrings(new String[]{ "legacyTorque", " /legacyLock ", "0" });

        Map<String, Object> out = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(motor, out);
        assertEquals("named", out.get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertEquals("legacyLock", out.get(ComponentNamedParams.EXT_LOCK_SIGNAL));

        CircuitModel.ComponentData nonString = comp(CircuitTypCore.LK_MOTOR);
        nonString.setParameter(ComponentNamedParams.EXT_TORQUE_SIGNAL, 123);
        nonString.setParameter(ComponentNamedParams.EXT_LOCK_SIGNAL, null);
        nonString.setParameterStrings(new String[]{ "slotTorque", "NIX_NIX_NIX", null });

        Map<String, Object> out2 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(nonString, out2);
        assertEquals("slotTorque", out2.get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertFalse(out2.containsKey(ComponentNamedParams.EXT_LOCK_SIGNAL));

        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        inv.setParameter(ComponentNamedParams.DUTY_SIGNAL_U, "/u");
        inv.setParameter(ComponentNamedParams.ENABLE_SIGNAL, "en");
        inv.setParameterStrings(new String[]{ "legacyU", null, "  " });

        Map<String, Object> out3 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(inv, out3);
        assertEquals("u", out3.get(ComponentNamedParams.DUTY_SIGNAL_U));
        assertEquals("en", out3.get(ComponentNamedParams.ENABLE_SIGNAL));
        assertFalse(out3.containsKey(ComponentNamedParams.DUTY_SIGNAL_V));
        assertFalse(out3.containsKey(ComponentNamedParams.DUTY_SIGNAL_W));

        CircuitModel.ComponentData shortSlots = comp(CircuitTypCore.CTRL_ENCODER);
        shortSlots.setParameterStrings(new String[]{ "/machine" });
        Map<String, Object> out4 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(shortSlots, out4);
        assertEquals("machine", out4.get(ComponentNamedParams.MACHINE_NAME));
    }

    @Test
    void appendToDtoParamsHandlesMotorLutFallbacks() {
        CircuitModel.ComponentData namedLut = comp(CircuitTypCore.LK_MOTOR);
        namedLut.setParameter(ComponentNamedParams.LUT_CSV, "  multi\nline  ");
        Map<String, Object> out = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(namedLut, out);
        assertEquals("  multi\nline  ", out.get(ComponentNamedParams.LUT_CSV));

        CircuitModel.ComponentData legacyLut = comp(CircuitTypCore.LK_MOTOR);
        legacyLut.setParameter(ComponentNamedParams.LUT_CSV, "   ");
        legacyLut.setParameterStrings(new String[]{ "", "", " legacyCsv " });
        Map<String, Object> out2 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(legacyLut, out2);
        assertEquals(" legacyCsv ", out2.get(ComponentNamedParams.LUT_CSV));

        CircuitModel.ComponentData nonStringLut = comp(CircuitTypCore.LK_MOTOR);
        nonStringLut.setParameter(ComponentNamedParams.LUT_CSV, 42);
        nonStringLut.setParameterStrings(new String[]{ "", "", "legacy" });
        Map<String, Object> out3 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(nonStringLut, out3);
        assertEquals("legacy", out3.get(ComponentNamedParams.LUT_CSV));

        for (String ignored : List.of("NIX_NIX_NIX", "  nix_nix_nix  ", "   ")) {
            CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
            motor.setParameterStrings(new String[]{ "", "", ignored });
            Map<String, Object> outIgnored = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(motor, outIgnored);
            assertFalse(outIgnored.containsKey(ComponentNamedParams.LUT_CSV),
                    "LUT should be ignored for value: " + ignored);
        }

        for (String[] ps : List.of(
                new String[]{ "", "" },
                new String[]{ "", "", null })) {
            CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
            motor.setParameterStrings(ps);
            Map<String, Object> outMissing = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(motor, outMissing);
            assertFalse(outMissing.containsKey(ComponentNamedParams.LUT_CSV));
        }
    }

    @Test
    void appendToDtoParamsHandlesNativeCNamedAndRawFallbacks() {
        CircuitModel.ComponentData nativeC = comp(CircuitTypCore.C_NATIVE_C_FUNCTION);
        nativeC.setParameter("execMode", 2);
        nativeC.setParameter("ctrlFreqHz", "1000");
        nativeC.setRawParameters(new double[]{ 0, 0, 0, 99, 1000, 0, 0, 0, 7.5, 0 });

        Map<String, Object> out = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(nativeC, out);
        assertEquals(2.0, out.get("execMode"));
        assertEquals(1000.0, out.get("ctrlFreqHz"));
        assertEquals(7.5, out.get("slowFreqHz"));

        CircuitModel.ComponentData nonFinite = comp(CircuitTypCore.C_NATIVE_C_FUNCTION);
        nonFinite.setRawParameters(new double[]{
                0, 0, 0, 0, Double.NaN, 0, 0, 0, Double.POSITIVE_INFINITY, 0 });
        Map<String, Object> out2 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(nonFinite, out2);
        assertFalse(out2.containsKey("ctrlFreqHz"));
        assertFalse(out2.containsKey("slowFreqHz"));

        CircuitModel.ComponentData shortRaw = comp(CircuitTypCore.C_NATIVE_C_FUNCTION);
        shortRaw.setRawParameters(new double[]{ 1.0 });
        Map<String, Object> out3 = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(shortRaw, out3);
        assertTrue(out3.isEmpty());
    }

    @Test
    void persistedEntriesOnlyPersistMotorLut() {
        assertTrue(ComponentNamedParams.persistedEntries(null).isEmpty());

        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        assertTrue(ComponentNamedParams.persistedEntries(motor).isEmpty());
        motor.setParameter(ComponentNamedParams.LUT_CSV, "a\nb");
        List<String[]> entries = ComponentNamedParams.persistedEntries(motor);
        assertEquals(1, entries.size());
        assertArrayEquals(new String[]{ ComponentNamedParams.LUT_CSV, "a\nb" }, entries.get(0));
        assertEquals(Map.of(ComponentNamedParams.LUT_CSV, "a\nb"),
                ComponentNamedParams.persistedMap(motor));

        motor.setParameter(ComponentNamedParams.LUT_CSV, "   ");
        assertTrue(ComponentNamedParams.persistedEntries(motor).isEmpty());
        motor.setParameter(ComponentNamedParams.LUT_CSV, 42);
        assertTrue(ComponentNamedParams.persistedEntries(motor).isEmpty());
        motor.setParameter(ComponentNamedParams.LUT_CSV, null);
        assertTrue(ComponentNamedParams.persistedEntries(motor).isEmpty());

        CircuitModel.ComponentData inv = comp(CircuitTypCore.LK_INV_AVG);
        inv.setParameter(ComponentNamedParams.LUT_CSV, "csv");
        assertTrue(ComponentNamedParams.persistedEntries(inv).isEmpty());
    }

    @Test
    void encodeAndDecodeLineRoundTripAndRejectMalformedInput() {
        String encoded = ComponentNamedParams.encodeLine("lutCsv", "line1\n\u00fcnicode=val");
        assertTrue(encoded.startsWith("lutCsv="));
        assertArrayEquals(new String[]{ "lutCsv", "line1\n\u00fcnicode=val" },
                ComponentNamedParams.decodeLine(encoded));
        assertArrayEquals(new String[]{ "key", "hello" },
                ComponentNamedParams.decodeLine(" key = aGVsbG8= "));

        assertNull(ComponentNamedParams.decodeLine(null));
        assertNull(ComponentNamedParams.decodeLine("noequals"));
        assertNull(ComponentNamedParams.decodeLine("=abc"));
        assertNull(ComponentNamedParams.decodeLine("key="));
        assertNull(ComponentNamedParams.decodeLine("key=@@@"));
    }

    @Test
    void nonNativeTypesIgnoreNativeCKeysAndBoundarySlots() {
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        assertFalse(ComponentNamedParams.isAllowed(type(CircuitTypCore.LK_MOTOR), "execMode"));
        assertFalse(ComponentNamedParams.applyPatch(motor, Map.of("execMode", 2)));
        motor.setParameter("execMode", 2);
        Map<String, Object> dto = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(motor, dto);
        assertFalse(dto.containsKey("execMode"));

        CircuitModel.ComponentData oneSlot = comp(CircuitTypCore.LK_MOTOR);
        oneSlot.setParameterStrings(new String[]{ " onlyTorque " });
        ComponentNamedParams.applyLegacyStrings(oneSlot);
        assertEquals("onlyTorque", oneSlot.getParameters().get(ComponentNamedParams.EXT_TORQUE_SIGNAL));
        assertFalse(oneSlot.getParameters().containsKey(ComponentNamedParams.EXT_LOCK_SIGNAL));

        CircuitModel.ComponentData shortInv = comp(CircuitTypCore.LK_INV_AVG);
        shortInv.setParameter(ComponentNamedParams.ENABLE_SIGNAL, "   ");
        shortInv.setParameterStrings(new String[]{ "u", "v", "w" });
        Map<String, Object> out = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(shortInv, out);
        assertFalse(out.containsKey(ComponentNamedParams.ENABLE_SIGNAL));

        CircuitModel.ComponentData nullParams = new CircuitModel.ComponentData(
                type(CircuitTypCore.LK_MOTOR), "X") {
            @Override
            public Map<String, Object> getParameters() {
                return null;
            }
        };
        nullParams.setParameterStrings(new String[]{ "a", "b", "c" });
        assertArrayEquals(new String[]{ "a", "b", "c" },
                ComponentNamedParams.effectiveParameterStrings(nullParams));
        assertTrue(ComponentNamedParams.persistedEntries(nullParams).isEmpty());
    }

    @Test
    void codeBlockNamedParamConfigAcrossAllCodeBlockTypes() {
        String key = ControlBlockConfig.NAMED_PARAM_KEY;
        String cfgJson = "{\"tasks\":[]}";

        for (CircuitTypCore typ : List.of(
                CircuitTypCore.C_NATIVE_C_FUNCTION,
                CircuitTypCore.CTRL_SCRIPT,
                CircuitTypCore.C_JAVA_FUNCTION)) {
            int t = type(typ);
            assertTrue(ComponentNamedParams.isAllowed(t, key));

            CircuitModel.ComponentData block = comp(typ);
            assertTrue(ComponentNamedParams.applyPatch(block, Map.of(key, cfgJson)));
            assertEquals(cfgJson, block.getParameters().get(key));

            Map<String, Object> dto = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(block, dto);
            assertEquals(cfgJson, dto.get(key));

            List<String[]> persisted = ComponentNamedParams.persistedEntries(block);
            assertEquals(1, persisted.size());
            assertArrayEquals(new String[]{ key, cfgJson }, persisted.get(0));

            block.setParameter(key, "   ");
            Map<String, Object> blankDto = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(block, blankDto);
            assertFalse(blankDto.containsKey(key));
            assertTrue(ComponentNamedParams.persistedEntries(block).isEmpty());

            block.setParameter(key, 123);
            assertTrue(ComponentNamedParams.persistedEntries(block).isEmpty());

            assertTrue(ComponentNamedParams.applyPatch(block, Map.of(key, (Object) "")));
            assertEquals("", block.getParameters().get(key));
        }

        // Non-code-block types must reject/ignore ControlBlockConfig.NAMED_PARAM_KEY
        int motorType = type(CircuitTypCore.LK_MOTOR);
        assertFalse(ComponentNamedParams.isAllowed(motorType, key));
        CircuitModel.ComponentData motor = comp(CircuitTypCore.LK_MOTOR);
        assertFalse(ComponentNamedParams.applyPatch(motor, Map.of(key, cfgJson)));
        motor.setParameter(key, cfgJson);
        Map<String, Object> motorDto = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(motor, motorDto);
        assertFalse(motorDto.containsKey(key));
        assertTrue(ComponentNamedParams.persistedEntries(motor).isEmpty());
    }

    @Test
    void enumOptionsSupportedOnModernAndLegacyConstantsButNotCapacitor() throws Exception {
        String key = ComponentNamedParams.ENUM_OPTIONS;
        String enumJson = "[{\"value\":0,\"label\":\"Align\"},{\"value\":1,\"label\":\"HFI\"}]";

        // 2-arg overload accepts modern CTRL_CONSTANT (1005) only, never type 3 (collides with LK_C)
        assertTrue(ComponentNamedParams.isAllowed(type(CircuitTypCore.CTRL_CONSTANT), key));
        assertFalse(ComponentNamedParams.isAllowed(3, key));

        // Capacitor (LK type 3) must be rejected/ignored by family-aware overload
        CircuitModel.ComponentData cap = new CircuitModel.ComponentData(3, "C1");
        cap.setFamily("LK");
        assertFalse(ComponentNamedParams.isConstant(cap));
        assertFalse(ComponentNamedParams.isAllowed(cap, key));
        assertFalse(ComponentNamedParams.applyPatch(cap, Map.of(key, enumJson)));
        cap.setParameter(key, enumJson);
        Map<String, Object> capDto = new LinkedHashMap<>();
        ComponentNamedParams.appendToDtoParams(cap, capDto);
        assertFalse(capDto.containsKey(key));
        assertTrue(ComponentNamedParams.persistedEntries(cap).isEmpty());

        // Both modern CTRL_CONSTANT (1005) and legacy CONTROL constant (3) support enumOptions
        for (int constType : List.of(type(CircuitTypCore.CTRL_CONSTANT), 3)) {
            CircuitModel.ComponentData k = new CircuitModel.ComponentData(constType, "MODE_" + constType);
            k.setFamily("CONTROL");
            k.setRawParameters(new double[]{1.0});
            assertTrue(ComponentNamedParams.isConstant(k));
            assertTrue(ComponentNamedParams.isAllowed(k, key));
            assertTrue(ComponentNamedParams.applyPatch(k, Map.of(key, enumJson)));
            assertEquals(enumJson, k.getParameters().get(key));

            Map<String, Object> dto = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(k, dto);
            assertEquals(enumJson, dto.get(key));

            List<String[]> persisted = ComponentNamedParams.persistedEntries(k);
            assertEquals(1, persisted.size());
            assertArrayEquals(new String[]{key, enumJson}, persisted.get(0));

            // Round-trip through CircuitFileWriter -> CircuitFileParser
            CircuitModel model = new CircuitModel();
            model.addControlComponent(k);
            java.nio.file.Path tmp = java.nio.file.Files.createTempFile("const-enum-" + constType + "-", ".ipes");
            try {
                CircuitFileWriter.write(model, tmp, false, CircuitFileWriter.TokenLanguage.ENGLISH);
                CircuitModel parsed = new CircuitFileParser().parse(tmp.toString());
                assertEquals(1, parsed.getControlComponents().size());
                CircuitModel.ComponentData loaded = parsed.getControlComponents().get(0);
                assertEquals(enumJson, loaded.getParameters().get(key));
                assertEquals(1.0, loaded.getRawParameters()[0], 1e-12);
            } finally {
                java.nio.file.Files.deleteIfExists(tmp);
            }

            // Blank clears DTO/persisted output
            k.setParameter(key, "   ");
            Map<String, Object> blankDto = new LinkedHashMap<>();
            ComponentNamedParams.appendToDtoParams(k, blankDto);
            assertFalse(blankDto.containsKey(key));
            assertTrue(ComponentNamedParams.persistedEntries(k).isEmpty());
        }
    }
}
