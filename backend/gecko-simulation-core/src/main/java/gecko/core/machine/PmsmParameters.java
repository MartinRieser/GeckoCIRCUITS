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
 * Parameter slot definitions and parser for {@code LK_MOTOR_PMSM} (type 15).
 *
 * <p>Indices {@code 7..18} match {@code classic-v1.0-final} {@code MotorPMSM} verbatim
 * so legacy {@code .ipes} files (e.g. {@code dq_control_pmsm.ipes}) load unchanged.
 * Extended slots start at index {@code 19}; legacy sentinel values ({@code <= 0} /
 * {@code -1}) safely fall back to classic linear sinusoidal SPMSM defaults.</p>
 */
public final class PmsmParameters {

    // Classic .ipes parameter slots (MotorPMSM in classic-v1.0-final)
    public static final int INDEX_FLUX_LINKAGE = 7;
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

    // Extended modern slots (default safely for legacy .ipes files)
    public static final int INDEX_WINDING_CONN = 19;
    public static final int INDEX_SAT_MODE = 20;
    public static final int INDEX_LD_SAT = 21;
    public static final int INDEX_LQ_SAT = 22;
    public static final int INDEX_ID_KNEE = 23;
    public static final int INDEX_IQ_KNEE = 24;
    public static final int INDEX_CROSS_COUPLING = 25;
    public static final int INDEX_BEMF_MODE = 26;
    public static final int INDEX_H5 = 27;
    public static final int INDEX_H7 = 28;
    public static final int INDEX_COGGING_AMP = 29;
    public static final int INDEX_COGGING_ORDER = 30;
    public static final int INDEX_CORE_LOSS_RC = 31;
    public static final int INDEX_COULOMB_FRICTION = 32;
    public static final int INDEX_LOAD_TYPE = 33;
    public static final int INDEX_LOAD_K1 = 34;
    public static final int INDEX_LOAD_K2 = 35;
    public static final int INDEX_LOCK_MODE = 36;
    public static final int INDEX_LOCK_ANGLE_DEG = 37;
    public static final int INDEX_LOCK_ANGLE_ELEC = 38;
    public static final int INDEX_LOCK_TIME = 39;
    public static final int INDEX_LOCK_HOLD_TORQUE = 40;
    public static final int INDEX_ALPHA_CU = 41;
    public static final int INDEX_ALPHA_PM = 42;
    public static final int INDEX_T_REF = 43;
    public static final int INDEX_T_STATOR = 44;
    public static final int INDEX_T_ROTOR = 45;

    // Shared load-model parameters for modes 3..6 (Pump, Compressor, Washer, EV Traction)
    public static final int INDEX_LOAD_P0 = 46;
    public static final int INDEX_LOAD_P1 = 47;
    public static final int INDEX_LOAD_P2 = 48;
    public static final int INDEX_LOAD_P3 = 49;
    public static final int INDEX_LOAD_P4 = 50;
    public static final int INDEX_LOAD_P5 = 51;
    public static final int INDEX_LOAD_P6 = 52;
    public static final int INDEX_LOAD_P7 = 53;
    public static final int INDEX_LOAD_P8 = 54;

    // Optional 3-node dynamic electro-thermal network & fault monitor (Phase 6, T6.3)
    /** Dynamic 3-node thermal preset: 0=Disabled, 1=TEFC Industrial, 2=EV Water-Cooled, 3=Appliance Fan. */
    public static final int INDEX_THERMAL_PRESET = 55;
    /** Ambient cooling temperature [degC] for dynamic thermal network. */
    public static final int INDEX_T_AMB = 56;
    /** Over-temperature fault threshold [degC] (0 = preset default). */
    public static final int INDEX_T_OVERTEMP = 57;
    /** Magnet demagnetization temperature threshold [degC] (0 = preset default). */
    public static final int INDEX_T_DEMAG = 58;
    /** Irreversible demagnetizing current limit {@code |i_d|} [A] (0 = disabled). */
    public static final int INDEX_I_DEMAG = 59;

    public static final int MIN_ARRAY_LENGTH = 60;
    public static final double DEFAULT_ALPHA_CU = 0.00393;
    public static final double DEFAULT_ALPHA_PM = -0.0012;
    public static final double DEFAULT_T_REF = 25.0;
    /** Explicit sentinel marking an optional temperature slot as unset (inherits {@code T_ref}). */
    public static final double TEMP_UNSET = MachineParameterUtils.TEMP_UNSET_SENTINEL;

