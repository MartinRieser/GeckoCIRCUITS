# Implementation Plan & Task List: Multi-Domain Circuit Components, Parameter UX & Reference Verification

**Date:** 2026-12-24  
**Status:** Completed  
**Scope:** Implement the 7 thermal, analog, conducted-EMC, and nonlinear-magnetics components (`TH_AMBIENT` [48], `TH_PvCHIP` [41], `TH_MODUL` [42], `LK_OPV1` [22], `LK_LISN` [13], `REL_INDUCTOR` [25], `NONLIN_REL` [52]), improve **Energy View** classification and ledger UX (`schematicOverlay.ts`, `Sheet.tsx`), upgrade parameter UX in the Properties Panel, and verify every component against analytical benchmarks, independent reference solvers, and automated physics plausibility checks.

> **Explicit Exclusion:** Electric motors/machines (types `14`, `15`, `16`, `17`, `18`, `20`, `21`, `51`) are out of scope and deferred to a separate future initiative.

---

## Status Dashboard

| Phase | Components / Scope | Status | Progress | Verification Gate |
| :--- | :--- | :--- | :--- | :--- |
| **Phase 1** | Thermal Elements (`TH_AMBIENT` [48], `TH_PvCHIP` [41], `TH_MODUL` [42]) | `DONE` | `6 / 6` | RC step response, series chain, `BuckBoost_thermal.ipes` |
| **Phase 2** | Operational Amplifier (`LK_OPV1` [22]) | `DONE` | `6 / 6` | Gain modes, single-pole roll-off, rail clamping, `OpAmp.ipes` |
| **Phase 3** | LISN (`LK_LISN` [13]) | `DONE` | `5 / 5` | Swept $|Z_{\text{DUT}}(f)|$ & phase vs. CISPR 16-1-2 / CISPR 25 |
| **Phase 4** | Reluctance Network (`REL_INDUCTOR` [25], `NONLIN_REL` [52]) | `DONE` | `6 / 6` | Linear divider, Faraday EMF, Froelich/Tanh/Atan/PWL curves |
| **Phase 5** | Energy View Classification & Ledger UX (`schematicOverlay.ts`, `Sheet.tsx`, MCP catalog) | `DONE` | `4 / 4` | Domain separation, no hidden `R_load`, catalog cross-checks |
| **Cross-Verification** | Reference solvers (`scipy` / optional `ngspice`), classic `.ipes` regression & plausibility checks | `DONE` | `4 / 4` | All Tier 1–3 gates green (`< 1%` error, 0 plausibility failures) |

---

## User-Centered Parameter UX Principles

These principles apply across **all 5 phases** so components are intuitive to configure, modify, and understand:

1. **Leverage existing `PropertiesPanel.tsx` capabilities**
   - SI-prefix parsing and formatting (`10k`, `4.7u`, `50u`, `1.5m`).
   - Arrow-key value stepping (`frontend/src/properties/valueStep.ts`).
   - Conditional fields via `visibleWhen` (show advanced/curve-specific parameters only when relevant).
   - Mode-dependent labels via `labelByOption` and concise inline explanations via `options[].hint`.
   - Collapsible semantic sections via `frontend/src/properties/paramGroups.ts`.
2. **Add a `magnetic` parameter group**
   - Extend `paramGroups.ts` with a dedicated `Magnetic & Saturation` section (for reluctance, permeance, turns, flux, saturation curve parameters) so magnetic properties do not fall into `General`.
3. **1-click engineering presets with `Custom` fallback**
   - Provide standard, real-world presets for multi-parameter components (`LK_LISN`, `LK_OPV1`, `TH_MODUL`, `NONLIN_REL`) so users can start from a valid specification immediately and switch to `Custom` to override individual fields.
4. **Hide raw legacy `.ipes` enum codes**
   - Replace cryptic numeric codes (such as `Source Type = 401`) with human-readable dropdown labels while preserving the exact `.ipes` parameter slot indices (`param0`, `param1`, …) for full backward compatibility with classic files (`OpAmp.ipes`, `BuckBoost_thermal.ipes`, `ThreePhase-VSR_10kW_thermal.ipes`).
