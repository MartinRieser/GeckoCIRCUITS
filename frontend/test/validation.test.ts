import { describe, expect, it } from 'vitest';
import {
  isWireEndPointConnected,
  validateCircuitForSimulation,
  findWireGeometryWarnings,
  findUnusedMeters,
  buildCircuitDiagnostics,
  getComponentDiagnosticWarning,
  type ComponentLike,
} from '../src/model/validation';
import {
  LkComponentType,
  ControlComponentType,
  Orientation,
} from '../src/model/constants';

function comp(partial: Partial<ComponentLike> & { name: string; type: number }): ComponentLike {
  return {
    position: [10, 10],
    orientation: Orientation.NORTH_SOUTH,
    family: 'LK',
    parameters: {},
    inputLabels: [],
    outputLabels: [],
    ...partial,
  };
}

describe('isWireEndPointConnected', () => {
  const resistor = comp({
    name: 'R',
    type: LkComponentType.RESISTOR,
    position: [18, 9],
    orientation: Orientation.EAST_WEST,
  });

  it('accepts an endpoint on a component terminal', () => {
    expect(isWireEndPointConnected({ x: 16, y: 9 }, [resistor], [])).toBe(true);
    expect(isWireEndPointConnected({ x: 20, y: 9 }, [resistor], [])).toBe(true);
  });

  it('rejects a free floating grid point', () => {
    expect(isWireEndPointConnected({ x: 16, y: 12 }, [resistor], [])).toBe(false);
  });

  it('accepts an endpoint on any raster point of an existing wire', () => {
    const wires = [{ points: [[5, 5], [5, 6], [5, 7]] }];
    expect(isWireEndPointConnected({ x: 5, y: 6 }, [resistor], wires)).toBe(true);
    expect(isWireEndPointConnected({ x: 6, y: 6 }, [resistor], wires)).toBe(false);
  });

  it('accepts control block pins (gate input, scope channel)', () => {
    const scope = comp({
      name: 'SCOPE',
      type: ControlComponentType.SCOPE,
      family: 'CONTROL',
      position: [30, 20],
    });
    expect(isWireEndPointConnected({ x: 28, y: 20 }, [scope], [])).toBe(true);
  });
});

