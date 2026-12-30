# Implementation Plan & Architecture: Electric Motors, Mechanical Loads & Embedded C Software-in-the-Loop (SIL)

**Date:** 2026-12-24  
**Status:** Completed (Phases 1–6 Implemented & Verified; Optional `T4.4` & `T6.4` Deferred)  
**Scope:** Implement realistic, MNA-coupled electric machines — **PMSM / IPMSM / BLDC** (starting motor), **SynRM & Wound-Rotor Synchronous** (without PM), **Asynchronous / Induction Motors**, and **Universal / Brushed DC Motors** — paired with a composable **Mechanical Load Suite** (*Fan*, *Water Pump*, *Heat Pump Compressor*, *Washing Machine Drum*, *Automotive / EV Traction*) and a microcontroller-realistic **Embedded C Software-in-the-Loop (SIL)** pipeline (`C_NATIVE_C_FUNCTION` [88], `CTRL_PWM_3PH`, `CTRL_INV_AVG`, `CTRL_ADC_SENSOR`, `CTRL_ENCODER`) supporting dual-rate C callbacks (`gecko_step` + optional `gecko_slow_step`), configurable PWM-synchronized ADC sampling phase, control-task rate dividers, and both **sensored** (incremental ABZ encoder, Hall, absolute/resolver) and **sensorless** motor control.

> **Relationship to Previous Work:** This initiative is the dedicated follow-up deferred by [`multi-domain-components-plan.md`](multi-domain-components-plan.md) for electric machine types `14`, `15`, `16`, `17`, `18`, `20`, `21`, and `51`, and follows the same multi-domain runtime pattern, UX standards, and 3-tier verification rigor.

---

## Status Dashboard

| Phase | Scope / Deliverables | Status | Progress | Verification Gate |
| :--- | :--- | :--- | :--- | :--- |
| **Phase 1** | Core `gecko.core.machine` framework + **PMSM (`LK_MOTOR_PMSM` [15])** + PWM/ADC-synced `NativeC` (dual-rate), `CTRL_INV_AVG` & `CTRL_ENCODER` | `DONE` | `12 / 12` | RL step, back-EMF/BLDC, saturation, energy balance, PWM/slow-task timing, aliasing-free encoder, `CTRL_INV_AVG` parity, C-DLL FOC |
| **Phase 2** | **Mechanical Load Suite** (Fan, Water Pump, Heat Pump Compressor, Washing Machine Drum, EV Traction) + single-shunt dual sampling | `DONE` | `7 / 7` | Torque-speed curves, check-valve knee, compressor harmonic FFT, drum unbalance, EV regen, dual-sample triggers |
| **Phase 3** | **Synchronous Motors Without PM** (SynRM mode + Wound-Rotor EESM `LK_MOTOR_SMSALIENT` [16], `LK_MOTOR_SMROUND` [17]) | `DONE` | `5 / 5` | Reluctance torque, saturation knee, V-curves, pull-out torque, damper transients |
| **Phase 4** | **Asynchronous / Induction Motors** (`LK_MOTOR_IMA` [18], `LK_MOTOR_IMC` [20], `LK_MOTOR_IMSAT` [21], opt. 1-ph) | `DONE` | `5 / 6` (`T4.4` deferred) | No-load magnetizing current, locked-rotor, Steinmetz slip-torque, `motulator` IM match |
| **Phase 5** | **Universal & Brushed DC Motors** (`LK_MOTOR` [14], `LK_MOTOR_PERM` [51], Universal AC/DC series mode) | `DONE` | `5 / 5` | DC speed-torque droop, nonlinear B–H saturation, AC 50/60 Hz + TRIAC phase-angle control |
| **Phase 6** | **Tooling & Extended Realism** (FEM import wizard, C Header Generator, multi-node thermal presets, pure block-diagram FOC/DC, optional FMI bridge) | `DONE` | `4 / 5` (`T6.4` deferred) | FEM map validation, generated header compile check, thermal fault flags, pure block-diagram control |
| **Phase 7** | **Inverter Realism, Ergonomics & Learning UX** (cycle-breaking, PWM polarity, native `CTRL_FLUX_OBSERVER`, `CTRL_GOTO`/`CTRL_FROM`, dead-time DRC, per-tab zoom window, MCP duration defaults) | `DONE` | `7 / 7` | Observer tracking, cycle-free ADC trigger, GOTO/FROM alias & DRC, zoom round-trip, zero-script 6-switch example |
| **Cross-Verification** | Classic `.ipes` regression, `scipy`/`motulator` benchmarks, Tier 3 plausibility gates | `DONE` | `3 / 3` | `< 1%` analytical & reference RMSE, 0 plausibility failures |

### Settled Architecture Decisions

| Design Topic | Settled Choice |
| :--- | :--- |
| **Mechanical coupling** | **Hybrid:** built-in load preset on motor + name-based coupling for `CTRL_ENCODER`, Scope, and optional external Load block (preserves 3-pin classic `.ipes` compatibility). |
| **3-phase terminals** | **3-pin Floating Star (`U, V, W`)** default + internal **Delta** option + optional 4th **Neutral pin (`N`)** toggle when zero-sequence current is needed. |
| **Inductance & saturation** | **Flux-linkage state core $(\psi_d, \psi_q)$ from Phase 1** supporting $L_d = L_q$, $L_d \neq L_q$, and current-dependent $L(i)$ via 3 modes: `Linear`, `Parametric Saturation` (with cross-coupling), and `2D CSV LUT`. |
| **Back-EMF & harmonics** | **Unified mode on `LK_MOTOR_PMSM`:** `Sinusoidal` (default), `Trapezoidal 120° (BLDC)`, or `Custom Harmonics` (5th/7th + optional cogging torque). |
| **Core losses & friction** | Optional $R_c$ / Steinmetz core loss and Coulomb+viscous friction ($T_c \tanh(\omega/\omega_\varepsilon) + B\omega$) in the core framework from Phase 1, defaulting to **off** ($R_c = \infty, T_c = 0$) for classic `.ipes` parity. |
| **Thermal coupling** | Wired from Phase 1: expose `P_cu`/`P_fe` losses + $R_s(T)$, $R_r(T)$, $\psi_m(T)$ formulas; constant $T_{\text{ref}}$ unless coupled to `TH_*` thermal network or temperature input. |
| **Inverter fidelity vs. speed** | Support **both** full 6-switch IGBT/MOSFET inverter (`dt ~ 0.5–2 µs`) **and** optional Average-Value 3-Phase Inverter (`CTRL_INV_AVG`, `dt ~ 20–100 µs`) using the exact same C DLL. |
| **ADC / PWM sampling** | Phase 1: single configurable phase (`Valley`, `Peak`, `Valley & Peak`, `Custom`) + divider `every N PWM periods` (2/3-shunt). Phase 2 adds dynamic dual-sample single-shunt DC-link reconstruction. |
| **Embedded C SIL ABI** | Keep `gecko_c_block.h` (future C Header Generator helper tool for typed signal names) + add optional `gecko_slow_step(xIN, n_in, yOUT, n_out, t, dt_slow)` firing **before** `gecko_step` on shared ticks (configured via Fixed Hz or Divider $M$ of fast ISR). |
| **Encoder anti-aliasing** | Analytical exact unwrapped quadrature counter from $\theta_m$ (never misses pulses even at `dt = 50 µs` in average-inverter mode) + true `A/B/Z` waveforms when `dt` resolves edges. |
| **Rotor lock / stall test** | Built into `MechanicalShaftRuntime` (shared across all motor types): `Unlocked` (default), `Always Locked at Angle` (mechanical or electrical degrees, e.g. `0°` d-axis / `90°` q-axis / custom for open-loop current tuning, IPD/HFI, and encoder zero-alignment), `Lock at Time (t_lock)` (mid-run jam at current angle), and `External Signal` (`rotor_lock > 0.5`), with optional finite brake holding torque $T_{\text{hold}}$ (rigid lock when $T_{\text{hold}} = \infty$). |
| **Local verification tools** | MinGW64 `gcc`, `cmake`, `mvn`, and Python 3.13 (`numpy`, `scipy`) confirmed available locally; `motulator` optional when installed. |