5. **Safe physical bounds & clear pin markings**
   - Enforce `min`/`max` validation (e.g., positive `Rth`, `Cth`, `rIN`, `rOUT`, `Φ_sat`, `Rm0`; enforce `U_max > U_min`).
   - Display SI unit badges and plain-language tooltips/hints for every parameter.
   - Ensure schematic symbols (`frontend/src/canvas/symbols.tsx`), frontend pin geometry (`frontend/src/model/geometry.ts`), and backend pin geometry (`ComponentTerminals.java`) stay strictly synchronized with clear pin labels (`+`, `−`, `out`, `ref`, `Line`, `DUT`, etc.).

---

## Detailed Phase Plans

### Phase 1: Thermal Elements (`TH_AMBIENT` [48], `TH_PvCHIP` [41], `TH_MODUL` [42])

The thermal domain already stamps `TH_RTH` (46), `TH_CTH` (47), `TH_FLOW` (44), and `TH_TEMP` (45) in `StamperRegistry.java`.

- **Backend changes**
  - `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/circuitcomponents/CircuitTypCore.java`: Update `isBranchComponent()` so `TH_PvCHIP` and `TH_MODUL` return `true` (currently line 337 returns `false`).
  - `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/matrix/StamperRegistry.java`:
    - Register `TH_AMBIENT` (48) with `VoltageSourceStamper` (constant DC temperature = `T_amb`).
    - Register `TH_PvCHIP` (41) with `CurrentSourceStamper` (heat flow injection = `Pv` in Watts).
  - `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/netlist/NetlistBuilder.java`:
    - Pin `TH_AMBIENT`'s 1-terminal node to `T_amb` relative to thermal ground `0 °C`.
    - Expand `TH_MODUL` (42) into an internal thermal RC Cauer stage (`chip/junction` → `Rth` → `heatsink/case`, with `Cth` to thermal ground).
  - `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/ComponentTerminals.java`: Confirm terminal geometry matches classic `.ipes` files (`BuckBoost_thermal.ipes`, `ThreePhase-VSR_10kW_thermal.ipes`).
  - `backend/gecko-simulation-core/src/main/java/gecko/core/simulation/HeadlessSimulationEngine.java`: Wire `TH_PvCHIP` semiconductor loss coupling via `coupledReferenceID` / `parameterString[]` (e.g., `/IGBT.1/NIX_NIX_NIX/0` in `BuckBoost_thermal.ipes`), falling back cleanly to constant loss `Pv` when uncoupled.
- **Frontend changes & parameter UX**
  - `frontend/src/model/componentSchema.ts`: Remove `disabled: true` for types `41`, `42`, and `48`, and remove from `NON_BRANCH_COMPONENT_TYPES` where appropriate. Preserve `.ipes` slot compatibility.
  - `frontend/src/properties/PropertiesPanel.tsx`:
    - `TH_PvCHIP`: Add mode selector (`Coupled Semiconductor Loss` / `Constant Power Loss`) with a semiconductor loss-source picker in coupled mode and `Pv (W)` field via `visibleWhen`.
    - `TH_MODUL`: Add thermal package presets (e.g., *TO-220*, *TO-247*, *IGBT Module*, *Custom*) and display the live thermal time constant $\tau = R_{\text{th}} \cdot C_{\text{th}}$.
    - `TH_AMBIENT`: Provide a clean `Ambient Temp (°C)` input without exposing raw `Source Type = 401`.
- **Classic `.ipes` compatibility**
  - `BuckBoost_thermal.ipes` (uses `typ 41` and `typ 48`) and `ThreePhase-VSR_10kW_thermal.ipes`.

---

### Phase 2: Operational Amplifier (`LK_OPV1` [22])

`componentSchema.ts` already defines the classic macro-model slots, and `OpAmp.ipes` provides a verified 4-pin classic reference circuit.

- **Backend changes**
  - Create `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/matrix/OpAmpStamper.java` (or macro-expand in `NetlistBuilder.java` with nonlinear rail-clamping update in the solver loop).
  - Model differential input resistance `rIN`, output series resistance `rOUT`, open-loop DC gain `Av`, optional dominant pole frequency `fp` (first-order RC stage), and smooth or hard output rail clamping to `[U_min, U_max]`.
  - Match classic `.ipes` parameter slots: `param0` = `rIN`, `param1` = `rOUT`, `param4` = `fp`, `param5` = `Av`, `param7` = `U_max`, `param8` = `U_min`, `param13`/`param14` = optional voltage divider (`Ra`, `Rb`).
  - Register `CircuitTypCore.LK_OPV1` in `StamperRegistry.java`.
  - Verify 4-pin geometry (`+`, `−` on input; `out`, `ref/gnd` on output) in `ComponentTerminals.java` and `NetlistBuilder.java` (matches `OpAmp.ipes`).