describe('validateCircuitForSimulation', () => {
  it('flags an empty sheet', () => {
    const warnings = validateCircuitForSimulation([], []);
    expect(warnings).toHaveLength(1);
    expect(warnings[0]).toMatch(/empty/i);
  });

  it('reports a dangling wire end as an open circuit', () => {
    const resistor = comp({
      name: 'R',
      type: LkComponentType.RESISTOR,
      position: [18, 9],
      orientation: Orientation.EAST_WEST,
    });
    const wires = [{ points: [[16, 9], [16, 10]] }]; // start on R.1, end free
    const warnings = validateCircuitForSimulation([resistor], wires);
    expect(warnings.some((w) => /open circuit/i.test(w))).toBe(true);
    expect(warnings.some((w) => /\(16, 10\)/.test(w))).toBe(true);
  });

  it('treats a dangling CONTROL wire as unused geometry, not an open circuit', () => {
    const resistor = comp({
      name: 'R',
      type: LkComponentType.RESISTOR,
      position: [18, 9],
      orientation: Orientation.EAST_WEST,
    });
    const scope = comp({
      name: 'SCOPE',
      type: ControlComponentType.SCOPE,
      family: 'CONTROL',
      position: [30, 20],
    });
    const wires = [
      { type: 'LK', points: [[16, 9], [16, 10]] }, // power: genuinely dangling
      { type: 'CONTROL', points: [[28, 20], [26, 25]] }, // control: free end
    ];
    const warnings = validateCircuitForSimulation([resistor, scope], wires);
    expect(warnings.some((w) => /open circuit/i.test(w) && /\(16, 10\)/.test(w))).toBe(true);
    expect(warnings.some((w) => /Control wire/.test(w) && /\(26, 25\)/.test(w))).toBe(true);
    expect(warnings.some((w) => /open circuit/i.test(w) && /\(26, 25\)/.test(w))).toBe(false);
  });

  it('is happy with a fully wired sourced loop', () => {
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE, position: [20, 14] });
    const resistor = comp({
      name: 'R',
      type: LkComponentType.RESISTOR,
      position: [18, 9],
      orientation: Orientation.EAST_WEST,
    });
    const wires = [
      { points: [[20, 12], [20, 11], [20, 10], [20, 9]] },
      { points: [[16, 9], [16, 7], [24, 7], [24, 12], [20, 12]] },
      { points: [[20, 16], [20, 15], [16, 15], [16, 9]] },
    ];
    expect(validateCircuitForSimulation([source, resistor], wires)).toEqual([]);
  });

  it('warns when no source exists', () => {
    const resistor = comp({
      name: 'R',
      type: LkComponentType.RESISTOR,
      position: [18, 9],
      orientation: Orientation.EAST_WEST,
    });
    const warnings = validateCircuitForSimulation([resistor], []);
    expect(warnings.some((w) => /no source/i.test(w))).toBe(true);
  });

  it('warns about components the engine cannot simulate, with counts', () => {
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE, position: [10, 10] });
    const motor = comp({
      name: 'PMSM',
      type: 15,
      displayName: 'PMSM Motor',
      position: [14, 10],
    });
    const bjt = comp({
      name: 'Q',
      type: LkComponentType.BJT,
      displayName: 'BJT Transistor',
      position: [18, 10],
    });
    const warnings = validateCircuitForSimulation([source, motor, bjt], []);
    expect(warnings.some((w) => /not yet simulated/i.test(w))).toBe(true);
    expect(warnings.some((w) => w.includes('PMSM Motor'))).toBe(true);
    expect(warnings.some((w) => w.includes('BJT Transistor'))).toBe(false);
  });

  it('does not flag control blocks as unsupported', () => {
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE, position: [10, 10] });
    const scope = comp({
      name: 'SCOPE',
      type: ControlComponentType.SCOPE,
      family: 'CONTROL',
      position: [14, 10],
    });
    expect(validateCircuitForSimulation([source, scope], [])).toEqual([]);
  });

  it('does not flag ground terminals or documentation notes as unsupported', () => {
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE, position: [10, 10] });
    const gnd = comp({
      name: 'GND',
      type: LkComponentType.GLOBAL_TERMINAL,
      position: [10, 16],
    });
    const note = comp({
      name: 'INFO',
      type: 2001,
      family: 'SPECIAL',
      position: [20, 20],
    });
    expect(validateCircuitForSimulation([source, gnd, note], [])).toEqual([]);
  });
});

