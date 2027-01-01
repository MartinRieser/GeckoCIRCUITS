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

/**
 * Bounded-rank Woodbury / Sherman-Morrison linear solver wrapping a base
 * {@link LUDecomposition} ({@code A0}).
 *
 * <p>Represents low-rank updates of the form
 * {@code A = A0 + sum_{k=0..r-1} delta_k * u_k * v_k^T} with {@code r <= MAX_RANK}
 * and solves {@code A * x = b} via the {@code r x r} Woodbury identity:
 * <pre>
 *   Z_k = A0^{-1} u_k
 *   C   = I_r + diag(delta) * V^T * Z
 *   x0  = A0^{-1} b
 *   w   = C^{-1} * (diag(delta) * V^T * x0)
 *   x   = x0 - Z * w
 * </pre>
 *
 * <p>All scratch buffers are pre-allocated in the constructor so repeated calls to
 * {@link #reset()}, {@link #addRank1Update(double[], double[], double)},
 * {@link #addSwitchUpdate(int, int, double)}, {@link #prepare()}, and
 * {@link #solve(double[], double[])} perform zero heap allocations in the hot path.
 *
 * <p>This class is not thread-safe; callers must use one instance per solver thread.
 *
 * @apiNote Standalone experimental/building-block solver utility for low-rank
 *          switch-update experimentation. It is not yet wired into the default
 *          {@code MatrixSolver} MNA loop.
 */
public final class ShermanMorrisonSolver {

    /** Maximum number of rank-1 updates supported before falling back to full LU. */
    public static final int MAX_RANK = 4;

    /** Strict relative pivot guard for the {@code r x r} capacitance matrix. */
    private static final double PIVOT_TOLERANCE_RATIO = 1e-9;

    private final LUDecomposition baseLu;
    private final int n;

    private final double[][] u;
    private final double[][] v;
    private final double[] delta;
    private final double[][] z;
    private final double[][] capLu;
    private final int[] capPiv;
    private final double[] x0;
    private final double[] vtx0;
    private final double[] w;

    private int rank;
    private boolean overflowed;
    private boolean prepared;

    /**
     * Creates a bounded-rank Sherman-Morrison/Woodbury solver backed by {@code baseLu}.
     *
     * @param baseLu pre-factored base LU decomposition of {@code A0}
     * @param dimension square matrix order {@code n >= 0}
     * @throws IllegalArgumentException if {@code baseLu} is null or {@code dimension < 0}
     */
    public ShermanMorrisonSolver(final LUDecomposition baseLu, final int dimension) {
        if (baseLu == null) {
            throw new IllegalArgumentException("Base LUDecomposition must not be null.");
        }
        if (dimension < 0) {
            throw new IllegalArgumentException("Matrix dimension must be non-negative.");
        }
        this.baseLu = baseLu;
        this.n = dimension;
        this.u = new double[MAX_RANK][dimension];
        this.v = new double[MAX_RANK][dimension];
        this.delta = new double[MAX_RANK];
        this.z = new double[MAX_RANK][dimension];
        this.capLu = new double[MAX_RANK][MAX_RANK];
        this.capPiv = new int[MAX_RANK];
        this.x0 = new double[dimension];
        this.vtx0 = new double[MAX_RANK];
        this.w = new double[MAX_RANK];
        this.rank = 0;
        this.overflowed = false;
        this.prepared = false;
    }

    /** Returns the square matrix order {@code n}. */
    public int getDimension() {
        return n;
    }

    /** Returns the number of currently queued rank-1 updates ({@code 0..MAX_RANK}). */
    public int getRank() {
        return rank;
    }

    /** Returns {@code true} if {@link #prepare()} succeeded for the current updates. */
    public boolean isPrepared() {
        return prepared;
    }

    /** Clears all queued updates and resets preparation state without allocating. */
    public void reset() {
        rank = 0;
        overflowed = false;
        prepared = false;
    }

