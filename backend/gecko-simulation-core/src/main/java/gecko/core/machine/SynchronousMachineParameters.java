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
 * Parameter slot definitions and parser for wound-rotor / electrically excited
 * synchronous machines: {@code LK_MOTOR_SMSALIENT} (type 16) and
 * {@code LK_MOTOR_SMROUND} (type 17).
 *
 * <p>Mechanical, thermal, load-suite, and rotor-lock slots ({@code 8..19} and
 * {@code 31..54}) align verbatim with {@link PmsmParameters} so existing load
 * builders, UI groups, and presets reuse identically across synchronous machines.</p>
 */
public final class SynchronousMachineParameters {

    /** Field-to-stator d-axis mutual inductance {@code M_f} [H]. */
    public static final int INDEX_MFD = 7;
    public static final int INDEX_FRICTION = 8;
    public static final int INDEX_INERTIA = 9;
    public static final int INDEX_LOAD_TORQUE = 10;
    public static final int INDEX_POLE_PAIRS = 11;
    public static final int INDEX_RS = 12;
    public static final int INDEX_LD = 13;
    public static final int INDEX_LQ = 14;
    public static final int INDEX_IA0 = 15;
    public static final int INDEX_IB0 = 16;
    public static final int INDEX_OMEGA0 = 17;
    public static final int INDEX_THETA0 = 18;
    public static final int INDEX_WINDING_CONN = 19;

    // Rotor field winding slots
    /** Rotor field resistance {@code R_f} [Ohm]. */
    public static final int INDEX_RF = 20;
    /** Rotor field self-inductance {@code L_f} [H]. */
    public static final int INDEX_LF = 21;
    /** Initial rotor field current {@code i_f0} [A]. */
    public static final int INDEX_IF0 = 22;

    // Optional d/q damper winding slots (0 resistance/inductance disables damper)
    /** d-axis damper resistance {@code R_kd} [Ohm] (0 = disabled). */
    public static final int INDEX_RKD = 23;
    /** d-axis damper self-inductance {@code L_kd} [H] (0 = disabled). */
    public static final int INDEX_LKD = 24;
    /** Stator-d to damper-kd mutual inductance {@code M_kd} [H] ({@code <= 0} auto-derives). */
    public static final int INDEX_MKD = 25;
    /** q-axis damper resistance {@code R_kq} [Ohm] (0 = disabled). */
    public static final int INDEX_RKQ = 26;
    /** q-axis damper self-inductance {@code L_kq} [H] (0 = disabled). */
    public static final int INDEX_LKQ = 27;
    /** Stator-q to damper-kq mutual inductance {@code M_kq} [H] ({@code <= 0} auto-derives). */
    public static final int INDEX_MKQ = 28;
    /** Field-to-kd mutual inductance {@code M_fkd} [H] ({@code <= 0} auto-derives). */
    public static final int INDEX_MFKD = 29;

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
    public static final int INDEX_ALPHA_F = PmsmParameters.INDEX_ALPHA_PM;
    public static final int INDEX_T_REF = PmsmParameters.INDEX_T_REF;
    public static final int INDEX_T_STATOR = PmsmParameters.INDEX_T_STATOR;
    public static final int INDEX_T_ROTOR = PmsmParameters.INDEX_T_ROTOR;
    public static final int INDEX_LOAD_P0 = PmsmParameters.INDEX_LOAD_P0;
    public static final int INDEX_LOAD_P8 = PmsmParameters.INDEX_LOAD_P8;

    public static final int MIN_ARRAY_LENGTH = PmsmParameters.MIN_ARRAY_LENGTH;
    public static final double DEFAULT_ALPHA_CU = 0.00393;
    public static final double DEFAULT_T_REF = 25.0;
    private static final double AUTO_COUPLING_K = 0.85;
    private static final double BASE_L_MARGIN = 1.05;

