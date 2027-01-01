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
package gecko.core.machine;

import gecko.core.allg.SolverType;
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that requesting {@link SolverType#SOLVER_TRBDF2} on a circuit containing
 * an electrical machine automatically pins the solver to {@link SolverType#SOLVER_GS}
 * (2nd-order BDF2), emits a user-visible warning, and matches a direct GS run.
 */
class MotorTrBdf2FallbackTest {

    private static CircuitModel buildPmDcMotorModel() {
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 20, ComponentTerminals.NORTH_SOUTH);
        vSrc.setUniqueObjectIdentifier(1);
        vSrc.setTerminalXLabels(new String[]{"a1"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 24.0, 0.0, 0.0, 0.0});
        model.addCircuitComponent(vSrc);

        final double[] dcP = new double[DcMachineParameters.MIN_ARRAY_LENGTH];
        dcP[DcMachineParameters.INDEX_RA] = 0.8;
        dcP[DcMachineParameters.INDEX_LA] = 2.0e-3;
        dcP[DcMachineParameters.INDEX_KM_OR_KF] = 0.12;
        dcP[DcMachineParameters.INDEX_FRICTION] = 5.0e-4;
        dcP[DcMachineParameters.INDEX_INERTIA] = 5.0e-4;
        dcP[DcMachineParameters.INDEX_LOAD_TORQUE] = 0.2;
        final CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PERM.getTypeNumber(), "M1", 30, 20, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(2);
        motor.setTerminalXLabels(new String[]{"a1"});
        motor.setTerminalYLabels(new String[]{"0"});
        motor.setRawParameters(dcP);
        model.addCircuitComponent(motor);
        return model;
    }

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name);
    }

    @Test
    void trBdf2WithPmDcMotorFallsBackToGsWithWarningAndMatchesGsTrajectory() {
        final List<String> signals = List.of("M1.omega_m", "M1.Te");

        final SimulationResult trBdf2Res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildPmDcMotorModel())
                        .solverType(SolverType.SOLVER_TRBDF2)
                        .stepWidth(5.0e-5)
                        .simulationDuration(0.15)
                        .signals(signals)
                        .build());
        assertTrue(trBdf2Res.isSuccess(), "Simulation failed: " + trBdf2Res.getErrorMessage());
        assertTrue(trBdf2Res.getWarnings().stream()
                        .anyMatch(w -> w.contains("SOLVER_TRBDF2_MACHINE_FALLBACK")),
                "Expected TR-BDF2 machine fallback warning, got: " + trBdf2Res.getWarnings());

        final SimulationResult gsRes = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitModel(buildPmDcMotorModel())
                        .solverType(SolverType.SOLVER_GS)
                        .stepWidth(5.0e-5)
                        .simulationDuration(0.15)
                        .signals(signals)
                        .build());
        assertTrue(gsRes.isSuccess(), "GS reference simulation failed: " + gsRes.getErrorMessage());

        final float[] omegaTr = signal(trBdf2Res, "M1.omega_m");
        final float[] omegaGs = signal(gsRes, "M1.omega_m");
        final float[] torqueTr = signal(trBdf2Res, "M1.Te");
        final float[] torqueGs = signal(gsRes, "M1.Te");
        assertEquals(omegaGs.length, omegaTr.length);
        assertTrue(omegaTr[omegaTr.length - 1] > 100.0f,
                "Motor should accelerate to steady-state speed; got " + omegaTr[omegaTr.length - 1]);
        for (int i = 0; i < omegaGs.length; i++) {
            assertEquals(omegaGs[i], omegaTr[i], 1e-6f, "Speed mismatch at step " + i);
            assertEquals(torqueGs[i], torqueTr[i], 1e-6f, "Torque mismatch at step " + i);
        }
    }
}
