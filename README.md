# GeckoCIRCUITS

**Open-source circuit simulator for power electronics** with multi-domain simulation: electrical, thermal, and EMI -- all in one tool.

Originally developed at ETH Zurich's Power Electronic Systems Laboratory by Andreas Muesing, Andrija Stupar, and Uwe Drofenik.

---

## At a Glance

GeckoCIRCUITS is designed specifically for power electronics engineers, researchers, and students. Unlike general-purpose SPICE simulators, it combines specialized piecewise-linear and ideal-switch solvers with rapid numerical convergence, an interactive browser-based circuit canvas, and an integrated multi-channel oscilloscope.

### 1. Interactive Schematic Capture
Design power converter topologies, gate drives, filters, and digital/analog control loops with instant design-rule checking and parameter editing:

![GeckoCIRCUITS Schematic Editor](docs/assets/images/gecko-schematic-editor.png)
*Visual schematic capture: DC-DC Buck converter (50 kHz PWM) featuring power stage (MOSFET switch, freewheeling diode, LC filter, load), PWM gate drive, voltage/current sensors, multi-channel oscilloscope, and schematic documentation note.*

### 2. Integrated Multi-Channel Oscilloscope & Waveform Analysis
Run simulations with one keystroke (`F5` or the toolbar button) and immediately inspect high-frequency switching transients, steady-state ripple, and harmonic spectra without external post-processing tools:

![GeckoCIRCUITS Waveform Viewer](docs/assets/images/gecko-scope-waveforms.png)
*Oscilloscope view: stacked lane display of regulated DC output voltage ($v_{out}$) and triangular inductor ripple current ($i_L$) with instantaneous peak-to-peak ($V_{pp}$), RMS, and DC mean metrics.*

---

## Key Features

- **Multi-domain simulation** -- electrical + closed-loop thermal (`TH_AMBIENT`, `TH_PvCHIP`, `TH_MODUL`, Foster/Cauer) + magnetic (shared-core `REL_INDUCTOR` mutual-EMF coupling, `NONLIN_REL` Froelich/Tanh/Arctan/PWL saturation) + analog (`LK_OPV1` op-amp macro-model with slew-rate limit) + conducted EMI (`LK_LISN` CISPR 16-1-2 / CISPR 25 / MIL-STD-461 & CISPR-16 `dBµV` FFT) in a single environment
- **Fast simulation engine** -- MNA-based solvers (Backward Euler, Trapezoidal, variable-step Gear-Shichman BDF2, L-stable TR-BDF2) with auto dense/sparse linear solvers, adaptive step control, and piecewise-linear + Shockley Newton-Raphson semiconductor models
- **Visual circuit editor** -- drag-and-drop schematic capture, live DRC diagnostics drawer, built-in multi-channel oscilloscope (FFT, statistics, power & losses), interactive MCP Setup modal, and live AI edit lock
- **Electric machines & motor drives** -- MNA-coupled PMSM / IPMSM / BLDC / SynRM (`15`), wound-rotor EESM (`16`, `17`), 3-phase induction cage / double-cage / saturable (`18`, `20`, `21`), brushed DC & universal AC/DC motors (`14`, `51`), average-value 3-phase inverter (`54`), 5 mechanical load profiles (fan, water pump, heat-pump compressor, washing machine drum, EV traction), rotor-lock stall testing, 2D FEM flux-map import, 3-node electro-thermal presets, and pure graphical block-diagram FOC/DC control
- **70+ control blocks** -- discrete/anti-windup PI/PID, integrators, limiters, `CTRL_PWM_3PH`, `CTRL_ADC_SENSOR`, `CTRL_ENCODER`, `CTRL_MECH_LOAD`, `CTRL_SVPWM_DUTY`, `CTRL_RAMP_LIMIT`, `CTRL_FLUX_OBSERVER`, wireless `CTRL_GOTO`/`CTRL_FROM` signal tags, lookup tables, state machines, and more
- **Software-in-the-Loop (NativeC SIL)** -- run real C/C++ microcontroller firmware directly in the simulation with dual-rate fast/slow ISR scheduling (`gecko_step` + `gecko_slow_step`), PWM-synchronized ADC triggers, and a built-in C Header Generator (`Generate .h...`)
- **Thermal & loss analysis** -- junction temperature, Foster/Cauer networks, heatsink design, and configurable per-device switching losses
- **EMI filter design** -- common-mode/differential-mode filter analysis and IEC 61000-3-2 harmonic checks
- **Scriptable** -- built-in `SCRIPT` blocks (`ScriptBlockCalculator` with `for`/`while` loops, 1D arrays, persistent state, and compile/divide-by-zero diagnostics), C/C++ firmware (`NativeC`), REST API, and Python SDK (`geckopy`)
- **Model Context Protocol (MCP) Server** -- **29 tools, 8 resources, and 6 prompts** for autonomous AI/LLM circuit synthesis, atomic batch edits, DRC with live script compilation, SPICE/LTspice import, SVG/PNG rendering, Markdown reports, parallel sweeps, scenario test suites, FFT/Bode analysis, solver verification, configurable switching losses, and live GUI co-editing
- **Cross-platform** -- runs on Windows, Linux, and macOS

