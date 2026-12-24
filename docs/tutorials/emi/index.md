---
title: EMI/EMC
description: Electromagnetic interference and filter design
---

# EMI/EMC

Electromagnetic interference and filter design in GeckoCIRCUITS.

## Overview

| Section | Title | Difficulty |
|---------|-------|------------|
| [601](#601-emi-filter-basics) | EMI Filter Basics | Intermediate |
| [602](#602-cmdm-filters) | CM/DM Filters | Advanced |

## Learning Objectives

- Understand common-mode (CM) and differential-mode (DM) noise generation
- Design multi-stage EMI filters for power converters
- Use Line Impedance Stabilization Network (LISN) models
- Analyze filter insertion loss and attenuation characteristics

## Contents

### 601: EMI Filter Basics
- Principles of conducted emissions and frequency spectra
- Insertion loss definition and measurement methods
- Inductor parasitics (parallel capacitance) and capacitor ESR/ESL effects

### 602: CM/DM Filters
- Common-mode chokes and differential-mode filtering stages
- Damping resistors to prevent filter resonance
- LISN circuit modeling for standard conducted emission compliance

## Native `LK_LISN` Block (Type 13)

GeckoCIRCUITS includes a built-in Line Impedance Stabilization Network (`LK_LISN`, type 13) that macro-expands into `L_line`, `C_meas`, `R_meas`, `C_line`, and `R_damp` and automatically exposes the measurement port signal `<name>_meas` for scope and FFT probing:

| Preset (`param0`) | Standard | `L_line` | `C_meas` | `R_meas` | `C_line` | `R_damp` |
|---|---|---|---|---|---|---|
| `0` | **CISPR 16-1-2 / V-AMN** | 50 µH | 0.1 µF | 50 Ω | 1 µF | 5 Ω |
| `1` | **CISPR 25 (Automotive)** | 5 µH | 0.1 µF | 50 Ω | 1 µF | 1 Ω |
| `2` | **MIL-STD-461 (Aerospace)** | 50 µH | 0.25 µF | 50 Ω | 8 µF | 0.01 Ω |
| `3` | **Custom** | user | user | user | user | user |

### Conducted-EMI (`dBµV`) FFT Analysis

In the Oscilloscope **FFT** panel, switch the display mode to **Conducted EMI (dBµV)** (or click the 1-click **LISN EMI (dBµV)** button automatically shown when a `*_meas` signal is active). It calls `POST /gecko/api/v1/analysis/cispr16` (`Cispr16Fft`) and provides:

- Optional **Blackman** windowing to suppress non-coherent spectral leakage
- Log-frequency spectrum with max-hold peak bucketing (up to 250 buckets) and automatic Y-axis headroom above 120 dBµV
- **CISPR 16 Class A/B** and **CISPR 25 Class 3/5** quasi-peak limit overlays with worst-case margin readouts
- Top-12 conducted-EMI peaks table (`f`, `V_rms`, `dBµV`, `Limit`, `Margin`)

## Related Resources

- [AC-DC Rectifiers Tutorial Series](../acdc/index.md)
- [DC-AC Inverters Tutorial Series](../dcac/index.md)
