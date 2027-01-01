/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.simulation;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit and engine-level equivalence tests for {@link SwitchLuCache}, verifying the
 * primitive {@code long} bitmask fast path ({@code <= 64} binary switches), LRU eviction
 * with backward-shift deletion, {@code dt}-key discrimination, non-binary resistance
 * fallback, {@code > 64}-switch fallback, and bit-exact waveform equivalence in
 * {@link HeadlessSimulationEngine}.
 */
class SwitchLuCacheTest {

    private static CircuitNetlist createSwitchNetlist(final int count, final CircuitTypCore type) {
        final CircuitNetlist netlist = new CircuitNetlist();
        final CircuitTypCore[] types = new CircuitTypCore[count];
        final int[] nx = new int[count];
        final int[] ny = new int[count];
        final int[] vs = new int[count];
        final double[][] params = new double[count][];
        for (int i = 0; i < count; i++) {
            types[i] = type;
            nx[i] = i;
            ny[i] = i + 1;
            vs[i] = -1;
            params[i] = (type == CircuitTypCore.LK_S)
                    ? new double[]{1e6, 1e-3, 1e6, 0.0, 0.0}
                    : new double[]{1e6, 0.7, 1e-2, 1e6, 0.0, 0.0};
        }
        netlist.initNetlist(types, nx, ny, vs, params, count, 0, count);
        return netlist;
    }

    private static int[] range(final int n) {
        final int[] idx = new int[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
        }
        return idx;
    }

    @Test
    void rejectsInvalidCapacity() {
        final CircuitNetlist nl = createSwitchNetlist(2, CircuitTypCore.LK_S);
        assertThrows(IllegalArgumentException.class, () -> new SwitchLuCache(nl, range(2), 0));
        assertThrows(IllegalArgumentException.class, () -> new SwitchLuCache(nl, range(2), -5));
        assertThrows(IllegalArgumentException.class, () -> new SwitchLuCache(nl, range(2), (1 << 29) + 1));
    }

    @Test
    void edgeCasesZeroSwitchesNullFactorizationAndShortParams() {
        final CircuitNetlist emptyNl = createSwitchNetlist(0, CircuitTypCore.LK_S);
        final SwitchLuCache zeroCache = new SwitchLuCache(emptyNl, new int[0], 4);
        assertFalse(zeroCache.isBitmaskEligible());
        assertNull(zeroCache.lookup(1e-6));
        zeroCache.putLast(null);
        assertEquals(0, zeroCache.size());
        final Object f = new Object();
        zeroCache.putLast(f);
        assertEquals(1, zeroCache.size());
        assertSame(f, zeroCache.lookup(1e-6));

        // Null and short parameter arrays disable bitmask path safely
        final CircuitNetlist shortNl = new CircuitNetlist();
        shortNl.initNetlist(
                new CircuitTypCore[]{CircuitTypCore.LK_S, CircuitTypCore.LK_D},
                new int[]{0, 1}, new int[]{1, 2}, new int[]{-1, -1},
                new double[][]{null, new double[]{1e6}}, 2, 0, 2);
        final SwitchLuCache shortCache = new SwitchLuCache(shortNl, new int[]{0, 1}, 4);
        assertFalse(shortCache.isBitmaskEligible());
        assertNull(shortCache.lookup(2e-6));
        final Object fs = new Object();
        shortCache.putLast(fs);
        assertSame(fs, shortCache.lookup(2e-6));
    }

    @Test
    void mixedBinaryAndNonBinaryEntriesStayBoundedByMaxEntries() {
        final CircuitNetlist nl = createSwitchNetlist(2, CircuitTypCore.LK_S);
        final SwitchLuCache cache = new SwitchLuCache(nl, range(2), 3);
        assertTrue(cache.isBitmaskEligible());

        // Insert 2 binary entries
        assertNull(cache.lookup(1e-6));
        cache.putLast(new Object());
        assertNull(cache.lookup(2e-6));
        cache.putLast(new Object());
        assertEquals(2, cache.size());

        // Insert 2 non-binary entries -> total combined size must stay <= 3
        nl.getParameter(0)[0] = 11.1;
        assertNull(cache.lookup(1e-6));
        cache.putLast(new Object());
        assertEquals(3, cache.size());

        nl.getParameter(0)[0] = 22.2;
        assertNull(cache.lookup(1e-6));
        cache.putLast(new Object());
        assertEquals(3, cache.size());

        // Insert another binary entry -> evicts from fallback first, stays <= 3
        nl.getParameter(0)[0] = nl.getParameter(0)[1];
        assertNull(cache.lookup(3e-6));
        cache.putLast(new Object());
        assertEquals(3, cache.size());
    }

