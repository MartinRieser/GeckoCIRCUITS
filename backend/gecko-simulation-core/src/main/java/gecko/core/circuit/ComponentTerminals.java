/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.circuit;

import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.control.ControlCalculatorBuilder;
import gecko.core.io.CircuitModel;

import java.util.ArrayList;
import java.util.List;

/**
 * Terminal geometry of .ipes components in integer grid units.
 *
 * <p>Two-port LK/THERMAL components place their input terminal
 * {@link #TERMINAL_DISTANCE} units against the flow direction and their output
 * terminal {@link #TERMINAL_DISTANCE} units along it, mirroring the classic
 * Swing editor (compare {@code AbstractTwoPortLKreisBlock} and
 * {@code TerminalRelativePosition} in gecko-gui). Single-terminal CONTROL
 * blocks carry their terminal only on the active side: constant and signal
 * source have one output, gate and scope have one input (compare
 * {@code RegelBlock} / {@code ControlTyp} in gecko-gui). Both the legacy
 * CONTROL type numbers (3-6) and the web catalog range
 * ({@link CircuitTypCore#CTRL_SCOPE} etc.) are recognized.</p>
 *
 * <p>The web frontend keeps an equivalent TypeScript implementation in
 * {@code frontend/src/model/geometry.ts}; the two must stay in sync.</p>
 */
public final class ComponentTerminals {

    /** Orientation codes as serialized in .ipes files ({@code ComponentDirection} in gecko-gui). */
    public static final int SOUTH_NORTH = 501;
    /** Orientation code: terminals point west then east ({@code ComponentDirection} in gecko-gui). */
    public static final int WEST_EAST = 502;
    /** Orientation code: terminals point north then south ({@code ComponentDirection} in gecko-gui). */
    public static final int NORTH_SOUTH = 503;
    /** Orientation code: terminals point east then west ({@code ComponentDirection} in gecko-gui). */
    public static final int EAST_WEST = 504;

    /** Distance of a two-port terminal from the component center, in grid units. */
    public static final int TERMINAL_DISTANCE = 2;

    // Legacy CONTROL block types of the classic editor (ControlTyp in gecko-gui)
    /** Classic control block type: voltmeter probe. */
    public static final int CONTROL_VOLTMETER = 1;
    /** Classic control block type: ammeter probe. */
    public static final int CONTROL_AMMETER = 2;
    /** Classic control block type: constant value output. */
    public static final int CONTROL_CONSTANT = 3;
    /** Classic control block type: signal source. */
    public static final int CONTROL_SIGNAL_SOURCE = 4;
    /** Classic control block type: oscilloscope / scope. */
    public static final int CONTROL_SCOPE = 5;
    /** Classic control block type: gate input. */
    public static final int CONTROL_GATE = 6;

    private ComponentTerminals() {
    }

    /**
     * Unit flow vector (pointing from input to output) of an orientation code.
     * Unknown codes default to {@link #NORTH_SOUTH}, like the classic editor.
     */
    public static int[] flowVector(int orientation) {
        return switch (orientation) {
            case EAST_WEST -> new int[]{-1, 0};
            case WEST_EAST -> new int[]{1, 0};
            case SOUTH_NORTH -> new int[]{0, -1};
            default -> new int[]{0, 1}; // NORTH_SOUTH
        };
    }

    /**
     * Flow vector of CONTROL blocks, which orient their terminals differently
     * from LK two-ports: the classic editor maps the block-relative terminal
     * coordinates through {@code TerminalRelativePosition.getPointFromDirection},
     * so e.g. NORTH_SOUTH places the output terminal at {@code (x+2, y)} —
     * horizontal flow, the default drawing direction of control blocks.
     */
    public static int[] controlFlowVector(int orientation) {
        return switch (orientation) {
            case SOUTH_NORTH -> new int[]{-1, 0};
            case WEST_EAST -> new int[]{0, -1};
            case EAST_WEST -> new int[]{0, 1};
            default -> new int[]{1, 0}; // NORTH_SOUTH
        };
    }

