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

/**
 * Three-node lumped RC electro-thermal network and fault monitor for electric machines.
 *
 * <p>Nodes represent:</p>
 * <ol>
 *   <li>Stator winding ({@code T_sw}): heated by stator copper loss {@code P_cu,s}</li>
 *   <li>Stator core ({@code T_sc}): heated by iron/core loss {@code P_fe}</li>
 *   <li>Rotor magnets/cage ({@code T_r}): heated by rotor loss {@code P_cu,r}</li>
 * </ol>
 * <p>Stepped using unconditionally stable backward-Euler integration with exact
 * rollback snapshot support. Tracks latched {@code fault_overtemp} and
 * {@code fault_demag} flags (thermal or high negative {@code i_d}).</p>
 */
public final class MachineThermalMonitor {

    public static final int PRESET_DISABLED = 0;
    public static final int PRESET_TEFC_INDUSTRIAL = 1;
    public static final int PRESET_EV_WATER_COOLED = 2;
    public static final int PRESET_APPLIANCE_FAN = 3;

    /** Immutable lumped RC thermal network parameters and protection limits. */
    public record ThermalPreset(
            double cSw, double cSc, double cR,
            double rSwSc, double rSwAmb, double rScAmb, double rRSc, double rRAmb,
            double defaultOvertempC, double defaultDemagC
    ) {
        /** Returns the {@link ThermalPreset} matching the given numeric code, or {@link #DISABLED}. */
        public static ThermalPreset forCode(final int code) {
            return switch (code) {
                case PRESET_TEFC_INDUSTRIAL -> new ThermalPreset(
                        1200.0, 2800.0, 900.0,
                        0.18, 0.55, 0.30, 0.45, 0.90,
                        155.0, 120.0);
                case PRESET_EV_WATER_COOLED -> new ThermalPreset(
                        1800.0, 4200.0, 1500.0,
                        0.06, 0.14, 0.08, 0.25, 0.65,
                        180.0, 150.0);
                case PRESET_APPLIANCE_FAN -> new ThermalPreset(
                        350.0, 800.0, 260.0,
                        0.30, 0.85, 0.50, 0.70, 1.40,
                        130.0, 100.0);
                default -> null;
            };
        }
    }

    /** Immutable rollback snapshot for adaptive timestep rejection. */
    public record Snapshot(
            double tSw,
            double tSc,
            double tR,
            boolean faultOvertemp,
            boolean faultDemag
    ) {
    }

    private final boolean enabled;
    private final ThermalPreset preset;
    private final double tAmb;
    private final double tOvertempLimit;
    private final double tDemagLimit;
    private final double iDemagLimit;

    private double tSw;
    private double tSc;
    private double tR;
    private boolean faultOvertemp;
    private boolean faultDemag;

    /**
     * Constructs a thermal monitor.
     *
     * @param presetCode {@code 0}=disabled, {@code 1}=TEFC Industrial, {@code 2}=EV Water-Cooled, {@code 3}=Appliance Fan
     * @param tAmb ambient temperature [degC]
     * @param initialStatorC initial stator winding temperature [degC]
     * @param initialRotorC initial rotor temperature [degC]
     * @param tOvertempOverride winding/rotor over-temperature threshold [degC] ({@code <= 0} uses preset default)
     * @param tDemagOverride magnet demagnetization temperature threshold [degC] ({@code <= 0} uses preset default)
     * @param iDemagLimit negative d-axis current demagnetization knee [A] ({@code <= 0} disables current check)
     */
    public MachineThermalMonitor(final int presetCode,
                                 final double tAmb,
                                 final double initialStatorC,
                                 final double initialRotorC,
                                 final double tOvertempOverride,
                                 final double tDemagOverride,
                                 final double iDemagLimit) {
        this.preset = ThermalPreset.forCode(presetCode);
        this.enabled = this.preset != null;
        this.tAmb = Double.isFinite(tAmb) ? tAmb : 25.0;
        this.tSw = Double.isFinite(initialStatorC) ? initialStatorC : this.tAmb;
        this.tSc = 0.5 * (this.tSw + this.tAmb);
        this.tR = Double.isFinite(initialRotorC) ? initialRotorC : this.tAmb;
        this.tOvertempLimit = (Double.isFinite(tOvertempOverride) && tOvertempOverride > 0.0)
                ? tOvertempOverride
                : (this.enabled ? this.preset.defaultOvertempC() : Double.POSITIVE_INFINITY);
        this.tDemagLimit = (Double.isFinite(tDemagOverride) && tDemagOverride > 0.0)
                ? tDemagOverride
                : (this.enabled ? this.preset.defaultDemagC() : Double.POSITIVE_INFINITY);
        this.iDemagLimit = (Double.isFinite(iDemagLimit) && iDemagLimit > 0.0)
                ? iDemagLimit : 0.0;
    }

