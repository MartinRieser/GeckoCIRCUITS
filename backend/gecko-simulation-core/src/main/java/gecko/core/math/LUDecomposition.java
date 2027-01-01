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

   /** Array for internal storage of decomposition (2D path).
   @serial internal array storage.
   */
   private double[][] LU;

   /** Flat contiguous row-major storage for square decompositions created via
    *  {@link #fromFlatRowMajor(double[], int)}. Null when {@link #LU} is used.
    */
   private double[] luFlat;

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

   /** Relative pivot-spread threshold flagging an ill-conditioned factorization. */
   private static final double ILL_CONDITIONED_RATIO = 1e-10;

   /** Cached nonsingularity flag computed during factorization. */
   private final boolean nonsingular;

   /** Cached ill-conditioning flag based on diagonal pivot spread. */
   private final boolean illConditioned;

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
      double maxPivot = 0.0;
      double minPivot = Double.POSITIVE_INFINITY;
      for (int j = 0; ns && j < n; j++) {
         final double absPiv = Math.abs(LU[j][j]);
         if (absPiv == 0.0) {
            ns = false;
         } else {
            if (absPiv > maxPivot) {
               maxPivot = absPiv;
            }
            if (absPiv < minPivot) {
               minPivot = absPiv;
            }
         }
      }
      this.nonsingular = ns;
      this.illConditioned = ns && n > 0
              && (!Double.isFinite(minPivot) || !Double.isFinite(maxPivot)
                  || minPivot < ILL_CONDITIONED_RATIO * maxPivot);
   }

   /**
    * Constructs a flat row-major LU decomposition for a square matrix.
    */
   private LUDecomposition (final double[] luFlat, final int n, final int[] piv,
                            final int pivsign, final boolean nonsingular,
                            final boolean illConditioned) {
      this.LU = null;
      this.luFlat = luFlat;
      this.m = n;
      this.n = n;
      this.piv = piv;
      this.pivsign = pivsign;
      this.nonsingular = nonsingular;
      this.illConditioned = illConditioned;
   }

   /**
    * Factorizes a square {@code n x n} matrix given in flat contiguous row-major
    * {@code double[]} layout using the left-looking Crout/Doolittle algorithm
    * with partial pivoting.
    *
    * <p>The input array is copied into an internal snapshot so subsequent
    * mutations to {@code data} do not affect this factorization. Floating-point
    * operation order matches {@link #LUDecomposition(Matrix)} exactly, giving
    * bit-for-bit identical factors, pivots, determinant, and solutions while
    * avoiding 2D row-pointer indirection.
    *
    * @param data row-major matrix entries ({@code data[i * n + j] = A[i][j]}),
    *             length must be at least {@code n * n}
    * @param n matrix order ({@code >= 0})
    * @return immutable LU factorization backed by flat row-major storage
    * @throws IllegalArgumentException if {@code data} is null, {@code n < 0},
    *         or {@code data.length < n * n}
    */
   public static LUDecomposition fromFlatRowMajor (final double[] data, final int n) {
      if (data == null) {
         throw new IllegalArgumentException("Matrix data array cannot be null.");
      }
      if (n < 0) {
         throw new IllegalArgumentException("Matrix dimension must be non-negative.");
      }
      final long required = (long) n * (long) n;
      if (data.length < required) {
         throw new IllegalArgumentException(
               "Matrix data length " + data.length + " is smaller than " + n + "x" + n + ".");
      }
      final int total = (int) required;
      final double[] lu = java.util.Arrays.copyOf(data, total);
      final int[] piv = new int[n];
      for (int i = 0; i < n; i++) {
         piv[i] = i;
      }
      int pivsign = 1;
      final double[] colj = new double[n];

      // Outer loop (matches LUDecomposition(Matrix) operation order exactly).
      for (int j = 0; j < n; j++) {
         for (int i = 0; i < n; i++) {
            colj[i] = lu[i * n + j];
         }

         for (int i = 0; i < n; i++) {
            final int rowOffset = i * n;
            final int kmax = Math.min(i, j);
            double s = 0.0;
            for (int k = 0; k < kmax; k++) {
               s += lu[rowOffset + k] * colj[k];
            }
            final double v = colj[i] - s;
            colj[i] = v;
            lu[rowOffset + j] = v;
         }

         int p = j;
         for (int i = j + 1; i < n; i++) {
            if (Math.abs(colj[i]) > Math.abs(colj[p])) {
               p = i;
            }
         }
         if (p != j) {
            final int pOffset = p * n;
            final int jOffset = j * n;
            for (int k = 0; k < n; k++) {
               final double t = lu[pOffset + k];
               lu[pOffset + k] = lu[jOffset + k];
               lu[jOffset + k] = t;
            }
            final int k = piv[p];
            piv[p] = piv[j];
            piv[j] = k;
            pivsign = -pivsign;
         }

         final double diag = lu[j * n + j];
         if (diag != 0.0) {
            for (int i = j + 1; i < n; i++) {
               lu[i * n + j] /= diag;
            }
         }
      }

      boolean ns = true;
      double maxPivot = 0.0;
      double minPivot = Double.POSITIVE_INFINITY;
      for (int j = 0; j < n; j++) {
         final double absPiv = Math.abs(lu[j * n + j]);
         if (absPiv == 0.0) {
            ns = false;
            break;
         }
         if (absPiv > maxPivot) {
            maxPivot = absPiv;
         }
         if (absPiv < minPivot) {
            minPivot = absPiv;
         }
      }
      final boolean illCond = ns && n > 0
              && (!Double.isFinite(minPivot) || !Double.isFinite(maxPivot)
                  || minPivot < ILL_CONDITIONED_RATIO * maxPivot);
      return new LUDecomposition(lu, n, piv, pivsign, ns, illCond);
   }

   /** Returns {@code L/U[i][j]} from either backing store. */
   private double luAt (final int i, final int j) {
      return (luFlat != null) ? luFlat[i * n + j] : LU[i][j];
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

   /**
    * Returns {@code true} when the diagonal pivot spread indicates severe
    * ill-conditioning ({@code min(|U_ii|) < 1e-10 * max(|U_ii|)} or non-finite pivot).
    *
    * @return {@code true} if Ruiz equilibration / iterative refinement is recommended
    */
   public boolean isIllConditioned () {
      return illConditioned;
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
               L[i][j] = luAt(i, j);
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
               U[i][j] = luAt(i, j);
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
         d *= luAt(j, j);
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
            final double lik = luAt(i, k);
            for (int j = 0; j < nx; j++) {
               X[i][j] -= X[k][j]*lik;
            }
         }
      }
      // Solve U*X = Y;
      for (int k = n-1; k >= 0; k--) {
         final double ukk = luAt(k, k);
         for (int j = 0; j < nx; j++) {
            X[k][j] /= ukk;
         }
         for (int i = 0; i < k; i++) {
            final double uik = luAt(i, k);
            for (int j = 0; j < nx; j++) {
               X[i][j] -= X[k][j]*uik;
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
      if (b == null || x == null || b.length < m || x.length < n) {
         throw new IllegalArgumentException("Vector dimensions must agree with matrix size.");
      }
      if (b == x) {
         throw new IllegalArgumentException("Output vector x must not alias input vector b.");
      }
      if (!this.isNonsingular()) {
         throw new RuntimeException("Matrix of size " + n + " is singular.");
      }

      // Copy right-hand side with pivoting
      for (int i = 0; i < m; i++) {
         x[i] = b[piv[i]];
      }

      if (luFlat != null) {
         final double[] lu = luFlat;
         final int size = n;
         // Solve L * y = b(piv) (flat row-major)
         for (int i = 1; i < size; i++) {
            final int rowOffset = i * size;
            double sum = x[i];
            for (int k = 0; k < i; k++) {
               sum -= lu[rowOffset + k] * x[k];
            }
            x[i] = sum;
         }

         // Solve U * x = y (flat row-major)
         for (int i = size - 1; i >= 0; i--) {
            final int rowOffset = i * size;
            double sum = x[i];
            for (int k = i + 1; k < size; k++) {
               sum -= lu[rowOffset + k] * x[k];
            }
            x[i] = sum / lu[rowOffset + i];
         }
         return;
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
    * Solves a flat row-major square linear system {@code A * x = b} using
    * Ruiz (2001) iterative row/column infinity-norm equilibration followed by
    * flat Crout/Doolittle LU factorization and up to 3 steps of double-double
    * iterative refinement on the equilibrated system.
    *
    * <p>Designed for stiff Modified Nodal Analysis (MNA) matrices spanning
    * 16+ orders of magnitude (e.g., {@code 1e-7 .. 1e9}) where unscaled partial
    * pivoting suffers pivot-scaling loss. The input array {@code flatA} is not
    * mutated.</p>
    *
    * @param flatA row-major matrix entries ({@code flatA[i * n + j] = A[i][j]}),
    *              length must be at least {@code n * n}
    * @param n matrix order ({@code >= 0})
    * @param b right-hand side vector (length {@code >= n})
    * @param x output solution vector (length {@code >= n}; must not alias {@code b})
    * @param maxEquilIters maximum number of Ruiz equilibration iterations ({@code >= 0})
    * @return number of Ruiz equilibration iterations performed
    * @throws IllegalArgumentException if arguments are null, dimensions disagree,
    *         {@code n < 0}, {@code maxEquilIters < 0}, or {@code x} aliases {@code b}
    * @throws RuntimeException if the equilibrated matrix is singular
    */
   public static int solveWithRuizEquilibration (final double[] flatA, final int n,
                                                 final double[] b, final double[] x,
                                                 final int maxEquilIters) {
      if (flatA == null) {
         throw new IllegalArgumentException("Matrix data array cannot be null.");
      }
      if (n < 0) {
         throw new IllegalArgumentException("Matrix dimension must be non-negative.");
      }
      if (maxEquilIters < 0) {
         throw new IllegalArgumentException("maxEquilIters must be non-negative.");
      }
      final long required = (long) n * (long) n;
      if (flatA.length < required) {
         throw new IllegalArgumentException(
               "Matrix data length " + flatA.length + " is smaller than " + n + "x" + n + ".");
      }
      if (b == null || x == null || b.length < n || x.length < n) {
         throw new IllegalArgumentException("Vector dimensions must agree with matrix size.");
      }
      if (b == x) {
         throw new IllegalArgumentException("Output vector x must not alias input vector b.");
      }
      if (n == 0) {
         return 0;
      }

      final int total = (int) required;
      final double[] scaledA = java.util.Arrays.copyOf(flatA, total);
      final double[] dr = new double[n];
      final double[] dc = new double[n];
      java.util.Arrays.fill(dr, 1.0);
      java.util.Arrays.fill(dc, 1.0);

      final double[] rowNorm = new double[n];
      final double[] colNorm = new double[n];
      final double[] sr = new double[n];
      final double[] sc = new double[n];
      final double equilTol = 1e-6;

      int iters = 0;
      for (int iter = 0; iter < maxEquilIters; iter++) {
         java.util.Arrays.fill(rowNorm, 0.0);
         java.util.Arrays.fill(colNorm, 0.0);
         for (int i = 0; i < n; i++) {
            final int rowOffset = i * n;
            double rMax = 0.0;
            for (int j = 0; j < n; j++) {
               final double absVal = Math.abs(scaledA[rowOffset + j]);
               if (absVal > rMax) {
                  rMax = absVal;
               }
               if (absVal > colNorm[j]) {
                  colNorm[j] = absVal;
               }
            }
            rowNorm[i] = rMax;
         }

         double maxDev = 0.0;
         for (int i = 0; i < n; i++) {
            if (rowNorm[i] > 0.0) {
               final double dev = Math.abs(1.0 - rowNorm[i]);
               if (dev > maxDev) {
                  maxDev = dev;
               }
            }
            if (colNorm[i] > 0.0) {
               final double dev = Math.abs(1.0 - colNorm[i]);
               if (dev > maxDev) {
                  maxDev = dev;
               }
            }
         }
         if (maxDev <= equilTol) {
            break;
         }

         for (int i = 0; i < n; i++) {
            sr[i] = rowNorm[i] > 0.0 ? 1.0 / Math.sqrt(rowNorm[i]) : 1.0;
            sc[i] = colNorm[i] > 0.0 ? 1.0 / Math.sqrt(colNorm[i]) : 1.0;
            dr[i] *= sr[i];
            dc[i] *= sc[i];
         }
         for (int i = 0; i < n; i++) {
            final int rowOffset = i * n;
            final double sri = sr[i];
            for (int j = 0; j < n; j++) {
               scaledA[rowOffset + j] *= sri * sc[j];
            }
         }
         iters++;
      }

      final double[] bScaled = new double[n];
      for (int i = 0; i < n; i++) {
         bScaled[i] = dr[i] * b[i];
      }

      final LUDecomposition lu = fromFlatRowMajor(scaledA, n);
      final double[] y = new double[n];
      lu.solveVector(bScaled, y);

      // Up to 3 steps of double-double iterative refinement on the equilibrated system
      final int maxRefine = 3;
      final double[] residual = new double[n];
      final double[] correction = new double[n];
      final double[] candidate = new double[n];
      double bestResidual = computeResidualFlatDoubleDouble(scaledA, n, bScaled, y, residual);
      if (bestResidual > 0.0 && Double.isFinite(bestResidual)) {
         for (int refIter = 0; refIter < maxRefine; refIter++) {
            lu.solveVector(residual, correction);
            double corrNorm = 0.0;
            double yNorm = 0.0;
            for (int i = 0; i < n; i++) {
               final double yi = y[i] + correction[i];
               candidate[i] = yi;
               final double absCorr = Math.abs(correction[i]);
               if (absCorr > corrNorm) {
                  corrNorm = absCorr;
               }
               final double absY = Math.abs(yi);
               if (absY > yNorm) {
                  yNorm = absY;
               }
            }
            final double candidateResidual = computeResidualFlatDoubleDouble(
                  scaledA, n, bScaled, candidate, residual);
            if (!Double.isFinite(candidateResidual) || candidateResidual >= bestResidual) {
               break;
            }
            System.arraycopy(candidate, 0, y, 0, n);
            bestResidual = candidateResidual;
            if (bestResidual == 0.0 || corrNorm <= 1e-16 * yNorm) {
               break;
            }
         }
      }

      for (int j = 0; j < n; j++) {
         x[j] = dc[j] * y[j];
      }
      return iters;
   }

   /**
    * Computes {@code r = b - A * x} for flat row-major {@code A} using error-free
    * double-double accumulation via {@link Math#fma} and returns {@code ||r||_inf}.
    */
   private static double computeResidualFlatDoubleDouble (final double[] flatA, final int n,
                                                          final double[] b, final double[] x,
                                                          final double[] residual) {
      double maxNorm = 0.0;
      for (int i = 0; i < n; i++) {
         double sumHi = b[i];
         double sumLo = 0.0;
         final int rowOffset = i * n;
         for (int j = 0; j < n; j++) {
            final double aij = flatA[rowOffset + j];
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
