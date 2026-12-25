"""Independent Python/SciPy ODE cross-verification for GeckoCIRCUITS motor models.

Exports real GeckoCIRCUITS traces via:
  mvn -q test -pl backend/gecko-simulation-core -Dtest=MotorCrossVerificationTraceExporterTest
and compares them against independent numpy/scipy solve_ivp dq ODE integrations
(SPMSM, IPMSM, SynRM) and analytical 120-deg trapezoidal BLDC back-EMF.
"""

from __future__ import annotations

import importlib.util
import json
import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.integrate import solve_ivp


REPO_ROOT = Path(__file__).resolve().parent.parent
TRACES_PATH = (
    REPO_ROOT
    / "backend"
    / "gecko-simulation-core"
    / "target"
    / "cross-verify"
    / "motor_traces.json"
)


def export_traces() -> dict:
    cmd = [
        "mvn",
        "-q",
        "test",
        "-pl",
        "backend/gecko-simulation-core",
        "-Dtest=MotorCrossVerificationTraceExporterTest",
    ]
    print("Exporting GeckoCIRCUITS motor traces via Maven...")
    res = subprocess.run(cmd, cwd=REPO_ROOT, shell=(sys.platform == "win32"))
    if res.returncode != 0:
        raise RuntimeError(f"Maven trace export failed with code {res.returncode}")
    return json.loads(TRACES_PATH.read_text(encoding="utf-8"))


def solve_dq_reference(data: dict) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    rs = data["rs"]
    ld = data["ld"]
    lq = data["lq"]
    psi_m = data["psi_m"]
    p = data["p"]
    j = data["j"]
    b = data["b"]
    t_load = data["t_load"]
    v_peak = data["v_peak"]
    w_src = 2.0 * np.pi * data["f_elec"]
    omega0 = data["omega0"]
    theta0 = data["theta0"]
    t = np.asarray(data["t"], dtype=float)

    def rhs(ti: float, y: np.ndarray) -> list[float]:
        id_i, iq_i, omega_m, theta_m = y
        theta_e = p * theta_m
        omega_e = p * omega_m
        # GeckoCIRCUITS QUELLE_SIN: v(t) = Vpk * sin(w*t - phase_rad)
        va = v_peak * np.sin(w_src * ti)
        vb = v_peak * np.sin(w_src * ti - 2.0 * np.pi / 3.0)
        vc = v_peak * np.sin(w_src * ti + 2.0 * np.pi / 3.0)
        # Amplitude-invariant Park transform (d aligned with phase A at theta_e = 0)
        vd = (2.0 / 3.0) * (
            va * np.cos(theta_e)
            + vb * np.cos(theta_e - 2.0 * np.pi / 3.0)
            + vc * np.cos(theta_e + 2.0 * np.pi / 3.0)
        )
        vq = (-2.0 / 3.0) * (
            va * np.sin(theta_e)
            + vb * np.sin(theta_e - 2.0 * np.pi / 3.0)
            + vc * np.sin(theta_e + 2.0 * np.pi / 3.0)
        )
        did = (vd - rs * id_i + omega_e * lq * iq_i) / ld
        diq = (vq - rs * iq_i - omega_e * (ld * id_i + psi_m)) / lq
        te = 1.5 * p * (psi_m * iq_i + (ld - lq) * id_i * iq_i)
        domega = (te - b * omega_m - t_load) / j
        return [did, diq, domega, omega_m]

    sol = solve_ivp(rhs, (t[0], t[-1]), [0.0, 0.0, omega0, theta0], t_eval=t, rtol=1e-9, atol=1e-11)
    id_ref, iq_ref, omega_ref, _ = sol.y
    te_ref = 1.5 * p * (psi_m * iq_ref + (ld - lq) * id_ref * iq_ref)
    return id_ref, iq_ref, te_ref, omega_ref