    private PmsmParameters() {
    }

    /**
     * Merges raw numeric parameter slots with named parameter map overrides
     * ({@code param0..param45} and semantic keys) from a parsed {@link CircuitModel.ComponentData}.
     */
    public static double[] extractArray(final CircuitModel.ComponentData comp) {
        return MachineParameterUtils.extractArray(comp, MIN_ARRAY_LENGTH);
    }

    /** Returns the permanent magnet flux linkage per phase [Wb] ({@code 0} for SynRM). */
    public static double fluxLinkage(final double[] p) {
        return getNonNeg(p, INDEX_FLUX_LINKAGE, 0.15);
    }

    /** Returns the viscous shaft damping coefficient [N·m·s/rad]. */
    public static double friction(final double[] p) {
        return getNonNeg(p, INDEX_FRICTION, 2.0e-4);
    }

    /** Returns the total shaft moment of inertia [kg·m^2]. */
    public static double inertia(final double[] p) {
        return getPos(p, INDEX_INERTIA, 4.0e-4);
    }

    /** Returns the constant mechanical load torque [N·m]. */
    public static double loadTorque(final double[] p) {
        return getFinite(p, INDEX_LOAD_TORQUE, 0.0);
    }

    /** Returns the number of magnetic pole pairs {@code p} ({@code >= 1}). */
    public static int polePairs(final double[] p) {
        return Math.max(1, (int) Math.round(getPos(p, INDEX_POLE_PAIRS, 1.0)));
    }

    /** Returns the stator phase resistance {@code R_s} at reference temperature [Ohm]. */
    public static double rs(final double[] p) {
        return getPos(p, INDEX_RS, 0.5);
    }

    /** Returns the unsaturated d-axis inductance {@code L_d} [H]. */
    public static double ld(final double[] p) {
        return getPos(p, INDEX_LD, 2.0e-3);
    }

    /** Returns the unsaturated q-axis inductance {@code L_q} [H]. */
    public static double lq(final double[] p) {
        return getPos(p, INDEX_LQ, 2.0e-3);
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
        final int code = (int) Math.round(getFinite(p, INDEX_WINDING_CONN, 0.0));
        return WindingConnection.fromCode(code);
    }

    /** Builds the {@link FluxSaturationModel} (linear, parametric, or 2D CSV LUT). */
    public static FluxSaturationModel createFluxModel(final double[] p, final String lutCsv) {
        final double ld0 = ld(p);
        final double lq0 = lq(p);
        final int satMode = (int) Math.round(getFinite(p, INDEX_SAT_MODE, 0.0));
        if (satMode == 2 && lutCsv != null && !lutCsv.isBlank()) {
            return FluxSaturationModel.LookupTable2DFluxModel.parseCsv(lutCsv);
        }
        if (satMode == 1) {
            final double ldSat = getPos(p, INDEX_LD_SAT, ld0);
            final double lqSat = getPos(p, INDEX_LQ_SAT, lq0);
            final double idKnee = getPos(p, INDEX_ID_KNEE, 20.0);
            final double iqKnee = getPos(p, INDEX_IQ_KNEE, 20.0);
            final double cross = getNonNeg(p, INDEX_CROSS_COUPLING, 0.0);
            return new FluxSaturationModel.ParametricSaturationFluxModel(
                    ld0, lq0, ldSat, lqSat, idKnee, iqKnee, cross);
        }
        return new FluxSaturationModel.LinearFluxModel(ld0, lq0);
    }

    /** Builds the {@link BackEmfProfile} (sinusoidal, trapezoidal BLDC, or custom harmonics). */
    public static BackEmfProfile createBackEmfProfile(final double[] p) {
        final int modeCode = (int) Math.round(getFinite(p, INDEX_BEMF_MODE, 0.0));
        final BackEmfProfile.Mode mode = BackEmfProfile.Mode.fromCode(modeCode);
        final double h5 = getFinite(p, INDEX_H5, 0.0);
        final double h7 = getFinite(p, INDEX_H7, 0.0);
        final double cogAmp = getNonNeg(p, INDEX_COGGING_AMP, 0.0);
        final double cogOrder = getNonNeg(p, INDEX_COGGING_ORDER, 0.0);
        return new BackEmfProfile(mode, h5, h7, cogAmp, cogOrder, 0.0);
    }

