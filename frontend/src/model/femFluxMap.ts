/**
 * Multi-format FEM flux-map / inductance-map CSV parser and validator
 * supporting Standard (`id,iq,psi_d,psi_q`), FEMM (`;`-delimited, comments),
 * Elmer, and ANSYS Maxwell (`Id [A], Iq [A], FluxD [Wb], FluxQ [Wb]`) exports.
 */

/** Parsed 2D FEM flux-linkage map on a rectangular {@code (id, iq)} grid. */
export interface FemFluxMapData {
  /** Sorted d-axis current breakpoints [A]. */
  idGrid: number[];
  /** Sorted q-axis current breakpoints [A]. */
  iqGrid: number[];
  /** d-axis flux linkage matrix {@code psiD[i][j]} [Wb]. */
  psiD: number[][];
  /** q-axis flux linkage matrix {@code psiQ[i][j]} [Wb]. */
  psiQ: number[][];
  /** True when the input CSV contained inductances (`Ld`/`Lq`) converted to flux linkage. */
  inductanceFormat: boolean;
  /** Detected source file dialect. */
  detectedFormat: 'standard' | 'inductance' | 'femm' | 'ansys';
}

/** Result returned by {@link parseFemFluxMapCsv}, including monotonicity diagnostics. */
export interface FemFluxMapResult {
  /** True when both {@code psi_d} and {@code psi_q} are strictly monotonically increasing. */
  valid: boolean;
  /** Parsed flux-map data, or {@code null} when parsing failed. */
  data: FemFluxMapData | null;
  /** True when {@code dpsi_d / di_d > 0} across the entire grid. */
  monotonicD: boolean;
  /** True when {@code dpsi_q / di_q > 0} across the entire grid. */
  monotonicQ: boolean;
  /** Minimum differential d-axis inductance [H]. */
  minLd: number;
  /** Maximum differential d-axis inductance [H]. */
  maxLd: number;
  /** Minimum differential q-axis inductance [H]. */
  minLq: number;
  /** Maximum differential q-axis inductance [H]. */
  maxLq: number;
  /** Human-readable parser and physics validation warnings. */
  warnings: string[];
}

/**
 * Parses and validates a 2D FEM flux-linkage or inductance CSV map.
 *
 * @param csv raw CSV/DAT/TXT content from Standard, FEMM, Elmer, or ANSYS Maxwell exports
 * @returns parsed flux-map data, differential inductance bounds, and validation warnings
 */
