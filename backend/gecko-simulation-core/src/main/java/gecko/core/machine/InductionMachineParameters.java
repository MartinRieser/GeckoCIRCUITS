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

import gecko.core.allg.SolverType;
import gecko.core.io.CircuitModel;

/**
 * Parameter slot definitions and parser for 3-phase asynchronous / induction machines:
 * {@code LK_MOTOR_IMA} (type 18, cage), {@code LK_MOTOR_IMC} (type 20, generic/deep-bar),
 * and {@code LK_MOTOR_IMSAT} (type 21, main-flux saturation).
 *
 * <p>Mechanical, thermal, load-suite, and rotor-lock slots ({@code 8..19} and
 * {@code 31..54}) align verbatim with {@link PmsmParameters} so existing load
 * builders, rotor-lock configs, UI groups, and presets reuse identically.</p>
 */
public final class InductionMachineParameters {

    /** Unsaturated magnetizing inductance {@code L_m0} [H]. */
    public static final int INDEX_LM = 7;
    public static final int INDEX_FRICTION = 8;
    public static final int INDEX_INERTIA = 9;
    public static final int INDEX_LOAD_TORQUE = 10;
    public static final int INDEX_POLE_PAIRS = 11;
    /** Stator resistance {@code R_s} [Ohm]. */
    public static final int INDEX_RS = 12;
    /** Stator leakage inductance {@code L_ls} [H]. */
    public static final int INDEX_LLS = 13;
    /** Primary rotor cage leakage inductance {@code L_lr1} [H]. */
    public static final int INDEX_LLR = 14;
    public static final int INDEX_IA0 = 15;
    public static final int INDEX_IB0 = 16;
    public static final int INDEX_OMEGA0 = 17;
    public static final int INDEX_THETA0 = 18;
    public static final int INDEX_WINDING_CONN = 19;

    // Induction-specific rotor cage & saturation slots
    /** Primary rotor cage resistance {@code R_r1} [Ohm]. */
    public static final int INDEX_RR = 20;
    /** Optional secondary / deep-bar cage resistance {@code R_r2} [Ohm] ({@code <= 0} disables). */
    public static final int INDEX_RR2 = 21;
    /** Optional secondary / deep-bar cage leakage inductance {@code L_lr2} [H] ({@code <= 0} disables). */
    public static final int INDEX_LLR2 = 22;
    /** Saturation mode: {@code 0}=Auto (on for IMSAT [21]), {@code 1}=Linear, {@code 2}=Saturated. */
    public static final int INDEX_SAT_MODE = 23;
    /** Main-flux saturation knee {@code psi_sat} [Wb]. */
    public static final int INDEX_PSI_SAT = 24;
    /** Deep-saturation magnetizing inductance {@code L_m,sat} [H] ({@code <= 0} auto-derives {@code 0.30 * L_m0}). */
    public static final int INDEX_LM_SAT = 25;

    // Shared core loss, friction, load, lock, and thermal slots (match PmsmParameters)
    public static final int INDEX_CORE_LOSS_RC = PmsmParameters.INDEX_CORE_LOSS_RC;
    public static final int INDEX_COULOMB_FRICTION = PmsmParameters.INDEX_COULOMB_FRICTION;
    public static final int INDEX_LOAD_TYPE = PmsmParameters.INDEX_LOAD_TYPE;
    public static final int INDEX_LOAD_K1 = PmsmParameters.INDEX_LOAD_K1;
    public static final int INDEX_LOAD_K2 = PmsmParameters.INDEX_LOAD_K2;
    public static final int INDEX_LOCK_MODE = PmsmParameters.INDEX_LOCK_MODE;
    public static final int INDEX_LOCK_ANGLE_DEG = PmsmParameters.INDEX_LOCK_ANGLE_DEG;
    public static final int INDEX_LOCK_ANGLE_ELEC = PmsmParameters.INDEX_LOCK_ANGLE_ELEC;
    public static final int INDEX_LOCK_TIME = PmsmParameters.INDEX_LOCK_TIME;
    public static final int INDEX_LOCK_HOLD_TORQUE = PmsmParameters.INDEX_LOCK_HOLD_TORQUE;
    public static final int INDEX_ALPHA_CU = PmsmParameters.INDEX_ALPHA_CU;
    /** Rotor cage temperature coefficient (defaults to aluminum {@code 0.00403 /K}). */
    public static final int INDEX_ALPHA_ROTOR = PmsmParameters.INDEX_ALPHA_PM;
    public static final int INDEX_T_REF = PmsmParameters.INDEX_T_REF;
    public static final int INDEX_T_STATOR = PmsmParameters.INDEX_T_STATOR;
    public static final int INDEX_T_ROTOR = PmsmParameters.INDEX_T_ROTOR;
    public static final int INDEX_LOAD_P0 = PmsmParameters.INDEX_LOAD_P0;
    public static final int INDEX_LOAD_P8 = PmsmParameters.INDEX_LOAD_P8;

