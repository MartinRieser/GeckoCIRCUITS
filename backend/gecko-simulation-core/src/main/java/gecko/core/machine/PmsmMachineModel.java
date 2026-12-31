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
import gecko.core.math.ClarkeTransform;
import gecko.core.math.ParkTransform;

/**
 * Three-phase Permanent Magnet Synchronous Machine (PMSM / IPMSM / BLDC / SynRM)
 * using a flux-linkage state core coupled to the MNA solver via a constant base
 * phase inductance {@code L_base}, stator resistance {@code R_s}, and dynamic
 * companion voltage sources {@code e_a, e_b, e_c}.
 *
 * <p>Because the inductive residual flux {@code psi_res = psi_ind(i_dq) - L_base * i_dq}
 * is differentiated in the stationary abc frame across the rotor angle increment
 * {@code delta theta_e}, both saliency ({@code Ld != Lq}), cross-saturation, and
 * speed-voltage coupling ({@code omega_e * psi_ind}) are captured automatically without
 * re-factorizing the MNA matrix.</p>
 */
public final class PmsmMachineModel implements ElectricalMachineModel {

    private static final String[] SIGNAL_KEYS = {
            "ia", "ib", "ic", "id", "iq",
            "psi_d", "psi_q",
            "omega_m", "n_rpm", "theta_m", "theta_e",
            "Te", "Tload", "P_elec", "P_mech", "P_cu", "P_fe",
            "T_stator_w", "T_stator_core", "T_rotor_est", "fault_overtemp", "fault_demag"
    };

    private static final double MIN_CORE_LOSS_OMEGA = 1e-3;

    private final String name;
    private final double rsRef;
    private final double psiMRef;
    private final int polePairs;
    private final FluxSaturationModel fluxModel;
    private final BackEmfProfile backEmfProfile;
    private final MechanicalShaftRuntime shaft;
    private final double coreLossRc;
    private final double alphaCu;
    private final double alphaPm;
    private final double tRef;
    private final SolverType solverType;
    private final double baseInductance;
    private final double zeroSeqInductance;
    private final MachineThermalMonitor thermalMonitor;

    private double rsTemp;
    private double psiMTemp;
    private final double[] phaseCurrents = new double[3];
    private final double[] prevPsiResAbc = new double[3];
    private final double[] prev2PsiResAbc = new double[3];
    private final double[] prevEIndAbc = new double[3];
    private long committedSteps;
    private final double[] emfShapeBuf = new double[3];
    private final double[] companionEmfBuf = new double[3];
    private final double[] psiResWorkBuf = new double[3];

    private double lastId;
    private double lastIq;
    private double lastPsiD;
    private double lastPsiQ;
    private double lastTe;
    private double lastPElec;
    private double lastPCu;
    private double lastPFe;

    /** Immutable snapshot for adaptive-step rollback. */
    private record MachineSnapshot(
            MechanicalShaftRuntime.Snapshot shaftSnapshot,
            MachineThermalMonitor.Snapshot thermalSnapshot,
            double rsTemp,
            double psiMTemp,
            double[] phaseCurrents,
            double[] prevPsiResAbc,
            double[] prev2PsiResAbc,
            double[] prevEIndAbc,
            long committedSteps,
            double lastId,
            double lastIq,
            double lastPsiD,
            double lastPsiQ,
            double lastTe,
            double lastPElec,
            double lastPCu,
            double lastPFe
    ) {
    }

    public PmsmMachineModel(final String name,
                            final double rsRef,
                            final double psiMRef,
                            final int polePairs,
                            final FluxSaturationModel fluxModel,
                            final BackEmfProfile backEmfProfile,
                            final MechanicalShaftRuntime shaft,
                            final double coreLossRc,
                            final double alphaCu,
                            final double alphaPm,
                            final double tRef,
                            final double statorTempC,
                            final double rotorTempC,
                            final double[] initialCurrents) {
        this(name, rsRef, psiMRef, polePairs, fluxModel, backEmfProfile, shaft,
                coreLossRc, alphaCu, alphaPm, tRef, statorTempC, rotorTempC,
                initialCurrents, SolverType.SOLVER_BE);
    }