    private SynchronousMachineParameters() {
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

    /** Returns the field-to-stator d-axis mutual inductance {@code M_f} [H]. */
    public static double mf(final double[] p) {
        return getNonNeg(p, INDEX_MFD, 0.05);
    }

    /** Returns the viscous shaft damping coefficient [N·m·s/rad]. */
    public static double friction(final double[] p) {
        return getNonNeg(p, INDEX_FRICTION, 1.0e-3);
    }

    /** Returns the total shaft moment of inertia [kg·m^2]. */
    public static double inertia(final double[] p) {
        return getPos(p, INDEX_INERTIA, 0.05);
    }

    /** Returns the constant mechanical load torque [N·m]. */
    public static double loadTorque(final double[] p) {
        return getFinite(p, INDEX_LOAD_TORQUE, 0.0);
    }

    /** Returns the number of magnetic pole pairs {@code p} ({@code >= 1}). */
    public static int polePairs(final double[] p) {
        return Math.max(1, (int) Math.round(getPos(p, INDEX_POLE_PAIRS, 2.0)));
    }

    /** Returns the stator phase resistance {@code R_s} [Ohm]. */
    public static double rs(final double[] p) {
        return getPos(p, INDEX_RS, 0.5);
    }

    /** Returns the d-axis synchronous inductance {@code L_d} [H]. */
    public static double ld(final double[] p) {
        return getPos(p, INDEX_LD, 8.0e-3);
    }

    /** Returns the q-axis synchronous inductance {@code L_q} [H] (equals {@code L_d} for round rotor). */
    public static double lq(final double[] p, final boolean roundRotor) {
        if (roundRotor) {
            return ld(p);
        }
        return getPos(p, INDEX_LQ, 4.0e-3);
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

    /** Returns the rotor field winding resistance {@code R_f} [Ohm]. */
    public static double rf(final double[] p) {
        return getPos(p, INDEX_RF, 5.0);
    }

    /** Returns the rotor field self-inductance {@code L_f} [H]. */
    public static double lf(final double[] p) {
        return getPos(p, INDEX_LF, 0.5);
    }

    /** Returns the initial rotor field current {@code i_f0} [A]. */
    public static double if0(final double[] p) {
        return getFinite(p, INDEX_IF0, 0.0);
    }

    /** Returns the d-axis damper resistance {@code R_kd} [Ohm] ({@code 0} disables). */
    public static double rkd(final double[] p) {
        return getNonNeg(p, INDEX_RKD, 0.0);
    }

    /** Returns the d-axis damper self-inductance {@code L_kd} [H]. */
    public static double lkd(final double[] p) {
        return getNonNeg(p, INDEX_LKD, 0.0);
    }

    /** Returns the stator-d to damper-kd mutual inductance {@code M_kd} [H] (auto-derived if {@code <= 0}). */
    public static double mkd(final double[] p) {
        final double explicit = getNonNeg(p, INDEX_MKD, 0.0);
        if (explicit > 0.0) {
            return explicit;
        }
        final double lkdVal = lkd(p);
        return (rkd(p) > 0.0 && lkdVal > 0.0)
                ? AUTO_COUPLING_K * Math.sqrt((2.0 / 3.0) * ld(p) * lkdVal) : 0.0;
    }

    /** Returns the q-axis damper resistance {@code R_kq} [Ohm] ({@code 0} disables). */
    public static double rkq(final double[] p) {
        return getNonNeg(p, INDEX_RKQ, 0.0);
    }

    /** Returns the q-axis damper self-inductance {@code L_kq} [H]. */
    public static double lkq(final double[] p) {
        return getNonNeg(p, INDEX_LKQ, 0.0);
    }

    /** Returns the stator-q to damper-kq mutual inductance {@code M_kq} [H] (auto-derived if {@code <= 0}). */
    public static double mkq(final double[] p, final boolean roundRotor) {
        final double explicit = getNonNeg(p, INDEX_MKQ, 0.0);
        if (explicit > 0.0) {
            return explicit;
        }
        final double lkqVal = lkq(p);
        return (rkq(p) > 0.0 && lkqVal > 0.0)
                ? AUTO_COUPLING_K * Math.sqrt((2.0 / 3.0) * lq(p, roundRotor) * lkqVal) : 0.0;
    }

    /** Returns the field-to-kd damper mutual inductance {@code M_fkd} [H] (auto-derived if {@code <= 0}). */
    public static double mfkd(final double[] p) {
        final double explicit = getNonNeg(p, INDEX_MFKD, 0.0);
        if (explicit > 0.0) {
            return explicit;
        }
        final double lkdVal = lkd(p);
        return (rkd(p) > 0.0 && lkdVal > 0.0)
                ? AUTO_COUPLING_K * Math.sqrt(lf(p) * lkdVal) : 0.0;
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

    /** Returns the rotor field winding temperature coefficient {@code alpha_f} [1/K]. */
    public static double alphaF(final double[] p) {
        return (p.length > INDEX_ALPHA_F && Double.isFinite(p[INDEX_ALPHA_F]) && p[INDEX_ALPHA_F] > 0.0)
                ? p[INDEX_ALPHA_F] : DEFAULT_ALPHA_CU;
    }

    /** Returns the reference ambient temperature {@code T_ref} [degC]. */
    public static double tRef(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_F, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_REF, legacy, DEFAULT_T_REF);
    }

    /** Returns the operating stator winding temperature [degC]. */
    public static double tStator(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_F, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_STATOR, legacy, tRef(p));
    }

    /** Returns the operating rotor field temperature [degC]. */
    public static double tRotor(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_F, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_ROTOR, legacy, tRef(p));
    }