    @Test
    void igbtAndThyristorTypesUseBitmaskPathAndKnuthWrapAroundDeletion() {
        final CircuitNetlist igbtNl = createSwitchNetlist(4, CircuitTypCore.LK_IGBT);
        final SwitchLuCache igbtCache = new SwitchLuCache(igbtNl, range(4), 4);
        assertTrue(igbtCache.isBitmaskEligible());
        assertNull(igbtCache.lookup(1e-6));
        assertTrue(igbtCache.wasLastLookupBitmask());
        igbtCache.putLast(new Object());

        final CircuitNetlist thyrNl = createSwitchNetlist(4, CircuitTypCore.LK_THYR);
        final SwitchLuCache thyrCache = new SwitchLuCache(thyrNl, range(4), 4);
        assertTrue(thyrCache.isBitmaskEligible());
        // Insert and evict many distinct dt values to exercise wrap-around Knuth Algorithm R deletion
        for (int i = 0; i < 64; i++) {
            final double dt = (i + 1) * 1e-7;
            assertNull(thyrCache.lookup(dt));
            thyrCache.putLast(Integer.valueOf(i));
            assertTrue(thyrCache.size() <= 4);
        }
        assertEquals(4, thyrCache.size());
        for (int i = 60; i < 64; i++) {
            assertEquals(Integer.valueOf(i), thyrCache.lookup((i + 1) * 1e-7));
        }
    }

    @Test
    void bitmaskPathHandles64SwitchesDtDiscriminationAndLruEviction() {
        final int n = 64;
        final CircuitNetlist nl = createSwitchNetlist(n, CircuitTypCore.LK_MOSFET);
        final SwitchLuCache cache = new SwitchLuCache(nl, range(n), 4);
        assertTrue(cache.isBitmaskEligible());

        // State A: all OFF (mask == 0L) at dt = 2 us
        final Object factA = new Object();
        assertNull(cache.lookup(2e-6));
        assertTrue(cache.wasLastLookupBitmask());
        cache.putLast(factA);
        assertSame(factA, cache.lookup(2e-6));

        // Same switch mask at different dt = 12 us must NOT collide with dt = 2 us
        final Object factA12 = new Object();
        assertNull(cache.lookup(12e-6));
        cache.putLast(factA12);
        assertSame(factA12, cache.lookup(12e-6));
        assertSame(factA, cache.lookup(2e-6));

        // State B: bit 63 (sign bit / Long.MIN_VALUE) ON, bit 0 ON
        nl.getParameter(0)[0] = nl.getParameter(0)[DiodeParameters.INDEX_R_ON];
        nl.getParameter(63)[0] = nl.getParameter(63)[DiodeParameters.INDEX_R_ON];
        final Object factB = new Object();
        assertNull(cache.lookup(2e-6));
        assertTrue(cache.wasLastLookupBitmask());
        cache.putLast(factB);
        assertSame(factB, cache.lookup(2e-6));

        // Insert more distinct states to exercise LRU eviction + Knuth backward-shift deletion
        final Object factC = new Object();
        nl.getParameter(1)[0] = nl.getParameter(1)[DiodeParameters.INDEX_R_ON];
        assertNull(cache.lookup(2e-6));
        cache.putLast(factC);
        assertEquals(4, cache.size());

        // Touch factB and factC so factA12 is least recently used (factA was touched after factA12)
        assertSame(factB, lookupWithBits(cache, nl, 2e-6, 0, 63));
        assertSame(factC, lookupWithBits(cache, nl, 2e-6, 0, 1, 63));

        // Insert 5th entry -> evicts LRU entry (factA12), keeps capacity at 4
        final Object factD = new Object();
        assertNull(lookupWithBits(cache, nl, 2e-6, 2));
        cache.putLast(factD);
        assertEquals(4, cache.size());
        assertSame(factD, lookupWithBits(cache, nl, 2e-6, 2));
        assertSame(factB, lookupWithBits(cache, nl, 2e-6, 0, 63));
        assertSame(factC, lookupWithBits(cache, nl, 2e-6, 0, 1, 63));
        assertNull(lookupWithBits(cache, nl, 12e-6)); // evicted

        // Overwriting an existing key keeps size unchanged
        final Object factD2 = new Object();
        assertSame(factD, lookupWithBits(cache, nl, 2e-6, 2));
        cache.putLast(factD2);
        assertSame(factD2, lookupWithBits(cache, nl, 2e-6, 2));
        assertEquals(4, cache.size());
    }

