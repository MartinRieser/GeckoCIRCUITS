---
title: Thermal Simulation
description: Semiconductor loss calculation, thermal modeling, and heatsink design
---

# Thermal Simulation

Power semiconductor loss calculation and thermal modeling for reliable converter design in GeckoCIRCUITS.

## Available Tutorials and Project Files

| Tutorial | Title | Difficulty | Validated Circuit File | Description |
|:---|:---|:---|:---|:---|
| [501](loss-calculation.md) | [Loss Calculation](loss-calculation.md) | Intermediate | [`loss-calculation.ipes`](loss-calculation.ipes) | Buck-boost converter with semiconductor conduction & switching loss models |
| [502](junction-temperature.md) | [Junction Temperature](junction-temperature.md) | Advanced | [`junction-temperature.ipes`](junction-temperature.ipes) | 10 kW Three-Phase VSR with dynamic Cauer/Foster thermal impedance network |
| [503](heatsink-design.md) | [Heatsink Design](heatsink-design.md) | Advanced | [`heatsink-design.ipes`](heatsink-design.ipes) | Power stage thermal budgeting, heatsink selection ($R_{th,ha} = 0.8\text{ K/W}$), and cooling |

## Learning Objectives

- Calculate conduction and switching losses in IGBTs, MOSFETs, and diodes
- Model thermal impedance networks (Foster and Cauer representations)
- Simulate transient and steady-state semiconductor junction temperatures
- Size heatsinks for natural and forced-air convection cooling
- Inspect thermal waveforms and loss metrics via GeckoCIRCUITS GUI and MCP tools

## Quick Reference

### Thermal Resistance Chain

![Thermal Resistance Chain](thermal-resistance-chain.svg)

$$
T_j = T_a + P_{loss} \cdot (R_{th,jc} + R_{th,ch} + R_{th,ha})
$$

### Loss Equations

**Conduction Loss:**
- IGBT: $P_{cond} = V_{ce0} \cdot I_c + R_{on} \cdot I_c^2$
- Diode: $P_{cond} = V_f \cdot I_d + R_d \cdot I_d^2$

**Switching Loss:**

$$
P_{sw} = (E_{on} + E_{off}) \cdot f_{sw} \cdot \left(\frac{V_{dc}}{V_{ref}}\right) \cdot \left(\frac{I_c}{I_{ref}}\right)
$$

### Schematic Thermal Elements (`TH_AMBIENT`, `TH_PvCHIP`, `TH_MODUL`)

In addition to `TH_RTH` (46), `TH_CTH` (47), `TH_FLOW` (44), and `TH_TEMP` (45), schematics directly support:

- **`TH_AMBIENT` (type 48)** — 1-pin ambient temperature boundary condition (°C) pinned relative to thermal ground `0 °C` (backward-compatible with classic `TREF` zero-reference blocks).
- **`TH_PvCHIP` (type 41)** — Chip power loss injector supporting constant loss mode (`param0 = 401`, `Pv` in Watts) or live coupled loss mode (`param0 = 403`, tracking dissipated power of a linked semiconductor or resistor). In coupled mode, optional closed-loop electro-thermal feedback is configured via `param2` (`temp_coeff`: $\alpha$ [1/K] for $R(T) = R_0(1 + \alpha \Delta T)$ on resistors/switches/MOSFETs, or positive $k_T$ [V/K] for $V_f(T) = V_{f0} - k_T \Delta T$ on diodes/IGBTs/thyristors) and `param3` (`ref_temp` $T_0$, default `25 °C`).
- **`TH_MODUL` (type 42)** — Thermal module macro-expanded into a Cauer RC stage (`Rth` chip-to-heatsink, `Cth` chip-to-thermal-ground, initial temperature `T0`) with quick package presets (`TO-220`, `TO-247`, `IGBT Mod`, `SiC Mod`) and live time constant $\tau = R_{th} C_{th}$ in the Properties Panel.

When `TH_PvCHIP` elements are present, the **Energy View** ledger displays a **Thermal Heat** summary summing their injected power (`I(<name>)`, `Ploss_<target>`, or `P_loss_<target>`).

## Related Resources

- [DC-DC Converter Tutorials](../dcdc/index.md)
- [DC-AC Inverter Tutorials](../dcac/index.md)
- [Analysis Tools in Getting Started](../../getting-started/analysis-tools.md)
