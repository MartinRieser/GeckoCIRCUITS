import { describe, expect, it } from 'vitest';
import { buildCleanSignalCatalog } from '../src/simulation/signalCatalog';
import { LkComponentType, Orientation } from '../src/model/constants';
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
});