    /**
     * All terminals (inputs and outputs) of a component placed at the given
     * position with the given orientation, as {@code {x, y}} grid points.
     * CONTROL blocks use {@link #controlFlowVector}; everything else uses
     * the LK two-port layout.
     */
    public static List<int[]> terminalsOf(CircuitModel.ComponentData comp, int[] position, int orientation) {
        int x = position.length > 0 ? position[0] : 0;
        int y = position.length > 1 ? position[1] : 0;
        int[] dir = isControlFamily(comp) ? controlFlowVector(orientation) : flowVector(orientation);
        int type = comp.getType();

        if (isControlFamily(comp)) {
            // Scopes: one input terminal per input label, spread perpendicular
            // to the flow direction exactly like the editor renders them
            // (2 grid units apart, centered on the component)
            if (type == CONTROL_SCOPE || type == CircuitTypCore.CTRL_SCOPE.getTypeNumber()) {
                return scopeTerminals(comp, x, y, dir);
            }
            int[] layout = ControlCalculatorBuilder.getTerminalLayout(comp);
            if (layout != null) {
                return multiControlTerminals(layout[0], layout[1], x, y, dir);
            }
            // constant, signal source, voltmeter probe, ammeter probe, time source fallback
            if (type == CONTROL_SIGNAL_SOURCE || type == CONTROL_CONSTANT
                    || type == CONTROL_VOLTMETER || type == CONTROL_AMMETER
                    || type == CircuitTypCore.CTRL_SIGNAL.getTypeNumber()
                    || type == CircuitTypCore.CTRL_CONSTANT.getTypeNumber()
                    || type == CircuitTypCore.CTRL_VOLT.getTypeNumber()
                    || type == CircuitTypCore.CTRL_AMP.getTypeNumber()
                    || type == CircuitTypCore.CTRL_TIME.getTypeNumber()
                    || type == CircuitTypCore.CTRL_FROM.getTypeNumber()
                    || type == 58) {
                return List.of(offset(x, y, dir, TERMINAL_DISTANCE));
            }
            if (type == CONTROL_GATE || type == CircuitTypCore.CTRL_GATE.getTypeNumber()
                    || type == CircuitTypCore.CTRL_GOTO.getTypeNumber()) {
                return List.of(offset(x, y, dir, -TERMINAL_DISTANCE));
            }
        }

        if (type == CircuitTypCore.LK_OPV1.getTypeNumber()) {
            return List.of(
                    rotatePinOffset(x, y, orientation, 1, 2),
                    rotatePinOffset(x, y, orientation, -1, 2),
                    rotatePinOffset(x, y, orientation, 0, -2));
        }

        if (type == CircuitTypCore.LK_MOTOR_PMSM.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMA.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMC.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_IMSAT.getTypeNumber()) {
            final int[] pinU = rotatePinOffset(x, y, orientation, -2, 1);
            final int[] pinV = rotatePinOffset(x, y, orientation, -2, 0);
            final int[] pinW = rotatePinOffset(x, y, orientation, -2, -1);
            if (isStarNeutralConnection(comp)) {
                return List.of(pinU, pinV, pinW, rotatePinOffset(x, y, orientation, 2, 0));
            }
            return List.of(pinU, pinV, pinW);
        }

        if (type == CircuitTypCore.LK_MOTOR_SMSALIENT.getTypeNumber()
                || type == CircuitTypCore.LK_MOTOR_SMROUND.getTypeNumber()) {
            final int[] pinU = rotatePinOffset(x, y, orientation, -2, 1);
            final int[] pinV = rotatePinOffset(x, y, orientation, -2, 0);
            final int[] pinW = rotatePinOffset(x, y, orientation, -2, -1);
            final int[] pinFp = rotatePinOffset(x, y, orientation, 2, 1);
            final int[] pinFm = rotatePinOffset(x, y, orientation, 2, -1);
            if (isStarNeutralConnection(comp)) {
                return List.of(pinU, pinV, pinW, pinFp, pinFm, rotatePinOffset(x, y, orientation, 2, 0));
            }
            return List.of(pinU, pinV, pinW, pinFp, pinFm);
        }

        if (type == CircuitTypCore.LK_MOTOR.getTypeNumber()
                && gecko.core.machine.DcMachineParameters.isFourPinSeparate(comp)) {
            return List.of(
                    rotatePinOffset(x, y, orientation, -2, 1),  // A1
                    rotatePinOffset(x, y, orientation, -2, -1), // A2
                    rotatePinOffset(x, y, orientation, 2, 1),   // F+
                    rotatePinOffset(x, y, orientation, 2, -1)); // F-
        }

        if (type == CircuitTypCore.LK_INV_AVG.getTypeNumber()) {
            return List.of(
                    rotatePinOffset(x, y, orientation, -2, 1),  // DC+
                    rotatePinOffset(x, y, orientation, -2, -1), // DC-
                    rotatePinOffset(x, y, orientation, 2, 1),   // U
                    rotatePinOffset(x, y, orientation, 2, 0),   // V
                    rotatePinOffset(x, y, orientation, 2, -1)); // W
        }

        if (type == CircuitTypCore.LK_GLOBAL_TERMINAL.getTypeNumber()
                || type == CircuitTypCore.REL_GLOBAL_TERMINAL.getTypeNumber()
                || type == CircuitTypCore.TH_GLOBAL_TERMINAL.getTypeNumber()
                || type == CircuitTypCore.TH_AMBIENT.getTypeNumber()) {
            return List.of(offset(x, y, dir, -TERMINAL_DISTANCE));
        }

        if (type == CircuitTypCore.TEXTBOX.getTypeNumber()
                || type == CircuitTypCore.LK_M.getTypeNumber()
                || (comp.getFamily() != null && "SPECIAL".equalsIgnoreCase(comp.getFamily()))) {
            return List.of();
        }

        return List.of(offset(x, y, dir, -TERMINAL_DISTANCE), offset(x, y, dir, TERMINAL_DISTANCE));
    }

