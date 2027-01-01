---
title: Changelog
---

# Changelog

All notable changes to GeckoCIRCUITS.

## v53-2026 (2027-01)

### Added
- **New Integrators & Numerical Building Blocks**: Added the L-stable second-order `SOLVER_TRBDF2` (two-stage TR-BDF2 for electrical and thermal subdomains with automatic fallback to `SOLVER_GS` for electrical machines) and variable-step BDF2 coefficients for `SOLVER_GS`. Added `ShermanMorrisonSolver`, `ZeroCrossingRefiner`, unbiased PWM step quantization, Neumaier time accumulation, `pnjlim` diode Newton damping, Ruiz equilibration, optional LU iterative refinement, and flat contiguous dense LU.
- **Scripting, NativeC & CLI**: Compiled the `ScriptBlockCalculator` hot path to a flat bytecode VM, added helper functions, named ports, multi-task scheduling, script variable overrides, and atomic persistent-array handling. Added C++20 NativeC bridge generation, float/double pin width selection, runtime parameter overrides, relative native-library resolution from disk, loopback native file dialogs, and a strict JDK 25 standalone CLI (`gecko-cli.ps1` / `gecko-cli.sh`).
- **REST API, MCP & Resume**: Added binary waveform download, `SimulationMetadata`, slim status/list payloads, simulation resume/continuation, and early-stop triggers. Expanded MCP with modular test-suite execution (JSONL checkpoint/resume, timeouts, blowup thresholds), headless `VisualRenderer` PNG schematic and waveform rasterization, multi-panel scope reports, PWM-event stepping, and CPU-scaled parallel sweeps.
- **Desktop, UI & Python SDK**: Added the Tauri auto-updater and offline What's New release-notes modal, monotonic CalVer-to-SemVer mapping, code-splitting with lazy boundaries, scope signal grouping/unit badges/draggable divider/PNG waveform export, and a redesigned Script/NativeC pin editor with live pinout preview. Added `geckopy.GeckoRestClient` and GCKW binary waveform decoding.
- **Accuracy & Quality Gates**: Added Tier-1 analytical closed-form/convergence tests, Tier-2 reference trajectories, Tier-3 energy-conservation and multi-domain oracles, `-Pbench`, and `-Pstatic-analysis`. Added `scripts/check-ci.py`, diff-hygiene checks, local pre-push hooks, and tightened the quality-audit baseline.

### Changed
- **Simulation & Frontend Performance**: Sparse LU now uses Gilbert-Peierls fill-reducing ordering, pattern reuse, and zero-allocation solve workspaces; switch LU factorization uses O(1) epoch invalidation, hot loops avoid per-step allocations, and MCP sweeps reuse parsed circuit models. The frontend fetches binary waveforms, polls slim status responses, memoizes canvas layers, and lazy-loads embedded examples only as an offline fallback.
- **Logging & Architecture Cleanup**: Unified simulation-core logging on SLF4J (removing Log4j2), normalized legacy classic `SCOPE` type-5 `.ipes` files on load, split canvas grid/wire/component layers, and migrated properties/scope panels to CSS tokens.
- **Desktop Packaging**: Added JDK 25 AOT/AppCDS engine cache support in `build-engine.py` and the Tauri sidecar, enabled the desktop Spring profile, and added crash-bundle panic reporting.

