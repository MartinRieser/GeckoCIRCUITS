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

//package Jama;

   /** LU Decomposition.
   <P>
   For an m-by-n matrix A with m >= n, the LU decomposition is an m-by-n
   unit lower triangular matrix L, an n-by-n upper triangular matrix U,
   and a permutation vector piv of length m so that A(piv,:) = L*U.
   If m < n, then L is m-by-m and U is m-by-n.
   <P>
   The LU decompostion with pivoting always exists, even if the matrix is
   singular, so the constructor will never fail.  The primary use of the
   LU decomposition is in the solution of square systems of simultaneous
   linear equations.  This will fail if isNonsingular() returns false.
   */

public class LUDecomposition implements java.io.Serializable {
    private static final long serialVersionUID = 1L;
//test
/* ------------------------
   Class variables
 * ------------------------ */

   /** Array for internal storage of decomposition.
   @serial internal array storage.
   */
   private double[][] LU;

   /** Row and column dimensions, and pivot sign.
   @serial column dimension.
   @serial row dimension.
   @serial pivot sign.
   */
   private int m, n, pivsign;

   /** Internal storage of pivot vector.
   @serial pivot vector.
   */
   private int[] piv;

   /** Cached nonsingularity flag computed during factorization. */
   private final boolean nonsingular;

/* ------------------------
   Constructor
 * ------------------------ */

   /** LU Decomposition
   @param  A   Rectangular matrix
   @return     Structure to access L, U and piv.
   */

   
   public LUDecomposition (Matrix A) {

   // Use a "left-looking", dot-product, Crout/Doolittle algorithm.

      LU = A.getArrayCopy();


      m = A.getRowDimension();
      n = A.getColumnDimension();

      piv = new int[m];
      for (int i = 0; i < m; i++) {
         piv[i] = i;
      }
      pivsign = 1;
      double[] LUrowi;
      double[] LUcolj = new double[m];

      // Outer loop.

      for (int j = 0; j < n; j++) {

         // Make a copy of the j-th column to localize references.

         for (int i = 0; i < m; i++) {
            LUcolj[i] = LU[i][j];
         }

         // Apply previous transformations.

         for (int i = 0; i < m; i++) {
            LUrowi = LU[i];

            // Most of the time is spent in the following dot product.

            int kmax = Math.min(i,j);
            double s = 0.0;
            for (int k = 0; k < kmax; k++) {
               s += LUrowi[k]*LUcolj[k];
            }

            LUrowi[j] = LUcolj[i] -= s;
         }

         // Find pivot and exchange if necessary.

         int p = j;
         for (int i = j+1; i < m; i++) {
            if (Math.abs(LUcolj[i]) > Math.abs(LUcolj[p])) {
               p = i;
            }
         }
         if (p != j) {
            for (int k = 0; k < n; k++) {
               double t = LU[p][k]; LU[p][k] = LU[j][k]; LU[j][k] = t;
            }
            int k = piv[p]; piv[p] = piv[j]; piv[j] = k;
            pivsign = -pivsign;
         }

         // Compute multipliers.

         if (j < m && LU[j][j] != 0.0) {
            for (int i = j+1; i < m; i++) {
               LU[i][j] /= LU[j][j];
            }
         }
      }

      boolean ns = (m >= n);
      for (int j = 0; ns && j < n; j++) {
         if (LU[j][j] == 0.0) {
            ns = false;
         }
      }
      this.nonsingular = ns;
   }

/* ------------------------
   Temporary, experimental code.
   ------------------------ *\

   \** LU Decomposition, computed by Gaussian elimination.
   <P>
   This constructor computes L and U with the "daxpy"-based elimination
   algorithm used in LINPACK and MATLAB.  In Java, we suspect the dot-product,
   Crout algorithm will be faster.  We have temporarily included this
   constructor until timing experiments confirm this suspicion.
   <P>
   @param  A             Rectangular matrix
   @param  linpackflag   Use Gaussian elimination.  Actual value ignored.
   @return               Structure to access L, U and piv.
   *\

   public LUDecomposition (Matrix A, int linpackflag) {
      // Initialize.
      LU = A.getArrayCopy();
      m = A.getRowDimension();
      n = A.getColumnDimension();
      piv = new int[m];
      for (int i = 0; i < m; i++) {
         piv[i] = i;
      }
      pivsign = 1;
      // Main loop.
      for (int k = 0; k < n; k++) {
         // Find pivot.
         int p = k;
         for (int i = k+1; i < m; i++) {
            if (Math.abs(LU[i][k]) > Math.abs(LU[p][k])) {
               p = i;
            }
         }
         // Exchange if necessary.
         if (p != k) {
            for (int j = 0; j < n; j++) {
               double t = LU[p][j]; LU[p][j] = LU[k][j]; LU[k][j] = t;
            }
            int t = piv[p]; piv[p] = piv[k]; piv[k] = t;
            pivsign = -pivsign;
         }
         // Compute multipliers and eliminate k-th column.
         if (LU[k][k] != 0.0) {
            for (int i = k+1; i < m; i++) {
               LU[i][k] /= LU[k][k];
               for (int j = k+1; j < n; j++) {
                  LU[i][j] -= LU[i][k]*LU[k][j];
               }
            }
         }
      }
      boolean ns = (m >= n);
      for (int j = 0; ns && j < n; j++) {
         if (LU[j][j] == 0.0) {
            ns = false;
         }
      }
      this.nonsingular = ns;
   }

\* ------------------------
   End of temporary code.
 * ------------------------ */

/* ------------------------
   Public Methods
 * ------------------------ */

