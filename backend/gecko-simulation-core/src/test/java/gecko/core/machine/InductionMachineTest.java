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
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1 and Tier 3 verification suite for Phase 4 induction machines:
 * {@code LK_MOTOR_IMA} (18), {@code LK_MOTOR_IMC} (20), and {@code LK_MOTOR_IMSAT} (21).
 *
 * <p>Cross-checks no-load magnetizing current, locked-rotor current/torque, full
 * Steinmetz equivalent-circuit slip-torque curve (single- and double-cage), nonlinear
 * main-flux saturation {@code L_m(|psi_m|)}, direct-on-line startup energy balance,
 * thermal resistance scaling, and rollback snapshot parity.</p>
 */
class InductionMachineTest {

    private static final double GRID_FREQ_HZ = 50.0;
    private static final double OMEGA_S = 2.0 * Math.PI * GRID_FREQ_HZ;
    private static final double V_PH_RMS = 230.0;
    private static final double V_PH_PEAK = V_PH_RMS * Math.sqrt(2.0);
    private static final int POLE_PAIRS = 2;
    private static final double RS = 1.2;
    private static final double LLS = 0.008;
    private static final double LLR1 = 0.008;
    private static final double LM0 = 0.15;
    private static final double RR1 = 1.0;

    private static final double STEINMETZ_TOL = 0.01; // < 1% relative error
    private static final double ENERGY_TOL = 0.01;    // < 1% relative error

    private record SteinmetzPoint(double iStatorRms, double torqueNm, double pCuR) {
    }

    /** Exact per-phase Steinmetz equivalent circuit solution for single- or double-cage IM. */
    private static SteinmetzPoint solveSteinmetz(final double vPhRms,
                                                 final double omegaS,
                                                 final int p,
                                                 final double rs,
                                                 final double lls,
                                                 final double lm,
                                                 final double rr1,
                                                 final double llr1,
                                                 final double rr2,
                                                 final double llr2,
                                                 final double slip) {
        final double xs = omegaS * lls;
        final double xm = omegaS * lm;
        final double xr1 = omegaS * llr1;

        // Rotor branch 1 admittance Y_r1 = 1 / (R_r1/s + j*X_r1)
        final double yr1Re;
        final double yr1Im;
        if (Math.abs(slip) < 1.0e-9) {
            yr1Re = 0.0;
            yr1Im = 0.0;
        } else {
            final double r1s = rr1 / slip;
            final double d1 = r1s * r1s + xr1 * xr1;
            yr1Re = r1s / d1;
            yr1Im = -xr1 / d1;
        }

        // Optional rotor branch 2 admittance Y_r2 = 1 / (R_r2/s + j*X_r2)
        double yr2Re = 0.0;
        double yr2Im = 0.0;
        if (rr2 > 0.0 && llr2 > 0.0 && Math.abs(slip) >= 1.0e-9) {
            final double xr2 = omegaS * llr2;
            final double r2s = rr2 / slip;
            final double d2 = r2s * r2s + xr2 * xr2;
            yr2Re = r2s / d2;
            yr2Im = -xr2 / d2;
        }

        // Total parallel branch admittance: Y_p = 1/(j*X_m) + Y_r1 + Y_r2
        final double ypRe = yr1Re + yr2Re;
        final double ypIm = (-1.0 / xm) + yr1Im + yr2Im;
        final double ypSq = ypRe * ypRe + ypIm * ypIm;
        final double zpRe = ypRe / ypSq;
        final double zpIm = -ypIm / ypSq;

        final double zTotRe = rs + zpRe;
        final double zTotIm = xs + zpIm;
        final double zTotMag = Math.hypot(zTotRe, zTotIm);
        final double iStatorRms = vPhRms / zTotMag;
        final double eMag = iStatorRms * Math.hypot(zpRe, zpIm);

        final double iR1Sq = eMag * eMag * (yr1Re * yr1Re + yr1Im * yr1Im);
        final double iR2Sq = eMag * eMag * (yr2Re * yr2Re + yr2Im * yr2Im);
        final double pCuR = 3.0 * (rr1 * iR1Sq + rr2 * iR2Sq);
        final double pAirGap = Math.abs(slip) < 1.0e-9
                ? 0.0
                : 3.0 * ((rr1 / slip) * iR1Sq + (rr2 / slip) * iR2Sq);
        final double torqueNm = pAirGap * (p / omegaS);
        return new SteinmetzPoint(iStatorRms, torqueNm, pCuR);
    }