describe('findWireGeometryWarnings', () => {
  const resistor = comp({
    name: 'R1',
    type: LkComponentType.RESISTOR,
    position: [16, 16],
    orientation: Orientation.WEST_EAST,
  });
  const w = (points: number[][]) => ({ points });

  it('flags two wires running along the same cells as an overlap', () => {
    const rail = w([[4, 16], [28, 16]]);
    const moved = w([[12, 16], [14, 16]]);
    const warnings = findWireGeometryWarnings([], [rail, moved]);
    expect(warnings).toHaveLength(1);
    expect(warnings[0]).toMatch(/wires 1 and 2 overlap/i);
    expect(warnings[0]).toContain('(12, 16)');
  });

  it('identifies nearby component name when wires overlap near a component', () => {
    const rail = w([[12, 14], [20, 14]]);
    const dup = w([[14, 14], [16, 14]]);
    const warnings = findWireGeometryWarnings([resistor], [rail, dup]);
    expect(warnings).toHaveLength(1);
    expect(warnings[0]).toContain("near 'R1'");
  });

  it('flags a wire passing through a terminal that another wire wires (hidden short)', () => {
    const rail = w([[4, 16], [28, 16]]);
    const wired = w([[14, 10], [14, 16]]);
    const warnings = findWireGeometryWarnings([resistor], [rail, wired]);
    expect(warnings).toHaveLength(1);
    expect(warnings[0]).toMatch(/wire 1 passes through the R1 terminal/i);
    expect(warnings[0]).toMatch(/wire 2 also connects/i);
  });

  it('stays silent for the classic rail-through-terminal hookup with no endpoint wire', () => {
    const rail = w([[4, 16], [28, 16]]);
    const top = w([[4, 10], [28, 10]]);
    expect(findWireGeometryWarnings([resistor], [rail, top])).toEqual([]);
  });

  it('stays silent for a plain crossing of two wires', () => {
    const horizontal = w([[2, 10], [20, 10]]);
    const vertical = w([[10, 4], [10, 18]]);
    expect(findWireGeometryWarnings([], [horizontal, vertical])).toEqual([]);
  });

  it('is surfaced by the pre-run validation', () => {
    const rail = w([[4, 16], [28, 16]]);
    const moved = w([[12, 16], [14, 16]]);
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE, position: [40, 16] });
    const warnings = validateCircuitForSimulation([source], [rail, moved]);
    expect(warnings.some((x) => /overlap/i.test(x))).toBe(true);
  });

  it('tolerates duplicate consecutive wire points without hanging (crash regression)', () => {
    const dup = w([[5, 5], [5, 5], [9, 5], [9, 5]]);
    expect(() => findWireGeometryWarnings([], [dup, w([[5, 7], [9, 7]])])).not.toThrow();
  });
});

