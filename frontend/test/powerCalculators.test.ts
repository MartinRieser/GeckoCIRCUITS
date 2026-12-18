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
    const omegaC = 2 * Math.PI * 10e3;
    expect(lc.inductanceH).toBeCloseTo((Math.SQRT2 * 10) / omegaC, 8);
    expect(lc.capacitanceF).toBeCloseTo(1 / (Math.SQRT2 * omegaC * 10), 10);
    const fcCheck = 1 / (2 * Math.PI * Math.sqrt(lc.inductanceH * lc.capacitanceF));
    expect(fcCheck).toBeCloseTo(10e3, 1);
    expect(lc.attenuationAt10xDb).toBeCloseTo(40, 2);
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

  it('computes boost inductor RMS current and warns on excessive ripple', () => {
    const boostHighRipple = calcBoostStage({
      vin: 12,
      vout: 48,
      iout: 2.5,
      fsw: 50e3,
      rippleCurrentPct: 80,
      rippleVoltagePct: 1,
    });
    expect(boostHighRipple.ilRmsA).toBeGreaterThan(boostHighRipple.iinAvgA);
    expect(boostHighRipple.warnings.some((w) => /ripple/i.test(w))).toBe(true);
  });

  it('handles NaN, zero, and negative inputs safely across all 6 calculators', () => {
    const buckBad = calcBuckStage({
      vin: 0,
      vout: Number.NaN,
      iout: -5,
      fsw: 100e3,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(Number.isFinite(buckBad.inductanceH)).toBe(true);
    expect(buckBad.inductanceH).toBe(0);
    expect(buckBad.warnings.length).toBeGreaterThan(0);

    const boostBad = calcBoostStage({
      vin: -10,
      vout: 48,
      iout: 2,
      fsw: 0,
      rippleCurrentPct: 30,
      rippleVoltagePct: 1,
    });
    expect(Number.isFinite(boostBad.ilRmsA)).toBe(true);
    expect(boostBad.inductanceH).toBe(0);
    expect(boostBad.warnings.length).toBeGreaterThan(0);

    const llcBad = calcLlcTank({
      vinNominal: 400,
      vout: 48,
      pOut: Number.NaN,
      fRes: 100e3,
      qFactor: 0.4,
      lnRatio: 5,
    });
    expect(Number.isFinite(llcBad.lrH)).toBe(true);
    expect(llcBad.lrH).toBe(0);
    expect(llcBad.warnings.length).toBeGreaterThan(0);

    const lcBad = calcLcFilter({ fCutoff: -100, zLoad: 10 });
    expect(Number.isFinite(lcBad.inductanceH)).toBe(true);
    expect(lcBad.inductanceH).toBe(0);
    expect(lcBad.warnings.length).toBeGreaterThan(0);

    const sinkBad = calcHeatsink({
      pLossW: 0,
      tAmbientC: 25,
      tJunctionMaxC: 125,
      rThetaJc: 0.5,
      rThetaCs: 0.2,
    });
    expect(Number.isFinite(sinkBad.rThetaSaMax)).toBe(true);
    expect(sinkBad.rThetaSaMax).toBe(0);
    expect(sinkBad.warnings.length).toBeGreaterThan(0);

    const divBad = calcVoltageDivider({
      vin: 0,
      voutTarget: 3.3,
      rTotalTarget: 10e3,
    });
    expect(Number.isFinite(divBad.rTopOhm)).toBe(true);
    expect(divBad.rTopOhm).toBe(0);
    expect(divBad.warnings.length).toBeGreaterThan(0);
  });
});