    /**
     * Adds a general rank-1 update {@code deltaG * uVec * vVec^T}.
     *
     * @param uVec left update vector (length {@code >= n})
     * @param vVec right update vector (length {@code >= n})
     * @param updateDelta scalar update weight
     * @return {@code true} if the update was accepted, {@code false} on rank overflow
     *         or non-finite weight
     * @throws IllegalArgumentException if vectors are null or shorter than {@code n}
     */
    public boolean addRank1Update(final double[] uVec, final double[] vVec, final double updateDelta) {
        if (uVec == null || vVec == null || uVec.length < n || vVec.length < n) {
            throw new IllegalArgumentException("Update vector dimensions must be at least " + n + ".");
        }
        if (!Double.isFinite(updateDelta)) {
            overflowed = true;
            prepared = false;
            return false;
        }
        if (updateDelta == 0.0) {
            return !overflowed;
        }
        if (overflowed || rank >= MAX_RANK) {
            overflowed = true;
            prepared = false;
            return false;
        }
        final double[] uSlot = u[rank];
        final double[] vSlot = v[rank];
        for (int i = 0; i < n; i++) {
            final double ui = uVec[i];
            final double vi = vVec[i];
            if (!Double.isFinite(ui) || !Double.isFinite(vi)) {
                overflowed = true;
                prepared = false;
                return false;
            }
            uSlot[i] = ui;
            vSlot[i] = vi;
        }
        delta[rank] = updateDelta;
        rank++;
        prepared = false;
        return true;
    }

    /**
     * Adds a symmetric conductance stamp update for a switch connected between
     * {@code nodeA} and {@code nodeB}, where negative indices denote the ground node.
     *
     * @param nodeA first terminal MNA index ({@code < 0} for ground)
     * @param nodeB second terminal MNA index ({@code < 0} for ground)
     * @param deltaG conductance change ({@code G_new - G_old})
     * @return {@code true} if the update was accepted, {@code false} on rank overflow
     *         or non-finite {@code deltaG}
     * @throws IllegalArgumentException if a non-negative node index is {@code >= n}
     */
    public boolean addSwitchUpdate(final int nodeA, final int nodeB, final double deltaG) {
        if (nodeA >= n || nodeB >= n) {
            throw new IllegalArgumentException("Node index out of bounds for dimension " + n + ".");
        }
        if (!Double.isFinite(deltaG)) {
            overflowed = true;
            prepared = false;
            return false;
        }
        if (deltaG == 0.0 || nodeA == nodeB || (nodeA < 0 && nodeB < 0)) {
            return !overflowed;
        }
        if (overflowed || rank >= MAX_RANK) {
            overflowed = true;
            prepared = false;
            return false;
        }
        final double[] uSlot = u[rank];
        final double[] vSlot = v[rank];
        for (int i = 0; i < n; i++) {
            uSlot[i] = 0.0;
            vSlot[i] = 0.0;
        }
        if (nodeA >= 0) {
            uSlot[nodeA] = 1.0;
            vSlot[nodeA] = 1.0;
        }
        if (nodeB >= 0) {
            final double sign = (nodeA >= 0) ? -1.0 : 1.0;
            uSlot[nodeB] = sign;
            vSlot[nodeB] = sign;
        }
        delta[rank] = deltaG;
        rank++;
        prepared = false;
        return true;
    }

