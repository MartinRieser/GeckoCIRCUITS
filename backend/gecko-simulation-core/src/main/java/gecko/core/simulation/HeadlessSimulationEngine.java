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
package gecko.core.simulation;

import gecko.core.allg.SolverSettingsCore;
import gecko.core.allg.SolverType;
import gecko.core.datacontainer.ContainerStatus;
import gecko.core.datacontainer.DataContainerGlobal;
import gecko.core.io.CircuitFileParser;
import gecko.core.io.CircuitModel;
import gecko.core.io.ParameterOverrideApplicator;
import gecko.core.simulation.solver.AdaptiveStepController;
import gecko.core.simulation.solver.MatrixSolver;
import gecko.core.simulation.solver.MnaSolver;
import gecko.core.simulation.solver.MnaSolverFactory;
import gecko.core.simulation.solver.NonlinearConvergenceController;
import gecko.core.simulation.solver.ComponentCurrentCalculator;
import gecko.core.simulation.solver.InitialConditionSolver;
import gecko.core.circuit.circuitcomponents.CircuitTypCore;
import gecko.core.circuit.netlist.CircuitNetlist;
import gecko.core.circuit.netlist.INetList;
import gecko.core.circuit.parameters.DiodeParameters;
import gecko.core.circuit.parameters.InductorParameters;
import gecko.core.circuit.parameters.ResistorParameters;
import gecko.core.circuit.netlist.NetlistBuilder;
import gecko.core.control.ControlCalculatorBuilder;
import gecko.core.control.calculators.AbstractControlCalculatable;
import gecko.core.control.calculators.CLibraryCalculator;
import gecko.core.control.calculators.ControlTaskScheduler;
import gecko.core.control.calculators.PwmThreePhaseCalculator;
import gecko.core.control.calculators.ScriptBlockCalculator;
import gecko.core.control.calculators.ScriptDebugHook;
import gecko.core.control.calculators.ScriptDebugSnapshot;
import gecko.core.circuit.losscalculation.SemiconductorDeviceLossModel;
import gecko.core.magnetic.MagneticNetworkSolver;
import gecko.core.circuit.losscalculation.SemiconductorLossEngine;
import gecko.core.circuit.losscalculation.SwitchingLossConfig;
import gecko.core.simulation.solver.sparse.SparseMatrixSolver;
import gecko.core.thermal.TemperatureDependentDiode;
import gecko.core.thermal.TemperatureDependentResistor;
import gecko.core.thermal.ThermalCoupling;
import gecko.core.thermal.ThermalNetworkSolver;
import gecko.core.thermal.ThermalNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Headless simulation engine for running GeckoCIRCUITS simulations without GUI.
 * Suitable for REST APIs, CLI tools, batch processing, and cloud deployment.
 *
 * <p>Usage example:</p>
 * <pre>{@code
 * HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
 * SimulationConfig config = SimulationConfig.builder()
 *     .circuitFile("path/to/circuit.ipes")
 *     .stepWidth(1e-6)
 *     .simulationDuration(20e-3)
 *     .build();
 *
 * SimulationResult result = engine.runSimulation(config);
 * if (result.isSuccess()) {
 *     double[] times = result.getTimeArray();
 *     float[] voltages = result.getSignalData(0);
 * }
 * }</pre>
 */
public class HeadlessSimulationEngine {

    private static final Logger LOGGER = LoggerFactory.getLogger(HeadlessSimulationEngine.class);

    /**
     * Current state of the simulation engine.
     */
    public enum EngineState {
        /** Engine is idle and ready to run a simulation */
        IDLE,
        /** Engine is running a simulation */
        RUNNING,
        /** Engine is paused */
        PAUSED,
        /** Engine has been cancelled */
        CANCELLED
    }

    private final AtomicReference<EngineState> state = new AtomicReference<>(EngineState.IDLE);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private final AtomicBoolean timeoutRequested = new AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicLong pausedWallTimeMs =
            new java.util.concurrent.atomic.AtomicLong();

    // Progress tracking
    private volatile double currentTime = 0;
    // Neumaier compensated sum state for drift-free time accumulation
    private double timeSum = 0;
    private double timeComp = 0;
    private volatile double endTime = 0;
    private volatile long currentStep = 0L;
    private volatile long simulationStartTime = 0;

    // Event listener
    private SimulationProgressListener progressListener;

    /**
     * Optional script debug hook attached to every script block of the run.
     * When set, script breakpoints/stepping pause the simulation loop by
     * blocking inside the hook until released.
     */
    private volatile ScriptDebugHook scriptDebugHook;

    /** Candidate progress tick interval, in simulation steps. */
    private static final int PROGRESS_TICK_STEPS = 100;

    /**
     * Step interval at which a progress callback is delivered unconditionally,
     * even if the wall-clock throttle would suppress it. Keeps the listener
     * usable as a deterministic step hook (e.g. pause at a fixed step).
     */
    private static final int PROGRESS_GUARANTEED_TICK_STEPS = 1000;

    /** Minimum wall-clock time between two throttled progress callbacks, in ms. */
    private static final long PROGRESS_MIN_INTERVAL_MS = 50;

    /** Grid-alignment tolerance of the adaptive logging, relative to dt. */
    private static final double GRID_ALIGNMENT_EPSILON = 1e-9;

    /** Absolute floor of the LTE error-norm scale (mixed abs/rel norm). */
    private static final double LTE_ABSOLUTE_FLOOR = 1e-3;

    private static final int MAX_SEMICONDUCTOR_ITERATIONS = 10_000;

    /** Initial allocation cap for DataContainerGlobal (auto-grows on demand during long runs/continuations). */
    private static final long MAX_INITIAL_DATA_CONTAINER_CAPACITY = 1_000_000L;

    // Solver components
    private MnaSolver matrixSolver;
    private ComponentCurrentCalculator componentCurrentCalculator;
    private InitialConditionSolver initialConditionSolver;

    // Circuit and control netlists
    private CircuitNetlist circuitNetlist;
    private ControlNetlist controlNetlist;
    private ControlCalculatorBuilder.ControlCoupling controlCoupling;

    // Domain coupling orchestrator
    private DomainCoupler domainCoupler;

    // Semiconductor loss calculation engine
    private SemiconductorLossEngine lossEngine;

    // Electro-thermal couplings resolved from the configuration
    private final List<ThermalCouplingRuntime> thermalCouplings = new ArrayList<>();

    // Schematic TH_PvCHIP loss-injection bindings resolved from coupledReferenceID / parameterStrings
    private final List<SchematicPvBinding> schematicPvBindings = new ArrayList<>();

    /** Highest junction temperature over all thermal couplings of the current run [C]. */
    private double maxJunctionTemperature;

    // Magnetically coupled networks resolved from the configuration
    private final List<MagneticRuntime> magneticRuntimes = new ArrayList<>();

    // MNA-coupled electric machines (e.g. LK_MOTOR_PMSM)
    private final List<MachineRuntime> machineRuntimes = new ArrayList<>();

    // Average-value 3-phase inverters (LK_INV_AVG)
    private final List<AvgInverterRuntime> avgInverterRuntimes = new ArrayList<>();

    /** Highest flux magnitude over all magnetic windings of the current run [Wb]. */
    private double peakFlux;

    /** Result of applying parameter overrides for the current run (if any). */
    private ParameterOverrideApplicator.OverrideResult lastOverrideResult;

    /** Live loop state kept after a run completes so {@link #continueSimulation(double)} can extend it. */
    private SessionState activeSession;

    /** Whether {@link #closeSession()} must be called explicitly (true when kept alive for continue). */
    private volatile boolean retainSessionAfterRun;

    private static final class SessionState {
        final SimulationConfig config;
        final SolverSettingsCore settings;
        final double dt;
        final long expectedSteps;
        final DataContainerGlobal dataContainer;
        final float[] values;
        final String[] signalNames;
        final int[] signalNodes;
        final VirtualSignal[] signalVirtual;
        final ControlCalculatorBuilder.Probe[] signalProbes;
        final ControlCalculatorBuilder.SignalTap[] signalTaps;
        final boolean[] signalIsLoss;
        final boolean[] signalIsThermal;
        final int[] thermalSignalCoupling;
        final boolean[] signalIsMagnetic;
        final int[] magneticSignalNetwork;
        final String[] magneticSignalWinding;
        final boolean[] signalIsMachine;
        final int[] machineSignalIndex;
        final String[] machineSignalKey;
        final AdaptiveStepController stepController;
        final MnaSolver shadowSolver;
        final NonlinearConvergenceController nrController;
        final List<EarlyStopWatcher> earlyStopWatchers;
        final boolean[] earlyStopDisarmed;
        final boolean pwmEventStepping;
        final double pwmFineDt;
        final double pwmMaxDt;
        final double[] pwmStepLadder;
        final PwmThreePhaseCalculator[] pwmCalculators;
        final ControlTaskScheduler[] controlSchedulers;
        final CLibraryCalculator[] legacyCLibCalculators;
        long loggedGridRows;
        long totalSubIterations;
        double lastAttemptDt;
        double nextPwmLogTime;
        double targetDuration;
        long effectiveLoggingInterval;
        long maxTotalRecordedRows;
        boolean completedToTarget;
        double lastCompletedTime;

        SessionState(SimulationConfig config, SolverSettingsCore settings, double dt, long expectedSteps,
                     DataContainerGlobal dataContainer, float[] values, String[] signalNames,
                     int[] signalNodes, VirtualSignal[] signalVirtual,
                     ControlCalculatorBuilder.Probe[] signalProbes,
                     ControlCalculatorBuilder.SignalTap[] signalTaps,
                     boolean[] signalIsLoss, boolean[] signalIsThermal, int[] thermalSignalCoupling,
                     boolean[] signalIsMagnetic, int[] magneticSignalNetwork, String[] magneticSignalWinding,
                     boolean[] signalIsMachine, int[] machineSignalIndex, String[] machineSignalKey,
                     AdaptiveStepController stepController, MnaSolver shadowSolver,
                     NonlinearConvergenceController nrController,
                     List<EarlyStopWatcher> earlyStopWatchers,
                     boolean pwmEventStepping, double pwmFineDt, double pwmMaxDt,
                     PwmThreePhaseCalculator[] pwmCalculators,
                     ControlTaskScheduler[] controlSchedulers,
                     CLibraryCalculator[] legacyCLibCalculators,
                     double targetDuration) {
            this.config = config;
            this.settings = settings;
            this.dt = dt;
            this.expectedSteps = expectedSteps;
            this.dataContainer = dataContainer;
            this.values = values;
            this.signalNames = signalNames;
            this.signalNodes = signalNodes;
            this.signalVirtual = signalVirtual;
            this.signalProbes = signalProbes;
            this.signalTaps = signalTaps;
            this.signalIsLoss = signalIsLoss;
            this.signalIsThermal = signalIsThermal;
            this.thermalSignalCoupling = thermalSignalCoupling;
            this.signalIsMagnetic = signalIsMagnetic;
            this.magneticSignalNetwork = magneticSignalNetwork;
            this.magneticSignalWinding = magneticSignalWinding;
            this.signalIsMachine = signalIsMachine;
            this.machineSignalIndex = machineSignalIndex;
            this.machineSignalKey = machineSignalKey;
            this.stepController = stepController;
            this.shadowSolver = shadowSolver;
            this.nrController = nrController;
            this.earlyStopWatchers = earlyStopWatchers != null ? earlyStopWatchers : List.of();
            this.earlyStopDisarmed = new boolean[this.earlyStopWatchers.size()];
            this.pwmEventStepping = pwmEventStepping;
            this.pwmFineDt = pwmFineDt;
            this.pwmMaxDt = pwmMaxDt;
            this.pwmStepLadder = pwmEventStepping ? buildPwmStepLadder(pwmFineDt, pwmMaxDt) : new double[0];
            this.pwmCalculators = pwmCalculators;
            this.controlSchedulers = controlSchedulers;
            this.legacyCLibCalculators = legacyCLibCalculators;
            this.targetDuration = targetDuration;
            this.effectiveLoggingInterval = Math.max(1L, config.getDataLoggingInterval());
            this.maxTotalRecordedRows = 0L;
            this.completedToTarget = false;
            this.lastCompletedTime = 0.0;
            this.totalSubIterations = 0L;
            this.lastAttemptDt = pwmEventStepping ? pwmFineDt : dt;
            this.nextPwmLogTime = config.getRecordStartTime();
        }
    }

    /** Controls whether the engine retains its live session state after finishing for {@link #continueSimulation(double)}. */
    public void setRetainSessionAfterRun(boolean retain) {
        this.retainSessionAfterRun = retain;
    }

    /** Releases any retained session resources (e.g. NativeC handles). */
    public void closeSession() {
        activeSession = null;
        if (controlCoupling != null) {
            controlCoupling.close();
            controlCoupling = null;
        }
    }

    /**
     * Continues the previously completed simulation by {@code additionalDuration} seconds,
     * preserving all circuit, machine, thermal, magnetic, and control-block state.
     *
     * @param additionalDuration positive time extension in seconds
     * @return updated simulation result covering the full accumulated time span
     */
    public SimulationResult continueSimulation(double additionalDuration) {
        return continueSimulation(additionalDuration, 0L);
    }

    /**
     * Continues the previously completed simulation by {@code additionalDuration} seconds,
     * enforcing an optional upper bound on total recorded rows across the accumulated run.
     *
     * @param additionalDuration   positive time extension in seconds
     * @param maxTotalRecordedRows maximum total rows to store ({@code <= 0} for unbounded)
     * @return updated simulation result covering the full accumulated time span
     */
    public SimulationResult continueSimulation(double additionalDuration, long maxTotalRecordedRows) {
        if (activeSession == null) {
            return SimulationResult.failed("No completed simulation session available to continue");
        }
        if (!Double.isFinite(additionalDuration) || additionalDuration <= 0.0) {
            return SimulationResult.failed("additionalDuration must be finite and > 0");
        }
        if (maxTotalRecordedRows == 1L) {
            return SimulationResult.failed("maxTotalRecordedRows must be <= 0 (unbounded) or >= 2");
        }
        if (!state.compareAndSet(EngineState.IDLE, EngineState.RUNNING)) {
            return SimulationResult.failed("Engine is already running a simulation");
        }

        if (Thread.currentThread().isInterrupted()) {
            state.set(EngineState.IDLE);
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }

        cancelRequested.set(false);
        timeoutRequested.set(false);
        pausedWallTimeMs.set(0L);
        long startTime = System.currentTimeMillis();
        simulationStartTime = startTime;

        try {
            SessionState s = activeSession;
            if (additionalDuration < s.dt) {
                return SimulationResult.failed(
                        "additionalDuration must be >= time step (" + s.dt + " s)");
            }
            double anchor = s.completedToTarget
                    ? s.targetDuration
                    : (currentStep > 0L ? s.lastCompletedTime : 0.0);
            double newTarget = anchor + additionalDuration;
            if (!Double.isFinite(newTarget) || (s.dt > 0.0 && newTarget / s.dt > SimulationLimits.MAX_STEP_ARITHMETIC)) {
                return SimulationResult.failed("additionalDuration overflows simulation step arithmetic");
            }
            s.targetDuration = newTarget;
            s.maxTotalRecordedRows = maxTotalRecordedRows;
            s.completedToTarget = false;
            endTime = s.targetDuration;
            s.dataContainer.setContainerStatus(ContainerStatus.RUNNING);
            return runLoop(s, startTime);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            LOGGER.error("Simulation continue failed: {}", msg, e);
            return SimulationResult.failed("Simulation error: " + msg, collectEngineWarnings());
        } finally {
            state.set(EngineState.IDLE);
        }
    }

    /**
     * Resumes a paused/timed-out session toward its existing {@code targetDuration},
     * preserving all circuit, machine, thermal, magnetic, and control-block state.
     *
     * @return updated simulation result covering the full accumulated time span
     */
    public SimulationResult resumeSimulationToTarget() {
        return resumeSimulationToTarget(activeSession != null ? activeSession.maxTotalRecordedRows : 0L);
    }

    /**
     * Resumes a paused/timed-out session toward its existing {@code targetDuration},
     * dynamically compacting recorded rows in-place when {@code maxTotalRecordedRows >= 2}.
     *
     * @param maxTotalRecordedRows maximum total rows to store ({@code <= 0} for unbounded)
     * @return updated simulation result covering the full accumulated time span
     */
    public SimulationResult resumeSimulationToTarget(long maxTotalRecordedRows) {
        if (activeSession == null) {
            return SimulationResult.failed("No paused simulation session available to resume");
        }
        if (activeSession.completedToTarget) {
            return SimulationResult.failed("Simulation has already reached its target duration");
        }
        if (maxTotalRecordedRows == 1L) {
            return SimulationResult.failed("maxTotalRecordedRows must be <= 0 (unbounded) or >= 2");
        }
        if (!state.compareAndSet(EngineState.IDLE, EngineState.RUNNING)) {
            return SimulationResult.failed("Engine is already running a simulation");
        }

        if (Thread.currentThread().isInterrupted()) {
            state.set(EngineState.IDLE);
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }

        cancelRequested.set(false);
        timeoutRequested.set(false);
        pausedWallTimeMs.set(0L);
        long startTime = System.currentTimeMillis();
        simulationStartTime = startTime;

        try {
            SessionState s = activeSession;
            s.maxTotalRecordedRows = maxTotalRecordedRows;
            endTime = s.targetDuration;
            s.dataContainer.setContainerStatus(ContainerStatus.RUNNING);
            return runLoop(s, startTime);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            LOGGER.error("Simulation resume failed: {}", msg, e);
            return SimulationResult.failed("Simulation error: " + msg, collectEngineWarnings());
        } finally {
            state.set(EngineState.IDLE);
        }
    }

    /** Returns true if a live session is currently retained for resume or continuation. */
    public boolean hasActiveSession() {
        return activeSession != null;
    }

    /** Returns true if the retained session finished all the way to its target duration. */
    public boolean isSessionCompletedToTarget() {
        return activeSession != null && activeSession.completedToTarget;
    }

    /** Returns the actual simulation time reached so far in seconds. */
    public double getSimulatedTime() {
        if (activeSession != null) {
            return currentStep > 0L ? activeSession.lastCompletedTime : 0.0;
        }
        return currentTime;
    }

    /** Returns the remaining simulation time to reach the current target duration in seconds. */
    public double getRemainingTimeToTarget() {
        if (activeSession == null) {
            return 0.0;
        }
        return Math.max(0.0, activeSession.targetDuration - getSimulatedTime());
    }

    /** Returns the number of currently recorded waveform rows in the retained session, or 0 if none. */
    public int getRecordedRowCount() {
        return activeSession != null ? Math.max(0, activeSession.dataContainer.getMaximumTimeIndex(0) + 1) : 0;
    }

    /** Returns the target simulation end time of the active/retained session, or 0 if none. */
    public double getTargetDuration() {
        return activeSession != null ? activeSession.targetDuration : 0.0;
    }

    /** Returns the base time step of the active/retained session, or 0 if none. */
    public double getStepWidth() {
        return activeSession != null ? activeSession.dt : 0.0;
    }

    /**
     * Gets the semiconductor loss calculation engine.
     *
     * @return loss engine instance, or null if no simulation has been initialized
     */
    public SemiconductorLossEngine getLossEngine() {
        return lossEngine;
    }

    /**
     * Creates a new HeadlessSimulationEngine.
     */
    public HeadlessSimulationEngine() {
    }

    /**
     * Runs a simulation with the specified configuration.
     * This method blocks until the simulation completes.
     *
     * @param config the simulation configuration
     * @return the simulation result
     */
    public SimulationResult runSimulation(SimulationConfig config) {
        if (config == null) {
            return SimulationResult.failed("Simulation configuration is required");
        }

        if (!state.compareAndSet(EngineState.IDLE, EngineState.RUNNING)) {
            return SimulationResult.failed("Engine is already running a simulation");
        }

        if (Thread.currentThread().isInterrupted()) {
            state.set(EngineState.IDLE);
            return SimulationResult.builder()
                    .status(SimulationResult.Status.CANCELLED)
                    .totalTimeSteps(0)
                    .simulatedTime(0.0)
                    .executionTimeMs(0L)
                    .build();
        }

        cancelRequested.set(false);
        timeoutRequested.set(false);
        pausedWallTimeMs.set(0L);
        lastOverrideResult = null;
        activeSession = null;
        if (controlCoupling != null) {
            controlCoupling.close();
            controlCoupling = null;
        }
        long startTime = System.currentTimeMillis();
        simulationStartTime = startTime;

        try {
            return executeSimulation(config, startTime);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            LOGGER.error("Simulation run failed: {}", msg, e);
            return SimulationResult.failed("Simulation error: " + msg, collectEngineWarnings());
        } finally {
            if (!retainSessionAfterRun && controlCoupling != null) {
                controlCoupling.close();
                controlCoupling = null;
            }
            state.set(EngineState.IDLE);
        }
    }

