/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.circuit.losscalculation;

/**
 * Per-device (or wildcard {@value #WILDCARD}) scaled-energy switching loss
 * configuration for a simulation run.
 *
 * @param deviceName target semiconductor component name, or {@value #WILDCARD} for all devices
 * @param eOnJ turn-on reference switching energy [J]
 * @param eOffJ turn-off reference switching energy [J]
 * @param iRefA reference current [A] (&gt; 0)
 * @param vRefV reference blocking voltage [V] (&gt; 0)
 * @param tempCoeff linear temperature coefficient [1/°C]
 */
public record SwitchingLossConfig(
        String deviceName,
        double eOnJ,
        double eOffJ,
        double iRefA,
        double vRefV,
        double tempCoeff
) {
    /** Wildcard device name matching every semiconductor discovered in the netlist. */
    public static final String WILDCARD = "*";

    private static final double DEFAULT_I_REF_A = 10.0;
    private static final double DEFAULT_V_REF_V = 600.0;

    public SwitchingLossConfig {
        if (deviceName == null || deviceName.isBlank()) {
            throw new IllegalArgumentException("Switching loss deviceName must not be null or blank");
        }
        if (!Double.isFinite(eOnJ) || eOnJ < 0.0) {
            throw new IllegalArgumentException("eOnJ must be finite and >= 0, got: " + eOnJ);
        }
        if (!Double.isFinite(eOffJ) || eOffJ < 0.0) {
            throw new IllegalArgumentException("eOffJ must be finite and >= 0, got: " + eOffJ);
        }
        if (!Double.isFinite(iRefA) || iRefA <= 0.0) {
            throw new IllegalArgumentException("iRefA must be finite and > 0, got: " + iRefA);
        }
        if (!Double.isFinite(vRefV) || vRefV <= 0.0) {
            throw new IllegalArgumentException("vRefV must be finite and > 0, got: " + vRefV);
        }
        if (!Double.isFinite(tempCoeff)) {
            throw new IllegalArgumentException("tempCoeff must be finite, got: " + tempCoeff);
        }
    }

    /** Creates a zero-energy config disabling switching losses for the given device (or {@value #WILDCARD}). */
    public static SwitchingLossConfig disabled(String deviceName) {
        return new SwitchingLossConfig(deviceName, 0.0, 0.0, DEFAULT_I_REF_A, DEFAULT_V_REF_V, 0.0);
    }
}
