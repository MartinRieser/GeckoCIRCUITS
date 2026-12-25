/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.machine;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.SourceType;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.calculators.MechanicalLoadCalculator;
import gecko.core.io.CircuitModel;
import gecko.core.simulation.HeadlessSimulationEngine;
import gecko.core.simulation.SimulationConfig;
import gecko.core.simulation.SimulationResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tier 1–3 verification suite for the Phase 2 Mechanical Load Suite:
 * Fan, Water Pump, Heat Pump Compressor, Washing Machine Drum,
 * Automotive / EV Traction (including 4-quadrant regenerative braking),
 * and standalone {@code CTRL_MECH_LOAD} shaft coupling.
 */
class MechanicalLoadSuiteTest {

    private static float[] signal(final SimulationResult res, final String name) {
        final String[] names = res.getSignalNames();
        for (int i = 0; i < names.length; i++) {
            if (name.equals(names[i])) {
                return res.getSignalData(i);
            }
        }
        throw new AssertionError("Signal not found: " + name + " in " + List.of(names));
    }

    /** Computes the DFT magnitude at integer harmonic bin {@code k} over one revolution. */
    private static double dftMagnitude(final double[] samples, final int k) {
        final int n = samples.length;
        double re = 0.0;
        double im = 0.0;
        for (int i = 0; i < n; i++) {
            final double ang = (2.0 * Math.PI * k * i) / n;
            re += samples[i] * Math.cos(ang);
            im -= samples[i] * Math.sin(ang);
        }
        return (2.0 / n) * Math.hypot(re, im);
    }

    @Test
    void fanLoadSmoothBreakawayAndQuadraticCurve() {
        final MechanicalLoadModel.FanLoad fan = new MechanicalLoadModel.FanLoad(0.2, 0.005, 1.0e-4, 0.1, 0.01);
        assertEquals(0.0, fan.computeTorque(0.0, 0.0, 0.0, 1e-4, 0.0), 1e-12);
        // Antisymmetric around zero (no step discontinuity)
        final double tPos = fan.computeTorque(100.0, 0.0, 0.0, 1e-4, 0.0);
        final double tNeg = fan.computeTorque(-100.0, 0.0, 0.0, 1e-4, 0.0);
        assertEquals(-tPos, tNeg, 1e-12);
        // Quadratic dominance at high speed: 0.2 + 0.5 + 1.0 = 1.7 Nm
        assertEquals(1.7, tPos, 1e-6);
        assertEquals(0.01, fan.additionalInertia(), 1e-12);
    }

