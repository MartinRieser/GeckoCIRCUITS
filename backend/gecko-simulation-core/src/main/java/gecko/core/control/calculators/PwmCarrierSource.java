/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

/**
 * Exposes the normalized carrier state of a PWM or periodic waveform block
 * ({@link PwmThreePhaseCalculator}, {@link AbstractSignalCalculatorPeriodic})
 * so multi-rate control tasks can trigger natively on carrier valley, peak, or
 * custom phase events without requiring a physical schematic wire.
 */
public interface PwmCarrierSource {

    /**
     * Current normalized carrier phase in {@code [0, 1)}.
     * For center-aligned triangle carriers, {@code 0.0} is the valley (minimum)
     * and {@code 0.5} is the peak (maximum).
     */
    double carrierPhase();

    /** Monotonically increasing period index corresponding to {@link #carrierPhase()}. */
    long carrierPeriodIndex();

    /** Carrier frequency in Hz (0 if undefined). */
    double carrierFrequencyHz();
}