def verify_dq_case(name: str, data: dict) -> None:
    id_ref, iq_ref, te_ref, w_ref = solve_dq_reference(data)
    id_g = np.asarray(data["id"], dtype=float)
    iq_g = np.asarray(data["iq"], dtype=float)
    te_g = np.asarray(data["Te"], dtype=float)
    w_g = np.asarray(data["omega_m"], dtype=float)

    for arr, label in [(id_g, "id"), (iq_g, "iq"), (te_g, "Te"), (w_g, "omega_m")]:
        assert np.all(np.isfinite(arr)), f"{name}: non-finite values in {label}"

    i_scale = max(1.0, float(np.max(np.hypot(id_ref, iq_ref))))
    te_scale = max(0.5, float(np.max(np.abs(te_ref))))
    w_scale = max(1.0, float(np.max(np.abs(w_ref))))

    err_id = 100.0 * float(np.sqrt(np.mean((id_g - id_ref) ** 2))) / i_scale
    err_iq = 100.0 * float(np.sqrt(np.mean((iq_g - iq_ref) ** 2))) / i_scale
    err_te = 100.0 * float(np.sqrt(np.mean((te_g - te_ref) ** 2))) / te_scale
    err_w = 100.0 * float(np.sqrt(np.mean((w_g - w_ref) ** 2))) / w_scale

    assert err_id < 1.0, f"{name} id RMSE {err_id:.3f}% >= 1.0%"
    assert err_iq < 1.0, f"{name} iq RMSE {err_iq:.3f}% >= 1.0%"
    assert err_te < 1.0, f"{name} Te RMSE {err_te:.3f}% >= 1.0%"
    assert err_w < 1.0, f"{name} omega_m RMSE {err_w:.3f}% >= 1.0%"
    print(
        f"[PASS] {name}: RMSE id={err_id:.4f}%, iq={err_iq:.4f}%, "
        f"Te={err_te:.4f}%, omega_m={err_w:.4f}%"
    )


def _trap_120_shape(theta_e: np.ndarray) -> np.ndarray:
    ang = np.mod(theta_e, 2.0 * np.pi)
    out = np.zeros_like(ang)
    for idx, a in enumerate(ang):
        if a < np.pi / 6.0:
            out[idx] = a / (np.pi / 6.0)
        elif a < 5.0 * np.pi / 6.0:
            out[idx] = 1.0
        elif a < 7.0 * np.pi / 6.0:
            out[idx] = 1.0 - (a - 5.0 * np.pi / 6.0) / (np.pi / 6.0)
        elif a < 11.0 * np.pi / 6.0:
            out[idx] = -1.0
        else:
            out[idx] = -1.0 + (a - 11.0 * np.pi / 6.0) / (np.pi / 6.0)
    return out


def verify_bldc(data: dict) -> None:
    psi_m = data["psi_m"]
    omega_e = data["omega_e"]
    u = np.asarray(data["u"], dtype=float)
    v = np.asarray(data["v"], dtype=float)
    w = np.asarray(data["w"], dtype=float)

    assert np.all(np.isfinite(u)) and np.all(np.isfinite(v)) and np.all(np.isfinite(w))
    v_ll_uv = np.abs(u - v)
    v_ll_vw = np.abs(v - w)
    v_ll_wu = np.abs(w - u)
    peak_meas = float(np.max(np.maximum(v_ll_uv, np.maximum(v_ll_vw, v_ll_wu))))
    peak_ref = 2.0 * omega_e * psi_m
    err_pct = 100.0 * abs(peak_meas - peak_ref) / peak_ref
    assert err_pct < 2.0, f"BLDC peak LL EMF err={err_pct:.3f}% (got {peak_meas:.3f} V vs {peak_ref:.3f} V)"
    print(f"[PASS] bldc_trapezoidal: peak_Vll={peak_meas:.3f} V (ref={peak_ref:.3f} V, err={err_pct:.4f}%)")


