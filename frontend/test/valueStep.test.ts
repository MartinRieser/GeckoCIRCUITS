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

  it('groups >3 parameters into semantic sections and collapses <=3', () => {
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
  });
});
