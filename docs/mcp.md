# GeckoCIRCUITS Model Context Protocol (MCP) Interface

GeckoCIRCUITS ships a native [Model Context Protocol (MCP)](https://modelcontextprotocol.io) server that enables AI and LLM agents — such as Google Antigravity, Claude Desktop, Cursor, and GitHub Copilot — to autonomously design, inspect, validate, simulate, and refine power electronics circuits without opening a GUI or inspecting simulator source code. All knowledge an LLM needs (components, parameter slots, pinouts, geometry, wiring rules, multi-domain configuration, worked examples) is delivered through the catalog tool and the MCP resources.

---

## Server Implementation

| Attribute | Bundled Production Server (Java) |
|---|---|
| **Location** | `backend/gecko-mcp` |
| **Packaging** | Shaded into `engine/gecko-mcp.jar` |
| **Requirements** | Bundled Java 25 runtime (zero external dependencies) |
| **Transports** | `stdio` |
| **Simulation** | In-process headless simulation engine |
| **Tools Exposed** | **29 tools** (authoring, live GUI bridge, atomic batch edits, SPICE import, PNG visual feedback, sweeps, scenario test suites, verification, FFT/Bode, specs, HTML reports) |
| **Resources** | **8** (catalog, script language, control blocks, workflow, multi-domain, topologies, examples, live session) |
| **Prompts** | **6** (`design-buck`, `design-llc`, `thermal-audit`, `debug-convergence`, `emi-filter-design`, `compare-pfc-topologies`) |
| **CLI Modes** | `java -jar gecko-mcp.jar [mcp \| suite \| call \| inspect \| validate \| signals \| tools \| version \| help]` |

Simulations run in-process via the bundled Java server (`launch-mcp.py` / `gecko-mcp.jar`), the full `SimulationConfig` surface is exposed (parameter overrides, matrix solver selection, adaptive stepping, thermal and magnetic domains), and circuits are authored through the same `CircuitModel` the engine consumes.

---

## Client Configuration

### 1. Google Antigravity
The server is pre-configured in `.agents/mcp_config.json` for workspace use:
```json
{
  "mcpServers": {
    "gecko-circuits": {
      "command": "python",
      "args": [
        "scripts/desktop/launch-mcp.py"
      ]
    }
  }
}
```
Or in global Antigravity config (`~/.gemini/config/mcp_config.json`):
```json
{
  "mcpServers": {
    "gecko-circuits": {
      "command": "python",
      "args": [
        "C:/path/to/GeckoCIRCUITS/scripts/desktop/launch-mcp.py"
      ]
    }
  }
}
```

### 2. Claude Desktop
Add to `claude_desktop_config.json`:
```json
{
  "mcpServers": {
    "gecko-circuits": {
      "command": "python",
      "args": [
        "C:/path/to/GeckoCIRCUITS/scripts/desktop/launch-mcp.py"
      ]
    }
  }
}
```

### 3. Cursor
Add to `.cursor/mcp.json`:
```json
{
  "mcpServers": {
    "gecko-circuits": {
      "command": "python",
      "args": [
        "scripts/desktop/launch-mcp.py"
      ]
    }
  }
}
```

### 4. GitHub Copilot (VS Code Agent Mode)
Add to `.vscode/settings.json`:
```json
{
  "github.copilot.chat.mcp.servers": {
    "gecko-circuits": {
      "command": "python",
      "args": [
        "${workspaceFolder}/scripts/desktop/launch-mcp.py"
      ]
    }
  }
}
```

### 5. Desktop Application (Installed Package)
Run the launcher generator in your install directory:
```sh
python scripts/desktop/write-mcp-launchers.py --dest <install-dir>
```
It generates `gecko-mcp.bat` (Windows) or `gecko-mcp.sh` (Linux/macOS) which uses the bundled JRE directly. Point your MCP client to the generated `.bat` or `.sh`.

---

## Complete Tools Reference (29 Tools)

| Tool | Category | Description |
|---|---|---|
| `gecko_server_status` | System | Engine version, `server_version`, `tool_count`, `jar_path`, `jar_last_modified`, solvers, catalog size, workspace root. |
| `gecko_catalog` | Discovery | Authoritative component catalog: power, control and thermal components with type numbers, pins, parameter slots, units and defaults, plus orientation codes, grid/wiring rules, signal naming, override syntax and solver options. |
| `gecko_create_circuit` | Authoring | Synthesizes `.ipes` projects from a JSON netlist: power, thermal and control components (probes, gates, native control blocks, script blocks), automatic layout and wire routing. |
| `gecko_apply_edits` | Authoring | Atomically applies multiple edits (`add_component`, `remove_component`, `patch_component`, `add_wire`, `remove_wire`, `set_script_code`, `set_sim_settings`) to an existing `.ipes` file. |
| `gecko_import_spice` | Interop | Imports SPICE netlists (`.cir`/`.sp`/`.net`) and LTspice schematics (`.asc`) into runnable `.ipes` projects. |
| `gecko_validate_circuit` | DRC & Diagnostics | `level: "lint"` regex design-rule check; `level: "compile"` additionally builds the real MNA netlist and control graph, checks `WIRE_HITS_FOREIGN_PIN` collisions, and reports genuine errors. |
| `gecko_inspect_circuit` | Introspection | Structured parse of a `.ipes` file: simulation settings, per-domain components with semantic + raw parameters, control blocks with script sources, connections. |
| `gecko_patch_component` | Tuning | Edit component parameters by catalog name (`{"resistance": 25.0}`) or raw slot (`{"param0": 25.0}`); rewrites the file losslessly. |
| `gecko_set_script_code` | Controller | Updates the script source, static variables and static code of a script block. |
| `gecko_list_signals` | Discovery | Enumerates all recordable channels of a circuit without running it. |
| `gecko_simulate` | Execution | Runs the headless engine with the full simulation surface (overrides, solvers, thermal/magnetic domains). |
| `gecko_get_waveforms` | Waveforms | Returns downsampled time series (with optional `start_time` window slicing) plus per-signal statistics and measured-current / `R_LOAD`-based output power. |
| `gecko_measure_metrics` | Analytics | DC average, peak-to-peak ripple, RMS, power factor, power and efficiency figures of merit. |
| `gecko_sweep` | Optimization | Parallel parametric sweep / corner matrix executed on virtual threads using `parameter_overrides` (optional `start_time` steady-state window). |
| `gecko_run_test_suite` | Verification | Runs heterogeneous named scenarios in parallel with windowed/event metrics, declarative pass/fail checks (`PASS`/`MONITORED`/`FAIL`), and Markdown/HTML5 campaign reports. |
| `gecko_verify_simulation` | Verification | Automated self-verification: timestep convergence (`dt` vs `dt/2`), solver cross-check (`BE` vs `TRZ`), steady-state drift, and NaN/Inf checks. |
| `gecko_fft_analysis` | Frequency | Steady-state radix-2 FFT, THD %, harmonic table (H1..H40), and optional IEC 61000-3-2 Class A check. |
| `gecko_bode_sweep` | Control | Parallel stepped-sine small-signal Bode sweep across switching or linear circuits (gain, phase, crossover, phase/gain margin). |
| `gecko_check_specs` | Verification | Evaluates declarative pass/fail engineering specs (`dc_avg`, `rms`, `min`, `max`, `ripple_pp`, `thd_pct`, `max_tj_c`, `total_loss_w`) with optional `start_time`. |
| `gecko_setup_pfc_project` | Parametric | Generates a 2-phase interleaved boost PFC project with MCU script controller and dynamic load step. |
| `gecko_setup_llc_project` | Parametric | Generates a half-bridge resonant LLC converter with ZVS snubber and tank analytics. |
| `gecko_tune_pfc` | Evaluation | Simulates a PFC project and evaluates DC regulation and ripple against a target. |
| `gecko_export_schematic_svg` | Visualization | Exports circuit schematics to scalable SVG graphics. |
| `gecko_render_schematic_png` | Visualization | Renders circuit schematic to PNG returned natively as MCP `ImageContent`. |
| `gecko_plot_waveforms_png` | Visualization | Simulates and renders stacked/overlay waveform traces to PNG returned natively as MCP `ImageContent`. |
| `gecko_export_report` | Reporting | Generates a self-contained printable HTML5 Engineering Report with SVG schematic, BOM, metrics, sparklines, and diagnostics. |
| `gecko_live_list_circuits` | Live Co-Design | Lists circuits open in a running GeckoCIRCUITS GUI/REST session along with AI lock state. |
| `gecko_live_edit` | Live Co-Design | Applies live edits directly to a running GUI circuit (`X-Gecko-Client: mcp`), respecting human-priority AI lock (`423 LOCKED`). |
| `gecko_server_reload` | System | Graceful reset of the headless engine (flushes caches, runs GC). |

---

## Resources (Self-Contained Knowledge)

| URI | Content |
|---|---|
| `gecko://catalog/components` | The full catalog JSON (same as `gecko_catalog`). |
| `gecko://reference/script-blocks` | ScriptBlockCalculator language manual (variables, functions, syntax, safety rules). |
| `gecko://reference/control-blocks` | Native control blocks (typ 1000–1058, classic 61): parameter slots, terminal geometry, wiring rules, canonical regulated-buck pattern. |
| `gecko://reference/workflow` | End-to-end authoring workflow with complete JSON cookbook payloads (RLC divider, closed-loop buck, thermal rectifier), coupled-inductor polarity, isolated return rails, ammeter sign, and PWM resolution rules. |
| `gecko://reference/multi-domain` | Electro-thermal feedback, in-file thermal networks, magnetic reluctance networks, loss channels. |
| `gecko://reference/topologies` | Design equations for Vienna rectifier, buck and LLC. |
| `gecko://examples/list` | Index of example `.ipes` projects in the workspace. |
| `gecko://session/active` | Live GUI/REST discovery snapshot (open circuits, AI lock state, active mode). |

## Prompts (Workflow Templates)

| Prompt | Description |
|---|---|
| `design-buck` | End-to-end buck converter synthesis, verification, spec check, and visual rendering. |
| `design-llc` | Half-bridge LLC generation, frequency/load sweep, waveform inspection, and report export. |
| `thermal-audit` | Loss/junction-temperature audit against safe thermal margins. |
| `debug-convergence` | Compile check, `dt` vs `dt/2` and `BE` vs `TRZ` verification, and visual debugging. |
| `emi-filter-design` | IEC 61000-3-2 harmonic check, native `LISN` (type 13, CISPR 16-1-2 / CISPR 25 / MIL-STD-461) + CM probe guidance, LC filter editing, and Bode attenuation verification. |
| `compare-pfc-topologies` | End-to-end 5-topology PFC benchmark across load corners, BOM/MCU cost, dual-stage FFT/EMC, and conduction + analytical switching losses. |

---

## Standalone Headless CLI

`gecko-mcp.jar` also ships a standalone headless CLI (`gecko.mcp.TestSuiteCli`) for CI, Python, PowerShell, and Bash workflows without any MCP server or LLM client. Use the JDK 25 wrapper scripts:

```powershell
# Windows (PowerShell)
.\scripts\gecko-cli.ps1 help
.\scripts\gecko-cli.ps1 suite path\to\suite.json
.\scripts\gecko-cli.ps1 inspect path\to\circuit.ipes
.\scripts\gecko-cli.ps1 validate path\to\circuit.ipes
.\scripts\gecko-cli.ps1 signals path\to\circuit.ipes
.\scripts\gecko-cli.ps1 call gecko_simulate args.json
```

```sh
# Linux / macOS (POSIX sh)
./scripts/gecko-cli.sh help
./scripts/gecko-cli.sh suite path/to/suite.json
./scripts/gecko-cli.sh inspect path/to/circuit.ipes
./scripts/gecko-cli.sh validate path/to/circuit.ipes
./scripts/gecko-cli.sh signals path/to/circuit.ipes
./scripts/gecko-cli.sh call gecko_simulate args.json
```

- **JDK 25 enforcement**: Both launchers require JDK 25 exclusively (`[25,26)`), checking `GECKO_JDK25_HOME`, the bundled desktop runtime, `JAVA_HOME`, `~/.jdks/jdk-25*`, standard OS locations, and `PATH`. Running with no arguments prints `help`.
- **Path resolution**: All relative paths passed on the CLI resolve against the **caller's current working directory** (never `GECKO_HOME`). Relative paths *inside* a suite JSON file resolve against that suite file's **parent directory**.
- **Exit codes**: `0` success/pass, `1` suite `FAIL`, `2` usage/runtime error.

---

## Key Tool Schemas

### `gecko_create_circuit`
```json
{
  "output_path": "resources/projects/my_buck.ipes",
  "simulation": {"duration": 0.005, "dt": 1e-6, "solver": 0},
  "components": [
    {"name": "V_IN", "type": "DC_VOLTAGE", "nodes": ["vin", "0"], "parameters": {"voltage": 12.0}},
    {"name": "S1",   "type": "IDEAL_SWITCH", "nodes": ["vin", "sw"], "parameters": {"r_on": 0.01}},
    {"name": "D1",   "type": "DIODE", "nodes": ["0", "sw"]},
    {"name": "L1",   "type": "INDUCTOR", "nodes": ["sw", "vout"], "parameters": {"inductance": 1e-4}},
    {"name": "C1",   "type": "CAPACITOR", "nodes": ["vout", "0"], "parameters": {"capacitance": 1e-4}},
    {"name": "RL",   "type": "RESISTOR", "nodes": ["vout", "0"], "parameters": {"resistance": 6.0}}
  ],
  "control": {
    "probes":  [{"name": "VOLT", "type": "VOLTMETER", "target_component": "RL", "signal_name": "vout"}],
    "blocks":  [
      {"type": "CONSTANT",   "name": "REF", "parameters": {"value": 6.0}, "output_label": "vref"},
      {"type": "COMPARATOR", "name": "CMP", "output_label": "pwm"}
    ],
    "wires":   [
      {"from": "REF",  "to": "CMP", "to_input": 0},
      {"from": "VOLT", "to": "CMP", "to_input": 1}
    ],
    "gates":   [{"name": "GATE", "target_switch": "S1", "in_signal": "pwm"}],
    "script_blocks": [
      {"name": "CTRL_MCU", "in_signals": ["vout"], "out_signals": ["pwm"],
       "static_variables": "double integ = 0.0;",
       "code": "double err = 6.0 - xIN[0]; integ += err * dt; yOUT[0] = (0.004 * err + 0.4 * integ > 0.8) ? 1.0 : 0.0; return yOUT;"}
    ]
  },
  "thermal_components": [
    {"name": "RTH_HS", "type": "TH_RTH", "nodes": ["t_j", "t_amb"], "parameters": {"r_th": 2.0}},
    {"name": "CTH_J",  "type": "TH_CTH", "nodes": ["t_j", "t_amb"], "parameters": {"c_th": 0.005, "t_init": 25.0}}
  ]
}
```
Components without documented parameter names accept `parameters_raw` (raw slot vector).

### `gecko_simulate`
```json
{
  "circuit_path": "resources/projects/buck_sampled_50v_to_10v.ipes",
  "duration": 0.01, "dt": 1e-6, "solver": "be",
  "signals": ["vout", "pwm"],
  "parameter_overrides": {"RL.resistance": 4.0},
  "matrix_solver": "auto",
  "adaptive": {"enabled": true, "mode": "pwm_event", "dt_min": 1e-7, "dt_max": 2e-5, "relative_tolerance": 1e-3},
  "semiconductor_model": "classic_pwl",
  "thermal": {
    "ambient_temperature": 25.0,
    "couplings": [
      {"device": "D1", "kind": "diode",
       "model": {"kind": "foster", "r_th": [1.5, 0.8], "tau": [0.002, 0.05]},
       "forward_voltage_slope": -0.002}
    ]
  }
}
```
Result: `status`, `total_steps`, `signal_names`, `execution_time_ms`, `metadata` (solver, matrix_solver, losses, `maxJunctionTemperature`, `peakFlux`), `warnings`.

---

## Analysis Parameters, Loss Behavior & Diagnostics

### Additional Analysis Options
- `adaptive.mode='pwm_event'` with `dt_min` / `dt_max`: enables PWM-event-aligned variable stepping (steps finely across switching edges/dead-time and coarser across constant-topology dwell intervals while snapping to periodic boundaries). Supported in **MCP and `gecko-simulation-core` only** (not exposed in the REST API or UI). Passing `"enabled": false` disables both modes; combining `"mode": "lte"` with `"pwm_event": true` is rejected.
- `gecko_run_test_suite` options: supports per-scenario `circuit_path` (omitting top-level `circuit_path` when every scenario defines its own), `checkpoint_path` + `resume` (JSONL incremental resume by scenario name), `timeout_seconds` (per-scenario wall-clock timeout), `export_csv_dir`, `fail_on_blowup` (default `true`), `strict_overrides` (default `false`), `screening` (dual-fidelity promotion config), `figure_panels` (multi-panel oscilloscope PNGs), `include_dashboard` (4-panel campaign summary PNG), and configurable `blowup_max_magnitude` / `blowup_max_loss_w` (defaults `1e6`).
- `blowup_max_magnitude` / `blowup_max_loss_w`: configurable signal-magnitude and average-loss-power (W) thresholds for `NUMERICAL_BLOWUP` detection (default `1e6`).
- `end_time` (seconds): supported on `gecko_get_waveforms`, `gecko_measure_metrics`, and `gecko_fft_analysis` to bound the analysis window (`start_time` must be non-negative and strictly less than `end_time`).
- `settling_time` (seconds): supported on `gecko_bode_sweep` to discard initial turn-on/DC-bias transients before single-bin DFT extraction (detrended and Hann-windowed over whole cycles).
- `include_svg` (boolean): supported on `gecko_create_circuit` to return the rendered schematic SVG inline.
- Opt-in topology heuristics: pass `topology` (e.g. PFC/LLC) or `include_topology_heuristics: true` in `parameter_overrides` to enable PFC/LLC heuristic metrics; AC grid analysis reports the measured fundamental frequency in `ac_grid.frequency_hz`.
- Parameter aliases in `gecko_create_circuit`: `phase` → `phase_deg` on AC sources, `resistance` → `r_th` on `TH_RTH`, `capacitance` → `c_th` on `TH_CTH`. Explicit `u_forward: 0.0` is preserved on `DIODE`, `THYRISTOR`, and `IGBT`. `SCRIPT` / `JAVA_BLOCK` entries may be placed in either `control.script_blocks` or `control.blocks`.

### Semiconductor Loss Channels (`P_cond_*` vs `P_sw_*`)
- `P_cond_*` reports piecewise-linear conduction loss (`I^2 * r_on + |I| * u_forward`), matching electrical `P_in - P_out`.
- By default, unconfigured devices emit `P_sw_* = 0 W` (no synthetic switching-energy estimate), `P_loss_* = P_cond_* + P_sw_*`, and result metadata reports `switchingLossMode: "unconfigured"`.
- Pass `switching_losses` on `gecko_simulate` / metrics / waveform tools to configure calibrated datasheet switching energies per device (or `"*"` wildcard) and switch `switchingLossMode` to `"configured"`:
  - Disable switching losses globally: `{"enabled": false}` (sets `P_sw_* = 0` while keeping `P_cond_*`).
  - Per-device energies: `{"Q1": {"e_on_j": 120e-6, "e_off_j": 60e-6, "i_ref": 10.0, "v_ref": 400.0, "temp_coeff": 0.0}}` (aliases: `e_on`, `e_off`, `i_ref_a`, `v_ref_v`). Unknown device names emit `SWITCHING_LOSS_UNKNOWN_DEVICE`.

### FFT Windowing & Harmonics
- When `gecko_fft_analysis` downsamples, it applies boxcar bin-averaging and emits `aliasing_warning` along with `source_nyquist_hz` and `raw_sample_count`.
- When a `hann` window spans fewer than 2 fundamental cycles (`fundBin < 2`), the analyzer automatically falls back to `rect` and emits `window_warning` to avoid 50% H1→H2 mainlobe leakage.
- IEC 61000-3-2 Class A even harmonic limits use `0.23 * (8 / n)` for `n >= 8`.

### Runtime & DRC Warnings / Errors
- `NUMERICAL_BLOWUP`: emitted on NaN/Inf values, `|v| > blowup_max_magnitude` (default `1e6`), or average loss `> blowup_max_loss_w` (default `1e6` W / 1 MW).
- `EXTERNAL_TORQUE_OVERRIDES_CONSTANT_LOAD`: warning emitted when a PMSM machine has both an external torque input and a non-zero constant load torque configured.
- `SCRIPT_COMPILE_ERROR`: emitted when a script block fails to compile (outputs remain at their initial values).
- `SCRIPT_DIVIDE_BY_ZERO`: emitted when a script block evaluates division or modulo by zero at runtime (result forced to `0`).
- `CONTROL_WIRE_SHORT`: error emitted when two control outputs share the same control net.
- `ZERO_RESISTANCE` / `NEGATIVE_RESISTANCE` / `INVALID_INDUCTANCE` / `INVALID_CAPACITANCE` / `INVALID_PASSIVE_VALUE`: compile-mode DRC checks on parsed `LK` passive values.
- `DUPLICATE_COMPONENT_NAME`: warning when two components in the same domain share a name.
- Unknown top-level keys in `gecko_create_circuit` (e.g. `couplings` instead of `coupled_inductors`) and unknown component parameters emit warnings instead of being silently ignored.

---

## Scripting Reference

See the `gecko://reference/script-blocks` resource — it is the authoritative manual for the `ScriptBlockCalculator` language (input/output arrays `xIN[]`/`yOUT[]`, simulation variables `t`/`dt`, persistent `static_variables`, `for`/`while`/`break`/`continue` loops with a 10,000-iteration safety cap, 1D arrays `double[] a = {...};` / `new double[N]` with `.length`, math functions, and divide-guard/windup safety rules).

## Python SDK (`geckopy`) & REST Transport

The `geckopy` package provides two transports sharing strict finite `> 0` timeout validation defaulting to `DEFAULT_RPC_TIMEOUT = 60.0`:

- **`GeckoClient`** — manages `gecko-mcp.jar` over JSON-RPC 2.0 `stdio` (used by `geckopy.Circuit`, `server_status()`, `reload_server()`).
- **`GeckoRestClient`** — zero-dependency stdlib HTTP client for `gecko-rest-api` (`health()`, `list_simulations()`, `create_simulation()`, `get_simulation()`, `get_waveforms_binary()` with native `GCKW` v1 decoding via `decode_gckw_frame()`). HTTP 4xx/5xx responses (including RFC-7807 `application/problem+json`) raise `GeckoRestError`.

Both the MCP engine and REST API support the composite L-stable **`SOLVER_TRBDF2`** solver (alias `tr-bdf2` / `trbdf2` / `3`) alongside Backward Euler, Trapezoidal, and Gear-Shichman.

## Security & Concurrency

- The server is a plain stdio process: it only touches files under the resolved workspace root (`GECKO_HOME` environment variable or the current working directory).
- Each simulation instantiates an isolated `HeadlessSimulationEngine`, allowing parallel `gecko_sweep` and `gecko_bode_sweep` runs via Java virtual threads.
- Script blocks are interpreted by the built-in sandboxed calculator; native C blocks (`typ 88`) load only the library path explicitly configured on the block.
