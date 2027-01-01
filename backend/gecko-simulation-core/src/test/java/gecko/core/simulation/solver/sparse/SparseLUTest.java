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
package gecko.core.simulation.solver.sparse;

import gecko.core.math.Matrix;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the sparse LU factorization with partial pivoting against the dense
 * reference solver on structured and random systems, including duplicate
 * triplet summation, pivoting cases, singular detection, and small sizes.
 */
class SparseLUTest {

    /** Numeric tolerance versus the dense reference solution. */
    private static final double SOLUTION_TOLERANCE = 1e-9;

    /** Order of the random test systems. */
    private static final int RANDOM_SYSTEM_SIZE = 40;

    /** Entries per row of the random sparse pattern. */
    private static final int ENTRIES_PER_ROW = 4;

    /** Diagonal dominance shift keeping the random systems non-singular. */
    private static final double DIAGONAL_DOMINANCE = (double) RANDOM_SYSTEM_SIZE;

    private static double[] solveDense(final SparseMatrix matrix, final double[] b) {
        final Matrix dense = new Matrix(matrix.toDense(), matrix.getSize(), matrix.getSize());
        final double[][] bColumn = new double[matrix.getSize()][1];
        for (int i = 0; i < b.length; i++) {
            bColumn[i][0] = b[i];
        }
        final double[][] x = dense.solve(new Matrix(bColumn)).getArray();
        final double[] out = new double[matrix.getSize()];
        for (int i = 0; i < out.length; i++) {
            out[i] = x[i][0];
        }
        return out;
    }

    private static double[] solveSparse(final SparseMatrix matrix, final double[] b) {
        final double[] out = new double[matrix.getSize()];
        SparseLU.factorize(matrix).solve(b, out);
        return out;
    }

    private static void assertSolutionsMatch(final SparseMatrix matrix, final double[] b) {
        final double[] dense = solveDense(matrix, b);
        final double[] sparse = solveSparse(matrix, b);
        assertArrayEquals(dense, sparse, SOLUTION_TOLERANCE,
                "sparse LU must reproduce the dense reference solution");
    }

    /** Deterministic, diagonally dominant sparse system with a known pattern. */
    private static SparseMatrix randomDominantSystem(final long seed) {
        final Random random = new Random(seed);
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(RANDOM_SYSTEM_SIZE);
        for (int row = 0; row < RANDOM_SYSTEM_SIZE; row++) {
            triplets.add(row, row, DIAGONAL_DOMINANCE + random.nextDouble());
            for (int e = 0; e < ENTRIES_PER_ROW; e++) {
                final int col = random.nextInt(RANDOM_SYSTEM_SIZE);
                if (col != row) {
                    triplets.add(row, col, random.nextDouble());
                }
            }
        }
        return SparseMatrix.fromTriplets(RANDOM_SYSTEM_SIZE, triplets);
    }

    @Test
    void factorizeAndSolve_matchesDenseReferenceOnRandomSystem() {
        final SparseMatrix matrix = randomDominantSystem(42L);
        final double[] b = new double[RANDOM_SYSTEM_SIZE];
        for (int i = 0; i < b.length; i++) {
            b[i] = 1.0 + i;
        }
        assertSolutionsMatch(matrix, b);
    }

    @Test
    void duplicateTriplets_areSummedLikeDenseAccumulation() {
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(2);
        triplets.add(0, 0, 1.0);
        triplets.add(0, 0, 2.0);
        triplets.add(1, 0, 3.0);
        triplets.add(0, 1, 4.0);

        final double[][] dense = SparseMatrix.fromTriplets(2, triplets).toDense();

        assertEquals(3.0, dense[0][0], 0.0, "duplicate adds must accumulate");
        assertEquals(3.0, dense[1][0], 0.0);
        assertEquals(4.0, dense[0][1], 0.0);
        assertEquals(0.0, dense[1][1], 0.0);
        assertEquals(3, SparseMatrix.fromTriplets(2, triplets).getNonZeroCount(),
                "storage keeps one entry per summed position (explicit zero stays)");
    }