    /**
     * Returns {@code true} when {@code load_type == 0} (constant load default),
     * an external torque signal is wired ({@code hasExternalTorque == true}), AND
     * {@code load_torque != 0.0}. Per legacy semantics, {@link #createLoadModel}
     * uses the external signal in this case, overriding the configured constant torque.
     *
     * @param p raw PMSM parameter array
     * @param hasExternalTorque {@code true} if an external torque control signal is connected
     * @return {@code true} when the external torque signal overrides a non-zero constant load torque
     */
    public static boolean isExternalTorqueOverridingConstantLoad(final double[] p,
                                                                 final boolean hasExternalTorque) {
        if (!hasExternalTorque) {
            return false;
        }
        final int type = (int) Math.round(getFinite(p, INDEX_LOAD_TYPE, 0.0));
        return type == 0 && loadTorque(p) != 0.0;
    }

    /** Builds the {@link MechanicalLoadModel} from {@code INDEX_LOAD_TYPE} and {@code p0..p8}. */
    public static MechanicalLoadModel createLoadModel(final double[] p, final boolean hasExternalTorque) {
        final int type = (int) Math.round(getFinite(p, INDEX_LOAD_TYPE, 0.0));
        if (type == 2 || (type == 0 && hasExternalTorque)) {
            return new MechanicalLoadModel.ExternalSignalLoad();
        }
        return switch (type) {
            case 1 -> new MechanicalLoadModel.FanLoad(
                    coulombFriction(p),
                    getNonNeg(p, INDEX_LOAD_K1, 0.0),
                    getNonNeg(p, INDEX_LOAD_K2, 0.0),
                    MechanicalLoadModel.FanLoad.DEFAULT_OMEGA_EPS,
                    0.0);
            case 3 -> new PumpLoad(
                    PumpLoad.PumpMode.fromCode((int) Math.round(getFinite(p, INDEX_LOAD_P0, 0.0))),
                    getNonNeg(p, INDEX_LOAD_P1, 10.0),
                    getNonNeg(p, INDEX_LOAD_P2, 1.0e-3),
                    getNonNeg(p, INDEX_LOAD_P3, 5.0e5),
                    getNonNeg(p, INDEX_LOAD_P4, 5.0e5),
                    getPos(p, INDEX_LOAD_P5, 0.70),
                    getNonNeg(p, INDEX_LOAD_P6, 1.0e-5),
                    getNonNeg(p, INDEX_LOAD_P7, 0.05),
                    getNonNeg(p, INDEX_LOAD_P8, 0.0),
                    PumpLoad.DEFAULT_WATER_DENSITY,
                    0.0,
                    PumpLoad.FaultMode.NONE,
                    0.0);
            case 4 -> {
                final HeatPumpCompressorLoad.CompressorType ct =
                        HeatPumpCompressorLoad.CompressorType.fromCode(
                                (int) Math.round(getFinite(p, INDEX_LOAD_P0, 0.0)));
                final double tMean = getNonNeg(p, INDEX_LOAD_P1, 3.0);
                final double pEvap = getPos(p, INDEX_LOAD_P2, 4.0);
                final double pCond = getPos(p, INDEX_LOAD_P3, 18.0);
                yield new HeatPumpCompressorLoad(
                        ct,
                        tMean,
                        getNonNeg(p, INDEX_LOAD_P4, 0.0),
                        pEvap,
                        pCond,
                        HeatPumpCompressorLoad.DEFAULT_POLYTROPIC_GAMMA,
                        getNonNeg(p, INDEX_LOAD_P5, tMean * (ct == HeatPumpCompressorLoad.CompressorType.SINGLE_ROTARY ? 0.85 : 0.10)),
                        getNonNeg(p, INDEX_LOAD_P6, tMean * (ct == HeatPumpCompressorLoad.CompressorType.TWIN_ROTARY ? 0.70 : 0.20)),
                        getNonNeg(p, INDEX_LOAD_P7, tMean * 0.08),
                        0.0, 0.0, 0.0,
                        getNonNeg(p, INDEX_LOAD_P8, 1.0e-3),
                        0.0);
            }
            case 5 -> new WashingMachineLoad(
                    getPos(p, INDEX_LOAD_P0, 10.0),
                    getPos(p, INDEX_LOAD_P1, 0.92),
                    getPos(p, INDEX_LOAD_P2, 0.8),
                    getNonNeg(p, INDEX_LOAD_P3, 1.5),
                    getNonNeg(p, INDEX_LOAD_P4, 0.05),
                    getNonNeg(p, INDEX_LOAD_P5, 0.5),
                    getNonNeg(p, INDEX_LOAD_P6, 0.25),
                    getNonNeg(p, INDEX_LOAD_P7, 0.0),
                    getNonNeg(p, INDEX_LOAD_P8, 0.0));
            case 6 -> new VehicleTractionLoad(
                    getPos(p, INDEX_LOAD_P0, 1600.0),
                    getPos(p, INDEX_LOAD_P1, 0.32),
                    getNonNeg(p, INDEX_LOAD_P2, 0.01),
                    getNonNeg(p, INDEX_LOAD_P3, 0.28),
                    getNonNeg(p, INDEX_LOAD_P4, 2.3),
                    VehicleTractionLoad.DEFAULT_AIR_DENSITY,
                    getFinite(p, INDEX_LOAD_P5, 0.0),
                    getFinite(p, INDEX_LOAD_P6, 0.0),
                    0.0,
                    getPos(p, INDEX_LOAD_P7, 9.0),
                    getPos(p, INDEX_LOAD_P8, 0.96));
            case 7 -> new MechanicalLoadModel.OpposingConstantLoad(
                    loadTorque(p),
                    getPos(p, INDEX_LOAD_P0, MechanicalLoadModel.OpposingConstantLoad.DEFAULT_OMEGA_EPS));
            default -> new MechanicalLoadModel.ConstantTorqueLoad(loadTorque(p));
        };
    }

