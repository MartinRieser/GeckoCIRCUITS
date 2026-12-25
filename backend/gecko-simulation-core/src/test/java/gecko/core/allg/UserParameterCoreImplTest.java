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
package gecko.core.allg;

import gecko.core.circuit.TokenMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserParameterCoreImplTest {

    @Test
    void readFromTokenMapUpdatesSupportedTypes() {
        TokenMap tokenMap = new TokenMap(new String[] {
            "doubleParam 12.5",
            "intParam 7",
            "boolParam true",
            "stringParam hello"
        });

        UserParameterCoreImpl<Double> doubleParam = UserParameterCoreImpl.Builder.start("doubleParam", 1.0).build();
        UserParameterCoreImpl<Integer> intParam = UserParameterCoreImpl.Builder.start("intParam", 1).build();
        UserParameterCoreImpl<Boolean> boolParam = UserParameterCoreImpl.Builder.start("boolParam", false).build();
        UserParameterCoreImpl<String> stringParam = UserParameterCoreImpl.Builder.start("stringParam", "init").build();

        doubleParam.readFromTokenMap(tokenMap);
        intParam.readFromTokenMap(tokenMap);
        boolParam.readFromTokenMap(tokenMap);
        stringParam.readFromTokenMap(tokenMap);

        assertEquals(12.5, doubleParam.getValue());
        assertEquals(7, intParam.getValue());
        assertEquals(true, boolParam.getValue());
        assertEquals("hello", stringParam.getValue());
    }

    @Test
    void builderRejectsUnsupportedTypeClass() {
        assertThrows(IllegalArgumentException.class, () ->
                UserParameterCoreImpl.Builder.start("longParam", 1L, Long.class).build());
    }
}