    public static final int SAT_MODE_AUTO = 0;
    public static final int SAT_MODE_LINEAR = 1;
    public static final int SAT_MODE_SATURATED = 2;

    public static final int MIN_ARRAY_LENGTH = PmsmParameters.MIN_ARRAY_LENGTH;
    public static final double DEFAULT_LM = 0.15;
    public static final double DEFAULT_FRICTION = 1.0e-3;
    public static final double DEFAULT_INERTIA = 0.02;
    public static final double DEFAULT_POLE_PAIRS = 2.0;
    public static final double DEFAULT_RS = 1.2;
    public static final double DEFAULT_LLS = 8.0e-3;
    public static final double DEFAULT_LLR = 8.0e-3;
    public static final double DEFAULT_RR = 1.0;
    public static final double DEFAULT_PSI_SAT = 0.85;
    public static final double DEFAULT_LM_SAT_RATIO = 0.30;
    public static final double DEFAULT_ALPHA_CU = 0.00393;
    public static final double DEFAULT_ALPHA_AL = 0.00403;
    public static final double DEFAULT_T_REF = 25.0;
    private static final double DEFAULT_BREAKAWAY_OMEGA = 0.1;
    private static final double BASE_L_MARGIN = 1.10;

    private InductionMachineParameters() {
    }

    /**
     * Merges raw numeric parameter slots with named {@code param0..param54} overrides.
     *
     * @param comp parsed schematic component data
     * @return merged parameter array of at least {@link #MIN_ARRAY_LENGTH} elements
     */
    public static double[] extractArray(final CircuitModel.ComponentData comp) {
        return MachineParameterUtils.extractArray(comp, MIN_ARRAY_LENGTH);
    }

    /** Returns the unsaturated magnetizing inductance {@code L_m0} [H]. */
    public static double lm(final double[] p) {
        return getPos(p, INDEX_LM, DEFAULT_LM);
    }

    /** Returns the viscous shaft damping coefficient [N·m·s/rad]. */
    public static double friction(final double[] p) {
        return getNonNeg(p, INDEX_FRICTION, DEFAULT_FRICTION);
    }

    /** Returns the total shaft moment of inertia [kg·m^2]. */
    public static double inertia(final double[] p) {
        return getPos(p, INDEX_INERTIA, DEFAULT_INERTIA);
    }

    /** Returns the constant mechanical load torque [N·m]. */
    public static double loadTorque(final double[] p) {
        return getFinite(p, INDEX_LOAD_TORQUE, 0.0);
    }

    /** Returns the number of magnetic pole pairs {@code p} ({@code >= 1}). */
    public static int polePairs(final double[] p) {
        return Math.max(1, (int) Math.round(getPos(p, INDEX_POLE_PAIRS, DEFAULT_POLE_PAIRS)));
    }

    /** Returns the stator phase resistance {@code R_s} [Ohm]. */
    public static double rs(final double[] p) {
        return getPos(p, INDEX_RS, DEFAULT_RS);
    }

