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
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.matrix.CapacitorStamper;
import gecko.core.circuit.matrix.CoupledInductorStamper;
import gecko.core.circuit.matrix.DenseMatrixAccumulator;
import gecko.core.circuit.matrix.IMatrixStamper;
import gecko.core.circuit.matrix.InductorStamper;
import gecko.core.circuit.matrix.MatrixAccumulator;
import gecko.core.circuit.matrix.StamperRegistry;
import gecko.core.circuit.netlist.INetList;
import gecko.core.circuit.parameters.CapacitorParameters;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.math.LUDecomposition;
import gecko.core.math.Matrix;

/**
 * Matrix solver for MNA (Modified Nodal Analysis) circuit simulations.
 *
 * Manages allocation and initialization of matrices and vectors required for
 * solving circuit equations using modified nodal analysis. Extracted from legacy
 * LKMatrices to provide a GUI-free, testable solver implementation.
 *
 * Matrices include:
 * - System matrix A and right-hand side vector b for solving Ax=b
 * - Node potentials (p, pALT, pALTALT, pALTALTALT) for time-stepping methods
 * - Component currents (iALT, iALTALT, iALTALTALT) for multi-step integration
 */
public class MatrixSolver implements MnaSolver {
    private int matrixSize;           // Matrix order (node count + voltage source count + 1)
    private double[][] a;            // Lazily materialized 2D view of system matrix A
    private double[] aFlat;          // Flat contiguous row-major storage for dense MNA A
    private boolean aDirtyFromFlat;  // True when aFlat has newer values than a[][]
    private boolean flatDirtyFrom2D; // True when caller obtained a[][] and may mutate it directly
    private boolean aFlatMatchesCurrentLU; // False after restoreFactorization() skips buildMatrixA()
    private double[] bVector;         // Right-hand side vector b
    private double[] p;               // Current node potentials
    private double[] pALT;            // Previous time-step node potentials
    private double[] pALTALT;         // Two steps back node potentials
    private double[] pALTALTALT;      // Three steps back node potentials
    private double[] iALT;            // Previous time-step component currents
    private double[] iALTALT;         // Two steps back component currents
    private double[] iALTALTALT;      // Three steps back component currents
    private double[] iCurrent;        // This step's component currents (promoted to iALT on shift)
    /** TR-BDF2 stage split parameter gamma = 2 - sqrt(2) (Bank et al., 1985). */
    public static final double TRBDF2_GAMMA = 2.0 - Math.sqrt(2.0);
    /** Complementary TR-BDF2 stage fraction (1 - gamma) = sqrt(2) - 1. */
    public static final double TRBDF2_ONE_MINUS_GAMMA = 1.0 - TRBDF2_GAMMA;
    /** TR-BDF2 Stage 2 / Stage 1 step ratio r = (1 - gamma) / gamma = 1 / sqrt(2). */
    public static final double TRBDF2_RATIO = TRBDF2_ONE_MINUS_GAMMA / TRBDF2_GAMMA;
    /** Shared TR-BDF2 capacitor/coupled-inductor Jacobian factor 2 / gamma = 2 + sqrt(2). */
    public static final double TRBDF2_CAP_FACTOR = 2.0 / TRBDF2_GAMMA;
    /** Shared TR-BDF2 inductor Jacobian factor gamma / 2 = 1 - 1 / sqrt(2). */
    public static final double TRBDF2_IND_FACTOR = 0.5 * TRBDF2_GAMMA;
    /** TR-BDF2 Stage 2 BDF2 coefficient for y_{n+1}. */
    public static final double TRBDF2_BDF2_A0 = bdf2A0(TRBDF2_RATIO);
    /** TR-BDF2 Stage 2 BDF2 coefficient magnitude for y_{n+gamma}. */
    public static final double TRBDF2_BDF2_A1 = bdf2A1(TRBDF2_RATIO);
    /** TR-BDF2 Stage 2 BDF2 coefficient for y_n. */
    public static final double TRBDF2_BDF2_A2 = bdf2A2(TRBDF2_RATIO);

    private SolverType solverType;
    private double prevDt = -1.0;     // Previous accepted time step for variable-step BDF2
    private int trBdf2Stage = 1;      // Active stage for SOLVER_TRBDF2 (1 = TRZ, 2 = BDF2)

    // Rows pinned as island reference potentials (v = 0); b-entries must stay 0
    private int[] pinnedRows = new int[]{0};

    // LU decomposition solver state
    private Matrix matrixSolverA;     // Cached Matrix wrapper for A
    private LUDecomposition currentLU; // Active immutable LU factorization snapshot
    protected boolean matrixChanged;  // Flag to indicate A matrix needs refactorization

    // Write-through target for the per-element stamps; dense by default,
    // replaced by a triplet collector in the sparse subclass
    private MatrixAccumulator matrixAccumulator;

    // Cached stamper registry to avoid allocating registries each time step
    private final StamperRegistry stamperRegistry;

    // Elements whose type has no registered stamper; they stamp nothing and
    // behave as open circuits. Recorded so runs can surface what was skipped.
    private final java.util.List<String> skippedElements = new java.util.ArrayList<>();

    private static final double TWO_PI = 2.0 * Math.PI;
    private static final int RUIZ_MAX_EQUILIBRATION_ITERS = 20;

    // Pre-filtered active elements for buildVectorB and cached sinusoid constants
    private INetList cachedBNetlist;
    private int cachedBElementCount = -1;
    private boolean bCacheDirty = true;
    private int[] dynamicBElements = new int[0];
    private double[] sinCachedFreq = new double[0];
    private double[] sinCachedPhaseDeg = new double[0];
    private double[] sinOmega = new double[0];
    private double[] sinPhaseRad = new double[0];

    /**
     * Constructs a MatrixSolver with specified solver type.
     *
     * @param solverType the numerical integration method (e.g., Backward Euler, Trapezoidal)
     */
    public MatrixSolver(SolverType solverType) {
        this.solverType = solverType;
        this.matrixSolverA = null;
        this.currentLU = null;
        this.matrixChanged = true;
        this.stamperRegistry = StamperRegistry.createDefault(solverType);
    }

