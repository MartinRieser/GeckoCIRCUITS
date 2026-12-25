/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.control.calculators;

import gecko.core.machine.HeatPumpCompressorLoad;
import gecko.core.machine.MechanicalLoadModel;
import gecko.core.machine.PumpLoad;
import gecko.core.machine.VehicleTractionLoad;
import gecko.core.machine.WashingMachineLoad;

/**
 * Standalone composable mechanical load block ({@code CTRL_MECH_LOAD}, type 1062).
 *
 * <p>Evaluates any Phase 2 {@link MechanicalLoadModel} (Constant, Fan, Water Pump,
 * Heat Pump Compressor, Washing Machine Drum, or EV Traction) from either a
 * name-coupled motor shaft ({@link #setCoupledShaftState(double, double)}) or wired
 * {@code omega_m}/{@code theta_m} inputs, and outputs opposing shaft torque {@code T_load}
 * suitable for driving a motor's {@code extTorqueSignal} input.</p>
 *
 * <p><strong>Inputs (3):</strong> {@code [0]=omega_m [rad/s]}, {@code [1]=theta_m [rad]},
 * {@code [2]=aux_in} (optional modulation: valve opening, pressure scale, unbalance scale, or grade).</p>
 *
 * <p><strong>Outputs (3):</strong> {@code [0]=T_load [N·m]} (reflected to motor shaft),
 * {@code [1]=aux_out} (pump flow [m³/s], vehicle speed [km/h], drum speed [RPM], or pulsation [N·m]),
 * {@code [2]=P_load [W]} ({@code T_load * omega_m}).</p>
 */
public final class MechanicalLoadCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart {

    /** Constant torque load type code. */
    public static final int LOAD_CONSTANT = 0;
    /** Aerodynamic fan / blower load type code. */
    public static final int LOAD_FAN = 1;
    /** Centrifugal or positive-displacement water pump load type code. */
    public static final int LOAD_PUMP = 2;
    /** Heat-pump compressor load type code. */
    public static final int LOAD_COMPRESSOR = 3;
    /** Washing machine drum load type code. */
    public static final int LOAD_WASHING_MACHINE = 4;
    /** Automotive / EV traction load type code. */
    public static final int LOAD_EV_TRACTION = 5;

    private final MechanicalLoadModel loadModel;
    private final double gearRatio;
    private final double gearEfficiency;

    private boolean useCoupledShaft;
    private double coupledOmegaM;
    private double coupledThetaM;

    /**
     * Creates a standalone mechanical load calculator wrapping the supplied {@link MechanicalLoadModel}.
     *
     * @param loadModel mechanical load physics model
     * @param gearRatio explicit gear ratio override ({@code <= 0} inherits from {@code loadModel})
     * @param gearEfficiency explicit efficiency override ({@code <= 0} inherits from {@code loadModel})
     */
    public MechanicalLoadCalculator(final MechanicalLoadModel loadModel,
                                    final double gearRatio,
                                    final double gearEfficiency) {
        super(3, 3);
        this.loadModel = loadModel != null ? loadModel : new MechanicalLoadModel.ConstantTorqueLoad(0.0);
        final double resolvedRatio = (Double.isFinite(gearRatio) && gearRatio > 0.0)
                ? gearRatio : this.loadModel.gearRatio();
        this.gearRatio = (Double.isFinite(resolvedRatio) && resolvedRatio > 0.0) ? resolvedRatio : 1.0;
        final double resolvedEff = (Double.isFinite(gearEfficiency) && gearEfficiency > 0.0 && gearEfficiency <= 1.0)
                ? gearEfficiency : this.loadModel.gearEfficiency();
        this.gearEfficiency = (Double.isFinite(resolvedEff) && resolvedEff > 0.0 && resolvedEff <= 1.0)
                ? resolvedEff : 1.0;
    }

