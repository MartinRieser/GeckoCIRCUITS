/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under 
 *  the terms of the GNU General Public License as published by the Free Software 
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interpreted function/script block for the web and headless engines. Evaluates the
 * common subset of classic Java-block (typ 61) scripts without a Java compiler.
 *
 * <p>Supported:
 * <ul>
 *   <li>Inputs: {@code xIN[0..N]}, {@code u1..uN}, {@code in[0..N]}</li>
 *   <li>Outputs: {@code yOUT[0..M]}, {@code y[0..M]}, or a bare expression as the
 *       script's single statement (formula mode writes {@code yOUT[0]})</li>
 *   <li>Time: {@code t}, {@code time}, {@code dt}, {@code deltaT}; constants {@code PI}, {@code E}</li>
 *   <li>Math functions: {@code sin}, {@code cos}, {@code tan}, {@code asin}, {@code acos},
 *       {@code atan}, {@code atan2}, {@code sinh}, {@code cosh}, {@code tanh}, {@code sqrt},
 *       {@code cbrt}, {@code abs}, {@code exp}, {@code log}, {@code log10}, {@code pow},
 *       {@code min}, {@code max}, {@code floor}, {@code ceil}, {@code round}, {@code signum}</li>
 *   <li>Conditionals: {@code if (cond) { ... } else { ... }} and ternary {@code ? :}</li>
 *   <li>Loops: {@code for (init; cond; update) { ... }}, {@code while (cond) { ... }},
 *       {@code break;}, and {@code continue;} (guarded by a 10,000-iteration safety cap)</li>
 *   <li>1D numeric arrays: {@code double[] arr = {1.0, 2.0, 3.0};},
 *       {@code double[] buf = new double[N];}, and indexed read/write {@code arr[i]}
 *       (persisted across simulation steps)</li>
 *   <li>Persistent state variables across simulation steps</li>
 *   <li>Classic Java block normalization: {@code Math.} prefixes, type declarations
 *       ({@code double x = ...;}), compound assignments ({@code +=}, {@code -=},
 *       {@code *=}, {@code /=}), increment/decrement ({@code i++}, {@code i--}),
 *       and {@code return;} statements are tolerated</li>
 * </ul>
 *
 * <p>Deliberate deviations from real Java semantics (this is an interpreter shim,
 * not a Java compiler):
 * <ul>
 *   <li>{@code ==} / {@code !=} compare numerically with a 1e-12 tolerance</li>
 *   <li>Division and modulo by zero yield 0 instead of Infinity/NaN and log a
 *       warning once per simulation run (see {@code hasWarnedDivideByZero()})</li>
 *   <li>User-defined helper functions: {@code double fn(double a, double b) { return ...; }}
 *       and {@code void fn(double a) { ... }} in {@code staticCode} (shared across tasks)
 *       or inline at top level of a task (scoped to that task; local parameters and
 *       typed local declarations do not leak into persistent state; recursion capped at 32)</li>
 *   <li>Loops are capped at 10,000 iterations per execution to prevent hangs</li>
 *   <li>Unknown function names fail compilation with {@link #getCompileError()}</li>
 * </ul>
 *
 * <p>Code that cannot be compiled keeps the block's outputs at their initial value;
 * the error is logged once and available via {@link #getCompileError()}.
 *
 * <p>Debugging: statements carry 1-based line numbers referring to the original
 * (un-normalized) source code. When a {@link ScriptDebugHook} is attached via
 * {@link #setDebugHook(ScriptDebugHook)}, it is consulted before every step-code
 * statement, enabling breakpoints and single stepping; {@link #snapshot()}
 * exposes the live variables for watch views. Normalization preserves the
 * source's line structure so the reported lines match the editor.
 */
public class ScriptBlockCalculator extends AbstractControlCalculatable implements InitializableAtSimulationStart {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScriptBlockCalculator.class);

    /** Parameter-map key prefix for initial {@code staticVariables} overrides. */
    public static final String VAR_OVERRIDE_PREFIX = "scriptVar.";

    private final String rawSourceCode;
    private final String initCode;
    private final String variablesCode;
    private Map<String, Double> initialVariableOverrides = Map.of();
    private final int numInputs;
    private final int numOutputs;
    private final ControlBlockConfig blockConfig;
    private final ControlTaskScheduler scheduler;
    private final List<String> inputPortNames;
    private final List<String> outputPortNames;
    private final Map<String, Integer> inputIndexByName = new HashMap<>();
    private final Map<String, Integer> outputIndexByName = new HashMap<>();
    private final List<List<Statement>> compiledTaskStatements = new ArrayList<>();
    private final boolean multiTaskMode;

    /** Guards {@link #stateVariables} against concurrent watch queries from REST threads. */
    private final Object stateLock = new Object();

    private static final int MAX_LOOP_ITERATIONS = 10_000;
    private static final int MAX_ARRAY_SIZE = 10_000;
    private static final int MAX_CALL_DEPTH = 32;

    private static final Set<String> BUILTIN_FUNCTIONS = Set.of(
            "__arrlen", "__new_array",
            "sin", "cos", "tan", "asin", "acos", "atan", "atan2",
            "sinh", "cosh", "tanh", "sqrt", "cbrt", "abs", "exp",
            "log", "ln", "log10", "pow", "min", "max",
            "floor", "ceil", "round", "signum", "sign", "sgn"
    );

    private static final Pattern FUNCTION_HEADER_PATTERN = Pattern.compile(
            "(?:(?:private|public|static|final)\\s+)*(?:void|double|int|float|long|boolean)\\s+"
                    + "([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\(([^)]*)\\)\\s*\\{"
    );

    private static final Pattern LOCAL_DECL_PATTERN = Pattern.compile(
            "\\b(?:final\\s+)?(?:double|int|float|long|boolean)(?:(?:\\s*\\[\\s*\\])+\\s*|\\s+)"
                    + "([a-zA-Z_][a-zA-Z0-9_]*)([^;]*);"
    );

    private record UserFunction(String name, List<String> paramNames, Set<String> localVars, List<Statement> body,
                                int[] paramSlots, int[] scopedVarSlots, int[] scopedArrSlots) {
        UserFunction withSlots(int[] paramSlots, int[] scopedVarSlots, int[] scopedArrSlots) {
            return new UserFunction(name, paramNames, localVars, body, paramSlots, scopedVarSlots, scopedArrSlots);
        }
    }

    enum VarKind { TIME, DT, INPUT_ALIAS, USER_SLOT }
    enum ArrayKind { USER_ARRAY, INPUT_ARRAY, OUTPUT_ARRAY }
    enum BinOp { ADD, SUB, MUL, DIV, MOD, POW, LT, LE, GT, GE, EQ, NE, AND, OR }
    enum BuiltinOp {
        ARRLEN, SIN, COS, TAN, ASIN, ACOS, ATAN, ATAN2,
        SINH, COSH, TANH, SQRT, CBRT, ABS, EXP, LOG, LOG10,
        POW, MIN, MAX, FLOOR, CEIL, ROUND, SIGNUM, USER_FN
    }

    private List<Statement> compiledStatements = new ArrayList<>();
    private List<Statement> compiledInitStatements = new ArrayList<>();
    private ScriptBytecodeVm compiledVm;
    private final List<ScriptBytecodeVm> compiledTaskVms = new ArrayList<>();
    private volatile boolean bytecodeVmEnabled = true;
    private final Map<String, UserFunction> sharedFunctions = new HashMap<>();
    private final List<Map<String, UserFunction>> taskFunctions = new ArrayList<>();
    private final List<Map<String, UserFunction>> taskVisibleFunctions = new ArrayList<>();
    private final Map<String, UserFunction> sourceFunctions = new HashMap<>();
    private Map<String, UserFunction> sourceVisibleFunctions = Map.of();

    // Compile-time slot symbol tables for zero-HashMap step execution
    private final Map<String, Integer> varSlotByName = new HashMap<>();
    private final List<String> varSlotNames = new ArrayList<>();
    private boolean[] varSlotPersistable = new boolean[0];
    private double[] persistentVarValues = new double[0];
    private boolean[] persistentVarAssigned = new boolean[0];

    private final Map<String, Integer> arraySlotByName = new HashMap<>();
    private final List<String> arraySlotNames = new ArrayList<>();
    private boolean[] arraySlotPersistable = new boolean[0];
    private double[][] persistentArrays = new double[0][];

    /** Fallback map for initial overrides whose variable name is not referenced in code. */
    private final Map<String, Double> extraOverrideVars = new HashMap<>();

    private boolean hasLoggedError = false;
    private boolean hasWarnedDivideByZero = false;
    private boolean hasWarnedLoopCap = false;
    private boolean hasWarnedCallDepth = false;
    private String compileError = null;

    /** Name of the owning component (debug/reporting identity), set by the calculator builder. */
    private volatile String blockName = "";
    private volatile ScriptDebugHook debugHook;
    private volatile double lastDeltaT = 0.0;

    // Reusable per-instance scratch context and multi-task output buffers (simulation thread only)
    private ExecutionContext scratchCtx;
    private double[] sharedOutputsScratch = new double[0];
    private double[] emittedOutputsScratch = new double[0];

    public ScriptBlockCalculator(int numInputs, int numOutputs, String sourceCode) {
        this(numInputs, numOutputs, sourceCode, "", "");
    }

    public ScriptBlockCalculator(int numInputs, int numOutputs, String sourceCode, String initCode, String variablesCode) {
        this(numInputs, numOutputs, sourceCode, initCode, variablesCode, null, null, null);
    }

    public ScriptBlockCalculator(int numInputs,
                                 int numOutputs,
                                 String sourceCode,
                                 String initCode,
                                 String variablesCode,
                                 ControlBlockConfig blockConfig,
                                 String[] inputNetLabels,
                                 String[] outputNetLabels) {
        super(Math.max(0, numInputs), Math.max(1, numOutputs));
        this.numInputs = Math.max(0, numInputs);
        this.numOutputs = Math.max(1, numOutputs);
        this.rawSourceCode = sourceCode != null ? sourceCode : "";
        this.initCode = initCode != null ? initCode : "";
        this.variablesCode = variablesCode != null ? variablesCode : "";
        this.blockConfig = blockConfig != null ? blockConfig : ControlBlockConfig.empty();
        this.inputPortNames = ControlBlockConfig.resolvePortNames(
                inputNetLabels, this.blockConfig.inputPins(), this.numInputs, "in");
        this.outputPortNames = ControlBlockConfig.resolvePortNames(
                outputNetLabels, this.blockConfig.outputPins(), this.numOutputs, "out");
        for (int i = 0; i < inputPortNames.size(); i++) {
            inputIndexByName.put(inputPortNames.get(i).toLowerCase(Locale.ROOT), i);
        }
        for (int i = 0; i < outputPortNames.size(); i++) {
            outputIndexByName.put(outputPortNames.get(i).toLowerCase(Locale.ROOT), i);
        }
        this.multiTaskMode = !this.blockConfig.tasks().isEmpty();
        this.scheduler = this.multiTaskMode ? new ControlTaskScheduler(this.blockConfig.tasks()) : null;

        compileAll();
    }

    private void compileAll() {
        try {
            // Extract user-defined helper functions from staticCode/variablesCode (shared across all tasks)
            String initWithoutFuncs = extractFunctionDefinitions(initCode, sharedFunctions);
            String varsWithoutFuncs = extractFunctionDefinitions(variablesCode, sharedFunctions);

            // Compile variable initializations and static code
            String combinedInit = normalizeCode(varsWithoutFuncs + "\n" + initWithoutFuncs, false);
            if (!combinedInit.isBlank()) {
                compiledInitStatements = parseStatements(combinedInit);
            }

            if (multiTaskMode) {
                for (ControlBlockConfig.TaskConfig task : blockConfig.tasks()) {
                    String taskSrc = task.code();
                    // Single-task fallback: if task code is empty and legacy sourceCode is present, use it
                    if (taskSrc.isBlank() && blockConfig.tasks().size() == 1 && !rawSourceCode.isBlank()) {
                        taskSrc = rawSourceCode;
                    }
                    Map<String, UserFunction> localFns = new HashMap<>();
                    String taskWithoutFuncs = extractFunctionDefinitions(taskSrc, localFns);
                    String normalizedTask = normalizeCode(taskWithoutFuncs, false);
                    List<Statement> stmts = normalizedTask.isBlank() ? List.of() : parseStatements(normalizedTask);
                    compiledTaskStatements.add(stmts);
                    taskFunctions.add(localFns);
                }
            } else {
                // Compile step execution code
                String sourceWithoutFuncs = extractFunctionDefinitions(rawSourceCode, sourceFunctions);
                String normalizedSource = normalizeCode(sourceWithoutFuncs, false);
                if (!normalizedSource.isBlank()) {
                    compiledStatements = parseStatements(normalizedSource);
                }
            }

            // Validate all function calls against built-ins and the caller's visible scope
            validateFunctionCalls(compiledInitStatements, sharedFunctions);
            for (UserFunction fn : sharedFunctions.values()) {
                validateFunctionCalls(fn.body(), sharedFunctions);
            }
            if (multiTaskMode) {
                for (int i = 0; i < compiledTaskStatements.size(); i++) {
                    Map<String, UserFunction> visible = mergeFunctions(sharedFunctions, taskFunctions.get(i));
                    taskVisibleFunctions.add(visible);
                    validateFunctionCalls(compiledTaskStatements.get(i), visible);
                    for (UserFunction fn : taskFunctions.get(i).values()) {
                        validateFunctionCalls(fn.body(), visible);
                    }
                }
            } else {
                sourceVisibleFunctions = mergeFunctions(sharedFunctions, sourceFunctions);
                validateFunctionCalls(compiledStatements, sourceVisibleFunctions);
                for (UserFunction fn : sourceFunctions.values()) {
                    validateFunctionCalls(fn.body(), sourceVisibleFunctions);
                }
            }

            // Build flat slot tables and bind every AST node to array indices once at compile time
            bindAllSlots();

            // Compile hot-path statements to flat bytecode VM (null falls back to AST interpreter)
            if (multiTaskMode) {
                compiledTaskVms.clear();
                for (List<Statement> taskStmts : compiledTaskStatements) {
                    compiledTaskVms.add(ScriptBytecodeVm.compile(taskStmts, MAX_LOOP_ITERATIONS, MAX_ARRAY_SIZE));
                }
            } else {
                compiledVm = ScriptBytecodeVm.compile(compiledStatements, MAX_LOOP_ITERATIONS, MAX_ARRAY_SIZE);
            }
        } catch (Exception e) {
            compileError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            LOGGER.error("Failed to compile script block, outputs stay at their initial value: {} -- source: {}",
                    e.getMessage(), abbreviateSource(rawSourceCode));
        }
    }

    public ControlBlockConfig getBlockConfig() {
        return blockConfig;
    }

    public ControlTaskScheduler getScheduler() {
        return scheduler;
    }

    public List<String> getInputPortNames() {
        return inputPortNames;
    }

    public List<String> getOutputPortNames() {
        return outputPortNames;
    }

    /**
     * Registers initial overrides applied to declared {@code staticVariables} during
     * simulation-start initialization right after each variable's declaration executes
     * (so subsequent derived initializers see the overridden value).
     */
    public void setInitialVariableOverrides(Map<String, Double> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            this.initialVariableOverrides = Map.of();
            return;
        }
        Map<String, Double> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : overrides.entrySet()) {
            String key = entry.getKey();
            Double val = entry.getValue();
            if (key != null && !key.isBlank() && val != null && Double.isFinite(val)) {
                copy.put(key.trim(), val);
            }
        }
        this.initialVariableOverrides = copy.isEmpty() ? Map.of() : Collections.unmodifiableMap(copy);
    }

    /**
     * Returns {@code true} if {@code varName} is declared as a top-level scalar variable
     * in {@code staticVariables} or {@code staticCode} (ignoring comments and function bodies).
     */
    public static boolean hasDeclaredVariable(String staticVariables, String staticCode, String varName) {
        if (varName == null || !varName.matches("^[A-Za-z_][A-Za-z0-9_]*$")) {
            return false;
        }
        String combined = (staticVariables != null ? staticVariables : "") + "\n"
                + (staticCode != null ? staticCode : "");
        String stripped = stripCommentsAndLiterals(combined);
        StringBuilder topLevel = new StringBuilder(stripped.length());
        int braceDepth = 0;
        for (int i = 0; i < stripped.length(); i++) {
            char c = stripped.charAt(i);
            if (c == '{') {
                braceDepth++;
                topLevel.append(';');
            } else if (c == '}') {
                if (braceDepth > 0) {
                    braceDepth--;
                }
                topLevel.append(';');
            } else if (braceDepth == 0) {
                topLevel.append(c);
            }
        }
        Pattern declHeader = Pattern.compile(
                "^(?:(?:private|public|static|final)\\s+)*(?:double|int|float|long|boolean)\\s+(.+)$",
                Pattern.DOTALL);
        for (String stmt : topLevel.toString().split(";")) {
            String t = stmt.trim();
            if (t.isEmpty()) {
                continue;
            }
            Matcher m = declHeader.matcher(t);
            if (!m.matches()) {
                continue;
            }
            String rest = m.group(1);
            // Skip function declarations
            if (rest.indexOf('(') >= 0 && (rest.indexOf('=') < 0 || rest.indexOf('(') < rest.indexOf('='))) {
                continue;
            }
            for (String item : splitTopLevelCommas(rest)) {
                String decl = item.trim();
                int eq = decl.indexOf('=');
                String lhs = (eq >= 0 ? decl.substring(0, eq) : decl).trim();
                if (lhs.indexOf('[') >= 0 || lhs.indexOf(']') >= 0) {
                    continue;
                }
                if (varName.equals(lhs)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> splitTopLevelCommas(String input) {
        List<String> parts = new ArrayList<>();
        int parenDepth = 0;
        int bracketDepth = 0;
        int start = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '(') {
                parenDepth++;
            } else if (c == ')' && parenDepth > 0) {
                parenDepth--;
            } else if (c == '[') {
                bracketDepth++;
            } else if (c == ']' && bracketDepth > 0) {
                bracketDepth--;
            } else if (c == ',' && parenDepth == 0 && bracketDepth == 0) {
                parts.add(input.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(input.substring(start));
        return parts;
    }

    private static String stripCommentsAndLiterals(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int n = src.length();
        boolean inLine = false;
        boolean inBlock = false;
        boolean inString = false;
        boolean inChar = false;
        for (int i = 0; i < n; i++) {
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : '\0';
            if (inLine) {
                if (c == '\n') {
                    inLine = false;
                    out.append(c);
                }
            } else if (inBlock) {
                if (c == '*' && next == '/') {
                    inBlock = false;
                    i++;
                }
            } else if (inString) {
                if (c == '\\' && i + 1 < n) {
                    out.append("  ");
                    i++;
                } else if (c == '"') {
                    inString = false;
                    out.append(' ');
                } else {
                    out.append(' ');
                }
            } else if (inChar) {
                if (c == '\\' && i + 1 < n) {
                    out.append("  ");
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                    out.append(' ');
                } else {
                    out.append(' ');
                }
            } else if (c == '/' && next == '/') {
                inLine = true;
                i++;
            } else if (c == '/' && next == '*') {
                inBlock = true;
                i++;
            } else if (c == '"') {
                inString = true;
                out.append(' ');
            } else if (c == '\'') {
                inChar = true;
                out.append(' ');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** True when the script compiled without errors. */
    public boolean isCompiled() {
        return compileError == null;
    }

    /** Compile error message, or null when the script compiled. */
    public String getCompileError() {
        return compileError;
    }

    /** True when the hot-path bytecode VM compiled cleanly for this script. */
    public boolean isBytecodeCompiled() {
        if (compileError != null) {
            return false;
        }
        if (multiTaskMode) {
            if (compiledTaskVms.isEmpty()) {
                return false;
            }
            for (ScriptBytecodeVm vm : compiledTaskVms) {
                if (vm == null) {
                    return false;
                }
            }
            return true;
        }
        return compiledVm != null;
    }

    /** Enables or disables the bytecode VM fast path (disabling forces AST interpretation). */
    public void setBytecodeVmEnabled(boolean enabled) {
        this.bytecodeVmEnabled = enabled;
    }

    private static String abbreviateSource(String source) {
        if (source == null) {
            return "";
        }
        String flat = source.replaceAll("\\s+", " ").trim();
        return flat.length() > 200 ? flat.substring(0, 200) + "..." : flat;
    }

    @Override
    public void initializeAtSimulationStart(double deltaT) {
        synchronized (stateLock) {
            java.util.Arrays.fill(persistentVarValues, 0.0);
            java.util.Arrays.fill(persistentVarAssigned, false);
            java.util.Arrays.fill(persistentArrays, null);
            extraOverrideVars.clear();
        }
        hasLoggedError = false;
        hasWarnedDivideByZero = false;
        hasWarnedLoopCap = false;
        lastDeltaT = deltaT;
        if (scheduler != null) {
            scheduler.reset(numOutputs);
        }

        ExecutionContext ctx = new ExecutionContext(getSimulationTime(), deltaT);
        // Init/static code is not debuggable: its combined line numbers do not
        // refer to the step code's source lines the breakpoints anchor to
        ctx.debugEnabled = false;
        Map<String, Double> pendingExtras = new LinkedHashMap<>();
        if (initialVariableOverrides.isEmpty()) {
            executeStatements(compiledInitStatements, ctx);
        } else {
            // Apply each override right after its declaration executes so subsequent
            // derived initializers in staticVariables/staticCode see the overridden value.
            Set<String> appliedOverrides = new HashSet<>();
            for (Statement stmt : compiledInitStatements) {
                executeStatements(List.of(stmt), ctx);
                for (Map.Entry<String, Double> ov : initialVariableOverrides.entrySet()) {
                    String var = ov.getKey();
                    if (!appliedOverrides.contains(var)) {
                        Integer slot = varSlotByName.get(var);
                        if (slot != null && ctx.varAssigned[slot]) {
                            ctx.varValues[slot] = ov.getValue();
                            appliedOverrides.add(var);
                        }
                    }
                }
            }
            for (Map.Entry<String, Double> ov : initialVariableOverrides.entrySet()) {
                String var = ov.getKey();
                if (!appliedOverrides.contains(var)) {
                    Integer slot = varSlotByName.get(var);
                    if (slot != null) {
                        ctx.varValues[slot] = ov.getValue();
                        ctx.varAssigned[slot] = true;
                    } else {
                        pendingExtras.put(var, ov.getValue());
                    }
                }
            }
        }
        // Persist variables and arrays initialized in init block
        synchronized (stateLock) {
            System.arraycopy(ctx.varValues, 0, persistentVarValues, 0, persistentVarValues.length);
            System.arraycopy(ctx.varAssigned, 0, persistentVarAssigned, 0, persistentVarAssigned.length);
            for (int i = 0; i < persistentArrays.length; i++) {
                persistentArrays[i] = ctx.arrayValues[i] != null ? ctx.arrayValues[i].clone() : null;
            }
            extraOverrideVars.putAll(pendingExtras);
        }
    }

    /**
     * Logs a divide-by-zero warning once per simulation run (it would otherwise
     * fire at every step and flood the log). The result of the operation is
     * still forced to 0.
     */
    void warnDivideByZero() {
        if (!hasWarnedDivideByZero) {
            hasWarnedDivideByZero = true;
            LOGGER.warn("Script block evaluated a division or modulo by zero (result forced to 0) -- source: {}",
                    abbreviateSource(rawSourceCode));
        }
    }

    void warnLoopCap() {
        if (!hasWarnedLoopCap) {
            hasWarnedLoopCap = true;
            LOGGER.warn("Script block loop exceeded {} iterations and was terminated -- source: {}",
                    MAX_LOOP_ITERATIONS, abbreviateSource(rawSourceCode));
        }
    }

    void warnCallDepth() {
        if (!hasWarnedCallDepth) {
            hasWarnedCallDepth = true;
            LOGGER.warn("Script block function call depth exceeded {} -- source: {}",
                    MAX_CALL_DEPTH, abbreviateSource(rawSourceCode));
        }
    }

    /** True when a division or modulo by zero was evaluated since simulation start. */
    public boolean hasWarnedDivideByZero() {
        return hasWarnedDivideByZero;
    }

    public String getBlockName() {
        return blockName;
    }

    /**
     * Evaluates the script block for the current simulation step and updates {@code _outputSignal}.
     *
     * <p><b>Locking ({@code stateLock}):</b> On the fast path (no {@link ScriptDebugHook}
     * attached), {@code stateLock} is held across loading persistent state, executing the step
     * (bytecode VM or AST interpreter), updating outputs, and persisting state so REST watch
     * snapshots observe a consistent step boundary. When a debug hook is attached, {@code stateLock}
     * is held only while cloning state in and out, never while the hook may pause waiting for
     * interactive step/resume requests. Persistent arrays are cloned on load (zero cost for
     * scalar-only scripts) so a mid-step exception leaves persisted array state untouched.
     *
     * @param deltaT simulation step width in seconds
     */
    @Override
    public void calculateYOUT(double deltaT) {
        lastDeltaT = deltaT;
        if (compileError != null) {
            return;
        }
        if (multiTaskMode && scheduler != null) {
            calculateMultiTask(deltaT);
            return;
        }
        final ScriptDebugHook hook = debugHook;
        final ExecutionContext ctx = acquireScratchContext(getSimulationTime(), deltaT, hook, true, sourceVisibleFunctions);
        if (hook == null) {
            final ScriptBytecodeVm vm = bytecodeVmEnabled ? compiledVm : null;
            synchronized (stateLock) {
                loadStateLocked(ctx, false);
                try {
                    if (vm != null) {
                        vm.execute(ctx);
                    } else {
                        executeStatements(compiledStatements, ctx);
                    }
                    for (int i = 0; i < numOutputs; i++) {
                        _outputSignal[i][0] = ctx.outputs[i];
                    }
                    persistStateLocked(ctx, false);
                } catch (Exception e) {
                    if (!hasLoggedError) {
                        LOGGER.error("Error executing script block: {}", e.getMessage(), e);
                        hasLoggedError = true;
                    }
                }
            }
            return;
        }

        // Debug hook attached: avoid holding stateLock while hook may pause for watch/step requests
        synchronized (stateLock) {
            loadStateLocked(ctx, true);
        }

        try {
            executeStatements(compiledStatements, ctx);

            // Copy results to output signals
            for (int i = 0; i < numOutputs; i++) {
                _outputSignal[i][0] = ctx.outputs[i];
            }

            synchronized (stateLock) {
                persistStateLocked(ctx, true);
            }
        } catch (Exception e) {
            if (!hasLoggedError) {
                LOGGER.error("Error executing script block: {}", e.getMessage(), e);
                hasLoggedError = true;
            }
        }
    }

    private void calculateMultiTask(double deltaT) {
        final double t = getSimulationTime();
        final boolean[] due = scheduler.evaluateDueTasks(t, _inputSignal);
        boolean anyDue = false;
        for (boolean d : due) {
            if (d) {
                anyDue = true;
                break;
            }
        }
        if (!anyDue) {
            return;
        }

        // Snapshot current emitted outputs as starting point for shared-output tasks
        if (sharedOutputsScratch.length != numOutputs) {
            sharedOutputsScratch = new double[numOutputs];
            emittedOutputsScratch = new double[numOutputs];
        }
        final double[] sharedOutputs = sharedOutputsScratch;
        final double[] emitted = emittedOutputsScratch;
        for (int i = 0; i < numOutputs; i++) {
            if (_outputSignal != null && i < _outputSignal.length && _outputSignal[i] != null) {
                sharedOutputs[i] = _outputSignal[i][0];
            } else {
                sharedOutputs[i] = 0.0;
            }
        }

        final ScriptDebugHook hook = debugHook;
        try {
            for (ControlTaskScheduler.TaskSlot slot : scheduler.slots()) {
                if (!due[slot.index]) {
                    continue;
                }
                double taskDt = scheduler.markFiredAndComputeDt(slot, t, deltaT);
                lastDeltaT = taskDt;
                Map<String, UserFunction> activeFns = slot.index < taskVisibleFunctions.size()
                        ? taskVisibleFunctions.get(slot.index)
                        : sharedFunctions;
                ExecutionContext ctx = acquireScratchContext(t, taskDt, hook, true, activeFns);
                // Preserve outputs written by earlier tasks on this same tick
                System.arraycopy(sharedOutputs, 0, ctx.outputs, 0, numOutputs);
                List<Statement> stmts = slot.index < compiledTaskStatements.size()
                        ? compiledTaskStatements.get(slot.index) : List.of();
                if (hook == null) {
                    final ScriptBytecodeVm taskVm = (bytecodeVmEnabled && slot.index < compiledTaskVms.size())
                            ? compiledTaskVms.get(slot.index) : null;
                    synchronized (stateLock) {
                        loadStateLocked(ctx, false);
                        if (taskVm != null) {
                            taskVm.execute(ctx);
                        } else {
                            executeStatements(stmts, ctx);
                        }
                        persistStateLocked(ctx, false);
                    }
                } else {
                    synchronized (stateLock) {
                        loadStateLocked(ctx, true);
                    }
                    executeStatements(stmts, ctx);
                    synchronized (stateLock) {
                        persistStateLocked(ctx, true);
                    }
                }

                // Keep sharedOutputs updated for subsequent tasks on this same tick,
                // then apply this task's shadow-register delay for externally emitted pins
                System.arraycopy(ctx.outputs, 0, sharedOutputs, 0, numOutputs);
                scheduler.applyPipelineDelay(slot, ctx.outputs, emitted, blockConfig);
                for (int i = 0; i < numOutputs; i++) {
                    _outputSignal[i][0] = emitted[i];
                }
            }
        } catch (Exception e) {
            if (!hasLoggedError) {
                LOGGER.error("Error executing multi-task script block '{}': {}", blockName, e.getMessage(), e);
                hasLoggedError = true;
            }
        }
    }

    private ExecutionContext acquireScratchContext(double time, double dt, ScriptDebugHook hook,
                                                     boolean debugEnabled, Map<String, UserFunction> activeFunctions) {
        ExecutionContext ctx = scratchCtx;
        if (ctx == null) {
            ctx = new ExecutionContext(time, dt);
            scratchCtx = ctx;
        } else {
            ctx.reset(time, dt);
        }
        ctx.hook = hook;
        ctx.debugEnabled = debugEnabled;
        ctx.activeFunctions = activeFunctions;
        return ctx;
    }

    private void loadStateLocked(ExecutionContext ctx, boolean cloneArrays) {
        System.arraycopy(persistentVarValues, 0, ctx.varValues, 0, persistentVarValues.length);
        System.arraycopy(persistentVarAssigned, 0, ctx.varAssigned, 0, persistentVarAssigned.length);
        java.util.Arrays.fill(ctx.arrayDirty, false);
        // Always clone non-null persistent arrays so a mid-step exception cannot mutate
        // persisted state (zero cost when persistentArrays.length == 0).
        for (int i = 0; i < persistentArrays.length; i++) {
            double[] arr = persistentArrays[i];
            ctx.arrayValues[i] = arr != null ? arr.clone() : null;
        }
    }

    private void persistStateLocked(ExecutionContext ctx, boolean cloneArrays) {
        for (int i = 0; i < persistentVarValues.length; i++) {
            if (varSlotPersistable[i] && ctx.varAssigned[i]) {
                persistentVarValues[i] = ctx.varValues[i];
                persistentVarAssigned[i] = true;
            }
        }
        for (int i = 0; i < persistentArrays.length; i++) {
            if (arraySlotPersistable[i] && ctx.arrayDirty[i] && ctx.arrayValues[i] != null) {
                double[] candidate = ctx.arrayValues[i];
                boolean aliased = cloneArrays;
                if (!aliased) {
                    for (int j = 0; j < i; j++) {
                        if (persistentArrays[j] == candidate) {
                            aliased = true;
                            break;
                        }
                    }
                }
                persistentArrays[i] = aliased ? candidate.clone() : candidate;
            }
        }
    }

    /**
     * Attaches a debug hook consulted before every step-code statement.
     *
     * @param hook the hook, or null to detach and run without debug overhead
     */
    public void setDebugHook(ScriptDebugHook hook) {
        this.debugHook = hook;
    }

    /**
     * Sets the block identity reported to debug hooks and snapshots.
     *
     * @param name owning component name, or null for an unnamed block
     */
    public void setBlockName(String name) {
        this.blockName = name != null ? name : "";
    }

    /**
     * Captures the block's current state (variables, inputs, outputs, time)
     * as an immutable snapshot for watch/inspection endpoints. Safe to call
     * from a non-simulation thread; the state variables are read under lock.
     *
     * @return snapshot of the current state, with the paused line set to -1
     */
    public ScriptDebugSnapshot snapshot() {
        synchronized (stateLock) {
            Map<String, Double> vars = new HashMap<>(extraOverrideVars);
            for (int i = 0; i < varSlotNames.size(); i++) {
                if (persistentVarAssigned[i]) {
                    vars.put(varSlotNames.get(i), persistentVarValues[i]);
                }
            }
            return new ScriptDebugSnapshot(blockName, -1, getSimulationTime(), lastDeltaT,
                    vars, inputValues(), outputValues());
        }
    }

    private double[] inputValues() {
        double[] values = new double[numInputs];
        for (int i = 0; i < numInputs; i++) {
            if (_inputSignal != null && i < _inputSignal.length && _inputSignal[i] != null) {
                values[i] = _inputSignal[i][0];
            }
        }
        return values;
    }

    private double[] outputValues() {
        double[] values = new double[numOutputs];
        for (int i = 0; i < numOutputs; i++) {
            if (_outputSignal != null && i < _outputSignal.length && _outputSignal[i] != null) {
                values[i] = _outputSignal[i][0];
            }
        }
        return values;
    }

    public int getNumInputs() {
        return numInputs;
    }

    public int getNumOutputs() {
        return numOutputs;
    }

    public String getRawSourceCode() {
        return rawSourceCode;
    }

    // =========================================================================
    // Code Normalization for Classic Java Block Compatibility
    // =========================================================================

    /**
     * Replaces every match of the pattern, re-inserting the match's newline
     * count after the replacement so that statement line numbers - the
     * breakpoint anchors reported to the debug hook - keep referring to the
     * original source lines.
     *
     * @param input text to transform
     * @param pattern pattern to replace
     * @param replacement match-to-replacement function; newlines in the
     *        result are collapsed to spaces
     * @return transformed text with the same line structure
     */
    private static String replaceAllKeepLines(String input, Pattern pattern,
                                              Function<MatchResult, String> replacement) {
        Matcher matcher = pattern.matcher(input);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String replacementText = replacement.apply(matcher).replaceAll("[\\r\\n]", " ");
            int newlineCount = 0;
            for (int i = 0; i < matcher.group().length(); i++) {
                if (matcher.group().charAt(i) == '\n') {
                    newlineCount++;
                }
            }
            matcher.appendReplacement(result,
                    Matcher.quoteReplacement(replacementText) + "\n".repeat(newlineCount));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    public static String normalizeCode(String code) {
        return normalizeCode(code, false);
    }

    static String normalizeCode(String code, boolean keepReturn) {
        if (code == null) {
            return "";
        }

        // Remove comments (block comments may span lines)
        String cleaned = replaceAllKeepLines(code, Pattern.compile("//.*"), match -> "");
        cleaned = replaceAllKeepLines(cleaned, Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL), match -> "");

        // Normalize Math.method calls to direct method calls
        cleaned = replaceAllKeepLines(cleaned, Pattern.compile("\\bMath\\."), match -> "");

        // Map Java boolean literals to numeric truth values (all script variables are doubles)
        cleaned = replaceAllKeepLines(cleaned, Pattern.compile("\\btrue\\b"), match -> "1.0");
        cleaned = replaceAllKeepLines(cleaned, Pattern.compile("\\bfalse\\b"), match -> "0.0");

        // Remove Java type keywords: double, int, float, final, etc.
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b(double|int|float|long|boolean|final)\\s*\\[\\s*\\]\\s*\\[\\s*\\]"), match -> "");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b(double|int|float|long|boolean|final)\\s*\\[\\s*\\]"), match -> "");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b(double|int|float|long|boolean|final)\\s+"), match -> "");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("(\\[\\s*\\]\\s*)+([a-zA-Z_])"), match -> match.group(2));

        // Desugar increment/decrement: `i++` / `++i` -> `i = i + 1`, `i--` / `--i` -> `i = i - 1`
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*\\+\\+"),
                match -> match.group(1) + " = " + match.group(1) + " + 1");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\+\\+\\s*([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\b"),
                match -> match.group(1) + " = " + match.group(1) + " + 1");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\s*--"),
                match -> match.group(1) + " = " + match.group(1) + " - 1");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("--\\s*([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?)\\b"),
                match -> match.group(1) + " = " + match.group(1) + " - 1");

        // Desugar compound assignments for scalar, namespaced (in.x / out.y), and indexed targets
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?(?:\\s*\\[[^\\]]+\\])?)\\s*\\+=\\s*([^;)]+)"),
                match -> match.group(1) + " = " + match.group(1) + " + (" + match.group(2) + ")");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?(?:\\s*\\[[^\\]]+\\])?)\\s*-=\\s*([^;)]+)"),
                match -> match.group(1) + " = " + match.group(1) + " - (" + match.group(2) + ")");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?(?:\\s*\\[[^\\]]+\\])?)\\s*\\*=\\s*([^;)]+)"),
                match -> match.group(1) + " = " + match.group(1) + " * (" + match.group(2) + ")");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*(?:\\.[a-zA-Z_][a-zA-Z0-9_]*)?(?:\\s*\\[[^\\]]+\\])?)\\s*/=\\s*([^;)]+)"),
                match -> match.group(1) + " = " + match.group(1) + " / (" + match.group(2) + ")");

        // Rewrite 1D `= new <type>[size]` to `= __new_array(size)`.
        // Keep 2D+ array allocations neutralized to `= 0` for legacy compatibility.
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("=\\s*new\\s+[a-zA-Z0-9_]+\\s*(?:\\s*\\[[^\\]]*\\]){2,}"), match -> "= 0");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("=\\s*new\\s+[a-zA-Z0-9_]+\\s*\\[([^\\]]+)\\]"),
                match -> "= __new_array(" + match.group(1) + ")");
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\bnew\\s+[a-zA-Z0-9_]+\\s*(?:\\s*\\[[^\\]]*\\])+\\s*;"), match -> ";");

        // Drop empty `[]` declarator suffixes left over from array declarations
        // (`double buf[] = 0;` -> `buf = 0;`, including `m[][]`) so the statement
        // parses as an assignment
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*)\\s*(?:\\[\\s*\\]\\s*)+(?==)"),
                match -> match.group(1) + " ");

        // Keep 1D array literal assignments (`= { e0, e1, ... };`), only neutralizing 2D+ (`= {{...}};`).
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("=\\s*\\{\\s*\\{.*?\\}\\s*\\}\\s*;", Pattern.DOTALL), match -> "= 0;");

        // Normalize `arr.length` -> `__arrlen(arr)` for loop bounds
        cleaned = replaceAllKeepLines(cleaned,
                Pattern.compile("\\b([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\.\\s*length\\b"),
                match -> "__arrlen(" + match.group(1) + ")");

        // Replace top-level commas (outside parentheses, brackets, braces) with semicolons
        StringBuilder splitComma = new StringBuilder();
        int parenDepth = 0;
        int bracketDepth = 0;
        int braceDepth = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            if (ch == '(') parenDepth++;
            else if (ch == ')') parenDepth = Math.max(0, parenDepth - 1);
            else if (ch == '[') bracketDepth++;
            else if (ch == ']') bracketDepth = Math.max(0, bracketDepth - 1);
            else if (ch == '{') braceDepth++;
            else if (ch == '}') braceDepth = Math.max(0, braceDepth - 1);
            else if (ch == ',' && parenDepth == 0 && bracketDepth == 0 && braceDepth == 0) {
                splitComma.append(';');
                continue;
            }
            splitComma.append(ch);
        }
        cleaned = splitComma.toString();

        // Remove return statements like "return yOUT;" or "return;" unless inside a user function body
        if (!keepReturn) {
            cleaned = replaceAllKeepLines(cleaned, Pattern.compile("\\breturn\\s+[^;]*;"), match -> "");
            cleaned = replaceAllKeepLines(cleaned, Pattern.compile("\\breturn\\s*;"), match -> "");
        }

        // Only spaces/tabs are trimmed: newline runs must survive so statement
        // line numbers keep matching the original source (breakpoint anchors)
        return cleaned.replaceAll("^[ \\t]+", "").replaceAll("[ \\t]+$", "");
    }

    private static Map<String, UserFunction> mergeFunctions(
            Map<String, UserFunction> shared, Map<String, UserFunction> local) {
        if (local == null || local.isEmpty()) {
            return shared;
        }
        Map<String, UserFunction> merged = new HashMap<>(shared);
        for (Map.Entry<String, UserFunction> entry : local.entrySet()) {
            if (merged.containsKey(entry.getKey())) {
                throw new IllegalArgumentException(
                        "Duplicate function definition '" + entry.getValue().name()
                                + "' (already defined in staticCode)");
            }
            merged.put(entry.getKey(), entry.getValue());
        }
        return merged;
    }

    /**
     * Extracts top-level user-defined helper functions ({@code double fn(...) { ... }}
     * or {@code void fn(...) { ... }}) from raw source code, preserving 1-based line numbers
     * for both the helper bodies and the remaining statements.
     */
    private static String extractFunctionDefinitions(String rawCode, Map<String, UserFunction> outFunctions) {
        if (rawCode == null || rawCode.isBlank()) {
            return "";
        }
        // Strip comments first while preserving line counts so brace scanning isn't fooled by comments
        String cleaned = replaceAllKeepLines(rawCode, Pattern.compile("//.*"), match -> "");
        cleaned = replaceAllKeepLines(cleaned, Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL), match -> "");

        StringBuilder remaining = new StringBuilder(cleaned.length());
        int idx = 0;
        int len = cleaned.length();
        while (idx < len) {
            // Only match function headers at top level (braceDepth == 0)
            Matcher m = FUNCTION_HEADER_PATTERN.matcher(cleaned);
            m.region(idx, len);
            boolean matchedAtTopLevel = false;
            int foundStart = -1;
            int depthScan = idx;
            int braceDepth = 0;
            while (m.find(depthScan)) {
                int candidateStart = m.start();
                for (int k = depthScan; k < candidateStart; k++) {
                    char ch = cleaned.charAt(k);
                    if (ch == '{') braceDepth++;
                    else if (ch == '}') braceDepth = Math.max(0, braceDepth - 1);
                }
                if (braceDepth == 0) {
                    matchedAtTopLevel = true;
                    foundStart = candidateStart;
                    break;
                }
                depthScan = candidateStart + 1;
                braceDepth = 0;
                for (int k = idx; k < depthScan; k++) {
                    char ch = cleaned.charAt(k);
                    if (ch == '{') braceDepth++;
                    else if (ch == '}') braceDepth = Math.max(0, braceDepth - 1);
                }
            }
            if (!matchedAtTopLevel) {
                remaining.append(cleaned, idx, len);
                break;
            }

            remaining.append(cleaned, idx, foundStart);

            String fnName = m.group(1);
            String lowerName = fnName.toLowerCase(Locale.ROOT);
            if (BUILTIN_FUNCTIONS.contains(lowerName)) {
                throw new IllegalArgumentException("Cannot redefine built-in function '" + fnName + "'");
            }
            if (outFunctions.containsKey(lowerName)) {
                throw new IllegalArgumentException("Duplicate function definition '" + fnName + "'");
            }

            String paramsRaw = m.group(2);
            int openBrace = m.end() - 1;
            int closeBrace = findMatchingBrace(cleaned, openBrace);
            if (closeBrace < 0) {
                remaining.append(cleaned, foundStart, len);
                break;
            }

            // Preserve original 1-based line numbers inside the helper body
            int bodyLineOffset = 0;
            for (int k = 0; k <= openBrace; k++) {
                if (cleaned.charAt(k) == '\n') bodyLineOffset++;
            }

            String bodyRaw = cleaned.substring(openBrace + 1, closeBrace);
            List<String> paramNames = parseFunctionParams(paramsRaw);
            Set<String> localVars = extractDeclaredLocalVars(bodyRaw, paramNames);
            String normalizedBody = normalizeCode("\n".repeat(bodyLineOffset) + bodyRaw, true);
            List<Statement> bodyStmts = normalizedBody.isBlank() ? List.of() : parseStatements(normalizedBody, true);
            outFunctions.put(lowerName, new UserFunction(fnName, paramNames, localVars, bodyStmts,
                    new int[0], new int[0], new int[0]));

            String extracted = cleaned.substring(foundStart, closeBrace + 1);
            int newlines = 0;
            for (int k = 0; k < extracted.length(); k++) {
                if (extracted.charAt(k) == '\n') newlines++;
            }
            remaining.append("\n".repeat(newlines));
            idx = closeBrace + 1;
        }
        return remaining.toString();
    }

    private static Set<String> extractDeclaredLocalVars(String bodyRaw, List<String> paramNames) {
        Set<String> locals = new HashSet<>(paramNames);
        if (bodyRaw == null || bodyRaw.isBlank()) {
            return locals;
        }
        Matcher m = LOCAL_DECL_PATTERN.matcher(bodyRaw);
        while (m.find()) {
            String first = m.group(1);
            if (first != null && !first.isBlank()) {
                locals.add(first.trim());
            }
            String rest = m.group(2);
            if (rest != null && rest.contains(",")) {
                // Collect additional top-level comma-separated declarators (e.g. `double c = 1, s = 0;`)
                int paren = 0;
                int bracket = 0;
                int brace = 0;
                int segStart = 0;
                for (int i = 0; i <= rest.length(); i++) {
                    char ch = i < rest.length() ? rest.charAt(i) : ',';
                    if (ch == '(') paren++;
                    else if (ch == ')') paren = Math.max(0, paren - 1);
                    else if (ch == '[') bracket++;
                    else if (ch == ']') bracket = Math.max(0, bracket - 1);
                    else if (ch == '{') brace++;
                    else if (ch == '}') brace = Math.max(0, brace - 1);
                    else if (ch == ',' && paren == 0 && bracket == 0 && brace == 0) {
                        if (segStart > 0) {
                            String seg = rest.substring(segStart, i).trim();
                            int eq = seg.indexOf('=');
                            String namePart = (eq >= 0 ? seg.substring(0, eq) : seg).replaceAll("\\[\\]", "").trim();
                            if (namePart.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
                                locals.add(namePart);
                            }
                        }
                        segStart = i + 1;
                    }
                }
            }
        }
        return locals;
    }

    private static int findMatchingBrace(String text, int openIndex) {
        int depth = 0;
        for (int i = openIndex; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static List<String> parseFunctionParams(String paramsRaw) {
        if (paramsRaw == null || paramsRaw.isBlank()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (String part : paramsRaw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) continue;
            String[] tokens = trimmed.split("\\s+");
            String name = tokens[tokens.length - 1].replaceAll("\\[\\]", "").trim();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }

    private void validateFunctionCalls(List<Statement> stmts, Map<String, UserFunction> visibleFunctions) {
        for (Statement s : stmts) {
            validateStatementCalls(s, visibleFunctions);
        }
    }

    private void validateStatementCalls(Statement s, Map<String, UserFunction> visibleFunctions) {
        if (s == null) return;
        if (s instanceof AssignmentStatement a) {
            validateExprCalls(a.indexExpr, visibleFunctions);
            validateExprCalls(a.valueExpr, visibleFunctions);
        } else if (s instanceof PortAssignmentStatement pa) {
            validateExprCalls(pa.valueExpr, visibleFunctions);
        } else if (s instanceof IfStatement i) {
            validateExprCalls(i.condition, visibleFunctions);
            validateFunctionCalls(i.thenBranch, visibleFunctions);
            validateFunctionCalls(i.elseBranch, visibleFunctions);
        } else if (s instanceof ForStatement f) {
            validateStatementCalls(f.init, visibleFunctions);
            validateExprCalls(f.condition, visibleFunctions);
            validateStatementCalls(f.update, visibleFunctions);
            validateFunctionCalls(f.body, visibleFunctions);
        } else if (s instanceof WhileStatement w) {
            validateExprCalls(w.condition, visibleFunctions);
            validateFunctionCalls(w.body, visibleFunctions);
        } else if (s instanceof ReturnStatement r) {
            validateExprCalls(r.value, visibleFunctions);
        } else if (s instanceof VoidCallStatement vc) {
            validateExprCalls(vc.expr, visibleFunctions);
        } else if (s instanceof ExpressionStatement e) {
            validateExprCalls(e.expr, visibleFunctions);
        } else if (s instanceof ArrayLiteralAssignmentStatement al) {
            for (Expr e : al.elements) {
                validateExprCalls(e, visibleFunctions);
            }
        } else if (s instanceof ArrayAllocStatement aa) {
            validateExprCalls(aa.sizeExpr, visibleFunctions);
        }
    }

    private void validateExprCalls(Expr e, Map<String, UserFunction> visibleFunctions) {
        if (e == null) return;
        if (e instanceof FunctionCallExpr fc) {
            if (!BUILTIN_FUNCTIONS.contains(fc.funcName) && !visibleFunctions.containsKey(fc.funcName)) {
                throw new IllegalArgumentException(
                        "Unknown function '" + fc.originalName + "' at line " + fc.line);
            }
            for (Expr arg : fc.args) {
                validateExprCalls(arg, visibleFunctions);
            }
        } else if (e instanceof BinaryOpExpr b) {
            validateExprCalls(b.left, visibleFunctions);
            validateExprCalls(b.right, visibleFunctions);
        } else if (e instanceof UnaryOpExpr u) {
            validateExprCalls(u.operand, visibleFunctions);
        } else if (e instanceof TernaryExpr t) {
            validateExprCalls(t.condition, visibleFunctions);
            validateExprCalls(t.thenExpr, visibleFunctions);
            validateExprCalls(t.elseExpr, visibleFunctions);
        } else if (e instanceof ArrayAccessExpr aa) {
            validateExprCalls(aa.indexExpr, visibleFunctions);
        }
    }

    private int internVarSlot(String name) {
        Integer existing = varSlotByName.get(name);
        if (existing != null) {
            return existing;
        }
        int slot = varSlotNames.size();
        varSlotNames.add(name);
        varSlotByName.put(name, slot);
        return slot;
    }

    private int internArraySlot(String name) {
        Integer existing = arraySlotByName.get(name);
        if (existing != null) {
            return existing;
        }
        int slot = arraySlotNames.size();
        arraySlotNames.add(name);
        arraySlotByName.put(name, slot);
        return slot;
    }

    private void bindAllSlots() {
        varSlotByName.clear();
        varSlotNames.clear();
        arraySlotByName.clear();
        arraySlotNames.clear();

        bindStatements(compiledInitStatements);
        for (UserFunction fn : new ArrayList<>(sharedFunctions.values())) {
            bindStatements(fn.body());
        }
        if (multiTaskMode) {
            for (int i = 0; i < compiledTaskStatements.size(); i++) {
                bindStatements(compiledTaskStatements.get(i));
                for (UserFunction fn : taskFunctions.get(i).values()) {
                    bindStatements(fn.body());
                }
            }
        } else {
            bindStatements(compiledStatements);
            for (UserFunction fn : sourceFunctions.values()) {
                bindStatements(fn.body());
            }
        }

        // Intern parameter and local-var slots on every user function and update visible maps
        Map<String, UserFunction> boundShared = new HashMap<>();
        for (Map.Entry<String, UserFunction> e : sharedFunctions.entrySet()) {
            boundShared.put(e.getKey(), bindUserFunctionSlots(e.getValue()));
        }
        sharedFunctions.clear();
        sharedFunctions.putAll(boundShared);

        if (multiTaskMode) {
            for (int i = 0; i < taskFunctions.size(); i++) {
                Map<String, UserFunction> local = taskFunctions.get(i);
                Map<String, UserFunction> boundLocal = new HashMap<>();
                for (Map.Entry<String, UserFunction> e : local.entrySet()) {
                    boundLocal.put(e.getKey(), bindUserFunctionSlots(e.getValue()));
                }
                local.clear();
                local.putAll(boundLocal);
                Map<String, UserFunction> vis = new HashMap<>(sharedFunctions);
                vis.putAll(local);
                taskVisibleFunctions.set(i, vis);
                relinkResolvedFunctions(compiledTaskStatements.get(i), vis);
                for (UserFunction fn : local.values()) {
                    relinkResolvedFunctions(fn.body(), vis);
                }
            }
        } else {
            Map<String, UserFunction> boundSrc = new HashMap<>();
            for (Map.Entry<String, UserFunction> e : sourceFunctions.entrySet()) {
                boundSrc.put(e.getKey(), bindUserFunctionSlots(e.getValue()));
            }
            sourceFunctions.clear();
            sourceFunctions.putAll(boundSrc);
            Map<String, UserFunction> vis = new HashMap<>(sharedFunctions);
            vis.putAll(sourceFunctions);
            sourceVisibleFunctions = vis;
            relinkResolvedFunctions(compiledStatements, vis);
            for (UserFunction fn : sourceFunctions.values()) {
                relinkResolvedFunctions(fn.body(), vis);
            }
        }
        relinkResolvedFunctions(compiledInitStatements, sharedFunctions);
        for (UserFunction fn : sharedFunctions.values()) {
            relinkResolvedFunctions(fn.body(), sharedFunctions);
        }

        int nv = varSlotNames.size();
        varSlotPersistable = new boolean[nv];
        persistentVarValues = new double[nv];
        persistentVarAssigned = new boolean[nv];
        for (int i = 0; i < nv; i++) {
            varSlotPersistable[i] = !isReservedKeyword(varSlotNames.get(i));
        }

        int na = arraySlotNames.size();
        arraySlotPersistable = new boolean[na];
        persistentArrays = new double[na][];
        for (int i = 0; i < na; i++) {
            arraySlotPersistable[i] = !isReservedKeyword(arraySlotNames.get(i));
        }
    }

    private UserFunction bindUserFunctionSlots(UserFunction fn) {
        int[] pSlots = new int[fn.paramNames().size()];
        for (int i = 0; i < pSlots.length; i++) {
            pSlots[i] = internVarSlot(fn.paramNames().get(i));
        }
        List<Integer> vList = new ArrayList<>();
        List<Integer> aList = new ArrayList<>();
        for (String local : fn.localVars()) {
            Integer vs = varSlotByName.get(local);
            if (vs != null) {
                vList.add(vs);
            }
            Integer as = arraySlotByName.get(local);
            if (as != null) {
                aList.add(as);
            }
        }
        int[] sVarSlots = vList.stream().mapToInt(Integer::intValue).toArray();
        int[] sArrSlots = aList.stream().mapToInt(Integer::intValue).toArray();
        return fn.withSlots(pSlots, sVarSlots, sArrSlots);
    }

    private void bindStatements(List<Statement> stmts) {
        if (stmts == null) return;
        for (Statement s : stmts) {
            if (s instanceof AssignmentStatement a) {
                if (a.indexExpr != null) {
                    if (!a.isOutputArray && !a.isInputArray) {
                        a.arraySlot = internArraySlot(a.varName);
                    }
                    bindExpr(a.indexExpr);
                } else if (!a.isOutputArray) {
                    a.varSlot = internVarSlot(a.varName);
                }
                bindExpr(a.valueExpr);
            } else if (s instanceof PortAssignmentStatement pa) {
                String ns = pa.namespace.toLowerCase(Locale.ROOT);
                if ("out".equals(ns) || "yout".equals(ns)) {
                    pa.isOutput = true;
                    Integer idx = outputIndexByName.get(pa.fieldName.toLowerCase(Locale.ROOT));
                    pa.portIndex = idx != null ? idx : -1;
                } else if ("in".equals(ns) || "xin".equals(ns)) {
                    pa.isOutput = false;
                    Integer idx = inputIndexByName.get(pa.fieldName.toLowerCase(Locale.ROOT));
                    pa.portIndex = idx != null ? idx : -1;
                } else {
                    pa.portIndex = -1;
                }
                bindExpr(pa.valueExpr);
            } else if (s instanceof IfStatement i) {
                bindExpr(i.condition);
                bindStatements(i.thenBranch);
                bindStatements(i.elseBranch);
            } else if (s instanceof ForStatement f) {
                if (f.init != null) bindStatements(List.of(f.init));
                bindExpr(f.condition);
                if (f.update != null) bindStatements(List.of(f.update));
                bindStatements(f.body);
            } else if (s instanceof WhileStatement w) {
                bindExpr(w.condition);
                bindStatements(w.body);
            } else if (s instanceof ReturnStatement r) {
                bindExpr(r.value);
            } else if (s instanceof VoidCallStatement vc) {
                bindExpr(vc.expr);
            } else if (s instanceof ExpressionStatement e) {
                bindExpr(e.expr);
            } else if (s instanceof ArrayLiteralAssignmentStatement al) {
                al.arraySlot = internArraySlot(al.varName);
                for (Expr e : al.elements) {
                    bindExpr(e);
                }
            } else if (s instanceof ArrayAllocStatement aa) {
                aa.arraySlot = internArraySlot(aa.varName);
                bindExpr(aa.sizeExpr);
            }
        }
    }

    /**
     * Resolves an input alias of the form {@code u<number>} or {@code U<number>}
     * to its zero-based input slot, or returns {@code -1} when the name is not an
     * ASCII-digit alias in the range {@code [1, numInputs]}.
     *
     * <p>Digits are accumulated with an early bound check so arbitrarily long
     * numeric suffixes fall through as user variables instead of overflowing.</p>
     */
    private static int inputAliasIndex(String name, int numInputs) {
        if (name.length() < 2) {
            return -1;
        }
        char prefix = name.charAt(0);
        if (prefix != 'u' && prefix != 'U') {
            return -1;
        }
        long value = 0;
        for (int i = 1; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
            if (value > numInputs) {
                return -1;
            }
        }
        return value >= 1 ? (int) (value - 1) : -1;
    }

    private void bindExpr(Expr e) {
        if (e == null) return;
        if (e instanceof VariableExpr ve) {
            String lower = ve.name.toLowerCase(Locale.ROOT);
            if (lower.equals("t") || lower.equals("time")) {
                ve.kind = VarKind.TIME;
                return;
            }
            if (lower.equals("dt") || lower.equals("deltat")) {
                ve.kind = VarKind.DT;
                return;
            }
            int aliasIdx = inputAliasIndex(ve.name, numInputs);
            if (aliasIdx >= 0) {
                ve.kind = VarKind.INPUT_ALIAS;
                ve.slotOrIndex = aliasIdx;
                return;
            }
            ve.kind = VarKind.USER_SLOT;
            ve.slotOrIndex = internVarSlot(ve.name);
            if (lower.equals("pi")) {
                ve.unsetFallback = Math.PI;
            } else if (lower.equals("e")) {
                ve.unsetFallback = Math.E;
            } else {
                ve.unsetFallback = 0.0;
            }
        } else if (e instanceof PortAccessExpr pa) {
            String ns = pa.namespace.toLowerCase(Locale.ROOT);
            if ("in".equals(ns) || "xin".equals(ns)) {
                pa.isInput = true;
                Integer idx = inputIndexByName.get(pa.fieldName.toLowerCase(Locale.ROOT));
                pa.portIndex = idx != null ? idx : -1;
            } else if ("out".equals(ns) || "yout".equals(ns)) {
                pa.isInput = false;
                Integer idx = outputIndexByName.get(pa.fieldName.toLowerCase(Locale.ROOT));
                pa.portIndex = idx != null ? idx : -1;
            } else {
                pa.portIndex = -1;
            }
        } else if (e instanceof ArrayAccessExpr aa) {
            String lower = aa.name.toLowerCase(Locale.ROOT);
            if (lower.equals("xin") || lower.equals("in")) {
                aa.arrayKind = ArrayKind.INPUT_ARRAY;
            } else if (lower.equals("yout") || lower.equals("y")) {
                aa.arrayKind = ArrayKind.OUTPUT_ARRAY;
            } else {
                aa.arrayKind = ArrayKind.USER_ARRAY;
                aa.arraySlot = internArraySlot(aa.name);
            }
            bindExpr(aa.indexExpr);
        } else if (e instanceof FunctionCallExpr fc) {
            if (fc.op == BuiltinOp.ARRLEN && !fc.args.isEmpty() && fc.args.get(0) instanceof VariableExpr ve) {
                String lower = ve.name.toLowerCase(Locale.ROOT);
                if (lower.equals("xin") || lower.equals("in")) {
                    fc.arrLenKind = ArrayKind.INPUT_ARRAY;
                } else if (lower.equals("yout") || lower.equals("y")) {
                    fc.arrLenKind = ArrayKind.OUTPUT_ARRAY;
                } else {
                    fc.arrLenKind = ArrayKind.USER_ARRAY;
                    fc.arrLenSlot = internArraySlot(ve.name);
                }
                return;
            }
            for (Expr arg : fc.args) {
                bindExpr(arg);
            }
        } else if (e instanceof BinaryOpExpr b) {
            bindExpr(b.left);
            bindExpr(b.right);
        } else if (e instanceof UnaryOpExpr u) {
            bindExpr(u.operand);
        } else if (e instanceof TernaryExpr t) {
            bindExpr(t.condition);
            bindExpr(t.thenExpr);
            bindExpr(t.elseExpr);
        }
    }

    private void relinkResolvedFunctions(List<Statement> stmts, Map<String, UserFunction> visible) {
        if (stmts == null) return;
        for (Statement s : stmts) {
            if (s instanceof AssignmentStatement a) {
                relinkExpr(a.indexExpr, visible);
                relinkExpr(a.valueExpr, visible);
            } else if (s instanceof PortAssignmentStatement pa) {
                relinkExpr(pa.valueExpr, visible);
            } else if (s instanceof IfStatement i) {
                relinkExpr(i.condition, visible);
                relinkResolvedFunctions(i.thenBranch, visible);
                relinkResolvedFunctions(i.elseBranch, visible);
            } else if (s instanceof ForStatement f) {
                if (f.init != null) relinkResolvedFunctions(List.of(f.init), visible);
                relinkExpr(f.condition, visible);
                if (f.update != null) relinkResolvedFunctions(List.of(f.update), visible);
                relinkResolvedFunctions(f.body, visible);
            } else if (s instanceof WhileStatement w) {
                relinkExpr(w.condition, visible);
                relinkResolvedFunctions(w.body, visible);
            } else if (s instanceof ReturnStatement r) {
                relinkExpr(r.value, visible);
            } else if (s instanceof VoidCallStatement vc) {
                relinkExpr(vc.expr, visible);
            } else if (s instanceof ExpressionStatement e) {
                relinkExpr(e.expr, visible);
            } else if (s instanceof ArrayLiteralAssignmentStatement al) {
                for (Expr e : al.elements) relinkExpr(e, visible);
            } else if (s instanceof ArrayAllocStatement aa) {
                relinkExpr(aa.sizeExpr, visible);
            }
        }
    }

    private void relinkExpr(Expr e, Map<String, UserFunction> visible) {
        if (e == null) return;
        if (e instanceof FunctionCallExpr fc) {
            if (fc.op == BuiltinOp.USER_FN) {
                fc.resolvedFn = visible.get(fc.funcName);
            }
            for (Expr arg : fc.args) relinkExpr(arg, visible);
        } else if (e instanceof BinaryOpExpr b) {
            relinkExpr(b.left, visible);
            relinkExpr(b.right, visible);
        } else if (e instanceof UnaryOpExpr u) {
            relinkExpr(u.operand, visible);
        } else if (e instanceof TernaryExpr t) {
            relinkExpr(t.condition, visible);
            relinkExpr(t.thenExpr, visible);
            relinkExpr(t.elseExpr, visible);
        } else if (e instanceof ArrayAccessExpr aa) {
            relinkExpr(aa.indexExpr, visible);
        }
    }

    private double callUserFunction(UserFunction fn, double[] argValues, ExecutionContext ctx) {
        if (ctx.callDepth >= MAX_CALL_DEPTH) {
            ctx.warnCallDepth();
            return 0.0;
        }
        int[] vSlots = fn.scopedVarSlots();
        boolean[] hadPrevVar = new boolean[vSlots.length];
        double[] prevVals = new double[vSlots.length];
        for (int i = 0; i < vSlots.length; i++) {
            int s = vSlots[i];
            if (ctx.varAssigned[s]) {
                hadPrevVar[i] = true;
                prevVals[i] = ctx.varValues[s];
            }
        }
        int[] aSlots = fn.scopedArrSlots();
        double[][] prevArrs = aSlots.length > 0 ? new double[aSlots.length][] : null;
        for (int i = 0; i < aSlots.length; i++) {
            double[] arr = ctx.arrayValues[aSlots[i]];
            if (arr != null) {
                prevArrs[i] = arr.clone();
            }
        }
        int[] pSlots = fn.paramSlots();
        for (int i = 0; i < pSlots.length; i++) {
            int s = pSlots[i];
            ctx.varValues[s] = i < argValues.length ? argValues[i] : 0.0;
            ctx.varAssigned[s] = true;
        }

        boolean savedReturning = ctx.returning;
        double savedReturnValue = ctx.returnValue;
        boolean savedBreak = ctx.breakRequested;
        boolean savedContinue = ctx.continueRequested;
        ctx.returning = false;
        ctx.returnValue = 0.0;
        ctx.breakRequested = false;
        ctx.continueRequested = false;
        ctx.callDepth++;
        double result;
        try {
            executeStatements(fn.body(), ctx);
            result = ctx.returnValue;
        } finally {
            ctx.callDepth--;
            ctx.returning = savedReturning;
            ctx.returnValue = savedReturnValue;
            ctx.breakRequested = savedBreak;
            ctx.continueRequested = savedContinue;
            for (int i = 0; i < vSlots.length; i++) {
                int s = vSlots[i];
                ctx.varAssigned[s] = hadPrevVar[i];
                if (hadPrevVar[i]) {
                    ctx.varValues[s] = prevVals[i];
                }
            }
            for (int i = 0; i < aSlots.length; i++) {
                ctx.arrayValues[aSlots[i]] = prevArrs[i];
            }
        }
        return result;
    }

    /**
     * Names that can never be persistent user variables because reads resolve to
     * time, constants, inputs, or outputs. Matched exactly (modulo case) so user
     * variables like {@code integral}, {@code upper}, or {@code yRef} keep their state.
     */
    private static boolean isReservedKeyword(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("t") || lower.equals("time") || lower.equals("dt")
                || lower.equals("deltat") || lower.equals("pi") || lower.equals("e")
                || lower.equals("xin") || lower.equals("in") || lower.equals("yout")
                || lower.equals("y")) {
            return true;
        }
        // u<N> aliases resolve to inputs, so they can never be variables either
        if (lower.length() > 1 && lower.charAt(0) == 'u') {
            for (int i = 1; i < lower.length(); i++) {
                if (!Character.isDigit(lower.charAt(i))) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    // =========================================================================
    // Execution Context
    // =========================================================================

    class ExecutionContext implements ScriptDebugContext {
        double time;
        double dt;
        final double[] inputs;
        final double[] outputs;
        final double[] varValues;
        final boolean[] varAssigned;
        final double[][] arrayValues;
        final boolean[] arrayDirty;
        boolean breakRequested;
        boolean continueRequested;
        boolean returning;
        double returnValue;
        int callDepth;
        Map<String, UserFunction> activeFunctions = sharedFunctions;
        ScriptDebugHook hook;
        boolean debugEnabled;

        ExecutionContext(double time, double dt) {
            this.inputs = new double[numInputs];
            this.outputs = new double[numOutputs];
            this.varValues = new double[varSlotNames.size()];
            this.varAssigned = new boolean[varSlotNames.size()];
            this.arrayValues = new double[arraySlotNames.size()][];
            this.arrayDirty = new boolean[arraySlotNames.size()];
            reset(time, dt);
        }

        void reset(double time, double dt) {
            this.time = time;
            this.dt = dt;
            for (int i = 0; i < numInputs; i++) {
                if (_inputSignal != null && i < _inputSignal.length && _inputSignal[i] != null) {
                    this.inputs[i] = _inputSignal[i][0];
                } else {
                    this.inputs[i] = 0.0;
                }
            }
            // Initialize outputs from existing signals
            for (int i = 0; i < numOutputs; i++) {
                if (_outputSignal != null && i < _outputSignal.length && _outputSignal[i] != null) {
                    this.outputs[i] = _outputSignal[i][0];
                } else {
                    this.outputs[i] = 0.0;
                }
            }
            this.breakRequested = false;
            this.continueRequested = false;
            this.returning = false;
            this.returnValue = 0.0;
            this.callDepth = 0;
        }

        void setVarSlot(int slot, double val) {
            if (slot >= 0) {
                varValues[slot] = val;
                varAssigned[slot] = true;
            }
        }

        void setArraySlot(int slot, double[] values) {
            if (slot >= 0) {
                arrayValues[slot] = values != null ? values : new double[0];
                arrayDirty[slot] = true;
            }
        }

        double getArraySlotElement(int slot, int idx) {
            if (slot >= 0) {
                double[] arr = arrayValues[slot];
                if (arr != null && idx >= 0 && idx < arr.length) {
                    return arr[idx];
                }
            }
            return 0.0;
        }

        void setArraySlotElement(int slot, int idx, double val) {
            if (slot < 0 || idx < 0 || idx >= MAX_ARRAY_SIZE) {
                return;
            }
            double[] arr = arrayValues[slot];
            if (arr == null) {
                arr = new double[idx + 1];
                arrayValues[slot] = arr;
            } else if (idx >= arr.length) {
                arr = java.util.Arrays.copyOf(arr, idx + 1);
                arrayValues[slot] = arr;
            }
            arr[idx] = val;
            arrayDirty[slot] = true;
        }

        int getArraySlotLength(ArrayKind kind, int slot) {
            return switch (kind) {
                case INPUT_ARRAY -> inputs.length;
                case OUTPUT_ARRAY -> outputs.length;
                case USER_ARRAY -> (slot >= 0 && arrayValues[slot] != null) ? arrayValues[slot].length : 0;
            };
        }

        double getInput(int index) {
            return (index >= 0 && index < inputs.length) ? inputs[index] : 0.0;
        }

        double getOutput(int index) {
            return (index >= 0 && index < outputs.length) ? outputs[index] : 0.0;
        }

        void setOutput(int index, double val) {
            if (index >= 0 && index < outputs.length) {
                outputs[index] = val;
            }
        }

        void warnDivideByZero() {
            ScriptBlockCalculator.this.warnDivideByZero();
        }

        void warnLoopCap() {
            ScriptBlockCalculator.this.warnLoopCap();
        }

        @Override
        public String blockName() {
            return ScriptBlockCalculator.this.blockName;
        }

        @Override
        public double timeSeconds() {
            return time;
        }

        @Override
        public double stepWidth() {
            return dt;
        }

        @Override
        public Map<String, Double> userVariables() {
            Map<String, Double> vars = new HashMap<>(extraOverrideVars);
            for (int i = 0; i < varSlotNames.size(); i++) {
                if (varAssigned[i]) {
                    vars.put(varSlotNames.get(i), varValues[i]);
                }
            }
            return vars;
        }

        @Override
        public double[] inputSignals() {
            return inputs;
        }

        @Override
        public double[] outputSignals() {
            return outputs;
        }

        double callUserFunction(UserFunction fn, double[] args) {
            return ScriptBlockCalculator.this.callUserFunction(fn, args, this);
        }

        void warnCallDepth() {
            ScriptBlockCalculator.this.warnCallDepth();
        }

        /**
         * Notifies the debug hook before a statement executes (no-op when
         * debugging is off, no hook is attached, or the statement carries no
         * line number). Called for top-level and if-branch statements alike.
         */
        void beforeStatement(Statement stmt) {
            if (debugEnabled && hook != null && stmt.line() > 0) {
                hook.beforeStatement(this, stmt.line());
            }
        }
    }

    /**
     * Executes the statements in order, notifying the debug hook before each
     * statement when debug mode is active. Also used for the branches of
     * {@link IfStatement} so nested statements pause at their own lines.
     *
     * @param statements compiled statements to execute
     * @param ctx execution context carrying the debug hook and mode
     */
    private void executeStatements(List<Statement> statements, ExecutionContext ctx) {
        for (Statement stmt : statements) {
            if (ctx.breakRequested || ctx.continueRequested || ctx.returning) {
                return;
            }
            ctx.beforeStatement(stmt);
            stmt.execute(ctx);
        }
    }

    // =========================================================================
    // AST Statements & Expressions
    // =========================================================================

    interface Statement {
        void execute(ExecutionContext ctx);

        /** 1-based source line of the statement (0 for synthetic no-ops). */
        int line();
    }

    interface Expr {
        double eval(ExecutionContext ctx);
    }

    static class AssignmentStatement implements Statement {
        final String varName;
        final Expr indexExpr; // null for scalar variable
        final Expr valueExpr;
        final boolean isOutputArray;
        final boolean isInputArray;
        final int line;
        int varSlot = -1;
        int arraySlot = -1;

        AssignmentStatement(String varName, Expr indexExpr, Expr valueExpr, int line) {
            this.varName = varName;
            this.indexExpr = indexExpr;
            this.valueExpr = valueExpr;
            this.line = line;
            String lower = varName.toLowerCase(Locale.ROOT);
            this.isOutputArray = lower.equals("yout") || lower.equals("y");
            this.isInputArray = lower.equals("xin") || lower.equals("in");
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double val = valueExpr.eval(ctx);
            if (indexExpr != null) {
                int idx = (int) Math.round(indexExpr.eval(ctx));
                if (isOutputArray) {
                    ctx.setOutput(idx, val);
                } else if (isInputArray) {
                    if (idx >= 0 && idx < ctx.inputs.length) {
                        ctx.inputs[idx] = val;
                    }
                } else {
                    ctx.setArraySlotElement(arraySlot, idx, val);
                }
            } else {
                if (isOutputArray) {
                    ctx.setOutput(0, val);
                } else {
                    ctx.setVarSlot(varSlot, val);
                }
            }
        }
    }

    static class PortAssignmentStatement implements Statement {
        final String namespace;
        final String fieldName;
        final Expr valueExpr;
        final int line;
        boolean isOutput;
        int portIndex = -1;

        PortAssignmentStatement(String namespace, String fieldName, Expr valueExpr, int line) {
            this.namespace = namespace;
            this.fieldName = fieldName;
            this.valueExpr = valueExpr;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double val = valueExpr.eval(ctx);
            if (portIndex < 0) {
                return;
            }
            if (isOutput) {
                ctx.setOutput(portIndex, val);
            } else if (portIndex < ctx.inputs.length) {
                ctx.inputs[portIndex] = val;
            }
        }
    }

    static class PortAccessExpr implements Expr {
        final String namespace;
        final String fieldName;
        boolean isInput;
        int portIndex = -1;

        PortAccessExpr(String namespace, String fieldName) {
            this.namespace = namespace;
            this.fieldName = fieldName;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            if (portIndex < 0) {
                return 0.0;
            }
            return isInput ? ctx.getInput(portIndex) : ctx.getOutput(portIndex);
        }
    }

    static class IfStatement implements Statement {
        final Expr condition;
        final List<Statement> thenBranch;
        final List<Statement> elseBranch;
        final int line;

        IfStatement(Expr condition, List<Statement> thenBranch, List<Statement> elseBranch, int line) {
            this.condition = condition;
            this.thenBranch = thenBranch;
            this.elseBranch = elseBranch != null ? elseBranch : List.of();
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            List<Statement> branch = condition.eval(ctx) != 0.0 ? thenBranch : elseBranch;
            for (Statement statement : branch) {
                if (ctx.breakRequested || ctx.continueRequested || ctx.returning) {
                    return;
                }
                // Route through the context so branch statements also hit
                // breakpoints on their own lines
                ctx.beforeStatement(statement);
                statement.execute(ctx);
            }
        }
    }

    static class ArrayLiteralAssignmentStatement implements Statement {
        final String varName;
        final List<Expr> elements;
        final int line;
        int arraySlot = -1;

        ArrayLiteralAssignmentStatement(String varName, List<Expr> elements, int line) {
            this.varName = varName;
            this.elements = elements;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            double[] values = new double[elements.size()];
            for (int i = 0; i < elements.size(); i++) {
                values[i] = elements.get(i).eval(ctx);
            }
            ctx.setArraySlot(arraySlot, values);
        }
    }

    static class ArrayAllocStatement implements Statement {
        final String varName;
        final Expr sizeExpr;
        final int line;
        int arraySlot = -1;

        ArrayAllocStatement(String varName, Expr sizeExpr, int line) {
            this.varName = varName;
            this.sizeExpr = sizeExpr;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            int size = (int) Math.round(sizeExpr.eval(ctx));
            size = Math.max(0, Math.min(size, MAX_ARRAY_SIZE));
            ctx.setArraySlot(arraySlot, new double[size]);
        }
    }

    static class ForStatement implements Statement {
        final Statement init;
        final Expr condition;
        final Statement update;
        final List<Statement> body;
        final int line;

        ForStatement(Statement init, Expr condition, Statement update, List<Statement> body, int line) {
            this.init = init;
            this.condition = condition;
            this.update = update;
            this.body = body;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            if (init != null) {
                init.execute(ctx);
            }
            int iterations = 0;
            while (condition == null || condition.eval(ctx) != 0.0) {
                if (++iterations > MAX_LOOP_ITERATIONS) {
                    ctx.warnLoopCap();
                    break;
                }
                for (Statement stmt : body) {
                    if (ctx.breakRequested || ctx.continueRequested || ctx.returning) {
                        break;
                    }
                    ctx.beforeStatement(stmt);
                    stmt.execute(ctx);
                }
                if (ctx.returning) {
                    return;
                }
                if (ctx.breakRequested) {
                    ctx.breakRequested = false;
                    break;
                }
                ctx.continueRequested = false;
                if (update != null) {
                    update.execute(ctx);
                }
            }
        }
    }

    static class WhileStatement implements Statement {
        final Expr condition;
        final List<Statement> body;
        final int line;

        WhileStatement(Expr condition, List<Statement> body, int line) {
            this.condition = condition;
            this.body = body;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            int iterations = 0;
            while (condition.eval(ctx) != 0.0) {
                if (++iterations > MAX_LOOP_ITERATIONS) {
                    ctx.warnLoopCap();
                    break;
                }
                for (Statement stmt : body) {
                    if (ctx.breakRequested || ctx.continueRequested || ctx.returning) {
                        break;
                    }
                    ctx.beforeStatement(stmt);
                    stmt.execute(ctx);
                }
                if (ctx.returning) {
                    return;
                }
                if (ctx.breakRequested) {
                    ctx.breakRequested = false;
                    break;
                }
                ctx.continueRequested = false;
            }
        }
    }

    static class BreakStatement implements Statement {
        final int line;

        BreakStatement(int line) {
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.breakRequested = true;
        }
    }

    static class ContinueStatement implements Statement {
        final int line;

        ContinueStatement(int line) {
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.continueRequested = true;
        }
    }

    static class ReturnStatement implements Statement {
        final Expr value;
        final int line;

        ReturnStatement(Expr value, int line) {
            this.value = value;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            ctx.returnValue = value != null ? value.eval(ctx) : 0.0;
            ctx.returning = true;
        }
    }

    static class VoidCallStatement implements Statement {
        final Expr expr;
        final int line;

        VoidCallStatement(Expr expr, int line) {
            this.expr = expr;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            expr.eval(ctx);
        }
    }

    static class ExpressionStatement implements Statement {
        final Expr expr;
        final int line;

        ExpressionStatement(Expr expr, int line) {
            this.expr = expr;
            this.line = line;
        }

        @Override
        public int line() {
            return line;
        }

        @Override
        public void execute(ExecutionContext ctx) {
            // Default: single expression writes to output[0]
            double result = expr.eval(ctx);
            ctx.setOutput(0, result);
        }
    }

    // =========================================================================
    // Expression AST Nodes
    // =========================================================================

    static class NumberLiteral implements Expr {
        final double val;

        NumberLiteral(double val) {
            this.val = val;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            return val;
        }
    }

    static class VariableExpr implements Expr {
        final String name;
        VarKind kind = VarKind.USER_SLOT;
        int slotOrIndex = -1;
        double unsetFallback = 0.0;

        VariableExpr(String name) {
            this.name = name;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            return switch (kind) {
                case TIME -> ctx.time;
                case DT -> ctx.dt;
                case INPUT_ALIAS -> ctx.inputs[slotOrIndex];
                case USER_SLOT -> ctx.varAssigned[slotOrIndex] ? ctx.varValues[slotOrIndex] : unsetFallback;
            };
        }
    }

    static class ArrayAccessExpr implements Expr {
        final String name;
        final Expr indexExpr;
        ArrayKind arrayKind = ArrayKind.USER_ARRAY;
        int arraySlot = -1;

        ArrayAccessExpr(String name, Expr indexExpr) {
            this.name = name;
            this.indexExpr = indexExpr;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            int idx = (int) Math.round(indexExpr.eval(ctx));
            return switch (arrayKind) {
                case INPUT_ARRAY -> ctx.getInput(idx);
                case OUTPUT_ARRAY -> ctx.getOutput(idx);
                case USER_ARRAY -> ctx.getArraySlotElement(arraySlot, idx);
            };
        }
    }

    static class FunctionCallExpr implements Expr {
        final String originalName;
        final String funcName;
        final BuiltinOp op;
        final List<Expr> args;
        final int line;
        UserFunction resolvedFn;
        ArrayKind arrLenKind = ArrayKind.USER_ARRAY;
        int arrLenSlot = -1;

        FunctionCallExpr(String funcName, List<Expr> args, int line) {
            this.originalName = funcName;
            this.funcName = funcName.toLowerCase(Locale.ROOT);
            this.op = resolveBuiltinOp(this.funcName);
            this.args = args;
            this.line = line;
        }

        private static BuiltinOp resolveBuiltinOp(String name) {
            return switch (name) {
                case "__arrlen" -> BuiltinOp.ARRLEN;
                case "sin" -> BuiltinOp.SIN;
                case "cos" -> BuiltinOp.COS;
                case "tan" -> BuiltinOp.TAN;
                case "asin" -> BuiltinOp.ASIN;
                case "acos" -> BuiltinOp.ACOS;
                case "atan" -> BuiltinOp.ATAN;
                case "atan2" -> BuiltinOp.ATAN2;
                case "sinh" -> BuiltinOp.SINH;
                case "cosh" -> BuiltinOp.COSH;
                case "tanh" -> BuiltinOp.TANH;
                case "sqrt" -> BuiltinOp.SQRT;
                case "cbrt" -> BuiltinOp.CBRT;
                case "abs" -> BuiltinOp.ABS;
                case "exp" -> BuiltinOp.EXP;
                case "log", "ln" -> BuiltinOp.LOG;
                case "log10" -> BuiltinOp.LOG10;
                case "pow" -> BuiltinOp.POW;
                case "min" -> BuiltinOp.MIN;
                case "max" -> BuiltinOp.MAX;
                case "floor" -> BuiltinOp.FLOOR;
                case "ceil" -> BuiltinOp.CEIL;
                case "round" -> BuiltinOp.ROUND;
                case "signum", "sign", "sgn" -> BuiltinOp.SIGNUM;
                default -> BuiltinOp.USER_FN;
            };
        }

        @Override
        public double eval(ExecutionContext ctx) {
            if (op == BuiltinOp.ARRLEN) {
                return ctx.getArraySlotLength(arrLenKind, arrLenSlot);
            }
            if (op == BuiltinOp.USER_FN) {
                UserFunction fn = resolvedFn != null ? resolvedFn : ctx.activeFunctions.get(funcName);
                if (fn == null) {
                    return 0.0;
                }
                int n = args.size();
                double[] argVals = new double[n];
                for (int i = 0; i < n; i++) {
                    argVals[i] = args.get(i).eval(ctx);
                }
                return ctx.callUserFunction(fn, argVals);
            }
            double a0 = !args.isEmpty() ? args.get(0).eval(ctx) : 0.0;
            double a1 = args.size() > 1 ? args.get(1).eval(ctx) : 0.0;

            return switch (op) {
                case SIN -> Math.sin(a0);
                case COS -> Math.cos(a0);
                case TAN -> Math.tan(a0);
                case ASIN -> Math.asin(a0);
                case ACOS -> Math.acos(a0);
                case ATAN -> Math.atan(a0);
                case ATAN2 -> Math.atan2(a0, a1);
                case SINH -> Math.sinh(a0);
                case COSH -> Math.cosh(a0);
                case TANH -> Math.tanh(a0);
                case SQRT -> Math.sqrt(a0);
                case CBRT -> Math.cbrt(a0);
                case ABS -> Math.abs(a0);
                case EXP -> Math.exp(a0);
                case LOG -> Math.log(a0);
                case LOG10 -> Math.log10(a0);
                case POW -> Math.pow(a0, a1);
                case MIN -> Math.min(a0, a1);
                case MAX -> Math.max(a0, a1);
                case FLOOR -> Math.floor(a0);
                case CEIL -> Math.ceil(a0);
                case ROUND -> Math.round(a0);
                case SIGNUM -> Math.signum(a0);
                default -> 0.0;
            };
        }
    }

    static class UnaryOpExpr implements Expr {
        final char op;
        final Expr operand;

        UnaryOpExpr(char op, Expr operand) {
            this.op = op;
            this.operand = operand;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            double v = operand.eval(ctx);
            return op == '-' ? -v : (v == 0.0 ? 1.0 : 0.0);
        }
    }

    static class BinaryOpExpr implements Expr {
        final BinOp op;
        final Expr left;
        final Expr right;

        BinaryOpExpr(String op, Expr left, Expr right) {
            this.op = switch (op) {
                case "+" -> BinOp.ADD;
                case "-" -> BinOp.SUB;
                case "*" -> BinOp.MUL;
                case "/" -> BinOp.DIV;
                case "%" -> BinOp.MOD;
                case "^" -> BinOp.POW;
                case "<" -> BinOp.LT;
                case "<=" -> BinOp.LE;
                case ">" -> BinOp.GT;
                case ">=" -> BinOp.GE;
                case "==" -> BinOp.EQ;
                case "!=" -> BinOp.NE;
                case "&&" -> BinOp.AND;
                case "||" -> BinOp.OR;
                default -> throw new IllegalArgumentException("Unsupported binary operator: " + op);
            };
            this.left = left;
            this.right = right;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            double l = left.eval(ctx);
            double r = right.eval(ctx);
            return switch (op) {
                case ADD -> l + r;
                case SUB -> l - r;
                case MUL -> l * r;
                case DIV -> r != 0.0 ? l / r : warnAndZero(ctx);
                case MOD -> r != 0.0 ? l % r : warnAndZero(ctx);
                case POW -> Math.pow(l, r);
                case LT -> l < r ? 1.0 : 0.0;
                case LE -> l <= r ? 1.0 : 0.0;
                case GT -> l > r ? 1.0 : 0.0;
                case GE -> l >= r ? 1.0 : 0.0;
                case EQ -> Math.abs(l - r) < 1e-12 ? 1.0 : 0.0;
                case NE -> Math.abs(l - r) >= 1e-12 ? 1.0 : 0.0;
                case AND -> (l != 0.0 && r != 0.0) ? 1.0 : 0.0;
                case OR -> (l != 0.0 || r != 0.0) ? 1.0 : 0.0;
            };
        }

        private static double warnAndZero(ExecutionContext ctx) {
            ctx.warnDivideByZero();
            return 0.0;
        }
    }

    static class TernaryExpr implements Expr {
        final Expr condition;
        final Expr thenExpr;
        final Expr elseExpr;

        TernaryExpr(Expr condition, Expr thenExpr, Expr elseExpr) {
            this.condition = condition;
            this.thenExpr = thenExpr;
            this.elseExpr = elseExpr;
        }

        @Override
        public double eval(ExecutionContext ctx) {
            return condition.eval(ctx) != 0.0 ? thenExpr.eval(ctx) : elseExpr.eval(ctx);
        }
    }

    // =========================================================================
    // Lexer & Recursive Descent Parser
    // =========================================================================

    private static List<Statement> parseStatements(String code) {
        return parseStatements(code, false);
    }

    private static List<Statement> parseStatements(String code, boolean insideFunction) {
        List<Statement> statements = new ArrayList<>();
        Lexer lexer = new Lexer(code);
        Parser parser = new Parser(lexer);

        while (parser.peek() != null && !parser.peek().isEOF()) {
            Statement s = parser.parseStatement();
            if (s != null) {
                statements.add(s);
            }
        }

        // A bare expression writes yOUT[0] only in formula mode (the script's single
        // top-level statement outside a function). Function-call statements everywhere
        // (including inside nested if/for/while blocks) execute for side effects without
        // clobbering outputs; stray declaration remnants become NO_OP.
        boolean allowFormulaOutput = !insideFunction && statements.size() == 1;
        rewriteExpressionStatements(statements, allowFormulaOutput);
        return statements;
    }

    private static void rewriteExpressionStatements(List<Statement> stmts, boolean allowFormulaOutput) {
        if (stmts == null) {
            return;
        }
        for (int i = 0; i < stmts.size(); i++) {
            Statement s = stmts.get(i);
            if (s instanceof ExpressionStatement es && !allowFormulaOutput) {
                stmts.set(i, es.expr instanceof FunctionCallExpr
                        ? new VoidCallStatement(es.expr, es.line) : NO_OP);
            } else if (s instanceof IfStatement ifs) {
                rewriteExpressionStatements(ifs.thenBranch, false);
                rewriteExpressionStatements(ifs.elseBranch, false);
            } else if (s instanceof ForStatement fs) {
                rewriteExpressionStatements(fs.body, false);
            } else if (s instanceof WhileStatement ws) {
                rewriteExpressionStatements(ws.body, false);
            }
        }
    }

    /** Synthetic no-op for stripped statements that must not clobber outputs. */
    static final class NoOpStatement implements Statement {
        @Override
        public void execute(ExecutionContext ctx) {
        }

        @Override
        public int line() {
            return 0;
        }
    }

    private static final Statement NO_OP = new NoOpStatement();

    private enum TokenType {
        NUMBER, IDENTIFIER, OPERATOR, LPAREN, RPAREN, LBRACKET, RBRACKET,
        LBRACE, RBRACE, COMMA, DOT, SEMICOLON, QUESTION, COLON, IF, ELSE, FOR, WHILE, BREAK, CONTINUE, RETURN, EOF
    }

    private static class Token {
        final TokenType type;
        final String text;
        final double numberValue;
        final int line;

        Token(TokenType type, String text) {
            this(type, text, 0.0, 1);
        }

        Token(TokenType type, String text, double numberValue, int line) {
            this.type = type;
            this.text = text;
            this.numberValue = numberValue;
            this.line = line;
        }

        boolean isEOF() {
            return type == TokenType.EOF;
        }
    }

    private static class Lexer {
        private final String input;
        private int pos = 0;
        private int line = 1;

        Lexer(String input) {
            this.input = input;
        }

        Token nextToken() {
            skipWhitespace();
            if (pos >= input.length()) {
                return new Token(TokenType.EOF, "", 0.0, line);
            }
            // Tokens never span lines (comments are stripped during normalization)
            final int tokenLine = line;

            char c = input.charAt(pos);

            // Numbers
            if (Character.isDigit(c) || (c == '.' && pos + 1 < input.length() && Character.isDigit(input.charAt(pos + 1)))) {
                int start = pos;
                while (pos < input.length() && (Character.isDigit(input.charAt(pos)) || input.charAt(pos) == '.')) {
                    pos++;
                }
                // Scientific notation (e.g. 1e-6)
                if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                    pos++;
                    if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                        pos++;
                    }
                    while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                        pos++;
                    }
                }
                String text = input.substring(start, pos);
                double val = Double.parseDouble(text);
                return new Token(TokenType.NUMBER, text, val, tokenLine);
            }

            // Identifiers / Keywords
            if (Character.isLetter(c) || c == '_') {
                int start = pos;
                while (pos < input.length() && (Character.isLetterOrDigit(input.charAt(pos)) || input.charAt(pos) == '_')) {
                    pos++;
                }
                String id = input.substring(start, pos);
                if (id.equals("if")) {
                    return new Token(TokenType.IF, id, 0.0, tokenLine);
                }
                if (id.equals("else")) {
                    return new Token(TokenType.ELSE, id, 0.0, tokenLine);
                }
                if (id.equals("for")) {
                    return new Token(TokenType.FOR, id, 0.0, tokenLine);
                }
                if (id.equals("while")) {
                    return new Token(TokenType.WHILE, id, 0.0, tokenLine);
                }
                if (id.equals("break")) {
                    return new Token(TokenType.BREAK, id, 0.0, tokenLine);
                }
                if (id.equals("continue")) {
                    return new Token(TokenType.CONTINUE, id, 0.0, tokenLine);
                }
                if (id.equals("return")) {
                    return new Token(TokenType.RETURN, id, 0.0, tokenLine);
                }
                return new Token(TokenType.IDENTIFIER, id, 0.0, tokenLine);
            }

            // Multi-char operators
            if (pos + 1 < input.length()) {
                String twoChar = input.substring(pos, pos + 2);
                if (twoChar.equals("==") || twoChar.equals("!=") || twoChar.equals("<=")
                        || twoChar.equals(">=") || twoChar.equals("&&") || twoChar.equals("||")) {
                    pos += 2;
                    return new Token(TokenType.OPERATOR, twoChar, 0.0, tokenLine);
                }
            }

            // Single-char operators and punctuation
            pos++;
            return switch (c) {
                case '(' -> new Token(TokenType.LPAREN, "(", 0.0, tokenLine);
                case ')' -> new Token(TokenType.RPAREN, ")", 0.0, tokenLine);
                case '[' -> new Token(TokenType.LBRACKET, "[", 0.0, tokenLine);
                case ']' -> new Token(TokenType.RBRACKET, "]", 0.0, tokenLine);
                case '{' -> new Token(TokenType.LBRACE, "{", 0.0, tokenLine);
                case '}' -> new Token(TokenType.RBRACE, "}", 0.0, tokenLine);
                case ',' -> new Token(TokenType.COMMA, ",", 0.0, tokenLine);
                case '.' -> new Token(TokenType.DOT, ".", 0.0, tokenLine);
                case ';' -> new Token(TokenType.SEMICOLON, ";", 0.0, tokenLine);
                case '?' -> new Token(TokenType.QUESTION, "?", 0.0, tokenLine);
                case ':' -> new Token(TokenType.COLON, ":", 0.0, tokenLine);
                case '+', '-', '*', '/', '%', '^', '<', '>', '=', '!' ->
                    new Token(TokenType.OPERATOR, String.valueOf(c), 0.0, tokenLine);
                default -> new Token(TokenType.OPERATOR, String.valueOf(c), 0.0, tokenLine);
            };
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                if (input.charAt(pos) == '\n') {
                    line++;
                }
                pos++;
            }
        }
    }

    private static class Parser {
        private final List<Token> tokens;
        private int pos = 0;

        Parser(Lexer lexer) {
            this.tokens = new ArrayList<>();
            Token t;
            do {
                t = lexer.nextToken();
                tokens.add(t);
            } while (!t.isEOF());
        }

        Token peek() {
            return peek(0);
        }

        Token peek(int offset) {
            int p = pos + offset;
            if (p < tokens.size()) {
                return tokens.get(p);
            }
            return new Token(TokenType.EOF, "");
        }

        Token consume() {
            if (pos < tokens.size()) {
                return tokens.get(pos++);
            }
            return new Token(TokenType.EOF, "");
        }

        Token consume(TokenType expected) {
            Token t = peek();
            if (t.type == expected) {
                return consume();
            }
            throw new RuntimeException("Expected token " + expected + " but got " + t.type + " ('" + t.text + "')");
        }

        Statement parseStatement() {
            final int statementLine = peek().line;
            if (peek().type == TokenType.SEMICOLON) {
                consume();
                return null;
            }

            if (peek().type == TokenType.IF) {
                return parseIfStatement(statementLine);
            }
            if (peek().type == TokenType.FOR) {
                return parseForStatement(statementLine);
            }
            if (peek().type == TokenType.WHILE) {
                return parseWhileStatement(statementLine);
            }
            if (peek().type == TokenType.BREAK) {
                consume(TokenType.BREAK);
                if (peek().type == TokenType.SEMICOLON) {
                    consume();
                }
                return new BreakStatement(statementLine);
            }
            if (peek().type == TokenType.CONTINUE) {
                consume(TokenType.CONTINUE);
                if (peek().type == TokenType.SEMICOLON) {
                    consume();
                }
                return new ContinueStatement(statementLine);
            }
            if (peek().type == TokenType.RETURN) {
                consume(TokenType.RETURN);
                if (peek().type == TokenType.SEMICOLON || peek().isEOF() || peek().type == TokenType.RBRACE) {
                    if (peek().type == TokenType.SEMICOLON) {
                        consume();
                    }
                    return new ReturnStatement(null, statementLine);
                }
                Expr val = parseExpression();
                if (peek().type == TokenType.SEMICOLON) {
                    consume();
                }
                return new ReturnStatement(val, statementLine);
            }

            // Check for comma-separated identifier declarations (e.g. "alpha, beta, d, q, theta;")
            if (peek().type == TokenType.IDENTIFIER && peek(1).type == TokenType.COMMA) {
                while (peek().type != TokenType.SEMICOLON && !peek().isEOF()) {
                    consume();
                }
                if (peek().type == TokenType.SEMICOLON) {
                    consume();
                }
                return null;
            }

            // Check if it's an assignment:
            if (isAssignment()) {
                Statement stmt = parseAssignmentNoSemi();
                if (peek().type == TokenType.SEMICOLON) {
                    consume();
                }
                return stmt;
            }

            // General expression statement
            Expr expr = parseExpression();
            if (peek().type == TokenType.SEMICOLON) {
                consume();
            }
            return new ExpressionStatement(expr, statementLine);
        }

        private Statement parseAssignmentNoSemi() {
            Token id = consume();
            if (peek().type == TokenType.DOT) {
                consume(TokenType.DOT);
                Token field = consume(TokenType.IDENTIFIER);
                consume(); // '='
                Expr value = parseExpression();
                return new PortAssignmentStatement(id.text, field.text, value, id.line);
            }
            Expr indexExpr = null;
            if (peek().type == TokenType.LBRACKET) {
                consume(TokenType.LBRACKET);
                indexExpr = parseExpression();
                consume(TokenType.RBRACKET);
            }
            consume(); // '='
            if (indexExpr == null && peek().type == TokenType.LBRACE) {
                consume(TokenType.LBRACE);
                List<Expr> elements = new ArrayList<>();
                if (peek().type != TokenType.RBRACE) {
                    elements.add(parseExpression());
                    while (peek().type == TokenType.COMMA) {
                        consume(TokenType.COMMA);
                        if (peek().type == TokenType.RBRACE) {
                            break;
                        }
                        elements.add(parseExpression());
                    }
                }
                consume(TokenType.RBRACE);
                return new ArrayLiteralAssignmentStatement(id.text, elements, id.line);
            }
            if (indexExpr == null && peek().type == TokenType.IDENTIFIER && "__new_array".equals(peek().text)) {
                consume(TokenType.IDENTIFIER);
                consume(TokenType.LPAREN);
                Expr sizeExpr = parseExpression();
                consume(TokenType.RPAREN);
                return new ArrayAllocStatement(id.text, sizeExpr, id.line);
            }
            Expr value = parseExpression();
            return new AssignmentStatement(id.text, indexExpr, value, id.line);
        }

        private Statement parseForStatement(int statementLine) {
            consume(TokenType.FOR);
            consume(TokenType.LPAREN);
            Statement init = null;
            if (peek().type != TokenType.SEMICOLON) {
                init = isAssignment() ? parseAssignmentNoSemi() : new ExpressionStatement(parseExpression(), statementLine);
            }
            consume(TokenType.SEMICOLON);
            Expr cond = null;
            if (peek().type != TokenType.SEMICOLON) {
                cond = parseExpression();
            }
            consume(TokenType.SEMICOLON);
            Statement update = null;
            if (peek().type != TokenType.RPAREN) {
                update = isAssignment() ? parseAssignmentNoSemi() : new ExpressionStatement(parseExpression(), statementLine);
            }
            consume(TokenType.RPAREN);
            List<Statement> body = parseBlockOrStatement();
            return new ForStatement(init, cond, update, body, statementLine);
        }

        private Statement parseWhileStatement(int statementLine) {
            consume(TokenType.WHILE);
            consume(TokenType.LPAREN);
            Expr cond = parseExpression();
            consume(TokenType.RPAREN);
            List<Statement> body = parseBlockOrStatement();
            return new WhileStatement(cond, body, statementLine);
        }

        private boolean isAssignment() {
            if (peek().type != TokenType.IDENTIFIER) {
                return false;
            }
            if (peek(1).type == TokenType.OPERATOR && peek(1).text.equals("=")) {
                return true;
            }
            if (peek(1).type == TokenType.DOT
                    && peek(2).type == TokenType.IDENTIFIER
                    && peek(3).type == TokenType.OPERATOR
                    && peek(3).text.equals("=")) {
                return true;
            }
            if (peek(1).type == TokenType.LBRACKET) {
                int depth = 0;
                for (int i = 1; i < tokens.size() - pos; i++) {
                    TokenType t = peek(i).type;
                    if (t == TokenType.LBRACKET) {
                        depth++;
                    } else if (t == TokenType.RBRACKET) {
                        depth--;
                        if (depth == 0) {
                            return peek(i + 1).type == TokenType.OPERATOR && peek(i + 1).text.equals("=");
                        }
                    } else if (t == TokenType.SEMICOLON || t == TokenType.EOF) {
                        break;
                    }
                }
            }
            return false;
        }

        private Statement parseIfStatement(int statementLine) {
            consume(TokenType.IF);
            consume(TokenType.LPAREN);
            Expr condition = parseExpression();
            consume(TokenType.RPAREN);

            List<Statement> thenBranch = parseBlockOrStatement();
            List<Statement> elseBranch = null;

            if (peek().type == TokenType.ELSE) {
                consume(TokenType.ELSE);
                elseBranch = parseBlockOrStatement();
            }

            return new IfStatement(condition, thenBranch, elseBranch, statementLine);
        }

        private List<Statement> parseBlockOrStatement() {
            List<Statement> list = new ArrayList<>();
            if (peek().type == TokenType.LBRACE) {
                consume(TokenType.LBRACE);
                while (peek().type != TokenType.RBRACE && !peek().isEOF()) {
                    Statement s = parseStatement();
                    if (s != null) {
                        list.add(s);
                    }
                }
                consume(TokenType.RBRACE);
            } else {
                Statement s = parseStatement();
                if (s != null) {
                    list.add(s);
                }
            }
            return list;
        }

        Expr parseExpression() {
            return parseTernary();
        }

        private Expr parseTernary() {
            Expr cond = parseLogicalOr();
            if (peek().type == TokenType.QUESTION) {
                consume();
                Expr thenExpr = parseExpression();
                consume(TokenType.COLON);
                Expr elseExpr = parseExpression();
                return new TernaryExpr(cond, thenExpr, elseExpr);
            }
            return cond;
        }

        private Expr parseLogicalOr() {
            Expr left = parseLogicalAnd();
            while (peek().type == TokenType.OPERATOR && peek().text.equals("||")) {
                String op = consume().text;
                Expr right = parseLogicalAnd();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseLogicalAnd() {
            Expr left = parseEquality();
            while (peek().type == TokenType.OPERATOR && peek().text.equals("&&")) {
                String op = consume().text;
                Expr right = parseEquality();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseEquality() {
            Expr left = parseRelational();
            while (peek().type == TokenType.OPERATOR && (peek().text.equals("==") || peek().text.equals("!="))) {
                String op = consume().text;
                Expr right = parseRelational();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseRelational() {
            Expr left = parseAdditive();
            while (peek().type == TokenType.OPERATOR && (peek().text.equals("<") || peek().text.equals("<=")
                    || peek().text.equals(">") || peek().text.equals(">="))) {
                String op = consume().text;
                Expr right = parseAdditive();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseAdditive() {
            Expr left = parseMultiplicative();
            while (peek().type == TokenType.OPERATOR && (peek().text.equals("+") || peek().text.equals("-"))) {
                String op = consume().text;
                Expr right = parseMultiplicative();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseMultiplicative() {
            Expr left = parsePower();
            while (peek().type == TokenType.OPERATOR && (peek().text.equals("*") || peek().text.equals("/") || peek().text.equals("%"))) {
                String op = consume().text;
                Expr right = parsePower();
                left = new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parsePower() {
            Expr left = parseUnary();
            if (peek().type == TokenType.OPERATOR && peek().text.equals("^")) {
                String op = consume().text;
                Expr right = parsePower(); // right-associative
                return new BinaryOpExpr(op, left, right);
            }
            return left;
        }

        private Expr parseUnary() {
            if (peek().type == TokenType.OPERATOR && (peek().text.equals("-") || peek().text.equals("!"))) {
                char op = consume().text.charAt(0);
                Expr operand = parseUnary();
                return new UnaryOpExpr(op, operand);
            }
            return parsePrimary();
        }

        private Expr parsePrimary() {
            Token t = peek();
            if (t.type == TokenType.NUMBER) {
                consume();
                return new NumberLiteral(t.numberValue);
            }
            if (t.type == TokenType.LPAREN) {
                consume(TokenType.LPAREN);
                Expr expr = parseExpression();
                consume(TokenType.RPAREN);
                return expr;
            }
            if (t.type == TokenType.IDENTIFIER) {
                Token id = consume();
                return parseExprStartingWithIdent(id, null);
            }
            throw new RuntimeException("Unexpected token in expression: " + t.text);
        }

        private Expr parseExprStartingWithIdent(Token id, Expr preParsedIndex) {
            // Namespaced port access: in.<name> / out.<name>
            if (peek().type == TokenType.DOT && peek(1).type == TokenType.IDENTIFIER) {
                consume(TokenType.DOT);
                Token field = consume(TokenType.IDENTIFIER);
                return new PortAccessExpr(id.text, field.text);
            }
            // Function call: ident(arg1, arg2...)
            if (peek().type == TokenType.LPAREN) {
                consume(TokenType.LPAREN);
                List<Expr> args = new ArrayList<>();
                if (peek().type != TokenType.RPAREN) {
                    args.add(parseExpression());
                    while (peek().type == TokenType.COMMA) {
                        consume(TokenType.COMMA);
                        args.add(parseExpression());
                    }
                }
                consume(TokenType.RPAREN);
                return new FunctionCallExpr(id.text, args, id.line);
            }

            // Array indexing: ident[index]
            if (preParsedIndex != null) {
                return new ArrayAccessExpr(id.text, preParsedIndex);
            }
            if (peek().type == TokenType.LBRACKET) {
                consume(TokenType.LBRACKET);
                Expr index = parseExpression();
                consume(TokenType.RBRACKET);
                return new ArrayAccessExpr(id.text, index);
            }

            // Simple variable
            return new VariableExpr(id.text);
        }
    }
}