    /**
     * Executes the actual simulation loop.
     */
    private SimulationResult executeSimulation(SimulationConfig config, long startTime) {
        CircuitModel circuitModel = parseCircuitModel(config);
        SolverSettingsCore settings = config.getSolverSettings();
        double dt = settings.getStepWidth();
        double duration = settings.getSimulationDuration();
        validateSimulationSettings(dt, duration);

        endTime = duration;
        resetTimeAccumulator();
        currentStep = 0;

        // Calculate expected number of steps
        long expectedSteps = calculateExpectedSteps(dt, duration);

        // Build netlists from circuit model
        // Apply parameter overrides before building the netlist
        if (circuitModel != null && !config.getParameterOverrides().isEmpty()) {
            lastOverrideResult = ParameterOverrideApplicator.applyOverrides(circuitModel, config.getParameterOverrides());
        }

        circuitNetlist = NetlistBuilder.buildFromCircuitModel(circuitModel);

        // Build the CONTROL domain: calculators from the control blocks, gate
        // drives for switches and measurement probes, coupled via
        // coupledReferenceID like the classic editor
        controlCoupling = ControlCalculatorBuilder.build(circuitModel, circuitNetlist);
        controlNetlist = ControlNetlist.createEmpty();
        controlNetlist.setSortedCalculators(controlCoupling.calculators());
        controlCoupling.initialize(dt);
        reconcileOverrideResultWithRuntimeRejections();
        attachScriptDebugHook();

        // Signal selection: explicit request > file's stored signals >
        // node labels and probe names (classic-like default logging)
        String[] signalNames = resolveSignalNames(config, circuitModel, circuitNetlist, controlCoupling);

        // Resolve effective solver type: pin electrical machines from TR-BDF2 to GS (BDF2)
        // because LK_L companion stamps and MachineParameterUtils.residualFluxDerivative
        // are algebraically consistent with variable-step BDF2, not TR-BDF2 sub-stages.
        SolverType effectiveSolverType = settings.getSolverType();
        if (effectiveSolverType == SolverType.SOLVER_TRBDF2 && circuitNetlist != null
                && hasElectricalMachines(circuitNetlist)) {
            effectiveSolverType = SolverType.SOLVER_GS;
            final String fallbackWarning = "SOLVER_TRBDF2_MACHINE_FALLBACK: Circuit contains electrical "
                    + "machine(s); pinning electrical solver and machine models from SOLVER_TRBDF2 to "
                    + "SOLVER_GS (2nd-order BDF2) for algebraic consistency.";
            LOGGER.warn(fallbackWarning);
            circuitNetlist.addBuildWarning(fallbackWarning);
        }

        // Initialize matrix solver (dense reference or sparse backend by kind)
        final int expectedNodes = circuitNetlist != null ? circuitNetlist.getNodeMax() : signalNames.length;
        final int expectedVoltageSources = circuitNetlist != null ? circuitNetlist.getVoltageSourceMax() : 0;
        matrixSolver = MnaSolverFactory.create(effectiveSolverType, config.getMatrixSolverKind(),
                expectedNodes + expectedVoltageSources + 1);
        componentCurrentCalculator = new ComponentCurrentCalculator();
        initialConditionSolver = new InitialConditionSolver(effectiveSolverType);
        // Shockley Newton-Raphson mode (opt-in): the controller owns the diode
        // slots; the piecewise-linear machine keeps thyristors and IGBTs
        final NonlinearConvergenceController nrController =
                config.getSemiconductorModel() == SemiconductorModelKind.SHOCKLEY_NEWTON_RAPHSON
                        && circuitNetlist != null
                        ? NonlinearConvergenceController.createFromNetlist(circuitNetlist)
                        : null;

        // Initialize domain coupler for orchestrating LK, CONTROL, THERM domains
        domainCoupler = new DomainCoupler();

        // Initialize semiconductor loss engine
        lossEngine = new SemiconductorLossEngine().initializeFromNetlist(circuitNetlist);
        applySwitchingLossConfigs(config, lossEngine, circuitNetlist);

        // Electro-thermal couplings (opt-in): thermal networks, loss-to-heat
        // flow mapping and temperature feedback
        initializeThermalDomain(config, circuitModel, effectiveSolverType);

        // Schematic TH_PvCHIP coupled loss sources (auto-wired from model metadata)
        initializeSchematicPvBindings(circuitModel);

        // Magnetic couplings (opt-in): winding-current pickup, reluctance
        // networks and differential-inductance feedback
        initializeMagneticDomain(config, circuitModel);
        initializeSchematicMagneticBindings(circuitModel, effectiveSolverType);

        // Electric machines (e.g. LK_MOTOR_PMSM): companion back-EMF / saliency / shaft runtimes
        initializeMachineRuntimes(circuitModel, effectiveSolverType);
        initializeAvgInverterRuntimes();
        updateViewMotorProbes();

        // Re-initialize matrix solver with real netlist dimensions
        if (circuitNetlist.getElementCount() > 0) {
            matrixSolver.initializeMatrices(
                circuitNetlist.getNodeMax(),
                circuitNetlist.getVoltageSourceMax(),
                circuitNetlist.getElementCount()
            );
        } else {
            // Fallback for empty circuit: use signal-based dimensions
            int nodeCount = signalNames.length;
            int voltageSourceCount = 0;
            int elementCount = signalNames.length;
            matrixSolver.initializeMatrices(nodeCount, voltageSourceCount, elementCount);
        }

        // Resolve each requested signal name to a node index via the netlist's
        // labels (e.g. "V_out"), to a virtual probe (e.g. "I(L_filter)", "V(out_a|out_b)"),
        // to a CONTROL measurement probe (e.g. "VOLT.1" or its labeled output "u1"),
        // or to a labeled control signal tap (e.g. "gate"). Signals that resolve to
        // nothing are dropped with a warning instead of logging silent zeros.
        java.util.List<String> resolvedNames = new ArrayList<>(signalNames.length);
        java.util.List<Integer> resolvedIndices = new ArrayList<>(signalNames.length);
        int[] signalNodes = new int[signalNames.length];
        VirtualSignal[] signalVirtual = new VirtualSignal[signalNames.length];
        ControlCalculatorBuilder.Probe[] signalProbes = new ControlCalculatorBuilder.Probe[signalNames.length];
        ControlCalculatorBuilder.SignalTap[] signalTaps = new ControlCalculatorBuilder.SignalTap[signalNames.length];
        boolean[] signalIsLoss = new boolean[signalNames.length];
        boolean[] signalIsThermal = new boolean[signalNames.length];
        int[] thermalSignalCoupling = new int[signalNames.length];
        boolean[] signalIsMagnetic = new boolean[signalNames.length];
        int[] magneticSignalNetwork = new int[signalNames.length];
        String[] magneticSignalWinding = new String[signalNames.length];
        boolean[] signalIsMachine = new boolean[signalNames.length];
        int[] machineSignalIndex = new int[signalNames.length];
        String[] machineSignalKey = new String[signalNames.length];
        for (int i = 0; i < signalNames.length; i++) {
            // 1. Virtual probes (meter-free SPICE syntax: I(<comp>), V(<comp>), V(<netA>|<netB>), V(<net>))
            signalVirtual[i] = VirtualSignal.resolve(signalNames[i], circuitModel, circuitNetlist);

            // 2. Physical measurement probes and signal taps
            if (signalVirtual[i] == null) {
                for (ControlCalculatorBuilder.Probe probe : controlCoupling.probes()) {
                    if (probe.name().equals(signalNames[i])
                            || (probe.componentName() != null && probe.componentName().equals(signalNames[i]))) {
                        signalProbes[i] = probe;
                        break;
                    }
                }
            }
            if (signalVirtual[i] == null && signalProbes[i] == null) {
                for (ControlCalculatorBuilder.SignalTap tap : controlCoupling.signalTaps()) {
                    if (tap.name().equals(signalNames[i])) {
                        signalTaps[i] = tap;
                        break;
                    }
                }
            }
            signalNodes[i] = signalVirtual[i] == null && signalProbes[i] == null && signalTaps[i] == null && circuitNetlist != null
                    ? circuitNetlist.getLabelResolver().getIndex(signalNames[i]) : -1;

            // Domain channels take precedence: "Tj_<device>" logs the junction
            // temperature of a coupled device, "Phi_<winding>" the flux linked
            // by a magnetic winding
            if (signalVirtual[i] == null && signalProbes[i] == null && signalTaps[i] == null
                    && signalNames[i].startsWith("Tj_")) {
                for (int c = 0; c < thermalCouplings.size(); c++) {
                    if (("Tj_" + thermalCouplings.get(c).deviceName).equals(signalNames[i])) {
                        signalIsThermal[i] = true;
                        thermalSignalCoupling[i] = c;
                        break;
                    }
                }
            } else if (signalVirtual[i] == null && signalProbes[i] == null && signalTaps[i] == null
                    && signalNames[i].startsWith("Phi_")) {
                for (int n = 0; n < magneticRuntimes.size(); n++) {
                    final MagneticRuntime runtime = magneticRuntimes.get(n);
                    final String windingName = signalNames[i].substring("Phi_".length());
                    if (runtime.windingBindings.containsKey(windingName)) {
                        signalIsMagnetic[i] = true;
                        magneticSignalNetwork[i] = n;
                        magneticSignalWinding[i] = windingName;
                        break;
                    }
                }
            }
            if (!signalIsThermal[i] && !signalIsMagnetic[i] && !machineRuntimes.isEmpty()
                    && signalVirtual[i] == null && signalProbes[i] == null && signalTaps[i] == null) {
                for (int m = 0; m < machineRuntimes.size(); m++) {
                    final String prefix = machineRuntimes.get(m).binding.name() + ".";
                    if (signalNames[i].startsWith(prefix)) {
                        final String key = signalNames[i].substring(prefix.length());
                        for (String supported : machineRuntimes.get(m).model.getSupportedSignalKeys()) {
                            if (supported.equals(key)) {
                                signalIsMachine[i] = true;
                                machineSignalIndex[i] = m;
                                machineSignalKey[i] = key;
                                break;
                            }
                        }
                        if (signalIsMachine[i]) {
                            break;
                        }
                    }
                }
            }

            if (signalVirtual[i] == null && signalProbes[i] == null && signalTaps[i] == null && signalNodes[i] < 0 && lossEngine != null) {
                signalIsLoss[i] = lossEngine.hasLossSignal(signalNames[i]);
            }

            if (signalVirtual[i] != null || signalNodes[i] >= 0 || signalProbes[i] != null || signalTaps[i] != null
                    || signalIsLoss[i] || signalIsThermal[i] || signalIsMagnetic[i] || signalIsMachine[i]) {
                resolvedNames.add(signalNames[i]);
                resolvedIndices.add(i);
            } else {
                LOGGER.warn("Signal '{}' cannot be resolved to a node, measurement probe, "
                        + "labeled control output, or loss channel - not recorded", signalNames[i]);
                final String unresolvedName = signalNames[i];
                boolean explicitlyRequested = (config.getSignals() != null && config.getSignals().contains(unresolvedName))
                        || (circuitModel != null && circuitModel.getGraphRegisters() != null
                            && circuitModel.getGraphRegisters().stream()
                                .anyMatch(r -> r.signals() != null && r.signals().contains(unresolvedName)));
                if (explicitlyRequested && circuitNetlist != null) {
                    circuitNetlist.addBuildWarning("DRC_UNRESOLVED_SIGNAL: Requested signal '" + signalNames[i]
                            + "' could not be resolved to a node, measurement probe, or labeled wire.");
                }
            }
        }
        if (resolvedIndices.size() < signalNames.length) {
            signalNames = resolvedNames.toArray(new String[0]);
            int[] keptNodes = new int[signalNames.length];
            VirtualSignal[] keptVirtual = new VirtualSignal[signalNames.length];
            ControlCalculatorBuilder.Probe[] keptProbes = new ControlCalculatorBuilder.Probe[signalNames.length];
            ControlCalculatorBuilder.SignalTap[] keptTaps = new ControlCalculatorBuilder.SignalTap[signalNames.length];
            boolean[] keptLoss = new boolean[signalNames.length];
            boolean[] keptThermal = new boolean[signalNames.length];
            int[] keptThermalCoupling = new int[signalNames.length];
            boolean[] keptMagnetic = new boolean[signalNames.length];
            int[] keptMagneticNet = new int[signalNames.length];
            String[] keptMagneticWinding = new String[signalNames.length];
            boolean[] keptMachine = new boolean[signalNames.length];
            int[] keptMachineIdx = new int[signalNames.length];
            String[] keptMachineKey = new String[signalNames.length];
            for (int k = 0; k < resolvedIndices.size(); k++) {
                int i = resolvedIndices.get(k);
                keptNodes[k] = signalNodes[i];
                keptVirtual[k] = signalVirtual[i];
                keptProbes[k] = signalProbes[i];
                keptTaps[k] = signalTaps[i];
                keptLoss[k] = signalIsLoss[i];
                keptThermal[k] = signalIsThermal[i];
                keptThermalCoupling[k] = thermalSignalCoupling[i];
                keptMagnetic[k] = signalIsMagnetic[i];
                keptMagneticNet[k] = magneticSignalNetwork[i];
                keptMagneticWinding[k] = magneticSignalWinding[i];
                keptMachine[k] = signalIsMachine[i];
                keptMachineIdx[k] = machineSignalIndex[i];
                keptMachineKey[k] = machineSignalKey[i];
            }
            signalNodes = keptNodes;
            signalVirtual = keptVirtual;
            signalProbes = keptProbes;
            signalTaps = keptTaps;
            signalIsLoss = keptLoss;
            signalIsThermal = keptThermal;
            thermalSignalCoupling = keptThermalCoupling;
            signalIsMagnetic = keptMagnetic;
            magneticSignalNetwork = keptMagneticNet;
            magneticSignalWinding = keptMagneticWinding;
            signalIsMachine = keptMachine;
            machineSignalIndex = keptMachineIdx;
            machineSignalKey = keptMachineKey;
        }

        if (signalNames.length == 0 && circuitNetlist != null) {
            circuitNetlist.addBuildWarning("DRC_NO_SIGNALS: No observable signals, probes, or scope channels were resolved. "
                    + "Add a Voltmeter (VOLT), Ammeter (AMP), or label a wire/output to observe waveforms in the Scope.");
        }

        // Adaptive step-size control (opt-in): a shadow solver of the
        // complementary integration method provides the LTE estimate; it is
        // seeded with the primary solver's history and the converged switch
        // states each step, so the primary state is never rolled back
        final AdaptiveStepController stepController;
        final MnaSolver shadowSolver;
        if (config.isAdaptiveStepSize() && circuitNetlist != null
                && circuitNetlist.getElementCount() > 0) {
            final int solverMatrixSize = circuitNetlist.getNodeMax()
                    + circuitNetlist.getVoltageSourceMax() + 1;
            stepController = new AdaptiveStepController(
                    config.getRelativeTolerance(),
                    config.getMinStepWidth() > 0
                            ? config.getMinStepWidth()
                            : dt / AdaptiveStepController.DEFAULT_MIN_STEP_DIVISOR,
                    config.getMaxStepWidth() > 0 ? Math.min(config.getMaxStepWidth(), dt) : dt,
                    dt);
            if (effectiveSolverType == SolverType.SOLVER_TRBDF2) {
                // TR-BDF2 provides a free embedded LTE estimate directly from its two stages
                shadowSolver = null;
            } else {
                shadowSolver = MnaSolverFactory.create(
                        AdaptiveStepController.complementaryType(effectiveSolverType),
                        matrixSolver instanceof SparseMatrixSolver
                                ? MatrixSolverKind.SPARSE : MatrixSolverKind.DENSE,
                        solverMatrixSize);
                shadowSolver.initializeMatrices(circuitNetlist.getNodeMax(),
                        circuitNetlist.getVoltageSourceMax(), circuitNetlist.getElementCount());
            }
        } else {
            stepController = null;
            shadowSolver = null;
        }

        // Create data container sized for the recorded window (auto-grows on continueSimulation)
        int logInterval = Math.max(1, config.getDataLoggingInterval());
        double recordWindow = Math.max(0.0, duration - config.getRecordStartTime());
        long estimatedRecordedRows = (long) Math.ceil(recordWindow / (dt * logInterval)) + 2L;
        int initialCapacity = (int) Math.max(16L,
                Math.min(expectedSteps + 1L, Math.min(estimatedRecordedRows, MAX_INITIAL_DATA_CONTAINER_CAPACITY)));
        DataContainerGlobal dataContainer = new DataContainerGlobal();
        dataContainer.initWithArrayTimeSeries(signalNames.length, initialCapacity, signalNames, "time [s]");
        dataContainer.setContainerStatus(ContainerStatus.RUNNING);

        // Main simulation loop
        float[] values = new float[signalNames.length];

        // Initial conditions (legacy semantics): inductor initial current and
        // capacitor initial voltage from parameters seed the solver history,
        // so files saved mid-run restart at their saved operating point like
        // the classic GUI.
        if (circuitNetlist != null && circuitNetlist.getElementCount() > 0) {
            initialConditionSolver.setInitialConditions(matrixSolver, circuitNetlist, effectiveSolverType);
        }

        // Resolve optional early-stop triggers against the full circuit namespace so they
        // work even when the watched signal is omitted from config.getSignals().
        final List<EarlyStopWatcher> earlyStopWatchers = resolveEarlyStopWatchers(
                config.getEarlyStopConditions(), circuitModel, signalNames);

        // Collect PWM & multi-rate scheduler sources once for opt-in PWM-event variable stepping
        boolean pwmEventStepping = config.isPwmEventStepping()
                && circuitNetlist != null && circuitNetlist.getElementCount() > 0;
        final double pwmFineDt = config.getMinStepWidth() > 0.0 ? config.getMinStepWidth() : dt;
        final double pwmMaxDt = config.getMaxStepWidth() > 0.0
                ? Math.max(config.getMaxStepWidth(), pwmFineDt)
                : Math.max(pwmFineDt, Math.min(DEFAULT_PWM_MAX_STEP_CAP, dt * DEFAULT_PWM_MAX_STEP_MULTIPLIER));
        final List<PwmThreePhaseCalculator> pwmCalcs = new ArrayList<>();
        final List<ControlTaskScheduler> schedulers = new ArrayList<>();
        final List<CLibraryCalculator> legacyCLibs = new ArrayList<>();
        if (pwmEventStepping && controlCoupling != null) {
            for (AbstractControlCalculatable calc : controlCoupling.calculators()) {
                if (calc instanceof PwmThreePhaseCalculator pwm) {
                    pwmCalcs.add(pwm);
                } else if (calc instanceof ScriptBlockCalculator script
                        && script.getScheduler() != null
                        && script.getScheduler().hasPeriodicEvents()) {
                    schedulers.add(script.getScheduler());
                } else if (calc instanceof CLibraryCalculator clib) {
                    if (clib.getScheduler() != null) {
                        if (clib.getScheduler().hasPeriodicEvents()) {
                            schedulers.add(clib.getScheduler());
                        }
                    } else if (clib.hasPeriodicEvents()) {
                        legacyCLibs.add(clib);
                    }
                }
            }
        }
        if (pwmEventStepping && pwmCalcs.isEmpty() && schedulers.isEmpty() && legacyCLibs.isEmpty()) {
            pwmEventStepping = false;
            circuitNetlist.addBuildWarning(
                    "PWM_EVENT_STEPPING_DISABLED: pwmEventStepping was requested, but no PWM, "
                            + "ControlTaskScheduler, or legacy C-library event sources were found; "
                            + "falling back to fixed-dt stepping.");
        }

        SessionState session = new SessionState(
                config, settings, dt, expectedSteps, dataContainer, values, signalNames,
                signalNodes, signalVirtual, signalProbes, signalTaps,
                signalIsLoss, signalIsThermal, thermalSignalCoupling,
                signalIsMagnetic, magneticSignalNetwork, magneticSignalWinding,
                signalIsMachine, machineSignalIndex, machineSignalKey,
                stepController, shadowSolver, nrController, earlyStopWatchers,
                pwmEventStepping, pwmFineDt, pwmMaxDt,
                pwmCalcs.toArray(new PwmThreePhaseCalculator[0]),
                schedulers.toArray(new ControlTaskScheduler[0]),
                legacyCLibs.toArray(new CLibraryCalculator[0]),
                duration);
        if (retainSessionAfterRun) {
            this.activeSession = session;
        }
        return runLoop(session, startTime);
    }

    /** Maximum number of distinct switch-state LU factorizations cached per fixed-dt run. */
    private static final int MAX_LU_CACHE_ENTRIES = 64;

    /** Larger LU cache capacity when dt varies across fine/dwell buckets. */
    private static final int MAX_VARIABLE_DT_LU_CACHE_ENTRIES = 256;

    /** Default upper bound for PWM-event dwell steps when maxStepWidth is unset [s]. */
    private static final double DEFAULT_PWM_MAX_STEP_CAP = 15.0e-6;

    /** Default multiplier over base dt for PWM-event dwell steps when maxStepWidth is unset. */
    private static final double DEFAULT_PWM_MAX_STEP_MULTIPLIER = 6.0;

    /** Minimum event-snap step floor to avoid ill-conditioned sub-nanosecond MNA steps [s]. */
    private static final double MIN_PWM_EVENT_STEP_FLOOR = 1.0e-8;

    /**
     * Builds a small descending canonical step-width ladder from {@code maxDt} down to
     * {@code fineDt} (compact multiples of {@code fineDt}: 1x, 2x, 3x, 4x, 6x, 8x, 12x,
     * 16x, 24x, 32x, and then geometric 48x, 64x, 96x, 128x... alternating 1.5x/2x,
     * plus {@code maxDt}). Keeping dwell steps within this small discrete set ensures
     * {@link SwitchLuCache} stays near 99%+ hit rate while covering arbitrary dwell spans
     * in 1-2 steps.
     */
    private static double[] buildPwmStepLadder(final double fineDt, final double maxDt) {
        final int[] mults = {1, 2, 3, 4, 6, 8, 12, 16, 24, 32};
        final List<Double> asc = new ArrayList<>();
        final double limit = maxDt * (1.0 - 1e-9);
        for (int m : mults) {
            final double step = fineDt * m;
            if (step < limit) {
                asc.add(step);
            } else {
                asc.add(maxDt);
                return toDescendingArray(asc);
            }
        }
        // Extend beyond 32x geometrically alternating 1.5x / 2x (48, 64, 96, 128, ...)
        double base = 32.0;
        while (base * fineDt < limit) {
            final double stepHalf = fineDt * (base * 1.5);
            if (stepHalf < limit) {
                asc.add(stepHalf);
            } else {
                break;
            }
            base *= 2.0;
            final double stepPow2 = fineDt * base;
            if (stepPow2 < limit) {
                asc.add(stepPow2);
            } else {
                break;
            }
        }
        asc.add(maxDt);
        return toDescendingArray(asc);
    }

    private static double[] toDescendingArray(final List<Double> asc) {
        final double[] desc = new double[asc.size()];
        for (int i = 0; i < asc.size(); i++) {
            desc[i] = asc.get(asc.size() - 1 - i);
        }
        return desc;
    }

