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

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tier 1 analytical verification and Tier 3 passivity checks for the Line
 * Impedance Stabilization Network ({@code LK_LISN}, type 13).
 */
class LisnVerificationTest {

    private static int nextX = 100;

    private static CircuitModel.ComponentData lisn(String name, double preset,
                                                   String lineNode, String eutNode) {
        int x = nextX;
        nextX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_LISN.getTypeNumber(), name, x, 50, ComponentTerminals.WEST_EAST);
        c.setRawParameters(new double[]{preset});
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 12000L);
        c.setTerminalXLabels(new String[]{lineNode});
        c.setTerminalYLabels(new String[]{eutNode});
        return c;
    }

    private static CircuitModel.ComponentData iSin(String name, double amp, double freq,
                                                   String nPos, String nNeg) {
        int x = nextX;
        nextX += 10;
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                CircuitTypCore.LK_I.getTypeNumber(), name, x, 50, ComponentTerminals.WEST_EAST);
        double[] p = new double[25];
        p[0] = SourceType.QUELLE_SIN_NEW;
        p[1] = amp;
        p[2] = freq;
        p[20] = amp;
        c.setRawParameters(p);
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 13000L);
        c.setTerminalXLabels(new String[]{nPos});
        c.setTerminalYLabels(new String[]{nNeg});
        return c;
    }

    private static double analyticalLisnImpedance(double freqHz, double lLine,
                                                  double cMeas, double rMeas) {
        double w = 2.0 * Math.PI * freqHz;
        // Branch 1: j*w*L  -> Y1 = 1 / (j*w*L) = -j / (w*L)
        double y1Im = -1.0 / (w * lLine);
        // Branch 2: R + 1/(j*w*C) -> Y2 = 1 / (R - j/(w*C))
        double z2Im = -1.0 / (w * cMeas);
        double z2MagSq = rMeas * rMeas + z2Im * z2Im;
        double y2Re = rMeas / z2MagSq;
        double y2Im = -z2Im / z2MagSq;
        double yRe = y2Re;
        double yIm = y1Im + y2Im;
        // Tier 3 passivity: Re{Y} >= 0 -> Re{Z} >= 0
        assertTrue(yRe >= 0.0, "LISN admittance real part must be non-negative");
        return 1.0 / Math.hypot(yRe, yIm);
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

    private static double measurePortImpedance(double preset, double freqHz) {
        int stepsPerCycle = 100;
        double period = 1.0 / freqHz;
        double dt = period / stepsPerCycle;
        double duration = 12.0 * period;

        CircuitModel model = new CircuitModel();
        model.getCircuitComponents().add(lisn("LISN1", preset, "0", "eut"));
        model.getCircuitComponents().add(iSin("I_test", 1.0, freqHz, "0", "eut"));
        CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 500, 50,
                ComponentTerminals.NORTH_SOUTH);
        gnd.setTerminalXLabels(new String[]{"0"});
        model.getCircuitComponents().add(gnd);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("lisn_z.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("eut", "LISN1_meas"))
                        .build());
        assertTrue(res.isSuccess(), "LISN impedance run failed: " + res.getErrorMessage());

        float[] eut = extract(res, "eut");
        double maxAbs = 0.0;
        for (int i = (eut.length * 3) / 4; i < eut.length; i++) {
            maxAbs = Math.max(maxAbs, Math.abs(eut[i]));
        }
        return maxAbs;
    }

    @Test
    void cispr16PortImpedanceMatchesAnalyticalCurve() {
        double[] freqs = {10e3, 150e3, 1e6, 10e6};
        for (double f : freqs) {
            double expected = analyticalLisnImpedance(f, 50e-6, 0.1e-6, 50.0);
            double measured = measurePortImpedance(0.0, f);
            assertEquals(expected, measured, 0.03 * expected,
                    "CISPR 16-1-2 |Z_DUT| mismatch at f=" + f + " Hz");
        }
    }

    @Test
    void cispr25PresetUses5uHImpedanceCurve() {
        double[] freqs = {1e6, 10e6};
        for (double f : freqs) {
            double expected = analyticalLisnImpedance(f, 5e-6, 0.1e-6, 50.0);
            double measured = measurePortImpedance(1.0, f);
            assertEquals(expected, measured, 0.03 * expected,
                    "CISPR 25 |Z_DUT| mismatch at f=" + f + " Hz");
        }
    }

    @Test
    void lisnPassesDcMainsWithLowDropAndBlocksDcAtMeasPort() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vDc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U_dc", 10, 10, ComponentTerminals.EAST_WEST);
        vDc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 48.0});
        vDc.setUniqueObjectIdentifier(14001L);
        vDc.setTerminalXLabels(new String[]{"line"});
        vDc.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(vDc);

        model.getCircuitComponents().add(lisn("LISN1", 0.0, "line", "eut"));

        CircuitModel.ComponentData rLoad = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_load", 30, 10, ComponentTerminals.WEST_EAST);
        rLoad.setRawParameters(new double[]{10.0});
        rLoad.setUniqueObjectIdentifier(14002L);
        rLoad.setTerminalXLabels(new String[]{"eut"});
        rLoad.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(rLoad);

        CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 50, 10,
                ComponentTerminals.NORTH_SOUTH);
        gnd.setTerminalXLabels(new String[]{"0"});
        model.getCircuitComponents().add(gnd);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("lisn_dc.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-6)
                        .simulationDuration(1e-3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("eut", "LISN1_meas"))
                        .build());
        assertTrue(res.isSuccess(), "LISN DC run failed: " + res.getErrorMessage());

        float[] eut = extract(res, "eut");
        float[] meas = extract(res, "LISN1_meas");
        assertEquals(48.0, eut[eut.length - 1], 0.25, "LISN must pass DC mains with minimal drop");
        assertEquals(0.0, meas[meas.length - 1], 0.05, "C_meas must block DC at measurement port");
    }

    @Test
    void wireOnlyLisnPassesDcAndExposesMeasPort() {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vDc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U_dc", 4, 10, ComponentTerminals.SOUTH_NORTH);
        vDc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 24.0});
        vDc.setUniqueObjectIdentifier(14101L);
        model.getCircuitComponents().add(vDc);

        CircuitModel.ComponentData lisn = new CircuitModel.ComponentData(
                CircuitTypCore.LK_LISN.getTypeNumber(), "LISN1", 10, 8, ComponentTerminals.WEST_EAST);
        lisn.setRawParameters(new double[]{0.0});
        lisn.setUniqueObjectIdentifier(14102L);
        model.getCircuitComponents().add(lisn);

        CircuitModel.ComponentData rLoad = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_load", 16, 10, ComponentTerminals.NORTH_SOUTH);
        rLoad.setRawParameters(new double[]{12.0});
        rLoad.setUniqueObjectIdentifier(14103L);
        model.getCircuitComponents().add(rLoad);

        CircuitModel.ComponentData gnd = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 4, 14, ComponentTerminals.NORTH_SOUTH);
        gnd.setUniqueObjectIdentifier(14104L);
        model.getCircuitComponents().add(gnd);

        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{4, 8}, {8, 8}}));
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{12, 8}, {16, 8}}));
        model.getConnections().add(new CircuitModel.ConnectionData("LK", new int[][]{{16, 12}, {4, 12}}));

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("lisn_wire_only.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-6)
                        .simulationDuration(1e-3)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("I(R_load)", "LISN1_meas"))
                        .build());
        assertTrue(res.isSuccess(), "Wire-only LISN run failed: " + res.getErrorMessage());

        float[] iLoad = extract(res, "I(R_load)");
        float[] meas = extract(res, "LISN1_meas");
        assertEquals(2.0, Math.abs(iLoad[iLoad.length - 1]), 0.05, "Wire-only LISN must deliver ~2 A to 12 Ohm load");
        assertEquals(0.0, meas[meas.length - 1], 0.05, "C_meas must block DC at measurement port");
    }
}
