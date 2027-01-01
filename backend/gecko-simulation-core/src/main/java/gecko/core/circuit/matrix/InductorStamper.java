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
package gecko.core.circuit.matrix;

import gecko.core.allg.SolverType;

/**
 * Matrix stamper implementation for inductor components.
 *
 * An inductor L between nodes x and y is modeled using the companion model
 * of the configured integration method, matching the b-vector history terms
 * of {@code MatrixSolver.buildVectorB}:
 * <ul>
 *   <li>Backward Euler: G = dt/L</li>
 *   <li>Trapezoidal: G = dt/(2L)</li>
 *   <li>Gear-Shichman (BDF2): G = 2dt/(3L)</li>
 * </ul>
 *
 * Using Backward Euler integration:
 *   v(t) = L * (i(t) - i(t-dt)) / dt
 *   i(t) = i(t-dt) + (dt/L) * v(t)
 *   i(t) = (dt/L) * v(t) + i_prev
 *
 * This gives an equivalent conductance G = dt/L and a current source I = i_prev.
 *
 * A matrix stamps (conductance):
 * - a[x][x] += dt/L
 * - a[y][y] += dt/L
 * - a[x][y] -= dt/L
 * - a[y][x] -= dt/L
 *
 * B vector stamps (history current source):
 * - b[x] += i_prev
 * - b[y] -= i_prev
 *
 * Current through inductor: I = G * (Vx - Vy) + I_prev
 *
 * GUI-free version for use in headless simulation core.
 */
public class InductorStamper implements IMatrixStamper {

    /** Minimum inductance to avoid numerical issues */
    private static final double MIN_INDUCTANCE = 1e-15;

    /** Index for inductance in parameter array */
    private static final int PARAM_INDUCTANCE = 0;

    /** Index for previous current in previousValues array */
    private static final int PREV_CURRENT = 0;

    /** Index for previous voltage in previousValues array */
    private static final int PREV_VOLTAGE = 1;

    /** TR-BDF2 stage split parameter gamma = 2 - sqrt(2). */
    private static final double TRBDF2_GAMMA = 2.0 - Math.sqrt(2.0);

    /** Companion-model factor of the configured integration method (G = factor * dt/L). */
    private final double companionFactor;

    /**
     * Creates a backward-Euler inductor stamper.
     */
    public InductorStamper() {
        this(SolverType.SOLVER_BE);
    }

    /**
     * Creates an inductor stamper for the given integration method.
     *
     * @param solverType integration method whose companion model is stamped
     */
    public InductorStamper(final SolverType solverType) {
        this.companionFactor = switch (solverType) {
            case SOLVER_TRZ -> 0.5;
            case SOLVER_GS -> 2.0 / 3.0;
            case SOLVER_TRBDF2 -> 0.5 * TRBDF2_GAMMA;
            default -> 1.0;
        };
    }

    @Override
    public void stampMatrixA(MatrixAccumulator a, int nodeX, int nodeY, int nodeZ,
                             double[] parameter, double dt) {
        stampMatrixA(a, nodeX, nodeY, nodeZ, parameter, dt, companionFactor);
    }

    /**
     * Stamps the inductor conductance into matrix {@code A} using an explicit
     * companion-model factor {@code G = factor * dt / L} (for variable-step BDF2).
     *
     * @param a matrix accumulator
     * @param nodeX first node index
     * @param nodeY second node index
     * @param nodeZ auxiliary node index (unused)
     * @param parameter component parameter array
     * @param dt time step size
     * @param factor companion-model factor multiplying {@code dt / L}
     */
    public void stampMatrixA(MatrixAccumulator a, int nodeX, int nodeY, int nodeZ,
                             double[] parameter, double dt, double factor) {
        double safeInductance = Math.max(parameter[PARAM_INDUCTANCE], MIN_INDUCTANCE);
        double conductance = factor * dt / safeInductance;

        // Stamp the standard two-terminal conductance pattern
        a.add(nodeX, nodeX, conductance);
        a.add(nodeY, nodeY, conductance);
        a.add(nodeX, nodeY, -(conductance));
        a.add(nodeY, nodeX, -(conductance));
    }

    @Override
    public void stampVectorB(double[] b, int nodeX, int nodeY, int nodeZ,
                             double[] parameter, double dt, double time,
                             double[] previousValues) {
        // Get previous current through inductor
        double iPrev = 0.0;
        if (previousValues != null && previousValues.length > PREV_CURRENT) {
            iPrev = previousValues[PREV_CURRENT];
        }

        // History current source: the previous current continues to flow
        // Stamp as current source from node Y to node X
        b[nodeX] += iPrev;
        b[nodeY] -= iPrev;
    }

    @Override
    public double calculateCurrent(double nodeVoltageX, double nodeVoltageY,
                                   double[] parameter, double dt, double previousCurrent) {
        double inductance = Math.max(parameter[PARAM_INDUCTANCE], MIN_INDUCTANCE);
        double conductance = dt / inductance;
        double voltage = nodeVoltageX - nodeVoltageY;

        // i(t) = i_prev + (dt/L) * v(t) = i_prev + G * v(t)
        return previousCurrent + conductance * voltage;
    }

    @Override
    public double getAdmittanceWeight(double inductance, double dt) {
        // Clamp inductance to minimum value
        double safeInductance = Math.max(inductance, MIN_INDUCTANCE);
        return companionFactor * dt / safeInductance;
    }

    /**
     * Calculates the equivalent conductance for trapezoidal integration.
     * For trapezoidal rule: G = dt/(2L)
     *
     * @param inductance the inductance value
     * @param dt time step size
     * @return equivalent conductance for trapezoidal integration
     */
    public double getAdmittanceWeightTrapezoidal(double inductance, double dt) {
        double safeInductance = Math.max(inductance, MIN_INDUCTANCE);
        return dt / (2.0 * safeInductance);
    }

    /**
     * Stamps the B vector for trapezoidal integration.
     * For trapezoidal: I_hist = i_prev + G * v_prev
     *
     * @param b the b vector to stamp into
     * @param nodeX first node index
     * @param nodeY second node index
     * @param nodeZ auxiliary node index (unused)
     * @param parameter component parameters array
     * @param dt time step size
     * @param time current simulation time
     * @param previousValues array containing [i_prev, v_prev]
     */
    public void stampVectorBTrapezoidal(double[] b, int nodeX, int nodeY, int nodeZ,
                                        double[] parameter, double dt, double time,
                                        double[] previousValues) {
        double inductance = Math.max(parameter[PARAM_INDUCTANCE], MIN_INDUCTANCE);
        double conductance = dt / (2.0 * inductance);

        double iPrev = 0.0;
        double vPrev = 0.0;
        if (previousValues != null) {
            if (previousValues.length > PREV_CURRENT) {
                iPrev = previousValues[PREV_CURRENT];
            }
            if (previousValues.length > PREV_VOLTAGE) {
                vPrev = previousValues[PREV_VOLTAGE];
            }
        }

        // For trapezoidal: I_hist = i_prev + G * v_prev
        double historySource = iPrev + conductance * vPrev;

        b[nodeX] += historySource;
        b[nodeY] -= historySource;
    }
}
