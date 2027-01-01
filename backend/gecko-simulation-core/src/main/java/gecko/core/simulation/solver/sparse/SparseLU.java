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
 * <p>Factorization satisfies {@code P A Q = L U} with {@code L} unit lower
 * triangular (implicit unit diagonal), {@code U} diagonal pivots cached in
 * {@code diag[]} for O(1) lookup during back substitution, and optional
 * fill-reducing column permutation {@code Q} computed via quotient-graph
 * approximate minimum degree on {@code A + A^T} for {@code N >= 64}.
 *
 * <p>Solves: forward substitution {@code L y = P b}, back substitution
 * {@code U z = y}, and column unpermutation {@code x = Q z}. Instances are
 * immutable and safe for concurrent reuse across threads.
 *
 * @see SparseMatrix
 */
public final class SparseLU {

    /**
     * Matrix order at or above which {@link #computeColumnOrdering(SparseMatrix)}
     * applies fill-reducing approximate minimum degree column ordering.
     */
    public static final int FILL_REDUCING_ORDER_THRESHOLD = 64;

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

    /**
     * Optional fill-reducing column permutation {@code colPerm[k] = originalCol}.
     * {@code null} denotes the identity ordering.
     */
    private final int[] colPerm;

    private final int lowerNonZeroCount;
    private final int upperNonZeroCount;

    private SparseLU(final int size, final int[][] lowerRows, final double[][] lowerValues,
                     final int[][] upperRows, final double[][] upperValues,
                     final double[] diag, final int[] rowOfPos, final int[] colPerm,
                     final int lowerNonZeroCount, final int upperNonZeroCount) {
        this.size = size;
        this.lowerRows = lowerRows;
        this.lowerValues = lowerValues;
        this.upperRows = upperRows;
        this.upperValues = upperValues;
        this.diag = diag;
        this.rowOfPos = rowOfPos;
        this.colPerm = colPerm;
        this.lowerNonZeroCount = lowerNonZeroCount;
        this.upperNonZeroCount = upperNonZeroCount;
    }

    /**
     * Factorizes the given CSC matrix with partial pivoting, automatically
     * computing a fill-reducing column ordering when
     * {@code matrix.getSize() >=} {@link #FILL_REDUCING_ORDER_THRESHOLD}.
     *
     * @param matrix CSC matrix to factorize
     * @return immutable LU factorization supporting repeated solves
     *
     * @throws RuntimeException if the matrix is singular (a pivot column has
     *                          no pivot above the scale-aware cancellation threshold)
     */
    public static SparseLU factorize(final SparseMatrix matrix) {
        return factorize(matrix, computeColumnOrdering(matrix));
    }

