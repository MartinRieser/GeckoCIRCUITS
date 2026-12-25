/*  This file is part of GeckoCIRCUITS. Copyright (C) ETH Zurich, Gecko-Simulations GmbH
 *
 *  GeckoCIRCUITS is free software: you can redistribute it and/or modify it under
 *  the terms of the GNU General Public License as published by the Free Software
 *  Foundation, either version 3 of the License, or (at your option) any later version.
 *
 *  GeckoCIRCUITS is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 *  without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR
 *  PURPOSE. See the GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License along with
 *  GeckoCIRCUITS. If not, see <http://www.gnu.org/licenses/>.
 */
package gecko.core.machine;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Current-dependent inductive flux-linkage model {@code (i_d, i_q) -> (psi_ind,d, psi_ind,q)}
 * for synchronous electric machines.
 *
 * <p>Does <em>not</em> include the permanent-magnet flux linkage {@code psi_m}, which
 * is added separately so thermal magnet drift {@code psi_m(T)} remains decoupled.</p>
 */
public interface FluxSaturationModel {

    /** Evaluated inductive flux linkage and differential inductances at {@code (id, iq)}. */
    record FluxSample(double psiIndD, double psiIndQ, double lDiffD, double lDiffQ) {
    }

    /** Evaluates inductive flux linkages [Wb] and differential inductances [H] at {@code (id, iq)} [A]. */
    FluxSample evaluate(double id, double iq);

    /**
     * Upper bound on the differential inductance [H] over the operating envelope.
     * Used to size the constant stamped MNA base inductance {@code L_base}.
     */
    double maxInductance();

    /** True if {@code Ld == Lq} linearly with zero saturation residual. */
    default boolean isLinearIsotropic() {
        return false;
    }

    /**
     * Linear dq inductance model: {@code psi_ind,d = Ld * id}, {@code psi_ind,q = Lq * iq}.
     */
    final class LinearFluxModel implements FluxSaturationModel {
        private final double ld;
        private final double lq;
        private final boolean isotropic;

        public LinearFluxModel(final double ld, final double lq) {
            this.ld = Math.max(1e-9, ld);
            this.lq = Math.max(1e-9, lq);
            this.isotropic = Math.abs(this.ld - this.lq) <= 1e-12 * Math.max(this.ld, this.lq);
        }

        /** Returns the constant d-axis inductance {@code L_d} [H]. */
        public double getLd() {
            return ld;
        }

        /** Returns the constant q-axis inductance {@code L_q} [H]. */
        public double getLq() {
            return lq;
        }

        @Override
        public FluxSample evaluate(final double id, final double iq) {
            return new FluxSample(ld * id, lq * iq, ld, lq);
        }

        @Override
        public double maxInductance() {
            return Math.max(ld, lq);
        }

        @Override
        public boolean isLinearIsotropic() {
            return isotropic;
        }
    }

    /**
     * Smooth parametric magnetic saturation model with optional cross-axis coupling:
     *
     * <pre>
     *   psi_axis(i) = L_sat * i + (L_0 - L_sat) * I_knee * tanh(i / I_knee) * c_cross(i_other)
     * </pre>
     *
     * where {@code c_cross(i_other) = 1 / (1 + k_dq * (i_other / I_other_knee)^2)}.
     * Guarantees strictly positive differential inductance bounded in {@code [L_sat, L_0]}.
     */
    final class ParametricSaturationFluxModel implements FluxSaturationModel {
        private final double ld0;
        private final double lq0;
        private final double ldSat;
        private final double lqSat;
        private final double idKnee;
        private final double iqKnee;
        private final double crossCoupling;

        public ParametricSaturationFluxModel(final double ld0,
                                             final double lq0,
                                             final double ldSat,
                                             final double lqSat,
                                             final double idKnee,
                                             final double iqKnee,
                                             final double crossCoupling) {
            this.ld0 = Math.max(1e-9, ld0);
            this.lq0 = Math.max(1e-9, lq0);
            this.ldSat = clampPositive(ldSat > 0.0 ? ldSat : this.ld0, 1e-9, this.ld0);
            this.lqSat = clampPositive(lqSat > 0.0 ? lqSat : this.lq0, 1e-9, this.lq0);
            this.idKnee = Math.max(1e-6, idKnee);
            this.iqKnee = Math.max(1e-6, iqKnee);
            this.crossCoupling = Double.isFinite(crossCoupling) ? Math.max(0.0, crossCoupling) : 0.0;
        }

