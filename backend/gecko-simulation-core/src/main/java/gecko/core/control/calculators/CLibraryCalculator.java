/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 */
package gecko.core.control.calculators;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * NativeC v2: control block (typ 88) that binds a user-built host shared
 * library implementing the {@code gecko_c_block.h} contract.
 *
 * <p>Firmware-in-the-loop: the user builds their microcontroller control code
 * with their own toolchain into a {@code .dll}/{@code .so}/{@code .dylib};
 * Gecko never compiles C. Required library symbol: {@code gecko_step};
 * optional: {@code gecko_init}, {@code gecko_deinit}.</p>
 *
 * <p>Loading uses the FFM API. The library file is copied to a unique temp
 * file per simulation run, so (a) the user's original file is never locked —
 * it can be rebuilt while the app is open — and (b) every run loads a fresh
 * library image, giving C/C++ static objects a power-on-reset semantics that
 * matches the real device.</p>
 *
 * <p>Failure contract (mirrors {@link ScriptBlockCalculator}): if the library
 * or a required symbol cannot be loaded, outputs hold at their initial values,
 * the error is logged once and available via {@link #getLoadError()}.</p>
 */
public final class CLibraryCalculator extends AbstractControlCalculatable
        implements InitializableAtSimulationStart, AutoCloseable {

    private static final Logger LOGGER = LogManager.getLogger(CLibraryCalculator.class);

    public static final int EXEC_EVERY_STEP = 0;
    public static final int EXEC_FIXED_FREQUENCY = 1;
    public static final int EXEC_EXTERNAL_TRIGGER = 2;

    public static final int SLOW_DISABLED = 0;
    public static final int SLOW_FIXED_FREQUENCY = 1;
    public static final int SLOW_DIVIDER_OF_FAST = 2;

    /** Parameter-map key prefix for NativeC runtime parameter overrides. */
    public static final String PARAM_OVERRIDE_PREFIX = "nativeCParam.";

    private static final Pattern PARAM_NAME_PATTERN = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

    /**
     * Optional multi-rate scheduling configuration for microcontroller SIL execution.
     *
     * <p>When {@code execMode == EXEC_EXTERNAL_TRIGGER}, the last input pin
     * ({@code xIN[n_in - 1]}) acts as the rising-edge trigger (typically wired
     * from {@code CTRL_PWM_3PH.adc_trig}).</p>
     */
    public record ScheduleConfig(
            int execMode,
            double fastFreqHz,
            int triggerDivider,
            int pipelineDelaySteps,
            int slowTaskMode,
            double slowFreqHz,
            int slowDividerM
    ) {
        /** Default backward-compatible configuration: invoke {@code gecko_step} every timestep. */
        public static ScheduleConfig everyStep() {
            return new ScheduleConfig(EXEC_EVERY_STEP, 0.0, 1, 0, SLOW_DISABLED, 0.0, 1);
        }
    }

    private final String libraryPath;
    private final String circuitFilePath;
    private final String nativeLibraryDir;
    private final ScheduleConfig schedule;
    private final ControlBlockConfig blockConfig;
    private final ControlTaskScheduler scheduler;
    private final List<MethodHandle> taskHandles = new ArrayList<>();
    private final boolean multiTaskMode;
    private final Arena arena;
    private MemorySegment xSegment;
    private MemorySegment ySegment;
    private MethodHandle stepHandle;
    private MethodHandle slowStepHandle;
    private MethodHandle paramSetHandle;
    private MethodHandle paramCountHandle;
    private MethodHandle paramNameHandle;
    private Runnable initHook;
    private Runnable deinitHook;
    private String loadError;
    private String blockName = "";
    private Map<String, Double> parameterOverrides = Map.of();
    private Map<String, String> invalidParameterOverrides = Map.of();
    private final List<String> appliedParameterOverrides = new ArrayList<>();
    private final Map<String, String> rejectedParameterOverrides = new LinkedHashMap<>();
    private boolean initCalled;

    // Scheduling state
    private boolean fastInitialized;
    private boolean slowInitialized;
    private boolean prevTrig;
    private long trigEdgeCount;
    private long fastCallCount;
    private long nextFastTick;
    private long nextSlowTick;
    private double lastFastTime;
    private double lastSlowTime;
    private Deque<double[]> outputPipeline;
    private double[] xScratch = new double[0];
    private double[] yScratch = new double[0];
    private double[] emittedScratch = new double[0];

    public CLibraryCalculator(final int noInputs, final int noOutputs, final String libraryPath) {
        this(noInputs, noOutputs, libraryPath, null, null, ScheduleConfig.everyStep());
    }

    public CLibraryCalculator(final int noInputs, final int noOutputs,
                              final String libraryPath, final String circuitFilePath) {
        this(noInputs, noOutputs, libraryPath, circuitFilePath, null, ScheduleConfig.everyStep());
    }

    public CLibraryCalculator(final int noInputs, final int noOutputs,
                              final String libraryPath, final String circuitFilePath,
                              final String nativeLibraryDir) {
        this(noInputs, noOutputs, libraryPath, circuitFilePath, nativeLibraryDir, ScheduleConfig.everyStep());
    }

    public CLibraryCalculator(final int noInputs, final int noOutputs,
                              final String libraryPath, final String circuitFilePath,
                              final String nativeLibraryDir,
                              final ScheduleConfig schedule) {
        this(noInputs, noOutputs, libraryPath, circuitFilePath, nativeLibraryDir, schedule, null);
    }

    public CLibraryCalculator(final int noInputs, final int noOutputs,
                              final String libraryPath, final String circuitFilePath,
                              final String nativeLibraryDir,
                              final ScheduleConfig schedule,
                              final ControlBlockConfig blockConfig) {
        super(noInputs, noOutputs);
        this.libraryPath = libraryPath;
        this.circuitFilePath = circuitFilePath;
        this.nativeLibraryDir = nativeLibraryDir;
        this.schedule = schedule != null ? schedule : ScheduleConfig.everyStep();
        this.blockConfig = blockConfig != null ? blockConfig : ControlBlockConfig.empty();
        this.multiTaskMode = !this.blockConfig.tasks().isEmpty();
        this.scheduler = this.multiTaskMode ? new ControlTaskScheduler(this.blockConfig.tasks()) : null;
        this.arena = Arena.ofAuto();
    }

    public ControlBlockConfig getBlockConfig() {
        return blockConfig;
    }

    public ControlTaskScheduler getScheduler() {
        return scheduler;
    }

    /**
     * Returns {@code true} if this C-library block has at least one time-predictable
     * periodic event source (multi-task scheduler or legacy fixed-frequency fast/slow tick).
     */
    public boolean hasPeriodicEvents() {
        if (multiTaskMode && scheduler != null) {
            return scheduler.hasPeriodicEvents();
        }
        return (schedule.execMode() == EXEC_FIXED_FREQUENCY
                && Double.isFinite(schedule.fastFreqHz()) && schedule.fastFreqHz() > 0.0
                && (1.0 / schedule.fastFreqHz()) > 0.0)
                || (schedule.slowTaskMode() == SLOW_FIXED_FREQUENCY
                && Double.isFinite(schedule.slowFreqHz()) && schedule.slowFreqHz() > 0.0
                && (1.0 / schedule.slowFreqHz()) > 0.0);
    }

    /**
     * Returns the earliest upcoming scheduled tick time strictly after {@code currentTime} [s]
     * for either multi-task mode (delegating to {@link ControlTaskScheduler}) or legacy
     * fixed-frequency fast/slow scheduling, or {@link Double#POSITIVE_INFINITY} if none.
     *
     * <p>In legacy mode, an uninitialized task returns {@link Double#POSITIVE_INFINITY} because
     * its first firing occurs immediately on the next evaluation call.</p>
     *
     * @param currentTime current simulation time [s]
     * @return next scheduled event time strictly after {@code currentTime}, or
     *         {@link Double#POSITIVE_INFINITY} when uninitialized or non-periodic
     */
    public double nextEventTime(final double currentTime) {
        if (!Double.isFinite(currentTime)) {
            return Double.POSITIVE_INFINITY;
        }
        if (multiTaskMode && scheduler != null) {
            return scheduler.nextEventTime(currentTime);
        }
        final double t = Math.max(0.0, currentTime);
        double best = Double.POSITIVE_INFINITY;
        if (schedule.execMode() == EXEC_FIXED_FREQUENCY
                && Double.isFinite(schedule.fastFreqHz()) && schedule.fastFreqHz() > 0.0) {
            best = Math.min(best, nextLegacyFixedTick(t, schedule.fastFreqHz(), fastInitialized, nextFastTick));
        }
        if (schedule.slowTaskMode() == SLOW_FIXED_FREQUENCY
                && Double.isFinite(schedule.slowFreqHz()) && schedule.slowFreqHz() > 0.0) {
            best = Math.min(best, nextLegacyFixedTick(t, schedule.slowFreqHz(), slowInitialized, nextSlowTick));
        }
        return best;
    }

    private static double nextLegacyFixedTick(final double t, final double freqHz,
                                              final boolean initialized, final long nextTick) {
        if (!initialized || !Double.isFinite(freqHz) || freqHz <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        final double period = 1.0 / freqHz;
        if (period <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        final double timeEps = Math.max(1e-15, 1e-12 * period);
        double tNext = nextTick * period;
        if (tNext <= t + timeEps) {
            long k = (long) Math.floor(t / period + 1e-9) + 1L;
            tNext = k * period;
        }
        return tNext;
    }

    /** Load error, or null when the library bound successfully. */
    public String getLoadError() {
        return loadError;
    }

    /** Sets the schematic block name used to qualify override diagnostics. */
    public void setBlockName(final String blockName) {
        this.blockName = blockName != null ? blockName : "";
    }

    public String getBlockName() {
        return blockName;
    }

    /**
     * Registers per-run library parameter overrides (unqualified parameter
     * names mapped to finite values) to pass to {@code gecko_param_set}
     * before {@code gecko_init} runs.
     */
    public void setParameterOverrides(final Map<String, Double> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            this.parameterOverrides = Map.of();
            this.invalidParameterOverrides = Map.of();
            return;
        }
        Map<String, Double> copy = new LinkedHashMap<>();
        Map<String, String> invalid = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : overrides.entrySet()) {
            String key = entry.getKey();
            Double val = entry.getValue();
            if (key == null) {
                continue;
            }
            if (val == null || !Double.isFinite(val)) {
                invalid.put(key, "value must be finite");
                continue;
            }
            copy.put(key, val);
        }
        this.parameterOverrides = copy.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(copy);
        this.invalidParameterOverrides = invalid.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(invalid);
    }

    public Map<String, Double> getParameterOverrides() {
        return parameterOverrides;
    }

    /** Parameter names accepted by {@code gecko_param_set} during the last run. */
    public List<String> getAppliedParameterOverrides() {
        return List.copyOf(appliedParameterOverrides);
    }

    /** Rejected parameter overrides mapped to a human-readable reason. */
    public Map<String, String> getRejectedParameterOverrides() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(rejectedParameterOverrides));
    }

    /** Fully qualified ({@code Block.param}) paths of rejected overrides. */
    public List<String> getRejectedParameterOverridePaths() {
        List<String> paths = new ArrayList<>(rejectedParameterOverrides.size());
        for (String name : rejectedParameterOverrides.keySet()) {
            paths.add(qualifiedParameterPath(name));
        }
        return paths;
    }

    public String qualifiedParameterPath(final String name) {
        return (blockName == null || blockName.isBlank()) ? name : blockName + "." + name;
    }

    /** True for a valid NativeC parameter name ({@code [A-Za-z_][A-Za-z0-9_]*}). */
    public static boolean isValidParameterName(final String name) {
        return name != null && PARAM_NAME_PATTERN.matcher(name).matches();
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        close();
        fastInitialized = false;
        slowInitialized = false;
        prevTrig = false;
        trigEdgeCount = 0L;
        fastCallCount = 0L;
        nextFastTick = 0L;
        nextSlowTick = 0L;
        lastFastTime = 0.0;
        lastSlowTime = 0.0;
        stepHandle = null;
        slowStepHandle = null;
        initHook = null;
        deinitHook = null;
        taskHandles.clear();
        appliedParameterOverrides.clear();
        rejectedParameterOverrides.clear();
        if (!invalidParameterOverrides.isEmpty()) {
            rejectedParameterOverrides.putAll(invalidParameterOverrides);
        }
        loadError = null;
        initCalled = false;
        paramSetHandle = null;
        paramCountHandle = null;
        paramNameHandle = null;
        if (scheduler != null) {
            scheduler.reset(_outputSignal.length);
        }
        int delay = Math.max(0, Math.min(64, schedule.pipelineDelaySteps()));
        outputPipeline = new ArrayDeque<>();
        int nOut = Math.max(1, _outputSignal.length);
        for (int i = 0; i < delay; i++) {
            outputPipeline.addLast(new double[nOut]);
        }
        if (libraryPath == null || libraryPath.isBlank()) {
            loadError = "no library path configured";
            rejectAllParameterOverrides("NativeC block has no library path configured");
            LOGGER.warn("NativeC block has no library path - outputs hold at initial value");
            return;
        }
        try {
            loadAndBind();
        } catch (Throwable t) {
            loadError = "cannot load '" + libraryPath + "': " + t.getMessage();
            rejectAllParameterOverrides("NativeC library failed to load");
            LOGGER.warn("NativeC block load failed: {}", loadError);
        }
    }

    static String normalizeLibraryPath(final String libraryPath) {
        if (libraryPath == null || libraryPath.isEmpty()) {
            return libraryPath;
        }
        if (!libraryPath.startsWith("/")
                && !libraryPath.startsWith("\\")
                && !(libraryPath.length() >= 3
                        && Character.isLetter(libraryPath.charAt(0))
                        && libraryPath.charAt(1) == ':'
                        && (libraryPath.charAt(2) == '\\' || libraryPath.charAt(2) == '/'))) {
            return libraryPath.replace('\\', '/');
        }
        return libraryPath;
    }

    private Path resolveLibraryPath() {
        final Path raw = Path.of(normalizeLibraryPath(libraryPath));
        if (raw.isAbsolute()) {
            return raw;
        }
        Path circuitRelative = null;
        // Prefer a real library next to the circuit file over a session-staged copy.
        // Desktop attachments therefore pick up rebuilt binaries and keep subdirectory
        // paths; staged files remain the fallback for browser-opened circuits.
        if (circuitFilePath != null && !circuitFilePath.isBlank()) {
            final Path circuitRef = Path.of(circuitFilePath);
            // Only treat circuitFilePath as a disk location when it actually includes a directory;
            // browser File->Open only supplies a bare filename without folder context.
            if (circuitRef.getParent() != null) {
                final Path parent = circuitRef.toAbsolutePath().getParent();
                if (parent != null) {
                    circuitRelative = parent.resolve(raw).normalize();
                    if (Files.isRegularFile(circuitRelative)) {
                        return circuitRelative;
                    }
                }
            }
        }
        if (nativeLibraryDir != null && !nativeLibraryDir.isBlank()) {
            final Path stagedDir = Path.of(nativeLibraryDir);
            final Path stagedRelative = stagedDir.resolve(raw).normalize();
            if (Files.isRegularFile(stagedRelative)) {
                return stagedRelative;
            }
            if (raw.getFileName() != null) {
                final Path stagedByName = stagedDir.resolve(raw.getFileName()).normalize();
                if (Files.isRegularFile(stagedByName)) {
                    return stagedByName;
                }
            }
        }
        if (circuitRelative != null) {
            if (!Files.isRegularFile(raw)) {
                return circuitRelative;
            }
        }
        if (!Files.isRegularFile(raw)
                && (circuitFilePath == null || circuitFilePath.isBlank()
                || Path.of(circuitFilePath).getParent() == null)) {
            throw new IllegalArgumentException(
                    "library file '" + libraryPath + "' not found "
                    + "(circuit folder path unavailable in browser mode; "
                    + "click 'Attach Library...' in Properties or Diagnostics, or set an absolute path)");
        }
        return raw;
    }

    private void loadAndBind() throws Throwable {
        final Path source = resolveLibraryPath();
        if (!Files.isRegularFile(source)) {
            throw new IllegalArgumentException("library file not found: " + source.toAbsolutePath());
        }
        // unique per-run copy: user file stays unlocked, fresh C statics per run
        final String fileName = source.getFileName().toString();
        final String suffix = fileName.contains(".")
                ? fileName.substring(fileName.lastIndexOf('.')) : ".bin";
        final Path copy = Files.createTempFile("gecko-nativec-", suffix);
        Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING);
        copy.toFile().deleteOnExit();

        final SymbolLookup symbols = SymbolLookup.libraryLookup(copy, arena);
        final Linker linker = Linker.nativeLinker();

        final FunctionDescriptor stepDesc = FunctionDescriptor.ofVoid(
                ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                ValueLayout.JAVA_DOUBLE, ValueLayout.JAVA_DOUBLE);

        final Optional<MemorySegment> step = symbols.find("gecko_step");
        stepHandle = step.map(seg -> linker.downcallHandle(seg, stepDesc)).orElse(null);

        final Optional<MemorySegment> slowStep = symbols.find("gecko_slow_step");
        slowStepHandle = slowStep.map(seg -> linker.downcallHandle(seg, stepDesc)).orElse(null);

        if (multiTaskMode) {
            boolean anyBound = false;
            for (int i = 0; i < blockConfig.tasks().size(); i++) {
                String taskName = blockConfig.tasks().get(i).name();
                String exportName = "gecko_task_" + taskName;
                Optional<MemorySegment> sym = symbols.find(exportName);
                MethodHandle handle = sym.map(seg -> linker.downcallHandle(seg, stepDesc)).orElse(null);
                if (handle == null && i == 0 && stepHandle != null) {
                    handle = stepHandle;
                } else if (handle == null && i == 1 && slowStepHandle != null) {
                    handle = slowStepHandle;
                }
                if (handle != null) {
                    anyBound = true;
                } else {
                    LOGGER.warn("NativeC task '{}' could not find symbol '{}' (or fallback) in '{}'",
                            taskName, exportName, libraryPath);
                }
                taskHandles.add(handle);
            }
            if (!anyBound) {
                throw new IllegalArgumentException("no matching gecko_task_* or gecko_step symbols found");
            }
        } else {
            if (stepHandle == null) {
                throw new IllegalArgumentException("required symbol gecko_step not found");
            }
            if (schedule.slowTaskMode() != SLOW_DISABLED && slowStepHandle == null) {
                LOGGER.warn("NativeC slow task mode {} configured but library '{}' exports no gecko_slow_step; slow task disabled",
                        schedule.slowTaskMode(), libraryPath);
            }
        }

        initHook = optionalVoid(symbols, linker, "gecko_init");
        deinitHook = optionalVoid(symbols, linker, "gecko_deinit");

        final FunctionDescriptor paramSetDesc = FunctionDescriptor.of(
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_DOUBLE);
        final Optional<MemorySegment> paramSet = symbols.find("gecko_param_set");
        paramSetHandle = paramSet.map(seg -> linker.downcallHandle(seg, paramSetDesc)).orElse(null);
        final FunctionDescriptor paramCountDesc = FunctionDescriptor.of(ValueLayout.JAVA_INT);
        paramCountHandle = symbols.find("gecko_param_count")
                .map(seg -> linker.downcallHandle(seg, paramCountDesc)).orElse(null);
        final FunctionDescriptor paramNameDesc = FunctionDescriptor.of(
                ValueLayout.ADDRESS, ValueLayout.JAVA_INT);
        paramNameHandle = symbols.find("gecko_param_name")
                .map(seg -> linker.downcallHandle(seg, paramNameDesc)).orElse(null);

        xSegment = arena.allocate(ValueLayout.JAVA_DOUBLE,
                Math.max(1, _inputSignal.length));
        ySegment = arena.allocate(ValueLayout.JAVA_DOUBLE,
                Math.max(1, _outputSignal.length));

        // Apply runtime parameter overrides after loading and before gecko_init() so
        // initialization derives/resets controller state from the overridden values.
        applyParameterOverrides();

        if (initHook != null) {
            initHook.run();
        }
        initCalled = true;
    }

    private void applyParameterOverrides() {
        if (parameterOverrides.isEmpty()) {
            return;
        }
        if (paramSetHandle == null) {
            rejectAllParameterOverrides("library does not export gecko_param_set");
            return;
        }
        for (Map.Entry<String, Double> entry : new TreeMap<>(parameterOverrides).entrySet()) {
            final String name = entry.getKey();
            final double value = entry.getValue();
            if (!isValidParameterName(name)) {
                rejectedParameterOverrides.put(name, "invalid parameter name");
                continue;
            }
            try {
                final MemorySegment nameSegment = arena.allocateFrom(name);
                final int rc = (int) paramSetHandle.invokeExact(nameSegment, value);
                if (rc > 0) {
                    appliedParameterOverrides.add(name);
                } else if (rc == 0) {
                    rejectedParameterOverrides.put(name, unknownParameterReason());
                } else {
                    rejectedParameterOverrides.put(name, "rejected by library (code " + rc + ")");
                }
            } catch (Throwable t) {
                rejectedParameterOverrides.put(name, "gecko_param_set failed: " + t.getMessage());
            }
        }
    }

    private String unknownParameterReason() {
        final List<String> declared = declaredParameterNames();
        if (declared.isEmpty()) {
            return "unknown parameter";
        }
        return "unknown parameter (available: " + String.join(", ", declared) + ")";
    }

    private List<String> declaredParameterNames() {
        if (paramCountHandle == null || paramNameHandle == null) {
            return List.of();
        }
        try {
            final int count = (int) paramCountHandle.invokeExact();
            if (count <= 0) {
                return List.of();
            }
            final List<String> names = new ArrayList<>();
            final int limit = Math.min(count, 1024);
            for (int i = 0; i < limit; i++) {
                final MemorySegment ptr = (MemorySegment) paramNameHandle.invokeExact(i);
                if (ptr == null || ptr.address() == 0L) {
                    continue;
                }
                final String name = ptr.reinterpret(1024).getString(0);
                if (name != null && !name.isBlank()) {
                    names.add(name);
                }
            }
            return names;
        } catch (Throwable t) {
            return List.of();
        }
    }

    private void rejectAllParameterOverrides(final String reason) {
        if (parameterOverrides.isEmpty()) {
            return;
        }
        for (String name : new TreeMap<>(parameterOverrides).keySet()) {
            rejectedParameterOverrides.put(name, reason);
        }
    }

    private static Runnable optionalVoid(SymbolLookup symbols, Linker linker, String name) {
        final Optional<MemorySegment> symbol = symbols.find(name);
        if (symbol.isEmpty()) {
            return null;
        }
        final MethodHandle handle = linker.downcallHandle(symbol.get(), FunctionDescriptor.ofVoid());
        return () -> {
            try {
                handle.invokeExact();
            } catch (Throwable t) {
                LOGGER.warn("optional hook {} threw: {}", name, t.getMessage());
            }
        };
    }

    @Override
    public void calculateYOUT(final double deltaT) {
        if (loadError != null || (multiTaskMode ? taskHandles.isEmpty() : stepHandle == null)) {
            // failure contract: outputs hold at their initial values
            return;
        }
        if (multiTaskMode && scheduler != null) {
            calculateMultiTask(deltaT);
            return;
        }
        final double t = getSimulationTime();
        final int nIn = _inputSignal.length;

        final boolean fastDue = isFastDue(t, nIn);
        final boolean slowDue = isSlowDue(t, fastDue);
        if (!fastDue && !slowDue) {
            return;
        }

        final int nOut = _outputSignal.length;
        ensureScratchArrays(nIn, nOut);
        for (int i = 0; i < nIn; i++) {
            final double[] in = _inputSignal[i];
            xScratch[i] = (in != null && in.length > 0) ? in[0] : 0.0;
        }
        if (nIn > 0) {
            MemorySegment.copy(xScratch, 0, xSegment, ValueLayout.JAVA_DOUBLE, 0L, nIn);
        }

        // Slow outer-loop callback runs BEFORE fast inner-loop on shared ticks
        if (slowDue && slowStepHandle != null) {
            final double dtSlow = (slowInitialized && t > lastSlowTime)
                    ? (t - lastSlowTime)
                    : defaultSlowPeriod(deltaT);
            try {
                slowStepHandle.invokeExact(xSegment, nIn, ySegment, nOut, t, dtSlow);
            } catch (Throwable ex) {
                LOGGER.warn("gecko_slow_step invocation failed: {}", ex.getMessage(), ex);
            }
            lastSlowTime = t;
            slowInitialized = true;
        }

        if (fastDue) {
            final double dtFast = (fastInitialized && t > lastFastTime)
                    ? (t - lastFastTime)
                    : defaultFastPeriod(deltaT);
            try {
                stepHandle.invokeExact(xSegment, nIn, ySegment, nOut, t, dtFast);
            } catch (Throwable ex) {
                LOGGER.warn("gecko_step invocation failed: {}", ex.getMessage(), ex);
                return;
            }
            lastFastTime = t;
            fastCallCount++;
            fastInitialized = true;
        }

        final int delay = Math.max(0, Math.min(64, schedule.pipelineDelaySteps()));
        if (delay > 0) {
            if (fastDue) {
                final double[] recycled = outputPipeline.isEmpty()
                        ? new double[nOut]
                        : outputPipeline.removeFirst();
                for (int i = 0; i < nOut && i < recycled.length; i++) {
                    final double[] out = _outputSignal[i];
                    if (out != null && out.length > 0) {
                        out[0] = recycled[i];
                    }
                }
                final int count = Math.min(recycled.length, nOut);
                if (count > 0) {
                    MemorySegment.copy(ySegment, ValueLayout.JAVA_DOUBLE, 0L, recycled, 0, count);
                }
                outputPipeline.addLast(recycled);
            }
        } else {
            if (nOut > 0) {
                MemorySegment.copy(ySegment, ValueLayout.JAVA_DOUBLE, 0L, yScratch, 0, nOut);
            }
            for (int i = 0; i < nOut; i++) {
                final double[] out = _outputSignal[i];
                if (out != null && out.length > 0) {
                    out[0] = yScratch[i];
                }
            }
        }
    }

    private void ensureScratchArrays(final int nIn, final int nOut) {
        if (xScratch.length < nIn) {
            xScratch = new double[nIn];
        }
        if (yScratch.length < nOut) {
            yScratch = new double[nOut];
            emittedScratch = new double[nOut];
        } else if (emittedScratch.length < nOut) {
            emittedScratch = new double[nOut];
        }
    }

    private void calculateMultiTask(final double deltaT) {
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

        final int nIn = _inputSignal.length;
        final int nOut = _outputSignal.length;
        ensureScratchArrays(nIn, nOut);
        for (int i = 0; i < nIn; i++) {
            final double[] in = _inputSignal[i];
            xScratch[i] = (in != null && in.length > 0) ? in[0] : 0.0;
        }
        if (nIn > 0) {
            MemorySegment.copy(xScratch, 0, xSegment, ValueLayout.JAVA_DOUBLE, 0L, nIn);
        }
        // Seed ySegment from current outputs so tasks preserve untouched channels
        for (int i = 0; i < nOut; i++) {
            final double[] out = _outputSignal[i];
            yScratch[i] = (out != null && out.length > 0) ? out[0] : 0.0;
        }
        if (nOut > 0) {
            MemorySegment.copy(yScratch, 0, ySegment, ValueLayout.JAVA_DOUBLE, 0L, nOut);
        }

        final double[] computed = yScratch;
        final double[] emitted = emittedScratch;
        for (ControlTaskScheduler.TaskSlot slot : scheduler.slots()) {
            if (!due[slot.index]) {
                continue;
            }
            MethodHandle handle = slot.index < taskHandles.size() ? taskHandles.get(slot.index) : null;
            if (handle == null) {
                continue;
            }
            final double dtTask = scheduler.markFiredAndComputeDt(slot, t, deltaT);
            try {
                handle.invokeExact(xSegment, nIn, ySegment, nOut, t, dtTask);
            } catch (Throwable ex) {
                LOGGER.warn("NativeC task '{}' invocation failed: {}", slot.config.name(), ex.getMessage(), ex);
                continue;
            }
            if (nOut > 0) {
                MemorySegment.copy(ySegment, ValueLayout.JAVA_DOUBLE, 0L, computed, 0, nOut);
            }
            scheduler.applyPipelineDelay(slot, computed, emitted, blockConfig);
            for (int i = 0; i < nOut; i++) {
                final double[] out = _outputSignal[i];
                if (out != null && out.length > 0) {
                    out[0] = emitted[i];
                }
            }
        }
    }

    private boolean isFastDue(final double t, final int nIn) {
        return switch (schedule.execMode()) {
            case EXEC_FIXED_FREQUENCY -> {
                if (schedule.fastFreqHz() <= 0.0) {
                    yield true;
                }
                final double period = 1.0 / schedule.fastFreqHz();
                if (!fastInitialized || t + 1e-12 >= nextFastTick * period) {
                    nextFastTick = (long) Math.floor(t / period + 1e-9) + 1L;
                    yield true;
                }
                yield false;
            }
            case EXEC_EXTERNAL_TRIGGER -> {
                if (nIn <= 0) {
                    yield false;
                }
                final double[] lastIn = _inputSignal[nIn - 1];
                final boolean trig = lastIn != null && lastIn.length > 0 && lastIn[0] > 0.5;
                final boolean rising = trig && !prevTrig;
                prevTrig = trig;
                if (!rising) {
                    yield false;
                }
                final int div = Math.max(1, schedule.triggerDivider());
                final boolean fire = (trigEdgeCount % div) == 0L;
                trigEdgeCount++;
                yield fire;
            }
            default -> true; // EXEC_EVERY_STEP
        };
    }

    private boolean isSlowDue(final double t, final boolean fastDue) {
        if (slowStepHandle == null) {
            return false;
        }
        return switch (schedule.slowTaskMode()) {
            case SLOW_FIXED_FREQUENCY -> {
                if (schedule.slowFreqHz() <= 0.0) {
                    yield false;
                }
                final double period = 1.0 / schedule.slowFreqHz();
                if (!slowInitialized || t + 1e-12 >= nextSlowTick * period) {
                    nextSlowTick = (long) Math.floor(t / period + 1e-9) + 1L;
                    yield true;
                }
                yield false;
            }
            case SLOW_DIVIDER_OF_FAST -> {
                if (!fastDue) {
                    yield false;
                }
                final int divM = Math.max(1, schedule.slowDividerM());
                yield (fastCallCount % divM) == 0L;
            }
            default -> false;
        };
    }

    private double defaultFastPeriod(final double deltaT) {
        if (schedule.execMode() == EXEC_FIXED_FREQUENCY && schedule.fastFreqHz() > 0.0) {
            return 1.0 / schedule.fastFreqHz();
        }
        return deltaT;
    }

    private double defaultSlowPeriod(final double deltaT) {
        if (schedule.slowTaskMode() == SLOW_FIXED_FREQUENCY && schedule.slowFreqHz() > 0.0) {
            return 1.0 / schedule.slowFreqHz();
        }
        if (schedule.slowTaskMode() == SLOW_DIVIDER_OF_FAST) {
            return defaultFastPeriod(deltaT) * Math.max(1, schedule.slowDividerM());
        }
        return deltaT;
    }

    /** Releases the loaded library; safe to call multiple times. */
    public void close() {
        if (initCalled && deinitHook != null) {
            initCalled = false;
            try {
                deinitHook.run();
            } catch (Throwable t) {
                LOGGER.warn("gecko_deinit threw: {}", t.getMessage());
            }
        }
    }
}
