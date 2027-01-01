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

import gecko.core.allg.SolverType;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.simulation.solver.SolverConstants;

/**
 * Matrix stamper implementation for coupled inductors ({@code LK_LKOP2}) and
 * reluctance-network windings ({@code REL_INDUCTOR}).
 *
 * <p>A coupled inductor branch is formulated in MNA with a dedicated branch through-current
 * variable {@code nodeZ}, producing KCL contributions at terminals X and Y, and a branch
 * constitutive relation {@code v(X) - v(Y) - (L/dt)*i = history} at equation row Z.</p>
 *
 * @author GeckoCIRCUITS Core Team
 */
public final class CoupledInductorStamper implements IMatrixStamper {

    /** TR-BDF2 stage split parameter gamma = 2 - sqrt(2). */
    private static final double TRBDF2_GAMMA = 2.0 - Math.sqrt(2.0);

    private final SolverType solverType;

    /**
     * Constructs a coupled inductor stamper for the given solver numerical integration method.
     *
     * @param solverType the numerical integration method (BE, TRZ, GS)
     */
    public CoupledInductorStamper(final SolverType solverType) {
        this.solverType = solverType != null ? solverType : SolverType.SOLVER_BE;
    }

    /**
     * Constructs a coupled inductor stamper defaulting to Backward Euler.
     */
    public CoupledInductorStamper() {
        this(SolverType.SOLVER_BE);
    }

    @Override
    public void stampMatrixA(final MatrixAccumulator a, final int nodeX, final int nodeY, final int nodeZ,
                             final double[] parameter, final double dt) {
        final double factor = switch (solverType) {
            case SOLVER_TRZ -> 2.0;
            case SOLVER_GS -> 1.5;
            case SOLVER_TRBDF2 -> 2.0 / TRBDF2_GAMMA;
            default -> 1.0;
        };
        stampMatrixA(a, nodeX, nodeY, nodeZ, parameter, dt, factor);
    }

    /**
     * Stamps the coupled inductor branch into matrix {@code A} using an explicit
     * companion factor {@code -factor * L / dt} (for variable-step BDF2).
     *
     * @param a matrix accumulator
     * @param nodeX first terminal node index
     * @param nodeY second terminal node index
     * @param nodeZ branch-current MNA variable index
     * @param parameter component parameter array
     * @param dt time step size
     * @param factor positive companion factor multiplying {@code L / dt}
     */
    public void stampMatrixA(final MatrixAccumulator a, final int nodeX, final int nodeY, final int nodeZ,
                             final double[] parameter, final double dt, final double factor) {
        final double inductance = parameter[InductorParameters.INDEX_INDUCTANCE];
        parameter[InductorParameters.INDEX_EFFECTIVE_L] = inductance;

        // KCL contributions (columns) and branch voltage equation (rows)
        a.add(nodeX, nodeZ, 1.0);
        a.add(nodeY, nodeZ, -(1.0));
        a.add(nodeZ, nodeX, 1.0);
        a.add(nodeZ, nodeY, -(1.0));

        a.add(nodeZ, nodeZ, -factor * inductance / dt);
    }

    @Override
    public void stampVectorB(final double[] b, final int nodeX, final int nodeY, final int nodeZ,
                             final double[] parameter, final double dt, final double time,
                             final double[] previousValues) {
        // Handled via nodeZ history equation row in MNA
    }

    @Override
    public double calculateCurrent(final double nodeVoltageX, final double nodeVoltageY,
                                   final double[] parameter, final double dt, final double previousCurrent) {
        return previousCurrent;
    }

    @Override
    public double getAdmittanceWeight(final double parameterValue, final double dt) {
        final double safeL = Math.max(parameterValue, SolverConstants.FAST_NULL_L);
        return dt / safeL;
    }
}