        @Override
        public FluxSample evaluate(final double id, final double iq) {
            final double nd = id / idKnee;
            final double nq = iq / iqKnee;
            final double crossD = 1.0 / (1.0 + crossCoupling * nq * nq);
            final double crossQ = 1.0 / (1.0 + crossCoupling * nd * nd);

            final double tanhD = Math.tanh(nd);
            final double tanhQ = Math.tanh(nq);
            final double sech2D = 1.0 - tanhD * tanhD;
            final double sech2Q = 1.0 - tanhQ * tanhQ;

            final double psiD = ldSat * id + (ld0 - ldSat) * idKnee * tanhD * crossD;
            final double psiQ = lqSat * iq + (lq0 - lqSat) * iqKnee * tanhQ * crossQ;
            final double lDiffD = ldSat + (ld0 - ldSat) * sech2D * crossD;
            final double lDiffQ = lqSat + (lq0 - lqSat) * sech2Q * crossQ;
            return new FluxSample(psiD, psiQ, lDiffD, lDiffQ);
        }

        @Override
        public double maxInductance() {
            return Math.max(ld0, lq0);
        }

        private static double clampPositive(final double v, final double min, final double max) {
            if (!Double.isFinite(v)) {
                return max;
            }
            return Math.max(min, Math.min(max, v));
        }
    }

    /**
     * 2D rectangular lookup table model for {@code psi_ind,d(id, iq)} and {@code psi_ind,q(id, iq)}
     * with bilinear interpolation and boundary-slope clamping extrapolation.
     */
    final class LookupTable2DFluxModel implements FluxSaturationModel {
        private final double[] idGrid;
        private final double[] iqGrid;
        private final double[][] psiD;
        private final double[][] psiQ;
        private final double maxL;

        public LookupTable2DFluxModel(final double[] idGrid,
                                      final double[] iqGrid,
                                      final double[][] psiD,
                                      final double[][] psiQ) {
            if (idGrid == null || iqGrid == null || idGrid.length < 2 || iqGrid.length < 2) {
                throw new IllegalArgumentException("2D flux LUT requires at least 2x2 grid points");
            }
            if (psiD.length != idGrid.length || psiQ.length != idGrid.length) {
                throw new IllegalArgumentException("2D flux LUT row count must match idGrid length");
            }
            for (int i = 0; i < idGrid.length; i++) {
                if (psiD[i].length != iqGrid.length || psiQ[i].length != iqGrid.length) {
                    throw new IllegalArgumentException("2D flux LUT column count must match iqGrid length");
                }
            }
            for (int i = 1; i < idGrid.length; i++) {
                if (idGrid[i] <= idGrid[i - 1]) {
                    throw new IllegalArgumentException("idGrid must be strictly ascending");
                }
            }
            for (int j = 1; j < iqGrid.length; j++) {
                if (iqGrid[j] <= iqGrid[j - 1]) {
                    throw new IllegalArgumentException("iqGrid must be strictly ascending");
                }
            }
            this.idGrid = idGrid.clone();
            this.iqGrid = iqGrid.clone();
            this.psiD = copy2D(psiD);
            this.psiQ = copy2D(psiQ);
            this.maxL = computeMaxInductance();
        }

        private static final Logger LOGGER = LogManager.getLogger(LookupTable2DFluxModel.class);

        /**
         * Parses a flux/inductance CSV. Delegates to the multi-format parser so
         * validation and simulation accept exactly the same files.
         */
        public static LookupTable2DFluxModel parseCsv(final String csv) {
            final List<String> warnings = new ArrayList<>();
            final LookupTable2DFluxModel model = parseMultiFormatCsv(csv, warnings);
            for (String warning : warnings) {
                LOGGER.warn("Flux LUT CSV: {}", warning);
            }
            return model;
        }

        private static String headerStem(final String raw) {
            String p = raw.trim().toLowerCase(java.util.Locale.ROOT);
            int cut = p.length();
            int bracket = p.indexOf('[');
            if (bracket >= 0) {
                cut = Math.min(cut, bracket);
            }
            int paren = p.indexOf('(');
            if (paren >= 0) {
                cut = Math.min(cut, paren);
            }
            p = p.substring(0, cut);
            return p.replaceAll("[\\s_]+", "");
        }