- **Frontend changes & parameter UX**
  - `frontend/src/model/componentSchema.ts`: Fix terminals for type `22` to expose all 4 pins (`+`, `−`, `out`, `ref`); remove `disabled: true`; remove `22` from `NON_BRANCH_COMPONENT_TYPES`; expose `V(out)` and `I(out)` readouts.
  - `frontend/src/model/geometry.ts` & `frontend/src/canvas/symbols.tsx`: Synchronize 4-pin positions and visually label `+`, `−`, `out`, and `ref`.
  - Add Op-Amp presets (*Ideal-ish*, *LM741*, *TL072*, *Rail-to-Rail*, *Custom*) and group parameters into **Gain & Rails** vs. **Impedance & Bandwidth**; validate `U_max > U_min`.
- **Classic `.ipes` compatibility**
  - `backend/gecko-simulation-core/src/test/resources/ipes/OpAmp.ipes`.

---

### Phase 3: Line Impedance Stabilization Network (`LK_LISN` [13])

Conducted-EMC measurement network placed between the AC/DC supply and the Device Under Test (DUT).

- **Backend changes**
  - `backend/gecko-simulation-core/src/main/java/gecko/core/circuit/netlist/NetlistBuilder.java`: Macro-expand `LK_LISN` (type `13`) into a standard conducted-EMC network (`L_line`, `C_line`, `R_damp`, `C_meas`, `R_meas = 50 Ω`) connecting **Line In**, **DUT Out**, **Measurement Port** (optional/internal), and **Ground/Reference**.
- **Frontend changes & parameter UX**
  - `frontend/src/model/componentSchema.ts`:
    - Remove `disabled: true` and remove `13` from `NON_BRANCH_COMPONENT_TYPES`.
    - Add standard compliance presets:
      - `CISPR 16-1-2 / V-AMN (50 µH / 50 Ω)`
      - `CISPR 25 (5 µH / 50 Ω)`
      - `MIL-STD-461 (50 µH)`
      - `Custom`
    - Reveal `L_line`, `C_meas`, `C_line`, `R_damp`, and `R_meas` fields with `visibleWhen` when `Custom` is selected (and display effective standard values as read-only summary otherwise).
  - `frontend/src/canvas/symbols.tsx` & `frontend/src/model/geometry.ts`: Verify `LISNSymbol` terminals and pin labels match the backend macro-expansion.

---

### Phase 4: Reluctance Network Elements (`REL_INDUCTOR` [25], `NONLIN_REL` [52])

The core magnetic co-simulation solver **already exists** in `backend/gecko-simulation-core/src/main/java/gecko/core/magnetic/` (`MagneticNetworkSolver`, `MagneticNode`, `MagneticWinding`, `NonlinearReluctance`, `ReluctanceBranch`) and is proven programmatically by `MultiDomainEngineTest.java`. The main work is automatically wiring schematic `.ipes` components into that solver.

- **Backend changes**
  - `NetlistBuilder.java` & `HeadlessSimulationEngine.java`: Automatically discover schematic magnetic elements (`REL_INDUCTOR`, `NONLIN_REL`, `REL_RELUCTANCE`, `REL_MMF`) and construct/step a `MagneticNetworkSolver` alongside the electrical MNA solver.
  - **`REL_INDUCTOR` (type `25`)**: Couple electrical winding current into magnetic MMF ($\Theta = N \cdot i$) and induced Faraday back-EMF ($v = N \cdot d\Phi/dt$) via `MagneticWinding`.
  - **`NONLIN_REL` (type `52`)**: Wire into `NonlinearReluctance` inside `MagneticNetworkSolver`'s Newton-Raphson loop, supporting all four implemented curve kinds (`FROELICH`, `ARCTANGENT`, `TANH`, `PIECEWISE_LINEAR`).