def solve_im_reference(data: dict) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    rs = data["rs"]
    lls = data["lls"]
    lm = data["lm"]
    rr = data["rr"]
    llr = data["llr"]
    p = data["p"]
    j = data["j"]
    b = data["b"]
    v_peak = data["v_peak"]
    w_src = 2.0 * np.pi * data["f_elec"]
    t = np.asarray(data["t"], dtype=float)

    ls = lls + lm
    lr = llr + lm
    det = ls * lr - lm * lm
    inv_ls = lr / det
    inv_lr = ls / det
    inv_m = lm / det

    def rhs(ti: float, y: np.ndarray) -> list[float]:
        psi_sa, psi_sb, psi_ra, psi_rb, omega_m = y
        omega_e = p * omega_m
        # GeckoCIRCUITS QUELLE_SIN: v(t) = Vpk * sin(w*t - phase_rad)
        va = v_peak * np.sin(w_src * ti)
        vb = v_peak * np.sin(w_src * ti - 2.0 * np.pi / 3.0)
        vc = v_peak * np.sin(w_src * ti + 2.0 * np.pi / 3.0)
        v_sa = (2.0 / 3.0) * (va - 0.5 * vb - 0.5 * vc)
        v_sb = (vb - vc) / np.sqrt(3.0)

        i_sa = inv_ls * psi_sa - inv_m * psi_ra
        i_sb = inv_ls * psi_sb - inv_m * psi_rb
        i_ra = -inv_m * psi_sa + inv_lr * psi_ra
        i_rb = -inv_m * psi_sb + inv_lr * psi_rb

        dpsi_sa = v_sa - rs * i_sa
        dpsi_sb = v_sb - rs * i_sb
        dpsi_ra = -omega_e * psi_rb - rr * i_ra
        dpsi_rb = omega_e * psi_ra - rr * i_rb
        te = 1.5 * p * (psi_sa * i_sb - psi_sb * i_sa)
        domega = (te - b * omega_m) / j
        return [dpsi_sa, dpsi_sb, dpsi_ra, dpsi_rb, domega]

    sol = solve_ivp(rhs, (t[0], t[-1]), [0.0, 0.0, 0.0, 0.0, 0.0], t_eval=t, rtol=1e-9, atol=1e-11)
    psi_sa, psi_sb, psi_ra, psi_rb, omega_ref = sol.y
    i_sa_ref = inv_ls * psi_sa - inv_m * psi_ra
    i_sb_ref = inv_ls * psi_sb - inv_m * psi_rb
    te_ref = 1.5 * p * (psi_sa * i_sb_ref - psi_sb * i_sa_ref)
    return i_sa_ref, i_sb_ref, te_ref, omega_ref


def verify_im_case(name: str, data: dict) -> None:
    ia_ref, ib_ref, te_ref, w_ref = solve_im_reference(data)
    ia_g = np.asarray(data["ialpha"], dtype=float)
    ib_g = np.asarray(data["ibeta"], dtype=float)
    te_g = np.asarray(data["Te"], dtype=float)
    w_g = np.asarray(data["omega_m"], dtype=float)

    for arr, label in [(ia_g, "ialpha"), (ib_g, "ibeta"), (te_g, "Te"), (w_g, "omega_m")]:
        assert np.all(np.isfinite(arr)), f"{name}: non-finite values in {label}"

    i_scale = max(1.0, float(np.max(np.hypot(ia_ref, ib_ref))))
    te_scale = max(1.0, float(np.max(np.abs(te_ref))))
    w_scale = max(1.0, float(np.max(np.abs(w_ref))))

    err_ia = 100.0 * float(np.sqrt(np.mean((ia_g - ia_ref) ** 2))) / i_scale
    err_ib = 100.0 * float(np.sqrt(np.mean((ib_g - ib_ref) ** 2))) / i_scale
    err_te = 100.0 * float(np.sqrt(np.mean((te_g - te_ref) ** 2))) / te_scale
    err_w = 100.0 * float(np.sqrt(np.mean((w_g - w_ref) ** 2))) / w_scale

    assert err_ia < 1.0, f"{name} ialpha RMSE {err_ia:.3f}% >= 1.0%"
    assert err_ib < 1.0, f"{name} ibeta RMSE {err_ib:.3f}% >= 1.0%"
    assert err_te < 1.0, f"{name} Te RMSE {err_te:.3f}% >= 1.0%"
    assert err_w < 1.0, f"{name} omega_m RMSE {err_w:.3f}% >= 1.0%"
    print(
        f"[PASS] {name}: RMSE ialpha={err_ia:.4f}%, ibeta={err_ib:.4f}%, "
        f"Te={err_te:.4f}%, omega_m={err_w:.4f}%"
    )


