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

import java.util.List;

/**
 * Canonicalizes legacy {@code .ipes} component type encodings into the modern
 * {@link CircuitTypCore} type numbers used throughout GeckoCIRCUITS.
 *
 * <p>Classic {@code .ipes} files encode control {@code SCOPE} blocks with raw
 * type number {@code 5}, whereas the canonical control scope type is
 * {@link CircuitTypCore#CTRL_SCOPE} ({@code 1003}). Normalizing once at parse
 * time prevents downstream code from duplicating legacy type-number checks.</p>
 */
public final class LegacyIpesNormalizer {

    /** Classic {@code .ipes} type number for {@code CONTROL} {@code SCOPE} blocks. */
    public static final int LEGACY_SCOPE_TYPE = 5;

    private LegacyIpesNormalizer() {
    }

    /**
     * Normalizes legacy component encodings in {@code model} in place.
     * This operation is null-safe and idempotent.
     *
     * @param model parsed circuit model (may be {@code null})
     */
    public static void normalize(final CircuitModel model) {
        if (model == null) {
            return;
        }
        final List<CircuitModel.ComponentData> controlComponents = model.getControlComponents();
        if (controlComponents == null) {
            return;
        }
        final int canonicalScopeType = CircuitTypCore.CTRL_SCOPE.getTypeNumber();
        for (final CircuitModel.ComponentData comp : controlComponents) {
            if (comp != null && comp.getType() == LEGACY_SCOPE_TYPE) {
                comp.setType(canonicalScopeType);
            }
        }
    }
}