- **Frontend changes & parameter UX**
  - `frontend/src/model/componentSchema.ts`:
    - Remove `disabled: true` for types `25` and `52`; update `NON_BRANCH_COMPONENT_TYPES` so magnetic elements can be inspected and probed appropriately.
    - `REL_INDUCTOR`: Expose clear parameters: `Turns (N)`, `Initial Current (i0)`, and winding coupling reference.
    - `NONLIN_REL`: Expose `Curve Type` selector (`Froelich`, `Tanh`, `Arctangent`, `Piecewise-Linear`) with `options[].hint` formulas, `Unsaturated Reluctance Rm0 (1/H)`, `Saturation Flux Φ_sat (Wb)`, and `Saturated Permeability Ratio μ_r_sat` (`visibleWhen` `Piecewise-Linear`). Add core material presets (e.g., *Linear-like*, *Ferrite*, *Silicon Steel*, *Custom*).
  - `frontend/src/properties/paramGroups.ts`: Add the `magnetic` (`Magnetic & Saturation`) parameter group.
  - `frontend/src/canvas/symbols.tsx` & `frontend/src/model/geometry.ts`: Verify `ReluctanceSymbol` rendering and terminal geometry for types `25` and `52`.

---

### Phase 5: Energy View Classification & Ledger UX

- **Files**
  - `frontend/src/canvas/schematicOverlay.ts`:
    - Add explicit classification rules for `TRANSFORMER` (23), `LK_LISN` (13), and `LK_OPV1` (22) so they do not silently fall through to electrical `Losses`.
    - Keep magnetic (`REL_RELUCTANCE`, `REL_INDUCTOR`, `REL_MMF`, `NONLIN_REL`) and thermal (`TH_*`) elements separated from the electrical `Losses` bucket (separate domain group or excluded from electrical η denominator).
  - `frontend/src/canvas/Sheet.tsx`:
    - Replace the unconditional `.slice(0, 8)` truncation in the Energy & Power Ledger card (around line 4534) by sorting `source` and `load` entries first and adding a scrollable container or "Show all" toggle so `R_load` is never hidden.
  - `backend/gecko-mcp/src/main/java/gecko/mcp/ComponentCatalog.java`:
    - Expose all newly enabled components, presets, and parameter slots so MCP tools and cross-checks stay aligned.

---

## Verification, Reference Benchmarking & Physics Plausibility Strategy

Every newly implemented component must pass **all three tiers** below before its tasks are marked done.

### Tier 1: Closed-Form Analytical Benchmarks (JUnit)

| Component(s) | Analytical Test Case | Acceptance Criterion |
| :--- | :--- | :--- |
| `TH_AMBIENT` + `TH_MODUL` + `TH_PvCHIP` | Thermal RC step response $T(t) = T_{\text{amb}} + P R_{\text{th}}(1 - e^{-t/\tau})$ checked at $t = \tau$ (`63.21%`), $3\tau$ (`95.02%`), and steady state; series chain $T_j = T_{\text{amb}} + P \sum R_{\text{th},i}$ | `< 0.5%` relative error |
| `LK_OPV1` | Inverting ($-R_f/R_{\text{in}}$), non-inverting ($1 + R_f/R_1$), voltage follower (`1.0`), finite-$A_v$ gain error, single-pole $-3\text{ dB}$ frequency $f_p(1 + A_v \beta)$, rail clamping at `U_max` / `U_min` | `< 0.5%` relative error |
| `LK_LISN` | Swept-frequency port impedance $\lvert Z_{\text{DUT}}(f) \rvert$ and phase across `10 kHz – 30 MHz` vs. exact analytical formula and CISPR 16-1-2 / CISPR 25 curves (converging to `50 Ω` in the EMC band) | `< 1%` relative error |
| `REL_INDUCTOR` + `NONLIN_REL` | Linear divider $\Phi = NI / (R_{m1} + R_{m2})$ and $L_{\text{eq}} = N^2 / R_{m,\text{eq}}$; nonlinear flux vs. Froelich / Tanh / Arctangent / PWL closed-form curves across linear, knee, and deep saturation; Faraday EMF $v = N \, d\Phi/dt$ | `< 0.5%` relative error |

### Tier 2: Independent External Reference Tools & Classic `.ipes` Regression

- **Python reference solver (`scripts/verify_new_components.py`)**: Uses installed `numpy` + `scipy` (`scipy.integrate.solve_ivp`, `scipy.signal.freqs`) as an independent ODE/AC reference solver. Compares GeckoCIRCUITS headless simulation waveforms against `scipy` reference traces (RMSE and max relative error `< 1%`).
- **Optional `ngspice` cross-check hook**: Automatically runs matching SPICE netlists when `ngspice` is available on `PATH` (currently not installed in this environment).
- **Classic `.ipes` regression (`ClassicCompatibilityTest.java`)**: Upgrade assertions for `OpAmp.ipes`, `BuckBoost_thermal.ipes`, and `ThreePhase-VSR_10kW_thermal.ipes` from finite-value smoke checks to quantitative physical assertions.

