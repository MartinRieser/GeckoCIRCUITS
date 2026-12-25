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
 * Washing machine drum mechanical load featuring belt reduction {@code G},
 * optional <strong>torsional belt compliance</strong> ({@code K_belt, C_belt}),
 * hydrodynamic water/suds drag, and <strong>unbalanced laundry gravity torque</strong>.
 *
 * <p>Drum torque equation:</p>
 * <pre>
 *   T_drum(theta_d, omega_d) = T_fric * tanh(omega_d / omega_eps)
 *                              + k_water * omega_d * |omega_d|
 *                              + m_unb * g * r_drum * sin(theta_d)
 * </pre>
 *
 * <ul>
 *   <li><strong>Rigid belt ({@code K_belt <= 0}):</strong> returns {@code T_drum} directly
 *       and reports {@code drumInertia} via {@link #additionalInertia()} so
 *       {@link MechanicalShaftRuntime} reflects {@code J_drum / G^2} onto the motor shaft.</li>
 *   <li><strong>Compliant belt ({@code K_belt > 0}):</strong> integrates the drum's own
 *       {@code (theta_d, omega_d)} state driven by {@code T_belt = K_belt * (theta_p - theta_d)
 *       + C_belt * (omega_p - omega_d)} and supports exact rollback via
 *       {@link #captureSnapshot()} / {@link #restoreSnapshot(Object)}.</li>
 * </ul>
 */
public final class WashingMachineLoad implements MechanicalLoadModel {

    /** Standard gravitational acceleration [m/s²]. */
    public static final double GRAVITY_M_S2 = 9.80665;
    /** Default tanh smoothing width preventing zero-crossing chatter [rad/s]. */
    public static final double DEFAULT_OMEGA_EPS = 0.1;
    /** Conversion factor from rad/s to RPM. */
    private static final double RAD_S_TO_RPM = 60.0 / (2.0 * Math.PI);
    /** Maximum internal sub-step for compliant-belt integration stability [s]. */
    private static final double MAX_BELT_SUBSTEP = 1.0e-4;

    /** Immutable snapshot of compliant-belt drum dynamics. */
    public record BeltSnapshot(double drumTheta, double drumOmega, double lastDrumRpm) {
    }

    private final double beltRatio;
    private final double beltEfficiency;
    private final double drumInertia;
    private final double frictionTorque;
    private final double waterDragCoeff;
    private final double unbalanceMassKg;
    private final double drumRadiusM;
    private final double beltStiffness;
    private final double beltDamping;

    // Stateful compliant-belt drum coordinates
    private double drumTheta;
    private double drumOmega;
    private double lastDrumRpm;

    /**
     * Creates a washing machine drum load model.
     *
     * @param beltRatio pulley reduction ratio {@code G = omega_motor / omega_drum}
     * @param beltEfficiency belt drive efficiency in {@code (0, 1]}
     * @param drumInertia drum + wet laundry moment of inertia [kg·m²]
     * @param frictionTorque bearing/seal Coulomb friction at the drum [N·m]
     * @param waterDragCoeff quadratic water/suds drag coefficient [N·m·s²/rad²]
     * @param unbalanceMassKg unbalanced laundry mass lump [kg]
     * @param drumRadiusM effective drum radius for gravity torque [m]
     * @param beltStiffness optional torsional belt stiffness [N·m/rad] ({@code 0} = rigid belt)
     * @param beltDamping optional torsional belt damping [N·m·s/rad]
     */
    public WashingMachineLoad(final double beltRatio,
                              final double beltEfficiency,
                              final double drumInertia,
                              final double frictionTorque,
                              final double waterDragCoeff,
                              final double unbalanceMassKg,
                              final double drumRadiusM,
                              final double beltStiffness,
                              final double beltDamping) {
        this.beltRatio = (Double.isFinite(beltRatio) && beltRatio > 0.0) ? beltRatio : 10.0;
        this.beltEfficiency = (Double.isFinite(beltEfficiency) && beltEfficiency > 0.0 && beltEfficiency <= 1.0)
                ? beltEfficiency : 0.92;
        this.drumInertia = Math.max(1e-4, finiteOr(drumInertia, 0.8));
        this.frictionTorque = Math.max(0.0, finiteOr(frictionTorque, 1.5));
        this.waterDragCoeff = Math.max(0.0, finiteOr(waterDragCoeff, 0.05));
        this.unbalanceMassKg = Math.max(0.0, finiteOr(unbalanceMassKg, 0.5));
        this.drumRadiusM = Math.max(0.0, finiteOr(drumRadiusM, 0.25));
        this.beltStiffness = Math.max(0.0, finiteOr(beltStiffness, 0.0));
        this.beltDamping = Math.max(0.0, finiteOr(beltDamping, 0.0));
    }

    /** Creates a typical front-load residential washing machine drum preset (rigid belt). */
    public static WashingMachineLoad defaultFrontLoad() {
        return new WashingMachineLoad(10.0, 0.92, 0.8, 1.5, 0.05, 0.5, 0.25, 0.0, 0.0);
    }

    /**
     * Computes opposing drum torque [N·m] directly at a given drum state.
     *
     * @param omegaD drum angular velocity [rad/s]
     * @param thetaD drum angular position [rad]
     * @param unbalanceScale positive scale on unbalance mass (1.0 when unconnected)
     * @return opposing drum torque [N·m]
     */
    public double computeDrumTorque(final double omegaD, final double thetaD, final double unbalanceScale) {
        final double fric = frictionTorque * Math.tanh(omegaD / DEFAULT_OMEGA_EPS);
        final double water = waterDragCoeff * omegaD * Math.abs(omegaD);
        final double gravity = unbalanceMassKg * unbalanceScale * GRAVITY_M_S2 * drumRadiusM * Math.sin(thetaD);
        return fric + water + gravity;
    }

    @Override
    public double computeTorque(final double omegaDIn, final double thetaDIn,
                                final double time, final double dt,
                                final double externalSignal) {
        final double unbScale = (Double.isFinite(externalSignal) && externalSignal > 0.0)
                ? externalSignal : 1.0;

        if (beltStiffness <= 0.0) {
            drumTheta = thetaDIn;
            drumOmega = omegaDIn;
            lastDrumRpm = omegaDIn * RAD_S_TO_RPM;
            return computeDrumTorque(omegaDIn, thetaDIn, unbScale);
        }

        // Compliant torsional belt: sub-step drum dynamics for numerical stability
        final double stepDt = Math.max(0.0, dt);
        if (stepDt > 0.0) {
            final int subSteps = Math.max(1, (int) Math.ceil(stepDt / MAX_BELT_SUBSTEP));
            final double h = stepDt / subSteps;
            for (int s = 0; s < subSteps; s++) {
                final double tBelt = beltStiffness * (thetaDIn - drumTheta)
                        + beltDamping * (omegaDIn - drumOmega);
                final double tDrum = computeDrumTorque(drumOmega, drumTheta, unbScale);
                final double accel = (tBelt - tDrum) / drumInertia;
                drumOmega += accel * h;
                drumTheta += drumOmega * h;
            }
        }
        lastDrumRpm = drumOmega * RAD_S_TO_RPM;
        return beltStiffness * (thetaDIn - drumTheta) + beltDamping * (omegaDIn - drumOmega);
    }

    /**
     * Scripted multi-stage wash/reverse/distribute/spin drum speed reference [RPM].
     *
     * <ul>
     *   <li>{@code 0..4 s}: forward tumble wash (+50 RPM)</li>
     *   <li>{@code 4..5 s}: pause (0 RPM)</li>
     *   <li>{@code 5..9 s}: reverse tumble wash (-50 RPM)</li>
     *   <li>{@code 9..12 s}: laundry distribution ramp (+120 RPM)</li>
     *   <li>{@code >= 12 s}: high-speed spin ramp up to +1000 RPM</li>
     * </ul>
     *
     * @param timeSec elapsed wash-cycle time [s]
     * @return target drum speed [RPM]
     */
    public static double computeWashCycleReferenceRpm(final double timeSec) {
        if (timeSec < 0.0) {
            return 0.0;
        }
        if (timeSec < 4.0) {
            return 50.0;
        }
        if (timeSec < 5.0) {
            return 0.0;
        }
        if (timeSec < 9.0) {
            return -50.0;
        }
        if (timeSec < 12.0) {
            return 120.0;
        }
        final double ramp = Math.min(1.0, (timeSec - 12.0) / 8.0);
        return 120.0 + ramp * (1000.0 - 120.0);
    }

    @Override
    public double additionalInertia() {
        // In compliant-belt mode, drumInertia is dynamically integrated inside this load.
        return beltStiffness > 0.0 ? 0.0 : drumInertia;
    }

    @Override
    public double gearRatio() {
        return beltRatio;
    }

    @Override
    public double gearEfficiency() {
        return beltEfficiency;
    }

    @Override
    public double auxOutput() {
        return lastDrumRpm;
    }

    @Override
    public Object captureSnapshot() {
        return beltStiffness > 0.0 ? new BeltSnapshot(drumTheta, drumOmega, lastDrumRpm) : null;
    }

    @Override
    public void restoreSnapshot(final Object snapshot) {
        if (snapshot instanceof BeltSnapshot bs) {
            this.drumTheta = bs.drumTheta;
            this.drumOmega = bs.drumOmega;
            this.lastDrumRpm = bs.lastDrumRpm;
        }
    }

    /** True when torsional belt compliance is enabled ({@code K_belt > 0}). */
    public boolean isCompliantBelt() {
        return beltStiffness > 0.0;
    }

    /** Latest simulated drum speed [RPM]. */
    public double getLastDrumRpm() {
        return lastDrumRpm;
    }

    /** Latest simulated drum angle [rad]. */
    public double getDrumTheta() {
        return drumTheta;
    }

    /** Latest simulated drum angular velocity [rad/s]. */
    public double getDrumOmega() {
        return drumOmega;
    }

    private static double finiteOr(final double v, final double fallback) {
        return Double.isFinite(v) ? v : fallback;
    }
}