---

## 1. Existing Codebase Assets & Open-Source Strategy

### 1.1 Existing Assets in GeckoCIRCUITS

| Layer | Existing Asset | How We Reuse It |
| :--- | :--- | :--- |
| **Embedded C SIL** | `C_NATIVE_C_FUNCTION` (typ `88`), `CLibraryCalculator.java`, `backend/gecko-simulation-core/src/main/resources/gecko/nativec/gecko_c_block.h` | Java FFM API host shared library loader (`.dll`/`.so`/`.dylib`) with per-run temp copy (power-on reset for C statics, unlocked rebuilds). Extend with ISR rate divider & trigger pin. |
| **Control & Math** | `ClarkeTransform`, `ParkTransform`, `SpaceVectorSector`, `PmsmControlCalculator`, `PmsmModulatorCalculator`, `DeadTimeCalculator`, `SampleHoldCalculator`, `ScriptBlockCalculator` | Reuse directly for built-in control blocks, unit-test baselines, and classic `.ipes` compatibility. |
| **Multi-Domain Core** | `HeadlessSimulationEngine.java` (`thermalCouplings`, `magneticRuntimes`), `NetlistBuilder.java` (macro-expansion pattern used by `LK_OPV1`, `LK_LISN`, `TH_MODUL`), `DomainCoupler.java` | Mirror exact lifecycle, registration, and virtual-signal exposure pattern for `machineRuntimes`. |
| **Machine Type IDs** | `CircuitTypCore.java` & `frontend/src/model/componentSchema.ts` | Enabled and headless-executable: `LK_MOTOR` (`14`), `LK_MOTOR_PMSM` (`15`), `LK_MOTOR_SMSALIENT` (`16`), `LK_MOTOR_SMROUND` (`17`), `LK_MOTOR_IMA` (`18`), `LK_MOTOR_IMC` (`20`), `LK_MOTOR_IMSAT` (`21`), `LK_MOTOR_PERM` (`51`), plus `LK_INV_AVG` (`53`). |
| **Classic Reference Code** | Archived git tag `classic-v1.0-final` (`AbstractMotor`, `AbstractThreePhaseMotor`, `MotorPMSM`, `MotorSmSalient`, `MotorSmRound`, `MotorInductionMachine`, `MotorImCage`, `MotorImSat`, `MotorDC`, `MotorPermanent`) | Reference for exact `.ipes` parameter slot indices, terminal coordinates, and benchmark comparison (while upgrading the electrical coupling method). |
| **Classic `.ipes` Benchmarks** | `resources/articles/ipes_files/dq_control_pmsm.ipes` (typ `15`)<br>`resources/tutorials/8xx_advanced_topics/802_motor_drives_pmsm/indirect_matrix_java_with_PMSM_control.ipes` (typ `15`)<br>`resources/tutorials/8xx_advanced_topics/802_motor_drives_pmsm/sparseMatrix_java_with_PMSM_control.ipes` (typ `15`)<br>`resources/tutorials/7xx_scripting_automation/704_java_blocks/JavaBlockPMSM.ipes` | Regression & cross-verification circuits ensuring classic files load and match expected physical behavior. |

### 1.2 Open-Source Reuse vs. Native Design Decision

| Option | Pros | Cons / Limitations for GeckoCIRCUITS | Decision |
| :--- | :--- | :--- | :--- |
| **Native Java `gecko.core.machine`** | Direct MNA companion stamping inside the diode/switching iteration loop; zero native runtime dependency; sub-microsecond step speed; seamless `.ipes` compatibility. | Machine ODEs must be implemented and tested (~150–300 LOC per machine family). | **Adopt as the core motor & load engine.** |
| **Modelica Standard Library (`Modelica.Electrical.Machines`, BSD-3-Clause)** | Industry-standard, peer-reviewed space-phasor equations for IM, PMSM, SM, DC, saturation, and core losses. | Modelica code cannot execute directly inside Gecko's Java MNA inner loop. | **Reuse as the mathematical & sign-convention blueprint.** |
| **`motulator` (Aalto Univ., MIT) / `gym-electric-motor` (UPB-LEA, MIT) / `scipy`** | Independent, battle-tested Python motor-drive simulators. | Python-only; not coupled to Gecko's MNA circuit solver. | **Reuse as Tier-2 automated cross-verification benchmarks** (extending `scripts/verify_new_components.py`). |
| **FMI / FMU co-simulation (`FMI4j` + OpenModelica FMUs)** | Enables plugging in external thermodynamic, hydraulic, or full-vehicle plants. | 1-step co-simulation algebraic delay degrades dead-time / freewheeling MNA switching stability; high JNI overhead at microsecond `dt`; heavy toolchain dependency. | **Do not use for core motors.** Keep as an optional Phase 6 co-simulation bridge for external plants. |
| **C++ libraries (e.g., Zubax Dyshlo, Project Chrono)** | Fast native physics. | Breaks pure-Java `gecko-simulation-core` portability and cannot stamp directly into the Java MNA matrix. | **Skip for core.** |

---

## 2. Core Electro-Mechanical Architecture

### 2.1 Upgrading the Electrical Interface: Thevenin / Companion MNA Stamp

In `classic-v1.0-final`, three-phase motors (`AbstractThreePhaseMotor`) coupled to the circuit via two ideal controlled current sources (`_controlledAnchorSourceA` and `_controlledAnchorSourceC`) updated one step behind. That approach breaks down under realistic switching conditions:
- During **PWM dead-time** or **6-step BLDC floating phases**, ideal current sources fight open switches and induce artificial voltage spikes or diode chattering.
- During **TRIAC off-states** (universal motor), an ideal current source cannot cleanly drop to zero current.

Instead, every machine macro-expands in `NetlistBuilder.java` into a **Thevenin / Companion Electrical Interface**:

