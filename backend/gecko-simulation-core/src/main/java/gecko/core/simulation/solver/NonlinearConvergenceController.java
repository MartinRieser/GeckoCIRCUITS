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

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.semiconductors.ShockleyDiodeModel;
import gecko.core.circuit.netlist.INetList;
import java.util.Arrays;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Newton-Raphson convergence controller for the smooth Shockley diode model.
 *
 * <p>After each MNA solve the controller re-linearizes every diode's junction
 * equation at the latest junction voltage v0 and writes the linearization
 * into the element's parameter slots, which the existing diode stamps
 * implement exactly:
 * <pre>
 *   i_lin(v) = g(v0) * v + (i(v0) - g(v0) * v0)  =  (v - uF) / rD
 *   rD = 1 / g(v0)
 *   uF = v0 - i(v0) / g(v0)
 * </pre>
 * Iteration continues until the junction voltage change falls below the
 * tolerance. The piecewise-linear state machine keeps handling latching
 * (thyristor) and gated (IGBT) devices; if the Newton iteration does not
 * converge within the cap, the controller flags a fallback and the
 * piecewise-linear machine takes the diodes back for that step.
 *
 * @see ShockleyDiodeModel
 * @see ComponentCurrentCalculator
 */
public final class NonlinearConvergenceController {

    private static final Logger LOGGER = LogManager.getLogger(NonlinearConvergenceController.class);

    /** Junction-voltage convergence tolerance in volts. */
    public static final double VOLTAGE_TOLERANCE_V = 1e-6;

    /** Absolute current-consistency (KCL residual) tolerance in amperes. */
    public static final double CURRENT_ABS_TOLERANCE_A = 1e-6;

    /** Relative current-consistency (KCL residual) tolerance. */
    public static final double CURRENT_REL_TOLERANCE = 1e-3;

    /** Thermal voltage kT/q at 25 degrees Celsius, in volts. */
    public static final double DEFAULT_THERMAL_VOLTAGE_V = 25.85e-3;

    /** Default ideality factor (emission coefficient) of the junction. */
    public static final double DEFAULT_EMISSION_COEFFICIENT = 1.0;

    /** Fallback rated current when the netlist carries no rated current. */
    public static final double DEFAULT_REFERENCE_CURRENT_A = 1.0;

    /** Newton iterations per time step before falling back to piecewise-linear. */
    public static final int MAX_NEWTON_ITERATIONS = 50;

    /** Conductance floor; its inverse matches the classic OFF resistance. */
    public static final double MIN_CONDUCTANCE_S = 1.0 / SolverConstants.RD_OFF_THRESHOLD;

    /** Conductance ceiling bounding the on-state resistance from below. */
    public static final double MAX_CONDUCTANCE_S = 1.0e6;

    private static final double SQRT_TWO = Math.sqrt(2.0);
    private static final double EFFECTIVE_THERMAL_VOLTAGE_V =
            DEFAULT_EMISSION_COEFFICIENT * DEFAULT_THERMAL_VOLTAGE_V;

    private final int[] diodeElements;
    private final ShockleyDiodeModel[] models;
    private final double[] criticalVoltages;
    private final double[] previousVoltages;
    private int newtonIterations;
    private boolean fallbackToPiecewiseLinear;
    private boolean fallbackWarned;

    private NonlinearConvergenceController(final int[] diodeElements,
                                           final ShockleyDiodeModel[] models) {
        this.diodeElements = diodeElements;
        this.models = models;
        this.criticalVoltages = new double[diodeElements.length];
        for (int k = 0; k < models.length; k++) {
            this.criticalVoltages[k] = computeCriticalVoltage(
                    models[k].getSaturationCurrent(), EFFECTIVE_THERMAL_VOLTAGE_V);
        }
        this.previousVoltages = new double[diodeElements.length];
        Arrays.fill(this.previousVoltages, Double.NaN);
    }

