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
 * Shared mechanical shaft ODE integrator with viscous + Coulomb friction, optional
 * gearbox ratio/efficiency, composable {@link MechanicalLoadModel}, and
 * {@link RotorLockConfig} brake/stall support.
 */
public final class MechanicalShaftRuntime {

    private static final double SIXTY_OVER_TWO_PI = 60.0 / (2.0 * Math.PI);
    private static final double DEFAULT_COULOMB_EPS = 0.1;

    private final double baseInertia;
    private final double viscousFriction;
    private final double coulombFriction;
    private final double coulombEps;
    private final double gearRatio;
    private final double gearEfficiency;
    private final int polePairs;
    private final MechanicalLoadModel loadModel;
    private final RotorLockConfig lockConfig;

    private double omegaM;
    private double thetaM;
    private boolean lockLatched;
    private double latchedThetaM;
    private double lastLoadTorque;
    private double lastMechanicalPower;
    private double lastElectromagneticTorque;
    private boolean currentlyLocked;

    /**
     * Immutable snapshot for adaptive timestep rollback, including optional stateful load state.
     *
     * @param omegaM mechanical angular speed [rad/s]
     * @param thetaM mechanical rotor angle [rad]
     * @param lockLatched whether a lock angle is latched
     * @param latchedThetaM latched lock angle [rad]
     * @param lastLoadTorque total opposing torque reported at the shaft [N·m]
     * @param lastMechanicalPower instantaneous shaft mechanical power [W]
     * @param lastElectromagneticTorque last electromagnetic torque applied [N·m]
     * @param currentlyLocked whether the rotor is currently held stationary
     * @param loadSnapshot optional opaque snapshot from {@link MechanicalLoadModel#captureSnapshot()}
     */
    public record Snapshot(
            double omegaM,
            double thetaM,
            boolean lockLatched,
            double latchedThetaM,
            double lastLoadTorque,
            double lastMechanicalPower,
            double lastElectromagneticTorque,
            boolean currentlyLocked,
            Object loadSnapshot
    ) {
        /** Backward-compatible constructor for callers without a stateful load snapshot. */
        public Snapshot(final double omegaM,
                        final double thetaM,
                        final boolean lockLatched,
                        final double latchedThetaM,
                        final double lastLoadTorque,
                        final double lastMechanicalPower,
                        final double lastElectromagneticTorque,
                        final boolean currentlyLocked) {
            this(omegaM, thetaM, lockLatched, latchedThetaM,
                    lastLoadTorque, lastMechanicalPower, lastElectromagneticTorque,
                    currentlyLocked, null);
        }
    }

    /**
     * Convenience constructor inheriting {@code gearRatio} and {@code gearEfficiency}
     * directly from the supplied {@link MechanicalLoadModel}.
     */
    public MechanicalShaftRuntime(final double inertia,
                                  final double viscousFriction,
                                  final double coulombFriction,
                                  final double coulombEps,
                                  final int polePairs,
                                  final double initialOmegaM,
                                  final double initialThetaM,
                                  final MechanicalLoadModel loadModel,
                                  final RotorLockConfig lockConfig) {
        this(inertia, viscousFriction, coulombFriction, coulombEps,
                0.0, 0.0, polePairs, initialOmegaM, initialThetaM, loadModel, lockConfig);
    }