### Tier 3: Automated Physics Plausibility Checks

Run on **every** simulation test that reads outputs from the new components:

- **Finite-signal gate**: No `NaN`, no `Inf`, non-empty time grid.
- **Power & energy conservation**: $\lvert P_{\text{in}} - (P_{\text{out}} + P_{\text{loss}} + dE/dt) \rvert / P_{\text{in}} < 1\%$ in steady state.
- **Passivity & sign bounds**:
  - Resistive and semiconductor losses $\ge 0$.
  - For constant positive heat injection: $T_j(t) \ge T_{\text{amb}}$ and monotonically rising toward steady state.
  - Op-Amp output strictly bounded within $[U_{\min} - \varepsilon,\; U_{\max} + \varepsilon]$.
  - LISN port impedance passive: $\operatorname{Re}\{Z(j\omega)\} \ge 0$ across the full sweep.
  - Nonlinear reluctance monotonicity $d\Phi/dF > 0$ and $\lvert \Phi \rvert \le \Phi_{\text{sat}}$ for smooth saturation curves (`FROELICH`, `TANH`, `ARCTANGENT`).
- **Energy View consistency**: Energy & Power Ledger totals (`Input`, `Output`, `Losses`, `η`) match raw waveform integrals.

---

## Master Implementation Task List (Progress Tracker)

### Phase 1: Thermal Elements (`TH_AMBIENT` [48], `TH_PvCHIP` [41], `TH_MODUL` [42])
- [x] `T1.1` Update `CircuitTypCore.isBranchComponent()` for `TH_PvCHIP` and `TH_MODUL`.
- [x] `T1.2` Register `TH_AMBIENT` (`VoltageSourceStamper`) and `TH_PvCHIP` (`CurrentSourceStamper`) in `StamperRegistry.java`, and pin/expand `TH_AMBIENT` and `TH_MODUL` in `NetlistBuilder.java`.
- [x] `T1.3` Wire `TH_PvCHIP` semiconductor coupling (`coupledReferenceID` / `parameterString[]`) in `HeadlessSimulationEngine.java` with constant-loss fallback.
- [x] `T1.4` Verify terminal geometry in `ComponentTerminals.java`, `geometry.ts`, and `symbols.tsx` against `BuckBoost_thermal.ipes` and `ThreePhase-VSR_10kW_thermal.ipes`.
- [x] `T1.5` Enable types `41`, `42`, `48` in `componentSchema.ts` and add UX improvements in `PropertiesPanel.tsx` (coupled/constant picker, thermal presets, live $\tau = R_{\text{th}} C_{\text{th}}$, hide raw `401` code).
- [x] `T1.6` Add Tier 1 JUnit tests (RC step response, series chain) + plausibility assertions.

### Phase 2: Operational Amplifier (`LK_OPV1` [22])
- [x] `T2.1` Implement macro-expansion in `NetlistBuilder.java` + rail-clamping solver update supporting `rIN`, `rOUT`, `Av`, `fp` (with clamped gain stage to prevent pole windup), `U_max`, and `U_min`. *(Note: classic `Ra`/`Rb` divider slots `param13`/`param14` are deferred.)*
- [x] `T2.2` Align 3-pin schematic mapping (`+`, `−`, `out`, with optional classic 4th-pin `ref` label fallback) in `ComponentTerminals.java` / `NetlistBuilder.java` with `OpAmp.ipes`.
- [x] `T2.3` Enable type `22` in `componentSchema.ts`, remove from `NON_BRANCH_COMPONENT_TYPES`, and update terminals to expose 3 schematic pins (`+`, `−`, `out`).
- [x] `T2.4` Sync 3-pin positions and labels in `frontend/src/model/geometry.ts` and `frontend/src/canvas/symbols.tsx`.
- [x] `T2.5` Add Op-Amp presets (*Ideal-ish*, *LM741*, *TL072*, *Rail-to-Rail*, *Custom*), parameter grouping, and `U_max > U_min` validation.
- [x] `T2.6` Add Tier 1 JUnit tests (inverting, non-inverting, follower, finite-$A_v$, $-3\text{ dB}$ frequency, rail saturation) + plausibility assertions.

