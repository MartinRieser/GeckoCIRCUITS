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
import gecko.core.io.CircuitModel;

import java.util.Map;

/**
 * Shared parameter-array extraction and defensive numeric lookup helpers used by
 * all electric machine parameter classes ({@link PmsmParameters},
 * {@link SynchronousMachineParameters}, {@link InductionMachineParameters}, and
 * {@link DcMachineParameters}).
 */
public final class MachineParameterUtils {

    private MachineParameterUtils() {
    }

    /**
     * Merges raw numeric parameter slots with named {@code param0..paramN} overrides
     * from a parsed {@link CircuitModel.ComponentData}.
     *
     * @param comp      parsed schematic component data (may be {@code null})
     * @param minLength minimum length of the returned parameter array
     * @return merged parameter array of at least {@code minLength} elements
     */
    public static double[] extractArray(final CircuitModel.ComponentData comp, final int minLength) {
        final double[] raw = comp != null ? comp.getRawParameters() : null;
        final double[] out = new double[Math.max(minLength, raw != null ? raw.length : 0)];
        // Missing trailing slots must stay "unset" (NaN) so documented defaults
        // apply instead of silently turning into zero.
        java.util.Arrays.fill(out, Double.NaN);
        if (raw != null) {
            System.arraycopy(raw, 0, out, 0, raw.length);
        }
        if (comp != null && comp.getParameters() != null) {
            final Map<String, Object> map = comp.getParameters();
            for (int i = 0; i < out.length; i++) {
                final Object val = map.get("param" + i);
                if (val instanceof Number n && Double.isFinite(n.doubleValue())) {
                    out[i] = n.doubleValue();
                }
            }
        }
        return out;
    }

    /**
     * Reads a finite numeric value from a parameter array, returning {@code def}
     * if the array is {@code null}, too short, or contains {@code NaN}/{@code Infinity}.
     *
     * @param p   parameter array (may be {@code null})
     * @param idx zero-based parameter slot index
     * @param def fallback default value
     * @return finite value at {@code idx}, or {@code def}
     */
    public static double getFinite(final double[] p, final int idx, final double def) {
        if (p == null || idx < 0 || idx >= p.length || !Double.isFinite(p[idx])) {
            return def;
        }
        return p[idx];
    }

    /**
     * Reads a strictly positive ({@code > 0}) finite value from a parameter array,
     * returning {@code def} otherwise.
     *
     * @param p   parameter array (may be {@code null})
     * @param idx zero-based parameter slot index
     * @param def fallback default value
     * @return strictly positive value at {@code idx}, or {@code def}
     */
    public static double getPos(final double[] p, final int idx, final double def) {
        final double v = getFinite(p, idx, def);
        return v > 0.0 ? v : def;
    }

    /**
     * Reads a non-negative ({@code >= 0}) finite value from a parameter array,
     * returning {@code def} otherwise.
     *
     * @param p   parameter array (may be {@code null})
     * @param idx zero-based parameter slot index
     * @param def fallback default value
     * @return non-negative value at {@code idx}, or {@code def}
     */
    public static double getNonNeg(final double[] p, final int idx, final double def) {
        final double v = getFinite(p, idx, def);
        return v >= 0.0 ? v : def;
    }

    /**
     * Time derivative of a nonlinear inductive residual flux using the same
     * integration stencil as the stamped {@code LK_L} base inductance:
     * backward Euler, trapezoidal (first step falls back to backward Euler), or
     * Gear-Shichman BDF2 (first step falls back to backward Euler).
     *
     * @param psiNow   residual flux at the current step
     * @param psiPrev  residual flux at the previous step
     * @param psiPrev2 residual flux two steps ago (used by GS)
     * @param prevEmf  previously computed residual EMF (used by TRZ)
     * @param dt       timestep [s]
     * @param solverType active MNA solver
     * @param hasPrevPrev true once at least one prior step has been committed
     * @return residual inductive EMF [V]
     */
    public static double residualFluxDerivative(final double psiNow,
                                                final double psiPrev,
                                                final double psiPrev2,
                                                final double prevEmf,
                                                final double dt,
                                                final SolverType solverType,
                                                final boolean hasPrevPrev) {
        if (solverType == SolverType.SOLVER_TRZ && hasPrevPrev) {
            return 2.0 * (psiNow - psiPrev) / dt - prevEmf;
        }
        if (solverType == SolverType.SOLVER_GS && hasPrevPrev) {
            return (1.5 * psiNow - 2.0 * psiPrev + 0.5 * psiPrev2) / dt;
        }
        return (psiNow - psiPrev) / dt;
    }
}
