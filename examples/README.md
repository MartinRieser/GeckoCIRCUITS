# GeckoCIRCUITS Circuit Examples

This directory contains curated educational and reference circuit models in native `.ipes` ASCII format.
These files can be opened directly in GeckoCIRCUITS via **File → Open...** or explored inside the application
using **File → Open Example...**.

| File | Category | Circuit Name | Description |
|---|---|---|---|
| [`all_domains_smart_buck_bench.ipes`](./all_domains_smart_buck_bench.ipes) | Power Electronics | **All-Domains Smart Buck (LISN + Saturable L + Thermal + Op-Amp Sense)** | Multi-domain showcase uniting CISPR-25 LISN, saturable REL_INDUCTOR/NONLIN_REL choke, TH_PvCHIP/TH_MODUL/TH_AMBIENT thermal path, and dual LK_OPV1 sensing. |
| [`emc_saturable_buck_thermal.ipes`](./emc_saturable_buck_thermal.ipes) | Power Electronics | **Multi-Domain Buck (CISPR-16 LISN + Saturable Choke + Thermal)** | Coupled 4-domain buck converter combining CISPR 16-1-2 LISN EMC sensing, a saturable REL_INDUCTOR/NONLIN_REL choke, and a dual-chip Cauer thermal stack. |
| [`three_limb_ecore_reluctance.ipes`](./three_limb_ecore_reluctance.ipes) | Magnetics & Power | **Three-Limb E-Core Magnetic Network with Asymmetric Air Gaps** | Nonlinear 3-limb E-core reluctance circuit excited by a 300 A-turns 50 Hz MMF source with asymmetric air gaps (10 vs 40 kA/Wb) on the outer legs. |
| [`saturable_buck_inductor.ipes`](./saturable_buck_inductor.ipes) | Magnetics & Power | **Buck Converter with Saturable Power Inductor (Shark-Fin Ripple)** | 48 V to 23 V 20 kHz buck converter using a REL_INDUCTOR coupled to an arctangent NONLIN_REL core, exhibiting classic shark-fin current ripple near saturation. |
| [`nonlin_rel_four_curves.ipes`](./nonlin_rel_four_curves.ipes) | Magnetics & Power | **Nonlinear Reluctance B-H Curve Benchmark (4 Core Models)** | Single 50 Hz 250 A-turns MMF source driving four parallel air-gap + NONLIN_REL branches comparing Froelich, Tanh, Arctangent, and Piecewise-Linear saturation. |
| [`opamp_precision_rectifier.ipes`](./opamp_precision_rectifier.ipes) | Analog & Filter | **Active Precision Full-Wave Rectifier & Envelope Averager** | Two-op-amp super-diode precision full-wave rectifier accurately rectifying a 0.5 Vpk 500 Hz signal (below silicon diode threshold) with active DC envelope averaging. |
| [`opamp_state_variable_filter.ipes`](./opamp_state_variable_filter.ipes) | Analog & Filter | **3-Op-Amp State-Variable Universal Filter (HP / BP / LP)** | Kerwin-Huelsman-Newcomb (KHN) 3-op-amp state-variable filter (f0=1 kHz, Q=2) separating a 3-tone input (150 Hz / 1 kHz / 6 kHz) into simultaneous HP, BP, and LP outputs. |
| [`opamp_sallen_key_butterworth.ipes`](./opamp_sallen_key_butterworth.ipes) | Analog & Filter | **4th-Order Sallen-Key Butterworth Low-Pass Filter (1 kHz)** | Cascaded 2-stage unity-gain Sallen-Key 4th-order Butterworth low-pass filter (fc = 1 kHz, -80 dB/dec) cleanly separating 200 Hz passband from 5 kHz stopband. |
| [`opamp_instrumentation_amp.ipes`](./opamp_instrumentation_amp.ipes) | Analog & Filter | **3-Op-Amp Instrumentation Amplifier (CMRR Showcase)** | Classic 3-op-amp instrumentation amplifier (gain 11) rejecting an 8 Vpp 50 Hz common-mode interference while amplifying a 0.6 Vpp 500 Hz differential signal. |
| [`dual_lisn_emi_filter_bench.ipes`](./dual_lisn_emi_filter_bench.ipes) | Power Electronics | **Dual-LISN EMI Filter Benchmark (Raw vs LC-Filtered Buck)** | Side-by-side CISPR-16 LISN benchmark comparing conducted emissions of an unfiltered 25 kHz buck converter against an identical LC-filtered buck. |
| [`aerospace_mil461_buckboost_emc.ipes`](./aerospace_mil461_buckboost_emc.ipes) | Power Electronics | **Avionics Buck-Boost with MIL-STD-461 LISN & Thermal** | 28 V avionics bus inverting buck-boost converter fed through a MIL-STD-461 LISN (50 uH / 0.25 uF / 50 Ohm) with coupled thermal model in a 50 C bay. |
| [`automotive_cispr25_boost_emc.ipes`](./automotive_cispr25_boost_emc.ipes) | Power Electronics | **Automotive 12V-24V Boost with CISPR-25 LISN & Pi Filter** | 12 V automotive boost converter (50 kHz) fed through a CISPR-25 LISN (5 uH / 50 Ohm) and a damped LC Pi EMI input filter. |
| [`boost_thermal_cascade.ipes`](./boost_thermal_cascade.ipes) | Power Electronics | **Boost Converter with 4-Stage Cauer Thermal Cascade** | 24 V to 48 V 25 kHz boost converter with a 4-stage multi-layer Cauer thermal model (die -> package -> heatsink -> 35 C ambient). |
| [`hbridge_inverter_thermal.ipes`](./hbridge_inverter_thermal.ipes) | Power Electronics | **H-Bridge 50 Hz Inverter with 4-Switch Thermal Stack** | 48 V full-bridge 50 Hz inverter feeding an LC-filtered 8 Ohm load with four coupled TH_PvCHIP loss injectors summed into per-leg Cauer thermal modules. |
| [`sync_buck_dual_thermal.ipes`](./sync_buck_dual_thermal.ipes) | Power Electronics | **Synchronous Buck with Dual-MOSFET Thermal Tree** | 48 V to 12 V 50 kHz synchronous buck with independent high-side and low-side MOSFET loss injection, TIM resistances, shared heatsink, and 40 C ambient. |
| [`saturable_choke_reluctance.ipes`](./saturable_choke_reluctance.ipes) | Magnetics & Power | **Saturable Power Choke & Nonlinear Magnetic Reluctance** | AC-driven saturable choke (REL_INDUCTOR coupled to tanh NONLIN_REL core) paired with a series air-gap magnetic reluctance divider driven into core saturation. |
| [`opamp_active_filter_limiter.ipes`](./opamp_active_filter_limiter.ipes) | Analog & Filter | **Two-Stage Op-Amp Active Filter & Precision Limiter** | Cascaded inverting active low-pass filter (fc = 530 Hz, gain -2) rejecting 20 kHz carrier noise followed by a rail-clamped +/-5 V non-inverting precision limiter. |
| [`buck_lisn_thermal.ipes`](./buck_lisn_thermal.ipes) | Power Electronics | **EMC Buck Converter (CISPR-16 LISN + Coupled Thermal)** | 48 V to 24 V buck converter fed through a CISPR 16-1-2 LISN with coupled dual-chip Cauer thermal network and shared heatsink. |
| [`spwm_inverter_deadtime.ipes`](./spwm_inverter_deadtime.ipes) | Power Electronics | **Closed-Loop SPWM Inverter with Dead-Time (50 Hz)** | Full-bridge 50 Hz inverter with PI regulator and 1.0 µs dead-time shoot-through prevention. |
| [`buck.ipes`](./buck.ipes) | Power Electronics | **DC-DC Buck Converter (Sampled 0.5ms Control)** | 50V to 10V buck converter with 50 Hz input ripple, 2 kHz (0.5ms) discrete S/H control and feedforward. |
| [`sync_buck.ipes`](./sync_buck.ipes) | Power Electronics | **Synchronous Buck Converter (50 kHz)** | High-efficiency step-down converter with complementary active MOSFET switching. |
| [`boost.ipes`](./boost.ipes) | Power Electronics | **DC-DC Boost Converter (Step-Up)** | Step-up converter (12V to 24V) with boost inductor and fast recovery diode. |
| [`buck_boost.ipes`](./buck_boost.ipes) | Power Electronics | **Inverting Buck-Boost Converter (-16V)** | Negative voltage step-up/step-down converter (24V to -16V) with single inductor. |
| [`flyback.ipes`](./flyback.ipes) | Power Electronics | **Flyback Isolated DC-DC Converter** | Galvanically isolated converter with magnetically coupled inductors (k=0.999). |
| [`closed_loop_buck.ipes`](./closed_loop_buck.ipes) | Power Electronics | **Closed-Loop Regulated Buck (PI Control)** | Voltage-mode DC-DC converter regulated to 12.0V by embedded PI script block. |
| [`inverter.ipes`](./inverter.ipes) | Power Electronics | **Single-Phase H-Bridge Inverter (50 Hz)** | Full-bridge DC-AC inverter converting 40V DC bus into 50 Hz sinusoidal AC. |
| [`pfc_boost.ipes`](./pfc_boost.ipes) | Power Electronics | **Active PFC Boost Pre-Regulator (50 Hz)** | Active Power Factor Correction converter regulating 24V AC to 50V DC bus. |
| [`rectifier.ipes`](./rectifier.ipes) | Power Electronics | **Diode Bridge Rectifier (AC to DC)** | Full-bridge Graetz diode rectifier with capacitive reservoir smoothing filter. |
| [`three_scopes.ipes`](./three_scopes.ipes) | Analog & Filter | **Multi-Instrument RLC (Osci 1 & Osci 2)** | Second-order series RLC resonator with multi-instrument oscilloscope monitoring. |
| [`rlc.ipes`](./rlc.ipes) | Analog & Filter | **RLC Resonant Circuit** | Underdamped second-order series RLC transient step response. |
| [`rc.ipes`](./rc.ipes) | Analog & Filter | **RC Low-Pass Filter** | First-order RC filter demonstrating step response and exponential charging. |

## Usage

1. **In GeckoCIRCUITS GUI**: Select **File → Open Example...** from the top menu to browse with search and descriptions, or click **Open Examples Folder in Explorer** to browse this directory.
2. **Open directly**: In GeckoCIRCUITS, choose **File → Open...** and select any `.ipes` file from this folder.
3. **Headless / Automation**: Use `scripts/verify-examples.py` or the REST API `POST /gecko/api/v1/simulations` to simulate these files programmatically.
