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
package gecko.core.simulation.solver;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZeroCrossingRefinerTest {

    @Test
    void linearRampExactRoot() {
        assertTrue(ZeroCrossingRefiner.hasSignChange(-2.0, 6.0));
        assertEquals(0.25, ZeroCrossingRefiner.linearFraction(-2.0, 6.0), 1e-15);

        final double t = ZeroCrossingRefiner.hermiteCrossingTime(1.0, 5.0, -2.0, 6.0, 2.0, 2.0);
        assertEquals(2.0, t, 1e-12);
    }

    @Test
    void sinusoidalHermiteIsDramaticallyMoreAccurateThanLinear() {
        final double omega = 2.0 * Math.PI * 50.0;
        final double tStar = 0.01; // exact zero of sin(omega * t)
        final double dt = 1.0e-4;
        final double t0 = tStar - 0.37 * dt;
        final double t1 = t0 + dt;

        final double f0 = Math.sin(omega * t0);
        final double f1 = Math.sin(omega * t1);
        final double df0 = omega * Math.cos(omega * t0);
        final double df1 = omega * Math.cos(omega * t1);

        final double tLinear = t0 + ZeroCrossingRefiner.linearFraction(f0, f1) * dt;
        final double tHermite = ZeroCrossingRefiner.hermiteCrossingTime(t0, t1, f0, f1, df0, df1);

        final double linearErr = Math.abs(tLinear - tStar);
        final double hermiteErr = Math.abs(tHermite - tStar);

        assertTrue(hermiteErr < 1e-8 * dt,
                "Expected Hermite error < 1e-8 * dt, got " + hermiteErr + " (dt=" + dt + ")");
        assertTrue(hermiteErr < linearErr * 1e-4,
                "Expected Hermite to beat linear decisively: hermite=" + hermiteErr + ", linear=" + linearErr);
    }

    @Test
    void extremeMagnitudesDoNotOverflowOrUnderflow() {
        assertEquals(0.25, ZeroCrossingRefiner.linearFraction(-1e300, 3e300), 1e-14);
        assertEquals(0.75, ZeroCrossingRefiner.linearFraction(3e-300, -1e-300), 1e-14);
    }

    @Test
    void nanInfAndSameSignGuards() {
        assertFalse(ZeroCrossingRefiner.hasSignChange(Double.NaN, 1.0));
        assertFalse(ZeroCrossingRefiner.hasSignChange(-1.0, Double.POSITIVE_INFINITY));
        assertFalse(ZeroCrossingRefiner.hasSignChange(Double.NEGATIVE_INFINITY, 1.0));
        assertFalse(ZeroCrossingRefiner.hasSignChange(1.0, 2.0));
        assertFalse(ZeroCrossingRefiner.hasSignChange(-1.0, -2.0));
        assertFalse(ZeroCrossingRefiner.hasSignChange(0.0, 1.0));
        assertFalse(ZeroCrossingRefiner.hasSignChange(0.0, 0.0));
        assertTrue(ZeroCrossingRefiner.hasSignChange(-1.0, 0.0));
        assertEquals(1.0, ZeroCrossingRefiner.linearFraction(-1.0, 0.0), 0.0);

        assertTrue(Double.isNaN(ZeroCrossingRefiner.linearFraction(1.0, 2.0)));
        assertTrue(Double.isNaN(ZeroCrossingRefiner.linearFraction(Double.NaN, -1.0)));
        assertTrue(Double.isNaN(ZeroCrossingRefiner.hermiteCrossingTime(0.0, 1.0, 1.0, 2.0, 0.0, 0.0)));
        assertTrue(Double.isNaN(ZeroCrossingRefiner.hermiteCrossingTime(1.0, 1.0, -1.0, 1.0, 1.0, 1.0)));

        // Non-finite derivatives fall back cleanly to linear interpolation
        final double fallback = ZeroCrossingRefiner.hermiteCrossingTime(0.0, 4.0, -1.0, 3.0, Double.NaN, 1.0);
        assertEquals(1.0, fallback, 1e-15);
    }

    @Test
    void refineStepWidthClampsToMinFloorAndDt() {
        final double dt = 1e-6;
        final double minFloor = 1e-8;

        // Very small fraction gets clamped up to minFloor
        assertEquals(minFloor, ZeroCrossingRefiner.refineStepWidth(dt, -1e-6, 1.0, minFloor), 0.0);
        // Landing at zero gives full dt
        assertEquals(dt, ZeroCrossingRefiner.refineStepWidth(dt, -1.0, 0.0, minFloor), 0.0);
        // No sign change returns nominal dt
        assertEquals(dt, ZeroCrossingRefiner.refineStepWidth(dt, 1.0, 2.0, minFloor), 0.0);
        // Normal crossing returns exact fraction * dt
        assertEquals(0.25 * dt, ZeroCrossingRefiner.refineStepWidth(dt, -1.0, 3.0, minFloor), 1e-20);
    }
}
