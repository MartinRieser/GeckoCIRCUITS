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

/**
 * MNA-coupled brushed DC and universal AC/DC motor model supporting:
 * <ul>
 *   <li><strong>Permanent Magnet DC</strong> ({@code LK_MOTOR_PERM}, type 51, 2-pin, 1 branch)</li>
 *   <li><strong>Separately Excited DC</strong> ({@code LK_MOTOR}, type 14, mode 0, 4-pin, 2 branches)</li>
 *   <li><strong>Series DC</strong> ({@code LK_MOTOR}, type 14, mode 1, 2-pin, 1 branch)</li>
 *   <li><strong>Universal AC/DC Series</strong> ({@code LK_MOTOR}, type 14, mode 2, 2-pin, 1 branch)</li>
 *   <li><strong>Shunt DC</strong> ({@code LK_MOTOR}, type 14, mode 3, 2-pin, 2 parallel branches)</li>
 * </ul>
 *
 * <h3>Governing Equations</h3>
 * <pre>
 *   Phi_eff(i_f, i_a) = Phi_raw(i_f) * max(0.1, 1 / (1 + k_ar * |i_a|))
 *   e_rot             = Phi_eff * omega_m
 *   v_brush           = V_brush * tanh(i_a / i_eps)
 *   T_e               = Phi_eff * i_a
 * </pre>
 * <p>Inductive residual-flux derivatives ({@code d(psi_res)/dt}) are separated from the
 * algebraic EMF ({@code e_rot + v_brush}) so trapezoidal integration stays ringing-free.
 * In Universal AC mode, optional {@code coreLossRc > 0} is physically stamped across the
 * AC terminals in {@code NetlistBuilder} so laminated-core iron loss is drawn directly from mains.</p>
 */
public final class DcAndUniversalMachineModel implements ElectricalMachineModel {

    private static final double BASE_L_MARGIN = 1.05;
    private static final double MIN_RES = 1.0e-6;
    private static final double MIN_IND = 1.0e-9;
    private static final double MIN_CORE_LOSS_OMEGA = 1.0e-3;
    private static final double MIN_ARMATURE_REACTION_FACTOR = 0.1;

    /** Supported telemetry signal keys exposed via {@link #getSignalValue(String)}. */
    private static final String[] SIGNAL_KEYS = {
            "ia", "if", "va", "vf", "psi_f", "phi_eff", "e_bemf", "v_brush",
            "omega_m", "n_rpm", "theta_m",
            "Te", "Tload", "P_elec", "P_field", "P_mech", "P_cu", "P_brush", "P_fe"
    };

    /** Immutable rollback snapshot for adaptive timestep rejection. */
    private record Snapshot(
            double[] prevResPsi,
            double[] prevPrevResPsi,
            double[] prevDResDt,
            boolean hasPrevPrev,
            double lastIa,
            double lastIf,
            double lastVa,
            double lastVf,
            double lastPsiF,
            double lastPhiEff,
            double lastEBemf,
            double lastVBrush,
            double lastTe,
            double lastPElec,
            double lastPField,
            double lastPCu,
            double lastPBrush,
            double lastPFe,
            MechanicalShaftRuntime.Snapshot shaftSnapshot
    ) {
    }

    private final String name;
    private final int mode;
    private final int branchCount;
    private final double raRef;
    private final double la;
    private final double kmOrKfRef;
    private final double rfRef;
    private final double lf;
    private final int satCurve;
    private final double iSat;
    private final double fieldLeakageFrac;
    private final double vBrushMax;
    private final double iBrushEps;
    private final double armatureReactionK;
    private final double coreLossRc;
    private final double alphaCu;
    private final double alphaPm;
    private final double tRef;
    private final double baseArmatureL;
    private final double baseFieldL;
    private final MechanicalShaftRuntime shaft;
    private final SolverType solverType;

    private double raEffective;
    private double rfEffective;
    private double kmEffective;

    private final double[] prevResPsi;
    private final double[] prevPrevResPsi;
    private final double[] prevDResDt;
    private boolean hasPrevPrev;

    private double lastIa;
    private double lastIf;
    private double lastVa;
    private double lastVf;
    private double lastPsiF;
    private double lastPhiEff;
    private double lastEBemf;
    private double lastVBrush;
    private double lastTe;
    private double lastPElec;
    private double lastPField;
    private double lastPCu;
    private double lastPBrush;
    private double lastPFe;