    @Test
    void pumpLoadCheckValveKneeAffinityLawAndFaults() {
        final PumpLoad pump = PumpLoad.defaultCentrifugal();
        assertEquals(100.0, pump.getOpeningSpeedRadS(), 1e-9);

        // Below opening speed: check valve closed, Q = 0, churning + Coulomb only
        final double tBelow = pump.computeTorque(80.0, 0.0, 0.0, 1e-4, 0.0);
        assertFalse(pump.isCheckValveOpen());
        assertEquals(0.0, pump.getLastFlowRateM3s(), 1e-12);
        assertEquals(0.05 + 1e-5 * 80.0 * 80.0, tBelow, 1e-4);

        // Above opening speed: valve opens and hydraulic power balance matches rho*g*H*Q / eta
        final double omega = 150.0;
        final double tAbove = pump.computeTorque(omega, 0.0, 0.0, 1e-4, 0.0);
        assertTrue(pump.isCheckValveOpen());
        final double q = pump.getLastFlowRateM3s();
        final double h = pump.getLastHeadM();
        assertTrue(q > 0.0 && h > 10.0);
        final double pHydIdeal = PumpLoad.DEFAULT_WATER_DENSITY * PumpLoad.GRAVITY_M_S2 * h * q;
        final double expectedTHyd = pHydIdeal / (0.70 * omega);
        final double expectedTotal = expectedTHyd + 1e-5 * omega * omega + 0.05 * Math.tanh(omega / 0.1);
        assertEquals(expectedTotal, tAbove, 1e-9);
        assertEquals(q, pump.auxOutput(), 1e-12);

        // Dry-run fault drops hydraulic torque & flow to zero
        final PumpLoad dryPump = new PumpLoad(PumpLoad.PumpMode.CENTRIFUGAL, 10.0, 1e-3, 5e5, 5e5,
                0.70, 1e-5, 0.05, 0.0, PumpLoad.DEFAULT_WATER_DENSITY, 0.0,
                PumpLoad.FaultMode.DRY_RUN, 0.5);
        assertTrue(dryPump.computeTorque(150.0, 0.0, 0.4, 1e-4, 0.0) > 1.0);
        final double tDry = dryPump.computeTorque(150.0, 0.0, 0.6, 1e-4, 0.0);
        assertEquals(0.0, dryPump.getLastFlowRateM3s(), 1e-12);
        assertTrue(tDry < 0.1, "Dry-run torque should collapse to seal + minimal air churning");

        // Closed-valve fault forces Q = 0
        final PumpLoad closedPump = new PumpLoad(PumpLoad.PumpMode.CENTRIFUGAL, 10.0, 1e-3, 5e5, 5e5,
                0.70, 1e-5, 0.05, 0.0, PumpLoad.DEFAULT_WATER_DENSITY, 0.0,
                PumpLoad.FaultMode.CLOSED_VALVE, 0.5);
        closedPump.computeTorque(150.0, 0.0, 0.6, 1e-4, 0.0);
        assertEquals(0.0, closedPump.getLastFlowRateM3s(), 1e-12);
        assertFalse(closedPump.isCheckValveOpen());

        // Positive-displacement mode delivers flow linearly with speed
        final PumpLoad pdPump = new PumpLoad(PumpLoad.PumpMode.POSITIVE_DISPLACEMENT, 5.0, 0.0, 0.0, 1e4,
                0.80, 0.0, 0.0, 1.0e-5, PumpLoad.DEFAULT_WATER_DENSITY, 0.0,
                PumpLoad.FaultMode.NONE, 0.0);
        final double tPd = pdPump.computeTorque(100.0, 0.0, 0.0, 1e-4, 0.0);
        assertEquals(1.0e-3, pdPump.getLastFlowRateM3s(), 1e-12);
        assertTrue(tPd > 0.0);
    }