    /**
     * Computes the next PWM-event-aligned variable timestep width starting at {@code now}.
     *
     * <p>Lands accurately on upcoming periodic carrier/ADC/scheduler boundaries (quantizing
     * short remainders via {@link #quantizePeriodicRemainder(double, double, double)} so
     * recurring cycles share identical IEEE-754 {@code dt} cache keys), refines to
     * {@code fineDt} whenever gates just changed, dead-time is active, a mode change
     * is pending, or a compare crossing is within one fine step, and otherwise selects the
     * largest canonical ladder step fitting before the next event.</p>
     *
     * @param s active session state containing PWM/scheduler event sources and step ladder
     * @param now current simulation time [s]
     * @param duration target simulation end time [s]
     * @param gatesChanged {@code true} if control gate outputs changed on this step
     * @return chosen integration step width {@code dt} [s]
     */
    private static double computePwmEventStepWidth(
            final SessionState s,
            final double now,
            final double duration,
            final boolean gatesChanged) {
        final double fineDt = s.pwmFineDt;
        final double maxDt = s.pwmMaxDt;
        final double minFloor = Math.min(MIN_PWM_EVENT_STEP_FLOOR, fineDt * 0.01);

        double nextPeriodic = Double.POSITIVE_INFINITY;
        double nextSwitch = Double.POSITIVE_INFINITY;
        boolean inDeadTime = false;
        boolean pendingModeChange = false;
        boolean pwmGateChanged = false;
        for (PwmThreePhaseCalculator pwm : s.pwmCalculators) {
            nextPeriodic = Math.min(nextPeriodic, pwm.nextPeriodicEventTime(now));
            nextSwitch = Math.min(nextSwitch, pwm.nextSwitchingEventTime(now));
            if (pwm.isInDeadTime()) {
                inDeadTime = true;
            }
            if (pwm.hasPendingModeChange()) {
                pendingModeChange = true;
            }
            if (pwm.didGateOutputsChange()) {
                pwmGateChanged = true;
            }
        }
        for (ControlTaskScheduler sched : s.controlSchedulers) {
            nextPeriodic = Math.min(nextPeriodic, sched.nextEventTime(now));
        }
        for (CLibraryCalculator clib : s.legacyCLibCalculators) {
            nextPeriodic = Math.min(nextPeriodic, clib.nextEventTime(now));
        }

        final double distPeriodic = Double.isFinite(nextPeriodic) ? (nextPeriodic - now) : Double.POSITIVE_INFINITY;
        final double distSwitch = Double.isFinite(nextSwitch) ? (nextSwitch - now) : Double.POSITIVE_INFINITY;
        final double distAny = Math.min(distPeriodic, distSwitch);

        double chosen;
        if (distPeriodic < fineDt) {
            // Land exact on periodic carrier valley/peak, ADC trigger, or fixed-freq ISR tick.
            // Quantize so recurring half-period remainders produce bit-identical IEEE-754 dt
            // keys across all PWM cycles for maximum LU cache reuse.
            chosen = quantizePeriodicRemainder(distPeriodic, minFloor, fineDt);
        } else if (gatesChanged || inDeadTime || pendingModeChange
                || pwmGateChanged || distAny < fineDt) {
            // Immediately after a gate flip, inside dead-time, or within one fine step
            // of a switching compare crossing: advance by canonical fineDt (100% LU cache hit,
            // exact dead-time/edge resolution).
            chosen = fineDt;
        } else {
            // Constant-topology dwell (including immediately after dead-time completes and
            // switches enter steady dwell): pick the largest canonical ladder step <= distAny.
            chosen = fineDt;
            for (double candidate : s.pwmStepLadder) {
                if (candidate <= distAny + 1e-12) {
                    chosen = candidate;
                    break;
                }
            }
        }

        if (now < duration && now + chosen > duration + minFloor) {
            chosen = duration - now;
        }
        if (chosen < minFloor) {
            chosen = minFloor;
        }
        for (double candidate : s.pwmStepLadder) {
            if (Math.abs(chosen - candidate) <= 1e-11 * candidate) {
                return candidate;
            }
        }
        return chosen;
    }

    /**
     * Rounds a periodic-event remainder step onto an unbiased nearest-grid quantization
     * grid scaled to {@code fineDt} so recurring PWM cycles produce identical IEEE-754
     * {@code dt} cache keys without systematic upward step-width bias.
     *
     * @param dist distance to the next periodic event [s]
     * @param minFloor minimum permitted event-snap step width [s]
     * @param fineDt configured fine switching step width [s]
     * @return quantized step width {@code >= minFloor} [s]
     */
    static double quantizePeriodicRemainder(final double dist,
                                            final double minFloor,
                                            final double fineDt) {
        final double qStep = Math.min(1e-10, fineDt * 1e-3);
        if (qStep <= 0.0) {
            return Math.max(dist, minFloor);
        }
        final double q = Math.rint(dist / qStep) * qStep;
        return Math.max(q, minFloor);
    }

