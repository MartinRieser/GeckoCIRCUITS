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

import gecko.core.allg.SolverType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verification tests for Phase 6 tooling and extended realism:
 * multi-format FEM flux-map validation ({@code T6.1}) and 3-node electro-thermal
 * network presets + fault flags ({@code T6.3}).
 */
class Phase6ToolingAndThermalTest {

    @Test
    void femFluxMapValidatesStandardFemmAndAnsysAndCatchesNonMonotonic() {
        // FEMM semicolon-delimited with comments
        final String femmCsv = """
                # FEMM 4.2 export
                Id;Iq;PsiD;PsiQ
                -10;-10;-0.020;-0.040
                -10;10;-0.020;0.040
                10;-10;0.020;-0.040
                10;10;0.020;0.040
                """;
        final FluxSaturationModel.LookupTable2DFluxModel.ValidationReport rFemm =
                FluxSaturationModel.LookupTable2DFluxModel.validateCsv(femmCsv);
        assertTrue(rFemm.valid(), "Valid FEMM CSV must pass: " + rFemm.warnings());
        assertEquals(2, rFemm.idPoints());
        assertEquals(2, rFemm.iqPoints());
        assertTrue(rFemm.monotonicD() && rFemm.monotonicQ());
        assertEquals(0.002, rFemm.minLd(), 1e-6);
        assertEquals(0.004, rFemm.minLq(), 1e-6);

        // ANSYS Maxwell headers with units
        final String ansysCsv = """
                % ANSYS Maxwell export
                Id [A], Iq [A], FluxD [Wb], FluxQ [Wb]
                0, 0, 0.0, 0.0
                0, 50, 0.0, 0.15
                50, 0, 0.08, 0.0
                50, 50, 0.075, 0.14
                """;
        final FluxSaturationModel.LookupTable2DFluxModel.ValidationReport rAnsys =
                FluxSaturationModel.LookupTable2DFluxModel.validateCsv(ansysCsv);
        assertTrue(rAnsys.valid());
        assertEquals(2, rAnsys.idPoints());

        // Non-monotonic d-axis must be flagged invalid
        final String badCsv = """
                id,iq,psi_d,psi_q
                0,0,0.05,0.0
                0,10,0.05,0.04
                10,0,0.01,0.0
                10,10,0.01,0.04
                """;
        final FluxSaturationModel.LookupTable2DFluxModel.ValidationReport rBad =
                FluxSaturationModel.LookupTable2DFluxModel.validateCsv(badCsv);
        assertFalse(rBad.valid(), "Non-monotonic map must fail validation");
        assertFalse(rBad.monotonicD());
        assertTrue(rBad.monotonicQ());

        // Duplicate row must not mask a missing cell (rows.size()==totalCells trap)
        final String duplicateSparse = """
                id,iq,psi_d,psi_q
                0,0,0,0
                0,0,0,0
                0,10,0,0.04
                10,0,0.02,0
                """;
        final FluxSaturationModel.LookupTable2DFluxModel.ValidationReport rDupeSparse =
                FluxSaturationModel.LookupTable2DFluxModel.validateCsv(duplicateSparse);
        assertFalse(rDupeSparse.valid(), "Duplicate row + missing cell must be rejected as sparse");

        // A title beginning with 'Ideal' must not be mistaken for an id header
        final String titledCsv = """
                Ideal PMSM export table
                id,iq,psi_d,psi_q
                0,0,0,0
                0,10,0,0.04
                10,0,0.02,0
                10,10,0.02,0.04
                """;
        final FluxSaturationModel.LookupTable2DFluxModel.ValidationReport rTitled =
                FluxSaturationModel.LookupTable2DFluxModel.validateCsv(titledCsv);
        assertTrue(rTitled.valid(), "Title preamble must be skipped: " + rTitled.warnings());
        assertEquals(2, rTitled.idPoints());
    }

    @Test
    void thermalMonitorHeatsUpTriggersFaultsAndSupportsRollback() {
        final MachineThermalMonitor mon = new MachineThermalMonitor(
                MachineThermalMonitor.PRESET_APPLIANCE_FAN,
                25.0, 25.0, 25.0,
                100.0, // overtemp limit
                80.0,  // demag temp limit
                50.0); // demag current limit (-50 A)
        assertTrue(mon.isEnabled());
        assertFalse(mon.isOvertempFault());
        assertFalse(mon.isDemagFault());

        final MachineThermalMonitor.Snapshot snap = mon.captureSnapshot();
        for (int i = 0; i < 600; i++) {
            mon.step(250.0, 40.0, 80.0, 0.0, 1.0);
        }
        assertTrue(mon.getStatorWindingTempC() > 100.0, "Winding must heat above overtemp limit");
        assertTrue(mon.isOvertempFault(), "Over-temperature fault flag must latch");
        assertTrue(mon.getRotorTempC() > 80.0, "Rotor must heat above demag temp limit");
        assertTrue(mon.isDemagFault(), "Thermal demagnetization fault flag must latch");

        // Rollback restores exact pre-heating state and clears latched faults
        mon.restoreSnapshot(snap);
        assertEquals(25.0, mon.getStatorWindingTempC(), 1e-12);
        assertFalse(mon.isOvertempFault());
        assertFalse(mon.isDemagFault());

        // High negative d-axis current triggers demagnetization fault even when cold
        mon.step(0.0, 0.0, 0.0, -55.0, 0.01);
        assertTrue(mon.isDemagFault(), "Excessive negative id must latch fault_demag");

        // Current-based demag protection must also work when the thermal network preset is disabled
        final MachineThermalMonitor disabled = new MachineThermalMonitor(
                0, 25.0, 25.0, 25.0, 0.0, 0.0, 20.0);
        assertFalse(disabled.isEnabled());
        disabled.step(0.0, 0.0, 0.0, -25.0, 0.01);
        assertTrue(disabled.isDemagFault(),
                "iDemagLimit must still latch fault_demag with preset 0");
    }

    @Test
    void pmsmIntegratesThermalMonitorAndExposesFaultSignals() {
        final double[] p = new double[PmsmParameters.MIN_ARRAY_LENGTH];
        p[PmsmParameters.INDEX_RS] = 1.0;
        p[PmsmParameters.INDEX_LD] = 0.002;
        p[PmsmParameters.INDEX_LQ] = 0.002;
        p[PmsmParameters.INDEX_FLUX_LINKAGE] = 0.1;
        p[PmsmParameters.INDEX_POLE_PAIRS] = 2.0;
        p[PmsmParameters.INDEX_THERMAL_PRESET] = MachineThermalMonitor.PRESET_TEFC_INDUSTRIAL;
        p[PmsmParameters.INDEX_T_AMB] = 40.0;
        p[PmsmParameters.INDEX_T_STATOR] = 40.0;
        p[PmsmParameters.INDEX_T_ROTOR] = 40.0;
        p[PmsmParameters.INDEX_I_DEMAG] = 10.0;

        final PmsmMachineModel m = PmsmParameters.createModel("M1", p, null, false, SolverType.SOLVER_TRZ);
        assertEquals(40.0, m.getSignalValue("T_stator_w"), 1e-6);
        assertEquals(0.0, m.getSignalValue("fault_demag"), 1e-6);
        // Apply large negative d-axis current
        m.commitStep(new double[]{-15.0, 7.5, 7.5}, new double[]{0.0, 0.0, 0.0}, 1e-4, 0.0, 0.0, 0.0);
        assertEquals(1.0, m.getSignalValue("fault_demag"), 1e-6, "PMSM must expose fault_demag signal");
    }
}
