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
package gecko.core.circuit.netlist;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import java.util.*;

/**
 * Core netlist representation for circuit simulation.
 *
 * <p>A CircuitNetlist contains all information needed for MNA (Modified Nodal Analysis):
 * <ul>
 *   <li>Component types and connectivity (nodes)</li>
 *   <li>Component parameters (resistance, inductance, capacitance, etc.)</li>
 *   <li>Voltage source numbering for the extended MNA system</li>
 *   <li>Magnetic coupling information between inductors</li>
 * </ul>
 *
 * <p>Key responsibilities:
 * <ul>
 *   <li>Store component types, nodes, and parameters</li>
 *   <li>Track node and voltage source numbering</li>
 *   <li>Manage mutual inductance couplings via MutualCouplingRegistry</li>
 *   <li>Provide access to netlist data for matrix stamping</li>
 * </ul>
 *
 * <p>Usage:
 * <pre>
 * CircuitNetlist netlist = new CircuitNetlist();
 * netlist.initNetlist(types, nodeX, nodeY, voltageSourceNr, params,
 *                     maxNodeIndex, maxVoltageSourceIndex, elementCount);
 * netlist.registerMutualCoupling(L1_idx, L2_idx, k, L1_value, L2_value);
 * </pre>
 */
public class CircuitNetlist implements INetList {

    // Basic circuit topology
    private CircuitTypCore[] componentTypes;
    private int[] nodeX;          // X terminal node indices
    private int[] nodeY;          // Y terminal node indices
    private int[] voltageSourceNumbers;  // Voltage source numbering for extended MNA
    private double[][] parameters;       // Component parameters

    // Netlist metrics
    private int nodeCount;              // Maximum node index (nodes 0 to nodeCount)
    private int voltageSourceCount;     // Maximum voltage source index
    private int elementCount;           // Total number of elements

    // Magnetic coupling management
    private final MutualCouplingRegistry couplingRegistry;

    // Current simulation state
    private double simulationTime;

    // Result storage (Task 3.6)
    private double[] lastNodeVoltages = new double[0];
    private double[] lastComponentCurrents = new double[0];

    // Singularity de-singularization entries for isolated galvanic subcircuits
    private int[] singularityEntries = new int[]{0};

    // Source file uid per element (0 = none); lets the CONTROL domain couple
    // gates and measurement blocks to the right element even when
    // non-branch components were filtered from the element list
    private long[] elementUids = new long[0];

    // Component name per element (null for synthesized elements like the BJT
    // macro expansion); enables name-based element resolution for cross-domain
    // coupling configuration
    private String[] elementNames = new String[0];

    // Voltage-controlled voltage sources: the source element enforces
    // v(nodeX) - v(nodeY) = gain * v(measured element)
    private final List<VcvsCoupling> vcvsCouplings = new ArrayList<>();

    /** A voltage-controlled voltage source created by e.g. the op-amp
     *  hidden-subcircuit expansion. */
    public record VcvsCoupling(int sourceElement, int measuredElement, double gain) {
    }

    /** Registers a VCVS: element {@code sourceElement} enforces
     *  v(nodeX) - v(nodeY) = {@code gain} * v(nodeX - nodeY of
     *  {@code measuredElement}). Both must be LK_U-type elements with a
     *  voltage-source z-slot. */
    public void registerVcvs(int sourceElement, int measuredElement, double gain) {
        vcvsCouplings.add(new VcvsCoupling(sourceElement, measuredElement, gain));
    }

    public List<VcvsCoupling> getVcvsCouplings() {
        return vcvsCouplings;
    }

    /**
     * Metadata binding an expanded multi-phase electric machine (e.g. {@code LK_MOTOR_PMSM})
     * to its stamped MNA resistance, base inductance, and companion back-EMF voltage source elements.
     */
    public record MachineBinding(
            String name,
            long uid,
            CircuitTypCore type,
            int[] rElemIndices,
            int[] lElemIndices,
            int[] eElemIndices,
            int[] phaseNodeStart,
            int[] phaseNodeEnd,
            gecko.core.machine.WindingConnection connection,
            String externalTorqueLabel,
            String externalLockLabel
    ) {
    }

    private final List<MachineBinding> machineBindings = new ArrayList<>();

    public void registerMachineBinding(final MachineBinding binding) {
        if (binding != null) {
            machineBindings.add(binding);
        }
    }

    public List<MachineBinding> getMachineBindings() {
        return machineBindings;
    }

