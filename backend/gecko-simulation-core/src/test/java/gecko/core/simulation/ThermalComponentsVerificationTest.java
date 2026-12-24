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
 * Tier 1 analytical verification and Tier 3 plausibility checks for thermal
 * elements: {@code TH_AMBIENT} (48), {@code TH_PvCHIP} (41), and {@code TH_MODUL} (42).
 */
class ThermalComponentsVerificationTest {

    private static CircuitModel.ComponentData therm(int type, String name, int x, int y,
                                                    int orient, double[] params,
                                                    String[] xLabels, String[] yLabels) {
        CircuitModel.ComponentData c = new CircuitModel.ComponentData(type, name, x, y, orient);
        c.setFamily("THERM");
        c.setRawParameters(params);
        c.setUniqueObjectIdentifier(Math.abs((long) name.hashCode()) + 5000L);
        c.setTerminalXLabels(xLabels);
        c.setTerminalYLabels(yLabels);
        return c;
    }

    private static float[] extractSignal(SimulationResult result, String name) {
        DataContainerGlobal dc = result.getDataContainer();
        assertNotNull(dc, "DataContainer must not be null");
        for (int row = 0; row < dc.getRowLength(); row++) {
            if (name.equals(dc.getSignalName(row))) {
                int len = dc.getMaximumTimeIndex(row) + 1;
                float[] out = new float[len];
                for (int i = 0; i < len; i++) {
                    float v = dc.getValue(row, i);
                    assertTrue(Float.isFinite(v), "Non-finite value in " + name + " at index " + i);
                    out[i] = v;
                }
                return out;
            }
        }
        fail("Signal not found: " + name);
        return new float[0];
    }

    private static void addThermalGnd(CircuitModel model) {
        CircuitModel.ComponentData gnd = therm(
                CircuitTypCore.TH_GLOBAL_TERMINAL.getTypeNumber(),
                "TH_GND", 30, 30, ComponentTerminals.NORTH_SOUTH,
                new double[0], new String[]{"0"}, new String[0]);
        model.getThermalComponents().add(gnd);
    }

