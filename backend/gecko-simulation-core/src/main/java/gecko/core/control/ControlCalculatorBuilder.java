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
package gecko.core.control;

import gecko.core.circuit.ComponentTerminals;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.control.calculators.ABCDQCalculator;
import gecko.core.control.calculators.ACosCalculator;
import gecko.core.control.calculators.ASinCalculator;
import gecko.core.control.calculators.ATanCalculator;
import gecko.core.control.calculators.AbsCalculator;
import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.AddCalculator;
import gecko.core.control.calculators.AndTwoPortCalculator;
import gecko.core.control.calculators.ConstantCalculator;
import gecko.core.control.calculators.CosCalculator;
import gecko.core.control.calculators.CounterCalculatable;
import gecko.core.control.calculators.DQABCDCalculator;
import gecko.core.control.calculators.DeadTimeCalculator;
import gecko.core.control.calculators.DelayCalculator;
import gecko.core.control.calculators.DemuxCalculator;
import gecko.core.control.calculators.DivCalculator;
import gecko.core.control.calculators.EqualCalculatorTwoInputs;
import gecko.core.control.calculators.ExpCalculator;
import gecko.core.control.calculators.GainCalculator;
import gecko.core.control.calculators.GateCalculator;
import gecko.core.control.calculators.GreaterEqualCalculator;
import gecko.core.control.calculators.GreaterThanCalculator;
import gecko.core.control.calculators.HysteresisCalculatorInternal;
import gecko.core.control.calculators.InitializableAtSimulationStart;
import gecko.core.control.calculators.IntegratorCalculation;
import gecko.core.control.calculators.AdcSensorCalculator;
import gecko.core.control.calculators.CLibraryCalculator;
import gecko.core.control.calculators.ControlBlockConfig;
import gecko.core.control.calculators.ControlTaskScheduler;
import gecko.core.control.calculators.EncoderCalculator;
import gecko.core.control.calculators.FluxObserverCalculator;
import gecko.core.control.calculators.LimitCalculatorInternal;
import gecko.core.control.calculators.MechanicalLoadCalculator;
import gecko.core.control.calculators.PwmCarrierSource;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.control.calculators.LnCalculator;
import gecko.core.control.calculators.MaxCalculatorTwoInputs;
import gecko.core.control.calculators.MinCalculatorTwoInputs;
import gecko.core.control.calculators.MulCalculator;
import gecko.core.control.calculators.NotCalculator;
import gecko.core.control.calculators.NotEqualCalculator;
import gecko.core.control.calculators.OrCalculatorTwoInputs;
import gecko.core.control.calculators.PDCalculator;
import gecko.core.control.calculators.PICalculator;
import gecko.core.control.calculators.PT1Calculator;
import gecko.core.control.calculators.PT2Calculator;
import gecko.core.control.calculators.PmsmControlCalculator;
import gecko.core.control.calculators.PmsmModulatorCalculator;
import gecko.core.control.calculators.PowerCalculator;
import gecko.core.control.calculators.RampLimiterCalculator;
import gecko.core.control.calculators.RoundCalculator;
import gecko.core.control.calculators.SampleHoldCalculator;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.control.calculators.SignalCalculatorRandom;
import gecko.core.control.calculators.SignalCalculatorRectangle;
import gecko.core.control.calculators.SignalCalculatorSinus;
import gecko.core.control.calculators.SignalCalculatorTriangle;
import gecko.core.control.calculators.SignalSelectorCalculator;
import gecko.core.control.calculators.SignumCalculator;
import gecko.core.control.calculators.SinCalculator;
import gecko.core.control.calculators.SlidingDFTCalculator;
import gecko.core.control.calculators.SparseMatrixCalculator;
import gecko.core.control.calculators.SvpwmDutyCalculator;
import gecko.core.control.calculators.SqrtCalculator;
import gecko.core.control.calculators.SquareCalculator;
import gecko.core.control.calculators.SubtractionTwoParameter;
import gecko.core.control.calculators.TanCalculator;
import gecko.core.control.calculators.ThyristorControlCalculator;
import gecko.core.control.calculators.TimeCalculator;
import gecko.core.control.calculators.XORCalculator;
import gecko.core.io.CircuitModel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the executable CONTROL domain from a parsed {@link CircuitModel}:
 * instantiates one calculator per control block, wires inputs to producer
 * outputs via the CONTROL wire topology (union-find over shared wire points,
 * mirroring the LK {@code NetlistBuilder}), and resolves the classic
 * {@code coupledReferenceID[]} links that attach gates to switches and
 * voltmeter/ammeter blocks to power components.
 *
 * <p>Headless counterpart of the classic GUI's
 * {@code NetzlisteCONTROL}/{@code RegelBlock} graph; terminal geometry follows
 * {@link ComponentTerminals#controlFlowVector}.</p>
 */
public final class ControlCalculatorBuilder {

    private static final Logger LOGGER = LogManager.getLogger(ControlCalculatorBuilder.class);

    /** Classic signal source types ({@code ControlSourceType} in the GUI). */
    private static final int SOURCE_SINUS = 402;
    private static final int SOURCE_TRIANGLE = 403;
    private static final int SOURCE_RECTANGLE = 404;
    private static final int SOURCE_RANDOM = 405;

    /** Signal source parameter layout ({@code ControlSignalSource}). */
    private static final int SIGNAL_SOURCE_TYPE = 0;
    private static final int SIGNAL_AMPLITUDE = 1;
    private static final int SIGNAL_FREQUENCY = 2;
    private static final int SIGNAL_DC_OFFSET = 3;
    /** Phase as stored in the .ipes file: radians (classic import applies toDegrees for the dialog). */
    private static final int SIGNAL_PHASE_RADIANS = 4;
    private static final int SIGNAL_DUTY = 5;

    /** Gate signal parameter slot shared with the stampers. */
    private static final int PARAM_GATE = 8;
    /** Parameter slot holding the current switch resistance. */
    private static final int PARAM_RESISTANCE = 0;

    // Classic control block types (ControlTyp in the GUI)
    private static final int TYP_VOLTMETER = 1;
    private static final int TYP_AMMETER = 2;
    private static final int TYP_CONSTANT = 3;
    private static final int TYP_SIGNAL_SOURCE = 4;
    private static final int TYP_SCOPE = 5;
    private static final int TYP_GATE = 6;
    private static final int TYP_LEGACY_GAIN = 7;
    private static final int TYP_LEGACY_PT1 = 8;
    private static final int TYP_LEGACY_PT2 = 9;
    private static final int TYP_LEGACY_PI = 10;
    private static final int TYP_LEGACY_HYS = 11;
    private static final int TYP_LEGACY_ADD = 12;
    private static final int TYP_LEGACY_SUB = 13;
    private static final int TYP_LEGACY_MUL = 14;
    private static final int TYP_LEGACY_DIV = 15;
    private static final int TYP_LEGACY_NOT = 18;
    private static final int TYP_LEGACY_AND = 19;
    private static final int TYP_LEGACY_OR = 20;
    private static final int TYP_LEGACY_XOR = 21;
    private static final int TYP_LEGACY_DELAY = 25;
    private static final int TYP_LEGACY_SAMPLEHOLD = 26;
    private static final int TYP_LEGACY_LIMIT = 27;
    private static final int TYP_LEGACY_PD = 29;
    private static final int TYP_LEGACY_ABS = 32;
    private static final int TYP_LEGACY_ROUND = 33;
    private static final int TYP_LEGACY_SIN = 34;
    private static final int TYP_LEGACY_ASIN = 35;
    private static final int TYP_LEGACY_COS = 36;
    private static final int TYP_LEGACY_ACOS = 37;
    private static final int TYP_LEGACY_TAN = 38;
    private static final int TYP_LEGACY_ATAN = 39;
    private static final int TYP_LEGACY_EXP = 40;
    private static final int TYP_LEGACY_LN = 41;
    private static final int TYP_LEGACY_SQR = 42;
    private static final int TYP_LEGACY_SQRT = 43;
    private static final int TYP_LEGACY_POW = 44;
    private static final int TYP_LEGACY_GE = 45;
    private static final int TYP_LEGACY_GT = 46;
    private static final int TYP_LEGACY_EQ = 47;
    private static final int TYP_LEGACY_NE = 48;
    private static final int TYP_LEGACY_MIN = 49;
    private static final int TYP_LEGACY_MAX = 50;
    private static final int TYP_LEGACY_SIGN = 51;
    private static final int TYP_LEGACY_COUNTER = 53;
    private static final int TYP_LEGACY_TIME = 58;
    private static final int TYP_LEGACY_SPARSEMATRIX = 59;
    private static final int TYP_LEGACY_VIEWMOT = 62;
    private static final int TYP_LEGACY_SPACE_VECTOR = 63;
    private static final int TYP_LEGACY_INT = 64;
    private static final int TYP_LEGACY_ABCDQ = 65;
    private static final int TYP_LEGACY_DQABC = 66;
    private static final int TYP_LEGACY_THYR_CTRL = 72;
    private static final int TYP_LEGACY_PMSM_CONTROL = 76;
    private static final int TYP_LEGACY_PMSM_MODULATOR = 77;
    private static final int TYP_LEGACY_SDFT = 82;
    private static final int TYP_LEGACY_DEMUX = 85;
    private static final int TYP_JAVA_FUNCTION = 61;
    private static final int TYP_SCRIPT = 1016;
    private static final int TYP_NATIVE_C = 88;

    // Web catalog control block types (CircuitTypCore CTRL_* range); the web
    // editor places these type numbers, the classic editor used 1..6. Literal
    // values (switch-case constants) — kept in sync with the enum by
    // NativeControlBlockTest.
    private static final int TYP_GATE_WEB = 1000;
    private static final int TYP_VOLT_WEB = 1001;
    private static final int TYP_AMP_WEB = 1002;
    private static final int TYP_SCOPE_WEB = 1003;
    private static final int TYP_SIGNAL_WEB = 1004;
    private static final int TYP_CONSTANT_WEB = 1005;
    private static final int TYP_GAIN = 1006;
    private static final int TYP_PI = 1007;
    private static final int TYP_PT1 = 1008;
    private static final int TYP_INTEGRATOR = 1009;
    private static final int TYP_COMPARATOR = 1010;
    private static final int TYP_AND = 1011;
    private static final int TYP_OR = 1012;
    private static final int TYP_NOT = 1013;
    private static final int TYP_SELECTOR = 1014;
    private static final int TYP_DELAY = 1015;
    private static final int TYP_SUB = 1017;
    private static final int TYP_ADD = 1018;
    private static final int TYP_MUL = 1019;
    private static final int TYP_DIV = 1020;
    private static final int TYP_LIMIT = 1021;
    private static final int TYP_ABS = 1022;
    private static final int TYP_SQRT = 1023;
    private static final int TYP_EXP = 1024;
    private static final int TYP_LN = 1025;
    private static final int TYP_SIN = 1026;
    private static final int TYP_COS = 1027;
    private static final int TYP_MIN = 1028;
    private static final int TYP_MAX = 1029;
    private static final int TYP_HYS = 1030;
    private static final int TYP_PT2 = 1031;
    private static final int TYP_PD = 1032;
    private static final int TYP_SAMPLEHOLD = 1033;
    private static final int TYP_TIME = 1034;
    private static final int TYP_XOR = 1035;
    private static final int TYP_GE = 1036;
    private static final int TYP_DEADTIME = 1037;
    private static final int TYP_ASIN = 1038;
    private static final int TYP_ACOS = 1039;
    private static final int TYP_TAN = 1040;
    private static final int TYP_ATAN = 1041;
    private static final int TYP_SQR = 1042;
    private static final int TYP_POW = 1043;
    private static final int TYP_ROUND = 1044;
    private static final int TYP_SIGN = 1045;
    private static final int TYP_EQ = 1046;
    private static final int TYP_NE = 1047;
    private static final int TYP_COUNTER = 1048;
    private static final int TYP_ABCDQ = 1049;
    private static final int TYP_DQABC = 1050;
    private static final int TYP_THYR_CTRL = 1051;
    private static final int TYP_PMSM_CONTROL = 1052;
    private static final int TYP_PMSM_MODULATOR = 1053;
    private static final int TYP_DEMUX = 1054;
    private static final int TYP_SPACE_VECTOR = 1055;
    private static final int TYP_SDFT = 1056;
    private static final int TYP_SPARSEMATRIX = 1058;
    private static final int TYP_PWM_3PH = 1059;
    private static final int TYP_ADC_SENSOR = 1060;
    private static final int TYP_ENCODER = 1061;
    private static final int TYP_MECH_LOAD = 1062;
    private static final int TYP_SVPWM_DUTY = 1063;
    private static final int TYP_RAMP_LIMIT = 1064;
    private static final int TYP_FLUX_OBSERVER = 1065;
    private static final int TYP_GOTO = 1066;
    private static final int TYP_FROM = 1067;

    // Parameter slot layouts of the web catalog control blocks
    /** CTRL_CONSTANT: constant output value. */
    private static final int CONSTANT_VALUE = 0;
    /** CTRL_GAIN: multiplication factor. */
    private static final int GAIN_FACTOR = 0;
    /** CTRL_PI: proportional gain Kp (series form y = Kp·(x + 1/Ti·∫x dt)). */
    private static final int PI_PROPORTIONAL_GAIN = 0;
    /** CTRL_PI: integration time Ti in seconds; a non-positive Ti degrades to P-only. */
    private static final int PI_INTEGRATION_TIME = 1;
    /** CTRL_PT1: filter time constant in seconds (unity DC gain). */
    private static final int PT1_TIME_CONSTANT = 0;
    /** CTRL_PT1: the web catalog exposes only the time constant; DC gain is fixed. */
    private static final double PT1_DC_GAIN = 1.0;
    /** CTRL_INTEGRATOR: initial integrator state. */
    private static final int INTEGRATOR_INITIAL_VALUE = 0;
    /** CTRL_INTEGRATOR: integration gain a1 of G(s) = a1/s (classic default). */
    private static final double INTEGRATOR_GAIN = 1.0;
    /** CTRL_INTEGRATOR: symmetric bound making the classic limiter ineffective. */
    private static final double UNLIMITED_INTEGRATOR_BOUND = Double.MAX_VALUE;
    /** CTRL_DELAY: transport delay time in seconds. */
    private static final int DELAY_TIME = 0;

    /**
     * Terminal layout per control type: {inputs, outputs, output x-offset}.
     * Inputs sit at rel (-2, -i); outputs at (xPos, -j) — the xPos=2 cases
     * follow {@code RegelBlock}'s classic rules. The web catalog integrator
     * declares two inputs: input 1 is the optional reset (a value &ge; 1
     * resets the state to the initial value; unwired resets to 0).
     */
    private static final Map<Integer, int[]> TERMINALS_BY_TYPE = Map.ofEntries(
            // Classic blocks
            Map.entry(TYP_VOLTMETER, new int[]{0, 1, 2}),
            Map.entry(TYP_AMMETER, new int[]{0, 1, 2}),
            Map.entry(TYP_CONSTANT, new int[]{0, 1, 2}),
            Map.entry(TYP_SIGNAL_SOURCE, new int[]{0, 1, 2}),
            Map.entry(TYP_SCOPE, new int[]{3, 0, 2}),
            Map.entry(TYP_GATE, new int[]{1, 0, 2}),
            Map.entry(TYP_LEGACY_GAIN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_PT1, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_PT2, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_PI, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_HYS, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ADD, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_SUB, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_MUL, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_DIV, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_NOT, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_AND, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_OR, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_XOR, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_DELAY, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_SAMPLEHOLD, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_LIMIT, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_PD, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ABS, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ROUND, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_SIN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ASIN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_COS, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ACOS, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_TAN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_ATAN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_EXP, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_LN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_SQR, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_SQRT, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_POW, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_GE, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_GT, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_EQ, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_NE, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_MIN, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_MAX, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_SIGN, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_COUNTER, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_TIME, new int[]{0, 1, 2}),
            Map.entry(TYP_LEGACY_SPARSEMATRIX, new int[]{8, 9, 2}),
            Map.entry(TYP_LEGACY_SPACE_VECTOR, new int[]{9, 0, 2}),
            Map.entry(TYP_LEGACY_INT, new int[]{2, 1, 2}),
            Map.entry(TYP_LEGACY_VIEWMOT, new int[]{0, 1, 2}),
            Map.entry(TYP_LEGACY_ABCDQ, new int[]{4, 2, 2}),
            Map.entry(TYP_LEGACY_DQABC, new int[]{3, 3, 2}),
            Map.entry(TYP_LEGACY_THYR_CTRL, new int[]{2, 6, 2}),
            Map.entry(TYP_LEGACY_PMSM_CONTROL, new int[]{12, 8, 2}),
            Map.entry(TYP_LEGACY_PMSM_MODULATOR, new int[]{4, 3, 2}),
            Map.entry(TYP_LEGACY_SDFT, new int[]{1, 1, 2}),
            Map.entry(TYP_LEGACY_DEMUX, new int[]{1, 3, 2}),

            // Web catalog blocks
            Map.entry(TYP_GATE_WEB, new int[]{1, 0, 2}),
            Map.entry(TYP_VOLT_WEB, new int[]{0, 1, 2}),
            Map.entry(TYP_AMP_WEB, new int[]{0, 1, 2}),
            Map.entry(TYP_SCOPE_WEB, new int[]{3, 0, 2}),
            Map.entry(TYP_SIGNAL_WEB, new int[]{0, 1, 2}),
            Map.entry(TYP_CONSTANT_WEB, new int[]{0, 1, 2}),
            Map.entry(TYP_GAIN, new int[]{1, 1, 2}),
            Map.entry(TYP_PI, new int[]{1, 1, 2}),
            Map.entry(TYP_PT1, new int[]{1, 1, 2}),
            Map.entry(TYP_INTEGRATOR, new int[]{2, 1, 2}),
            Map.entry(TYP_COMPARATOR, new int[]{2, 1, 2}),
            Map.entry(TYP_AND, new int[]{2, 1, 2}),
            Map.entry(TYP_OR, new int[]{2, 1, 2}),
            Map.entry(TYP_NOT, new int[]{1, 1, 2}),
            Map.entry(TYP_SELECTOR, new int[]{3, 1, 2}),
            Map.entry(TYP_DELAY, new int[]{1, 1, 2}),
            Map.entry(TYP_SUB, new int[]{2, 1, 2}),
            Map.entry(TYP_ADD, new int[]{2, 1, 2}),
            Map.entry(TYP_MUL, new int[]{2, 1, 2}),
            Map.entry(TYP_DIV, new int[]{2, 1, 2}),
            Map.entry(TYP_LIMIT, new int[]{1, 1, 2}),
            Map.entry(TYP_ABS, new int[]{1, 1, 2}),
            Map.entry(TYP_SQRT, new int[]{1, 1, 2}),
            Map.entry(TYP_EXP, new int[]{1, 1, 2}),
            Map.entry(TYP_LN, new int[]{1, 1, 2}),
            Map.entry(TYP_SIN, new int[]{1, 1, 2}),
            Map.entry(TYP_COS, new int[]{1, 1, 2}),
            Map.entry(TYP_MIN, new int[]{2, 1, 2}),
            Map.entry(TYP_MAX, new int[]{2, 1, 2}),
            Map.entry(TYP_HYS, new int[]{1, 1, 2}),
            Map.entry(TYP_PT2, new int[]{1, 1, 2}),
            Map.entry(TYP_PD, new int[]{1, 1, 2}),
            Map.entry(TYP_SAMPLEHOLD, new int[]{2, 1, 2}),
            Map.entry(TYP_TIME, new int[]{0, 1, 2}),
            Map.entry(TYP_XOR, new int[]{2, 1, 2}),
            Map.entry(TYP_GE, new int[]{2, 1, 2}),
            Map.entry(TYP_DEADTIME, new int[]{1, 2, 2}),
            Map.entry(TYP_ASIN, new int[]{1, 1, 2}),
            Map.entry(TYP_ACOS, new int[]{1, 1, 2}),
            Map.entry(TYP_TAN, new int[]{1, 1, 2}),
            Map.entry(TYP_ATAN, new int[]{1, 1, 2}),
            Map.entry(TYP_SQR, new int[]{1, 1, 2}),
            Map.entry(TYP_POW, new int[]{2, 1, 2}),
            Map.entry(TYP_ROUND, new int[]{1, 1, 2}),
            Map.entry(TYP_SIGN, new int[]{1, 1, 2}),
            Map.entry(TYP_EQ, new int[]{2, 1, 2}),
            Map.entry(TYP_NE, new int[]{2, 1, 2}),
            Map.entry(TYP_COUNTER, new int[]{2, 1, 2}),
            Map.entry(TYP_ABCDQ, new int[]{4, 2, 2}),
            Map.entry(TYP_DQABC, new int[]{3, 3, 2}),
            Map.entry(TYP_THYR_CTRL, new int[]{2, 6, 2}),
            Map.entry(TYP_PMSM_CONTROL, new int[]{12, 8, 2}),
            Map.entry(TYP_PMSM_MODULATOR, new int[]{4, 3, 2}),
            Map.entry(TYP_DEMUX, new int[]{1, 3, 2}),
            Map.entry(TYP_SPACE_VECTOR, new int[]{9, 0, 2}),
            Map.entry(TYP_SDFT, new int[]{1, 1, 2}),
            Map.entry(TYP_SPARSEMATRIX, new int[]{8, 9, 2}),
            Map.entry(TYP_PWM_3PH, new int[]{6, 8, 2}),
            Map.entry(TYP_ADC_SENSOR, new int[]{2, 1, 2}),
            Map.entry(TYP_ENCODER, new int[]{2, 6, 2}),
            Map.entry(TYP_MECH_LOAD, new int[]{3, 3, 2}),
            Map.entry(TYP_SVPWM_DUTY, new int[]{4, 5, 2}),
            Map.entry(TYP_RAMP_LIMIT, new int[]{1, 1, 2}),
            Map.entry(TYP_FLUX_OBSERVER, new int[]{7, 4, 2}),
            Map.entry(TYP_GOTO, new int[]{1, 0, 2}),
            Map.entry(TYP_FROM, new int[]{0, 1, 2}));

    /** Coupling binding a {@code CTRL_ENCODER} block to a named {@code MachineRuntime}. */
    public record EncoderBinding(String machineName, EncoderCalculator encoder) {
    }

    /** Coupling binding a {@code CTRL_MECH_LOAD} block to a named {@code MachineRuntime}. */
    public record MechanicalLoadBinding(String machineName, MechanicalLoadCalculator loadCalculator) {
    }

    /**
     * Wired control domain plus its LK couplings, ready to be driven by the
     * simulation loop: calculators in execution order, gate drives that must
     * re-stamp switch resistances before each matrix build, and measurement
     * probes whose outputs are refreshed from the solved circuit after each
     * step.
     */
    public record ControlCoupling(
            List<AbstractControlCalculatable> calculators,
            List<GateDrive> gateDrives,
            List<Probe> probes,
            List<SignalTap> signalTaps,
            List<String> warnings,
            List<ViewMotorProbe> viewMotorProbes,
            List<EncoderBinding> encoderBindings,
            List<MechanicalLoadBinding> mechanicalLoadBindings) implements AutoCloseable {

        public ControlCoupling {
            warnings = warnings != null ? new ArrayList<>(warnings) : new ArrayList<>();
            viewMotorProbes = viewMotorProbes != null ? new ArrayList<>(viewMotorProbes) : new ArrayList<>();
            encoderBindings = encoderBindings != null ? new ArrayList<>(encoderBindings) : new ArrayList<>();
            mechanicalLoadBindings = mechanicalLoadBindings != null
                    ? new ArrayList<>(mechanicalLoadBindings) : new ArrayList<>();
        }

        /**
         * Convenience constructor for couplings without mechanical load bindings.
         */
        public ControlCoupling(List<AbstractControlCalculatable> calculators,
                               List<GateDrive> gateDrives,
                               List<Probe> probes,
                               List<SignalTap> signalTaps,
                               List<String> warnings,
                               List<ViewMotorProbe> viewMotorProbes,
                               List<EncoderBinding> encoderBindings) {
            this(calculators, gateDrives, probes, signalTaps, warnings, viewMotorProbes,
                    encoderBindings, List.of());
        }

        /**
         * Convenience constructor for couplings without build issues or ViewMotor probes.
         */
        public ControlCoupling(List<AbstractControlCalculatable> calculators,
                               List<GateDrive> gateDrives,
                               List<Probe> probes,
                               List<SignalTap> signalTaps) {
            this(calculators, gateDrives, probes, signalTaps, List.of(), List.of(), List.of(), List.of());
        }

        /**
         * Convenience constructor for couplings without ViewMotor probes.
         */
        public ControlCoupling(List<AbstractControlCalculatable> calculators,
                               List<GateDrive> gateDrives,
                               List<Probe> probes,
                               List<SignalTap> signalTaps,
                               List<String> warnings) {
            this(calculators, gateDrives, probes, signalTaps, warnings, List.of(), List.of());
        }

        /**
         * Convenience constructor for couplings without encoder bindings.
         */
        public ControlCoupling(List<AbstractControlCalculatable> calculators,
                               List<GateDrive> gateDrives,
                               List<Probe> probes,
                               List<SignalTap> signalTaps,
                               List<String> warnings,
                               List<ViewMotorProbe> viewMotorProbes) {
            this(calculators, gateDrives, probes, signalTaps, warnings, viewMotorProbes, List.of());
        }

        /** Prepares stateful calculators (periodic signal sources, NativeC libraries) for a run. */
        public void initialize(double dt) {
            for (AbstractControlCalculatable calc : calculators) {
                if (calc instanceof InitializableAtSimulationStart initializable) {
                    initializable.initializeAtSimulationStart(dt);
                }
                if (calc instanceof CLibraryCalculator nativeC) {
                    if (nativeC.getLoadError() != null) {
                        warnings.add("NATIVEC_LOAD_ERROR: " + nativeC.getLoadError());
                    }
                    for (Map.Entry<String, String> rejected
                            : nativeC.getRejectedParameterOverrides().entrySet()) {
                        String path = nativeC.qualifiedParameterPath(rejected.getKey());
                        warnings.add("NATIVEC_OVERRIDE_ERROR: '" + path
                                + "' was not applied: " + rejected.getValue());
                    }
                }
            }
        }

        /** Fully qualified paths of NativeC parameter overrides rejected at run time. */
        public List<String> rejectedOverridePaths() {
            List<String> paths = new ArrayList<>();
            for (AbstractControlCalculatable calc : calculators) {
                if (calc instanceof CLibraryCalculator nativeC) {
                    paths.addAll(nativeC.getRejectedParameterOverridePaths());
                }
            }
            return paths;
        }

        /** Releases any native resources (e.g. NativeC libraries via gecko_deinit). */
        @Override
        public void close() {
            for (AbstractControlCalculatable calc : calculators) {
                if (calc instanceof AutoCloseable closeable) {
                    try {
                        closeable.close();
                    } catch (Exception e) {
                        LOGGER.warn("Control calculator close threw: {}", e.getMessage());
                    }
                }
            }
        }

        /**
         * Writes the current gate signals into the switch elements' parameter
         * arrays (resistance slot + gate slot), so the next buildMatrixA stamps
         * the switched resistance. Like the classic engine, the matrix for
         * time step t is stamped with the control value computed at t-1: the
         * gates applied here lag the logged values by one step.
         */
        public boolean applyGateSignals(CircuitNetlist netlist) {
            boolean changed = false;
            for (GateDrive drive : gateDrives) {
                if (drive.applyTo(netlist)) {
                    changed = true;
                }
            }
            return changed;
        }

        /** Refreshes voltmeter/ammeter outputs from the solved circuit. */
        public void updateProbes(CircuitNetlist netlist, double[] nodeVoltages) {
            for (Probe probe : probes) {
                probe.update(netlist, nodeVoltages);
            }
        }

        /** Signal names under which probe outputs can be logged. */
        public List<String> probeSignalNames() {
            List<String> names = new ArrayList<>();
            for (Probe probe : probes) {
                names.add(probe.name());
            }
            return names;
        }
    }

    /**
     * A gate block driving one switch element. The gate calculator itself is
     * never executed (classic {@code NotCalculateableMarker}); its input is an
     * alias of the producer's output array and is read live each step. The
     * drive carries the PREVIOUS step's signal: the classic engine stamps the
     * matrix for step t with the control value from t-1.
     */
    public static final class GateDrive {
        private final int elementIndex;
        private final CircuitTypCore switchType;
        private final GateCalculator gate;
        private double previousSignal;

        GateDrive(int elementIndex, CircuitTypCore switchType, GateCalculator gate) {
            this.elementIndex = elementIndex;
            this.switchType = switchType;
            this.gate = gate;
        }

        public int elementIndex() {
            return elementIndex;
        }

        public CircuitTypCore switchType() {
            return switchType;
        }

        /** Parameter slot of the ON resistance per switch type. */
        private int onResistanceSlot() {
            return switchType == CircuitTypCore.LK_S ? 1 : 2;
        }

        /** Parameter slot of the OFF resistance per switch type. */
        private int offResistanceSlot() {
            return switchType == CircuitTypCore.LK_S ? 2 : 3;
        }

        /** Current gate signal value (0 when the gate input is unwired). */
        public double gateSignal() {
            double[][] input = gate._inputSignal;
            if (input.length > 0 && input[0] != null && input[0].length > 0) {
                return input[0][0];
            }
            return 0.0;
        }

        private boolean applyTo(CircuitNetlist netlist) {
            double[] params = netlist.getParameter(elementIndex);
            double signal = previousSignal;
            previousSignal = gateSignal();
            boolean on = signal > AbstractControlCalculatable.SIGNAL_THRESHOLD;
            if (switchType == CircuitTypCore.LK_THYR || switchType == CircuitTypCore.LK_IGBT) {
                // The piecewise-linear state machine in ComponentCurrentCalculator
                // owns the resistance flip; it only sees the 0/1 gate status.
                if (params.length > PARAM_GATE) {
                    params[PARAM_GATE] = on ? 1.0 : 0.0;
                }
                return false;
            }
            if (switchType == CircuitTypCore.LK_MOSFET) {
                boolean wasGateOn = params.length > PARAM_GATE && params[PARAM_GATE] > 0.5;
                if (params.length > PARAM_GATE) {
                    params[PARAM_GATE] = on ? 1.0 : 0.0;
                }
                boolean changed = false;
                int onSlot = onResistanceSlot();
                int offSlot = offResistanceSlot();
                if (on && onSlot < params.length) {
                    if (params[PARAM_RESISTANCE] != params[onSlot]) {
                        params[PARAM_RESISTANCE] = params[onSlot];
                        changed = true;
                    }
                } else if (!on && wasGateOn && offSlot < params.length) {
                    if (params[PARAM_RESISTANCE] != params[offSlot]) {
                        params[PARAM_RESISTANCE] = params[offSlot];
                        changed = true;
                    }
                }
                return changed;
            }
            if (params.length > PARAM_GATE) {
                params[PARAM_GATE] = signal;
            }
            boolean changed = false;
            int onSlot = onResistanceSlot();
            int offSlot = offResistanceSlot();
            double resistance = on && onSlot < params.length ? params[onSlot]
                    : (!on && offSlot < params.length ? params[offSlot] : params[PARAM_RESISTANCE]);
            if (params[PARAM_RESISTANCE] != resistance) {
                params[PARAM_RESISTANCE] = resistance;
                changed = true;
            }
            return changed;
        }
    }

    /** Classic {@code VIEWMOT} (typ 62) probe exposing a machine signal to CONTROL blocks. */
    public record ViewMotorProbe(String machineName, String signalKey, String name,
                                 AbstractControlCalculatable outputHolder) {
    }

    /**
     * Resolved electrical measurement probe (voltmeter or ammeter) bound to a
     * netlist element and exporting its value into the control domain.
     */
    public record Probe(int elementIndex, boolean current, String name, String componentName,
                        AbstractControlCalculatable outputHolder, int nodeX, int nodeY) {

        public Probe(int elementIndex, boolean current, String name,
                     AbstractControlCalculatable outputHolder, int nodeX, int nodeY) {
            this(elementIndex, current, name, name, outputHolder, nodeX, nodeY);
        }

        private void update(CircuitNetlist netlist, double[] nodeVoltages) {
            double value;
            if (current) {
                double[] currents = netlist.getLastComponentCurrentsRef();
                value = elementIndex < currents.length ? currents[elementIndex] : 0.0;
            } else if (elementIndex >= 0) {
                int x = netlist.getNodeX(elementIndex);
                int y = netlist.getNodeY(elementIndex);
                value = (x < nodeVoltages.length ? nodeVoltages[x] : 0.0)
                        - (y < nodeVoltages.length ? nodeVoltages[y] : 0.0);
            } else {
                value = (nodeX < nodeVoltages.length ? nodeVoltages[nodeX] : 0.0)
                        - (nodeY < nodeVoltages.length ? nodeVoltages[nodeY] : 0.0);
            }
            outputHolder._outputSignal[0][0] = value;
        }
    }

    /**
     * A recordable control-domain output: a signal source or constant whose
     * output terminal carries a user label ({@code labelEndKnoten}), logged
     * under that label like the classic scope curve (e.g. "gate").
     */
    public record SignalTap(String name, AbstractControlCalculatable source, int outputIndex) {
        public SignalTap(String name, AbstractControlCalculatable source) {
            this(name, source, 0);
        }
    }

    private ControlCalculatorBuilder() {
    }

    /**
     * Builds the control coupling for a parsed model. Element indices refer to
     * the {@link CircuitNetlist} built by
     * {@code NetlistBuilder.buildFromCircuitModel} (same component order).
     */
    public static ControlCoupling build(CircuitModel model, CircuitNetlist netlist) {
        List<CircuitModel.ComponentData> controlComponents =
                model != null ? model.getControlComponents() : List.of();
        if (controlComponents.isEmpty()) {
            return new ControlCoupling(List.of(), List.of(), List.of(), List.of());
        }
        Map<Long, Integer> elementIndexByUid = new HashMap<>();
        if (netlist != null && netlist.getElementUids() != null) {
            long[] uids = netlist.getElementUids();
            for (int i = 0; i < netlist.getElementCount() && i < uids.length; i++) {
                long uid = uids[i];
                if (uid != 0) {
                    elementIndexByUid.put(uid, i);
                }
            }
        }

        ControlWireNets controlWireNets = buildControlWireNets(model.getConnections(), controlComponents);

        Map<String, AbstractControlCalculatable> calculatorByComp = new LinkedHashMap<>();
        List<GateDrive> gateDrives = new ArrayList<>();
        List<Probe> probes = new ArrayList<>();
        List<ViewMotorProbe> viewMotorProbes = new ArrayList<>();
        List<EncoderBinding> encoderBindings = new ArrayList<>();
        List<MechanicalLoadBinding> mechanicalLoadBindings = new ArrayList<>();
        List<SignalTap> signalTaps = new ArrayList<>();
        Set<String> usedTapNames = new HashSet<>();
        // Dropped gates/probes and unknown voltmeter nodes are user-visible
        // degradation, not internal errors — collect them so the engine can
        // surface them with the other run warnings.
        List<String> warnings = new ArrayList<>();

        for (CircuitModel.ComponentData comp : controlComponents) {
            // scopes are pure display instruments with nothing to calculate —
            // skipping them is expected behavior, not degradation worth a warning
            if (isDisplayOnlyType(comp.getType())) {
                continue;
            }
            // GOTO / FROM are pure net-aliasing portals handled in buildControlWireNets
            if (isSignalPortalType(comp.getType())) {
                continue;
            }
            AbstractControlCalculatable calculator = createCalculator(comp, model);
            if (calculator == null) {
                warnings.add("Control block '" + comp.getName() + "' has an unsupported type and is skipped");
                continue;
            }
            if (calculator instanceof ScriptBlockCalculator script && !script.isCompiled()) {
                warnings.add("SCRIPT_COMPILE_ERROR: Script block '" + comp.getName()
                        + "' failed to compile (outputs stay at initial value): " + script.getCompileError());
            }
            calculatorByComp.put(keyOf(comp), calculator);
            if (calculator instanceof GateCalculator) {
                Integer elementIndex = resolveCoupledElementIndex(comp, model, netlist, elementIndexByUid);
                if (elementIndex != null && isSwitch(netlist.getType(elementIndex))) {
                    gateDrives.add(new GateDrive(elementIndex, netlist.getType(elementIndex), gate0(comp, calculatorByComp)));
                } else {
                    String msg = "DRC_PROBE_ERROR: Gate '" + comp.getName()
                            + "' references an unknown or non-switch power component and never switches";
                    warnings.add(msg);
                    LOGGER.warn("Gate '{}' references unknown power component", comp.getName());
                }
            }
            if (comp.getType() == TYP_LEGACY_VIEWMOT) {
                ViewMotorProbe vmp = buildViewMotorProbe(comp, calculator);
                if (vmp != null) {
                    viewMotorProbes.add(vmp);
                }
            }
            if (calculator instanceof EncoderCalculator enc) {
                String machineName = getStringParam(comp, "machineName", "");
                if (machineName.isBlank()) {
                    String[] ps = comp.getParameterStrings();
                    if (ps != null && ps.length > 0 && ps[0] != null && !ps[0].isBlank()
                            && !"NIX_NIX_NIX".equalsIgnoreCase(ps[0].trim())) {
                        machineName = ps[0].trim().replaceFirst("^/+", "");
                    }
                }
                if (!machineName.isBlank()) {
                    encoderBindings.add(new EncoderBinding(machineName, enc));
                }
            }
            if (calculator instanceof MechanicalLoadCalculator mlc) {
                String machineName = getStringParam(comp, "machineName", "");
                if (machineName.isBlank()) {
                    String[] ps = comp.getParameterStrings();
                    if (ps != null && ps.length > 0 && ps[0] != null && !ps[0].isBlank()
                            && !"NIX_NIX_NIX".equalsIgnoreCase(ps[0].trim())) {
                        machineName = ps[0].trim().replaceFirst("^/+", "");
                    }
                }
                if (!machineName.isBlank()) {
                    mechanicalLoadBindings.add(new MechanicalLoadBinding(machineName, mlc));
                }
            }
            if (isVoltageProbe(comp.getType()) || isCurrentProbe(comp.getType())) {
                Probe probe = buildProbe(comp, calculator, elementIndexByUid, model, netlist, warnings);
                if (probe != null) {
                    probes.add(probe);
                } else {
                    String msg = "DRC_PROBE_ERROR: Measurement '" + comp.getName()
                            + "' references an unknown power component or labels and exports 0";
                    warnings.add(msg);
                    LOGGER.warn("Measurement '{}' references unknown power component or labels",
                            comp.getName());
                }
            }
            // recordable outputs:
            // 1) Every control calculator with outputs registers a SignalTap for any non-empty output terminal label
            int[] layout = getTerminalLayout(comp);
            int numOutputs = (layout != null) ? layout[1] : 0;
            if (numOutputs > 0) {
                for (int j = 0; j < numOutputs; j++) {
                    String customLabel = getOutputTerminalCustomLabel(comp, j);
                    if (customLabel != null) {
                        if (usedTapNames.add(customLabel)) {
                            signalTaps.add(new SignalTap(customLabel, calculator, j));
                        }
                    } else if (comp.getType() == TYP_JAVA_FUNCTION || comp.getType() == TYP_SCRIPT
                            || comp.getType() == TYP_NATIVE_C || comp.getType() == TYP_DEADTIME
                            || comp.getType() == TYP_SIGNAL_SOURCE || comp.getType() == TYP_SIGNAL_WEB) {
                        String fallback = displayName(comp) + (numOutputs > 1 ? ("." + (j + 1)) : "");
                        if (usedTapNames.add(fallback)) {
                            signalTaps.add(new SignalTap(fallback, calculator, j));
                        }
                    }
                }
            }
        }

        Map<String, Object[]> producerByNode = wireInputs(controlComponents, calculatorByComp, controlWireNets, warnings);
        Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> extraDeps =
                wireTaskTriggers(controlComponents, calculatorByComp, producerByNode, controlWireNets);

        // 2) Record taps for labeled CONTROL wires connected to a producer
        if (model.getConnections() != null) {
            for (CircuitModel.ConnectionData conn : model.getConnections()) {
                if (conn != null && "CONTROL".equalsIgnoreCase(conn.getType())) {
                    String wireLabel = bareControlLabel(conn.getLabel());
                    if (isValidUserLabel(wireLabel)) {
                        List<int[]> path = toControlPointPath(conn.getPoints());
                        if (!path.isEmpty()) {
                            int[] pt = path.get(0);
                            Object[] producer = producerByNode.get(controlWireNets.netKey(pt[0], pt[1]));
                            if (producer != null && usedTapNames.add(wireLabel)) {
                                signalTaps.add(new SignalTap(wireLabel, (AbstractControlCalculatable) producer[0], (Integer) producer[1]));
                            }
                        }
                    }
                }
            }
        }

        // 3) Record taps for labeled input terminals connected to a producer net
        for (CircuitModel.ComponentData comp : controlComponents) {
            int[] layout = getTerminalLayout(comp);
            if (layout != null && layout[0] > 0) {
                for (int i = 0; i < layout[0]; i++) {
                    String inputLabel = getInputTerminalCustomLabel(comp, i);
                    if (inputLabel != null) {
                        int[] pt = terminalPoint(comp, i, -1, layout[2]);
                        Object[] producer = producerByNode.get(controlWireNets.netKey(pt[0], pt[1]));
                        if (producer != null && usedTapNames.add(inputLabel)) {
                            signalTaps.add(new SignalTap(inputLabel, (AbstractControlCalculatable) producer[0], (Integer) producer[1]));
                        }
                    }
                }
            }
        }

        // 4) Export GOTO tags as SignalTaps and warn on orphaned FROM tags
        for (CircuitModel.ComponentData comp : controlComponents) {
            if (comp.getType() == TYP_GOTO) {
                String tag = signalTagOf(comp);
                if (tag != null) {
                    int[] pt = terminalPoint(comp, 0, -1, 2);
                    Object[] producer = producerByNode.get(controlWireNets.netKey(pt[0], pt[1]));
                    if (producer != null && usedTapNames.add(tag)) {
                        signalTaps.add(new SignalTap(tag, (AbstractControlCalculatable) producer[0], (Integer) producer[1]));
                    }
                }
            } else if (comp.getType() == TYP_FROM) {
                String tag = signalTagOf(comp);
                if (tag != null) {
                    int[] pt = terminalPoint(comp, -1, 0, 2);
                    if (producerByNode.get(controlWireNets.netKey(pt[0], pt[1])) == null) {
                        String msg = "DRC_UNRESOLVED_SIGNAL: Signal From '" + comp.getName()
                                + "' references tag '" + tag + "' which has no driver (reads 0)";
                        warnings.add(msg);
                        LOGGER.warn("{}", msg);
                    }
                }
            }
        }

        return new ControlCoupling(topologicalOrder(calculatorByComp, extraDeps), gateDrives, probes,
                signalTaps, warnings, viewMotorProbes, encoderBindings, mechanicalLoadBindings);
    }

    private static ViewMotorProbe buildViewMotorProbe(CircuitModel.ComponentData comp,
                                                        AbstractControlCalculatable holder) {
        String[] ps = comp.getParameterStrings();
        if (ps == null || ps.length == 0 || ps[0] == null || ps[0].isBlank()) {
            return null;
        }
        String raw = ps[0].trim();
        while (raw.startsWith("/")) {
            raw = raw.substring(1);
        }
        // Classic format: "PMSM.1.isa [A]" or "PMSM.1.n [rpm]" or "PMSM.1.theta [rad]"
        int lastDot = raw.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= raw.length() - 1) {
            return null;
        }
        String machineName = raw.substring(0, lastDot).trim();
        String suffix = raw.substring(lastDot + 1).trim();
        String signalKey = switch (suffix) {
            case "isa [A]", "ia" -> "ia";
            case "isb [A]", "ib" -> "ib";
            case "isc [A]", "ic" -> "ic";
            case "omega", "omega_m" -> "omega_m";
            case "n [rpm]", "n_rpm" -> "n_rpm";
            case "theta [rad]", "theta_m" -> "theta_m";
            case "theta_e" -> "theta_e";
            case "Tel [Nm]", "Te" -> "Te";
            case "Tload" -> "Tload";
            case "id" -> "id";
            case "iq" -> "iq";
            default -> suffix;
        };
        return new ViewMotorProbe(machineName, signalKey, displayName(comp), holder);
    }

    /** Output terminal label ({@code labelEndKnoten}) or the block name fallback. */
    private static String outputLabel(CircuitModel.ComponentData comp) {
        String[] yLabels = comp.getTerminalYLabels();
        if (yLabels.length > 0 && yLabels[0] != null) {
            String label = yLabels[0].trim();
            if (!label.isEmpty() && !label.equals("NIX_NIX_NIX")) {
                return label;
            }
        }
        return displayName(comp);
    }

    private static GateCalculator gate0(CircuitModel.ComponentData comp,
                                        Map<String, AbstractControlCalculatable> calculatorByComp) {
        return (GateCalculator) calculatorByComp.get(keyOf(comp));
    }

    /**
     * Resolves the power element a control block couples to: uid coupling
     * ({@code coupledReferenceID}) or coupled component name
     * ({@code parameterString[0]}, the classic GUI fallback).
     */
    private static Integer resolveCoupledElementIndex(CircuitModel.ComponentData comp,
                                                      CircuitModel model, CircuitNetlist netlist,
                                                      Map<Long, Integer> elementIndexByUid) {
        String[] measured = comp.getParameterStrings();
        if (measured != null && measured.length > 0) {
            String target = measured[0] == null ? "" : measured[0].trim();
            if (target.startsWith("/")) {
                target = target.substring(1);
            }
            if (!target.isEmpty() && !target.equalsIgnoreCase("NIX_NIX_NIX")) {
                Integer byName = elementIndexByName(model, netlist, target);
                if (byName != null) {
                    return byName;
                }
            }
        }
        if (comp.getCoupledReferenceID() != 0) {
            Integer byUid = elementIndexByUid.get(comp.getCoupledReferenceID());
            if (byUid != null) {
                return byUid;
            }
        }
        Object coupledParam = comp.getParameters().get("coupledComponent");
        if (coupledParam != null) {
            String target = coupledParam.toString().trim();
            if (target.startsWith("/")) {
                target = target.substring(1);
            }
            if (!target.isEmpty() && !target.equalsIgnoreCase("NIX_NIX_NIX")) {
                Integer byName = elementIndexByName(model, netlist, target);
                if (byName != null) {
                    return byName;
                }
            }
        }
        return null;
    }

    /**
     * Resolves a measurement block to its power-domain target: uid coupling,
     * coupled component name ({@code parameterString[0]}), or for voltmeters
     * the measured node-label pair ({@code parameterString[0..1]}).
     */
    private static Probe buildProbe(CircuitModel.ComponentData comp,
                                    AbstractControlCalculatable calculator,
                                    Map<Long, Integer> elementIndexByUid,
                                    CircuitModel model, CircuitNetlist netlist,
                                    List<String> warnings) {
        boolean current = isCurrentProbe(comp.getType());
        String name = outputLabel(comp);
        String compName = comp.getName() != null ? comp.getName().trim() : "";
        Integer coupled = resolveCoupledElementIndex(comp, model, netlist, elementIndexByUid);
        if (current) {
            if (coupled != null) {
                return new Probe(coupled, true, name, compName, calculator, -1, -1);
            }
            return null;
        }
        if (coupled != null) {
            return new Probe(coupled, false, name, compName, calculator, -1, -1);
        }
        String[] measured = comp.getParameterStrings() != null
                ? comp.getParameterStrings() : new String[0];
        if (measured.length < 2) {
            Object nA = comp.getParameters().get("nodeA");
            Object nB = comp.getParameters().get("nodeB");
            if (nA != null && nB != null) {
                measured = new String[]{nA.toString(), nB.toString()};
            }
        }
        if (measured.length >= 2) {
            if (isUnconnectedLabel(measured[0]) && isUnconnectedLabel(measured[1])) {
                warnings.add("DRC_PROBE_ERROR: Voltmeter '" + comp.getName()
                        + "' is not connected to any circuit node (both terminals unconnected) — reads 0V");
                return new Probe(-1, false, name, compName, calculator, 0, 0);
            }
            int nodeX = nodeForLabel(netlist, measured[0]);
            int nodeY = nodeForLabel(netlist, measured[1]);
            if (nodeX < 0 || nodeY < 0) {
                String bad = nodeX < 0 ? measured[0] : measured[1];
                warnings.add("DRC_PROBE_ERROR: Voltmeter '" + comp.getName() + "' references unknown node label '"
                        + bareLabel(bad) + "' — treated as ground, so it reads 0");
                return new Probe(-1, false, name, compName, calculator,
                        Math.max(nodeX, 0), Math.max(nodeY, 0));
            }
            return new Probe(-1, false, name, compName, calculator, nodeX, nodeY);
        }
        return null;
    }

    private static boolean isUnconnectedLabel(String label) {
        if (label == null) return true;
        String t = label.trim();
        return t.isEmpty() || t.equals("NIX_NIX_NIX") || t.equals("/NIX_NIX_NIX") || t.equalsIgnoreCase("NIX");
    }

    private static int nodeForLabel(CircuitNetlist netlist, String label) {
        if (netlist == null || label == null) {
            return 0;
        }
        String trimmed = label.trim();
        if (trimmed.isEmpty() || trimmed.equals("NIX_NIX_NIX")) {
            return 0;
        }
        // .ipes writes labels with a leading '/' (parameterString[] /V_in/0/0)
        // while the label resolver keys them bare, so a verbatim lookup always
        // missed and every voltmeter probed 0-0. Prefer the bare form, keep the
        // raw form as fallback for labels genuinely stored with the slash.
        String bare = bareLabel(trimmed);
        if (bare.isEmpty() || bare.equals("0") || bare.equalsIgnoreCase("gnd") || bare.equalsIgnoreCase("ground")) {
            return 0;
        }
        int index = netlist.getLabelResolver().getIndex(bare);
        if (index < 0 && !bare.equals(trimmed)) {
            index = netlist.getLabelResolver().getIndex(trimmed);
        }
        // -1 marks an unknown label so the caller can warn; ground and unset
        // sentinels stay 0 by design.
        return index;
    }

    /** Leading-'/' classic label token ("/V_in") → bare form ("V_in"). */
    private static String bareLabel(String label) {
        String trimmed = label.trim();
        return trimmed.startsWith("/") ? trimmed.substring(1).trim() : trimmed;
    }

    private static Integer elementIndexByName(CircuitModel model, CircuitNetlist netlist, String name) {
        if (model == null || netlist == null || name == null) {
            return null;
        }
        int byNetlistName = netlist.indexOfElementName(name);
        if (byNetlistName >= 0) {
            return byNetlistName;
        }
        for (CircuitModel.ComponentData comp : model.getAllComponents()) {
            if (name.equals(comp.getName())) {
                int index = netlist.indexOfUid(comp.getUniqueObjectIdentifier());
                return index >= 0 ? index : null;
            }
        }
        return null;
    }

    /**
     * Resolves the typ-88 library path: new circuits carry it in the
     * 'libraryPath' parameter; classic circuits store the selected library
     * name in 'nativeCLibrary' and the candidate paths (';'-separated) in
     * 'nativeCLibraries'.
     */
    private static String nativeLibraryPath(CircuitModel.ComponentData comp) {
        String direct = getStringParam(comp, "libraryPath", "");
        if (!direct.isBlank()) {
            return direct;
        }
        String selected = getStringParam(comp, "nativeCLibrary", "");
        String candidates = getStringParam(comp, "nativeCLibraries", "");
        if (selected.isBlank() || candidates.isBlank()) {
            return "";
        }
        for (String candidate : candidates.split(";")) {
            if (candidate.isBlank()) {
                continue;
            }
            String fileName = candidate.replace('\\', '/');
            int slash = fileName.lastIndexOf('/');
            if (slash >= 0) {
                fileName = fileName.substring(slash + 1);
            }
            if (fileName.equals(selected)) {
                return candidate;
            }
        }
        // fall back to the selected name itself (classic behavior: it may be
        // a bare file name resolved against the working directory)
        return selected;
    }

    public static int[] getTerminalLayout(CircuitModel.ComponentData comp) {
        if (comp.getType() == TYP_NATIVE_C) {
            // classic NativeC defaults: 3 inputs, 2 outputs
            int numIn = getIntParam(comp, "anzXIN", -1);
            int numOut = getIntParam(comp, "anzYOUT", -1);
            if (numIn < 0) {
                String[] xLabels = comp.getRawTerminalXLabels();
                numIn = (xLabels != null && xLabels.length > 0) ? xLabels.length : 3;
            }
            if (numOut < 0) {
                String[] yLabels = comp.getRawTerminalYLabels();
                numOut = (yLabels != null && yLabels.length > 0) ? yLabels.length : 2;
            }
            ControlBlockConfig cfg = parseBlockConfig(comp);
            return new int[]{Math.max(0, numIn), Math.max(1, numOut), cfg.resolvedHalfWidth()};
        }
        if (comp.getType() == TYP_JAVA_FUNCTION || comp.getType() == TYP_SCRIPT) {
            int numIn = getIntParam(comp, "anzXIN", -1);
            if (numIn < 0) {
                numIn = getIntParam(comp, "numberInputTerminals", -1);
            }
            if (numIn < 0) {
                String[] xLabels = comp.getRawTerminalXLabels();
                numIn = (xLabels != null && xLabels.length > 0) ? xLabels.length : 1;
            }

            int numOut = getIntParam(comp, "anzYOUT", -1);
            if (numOut < 0) {
                numOut = getIntParam(comp, "numberOutputTerminals", -1);
            }
            if (numOut < 0) {
                String[] yLabels = comp.getRawTerminalYLabels();
                numOut = (yLabels != null && yLabels.length > 0) ? yLabels.length : 1;
            }
            ControlBlockConfig cfg = parseBlockConfig(comp);
            return new int[]{Math.max(0, numIn), Math.max(1, numOut), cfg.resolvedHalfWidth()};
        }
        return TERMINALS_BY_TYPE.get(comp.getType());
    }

    private static ControlBlockConfig parseBlockConfig(CircuitModel.ComponentData comp) {
        String json = getStringParam(comp, ControlBlockConfig.NAMED_PARAM_KEY, "");
        return ControlBlockConfig.fromJson(json);
    }

    private static double getDoubleParam(CircuitModel.ComponentData comp, String key, double def) {
        Object v = comp.getParameters().get(key);
        if (v instanceof Number n && Double.isFinite(n.doubleValue())) {
            return n.doubleValue();
        }
        return def;
    }

    private static int getIntParam(CircuitModel.ComponentData comp, String key, int def) {
        Object v = comp.getParameters().get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        return def;
    }

    private static String getStringParam(CircuitModel.ComponentData comp, String key, String def) {
        Object v = comp.getParameters().get(key);
        if (v instanceof String s) {
            return s;
        }
        return def;
    }

    private static AbstractControlCalculatable createCalculator(
            CircuitModel.ComponentData comp, CircuitModel model) {
        if (comp.getType() == 70) {
            // Text annotation box in schematic — purely decorative
            return null;
        }
        int[] layout = getTerminalLayout(comp);
        if (layout == null) {
            LOGGER.warn("Control block '{}' has unsupported typ {} - skipped",
                    comp.getName(), comp.getType());
            return null;
        }
        if (comp.getType() == TYP_NATIVE_C) {
            String circuitFilePath = model != null ? model.getFilePath() : null;
            String nativeLibraryDir = model != null ? model.getNativeLibraryDir() : null;
            double[] np = comp.getRawParameters();
            CLibraryCalculator.ScheduleConfig sched = new CLibraryCalculator.ScheduleConfig(
                    getIntParam(comp, "execMode", (int) Math.round(paramOrDefault(np, 3, 0.0))),
                    getDoubleParam(comp, "ctrlFreqHz", paramOrDefault(np, 4, 0.0)),
                    getIntParam(comp, "triggerDivider", (int) Math.round(paramOrDefault(np, 5, 1.0))),
                    getIntParam(comp, "pipelineDelaySteps", (int) Math.round(paramOrDefault(np, 6, 0.0))),
                    getIntParam(comp, "slowTaskMode", (int) Math.round(paramOrDefault(np, 7, 0.0))),
                    getDoubleParam(comp, "slowFreqHz", paramOrDefault(np, 8, 0.0)),
                    getIntParam(comp, "slowDividerM", (int) Math.round(paramOrDefault(np, 9, 1.0))));
            CLibraryCalculator nativeC = new CLibraryCalculator(layout[0], layout[1], nativeLibraryPath(comp),
                    circuitFilePath, nativeLibraryDir, sched, parseBlockConfig(comp));
            nativeC.setBlockName(comp.getName());
            Map<String, Double> paramOverrides = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : comp.getParameters().entrySet()) {
                String k = entry.getKey();
                if (k != null && k.startsWith(CLibraryCalculator.PARAM_OVERRIDE_PREFIX)
                        && entry.getValue() instanceof Number n && Double.isFinite(n.doubleValue())) {
                    paramOverrides.put(k.substring(CLibraryCalculator.PARAM_OVERRIDE_PREFIX.length()),
                            n.doubleValue());
                }
            }
            if (!paramOverrides.isEmpty()) {
                nativeC.setParameterOverrides(paramOverrides);
            }
            return nativeC;
        }
        if (comp.getType() == TYP_JAVA_FUNCTION || comp.getType() == TYP_SCRIPT) {
            String sourceCode = getStringParam(comp, "sourceCode", "");
            String staticCode = getStringParam(comp, "staticCode", "");
            String staticVariables = getStringParam(comp, "staticVariables", "");
            ScriptBlockCalculator script = new ScriptBlockCalculator(
                    layout[0], layout[1], sourceCode, staticCode, staticVariables,
                    parseBlockConfig(comp), comp.getTerminalXLabels(), comp.getTerminalYLabels());
            script.setBlockName(comp.getName());
            Map<String, Double> varOverrides = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : comp.getParameters().entrySet()) {
                String k = entry.getKey();
                if (k != null && k.startsWith(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX)
                        && entry.getValue() instanceof Number n) {
                    varOverrides.put(k.substring(ScriptBlockCalculator.VAR_OVERRIDE_PREFIX.length()),
                            n.doubleValue());
                }
            }
            if (!varOverrides.isEmpty()) {
                script.setInitialVariableOverrides(varOverrides);
            }
            return script;
        }
        double[] params = comp.getRawParameters();
        return switch (comp.getType()) {
            case TYP_PWM_3PH -> new PwmThreePhaseCalculator(
                    paramOrDefault(params, 0, 10_000.0),
                    (int) Math.round(paramOrDefault(params, 1, 0.0)),
                    paramOrDefault(params, 2, 1.0e-6),
                    (int) Math.round(paramOrDefault(params, 3, 0.0)),
                    paramOrDefault(params, 4, 0.0),
                    (int) Math.round(paramOrDefault(params, 5, 1.0)),
                    (int) Math.round(paramOrDefault(params, 6, 0.0)),
                    paramOrDefault(params, 7, 0.75),
                    (int) Math.round(paramOrDefault(params, 8, 0.0)),
                    (int) Math.round(paramOrDefault(params, 9, 0.0)));
            case TYP_FLUX_OBSERVER -> new FluxObserverCalculator(
                    (int) Math.round(paramOrDefault(params, 0, 0.0)),
                    paramOrDefault(params, 1, 0.285),
                    paramOrDefault(params, 2, 1.5e-3),
                    paramOrDefault(params, 3, 0.045),
                    paramOrDefault(params, 4, 4.0),
                    paramOrDefault(params, 5, 50000.0),
                    paramOrDefault(params, 6, 24.0),
                    (int) Math.round(paramOrDefault(params, 7, 0.0)),
                    paramOrDefault(params, 8, 0.0),
                    paramOrDefault(params, 9, 500.0),
                    paramOrDefault(params, 10, FluxObserverCalculator.DEFAULT_LR_LM_RATIO));
            case TYP_MECH_LOAD -> MechanicalLoadCalculator.fromParameters(params);
            case TYP_SVPWM_DUTY -> new SvpwmDutyCalculator(
                    (int) Math.round(paramOrDefault(params, 0, 0.0)),
                    (int) Math.round(paramOrDefault(params, 1, 0.0)),
                    paramOrDefault(params, 2, 1.0));
            case TYP_RAMP_LIMIT -> new RampLimiterCalculator(
                    paramOrDefault(params, 0, 1000.0),
                    paramOrDefault(params, 1, 0.0),
                    paramOrDefault(params, 2, 0.0));
            case TYP_ADC_SENSOR -> new AdcSensorCalculator(
                    (int) Math.round(paramOrDefault(params, 0, 12.0)),
                    (int) Math.round(paramOrDefault(params, 1, 0.0)),
                    paramOrDefault(params, 2, -50.0),
                    paramOrDefault(params, 3, 50.0),
                    paramOrDefault(params, 4, 0.0),
                    paramOrDefault(params, 5, 0.0),
                    paramOrDefault(params, 6, 0.0),
                    paramOrDefault(params, 7, 0.0),
                    paramOrDefault(params, 8, 1.0) > 0.5,
                    (long) Math.round(paramOrDefault(params, 9, 42.0)));
            case TYP_ENCODER -> new EncoderCalculator(
                    (int) Math.round(paramOrDefault(params, 0, 0.0)),
                    (int) Math.round(paramOrDefault(params, 1, 1024.0)),
                    (int) Math.round(paramOrDefault(params, 2, 4.0)),
                    (int) Math.round(paramOrDefault(params, 3, 1.0)),
                    paramOrDefault(params, 4, 0.0),
                    paramOrDefault(params, 5, 0.0),
                    (int) Math.round(paramOrDefault(params, 6, 2.0)),
                    (int) Math.round(paramOrDefault(params, 7, 14.0)),
                    paramOrDefault(params, 8, 0.0),
                    (int) Math.round(paramOrDefault(params, 9, 0.0)),
                    paramOrDefault(params, 10, 1.0) > 0.5,
                    paramOrDefault(params, 11, 0.0) > 0.5);
            case TYP_LEGACY_VIEWMOT -> new AbstractControlCalculatable(0, 1) {
                @Override
                public void calculateYOUT(final double deltaT) {
                    // Value pushed directly from MachineRuntime each step.
                }
            };
            case TYP_CONSTANT -> new ConstantCalculator(paramOrDefault(params, 0, 1.0));
            case TYP_SIGNAL_SOURCE -> createSignalSource(params);
            case TYP_GATE -> new GateCalculator();
            // measurement blocks hold their output; the engine writes it each step
            case TYP_VOLTMETER, TYP_AMMETER -> new ConstantCalculator(0);
            // scopes only display; nothing to calculate headlessly
            case TYP_SCOPE -> null;
            // --- web catalog range (CircuitTypCore CTRL_*) ---
            case TYP_GATE_WEB -> new GateCalculator();
            case TYP_VOLT_WEB, TYP_AMP_WEB -> new ConstantCalculator(0);
            case TYP_SCOPE_WEB -> null;
            case TYP_SIGNAL_WEB -> createSignalSource(params);
            case TYP_CONSTANT_WEB -> new ConstantCalculator(paramOrDefault(params, CONSTANT_VALUE, 1.0));
            case TYP_GAIN -> new GainCalculator(paramOrDefault(params, GAIN_FACTOR, 1.0));
            case TYP_PI -> createPiCalculator(params);
            case TYP_PT1 -> createPt1Calculator(params);
            case TYP_INTEGRATOR -> createIntegrator(params);
            case TYP_COMPARATOR -> new GreaterThanCalculator();
            case TYP_AND, TYP_LEGACY_AND -> new AndTwoPortCalculator();
            case TYP_OR, TYP_LEGACY_OR -> new OrCalculatorTwoInputs();
            case TYP_NOT, TYP_LEGACY_NOT -> new NotCalculator();
            case TYP_SELECTOR -> new SignalSelectorCalculator();
            case TYP_DELAY, TYP_LEGACY_DELAY -> createDelayCalculator(params);
            case TYP_SUB, TYP_LEGACY_SUB -> new SubtractionTwoParameter();
            case TYP_ADD, TYP_LEGACY_ADD -> new AddCalculator();
            case TYP_MUL, TYP_LEGACY_MUL -> new MulCalculator();
            case TYP_DIV, TYP_LEGACY_DIV -> new DivCalculator();
            case TYP_LIMIT, TYP_LEGACY_LIMIT -> createLimitCalculator(params);
            case TYP_ABS, TYP_LEGACY_ABS -> new AbsCalculator();
            case TYP_SQRT, TYP_LEGACY_SQRT -> new SqrtCalculator();
            case TYP_EXP, TYP_LEGACY_EXP -> new ExpCalculator();
            case TYP_LN, TYP_LEGACY_LN -> new LnCalculator();
            case TYP_SIN, TYP_LEGACY_SIN -> new SinCalculator();
            case TYP_COS, TYP_LEGACY_COS -> new CosCalculator();
            case TYP_MIN, TYP_LEGACY_MIN -> new MinCalculatorTwoInputs();
            case TYP_MAX, TYP_LEGACY_MAX -> new MaxCalculatorTwoInputs();
            case TYP_HYS, TYP_LEGACY_HYS -> createHysteresisCalculator(params);
            case TYP_PT2, TYP_LEGACY_PT2 -> createPt2Calculator(params);
            case TYP_PD, TYP_LEGACY_PD -> createPdCalculator(params);
            case TYP_SAMPLEHOLD, TYP_LEGACY_SAMPLEHOLD -> new SampleHoldCalculator();
            case TYP_TIME, TYP_LEGACY_TIME -> new TimeCalculator();
            case TYP_XOR, TYP_LEGACY_XOR -> new XORCalculator();
            case TYP_GE, TYP_LEGACY_GE -> new GreaterEqualCalculator();
            case TYP_DEADTIME -> createDeadTimeCalculator(params);
            case TYP_ASIN, TYP_LEGACY_ASIN -> new ASinCalculator();
            case TYP_ACOS, TYP_LEGACY_ACOS -> new ACosCalculator();
            case TYP_TAN, TYP_LEGACY_TAN -> new TanCalculator();
            case TYP_ATAN, TYP_LEGACY_ATAN -> new ATanCalculator();
            case TYP_SQR, TYP_LEGACY_SQR -> new SquareCalculator();
            case TYP_POW, TYP_LEGACY_POW -> new PowerCalculator();
            case TYP_ROUND, TYP_LEGACY_ROUND -> new RoundCalculator();
            case TYP_SIGN, TYP_LEGACY_SIGN -> new SignumCalculator();
            case TYP_EQ, TYP_LEGACY_EQ -> new EqualCalculatorTwoInputs();
            case TYP_NE, TYP_LEGACY_NE -> new NotEqualCalculator();
            case TYP_COUNTER, TYP_LEGACY_COUNTER -> new CounterCalculatable();
            case TYP_ABCDQ, TYP_LEGACY_ABCDQ -> new ABCDQCalculator();
            case TYP_DQABC, TYP_LEGACY_DQABC -> new DQABCDCalculator();
            case TYP_THYR_CTRL, TYP_LEGACY_THYR_CTRL -> createThyristorControl(params);
            case TYP_PMSM_CONTROL, TYP_LEGACY_PMSM_CONTROL -> new PmsmControlCalculator();
            case TYP_PMSM_MODULATOR, TYP_LEGACY_PMSM_MODULATOR -> new PmsmModulatorCalculator();
            case TYP_DEMUX, TYP_LEGACY_DEMUX -> new DemuxCalculator(layout[1]);
            case TYP_SPACE_VECTOR, TYP_LEGACY_SPACE_VECTOR -> null;
            case TYP_SDFT, TYP_LEGACY_SDFT -> createSdft(params);
            case TYP_SPARSEMATRIX, TYP_LEGACY_SPARSEMATRIX -> new SparseMatrixCalculator();
            case TYP_LEGACY_GAIN -> new GainCalculator(paramOrDefault(params, GAIN_FACTOR, 1.0));
            case TYP_LEGACY_PT1 -> createPt1Calculator(params);
            case TYP_LEGACY_PI -> createPiCalculator(params);
            case TYP_LEGACY_GT -> new GreaterThanCalculator();
            case TYP_LEGACY_INT -> createIntegrator(params);
            default -> null;
        };
    }

    private static AbstractControlCalculatable createThyristorControl(double[] params) {
        double onTime = param(params, 0);
        if (onTime <= 0.0) {
            onTime = 4e-3;
        }
        double initFreq = param(params, 1);
        if (initFreq <= 0.0) {
            initFreq = 50.0;
        }
        double phaseShift = param(params, 2);
        if (phaseShift == 0.0 && (params == null || params.length <= 2)) {
            phaseShift = 30.0;
        }
        return new ThyristorControlCalculator(phaseShift, initFreq, onTime);
    }

    private static AbstractControlCalculatable createSdft(double[] params) {
        double avgSpan = param(params, 0);
        if (avgSpan <= 0.0) {
            avgSpan = 0.02;
        }
        double freq = param(params, 1);
        if (freq <= 0.0) {
            freq = 50.0;
        }
        List<FrequencyDataCore> freqData = List.of(new FrequencyDataCore(freq, OutputDataType.ABS));
        return new SlidingDFTCalculator(1, avgSpan, freqData);
    }

    private static AbstractControlCalculatable createLimitCalculator(double[] params) {
        double min = params != null && params.length > 0 ? params[0] : -1.0;
        double max = params != null && params.length > 1 ? params[1] : 1.0;
        if (min >= max) {
            min = -1.0;
            max = 1.0;
        }
        return new LimitCalculatorInternal(min, max);
    }

    private static AbstractControlCalculatable createHysteresisCalculator(double[] params) {
        double h = param(params, 0);
        if (h <= 0.0) {
            h = 0.1;
        }
        return new HysteresisCalculatorInternal(h);
    }

    private static AbstractControlCalculatable createPt2Calculator(double[] params) {
        double tau = param(params, 0);
        if (tau <= 0.0) {
            tau = 0.001;
        }
        double gain = params != null && params.length > 1 ? params[1] : 1.0;
        return new PT2Calculator(tau, gain);
    }

    private static AbstractControlCalculatable createPdCalculator(double[] params) {
        double gain = param(params, 0);
        if (gain == 0.0 && (params == null || params.length == 0)) {
            gain = 1.0;
        }
        return new PDCalculator(gain);
    }

    private static AbstractControlCalculatable createDeadTimeCalculator(double[] params) {
        double tDead = param(params, 0);
        if (tDead <= 0.0 && (params == null || params.length == 0)) {
            tDead = 200e-9;
        }
        return new DeadTimeCalculator(tDead);
    }

    private static AbstractControlCalculatable createPt1Calculator(double[] params) {
        double tau = paramOrDefault(params, PT1_TIME_CONSTANT, 0.001);
        if (tau <= 0.0) {
            tau = 0.001;
        }
        return new PT1Calculator(tau, PT1_DC_GAIN);
    }

    /**
     * Creates the CTRL_PI calculator from its web catalog slots. The block
     * implements the series form {@code y = Kp·(x + (1/Ti)·∫x dt)}: slot 0
     * carries Kp, slot 1 the integration time Ti in seconds. A non-positive
     * Ti degrades the block to pure proportional action.
     */
    private static AbstractControlCalculatable createPiCalculator(double[] params) {
        double proportionalGain = paramOrDefault(params, PI_PROPORTIONAL_GAIN, 1.0);
        double integrationTime = paramOrDefault(params, PI_INTEGRATION_TIME, 0.01);
        double integralGain = integrationTime > 0.0 ? proportionalGain / integrationTime : 0.0;
        double yMin = paramOrDefault(params, 2, 0.0);
        double yMax = paramOrDefault(params, 3, 0.0);
        boolean hasLimits = Double.isFinite(yMin) && Double.isFinite(yMax) && yMax > yMin;
        if (!hasLimits && paramOrDefault(params, 5, 0.0) <= 0.0) {
            return new PICalculator(proportionalGain, integralGain);
        }
        int awRaw = (int) Math.round(paramOrDefault(params, 4, hasLimits ? 1.0 : 0.0));
        // 0=off, 1=conditional-integration clamp, 2=legacy back-calculation request
        // (unsupported -> treated as off).
        int antiWindup = awRaw == 1 ? PICalculator.ANTI_WINDUP_CLAMP : PICalculator.ANTI_WINDUP_NONE;
        double sampleFreqHz = paramOrDefault(params, 5, 0.0);
        return new PICalculator(proportionalGain, integralGain, yMin, yMax, antiWindup, sampleFreqHz);
    }

    /**
     * Creates the CTRL_INTEGRATOR calculator: {@code G(s) = 1/s} with the
     * initial state from slot 0 and no limiting. Input 1 is the optional
     * reset (a value &ge; 1 resets the state); unwired resets stay 0.
     */
    private static AbstractControlCalculatable createIntegrator(double[] params) {
        return new IntegratorCalculation(INTEGRATOR_GAIN, param(params, INTEGRATOR_INITIAL_VALUE),
                -UNLIMITED_INTEGRATOR_BOUND, UNLIMITED_INTEGRATOR_BOUND);
    }

    /** Creates the CTRL_DELAY calculator, degrading invalid delay times to a zero source. */
    private static AbstractControlCalculatable createDelayCalculator(double[] params) {
        try {
            return new DelayCalculator(paramOrDefault(params, DELAY_TIME, 0.001));
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid delay time: {}", e.getMessage());
            return new ConstantCalculator(0);
        }
    }

    private static AbstractControlCalculatable createSignalSource(double[] params) {
        int sourceType = (int) paramOrDefault(params, SIGNAL_SOURCE_TYPE, SOURCE_RECTANGLE);
        if (sourceType == 0) {
            sourceType = SOURCE_RECTANGLE;
        }
        double amplitude = paramOrDefault(params, SIGNAL_AMPLITUDE, 1.0);
        double frequency = paramOrDefault(params, SIGNAL_FREQUENCY, 100000.0);
        if (frequency <= 0.0) {
            frequency = 100000.0;
        }
        double offset = param(params, SIGNAL_DC_OFFSET);
        double phase = param(params, SIGNAL_PHASE_RADIANS);
        double duty = paramOrDefault(params, SIGNAL_DUTY, 0.5);
        if (duty <= 0.0 || duty >= 1.0) {
            duty = 0.5;
        }
        try {
            return switch (sourceType) {
                case SOURCE_SINUS -> new SignalCalculatorSinus(0, amplitude, frequency, phase, offset, duty);
                case SOURCE_TRIANGLE -> new SignalCalculatorTriangle(0, amplitude, frequency, phase, offset, duty);
                case SOURCE_RECTANGLE -> new SignalCalculatorRectangle(0, amplitude, frequency, phase, offset, duty);
                case SOURCE_RANDOM -> new SignalCalculatorRandom();
                // unknown source types degrade to a constant offset signal
                default -> new ConstantCalculator(amplitude + offset);
            };
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Invalid signal source parameters: {}", e.getMessage());
            return new ConstantCalculator(0);
        }
    }

    private static Map<String, Object[]> wireInputs(List<CircuitModel.ComponentData> controlComponents,
                                                    Map<String, AbstractControlCalculatable> calculatorByComp,
                                                    ControlWireNets wireNets,
                                                    List<String> warnings) {
        // producer map: signal node -> (calculator, output index)
        Map<String, Object[]> producerByNode = new HashMap<>();
        Map<String, String> producerNameByNode = new HashMap<>();
        for (CircuitModel.ComponentData comp : controlComponents) {
            int[] layout = getTerminalLayout(comp);
            AbstractControlCalculatable calculator = calculatorByComp.get(keyOf(comp));
            if (layout == null || calculator == null || layout[1] == 0) {
                continue;
            }
            for (int j = 0; j < layout[1]; j++) {
                int[] point = terminalPoint(comp, -1, j, layout[2]);
                String netKey = wireNets.netKey(point[0], point[1]);
                String myName = displayName(comp) + (layout[1] > 1 ? ("[" + j + "]") : "");
                Object[] existing = producerByNode.putIfAbsent(netKey, new Object[]{calculator, j});
                if (existing == null) {
                    producerNameByNode.put(netKey, myName);
                } else if (existing[0] != calculator || !Integer.valueOf(j).equals(existing[1])) {
                    String otherName = producerNameByNode.getOrDefault(netKey, "<unknown>");
                    String msg = "CONTROL_WIRE_SHORT: Control outputs '" + otherName + "' and '" + myName
                            + "' are shorted on the same control net";
                    warnings.add(msg);
                    LOGGER.warn("{}", msg);
                }
            }
        }

        for (CircuitModel.ComponentData comp : controlComponents) {
            int[] layout = getTerminalLayout(comp);
            AbstractControlCalculatable calculator = calculatorByComp.get(keyOf(comp));
            if (layout == null || calculator == null || layout[0] == 0) {
                continue;
            }
            for (int i = 0; i < layout[0]; i++) {
                int[] point = terminalPoint(comp, i, -1, layout[2]);
                Object[] producer = producerByNode.get(wireNets.netKey(point[0], point[1]));
                if (producer != null) {
                    try {
                        calculator.setInputSignal(i, (AbstractControlCalculatable) producer[0],
                                (Integer) producer[1]);
                    } catch (Exception e) {
                        LOGGER.warn("Input {} of '{}' already connected", i, comp.getName());
                    }
                } else {
                    calculator.checkInputWithoutConnectionAndFill(i);
                }
            }
        }
        return producerByNode;
    }

    private static Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> wireTaskTriggers(
            List<CircuitModel.ComponentData> controlComponents,
            Map<String, AbstractControlCalculatable> calculatorByComp,
            Map<String, Object[]> producerByNode,
            ControlWireNets wireNets) {
        Map<String, AbstractControlCalculatable> byName = new HashMap<>();
        for (CircuitModel.ComponentData comp : controlComponents) {
            AbstractControlCalculatable calc = calculatorByComp.get(keyOf(comp));
            if (calc != null && comp.getName() != null && !comp.getName().isBlank()) {
                byName.put(comp.getName().toLowerCase(Locale.ROOT), calc);
            }
        }
        Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> extraDeps = new HashMap<>();
        for (CircuitModel.ComponentData comp : controlComponents) {
            AbstractControlCalculatable calc = calculatorByComp.get(keyOf(comp));
            ControlTaskScheduler scheduler = null;
            if (calc instanceof ScriptBlockCalculator sc) {
                scheduler = sc.getScheduler();
            } else if (calc instanceof CLibraryCalculator cc) {
                scheduler = cc.getScheduler();
            }
            if (scheduler == null || scheduler.isEmpty()) {
                continue;
            }
            for (ControlTaskScheduler.TaskSlot slot : scheduler.slots()) {
                ControlBlockConfig.TaskConfig tCfg = slot.config;
                if (ControlBlockConfig.TRIGGER_PWM_EVENT.equals(tCfg.triggerMode())
                        && !tCfg.pwmBlock().isEmpty()) {
                    AbstractControlCalculatable src = byName.get(tCfg.pwmBlock().toLowerCase(Locale.ROOT));
                    if (src instanceof PwmCarrierSource carrier) {
                        scheduler.bindPwmSource(tCfg.pwmBlock(), carrier);
                        if (src != calc) {
                            extraDeps.computeIfAbsent(src, k -> new ArrayList<>()).add(calc);
                        }
                    }
                } else if (ControlBlockConfig.TRIGGER_SIGNAL_EDGE.equals(tCfg.triggerMode())
                        && !tCfg.triggerSignal().isEmpty()) {
                    Object[] prod = producerByNode.get("LABEL:" + tCfg.triggerSignal().toUpperCase(Locale.ROOT));
                    if (prod == null) {
                        AbstractControlCalculatable srcByName =
                                byName.get(tCfg.triggerSignal().toLowerCase(Locale.ROOT));
                        if (srcByName != null && srcByName._outputSignal != null
                                && srcByName._outputSignal.length > 0) {
                            prod = new Object[]{srcByName, 0};
                        }
                    }
                    if (prod != null) {
                        AbstractControlCalculatable prodCalc = (AbstractControlCalculatable) prod[0];
                        int outIdx = (Integer) prod[1];
                        if (prodCalc._outputSignal != null && outIdx >= 0 && outIdx < prodCalc._outputSignal.length) {
                            scheduler.bindSignal(tCfg.triggerSignal(), prodCalc._outputSignal[outIdx]);
                            if (prodCalc != calc) {
                                extraDeps.computeIfAbsent(prodCalc, k -> new ArrayList<>()).add(calc);
                            }
                        }
                    }
                }
            }
        }
        return extraDeps;
    }

    /**
     * Absolute grid point of a control terminal: input {@code i} at rel
     * {@code (-xPos, -i)}, output {@code j} at {@code (xPos, -j)}, mapped through
     * the classic {@code TerminalRelativePosition.getPointFromDirection}.
     */
    private static int[] terminalPoint(CircuitModel.ComponentData comp, int inputIndex, int outputIndex, int xPos) {
        int px = inputIndex >= 0 ? -xPos : xPos;
        int py = inputIndex >= 0 ? -inputIndex : -outputIndex;
        int x = comp.getPosition().length > 0 ? comp.getPosition()[0] : 0;
        int y = comp.getPosition().length > 1 ? comp.getPosition()[1] : 0;
        int orientation = comp.getOrientation() != 0 ? comp.getOrientation() : ComponentTerminals.NORTH_SOUTH;
        int dx;
        int dy;
        switch (orientation) {
            case ComponentTerminals.EAST_WEST -> {
                dx = py;
                dy = px;
            }
            case ComponentTerminals.SOUTH_NORTH -> {
                dx = -px;
                dy = py;
            }
            case ComponentTerminals.WEST_EAST -> {
                dx = -py;
                dy = -px;
            }
            default -> { // NORTH_SOUTH
                dx = px;
                dy = -py;
            }
        }
        return new int[]{x + dx, y + dy};
    }

    /** Kahn topological order over the calculable (non-marker) calculators. */
    private static List<AbstractControlCalculatable> topologicalOrder(
            Map<String, AbstractControlCalculatable> calculatorByComp,
            Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> extraDeps) {
        List<AbstractControlCalculatable> calculable = new ArrayList<>();
        for (AbstractControlCalculatable calc : calculatorByComp.values()) {
            if (!(calc instanceof NotCalculateableMarker)) {
                calculable.add(calc);
            }
        }
        // dependency edges: consumer -> producers read from its input aliases
        Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> producers = new HashMap<>();
        Map<AbstractControlCalculatable, Integer> inDegree = new LinkedHashMap<>();
        for (AbstractControlCalculatable calc : calculable) {
            inDegree.put(calc, 0);
        }
        for (AbstractControlCalculatable consumer : calculable) {
            for (double[] input : consumer._inputSignal) {
                if (input == null) {
                    continue;
                }
                for (AbstractControlCalculatable producer : calculable) {
                    if (producer != consumer && producer._outputSignal != null) {
                        for (double[] output : producer._outputSignal) {
                            if (output == input) {
                                producers.computeIfAbsent(producer, k -> new ArrayList<>()).add(consumer);
                                inDegree.merge(consumer, 1, Integer::sum);
                            }
                        }
                    }
                }
            }
        }
        if (extraDeps != null) {
            for (Map.Entry<AbstractControlCalculatable, List<AbstractControlCalculatable>> e : extraDeps.entrySet()) {
                AbstractControlCalculatable prod = e.getKey();
                if (!inDegree.containsKey(prod)) {
                    continue;
                }
                for (AbstractControlCalculatable consumer : e.getValue()) {
                    if (consumer != prod && inDegree.containsKey(consumer)) {
                        producers.computeIfAbsent(prod, k -> new ArrayList<>()).add(consumer);
                        inDegree.merge(consumer, 1, Integer::sum);
                    }
                }
            }
        }
        Deque<AbstractControlCalculatable> ready = new ArrayDeque<>();
        for (Map.Entry<AbstractControlCalculatable, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        List<AbstractControlCalculatable> ordered = new ArrayList<>(calculable.size());
        Set<AbstractControlCalculatable> placed = new HashSet<>();
        drainReadyQueue(ready, producers, inDegree, placed, ordered);

        // Deterministic cycle-breaking: prioritize time/trigger/sensor roots so e.g.
        // CTRL_PWM_3PH always executes before triggered ADC_SENSOR / NativeC blocks
        // regardless of .ipes declaration order. Only release tier 1 if unplaced nodes
        // remain after releasing tier 0 and draining all newly ready downstream blocks.
        if (ordered.size() < calculable.size()) {
            for (int tier = 0; tier <= 1 && ordered.size() < calculable.size(); tier++) {
                boolean releasedAny = false;
                for (AbstractControlCalculatable calc : calculable) {
                    if (!placed.contains(calc) && cycleBreakTier(calc) == tier) {
                        ready.add(calc);
                        inDegree.put(calc, 0);
                        releasedAny = true;
                    }
                }
                if (releasedAny) {
                    drainReadyQueue(ready, producers, inDegree, placed, ordered);
                }
            }
            // Any residual tight algebraic cycle appends in declaration order
            for (AbstractControlCalculatable calc : calculable) {
                if (placed.add(calc)) {
                    ordered.add(calc);
                }
            }
        }
        return ordered;
    }

    private static void drainReadyQueue(
            Deque<AbstractControlCalculatable> ready,
            Map<AbstractControlCalculatable, List<AbstractControlCalculatable>> producers,
            Map<AbstractControlCalculatable, Integer> inDegree,
            Set<AbstractControlCalculatable> placed,
            List<AbstractControlCalculatable> ordered) {
        while (!ready.isEmpty()) {
            AbstractControlCalculatable calc = ready.poll();
            if (!placed.add(calc)) {
                continue;
            }
            ordered.add(calc);
            for (AbstractControlCalculatable consumer : producers.getOrDefault(calc, List.of())) {
                if (!placed.contains(consumer) && inDegree.merge(consumer, -1, Integer::sum) == 0) {
                    ready.add(consumer);
                }
            }
        }
    }

    /** Priority tier for breaking feedback cycles (0 = peripheral/trigger roots, 1 = sampled/stateful blocks). */
    private static int cycleBreakTier(AbstractControlCalculatable calc) {
        if (calc instanceof PwmThreePhaseCalculator
                || calc instanceof EncoderCalculator
                || calc instanceof TimeCalculator) {
            return 0;
        }
        if (calc instanceof AdcSensorCalculator
                || calc instanceof SampleHoldCalculator
                || calc instanceof DelayCalculator
                || calc instanceof IntegratorCalculation) {
            return 1;
        }
        return 2;
    }

    private static boolean isSwitch(CircuitTypCore type) {
        return type == CircuitTypCore.LK_S || type == CircuitTypCore.LK_IGBT
                || type == CircuitTypCore.LK_MOSFET || type == CircuitTypCore.LK_THYR;
    }

    /** Voltage probe blocks: the classic type 1 and the web catalog CTRL_VOLT. */
    private static boolean isVoltageProbe(int type) {
        return type == TYP_VOLTMETER || type == TYP_VOLT_WEB;
    }

    /** Current probe blocks: the classic type 2 and the web catalog CTRL_AMP. */
    private static boolean isCurrentProbe(int type) {
        return type == TYP_AMMETER || type == TYP_AMP_WEB;
    }

    /** Display-only blocks: the classic scope type 5, the web catalog CTRL_SCOPE, and text annotations (70). */
    private static boolean isDisplayOnlyType(int type) {
        return type == TYP_SCOPE || type == TYP_SCOPE_WEB || type == 70;
    }

    /** Wireless control signal portal flags (GOTO / FROM), handled via net-label union-find. */
    private static boolean isSignalPortalType(int type) {
        return type == TYP_GOTO || type == TYP_FROM;
    }

    /** Resolves the signal tag name of a {@code CTRL_GOTO} or {@code CTRL_FROM} flag block. */
    private static String signalTagOf(CircuitModel.ComponentData comp) {
        String tag = getStringParam(comp, "signalTag", "");
        if (isValidUserLabel(tag)) {
            return bareControlLabel(tag);
        }
        String[] ps = comp.getParameterStrings();
        if (ps != null && ps.length > 0 && isValidUserLabel(ps[0])) {
            return bareControlLabel(ps[0]);
        }
        if (comp.getType() == TYP_GOTO) {
            String[] xl = comp.getRawTerminalXLabels();
            if (xl != null && xl.length > 0 && isValidUserLabel(xl[0])) {
                return bareControlLabel(xl[0]);
            }
        } else if (comp.getType() == TYP_FROM) {
            String[] yl = comp.getRawTerminalYLabels();
            if (yl != null && yl.length > 0 && isValidUserLabel(yl[0])) {
                return bareControlLabel(yl[0]);
            }
        }
        return null;
    }

    private static boolean isValidUserLabel(String label) {
        if (label == null) {
            return false;
        }
        String trimmed = label.trim();
        return !trimmed.isEmpty() && !trimmed.equals("NIX_NIX_NIX");
    }

    private static String bareControlLabel(String rawLabel) {
        if (rawLabel == null) {
            return "";
        }
        String trimmed = rawLabel.trim();
        while (trimmed.startsWith("/") && trimmed.length() > 1) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed;
    }

    private static String getOutputTerminalCustomLabel(CircuitModel.ComponentData comp, int j) {
        String dispName = displayName(comp);
        String[] raw = comp.getRawTerminalYLabels();
        if (raw != null && j < raw.length && isValidUserLabel(raw[j])) {
            String val = bareControlLabel(raw[j]);
            if (isValidUserLabel(val) && !val.equals(dispName)) {
                return val;
            }
        }
        String[] yLabels = comp.getTerminalYLabels();
        if (yLabels != null && j < yLabels.length && isValidUserLabel(yLabels[j])) {
            String val = bareControlLabel(yLabels[j]);
            if (isValidUserLabel(val) && !val.equals(dispName)) {
                return val;
            }
        }
        return null;
    }

    private static String getInputTerminalCustomLabel(CircuitModel.ComponentData comp, int i) {
        String dispName = displayName(comp);
        String[] raw = comp.getRawTerminalXLabels();
        if (raw != null && i < raw.length && isValidUserLabel(raw[i])) {
            String val = bareControlLabel(raw[i]);
            if (isValidUserLabel(val) && !val.equals(dispName)) {
                return val;
            }
        }
        String[] xLabels = comp.getTerminalXLabels();
        if (xLabels != null && i < xLabels.length && isValidUserLabel(xLabels[i])) {
            String val = bareControlLabel(xLabels[i]);
            if (isValidUserLabel(val) && !val.equals(dispName)) {
                return val;
            }
        }
        return null;
    }

    private static String displayName(CircuitModel.ComponentData comp) {
        return comp.getName() != null && !comp.getName().isBlank()
                ? comp.getName() : "CTRL_" + comp.getUniqueObjectIdentifier();
    }

    private static String keyOf(CircuitModel.ComponentData comp) {
        return comp.getFamily() + "#" + comp.getUniqueObjectIdentifier() + "#" + comp.getName();
    }

    private static String pointKey(int x, int y) {
        return x + "," + y;
    }

    private static double param(double[] params, int index) {
        return params != null && index < params.length ? params[index] : 0.0;
    }

    private static double paramOrDefault(double[] params, int index, double defaultValue) {
        return params != null && index < params.length ? params[index] : defaultValue;
    }

    private static final class ControlWireNets {
        private final Map<String, Integer> pointToWireId = new HashMap<>();
        private final Map<Integer, Integer> wireParent = new HashMap<>();
        private final Map<String, String> labelParent = new HashMap<>();

        private int find(int i) {
            int root = i;
            while (wireParent.containsKey(root) && wireParent.get(root) != root) {
                root = wireParent.get(root);
            }
            int curr = i;
            while (curr != root) {
                int next = wireParent.getOrDefault(curr, curr);
                wireParent.put(curr, root);
                curr = next;
            }
            return root;
        }

        private void union(int i, int j) {
            int rootI = find(i);
            int rootJ = find(j);
            if (rootI != rootJ) {
                wireParent.put(rootI, rootJ);
            }
        }

        private String findLabel(String id) {
            String root = id;
            while (labelParent.containsKey(root) && !labelParent.get(root).equals(root)) {
                root = labelParent.get(root);
            }
            String curr = id;
            while (curr != null && labelParent.containsKey(curr) && !labelParent.get(curr).equals(root)) {
                String next = labelParent.get(curr);
                labelParent.put(curr, root);
                curr = next;
            }
            return root;
        }

        private static String labelKey(String label) {
            return "LABEL:" + label.toLowerCase(Locale.ROOT);
        }

        public void unionLabel(String a, String b) {
            if (a == null || b == null) {
                return;
            }
            String rootA = findLabel(a);
            String rootB = findLabel(b);
            if (!rootA.equals(rootB)) {
                labelParent.put(rootA, rootB);
            }
        }

        public String netKey(int x, int y) {
            String pKey = pointKey(x, y);
            Integer wireId = pointToWireId.get(pKey);
            String rawKey = (wireId != null) ? ("W" + find(wireId)) : ("P" + pKey);
            return findLabel(rawKey);
        }
    }

    private static List<int[]> toControlPointPath(int[][] points) {
        List<int[]> path = new ArrayList<>();
        if (points == null) {
            return path;
        }
        for (int[] p : points) {
            if (p != null && p.length >= 2) {
                path.add(new int[]{p[0], p[1]});
            }
        }
        return path;
    }

    private static ControlWireNets buildControlWireNets(List<CircuitModel.ConnectionData> connections,
                                                       List<CircuitModel.ComponentData> controlComponents) {
        ControlWireNets nets = new ControlWireNets();
        if (connections != null) {
            List<List<int[]>> wires = new ArrayList<>();
            List<String> wireLabels = new ArrayList<>();
            for (CircuitModel.ConnectionData conn : connections) {
                if (conn == null || !"CONTROL".equalsIgnoreCase(conn.getType()) || conn.getPoints() == null) {
                    continue;
                }
                List<int[]> path = toControlPointPath(conn.getPoints());
                if (!path.isEmpty()) {
                    wires.add(path);
                    wireLabels.add(conn.getLabel());
                }
            }
            Map<String, List<Integer>> wiresThroughPoint = new HashMap<>();
            for (int i = 0; i < wires.size(); i++) {
                nets.wireParent.put(i, i);
                for (int[] pt : wires.get(i)) {
                    String k = pointKey(pt[0], pt[1]);
                    wiresThroughPoint.computeIfAbsent(k, key -> new ArrayList<>()).add(i);
                    nets.pointToWireId.putIfAbsent(k, i);
                }
            }
            for (int i = 0; i < wires.size(); i++) {
                List<int[]> path = wires.get(i);
                int[][] ends = {path.get(0), path.get(path.size() - 1)};
                for (int[] end : ends) {
                    String endKey = pointKey(end[0], end[1]);
                    for (int j : wiresThroughPoint.getOrDefault(endKey, List.of())) {
                        nets.union(i, j);
                    }
                }
            }
            for (int i = 0; i < wires.size(); i++) {
                String wireLabel = bareControlLabel(wireLabels.get(i));
                if (isValidUserLabel(wireLabel)) {
                    nets.unionLabel("W" + nets.find(i), ControlWireNets.labelKey(wireLabel));
                }
            }
        }

        if (controlComponents != null) {
            for (CircuitModel.ComponentData comp : controlComponents) {
                if (comp == null || isDisplayOnlyType(comp.getType())) {
                    continue;
                }
                if (isSignalPortalType(comp.getType())) {
                    String tag = signalTagOf(comp);
                    if (tag != null) {
                        int[] pt = comp.getType() == TYP_GOTO
                                ? terminalPoint(comp, 0, -1, 2)
                                : terminalPoint(comp, -1, 0, 2);
                        String pKey = pointKey(pt[0], pt[1]);
                        Integer wireId = nets.pointToWireId.get(pKey);
                        String rawKey = (wireId != null) ? ("W" + nets.find(wireId)) : ("P" + pKey);
                        nets.unionLabel(rawKey, ControlWireNets.labelKey(tag));
                    }
                    continue;
                }
                int[] layout = getTerminalLayout(comp);
                if (layout == null) {
                    continue;
                }
                for (int j = 0; j < layout[1]; j++) {
                    String label = getOutputTerminalCustomLabel(comp, j);
                    if (label != null) {
                        int[] pt = terminalPoint(comp, -1, j, layout[2]);
                        String pKey = pointKey(pt[0], pt[1]);
                        Integer wireId = nets.pointToWireId.get(pKey);
                        String rawKey = (wireId != null) ? ("W" + nets.find(wireId)) : ("P" + pKey);
                        nets.unionLabel(rawKey, ControlWireNets.labelKey(label));
                    }
                }
                for (int i = 0; i < layout[0]; i++) {
                    String label = getInputTerminalCustomLabel(comp, i);
                    if (label != null) {
                        int[] pt = terminalPoint(comp, i, -1, layout[2]);
                        String pKey = pointKey(pt[0], pt[1]);
                        Integer wireId = nets.pointToWireId.get(pKey);
                        String rawKey = (wireId != null) ? ("W" + nets.find(wireId)) : ("P" + pKey);
                        nets.unionLabel(rawKey, ControlWireNets.labelKey(label));
                    }
                }
            }
        }
        return nets;
    }
}
