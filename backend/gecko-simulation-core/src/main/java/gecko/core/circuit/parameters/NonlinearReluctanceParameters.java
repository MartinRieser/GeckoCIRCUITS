/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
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
package gecko.core.circuit.parameters;

import gecko.core.magnetic.NonlinearReluctance;
import gecko.core.magnetic.NonlinearReluctance.CurveKind;

/**
 * Parameter slot layout and shared model helpers for nonlinear saturating
 * magnetic reluctance elements ({@code NONLIN_REL}, type 52).
 */
public final class NonlinearReluctanceParameters {

    /** Unsaturated small-signal reluctance {@code Rm0} [1/H], index 0. */
    public static final int INDEX_RM0 = 0;

    /** Saturation flux magnitude {@code Phi_sat} [Wb] ({@code <= 0} means linear), index 1. */
    public static final int INDEX_PHI_SAT = 1;

    /** Curve kind selector ({@code 0=FROELICH, 1=TANH, 2=ARCTANGENT, 3=PIECEWISE_LINEAR}), index 2. */
    public static final int INDEX_CURVE_KIND = 2;

    /** Saturated permeability ratio {@code mu_r_sat} for piecewise-linear curves, index 3. */
    public static final int INDEX_MU_R_SAT = 3;

    /** Runtime effective tangent reluctance {@code 1 / P_diff} [1/H], index 10. */
    public static final int INDEX_EFF_RELUCTANCE = 10;

    /** Runtime Newton-Raphson companion flux offset {@code Phi(Fk) - P_diff * Fk} [Wb], index 11. */
    public static final int INDEX_COMPANION_FLUX = 11;

    /** Last converged MMF drop {@code Fk} [A-turns], index 12. */
    public static final int INDEX_LAST_MMF = 12;

    /** Saved flux value {@code Phi} [Wb], index 13. */
    public static final int INDEX_SAVED_FLUX = 13;

    /** Default unsaturated reluctance [1/H]. */
    public static final double DEFAULT_RM0 = 1.0;

    /** Default saturated permeability ratio for piecewise-linear saturation. */
    public static final double DEFAULT_MU_R_SAT = 1000.0;

    /** Lower bound preventing division by zero when inverting reluctance [1/H]. */
    public static final double MIN_RELUCTANCE = 1e-12;

    private NonlinearReluctanceParameters() {
        // Constant container - not instantiable
    }

    /**
     * Maps the numeric curve selector stored in {@link #INDEX_CURVE_KIND} to its
     * {@link CurveKind} enum value, defaulting to {@link CurveKind#FROELICH}.
     *
     * @param code numeric selector from parameter slot 2
     * @return matching {@link CurveKind}
     */
    public static CurveKind curveKindFromCode(final double code) {
        final int kindCode = Double.isFinite(code) ? (int) Math.round(code) : 0;
        return switch (kindCode) {
            case 1 -> CurveKind.TANH;
            case 2 -> CurveKind.ARCTANGENT;
            case 3 -> CurveKind.PIECEWISE_LINEAR;
            default -> CurveKind.FROELICH;
        };
    }

    /**
     * Constructs a {@link NonlinearReluctance} model from a component parameter
     * array, or returns {@code null} when the element is linear or has invalid
     * parameters ({@code Rm0 <= 0} or {@code Phi_sat <= 0}).
     *
     * @param params component parameter array
     * @return configured {@link NonlinearReluctance}, or {@code null} if linear/invalid
     */
    public static NonlinearReluctance createModel(final double[] params) {
        if (params == null || params.length <= INDEX_PHI_SAT) {
            return null;
        }
        final double rm0 = params[INDEX_RM0];
        final double phiSat = params[INDEX_PHI_SAT];
        if (!Double.isFinite(rm0) || rm0 <= 0.0 || !Double.isFinite(phiSat) || phiSat <= 0.0) {
            return null;
        }
        final CurveKind kind = (params.length > INDEX_CURVE_KIND)
                ? curveKindFromCode(params[INDEX_CURVE_KIND])
                : CurveKind.FROELICH;
        final double muRSat = (params.length > INDEX_MU_R_SAT
                && Double.isFinite(params[INDEX_MU_R_SAT])
                && params[INDEX_MU_R_SAT] > 1.0)
                ? params[INDEX_MU_R_SAT]
                : DEFAULT_MU_R_SAT;
        return NonlinearReluctance.of(kind, 1.0 / rm0, phiSat, muRSat);
    }
}