    public MechanicalShaftRuntime(final double inertia,
                                  final double viscousFriction,
                                  final double coulombFriction,
                                  final double coulombEps,
                                  final double gearRatio,
                                  final double gearEfficiency,
                                  final int polePairs,
                                  final double initialOmegaM,
                                  final double initialThetaM,
                                  final MechanicalLoadModel loadModel,
                                  final RotorLockConfig lockConfig) {
        this.baseInertia = Math.max(1e-9, Double.isFinite(inertia) ? inertia : 1e-3);
        this.viscousFriction = Math.max(0.0, Double.isFinite(viscousFriction) ? viscousFriction : 0.0);
        this.coulombFriction = Math.max(0.0, Double.isFinite(coulombFriction) ? coulombFriction : 0.0);
        this.coulombEps = coulombEps > 1e-6 ? coulombEps : DEFAULT_COULOMB_EPS;
        this.loadModel = loadModel != null ? loadModel : new MechanicalLoadModel.ConstantTorqueLoad(0.0);
        final double resolvedRatio = (Double.isFinite(gearRatio) && gearRatio > 0.0)
                ? gearRatio : this.loadModel.gearRatio();
        this.gearRatio = (Double.isFinite(resolvedRatio) && resolvedRatio > 0.0) ? resolvedRatio : 1.0;
        final double resolvedEff = (Double.isFinite(gearEfficiency) && gearEfficiency > 0.0 && gearEfficiency <= 1.0)
                ? gearEfficiency : this.loadModel.gearEfficiency();
        this.gearEfficiency = (Double.isFinite(resolvedEff) && resolvedEff > 0.0 && resolvedEff <= 1.0)
                ? resolvedEff : 1.0;
        this.polePairs = Math.max(1, polePairs);
        this.lockConfig = lockConfig != null ? lockConfig : RotorLockConfig.unlocked();

        if (this.lockConfig.mode() == RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE) {
            final double lockAngleM = this.lockConfig.electricalAngle()
                    ? this.lockConfig.lockAngleRad() / this.polePairs
                    : this.lockConfig.lockAngleRad();
            this.omegaM = 0.0;
            this.thetaM = lockAngleM;
            this.lockLatched = true;
            this.latchedThetaM = lockAngleM;
            this.currentlyLocked = true;
        } else {
            this.omegaM = Double.isFinite(initialOmegaM) ? initialOmegaM : 0.0;
            this.thetaM = Double.isFinite(initialThetaM) ? initialThetaM : 0.0;
            this.lockLatched = false;
            this.latchedThetaM = this.thetaM;
            this.currentlyLocked = false;
        }
    }

    /** Total reflected shaft inertia including load inertia through the gearbox. */
    public double getTotalInertia() {
        return baseInertia + loadModel.additionalInertia() / (gearRatio * gearRatio);
    }

    /**
     * Advances the mechanical shaft state by {@code dt} seconds.
     *
     * @param te electromagnetic torque applied to the rotor [N·m]
     * @param time current simulation time [s]
     * @param dt timestep [s]
     * @param externalLoadSignal optional external load torque signal [N·m]
     * @param externalLockSignal optional external lock signal (&gt; 0.5 engages lock)
     */
    public void step(final double te,
                     final double time,
                     final double dt,
                     final double externalLoadSignal,
                     final double externalLockSignal) {
        lastElectromagneticTorque = te;
        final boolean lockRequested = switch (lockConfig.mode()) {
            case UNLOCKED -> false;
            case ALWAYS_LOCKED_ANGLE -> true;
            case LOCK_AT_TIME -> time >= lockConfig.lockTimeSec();
            case EXTERNAL_SIGNAL -> externalLockSignal > 0.5;
        };

        if (lockRequested) {
            if (!lockLatched) {
                if (lockConfig.mode() == RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE) {
                    latchedThetaM = lockConfig.electricalAngle()
                            ? lockConfig.lockAngleRad() / polePairs
                            : lockConfig.lockAngleRad();
                } else {
                    latchedThetaM = thetaM;
                }
                lockLatched = true;
            }
            if (lockConfig.isRigid() || Math.abs(te) <= lockConfig.holdingTorqueNm()) {
                omegaM = 0.0;
                thetaM = latchedThetaM;
                lastLoadTorque = te;
                lastMechanicalPower = 0.0;
                currentlyLocked = true;
                return;
            }
            // Finite brake torque exceeded: rotor slips against brake holding torque
            currentlyLocked = false;
            final double brakeTorque = Math.signum(te) * lockConfig.holdingTorqueNm();
            integrateFreeShaft(te - brakeTorque, time, dt, externalLoadSignal);
            latchedThetaM = thetaM;
            return;
        }

        lockLatched = false;
        currentlyLocked = false;
        integrateFreeShaft(te, time, dt, externalLoadSignal);
    }

