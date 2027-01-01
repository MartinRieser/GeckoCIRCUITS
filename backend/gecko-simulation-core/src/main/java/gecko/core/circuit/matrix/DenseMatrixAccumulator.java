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

import java.util.Arrays;

/**
 * Dense implementation of {@link MatrixAccumulator} supporting both flat
 * contiguous row-major {@code double[]} storage (preferred for cache locality
 * and {@link gecko.core.math.LUDecomposition#fromFlatRowMajor}) and legacy
 * {@code double[][]} storage.
 *
 * <p>Adds become {@code +=} writes; {@link #reset()} and {@link #zeroRow(int)}
 * clear the wrapped array.
 *
 * @see MatrixAccumulator
 */
public final class DenseMatrixAccumulator implements MatrixAccumulator {

    /** Wrapped 2D system-matrix storage, or {@code null} when using flat storage. */
    private final double[][] matrix;

    /** Wrapped flat row-major system-matrix storage, or {@code null} when using 2D storage. */
    private final double[] flatMatrix;

    /** Matrix order; bounds every row/column access. */
    private final int size;

    /**
     * Creates a dense accumulator wrapping the given 2D matrix storage.
     *
     * @param matrix system-matrix storage to write through to
     * @param size matrix order (valid row/column range is [0, size))
     */
    public DenseMatrixAccumulator(final double[][] matrix, final int size) {
        this.matrix = matrix;
        this.flatMatrix = null;
        this.size = size;
    }

    /**
     * Creates a dense accumulator wrapping flat contiguous row-major storage.
     *
     * @param flatMatrix row-major matrix storage of length {@code >= size * size}
     * @param size matrix order (valid row/column range is [0, size))
     */
    public DenseMatrixAccumulator(final double[] flatMatrix, final int size) {
        this.matrix = null;
        this.flatMatrix = flatMatrix;
        this.size = size;
    }

    @Override
    public void reset() {
        if (flatMatrix != null) {
            Arrays.fill(flatMatrix, 0, size * size, 0.0);
            return;
        }
        for (int i = 0; i < size; i++) {
            Arrays.fill(matrix[i], 0.0);
        }
    }

    @Override
    public void add(final int row, final int col, final double value) {
        if (flatMatrix != null) {
            flatMatrix[row * size + col] += value;
            return;
        }
        matrix[row][col] += value;
    }

    @Override
    public void zeroRow(final int row) {
        if (flatMatrix != null) {
            final int offset = row * size;
            Arrays.fill(flatMatrix, offset, offset + size, 0.0);
            return;
        }
        Arrays.fill(matrix[row], 0.0);
    }
}
