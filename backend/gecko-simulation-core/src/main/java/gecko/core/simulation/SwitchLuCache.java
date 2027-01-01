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
package gecko.core.simulation;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.parameters.SwitchParameters;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fast switch-topology LU factorization cache for {@link HeadlessSimulationEngine}.
 *
 * <p>For circuits with {@code <= 64} piecewise-linear switches/diodes whose current
 * resistance ({@code parameter[0]}) matches exact IEEE-754 {@code rOn} or {@code rOff}
 * bits, each topology is packed into a single primitive {@code long} bitmask paired with
 * the IEEE-754 bits of {@code dt}, and looked up in a zero-allocation open-addressed
 * linear-probing table with LRU eviction.</p>
 *
 * <p>Keying by {@code (switchMask, dtBits)} allows variable-timestep modes
 * ({@code pwmEventStepping}, {@code adaptiveStepSize}) to retain factorizations across
 * recurring step widths (e.g., fine switching step and coarse dwell step) without
 * flushing the cache on every {@code dt} transition.</p>
 *
 * <p>For circuits with {@code > 64} switches or whenever any switch takes a non-binary
 * resistance value (e.g., thermal drift while blocking or custom intermediate resistance),
 * the cache transparently falls back to an exact IEEE-754 {@code long[]} {@link SwitchStateKey}
 * {@link LinkedHashMap}, guaranteeing bit-exact factorization equivalence.</p>
 */
final class SwitchLuCache {

    /** Maximum switch count supported by the single-word {@code long} bitmask path. */
    static final int MAX_BITMASK_SWITCHES = Long.SIZE;

    private final int maxEntries;
    private final int switchCount;
    private final double[][] switchParams;
    private final int[] rOnSlot;
    private final int[] rOffSlot;
    private final long[] rOnBits;
    private final long[] rOffBits;
    private final boolean bitmaskEligible;

    // Primitive open-addressed hash table (power-of-two capacity >= 2 * maxEntries)
    private final int tableMask;
    private final long[] keys;
    private final long[] dtKeys;
    private final Object[] values;
    private final long[] accessStamp;
    private final int[] entryEpoch;
    private int currentEpoch = 1;
    private int bitmaskSize;
    private long accessTick;

    // Last probed key state so putLast() inserts without re-scanning switch parameters
    private boolean lastKeyIsBitmask;
    private long lastBitmask;
    private long lastDtBits;

    // Exact IEEE-754 fallback cache for > 64 switches or non-binary resistance states
    private Map<SwitchStateKey, Object> fallbackMap;
    private SwitchStateKey fallbackProbe;

    /** Maximum permitted {@code maxEntries} so power-of-two table sizing cannot overflow {@code int}. */
    private static final int MAX_SUPPORTED_ENTRIES = 1 << 29;

    SwitchLuCache(final CircuitNetlist netlist, final int[] switchIndices, final int maxEntries) {
        if (maxEntries < 1 || maxEntries > MAX_SUPPORTED_ENTRIES) {
            throw new IllegalArgumentException(
                    "maxEntries must be in [1, " + MAX_SUPPORTED_ENTRIES + "], got: " + maxEntries);
        }
        this.maxEntries = maxEntries;
        this.switchCount = switchIndices.length;
        this.switchParams = new double[switchCount][];
        this.rOnSlot = new int[switchCount];
        this.rOffSlot = new int[switchCount];
        this.rOnBits = new long[switchCount];
        this.rOffBits = new long[switchCount];

        boolean eligible = switchCount > 0 && switchCount <= MAX_BITMASK_SWITCHES;
        for (int k = 0; k < switchCount; k++) {
            final int elemIdx = switchIndices[k];
            final double[] p = netlist.getParameter(elemIdx);
            final CircuitTypCore type = netlist.getType(elemIdx);
            final int onIdx = (type == CircuitTypCore.LK_S) ? SwitchParameters.INDEX_R_ON : DiodeParameters.INDEX_R_ON;
            final int offIdx = (type == CircuitTypCore.LK_S) ? SwitchParameters.INDEX_R_OFF : DiodeParameters.INDEX_R_OFF;
            this.switchParams[k] = p;
            this.rOnSlot[k] = onIdx;
            this.rOffSlot[k] = offIdx;
            if (p == null || p.length <= offIdx) {
                eligible = false;
            }
        }
        this.bitmaskEligible = eligible;

        if (eligible) {
            int cap = 16;
            while (cap < maxEntries * 2) {
                cap <<= 1;
            }
            this.tableMask = cap - 1;
            this.keys = new long[cap];
            this.dtKeys = new long[cap];
            this.values = new Object[cap];
            this.accessStamp = new long[cap];
            this.entryEpoch = new int[cap];
            refreshBinaryResistanceBits();
        } else {
            this.tableMask = 0;
            this.keys = null;
            this.dtKeys = null;
            this.values = null;
            this.accessStamp = null;
            this.entryEpoch = null;
        }
    }