    /**
     * Initializes all matrices and vectors for MNA simulation.
     *
     * Allocates memory for system matrix A, solution vectors, node potentials,
     * and component currents based on the circuit topology (node count and
     * voltage source count).
     *
     * @param nodeCount the number of nodes in the circuit
     * @param voltageSourceCount the number of voltage sources
     * @param elementCount the total number of circuit elements
     */
    public void initializeMatrices(int nodeCount, int voltageSourceCount, int elementCount) {
        // Matrix size includes all nodes, voltage source variables, plus ground reference
        matrixSize = nodeCount + voltageSourceCount + 1;

        // Allocate system matrix A storage and its stamp accumulator; the
        // sparse subclass replaces the dense storage with null
        a = null;
        aFlat = null;
        aDirtyFromFlat = false;
        flatDirtyFrom2D = false;
        aFlatMatchesCurrentLU = false;
        matrixAccumulator = createMatrixAccumulator(matrixSize);
        bVector = new double[matrixSize];

        // Allocate node potential vectors for multi-step integration methods
        p = new double[matrixSize];
        pALT = new double[matrixSize];
        pALTALT = new double[matrixSize];
        pALTALTALT = new double[matrixSize];

        // Allocate component current vectors for multi-step integration methods
        iCurrent = new double[elementCount];
        iALT = new double[elementCount];
        iALTALT = new double[elementCount];
        iALTALTALT = new double[elementCount];

        prevDt = -1.0;
        trBdf2Stage = 1;
        skippedElements.clear();
        cachedBNetlist = null;
        cachedBElementCount = -1;
        bCacheDirty = true;
        dynamicBElements = new int[0];
        sinCachedFreq = new double[0];
        sinCachedPhaseDeg = new double[0];
        sinOmega = new double[0];
        sinPhaseRad = new double[0];
        matrixSolverA = null;
        currentLU = null;
        matrixChanged = true;
    }

    /**
     * Creates a standalone 2D system-matrix storage array for subclasses that
     * opt into explicit {@code double[][]} storage.
     *
     * <p>The default dense solver uses flat row-major {@code aFlat} allocated
     * in {@link #createMatrixAccumulator(int)} and lazily materializes a 2D
     * view in {@link #getSystemMatrix()}; sparse subclasses override this to
     * return {@code null} and keep the matrix purely in their accumulator.
     *
     * @param size matrix order
     * @return dense system-matrix storage, or {@code null} for sparse backends
     */
    protected double[][] createSystemMatrixStorage(final int size) {
        return new double[size][size];
    }

    /**
     * Creates the stamp accumulator feeding {@link #buildMatrixA}.
     *
     * <p>The default allocates the contiguous flat row-major {@code aFlat}
     * backing store and returns a {@link DenseMatrixAccumulator} writing into
     * it; a sparse subclass overrides this to collect coordinate triplets
     * instead.
     *
     * @param size matrix order
     * @return accumulator receiving the component stamps
     */
    protected MatrixAccumulator createMatrixAccumulator(final int size) {
        aFlat = new double[size * size];
        return new DenseMatrixAccumulator(aFlat, size);
    }

    /** Warnings for elements skipped during stamping (no stamper for their type). */
    public java.util.List<String> getSkippedElementWarnings() {
        return skippedElements;
    }

    // Getters for matrix components
    public int getMatrixSize() {
        return matrixSize;
    }

    /**
     * Gets the dense system-matrix storage.
     *
     * @return the dense A storage; {@code null} for sparse subclasses that
     *         keep the matrix in their accumulator
     */
    public double[][] getSystemMatrix() {
        if (aFlat != null) {
            if (a == null || a.length != matrixSize) {
                a = new double[matrixSize][matrixSize];
            }
            if (aDirtyFromFlat) {
                for (int i = 0; i < matrixSize; i++) {
                    System.arraycopy(aFlat, i * matrixSize, a[i], 0, matrixSize);
                }
                aDirtyFromFlat = false;
            }
            flatDirtyFrom2D = true;
        }
        return a;
    }

    public double[] getb() {
        return bVector;
    }

    public double[] getP() {
        return p;
    }

    public double[] getPALT() {
        return pALT;
    }

    public double[] getPALTALT() {
        return pALTALT;
    }

    public double[] getPALTALTALT() {
        return pALTALTALT;
    }

    public double[] getIALT() {
        return iALT;
    }

    /**
     * Current-step component currents, filled by ComponentCurrentCalculator.
     * The next updateNodePotentials call promotes them into iALT.
     */
    public double[] getICurrent() {
        return iCurrent;
    }

    public double[] getIALTALT() {
        return iALTALT;
    }

    public double[] getIALTALTALT() {
        return iALTALTALT;
    }

    public SolverType getSolverType() {
        return solverType;
    }

    /**
     * Gets the previous accepted time step used for variable-step BDF2 ratios.
     *
     * @return previous time step in seconds, or a non-positive value if unset
     */
    public double getPreviousDt() {
        return prevDt;
    }

    /**
     * Sets the previous accepted time step used for variable-step BDF2 ratios.
     *
     * @param prevDt previous time step in seconds
     */
    public void setPreviousDt(final double prevDt) {
        this.prevDt = prevDt;
    }

    /**
     * Gets the active TR-BDF2 stage ({@code 1} = TRZ sub-step, {@code 2} = BDF2 sub-step).
     *
     * @return {@code 1} or {@code 2}
     */
    public int getTrBdf2Stage() {
        return trBdf2Stage;
    }

    /**
     * Sets the active TR-BDF2 stage ({@code 1} = TRZ sub-step, {@code 2} = BDF2 sub-step).
     *
     * @param stage {@code 1} or {@code 2}
     */
    public void setTrBdf2Stage(final int stage) {
        this.trBdf2Stage = stage == 2 ? 2 : 1;
    }

    /**
     * Computes the step-size ratio {@code r = dt_n / dt_{n-1}} for variable-step BDF2.
     * Returns {@code 1.0} when no prior step is recorded or when the step size is unchanged,
     * preserving bit-identical fixed-step coefficients.
     *
     * @param dt current time step {@code dt_n}
     * @return step ratio {@code r}
     */
    public double bdf2Ratio(final double dt) {
        if (prevDt <= 0.0 || dt <= 0.0 || prevDt == dt) {
            return 1.0;
        }
        return dt / prevDt;
    }

    /**
     * Variable-step BDF2 coefficient for {@code y_n}: {@code (1 + 2r) / (1 + r)}.
     * Collapses identically to {@code 1.5} when {@code r == 1.0}.
     */
    public static double bdf2A0(final double r) {
        return r == 1.0 ? 1.5 : (1.0 + 2.0 * r) / (1.0 + r);
    }