    /** Constant base stator inductance [H] stamped into MNA for contraction stability. */
    public static double computeStatorBaseInductance(final double[] p, final boolean roundRotor) {
        return BASE_L_MARGIN * Math.max(ld(p), lq(p, roundRotor));
    }

    /** Constant base rotor field inductance [H] stamped into MNA for contraction stability. */
    public static double computeFieldBaseInductance(final double[] p) {
        return BASE_L_MARGIN * lf(p);
    }

    /**
     * Constructs a {@link WoundRotorSmMachineModel} configured for the active {@link SolverType}.
     *
     * @param name component name on schematic
     * @param p merged parameter slot array
     * @param roundRotor true for {@code LK_MOTOR_SMROUND} (17), false for {@code LK_MOTOR_SMSALIENT} (16)
     * @param hasExternalTorque whether an external load-torque signal tap is connected
     * @param solverType active MNA numerical integration method
     * @return configured {@link WoundRotorSmMachineModel}
     */
    public static WoundRotorSmMachineModel createModel(final String name,
                                                       final double[] p,
                                                       final boolean roundRotor,
                                                       final boolean hasExternalTorque,
                                                       final SolverType solverType) {
        final MechanicalLoadModel loadModel = PmsmParameters.createLoadModel(p, hasExternalTorque);
        final RotorLockConfig lockConfig = PmsmParameters.createRotorLockConfig(p);
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                inertia(p),
                friction(p),
                PmsmParameters.coulombFriction(p),
                0.1,
                polePairs(p),
                omega0(p),
                theta0(p),
                loadModel,
                lockConfig);
        final double ia0 = ia0(p);
        final double ib0 = ib0(p);
        final double ic0 = -(ia0 + ib0);
        return new WoundRotorSmMachineModel(
                name,
                roundRotor,
                rs(p),
                ld(p),
                lq(p, roundRotor),
                rf(p),
                lf(p),
                mf(p),
                rkd(p),
                lkd(p),
                mkd(p),
                rkq(p),
                lkq(p),
                mkq(p, roundRotor),
                mfkd(p),
                polePairs(p),
                shaft,
                coreLossRc(p),
                alphaCu(p),
                alphaF(p),
                tRef(p),
                tStator(p),
                tRotor(p),
                new double[]{ia0, ib0, ic0, if0(p)},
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
