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

/**
 * Heat-pump compressor mechanical load with polytropic pressure-ratio mean torque
 * and <strong>angle-dependent pulsating harmonics</strong> synchronized to shaft angle {@code theta_m}.
 *
 * <p>Governing equation:</p>
 * <pre>
 *   T_L(theta_m, omega_m) = (T_mean(P_cond, P_evap)
 *                            + sum_{k=1..3} A_k * sin(k * theta_m + phi_k))
 *                           * tanh(omega_m / omega_eps)
 *                           + B * omega_m
 * </pre>
 *
 * <p>Single-rotary compressors exhibit a dominant 1×/rev pulsation ({@code A_1}),
 * twin-rotary compressors exhibit a dominant 2×/rev pulsation ({@code A_2}), and
 * scroll compressors exhibit much lower ripple with a dominant 1×/rev component.
 * {@link #auxOutput()} exposes the instantaneous harmonic pulsation torque [N·m].</p>
 */
public final class HeatPumpCompressorLoad implements MechanicalLoadModel {

    /** Default polytropic exponent for common HFC/R32/R290 heat-pump refrigerants. */
    public static final double DEFAULT_POLYTROPIC_GAMMA = 1.2;
    /** Default tanh smoothing width preventing zero-crossing chatter [rad/s]. */
    public static final double DEFAULT_OMEGA_EPS = 0.2;

    /** Compressor mechanical topology presets. */
    public enum CompressorType {
        /** Single-piston rotary compressor (dominant 1×/rev torque pulsation). */
        SINGLE_ROTARY(0),
        /** Twin-piston rotary compressor (dominant 2×/rev torque pulsation). */
        TWIN_ROTARY(1),
        /** Scroll compressor (low torque ripple). */
        SCROLL(2);

        private final int code;

        CompressorType(final int code) {
            this.code = code;
        }

        /** Numeric serialization code stored in parameter slots. */
        public int getCode() {
            return code;
        }

        /** Resolves a {@link CompressorType} from its numeric code (defaults to {@link #SINGLE_ROTARY}). */
        public static CompressorType fromCode(final int code) {
            return switch (code) {
                case 1 -> TWIN_ROTARY;
                case 2 -> SCROLL;
                default -> SINGLE_ROTARY;
            };
        }
    }

    private final CompressorType type;
    private final double baseMeanTorqueNm;
    private final double pressureTorqueCoeff;
    private final double pEvapBar;
    private final double pCondBar;
    private final double polytropicGamma;
    private final double amp1;
    private final double amp2;
    private final double amp3;
    private final double phase1;
    private final double phase2;
    private final double phase3;
    private final double viscousCoeff;
    private final double rotorInertia;

    private double lastPulsationNm;

    /**
     * Creates a fully parameterized heat-pump compressor load.
     *
     * @param type compressor topology identifier
     * @param baseMeanTorqueNm base mean compression torque [N·m]
     * @param pressureTorqueCoeff thermodynamic pressure-ratio torque scale [N·m/bar] (0 uses {@code baseMeanTorqueNm})
     * @param pEvapBar evaporator suction pressure [bar abs]
     * @param pCondBar condenser discharge pressure [bar abs]
     * @param polytropicGamma polytropic compression exponent {@code gamma > 1}
     * @param amp1 1st harmonic (1×/rev) pulsation amplitude [N·m]
     * @param amp2 2nd harmonic (2×/rev) pulsation amplitude [N·m]
     * @param amp3 3rd harmonic (3×/rev) pulsation amplitude [N·m]
     * @param phase1 1st harmonic phase offset [rad]
     * @param phase2 2nd harmonic phase offset [rad]
     * @param phase3 3rd harmonic phase offset [rad]
     * @param viscousCoeff viscous oil/bearing damping [N·m·s/rad]
     * @param rotorInertia additional compressor rotating inertia [kg·m²]
     */
    public HeatPumpCompressorLoad(final CompressorType type,
                                  final double baseMeanTorqueNm,
                                  final double pressureTorqueCoeff,
                                  final double pEvapBar,
                                  final double pCondBar,
                                  final double polytropicGamma,
                                  final double amp1,
                                  final double amp2,
                                  final double amp3,
                                  final double phase1,
                                  final double phase2,
                                  final double phase3,
                                  final double viscousCoeff,
                                  final double rotorInertia) {
        this.type = type != null ? type : CompressorType.SINGLE_ROTARY;
        this.baseMeanTorqueNm = Math.max(0.0, finiteOr(baseMeanTorqueNm, 0.0));
        this.pressureTorqueCoeff = Math.max(0.0, finiteOr(pressureTorqueCoeff, 0.0));
        this.pEvapBar = pEvapBar > 0.0 && Double.isFinite(pEvapBar) ? pEvapBar : 4.0;
        this.pCondBar = pCondBar > 0.0 && Double.isFinite(pCondBar) ? pCondBar : 18.0;
        this.polytropicGamma = (Double.isFinite(polytropicGamma) && polytropicGamma > 1.01)
                ? polytropicGamma : DEFAULT_POLYTROPIC_GAMMA;
        this.amp1 = Math.max(0.0, finiteOr(amp1, 0.0));
        this.amp2 = Math.max(0.0, finiteOr(amp2, 0.0));
        this.amp3 = Math.max(0.0, finiteOr(amp3, 0.0));
        this.phase1 = finiteOr(phase1, 0.0);
        this.phase2 = finiteOr(phase2, 0.0);
        this.phase3 = finiteOr(phase3, 0.0);
        this.viscousCoeff = Math.max(0.0, finiteOr(viscousCoeff, 0.0));
        this.rotorInertia = Math.max(0.0, finiteOr(rotorInertia, 0.0));
    }

