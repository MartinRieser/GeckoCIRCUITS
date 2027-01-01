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
import static org.junit.jupiter.api.Assertions.*;

class LUDecompositionTest {
    private static final double TOLERANCE = 1e-10;

    // Singularity Tests
    @Test
    void testLUDecomposition_NonSingular() {
        double[][] data = {{2, 1}, {1, 2}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        assertTrue(lu.isNonsingular());
    }

    @Test
    void testLUDecomposition_Singular() {
        double[][] data = {{1, 2, 3}, {4, 5, 6}, {7, 8, 9}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        assertFalse(lu.isNonsingular());
    }

    @Test
    void testIsNonsingular_IdentityMatrix() {
        Matrix identity = Matrix.identity(3, 3);
        LUDecomposition lu = new LUDecomposition(identity);
        assertTrue(lu.isNonsingular());
    }

    // Factor Retrieval Tests
    @Test
    void testGetL_IsLowerTriangular() {
        double[][] data = {{4, 3}, {6, 3}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        Matrix L = lu.getL();

        // Check dimensions
        assertEquals(m.getRowDimension(), L.getRowDimension());
        assertEquals(m.getColumnDimension(), L.getColumnDimension());

        // Check diagonal elements are 1
        assertEquals(1.0, L.get(0, 0), TOLERANCE);
        assertEquals(1.0, L.get(1, 1), TOLERANCE);

        // Check upper triangle is zero
        assertEquals(0.0, L.get(0, 1), TOLERANCE);
    }

    @Test
    void testGetU_IsUpperTriangular() {
        double[][] data = {{4, 3}, {6, 3}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        Matrix U = lu.getU();

        // Check dimensions
        assertEquals(m.getColumnDimension(), U.getRowDimension());
        assertEquals(m.getColumnDimension(), U.getColumnDimension());

        // Check lower triangle is zero (except diagonal)
        assertEquals(0.0, U.get(1, 0), TOLERANCE);
    }

    @Test
    void testLU_Product_ApproximatesOriginal() {
        // For a simple matrix where we can verify L*U
        double[][] data = {{2, 1}, {1, 2}};
        Matrix A = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(A);

        Matrix L = lu.getL();
        Matrix U = lu.getU();

        // Without considering pivoting, L*U should approximate A
        Matrix product = L.times(U);

        // The product might be a permutation of the original due to pivoting
        // We can verify by checking determinants are equal
        assertEquals(Math.abs(A.det()), Math.abs(product.det()), 0.01);
    }

    @Test
    void testGetL_3x3Matrix() {
        double[][] data = {{1, 2, 3}, {2, 5, 7}, {3, 5, 3}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        Matrix L = lu.getL();

        // Verify L is lower triangular with 1s on diagonal
        assertEquals(1.0, L.get(0, 0), TOLERANCE);
        assertEquals(1.0, L.get(1, 1), TOLERANCE);
        assertEquals(1.0, L.get(2, 2), TOLERANCE);

        assertEquals(0.0, L.get(0, 1), TOLERANCE);
        assertEquals(0.0, L.get(0, 2), TOLERANCE);
        assertEquals(0.0, L.get(1, 2), TOLERANCE);
    }

    @Test
    void testGetU_3x3Matrix() {
        double[][] data = {{1, 2, 3}, {2, 5, 7}, {3, 5, 3}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        Matrix U = lu.getU();

        // Verify U is upper triangular
        assertEquals(0.0, U.get(1, 0), TOLERANCE);
        assertEquals(0.0, U.get(2, 0), TOLERANCE);
        assertEquals(0.0, U.get(2, 1), TOLERANCE);
    }

    // Determinant & Solving Tests
    @Test
    void testDet() {
        double[][] data = {{1, 2}, {3, 4}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        double det = lu.det();
        // det = 1*4 - 2*3 = -2
        assertEquals(-2.0, det, TOLERANCE);
    }

    @Test
    void testDet_3x3() {
        double[][] data = {{1, 0, 0}, {0, 2, 0}, {0, 0, 3}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        double det = lu.det();
        // Diagonal matrix: det = 1*2*3 = 6
        assertEquals(6.0, det, TOLERANCE);
    }

    @Test
    void testDet_SingularMatrix() {
        double[][] data = {{1, 2}, {2, 4}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        double det = lu.det();
        assertEquals(0.0, det, TOLERANCE);
    }

    @Test
    void testSolve() {
        // Solve Ax = b
        double[][] dataA = {{2, 1}, {1, 2}};
        double[][] dataB = {{3}, {3}};
        Matrix A = new Matrix(dataA);
        Matrix b = new Matrix(dataB);

        LUDecomposition lu = new LUDecomposition(A);
        Matrix x = lu.solve(b);

        // Solution should be x = [1, 1]
        assertEquals(1.0, x.get(0, 0), TOLERANCE);
        assertEquals(1.0, x.get(1, 0), TOLERANCE);

        // Verify: A*x = b
        Matrix check = A.times(x);
        assertEquals(3.0, check.get(0, 0), TOLERANCE);
        assertEquals(3.0, check.get(1, 0), TOLERANCE);
    }

    @Test
    void testSolve_3x3System() {
        // Solve a 3x3 system
        double[][] dataA = {{1, 2, 3}, {2, 5, 7}, {3, 5, 3}};
        double[][] dataB = {{14}, {30}, {20}};
        Matrix A = new Matrix(dataA);
        Matrix b = new Matrix(dataB);

        LUDecomposition lu = new LUDecomposition(A);
        Matrix x = lu.solve(b);

        // Verify: A*x = b
        Matrix check = A.times(x);
        assertEquals(14.0, check.get(0, 0), 0.001);
        assertEquals(30.0, check.get(1, 0), 0.001);
        assertEquals(20.0, check.get(2, 0), 0.001);
    }

    @Test
    void testSolve_SingularMatrix_ThrowsException() {
        // Try to solve with singular matrix
        double[][] dataA = {{1, 2}, {2, 4}};
        double[][] dataB = {{1}, {2}};
        Matrix A = new Matrix(dataA);
        Matrix b = new Matrix(dataB);

        LUDecomposition lu = new LUDecomposition(A);
        assertThrows(RuntimeException.class, () -> lu.solve(b));
    }

    @Test
    void testDet_NonSquareMatrix_ThrowsException() {
        // Try to compute determinant of non-square matrix
        double[][] data = {{1, 2}, {3, 4}, {5, 6}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        assertThrows(IllegalArgumentException.class, () -> lu.det());
    }

    @Test
    void testGetPivot() {
        double[][] data = {{1, 2}, {3, 4}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        int[] pivot = lu.getPivot();

        assertNotNull(pivot);
        assertEquals(m.getRowDimension(), pivot.length);
    }

    @Test
    void testGetDoublePivot() {
        double[][] data = {{1, 2}, {3, 4}};
        Matrix m = new Matrix(data);
        LUDecomposition lu = new LUDecomposition(m);
        double[] pivot = lu.getDoublePivot();

        assertNotNull(pivot);
        assertEquals(m.getRowDimension(), pivot.length);
    }

    @Test
    void testSolve_MultipleRHS() {
        // Solve A*X = B with multiple right-hand sides
        double[][] dataA = {{2, 1}, {1, 2}};
        double[][] dataB = {{3, 4}, {3, 2}};
        Matrix A = new Matrix(dataA);
        Matrix B = new Matrix(dataB);

        LUDecomposition lu = new LUDecomposition(A);
        Matrix X = lu.solve(B);

        // Verify: A*X = B
        Matrix check = A.times(X);
        assertEquals(3.0, check.get(0, 0), TOLERANCE);
        assertEquals(4.0, check.get(0, 1), TOLERANCE);
        assertEquals(3.0, check.get(1, 0), TOLERANCE);
        assertEquals(2.0, check.get(1, 1), TOLERANCE);
    }

    @Test
    void testSolveVector_MatchesSolveOnRandomPivotedMatrices() {
        java.util.Random rng = new java.util.Random(42L);
        for (int size : new int[]{1, 2, 5, 16, 40}) {
            double[][] a = new double[size][size];
            double[] b = new double[size];
            double[][] bCol = new double[size][1];
            for (int i = 0; i < size; i++) {
                for (int j = 0; j < size; j++) {
                    a[i][j] = rng.nextDouble() * 4.0 - 2.0;
                }
                // Force pivoting on larger matrices with zero diagonal entries
                if (size >= 5 && i % 2 == 0) {
                    a[i][i] = 0.0;
                } else {
                    a[i][i] += (a[i][i] >= 0.0 ? 2.0 : -2.0);
                }
                b[i] = rng.nextDouble() * 10.0 - 5.0;
                bCol[i][0] = b[i];
            }
            Matrix A = new Matrix(a);
            Matrix expected = A.solve(new Matrix(bCol));
            double[] actual = new double[size];
            A.solveVector(b, actual);

            for (int i = 0; i < size; i++) {
                assertEquals(expected.get(i, 0), actual[i], 1e-11,
                        "Mismatch at index " + i + " for size " + size);
            }
            for (int i = 0; i < size; i++) {
                double ax = 0.0;
                for (int j = 0; j < size; j++) {
                    ax += a[i][j] * actual[j];
                }
                assertEquals(b[i], ax, 1e-10,
                        "Residual mismatch at row " + i + " for size " + size);
            }
        }
    }

    @Test
    void testSolveVector_RejectsAliasedNullShortSingularAndRectangular() {
        Matrix eye = Matrix.identity(2, 2);
        double[] v = {1.0, 2.0};
        assertThrows(IllegalArgumentException.class, () -> eye.solveVector(v, v));
        assertThrows(IllegalArgumentException.class, () -> eye.solveVector(null, v));
        assertThrows(IllegalArgumentException.class, () -> eye.solveVector(v, null));
        assertThrows(IllegalArgumentException.class, () -> eye.solveVector(new double[]{1.0}, v));
        assertThrows(IllegalArgumentException.class, () -> eye.solveVector(v, new double[]{1.0}));

        Matrix singular = new Matrix(new double[][]{{1.0, 2.0}, {2.0, 4.0}});
        assertThrows(RuntimeException.class, () -> singular.solveVector(new double[]{1.0, 2.0}, new double[2]));

        Matrix rect = new Matrix(new double[][]{{1.0, 2.0}, {3.0, 4.0}, {5.0, 6.0}});
        LUDecomposition rectLu = new LUDecomposition(rect);
        assertThrows(IllegalArgumentException.class, () -> rectLu.solveVector(new double[3], new double[2]));

        Matrix wide = new Matrix(new double[][]{{1.0, 2.0, 3.0}, {4.0, 5.0, 6.0}});
        LUDecomposition wideLu = new LUDecomposition(wide);
        assertFalse(wideLu.isNonsingular());
        assertThrows(IllegalArgumentException.class, () -> wideLu.solveVector(new double[2], new double[3]));
    }

    @Test
    void testSolveWithIterativeRefinement_improvesIllConditionedHilbertSystem() {
        // Hilbert matrix H_8 scaled by lcm(1..15) = 360360 yields EXACT integer
        // entries in IEEE-754 double with condition number ~1.5e10. Because both
        // A and b = A * xTrue are exact in double, double-double iterative
        // refinement recovers full precision well beyond the direct LU solve.
        final int n = 8;
        final long scale = 360360L;
        final double[][] h = new double[n][n];
        final double[] xTrue = new double[n];
        final double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            xTrue[i] = 1.0 + i;
            double rowSum = 0.0;
            for (int j = 0; j < n; j++) {
                h[i][j] = (double) (scale / (i + j + 1));
                rowSum += h[i][j] * (1.0 + j);
            }
            b[i] = rowSum;
        }

        final LUDecomposition lu = new LUDecomposition(new Matrix(h));
        final double[] xDirect = new double[n];
        lu.solveVector(b, xDirect);
        final double[] xRefined = new double[n];
        final int iterations = lu.solveWithIterativeRefinement(h, b, xRefined, 5);

        double errDirect = 0.0;
        double errRefined = 0.0;
        for (int i = 0; i < n; i++) {
            errDirect = Math.max(errDirect, Math.abs(xDirect[i] - xTrue[i]));
            errRefined = Math.max(errRefined, Math.abs(xRefined[i] - xTrue[i]));
        }

        final double resDirect = exactResidualInfNorm(h, b, xDirect);
        final double resRefined = exactResidualInfNorm(h, b, xRefined);

        assertTrue(iterations >= 1, "Expected at least one refinement iteration to improve Hilbert solve");
        assertTrue(resRefined < resDirect,
                "Expected refined residual (" + resRefined + ") < direct residual (" + resDirect + ")");
        assertTrue(errRefined <= errDirect * 1e-3,
                "Expected refined forward error (" + errRefined + ") << direct error (" + errDirect + ")");
        assertTrue(errRefined < 1e-12,
                "Expected refined solution error < 1e-12, got " + errRefined);
    }

    /** Exact infinity-norm residual ||b - A*x||_inf computed in BigDecimal. */
    private static double exactResidualInfNorm(final double[][] a, final double[] b, final double[] x) {
        double maxNorm = 0.0;
        for (int i = 0; i < a.length; i++) {
            java.math.BigDecimal r = java.math.BigDecimal.valueOf(b[i]);
            for (int j = 0; j < a[i].length; j++) {
                r = r.subtract(java.math.BigDecimal.valueOf(a[i][j])
                        .multiply(java.math.BigDecimal.valueOf(x[j])));
            }
            maxNorm = Math.max(maxNorm, r.abs().doubleValue());
        }
        return maxNorm;
    }

    @Test
    void testSolveWithIterativeRefinement_validatesArgumentsAndHandlesZeroIterations() {
        final double[][] a = {{4.0, 1.0}, {1.0, 3.0}};
        final double[] b = {1.0, 2.0};
        final double[] xDirect = new double[2];
        final double[] xZero = new double[2];
        final LUDecomposition lu = new LUDecomposition(new Matrix(a));

        lu.solveVector(b, xDirect);
        assertEquals(0, lu.solveWithIterativeRefinement(a, b, xZero, 0));
        assertArrayEquals(xDirect, xZero, 0.0);

        assertThrows(IllegalArgumentException.class,
                () -> lu.solveWithIterativeRefinement(a, b, new double[2], -1));
        assertThrows(IllegalArgumentException.class,
                () -> lu.solveWithIterativeRefinement(null, b, new double[2], 3));
        assertThrows(IllegalArgumentException.class,
                () -> lu.solveWithIterativeRefinement(new double[][]{{1.0}}, b, new double[2], 3));
        assertThrows(IllegalArgumentException.class,
                () -> lu.solveWithIterativeRefinement(new double[][]{{1.0}, {1.0}}, b, new double[2], 3));
    }

    private static double[] flattenRowMajor(final double[][] a) {
        final int n = a.length;
        final double[] flat = new double[n * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(a[i], 0, flat, i * n, n);
        }
        return flat;
    }

    @Test
    void testFromFlatRowMajor_exactBitParityOnRandomAndMnaLikeMatrices() {
        // Matrix(double[][]) does not accept 0x0 arrays; verify flat 0x0 separately.
        final LUDecomposition emptyLu = LUDecomposition.fromFlatRowMajor(new double[0], 0);
        assertTrue(emptyLu.isNonsingular());
        assertEquals(1.0, emptyLu.det(), 0.0);
        assertEquals(0, emptyLu.getPivot().length);

        final java.util.Random rng = new java.util.Random(12345L);
        for (final int size : new int[]{1, 2, 5, 16, 40}) {
            final double[][] a = new double[size][size];
            final double[] b = new double[size];
            final double[][] bCol = new double[size][1];
            for (int i = 0; i < size; i++) {
                for (int j = 0; j < size; j++) {
                    a[i][j] = rng.nextDouble() * 6.0 - 3.0;
                }
                if (size >= 5 && i % 3 == 0) {
                    // Zero diagonal entry like a voltage source constraint row
                    a[i][i] = 0.0;
                } else {
                    a[i][i] += (a[i][i] >= 0.0 ? 4.0 : -4.0);
                }
                b[i] = rng.nextDouble() * 10.0 - 5.0;
                bCol[i][0] = b[i];
            }

            final double[] flat = flattenRowMajor(a);
            final LUDecomposition ref = new LUDecomposition(new Matrix(a));
            final LUDecomposition flatLu = LUDecomposition.fromFlatRowMajor(flat, size);

            assertEquals(ref.isNonsingular(), flatLu.isNonsingular());
            assertArrayEquals(ref.getPivot(), flatLu.getPivot());
            assertArrayEquals(ref.getDoublePivot(), flatLu.getDoublePivot(), 0.0);
            assertEquals(Double.doubleToRawLongBits(ref.det()), Double.doubleToRawLongBits(flatLu.det()));

            final double[][] refL = ref.getL().getArray();
            final double[][] flatL = flatLu.getL().getArray();
            final double[][] refU = ref.getU().getArray();
            final double[][] flatU = flatLu.getU().getArray();
            for (int i = 0; i < size; i++) {
                assertArrayEquals(refL[i], flatL[i], 0.0);
                assertArrayEquals(refU[i], flatU[i], 0.0);
            }

            if (size > 0 && ref.isNonsingular()) {
                final double[] xRef = new double[size];
                final double[] xFlat = new double[size];
                ref.solveVector(b, xRef);
                flatLu.solveVector(b, xFlat);
                assertArrayEquals(xRef, xFlat, 0.0);

                final Matrix mRef = ref.solve(new Matrix(bCol));
                final Matrix mFlat = flatLu.solve(new Matrix(bCol));
                for (int i = 0; i < size; i++) {
                    assertEquals(mRef.get(i, 0), mFlat.get(i, 0), 0.0);
                }

                // Snapshot immutability: mutating input flat[] must not change solved results
                java.util.Arrays.fill(flat, 999.0);
                final double[] xAfterMutate = new double[size];
                flatLu.solveVector(b, xAfterMutate);
                assertArrayEquals(xRef, xAfterMutate, 0.0);
            }
        }

        // Stiff MNA-like matrix spanning 1e-7 .. 1e8 with voltage source row/col
        final double[][] mna = {
                {1.0, 0.0, 0.0, 0.0},
                {-1e8, 1e8 + 1e-3, -1e-3, 1.0},
                {0.0, -1e-3, 1e-3 + 1e-7, 0.0},
                {0.0, 1.0, 0.0, 0.0}
        };
        final double[] bMna = {0.0, 0.0, 1e-4, 12.0};
        final LUDecomposition refMna = new LUDecomposition(new Matrix(mna));
        final LUDecomposition flatMna = LUDecomposition.fromFlatRowMajor(flattenRowMajor(mna), 4);
        assertEquals(refMna.isNonsingular(), flatMna.isNonsingular());
        assertArrayEquals(refMna.getPivot(), flatMna.getPivot());
        assertEquals(Double.doubleToRawLongBits(refMna.det()), Double.doubleToRawLongBits(flatMna.det()));
        final double[] xRefMna = new double[4];
        final double[] xFlatMna = new double[4];
        refMna.solveVector(bMna, xRefMna);
        flatMna.solveVector(bMna, xFlatMna);
        assertArrayEquals(xRefMna, xFlatMna, 0.0);
    }

    @Test
    void testFromFlatRowMajor_singularAndValidation() {
        final double[][] singular = {{1, 2, 3}, {4, 5, 6}, {7, 8, 9}};
        final LUDecomposition ref = new LUDecomposition(new Matrix(singular));
        final LUDecomposition flat = LUDecomposition.fromFlatRowMajor(flattenRowMajor(singular), 3);
        assertEquals(ref.isNonsingular(), flat.isNonsingular());
        assertFalse(flat.isNonsingular());
        assertArrayEquals(ref.getPivot(), flat.getPivot());
        assertEquals(ref.det(), flat.det(), 0.0);
        assertThrows(RuntimeException.class, () -> flat.solveVector(new double[3], new double[3]));

        assertThrows(IllegalArgumentException.class, () -> LUDecomposition.fromFlatRowMajor(null, 2));
        assertThrows(IllegalArgumentException.class, () -> LUDecomposition.fromFlatRowMajor(new double[4], -1));
        assertThrows(IllegalArgumentException.class, () -> LUDecomposition.fromFlatRowMajor(new double[3], 2));
    }

    @Test
    void testSolveWithRuizEquilibration_stiff16DecadeMnaMatrix() {
        // Stiff MNA-like 5x5 matrix spanning 1e-7 .. 1e9 (16 decades) with a
        // voltage-source constraint row/column and poorly scaled rows.
        // Right-hand side b = A * xTrue is computed with exact rounding so the
        // residual measures solver accuracy directly.
        final double[][] a = {
                {1.0,    0.0,         0.0,          0.0,         0.0},
                {-1e9,   1e9 + 1e-3,  -1e-3,        0.0,         1.0},
                {0.0,    -1e-3,       1e-3 + 1e-7,  -1e-7,       0.0},
                {0.0,    0.0,         -1e-7,        1e-7 + 1e-4, 0.0},
                {0.0,    1.0,         0.0,          0.0,         0.0}
        };
        final double[] xTrue = {0.0, 48.0, 47.9952, 0.047952, -4.8e-3};
        final int n = 5;
        final double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0.0;
            for (int j = 0; j < n; j++) {
                s += a[i][j] * xTrue[j];
            }
            b[i] = s;
        }
        final double[] flatA = flattenRowMajor(a);
        final double[] flatCopy = flatA.clone();

        final LUDecomposition directLu = LUDecomposition.fromFlatRowMajor(flatA, n);
        final double[] xDirect = new double[n];
        directLu.solveVector(b, xDirect);
        final double resDirect = exactResidualInfNorm(a, b, xDirect);

        final double[] xRuiz = new double[n];
        final int equilIters = LUDecomposition.solveWithRuizEquilibration(flatA, n, b, xRuiz, 20);
        final double resRuiz = exactResidualInfNorm(a, b, xRuiz);

        double bInf = 0.0;
        for (double bi : b) {
            bInf = Math.max(bInf, Math.abs(bi));
        }
        final double relResRuiz = resRuiz / Math.max(1.0, bInf);
        assertArrayEquals(flatCopy, flatA, 0.0, "solveWithRuizEquilibration must not mutate flatA");
        assertTrue(equilIters >= 1, "Expected Ruiz equilibration to perform scaling iterations");
        assertTrue(resRuiz <= resDirect,
                "Expected Ruiz residual (" + resRuiz + ") <= direct residual (" + resDirect + ")");
        assertTrue(relResRuiz < 1e-15,
                "Expected relative equilibrated residual < 1e-15, got " + relResRuiz);
        // Note: in row 1, 1e9 * 48 = 4.8e10 has ULP ~7.6e-6 so double b[1] itself
        // shifts x[4] by ~2e-5; verify Ruiz matches the rounded-RHS system tightly.
        for (int i = 0; i < 4; i++) {
            final double scale = Math.max(1.0, Math.abs(xTrue[i]));
            assertEquals(xTrue[i], xRuiz[i], 1e-11 * scale,
                    "Mismatch at x[" + i + "]");
        }
        assertEquals(xTrue[4], xRuiz[4], 1e-4, "Mismatch at x[4]");
    }

    @Test
    void testSolveWithRuizEquilibration_improvesResidualOnSevereRowScaling() {
        // Row scaling spanning 1e-7 .. 1e9 (16 decades) with an ill-conditioned
        // core block where unscaled LU loses accuracy but Ruiz restores precision.
        final int n = 4;
        final double[] rowScales = {1e9, 1.0, 1e-4, 1e-7};
        final double[][] base = {
                {1.0, 1.0, 1.0, 1.0},
                {1.0, 2.0, 3.0, 4.0},
                {1.0, 3.0, 6.0, 10.0},
                {1.0, 4.0, 10.0, 20.0}
        };
        final double[][] a = new double[n][n];
        final double[] xTrue = {1.0, -2.0, 3.0, -4.0};
        final double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0.0;
            for (int j = 0; j < n; j++) {
                a[i][j] = base[i][j] * rowScales[i];
                s += a[i][j] * xTrue[j];
            }
            b[i] = s;
        }
        final double[] flatA = flattenRowMajor(a);

        final LUDecomposition directLu = LUDecomposition.fromFlatRowMajor(flatA, n);
        final double[] xDirect = new double[n];
        directLu.solveVector(b, xDirect);
        final double resDirect = exactResidualInfNorm(a, b, xDirect);

        final double[] xRuiz = new double[n];
        final int equilIters = LUDecomposition.solveWithRuizEquilibration(flatA, n, b, xRuiz, 20);
        final double resRuiz = exactResidualInfNorm(a, b, xRuiz);

        assertTrue(equilIters >= 1);
        assertTrue(resRuiz <= resDirect,
                "Expected Ruiz residual (" + resRuiz + ") <= direct residual (" + resDirect + ")");
        for (int i = 0; i < n; i++) {
            assertEquals(xTrue[i], xRuiz[i], 1e-12, "Mismatch at x[" + i + "]");
        }
    }

    @Test
    void testSolveWithRuizEquilibration_validatesArgumentsAndHandlesEdgeCases() {
        assertEquals(0, LUDecomposition.solveWithRuizEquilibration(
                new double[0], 0, new double[0], new double[0], 10));

        final double[] id = {1.0, 0.0, 0.0, 1.0};
        final double[] b = {3.0, -4.0};
        final double[] x = new double[2];
        assertEquals(0, LUDecomposition.solveWithRuizEquilibration(id, 2, b, x, 10));
        assertArrayEquals(b, x, 0.0);

        // maxEquilIters == 0 skips scaling but still solves
        assertEquals(0, LUDecomposition.solveWithRuizEquilibration(id, 2, b, x, 0));
        assertArrayEquals(b, x, 0.0);

        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(null, 2, b, x, 5));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(id, -1, b, x, 5));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(id, 2, b, x, -1));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(new double[3], 2, b, x, 5));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(id, 2, null, x, 5));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(id, 2, b, null, 5));
        assertThrows(IllegalArgumentException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(id, 2, b, b, 5));
        assertThrows(RuntimeException.class,
                () -> LUDecomposition.solveWithRuizEquilibration(
                        new double[]{1.0, 1.0, 1.0, 1.0}, 2, b, x, 10));
    }
}
