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
 * Rotor lock / mechanical brake configuration shared across all electric machines.
 *
 * <p>Supports open-loop current tuning, initial position detection (IPD/HFI),
 * encoder zero-alignment, and dynamic stall/locked-rotor fault detection tests.</p>
 */
public record RotorLockConfig(
        RotorLockMode mode,
        double lockAngleRad,
        boolean electricalAngle,
        double lockTimeSec,
        double holdingTorqueNm
) {
    /** Operating mode of the mechanical rotor lock / brake. */
    public enum RotorLockMode {
        /** Normal free-rotating shaft. */
        UNLOCKED(0),
        /** Rigidly (or brake-) locked at {@code lockAngleRad} from t = 0. */
        ALWAYS_LOCKED_ANGLE(1),
        /** Locks at the instantaneous shaft angle once {@code t >= lockTimeSec}. */
        LOCK_AT_TIME(2),
        /** Locks at the instantaneous shaft angle while external lock signal &gt; 0.5. */
        EXTERNAL_SIGNAL(3);

        private final int code;

        RotorLockMode(final int code) {
            this.code = code;
        }

        /** Returns the numeric rotor-lock mode code persisted in `.ipes` parameter slots. */
        public int getCode() {
            return code;
        }

        /** Maps a numeric mode code to its {@link RotorLockMode}, defaulting to {@link #UNLOCKED}. */
        public static RotorLockMode fromCode(final int code) {
            return switch (code) {
                case 1 -> ALWAYS_LOCKED_ANGLE;
                case 2 -> LOCK_AT_TIME;
                case 3 -> EXTERNAL_SIGNAL;
                default -> UNLOCKED;
            };
        }
    }

    /** Default unlocked shaft configuration. */
    public static RotorLockConfig unlocked() {
        return new RotorLockConfig(RotorLockMode.UNLOCKED, 0.0, false, 0.0, Double.POSITIVE_INFINITY);
    }

    /** Always-locked configuration at the given angle in electrical or mechanical radians. */
    public static RotorLockConfig lockedAtAngle(final double angleRad, final boolean electricalAngle) {
        return new RotorLockConfig(RotorLockMode.ALWAYS_LOCKED_ANGLE, angleRad, electricalAngle,
                0.0, Double.POSITIVE_INFINITY);
    }

    /** True when the holding torque represents an ideal rigid lock (no slip). */
    public boolean isRigid() {
        return holdingTorqueNm <= 0.0 || !Double.isFinite(holdingTorqueNm);
    }
}