    /**
     * Variable-step BDF2 coefficient magnitude for {@code y_{n-1}}: {@code 1 + r}.
     * Collapses identically to {@code 2.0} when {@code r == 1.0}.
     */
    public static double bdf2A1(final double r) {
        return r == 1.0 ? 2.0 : 1.0 + r;
    }

    /**
     * Variable-step BDF2 coefficient for {@code y_{n-2}}: {@code r^2 / (1 + r)}.
     * Collapses identically to {@code 0.5} when {@code r == 1.0}.
     */
    public static double bdf2A2(final double r) {
        return r == 1.0 ? 0.5 : (r * r) / (1.0 + r);
    }

    /**
     * Updates node potentials by shifting history for time-stepping methods.
     *
     * Implements the history shifting mechanism for multi-step integration methods:
     * - Shift node potentials: pALTALTALT <- pALTALT <- pALT <- p
     * - Shift component currents: iALTALTALT <- iALTALT <- iALT <- current values
     *
     * This method should be called at the end of each time step, after the matrix
     * solution is complete and component currents have been calculated. It prepares
     * the history arrays for the next time step, enabling higher-order time-stepping
     * methods (e.g., Gear-Shichman).
     *
     * @param dt the time step size (seconds)
     * @param time the current simulation time (seconds)
     */
    public void updateNodePotentials(double dt, double time) {
        // Shift node potential history:
        // Move two-steps-back to three-steps-back
        System.arraycopy(pALTALT, 0, pALTALTALT, 0, matrixSize);
        // Move one-step-back to two-steps-back
        System.arraycopy(pALT, 0, pALTALT, 0, matrixSize);
        // Move current to one-step-back
        System.arraycopy(p, 0, pALT, 0, matrixSize);

        // Shift component current history:
        // Move two-steps-back to three-steps-back
        System.arraycopy(iALTALT, 0, iALTALTALT, 0, iALT.length);
        // Move one-step-back to two-steps-back
        System.arraycopy(iALT, 0, iALTALT, 0, iALT.length);
        // Promote this step's currents (computed by ComponentCurrentCalculator,
        // legacy: iALT[i] = element._currentInAmps) to one-step-back
        System.arraycopy(iCurrent, 0, iALT, 0, iALT.length);

        prevDt = dt;
    }

    /**
     * Clamps the shifted node potential histories ({@code pALT}, {@code pALTALT} for
     * BDF2 / Gear-Shichman, and current {@code p}) relative to {@code refNode} into
     * {@code [minDelta, maxDelta]} for post-pole op-amp anti-windup.
     */
    public void clampNodeHistory(final int node, final int refNode,
                                 final double minDelta, final double maxDelta) {
        if (node <= 0 || node >= pALT.length) {
            return;
        }
        clampPotentialInArray(pALT, node, refNode, minDelta, maxDelta);
        clampPotentialInArray(pALTALT, node, refNode, minDelta, maxDelta);
        clampPotentialInArray(p, node, refNode, minDelta, maxDelta);
    }

    private static void clampPotentialInArray(final double[] arr, final int node, final int refNode,
                                              final double minDelta, final double maxDelta) {
        if (arr == null || node <= 0 || node >= arr.length) {
            return;
        }
        final double vRef = (refNode > 0 && refNode < arr.length) ? arr[refNode] : 0.0;
        final double lo = vRef + minDelta;
        final double hi = vRef + maxDelta;
        if (arr[node] > hi) {
            arr[node] = hi;
        } else if (arr[node] < lo) {
            arr[node] = lo;
        }
    }

