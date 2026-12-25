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
package gecko.core.machine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Automotive / EV traction mechanical load with reflected vehicle inertia,
 * rolling resistance, aerodynamic drag, road-grade step, 4-quadrant regenerative
 * braking efficiency (via {@link #gearEfficiency()}), and optional CSV drive-cycle lookup.
 *
 * <p>Longitudinal resistance force at the tire contact patch:</p>
 * <pre>
 *   F_L = C_rr * m * g * cos(alpha) * tanh(v / v_eps)
 *       + 0.5 * rho_air * C_d * A * v * |v|
 *       + m * g * sin(alpha)
 *   T_wheel = F_L * r_wheel
 * </pre>
 *
 * <p>Reflected wheel inertia returned by {@link #additionalInertia()} is
 * {@code m * r_wheel^2}, which {@link MechanicalShaftRuntime} reflects to the
 * motor shaft as {@code m * r_wheel^2 / G^2}. {@link #auxOutput()} exposes the
 * vehicle linear speed in km/h.</p>
 */
public final class VehicleTractionLoad implements MechanicalLoadModel {

    /** Standard gravitational acceleration [m/s²]. */
    public static final double GRAVITY_M_S2 = 9.80665;
    /** Standard dry air density at sea level, 20 °C [kg/m³]. */
    public static final double DEFAULT_AIR_DENSITY = 1.225;
    /** Smoothing velocity for rolling resistance zero-crossing [m/s]. */
    public static final double DEFAULT_V_EPS = 0.05;
    /** Conversion factor from m/s to km/h. */
    public static final double MS_TO_KMH = 3.6;
    /** Conversion factor from rad/s to RPM. */
    private static final double RAD_S_TO_RPM = 60.0 / (2.0 * Math.PI);

    private final double massKg;
    private final double wheelRadiusM;
    private final double rollingCoeff;
    private final double dragCoeff;
    private final double frontalAreaM2;
    private final double airDensityKgM3;
    private final double baseGradeRad;
    private final double gradeStepRad;
    private final double gradeStepTimeSec;
    private final double finalDriveRatio;
    private final double drivetrainEfficiency;

    private double lastSpeedKmh;
    private double lastForceN;

    /**
     * Creates a longitudinal EV traction load model.
     *
     * @param massKg total vehicle mass including occupants/cargo [kg]
     * @param wheelRadiusM loaded tire rolling radius [m]
     * @param rollingCoeff tire rolling resistance coefficient {@code C_rr}
     * @param dragCoeff aerodynamic drag coefficient {@code C_d}
     * @param frontalAreaM2 vehicle frontal cross-section area [m²]
     * @param airDensityKgM3 ambient air density [kg/m³]
     * @param baseGradeRad initial road slope angle [rad] (positive uphill)
     * @param gradeStepRad road slope angle [rad] applied for {@code t >= gradeStepTimeSec}
     * @param gradeStepTimeSec simulation time [s] at which {@code gradeStepRad} activates (0 = unused)
     * @param finalDriveRatio gearbox reduction ratio {@code G = omega_motor / omega_wheel}
     * @param drivetrainEfficiency one-way gearbox efficiency in {@code (0, 1]}
     */
    public VehicleTractionLoad(final double massKg,
                               final double wheelRadiusM,
                               final double rollingCoeff,
                               final double dragCoeff,
                               final double frontalAreaM2,
                               final double airDensityKgM3,
                               final double baseGradeRad,
                               final double gradeStepRad,
                               final double gradeStepTimeSec,
                               final double finalDriveRatio,
                               final double drivetrainEfficiency) {
        this.massKg = Math.max(1.0, finiteOr(massKg, 1600.0));
        this.wheelRadiusM = Math.max(0.05, finiteOr(wheelRadiusM, 0.32));
        this.rollingCoeff = Math.max(0.0, finiteOr(rollingCoeff, 0.01));
        this.dragCoeff = Math.max(0.0, finiteOr(dragCoeff, 0.28));
        this.frontalAreaM2 = Math.max(0.0, finiteOr(frontalAreaM2, 2.3));
        this.airDensityKgM3 = (Double.isFinite(airDensityKgM3) && airDensityKgM3 > 0.0)
                ? airDensityKgM3 : DEFAULT_AIR_DENSITY;
        this.baseGradeRad = finiteOr(baseGradeRad, 0.0);
        this.gradeStepRad = finiteOr(gradeStepRad, baseGradeRad);
        this.gradeStepTimeSec = Math.max(0.0, finiteOr(gradeStepTimeSec, 0.0));
        this.finalDriveRatio = (Double.isFinite(finalDriveRatio) && finalDriveRatio > 0.0)
                ? finalDriveRatio : 9.0;
        this.drivetrainEfficiency = (Double.isFinite(drivetrainEfficiency)
                && drivetrainEfficiency > 0.0 && drivetrainEfficiency <= 1.0)
                ? drivetrainEfficiency : 0.96;
    }

    /** Creates a compact passenger EV traction preset (1600 kg, G=9.0, eta=0.96). */
    public static VehicleTractionLoad defaultPassengerEv() {
        return new VehicleTractionLoad(1600.0, 0.32, 0.01, 0.28, 2.3,
                DEFAULT_AIR_DENSITY, 0.0, 0.0, 0.0, 9.0, 0.96);
    }

    /**
     * Resolves active road slope angle [rad] at time {@code t}.
     *
     * @param time simulation time [s]
     * @param externalSignal optional external slope override [rad] (non-zero overrides)
     * @return road grade angle [rad]
     */
    public double activeGradeRad(final double time, final double externalSignal) {
        if (Double.isFinite(externalSignal) && externalSignal != 0.0) {
            return externalSignal;
        }
        if (gradeStepTimeSec > 0.0 && time >= gradeStepTimeSec) {
            return gradeStepRad;
        }
        return baseGradeRad;
    }

    @Override
    public double computeTorque(final double omegaWheel, final double thetaWheel,
                                final double time, final double dt,
                                final double externalSignal) {
        final double v = omegaWheel * wheelRadiusM;
        final double alpha = activeGradeRad(time, externalSignal);

        final double fRoll = rollingCoeff * massKg * GRAVITY_M_S2 * Math.cos(alpha) * Math.tanh(v / DEFAULT_V_EPS);
        final double fAero = 0.5 * airDensityKgM3 * dragCoeff * frontalAreaM2 * v * Math.abs(v);
        final double fGrade = massKg * GRAVITY_M_S2 * Math.sin(alpha);
        final double fTotal = fRoll + fAero + fGrade;

        lastSpeedKmh = v * MS_TO_KMH;
        lastForceN = fTotal;
        return fTotal * wheelRadiusM;
    }

    @Override
    public double additionalInertia() {
        return massKg * wheelRadiusM * wheelRadiusM;
    }

    @Override
    public double gearRatio() {
        return finalDriveRatio;
    }

    @Override
    public double gearEfficiency() {
        return drivetrainEfficiency;
    }

    @Override
    public double auxOutput() {
        return lastSpeedKmh;
    }

    /** Latest linear vehicle speed [km/h]. */
    public double getLastSpeedKmh() {
        return lastSpeedKmh;
    }

    /** Latest longitudinal road resistance force [N]. */
    public double getLastForceN() {
        return lastForceN;
    }

    private static double finiteOr(final double v, final double fallback) {
        return Double.isFinite(v) ? v : fallback;
    }

    /**
     * Piecewise-linear CSV drive-cycle reference profile ({@code time_s,speed_kmh}).
     */
    public static final class DriveCycleProfile {

        private final double[] times;
        private final double[] speedsKmh;

        /**
         * Creates a profile from strictly non-decreasing {@code times} and matching {@code speedsKmh}.
         *
         * @param times sample timestamps [s]
         * @param speedsKmh target vehicle speeds [km/h]
         */
        public DriveCycleProfile(final double[] times, final double[] speedsKmh) {
            if (times == null || speedsKmh == null || times.length == 0 || times.length != speedsKmh.length) {
                throw new IllegalArgumentException("DriveCycleProfile requires non-empty equal-length arrays");
            }
            this.times = times.clone();
            this.speedsKmh = speedsKmh.clone();
        }

        /**
         * Parses a two-column CSV string ({@code time_s,speed_kmh}), skipping blank lines and header rows.
         *
         * @param csvText CSV drive cycle content
         * @return parsed {@link DriveCycleProfile}
         */
        public static DriveCycleProfile parseCsv(final String csvText) {
            if (csvText == null || csvText.isBlank()) {
                throw new IllegalArgumentException("Drive cycle CSV must not be blank");
            }
            final List<Double> ts = new ArrayList<>();
            final List<Double> vs = new ArrayList<>();
            for (final String rawLine : csvText.split("\\R")) {
                final String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                final String[] cols = line.split("[,;\\s]+");
                if (cols.length < 2) {
                    continue;
                }
                try {
                    final double tVal = Double.parseDouble(cols[0]);
                    final double vVal = Double.parseDouble(cols[1]);
                    ts.add(tVal);
                    vs.add(vVal);
                } catch (final NumberFormatException ignored) {
                    // Skip header row gracefully.
                }
            }
            final double[] tArr = ts.stream().mapToDouble(Double::doubleValue).toArray();
            final double[] vArr = vs.stream().mapToDouble(Double::doubleValue).toArray();
            return new DriveCycleProfile(tArr, vArr);
        }

        /**
         * Linearly interpolates target vehicle speed [km/h] at time {@code tSec}.
         *
         * @param tSec query timestamp [s]
         * @return interpolated target speed [km/h]
         */
        public double speedKmhAt(final double tSec) {
            if (tSec <= times[0]) {
                return speedsKmh[0];
            }
            final int last = times.length - 1;
            if (tSec >= times[last]) {
                return speedsKmh[last];
            }
            final int idx = Arrays.binarySearch(times, tSec);
            if (idx >= 0) {
                return speedsKmh[idx];
            }
            final int hi = -idx - 1;
            final int lo = hi - 1;
            final double frac = (tSec - times[lo]) / Math.max(1e-12, times[hi] - times[lo]);
            return speedsKmh[lo] + frac * (speedsKmh[hi] - speedsKmh[lo]);
        }

        /**
         * Converts interpolated drive-cycle speed at {@code tSec} to target motor shaft speed [RPM].
         *
         * @param tSec query timestamp [s]
         * @param wheelRadiusM loaded tire radius [m]
         * @param gearRatio final drive ratio {@code G = omega_motor / omega_wheel}
         * @return target motor shaft speed [RPM]
         */
        public double motorReferenceRpm(final double tSec, final double wheelRadiusM, final double gearRatio) {
            final double vMs = speedKmhAt(tSec) / MS_TO_KMH;
            final double omegaWheel = vMs / Math.max(0.05, wheelRadiusM);
            return omegaWheel * gearRatio * RAD_S_TO_RPM;
        }
    }
}