    private static Object lookupWithBits(final SwitchLuCache cache,
                                         final CircuitNetlist nl,
                                         final double dt,
                                         final int... onIndices) {
        for (int i = 0; i < nl.getElementCount(); i++) {
            final double[] p = nl.getParameter(i);
            p[0] = p[DiodeParameters.INDEX_R_OFF];
        }
        for (int idx : onIndices) {
            final double[] p = nl.getParameter(idx);
            p[0] = p[DiodeParameters.INDEX_R_ON];
        }
        return cache.lookup(dt);
    }

    @Test
    void nonBinaryResistanceFallsBackToExactSwitchStateKeyAndClearRefreshesBits() {
        final CircuitNetlist nl = createSwitchNetlist(3, CircuitTypCore.LK_S);
        final SwitchLuCache cache = new SwitchLuCache(nl, range(3), 8);
        assertTrue(cache.isBitmaskEligible());

        // Binary lookup uses bitmask path
        final Object factBin = new Object();
        assertNull(cache.lookup(1e-6));
        assertTrue(cache.wasLastLookupBitmask());
        cache.putLast(factBin);
        assertSame(factBin, cache.lookup(1e-6));

        // Non-binary intermediate resistance on switch 1 falls back to SwitchStateKey
        nl.getParameter(1)[0] = 42.5;
        final Object factNonBin = new Object();
        assertNull(cache.lookup(1e-6));
        assertFalse(cache.wasLastLookupBitmask());
        cache.putLast(factNonBin);
        assertSame(factNonBin, cache.lookup(1e-6));
        assertFalse(cache.wasLastLookupBitmask());

        // Slightly different intermediate resistance must miss (bit-exact IEEE-754)
        nl.getParameter(1)[0] = 42.500001;
        assertNull(cache.lookup(1e-6));

        // Update rOn (slot 1 for LK_S) and clear -> refreshes expected binary bits
        nl.getParameter(1)[1] = 2.5e-3;
        nl.getParameter(1)[0] = 2.5e-3;
        cache.clear();
        assertEquals(0, cache.size());
        final Object factThermal = new Object();
        assertNull(cache.lookup(1e-6));
        assertTrue(cache.wasLastLookupBitmask());
        cache.putLast(factThermal);
        assertSame(factThermal, cache.lookup(1e-6));
    }

    @Test
    void over64SwitchesUsesExactSwitchStateKeyFallback() {
        final int n = 70;
        final CircuitNetlist nl = createSwitchNetlist(n, CircuitTypCore.LK_D);
        final SwitchLuCache cache = new SwitchLuCache(nl, range(n), 4);
        assertFalse(cache.isBitmaskEligible());

        final Object fact0 = new Object();
        assertNull(cache.lookup(1e-6));
        assertFalse(cache.wasLastLookupBitmask());
        cache.putLast(fact0);
        assertSame(fact0, cache.lookup(1e-6));

        nl.getParameter(68)[0] = nl.getParameter(68)[DiodeParameters.INDEX_R_ON];
        final Object fact1 = new Object();
        assertNull(cache.lookup(1e-6));
        cache.putLast(fact1);
        assertSame(fact1, cache.lookup(1e-6));

        // Different dt must miss on fallback path too
        assertNull(cache.lookup(5e-6));

        // Exceed maxEntries (4) on >64 switch fallback -> LRU entry (fact0) evicted
        for (int i = 2; i < 5; i++) {
            nl.getParameter(i)[0] = nl.getParameter(i)[DiodeParameters.INDEX_R_ON];
            assertNull(cache.lookup(1e-6));
            cache.putLast(new Object());
        }
        assertEquals(4, cache.size());
        for (int i = 0; i < n; i++) {
            nl.getParameter(i)[0] = nl.getParameter(i)[DiodeParameters.INDEX_R_OFF];
        }
        assertNull(cache.lookup(1e-6));
    }