    /**
     * Computes {@code Z_k = A0^{-1} u_k} and factors the {@code r x r} Woodbury
     * capacitance matrix {@code C = I_r + diag(delta) * V^T * Z} with partial pivoting
     * and a strict relative pivot guard.
     *
     * @return {@code true} if factorization succeeded and {@link #solve(double[], double[])}
     *         is ready; {@code false} on overflow, singular base matrix, non-finite values,
     *         or ill-conditioned capacitance matrix
     */
    public boolean prepare() {
        prepared = false;
        if (overflowed || !baseLu.isNonsingular()) {
            return false;
        }
        final int r = rank;
        if (r == 0) {
            prepared = true;
            return true;
        }

        // Solve A0 * Z_k = u_k for each queued rank-1 update
        for (int k = 0; k < r; k++) {
            baseLu.solveVector(u[k], z[k]);
            final double[] zk = z[k];
            for (int i = 0; i < n; i++) {
                if (!Double.isFinite(zk[i])) {
                    return false;
                }
            }
        }

        // Assemble C = I_r + diag(delta) * V^T * Z
        double maxAbsEntry = 0.0;
        for (int i = 0; i < r; i++) {
            capPiv[i] = i;
            final double di = delta[i];
            final double[] vi = v[i];
            for (int j = 0; j < r; j++) {
                final double[] zj = z[j];
                double dot = 0.0;
                for (int m = 0; m < n; m++) {
                    dot += vi[m] * zj[m];
                }
                final double entry = ((i == j) ? 1.0 : 0.0) + di * dot;
                if (!Double.isFinite(entry)) {
                    return false;
                }
                capLu[i][j] = entry;
                final double absEntry = Math.abs(entry);
                if (absEntry > maxAbsEntry) {
                    maxAbsEntry = absEntry;
                }
            }
        }

        if (maxAbsEntry == 0.0 || !Double.isFinite(maxAbsEntry)) {
            return false;
        }

        // In-place LU factorization with partial pivoting on the tiny r x r matrix
        double maxAbsPivot = maxAbsEntry;
        for (int j = 0; j < r; j++) {
            int p = j;
            double best = Math.abs(capLu[j][j]);
            for (int i = j + 1; i < r; i++) {
                final double cand = Math.abs(capLu[i][j]);
                if (cand > best) {
                    best = cand;
                    p = i;
                }
            }
            if (p != j) {
                final double[] tmpRow = capLu[p];
                capLu[p] = capLu[j];
                capLu[j] = tmpRow;
                final int tmpPiv = capPiv[p];
                capPiv[p] = capPiv[j];
                capPiv[j] = tmpPiv;
            }
            final double piv = capLu[j][j];
            final double absPiv = Math.abs(piv);
            if (absPiv > maxAbsPivot) {
                maxAbsPivot = absPiv;
            }
            if (!Double.isFinite(piv) || absPiv <= PIVOT_TOLERANCE_RATIO * maxAbsPivot) {
                return false;
            }
            for (int i = j + 1; i < r; i++) {
                final double factor = capLu[i][j] / piv;
                if (!Double.isFinite(factor)) {
                    return false;
                }
                capLu[i][j] = factor;
                for (int k = j + 1; k < r; k++) {
                    final double updated = capLu[i][k] - factor * capLu[j][k];
                    if (!Double.isFinite(updated)) {
                        return false;
                    }
                    capLu[i][k] = updated;
                }
            }
        }

        prepared = true;
        return true;
    }

    /**
     * Solves {@code (A0 + U * diag(delta) * V^T) * out = rhs} using the prepared
     * Woodbury factorization. Performs zero heap allocations.
     *
     * @param rhs right-hand side vector (length {@code >= n})
     * @param out output solution vector (length {@code >= n}; may alias {@code rhs})
     * @return {@code true} if a finite solution was written to {@code out};
     *         {@code false} if the solver is not prepared or produces non-finite values
     * @throws IllegalArgumentException if vectors are null or shorter than {@code n}
     */
    public boolean solve(final double[] rhs, final double[] out) {
        if (rhs == null || out == null || rhs.length < n || out.length < n) {
            throw new IllegalArgumentException("Vector dimensions must be at least " + n + ".");
        }
        if (!prepared || !baseLu.isNonsingular()) {
            return false;
        }
        final int r = rank;
        if (r == 0) {
            if (rhs == out) {
                baseLu.solveVector(rhs, x0);
                System.arraycopy(x0, 0, out, 0, n);
            } else {
                baseLu.solveVector(rhs, out);
            }
            return true;
        }

        baseLu.solveVector(rhs, x0);

        for (int i = 0; i < r; i++) {
            final double[] vi = v[i];
            double dot = 0.0;
            for (int m = 0; m < n; m++) {
                dot += vi[m] * x0[m];
            }
            final double val = delta[i] * dot;
            if (!Double.isFinite(val)) {
                return false;
            }
            vtx0[i] = val;
        }

        // Permute rhs for C * w = diag(delta) * V^T * x0
        for (int i = 0; i < r; i++) {
            w[i] = vtx0[capPiv[i]];
        }
        // Forward substitution: L * y = P * vtx0
        for (int i = 1; i < r; i++) {
            double sum = w[i];
            for (int k = 0; k < i; k++) {
                sum -= capLu[i][k] * w[k];
            }
            w[i] = sum;
        }
        // Back substitution: U * w = y
        for (int i = r - 1; i >= 0; i--) {
            double sum = w[i];
            for (int k = i + 1; k < r; k++) {
                sum -= capLu[i][k] * w[k];
            }
            final double wi = sum / capLu[i][i];
            if (!Double.isFinite(wi)) {
                return false;
            }
            w[i] = wi;
        }

        for (int m = 0; m < n; m++) {
            double val = x0[m];
            for (int k = 0; k < r; k++) {
                val -= z[k][m] * w[k];
            }
            if (!Double.isFinite(val)) {
                return false;
            }
            out[m] = val;
        }
        return true;
    }
}