### Phase 3: LISN (`LK_LISN` [13])
- [x] `T3.1` Implement `LK_LISN` macro-expansion (`L_line`, `C_line`, `R_damp`, `C_meas`, `R_meas`) in `NetlistBuilder.java`.
- [x] `T3.2` Enable type `13` in `componentSchema.ts`, remove from `NON_BRANCH_COMPONENT_TYPES`, and add compliance presets (`CISPR 16-1-2`, `CISPR 25`, `MIL-STD-461`, `Custom`) with `visibleWhen` custom fields.
- [x] `T3.3` Verify `LISNSymbol` pins and labels in `symbols.tsx` and `geometry.ts`.
- [x] `T3.4` Expose `LK_LISN` measurement port signals cleanly for scope and FFT probing.
- [x] `T3.5` Add Tier 1 JUnit tests (swept $|Z_{\text{DUT}}(f)|$, phase, passivity $\operatorname{Re}\{Z\} \ge 0$) vs. analytical CISPR curves.

### Phase 4: Reluctance Network Elements (`REL_INDUCTOR` [25], `NONLIN_REL` [52])
- [x] `T4.1` Wire schematic magnetic components (`REL_INDUCTOR`, `NONLIN_REL`, `REL_RELUCTANCE`, `REL_MMF`) from `NetlistBuilder.java` into `MagneticNetworkSolver` inside `HeadlessSimulationEngine.java`.
- [x] `T4.2` Couple `REL_INDUCTOR` winding current to MMF ($\Theta = N \cdot i$) and Faraday back-EMF ($v = N \, d\Phi/dt$) via `MagneticWinding`.
- [x] `T4.3` Wire `NONLIN_REL` to `NonlinearReluctance` (all 4 curve kinds) inside the Newton-Raphson loop.
- [x] `T4.4` Add `magnetic` (`Magnetic & Saturation`) group to `frontend/src/properties/paramGroups.ts`.
- [x] `T4.5` Enable types `25` and `52` in `componentSchema.ts` with clear UX (`Turns N`, `Curve Type` with formula hints, `Rm0`, `Φ_sat`, conditional `μ_r_sat`, core presets) and verify `ReluctanceSymbol` / geometry.
- [x] `T4.6` Add Tier 1 JUnit tests (linear reluctance divider, $L_{\text{eq}} = N^2 / R_m$, Faraday EMF, all 4 nonlinear saturation curves) + plausibility assertions.

### Phase 5: Energy View Classification & Ledger UX
- [x] `T5.1` Add explicit Energy View classification in `frontend/src/canvas/schematicOverlay.ts` for `TRANSFORMER` (23), `LK_LISN` (13, `reactive`), `LK_OPV1` (22, `auxiliary`), magnetic (`REL_*`, `NONLIN_REL`, `magnetic`), and thermal (`TH_*`, excluded) elements.
- [x] `T5.2` Update `frontend/src/canvas/Sheet.tsx` Energy & Power Ledger card to sort `source`/`load` first and replace `.slice(0, 8)` with a scrollable list or "Show all" toggle so `R_load` is never hidden.
- [x] `T5.3` Update `backend/gecko-mcp/src/main/java/gecko/mcp/ComponentCatalog.java` with all newly enabled components, presets, and parameter slots.
- [x] `T5.4` Add/update frontend unit tests for `schematicOverlay.ts`, `paramGroups.ts`, and `componentSchema.ts`.

### Cross-Verification & Quality Gates
- [x] `V1` Create `scripts/verify_new_components.py` (`numpy`/`scipy` independent ODE, frequency-domain, and root-finding reference solver; reports `ngspice` presence on `PATH` without executing SPICE decks) verifying `< 0.5%` thermal RMSE, `< 0.1%` nonlinear reluctance flux error, and `< 3%` time-domain stepped-sine AC checks for Op-Amp/LISN.
- [x] `V2` Add quantitative physical assertions for `OpAmp.ipes` (`OpAmpVerificationTest`), `BuckBoost_thermal.ipes`, and `ThreePhase-VSR_10kW_thermal.ipes` (`ThermalComponentsVerificationTest`) alongside `ClassicCompatibilityTest`.
- [x] `V3` Run contract & audit tests: `ComponentSmokeTest`, `ComprehensiveComponentAuditTest`, `ParameterAndTerminalContractTest`, and `CatalogSlotCrossCheckTest`.
- [x] `V4` Run automated Tier 3 plausibility checks across all new test circuits (finite signals, power conservation, passivity/sign bounds, Energy View ledger consistency).