    public PmsmMachineModel(final String name,
                            final double rsRef,
                            final double psiMRef,
                            final int polePairs,
                            final FluxSaturationModel fluxModel,
                            final BackEmfProfile backEmfProfile,
                            final MechanicalShaftRuntime shaft,
                            final double coreLossRc,
                            final double alphaCu,
                            final double alphaPm,
                            final double tRef,
                            final double statorTempC,
                            final double rotorTempC,
                            final double[] initialCurrents,
                            final SolverType solverType) {
        this(name, rsRef, psiMRef, polePairs, fluxModel, backEmfProfile, shaft,
                coreLossRc, alphaCu, alphaPm, tRef, statorTempC, rotorTempC,
                initialCurrents, solverType, null);
    }

    public PmsmMachineModel(final String name,
                            final double rsRef,
                            final double psiMRef,
                            final int polePairs,
                            final FluxSaturationModel fluxModel,
                            final BackEmfProfile backEmfProfile,
                            final MechanicalShaftRuntime shaft,
                            final double coreLossRc,
                            final double alphaCu,
                            final double alphaPm,
                            final double tRef,
                            final double statorTempC,
                            final double rotorTempC,
                            final double[] initialCurrents,
                            final SolverType solverType,
                            final MachineThermalMonitor thermalMonitor) {
        this.name = name != null ? name : "PMSM";
        this.rsRef = Math.max(1e-6, rsRef);
        this.psiMRef = Math.max(0.0, psiMRef);
        this.polePairs = Math.max(1, polePairs);
        this.fluxModel = fluxModel != null
                ? fluxModel : new FluxSaturationModel.LinearFluxModel(2e-3, 2e-3);
        this.backEmfProfile = backEmfProfile != null ? backEmfProfile : BackEmfProfile.sinusoidal();
        this.shaft = shaft;
        this.coreLossRc = coreLossRc > 0.0 ? coreLossRc : 0.0;
        this.alphaCu = alphaCu;
        this.alphaPm = alphaPm;
        this.tRef = tRef;
        this.solverType = solverType != null ? solverType : SolverType.SOLVER_BE;
        final FluxSaturationModel.FluxSample zeroSample = this.fluxModel.evaluate(0.0, 0.0);
        this.zeroSeqInductance = Math.min(zeroSample.lDiffD(), zeroSample.lDiffQ());
        this.thermalMonitor = thermalMonitor != null
                ? thermalMonitor
                : new MachineThermalMonitor(0, tRef, statorTempC, rotorTempC, 0.0, 0.0, 0.0);
        this.baseInductance = this.fluxModel.isLinearIsotropic()
                ? this.fluxModel.maxInductance()
                : 1.05 * this.fluxModel.maxInductance();

        setTemperatures(statorTempC, rotorTempC);
        if (initialCurrents != null && initialCurrents.length >= 3) {
            System.arraycopy(initialCurrents, 0, this.phaseCurrents, 0, 3);
        }
        evaluateResidualPsiAbc(this.phaseCurrents, this.shaft.getThetaE(), this.prevPsiResAbc);
        System.arraycopy(this.prevPsiResAbc, 0, this.prev2PsiResAbc, 0, 3);
        this.committedSteps = 0L;
        final ClarkeTransform.AlphaBeta iAb = ClarkeTransform.forward(
                this.phaseCurrents[0], this.phaseCurrents[1], this.phaseCurrents[2]);
        final ParkTransform.DirectQuadrature iDq = ParkTransform.forward(
                iAb.alpha(), iAb.beta(), this.shaft.getThetaE());
        this.lastId = iDq.d();
        this.lastIq = iDq.q();
        final FluxSaturationModel.FluxSample sample = this.fluxModel.evaluate(this.lastId, this.lastIq);
        this.lastPsiD = sample.psiIndD() + this.psiMTemp;
        this.lastPsiQ = sample.psiIndQ();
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
        return baseInductance;
    }