    /**
     * Captures the current switch state and step width {@code dt} from the netlist and
     * returns the cached factorization if present, or {@code null} on a miss.
     */
    Object lookup(final double dt) {
        final long dtBits = Double.doubleToRawLongBits(dt);
        if (bitmaskEligible) {
            long mask = 0L;
            boolean binary = true;
            for (int k = 0; k < switchCount; k++) {
                final long b = Double.doubleToRawLongBits(switchParams[k][0]);
                if (b == rOnBits[k]) {
                    mask |= (1L << k);
                } else if (b != rOffBits[k]) {
                    binary = false;
                    break;
                }
            }
            if (binary) {
                lastKeyIsBitmask = true;
                lastBitmask = mask;
                lastDtBits = dtBits;
                return getBitmask(mask, dtBits);
            }
        }
        lastKeyIsBitmask = false;
        ensureFallback();
        fallbackProbe.capture(switchParams, dtBits);
        return fallbackMap.get(fallbackProbe);
    }

    /**
     * Stores {@code factorization} under the exact switch state and {@code dt} captured by
     * the most recent {@link #lookup(double)} call.
     */
    void putLast(final Object factorization) {
        if (factorization == null) {
            return;
        }
        if (lastKeyIsBitmask) {
            putBitmask(lastBitmask, lastDtBits, factorization);
        } else {
            ensureFallback();
            final SwitchStateKey key = fallbackProbe.copy();
            if (!fallbackMap.containsKey(key) && size() >= maxEntries) {
                evictOneEntryForFallback();
            }
            fallbackMap.put(key, factorization);
        }
    }

    /**
     * Invalidates all cached factorizations in O(1) time via epoch bumping and refreshes
     * the expected binary {@code rOn}/{@code rOff} IEEE-754 bit patterns for the next
     * cache epoch. Performs a full array reset only on {@link Integer#MAX_VALUE} wraparound.
     */
    void clear() {
        if (bitmaskEligible) {
            if (bitmaskSize > 0) {
                bitmaskSize = 0;
                if (currentEpoch == Integer.MAX_VALUE) {
                    Arrays.fill(entryEpoch, 0);
                    Arrays.fill(values, null);
                    currentEpoch = 1;
                } else {
                    currentEpoch++;
                }
            }
            refreshBinaryResistanceBits();
        }
        if (fallbackMap != null && !fallbackMap.isEmpty()) {
            fallbackMap.clear();
        }
    }

    boolean isBitmaskEligible() {
        return bitmaskEligible;
    }

    boolean wasLastLookupBitmask() {
        return lastKeyIsBitmask;
    }

    int size() {
        return bitmaskSize + (fallbackMap != null ? fallbackMap.size() : 0);
    }

    private void refreshBinaryResistanceBits() {
        for (int k = 0; k < switchCount; k++) {
            final double[] p = switchParams[k];
            rOnBits[k] = Double.doubleToRawLongBits(p[rOnSlot[k]]);
            rOffBits[k] = Double.doubleToRawLongBits(p[rOffSlot[k]]);
        }
    }

    private Object getBitmask(final long mask, final long dtBits) {
        int slot = hashSlot(mask, dtBits);
        final int epoch = currentEpoch;
        while (true) {
            if (entryEpoch[slot] != epoch) {
                return null;
            }
            if (keys[slot] == mask && dtKeys[slot] == dtBits) {
                accessStamp[slot] = ++accessTick;
                return values[slot];
            }
            slot = (slot + 1) & tableMask;
        }
    }

