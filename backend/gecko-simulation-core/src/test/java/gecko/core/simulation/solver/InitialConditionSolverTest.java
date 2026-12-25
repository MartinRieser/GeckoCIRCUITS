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
package gecko.core.simulation.solver;

import gecko.core.allg.SolverType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InitialConditionSolverTest {

    private InitialConditionSolver solver;
    private MatrixSolver matrixSolver;

    private static final double EPSILON = 1.0e-12;

    @BeforeEach
    void setUp() {
        solver = new InitialConditionSolver(SolverType.SOLVER_BE);
        matrixSolver = new MatrixSolver(SolverType.SOLVER_BE);
    }

    @Test
    void testCapacitorInitialVoltageZeroHonoredEvenWithSavedStateSlots() {
        matrixSolver.initializeMatrices(5, 1, 1);

        SimpleNetList netlist = new SimpleNetList();
        // C with C=2e-5, uC0=0.0 (user set to 0V), but saved state slots 4 and 5 having 5V operating point
        double[] params = new double[]{2.0e-5, 0.0, 0.0, 4.91, 4.91, 0.0};
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, params);

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        // Node 1 should be 0.0 V, NOT 4.91 V from saved state slots
        assertEquals(0.0, matrixSolver.getPALT()[1], EPSILON,
                "0V initial voltage must be honored and not fall back to legacy saved-state operating point");
    }

    @Test
    void testCapacitorInitialVoltageNonZero() {
        matrixSolver.initializeMatrices(5, 1, 1);

        SimpleNetList netlist = new SimpleNetList();
        double[] params = new double[]{2.0e-5, 8.5, 0.0, 4.91, 4.91, 0.0};
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, params);

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        assertEquals(8.5, matrixSolver.getPALT()[1], EPSILON, "Explicit initial voltage must be applied");
    }

    @Test
    void testInductorInitialCurrentZeroHonoredEvenWithSavedStateSlot() {
        matrixSolver.initializeMatrices(5, 1, 1);

        SimpleNetList netlist = new SimpleNetList();
        // L with L=1e-3, iL0=0.0 (user set to 0A), but saved current slot 2 having 4.25A operating point
        double[] params = new double[]{1.0e-3, 0.0, 4.25};
        netlist.addComponent(CircuitTypCore.LK_L, 1, 0, params);

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        // Element current should be 0.0 A, NOT 4.25 A from saved state slot
        assertEquals(0.0, matrixSolver.getIALT()[0], EPSILON,
                "0A initial current must be honored and not fall back to legacy saved-state operating point");
    }

    @Test
    void testInductorInitialCurrentNonZero() {
        matrixSolver.initializeMatrices(5, 1, 1);

        SimpleNetList netlist = new SimpleNetList();
        double[] params = new double[]{1.0e-3, 3.2, 4.25};
        netlist.addComponent(CircuitTypCore.LK_L, 1, 0, params);

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        assertEquals(3.2, matrixSolver.getIALT()[0], EPSILON, "Explicit initial current must be applied");
    }

    @Test
    void setInitialConditionsRejectsNullSolverAndNetlist() {
        SimpleNetList netlist = new SimpleNetList();
        assertThrows(IllegalStateException.class,
                () -> solver.setInitialConditions(null, netlist, SolverType.SOLVER_BE));
        assertThrows(IllegalStateException.class,
                () -> solver.setInitialConditions(matrixSolver, null, SolverType.SOLVER_BE));
    }

    @Test
    void setInitialConditionsZeroesAllHistoryArrays() {
        matrixSolver.initializeMatrices(5, 1, 3);
        Arrays.fill(matrixSolver.getPALT(), 9.0);
        Arrays.fill(matrixSolver.getPALTALT(), 9.0);
        Arrays.fill(matrixSolver.getPALTALTALT(), 9.0);
        Arrays.fill(matrixSolver.getP(), 9.0);
        Arrays.fill(matrixSolver.getIALT(), 9.0);
        Arrays.fill(matrixSolver.getIALTALT(), 9.0);
        Arrays.fill(matrixSolver.getIALTALTALT(), 9.0);

        solver.setInitialConditions(matrixSolver, new SimpleNetList(), SolverType.SOLVER_BE);

        assertArrayEquals(new double[7], matrixSolver.getPALT(), 0.0);
        assertArrayEquals(new double[7], matrixSolver.getPALTALT(), 0.0);
        assertArrayEquals(new double[7], matrixSolver.getPALTALTALT(), 0.0);
        assertArrayEquals(new double[7], matrixSolver.getP(), 0.0);
        assertArrayEquals(new double[3], matrixSolver.getIALT(), 0.0);
        assertArrayEquals(new double[3], matrixSolver.getIALTALT(), 0.0);
        assertArrayEquals(new double[3], matrixSolver.getIALTALTALT(), 0.0);
    }

    @Test
    void restoresCapacitorPotentialsForGroundedFloatingAndOutOfRangeNodes() {
        matrixSolver.initializeMatrices(5, 1, 6);
        SimpleNetList netlist = new SimpleNetList();
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, new double[]{2e-5, 8.5, 0.7});
        netlist.addComponent(CircuitTypCore.TH_CTH, 0, 2, new double[]{1e-3, 4.0, 0.3});
        netlist.addComponent(CircuitTypCore.LK_C, 3, 4, new double[]{1e-5, 3.0, 0.0});
        netlist.addComponent(CircuitTypCore.LK_C, 7, 0, new double[]{1e-5, 9.0});
        netlist.addComponent(CircuitTypCore.LK_C, 0, 7, new double[]{1e-5, 9.0});
        netlist.addComponent(CircuitTypCore.LK_C, 7, 1, new double[]{1e-5, 9.0});

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        double[] expected = {0.0, 8.5, -4.0, 3.0, 0.0, 0.0, 0.0};
        assertArrayEquals(expected, matrixSolver.getPALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getPALTALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getPALTALTALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getP(), EPSILON);
        assertEquals(0.7, matrixSolver.getIALT()[0], EPSILON);
        assertEquals(0.3, matrixSolver.getIALT()[1], EPSILON);
    }

    @Test
    void capacitorInitialVoltageFallsBackToSavedStateForMissingOrNaNSlots() {
        matrixSolver.initializeMatrices(5, 1, 4);
        SimpleNetList netlist = new SimpleNetList();
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, new double[]{1e-5, Double.NaN, 0, 0, 5.0, 2.0});
        netlist.addComponent(CircuitTypCore.LK_C, 2, 0, new double[]{1e-5});
        netlist.addComponent(CircuitTypCore.LK_C, 3, 0, new double[]{1e-5, 2.0});
        netlist.addComponent(CircuitTypCore.LK_C, 4, 0,
                new double[]{1e-5, Double.NaN, 0, 0, Double.NaN, Double.NaN});

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        assertEquals(3.0, matrixSolver.getPALT()[1], EPSILON);
        assertEquals(0.0, matrixSolver.getPALT()[2], EPSILON);
        assertEquals(2.0, matrixSolver.getPALT()[3], EPSILON);
        assertEquals(0.0, matrixSolver.getPALT()[4], EPSILON);
    }

    @Test
    void restoresSourceAndCoupledInductorPotentialsAndHandlesNodeBoundaries() {
        matrixSolver.initializeMatrices(8, 2, 10);
        SimpleNetList netlist = new SimpleNetList();

        double[] rmmfParams = nanParams(10);
        rmmfParams[8] = 4.5;
        rmmfParams[9] = -1.5;
        netlist.addComponent(CircuitTypCore.REL_MMF, 1, 2, rmmfParams);

        double[] tempParams = nanParams(10);
        tempParams[8] = 2.5;
        tempParams[9] = 7.0;
        netlist.addComponent(CircuitTypCore.TH_TEMP, 99, 3, tempParams);

        double[] ambientParams = nanParams(10);
        ambientParams[9] = 1.25;
        netlist.addComponent(CircuitTypCore.TH_AMBIENT, 4, 5, ambientParams);

        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, 1, new double[]{1e-3, 3.2, 2.0});
        netlist.addComponent(CircuitTypCore.REL_INDUCTOR, 1, 0, 2, new double[]{1e-3, Double.NaN, 1.4});
        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, 0, new double[]{1e-3, 9.0, 0.0});
        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, 6, new double[]{1e-3, 9.0, 0.0});
        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, 10, new double[]{1e-3, 9.0, 0.0});
        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, 3, new double[]{1e-3});

        double[] boundaryParams = nanParams(10);
        boundaryParams[8] = 9.0;
        boundaryParams[9] = 9.0;
        netlist.addComponent(CircuitTypCore.TH_TEMP, 11, 11, boundaryParams);

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        double[] expected = {0.0, 4.5, -1.5, 7.0, 0.0, 1.25, 3.2, 1.4, 0.0, 0.0, 0.0};
        assertArrayEquals(expected, matrixSolver.getPALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getPALTALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getPALTALTALT(), EPSILON);
        assertArrayEquals(expected, matrixSolver.getP(), EPSILON);
    }

    @Test
    void restoresCurrentsForCapacitorsInductorsCoupledInductorsAndSources() {
        matrixSolver.initializeMatrices(5, 1, 10);
        SimpleNetList netlist = new SimpleNetList();
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, new double[]{1e-5, 0.0, 0.7});
        netlist.addComponent(CircuitTypCore.TH_CTH, 1, 0, new double[]{1e-5, 0.0, 0.25});
        netlist.addComponent(CircuitTypCore.LK_L, 1, 0, new double[]{1e-3, 2.5, 0.0});
        netlist.addComponent(CircuitTypCore.REL_INDUCTOR, 1, 0, new double[]{1e-3, Double.NaN, 1.2});
        netlist.addComponent(CircuitTypCore.LK_LKOP2, 1, 0, new double[]{1e-3, 3.5, 0.0});
        netlist.addComponent(CircuitTypCore.LK_I, 1, 0, new double[]{0.0, 4.5});
        netlist.addComponent(CircuitTypCore.TH_FLOW, 1, 0, new double[]{0.0, Double.NaN, 0, 0, 0, 0, 0.6});
        netlist.addComponent(CircuitTypCore.TH_PvCHIP, 1, 0, new double[]{0.0, 7.5});
        netlist.addComponent(CircuitTypCore.LK_L, 1, 0, new double[]{1e-3});
        netlist.addComponent(CircuitTypCore.LK_I, 1, 0, new double[]{0.0});

        solver.setInitialConditions(matrixSolver, netlist, SolverType.SOLVER_BE);

        assertArrayEquals(new double[]{0.7, 0.25, 2.5, 1.2, 3.5, 4.5, 0.6, 7.5, 0.0, 0.0},
                matrixSolver.getIALT(), EPSILON);
        assertArrayEquals(new double[]{0.0, 0.0, 2.5, 1.2, 3.5, 0.0, 0.0, 0.0, 0.0, 0.0},
                matrixSolver.getIALTALT(), EPSILON);
        assertArrayEquals(new double[]{0.0, 0.0, 2.5, 1.2, 3.5, 0.0, 0.0, 0.0, 0.0, 0.0},
                matrixSolver.getIALTALTALT(), EPSILON);
    }

    @Test
    void setInitialConditionsHandlesNullCurrentPotentialVector() {
        MatrixSolver nullP = new MatrixSolver(SolverType.SOLVER_BE) {
            @Override
            public double[] getP() {
                return null;
            }
        };
        nullP.initializeMatrices(5, 1, 1);
        SimpleNetList netlist = new SimpleNetList();
        netlist.addComponent(CircuitTypCore.LK_C, 1, 0, new double[]{1e-5, 2.0});

        solver.setInitialConditions(nullP, netlist, SolverType.SOLVER_BE);

        assertEquals(2.0, nullP.getPALT()[1], EPSILON);
    }

    @Test
    void getAWForInductanceCoversIntegrationTypesAndMinimumInductance() {
        double dt = 1.0e-6;
        double inductance = 1.0e-3;

        assertEquals(dt / inductance,
                new InitialConditionSolver(SolverType.SOLVER_BE).getAWForInductance(inductance, dt), 0.0);
        assertEquals(0.5 * dt / inductance,
                new InitialConditionSolver(SolverType.SOLVER_TRZ).getAWForInductance(inductance, dt), 0.0);
        assertEquals(SolverConstants.GEAR_SHICHMAN_MAIN_COEFF * (dt / inductance),
                new InitialConditionSolver(SolverType.SOLVER_GS).getAWForInductance(inductance, dt), 0.0);

        double floor = SolverConstants.FAST_NULL_L;
        assertEquals(dt / floor,
                new InitialConditionSolver(SolverType.SOLVER_BE).getAWForInductance(0.0, dt), 0.0);
        assertEquals(dt / floor,
                new InitialConditionSolver(SolverType.SOLVER_BE).getAWForInductance(-1.0, dt), 0.0);
    }

    private static double[] nanParams(int length) {
        double[] params = new double[length];
        Arrays.fill(params, Double.NaN);
        return params;
    }
}