describe('validateCircuitForSimulation: couplings and node labels', () => {
  it('does not flag the pinless mutual coupler as unsupported (it IS simulated)', () => {
    const coupler = comp({ name: 'K_coupler', type: LkComponentType.MUTUAL_INDUCTANCE });
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const warnings = validateCircuitForSimulation([coupler, source], []);
    expect(warnings.some((x) => /not yet simulated/.test(x))).toBe(false);
  });

  it('flags voltmeters bound to node labels that exist nowhere in the circuit', () => {
    const vm = comp({
      name: 'VOLT.1',
      type: ControlComponentType.VOLTMETER,
      family: 'CONTROL',
      parameters: { nodeA: 'ghost_node', nodeB: '0' },
    });
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const warnings = validateCircuitForSimulation([vm, source], []);
    expect(warnings.some((x) => /ghost_node/.test(x) && /reads 0/.test(x))).toBe(true);
  });

  it('accepts voltmeters measuring nets that exist as terminal labels or ground', () => {
    const r = comp({
      name: 'R',
      type: LkComponentType.RESISTOR,
      inputLabels: ['real_net'],
      outputLabels: ['0'],
    });
    const vm = comp({
      name: 'VOLT.1',
      type: ControlComponentType.VOLTMETER,
      family: 'CONTROL',
      parameters: { nodeA: 'real_net', nodeB: '0' },
    });
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const warnings = validateCircuitForSimulation([r, vm, source], []);
    expect(warnings.some((x) => /ghost|reads 0|nowhere/.test(x))).toBe(false);
  });

  it('flags couplings pointing at a deleted component', () => {
    const gate = comp({
      name: 'GATE.1',
      type: ControlComponentType.GATE,
      family: 'CONTROL',
      parameters: { coupledComponent: 'S.gone' },
    });
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const warnings = validateCircuitForSimulation([gate, source], []);
    expect(warnings.some((x) => /S\.gone/.test(x) && /deleted/.test(x))).toBe(true);
  });

  it('stays silent for couplings whose target exists', () => {
    const sw = comp({ name: 'S.1', type: LkComponentType.IDEAL_SWITCH });
    const gate = comp({
      name: 'GATE.1',
      type: ControlComponentType.GATE,
      family: 'CONTROL',
      parameters: { coupledComponent: 'S.1' },
    });
    const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const warnings = validateCircuitForSimulation([sw, gate, source], []);
    expect(warnings.some((x) => /deleted/.test(x))).toBe(false);
  });

  describe('Unused meter DRC hints', () => {
    it('identifies purely observational ammeter and suggests virtual current signal', () => {
      const ammeter = comp({
        name: 'AMP.1',
        type: ControlComponentType.AMMETER,
        family: 'CONTROL',
        position: [20, 20],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { coupledComponent: 'L_filter' },
      });
      const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });

      const unused = findUnusedMeters([ammeter, source], []);
      expect(unused).toHaveLength(1);
      expect(unused[0].name).toBe('AMP.1');
      expect(unused[0].suggestedSignal).toBe('I(L_filter)');

      const warnings = validateCircuitForSimulation([ammeter, source], []);
      expect(warnings.some((w) => /Meter output unused on AMP.1/.test(w) && /I\(L_filter\)/.test(w))).toBe(true);
    });

    it('identifies purely observational voltmeter and suggests virtual voltage signal', () => {
      const voltmeter = comp({
        name: 'VOLT.1',
        type: ControlComponentType.VOLTMETER,
        family: 'CONTROL',
        position: [20, 20],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { nodeA: 'out_p', nodeB: 'out_n' },
      });
      const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });

      const unused = findUnusedMeters([voltmeter, source], []);
      expect(unused).toHaveLength(1);
      expect(unused[0].name).toBe('VOLT.1');
      expect(unused[0].suggestedSignal).toBe('V(out_p|out_n)');

      const warnings = validateCircuitForSimulation([voltmeter, source], []);
      expect(warnings.some((w) => /Meter output unused on VOLT.1/.test(w) && /V\(out_p\|out_n\)/.test(w))).toBe(true);
    });

    it('stays silent when meter output is consumed by a control block input label', () => {
      const voltmeter = comp({
        name: 'VOLT.1',
        type: ControlComponentType.VOLTMETER,
        family: 'CONTROL',
        position: [20, 20],
        outputLabels: ['v_meas'],
      });
      const piController = comp({
        name: 'PI.1',
        type: ControlComponentType.PI,
        family: 'CONTROL',
        inputLabels: ['v_meas'],
      });
      const source = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });

      const unused = findUnusedMeters([voltmeter, piController, source], []);
      expect(unused).toHaveLength(0);

      const warnings = validateCircuitForSimulation([voltmeter, piController, source], []);
      expect(warnings.some((w) => /Meter output unused/.test(w))).toBe(false);
    });
  });
});