    /** Returns the stator leakage inductance {@code L_ls} [H]. */
    public static double lls(final double[] p) {
        return getPos(p, INDEX_LLS, DEFAULT_LLS);
    }

    /** Returns the primary rotor cage leakage inductance {@code L_lr1} [H]. */
    public static double llr(final double[] p) {
        return getPos(p, INDEX_LLR, DEFAULT_LLR);
    }

    /** Returns the initial phase-A current {@code i_a0} [A]. */
    public static double ia0(final double[] p) {
        return getFinite(p, INDEX_IA0, 0.0);
    }

    /** Returns the initial phase-B current {@code i_b0} [A]. */
    public static double ib0(final double[] p) {
        return getFinite(p, INDEX_IB0, 0.0);
    }

    /** Returns the initial mechanical rotor angular velocity {@code omega_0} [rad/s]. */
    public static double omega0(final double[] p) {
        return getFinite(p, INDEX_OMEGA0, 0.0);
    }

    /** Returns the initial mechanical rotor angle {@code theta_0} [rad]. */
    public static double theta0(final double[] p) {
        return getFinite(p, INDEX_THETA0, 0.0);
    }

    /** Returns the stator winding connection topology (Star, Star+Neutral, or Delta). */
    public static WindingConnection windingConnection(final double[] p) {
        return WindingConnection.fromCode((int) Math.round(getFinite(p, INDEX_WINDING_CONN, 0.0)));
    }

    /** Returns the primary rotor cage resistance {@code R_r1} [Ohm]. */
    public static double rr(final double[] p) {
        return getPos(p, INDEX_RR, DEFAULT_RR);
    }

    /** Returns the secondary/deep-bar rotor cage resistance {@code R_r2} [Ohm] ({@code 0} disables). */
    public static double rr2(final double[] p) {
        return getNonNeg(p, INDEX_RR2, 0.0);
    }

    /** Returns the secondary/deep-bar rotor cage leakage inductance {@code L_lr2} [H]. */
    public static double llr2(final double[] p) {
        return getNonNeg(p, INDEX_LLR2, 0.0);
    }

    /** Returns the raw saturation mode code ({@code 0}=Auto, {@code 1}=Linear, {@code 2}=Saturated). */
    public static int satMode(final double[] p) {
        return (int) Math.round(getFinite(p, INDEX_SAT_MODE, SAT_MODE_AUTO));
    }

    /**
     * Resolves whether main-flux saturation is active for this machine instance.
     *
     * @param p merged parameter array
     * @param saturableType true when component type is {@code LK_MOTOR_IMSAT} (21)
     * @return true if nonlinear {@code L_m(|psi_m|)} saturation is enabled
     */
    public static boolean isSaturationEnabled(final double[] p, final boolean saturableType) {
        final int mode = satMode(p);
        if (mode == SAT_MODE_SATURATED) {
            return true;
        }
        if (mode == SAT_MODE_LINEAR) {
            return false;
        }
        return saturableType;
    }

    /** Returns the main-flux saturation knee {@code psi_sat} [Wb]. */
    public static double psiSat(final double[] p) {
        return getPos(p, INDEX_PSI_SAT, DEFAULT_PSI_SAT);
    }

    /** Returns the deep-saturation magnetizing inductance {@code L_m,sat} [H]. */
    public static double lmSat(final double[] p) {
        final double lm0 = lm(p);
        final double raw = getNonNeg(p, INDEX_LM_SAT, 0.0);
        if (raw <= 0.0 || raw >= lm0) {
            return DEFAULT_LM_SAT_RATIO * lm0;
        }
        return raw;
    }

    /** Returns the parallel core-loss resistance {@code R_c} [Ohm] ({@code 0} disables). */
    public static double coreLossRc(final double[] p) {
        final double v = getFinite(p, INDEX_CORE_LOSS_RC, 0.0);
        return v > 0.0 ? v : 0.0;
    }

