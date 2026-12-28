# NativeC Pin-to-Header Contract & Dual-Rate SIL ABI

This document defines the C/C++ ABI and pin-to-header macro naming conventions
for GeckoCIRCUITS `C_NATIVE_C_FUNCTION` (type `88`) Software-in-the-Loop (SIL)
blocks, preparing the contract for the Phase 6 **C Header Generator** helper tool.

## 1. Exported Library Symbols (`gecko_c_block.h`)

| Symbol | Required | Signature | Purpose |
| :--- | :---: | :--- | :--- |
| `gecko_init` | Optional | `void gecko_init(void)` | Called once at simulation start (fresh library copy gives C statics a clean power-on reset). |
| `gecko_step` | **Yes** | `void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_isr)` | Fast control ISR callback. Receives the actual elapsed interval `dt_isr` since the previous fast call. |
| `gecko_slow_step` | Optional | `void gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow)` | Slow outer-loop task (e.g., 1 kHz speed/torque PI). Receives the actual elapsed interval `dt_slow`. |
| `gecko_deinit` | Optional | `void gecko_deinit(void)` | Called once when the simulation completes or aborts. |
| `gecko_param_set` | Optional | `int gecko_param_set(const char* name, double value)` | Applies a runtime parameter override before `gecko_init`; returns `>0` applied, `0` unknown name, `<0` error. |
| `gecko_param_count` | Optional | `int gecko_param_count(void)` | Number of exposed runtime parameters (for diagnostics/discovery). |
| `gecko_param_name` | Optional | `const char* gecko_param_name(int index)` | NUL-terminated name for `0 <= index < count`, or `NULL`. |

Runtime overrides use `ComponentName.paramName = value` in simulation parameter
overrides. Names must be valid C identifiers; overrides are applied in ascending
name order after loading the library and before `gecko_init()`. Unknown names,
missing `gecko_param_set`, and load failures are surfaced as
`NATIVEC_OVERRIDE_ERROR` warnings and unmatched-override metadata.

## 2. Multi-Rate Scheduling & Execution Order

- **Fast ISR (`execMode`):**
  - `0` (`Every Step`): calls `gecko_step` on every MNA solver step (`dt_isr = dt`).
  - `1` (`Fixed Frequency`): calls `gecko_step` at `ctrlFreqHz` (`dt_isr ≈ 1 / ctrlFreqHz`).
  - `2` (`External Trigger`): triggers on rising edges of the **last input pin** `xIN[n_in - 1]` (typically wired from `CTRL_PWM_3PH.adc_trig`), divided by `triggerDivider` (`N = 1, 2, 3, ...`).
- **Pipeline Delay (`pipelineDelaySteps`):**
  - `0`: newly computed `yOUT` is visible on the same tick.
  - `1`: `yOUT` holds the previous ISR's result until the next fast trigger (emulates real microcontroller shadow-register transport delay).
- **Slow Task (`slowTaskMode`):**
  - `0` (`Disabled`): `gecko_slow_step` is not invoked.
  - `1` (`Fixed Frequency`): invokes `gecko_slow_step` at `slowFreqHz`.
  - `2` (`Divider M of Fast ISR`): invokes `gecko_slow_step` once every `M` fast ISR calls (`slowDividerM`).
- **Shared-Tick Ordering:** Whenever `gecko_slow_step` and `gecko_step` are both due on the same simulation tick, **`gecko_slow_step` always runs before `gecko_step`** so updated outer-loop references (such as `iq_ref`, `id_ref`) take effect immediately in the fast current loop.

## 3. Pin-to-Header Macro Naming Conventions

When the Phase 6 C Header Generator emits `<block_name>_pins.h` from a schematic's
connected terminal labels, it follows these deterministic rules:

1. Header guard: `<UPPER_BLOCK_NAME>_PINS_H`.
2. Pin count macros:
   - `#define GECKO_NUM_INPUTS  <n_in>`
   - `#define GECKO_NUM_OUTPUTS <n_out>`
3. Input / output index macros:
   - Sanitize each terminal label by uppercasing and replacing non-alphanumeric characters with `_` (collapsing repeats, stripping leading/trailing `_`).
   - Emit `#define GECKO_IN_<LABEL>  <i>` for `0 <= i < n_in`.
   - Emit `#define GECKO_OUT_<LABEL> <j>` for `0 <= j < n_out`.
   - Unlabeled pins fall back to `GECKO_IN_PIN<i>` / `GECKO_OUT_PIN<j>`.
   - Duplicate sanitized labels append `_<i>` / `_<j>` to remain unique.
4. Optional trigger marker:
   - When `execMode == 2` (`External Trigger`), emit `#define GECKO_TRIGGER_IN_INDEX (GECKO_NUM_INPUTS - 1)`.

### Example Generated Header (`examples/nativec/pmsm_foc_c/`)

```c
#ifndef FOC_PINS_H
#define FOC_PINS_H

#define GECKO_NUM_INPUTS       9
#define GECKO_NUM_OUTPUTS      7

#define GECKO_IN_IA_M          0
#define GECKO_IN_IB_M          1
#define GECKO_IN_IC_M          2
#define GECKO_IN_VDC_M         3
#define GECKO_IN_N_REF         4
#define GECKO_IN_TH_M          5
#define GECKO_IN_W_M           6
#define GECKO_IN_MODE          7
#define GECKO_IN_ADC_TRIG      8
#define GECKO_TRIGGER_IN_INDEX (GECKO_NUM_INPUTS - 1)

#define GECKO_OUT_D_U          0
#define GECKO_OUT_D_V          1
#define GECKO_OUT_D_W          2
#define GECKO_OUT_TH_EST       3
#define GECKO_OUT_IQ_REF       4
#define GECKO_OUT_SLOW_CNT     5
#define GECKO_OUT_FAST_CNT     6

#endif /* FOC_PINS_H */
```
