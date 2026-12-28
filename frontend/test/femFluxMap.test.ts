import { describe, expect, it } from 'vitest';
import {
  generateSampleIpmsmCsv,
  parseFemFluxMapCsv,
  toCanonicalGeckoCsv,
} from '../src/model/femFluxMap';

describe('FEM flux map CSV parser', () => {
  it('parses Standard, FEMM, and ANSYS flux maps and flags non-monotonic data', () => {
    const sample = parseFemFluxMapCsv(generateSampleIpmsmCsv());
    expect(sample.valid).toBe(true);
    expect(sample.data?.idGrid.length).toBe(5);
    expect(sample.monotonicD).toBe(true);
    expect(sample.monotonicQ).toBe(true);
    const canon = toCanonicalGeckoCsv(sample.data!);
    expect(canon.startsWith('id,iq,psi_d,psi_q')).toBe(true);

    const femm = parseFemFluxMapCsv(
      '# FEMM export\nId;Iq;PsiD;PsiQ\n0;0;0;0\n0;10;0;0.04\n10;0;0.02;0\n10;10;0.02;0.04',
    );
    expect(femm.valid).toBe(true);
    expect(femm.data?.detectedFormat).toBe('femm');

    const bad = parseFemFluxMapCsv('id,iq,psi_d,psi_q\n0,0,0.05,0\n0,10,0.05,0.04\n10,0,0.01,0\n10,10,0.01,0.04');
    expect(bad.valid).toBe(false);
    expect(bad.monotonicD).toBe(false);
  });

  it('handles ANSYS Maxwell, inductance format, Elmer whitespace, sparse, and empty CSVs', () => {
    const ansys = parseFemFluxMapCsv(
      'Id [A], Iq [A], FluxD [Wb], FluxQ [Wb]\n0,0,0,0\n0,10,0,0.03\n10,0,0.02,0\n10,10,0.02,0.03',
    );
    expect(ansys.valid).toBe(true);
    expect(ansys.data?.detectedFormat).toBe('ansys');

    const inductance = parseFemFluxMapCsv(
      'id,iq,ld,lq\n0,0,0.002,0.004\n0,10,0.002,0.004\n10,0,0.002,0.004\n10,10,0.002,0.004',
    );
    expect(inductance.valid).toBe(true);
    expect(inductance.data?.inductanceFormat).toBe(true);
    expect(inductance.data?.detectedFormat).toBe('inductance');

    const elmer = parseFemFluxMapCsv('0 0 0 0\n0 10 0 0.04\n10 0 0.02 0\n10 10 0.02 0.04');
    expect(elmer.valid).toBe(true);

    const sparse = parseFemFluxMapCsv('id,iq,psi_d,psi_q\n0,0,0,0\n0,10,0,0.04\n10,0,0.02,0');
    expect(sparse.warnings.some((w) => w.includes('Sparse grid'))).toBe(true);
    expect(sparse.valid).toBe(false);

    // A title line starting with 'Ideal' must not be mistaken for the real header.
    const titled = parseFemFluxMapCsv(
      'Ideal PMSM export table\nid,iq,psi_d,psi_q\n0,0,0,0\n0,10,0,0.04\n10,0,0.02,0\n10,10,0.02,0.04',
    );
    expect(titled.valid).toBe(true);
    expect(titled.data?.idGrid.length).toBe(2);

    // Blank cells are malformed rows, not numeric zeros.
    const blankCells = parseFemFluxMapCsv(
      'id,iq,psi_d,psi_q\n, , 1, 2\n0,0,0,0\n0,10,0,0.04\n10,0,0.02,0\n10,10,0.02,0.04',
    );
    expect(blankCells.valid).toBe(true);
    expect(blankCells.data?.psiD[0][0]).toBe(0);

    expect(parseFemFluxMapCsv('').valid).toBe(false);
    expect(parseFemFluxMapCsv('id,iq,psi_d,psi_q\n0,0,0,0').valid).toBe(false);
  });
});
