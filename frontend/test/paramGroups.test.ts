import { describe, expect, it } from 'vitest';
import { getComponentMeta } from '../src/model/componentSchema';
import { groupComponentParameters } from '../src/properties/paramGroups';

describe('paramGroups magnetic classification', () => {
  it('groups NONLIN_REL saturation parameters under the magnetic section', () => {
    const meta = getComponentMeta(52, 'LK', 'NONLIN_REL');
    const groups = groupComponentParameters(meta.parameters);
    const magGroup = groups.find((g) => g.id === 'magnetic');
    expect(magGroup).toBeDefined();
    expect(magGroup?.label).toBe('Magnetic & Saturation');
    expect(magGroup?.parameters.length).toBe(meta.parameters.length);
  });
});