    /** Returns the stator copper temperature coefficient {@code alpha_cu} [1/K]. */
    public static double alphaCu(final double[] p) {
        return (p.length > INDEX_ALPHA_CU && Double.isFinite(p[INDEX_ALPHA_CU]) && p[INDEX_ALPHA_CU] > 0.0)
                ? p[INDEX_ALPHA_CU] : DEFAULT_ALPHA_CU;
    }

    /** Returns the rotor cage temperature coefficient {@code alpha_r} [1/K]. */
    public static double alphaRotor(final double[] p) {
        return (p.length > INDEX_ALPHA_ROTOR && Double.isFinite(p[INDEX_ALPHA_ROTOR]) && p[INDEX_ALPHA_ROTOR] > 0.0)
                ? p[INDEX_ALPHA_ROTOR] : DEFAULT_ALPHA_AL;
    }

    /** Returns the reference ambient temperature {@code T_ref} [degC]. */
    public static double tRef(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_ROTOR, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_REF, legacy, DEFAULT_T_REF);
    }

    /** Returns the operating stator winding temperature [degC]. */
    public static double tStator(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_ROTOR, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_STATOR, legacy, tRef(p));
    }

    /** Returns the operating rotor cage temperature [degC]. */
    public static double tRotor(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_ROTOR, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_ROTOR, legacy, tRef(p));
    }

    /**
     * Constant base stator inductance [H] stamped into MNA, scaled just above
     * the stator transient inductance {@code L_ls + (L_m * L_lr1) / (L_m + L_lr1)}
     * for fast contraction stability.
     *
     * @param p merged parameter array
     * @return constant stamped branch inductance [H]
     */
    public static double baseStatorInductance(final double[] p) {
        final double lm0 = lm(p);
        final double llsVal = lls(p);
        final double llrVal = llr(p);
        final double lSigma = llsVal + (lm0 * llrVal) / (lm0 + llrVal);
        return BASE_L_MARGIN * lSigma;
    }

    /**
     * Constructs an {@link InductionMachineModel} configured for the active {@link SolverType}.
     *
     * @param name component name on schematic
     * @param p merged parameter slot array
     * @param saturableType true for {@code LK_MOTOR_IMSAT} (21), false for {@code 18}/{@code 20}
     * @param hasExternalTorque whether an external load-torque signal tap is connected
     * @param solverType active MNA numerical integration method
     * @return configured {@link InductionMachineModel}
     */
    public static InductionMachineModel createModel(final String name,
                                                    final double[] p,
                                                    final boolean saturableType,
                                                    final boolean hasExternalTorque,
                                                    final SolverType solverType) {
        final MechanicalLoadModel loadModel = PmsmParameters.createLoadModel(p, hasExternalTorque);
        final RotorLockConfig lockConfig = PmsmParameters.createRotorLockConfig(p);
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                inertia(p),
                friction(p),
                PmsmParameters.coulombFriction(p),
                DEFAULT_BREAKAWAY_OMEGA,
                polePairs(p),
                omega0(p),
                theta0(p),
                loadModel,
                lockConfig);
        final double ia0 = ia0(p);
        final double ib0 = ib0(p);
        final double ic0 = -(ia0 + ib0);
        return new InductionMachineModel(
                name,
                rs(p),
                lls(p),
                lm(p),
                rr(p),
                llr(p),
                rr2(p),
                llr2(p),
                isSaturationEnabled(p, saturableType),
                psiSat(p),
                lmSat(p),
                polePairs(p),
                shaft,
                coreLossRc(p),
                alphaCu(p),
                alphaRotor(p),
                tRef(p),
                tStator(p),
                tRotor(p),
                new double[]{ia0, ib0, ic0},
                solverType);
    }

    private static double getFinite(final double[] p, final int idx, final double def) {
        return MachineParameterUtils.getFinite(p, idx, def);
    }

    private static double getPos(final double[] p, final int idx, final double def) {
        return MachineParameterUtils.getPos(p, idx, def);
    }

    private static double getNonNeg(final double[] p, final int idx, final double def) {
        return MachineParameterUtils.getNonNeg(p, idx, def);
    }
}
