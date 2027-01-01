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

/**
 * Sparse LU factorization with partial pivoting for square CSC matrices.
 *
 * <p>Left-looking Gilbert-Peierls algorithm: for each column {@code k}, an
 * iterative DFS over previously finished {@code L} columns computes the exact
 * topological reachability set of rows that can become non-zero, then values
 * are propagated strictly over those columns. Row interchanges are tracked
 * purely through the bijective permutation arrays {@code rowOfPos} and
 * {@code posOfRow}, so stored {@code L} and {@code U} columns hold immutable
 * <em>original</em> row indices and pivoting swaps take O(1) time without
 * scanning any stored column or marker array.
 *
 * <p>Factorization satisfies {@code PA = L U} with {@code L} unit lower
 * triangular (implicit unit diagonal) and {@code U} diagonal pivots cached in
 * {@code diag[]} for O(1) lookup during back substitution.
 *
 * <p>Solves: forward substitution {@code L y = P b}, back substitution
 * {@code U x = y}. Pivoting permutes the equations only, so the solution is
 * already in original unknown coordinates. Instances are immutable and safe
 * for concurrent reuse across threads.
 *
 * @see SparseMatrix
 */
public final class SparseLU {

    /**
     * Relative pivot cancellation threshold compared against the largest
     * magnitude term accumulated into the active candidate rows
     * ({@code posOfRow[r] >= k}). Detects true linear dependence and
     * roundoff-collapsed pivots without falsely rejecting stiff MNA matrices
     * spanning {@code 1e-7..1e9}.
     */
    private static final double SINGULARITY_RELATIVE_TOLERANCE = 1e-15;

    /** Shared empty arrays avoiding per-column allocations for empty L/U columns. */
    private static final int[] EMPTY_INTS = new int[0];
    private static final double[] EMPTY_DOUBLES = new double[0];

    private final int size;

    /** L columns below the diagonal (unit diagonal implicit), indexed by original row. */
    private final int[][] lowerRows;
    private final double[][] lowerValues;

    /** U columns strictly above the diagonal, indexed by original row. */
    private final int[][] upperRows;
    private final double[][] upperValues;

    /** Cached diagonal pivots of U: {@code diag[k] = U(k, k)}. */
    private final double[] diag;

    /** {@code rowOfPos[permutedPosition] = originalRow} (pivot equation order). */
    private final int[] rowOfPos;

    private SparseLU(final int size, final int[][] lowerRows, final double[][] lowerValues,
                     final int[][] upperRows, final double[][] upperValues,
                     final double[] diag, final int[] rowOfPos) {
        this.size = size;
        this.lowerRows = lowerRows;
        this.lowerValues = lowerValues;
        this.upperRows = upperRows;
        this.upperValues = upperValues;
        this.diag = diag;
        this.rowOfPos = rowOfPos;
    }

