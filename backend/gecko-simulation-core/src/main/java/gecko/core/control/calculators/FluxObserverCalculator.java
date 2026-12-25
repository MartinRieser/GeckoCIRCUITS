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
package gecko.core.control.calculators;

/**
 * Native graphical nonlinear active flux observer with normalized cross-product
 * Phase-Locked Loop ({@code CTRL_FLUX_OBSERVER}, type {@code 1065}).
 *
 * <p>Eliminates the need for Script blocks in sensorless PMSM and induction-motor
 * FOC drives. Supports two distinct observer modes:</p>
 * <ul>
 *   <li>{@link #MODE_PMSM_ORTEGA} ({@code 0}): Ortega nonlinear active flux observer
 *       tracking {@code eta = psi_s - Ls_est * i_s} against {@code psi_m_est}.</li>
 *   <li>{@link #MODE_ASM_ROTOR_FLUX} ({@code 1}): Drift-stabilized voltage-model rotor
 *       flux observer computing scaled rotor flux {@code psi_r = (Lr / Lm) * (psi_s - sigma*Ls * i_s)}
 *       with low-pass DC drift cancellation toward {@code psi_r_nom / (Lr / Lm)}.</li>
 * </ul>
 *
 * <p><strong>Inputs (7):</strong> {@code [i_a, i_b, i_c, u0, u1, u2, v_dc]} where
 * {@code u0..u2} are duty cycles {@code [d_u, d_v, d_w]} when {@code voltageInputMode = 0},
 * or direct phase voltages {@code [v_a, v_b, v_c]} when {@code voltageInputMode = 1}.</p>
 * <p><strong>Outputs (4):</strong> {@code [theta_est, w_est, psi_alpha, psi_beta]}.</p>
 */
public final class FluxObserverCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart {

    /** Ortega nonlinear active flux observer for PMSM / IPMSM. */
    public static final int MODE_PMSM_ORTEGA = 0;
    /** Drift-stabilized voltage-model rotor flux observer for ASM. */
    public static final int MODE_ASM_ROTOR_FLUX = 1;

    /** Voltage inputs {@code u0..u2} are normalized PWM duty cycles {@code [0..1]} scaled by {@code v_dc}. */
    public static final int VOLTAGE_MODE_DUTIES = 0;
    /** Voltage inputs {@code u0..u2} are direct three-phase voltages {@code [v_a, v_b, v_c]} in Volts. */
    public static final int VOLTAGE_MODE_DIRECT_ABC = 1;

    /** Default {@code L_r / L_m} scaling ratio used in {@link #MODE_ASM_ROTOR_FLUX}. */
    public static final double DEFAULT_LR_LM_RATIO = 1.05;

    private static final int NO_INPUTS = 7;
    private static final int NO_OUTPUTS = 4;
    private static final double INV_SQRT_3 = 1.0 / Math.sqrt(3.0);
    private static final double DAMPING_ZETA = 0.7071067811865476;
    private static final double MIN_FLUX_MAG = 1.0e-4;

    private final int mode;
    private final double rsEst;
    private final double lsEst;
    private final double psiMEst;
    private final double polePairs;
    private final double gamma;
    private final double kpPll;
    private final double kiPll;
    private final int voltageInputMode;
    private final double initAngleRad;
    private final double maxElecSpeedRadS;
    private final double lrLmRatio;

    private double psiSa;
    private double psiSb;
    private double thPll;
    private double wePll;
    private double pllInt;

    /** Creates an observer with default 48 V PMSM Ortega parameters. */
    public FluxObserverCalculator() {
        this(MODE_PMSM_ORTEGA, 0.285, 1.5e-3, 0.045, 4.0, 50000.0, 24.0,
                VOLTAGE_MODE_DUTIES, 0.0, 500.0, DEFAULT_LR_LM_RATIO);
    }

    /** Backward-compatible 10-argument constructor defaulting {@code lrLmRatio} to {@link #DEFAULT_LR_LM_RATIO}. */
    public FluxObserverCalculator(final int mode,
                                  final double rsEst,
                                  final double lsEst,
                                  final double psiMEst,
                                  final double polePairs,
                                  final double gamma,
                                  final double pllBwHz,
                                  final int voltageInputMode,
                                  final double initAngleRad,
                                  final double maxSpeedRadS) {
        this(mode, rsEst, lsEst, psiMEst, polePairs, gamma, pllBwHz,
                voltageInputMode, initAngleRad, maxSpeedRadS, DEFAULT_LR_LM_RATIO);
    }