    /**
     * Creates the controller from the netlist's initial diode parameters:
     * one Shockley model per LK_D element, calibrated to the element's
     * forward voltage at its rated current.
     *
     * @param netlist the circuit netlist
     * @return controller over the netlist's diodes (possibly empty)
     */
    public static NonlinearConvergenceController createFromNetlist(final INetList netlist) {
        int count = 0;
        for (int i = 0; i < netlist.getElementCount(); i++) {
            if (netlist.getType(i) == CircuitTypCore.LK_D) {
                count++;
            }
        }
        final int[] elements = new int[count];
        final ShockleyDiodeModel[] models = new ShockleyDiodeModel[count];
        int index = 0;
        for (int i = 0; i < netlist.getElementCount(); i++) {
            if (netlist.getType(i) == CircuitTypCore.LK_D) {
                elements[index] = i;
                final double[] params = netlist.getParameter(i);
                final double referenceCurrent =
                        params[DiodeParameters.INDEX_CURRENT] > 0.0
                                ? params[DiodeParameters.INDEX_CURRENT]
                                : DEFAULT_REFERENCE_CURRENT_A;
                models[index] = ShockleyDiodeModel.fromOperatingPoint(
                        params[DiodeParameters.INDEX_FORWARD_VOLTAGE], referenceCurrent,
                        DEFAULT_EMISSION_COEFFICIENT, DEFAULT_THERMAL_VOLTAGE_V);
                index++;
            }
        }
        return new NonlinearConvergenceController(elements, models);
    }

    /**
     * Resets the per-step iteration state (previous voltages, fallback flag).
     */
    public void beginStep() {
        for (int k = 0; k < previousVoltages.length; k++) {
            previousVoltages[k] = Double.NaN;
        }
        newtonIterations = 0;
        fallbackToPiecewiseLinear = false;
    }

    /**
     * Re-linearizes all diodes at the latest junction voltages and reports
     * the Newton convergence state.
     *
     * @param nodePotentials the latest node potentials from the MNA solve
     * @param netlist the circuit netlist receiving the updated stamps
     * @return true when all diode junction voltages changed less than the
     *         tolerance since the previous iteration (or the fallback is active)
     */
    public boolean updateDiodeStamps(final double[] nodePotentials, final INetList netlist) {
        if (diodeElements.length == 0 || fallbackToPiecewiseLinear) {
            return true;
        }
        if (++newtonIterations > MAX_NEWTON_ITERATIONS) {
            fallbackToPiecewiseLinear = true;
            if (!fallbackWarned) {
                fallbackWarned = true;
                LOGGER.warn("Shockley Newton-Raphson did not converge within {} iterations; "
                        + "falling back to the piecewise-linear diode state machine",
                        MAX_NEWTON_ITERATIONS);
            }
            return false;
        }
        double maxDeltaV = 0.0;
        boolean stepLimited = false;
        boolean currentsConsistent = true;
        for (int k = 0; k < diodeElements.length; k++) {
            final int element = diodeElements[k];
            final int nodeX = netlist.getNodeX(element);
            final int nodeY = netlist.getNodeY(element);
            final double rawVoltage = nodePotentials[nodeX] - nodePotentials[nodeY];
            final double prevVoltage = previousVoltages[k];
            final double[] params = netlist.getParameter(element);

            final double voltage;
            if (Double.isNaN(prevVoltage)) {
                voltage = rawVoltage;
            } else {
                // KCL/current-consistency guard: compare the linearized MNA diode current
                // against the exact Shockley current at the raw solved junction voltage.
                final double prevRd = params[DiodeParameters.INDEX_CURRENT_RESISTANCE];
                final double prevUf = params[DiodeParameters.INDEX_FORWARD_VOLTAGE];
                final boolean conductanceClamped = prevRd <= (1.0 / MAX_CONDUCTANCE_S) * (1.0 + 1e-9);
                if (!conductanceClamped && prevRd > 0.0 && Double.isFinite(prevRd) && Double.isFinite(prevUf)
                        && Double.isFinite(rawVoltage)) {
                    final double mnaCurrent = (rawVoltage - prevUf) / prevRd;
                    final double exactCurrent = models[k].current(rawVoltage);
                    final double currentResidual = Math.abs(mnaCurrent - exactCurrent);
                    final double currentTol = CURRENT_ABS_TOLERANCE_A
                            + CURRENT_REL_TOLERANCE * Math.max(Math.abs(mnaCurrent), Math.abs(exactCurrent));
                    if (!(currentResidual <= currentTol)) {
                        currentsConsistent = false;
                    }
                } else if (!conductanceClamped) {
                    currentsConsistent = false;
                }

                // SPICE-style pnjlim voltage-step limiting prevents exponential overflow
                // and oscillation on large forward-bias jumps while leaving converged steps intact.
                voltage = pnjlim(rawVoltage, prevVoltage, EFFECTIVE_THERMAL_VOLTAGE_V, criticalVoltages[k]);
                if (voltage != rawVoltage) {
                    stepLimited = true;
                }
            }

            final double conductance = clampConductance(models[k].conductance(voltage));
            final double current = models[k].current(voltage);
            params[DiodeParameters.INDEX_CURRENT_RESISTANCE] = 1.0 / conductance;
            params[DiodeParameters.INDEX_FORWARD_VOLTAGE] = voltage - current / conductance;
            params[DiodeParameters.INDEX_CURRENT] = current;
            params[DiodeParameters.INDEX_VOLTAGE] = voltage;

            final double deltaV = Double.isNaN(prevVoltage)
                    ? Double.POSITIVE_INFINITY : Math.abs(voltage - prevVoltage);
            maxDeltaV = Math.max(maxDeltaV, deltaV);
            previousVoltages[k] = voltage;
        }
        return !stepLimited && currentsConsistent && maxDeltaV < VOLTAGE_TOLERANCE_V;
    }