    private void integrateFreeShaft(final double netAppliedTorque,
                                    final double time,
                                    final double dt,
                                    final double externalLoadSignal) {
        if (dt <= 0.0) {
            return;
        }
        final double jTot = getTotalInertia();
        final double loadOmega = omegaM / gearRatio;
        final double loadTheta = thetaM / gearRatio;
        final double loadTorqueAtLoad = loadModel.computeTorque(loadOmega, loadTheta, time, dt, externalLoadSignal);
        final double loadTorqueAtShaft;
        if (loadTorqueAtLoad * omegaM >= 0.0) {
            loadTorqueAtShaft = loadTorqueAtLoad / (gearRatio * gearEfficiency);
        } else {
            // Regenerative braking: gearbox efficiency reduces power returned to motor
            loadTorqueAtShaft = loadTorqueAtLoad * gearEfficiency / gearRatio;
        }
        final double coulombT = coulombFriction > 0.0
                ? coulombFriction * Math.tanh(omegaM / coulombEps) : 0.0;

        // Implicit treatment of viscous friction guarantees stability even for tiny J
        final double omegaNext = (netAppliedTorque - loadTorqueAtShaft - coulombT + (jTot / dt) * omegaM)
                / (jTot / dt + viscousFriction);
        final double omegaAvg = 0.5 * (omegaM + omegaNext);
        thetaM += omegaAvg * dt;
        omegaM = omegaNext;
        lastLoadTorque = loadTorqueAtShaft + coulombT + viscousFriction * omegaM;
        lastMechanicalPower = lastElectromagneticTorque * omegaM;
    }

    /** Returns the mechanical rotor angular velocity [rad/s]. */
    public double getOmegaM() {
        return omegaM;
    }

    /** Returns the electrical angular velocity {@code p * omega_m} [rad/s]. */
    public double getOmegaE() {
        return omegaM * polePairs;
    }

    /** Returns the unwrapped mechanical rotor angle [rad]. */
    public double getThetaM() {
        return thetaM;
    }

    /** Returns the unwrapped electrical rotor angle {@code p * theta_m} [rad]. */
    public double getThetaE() {
        return thetaM * polePairs;
    }

    /** Returns the mechanical rotor speed [rpm]. */
    public double getSpeedRpm() {
        return omegaM * SIXTY_OVER_TWO_PI;
    }

    /** Returns the total opposing shaft torque (load + friction) from the last step [N·m]. */
    public double getLastLoadTorque() {
        return lastLoadTorque;
    }

    /** Returns the instantaneous shaft mechanical power {@code T_e * omega_m} [W]. */
    public double getLastMechanicalPower() {
        return lastMechanicalPower;
    }

    /** Returns the electromagnetic air-gap torque from the last step [N·m]. */
    public double getLastElectromagneticTorque() {
        return lastElectromagneticTorque;
    }

    /** Returns {@code true} if the rotor is currently held by the lock/brake. */
    public boolean isLocked() {
        return currentlyLocked;
    }

    /** Returns the number of magnetic pole pairs {@code p}. */
    public int getPolePairs() {
        return polePairs;
    }

    /** Captures an immutable snapshot of shaft and load states for solver rollback. */
    public Snapshot captureSnapshot() {
        return new Snapshot(omegaM, thetaM, lockLatched, latchedThetaM,
                lastLoadTorque, lastMechanicalPower, lastElectromagneticTorque,
                currentlyLocked, loadModel.captureSnapshot());
    }

    /** Restores shaft and load states from a previously captured {@link Snapshot}. */
    public void restoreSnapshot(final Snapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        this.omegaM = snapshot.omegaM;
        this.thetaM = snapshot.thetaM;
        this.lockLatched = snapshot.lockLatched;
        this.latchedThetaM = snapshot.latchedThetaM;
        this.lastLoadTorque = snapshot.lastLoadTorque;
        this.lastMechanicalPower = snapshot.lastMechanicalPower;
        this.lastElectromagneticTorque = snapshot.lastElectromagneticTorque;
        this.currentlyLocked = snapshot.currentlyLocked;
        this.loadModel.restoreSnapshot(snapshot.loadSnapshot);
    }
}