    @Test
    void engineBitmaskCacheIsBitExactVersusUncachedSolve() {
        // 3-phase 6-MOSFET inverter + R-L load driven by CTRL_PWM_3PH
        final CircuitModel model = buildSixSwitchInverterRlCircuit();
        final List<String> signals = List.of("I(LU)", "I(LV)", "I(LW)", "U", "V", "W");

        final SimulationResult cached = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(2e-6)
                        .simulationDuration(5e-3)
                        .matrixACacheEnabled(true)
                        .signals(signals)
                        .build());
        final SimulationResult uncached = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(model)
                        .stepWidth(2e-6)
                        .simulationDuration(5e-3)
                        .matrixACacheEnabled(false)
                        .signals(signals)
                        .build());

        assertTrue(cached.isSuccess(), cached.getErrorMessage());
        assertTrue(uncached.isSuccess(), uncached.getErrorMessage());

        final long hits = ((Number) cached.getMetadata().get("luFactorizationCacheHits")).longValue();
        final long misses = ((Number) cached.getMetadata().get("luFactorizationCacheMisses")).longValue();
        assertTrue(hits > 500L, "Expected substantial bitmask LU cache hits, got " + hits);
        assertTrue(misses > 0L && misses <= 64L, "Expected bounded unique topologies, got " + misses);

        for (int i = 0; i < signals.size(); i++) {
            assertArrayEquals(uncached.getSignalData(i), cached.getSignalData(i),
                    "Bitmask LU cache must be bit-exact for signal " + signals.get(i));
        }
    }

    @Test
    void mixedBitmaskAndFallbackRespectCapOneAndOverwriteAndClear() {
        final CircuitNetlist netlist = createSwitchNetlist(1, CircuitTypCore.LK_S);
        final int s0 = 0;
        final SwitchLuCache cache = new SwitchLuCache(netlist, new int[]{s0}, 1);

        // 1. Insert binary entry
        assertNull(cache.lookup(1e-6));
        assertTrue(cache.wasLastLookupBitmask());
        cache.putLast("bin");
        assertEquals(1, cache.size());

        // 2. Insert non-binary entry -> must evict binary entry to keep size <= 1
        netlist.getParameter(s0)[0] = 5.0;
        assertNull(cache.lookup(1e-6));
        assertFalse(cache.wasLastLookupBitmask());
        cache.putLast("fb1");
        assertEquals(1, cache.size());

        // 3. Overwrite existing fallback key at full capacity -> size stays 1
        assertEquals("fb1", cache.lookup(1e-6));
        cache.putLast("fb1_updated");
        assertEquals(1, cache.size());
        assertEquals("fb1_updated", cache.lookup(1e-6));

        // 4. Clear with both tables used
        cache.clear();
        assertEquals(0, cache.size());
    }

    @Test
    void epochInvalidationZeroStaleLookupsAndWraparoundReset() throws Exception {
        final CircuitNetlist nl = createSwitchNetlist(4, CircuitTypCore.LK_S);
        final SwitchLuCache cache = new SwitchLuCache(nl, range(4), 16);

        // Repeated clear() bumps epoch without stale hits
        for (int round = 0; round < 5; round++) {
            assertNull(cache.lookup(1e-6));
            final Object v = "round-" + round;
            cache.putLast(v);
            assertSame(v, cache.lookup(1e-6));
            cache.clear();
            assertEquals(0, cache.size());
            assertNull(cache.lookup(1e-6));
        }

        // Simulate Integer.MAX_VALUE epoch wraparound
        final var epochField = SwitchLuCache.class.getDeclaredField("currentEpoch");
        epochField.setAccessible(true);
        epochField.setInt(cache, Integer.MAX_VALUE);

        assertNull(cache.lookup(2e-6));
        cache.putLast("before-wrap");
        assertEquals("before-wrap", cache.lookup(2e-6));
        cache.clear();
        assertEquals(0, cache.size());
        assertEquals(1, epochField.getInt(cache));
        assertNull(cache.lookup(2e-6));

        cache.putLast("after-wrap");
        assertEquals("after-wrap", cache.lookup(2e-6));
    }

    private static CircuitModel buildSixSwitchInverterRlCircuit() {
        final CircuitModel m = new CircuitModel();
        // DC bus 300 V
        final var vdc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 50, ComponentTerminals.EAST_WEST);
        vdc.setUniqueObjectIdentifier(1);
        vdc.setTerminalXLabels(new String[]{"DC_P"});
        vdc.setTerminalYLabels(new String[]{"0"});
        vdc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 300.0});
        m.addCircuitComponent(vdc);

        // 6 MOSFETs with body diodes
        final String[][] legs = {{"QU_H", "DC_P", "U"}, {"QU_L", "U", "0"},
                {"QV_H", "DC_P", "V"}, {"QV_L", "V", "0"},
                {"QW_H", "DC_P", "W"}, {"QW_L", "W", "0"}};
        for (int k = 0; k < legs.length; k++) {
            final var sw = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_MOSFET.getTypeNumber(), legs[k][0], 30 + k * 5, 20, ComponentTerminals.NORTH_SOUTH);
            sw.setUniqueObjectIdentifier(10 + k);
            sw.setTerminalXLabels(new String[]{legs[k][1]});
            sw.setTerminalYLabels(new String[]{legs[k][2]});
            sw.setRawParameters(new double[]{1e6, 0.7, 0.05, 1e6});
            m.addCircuitComponent(sw);
        }

        // 3-phase star R-L load
        final String[] ph = {"U", "V", "W"};
        for (int k = 0; k < 3; k++) {
            final var r = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_R.getTypeNumber(), "R" + ph[k], 70 + k * 5, 10, ComponentTerminals.NORTH_SOUTH);
            r.setUniqueObjectIdentifier(20 + k);
            r.setTerminalXLabels(new String[]{ph[k]});
            r.setTerminalYLabels(new String[]{"M" + ph[k]});
            r.setRawParameters(new double[]{5.0});
            m.addCircuitComponent(r);

            final var l = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_L.getTypeNumber(), "L" + ph[k], 70 + k * 5, 30, ComponentTerminals.NORTH_SOUTH);
            l.setUniqueObjectIdentifier(30 + k);
            l.setTerminalXLabels(new String[]{"M" + ph[k]});
            l.setTerminalYLabels(new String[]{"N_STAR"});
            l.setRawParameters(new double[]{5e-3, 0.0});
            m.addCircuitComponent(l);
        }

        // Constant duties + enable + PWM_3PH + 6 gates
        final double[] duties = {0.72, 0.45, 0.28, 1.0};
        final String[] labels = {"du", "dv", "dw", "en"};
        for (int k = 0; k < 4; k++) {
            final var c = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "C" + k, 100, 10 + k * 10, ComponentTerminals.NORTH_SOUTH);
            c.setFamily("CONTROL");
            c.setUniqueObjectIdentifier(40 + k);
            c.setRawParameters(new double[]{duties[k]});
            c.setTerminalXLabels(new String[0]);
            c.setTerminalYLabels(new String[]{labels[k]});
            m.addControlComponent(c);
        }

        final var pwm = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_PWM_3PH.getTypeNumber(), "PWM1", 120, 20, ComponentTerminals.NORTH_SOUTH);
        pwm.setFamily("CONTROL");
        pwm.setUniqueObjectIdentifier(50);
        pwm.setRawParameters(new double[]{16_000.0, 0.0, 2e-6, 0.0, 0.0, 1.0, 0.0});
        pwm.setTerminalXLabels(new String[]{"du", "dv", "dw", "en"});
        pwm.setTerminalYLabels(new String[]{"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w", "adc_trig"});
        m.addControlComponent(pwm);

        final String[] gateIn = {"gh_u", "gl_u", "gh_v", "gl_v", "gh_w", "gl_w"};
        for (int k = 0; k < 6; k++) {
            final var g = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_GATE.getTypeNumber(), "G" + k, 145, 10 + k * 10, ComponentTerminals.NORTH_SOUTH);
            g.setFamily("CONTROL");
            g.setUniqueObjectIdentifier(60 + k);
            g.setParameterStrings(new String[]{"/" + legs[k][0]});
            g.setTerminalXLabels(new String[]{gateIn[k]});
            g.setTerminalYLabels(new String[0]);
            m.addControlComponent(g);
        }
        return m;
    }
}
