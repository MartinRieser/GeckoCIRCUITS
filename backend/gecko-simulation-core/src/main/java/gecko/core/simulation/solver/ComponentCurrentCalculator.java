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
import gecko.core.circuit.netlist.INetList;
import gecko.core.circuit.parameters.CapacitorParameters;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.circuit.parameters.NonlinearReluctanceParameters;
import gecko.core.circuit.parameters.ResistorParameters;
import gecko.core.circuit.parameters.SourceParameters;
import gecko.core.circuit.parameters.SwitchParameters;
import gecko.core.magnetic.NonlinearReluctance;

/**
 * Calculates component currents from node potentials after solving Ax=b system.
 *
 * Extracted from legacy LKMatrices.calculateComponentCurrents() method (lines 596-1144).
 * This class implements the current calculation phase of the circuit simulation,
 * computing branch currents based on component types and node voltages.
 */
public class ComponentCurrentCalculator {

    private static final double FAST_NULL_R = SolverConstants.FAST_NULL_R;
    private static final double FAST_NULL_L = SolverConstants.FAST_NULL_L;

    /** Above this resistance a semiconductor branch counts as blocking (legacy rDoffDEFAULT). */
    private static final double RD_OFF_THRESHOLD = SolverConstants.RD_OFF_THRESHOLD;

    /**
     * Determines whether a piecewise-linear diode, thyristor, IGBT, or MOSFET
     * ({@code [rD, uF, rOn, rOff, ...]}) is currently in its conducting state.
     * Uses the geometric mean of {@code rOn} and {@code rOff} so devices with
     * {@code rOff < 1e7} (e.g. {@code 1e6}) are classified accurately instead of
     * being stuck permanently ON.
     */
    public static boolean isConducting(double[] parameters) {
        return isConducting(CircuitTypCore.LK_D, parameters);
    }

