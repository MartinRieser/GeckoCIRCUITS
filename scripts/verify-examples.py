#!/usr/bin/env python3
"""Example-circuit quality gate for the GeckoCIRCUITS web editor.

Extracts every example embedded in frontend/src/model/examples.ts, runs it
headlessly through the REST simulation engine, and asserts that

  1. the simulation completes,
  2. every signal named in dataContainerSignals[] is recorded,
  3. the time vector spans the file's tDURATION,
  4. recorded signals are finite and non-degenerate (no NaN blow-ups, no
     stuck-at-constant traces),
  5. per-example physics plausibility holds (steady-state windows, ripple
     bounds, power factor) - see ASSERTIONS below.

Exit code 0 = all examples PASS. This is the gate that must run before any
change to examples.ts (or to the engine semantics examples rely on) is
declared done; see .agents/skills/example-verification/SKILL.md.

Usage:
  python scripts/verify-examples.py                     # all examples
  python scripts/verify-examples.py --only pfc-boost    # subset
  python scripts/verify-examples.py --base-url http://localhost:8080

Requires a running backend:
  mvn -f pom.xml -pl backend/gecko-rest-api -am package -DskipTests
  java -jar backend/gecko-rest-api/target/gecko-rest-api.jar
"""

import argparse
import base64
import json
import math
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
EXAMPLES_TS = REPO / "frontend" / "src" / "model" / "examples.ts"
DEFAULT_BASE = "http://localhost:8080"
RUN_TIMEOUT_S = 300
POLL_INTERVAL_S = 0.5


# --------------------------------------------------------------------------
# Plausibility assertions per example id.
#
# Each check is (signal, window_fraction, function, min, max, label) where
# window_fraction selects the tail of the run (steady state) and function is
# applied to that window's samples. Windows are deliberately generous: the
# gate must catch broken physics (limit cycles, blow-ups, wrong topology),
# not quantise engineering taste.
# --------------------------------------------------------------------------
def _mean(x):
    return sum(x) / len(x)


def _pp(x):
    return max(x) - min(x)


def _pf(volt, curr, v_rms_expected):
    """Displacement/shape power factor of a rectified-current PFC stage."""
    p = sum(abs(u) * i for u, i in zip(volt, curr)) / len(volt)
    i_rms = math.sqrt(sum(i * i for i in curr) / len(curr))
    return p / (v_rms_expected * i_rms)