    private static CircuitModel.ComponentData sineSource(final String name, final long uid,
                                                         final double amp, final double freq,
                                                         final double phaseDeg,
                                                         final String nodeP, final String nodeN,
                                                         final int x) {
        final CircuitModel.ComponentData src = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 20, ComponentTerminals.NORTH_SOUTH);
        src.setUniqueObjectIdentifier(uid);
        src.setTerminalXLabels(new String[]{nodeP});
        src.setTerminalYLabels(new String[]{nodeN});
        src.setRawParameters(new double[]{SourceType.QUELLE_SIN, amp, freq, 0.0, phaseDeg});
        return src;
    }

    private static CircuitModel.ComponentData inductionMotor(final int typeNum,
                                                             final String name,
                                                             final long uid,
                                                             final double[] params) {
        final CircuitModel.ComponentData m = new CircuitModel.ComponentData(
                typeNum, name, 40, 20, ComponentTerminals.NORTH_SOUTH);
        m.setUniqueObjectIdentifier(uid);
        m.setTerminalXLabels(new String[]{"U", "V", "W"});
        m.setTerminalYLabels(params[InductionMachineParameters.INDEX_WINDING_CONN] == 1.0
                ? new String[]{"0"} : new String[0]);
        m.setRawParameters(params);
        return m;
    }

    private static double[] baseParams() {
        final double[] p = new double[InductionMachineParameters.MIN_ARRAY_LENGTH];
        p[InductionMachineParameters.INDEX_LM] = LM0;
        p[InductionMachineParameters.INDEX_FRICTION] = 0.0;
        p[InductionMachineParameters.INDEX_INERTIA] = 1.0e7; // fixed speed unless overridden
        p[InductionMachineParameters.INDEX_LOAD_TORQUE] = 0.0;
        p[InductionMachineParameters.INDEX_POLE_PAIRS] = POLE_PAIRS;
        p[InductionMachineParameters.INDEX_RS] = RS;
        p[InductionMachineParameters.INDEX_LLS] = LLS;
        p[InductionMachineParameters.INDEX_LLR] = LLR1;
        p[InductionMachineParameters.INDEX_RR] = RR1;
        return p;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name);
    }

    private static double rmsTail(final float[] data, final int startIdx) {
        double sumSq = 0.0;
        final int n = data.length - startIdx;
        for (int i = startIdx; i < data.length; i++) {
            sumSq += (double) data[i] * data[i];
        }
        return Math.sqrt(sumSq / n);
    }

    private static double meanTail(final float[] data, final int startIdx) {
        double sum = 0.0;
        final int n = data.length - startIdx;
        for (int i = startIdx; i < data.length; i++) {
            sum += data[i];
        }
        return sum / n;
    }

    private static void assertAllFinite(final SimulationResult res, final List<String> keys) {
        for (final String k : keys) {
            for (final float v : signal(res, k)) {
                assertTrue(Float.isFinite(v), "Non-finite value in signal " + k);
            }
        }
    }

    private static SimulationResult runThreePhaseIm(final int typeNum,
                                                    final double vPeak,
                                                    final double[] params,
                                                    final double dt,
                                                    final double duration,
                                                    final List<String> sigs) {
        final CircuitModel model = new CircuitModel();
        model.addCircuitComponent(sineSource("Va", 1, vPeak, GRID_FREQ_HZ, 0.0, "U", "0", 10));
        model.addCircuitComponent(sineSource("Vb", 2, vPeak, GRID_FREQ_HZ, 120.0, "V", "0", 15));
        model.addCircuitComponent(sineSource("Vc", 3, vPeak, GRID_FREQ_HZ, -120.0, "W", "0", 20));
        model.addCircuitComponent(inductionMotor(typeNum, "IM1", 4, params));

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .solverType(SolverType.SOLVER_TRZ)
                .stepWidth(dt)
                .simulationDuration(duration)
                .signals(sigs)
                .build());
        assertTrue(res.isSuccess(), "Simulation failed: " + res.getErrorMessage());
        assertAllFinite(res, sigs);
        return res;
    }

    @Test
    void noLoadMagnetizingCurrentMatchesSteinmetz() {
        final double[] p = baseParams();
        p[InductionMachineParameters.INDEX_OMEGA0] = OMEGA_S / POLE_PAIRS; // s = 0

        final SimulationResult res = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMA.getTypeNumber(), V_PH_PEAK, p, 5.0e-5, 0.80,
                List.of("IM1.ia", "IM1.Te", "IM1.Q_elec", "IM1.slip"));

        final int tail = (int) (res.getTimeArray().length * 0.85);
        final double iRmsMeas = rmsTail(signal(res, "IM1.ia"), tail);
        final double qMean = meanTail(signal(res, "IM1.Q_elec"), tail);
        final double slipMean = meanTail(signal(res, "IM1.slip"), tail);
        final SteinmetzPoint ref = solveSteinmetz(V_PH_RMS, OMEGA_S, POLE_PAIRS, RS, LLS, LM0, RR1, LLR1, 0.0, 0.0, 0.0);

        final double relErr = Math.abs(iRmsMeas - ref.iStatorRms()) / ref.iStatorRms();
        assertTrue(relErr < STEINMETZ_TOL,
                String.format("No-load current err=%.4f%% (got %.4f A vs ref %.4f A)", relErr * 100.0, iRmsMeas, ref.iStatorRms()));
        assertTrue(qMean > 0.0, "Magnetizing reactive power Q_elec must be positive (inductive)");
        assertTrue(Math.abs(slipMean) < 0.01, "No-load slip must be near zero, got " + slipMean);
    }

    @Test
    void lockedRotorCurrentAndTorqueMatchSteinmetz() {
        final double[] p = baseParams();
        p[InductionMachineParameters.INDEX_INERTIA] = 0.02;
        p[InductionMachineParameters.INDEX_LOCK_MODE] = RotorLockConfig.RotorLockMode.ALWAYS_LOCKED_ANGLE.getCode();
        p[InductionMachineParameters.INDEX_LOCK_ANGLE_DEG] = 0.0;

        final SimulationResult res = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMA.getTypeNumber(), V_PH_PEAK, p, 5.0e-5, 0.50,
                List.of("IM1.ia", "IM1.Te", "IM1.Tload", "IM1.omega_m", "IM1.P_mech"));

        final int tail = (int) (res.getTimeArray().length * 0.80);
        final double iRmsMeas = rmsTail(signal(res, "IM1.ia"), tail);
        final double teMeas = meanTail(signal(res, "IM1.Te"), tail);
        final double tLoadMeas = meanTail(signal(res, "IM1.Tload"), tail);
        final double omegaMeas = meanTail(signal(res, "IM1.omega_m"), tail);
        final double pMechMeas = meanTail(signal(res, "IM1.P_mech"), tail);

        final SteinmetzPoint ref = solveSteinmetz(V_PH_RMS, OMEGA_S, POLE_PAIRS, RS, LLS, LM0, RR1, LLR1, 0.0, 0.0, 1.0);
        final double iErr = Math.abs(iRmsMeas - ref.iStatorRms()) / ref.iStatorRms();
        final double tErr = Math.abs(teMeas - ref.torqueNm()) / ref.torqueNm();
        assertTrue(iErr < STEINMETZ_TOL,
                String.format("Locked-rotor I err=%.4f%% (got %.4f vs ref %.4f)", iErr * 100.0, iRmsMeas, ref.iStatorRms()));
        assertTrue(tErr < STEINMETZ_TOL,
                String.format("Locked-rotor Te err=%.4f%% (got %.4f vs ref %.4f)", tErr * 100.0, teMeas, ref.torqueNm()));
        assertEquals(0.0, omegaMeas, 1.0e-9, "Locked rotor speed must remain zero");
        assertEquals(0.0, pMechMeas, 1.0e-9, "Locked rotor mechanical power must remain zero");
        assertTrue(Math.abs(tLoadMeas - teMeas) < 0.05 * Math.abs(teMeas), "Reaction torque must balance Te");
    }

    @Test
    void fullSteinmetzSlipTorqueCurveMatchesAnalytical() {
        final double[] slips = {0.03, 0.10, 0.25, 0.50, 1.0};
        for (final double s : slips) {
            final double[] p = baseParams();
            p[InductionMachineParameters.INDEX_OMEGA0] = (1.0 - s) * (OMEGA_S / POLE_PAIRS);

            final SimulationResult res = runThreePhaseIm(
                    CircuitTypCore.LK_MOTOR_IMC.getTypeNumber(), V_PH_PEAK, p, 5.0e-5, 0.50,
                    List.of("IM1.ia", "IM1.Te", "IM1.P_cu_r"));

            final int tail = (int) (res.getTimeArray().length * 0.80);
            final double iMeas = rmsTail(signal(res, "IM1.ia"), tail);
            final double tMeas = meanTail(signal(res, "IM1.Te"), tail);
            final SteinmetzPoint ref = solveSteinmetz(V_PH_RMS, OMEGA_S, POLE_PAIRS, RS, LLS, LM0, RR1, LLR1, 0.0, 0.0, s);

            final double iErr = Math.abs(iMeas - ref.iStatorRms()) / ref.iStatorRms();
            final double tErr = Math.abs(tMeas - ref.torqueNm()) / ref.torqueNm();
            assertTrue(iErr < STEINMETZ_TOL,
                    String.format("s=%.2f I err=%.4f%% (got %.4f vs %.4f)", s, iErr * 100.0, iMeas, ref.iStatorRms()));
            assertTrue(tErr < STEINMETZ_TOL,
                    String.format("s=%.2f Te err=%.4f%% (got %.4f vs %.4f)", s, tErr * 100.0, tMeas, ref.torqueNm()));
        }
    }

    @Test
    void doubleCageRotorBoostsStartingTorqueAndMatchesSteinmetz() {
        final double rr2 = 4.0;
        final double llr2 = 0.004;

        // Compare locked-rotor starting torque (s = 1.0)
        final double[] pSingle = baseParams();
        final double[] pDouble = baseParams();
        pDouble[InductionMachineParameters.INDEX_RR2] = rr2;
        pDouble[InductionMachineParameters.INDEX_LLR2] = llr2;

        final SimulationResult resSingleStart = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMC.getTypeNumber(), V_PH_PEAK, pSingle, 5.0e-5, 0.30,
                List.of("IM1.ia", "IM1.Te"));
        final SimulationResult resDoubleStart = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMC.getTypeNumber(), V_PH_PEAK, pDouble, 5.0e-5, 0.30,
                List.of("IM1.ia", "IM1.Te", "IM1.P_cu_r"));

        final int tail = (int) (resDoubleStart.getTimeArray().length * 0.80);
        final double teSingle = meanTail(signal(resSingleStart, "IM1.Te"), tail);
        final double teDouble = meanTail(signal(resDoubleStart, "IM1.Te"), tail);
        final double iDouble = rmsTail(signal(resDoubleStart, "IM1.ia"), tail);
        final SteinmetzPoint refStart = solveSteinmetz(
                V_PH_RMS, OMEGA_S, POLE_PAIRS, RS, LLS, LM0, RR1, LLR1, rr2, llr2, 1.0);

        assertTrue(teDouble > 1.25 * teSingle,
                String.format("Double-cage starting torque (%.2f Nm) must significantly exceed single-cage (%.2f Nm)",
                        teDouble, teSingle));
        assertTrue(Math.abs(teDouble - refStart.torqueNm()) / refStart.torqueNm() < STEINMETZ_TOL,
                "Double-cage locked-rotor torque must match 2-branch Steinmetz");
        assertTrue(Math.abs(iDouble - refStart.iStatorRms()) / refStart.iStatorRms() < STEINMETZ_TOL,
                "Double-cage locked-rotor current must match 2-branch Steinmetz");

        // Also check low-slip rated operation (s = 0.03)
        final double sRated = 0.03;
        pDouble[InductionMachineParameters.INDEX_OMEGA0] = (1.0 - sRated) * (OMEGA_S / POLE_PAIRS);
        final SimulationResult resDoubleRated = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMC.getTypeNumber(), V_PH_PEAK, pDouble, 5.0e-5, 0.50,
                List.of("IM1.ia", "IM1.Te", "IM1.P_cu_r"));
        final int tailR = (int) (resDoubleRated.getTimeArray().length * 0.80);
        final SteinmetzPoint refRated = solveSteinmetz(
                V_PH_RMS, OMEGA_S, POLE_PAIRS, RS, LLS, LM0, RR1, LLR1, rr2, llr2, sRated);
        final double teRated = meanTail(signal(resDoubleRated, "IM1.Te"), tailR);
        assertTrue(Math.abs(teRated - refRated.torqueNm()) / refRated.torqueNm() < STEINMETZ_TOL,
                "Double-cage rated-slip torque must match 2-branch Steinmetz");
    }

    @Test
    void mainFluxSaturationReducesLmAndRaisesOverVoltageCurrent() {
        final double vOverPeak = 1.35 * V_PH_PEAK;

        final double[] pLin = baseParams();
        pLin[InductionMachineParameters.INDEX_OMEGA0] = OMEGA_S / POLE_PAIRS;
        pLin[InductionMachineParameters.INDEX_SAT_MODE] = InductionMachineParameters.SAT_MODE_LINEAR;

        final double[] pSat = baseParams();
        pSat[InductionMachineParameters.INDEX_OMEGA0] = OMEGA_S / POLE_PAIRS;
        pSat[InductionMachineParameters.INDEX_SAT_MODE] = InductionMachineParameters.SAT_MODE_AUTO; // active on IMSAT
        pSat[InductionMachineParameters.INDEX_PSI_SAT] = 0.90;
        pSat[InductionMachineParameters.INDEX_LM_SAT] = 0.045;

        final SimulationResult resLin = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMA.getTypeNumber(), vOverPeak, pLin, 5.0e-5, 0.60,
                List.of("IM1.ia", "IM1.Lm_eff"));
        final SimulationResult resSat = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber(), vOverPeak, pSat, 5.0e-5, 0.60,
                List.of("IM1.ia", "IM1.Lm_eff", "IM1.psi_m"));

        final int tail = (int) (resSat.getTimeArray().length * 0.80);
        final double iLin = rmsTail(signal(resLin, "IM1.ia"), tail);
        final double iSat = rmsTail(signal(resSat, "IM1.ia"), tail);
        final double lmEffSat = meanTail(signal(resSat, "IM1.Lm_eff"), tail);

        assertTrue(lmEffSat < 0.80 * LM0,
                String.format("Saturated Lm_eff (%.4f H) must drop significantly below Lm0 (%.4f H)", lmEffSat, LM0));
        assertTrue(iSat > 1.15 * iLin,
                String.format("Over-voltage saturated current (%.3f A) must exceed linear (%.3f A) by >15%%", iSat, iLin));
    }

    @Test
    void dolStartupUnderFanLoadThermalScalingAndRollbackParity() {
        final double[] p = baseParams();
        p[InductionMachineParameters.INDEX_INERTIA] = 0.005;
        p[InductionMachineParameters.INDEX_FRICTION] = 0.001;
        p[InductionMachineParameters.INDEX_CORE_LOSS_RC] = 1000.0;
        p[InductionMachineParameters.INDEX_LOAD_TYPE] = 1.0; // Fan load
        p[InductionMachineParameters.INDEX_LOAD_K2] = 1.0e-4;
        p[InductionMachineParameters.INDEX_WINDING_CONN] = WindingConnection.STAR_NEUTRAL.getCode();

        final SimulationResult res = runThreePhaseIm(
                CircuitTypCore.LK_MOTOR_IMA.getTypeNumber(), V_PH_PEAK, p, 5.0e-5, 1.00,
                List.of("IM1.omega_m", "IM1.P_elec", "IM1.P_mech", "IM1.P_cu", "IM1.P_fe", "IM1.slip"));

        final int tail = (int) (res.getTimeArray().length * 0.85);
        final double omegaEnd = meanTail(signal(res, "IM1.omega_m"), tail);
        final double omegaSync = OMEGA_S / POLE_PAIRS;
        assertTrue(omegaEnd > 0.85 * omegaSync && omegaEnd < omegaSync,
                String.format("DOL startup must accelerate near synchronous speed (got %.2f vs sync %.2f rad/s)",
                        omegaEnd, omegaSync));

        final double pElec = meanTail(signal(res, "IM1.P_elec"), tail);
        final double pMech = meanTail(signal(res, "IM1.P_mech"), tail);
        final double pCu = meanTail(signal(res, "IM1.P_cu"), tail);
        final double pFe = meanTail(signal(res, "IM1.P_fe"), tail);
        assertTrue(pCu >= 0.0 && pFe >= 0.0, "Losses must be non-negative");
        final double balanceErr = Math.abs(pElec - (pMech + pCu + pFe)) / Math.max(1.0, Math.abs(pElec));
        assertTrue(balanceErr < ENERGY_TOL,
                String.format("DOL steady-state power balance err=%.2f%% (P_e=%.1f, P_m=%.1f, P_cu=%.1f, P_fe=%.1f)",
                        balanceErr * 100.0, pElec, pMech, pCu, pFe));

        // Thermal scaling check: hotter windings raise resistance & slip
        final double[] pCold = baseParams();
        pCold[InductionMachineParameters.INDEX_OMEGA0] = 0.95 * omegaSync;
        final double[] pHot = pCold.clone();
        pHot[InductionMachineParameters.INDEX_T_STATOR] = 125.0;
        pHot[InductionMachineParameters.INDEX_T_ROTOR] = 125.0;
        final InductionMachineModel mCold = InductionMachineParameters.createModel(
                "Cold", pCold, false, false, SolverType.SOLVER_TRZ);
        final InductionMachineModel mHot = InductionMachineParameters.createModel(
                "Hot", pHot, false, false, SolverType.SOLVER_TRZ);
        assertTrue(mHot.getStatorResistance() > mCold.getStatorResistance() * 1.35,
                "Stator resistance must scale upward at 125 degC");

        // Rollback snapshot parity check
        final double[] iTest = {5.0, -2.5, -2.5};
        final double[] vTest = {150.0, -75.0, -75.0};
        final Object snap = mCold.captureSnapshot();
        mCold.commitStep(iTest, vTest, 5.0e-5, 0.0, 0.0, 0.0);
        final double teAfter = mCold.getSignalValue("Te");
        final double psiAfter = mCold.getSignalValue("psi_m");
        mCold.restoreSnapshot(snap);
        mCold.commitStep(iTest, vTest, 5.0e-5, 0.0, 0.0, 0.0);
        assertEquals(teAfter, mCold.getSignalValue("Te"), 1.0e-12, "Rollback replay Te mismatch");
        assertEquals(psiAfter, mCold.getSignalValue("psi_m"), 1.0e-12, "Rollback replay psi_m mismatch");
    }
}
