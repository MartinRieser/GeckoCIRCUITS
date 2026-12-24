"""Independent scipy cross-verification for thermal, analog, EMC, and nonlinear-magnetics GeckoCIRCUITS components.

Reads actual GeckoCIRCUITS simulation traces exported by:
  mvn -q test -pl backend/gecko-simulation-core -Dtest=CrossVerificationTraceExporterTest
and compares them against independent numpy/scipy ODE, frequency-domain, and root-finding
reference solutions, plus Tier 3 physics plausibility assertions.
"""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.integrate import solve_ivp
from scipy.optimize import brentq


REPO_ROOT = Path(__file__).resolve().parent.parent
TRACES_PATH = REPO_ROOT / "backend" / "gecko-simulation-core" / "target" / "cross-verify" / "traces.json"


def export_traces() -> dict:
    cmd = [
        "mvn",
        "-q",
        "test",
        "-pl",
        "backend/gecko-simulation-core",
        "-Dtest=CrossVerificationTraceExporterTest",
    ]
    print("Exporting GeckoCIRCUITS traces via Maven...")
    res = subprocess.run(cmd, cwd=REPO_ROOT, shell=(sys.platform == "win32"))
    if res.returncode != 0:
        raise RuntimeError(f"Maven trace export failed with code {res.returncode}")
    return json.loads(TRACES_PATH.read_text(encoding="utf-8"))


def verify_thermal_cauer(data: dict) -> None:
    p_w = data["power_w"]
    rth = data["rth"]
    cth = data["cth"]
    t_amb = data["t_amb"]
    t = np.asarray(data["t"], dtype=float)
    tj = np.asarray(data["tj"], dtype=float)

    # Independent scipy ODE solve: Cth * dT/dt = P - (T - Tamb) / Rth
    sol = solve_ivp(
        lambda _t, y: [(p_w - (y[0] - t_amb) / rth) / cth],
        (t[0], t[-1]),
        [t_amb],
        t_eval=t,
        rtol=1e-9,
        atol=1e-11,
    )
    tj_ref = sol.y[0]
    t_steady = t_amb + p_w * rth
    rmse_pct = 100.0 * float(np.sqrt(np.mean((tj - tj_ref) ** 2))) / t_steady
    max_err_pct = 100.0 * float(np.max(np.abs(tj - tj_ref))) / t_steady

    # Plausibility
    assert np.all(np.isfinite(tj)), "thermal Tj has non-finite values"
    assert np.all(tj >= t_amb - 1e-3), "thermal Tj dropped below Tamb"
    assert np.all(np.diff(tj) >= -1e-3), "thermal Tj not monotonically rising"
    assert rmse_pct < 0.5, f"thermal RMSE too high: {rmse_pct:.3f}%"
    assert max_err_pct < 1.0, f"thermal max error too high: {max_err_pct:.3f}%"
    print(f"[PASS] thermal_cauer: RMSE={rmse_pct:.4f}%, max_err={max_err_pct:.4f}%")


def verify_opamp(data: dict) -> None:
    u_min = data["u_min"]
    u_max = data["u_max"]
    sat_out = np.asarray(data["sat_out"], dtype=float)
    ac_freqs = np.asarray(data["ac_freqs"], dtype=float)
    ac_peaks = np.asarray(data["ac_peaks"], dtype=float)
    v_amp = data["v_amp"]
    av = data["av"]
    fp = data["fp"]
    g0_ideal = data["g0_ideal"]
    beta = 1.0 / g0_ideal

    # Rail clamping plausibility
    assert np.all(np.isfinite(sat_out)), "op-amp sat_out non-finite"
    assert np.all((sat_out >= u_min - 0.05) & (sat_out <= u_max + 0.05)), "op-amp exceeded rails"
    assert abs(sat_out[-1] - u_min) < 0.06, f"op-amp failed to clamp at u_min: {sat_out[-1]}"

    # Independent frequency-domain transfer function H(jw) = A(jw) / (1 + beta * A(jw))
    max_err_pct = 0.0
    for f, measured_peak in zip(ac_freqs, ac_peaks):
        a_jw = av / (1.0 + 1j * (f / fp))
        h_jw = a_jw / (1.0 + beta * a_jw)
        ref_peak = v_amp * abs(h_jw)
        err_pct = 100.0 * abs(measured_peak - ref_peak) / ref_peak
        max_err_pct = max(max_err_pct, err_pct)
        assert err_pct < 3.0, f"op-amp AC mismatch at {f} Hz: {err_pct:.3f}%"

    print(f"[PASS] opamp: clamp={sat_out[-1]:.3f} V, max_AC_err={max_err_pct:.3f}%")