    /**
     * Determines whether a piecewise-linear semiconductor or switch is currently
     * conducting, accounting for {@code LK_S} slot layout ({@code [rD, rOn, rOff]}).
     */
    public static boolean isConducting(CircuitTypCore type, double[] parameters) {
        if (parameters == null || parameters.length == 0) {
            return false;
        }
        double rD = parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE];
        int rOnIdx = (type == CircuitTypCore.LK_S) ? 1 : DiodeParameters.INDEX_R_ON;
        int rOffIdx = (type == CircuitTypCore.LK_S) ? 2 : DiodeParameters.INDEX_R_OFF;
        if (parameters.length > rOffIdx) {
            double rOn = parameters[rOnIdx];
            double rOff = parameters[rOffIdx];
            if (rOff > rOn && rOff > 0.0) {
                return rD < Math.sqrt(Math.max(rOn, FAST_NULL_R) * rOff);
            }
        }
        return rD < RD_OFF_THRESHOLD;
    }

    /** When true, the Shockley Newton-Raphson controller owns the LK_D slots. */
    private boolean diodesHandledByNewtonRaphson;

    private static final class ReluctanceCacheEntry {
        int paramLen = -1;
        double rm0 = Double.NaN;
        double phiSat = Double.NaN;
        double curveKind = Double.NaN;
        double muRSat = Double.NaN;
        NonlinearReluctance model;
    }

    // Per-netlist caches to avoid per-step NonlinearReluctance allocation and skip no-op terminals
    private INetList cachedNetlist;
    private int cachedElementCount = -1;
    private int[] activeElementIndices = new int[0];
    private ReluctanceCacheEntry[] reluctanceCache = new ReluctanceCacheEntry[0];

    private void ensureElementCaches(final INetList netlist) {
        final int elementCount = netlist.getElementCount();
        if (cachedNetlist == netlist && cachedElementCount == elementCount) {
            return;
        }
        cachedNetlist = netlist;
        cachedElementCount = elementCount;
        int[] active = new int[elementCount];
        int count = 0;
        boolean hasNonlinRel = false;
        for (int i = 0; i < elementCount; i++) {
            final CircuitTypCore type = netlist.getType(i);
            final double[] params = netlist.getParameter(i);
            if (isPureNoopElement(type, params)) {
                continue;
            }
            active[count++] = i;
            if (type == CircuitTypCore.NONLIN_REL) {
                hasNonlinRel = true;
            }
        }
        activeElementIndices = (count == elementCount) ? active : java.util.Arrays.copyOf(active, count);
        reluctanceCache = hasNonlinRel ? new ReluctanceCacheEntry[elementCount] : new ReluctanceCacheEntry[0];
    }

    private static boolean isPureNoopElement(final CircuitTypCore type, final double[] parameters) {
        if (type == null) {
            return parameters == null || parameters.length <= 1;
        }
        return switch (type) {
            case LK_TERMINAL, TH_TERMINAL, REL_TERMINAL, LK_GLOBAL_TERMINAL,
                 TH_GLOBAL_TERMINAL, REL_GLOBAL_TERMINAL, LK_M -> parameters == null || parameters.length <= 1;
            default -> false;
        };
    }

    private NonlinearReluctance getOrCreateReluctanceModel(final int elementIdx, final double[] parameters) {
        if (elementIdx >= reluctanceCache.length) {
            reluctanceCache = java.util.Arrays.copyOf(reluctanceCache, elementIdx + 1);
        }
        ReluctanceCacheEntry entry = reluctanceCache[elementIdx];
        final int len = parameters.length;
        final double rm0 = len > NonlinearReluctanceParameters.INDEX_RM0
                ? parameters[NonlinearReluctanceParameters.INDEX_RM0] : Double.NaN;
        final double phiSat = len > NonlinearReluctanceParameters.INDEX_PHI_SAT
                ? parameters[NonlinearReluctanceParameters.INDEX_PHI_SAT] : Double.NaN;
        final double curveKind = len > NonlinearReluctanceParameters.INDEX_CURVE_KIND
                ? parameters[NonlinearReluctanceParameters.INDEX_CURVE_KIND] : Double.NaN;
        final double muRSat = len > NonlinearReluctanceParameters.INDEX_MU_R_SAT
                ? parameters[NonlinearReluctanceParameters.INDEX_MU_R_SAT] : Double.NaN;
        if (entry != null
                && entry.paramLen == len
                && Double.doubleToRawLongBits(entry.rm0) == Double.doubleToRawLongBits(rm0)
                && Double.doubleToRawLongBits(entry.phiSat) == Double.doubleToRawLongBits(phiSat)
                && Double.doubleToRawLongBits(entry.curveKind) == Double.doubleToRawLongBits(curveKind)
                && Double.doubleToRawLongBits(entry.muRSat) == Double.doubleToRawLongBits(muRSat)) {
            return entry.model;
        }
        if (entry == null) {
            entry = new ReluctanceCacheEntry();
            reluctanceCache[elementIdx] = entry;
        }
        entry.paramLen = len;
        entry.rm0 = rm0;
        entry.phiSat = phiSat;
        entry.curveKind = curveKind;
        entry.muRSat = muRSat;
        entry.model = NonlinearReluctanceParameters.createModel(parameters);
        return entry.model;
    }

    /**
     * Hands the diode parameter slots to the Newton-Raphson controller for
     * the current time step; the piecewise-linear machine skips LK_D then.
     *
     * @param handledByNewton true to skip diodes in the state machine
     */
    public void setDiodesHandledByNewtonRaphson(final boolean handledByNewton) {
        this.diodesHandledByNewtonRaphson = handledByNewton;
    }

    /**
     * Calculates component currents after solving the MNA system Ax=b.
     * Legacy-compatible overload with default disturbance and error counter.
     */
    public boolean calculateComponentCurrents(
            MnaSolver matrixSolver,
            INetList netlist,
            double perturbation,
            double dt,
            double time,
            boolean isNewIteration) {
        return calculateComponentCurrents(matrixSolver, netlist, 1.0, dt, time, isNewIteration, 0);
    }

    /**
     * Calculates component currents and runs the piecewise-linear semiconductor
     * state machine (port of legacy {@code LKMatrices.calculateComponentCurrents}).
     *
     * @param stoergroesse     disturbance factor shrinking the switching thresholds
     *                         when states oscillate (legacy anti-stuck mechanism)
     * @param errorCounter     number of state re-solves already done for this step;
     *                         widens the acceptance threshold after 300/600 flips
     * @return true when a diode/thyristor/IGBT flipped its state — the caller must
     *         re-build and re-solve the same time step (legacy einSchrittZurueck)
     */
    public boolean calculateComponentCurrents(
            MnaSolver matrixSolver,
            INetList netlist,
            double stoergroesse,
            double dt,
            double time,
            boolean isNewIteration,
            int errorCounter) {

        if (matrixSolver == null) {
            throw new IllegalArgumentException("Matrix solver cannot be null");
        }
        if (netlist == null) {
            throw new IllegalArgumentException("Netlist cannot be null");
        }

        boolean stepBack = false;
        double acceptanceThreshold = errorCounter > SolverConstants.RELAXATION_THRESHOLD_TIER_2
                ? SolverConstants.RELAXATION_VOLTAGE_TIER_2
                : (errorCounter > SolverConstants.RELAXATION_THRESHOLD_TIER_1
                        ? SolverConstants.RELAXATION_VOLTAGE_TIER_1 : 0.0);

        double[] p = matrixSolver.getP();
        double[] pALT = matrixSolver.getPALT();
        double[] pALTALT = matrixSolver.getPALTALT();
        double[] iALT = matrixSolver.getIALT();
        double[] iALTALT = matrixSolver.getIALTALT();
        double[] iCurrent = matrixSolver.getICurrent();
        SolverType solverType = matrixSolver.getSolverType();

        final double gsRatio = (solverType == SolverType.SOLVER_GS && matrixSolver instanceof MatrixSolver ms)
                ? ms.bdf2Ratio(dt) : 1.0;
        final double gsA0 = MatrixSolver.bdf2A0(gsRatio);
        final double gsA1 = MatrixSolver.bdf2A1(gsRatio);
        final double gsA2 = MatrixSolver.bdf2A2(gsRatio);
        final double gsL0 = gsRatio == 1.0 ? SolverConstants.GEAR_SHICHMAN_COEFF_2_3 : (1.0 / gsA0);
        final double gsL1 = gsRatio == 1.0 ? SolverConstants.GEAR_SHICHMAN_COEFF_4_3 : (gsA1 / gsA0);
        final double gsL2 = gsRatio == 1.0 ? SolverConstants.GEAR_SHICHMAN_COEFF_1_3 : (gsA2 / gsA0);
        final boolean trBdf2 = solverType == SolverType.SOLVER_TRBDF2;
        final int trBdf2Stage = (trBdf2 && matrixSolver instanceof MatrixSolver ms) ? ms.getTrBdf2Stage() : 1;
        final double trBdf2H1 = MatrixSolver.TRBDF2_GAMMA * dt;
        final double trBdf2H2 = MatrixSolver.TRBDF2_ONE_MINUS_GAMMA * dt;
        final double trBdf2L0 = 1.0 / MatrixSolver.TRBDF2_BDF2_A0;
        final double trBdf2L1 = MatrixSolver.TRBDF2_BDF2_A1 / MatrixSolver.TRBDF2_BDF2_A0;
        final double trBdf2L2 = MatrixSolver.TRBDF2_BDF2_A2 / MatrixSolver.TRBDF2_BDF2_A0;

        ensureElementCaches(netlist);

        for (int activeIdx = 0; activeIdx < activeElementIndices.length; activeIdx++) {
            final int elementIdx = activeElementIndices[activeIdx];
            CircuitTypCore componentType = netlist.getType(elementIdx);
            int nodeX = netlist.getNodeX(elementIdx);
            int nodeY = netlist.getNodeY(elementIdx);
            double[] parameters = netlist.getParameter(elementIdx);

            switch (componentType) {

                case NONLIN_REL -> {
                    double fDrop = p[nodeX] - p[nodeY];
                    double rm0 = (parameters.length > NonlinearReluctanceParameters.INDEX_RM0
                            && Double.isFinite(parameters[NonlinearReluctanceParameters.INDEX_RM0])
                            && parameters[NonlinearReluctanceParameters.INDEX_RM0] > 0.0)
                            ? parameters[NonlinearReluctanceParameters.INDEX_RM0]
                            : NonlinearReluctanceParameters.DEFAULT_RM0;
                    NonlinearReluctance model = getOrCreateReluctanceModel(elementIdx, parameters);
                    double flux = model != null
                            ? model.flux(fDrop)
                            : fDrop / Math.max(rm0, NonlinearReluctanceParameters.MIN_RELUCTANCE);
                    iALT[elementIdx] = flux;
                    if (parameters.length > NonlinearReluctanceParameters.INDEX_SAVED_FLUX) {
                        parameters[NonlinearReluctanceParameters.INDEX_SAVED_FLUX] = flux;
                    }
                }

                case LK_R, REL_RELUCTANCE, TH_RTH -> {
                    double resistance = parameters[ResistorParameters.INDEX_RESISTANCE];
                    if (resistance < FAST_NULL_R) {
                        resistance = FAST_NULL_R;
                    }
                    parameters[ResistorParameters.INDEX_CURRENT] = (p[nodeX] - p[nodeY]) / resistance;
                }

                case LK_S -> {
                    double resistance = parameters[SwitchParameters.INDEX_CURRENT_RESISTANCE];
                    if (resistance < FAST_NULL_R) {
                        resistance = FAST_NULL_R;
                    }
                    // legacy storage: LK_S -> [3]=i,[4]=u; MOSFET -> [4]=i,[5]=u.
                    // params[1] holds the rOn slot of LK_S and must not be clobbered.
                    writeCurrentAndVoltage(parameters, SwitchParameters.INDEX_CURRENT,
                            (p[nodeX] - p[nodeY]) / resistance, p[nodeX] - p[nodeY]);
                }

                case LK_MOSFET -> {
                    double rD = Math.max(parameters[SwitchParameters.INDEX_CURRENT_RESISTANCE], FAST_NULL_R);
                    double uf = parameters.length > DiodeParameters.INDEX_FORWARD_VOLTAGE
                            ? parameters[DiodeParameters.INDEX_FORWARD_VOLTAGE] : 0.0;
                    boolean gateOn = parameters.length > SwitchParameters.INDEX_GATE_SIGNAL
                            && parameters[SwitchParameters.INDEX_GATE_SIGNAL] > 0.5;
                    double voltage = p[nodeX] - p[nodeY];
                    boolean conducting = isConducting(parameters);
                    if (gateOn) {
                        writeCurrentAndVoltage(parameters, SwitchParameters.INDEX_CURRENT,
                                voltage / rD, voltage);
                        if (!conducting && parameters.length > DiodeParameters.INDEX_R_ON
                                && parameters[DiodeParameters.INDEX_R_ON] > 0.0) {
                            parameters[SwitchParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_ON];
                            stepBack = true;
                        }
                    } else if (uf >= 0.0
                            && parameters.length > DiodeParameters.INDEX_R_OFF
                            && parameters[DiodeParameters.INDEX_R_OFF] > 0.0) {
                        // Gate OFF: antiparallel body diode conducts when V_SD = V_Y - V_X > uF (voltage < 0)
                        double effectiveUf = (conducting && voltage < 0.0) ? -uf : 0.0;
                        writeCurrentAndVoltage(parameters, SwitchParameters.INDEX_CURRENT,
                                (voltage - effectiveUf) / rD, voltage);
                        double reverseVoltage = -voltage;
                        if (conducting && reverseVoltage < stoergroesse * uf - acceptanceThreshold) {
                            parameters[SwitchParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_OFF];
                            stepBack = true;
                        } else if (!conducting && reverseVoltage > stoergroesse * uf + acceptanceThreshold) {
                            parameters[SwitchParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_ON];
                            stepBack = true;
                        }
                    } else {
                        writeCurrentAndVoltage(parameters, SwitchParameters.INDEX_CURRENT,
                                voltage / rD, voltage);
                    }
                }

                case LK_L -> {
                    double inductance = parameters[InductorParameters.INDEX_INDUCTANCE];
                    double voltage = p[nodeX] - p[nodeY];

                    if (inductance < FAST_NULL_L) {
                        if (solverType == SolverType.SOLVER_BE) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = iALT[elementIdx] + dt / FAST_NULL_L * voltage;
                        } else if (solverType == SolverType.SOLVER_TRZ) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = iALT[elementIdx] + dt / (2 * FAST_NULL_L) *
                                    (voltage + (pALT[nodeX] - pALT[nodeY]));
                        } else if (solverType == SolverType.SOLVER_GS) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = gsL0 * dt / FAST_NULL_L * voltage +
                                    gsL1 * iALT[elementIdx] - gsL2 * iALTALT[elementIdx];
                        } else if (trBdf2) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = trBdf2Stage == 1
                                    ? iALT[elementIdx] + trBdf2H1 / (2 * FAST_NULL_L) * (voltage + (pALT[nodeX] - pALT[nodeY]))
                                    : trBdf2L0 * trBdf2H2 / FAST_NULL_L * voltage
                                            + trBdf2L1 * iALT[elementIdx] - trBdf2L2 * iALTALT[elementIdx];
                        }
                    } else {
                        if (solverType == SolverType.SOLVER_BE) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = iALT[elementIdx] + dt / inductance * voltage;
                        } else if (solverType == SolverType.SOLVER_TRZ) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = iALT[elementIdx] + dt / (2 * inductance) *
                                    (voltage + (pALT[nodeX] - pALT[nodeY]));
                        } else if (solverType == SolverType.SOLVER_GS) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = gsL0 * dt / inductance * voltage +
                                    gsL1 * iALT[elementIdx] - gsL2 * iALTALT[elementIdx];
                        } else if (trBdf2) {
                            parameters[InductorParameters.INDEX_INITIAL_CURRENT] = trBdf2Stage == 1
                                    ? iALT[elementIdx] + trBdf2H1 / (2 * inductance) * (voltage + (pALT[nodeX] - pALT[nodeY]))
                                    : trBdf2L0 * trBdf2H2 / inductance * voltage
                                            + trBdf2L1 * iALT[elementIdx] - trBdf2L2 * iALTALT[elementIdx];
                        }
                    }
                }

                case TH_CTH, LK_C -> {
                    if (componentType == CircuitTypCore.TH_CTH) {
                        parameters[CapacitorParameters.INDEX_EFFECTIVE_C] = parameters[CapacitorParameters.INDEX_CAPACITANCE];
                        parameters[CapacitorParameters.INDEX_NONLINEAR_FACTOR] = parameters[CapacitorParameters.INDEX_CAPACITANCE];
                    }
                    double capacitance = parameters[CapacitorParameters.INDEX_EFFECTIVE_C];
                    double nonlinearFactor = parameters[CapacitorParameters.INDEX_NONLINEAR_FACTOR];
                    double fac = capacitance > 0.0 ? 1.0 - nonlinearFactor / capacitance : 0.0;
                    double nonLinearCorrectionCurrent = -fac * parameters[CapacitorParameters.INDEX_COMPANION_CURRENT];

                    double voltage = p[nodeX] - p[nodeY];
                    double previousVoltage = pALT[nodeX] - pALT[nodeY];

                    if (solverType == SolverType.SOLVER_BE) {
                        parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = capacitance / dt * (voltage - previousVoltage);
                    } else if (solverType == SolverType.SOLVER_TRZ) {
                        parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = 2 * capacitance / dt * (voltage - previousVoltage) - iALT[elementIdx];
                    } else if (solverType == SolverType.SOLVER_GS) {
                        double twoStepsBack = pALTALT[nodeX] - pALTALT[nodeY];
                        parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = capacitance / dt * (gsA0 * voltage - gsA1 * previousVoltage + gsA2 * twoStepsBack);
                    } else if (trBdf2) {
                        if (trBdf2Stage == 1) {
                            parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = 2 * capacitance / trBdf2H1
                                    * (voltage - previousVoltage) - iALT[elementIdx];
                        } else {
                            double twoStepsBack = pALTALT[nodeX] - pALTALT[nodeY];
                            parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] = capacitance / trBdf2H2
                                    * (MatrixSolver.TRBDF2_BDF2_A0 * voltage
                                            - MatrixSolver.TRBDF2_BDF2_A1 * previousVoltage
                                            + MatrixSolver.TRBDF2_BDF2_A2 * twoStepsBack);
                        }
                    }
                    parameters[CapacitorParameters.INDEX_COMPANION_CURRENT] = parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE];
                    parameters[CapacitorParameters.INDEX_INITIAL_VOLTAGE] += nonLinearCorrectionCurrent;
                }

                case LK_I, TH_FLOW, TH_PvCHIP -> {
                    int sourceType = (int) parameters[SourceParameters.INDEX_SOURCE_TYPE];
                    switch (sourceType) {
                        case SourceType.QUELLE_DC_NEW, SourceType.QUELLE_DC,
                             SourceType.QUELLE_SIGNALGESTEUERT_NEW, SourceType.QUELLE_SIGNALGESTEUERT -> {
                            parameters[SourceParameters.INDEX_VALUE_DC] = parameters[SourceParameters.INDEX_VALUE_DC];
                        }
                        case SourceType.QUELLE_SIN_NEW, SourceType.QUELLE_SIN -> {
                            double amplitude = parameters[SourceParameters.INDEX_AMPLITUDE_SIN];
                            double frequency = parameters[SourceParameters.INDEX_FREQUENCY];
                            double phase = parameters[SourceParameters.INDEX_PHASE_DEG];
                            double offset = parameters[SourceParameters.INDEX_OFFSET];
                            parameters[SourceParameters.INDEX_VALUE_DC] = amplitude * Math.sin(2 * Math.PI * frequency * time -
                                    Math.toRadians(phase)) + offset;
                        }
                        case SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY_NEW,
                             SourceType.QUELLE_VOLTAGECONTROLLED_DIRECTLY -> {
                            double vccsCurrent = 0.0;
                            if (netlist instanceof gecko.core.circuit.netlist.CircuitNetlist cn) {
                                for (gecko.core.circuit.netlist.CircuitNetlist.VccsCoupling vc : cn.getVccsCouplings()) {
                                    if (vc.sourceElement() == elementIdx) {
                                        int xm = netlist.getNodeX(vc.measuredElement());
                                        int ym = netlist.getNodeY(vc.measuredElement());
                                        vccsCurrent += vc.gain() * (p[xm] - p[ym]);
                                    }
                                }
                            }
                            parameters[SourceParameters.INDEX_VALUE_DC] = vccsCurrent;
                        }
                        default -> {
                        }
                    }
                }

                case LK_U, REL_MMF, TH_TEMP, TH_AMBIENT, LK_TRANS -> {
                    int voltageSourceNumber = netlist.getVoltageSourceNumber(elementIdx);
                    int voltageSourceIdx = netlist.getNodeMax() + voltageSourceNumber;
                    if (voltageSourceNumber >= 0 && voltageSourceIdx >= 0 && voltageSourceIdx < p.length
                            && parameters.length > SourceParameters.INDEX_SAVED_CURRENT) {
                        parameters[SourceParameters.INDEX_SAVED_CURRENT] = p[voltageSourceIdx];
                    }
                }

                case LK_D -> {
                    if (diodesHandledByNewtonRaphson) {
                        // The Newton-Raphson controller owns the diode slots
                        // (resistance, forward voltage, current, voltage)
                        break;
                    }
                    // Port of the legacy diode model: params[0]=current rD, [1]=uF,
                    // [2]=rOn, [3]=rOff, [4]=i, [5]=u. The piecewise-linear state
                    // flip sets [0] and requests a re-solve of this time step.
                    double rD = parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE];
                    double uf = parameters[DiodeParameters.INDEX_FORWARD_VOLTAGE];
                    double voltage = p[nodeX] - p[nodeY];
                    writeCurrentAndVoltage(parameters, DiodeParameters.INDEX_CURRENT, (voltage - uf) / rD, voltage);
                    boolean conducting = isConducting(parameters);
                    if (conducting && voltage < stoergroesse * uf - acceptanceThreshold) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_OFF];
                        stepBack = true;
                    } else if (!conducting
                            && voltage > stoergroesse * uf + acceptanceThreshold) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_ON];
                        stepBack = true;
                    }
                }
                case LK_THYR -> {
                    double rD = parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE];
                    double uf = parameters[DiodeParameters.INDEX_FORWARD_VOLTAGE];
                    double voltage = p[nodeX] - p[nodeY];
                    writeCurrentAndVoltage(parameters, DiodeParameters.INDEX_CURRENT, (voltage - uf) / rD, voltage);
                    if (voltage < stoergroesse * uf - acceptanceThreshold
                            && rD < 0.5 * parameters[DiodeParameters.INDEX_R_OFF]) {
                        if (time - parameters[DiodeParameters.INDEX_LAST_CROSSING_TIME]
                                > 3 * parameters[DiodeParameters.INDEX_TURN_OFF_DELAY]) {
                            parameters[DiodeParameters.INDEX_LAST_CROSSING_TIME] = time;
                        }
                        if (time - parameters[DiodeParameters.INDEX_LAST_CROSSING_TIME]
                                >= parameters[DiodeParameters.INDEX_TURN_OFF_DELAY]) {
                            parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_OFF];
                            stepBack = true;
                        }
                    }
                    if (parameters[DiodeParameters.INDEX_GATE_SIGNAL] == 1.0
                            && voltage > stoergroesse * uf + acceptanceThreshold
                            && !isConducting(parameters)) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_ON];
                        stepBack = true;
                    }
                }

                case LK_IGBT -> {
                    double rD = Math.max(parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE], FAST_NULL_R);
                    double uf = parameters[DiodeParameters.INDEX_FORWARD_VOLTAGE];
                    double voltage = p[nodeX] - p[nodeY];
                    writeCurrentAndVoltage(parameters, DiodeParameters.INDEX_CURRENT, (voltage - uf) / rD, voltage);
                    boolean conducting = isConducting(parameters);
                    if (conducting && parameters[DiodeParameters.INDEX_GATE_SIGNAL] == 1.0
                            && voltage < stoergroesse * uf - acceptanceThreshold) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_OFF];
                        stepBack = true;
                    }
                    if (parameters[DiodeParameters.INDEX_GATE_SIGNAL] == 1.0 && !conducting
                            && voltage > stoergroesse * uf + acceptanceThreshold) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_ON];
                        stepBack = true;
                    }
                    if (parameters[DiodeParameters.INDEX_GATE_SIGNAL] == 0.0
                            && parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] == parameters[DiodeParameters.INDEX_R_ON]
                            && parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] != parameters[DiodeParameters.INDEX_R_OFF]) {
                        parameters[DiodeParameters.INDEX_CURRENT_RESISTANCE] = parameters[DiodeParameters.INDEX_R_OFF];
                        stepBack = true;
                    }
                }

                case LK_LKOP2, REL_INDUCTOR -> {
                    int voltageSourceNumber = netlist.getVoltageSourceNumber(elementIdx);
                    int voltageSourceIdx = netlist.getNodeMax() + voltageSourceNumber;
                    parameters[InductorParameters.INDEX_INITIAL_CURRENT] = p[voltageSourceIdx];
                }

                case LK_TERMINAL, TH_TERMINAL, REL_TERMINAL, LK_GLOBAL_TERMINAL,
                     TH_GLOBAL_TERMINAL, REL_GLOBAL_TERMINAL, LK_M -> {
                }

                default -> {
                }
            }

            // Legacy stores the element current in a type-specific parameter slot;
            // keep the solver's current-state array in sync so the next history
            // shift promotes it to iALT (inductor/cap history terms depend on it).
            if (parameters.length > 1) {
                int currentSlot = switch (componentType) {
                    case LK_S, LK_MOSFET, LK_D, LK_THYR, LK_IGBT -> DiodeParameters.INDEX_CURRENT;
                    case LK_U, REL_MMF, TH_TEMP, TH_AMBIENT, LK_TRANS -> SourceParameters.INDEX_SAVED_CURRENT;
                    case NONLIN_REL -> gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_SAVED_FLUX;
                    default -> ResistorParameters.INDEX_CURRENT;
                };
                iCurrent[elementIdx] = parameters[Math.min(currentSlot, parameters.length - 1)];
            }
        }

        return stepBack;
    }

    /** Writes current/voltage into legacy storage slots, tolerating short arrays. */
    private static void writeCurrentAndVoltage(double[] parameters, int slot,
                                               double current, double voltage) {
        if (parameters.length > slot) {
            parameters[slot] = current;
        }
        if (parameters.length > slot + 1) {
            parameters[slot + 1] = voltage;
        }
    }
}