    public DcAndUniversalMachineModel(final String name,
                                      final int mode,
                                      final double raRef,
                                      final double la,
                                      final double kmOrKfRef,
                                      final double rfRef,
                                      final double lf,
                                      final int satCurve,
                                      final double iSat,
                                      final double fieldLeakageFrac,
                                      final double vBrushMax,
                                      final double iBrushEps,
                                      final double armatureReactionK,
                                      final double coreLossRc,
                                      final double alphaCu,
                                      final double alphaPm,
                                      final double tRef,
                                      final double statorTempC,
                                      final double rotorTempC,
                                      final double ia0,
                                      final double if0,
                                      final MechanicalShaftRuntime shaft,
                                      final SolverType solverType) {
        this.name = name != null ? name : "DC";
        this.mode = mode;
        this.branchCount = (mode == DcMachineParameters.MODE_SEPARATE
                || mode == DcMachineParameters.MODE_SHUNT_DC) ? 2 : 1;
        this.raRef = Math.max(MIN_RES, raRef);
        this.la = Math.max(MIN_IND, la);
        this.kmOrKfRef = Math.max(0.0, kmOrKfRef);
        this.rfRef = Math.max(MIN_RES, rfRef);
        this.lf = Math.max(MIN_IND, lf);
        this.satCurve = satCurve;
        this.iSat = Math.max(MIN_IND, iSat);
        this.fieldLeakageFrac = fieldLeakageFrac;
        this.vBrushMax = Math.max(0.0, vBrushMax);
        this.iBrushEps = Math.max(1.0e-4, iBrushEps);
        this.armatureReactionK = Math.max(0.0, armatureReactionK);
        this.coreLossRc = coreLossRc > 0.0 ? coreLossRc : 0.0;
        this.alphaCu = alphaCu;
        this.alphaPm = alphaPm;
        this.tRef = tRef;
        this.shaft = shaft;
        this.solverType = solverType != null ? solverType : SolverType.SOLVER_BE;

        this.baseArmatureL = (isSeriesOrUniversal())
                ? BASE_L_MARGIN * (this.la + this.lf)
                : BASE_L_MARGIN * this.la;
        this.baseFieldL = BASE_L_MARGIN * this.lf;

        this.prevResPsi = new double[branchCount];
        this.prevPrevResPsi = new double[branchCount];
        this.prevDResDt = new double[branchCount];

        setTemperatures(statorTempC, rotorTempC);

        this.lastIa = ia0;
        this.lastIf = isSeriesOrUniversal() ? ia0 : (mode == DcMachineParameters.MODE_PM_DC ? 0.0 : if0);
        this.lastPhiEff = computePhiEff(this.lastIf, this.lastIa);
        this.lastPsiF = (mode == DcMachineParameters.MODE_PM_DC) ? 0.0 : computeFieldPsi(this.lastIf);
        this.lastEBemf = this.lastPhiEff * this.shaft.getOmegaM();
        this.lastVBrush = computeVBrush(this.lastIa);

        final double[] initRes = new double[branchCount];
        evaluateResidualPsi(this.lastIa, this.lastIf, initRes);
        System.arraycopy(initRes, 0, this.prevResPsi, 0, branchCount);
        System.arraycopy(initRes, 0, this.prevPrevResPsi, 0, branchCount);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getPhaseCount() {
        return 1;
    }

    @Override
    public int getBranchCount() {
        return branchCount;
    }

    @Override
    public double getBaseInductance() {
        return baseArmatureL;
    }

    /** Constant base field inductance [H] stamped into MNA (2-branch modes). */
    public double getFieldBaseInductance() {
        return baseFieldL;
    }

    @Override
    public double getStatorResistance() {
        return isSeriesOrUniversal() ? (raEffective + rfEffective) : raEffective;
    }

    @Override
    public double getBranchResistance(final int branchIndex) {
        if (branchIndex == 1) {
            return rfEffective;
        }
        return getStatorResistance();
    }

    @Override
    public void setTemperatures(final double statorTempC, final double rotorTempC) {
        // Armature sits on the rotor; field winding sits on the stator
        this.raEffective = Math.max(MIN_RES, raRef * (1.0 + alphaCu * (rotorTempC - tRef)));
        this.rfEffective = Math.max(MIN_RES, rfRef * (1.0 + alphaCu * (statorTempC - tRef)));
        this.kmEffective = (mode == DcMachineParameters.MODE_PM_DC)
                ? Math.max(0.0, kmOrKfRef * (1.0 + alphaPm * (statorTempC - tRef)))
                : kmOrKfRef;
    }

    @Override
    public double[] computeCompanionEmf(final double[] currents, final double dt, final double time) {
        final double ia = (currents != null && currents.length > 0) ? currents[0] : 0.0;
        final double iF = resolveFieldCurrent(ia, currents);

        final double eRot = computePhiEff(iF, ia) * shaft.getOmegaM();
        final double vBr = computeVBrush(ia);

        final double[] emf = new double[branchCount];
        if (dt <= 0.0) {
            emf[0] = eRot + vBr;
            return emf;
        }

        final double[] res = new double[branchCount];
        final double[] dResDt = new double[branchCount];
        evaluateResidualPsi(ia, iF, res);
        computeInductiveDerivatives(res, dt, dResDt);

        emf[0] = dResDt[0] + eRot + vBr;
        if (branchCount > 1) {
            emf[1] = dResDt[1];
        }
        return emf;
    }

    @Override
    public void commitStep(final double[] currents,
                           final double[] voltages,
                           final double dt,
                           final double time,
                           final double externalLoadSignal,
                           final double externalLockSignal) {
        final double ia = (currents != null && currents.length > 0) ? currents[0] : 0.0;
        final double iF = resolveFieldCurrent(ia, currents);
        final double va = (voltages != null && voltages.length > 0) ? voltages[0] : 0.0;
        final double vf = (branchCount > 1 && voltages != null && voltages.length > 1)
                ? voltages[1]
                : (isSeriesOrUniversal() ? va : 0.0);

        final double[] res = new double[branchCount];
        final double[] dResDt = new double[branchCount];
        evaluateResidualPsi(ia, iF, res);
        if (dt > 0.0) {
            computeInductiveDerivatives(res, dt, dResDt);
        }

        System.arraycopy(prevResPsi, 0, prevPrevResPsi, 0, branchCount);
        System.arraycopy(res, 0, prevResPsi, 0, branchCount);
        System.arraycopy(dResDt, 0, prevDResDt, 0, branchCount);
        hasPrevPrev = true;

        final double omegaM = shaft.getOmegaM();
        final double phiEff = computePhiEff(iF, ia);
        final double eRot = phiEff * omegaM;
        final double vBr = computeVBrush(ia);

        lastIa = ia;
        lastIf = iF;
        lastVa = va;
        lastVf = vf;
        lastPhiEff = phiEff;
        lastPsiF = (mode == DcMachineParameters.MODE_PM_DC) ? 0.0 : computeFieldPsi(iF);
        lastEBemf = eRot;
        lastVBrush = vBr;

        lastTe = phiEff * ia;
        lastPBrush = vBr * ia;
        final double pCuArm = raEffective * ia * ia;
        final double pCuFld = (mode == DcMachineParameters.MODE_PM_DC) ? 0.0 : rfEffective * iF * iF;
        lastPCu = pCuArm + pCuFld + lastPBrush;

        final double tCoreDrag;
        if (mode == DcMachineParameters.MODE_UNIVERSAL_AC && coreLossRc > 0.0) {
            // Physical parallel R_c is stamped across A1-A2 in NetlistBuilder
            lastPFe = (va * va) / coreLossRc;
            lastPElec = va * ia + lastPFe;
            lastPField = 0.0;
            tCoreDrag = 0.0;
        } else {
            lastPFe = coreLossRc > 0.0 ? (eRot * eRot) / coreLossRc : 0.0;
            if (mode == DcMachineParameters.MODE_SHUNT_DC) {
                lastPElec = va * ia + vf * iF;
                lastPField = vf * iF;
            } else if (mode == DcMachineParameters.MODE_SEPARATE) {
                lastPElec = va * ia;
                lastPField = vf * iF;
            } else {
                lastPElec = va * ia;
                lastPField = 0.0;
            }
            tCoreDrag = (lastPFe > 0.0 && Math.abs(omegaM) > MIN_CORE_LOSS_OMEGA)
                    ? lastPFe / omegaM : 0.0;
        }

        shaft.step(lastTe - tCoreDrag, time, dt, externalLoadSignal, externalLockSignal);
    }

    private void computeInductiveDerivatives(final double[] res, final double dt, final double[] out) {
        for (int k = 0; k < branchCount; k++) {
            out[k] = MachineParameterUtils.residualFluxDerivative(
                    res[k], prevResPsi[k], prevPrevResPsi[k], prevDResDt[k], dt, solverType, hasPrevPrev);
        }
    }

    private void evaluateResidualPsi(final double ia, final double iF, final double[] out) {
        if (isSeriesOrUniversal()) {
            out[0] = (la * ia + computeFieldPsi(ia)) - baseArmatureL * ia;
        } else {
            out[0] = (la - baseArmatureL) * ia;
            if (branchCount > 1) {
                out[1] = computeFieldPsi(iF) - baseFieldL * iF;
            }
        }
    }

    private double resolveFieldCurrent(final double ia, final double[] currents) {
        if (mode == DcMachineParameters.MODE_PM_DC) {
            return 0.0;
        }
        if (isSeriesOrUniversal()) {
            return ia;
        }
        return (currents != null && currents.length > 1) ? currents[1] : 0.0;
    }

    private boolean isSeriesOrUniversal() {
        return mode == DcMachineParameters.MODE_SERIES_DC
                || mode == DcMachineParameters.MODE_UNIVERSAL_AC;
    }

    private double normalizedSat(final double current) {
        final double u = current / iSat;
        return switch (satCurve) {
            case DcMachineParameters.SAT_FROELICH -> u / (1.0 + Math.abs(u));
            case DcMachineParameters.SAT_TANH -> Math.tanh(u);
            default -> u;
        };
    }

    private double computePhiEff(final double iF, final double ia) {
        final double phiRaw;
        if (mode == DcMachineParameters.MODE_PM_DC) {
            phiRaw = kmEffective;
        } else if (satCurve == DcMachineParameters.SAT_LINEAR) {
            phiRaw = kmEffective * iF;
        } else {
            phiRaw = kmEffective * iSat * normalizedSat(iF);
        }
        if (armatureReactionK <= 0.0) {
            return phiRaw;
        }
        final double arFactor = Math.max(MIN_ARMATURE_REACTION_FACTOR, 1.0 / (1.0 + armatureReactionK * Math.abs(ia)));
        return phiRaw * arFactor;
    }

    private double computeFieldPsi(final double iF) {
        if (satCurve == DcMachineParameters.SAT_LINEAR) {
            return lf * iF;
        }
        final double lLeak = fieldLeakageFrac * lf;
        final double lMag = (1.0 - fieldLeakageFrac) * lf;
        return lLeak * iF + lMag * iSat * normalizedSat(iF);
    }

    private double computeVBrush(final double ia) {
        if (vBrushMax <= 0.0) {
            return 0.0;
        }
        return vBrushMax * Math.tanh(ia / iBrushEps);
    }

    @Override
    public double getSignalValue(final String signalKey) {
        return switch (signalKey) {
            case "ia" -> lastIa;
            case "if" -> lastIf;
            case "va" -> lastVa;
            case "vf" -> lastVf;
            case "psi_f" -> lastPsiF;
            case "phi_eff" -> lastPhiEff;
            case "e_bemf" -> lastEBemf;
            case "v_brush" -> lastVBrush;
            case "omega_m" -> shaft.getOmegaM();
            case "n_rpm" -> shaft.getSpeedRpm();
            case "theta_m" -> shaft.getThetaM();
            case "Te" -> lastTe;
            case "Tload" -> shaft.getLastLoadTorque();
            case "P_elec" -> lastPElec;
            case "P_field" -> lastPField;
            case "P_mech" -> shaft.getLastMechanicalPower();
            case "P_cu" -> lastPCu;
            case "P_brush" -> lastPBrush;
            case "P_fe" -> lastPFe;
            default -> 0.0;
        };
    }

    public static String[] supportedSignalKeys() {
        return SIGNAL_KEYS.clone();
    }

    @Override
    public String[] getSupportedSignalKeys() {
        return supportedSignalKeys();
    }

    @Override
    public Object captureSnapshot() {
        return new Snapshot(
                prevResPsi.clone(), prevPrevResPsi.clone(), prevDResDt.clone(), hasPrevPrev,
                lastIa, lastIf, lastVa, lastVf, lastPsiF, lastPhiEff, lastEBemf, lastVBrush,
                lastTe, lastPElec, lastPField, lastPCu, lastPBrush, lastPFe,
                shaft.captureSnapshot());
    }

    @Override
    public void restoreSnapshot(final Object snapshot) {
        if (!(snapshot instanceof Snapshot s)) {
            return;
        }
        System.arraycopy(s.prevResPsi, 0, prevResPsi, 0, branchCount);
        System.arraycopy(s.prevPrevResPsi, 0, prevPrevResPsi, 0, branchCount);
        System.arraycopy(s.prevDResDt, 0, prevDResDt, 0, branchCount);
        hasPrevPrev = s.hasPrevPrev;
        lastIa = s.lastIa;
        lastIf = s.lastIf;
        lastVa = s.lastVa;
        lastVf = s.lastVf;
        lastPsiF = s.lastPsiF;
        lastPhiEff = s.lastPhiEff;
        lastEBemf = s.lastEBemf;
        lastVBrush = s.lastVBrush;
        lastTe = s.lastTe;
        lastPElec = s.lastPElec;
        lastPField = s.lastPField;
        lastPCu = s.lastPCu;
        lastPBrush = s.lastPBrush;
        lastPFe = s.lastPFe;
        shaft.restoreSnapshot(s.shaftSnapshot);
    }

    /** Excitation mode code (see {@link DcMachineParameters}). */
    public int getMode() {
        return mode;
    }

    /** Effective air-gap flux linkage {@code Phi_eff} [Wb] from the last committed step. */
    public double getLastPhiEff() {
        return lastPhiEff;
    }
}