def verify_lisn_cispr16(data: dict) -> None:
    l_line = data["l_line"]
    c_meas = data["c_meas"]
    r_meas = data["r_meas"]
    freqs = np.asarray(data["freqs"], dtype=float)
    z_mag = np.asarray(data["z_mag"], dtype=float)

    max_err_pct = 0.0
    for f, measured in zip(freqs, z_mag):
        w = 2.0 * np.pi * f
        y1 = 1.0 / (1j * w * l_line)
        y2 = 1.0 / (r_meas + 1.0 / (1j * w * c_meas))
        z_ref = 1.0 / (y1 + y2)
        assert z_ref.real >= 0.0, f"LISN passive violation at {f} Hz"
        err_pct = 100.0 * abs(measured - abs(z_ref)) / abs(z_ref)
        max_err_pct = max(max_err_pct, err_pct)
        assert err_pct < 3.0, f"LISN |Z| mismatch at {f} Hz: {err_pct:.3f}%"

    print(f"[PASS] lisn_cispr16: max_|Z|_err={max_err_pct:.3f}%, passive=True")


def _flux_curve(kind: str, f_drop: float, p0: float, phi_sat: float, mu_r_sat: float) -> float:
    if kind == "FROELICH":
        return p0 * f_drop / (1.0 + p0 * abs(f_drop) / phi_sat)
    if kind == "TANH":
        return phi_sat * float(np.tanh(p0 * f_drop / phi_sat))
    if kind == "ARCTANGENT":
        return (2.0 * phi_sat / np.pi) * float(np.arctan(np.pi * p0 * f_drop / (2.0 * phi_sat)))
    if kind == "PIECEWISE_LINEAR":
        knee = phi_sat / p0
        if abs(f_drop) <= knee:
            return p0 * f_drop
        p_sat = p0 / mu_r_sat
        return float(np.sign(f_drop)) * (phi_sat + p_sat * (abs(f_drop) - knee))
    raise ValueError(f"Unknown curve kind: {kind}")


def verify_nonlin_rel(data: dict) -> None:
    p0 = 1.0 / data["rm0"]
    rm_air = data["rm_air"]
    phi_sat = data["phi_sat"]
    mu_r_sat = data["mu_r_sat"]
    mmfs = data["mmfs"]

    max_err_pct = 0.0
    for kind, curve_data in data["curves"].items():
        phis = curve_data["phi"]
        prev_phi = -1.0
        for f_src, phi_meas in zip(mmfs, phis):
            # Independent scipy root-finding for F_src = F_core + Phi(F_core) * Rm_air
            f_core_ref = brentq(
                lambda fc: fc + _flux_curve(kind, fc, p0, phi_sat, mu_r_sat) * rm_air - f_src,
                0.0,
                f_src,
                xtol=1e-12,
                rtol=1e-12,
            )
            phi_ref = _flux_curve(kind, f_core_ref, p0, phi_sat, mu_r_sat)
            err_pct = 100.0 * abs(phi_meas - phi_ref) / max(1e-12, phi_ref)
            max_err_pct = max(max_err_pct, err_pct)
            assert err_pct < 0.1, f"NONLIN_REL {kind} F={f_src}: err={err_pct:.4f}%"
            assert phi_meas > prev_phi, f"NONLIN_REL {kind} not strictly monotone"
            if kind != "PIECEWISE_LINEAR":
                assert phi_meas <= phi_sat * (1.0 + 1e-6), f"NONLIN_REL {kind} exceeded Phi_sat"
            prev_phi = phi_meas

    print(f"[PASS] nonlin_rel (4 curves): max_flux_err={max_err_pct:.6f}%, monotone=True")