export function parseFemFluxMapCsv(csv: string): FemFluxMapResult {
  const warnings: string[] = [];
  if (!csv || !csv.trim()) {
    return emptyResult(['CSV content is empty.']);
  }

  const idSet = new Set<number>();
  const iqSet = new Set<number>();
  const rows: Array<[number, number, number, number]> = [];
  let inductanceFormat = false;
  let detectedFormat: FemFluxMapData['detectedFormat'] = 'standard';
  let headerSeen = false;
  let colId = 0;
  let colIq = 1;
  let colD = 2;
  let colQ = 3;

  const parseRow = (parts: string[]): [number, number, number, number] | null => {
    if (parts.length < 4) return null;
    const parseCell = (raw: string | undefined): number | null => {
      const trimmed = raw?.trim() ?? '';
      if (!trimmed) return null;
      const value = Number(trimmed);
      return Number.isFinite(value) ? value : null;
    };
    const vId = parseCell(parts[colId]);
    const vIq = parseCell(parts[colIq]);
    const vD = parseCell(parts[colD]);
    const vQ = parseCell(parts[colQ]);
    if (vId === null || vIq === null || vD === null || vQ === null) {
      return null;
    }
    return [vId, vIq, vD, vQ];
  };

  const headerStem = (raw: string): string => {
    let p = raw.trim().toLowerCase();
    const cut = p.search(/[\[(]/);
    if (cut >= 0) p = p.slice(0, cut);
    return p.replace(/[\s_]+/g, '');
  };
  const isIdHeader = (h: string) => h === 'id' || h === 'currd' || h === 'd';
  const isIqHeader = (h: string) => h === 'iq' || h === 'currq' || h === 'q';
  const isFluxDHeader = (h: string) => h === 'psid' || h === 'fluxd' || h === 'lamd' || h === 'fluxlinkaged';
  const isFluxQHeader = (h: string) => h === 'psiq' || h === 'fluxq' || h === 'lamq' || h === 'fluxlinkageq';
  const isLdHeader = (h: string) => h === 'ld' || h === 'lselfd' || h === 'inductanced';
  const isLqHeader = (h: string) => h === 'lq' || h === 'lselfq' || h === 'inductanceq';

  for (const rawLine of csv.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#') || line.startsWith('%') || line.startsWith('//')) {
      continue;
    }
    const parts = line.includes(';')
      ? line.split(';')
      : line.includes(',')
        ? line.split(',')
        : line.split(/\s+/);
    if (parts.length < 4) continue;

    if (!headerSeen) {
      const numeric = parseRow(parts);
      if (!numeric) {
        const lowerTokens = parts.map(headerStem);
        const hasHeaderToken = lowerTokens.some(
          (h) => isIdHeader(h) || isIqHeader(h) || isFluxDHeader(h) || isFluxQHeader(h) || isLdHeader(h) || isLqHeader(h),
        );
        if (!hasHeaderToken) {
          // Unrecognized preamble/title line: keep scanning for a header or data.
          continue;
        }
        headerSeen = true;
        const lower = line.toLowerCase();
        if (line.includes(';')) detectedFormat = 'femm';
        if (lower.includes('[a]') || lower.includes('[wb]')) detectedFormat = 'ansys';
        for (let c = 0; c < parts.length; c++) {
          const h = lowerTokens[c];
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
            detectedFormat = 'inductance';
          } else if (isLqHeader(h)) {
            colQ = c;
            inductanceFormat = true;
            detectedFormat = 'inductance';
          }
        }
        continue;
      }
      headerSeen = true;
      idSet.add(numeric[0]);
      iqSet.add(numeric[1]);
      rows.push(numeric);
      continue;
    }

    const numeric = parseRow(parts);
    if (!numeric) continue;
    idSet.add(numeric[0]);
    iqSet.add(numeric[1]);
    rows.push(numeric);
  }

  const idGrid = Array.from(idSet).sort((a, b) => a - b);
  const iqGrid = Array.from(iqSet).sort((a, b) => a - b);
  if (idGrid.length < 2 || iqGrid.length < 2) {
    return emptyResult(['CSV must contain at least a 2×2 rectangular (id, iq) grid.']);
  }

  const psiD: number[][] = idGrid.map(() => iqGrid.map(() => 0));
  const psiQ: number[][] = idGrid.map(() => iqGrid.map(() => 0));
  const idIdx = new Map(idGrid.map((v, i) => [v, i]));
  const iqIdx = new Map(iqGrid.map((v, j) => [v, j]));
  const seenCells = new Set<string>();
  let duplicates = 0;

  for (const [vId, vIq, vD, vQ] of rows) {
    const i = idIdx.get(vId);
    const j = iqIdx.get(vIq);
    if (i !== undefined && j !== undefined) {
      const cellKey = `${i},${j}`;
      if (seenCells.has(cellKey)) duplicates++;
      seenCells.add(cellKey);
      psiD[i][j] = inductanceFormat ? vD * vId : vD;
      psiQ[i][j] = inductanceFormat ? vQ * vIq : vQ;
    }
  }

  const totalCells = idGrid.length * iqGrid.length;
  const completeGrid = seenCells.size === totalCells;
  if (!completeGrid) {
    warnings.push(`Sparse grid: ${seenCells.size} of ${totalCells} cells present.`);
  }
  if (duplicates > 0) {
    warnings.push(`Duplicate grid cells: ${duplicates} duplicate row(s) overwritten.`);
  }

  let monotonicD = true;
  let monotonicQ = true;
  let minLd = Infinity;
  let maxLd = -Infinity;
  let minLq = Infinity;
  let maxLq = -Infinity;

  for (let i = 0; i < idGrid.length - 1; i++) {
    const dd = idGrid[i + 1] - idGrid[i];
    for (let j = 0; j < iqGrid.length; j++) {
      const ldd = (psiD[i + 1][j] - psiD[i][j]) / dd;
      minLd = Math.min(minLd, ldd);
      maxLd = Math.max(maxLd, ldd);
      if (ldd <= 0) monotonicD = false;
    }
  }
  for (let i = 0; i < idGrid.length; i++) {
    for (let j = 0; j < iqGrid.length - 1; j++) {
      const dq = iqGrid[j + 1] - iqGrid[j];
      const lqq = (psiQ[i][j + 1] - psiQ[i][j]) / dq;
      minLq = Math.min(minLq, lqq);
      maxLq = Math.max(maxLq, lqq);
      if (lqq <= 0) monotonicQ = false;
    }
  }

  if (!monotonicD) warnings.push('Non-monotonic psi_d(id, iq) detected along id axis.');
  if (!monotonicQ) warnings.push('Non-monotonic psi_q(id, iq) detected along iq axis.');

  return {
    valid: monotonicD && monotonicQ && completeGrid,
    data: { idGrid, iqGrid, psiD, psiQ, inductanceFormat, detectedFormat },
    monotonicD,
    monotonicQ,
    minLd,
    maxLd,
    minLq,
    maxLq,
    warnings,
  };
}

/** Converts parsed FEM flux data into canonical GeckoCIRCUITS `id,iq,psi_d,psi_q` CSV. */
export function toCanonicalGeckoCsv(data: FemFluxMapData): string {
  const lines = ['id,iq,psi_d,psi_q'];
  for (let i = 0; i < data.idGrid.length; i++) {
    for (let j = 0; j < data.iqGrid.length; j++) {
      lines.push(
        `${data.idGrid[i]},${data.iqGrid[j]},${data.psiD[i][j].toPrecision(8)},${data.psiQ[i][j].toPrecision(8)}`,
      );
    }
  }
  return lines.join('\n');
}

/** Generates a realistic saturable IPMSM 2D flux-map CSV sample for preview/testing. */
export function generateSampleIpmsmCsv(): string {
  const ids = [-100, -50, 0, 50, 100];
  const iqs = [-100, -50, 0, 50, 100];
  const lines = ['# Sample saturable IPMSM flux map (id, iq in A; psi_d, psi_q in Wb)', 'id,iq,psi_d,psi_q'];
  for (const id of ids) {
    for (const iq of iqs) {
      const pd = 0.0002 * id + 0.00015 * 80 * Math.tanh(id / 80);
      const pq = 0.0004 * iq + 0.00035 * 60 * Math.tanh(iq / 60);
      lines.push(`${id},${iq},${pd.toFixed(6)},${pq.toFixed(6)}`);
    }
  }
  return lines.join('\n');
}

function emptyResult(warnings: string[]): FemFluxMapResult {
  return {
    valid: false,
    data: null,
    monotonicD: false,
    monotonicQ: false,
    minLd: 0,
    maxLd: 0,
    minLq: 0,
    maxLq: 0,
    warnings,
  };
}
