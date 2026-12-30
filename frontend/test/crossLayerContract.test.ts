import { describe, expect, it } from 'vitest';
import femFixtureRaw from '../../tests/fixtures/fem_flux_map_parity.txt?raw';
import circuitTypCoreJava from '../../backend/gecko-simulation-core/src/main/java/gecko/core/circuit/circuitcomponents/CircuitTypCore.java?raw';
import componentNamedParamsJava from '../../backend/gecko-simulation-core/src/main/java/gecko/core/io/ComponentNamedParams.java?raw';
import circuitEditServiceJava from '../../backend/gecko-rest-api/src/main/java/gecko/rest/service/CircuitEditService.java?raw';
import propsTsx from '../src/properties/PropertiesPanel.tsx?raw';
import constantBlockEditorTsx from '../src/properties/ConstantBlockEditor.tsx?raw';
import constantEnumTs from '../src/model/constantEnum.ts?raw';
import schemaTs from '../src/model/componentSchema.ts?raw';
import { COMPONENT_METAS } from '../src/model/componentSchema';
import { ControlComponentType, LkComponentType } from '../src/model/constants';
import { parseFemFluxMapCsv } from '../src/model/femFluxMap';
import { buildCircuitDiagnostics } from '../src/model/validation';

interface FemFixtureCase {
  name: string;
  valid: boolean;
  dup: boolean;
  ind: boolean;
  gridD: number;
  gridQ: number;
  csv: string;
}

function loadFemFixtures(): FemFixtureCase[] {
  const cases: FemFixtureCase[] = [];
  let header: string | null = null;
  let body: string[] = [];
  const flush = () => {
    if (!header) return;
    const parts = header.split('|').map((p) => p.trim());
    const kv = new Map<string, string>();
    for (let i = 1; i < parts.length; i++) {
      const [k, v] = parts[i].split('=');
      kv.set(k.trim(), v.trim());
    }
    const [d, q] = (kv.get('grid') ?? '0x0').split('x').map(Number);
    cases.push({
      name: parts[0],
      valid: kv.get('valid') === 'true',
      dup: kv.get('dup') === 'true',
      ind: kv.get('ind') === 'true',
      gridD: d,
      gridQ: q,
      csv: body.join('\n').trim(),
    });
  };
  for (const line of femFixtureRaw.split(/\r?\n/)) {
    if (line.startsWith('#')) continue;
    if (line.startsWith('===') && line.endsWith('===')) {
      flush();
      header = line.slice(3, -3).trim();
      body = [];
    } else if (header !== null) {
      body.push(line);
    }
  }
  flush();
  return cases;
}