def verify_thermal_feedback(data: dict) -> None:
    v_dc = data["v_dc"]
    r0 = data["r0"]
    alpha = data["alpha"]
    rth = data["rth"]
    cth = data["cth"]
    t_amb = data["t_amb"]
    t = np.asarray(data["t"], dtype=float)
    tj = np.asarray(data["tj"], dtype=float)

    # Independent scipy nonlinear ODE: Cth dT/dt = V^2/(R0*(1+alpha*(T-Tamb))) - (T-Tamb)/Rth
    sol = solve_ivp(
        lambda _t, y: [((v_dc ** 2) / (r0 * (1.0 + alpha * (y[0] - t_amb))) - (y[0] - t_amb) / rth) / cth],
        (t[0], t[-1]),
        [t_amb],
        t_eval=t,
        rtol=1e-9,
        atol=1e-11,
    )
    tj_ref = sol.y[0]
    p0 = (v_dc ** 2) / r0
    dt_eq = (-1.0 + float(np.sqrt(1.0 + 4.0 * alpha * rth * p0))) / (2.0 * alpha)
    tj_eq = t_amb + dt_eq
    rmse_pct = 100.0 * float(np.sqrt(np.mean((tj - tj_ref) ** 2))) / tj_eq
    eq_err = abs(float(tj[-1]) - tj_eq)

    assert np.all(np.isfinite(tj)), "thermal_feedback Tj non-finite"
    assert rmse_pct < 1.5, f"thermal_feedback RMSE too high: {rmse_pct:.3f}%"
    assert eq_err < 0.3, f"thermal_feedback steady-state error too high: {eq_err:.3f} C"
    print(f"[PASS] thermal_feedback: RMSE={rmse_pct:.4f}%, eq_err={eq_err:.4f} C (Tj_eq={tj_eq:.2f} C)")


def verify_shared_core_transformer(data: dict) -> None:
    rm = data["rm"]
    n1 = data["n1"]
    n2 = data["n2"]
    leakage = data["leakage"]
    r_load = data["r_load"]
    freq = data["freq"]
    dt = data["dt"]
    vp = np.asarray(data["vp"], dtype=float)
    vs = np.asarray(data["vs"], dtype=float)
    ip = np.asarray(data["ip"], dtype=float)

    p_core = 1.0 / rm
    l11 = (n1 ** 2) * p_core * (1.0 + leakage)
    l22 = (n2 ** 2) * p_core * (1.0 + leakage)
    m = n1 * n2 * p_core
    w = 2.0 * np.pi * freq

    # Independent AC phasor solution of [[jwL11, jwM], [jwM, Rload + jwL22]] [I1, I2]^T = [Vp, 0]^T
    z_mat = np.array([[1j * w * l11, 1j * w * m], [1j * w * m, r_load + 1j * w * l22]], dtype=complex)
    i_phasor = np.linalg.solve(z_mat, np.array([1.0, 0.0], dtype=complex))
    ratio_ref = abs(-r_load * i_phasor[1])

    start = max(0, len(vp) - int(round(0.04 / dt)))
    vp_rms = float(np.sqrt(np.mean(vp[start:] ** 2)))
    vs_rms = float(np.sqrt(np.mean(vs[start:] ** 2)))
    ratio_meas = vs_rms / vp_rms
    ratio_err_pct = 100.0 * abs(ratio_meas - ratio_ref) / ratio_ref

    p_in = abs(float(np.mean(vp[start:] * ip[start:])))
    p_out = float(np.mean((vs[start:] ** 2) / r_load))
    p_err_pct = 100.0 * abs(p_in - p_out) / max(1e-9, p_in)

    assert ratio_err_pct < 1.5, f"transformer ratio err={ratio_err_pct:.3f}%"
    assert p_err_pct < 3.0, f"transformer power balance err={p_err_pct:.3f}%"
    print(f"[PASS] shared_core_transformer: ratio_err={ratio_err_pct:.4f}%, power_err={p_err_pct:.4f}%")


def verify_opamp_slew(data: dict) -> None:
    sr = data["slew_rate"]
    v_step = data["v_step"]
    t = np.asarray(data["t"], dtype=float)
    v_out = np.asarray(data["v_out"], dtype=float)

    # GeckoCIRCUITS logs the solved state of [t, t+dt] at index i
    dt = float(t[1] - t[0]) if len(t) > 1 else 0.0
    v_ref = np.minimum(v_step, sr * (t + dt))
    rmse_pct = 100.0 * float(np.sqrt(np.mean((v_out - v_ref) ** 2))) / v_step
    i_lo = int(np.argmax(v_out >= 1.0))
    i_hi = int(np.argmax(v_out >= 9.0))
    slope = (v_out[i_hi] - v_out[i_lo]) / (t[i_hi] - t[i_lo])
    slope_err_pct = 100.0 * abs(slope - sr) / sr

    assert rmse_pct < 0.2, f"opamp_slew RMSE too high: {rmse_pct:.3f}%"
    assert slope_err_pct < 3.0, f"opamp_slew slope err too high: {slope_err_pct:.3f}%"
    print(f"[PASS] opamp_slew: RMSE={rmse_pct:.4f}%, slope_err={slope_err_pct:.4f}%")