    /**
     * Factorizes the given CSC matrix with partial pivoting using a caller-supplied
     * column permutation {@code colPerm} ({@code colPerm[k] = originalCol}), or
     * natural ordering when {@code colPerm == null}.
     *
     * <p>Use this overload with {@link #computeColumnOrdering(SparseMatrix)} to
     * reuse a cached ordering across repeated numerical refactorizations with
     * an unchanged sparsity pattern.
     *
     * @param matrix CSC matrix to factorize
     * @param colPerm permutation of {@code [0, size)}, or {@code null} for natural order
     * @return immutable LU factorization supporting repeated solves
     * @throws IllegalArgumentException if {@code colPerm} is non-null and invalid
     * @throws RuntimeException if the matrix is singular
     */
    public static SparseLU factorize(final SparseMatrix matrix, final int[] colPerm) {
        final int n = matrix.getSize();
        final int[] ownedColPerm = validateAndCopyPermutation(colPerm, n);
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

        int totalLowerNnz = 0;
        int totalUpperNnz = 0;

        for (int k = 0; k < n; k++) {
            final int origCol = (ownedColPerm != null) ? ownedColPerm[k] : k;
            int top = n;
            double pivotRowScale = 0.0;

            // Scatter A(:, origCol) and build topological reachability over finished L columns
            for (int i = columnPointers[origCol]; i < columnPointers[origCol + 1]; i++) {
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
            totalUpperNnz += uLen;
            totalLowerNnz += lLen;
        }

        return new SparseLU(n, lowerRows, lowerValues, upperRows, upperValues, diag,
                rowOfPos, ownedColPerm, totalLowerNnz, totalUpperNnz);
    }

    /**
     * Computes a fill-reducing column ordering {@code Q} ({@code colPerm[k] = originalCol})
     * using quotient-graph approximate minimum degree on the symmetrized pattern
     * {@code (A + A^T) \ diag}.
     *
     * <p>Returns {@code null} (meaning identity/natural ordering) when
     * {@code matrix.getSize() <} {@link #FILL_REDUCING_ORDER_THRESHOLD} or when
     * the computed ordering is already the identity permutation.
     *
     * @param matrix CSC matrix whose sparsity pattern is analyzed
     * @return permutation array of length {@code N}, or {@code null} for natural ordering
     */
    public static int[] computeColumnOrdering(final SparseMatrix matrix) {
        final int n = matrix.getSize();
        if (n < FILL_REDUCING_ORDER_THRESHOLD) {
            return null;
        }
        return computeApproximateMinimumDegree(matrix);
    }

    /**
     * Quotient-graph approximate minimum degree (AMD-style) ordering on the
     * symmetric off-diagonal graph of {@code matrix}.
     *
     * <p>Uses degree buckets for O(1) insert/remove/min-degree lookup and
     * element absorption so dense hubs (e.g. arrow matrices) are eliminated
     * last in O(N) time and memory without materializing fill cliques.
     */
    static int[] computeApproximateMinimumDegree(final SparseMatrix matrix) {
        final int n = matrix.getSize();
        final int[] colPtr = matrix.getColumnPointers();
        final int[] rowIdx = matrix.getRowIndices();

        // Count symmetric off-diagonal degrees (with duplicates before deduplication)
        final int[] rawDeg = new int[n];
        for (int c = 0; c < n; c++) {
            for (int e = colPtr[c]; e < colPtr[c + 1]; e++) {
                final int r = rowIdx[e];
                if (r != c) {
                    rawDeg[r]++;
                    rawDeg[c]++;
                }
            }
        }

        // Fill raw symmetric adjacency lists
        final int[][] vars = new int[n][];
        final int[] varLen = new int[n];
        for (int i = 0; i < n; i++) {
            vars[i] = (rawDeg[i] == 0) ? EMPTY_INTS : new int[rawDeg[i]];
        }
        for (int c = 0; c < n; c++) {
            for (int e = colPtr[c]; e < colPtr[c + 1]; e++) {
                final int r = rowIdx[e];
                if (r != c) {
                    vars[r][varLen[r]++] = c;
                    vars[c][varLen[c]++] = r;
                }
            }
        }

        // Deduplicate per node in-place using a timestamp marker
        final int[] seen = new int[n];
        int stamp = 1;
        for (int i = 0; i < n; i++) {
            final int[] adj = vars[i];
            final int len = varLen[i];
            int write = 0;
            for (int k = 0; k < len; k++) {
                final int nb = adj[k];
                if (seen[nb] != stamp) {
                    seen[nb] = stamp;
                    adj[write++] = nb;
                }
            }
            varLen[i] = write;
            stamp++;
        }

        // Quotient-graph elements: each eliminated node becomes an element clique
        final int[][] elms = new int[n][];
        final int[] elmLen = new int[n];
        final int[][] elmVars = new int[n][];
        final boolean[] eliminated = new boolean[n];
        final boolean[] absorbed = new boolean[n];

        // Degree buckets (doubly-linked lists indexed by degree in [0, n - 1])
        final int[] bucketHead = new int[n];
        java.util.Arrays.fill(bucketHead, -1);
        final int[] bucketPrev = new int[n];
        final int[] bucketNext = new int[n];
        final int[] deg = new int[n];
        int minDeg = n;

        for (int i = 0; i < n; i++) {
            final int d = Math.min(varLen[i], n - 1);
            deg[i] = d;
            if (d < minDeg) {
                minDeg = d;
            }
            final int head = bucketHead[d];
            bucketPrev[i] = -1;
            bucketNext[i] = head;
            if (head != -1) {
                bucketPrev[head] = i;
            }
            bucketHead[d] = i;
        }

        final int[] perm = new int[n];
        final int[] cliqueBuf = new int[n];
        final int[] elmSeen = new int[n];
        int elmStamp = 1;
        boolean isIdentity = true;

        for (int step = 0; step < n; step++) {
            while (minDeg < n && bucketHead[minDeg] == -1) {
                minDeg++;
            }
            final int p = bucketHead[minDeg];
            // Unlink p from its degree bucket
            final int pNext = bucketNext[p];
            bucketHead[minDeg] = pNext;
            if (pNext != -1) {
                bucketPrev[pNext] = -1;
            }

            perm[step] = p;
            if (p != step) {
                isIdentity = false;
            }
            eliminated[p] = true;

            // Gather unique uneliminated neighbors of p (direct + via elements)
            stamp++;
            if (stamp == Integer.MAX_VALUE) {
                java.util.Arrays.fill(seen, 0);
                stamp = 1;
            }
            int cliqueSize = 0;

            final int[] pVars = vars[p];
            final int pVarCount = varLen[p];
            for (int i = 0; i < pVarCount; i++) {
                final int u = pVars[i];
                if (!eliminated[u] && seen[u] != stamp) {
                    seen[u] = stamp;
                    cliqueBuf[cliqueSize++] = u;
                }
            }

            final int[] pElms = elms[p];
            final int pElmCount = elmLen[p];
            for (int i = 0; i < pElmCount; i++) {
                final int e = pElms[i];
                if (absorbed[e]) {
                    continue;
                }
                absorbed[e] = true;
                final int[] ev = elmVars[e];
                for (int j = 0; j < ev.length; j++) {
                    final int u = ev[j];
                    if (!eliminated[u] && seen[u] != stamp) {
                        seen[u] = stamp;
                        cliqueBuf[cliqueSize++] = u;
                    }
                }
                // Release absorbed element storage immediately
                elmVars[e] = null;
            }

            // Free eliminated node's adjacency lists
            vars[p] = null;
            elms[p] = null;

            if (cliqueSize == 0) {
                continue;
            }

            final int[] clique = java.util.Arrays.copyOf(cliqueBuf, cliqueSize);
            elmVars[p] = clique;

            final int maxPossibleDeg = n - 1 - step;
            for (int i = 0; i < cliqueSize; i++) {
                final int u = clique[i];

                // Unlink u from its current degree bucket
                final int oldDeg = deg[u];
                final int prev = bucketPrev[u];
                final int next = bucketNext[u];
                if (prev != -1) {
                    bucketNext[prev] = next;
                } else {
                    bucketHead[oldDeg] = next;
                }
                if (next != -1) {
                    bucketPrev[next] = prev;
                }

                // Prune eliminated or clique-absorbed direct neighbors of u
                final int[] uVars = vars[u];
                int uVarWrite = 0;
                final int uVarCount = varLen[u];
                for (int j = 0; j < uVarCount; j++) {
                    final int w = uVars[j];
                    if (!eliminated[w] && seen[w] != stamp) {
                        uVars[uVarWrite++] = w;
                    }
                }
                varLen[u] = uVarWrite;

                // Prune absorbed elements from u and append element p
                int[] uElms = elms[u];
                int uElmWrite = 0;
                final int uElmCount = elmLen[u];
                if (uElms != null) {
                    for (int j = 0; j < uElmCount; j++) {
                        final int e = uElms[j];
                        if (!absorbed[e]) {
                            uElms[uElmWrite++] = e;
                        }
                    }
                }
                if (uElms == null) {
                    uElms = new int[4];
                    elms[u] = uElms;
                } else if (uElmWrite == uElms.length) {
                    uElms = java.util.Arrays.copyOf(uElms, uElms.length * 2);
                    elms[u] = uElms;
                }
                uElms[uElmWrite++] = p;
                elmLen[u] = uElmWrite;

                // Approximate degree of u (fast upper bound clamped to remaining nodes)
                int approxDeg = uVarWrite + (cliqueSize - 1);
                if (uElmWrite > 1 && approxDeg < maxPossibleDeg) {
                    elmStamp++;
                    if (elmStamp == Integer.MAX_VALUE) {
                        java.util.Arrays.fill(elmSeen, 0);
                        elmStamp = 1;
                    }
                    // Count unique extra elements beyond p (fast linear scan)
                    for (int j = 0; j < uElmWrite - 1 && approxDeg < maxPossibleDeg; j++) {
                        final int e = uElms[j];
                        if (elmSeen[e] == elmStamp) {
                            continue;
                        }
                        elmSeen[e] = elmStamp;
                        final int[] ev = elmVars[e];
                        if (ev != null) {
                            approxDeg += ev.length - 1;
                        }
                    }
                }
                if (approxDeg > maxPossibleDeg) {
                    approxDeg = maxPossibleDeg;
                }
                deg[u] = approxDeg;
                if (approxDeg < minDeg) {
                    minDeg = approxDeg;
                }

                // Re-insert u into its updated degree bucket
                final int head = bucketHead[approxDeg];
                bucketPrev[u] = -1;
                bucketNext[u] = head;
                if (head != -1) {
                    bucketPrev[head] = u;
                }
                bucketHead[approxDeg] = u;
            }
        }

        return isIdentity ? null : perm;
    }

    /** Validates and copies a column permutation, returning {@code null} for natural order. */
    private static int[] validateAndCopyPermutation(final int[] colPerm, final int n) {
        if (colPerm == null) {
            return null;
        }
        if (colPerm.length != n) {
            throw new IllegalArgumentException(
                    "Column permutation length " + colPerm.length + " does not match matrix size " + n);
        }
        final boolean[] used = new boolean[n];
        final int[] copy = new int[n];
        boolean isIdentity = true;
        for (int i = 0; i < n; i++) {
            final int c = colPerm[i];
            if (c < 0 || c >= n || used[c]) {
                throw new IllegalArgumentException("Column permutation is not a valid permutation of [0, " + n + ").");
            }
            used[c] = true;
            copy[i] = c;
            if (c != i) {
                isIdentity = false;
            }
        }
        return isIdentity ? null : copy;
    }

    /** Returns the number of stored strictly lower-triangular entries in L. */
    public int getLowerNonZeroCount() {
        return lowerNonZeroCount;
    }

    /** Returns the number of stored strictly upper-triangular entries in U. */
    public int getUpperNonZeroCount() {
        return upperNonZeroCount;
    }

    /** Returns total stored non-zeros in L and U including the unit/cached diagonals. */
    public int getFactorNonZeroCount() {
        return lowerNonZeroCount + upperNonZeroCount + size;
    }

    /**
     * Returns a copy of the column permutation ({@code colPerm[k] = originalCol}),
     * or {@code null} when natural ordering was used.
     */
    public int[] getColumnPermutation() {
        return (colPerm == null) ? null : colPerm.clone();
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

        // Back substitution U z = y using O(1) cached diagonal pivots, then x = Q z
        if (colPerm == null) {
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
        } else {
            for (int k = size - 1; k >= 0; k--) {
                final int pivotRow = rowOfPos[k];
                final double xk = workspace[pivotRow] / diag[k];
                out[colPerm[k]] = xk;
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
}
