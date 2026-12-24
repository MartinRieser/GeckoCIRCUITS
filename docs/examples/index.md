---
title: GeckoCIRCUITS Examples Library
---

# GeckoCIRCUITS Examples Library

A comprehensive collection of power electronics circuit examples demonstrating real-world applications and design techniques.

## Quick Start

1. **Browse by Category** - Navigate to the topic folder below
2. **Open Circuit** - Load the `.ipes` file in GeckoCIRCUITS
3. **Read Documentation** - Each example has documentation with theory and exercises
4. **Run & Experiment** - Modify parameters and observe results

## Example Categories

| Category | Description | Examples |
|----------|-------------|----------|
| [**Basic Topologies**](basic/index.md) | Fundamental DC-DC converter circuits | Buck, Boost, Flyback, Forward |
| [**Power Supplies**](power-supplies/index.md) | Isolated and regulated power supplies | LLC, DAB, PFC |
| [**Motor Drives**](motor-drives/index.md) | Electric motor control systems | BLDC, PMSM FOC, Induction |
| [**Thermal**](thermal/index.md) | Thermal analysis and design | Loss Calculation, Heatsink |
| [**Automotive**](automotive/index.md) | EV and charging applications | OBC, DC Fast Charger, Traction |
| [**Renewable Energy**](renewable/index.md) | Solar and wind applications | PV Inverter, Wind Converter |

## Examples by Difficulty

### Beginner
| Example | Category | Description |
|---------|----------|-------------|
| [Buck Converter](basic/buck.md) | Basic | Step-down DC-DC |
| [Boost Converter](basic/boost.md) | Basic | Step-up DC-DC |

### Intermediate
| Example | Category | Description |
|---------|----------|-------------|
| [Flyback Converter](basic/flyback.md) | Basic | Isolated DC-DC |
| [Forward Converter](basic/forward.md) | Basic | Isolated step-down |
| [PFC Converters](power-supplies/pfc.md) | Power Supplies | Power factor correction |
| [EV Charger](automotive/ev-charger.md) | Automotive | Level 2 AC charging |

### Advanced
| Example | Category | Description |
|---------|----------|-------------|
| [LLC Resonant](power-supplies/llc.md) | Power Supplies | Resonant converter |
| [DAB Converter](power-supplies/dab.md) | Power Supplies | Bidirectional isolated |
| [PMSM FOC](motor-drives/pmsm-foc.md) | Motor Drives | Field-oriented control |
| [BLDC Control](motor-drives/bldc.md) | Motor Drives | Trapezoidal commutation |
| [Onboard Charger](automotive/obc.md) | Automotive | Bidirectional OBC |
| [Traction Inverter](automotive/traction.md) | Automotive | EV motor drive |
| [Solar Inverter](renewable/solar.md) | Renewable | Grid-tied PV inverter |

## Repository Locations

- **`examples/`** — 31 curated quick-open circuits (`buck.ipes`, `boost.ipes`, `flyback.ipes`, `pfc_boost.ipes`, `inverter.ipes`, `spwm_inverter_deadtime.ipes`, plus conducted-EMC LISN, multi-op-amp analog filter, coupled electro-thermal, nonlinear magnetics, and multi-domain showcase benches) indexed by `examples/manifest.json` for **File > Open Example...**. See [`examples/README.md`](https://github.com/MartinRieser/GeckoCIRCUITS/blob/main/examples/README.md).
- **`resources/projects/`** — Reference power electronics models (`buck_sampled_50v_to_10v.ipes`, `interleaved_pfc_50v.ipes`, `llc_resonant_400v_24v.ipes`).
- **`resources/application_examples/` & `resources/tutorials/`** — Educational ETH Zurich converter, thermal, EMI, and drive circuit collections.

## Running Examples

All examples run in the modern GeckoCIRCUITS GUI (desktop app or from source).

### 1. In the Desktop App
- **Double-click** any `.ipes` circuit file in your system file manager to open it directly.
- Or launch **GeckoCIRCUITS**, select **File > Open**, and browse to the circuit file in `resources/`.
- You can also **drag and drop** any `.ipes` file directly onto the editor canvas.

### 2. Running from Source
If running from a repository checkout, start the local editor and engine:

```bash
# Windows
run-gecko.bat

# Linux / macOS
./run-gecko.sh
```

Once the editor opens in your browser or application window:
- Click **File > Open** or drag-and-drop any `.ipes` file onto the canvas.
- Or browse built-in circuits under the **Examples** menu in the top toolbar.
- Click **▶ Run Simulation** in the right sidebar to run the solver and view waveforms.

## Related Resources

- [**Tutorials**](../tutorials/index.md) - Step-by-step learning guides
- [**Articles**](../articles/index.md) - Technical papers and application notes

## Contributing

To contribute new examples:
1. Include complete documentation with theory and exercises
2. Test circuits in GeckoCIRCUITS before submitting
3. Ensure all referenced files are included

---
*GeckoCIRCUITS Examples Library v1.0*
*Last updated: 2026-02*