def verify_cispr16_fft(data: dict) -> None:
    fs = data["sample_rate"]
    f1, a1 = data["f1"], data["a1"]
    f2, a2 = data["f2"], data["a2"]
    base_f = data["base_frequency"]
    rect_mag = np.asarray(data["rect_mag"], dtype=float)
    bm_mag = np.asarray(data["bm_mag"], dtype=float)
    n = int(data["resampled_n"])

    # Independent numpy.fft.rfft reference (RMS magnitude scaling)
    t = np.arange(n, dtype=float) / fs
    x = a1 * np.sin(2.0 * np.pi * f1 * t) + a2 * np.sin(2.0 * np.pi * f2 * t)
    freqs = np.arange(len(rect_mag), dtype=float) * base_f

    spec_rect = np.abs(np.fft.rfft(x)) * (2.0 / (n * np.sqrt(2.0)))
    k1 = int(np.argmin(np.abs(freqs - f1)))
    k2 = int(np.argmin(np.abs(freqs - f2)))

    # Peak RMS magnitudes must match both analytical tones within 1%
    err1_pct = 100.0 * abs(float(rect_mag[k1]) - a1 / np.sqrt(2.0)) / (a1 / np.sqrt(2.0))
    err2_pct = 100.0 * abs(float(rect_mag[k2]) - a2 / np.sqrt(2.0)) / (a2 / np.sqrt(2.0))
    # Also confirm agreement with numpy.fft.rfft at the same bins
    rfft_err1_pct = 100.0 * abs(float(rect_mag[k1]) - float(spec_rect[k1])) / float(spec_rect[k1])
    # Strict Blackman sidelobe suppression check on the non-coherent tone pair
    leak_base_f = data["leakage_base_frequency"]
    leak_rect = np.asarray(data["leakage_rect_mag"], dtype=float)
    leak_bm = np.asarray(data["leakage_bm_mag"], dtype=float)
    leak_freqs = np.arange(len(leak_rect), dtype=float) * leak_base_f
    mid_k = int(np.argmin(np.abs(leak_freqs - 300_000.0)))
    suppression_ratio = float(leak_bm[mid_k]) / max(1e-12, float(leak_rect[mid_k]))

    assert err1_pct < 1.0, f"cispr16_fft tone1 err={err1_pct:.3f}%"
    assert err2_pct < 1.0, f"cispr16_fft tone2 err={err2_pct:.3f}%"
    assert rfft_err1_pct < 1.0, f"cispr16_fft vs rfft err={rfft_err1_pct:.3f}%"
    assert suppression_ratio < 0.25, (
        f"cispr16_fft Blackman did not suppress non-coherent sidelobes: ratio={suppression_ratio:.4f}"
    )
    print(
        f"[PASS] cispr16_fft: tone1_err={err1_pct:.4f}%, tone2_err={err2_pct:.4f}%, "
        f"rfft_err={rfft_err1_pct:.4f}%, bm_sidelobe_ratio={suppression_ratio:.4f}"
    )


def main() -> int:
    ngspice = shutil.which("ngspice")
    print(f"Optional external tool ngspice: {'FOUND at ' + ngspice if ngspice else 'not installed (using scipy reference solver)'}")
    traces = export_traces()
    verify_thermal_cauer(traces["thermal_cauer"])
    verify_opamp(traces["opamp"])
    verify_lisn_cispr16(traces["lisn_cispr16"])
    verify_nonlin_rel(traces["nonlin_rel"])
    verify_thermal_feedback(traces["thermal_feedback"])
    verify_shared_core_transformer(traces["shared_core_transformer"])
    verify_opamp_slew(traces["opamp_slew"])
    verify_cispr16_fft(traces["cispr16_fft"])
    print("ALL 8 CROSS-VERIFICATION GATES PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
