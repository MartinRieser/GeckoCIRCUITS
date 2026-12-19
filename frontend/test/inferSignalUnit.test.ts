import { describe, it, expect } from 'vitest';
import { inferSignalUnit } from '../src/simulation/charts/useChartInteractions';

describe('inferSignalUnit', () => {
  it('treats dimensionless control signals as unitless', () => {
    for (const sig of ['pwm', 'PWM_1', 'duty', 'gate_hi', 'gate_lo', 'phase', 'pulse', 'err', 'ctrl_out', 'clk', 'en']) {
      expect(inferSignalUnit(sig), sig).toBe('');
    }
  });

  it('infers physical SI units for voltage, current, power, flux, and temperature', () => {
    expect(inferSignalUnit('V(out)')).toBe('V');
    expect(inferSignalUnit('v_dc_meas')).toBe('V');
    expect(inferSignalUnit('I(L.1)')).toBe('A');
    expect(inferSignalUnit('i_l')).toBe('A');
    expect(inferSignalUnit('p_loss')).toBe('W');
    expect(inferSignalUnit('power_out')).toBe('W');
    expect(inferSignalUnit('phi_m')).toBe('Wb');
    expect(inferSignalUnit('Tj_sw')).toBe('°C');
  });
});
