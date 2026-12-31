/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import gecko.core.control.calculators.ControlBlockConfig.TaskConfig;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared multi-rate control task scheduler used by both {@link ScriptBlockCalculator}
 * and {@link CLibraryCalculator}.
 *
 * <p>Tasks execute in top-to-bottom table order whenever multiple tasks are due
 * on the same simulation tick. Supported trigger modes:</p>
 * <ul>
 *   <li>{@link ControlBlockConfig#TRIGGER_EVERY_STEP}</li>
 *   <li>{@link ControlBlockConfig#TRIGGER_FIXED_FREQ} (with optional phase offset)</li>
 *   <li>{@link ControlBlockConfig#TRIGGER_PIN_EDGE} (rising / falling / both, threshold, divider)</li>
 *   <li>{@link ControlBlockConfig#TRIGGER_SIGNAL_EDGE} (wireless named signal binding)</li>
 *   <li>{@link ControlBlockConfig#TRIGGER_PWM_EVENT} (valley / peak / valley+peak / custom phase)</li>
 *   <li>{@link ControlBlockConfig#TRIGGER_TASK_DIVIDER} (every {@code divider}-th fire of a parent task)</li>
 * </ul>
 *
 * <p>Each task maintains its own elapsed {@code dt} interval and optional
 * shadow-register pipeline delay queue; output pins marked {@code immediate}
 * bypass pipeline delay so debug/telemetry values update without buffering.</p>
 */
public final class ControlTaskScheduler {

    private static final double EPS = 1e-12;

    /** Runtime state for one scheduled task entry. */
    public static final class TaskSlot {
        public final int index;
        public final TaskConfig config;

        boolean initialized;
        long nextTick;
        boolean prevTrigHigh;
        boolean prevSignalInit;
        long edgeCount;
        long fireCount;
        double lastFireTime;
        double lastParentSeenCount;
        long prevPwmPeriodIdx;
        double prevPwmPhase;
        boolean pwmInitialized;
        Deque<double[]> pipeline;
        double[] boundSignal;
        PwmCarrierSource boundPwm;

        TaskSlot(int index, TaskConfig config) {
            this.index = index;
            this.config = config;
        }
    }

    private final List<TaskSlot> slots;
    private final Map<String, TaskSlot> slotByName = new HashMap<>();
    private final Map<String, double[]> signalBindings = new HashMap<>();
    private final Map<String, PwmCarrierSource> pwmBindings = new HashMap<>();

    public ControlTaskScheduler(List<TaskConfig> tasks) {
        this.slots = new ArrayList<>(tasks != null ? tasks.size() : 0);
        if (tasks != null) {
            for (int i = 0; i < tasks.size(); i++) {
                TaskSlot slot = new TaskSlot(i, tasks.get(i));
                this.slots.add(slot);
                this.slotByName.put(slot.config.name(), slot);
            }
        }
    }

    public List<TaskSlot> slots() {
        return slots;
    }

    public boolean isEmpty() {
        return slots.isEmpty();
    }

    /**
     * Returns {@code true} if at least one task in this scheduler produces
     * time-predictable periodic events ({@code FIXED_FREQ} or bound {@code PWM_EVENT}).
     */
    public boolean hasPeriodicEvents() {
        for (TaskSlot slot : slots) {
            TaskConfig cfg = slot.config;
            String mode = cfg.triggerMode();
            if (ControlBlockConfig.TRIGGER_FIXED_FREQ.equals(mode)) {
                double freq = cfg.freqHz();
                if (Double.isFinite(freq) && freq > 0.0 && (1.0 / freq) > 0.0) {
                    return true;
                }
            } else if (ControlBlockConfig.TRIGGER_PWM_EVENT.equals(mode)) {
                PwmCarrierSource pwm = slot.boundPwm;
                if (pwm != null) {
                    double f = pwm.carrierFrequencyHz();
                    if (Double.isFinite(f) && f > 0.0 && (1.0 / f) > 0.0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Returns the earliest scheduled future tick time strictly after {@code currentTime} [s]
     * across all {@code FIXED_FREQ} and {@code PWM_EVENT} tasks in this scheduler, or
     * {@link Double#POSITIVE_INFINITY} when no time-predictable tasks are configured.
     *
     * @param currentTime current simulation time [s]
     * @return next scheduled event time strictly after {@code currentTime}, or
     *         {@link Double#POSITIVE_INFINITY} if none exists
     */
    public double nextEventTime(final double currentTime) {
        if (!Double.isFinite(currentTime)) {
            return Double.POSITIVE_INFINITY;
        }
        final double t = Math.max(0.0, currentTime);
        double best = Double.POSITIVE_INFINITY;
        for (TaskSlot slot : slots) {
            TaskConfig cfg = slot.config;
            String mode = cfg.triggerMode();
            if (ControlBlockConfig.TRIGGER_FIXED_FREQ.equals(mode)) {
                double freq = cfg.freqHz();
                if (Double.isFinite(freq) && freq > 0.0) {
                    double period = 1.0 / freq;
                    if (period <= 0.0) {
                        continue;
                    }
                    double timeEps = Math.max(1e-15, EPS * period);
                    double offset = cfg.phaseOffsetSec();
                    if (!slot.initialized) {
                        if (offset > t + timeEps) {
                            best = Math.min(best, offset);
                        } else {
                            long k = (long) Math.floor((t - offset) / period + 1e-9) + 1L;
                            double tNext = offset + k * period;
                            if (tNext > t + timeEps) {
                                best = Math.min(best, tNext);
                            }
                        }
                    } else {
                        double tNext = offset + slot.nextTick * period;
                        if (tNext <= t + timeEps) {
                            long k = (long) Math.floor((t - offset) / period + 1e-9) + 1L;
                            tNext = offset + k * period;
                        }
                        if (tNext > t + timeEps) {
                            best = Math.min(best, tNext);
                        }
                    }
                }
            } else if (ControlBlockConfig.TRIGGER_PWM_EVENT.equals(mode)) {
                PwmCarrierSource pwm = slot.boundPwm;
                if (pwm != null) {
                    double f = pwm.carrierFrequencyHz();
                    if (Double.isFinite(f) && f > 0.0) {
                        double period = 1.0 / f;
                        if (period <= 0.0) {
                            continue;
                        }
                        double timeEps = Math.max(1e-15, EPS * period);
                        long mBase = (long) Math.floor(t * f + EPS);
                        String ev = cfg.pwmEvent();
                        if (ControlBlockConfig.PWM_PEAK.equals(ev)) {
                            best = Math.min(best, nextPhaseTime(t, mBase, period, 0.5, timeEps));
                        } else if (ControlBlockConfig.PWM_VALLEY_PEAK.equals(ev)) {
                            best = Math.min(best, nextPhaseTime(t, mBase, period, 0.0, timeEps));
                            best = Math.min(best, nextPhaseTime(t, mBase, period, 0.5, timeEps));
                        } else if (ControlBlockConfig.PWM_CUSTOM_PHASE.equals(ev)) {
                            double phase = cfg.pwmPhase();
                            if (Double.isFinite(phase)) {
                                best = Math.min(best, nextPhaseTime(t, mBase, period, wrap01(phase), timeEps));
                            }
                        } else {
                            best = Math.min(best, nextPhaseTime(t, mBase, period, 0.0, timeEps));
                        }
                    }
                }
            }
        }
        return best;
    }

    private static double nextPhaseTime(double t, long mBase, double period, double phase, double timeEps) {
        double t0 = (mBase + phase) * period;
        if (t0 > t + timeEps) {
            return t0;
        }
        return (mBase + 1L + phase) * period;
    }

    /** Binds a named wireless control signal array for {@code SIGNAL_EDGE} tasks. */
    public void bindSignal(String signalName, double[] signalArray) {
        if (signalName == null || signalName.isBlank() || signalArray == null) {
            return;
        }
        String key = signalName.trim();
        signalBindings.put(key, signalArray);
        for (TaskSlot slot : slots) {
            if (ControlBlockConfig.TRIGGER_SIGNAL_EDGE.equals(slot.config.triggerMode())
                    && key.equalsIgnoreCase(slot.config.triggerSignal())) {
                slot.boundSignal = signalArray;
            }
        }
    }

    /** Binds a PWM or periodic carrier source block for {@code PWM_EVENT} tasks. */
    public void bindPwmSource(String blockName, PwmCarrierSource source) {
        if (blockName == null || blockName.isBlank() || source == null) {
            return;
        }
        String key = blockName.trim();
        pwmBindings.put(key, source);
        for (TaskSlot slot : slots) {
            if (ControlBlockConfig.TRIGGER_PWM_EVENT.equals(slot.config.triggerMode())
                    && key.equalsIgnoreCase(slot.config.pwmBlock())) {
                slot.boundPwm = source;
            }
        }
    }

    /** Resets all task timing, edge-detection, and pipeline-delay buffers. */
    public void reset(int numOutputs) {
        int outLen = Math.max(1, numOutputs);
        for (TaskSlot slot : slots) {
            slot.initialized = false;
            slot.nextTick = 0L;
            slot.prevTrigHigh = false;
            slot.prevSignalInit = false;
            slot.edgeCount = 0L;
            slot.fireCount = 0L;
            slot.lastFireTime = 0.0;
            slot.lastParentSeenCount = 0.0;
            slot.prevPwmPeriodIdx = 0L;
            slot.prevPwmPhase = 0.0;
            slot.pwmInitialized = false;
            int delay = slot.config.pipelineDelay();
            slot.pipeline = new ArrayDeque<>(delay + 1);
            for (int d = 0; d < delay; d++) {
                slot.pipeline.addLast(new double[outLen]);
            }
            if (ControlBlockConfig.TRIGGER_SIGNAL_EDGE.equals(slot.config.triggerMode())
                    && slot.boundSignal == null) {
                slot.boundSignal = lookupIgnoreCase(signalBindings, slot.config.triggerSignal());
            }
            if (ControlBlockConfig.TRIGGER_PWM_EVENT.equals(slot.config.triggerMode())
                    && slot.boundPwm == null) {
                slot.boundPwm = lookupIgnoreCase(pwmBindings, slot.config.pwmBlock());
            }
        }
    }

    /**
     * Evaluates all tasks for the current simulation tick in two passes:
     * non-divider tasks first, then {@code TASK_DIVIDER} chains (up to
     * {@code slots.size()} passes so a child task placed <em>above</em> its
     * parent in the table still executes on the same shared tick in exact
     * top-to-bottom table order).
     */
    public boolean[] evaluateDueTasks(double t, double[][] inputs) {
        int n = slots.size();
        boolean[] due = new boolean[n];
        boolean[] isDivider = new boolean[n];
        for (int i = 0; i < n; i++) {
            TaskSlot slot = slots.get(i);
            if (ControlBlockConfig.TRIGGER_TASK_DIVIDER.equals(slot.config.triggerMode())) {
                isDivider[i] = true;
            } else {
                due[i] = isNonDividerDue(slot, t, inputs);
            }
        }
        boolean[] resolved = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (!isDivider[i]) {
                resolved[i] = true;
            }
        }
        for (int pass = 0; pass < n; pass++) {
            boolean progressed = false;
            for (int i = 0; i < n; i++) {
                if (resolved[i]) {
                    continue;
                }
                TaskSlot slot = slots.get(i);
                TaskSlot parent = slotByName.get(slot.config.parentTask());
                if (parent == null || parent.index == i) {
                    due[i] = false;
                    resolved[i] = true;
                    progressed = true;
                } else if (resolved[parent.index]) {
                    if (due[parent.index]) {
                        int div = Math.max(1, slot.config.divider());
                        due[i] = (slot.edgeCount % div) == 0L;
                        slot.edgeCount++;
                    }
                    resolved[i] = true;
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
        }
        return due;
    }

    /**
     * Evaluates whether {@code slot} should execute on the current simulation tick.
     *
     * @param slot task slot (evaluated in table order)
     * @param t current simulation time in seconds
     * @param inputs block input signal values
     * @param firedThisTick set of task names that already fired on this tick
     * @return true when this task should execute now
     */
    public boolean isDue(TaskSlot slot, double t, double[][] inputs, Map<String, Boolean> firedThisTick) {
        if (ControlBlockConfig.TRIGGER_TASK_DIVIDER.equals(slot.config.triggerMode())) {
            return isDividerDue(slot, firedThisTick);
        }
        return isNonDividerDue(slot, t, inputs);
    }

    private boolean isNonDividerDue(TaskSlot slot, double t, double[][] inputs) {
        TaskConfig cfg = slot.config;
        return switch (cfg.triggerMode()) {
            case ControlBlockConfig.TRIGGER_FIXED_FREQ -> isFixedFreqDue(slot, t);
            case ControlBlockConfig.TRIGGER_PIN_EDGE -> {
                double val = readInput(inputs, cfg.triggerPin());
                yield isEdgeDue(slot, val);
            }
            case ControlBlockConfig.TRIGGER_SIGNAL_EDGE -> {
                double val = (slot.boundSignal != null && slot.boundSignal.length > 0)
                        ? slot.boundSignal[0] : 0.0;
                yield isEdgeDue(slot, val);
            }
            case ControlBlockConfig.TRIGGER_PWM_EVENT -> isPwmDue(slot);
            default -> true; // EVERY_STEP
        };
    }

    /** Computes the elapsed {@code dt} to pass into {@code slot} and records this firing. */
    public double markFiredAndComputeDt(TaskSlot slot, double t, double solverDeltaT) {
        double dt;
        if (slot.initialized && t > slot.lastFireTime) {
            dt = t - slot.lastFireTime;
        } else {
            dt = nominalPeriod(slot, solverDeltaT);
        }
        slot.lastFireTime = t;
        slot.fireCount++;
        slot.initialized = true;
        return dt;
    }

    /**
     * Applies this task's shadow-register pipeline delay to the freshly computed
     * outputs, bypassing any output pin marked {@code immediate} in {@code blockConfig}.
     */
    public void applyPipelineDelay(TaskSlot slot,
                                   double[] computed,
                                   double[] emittedOut,
                                   ControlBlockConfig blockConfig) {
        int delay = slot.config.pipelineDelay();
        int nOut = Math.min(computed.length, emittedOut.length);
        if (delay <= 0 || slot.pipeline == null) {
            System.arraycopy(computed, 0, emittedOut, 0, nOut);
            return;
        }
        double[] snapshot = new double[nOut];
        System.arraycopy(computed, 0, snapshot, 0, nOut);
        slot.pipeline.addLast(snapshot);
        double[] delayed = slot.pipeline.removeFirst();
        for (int i = 0; i < nOut; i++) {
            if (blockConfig != null && blockConfig.isOutputImmediate(i)) {
                emittedOut[i] = computed[i];
            } else {
                emittedOut[i] = i < delayed.length ? delayed[i] : 0.0;
            }
        }
    }

    private boolean isFixedFreqDue(TaskSlot slot, double t) {
        double freq = slot.config.freqHz();
        if (freq <= 0.0) {
            return true;
        }
        double period = 1.0 / freq;
        double offset = slot.config.phaseOffsetSec();
        if (t + EPS < offset) {
            return false;
        }
        double shifted = t - offset;
        if (!slot.initialized || shifted + EPS >= slot.nextTick * period) {
            slot.nextTick = (long) Math.floor(shifted / period + 1e-9) + 1L;
            return true;
        }
        return false;
    }

    private boolean isEdgeDue(TaskSlot slot, double signalVal) {
        boolean high = signalVal > slot.config.threshold();
        if (!slot.prevSignalInit) {
            slot.prevTrigHigh = high;
            slot.prevSignalInit = true;
            return false;
        }
        boolean rising = high && !slot.prevTrigHigh;
        boolean falling = !high && slot.prevTrigHigh;
        slot.prevTrigHigh = high;

        boolean matched = switch (slot.config.edgeMode()) {
            case ControlBlockConfig.EDGE_FALLING -> falling;
            case ControlBlockConfig.EDGE_BOTH -> rising || falling;
            default -> rising;
        };
        if (!matched) {
            return false;
        }
        int div = Math.max(1, slot.config.divider());
        boolean fire = (slot.edgeCount % div) == 0L;
        slot.edgeCount++;
        return fire;
    }

    private boolean isPwmDue(TaskSlot slot) {
        PwmCarrierSource pwm = slot.boundPwm;
        if (pwm == null) {
            return false;
        }
        long periodIdx = pwm.carrierPeriodIndex();
        double phase = pwm.carrierPhase();
        if (!slot.pwmInitialized) {
            slot.prevPwmPeriodIdx = periodIdx;
            slot.prevPwmPhase = phase;
            slot.pwmInitialized = true;
            String ev = slot.config.pwmEvent();
            boolean atZero = phase <= 1e-9;
            boolean initMatch = atZero && (ControlBlockConfig.PWM_VALLEY.equals(ev)
                    || ControlBlockConfig.PWM_VALLEY_PEAK.equals(ev)
                    || (ControlBlockConfig.PWM_CUSTOM_PHASE.equals(ev) && slot.config.pwmPhase() <= 1e-9));
            if (initMatch) {
                slot.edgeCount++;
                return true;
            }
            return false;
        }
        double prevU = slot.prevPwmPeriodIdx + slot.prevPwmPhase;
        double currU = periodIdx + phase;
        slot.prevPwmPeriodIdx = periodIdx;
        slot.prevPwmPhase = phase;
        if (currU <= prevU + EPS) {
            return false;
        }
        boolean crossed = switch (slot.config.pwmEvent()) {
            case ControlBlockConfig.PWM_PEAK -> crossedTarget(prevU, currU, 0.5);
            case ControlBlockConfig.PWM_VALLEY_PEAK ->
                    crossedTarget(prevU, currU, 0.0) || crossedTarget(prevU, currU, 0.5);
            case ControlBlockConfig.PWM_CUSTOM_PHASE ->
                    crossedTarget(prevU, currU, wrap01(slot.config.pwmPhase()));
            default -> crossedTarget(prevU, currU, 0.0); // VALLEY
        };
        if (!crossed) {
            return false;
        }
        int div = Math.max(1, slot.config.divider());
        boolean fire = (slot.edgeCount % div) == 0L;
        slot.edgeCount++;
        return fire;
    }

    private boolean isDividerDue(TaskSlot slot, Map<String, Boolean> firedThisTick) {
        String parentName = slot.config.parentTask();
        if (parentName.isEmpty()) {
            return false;
        }
        TaskSlot parent = slotByName.get(parentName);
        if (parent == null) {
            return false;
        }
        // Check if parent fired on this tick (handles both parent-before-child and parent-after-child order)
        boolean parentFired = Boolean.TRUE.equals(firedThisTick.get(parentName))
                || parent.fireCount > slot.lastParentSeenCount;
        if (!parentFired) {
            return false;
        }
        slot.lastParentSeenCount = parent.fireCount;
        int div = Math.max(1, slot.config.divider());
        boolean fire = (slot.edgeCount % div) == 0L;
        slot.edgeCount++;
        return fire;
    }

    private double nominalPeriod(TaskSlot slot, double solverDeltaT) {
        TaskConfig cfg = slot.config;
        return switch (cfg.triggerMode()) {
            case ControlBlockConfig.TRIGGER_FIXED_FREQ ->
                    cfg.freqHz() > 0.0 ? 1.0 / cfg.freqHz() : solverDeltaT;
            case ControlBlockConfig.TRIGGER_PWM_EVENT -> {
                if (slot.boundPwm != null && slot.boundPwm.carrierFrequencyHz() > 0.0) {
                    double base = 1.0 / slot.boundPwm.carrierFrequencyHz();
                    if (ControlBlockConfig.PWM_VALLEY_PEAK.equals(cfg.pwmEvent())) {
                        base *= 0.5;
                    }
                    yield base * Math.max(1, cfg.divider());
                }
                yield solverDeltaT;
            }
            case ControlBlockConfig.TRIGGER_TASK_DIVIDER -> {
                TaskSlot parent = slotByName.get(cfg.parentTask());
                if (parent != null) {
                    yield nominalPeriod(parent, solverDeltaT) * Math.max(1, cfg.divider());
                }
                yield solverDeltaT;
            }
            default -> solverDeltaT;
        };
    }

    private static double readInput(double[][] inputs, int index) {
        if (inputs == null || index < 0 || index >= inputs.length || inputs[index] == null || inputs[index].length == 0) {
            return 0.0;
        }
        return inputs[index][0];
    }

    private static boolean crossedTarget(double prevU, double currU, double targetPhase) {
        double p = wrap01(targetPhase);
        long kStart = (long) Math.floor(prevU - p + EPS) + 1L;
        long kEnd = (long) Math.floor(currU - p + EPS);
        return kEnd >= kStart;
    }

    private static double wrap01(double value) {
        double r = value % 1.0;
        return r < 0.0 ? r + 1.0 : r;
    }

    private static <T> T lookupIgnoreCase(Map<String, T> map, String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        T exact = map.get(key);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, T> entry : map.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
