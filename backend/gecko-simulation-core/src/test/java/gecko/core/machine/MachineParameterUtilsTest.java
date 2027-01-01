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

/**
 * Unit tests for {@link MachineParameterUtils#residualFluxDerivative}.
 */
class MachineParameterUtilsTest {

    @Test
    void residualFluxDerivativeHandlesAllSolvers() {
        final double dt = 1e-4;
        final double psiNow = 3.0;
        final double psiPrev = 1.0;
        final double psiPrev2 = 0.0;
        final double prevEmf = 5000.0;

        final double expectedBe = (psiNow - psiPrev) / dt;
        final double expectedTrz = 2.0 * (psiNow - psiPrev) / dt - prevEmf;
        final double expectedBdf2 = (1.5 * psiNow - 2.0 * psiPrev + 0.5 * psiPrev2) / dt;

        // First step (hasPrevPrev == false) always falls back to backward Euler
        assertEquals(expectedBe,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_BE, false), 1e-9);
        assertEquals(expectedBe,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_TRZ, false), 1e-9);
        assertEquals(expectedBe,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_GS, false), 1e-9);
        assertEquals(expectedBe,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_TRBDF2, false), 1e-9);

        // Subsequent steps (hasPrevPrev == true) use the solver's stencil
        assertEquals(expectedBe,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_BE, true), 1e-9);
        assertEquals(expectedTrz,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_TRZ, true), 1e-9);
        assertEquals(expectedBdf2,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_GS, true), 1e-9);
        assertEquals(expectedBdf2,
                MachineParameterUtils.residualFluxDerivative(
                        psiNow, psiPrev, psiPrev2, prevEmf, dt, SolverType.SOLVER_TRBDF2, true), 1e-9);
    }
}
