# Reference C99 Dual-Rate PMSM FOC Controller (`NativeC`)

Portable C99 firmware-in-the-loop (Software-in-the-Loop / SIL) example implementing the GeckoCIRCUITS `gecko_c_block.h` ABI with both:

- `gecko_slow_step()` — outer **speed PI loop** (e.g., 1 kHz, runs **before** `gecko_step()` on shared ticks)
- `gecko_step()` — inner **FOC current PI + SVPWM** loop (e.g., 10–20 kHz, PWM-synced)
- Supports **Sensored (ABZ encoder)** (`xIN[7] = 0`) and **Sensorless (active-flux PLL observer)** (`xIN[7] = 1`)

## Build

- **Windows (PowerShell):** `./build.ps1`
- **Linux / macOS:** `./build.sh`
- **CMake:** `cmake -S . -B build && cmake --build build`
