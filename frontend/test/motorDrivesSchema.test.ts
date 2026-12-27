import { describe, expect, it } from 'vitest';
import {
  extractAvailableSignalDetails,
  getComponentMeta,
  resolveComponentPinCounts,
} from '../src/model/componentSchema';
import { CTRL_TYPE, LkComponentType, Orientation } from '../src/model/constants';
import { terminalPositions } from '../src/model/geometry';
import { groupComponentParameters } from '../src/properties/paramGroups';
import { computeSchematicOverlayBase } from '../src/canvas/schematicOverlay';
import type { EditorComponent } from '../src/model/types';

describe('Phase 1 Motor Drives & SIL Frontend Integration', () => {
  it('enables LK_MOTOR_PMSM (15) with verified slots and no disabled flag', () => {
    const meta = getComponentMeta(LkComponentType.MOTOR_PMSM, 'LK', 'PMSM1');
    expect(meta.name).toBe('LK_MOTOR_PMSM');
    expect(meta.disabled).toBeFalsy();
    const keys = meta.parameters.map((p) => p.key);
    expect(keys).toContain('param7');
    expect(keys).toContain('param12');
    expect(keys).toContain('param19');
    expect(keys).toContain('param20');
    expect(keys).toContain('param26');
    expect(keys).toContain('param36');
    expect(keys).toContain('param45');
  });

  it('places LK_MOTOR_PMSM pins identically to ComponentTerminals.java across all 4 orientations', () => {
    const base = { type: LkComponentType.MOTOR_PMSM, family: 'LK', position: [10, 10] };

    // NORTH_SOUTH (503): U(8,9), V(8,10), W(8,11)
    const ns = terminalPositions({ ...base, orientation: Orientation.NORTH_SOUTH, parameters: { param19: 0 } });
    expect(ns.input).toEqual([
      { x: 8, y: 9 },
      { x: 8, y: 10 },
      { x: 8, y: 11 },
    ]);
    expect(ns.output).toEqual([]);

    // STAR_NEUTRAL (param19 = 1) adds N at (12, 10)
    const nsN = terminalPositions({ ...base, orientation: Orientation.NORTH_SOUTH, parameters: { param19: 1 } });
    expect(nsN.output).toEqual([{ x: 12, y: 10 }]);

    // EAST_WEST (504): classicPinOffset(10,10, -2, 1/0/-1) -> (11,8), (10,8), (9,8)
    const ew = terminalPositions({ ...base, orientation: Orientation.EAST_WEST, parameters: { param19: 1 } });
    expect(ew.input).toEqual([
      { x: 11, y: 8 },
      { x: 10, y: 8 },
      { x: 9, y: 8 },
    ]);
    expect(ew.output).toEqual([{ x: 10, y: 12 }]);

    // SOUTH_NORTH (501)
    const sn = terminalPositions({ ...base, orientation: Orientation.SOUTH_NORTH, parameters: { param19: 1 } });
    expect(sn.input).toEqual([
      { x: 12, y: 11 },
      { x: 12, y: 10 },
      { x: 12, y: 9 },
    ]);
    expect(sn.output).toEqual([{ x: 8, y: 10 }]);

    // WEST_EAST (502)
    const we = terminalPositions({ ...base, orientation: Orientation.WEST_EAST, parameters: { param19: 1 } });
    expect(we.input).toEqual([
      { x: 9, y: 12 },
      { x: 10, y: 12 },
      { x: 11, y: 12 },
    ]);
    expect(we.output).toEqual([{ x: 10, y: 8 }]);
  });

  it('places LK_INV_AVG (54) 5 pins identically to ComponentTerminals.java', () => {
    const pos = terminalPositions({
      type: LkComponentType.INV_AVG,
      family: 'LK',
      position: [10, 10],
      orientation: Orientation.NORTH_SOUTH,
    });
    expect(pos.input).toEqual([
      { x: 8, y: 9 },
      { x: 8, y: 11 },
    ]);
    expect(pos.output).toEqual([
      { x: 12, y: 9 },
      { x: 12, y: 10 },
      { x: 12, y: 11 },
    ]);
  });

  it('resolves exact pin counts for CTRL_PWM_3PH, CTRL_ADC_SENSOR, CTRL_ENCODER, and CTRL_MECH_LOAD', () => {
    expect(resolveComponentPinCounts({ type: CTRL_TYPE.PWM_3PH, family: 'CONTROL' })).toEqual({
      inputCount: 6,
      outputCount: 8,
    });
    expect(resolveComponentPinCounts({ type: CTRL_TYPE.ADC_SENSOR, family: 'CONTROL' })).toEqual({
      inputCount: 2,
      outputCount: 1,
    });
    expect(resolveComponentPinCounts({ type: CTRL_TYPE.ENCODER, family: 'CONTROL' })).toEqual({
      inputCount: 2,
      outputCount: 6,
    });
    expect(resolveComponentPinCounts({ type: CTRL_TYPE.MECH_LOAD, family: 'CONTROL' })).toEqual({
      inputCount: 3,
      outputCount: 3,
    });
  });

  it('exposes load suite options (0..7), shared slots param46..54, and TEMP_UNSET param56 on LK_MOTOR_PMSM', () => {
    const meta = getComponentMeta(LkComponentType.MOTOR_PMSM, 'LK', 'PMSM1');
    const loadType = meta.parameters.find((p) => p.key === 'param33');
    expect(loadType?.options?.map((o) => o.value)).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
    for (let slot = 46; slot <= 54; slot++) {
      expect(meta.parameters.some((p) => p.key === `param${slot}`)).toBe(true);
    }
    const loadP0 = meta.parameters.find((p) => p.key === 'param46');
    expect(loadP0?.visibleWhen?.values).toContain(7);
    const tAmb = meta.parameters.find((p) => p.key === 'param56');
    expect(tAmb?.defaultValue).toBe(-1000);
  });

  it('exposes thermal reference/coefficient slots param41..43 on synchronous motors', () => {
    for (const type of [LkComponentType.MOTOR_SM_SALIENT, LkComponentType.MOTOR_SM_ROUND]) {
      const meta = getComponentMeta(type, 'LK', 'SM1');
      expect(meta.parameters.some((p) => p.key === 'param41')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param42')).toBe(true);
      const tRef = meta.parameters.find((p) => p.key === 'param43');
      expect(tRef?.defaultValue).toBe(25);
    }
  });

  it('groups PMSM mechanical and rotor-lock parameters into mechanical section', () => {
    const meta = getComponentMeta(LkComponentType.MOTOR_PMSM, 'LK', 'PMSM1');
    const groups = groupComponentParameters(meta.parameters);
    const mech = groups.find((g) => g.id === 'mechanical');
    expect(mech).toBeDefined();
    const mechKeys = mech!.parameters.map((p) => p.key);
    expect(mechKeys).toContain('param9'); // inertia
    expect(mechKeys).toContain('param8'); // friction
    expect(mechKeys).toContain('param36'); // lock mode
  });

  it('classifies PMSM P_mech as load and P_cu + P_fe as loss in Energy View', () => {
    const comps: EditorComponent[] = [
      {
        name: 'PMSM1',
        type: LkComponentType.MOTOR_PMSM,
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.NORTH_SOUTH,
        parameters: {},
        inputLabels: [],
        outputLabels: [],
      },
    ];
    const overlay = computeSchematicOverlayBase(comps, [], {
      'PMSM1.P_elec': [1050, 1050],
      'PMSM1.P_mech': [1000, 1000],
      'PMSM1.P_cu': [35, 35],
      'PMSM1.P_fe': [15, 15],
      'PMSM1.ia': [5, -5],
    });
    expect(overlay.energyLedger.totalOutputW).toBeCloseTo(1000, 6);
    expect(overlay.energyLedger.totalLossW).toBeCloseTo(50, 6);
    expect(overlay.energyLedger.entries.find((e) => e.name === 'PMSM1')?.kind).toBe('load');
    expect(overlay.energyLedger.entries.find((e) => e.name === 'PMSM1 (losses)')?.kind).toBe('loss');
  });

  it('exposes PMSM telemetry signals in extractAvailableSignalDetails', () => {
    const details = extractAvailableSignalDetails([
      { name: 'PMSM1', type: LkComponentType.MOTOR_PMSM, family: 'LK' },
    ]);
    const names = details.map((d) => d.name);
    expect(names).toContain('PMSM1.ia');
    expect(names).toContain('PMSM1.n_rpm');
    expect(names).toContain('PMSM1.Te');
    expect(names).toContain('PMSM1.P_mech');
    expect(names).toContain('PMSM1.P_cu');
  });

  it('enables wound-rotor synchronous machines (16, 17) with 5/6-pin layout and signals', () => {
    for (const type of [LkComponentType.MOTOR_SM_SALIENT, LkComponentType.MOTOR_SM_ROUND]) {
      const meta = getComponentMeta(type, 'LK', 'SM1');
      expect(meta.disabled).toBeFalsy();
      expect(meta.parameters.some((p) => p.key === 'param7')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param20')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param21')).toBe(true);

      const p5 = terminalPositions({
        type,
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { param19: 0 },
      });
      expect(p5.input).toEqual([
        { x: 8, y: 9 },
        { x: 8, y: 10 },
        { x: 8, y: 11 },
      ]);
      expect(p5.output).toEqual([
        { x: 12, y: 9 },
        { x: 12, y: 11 },
      ]);

      const p6 = terminalPositions({
        type,
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { param19: 1 },
      });
      expect(p6.output).toHaveLength(3);
      expect(p6.output[2]).toEqual({ x: 12, y: 10 });

      const sigs = extractAvailableSignalDetails([{ name: 'SM1', type, family: 'LK' }]).map((s) => s.name);
      expect(sigs).toContain('SM1.if');
      expect(sigs).toContain('SM1.Q_elec');
      expect(sigs).toContain('SM1.P_field');
      expect(sigs).toContain('SM1.ikd');
    }
  });

  it('enables induction machines (18, 20, 21) with 3/4-pin layout and signals', () => {
    for (const type of [
      LkComponentType.MOTOR_IM_CAGE,
      LkComponentType.MOTOR_IM,
      LkComponentType.MOTOR_IM_SAT,
    ]) {
      const meta = getComponentMeta(type, 'LK', 'IM1');
      expect(meta.disabled).toBeFalsy();
      expect(meta.parameters.some((p) => p.key === 'param7')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param20')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param21')).toBe(true);
      expect(meta.parameters.some((p) => p.key === 'param23')).toBe(true);

      const p3 = terminalPositions({
        type,
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { param19: 0 },
      });
      expect(p3.input).toEqual([
        { x: 8, y: 9 },
        { x: 8, y: 10 },
        { x: 8, y: 11 },
      ]);
      expect(p3.output).toEqual([]);

      const p4 = terminalPositions({
        type,
        family: 'LK',
        position: [10, 10],
        orientation: Orientation.NORTH_SOUTH,
        parameters: { param19: 1 },
      });
      expect(p4.output).toEqual([{ x: 12, y: 10 }]);

      const sigs = extractAvailableSignalDetails([{ name: 'IM1', type, family: 'LK' }]).map((s) => s.name);
      expect(sigs).toContain('IM1.slip');
      expect(sigs).toContain('IM1.psi_m');
      expect(sigs).toContain('IM1.Lm_eff');
      expect(sigs).toContain('IM1.P_cu_r');
      expect(sigs).toContain('IM1.Q_elec');
    }
  });

  it('enables DC & Universal motors (14, 51) with 4-pin/2-pin geometry and signals', () => {
    const meta14 = getComponentMeta(LkComponentType.MOTOR_DC, 'LK', 'M1');
    expect(meta14.disabled).toBeFalsy();
    expect(meta14.parameters.some((p) => p.key === 'param3')).toBe(true);
    expect(meta14.parameters.some((p) => p.key === 'param20')).toBe(true);
    expect(meta14.parameters.some((p) => p.key === 'param23')).toBe(true);

    // Separately Excited (param3 = 0) -> 4-pin layout
    const p4 = terminalPositions({
      type: LkComponentType.MOTOR_DC,
      family: 'LK',
      position: [10, 10],
      orientation: Orientation.NORTH_SOUTH,
      parameters: { param3: 0 },
    });
    expect(p4.input).toEqual([
      { x: 8, y: 9 },
      { x: 8, y: 11 },
    ]);
    expect(p4.output).toEqual([
      { x: 12, y: 9 },
      { x: 12, y: 11 },
    ]);

    // Universal AC (param3 = 2) -> 2-pin layout
    const p2 = terminalPositions({
      type: LkComponentType.MOTOR_DC,
      family: 'LK',
      position: [10, 10],
      orientation: Orientation.NORTH_SOUTH,
      parameters: { param3: 2 },
    });
    expect(p2.input).toHaveLength(1);
    expect(p2.output).toHaveLength(1);

    const meta51 = getComponentMeta(LkComponentType.MOTOR_DC_PERM, 'LK', 'MPM');
    expect(meta51.disabled).toBeFalsy();
    const sigs = extractAvailableSignalDetails([
      { name: 'M1', type: LkComponentType.MOTOR_DC, family: 'LK' },
      { name: 'MPM', type: LkComponentType.MOTOR_DC_PERM, family: 'LK' },
    ]).map((s) => s.name);
    expect(sigs).toContain('M1.phi_eff');
    expect(sigs).toContain('M1.v_brush');
    expect(sigs).toContain('M1.P_fe');
    expect(sigs).toContain('MPM.e_bemf');
    expect(sigs).toContain('MPM.Te');
  });

  it('exposes Phase 7 CTRL_FLUX_OBSERVER (1065), CTRL_GOTO (1066), CTRL_FROM (1067), and PWM polarity metadata', () => {
    const obs = getComponentMeta(1065, 'CONTROL', 'OBS');
    expect(obs.name).toBe('CTRL_FLUX_OBSERVER');
    expect(obs.terminals.input).toHaveLength(7);
    expect(obs.terminals.output).toHaveLength(4);
    expect(obs.terminals.input[6].optional).toBe(true);
    expect(obs.terminals.output[2].optional).toBe(true);

    const go = getComponentMeta(1066, 'CONTROL', 'GOTO');
    expect(go.name).toBe('CTRL_GOTO');
    expect(go.terminals.input).toHaveLength(1);
    expect(go.terminals.output).toHaveLength(0);

    const fr = getComponentMeta(1067, 'CONTROL', 'FROM');
    expect(fr.name).toBe('CTRL_FROM');
    expect(fr.terminals.input).toHaveLength(0);
    expect(fr.terminals.output).toHaveLength(1);

    const pwm = getComponentMeta(1059, 'CONTROL', 'PWM3');
    expect(pwm.parameters.some((p) => p.key === 'param8' && p.label === 'Compare Polarity')).toBe(true);
    expect(pwm.terminals.input[4].optional).toBe(true);
    expect(pwm.terminals.input[5].optional).toBe(true);
    expect(pwm.terminals.output[7].optional).toBe(true);

    const svpwm = getComponentMeta(1063, 'CONTROL', 'SVPWM');
    expect(svpwm.terminals.output[3].optional).toBe(true);
    expect(svpwm.terminals.output[4].optional).toBe(true);
  });
});