ASSERTIONS = {
    # 50V -> 10V buck converter with 50 Hz ripple, discrete S/H sampled control (0.5 ms) and feedforward
    "buck": [
        ("V(out)", 0.4, _mean, 9.8, 10.3, "regulated steady-state mean ~10.0 V"),
        ("V(in_tot)", 0.5, _pp, 9.5, 10.5, "input ripple ~10 Vpp (50 Hz 5Vpk)"),
        ("duty", 0.4, lambda x: max(x), 0.1, 0.9, "bounded duty cycle"),
    ],
    "sync-buck": [("V(out)", 0.4, _mean, 10.0, 14.0, "steady-state mean ~12 V")],
    # 12 V boost at D=0.5 -> ~24 V (12 ms covers the startup overshoot)
    "boost": [("V(out)", 0.25, _mean, 21.0, 27.0, "settled mean ~24 V")],
    # 24 V inverting buck-boost at D=0.40 -> ~-16 V
    "buck-boost": [("V(v_neg)", 0.4, _mean, -19.0, -13.0, "steady-state mean ~-16 V")],
    # closed-loop PI regulates 12.0 V
    "closed-loop-buck": [("v_out_scope", 0.5, _mean, 11.0, 13.0, "regulated 12 V")],
    # Graetz bridge on 24 Vrms (34 Vpk): bus sits just below the rectified peak with ~10 Vpp ripple
    "rectifier": [
        ("V(ac1|ac2)", 1.0, _pp, 60.0, 70.0, "AC swing ~68 Vpp (34 Vpk sine)"),
        ("V(dc_plus)", 0.3, _mean, 21.0, 28.0, "bus mean under 50 Ohm load (with 100 Hz ripple)"),
        ("V(dc_plus)", 0.3, lambda x: max(x), 29.0, 33.0, "bus peak ~30..32 V (peak - diode drops)"),
    ],
    # second-order RLC step: capacitor charges to the 24 V step (with ringing)
    "rlc": [("V(out)", 0.2, _mean, 21.0, 27.0, "settles to 24 V step")],
    # first-order RC step: capacitor charges to 10 V, never above
    "rc": [
        ("V(out)", 0.2, _mean, 8.0, 12.0, "settles to 10 V step"),
        ("V(out)", 1.0, lambda x: max(x), 0.0, 10.5, "no overshoot (first order)"),
    ],
    # series RLC step in the multi-scope demo: settles to the 24 V step
    "three-scopes": [("V(V_out)", 0.2, _mean, 21.0, 27.0, "settles to 24 V step")],
    # PFC: 50 V bus, bounded ripple, near-unity power factor (24 Vrms grid)
    "pfc-boost": [
        ("v_dc_meas", 0.6, _mean, 48.0, 52.0, "bus regulated to 50 V"),
        ("v_dc_meas", 0.6, _pp, 0.1, 20.0, "100 Hz ripple bounded (<20 Vpp)"),
        ("i_l", 0.6, _mean, 3.0, 6.0, "mean rectified current ~P/V_rec"),
    ],
    # closed-loop SPWM inverter: 50 Hz sine reference 20 Vpk, output regulated with dead-time
    "spwm-inverter-deadtime": [
        ("v_ref", 0.5, _pp, 35.0, 45.0, "v_ref 50 Hz swing ~40 Vpp"),
        ("v_meas", 0.5, _pp, 25.0, 40.0, "v_meas filtered AC swing ~32 Vpp"),
        ("v_err", 0.5, _pp, 10.0, 30.0, "v_err dynamic regulation error bounded"),
        ("gate_hi", 0.1, lambda x: max(x), 0.9, 1.1, "gate_hi switching"),
        ("gate_lo", 0.1, lambda x: max(x), 0.9, 1.1, "gate_lo switching"),
    ],
    # 48 V -> ~23 V buck converter with CISPR 16-1-2 LISN and coupled dual-chip Cauer thermal network
    "buck-lisn-thermal": [
        ("V(v_out)", 0.3, _mean, 21.0, 24.5, "buck steady-state mean ~23 V"),
        ("V(eut_in)", 0.3, _mean, 45.0, 50.0, "LISN EUT bus ~48 V DC"),
        ("LISN.1_meas", 0.3, _pp, 0.05, 15.0, "conducted EMI ripple at 50 Ohm port"),
        ("T_amb", 0.2, _mean, 24.5, 25.5, "ambient pinned to 25 C"),
        ("T_sink", 0.2, _mean, 27.0, 65.0, "shared heatsink rises above ambient"),
        ("Tj_M1", 0.2, _mean, 29.0, 110.0, "MOSFET junction rises above sink"),
        ("Tj_D1", 0.2, _mean, 29.0, 110.0, "diode junction rises above sink"),
    ],
    # Two-stage op-amp active low-pass filter (fc=530 Hz, Av=-2) + +/-5 V precision limiter
    "opamp-active-filter-limiter": [
        ("V(v_in)", 0.5, _pp, 2.8, 3.4, "composite 100 Hz + 20 kHz input ~3.2 Vpp"),
        ("V(v_filt)", 0.5, _pp, 3.6, 4.3, "filtered inverted 100 Hz ~3.93 Vpp"),
        ("V(v_clip)", 0.5, lambda x: max(x), 4.9, 5.1, "positive rail clamp at +5.0 V"),
        ("V(v_clip)", 0.5, lambda x: min(x), -5.1, -4.9, "negative rail clamp at -5.0 V"),
    ],
    # Saturable choke (REL_INDUCTOR + tanh NONLIN_REL) & series air-gap reluctance divider
    "saturable-choke-reluctance": [
        ("V(v_ac)", 0.5, _pp, 93.0, 99.0, "AC excitation ~96 Vpp (48 Vpk sine)"),
        ("I(Lrel.1)", 0.5, _pp, 6.0, 26.0, "peaky saturated choke current"),
        ("Phi_Lrel.1", 0.5, _pp, 0.0032, 0.0042, "core flux flattens near +/-2.0 mWb"),
        ("V(mmf_core)", 0.5, _pp, 320.0, 385.0, "majority of 400 A-turns drops on core"),
        ("I(Rm_sat)", 0.5, _pp, 0.0036, 0.0042, "reluctance divider flux saturates near +/-2.0 mWb"),
    ],
    # 48 V -> 12 V 50 kHz sync buck with dual-MOSFET thermal tree + TIMs to 40 C
    "sync-buck-dual-thermal": [
        ("V(v_out)", 0.3, _mean, 10.0, 14.5, "regulated ~12 V output"),
        ("T_amb", 0.2, _mean, 39.5, 40.5, "ambient pinned to 40 C"),
        ("T_sink", 0.2, _mean, 42.0, 95.0, "heatsink rises above 40 C ambient"),
        ("Tj_hi", 0.2, _mean, 44.0, 140.0, "high-side MOSFET junction heats above sink"),
        ("Tj_lo", 0.2, _mean, 43.0, 140.0, "low-side MOSFET junction heats above sink"),
    ],
    # 48 V H-bridge 50 Hz inverter with 4-switch thermal stack at 30 C ambient
    "hbridge-inverter-thermal": [
        ("V(out_a|out_b)", 0.5, _pp, 85.0, 102.0, "switched bridge swing ~96 Vpp"),
        ("V(load_p|out_b)", 0.5, _pp, 60.0, 115.0, "LC-filtered AC load swing"),
        ("T_amb", 0.25, _mean, 29.5, 30.5, "ambient pinned to 30 C"),
        ("T_plate", 0.25, _mean, 32.0, 95.0, "cold-plate rises above ambient"),
        ("Tj_legA", 0.25, _mean, 34.0, 140.0, "leg A junction rises above cold-plate"),
        ("Tj_legB", 0.25, _mean, 34.0, 140.0, "leg B junction rises above cold-plate"),
    ],
    # 24 V -> 48 V boost with 4-stage die->pkg->heatsink->35 C Cauer thermal cascade
    "boost-thermal-cascade": [
        ("V(v_out)", 0.3, _mean, 42.0, 50.0, "boost steady-state ~46 V"),
        ("T_amb", 0.2, _mean, 34.5, 35.5, "ambient pinned to 35 C"),
        ("T_sink", 0.2, _mean, 37.5, 95.0, "heatsink rises above ambient"),
        ("T_pkgM", 0.2, _mean, 39.0, 120.0, "package rises above heatsink"),
        ("Tj_M1", 0.2, _mean, 41.0, 150.0, "MOSFET junction hottest node"),
        ("Tj_D1", 0.2, _mean, 39.0, 150.0, "diode junction rises above sink"),
    ],
    # Automotive 12 V -> 24 V boost with CISPR-25 LISN (5 uH / 50 Ohm) and Pi filter
    "automotive-cispr25-boost-emc": [
        ("V(v_out)", 0.4, _mean, 20.0, 26.0, "boost steady-state ~23 V"),
        ("V(eut_in)", 0.4, _mean, 11.0, 13.0, "12 V automotive battery bus"),
        ("LISN.1_meas", 0.4, _pp, 0.002, 10.0, "attenuated CISPR-25 EMI ripple"),
    ],
    # 28 V avionics inverting buck-boost with MIL-STD-461 LISN & 50 C bay thermal
    "aerospace-mil461-buckboost-emc": [
        ("V(v_neg)", 0.3, _mean, -21.0, -14.0, "inverting output ~-17 V"),
        ("V(eut_in)", 0.3, _mean, 26.0, 30.0, "28 V avionics bus"),
        ("LISN.1_meas", 0.3, _pp, 0.05, 20.0, "MIL-STD-461 conducted EMI ripple"),
        ("T_bay", 0.2, _mean, 49.5, 50.5, "avionics bay pinned to 50 C"),
        ("Tj_M1", 0.2, _mean, 51.5, 130.0, "MOSFET junction rises above 50 C bay"),
    ],
    # Dual CISPR-16 LISN benchmark: unfiltered buck vs LC-filtered buck
    "dual-lisn-emi-filter-bench": [
        ("V(v_outA)", 0.4, _mean, 21.0, 25.0, "Channel A buck ~23 V"),
        ("V(v_outB)", 0.4, _mean, 21.0, 25.0, "Channel B buck ~23 V"),
        ("LISN_A_meas", 0.4, _pp, 1.0, 30.0, "unfiltered Channel A conducted EMI"),
        ("LISN_B_meas", 0.4, _pp, 0.005, 5.0, "LC-filtered Channel B reduced EMI"),
    ],
    # 3-op-amp instrumentation amp (G=11): rejects 8 Vpp 50 Hz CM, amplifies 0.6 Vpp 500 Hz diff
    "opamp-instrumentation-amp": [
        ("V(v_in_p)", 0.8, _pp, 7.5, 9.2, "common-mode + diff input ~8.6 Vpp"),
        ("V(v_out)", 0.8, _pp, 6.0, 7.2, "amplified diff output ~6.6 Vpp (CM rejected)"),
    ],
    # 4th-order Sallen-Key Butterworth LPF (fc=1 kHz): passes 200 Hz, crushes 5 kHz
    "opamp-sallen-key-butterworth": [
        ("V(v_in)", 0.5, _pp, 3.6, 4.2, "200 Hz + 5 kHz composite ~4.0 Vpp"),
        ("V(v_out)", 0.5, _pp, 1.85, 2.15, "200 Hz passband ~2.0 Vpp, 5 kHz rejected"),
    ],
    # KHN 3-op-amp state-variable filter (f0=1 kHz, Q=1.33): simultaneous HP, BP, LP
    "opamp-state-variable-filter": [
        ("V(v_in)", 0.5, _pp, 4.5, 6.2, "3-tone composite input (150 Hz + 1 kHz + 6 kHz)"),
        ("V(v_hp)", 0.5, _pp, 3.5, 5.5, "high-pass output (6 kHz + Q-peaked 1 kHz ~4.6 Vpp)"),
        ("V(v_bp)", 0.5, _pp, 2.0, 4.5, "band-pass output peaking at 1 kHz (~3.1 Vpp)"),
        ("V(v_lp)", 0.5, _pp, 3.5, 5.5, "low-pass output (150 Hz + Q-peaked 1 kHz ~4.6 Vpp)"),
    ],
    # Precision full-wave rectifier on 0.5 Vpk 500 Hz sine (<0.7 V diode drop)
    "opamp-precision-rectifier": [
        ("V(v_in)", 0.5, _pp, 0.95, 1.05, "0.5 Vpk sine input (1.0 Vpp)"),
        ("V(v_half)", 0.5, _pp, 0.42, 0.58, "half-wave rectified output ~0.5 Vpp"),
        ("V(v_avg)", 0.3, _mean, 0.25, 0.40, "active envelope average ~2*0.5/pi = 0.318 V"),
    ],
    # 4 parallel NONLIN_REL core models: Froelich, Tanh, Arctan, PWL
    "nonlin-rel-four-curves": [
        ("V(mmf_src)", 0.5, _pp, 485.0, 515.0, "250 A-turns pk sine (~500 pp)"),
        ("I(Rm_froelich)", 0.5, _pp, 0.0030, 0.0041, "Froelich core flux"),
        ("I(Rm_tanh)", 0.5, _pp, 0.0036, 0.0042, "Tanh core flux"),
        ("I(Rm_arctan)", 0.5, _pp, 0.0031, 0.0041, "Arctan core flux"),
        ("I(Rm_pwl)", 0.5, _pp, 0.0038, 0.0048, "PWL core flux"),
    ],
    # 48 V -> 23 V 20 kHz buck with saturable REL_INDUCTOR (I_knee = 8 A)
    "saturable-buck-inductor": [
        ("V(v_out)", 0.3, _mean, 20.0, 25.0, "buck output ~23 V"),
        ("I(L_sat)", 0.3, _mean, 6.0, 9.0, "DC load current ~7.7 A"),
        ("I(L_sat)", 0.3, _pp, 2.0, 18.0, "peaky shark-fin ripple current"),
        ("Phi_L_sat", 0.3, _mean, 6.0e-5, 1.65e-4, "core flux near saturation knee"),
    ],
    # 3-limb E-core nonlinear magnetic network with asymmetric air gaps
    "three-limb-ecore-reluctance": [
        ("I(Rm_center)", 0.5, _pp, 0.0045, 0.0076, "total center-limb flux"),
        ("I(Rm_limbL)", 0.5, _pp, 0.0025, 0.0040, "small-gap left limb carries higher flux"),
        ("I(Rm_limbR)", 0.5, _pp, 0.0018, 0.0038, "large-gap right limb carries lower flux"),
    ],
    # 4-domain buck: CISPR-16 LISN + saturable choke + dual-chip Cauer thermal
    "emc-saturable-buck-thermal": [
        ("V(v_out)", 0.3, _mean, 20.0, 25.0, "buck output ~23 V"),
        ("LISN.1_meas", 0.3, _pp, 0.05, 18.0, "CISPR-16 conducted EMI"),
        ("Phi_L_sat", 0.3, _mean, 3.5e-5, 1.05e-4, "choke flux approaching saturation"),
        ("T_amb", 0.2, _mean, 24.5, 25.5, "ambient pinned to 25 C"),
        ("T_sink", 0.2, _mean, 27.0, 70.0, "heatsink rises above ambient"),
        ("Tj_M1", 0.2, _mean, 29.0, 120.0, "MOSFET junction rises above sink"),
    ],
    # All-domains smart buck bench (LISN + saturable L + thermal + op-amp sense)
    "all-domains-smart-buck-bench": [
        ("V(v_out)", 0.3, _mean, 10.0, 13.0, "buck output ~11.5 V"),
        ("LISN.1_meas", 0.3, _pp, 0.01, 12.0, "CISPR-25 conducted EMI"),
        ("Phi_L_sat", 0.3, _mean, 1.5e-5, 1.0e-4, "saturable inductor flux"),
        ("V(v_cs_adc)", 0.3, _mean, 2.0, 3.6, "x10 op-amp shunt sense ~2.8 V"),
        ("V(v_fb_filt)", 0.3, _mean, -6.6, -4.8, "x-0.5 op-amp filtered feedback ~-5.75 V"),
        ("T_amb", 0.2, _mean, 29.5, 30.5, "ambient pinned to 30 C"),
        ("Tj_M1", 0.2, _mean, 31.0, 95.0, "MOSFET junction rises above 30 C"),
    ],
    # ------------------------------------------------------------------
    # Motor Drives suite (13 examples: PMSM, ASM, DC/Universal, SynRM/EESM)
    # ------------------------------------------------------------------
    "pmsm-6switch-shunt-flux-observer": [
        ("M1.omega_m", 0.2, _mean, 114.0, 126.0, "6-switch sensorless FOC tracks 120 rad/s"),
        ("w_est", 0.2, _mean, 114.0, 126.0, "Ortega flux observer PLL tracks true speed"),
        ("M1.Te", 0.2, _mean, 0.38, 0.68, "balances 0.50 Nm constant load + friction"),
        ("id_meas", 0.2, _mean, -0.5, 0.5, "d-axis current regulated near 0 A"),
        ("psi_a_est", 0.2, _pp, 0.075, 0.105, "observed rotor flux ~2*0.045 = 0.090 Wb pp"),
        ("psi_b_est", 0.2, _pp, 0.075, 0.105, "observed rotor flux ~2*0.045 = 0.090 Wb pp"),
        ("V(dc_bus)", 0.2, _mean, 46.5, 49.5, "48 V DC bus voltage"),
        ("V(ph_u)", 0.2, _pp, 42.0, 52.0, "full 0..48 V switching phase-leg voltage"),
        ("V(sh_u)", 0.2, _pp, 0.05, 0.50, "low-side 50 mOhm shunt drop"),
    ],
    "pmsm-open-loop-vf": [
        ("M1.omega_m", 0.2, _mean, 92.0, 108.0, "SPMSM reaches ~100 rad/s under open-loop I/f"),
        ("M1.Te", 0.2, _mean, 0.05, 1.0, "positive fan load torque"),
    ],
    "pmsm-closed-loop-foc-sensored": [
        ("M1.omega_m", 0.2, _mean, 114.0, 126.0, "sensored FOC tracks 120 rad/s"),
        ("M1.id", 0.2, _mean, -0.5, 0.5, "id regulated near 0 A"),
        ("M1.Te", 0.2, _mean, 0.45, 0.80, "electromagnetic torque balances 0.6 Nm load"),
    ],
    "pmsm-closed-loop-foc-sensorless": [
        ("M1.omega_m", 0.2, _mean, 142.0, 158.0, "sensorless back-EMF PLL tracks 150 rad/s"),
        ("w_est", 0.2, _mean, 142.0, 158.0, "PLL speed estimate tracks true speed"),
        ("M1.Te", 0.2, _mean, 1.6, 2.5, "balances 2.0 Nm load"),
    ],
    "asm-open-loop-dol-start": [
        ("M1.omega_m", 0.2, _mean, 130.0, 158.0, "4-pole IM settles just below 157.1 rad/s sync"),
        ("M1.slip", 0.2, _mean, 0.001, 0.20, "positive motoring slip"),
        ("M1.Te", 0.2, _mean, 1.0, 6.0, "balances quadratic fan load"),
    ],
    "asm-open-loop-vf-inverter": [
        ("M1.omega_m", 0.2, _mean, 105.0, 128.0, "IM follows 40 Hz V/f (~125.7 rad/s sync)"),
        ("f_cmd", 0.2, _mean, 39.0, 41.0, "ramped to 40 Hz"),
    ],
    "asm-closed-loop-slip-speed": [
        ("M1.omega_m", 0.2, _mean, 112.0, 128.0, "slip-compensated loop tracks 120 rad/s"),
        ("M1.Te", 0.2, _mean, 3.0, 5.2, "balances 4.0 Nm constant load"),
    ],
    "dc-motor-open-loop-step": [
        ("M1.omega_m", 0.2, _mean, 165.0, 200.0, "24 V PM DC motor settles near ~185 rad/s"),
        ("M1.Te", 0.2, _mean, 0.30, 0.58, "balances 0.4 Nm load + friction"),
    ],
    "dc-motor-closed-loop-cascade": [
        ("M1.omega_m", 0.2, _mean, 185.0, 215.0, "cascade PI chopper tracks 200 rad/s"),
        ("M1.Te", 0.2, _mean, 0.45, 0.85, "balances 0.6 Nm load + friction"),
    ],
    "universal-motor-ac-triac": [
        ("V(v_ac)", 0.5, _pp, 630.0, 670.0, "230 Vrms 50 Hz mains (~650 Vpp)"),
        ("M1.omega_m", 0.2, _mean, 40.0, 500.0, "universal motor accelerates under 60 deg TRIAC"),
        ("M1.Te", 0.2, _mean, 0.05, 5.0, "positive average motoring torque"),
    ],
    "synrm-open-loop-reluctance": [
        ("M1.omega_m", 0.2, _mean, 92.0, 108.0, "SynRM tracks 100 rad/s on pure reluctance torque"),
        ("M1.Te", 0.2, _mean, 0.7, 1.5, "balances 1.0 Nm load"),
    ],
    "synrm-closed-loop-mtpa": [
        ("M1.omega_m", 0.2, _mean, 114.0, 126.0, "SynRM MTPA closed loop tracks 120 rad/s"),
        ("M1.id", 0.2, _mean, 2.0, 20.0, "positive magnetizing d-axis current"),
        ("M1.Te", 0.2, _mean, 1.5, 2.6, "balances 2.0 Nm load"),
    ],
    "eesm-closed-loop-field-foc": [
        ("M1.omega_m", 0.2, _mean, 114.0, 126.0, "EESM stator FOC tracks 120 rad/s"),
        ("M1.if", 0.2, _mean, 4.5, 7.5, "24 V DC field excitation ~6 A"),
        ("M1.Te", 0.2, _mean, 1.9, 3.2, "balances 2.5 Nm load"),
    ],
}


