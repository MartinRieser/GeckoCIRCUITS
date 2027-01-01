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
package gecko.core.math;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShermanMorrisonSolverTest {

    private static double[][] buildMnaMatrix(final int n) {
        final double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) {
            a[i][i] = 2.0 + 0.1 * i;
            if (i + 1 < n) {
                final double g = 0.35 + 0.02 * i;
                a[i][i] += g;
                a[i + 1][i + 1] += g;
                a[i][i + 1] -= g;
                a[i + 1][i] -= g;
            }
        }
        return a;
    }

    private static void stampSwitch(final double[][] a, final int nodeA, final int nodeB, final double deltaG) {
        if (nodeA == nodeB || (nodeA < 0 && nodeB < 0)) {
            return;
        }
        if (nodeA >= 0) {
            a[nodeA][nodeA] += deltaG;
        }
        if (nodeB >= 0) {
            a[nodeB][nodeB] += deltaG;
        }
        if (nodeA >= 0 && nodeB >= 0) {
            a[nodeA][nodeB] -= deltaG;
            a[nodeB][nodeA] -= deltaG;
        }
    }

    private static double[][] copyMatrix(final double[][] src) {
        final double[][] dst = new double[src.length][];
        for (int i = 0; i < src.length; i++) {
            dst[i] = Arrays.copyOf(src[i], src[i].length);
        }
        return dst;
    }

    private static double maxAbsDiff(final double[] a, final double[] b) {
        double max = 0.0;
        for (int i = 0; i < a.length; i++) {
            final double diff = Math.abs(a[i] - b[i]);
            if (diff > max) {
                max = diff;
            }
        }
        return max;
    }

    @Test
    void singleSwitchFlipMatchesFullLu() {
        final int n = 6;
        final double[][] a0 = buildMnaMatrix(n);
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        assertTrue(solver.addSwitchUpdate(1, 4, 25.0));
        assertEquals(1, solver.getRank());
        assertTrue(solver.prepare());
        assertTrue(solver.isPrepared());

        final double[][] aUpdated = copyMatrix(a0);
        stampSwitch(aUpdated, 1, 4, 25.0);

        final double[] rhs = {1.0, -2.5, 0.75, 3.0, -1.25, 0.5};
        final double[] xSm = new double[n];
        final double[] xLu = new double[n];
        assertTrue(solver.solve(rhs, xSm));
        new LUDecomposition(new Matrix(aUpdated)).solveVector(rhs, xLu);

        assertTrue(maxAbsDiff(xSm, xLu) < 1e-12, "maxAbsDiff=" + maxAbsDiff(xSm, xLu));
    }

    @Test
    void simultaneousTwoThreeAndFourSwitchFlipsMatchFullLu() {
        final int n = 10;
        final double[][] a0 = buildMnaMatrix(n);
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        final int[][] switches = {
                {0, 3},
                {2, 7},
                {4, 8},
                {1, 9}
        };
        final double[] deltas = {15.0, 42.5, -0.1, 8.75};
        final double[] rhs = {2.0, -1.0, 0.5, 3.5, -2.25, 1.75, -0.5, 4.0, -3.0, 1.25};

        for (int count = 2; count <= 4; count++) {
            solver.reset();
            final double[][] aUpdated = copyMatrix(a0);
            for (int k = 0; k < count; k++) {
                assertTrue(solver.addSwitchUpdate(switches[k][0], switches[k][1], deltas[k]));
                stampSwitch(aUpdated, switches[k][0], switches[k][1], deltas[k]);
            }
            assertEquals(count, solver.getRank());
            assertTrue(solver.prepare());

            final double[] xSm = new double[n];
            final double[] xLu = new double[n];
            assertTrue(solver.solve(rhs, xSm));
            new LUDecomposition(new Matrix(aUpdated)).solveVector(rhs, xLu);

            assertTrue(maxAbsDiff(xSm, xLu) < 1e-12,
                    "rank=" + count + " maxAbsDiff=" + maxAbsDiff(xSm, xLu));
        }
    }

    @Test
    void groundConnectedSwitchAndNoOpsHandledCleanly() {
        final int n = 5;
        final double[][] a0 = buildMnaMatrix(n);
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        assertTrue(solver.addSwitchUpdate(2, -1, 12.0));
        assertTrue(solver.addSwitchUpdate(-1, 4, 7.5));
        // No-ops must not consume rank slots
        assertTrue(solver.addSwitchUpdate(-1, -1, 5.0));
        assertTrue(solver.addSwitchUpdate(1, 1, 5.0));
        assertTrue(solver.addSwitchUpdate(0, 3, 0.0));
        assertEquals(2, solver.getRank());
        assertTrue(solver.prepare());

        final double[][] aUpdated = copyMatrix(a0);
        stampSwitch(aUpdated, 2, -1, 12.0);
        stampSwitch(aUpdated, -1, 4, 7.5);

        final double[] rhs = {1.5, -0.5, 2.25, -1.75, 3.0};
        final double[] xSm = new double[n];
        final double[] xLu = new double[n];
        assertTrue(solver.solve(rhs, xSm));
        new LUDecomposition(new Matrix(aUpdated)).solveVector(rhs, xLu);

        assertTrue(maxAbsDiff(xSm, xLu) < 1e-12);
    }

    @Test
    void twentyByTwentyMnaParityAgainstFullLu() {
        final int n = 20;
        final double[][] a0 = buildMnaMatrix(n);
        // Add a few cross-couplings resembling a multi-stage converter MNA matrix
        a0[0][10] -= 0.15;
        a0[10][0] -= 0.15;
        a0[5][15] -= 0.25;
        a0[15][5] -= 0.25;
        a0[0][0] += 0.15;
        a0[10][10] += 0.15;
        a0[5][5] += 0.25;
        a0[15][15] += 0.25;

        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        final double[][] aUpdated = copyMatrix(a0);
        assertTrue(solver.addSwitchUpdate(0, 5, 1e3));
        stampSwitch(aUpdated, 0, 5, 1e3);
        assertTrue(solver.addSwitchUpdate(6, 12, 5e2));
        stampSwitch(aUpdated, 6, 12, 5e2);
        assertTrue(solver.addSwitchUpdate(14, -1, 2e2));
        stampSwitch(aUpdated, 14, -1, 2e2);
        assertTrue(solver.addSwitchUpdate(17, 19, 8e2));
        stampSwitch(aUpdated, 17, 19, 8e2);

        assertTrue(solver.prepare());

        final double[] rhs = new double[n];
        for (int i = 0; i < n; i++) {
            rhs[i] = Math.sin(0.7 * i + 0.3) * 5.0;
        }
        final double[] xSm = new double[n];
        final double[] xLu = new double[n];
        assertTrue(solver.solve(rhs, xSm));
        new LUDecomposition(new Matrix(aUpdated)).solveVector(rhs, xLu);

        final double err = maxAbsDiff(xSm, xLu);
        assertTrue(err < 1e-11, "Expected ||x_sm - x_lu||_inf < 1e-11, got " + err);
    }

    @Test
    void nearSingularOrIllConditionedUpdateReturnsFalseWithoutNaN() {
        final int n = 3;
        final double[][] a0 = {
                {2.0, 0.0, 0.0},
                {0.0, 3.0, 0.0},
                {0.0, 0.0, 4.0}
        };
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        // Exact cancellation: A0[0][0] + delta = 2.0 + (-2.0) = 0 -> C = 1 + (-2)*(1/2) = 0
        final double[] e0 = {1.0, 0.0, 0.0};
        assertTrue(solver.addRank1Update(e0, e0, -2.0));
        assertFalse(solver.prepare());
        assertFalse(solver.isPrepared());

        final double[] rhs = {1.0, 2.0, 3.0};
        final double[] out = new double[n];
        assertFalse(solver.solve(rhs, out));
        for (double v : out) {
            assertTrue(Double.isFinite(v));
        }

        // Ill-conditioned 2x2 capacitance matrix: one huge pivot, one near-zero pivot
        solver.reset();
        final double[] e1 = {0.0, 1.0, 0.0};
        assertTrue(solver.addRank1Update(e0, e0, 1e12));
        assertTrue(solver.addRank1Update(e1, e1, -3.0 + 1e-2));
        assertFalse(solver.prepare());
    }

    @Test
    void rankAboveMaxIsRejected() {
        final int n = 8;
        final double[][] a0 = buildMnaMatrix(n);
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(a0));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        assertTrue(solver.addSwitchUpdate(0, 1, 1.0));
        assertTrue(solver.addSwitchUpdate(1, 2, 1.0));
        assertTrue(solver.addSwitchUpdate(2, 3, 1.0));
        assertTrue(solver.addSwitchUpdate(3, 4, 1.0));
        assertEquals(ShermanMorrisonSolver.MAX_RANK, solver.getRank());

        // 5th update overflows bounded rank
        assertFalse(solver.addSwitchUpdate(4, 5, 1.0));
        assertFalse(solver.prepare());
        assertFalse(solver.solve(new double[n], new double[n]));

        // Reset restores usability
        solver.reset();
        assertEquals(0, solver.getRank());
        assertTrue(solver.addSwitchUpdate(4, 5, 2.0));
        assertTrue(solver.prepare());
    }

    @Test
    void repeatedSolveBufferReuseAndAliasing() {
        final int n = 5;
        final double[][] a0 = buildMnaMatrix(n);
        final LUDecomposition baseLu = new LUDecomposition(new Matrix(copyMatrix(a0)));
        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(baseLu, n);

        // Zero-rank solve including aliasing rhs == out
        assertTrue(solver.prepare());
        final double[] aliasedZero = {1.0, 2.0, 3.0, 4.0, 5.0};
        final double[] expectedZero = new double[n];
        baseLu.solveVector(aliasedZero, expectedZero);
        assertTrue(solver.solve(aliasedZero, aliasedZero));
        assertTrue(maxAbsDiff(aliasedZero, expectedZero) < 1e-13);

        // Updated solve called repeatedly with reusing output buffer
        assertTrue(solver.addSwitchUpdate(0, 4, 10.0));
        assertTrue(solver.prepare());
        final double[][] aUpdated = copyMatrix(a0);
        stampSwitch(aUpdated, 0, 4, 10.0);
        final LUDecomposition refLu = new LUDecomposition(new Matrix(aUpdated));

        final double[] rhs = new double[n];
        final double[] out = new double[n];
        final double[] ref = new double[n];
        for (int iter = 1; iter <= 10; iter++) {
            for (int i = 0; i < n; i++) {
                rhs[i] = iter * (i + 1.0) - 0.5 * iter;
            }
            assertTrue(solver.solve(rhs, out));
            refLu.solveVector(rhs, ref);
            assertTrue(maxAbsDiff(out, ref) < 1e-12);
        }

        // In-place aliasing with non-zero rank
        System.arraycopy(rhs, 0, out, 0, n);
        assertTrue(solver.solve(out, out));
        assertTrue(maxAbsDiff(out, ref) < 1e-12);
    }

    @Test
    void invalidArgumentsThrowIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> new ShermanMorrisonSolver(null, 3));
        final LUDecomposition lu = new LUDecomposition(new Matrix(buildMnaMatrix(3)));
        assertThrows(IllegalArgumentException.class, () -> new ShermanMorrisonSolver(lu, -1));

        final ShermanMorrisonSolver solver = new ShermanMorrisonSolver(lu, 3);
        assertThrows(IllegalArgumentException.class, () -> solver.addSwitchUpdate(3, 0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> solver.addRank1Update(new double[2], new double[3], 1.0));
        assertThrows(IllegalArgumentException.class, () -> solver.solve(new double[2], new double[3]));
    }
}
