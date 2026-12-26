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
import java.util.Deque;
import java.util.List;
import java.util.Optional;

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
    private Runnable initHook;
    private Runnable deinitHook;
    private String loadError;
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

    /** Load error, or null when the library bound successfully. */
    public String getLoadError() {
        return loadError;
    }

    @Override
    public void initializeAtSimulationStart(final double deltaT) {
        fastInitialized = false;
        slowInitialized = false;
        prevTrig = false;
        trigEdgeCount = 0L;
        fastCallCount = 0L;
        nextFastTick = 0L;
        nextSlowTick = 0L;
        lastFastTime = 0.0;
        lastSlowTime = 0.0;
        taskHandles.clear();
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
            LOGGER.warn("NativeC block has no library path - outputs hold at initial value");
            return;
        }
        try {
            loadAndBind();
        } catch (Throwable t) {
            loadError = "cannot load '" + libraryPath + "': " + t.getMessage();
            LOGGER.warn("NativeC block load failed: {}", loadError);
        }
    }

    private Path resolveLibraryPath() {
        final Path raw = Path.of(libraryPath);
        if (raw.isAbsolute()) {
            return raw;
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
        if (circuitFilePath != null && !circuitFilePath.isBlank()) {
            final Path circuitRef = Path.of(circuitFilePath);
            // Only treat circuitFilePath as a disk location when it actually includes a directory;
            // browser File->Open only supplies a bare filename without folder context.
            if (circuitRef.getParent() != null) {
                final Path parent = circuitRef.toAbsolutePath().getParent();
                if (parent != null) {
                    final Path relativeToCircuit = parent.resolve(raw).normalize();
                    if (Files.isRegularFile(relativeToCircuit) || !Files.isRegularFile(raw)) {
                        return relativeToCircuit;
                    }
                }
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

        xSegment = arena.allocate(ValueLayout.JAVA_DOUBLE,
                Math.max(1, _inputSignal.length));
        ySegment = arena.allocate(ValueLayout.JAVA_DOUBLE,
                Math.max(1, _outputSignal.length));

        if (initHook != null) {
            initHook.run();
        }
        initCalled = true;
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

        for (int i = 0; i < nIn; i++) {
            final double[] in = _inputSignal[i];
            xSegment.setAtIndex(ValueLayout.JAVA_DOUBLE, i,
                    in != null && in.length > 0 ? in[0] : 0.0);
        }

        // Slow outer-loop callback runs BEFORE fast inner-loop on shared ticks
        if (slowDue && slowStepHandle != null) {
            final double dtSlow = (slowInitialized && t > lastSlowTime)
                    ? (t - lastSlowTime)
                    : defaultSlowPeriod(deltaT);
            try {
                slowStepHandle.invokeExact(xSegment, nIn, ySegment, _outputSignal.length, t, dtSlow);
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
                stepHandle.invokeExact(xSegment, nIn, ySegment, _outputSignal.length, t, dtFast);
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
                final double[] nextVals = new double[outputPipeline.isEmpty() ? _outputSignal.length : outputPipeline.peekFirst().length];
                final int count = Math.min(nextVals.length, _outputSignal.length);
                for (int i = 0; i < count; i++) {
                    nextVals[i] = ySegment.getAtIndex(ValueLayout.JAVA_DOUBLE, i);
                }
                outputPipeline.addLast(nextVals);
                final double[] emitted = outputPipeline.removeFirst();
                for (int i = 0; i < _outputSignal.length && i < emitted.length; i++) {
                    final double[] out = _outputSignal[i];
                    if (out != null && out.length > 0) {
                        out[0] = emitted[i];
                    }
                }
            }
        } else {
            for (int i = 0; i < _outputSignal.length; i++) {
                final double[] out = _outputSignal[i];
                if (out != null && out.length > 0) {
                    out[0] = ySegment.getAtIndex(ValueLayout.JAVA_DOUBLE, i);
                }
            }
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
        for (int i = 0; i < nIn; i++) {
            final double[] in = _inputSignal[i];
            xSegment.setAtIndex(ValueLayout.JAVA_DOUBLE, i,
                    in != null && in.length > 0 ? in[0] : 0.0);
        }
        // Seed ySegment from current outputs so tasks preserve untouched channels
        for (int i = 0; i < nOut; i++) {
            final double[] out = _outputSignal[i];
            ySegment.setAtIndex(ValueLayout.JAVA_DOUBLE, i,
                    out != null && out.length > 0 ? out[0] : 0.0);
        }

        final double[] computed = new double[nOut];
        final double[] emitted = new double[nOut];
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
            for (int i = 0; i < nOut; i++) {
                computed[i] = ySegment.getAtIndex(ValueLayout.JAVA_DOUBLE, i);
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