### Fixed
- **Solver & Analysis Correctness**: TR-BDF2 now runs both stages for thermal networks with consistent history shifts and reports the effective solver metadata after machine fallback; odd-length FFT inputs use correct packing; `CharacteristicsCalculator` integration, shape factor, and NaN guards were corrected; `Cispr16Fft` resampling/windowing and MCP `FrequencyAnalysis` Hann ENBW/phase unwrapping were hardened; MCP metrics now use trapezoidal time weighting and preserve power polarity; unconfigured devices no longer silently assume 1 mJ switching losses (`switchingLossMode` reports `unconfigured`).
- **REST & Error Consistency**: Migrated `GlobalExceptionHandler` to RFC-7807 `ProblemDetail` and standardized simulation 404/425/400 responses; result snapshots are returned on async submit/continue and GET, and simulation results are defensively copied.
- **SDK & UI Fixes**: Fixed `GeckoClient.start()` handshake deadlock, configurable RPC timeouts, `JAVA_HOME` Java resolution, and exported SVG path fallback; custom-only example REST responses merge built-in examples; fixed scope tooltip/cursor visibility, multi-graph axis label overlap, and multi-panel PNG title overlap.
- **Test Stability**: Added regression coverage for the fixes above, expanded REST/MCP/core/frontend test suites, and removed unchecked test suppressions.

## v52-2026 (2026-12)

### Added
- **Electric Machines, Motor Drives & SIL Suite**: MNA-coupled electric machine models — PMSM (linear, parametric, and 2D FEM LUT), SynRM, wound-rotor SM/EESM (`16`, `17`), induction machines (`18`, `20`, `21`, double-cage + saturation), brushed DC (`14`, `51`), and universal AC/DC with brush drop and TRIAC control — plus `LK_INV_AVG` (type `54`, resolving collision with legacy counter `53`). Includes 5 composable mechanical load profiles, rotor-lock stall modes, a 3-node electro-thermal monitor, dual-rate NativeC SIL scheduling with a C99 header generator, `ComponentNamedParams` base64 `<namedParams>` persistence, and graphical control blocks (`CTRL_PWM_3PH`, `CTRL_ADC_SENSOR`, `CTRL_ENCODER`, `CTRL_MECH_LOAD`, `CTRL_SVPWM_DUTY`, `CTRL_RAMP_LIMIT`, `CTRL_FLUX_OBSERVER`, wireless `CTRL_GOTO`/`CTRL_FROM`).
- **13 Motor Drives Examples (44 Total Verified Examples)**: Added a full 6-switch inverter with low-side shunts, flux observer & graphical FOC alongside open- and closed-loop PMSM, ASM/induction, brushed DC, universal TRIAC, SynRM, and wound-rotor EESM examples — all verified against physics assertions in `scripts/verify-examples.py`.
- **Thermal, Analog, Conducted-EMC & Nonlinear Magnetics Components**: Full simulation core, Properties Panel UX, REST defaults, and MCP catalog support for `TH_AMBIENT` (48), `TH_PvCHIP` (41, constant `401` / live coupled `403` loss with closed-loop `temp_coeff`/`ref_temp` feedback), `TH_MODUL` (42, Cauer RC stage), `LK_OPV1` (22, rail-clamped macro-model with dominant pole, post-pole anti-windup, and explicit slew-rate limit `param6`), `LK_LISN` (13, CISPR 16-1-2 / CISPR 25 / MIL-STD-461 / Custom presets exposing `<name>_meas`), `REL_INDUCTOR` (25, single- and shared-core multi-winding coupling with dynamic mutual-EMF `M_ij = N_i*N_j*P_diff`, exposing `Phi_<name>`), and `NONLIN_REL` (52, Newton-Raphson `NonlinearReluctanceStamper` with Froelich, Tanh, Arctangent, and Piecewise-Linear curves).
- **CISPR-16 Conducted-EMI FFT Endpoint & UI Mode**: Added `POST /gecko/api/v1/analysis/cispr16` (`Cispr16Fft` with optional Blackman windowing, RMS volts & `dBµV`) and integrated Conducted-EMI `dBµV` mode into `FftPanel` with CISPR 16 Class A/B & CISPR 25 Class 3/5 limit overlays, log-frequency max-hold bucketing, auto-scaling above `120 dBµV`, top-peaks table, and 1-click `LISN EMI (dBµV)` trigger.
- **Energy View Thermal Heat Readout**: Added coupled `TH_PvCHIP` injected-power aggregation (`Thermal Heat`) to the Energy View ledger (supporting `I(<name>)`, `Ploss_<target>`, and `P_loss_<target>`).
- **18 New Multi-Domain & Specialized Examples** (31 total before motor drives): Conducted-EMC LISN converters, multi-op-amp active filters & instrumentation amps, coupled electro-thermal stacks, nonlinear magnetics benchmarks, and all-domains showcase benches.
- **Independent Cross-Verification & Quality Gates**: Expanded `scripts/verify_new_components.py` (`numpy`/`scipy` reference solver) to 8 gates, added deterministic `scripts/quality-audit.py` ratchet with baseline/allowlist/findings ledger, docs link check (`scripts/check-docs.py`), Dependabot, CI docs/quality/frontend/example workflows, and mutation gates (PIT / StrykerJS / cargo-mutants).

