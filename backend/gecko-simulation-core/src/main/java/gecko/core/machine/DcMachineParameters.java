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
 * Parameter slot definitions and parser for brushed DC and universal AC/DC motors:
 * {@code LK_MOTOR} (type 14: Separately Excited, Series DC, Universal AC/DC, Shunt DC)
 * and {@code LK_MOTOR_PERM} (type 51: Permanent Magnet DC).
 *
 * <p>Legacy electrical slots ({@code 0..2}) are preserved verbatim, while shared
 * mechanical, core-loss, load-suite, rotor-lock, and thermal slots ({@code 8..10},
 * {@code 15}, {@code 17..18}, and {@code 31..54}) align with {@link PmsmParameters}.</p>
 */
public final class DcMachineParameters {

    /** Armature resistance {@code R_a} [Ohm]. */
    public static final int INDEX_RA = 0;
    /** Armature inductance {@code L_a} [H]. */
    public static final int INDEX_LA = 1;
    /** Torque/back-EMF constant {@code K_m} [N·m/A] (PM) or unsaturated field constant {@code K_f} [H] (excited). */
    public static final int INDEX_KM_OR_KF = 2;
    /** Excitation topology mode for {@code LK_MOTOR} (14). */
    public static final int INDEX_EXCITATION_MODE = 3;
    /** Field winding resistance {@code R_f} [Ohm]. */
    public static final int INDEX_RF = 4;
    /** Unsaturated field winding self-inductance {@code L_f} [H]. */
    public static final int INDEX_LF = 5;
    /** Initial field current {@code i_f0} [A]. */
    public static final int INDEX_IF0 = 6;

    // Shared mechanical & initial-state slots (match PmsmParameters)
    public static final int INDEX_FRICTION = 8;
    public static final int INDEX_INERTIA = 9;
    public static final int INDEX_LOAD_TORQUE = 10;
    public static final int INDEX_IA0 = 15;
    public static final int INDEX_OMEGA0 = 17;
    public static final int INDEX_THETA0 = 18;

    // Brush drop, armature reaction, and nonlinear B-H saturation slots
    /** Total two-brush voltage drop {@code V_brush} [V] ({@code >= 0}). */
    public static final int INDEX_V_BRUSH = 20;
    /** Smooth {@code tanh} transition current {@code i_eps} [A] for brush drop. */
    public static final int INDEX_I_BRUSH_EPS = 21;
    /** Armature reaction demagnetization factor {@code k_ar} [1/A] ({@code >= 0}). */
    public static final int INDEX_ARMATURE_REACTION = 22;
    /** Field B-H saturation curve: {@code 0}=Auto, {@code 1}=Froelich, {@code 2}=Tanh, {@code 3}=Linear. */
    public static final int INDEX_SAT_CURVE = 23;
    /** Field saturation knee current {@code i_sat} [A]. */
    public static final int INDEX_I_SAT = 24;
    /** Linear leakage fraction of {@code L_f} ({@code sigma_f in [0.02, 0.50]}). */
    public static final int INDEX_FIELD_LEAKAGE_FRAC = 25;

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
    public static final int INDEX_ALPHA_PM = PmsmParameters.INDEX_ALPHA_PM;
    public static final int INDEX_T_REF = PmsmParameters.INDEX_T_REF;
    public static final int INDEX_T_STATOR = PmsmParameters.INDEX_T_STATOR;
    public static final int INDEX_T_ROTOR = PmsmParameters.INDEX_T_ROTOR;

    // Excitation topology codes
    public static final int MODE_SEPARATE = 0;
    public static final int MODE_SERIES_DC = 1;
    public static final int MODE_UNIVERSAL_AC = 2;
    public static final int MODE_SHUNT_DC = 3;
    public static final int MODE_PM_DC = 4;

    // Field B-H saturation curve codes
    public static final int SAT_AUTO = 0;
    public static final int SAT_FROELICH = 1;
    public static final int SAT_TANH = 2;
    public static final int SAT_LINEAR = 3;

    public static final int MIN_ARRAY_LENGTH = PmsmParameters.MIN_ARRAY_LENGTH;
    public static final double DEFAULT_RA = 0.5;
    public static final double DEFAULT_LA_PM = 2.0e-3;
    public static final double DEFAULT_LA_EXCITED = 10.0e-3;
    public static final double DEFAULT_KM = 0.1;
    public static final double DEFAULT_KF = 0.05;
    public static final double DEFAULT_RF_SHUNT_SEP = 20.0;
    public static final double DEFAULT_RF_SERIES = 2.0;
    public static final double DEFAULT_LF = 0.05;
    public static final double DEFAULT_FRICTION = 1.0e-3;
    public static final double DEFAULT_INERTIA = 0.005;
    public static final double DEFAULT_I_BRUSH_EPS = 0.05;
    public static final double DEFAULT_I_SAT = 5.0;
    public static final double DEFAULT_FIELD_LEAKAGE_FRAC = 0.10;
    public static final double MIN_FIELD_LEAKAGE_FRAC = 0.02;
    public static final double MAX_FIELD_LEAKAGE_FRAC = 0.50;
    public static final double DEFAULT_ALPHA_CU = 0.00393;
    public static final double DEFAULT_T_REF = 25.0;
    private static final double DEFAULT_BREAKAWAY_OMEGA = 0.1;
    private static final double BASE_L_MARGIN = 1.05;