    /**
     * Creates a flux observer calculator.
     *
     * @param mode {@link #MODE_PMSM_ORTEGA} or {@link #MODE_ASM_ROTOR_FLUX}
     * @param rsEst estimated stator resistance [Ohm]
     * @param lsEst estimated synchronous inductance (PMSM) or transient inductance {@code sigma*Ls} (ASM) [H]
     * @param psiMEst nominal magnet flux (PMSM) or nominal rotor flux (ASM) [Wb]
     * @param polePairs number of magnetic pole pairs
     * @param gamma Ortega nonlinear magnitude correction gain (PMSM), or scaled drift-cancellation rate (ASM)
     * @param pllBwHz PLL natural frequency [Hz]
     * @param voltageInputMode {@link #VOLTAGE_MODE_DUTIES} or {@link #VOLTAGE_MODE_DIRECT_ABC}
     * @param initAngleRad initial electrical angle [rad]
     * @param maxSpeedRadS mechanical speed clamp magnitude [rad/s]
     * @param lrLmRatio {@code L_r / L_m} rotor-flux scaling factor used in {@link #MODE_ASM_ROTOR_FLUX}
     */
    public FluxObserverCalculator(final int mode,
                                  final double rsEst,
                                  final double lsEst,
                                  final double psiMEst,
                                  final double polePairs,
                                  final double gamma,
                                  final double pllBwHz,
                                  final int voltageInputMode,
                                  final double initAngleRad,
                                  final double maxSpeedRadS,
                                  final double lrLmRatio) {
        super(NO_INPUTS, NO_OUTPUTS);
        this.mode = mode == MODE_ASM_ROTOR_FLUX ? MODE_ASM_ROTOR_FLUX : MODE_PMSM_ORTEGA;
        this.rsEst = finiteOr(rsEst, 0.285, 0.0);
        this.lsEst = finiteOr(lsEst, 1.5e-3, 0.0);
        this.psiMEst = finiteOr(psiMEst, 0.045, 1.0e-5);
        this.polePairs = Math.max(1.0, finiteOr(polePairs, 4.0, 1.0));
        this.gamma = finiteOr(gamma, 50000.0, 0.0);
        final double bwHz = Math.max(0.5, finiteOr(pllBwHz, 24.0, 0.5));
        final double wPll = 2.0 * Math.PI * bwHz;
        this.kpPll = 2.0 * DAMPING_ZETA * wPll;
        this.kiPll = wPll * wPll;
        this.voltageInputMode = voltageInputMode == VOLTAGE_MODE_DIRECT_ABC
                ? VOLTAGE_MODE_DIRECT_ABC : VOLTAGE_MODE_DUTIES;
        this.initAngleRad = Double.isFinite(initAngleRad) ? initAngleRad : 0.0;
        final double maxMech = Math.max(1.0, finiteOr(maxSpeedRadS, 500.0, 1.0));
        this.maxElecSpeedRadS = maxMech * this.polePairs;
        this.lrLmRatio = finiteOr(lrLmRatio, DEFAULT_LR_LM_RATIO, 0.5);
        resetState();
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        resetState();
    }