    @Test
    void partialPivoting_permutesRowsToAvoidZeroPivot() {
        // Zero diagonal forces a row interchange during factorization
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(2);
        triplets.add(0, 1, 2.0);
        triplets.add(1, 0, 3.0);
        triplets.add(1, 1, 1.0);
        final SparseMatrix matrix = SparseMatrix.fromTriplets(2, triplets);

        assertSolutionsMatch(matrix, new double[]{2.0, 4.0});
    }

    @Test
    void singularMatrix_throwsRuntimeException() {
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(2);
        triplets.add(0, 0, 1.0);
        triplets.add(1, 0, 2.0);
        // Column 1 entirely zero -> singular
        final SparseMatrix matrix = SparseMatrix.fromTriplets(2, triplets);

        assertThrows(RuntimeException.class, () -> SparseLU.factorize(matrix));
    }

    @Test
    void minimalSizes_solveExactly() {
        final TripletMatrixAccumulator one = new TripletMatrixAccumulator(1);
        one.add(0, 0, 2.0);
        final double[] x1 = new double[1];
        SparseLU.factorize(SparseMatrix.fromTriplets(1, one)).solve(new double[]{4.0}, x1);
        assertEquals(2.0, x1[0], SOLUTION_TOLERANCE);

        final TripletMatrixAccumulator two = new TripletMatrixAccumulator(2);
        two.add(0, 0, 4.0);
        two.add(0, 1, 1.0);
        two.add(1, 0, 1.0);
        two.add(1, 1, 3.0);
        assertSolutionsMatch(SparseMatrix.fromTriplets(2, two), new double[]{1.0, 2.0});
    }

    @Test
    void repeatedSolves_reuseFactorization() {
        final SparseMatrix matrix = randomDominantSystem(7L);
        final SparseLU factorization = SparseLU.factorize(matrix);

        final double[] x1 = new double[RANDOM_SYSTEM_SIZE];
        final double[] x2 = new double[RANDOM_SYSTEM_SIZE];
        factorization.solve(new double[RANDOM_SYSTEM_SIZE], x1);
        final double[] b2 = new double[RANDOM_SYSTEM_SIZE];
        b2[0] = 5.0;
        factorization.solve(b2, x2);

        final double[] reference1 = solveDense(matrix, new double[RANDOM_SYSTEM_SIZE]);
        final double[] reference2 = solveDense(matrix, b2);
        assertArrayEquals(reference1, x1, SOLUTION_TOLERANCE);
        assertArrayEquals(reference2, x2, SOLUTION_TOLERANCE);
    }

    @Test
    void cscConversion_rowSortsColumnsAndCountsNonZeros() {
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(3);
        triplets.add(2, 1, 1.0);
        triplets.add(0, 1, 2.0);
        triplets.add(1, 0, 3.0);
        final SparseMatrix matrix = SparseMatrix.fromTriplets(3, triplets);

        assertEquals(3, matrix.getSize());
        assertEquals(3, matrix.getNonZeroCount());
        // Column 0: row 1; column 1: rows 0 and 2 (row-sorted); column 2: empty
        assertArrayEquals(new int[]{0, 1, 3, 3}, matrix.getColumnPointers());
        assertEquals(1, matrix.getRowIndices()[0]);
        assertEquals(0, matrix.getRowIndices()[1]);
        assertEquals(2, matrix.getRowIndices()[2]);
        assertTrue(matrix.toDense()[2][1] == 1.0);
    }