# --------------------------------------------------------------------------
# examples.ts extraction
# --------------------------------------------------------------------------
def load_examples():
    src = EXAMPLES_TS.read_text(encoding="utf-8")
    consts = {m.group(1): m.group(2) for m in re.finditer(r"export const (\w+) = `((?:\\`|[^`])*)`;", src, re.S)}
    examples = []
    for m in re.finditer(r"id: '([\w-]+)',[\s\S]*?content: (\w+),", src):
        eid, const = m.group(1), m.group(2)
        if const not in consts:
            continue
        body = consts[const].replace("\\`", "`").replace("\\\\", "\\").replace("\\${", "${").lstrip("\n")
        sig_match = re.search(r"dataContainerSignals\[\][ ]?(/[^\n]*)", body)
        dur_match = re.search(r"tDURATION[ ]?([\d.eE+-]+)", body)
        signals = [s for s in (sig_match.group(1) if sig_match else "").strip().split("/") if s]
        examples.append({
            "id": eid,
            "content": body,
            "signals": signals,
            "duration": float(dur_match.group(1)) if dur_match else None,
        })
    return examples


# --------------------------------------------------------------------------
# REST engine
# --------------------------------------------------------------------------
def http_json(url, payload=None, timeout=60):
    data = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(
        url, data=data,
        headers={"Content-Type": "application/json"} if data else {},
        method="POST" if data is not None else "GET",
    )
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.load(r)


