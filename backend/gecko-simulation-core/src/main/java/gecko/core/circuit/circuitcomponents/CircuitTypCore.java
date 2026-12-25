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
package gecko.core.circuit.circuitcomponents;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Core circuit component types for headless simulation.
 *
 * This enum provides a GUI-free version of CircuitTyp, containing only the
 * component type identifiers and their integer values. Unlike the full
 * CircuitTyp enum in the main project, this version has no dependencies on
 * GUI-related TYPE_INFO objects.
 *
 * The integer values match those used in CircuitTyp for compatibility when
 * loading circuit files and communicating between core and GUI modules.
 *
 * Component categories:
 * - Electrical: LK_R, LK_L, LK_C, LK_U, LK_I (passive/sources)
 * - Semiconductor: LK_D, LK_S, LK_THYR, LK_IGBT, LK_MOSFET, LK_BJT (switches)
 * - Magnetic: LK_M, LK_LKOP2, REL_* (inductors/reluctance)
 * - Motors: LK_MOTOR_* (DC, PMSM, IM, SM variants)
 * - Thermal: TH_* (thermal simulation components)
 * - Special: LK_TERMINAL, LK_GLOBAL_TERMINAL (subcircuit terminals)
 *
 * @author GeckoCIRCUITS Team
 */
public enum CircuitTypCore {

    // Basic electrical components
    LK_R(1),           // Resistor
    LK_L(2),           // Inductor (without coupling)
    LK_C(3),           // Capacitor
    LK_U(4),           // Voltage source
    LK_I(5),           // Current source

    // Semiconductor switches
    LK_D(6),           // Diode
    LK_S(7),           // Ideal switch
    LK_THYR(8),        // Thyristor (SCR)
    LK_M(9),           // Mutual inductance
    LK_IGBT(10),       // IGBT
    LK_LKOP2(12),      // Inductor (coupable, matrix extension for stability)
    LK_LISN(13),       // LISN (Line Impedance Stabilization Network)

    // Motor components
    LK_MOTOR(14),      // DC Motor
    LK_MOTOR_PMSM(15), // Permanent Magnet Synchronous Motor
    LK_MOTOR_SMSALIENT(16), // Synchronous Motor (salient pole)
    LK_MOTOR_SMROUND(17),   // Synchronous Motor (round rotor)
    LK_MOTOR_IMA(18),  // Induction Motor (cage type A)
    LK_MOTOR_IMC(20),  // Induction Motor (generic)
    LK_MOTOR_IMSAT(21),// Induction Motor (with saturation)

    // Operational amplifier
    LK_OPV1(22),       // Operational Amplifier

    // Transformer
    LK_TRANS(23),      // Ideal Transformer

    // Reluctance network components
    REL_RELUCTANCE(24),    // Reluctance
    REL_INDUCTOR(25),      // Reluctance network inductor
    REL_MMF(26),           // Magnetomotive force source

    // MOSFET and terminals
    LK_MOSFET(28),     // MOSFET
    LK_TERMINAL(29),   // Subcircuit terminal
    REL_TERMINAL(30),  // Reluctance terminal
    LK_GLOBAL_TERMINAL(31),    // Global terminal
    REL_GLOBAL_TERMINAL(32),   // Reluctance global terminal

    // BJT
    LK_BJT(33),        // Bipolar Junction Transistor

    // Thermal components
    TH_PvCHIP(41),     // Thermal: Pv chip (power loss)
    TH_MODUL(42),      // Thermal: Module
    TH_FLOW(44),       // Thermal: Heat flow (current source)
    TH_TEMP(45),       // Thermal: Temperature (voltage source)
    TH_RTH(46),        // Thermal: Thermal resistance
    TH_CTH(47),        // Thermal: Thermal capacitance
    TH_AMBIENT(48),    // Thermal: Ambient temperature
    TH_TERMINAL(49),   // Thermal: Terminal
    TH_GLOBAL_TERMINAL(50),  // Thermal: Global terminal

    // Additional motor types
    LK_MOTOR_PERM(51), // Permanent magnet motor

    // Non-linear reluctance
    NONLIN_REL(52),    // Non-linear reluctance

    // Average-value 3-phase inverter
    LK_INV_AVG(54),    // Average-value 3-phase voltage-source inverter

