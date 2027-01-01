---
title: Simulation Engine API
---

# Simulation Engine API

Package: `gecko.core.simulation`

The simulation engine provides headless circuit simulation without any GUI dependencies.

## HeadlessSimulationEngine

Headless simulation engine for running GeckoCIRCUITS simulations without GUI. Suitable for REST APIs, CLI tools, batch processing, and cloud deployment.

```java
HeadlessSimulationEngine engine = new HeadlessSimulationEngine();
SimulationConfig config = SimulationConfig.builder()
    .circuitFile("path/to/circuit.ipes")
    .stepWidth(1e-6)
    .simulationDuration(20e-3)
    .build();

SimulationResult result = engine.runSimulation(config);
if (result.isSuccess()) {
    double[] times = result.getTimeArray();
    float[] voltages = result.getSignalData(0);
}
```

### Methods

| Method | Returns | Description |
|--------|---------|-------------|
| `runSimulation(SimulationConfig)` | `SimulationResult` | Runs a simulation (blocking) |
| `cancel()` | `void` | Requests cancellation of running simulation |
| `getState()` | `EngineState` | Gets current engine state |
| `getCurrentTime()` | `double` | Current simulation time (seconds) |
| `getEndTime()` | `double` | End time of simulation (seconds) |
| `getProgress()` | `double` | Progress from 0.0 to 1.0 |
| `getCurrentStep()` | `int` | Current time step number |
| `setProgressListener(listener)` | `void` | Sets progress callback |

### EngineState Enum

| Value | Description |
|-------|-------------|
| `IDLE` | Engine is idle and ready to run |
| `RUNNING` | Simulation is in progress |
| `PAUSED` | Simulation is paused |
| `CANCELLED` | Simulation has been cancelled |

### SimulationProgressListener

Functional interface for progress callbacks:

```java
engine.setProgressListener((currentTime, endTime, step) -> {
    System.out.printf("Progress: %.1f%%\n", currentTime / endTime * 100);
});
```

---

## SimulationConfig

Immutable configuration for a headless simulation run. Built using the builder pattern.

### Builder Methods

| Method | Type | Description |
|--------|------|-------------|
| `circuitFile(path)` | `String` | Path to `.ipes` circuit file |
| `stepWidth(dt)` | `double` | Simulation time step (seconds) |
| `simulationDuration(t)` | `double` | Total simulation time (seconds) |
| `solverType(type)` | `SolverType` | Solver algorithm (BE, TRZ, GS, TR-BDF2) |
| `adaptiveStepSize(flag)` | `boolean` | Enable LTE-based adaptive step-size control (mutually exclusive with `pwmEventStepping`) |
| `pwmEventStepping(flag)` | `boolean` | Enable PWM-event-aligned variable stepping across switching edges and dwell intervals (MCP + core only; not exposed in REST/UI) |
| `relativeTolerance(tol)` | `double` | Relative LTE tolerance for adaptive stepping (must be positive) |
| `minStepWidth(dt)` | `double` | Lower step-size bound (`<= 0` derives `stepWidth/100` for adaptive or `stepWidth` for `pwmEventStepping`) |
| `maxStepWidth(dt)` | `double` | Upper step-size bound (`<= 0` derives from `stepWidth`) |
| `parameterOverride(name, value)` | `String, double` | Override circuit parameter |
| `enableDataLogging(flag)` | `boolean` | Enable/disable data recording |
| `dataLoggingInterval(n)` | `int` | Record every N-th step |

### Getter Methods

| Method | Returns | Description |
|--------|---------|-------------|
| `getSolverSettings()` | `SolverSettingsCore` | Copy of solver settings |
| `getCircuitFilePath()` | `String` | Circuit file path |
| `getParameterOverrides()` | `Map<String, Double>` | Unmodifiable parameter map |
| `isDataLoggingEnabled()` | `boolean` | Whether logging is on |
| `getDataLoggingInterval()` | `int` | Logging step interval |
| `isPwmEventStepping()` | `boolean` | Whether PWM-event-aligned variable stepping is enabled |

---

## SimulationResult

Immutable result of a simulation run.

### Methods

