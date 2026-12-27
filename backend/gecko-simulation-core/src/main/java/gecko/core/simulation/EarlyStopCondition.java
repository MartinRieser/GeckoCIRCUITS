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

import java.util.Objects;

/**
 * Optional early-termination condition evaluated on every accepted time step by
 * {@link HeadlessSimulationEngine}. When the watched signal satisfies the condition
 * continuously for at least {@link #holdDurationSec()} at simulation times
 * {@code >=} {@link #minTimeSec()}, the engine stops cleanly and records
 * {@code earlyStopped}, {@code earlyStopTime}, {@code earlyStopSignal}, and
 * {@code earlyStopReason} in {@link SimulationResult#getMetadata()}.
 */
public final class EarlyStopCondition {

    /** Comparison operator applied to the watched signal sample. */
    public enum Operator {
        /** Triggers when {@code value >= threshold}. */
        GE,
        /** Triggers when {@code value <= threshold}. */
        LE,
        /** Triggers when {@code |value| >= threshold}. */
        ABS_GE,
        /** Triggers when {@code |value| <= threshold}. */
        ABS_LE,
        /** Triggers when {@code |value - threshold| <= tolerance}. */
        WITHIN_BAND
    }

    private final String signal;
    private final Operator operator;
    private final double threshold;
    private final double tolerance;
    private final double holdDurationSec;
    private final double minTimeSec;
    private final String label;

    /**
     * Creates an early-stop condition.
     *
     * @param signal          signal name to watch (does not need to be in {@code config.getSignals()})
     * @param operator        comparison operator
     * @param threshold       threshold (or target for {@link Operator#WITHIN_BAND})
     * @param tolerance       half-band tolerance for {@link Operator#WITHIN_BAND} ({@code >= 0})
     * @param holdDurationSec continuous duration the condition must hold before stopping ({@code >= 0})
     * @param minTimeSec      earliest simulation time at which the condition is armed ({@code >= 0})
     * @param label           optional human-readable label (defaults to a formatted description)
     */
    public EarlyStopCondition(final String signal,
                              final Operator operator,
                              final double threshold,
                              final double tolerance,
                              final double holdDurationSec,
                              final double minTimeSec,
                              final String label) {
        if (signal == null || signal.isBlank()) {
            throw new IllegalArgumentException("EarlyStopCondition signal must not be blank");
        }
        this.signal = signal.trim();
        this.operator = Objects.requireNonNull(operator, "EarlyStopCondition operator must not be null");
        if (!Double.isFinite(threshold)) {
            throw new IllegalArgumentException("EarlyStopCondition threshold must be finite: " + threshold);
        }
        if ((operator == Operator.ABS_GE || operator == Operator.ABS_LE) && threshold < 0.0) {
            throw new IllegalArgumentException(
                    "EarlyStopCondition threshold must be >= 0 for " + operator + ": " + threshold);
        }
        if (!Double.isFinite(tolerance) || tolerance < 0.0) {
            throw new IllegalArgumentException("EarlyStopCondition tolerance must be finite and >= 0: " + tolerance);
        }
        if (!Double.isFinite(holdDurationSec) || holdDurationSec < 0.0) {
            throw new IllegalArgumentException(
                    "EarlyStopCondition holdDurationSec must be finite and >= 0: " + holdDurationSec);
        }
        if (!Double.isFinite(minTimeSec) || minTimeSec < 0.0) {
            throw new IllegalArgumentException(
                    "EarlyStopCondition minTimeSec must be finite and >= 0: " + minTimeSec);
        }
        this.threshold = threshold;
        this.tolerance = tolerance;
        this.holdDurationSec = holdDurationSec;
        this.minTimeSec = minTimeSec;
        this.label = (label != null && !label.isBlank()) ? label.trim() : defaultLabel();
    }

    private String defaultLabel() {
        return switch (operator) {
            case GE -> signal + " >= " + threshold;
            case LE -> signal + " <= " + threshold;
            case ABS_GE -> "|" + signal + "| >= " + threshold;
            case ABS_LE -> "|" + signal + "| <= " + threshold;
            case WITHIN_BAND -> "|" + signal + " - " + threshold + "| <= " + tolerance;
        };
    }

    /** Returns the watched signal name. */
    public String signal() {
        return signal;
    }

    /** Returns the comparison operator. */
    public Operator operator() {
        return operator;
    }

    /** Returns the threshold (or target value for {@link Operator#WITHIN_BAND}). */
    public double threshold() {
        return threshold;
    }

    /** Returns the tolerance half-band for {@link Operator#WITHIN_BAND}. */
    public double tolerance() {
        return tolerance;
    }

    /** Returns the required continuous hold duration in seconds. */
    public double holdDurationSec() {
        return holdDurationSec;
    }

    /** Returns the earliest simulation time in seconds when the condition is armed. */
    public double minTimeSec() {
        return minTimeSec;
    }

    /** Returns the human-readable condition label. */
    public String label() {
        return label;
    }

    /**
     * Evaluates whether a sampled value satisfies this condition.
     * Non-finite values always return {@code false}.
     */
    public boolean matches(final double value) {
        if (!Double.isFinite(value)) {
            return false;
        }
        return switch (operator) {
            case GE -> value >= threshold;
            case LE -> value <= threshold;
            case ABS_GE -> Math.abs(value) >= threshold;
            case ABS_LE -> Math.abs(value) <= threshold;
            case WITHIN_BAND -> Math.abs(value - threshold) <= tolerance;
        };
    }

    @Override
    public String toString() {
        return "EarlyStopCondition[" + label + ", hold=" + holdDurationSec + "s, minTime=" + minTimeSec + "s]";
    }
}
