/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations AG
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY
 *  WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 *  PARTICULAR PURPOSE.  See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS.  If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.mcp;

import gecko.core.simulation.SimulationResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Automated numerical trustworthiness verifier for GeckoCIRCUITS simulations:
 * checks timestep convergence ({@code dt} vs {@code dt/2}), solver cross-check
 * ({@code BE} vs {@code TRZ}), steady-state window drift, and NaN/Inf blowup.
 */
final class SimulationVerifier {

    private SimulationVerifier() {
    }

    /**
     * Verifies simulation numerical integrity by checking NaN/Inf/blowup sanity,
     * steady-state drift, timestep convergence ({@code dt} vs {@code dt/2}), and
     * optional solver cross-check ({@code BE} vs {@code TRZ}).
     *
     * @param args tool arguments containing {@code circuit_path}, optional {@code tolerance_pct},
     *             {@code check_solver}, and simulation options
     * @return verification report with overall status ({@code VERIFIED}/{@code WARNING}/{@code FAILED})
     */
    static Map<String, Object> verify(Map<String, Object> args) {
        Path path = IpesSupport.resolve(String.valueOf(args.get("circuit_path")));
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Circuit file not found: " + path);
        }
        double tolPct = args.get("tolerance_pct") instanceof Number n ? n.doubleValue() : 2.0;
        boolean checkSolver = !Boolean.FALSE.equals(args.get("check_solver"));
        double dt = args.get("dt") instanceof Number n ? n.doubleValue() : 1e-6;
        String baseSolver = args.get("solver") != null ? String.valueOf(args.get("solver")).toLowerCase(Locale.ROOT) : "be";
        String altSolver = baseSolver.startsWith("t") ? "be" : "trz";

        Map<String, Object> baseArgs = new LinkedHashMap<>(args);
        baseArgs.put("dt", dt);
        baseArgs.put("solver", baseSolver);
        SimulationResult baseRes = RunOptions.runRaw(path, baseArgs);
        if (!baseRes.isSuccess()) {
            return Map.of(
                    "status", "FAILED",
                    "error", String.valueOf(baseRes.getErrorMessage()),
                    "recommendations", List.of("Fix simulation failure before running numerical verification."));
        }

        List<String> recommendations = new ArrayList<>();
        Map<String, Object> checks = new LinkedHashMap<>();

        // 1. Numerical sanity (NaN/Inf/blowup)
        List<String> nanSignals = new ArrayList<>();
        List<String> blowupSignals = new ArrayList<>();
        String[] names = baseRes.getSignalNames();
        for (int s = 0; s < names.length; s++) {
            float[] d = baseRes.getSignalData(s);
            if (d == null) continue;
            for (float v : d) {
                if (!Float.isFinite(v)) {
                    nanSignals.add(names[s]);
                    break;
                }
                if (Math.abs(v) > 1e9f) {
                    blowupSignals.add(names[s]);
                    break;
                }
            }
        }
        boolean sanityOk = nanSignals.isEmpty() && blowupSignals.isEmpty();
        checks.put("numerical_sanity", Map.of(
                "passed", sanityOk,
                "nan_or_inf_signals", nanSignals,
                "blowup_signals", blowupSignals));
        if (!sanityOk) {
            recommendations.add("Non-finite or extreme (>1e9) values detected; reduce dt or switch to Backward Euler.");
        }

        // 2. Steady-state drift check (last 25% vs preceding 25%)
        double maxSsDrift = 0.0;
        Map<String, Double> ssDrifts = new LinkedHashMap<>();
        for (int s = 0; s < names.length; s++) {
            float[] d = baseRes.getSignalData(s);
            if (d == null || d.length < 8 || "0".equals(names[s])) continue;
            int q = d.length / 4;
            double prevRms = rmsRange(d, d.length - 2 * q, d.length - q);
            double lastRms = rmsRange(d, d.length - q, d.length);
            double drift = relPctDiff(prevRms, lastRms);
            ssDrifts.put(names[s], round2(drift));
            maxSsDrift = Math.max(maxSsDrift, drift);
        }
        boolean ssConverged = maxSsDrift <= tolPct * 2.0;
        checks.put("steady_state", Map.of(
                "converged", ssConverged,
                "max_drift_pct", round2(maxSsDrift),
                "per_signal_drift_pct", ssDrifts));
        if (!ssConverged) {
            recommendations.add(String.format(Locale.ROOT,
                    "Steady-state drift is %.2f%% (increase duration to settle transients).", maxSsDrift));
        }