| Method | Returns | Description |
|--------|---------|-------------|
| `isSuccess()` | `boolean` | True if simulation completed normally |
| `getStatus()` | `Status` | Result status enum |
| `getErrorMessage()` | `String` | Error message (if failed) |
| `getDataContainer()` | `DataContainerGlobal` | Simulation data |
| `getTimeArray()` | `double[]` | Array of time values |
| `getSignalData(index)` | `float[]` | Signal data by index |
| `getExecutionTimeMs()` | `long` | Wall-clock execution time |
| `getTotalTimeSteps()` | `int` | Total steps simulated |
| `getSimulatedTime()` | `double` | Simulated time reached |
| `getMetadata()` | `Map<String, Object>` | Additional metadata |

### Status Enum

| Value | Description |
|-------|-------------|
| `SUCCESS` | Simulation completed successfully |
| `FAILED` | Simulation encountered an error |
| `CANCELLED` | Simulation was cancelled |

---

## ZeroCrossingDetector

Detects zero-crossing events in simulation signals and locates the exact crossing time using bisection. Critical for power electronics where switch events (MOSFET/IGBT transitions, diode changes, thyristor firing) create discontinuities.

```java
ZeroCrossingDetector detector = new ZeroCrossingDetector(1e-12, 50);

// After each simulation step, check signals for crossings
List<ZeroCrossingEvent> events = detector.detectCrossings(
    signalsPrev, signalsCurr, 0.5, tPrev, tCurr);

if (!events.isEmpty()) {
    double tCross = events.get(0).getCrossingTime();
    // Re-stamp MNA matrix with new switch states at tCross
}
```

### Constructors

| Constructor | Description |
|-------------|-------------|
| `ZeroCrossingDetector()` | Default: tolerance=1e-12, maxIterations=50 |
| `ZeroCrossingDetector(tolerance, maxIterations)` | Custom parameters |

### Constants

| Constant | Value | Description |
|----------|-------|-------------|
| `DEFAULT_TOLERANCE` | `1e-12` | Default bisection tolerance (1 ps) |
| `DEFAULT_MAX_ITERATIONS` | `50` | Default max bisection iterations |

### ZeroCrossingEvent

| Method | Returns | Description |
|--------|---------|-------------|
| `getSignalIndex()` | `int` | Index of the signal that crossed |
| `getCrossingTime()` | `double` | Exact time of zero crossing |
| `getDirection()` | `Direction` | `RISING` or `FALLING` |
| `getThreshold()` | `double` | Threshold value crossed |

---

## Performance & Caching Internals

- **`SwitchLuCache`**: Package-private switch-topology LU factorization cache used by `HeadlessSimulationEngine`. For circuits with `<= 64` binary piecewise-linear switches/diodes (`rOn`/`rOff` matching exact IEEE-754 bits), it packs topology state into a single `long` bitmask paired with `dtBits` in a zero-allocation open-addressed linear-probing table with LRU eviction. Keying by `(switchMask, dtBits)` preserves factorizations across variable-timestep transitions (`pwmEventStepping`, `adaptiveStepSize`). Circuits with `> 64` switches or intermediate resistances fall back transparently to an exact `long[]` `SwitchStateKey` `LinkedHashMap`.
- **Anderson Acceleration (`AA(1)`)**: Used in the electric machine fixed-point coupling loop inside `HeadlessSimulationEngine` to eliminate linear saliency contraction modes and speed up convergence.
- **`MatrixSolver` Conditioning Fallback**: Automatically applies Ruiz equilibration and iterative refinement fallback when solving ill-conditioned linear systems.
- **Standalone Utilities (experimental/building-block)**: `ShermanMorrisonSolver` and `ZeroCrossingRefiner` are provided as standalone building-block utilities and are not wired into the default `HeadlessSimulationEngine` stepping loop.

---

## SolverType

Available solver algorithms for circuit simulation.

| Value | Description |
|-------|-------------|
| `SOLVER_BE` | Backward Euler - simple, stable, first-order |
| `SOLVER_TRZ` | Trapezoidal - second-order, potential oscillation |
| `SOLVER_GS` | Gear-Shichman - second-order A-stable BDF2 with variable-step ratio scaling (`r = dt_n / dt_{n-1}`) |
| `SOLVER_TRBDF2` | TR-BDF2 - L-stable second-order composite method (TRZ sub-step `gamma = 2 - sqrt(2)` + BDF2 sub-step `1 - gamma`). Runs 2-stage TR-BDF2 for electrical + thermal subdomains and automatically falls back to `SOLVER_GS` with a warning for circuits with electrical machines. |