- **Three-phase AC machines (PMSM, SynRM, EESM, IM):** Macro-expand into three phase branches using a **3-pin Floating Star (`U, V, W`)** default, with an internal **Delta** connection option and an optional 4th **Neutral pin (`N`)** toggle when zero-sequence current must be modeled. Each branch contains real stator resistance $R_s$, a constant stamped base phase inductance $L_{\text{base}}$, and dynamic back-EMF / saliency / saturation voltage sources $e_a, e_b, e_c$ driven by a **flux-linkage state core** $(\psi_d, \psi_q)$:

  $$v_{abc} = R_s i_{abc} + L_{\text{base}} \frac{di_{abc}}{dt} + e_{abc}(\theta_e, \omega_e, \psi_d, \psi_q)$$

  Because $R_s$ and $L_{\text{base}}$ are stamped directly into the MNA matrix, dead-time freewheeling, discontinuous conduction, DC-link ripple, and single-phase faults emerge naturally from the circuit solver without re-factorizing the matrix at every rotor angle. The flux-linkage formulation natively supports $L_d = L_q$, $L_d \neq L_q$ (IPMSM/SynRM saliency), and current-dependent $L(i)$ saturation in three user modes: **`Linear`**, **`Parametric Saturation`** ($L_{d0}/L_{q0}$, $L_{\text{sat}}$, $I_{\text{knee}}$ + cross-coupling), and **`2D CSV LUT`** ($\psi_d(i_d, i_q), \psi_q(i_d, i_q)$ or $L_d/L_q$ map).
- **Brushed DC / Universal machines:** Two-terminal (or four-terminal for separate field excitation) series $R_{\text{eff}} + L_{\text{eff}}(i)$ + dynamic rotational EMF $e = k(\Phi(i))\,\omega_m$ + smoothed brush voltage drop $V_{\text{brush}}\tanh(i / i_\varepsilon)$.

### 2.2 Three-Layer Modular Separation (`gecko.core.machine`)

```text
[Power Electronics: Rectifier / DC-Link / Inverter / TRIAC]
          │  v_abc (or v_arm), i_abc (or i_arm)   [MNA Companion Stamp]
          ▼
┌──────────────────────────────┐     T_e, ω_m, θ_m     ┌───────────────────────────────┐
│  ElectricalMachineModel      │ ────────────────────► │  MechanicalShaftRuntime       │
│  (PMSM / SynRM / EESM / IM / │ ◄──────────────────── │  J·dω/dt = T_e - T_L - T_fric │
│   Universal / DC)            │        ω_m, θ_m       │  + Gearbox / Belt Ratio G     │
└──────────────┬───────────────┘                       └──────────────┬────────────────┘
               │ P_cu, P_fe (W)                                       │ T_L(ω_m, θ_m, t)
               ▼                                                      ▼
     [ThermalNetworkSolver]                                ┌──────────────────────────┐
     (R_s(T), R_r(T), Ψ_m(T))                              │ MechanicalLoadModel      │
                                                           │ (Fan, Pump, HeatPump,    │
                                                           │  Washer, EV, or Signal)  │
                                                           └──────────────────────────┘
```

1. **`ElectricalMachineModel`**: Owns flux-linkage states $(\psi_d, \psi_q)$, computes electromagnetic torque $T_e$, copper and optional core losses ($P_{\text{cu}}$, $P_{\text{fe}}$ via $R_c$ / Steinmetz, defaulting to off), exposes thermal scaling hooks ($R_s(T)$, $R_r(T)$, $\psi_m(T)$ defaulting to constant $T_{\text{ref}}$ unless coupled to `TH_*` or a temperature input), and updates companion source voltages $e_{abc}$. Sub-steps internally via trapezoidal/RK4 when needed for numerical stiffness.
2. **`MechanicalShaftRuntime`**: Shared shaft integrator handling moment of inertia $J$, Coulomb + viscous friction ($T_c \tanh(\omega/\omega_\varepsilon) + B\omega$, with $T_c = 0$ default for classic `.ipes` parity), gearbox/belt ratio $G$, efficiency $\eta_g$, rotor angle wrap/unwrap, and initial $(\omega_0, \theta_0)$. Also includes **Rotor Lock / Brake** kinematics: when locked, holds $\omega_m = 0$ and $\theta_m = \theta_{\text{lock}}$ (either a configured mechanical/electrical angle or the instantaneous angle captured at `t_lock` / external `rotor_lock` trigger), supports optional finite holding torque $T_{\text{hold}}$ (slips if $\lvert T_e \rvert > T_{\text{hold}}$), and reports reaction torque $T_{\text{load}} = T_e$ so $P_{\text{mech}} = 0$ and energy balance stays exact.
3. **`MechanicalLoadModel`**: Pure load torque interface `computeLoadTorque(omegaM, thetaM, t, dt, extSignal)` plus optional reflected inertia contribution $J_{\text{load}}$.