    @Override
    public double getStatorResistance() {
        return rsTemp;
    }

    /** Returns the temperature-adjusted permanent magnet flux linkage per phase [Wb]. */
    public double getPsiM() {
        return psiMTemp;
    }

    /** Returns the shared {@link MechanicalShaftRuntime} coupled to this machine. */
    public MechanicalShaftRuntime getShaft() {
        return shaft;
    }

    @Override
    public void setTemperatures(final double statorTempC, final double rotorTempC) {
        final double dTs = statorTempC - tRef;
        final double dTr = rotorTempC - tRef;
        this.rsTemp = Math.max(1e-6, rsRef * (1.0 + alphaCu * dTs));
        this.psiMTemp = Math.max(0.0, psiMRef * (1.0 + alphaPm * dTr));
    }

    @Override
    public double[] computeCompanionEmf(final double[] currents, final double dt, final double time) {
        final double thetaE = shaft.getThetaE();
        final double omegaE = shaft.getOmegaE();
        backEmfProfile.normalizedPhaseEmf(thetaE, emfShapeBuf);

        if (fluxModel.isLinearIsotropic() || dt <= 0.0) {
            for (int k = 0; k < 3; k++) {
                companionEmfBuf[k] = omegaE * psiMTemp * emfShapeBuf[k];
            }
            return companionEmfBuf;
        }

        evaluateResidualPsiAbc(currents, thetaE, psiResWorkBuf);
        for (int k = 0; k < 3; k++) {
            final double ePm = omegaE * psiMTemp * emfShapeBuf[k];
            final double eInd = computeInductiveResidualEmf(
                    psiResWorkBuf[k], prevPsiResAbc[k], prev2PsiResAbc[k], prevEIndAbc[k], dt);
            companionEmfBuf[k] = ePm + eInd;
        }
        return companionEmfBuf;
    }

    @Override
    public double[] predictNextCompanionEmf(final double[] lastCurrents, final double dt, final double nextTime) {
        final double thetaE = shaft.getThetaE();
        final double omegaE = shaft.getOmegaE();
        backEmfProfile.normalizedPhaseEmf(thetaE, emfShapeBuf);
        if (fluxModel.isLinearIsotropic() || dt <= 0.0) {
            for (int k = 0; k < 3; k++) {
                companionEmfBuf[k] = omegaE * psiMTemp * emfShapeBuf[k];
            }
            return companionEmfBuf;
        }
        for (int k = 0; k < 3; k++) {
            companionEmfBuf[k] = omegaE * psiMTemp * emfShapeBuf[k] + prevEIndAbc[k];
        }
        return companionEmfBuf;
    }

    /**
     * Computes {@code d(psi_res)/dt} using the exact same integration stencil as
     * {@code MatrixSolver}'s stamped {@code LK_L} base inductance so residual
     * cancellation is algebraically consistent under BE, TRZ, and GS (BDF2).
     */
    private double computeInductiveResidualEmf(final double psiNow,
                                               final double psiPrev,
                                               final double psiPrev2,
                                               final double eIndPrev,
                                               final double dt) {
        return MachineParameterUtils.residualFluxDerivative(
                psiNow, psiPrev, psiPrev2, eIndPrev, dt, solverType, committedSteps >= 1L);
    }