    private void resetState() {
        final double initPsi = mode == MODE_ASM_ROTOR_FLUX ? (psiMEst / lrLmRatio) : psiMEst;
        psiSa = initPsi * Math.cos(initAngleRad);
        psiSb = initPsi * Math.sin(initAngleRad);
        thPll = initAngleRad;
        wePll = 0.0;
        pllInt = 0.0;
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double dt = (Double.isFinite(deltaT) && deltaT > 0.0) ? deltaT : 0.0;
        final double ia = inputOr(0, 0.0);
        final double ib = inputOr(1, 0.0);
        final double ic = inputOr(2, 0.0);
        final double u0 = inputOr(3, 0.0);
        final double u1 = inputOr(4, 0.0);
        final double u2 = inputOr(5, 0.0);
        final double vdcRaw = inputOr(6, 0.0);
        // Never fabricate a fallback bus voltage: an unconnected or 0 V bus produces 0 V applied.
        final double vScale = voltageInputMode == VOLTAGE_MODE_DUTIES
                ? ((Double.isFinite(vdcRaw) && vdcRaw > 0.0) ? vdcRaw : 0.0)
                : 1.0;

        final double vAlpha = (2.0 * u0 - u1 - u2) * (vScale / 3.0);
        final double vBeta = (u1 - u2) * (vScale * INV_SQRT_3);
        final double iAlpha = (2.0 * ia - ib - ic) / 3.0;
        final double iBeta = (ib - ic) * INV_SQRT_3;

        final double obsA;
        final double obsB;
        if (mode == MODE_ASM_ROTOR_FLUX) {
            final double omegaC = Math.max(0.5, Math.min(50.0, gamma * 1.0e-3));
            final double psiRA0 = lrLmRatio * (psiSa - lsEst * iAlpha);
            final double psiRB0 = lrLmRatio * (psiSb - lsEst * iBeta);
            final double mag0 = Math.max(MIN_FLUX_MAG, Math.hypot(psiRA0, psiRB0));
            final double uAlpha = psiRA0 / mag0;
            final double uBeta = psiRB0 / mag0;
            final double psiRef = psiMEst / lrLmRatio;
            psiSa += (vAlpha - rsEst * iAlpha - omegaC * (psiSa - lsEst * iAlpha) + omegaC * psiRef * uAlpha) * dt;
            psiSb += (vBeta - rsEst * iBeta - omegaC * (psiSb - lsEst * iBeta) + omegaC * psiRef * uBeta) * dt;
            obsA = lrLmRatio * (psiSa - lsEst * iAlpha);
            obsB = lrLmRatio * (psiSb - lsEst * iBeta);
        } else {
            double etaA = psiSa - lsEst * iAlpha;
            double etaB = psiSb - lsEst * iBeta;
            final double pm2 = psiMEst * psiMEst;
            final double etaSq = etaA * etaA + etaB * etaB;
            final double err2 = Math.max(-pm2, Math.min(pm2, pm2 - etaSq));
            psiSa += (vAlpha - rsEst * iAlpha + 0.5 * gamma * etaA * err2) * dt;
            psiSb += (vBeta - rsEst * iBeta + 0.5 * gamma * etaB * err2) * dt;
            obsA = psiSa - lsEst * iAlpha;
            obsB = psiSb - lsEst * iBeta;
        }

        final double obsMag = Math.max(MIN_FLUX_MAG, Math.hypot(obsA, obsB));
        final double sinErr = (obsB * Math.cos(thPll) - obsA * Math.sin(thPll)) / obsMag;
        pllInt = clamp(pllInt + kiPll * sinErr * dt, -maxElecSpeedRadS, maxElecSpeedRadS);
        wePll = clamp(kpPll * sinErr + pllInt, -maxElecSpeedRadS, maxElecSpeedRadS);
        thPll += wePll * dt;

        _outputSignal[0][0] = thPll;
        _outputSignal[1][0] = wePll / polePairs;
        _outputSignal[2][0] = obsA;
        _outputSignal[3][0] = obsB;
    }

    private double inputOr(final int idx, final double def) {
        if (idx >= _inputSignal.length || _inputSignal[idx] == null || _inputSignal[idx].length == 0) {
            return def;
        }
        final double v = _inputSignal[idx][0];
        return Double.isFinite(v) ? v : def;
    }

    private static double finiteOr(final double value, final double def, final double minVal) {
        if (!Double.isFinite(value)) {
            return def;
        }
        return Math.max(minVal, value);
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Returns the configured observer mode ({@link #MODE_PMSM_ORTEGA} or {@link #MODE_ASM_ROTOR_FLUX}). */
    public int getMode() {
        return mode;
    }

    /** Returns the configured {@code L_r / L_m} scaling factor for ASM rotor-flux mode. */
    public double getLrLmRatio() {
        return lrLmRatio;
    }

    /** Returns the configured PLL proportional gain. */
    public double getKpPll() {
        return kpPll;
    }

    /** Returns the configured PLL integral gain. */
    public double getKiPll() {
        return kiPll;
    }
}
