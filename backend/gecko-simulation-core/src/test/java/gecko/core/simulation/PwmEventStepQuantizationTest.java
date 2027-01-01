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
package gecko.core.simulation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PwmEventStepQuantizationTest {

    @Test
    void roundingIsUnbiasedAcrossThousandFractionalOffsets() {
        final double fineDt = 1e-7;
        final double qStep = Math.min(1e-10, fineDt * 1e-3); // 1e-10
        final double minFloor = 1e-12;
        final double base = 100.0 * qStep;
        final int samples = 1000;

        double signedErrorSum = 0.0;
        for (int i = 0; i < samples; i++) {
            final double offset = (i + 0.5) / samples;
            final double dist = base + offset * qStep;
            final double quantized = HeadlessSimulationEngine.quantizePeriodicRemainder(dist, minFloor, fineDt);
            signedErrorSum += (quantized - dist);
        }

        final double meanSignedError = signedErrorSum / samples;
        // Unbiased nearest-grid rounding has mean signed error near 0, unlike ceil() which averages +0.5 * qStep
        assertTrue(Math.abs(meanSignedError) < 0.01 * qStep,
                "Expected unbiased mean signed error near 0, got " + meanSignedError + " (qStep=" + qStep + ")");
    }

    @Test
    void preservesExactGridMultiples() {
        final double fineDt = 1e-7;
        final double qStep = Math.min(1e-10, fineDt * 1e-3);
        final double minFloor = 1e-12;

        for (int k = 1; k <= 50; k++) {
            final double exact = k * qStep;
            final double quantized = HeadlessSimulationEngine.quantizePeriodicRemainder(exact, minFloor, fineDt);
            assertEquals(exact, quantized, 1e-24);
        }
    }

    @Test
    void clampsToMinFloorAndHandlesNonPositiveGrid() {
        final double fineDt = 1e-7;
        final double minFloor = 1e-11;

        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(1e-13, minFloor, fineDt), 0.0);
        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(0.0, minFloor, fineDt), 0.0);
        assertEquals(5e-10, HeadlessSimulationEngine.quantizePeriodicRemainder(5e-10, minFloor, 0.0), 0.0);
        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(1e-12, minFloor, 0.0), 0.0);
    }

    @Test
    void runtimeFloorClampsTinyDistancesCleanly() {
        final double fineDt = 1e-6;
        final double minFloor = Math.min(1e-8, fineDt * 0.01); // 1e-8
        final double qStep = Math.min(1e-10, fineDt * 1e-3); // 1e-10

        // Distances below the runtime floor clamp cleanly to minFloor
        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(1e-12, minFloor, fineDt), 0.0);
        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(0.5 * minFloor, minFloor, fineDt), 0.0);
        assertEquals(minFloor, HeadlessSimulationEngine.quantizePeriodicRemainder(minFloor - 0.1 * qStep, minFloor, fineDt), 0.0);

        // Distances above the runtime floor round to the nearest grid multiple within 0.5 * qStep
        final double dist = minFloor + 3.4 * qStep;
        final double quantized = HeadlessSimulationEngine.quantizePeriodicRemainder(dist, minFloor, fineDt);
        assertTrue(quantized >= minFloor);
        assertTrue(Math.abs(quantized - dist) <= 0.5 * qStep + 1e-24,
                "Quantized distance must stay within half grid step of raw distance");
    }
}