    /**
     * Factorizes the given CSC matrix with partial pivoting.
     *
     * @param matrix CSC matrix to factorize
     * @return immutable LU factorization supporting repeated solves
     *
     * @throws RuntimeException if the matrix is singular (a pivot column has
     *                          no pivot above the scale-aware cancellation threshold)
     */
    public static SparseLU factorize(final SparseMatrix matrix) {
        final int n = matrix.getSize();
        final int[] columnPointers = matrix.getColumnPointers();
        final int[] rowIndices = matrix.getRowIndices();
        final double[] values = matrix.getValues();

        final int[][] lowerRows = new int[n][];
        final double[][] lowerValues = new double[n][];
        final int[][] upperRows = new int[n][];
        final double[][] upperValues = new double[n][];
        final double[] diag = new double[n];

        // Bijection between elimination position p and original row index r
        final int[] rowOfPos = new int[n];
        final int[] posOfRow = new int[n];
        for (int i = 0; i < n; i++) {
            rowOfPos[i] = i;
            posOfRow[i] = i;
        }

        // Work arrays indexed by original row index r
        final double[] work = new double[n];
        final boolean[] marked = new boolean[n];
        final int[] stack = new int[n];
        final int[] dfsNode = new int[n];
        final int[] dfsEdge = new int[n];

        for (int k = 0; k < n; k++) {
            int top = n;
            double pivotRowScale = 0.0;

            // Scatter A(:, k) and build topological reachability over finished L columns
            for (int i = columnPointers[k]; i < columnPointers[k + 1]; i++) {
                final double val = values[i];
                if (val == 0.0) {
                    continue;
                }
                final int r = rowIndices[i];
                work[r] += val;
                if (posOfRow[r] >= k) {
                    final double absVal = Math.abs(val);
                    if (absVal > pivotRowScale) {
                        pivotRowScale = absVal;
                    }
                    final double absWork = Math.abs(work[r]);
                    if (absWork > pivotRowScale) {
                        pivotRowScale = absWork;
                    }
                }
                if (!marked[r]) {
                    top = reachIterative(r, k, posOfRow, lowerRows, marked,
                            stack, top, dfsNode, dfsEdge);
                }
            }

            // Left-looking update strictly along reachable columns in topological order
            for (int t = top; t < n; t++) {
                final int r = stack[t];
                final int col = posOfRow[r];
                if (col >= k) {
                    continue;
                }
                final double uIk = work[r];
                if (uIk == 0.0) {
                    continue;
                }
                final int[] lRows = lowerRows[col];
                final double[] lVals = lowerValues[col];
                final int lLen = lRows.length;
                for (int e = 0; e < lLen; e++) {
                    final int target = lRows[e];
                    final double term = lVals[e] * uIk;
                    final double updated = work[target] - term;
                    work[target] = updated;
                    if (posOfRow[target] >= k) {
                        final double absTerm = Math.abs(term);
                        if (absTerm > pivotRowScale) {
                            pivotRowScale = absTerm;
                        }
                        final double absUpdated = Math.abs(updated);
                        if (absUpdated > pivotRowScale) {
                            pivotRowScale = absUpdated;
                        }
                    }
                }
            }

            // Partial pivot among reachable rows at elimination position >= k
            int pivotRow = -1;
            double pivotMagnitude = 0.0;
            for (int t = top; t < n; t++) {
                final int r = stack[t];
                if (posOfRow[r] >= k) {
                    final double magnitude = Math.abs(work[r]);
                    if (magnitude > pivotRowScale) {
                        pivotRowScale = magnitude;
                    }
                    if (magnitude > pivotMagnitude) {
                        pivotMagnitude = magnitude;
                        pivotRow = r;
                    }
                }
            }
            final double threshold = Math.max(Double.MIN_NORMAL,
                    pivotRowScale * SINGULARITY_RELATIVE_TOLERANCE);
            if (pivotRow < 0 || !(pivotMagnitude > threshold)) {
                throw new RuntimeException(
                        "Matrix is singular: no pivot above relative threshold in column " + k);
            }

            // O(1) row interchange: only update the permutation bijection
            final int pivotPos = posOfRow[pivotRow];
            if (pivotPos != k) {
                final int oldRowAtK = rowOfPos[k];
                rowOfPos[k] = pivotRow;
                rowOfPos[pivotPos] = oldRowAtK;
                posOfRow[pivotRow] = k;
                posOfRow[oldRowAtK] = pivotPos;
            }

            final double pivot = work[pivotRow];
            diag[k] = pivot;

            // Count exact U (pos < k) and L (pos > k) entries for column k
            int uLen = 0;
            int lLen = 0;
            for (int t = top; t < n; t++) {
                final int r = stack[t];
                final double w = work[r];
                if (w != 0.0 && r != pivotRow) {
                    if (posOfRow[r] < k) {
                        uLen++;
                    } else {
                        lLen++;
                    }
                }
            }

            final int[] uR = (uLen == 0) ? EMPTY_INTS : new int[uLen];
            final double[] uV = (uLen == 0) ? EMPTY_DOUBLES : new double[uLen];
            final int[] lR = (lLen == 0) ? EMPTY_INTS : new int[lLen];
            final double[] lV = (lLen == 0) ? EMPTY_DOUBLES : new double[lLen];
            int uIdx = 0;
            int lIdx = 0;
            for (int t = top; t < n; t++) {
                final int r = stack[t];
                final double w = work[r];
                work[r] = 0.0;
                marked[r] = false;
                if (w != 0.0 && r != pivotRow) {
                    if (posOfRow[r] < k) {
                        uR[uIdx] = r;
                        uV[uIdx] = w;
                        uIdx++;
                    } else {
                        lR[lIdx] = r;
                        lV[lIdx] = w / pivot;
                        lIdx++;
                    }
                }
            }
            upperRows[k] = uR;
            upperValues[k] = uV;
            lowerRows[k] = lR;
            lowerValues[k] = lV;
        }

        return new SparseLU(n, lowerRows, lowerValues, upperRows, upperValues, diag, rowOfPos);
    }

