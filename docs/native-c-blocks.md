# NativeC Blocks — C/C++ Software-in-the-Loop (SIL)

The **C Library Block** (control block, typ 88) lets you run your real
microcontroller control code inside a GeckoCIRCUITS simulation *before* flashing
it to the device. You write the control algorithm in C or C++, build it as a
host shared library with your own toolchain (the same one that targets your
MCU), and the simulation calls it once per timestep — exactly like the control
ISR on the real hardware.

GeckoCIRCUITS **never compiles C for you** and never needs a C compiler: it
only *loads* the shared library you built. That keeps the toolchain ownership
where it belongs — with your firmware project.

---

## The interface contract

The repository ships the header [`gecko_c_block.h`](https://github.com/MartinRieser/GeckoCIRCUITS/blob/main/backend/gecko-simulation-core/src/main/resources/gecko/nativec/gecko_c_block.h)
(it is also copied into every desktop installation under `engine/gecko_c_block.h`).
Include it in your project; it provides the `GECKO_EXPORT` macro and the
`extern "C"` guards so the same file works from C and C++.

You implement up to four core functions plus the optional runtime parameter
interface:

| Function | Required | Called |
|----------|----------|--------|
| `gecko_init(void)` | optional | once when a simulation run starts — reset controller state |
| `gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt)` | **yes** | fast control ISR (every step, fixed Hz, or external PWM/ADC trigger) |
| `gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow)` | optional | slow outer-loop task (disabled, fixed Hz, or divider `M` of fast ISR) |
| `gecko_deinit(void)` | optional | once when the simulation run ends |
| `gecko_param_set(const char* name, double value)` | optional | once per requested runtime override, **before** `gecko_init` |
| `gecko_param_count(void)` | optional | discovery: number of exposed runtime parameters |
| `gecko_param_name(int index)` | optional | discovery: name of parameter `index` (`NULL` if out of range) |

`xIN[0..n_in-1]` carries the block's input signals, `yOUT[0..n_out-1]` is where
you write the outputs; `t` is the simulation time and `dt` the timestep, both
in seconds.

**Full header** (copy this as `gecko_c_block.h` if you don't have the
repository or installation at hand):

```c
#ifndef GECKO_C_BLOCK_H
#define GECKO_C_BLOCK_H

/*
 * This header exists to build the library, so exports are unconditional on
 * Windows (dllexport). Never dllimport: users define these functions here.
 */
#if defined(_WIN32)
  #define GECKO_EXPORT __declspec(dllexport)
#else
  #define GECKO_EXPORT __attribute__((visibility("default")))
#endif

#ifdef __cplusplus
extern "C" {
#endif

GECKO_EXPORT void gecko_init(void);

GECKO_EXPORT void gecko_step(const double* xIN, int n_in,
                             double* yOUT, int n_out,
                             double t, double dt);

/*
 * Optional. Slow outer-loop control task (e.g. speed PI / state machine).
 * Configured via slowTaskMode (Fixed Hz or Divider M of fast ISR).
 * When both gecko_slow_step and gecko_step fire on the same tick,
 * gecko_slow_step runs BEFORE gecko_step so updated references take effect
 * immediately in the fast loop.
 */
GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in,
                                  double* yOUT, int n_out,
                                  double t, double dt_slow);

GECKO_EXPORT void gecko_deinit(void);

/*
 * Optional runtime parameter overrides (see "Runtime parameter overrides").
 * gecko_param_set returns >0 if applied, 0 if the name is unknown, <0 on error.
 */
GECKO_EXPORT int gecko_param_count(void);
GECKO_EXPORT const char* gecko_param_name(int index);
GECKO_EXPORT int gecko_param_set(const char* name, double value);

#ifdef __cplusplus
}
#endif

#endif /* GECKO_C_BLOCK_H */
```

## C example

```c
#include "gecko_c_block.h"

static double integral = 0.0;   /* statics persist across timesteps */

void gecko_init(void) {
    integral = 0.0;             /* power-on reset, called every run */
}

void gecko_step(const double* xIN, int n_in,
                double* yOUT, int n_out,
                double t, double dt) {
    integral += xIN[0] * dt;
    if (n_out > 0) yOUT[0] = integral;
}

void gecko_deinit(void) { }
```

## C++ example

C++ is fully supported: the boundary is a C ABI, everything behind it can be
classes, templates and STL. Three rules:

1. Keep the hooks `extern "C"` (the header's guard handles it).
2. Never let an exception escape `gecko_step` — catch it and write fallback
   outputs. An exception crossing the boundary is undefined behavior.
3. C++ globals/statics construct at library load — with GeckoCIRCUITS loading
   a fresh copy of your library per simulation run, they construct exactly
   once per run: power-on-reset semantics like the real device.

```cpp
#include "gecko_c_block.h"
#include <algorithm>

namespace {
class PiController {
public:
    void reset() { integral_ = 0.0; }
    double step(double error, double dt) {
        integral_ = std::clamp(integral_ + error * dt, -100.0, 100.0);
        return kp_ * error + ki_ * integral_;
    }
private:
    double kp_ = 0.5, ki_ = 40.0, integral_ = 0.0;
};
PiController ctrl;   // constructs fresh per simulation run
}

extern "C" GECKO_EXPORT void gecko_init(void) { ctrl.reset(); }

extern "C" GECKO_EXPORT void gecko_step(const double* xIN, int n_in,
                                        double* yOUT, int n_out,
                                        double t, double dt) {
    try {
        if (n_out > 0) yOUT[0] = ctrl.step(n_in > 0 ? xIN[0] : 0.0, dt);
    } catch (...) {
        if (n_out > 0) yOUT[0] = 0.0;   // never throw across the boundary
    }
}

extern "C" GECKO_EXPORT void gecko_deinit(void) { }
```

## Building the library

| Toolchain | Command |
|-----------|---------|
| MSVC | `cl /LD /EHsc my_control.cpp /Fe:my_control.dll` |
| MinGW gcc | `gcc -shared -fPIC -o my_control.dll my_control.c` |
| g++ (C++) | `g++ -shared -fPIC -o my_control.dll my_control.cpp` |
| Linux gcc/clang | `gcc -shared -fPIC -o my_control.so my_control.c` |
| macOS clang++ | `clang++ -shared -fPIC -o my_control.dylib my_control.cpp` |

On Windows the file must be 64-bit to match the application. If your firmware
is C++, compile the *same* control source files you target the MCU with —
only the hardware-access layer is replaced by the three exported functions.

## Using the block in the editor

1. Open the **control palette** and place a **C Library Block (NativeC)**
   (the palette entry `C_NATIVE_C_FUNCTION`, typ 88).
2. In the properties panel set **Inputs** and **Outputs** — these are the
   `n_in` / `n_out` your `gecko_step` expects — and select the library:
   in the desktop app or with an explicit **Library Path** (absolute or relative
   to the circuit file), or in browser mode using **Attach…** (or the
   `NATIVEC_NO_LIBRARY` Diagnostics quick-fix) to upload the compiled file.
3. Wire the inputs to probes/signal sources and the outputs to gates or
   scopes, exactly like a script block.
4. Run the simulation.

Behavior details worth knowing:

- **Per-run power-on reset**: each run loads a fresh copy of your library, so
  C/C++ statics (and anything constructed at load time) restart from zero —
  matching device power-on.
- **Rebuild freely**: your original `.dll`/`.so` is never locked. Recompile
  the firmware and simply run again; the next run picks up the new build.
- **Validation**: the DRC validator flags blocks with no library configured
  (`NATIVEC_NO_LIBRARY`).

## Troubleshooting

| Symptom | Cause / fix |
|---------|-------------|
| Outputs stay constant, engine log shows "cannot load ..." | Library path wrong, or a dependency of your library is missing (e.g. built for the wrong architecture — must be 64-bit) |
| "required symbol gecko_step not found" | Functions not exported (Windows: add `GECKO_EXPORT` / `__declspec(dllexport)`), or C++ symbols without `extern "C"` |
| Simulation crashes at step | An exception escaped `gecko_step` — wrap the body in `try/catch` (C++) and never `throw` across the boundary |
| Outputs frozen after a change | The library failed to load *this* run — check the engine log
  (`%LOCALAPPDATA%\com.geckocircuits.desktop\logs\engine\` on Windows) |

Engine logs are described in the [Desktop App guide](desktop-app.md).

## Runtime parameter overrides

NativeC blocks expose named scalar parameters so simulations and parameter
sweeps can override them without rebuilding the shared library, mirroring
Script-block variables (`CTRL_MCU.<var>`):

```
CTRL_MCU.cfg_dir = -1.0
```

- **Naming**: parameter names must be unique C identifiers
  (`[A-Za-z_][A-Za-z0-9_]*`). Values must be finite. Overrides are applied in
  ascending parameter-name order.
- **Timing**: GeckoCIRCUITS loads the library, calls `gecko_param_set(name,
  value)` for each requested override, and only then calls `gecko_init()`.
  Reset or derive controller state inside `gecko_init()` so it sees the
  overridden values.
- **Return codes**: `gecko_param_set` returns `> 0` when applied, `0` for an
  unknown name, and `< 0` on error.
- **Validation**: unknown names, missing `gecko_param_set`, invalid names, or
  a failed library load are reported as `NATIVEC_OVERRIDE_ERROR` warnings and
  reclassified into `parameterOverridesUnmatched` metadata (and the usual
  unmatched-override warning). There is no silent "applied".
- **Existing keys**: numeric component configuration keys (`execMode`,
  `ctrlFreqHz`, `triggerDivider`, `pipelineDelaySteps`, `slowTaskMode`,
  `slowFreqHz`, `slowDividerM`, `anzXIN`, `anzYOUT`) are still overridden
  directly as component parameters and take precedence over a library parameter
  of the same name. String metadata keys (`libraryPath`, `nativeCLibrary`,
  `nativeCLibraries`, `blockConfig`, `sourceCode`, `staticCode`,
  `staticVariables`, `importCode`), non-identifiers, and internal
  `nativeCParam.`/`scriptVar.` prefixes are rejected as unmatched.

Example:

```c
#include <string.h>
#include "gecko_c_block.h"

static double kp = 0.5;
static double integral = 0.0;

int gecko_param_count(void) { return 1; }
const char* gecko_param_name(int index) {
    return index == 0 ? "kp" : 0;
}
int gecko_param_set(const char* name, double value) {
    if (strcmp(name, "kp") == 0) { kp = value; return 1; }
    return 0;
}

void gecko_init(void) { integral = 0.0; }   /* runs after overrides */

void gecko_step(const double* xIN, int n_in,
                double* yOUT, int n_out, double t, double dt) {
    integral += xIN[0] * dt;
    if (n_out > 0) yOUT[0] = kp * xIN[0] + integral;
}
```

`gecko_param_count`/`gecko_param_name` let GeckoCIRCUITS list available names
in diagnostics (for example when an override name is unknown); they are
optional when only `gecko_param_set` is implemented.

## Dual-Rate ISR Scheduling & PWM-Synchronized Triggering

The NativeC block supports realistic microcontroller scheduling without extra glue logic:

- **Fast ISR (`gecko_step`) execution mode (`execMode`)**:
  - `0` **Every Step**: executes on every simulation timestep `dt`.
  - `1` **Fixed Frequency**: executes at a configured control rate `f_isr` [Hz].
  - `2` **External Trigger**: executes on rising edges of the last input pin (`adc_trig` from `CTRL_PWM_3PH`), with optional `triggerDivider` (every `N` PWM periods) and `pipelineDelaySteps` (ADC/DMA/shadow-register latency).
- **Slow outer loop (`gecko_slow_step`) scheduling (`slowTaskMode`)**:
  - `0` **Disabled**: only `gecko_step` is invoked.
  - `1` **Fixed Hz**: executes at a configured outer-loop rate `f_slow` [Hz].
  - `2` **Divider `M`**: executes every `M` invocations of the fast ISR.
- **Shared-tick ordering**: whenever both `gecko_slow_step` and `gecko_step` fire on the same tick, `gecko_slow_step` executes **immediately before** `gecko_step` so updated speed/torque references take effect in the same fast control cycle.

## C Header Generator & Reference Test Fixture

- Use the **Generate .h...** button in the NativeC properties panel to export a deterministic `*_pins.h` header and C99 starter skeleton matching the block's exact input/output pin counts and trigger index. See the [header generator contract](api/nativec-header-contract.md).
- For a C99 PMSM field-oriented control (FOC) reference test fixture with dual-rate speed/current loops, see [`backend/gecko-simulation-core/src/test/resources/gecko/nativec/pmsm_foc.c`](https://github.com/MartinRieser/GeckoCIRCUITS/blob/main/backend/gecko-simulation-core/src/test/resources/gecko/nativec/pmsm_foc.c) (exercised by [`PmsmSilIntegrationTest.java`](https://github.com/MartinRieser/GeckoCIRCUITS/blob/main/backend/gecko-simulation-core/src/test/java/gecko/core/machine/PmsmSilIntegrationTest.java)).

## Security & MCP notes

- The bundled MCP server can **inspect, validate, export, and simulate**
  circuits that contain C library blocks, but it deliberately **cannot create
  or modify** them — prompt-injection into native code is excluded by design.
  Place and configure the block in the GUI.
- Your library runs in-process with the simulation: only load libraries you
  built yourself.