**Hybrid Schematic Coupling:** Every motor preserves its clean 3-pin electrical footprint (classic `.ipes` compatible) with a **built-in load preset** configured directly in Properties, plus **name-based coupling** (matching Gecko's existing probe and thermal coupling pattern) so `CTRL_ENCODER`, Scopes, optional external Mechanical Load blocks, and `TH_*` thermal elements attach cleanly by motor name.

### 2.3 Classic `.ipes` Parameter Slot & Terminal Compatibility

All parameter slots below are verified against `classic-v1.0-final` so legacy `.ipes` files parse cleanly without breaking existing schematics:

| Component | Type ID | Terminals (relative) | Key Classic `.ipes` Parameter Slots |
| :--- | :--- | :--- | :--- |
| **`LK_MOTOR_PMSM`** *(Phase 1)* | `15` | 3 pins: `(-2, 1)`, `(-2, 0)`, `(-2, -1)` (`U, V, W`) | `param7` = $\psi_m$ [Wb], `param8` = friction $B$ [N·m·s], `param9` = $J$ [kg·m²], `param10` = $T_L$ [N·m], `param11` = pole pairs $p$, `param12` = $R_s$ [Ω], `param13` = $L_d$ [H], `param14` = $L_q$ [H], `param15` = $i_{a0}$ [A], `param16` = $i_{b0}$ [A], `param17` = $\omega_0$ [rad/s], `param18` = $\theta_0$ [rad] |
| **`LK_MOTOR_SMSALIENT`** | `16` | 3 stator + 2 field (classic ref) | `param20` = $L_{md,\text{unsat}}$, `param27`/`param28` = damper $L_{kd}, L_{kq}$, `param29` = $\omega_0$, `param30` = $\theta_0$, `param31`/`32` = $i_{sa0}, i_{sb0}$, `param33` = $i_{f0}$, `param34`/`35` = $\psi_{sd0}, \psi_{sq0}$, `param36` = $L_{m,\text{sat}}$ |
| **`LK_MOTOR_SMROUND`** | `17` | 3 stator + 2 field (classic ref) | `param20` = $L_{m,\text{sat}}$, `param27` = damper $R_d$, `param31` = $\omega_0$, `param32` = $\theta_0$, `param33`/`34` = $i_{sa0}, i_{sb0}$, `param35` = $i_{f0}$, `param36` = $i_{d0}$, `param37`/`38` = $\psi_{sd0}, \psi_{sq0}$ |
| **`LK_MOTOR_IMA` / `IMC` / `IMSAT`** | `18` / `20` / `21` | 3 pins (`-2, 1/0/-1`); `IMC`/`IMSAT` add 3 rotor pins (`2, 1/0/-1`) | Common (`AbstractMotorIMCommon`): `param13` = $B$, `param14` = $J$, `param16` = $p$, `param17` = $R_s$, `param18` = $L_{ls}$, `param19` = $R_r$, `param20` = $L_{lr}$; `IMSAT` adds saturation curve slots `param21..24` |
| **`LK_MOTOR` / `LK_MOTOR_PERM`** | `14` / `51` | Armature (`A1, A2`) + optional field (`F1, F2` on `14`) | `LK_MOTOR` (`14`): `param11` = $L_f$, `param12` = $R_f$, `param13` = $N_f$, `param14` = $K_m$, `param19` = $i_{f0}$. `LK_MOTOR_PERM` (`51`): $R_a, L_a, K_m$ |

---

## 3. Embedded C Software-in-the-Loop (SIL) & PWM-Synchronized ADC Scheduling

To make user-embedded C firmware behave identically to real motor-control MCUs (STM32, TI C2000, Infineon AURIX), control-loop execution, ADC sampling, and PWM shadow-register reloads must all be explicitly configurable relative to the PWM carrier period.

### 3.1 Scheduling & Sampling Requirements

1. **Control-Loop / ADC Sample Task Frequency (3 modes):**
   - **Mode A — PWM-Synchronized Divider (Repetition Counter):** Mimics STM32 TIM `RCR` / TI C2000 `ETPS.INTPRD`. Trigger the ADC & control ISR **every $N$-th PWM period** (`triggerEveryN = 1` every period, `2` every second period, `3` every third, etc.), OR enable **double-update** (`2 × f_pwm`, triggering at both valley and peak).
   - **Mode B — Independent Fixed Control Frequency ($f_{\text{ctrl}}$ [Hz]):** Runs `gecko_step()` at a constant user-defined rate independent of the MNA timestep `dt`.
   - **Mode C — Every Simulation Timestep:** Default fallback preserving full backward compatibility for existing `NativeC` circuits.
2. **ADC Sample Point Relative to the PWM Period:**
   - Configurable normalized phase $\phi_{\text{samp}} \in [0.0, 1.0)$ within each PWM switching period $T_{\text{pwm}} = 1 / f_{\text{pwm}}$:
     - `Valley (0.0)` — center of low-side zero vector $V_0$ (standard 3-shunt low-side current sensing).
     - `Peak (0.5)` — center of high-side zero vector $V_7$.
     - `Valley & Peak (0.0 & 0.5)` — double-update sampling.
     - `Custom Phase` — arbitrary offset $\phi_{\text{samp}} \in [0.0, 1.0)$ (for ringing-blanking offset after switching edges or fixed-phase sampling).
   - **Phase 1** covers single-point PWM-synced sampling (2/3-shunt); **Phase 2** adds dynamic dual-sample-per-period triggers (`phi_s1, phi_s2` inputs) for single-shunt DC-link current reconstruction.
3. **Duty-Cycle Shadow-Register Reload Timing:**
   - Configurable `dutyUpdateMode`: `Next Valley`, `Next Peak`, `Valley & Peak`, or `Immediate`, capturing the real 0.5-period or 1.0-period MCU digital transport delay.
4. **Accurate `dt` Passed to C Firmware:**
   - When `NativeC` runs in decimated or externally triggered mode, `gecko_step(xIN, n_in, yOUT, n_out, t, dt)` receives the **actual elapsed ISR interval `dt_isr`** (e.g., `100 µs` for a 10 kHz control loop), not the fine MNA solver step `dt` (e.g., `1 µs`).
5. **Dual-Rate C Callbacks (`gecko_step` + optional `gecko_slow_step`):**
   - Keep the existing `gecko_c_block.h` ABI (with a planned **C Header Generator Helper Tool** in Phase 6 to emit typed signal-index headers matching connected schematic pins) and add one **optional** backward-compatible symbol:

     ```c
     GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in,
                                       double* yOUT, int n_out,
                                       double t, double dt_slow);
     ```

   - Configured via `slowTaskMode` (`Disabled` / `Fixed Frequency [Hz]` / `Divider M of Fast ISR`), e.g. 1 kHz outer speed/torque loop paired with a 10–20 kHz fast current FOC ISR.
   - **Execution order:** When both callbacks fire on the same tick, `gecko_slow_step()` runs **before** `gecko_step()` so updated speed-loop references (`iq_ref`, `id_ref`) take effect immediately in the fast loop. Both callbacks receive their true elapsed intervals (`dt_slow` and `dt_isr`).

### 3.2 Control & Peripheral Blocks

| Block | Role & I/O | Key Parameters |
| :--- | :--- | :--- |
| **`CTRL_PWM_3PH`** *(new)* | **In:** `d_u`, `d_v`, `d_w` $\in [0, 1]$, `enable` (0/1)<br>**Out:** `GH_U, GL_U, GH_V, GL_V, GH_W, GL_W`, `adc_trig` | `f_pwm` [Hz], `carrierType` (Center-Aligned Triangle / Sawtooth), `t_dead` [s], `samplePhasePreset` (`Valley` / `Peak` / `Valley & Peak` / `Custom`), `samplePhase` [0..1), `triggerEveryN` (`1, 2, 3, ...`), `dutyUpdateMode` |
| **`CTRL_INV_AVG`** *(new)* | Average-value 3-phase inverter bridging DC-link (`DC+, DC-`) and phase outputs (`U, V, W`) for fast multi-second load/drive-cycle runs (`dt ~ 20–100 µs`) using the exact same C DLL | `d_u, d_v, d_w` $\in [0, 1]$, `enable`; power-conserving DC-link current $i_{\text{dc}} = d_u i_u + d_v i_v + d_w i_w$, optional dead-time voltage error approximation (`t_dead`, `f_pwm`, `v_ce`/`r_ds`) |
| **`C_NATIVE_C_FUNCTION` (`88`)** *(extended)* | Existing `gecko_c_block.h` contract (`gecko_init`, `gecko_step`, `gecko_deinit`) + optional `gecko_slow_step` | `execMode` (`Every Step` / `Fixed Frequency` / `External Trigger`), `ctrlFreqHz`, `triggerDivider` ($N$), `pipelineDelaySteps` (`0` or `1` ISR delay), `slowTaskMode` (`Disabled` / `Fixed Hz` / `Divider M`), `slowFreqHz`, `slowDividerM` |
| **`CTRL_ADC_SENSOR`** *(new)* | Sample-and-hold on `adc_trig` with realistic analog current/voltage front-end imperfections | `bitDepth` (`Ideal`, `12-bit`, `14-bit`, `16-bit`), `outputMode` (Engineering Units / ADC Counts), `vRef` / `fullScale`, `offset`, `gainError`, `noiseStdDev`, `rcFilterHz` |
| **`CTRL_ENCODER`** *(new)* | **In:** mechanical angle $\theta_m$ (name-coupled from motor shaft), optional `adc_trig` latch pin (syncs counter capture with ADC sampling, like STM32 TIM encoder / TI C2000 eQEP)<br>**Out:** quadrature signals `A`, `B`, index `Z`, **analytical exact unwrapped `count`**, quantized `theta_meas` [rad], estimated `omega_meas` [rad/s] (or Hall `H_u, H_v, H_w` / Resolver `sin, cos`) | `sensorMode` (`Incremental ABZ`, `Hall 60°/120°`, `Absolute`, `Resolver Sin/Cos`, `Ideal`, `None / Sensorless`), `ppr` (`1000`, `1024`, `2048`, `4096`, ...), `quadratureMode` (`1x` / `2x` / `4x`), `indexOffsetRad`, `alignOffsetRad`, `speedMethod` (`M-method` / `T-method` / `M/T hybrid`), `bitDepth` (absolute), `noiseStdDev`, `faultMode` (`None`, `Open Channel`, `Stuck`, `Missed Pulse`); Nyquist diagnostic hint if raw `A/B` exceeds `dt` |

### 3.3 Rotor Position Sensing — Sensored vs. Sensorless Workflows

- **Sensored Mode:** `CTRL_ENCODER` computes the **exact analytical unwrapped quadrature count** directly from $\theta_m$ so latched `count`, `theta_meas`, and `omega_meas` **never miss pulses** — even at high RPM or coarse timesteps (`dt = 50 µs` with `CTRL_INV_AVG`). When `dt` resolves the edges, pins `A`, `B`, and `Z` emit true 90° phase-shifted quadrature waveforms with direction-aware lead/lag and 1/rev index pulse; otherwise a diagnostic hint notes raw-edge aliasing. It also models `adc_trig`-synchronized counter latching, low-speed M/T speed quantization, startup Z-index homing, electrical alignment offset $\theta_{\text{offset}}$, **Hall 60°/120°** sectors, **Absolute / Resolver Sin-Cos**, and optional fault injection (`Open Channel`, `Stuck`, `Missed Pulse`).
- **Sensorless Mode:** Set `CTRL_ENCODER` to `None / Sensorless` (or omit it entirely) so the C controller receives **only** phase currents (`ia, ib, ic`) and DC-link voltage (`v_dc`) and estimates rotor angle/speed via an observer (e.g., BEMF PLL, flux observer, or sliding-mode observer). The motor's true `theta_e` and `omega_m` remain available on the scope for direct ground-truth error comparison ($\Delta\theta = \theta_e - \hat{\theta}_e$).

**Reference C Firmware Test Fixture (`backend/gecko-simulation-core/src/test/resources/gecko/nativec/pmsm_foc.c`):**
- Implements a clean, portable C99 FOC controller using `gecko_c_block.h`: `gecko_slow_step()` runs the **1 kHz outer speed PI loop**, and `gecko_step()` runs the **10–20 kHz inner current FOC + SVPWM loop** (Clarke/Park, decoupled $i_d/i_q$ PI loops with anti-windup, duty generation).
- Supports switching between **Sensored FOC** (ABZ encoder counts / latched angle + alignment offset) and **Sensorless FOC** (BEMF/flux observer) on both the **full 6-switch inverter** and **`CTRL_INV_AVG`**.
- Reads `ia, ib, ic, v_dc, n_ref` (plus optional encoder `count` / `theta_meas` / `omega_meas` in sensored mode) and outputs `d_u, d_v, d_w`.
- Includes cross-platform build scripts (verified locally with MinGW64 `gcc` / `cmake`) for MSVC (`cl /LD`), GCC (`gcc -shared -fPIC`), and Clang.

### 3.4 Pure Graphical Block-Diagram Motor Control (Zero C / Zero Script)

Current and speed control loops can also be built entirely from native graphical control blocks — **without** any `NativeC` DLL or `CTRL_SCRIPT` code:
- **Sensors & transforms:** `CTRL_AMP`, `CTRL_VOLT`, `CTRL_ADC_SENSOR` (`1060`), `CTRL_ENCODER` (`1061`), `CTRL_ABCDQ` (`1049`), `CTRL_DQABC` (`1050`).
- **Arithmetic & filtering:** `CTRL_SUB` (`1017`), `CTRL_ADD` (`1018`), `CTRL_MUL` (`1019`), `CTRL_DIV` (`1020`), `CTRL_GAIN` (`1006`), `CTRL_LIMIT` (`1021`), `CTRL_PT1` (`1008`), `CTRL_RAMP_LIMIT` (`1064`, asymmetric rise/fall slew-rate limiter for speed/torque/V-f references).
- **Regulators:** `CTRL_PI` (`1007`, extended backwards-compatibly with optional output saturation limits, conditional-integration anti-windup clamping, and discrete zero-order-hold sample rate `sampleFreqHz`) and all-in-one `CTRL_PMSM_CONTROL` (`1052`).
- **Modulators & power stage:** `CTRL_SVPWM_DUTY` (`1063`, converts `dq+θₑ`, `αβ`, or `abc` voltage commands directly into normalized `d_u, d_v, d_w` duty cycles with min-max SVPWM or SPWM and circular over-modulation clamping) feeding `CTRL_PWM_3PH` (`1059`) or `LK_INV_AVG` (`53`).

---

## 4. Realistic Mechanical Load Models

Every load implements `MechanicalLoadModel` and is available both as a **preset on any motor** and as a **standalone composable Mechanical Load block** (also accepting an external `T_load` override from `CTRL_SCRIPT` or `NativeC`).

| Load Type | Governing Equation(s) | Key Realism Features & Parameters |
| :--- | :--- | :--- |
| **1. Fan / Blower** | $T_L(\omega) = T_c \tanh(\omega/\omega_\varepsilon) + k_1 \omega + k_2 \omega \lvert\omega\rvert$ | Smooth Stribeck/Coulomb breakaway friction (no zero-crossing chatter), high impeller inertia $J_{\text{fan}}$, optional airflow-damper step (`k_2` multiplier). |
| **2. Water Pump** | Below check-valve opening $\omega_{\text{open}} \propto \sqrt{H_{\text{stat}}}$: $Q = 0$, churning loss $k_{\text{churn}}\omega^2$. Above $\omega_{\text{open}}$: affinity law $H \propto \omega^2 - cQ^2$, $T_{\text{hyd}} = \frac{\rho g H Q}{\eta_{\text{hyd}} \omega}$. | Captures static head knee, flow-onset transition, positive-displacement mode option, and dry-run / valve-closing fault step. |
| **3. Heat Pump Compressor** | $T_L(\theta_m, \omega_m) = T_{\text{mean}}(P_{\text{cond}}, P_{\text{evap}}) + \sum_{k=1}^{3} A_k \sin(k\theta_m + \phi_k) + B\omega_m$ | **Angle-dependent pulsating torque** synced to shaft angle $\theta_m$ (1×/rev single rotary, 2×/rev twin rotary) — critical for torque-ripple suppression and sensorless startup testing. |
| **4. Washing Machine Drum** | $T_{\text{drum}}(\theta_d, \omega_d) = T_{\text{fric}} + k_{\text{water}}\omega_d\lvert\omega_d\rvert + m_{\text{unb}} g r_{\text{drum}} \sin\theta_d$ | Belt reduction ratio $G$, optional belt torsional compliance ($K_{\text{belt}}, C_{\text{belt}}$), unbalanced laundry gravity torque, scripted multi-stage wash/reverse/spin profile. |
| **5. Automotive / EV Traction** | $F_L = C_{rr}mg\cos\alpha + mg\sin\alpha + \tfrac{1}{2}\rho C_d A v\lvert v\rvert$, $T_L = \frac{F_L r_w}{G\,\eta_g^{\pm 1}}$, $J_{\text{eq}} = J_m + \frac{m r_w^2}{G^2}$ | True 4-quadrant regenerative braking (sign-dependent $\eta_g$ returns power to the DC-link capacitor), road-grade step $\alpha(t)$, and CSV drive-cycle reference (e.g., WLTP snippet). |

---

## 5. Detailed Phased Implementation Roadmap

### Phase 1 — Foundation + PMSM (`LK_MOTOR_PMSM` [15]) + Dual-Rate NativeC, Average Inverter & Encoder

**Goal:** A physically accurate, inverter-driven PMSM (sinusoidal, BLDC, or saturable IPMSM/SynRM) running closed-loop with both built-in FOC and a user-compiled dual-rate C DLL under configurable PWM-synchronized ADC sampling, on both a full switching inverter and `CTRL_INV_AVG`.

- [x] `T1.1` Create package `backend/gecko-simulation-core/src/main/java/gecko/core/machine/` with `ElectricalMachineModel` (flux-linkage state core, thermal $R(T)/\psi(T)$ scaling hooks, optional $R_c$/Steinmetz core loss), `MechanicalShaftRuntime` (Coulomb+viscous friction, gearbox ratio $G$, and rotor lock / brake modes: `Unlocked`, `Always Locked at Angle` [mech/elec deg], `Lock at Time`, `External Signal`, optional $T_{\text{hold}}$), `MechanicalLoadModel` (`ConstantTorqueLoad`, `FanLoad`, `ExternalSignalLoad`), and the Hybrid name-based coupling registry.
- [x] `T1.2` Implement `PmsmMachineModel` with flux-linkage core $(\psi_d, \psi_q)$, 3 saturation modes (`Linear`, `Parametric Saturation` with cross-coupling, `2D CSV LUT`), and unified Back-EMF modes (`Sinusoidal`, `Trapezoidal 120° BLDC`, `Custom Harmonics` + optional cogging torque), supporting SPMSM, IPMSM, BLDC, and zero-flux SynRM with trapezoidal/RK4 internal sub-stepping.
- [x] `T1.3` Macro-expand `LK_MOTOR_PMSM` (`15`) in `NetlistBuilder.java` with **3-pin Floating Star (`U, V, W`)** default, internal **Delta** option, and optional 4th **Neutral pin (`N`)** toggle (constant stamped $L_{\text{base}}$ + $R_s$ + $e_{abc}$), matching classic `.ipes` slots (`param7..18`) and terminals (`(-2,1), (-2,0), (-2,-1)`).
- [x] `T1.4` Wire `MachineRuntime` into `HeadlessSimulationEngine.java` (mirroring `magneticRuntimes`/`thermalCouplings`, including `P_cu`/`P_fe` thermal loss injection and `T_s`/`T_r` feedback) and expose signals: `ia, ib, ic, id, iq, psi_d, psi_q, omega_m, n_rpm, theta_m, theta_e, Te, Tload, P_elec, P_mech, P_cu, P_fe`.
- [x] `T1.5` Implement `CTRL_PWM_3PH` calculator (center-aligned/sawtooth carrier, dead-time, `samplePhase` [0..1), `triggerEveryN`, double-update, shadow-register reload timing, `adc_trig` output) **and** `CTRL_INV_AVG` (average-value 3-phase inverter with power-conserving DC-link current $i_{\text{dc}} = d_u i_u + d_v i_v + d_w i_w$ and optional dead-time voltage error). Register both in `ControlCalculatorBuilder.java` & `CircuitTypCore.java`.
- [x] `T1.6` Extend `gecko_c_block.h` & `CLibraryCalculator.java` (`C_NATIVE_C_FUNCTION`, typ `88`) with fast ISR triggering (`Every Step` / `Fixed Frequency` / `External Trigger`, `triggerDivider` $N$, optional 1-ISR pipeline delay, accurate `dt_isr`) **and** optional `gecko_slow_step(xIN, n_in, yOUT, n_out, t, dt_slow)` (`Disabled` / `Fixed Hz` / `Divider M`, firing **before** `gecko_step` on shared ticks, accurate `dt_slow`).
- [x] `T1.7` Implement `CTRL_ADC_SENSOR` calculator (sample-and-hold on `adc_trig`, bit depth / ADC counts, full-scale/offset/gain/noise, anti-aliasing RC filter for analog current/voltage sensing).
- [x] `T1.8` Implement `CTRL_ENCODER` calculator (analytical aliasing-free unwrapped counter from $\theta_m$ + phase-accurate `A/B/Z` waveforms, `1x/2x/4x` decoding, `adc_trig` counter latch, M/T speed estimation, Z-index homing, alignment offset, Hall 60°/120°, Absolute/Resolver modes, optional fault injection, and Nyquist diagnostic hint). Register in `ControlCalculatorBuilder.java` & `CircuitTypCore.java`.
- [x] `T1.9` Create reference C99 firmware fixture `backend/gecko-simulation-core/src/test/resources/gecko/nativec/pmsm_foc.c` (using `gecko_c_block.h`, moved from `examples/nativec/` into test resources) with `gecko_slow_step()` (1 kHz speed PI loop) + `gecko_step()` (10–20 kHz FOC current loop), supporting both **sensored (ABZ encoder)** and **sensorless (observer)** modes, verified in `PmsmSilIntegrationTest`.
- [x] `T1.10` Frontend & MCP: enable type `15` and new blocks (`CTRL_PWM_3PH`, `CTRL_INV_AVG`, `CTRL_ADC_SENSOR`, `CTRL_ENCODER`) in `frontend/src/model/componentSchema.ts`, sync pin geometry in `ComponentTerminals.java`, `geometry.ts`, and `symbols.tsx`, add presets (*2.2 kW Industrial SPMSM*, *EV Traction IPMSM*, *Appliance BLDC*, *SynRM*, *Custom*), add `NativeC` fast/slow scheduling UI, Hybrid load/sensor pickers, and rotor-lock controls (mode selector, angle + mech/elec unit toggle, `t_lock`, optional $T_{\text{hold}}$) in `PropertiesPanel.tsx` & `paramGroups.ts`, classify motors in Energy View (`schematicOverlay.ts`: separate $P_{\text{mech}}$ output vs. $P_{\text{loss}}$), and update `ComponentCatalog.java`.
- [x] `T1.11` Run Phase 1 Tier 1–3 verification gates (Section 6): analytical JUnit, nonlinear $L(i)$/BLDC checks, locked-rotor angle holding & mid-run stall-detection checks, PWM & `gecko_slow_step` timing, aliasing-free encoder test at `dt = 50 µs`, `CTRL_INV_AVG` vs. switching parity, classic `.ipes` + `scipy` cross-check, and compiled C-DLL sensored & sensorless SIL tests.
- [x] `T1.12` Document `NativeC` pin-to-header contract conventions in preparation for the Phase 6 C Header Generator helper tool.

### Phase 2 — Mechanical Load Suite & Single-Shunt Sampling

- [x] `T2.1` Implement `PumpLoad` (centrifugal static-head check-valve knee, churning loss, affinity law, positive-displacement mode, dry-run/valve step).
- [x] `T2.2` Implement `HeatPumpCompressorLoad` (pressure-ratio mean torque + angle-periodic harmonic sum $\sum A_k \sin(k\theta_m + \phi_k)$).
- [x] `T2.3` Implement `WashingMachineLoad` (belt ratio $G$, optional torsional compliance, water drag, unbalanced laundry gravity torque $m_{\text{unb}} g r \sin\theta_d$, scripted wash/reverse/spin profile).
- [x] `T2.4` Implement `VehicleTractionLoad` (reflected inertia, rolling/aero/grade resistance, 4-quadrant regenerative braking efficiency $\eta_g^{\pm 1}$, CSV drive-cycle profile).
- [x] `T2.5` Expose load presets in motor properties and as a standalone Mechanical Load block in `componentSchema.ts` & `PropertiesPanel.tsx`.
- [x] `T2.6` Add Tier 1–3 verification tests for all 5 loads (steady-state curves, check-valve knee, harmonic FFT, unbalance speed ripple, EV coast-down & regen DC-link power flow).
- [x] `T2.7` Extend `CTRL_PWM_3PH` with dynamic dual-sample-per-PWM-period triggers (`phi_s1`, `phi_s2` inputs) for **single-shunt DC-link current reconstruction** (low-cost pump/fan/washer drives).

### Phase 3 — Synchronous Motors Without Permanent Magnets

- [x] `T3.1` Expose **SynRM** mode/preset on `PmsmMachineModel` ($\psi_m = 0$, high $L_d/L_q$ saliency) with nonlinear d/q saturation curve support.
- [x] `T3.2` Implement `WoundRotorSmMachineModel` (5-winding dq model: stator $d, q$, external rotor field $f$, optional dampers $kd, kq$).
- [x] `T3.3` Macro-expand `LK_MOTOR_SMSALIENT` (`16`) and `LK_MOTOR_SMROUND` (`17`) with 5 electrical terminals (`U, V, W, F+, F-`) and classic `.ipes` slot compatibility.
- [x] `T3.4` Enable types `16` and `17` in frontend schema, symbols, geometry, presets, Energy View, and MCP catalog.
- [x] `T3.5` Verify SynRM reluctance torque/saturation, EESM V-curves ($Q$ vs. $i_f$), pull-out torque, and load-step damper transients.

### Phase 4 — Asynchronous / Induction Motors

- [x] `T4.1` Implement `InductionMachineModel` using stator/rotor flux state variables $(\psi_{s\alpha}, \psi_{s\beta}, \psi_{r\alpha}, \psi_{r\beta})$ to avoid numerical differentiation and handle zero-speed startup cleanly.
- [x] `T4.2` Add main-flux saturation $L_m(\lvert\psi_m\rvert)$ for `LK_MOTOR_IMSAT` (`21`) and deep-bar / double-cage rotor model for realistic locked-rotor starting torque.
- [x] `T4.3` Macro-expand `LK_MOTOR_IMA` (`18`), `LK_MOTOR_IMC` (`20`), and `LK_MOTOR_IMSAT` (`21`) with classic `.ipes` slot compatibility.
- [ ] `T4.4` Optional (deferred): add single-phase capacitor-run induction motor (`LK_MOTOR_IM_1PH`, main + auxiliary quadrature winding) for pumps/fans/appliances.
- [x] `T4.5` Enable types `18`, `20`, and `21` in frontend schema, symbols, geometry, presets, Energy View, and MCP catalog.
- [x] `T4.6` Verify no-load magnetizing current, locked-rotor current/torque, Steinmetz equivalent-circuit slip-torque curve, and cross-check against independent SciPy IM ODE reference (`motulator` optional).

### Phase 5 — Universal Motor & Brushed DC Motors

- [x] `T5.1` Implement `DcAndUniversalMachineModel` covering PM DC (`51`), Excited DC (`14`: separate/shunt/series), and **Universal AC/DC series mode**.
- [x] `T5.2` Add mandatory nonlinear field B–H saturation curve $\Phi(i)$ (Froelich/Tanh), smoothed brush voltage drop $V_{\text{brush}}\tanh(i/i_\varepsilon)$, armature reaction, and AC iron loss $R_{\text{fe}}$.
- [x] `T5.3` Macro-expand `LK_MOTOR` (`14`) and `LK_MOTOR_PERM` (`51`) with 2-pin/4-pin companion stampers and classic `.ipes` slot compatibility.
- [x] `T5.4` Enable types `14` and `51` in frontend schema, symbols, geometry, presets, Energy View, and MCP catalog.
- [x] `T5.5` Verify DC speed-torque droop, nonlinear saturation torque curve, and AC 50/60 Hz mains operation with **TRIAC phase-angle speed control** (discontinuous current & latching/commutation).

### Phase 6 — Tooling & Extended Realism

- [x] `T6.1` Add FEM import wizard & visual flux-map / inductance-map preview (`FEMM` / `Elmer` / `ANSYS` CSV formats) with monotonicity and saturation-map validation.
- [x] `T6.2` Build the `NativeC` **C Header Generator Helper Tool** to auto-generate a typed C header with named signal indices/macros matching a schematic block's connected pins.
- [x] `T6.3` Add multi-node electro-thermal presets (stator end-winding, stator core, rotor magnet/cage thermal networks) plus demagnetization and over-temperature fault flags.
- [ ] `T6.4` Optional (deferred): design an FMI 2.0/3.0 co-simulation bridge block for connecting external thermodynamic heat-pump or full-vehicle models.
- [x] `T6.5` Complete **pure graphical block-diagram** motor current & speed control (zero C / zero Script): upgrade `CTRL_PI` (`1007`) with optional output limits, conditional-integration anti-windup, and discrete sample rate; add `CTRL_SVPWM_DUTY` (`1063`) and `CTRL_RAMP_LIMIT` (`1064`); verify closed-loop FOC (PMSM) and cascaded DC speed/current PI control using only native schematic blocks.

### Phase 7 — Inverter Realism, Ergonomics & Learning UX

- [x] `T7.1` Update `docs/plans/motor-drives-and-sil-plan.md` with Phase 7 scope, tasks, and Tier 1 verification criteria.
- [x] `T7.2` Add deterministic control-cycle topological ordering (prioritizing `CTRL_PWM_3PH`, `CTRL_ENCODER`, and `CTRL_TIME` as cycle-breaking roots before triggered `ADC_SENSOR` / `NativeC`) + clarify `CTRL_PWM_3PH` Valley (`V7`) / Peak (`V0`) labels and add optional compare-polarity mode (`param8`: Active High / Active Low).
- [x] `T7.3` Implement native graphical `CTRL_FLUX_OBSERVER` (`1065`) block (Ortega nonlinear active flux observer + normalized PLL for PMSM, plus voltage-current rotor flux observer for ASM) eliminating the need for a Script block in sensorless FOC.
- [x] `T7.4` Add wireless control signal flags `CTRL_GOTO` (`1066`) and `CTRL_FROM` (`1067`) with net-label aliasing, automatic `SignalTap` export, orphaned-tag warnings, and declarative `optional?: boolean` terminal metadata in `componentSchema.ts`.
- [x] `T7.5` Add safety DRC warning when `CTRL_PWM_3PH` (`t_dead > 0`) drives diode-less ideal switches (`LK_S`, type `7`) without anti-parallel freewheeling diodes.
- [x] `T7.6` Add per-tab `<graphRegister>` default zoom window (`defaultTStart` / `defaultTEnd`) across parser, writer, REST DTO, and frontend `useScopeController`, plus visible **Pin Ref** / **Clear Ref** and **Set Zoom Default** controls in `ScopeViewTab`.
- [x] `T7.7` Default MCP `RunOptions` to the `.ipes` file's own `tDURATION` and `dt` when omitted, and upgrade `pmsm-6switch-shunt-flux-observer` to 100% zero-script native `CTRL_FLUX_OBSERVER`, wireless `CTRL_GOTO`/`CTRL_FROM` tags, and pre-zoomed Tab 3 (`0.200..0.2005 s`).

---

## 6. Three-Tier Benchmark & Verification Strategy

Every phase must pass **all three verification tiers** before its status is marked `DONE`.

### Tier 1: Closed-Form Analytical Benchmarks (JUnit)

| Component / Feature | Analytical Test Case | Acceptance Criterion |
| :--- | :--- | :--- |
| **`LK_MOTOR_PMSM` (`15`)** | Locked-rotor RL step; open-circuit generator back-EMF $v_{ll,\text{rms}} = \sqrt{3/2}\,\omega_e \psi_m$; steady-state torque $T_e = \frac{3}{2}p(\psi_m i_q + (L_d - L_q)i_d i_q)$; free-run coast-down $\omega(t) = \omega_0 e^{-(B/J)t}$; nonlinear $L(i)$ saturation (parametric & 2D LUT co-energy/torque consistency); trapezoidal 120° BLDC back-EMF | `< 0.5%` relative error |
| **`CTRL_PWM_3PH` + `NativeC` Dual-Rate** | Verify exact `adc_trig` timestamps for `Valley (0.0)`, `Peak (0.5)`, `Custom Phase`, `triggerEveryN = 1, 2, 3`, double-update (`2 × f_pwm`), dead-time blanking, shadow-register reload delay, elapsed `dt_isr` passed to `gecko_step()`, AND `gecko_slow_step()` firing order (`slow` before `fast`), divider $M$, and exact `dt_slow` | Exact within `±1` solver step `dt` |
| **`CTRL_INV_AVG` Parity** | Average-value 3-phase inverter vs. full 6-switch inverter fundamental voltage, phase current, torque, and DC-link power across steady-state load points | `< 1%` fundamental & power parity |
| **`CTRL_ENCODER`** | `4 × PPR` counts per mechanical revolution; `A/B` 90° lead/lag reversal on negative speed; `Z` index pulse timing & alignment offset; `adc_trig`-synchronized count latch; M/T speed error across low & high speeds; Hall 60° sector transitions; **zero missed counts at high RPM and coarse `dt = 50 µs`** | Exact integer counts (`0` missed edges), `A/B` phase order exact, `< 0.5%` M/T speed error above minimum pulse threshold |
| **SynRM & EESM (`16`, `17`)** | Reluctance torque peak angle; V-curve ($Q$ vs. $i_f$); steady-state pull-out torque | `< 1%` relative error |
| **Induction Motors (`18`, `20`, `21`)** | No-load magnetizing current; locked-rotor current/torque; slip-torque curve vs. exact Steinmetz equivalent circuit | `< 1%` relative error |
| **Universal & DC (`14`, `51`)** | DC speed-torque droop; AC RMS torque & nonlinear saturation; TRIAC conduction angle | `< 1%` relative error |
| **Pure Block-Diagram Control (`1007`, `1063`, `1064`)** | `CTRL_PI` anti-windup & discrete ZOH rate; `CTRL_SVPWM_DUTY` linear range & circular over-modulation; `CTRL_RAMP_LIMIT` asymmetric slew; closed-loop PMSM FOC & cascaded PM DC speed/current PI **without C or Script blocks** | `< 2%` speed tracking, zero integrator windup |
| **Mechanical Loads** | Quadratic fan curve; pump check-valve knee $\omega_{\text{open}}$; compressor harmonic FFT; drum unbalance ripple; EV coast-down & regen power | `< 0.5%` relative error |
| **`MechanicalShaftRuntime` (Rotor Lock)** | Locked-rotor current step at $\theta_e = 0^\circ$ (pure $L_d$ response) and $\theta_e = 90^\circ$ (pure $L_q$ response) with $\omega_m = 0$, $P_{\text{mech}} = 0$, reaction torque $T_{\text{load}} = T_e$; mid-run dynamic lock (`t_lock` / external signal) holding instantaneous $\theta_m$ for stall detection; finite brake holding torque $T_{\text{hold}}$ slip threshold | `< 0.5%` relative error |
| **Phase 7 Ergonomics & Observer (`1059`, `1065`–`1067`)** | `CTRL_FLUX_OBSERVER` PMSM angle/speed tracking & ASM flux stability; `PWM_3PH` declared after `ADC_SENSOR` still triggers same step; `comparePolarity = 1` sets Valley = $V_0$; `CTRL_GOTO`/`CTRL_FROM` zero-delay aliasing + orphan warning; `GraphRegisterData` `defaultTStart`/`defaultTEnd` round-trip; MCP `RunOptions` inherits `.ipes` `tDURATION`/`dt` | `< 1%` observer error, exact trigger & round-trip |

### Tier 2: Existing Models & Independent Reference Benchmarks

- **Classic GeckoCIRCUITS `.ipes` Regression:** Quantitative assertions on `resources/articles/ipes_files/dq_control_pmsm.ipes`, `indirect_matrix_java_with_PMSM_control.ipes`, `sparseMatrix_java_with_PMSM_control.ipes`, and `JavaBlockPMSM.ipes`, cross-checked against the archived equations in git tag `classic-v1.0-final`.
- **Independent Python Reference Solver (`scripts/verify_motor_drives.py`):** Following the pattern of `scripts/verify_new_components.py`, compare GeckoCIRCUITS headless CSV outputs against independent **`scipy`** ODE integrations (Python 3.13 with `numpy`/`scipy` confirmed installed locally) and optionally **`motulator`** (Aalto University) / **`gym-electric-motor`** models when installed (`< 1%` waveform RMSE on phase currents, speed, and torque).
- **End-to-End C-SIL Test:** Automated test that compiles `backend/gecko-simulation-core/src/test/resources/gecko/nativec/pmsm_foc.c` into a shared library (MinGW64 `gcc` and `cmake` confirmed available locally), executes a full 3-phase inverter + dead-time + DC-link + PMSM + Fan simulation (and a fast `CTRL_INV_AVG` run) with PWM-valley ADC sampling and dual-rate `gecko_slow_step()`/`gecko_step()`, and verifies closed-loop speed-step tracking and current limiting in both **sensored (ABZ encoder)** and **sensorless (observer, checking $\lvert\theta_e - \hat{\theta}_e\rvert$)** modes.

### Tier 3: Automated Physics Plausibility & Energy Conservation Gates

Run on **every** motor-drive simulation test:
- **Finite-signal gate:** No `NaN`, no `Inf`, non-empty time grid.
- **Power & energy conservation:**

  $$\frac{\left\lvert P_{\text{elec}} - \left(P_{\text{mech}} + P_{\text{cu}} + P_{\text{fe}} + \frac{dE_{\text{mag}}}{dt} + \frac{dE_{\text{kin}}}{dt}\right)\right\rvert}{\max(\lvert P_{\text{elec}}\rvert, \varepsilon)} < 1\%$$

- **Passivity & sign bounds:** Copper, iron, friction, and semiconductor losses $\ge 0$; 4-quadrant regeneration flips electrical power sign accurately and charges the DC-link capacitor.
- **Energy View consistency:** Frontend Energy & Power Ledger totals (`Input`, `Output`, `Losses`, `η`) match raw waveform integrals with `P_mech` separated from electrical losses.