    /**
     * Iterative post-order DFS computing the topological reachability set of
     * {@code startRow} through finished {@code L} columns ({@code posOfRow < k}).
     * Avoids recursion so arbitrarily long circuit chains cannot overflow the stack.
     */
    private static int reachIterative(final int startRow, final int k, final int[] posOfRow,
                                      final int[][] lowerRows, final boolean[] marked,
                                      final int[] stack, int top,
                                      final int[] dfsNode, final int[] dfsEdge) {
        int head = 0;
        marked[startRow] = true;
        dfsNode[0] = startRow;
        dfsEdge[0] = 0;

        while (head >= 0) {
            final int cur = dfsNode[head];
            final int curCol = posOfRow[cur];
            if (curCol >= k) {
                stack[--top] = cur;
                head--;
                continue;
            }
            final int[] lRows = lowerRows[curCol];
            final int lLen = lRows.length;
            int edge = dfsEdge[head];
            boolean pushed = false;
            while (edge < lLen) {
                final int next = lRows[edge++];
                if (!marked[next]) {
                    marked[next] = true;
                    dfsEdge[head] = edge;
                    head++;
                    dfsNode[head] = next;
                    dfsEdge[head] = 0;
                    pushed = true;
                    break;
                }
            }
            if (!pushed) {
                stack[--top] = cur;
                head--;
            }
        }
        return top;
    }

    /**
     * Solves {@code A x = b} using the factorization, allocating a single
     * temporary workspace vector. For allocation-free repeated solves, prefer
     * {@link #solveInto(double[], double[], double[])}.
     *
     * @param b right-hand side vector (indexed by original row)
     * @param out destination vector receiving x (indexed by original row)
     */
    public void solve(final double[] b, final double[] out) {
        solveInto(b, out, new double[size]);
    }

    /**
     * Solves {@code A x = b} without heap allocations using a caller-supplied
     * workspace buffer. Keeps {@code SparseLU} strictly immutable and
     * thread-safe when each caller/thread owns its workspace.
     *
     * <p>{@code b} and {@code out} may alias each other safely because {@code b}
     * is copied into {@code workspace} before {@code out} is written.
     * {@code workspace} must not alias either {@code b} or {@code out}.
     *
     * @param b right-hand side vector (length {@code >= size})
     * @param out destination vector receiving x (length {@code >= size})
     * @param workspace reusable scratch vector (length {@code >= size})
     * @throws IllegalArgumentException if any array is null, too short, or
     *         {@code workspace} aliases {@code b} or {@code out}
     */
    public void solveInto(final double[] b, final double[] out, final double[] workspace) {
        if (b == null || out == null || workspace == null
                || b.length < size || out.length < size || workspace.length < size) {
            throw new IllegalArgumentException(
                    "Vector and workspace dimensions must be at least matrix size " + size);
        }
        if (workspace == b || workspace == out) {
            throw new IllegalArgumentException(
                    "Workspace must not alias input vector b or output vector out.");
        }

        // Forward substitution L y = P b with y indexed by original row
        System.arraycopy(b, 0, workspace, 0, size);
        for (int k = 0; k < size; k++) {
            final int pivotRow = rowOfPos[k];
            final double yk = workspace[pivotRow];
            if (yk == 0.0) {
                continue;
            }
            final int[] rows = lowerRows[k];
            final double[] vals = lowerValues[k];
            for (int e = 0; e < rows.length; e++) {
                workspace[rows[e]] -= vals[e] * yk;
            }
        }

        // Back substitution U x = y using O(1) cached diagonal pivots
        for (int k = size - 1; k >= 0; k--) {
            final int pivotRow = rowOfPos[k];
            final double xk = workspace[pivotRow] / diag[k];
            out[k] = xk;
            if (xk == 0.0) {
                continue;
            }
            final int[] rows = upperRows[k];
            final double[] vals = upperValues[k];
            for (int e = 0; e < rows.length; e++) {
                workspace[rows[e]] -= vals[e] * xk;
            }
        }
    }
}
