import { describe, expect, it } from 'vitest';
import {
  ENUM_OPTIONS_PARAM_KEY,
  findEnumConstantBlocks,
  isConstantBlock,
  nextAvailableEnumValue,
  parseConstantEnumOptions,
  resolveActiveConstantEnumOption,
  serializeConstantEnumOptions,
} from '../src/model/constantEnum';
import { ControlComponentType, LkComponentType } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

function makeComp(overrides: Partial<EditorComponent>): EditorComponent {
  return {
    type: ControlComponentType.CONSTANT,
    name: 'K1',
    family: 'CONTROL',
    position: [0, 0],
    orientation: 503,
    parameters: {},
    inputLabels: [],
    outputLabels: [],
    ...overrides,
  };
}

describe('constantEnum helpers', () => {
  it('identifies modern and legacy Constant blocks while rejecting LK_C capacitors', () => {
    expect(isConstantBlock(makeComp({ family: 'CONTROL', type: 1005 }))).toBe(true);
    expect(isConstantBlock(makeComp({ family: 'CONTROL', type: 3 }))).toBe(true);
    expect(isConstantBlock(makeComp({ family: 'LK', type: LkComponentType.CAPACITOR }))).toBe(false);
    expect(isConstantBlock(makeComp({ family: 'CONTROL', type: ControlComponentType.GAIN }))).toBe(false);
    expect(isConstantBlock(null)).toBe(false);
  });

  it('parses valid enumOptions JSON, trims fields, and deduplicates by numeric value', () => {
    const comp = makeComp({
      parameters: {
        [ENUM_OPTIONS_PARAM_KEY]: JSON.stringify([
          { value: 0, label: '  Align + I-f + ASC  ', hint: '  First mode  ' },
          { value: 0, label: 'Duplicate zero' },
          { value: 1, label: 'Damped I-f' },
          { value: Number.NaN, label: 'Bad number' },
          { value: null, label: 'Null coerced to zero' },
          { value: '', label: 'Empty string coerced to zero' },
          { value: true, label: 'Bool coerced to one' },
          { value: [], label: 'Array coerced to zero' },
          { value: {}, label: 'Object' },
          { value: 2, label: '   ' },
          null,
        ]),
      },
    });
    expect(parseConstantEnumOptions(comp)).toEqual([
      { value: 0, label: 'Align + I-f + ASC', hint: 'First mode' },
      { value: 1, label: 'Damped I-f' },
    ]);
  });

  it('returns empty array for missing, blank, or malformed enumOptions', () => {
    expect(parseConstantEnumOptions(makeComp({ parameters: {} }))).toEqual([]);
    expect(parseConstantEnumOptions(makeComp({ parameters: { enumOptions: '   ' } }))).toEqual([]);
    expect(parseConstantEnumOptions(makeComp({ parameters: { enumOptions: '{bad json' } }))).toEqual([]);
    expect(parseConstantEnumOptions(makeComp({ parameters: { enumOptions: '{"a":1}' } }))).toEqual([]);
  });

  it('serializes cleaned options and returns empty string when empty', () => {
    expect(serializeConstantEnumOptions([])).toBe('');
    expect(serializeConstantEnumOptions([{ value: 0, label: ' ' }])).toBe('');
    const json = serializeConstantEnumOptions([
      { value: 0, label: ' Align ', hint: ' desc ' },
      { value: 2, label: 'HFI', hint: '' },
    ]);
    expect(JSON.parse(json)).toEqual([
      { value: 0, label: 'Align', hint: 'desc' },
      { value: 2, label: 'HFI' },
    ]);
  });

  it('resolves active enum option with tolerance and returns null when unmatched', () => {
    const opts = [
      { value: 0, label: 'Align' },
      { value: 1, label: 'Damped' },
    ];
    expect(resolveActiveConstantEnumOption(makeComp({ parameters: { param0: 0 } }), opts)).toEqual(opts[0]);
    expect(resolveActiveConstantEnumOption(makeComp({ parameters: { param0: 1.0000000001 } }), opts)).toEqual(opts[1]);
    expect(resolveActiveConstantEnumOption(makeComp({ parameters: { param0: 5 } }), opts)).toBeNull();
  });

  it('filters enum constant blocks and computes next available integer value', () => {
    const plainConst = makeComp({ name: 'PLAIN', parameters: { param0: 3 } });
    const enumConst = makeComp({
      name: 'START_MODE',
      type: 3,
      parameters: {
        param0: 0,
        enumOptions: JSON.stringify([{ value: 0, label: 'A' }, { value: 2, label: 'C' }]),
      },
    });
    const cap = makeComp({
      name: 'C1',
      family: 'LK',
      type: 3,
      parameters: { enumOptions: JSON.stringify([{ value: 0, label: 'Nope' }]) },
    });
    expect(findEnumConstantBlocks([plainConst, enumConst, cap]).map((c) => c.name)).toEqual(['START_MODE']);
    expect(nextAvailableEnumValue([{ value: 0, label: 'A' }, { value: 2, label: 'C' }])).toBe(1);
    expect(nextAvailableEnumValue([{ value: 0, label: 'A' }, { value: 1, label: 'B' }])).toBe(2);
  });
});