    /**
     * Factory creating a {@link MechanicalLoadCalculator} from raw control-block parameter slots.
     *
     * <p>Slots: {@code [0]=loadType, [1]=gearRatio, [2]=gearEfficiency, [3]=loadInertia, [4..11]=p0..p7}.</p>
     *
     * @param params parameter array (nullable; missing slots use physical defaults)
     * @return configured {@link MechanicalLoadCalculator}
     */
    public static MechanicalLoadCalculator fromParameters(final double[] params) {
        final int type = (int) Math.round(slot(params, 0, LOAD_FAN));
        final double ratio = slot(params, 1, 0.0);
        final double eff = slot(params, 2, 0.0);
        final double inertia = Math.max(0.0, slot(params, 3, 0.0));
        final double p0 = slot(params, 4, 0.0);
        final double p1 = slot(params, 5, 0.0);
        final double p2 = slot(params, 6, 0.0);
        final double p3 = slot(params, 7, 0.0);
        final double p4 = slot(params, 8, 0.0);
        final double p5 = slot(params, 9, 0.0);
        final double p6 = slot(params, 10, 0.0);
        final double p7 = slot(params, 11, 0.0);

        final MechanicalLoadModel model = switch (type) {
            case LOAD_CONSTANT -> new MechanicalLoadModel.ConstantTorqueLoad(p0);
            case LOAD_PUMP -> new PumpLoad(
                    PumpLoad.PumpMode.fromCode((int) Math.round(p0)),
                    p1 > 0.0 ? p1 : 10.0,
                    p2 > 0.0 ? p2 : 1.0e-3,
                    p3 > 0.0 ? p3 : 5.0e5,
                    p4 > 0.0 ? p4 : 5.0e5,
                    p5 > 0.0 ? p5 : 0.70,
                    p6 >= 0.0 ? p6 : 1.0e-5,
                    p7 >= 0.0 ? p7 : 0.05,
                    0.0,
                    PumpLoad.DEFAULT_WATER_DENSITY,
                    inertia,
                    PumpLoad.FaultMode.NONE,
                    0.0);
            case LOAD_COMPRESSOR -> {
                final HeatPumpCompressorLoad.CompressorType ct =
                        HeatPumpCompressorLoad.CompressorType.fromCode((int) Math.round(p0));
                final double tMean = p1 > 0.0 ? p1 : 3.0;
                yield new HeatPumpCompressorLoad(
                        ct, tMean, p4, p2 > 0.0 ? p2 : 4.0, p3 > 0.0 ? p3 : 18.0,
                        HeatPumpCompressorLoad.DEFAULT_POLYTROPIC_GAMMA,
                        p5 > 0.0 ? p5 : tMean * (ct == HeatPumpCompressorLoad.CompressorType.SINGLE_ROTARY ? 0.85 : 0.10),
                        p6 > 0.0 ? p6 : tMean * (ct == HeatPumpCompressorLoad.CompressorType.TWIN_ROTARY ? 0.70 : 0.20),
                        p7 > 0.0 ? p7 : tMean * 0.08,
                        0.0, 0.0, 0.0, 1.0e-3, inertia);
            }
            case LOAD_WASHING_MACHINE -> new WashingMachineLoad(
                    ratio > 0.0 ? ratio : 10.0,
                    eff > 0.0 ? eff : 0.92,
                    inertia > 0.0 ? inertia : 0.8,
                    p0 > 0.0 ? p0 : 1.5,
                    p1 > 0.0 ? p1 : 0.05,
                    p2 >= 0.0 ? p2 : 0.5,
                    p3 > 0.0 ? p3 : 0.25,
                    Math.max(0.0, p4),
                    Math.max(0.0, p5));
            case LOAD_EV_TRACTION -> new VehicleTractionLoad(
                    p0 > 0.0 ? p0 : 1600.0,
                    p1 > 0.0 ? p1 : 0.32,
                    p2 >= 0.0 ? p2 : 0.01,
                    p3 >= 0.0 ? p3 : 0.28,
                    p4 > 0.0 ? p4 : 2.3,
                    VehicleTractionLoad.DEFAULT_AIR_DENSITY,
                    p5, p6, Math.max(0.0, p7),
                    ratio > 0.0 ? ratio : 9.0,
                    eff > 0.0 ? eff : 0.96);
            default -> new MechanicalLoadModel.FanLoad(
                    Math.max(0.0, p0),
                    Math.max(0.0, p1),
                    Math.max(0.0, p2),
                    MechanicalLoadModel.FanLoad.DEFAULT_OMEGA_EPS,
                    inertia);
        };
        return new MechanicalLoadCalculator(model, ratio, eff);
    }

    /**
     * Pushes the shaft angular velocity and angle directly from a name-coupled {@code MachineRuntime}.
     *
     * @param omegaM mechanical shaft speed [rad/s]
     * @param thetaM mechanical shaft angle [rad]
     */
    public void setCoupledShaftState(final double omegaM, final double thetaM) {
        this.useCoupledShaft = true;
        this.coupledOmegaM = omegaM;
        this.coupledThetaM = thetaM;
    }

    /** Returns the underlying {@link MechanicalLoadModel}. */
    public MechanicalLoadModel getLoadModel() {
        return loadModel;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        _outputSignal[0][0] = 0.0;
        _outputSignal[1][0] = 0.0;
        _outputSignal[2][0] = 0.0;
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        final double omegaM = useCoupledShaft ? coupledOmegaM : inputOrDefault(0, 0.0);
        final double thetaM = useCoupledShaft ? coupledThetaM : inputOrDefault(1, 0.0);
        final double auxIn = inputOrDefault(2, 0.0);

        final double omegaLoad = omegaM / gearRatio;
        final double thetaLoad = thetaM / gearRatio;
        final double tLoad = loadModel.computeTorque(omegaLoad, thetaLoad, getSimulationTime(), deltaT, auxIn);
        final double tShaft = (tLoad * omegaM >= 0.0)
                ? (tLoad / (gearRatio * gearEfficiency))
                : (tLoad * gearEfficiency / gearRatio);

        _outputSignal[0][0] = tShaft;
        _outputSignal[1][0] = loadModel.auxOutput();
        _outputSignal[2][0] = tShaft * omegaM;
    }

    private double inputOrDefault(final int idx, final double def) {
        if (idx >= _inputSignal.length || _inputSignal[idx] == null || _inputSignal[idx].length == 0) {
            return def;
        }
        final double v = _inputSignal[idx][0];
        return Double.isFinite(v) ? v : def;
    }

    private static double slot(final double[] params, final int idx, final double def) {
        if (params == null || idx >= params.length || !Double.isFinite(params[idx])) {
            return def;
        }
        return params[idx];
    }
}