def server_alive(base):
    try:
        http_json(base + "/gecko/api/v1/circuits/catalog", timeout=5)
        return True
    except Exception:
        return False


def run_simulation(base, ipes_text):
    body = {"base64Circuit": base64.b64encode(ipes_text.encode("utf-8")).decode()}
    resp = http_json(base + "/gecko/api/v1/simulations", body)
    sid = resp["simulationId"]
    deadline = time.monotonic() + RUN_TIMEOUT_S
    while time.monotonic() < deadline:
        st = http_json(f"{base}/gecko/api/v1/simulations/{sid}")
        if st.get("status") in ("COMPLETED", "FAILED", "CANCELLED", "ERROR"):
            return st
        time.sleep(POLL_INTERVAL_S)
    raise TimeoutError(f"simulation {sid} did not finish within {RUN_TIMEOUT_S}s")


# --------------------------------------------------------------------------
# checks
# --------------------------------------------------------------------------
def check_example(ex, results):
    problems = []
    if not results:
        return ["no results returned"]

    t = results.get("time")
    if not t:
        return ["no time vector in results"]

    if ex["duration"]:
        if t[-1] < 0.9 * ex["duration"]:
            problems.append(f"time span {t[-1]:.4g}s << tDURATION {ex['duration']:.4g}s")

    warnings = results.get("warnings", [])
    for w in warnings:
        if "DRC_UNRESOLVED_SIGNAL" in w or "DRC_" in w:
            problems.append(f"simulation produced DRC warning: {w}")

    for sig in ex["signals"]:
        raw_data = results.get(sig)
        if raw_data is None:
            problems.append(f"recorded signal '{sig}' missing from results")
            continue
        try:
            data = [float(v) for v in raw_data]
        except (ValueError, TypeError):
            problems.append(f"signal '{sig}' contains non-numeric data")
            continue
        if any(not math.isfinite(v) for v in data):
            problems.append(f"signal '{sig}' contains NaN/inf")
            continue
        if min(data) == max(data):
            # A constant NONZERO trace is legitimate physics (DC input node of
            # a step-response example). Constant zero means the probe/script
            # tap is dangling - the signal name has no producer.
            if abs(max(data)) < 1e-9:
                problems.append(f"signal '{sig}' is stuck at 0 (dangling tap?)")
            continue
        peak = max(abs(v) for v in data)
        if peak > 1e6:
            problems.append(f"signal '{sig}' blew up (|max|={peak:.3g})")

    for sig, tail, fn, lo, hi, label in ASSERTIONS.get(ex["id"], []):
        data = results.get(sig)
        if not data:
            continue  # missing-signal already reported above
        n = len(data)
        window = data[int(n * (1 - tail)):]
        value = fn(window)
        ok = lo <= value <= hi
        mark = "OK " if ok else "FAIL"
        print(f"    [{mark}] {sig}: {label} = {value:.3g} (allowed {lo}..{hi})")
        if not ok:
            problems.append(f"plausibility: {sig} {label} = {value:.3g} outside [{lo}, {hi}]")

    # PFC power factor (needs both signals present)
    if ex["id"] == "pfc-boost":
        u, i = results.get("u_grid"), results.get("i_l")
        if u and i:
            n = min(len(u), len(i))
            tail = int(n * 0.4)
            pf = _pf(u[tail:n], i[tail:n], 24.0)
            ok = pf > 0.9
            print(f"    [{'OK ' if ok else 'FAIL'}] power factor = {pf:.3f} (>0.9)")
            if not ok:
                problems.append(f"plausibility: power factor {pf:.3f} <= 0.9")

    return problems


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--base-url", default=DEFAULT_BASE)
    ap.add_argument("--only", help="comma-separated example ids")
    args = ap.parse_args()

    if not EXAMPLES_TS.exists():
        sys.exit(f"examples file not found: {EXAMPLES_TS}")
    examples = load_examples()
    if args.only:
        wanted = {s.strip() for s in args.only.split(",")}
        examples = [e for e in examples if e["id"] in wanted]
    if not examples:
        sys.exit("no examples matched")

    if not server_alive(args.base_url):
        sys.exit(
            f"backend not reachable at {args.base_url}\n"
            "start it first:\n"
            "  mvn -f pom.xml -pl backend/gecko-rest-api -am package -DskipTests\n"
            "  java -jar backend/gecko-rest-api/target/gecko-rest-api.jar"
        )

    failures = 0
    for ex in examples:
        print(f"== {ex['id']} ({', '.join(ex['signals']) or 'no recorded signals'}) ...", flush=True)
        try:
            st = run_simulation(args.base_url, ex["content"])
        except Exception as e:  # noqa: BLE001 - report and continue with others
            print(f"    FAIL simulation could not run: {e}")
            failures += 1
            continue
        if st.get("status") != "COMPLETED":
            msg = (st.get("errorMessage") or "")[:200]
            print(f"    FAIL status={st.get('status')} {msg}")
            failures += 1
            continue
        problems = check_example(ex, st.get("results") or {})
        if problems:
            failures += 1
            for p in problems:
                print(f"    FAIL {p}")
        else:
            print("    PASS")

    print(f"\n{'ALL PASS' if failures == 0 else str(failures) + ' EXAMPLE(S) FAILED'} "
          f"({len(examples)} checked)")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