        // 3. Timestep convergence (dt vs dt/2)
        Map<String, Object> halfArgs = new LinkedHashMap<>(baseArgs);
        halfArgs.put("dt", dt / 2.0);
        SimulationResult halfRes = RunOptions.runRaw(path, halfArgs);
        double maxDtDrift = 0.0;
        boolean dtOk = halfRes.isSuccess();
        Map<String, Double> dtDrifts = new LinkedHashMap<>();
        if (halfRes.isSuccess()) {
            ComparisonMetrics dtMetrics = compareWaveforms(baseRes, halfRes, dtDrifts);
            maxDtDrift = dtMetrics.maxRmsDriftPct();
            dtOk = maxDtDrift <= tolPct;
            Map<String, Object> dtCheck = new LinkedHashMap<>();
            dtCheck.put("passed", dtOk);
            dtCheck.put("dt_base", dt);
            dtCheck.put("dt_refined", dt / 2.0);
            dtCheck.put("max_drift_pct", round2(maxDtDrift));
            dtCheck.put("per_signal_drift_pct", dtDrifts);
            dtCheck.put("max_l2_err_pct", round2(dtMetrics.maxL2ErrPct()));
            dtCheck.put("max_linf_err_pct", round2(dtMetrics.maxLinfErrPct()));
            dtCheck.put("per_signal_l2_err_pct", dtMetrics.perSignalL2ErrPct());
            dtCheck.put("per_signal_linf_err_pct", dtMetrics.perSignalLinfErrPct());
            checks.put("timestep_convergence", dtCheck);
            if (!dtOk) {
                recommendations.add(String.format(Locale.ROOT,
                        "Timestep drift %.2f%% exceeds %.2f%% tolerance; reduce dt.", maxDtDrift, tolPct));
            }
        } else {
            checks.put("timestep_convergence", Map.of("passed", false, "error", String.valueOf(halfRes.getErrorMessage())));
        }

        // 4. Solver cross-check (BE vs TRZ)
        double maxSolverDrift = 0.0;
        boolean solverOk = true;
        if (checkSolver) {
            Map<String, Object> altArgs = new LinkedHashMap<>(baseArgs);
            altArgs.put("solver", altSolver);
            SimulationResult altRes = RunOptions.runRaw(path, altArgs);
            if (altRes.isSuccess()) {
                Map<String, Double> solverDrifts = new LinkedHashMap<>();
                ComparisonMetrics solverMetrics = compareWaveforms(baseRes, altRes, solverDrifts);
                maxSolverDrift = solverMetrics.maxRmsDriftPct();
                solverOk = maxSolverDrift <= tolPct * 1.5;
                Map<String, Object> solverCheck = new LinkedHashMap<>();
                solverCheck.put("passed", solverOk);
                solverCheck.put("primary_solver", baseSolver);
                solverCheck.put("alternate_solver", altSolver);
                solverCheck.put("max_drift_pct", round2(maxSolverDrift));
                solverCheck.put("per_signal_drift_pct", solverDrifts);
                solverCheck.put("max_l2_err_pct", round2(solverMetrics.maxL2ErrPct()));
                solverCheck.put("max_linf_err_pct", round2(solverMetrics.maxLinfErrPct()));
                solverCheck.put("per_signal_l2_err_pct", solverMetrics.perSignalL2ErrPct());
                solverCheck.put("per_signal_linf_err_pct", solverMetrics.perSignalLinfErrPct());
                checks.put("solver_cross_check", solverCheck);
                if (!solverOk) {
                    recommendations.add(String.format(Locale.ROOT,
                            "Solver mismatch %.2f%% between %s and %s; check for trapezoidal ringing or stiff switching.",
                            maxSolverDrift, baseSolver, altSolver));
                }
            } else {
                solverOk = false;
                checks.put("solver_cross_check", Map.of("passed", false, "error", String.valueOf(altRes.getErrorMessage())));
            }
        }