describe('Cross-layer backend/frontend contract tests', () => {
  it('matches backend FEM flux map parsing on shared parity fixtures', () => {
    const cases = loadFemFixtures();
    expect(cases.length).toBeGreaterThanOrEqual(8);
    for (const c of cases) {
      const res = parseFemFluxMapCsv(c.csv);
      expect(res.valid, `fixture '${c.name}' valid mismatch (warnings=${JSON.stringify(res.warnings)})`).toBe(c.valid);
      const hasDup = res.warnings.some((w) => w.toLowerCase().includes('duplicate'));
      expect(hasDup, `fixture '${c.name}' duplicate warning mismatch`).toBe(c.dup);
      if (c.valid) {
        expect(res.data?.inductanceFormat, `fixture '${c.name}' inductanceFormat mismatch`).toBe(c.ind);
        expect(res.data?.idGrid.length, `fixture '${c.name}' idGrid length mismatch`).toBe(c.gridD);
        expect(res.data?.iqGrid.length, `fixture '${c.name}' iqGrid length mismatch`).toBe(c.gridQ);
      }
    }
  });

  it('keeps frontend LK/CONTROL enum IDs aligned with CircuitTypCore.java', () => {
    const coreIds = new Map<string, number>();
    for (const m of circuitTypCoreJava.matchAll(/^\s+([A-Z0-9_]+)\((\d+)\)/gm)) {
      coreIds.set(m[1], Number(m[2]));
    }

    expect(LkComponentType.INV_AVG).toBe(coreIds.get('LK_INV_AVG'));
    expect(LkComponentType.INV_AVG).toBe(54);
    expect(COMPONENT_METAS[53]).toBeUndefined();
    expect(COMPONENT_METAS[54]?.name).toBe('LK_INV_AVG');

    expect(ControlComponentType.PWM_3PH).toBe(coreIds.get('CTRL_PWM_3PH'));
    expect(ControlComponentType.ADC_SENSOR).toBe(coreIds.get('CTRL_ADC_SENSOR'));
    expect(ControlComponentType.ENCODER).toBe(coreIds.get('CTRL_ENCODER'));
    expect(ControlComponentType.MECH_LOAD).toBe(coreIds.get('CTRL_MECH_LOAD'));
    expect(ControlComponentType.SVPWM_DUTY).toBe(coreIds.get('CTRL_SVPWM_DUTY'));
    expect(ControlComponentType.RAMP_LIMIT).toBe(coreIds.get('CTRL_RAMP_LIMIT'));
    expect(ControlComponentType.FLUX_OBSERVER).toBe(coreIds.get('CTRL_FLUX_OBSERVER'));
    expect(ControlComponentType.SIGNAL_GOTO).toBe(coreIds.get('CTRL_GOTO'));
    expect(ControlComponentType.SIGNAL_FROM).toBe(coreIds.get('CTRL_FROM'));
  });

  it('keeps every named parameter patched by PropertiesPanel accepted by backend registries', () => {
    // Every named constant declared in ComponentNamedParams.java must appear in frontend schema or PropertiesPanel.
    const backendKeys = new Set<string>();
    for (const m of componentNamedParamsJava.matchAll(/public static final String [A-Z0-9_]+\s*=\s*"([^"]+)";/g)) {
      if (!m[1].startsWith('<')) backendKeys.add(m[1]);
    }
    const slotsBlock = componentNamedParamsJava.match(/NATIVE_C_SLOTS\s*=\s*Map\.of\(([\s\S]*?)\);/)?.[1] ?? '';
    for (const m of slotsBlock.matchAll(/"([^"]+)"\s*,/g)) {
      backendKeys.add(m[1]);
    }
    expect(backendKeys.size).toBeGreaterThanOrEqual(15);
    for (const key of backendKeys) {
      expect(
        propsTsx.includes(key) ||
          schemaTs.includes(key) ||
          constantEnumTs.includes(key) ||
          constantBlockEditorTsx.includes(key),
        `Backend named param '${key}' is not referenced by PropertiesPanel.tsx, ConstantBlockEditor.tsx, constantEnum.ts, or componentSchema.ts`,
      ).toBe(true);
    }

    // Every literal parameter key passed to onSetParameter(...) in PropertiesPanel.tsx or ConstantBlockEditor.tsx must be accepted by backend.
    const patchedKeys = new Set<string>();
    for (const src of [propsTsx, constantBlockEditorTsx]) {
      for (const m of src.matchAll(/onSetParameter\([^,]+,\s*'([^']+)'/g)) {
        patchedKeys.add(m[1]);
      }
    }
    for (const key of patchedKeys) {
      if (/^param\d+$/.test(key)) continue;
      const inNamed = backendKeys.has(key);
      const inEditService = circuitEditServiceJava.includes(`"${key}"`);
      expect(
        inNamed || inEditService,
        `PropertiesPanel patches '${key}', which is missing from ComponentNamedParams.java and CircuitEditService.java`,
      ).toBe(true);
    }
  });

  it('normalizes GOTO/FROM signal tags case-insensitively and ignores NIX_NIX_NIX sentinel', () => {
    const diags = buildCircuitDiagnostics(
      [
        {
          name: 'V1',
          type: LkComponentType.VOLTAGE_SOURCE,
          family: 'LK',
          position: [4, 4],
          orientation: 503,
          inputLabels: [],
          outputLabels: [],
          parameters: {},
        },
        {
          name: 'GO1',
          type: ControlComponentType.SIGNAL_GOTO,
          family: 'CONTROL',
          position: [10, 10],
          orientation: 503,
          parameters: { signalTag: '///THETA_EST' },
          inputLabels: ['///THETA_EST'],
          outputLabels: [],
        },
        {
          name: 'FR_MATCH',
          type: ControlComponentType.SIGNAL_FROM,
          family: 'CONTROL',
          position: [20, 10],
          orientation: 503,
          parameters: { signalTag: 'theta_est' },
          inputLabels: [],
          outputLabels: ['theta_est'],
        },
        {
          name: 'FR_UNSET',
          type: ControlComponentType.SIGNAL_FROM,
          family: 'CONTROL',
          position: [20, 20],
          orientation: 503,
          parameters: { signalTag: 'NIX_NIX_NIX' },
          inputLabels: [],
          outputLabels: ['NIX_NIX_NIX'],
        },
      ],
      [],
    );
    expect(diags.some((d) => d.id === 'drc-orphan-from-FR_MATCH')).toBe(false);
    expect(diags.some((d) => d.id === 'drc-orphan-from-FR_UNSET')).toBe(false);
  });
});
