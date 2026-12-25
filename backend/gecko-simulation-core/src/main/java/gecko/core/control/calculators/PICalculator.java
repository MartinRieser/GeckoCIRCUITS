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
 * Proportional-Integral (PI) controller {@code y = Kp * x + Ki * integral(x dt)}
 * using trapezoidal integration.
 *
 * <p>Supports optional output saturation limits {@code [yMin, yMax]},
 * conditional-integration anti-windup clamping (freezing integration whenever the
 * output saturates and the error pushes further into saturation), and optional
 * discrete zero-order-hold (ZOH) execution at {@code sampleFreqHz}.</p>
 */
public final class PICalculator extends AbstractControlCalculatable implements InitializableAtSimulationStart {

    /** Anti-windup disabled (output may still clamp when limits are active). */
    public static final int ANTI_WINDUP_NONE = 0;
    /** Conditional-integration clamping (default when output limits are configured). */
    public static final int ANTI_WINDUP_CLAMP = 1;

    private static final double TRAPEZOIDAL_WEIGHT = 0.5;
    private static final double TIMING_EPS_FRACTION = 1.0e-9;

    private double _r0;
    private double _a1;
    private final double yMin;
    private final double yMax;
    private final boolean limitsEnabled;
    private final int antiWindupMode;
    private final double samplePeriod;

    private double y1alt = 0.0;
    private double xalt = 0.0;
    private double y11 = -1.0;
    private double dtAccum = 0.0;
    private boolean firstSample = true;
    private double heldOutput = 0.0;

    /**
     * Creates a classic unlimited continuous-time PI controller.
     *
     * @param r0 proportional gain {@code Kp}
     * @param a1 integral gain {@code Ki = Kp / Ti}
     */
    public PICalculator(final double r0, final double a1) {
        this(r0, a1, 0.0, 0.0, ANTI_WINDUP_NONE, 0.0);
    }

    /**
     * Creates a PI controller with optional output saturation, anti-windup, and discrete ZOH rate.
     *
     * @param r0 proportional gain {@code Kp}
     * @param a1 integral gain {@code Ki = Kp / Ti}
     * @param yMin lower output saturation limit (ignored unless {@code yMax > yMin})
     * @param yMax upper output saturation limit (ignored unless {@code yMax > yMin})
     * @param antiWindupMode {@link #ANTI_WINDUP_CLAMP} to freeze integrator on saturation, or {@link #ANTI_WINDUP_NONE}
     * @param sampleFreqHz discrete update frequency [Hz] ({@code <= 0} runs continuously every step)
     */
    public PICalculator(final double r0,
                        final double a1,
                        final double yMin,
                        final double yMax,
                        final int antiWindupMode,
                        final double sampleFreqHz) {
        super(1, 1);
        this._r0 = r0;
        this._a1 = a1;
        this.limitsEnabled = Double.isFinite(yMin) && Double.isFinite(yMax) && yMax > yMin;
        this.yMin = yMin;
        this.yMax = yMax;
        this.antiWindupMode = antiWindupMode;
        this.samplePeriod = (Double.isFinite(sampleFreqHz) && sampleFreqHz > 0.0)
                ? 1.0 / sampleFreqHz : 0.0;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        y1alt = 0.0;
        xalt = 0.0;
        dtAccum = 0.0;
        firstSample = true;
        heldOutput = 0.0;
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double x = _inputSignal[0][0];
        final double dtEff;
        if (samplePeriod > 0.0) {
            if (firstSample) {
                // Fire on the first simulation step over exactly one sample period;
                // do not add the solver deltaT on top of it.
                firstSample = false;
                dtEff = samplePeriod;
                dtAccum = 0.0;
            } else {
                dtAccum += Math.max(0.0, deltaT);
                if (dtAccum + samplePeriod * TIMING_EPS_FRACTION < samplePeriod) {
                    _outputSignal[0][0] = heldOutput;
                    return;
                }
                dtEff = dtAccum;
                dtAccum = 0.0;
            }
        } else {
            dtEff = deltaT;
        }

        final double intCandidate = y1alt + TRAPEZOIDAL_WEIGHT * _a1 * dtEff * (x + xalt);
        final double uUnsat = intCandidate + _r0 * x;
        final double uOut;
        if (limitsEnabled) {
            uOut = Math.max(yMin, Math.min(yMax, uUnsat));
            final boolean satHigh = uUnsat > yMax && intCandidate > y1alt;
            final boolean satLow = uUnsat < yMin && intCandidate < y1alt;
            if (antiWindupMode == ANTI_WINDUP_CLAMP && (satHigh || satLow)) {
                y11 = y1alt; // conditional integration freeze
            } else {
                y11 = intCandidate;
            }
        } else {
            uOut = uUnsat;
            y11 = intCandidate;
        }

        _outputSignal[0][0] = uOut;
        heldOutput = uOut;
        xalt = x;
        y1alt = y11;
    }

    /** Sets the integral time constant {@code T_i} [s] ({@code <= 0} selects P-only control). */
    public void setA1(final double a1) {
        _a1 = a1;
    }

    /** Sets the proportional gain {@code K_p}. */
    public void setR0(final double r0) {
        _r0 = r0;
    }

    /** Returns the configured lower output saturation limit. */
    public double getYMin() {
        return yMin;
    }

    /** Returns the configured upper output saturation limit. */
    public double getYMax() {
        return yMax;
    }

    /** Returns {@code true} if output saturation limits and anti-windup are enabled. */
    public boolean isLimitsEnabled() {
        return limitsEnabled;
    }
}
