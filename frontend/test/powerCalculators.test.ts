import { describe, expect, it } from 'vitest';
import {
  calcBoostStage,
  calcBuckStage,
  calcHeatsink,
  calcLcFilter,
  calcLlcTank,
  calcVoltageDivider,
  nearestE24,
} from '../src/tools/powerCalculators';

describe('Power Electronics Design Calculators', () => {
  it('snaps values to the nearest E24 standard decade entry', () => {
    expect(nearestE24(4.65e3)).toBeCloseTo(4.7e3, 1);
    expect(nearestE24(9.9e-6)).toBeCloseTo(10e-6, 9);
    expect(nearestE24(0)).toBe(0);
  });

  it('computes Buck stage inductance, capacitance, duty, and warns when Vout >= Vin', () => {
    const res = calcBuckStage({
      vin: 48,
      vout: 12,
      iout: 10,
      fsw: 100e3,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(res.duty).toBeCloseTo(0.25, 4);
    expect(res.inductanceH).toBeCloseTo(30e-6, 8);
    expect(res.capacitanceF).toBeCloseTo(31.25e-6, 8);
    expect(res.ilPeakA).toBeCloseTo(11.5, 4);
    expect(res.warnings).toEqual([]);

    const bad = calcBuckStage({
      vin: 12,
      vout: 24,
      iout: 2,
      fsw: 100e3,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(bad.warnings.length).toBeGreaterThan(0);
  });

  it('computes Boost stage parameters and warns when duty > 85%', () => {
    const res = calcBoostStage({
      vin: 12,
      vout: 48,
      iout: 2,
      fsw: 100e3,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(res.duty).toBeCloseTo(0.75, 4);
    expect(res.iinAvgA).toBeCloseTo(8, 4);
    expect(res.inductanceH).toBeCloseTo((12 * 0.75) / (100e3 * 2.4), 8);
    expect(res.warnings).toEqual([]);

    const highD = calcBoostStage({
      vin: 5,
      vout: 100,
      iout: 1,
      fsw: 100e3,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(highD.warnings.some((w) => w.includes('85%'))).toBe(true);
  });

  it('computes LLC resonant tank Lr, Cr, Lm, and LC filter cutoff', () => {
    const llc = calcLlcTank({
      vinNominal: 400,
      vout: 48,
      pOut: 1000,
      fRes: 100e3,
      qFactor: 0.4,
      lnRatio: 5,
    });
    const frCheck = 1 / (2 * Math.PI * Math.sqrt(llc.lrH * llc.crF));
    expect(frCheck).toBeCloseTo(100e3, 0);
    expect(llc.lmH).toBeCloseTo(5 * llc.lrH, 9);
    expect(llc.warnings).toEqual([]);

    const lc = calcLcFilter({ fCutoff: 10e3, zLoad: 10 });
    const fcCheck = 1 / (2 * Math.PI * Math.sqrt(lc.inductanceH * lc.capacitanceF));
    expect(fcCheck).toBeCloseTo(10e3, 1);
    expect(lc.attenuationAt10xDb).toBe(40);
  });

  it('computes heatsink thermal resistance and flags exceeded thermal budget', () => {
    const ok = calcHeatsink({
      pLossW: 10,
      tAmbientC: 40,
      tJunctionMaxC: 125,
      rThetaJc: 1.0,
      rThetaCs: 0.5,
    });
    expect(ok.rThetaSaMax).toBeCloseTo(7.0, 4);
    expect(ok.warnings).toEqual([]);

    const over = calcHeatsink({
      pLossW: 100,
      tAmbientC: 40,
      tJunctionMaxC: 125,
      rThetaJc: 1.0,
      rThetaCs: 0.5,
    });
    expect(over.rThetaSaMax).toBeLessThan(0);
    expect(over.warnings.length).toBeGreaterThan(0);
  });

  it('computes E24 voltage divider with actual Vout error percentage', () => {
    const div = calcVoltageDivider({ vin: 12, voutTarget: 3.3, rTotalTarget: 10e3 });
    expect(div.e24TopOhm).toBeGreaterThan(div.e24BottomOhm);
    expect(div.actualVout).toBeGreaterThan(3.0);
    expect(div.actualVout).toBeLessThan(3.6);
    expect(Math.abs(div.errorPct)).toBeLessThan(5);
  });
});