    private DcMachineParameters() {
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

    /**
     * Returns true iff {@code comp} is an {@code LK_MOTOR} (14) in 4-pin Separately Excited mode.
     *
     * @param comp schematic component data
     * @return true for 4-pin {@code A1, A2, F+, F-} layout
     */
    public static boolean isFourPinSeparate(final CircuitModel.ComponentData comp) {
        if (comp == null || comp.getType() != 14) {
            return false;
        }
        final double[] p = extractArray(comp);
        return excitationMode(p, false) == MODE_SEPARATE;
    }

    /** Returns the resolved excitation topology mode code ({@link #MODE_SEPARATE}..{@link #MODE_PM_DC}). */
    public static int excitationMode(final double[] p, final boolean pmType) {
        if (pmType) {
            return MODE_PM_DC;
        }
        final int code = (int) Math.round(getFinite(p, INDEX_EXCITATION_MODE, MODE_SEPARATE));
        return switch (code) {
            case MODE_SERIES_DC, MODE_UNIVERSAL_AC, MODE_SHUNT_DC -> code;
            default -> MODE_SEPARATE;
        };
    }

    /** Returns the armature winding resistance {@code R_a} [Ohm]. */
    public static double ra(final double[] p) {
        return getPos(p, INDEX_RA, DEFAULT_RA);
    }

    /** Returns the armature winding inductance {@code L_a} [H]. */
    public static double la(final double[] p, final boolean pmType) {
        return getPos(p, INDEX_LA, pmType ? DEFAULT_LA_PM : DEFAULT_LA_EXCITED);
    }

    /** Returns {@code K_m} [N·m/A] (PM DC) or unsaturated field constant {@code K_f} [H] (excited). */
    public static double kmOrKf(final double[] p, final boolean pmType) {
        return getPos(p, INDEX_KM_OR_KF, pmType ? DEFAULT_KM : DEFAULT_KF);
    }

    /** Returns the field winding resistance {@code R_f} [Ohm]. */
    public static double rf(final double[] p, final int mode) {
        final double def = (mode == MODE_SERIES_DC || mode == MODE_UNIVERSAL_AC)
                ? DEFAULT_RF_SERIES : DEFAULT_RF_SHUNT_SEP;
        return getPos(p, INDEX_RF, def);
    }

    /** Returns the unsaturated field winding self-inductance {@code L_f} [H]. */
    public static double lf(final double[] p) {
        return getPos(p, INDEX_LF, DEFAULT_LF);
    }

    /** Returns the initial field winding current {@code i_f0} [A]. */
    public static double if0(final double[] p) {
        return getFinite(p, INDEX_IF0, 0.0);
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

    /** Returns the initial armature current {@code i_a0} [A]. */
    public static double ia0(final double[] p) {
        return getFinite(p, INDEX_IA0, 0.0);
    }

    /** Returns the initial mechanical rotor angular velocity {@code omega_0} [rad/s]. */
    public static double omega0(final double[] p) {
        return getFinite(p, INDEX_OMEGA0, 0.0);
    }

    /** Returns the initial mechanical rotor angle {@code theta_0} [rad]. */
    public static double theta0(final double[] p) {
        return getFinite(p, INDEX_THETA0, 0.0);
    }

    /** Returns the total two-brush voltage drop {@code V_brush} [V]. */
    public static double vBrush(final double[] p) {
        return getNonNeg(p, INDEX_V_BRUSH, 0.0);
    }

    /** Returns the smooth {@code tanh} transition current {@code i_eps} [A] for brush drop. */
    public static double iBrushEps(final double[] p) {
        return getPos(p, INDEX_I_BRUSH_EPS, DEFAULT_I_BRUSH_EPS);
    }

    /** Returns the armature reaction demagnetization factor {@code k_ar} [1/A]. */
    public static double armatureReaction(final double[] p) {
        return getNonNeg(p, INDEX_ARMATURE_REACTION, 0.0);
    }

    /** Returns the field B-H saturation knee current {@code i_sat} [A]. */
    public static double iSat(final double[] p) {
        return getPos(p, INDEX_I_SAT, DEFAULT_I_SAT);
    }

    /** Returns the clamped linear leakage fraction {@code sigma_f} of {@code L_f}. */
    public static double fieldLeakageFrac(final double[] p) {
        final double raw = getPos(p, INDEX_FIELD_LEAKAGE_FRAC, DEFAULT_FIELD_LEAKAGE_FRAC);
        return Math.max(MIN_FIELD_LEAKAGE_FRAC, Math.min(MAX_FIELD_LEAKAGE_FRAC, raw));
    }

    /**
     * Resolves the effective B-H saturation curve code.
     *
     * @param p merged parameter array
     * @param mode resolved excitation mode code
     * @return one of {@link #SAT_FROELICH}, {@link #SAT_TANH}, or {@link #SAT_LINEAR}
     */
    public static int resolveSatCurve(final double[] p, final int mode) {
        final int raw = (int) Math.round(getFinite(p, INDEX_SAT_CURVE, SAT_AUTO));
        if (raw == SAT_LINEAR) {
            return SAT_LINEAR;
        }
        if (raw == SAT_FROELICH || raw == SAT_TANH) {
            return raw;
        }
        // SAT_AUTO: enable Froelich saturation by default on Universal AC motor
        return (mode == MODE_UNIVERSAL_AC && iSat(p) > 0.0) ? SAT_FROELICH : SAT_LINEAR;
    }

    /** Returns the parallel core-loss resistance {@code R_c} [Ohm] ({@code 0} disables). */
    public static double coreLossRc(final double[] p) {
        final double v = getFinite(p, INDEX_CORE_LOSS_RC, 0.0);
        return v > 0.0 ? v : 0.0;
    }

    /** Returns the copper resistance temperature coefficient {@code alpha_cu} [1/K]. */
    public static double alphaCu(final double[] p) {
        return (p.length > INDEX_ALPHA_CU && Double.isFinite(p[INDEX_ALPHA_CU]) && p[INDEX_ALPHA_CU] > 0.0)
                ? p[INDEX_ALPHA_CU] : DEFAULT_ALPHA_CU;
    }

    /** Returns the PM flux temperature coefficient {@code alpha_pm} [1/K]. */
    public static double alphaPm(final double[] p) {
        return (p.length > INDEX_ALPHA_PM && Double.isFinite(p[INDEX_ALPHA_PM]))
                ? p[INDEX_ALPHA_PM] : 0.0;
    }

    /** Returns the reference ambient temperature {@code T_ref} [degC]. */
    public static double tRef(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_REF, legacy, DEFAULT_T_REF);
    }

    /** Returns the operating stator/field temperature [degC]. */
    public static double tStator(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_STATOR, legacy, tRef(p));
    }