    /**
     * Computes the SPICE critical junction voltage
     * {@code v_crit = vte * ln(vte / (sqrt(2) * Is))}.
     */
    static double computeCriticalVoltage(final double saturationCurrent, final double vte) {
        if (saturationCurrent <= 0.0 || !Double.isFinite(saturationCurrent) || vte <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        return vte * Math.log(vte / (SQRT_TWO * saturationCurrent));
    }

    /**
     * SPICE {@code pnjlim} junction-voltage step limiter for Shockley diode Newton-Raphson updates.
     * Steps at or below {@code vCrit} or within {@code 2 * vte} are returned unchanged so exact
     * converged solutions are preserved.
     *
     * @param vNew proposed new junction voltage [V]
     * @param vOld previous iteration junction voltage [V]
     * @param vte effective thermal voltage {@code n * kT/q} [V]
     * @param vCrit critical knee voltage [V]
     * @return limited junction voltage [V]
     */
    static double pnjlim(final double vNew, final double vOld, final double vte, final double vCrit) {
        if (!Double.isFinite(vNew) || !Double.isFinite(vOld)) {
            return vNew;
        }
        if (vNew > vCrit && Math.abs(vNew - vOld) > 2.0 * vte) {
            if (vOld > 0.0) {
                final double arg = 1.0 + (vNew - vOld) / vte;
                if (arg > 0.0) {
                    return vOld + vte * Math.log(arg);
                }
                return vCrit;
            }
            return vte * Math.log(vNew / vte);
        }
        return vNew;
    }

    /**
     * Checks whether the Newton iteration gave up for the current step and
     * the piecewise-linear machine must take the diodes back.
     *
     * @return true when the fallback is active for the current step
     */
    public boolean isFallbackToPiecewiseLinear() {
        return fallbackToPiecewiseLinear;
    }

    /**
     * Gets the number of LK_D elements under Newton-Raphson control.
     *
     * @return diode count
     */
    public int getDiodeCount() {
        return diodeElements.length;
    }

    private static double clampConductance(final double conductance) {
        return Math.min(Math.max(conductance, MIN_CONDUCTANCE_S), MAX_CONDUCTANCE_S);
    }
}
