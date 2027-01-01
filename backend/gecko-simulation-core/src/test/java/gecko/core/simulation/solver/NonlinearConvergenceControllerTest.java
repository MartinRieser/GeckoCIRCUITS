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
import gecko.core.circuit.netlist.CircuitNetlist;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the Newton-Raphson diode controller: the written linearization
 * satisfies the affine identity, fixed operating points converge, and the
 * iteration cap triggers the piecewise-linear fallback.
 */
class NonlinearConvergenceControllerTest {

    private static final double FORWARD_VOLTAGE = 0.7;
    private static final double RATED_CURRENT = 2.0;

    /** Netlist with a single LK_D element (element 0, nodes 1-0). */
    private static CircuitNetlist singleDiodeNetlist() {
        final CircuitNetlist netlist = new CircuitNetlist();
        netlist.initNetlist(
                new CircuitTypCore[]{CircuitTypCore.LK_D},
                new int[]{1},
                new int[]{0},
                new int[]{-1},
                new double[][]{{0.001, FORWARD_VOLTAGE, 0.001, 10.0e7, RATED_CURRENT, 0.0}},
                1, 0, 1);
        return netlist;
    }

    private static double[] potentials(final double diodeVoltage) {
        return new double[]{0.0, diodeVoltage};
    }

    @Test
    void netlistWithoutDiodes_convergesImmediately() {
        final CircuitNetlist netlist = new CircuitNetlist();
        netlist.initNetlist(
                new CircuitTypCore[]{CircuitTypCore.LK_R},
                new int[]{1},
                new int[]{0},
                new int[]{-1},
                new double[][]{{100.0}},
                1, 0, 1);
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        assertEquals(0, controller.getDiodeCount());
        assertTrue(controller.updateDiodeStamps(new double[]{0.0, 1.0}, netlist));
    }