    /** Returns the operating rotor/armature temperature [degC]. */
    public static double tRotor(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_ROTOR, legacy, tRef(p));
    }

    /** Constant base armature branch inductance [H] stamped into MNA. */
    public static double baseArmatureInductance(final double[] p, final boolean pmType) {
        final int mode = excitationMode(p, pmType);
        final double lArm = la(p, pmType);
        if (mode == MODE_SERIES_DC || mode == MODE_UNIVERSAL_AC) {
            return BASE_L_MARGIN * (lArm + lf(p));
        }
        return BASE_L_MARGIN * lArm;
    }

    /** Constant base field branch inductance [H] stamped into MNA (2-branch modes). */
    public static double baseFieldInductance(final double[] p) {
        return BASE_L_MARGIN * lf(p);
    }

    /**
     * Constructs a {@link DcAndUniversalMachineModel} configured for the active {@link SolverType}.
     *
     * @param name component name on schematic
     * @param p merged parameter slot array
     * @param pmType true for {@code LK_MOTOR_PERM} (51), false for {@code LK_MOTOR} (14)
     * @param hasExternalTorque whether an external load-torque signal tap is connected
     * @param solverType active MNA numerical integration method
     * @return configured {@link DcAndUniversalMachineModel}
     */
    public static DcAndUniversalMachineModel createModel(final String name,
                                                         final double[] p,
                                                         final boolean pmType,
                                                         final boolean hasExternalTorque,
                                                         final SolverType solverType) {
        final int mode = excitationMode(p, pmType);
        final MechanicalLoadModel loadModel = PmsmParameters.createLoadModel(p, hasExternalTorque);
        final RotorLockConfig lockConfig = PmsmParameters.createRotorLockConfig(p);
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                inertia(p),
                friction(p),
                PmsmParameters.coulombFriction(p),
                DEFAULT_BREAKAWAY_OMEGA,
                1,
                omega0(p),
                theta0(p),
                loadModel,
                lockConfig);
        return new DcAndUniversalMachineModel(
                name,
                mode,
                ra(p),
                la(p, pmType),
                kmOrKf(p, pmType),
                rf(p, mode),
                lf(p),
                resolveSatCurve(p, mode),
                iSat(p),
                fieldLeakageFrac(p),
                vBrush(p),
                iBrushEps(p),
                armatureReaction(p),
                coreLossRc(p),
                alphaCu(p),
                alphaPm(p),
                tRef(p),
                tStator(p),
                tRotor(p),
                ia0(p),
                if0(p),
                shaft,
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
