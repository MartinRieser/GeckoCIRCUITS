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
package gecko.core.io;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for {@link LegacyIpesNormalizer}.
 */
class LegacyIpesNormalizerTest {

    @Test
    void normalizesLegacyControlScopeTypeFiveToCanonical1003() {
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData scope = new CircuitModel.ComponentData(5, "SCOPE.1", 0, 0, 0);
        scope.setFamily("CONTROL");
        model.addControlComponent(scope);

        LegacyIpesNormalizer.normalize(model);

        assertEquals(CircuitTypCore.CTRL_SCOPE.getTypeNumber(), scope.getType());
        assertEquals(1003, scope.getType());
    }

    @Test
    void normalizationIsIdempotent() {
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData scope = new CircuitModel.ComponentData(5, "SCOPE.1", 0, 0, 0);
        scope.setFamily("CONTROL");
        model.addControlComponent(scope);

        LegacyIpesNormalizer.normalize(model);
        LegacyIpesNormalizer.normalize(model);

        assertEquals(1003, scope.getType());
    }

    @Test
    void leavesNonScopeAndNonControlComponentsUntouched() {
        final CircuitModel model = new CircuitModel();
        final CircuitModel.ComponentData ctrlOther = new CircuitModel.ComponentData(1, "VOLT.1", 0, 0, 0);
        ctrlOther.setFamily("CONTROL");
        model.addControlComponent(ctrlOther);

        final CircuitModel.ComponentData ctrlAlreadyCanonical =
                new CircuitModel.ComponentData(1003, "SCOPE.2", 0, 0, 0);
        ctrlAlreadyCanonical.setFamily("CONTROL");
        model.addControlComponent(ctrlAlreadyCanonical);

        final CircuitModel.ComponentData lkType5 = new CircuitModel.ComponentData(5, "SW.1", 0, 0, 0);
        lkType5.setFamily("LK");
        model.addCircuitComponent(lkType5);

        final CircuitModel.ComponentData thType5 = new CircuitModel.ComponentData(5, "TH.1", 0, 0, 0);
        thType5.setFamily("THERM");
        model.addThermalComponent(thType5);

        LegacyIpesNormalizer.normalize(model);

        assertEquals(1, ctrlOther.getType());
        assertEquals(1003, ctrlAlreadyCanonical.getType());
        assertEquals(5, lkType5.getType());
        assertEquals(5, thType5.getType());
    }

    @Test
    void nullModelIsSafe() {
        assertDoesNotThrow(() -> LegacyIpesNormalizer.normalize(null));
    }

    @Test
    void circuitFileParserNormalizesLegacyScopeOnParse() throws Exception {
        final String ipes = String.join("\n",
                "tDURATION 0.01",
                "dt 1e-6",
                "c (0)",
                "<ElementCONTROL>",
                "typ 5",
                "idStringDialog SCOPE.1",
                "x 10",
                "y 20",
                "orientierung 0",
                "<\\ElementCONTROL>"
        );

        final CircuitFileParser parser = new CircuitFileParser();
        final CircuitModel model = parser.parse(new BufferedReader(new StringReader(ipes)), "legacy-scope.ipes");

        assertEquals(1, model.getControlComponents().size());
        assertEquals(CircuitTypCore.CTRL_SCOPE.getTypeNumber(), model.getControlComponents().get(0).getType());
    }
}
