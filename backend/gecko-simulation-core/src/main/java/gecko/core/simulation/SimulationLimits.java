/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.simulation;

/**
 * Shared simulation limit constants and clamping helpers used by
 * {@code gecko-rest-api} and {@code gecko-mcp}.
 */
public final class SimulationLimits {

    /** Maximum safe step count for arithmetic checks before overflowing 64-bit {@code long}. */
    public static final long MAX_STEP_ARITHMETIC = Long.MAX_VALUE / 4L;

    /** Default cap on recorded waveform rows when the caller omits {@code maxPoints}. */
    public static final long DEFAULT_MAX_RECORDED_ROWS = 50_000L;

    /** Minimum allowed {@code maxPoints} value. */
    public static final long MIN_RECORDED_ROWS = 100L;

    /** Hard maximum allowed {@code maxPoints} value. */
    public static final long ABSOLUTE_MAX_RECORDED_ROWS = 2_000_000L;

    /** Default wall-clock budget per simulation/continuation run, in seconds. */
    public static final int DEFAULT_TIMEOUT_SECONDS = 120;

    /** Minimum allowed {@code timeoutSeconds} value. */
    public static final int MIN_TIMEOUT_SECONDS = 5;

    /** Maximum allowed {@code timeoutSeconds} value (1 hour). */
    public static final int MAX_TIMEOUT_SECONDS = 3_600;

    /** Grace period added to {@code timeoutSeconds} when HTTP clients poll a running simulation. */
    public static final long POLL_GRACE_MS = 10_000L;

    private SimulationLimits() {
    }

    /** Clamps an optional {@code maxPoints} request value into {@code [MIN_RECORDED_ROWS, ABSOLUTE_MAX_RECORDED_ROWS]}. */
    public static long clampMaxPoints(Integer maxPoints) {
        if (maxPoints == null) {
            return DEFAULT_MAX_RECORDED_ROWS;
        }
        return Math.max(MIN_RECORDED_ROWS, Math.min(ABSOLUTE_MAX_RECORDED_ROWS, maxPoints));
    }

    /** Clamps an optional {@code timeoutSeconds} request value into {@code [MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS]}. */
    public static int clampTimeoutSeconds(Integer timeoutSeconds) {
        if (timeoutSeconds == null) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        return Math.max(MIN_TIMEOUT_SECONDS, Math.min(MAX_TIMEOUT_SECONDS, timeoutSeconds));
    }
}