    /**
     * Metadata binding an expanded average-value 3-phase inverter ({@code LK_INV_AVG}, type 54)
     * to its three phase voltage sources, series on-resistances, and DC-link current source.
     */
    public record AvgInverterBinding(
            String name,
            long uid,
            int[] eElemIndices,
            int[] rElemIndices,
            int dcCurrentElemIdx,
            int dcPlusNode,
            int dcMinusNode,
            String dutyLabelU,
            String dutyLabelV,
            String dutyLabelW,
            String enableLabel,
            double rOn,
            double deadTimeSec,
            double fPwmHz
    ) {
    }

    private final List<AvgInverterBinding> avgInverterBindings = new ArrayList<>();

    public void registerAvgInverterBinding(final AvgInverterBinding binding) {
        if (binding != null) {
            avgInverterBindings.add(binding);
        }
    }

    public List<AvgInverterBinding> getAvgInverterBindings() {
        return avgInverterBindings;
    }

    /**
     * A voltage-controlled current source: element {@code sourceElement}
     * carries the through-current i = {@code gain} * v(nodeX - nodeY of
     * {@code measuredElement}), from its nodeX into its nodeY. Stamped into
     * the KCL rows of the source element; no z-slot needed.
     */
    public record VccsCoupling(int sourceElement, int measuredElement, double gain) {
    }

    private final List<VccsCoupling> vccsCouplings = new ArrayList<>();

    public void registerVccs(int sourceElement, int measuredElement, double gain) {
        vccsCouplings.add(new VccsCoupling(sourceElement, measuredElement, gain));
    }

    public List<VccsCoupling> getVccsCouplings() {
        return vccsCouplings;
    }

    /**
     * Ideal-transformer secondary current constraint: the follower element's
     * z-current obeys i_f = -{@code gain} * i_d, stamped as
     * a[z_f][z_f] += 1/gain, a[z_f][z_d] += 1. Both elements must be
     * voltage-source-type elements with z-slots.
     */
    public record ZCurrentMirrorCoupling(int followerElement, int driverElement, double gain) {
    }

    private final List<ZCurrentMirrorCoupling> zCurrentMirrorCouplings = new ArrayList<>();

    public void registerZCurrentMirror(int followerElement, int driverElement, double gain) {
        zCurrentMirrorCouplings.add(new ZCurrentMirrorCoupling(followerElement, driverElement, gain));
    }

    public List<ZCurrentMirrorCoupling> getZCurrentMirrorCouplings() {
        return zCurrentMirrorCouplings;
    }

    // Non-fatal issues found while building the netlist (unknown type numbers
    // falling back to resistor, etc.), surfaced in the simulation result.
    private final List<String> buildWarnings = new ArrayList<>();

    /** Records a non-fatal netlist build issue. */
    public void addBuildWarning(String warning) {
        buildWarnings.add(warning);
    }

    /** Warnings collected while building this netlist. */
    public List<String> getBuildWarnings() {
        return buildWarnings;
    }


    // Node labels for signal resolution (scope/probe lookups by name)
    private final LabelResolver labelResolver = new LabelResolver();

    /** Node labels (e.g. "V_out" -> node index) for signal extraction. */
    public LabelResolver getLabelResolver() {
        return labelResolver;
    }

    @Override
    public int[] getSingularityEntries() {
        return singularityEntries;
    }

    public void setSingularityEntries(int[] singularityEntries) {
        this.singularityEntries = singularityEntries != null ? singularityEntries : new int[]{0};
    }

    public long[] getElementUids() {
        return elementUids;
    }

    public void setElementUids(long[] elementUids) {
        this.elementUids = elementUids != null ? elementUids : new long[0];
    }

    /** Component names per element (null entries for synthesized elements). */
    public String[] getElementNames() {
        return elementNames;
    }

    public void setElementNames(String[] elementNames) {
        this.elementNames = elementNames != null ? elementNames : new String[0];
    }