    @Test
    void thAmbientPinsNodeToConfiguredTemperature() {
        double[] temps = {0.0, 25.0, 45.0};
        for (double expectedT : temps) {
            CircuitModel model = new CircuitModel();
            double[] params = expectedT == 0.0
                    ? new double[]{1.0e-9, 0.0, 0.0} // classic TREF zero-reference format
                    : new double[]{SourceType.QUELLE_DC_NEW, expectedT};
            model.getThermalComponents().add(therm(
                    CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb", 10, 10,
                    ComponentTerminals.NORTH_SOUTH, params,
                    new String[]{"T_amb"}, new String[0]));
            model.getThermalComponents().add(therm(
                    CircuitTypCore.TH_RTH.getTypeNumber(), "R_bleed", 16, 10,
                    ComponentTerminals.NORTH_SOUTH, new double[]{1000.0},
                    new String[]{"T_amb"}, new String[]{"0"}));
            addThermalGnd(model);

            SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                    SimulationConfig.builder()
                            .circuitFile("th_ambient.ipes")
                            .circuitModel(model)
                            .stepWidth(1e-4)
                            .simulationDuration(5e-3)
                            .solverType(SolverType.SOLVER_BE)
                            .signals(List.of("T_amb"))
                            .build());
            assertTrue(res.isSuccess(), "TH_AMBIENT run failed: " + res.getErrorMessage());
            float[] tAmb = extractSignal(res, "T_amb");
            assertEquals(expectedT, tAmb[tAmb.length - 1], 1e-4,
                    "TH_AMBIENT must pin node to " + expectedT + " °C");
        }
    }

    @Test
    void thModulStepResponseMatchesExactExponential() {
        final double powerW = 20.0;
        final double rth = 2.0;       // K/W
        final double cth = 0.01;      // J/K  -> tau = 0.02 s
        final double tAmb = 25.0;     // °C
        final double tau = rth * cth;
        final double dt = 1e-4;
        final double duration = 0.12; // 6 * tau

        CircuitModel model = new CircuitModel();
        // Heat flows from thermal ground (0) into Tj via TH_PvCHIP (negative b-contrib in MatrixSolver)
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv1", 4, 10,
                ComponentTerminals.WEST_EAST, new double[]{SourceType.QUELLE_DC_NEW, powerW},
                new String[]{"0"}, new String[]{"Tj"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD1", 10, 10,
                ComponentTerminals.WEST_EAST, new double[]{rth, cth, tAmb},
                new String[]{"Tj"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb1", 16, 10,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_modul_step.ipes")
                        .circuitModel(model)
                        .stepWidth(dt)
                        .simulationDuration(duration)
                        .solverType(SolverType.SOLVER_TRZ)
                        .signals(List.of("Tj", "T_amb"))
                        .build());
        assertTrue(res.isSuccess(), "TH_MODUL step response failed: " + res.getErrorMessage());

        float[] tj = extractSignal(res, "Tj");
        assertTrue(tj.length > 100);

        // Tier 1: Closed-form exponential check at t = tau, 3*tau, and final sample (~6*tau)
        double tSteady = tAmb + powerW * rth; // 65.0 °C
        int idx1Tau = Math.min(tj.length - 1, (int) Math.round(tau / dt));
        int idx3Tau = Math.min(tj.length - 1, (int) Math.round(3.0 * tau / dt));
        double expected1Tau = tAmb + powerW * rth * (1.0 - Math.exp(-1.0));
        double expected3Tau = tAmb + powerW * rth * (1.0 - Math.exp(-3.0));
        double expectedEnd = tAmb + powerW * rth * (1.0 - Math.exp(-duration / tau));

        assertEquals(expected1Tau, tj[idx1Tau], 0.005 * tSteady, "Tj at t = tau");
        assertEquals(expected3Tau, tj[idx3Tau], 0.005 * tSteady, "Tj at t = 3*tau");
        assertEquals(expectedEnd, tj[tj.length - 1], 0.005 * tSteady, "Tj near steady state");

        // Tier 3 plausibility: above ambient and monotonically non-decreasing for constant positive power
        for (int i = 0; i < tj.length; i++) {
            assertTrue(tj[i] >= tAmb - 1e-3, "Tj must remain >= Tamb at index " + i);
            if (i > 0) {
                assertTrue(tj[i] >= tj[i - 1] - 1e-3,
                        "Tj must rise monotonically under constant positive heat input");
            }
        }
    }

    @Test
    void twoThModulsInSeriesSumThermalResistances() {
        final double powerW = 10.0;
        final double tAmb = 30.0;
        final double rth1 = 1.5;
        final double rth2 = 2.5;

        CircuitModel model = new CircuitModel();
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv1", 4, 10,
                ComponentTerminals.WEST_EAST, new double[]{SourceType.QUELLE_DC_NEW, powerW},
                new String[]{"0"}, new String[]{"Tj"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD1", 10, 10,
                ComponentTerminals.WEST_EAST, new double[]{rth1, 2e-3, tAmb},
                new String[]{"Tj"}, new String[]{"Tcase"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD2", 16, 10,
                ComponentTerminals.WEST_EAST, new double[]{rth2, 2e-3, tAmb},
                new String[]{"Tcase"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb1", 22, 10,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_series.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.1)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Tj", "Tcase"))
                        .build());
        assertTrue(res.isSuccess(), "Series TH_MODUL run failed: " + res.getErrorMessage());

        float[] tj = extractSignal(res, "Tj");
        float[] tCase = extractSignal(res, "Tcase");
        double expectedCase = tAmb + powerW * rth2;            // 55.0 °C
        double expectedJunc = tAmb + powerW * (rth1 + rth2);   // 70.0 °C

        assertEquals(expectedCase, tCase[tCase.length - 1], 0.005 * expectedCase, "Tcase steady state");
        assertEquals(expectedJunc, tj[tj.length - 1], 0.005 * expectedJunc, "Tj steady state");
    }

    @Test
    void coupledThPvChipHeatsThermalNetworkFromElectricalLosses() {
        // Electrical: 10 V across 5 Ohm -> 20 W ohmic loss
        // Thermal: TH_PvCHIP coupled to R_load -> TH_MODUL(2 K/W, 2 mJ/K, 25 °C) -> TH_AMBIENT(25 °C)
        final double vDc = 10.0;
        final double rOhm = 5.0;
        final double pExpected = (vDc * vDc) / rOhm; // 20 W
        final double rth = 2.0;
        final double tAmb = 25.0;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U1", 4, 10, ComponentTerminals.EAST_WEST);
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, vDc});
        vSrc.setUniqueObjectIdentifier(1001L);
        vSrc.setTerminalXLabels(new String[]{"V_in"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(vSrc);

        CircuitModel.ComponentData rLoad = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_load", 10, 10, ComponentTerminals.WEST_EAST);
        rLoad.setRawParameters(new double[]{rOhm});
        rLoad.setUniqueObjectIdentifier(1002L);
        rLoad.setTerminalXLabels(new String[]{"V_in"});
        rLoad.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(rLoad);

        // Coupled TH_PvCHIP (empty params -> coupled mode)
        CircuitModel.ComponentData pv = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_R", 4, 24,
                ComponentTerminals.WEST_EAST, new double[0],
                new String[]{"0"}, new String[]{"Tj"});
        pv.setCoupledReferenceID(1002L);
        pv.setParameterStrings(new String[]{"R_load"});
        model.getThermalComponents().add(pv);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_R", 10, 24,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb_R", 16, 24,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_coupled.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.05)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Tj", "V_in"))
                        .build());
        assertTrue(res.isSuccess(), "Coupled TH_PvCHIP run failed: " + res.getErrorMessage());

        float[] tj = extractSignal(res, "Tj");
        double expectedTj = tAmb + pExpected * rth; // 65.0 °C
        assertEquals(expectedTj, tj[tj.length - 1], 0.01 * expectedTj,
                "Coupled TH_PvCHIP must inject live resistor loss into thermal network");
        assertTrue(tj[tj.length - 1] > tAmb, "Tj must rise above ambient");
    }

    @Test
    void classicBuckBoostThermalIpesProducesPlausibleTemperatures() {
        Path path = Paths.get("src/test/resources/ipes/BuckBoost_thermal.ipes");
        File file = path.toFile();
        if (!file.exists()) {
            file = Paths.get("backend/gecko-simulation-core/src/test/resources/ipes/BuckBoost_thermal.ipes").toFile();
        }
        assertTrue(file.exists(), "BuckBoost_thermal.ipes must exist");

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile(file.getAbsolutePath())
                        .stepWidth(1e-6)
                        .simulationDuration(0.005)
                        .signals(List.of("Tj", "TSink", "Tamb", "Tzero"))
                        .build());
        assertTrue(res.isSuccess(), "BuckBoost_thermal.ipes failed: " + res.getErrorMessage());

        float[] tZero = extractSignal(res, "Tzero");
        float[] tAmb = extractSignal(res, "Tamb");
        float[] tSink = extractSignal(res, "TSink");
        float[] tj = extractSignal(res, "Tj");

        assertEquals(0.0, tZero[tZero.length - 1], 1e-3, "TREF.1 must pin /Tzero to 0 °C");
        assertEquals(25.0, tAmb[tAmb.length - 1], 0.5, "Temp.1 must pin /Tamb to 25 °C");
        assertTrue(tSink[tSink.length - 1] >= tAmb[tAmb.length - 1] - 0.5, "TSink must be >= Tamb");
        assertTrue(tj[tj.length - 1] >= tSink[tSink.length - 1] - 0.5, "Tj must be >= TSink");
    }

    @Test
    void wireOnlyCascadedThermalModulesDoNotShortIntermediateNode() {
        // Wire-only thermal chain (zero explicit labels):
        // Pv1 (10 W) -> MOD1 (Rth=1.5, Cth=2m) -> MOD2 (Rth=2.5, Cth=2m) -> Tamb (30 °C)
        final double powerW = 10.0;
        final double tAmb = 30.0;
        final double rth1 = 1.5;
        final double rth2 = 2.5;

        CircuitModel model = new CircuitModel();
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv1", 4, 10,
                ComponentTerminals.WEST_EAST, new double[]{SourceType.QUELLE_DC_NEW, powerW},
                new String[0], new String[0]));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD1", 10, 10,
                ComponentTerminals.WEST_EAST, new double[]{rth1, 2e-3, tAmb},
                new String[0], new String[0]));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD2", 16, 10,
                ComponentTerminals.WEST_EAST, new double[]{rth2, 2e-3, tAmb},
                new String[0], new String[0]));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb1", 20, 10,
                ComponentTerminals.WEST_EAST, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[0], new String[0]));

        // Pv1 out (6,10) -> MOD1 in (8,10)
        model.getConnections().add(new CircuitModel.ConnectionData("THERM", new int[][]{{6, 10}, {8, 10}}));
        // MOD1 out (12,10) -> MOD2 in (14,10)
        model.getConnections().add(new CircuitModel.ConnectionData("THERM", new int[][]{{12, 10}, {14, 10}}));
        // MOD2 out (18,10) -> Tamb1 in (18,10) (coincident)
        // Pv1 in (2,10) -> TH_GND (2,10)
        CircuitModel.ComponentData gnd = therm(
                CircuitTypCore.TH_GLOBAL_TERMINAL.getTypeNumber(), "TH_GND", 2, 12,
                ComponentTerminals.NORTH_SOUTH, new double[0], new String[0], new String[0]);
        model.getThermalComponents().add(gnd);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_wire_cascade.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.1)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("V(MOD1)", "V(MOD2)"))
                        .build());
        assertTrue(res.isSuccess(), "Wire-only cascaded TH_MODUL failed: " + res.getErrorMessage());

        float[] dT1 = extractSignal(res, "V(MOD1)");
        float[] dT2 = extractSignal(res, "V(MOD2)");
        assertEquals(powerW * rth1, Math.abs(dT1[dT1.length - 1]), 0.5,
                "MOD1 temperature drop must be P * Rth1 = 15 K");
        assertEquals(powerW * rth2, Math.abs(dT2[dT2.length - 1]), 0.5,
                "MOD2 temperature drop must be P * Rth2 = 25 K");
    }

    @Test
    void coupledThPvChipUsesViForDiodeStripsSlashAndIgnoresInductor() {
        // Diode without <Verluste>: Vf = 0.8 V, rOn = 0.05 Ohm, driven by 5 A DC current source.
        // True conduction loss = Vf*i + rOn*i^2 = 4.0 + 1.25 = 5.25 W.
        // Buggy dv^2/rOn would compute (1.05^2)/0.05 = 22.05 W!
        final double iDc = 5.0;
        final double uF = 0.8;
        final double rOn = 0.05;
        final double pDiodeExpected = uF * iDc + rOn * iDc * iDc; // 5.25 W
        final double rth = 2.0;
        final double tAmb = 25.0;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData iSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_I.getTypeNumber(), "I1", 4, 10, ComponentTerminals.EAST_WEST);
        iSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, iDc});
        iSrc.setUniqueObjectIdentifier(6101L);
        iSrc.setTerminalXLabels(new String[]{"0"});
        iSrc.setTerminalYLabels(new String[]{"anode"});
        model.getCircuitComponents().add(iSrc);

        CircuitModel.ComponentData d1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_D.getTypeNumber(), "D1", 10, 10, ComponentTerminals.WEST_EAST);
        d1.setRawParameters(new double[]{rOn, uF, rOn, 1e7});
        d1.setUniqueObjectIdentifier(6102L);
        d1.setTerminalXLabels(new String[]{"anode"});
        d1.setTerminalYLabels(new String[]{"ind"});
        model.getCircuitComponents().add(d1);

        CircuitModel.ComponentData l1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_L.getTypeNumber(), "L1", 16, 10, ComponentTerminals.WEST_EAST);
        l1.setRawParameters(new double[]{1e-3, 0.0});
        l1.setUniqueObjectIdentifier(6103L);
        l1.setTerminalXLabels(new String[]{"ind"});
        l1.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(l1);

        CircuitModel.ComponentData gndLk = new CircuitModel.ComponentData(
                CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber(), "GND", 22, 10, ComponentTerminals.NORTH_SOUTH);
        gndLk.setTerminalXLabels(new String[]{"0"});
        model.getCircuitComponents().add(gndLk);

        // Pv_D coupled by name with leading '/' and coupledReferenceID == 0
        CircuitModel.ComponentData pvD = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_D", 4, 24,
                ComponentTerminals.WEST_EAST, new double[]{403.0, 0.0},
                new String[]{"0"}, new String[]{"Tj_D"});
        pvD.setCoupledReferenceID(0L);
        pvD.setParameterStrings(new String[]{"/D1"});
        model.getThermalComponents().add(pvD);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_D", 10, 24,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj_D"}, new String[]{"T_amb"}));

        // Pv_L coupled to inductor L1 (must inject 0 W, keeping Tj_L at ambient)
        CircuitModel.ComponentData pvL = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_L", 4, 32,
                ComponentTerminals.WEST_EAST, new double[]{403.0, 0.0},
                new String[]{"0"}, new String[]{"Tj_L"});
        pvL.setCoupledReferenceID(6103L);
        pvL.setParameterStrings(new String[]{"/L1"});
        model.getThermalComponents().add(pvL);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_L", 10, 32,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj_L"}, new String[]{"T_amb"}));

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb_R", 16, 24,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_diode_inductor.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.06)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Tj_D", "Tj_L"))
                        .build());
        assertTrue(res.isSuccess(), "Diode/inductor coupled TH_PvCHIP failed: " + res.getErrorMessage());

        float[] tjD = extractSignal(res, "Tj_D");
        float[] tjL = extractSignal(res, "Tj_L");
        double expectedTjD = tAmb + pDiodeExpected * rth; // 25 + 10.5 = 35.5 °C
        assertEquals(expectedTjD, tjD[tjD.length - 1], 0.5,
                "Diode-coupled TH_PvCHIP must inject Vf*i + rOn*i^2 (~5.25 W), not dv^2/rOn");
        assertEquals(tAmb, tjL[tjL.length - 1], 0.1,
                "Inductor-coupled TH_PvCHIP must inject 0 W");
    }

    @Test
    void closedLoopResistorThermalFeedbackMatchesExactSelfHeatingEquilibrium() {
        // Closed-form equilibrium:
        //   P(T) = V^2 / (R0 * (1 + alpha * (T - T0)))
        //   T - T0 = Rth * P(T)
        //   => alpha * dT^2 + dT - Rth * V^2 / R0 = 0
        final double vDc = 10.0;
        final double r0 = 5.0;
        final double alpha = 0.005; // 1/K
        final double rth = 2.0;     // K/W
        final double tAmb = 25.0;
        final double p0 = (vDc * vDc) / r0; // 20 W
        final double disc = 1.0 + 4.0 * alpha * rth * p0;
        final double expectedDeltaT = (-1.0 + Math.sqrt(disc)) / (2.0 * alpha);
        final double expectedTj = tAmb + expectedDeltaT;
        final double expectedTjNoFeedback = tAmb + rth * p0; // 65.0 °C

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U1", 4, 10, ComponentTerminals.EAST_WEST);
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, vDc});
        vSrc.setUniqueObjectIdentifier(7101L);
        vSrc.setTerminalXLabels(new String[]{"V_in"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(vSrc);

        CircuitModel.ComponentData rLoad = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_hot", 10, 10, ComponentTerminals.WEST_EAST);
        rLoad.setRawParameters(new double[]{r0});
        rLoad.setUniqueObjectIdentifier(7102L);
        rLoad.setTerminalXLabels(new String[]{"V_in"});
        rLoad.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(rLoad);

        CircuitModel.ComponentData pv = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_hot", 4, 24,
                ComponentTerminals.WEST_EAST, new double[]{403.0, 0.0, alpha, tAmb},
                new String[]{"0"}, new String[]{"Tj"});
        pv.setCoupledReferenceID(7102L);
        pv.setParameterStrings(new String[]{"/R_hot"});
        model.getThermalComponents().add(pv);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_hot", 10, 24,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb_hot", 16, 24,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_closed_loop_r.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.08)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Tj"))
                        .build());
        assertTrue(res.isSuccess(), "Closed-loop resistor thermal run failed: " + res.getErrorMessage());

        float[] tj = extractSignal(res, "Tj");
        double actualTj = tj[tj.length - 1];
        assertTrue(actualTj < expectedTjNoFeedback - 2.0,
                "Positive alpha must reduce equilibrium Tj below uncoupled " + expectedTjNoFeedback + " °C");
        assertEquals(expectedTj, actualTj, 0.2,
                "Closed-loop Tj must match exact quadratic equilibrium");
    }

    @Test
    void closedLoopDiodeThermalFeedbackLowersForwardVoltage() {
        // Constant-current-ish diode loop: Vdc=50 V, R=9.8 Ohm, Vf0=1.0 V, rOn=0.2 Ohm -> I ~ 4.9 A
        // With kT = 0.004 V/K and Rth = 8 K/W, Tj rises ~40 K so Vf drops ~0.16 V -> higher I & lower V_D.
        final double vDc = 50.0;
        final double rSer = 9.8;
        final double vf0 = 1.0;
        final double rOn = 0.2;
        final double kT = 0.004; // V/K
        final double rth = 8.0;  // K/W
        final double tAmb = 25.0;

        CircuitModel modelWithFb = buildDiodeFeedbackModel(vDc, rSer, vf0, rOn, kT, rth, tAmb);
        CircuitModel modelNoFb = buildDiodeFeedbackModel(vDc, rSer, vf0, rOn, 0.0, rth, tAmb);

        SimulationResult resWith = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_closed_loop_d_on.ipes")
                        .circuitModel(modelWithFb)
                        .stepWidth(1e-4)
                        .simulationDuration(0.12)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Vd", "Tj"))
                        .build());
        SimulationResult resNo = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_closed_loop_d_off.ipes")
                        .circuitModel(modelNoFb)
                        .stepWidth(1e-4)
                        .simulationDuration(0.12)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("Vd", "Tj"))
                        .build());
        assertTrue(resWith.isSuccess(), "Diode feedback ON failed: " + resWith.getErrorMessage());
        assertTrue(resNo.isSuccess(), "Diode feedback OFF failed: " + resNo.getErrorMessage());

        float[] vdWith = extractSignal(resWith, "Vd");
        float[] tjWith = extractSignal(resWith, "Tj");
        float[] vdNo = extractSignal(resNo, "Vd");
        float[] tjNo = extractSignal(resNo, "Tj");

        double actualVdWith = vdWith[vdWith.length - 1];
        double actualVdNo = vdNo[vdNo.length - 1];
        double actualTjWith = tjWith[tjWith.length - 1];
        double actualTjNo = tjNo[tjNo.length - 1];

        assertTrue(actualTjWith > tAmb + 20.0, "Diode must heat significantly above ambient");
        assertTrue(actualVdWith < actualVdNo - 0.1,
                "Negative Vf tempco must reduce forward voltage (with=" + actualVdWith + ", without=" + actualVdNo + ")");
        assertTrue(actualTjWith < actualTjNo,
                "Lower Vf at roughly constant current must reduce steady-state diode power and Tj");
    }

    @Test
    void closedLoopMosfetThermalFeedbackRaisesOnResistanceAndLosses() {
        // MOSFET gated ON with rON0 = 0.5 Ohm in series with R_ser = 4.5 Ohm across 25 V.
        // Thermal path: TH_PvCHIP (sparse parameter map ONLY, empty rawParameters) with alpha = 0.01 /K,
        // T0 = 25 °C, Rth = 4 K/W, Cth = 2 mJ/K. Self-heating raises rON(Tj) -> higher Vds and Tj than alpha=0.
        SimulationResult resOn = runMosfetThermalFeedback(0.01);
        SimulationResult resOff = runMosfetThermalFeedback(0.0);
        assertTrue(resOn.isSuccess(), "MOSFET feedback ON failed: " + resOn.getErrorMessage());
        assertTrue(resOff.isSuccess(), "MOSFET feedback OFF failed: " + resOff.getErrorMessage());

        float[] vdsOn = extractSignal(resOn, "v_ds");
        float[] tjOn = extractSignal(resOn, "Tj");
        float[] vdsOff = extractSignal(resOff, "v_ds");
        float[] tjOff = extractSignal(resOff, "Tj");

        double endVdsOn = vdsOn[vdsOn.length - 1];
        double endVdsOff = vdsOff[vdsOff.length - 1];
        double endTjOn = tjOn[tjOn.length - 1];
        double endTjOff = tjOff[tjOff.length - 1];

        // Baseline: I = 25 / 5 = 5 A -> Vds = 2.5 V, P = 12.5 W, Tj = 25 + 50 = 75 °C
        assertEquals(2.5, endVdsOff, 0.05, "Uncoupled MOSFET Vds must match 5 A * 0.5 Ohm");
        assertEquals(75.0, endTjOff, 1.0, "Uncoupled MOSFET Tj must match 25 + 4 * 12.5 = 75 °C");
        assertTrue(endVdsOn > endVdsOff + 0.5,
                "Positive alpha via sparse TH_PvCHIP map must raise MOSFET Vds (on=" + endVdsOn + ", off=" + endVdsOff + ")");
        assertTrue(endTjOn > endTjOff + 5.0,
                "Positive alpha on rON must raise steady-state MOSFET Tj (on=" + endTjOn + ", off=" + endTjOff + ")");
    }

    private static SimulationResult runMosfetThermalFeedback(double alpha) {
        final double vDc = 25.0;
        final double rSer = 4.5;
        final double rOn0 = 0.5;
        final double rth = 4.0;
        final double tAmb = 25.0;

        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U1", 4, 10, ComponentTerminals.EAST_WEST);
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, vDc});
        vSrc.setUniqueObjectIdentifier(7301L);
        vSrc.setTerminalXLabels(new String[]{"v_in"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(vSrc);

        CircuitModel.ComponentData r1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_ser", 10, 10, ComponentTerminals.WEST_EAST);
        r1.setRawParameters(new double[]{rSer});
        r1.setUniqueObjectIdentifier(7302L);
        r1.setTerminalXLabels(new String[]{"v_in"});
        r1.setTerminalYLabels(new String[]{"v_ds"});
        model.getCircuitComponents().add(r1);

        CircuitModel.ComponentData m1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOSFET.getTypeNumber(), "M_hot", 16, 10, ComponentTerminals.WEST_EAST);
        m1.setRawParameters(new double[]{rOn0, 0.0, rOn0, 1e7, 0.0, 0.0, 0.0, 0.0, 1.0});
        m1.setUniqueObjectIdentifier(7303L);
        m1.setTerminalXLabels(new String[]{"v_ds"});
        m1.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(m1);

        // Drive gate permanently HIGH (1.0)
        CircuitModel.ComponentData gConst = new CircuitModel.ComponentData(
                1005, "G_ON", 4, 2, ComponentTerminals.WEST_EAST);
        gConst.setFamily("CONTROL");
        gConst.setRawParameters(new double[]{1.0});
        gConst.setUniqueObjectIdentifier(7304L);
        gConst.setTerminalYLabels(new String[]{"gate_on"});
        model.getControlComponents().add(gConst);

        CircuitModel.ComponentData gate = new CircuitModel.ComponentData(
                1000, "GATE_M", 10, 2, ComponentTerminals.WEST_EAST);
        gate.setFamily("CONTROL");
        gate.setRawParameters(new double[]{0.0});
        gate.setUniqueObjectIdentifier(7305L);
        gate.setTerminalXLabels(new String[]{"gate_on"});
        gate.setCoupledReferenceID(7303L);
        gate.setParameterStrings(new String[]{"/M_hot"});
        model.getControlComponents().add(gate);

        // Sparse parameter map with EMPTY rawParameters (regression test for map-merged param2/param3)
        CircuitModel.ComponentData pv = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_M", 4, 24,
                ComponentTerminals.WEST_EAST, new double[0],
                new String[]{"0"}, new String[]{"Tj"});
        pv.setParameter("param0", 403.0);
        pv.setParameter("param2", alpha);
        pv.setParameter("param3", tAmb);
        pv.setCoupledReferenceID(7303L);
        pv.setParameterStrings(new String[]{"/M_hot"});
        model.getThermalComponents().add(pv);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_M", 10, 24,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb_M", 16, 24,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);

        return new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile("th_closed_loop_mosfet.ipes")
                        .circuitModel(model)
                        .stepWidth(1e-4)
                        .simulationDuration(0.12)
                        .solverType(SolverType.SOLVER_BE)
                        .signals(List.of("v_ds", "Tj"))
                        .build());
    }

    private static CircuitModel buildDiodeFeedbackModel(double vDc, double rSer, double vf0,
                                                        double rOn, double kT, double rth, double tAmb) {
        CircuitModel model = new CircuitModel();
        CircuitModel.ComponentData vSrc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "U1", 4, 10, ComponentTerminals.EAST_WEST);
        vSrc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, vDc});
        vSrc.setUniqueObjectIdentifier(7201L);
        vSrc.setTerminalXLabels(new String[]{"V_in"});
        vSrc.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(vSrc);

        CircuitModel.ComponentData r1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_R.getTypeNumber(), "R_ser", 10, 10, ComponentTerminals.WEST_EAST);
        r1.setRawParameters(new double[]{rSer});
        r1.setUniqueObjectIdentifier(7202L);
        r1.setTerminalXLabels(new String[]{"V_in"});
        r1.setTerminalYLabels(new String[]{"Vd"});
        model.getCircuitComponents().add(r1);

        CircuitModel.ComponentData d1 = new CircuitModel.ComponentData(
                CircuitTypCore.LK_D.getTypeNumber(), "D_hot", 16, 10, ComponentTerminals.WEST_EAST);
        d1.setRawParameters(new double[]{1e7, vf0, rOn, 1e7});
        d1.setUniqueObjectIdentifier(7203L);
        d1.setTerminalXLabels(new String[]{"Vd"});
        d1.setTerminalYLabels(new String[]{"0"});
        model.getCircuitComponents().add(d1);

        CircuitModel.ComponentData pv = therm(
                CircuitTypCore.TH_PvCHIP.getTypeNumber(), "Pv_D", 4, 24,
                ComponentTerminals.WEST_EAST, new double[]{403.0, 0.0, kT, tAmb},
                new String[]{"0"}, new String[]{"Tj"});
        pv.setCoupledReferenceID(7203L);
        pv.setParameterStrings(new String[]{"/D_hot"});
        model.getThermalComponents().add(pv);

        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_MODUL.getTypeNumber(), "MOD_D", 10, 24,
                ComponentTerminals.WEST_EAST, new double[]{rth, 2e-3, tAmb},
                new String[]{"Tj"}, new String[]{"T_amb"}));
        model.getThermalComponents().add(therm(
                CircuitTypCore.TH_AMBIENT.getTypeNumber(), "Tamb_D", 16, 24,
                ComponentTerminals.NORTH_SOUTH, new double[]{SourceType.QUELLE_DC_NEW, tAmb},
                new String[]{"T_amb"}, new String[0]));
        addThermalGnd(model);
        return model;
    }

    @Test
    void classicThreePhaseVsrThermalIpesProducesPlausibleTemperatures() {
        Path path = Paths.get("src/test/resources/ipes/ThreePhase-VSR_10kW_thermal.ipes");
        File file = path.toFile();
        if (!file.exists()) {
            file = Paths.get("backend/gecko-simulation-core/src/test/resources/ipes/ThreePhase-VSR_10kW_thermal.ipes").toFile();
        }
        assertTrue(file.exists(), "ThreePhase-VSR_10kW_thermal.ipes must exist");

        SimulationResult res = new HeadlessSimulationEngine().runSimulation(
                SimulationConfig.builder()
                        .circuitFile(file.getAbsolutePath())
                        .stepWidth(1e-6)
                        .simulationDuration(0.005)
                        .build());
        assertTrue(res.isSuccess(), "ThreePhase-VSR_10kW_thermal.ipes failed: " + res.getErrorMessage());
        DataContainerGlobal dc = res.getDataContainer();
        assertNotNull(dc);
        assertTrue(dc.getRowLength() > 0, "Expected recorded signals for ThreePhase-VSR_10kW_thermal.ipes");
        for (int r = 0; r < dc.getRowLength(); r++) {
            int len = dc.getMaximumTimeIndex(r) + 1;
            for (int i = 0; i < len; i++) {
                float v = dc.getValue(r, i);
                assertTrue(Float.isFinite(v), "Non-finite signal " + dc.getSignalName(r) + " at " + i);
            }
        }
    }
}
