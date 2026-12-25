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
 * Three-phase stator winding connection topology for AC electric machines.
 */
public enum WindingConnection {
    /** Three-pin wye (star) connection with floating internal neutral node. */
    STAR_FLOATING(0),
    /** Four-pin wye (star) connection with externally accessible neutral terminal. */
    STAR_NEUTRAL(1),
    /** Three-pin delta connection between phase terminals (U-V, V-W, W-U). */
    DELTA(2);

    private final int code;

    WindingConnection(final int code) {
        this.code = code;
    }

    /** Returns the numeric serialization code stored in parameter slots. */
    public int getCode() {
        return code;
    }

    /**
     * Resolves a numeric code to a {@link WindingConnection}, defaulting to
     * {@link #STAR_FLOATING} for legacy or negative sentinel values.
     */
    public static WindingConnection fromCode(final int code) {
        return switch (code) {
            case 1 -> STAR_NEUTRAL;
            case 2 -> DELTA;
            default -> STAR_FLOATING;
        };
    }
}