def verify_dc_case(name: str, data: dict) -> None:
    t = np.asarray(data["t"], dtype=float)
    ia_g = np.asarray(data["ia"], dtype=float)
    te_g = np.asarray(data["Te"], dtype=float)
    w_g = np.asarray(data["omega_m"], dtype=float)
    for arr, label in [(ia_g, "ia"), (te_g, "Te"), (w_g, "omega_m")]:
        assert np.all(np.isfinite(arr)), f"{name}: non-finite values in {label}"

    if name == "pm_dc":
        v_dc = data["v_dc"]
        ra, la, km = data["ra"], data["la"], data["km"]
        v_br, i_eps = data["v_brush"], data["i_eps"]
        j, b, t_load = data["j"], data["b"], data["t_load"]

        def rhs(_ti: float, y: np.ndarray) -> list[float]:
            ia, w = y
            v_brush = v_br * np.tanh(ia / i_eps)
            dia = (v_dc - ra * ia - km * w - v_brush) / la
            te = km * ia
            dw = (te - b * w - t_load) / j
            return [dia, dw]

        sol = solve_ivp(rhs, (t[0], t[-1]), [0.0, 0.0], t_eval=t, rtol=1e-9, atol=1e-11)
        ia_ref, w_ref = sol.y
        te_ref = km * ia_ref
    else:
        v_peak, w_src = data["v_peak"], 2.0 * np.pi * data["f_elec"]
        ra, la, kf = data["ra"], data["la"], data["kf"]
        rf, lf, i_sat, sigma = data["rf"], data["lf"], data["i_sat"], data["sigma"]
        v_br, i_eps, j, b = data["v_brush"], data["i_eps"], data["j"], data["b"]

        def rhs(ti: float, y: np.ndarray) -> list[float]:
            ia, w = y
            v = v_peak * np.sin(w_src * ti)
            u = ia / i_sat
            denom = 1.0 + abs(u)
            f_u = u / denom
            df_di = (1.0 / (denom * denom)) / i_sat
            l_eff = la + sigma * lf + (1.0 - sigma) * lf * i_sat * df_di
            phi = kf * i_sat * f_u
            v_brush = v_br * np.tanh(ia / i_eps)
            dia = (v - (ra + rf) * ia - phi * w - v_brush) / l_eff
            te = phi * ia
            dw = (te - b * w) / j
            return [dia, dw]

        sol = solve_ivp(rhs, (t[0], t[-1]), [0.0, 0.0], t_eval=t, rtol=1e-9, atol=1e-11)
        ia_ref, w_ref = sol.y
        u_ref = ia_ref / i_sat
        te_ref = kf * i_sat * (u_ref / (1.0 + np.abs(u_ref))) * ia_ref

    i_scale = max(1.0, float(np.max(np.abs(ia_ref))))
    te_scale = max(0.5, float(np.max(np.abs(te_ref))))
    w_scale = max(1.0, float(np.max(np.abs(w_ref))))
    err_i = 100.0 * float(np.sqrt(np.mean((ia_g - ia_ref) ** 2))) / i_scale
    err_te = 100.0 * float(np.sqrt(np.mean((te_g - te_ref) ** 2))) / te_scale
    err_w = 100.0 * float(np.sqrt(np.mean((w_g - w_ref) ** 2))) / w_scale
    assert err_i < 1.0, f"{name} ia RMSE {err_i:.3f}% >= 1.0%"
    assert err_te < 1.0, f"{name} Te RMSE {err_te:.3f}% >= 1.0%"
    assert err_w < 1.0, f"{name} omega_m RMSE {err_w:.3f}% >= 1.0%"
    print(f"[PASS] {name}: RMSE ia={err_i:.4f}%, Te={err_te:.4f}%, omega_m={err_w:.4f}%")


def main() -> None:
    has_motulator = importlib.util.find_spec("motulator") is not None
    if has_motulator:
        print("Optional reference library 'motulator' is installed.")
    else:
        print("Note: optional 'motulator' package is not installed; using independent SciPy ODE reference.")

    traces = export_traces()
    for name in ("spmsm", "ipmsm", "synrm"):
        verify_dq_case(name, traces[name])
    verify_bldc(traces["bldc"])
    verify_im_case("im_cage", traces["im_cage"])
    for name in ("pm_dc", "universal_ac"):
        verify_dc_case(name, traces[name])
    print("All motor drive cross-verification checks PASSED.")


if __name__ == "__main__":
    main()