    /** Computes relative residual ||A*x - b||_2 / ||b||_2 directly from CSC storage. */
    private static double relativeResidual(final SparseMatrix matrix, final double[] x, final double[] b) {
        final int n = matrix.getSize();
        final int[] colPtr = matrix.getColumnPointers();
        final int[] rowIdx = matrix.getRowIndices();
        final double[] vals = matrix.getValues();
        final double[] ax = new double[n];
        for (int col = 0; col < n; col++) {
            final double xCol = x[col];
            for (int e = colPtr[col]; e < colPtr[col + 1]; e++) {
                ax[rowIdx[e]] += vals[e] * xCol;
            }
        }
        double errSq = 0.0;
        double bSq = 0.0;
        for (int i = 0; i < n; i++) {
            final double diff = ax[i] - b[i];
            errSq += diff * diff;
            bSq += b[i] * b[i];
        }
        return Math.sqrt(errSq) / Math.max(1.0, Math.sqrt(bSq));
    }

    /** Builds a sparse circuit-like MNA matrix with forced pivoting blocks. */
    private static SparseMatrix circuitLikeMatrix(final int n, final long seed) {
        final Random rng = new Random(seed);
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(n);
        for (int i = 0; i < n; i++) {
            final double g = 1.0 + rng.nextDouble() * 10.0;
            if (i % 5 == 0 && i + 1 < n) {
                // Voltage-source-like zero diagonal block forcing partial pivoting
                triplets.add(i, i + 1, 1.0);
                triplets.add(i + 1, i, 1.0);
                triplets.add(i + 1, i + 1, g);
            } else if (i % 5 != 1) {
                triplets.add(i, i, g + 2.0);
            }
            if (i + 1 < n) {
                triplets.add(i, i + 1, -0.5);
                triplets.add(i + 1, i, -0.5);
            }
            if (i + 2 < n && (i % 4 == 0)) {
                final double c = 0.2 + rng.nextDouble() * 0.3;
                triplets.add(i, i + 2, -c);
                triplets.add(i + 2, i, -c);
            }
        }
        return SparseMatrix.fromTriplets(n, triplets);
    }