describe('buildCircuitDiagnostics & getComponentDiagnosticWarning', () => {
  it('surfaces simulation engine error, locates mentioned component, and reports aliasing risk', () => {
    const source = comp({
      name: 'V_pwm',
      type: ControlComponentType.SIGNAL_SOURCE,
      family: 'CONTROL',
      position: [14, 18],
      parameters: { param0: 403, param2: 100_000 },
    });
    const gate = comp({
      name: 'GATE.1',
      type: ControlComponentType.GATE,
      family: 'CONTROL',
      position: [22, 12],
      parameters: {},
    });

    const diags = buildCircuitDiagnostics([source, gate], [], {
      dt: '10u',
      tEnd: '20m',
      simStatus: 'FAILED',
      simErrorMessage: 'Divergence detected around GATE.1 switching node',
      simWarnings: ['Floating capacitance warning'],
    });

    const err = diags.find((d) => d.id === 'engine-error');
    expect(err?.severity).toBe('error');
    expect(err?.componentName).toBe('GATE.1');

    const aliasing = diags.find((d) => d.id === 'timing-aliasing');
    expect(aliasing?.severity).toBe('warning');
    expect(aliasing?.quickFix?.action).toBe('auto-dt');

    const uncoupledGate = diags.find((d) => d.id === 'drc-uncoupled-GATE.1');
    expect(uncoupledGate?.severity).toBe('warning');
    expect(uncoupledGate?.coord).toEqual({ x: 22, y: 12 });
    expect(getComponentDiagnosticWarning(gate, new Set(['V_pwm', 'GATE.1']))).toMatch(
      /no coupled switch/i,
    );
  });

  it('does not warn on normal 600k-step runs but warns at >= 10M steps', () => {
    const src = comp({ name: 'U', type: LkComponentType.VOLTAGE_SOURCE });
    const gnd = comp({ name: 'GND.1', type: LkComponentType.GLOBAL_TERMINAL });
    const r = comp({ name: 'R.1', type: LkComponentType.RESISTOR });

    const normal = buildCircuitDiagnostics([src, gnd, r], [], {
      dt: '100n',
      tEnd: '60m',
    });
    expect(normal.find((d) => d.id === 'timing-high-steps')).toBeUndefined();

    const huge = buildCircuitDiagnostics([src, gnd, r], [], {
      dt: '1n',
      tEnd: '20m',
    });
    const highSteps = huge.find((d) => d.id === 'timing-high-steps');
    expect(highSteps?.severity).toBe('warning');
    expect(highSteps?.detail).toContain('20,000,000 steps');
  });

  it('produces actionable delete-wire quick fix for dangling wires', () => {
    const r = comp({ name: 'R.1', type: LkComponentType.RESISTOR, position: [10, 10] });
    const diags = buildCircuitDiagnostics([r], [{ points: [[40, 40], [44, 40]] }]);
    const dangling = diags.find((d) => d.id === 'drc-dangling-power-0');
    expect(dangling?.quickFix?.action).toBe('delete-wire');
    expect(dangling?.quickFix?.wireIndex).toBe(0);
  });

  it('turns NATIVEC_LOAD_ERROR engine warnings into an Attach Library quick fix targeting the C/C++ block', () => {
    const cBlock = comp({
      name: 'CNATC.1',
      type: ControlComponentType.NATIVE_C,
      family: 'CONTROL',
      position: [24, 19],
    });

    const diags = buildCircuitDiagnostics([cBlock], [], {
      simStatus: 'FAILED',
      simWarnings: ["NATIVEC_LOAD_ERROR: cannot load 'buck_ctrl.dll': library file not found"],
    });

    const nativeDiag = diags.find((d) => d.id === 'engine-warn-0');
    expect(nativeDiag?.title).toBe('Native C/C++ Library Not Loaded');
    expect(nativeDiag?.componentName).toBe('CNATC.1');
    expect(nativeDiag?.quickFix?.action).toBe('attach-native-library');
    expect(nativeDiag?.quickFix?.componentName).toBe('CNATC.1');
  });

  it('recognizes all 7 thermal, analog, EMC, and nonlinear-magnetics components as supported and thermal sources as valid', () => {
    const components = [
      comp({ name: 'LISN.1', type: LkComponentType.LISN }),
      comp({ name: 'OP.1', type: LkComponentType.OPAMP }),
      comp({ name: 'Lrel.1', type: LkComponentType.REL_INDUCTOR }),
      comp({ name: 'RmNL.1', type: LkComponentType.NONLINEAR_RELUCTANCE }),
      comp({ name: 'Pv.1', type: LkComponentType.THERMAL_PV_CHIP, family: 'THERM' }),
      comp({ name: 'MOD.1', type: LkComponentType.THERMAL_MODULE, family: 'THERM' }),
      comp({ name: 'Tamb.1', type: LkComponentType.THERMAL_AMBIENT, family: 'THERM' }),
    ];

    const warnings = validateCircuitForSimulation(components, []);
    expect(warnings.some((w) => /not yet simulated/i.test(w))).toBe(false);
    expect(warnings.some((w) => /No source found/i.test(w))).toBe(false);
  });
});