    // Control-domain blocks — IDs in 1000+ range to avoid collision with LK/THERM
    CTRL_GATE(1000),       // Gate driver
    CTRL_VOLT(1001),       // Voltage measurement
    CTRL_AMP(1002),        // Current measurement
    CTRL_SCOPE(1003),      // Oscilloscope / scope display
    CTRL_SIGNAL(1004),     // Signal source (sine, step, ramp, etc.)
    CTRL_CONSTANT(1005),   // Constant value output
    CTRL_GAIN(1006),       // Gain / amplifier block
    CTRL_PI(1007),         // PI controller
    CTRL_PT1(1008),        // PT1 low-pass filter
    CTRL_INTEGRATOR(1009), // Integrator
    CTRL_COMPARATOR(1010), // Comparator / threshold
    CTRL_AND(1011),        // AND logic gate
    CTRL_OR(1012),         // OR logic gate
    CTRL_NOT(1013),        // NOT logic gate
    CTRL_MUX(1014),        // Multiplexer
    CTRL_DELAY(1015),      // Time delay
    CTRL_SCRIPT(1016),     // Programmable function / script block
    CTRL_SUB(1017),        // Subtraction / Error (in0 - in1)
    CTRL_ADD(1018),        // Addition (in0 + in1)
    CTRL_MUL(1019),        // Multiplication (in0 * in1)
    CTRL_DIV(1020),        // Division (in0 / in1)
    CTRL_LIMIT(1021),      // Limiter / Saturation
    CTRL_ABS(1022),        // Absolute value |x|
    CTRL_SQRT(1023),       // Square root sqrt(x)
    CTRL_EXP(1024),        // Exponential exp(x)
    CTRL_LN(1025),         // Natural logarithm ln(x)
    CTRL_SIN(1026),        // Sine sin(x)
    CTRL_COS(1027),        // Cosine cos(x)
    CTRL_MIN(1028),        // Minimum min(in0, in1)
    CTRL_MAX(1029),        // Maximum max(in0, in1)
    CTRL_HYS(1030),        // Hysteresis threshold
    CTRL_PT2(1031),        // PT2 2nd-order low-pass filter
    CTRL_PD(1032),         // PD controller
    CTRL_SAMPLEHOLD(1033), // Sample and hold
    CTRL_TIME(1034),       // Simulation time generator (t)
    CTRL_XOR(1035),        // XOR logic gate
    CTRL_GE(1036),         // Greater or equal (in0 >= in1)
    CTRL_DEADTIME(1037),   // Dead-time generator for complementary bridge gates
    CTRL_ASIN(1038),       // Arc sine asin(x)
    CTRL_ACOS(1039),       // Arc cosine acos(x)
    CTRL_TAN(1040),        // Tangent tan(x)
    CTRL_ATAN(1041),       // Arc tangent atan(x)
    CTRL_SQR(1042),        // Square x^2
    CTRL_POW(1043),        // Power in0 ^ in1
    CTRL_ROUND(1044),      // Round to nearest integer round(x)
    CTRL_SIGN(1045),       // Signum sgn(x)
    CTRL_EQ(1046),         // Equality in0 == in1
    CTRL_NE(1047),         // Inequality in0 != in1
    CTRL_COUNTER(1048),    // Clock / edge counter
    CTRL_ABCDQ(1049),      // Clarke/Park transform abc -> dq0
    CTRL_DQABC(1050),      // Inverse Park transform dq0 -> abc
    CTRL_THYR_CTRL(1051),  // 6-pulse Thyristor firing angle controller
    CTRL_PMSM_CONTROL(1052), // PMSM Field-Oriented Controller
    CTRL_PMSM_MODULATOR(1053), // PMSM Space Vector Modulator (SVPWM)
    CTRL_DEMUX(1054),      // Demultiplexer
    CTRL_SPACE_VECTOR(1055), // Space Vector display
    CTRL_SDFT(1056),       // Sliding Discrete Fourier Transform harmonic analyzer
    CTRL_SPARSEMATRIX(1058), // Indirect Sparse Matrix Converter modulator
    CTRL_PWM_3PH(1059),    // 3-phase PWM peripheral with dead-time and ADC trigger
    CTRL_ADC_SENSOR(1060), // Realistic ADC / analog sensor front-end
    CTRL_ENCODER(1061),    // Rotor position encoder (ABZ / Hall / Absolute / Resolver)
    CTRL_MECH_LOAD(1062),  // Standalone composable mechanical load block
    CTRL_SVPWM_DUTY(1063), // 3-phase SVPWM/SPWM voltage-to-duty modulator (dq/alpha-beta/abc -> du/dv/dw)
    CTRL_RAMP_LIMIT(1064), // Asymmetric slew-rate / ramp limiter for reference trajectories
    CTRL_FLUX_OBSERVER(1065), // Native nonlinear active flux observer + PLL (PMSM / ASM)
    CTRL_GOTO(1066),       // Wireless control signal Goto flag (net alias source)
    CTRL_FROM(1067),       // Wireless control signal From flag (net alias sink)
    C_JAVA_FUNCTION(61),   // Classic Java function block
    C_NATIVE_C_FUNCTION(88), // NativeC shared library (DLL/SO/DYLIB) control block

