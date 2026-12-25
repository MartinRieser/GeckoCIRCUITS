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
 * Pure block-diagram 3-phase Space Vector / Sinusoidal PWM duty-cycle generator
 * ({@code CTRL_SVPWM_DUTY}, type {@code 1063}).
 *
 * <p>Bridges graphical PI / Park / FOC voltage commands directly to
 * {@code CTRL_PWM_3PH} ({@code 1059}) or {@code LK_INV_AVG} ({@code 54}) with
 * zero C or Script code.</p>
 *
 * <p><strong>Inputs (4):</strong> {@code [in0, in1, in2, v_dc]}</p>
 * <ul>
 *   <li>{@code inputMode = 0} (dq + theta_e): {@code [v_d, v_q, theta_e, v_dc]}</li>
 *   <li>{@code inputMode = 1} (alpha-beta): {@code [v_alpha, v_beta, unused, v_dc]}</li>
 *   <li>{@code inputMode = 2} (abc): {@code [v_a, v_b, v_c, v_dc]}</li>
 * </ul>
 * <p><strong>Outputs (5):</strong> {@code [d_u, d_v, d_w, mod_index, overmod]}</p>
 */
public final class SvpwmDutyCalculator extends AbstractControlCalculatable {

    public static final int INPUT_MODE_DQ_THETA = 0;
    public static final int INPUT_MODE_ALPHA_BETA = 1;
    public static final int INPUT_MODE_ABC = 2;

    public static final int SCHEME_SVPWM = 0;
    public static final int SCHEME_SPWM = 1;

    private static final int NO_INPUTS = 4;
    private static final int NO_OUTPUTS = 5;
    private static final double SQRT_3 = Math.sqrt(3.0);
    private static final double INV_SQRT_3 = 1.0 / SQRT_3;
    private static final double HALF_SQRT_3 = 0.5 * SQRT_3;
    private static final double TWO_THIRDS = 2.0 / 3.0;
    private static final double MIN_VDC = 1.0e-6;
    private static final double MIN_MOD_INDEX = 1.0e-3;
    private static final double MAX_MOD_INDEX = 2.0;

    private final int inputMode;
    private final int modScheme;
    private final double maxModIndex;

    public SvpwmDutyCalculator() {
        this(INPUT_MODE_DQ_THETA, SCHEME_SVPWM, 1.0);
    }

    /**
     * Creates a duty-cycle modulator block.
     *
     * @param inputMode {@link #INPUT_MODE_DQ_THETA}, {@link #INPUT_MODE_ALPHA_BETA}, or {@link #INPUT_MODE_ABC}
     * @param modScheme {@link #SCHEME_SVPWM} (min-max zero-sequence injection) or {@link #SCHEME_SPWM}
     * @param maxModIndex maximum linear modulation factor (default {@code 1.0})
     */
    public SvpwmDutyCalculator(final int inputMode, final int modScheme, final double maxModIndex) {
        super(NO_INPUTS, NO_OUTPUTS);
        this.inputMode = (inputMode == INPUT_MODE_ALPHA_BETA || inputMode == INPUT_MODE_ABC)
                ? inputMode : INPUT_MODE_DQ_THETA;
        this.modScheme = (modScheme == SCHEME_SPWM) ? SCHEME_SPWM : SCHEME_SVPWM;
        final double raw = (Double.isFinite(maxModIndex) && maxModIndex > 0.0) ? maxModIndex : 1.0;
        this.maxModIndex = Math.max(MIN_MOD_INDEX, Math.min(MAX_MOD_INDEX, raw));
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double in0 = _inputSignal[0][0];
        final double in1 = _inputSignal[1][0];
        final double in2 = _inputSignal[2][0];
        final double vdc = _inputSignal[3][0];

        if (!Double.isFinite(vdc) || vdc <= MIN_VDC) {
            _outputSignal[0][0] = 0.5;
            _outputSignal[1][0] = 0.5;
            _outputSignal[2][0] = 0.5;
            _outputSignal[3][0] = 0.0;
            _outputSignal[4][0] = 0.0;
            return;
        }

        double vAlpha;
        double vBeta;
        if (inputMode == INPUT_MODE_DQ_THETA) {
            final double ct = Math.cos(in2);
            final double st = Math.sin(in2);
            vAlpha = in0 * ct - in1 * st;
            vBeta = in0 * st + in1 * ct;
        } else if (inputMode == INPUT_MODE_ALPHA_BETA) {
            vAlpha = in0;
            vBeta = in1;
        } else {
            vAlpha = TWO_THIRDS * (in0 - 0.5 * in1 - 0.5 * in2);
            vBeta = INV_SQRT_3 * (in1 - in2);
        }

        final double vMaxBase = (modScheme == SCHEME_SVPWM) ? (vdc * INV_SQRT_3) : (0.5 * vdc);
        final double vMax = vMaxBase * maxModIndex;
        final double mag = Math.hypot(vAlpha, vBeta);
        final boolean overmod = mag > vMax;
        if (overmod && mag > 0.0) {
            final double scale = vMax / mag;
            vAlpha *= scale;
            vBeta *= scale;
        }

        final double va = vAlpha;
        final double vb = -0.5 * vAlpha + HALF_SQRT_3 * vBeta;
        final double vc = -0.5 * vAlpha - HALF_SQRT_3 * vBeta;

        double vZero = 0.0;
        if (modScheme == SCHEME_SVPWM) {
            final double vHi = Math.max(va, Math.max(vb, vc));
            final double vLo = Math.min(va, Math.min(vb, vc));
            vZero = -0.5 * (vHi + vLo);
        }

        _outputSignal[0][0] = clamp01(0.5 + (va + vZero) / vdc);
        _outputSignal[1][0] = clamp01(0.5 + (vb + vZero) / vdc);
        _outputSignal[2][0] = clamp01(0.5 + (vc + vZero) / vdc);
        _outputSignal[3][0] = vMaxBase > 0.0 ? (mag / vMaxBase) : 0.0;
        _outputSignal[4][0] = overmod ? 1.0 : 0.0;
    }

    private static double clamp01(final double v) {
        if (!Double.isFinite(v)) {
            return 0.5;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }
}