## Quick Start

### GeckoCIRCUITS Desktop App (recommended)

A native desktop application bundling the React editor, the simulation engine,
and an MCP server for LLM tools — no Java installation required. Installers for
Windows (`.exe`/`.msi`), macOS (`.dmg`), and Linux (`.deb`/`.rpm`/`.AppImage`)
are on the [Releases](https://github.com/MartinRieser/GeckoCIRCUITS/releases) page.
Double-clicking any `.ipes` circuit opens it. See the
[Desktop App guide](docs/desktop-app.md), the
[MCP interface](docs/mcp.md) for LLM integration, and the
[NativeC guide](docs/native-c-blocks.md) for testing real C/C++
microcontroller code in the simulation.

### AI & LLM Integration (MCP Server)

GeckoCIRCUITS provides a native [Model Context Protocol (MCP)](https://modelcontextprotocol.io) server (**29 tools, 8 resources, and 6 prompts**) enabling LLMs to autonomously design, validate, simulate, visualize, and optimize power electronics circuits — headlessly or co-editing live with the GUI:

- **Authoring & Import**: `gecko_create_circuit` (power/control/thermal/magnetic synthesis with collision-free routing and auto-gated `SCRIPT` switches), `gecko_apply_edits` (atomic batch edits), and `gecko_import_spice` (SPICE/LTspice import).
- **Validation & Verification**: `gecko_validate_circuit` (connectivity, passive DRC checks, and in-memory `ScriptBlockCalculator` compilation) and `gecko_verify_simulation` (timestep and solver cross-checks).
- **Analytics, Losses & Control**: `gecko_measure_metrics` (efficiency $\eta$, PF, THD, ripple, crest factor), `gecko_fft_analysis` (boxcar anti-aliasing, auto single-cycle window fallback, IEC 61000-3-2 limits), `gecko_bode_sweep` (detrended stepped-sine with `settling_time`), `gecko_check_specs`, and configurable per-device `switching_losses` (`{"enabled": false}` or datasheet $E_{on}/E_{off}$).
- **Sweeps, Visuals & Reports**: `gecko_sweep` (parallel parameter sweeps), `gecko_run_test_suite` (heterogeneous scenario test suites with windowed/event metrics and Markdown/HTML5 campaign reports), `gecko_export_schematic_svg`, `gecko_render_schematic_png`, `gecko_plot_waveforms_png`, and `gecko_export_report`.
- **Live GUI Bridge & Generators**: `gecko_live_list_circuits` / `gecko_live_edit` for live co-editing with AI edit lock, plus turnkey generators `gecko_setup_pfc_project`, `gecko_setup_llc_project`, and `gecko_tune_pfc`.

Connect your LLM agent (e.g., Google Antigravity, Claude Desktop, Cursor) using the built-in **MCP Setup** modal in the GUI, `scripts/desktop/launch-mcp.py`, or the bundled desktop launcher. See the [full MCP Guide](docs/mcp.md) for tool documentation, JSON schemas, and client configuration.

### Platform Launcher Scripts

Run from a repository checkout with the launcher in the repository root — it
builds the engine jar if needed, starts it on localhost:8080, and opens the
editor in a standalone app window:

| Platform | Command |
|----------|---------|
| Windows | `run-gecko.bat` or `.\run-gecko.ps1` |
| Linux / macOS / WSL | `./run-gecko.sh` |

For standalone headless CLI & test-suite execution without starting the GUI or an MCP client, use `.\scripts\gecko-cli.ps1` (Windows) or `./scripts/gecko-cli.sh` (Linux/macOS); see the [MCP Guide](docs/mcp.md).

## Examples

The [`examples/`](examples/README.md) directory ships **44 curated quick-open circuits** accessible from **File > Open Example...** — including **13 Motor Drives examples** (a full 6-switch inverter with low-side shunts, flux observer & graphical FOC, plus open- and closed-loop PMSM, ASM/induction, brushed DC/universal TRIAC, SynRM, and wound-rotor EESM), buck/boost/flyback/LLC converters, coupled electro-thermal stacks, conducted-EMC LISN benches, multi-op-amp analog filters, nonlinear magnetics, and full multi-domain showcases. Additional educational circuits live in `resources/`:

| Example | Description | Location |
|---------|-------------|----------|
| Buck Converter | Basic DC-DC step-down | `resources/tutorials/2xx_dcdc_converters/201_buck_converter/` |
| Boost Converter | DC-DC step-up | `resources/tutorials/2xx_dcdc_converters/202_boost_converter/` |
| Three-Phase Inverter | DC-AC conversion | `resources/tutorials/4xx_dcac_inverters/402_three_phase_inverter/` |
| Thermal Simulation | Junction temperature analysis | `resources/tutorials/5xx_thermal_simulation/502_junction_temperature/` |
| PFC Boost | Power factor correction | `resources/tutorials/3xx_acdc_rectifiers/302_pfc_basics/` |
| Vienna Rectifier | Three-phase AC-DC | `resources/tutorials/3xx_acdc_rectifiers/303_vienna_rectifier/` |
| EMI Filters | CM/DM filter design | `resources/tutorials/6xx_emi_emc/602_cm_dm_filters/` |

## Build from Source

```bash
# Clone
git clone https://github.com/MartinRieser/GeckoCIRCUITS.git
cd GeckoCIRCUITS

# Build frontend bundle into Spring static resources (required when running gecko-rest-api.jar directly)
npm --prefix frontend run build:spring

# Build (simulation core, REST API, and MCP server)
mvn clean package -DskipTests

# Run GeckoCIRCUITS (builds frontend/JAR if needed; serves http://localhost:8080/gecko/)
run-gecko.bat    &:: Windows
./run-gecko.sh   # Linux / macOS

# Run tests
mvn test
```

Requires: **JDK 25 exclusively (`[25,26)`)** + Maven 3.6+ (enforced by `maven-enforcer-plugin` in the reactor and all backend module POMs).

> If the build fails with `GeckoCIRCUITS requires JDK 25 exclusively` or `error: release version 25 not supported`, Maven is running on a different JDK version.
> Point `JAVA_HOME` at a JDK 25 installation and verify with `mvn -version` (it prints the Java version Maven uses).

## Logging Configuration

GeckoCIRCUITS uses **SLF4J** across all backend modules, unified on **Logback** (Spring Boot) in the REST API server.

- **`gecko-simulation-core`** logs through the SLF4J API (`slf4j-api`) with no bundled runtime binding.
- **`gecko-rest-api`** provides **Logback** (via Spring Boot), routing both REST API and simulation core logs through one configuration.
- **`gecko-mcp`** bundles **SLF4J Simple** (`slf4j-simple`), which writes logs to `stderr` so JSON-RPC messages on `stdout` are never polluted.

### Output Locations
- **REST API Console**: Logs are written to stdout.
- **REST API File**: `logs/rest-api.log` — unified REST API and simulation core logs (rolled daily/at 10 MB, 7 days history).
- **MCP Server**: Logs are written to `stderr`.

### Customizing Logs at Startup
- **Custom log directory**: set `GECKO_LOG_DIR=/path/to/logs` (REST API).
- **REST API log level**: pass Spring Boot's `--logging.level.root` option when running the JAR directly:
  ```bash
  java -jar backend/gecko-rest-api/target/gecko-rest-api.jar --logging.level.root=ERROR
  ```

## Architecture

```
GeckoCIRCUITS
├── Simulation Engine (MNA matrix, auto dense/sparse, adaptive step, BE/TRZ/GS/TR-BDF2)
├── Circuit Components (R, L, C, diodes, MOSFETs, IGBTs, transformers, op-amps, LISN, electric machines, avg. inverter, ...)
├── Control Blocks (70+ calculators: PI, PID, integrator, PWM/SVPWM, flux observer, SCRIPT with loops/arrays, ...)
├── Thermal Domain (loss models, TH_AMBIENT, TH_PvCHIP, TH_MODUL, Foster/Cauer networks)
├── Magnetic Domain (reluctance networks, REL_INDUCTOR windings, NONLIN_REL 4-curve cores)
├── EMI Domain (native LK_LISN CISPR/MIL-STD presets, CM/DM analysis, IEC 61000-3-2)
├── Visualization (oscilloscope, FFT, Bode, THD, RMS, SVG/PNG export)
└── Integration (REST API, WebSocket streaming, MCP server: 29 tools + live GUI bridge, Python SDK)
```

## Documentation

Full interactive documentation is deployed at **[martinrieser.github.io/GeckoCIRCUITS](https://martinrieser.github.io/GeckoCIRCUITS/)** and available directly in the repository [`docs/`](docs/) directory:

| Topic | Online Documentation | Repository Source | Description |
| :--- | :--- | :--- | :--- |
| **Desktop App** | [Desktop Guide](https://martinrieser.github.io/GeckoCIRCUITS/desktop-app/) | [docs/desktop-app.md](docs/desktop-app.md) | Native desktop shell, installation, and architecture |
| **Getting Started** | [Getting Started](https://martinrieser.github.io/GeckoCIRCUITS/getting-started/) | [docs/getting-started/index.md](docs/getting-started/index.md) | First simulation, schematic editor, and quickstart |
| **AI & LLM Tools (MCP)** | [MCP Guide](https://martinrieser.github.io/GeckoCIRCUITS/mcp/) | [docs/mcp.md](docs/mcp.md) | Model Context Protocol tools for AI circuit synthesis & DRC |
| **Firmware in the Loop** | [NativeC Guide](https://martinrieser.github.io/GeckoCIRCUITS/native-c-blocks/) | [docs/native-c-blocks.md](docs/native-c-blocks.md) | Run real C/C++ microcontroller firmware in simulation |
| **Tutorials** | [Tutorials](https://martinrieser.github.io/GeckoCIRCUITS/tutorials/) | [docs/tutorials/index.md](docs/tutorials/index.md) | DC-DC, AC-DC rectifiers, DC-AC inverters, thermal & magnetics |
| **Examples Library** | [Examples](https://martinrieser.github.io/GeckoCIRCUITS/examples/) | [docs/examples/index.md](docs/examples/index.md) | Power electronics converter and drive topology guides |
| **API Reference** | [API Reference](https://martinrieser.github.io/GeckoCIRCUITS/api/) | [docs/api/index.md](docs/api/index.md) | REST API, WebSocket waveform streaming, and GeckoSCRIPT |
| **Developer Guide** | [Developer Guide](https://martinrieser.github.io/GeckoCIRCUITS/resources/developer-guide/) | [docs/resources/developer-guide.md](docs/resources/developer-guide.md) | Architecture, local builds, and development guidelines |

## Contributing

Contributions are welcome! See [CONTRIBUTING.md](CONTRIBUTING.md) for the full guide.

```bash
# Run backend engine, REST API & MCP server tests
mvn test

# Run frontend React & canvas tests
npm --prefix frontend test

# Run frontend linting
npm --prefix frontend run lint
```

## License

This project is dual-licensed:

- **Open Source**: [GNU General Public License v3.0](LICENSE) -- free for academic, research, and open-source use
- **Commercial**: Contact for commercial licensing terms

Copyright (c) ETH Zurich, Power Electronic Systems Laboratory. Originally developed by Andreas Muesing, Andrija Stupar, and Uwe Drofenik.

## Links

- **Documentation**: [https://martinrieser.github.io/GeckoCIRCUITS/](https://martinrieser.github.io/GeckoCIRCUITS/)
- **GitHub Releases**: [Latest Release](https://github.com/MartinRieser/GeckoCIRCUITS/releases/latest)
- **Original SourceForge Project**: [sourceforge.net/projects/geckocircuits](https://sourceforge.net/projects/geckocircuits/)