    @Test
    void writtenStamps_implementTheNewtonLinearization() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);
        final double v0 = 0.6;
        controller.updateDiodeStamps(potentials(v0), netlist);

        // The stamped (rD, uF) pair must reproduce i(v0) + g(v0) * (v - v0)
        final double[] params = netlist.getParameter(0);
        final double rD = params[DiodeParameters.INDEX_CURRENT_RESISTANCE];
        final double uF = params[DiodeParameters.INDEX_FORWARD_VOLTAGE];
        final double i0 = params[DiodeParameters.INDEX_CURRENT];
        final double probeVoltage = 0.65;
        final double linearized = (probeVoltage - uF) / rD;
        final double expected = i0 + i0 / (v0 - uF) * (probeVoltage - v0);

        assertEquals(expected, linearized, 1e-9 * Math.abs(expected),
                "the stamps must realize the tangent of the Shockley curve at v0");
        assertTrue(rD > 0.0 && rD <= 1.0 / NonlinearConvergenceController.MIN_CONDUCTANCE_S,
                "the conductance must stay within its clamp");
    }

    @Test
    void fixedOperatingPoint_convergesOnTheSecondUpdate() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        assertFalse(controller.updateDiodeStamps(potentials(0.6), netlist),
                "the first update has no previous voltage and cannot report convergence");
        assertTrue(controller.updateDiodeStamps(potentials(0.6), netlist),
                "an unchanged operating point must converge immediately");
    }

    @Test
    void oscillatingVoltages_triggerPiecewiseLinearFallback() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        boolean converged = true;
        for (int iteration = 0; iteration <= NonlinearConvergenceController.MAX_NEWTON_ITERATIONS;
                iteration++) {
            converged = controller.updateDiodeStamps(
                    potentials(iteration % 2 == 0 ? 0.6 : 0.65), netlist);
        }
        assertFalse(converged, "oscillation must exhaust the Newton iteration cap");
        assertTrue(controller.isFallbackToPiecewiseLinear(),
                "the cap must activate the piecewise-linear fallback");

        controller.beginStep();
        assertFalse(controller.isFallbackToPiecewiseLinear(),
                "a new step must reset the fallback");
    }

    @Test
    void calibration_usesTheRatedCurrentSlot() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);
        assertEquals(1, controller.getDiodeCount());

        // The model carries the rated current at the forward voltage: stamped
        // at v = V_f the linearized current must equal the rated current
        controller.updateDiodeStamps(potentials(FORWARD_VOLTAGE), netlist);
        final double[] params = netlist.getParameter(0);
        assertEquals(RATED_CURRENT, params[DiodeParameters.INDEX_CURRENT], 1e-9 * RATED_CURRENT,
                "the Shockley curve must pass through (V_f, rated current)");
    }

    @Test
    void zeroRatedCurrent_fallsBackToDefaultReferenceCurrent() {
        final CircuitNetlist netlist = new CircuitNetlist();
        netlist.initNetlist(
                new CircuitTypCore[]{CircuitTypCore.LK_D},
                new int[]{1},
                new int[]{0},
                new int[]{-1},
                new double[][]{{0.001, FORWARD_VOLTAGE, 0.001, 10.0e7, 0.0, 0.0}},
                1, 0, 1);
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        controller.updateDiodeStamps(potentials(FORWARD_VOLTAGE), netlist);
        assertEquals(NonlinearConvergenceController.DEFAULT_REFERENCE_CURRENT_A,
                netlist.getParameter(0)[DiodeParameters.INDEX_CURRENT],
                1e-9 * NonlinearConvergenceController.DEFAULT_REFERENCE_CURRENT_A,
                "zero rated current must fall back to the default reference current");
    }

    @Test
    void multipleDiodes_areRegisteredAndStamped() {
        final CircuitNetlist netlist = new CircuitNetlist();
        final double[] diodeParams = {0.001, FORWARD_VOLTAGE, 0.001, 10.0e7, RATED_CURRENT, 0.0};
        netlist.initNetlist(
                new CircuitTypCore[]{CircuitTypCore.LK_D, CircuitTypCore.LK_D},
                new int[]{1, 2},
                new int[]{0, 0},
                new int[]{-1, -1},
                new double[][]{diodeParams.clone(), diodeParams.clone()},
                2, 0, 2);
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        assertEquals(2, controller.getDiodeCount());
        assertFalse(controller.updateDiodeStamps(new double[]{0.0, 0.6, 0.6}, netlist));
        assertEquals(0.6, netlist.getParameter(0)[DiodeParameters.INDEX_VOLTAGE], 1e-12);
        assertEquals(0.6, netlist.getParameter(1)[DiodeParameters.INDEX_VOLTAGE], 1e-12);
    }

    @Test
    void beginStep_clearsPreviousJunctionVoltages() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        assertFalse(controller.updateDiodeStamps(potentials(0.6), netlist));
        assertTrue(controller.updateDiodeStamps(potentials(0.6), netlist));
        controller.beginStep();
        assertFalse(controller.updateDiodeStamps(potentials(0.6), netlist),
                "beginStep must clear previous junction voltages");
    }

    @Test
    void voltageChangeEqualToTolerance_isNotYetConverged() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        controller.beginStep();
        assertFalse(controller.updateDiodeStamps(potentials(0.0), netlist));
        assertFalse(controller.updateDiodeStamps(
                potentials(NonlinearConvergenceController.VOLTAGE_TOLERANCE_V), netlist),
                "a change equal to the tolerance must not count as converged");
    }

    @Test
    void pnjlim_dampsLargeForwardAndBackwardJumps_andPreservesSmallSteps() {
        final double vte = NonlinearConvergenceController.DEFAULT_THERMAL_VOLTAGE_V;
        final double vCrit = NonlinearConvergenceController.computeCriticalVoltage(1.737e-12, vte);
        assertTrue(vCrit > 0.5 && vCrit < 0.7, "expected silicon-like vCrit, got " + vCrit);

        // Large forward jump from vOld > 0 is logarithmically damped
        final double vLimPos = NonlinearConvergenceController.pnjlim(5.0, 0.7, vte, vCrit);
        assertTrue(vLimPos > 0.7 && vLimPos < 1.0,
                "expected logarithmic damping between 0.7 and 1.0 V, got " + vLimPos);
        assertEquals(0.7 + vte * Math.log(1.0 + (5.0 - 0.7) / vte), vLimPos, 1e-12);

        // Large forward jump from reverse/zero bias uses vte * ln(vNew / vte)
        final double vLimNeg = NonlinearConvergenceController.pnjlim(10.0, -5.0, vte, vCrit);
        assertEquals(vte * Math.log(10.0 / vte), vLimNeg, 1e-12);
        assertTrue(Double.isFinite(vLimNeg) && vLimNeg > 0.0 && vLimNeg < vCrit);

        // Large backward jump while still above vCrit pulls safely to vCrit (no NaN)
        final double vLimBack = NonlinearConvergenceController.pnjlim(2.0, 5.0, vte, vCrit);
        assertEquals(vCrit, vLimBack, 1e-12);

        // Steps below vCrit or within 2*vte pass through unchanged
        assertEquals(-3.0, NonlinearConvergenceController.pnjlim(-3.0, 0.5, vte, vCrit), 0.0);
        assertEquals(0.72, NonlinearConvergenceController.pnjlim(0.72, 0.70, vte, vCrit), 0.0);
    }

    @Test
    void updateDiodeStamps_limitsForwardJumpAndRejectsStaleMnaCurrent() {
        final CircuitNetlist netlist = singleDiodeNetlist();
        final NonlinearConvergenceController controller =
                NonlinearConvergenceController.createFromNetlist(netlist);

        controller.beginStep();
        assertFalse(controller.updateDiodeStamps(potentials(0.65), netlist));

        // Large jump to 100 V must be clamped by pnjlim and must not report convergence
        assertFalse(controller.updateDiodeStamps(potentials(100.0), netlist));
        final double stampedV = netlist.getParameter(0)[DiodeParameters.INDEX_VOLTAGE];
        assertTrue(stampedV > 0.65 && stampedV < 1.0,
                "pnjlim must prevent jumping directly to 100 V, got " + stampedV);

        // Fresh step where voltage barely moves but stamped linearized current is inconsistent
        controller.beginStep();
        assertFalse(controller.updateDiodeStamps(potentials(0.65), netlist));
        netlist.getParameter(0)[DiodeParameters.INDEX_FORWARD_VOLTAGE] = 0.0; // inject inconsistent MNA stamp
        assertFalse(controller.updateDiodeStamps(potentials(0.65), netlist),
                "current-consistency guard must reject convergence when MNA current != Shockley current");
    }
}