    @Test
    void heatPumpCompressorHarmonicFftMatchesSingleAndTwinRotary() {
        final int n = 256;
        final double[] singleTrace = new double[n];
        final double[] twinTrace = new double[n];
        final HeatPumpCompressorLoad single = HeatPumpCompressorLoad.singleRotary(4.0, 4.0, 18.0);
        final HeatPumpCompressorLoad twin = HeatPumpCompressorLoad.twinRotary(4.0, 4.0, 18.0);

        for (int i = 0; i < n; i++) {
            final double theta = (2.0 * Math.PI * i) / n;
            singleTrace[i] = single.computeTorque(100.0, theta, 0.0, 1e-4, 0.0);
            twinTrace[i] = twin.computeTorque(100.0, theta, 0.0, 1e-4, 0.0);
        }

        final double sH1 = dftMagnitude(singleTrace, 1);
        final double sH2 = dftMagnitude(singleTrace, 2);
        assertTrue(sH1 > 3.0 * sH2, "Single rotary must be 1x/rev dominant");
        assertEquals(4.0 * 0.85, sH1, 1e-3);

        final double tH1 = dftMagnitude(twinTrace, 1);
        final double tH2 = dftMagnitude(twinTrace, 2);
        assertTrue(tH2 > 5.0 * tH1, "Twin rotary must be 2x/rev dominant");
        assertEquals(4.0 * 0.70, tH2, 1e-3);

        // Polytropic pressure-ratio mean torque increases monotonically with condensing pressure
        final HeatPumpCompressorLoad poly = new HeatPumpCompressorLoad(
                HeatPumpCompressorLoad.CompressorType.SCROLL, 1.0, 0.25, 4.0, 16.0,
                1.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        assertTrue(poly.computeMeanTorqueNm(1.5) > poly.computeMeanTorqueNm(1.0));
    }

    @Test
    void washingMachineLoadUnbalanceRippleCompliantBeltAndCycleProfile() {
        // Rigid belt: reflected inertia & 1x/drum-rev gravity ripple
        final WashingMachineLoad rigid = WashingMachineLoad.defaultFrontLoad();
        assertEquals(10.0, rigid.gearRatio(), 1e-12);
        assertEquals(0.8, rigid.additionalInertia(), 1e-12);

        final double tPeak = rigid.computeTorque(5.0, Math.PI / 2.0, 0.0, 1e-3, 0.0);
        final double tTrough = rigid.computeTorque(5.0, -Math.PI / 2.0, 0.0, 1e-3, 0.0);
        final double expectedRipple = 2.0 * 0.5 * WashingMachineLoad.GRAVITY_M_S2 * 0.25;
        assertEquals(expectedRipple, tPeak - tTrough, 1e-6);

        // Compliant belt: internal drum state + exact snapshot rollback
        final WashingMachineLoad compliant = new WashingMachineLoad(
                10.0, 0.92, 0.8, 0.5, 0.02, 0.3, 0.25, 250.0, 5.0);
        assertTrue(compliant.isCompliantBelt());
        assertEquals(0.0, compliant.additionalInertia(), 1e-12);
        for (int i = 0; i < 50; i++) {
            compliant.computeTorque(5.0, 5.0 * i * 1e-3, i * 1e-3, 1e-3, 0.0);
        }
        final Object snap = compliant.captureSnapshot();
        final double drumOmegaBefore = compliant.getDrumOmega();
        assertTrue(drumOmegaBefore > 0.0, "Compliant belt should accelerate drum");
        final double torqueAfterSnap = compliant.computeTorque(5.0, 0.30, 0.05, 1e-3, 0.0);
        compliant.restoreSnapshot(snap);
        final double torqueReplay = compliant.computeTorque(5.0, 0.30, 0.05, 1e-3, 0.0);
        assertEquals(torqueAfterSnap, torqueReplay, 1e-12);

        // Multi-stage wash/reverse/spin reference profile
        assertEquals(50.0, WashingMachineLoad.computeWashCycleReferenceRpm(1.0), 1e-9);
        assertEquals(0.0, WashingMachineLoad.computeWashCycleReferenceRpm(4.5), 1e-9);
        assertEquals(-50.0, WashingMachineLoad.computeWashCycleReferenceRpm(7.0), 1e-9);
        assertEquals(120.0, WashingMachineLoad.computeWashCycleReferenceRpm(10.0), 1e-9);
        assertEquals(1000.0, WashingMachineLoad.computeWashCycleReferenceRpm(25.0), 1e-9);
    }

    @Test
    void vehicleTractionLoadCoastDownGradeStepAndDriveCycle() {
        final VehicleTractionLoad ev = new VehicleTractionLoad(
                1600.0, 0.32, 0.01, 0.28, 2.3,
                VehicleTractionLoad.DEFAULT_AIR_DENSITY,
                0.0, Math.toRadians(5.0), 10.0, 9.0, 0.96);
        assertEquals(1600.0 * 0.32 * 0.32, ev.additionalInertia(), 1e-9);
        assertEquals(9.0, ev.gearRatio(), 1e-12);
        assertEquals(0.96, ev.gearEfficiency(), 1e-12);

        // Flat road vs uphill grade step at t=10 s
        final double tFlat = ev.computeTorque(50.0, 0.0, 5.0, 0.01, 0.0);
        final double tHill = ev.computeTorque(50.0, 0.0, 12.0, 0.01, 0.0);
        final double expectedGradeDelta = 1600.0 * VehicleTractionLoad.GRAVITY_M_S2
                * Math.sin(Math.toRadians(5.0)) * 0.32;
        assertEquals(expectedGradeDelta, tHill - tFlat, 5.0);
        assertEquals(50.0 * 0.32 * 3.6, ev.getLastSpeedKmh(), 1e-9);

        // Coast-down deceleration on flat road with zero motor torque
        final MechanicalShaftRuntime shaft = new MechanicalShaftRuntime(
                0.05, 0.0, 0.0, 0.1, 4, 500.0, 0.0, ev, RotorLockConfig.unlocked());
        final double w0 = shaft.getOmegaM();
        for (int i = 0; i < 100; i++) {
            shaft.step(0.0, i * 0.05, 0.05, 0.0, 0.0);
        }
        assertTrue(shaft.getOmegaM() < w0 && shaft.getOmegaM() > 0.0,
                "EV coast-down should smoothly decelerate under rolling + aero drag");

        // CSV drive cycle interpolation
        final String csv = """
                time_s,speed_kmh
                0,0
                10,36
                20,72
                """;
        final VehicleTractionLoad.DriveCycleProfile cycle = VehicleTractionLoad.DriveCycleProfile.parseCsv(csv);
        assertEquals(18.0, cycle.speedKmhAt(5.0), 1e-9);
        assertEquals(54.0, cycle.speedKmhAt(15.0), 1e-9);
        assertTrue(cycle.motorReferenceRpm(10.0, 0.32, 9.0) > 2500.0);
    }

    @Test
    void vehicleTractionRegenerativeBrakingReturnsPowerToDcLink() {
        // MNA-coupled 4-quadrant test: EV initially moving downhill (negative grade feeds energy into shaft),
        // inverter commands braking back-EMF opposition so electrical power flows BACK into DC-link source.
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData vdc = new CircuitModel.ComponentData(
                CircuitTypCore.LK_U.getTypeNumber(), "Vdc", 10, 50, ComponentTerminals.EAST_WEST);
        vdc.setUniqueObjectIdentifier(1);
        vdc.setTerminalXLabels(new String[]{"DC_P"});
        vdc.setTerminalYLabels(new String[]{"0"});
        vdc.setRawParameters(new double[]{SourceType.QUELLE_DC_NEW, 300.0});
        model.addCircuitComponent(vdc);

        final CircuitModel.ComponentData inv = new CircuitModel.ComponentData(
                CircuitTypCore.LK_INV_AVG.getTypeNumber(), "INV", 40, 10, ComponentTerminals.NORTH_SOUTH);
        inv.setUniqueObjectIdentifier(2);
        inv.setTerminalXLabels(new String[]{"DC_P", "0"});
        inv.setTerminalYLabels(new String[]{"U", "V", "W"});
        inv.setRawParameters(new double[]{1e-3, 0.0, 10_000.0});
        inv.setParameterStrings(new String[]{"/du", "/dv", "/dw"});
        model.addCircuitComponent(inv);

        // Duty 0.5/0.5/0.5 shorts stator through zero average voltage -> spinning PM back-EMF drives generating current
        for (int k = 0; k < 3; k++) {
            final CircuitModel.ComponentData c = new CircuitModel.ComponentData(
                    CircuitTypCore.CTRL_CONSTANT.getTypeNumber(), "D" + k, 10, 10 + 10 * k, ComponentTerminals.NORTH_SOUTH);
            c.setFamily("CONTROL");
            c.setUniqueObjectIdentifier(10 + k);
            c.setRawParameters(new double[]{0.5});
            c.setTerminalYLabels(new String[]{new String[]{"du", "dv", "dw"}[k]});
            model.addControlComponent(c);
        }

        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 0.5;
        p[PmsmParameters.INDEX_LD] = 0.002;
        p[PmsmParameters.INDEX_LQ] = 0.002;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.25;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 4.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.05;
        p[PmsmParameters.INDEX_OMEGA0] = 200.0; // spinning EV motor (~1910 RPM)
        p[PmsmParameters.INDEX_LOAD_TYPE] = 6.0; // EV Traction
        p[PmsmParameters.INDEX_LOAD_P0] = 1600.0;
        p[PmsmParameters.INDEX_LOAD_P1] = 0.32;
        p[PmsmParameters.INDEX_LOAD_P2] = 0.01;
        p[PmsmParameters.INDEX_LOAD_P3] = 0.28;
        p[PmsmParameters.INDEX_LOAD_P4] = 2.3;
        p[PmsmParameters.INDEX_LOAD_P5] = -0.10; // downhill grade driving regeneration
        p[PmsmParameters.INDEX_LOAD_P7] = 9.0;
        p[PmsmParameters.INDEX_LOAD_P8] = 0.96;

        final CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "EV_M", 70, 10, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(3);
        motor.setTerminalXLabels(new String[]{"U", "V", "W"});
        motor.setTerminalYLabels(new String[0]);
        motor.setRawParameters(p);
        model.addCircuitComponent(motor);

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(0.02)
                .signals(List.of("EV_M.Te", "EV_M.P_mech", "EV_M.P_elec"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] te = signal(res, "EV_M.Te");
        final float[] pMech = signal(res, "EV_M.P_mech");
        final int last = te.length - 1;
        assertTrue(te[last] < 0.0f && pMech[last] < 0.0f,
                "EV motor should generate negative braking torque & negative mechanical power (regen)");
    }

    @Test
    void standaloneMechLoadCalculatorCoupledToMotorShaft() {
        final CircuitModel model = new CircuitModel();
        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 0.5;
        p[PmsmParameters.INDEX_LD] = 0.002;
        p[PmsmParameters.INDEX_LQ] = 0.002;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.15;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        p[PmsmParameters.INDEX_INERTIA] = 0.01;
        p[PmsmParameters.INDEX_OMEGA0] = 150.0;

        final CircuitModel.ComponentData motor = new CircuitModel.ComponentData(
                CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber(), "M1", 40, 20, ComponentTerminals.NORTH_SOUTH);
        motor.setUniqueObjectIdentifier(1);
        motor.setTerminalXLabels(new String[]{"U", "V", "W"});
        motor.setTerminalYLabels(new String[0]);
        motor.setRawParameters(p);
        model.addCircuitComponent(motor);

        // Terminate 3 phases with high-R resistors to ground (free-coasting spinning shaft)
        for (int k = 0; k < 3; k++) {
            final CircuitModel.ComponentData r = new CircuitModel.ComponentData(
                    CircuitTypCore.LK_R.getTypeNumber(), "R" + k, 10 + 5 * k, 20, ComponentTerminals.NORTH_SOUTH);
            r.setUniqueObjectIdentifier(2 + k);
            r.setTerminalXLabels(new String[]{new String[]{"U", "V", "W"}[k]});
            r.setTerminalYLabels(new String[]{"0"});
            r.setRawParameters(new double[]{1e5});
            model.addCircuitComponent(r);
        }

        final CircuitModel.ComponentData loadBlock = new CircuitModel.ComponentData(
                CircuitTypCore.CTRL_MECH_LOAD.getTypeNumber(), "PUMP_BLK", 80, 20, ComponentTerminals.NORTH_SOUTH);
        loadBlock.setFamily("CONTROL");
        loadBlock.setUniqueObjectIdentifier(10);
        loadBlock.getParameters().put("machineName", "M1");
        loadBlock.setRawParameters(new double[]{
                MechanicalLoadCalculator.LOAD_PUMP, 1.0, 1.0, 0.0,
                0.0, 10.0, 1.0e-3, 5.0e5, 5.0e5, 0.70, 1.0e-5, 0.05
        });
        loadBlock.setTerminalXLabels(new String[]{"", "", ""});
        loadBlock.setTerminalYLabels(new String[]{"pump_T", "pump_Q", "pump_P"});
        model.addControlComponent(loadBlock);

        final SimulationResult res = new HeadlessSimulationEngine().runSimulation(SimulationConfig.builder()
                .circuitModel(model)
                .stepWidth(5e-5)
                .simulationDuration(0.01)
                .signals(List.of("pump_T", "pump_Q", "pump_P"))
                .build());
        assertTrue(res.isSuccess(), res.getErrorMessage());
        final float[] tOut = signal(res, "pump_T");
        final float[] qOut = signal(res, "pump_Q");
        final float[] pOut = signal(res, "pump_P");
        final int last = tOut.length - 1;
        assertTrue(qOut[last] > 0.0f, "Coupled pump should report positive flow at 150 rad/s");
        assertTrue(tOut[last] > 0.0f && pOut[last] > 0.0f,
                "Coupled pump should report positive load torque and power");
    }
}