    /** Builds the {@link RotorLockConfig} from {@code INDEX_LOCK_MODE} and related slots. */
    public static RotorLockConfig createRotorLockConfig(final double[] p) {
        final int modeCode = (int) Math.round(getFinite(p, INDEX_LOCK_MODE, 0.0));
        final RotorLockConfig.RotorLockMode mode = RotorLockConfig.RotorLockMode.fromCode(modeCode);
        final double angleDeg = getFinite(p, INDEX_LOCK_ANGLE_DEG, 0.0);
        final boolean elec = getFinite(p, INDEX_LOCK_ANGLE_ELEC, 0.0) > 0.5;
        final double lockTime = getNonNeg(p, INDEX_LOCK_TIME, 0.0);
        final double holdTorque = getFinite(p, INDEX_LOCK_HOLD_TORQUE, 0.0);
        return new RotorLockConfig(mode, Math.toRadians(angleDeg), elec, lockTime,
                holdTorque > 0.0 ? holdTorque : Double.POSITIVE_INFINITY);
    }

    /** Returns the parallel core-loss resistance {@code R_c} [Ohm] ({@code 0} disables). */
    public static double coreLossRc(final double[] p) {
        final double v = getFinite(p, INDEX_CORE_LOSS_RC, 0.0);
        return v > 0.0 ? v : 0.0;
    }

    /** Returns the smoothed Coulomb dry-friction torque [N·m]. */
    public static double coulombFriction(final double[] p) {
        return getNonNeg(p, INDEX_COULOMB_FRICTION, 0.0);
    }

    /** Returns the copper resistance temperature coefficient {@code alpha_cu} [1/K]. */
    public static double alphaCu(final double[] p) {
        return (p.length > INDEX_ALPHA_CU && Double.isFinite(p[INDEX_ALPHA_CU]) && p[INDEX_ALPHA_CU] > 0.0)
                ? p[INDEX_ALPHA_CU] : DEFAULT_ALPHA_CU;
    }

    /** Returns the PM flux-linkage temperature coefficient {@code alpha_pm} [1/K]. */
    public static double alphaPm(final double[] p) {
        return (p.length > INDEX_ALPHA_PM && Double.isFinite(p[INDEX_ALPHA_PM]) && p[INDEX_ALPHA_PM] != 0.0)
                ? p[INDEX_ALPHA_PM] : DEFAULT_ALPHA_PM;
    }