        private static boolean isHeaderToken(final String stem) {
            return isIdHeader(stem) || isIqHeader(stem) || isFluxDHeader(stem) || isFluxQHeader(stem)
                    || isLdHeader(stem) || isLqHeader(stem);
        }

        private static boolean isIdHeader(final String h) {
            return h.equals("id") || h.equals("currd") || h.equals("d");
        }

        private static boolean isIqHeader(final String h) {
            return h.equals("iq") || h.equals("currq") || h.equals("q");
        }

        private static boolean isFluxDHeader(final String h) {
            return h.equals("psid") || h.equals("fluxd") || h.equals("lamd") || h.equals("fluxlinkaged");
        }

        private static boolean isFluxQHeader(final String h) {
            return h.equals("psiq") || h.equals("fluxq") || h.equals("lamq") || h.equals("fluxlinkageq");
        }

        private static boolean isLdHeader(final String h) {
            return h.equals("ld") || h.equals("lselfd") || h.equals("inductanced");
        }

        private static boolean isLqHeader(final String h) {
            return h.equals("lq") || h.equals("lselfq") || h.equals("inductanceq");
        }

        /** Validation summary for an imported 2D FEM flux/inductance map. */
        public record ValidationReport(
                boolean valid,
                int idPoints,
                int iqPoints,
                boolean monotonicD,
                boolean monotonicQ,
                double minLd,
                double maxLd,
                double minLq,
                double maxLq,
                List<String> warnings
        ) {
        }

        /**
         * Validates a 2D FEM flux-map CSV (Standard, FEMM, Elmer, or ANSYS Maxwell headers)
         * for rectangular grid completeness and strict differential inductance monotonicity.
         *
         * @param csv raw CSV/TSV/whitespace table text
         * @return structured {@link ValidationReport}
         */
        public static ValidationReport validateCsv(final String csv) {
            final List<String> warnings = new ArrayList<>();
            if (csv == null || csv.isBlank()) {
                warnings.add("CSV content is empty.");
                return new ValidationReport(false, 0, 0, false, false, 0.0, 0.0, 0.0, 0.0, warnings);
            }
            try {
                final LookupTable2DFluxModel model = parseMultiFormatCsv(csv, warnings);
                boolean monoD = true;
                boolean monoQ = true;
                double minLd = Double.POSITIVE_INFINITY;
                double maxLd = Double.NEGATIVE_INFINITY;
                double minLq = Double.POSITIVE_INFINITY;
                double maxLq = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < model.idGrid.length - 1; i++) {
                    final double dd = model.idGrid[i + 1] - model.idGrid[i];
                    for (int j = 0; j < model.iqGrid.length; j++) {
                        final double ldd = (model.psiD[i + 1][j] - model.psiD[i][j]) / dd;
                        minLd = Math.min(minLd, ldd);
                        maxLd = Math.max(maxLd, ldd);
                        if (ldd <= 0.0) {
                            monoD = false;
                        }
                    }
                }
                for (int i = 0; i < model.idGrid.length; i++) {
                    for (int j = 0; j < model.iqGrid.length - 1; j++) {
                        final double dq = model.iqGrid[j + 1] - model.iqGrid[j];
                        final double lqq = (model.psiQ[i][j + 1] - model.psiQ[i][j]) / dq;
                        minLq = Math.min(minLq, lqq);
                        maxLq = Math.max(maxLq, lqq);
                        if (lqq <= 0.0) {
                            monoQ = false;
                        }
                    }
                }
                if (!monoD) {
                    warnings.add("psi_d(id, iq) is non-monotonic along id (negative or zero d(psi_d)/d(id)).");
                }
                if (!monoQ) {
                    warnings.add("psi_q(id, iq) is non-monotonic along iq (negative or zero d(psi_q)/d(iq)).");
                }
                final boolean valid = monoD && monoQ;
                return new ValidationReport(valid, model.idGrid.length, model.iqGrid.length,
                        monoD, monoQ, minLd, maxLd, minLq, maxLq, List.copyOf(warnings));
            } catch (IllegalArgumentException e) {
                warnings.add(e.getMessage());
                return new ValidationReport(false, 0, 0, false, false, 0.0, 0.0, 0.0, 0.0, List.copyOf(warnings));
            }
        }