    private void putBitmask(final long mask, final long dtBits, final Object factorization) {
        int slot = hashSlot(mask, dtBits);
        final int epoch = currentEpoch;
        while (true) {
            if (entryEpoch[slot] != epoch) {
                break;
            }
            if (keys[slot] == mask && dtKeys[slot] == dtBits) {
                values[slot] = factorization;
                accessStamp[slot] = ++accessTick;
                return;
            }
            slot = (slot + 1) & tableMask;
        }
        if (size() >= maxEntries) {
            if (fallbackMap != null && !fallbackMap.isEmpty()) {
                final var it = fallbackMap.entrySet().iterator();
                it.next();
                it.remove();
            } else {
                evictLeastRecentlyUsed();
            }
            slot = hashSlot(mask, dtBits);
            while (entryEpoch[slot] == epoch) {
                slot = (slot + 1) & tableMask;
            }
        }
        keys[slot] = mask;
        dtKeys[slot] = dtBits;
        values[slot] = factorization;
        accessStamp[slot] = ++accessTick;
        entryEpoch[slot] = epoch;
        bitmaskSize++;
    }

    private void evictLeastRecentlyUsed() {
        final int epoch = currentEpoch;
        int lruSlot = -1;
        long minStamp = Long.MAX_VALUE;
        for (int i = 0; i < values.length; i++) {
            if (entryEpoch[i] == epoch && accessStamp[i] < minStamp) {
                minStamp = accessStamp[i];
                lruSlot = i;
            }
        }
        if (lruSlot < 0) {
            return;
        }
        // Knuth Algorithm R backward-shift deletion (no tombstones)
        int hole = lruSlot;
        int curr = (hole + 1) & tableMask;
        while (entryEpoch[curr] == epoch) {
            final int home = hashSlot(keys[curr], dtKeys[curr]);
            if (((curr - home) & tableMask) >= ((curr - hole) & tableMask)) {
                keys[hole] = keys[curr];
                dtKeys[hole] = dtKeys[curr];
                values[hole] = values[curr];
                accessStamp[hole] = accessStamp[curr];
                entryEpoch[hole] = epoch;
                hole = curr;
            }
            curr = (curr + 1) & tableMask;
        }
        values[hole] = null;
        keys[hole] = 0L;
        dtKeys[hole] = 0L;
        accessStamp[hole] = 0L;
        entryEpoch[hole] = 0;
        bitmaskSize--;
    }

    private void evictOneEntryForFallback() {
        if (bitmaskSize > 0) {
            evictLeastRecentlyUsed();
        } else if (fallbackMap != null && !fallbackMap.isEmpty()) {
            final var it = fallbackMap.entrySet().iterator();
            it.next();
            it.remove();
        }
    }

    private int hashSlot(final long mask, final long dtBits) {
        long z = (mask * 0x9E3779B97F4A7C15L) ^ (dtBits * 0xBF58476D1CE4E5B9L);
        z ^= (z >>> 32);
        return (int) z & tableMask;
    }

    private void ensureFallback() {
        if (fallbackMap == null) {
            fallbackMap = new LinkedHashMap<>(maxEntries, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<SwitchStateKey, Object> eldest) {
                    return size() > maxEntries;
                }
            };
            fallbackProbe = new SwitchStateKey(switchCount);
        }
    }

    /** Exact IEEE-754 bit lookup key over every switch/diode resistance slot and {@code dt}. */
    private static final class SwitchStateKey {
        private final long[] bits;
        private long dtBits;
        private int hash;

        SwitchStateKey(final int size) {
            this.bits = new long[size];
        }

        private SwitchStateKey(final long[] bits, final long dtBits, final int hash) {
            this.bits = bits;
            this.dtBits = dtBits;
            this.hash = hash;
        }

        void capture(final double[][] switchParams, final long dtBits) {
            this.dtBits = dtBits;
            int h = Long.hashCode(dtBits);
            for (int k = 0; k < switchParams.length; k++) {
                final double[] p = switchParams[k];
                // Slot 0 holds the active stamped resistance for all classic switch/diode elements.
                final long b = (p != null && p.length > 0) ? Double.doubleToRawLongBits(p[0]) : 0L;
                bits[k] = b;
                h = 31 * h + Long.hashCode(b);
            }
            hash = h;
        }

        SwitchStateKey copy() {
            return new SwitchStateKey(bits.clone(), dtBits, hash);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof SwitchStateKey other)) {
                return false;
            }
            return this.hash == other.hash
                    && this.dtBits == other.dtBits
                    && Arrays.equals(this.bits, other.bits);
        }
    }
}