   /** Is the matrix nonsingular?
   @return     true if U, and hence A, is nonsingular.
   */

   public boolean isNonsingular () {
      return nonsingular;
   }

   /** Return lower triangular factor
   @return     L
   */

   public Matrix getL () {
      Matrix X = new Matrix(m,n);
      double[][] L = X.getArray();
      for (int i = 0; i < m; i++) {
         for (int j = 0; j < n; j++) {
            if (i > j) {
               L[i][j] = LU[i][j];
            } else if (i == j) {
               L[i][j] = 1.0;
            } else {
               L[i][j] = 0.0;
            }
         }
      }
      return X;
   }

   /** Return upper triangular factor
   @return     U
   */

   public Matrix getU () {
      Matrix X = new Matrix(n,n);
      double[][] U = X.getArray();
      for (int i = 0; i < n; i++) {
         for (int j = 0; j < n; j++) {
            if (i <= j) {
               U[i][j] = LU[i][j];
            } else {
               U[i][j] = 0.0;
            }
         }
      }
      return X;
   }

   /** Return pivot permutation vector
   @return     piv
   */

   public int[] getPivot () {
      int[] p = new int[m];
      for (int i = 0; i < m; i++) {
         p[i] = piv[i];
      }
      return p;
   }

   /** Return pivot permutation vector as a one-dimensional double array
   @return     (double) piv
   */

   public double[] getDoublePivot () {
      double[] vals = new double[m];
      for (int i = 0; i < m; i++) {
         vals[i] = (double) piv[i];
      }
      return vals;
   }

   /** Determinant
   @return     det(A)
   @exception  IllegalArgumentException  Matrix must be square
   */

   public double det () {
      if (m != n) {
         throw new IllegalArgumentException("Matrix must be square.");
      }
      double d = (double) pivsign;
      for (int j = 0; j < n; j++) {
         d *= LU[j][j];
      }
      return d;
   }

   /** Solve A*X = B
   @param  B   A Matrix with as many rows as A and any number of columns.
   @return     X so that L*U*X = B(piv,:)
   @exception  IllegalArgumentException Matrix row dimensions must agree.
   @exception  RuntimeException  Matrix is singular.
   */

   public Matrix solve (Matrix B) {
      if (B.getRowDimension() != m) {
         throw new IllegalArgumentException("Matrix row dimensions must agree.");
      }
      if (!this.isNonsingular()) {
         throw new RuntimeException("Matrix of size " + n + " is singular.");
      }

      // Copy right hand side with pivoting
      int nx = B.getColumnDimension();
      Matrix Xmat = B.getMatrix(piv,0,nx-1);
      double[][] X = Xmat.getArray();

      // Solve L*Y = B(piv,:)
      for (int k = 0; k < n; k++) {
         for (int i = k+1; i < n; i++) {
            for (int j = 0; j < nx; j++) {
               X[i][j] -= X[k][j]*LU[i][k];
            }
         }
      }
      // Solve U*X = Y;
      for (int k = n-1; k >= 0; k--) {
         for (int j = 0; j < nx; j++) {
            X[k][j] /= LU[k][k];
         }
         for (int i = 0; i < k; i++) {
            for (int j = 0; j < nx; j++) {
               X[i][j] -= X[k][j]*LU[i][k];
            }
         }
      }

      return Xmat;
   }

   /**
    * Solves {@code A * x = b} in-place without allocating temporary matrices.
    *
    * @param b right-hand side vector (length {@code >= m})
    * @param x output solution vector (length {@code >= n}; must not alias {@code b})
    * @throws IllegalArgumentException if vector dimensions are insufficient
    * @throws RuntimeException if the matrix is singular
    */
   public void solveVector (final double[] b, final double[] x) {
      if (m != n) {
         throw new IllegalArgumentException("Matrix must be square.");
      }
      if (b == x) {
         throw new IllegalArgumentException("Output vector x must not alias input vector b.");
      }
      if (b == null || x == null || b.length < m || x.length < n) {
         throw new IllegalArgumentException("Vector dimensions must agree with matrix size.");
      }
      if (!this.isNonsingular()) {
         throw new RuntimeException("Matrix of size " + n + " is singular.");
      }

      // Copy right-hand side with pivoting
      for (int i = 0; i < m; i++) {
         x[i] = b[piv[i]];
      }

      // Solve L * y = b(piv) (row-major)
      for (int i = 1; i < n; i++) {
         final double[] luRow = LU[i];
         double sum = x[i];
         for (int k = 0; k < i; k++) {
            sum -= luRow[k] * x[k];
         }
         x[i] = sum;
      }

      // Solve U * x = y (row-major)
      for (int i = n - 1; i >= 0; i--) {
         final double[] luRow = LU[i];
         double sum = x[i];
         for (int k = i + 1; k < n; k++) {
            sum -= luRow[k] * x[k];
         }
         x[i] = sum / luRow[i];
      }
   }