    @Test
    void circuitLikeSparseSystems_residualBelow1e10ForSizes50_200_500() {
        for (final int n : new int[]{50, 200, 500}) {
            final SparseMatrix matrix = circuitLikeMatrix(n, 100L + n);
            final double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                b[i] = 1.0 + (i % 7) * 0.5;
            }
            final double[] x = solveSparse(matrix, b);
            final double residual = relativeResidual(matrix, x, b);
            assertTrue(residual < 1e-10,
                    "Expected residual < 1e-10 for N=" + n + ", got " + residual);
        }
    }

    @Test
    void relativePivotCheck_detectsLinearlyDependentAndRoundoffSingularMatrices() {
        // Linearly dependent rows (row 2 = row 1 - row 0)
        final TripletMatrixAccumulator dep = new TripletMatrixAccumulator(3);
        dep.add(0, 0, 1.0);
        dep.add(0, 1, 1.0);
        dep.add(1, 0, 1.0);
        dep.add(1, 1, 2.0);
        dep.add(1, 2, 1.0);
        dep.add(2, 1, 1.0);
        dep.add(2, 2, 1.0);
        assertThrows(RuntimeException.class, () -> SparseLU.factorize(SparseMatrix.fromTriplets(3, dep)));

        // Roundoff-collapsed pivot (relative residual 1e-16 < 1e-15)
        final TripletMatrixAccumulator near = new TripletMatrixAccumulator(2);
        near.add(0, 0, 1.0);
        near.add(0, 1, 2.0);
        near.add(1, 0, 1.0);
        near.add(1, 1, 2.0 + 1e-16);
        assertThrows(RuntimeException.class, () -> SparseLU.factorize(SparseMatrix.fromTriplets(2, near)));

        // Scaled roundoff-collapsed pivot (1e8 scale)
        final TripletMatrixAccumulator scaledNear = new TripletMatrixAccumulator(2);
        scaledNear.add(0, 0, 1e8);
        scaledNear.add(0, 1, 2e8);
        scaledNear.add(1, 0, 1e8);
        scaledNear.add(1, 1, 2e8 + 1e-8);
        assertThrows(RuntimeException.class, () -> SparseLU.factorize(SparseMatrix.fromTriplets(2, scaledNear)));
    }

    @Test
    void illConditionedStiffMnaMatrices_spanning1eNeg7To1e9_factorizeAndSolveAccurately() {
        // Decoupled stiff blocks: G_on = 1e9, G_off = 1e-7
        final TripletMatrixAccumulator diagStiff = new TripletMatrixAccumulator(4);
        diagStiff.add(0, 0, 1e9);
        diagStiff.add(0, 1, -1e9);
        diagStiff.add(1, 0, -1e9);
        diagStiff.add(1, 1, 1e9 + 1.0);
        diagStiff.add(2, 2, 1e-7);
        diagStiff.add(2, 3, -1e-7);
        diagStiff.add(3, 2, -1e-7);
        diagStiff.add(3, 3, 2e-7);
        final SparseMatrix diagMatrix = SparseMatrix.fromTriplets(4, diagStiff);
        final double[] b = {1e3, 2.0, 1e-7, 3e-7};
        final double[] x = solveSparse(diagMatrix, b);
        assertTrue(relativeResidual(diagMatrix, x, b) < 1e-10);
        // Adding rows 0 & 1 gives x1 = 1002; adding rows 2 & 3 gives 1e-7*x3 = 4e-7 -> x3 = 4
        assertEquals(1002.0, x[1], 1e-6);
        assertEquals(4.0, x[3], 1e-9);

        // Upper-triangular matrix with huge entry above diagonal and tiny valid pivot
        final TripletMatrixAccumulator upperStiff = new TripletMatrixAccumulator(2);
        upperStiff.add(0, 0, 1.0);
        upperStiff.add(0, 1, 1e9);
        upperStiff.add(1, 1, 1e-7);
        final SparseMatrix upperMatrix = SparseMatrix.fromTriplets(2, upperStiff);
        final double[] bUpper = {1e9 + 1.0, 1e-7};
        final double[] xUpper = solveSparse(upperMatrix, bUpper);
        assertEquals(1.0, xUpper[0], 1e-6);
        assertEquals(1.0, xUpper[1], 1e-12);
    }

    @Test
    void longChain_iterativeReachHandlesDeepDependencies() {
        final int n = 400;
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(n);
        for (int i = 0; i < n; i++) {
            triplets.add(i, i, 2.0);
            if (i + 1 < n) {
                triplets.add(i + 1, i, -1.0);
            }
        }
        // Reverse coupling from last row to first forces deep reachability chain
        triplets.add(0, n - 1, -0.5);
        final SparseMatrix matrix = SparseMatrix.fromTriplets(n, triplets);
        final double[] b = new double[n];
        b[0] = 1.0;
        final double[] x = solveSparse(matrix, b);
        assertTrue(relativeResidual(matrix, x, b) < 1e-10);
    }

    @Test
    void updateValuesFromTriplets_updatesInPlaceAndDetectsPatternMismatch() {
        final TripletMatrixAccumulator initial = new TripletMatrixAccumulator(3);
        initial.add(0, 0, 2.0);
        initial.add(0, 0, 1.0);
        initial.add(1, 0, 4.0);
        initial.add(1, 1, 5.0);
        initial.add(2, 2, 6.0);
        final SparseMatrix matrix = SparseMatrix.fromTriplets(3, initial);
        final int[] origColPtr = matrix.getColumnPointers();
        final int[] origRowIdx = matrix.getRowIndices();
        final double[] origVals = matrix.getValues();

        // Different triplet order, duplicate accumulation, and one omitted entry (-> 0.0)
        final TripletMatrixAccumulator updated = new TripletMatrixAccumulator(3);
        updated.add(2, 2, 10.0);
        updated.add(0, 0, 3.0);
        updated.add(1, 1, 7.0);
        updated.add(0, 0, 2.0);
        assertTrue(matrix.updateValuesFromTriplets(updated));
        assertTrue(matrix.getColumnPointers() == origColPtr);
        assertTrue(matrix.getRowIndices() == origRowIdx);
        assertTrue(matrix.getValues() == origVals);

        final double[][] dense = matrix.toDense();
        assertEquals(5.0, dense[0][0], 0.0);
        assertEquals(0.0, dense[1][0], 0.0, "omitted entry in existing pattern must zero out");
        assertEquals(7.0, dense[1][1], 0.0);
        assertEquals(10.0, dense[2][2], 0.0);

        // New entry outside pattern -> false
        final TripletMatrixAccumulator expanded = new TripletMatrixAccumulator(3);
        expanded.add(0, 0, 1.0);
        expanded.add(0, 2, 9.0);
        assertEquals(false, matrix.updateValuesFromTriplets(expanded));

        // Null / wrong size / out-of-bounds col -> false
        assertEquals(false, matrix.updateValuesFromTriplets(null));
        assertEquals(false, matrix.updateValuesFromTriplets(new TripletMatrixAccumulator(4)));
        final TripletMatrixAccumulator badCol = new TripletMatrixAccumulator(3);
        badCol.add(0, 3, 1.0);
        assertEquals(false, matrix.updateValuesFromTriplets(badCol));
    }

    @Test
    void updateValuesFromTriplets_wideColumnUsesBinarySearchPath() {
        final int n = 24;
        final TripletMatrixAccumulator t1 = new TripletMatrixAccumulator(n);
        for (int r = 0; r < n; r++) {
            t1.add(r, 0, 1.0);
        }
        final SparseMatrix matrix = SparseMatrix.fromTriplets(n, t1);

        final TripletMatrixAccumulator t2 = new TripletMatrixAccumulator(n);
        for (int r = n - 1; r >= 0; r--) {
            t2.add(r, 0, 2.0 * (r + 1));
        }
        assertTrue(matrix.updateValuesFromTriplets(t2));
        final double[][] dense = matrix.toDense();
        for (int r = 0; r < n; r++) {
            assertEquals(2.0 * (r + 1), dense[r][0], 0.0);
        }

        // Missing row in wide column returns false
        final TripletMatrixAccumulator t3 = new TripletMatrixAccumulator(n);
        t3.add(5, 1, 1.0);
        assertEquals(false, matrix.updateValuesFromTriplets(t3));
    }

    @Test
    void solveInto_matchesSolveSupportsAliasedOutputAndValidatesWorkspace() {
        final SparseMatrix matrix = randomDominantSystem(99L);
        final SparseLU lu = SparseLU.factorize(matrix);
        final double[] b = new double[RANDOM_SYSTEM_SIZE];
        for (int i = 0; i < b.length; i++) {
            b[i] = Math.sin(i + 1.0);
        }

        final double[] expected = new double[RANDOM_SYSTEM_SIZE];
        lu.solve(b, expected);

        final double[] workspace = new double[RANDOM_SYSTEM_SIZE];
        final double[] actual = new double[RANDOM_SYSTEM_SIZE];
        lu.solveInto(b, actual, workspace);
        assertArrayEquals(expected, actual, 0.0);

        // b == out aliasing is safe
        final double[] inPlace = b.clone();
        lu.solveInto(inPlace, inPlace, workspace);
        assertArrayEquals(expected, inPlace, 0.0);

        // Invalid / aliased workspace rejected
        assertThrows(IllegalArgumentException.class, () -> lu.solveInto(b, actual, actual));
        assertThrows(IllegalArgumentException.class, () -> lu.solveInto(b, actual, b));
        assertThrows(IllegalArgumentException.class, () -> lu.solveInto(null, actual, workspace));
        assertThrows(IllegalArgumentException.class, () -> lu.solveInto(b, null, workspace));
        assertThrows(IllegalArgumentException.class, () -> lu.solveInto(b, actual, null));
        assertThrows(IllegalArgumentException.class,
                () -> lu.solveInto(b, actual, new double[RANDOM_SYSTEM_SIZE - 1]));
    }

    /** Builds a 2D k x k resistive mesh/grid matrix of order n (with k*k <= n). */
    private static SparseMatrix meshMatrix(final int n) {
        final int cols = (int) Math.ceil(Math.sqrt(n));
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(n);
        for (int i = 0; i < n; i++) {
            final int r = i / cols;
            final int c = i % cols;
            double diag = 1.0;
            if (r > 0) {
                triplets.add(i, i - cols, -1.0);
                diag += 1.0;
            }
            if (r + 1 < (n + cols - 1) / cols && i + cols < n) {
                triplets.add(i, i + cols, -1.0);
                diag += 1.0;
            }
            if (c > 0) {
                triplets.add(i, i - 1, -1.0);
                diag += 1.0;
            }
            if (c + 1 < cols && i + 1 < n) {
                triplets.add(i, i + 1, -1.0);
                diag += 1.0;
            }
            triplets.add(i, i, diag);
        }
        return SparseMatrix.fromTriplets(n, triplets);
    }

    /** Builds an arrow matrix with dense row 0 and column 0 (worst case for natural LU). */
    private static SparseMatrix arrowMatrix(final int n) {
        final TripletMatrixAccumulator triplets = new TripletMatrixAccumulator(n);
        triplets.add(0, 0, n + 10.0);
        for (int i = 1; i < n; i++) {
            triplets.add(i, i, 4.0);
            triplets.add(0, i, 0.5);
            triplets.add(i, 0, 0.5);
        }
        return SparseMatrix.fromTriplets(n, triplets);
    }

    @Test
    void fillReducingOrdering_reducesFillInAndMeetsResidualOnCircuitMeshAndArrowMatrices() {
        for (final int n : new int[]{100, 300, 500}) {
            final double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                b[i] = 1.0 + (i % 11) * 0.25;
            }
            final double[] x = new double[n];

            // Arrow matrix: worst case for natural ordering O(N^2) -> O(N) with AMD
            final SparseMatrix arrow = arrowMatrix(n);
            final long t0 = System.nanoTime();
            final SparseLU arrowNat = SparseLU.factorize(arrow, null);
            final long tNat = System.nanoTime() - t0;
            arrowNat.solve(b, x);
            assertTrue(relativeResidual(arrow, x, b) < 1e-10,
                    "Arrow natural residual >= 1e-10 for N=" + n);

            final long t1 = System.nanoTime();
            final int[] arrowPerm = SparseLU.computeColumnOrdering(arrow);
            final SparseLU arrowOrd = SparseLU.factorize(arrow, arrowPerm);
            final long tOrd = System.nanoTime() - t1;
            arrowOrd.solve(b, x);
            final double arrowRes = relativeResidual(arrow, x, b);
            assertTrue(arrowRes < 1e-10, "Arrow ordered residual=" + arrowRes + " for N=" + n);
            assertTrue(arrowOrd.getFactorNonZeroCount() < arrowNat.getFactorNonZeroCount(),
                    "Expected AMD ordering to cut fill-in on arrow N=" + n);
            System.out.printf("BENCH arrow N=%d natural_nnz=%d ordered_nnz=%d nat_ms=%.3f ord_ms=%.3f res=%.2e%n",
                    n, arrowNat.getFactorNonZeroCount(), arrowOrd.getFactorNonZeroCount(),
                    tNat / 1e6, tOrd / 1e6, arrowRes);

            // 2D Mesh matrix
            final SparseMatrix mesh = meshMatrix(n);
            final long m0 = System.nanoTime();
            final SparseLU meshNat = SparseLU.factorize(mesh, null);
            final long mNat = System.nanoTime() - m0;
            meshNat.solve(b, x);
            assertTrue(relativeResidual(mesh, x, b) < 1e-10,
                    "Mesh natural residual >= 1e-10 for N=" + n);

            final long m1 = System.nanoTime();
            final int[] meshPerm = SparseLU.computeColumnOrdering(mesh);
            final SparseLU meshOrd = SparseLU.factorize(mesh, meshPerm);
            final long mOrd = System.nanoTime() - m1;
            meshOrd.solve(b, x);
            final double meshRes = relativeResidual(mesh, x, b);
            assertTrue(meshRes < 1e-10, "Mesh ordered residual=" + meshRes + " for N=" + n);
            assertTrue(meshOrd.getFactorNonZeroCount() <= meshNat.getFactorNonZeroCount(),
                    "Expected AMD ordering not to increase fill-in on mesh N=" + n);
            System.out.printf("BENCH mesh N=%d natural_nnz=%d ordered_nnz=%d nat_ms=%.3f ord_ms=%.3f res=%.2e%n",
                    n, meshNat.getFactorNonZeroCount(), meshOrd.getFactorNonZeroCount(),
                    mNat / 1e6, mOrd / 1e6, meshRes);

            // Circuit-like MNA matrix with forced pivoting blocks
            final SparseMatrix circuit = circuitLikeMatrix(n, 200L + n);
            final long c0 = System.nanoTime();
            final SparseLU circuitNat = SparseLU.factorize(circuit, null);
            final long cNat = System.nanoTime() - c0;
            final long c1 = System.nanoTime();
            final int[] circuitPerm = SparseLU.computeColumnOrdering(circuit);
            final SparseLU circuitOrd = SparseLU.factorize(circuit, circuitPerm);
            final long cOrd = System.nanoTime() - c1;
            circuitOrd.solve(b, x);
            final double circuitRes = relativeResidual(circuit, x, b);
            assertTrue(circuitRes < 1e-10, "Circuit ordered residual=" + circuitRes + " for N=" + n);
            System.out.printf("BENCH circuit N=%d natural_nnz=%d ordered_nnz=%d nat_ms=%.3f ord_ms=%.3f res=%.2e%n",
                    n, circuitNat.getFactorNonZeroCount(), circuitOrd.getFactorNonZeroCount(),
                    cNat / 1e6, cOrd / 1e6, circuitRes);
        }
    }

    @Test
    void columnOrdering_validatesPermutationAndMatchesNaturalBelowThreshold() {
        final SparseMatrix small = randomDominantSystem(12L);
        assertEquals(null, SparseLU.computeColumnOrdering(small),
                "Matrices below FILL_REDUCING_ORDER_THRESHOLD use natural ordering");

        final int n = small.getSize();
        assertThrows(IllegalArgumentException.class,
                () -> SparseLU.factorize(small, new int[n - 1]));
        final int[] dup = new int[n];
        assertThrows(IllegalArgumentException.class,
                () -> SparseLU.factorize(small, dup));
        final int[] oob = new int[n];
        for (int i = 0; i < n; i++) {
            oob[i] = i;
        }
        oob[0] = n;
        assertThrows(IllegalArgumentException.class,
                () -> SparseLU.factorize(small, oob));

        // Explicit non-trivial reverse permutation reproduces the same solution
        final int[] rev = new int[n];
        for (int i = 0; i < n; i++) {
            rev[i] = n - 1 - i;
        }
        final double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            b[i] = i + 1.0;
        }
        final double[] xNat = new double[n];
        final double[] xRev = new double[n];
        SparseLU.factorize(small, null).solve(b, xNat);
        final SparseLU revLu = SparseLU.factorize(small, rev);
        revLu.solve(b, xRev);
        assertArrayEquals(xNat, xRev, SOLUTION_TOLERANCE);
        assertArrayEquals(rev, revLu.getColumnPermutation());
    }
}
