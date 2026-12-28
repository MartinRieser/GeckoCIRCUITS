import { describe, expect, it } from 'vitest';
import { extractAvailableSignalDetails, getComponentMeta } from '../src/model/componentSchema';
import { CTRL_TYPE, LkComponentType } from '../src/model/constants';

describe('Control block & motor thermal signal schema', () => {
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
});
