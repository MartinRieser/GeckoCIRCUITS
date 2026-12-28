/*
 * gecko_c_block.h — interface contract for GeckoCIRCUITS NativeC blocks (typ 88).
 *
 * Implement this contract in C or C++ and build it as a host shared library
 * (Windows: .dll, Linux: .so, macOS: .dylib/.jnilib) with your own toolchain —
 * ideally the same one that builds your real microcontroller firmware, so the
 * simulation exercises the same control code you will flash to the device.
 *
 * GeckoCIRCUITS loads the library and calls, per simulation timestep:
 *
 *   gecko_step(xIN, n_in, yOUT, n_out, t, dt)
 *
 * with xIN[0..n_in-1] holding the block input signals and yOUT[0..n_out-1]
 * carrying the block output signals back into the simulation.
 *
 * C++ is fully supported: keep the three hooks extern "C" (the guard below
 * does this for you) and implement them in any C++ style you like. Exceptions
 * must NOT cross the boundary — catch them inside your hooks and write
 * fallback outputs.
 *
 * Build example (Windows / MSVC):
 *   cl /LD my_control.cpp /Fe:my_control.dll
 * (Linux):
 *   gcc -shared -fPIC -o my_control.so my_control.c
 * (macOS):
 *   clang -shared -fPIC -o my_control.dylib my_control.cpp
 */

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

/*
 * Optional. Called once when a simulation run starts. Use it to reset
 * controller state (integral terms, filters, counters) so every simulation
 * run begins from a defined power-on state.
 */
GECKO_EXPORT void gecko_init(void);

/*
 * Required. Called once per simulation timestep.
 *
 *   xIN   input signal values, xIN[0] .. xIN[n_in-1]
 *   n_in  number of inputs (block's anzXIN)
 *   yOUT  output signal values to write, yOUT[0] .. yOUT[n_out-1]
 *   n_out number of outputs (block's anzYOUT)
 *   t     current simulation time in seconds
 *   dt    simulation timestep in seconds
 *
 * Keep this function fast and deterministic: it runs at every timestep.
 * Never block, never spawn threads that outlive the call, and do not call
 * back into GeckoCIRCUITS.
 */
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

/*
 * Optional. Called once when the simulation run ends. Release any resources
 * your implementation allocated.
 */
GECKO_EXPORT void gecko_deinit(void);

/*
 * Optional runtime parameter interface (per-run overrides).
 *
 * A NativeC block can expose named scalar parameters (for example controller
 * gains or configuration values) so a simulation can override them at run
 * time without rebuilding the library:
 *
 *   ComponentName.paramName = value
 *
 * GeckoCIRCUITS loads the library, calls gecko_param_set() for every
 * requested override, and then calls gecko_init(). That ordering lets
 * gecko_init() derive or reset state from the overridden values. Overrides
 * are applied once per simulation run on the simulation thread, never inside
 * gecko_step(), so setters may allocate or take locks.
 *
 * Parameter names must be unique C identifiers ([A-Za-z_][A-Za-z0-9_]*).
 * Values are finite doubles. Overrides are applied in ascending name order.
 *
 * gecko_param_count: return the number of exposed parameters (0 if none).
 * gecko_param_name:  return the NUL-terminated name for index 0..count-1, or
 *                    NULL for an out-of-range index; the pointer must remain
 *                    valid for the lifetime of the library.
 * gecko_param_set:   update parameter `name` to `value`.
 *                    return >0 if applied, 0 if `name` is unknown, <0 on error.
 *
 * If gecko_param_set is not exported, GeckoCIRCUITS rejects all override
 * requests for the block and reports them as unmatched/warnings.
 */
GECKO_EXPORT int gecko_param_count(void);
GECKO_EXPORT const char* gecko_param_name(int index);
GECKO_EXPORT int gecko_param_set(const char* name, double value);

#ifdef __cplusplus
} /* extern "C" */
#endif

#endif /* GECKO_C_BLOCK_H */
