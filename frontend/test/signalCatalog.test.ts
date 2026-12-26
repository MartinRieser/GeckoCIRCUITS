import { describe, expect, it } from 'vitest';
import { buildCleanSignalCatalog, isSignalFlatZero } from '../src/simulation/signalCatalog';
import { ControlComponentType, LkComponentType, Orientation } from '../src/model/constants';
import type { EditorComponent } from '../src/model/types';

describe('signalCatalog', () => {
  const components: EditorComponent[] = [
    {
      type: LkComponentType.MOSFET,
      name: 'S.1',
      family: 'LK',
      position: [10, 10],
      orientation: Orientation.WEST_EAST,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    },
    {
      type: LkComponentType.INDUCTOR,
      name: 'L.1',
      family: 'LK',
      position: [20, 10],
      orientation: Orientation.WEST_EAST,
      parameters: {},
      inputLabels: [],
      outputLabels: [],
    },
  ];
  const wires = [
    { label: 'out', type: 'LK', domain: 'electrical' },
    { label: 'pwm', type: 'CONTROL', domain: 'CONTROL' },
  ];

  it('hides ground, duplicate bare net aliases, and unrecorded Ploss/Tj/Phi by default', () => {
    const list = buildCleanSignalCatalog({
      components,
      wires,
      hideDuplicatesAndSpeculative: true,
    });
    const names = list.map((s) => s.name);

    expect(names).toContain('V(out)');
    expect(names).toContain('I(L.1)');
    expect(names).toContain('pwm');
    expect(names).not.toContain('0');
    expect(names).not.toContain('out'); // bare duplicate hidden when V(out) exists
    expect(names).not.toContain('Ploss_S.1');
    expect(names).not.toContain('Tj_S.1');
    expect(names).not.toContain('Phi_L.1');
  });

  it('includes speculative signals when actually recorded in simulation results or already assigned', () => {
    const list = buildCleanSignalCatalog({
      components,
      wires,
      results: { time: [0, 1], Ploss_S1: [], 'Ploss_S.1': [1.2, 1.4] },
      assignedChannels: ['out', 'Tj_S.1'],
      hideDuplicatesAndSpeculative: true,
    });
    const names = list.map((s) => s.name);

    expect(names).toContain('Ploss_S.1'); // recorded with real samples
    expect(names).toContain('Tj_S.1'); // already assigned
    expect(names).toContain('out'); // legacy assigned channel preserved
    expect(names).not.toContain('Phi_L.1');
  });

  it('reveals bare net aliases and unrecorded speculative signals when hideDuplicatesAndSpeculative is false, while still filtering ground', () => {
    const list = buildCleanSignalCatalog({
      components,
      wires,
      hideDuplicatesAndSpeculative: false,
    });
    const names = list.map((s) => s.name);

    expect(names).toContain('out');
    expect(names).toContain('V(out)');
    expect(names).toContain('Ploss_S.1');
    expect(names).toContain('Tj_S.1');
    expect(names).toContain('Phi_L.1');
    expect(names).not.toContain('0');
  });

  it('classifies fallback signals from extraSignalNames and results accurately', () => {
    const list = buildCleanSignalCatalog({
      components,
      wires,
      results: {
        time: [0, 1],
        'I(R.9)': [1, 2],
        'V(L.1)': [3, 4],
        'V(custom_net)': [5, 6],
        Ploss_M9: [0.5, 0.6],
        Tj_M9: [40, 41],
        Phi_L9: [0.01, 0.02],
        v_bus: [12, 12],
        i_load: [2, 2],
        duty_cmd: [0.5, 0.5],
      },
      extraSignalNames: ['u_in'],
      hideDuplicatesAndSpeculative: true,
    });

    const byName = new Map(list.map((s) => [s.name, s]));
    expect(byName.get('I(R.9)')).toMatchObject({ group: 'power', category: 'current', componentName: 'R.9' });
    expect(byName.get('V(L.1)')).toMatchObject({ group: 'power', category: 'voltage', componentName: 'L.1' });
    expect(byName.get('V(custom_net)')).toMatchObject({ group: 'nets', category: 'voltage', componentName: undefined });
    expect(byName.get('Ploss_M9')).toMatchObject({ group: 'power', domain: 'other', componentName: 'M9' });
    expect(byName.get('Tj_M9')).toMatchObject({ group: 'thermal_magnetic', domain: 'thermal', componentName: 'M9' });
    expect(byName.get('Phi_L9')).toMatchObject({ group: 'thermal_magnetic', domain: 'electrical', componentName: 'L9' });
    expect(byName.get('v_bus')).toMatchObject({ group: 'nets', category: 'voltage' });
    expect(byName.get('u_in')).toMatchObject({ group: 'nets', category: 'voltage' });
    expect(byName.get('i_load')).toMatchObject({ group: 'power', category: 'current' });
    expect(byName.get('duty_cmd')).toMatchObject({ group: 'control', category: 'other' });
  });

  it('deduplicates exact AMMETER and VOLTMETER aliases by default and restores them in advanced mode', () => {
    const meterComponents: EditorComponent[] = [
      {
        type: LkComponentType.RESISTOR,
        name: 'R_SU',
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: LkComponentType.CAPACITOR,
        name: 'C_DC',
        family: 'LK',
        position: [20, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: ControlComponentType.AMMETER,
        name: 'AMP_U',
        family: 'CONTROL',
        position: [10, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { coupledComponent: 'R_SU' },
        inputLabels: [],
        outputLabels: ['i_u'],
      },
      {
        type: ControlComponentType.VOLTMETER,
        name: 'VOLT_DC',
        family: 'CONTROL',
        position: [20, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { nodeA: '/dc_p', nodeB: '/0' },
        inputLabels: [],
        outputLabels: ['v_dc'],
      },
      {
        type: ControlComponentType.VOLTMETER,
        name: 'VOLT_C',
        family: 'CONTROL',
        position: [30, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { coupledComponent: 'C_DC' },
        inputLabels: [],
        outputLabels: ['v_cap'],
      },
    ];
    const meterWires = [
      { label: 'dc_p', type: 'LK', domain: 'electrical' },
      { label: 'i_u', type: 'CONTROL', domain: 'CONTROL' },
      { label: 'v_dc', type: 'CONTROL', domain: 'CONTROL' },
    ];

    const cleaned = buildCleanSignalCatalog({
      components: meterComponents,
      wires: meterWires,
      hideDuplicatesAndSpeculative: true,
    });
    const cleanMap = new Map(cleaned.map((s) => [s.name, s]));

    expect(cleanMap.has('i_u')).toBe(true);
    expect(cleanMap.get('i_u')).toMatchObject({
      isUserProbe: true,
      unit: 'A',
      subtitle: 'AMP_U → I(R_SU)',
      domain: 'control',
      category: 'current',
      group: 'control',
    });
    expect(cleanMap.has('I(R_SU)')).toBe(false);

    expect(cleanMap.has('v_dc')).toBe(true);
    expect(cleanMap.get('v_dc')).toMatchObject({
      isUserProbe: true,
      unit: 'V',
      subtitle: 'VOLT_DC → V(dc_p)',
    });
    expect(cleanMap.has('V(dc_p)')).toBe(false);

    expect(cleanMap.has('v_cap')).toBe(true);
    expect(cleanMap.has('V(C_DC)')).toBe(false);

    // Already assigned alias is preserved
    const withAssigned = buildCleanSignalCatalog({
      components: meterComponents,
      wires: meterWires,
      assignedChannels: ['I(R_SU)'],
      hideDuplicatesAndSpeculative: true,
    });
    expect(withAssigned.map((s) => s.name)).toContain('I(R_SU)');

    // Advanced mode reveals all deduplicated aliases
    const advanced = buildCleanSignalCatalog({
      components: meterComponents,
      wires: meterWires,
      hideDuplicatesAndSpeculative: false,
    });
    const advNames = advanced.map((s) => s.name);
    expect(advNames).toContain('I(R_SU)');
    expect(advNames).toContain('V(dc_p)');
    expect(advNames).toContain('V(C_DC)');
  });

  it('detects flat-zero waveforms accurately with isSignalFlatZero', () => {
    expect(isSignalFlatZero(undefined)).toBe(false);
    expect(isSignalFlatZero([])).toBe(false);
    expect(isSignalFlatZero([NaN, NaN])).toBe(false);
    expect(isSignalFlatZero([0, 0, -0, 1e-15])).toBe(true);
    expect(isSignalFlatZero([0, NaN, 0])).toBe(true);
    expect(isSignalFlatZero([0, 0.001, 0])).toBe(false);
  });

  it('handles /ground voltmeters, differential voltmeters, and AMR prefix ammeters consistently', () => {
    const components: EditorComponent[] = [
      {
        type: LkComponentType.RESISTOR,
        name: 'R_SU',
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
      {
        type: ControlComponentType.LEGACY_AMMETER,
        name: 'AMR_1',
        family: 'CONTROL',
        position: [10, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { coupledComponent: 'R_SU' },
        inputLabels: [],
        outputLabels: ['i_amr'],
      },
      {
        type: ControlComponentType.VOLTMETER,
        name: 'VOLT_GND',
        family: 'CONTROL',
        position: [20, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { nodeA: '/dc_p', nodeB: '/ground' },
        inputLabels: [],
        outputLabels: ['v_gnd'],
      },
      {
        type: ControlComponentType.VOLTMETER,
        name: 'VOLT_DIFF',
        family: 'CONTROL',
        position: [30, 20],
        orientation: Orientation.WEST_EAST,
        parameters: { nodeA: '/ph_u', nodeB: '/ph_v' },
        inputLabels: [],
        outputLabels: ['v_uv'],
      },
    ];
    const wires = [
      { label: 'dc_p', type: 'LK', domain: 'electrical' },
      { label: 'ph_u', type: 'LK', domain: 'electrical' },
      { label: 'ph_v', type: 'LK', domain: 'electrical' },
    ];

    const list = buildCleanSignalCatalog({
      components,
      wires,
      hideDuplicatesAndSpeculative: true,
    });
    const byName = new Map(list.map((s) => [s.name, s]));

    // /ground is treated as ground-referenced in BOTH subtitle and deduplication
    expect(byName.get('v_gnd')).toMatchObject({
      isUserProbe: true,
      unit: 'V',
      subtitle: 'VOLT_GND → V(dc_p)',
    });
    expect(byName.has('V(dc_p)')).toBe(false);

    // Differential voltmeter shows V(a)−V(b) and does NOT hide V(ph_u)
    expect(byName.get('v_uv')).toMatchObject({
      isUserProbe: true,
      unit: 'V',
      subtitle: 'VOLT_DIFF → V(ph_u)−V(ph_v)',
    });
    expect(byName.has('V(ph_u)')).toBe(true);
    expect(byName.has('V(ph_v)')).toBe(true);

    // Legacy AMR prefix gets full probe metadata and deduplicates I(R_SU)
    expect(byName.get('i_amr')).toMatchObject({
      isUserProbe: true,
      unit: 'A',
      category: 'current',
      subtitle: 'AMR_1 → I(R_SU)',
    });
    expect(byName.has('I(R_SU)')).toBe(false);
  });

  it('filters V(0)/V(gnd) ground node voltages and uses human-readable displayName subtitles', () => {
    const capComponents: EditorComponent[] = [
      {
        type: LkComponentType.CAPACITOR,
        name: 'C_DC',
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.WEST_EAST,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
    ];
    const groundWires = [
      { label: '0', type: 'LK', domain: 'electrical' },
      { label: 'gnd', type: 'LK', domain: 'electrical' },
      { label: 'dc_p', type: 'LK', domain: 'electrical' },
    ];

    const list = buildCleanSignalCatalog({
      components: capComponents,
      wires: groundWires,
      results: { time: [0, 1], 'V(0)': [0, 0], 'V(gnd)': [0, 0], 'I(C_DC)': [1, 2] },
      hideDuplicatesAndSpeculative: true,
    });
    const byName = new Map(list.map((s) => [s.name, s]));

    expect(byName.has('0')).toBe(false);
    expect(byName.has('V(0)')).toBe(false);
    expect(byName.has('V(gnd)')).toBe(false);
    expect(byName.has('V(dc_p)')).toBe(true);
    expect(byName.get('I(C_DC)')?.subtitle).toBe('Capacitor current');
    expect(byName.get('V(C_DC)')?.subtitle).toBe('Capacitor voltage');
  });
});
