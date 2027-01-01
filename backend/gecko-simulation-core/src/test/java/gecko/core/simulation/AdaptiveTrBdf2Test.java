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
package gecko.core.simulation;

import gecko.core.allg.SolverType;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies free two-stage embedded LTE adaptive stepping for
 * {@link SolverType#SOLVER_TRBDF2} in {@link HeadlessSimulationEngine}:
 * convergence to the analytical RC charging waveform, step rejection during the
 * fast transient, transparency with a huge tolerance, and determinism.
 */
class AdaptiveTrBdf2Test {

    private static final double COARSE_STEP = 10e-6;
    private static final double ADAPTIVE_MIN_STEP = 1e-7;
    private static final double NEVER_REJECTING_TOLERANCE = 1e6;
    private static final double DURATION = 500e-6;
    private static final double V_SRC = 10.0;
    private static final double R_OHM = 1000.0;
    private static final double C_FARAD = 100e-9;
    private static final double TAU = R_OHM * C_FARAD;

    private SimulationResult run(final SimulationConfig config) {
        final SimulationResult result = new HeadlessSimulationEngine().runSimulation(config);
        assertTrue(result.isSuccess(), "run failed: " + result.getErrorMessage());
        return result;
    }

    private SimulationConfig.Builder baseBuilder() {
        return SimulationConfig.builder()
                .circuitModel(buildRcModel())
                .simulationDuration(DURATION)
                .solverType(SolverType.SOLVER_TRBDF2)
                .signals(List.of("uOut"));
    }

    private static CircuitModel buildRcModel() {
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData u = new CircuitModel.ComponentData(4, "U", 20, 14, 503);
        final double[] uParams = new double[21];
        uParams[0] = 401.0;
        uParams[1] = V_SRC;
        u.setRawParameters(uParams);
        model.addCircuitComponent(u);

        final CircuitModel.ComponentData r = new CircuitModel.ComponentData(1, "R", 18, 9, 504);
        r.setRawParameters(new double[]{R_OHM});
        model.addCircuitComponent(r);

        final CircuitModel.ComponentData c = new CircuitModel.ComponentData(3, "C", 27, 15, 503);
        c.setRawParameters(new double[]{C_FARAD, 0.0});
        c.setTerminalXLabels(new String[]{"uOut"});
        model.addCircuitComponent(c);

        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{20, 12}, {20, 11}, {20, 10}, {20, 9}}));
        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{16, 9}, {16, 8}, {17, 8}, {18, 8}, {19, 8}, {20, 8}, {21, 8},
                        {22, 8}, {23, 8}, {24, 8}, {25, 8}, {26, 8}, {27, 8}, {27, 9},
                        {27, 10}, {27, 11}, {27, 12}, {27, 13}}));
        model.addConnection(new CircuitModel.ConnectionData("LK",
                new int[][]{{27, 17}, {26, 17}, {25, 17}, {24, 17}, {23, 17}, {22, 17},
                        {21, 17}, {20, 17}, {20, 16}}));
        return model;
    }

    private static double maxAnalyticalError(final SimulationResult result) {
        final float[] data = result.getSignalData(0);
        final int rows = result.getDataContainer().getMaximumTimeIndex(0) + 1;
        double maxErr = 0.0;
        for (int row = 1; row < rows; row++) {
            final double t = row * COARSE_STEP;
            final double expected = V_SRC * (1.0 - Math.exp(-t / TAU));
            maxErr = Math.max(maxErr, Math.abs(data[row] - expected));
        }
        return maxErr;
    }

    @Test
    void trBdf2Adaptive_rejectsFastTransientAndBeatsCoarseFixed() {
        final SimulationResult coarse = run(baseBuilder().stepWidth(COARSE_STEP).build());
        final SimulationResult adaptive = run(baseBuilder()
                .stepWidth(COARSE_STEP)
                .adaptiveStepSize(true)
                .relativeTolerance(1e-3)
                .minStepWidth(ADAPTIVE_MIN_STEP)
                .build());

        assertEquals(Boolean.TRUE, adaptive.getMetadata().get("adaptive"));
        final int rejected = (Integer) adaptive.getMetadata().get("rejectedSteps");
        assertTrue(rejected > 0, "Expected TR-BDF2 embedded LTE to reject steps at t=0, got " + rejected);
        assertTrue(adaptive.getTotalTimeSteps() > coarse.getTotalTimeSteps(),
                "Expected adaptive TR-BDF2 to take refinement steps");
        assertEquals(coarse.getTotalTimeSteps() - 1,
                adaptive.getDataContainer().getMaximumTimeIndex(0),
                "Adaptive TR-BDF2 must log the full uniform base grid");

        final double coarseErr = maxAnalyticalError(coarse);
        final double adaptiveErr = maxAnalyticalError(adaptive);
        assertTrue(adaptiveErr < coarseErr,
                "Expected adaptive TR-BDF2 error (" + adaptiveErr + ") < coarse error (" + coarseErr + ")");
    }

    @Test
    void trBdf2Adaptive_neverRejectingToleranceReproducesFixedRun() {
        final SimulationResult coarse = run(baseBuilder().stepWidth(COARSE_STEP).build());
        final SimulationResult adaptive = run(baseBuilder()
                .stepWidth(COARSE_STEP)
                .adaptiveStepSize(true)
                .relativeTolerance(NEVER_REJECTING_TOLERANCE)
                .build());

        assertEquals(0, (Integer) adaptive.getMetadata().get("rejectedSteps"));
        assertEquals(coarse.getTotalTimeSteps(), adaptive.getTotalTimeSteps());
        assertArrayEquals(coarse.getSignalData(0), adaptive.getSignalData(0));
    }

    @Test
    void trBdf2Adaptive_isDeterministic() {
        final SimulationResult first = run(baseBuilder()
                .stepWidth(COARSE_STEP)
                .adaptiveStepSize(true)
                .relativeTolerance(1e-3)
                .minStepWidth(ADAPTIVE_MIN_STEP)
                .build());
        final SimulationResult second = run(baseBuilder()
                .stepWidth(COARSE_STEP)
                .adaptiveStepSize(true)
                .relativeTolerance(1e-3)
                .minStepWidth(ADAPTIVE_MIN_STEP)
                .build());

        assertEquals(first.getTotalTimeSteps(), second.getTotalTimeSteps());
        assertEquals(first.getMetadata().get("rejectedSteps"), second.getMetadata().get("rejectedSteps"));
        assertArrayEquals(first.getSignalData(0), second.getSignalData(0));
    }
}