    /** Returns true when a dynamic 3-node thermal preset is active. */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Advances the 3-node RC thermal network by {@code dt} seconds using backward Euler.
     *
     * @param pCuStator stator copper loss [W]
     * @param pFe stator core iron loss [W]
     * @param pRotor rotor copper/stray loss [W]
     * @param idCurrent instantaneous d-axis current [A] for demagnetization monitoring
     * @param dt timestep [s]
     */
    public void step(final double pCuStator,
                     final double pFe,
                     final double pRotor,
                     final double idCurrent,
                     final double dt) {
        if (dt <= 0.0) {
            return;
        }
        // Current-based demagnetization protection is independent of the optional
        // 3-node thermal network preset.
        if (iDemagLimit > 0.0 && idCurrent <= -iDemagLimit) {
            faultDemag = true;
        }
        if (!enabled) {
            if (tSw >= tOvertempLimit || tR >= tOvertempLimit) {
                faultOvertemp = true;
            }
            if (tR >= tDemagLimit) {
                faultDemag = true;
            }
            return;
        }
        final double gSwSc = 1.0 / preset.rSwSc();
        final double gSwAmb = 1.0 / preset.rSwAmb();
        final double gScAmb = 1.0 / preset.rScAmb();
        final double gRSc = 1.0 / preset.rRSc();
        final double gRAmb = 1.0 / preset.rRAmb();

        // 3x3 backward-Euler matrix A * T_next = b (symmetric positive definite)
        final double a00 = preset.cSw() / dt + gSwSc + gSwAmb;
        final double a01 = -gSwSc;
        final double a11 = preset.cSc() / dt + gSwSc + gRSc + gScAmb;
        final double a12 = -gRSc;
        final double a22 = preset.cR() / dt + gRSc + gRAmb;

        final double b0 = (preset.cSw() / dt) * tSw + gSwAmb * tAmb + Math.max(0.0, pCuStator);
        final double b1 = (preset.cSc() / dt) * tSc + gScAmb * tAmb + Math.max(0.0, pFe);
        final double b2 = (preset.cR() / dt) * tR + gRAmb * tAmb + Math.max(0.0, pRotor);

        // Analytic tridiagonal Thomas solve
        final double m1 = a01 / a00;
        final double d1 = a11 - m1 * a01;
        final double y1 = b1 - m1 * b0;

        final double m2 = a12 / d1;
        final double d2 = a22 - m2 * a12;
        final double y2 = b2 - m2 * y1;

        tR = y2 / d2;
        tSc = (y1 - a12 * tR) / d1;
        tSw = (b0 - a01 * tSc) / a00;

        if (tSw >= tOvertempLimit || tR >= tOvertempLimit) {
            faultOvertemp = true;
        }
        if (tR >= tDemagLimit || (iDemagLimit > 0.0 && idCurrent <= -iDemagLimit)) {
            faultDemag = true;
        }
    }

    /** Returns the stator winding node temperature [degC]. */
    public double getStatorWindingTempC() {
        return tSw;
    }

    /** Returns the stator core/yoke node temperature [degC]. */
    public double getStatorCoreTempC() {
        return tSc;
    }

    /** Returns the estimated rotor/magnet node temperature [degC]. */
    public double getRotorTempC() {
        return tR;
    }

    /** Returns {@code true} if the latched over-temperature fault flag is active. */
    public boolean isOvertempFault() {
        return faultOvertemp;
    }

    /** Returns {@code true} if the latched magnet demagnetization fault flag is active. */
    public boolean isDemagFault() {
        return faultDemag;
    }

    /** Captures an immutable snapshot of node temperatures and fault flags for rollback. */
    public Snapshot captureSnapshot() {
        return new Snapshot(tSw, tSc, tR, faultOvertemp, faultDemag);
    }

    /** Restores node temperatures and fault flags from a previously captured {@link Snapshot}. */
    public void restoreSnapshot(final Snapshot s) {
        if (s == null) {
            return;
        }
        tSw = s.tSw;
        tSc = s.tSc;
        tR = s.tR;
        faultOvertemp = s.faultOvertemp;
        faultDemag = s.faultDemag;
    }
}