   /**
    * Solves {@code A * x = b} and applies up to {@code maxIterations} steps of
    * iterative refinement using extended-precision (double-double) residual
    * evaluation against {@code originalA}.
    *
    * <p>The existing {@link #solve(Matrix)} and
    * {@link #solveVector(double[], double[])} paths remain unchanged and
    * allocation-free; call this helper only when refining ill-conditioned
    * systems (e.g., high-ratio MNA matrices). A refinement step is accepted
    * only when it strictly reduces the infinity-norm residual, so this method
    * never degrades the initial direct solution.
    *
    * @param originalA original square matrix {@code A} (at least {@code n x n})
    * @param b right-hand side vector (length {@code >= n})
    * @param x output solution vector (length {@code >= n}; must not alias {@code b})
    * @param maxIterations maximum number of refinement iterations ({@code >= 0})
    * @return number of accepted refinement iterations
    * @throws IllegalArgumentException if arguments are null, dimensions disagree,
    *         {@code maxIterations < 0}, or {@code x} aliases {@code b}
    * @throws RuntimeException if the matrix is singular
    */
   public int solveWithIterativeRefinement (final double[][] originalA, final double[] b,
                                            final double[] x, final int maxIterations) {
      if (maxIterations < 0) {
         throw new IllegalArgumentException("maxIterations must be non-negative.");
      }
      if (originalA == null || originalA.length < n) {
         throw new IllegalArgumentException("originalA row dimension must match matrix size.");
      }
      for (int i = 0; i < n; i++) {
         if (originalA[i] == null || originalA[i].length < n) {
            throw new IllegalArgumentException("originalA column dimension must match matrix size.");
         }
      }

      solveVector(b, x);
      if (maxIterations == 0) {
         return 0;
      }

      final double[] residual = new double[n];
      final double[] correction = new double[n];
      final double[] candidate = new double[n];
      double bestResidual = computeResidualDoubleDouble(originalA, b, x, residual);
      if (bestResidual == 0.0 || !Double.isFinite(bestResidual)) {
         return 0;
      }

      int accepted = 0;
      for (int iter = 0; iter < maxIterations; iter++) {
         solveVector(residual, correction);
         double corrNorm = 0.0;
         double xNorm = 0.0;
         for (int i = 0; i < n; i++) {
            final double xi = x[i] + correction[i];
            candidate[i] = xi;
            final double absCorr = Math.abs(correction[i]);
            if (absCorr > corrNorm) {
               corrNorm = absCorr;
            }
            final double absX = Math.abs(xi);
            if (absX > xNorm) {
               xNorm = absX;
            }
         }
         final double candidateResidual = computeResidualDoubleDouble(originalA, b, candidate, residual);
         if (!Double.isFinite(candidateResidual) || candidateResidual >= bestResidual) {
            break;
         }
         System.arraycopy(candidate, 0, x, 0, n);
         bestResidual = candidateResidual;
         accepted++;
         if (bestResidual == 0.0 || corrNorm <= 1e-16 * xNorm) {
            break;
         }
      }
      return accepted;
   }

   /**
    * Computes {@code r = b - A * x} using error-free transformations
    * (double-double accumulation via {@link Math#fma}) and returns
    * {@code ||r||_inf}.
    */
   private double computeResidualDoubleDouble (final double[][] originalA, final double[] b,
                                               final double[] x, final double[] residual) {
      double maxNorm = 0.0;
      for (int i = 0; i < n; i++) {
         double sumHi = b[i];
         double sumLo = 0.0;
         final double[] row = originalA[i];
         for (int j = 0; j < n; j++) {
            final double aij = row[j];
            final double xj = x[j];
            if (aij == 0.0 || xj == 0.0) {
               continue;
            }
            final double prodHi = -(aij * xj);
            final double prodLo = Math.fma(-aij, xj, -prodHi);

            final double s = sumHi + prodHi;
            final double v = s - sumHi;
            final double e = (sumHi - (s - v)) + (prodHi - v);

            final double t = sumLo + e + prodLo;
            final double newHi = s + t;
            final double w = newHi - s;
            sumLo = (s - (newHi - w)) + (t - w);
            sumHi = newHi;
         }
         final double ri = sumHi + sumLo;
         residual[i] = ri;
         final double absRi = Math.abs(ri);
         if (absRi > maxNorm || Double.isNaN(absRi)) {
            maxNorm = absRi;
         }
      }
      return maxNorm;
   }


   
}