    /**
     * Builds the system matrix A for MNA (Modified Nodal Analysis).
     *
     * Matrix A contains the conductance/admittance contributions from all circuit components.
     * Each component type (resistor, capacitor, inductor, etc.) stamps its contribution
     * into the matrix using the corresponding stamper from the registry.
     *
     * The matrix is cleared at the beginning and each component's stamper then adds its
     * contribution to the appropriate matrix positions based on its node connections.
     *
     * Extracted from legacy LKMatrices.schreibeMatrix_A() method (lines 116-367).
     * Clears the matrix, stamps element contributions from the registry, and
     * applies coupled sources and mutual-inductance entries.
     *
     * @param netlist the circuit netlist containing components and topology
     * @param dt the time step size (used for dynamic components like capacitors)
     * @param time the current simulation time
     * @param capacitorError flag reserved for capacitor error correction
     * @throws IllegalArgumentException if netlist is null
     */
    public void buildMatrixA(INetList netlist, double dt, double time, boolean capacitorError) {
        if (netlist == null) {
            throw new IllegalArgumentException("Netlist cannot be null");
        }

        matrixAccumulator.reset();

        StamperRegistry registry = this.stamperRegistry;
        final double gsRatio = solverType == SolverType.SOLVER_GS ? bdf2Ratio(dt) : 1.0;
        final double gsA0 = bdf2A0(gsRatio);
        final boolean variableGs = solverType == SolverType.SOLVER_GS && gsRatio != 1.0;

        int elementCount = netlist.getElementCount();
        for (int elementIndex = 0; elementIndex < elementCount; elementIndex++) {
            CircuitTypCore componentType = netlist.getType(elementIndex);
            int nodeX = netlist.getNodeX(elementIndex);
            int nodeY = netlist.getNodeY(elementIndex);
            int voltageSourceNumber = netlist.getVoltageSourceNumber(elementIndex);
            int nodeZ = netlist.getNodeMax() + voltageSourceNumber;
            double[] parameters = netlist.getParameter(elementIndex);

            IMatrixStamper stamper = registry.getStamper(componentType);
            if (stamper != null) {
                if (variableGs && stamper instanceof CapacitorStamper cs) {
                    cs.stampMatrixA(matrixAccumulator, nodeX, nodeY, nodeZ, parameters, dt, gsA0);
                } else if (variableGs && stamper instanceof InductorStamper ls) {
                    ls.stampMatrixA(matrixAccumulator, nodeX, nodeY, nodeZ, parameters, dt, 1.0 / gsA0);
                } else if (variableGs && stamper instanceof CoupledInductorStamper cis) {
                    cis.stampMatrixA(matrixAccumulator, nodeX, nodeY, nodeZ, parameters, dt, gsA0);
                } else {
                    stamper.stampMatrixA(matrixAccumulator, nodeX, nodeY, nodeZ, parameters, dt);
                }
            } else {
                skippedElements.add(componentType + " (element " + elementIndex
                        + ") has no simulation model and is treated as an open circuit");
            }
        }

        // Voltage-controlled voltage sources (e.g. ideal-transformer primary):
        // constrain v(x) - v(y) = gain * V(measured). The element's own
        // VoltageSourceStamper already provided the z-row terms a[z][x] += 1,
        // a[z][y] -= 1 and the through-current column a[x][z], a[y][z]; only
        // the sensing terms are added here.
        for (gecko.core.circuit.netlist.CircuitNetlist.VcvsCoupling vc : netlist.getVcvsCouplings()) {
            double[] srcParams = netlist.getParameter(vc.sourceElement());
            double clampState = (srcParams != null && srcParams.length > SourceParameters.INDEX_CLAMP_STATE)
                    ? srcParams[SourceParameters.INDEX_CLAMP_STATE] : 0.0;
            if (clampState != 0.0) {
                // Rail-clamped op-amp output: driven as an independent voltage source in buildVectorB
                continue;
            }
            int mx = netlist.getNodeX(vc.measuredElement());
            int my = netlist.getNodeY(vc.measuredElement());
            int z = netlist.getNodeMax() + netlist.getVoltageSourceNumber(vc.sourceElement());
            if (z < 0 || z >= matrixSize) {
                continue;
            }
            matrixAccumulator.add(z, mx, -vc.gain());
            matrixAccumulator.add(z, my, vc.gain());
        }

        // Voltage-controlled current sources (e.g. BJT collector/emitter
        // current sources): the source element carries
        // i = gain * V(measured) from its nodeX into its nodeY, so the KCL
        // rows of the source element get gain-weighted entries on the
        // measured node potentials.
        for (gecko.core.circuit.netlist.CircuitNetlist.VccsCoupling vc : netlist.getVccsCouplings()) {
            int xs = netlist.getNodeX(vc.sourceElement());
            int ys = netlist.getNodeY(vc.sourceElement());
            int xm = netlist.getNodeX(vc.measuredElement());
            int ym = netlist.getNodeY(vc.measuredElement());
            double gain = vc.gain();
            matrixAccumulator.add(xs, xm, gain);
            matrixAccumulator.add(ys, ym, gain);
            matrixAccumulator.add(xs, ym, -gain);
            matrixAccumulator.add(ys, xm, -gain);
        }

        // Ideal-transformer secondary: enforce i_f = -gain * i_d between the
        // follower and driver z-currents. The follower's own stamper provided
        // only the KCL column (no z-row voltage equation).
        for (gecko.core.circuit.netlist.CircuitNetlist.ZCurrentMirrorCoupling zc
                : netlist.getZCurrentMirrorCouplings()) {
            int zf = netlist.getNodeMax() + netlist.getVoltageSourceNumber(zc.followerElement());
            int zd = netlist.getNodeMax() + netlist.getVoltageSourceNumber(zc.driverElement());
            if (zf < 0 || zf >= matrixSize || zd < 0 || zd >= matrixSize) {
                continue;
            }
            matrixAccumulator.add(zf, zf, 1.0 / zc.gain());
            matrixAccumulator.add(zf, zd, 1.0);
        }

        // Mutual inductance between coupled inductors: v_i = L_i di_i/dt +
        // M di_j/dt. The partner's current is a same-step unknown, so its
        // coefficient goes into the A matrix off-diagonal z-cross terms
        // (port of the legacy zuLKOP2gehoerigeM coupling stamps).
        double couplingFactor = switch (solverType) {
            case SOLVER_TRZ -> 2.0;
            case SOLVER_GS -> gsA0;
            case SOLVER_TRBDF2 -> TRBDF2_CAP_FACTOR;
            default -> 1.0;
        };
        for (gecko.core.circuit.netlist.MutualCouplingRegistry.Coupling c : netlist.getAllCouplings()) {
            int zi = netlist.getNodeMax() + netlist.getVoltageSourceNumber(c.getInductor1Index());
            int zj = netlist.getNodeMax() + netlist.getVoltageSourceNumber(c.getInductor2Index());
            if (zi < 0 || zi >= matrixSize || zj < 0 || zj >= matrixSize) {
                continue;
            }
            double mOverDt = couplingFactor * c.getMutualInductance() / dt;
            matrixAccumulator.add(zi, zj, -mOverDt);
            matrixAccumulator.add(zj, zi, -mOverDt);
        }

        // Note: Magnetic coupling (mutual inductance) handling is deferred for future refinement.
        // The legacy code injects coupling contributions after component stamping;
        // this will be added when LKOP2 coupling arrays are integrated into the netlist.

        // Pin one reference node per galvanic island (port of legacy
        // deSingularizeIsolatedPotentials). This must happen AFTER stamping:
        // pre-stamping a[index][index] += 1 acts as a phantom 1 S conductance
        // that the component stamps add to, which lets the circuit ground
        // float and breaks legacy parity. Zeroing the full row makes it an
        // exact v = 0 constraint instead.
        int[] singularities = netlist.getSingularityEntries();
        if (singularities == null || singularities.length == 0) {
            singularities = new int[]{0};
        }
        pinnedRows = new int[singularities.length];
        int pinnedCount = 0;
        for (int index : singularities) {
            if (index < 0 || index >= matrixSize) {
                continue;
            }
            matrixAccumulator.zeroRow(index);
            matrixAccumulator.add(index, index, 1.0);
            pinnedRows[pinnedCount++] = index;
        }
        if (pinnedCount < pinnedRows.length) {
            pinnedRows = java.util.Arrays.copyOf(pinnedRows, pinnedCount);
        }

        // Mark matrix as changed so LU decomposition will be recalculated
        if (aFlat != null) {
            aDirtyFromFlat = true;
            flatDirtyFrom2D = false;
        }
        aFlatMatchesCurrentLU = false;
        matrixChanged = true;
    }