    @Override
    public void commitStep(final double[] currents,
                           final double[] voltages,
                           final double dt,
                           final double time,
                           final double externalLoadSignal,
                           final double externalLockSignal) {
        final double ia = currents[0];
        final double ib = currents[1];
        final double ic = currents[2];
        phaseCurrents[0] = ia;
        phaseCurrents[1] = ib;
        phaseCurrents[2] = ic;

        final double thetaE = shaft.getThetaE();
        final double thetaM = shaft.getThetaM();
        final double omegaE = shaft.getOmegaE();
        final double omegaM = shaft.getOmegaM();

        // Update prevPsiResAbc / prev2PsiResAbc / prevEIndAbc at (i^(n), theta_e^(n))
        // BEFORE advancing theta_e, so the next step captures d(psi_res)/dt including
        // the speed-voltage term with the active solver's exact integration stencil.
        if (!fluxModel.isLinearIsotropic()) {
            evaluateResidualPsiAbc(currents, thetaE, psiResWorkBuf);
            for (int k = 0; k < 3; k++) {
                if (dt > 0.0) {
                    prevEIndAbc[k] = computeInductiveResidualEmf(
                            psiResWorkBuf[k], prevPsiResAbc[k], prev2PsiResAbc[k], prevEIndAbc[k], dt);
                }
                prev2PsiResAbc[k] = prevPsiResAbc[k];
                prevPsiResAbc[k] = psiResWorkBuf[k];
            }
        }
        committedSteps++;

        final ClarkeTransform.AlphaBeta iAb = ClarkeTransform.forward(ia, ib, ic);
        final ParkTransform.DirectQuadrature iDq = ParkTransform.forward(iAb.alpha(), iAb.beta(), thetaE);
        final double id = iDq.d();
        final double iq = iDq.q();
        final FluxSaturationModel.FluxSample sample = fluxModel.evaluate(id, iq);

        lastId = id;
        lastIq = iq;
        lastPsiD = sample.psiIndD() + psiMTemp;
        lastPsiQ = sample.psiIndQ();

        // Power-conserving electromagnetic torque:
        // PM torque (works for sinusoidal, trapezoidal BLDC, and custom harmonics) + reluctance torque + cogging
        backEmfProfile.normalizedPhaseEmf(thetaE, emfShapeBuf);
        final double tPm = polePairs * psiMTemp
                * (emfShapeBuf[0] * ia + emfShapeBuf[1] * ib + emfShapeBuf[2] * ic);
        final double tRel = 1.5 * polePairs * (sample.psiIndD() * iq - sample.psiIndQ() * id);
        final double tCog = backEmfProfile.coggingTorque(thetaM);
        lastTe = tPm + tRel + tCog;

        lastPCu = rsTemp * (ia * ia + ib * ib + ic * ic);
        if (coreLossRc > 0.0) {
            final double eA = omegaE * psiMTemp * emfShapeBuf[0];
            final double eB = omegaE * psiMTemp * emfShapeBuf[1];
            final double eC = omegaE * psiMTemp * emfShapeBuf[2];
            lastPFe = (eA * eA + eB * eB + eC * eC) / coreLossRc;
        } else {
            lastPFe = 0.0;
        }

        if (voltages != null && voltages.length >= 3) {
            lastPElec = voltages[0] * ia + voltages[1] * ib + voltages[2] * ic;
        } else {
            lastPElec = 0.0;
        }

        final double tCoreDrag = (lastPFe > 0.0 && Math.abs(omegaM) > MIN_CORE_LOSS_OMEGA)
                ? lastPFe / omegaM : 0.0;
        shaft.step(lastTe - tCoreDrag, time, dt, externalLoadSignal, externalLockSignal);
        if (thermalMonitor.isEnabled()) {
            thermalMonitor.step(lastPCu, lastPFe, 0.0, lastId, dt);
            setTemperatures(thermalMonitor.getStatorWindingTempC(), thermalMonitor.getRotorTempC());
        }
    }

