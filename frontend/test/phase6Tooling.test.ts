import { describe, expect, it } from 'vitest';
import {
  generateSampleIpmsmCsv,
  parseFemFluxMapCsv,
  toCanonicalGeckoCsv,
} from '../src/model/femFluxMap';
import { generateNativeCHeader } from '../src/model/nativeCHeaderGen';
import { extractAvailableSignalDetails, getComponentMeta } from '../src/model/componentSchema';
import { CTRL_TYPE, LkComponentType } from '../src/model/constants';

describe('Phase 6 Tooling & Pure Block-Diagram Control', () => {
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

  it('generates deterministic NativeC single-header bridges with typed structs and task wrappers', () => {
    const res = generateNativeCHeader({
      blockName: 'foc_ctrl',
      inputLabels: ['ia-m', 'ia-m', '', 'adc_trig'],
      outputLabels: ['d_u', 'd_v', 'd_w'],
      execMode: 2,
      slowTaskMode: 1,
    });
    expect(res.headerFilename).toBe('foc_ctrl_gecko.h');
    expect(res.headerCode).toContain('#ifndef FOC_CTRL_GECKO_H');
    expect(res.headerCode).toContain('#define GECKO_NUM_INPUTS  4');
    expect(res.headerCode).toContain('#define GECKO_NUM_OUTPUTS 3');
    expect(res.headerCode).toContain('GECKO_IN_IA_M');
    expect(res.headerCode).toContain('GECKO_IN_IA_M_1');
    expect(res.headerCode).toContain('GECKO_IN_PIN2');
    expect(res.headerCode).toContain('#define GECKO_TRIGGER_IN_INDEX       (GECKO_NUM_INPUTS - 1)');
    expect(res.headerCode).toContain('} FocCtrlInputs;');
    expect(res.headerCode).toContain('} FocCtrlOutputs;');
    expect(res.headerCode).toContain('#ifdef GECKO_IMPLEMENT_BRIDGE');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_task_slow_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_task_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_slow_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_step(');
    expect(res.cSkeletonCode).toContain('#define GECKO_IMPLEMENT_BRIDGE');
    expect(res.cSkeletonCode).toContain('void slow_step(const FocCtrlInputs*');
    expect(res.cSkeletonCode).toContain('void step(const FocCtrlInputs*');
  });

  it('exposes pure block-diagram control blocks (1007 anti-windup, 1063, 1064) and thermal fault signals', () => {
    const piMeta = getComponentMeta(CTRL_TYPE.PI, 'CONTROL', 'PI1');
    expect(piMeta.parameters.some((p) => p.key === 'param2')).toBe(true);
    expect(piMeta.parameters.some((p) => p.key === 'param3')).toBe(true);
    expect(piMeta.parameters.some((p) => p.key === 'param4')).toBe(true);
    expect(piMeta.parameters.some((p) => p.key === 'param5')).toBe(true);

    const svpwmMeta = getComponentMeta(CTRL_TYPE.SVPWM_DUTY, 'CONTROL', 'MOD1');
    expect(svpwmMeta.name).toBe('CTRL_SVPWM_DUTY');
    expect(svpwmMeta.terminals.input).toHaveLength(4);
    expect(svpwmMeta.terminals.output).toHaveLength(5);

    const rampMeta = getComponentMeta(CTRL_TYPE.RAMP_LIMIT, 'CONTROL', 'RAMP1');
    expect(rampMeta.name).toBe('CTRL_RAMP_LIMIT');
    expect(rampMeta.terminals.input).toHaveLength(1);
    expect(rampMeta.terminals.output).toHaveLength(1);

    const sigs = extractAvailableSignalDetails([
      { name: 'M1', type: LkComponentType.MOTOR_PMSM, family: 'LK' },
    ]).map((s) => s.name);
    expect(sigs).toContain('M1.T_stator_w');
    expect(sigs).toContain('M1.T_rotor_est');
    expect(sigs).toContain('M1.fault_overtemp');
    expect(sigs).toContain('M1.fault_demag');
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

  it('native header generator deduplicates colliding macro bases and sanitizes leading digits', () => {
    const res = generateNativeCHeader({
      blockName: '1st_ctrl',
      inputLabels: ['x_2', 'x', 'x'],
      outputLabels: ['y'],
      execMode: 0,
      slowTaskMode: 0,
    });
    expect(res.headerGuard).toMatch(/^[A-Z_][A-Z0-9_]*$/);
    expect(res.headerFilename).toMatch(/^[a-z_][a-z0-9_]*\.h$/);
    const inMacros = [...res.headerCode.matchAll(/#define (GECKO_IN_[A-Z0-9_]+)/g)].map((m) => m[1]);
    expect(inMacros).toHaveLength(3);
    expect(new Set(inMacros).size).toBe(3);
  });
});
