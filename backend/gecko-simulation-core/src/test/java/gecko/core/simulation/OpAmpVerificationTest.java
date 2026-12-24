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
import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.io.CircuitModel;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier 1 analytical verification and Tier 3 plausibility checks for the
 * operational amplifier macro-model ({@code LK_OPV1}, type 22).
 */
class OpAmpVerificationTest {

    private static CircuitModel.ComponentData opAmp(String name, double rIn, double rOut,
                                                    double fp, double av, double uMax, double uMin,
                                                    String inPlus, String inMinus, String out) {
        CircuitModel.ComponentData op = new CircuitModel.ComponentData(
                CircuitTypCore.LK_OPV1.getTypeNumber(), name, 10, 10, ComponentTerminals.WEST_EAST);
        double[] p = new double[20];
        p[0] = rIn;
        p[1] = rOut;
        p[4] = fp;
        p[5] = av;
        p[7] = uMax;
        p[8] = uMin;
        op.setRawParameters(p);
        op.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 9000L);
        op.setTerminalXLabels(new String[]{inPlus, inMinus});
        op.setTerminalYLabels(new String[]{out, "0"});
        return op;
    }

    private static int nextTestX = 100;

    private static CircuitModel.ComponentData resistor(String name, double r, String n1, String n2) {
        int x = nextTestX;
        nextTestX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), name, x, 50, ComponentTerminals.WEST_EAST);
        c.setRawParameters(new double[]{r});
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 1000L);
        c.setTerminalXLabels(new String[]{n1});
        c.setTerminalYLabels(new String[]{n2});
        return c;
    }

    private static CircuitModel.ComponentData vDc(String name, double v, String nPos, String nNeg) {
        int x = nextTestX;
        nextTestX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 50, ComponentTerminals.EAST_WEST);
        c.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, v});
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 2000L);
        c.setTerminalXLabels(new String[]{nPos});
        c.setTerminalYLabels(new String[]{nNeg});
        return c;
    }

    private static CircuitModel.ComponentData vSin(String name, double amp, double freq,
                                                   String nPos, String nNeg) {
        int x = nextTestX;
        nextTestX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), name, x, 50, ComponentTerminals.EAST_WEST);
        double[] p = new double[25];
        p[0] = SourceType.QUELLE_SIN_NEW;
        p[1] = amp;
        p[2] = freq;
        p[20] = amp;
        c.setRawParameters(p);
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 3000L);
        c.setTerminalXLabels(new String[]{nPos});
        c.setTerminalYLabels(new String[]{nNeg});
        return c;
    }

    private static void addGnd(CircuitModel model) {
        CircuitModel.ComponentData g = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 50, 50,
                ComponentTerminals.NORTH_SOUTH);
        g.setTerminalXLabels(new String[]{"0"});
        model.getCircuitComponents().add(g);
    }

    private static float[] extract(SimulationResult res, String signal) {
        DataContainerGlobal dc = res.getDataContainer();
        assertNotNull(dc);
        for (int r = 0; r < dc.getRowLength(); r++) {
            if (signal.equals(dc.getSignalName(r))) {
                int len = dc.getMaximumTimeIndex(r) + 1;
                float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    float v = dc.getValue(r, i);
                    assertTrue(Float.isFinite(v), "Non-finite " + signal + " at step " + i);
                    out[i] = v;
                }
                return out;
            }
        }
        fail("Signal not found: " + signal);
        return new float[0];
    }

    @Test
    void invertingAmplifierMatchesExactGain() {
        final double vIn = 1.0;
        final double rIn = 10_000.0;
        final double rF = 47_000.0;
        final double av = 1e5;

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vDc("V_in", vIn, "in", "0"));
        model.getCircuitComponents().add(resistor("R_in", rIn, "in", "inv"));
        model.getCircuitComponents().add(resistor("R_f", rF, "inv", "out"));
        model.getCircuitComponents().add(opAmp("OP1", 1e7, 0.1, 0.0, av, 12.0, -12.0, "0", "inv", "out"));
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_inv.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-5)
                        .simulationDuration(1e-3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("out", "inv"))
                        .build());
        assertTrue(res.isSuccess(), "Inverting op-amp failed: " + res.getErrorMessage());

        float[] out = extract(res, "out");
        double idealGain = -rF / rIn;
        double finiteAvGain = idealGain / (1.0 + (1.0 + rF / rIn) / av);
        assertEquals(vIn * finiteAvGain, out[out.length - 1], 0.005 * Math.abs(vIn * idealGain),
                "Inverting gain must match exact finite-Av formula");
    }

    @Test
    void nonInvertingAmplifierAndVoltageFollowerMatchExactGain() {
        // Non-inverting: R1 = 10k, Rf = 20k -> gain = 3.0, Vin = 2.0 V -> Vout = 6.0 V
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vDc("V_in", 2.0, "in", "0"));
        model.getCircuitComponents().add(resistor("R1", 10_000.0, "inv", "0"));
        model.getCircuitComponents().add(resistor("R_f", 20_000.0, "inv", "out"));
        model.getCircuitComponents().add(opAmp("OP1", 1e7, 0.1, 0.0, 1e5, 12.0, -12.0, "in", "inv", "out"));
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_noninv.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-5)
                        .simulationDuration(1e-3)
                        .signals(List.of("out"))
                        .build());
        assertTrue(res.isSuccess(), "Non-inverting op-amp failed: " + res.getErrorMessage());
        float[] out = extract(res, "out");
        assertEquals(6.0, out[out.length - 1], 0.03, "Non-inverting output must be 6.0 V");

        // Voltage follower: Vin = 3.5 V -> Vout = 3.5 V
        CircuitModel follower = new CircuitModel();
        follower.getCircuitComponents().add(vDc("V_in", 3.5, "in", "0"));
        follower.getCircuitComponents().add(opAmp("OP2", 1e7, 0.1, 0.0, 1e5, 12.0, -12.0, "in", "out", "out"));
        follower.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
        addGnd(follower);

        SimulationResult fRes = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_follower.ipes")
                        .circuitModel(follower)
                        .stepWidth(1e-5)
                        .simulationDuration(1e-3)
                        .signals(List.of("out"))
                        .build());
        assertTrue(fRes.isSuccess(), "Follower op-amp failed: " + fRes.getErrorMessage());
        float[] fOut = extract(fRes, "out");
        assertEquals(3.5, fOut[fOut.length - 1], 0.005, "Follower output must track input within 0.15%");
    }

    @Test
    void railSaturationClampsOutputStrictlyWithinRails() {
        for (double vIn : new double[]{5.0, -5.0}) {
            CircuitModel model = new CircuitModel();
            model.getCircuitComponents().add(vDc("V_in", vIn, "in", "0"));
            model.getCircuitComponents().add(resistor("R_in", 10_000.0, "in", "inv"));
            model.getCircuitComponents().add(resistor("R_f", 100_000.0, "inv", "out"));
            model.getCircuitComponents().add(opAmp("OP1", 1e7, 0.1, 0.0, 1e5, 12.0, -12.0, "0", "inv", "out"));
            model.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
            addGnd(model);

            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder()
                            .circuitFile("op_sat.ipes")
                            .circuitModel(model)
                            .stepWidth(1e-5)
                            .simulationDuration(1e-3)
                            .signals(List.of("out"))
                            .build());
            assertTrue(res.isSuccess(), "Saturated op-amp failed: " + res.getErrorMessage());

            float[] out = extract(res, "out");
            double expectedRail = vIn > 0 ? -12.0 : 12.0;
            assertEquals(expectedRail, out[out.length - 1], 0.06,
                    "Overdriven op-amp must clamp to rail " + expectedRail + " V");
            for (float v : out) {
                assertTrue(v >= -12.05f && v <= 12.05f,
                        "Output " + v + " violated rails [-12, +12]");
            }
        }
    }

    @Test
    void singlePoleDominantFrequencyMatchesMinus3dBRollOff() {
        // Non-inverting amp: Av = 100, fp = 1 kHz, closed-loop DC gain G0 = 10 (beta = 0.1)
        // Closed-loop -3dB pole: f_c = fp * (1 + Av * beta) = 1 kHz * 11 = 11 kHz
        final double av = 100.0;
        final double fp = 1000.0;
        final double g0Ideal = 10.0;
        final double g0Actual = av / (1.0 + av / g0Ideal); // 9.0909
        final double fCorner = fp * (1.0 + av / g0Ideal);  // 11 kHz
        final double vAmp = 0.2;

        // Check low-frequency gain (100 Hz)
        double lowPeak = runAcAndMeasureSteadyPeak(vAmp, 100.0, av, fp, 1e-5, 0.03);
        assertEquals(vAmp * g0Actual, lowPeak, 0.02 * vAmp * g0Actual,
                "Low-frequency gain must match closed-loop DC gain");

        // Check -3dB corner frequency (11 kHz)
        double cornerPeak = runAcAndMeasureSteadyPeak(vAmp, fCorner, av, fp, 2e-6, 0.002);
        double expectedCornerPeak = vAmp * g0Actual / Math.sqrt(2.0);
        assertEquals(expectedCornerPeak, cornerPeak, 0.04 * expectedCornerPeak,
                "Gain at closed-loop pole f_c must be -3 dB");
    }

    private static double runAcAndMeasureSteadyPeak(double amp, double freq,
                                                    double av, double fp,
                                                    double dt, double duration) {
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("V_in", amp, freq, "in", "0"));
        model.getCircuitComponents().add(resistor("R1", 10_000.0, "inv", "0"));
        model.getCircuitComponents().add(resistor("R_f", 90_000.0, "inv", "out"));
        model.getCircuitComponents().add(opAmp("OP1", 1e8, 0.01, fp, av, 15.0, -15.0, "in", "inv", "out"));
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_ac.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("out"))
                        .build());
        assertTrue(res.isSuccess(), "AC op-amp run failed: " + res.getErrorMessage());

        float[] out = extract(res, "out");
        double maxAbs = 0.0;
        for (int i = out.length / 2; i < out.length; i++) {
            maxAbs = Math.max(maxAbs, Math.abs(out[i]));
        }
        return maxAbs;
    }

    @Test
    void classicOpAmpIpesOscillatesWithinRails() {
        Path path = Paths.get("src/test/resources/ipes/OpAmp.ipes");
        File file = path.toFile();
        if (!file.exists()) {
            file = Paths.get("backend/gecko-simulation-core/src/test/resources/ipes/OpAmp.ipes").toFile();
        }
        assertTrue(file.exists(), "OpAmp.ipes must exist");

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile(file.getAbsolutePath())
                        .stepWidth(1e-5)
                        .simulationDuration(0.05)
                        .signals(List.of("uOUT1", "out1"))
                        .build());
        assertTrue(res.isSuccess(), "OpAmp.ipes failed: " + res.getErrorMessage());

        float[] out = extract(res, "uOUT1");
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (float v : out) {
            min = Math.min(min, v);
            max = Math.max(max, v);
            assertTrue(v >= -12.5f && v <= 12.5f,
                    "OpAmp.ipes output " + v + " exceeded ±12 V rails");
        }
        assertTrue((max - min) > 2.0f,
                "Classic OpAmp.ipes must produce non-trivial bounded output swing, got ["
                        + min + ", " + max + "]");
    }

    @Test
    void wireOnlyCascadedOpAmpsDoNotShortIntermediateNodeToGround() {
        // Two voltage followers in series with zero explicit net labels, connected solely by wires.
        // OP1 at (10, 10) orient 502: + at (8, 9), - at (8, 11), out at (12, 10)
        // OP2 at (20, 10) orient 502: + at (18, 9), - at (18, 11), out at (22, 10)
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vIn = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "V_in", 4, 11, ComponentTerminals.SOUTH_NORTH);
        vIn.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 3.0});
        vIn.setUniqueObjectIdentifier(9101L);
        model.getCircuitComponents().add(vIn);

        CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 4, 15, ComponentTerminals.NORTH_SOUTH);
        gnd.setUniqueObjectIdentifier(9102L);
        model.getCircuitComponents().add(gnd);

        CircuitModel.ComponentData op1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_OPV1.getTypeNumber(), "OP1", 10, 10, ComponentTerminals.WEST_EAST);
        double[] opP = new double[20];
        opP[0] = 1e7; opP[1] = 0.05; opP[4] = 0.0; opP[5] = 1e5; opP[7] = 12.0; opP[8] = -12.0;
        op1.setRawParameters(opP.clone());
        op1.setUniqueObjectIdentifier(9103L);
        model.getCircuitComponents().add(op1);

        CircuitModel.ComponentData op2 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_OPV1.getTypeNumber(), "OP2", 20, 10, ComponentTerminals.WEST_EAST);
        op2.setRawParameters(opP.clone());
        op2.setUniqueObjectIdentifier(9104L);
        model.getCircuitComponents().add(op2);

        CircuitModel.ComponentData rLoad = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_load", 26, 12, ComponentTerminals.NORTH_SOUTH);
        rLoad.setRawParameters(new double[]{1000.0});
        rLoad.setUniqueObjectIdentifier(9105L);
        model.getCircuitComponents().add(rLoad);

        // V_in (501): output (4,9) -> OP1.+ (8,9)
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{4, 9}, {8, 9}}));
        // V_in input (4,13) -> GND (4,13)
        // OP1 feedback: out (12,10) -> OP1.- (8,11)
        model.getConnections().add(new CircuitModel.ConnectionData("LK",
                new int[][]{{12, 10}, {12, 13}, {8, 13}, {8, 11}}));
        // Intermediate wire: OP1.out (12,10) -> OP2.+ (18,9)
        model.getConnections().add(new CircuitModel.ConnectionData("LK",
                new int[][]{{12, 10}, {14, 10}, {14, 9}, {18, 9}}));
        // OP2 feedback: out (22,10) -> OP2.- (18,11)
        model.getConnections().add(new CircuitModel.ConnectionData("LK",
                new int[][]{{22, 10}, {22, 13}, {18, 13}, {18, 11}}));
        // OP2.out (22,10) -> R_load top (26,10)
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{22, 10}, {26, 10}}));
        // R_load bottom (26,14) -> GND (4,13)
        model.getConnections().add(new CircuitModel.ConnectionData("LK",
                new int[][]{{26, 14}, {4, 14}, {4, 13}}));

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_wire_cascade.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-5)
                        .simulationDuration(1e-3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("I(R_load)"))
                        .build());
        assertTrue(res.isSuccess(), "Wire-only cascaded op-amps failed: " + res.getErrorMessage());

        float[] iLoad = extract(res, "I(R_load)");
        // 3.0 V across 1 kOhm -> 3.0 mA (if intermediate node shorted to GND, current would be ~0 A)
        assertEquals(3.0e-3, Math.abs(iLoad[iLoad.length - 1]), 1e-4,
                "Cascaded wire-only op-amp followers must deliver 3.0 mA to R_load");
    }

    @Test
    void dominantPoleOverdriveRecoversWithoutIntegratorWindup() {
        // Sinusoidal overdrive: 15 Vpk at 25 Hz (40 ms period) drives well past +10 V rail at t=10 ms,
        // then returns to 0 V at t=20 ms. With clamped pole stage, output recovers promptly.
        final double fp = 100.0;
        final double av = 1e4;
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("V_ov", 15.0, 25.0, "in", "0"));
        model.getCircuitComponents().add(opAmp("OP1", 1e7, 0.1, fp, av, 10.0, -10.0, "in", "out", "out"));
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("op_pole_recovery.ipes")
                        .circuitModel(model)
                        .stepWidth(5e-5)
                        .simulationDuration(0.022)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("out", "in"))
                        .build());
        assertTrue(res.isSuccess(), "Pole overdrive recovery failed: " + res.getErrorMessage());

        float[] out = extract(res, "out");
        float[] in = extract(res, "in");
        // Around t = 10 ms (index ~200 of ~440), output should be clamped at +10 V
        assertTrue(out[out.length / 2] > 9.5f, "Expected saturation near +10 V during overdrive");
        // Near t = 22 ms, input has returned to ~ -4.6 V and output must track cleanly without windup stall
        assertTrue(Math.abs(in[in.length - 1]) < 6.0f, "Expected input back inside linear range");
        assertEquals(in[in.length - 1], out[out.length - 1], 0.5,
                "Dominant-pole op-amp must recover from saturation without windup stall");
    }

    @Test
    void highFrequencyLinearFollowerAboveDominantPoleStaysUndistorted() {
        // Unity-gain follower with fp=100 Hz, Av=1e5 (GBW=10 MHz) and ±15 V rails.
        // At 20 kHz, 5.0 Vpk requires ~1000 Vpk before the pole (would clip under a 4x rail pre-pole clamp).
        final double freq = 20000.0;
        final double vPeak = 5.0;
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("U_hf", vPeak, freq, "v_in", "0"));
        model.getCircuitComponents().add(opAmp("OP_hf", 1e8, 50.0, 100.0, 1e5, 15.0, -15.0,
                "v_in", "v_out", "v_out"));
        model.getCircuitComponents().add(resistor("R_load", 10000.0, "v_out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("opamp_hf_linear.ipes")
                        .circuitModel(model)
                        .stepWidth(5e-7)
                        .simulationDuration(5e-4)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_in", "v_out"))
                        .build());
        assertTrue(res.isSuccess(), "HF linear follower failed: " + res.getErrorMessage());

        float[] vOut = extract(res, "v_out");
        int start = vOut.length / 2;
        double maxOut = -1e9;
        double minOut = 1e9;
        for (int i = start; i < vOut.length; i++) {
            maxOut = Math.max(maxOut, vOut[i]);
            minOut = Math.min(minOut, vOut[i]);
        }
        assertEquals(vPeak, maxOut, 0.02 * vPeak, "20 kHz linear follower positive peak must be unclipped");
        assertEquals(-vPeak, minOut, 0.02 * vPeak, "20 kHz linear follower negative peak must be unclipped");
    }

    @Test
    void saturatedOpAmpRecoversPromptlyWithoutPoleWindup() {
        // Inverting amp (gain -10, fp=100 Hz, Av=1e5, ±10 V rails) driven deeply into clipping by 250 Hz 5 Vpk sine.
        final double freq = 250.0;
        final double dt = 2e-6;
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("U_ov", 5.0, freq, "v_in", "0"));
        model.getCircuitComponents().add(resistor("R_in", 1000.0, "v_in", "v_inv"));
        model.getCircuitComponents().add(resistor("R_f", 10000.0, "v_inv", "v_out"));
        model.getCircuitComponents().add(opAmp("OP_sat", 1e8, 50.0, 100.0, 1e5, 10.0, -10.0,
                "0", "v_inv", "v_out"));
        model.getCircuitComponents().add(resistor("R_load", 10000.0, "v_out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("opamp_anti_windup.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(0.012)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_in", "v_out"))
                        .build());
        assertTrue(res.isSuccess(), "Anti-windup test failed: " + res.getErrorMessage());

        float[] vIn = extract(res, "v_in");
        float[] vOut = extract(res, "v_out");
        int start = vIn.length / 2;
        int inZeroIdx = -1;
        int outZeroIdx = -1;
        for (int i = start + 1; i < vIn.length; i++) {
            if (inZeroIdx < 0 && vIn[i - 1] <= 0.0f && vIn[i] > 0.0f) {
                inZeroIdx = i;
            }
            if (inZeroIdx >= 0 && vOut[i - 1] >= 0.0f && vOut[i] < 0.0f) {
                outZeroIdx = i;
                break;
            }
        }
        assertTrue(inZeroIdx >= 0 && outZeroIdx >= 0, "Expected clean zero crossings in steady state");
        double lagSeconds = (outZeroIdx - inZeroIdx) * dt;
        assertTrue(lagSeconds < 1.5e-4, "Post-pole anti-windup must recover promptly, lag=" + lagSeconds + " s");
    }

    @Test
    void slewRateLimitsStepResponseToExactLinearRamp() {
        // Unity-gain follower with SR = 0.5 V/us (LM741: 5e5 V/s), step from 0 V to 10 V.
        // Output must ramp linearly at 0.5 V/us and reach 10 V in 20 us.
        final double slewRate = 5e5; // V/s
        final double vStep = 10.0;
        final double dt = 2e-7;
        final double duration = 4e-5; // 40 us

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vDc("V_step", vStep, "v_in", "0"));
        CircuitModel.ComponentData op = opAmp("OP_sr", 1e7, 0.05, 0.0, 1e5, 12.0, -12.0,
                "v_in", "v_out", "v_out");
        op.setParameter("param6", slewRate);
        model.getCircuitComponents().add(op);
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "v_out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("opamp_slew_step.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_out"))
                        .build());
        assertTrue(res.isSuccess(), "Slew-rate step test failed: " + res.getErrorMessage());

        float[] vOut = extract(res, "v_out");
        // Verify constant slope during ramp (between 10% and 90% of final value)
        int iLow = -1, iHigh = -1;
        for (int i = 0; i < vOut.length; i++) {
            if (iLow < 0 && vOut[i] >= 1.0f) iLow = i;
            if (iHigh < 0 && vOut[i] >= 9.0f) { iHigh = i; break; }
        }
        assertTrue(iLow >= 0 && iHigh > iLow, "Expected linear slew ramp between 1 V and 9 V");
        double measuredSlope = (vOut[iHigh] - vOut[iLow]) / ((iHigh - iLow) * dt);
        assertEquals(slewRate, measuredSlope, 0.05 * slewRate,
                "Measured slew slope must match configured SR = " + slewRate + " V/s");
        assertEquals(vStep, vOut[vOut.length - 1], 0.05,
                "Follower must settle accurately at step target 10 V");
    }

    @Test
    void slewRateDistortsSineAboveFullPowerBandwidthWhilePassingBelow() {
        // Full-power bandwidth: f_FPB = SR / (2 * pi * V_pk)
        // With SR = 5e5 V/s and V_pk = 10 V => f_FPB ≈ 7.958 kHz.
        // At 1 kHz (<< f_FPB), output follows cleanly (~10 Vpk).
        // At 30 kHz (>> f_FPB), output is triangle-limited to V_tri = SR / (4 * f) ≈ 4.17 Vpk.
        final double slewRate = 5e5;
        final double vPeak = 10.0;

        double peakLow = runFollowerPeak(slewRate, vPeak, 1000.0, 2e-6, 4e-3);
        double peakHigh = runFollowerPeak(slewRate, vPeak, 30000.0, 2e-7, 2e-4);
        double expectedTriPeak = slewRate / (4.0 * 30000.0); // 4.167 V

        assertEquals(vPeak, peakLow, 0.05 * vPeak,
                "Below FPB (1 kHz), sine output must pass at full amplitude");
        assertEquals(expectedTriPeak, peakHigh, 0.12 * expectedTriPeak,
                "Above FPB (30 kHz), slew-limited output must droop to ~SR/(4f)");
    }

    @Test
    void lm741SlewRateWithDominantPoleRecoversCleanlyOnReversal() {
        // Real LM741 preset parameters: fp = 5 Hz, Av = 2e5, SR = 5e5 V/s, ±12 V.
        // Drive unity-gain follower with 15 kHz 10 Vpk sine (well above f_FPB ≈ 7.96 kHz).
        // With cPole clamped to the active slew window, output tracks both rising and falling
        // slopes cleanly without winding up to the ±12 V supply rails.
        final double slewRate = 5e5;
        final double freq = 15_000.0;
        final double dt = 2e-7;
        final double duration = 2e-4; // 3 cycles

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("V_lm", 10.0, freq, "v_in", "0"));
        CircuitModel.ComponentData op = opAmp("OP_lm741", 2e6, 75.0, 5.0, 2e5, 12.0, -12.0,
                "v_in", "v_out", "v_out");
        op.setParameter("param6", slewRate);
        model.getCircuitComponents().add(op);
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "v_out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("opamp_lm741_slew_pole.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_in", "v_out"))
                        .build());
        assertTrue(res.isSuccess(), "LM741 slew+pole test failed: " + res.getErrorMessage());

        float[] vOut = extract(res, "v_out");
        double maxPos = -1e9, maxNeg = 1e9, maxSlope = 0.0;
        for (int i = vOut.length / 3; i < vOut.length; i++) {
            maxPos = Math.max(maxPos, vOut[i]);
            maxNeg = Math.min(maxNeg, vOut[i]);
            if (i > 0) {
                double dvdt = Math.abs(vOut[i] - vOut[i - 1]) / dt;
                maxSlope = Math.max(maxSlope, dvdt);
            }
        }
        double expectedTriPeak = slewRate / (4.0 * freq); // ~8.33 V
        assertTrue(maxSlope <= slewRate * 1.05,
                "LM741 output slope must respect SR limit, got " + maxSlope + " V/s");
        assertTrue(maxPos > 4.0 && maxNeg < -4.0,
                "LM741 must swing symmetrically without pole windup stall: [" + maxNeg + ", " + maxPos + "]");
        assertEquals(expectedTriPeak, maxPos, 0.25 * expectedTriPeak,
                "LM741 peak above FPB must remain near triangle slew limit");
    }

    private static double runFollowerPeak(double slewRate, double vPeak, double freq,
                                          double dt, double duration) {
        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(vSin("V_sin", vPeak, freq, "v_in", "0"));
        CircuitModel.ComponentData op = opAmp("OP_fpb", 1e7, 0.05, 0.0, 1e5, 15.0, -15.0,
                "v_in", "v_out", "v_out");
        op.setParameter("param6", slewRate);
        model.getCircuitComponents().add(op);
        model.getCircuitComponents().add(resistor("R_load", 10_000.0, "v_out", "0"));
        addGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("opamp_fpb.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_out"))
                        .build());
        assertTrue(res.isSuccess(), "FPB run failed: " + res.getErrorMessage());
        float[] vOut = extract(res, "v_out");
        double maxAbs = 0.0;
        for (int i = vOut.length / 2; i < vOut.length; i++) {
            maxAbs = Math.max(maxAbs, Math.abs(vOut[i]));
        }
        return maxAbs;
    }
}
