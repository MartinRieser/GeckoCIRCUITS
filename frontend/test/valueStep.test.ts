import { describe, expect, it } from 'vitest';
import { stepEngineeringValue } from '../src/properties/valueStep';
import { groupComponentParameters } from '../src/properties/paramGroups';
import type { ParameterDef } from '../src/model/componentSchema';

describe('valueStep & paramGroups', () => {
  it('steps in 1-2-5 sequence across decades', () => {
    expect(stepEngineeringValue(10, 1, '125')).toBe(20);
    expect(stepEngineeringValue(20, 1, '125')).toBe(50);
    expect(stepEngineeringValue(50, 1, '125')).toBe(100);
    expect(stepEngineeringValue(100, -1, '125')).toBe(50);
    expect(stepEngineeringValue(10, -1, '125')).toBe(5);
  });

  it('steps in E24 standard values and fine/coarse modes with clamping', () => {
    expect(stepEngineeringValue(4.7e3, 1, 'e24')).toBe(5100);
    expect(stepEngineeringValue(4.7e3, -1, 'e24')).toBe(4300);
    expect(stepEngineeringValue(100, 1, 'fine')).toBe(101);
    expect(stepEngineeringValue(100, -1, 'fine')).toBe(99);
    expect(stepEngineeringValue(100, 1, 'coarse')).toBe(1000);
    expect(stepEngineeringValue(100, 1, 'coarse', 1, 500)).toBe(500);
  });

  it('steps negative numbers monotonically upward/downward across all modes and clamps min/NaN', () => {
    expect(stepEngineeringValue(-100, 1, 'fine')).toBe(-99);
    expect(stepEngineeringValue(-100, -1, 'fine')).toBe(-101);
    expect(stepEngineeringValue(-100, 1, 'coarse')).toBe(-10);
    expect(stepEngineeringValue(-100, -1, 'coarse')).toBe(-1000);
    expect(stepEngineeringValue(-10, 1, '125')).toBe(-5);
    expect(stepEngineeringValue(-10, -1, '125')).toBe(-20);
    expect(stepEngineeringValue(0, 1, '125')).toBe(1);
    expect(stepEngineeringValue(Number.NaN, 1, 'fine')).toBe(0.01);
    expect(stepEngineeringValue(10, -1, 'coarse', 5, 100)).toBe(5);
  });

  it('groups >3 parameters into semantic sections and handles BJT, FOC, and DC Offset accurately', () => {
    const small: ParameterDef[] = [
      { index: 0, key: 'R', label: 'Resistance', description: '', defaultValue: 10 },
    ];
    expect(groupComponentParameters(small)).toHaveLength(1);

    const many: ParameterDef[] = [
      { index: 0, key: 'R', label: 'Resistance', description: '', defaultValue: 10 },
      { index: 1, key: 'freq', label: 'Switching Frequency', description: '', defaultValue: 50e3 },
      { index: 2, key: 'Rth', label: 'Thermal Resistance', description: '', defaultValue: 1.5 },
      { index: 3, key: 'kp', label: 'Proportional Gain', description: '', defaultValue: 1 },
    ];
    const groups = groupComponentParameters(many);
    expect(groups.map((g) => g.id)).toEqual(['electrical', 'switching', 'thermal', 'control']);

    const focAndSource: ParameterDef[] = [
      { index: 0, key: 'param0', label: 'DC Offset (Voffset)', description: '', defaultValue: 0 },
      { index: 1, key: 'param1', label: 'Backward Beta (βR)', description: '', defaultValue: 5 },
      { index: 2, key: 'param2', label: 'Speed Kp', description: '', defaultValue: 1 },
      { index: 3, key: 'param3', label: 'Current Ti', description: '', defaultValue: 0.01 },
    ];
    const mapped = new Map(
      groupComponentParameters(focAndSource).flatMap((g) => g.parameters.map((p) => [p.key, g.id])),
    );
    expect(mapped.get('param0')).toBe('electrical');
    expect(mapped.get('param1')).toBe('general');
    expect(mapped.get('param2')).toBe('control');
    expect(mapped.get('param3')).toBe('control');
  });
});