    private void ensureBElementCache(final INetList netlist) {
        final int elementCount = netlist.getElementCount();
        if (!bCacheDirty && cachedBNetlist == netlist && cachedBElementCount == elementCount) {
            return;
        }
        cachedBNetlist = netlist;
        cachedBElementCount = elementCount;
        bCacheDirty = false;

        int[] active = new int[elementCount];
        int count = 0;
        boolean hasSinSource = false;
        for (int i = 0; i < elementCount; i++) {
            if (!hasDynamicBContribution(netlist, i)) {
                continue;
            }
            active[count++] = i;
            if (isSinusoidalSource(netlist, i)) {
                hasSinSource = true;
            }
        }
        dynamicBElements = (count == elementCount) ? active : java.util.Arrays.copyOf(active, count);

        if (hasSinSource) {
            sinCachedFreq = new double[elementCount];
            sinCachedPhaseDeg = new double[elementCount];
            sinOmega = new double[elementCount];
            sinPhaseRad = new double[elementCount];
            java.util.Arrays.fill(sinCachedFreq, Double.NaN);
            java.util.Arrays.fill(sinCachedPhaseDeg, Double.NaN);
            for (int i = 0; i < count; i++) {
                int idx = dynamicBElements[i];
                if (isSinusoidalSource(netlist, idx)) {
                    double[] params = netlist.getParameter(idx);
                    double frequency = params[SourceParameters.INDEX_FREQUENCY];
                    double phase = params[SourceParameters.INDEX_PHASE_DEG];
                    sinCachedFreq[idx] = frequency;
                    sinCachedPhaseDeg[idx] = phase;
                    sinOmega[idx] = TWO_PI * frequency;
                    sinPhaseRad[idx] = Math.toRadians(phase);
                }
            }
        } else {
            sinCachedFreq = new double[0];
            sinCachedPhaseDeg = new double[0];
            sinOmega = new double[0];
            sinPhaseRad = new double[0];
        }
    }

    private static boolean hasDynamicBContribution(final INetList netlist, final int elementIdx) {
        final CircuitTypCore type = netlist.getType(elementIdx);
        if (type == null) {
            return false;
        }
        return switch (type) {
            case LK_LKOP2, REL_INDUCTOR, LK_U, REL_MMF, TH_TEMP, TH_AMBIENT, TH_CTH -> true;
            case NONLIN_REL, LK_MOSFET, LK_L, LK_C, LK_IGBT, LK_D, LK_THYR,
                 LK_I, TH_FLOW, TH_PvCHIP -> {
                int nx = netlist.getNodeX(elementIdx);
                int ny = netlist.getNodeY(elementIdx);
                yield nx >= 0 && ny >= 0 && nx != ny;
            }
            default -> false;
        };
    }

    private static boolean isSinusoidalSource(final INetList netlist, final int elementIdx) {
        final CircuitTypCore type = netlist.getType(elementIdx);
        if (type != CircuitTypCore.LK_I && type != CircuitTypCore.TH_FLOW && type != CircuitTypCore.TH_PvCHIP
                && type != CircuitTypCore.LK_U && type != CircuitTypCore.REL_MMF
                && type != CircuitTypCore.TH_TEMP && type != CircuitTypCore.TH_AMBIENT) {
            return false;
        }
        final double[] params = netlist.getParameter(elementIdx);
        if (params == null || params.length <= SourceParameters.INDEX_AMPLITUDE_SIN) {
            return false;
        }
        final int sourceType = (int) params[SourceParameters.INDEX_SOURCE_TYPE];
        return sourceType == SourceType.QUELLE_SIN_NEW || sourceType == SourceType.QUELLE_SIN;
    }

    private double evalSinusoid(final int elementIdx, final double[] params, final double time) {
        final double amplitude = params[SourceParameters.INDEX_AMPLITUDE_SIN];
        final double frequency = params[SourceParameters.INDEX_FREQUENCY];
        final double phase = params[SourceParameters.INDEX_PHASE_DEG];
        final double offset = params[SourceParameters.INDEX_OFFSET];
        final double omega;
        final double phaseRad;
        if (elementIdx < sinCachedFreq.length
                && Double.doubleToRawLongBits(frequency) == Double.doubleToRawLongBits(sinCachedFreq[elementIdx])
                && Double.doubleToRawLongBits(phase) == Double.doubleToRawLongBits(sinCachedPhaseDeg[elementIdx])) {
            omega = sinOmega[elementIdx];
            phaseRad = sinPhaseRad[elementIdx];
        } else {
            omega = TWO_PI * frequency;
            phaseRad = Math.toRadians(phase);
            if (elementIdx < sinCachedFreq.length) {
                sinCachedFreq[elementIdx] = frequency;
                sinCachedPhaseDeg[elementIdx] = phase;
                sinOmega[elementIdx] = omega;
                sinPhaseRad[elementIdx] = phaseRad;
            }
        }
        return amplitude * Math.sin(omega * time - phaseRad) + offset;
    }