    private static List<int[]> multiControlTerminals(int inCount, int outCount, int x, int y, int[] dir) {
        int[] perp = {-dir[1], dir[0]};
        List<int[]> terminals = new ArrayList<>(inCount + outCount);
        for (int i = 0; i < inCount; i++) {
            terminals.add(new int[]{
                    x - dir[0] * TERMINAL_DISTANCE + perp[0] * i,
                    y - dir[1] * TERMINAL_DISTANCE + perp[1] * i});
        }
        for (int j = 0; j < outCount; j++) {
            terminals.add(new int[]{
                    x + dir[0] * TERMINAL_DISTANCE + perp[0] * j,
                    y + dir[1] * TERMINAL_DISTANCE + perp[1] * j});
        }
        return terminals;
    }

    public static boolean isControlFamily(CircuitModel.ComponentData comp) {
        return comp.getFamily() != null && "CONTROL".equalsIgnoreCase(comp.getFamily());
    }

    /**
     * Scope input terminals: one per input label (X labels), centered on the
     * component and spread 2 grid units apart along the perpendicular of the
     * flow direction — mirroring the editor's scope pin layout, so wire
     * endpoints land exactly on computed terminals.
     */
    private static List<int[]> scopeTerminals(CircuitModel.ComponentData comp, int x, int y, int[] dir) {
        int count = Math.max(1, comp.getTerminalXLabels().length);
        int[] perp = {-dir[1], dir[0]};
        List<int[]> terminals = new ArrayList<>(count);
        int start = -((count - 1) * 2) / 2;
        for (int i = 0; i < count; i++) {
            int spread = start + i * 2;
            terminals.add(new int[]{
                    x - dir[0] * TERMINAL_DISTANCE + perp[0] * spread,
                    y - dir[1] * TERMINAL_DISTANCE + perp[1] * spread});
        }
        return terminals;
    }

    private static boolean isStarNeutralConnection(final CircuitModel.ComponentData comp) {
        if (comp == null) {
            return false;
        }
        final double[] raw = comp.getRawParameters();
        if (raw != null && raw.length > 19 && Double.isFinite(raw[19])) {
            return Math.round(raw[19]) == 1;
        }
        if (comp.getParameters() != null) {
            final Object val = comp.getParameters().get("param19");
            if (val instanceof Number n && Double.isFinite(n.doubleValue())) {
                return Math.round(n.doubleValue()) == 1;
            }
        }
        return false;
    }

    private static int[] rotatePinOffset(int cx, int cy, int orientation, int posX, int posY) {
        int orient = orientation != 0 ? orientation : NORTH_SOUTH;
        return switch (orient) {
            case EAST_WEST -> new int[]{cx + posY, cy + posX};
            case SOUTH_NORTH -> new int[]{cx - posX, cy + posY};
            case WEST_EAST -> new int[]{cx - posY, cy - posX};
            default -> new int[]{cx + posX, cy - posY}; // NORTH_SOUTH
        };
    }

    private static int[] offset(int x, int y, int[] dir, int distance) {
        return new int[]{x + dir[0] * distance, y + dir[1] * distance};
    }
}
