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
 * Composable mechanical load torque interface coupled to {@link MechanicalShaftRuntime}.
 *
 * <p>Implementations compute opposing load torque in the load's own coordinate frame
 * (after gearbox reduction {@link #gearRatio()}). Positive torque opposes positive
 * angular velocity; negative torque assists rotation (e.g. regenerative braking or
 * gravity-assisted descent).</p>
 */
public interface MechanicalLoadModel {

    /**
     * Computes opposing load torque [N·m] at the load shaft (positive opposes positive speed).
     *
     * @param omegaM mechanical angular velocity at the load shaft [rad/s]
     * @param thetaM mechanical angular position at the load shaft [rad]
     * @param time simulation time [s]
     * @param dt simulation timestep [s]
     * @param externalSignal optional external control signal value (0 when unconnected)
     * @return opposing load torque [N·m]
     */
    double computeTorque(double omegaM, double thetaM, double time, double dt, double externalSignal);

    /**
     * Optional load-side inertia [kg·m²] reflected to the motor shaft as
     * {@code additionalInertia() / gearRatio()^2}.
     *
     * @return load-side moment of inertia [kg·m²]
     */
    default double additionalInertia() {
        return 0.0;
    }

    /**
     * Reduction ratio {@code G = omega_motor / omega_load} associated with this load.
     *
     * @return positive gear/belt reduction ratio (default {@code 1.0})
     */
    default double gearRatio() {
        return 1.0;
    }

    /**
     * One-way mechanical transmission efficiency {@code eta in (0, 1]} associated with this load.
     * Applied inversely during regeneration so returned power is physically reduced.
     *
     * @return mechanical efficiency in {@code (0, 1]} (default {@code 1.0})
     */
    default double gearEfficiency() {
        return 1.0;
    }

    /**
     * Domain-specific secondary readout (e.g., pump flow rate [m³/s], vehicle speed [km/h],
     * drum speed [RPM], or compressor pulsation torque [N·m]).
     *
     * @return latest auxiliary output value (default {@code 0.0})
     */
    default double auxOutput() {
        return 0.0;
    }

    /**
     * Captures internal dynamic state for adaptive timestep rollback, if stateful.
     *
     * @return opaque snapshot object, or {@code null} for stateless loads
     */
    default Object captureSnapshot() {
        return null;
    }

    /**
     * Restores internal dynamic state previously returned by {@link #captureSnapshot()}.
     *
     * @param snapshot opaque snapshot object (ignored if {@code null})
     */
    default void restoreSnapshot(final Object snapshot) {
        // Stateless loads have nothing to restore.
    }

    /**
     * Constant unidirectional load torque [N·m] (e.g. gravity/hoist).
     * Positive values oppose positive speed ({@code +omega}) and assist negative
     * speed ({@code -omega}). For friction/braking that always opposes motion in
     * either direction, use {@link OpposingConstantLoad} ({@code load_type = 7}).
     *
     * @param torqueNm constant unidirectional load torque [N·m]
     */
    record ConstantTorqueLoad(double torqueNm) implements MechanicalLoadModel {
        @Override
        public double computeTorque(final double omegaM, final double thetaM,
                                    final double time, final double dt,
                                    final double externalSignal) {
            return torqueNm;
        }
    }

    /**
     * Direction-aware opposing constant (Coulomb/friction/brake) load torque:
     * {@code T_L(w) = |torqueNm| * tanh(w / omegaEps)}.
     * Always opposes rotation regardless of shaft direction and passes smoothly
     * through zero at standstill to avoid zero-crossing chatter.
     *
     * @param torqueNm opposing torque magnitude [N·m]
     * @param omegaEps smoothing width for {@code tanh(w / omegaEps)} [rad/s]
     */
    record OpposingConstantLoad(double torqueNm, double omegaEps) implements MechanicalLoadModel {
        /** Default smoothing threshold [rad/s] preventing zero-crossing chatter. */
        public static final double DEFAULT_OMEGA_EPS = 0.5;
        /** Minimum allowed smoothing threshold [rad/s] guarding division by zero. */
        private static final double MIN_OMEGA_EPS = 1e-6;

        /**
         * Creates an opposing constant load with the default smoothing threshold.
         *
         * @param torqueNm opposing torque magnitude [N·m]
         */
        public OpposingConstantLoad(final double torqueNm) {
            this(torqueNm, DEFAULT_OMEGA_EPS);
        }

        @Override
        public double computeTorque(final double omegaM, final double thetaM,
                                    final double time, final double dt,
                                    final double externalSignal) {
            final double eps = omegaEps > MIN_OMEGA_EPS ? omegaEps : DEFAULT_OMEGA_EPS;
            return Math.abs(torqueNm) * Math.tanh(omegaM / eps);
        }
    }

    /**
     * Aerodynamic fan / blower load:
     * {@code T_L(w) = T_c * tanh(w / w_eps) + k1 * w + k2 * w * |w|}.
     *
     * @param coulombTorque smoothed Coulomb breakaway friction torque [N·m]
     * @param linearCoeff linear viscous drag coefficient [N·m·s/rad]
     * @param quadCoeff quadratic aerodynamic drag coefficient [N·m·s²/rad²]
     * @param omegaEps smoothing width for {@code tanh(w / w_eps)} [rad/s]
     * @param fanInertia impeller moment of inertia [kg·m²]
     */
    record FanLoad(double coulombTorque,
                   double linearCoeff,
                   double quadCoeff,
                   double omegaEps,
                   double fanInertia) implements MechanicalLoadModel {

        /** Default smoothing threshold [rad/s] preventing zero-crossing chatter. */
        public static final double DEFAULT_OMEGA_EPS = 0.1;
        /** Minimum allowed smoothing threshold [rad/s] guarding division by zero. */
        private static final double MIN_OMEGA_EPS = 1e-6;

        /**
         * Creates a pure linear + quadratic fan load without Coulomb breakaway or extra inertia.
         *
         * @param linearCoeff linear viscous drag coefficient [N·m·s/rad]
         * @param quadCoeff quadratic aerodynamic drag coefficient [N·m·s²/rad²]
         */
        public FanLoad(final double linearCoeff, final double quadCoeff) {
            this(0.0, linearCoeff, quadCoeff, DEFAULT_OMEGA_EPS, 0.0);
        }

        @Override
        public double computeTorque(final double omegaM, final double thetaM,
                                    final double time, final double dt,
                                    final double externalSignal) {
            final double eps = omegaEps > MIN_OMEGA_EPS ? omegaEps : DEFAULT_OMEGA_EPS;
            final double coulomb = coulombTorque != 0.0 ? coulombTorque * Math.tanh(omegaM / eps) : 0.0;
            return coulomb + linearCoeff * omegaM + quadCoeff * omegaM * Math.abs(omegaM);
        }

        @Override
        public double additionalInertia() {
            return Math.max(0.0, fanInertia);
        }
    }

    /** External torque driven directly by a control-domain signal (e.g. {@code /Tm}). */
    final class ExternalSignalLoad implements MechanicalLoadModel {
        @Override
        public double computeTorque(final double omegaM, final double thetaM,
                                    final double time, final double dt,
                                    final double externalSignal) {
            return Double.isFinite(externalSignal) ? externalSignal : 0.0;
        }
    }
}
