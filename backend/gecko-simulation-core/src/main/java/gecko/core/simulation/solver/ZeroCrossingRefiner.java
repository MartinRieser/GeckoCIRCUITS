/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.simulation.solver;

/**
 * Pure utility for sub-step zero-crossing root localization of continuous monitor signals.
 *
 * @apiNote Standalone experimental/building-block solver utility for sub-step
 *          event localization. It is not yet wired into the default MNA loop.
 */
public final class ZeroCrossingRefiner {

    private static final double BRACKET_TOLERANCE = 1e-12;
    private static final int MAX_ITERATIONS = 20;

    private ZeroCrossingRefiner() {
        // Utility class
    }

    /**
     * Returns {@code true} if both samples are finite and represent either a strict
     * sign change or a nonzero-to-zero landing at {@code f1}.
     *
     * @param f0 signal value at start of step
     * @param f1 signal value at end of step
     * @return {@code true} when a zero crossing occurred on {@code (t0, t1]}
     */
    public static boolean hasSignChange(final double f0, final double f1) {
        if (!Double.isFinite(f0) || !Double.isFinite(f1)) {
            return false;
        }
        return (f0 > 0.0 && f1 < 0.0)
                || (f0 < 0.0 && f1 > 0.0)
                || (f0 != 0.0 && f1 == 0.0);
    }

    /**
     * Computes an overflow-safe linear-interpolation zero-crossing fraction in {@code [0, 1]}.
     *
     * @param f0 signal value at start of step
     * @param f1 signal value at end of step
     * @return fraction {@code s = |f0| / (|f0| + |f1|)} clamped to {@code [0, 1]},
     *         or {@code Double.NaN} if there is no valid sign change
     */
    public static double linearFraction(final double f0, final double f1) {
        if (!hasSignChange(f0, f1)) {
            return Double.NaN;
        }
        if (f1 == 0.0) {
            return 1.0;
        }
        final double a = Math.abs(f0);
        final double b = Math.abs(f1);
        final double maxAbs = Math.max(a, b);
        final double na = a / maxAbs;
        final double nb = b / maxAbs;
        return clampUnit(na / (na + nb));
    }

    /**
     * Localizes a zero crossing on {@code [t0, t1]} using cubic Hermite interpolation
     * solved with a safeguarded bracketed Illinois (secant-bisection) method.
     *
     * <p>Falls back cleanly to {@link #linearFraction(double, double)} if endpoint
     * derivatives are non-finite or the Hermite evaluation becomes non-finite.
     *
     * @param t0 step start time
     * @param t1 step end time ({@code > t0})
     * @param f0 signal value at {@code t0}
     * @param f1 signal value at {@code t1}
     * @param df0 time derivative {@code df/dt} at {@code t0}
     * @param df1 time derivative {@code df/dt} at {@code t1}
     * @return localized crossing time in {@code [t0, t1]}, or {@code Double.NaN} if inputs
     *         are invalid or have no sign change
     */
    public static double hermiteCrossingTime(final double t0, final double t1,
                                             final double f0, final double f1,
                                             final double df0, final double df1) {
        if (!Double.isFinite(t0) || !Double.isFinite(t1) || t1 <= t0 || !hasSignChange(f0, f1)) {
            return Double.NaN;
        }
        if (f1 == 0.0) {
            return t1;
        }
        final double dt = t1 - t0;
        final double linearFrac = linearFraction(f0, f1);
        if (!Double.isFinite(df0) || !Double.isFinite(df1)) {
            return clampRange(t0 + linearFrac * dt, t0, t1);
        }

        final double m0 = df0 * dt;
        final double m1 = df1 * dt;
        if (!Double.isFinite(m0) || !Double.isFinite(m1)) {
            return clampRange(t0 + linearFrac * dt, t0, t1);
        }

        double lo = 0.0;
        double hi = 1.0;
        double flo = f0;
        double fhi = f1;
        int side = 0;

        for (int iter = 0; iter < MAX_ITERATIONS && (hi - lo) > BRACKET_TOLERANCE; iter++) {
            final double denom = fhi - flo;
            double c;
            if (denom == 0.0 || !Double.isFinite(denom)) {
                c = 0.5 * (lo + hi);
            } else {
                c = lo - flo * (hi - lo) / denom;
                if (!Double.isFinite(c) || c <= lo || c >= hi) {
                    c = 0.5 * (lo + hi);
                }
            }

            final double fc = evalHermite(c, f0, f1, m0, m1);
            if (!Double.isFinite(fc)) {
                return clampRange(t0 + linearFrac * dt, t0, t1);
            }
            if (fc == 0.0) {
                return clampRange(t0 + c * dt, t0, t1);
            }

            if ((fc > 0.0) == (flo > 0.0)) {
                lo = c;
                flo = fc;
                if (side == -1) {
                    fhi *= 0.5;
                }
                side = -1;
            } else {
                hi = c;
                fhi = fc;
                if (side == 1) {
                    flo *= 0.5;
                }
                side = 1;
            }
        }

        final double s = clampUnit(0.5 * (lo + hi));
        return clampRange(t0 + s * dt, t0, t1);
    }

    /**
     * Returns a linearly refined step width clamped to {@code [minFloor, dt]}.
     *
     * @param dt nominal step width
     * @param f0 signal value at start of step
     * @param f1 signal value at end of step
     * @param minFloor minimum allowed step width
     * @return clamped refined step width
     */
    public static double refineStepWidth(final double dt, final double f0,
                                         final double f1, final double minFloor) {
        if (!Double.isFinite(dt) || dt <= 0.0) {
            return (Double.isFinite(minFloor) && minFloor > 0.0) ? minFloor : 0.0;
        }
        final double floor = (Double.isFinite(minFloor) && minFloor > 0.0)
                ? Math.min(minFloor, dt)
                : 0.0;
        final double frac = linearFraction(f0, f1);
        if (!Double.isFinite(frac)) {
            return dt;
        }
        return clampRange(frac * dt, floor, dt);
    }

    private static double evalHermite(final double s, final double f0, final double f1,
                                      final double m0, final double m1) {
        final double om = 1.0 - s;
        final double s2 = s * s;
        final double om2 = om * om;
        final double h00 = (1.0 + 2.0 * s) * om2;
        final double h10 = s * om2;
        final double h01 = s2 * (3.0 - 2.0 * s);
        final double h11 = s2 * (s - 1.0);
        return h00 * f0 + h10 * m0 + h01 * f1 + h11 * m1;
    }

    private static double clampUnit(final double v) {
        if (v < 0.0) {
            return 0.0;
        }
        if (v > 1.0) {
            return 1.0;
        }
        return v;
    }

    private static double clampRange(final double v, final double min, final double max) {
        if (v < min) {
            return min;
        }
        if (v > max) {
            return max;
        }
        return v;
    }
}
