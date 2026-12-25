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
 * MNA-coupled 5-winding wound-rotor / electrically excited synchronous machine (EESM)
 * covering both <strong>salient-pole</strong> ({@code LK_MOTOR_SMSALIENT}, type 16)
 * and <strong>round-rotor</strong> ({@code LK_MOTOR_SMROUND}, type 17) topologies.
 *
 * <h3>Flux-Linkage Equations (Amplitude-Invariant Park Frame)</h3>
 * <pre>
 *   psi_d  = L_d * i_d + M_f * i_f + M_kd * i_kd
 *   psi_q  = L_q * i_q + M_kq * i_kq
 *   psi_f  = L_f * i_f + (3/2) * M_f * i_d + M_fkd * i_kd
 *   psi_kd = L_kd * i_kd + (3/2) * M_kd * i_d + M_fkd * i_f
 *   psi_kq = L_kq * i_kq + (3/2) * M_kq * i_q
 * </pre>
 * <p>Electromagnetic torque: {@code T_e = (3/2) * p * (psi_d * i_q - psi_q * i_d)}.</p>
 *
 * <p>Branches {@code 0..2} are the stator phases ({@code a, b, c}) and branch {@code 3}
 * is the external rotor field winding ({@code F+, F-}). Optional damper windings
 * ({@code kd, kq}) are integrated implicitly inside each step for unconditional stability.
 * Exact companion stencils are provided for {@link SolverType#SOLVER_BE},
 * {@link SolverType#SOLVER_TRZ}, and {@link SolverType#SOLVER_GS}.</p>
 */
public final class WoundRotorSmMachineModel implements ElectricalMachineModel {

    private static final double THREE_HALVES = 1.5;
    private static final double TWO_PI_OVER_3 = 2.0 * Math.PI / 3.0;
    private static final double MAX_COUPLING_FACTOR = 0.98;
    private static final double BASE_L_MARGIN = 1.05;
    private static final double MIN_CORE_LOSS_OMEGA = 1.0e-3;
    private static final double MIN_IND = 1.0e-9;

    /** Supported telemetry signal keys exposed via {@link #getSignalValue(String)}. */
    private static final String[] SIGNAL_KEYS = {
            "ia", "ib", "ic", "if", "id", "iq", "ikd", "ikq",
            "psi_d", "psi_q", "psi_f",
            "omega_m", "n_rpm", "theta_m", "theta_e",
            "Te", "Tload", "P_elec", "Q_elec", "P_field", "P_mech", "P_cu", "P_fe"
    };

    /** Immutable rollback snapshot for adaptive timestep rejection. */
    private record Snapshot(
            double[] prevBranchI,
            double[] prevResPsi,
            double[] prevPrevResPsi,
            double[] prevEmf,
            boolean hasPrevPrev,
            double prevPsiKd,
            double prevPsiKq,
            double lastIkd,
            double lastIkq,
            double lastId,
            double lastIq,
            double lastPsiD,
            double lastPsiQ,
            double lastPsiF,
            double lastTe,
            double lastPElec,
            double lastQElec,
            double lastPField,
            double lastPCu,
            double lastPFe,
            double[] branchCurrents,
            MechanicalShaftRuntime.Snapshot shaftSnapshot
    ) {
    }

    private final String name;
    private final boolean roundRotor;
    private final double rsRef;
    private final double ld;
    private final double lq;
    private final double l0;
    private final double rfRef;
    private final double lf;
    private final double mf;
    private final double rkd;
    private final double lkd;
    private final double mkd;
    private final double rkq;
    private final double lkq;
    private final double mkq;
    private final double mfkd;
    private final int polePairs;
    private final MechanicalShaftRuntime shaft;
    private final double coreLossRc;
    private final double alphaCu;
    private final double alphaF;
    private final double tRef;
    private final double baseStatorL;
    private final double baseFieldL;
    private final SolverType solverType;

    private double rsEffective;
    private double rfEffective;

    private final double[] prevBranchI = new double[4];
    private final double[] prevResPsi = new double[4];
    private final double[] prevPrevResPsi = new double[4];
    private final double[] prevEmf = new double[4];
    private final double[] branchCurrents = new double[4];
    private boolean hasPrevPrev;

    private double prevPsiKd;
    private double prevPsiKq;
    private double lastIkd;
    private double lastIkq;
    private double lastId;
    private double lastIq;
    private double lastPsiD;
    private double lastPsiQ;
    private double lastPsiF;
    private double lastTe;
    private double lastPElec;
    private double lastQElec;
    private double lastPField;
    private double lastPCu;
    private double lastPFe;

    public WoundRotorSmMachineModel(final String name,
                                    final boolean roundRotor,
                                    final double rsRef,
                                    final double ld,
                                    final double lq,
                                    final double rfRef,
                                    final double lf,
                                    final double mf,
                                    final double rkd,
                                    final double lkd,
                                    final double mkd,
                                    final double rkq,
                                    final double lkq,
                                    final double mkq,
                                    final double mfkd,
                                    final int polePairs,
                                    final MechanicalShaftRuntime shaft,
                                    final double coreLossRc,
                                    final double alphaCu,
                                    final double alphaF,
                                    final double tRef,
                                    final double statorTempC,
                                    final double rotorTempC,
                                    final double[] initialCurrents,
                                    final SolverType solverType) {
        this.name = name != null ? name : "SM";
        this.roundRotor = roundRotor;
        this.rsRef = Math.max(1e-6, rsRef);
        this.ld = Math.max(MIN_IND, ld);
        this.lq = roundRotor ? this.ld : Math.max(MIN_IND, lq);
        this.l0 = Math.min(this.ld, this.lq);
        this.rfRef = Math.max(1e-6, rfRef);
        this.lf = Math.max(MIN_IND, lf);
        // Clamp Mf so (3/2) * Mf^2 <= k_max^2 * Ld * Lf (guaranteed positive definite)
        final double mfMax = MAX_COUPLING_FACTOR * Math.sqrt((2.0 / 3.0) * this.ld * this.lf);
        this.mf = Math.max(0.0, Math.min(mf, mfMax));

        this.rkd = Math.max(0.0, rkd);
        this.lkd = Math.max(0.0, lkd);
        final boolean hasKd = this.rkd > 0.0 && this.lkd > 0.0;
        final double mkdMax = hasKd ? MAX_COUPLING_FACTOR * Math.sqrt((2.0 / 3.0) * this.ld * this.lkd) : 0.0;
        this.mkd = hasKd ? Math.max(0.0, Math.min(mkd, mkdMax)) : 0.0;
        final double mfkdMax = hasKd ? MAX_COUPLING_FACTOR * Math.sqrt(this.lf * this.lkd) : 0.0;
        this.mfkd = hasKd ? Math.max(0.0, Math.min(mfkd, mfkdMax)) : 0.0;

        this.rkq = Math.max(0.0, rkq);
        this.lkq = Math.max(0.0, lkq);
        final boolean hasKq = this.rkq > 0.0 && this.lkq > 0.0;
        final double mkqMax = hasKq ? MAX_COUPLING_FACTOR * Math.sqrt((2.0 / 3.0) * this.lq * this.lkq) : 0.0;
        this.mkq = hasKq ? Math.max(0.0, Math.min(mkq, mkqMax)) : 0.0;

        this.polePairs = Math.max(1, polePairs);
        this.shaft = shaft;
        this.coreLossRc = coreLossRc > 0.0 ? coreLossRc : 0.0;
        this.alphaCu = alphaCu;
        this.alphaF = alphaF;
        this.tRef = tRef;
        this.baseStatorL = BASE_L_MARGIN * Math.max(this.ld, this.lq);
        this.baseFieldL = BASE_L_MARGIN * this.lf;
        this.solverType = solverType != null ? solverType : SolverType.SOLVER_BE;

        setTemperatures(statorTempC, rotorTempC);

        if (initialCurrents != null) {
            final int n = Math.min(4, initialCurrents.length);
            for (int k = 0; k < n; k++) {
                this.prevBranchI[k] = initialCurrents[k];
                this.branchCurrents[k] = initialCurrents[k];
            }
        }
        final double thetaE0 = this.shaft.getThetaE();
        final double[] dq0 = abcToDq(prevBranchI, thetaE0);
        this.lastId = dq0[0];
        this.lastIq = dq0[1];
        this.lastPsiD = this.ld * dq0[0] + this.mf * prevBranchI[3];
        this.lastPsiQ = this.lq * dq0[1];
        this.lastPsiF = this.lf * prevBranchI[3] + THREE_HALVES * this.mf * dq0[0];
        this.prevPsiKd = hasKd ? (THREE_HALVES * this.mkd * dq0[0] + this.mfkd * prevBranchI[3]) : 0.0;
        this.prevPsiKq = hasKq ? (THREE_HALVES * this.mkq * dq0[1]) : 0.0;
        evaluateResidualPsi(prevBranchI, thetaE0, 0.0, prevResPsi);
        System.arraycopy(prevResPsi, 0, prevPrevResPsi, 0, 4);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getPhaseCount() {
        return 3;
    }

    @Override
    public int getBranchCount() {
        return 4;
    }

    @Override
    public double getBaseInductance() {
        return baseStatorL;
    }

    /** Constant base rotor field inductance [H] stamped into MNA. */
    public double getFieldBaseInductance() {
        return baseFieldL;
    }

    @Override
    public double getStatorResistance() {
        return rsEffective;
    }

    @Override
    public double getBranchResistance(final int branchIndex) {
        return branchIndex == 3 ? rfEffective : rsEffective;
    }

    @Override
    public void setTemperatures(final double statorTempC, final double rotorTempC) {
        this.rsEffective = Math.max(1e-6, rsRef * (1.0 + alphaCu * (statorTempC - tRef)));
        this.rfEffective = Math.max(1e-6, rfRef * (1.0 + alphaF * (rotorTempC - tRef)));
    }

    @Override
    public double[] computeCompanionEmf(final double[] currents, final double dt, final double time) {
        final double thetaE = shaft.getThetaE();
        final double omegaE = shaft.getOmegaE();
        final double[] res = new double[4];
        final double[] iCurr = normalize4(currents);
        evaluateResidualPsi(iCurr, thetaE, dt, res);

        final double[] emf = new double[4];
        if (dt <= 0.0) {
            // Seed rotational field back-EMF at t = 0
            final double ifVal = iCurr[3];
            final double[] dqEmf = {-omegaE * lastIq * (lq - baseStatorL), omegaE * (mf * ifVal + lastId * (ld - baseStatorL))};
            final double[] abc = dqToAbc(dqEmf[0], dqEmf[1], 0.0, thetaE);
            emf[0] = abc[0];
            emf[1] = abc[1];
            emf[2] = abc[2];
            emf[3] = 0.0;
            return emf;
        }

        for (int k = 0; k < 4; k++) {
            emf[k] = MachineParameterUtils.residualFluxDerivative(
                    res[k], prevResPsi[k], prevPrevResPsi[k], prevEmf[k], dt, solverType, hasPrevPrev);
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
        final double[] iCurr = normalize4(currents);
        final double[] vCurr = normalize4(voltages);
        System.arraycopy(iCurr, 0, branchCurrents, 0, 4);

        final double thetaE = shaft.getThetaE();
        final double omegaM = shaft.getOmegaM();
        final double omegaE = shaft.getOmegaE();
        final double[] dq = abcToDq(iCurr, thetaE);
        final double id = dq[0];
        final double iq = dq[1];
        final double iF = iCurr[3];

        final double ikd = computeImplicitIkd(id, iF, dt);
        final double ikq = computeImplicitIkq(iq, dt);
        final double psiKd = lkd * ikd + THREE_HALVES * mkd * id + mfkd * iF;
        final double psiKq = lkq * ikq + THREE_HALVES * mkq * iq;

        final double psiD = ld * id + mf * iF + mkd * ikd;
        final double psiQ = lq * iq + mkq * ikq;
        final double psiF = lf * iF + THREE_HALVES * mf * id + mfkd * ikd;

        final double[] nextRes = new double[4];
        evaluateResidualPsi(iCurr, thetaE, dt, nextRes);
        final double[] emfNow = computeCompanionEmf(iCurr, dt, time);

        System.arraycopy(prevResPsi, 0, prevPrevResPsi, 0, 4);
        System.arraycopy(nextRes, 0, prevResPsi, 0, 4);
        System.arraycopy(emfNow, 0, prevEmf, 0, 4);
        System.arraycopy(iCurr, 0, prevBranchI, 0, 4);
        hasPrevPrev = true;

        prevPsiKd = psiKd;
        prevPsiKq = psiKq;
        lastIkd = ikd;
        lastIkq = ikq;
        lastId = id;
        lastIq = iq;
        lastPsiD = psiD;
        lastPsiQ = psiQ;
        lastPsiF = psiF;

        lastTe = THREE_HALVES * polePairs * (psiD * iq - psiQ * id);
        lastPElec = vCurr[0] * iCurr[0] + vCurr[1] * iCurr[1] + vCurr[2] * iCurr[2];
        lastPField = vCurr[3] * iF;
        final double[] vDq = abcToDq(vCurr, thetaE);
        // Inductive-positive / capacitive-negative reactive power convention
        lastQElec = THREE_HALVES * (vDq[1] * id - vDq[0] * iq);
        lastPCu = rsEffective * (iCurr[0] * iCurr[0] + iCurr[1] * iCurr[1] + iCurr[2] * iCurr[2])
                + rfEffective * iF * iF
                + rkd * ikd * ikd
                + rkq * ikq * ikq;
        lastPFe = coreLossRc > 0.0
                ? THREE_HALVES * (omegaE * omegaE * (psiD * psiD + psiQ * psiQ)) / coreLossRc
                : 0.0;

        final double tCoreDrag = (lastPFe > 0.0 && Math.abs(omegaM) > MIN_CORE_LOSS_OMEGA)
                ? lastPFe / omegaM : 0.0;
        shaft.step(lastTe - tCoreDrag, time, dt, externalLoadSignal, externalLockSignal);
    }

    private void evaluateResidualPsi(final double[] iCurr,
                                     final double thetaE,
                                     final double dt,
                                     final double[] out) {
        final double[] dq0 = abcToDq0(iCurr, thetaE);
        final double id = dq0[0];
        final double iq = dq0[1];
        final double i0 = dq0[2];
        final double iF = iCurr[3];

        final double ikd = computeImplicitIkd(id, iF, dt);
        final double ikq = computeImplicitIkq(iq, dt);

        final double psiD = ld * id + mf * iF + mkd * ikd;
        final double psiQ = lq * iq + mkq * ikq;
        final double psi0 = l0 * i0;

        final double[] resAbc = dqToAbc(psiD - baseStatorL * id,
                psiQ - baseStatorL * iq,
                psi0 - baseStatorL * i0,
                thetaE);
        out[0] = resAbc[0];
        out[1] = resAbc[1];
        out[2] = resAbc[2];
        out[3] = (lf - baseFieldL) * iF + THREE_HALVES * mf * id + mfkd * ikd;
    }

    private double computeImplicitIkd(final double id, final double iF, final double dt) {
        if (rkd <= 0.0 || lkd <= 0.0) {
            return 0.0;
        }
        return (prevPsiKd - THREE_HALVES * mkd * id - mfkd * iF) / (lkd + rkd * Math.max(0.0, dt));
    }

    private double computeImplicitIkq(final double iq, final double dt) {
        if (rkq <= 0.0 || lkq <= 0.0) {
            return 0.0;
        }
        return (prevPsiKq - THREE_HALVES * mkq * iq) / (lkq + rkq * Math.max(0.0, dt));
    }

    @Override
    public double getSignalValue(final String signalKey) {
        return switch (signalKey) {
            case "ia" -> branchCurrents[0];
            case "ib" -> branchCurrents[1];
            case "ic" -> branchCurrents[2];
            case "if" -> branchCurrents[3];
            case "id" -> lastId;
            case "iq" -> lastIq;
            case "ikd" -> lastIkd;
            case "ikq" -> lastIkq;
            case "psi_d" -> lastPsiD;
            case "psi_q" -> lastPsiQ;
            case "psi_f" -> lastPsiF;
            case "omega_m" -> shaft.getOmegaM();
            case "n_rpm" -> shaft.getSpeedRpm();
            case "theta_m" -> shaft.getThetaM();
            case "theta_e" -> shaft.getThetaE();
            case "Te" -> lastTe;
            case "Tload" -> shaft.getLastLoadTorque();
            case "P_elec" -> lastPElec;
            case "Q_elec" -> lastQElec;
            case "P_field" -> lastPField;
            case "P_mech" -> shaft.getLastMechanicalPower();
            case "P_cu" -> lastPCu;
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
                prevBranchI.clone(), prevResPsi.clone(), prevPrevResPsi.clone(), prevEmf.clone(),
                hasPrevPrev, prevPsiKd, prevPsiKq, lastIkd, lastIkq,
                lastId, lastIq, lastPsiD, lastPsiQ, lastPsiF,
                lastTe, lastPElec, lastQElec, lastPField, lastPCu, lastPFe,
                branchCurrents.clone(), shaft.captureSnapshot());
    }

    @Override
    public void restoreSnapshot(final Object snapshot) {
        if (!(snapshot instanceof Snapshot s)) {
            return;
        }
        System.arraycopy(s.prevBranchI, 0, prevBranchI, 0, 4);
        System.arraycopy(s.prevResPsi, 0, prevResPsi, 0, 4);
        System.arraycopy(s.prevPrevResPsi, 0, prevPrevResPsi, 0, 4);
        System.arraycopy(s.prevEmf, 0, prevEmf, 0, 4);
        System.arraycopy(s.branchCurrents, 0, branchCurrents, 0, 4);
        hasPrevPrev = s.hasPrevPrev;
        prevPsiKd = s.prevPsiKd;
        prevPsiKq = s.prevPsiKq;
        lastIkd = s.lastIkd;
        lastIkq = s.lastIkq;
        lastId = s.lastId;
        lastIq = s.lastIq;
        lastPsiD = s.lastPsiD;
        lastPsiQ = s.lastPsiQ;
        lastPsiF = s.lastPsiF;
        lastTe = s.lastTe;
        lastPElec = s.lastPElec;
        lastQElec = s.lastQElec;
        lastPField = s.lastPField;
        lastPCu = s.lastPCu;
        lastPFe = s.lastPFe;
        shaft.restoreSnapshot(s.shaftSnapshot);
    }

    /** True when constructed as a round-rotor synchronous machine ({@code L_d == L_q}). */
    public boolean isRoundRotor() {
        return roundRotor;
    }

    private static double[] normalize4(final double[] arr) {
        final double[] out = new double[4];
        if (arr != null) {
            System.arraycopy(arr, 0, out, 0, Math.min(4, arr.length));
        }
        return out;
    }

    private static double[] abcToDq(final double[] x, final double thetaE) {
        final double ct = Math.cos(thetaE);
        final double st = Math.sin(thetaE);
        final double ctp = Math.cos(thetaE - TWO_PI_OVER_3);
        final double stp = Math.sin(thetaE - TWO_PI_OVER_3);
        final double ctn = Math.cos(thetaE + TWO_PI_OVER_3);
        final double stn = Math.sin(thetaE + TWO_PI_OVER_3);
        final double d = (2.0 / 3.0) * (x[0] * ct + x[1] * ctp + x[2] * ctn);
        final double q = (-2.0 / 3.0) * (x[0] * st + x[1] * stp + x[2] * stn);
        return new double[]{d, q};
    }

    private static double[] abcToDq0(final double[] x, final double thetaE) {
        final double[] dq = abcToDq(x, thetaE);
        return new double[]{dq[0], dq[1], (x[0] + x[1] + x[2]) / 3.0};
    }

    private static double[] dqToAbc(final double d, final double q, final double zero, final double thetaE) {
        final double a = d * Math.cos(thetaE) - q * Math.sin(thetaE) + zero;
        final double b = d * Math.cos(thetaE - TWO_PI_OVER_3) - q * Math.sin(thetaE - TWO_PI_OVER_3) + zero;
        final double c = d * Math.cos(thetaE + TWO_PI_OVER_3) - q * Math.sin(thetaE + TWO_PI_OVER_3) + zero;
        return new double[]{a, b, c};
    }
}
