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
 * Realistic water / hydraulic pump mechanical load model supporting both
 * <strong>centrifugal affinity laws with a static-head check-valve knee</strong>
 * and <strong>positive-displacement</strong> operation, plus optional dry-run
 * or closed-valve fault injection.
 *
 * <h3>Centrifugal Pump Governing Equations</h3>
 * <ul>
 *   <li>Shutoff head at angular speed {@code omega}: {@code H_shutoff = a_H * omega^2}.</li>
 *   <li>Check-valve opening speed: {@code omega_open = sqrt(H_stat / a_H)}.</li>
 *   <li>Below {@code omega_open} (or with {@link FaultMode#CLOSED_VALVE}):
 *       {@code Q = 0}, {@code H = H_shutoff},
 *       {@code T_L = k_churn * omega * |omega| + T_c * tanh(omega / omega_eps)}.</li>
 *   <li>Above {@code omega_open}:
 *       {@code Q = sqrt(max(0, a_H * omega^2 - H_stat) / (c_Q + k_sys))},
 *       {@code H = H_stat + k_sys * Q^2},
 *       {@code T_hyd = (rho * g * H * Q) / (eta_hyd * max(|omega|, omega_min))},
 *       {@code T_L = sign(omega) * T_hyd + k_churn * omega * |omega| + T_c * tanh(omega / omega_eps)}.</li>
 * </ul>
 *
 * <h3>Positive-Displacement Mode</h3>
 * <p>{@code Q = V_d * |omega|}, {@code dP = rho * g * H_stat + k_sys * Q^2}, and
 * {@code T_L = (dP * V_d / eta_hyd) * tanh(omega / omega_eps) + k_churn * omega * |omega|}.</p>
 *
 * <p>An optional control signal {@code externalSignal in (0, 1]} scales the effective
 * valve conductance (0 when unconnected = fully open). {@link #auxOutput()} exposes
 * the latest volumetric flow rate {@code Q} [m³/s].</p>
 */
public final class PumpLoad implements MechanicalLoadModel {

    /** Standard gravitational acceleration [m/s²]. */
    public static final double GRAVITY_M_S2 = 9.80665;
    /** Default water density at ~20 °C [kg/m³]. */
    public static final double DEFAULT_WATER_DENSITY = 1000.0;
    /** Default tanh smoothing width preventing zero-crossing chatter [rad/s]. */
    public static final double DEFAULT_OMEGA_EPS = 0.1;
    /** Minimum denominator angular speed guarding hydraulic power division [rad/s]. */
    private static final double MIN_HYD_OMEGA = 1e-3;
    /** Minimum positive hydraulic efficiency preventing division by zero. */
    private static final double MIN_EFFICIENCY = 1e-3;
    /** Minimum positive system+pump flow resistance [s²/m⁵]. */
    private static final double MIN_FLOW_RESISTANCE = 1e-12;

    /** Pump hydraulic topology. */
    public enum PumpMode {
        /** Centrifugal impeller following quadratic affinity laws and check-valve knee. */
        CENTRIFUGAL(0),
        /** Positive-displacement pump (gear/piston) with flow proportional to speed. */
        POSITIVE_DISPLACEMENT(1);

        private final int code;

        PumpMode(final int code) {
            this.code = code;
        }

        /** Numeric serialization code stored in parameter slots. */
        public int getCode() {
            return code;
        }

        /** Resolves a {@link PumpMode} from its numeric code (defaults to {@link #CENTRIFUGAL}). */
        public static PumpMode fromCode(final int code) {
            return code == 1 ? POSITIVE_DISPLACEMENT : CENTRIFUGAL;
        }
    }

    /** Optional hydraulic fault injected at {@code faultTimeSec}. */
    public enum FaultMode {
        /** Normal wet operation with open check valve above {@code omega_open}. */
        NONE(0),
        /** Dry-run cavitation / loss of priming (hydraulic torque drops to zero). */
        DRY_RUN(1),
        /** Discharge valve blocked shut ({@code Q = 0}, churning torque only). */
        CLOSED_VALVE(2);

        private final int code;

        FaultMode(final int code) {
            this.code = code;
        }

        /** Numeric serialization code stored in parameter slots. */
        public int getCode() {
            return code;
        }

        /** Resolves a {@link FaultMode} from its numeric code (defaults to {@link #NONE}). */
        public static FaultMode fromCode(final int code) {
            return switch (code) {
                case 1 -> DRY_RUN;
                case 2 -> CLOSED_VALVE;
                default -> NONE;
            };
        }
    }

    private final PumpMode mode;
    private final double staticHeadM;
    private final double headCoeff;
    private final double flowDropCoeff;
    private final double systemLossCoeff;
    private final double hydraulicEfficiency;
    private final double churningCoeff;
    private final double coulombTorque;
    private final double displacementM3PerRad;
    private final double densityKgM3;
    private final double impellerInertia;
    private final FaultMode faultMode;
    private final double faultTimeSec;

    private double lastFlowRateM3s;
    private double lastHeadM;
    private boolean checkValveOpen;

    /**
     * Creates a fully parameterized pump load model.
     *
     * @param mode centrifugal or positive-displacement pump topology
     * @param staticHeadM static elevation head [m]
     * @param headCoeff shutoff head coefficient {@code a_H} [m·s²/rad²]
     * @param flowDropCoeff internal pump head-drop coefficient {@code c_Q} [m·s²/m⁶]
     * @param systemLossCoeff external pipework friction coefficient {@code k_sys} [m·s²/m⁶]
     * @param hydraulicEfficiency hydraulic efficiency in {@code (0, 1]}
     * @param churningCoeff closed-valve / impeller churning coefficient [N·m·s²/rad²]
     * @param coulombTorque shaft seal / bearing Coulomb torque [N·m]
     * @param displacementM3PerRad volumetric displacement [m³/rad] (positive-displacement mode)
     * @param densityKgM3 fluid density [kg/m³]
     * @param impellerInertia rotating impeller + entrained fluid inertia [kg·m²]
     * @param faultMode optional fault mode activated for {@code t >= faultTimeSec}
     * @param faultTimeSec simulation time [s] at which {@code faultMode} activates
     */
    public PumpLoad(final PumpMode mode,
                    final double staticHeadM,
                    final double headCoeff,
                    final double flowDropCoeff,
                    final double systemLossCoeff,
                    final double hydraulicEfficiency,
                    final double churningCoeff,
                    final double coulombTorque,
                    final double displacementM3PerRad,
                    final double densityKgM3,
                    final double impellerInertia,
                    final FaultMode faultMode,
                    final double faultTimeSec) {
        this.mode = mode != null ? mode : PumpMode.CENTRIFUGAL;
        this.staticHeadM = Math.max(0.0, finiteOr(staticHeadM, 0.0));
        this.headCoeff = Math.max(0.0, finiteOr(headCoeff, 1.0e-3));
        this.flowDropCoeff = Math.max(0.0, finiteOr(flowDropCoeff, 1.0e4));
        this.systemLossCoeff = Math.max(0.0, finiteOr(systemLossCoeff, 1.0e4));
        this.hydraulicEfficiency = clamp(finiteOr(hydraulicEfficiency, 0.7), MIN_EFFICIENCY, 1.0);
        this.churningCoeff = Math.max(0.0, finiteOr(churningCoeff, 0.0));
        this.coulombTorque = Math.max(0.0, finiteOr(coulombTorque, 0.0));
        this.displacementM3PerRad = Math.max(0.0, finiteOr(displacementM3PerRad, 1.0e-6));
        this.densityKgM3 = densityKgM3 > 0.0 && Double.isFinite(densityKgM3)
                ? densityKgM3 : DEFAULT_WATER_DENSITY;
        this.impellerInertia = Math.max(0.0, finiteOr(impellerInertia, 0.0));
        this.faultMode = faultMode != null ? faultMode : FaultMode.NONE;
        this.faultTimeSec = Math.max(0.0, finiteOr(faultTimeSec, 0.0));
    }

    /** Creates a default residential centrifugal water pump load. */
    public static PumpLoad defaultCentrifugal() {
        return new PumpLoad(
                PumpMode.CENTRIFUGAL,
                10.0,    // 10 m static head
                1.0e-3,  // opens check valve at omega_open = 100 rad/s (~955 RPM)
                5.0e5,   // pump internal drop coeff
                5.0e5,   // pipework loss coeff
                0.70,    // 70% hydraulic efficiency
                1.0e-5,  // churning loss
                0.05,    // seal friction
                0.0,
                DEFAULT_WATER_DENSITY,
                5.0e-4,
                FaultMode.NONE,
                0.0);
    }

    /**
     * Analytical check-valve opening angular speed {@code sqrt(H_stat / a_H)} [rad/s].
     *
     * @return opening speed [rad/s], or {@code 0.0} when no static head is present
     */
    public double getOpeningSpeedRadS() {
        if (mode != PumpMode.CENTRIFUGAL || staticHeadM <= 0.0) {
            return 0.0;
        }
        if (headCoeff <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.sqrt(staticHeadM / headCoeff);
    }

    @Override
    public double computeTorque(final double omegaM, final double thetaM,
                                final double time, final double dt,
                                final double externalSignal) {
        final double coulomb = coulombTorque > 0.0
                ? coulombTorque * Math.tanh(omegaM / DEFAULT_OMEGA_EPS) : 0.0;
        final double churning = churningCoeff * omegaM * Math.abs(omegaM);

        final boolean faultActive = faultMode != FaultMode.NONE && time >= faultTimeSec;
        if (faultActive && faultMode == FaultMode.DRY_RUN) {
            lastFlowRateM3s = 0.0;
            lastHeadM = 0.0;
            checkValveOpen = false;
            return coulomb + churning * 0.1;
        }

        // Optional external signal in (0, 1] represents valve opening fraction; 0 means unconnected (open)
        final double valveOpen = (Double.isFinite(externalSignal) && externalSignal > 0.0)
                ? Math.min(1.0, externalSignal) : 1.0;

        if (mode == PumpMode.POSITIVE_DISPLACEMENT) {
            final double q = displacementM3PerRad * Math.abs(omegaM);
            final double effKSys = (faultActive && faultMode == FaultMode.CLOSED_VALVE)
                    ? systemLossCoeff * 100.0 : systemLossCoeff / Math.max(valveOpen * valveOpen, MIN_EFFICIENCY);
            final double head = staticHeadM + effKSys * q * q;
            final double dP = densityKgM3 * GRAVITY_M_S2 * head;
            lastFlowRateM3s = (faultActive && faultMode == FaultMode.CLOSED_VALVE) ? 0.0 : q;
            lastHeadM = head;
            checkValveOpen = !(faultActive && faultMode == FaultMode.CLOSED_VALVE) && Math.abs(omegaM) > MIN_HYD_OMEGA;
            final double tHyd = (dP * displacementM3PerRad / hydraulicEfficiency)
                    * Math.tanh(omegaM / DEFAULT_OMEGA_EPS);
            return tHyd + churning + coulomb;
        }

        // Centrifugal pump with static-head check-valve knee
        final double shutoffHead = headCoeff * omegaM * omegaM;
        if ((faultActive && faultMode == FaultMode.CLOSED_VALVE) || shutoffHead <= staticHeadM) {
            lastFlowRateM3s = 0.0;
            lastHeadM = shutoffHead;
            checkValveOpen = false;
            return churning + coulomb;
        }

        final double effKSys = systemLossCoeff / Math.max(valveOpen * valveOpen, MIN_EFFICIENCY);
        final double denom = Math.max(flowDropCoeff + effKSys, MIN_FLOW_RESISTANCE);
        final double q = Math.sqrt((shutoffHead - staticHeadM) / denom);
        final double head = staticHeadM + effKSys * q * q;
        final double tHydMag = (densityKgM3 * GRAVITY_M_S2 * head * q)
                / (hydraulicEfficiency * Math.max(Math.abs(omegaM), MIN_HYD_OMEGA));

        lastFlowRateM3s = q;
        lastHeadM = head;
        checkValveOpen = true;
        return Math.copySign(tHydMag, omegaM) + churning + coulomb;
    }

    @Override
    public double additionalInertia() {
        return impellerInertia;
    }

    @Override
    public double auxOutput() {
        return lastFlowRateM3s;
    }

    /** Latest volumetric flow rate {@code Q} [m³/s]. */
    public double getLastFlowRateM3s() {
        return lastFlowRateM3s;
    }

    /** Latest developed pump head {@code H} [m]. */
    public double getLastHeadM() {
        return lastHeadM;
    }

    /** True when the discharge check valve is open and delivering fluid flow. */
    public boolean isCheckValveOpen() {
        return checkValveOpen;
    }

    /** Configured pump mode. */
    public PumpMode getMode() {
        return mode;
    }

    private static double finiteOr(final double v, final double fallback) {
        return Double.isFinite(v) ? v : fallback;
    }

    private static double clamp(final double v, final double lo, final double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