    // Documentation / Annotation components
    TEXTBOX(2001);         // Markdown documentation note / textbox

    private final int typeNumber;

    private static final Map<Integer, CircuitTypCore> LOOKUP_MAP;

    static {
        Map<Integer, CircuitTypCore> map = new HashMap<>();
        for (CircuitTypCore type : values()) {
            map.put(type.typeNumber, type);
        }
        LOOKUP_MAP = Collections.unmodifiableMap(map);
    }

    CircuitTypCore(int typeNumber) {
        this.typeNumber = typeNumber;
    }

    /**
     * Gets the integer type number for this component type.
     * These values match the original CircuitTyp enum for compatibility.
     *
     * @return the type number identifier
     */
    public int getTypeNumber() {
        return typeNumber;
    }

    /**
     * Finds the CircuitTypCore enum value from an integer type number, returning null if unknown.
     *
     * @param typeNumber the integer type identifier
     * @return the corresponding enum value, or null if unknown
     */
    public static CircuitTypCore findByTypeNumber(int typeNumber) {
        return LOOKUP_MAP.get(typeNumber);
    }

    /**
     * Gets the CircuitTypCore enum value from an integer type number.
     *
     * @param typeNumber the integer type identifier
     * @return the corresponding enum value
     * @throws IllegalArgumentException if no type exists for the given number
     */
    public static CircuitTypCore fromTypeNumber(int typeNumber) {
        CircuitTypCore result = LOOKUP_MAP.get(typeNumber);
        if (result == null) {
            throw new IllegalArgumentException("Unknown circuit type number: " + typeNumber);
        }
        return result;
    }

    /**
     * Checks if a type number is a valid CircuitTypCore value.
     *
     * @param typeNumber the integer type identifier
     * @return true if the type number corresponds to a known component type
     */
    public static boolean isValidTypeNumber(int typeNumber) {
        return LOOKUP_MAP.containsKey(typeNumber);
    }

    /**
     * Checks if this type is a basic passive component (R, L, C).
     *
     * @return true if resistor, inductor, or capacitor
     */
    public boolean isPassive() {
        return this == LK_R || this == LK_L || this == LK_C || this == LK_LKOP2;
    }

    /**
     * Checks if this type is a source component (voltage or current).
     *
     * @return true if voltage or current source
     */
    public boolean isSource() {
        return this == LK_U || this == LK_I;
    }

    /**
     * Checks if this type is a switching semiconductor.
     *
     * @return true if diode, switch, thyristor, IGBT, MOSFET, or BJT
     */
    public boolean isSemiconductor() {
        return this == LK_D || this == LK_S || this == LK_THYR ||
               this == LK_IGBT || this == LK_MOSFET || this == LK_BJT;
    }

    /**
     * Checks if this type is a motor component.
     *
     * @return true if any motor type
     */
    public boolean isMotor() {
        return this == LK_MOTOR || this == LK_MOTOR_PMSM ||
               this == LK_MOTOR_SMSALIENT || this == LK_MOTOR_SMROUND ||
               this == LK_MOTOR_IMA || this == LK_MOTOR_IMC ||
               this == LK_MOTOR_IMSAT || this == LK_MOTOR_PERM;
    }

