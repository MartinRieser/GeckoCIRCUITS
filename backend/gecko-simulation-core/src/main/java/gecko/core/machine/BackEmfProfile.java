/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.machine;

/**
 * Normalized three-phase permanent-magnet back-EMF shape and optional cogging torque.
 *
 * <p>Sign convention matches the amplitude-invariant {@code ParkTransform} used
 * throughout GeckoCIRCUITS: for sinusoidal mode, {@code f_k(theta_e) = -sin(theta_e - 2*pi*k/3)},
 * so {@code sum(f_k * i_k) = 1.5 * i_q} and {@code T_e = 1.5 * p * psi_m * i_q}.</p>
 */
public final class BackEmfProfile {

    /** Back-EMF waveform shape selector. */
    public enum Mode {
        /** Ideal sinusoidal back-EMF (standard PMSM / IPMSM). */
        SINUSOIDAL(0),
        /** 120-degree flat-top trapezoidal back-EMF (brushless DC / BLDC). */
        TRAPEZOIDAL_BLDC(1),
        /** Sinusoidal fundamental plus configurable 5th and 7th space harmonics. */
        CUSTOM_HARMONICS(2);

        private final int code;

        Mode(final int code) {
            this.code = code;
        }

        /** Returns the numeric mode code persisted in `.ipes` parameter slots. */
        public int getCode() {
            return code;
        }

        /** Maps a numeric mode code to its {@link Mode}, defaulting to {@link #SINUSOIDAL}. */
        public static Mode fromCode(final int code) {
            return switch (code) {
                case 1 -> TRAPEZOIDAL_BLDC;
                case 2 -> CUSTOM_HARMONICS;
                default -> SINUSOIDAL;
            };
        }
    }

    private static final double TWO_PI = 2.0 * Math.PI;
    private static final double PHASE_SHIFT = TWO_PI / 3.0;
    private static final double SIXTH_PI = Math.PI / 6.0;
    private static final double FIVE_SIXTH_PI = 5.0 * Math.PI / 6.0;
    private static final double SEVEN_SIXTH_PI = 7.0 * Math.PI / 6.0;
    private static final double ELEVEN_SIXTH_PI = 11.0 * Math.PI / 6.0;

    private final Mode mode;
    private final double h5;
    private final double h7;
    private final double coggingAmplitude;
    private final double coggingOrder;
    private final double coggingPhase;

    public BackEmfProfile(final Mode mode,
                          final double h5,
                          final double h7,
                          final double coggingAmplitude,
                          final double coggingOrder,
                          final double coggingPhase) {
        this.mode = mode != null ? mode : Mode.SINUSOIDAL;
        this.h5 = Double.isFinite(h5) ? h5 : 0.0;
        this.h7 = Double.isFinite(h7) ? h7 : 0.0;
        this.coggingAmplitude = Double.isFinite(coggingAmplitude) ? Math.max(0.0, coggingAmplitude) : 0.0;
        this.coggingOrder = Double.isFinite(coggingOrder) && coggingOrder > 0.0 ? coggingOrder : 0.0;
        this.coggingPhase = Double.isFinite(coggingPhase) ? coggingPhase : 0.0;
    }

    /** Creates an ideal sinusoidal profile without harmonics or cogging torque. */
    public static BackEmfProfile sinusoidal() {
        return new BackEmfProfile(Mode.SINUSOIDAL, 0.0, 0.0, 0.0, 0.0, 0.0);
    }

    /** Returns the active back-EMF waveform mode. */
    public Mode getMode() {
        return mode;
    }

    /** Returns the relative 5th harmonic back-EMF amplitude (per-unit of fundamental). */
    public double getH5() {
        return h5;
    }

    /** Returns the relative 7th harmonic back-EMF amplitude (per-unit of fundamental). */
    public double getH7() {
        return h7;
    }

    /** Returns the peak cogging torque amplitude [N·m]. */
    public double getCoggingAmplitude() {
        return coggingAmplitude;
    }

    /** Returns the cogging torque harmonic order (cycles per mechanical revolution). */
    public double getCoggingOrder() {
        return coggingOrder;
    }

    /**
     * Evaluates the normalized phase back-EMF shape {@code [f_a, f_b, f_c]} at
     * electrical angle {@code thetaE} [rad]. Multiply by {@code omegaE * psiM} to
     * obtain the phase back-EMF voltage in Volts.
     */
    public double[] normalizedPhaseEmf(final double thetaE) {
        final double[] out = new double[3];
        normalizedPhaseEmf(thetaE, out);
        return out;
    }

    /** Allocation-free variant writing into {@code out[0..2]}. */
    public void normalizedPhaseEmf(final double thetaE, final double[] out) {
        for (int k = 0; k < 3; k++) {
            final double angle = thetaE - k * PHASE_SHIFT;
            out[k] = switch (mode) {
                case SINUSOIDAL -> -Math.sin(angle);
                case TRAPEZOIDAL_BLDC -> -trapezoidalShape(angle);
                case CUSTOM_HARMONICS -> -Math.sin(angle)
                        - h5 * Math.sin(5.0 * angle)
                        - h7 * Math.sin(7.0 * angle);
            };
        }
    }

    /**
     * Evaluates the angle-periodic cogging torque at mechanical angle {@code thetaM} [rad].
     */
    public double coggingTorque(final double thetaM) {
        if (coggingAmplitude == 0.0 || coggingOrder == 0.0) {
            return 0.0;
        }
        return coggingAmplitude * Math.sin(coggingOrder * thetaM + coggingPhase);
    }

    /**
     * Unit-amplitude 120-degree flat-top trapezoidal waveform matching the phase of
     * {@code sin(angle)}: rises linearly on {@code [-pi/6, pi/6]}, holds {@code +1}
     * on {@code [pi/6, 5pi/6]}, falls linearly on {@code [5pi/6, 7pi/6]}, and holds
     * {@code -1} on {@code [7pi/6, 11pi/6]}.
     */
    static double trapezoidalShape(final double angleRad) {
        double a = angleRad % TWO_PI;
        if (a < 0.0) {
            a += TWO_PI;
        }
        if (a < SIXTH_PI) {
            return a / SIXTH_PI;
        } else if (a < FIVE_SIXTH_PI) {
            return 1.0;
        } else if (a < SEVEN_SIXTH_PI) {
            return 1.0 - (a - FIVE_SIXTH_PI) / SIXTH_PI;
        } else if (a < ELEVEN_SIXTH_PI) {
            return -1.0;
        } else {
            return -1.0 + (a - ELEVEN_SIXTH_PI) / SIXTH_PI;
        }
    }
}