### Changed
- **English `.ipes` Tokens & GUI Polish**: Added English `.ipes` token support with MCP writers defaulting to English, improved schematic readability, signal unit inference, and SI formatting across the original 13 example topologies.
- **Guided Properties Panel UX**: Added 1-click presets for Op-Amp, LISN, Thermal Module (with live $\tau = R_{th} C_{th}$), and Nonlinear Reluctance (with live `P0`/`F_knee`), plus a dedicated `Magnetic & Saturation` parameter group.
- **Energy View Classification & Ledger**: Explicitly classified transformers/reluctance coils/LISN as `reactive`, reluctance/MMF/nonlinear cores as `magnetic`, and op-amps as `auxiliary` (excluded from converter `totalLossW`), sorted `source`/`load` first, and replaced `.slice(0, 8)` truncation with a scrollable ledger.
- **General & MCP Documentation**: Synchronized MCP server instructions, resources, prompts, matrix-stamper API docs, and domain tutorials with the newly enabled components.

### Fixed
- **Zero DRC Warnings Across All 44 Examples**: Added `TH_GLOBAL_TERMINAL` (`50`), all 8 motor types, `LK_INV_AVG` (`54`), and remaining terminal types to `SIMULATED_LK_TYPES` (plus `TH_GLOBAL_TERMINAL` schema); prevented `LK_INV_AVG`/motor signal-slot-0 names (e.g. `dutySignalU`) from being exposed or clobbered as `coupledComponent` in `CircuitEditService` and `getCoupledComponentName`; added orthogonal segment T-junction detection in `pointOnAnyWire`; removed unused observational `AM_IA` from `dc-motor-open-loop-step`; and added regression tests in `examples.connectivity.test.ts` and `CircuitEditServiceTest`.
- **Frontend DRC & REST Defaults**: Updated `SIMULATED_LK_TYPES`, `SOURCE_COMPONENT_TYPES`, and `CircuitEditService.DEFAULT_PARAMETERS` for all 7 thermal/analog/EMC/magnetic components (fixing `TH_PvCHIP` default mode `401`).
- **Expanded Subcircuit Wire Topology**: Allocated nodes for unlabeled/pin-to-pin wires on `TH_MODUL`, `LK_OPV1`, and `LK_LISN` instead of silently grounding them, prevented Op-Amp dominant-pole saturation windup by clamping the open-loop gain stage, and fixed `TH_PvCHIP` fallback diode/switch loss computation (`v * i` instead of `dv^2 / rOn`).

## v44-2026 (2026-10)

### Added
- **Native Desktop File Workflow**: Implemented full file lifecycle management (New, Open, Save, Save As, and real-time dirty state tracking) across both the Tauri desktop shell and browser application modes.
- **Integrated Examples Library**: Integrated the circuit examples browser directly into the `File -> Examples` menu, supporting local/disk synchronization, custom example authoring, and collision-free overwriting.
- **2D Planar Topology Placement & Trunk-and-Stub Manhattan Router**: Intelligent collision-free component placement and orthogonal Steiner comb routing in `gecko_create_circuit` for electrical, control, and thermal domains.
- **Headless Vector SVG Schematic Generator (`gecko_export_schematic_svg`)**: Publication-quality vector export of `.ipes` schematics with IEC 60617 symbols, orthogonal wire polylines, 3-way junction dots, and light/dark themes.
- **SPWM Inverter with Dead-Time Example**: Bundled turnkey full-bridge SPWM inverter circuit configuration with active semiconductor freewheeling and dead-time control.

