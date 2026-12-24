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
package gecko.core.circuit.matrix;

import gecko.core.circuit.parameters.NonlinearReluctanceParameters;

/**
 * Matrix stamper for nonlinear saturating magnetic reluctance elements
 * ({@code NONLIN_REL}, type 52).
 *
 * <p>Uses the Newton-Raphson tangent permeance formulation matching
 * {@code MagneticNetworkSolver}. Slot indices are defined in
 * {@link NonlinearReluctanceParameters}:</p>
 * <ul>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_RM0}: unsaturated reluctance {@code Rm0} [1/H]</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_PHI_SAT}: saturation flux {@code Phi_sat} [Wb] ({@code <= 0} means linear)</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_CURVE_KIND}: curve kind ({@code 0=FROELICH, 1=TANH, 2=ARCTANGENT, 3=PIECEWISE_LINEAR})</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_MU_R_SAT}: saturated permeability ratio {@code mu_r_sat} for piecewise-linear</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_EFF_RELUCTANCE}: runtime effective tangent reluctance {@code 1 / P_diff}</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_COMPANION_FLUX}: runtime Newton companion offset flux {@code Phi(Fk) - P_diff * Fk}</li>
 *   <li>{@link NonlinearReluctanceParameters#INDEX_LAST_MMF}: last converged MMF drop {@code Fk}</li>
 * </ul>
 */
public class NonlinearReluctanceStamper implements IMatrixStamper {

    @Override
    public void stampMatrixA(MatrixAccumulator a, int nodeX, int nodeY, int nodeZ,
                             double[] parameter, double dt) {
        double rEff = resolveEffectiveReluctance(parameter);
        double conductance = 1.0 / Math.max(rEff, NonlinearReluctanceParameters.MIN_RELUCTANCE);

        a.add(nodeX, nodeX, conductance);
        a.add(nodeY, nodeY, conductance);
        a.add(nodeX, nodeY, -conductance);
        a.add(nodeY, nodeX, -conductance);
    }

    @Override
    public void stampVectorB(double[] b, int nodeX, int nodeY, int nodeZ,
                             double[] parameter, double dt, double time,
                             double[] previousValues) {
        // Companion flux offset INDEX_COMPANION_FLUX is stamped by MatrixSolver.buildVectorB
    }

    @Override
    public double calculateCurrent(double nodeVoltageX, double nodeVoltageY,
                                   double[] parameter, double dt, double previousCurrent) {
        double rEff = resolveEffectiveReluctance(parameter);
        double iComp = (parameter != null
                && parameter.length > NonlinearReluctanceParameters.INDEX_COMPANION_FLUX
                && Double.isFinite(parameter[NonlinearReluctanceParameters.INDEX_COMPANION_FLUX]))
                ? parameter[NonlinearReluctanceParameters.INDEX_COMPANION_FLUX] : 0.0;
        return (nodeVoltageX - nodeVoltageY)
                / Math.max(rEff, NonlinearReluctanceParameters.MIN_RELUCTANCE) + iComp;
    }

    @Override
    public double getAdmittanceWeight(double parameterValue, double dt) {
        return 1.0 / Math.max(parameterValue, NonlinearReluctanceParameters.MIN_RELUCTANCE);
    }

    private static double resolveEffectiveReluctance(double[] parameter) {
        if (parameter != null
                && parameter.length > NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE
                && Double.isFinite(parameter[NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE])
                && parameter[NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE] > 0.0) {
            return parameter[NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE];
        }
        if (parameter != null
                && parameter.length > NonlinearReluctanceParameters.INDEX_RM0
                && Double.isFinite(parameter[NonlinearReluctanceParameters.INDEX_RM0])
                && parameter[NonlinearReluctanceParameters.INDEX_RM0] > 0.0) {
            return parameter[NonlinearReluctanceParameters.INDEX_RM0];
        }
        return NonlinearReluctanceParameters.DEFAULT_RM0;
    }
}