    /** Returns the reference ambient temperature {@code T_ref} [degC]. */
    public static double tRef(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_REF, legacy, DEFAULT_T_REF);
    }

    /** Returns the initial/operating stator winding temperature [degC]. */
    public static double tStator(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_STATOR, legacy, tRef(p));
    }

    /** Returns the initial/operating rotor magnet temperature [degC]. */
    public static double tRotor(final double[] p) {
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        return MachineParameterUtils.getTemperatureC(p, INDEX_T_ROTOR, legacy, tRef(p));
    }

    /**
     * Extracts optional 2D flux/inductance CSV LUT text from either the named
     * parameter map ({@code "lutCsv"}) or {@code parameterStrings[2]}.
     */
    public static String extractLutCsv(final CircuitModel.ComponentData comp) {
        if (comp == null) {
            return null;
        }
        if (comp.getParameters() != null) {
            final Object val = comp.getParameters().get("lutCsv");
            if (val instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        final String[] ps = comp.getParameterStrings();
        if (ps != null && ps.length > 2 && ps[2] != null && !ps[2].isBlank()
                && !"NIX_NIX_NIX".equalsIgnoreCase(ps[2].trim())
                && !"0".equals(ps[2].trim())) {
            return ps[2];
        }
        return null;
    }

    /** Creates a {@link PmsmMachineModel} from a parsed component and parameter array. */
    public static PmsmMachineModel createModel(final String name,
                                               final double[] p,
                                               final String lutCsv,
                                               final boolean hasExternalTorque) {
        return createModel(name, p, lutCsv, hasExternalTorque, SolverType.SOLVER_BE);
    }

    /** Creates a {@link PmsmMachineModel} configured for the active {@link SolverType}. */
    public static PmsmMachineModel createModel(final String name,
                                               final double[] p,
                                               final String lutCsv,
                                               final boolean hasExternalTorque,
                                               final SolverType solverType) {
        final FluxSaturationModel fluxModel = createFluxModel(p, lutCsv);
        final BackEmfProfile bemf = createBackEmfProfile(p);
        final MechanicalLoadModel loadModel = createLoadModel(p, hasExternalTorque);
        final RotorLockConfig lockConfig = createRotorLockConfig(p);
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                inertia(p),
                friction(p),
                coulombFriction(p),
                0.1,
                polePairs(p),
                omega0(p),
                theta0(p),
                loadModel,
                lockConfig);
        final double ia0 = ia0(p);
        final double ib0 = ib0(p);
        final double ic0 = -(ia0 + ib0);
        return new PmsmMachineModel(
                name,
                rs(p),
                fluxLinkage(p),
                polePairs(p),
                fluxModel,
                bemf,
                shaft,
                coreLossRc(p),
                alphaCu(p),
                alphaPm(p),
                tRef(p),
                tStator(p),
                tRotor(p),
                new double[]{ia0, ib0, ic0},
                solverType,
                createThermalMonitor(p));
    }

    /** Builds the optional 3-node {@link MachineThermalMonitor} from parameter slots {@code 55..59}. */
    public static MachineThermalMonitor createThermalMonitor(final double[] p) {
        final int presetCode = (int) Math.round(getFinite(p, INDEX_THERMAL_PRESET, 0.0));
        final boolean legacy = MachineParameterUtils.isLegacyZeroThermalBlock(
                p, INDEX_ALPHA_CU, INDEX_ALPHA_PM, INDEX_T_REF);
        final double tAmbVal = MachineParameterUtils.getTemperatureC(p, INDEX_T_AMB, legacy, tRef(p));
        return new MachineThermalMonitor(
                presetCode,
                tAmbVal,
                tStator(p),
                tRotor(p),
                getNonNeg(p, INDEX_T_OVERTEMP, 0.0),
                getNonNeg(p, INDEX_T_DEMAG, 0.0),
                getNonNeg(p, INDEX_I_DEMAG, 0.0));
    }

    /**
     * Computes the constant base phase inductance {@code L_base} stamped into MNA.
     * Exact {@code Ld} for linear isotropic SPMSM (zero residual), otherwise
     * {@code 1.05 * maxInductance()} to guarantee contraction for saliency/saturation.
     */
    public static double computeBaseInductance(final double[] p, final String lutCsv) {
        final FluxSaturationModel fm = createFluxModel(p, lutCsv);
        return fm.isLinearIsotropic() ? fm.maxInductance() : 1.05 * fm.maxInductance();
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