### Changed
- **IEC 60617 / IEEE 315 Semiconductor Symbols**: Modernized IGBT, MOSFET, and BJT symbols by removing surrounding circular enclosures and scaling channel bar dimensions to match passive and diode component proportions.
- **Unified Global Ground Terminals**: Synchronized `LK_GLOBAL_TERMINAL` (31), `REL_GLOBAL_TERMINAL` (32), and `TH_GLOBAL_TERMINAL` (50) across `ComponentTerminals`, `NetlistBuilder`, `CircuitValidator`, and the web canvas as single-terminal pins at `(x, y - 2)`.

### Fixed
- **DRC Dangling Wire Warnings**: Resolved ground terminal pin offset bug where wires erroneously routed past the terminal stem to the symbol center.
- **Thermal Domain Wire Routing**: Fixed diagonal thermal connection lines by routing thermal RC ladders through orthogonal unit-stepped paths with intermediate obstacle avoidance.
- **Code Review Cleanups**: Eliminated dead code, replaced hardcoded grid coordinates and orientation flags with named constants, and completed full Javadoc/TSDoc coverage.

## v43-2026 (2026-10)

### Added
- **Workspace-Level Graph Register Tabs**: Dynamic oscilloscope view registers managed directly from the workspace tab bar with `+ Add Osci` button, inline renaming, and close tabs.
- **1, 2, or 3 Stacked Subplots**: Configurable oscilloscope subplots with synchronized timebases and per-channel `G1`/`G2`/`G3` assignment.
- **Pre-Simulation Signal Discovery**: Automatic discovery and category filtering of electrical and control signals before running simulations.
- **Interactive Measurement Cursors**: Precision drag cursors with delta readouts, 2D box zoom, and collapsible statistical analysis drawer.
- **MCP Server Comprehensive Test Suite**: End-to-end automated tests for all 16 Model Context Protocol tools.

### Changed
- **Wire-Based DRC Net Mapping**: Linter and DRC validator resolve circuit nodes and ground references through continuous wiring networks.
- **Tutorial Schematics**: Upgraded documentation schematics to planar IEC 60617 vector SVGs.

## v1.1.0 - "Multi-Module" (2026-02)

### Added
- Multi-module Maven parent build (`pom.xml`) aggregating main app, gecko-simulation-core, and gecko-rest-api
- Zero-crossing detection for switch events (`ZeroCrossingDetector`, `ZeroCrossingEvent`) in simulation core
- 49 new tests for zero-crossing detection (bisection convergence, rising/falling edges, power electronics use cases)

### Changed
- Standardized groupIds to `gecko` across all modules
- CI workflow now builds all modules via reactor POM
- Updated CLAUDE.md with multi-module build instructions

### Fixed
- REST API timing-sensitive E2E tests (3 tests): accept race conditions in async simulation status transitions
- Duplicate maven-compiler-plugin warning in gecko-rest-api POM

## v1.0.0 - "Production" (2026-02)

### Changed
- Updated README with documentation links, proper version references, and CONTRIBUTING.md pointer
- Fixed download page URLs to point to correct GitHub repository (MartinRieser/GeckoCIRCUITS)
- Added version history table to download page
- Production-ready documentation, examples, and developer onboarding

## v0.5.0 - "Adopt It" (2026-02)