    private void evaluateResidualPsiAbc(final double[] currents,
                                        final double thetaE,
                                        final double[] outAbc) {
        final ClarkeTransform.AlphaBeta iAb = ClarkeTransform.forward(
                currents[0], currents[1], currents[2]);
        final ParkTransform.DirectQuadrature iDq = ParkTransform.forward(
                iAb.alpha(), iAb.beta(), thetaE);
        final FluxSaturationModel.FluxSample sample = fluxModel.evaluate(iDq.d(), iDq.q());
        final double psiResD = sample.psiIndD() - baseInductance * iDq.d();
        final double psiResQ = sample.psiIndQ() - baseInductance * iDq.q();
        final double psiResGamma = (zeroSeqInductance - baseInductance) * iAb.gamma();
        final ClarkeTransform.AlphaBeta psiResAb = ParkTransform.inverse(psiResD, psiResQ, thetaE);
        final ClarkeTransform.ThreePhase psiResAbc = ClarkeTransform.inverse(
                psiResAb.alpha(), psiResAb.beta(), psiResGamma);
        outAbc[0] = psiResAbc.a();
        outAbc[1] = psiResAbc.b();
        outAbc[2] = psiResAbc.c();
    }

    @Override
    public double getSignalValue(final String signalKey) {
        return switch (signalKey) {
            case "ia" -> phaseCurrents[0];
            case "ib" -> phaseCurrents[1];
            case "ic" -> phaseCurrents[2];
            case "id" -> lastId;
            case "iq" -> lastIq;
            case "psi_d" -> lastPsiD;
            case "psi_q" -> lastPsiQ;
            case "omega_m" -> shaft.getOmegaM();
            case "n_rpm" -> shaft.getSpeedRpm();
            case "theta_m" -> shaft.getThetaM();
            case "theta_e" -> shaft.getThetaE();
            case "Te" -> lastTe;
            case "Tload" -> shaft.getLastLoadTorque();
            case "P_elec" -> lastPElec;
            case "P_mech" -> shaft.getLastMechanicalPower();
            case "P_cu" -> lastPCu;
            case "P_fe" -> lastPFe;
            case "T_stator_w" -> thermalMonitor.getStatorWindingTempC();
            case "T_stator_core" -> thermalMonitor.getStatorCoreTempC();
            case "T_rotor_est" -> thermalMonitor.getRotorTempC();
            case "fault_overtemp" -> thermalMonitor.isOvertempFault() ? 1.0 : 0.0;
            case "fault_demag" -> thermalMonitor.isDemagFault() ? 1.0 : 0.0;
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
        return new MachineSnapshot(
                shaft.captureSnapshot(),
                thermalMonitor.captureSnapshot(),
                rsTemp,
                psiMTemp,
                phaseCurrents.clone(),
                prevPsiResAbc.clone(),
                prev2PsiResAbc.clone(),
                prevEIndAbc.clone(),
                committedSteps,
                lastId, lastIq, lastPsiD, lastPsiQ,
                lastTe, lastPElec, lastPCu, lastPFe);
    }

    @Override
    public void restoreSnapshot(final Object snapshotObj) {
        if (!(snapshotObj instanceof MachineSnapshot s)) {
            return;
        }
        shaft.restoreSnapshot(s.shaftSnapshot);
        thermalMonitor.restoreSnapshot(s.thermalSnapshot);
        rsTemp = s.rsTemp;
        psiMTemp = s.psiMTemp;
        System.arraycopy(s.phaseCurrents, 0, phaseCurrents, 0, 3);
        System.arraycopy(s.prevPsiResAbc, 0, prevPsiResAbc, 0, 3);
        System.arraycopy(s.prev2PsiResAbc, 0, prev2PsiResAbc, 0, 3);
        System.arraycopy(s.prevEIndAbc, 0, prevEIndAbc, 0, 3);
        committedSteps = s.committedSteps;
        lastId = s.lastId;
        lastIq = s.lastIq;
        lastPsiD = s.lastPsiD;
        lastPsiQ = s.lastPsiQ;
        lastTe = s.lastTe;
        lastPElec = s.lastPElec;
        lastPCu = s.lastPCu;
        lastPFe = s.lastPFe;
    }
}