    /**
     * Builds the right-hand side vector b for the MNA system (Ax=b).
     *
     * This method stamps the b-vector contributions from all circuit components,
     * including:
     * - Inductors (history terms from previous currents)
     * - Capacitors (history terms from previous voltages)
     * - Independent voltage and current sources (with support for DC, AC, and controlled variants)
     * - Nonlinear components (diodes, IGBTs, thyristors)
     * - Coupled inductors (LKOP2) with mutual inductance coupling
     *
     * The method uses different formulations based on the solver type:
     * - SOLVER_BE (Backward Euler): First-order accurate, stable
     * - SOLVER_TRZ (Trapezoidal): Second-order accurate, oscillation-prone
     * - SOLVER_GS (Gear-Shichman): Second-order A-stable BDF2 (variable-step capable)
     * - SOLVER_TRBDF2 (TR-BDF2): L-stable second-order Bank et al. (1985) composite method
     *
     * Extracted from LKMatrices.schreibeMatrix_B() (lines 368-595).
     *
     * @param netlist the circuit netlist containing component types, node connections, and parameters
     * @param dt the time step (integration time interval in seconds)
     * @param time the current simulation time (used for time-dependent sources)
     * @param capacitorError flag for capacitor error correction (reserved for future use)
     */
    public void buildVectorB(INetList netlist, double dt, double time, boolean capacitorError) {
        final double FAST_NULL_L = SolverConstants.FAST_NULL_L;  // Threshold for negligible inductance

        // Clear vector b for accumulation
        for (int i = 0; i < matrixSize; i++) {
            bVector[i] = 0.0;
        }

        ensureBElementCache(netlist);

        final double gsRatio = solverType == SolverType.SOLVER_GS ? bdf2Ratio(dt) : 1.0;
        final double gsA0 = bdf2A0(gsRatio);
        final double gsA1 = bdf2A1(gsRatio);
        final double gsA2 = bdf2A2(gsRatio);
        final double gsL1 = gsRatio == 1.0 ? SolverConstants.GEAR_SHICHMAN_COEFF_4_3 : (gsA1 / gsA0);
        final double gsL2 = gsRatio == 1.0 ? SolverConstants.GEAR_SHICHMAN_COEFF_1_3 : (gsA2 / gsA0);
        final boolean trBdf2 = solverType == SolverType.SOLVER_TRBDF2;
        final double trBdf2H1 = TRBDF2_GAMMA * dt;
        final double trBdf2H2 = TRBDF2_ONE_MINUS_GAMMA * dt;
        final double trBdf2L1 = TRBDF2_BDF2_A1 / TRBDF2_BDF2_A0;
        final double trBdf2L2 = TRBDF2_BDF2_A2 / TRBDF2_BDF2_A0;

        // Iterate through pre-filtered dynamic elements and stamp b-vector contributions
        for (int activeIdx = 0; activeIdx < dynamicBElements.length; activeIdx++) {
            final int elementIdx = dynamicBElements[activeIdx];
            CircuitTypCore componentType = netlist.getType(elementIdx);
            int nodeX = netlist.getNodeX(elementIdx);
            int nodeY = netlist.getNodeY(elementIdx);
            int voltageSourceNumber = netlist.getVoltageSourceNumber(elementIdx);
            int voltageSourceIdx = netlist.getNodeMax() + voltageSourceNumber;

            double bContribution = 0.0;

            switch (componentType) {
                // ===== Nonlinear Reluctance (Newton-Raphson companion flux offset) =====
                case NONLIN_REL -> {
                    double[] params = netlist.getParameter(elementIdx);
                    double iComp = (params.length > gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX
                            && Double.isFinite(params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX]))
                            ? params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX] : 0.0;
                    bVector[nodeX] -= iComp;
                    bVector[nodeY] += iComp;
                }

                // ===== Resistors and passive components (no b-vector contribution) =====
                case LK_R, REL_RELUCTANCE, TH_RTH, LK_S -> {
                    // No contribution to b-vector (handled in matrix A)
                }

                // ===== Power MOSFET (bilateral channel when gate ON, antiparallel body diode when gate OFF) =====
                case LK_MOSFET -> {
                    double[] params = netlist.getParameter(elementIdx);
                    boolean gateOn = params.length > DiodeParameters.INDEX_GATE_SIGNAL
                            && params[DiodeParameters.INDEX_GATE_SIGNAL] > 0.5;
                    if (!gateOn
                            && ComponentCurrentCalculator.isConducting(params)
                            && params.length > DiodeParameters.INDEX_FORWARD_VOLTAGE
                            && params[DiodeParameters.INDEX_FORWARD_VOLTAGE] > 0.0) {
                        // Antiparallel body diode conducting in reverse (anode at nodeY, cathode at nodeX)
                        bContribution = -params[DiodeParameters.INDEX_FORWARD_VOLTAGE]
                                / params[DiodeParameters.INDEX_CURRENT_RESISTANCE];
                        bVector[nodeX] += bContribution;
                        bVector[nodeY] -= bContribution;
                    }
                }

                // ===== Inductors (with history terms) =====
                case LK_L -> {
                    double[] params = netlist.getParameter(elementIdx);
                    double inductance = params[InductorParameters.INDEX_INDUCTANCE];

                    if (inductance < FAST_NULL_L) {
                        // Nearly-zero inductance: treat as connection
                        if (solverType == SolverType.SOLVER_BE) {
                            bContribution = -iALT[elementIdx];
                        } else if (solverType == SolverType.SOLVER_TRZ) {
                            bContribution = -iALT[elementIdx] - dt * (pALT[nodeX] - pALT[nodeY]) / (2 * FAST_NULL_L);
                        } else if (solverType == SolverType.SOLVER_GS) {
                            bContribution = -gsL1 * iALT[elementIdx] + gsL2 * iALTALT[elementIdx];
                        } else if (trBdf2) {
                            bContribution = trBdf2Stage == 1
                                    ? -iALT[elementIdx] - trBdf2H1 * (pALT[nodeX] - pALT[nodeY]) / (2 * FAST_NULL_L)
                                    : -trBdf2L1 * iALT[elementIdx] + trBdf2L2 * iALTALT[elementIdx];
                        }
                    } else {
                        // Standard inductor history term
                        if (solverType == SolverType.SOLVER_BE) {
                            bContribution = -iALT[elementIdx];
                        } else if (solverType == SolverType.SOLVER_TRZ) {
                            bContribution = -iALT[elementIdx] - dt * (pALT[nodeX] - pALT[nodeY]) / (2 * inductance);
                        } else if (solverType == SolverType.SOLVER_GS) {
                            bContribution = -gsL1 * iALT[elementIdx] + gsL2 * iALTALT[elementIdx];
                        } else if (trBdf2) {
                            bContribution = trBdf2Stage == 1
                                    ? -iALT[elementIdx] - trBdf2H1 * (pALT[nodeX] - pALT[nodeY]) / (2 * inductance)
                                    : -trBdf2L1 * iALT[elementIdx] + trBdf2L2 * iALTALT[elementIdx];
                        }
                    }
                    bVector[nodeX] += bContribution;
                    bVector[nodeY] -= bContribution;
                }

                // ===== Coupled Inductors (LKOP2 / REL_INDUCTOR with mutual inductance) =====
                case LK_LKOP2, REL_INDUCTOR -> {
                    double[] params = netlist.getParameter(elementIdx);
                    double inductanceInAMatrix = params[InductorParameters.INDEX_EFFECTIVE_L];

                    if (solverType == SolverType.SOLVER_BE) {
                        bContribution = -iALT[elementIdx] * (inductanceInAMatrix / dt);
                    } else if (solverType == SolverType.SOLVER_TRZ) {
                        bContribution = -(pALT[nodeX] - pALT[nodeY]) - iALT[elementIdx] * (2 * inductanceInAMatrix / dt);
                    } else if (solverType == SolverType.SOLVER_GS) {
                        bContribution = (-gsA1 * iALT[elementIdx] + gsA2 * iALTALT[elementIdx]) * (inductanceInAMatrix / dt);
                    } else if (trBdf2) {
                        bContribution = trBdf2Stage == 1
                                ? -(pALT[nodeX] - pALT[nodeY]) - iALT[elementIdx] * (2 * inductanceInAMatrix / trBdf2H1)
                                : (-TRBDF2_BDF2_A1 * iALT[elementIdx] + TRBDF2_BDF2_A2 * iALTALT[elementIdx])
                                        * (inductanceInAMatrix / trBdf2H2);
                    }

                    bVector[voltageSourceIdx] += bContribution;

                    // Mutual inductance: partner's previous-step current is
                    // history here; its same-step coefficient went into A.
                    // GS history mirrors the self-term's BDF2 pair (-a1, +a2).
                    for (gecko.core.circuit.netlist.MutualCouplingRegistry.Coupling c
                            : netlist.getCouplingsFor(elementIdx)) {
                        int partner = c.involves(elementIdx)
                                ? (c.getInductor1Index() == elementIdx
                                        ? c.getInductor2Index() : c.getInductor1Index())
                                : -1;
                        if (partner < 0 || partner >= netlist.getElementCount()) {
                            continue;
                        }
                        if (solverType == SolverType.SOLVER_GS) {
                            bVector[voltageSourceIdx] -= (gsA1 * iALT[partner]
                                    - gsA2 * iALTALT[partner]) * (c.getMutualInductance() / dt);
                        } else if (trBdf2) {
                            if (trBdf2Stage == 1) {
                                bVector[voltageSourceIdx] -= (2.0 * c.getMutualInductance() / trBdf2H1)
                                        * iALT[partner];
                            } else {
                                bVector[voltageSourceIdx] -= (TRBDF2_BDF2_A1 * iALT[partner]
                                        - TRBDF2_BDF2_A2 * iALTALT[partner])
                                        * (c.getMutualInductance() / trBdf2H2);
                            }
                        } else {
                            double couplingFactorB = solverType == SolverType.SOLVER_TRZ ? 2.0 : 1.0;
                            bVector[voltageSourceIdx] -= couplingFactorB
                                    * c.getMutualInductance() / dt * iALT[partner];
                        }
                    }
                }

                // ===== Capacitors (with history terms) =====
                case TH_CTH, LK_C -> {
                    double[] params = netlist.getParameter(elementIdx);
                    if (componentType == CircuitTypCore.TH_CTH) {
                        params[CapacitorParameters.INDEX_EFFECTIVE_C] = params[CapacitorParameters.INDEX_CAPACITANCE];
                        params[CapacitorParameters.INDEX_NONLINEAR_FACTOR] = params[CapacitorParameters.INDEX_CAPACITANCE];
                    }
                    double capacitance = params[CapacitorParameters.INDEX_EFFECTIVE_C];
                    double nonlinearFactor = params[CapacitorParameters.INDEX_NONLINEAR_FACTOR];
                    double fac = 1.0 - nonlinearFactor / capacitance;

                    if (solverType == SolverType.SOLVER_BE) {
                        bContribution = capacitance / dt * (pALT[nodeX] - pALT[nodeY]) + fac * params[CapacitorParameters.INDEX_COMPANION_CURRENT];
                    } else if (solverType == SolverType.SOLVER_TRZ) {
                        bContribution = 2 * capacitance / dt * (pALT[nodeX] - pALT[nodeY]) + iALT[elementIdx] + fac * params[CapacitorParameters.INDEX_COMPANION_CURRENT];
                    } else if (solverType == SolverType.SOLVER_GS) {
                        bContribution = capacitance / dt * (gsA1 * (pALT[nodeX] - pALT[nodeY]) - gsA2 * (pALTALT[nodeX] - pALTALT[nodeY])) + fac * params[CapacitorParameters.INDEX_COMPANION_CURRENT];
                    } else if (trBdf2) {
                        bContribution = trBdf2Stage == 1
                                ? 2 * capacitance / trBdf2H1 * (pALT[nodeX] - pALT[nodeY]) + iALT[elementIdx]
                                        + fac * params[CapacitorParameters.INDEX_COMPANION_CURRENT]
                                : capacitance / trBdf2H2 * (TRBDF2_BDF2_A1 * (pALT[nodeX] - pALT[nodeY])
                                        - TRBDF2_BDF2_A2 * (pALTALT[nodeX] - pALTALT[nodeY]))
                                        + fac * params[CapacitorParameters.INDEX_COMPANION_CURRENT];
                    }
                    bVector[nodeX] += bContribution;
                    bVector[nodeY] -= bContribution;
                }

                // ===== Nonlinear Semiconductors (Diodes, IGBTs, Thyristors) =====
                case LK_IGBT, LK_D, LK_THYR -> {
                    double[] params = netlist.getParameter(elementIdx);
                    if (ComponentCurrentCalculator.isConducting(params)) {
                        // ON-state resistance component
                        bContribution = params[DiodeParameters.INDEX_FORWARD_VOLTAGE] / params[DiodeParameters.INDEX_CURRENT_RESISTANCE];
                        bVector[nodeX] += bContribution;
                        bVector[nodeY] -= bContribution;
                    }
                }

                // ===== Current Sources (independent and controlled) =====
                case LK_I, TH_FLOW, TH_PvCHIP -> {
                    double[] params = netlist.getParameter(elementIdx);
                    int sourceType = (int) params[SourceParameters.INDEX_SOURCE_TYPE];

                    switch (sourceType) {
                        case SourceType.QUELLE_DC_NEW, SourceType.QUELLE_DC,
                             SourceType.QUELLE_SIGNALGESTEUERT_NEW, SourceType.QUELLE_SIGNALGESTEUERT -> {
                            bContribution = -params[SourceParameters.INDEX_VALUE_DC];
                        }
                        case SourceType.QUELLE_SIN_NEW, SourceType.QUELLE_SIN -> {
                            // Sinusoidal source: amplitude * sin(omega*t - phaseRad) + offset
                            bContribution = -evalSinusoid(elementIdx, params, time);
                        }
                        case SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY_NEW,
                             SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY -> {
                            // Voltage-controlled current sources are handled via matrix A
                            bContribution = 0.0;
                        }
                        default -> {
                            bContribution = 0.0;
                        }
                    }

                    bVector[nodeX] += bContribution;
                    bVector[nodeY] -= bContribution;
                }

                // ===== Voltage Sources (independent and controlled) =====
                case LK_U, REL_MMF, TH_TEMP, TH_AMBIENT -> {
                    double[] params = netlist.getParameter(elementIdx);
                    int sourceType = (int) params[SourceParameters.INDEX_SOURCE_TYPE];

                    switch (sourceType) {
                        case SourceType.QUELLE_DC_NEW, SourceType.QUELLE_DC,
                             SourceType.QUELLE_SIGNALGESTEUERT_NEW, SourceType.QUELLE_SIGNALGESTEUERT -> {
                            bVector[voltageSourceIdx] += params[SourceParameters.INDEX_VALUE_DC];
                        }
                        case SourceType.QUELLE_SIN_NEW, SourceType.QUELLE_SIN -> {
                            // Sinusoidal voltage source
                            bVector[voltageSourceIdx] += evalSinusoid(elementIdx, params, time);
                        }
                        case SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY_NEW,
                             SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY -> {
                            // Voltage-controlled voltage source
                            if (params[SourceParameters.INDEX_CLAMP_STATE] == -1) {
                                bVector[voltageSourceIdx] += params[SourceParameters.INDEX_CLAMP_MIN];
                            }
                            if (params[SourceParameters.INDEX_CLAMP_STATE] == 1) {
                                bVector[voltageSourceIdx] += params[SourceParameters.INDEX_CLAMP_MAX];
                            }
                        }
                        case SourceType.QUELLE_VOLTAGECONTROLLED_TRANSFORMER_NEW,
                             SourceType.QUELLE_VOLTAGECONTROLLED_TRANSFORMER,
                             SourceType.QUELLE_CURRENTCONTROLLED_DIRECTLY_NEW,
                             SourceType.QUELLE_CURRENTCONTROLLED_DIRECTLY -> {
                            // Handled via matrix A
                        }
                        case SourceType.QUELLE_DIDTCURRENTCONTROLLED_NEW,
                             SourceType.QUELLE_DIDTCURRENTCONTROLLED -> {
                            // dI/dt controlled source
                            double gain = params[SourceParameters.INDEX_GAIN];
                            if (time <= 0) {
                                bVector[voltageSourceIdx] += 2 * gain * params[15] / dt;
                            } else {
                                bVector[voltageSourceIdx] += gain * pALT[voltageSourceIdx + 1] / dt;
                            }
                        }
                        default -> {
                        }
                    }
                }

                // ===== Terminal Elements and Special Components =====
                case LK_TERMINAL, TH_TERMINAL, REL_TERMINAL, LK_GLOBAL_TERMINAL,
                     TH_GLOBAL_TERMINAL, REL_GLOBAL_TERMINAL, LK_M -> {
                    // No b-vector contribution for terminals or mutual inductance elements
                }

                // ===== Unknown or unsupported component types =====
                default -> {
                    // Silently ignore unknown types (already reported at circuit build time)
                }
            }
        }

        // Pinned reference rows (island grounds) must not accumulate history
        // terms (e.g. capacitor b-vector entries) — the pin enforces v = 0.
        for (int row : pinnedRows) {
            if (row >= 0 && row < matrixSize) {
                bVector[row] = 0.0;
            }
        }
    }

    /**
     * Marks the system matrix as changed, indicating that LU decomposition must be
     * recalculated on the next solve() call.
     *
     * Call this method after switch state changes or any topology modifications that
     * alter the system matrix A. The actual LU decomposition is deferred until solve()
     * is called, allowing multiple matrix changes to be batched efficiently.
     */
    public void setMatrixChanged() {
        matrixChanged = true;
    }

    /**
     * Solves the linear system Ax=b for node voltages using LU decomposition.
     *
     * This method performs the actual LU factorization (if the matrix has changed) and
     * then solves the system to compute node potentials. The result (A^-1 * b) is stored
     * in the p[] array.
     *
     * Process:
     * 1. Validates that matrices are initialized
     * 2. Creates a Matrix wrapper for A (if needed)
     * 3. Performs LU factorization (if A has changed)
     * 4. Converts b[] vector to Matrix format
     * 5. Solves Ax=b using the cached LU decomposition
     * 6. Extracts solution back to p[] array
     *
     * @throws IllegalStateException if matrices have not been initialized via initializeMatrices()
     * @throws RuntimeException if the system matrix A is singular (no unique solution)
     */
    public void solve() {
        // Validate that matrices are initialized
        if (bVector == null || p == null) {
            throw new IllegalStateException(
                    "Matrices not initialized. Call initializeMatrices() first.");
        }

        if (matrixChanged) {
            factorize();
            matrixChanged = false;
        }

        substitute();
    }

    /**
     * Factorizes the accumulated system matrix A.
     *
     * <p>The dense reference implementation constructs a fresh immutable
     * {@link LUDecomposition} snapshot ({@code currentLU}) from {@code a[][]};
     * a sparse subclass replaces this with its own factorization. Called only
     * when {@code matrixChanged} is set.
     */
    protected void factorize() {
        if (aFlat != null && !flatDirtyFrom2D) {
            // Flat contiguous row-major LU factorization copies aFlat internally
            currentLU = LUDecomposition.fromFlatRowMajor(aFlat, matrixSize);
            aFlatMatchesCurrentLU = true;
            return;
        }
        aFlatMatchesCurrentLU = false;
        if (matrixSolverA == null) {
            // Fallback when a caller mutated getSystemMatrix() directly
            matrixSolverA = new Matrix(a, matrixSize, matrixSize);
        }
        // LUDecomposition copies a[][] internally, so currentLU is an immutable snapshot
        currentLU = new LUDecomposition(matrixSolverA);
    }

    /**
     * Solves A x = b using the factorization from {@link #factorize()} and
     * stores the node potentials in {@code p}. When the factorization flags
     * ill-conditioning or produces a non-finite entry (and flat storage is
     * available), automatically re-solves using Ruiz equilibration and
     * double-double iterative refinement.
     */
    protected void substitute() {
        currentLU.solveVector(bVector, p);
        if (aFlat != null && !flatDirtyFrom2D && aFlatMatchesCurrentLU) {
            boolean needsEquilibration = currentLU.isIllConditioned();
            if (!needsEquilibration) {
                for (int i = 0; i < matrixSize; i++) {
                    if (!Double.isFinite(p[i])) {
                        needsEquilibration = true;
                        break;
                    }
                }
            }
            if (needsEquilibration) {
                LUDecomposition.solveWithRuizEquilibration(
                        aFlat, matrixSize, bVector, p, RUIZ_MAX_EQUILIBRATION_ITERS);
            }
        }
    }

    @Override
    public Object captureFactorization() {
        return currentLU;
    }

    /**
     * Restores a cached {@link LUDecomposition}. Note that {@code a[][]} (and
     * sparse triplets in subclasses) are intentionally not rewritten on a cache
     * hit because {@link #substitute()} reads only the restored factorization.
     */
    @Override
    public boolean restoreFactorization(final Object factorization) {
        if (factorization instanceof LUDecomposition lu) {
            this.currentLU = lu;
            this.aFlatMatchesCurrentLU = false;
            this.matrixChanged = false;
            return true;
        }
        return false;
    }
}
