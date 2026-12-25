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
 * MNA-coupled 3-phase asynchronous / induction machine model covering
 * <strong>cage</strong> ({@code LK_MOTOR_IMA}, type 18),
 * <strong>generic / double-cage deep-bar</strong> ({@code LK_MOTOR_IMC}, type 20), and
 * <strong>main-flux saturable</strong> ({@code LK_MOTOR_IMSAT}, type 21) topologies.
 *
 * <h3>Stationary {@code alpha-beta} Flux-Linkage Formulation</h3>
 * <p>Rotor cage dynamics are integrated implicitly in the stationary reference frame to
 * eliminate numerical differentiation and handle zero-speed startup cleanly:</p>
 * <pre>
 *   d(psi_r1)/dt = j * omega_e * psi_r1 - R_r1 * i_r1
 *   d(psi_r2)/dt = j * omega_e * psi_r2 - R_r2 * i_r2   (optional deep-bar cage)
 *   psi_m        = L_m(|psi_m|) * (i_s + i_r1 + i_r2)
 *   psi_s        = L_ls * i_s + psi_m
 *   T_e          = (3/2) * p * (psi_sa * i_sb - psi_sb * i_sa)
 * </pre>
 * <p>Main-flux saturation uses a smooth monotonic decay from {@code L_m0} toward
 * {@code L_m,sat}: {@code L_m(|psi_m|) = L_m,sat + (L_m0 - L_m,sat) / (1 + (|psi_m|/psi_sat)^4)}.
 * Exact companion stencils are provided for {@link SolverType#SOLVER_BE},
 * {@link SolverType#SOLVER_TRZ}, and {@link SolverType#SOLVER_GS}.</p>
 */
public final class InductionMachineModel implements ElectricalMachineModel {

    private static final double THREE_HALVES = 1.5;
    private static final double TWO_THIRDS = 2.0 / 3.0;
    private static final double SQRT_3 = Math.sqrt(3.0);
    private static final double INV_SQRT_3 = 1.0 / SQRT_3;
    private static final double HALF_SQRT_3 = 0.5 * SQRT_3;
    private static final double BASE_L_MARGIN = 1.10;
    private static final double MIN_RES = 1.0e-6;
    private static final double MIN_IND = 1.0e-9;
    private static final double MIN_CORE_LOSS_OMEGA = 1.0e-3;
    private static final double MIN_SLIP_FLUX = 1.0e-5;
    private static final double MIN_SLIP_OMEGA = 1.0;
    private static final double MAX_ABS_SLIP = 5.0;
    private static final int MAX_SAT_ITERS = 4;
    private static final double SAT_REL_TOL = 1.0e-6;
    private static final double MIN_DET = 1.0e-24;

    /** Supported telemetry signal keys exposed via {@link #getSignalValue(String)}. */
    private static final String[] SIGNAL_KEYS = {
            "ia", "ib", "ic", "ialpha", "ibeta", "ir_alpha", "ir_beta",
            "psi_sa", "psi_sb", "psi_ra", "psi_rb", "psi_m", "Lm_eff", "slip",
            "omega_m", "n_rpm", "theta_m", "theta_e",
            "Te", "Tload", "P_elec", "Q_elec", "P_mech", "P_cu", "P_cu_r", "P_fe"
    };

    /** Reusable scratch result for implicit rotor-flux step evaluation. */
    private static final class RotorStepResult {
        double psiR1A;
        double psiR1B;
        double psiR2A;
        double psiR2B;
        double psiMA;
        double psiMB;
        double iR1A;
        double iR1B;
        double iR2A;
        double iR2B;
        double lmEff;
    }

    /** Immutable rollback snapshot for adaptive timestep rejection. */
    private record Snapshot(
            double prevIsA,
            double prevIsB,
            double prevOmegaE,
            double prevPsiR1A,
            double prevPsiR1B,
            double prevPsiR2A,
            double prevPsiR2B,
            double[] prevResPsi,
            double[] prevPrevResPsi,
            double[] prevEmf,
            boolean hasPrevPrev,
            double lastIsA,
            double lastIsB,
            double lastIrA,
            double lastIrB,
            double lastPsiSA,
            double lastPsiSB,
            double lastPsiRA,
            double lastPsiRB,
            double lastPsiMMag,
            double lastLmEff,
            double lastSlip,
            double lastTe,
            double lastPElec,
            double lastQElec,
            double lastPCu,
            double lastPCuR,
            double lastPFe,
            double[] branchCurrents,
            MechanicalShaftRuntime.Snapshot shaftSnapshot
    ) {
    }

    private final String name;
    private final double rsRef;
    private final double lls;
    private final double lm0;
    private final double rr1Ref;
    private final double llr1;
    private final double rr2Ref;
    private final double llr2;
    private final boolean doubleCage;
    private final boolean saturationEnabled;
    private final double psiSat;
    private final double lmSat;
    private final int polePairs;
    private final MechanicalShaftRuntime shaft;
    private final double coreLossRc;
    private final double alphaCu;
    private final double alphaRotor;
    private final double tRef;
    private final double baseStatorL;
    private final SolverType solverType;
    private final double thetaWeight;

    private double rsEffective;
    private double rr1Effective;
    private double rr2Effective;

    private double prevIsA;
    private double prevIsB;
    private double prevOmegaE;
    private double prevPsiR1A;
    private double prevPsiR1B;
    private double prevPsiR2A;
    private double prevPsiR2B;
    private final double[] prevResPsi = new double[3];
    private final double[] prevPrevResPsi = new double[3];
    private final double[] prevEmf = new double[3];
    private final double[] branchCurrents = new double[3];
    private boolean hasPrevPrev;

    private double lastIsA;
    private double lastIsB;
    private double lastIrA;
    private double lastIrB;
    private double lastPsiSA;
    private double lastPsiSB;
    private double lastPsiRA;
    private double lastPsiRB;
    private double lastPsiMMag;
    private double lastLmEff;
    private double lastSlip;
    private double lastTe;
    private double lastPElec;
    private double lastQElec;
    private double lastPCu;
    private double lastPCuR;
    private double lastPFe;

    public InductionMachineModel(final String name,
                                 final double rsRef,
                                 final double lls,
                                 final double lm0,
                                 final double rr1Ref,
                                 final double llr1,
                                 final double rr2Ref,
                                 final double llr2,
                                 final boolean saturationEnabled,
                                 final double psiSat,
                                 final double lmSat,
                                 final int polePairs,
                                 final MechanicalShaftRuntime shaft,
                                 final double coreLossRc,
                                 final double alphaCu,
                                 final double alphaRotor,
                                 final double tRef,
                                 final double statorTempC,
                                 final double rotorTempC,
                                 final double[] initialCurrents,
                                 final SolverType solverType) {
        this.name = name != null ? name : "IM";
        this.rsRef = Math.max(MIN_RES, rsRef);
        this.lls = Math.max(MIN_IND, lls);
        this.lm0 = Math.max(MIN_IND, lm0);
        this.rr1Ref = Math.max(MIN_RES, rr1Ref);
        this.llr1 = Math.max(MIN_IND, llr1);
        this.doubleCage = rr2Ref > 0.0 && llr2 > 0.0;
        this.rr2Ref = this.doubleCage ? Math.max(MIN_RES, rr2Ref) : 0.0;
        this.llr2 = this.doubleCage ? Math.max(MIN_IND, llr2) : 0.0;
        this.saturationEnabled = saturationEnabled;
        this.psiSat = Math.max(MIN_IND, psiSat);
        this.lmSat = (lmSat > 0.0 && lmSat < this.lm0) ? lmSat : 0.30 * this.lm0;
        this.polePairs = Math.max(1, polePairs);
        this.shaft = shaft;
        this.coreLossRc = coreLossRc > 0.0 ? coreLossRc : 0.0;
        this.alphaCu = alphaCu;
        this.alphaRotor = alphaRotor;
        this.tRef = tRef;
        this.solverType = solverType != null ? solverType : SolverType.SOLVER_BE;
        this.thetaWeight = (this.solverType == SolverType.SOLVER_BE) ? 1.0 : 0.5;
        this.baseStatorL = BASE_L_MARGIN * (this.lls + (this.lm0 * this.llr1) / (this.lm0 + this.llr1));

        setTemperatures(statorTempC, rotorTempC);
        this.lastLmEff = this.lm0;
        this.prevOmegaE = this.shaft.getOmegaE();

        if (initialCurrents != null) {
            final int n = Math.min(3, initialCurrents.length);
            for (int k = 0; k < n; k++) {
                this.branchCurrents[k] = initialCurrents[k];
            }
        }
        final double ia = this.branchCurrents[0];
        final double ib = this.branchCurrents[1];
        final double ic = this.branchCurrents[2];
        this.prevIsA = TWO_THIRDS * (ia - 0.5 * ib - 0.5 * ic);
        this.prevIsB = INV_SQRT_3 * (ib - ic);
        final double i0 = (ia + ib + ic) / 3.0;
        this.lastIsA = this.prevIsA;
        this.lastIsB = this.prevIsB;

        // Initialize rotor flux in steady-state equilibrium with initial stator current (zero rotor current)
        this.prevPsiR1A = this.lm0 * this.prevIsA;
        this.prevPsiR1B = this.lm0 * this.prevIsB;
        this.prevPsiR2A = this.doubleCage ? this.prevPsiR1A : 0.0;
        this.prevPsiR2B = this.doubleCage ? this.prevPsiR1B : 0.0;
        this.lastPsiRA = this.prevPsiR1A;
        this.lastPsiRB = this.prevPsiR1B;
        this.lastPsiSA = (this.lls + this.lm0) * this.prevIsA;
        this.lastPsiSB = (this.lls + this.lm0) * this.prevIsB;
        this.lastPsiMMag = Math.hypot(this.prevPsiR1A, this.prevPsiR1B);

        final double resA = this.lastPsiSA - this.baseStatorL * this.prevIsA;
        final double resB = this.lastPsiSB - this.baseStatorL * this.prevIsB;
        final double res0 = (this.lls - this.baseStatorL) * i0;
        invClarke(resA, resB, res0, this.prevResPsi);
        System.arraycopy(this.prevResPsi, 0, this.prevPrevResPsi, 0, 3);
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
    public double getBaseInductance() {
        return baseStatorL;
    }

    @Override
    public double getStatorResistance() {
        return rsEffective;
    }

    @Override
    public void setTemperatures(final double statorTempC, final double rotorTempC) {
        this.rsEffective = Math.max(MIN_RES, rsRef * (1.0 + alphaCu * (statorTempC - tRef)));
        final double rotorScale = 1.0 + alphaRotor * (rotorTempC - tRef);
        this.rr1Effective = Math.max(MIN_RES, rr1Ref * rotorScale);
        this.rr2Effective = this.doubleCage ? Math.max(MIN_RES, rr2Ref * rotorScale) : 0.0;
    }

    @Override
    public double[] computeCompanionEmf(final double[] currents, final double dt, final double time) {
        final double[] emf = new double[3];
        if (dt <= 0.0) {
            return emf;
        }
        final double ia = currents != null && currents.length > 0 ? currents[0] : 0.0;
        final double ib = currents != null && currents.length > 1 ? currents[1] : 0.0;
        final double ic = currents != null && currents.length > 2 ? currents[2] : 0.0;
        final double isA = TWO_THIRDS * (ia - 0.5 * ib - 0.5 * ic);
        final double isB = INV_SQRT_3 * (ib - ic);
        final double i0 = (ia + ib + ic) / 3.0;

        final RotorStepResult step = new RotorStepResult();
        evaluateRotorStep(isA, isB, shaft.getOmegaE(), dt, step);

        final double psiSA = lls * isA + step.psiMA;
        final double psiSB = lls * isB + step.psiMB;
        final double[] res = new double[3];
        invClarke(psiSA - baseStatorL * isA,
                psiSB - baseStatorL * isB,
                (lls - baseStatorL) * i0,
                res);

        for (int k = 0; k < 3; k++) {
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
        final double ia = currents != null && currents.length > 0 ? currents[0] : 0.0;
        final double ib = currents != null && currents.length > 1 ? currents[1] : 0.0;
        final double ic = currents != null && currents.length > 2 ? currents[2] : 0.0;
        final double va = voltages != null && voltages.length > 0 ? voltages[0] : 0.0;
        final double vb = voltages != null && voltages.length > 1 ? voltages[1] : 0.0;
        final double vc = voltages != null && voltages.length > 2 ? voltages[2] : 0.0;

        branchCurrents[0] = ia;
        branchCurrents[1] = ib;
        branchCurrents[2] = ic;

        final double isA = TWO_THIRDS * (ia - 0.5 * ib - 0.5 * ic);
        final double isB = INV_SQRT_3 * (ib - ic);
        final double i0 = (ia + ib + ic) / 3.0;
        final double vsA = TWO_THIRDS * (va - 0.5 * vb - 0.5 * vc);
        final double vsB = INV_SQRT_3 * (vb - vc);

        final double omegaE = shaft.getOmegaE();
        final double omegaM = shaft.getOmegaM();

        final RotorStepResult step = new RotorStepResult();
        evaluateRotorStep(isA, isB, omegaE, dt, step);

        final double psiSA = lls * isA + step.psiMA;
        final double psiSB = lls * isB + step.psiMB;
        final double[] nextRes = new double[3];
        invClarke(psiSA - baseStatorL * isA,
                psiSB - baseStatorL * isB,
                (lls - baseStatorL) * i0,
                nextRes);
        final double[] emfNow = computeCompanionEmf(branchCurrents, dt, time);

        System.arraycopy(prevResPsi, 0, prevPrevResPsi, 0, 3);
        System.arraycopy(nextRes, 0, prevResPsi, 0, 3);
        System.arraycopy(emfNow, 0, prevEmf, 0, 3);
        hasPrevPrev = true;

        prevIsA = isA;
        prevIsB = isB;
        prevOmegaE = omegaE;
        prevPsiR1A = step.psiR1A;
        prevPsiR1B = step.psiR1B;
        prevPsiR2A = step.psiR2A;
        prevPsiR2B = step.psiR2B;

        lastIsA = isA;
        lastIsB = isB;
        lastIrA = step.iR1A + step.iR2A;
        lastIrB = step.iR1B + step.iR2B;
        lastPsiSA = psiSA;
        lastPsiSB = psiSB;
        lastPsiRA = step.psiR1A;
        lastPsiRB = step.psiR1B;
        lastPsiMMag = Math.hypot(step.psiMA, step.psiMB);
        lastLmEff = step.lmEff;

        // Instantaneous stator flux speed and slip
        final double psiSMagSq = psiSA * psiSA + psiSB * psiSB;
        final double dPsiSA = vsA - rsEffective * isA;
        final double dPsiSB = vsB - rsEffective * isB;
        double omegaS = 0.0;
        if (psiSMagSq > MIN_SLIP_FLUX * MIN_SLIP_FLUX) {
            omegaS = (psiSA * dPsiSB - psiSB * dPsiSA) / psiSMagSq;
            if (Math.abs(omegaS) > MIN_SLIP_OMEGA) {
                final double rawSlip = (omegaS - omegaE) / omegaS;
                lastSlip = Math.max(-MAX_ABS_SLIP, Math.min(MAX_ABS_SLIP, rawSlip));
            } else {
                lastSlip = 0.0;
            }
        } else {
            lastSlip = 0.0;
        }

        lastTe = THREE_HALVES * polePairs * (psiSA * isB - psiSB * isA);
        lastPElec = va * ia + vb * ib + vc * ic;
        // Inductive-positive / capacitive-negative reactive power convention
        lastQElec = THREE_HALVES * (vsB * isA - vsA * isB);

        final double pCuStator = rsEffective * (ia * ia + ib * ib + ic * ic);
        final double iR1Sq = step.iR1A * step.iR1A + step.iR1B * step.iR1B;
        final double iR2Sq = step.iR2A * step.iR2A + step.iR2B * step.iR2B;
        lastPCuR = THREE_HALVES * (rr1Effective * iR1Sq + rr2Effective * iR2Sq);
        lastPCu = pCuStator + lastPCuR;
        lastPFe = coreLossRc > 0.0
                ? THREE_HALVES * (omegaS * omegaS * lastPsiMMag * lastPsiMMag) / coreLossRc
                : 0.0;

        final double tCoreDrag = (lastPFe > 0.0 && Math.abs(omegaM) > MIN_CORE_LOSS_OMEGA)
                ? lastPFe / omegaM : 0.0;
        shaft.step(lastTe - tCoreDrag, time, dt, externalLoadSignal, externalLockSignal);
    }

    /**
     * Evaluates the implicit theta-method rotor flux update without mutating model state.
     * When main-flux saturation is active, executes Picard iterations on {@code L_m(|psi_m|)}.
     */
    private void evaluateRotorStep(final double isA,
                                   final double isB,
                                   final double omegaE,
                                   final double dt,
                                   final RotorStepResult out) {
        final double g = thetaWeight;
        final double oneMinusG = 1.0 - g;
        double lmCur = saturationEnabled ? lastLmEff : lm0;
        final int maxIters = saturationEnabled ? MAX_SAT_ITERS : 1;

        for (int iter = 0; iter < maxIters; iter++) {
            if (!doubleCage) {
                solveSingleCage(isA, isB, omegaE, dt, g, oneMinusG, lmCur, out);
            } else {
                solveDoubleCage(isA, isB, omegaE, dt, g, oneMinusG, lmCur, out);
            }
            out.lmEff = lmCur;
            if (!saturationEnabled) {
                return;
            }
            final double psiMMag = Math.hypot(out.psiMA, out.psiMB);
            final double lmNext = computeSaturatedLm(psiMMag);
            if (Math.abs(lmNext - lmCur) < SAT_REL_TOL * lm0) {
                out.lmEff = lmNext;
                return;
            }
            lmCur = lmNext;
        }
    }

    private void solveSingleCage(final double isA,
                                 final double isB,
                                 final double omegaE,
                                 final double dt,
                                 final double g,
                                 final double oneMinusG,
                                 final double lm,
                                 final RotorStepResult out) {
        final double lr = lm + llr1;
        final double alphaR = rr1Effective / lr;
        final double cPrevRe = 1.0 - oneMinusG * dt * alphaR;
        final double cPrevIm = oneMinusG * dt * prevOmegaE;
        final double iAvgA = g * isA + oneMinusG * prevIsA;
        final double iAvgB = g * isB + oneMinusG * prevIsB;
        final double rhsA = cPrevRe * prevPsiR1A - cPrevIm * prevPsiR1B + dt * alphaR * lm * iAvgA;
        final double rhsB = cPrevIm * prevPsiR1A + cPrevRe * prevPsiR1B + dt * alphaR * lm * iAvgB;

        final double matRe = 1.0 + g * dt * alphaR;
        final double matIm = -g * dt * omegaE;
        final double denom = Math.max(MIN_DET, matRe * matRe + matIm * matIm);
        final double psiRA = (rhsA * matRe + rhsB * matIm) / denom;
        final double psiRB = (rhsB * matRe - rhsA * matIm) / denom;

        final double lmPar = (lm * llr1) / lr;
        final double psiMA = lmPar * (isA + psiRA / llr1);
        final double psiMB = lmPar * (isB + psiRB / llr1);

        out.psiR1A = psiRA;
        out.psiR1B = psiRB;
        out.psiR2A = 0.0;
        out.psiR2B = 0.0;
        out.psiMA = psiMA;
        out.psiMB = psiMB;
        out.iR1A = (psiRA - psiMA) / llr1;
        out.iR1B = (psiRB - psiMB) / llr1;
        out.iR2A = 0.0;
        out.iR2B = 0.0;
    }

    private void solveDoubleCage(final double isA,
                                 final double isB,
                                 final double omegaE,
                                 final double dt,
                                 final double g,
                                 final double oneMinusG,
                                 final double lm,
                                 final RotorStepResult out) {
        final double lmPar = 1.0 / (1.0 / lm + 1.0 / llr1 + 1.0 / llr2);
        final double invL1 = 1.0 / llr1;
        final double invL2 = 1.0 / llr2;

        final double c11 = rr1Effective * invL1 * (1.0 - lmPar * invL1);
        final double c12 = rr1Effective * invL1 * lmPar * invL2;
        final double d1 = rr1Effective * invL1 * lmPar;

        final double c22 = rr2Effective * invL2 * (1.0 - lmPar * invL2);
        final double c21 = rr2Effective * invL2 * lmPar * invL1;
        final double d2 = rr2Effective * invL2 * lmPar;

        // Explicit derivative terms at step n
        final double dot1A = -c11 * prevPsiR1A - prevOmegaE * prevPsiR1B + c12 * prevPsiR2A + d1 * prevIsA;
        final double dot1B = prevOmegaE * prevPsiR1A - c11 * prevPsiR1B + c12 * prevPsiR2B + d1 * prevIsB;
        final double dot2A = c21 * prevPsiR1A - c22 * prevPsiR2A - prevOmegaE * prevPsiR2B + d2 * prevIsA;
        final double dot2B = c21 * prevPsiR1B + prevOmegaE * prevPsiR2A - c22 * prevPsiR2B + d2 * prevIsB;

        final double r1A = prevPsiR1A + dt * (oneMinusG * dot1A + g * d1 * isA);
        final double r1B = prevPsiR1B + dt * (oneMinusG * dot1B + g * d1 * isB);
        final double r2A = prevPsiR2A + dt * (oneMinusG * dot2A + g * d2 * isA);
        final double r2B = prevPsiR2B + dt * (oneMinusG * dot2B + g * d2 * isB);

        // 2x2 complex linear system: Z * [psiR1; psiR2] = [r1; r2]
        final double z11Re = 1.0 + g * dt * c11;
        final double z11Im = -g * dt * omegaE;
        final double z12Re = -g * dt * c12;
        final double z21Re = -g * dt * c21;
        final double z22Re = 1.0 + g * dt * c22;
        final double z22Im = -g * dt * omegaE;

        final double detRe = (z11Re * z22Re - z11Im * z22Im) - z12Re * z21Re;
        final double detIm = z11Re * z22Im + z11Im * z22Re;
        final double detMagSq = Math.max(MIN_DET, detRe * detRe + detIm * detIm);

        // Numerator for psiR1 = z22 * r1 - z12 * r2
        final double n1Re = (z22Re * r1A - z22Im * r1B) - z12Re * r2A;
        final double n1Im = (z22Re * r1B + z22Im * r1A) - z12Re * r2B;
        // Numerator for psiR2 = -z21 * r1 + z11 * r2
        final double n2Re = -z21Re * r1A + (z11Re * r2A - z11Im * r2B);
        final double n2Im = -z21Re * r1B + (z11Re * r2B + z11Im * r2A);

        final double psiR1A = (n1Re * detRe + n1Im * detIm) / detMagSq;
        final double psiR1B = (n1Im * detRe - n1Re * detIm) / detMagSq;
        final double psiR2A = (n2Re * detRe + n2Im * detIm) / detMagSq;
        final double psiR2B = (n2Im * detRe - n2Re * detIm) / detMagSq;

        final double psiMA = lmPar * (isA + psiR1A * invL1 + psiR2A * invL2);
        final double psiMB = lmPar * (isB + psiR1B * invL1 + psiR2B * invL2);

        out.psiR1A = psiR1A;
        out.psiR1B = psiR1B;
        out.psiR2A = psiR2A;
        out.psiR2B = psiR2B;
        out.psiMA = psiMA;
        out.psiMB = psiMB;
        out.iR1A = (psiR1A - psiMA) * invL1;
        out.iR1B = (psiR1B - psiMB) * invL1;
        out.iR2A = (psiR2A - psiMA) * invL2;
        out.iR2B = (psiR2B - psiMB) * invL2;
    }

    private double computeSaturatedLm(final double psiMMag) {
        final double ratio = psiMMag / psiSat;
        final double ratio2 = ratio * ratio;
        return lmSat + (lm0 - lmSat) / (1.0 + ratio2 * ratio2);
    }

    @Override
    public double getSignalValue(final String signalKey) {
        return switch (signalKey) {
            case "ia" -> branchCurrents[0];
            case "ib" -> branchCurrents[1];
            case "ic" -> branchCurrents[2];
            case "ialpha" -> lastIsA;
            case "ibeta" -> lastIsB;
            case "ir_alpha" -> lastIrA;
            case "ir_beta" -> lastIrB;
            case "psi_sa" -> lastPsiSA;
            case "psi_sb" -> lastPsiSB;
            case "psi_ra" -> lastPsiRA;
            case "psi_rb" -> lastPsiRB;
            case "psi_m" -> lastPsiMMag;
            case "Lm_eff" -> lastLmEff;
            case "slip" -> lastSlip;
            case "omega_m" -> shaft.getOmegaM();
            case "n_rpm" -> shaft.getSpeedRpm();
            case "theta_m" -> shaft.getThetaM();
            case "theta_e" -> shaft.getThetaE();
            case "Te" -> lastTe;
            case "Tload" -> shaft.getLastLoadTorque();
            case "P_elec" -> lastPElec;
            case "Q_elec" -> lastQElec;
            case "P_mech" -> shaft.getLastMechanicalPower();
            case "P_cu" -> lastPCu;
            case "P_cu_r" -> lastPCuR;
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
                prevIsA, prevIsB, prevOmegaE,
                prevPsiR1A, prevPsiR1B, prevPsiR2A, prevPsiR2B,
                prevResPsi.clone(), prevPrevResPsi.clone(), prevEmf.clone(), hasPrevPrev,
                lastIsA, lastIsB, lastIrA, lastIrB,
                lastPsiSA, lastPsiSB, lastPsiRA, lastPsiRB,
                lastPsiMMag, lastLmEff, lastSlip,
                lastTe, lastPElec, lastQElec, lastPCu, lastPCuR, lastPFe,
                branchCurrents.clone(), shaft.captureSnapshot());
    }

    @Override
    public void restoreSnapshot(final Object snapshot) {
        if (!(snapshot instanceof Snapshot s)) {
            return;
        }
        prevIsA = s.prevIsA;
        prevIsB = s.prevIsB;
        prevOmegaE = s.prevOmegaE;
        prevPsiR1A = s.prevPsiR1A;
        prevPsiR1B = s.prevPsiR1B;
        prevPsiR2A = s.prevPsiR2A;
        prevPsiR2B = s.prevPsiR2B;
        System.arraycopy(s.prevResPsi, 0, prevResPsi, 0, 3);
        System.arraycopy(s.prevPrevResPsi, 0, prevPrevResPsi, 0, 3);
        System.arraycopy(s.prevEmf, 0, prevEmf, 0, 3);
        System.arraycopy(s.branchCurrents, 0, branchCurrents, 0, 3);
        hasPrevPrev = s.hasPrevPrev;
        lastIsA = s.lastIsA;
        lastIsB = s.lastIsB;
        lastIrA = s.lastIrA;
        lastIrB = s.lastIrB;
        lastPsiSA = s.lastPsiSA;
        lastPsiSB = s.lastPsiSB;
        lastPsiRA = s.lastPsiRA;
        lastPsiRB = s.lastPsiRB;
        lastPsiMMag = s.lastPsiMMag;
        lastLmEff = s.lastLmEff;
        lastSlip = s.lastSlip;
        lastTe = s.lastTe;
        lastPElec = s.lastPElec;
        lastQElec = s.lastQElec;
        lastPCu = s.lastPCu;
        lastPCuR = s.lastPCuR;
        lastPFe = s.lastPFe;
        shaft.restoreSnapshot(s.shaftSnapshot);
    }

    /** True when constructed with a second / deep-bar rotor cage. */
    public boolean isDoubleCage() {
        return doubleCage;
    }

    /** True when nonlinear main-flux saturation {@code L_m(|psi_m|)} is enabled. */
    public boolean isSaturationEnabled() {
        return saturationEnabled;
    }

    private static void invClarke(final double alpha, final double beta, final double zero, final double[] out) {
        out[0] = alpha + zero;
        out[1] = -0.5 * alpha + HALF_SQRT_3 * beta + zero;
        out[2] = -0.5 * alpha - HALF_SQRT_3 * beta + zero;
    }
}