        /**
         * Parses Standard, FEMM, Elmer, or ANSYS Maxwell flux/inductance CSV tables
         * with automatic delimiter detection ({@code ,}, {@code ;}, tab, or whitespace)
         * and comment skipping ({@code #}, {@code %}, {@code //}).
         *
         * @param csv raw table text
         * @return parsed {@link LookupTable2DFluxModel}
         */
        public static LookupTable2DFluxModel parseMultiFormatCsv(final String csv) {
            return parseMultiFormatCsv(csv, new ArrayList<>());
        }

        private static LookupTable2DFluxModel parseMultiFormatCsv(final String csv, final List<String> warnings) {
            if (csv == null || csv.isBlank()) {
                throw new IllegalArgumentException("CSV content is empty");
            }
            final TreeSet<Double> idSet = new TreeSet<>();
            final TreeSet<Double> iqSet = new TreeSet<>();
            final List<double[]> rows = new ArrayList<>();
            boolean inductanceFormat = false;
            boolean headerSeen = false;
            int colId = 0;
            int colIq = 1;
            int colD = 2;
            int colQ = 3;

            for (final String rawLine : csv.split("\\r?\\n")) {
                final String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("%") || line.startsWith("//")) {
                    continue;
                }
                final String[] parts = line.contains(";") ? line.split(";")
                        : line.contains(",") ? line.split(",")
                        : line.split("\\s+");
                if (parts.length < 4) {
                    continue;
                }
                if (!headerSeen) {
                    boolean anyNumeric = true;
                    for (int c = 0; c < Math.min(4, parts.length); c++) {
                        try {
                            Double.parseDouble(parts[c].trim());
                        } catch (NumberFormatException notNumeric) {
                            anyNumeric = false;
                            break;
                        }
                    }
                    if (!anyNumeric) {
                        boolean hasHeaderToken = false;
                        for (String part : parts) {
                            if (isHeaderToken(headerStem(part))) {
                                hasHeaderToken = true;
                                break;
                            }
                        }
                        if (!hasHeaderToken) {
                            // unrecognized preamble/title line
                            continue;
                        }
                        headerSeen = true;
                        for (int c = 0; c < parts.length; c++) {
                            final String h = headerStem(parts[c]);
                            if (isIdHeader(h)) colId = c;
                            else if (isIqHeader(h)) colIq = c;
                            else if (isFluxDHeader(h)) {
                                colD = c;
                                inductanceFormat = false;
                            } else if (isFluxQHeader(h)) {
                                colQ = c;
                                inductanceFormat = false;
                            } else if (isLdHeader(h)) {
                                colD = c;
                                inductanceFormat = true;
                            } else if (isLqHeader(h)) {
                                colQ = c;
                                inductanceFormat = true;
                            }
                        }
                        continue;
                    }
                    headerSeen = true;
                }
                try {
                    final double vId = Double.parseDouble(parts[colId].trim());
                    final double vIq = Double.parseDouble(parts[colIq].trim());
                    final double vD = Double.parseDouble(parts[colD].trim());
                    final double vQ = Double.parseDouble(parts[colQ].trim());
                    if (!Double.isFinite(vId) || !Double.isFinite(vIq) || !Double.isFinite(vD) || !Double.isFinite(vQ)) {
                        continue;
                    }
                    idSet.add(vId);
                    iqSet.add(vIq);
                    rows.add(new double[]{vId, vIq, vD, vQ});
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException ignored) {
                    // Skip malformed header/footer lines
                }
            }
            final double[] idGrid = idSet.stream().mapToDouble(Double::doubleValue).toArray();
            final double[] iqGrid = iqSet.stream().mapToDouble(Double::doubleValue).toArray();
            if (idGrid.length < 2 || iqGrid.length < 2) {
                throw new IllegalArgumentException("CSV must contain at least a 2x2 rectangular (id, iq) grid");
            }
            final int totalCells = idGrid.length * iqGrid.length;
            final double[][] psiD = new double[idGrid.length][iqGrid.length];
            final double[][] psiQ = new double[idGrid.length][iqGrid.length];
            final boolean[][] filled = new boolean[idGrid.length][iqGrid.length];
            int uniqueCells = 0;
            int duplicates = 0;
            for (final double[] r : rows) {
                final int i = java.util.Arrays.binarySearch(idGrid, r[0]);
                final int j = java.util.Arrays.binarySearch(iqGrid, r[1]);
                if (i < 0 || j < 0) {
                    continue;
                }
                if (filled[i][j]) {
                    duplicates++;
                } else {
                    filled[i][j] = true;
                    uniqueCells++;
                }
                psiD[i][j] = inductanceFormat ? r[2] * r[0] : r[2];
                psiQ[i][j] = inductanceFormat ? r[3] * r[1] : r[3];
            }
            if (duplicates > 0) {
                warnings.add("Duplicate grid cells (" + duplicates + " duplicate row(s) overwritten).");
            }
            if (uniqueCells < totalCells) {
                throw new IllegalArgumentException("CSV grid is sparse (" + uniqueCells + " of " + totalCells
                        + " cells present); refusing to fill missing cells with zero");
            }
            return new LookupTable2DFluxModel(idGrid, iqGrid, psiD, psiQ);
        }

        @Override
        public FluxSample evaluate(final double id, final double iq) {
            final int i = findCell(idGrid, id);
            final int j = findCell(iqGrid, iq);
            final double d0 = idGrid[i];
            final double d1 = idGrid[i + 1];
            final double q0 = iqGrid[j];
            final double q1 = iqGrid[j + 1];
            final double tx = (id - d0) / (d1 - d0);
            final double ty = (iq - q0) / (q1 - q0);

            final double fd = bilinear(psiD, i, j, tx, ty);
            final double fq = bilinear(psiQ, i, j, tx, ty);
            final double ldd = ((psiD[i + 1][j] - psiD[i][j]) * (1.0 - ty)
                    + (psiD[i + 1][j + 1] - psiD[i][j + 1]) * ty) / (d1 - d0);
            final double lqq = ((psiQ[i][j + 1] - psiQ[i][j]) * (1.0 - tx)
                    + (psiQ[i + 1][j + 1] - psiQ[i + 1][j]) * tx) / (q1 - q0);
            return new FluxSample(fd, fq, Math.max(1e-9, ldd), Math.max(1e-9, lqq));
        }

        @Override
        public double maxInductance() {
            return maxL;
        }

        private double computeMaxInductance() {
            double best = 1e-9;
            for (int i = 0; i < idGrid.length - 1; i++) {
                final double dd = idGrid[i + 1] - idGrid[i];
                for (int j = 0; j < iqGrid.length; j++) {
                    best = Math.max(best, Math.abs((psiD[i + 1][j] - psiD[i][j]) / dd));
                }
            }
            for (int i = 0; i < idGrid.length; i++) {
                for (int j = 0; j < iqGrid.length - 1; j++) {
                    final double dq = iqGrid[j + 1] - iqGrid[j];
                    best = Math.max(best, Math.abs((psiQ[i][j + 1] - psiQ[i][j]) / dq));
                }
            }
            return best;
        }

        private static int findCell(final double[] grid, final double value) {
            if (value <= grid[0]) {
                return 0;
            }
            final int last = grid.length - 2;
            if (value >= grid[last + 1]) {
                return last;
            }
            int lo = 0;
            int hi = last;
            while (lo <= hi) {
                final int mid = (lo + hi) >>> 1;
                if (value < grid[mid]) {
                    hi = mid - 1;
                } else if (value > grid[mid + 1]) {
                    lo = mid + 1;
                } else {
                    return mid;
                }
            }
            return Math.max(0, Math.min(last, lo));
        }

        private static double bilinear(final double[][] f, final int i, final int j,
                                       final double tx, final double ty) {
            final double f00 = f[i][j];
            final double f10 = f[i + 1][j];
            final double f01 = f[i][j + 1];
            final double f11 = f[i + 1][j + 1];
            final double fx0 = f00 + (f10 - f00) * tx;
            final double fx1 = f01 + (f11 - f01) * tx;
            return fx0 + (fx1 - fx0) * ty;
        }

        private static double[][] copy2D(final double[][] src) {
            final double[][] dst = new double[src.length][];
            for (int i = 0; i < src.length; i++) {
                dst[i] = src[i].clone();
            }
            return dst;
        }
    }
}