    /**
     * Checks if this type is a thermal component.
     *
     * @return true if any thermal type (TH_*)
     */
    public boolean isThermal() {
        return this == TH_PvCHIP || this == TH_MODUL || this == TH_FLOW ||
               this == TH_TEMP || this == TH_RTH || this == TH_CTH ||
               this == TH_AMBIENT || this == TH_TERMINAL || this == TH_GLOBAL_TERMINAL;
    }

    /**
     * Checks if this type is a reluctance network component.
     *
     * @return true if any reluctance type (REL_*)
     */
    public boolean isReluctance() {
        return this == REL_RELUCTANCE || this == REL_INDUCTOR ||
               this == REL_MMF || this == REL_TERMINAL || this == REL_GLOBAL_TERMINAL ||
               this == NONLIN_REL;
    }

    /**
     * Checks if this type is a control-domain block (measurement, signal, logic).
     *
     * @return true if any CTRL_* type
     */
    public boolean isControl() {
        return (typeNumber >= 1000 && typeNumber <= 1099)
                || this == C_JAVA_FUNCTION
                || this == C_NATIVE_C_FUNCTION;
    }

    /**
     * Checks if this type is a terminal (local or global).
     *
     * @return true if any terminal type
     */
    public boolean isTerminal() {
        return this == LK_TERMINAL || this == LK_GLOBAL_TERMINAL ||
               this == REL_TERMINAL || this == REL_GLOBAL_TERMINAL ||
               this == TH_TERMINAL || this == TH_GLOBAL_TERMINAL;
    }

    /**
     * Checks if this component type requires voltage source treatment in MNA.
     * Components that add rows to the matrix for current variables.
     *
     * @return true if this type requires voltage source handling
     */
    public boolean requiresVoltageSourceHandling() {
        return this == LK_U || this == LK_LKOP2 || this == REL_INDUCTOR || this == LK_TRANS ||
               this == REL_MMF || this == TH_TEMP || this == TH_AMBIENT;
    }

    /**
     * Checks if this component forms an electrical, thermal, or magnetic branch element
     * in the MNA matrix equation. Non-branch components include mutual couplings,
     * terminals, and non-simulated module placeholders.
     *
     * @return true if this type forms a matrix branch element
     */
    public boolean isBranchComponent() {
        return switch (this) {
            case LK_M, REL_TERMINAL, LK_GLOBAL_TERMINAL, REL_GLOBAL_TERMINAL,
                 TH_TERMINAL, TH_GLOBAL_TERMINAL, LK_TERMINAL -> false;
            default -> true;
        };
    }

    /**
     * Checks if this component is expanded into an internal subcircuit macro-model
     * before matrix assembly (e.g. BJT, ideal transformer).
     *
     * @return true if this component undergoes subcircuit macro-expansion
     */
    public boolean isSubcircuitExpansionTarget() {
        return this == LK_BJT || this == LK_TRANS || this == TH_MODUL || this == LK_OPV1 || this == LK_LISN
                || this == LK_MOTOR || this == LK_MOTOR_PERM
                || this == LK_MOTOR_PMSM || this == LK_MOTOR_SMSALIENT || this == LK_MOTOR_SMROUND
                || this == LK_MOTOR_IMA || this == LK_MOTOR_IMC || this == LK_MOTOR_IMSAT
                || this == LK_INV_AVG;
    }

    /**
     * Checks if this component has more than two terminals in the schematic layout.
     *
     * @return true if this component has 3 or more pins
     */
    public boolean isMultiTerminal() {
        return this == LK_BJT || this == LK_TRANS || this == LK_OPV1
                || this == LK_MOTOR_PMSM || this == LK_MOTOR_SMSALIENT || this == LK_MOTOR_SMROUND
                || this == LK_MOTOR_IMA || this == LK_MOTOR_IMC || this == LK_MOTOR_IMSAT
                || this == LK_INV_AVG;
    }

    /**
     * Checks if this component is a special/annotation element (e.g. documentation textbox).
     *
     * @return true if this is a non-simulated special or annotation element
     */
    public boolean isSpecial() {
        return this == TEXTBOX;
    }
}