    /** Creates a single-rotary compressor preset (dominant 1×/rev pulsation). */
    public static HeatPumpCompressorLoad singleRotary(final double meanTorqueNm, final double pEvapBar, final double pCondBar) {
        return new HeatPumpCompressorLoad(CompressorType.SINGLE_ROTARY, meanTorqueNm, 0.0,
                pEvapBar, pCondBar, DEFAULT_POLYTROPIC_GAMMA,
                meanTorqueNm * 0.85, meanTorqueNm * 0.20, meanTorqueNm * 0.10,
                0.0, 0.0, 0.0, 1.0e-3, 1.5e-3);
    }

    /** Creates a twin-rotary compressor preset (dominant 2×/rev pulsation). */
    public static HeatPumpCompressorLoad twinRotary(final double meanTorqueNm, final double pEvapBar, final double pCondBar) {
        return new HeatPumpCompressorLoad(CompressorType.TWIN_ROTARY, meanTorqueNm, 0.0,
                pEvapBar, pCondBar, DEFAULT_POLYTROPIC_GAMMA,
                meanTorqueNm * 0.10, meanTorqueNm * 0.70, meanTorqueNm * 0.08,
                0.0, 0.0, 0.0, 1.0e-3, 2.0e-3);
    }

    /** Creates a scroll compressor preset (low ripple). */
    public static HeatPumpCompressorLoad scroll(final double meanTorqueNm, final double pEvapBar, final double pCondBar) {
        return new HeatPumpCompressorLoad(CompressorType.SCROLL, meanTorqueNm, 0.0,
                pEvapBar, pCondBar, DEFAULT_POLYTROPIC_GAMMA,
                meanTorqueNm * 0.12, meanTorqueNm * 0.05, meanTorqueNm * 0.02,
                0.0, 0.0, 0.0, 1.0e-3, 2.5e-3);
    }

    /**
     * Computes the polytropic mean compression torque [N·m] for the given discharge pressure scale.
     *
     * @param condPressureScale positive multiplier on {@code pCondBar} (1.0 when unconnected)
     * @return mean compression torque [N·m]
     */
    public double computeMeanTorqueNm(final double condPressureScale) {
        final double effPCond = Math.max(pEvapBar, pCondBar * condPressureScale);
        if (pressureTorqueCoeff <= 0.0 || effPCond <= pEvapBar) {
            return baseMeanTorqueNm;
        }
        final double exp = (polytropicGamma - 1.0) / polytropicGamma;
        final double poly = (polytropicGamma / (polytropicGamma - 1.0))
                * (Math.pow(effPCond / pEvapBar, exp) - 1.0);
        return baseMeanTorqueNm + pressureTorqueCoeff * pEvapBar * poly;
    }

    @Override
    public double computeTorque(final double omegaM, final double thetaM,
                                final double time, final double dt,
                                final double externalSignal) {
        final double condScale = (Double.isFinite(externalSignal) && externalSignal > 0.0)
                ? externalSignal : 1.0;
        final double tMean = computeMeanTorqueNm(condScale);
        final double pulsation = amp1 * Math.sin(thetaM + phase1)
                + amp2 * Math.sin(2.0 * thetaM + phase2)
                + amp3 * Math.sin(3.0 * thetaM + phase3);
        final double dir = Math.tanh(omegaM / DEFAULT_OMEGA_EPS);
        lastPulsationNm = pulsation * dir;
        return (tMean + pulsation) * dir + viscousCoeff * omegaM;
    }

    @Override
    public double additionalInertia() {
        return rotorInertia;
    }

    @Override
    public double auxOutput() {
        return lastPulsationNm;
    }

    /** Latest instantaneous harmonic pulsation torque [N·m]. */
    public double getLastPulsationNm() {
        return lastPulsationNm;
    }

    /** Configured compressor topology. */
    public CompressorType getType() {
        return type;
    }

    private static double finiteOr(final double v, final double fallback) {
        return Double.isFinite(v) ? v : fallback;
    }
}
