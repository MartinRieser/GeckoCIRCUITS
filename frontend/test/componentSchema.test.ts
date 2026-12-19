import { describe, it, expect } from 'vitest';
import {
  getComponentMeta,
  parseEngineeringValue,
  formatEngineeringValue,
  COMPONENT_METAS,
  isGateDriver,
  isSwitchComponent,
  isAmmeterComponent,
  isVoltmeterComponent,
  isCircuitPowerComponent,
  getCoupledComponentName,
  extractAvailableSignals,
  extractAvailableSignalDetails,
  resolveComponentPinCounts,
} from '../src/model/componentSchema';
import {
  LkComponentType,
  ControlComponentType,
  SENTINEL_UNSET,
} from '../src/model/constants';

describe('componentSchema', () => {
  it('defines metadata for all standard component types', () => {
    expect(COMPONENT_METAS[LkComponentType.RESISTOR]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.RESISTOR].displayName).toBe('Resistor');
    expect(COMPONENT_METAS[LkComponentType.RESISTOR].category).toBe('passives');

    expect(COMPONENT_METAS[LkComponentType.INDUCTOR]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.CAPACITOR]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.VOLTAGE_SOURCE]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.DIODE]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.IDEAL_SWITCH]).toBeDefined();
    expect(COMPONENT_METAS[LkComponentType.MOSFET]).toBeDefined();
  });

  it('provides fallback metadata for unknown component types', () => {
    const meta = getComponentMeta(999, 'LK', 'CUSTOM_999');
    expect(meta).toBeDefined();
    expect(meta.type).toBe(999);
    expect(meta.parameters.length).toBeGreaterThan(0);
  });

  describe('resolveComponentPinCounts', () => {
    it('resolves defaults for components without explicit pin counts', () => {
      const pins = resolveComponentPinCounts({});
      expect(pins.inputCount).toBe(1);
      expect(pins.outputCount).toBe(1);
    });

    it('resolves pins from inputLabels and outputLabels', () => {
      const pins = resolveComponentPinCounts({
        inputLabels: ['IN1', 'IN2', 'IN3'],
        outputLabels: ['OUT1', 'OUT2'],
      });
      expect(pins.inputCount).toBe(3);
      expect(pins.outputCount).toBe(2);
    });

    it('prefers anzXIN and anzYOUT parameters when present', () => {
      const pins = resolveComponentPinCounts({
        parameters: { anzXIN: 4, anzYOUT: 2 },
        inputLabels: ['L1'],
        outputLabels: ['L2'],
      });
      expect(pins.inputCount).toBe(4);
      expect(pins.outputCount).toBe(2);
    });

    it('safely handles zero or negative pin counts', () => {
      const pins = resolveComponentPinCounts({
        parameters: { anzXIN: 0, anzYOUT: -1 },
      });
      expect(pins.inputCount).toBe(0);
      expect(pins.outputCount).toBe(1); // Min 1 output
    });
  });

  describe('parseEngineeringValue', () => {
    it('parses standard integers and decimals', () => {
      expect(parseEngineeringValue('10')).toBe(10);
      expect(parseEngineeringValue('3.14')).toBe(3.14);
      expect(parseEngineeringValue('-5.5')).toBe(-5.5);
      expect(parseEngineeringValue('−5.5')).toBe(-5.5); // Unicode minus U+2212
      expect(parseEngineeringValue('−20m')).toBe(-0.02);
      expect(parseEngineeringValue('1e-3')).toBe(0.001);
    });

    it('round-trips formatted negative values', () => {
      const formatted = formatEngineeringValue(-0.02);
      expect(parseEngineeringValue(formatted)).toBeCloseTo(-0.02);
    });

    it('parses SI prefixes', () => {
      expect(parseEngineeringValue('10k')).toBe(10000);
      expect(parseEngineeringValue('4.7k')).toBe(4700);
      expect(parseEngineeringValue('1M')).toBe(1000000);
      expect(parseEngineeringValue('2.2M')).toBe(2200000);
      expect(parseEngineeringValue('100m')).toBe(0.1);
      expect(parseEngineeringValue('4.7u')).toBeCloseTo(4.7e-6);
      expect(parseEngineeringValue('100n')).toBeCloseTo(1e-7);
      expect(parseEngineeringValue('22p')).toBeCloseTo(22e-12);
      expect(parseEngineeringValue('1G')).toBe(1e9);
    });

    it('handles SI prefixes with unit suffix', () => {
      expect(parseEngineeringValue('10kΩ')).toBe(10000);
      expect(parseEngineeringValue('100uF')).toBeCloseTo(1e-4);
      expect(parseEngineeringValue('24V')).toBe(24);
      expect(parseEngineeringValue('50Hz')).toBe(50);
      expect(parseEngineeringValue('20%')).toBeCloseTo(0.2);
      expect(parseEngineeringValue('50%')).toBeCloseTo(0.5);
      expect(parseEngineeringValue('0.5%')).toBeCloseTo(0.005);
      expect(parseEngineeringValue('100%')).toBe(1.0);
    });

    it('returns null for invalid inputs', () => {
      expect(parseEngineeringValue('')).toBeNull();
      expect(parseEngineeringValue('abc')).toBeNull();
    });
  });

  describe('formatEngineeringValue', () => {
    it('formats values with appropriate SI prefix', () => {
      expect(formatEngineeringValue(10000)).toBe('10 k');
      expect(formatEngineeringValue(10000, 'Ω')).toBe('10 kΩ');
      expect(formatEngineeringValue(0.001)).toBe('1 m');
      expect(formatEngineeringValue(0.00001, 'F')).toBe('10 µF');
      expect(formatEngineeringValue(0.0000001, 'F')).toBe('100 nF');
      expect(formatEngineeringValue(24, 'V')).toBe('24 V');
      expect(formatEngineeringValue(0)).toBe('0');
    });

    it('keeps dimensionless ratios 0.1..1 as plain decimals (k, duty)', () => {
      expect(formatEngineeringValue(0.999)).toBe('0.999');
      expect(formatEngineeringValue(0.98)).toBe('0.98');
      expect(formatEngineeringValue(0.4)).toBe('0.4');
      expect(formatEngineeringValue(0.05)).toBe('50 m');
    });

    it('rolls over decade boundaries without emitting 1000 of a smaller prefix', () => {
      expect(formatEngineeringValue(0.0009999, 's')).toBe('999.9 µs');
      expect(formatEngineeringValue(0.0009999999, 's')).toBe('1 ms');
      expect(formatEngineeringValue(999.9999, 'V')).toBe('1 kV');
      expect(formatEngineeringValue(999999.9999, 'Hz')).toBe('1 MHz');
    });
  });

  describe('coupling and signal helpers', () => {
    it('identifies gate drivers and switches', () => {
      expect(isGateDriver({ type: ControlComponentType.GATE, name: 'GATE.1' })).toBe(true);
      expect(isGateDriver({ type: ControlComponentType.LEGACY_GATE, family: 'CONTROL', name: 'GATE.1' })).toBe(true);
      expect(isGateDriver({ type: LkComponentType.RESISTOR, name: 'R.1' })).toBe(false);

      expect(isSwitchComponent({ type: LkComponentType.IDEAL_SWITCH, name: 'S.1' })).toBe(true);
      expect(isSwitchComponent({ type: LkComponentType.THYRISTOR, name: 'TH.1' })).toBe(true);
      expect(isSwitchComponent({ type: LkComponentType.IGBT, name: 'IGBT.1' })).toBe(true);
      expect(isSwitchComponent({ type: LkComponentType.MOSFET, name: 'MOS.1' })).toBe(true);
      expect(isSwitchComponent({ type: LkComponentType.BJT, name: 'BJT.1' })).toBe(true);
      expect(isSwitchComponent({ type: LkComponentType.RESISTOR, name: 'R.1' })).toBe(false);
    });

    it('identifies ammeters and voltmeters', () => {
      expect(isAmmeterComponent({ type: ControlComponentType.AMMETER, name: 'AMP.1' })).toBe(true);
      expect(isAmmeterComponent({ type: ControlComponentType.LEGACY_AMMETER, family: 'CONTROL' })).toBe(true);
      expect(isAmmeterComponent({ type: LkComponentType.RESISTOR, name: 'R.1' })).toBe(false);

      expect(isVoltmeterComponent({ type: ControlComponentType.VOLTMETER, name: 'VOLT.1' })).toBe(true);
      expect(isVoltmeterComponent({ type: ControlComponentType.LEGACY_VOLTMETER, family: 'CONTROL' })).toBe(true);
      expect(isVoltmeterComponent({ type: LkComponentType.RESISTOR, name: 'R.1' })).toBe(false);
    });

    it('extracts coupled component name normalizing leading slash and ignoring sentinel values', () => {
      expect(getCoupledComponentName({ parameters: { coupledComponent: '/S.1' } })).toBe('S.1');
      expect(getCoupledComponentName({ parameters: { coupledComponent: 'GATE.1' } })).toBe('GATE.1');
      expect(getCoupledComponentName({ parameters: { coupledComponent: 'none' } })).toBe('');
      expect(getCoupledComponentName({ parameters: { coupledComponent: SENTINEL_UNSET } })).toBe('');
      expect(getCoupledComponentName(null)).toBe('');
    });

    it('extracts unique available signals from components and wires ignoring SENTINEL_UNSET', () => {
      const components = [
        { name: 'GATE.1', inputLabels: ['gt', SENTINEL_UNSET], outputLabels: [] },
        { name: 'VOLT.1', type: ControlComponentType.VOLTMETER, inputLabels: [], outputLabels: ['uOUT'] },
        { name: 'AMP.1', type: ControlComponentType.AMMETER, inputLabels: [], outputLabels: ['il1'] },
      ];
      const wires = [{ label: 'uIN' }, { label: SENTINEL_UNSET }];
      const signals = extractAvailableSignals(components, wires);
      expect(signals).toContain('gt');
      expect(signals).toContain('uOUT');
      expect(signals).toContain('il1');
      expect(signals).toContain('uIN');
      expect(signals).not.toContain(SENTINEL_UNSET);
    });

    it('offers a measurement component name only when it has no output label', () => {
      const components = [
        { name: 'VOLT.1', type: ControlComponentType.VOLTMETER, inputLabels: [], outputLabels: ['uOUT'] },
        { name: 'VOLT.2', type: ControlComponentType.VOLTMETER, inputLabels: [], outputLabels: [] },
      ];
      const signals = extractAvailableSignals(components, []);
      expect(signals).not.toContain('VOLT.1');
      expect(signals).toContain('VOLT.2');
    });

    it('extracts rich signal details including domain, category, and source description', () => {
      const components = [
        { name: 'PI.1', family: 'CONTROL', inputLabels: ['v_err'], outputLabels: ['duty'] },
        { name: 'VOLT.1', type: ControlComponentType.VOLTMETER, inputLabels: [], outputLabels: ['V_out'] },
      ];
      const wires = [
        { label: 'I_L1', type: 'LK' },
        { label: 'pwm_gate', type: 'CONTROL' },
      ];
      const details = extractAvailableSignalDetails(components, wires);
      const byName = new Map(details.map((d) => [d.name, d]));

      expect(byName.get('v_err')).toMatchObject({ domain: 'control', category: 'control' });
      expect(byName.get('duty')).toMatchObject({ domain: 'control', category: 'control' });
      expect(byName.get('V_out')).toMatchObject({ domain: 'control', category: 'voltage' });
      expect(byName.get('I_L1')).toMatchObject({ domain: 'electrical', category: 'current' });
      expect(byName.get('pwm_gate')).toMatchObject({ domain: 'control', category: 'control' });
      expect(byName.get('0')).toMatchObject({ domain: 'electrical', category: 'voltage' });
    });
  });

  it('marks motors and unsimulated thermal modules as disabled', () => {
    const disabledTypes = Object.values(COMPONENT_METAS)
      .filter((m) => m.disabled)
      .map((m) => m.type)
      .sort((a, b) => a - b);
    expect(disabledTypes).toEqual([13, 14, 15, 16, 17, 18, 20, 21, 22, 25, 41, 42, 48, 51, 52]);

    const simulated = new Set([1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 23, 24, 26, 28, 33, 44, 45, 46, 47]);
    for (const meta of Object.values(COMPONENT_METAS)) {
      if (meta.disabled) {
        expect(simulated.has(meta.type)).toBe(false);
      }
    }
  });

  describe('Control Blocks 1017..1037', () => {
    it('defines metadata for all 21 restored control blocks', () => {
      const types = [
        ControlComponentType.SUB,
        ControlComponentType.ADD,
        ControlComponentType.MUL,
        ControlComponentType.DIV,
        ControlComponentType.LIMIT,
        ControlComponentType.ABS,
        ControlComponentType.SQRT,
        ControlComponentType.EXP,
        ControlComponentType.LN,
        ControlComponentType.SIN,
        ControlComponentType.COS,
        ControlComponentType.MIN,
        ControlComponentType.MAX,
        ControlComponentType.HYS,
        ControlComponentType.PT2,
        ControlComponentType.PD,
        ControlComponentType.SAMPLEHOLD,
        ControlComponentType.TIME,
        ControlComponentType.XOR,
        ControlComponentType.GE,
        ControlComponentType.DEADTIME,
        ControlComponentType.ASIN,
        ControlComponentType.ACOS,
        ControlComponentType.TAN,
        ControlComponentType.ATAN,
        ControlComponentType.SQR,
        ControlComponentType.POW,
        ControlComponentType.ROUND,
        ControlComponentType.SIGN,
        ControlComponentType.EQ,
        ControlComponentType.NE,
        ControlComponentType.COUNTER,
        ControlComponentType.ABCDQ,
        ControlComponentType.DQABC,
        ControlComponentType.THYR_CTRL,
        ControlComponentType.PMSM_CONTROL,
        ControlComponentType.PMSM_MODULATOR,
        ControlComponentType.DEMUX,
        ControlComponentType.SPACE_VECTOR,
        ControlComponentType.SDFT,
        ControlComponentType.SPARSEMATRIX,
      ];

      for (const t of types) {
        const meta = COMPONENT_METAS[t];
        expect(meta, `Metadata for type ${t} should exist`).toBeDefined();
        expect(meta.family).toBe('CONTROL');
        expect(meta.displayName.length).toBeGreaterThan(0);
        expect(['control', 'logic']).toContain(meta.category);
      }
    });

    it('configures SUB block with 2 inputs (+, −) for error calculation and 1 output', () => {
      const meta = COMPONENT_METAS[ControlComponentType.SUB];
      expect(meta.terminals.input).toHaveLength(2);
      expect(meta.terminals.output).toHaveLength(1);
      expect(meta.terminals.input[0].label).toBe('+');
      expect(meta.terminals.input[1].label).toBe('−');
    });

    it('configures DEADTIME block with 1 PWM input, 2 outputs (hi, lo), and t_dead parameter', () => {
      const meta = COMPONENT_METAS[ControlComponentType.DEADTIME];
      expect(meta.terminals.input).toHaveLength(1);
      expect(meta.terminals.output).toHaveLength(2);
      expect(meta.terminals.output[0].label).toBe('hi');
      expect(meta.terminals.output[1].label).toBe('lo');
      expect(meta.parameters).toHaveLength(1);
      expect(meta.parameters[0].key).toBe('param0');
    });

    it('configures ABCDQ and DQABC transforms with correct pin counts', () => {
      const abcdq = COMPONENT_METAS[ControlComponentType.ABCDQ];
      expect(abcdq.terminals.input).toHaveLength(4);
      expect(abcdq.terminals.output).toHaveLength(3);

      const dqabc = COMPONENT_METAS[ControlComponentType.DQABC];
      expect(dqabc.terminals.input).toHaveLength(4);
      expect(dqabc.terminals.output).toHaveLength(3);
    });

    it('configures THYR_CTRL and PMSM_CONTROL blocks with correct pin counts', () => {
      const thc = COMPONENT_METAS[ControlComponentType.THYR_CTRL];
      expect(thc.terminals.input).toHaveLength(2);
      expect(thc.terminals.output).toHaveLength(6);
      expect(thc.parameters).toHaveLength(3);

      const foc = COMPONENT_METAS[ControlComponentType.PMSM_CONTROL];
      expect(foc.terminals.input).toHaveLength(12);
      expect(foc.terminals.output).toHaveLength(8);
      expect(foc.parameters).toHaveLength(6);
    });

    it('maps legacy control types through getComponentMeta', () => {
      expect(getComponentMeta(13, 'CONTROL').type).toBe(ControlComponentType.SUB);
      expect(getComponentMeta(12, 'CONTROL').type).toBe(ControlComponentType.ADD);
      expect(getComponentMeta(14, 'CONTROL').type).toBe(ControlComponentType.MUL);
      expect(getComponentMeta(15, 'CONTROL').type).toBe(ControlComponentType.DIV);
      expect(getComponentMeta(27, 'CONTROL').type).toBe(ControlComponentType.LIMIT);
      expect(getComponentMeta(21, 'CONTROL').type).toBe(ControlComponentType.XOR);
      expect(getComponentMeta(33, 'CONTROL').type).toBe(ControlComponentType.ROUND);
      expect(getComponentMeta(34, 'CONTROL').type).toBe(ControlComponentType.SIN);
      expect(getComponentMeta(35, 'CONTROL').type).toBe(ControlComponentType.ASIN);
      expect(getComponentMeta(36, 'CONTROL').type).toBe(ControlComponentType.COS);
      expect(getComponentMeta(37, 'CONTROL').type).toBe(ControlComponentType.ACOS);
      expect(getComponentMeta(38, 'CONTROL').type).toBe(ControlComponentType.TAN);
      expect(getComponentMeta(39, 'CONTROL').type).toBe(ControlComponentType.ATAN);
      expect(getComponentMeta(40, 'CONTROL').type).toBe(ControlComponentType.EXP);
      expect(getComponentMeta(41, 'CONTROL').type).toBe(ControlComponentType.LN);
      expect(getComponentMeta(42, 'CONTROL').type).toBe(ControlComponentType.SQR);
      expect(getComponentMeta(43, 'CONTROL').type).toBe(ControlComponentType.SQRT);
      expect(getComponentMeta(44, 'CONTROL').type).toBe(ControlComponentType.POW);
      expect(getComponentMeta(45, 'CONTROL').type).toBe(ControlComponentType.GE);
      expect(getComponentMeta(47, 'CONTROL').type).toBe(ControlComponentType.EQ);
      expect(getComponentMeta(48, 'CONTROL').type).toBe(ControlComponentType.NE);
      expect(getComponentMeta(49, 'CONTROL').type).toBe(ControlComponentType.MIN);
      expect(getComponentMeta(50, 'CONTROL').type).toBe(ControlComponentType.MAX);
      expect(getComponentMeta(51, 'CONTROL').type).toBe(ControlComponentType.SIGN);
      expect(getComponentMeta(53, 'CONTROL').type).toBe(ControlComponentType.COUNTER);
      expect(getComponentMeta(58, 'CONTROL').type).toBe(ControlComponentType.TIME);
      expect(getComponentMeta(59, 'CONTROL').type).toBe(ControlComponentType.SPARSEMATRIX);
      expect(getComponentMeta(63, 'CONTROL').type).toBe(ControlComponentType.SPACE_VECTOR);
      expect(getComponentMeta(64, 'CONTROL').type).toBe(ControlComponentType.INTEGRATOR);
      expect(getComponentMeta(65, 'CONTROL').type).toBe(ControlComponentType.ABCDQ);
      expect(getComponentMeta(66, 'CONTROL').type).toBe(ControlComponentType.DQABC);
      expect(getComponentMeta(72, 'CONTROL').type).toBe(ControlComponentType.THYR_CTRL);
      expect(getComponentMeta(76, 'CONTROL').type).toBe(ControlComponentType.PMSM_CONTROL);
      expect(getComponentMeta(77, 'CONTROL').type).toBe(ControlComponentType.PMSM_MODULATOR);
      expect(getComponentMeta(82, 'CONTROL').type).toBe(ControlComponentType.SDFT);
      expect(getComponentMeta(85, 'CONTROL').type).toBe(ControlComponentType.DEMUX);
    });
  });

  describe('Special Components (Documentation & Notes)', () => {
    it('registers TEXTBOX (type 2001) in COMPONENT_METAS with 0 terminals and note parameters', () => {
      const meta = getComponentMeta(2001, 'SPECIAL');
      expect(meta).toBeDefined();
      expect(meta.name).toBe('TEXTBOX');
      expect(meta.category).toBe('documentation');
      expect(meta.defaultPrefix).toBe('NOTE');
      expect(meta.terminals.input).toHaveLength(0);
      expect(meta.terminals.output).toHaveLength(0);
      expect(meta.parameters.map((p) => p.key)).toEqual(['text', 'width', 'height']);
    });

    it('identifies textbox components with isTextboxComponent helper', async () => {
      const { isTextboxComponent } = await import('../src/model/componentSchema');
      const specialBox = { id: 't1', name: 'NOTE.1', type: 2001, family: 'SPECIAL', x: 0, y: 0, orientation: 0, parameters: {} } as const;
      const legacyBox = { id: 't2', name: 'NOTE.2', type: 2001, family: 'LK', x: 0, y: 0, orientation: 0, parameters: {} } as const;
      const resistor = { id: 'r1', name: 'R.1', type: 1, family: 'LK', x: 0, y: 0, orientation: 0, parameters: {} } as const;
      expect(isTextboxComponent(specialBox)).toBe(true);
      expect(isTextboxComponent(legacyBox)).toBe(true);
      expect(isTextboxComponent(resistor)).toBe(false);
      expect(isTextboxComponent(null)).toBe(false);
      expect(isTextboxComponent(undefined)).toBe(false);
    });

    it('identifies electrical power circuit components with isCircuitPowerComponent', () => {
      expect(isCircuitPowerComponent({ name: 'R.1', type: LkComponentType.RESISTOR, family: 'LK' })).toBe(true);
      expect(isCircuitPowerComponent({ name: 'L.1', type: LkComponentType.INDUCTOR, family: 'LK' })).toBe(true);
      expect(isCircuitPowerComponent({ name: 'C.1', type: LkComponentType.CAPACITOR, family: 'LK' })).toBe(true);
      expect(isCircuitPowerComponent({ name: 'V_in', type: LkComponentType.VOLTAGE_SOURCE, family: 'LK' })).toBe(true);
      expect(isCircuitPowerComponent({ name: 'S.1', type: LkComponentType.IDEAL_SWITCH, family: 'LK' })).toBe(true);
      expect(isCircuitPowerComponent({ name: 'D.1', type: LkComponentType.DIODE, family: 'CIRCUIT' })).toBe(true);

      // Non-power components must return false
      expect(isCircuitPowerComponent({ name: 'AMP.1', type: ControlComponentType.AMMETER, family: 'CONTROL' })).toBe(false);
      expect(isCircuitPowerComponent({ name: 'VOLT.1', type: ControlComponentType.VOLTMETER, family: 'CONTROL' })).toBe(false);
      expect(isCircuitPowerComponent({ name: 'SCOPE.1', type: ControlComponentType.SCOPE, family: 'CONTROL' })).toBe(false);
      expect(isCircuitPowerComponent({ name: 'GATE.1', type: ControlComponentType.GATE, family: 'CONTROL' })).toBe(false);
      expect(isCircuitPowerComponent({ name: 'NOTE.1', type: 2001, family: 'SPECIAL' })).toBe(false);
      expect(isCircuitPowerComponent(null)).toBe(false);
      expect(isCircuitPowerComponent(undefined)).toBe(false);
    });

    it('exposes virtual branch current I(...) and voltage drop V(...) signals in extractAvailableSignalDetails', () => {
      const components = [
        { name: 'L_filter', type: LkComponentType.INDUCTOR, family: 'LK' },
        { name: 'R_load', type: LkComponentType.RESISTOR, family: 'LK' },
        { name: 'VOLT.1', type: ControlComponentType.VOLTMETER, family: 'CONTROL' },
      ];
      const wires = [
        { label: 'out_p', domain: 'electrical' },
        { label: 'clk', domain: 'CONTROL', type: 'CONTROL' },
      ];

      const details = extractAvailableSignalDetails(components, wires);
      const names = details.map((d) => d.name);

      expect(names).toContain('I(L_filter)');
      expect(names).toContain('V(L_filter)');
      expect(names).toContain('I(R_load)');
      expect(names).toContain('V(R_load)');
      expect(names).toContain('V(out_p)');
      expect(names).toContain('out_p');
      expect(names).toContain('clk');
      // Control voltmeter shouldn't have I(VOLT.1) or V(VOLT.1)
      expect(names).not.toContain('I(VOLT.1)');
      expect(names).not.toContain('V(VOLT.1)');
      // Control wire clk shouldn't have V(clk)
      expect(names).not.toContain('V(clk)');

      const currentSignal = details.find((d) => d.name === 'I(L_filter)');
      expect(currentSignal?.domain).toBe('electrical');
      expect(currentSignal?.category).toBe('current');

      const voltSignal = details.find((d) => d.name === 'V(L_filter)');
      expect(voltSignal?.domain).toBe('electrical');
      expect(voltSignal?.category).toBe('voltage');
    });

    it('every non-disabled component in COMPONENT_METAS has finite numeric defaults for all number/select parameters', () => {
      for (const meta of Object.values(COMPONENT_METAS)) {
        if (meta.disabled) continue;
        expect(meta.displayName.length).toBeGreaterThan(0);
        expect(meta.defaultPrefix.length).toBeGreaterThan(0);
        for (const param of meta.parameters) {
          if (param.options) {
            expect(param.options.length > 0).toBe(true);
          } else if (typeof param.defaultValue === 'number') {
            expect(
              Number.isFinite(param.defaultValue),
              `Component ${meta.name} (type ${meta.type}) parameter ${param.key} must have finite numeric defaultValue`,
            ).toBe(true);
          } else {
            expect(typeof param.defaultValue).toBe('string');
          }
        }
      }
    });
  });
});