    private static int[] collectSwitchElementIndices(final CircuitNetlist netlist) {
        if (netlist == null) {
            return new int[0];
        }
        final int count = netlist.getElementCount();
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (isSwitchElementType(netlist.getType(i))) {
                n++;
            }
        }
        final int[] indices = new int[n];
        int k = 0;
        for (int i = 0; i < count; i++) {
            if (isSwitchElementType(netlist.getType(i))) {
                indices[k++] = i;
            }
        }
        return indices;
    }

    private static boolean isSwitchElementType(final CircuitTypCore type) {
        return type == CircuitTypCore.LK_S
                || type == CircuitTypCore.LK_D
                || type == CircuitTypCore.LK_MOSFET
                || type == CircuitTypCore.LK_IGBT
                || type == CircuitTypCore.LK_THYR;
    }

    private static int clampStep(long step) {
        return (int) Math.min(step, Integer.MAX_VALUE);
    }

    private static long compactIfNeeded(SessionState s, DataContainerGlobal dataContainer, long maxRows) {
        if (maxRows >= 2L) {
            int existingRows = Math.max(0, dataContainer.getMaximumTimeIndex(0) + 1);
            while (existingRows >= maxRows) {
                dataContainer.compactByStride(2);
                s.effectiveLoggingInterval = s.effectiveLoggingInterval <= Long.MAX_VALUE / 2L
                        ? s.effectiveLoggingInterval * 2L : Long.MAX_VALUE;
                existingRows = Math.max(0, dataContainer.getMaximumTimeIndex(0) + 1);
            }
        }
        return Math.max(1L, s.effectiveLoggingInterval);
    }

    /** Executes the time-stepping loop from {@code currentTime} until {@code s.targetDuration}. */
    private SimulationResult runLoop(SessionState s, long startTime) {
        final SimulationConfig config = s.config;
        final SolverSettingsCore settings = s.settings;
        final double dt = s.dt;
        final double duration = s.targetDuration;
        final long expectedSteps = s.expectedSteps;
        final DataContainerGlobal dataContainer = s.dataContainer;
        final float[] values = s.values;
        final String[] signalNames = s.signalNames;
        final int[] signalNodes = s.signalNodes;
        final VirtualSignal[] signalVirtual = s.signalVirtual;
        final ControlCalculatorBuilder.Probe[] signalProbes = s.signalProbes;
        final ControlCalculatorBuilder.SignalTap[] signalTaps = s.signalTaps;
        final boolean[] signalIsLoss = s.signalIsLoss;
        final boolean[] signalIsThermal = s.signalIsThermal;
        final int[] thermalSignalCoupling = s.thermalSignalCoupling;
        final boolean[] signalIsMagnetic = s.signalIsMagnetic;
        final int[] magneticSignalNetwork = s.magneticSignalNetwork;
        final String[] magneticSignalWinding = s.magneticSignalWinding;
        final boolean[] signalIsMachine = s.signalIsMachine;
        final int[] machineSignalIndex = s.machineSignalIndex;
        final String[] machineSignalKey = s.machineSignalKey;
        final AdaptiveStepController stepController = s.stepController;
        final MnaSolver shadowSolver = s.shadowSolver;
        final NonlinearConvergenceController nrController = s.nrController;
        final double recordStartTime = config.getRecordStartTime();
        final long lastGridRow = (long) Math.floor(duration / dt + GRID_ALIGNMENT_EPSILON);
        long loggedGridRows = s.loggedGridRows;
        final boolean matrixACacheEnabled = config.isMatrixACacheEnabled();
        final double matrixADeadband = matrixACacheEnabled ? config.getMatrixAParameterDeadband() : 0.0;
        final List<EarlyStopWatcher> earlyStopWatchers = s.earlyStopWatchers;
        final double[] earlyStopMatchStart = earlyStopWatchers.isEmpty() ? null : new double[earlyStopWatchers.size()];
        if (earlyStopMatchStart != null) {
            Arrays.fill(earlyStopMatchStart, Double.NaN);
        }
        boolean earlyStopped = false;
        double earlyStopTime = Double.NaN;
        String earlyStopSignal = null;
        String earlyStopReason = null;
        boolean matrixADirty = true;
        double lastMatrixADt = Double.NaN;
        final int[] switchIndices = (matrixACacheEnabled && nrController == null)
                ? collectSwitchElementIndices(circuitNetlist) : new int[0];
        final int luCacheCap = (s.pwmEventStepping || stepController != null)
                ? MAX_VARIABLE_DT_LU_CACHE_ENTRIES : MAX_LU_CACHE_ENTRIES;
        final SwitchLuCache luCache = (switchIndices.length > 0)
                ? new SwitchLuCache(circuitNetlist, switchIndices, luCacheCap)
                : null;
        long luCacheHits = 0L;
        long luCacheMisses = 0L;
        long totalSubIterations = s.totalSubIterations;

        // Preallocated reusable snapshot buffers for adaptive step-size control
        final boolean hasAdaptiveBuffers = stepController != null
                && circuitNetlist != null && circuitNetlist.getElementCount() > 0;
        final double[][] preAttemptParameters = hasAdaptiveBuffers
                ? allocateElementParameterBuffer(circuitNetlist) : null;
        final double[][] postAttemptParameters = hasAdaptiveBuffers
                ? allocateElementParameterBuffer(circuitNetlist) : null;
        final double[] shadowPotentialsBuffer = (hasAdaptiveBuffers && shadowSolver != null)
                ? new double[matrixSolver.getMatrixSize()] : null;
        final MatrixSolver trBdf2Solver = (matrixSolver instanceof MatrixSolver ms
                && ms.getSolverType() == SolverType.SOLVER_TRBDF2) ? ms : null;
        final double[] preTrPalt = (trBdf2Solver != null && hasAdaptiveBuffers)
                ? new double[trBdf2Solver.getPALT().length] : null;
        final double[] preTrPaltalt = (trBdf2Solver != null && hasAdaptiveBuffers)
                ? new double[trBdf2Solver.getPALTALT().length] : null;
        final double[] preTrIalt = (trBdf2Solver != null && hasAdaptiveBuffers)
                ? new double[trBdf2Solver.getIALT().length] : null;
        final double[] preTrIaltalt = (trBdf2Solver != null && hasAdaptiveBuffers)
                ? new double[trBdf2Solver.getIALTALT().length] : null;

        long lastProgressTime = startTime;

        while (currentTime <= duration) {
            awaitResumeOrCancel();

            if (cancelRequested.get() || Thread.currentThread().isInterrupted()) {
                s.loggedGridRows = loggedGridRows;
                s.totalSubIterations = totalSubIterations;
                dataContainer.setContainerStatus(ContainerStatus.PAUSED);
                return SimulationResult.builder()
                        .status(SimulationResult.Status.CANCELLED)
                        .dataContainer(dataContainer)
                        .warnings(collectEngineWarnings())
                        .executionTimeMs(System.currentTimeMillis() - startTime)
                        .totalTimeSteps(clampStep(currentStep))
                        .simulatedTime(currentStep > 0L ? s.lastCompletedTime : 0.0)
                        .metadata("solver", matrixSolver.getSolverType().toString())
                        .metadata("targetDuration", s.targetDuration)
                        .metadata("dt", dt)
                        .metadata("totalSubIterations", totalSubIterations)
                        .build();
            }

            if (timeoutRequested.get()) {
                s.loggedGridRows = loggedGridRows;
                s.totalSubIterations = totalSubIterations;
                s.completedToTarget = false;
                dataContainer.setContainerStatus(ContainerStatus.PAUSED);
                return SimulationResult.builder()
                        .status(SimulationResult.Status.TIMEOUT)
                        .dataContainer(dataContainer)
                        .warnings(collectEngineWarnings())
                        .executionTimeMs(System.currentTimeMillis() - startTime)
                        .totalTimeSteps(clampStep(currentStep))
                        .simulatedTime(currentStep > 0L ? s.lastCompletedTime : 0.0)
                        .metadata("solver", matrixSolver.getSolverType().toString())
                        .metadata("targetDuration", s.targetDuration)
                        .metadata("dt", dt)
                        .metadata("totalSubIterations", totalSubIterations)
                        .build();
            }

            double attemptDt;
            boolean gatesChanged;
            boolean avgInvResistanceChanged;
            if (s.pwmEventStepping) {
                // PWM-event-aligned variable stepping: run control at currentTime first so
                // shadow-register duty reloads, switching edges, dead-time timers, and
                // ControlTaskScheduler ticks reflect currentTime before querying nextEventTime.
                domainCoupler.coupleDomainsForTimeStep(circuitNetlist, controlNetlist, s.lastAttemptDt, currentTime);
                gatesChanged = controlCoupling.applyGateSignals(circuitNetlist);
                avgInvResistanceChanged = !avgInverterRuntimes.isEmpty()
                        && applyAvgInverterDuties(circuitNetlist, matrixSolver.getP());
                attemptDt = computePwmEventStepWidth(s, currentTime, duration, gatesChanged);
            } else {
                // Determine this step's width: adaptive controller or the fixed dt
                // Adaptive mode refines dt within the base grid; fixed mode
                // keeps the legacy constant dt. Adaptive steps never cross a
                // logging-grid point: each step ends on the grid (or mid-cell for
                // a finer requested width), so the row logged at grid time t holds
                // the exact state at t like the classic fixed-dt engine.
                attemptDt = stepController != null ? stepController.getCurrentStepWidth() : dt;
                if (stepController != null) {
                    // Distance to the next grid point strictly after currentTime
                    // (the row at a grid point we are sitting on logs at the end
                    // of this very iteration)
                    final double nextGridIndex =
                            Math.floor(currentTime / dt + GRID_ALIGNMENT_EPSILON) + 1.0;
                    final double dtToNextGrid = nextGridIndex * dt - currentTime;
                    attemptDt = Math.min(attemptDt,
                            Math.max(dtToNextGrid, dt * GRID_ALIGNMENT_EPSILON));
                }

                // Execute domain coupling (LK → CONTROL → LK) once per step;
                // rejected adaptive attempts re-solve only the power domain.
                domainCoupler.coupleDomainsForTimeStep(circuitNetlist, controlNetlist, attemptDt, currentTime);

                // Gate-driven switches: rewrite the switch resistance from the
                // current control signals before the matrix is built
                gatesChanged = controlCoupling.applyGateSignals(circuitNetlist);
                avgInvResistanceChanged = !avgInverterRuntimes.isEmpty()
                        && applyAvgInverterDuties(circuitNetlist, matrixSolver.getP());
            }
            if (avgInvResistanceChanged && luCache != null) {
                luCache.clear();
            }
            if (gatesChanged || avgInvResistanceChanged || nrController != null) {
                matrixADirty = true;
            }

            // Step-start element state for adaptive rollback / shadow evaluation
            if (hasAdaptiveBuffers) {
                copyElementParameters(circuitNetlist, preAttemptParameters);
            }
            final double preTrPrevDt;
            if (trBdf2Solver != null && hasAdaptiveBuffers) {
                final double[] palt = trBdf2Solver.getPALT();
                final double[] paltalt = trBdf2Solver.getPALTALT();
                final double[] ialt = trBdf2Solver.getIALT();
                final double[] ialtalt = trBdf2Solver.getIALTALT();
                System.arraycopy(palt, 0, preTrPalt, 0, palt.length);
                System.arraycopy(paltalt, 0, preTrPaltalt, 0, paltalt.length);
                System.arraycopy(ialt, 0, preTrIalt, 0, ialt.length);
                System.arraycopy(ialtalt, 0, preTrIaltalt, 0, ialtalt.length);
                preTrPrevDt = trBdf2Solver.getPreviousDt();
            } else {
                preTrPrevDt = -1.0;
            }

            if (nrController != null) {
                nrController.beginStep();
                componentCurrentCalculator.setDiodesHandledByNewtonRaphson(true);
            }

            boolean accepted = false;
            boolean attemptChangedNonSwitchA = false;
            while (!accepted) {
                // Real MNA solver: build and solve circuit matrices
                if (circuitNetlist != null && circuitNetlist.getElementCount() > 0) {
                    final int stageCount = trBdf2Solver != null ? 2 : 1;
                    for (int stage = 1; stage <= stageCount; stage++) {
                        final double stageTime;
                        if (trBdf2Solver != null) {
                            trBdf2Solver.setTrBdf2Stage(stage);
                            stageTime = (stage == 1 && currentTime > 0.0)
                                    ? currentTime - MatrixSolver.TRBDF2_ONE_MINUS_GAMMA * attemptDt
                                    : currentTime;
                        } else {
                            stageTime = currentTime;
                        }

                        if (stage == 1) {
                            prepareSlewRateClamps(circuitNetlist, matrixSolver, attemptDt);
                            final boolean dtChanged = attemptDt != lastMatrixADt;
                            boolean capturedNewFactorization = false;
                            if (!matrixACacheEnabled || matrixADirty || dtChanged) {
                                if (luCache != null && matrixACacheEnabled) {
                                    final Object cachedFact = luCache.lookup(attemptDt);
                                    if (cachedFact != null && matrixSolver.restoreFactorization(cachedFact)) {
                                        luCacheHits++;
                                    } else {
                                        luCacheMisses++;
                                        matrixSolver.buildMatrixA(circuitNetlist, attemptDt, stageTime, false);
                                        capturedNewFactorization = true;
                                    }
                                } else {
                                    matrixSolver.buildMatrixA(circuitNetlist, attemptDt, stageTime, false);
                                }
                                matrixADirty = false;
                                lastMatrixADt = attemptDt;
                            }
                            matrixSolver.buildVectorB(circuitNetlist, attemptDt, stageTime, false);
                            matrixSolver.solve();
                            if (capturedNewFactorization) {
                                luCache.putLast(matrixSolver.captureFactorization());
                            }
                        } else {
                            // TR-BDF2 Stage 2 shares the exact same Jacobian factor 2/(gamma*dt) as Stage 1
                            matrixSolver.buildVectorB(circuitNetlist, attemptDt, stageTime, false);
                            matrixSolver.solve();
                        }

                        // Semiconductor state machine (port of legacy
                        // doDiodeErrorsRecalculations): flip diode/thyristor/IGBT states
                        // until stable, re-solving the SAME time step (history is not
                        // shifted between iterations).
                        double stoergroesse = 1.0;
                        boolean isNewIteration = false;
                        int errorCounter = 0;
                        boolean converged = false;
                        boolean prevIterTopologyChanged = false;
                        while (!converged) {
                            boolean statesChanged = componentCurrentCalculator.calculateComponentCurrents(
                                    matrixSolver, circuitNetlist, stoergroesse, attemptDt, stageTime,
                                    isNewIteration, errorCounter);
                            boolean diodesConverged = true;
                            if (nrController != null) {
                                if (nrController.isFallbackToPiecewiseLinear()) {
                                    // Newton gave up for this step: the piecewise-linear
                                    // machine takes the diode slots back
                                    componentCurrentCalculator.setDiodesHandledByNewtonRaphson(false);
                                }
                                diodesConverged = nrController.updateDiodeStamps(
                                        matrixSolver.getP(), circuitNetlist);
                            }
                            boolean opAmpClampsChanged = errorCounter <= 20
                                    && updateClampedVcvsStates(circuitNetlist, matrixSolver.getP());
                            int nonlinRelStatus = errorCounter <= 40
                                    ? updateNonlinearReluctanceStates(circuitNetlist, matrixSolver.getP())
                                    : NONLIN_REL_UNCHANGED;
                            boolean nonlinRelChanged = nonlinRelStatus != NONLIN_REL_UNCHANGED;
                            boolean nonlinRelMatrixChanged = (nonlinRelStatus & NONLIN_REL_MATRIX_CHANGED) != 0;
                            if (opAmpClampsChanged || nonlinRelMatrixChanged) {
                                attemptChangedNonSwitchA = true;
                            }
                            final boolean currTopologyChanged = statesChanged || !diodesConverged
                                    || opAmpClampsChanged || nonlinRelChanged;
                            boolean machinesChanged = !machineRuntimes.isEmpty() && errorCounter <= 30
                                    && updateMachineCompanionSources(circuitNetlist, matrixSolver.getP(), attemptDt, stageTime,
                                            errorCounter, prevIterTopologyChanged || currTopologyChanged, currTopologyChanged);
                            boolean avgInvChanged = !avgInverterRuntimes.isEmpty() && errorCounter <= 30
                                    && updateAvgInverterFeedback(circuitNetlist, matrixSolver.getP());
                            prevIterTopologyChanged = currTopologyChanged || avgInvChanged;
                            converged = !prevIterTopologyChanged && !machinesChanged;
                            if (converged) {
                                break;
                            }
                            isNewIteration = true;
                            totalSubIterations++;
                            if (++errorCounter > MAX_SEMICONDUCTOR_ITERATIONS) {
                                throw new IllegalStateException(
                                        "Numerical instability of switch states at t=" + stageTime);
                            }
                            if (errorCounter > 2) {
                                stoergroesse *= 0.99;
                            }
                            if ((opAmpClampsChanged || nonlinRelMatrixChanged) && luCache != null) {
                                luCache.clear();
                            }
                            // Companion voltage sources (machines / avg inverters) and RHS-only
                            // nonlinear reluctance flux updates only affect RHS vector b.
                            boolean subIterDirtyA = !matrixACacheEnabled || statesChanged || !diodesConverged
                                    || opAmpClampsChanged || nonlinRelMatrixChanged || nrController != null;
                            boolean subCaptured = false;
                            if (subIterDirtyA) {
                                if (luCache != null && matrixACacheEnabled) {
                                    final Object cachedFact = luCache.lookup(attemptDt);
                                    if (cachedFact != null && matrixSolver.restoreFactorization(cachedFact)) {
                                        luCacheHits++;
                                    } else {
                                        luCacheMisses++;
                                        matrixSolver.buildMatrixA(circuitNetlist, attemptDt, stageTime, false);
                                        subCaptured = true;
                                    }
                                } else {
                                    matrixSolver.buildMatrixA(circuitNetlist, attemptDt, stageTime, false);
                                }
                                matrixADirty = false;
                                lastMatrixADt = attemptDt;
                            }
                            matrixSolver.buildVectorB(circuitNetlist, attemptDt, stageTime, false);
                            matrixSolver.solve();
                            if (subCaptured) {
                                luCache.putLast(matrixSolver.captureFactorization());
                            }
                        }

                        if (trBdf2Solver != null && stage == 1) {
                            // Promote Stage 1 solution into pALT/iALT while keeping y_n/i_n in pALTALT/iALTALT
                            trBdf2Solver.updateNodePotentials(MatrixSolver.TRBDF2_GAMMA * attemptDt, stageTime);
                        }
                    }
                    if (trBdf2Solver != null) {
                        trBdf2Solver.setTrBdf2Stage(1);
                    }
                }

                if (stepController == null || circuitNetlist == null
                        || circuitNetlist.getElementCount() == 0) {
                    accepted = true;
                    break;
                }

                // Adaptive error test: TR-BDF2 uses its free two-stage embedded
                // Bank et al. (1985) divided-difference LTE estimate; one-step
                // methods fall back to the complementary shadow solver.
                final double errorNorm = trBdf2Solver != null
                        ? estimateTrBdf2EmbeddedLte(trBdf2Solver)
                        : estimateLocalTruncationError(
                                shadowSolver, attemptDt, currentTime, preAttemptParameters,
                                postAttemptParameters, shadowPotentialsBuffer);
                if (LOGGER.isDebugEnabled() && currentStep < 40) {
                    LOGGER.debug("step={} t={} tryDt={} err={}", currentStep, currentTime,
                            attemptDt, errorNorm);
                }
                final AdaptiveStepController.StepDecision decision =
                        stepController.evaluate(errorNorm, attemptDt);
                if (decision.accepted()) {
                    accepted = true;
                } else {
                    // Roll back the element state and retry with the smaller width.
                    // Clear SwitchLuCache only if a non-switch Matrix A entry (op-amp clamp or
                    // nonlinear reluctance) was modified during this rejected attempt.
                    restoreElementParameters(circuitNetlist, preAttemptParameters);
                    if (trBdf2Solver != null) {
                        System.arraycopy(preTrPalt, 0, trBdf2Solver.getPALT(), 0, preTrPalt.length);
                        System.arraycopy(preTrPaltalt, 0, trBdf2Solver.getPALTALT(), 0, preTrPaltalt.length);
                        System.arraycopy(preTrIalt, 0, trBdf2Solver.getIALT(), 0, preTrIalt.length);
                        System.arraycopy(preTrIaltalt, 0, trBdf2Solver.getIALTALT(), 0, preTrIaltalt.length);
                        trBdf2Solver.setPreviousDt(preTrPrevDt);
                        trBdf2Solver.setTrBdf2Stage(1);
                    }
                    if (attemptChangedNonSwitchA && luCache != null) {
                        luCache.clear();
                        attemptChangedNonSwitchA = false;
                    }
                    matrixADirty = true;
                    attemptDt = decision.nextStepWidth();
                }
            }

            if (circuitNetlist != null && circuitNetlist.getElementCount() > 0) {
                // Shift history for next time step
                matrixSolver.updateNodePotentials(attemptDt, currentTime);

                // Post-pole anti-windup: cap cPole capacitor history to [uMin, uMax] while railed
                clampSaturatedOpAmpPoles(circuitNetlist, matrixSolver);

                // Store results back into netlist
                circuitNetlist.storeResults(matrixSolver.getP(), matrixSolver.getIALT());

                // Refresh CONTROL measurement probes (voltmeter/ammeter)
                controlCoupling.updateProbes(circuitNetlist, matrixSolver.getP());

                // Calculate semiconductor conduction and switching losses and couple to thermal domain
                if (lossEngine != null) {
                    lossEngine.calculateStep(circuitNetlist, domainCoupler, attemptDt, currentTime,
                            config.getAmbientTemperature());
                }

                // Update schematic TH_PvCHIP coupled heat-flow sources from live device losses
                if (!schematicPvBindings.isEmpty() && stepSchematicPvBindings(matrixADeadband)) {
                    matrixADirty = true;
                    if (luCache != null) {
                        luCache.clear();
                    }
                }

                // Closed electro-thermal loop: losses -> heat flows -> thermal
                // solve -> temperature feedback into the electrical parameters
                if (!thermalCouplings.isEmpty() && stepThermalDomain(attemptDt, currentTime, matrixADeadband)) {
                    matrixADirty = true;
                    if (luCache != null) {
                        luCache.clear();
                    }
                }

                // Closed magnetic loop: winding currents -> reluctance solve ->
                // induced EMF into the coupled electrical winding sources
                if (!magneticRuntimes.isEmpty() && stepMagneticDomain(attemptDt, matrixADeadband)) {
                    matrixADirty = true;
                    if (luCache != null) {
                        luCache.clear();
                    }
                }

                // Closed electric-machine loop: commit converged currents/voltages,
                // advance shaft ODE / rotor lock, and seed next-step companion EMF
                if (!machineRuntimes.isEmpty()) {
                    if (stepMachineRuntimes(attemptDt, currentTime, matrixADeadband)) {
                        matrixADirty = true;
                        if (luCache != null) {
                            luCache.clear();
                        }
                    }
                    updateViewMotorProbes();
                }
            }

            // Sample the CURRENT state for data logging AFTER the solve: like
            // the classic engine, the row logged at time t holds the state of
            // the solve for [t-dt, t].
            for (int sigIdx = 0; sigIdx < values.length; sigIdx++) {
                if (signalIsThermal[sigIdx]) {
                    values[sigIdx] = (float) thermalCouplings.get(thermalSignalCoupling[sigIdx])
                            .solver.getJunctionTemperature();
                    continue;
                }
                if (signalIsMagnetic[sigIdx]) {
                    values[sigIdx] = (float) magneticRuntimes.get(magneticSignalNetwork[sigIdx])
                            .solver.getWindingFlux(magneticSignalWinding[sigIdx]);
                    continue;
                }
                if (signalIsMachine[sigIdx]) {
                    values[sigIdx] = (float) machineRuntimes.get(machineSignalIndex[sigIdx])
                            .model.getSignalValue(machineSignalKey[sigIdx]);
                    continue;
                }
                if (signalIsLoss[sigIdx]) {
                    values[sigIdx] = (float) lossEngine.evaluateLossSignal(signalNames[sigIdx]);
                    continue;
                }
                VirtualSignal vs = signalVirtual[sigIdx];
                if (vs != null) {
                    values[sigIdx] = vs.evaluate(circuitNetlist, matrixSolver.getP());
                    continue;
                }
                ControlCalculatorBuilder.Probe probe = signalProbes[sigIdx];
                if (probe != null) {
                    values[sigIdx] = (float) probe.outputHolder()._outputSignal[0][0];
                    continue;
                }
                ControlCalculatorBuilder.SignalTap tap = signalTaps[sigIdx];
                if (tap != null) {
                    int outIdx = tap.outputIndex();
                    values[sigIdx] = (float) (outIdx < tap.source()._outputSignal.length
                            ? tap.source()._outputSignal[outIdx][0] : 0.0);
                    continue;
                }
                int node = signalNodes[sigIdx];
                values[sigIdx] = node >= 0 && circuitNetlist != null
                        && node < matrixSolver.getP().length
                        ? (float) matrixSolver.getP()[node] : 0.0f;
            }

            boolean rowLoggedThisStep = false;
            if (config.isDataLoggingEnabled()) {
                long logInt = Math.max(1L, s.effectiveLoggingInterval);
                long maxRows = s.maxTotalRecordedRows;
                if (s.pwmEventStepping) {
                    if (currentTime >= recordStartTime - GRID_ALIGNMENT_EPSILON * dt) {
                        if (logInt == 1L) {
                            logInt = compactIfNeeded(s, dataContainer, maxRows);
                            if (logInt == 1L || currentTime >= s.nextPwmLogTime - GRID_ALIGNMENT_EPSILON * dt) {
                                dataContainer.insertValuesAtEnd(values, currentTime);
                                rowLoggedThisStep = true;
                                if (logInt > 1L) {
                                    double stride = logInt * dt;
                                    s.nextPwmLogTime = currentTime + stride;
                                }
                            }
                        } else if (currentTime >= s.nextPwmLogTime - GRID_ALIGNMENT_EPSILON * dt) {
                            logInt = compactIfNeeded(s, dataContainer, maxRows);
                            dataContainer.insertValuesAtEnd(values, currentTime);
                            rowLoggedThisStep = true;
                            double stride = logInt * dt;
                            s.nextPwmLogTime += stride;
                            if (s.nextPwmLogTime <= currentTime) {
                                s.nextPwmLogTime = currentTime + stride;
                            }
                        }
                    }
                } else if (stepController == null) {
                    if (currentStep % logInt == 0L
                            && currentTime >= recordStartTime - GRID_ALIGNMENT_EPSILON * dt) {
                        logInt = compactIfNeeded(s, dataContainer, maxRows);
                        if (currentStep % logInt == 0L) {
                            dataContainer.insertValuesAtEnd(values, currentTime);
                            rowLoggedThisStep = true;
                        }
                    }
                } else {
                    // Log on the uniform base grid: each accepted step (dt <=
                    // base dt) crosses at most one grid point; the row logged
                    // at grid time t holds the state of the step covering it
                    if (LOGGER.isDebugEnabled() && currentStep < 40) {
                        LOGGER.debug("step={} t={} gridRow={} threshold={} expectedSteps={}",
                                currentStep, currentTime, loggedGridRows,
                                (loggedGridRows * dt - GRID_ALIGNMENT_EPSILON * dt),
                                expectedSteps);
                    }
                    while (loggedGridRows <= lastGridRow
                            && currentTime >= loggedGridRows * dt - GRID_ALIGNMENT_EPSILON * dt) {
                        double gridTime = loggedGridRows * dt;
                        if (loggedGridRows % logInt == 0L
                                && gridTime >= recordStartTime - GRID_ALIGNMENT_EPSILON * dt) {
                            logInt = compactIfNeeded(s, dataContainer, maxRows);
                            if (loggedGridRows % logInt == 0L) {
                                dataContainer.insertValuesAtEnd(values, gridTime);
                                rowLoggedThisStep = true;
                            }
                        }
                        loggedGridRows++;
                    }
                }
            }

            if (earlyStopMatchStart != null) {
                for (int k = 0; k < earlyStopWatchers.size(); k++) {
                    if (s.earlyStopDisarmed[k]) {
                        continue;
                    }
                    EarlyStopWatcher w = earlyStopWatchers.get(k);
                    EarlyStopCondition cond = w.condition;
                    if (currentTime < cond.minTimeSec()) {
                        earlyStopMatchStart[k] = Double.NaN;
                        continue;
                    }
                    double sample = sampleEarlyStopWatcher(w, values);
                    if (cond.matches(sample)) {
                        if (Double.isNaN(earlyStopMatchStart[k])) {
                            earlyStopMatchStart[k] = currentTime;
                        }
                        double held = currentTime - earlyStopMatchStart[k];
                        if (held >= cond.holdDurationSec() - 1e-12) {
                            if (config.isDataLoggingEnabled() && !rowLoggedThisStep
                                    && currentTime >= recordStartTime - GRID_ALIGNMENT_EPSILON * dt) {
                                dataContainer.insertValuesAtEnd(values, currentTime);
                            }
                            earlyStopped = true;
                            earlyStopTime = currentTime;
                            earlyStopSignal = cond.signal();
                            earlyStopReason = cond.label()
                                    + String.format(java.util.Locale.ROOT, " (val=%.6g at t=%.6gs)", sample, currentTime);
                            s.earlyStopDisarmed[k] = true;
                            s.targetDuration = earlyStopTime;
                            break;
                        }
                    } else {
                        earlyStopMatchStart[k] = Double.NaN;
                    }
                }
                if (earlyStopped) {
                    s.lastCompletedTime = currentTime;
                    s.lastAttemptDt = attemptDt;
                    advanceTime(attemptDt);
                    currentStep++;
                    break;
                }
            }

            s.lastCompletedTime = currentTime;
            s.lastAttemptDt = attemptDt;
            advanceTime(attemptDt);
            currentStep++;

            // Report progress: candidates every PROGRESS_TICK_STEPS steps, throttled
            // to at most one callback per PROGRESS_MIN_INTERVAL_MS. Callbacks on
            // PROGRESS_GUARANTEED_TICK_STEPS boundaries and at the end of the run
            // are always delivered.
            if (progressListener != null && (currentStep % PROGRESS_TICK_STEPS == 0 || currentTime >= duration)) {
                long now = System.currentTimeMillis();
                if (currentStep % PROGRESS_GUARANTEED_TICK_STEPS == 0
                        || currentTime >= duration
                        || now - lastProgressTime >= PROGRESS_MIN_INTERVAL_MS) {
                    lastProgressTime = now;
                    progressListener.onProgress(currentTime, duration, clampStep(currentStep));
                }
            }
        }

        // Adaptive mode: the run may end between grid points; the remaining
        // grid rows are logged with the final state so the container always
        // carries the full expectedSteps + 1 uniform rows (skipped on early stop).
        if (stepController != null && !earlyStopped) {
            long logInt = Math.max(1L, s.effectiveLoggingInterval);
            long maxRows = s.maxTotalRecordedRows;
            while (loggedGridRows <= lastGridRow) {
                double gridTime = loggedGridRows * dt;
                if (config.isDataLoggingEnabled()
                        && loggedGridRows % logInt == 0L
                        && gridTime >= recordStartTime - GRID_ALIGNMENT_EPSILON * dt) {
                    logInt = compactIfNeeded(s, dataContainer, maxRows);
                    if (loggedGridRows % logInt == 0L) {
                        dataContainer.insertValuesAtEnd(values, gridTime);
                    }
                }
                loggedGridRows++;
            }
        }
        s.loggedGridRows = loggedGridRows;
        s.totalSubIterations = totalSubIterations;
        s.completedToTarget = true;

        dataContainer.setContainerStatus(ContainerStatus.FINISHED);
        long executionTimeMs = System.currentTimeMillis() - startTime;

        SimulationResult.Builder resultBuilder = SimulationResult.builder()
                .status(SimulationResult.Status.SUCCESS)
                .dataContainer(dataContainer)
                .executionTimeMs(executionTimeMs)
                .totalTimeSteps(clampStep(currentStep))
                .simulatedTime(earlyStopped ? earlyStopTime : (currentStep > 0L ? s.lastCompletedTime : 0.0))
                .warnings(collectEngineWarnings())
                .metadata("solver", matrixSolver.getSolverType().toString())
                .metadata("matrixSolver", matrixSolver.getClass().getSimpleName())
                .metadata("adaptive", stepController != null)
                .metadata("pwmEventStepping", s.pwmEventStepping)
                .metadata("rejectedSteps", stepController != null
                        ? stepController.getRejectedSteps() : 0)
                .metadata("dt", dt)
                .metadata("targetDuration", s.targetDuration)
                .metadata("circuitFile", config.getCircuitFilePath() != null
                        ? config.getCircuitFilePath() : "in-memory model")
                .metadata("parameterOverrides", config.getParameterOverrides().size())
                .metadata("parameterOverridesApplied",
                        lastOverrideResult != null ? lastOverrideResult.appliedCount() : 0)
                .metadata("totalConductionLoss", lossEngine != null ? lossEngine.getTotalConductionLosses() : 0.0)
                .metadata("totalSwitchingLoss", lossEngine != null ? lossEngine.getTotalSwitchingLosses() : 0.0)
                .metadata("totalLossEnergy", lossEngine != null ? lossEngine.getCumulativeEnergy() : 0.0)
                .metadata("switchingLossMode",
                        config.getSwitchingLossConfigs().isEmpty() ? "unconfigured" : "configured")
                .metadata("maxJunctionTemperature",
                        thermalCouplings.isEmpty() ? 0.0 : maxJunctionTemperature)
                .metadata("peakFlux", magneticRuntimes.isEmpty() ? 0.0 : peakFlux)
                .metadata("totalSubIterations", totalSubIterations)
                .metadata("earlyStopped", earlyStopped);
        if (earlyStopped) {
            resultBuilder.metadata("earlyStopTime", earlyStopTime);
            resultBuilder.metadata("earlyStopSignal", earlyStopSignal);
            resultBuilder.metadata("earlyStopReason", earlyStopReason);
        }
        if (s.pwmEventStepping) {
            resultBuilder.metadata("pwmMinStepWidth", s.pwmFineDt);
            resultBuilder.metadata("pwmMaxStepWidth", s.pwmMaxDt);
        }
        if (matrixADeadband > 0.0) {
            resultBuilder.metadata("matrixAParameterDeadband", matrixADeadband);
        }
        if (luCache != null) {
            resultBuilder.metadata("luFactorizationCacheHits", luCacheHits);
            resultBuilder.metadata("luFactorizationCacheMisses", luCacheMisses);
        }
        if (lastOverrideResult != null && !lastOverrideResult.unmatchedPaths().isEmpty()) {
            resultBuilder.metadata("parameterOverridesUnmatched",
                    List.copyOf(lastOverrideResult.unmatchedPaths()));
        }
        return resultBuilder.build();
    }

    private static void applySwitchingLossConfigs(
            SimulationConfig config,
            SemiconductorLossEngine lossEngine,
            CircuitNetlist netlist
    ) {
        List<SwitchingLossConfig> configs = config.getSwitchingLossConfigs();
        if (configs.isEmpty() || lossEngine == null) {
            return;
        }
        // Apply wildcard entries first so specific device entries can override them.
        for (SwitchingLossConfig cfg : configs) {
            if (SwitchingLossConfig.WILDCARD.equals(cfg.deviceName())) {
                for (SemiconductorDeviceLossModel model : lossEngine.getDeviceList()) {
                    model.configureScaledEnergySwitching(
                            cfg.eOnJ(), cfg.eOffJ(), cfg.iRefA(), cfg.vRefV(), cfg.tempCoeff());
                }
            }
        }
        for (SwitchingLossConfig cfg : configs) {
            if (SwitchingLossConfig.WILDCARD.equals(cfg.deviceName())) {
                continue;
            }
            SemiconductorDeviceLossModel model = lossEngine.getModel(cfg.deviceName());
            if (model == null) {
                if (netlist != null) {
                    netlist.addBuildWarning("SWITCHING_LOSS_UNKNOWN_DEVICE: Device '" + cfg.deviceName()
                            + "' not found among semiconductors in netlist");
                }
                continue;
            }
            model.configureScaledEnergySwitching(
                    cfg.eOnJ(), cfg.eOffJ(), cfg.iRefA(), cfg.vRefV(), cfg.tempCoeff());
        }
    }


    /** Thermal node index of a thermal network solver's junction (ambient = 0). */
    private static final int THERMAL_JUNCTION_NODE = 1;

    /**
     * Initializes the electro-thermal couplings from the configuration:
     * resolves each coupled device name to its netlist element and loss
     * engine device, builds the per-coupling thermal network solver and
     * wires the solved junction temperatures into the domain coupler so the
     * loss models evaluate at the simulated temperatures.
     *
     * @param config simulation configuration
     * @param circuitModel parsed circuit model (device name resolution)
     * @param solverType integration method shared with the thermal domain
     *
     * @throws IllegalArgumentException if a coupled device does not exist,
     *         is not a simulated branch element, or its type does not match
     *         the configured feedback law
     */
    private void initializeThermalDomain(final SimulationConfig config, final CircuitModel circuitModel,
                                         final SolverType solverType) {
        thermalCouplings.clear();
        maxJunctionTemperature = 0.0;
        if (!config.isThermalDomainEnabled() || circuitNetlist == null
                || circuitNetlist.getElementCount() == 0 || circuitModel == null) {
            return;
        }

        final Map<String, Long> uidsByComponentName = new HashMap<>();
        for (final CircuitModel.ComponentData component : circuitModel.getCircuitComponents()) {
            uidsByComponentName.put(component.getName(), component.getUniqueObjectIdentifier());
        }

        int totalThermalNodes = 0;
        for (final ThermalCoupling coupling : config.getThermalCouplings()) {
            final Long uid = uidsByComponentName.get(coupling.getDeviceName());
            if (uid == null) {
                throw new IllegalArgumentException("Thermal coupling device '"
                        + coupling.getDeviceName() + "' not found in the circuit");
            }
            // Programmatic circuit models carry no source uids (uid 0), so
            // the element is resolved by component name as a fallback
            int elementIndex = uid != 0 ? circuitNetlist.indexOfUid(uid) : -1;
            if (elementIndex < 0) {
                elementIndex = circuitNetlist.indexOfElementName(coupling.getDeviceName());
            }
            if (elementIndex < 0) {
                throw new IllegalArgumentException("Thermal coupling device '"
                        + coupling.getDeviceName() + "' has no simulated branch element");
            }
            final CircuitTypCore elementType = circuitNetlist.getType(elementIndex);
            switch (coupling.getFeedbackKind()) {
                case RESISTOR -> {
                    if (elementType != CircuitTypCore.LK_R) {
                        throw new IllegalArgumentException("Resistor thermal coupling device '"
                                + coupling.getDeviceName() + "' is a " + elementType);
                    }
                }
                case DIODE -> {
                    if (elementType != CircuitTypCore.LK_D) {
                        throw new IllegalArgumentException("Diode thermal coupling device '"
                                + coupling.getDeviceName() + "' is a " + elementType);
                    }
                }
            }

            int lossDeviceIndex = -1;
            if (lossEngine != null) {
                final List<SemiconductorDeviceLossModel> devices = lossEngine.getDeviceList();
                for (int i = 0; i < devices.size(); i++) {
                    if (devices.get(i).getElementIndex() == elementIndex) {
                        lossDeviceIndex = i;
                        break;
                    }
                }
            }
            if (coupling.getFeedbackKind() == ThermalCoupling.FeedbackKind.DIODE && lossDeviceIndex < 0) {
                throw new IllegalArgumentException("Diode thermal coupling device '"
                        + coupling.getDeviceName() + "' has no semiconductor loss model");
            }

            final ThermalNetworkSolver solver = new ThermalNetworkSolver(coupling.getModel(), solverType);
            solver.addHeatSource(coupling.getDeviceName(), solver.getJunctionNode());

            final double referenceTemperature = coupling.getModel().getAmbientTemperature();
            final TemperatureDependentResistor resistorFeedback;
            final TemperatureDependentDiode diodeFeedback;
            if (coupling.getFeedbackKind() == ThermalCoupling.FeedbackKind.RESISTOR) {
                resistorFeedback = new TemperatureDependentResistor(
                        circuitNetlist.getParameter(elementIndex)[ResistorParameters.INDEX_RESISTANCE],
                        coupling.getTemperatureCoefficient(), referenceTemperature);
                diodeFeedback = null;
            } else {
                resistorFeedback = null;
                diodeFeedback = new TemperatureDependentDiode(
                        circuitNetlist.getParameter(elementIndex)[DiodeParameters.INDEX_FORWARD_VOLTAGE],
                        coupling.getTemperatureCoefficient(), referenceTemperature);
            }
            thermalCouplings.add(new ThermalCouplingRuntime(solver, coupling.getDeviceName(),
                    coupling.getFeedbackKind(), elementIndex, lossDeviceIndex, resistorFeedback,
                    diodeFeedback));
            totalThermalNodes += solver.getThermalNodeCount();
        }

        // Domain coupler wiring: flat thermal node array across all couplings
        // plus the loss-device to junction-node mapping for the loss models
        domainCoupler.configureThermArray(totalThermalNodes);
        if (lossEngine != null && !lossEngine.getDeviceList().isEmpty()) {
            final int[] deviceToThermalNode = new int[lossEngine.getDeviceList().size()];
            Arrays.fill(deviceToThermalNode, -1);
            int nodeOffset = 0;
            for (final ThermalCouplingRuntime coupling : thermalCouplings) {
                if (coupling.lossDeviceIndex >= 0) {
                    deviceToThermalNode[coupling.lossDeviceIndex] = nodeOffset + THERMAL_JUNCTION_NODE;
                }
                nodeOffset += coupling.solver.getThermalNodeCount();
            }
            domainCoupler.configureThermToLkDeviceMapping(deviceToThermalNode);
        }
    }

    /**
     * Runs one closed electro-thermal coupling cycle for an accepted time
     * step: pushes each device's dissipation into its thermal network
     * (semiconductor losses from the loss engine, ohmic dissipation
     * I^2 R for resistors), steps the thermal networks with the
     * electrical time step, applies the solved junction temperatures to the
     * electrical parameters (resistance or forward voltage) and publishes
     * all node temperatures to the domain coupler.
     *
     * @param dt accepted time step width in seconds
     * @param time current simulation time in seconds
     */
    private static boolean exceedsDeadband(final double current, final double next, final double deadband) {
        if (Double.isNaN(current) && Double.isNaN(next)) {
            return false;
        }
        if (!Double.isFinite(current) || !Double.isFinite(next)) {
            return true;
        }
        if (current == next) {
            return false;
        }
        if (deadband <= 0.0) {
            return true;
        }
        return Math.abs(next - current) > deadband * Math.max(Math.abs(current), 1e-12);
    }

    private record EarlyStopWatcher(
            EarlyStopCondition condition,
            int recordedIndex,
            int nodeIndex,
            VirtualSignal virtualSignal,
            ControlCalculatorBuilder.Probe probe,
            ControlCalculatorBuilder.SignalTap tap,
            boolean isLoss,
            int thermalCouplingIdx,
            int magneticNetIdx,
            String magneticWinding,
            int machineIdx,
            String machineKey) {
    }

    private List<EarlyStopWatcher> resolveEarlyStopWatchers(
            final List<EarlyStopCondition> conditions,
            final CircuitModel circuitModel,
            final String[] recordedNames) {
        if (conditions == null || conditions.isEmpty()) {
            return List.of();
        }
        final List<EarlyStopWatcher> out = new ArrayList<>(conditions.size());
        for (final EarlyStopCondition cond : conditions) {
            final String sig = cond.signal();
            int recIdx = -1;
            for (int i = 0; i < recordedNames.length; i++) {
                if (recordedNames[i].equals(sig)) {
                    recIdx = i;
                    break;
                }
            }
            if (recIdx < 0) {
                for (int i = 0; i < recordedNames.length; i++) {
                    if (recordedNames[i].equalsIgnoreCase(sig)) {
                        recIdx = i;
                        break;
                    }
                }
            }
            if (recIdx >= 0) {
                out.add(new EarlyStopWatcher(cond, recIdx, -1, null, null, null,
                        false, -1, -1, null, -1, null));
                continue;
            }
            // Not in recorded signals — resolve directly against the engine namespaces
            VirtualSignal vs = VirtualSignal.resolve(sig, circuitModel, circuitNetlist);
            ControlCalculatorBuilder.Probe probe = null;
            ControlCalculatorBuilder.SignalTap tap = null;
            if (vs == null && controlCoupling != null) {
                for (ControlCalculatorBuilder.Probe p : controlCoupling.probes()) {
                    if (p.name().equalsIgnoreCase(sig)
                            || (p.componentName() != null && p.componentName().equalsIgnoreCase(sig))) {
                        probe = p;
                        break;
                    }
                }
                if (probe == null) {
                    for (ControlCalculatorBuilder.SignalTap t : controlCoupling.signalTaps()) {
                        if (t.name().equalsIgnoreCase(sig)) {
                            tap = t;
                            break;
                        }
                    }
                }
            }
            int nodeIdx = (vs == null && probe == null && tap == null && circuitNetlist != null)
                    ? circuitNetlist.getLabelResolver().getIndex(sig) : -1;
            int thermIdx = -1;
            if (vs == null && probe == null && tap == null && sig.startsWith("Tj_")) {
                for (int c = 0; c < thermalCouplings.size(); c++) {
                    if (("Tj_" + thermalCouplings.get(c).deviceName).equals(sig)) {
                        thermIdx = c;
                        break;
                    }
                }
            }
            int magIdx = -1;
            String magWinding = null;
            if (vs == null && probe == null && tap == null && thermIdx < 0 && sig.startsWith("Phi_")) {
                String wName = sig.substring("Phi_".length());
                for (int n = 0; n < magneticRuntimes.size(); n++) {
                    if (magneticRuntimes.get(n).windingBindings.containsKey(wName)) {
                        magIdx = n;
                        magWinding = wName;
                        break;
                    }
                }
            }
            int machIdx = -1;
            String machKey = null;
            if (vs == null && probe == null && tap == null && thermIdx < 0 && magIdx < 0 && !machineRuntimes.isEmpty()) {
                for (int m = 0; m < machineRuntimes.size(); m++) {
                    String prefix = machineRuntimes.get(m).binding.name() + ".";
                    if (sig.startsWith(prefix)) {
                        String key = sig.substring(prefix.length());
                        for (String supported : machineRuntimes.get(m).model.getSupportedSignalKeys()) {
                            if (supported.equals(key)) {
                                machIdx = m;
                                machKey = key;
                                break;
                            }
                        }
                        if (machIdx >= 0) break;
                    }
                }
            }
            boolean isLoss = vs == null && probe == null && tap == null && nodeIdx < 0
                    && thermIdx < 0 && magIdx < 0 && machIdx < 0
                    && lossEngine != null && lossEngine.hasLossSignal(sig);

            if (vs != null || probe != null || tap != null || nodeIdx >= 0
                    || thermIdx >= 0 || magIdx >= 0 || machIdx >= 0 || isLoss) {
                out.add(new EarlyStopWatcher(cond, -1, nodeIdx, vs, probe, tap,
                        isLoss, thermIdx, magIdx, magWinding, machIdx, machKey));
            } else if (circuitNetlist != null) {
                circuitNetlist.addBuildWarning("EARLY_STOP_SIGNAL_NOT_FOUND: Signal '" + sig
                        + "' could not be resolved for early-stop condition '" + cond.label() + "'.");
            }
        }
        return out;
    }

    private double sampleEarlyStopWatcher(final EarlyStopWatcher w, final float[] recordedValues) {
        if (w.recordedIndex >= 0 && w.recordedIndex < recordedValues.length) {
            return recordedValues[w.recordedIndex];
        }
        if (w.thermalCouplingIdx >= 0) {
            return thermalCouplings.get(w.thermalCouplingIdx).solver.getJunctionTemperature();
        }
        if (w.magneticNetIdx >= 0) {
            return magneticRuntimes.get(w.magneticNetIdx).solver.getWindingFlux(w.magneticWinding);
        }
        if (w.machineIdx >= 0) {
            return machineRuntimes.get(w.machineIdx).model.getSignalValue(w.machineKey);
        }
        if (w.isLoss) {
            return lossEngine.evaluateLossSignal(w.condition.signal());
        }
        if (w.virtualSignal != null) {
            return w.virtualSignal.evaluate(circuitNetlist, matrixSolver.getP());
        }
        if (w.probe != null) {
            return w.probe.outputHolder()._outputSignal[0][0];
        }
        if (w.tap != null) {
            int outIdx = w.tap.outputIndex();
            return outIdx < w.tap.source()._outputSignal.length ? w.tap.source()._outputSignal[outIdx][0] : 0.0;
        }
        if (w.nodeIndex >= 0 && circuitNetlist != null && w.nodeIndex < matrixSolver.getP().length) {
            return matrixSolver.getP()[w.nodeIndex];
        }
        return Double.NaN;
    }

    private boolean stepThermalDomain(final double dt, final double time, final double deadband) {
        final double[] deviceLosses = lossEngine != null ? lossEngine.getAllPowerLosses() : null;

        for (final ThermalCouplingRuntime coupling : thermalCouplings) {
            final double power;
            if (coupling.lossDeviceIndex >= 0 && deviceLosses != null) {
                power = deviceLosses[coupling.lossDeviceIndex];
            } else {
                final double[] parameters = circuitNetlist.getParameter(coupling.elementIndex);
                final double current = parameters[ResistorParameters.INDEX_CURRENT];
                power = current * current * parameters[ResistorParameters.INDEX_RESISTANCE];
            }
            coupling.solver.setDeviceHeatFlow(coupling.deviceName, power);
        }

        for (final ThermalCouplingRuntime coupling : thermalCouplings) {
            coupling.solver.step(dt, time);
        }

        boolean matrixChanged = false;
        int nodeOffset = 0;
        double junctionMaximum = Double.NEGATIVE_INFINITY;
        for (final ThermalCouplingRuntime coupling : thermalCouplings) {
            final double junctionTemperature = coupling.solver.getJunctionTemperature();
            final double[] parameters = circuitNetlist.getParameter(coupling.elementIndex);
            switch (coupling.kind) {
                case RESISTOR -> {
                    final double nextR = coupling.resistorFeedback.resistanceAt(junctionTemperature);
                    if (exceedsDeadband(parameters[ResistorParameters.INDEX_RESISTANCE], nextR, deadband)) {
                        parameters[ResistorParameters.INDEX_RESISTANCE] = nextR;
                        matrixChanged = true;
                    }
                }
                case DIODE -> parameters[DiodeParameters.INDEX_FORWARD_VOLTAGE] =
                        coupling.diodeFeedback.forwardVoltageAt(junctionTemperature);
            }
            for (int node = 0; node < coupling.solver.getThermalNodeCount(); node++) {
                domainCoupler.setThermNodeTemperature(nodeOffset + node,
                        coupling.solver.getTemperature(ThermalNode.of(node)));
            }
            nodeOffset += coupling.solver.getThermalNodeCount();
            junctionMaximum = Math.max(junctionMaximum, junctionTemperature);
        }
        maxJunctionTemperature = junctionMaximum;
        return matrixChanged;
    }

    /**
     * Resolves schematic {@code TH_PvCHIP} elements that are coupled to an electrical
     * component (via {@code coupledReferenceID} or {@code parameterStrings[0]}).
     */
    private void initializeSchematicPvBindings(final CircuitModel model) {
        schematicPvBindings.clear();
        if (model == null || circuitNetlist == null || circuitNetlist.getElementCount() == 0) {
            return;
        }
        final List<CircuitModel.ComponentData> candidates = new ArrayList<>();
        candidates.addAll(model.getThermalComponents());
        candidates.addAll(model.getCircuitComponents());

        for (final CircuitModel.ComponentData comp : candidates) {
            if (comp.getType() != CircuitTypCore.TH_PvCHIP.getTypeNumber()) {
                continue;
            }
            final int pvIdx = findNetlistElementIndex(comp.getUniqueObjectIdentifier(), comp.getName());
            if (pvIdx < 0) {
                continue;
            }
            // If explicitly configured as constant DC loss (401), do not overwrite with coupling
            final double[] pvParams = circuitNetlist.getParameter(pvIdx);
            final int mode = (pvParams != null && pvParams.length > 0) ? (int) pvParams[0] : 0;
            if (mode == gecko.core.circuit.SourceType.QUELLE_DC
                    || mode == gecko.core.circuit.SourceType.QUELLE_DC_NEW) {
                continue;
            }

            final long targetUid = comp.getCoupledReferenceID();
            final String targetName = stripLeadingSlash(firstParameterString(comp));
            if (targetUid == 0 && targetName == null) {
                continue;
            }

            final int targetIdx = findNetlistElementIndex(targetUid, targetName);
            if (targetIdx < 0) {
                continue;
            }
            final boolean isSemi = lossEngine != null && lossEngine.getModel(targetIdx) != null;
            final double tempCoeff = readMergedParam(comp, 2, 0.0);
            final double refTemp = readMergedParam(comp, 3, 25.0);

            final CircuitTypCore targetType = circuitNetlist.getType(targetIdx);
            final double[] tp = circuitNetlist.getParameter(targetIdx);
            double nominalR = 0.0;
            double nominalVf = 0.0;
            int onRSlot = -1;
            boolean isResistor = false;
            boolean isDiode = false;
            if (targetType == CircuitTypCore.LK_R && tp != null && tp.length > ResistorParameters.INDEX_RESISTANCE) {
                nominalR = tp[ResistorParameters.INDEX_RESISTANCE];
                isResistor = true;
            } else if (targetType == CircuitTypCore.LK_S && tp != null && tp.length > 1) {
                nominalR = tp[1];
                onRSlot = 1;
            } else if (targetType == CircuitTypCore.LK_MOSFET && tp != null && tp.length > 2) {
                nominalR = tp[2];
                onRSlot = 2;
            } else if ((targetType == CircuitTypCore.LK_D
                    || targetType == CircuitTypCore.LK_THYR
                    || targetType == CircuitTypCore.LK_IGBT)
                    && tp != null && tp.length > DiodeParameters.INDEX_FORWARD_VOLTAGE) {
                nominalVf = tp[DiodeParameters.INDEX_FORWARD_VOLTAGE];
                isDiode = true;
            }

            schematicPvBindings.add(new SchematicPvBinding(
                    pvIdx, targetIdx, isSemi, tempCoeff, refTemp,
                    nominalR, nominalVf, onRSlot, isResistor, isDiode));
        }
    }

    private static double readMergedParam(final CircuitModel.ComponentData comp,
                                          final int index,
                                          final double fallback) {
        final var paramMap = comp.getParameters();
        if (paramMap != null) {
            final Object val = paramMap.get("param" + index);
            if (val instanceof Number n && Double.isFinite(n.doubleValue())) {
                return n.doubleValue();
            }
        }
        final double[] raw = comp.getRawParameters();
        if (raw != null && index < raw.length && Double.isFinite(raw[index])) {
            return raw[index];
        }
        return fallback;
    }

    private static String firstParameterString(final CircuitModel.ComponentData comp) {
        final String[] ps = comp.getParameterStrings();
        if (ps == null || ps.length == 0 || ps[0] == null) {
            return null;
        }
        return ps[0];
    }

    private static String stripLeadingSlash(final String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty() || "0".equals(trimmed)
                || "NIX_NIX_NIX".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed;
    }

    private int findNetlistElementIndex(final long uid, final String name) {
        if (uid != 0) {
            final int byUid = circuitNetlist.indexOfUid(uid);
            if (byUid >= 0) {
                return byUid;
            }
        }
        if (name != null && !name.isBlank()) {
            return circuitNetlist.indexOfElementName(name);
        }
        return -1;
    }

    /**
     * Pushes live device power losses into all bound schematic {@code TH_PvCHIP} elements.
     */
    private boolean stepSchematicPvBindings(final double deadband) {
        boolean matrixChanged = false;
        final double[] pVec = matrixSolver.getP();
        for (final SchematicPvBinding binding : schematicPvBindings) {
            double powerW = 0.0;
            if (binding.semiconductor && lossEngine != null) {
                final var model = lossEngine.getModel(binding.targetElementIdx);
                if (model != null) {
                    powerW = model.getTotalLoss();
                }
            } else {
                final CircuitTypCore targetType = circuitNetlist.getType(binding.targetElementIdx);
                final double[] tp = circuitNetlist.getParameter(binding.targetElementIdx);
                if (targetType == CircuitTypCore.LK_R) {
                    final double r = (tp != null && tp.length > ResistorParameters.INDEX_RESISTANCE)
                            ? tp[ResistorParameters.INDEX_RESISTANCE] : 0.0;
                    if (Double.isFinite(r) && r > 0.0) {
                        final int nx = circuitNetlist.getNodeX(binding.targetElementIdx);
                        final int ny = circuitNetlist.getNodeY(binding.targetElementIdx);
                        final double vX = (nx > 0 && nx < pVec.length) ? pVec[nx] : 0.0;
                        final double vY = (ny > 0 && ny < pVec.length) ? pVec[ny] : 0.0;
                        final double dv = vX - vY;
                        powerW = (dv * dv) / r;
                    }
                } else if (targetType == CircuitTypCore.LK_S
                        || targetType == CircuitTypCore.LK_MOSFET
                        || targetType == CircuitTypCore.LK_D
                        || targetType == CircuitTypCore.LK_THYR
                        || targetType == CircuitTypCore.LK_IGBT) {
                    if (tp != null && tp.length > DiodeParameters.INDEX_CURRENT) {
                        final double i = tp[DiodeParameters.INDEX_CURRENT];
                        double v;
                        if (tp.length > DiodeParameters.INDEX_VOLTAGE
                                && Double.isFinite(tp[DiodeParameters.INDEX_VOLTAGE])) {
                            v = tp[DiodeParameters.INDEX_VOLTAGE];
                        } else {
                            final int nx = circuitNetlist.getNodeX(binding.targetElementIdx);
                            final int ny = circuitNetlist.getNodeY(binding.targetElementIdx);
                            final double vX = (nx > 0 && nx < pVec.length) ? pVec[nx] : 0.0;
                            final double vY = (ny > 0 && ny < pVec.length) ? pVec[ny] : 0.0;
                            v = vX - vY;
                        }
                        if (Double.isFinite(v) && Double.isFinite(i)) {
                            powerW = Math.max(0.0, v * i);
                        }
                    }
                }
            }
            if (!Double.isFinite(powerW) || powerW < 0.0) {
                powerW = 0.0;
            }
            final double[] pvParams = circuitNetlist.getParameter(binding.pvElementIdx);
            if (pvParams != null
                    && pvParams.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                pvParams[gecko.core.circuit.parameters.SourceParameters.INDEX_SOURCE_TYPE] =
                        gecko.core.circuit.SourceType.QUELLE_SIGNALGESTEUERT_NEW;
                pvParams[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = powerW;
            }

            // Closed-loop electro-thermal feedback when param2 (tempCoeff) != 0
            if (binding.tempCoeff != 0.0) {
                final int pnx = circuitNetlist.getNodeX(binding.pvElementIdx);
                final int pny = circuitNetlist.getNodeY(binding.pvElementIdx);
                final int tjNode = pny > 0 ? pny : pnx;
                if (tjNode > 0 && tjNode < pVec.length && Double.isFinite(pVec[tjNode])) {
                    final double dT = pVec[tjNode] - binding.refTemp;
                    final double[] tp = circuitNetlist.getParameter(binding.targetElementIdx);
                    if (tp != null) {
                        if (binding.isResistor && tp.length > ResistorParameters.INDEX_RESISTANCE
                                && binding.nominalResistance > 0.0) {
                            final double nextR = Math.max(
                                    1e-12, binding.nominalResistance * (1.0 + binding.tempCoeff * dT));
                            if (exceedsDeadband(tp[ResistorParameters.INDEX_RESISTANCE], nextR, deadband)) {
                                tp[ResistorParameters.INDEX_RESISTANCE] = nextR;
                                matrixChanged = true;
                            }
                        } else if (binding.isDiode && tp.length > DiodeParameters.INDEX_FORWARD_VOLTAGE) {
                            tp[DiodeParameters.INDEX_FORWARD_VOLTAGE] = Math.max(
                                    0.0, binding.nominalForwardVoltage - binding.tempCoeff * dT);
                        } else if (binding.onResistanceSlot >= 0
                                && tp.length > binding.onResistanceSlot
                                && binding.nominalResistance > 0.0) {
                            final double oldROn = tp[binding.onResistanceSlot];
                            final double newROn = Math.max(
                                    1e-12, binding.nominalResistance * (1.0 + binding.tempCoeff * dT));
                            if (exceedsDeadband(oldROn, newROn, deadband)) {
                                tp[binding.onResistanceSlot] = newROn;
                                if (tp.length > 0
                                        && Math.abs(tp[0] - oldROn) <= 1e-6 * Math.max(1.0, Math.abs(oldROn))
                                        && tp[0] != newROn) {
                                    tp[0] = newROn;
                                    matrixChanged = true;
                                }
                            }
                        }
                    }
                }
            }
        }
        return matrixChanged;
    }

    private record SchematicPvBinding(
            int pvElementIdx,
            int targetElementIdx,
            boolean semiconductor,
            double tempCoeff,
            double refTemp,
            double nominalResistance,
            double nominalForwardVoltage,
            int onResistanceSlot,
            boolean isResistor,
            boolean isDiode) {
    }

    /**
     * Updates rail-clamping state ({@link gecko.core.circuit.parameters.SourceParameters#INDEX_CLAMP_STATE}:
     * -1 = U_min, 0 = linear, +1 = U_max) for op-amp VCVS stages marked with
     * {@link gecko.core.circuit.parameters.SourceParameters#INDEX_CLAMP_ENABLED} {@code == 1.0}.
     */
    private static boolean updateClampedVcvsStates(final CircuitNetlist netlist, final double[] pVec) {
        if (netlist == null || pVec == null) {
            return false;
        }
        boolean changed = false;
        for (final CircuitNetlist.VcvsCoupling vc : netlist.getVcvsCouplings()) {
            final double[] srcParams = netlist.getParameter(vc.sourceElement());
            if (srcParams == null
                    || srcParams.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_ENABLED
                    || srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_ENABLED] != 1.0) {
                continue;
            }
            final int mx = netlist.getNodeX(vc.measuredElement());
            final int my = netlist.getNodeY(vc.measuredElement());
            final double vMx = (mx > 0 && mx < pVec.length) ? pVec[mx] : 0.0;
            final double vMy = (my > 0 && my < pVec.length) ? pVec[my] : 0.0;
            final double vCmd = vc.gain() * (vMx - vMy);
            final double uMin = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MIN];
            final double uMax = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MAX];
            final double prev = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_STATE];
            final double next;
            if (vCmd > uMax) {
                // Transition through linear mode (0.0) when jumping across rails so an
                // input that returned to the linear band locks onto the implicit solution.
                next = (prev == -1.0) ? 0.0 : 1.0;
            } else if (vCmd < uMin) {
                next = (prev == 1.0) ? 0.0 : -1.0;
            } else {
                next = 0.0;
            }
            if (next != prev) {
                srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_STATE] = next;
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Narrows per-step VCVS clamp rails to {@code [vPrev - SR*dt, vPrev + SR*dt]}
     * intersected with the static supply rails for op-amps with explicit slew rate.
     */
    private static void prepareSlewRateClamps(final CircuitNetlist netlist,
                                              final MnaSolver solver,
                                              final double dt) {
        if (netlist == null || !(solver instanceof gecko.core.simulation.solver.MatrixSolver ms)) {
            return;
        }
        final double[] pAlt = ms.getPALT();
        if (pAlt == null) {
            return;
        }
        for (final CircuitNetlist.VcvsCoupling vc : netlist.getVcvsCouplings()) {
            final int srcIdx = vc.sourceElement();
            final double[] srcParams = netlist.getParameter(srcIdx);
            if (srcParams == null
                    || srcParams.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_RAIL_MAX
                    || srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_ENABLED] != 1.0) {
                continue;
            }
            final double slewRate = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_SLEW_RATE];
            if (!(slewRate > 0.0) || !Double.isFinite(slewRate)) {
                continue;
            }
            final int sx = netlist.getNodeX(srcIdx);
            final int sy = netlist.getNodeY(srcIdx);
            final double vPrevX = (sx > 0 && sx < pAlt.length) ? pAlt[sx] : 0.0;
            final double vPrevY = (sy > 0 && sy < pAlt.length) ? pAlt[sy] : 0.0;
            final double vPrev = vPrevX - vPrevY;
            final double railMin = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_RAIL_MIN];
            final double railMax = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_RAIL_MAX];
            final double maxDelta = slewRate * dt;
            srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MIN] =
                    Math.max(railMin, vPrev - maxDelta);
            srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MAX] =
                    Math.min(railMax, vPrev + maxDelta);
        }
    }

    /**
     * Clamps the dominant-pole capacitor history voltage to {@code [uMin, uMax]} relative
     * to {@code nRef} while a coupled op-amp output stage is rail-clamped, preventing
     * integrator windup without limiting linear high-frequency gain before the pole.
     */
    private static void clampSaturatedOpAmpPoles(final CircuitNetlist netlist,
                                                 final MnaSolver solver) {
        if (netlist == null || !(solver instanceof gecko.core.simulation.solver.MatrixSolver ms)) {
            return;
        }
        for (final CircuitNetlist.VcvsCoupling vc : netlist.getVcvsCouplings()) {
            final double[] srcParams = netlist.getParameter(vc.sourceElement());
            if (srcParams == null
                    || srcParams.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_ENABLED
                    || srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_ENABLED] != 1.0
                    || srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_STATE] == 0.0) {
                continue;
            }
            final int measIdx = vc.measuredElement();
            if (netlist.getType(measIdx) == CircuitTypCore.LK_C) {
                final int nPole = netlist.getNodeX(measIdx);
                final int nRef = netlist.getNodeY(measIdx);
                final double uMin = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MIN];
                final double uMax = srcParams[gecko.core.circuit.parameters.SourceParameters.INDEX_CLAMP_MAX];
                ms.clampNodeHistory(nPole, nRef, uMin, uMax);
            }
        }
    }

    /**
     * Newton-Raphson tangent permeance and companion flux update for schematic
     * {@code NONLIN_REL} (type 52) elements.
     */
    private void resetTimeAccumulator() {
        timeSum = 0.0;
        timeComp = 0.0;
        currentTime = 0.0;
    }

    /**
     * Advances simulation time using Neumaier compensated summation to prevent
     * linear floating-point drift across {@code 10^6+} fixed or variable steps.
     *
     * @param delta positive time step increment [s]
     */
    private void advanceTime(final double delta) {
        final double t = timeSum + delta;
        if (Math.abs(timeSum) >= Math.abs(delta)) {
            timeComp += (timeSum - t) + delta;
        } else {
            timeComp += (delta - t) + timeSum;
        }
        timeSum = t;
        currentTime = timeSum + timeComp;
    }

    private static final int NONLIN_REL_UNCHANGED = 0;
    private static final int NONLIN_REL_RHS_CHANGED = 1;
    private static final int NONLIN_REL_MATRIX_CHANGED = 2;

    private static int updateNonlinearReluctanceStates(final CircuitNetlist netlist, final double[] pVec) {
        if (netlist == null || pVec == null) {
            return NONLIN_REL_UNCHANGED;
        }
        int status = NONLIN_REL_UNCHANGED;
        final int count = netlist.getElementCount();
        for (int i = 0; i < count; i++) {
            if (netlist.getType(i) != CircuitTypCore.NONLIN_REL) {
                continue;
            }
            final double[] params = netlist.getParameter(i);
            if (params == null
                    || params.length <= gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_LAST_MMF) {
                continue;
            }
            final gecko.core.magnetic.NonlinearReluctance model =
                    gecko.core.circuit.parameters.NonlinearReluctanceParameters.createModel(params);
            if (model == null) {
                continue;
            }

            final int nx = netlist.getNodeX(i);
            final int ny = netlist.getNodeY(i);
            final double vX = (nx > 0 && nx < pVec.length) ? pVec[nx] : 0.0;
            final double vY = (ny > 0 && ny < pVec.length) ? pVec[ny] : 0.0;
            final double fDrop = vX - vY;
            final double prevF = params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_LAST_MMF];
            final double phi = model.flux(fDrop);
            final double pDiff = model.differentialPermeance(fDrop);
            final double newReff = 1.0 / pDiff;
            final double newIcomp = phi - pDiff * fDrop;

            final double prevReff = params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE];
            final double prevIcomp = params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX];
            final boolean fConv = Math.abs(fDrop - prevF) <= 1e-9 + 1e-9 * Math.abs(fDrop);
            final boolean rConv = Math.abs(newReff - prevReff) <= 1e-9 * Math.max(1.0, Math.abs(newReff));
            final boolean iConv = Math.abs(newIcomp - prevIcomp) <= 1e-12 + 1e-9 * Math.abs(phi);
            if (!fConv || !rConv || !iConv) {
                if (newReff != prevReff) {
                    params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_EFF_RELUCTANCE] = newReff;
                    status |= NONLIN_REL_MATRIX_CHANGED;
                }
                params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_COMPANION_FLUX] = newIcomp;
                params[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_LAST_MMF] = fDrop;
                status |= NONLIN_REL_RHS_CHANGED;
            }
        }
        return status;
    }

    /**
     * Auto-couples schematic {@code REL_INDUCTOR} (type 25) windings that reference
     * a {@code REL_RELUCTANCE} (24) or {@code NONLIN_REL} (52) core component via
     * {@code coupledReferenceID} or {@code parameterStrings[0]}. Multiple windings
     * referencing the same core share a single {@link MagneticNetworkSolver} connected
     * in series around the magnetic loop ({@code F_core = sum(N_k * i_k)}).
     */
    private void initializeSchematicMagneticBindings(final CircuitModel model,
                                                     final gecko.core.allg.SolverType solverType) {
        if (model == null || circuitNetlist == null || circuitNetlist.getElementCount() == 0) {
            return;
        }
        final Map<CircuitModel.ComponentData, List<WindingBindingSpec>> byCore =
                new java.util.LinkedHashMap<>();
        for (final CircuitModel.ComponentData comp : model.getCircuitComponents()) {
            if (comp.getType() != CircuitTypCore.REL_INDUCTOR.getTypeNumber()) {
                continue;
            }
            final long targetUid = comp.getCoupledReferenceID();
            final String targetName = stripLeadingSlash(firstParameterString(comp));
            if (targetUid == 0 && targetName == null) {
                continue;
            }
            CircuitModel.ComponentData coreComp = null;
            for (final CircuitModel.ComponentData cand : model.getCircuitComponents()) {
                if (cand.getType() != CircuitTypCore.REL_RELUCTANCE.getTypeNumber()
                        && cand.getType() != CircuitTypCore.NONLIN_REL.getTypeNumber()) {
                    continue;
                }
                if ((targetUid != 0 && cand.getUniqueObjectIdentifier() == targetUid)
                        || (targetName != null && targetName.equals(cand.getName()))) {
                    coreComp = cand;
                    break;
                }
            }
            if (coreComp == null) {
                continue;
            }
            final int elemIdx = findNetlistElementIndex(comp.getUniqueObjectIdentifier(), comp.getName());
            if (elemIdx < 0) {
                continue;
            }
            final double[] wp = circuitNetlist.getParameter(elemIdx);
            final int turns = (wp != null && wp.length > 2 && Double.isFinite(wp[2]) && wp[2] >= 1.0)
                    ? (int) Math.round(wp[2]) : 10;
            byCore.computeIfAbsent(coreComp, ignored -> new ArrayList<>())
                    .add(new WindingBindingSpec(comp.getName(), turns, elemIdx));
        }

        for (final Map.Entry<CircuitModel.ComponentData, List<WindingBindingSpec>> entry : byCore.entrySet()) {
            final CircuitModel.ComponentData coreComp = entry.getKey();
            final List<WindingBindingSpec> bindings = entry.getValue();
            final int coreElemIdx = findNetlistElementIndex(coreComp.getUniqueObjectIdentifier(), coreComp.getName());
            final double[] cp = coreElemIdx >= 0
                    ? circuitNetlist.getParameter(coreElemIdx)
                    : mergeCoreParameters(coreComp);
            final double rm0 = (cp != null
                    && cp.length > gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0
                    && Double.isFinite(cp[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0])
                    && cp[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0] > 0.0)
                    ? cp[gecko.core.circuit.parameters.NonlinearReluctanceParameters.INDEX_RM0]
                    : gecko.core.circuit.parameters.NonlinearReluctanceParameters.DEFAULT_RM0;

            final MagneticNetworkSolver solver = new MagneticNetworkSolver(solverType);
            final MagneticRuntime runtime = new MagneticRuntime(solver);
            final double pDiff0 = 1.0 / rm0;
            final boolean hasMutual = bindings.size() >= 2;
            for (int k = 0; k < bindings.size(); k++) {
                final WindingBindingSpec spec = bindings.get(k);
                final gecko.core.magnetic.MagneticNode nodeA = gecko.core.magnetic.MagneticNode.of(k + 1);
                final gecko.core.magnetic.MagneticNode nodeB = (k == 0)
                        ? gecko.core.magnetic.MagneticNode.REFERENCE
                        : gecko.core.magnetic.MagneticNode.of(k);
                solver.addWinding(new gecko.core.magnetic.MagneticWinding(
                        spec.name, spec.turns, nodeA, nodeB));
                runtime.windingBindings.put(spec.name, new int[]{spec.elemIdx});
                final double rawL = spec.turns * (double) spec.turns * pDiff0;
                final double lInit = hasMutual ? rawL * (1.0 + SHARED_CORE_LEAKAGE_FRACTION) : rawL;
                final double[] wp = circuitNetlist.getParameter(spec.elemIdx);
                if (wp != null && wp.length > InductorParameters.INDEX_INDUCTANCE) {
                    wp[InductorParameters.INDEX_INDUCTANCE] = lInit;
                }
                if (wp != null && wp.length > InductorParameters.INDEX_EFFECTIVE_L) {
                    wp[InductorParameters.INDEX_EFFECTIVE_L] = lInit;
                }
            }

            if (bindings.size() >= 2) {
                for (int i = 0; i < bindings.size(); i++) {
                    for (int j = i + 1; j < bindings.size(); j++) {
                        final WindingBindingSpec wi = bindings.get(i);
                        final WindingBindingSpec wj = bindings.get(j);
                        final double l1 = wi.turns * (double) wi.turns * pDiff0 * (1.0 + SHARED_CORE_LEAKAGE_FRACTION);
                        final double l2 = wj.turns * (double) wj.turns * pDiff0 * (1.0 + SHARED_CORE_LEAKAGE_FRACTION);
                        final double m = wi.turns * (double) wj.turns * pDiff0;
                        final var coupling = circuitNetlist.registerDynamicMutualCoupling(
                                wi.elemIdx, wj.elemIdx, m, l1, l2);
                        runtime.mutualBindings.add(new MutualBinding(wi.name, wj.name, wi.turns, wj.turns, coupling));
                    }
                }
            }

            final gecko.core.magnetic.MagneticNode coreTop = gecko.core.magnetic.MagneticNode.of(bindings.size());
            final gecko.core.magnetic.NonlinearReluctance nlModel =
                    coreComp.getType() == CircuitTypCore.NONLIN_REL.getTypeNumber()
                            ? gecko.core.circuit.parameters.NonlinearReluctanceParameters.createModel(cp)
                            : null;
            if (nlModel != null) {
                solver.addNonlinearReluctance(coreComp.getName(),
                        coreTop,
                        gecko.core.magnetic.MagneticNode.REFERENCE,
                        nlModel);
            } else {
                solver.addReluctance(coreComp.getName(),
                        coreTop,
                        gecko.core.magnetic.MagneticNode.REFERENCE,
                        gecko.core.magnetic.ReluctanceBranch.ofReluctance(rm0));
            }
            magneticRuntimes.add(runtime);
        }
    }

    private record WindingBindingSpec(String name, int turns, int elemIdx) {
    }

    private static double[] mergeCoreParameters(final CircuitModel.ComponentData coreComp) {
        final double[] raw = coreComp.getRawParameters();
        final double[] out = raw != null ? Arrays.copyOf(raw, Math.max(raw.length, 4)) : new double[4];
        final var paramMap = coreComp.getParameters();
        if (paramMap != null) {
            for (int i = 0; i < 4; i++) {
                final Object val = paramMap.get("param" + i);
                if (val instanceof Number n && Double.isFinite(n.doubleValue())) {
                    out[i] = n.doubleValue();
                }
            }
        }
        return out;
    }

    private static final class MachineRuntime {
        private final CircuitNetlist.MachineBinding binding;
        private final gecko.core.machine.ElectricalMachineModel model;
        private final ControlCalculatorBuilder.SignalTap externalTorqueTap;
        private final ControlCalculatorBuilder.SignalTap externalLockTap;
        private final double[] currentsBuf;
        private final double[] voltagesBuf;
        private final double[] prevEmfTarget;
        private final double[] prevResidual;
        private boolean hasAaHistory;

        MachineRuntime(final CircuitNetlist.MachineBinding binding,
                       final gecko.core.machine.ElectricalMachineModel model,
                       final ControlCalculatorBuilder.SignalTap externalTorqueTap,
                       final ControlCalculatorBuilder.SignalTap externalLockTap) {
            this.binding = binding;
            this.model = model;
            this.externalTorqueTap = externalTorqueTap;
            this.externalLockTap = externalLockTap;
            final int n = binding.rElemIndices().length;
            this.currentsBuf = new double[n];
            this.voltagesBuf = new double[n];
            this.prevEmfTarget = new double[n];
            this.prevResidual = new double[n];
        }
    }

    private static boolean isSupportedMachineType(final CircuitTypCore type) {
        return type == CircuitTypCore.LK_MOTOR_PMSM
                || type == CircuitTypCore.LK_MOTOR_SMSALIENT
                || type == CircuitTypCore.LK_MOTOR_SMROUND
                || type == CircuitTypCore.LK_MOTOR_IMA
                || type == CircuitTypCore.LK_MOTOR_IMC
                || type == CircuitTypCore.LK_MOTOR_IMSAT
                || type == CircuitTypCore.LK_MOTOR
                || type == CircuitTypCore.LK_MOTOR_PERM;
    }

    private static boolean hasElectricalMachines(final CircuitNetlist netlist) {
        if (netlist == null || netlist.getMachineBindings().isEmpty()) {
            return false;
        }
        for (final CircuitNetlist.MachineBinding binding : netlist.getMachineBindings()) {
            if (isSupportedMachineType(binding.type())) {
                return true;
            }
        }
        return false;
    }

    private void initializeMachineRuntimes(final CircuitModel model,
                                           final gecko.core.allg.SolverType solverType) {
        machineRuntimes.clear();
        if (circuitNetlist == null || circuitNetlist.getMachineBindings().isEmpty()) {
            return;
        }
        for (final CircuitNetlist.MachineBinding binding : circuitNetlist.getMachineBindings()) {
            final boolean isPmsm = binding.type() == CircuitTypCore.LK_MOTOR_PMSM;
            final boolean isSmSalient = binding.type() == CircuitTypCore.LK_MOTOR_SMSALIENT;
            final boolean isSmRound = binding.type() == CircuitTypCore.LK_MOTOR_SMROUND;
            final boolean isIm = binding.type() == CircuitTypCore.LK_MOTOR_IMA
                    || binding.type() == CircuitTypCore.LK_MOTOR_IMC
                    || binding.type() == CircuitTypCore.LK_MOTOR_IMSAT;
            final boolean isImSat = binding.type() == CircuitTypCore.LK_MOTOR_IMSAT;
            final boolean isDc = binding.type() == CircuitTypCore.LK_MOTOR
                    || binding.type() == CircuitTypCore.LK_MOTOR_PERM;
            final boolean isDcPm = binding.type() == CircuitTypCore.LK_MOTOR_PERM;
            if (!isPmsm && !isSmSalient && !isSmRound && !isIm && !isDc) {
                continue;
            }
            CircuitModel.ComponentData compData = null;
            if (model != null) {
                for (final CircuitModel.ComponentData c : model.getCircuitComponents()) {
                    if ((binding.uid() != 0 && c.getUniqueObjectIdentifier() == binding.uid())
                            || (binding.name() != null && binding.name().equals(c.getName()))) {
                        compData = c;
                        break;
                    }
                }
            }
            final ControlCalculatorBuilder.SignalTap torqueTap = findSignalTap(binding.externalTorqueLabel());
            final ControlCalculatorBuilder.SignalTap lockTap = findSignalTap(binding.externalLockLabel());
            final gecko.core.machine.ElectricalMachineModel machineModel;
            final double[] initCurrents;
            if (isPmsm) {
                final double[] mp = gecko.core.machine.PmsmParameters.extractArray(compData);
                final String lutCsv = gecko.core.machine.PmsmParameters.extractLutCsv(compData);
                if (gecko.core.machine.PmsmParameters.isExternalTorqueOverridingConstantLoad(mp, torqueTap != null)) {
                    final String label = (binding.name() != null && !binding.name().isBlank())
                            ? binding.name() : "PMSM";
                    final double loadT = gecko.core.machine.PmsmParameters.loadTorque(mp);
                    circuitNetlist.addBuildWarning(
                            "EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD: PMSM '" + label
                            + "' has load_type=0 with load_torque=" + loadT
                            + " N*m, which is overridden by wired external torque signal '"
                            + binding.externalTorqueLabel()
                            + "'. Set load_type=2 to use external torque explicitly or remove the torque wire to use load_torque.");
                }
                machineModel = gecko.core.machine.PmsmParameters.createModel(
                        binding.name(), mp, lutCsv, torqueTap != null, solverType);
                final double ia0 = gecko.core.machine.PmsmParameters.ia0(mp);
                final double ib0 = gecko.core.machine.PmsmParameters.ib0(mp);
                initCurrents = new double[]{ia0, ib0, -(ia0 + ib0)};
            } else if (isIm) {
                final double[] mp = gecko.core.machine.InductionMachineParameters.extractArray(compData);
                machineModel = gecko.core.machine.InductionMachineParameters.createModel(
                        binding.name(), mp, isImSat, torqueTap != null, solverType);
                final double ia0 = gecko.core.machine.InductionMachineParameters.ia0(mp);
                final double ib0 = gecko.core.machine.InductionMachineParameters.ib0(mp);
                initCurrents = new double[]{ia0, ib0, -(ia0 + ib0)};
            } else if (isDc) {
                final double[] mp = gecko.core.machine.DcMachineParameters.extractArray(compData);
                machineModel = gecko.core.machine.DcMachineParameters.createModel(
                        binding.name(), mp, isDcPm, torqueTap != null, solverType);
                final double ia0 = gecko.core.machine.DcMachineParameters.ia0(mp);
                final double if0 = gecko.core.machine.DcMachineParameters.if0(mp);
                initCurrents = machineModel.getBranchCount() > 1 ? new double[]{ia0, if0} : new double[]{ia0};
            } else {
                final double[] mp = gecko.core.machine.SynchronousMachineParameters.extractArray(compData);
                machineModel = gecko.core.machine.SynchronousMachineParameters.createModel(
                        binding.name(), mp, isSmRound, torqueTap != null, solverType);
                final double ia0 = gecko.core.machine.SynchronousMachineParameters.ia0(mp);
                final double ib0 = gecko.core.machine.SynchronousMachineParameters.ib0(mp);
                final double if0 = gecko.core.machine.SynchronousMachineParameters.if0(mp);
                initCurrents = new double[]{ia0, ib0, -(ia0 + ib0), if0};
            }
            machineRuntimes.add(new MachineRuntime(binding, machineModel, torqueTap, lockTap));
            final double[] initEmf = machineModel.computeCompanionEmf(initCurrents, 0.0, 0.0);
            final int nBranches = binding.rElemIndices().length;
            for (int k = 0; k < nBranches; k++) {
                final double[] rp = circuitNetlist.getParameter(binding.rElemIndices()[k]);
                if (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE) {
                    rp[ResistorParameters.INDEX_RESISTANCE] = machineModel.getBranchResistance(k);
                }
                final double[] ep = circuitNetlist.getParameter(binding.eElemIndices()[k]);
                if (ep != null && k < initEmf.length
                        && ep.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = initEmf[k];
                }
            }
        }
    }

    private static final class AvgInverterRuntime {
        private final CircuitNetlist.AvgInverterBinding binding;
        private final ControlCalculatorBuilder.SignalTap dutyUTap;
        private final ControlCalculatorBuilder.SignalTap dutyVTap;
        private final ControlCalculatorBuilder.SignalTap dutyWTap;
        private final ControlCalculatorBuilder.SignalTap enableTap;
        private final double[] duties = {0.5, 0.5, 0.5};
        private boolean enabled = true;

        AvgInverterRuntime(final CircuitNetlist.AvgInverterBinding binding,
                           final ControlCalculatorBuilder.SignalTap dutyUTap,
                           final ControlCalculatorBuilder.SignalTap dutyVTap,
                           final ControlCalculatorBuilder.SignalTap dutyWTap,
                           final ControlCalculatorBuilder.SignalTap enableTap) {
            this.binding = binding;
            this.dutyUTap = dutyUTap;
            this.dutyVTap = dutyVTap;
            this.dutyWTap = dutyWTap;
            this.enableTap = enableTap;
        }
    }

    private void initializeAvgInverterRuntimes() {
        avgInverterRuntimes.clear();
        if (circuitNetlist == null || circuitNetlist.getAvgInverterBindings().isEmpty()) {
            return;
        }
        for (final CircuitNetlist.AvgInverterBinding b : circuitNetlist.getAvgInverterBindings()) {
            avgInverterRuntimes.add(new AvgInverterRuntime(
                    b,
                    findSignalTap(b.dutyLabelU()),
                    findSignalTap(b.dutyLabelV()),
                    findSignalTap(b.dutyLabelW()),
                    findSignalTap(b.enableLabel())));
        }
    }

    private boolean applyAvgInverterDuties(final CircuitNetlist netlist, final double[] pVec) {
        boolean resistanceChanged = false;
        for (final AvgInverterRuntime rt : avgInverterRuntimes) {
            rt.duties[0] = clamp01(readTapOrDefault(rt.dutyUTap, 0.5));
            rt.duties[1] = clamp01(readTapOrDefault(rt.dutyVTap, 0.5));
            rt.duties[2] = clamp01(readTapOrDefault(rt.dutyWTap, 0.5));
            rt.enabled = rt.enableTap == null || readTapOrDefault(rt.enableTap, 1.0) > 0.5;
            final double vDc = Math.max(0.0, nodeVoltage(pVec, rt.binding.dcPlusNode())
                    - nodeVoltage(pVec, rt.binding.dcMinusNode()));
            for (int k = 0; k < 3; k++) {
                final double[] ep = netlist.getParameter(rt.binding.eElemIndices()[k]);
                if (ep != null && ep.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] =
                            rt.enabled ? rt.duties[k] * vDc : 0.0;
                }
                final double[] rp = netlist.getParameter(rt.binding.rElemIndices()[k]);
                if (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE) {
                    final double nextR = rt.enabled ? rt.binding.rOn() : 1.0e6;
                    if (rp[ResistorParameters.INDEX_RESISTANCE] != nextR) {
                        rp[ResistorParameters.INDEX_RESISTANCE] = nextR;
                        resistanceChanged = true;
                    }
                }
            }
        }
        return resistanceChanged;
    }

    private boolean updateAvgInverterFeedback(final CircuitNetlist netlist, final double[] pVec) {
        if (pVec == null) {
            return false;
        }
        boolean changed = false;
        for (final AvgInverterRuntime rt : avgInverterRuntimes) {
            final double vDc = Math.max(0.0, nodeVoltage(pVec, rt.binding.dcPlusNode())
                    - nodeVoltage(pVec, rt.binding.dcMinusNode()));
            double iDcTarget = 0.0;
            for (int k = 0; k < 3; k++) {
                final int rIdx = rt.binding.rElemIndices()[k];
                final double[] rp = netlist.getParameter(rIdx);
                final double rVal = (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE && rp[ResistorParameters.INDEX_RESISTANCE] > 0.0)
                        ? rp[ResistorParameters.INDEX_RESISTANCE] : 1e-3;
                final double iPhase = (nodeVoltage(pVec, netlist.getNodeX(rIdx))
                        - nodeVoltage(pVec, netlist.getNodeY(rIdx))) / rVal;

                final double vDead = (rt.enabled && rt.binding.deadTimeSec() > 0.0 && Math.abs(iPhase) > 1e-6)
                        ? Math.signum(iPhase) * vDc * rt.binding.deadTimeSec() * rt.binding.fPwmHz()
                        : 0.0;
                final double eTarget = rt.enabled ? (rt.duties[k] * vDc - vDead) : 0.0;
                final double[] ep = netlist.getParameter(rt.binding.eElemIndices()[k]);
                if (ep != null && ep.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    final double prevE = ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                    if (Math.abs(eTarget - prevE) > 1e-6 + 1e-6 * Math.abs(eTarget)) {
                        ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = eTarget;
                        changed = true;
                    }
                }
                if (rt.enabled && vDc > 1e-9) {
                    // Use the effective phase-source voltage (including dead-time
                    // compensation) so DC-link power equals AC-side power.
                    iDcTarget += (eTarget / vDc) * iPhase;
                }
            }
            final double[] ip = netlist.getParameter(rt.binding.dcCurrentElemIdx());
            if (ip != null && ip.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                final double prevI = ip[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                if (Math.abs(iDcTarget - prevI) > 1e-6 + 1e-6 * Math.abs(iDcTarget)) {
                    ip[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = iDcTarget;
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static double nodeVoltage(final double[] pVec, final int node) {
        return (pVec != null && node > 0 && node < pVec.length) ? pVec[node] : 0.0;
    }

    private static double readTapOrDefault(final ControlCalculatorBuilder.SignalTap tap, final double def) {
        if (tap == null || tap.source() == null || tap.outputIndex() >= tap.source()._outputSignal.length) {
            return def;
        }
        final double v = tap.source()._outputSignal[tap.outputIndex()][0];
        return Double.isFinite(v) ? v : def;
    }

    private static double clamp01(final double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private void updateViewMotorProbes() {
        if (controlCoupling == null || machineRuntimes.isEmpty()) {
            return;
        }
        for (final ControlCalculatorBuilder.ViewMotorProbe vmp : controlCoupling.viewMotorProbes()) {
            for (final MachineRuntime rt : machineRuntimes) {
                if (rt.binding.name() != null && rt.binding.name().equals(vmp.machineName())) {
                    vmp.outputHolder()._outputSignal[0][0] = rt.model.getSignalValue(vmp.signalKey());
                    break;
                }
            }
        }
        for (final ControlCalculatorBuilder.EncoderBinding eb : controlCoupling.encoderBindings()) {
            for (final MachineRuntime rt : machineRuntimes) {
                if (rt.binding.name() != null && rt.binding.name().equals(eb.machineName())) {
                    eb.encoder().setCoupledShaftState(
                            rt.model.getSignalValue("theta_m"),
                            rt.model.getSignalValue("omega_m"));
                    break;
                }
            }
        }
        for (final ControlCalculatorBuilder.MechanicalLoadBinding lb : controlCoupling.mechanicalLoadBindings()) {
            for (final MachineRuntime rt : machineRuntimes) {
                if (rt.binding.name() != null && rt.binding.name().equals(lb.machineName())) {
                    lb.loadCalculator().setCoupledShaftState(
                            rt.model.getSignalValue("omega_m"),
                            rt.model.getSignalValue("theta_m"));
                    break;
                }
            }
        }
    }

    private ControlCalculatorBuilder.SignalTap findSignalTap(final String label) {
        if (label == null || label.isBlank() || controlCoupling == null) {
            return null;
        }
        for (final ControlCalculatorBuilder.SignalTap tap : controlCoupling.signalTaps()) {
            if (label.equals(tap.name())) {
                return tap;
            }
        }
        return null;
    }

    private boolean updateMachineCompanionSources(final CircuitNetlist netlist,
                                                  final double[] pVec,
                                                  final double dt,
                                                  final double time,
                                                  final int errorCounter,
                                                  final boolean clearPriorHistory,
                                                  final boolean currTopologyChanged) {
        if (pVec == null) {
            return false;
        }
        boolean changed = false;
        final boolean resetAa = (errorCounter == 0) || clearPriorHistory;
        for (final MachineRuntime rt : machineRuntimes) {
            if (resetAa) {
                rt.hasAaHistory = false;
            }
            final int nBranches = rt.binding.rElemIndices().length;
            final double[] currents = rt.currentsBuf;
            for (int k = 0; k < nBranches; k++) {
                final int rIdx = rt.binding.rElemIndices()[k];
                final double[] rp = netlist.getParameter(rIdx);
                final double rs = (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE && rp[ResistorParameters.INDEX_RESISTANCE] > 0.0)
                        ? rp[ResistorParameters.INDEX_RESISTANCE] : 1e-3;
                final int nx = netlist.getNodeX(rIdx);
                final int ny = netlist.getNodeY(rIdx);
                final double vx = (nx > 0 && nx < pVec.length) ? pVec[nx] : 0.0;
                final double vy = (ny > 0 && ny < pVec.length) ? pVec[ny] : 0.0;
                currents[k] = (vx - vy) / rs;
            }
            final double[] emf = rt.model.computeCompanionEmf(currents, dt, time);
            boolean rtChanged = false;
            for (int k = 0; k < nBranches; k++) {
                final int eIdx = rt.binding.eElemIndices()[k];
                final double[] ep = netlist.getParameter(eIdx);
                if (ep == null || k >= emf.length
                        || ep.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    continue;
                }
                final double prev = ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                final double target = emf[k];
                final double tol = 1e-6 + 1e-6 * Math.abs(target);
                if (Math.abs(target - prev) > tol) {
                    rtChanged = true;
                    break;
                }
            }
            if (!rtChanged) {
                rt.hasAaHistory = false;
                continue;
            }
            changed = true;
            /*
             * Anderson Acceleration with window m = 1 (AA(1)) for fixed point e = g(e):
             *   r_k = g(e_k) - e_k,   dr = r_k - r_{k-1}
             *   gamma = (dr . r_k) / (dr . dr)   (minimizes ||r_k - gamma * dr||_2)
             *   e_{k+1} = g(e_k) - gamma * (g(e_k) - g(e_{k-1}))
             *
             * Safeguards:
             *   - den > 1e-24 avoids division by near-zero when consecutive residuals stagnate.
             *   - |gamma| <= 8.0 bounds extrapolation gain to prevent overshoot on stiff modes.
             *   - errorCounter > 15 falls back to damped Picard (0.5 relaxation) when strong
             *     nonlinear saturation prevents AA(1) from converging quickly.
             *
             * When currTopologyChanged is true, pVec was solved under the pre-flip topology, so
             * history is cleared and NOT re-seeded until the next iteration's post-flip solve.
             */
            if (errorCounter > 15) {
                rt.hasAaHistory = false;
                for (int k = 0; k < nBranches; k++) {
                    final int eIdx = rt.binding.eElemIndices()[k];
                    final double[] ep = netlist.getParameter(eIdx);
                    if (ep == null || k >= emf.length
                            || ep.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                        continue;
                    }
                    final double prev = ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                    ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] =
                            prev + 0.5 * (emf[k] - prev);
                }
                continue;
            }

            double gamma = 0.0;
            boolean useAa = false;
            if (rt.hasAaHistory) {
                double num = 0.0;
                double den = 0.0;
                for (int k = 0; k < nBranches; k++) {
                    final int eIdx = rt.binding.eElemIndices()[k];
                    final double[] ep = netlist.getParameter(eIdx);
                    if (ep == null || k >= emf.length
                            || ep.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                        continue;
                    }
                    final double res = emf[k] - ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                    final double dr = res - rt.prevResidual[k];
                    num += dr * res;
                    den += dr * dr;
                }
                if (den > 1e-24) {
                    final double g = num / den;
                    if (Double.isFinite(g) && Math.abs(g) <= 8.0) {
                        gamma = g;
                        useAa = true;
                    }
                }
            }
            for (int k = 0; k < nBranches; k++) {
                final int eIdx = rt.binding.eElemIndices()[k];
                final double[] ep = netlist.getParameter(eIdx);
                if (ep == null || k >= emf.length
                        || ep.length <= gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    continue;
                }
                final double prev = ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC];
                final double target = emf[k];
                final double res = target - prev;
                final double next = useAa
                        ? target - gamma * (target - rt.prevEmfTarget[k])
                        : target;
                rt.prevEmfTarget[k] = target;
                rt.prevResidual[k] = res;
                ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = next;
            }
            rt.hasAaHistory = !currTopologyChanged;
        }
        return changed;
    }

    private boolean stepMachineRuntimes(final double dt, final double time, final double deadband) {
        boolean resistanceChanged = false;
        final double[] pVec = matrixSolver.getP();
        for (final MachineRuntime rt : machineRuntimes) {
            final int nBranches = rt.binding.rElemIndices().length;
            final double[] currents = rt.currentsBuf;
            final double[] voltages = rt.voltagesBuf;
            for (int k = 0; k < nBranches; k++) {
                final int rIdx = rt.binding.rElemIndices()[k];
                final double[] rp = circuitNetlist.getParameter(rIdx);
                final double rs = (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE && rp[ResistorParameters.INDEX_RESISTANCE] > 0.0)
                        ? rp[ResistorParameters.INDEX_RESISTANCE] : 1e-3;
                final int rx = circuitNetlist.getNodeX(rIdx);
                final int ry = circuitNetlist.getNodeY(rIdx);
                final double vrx = (rx > 0 && rx < pVec.length) ? pVec[rx] : 0.0;
                final double vry = (ry > 0 && ry < pVec.length) ? pVec[ry] : 0.0;
                currents[k] = (vrx - vry) / rs;

                final int sn = rt.binding.phaseNodeStart()[k];
                final int en = rt.binding.phaseNodeEnd()[k];
                final double vs = (sn > 0 && sn < pVec.length) ? pVec[sn] : 0.0;
                final double ve = (en > 0 && en < pVec.length) ? pVec[en] : 0.0;
                voltages[k] = vs - ve;
            }
            final double extTorque = (rt.externalTorqueTap != null
                    && rt.externalTorqueTap.outputIndex() < rt.externalTorqueTap.source()._outputSignal.length)
                    ? rt.externalTorqueTap.source()._outputSignal[rt.externalTorqueTap.outputIndex()][0] : 0.0;
            final double extLock = (rt.externalLockTap != null
                    && rt.externalLockTap.outputIndex() < rt.externalLockTap.source()._outputSignal.length)
                    ? rt.externalLockTap.source()._outputSignal[rt.externalLockTap.outputIndex()][0] : 0.0;

            rt.model.commitStep(currents, voltages, dt, time, extTorque, extLock);

            // Seed next-step back-EMF (+ predicted inductive residual) onto companion sources and sync R(T)
            final double[] nextEmf = rt.model.predictNextCompanionEmf(currents, dt, time + dt);
            for (int k = 0; k < nBranches; k++) {
                final double[] ep = circuitNetlist.getParameter(rt.binding.eElemIndices()[k]);
                if (ep != null && k < nextEmf.length
                        && ep.length > gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC) {
                    ep[gecko.core.circuit.parameters.SourceParameters.INDEX_VALUE_DC] = nextEmf[k];
                }
                final double[] rp = circuitNetlist.getParameter(rt.binding.rElemIndices()[k]);
                if (rp != null && rp.length > ResistorParameters.INDEX_RESISTANCE) {
                    double nextR = rt.model.getBranchResistance(k);
                    if (exceedsDeadband(rp[ResistorParameters.INDEX_RESISTANCE], nextR, deadband)) {
                        rp[ResistorParameters.INDEX_RESISTANCE] = nextR;
                        resistanceChanged = true;
                    }
                }
            }
        }
        return resistanceChanged;
    }

    /**
     * Runtime binding of one configured thermal coupling: the thermal network
     * solver, the coupled netlist element, its loss engine device and the
     * temperature feedback model.
     */
    private static final class ThermalCouplingRuntime {
        private final ThermalNetworkSolver solver;
        private final String deviceName;
        private final ThermalCoupling.FeedbackKind kind;
        private final int elementIndex;
        private final int lossDeviceIndex;
        private final TemperatureDependentResistor resistorFeedback;
        private final TemperatureDependentDiode diodeFeedback;

        /**
         * Creates a resolved thermal coupling binding.
         *
         * @param solver thermal network solver of the coupling
         * @param deviceName coupled electrical component name
         * @param kind feedback law of the coupling
         * @param elementIndex netlist element index of the coupled device
         * @param lossDeviceIndex loss engine device index, or -1 when the
         *        device has no semiconductor loss model (resistors)
         * @param resistorFeedback resistance feedback model, or null for diodes
         * @param diodeFeedback forward-voltage feedback model, or null for resistors
         */
        ThermalCouplingRuntime(final ThermalNetworkSolver solver, final String deviceName,
                               final ThermalCoupling.FeedbackKind kind, final int elementIndex,
                               final int lossDeviceIndex,
                               final TemperatureDependentResistor resistorFeedback,
                               final TemperatureDependentDiode diodeFeedback) {
            this.solver = solver;
            this.deviceName = deviceName;
            this.kind = kind;
            this.elementIndex = elementIndex;
            this.lossDeviceIndex = lossDeviceIndex;
            this.resistorFeedback = resistorFeedback;
            this.diodeFeedback = diodeFeedback;
        }
    }


    /**
     * Initializes the magnetic co-simulation networks: binds every winding to
     * the electrical component carrying its name (an {@code LK_L} inductor) and
     * requires unique winding names across networks so the logging channels are
     * unambiguous.
     *
     * @param config simulation configuration
     * @param circuitModel parsed circuit model (winding name resolution)
     *
     * @throws IllegalArgumentException if a winding has no electrical
     *         component, the component is not an {@code LK_L} inductor, or a
     *         winding name is duplicated across networks
     */
    private void initializeMagneticDomain(final SimulationConfig config,
                                          final CircuitModel circuitModel) {
        magneticRuntimes.clear();
        peakFlux = 0.0;
        if (!config.isMagneticDomainEnabled() || circuitNetlist == null
                || circuitNetlist.getElementCount() == 0 || circuitModel == null) {
            return;
        }

        final Map<String, Long> uidsByComponentName = new HashMap<>();
        for (final CircuitModel.ComponentData component : circuitModel.getCircuitComponents()) {
            uidsByComponentName.put(component.getName(), component.getUniqueObjectIdentifier());
        }

        final Map<String, MagneticRuntime> windingOwner = new HashMap<>();
        for (final MagneticNetworkSolver network : config.getMagneticNetworks()) {
            final MagneticRuntime runtime = new MagneticRuntime(network);
            for (final String windingName : network.getWindingNames()) {
                final Long uid = uidsByComponentName.get(windingName);
                int elementIndex = uid != null && uid != 0 ? circuitNetlist.indexOfUid(uid) : -1;
                if (elementIndex < 0) {
                    elementIndex = circuitNetlist.indexOfElementName(windingName);
                }
                if (elementIndex < 0) {
                    throw new IllegalArgumentException("Magnetic winding '" + windingName
                            + "' has no electrical component");
                }
                if (circuitNetlist.getType(elementIndex) != CircuitTypCore.LK_L
                        && circuitNetlist.getType(elementIndex) != CircuitTypCore.REL_INDUCTOR) {
                    throw new IllegalArgumentException("Magnetic winding '" + windingName
                            + "' must bind to an LK_L inductor, got "
                            + circuitNetlist.getType(elementIndex));
                }
                runtime.windingBindings.put(windingName, new int[]{elementIndex});
                final MagneticRuntime previous = windingOwner.put(windingName, runtime);
                if (previous != null) {
                    throw new IllegalArgumentException("Winding name '" + windingName
                            + "' is used by multiple magnetic networks");
                }
            }
            magneticRuntimes.add(runtime);
        }
    }

    /**
     * Runs one closed magnetic coupling cycle for an accepted time step: picks
     * the electrical winding currents from the solved inductor branches, steps
     * the reluctance networks (converging saturable cores) and updates the
     * coupled electrical inductors with the differential inductance
     * {@code L_diff = N * dPhi/di} of the solved operating point. Along the
     * saturation curve {@code N * dPhi/dt = L_diff * di/dt}, so the induced
     * EMF acts on the electrical domain through the inductor companion model -
     * an implicit, stable coupling.
     *
     * @param dt accepted time step width in seconds
     */
    private boolean stepMagneticDomain(final double dt, final double deadband) {
        boolean matrixChanged = false;
        for (final MagneticRuntime runtime : magneticRuntimes) {
            for (final Map.Entry<String, int[]> binding : runtime.windingBindings.entrySet()) {
                final double windingCurrent = circuitNetlist.getParameter(binding.getValue()[0])
                        [InductorParameters.INDEX_INITIAL_CURRENT];
                runtime.solver.setWindingCurrent(binding.getKey(), windingCurrent);
            }
        }
        for (final MagneticRuntime runtime : magneticRuntimes) {
            runtime.solver.step(dt, currentTime);
        }
        for (final MagneticRuntime runtime : magneticRuntimes) {
            for (final Map.Entry<String, int[]> binding : runtime.windingBindings.entrySet()) {
                final double rawLDiff =
                        runtime.solver.getWindingDifferentialInductance(binding.getKey());
                final double lSelf = runtime.mutualBindings.isEmpty()
                        ? rawLDiff
                        : rawLDiff * (1.0 + SHARED_CORE_LEAKAGE_FRACTION);
                final double[] wp = circuitNetlist.getParameter(binding.getValue()[0]);
                if (exceedsDeadband(wp[InductorParameters.INDEX_INDUCTANCE], lSelf, deadband)) {
                    wp[InductorParameters.INDEX_INDUCTANCE] = lSelf;
                    matrixChanged = true;
                }
                peakFlux = Math.max(peakFlux,
                        Math.abs(runtime.solver.getWindingFlux(binding.getKey())));
            }
            for (final MutualBinding mb : runtime.mutualBindings) {
                final double lDiffI = runtime.solver.getWindingDifferentialInductance(mb.windingA);
                final double pDiff = (mb.turnsA > 0) ? lDiffI / (mb.turnsA * (double) mb.turnsA) : 0.0;
                final double nextM = mb.turnsA * (double) mb.turnsB * pDiff;
                if (exceedsDeadband(mb.coupling.getMutualInductance(), nextM, deadband)) {
                    mb.coupling.setMutualInductance(nextM);
                    matrixChanged = true;
                }
            }
        }
        return matrixChanged;
    }

    /** Small leakage fraction so shared-core inductance matrix remains strictly positive definite. */
    private static final double SHARED_CORE_LEAKAGE_FRACTION = 1e-3;

    private record MutualBinding(
            String windingA,
            String windingB,
            int turnsA,
            int turnsB,
            gecko.core.circuit.netlist.MutualCouplingRegistry.Coupling coupling) {
    }

    /**
     * Runtime binding of one magnetic network: the solver plus the electrical
     * inductor element of each winding ({@code name -> elementIndex}).
     */
    private static final class MagneticRuntime {
        private final MagneticNetworkSolver solver;
        private final Map<String, int[]> windingBindings = new HashMap<>();
        private final List<MutualBinding> mutualBindings = new ArrayList<>();

        MagneticRuntime(final MagneticNetworkSolver solver) {
            this.solver = solver;
        }
    }

    /**
     * Reclassifies NativeC parameter overrides that were stored on the model but
     * rejected by the library at run time (unknown name, missing setter, or load
     * failure) as unmatched, so metadata reflects what was actually applied.
     */
    private void reconcileOverrideResultWithRuntimeRejections() {
        if (lastOverrideResult == null || controlCoupling == null) {
            return;
        }
        java.util.List<String> rejected = controlCoupling.rejectedOverridePaths();
        if (rejected.isEmpty()) {
            return;
        }
        java.util.Set<String> rejectedSet = new java.util.LinkedHashSet<>(rejected);
        java.util.List<String> applied = new ArrayList<>();
        for (String path : lastOverrideResult.appliedPaths()) {
            if (!rejectedSet.contains(path)) {
                applied.add(path);
            }
        }
        java.util.List<String> unmatched = new ArrayList<>(lastOverrideResult.unmatchedPaths());
        for (String path : rejected) {
            if (!unmatched.contains(path)) {
                unmatched.add(path);
            }
        }
        lastOverrideResult = new ParameterOverrideApplicator.OverrideResult(
                applied.size(), unmatched.size(), List.copyOf(applied), List.copyOf(unmatched));
    }

    /**
     * Non-fatal issues from netlist build and matrix stamping: unknown type
     * numbers, transformers without a model, element types with no stamper.
     */
    private java.util.List<String> collectEngineWarnings() {
        java.util.Set<String> warnings = new java.util.LinkedHashSet<>();
        if (lastOverrideResult != null) {
            for (String path : lastOverrideResult.unmatchedPaths()) {
                warnings.add("Unmatched parameter override ignored: '" + path + "'");
            }
        }
        if (circuitNetlist != null) {
            warnings.addAll(circuitNetlist.getBuildWarnings());
        }
        if (matrixSolver != null) {
            warnings.addAll(matrixSolver.getSkippedElementWarnings());
        }
        if (controlCoupling != null) {
            warnings.addAll(controlCoupling.warnings());
            for (AbstractControlCalculatable calculator : controlCoupling.calculators()) {
                if (calculator instanceof ScriptBlockCalculator script && script.hasWarnedDivideByZero()) {
                    String name = script.getBlockName();
                    String label = (name != null && !name.isBlank()) ? "'" + name + "'" : "unnamed";
                    warnings.add("SCRIPT_DIVIDE_BY_ZERO: Script block " + label
                            + " evaluated a division or modulo by zero (result forced to 0).");
                }
            }
        }
        return new ArrayList<>(warnings);
    }

    /**
     * Blocks while the simulation is paused. An interrupt while parked
     * is treated as a cancellation request (e.g. executor shutdown).
     * Paused wall time is accumulated and excluded from the run budget.
     */
    private void awaitResumeOrCancel() {
        long enteredPauseAt = 0;
        while (state.get() == EngineState.PAUSED && !cancelRequested.get() && !timeoutRequested.get()) {
            if (enteredPauseAt == 0) {
                enteredPauseAt = System.currentTimeMillis();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelRequested.set(true);
            }
        }
        if (enteredPauseAt != 0) {
            pausedWallTimeMs.addAndGet(System.currentTimeMillis() - enteredPauseAt);
        }
    }

    /**
     * Wall-clock time in milliseconds this run has spent paused at time-step
     * boundaries. Budget checks add it to the deadline so interactive pauses
     * (pause button) do not consume the run's time budget.
     *
     * @return accumulated paused wall time in milliseconds
     */
    public long getPausedWallTimeMs() {
        return pausedWallTimeMs.get();
    }

    /**
     * Requests cancellation of the running simulation.
     * The simulation will stop at the next opportunity.
     */
    public void cancel() {
        EngineState current = state.get();
        if (current == EngineState.RUNNING || current == EngineState.PAUSED) {
            cancelRequested.set(true);
        }
    }

    /**
     * Requests a soft pause due to wall-clock timeout. Unlike {@link #cancel()},
     * the live session state is preserved so the run can be resumed or continued.
     */
    public void requestTimeoutStop() {
        EngineState current = state.get();
        if (current == EngineState.RUNNING || current == EngineState.PAUSED) {
            timeoutRequested.set(true);
            state.compareAndSet(EngineState.PAUSED, EngineState.RUNNING);
        }
    }

    /**
     * True when cancellation has been requested but not yet observed by the
     * simulation loop. Debug hooks blocking the simulation thread poll this
     * so a cancelled run is released from a breakpoint instead of parking.
     *
     * @return true when {@link #cancel()} was requested
     */
    public boolean isCancelRequested() {
        return cancelRequested.get() || timeoutRequested.get();
    }

    /**
     * Attaches a script debug hook that is forwarded to every script block
     * built for the next simulation run.
     *
     * @param hook the debug hook, or null to run without script debugging
     */
    public void setScriptDebugHook(ScriptDebugHook hook) {
        this.scriptDebugHook = hook;
        if (controlCoupling != null) {
            attachScriptDebugHook();
        }
    }

    /**
     * Captures the current state of every script block of the most recent
     * run (watch view for debug endpoints).
     *
     * @return one snapshot per script block; empty when no run was started
     */
    public List<ScriptDebugSnapshot> getScriptBlockSnapshots() {
        List<ScriptDebugSnapshot> snapshots = new ArrayList<>();
        if (controlCoupling == null) {
            return snapshots;
        }
        for (AbstractControlCalculatable calculator : controlCoupling.calculators()) {
            if (calculator instanceof ScriptBlockCalculator script) {
                snapshots.add(script.snapshot());
            }
        }
        return snapshots;
    }

    /**
     * Forwards the debug hook to all script block calculators of the current
     * control coupling. Called once after the calculators are built.
     */
    private void attachScriptDebugHook() {
        if (controlCoupling == null) {
            return;
        }
        for (AbstractControlCalculatable calculator : controlCoupling.calculators()) {
            if (calculator instanceof ScriptBlockCalculator script) {
                script.setDebugHook(scriptDebugHook);
            }
        }
    }

    /**
     * Gets the current engine state.
     *
     * @return current state
     */
    public EngineState getState() {
        return state.get();
    }

    /**
     * Gets the current simulation time.
     *
     * @return current time in seconds
     */
    public double getCurrentTime() {
        return currentTime;
    }

    /**
     * Gets the end time of the simulation.
     *
     * @return end time in seconds
     */
    public double getEndTime() {
        return endTime;
    }

    /**
     * Gets the current simulation progress as a percentage.
     *
     * @return progress from 0.0 to 1.0
     */
    public double getProgress() {
        if (endTime <= 0) {
            return 0;
        }
        return Math.min(1.0, currentTime / endTime);
    }

    /**
     * Gets the current time step number.
     *
     * @return current step
     */
    public int getCurrentStep() {
        return clampStep(currentStep);
    }

    /**
     * Gets the current time step number without 32-bit clamping.
     *
     * @return current step count
     */
    public long getCurrentStepLong() {
        return currentStep;
    }

    /**
     * Sets a progress listener for simulation progress updates.
     *
     * @param listener the progress listener, or null to remove
     */
    public void setProgressListener(SimulationProgressListener listener) {
        this.progressListener = listener;
    }

    /**
     * Pauses the running simulation.
     * The simulation will pause at the next time step.
     * Has no effect if the simulation is not running.
     *
     * @return true if pause was requested, false if simulation is not running
     */
    public boolean pause() {
        return state.compareAndSet(EngineState.RUNNING, EngineState.PAUSED);
    }

    /**
     * Resumes a paused simulation.
     * Has no effect if the simulation is not paused.
     *
     * @return true if resume was successful, false if simulation was not paused
     */
    public boolean resume() {
        return state.compareAndSet(EngineState.PAUSED, EngineState.RUNNING);
    }

    /**
     * Checks if the simulation is currently paused.
     *
     * @return true if paused, false otherwise
     */
    public boolean isPaused() {
        return state.get() == EngineState.PAUSED;
    }

    /**
     * Gets detailed progress information including time, steps, and ETA.
     * Useful for real-time monitoring and progress bars.
     *
     * @return detailed progress information, or null if no simulation is running
     */
    public SimulationProgress getDetailedProgress() {
        EngineState currentState = state.get();
        if (currentState == EngineState.IDLE) {
            return null;
        }

        double overallProgress = getProgress();

        double preCalcProgress = 0.0;
        double mainSimProgress = overallProgress;

        // Estimate remaining time based on current progress
        Long estimatedRemainingMs = null;
        if (overallProgress > 0.01) { // Only estimate after 1% to avoid division by zero
            long elapsedMs = System.currentTimeMillis() - simulationStartTime;
            long totalEstimatedMs = (long) (elapsedMs / overallProgress);
            estimatedRemainingMs = totalEstimatedMs - elapsedMs;
        }

        // Calculate expected total steps
        int clampedStep = clampStep(currentStep);
        double rawTotalSteps = endTime / (currentTime / Math.max(1L, currentStep));
        int totalSteps = Double.isFinite(rawTotalSteps) && rawTotalSteps > 0.0
                ? clampStep((long) Math.ceil(rawTotalSteps))
                : clampStep((long) clampedStep + 1000L);

        return new SimulationProgress(
            overallProgress,
            preCalcProgress,
            mainSimProgress,
            clampedStep,
            totalSteps,
            currentTime,
            endTime,
            estimatedRemainingMs,
            currentState
        );
    }

    /**
     * Listener interface for simulation progress updates.
     */
    @FunctionalInterface
    public interface SimulationProgressListener {
        /**
         * Called periodically during simulation with progress information.
         *
         * @param currentTime current simulation time in seconds
         * @param endTime total simulation time in seconds
         * @param currentStep current time step number
         */
        void onProgress(double currentTime, double endTime, int currentStep);
    }



    /**
     * Computes a free embedded local truncation error estimate for TR-BDF2
     * directly from its two stage solutions (Bank et al., 1985):
     * {@code (y_{n+1} - y_{n+gamma}) / (1 - gamma) - (y_{n+gamma} - y_n) / gamma}
     * {@code = (h^2 / 2) * y''(t_n) + O(h^3)}.
     *
     * <p>Requires zero shadow-solver assembly, refactorization, or heap allocation.
     * After Stage 2 completes (before history shift), {@code p} holds {@code y_{n+1}},
     * {@code pALT} holds {@code y_{n+gamma}}, and {@code pALTALT} holds {@code y_n}.</p>
     */
    private static double estimateTrBdf2EmbeddedLte(final MatrixSolver trBdf2Solver) {
        final double[] yNext = trBdf2Solver.getP();
        final double[] yStage1 = trBdf2Solver.getPALT();
        final double[] yPrev = trBdf2Solver.getPALTALT();
        final double invGamma = 1.0 / MatrixSolver.TRBDF2_GAMMA;
        final double invOneMinusGamma = 1.0 / MatrixSolver.TRBDF2_ONE_MINUS_GAMMA;
        double maxError = 0.0;
        for (int i = 0; i < yNext.length; i++) {
            final double secDiff = (yNext[i] - yStage1[i]) * invOneMinusGamma
                    - (yStage1[i] - yPrev[i]) * invGamma;
            final double scale = Math.max(Math.abs(yNext[i]), LTE_ABSOLUTE_FLOOR);
            maxError = Math.max(maxError, Math.abs(secDiff) / scale);
        }
        return maxError;
    }

    /**
     * Preallocates a reusable element-parameter snapshot buffer matching the
     * netlist's parameter array lengths.
     */
    private static double[][] allocateElementParameterBuffer(final INetList netlist) {
        final int count = netlist.getElementCount();
        final double[][] buffer = new double[count][];
        for (int i = 0; i < count; i++) {
            buffer[i] = new double[netlist.getParameter(i).length];
        }
        return buffer;
    }

    /**
     * Copies every element's parameter array (companion currents, switch states)
     * into {@code target} in place without heap allocations.
     */
    private static void copyElementParameters(final INetList netlist,
                                              final double[][] target) {
        for (int i = 0; i < target.length; i++) {
            final double[] src = netlist.getParameter(i);
            System.arraycopy(src, 0, target[i], 0, target[i].length);
        }
    }

    /**
     * Restores a snapshot taken by {@link #copyElementParameters(INetList, double[][])}.
     */
    private static void restoreElementParameters(final INetList netlist,
                                                 final double[][] snapshot) {
        for (int i = 0; i < snapshot.length; i++) {
            System.arraycopy(snapshot[i], 0, netlist.getParameter(i), 0, snapshot[i].length);
        }
    }

    /**
     * Estimates the local truncation error of the attempted step by
     * re-solving the same step on a shadow solver of the complementary
     * integration method. The shadow sees the step-start companion state
     * (from the snapshot) combined with the switch states converged by the
     * attempt; the primary's post-attempt state is put back afterwards.
     *
     * @param attemptDt the attempted step width
     * @param time the current simulation time
     * @param preAttemptParameters element state snapshot from the step start
     * @param postAttemptParameters reusable buffer for post-attempt element state
     * @param shadowPotentials reusable buffer for shadow node potentials
     * @return relative mixed error norm over all node potentials and z-currents
     */
    private double estimateLocalTruncationError(final MnaSolver shadowSolver,
                                                final double attemptDt, final double time,
                                                final double[][] preAttemptParameters,
                                                final double[][] postAttemptParameters,
                                                final double[] shadowPotentials) {
        // Seed the shadow with the primary's un-shifted history vectors
        System.arraycopy(matrixSolver.getPALT(), 0, shadowSolver.getPALT(), 0, matrixSolver.getMatrixSize());
        System.arraycopy(matrixSolver.getPALTALT(), 0, shadowSolver.getPALTALT(), 0, matrixSolver.getMatrixSize());
        System.arraycopy(matrixSolver.getPALTALTALT(), 0, shadowSolver.getPALTALTALT(), 0, matrixSolver.getMatrixSize());
        System.arraycopy(matrixSolver.getIALT(), 0, shadowSolver.getIALT(), 0, matrixSolver.getIALT().length);
        System.arraycopy(matrixSolver.getIALTALT(), 0, shadowSolver.getIALTALT(), 0, matrixSolver.getIALT().length);
        System.arraycopy(matrixSolver.getIALTALTALT(), 0, shadowSolver.getIALTALTALT(), 0, matrixSolver.getIALT().length);

        // Shadow state: step-start companion values + converged switch states
        copyElementParameters(circuitNetlist, postAttemptParameters);
        restoreElementParameters(circuitNetlist, preAttemptParameters);
        for (int i = 0; i < postAttemptParameters.length; i++) {
            circuitNetlist.getParameter(i)[DiodeParameters.INDEX_CURRENT_RESISTANCE]
                    = postAttemptParameters[i][DiodeParameters.INDEX_CURRENT_RESISTANCE];
        }
        shadowSolver.buildMatrixA(circuitNetlist, attemptDt, time, false);
        shadowSolver.buildVectorB(circuitNetlist, attemptDt, time, false);
        shadowSolver.solve();
        System.arraycopy(shadowSolver.getP(), 0, shadowPotentials, 0, shadowPotentials.length);
        restoreElementParameters(circuitNetlist, postAttemptParameters);

        // Relative mixed norm: per-entry error over max(|primary|, floor)
        final double[] primaryPotentials = matrixSolver.getP();
        double maxError = 0.0;
        for (int i = 0; i < primaryPotentials.length; i++) {
            final double scale = Math.max(Math.abs(primaryPotentials[i]), LTE_ABSOLUTE_FLOOR);
            maxError = Math.max(maxError,
                    Math.abs(primaryPotentials[i] - shadowPotentials[i]) / scale);
        }
        return maxError;
    }

    private static long calculateExpectedSteps(double dt, double duration) {
        double rawSteps = Math.ceil(duration / dt);
        if (!Double.isFinite(rawSteps) || rawSteps > SimulationLimits.MAX_STEP_ARITHMETIC) {
            throw new IllegalArgumentException("Simulation step count is too large");
        }
        return Math.max(1L, (long) rawSteps);
    }

    private static void validateSimulationSettings(double dt, double duration) {
        if (!Double.isFinite(dt) || dt <= 0) {
            throw new IllegalArgumentException("Step width must be a finite value > 0");
        }
        if (!Double.isFinite(duration) || duration <= 0) {
            throw new IllegalArgumentException("Simulation duration must be a finite value > 0");
        }
    }

    private static CircuitModel parseCircuitModel(SimulationConfig config) {
        if (config.getCircuitModel() != null) {
            return config.getCircuitModel();
        }

        String circuitPath = config.getCircuitFilePath();
        if (circuitPath == null || circuitPath.isBlank()) {
            return null;
        }

        CircuitFileParser parser = new CircuitFileParser();
        try {
            return parser.parse(circuitPath);
        } catch (IOException | CircuitFileParser.CircuitParseException ex) {
            throw new IllegalArgumentException("Unable to parse circuit file '" + circuitPath + "': " + ex.getMessage(), ex);
        }
    }

    private static String[] resolveSignalNames(SimulationConfig config, CircuitModel circuitModel,
                                              CircuitNetlist circuitNetlist,
                                              ControlCalculatorBuilder.ControlCoupling controlCoupling) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();

        // 1. Explicit request signals (from frontend or API caller)
        if (config.getSignals() != null && !config.getSignals().isEmpty()) {
            for (String s : config.getSignals()) {
                if (isValidSignalName(s) && !s.trim().equals("*")) {
                    names.add(s.trim());
                }
            }
        }

        // 1b. Wildcard expansion: '*' requests automatic recording of all component currents/voltages and nets
        if (config.getSignals() != null && config.getSignals().contains("*")) {
            if (circuitModel != null) {
                for (CircuitModel.ComponentData comp : circuitModel.getCircuitComponents()) {
                    if (comp.getName() != null && !comp.getName().isBlank()
                            && VirtualSignal.resolveElementIndex(circuitModel, circuitNetlist, comp.getName().trim()) >= 0) {
                        names.add("I(" + comp.getName().trim() + ")");
                        names.add("V(" + comp.getName().trim() + ")");
                    }
                }
            }
            if (circuitNetlist != null && circuitNetlist.getLabelResolver() != null) {
                for (String label : circuitNetlist.getLabelResolver().getAllLabels()) {
                    if (isValidSignalName(label)) {
                        names.add("V(" + label.trim() + ")");
                    }
                }
            }
        }

        // 2. All Scope channels from all Scope blocks in the circuit model
        if (circuitModel != null) {
            for (CircuitModel.ComponentData comp : circuitModel.getControlComponents()) {
                if (comp.getType() == 5 || comp.getType() == 1003
                        || (comp.getName() != null && (comp.getName().startsWith("SCOPE") || comp.getName().startsWith("OSZI")))) {
                    String[] inLabels = comp.getTerminalXLabels();
                    if (inLabels != null) {
                        for (String l : inLabels) {
                            if (isValidSignalName(l)) {
                                names.add(l.trim());
                            }
                        }
                    }
                }
            }
        }

        // 3. Measurement probes (Voltmeters, Ammeters) and signal taps
        if (controlCoupling != null) {
            for (ControlCalculatorBuilder.Probe probe : controlCoupling.probes()) {
                if (isValidSignalName(probe.name())) {
                    names.add(probe.name().trim());
                }
            }
            for (ControlCalculatorBuilder.SignalTap tap : controlCoupling.signalTaps()) {
                if (isValidSignalName(tap.name())) {
                    names.add(tap.name().trim());
                }
            }
        }

        // 4. Stored data container signals from original file
        if (circuitModel != null && circuitModel.getDataContainerSignals() != null) {
            for (String s : circuitModel.getDataContainerSignals()) {
                if (isValidSignalName(s)) {
                    names.add(s.trim());
                }
            }
        }

        // 4b. Graph register signals
        if (circuitModel != null && circuitModel.getGraphRegisters() != null) {
            for (gecko.core.io.GraphRegisterData reg : circuitModel.getGraphRegisters()) {
                if (reg.signals() != null) {
                    for (String s : reg.signals()) {
                        if (isValidSignalName(s)) {
                            names.add(s.trim());
                        }
                    }
                }
            }
        }

        // 5. Net labels from netlist
        if (circuitNetlist != null && circuitNetlist.getLabelResolver() != null) {
            for (String label : circuitNetlist.getLabelResolver().getAllLabels()) {
                if (isValidSignalName(label)) {
                    names.add(label.trim());
                }
            }
        }

        if (!names.isEmpty()) {
            return names.toArray(new String[0]);
        }
        return new String[] {"V_out", "I_in", "P_loss"};
    }

    private static boolean isValidSignalName(String s) {
        if (s == null) return false;
        String trimmed = s.trim();
        return !trimmed.isEmpty()
                && !trimmed.equals("[]")
                && !trimmed.equals("NIX")
                && !trimmed.equalsIgnoreCase("NIX_NIX_NIX")
                && !trimmed.equals("0")
                && !trimmed.equalsIgnoreCase("GND");
    }
}