    /**
     * First element index carrying the given component name, or -1.
     *
     * @param name component name to look up
     * @return element index or -1 when no element carries the name
     */
    public int indexOfElementName(final String name) {
        if (name != null) {
            for (int i = 0; i < elementNames.length; i++) {
                if (name.equals(elementNames[i])) {
                    return i;
                }
            }
            String primName = name + " prim";
            for (int i = 0; i < elementNames.length; i++) {
                if (primName.equals(elementNames[i])) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Element index for a source file uid, or -1. */
    public int indexOfUid(long uid) {
        if (uid != 0) {
            for (int i = 0; i < elementUids.length; i++) {
                if (elementUids[i] == uid) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Creates a new empty CircuitNetlist.
     * Call initNetlist() to populate it with circuit data.
     */
    public CircuitNetlist() {
        this.couplingRegistry = new MutualCouplingRegistry();
        this.simulationTime = 0.0;
    }

    /**
     * Initialize circuit netlist from basic component data.
     *
     * <p>This method populates the netlist with all circuit topology and parameter information
     * needed for MNA. The component types array, node indices, and parameters must have
     * consistent lengths equal to elementCount.
     *
     * <p>Node numbering: Nodes are numbered from 0 (ground reference) to maxNodeIndex.
     * The total number of nodes is maxNodeIndex + 1.
     *
     * <p>Voltage source numbering: Voltage sources and LKOP2 elements (coupable inductors)
     * are numbered sequentially starting from 1. Non-source elements have -1.
     *
     * @param types component types array (one per element)
     * @param nodeX component positive terminal (X) node indices
     * @param nodeY component negative terminal (Y) node indices
     * @param voltageSourceNr voltage source numbering array (-1 for non-sources)
     * @param params component parameter arrays (layout depends on component type)
     * @param maxNodeIndex maximum node index in circuit
     * @param maxVoltageSourceIndex maximum voltage source index
     * @param elementCount total number of elements (including subcircuit)
     *
     * @throws IllegalArgumentException if array lengths are inconsistent or values invalid
     */
    public void initNetlist(
            CircuitTypCore[] types,
            int[] nodeX,
            int[] nodeY,
            int[] voltageSourceNr,
            double[][] params,
            int maxNodeIndex,
            int maxVoltageSourceIndex,
            int elementCount) {

        // Validate input arrays
        if (types == null || nodeX == null || nodeY == null || voltageSourceNr == null || params == null) {
            throw new IllegalArgumentException("Array parameters cannot be null");
        }

        if (types.length != elementCount || nodeX.length != elementCount ||
            nodeY.length != elementCount || voltageSourceNr.length != elementCount ||
            params.length != elementCount) {
            throw new IllegalArgumentException(
                String.format("Array length mismatch: expected %d elements but got types=%d, " +
                    "nodeX=%d, nodeY=%d, voltageSourceNr=%d, params=%d",
                    elementCount, types.length, nodeX.length, nodeY.length,
                    voltageSourceNr.length, params.length));
        }

        if (maxNodeIndex < 0) {
            throw new IllegalArgumentException("maxNodeIndex must be non-negative");
        }
        if (maxVoltageSourceIndex < 0) {
            throw new IllegalArgumentException("maxVoltageSourceIndex must be non-negative");
        }

        // Assign fields
        this.componentTypes = types.clone();
        this.nodeX = nodeX.clone();
        this.nodeY = nodeY.clone();
        this.voltageSourceNumbers = voltageSourceNr.clone();
        this.parameters = new double[elementCount][];
        for (int i = 0; i < elementCount; i++) {
            if (params[i] != null) {
                this.parameters[i] = normalizeParameters(types[i], params[i]);
            }
        }
        this.nodeCount = maxNodeIndex;
        this.voltageSourceCount = maxVoltageSourceIndex;
        this.elementCount = elementCount;

        // Clear any previous couplings when reinitializing
        couplingRegistry.clear();
        vcvsCouplings.clear();
        machineBindings.clear();
        avgInverterBindings.clear();
    }

    /** Minimum parameter array length: solver stamps read slots up to [39]
     *  (e.g. SIN source amplitude, subcircuit slots) and must never see ArrayIndexOutOfBounds. */
    private static final int MIN_PARAM_SLOTS = 40;

    /**
     * Normalizes an element parameter array to the classic full-slot layout.
     *
     * <p>Files written by the classic GUI always store the complete parameter
     * array including derived and state slots, but web-authored circuits
     * carry short arrays with only the user-editable prefix. The solver reads
     * derived slots directly (capacitance from [6], nonlinear factor from [7],
     * history from [10], SIN amplitude from [20]) - a short or NaN-padded
     * array poisons the whole solution with NaN. Missing values default to 0
     * (= unenergized element), and the derived slots are filled from the
     * primary value exactly like the classic editor does.
     */
    private static double[] normalizeParameters(CircuitTypCore type, double[] raw) {
        int rawLen = raw == null ? 0 : raw.length;
        double[] out = new double[Math.max(MIN_PARAM_SLOTS, rawLen)];
        for (int i = 0; i < rawLen; i++) {
            out[i] = Double.isFinite(raw[i]) ? raw[i] : 0.0;
        }
        if (type == CircuitTypCore.LK_C || type == CircuitTypCore.TH_CTH) {
            if (out[0] <= 0.0) {
                out[0] = type == CircuitTypCore.TH_CTH ? 1.0 : 100.0e-9;
            }
            // capacitance also lives in [6]; nonlinear factor defaults to C
            // (linear element, fac = 1 - factor/C = 0); [10] history starts 0
            out[6] = out[0];
            out[7] = out[0];
        } else if (type == CircuitTypCore.LK_L || type == CircuitTypCore.LK_LKOP2
                || type == CircuitTypCore.REL_INDUCTOR) {
            if (out[0] <= 0.0) {
                out[0] = (type == CircuitTypCore.LK_LKOP2 || type == CircuitTypCore.REL_INDUCTOR) ? 1.0e-3 : 3.0e-4;
            }
            if (type == CircuitTypCore.REL_INDUCTOR && out[2] <= 0.0) {
                out[2] = 10.0; // default turns N
            }
            if ((type == CircuitTypCore.LK_LKOP2 || type == CircuitTypCore.REL_INDUCTOR) && out[10] <= 0.0) {
                out[10] = out[0];
            }
        } else if (type == CircuitTypCore.NONLIN_REL) {
            if (out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0] <= 0.0) {
                out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0] =
                        gecko.core.circuit.parameters.NonlinearReluctanceParameters.DEFAULT_RM0;
            }
            if (out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_MU_R_SAT] <= 1.0) {
                out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_MU_R_SAT] =
                        gecko.core.circuit.parameters.NonlinearReluctanceParameters.DEFAULT_MU_R_SAT;
            }
            out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE] =
                    out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0];
            out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX] = 0.0;
            out[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_LAST_MMF] = 0.0;
        } else if (type == CircuitTypCore.LK_R || type == CircuitTypCore.TH_RTH
                || type == CircuitTypCore.REL_RELUCTANCE) {
            if (rawLen == 0) {
                out[0] = type == CircuitTypCore.LK_R ? 1000.0 : 1.0;
            }
        } else if (type == CircuitTypCore.LK_D || type == CircuitTypCore.LK_IGBT
                || type == CircuitTypCore.LK_THYR || type == CircuitTypCore.LK_MOSFET) {
            // [0]=rD (current state), [1]=uF, [2]=rON, [3]=rOFF, [9]=turn-off delay (THYR)
            if (rawLen <= 1) {
                out[1] = type == CircuitTypCore.LK_D ? 0.6 : 0.8;
            }
            if (out[2] <= 0.0) {
                out[2] = 10.0e-3;
            }
            if (out[3] <= 0.0) {
                out[3] = 1.0e7;
            }
            if (out[0] <= 0.0) {
                out[0] = type == CircuitTypCore.LK_D ? out[2] : out[3];
            }
            if (type == CircuitTypCore.LK_THYR && rawLen <= 9 && out[9] <= 0.0) {
                out[9] = 10.0e-6;
            }
        } else if (type == CircuitTypCore.LK_S) {
            // [0]=rD (current state), [1]=rON, [2]=rOFF
            if (out[1] <= 0.0) {
                out[1] = 10.0e-3;
            }
            if (out[2] <= 0.0) {
                out[2] = 1.0e7;
            }
            if (out[0] <= 0.0) {
                out[0] = out[2];
            }
        } else if (type == CircuitTypCore.TH_AMBIENT) {
            if (rawLen == 0) {
                out[0] = gecko.core.circuit.SourceType.QUELLE_DC_NEW;
                out[1] = 25.0;
            } else if (out[0] == 0.0 || (out[0] > 0.0 && out[0] < 1.0)) {
                // Classic BuckBoost_thermal.ipes stores [1.0E-9, 0.0, 0.0] for TREF (0 °C ref)
                out[0] = gecko.core.circuit.SourceType.QUELLE_DC_NEW;
            }
        } else if (type == CircuitTypCore.TH_PvCHIP) {
            if (rawLen == 0) {
                // Classic coupled loss chip: populated by HeadlessSimulationEngine from linked device
                out[0] = gecko.core.circuit.SourceType.QUELLE_SIGNALGESTEUERT_NEW;
                out[1] = 0.0;
            } else if (rawLen == 1
                    && out[0] != gecko.core.circuit.SourceType.QUELLE_DC
                    && out[0] != gecko.core.circuit.SourceType.QUELLE_DC_NEW
                    && out[0] != gecko.core.circuit.SourceType.QUELLE_SIGNALGESTEUERT
                    && out[0] != gecko.core.circuit.SourceType.QUELLE_SIGNALGESTEUERT_NEW) {
                // Single-value constant loss shorthand in Watts
                out[1] = out[0];
                out[0] = gecko.core.circuit.SourceType.QUELLE_DC_NEW;
            } else if (out[0] == 0.0) {
                out[0] = gecko.core.circuit.SourceType.QUELLE_DC_NEW;
            }
        } else if (type == CircuitTypCore.LK_U || type == CircuitTypCore.LK_I
                || type == CircuitTypCore.TH_FLOW || type == CircuitTypCore.TH_TEMP
                || type == CircuitTypCore.REL_MMF) {
            if (rawLen == 0 || out[0] == 0.0) {
                out[0] = gecko.core.circuit.SourceType.QUELLE_DC;
            }
            if (rawLen == 0) {
                out[1] = switch (type) {
                    case LK_I -> 1.0;
                    case TH_TEMP -> 25.0;
                    case REL_MMF -> 100.0;
                    default -> 10.0;
                };
                out[2] = 50.0;
            }
            int sourceType = (int) out[0];
            if (sourceType == gecko.core.circuit.SourceType.QUELLE_SIN
                    || sourceType == gecko.core.circuit.SourceType.QUELLE_SIN_NEW) {
                if (out[1] != 0.0) {
                    out[20] = out[1]; // SIN amplitude slot from web editor slot 1
                } else if (out[20] != 0.0) {
                    out[1] = out[20]; // Preserve classic slot 20 amplitude when slot 1 is 0
                }
                if (rawLen <= 2 && out[2] <= 0.0) {
                    out[2] = 50.0;
                }
            }
        }
        return out;
    }

    /**
     * Sets all component parameters from an existing NetListLK (or equivalent data).
     * Called by NetlistBuilder when converting circuit file data to headless netlist.
     *
     * <p>This is a factory-style convenience method that wraps initNetlist() call.
     * It allows callers to set component parameters per-element after construction.
     *
     * <p>Equivalent to calling:
     * <pre>
     * netlist.initNetlist(types, nodeX, nodeY, voltageSourceNr, params,
     *                     maxNode, maxVoltageSource, elementCount);
     * </pre>
     *
     * @param types component types array (one per element)
     * @param nodeX component positive terminal (X) node indices
     * @param nodeY component negative terminal (Y) node indices
     * @param voltageSourceNr voltage source numbering array (-1 for non-sources)
     * @param params component parameter arrays (layout depends on component type)
     * @param maxNode maximum node index in circuit
     * @param maxVoltageSource maximum voltage source index
     * @param elementCount total number of elements (including subcircuit)
     *
     * @throws IllegalArgumentException if array lengths are inconsistent or values invalid
     */
    public void setAllParameters(
            CircuitTypCore[] types,
            int[] nodeX,
            int[] nodeY,
            int[] voltageSourceNr,
            double[][] params,
            int maxNode,
            int maxVoltageSource,
            int elementCount) {
        this.initNetlist(types, nodeX, nodeY, voltageSourceNr, params,
                         maxNode, maxVoltageSource, elementCount);
    }

    /**
     * Gets a single parameter value for a component element.
     *
     * <p>Convenience method for accessing individual parameter values from the
     * multi-dimensional parameter array without exposing the full array.
     *
     * @param elementIndex the element index (0 to elementCount-1)
     * @param paramIndex the parameter index within that element's parameter array
     * @return the parameter value
     *
     * @throws IndexOutOfBoundsException if indices are out of range
     * @throws NullPointerException if parameters have not been initialized
     */
    public double getElementParam(int elementIndex, int paramIndex) {
        if (elementIndex < 0 || elementIndex >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Element index %d out of range [0, %d)", elementIndex, elementCount));
        }
        double[] params = parameters[elementIndex];
        if (params == null) {
            throw new NullPointerException(
                String.format("Parameters for element %d are null", elementIndex));
        }
        if (paramIndex < 0 || paramIndex >= params.length) {
            throw new IndexOutOfBoundsException(
                String.format("Parameter index %d out of range [0, %d)", paramIndex, params.length));
        }
        return params[paramIndex];
    }

    /**
     * Sets a single parameter value for a component element.
     *
     * <p>Convenience method for updating individual parameter values.
     * Used when parameters change during simulation (e.g., temperature-dependent values).
     *
     * @param elementIndex the element index (0 to elementCount-1)
     * @param paramIndex the parameter index within that element's parameter array
     * @param value the new parameter value
     *
     * @throws IndexOutOfBoundsException if indices are out of range
     * @throws NullPointerException if parameters have not been initialized
     */
    public void setElementParam(int elementIndex, int paramIndex, double value) {
        if (elementIndex < 0 || elementIndex >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Element index %d out of range [0, %d)", elementIndex, elementCount));
        }
        double[] params = parameters[elementIndex];
        if (params == null) {
            throw new NullPointerException(
                String.format("Parameters for element %d are null", elementIndex));
        }
        if (paramIndex < 0 || paramIndex >= params.length) {
            throw new IndexOutOfBoundsException(
                String.format("Parameter index %d out of range [0, %d)", paramIndex, params.length));
        }
        params[paramIndex] = value;
    }

    /**
     * Registers a magnetic coupling between two inductors.
     *
     * <p>This is extracted from NetListLK.definiere_magnetischeKopplungen_im_LK().
     * The coupling is defined by a coupling coefficient k (0 to 1) and the inductance
     * values of both coupled inductors. The mutual inductance is calculated as:
     * M = k * sqrt(L1 * L2)
     *
     * <p>The coupling information is used during matrix stamping (LKMatrizen) to inject
     * mutual inductance effects between coupled inductor currents.
     *
     * @param inductor1Index element index of first inductor in netlist
     * @param inductor2Index element index of second inductor in netlist
     * @param couplingCoefficient k value (typically 0 to 1, where 1 = perfect coupling)
     * @param inductance1 inductance value of first inductor (Henries)
     * @param inductance2 inductance value of second inductor (Henries)
     *
     * @return the registered Coupling object
     *
     * @throws IllegalArgumentException if coupling parameters are invalid
     * @throws IndexOutOfBoundsException if inductor indices are out of range
     */
    public MutualCouplingRegistry.Coupling registerMutualCoupling(
            int inductor1Index,
            int inductor2Index,
            double couplingCoefficient,
            double inductance1,
            double inductance2) {

        // Validate inductor indices
        if (inductor1Index < 0 || inductor1Index >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Inductor1 index %d out of range [0, %d)", inductor1Index, elementCount));
        }
        if (inductor2Index < 0 || inductor2Index >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Inductor2 index %d out of range [0, %d)", inductor2Index, elementCount));
        }

        // Delegate to registry
        return couplingRegistry.registerCoupling(inductor1Index, inductor2Index,
                                                 couplingCoefficient, inductance1, inductance2);
    }

    /**
     * Registers a dynamic mutual inductance coupling (e.g. shared-core
     * {@code REL_INDUCTOR} windings) whose mutual inductance {@code M_ij}
     * can be updated at runtime each step.
     */
    public MutualCouplingRegistry.Coupling registerDynamicMutualCoupling(
            int inductor1Index,
            int inductor2Index,
            double mutualInductance,
            double inductance1,
            double inductance2) {
        if (inductor1Index < 0 || inductor1Index >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Inductor1 index %d out of range [0, %d)", inductor1Index, elementCount));
        }
        if (inductor2Index < 0 || inductor2Index >= elementCount) {
            throw new IndexOutOfBoundsException(
                String.format("Inductor2 index %d out of range [0, %d)", inductor2Index, elementCount));
        }
        double k = (inductance1 > 0.0 && inductance2 > 0.0)
                ? Math.max(-1.0, Math.min(1.0, mutualInductance / Math.sqrt(inductance1 * inductance2)))
                : 0.0;
        MutualCouplingRegistry.Coupling coupling = couplingRegistry.registerCoupling(
                inductor1Index, inductor2Index, k, inductance1, inductance2);
        coupling.setMutualInductance(mutualInductance);
        return coupling;
    }

    /**
     * Gets all couplings involving a specific inductor.
     *
     * @param inductorIndex the inductor element index
     * @return list of couplings (empty if not coupled)
     */
    public List<MutualCouplingRegistry.Coupling> getCouplingsFor(int inductorIndex) {
        return couplingRegistry.getCouplingsFor(inductorIndex);
    }

    /**
     * Gets coupling partners for an inductor.
     *
     * @param inductorIndex the inductor element index
     * @return list of partner inductor indices
     */
    public List<Integer> getCouplingPartners(int inductorIndex) {
        return couplingRegistry.getCouplingPartners(inductorIndex);
    }

    /**
     * Gets the mutual inductance between two inductors.
     *
     * @param inductor1Index first inductor
     * @param inductor2Index second inductor
     * @return mutual inductance M, or 0 if not coupled
     */
    public double getMutualInductance(int inductor1Index, int inductor2Index) {
        return couplingRegistry.getMutualInductance(inductor1Index, inductor2Index);
    }

    /**
     * Checks if two inductors are coupled.
     *
     * @param inductor1Index first inductor
     * @param inductor2Index second inductor
     * @return true if coupled
     */
    public boolean areCoupled(int inductor1Index, int inductor2Index) {
        return couplingRegistry.areCoupled(inductor1Index, inductor2Index);
    }

    /**
     * Gets all couplings in the netlist.
     *
     * @return unmodifiable list of all couplings
     */
    public List<MutualCouplingRegistry.Coupling> getAllCouplings() {
        return couplingRegistry.getAllCouplings();
    }

    /**
     * Builds coupling arrays for LKMatrices (MNA matrix stamping).
     *
     * <p>This method is called during matrix setup to prepare mutual inductance data
     * for the MNA solver. The returned arrays are in the format:
     * <ul>
     *   <li>zuLKOP2gehoerigeM_spgQnr[] - voltage source numbers of coupling partners</li>
     *   <li>zuLKOP2gehoerigeM_kWerte[] - mutual inductance values</li>
     * </ul>
     *
     * @return triple of arrays: [spgQnr[], kWerte[]]
     */
    public double[][][] buildCouplingArrays() {
        return couplingRegistry.buildCouplingArrays(voltageSourceNumbers);
    }

    // ============================================================================
    // INetList Implementation - Basic netlist interface
    // ============================================================================

    @Override
    public int getNodeMax() {
        return nodeCount;
    }

    @Override
    public int getVoltageSourceMax() {
        return voltageSourceCount;
    }

    @Override
    public int getElementCount() {
        return elementCount;
    }

    @Override
    public CircuitTypCore getType(int index) {
        if (index < 0 || index >= elementCount) {
            throw new IndexOutOfBoundsException("Element index: " + index);
        }
        return componentTypes[index];
    }

    @Override
    public int getNodeX(int index) {
        if (index < 0 || index >= elementCount) {
            throw new IndexOutOfBoundsException("Element index: " + index);
        }
        return nodeX[index];
    }

    @Override
    public int getNodeY(int index) {
        if (index < 0 || index >= elementCount) {
            throw new IndexOutOfBoundsException("Element index: " + index);
        }
        return nodeY[index];
    }

    @Override
    public double[] getParameter(int index) {
        if (index < 0 || index >= elementCount) {
            throw new IndexOutOfBoundsException("Element index: " + index);
        }
        return parameters[index];
    }

    /**
     * Gets the full parameter array for an element.
     *
     * @param index element index
     * @return parameter array
     */
    public double[] getParameters(int index) {
        return getParameter(index);
    }

    @Override
    public int getVoltageSourceNumber(int index) {
        if (index < 0 || index >= elementCount) {
            throw new IndexOutOfBoundsException("Element index: " + index);
        }
        return voltageSourceNumbers[index];
    }

    @Override
    public double getSimulationTime() {
        return simulationTime;
    }

    /**
     * Sets the current simulation time.
     *
     * @param time the simulation time in seconds
     */
    public void setSimulationTime(double time) {
        this.simulationTime = time;
    }

    // ============================================================================
    // Task 3.6: Nonlinear Component Update & Result Storage
    // ============================================================================

    /**
     * Update nonlinear component parameters (capacitances, resistances).
     * Called before building matrix A when diode/transistor states change.
     *
     * <p>This method evaluates whether any nonlinear component's parameters
     * have changed during the current timestep (e.g., diode switching state,
     * temperature-dependent resistance). If parameters changed, the MNA matrix
     * must be rebuilt.
     *
     * <p>Extracted from NetListLK.updateNonlinearCapacitancesAndResistors().
     * Current implementation is a placeholder that returns false (no updates).
     * When component models are fully migrated to gecko-simulation-core,
     * this will iterate through registered nonlinear components and evaluate
     * their parameter changes.
     *
     * @return true if any component was updated (matrix needs rebuild), false otherwise
     */
    public boolean updateNonlinearComponents() {
        // Placeholder for now - will be implemented when component models are available
        // Return false = no updates needed (matrix unchanged)
        return false;
    }

    /**
     * Record computed result data (node voltages, component currents) after solve.
     *
     * <p>This method stores the solution vectors computed by the MatrixSolver
     * for later extraction and visualization. The data is copied (not referenced)
     * to prevent external modification.
     *
     * <p>Extracted from LKMatrizen result extraction logic.
     * Called by SimulationEngine after each timestep once the MNA system is solved.
     *
     * @param nodeVoltages node potential array from MatrixSolver.getP()
     *                     (nodeVoltages[i] = potential at node i relative to ground)
     * @param componentCurrents component current array from MatrixSolver.getIALT()
     *                           (componentCurrents[i] = current through element i)
     */
    public void storeResults(double[] nodeVoltages, double[] componentCurrents) {
        // Store for data container extraction
        this.lastNodeVoltages = nodeVoltages != null ? nodeVoltages.clone() : new double[0];
        this.lastComponentCurrents = componentCurrents != null ? componentCurrents.clone() : new double[0];
    }

    /**
     * Gets the last computed node voltages (solution vector P from MNA).
     *
     * <p>Returns the node voltage array from the most recent simulation step.
     * The array is a copy, so modifications do not affect the stored values.
     *
     * @return array of node voltages indexed by node number (0 = ground reference)
     */
    public double[] getLastNodeVoltages() {
        return lastNodeVoltages.clone();
    }

    /**
     * Gets the last computed component currents (solution vector IALT from MNA).
     *
     * <p>Returns the component current array from the most recent simulation step.
     * The array is a copy, so modifications do not affect the stored values.
     *
     * @return array of component currents indexed by element number
     */
    public double[] getLastComponentCurrents() {
        return lastComponentCurrents.clone();
    }

    /**
     * Gets reference to last computed node voltages (for performance-critical code).
     *
     * <p>CAUTION: Returns direct reference without cloning. Do not modify returned array.
     * Use only in performance-critical paths where cloning overhead is unacceptable.
     *
     * @return reference to internal node voltages array
     */
    public double[] getLastNodeVoltagesRef() {
        return lastNodeVoltages;
    }

    /**
     * Gets reference to last computed component currents (for performance-critical code).
     *
     * <p>CAUTION: Returns direct reference without cloning. Do not modify returned array.
     * Use only in performance-critical paths where cloning overhead is unacceptable.
     *
     * @return reference to internal component currents array
     */
    public double[] getLastComponentCurrentsRef() {
        return lastComponentCurrents;
    }

    // ============================================================================
    // Utility Methods
    // ============================================================================

    /**
     * Gets the total number of nodes in the netlist (including ground).
     *
     * @return total node count = nodeMax + 1
     */
    public int getTotalNodeCount() {
        return nodeCount + 1;
    }

    /**
     * Validates netlist consistency.
     * Checks that all node indices are within bounds and parameters are assigned.
     *
     * @return true if netlist is valid
     */
    public boolean isValid() {
        if (componentTypes == null || elementCount == 0) {
            return false;
        }

        for (int i = 0; i < elementCount; i++) {
            if (componentTypes[i] == null) {
                return false;
            }
            if (nodeX[i] < 0 || nodeX[i] > nodeCount) {
                return false;
            }
            if (nodeY[i] < 0 || nodeY[i] > nodeCount) {
                return false;
            }
            if (parameters[i] == null) {
                return false;
            }
        }

        return true;
    }

    /**
     * Clears all netlist data.
     * After calling this, you must call initNetlist() again to repopulate.
     */
    public void clear() {
        componentTypes = null;
        nodeX = null;
        nodeY = null;
        voltageSourceNumbers = null;
        parameters = null;
        nodeCount = 0;
        voltageSourceCount = 0;
        elementCount = 0;
        couplingRegistry.clear();
        simulationTime = 0.0;
        lastNodeVoltages = new double[0];
        lastComponentCurrents = new double[0];
    }

    @Override
    public String toString() {
        return String.format(
            "CircuitNetlist[elements=%d, nodes=0..%d, vSources=0..%d, couplings=%d, time=%.6e]",
            elementCount, nodeCount, voltageSourceCount,
            couplingRegistry.getCouplingCount(), simulationTime);
    }
}