### Added
- Developer Guide with step-by-step instructions for extending the simulator (control blocks, circuit components, MNA stampers)
- Root CONTRIBUTING.md as entry point for new contributors
- EV Charger application example documentation (7.4kW, PFC + isolated DC-DC)
- LLC Resonant Converter example documentation (1kW, 400V-to-48V)
- Grid-tied Solar Inverter example documentation (5kW, single-phase with MPPT)
- BLDC Motor Control example documentation (500W, six-step commutation)

### Changed
- Updated contributing guide with accurate single-module architecture (removed references to planned modules)
- Added Developer Guide to documentation site navigation

## v0.4.0 - "Test It" (2026-02)

### Added
- JaCoCo coverage enforcement with 60% minimum threshold for core packages
- Coverage summary reporting in CI pipeline (GitHub Step Summary)
- Coverage report artifact upload in CI
- GroupableUndoManager test suite (56 tests covering undo/redo grouping)
- ThyristorStamper edge case tests (31 tests covering firing angle, state transitions, recovery timing)
- MOSFETStamper edge case tests (38 tests covering body diode, gate control, switching cycles)

### Changed
- CI workflow now runs `jacoco:report` and displays per-package coverage table
- Aligned JaCoCo plugin version to 0.8.11 across pom.xml
- Updated CLAUDE.md with accurate module status and coverage numbers

### Fixed
- JaCoCo version mismatch between pluginManagement (0.8.13) and build (0.8.11)
- Inaccurate references to gecko-simulation-core and gecko-rest-api modules (marked as planned)

## v0.3.0 - "Script It" (2026-02)

### Added
- GeckoSCRIPT tutorial with script editor walkthrough, parameter sweeps, and batch automation
- MATLAB/Octave integration tutorial covering RMI setup, parameter control, and Simulink co-simulation
- Python integration tutorial with subprocess control, file-based modification, and optimization examples
- Java Blocks tutorial for custom control blocks and circuit components
- Python parameter sweep example script (`resources/tutorials/7xx_scripting_automation/706_python_integration/parameter_sweep.py`)
- Installation verification script (`scripts/run-examples.py`)
- Circuit validation step in CI pipeline

### Changed
- REST API documentation marked as "Planned Feature" to reflect actual implementation status
- API index page updated to distinguish implemented vs planned interfaces

## v0.2.0 - "Understand It" (2026-02)

### Added
- Comprehensive documentation site with MkDocs Material theme
- Getting Started guide with installation, quickstart, and first simulation tutorials
- Tutorial library covering DC-DC, AC-DC, DC-AC, thermal, and scripting topics
- FAQ, troubleshooting, and contributing guides
- GitHub issue templates for bugs and feature requests

### Changed
- Consolidated CI workflows into a single `ci.yml`
- Excluded integration tests (ModelResultsTest) that require GUI from CI

### Removed
- Redundant workflow files (maven.yml, build-test.yml, dev-ci.yml)
- Stale remote branches (experimental)

## v0.1.0 - "It Works" (2026-02)

### Added
- GitHub Actions CI pipeline with automated build and test
- MkDocs documentation deployment to GitHub Pages
- Platform-specific launcher scripts (Windows, Linux, macOS, WSL)
- Distribution packaging via Maven profiles
- New user-focused README

### Changed
- Reorganized `resources/` directory structure (tutorials, examples, articles)
- Updated `.gitignore` for modern Java/Python/IDE patterns
- Cleaned up article file naming with date prefixes

### Removed
- Archive directory (old DLLs, database files)
- Redundant resource files

## Pre-release History

GeckoCIRCUITS was originally developed at ETH Zurich's Power Electronic Systems Laboratory (PES). The open-source release builds on years of academic development and use in power electronics education and research.

### Key historical milestones
- **2009-2012** - Newsletter series documenting simulation techniques
- **2010** - MATLAB/Simulink integration via RMI
- **2011** - Thermal simulation capabilities
- **2024** - Migration to Java 21, GraalVM polyglot scripting
- **2025** - GUI-free core extraction (gecko-simulation-core)
- **2026** - Open-source release preparation