        String status = !sanityOk ? "FAILED" : (dtOk && solverOk && ssConverged ? "VERIFIED" : "WARNING");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("tolerance_pct", tolPct);
        out.put("max_timestep_drift_pct", round2(maxDtDrift));
        out.put("max_solver_drift_pct", round2(maxSolverDrift));
        out.put("steady_state_converged", ssConverged);
        out.put("checks", checks);
        out.put("recommendations", recommendations);
        return out;
    }

    /** Relative RMS, L2 (RMSE), and L∞ (max pointwise) comparison metrics for a signal pair. */
    record ErrorMetrics(double l2ErrPct, double linfErrPct) {
    }

    /** Aggregate comparison summary across all non-ground shared signals. */
    private record ComparisonMetrics(
            double maxRmsDriftPct,
            double maxL2ErrPct,
            double maxLinfErrPct,
            Map<String, Double> perSignalL2ErrPct,
            Map<String, Double> perSignalLinfErrPct) {
    }

    private static ComparisonMetrics compareWaveforms(
            SimulationResult a, SimulationResult b, Map<String, Double> rmsDrifts) {
        Map<String, float[]> bMap = new LinkedHashMap<>();
        String[] bNames = b.getSignalNames();
        for (int i = 0; i < bNames.length; i++) {
            bMap.put(bNames[i], b.getSignalData(i));
        }
        double[] ta = a.getTimeArray();
        double[] tb = b.getTimeArray();
        double maxRmsDrift = 0.0;
        double maxL2 = 0.0;
        double maxLinf = 0.0;
        Map<String, Double> l2Map = new LinkedHashMap<>();
        Map<String, Double> linfMap = new LinkedHashMap<>();

        String[] aNames = a.getSignalNames();
        for (int i = 0; i < aNames.length; i++) {
            String name = aNames[i];
            if ("0".equals(name)) continue;
            float[] da = a.getSignalData(i);
            float[] db = bMap.get(name);
            if (da == null || db == null || da.length == 0 || db.length == 0) continue;
            double rmsA = rmsRange(da, da.length / 2, da.length);
            double rmsB = rmsRange(db, db.length / 2, db.length);
            double drift = relPctDiff(rmsA, rmsB);
            rmsDrifts.put(name, round2(drift));
            maxRmsDrift = Math.max(maxRmsDrift, drift);

            if (ta != null && tb != null && ta.length == da.length && tb.length == db.length) {
                ErrorMetrics err = compareTimeAligned(ta, da, tb, db, da.length / 2, da.length);
                l2Map.put(name, round2(err.l2ErrPct()));
                linfMap.put(name, round2(err.linfErrPct()));
                maxL2 = Math.max(maxL2, err.l2ErrPct());
                maxLinf = Math.max(maxLinf, err.linfErrPct());
            }
        }
        return new ComparisonMetrics(maxRmsDrift, maxL2, maxLinf, l2Map, linfMap);
    }

    /**
     * Computes time-aligned relative L2 (RMSE) and L∞ (max pointwise) percentage error
     * between reference {@code (ta, da)} and candidate {@code (tb, db)} waveforms over
     * {@code da[from..to)} by linearly interpolating {@code db} onto {@code ta}.
     */
    static ErrorMetrics compareTimeAligned(
            double[] ta, float[] da, double[] tb, float[] db, int from, int to) {
        int nA = Math.min(ta.length, da.length);
        int nB = Math.min(tb.length, db.length);
        if (nA == 0 || nB == 0) {
            return new ErrorMetrics(0.0, 0.0);
        }
        double tbMin = tb[0];
        double tbMax = tb[nB - 1];
        double sumSqErr = 0.0;
        double sumSqA = 0.0;
        double sumSqB = 0.0;
        double maxAbsErr = 0.0;
        double maxPeak = 0.0;
        int cnt = 0;
        int cursor = 0;

        for (int i = Math.max(0, from); i < Math.min(nA, to); i++) {
            double t = ta[i];
            double va = da[i];
            if (!Double.isFinite(t) || !Double.isFinite(va) || t < tbMin || t > tbMax) {
                continue;
            }
            while (cursor < nB - 2 && tb[cursor + 1] < t) {
                cursor++;
            }
            double vb;
            if (nB == 1) {
                vb = db[0];
            } else {
                double segDt = tb[cursor + 1] - tb[cursor];
                double alpha = segDt > 0.0 ? Math.max(0.0, Math.min(1.0, (t - tb[cursor]) / segDt)) : 0.0;
                vb = db[cursor] + alpha * (db[cursor + 1] - db[cursor]);
            }
            if (!Double.isFinite(vb)) {
                continue;
            }
            double diff = Math.abs(va - vb);
            sumSqErr += diff * diff;
            sumSqA += va * va;
            sumSqB += vb * vb;
            if (diff > maxAbsErr) maxAbsErr = diff;
            maxPeak = Math.max(maxPeak, Math.max(Math.abs(va), Math.abs(vb)));
            cnt++;
        }
        if (cnt == 0) {
            return new ErrorMetrics(0.0, 0.0);
        }
        double l2Abs = Math.sqrt(sumSqErr / cnt);
        double rmsScale = Math.sqrt(Math.max(sumSqA, sumSqB) / cnt);
        double l2Pct = (rmsScale < 1e-9 && l2Abs < 1e-9) ? 0.0 : (l2Abs / Math.max(rmsScale, 1e-9)) * 100.0;
        double linfPct = (maxPeak < 1e-9 && maxAbsErr < 1e-9) ? 0.0 : (maxAbsErr / Math.max(maxPeak, 1e-9)) * 100.0;
        return new ErrorMetrics(l2Pct, linfPct);
    }

    private static double rmsRange(float[] d, int from, int to) {
        double sumSq = 0;
        int cnt = 0;
        for (int i = Math.max(0, from); i < Math.min(d.length, to); i++) {
            double v = d[i];
            if (Double.isFinite(v)) {
                sumSq += v * v;
                cnt++;
            }
        }
        return cnt > 0 ? Math.sqrt(sumSq / cnt) : 0.0;
    }

    private static double relPctDiff(double a, double b) {
        double maxAbs = Math.max(Math.abs(a), Math.abs(b));
        if (maxAbs < 1e-3) {
            return 0.0; // Ignore microvolt-level floating/ground reference noise
        }
        return (Math.abs(a - b) / maxAbs) * 100.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
