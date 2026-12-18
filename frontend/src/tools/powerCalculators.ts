/**
 * Pure analytical power-electronics design calculators with nearest E24 standard
 * component snapping and physics/sanity warnings. Zero runtime `eval`.
 */
import { SEQ_E24, roundSig } from '../properties/valueStep';

/** Snaps any positive engineering quantity to the nearest standard E24 value. */
export function nearestE24(value: number): number {
  if (!Number.isFinite(value) || value <= 0) return 0;
  const exp = Math.floor(Math.log10(value));
  const pow10 = Math.pow(10, exp);
  const candidates: number[] = [];
  for (const decade of [pow10 / 10, pow10, pow10 * 10]) {
    for (const s of SEQ_E24) {
      candidates.push(s * decade);
    }
  }
  let best = candidates[0];
  let bestRel = Math.abs(candidates[0] - value);
  for (let i = 1; i < candidates.length; i++) {
    const diff = Math.abs(candidates[i] - value);
    if (diff < bestRel) {
      bestRel = diff;
      best = candidates[i];
    }
  }
  return roundSig(best, 4);
}

export interface BuckInput {
  vin: number;
  vout: number;
  iout: number;
  fsw: number;
  rippleCurrentPct: number;
  rippleVoltagePct: number;
}

export interface BuckResult {
  duty: number;
  inductanceH: number;
  capacitanceF: number;
  e24InductanceH: number;
  e24CapacitanceF: number;
  ilPeakA: number;
  ilRmsA: number;
  warnings: string[];
}

export function calcBuckStage(input: BuckInput): BuckResult {
  const warnings: string[] = [];
  const { vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct } = input;
  if (vin <= 0 || vout <= 0 || iout <= 0 || fsw <= 0 || rippleCurrentPct <= 0 || rippleVoltagePct <= 0) {
    warnings.push('All inputs must be positive values.');
  }
  if (vout >= vin) {
    warnings.push('Buck topology requires Vout < Vin (duty clamped below 100%).');
  }
  const safeVin = Math.max(vin, 1e-6);
  const duty = Math.max(0.001, Math.min(0.999, vout / safeVin));
  const deltaI = Math.max(iout * (rippleCurrentPct / 100), 1e-9);
  const inductanceH = (Math.max(vout, 1e-6) * (1 - duty)) / (Math.max(fsw, 1) * deltaI);
  const deltaV = Math.max(vout * (rippleVoltagePct / 100), 1e-9);
  const capacitanceF = deltaI / (8 * Math.max(fsw, 1) * deltaV);
  const ilPeakA = iout + deltaI / 2;
  const ilRmsA = Math.sqrt(iout * iout + (deltaI * deltaI) / 12);
  if (rippleCurrentPct > 60) {
    warnings.push('Inductor ripple > 60% may push converter toward discontinuous conduction (DCM).');
  }
  return {
    duty,
    inductanceH,
    capacitanceF,
    e24InductanceH: nearestE24(inductanceH),
    e24CapacitanceF: nearestE24(capacitanceF),
    ilPeakA,
    ilRmsA,
    warnings,
  };
}

export interface BoostInput {
  vin: number;
  vout: number;
  iout: number;
  fsw: number;
  rippleCurrentPct: number;
  rippleVoltagePct: number;
}

export interface BoostResult {
  duty: number;
  inductanceH: number;
  capacitanceF: number;
  e24InductanceH: number;
  e24CapacitanceF: number;
  iinAvgA: number;
  ilPeakA: number;
  warnings: string[];
}

export function calcBoostStage(input: BoostInput): BoostResult {
  const warnings: string[] = [];
  const { vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct } = input;
  if (vin <= 0 || vout <= 0 || iout <= 0 || fsw <= 0 || rippleCurrentPct <= 0 || rippleVoltagePct <= 0) {
    warnings.push('All inputs must be positive values.');
  }
  if (vout <= vin) {
    warnings.push('Boost topology requires Vout > Vin.');
  }
  const safeVout = Math.max(vout, vin + 1e-3, 1e-3);
  const duty = Math.max(0.01, Math.min(0.95, 1 - Math.max(vin, 1e-6) / safeVout));
  if (duty > 0.85) {
    warnings.push('High duty cycle (>85%) increases switch stress and RHP zero constraints.');
  }
  const iinAvgA = (Math.max(vout, 1e-6) * iout) / Math.max(vin, 1e-6);
  const deltaI = Math.max(iinAvgA * (rippleCurrentPct / 100), 1e-9);
  const inductanceH = (Math.max(vin, 1e-6) * duty) / (Math.max(fsw, 1) * deltaI);
  const deltaV = Math.max(vout * (rippleVoltagePct / 100), 1e-9);
  const capacitanceF = (iout * duty) / (Math.max(fsw, 1) * deltaV);
  const ilPeakA = iinAvgA + deltaI / 2;
  return {
    duty,
    inductanceH,
    capacitanceF,
    e24InductanceH: nearestE24(inductanceH),
    e24CapacitanceF: nearestE24(capacitanceF),
    iinAvgA,
    ilPeakA,
    warnings,
  };
}

export interface LlcInput {
  vinNominal: number;
  vout: number;
  pOut: number;
  fRes: number;
  qFactor: number;
  lnRatio: number;
}

export interface LlcResult {
  turnsRatioN: number;
  rAcOhm: number;
  lrH: number;
  crF: number;
  lmH: number;
  e24LrH: number;
  e24CrF: number;
  e24LmH: number;
  z0Ohm: number;
  fResHz: number;
  fMinHz: number;
  warnings: string[];
}

export function calcLlcTank(input: LlcInput): LlcResult {
  const warnings: string[] = [];
  const { vinNominal, vout, pOut, fRes, qFactor, lnRatio } = input;
  if (vinNominal <= 0 || vout <= 0 || pOut <= 0 || fRes <= 0 || qFactor <= 0 || lnRatio <= 0) {
    warnings.push('All LLC tank inputs must be positive.');
  }
  const safeVout = Math.max(vout, 1e-6);
  const safePout = Math.max(pOut, 1e-6);
  const safeF = Math.max(fRes, 1);
  const turnsRatioN = vinNominal / (2 * safeVout);
  const rAcOhm = (8 / (Math.PI * Math.PI)) * turnsRatioN * turnsRatioN * ((safeVout * safeVout) / safePout);
  const z0Ohm = Math.max(qFactor, 0.01) * rAcOhm;
  const omega = 2 * Math.PI * safeF;
  const lrH = z0Ohm / omega;
  const crF = 1 / (omega * z0Ohm);
  const lmH = Math.max(lnRatio, 0.1) * lrH;
  const fMinHz = safeF / Math.sqrt(1 + Math.max(lnRatio, 0.1));
  if (lnRatio < 3 || lnRatio > 10) {
    warnings.push('Typical LLC inductance ratio Ln = Lm/Lr lies between 3 and 10.');
  }
  if (qFactor > 0.8) {
    warnings.push('High Q (>0.8) narrows peak gain margin at full load.');
  }
  return {
    turnsRatioN,
    rAcOhm,
    lrH,
    crF,
    lmH,
    e24LrH: nearestE24(lrH),
    e24CrF: nearestE24(crF),
    e24LmH: nearestE24(lmH),
    z0Ohm,
    fResHz: safeF,
    fMinHz,
    warnings,
  };
}

export interface LcFilterInput {
  fCutoff: number;
  zLoad: number;
}

export interface LcFilterResult {
  inductanceH: number;
  capacitanceF: number;
  e24InductanceH: number;
  e24CapacitanceF: number;
  attenuationAt10xDb: number;
  warnings: string[];
}

export function calcLcFilter(input: LcFilterInput): LcFilterResult {
  const warnings: string[] = [];
  const { fCutoff, zLoad } = input;
  if (fCutoff <= 0 || zLoad <= 0) {
    warnings.push('Cutoff frequency and characteristic load impedance must be positive.');
  }
  const safeF = Math.max(fCutoff, 1);
  const safeZ = Math.max(zLoad, 1e-3);
  const omega = 2 * Math.PI * safeF;
  const inductanceH = safeZ / omega;
  const capacitanceF = 1 / (omega * safeZ);
  return {
    inductanceH,
    capacitanceF,
    e24InductanceH: nearestE24(inductanceH),
    e24CapacitanceF: nearestE24(capacitanceF),
    attenuationAt10xDb: 40,
    warnings,
  };
}

export interface HeatsinkInput {
  pLossW: number;
  tAmbientC: number;
  tJunctionMaxC: number;
  rThetaJc: number;
  rThetaCs: number;
}

export interface HeatsinkResult {
  rThetaSaMax: number;
  tCaseMaxC: number;
  tJunctionAtZeroSaC: number;
  marginC: number;
  warnings: string[];
}

export function calcHeatsink(input: HeatsinkInput): HeatsinkResult {
  const warnings: string[] = [];
  const { pLossW, tAmbientC, tJunctionMaxC, rThetaJc, rThetaCs } = input;
  if (pLossW <= 0) {
    warnings.push('Power dissipation must be > 0 W.');
  }
  const safeP = Math.max(pLossW, 1e-6);
  const rThetaTotalMax = (tJunctionMaxC - tAmbientC) / safeP;
  const rThetaSaMax = rThetaTotalMax - rThetaJc - rThetaCs;
  const tCaseMaxC = tJunctionMaxC - safeP * rThetaJc;
  const tJunctionAtZeroSaC = tAmbientC + safeP * (rThetaJc + rThetaCs);
  const marginC = tJunctionMaxC - tJunctionAtZeroSaC;
  if (rThetaSaMax < 0) {
    warnings.push(
      `Thermal budget exceeded (${tJunctionAtZeroSaC.toFixed(1)}°C >= ${tJunctionMaxC}°C even with 0 K/W heatsink). Reduce loss or improve TIM.`,
    );
  }
  return {
    rThetaSaMax,
    tCaseMaxC,
    tJunctionAtZeroSaC,
    marginC,
    warnings,
  };
}

export interface VoltageDividerInput {
  vin: number;
  voutTarget: number;
  rTotalTarget: number;
}

export interface VoltageDividerResult {
  rTopOhm: number;
  rBottomOhm: number;
  e24TopOhm: number;
  e24BottomOhm: number;
  actualVout: number;
  errorPct: number;
  powerDissW: number;
  warnings: string[];
}

export function calcVoltageDivider(input: VoltageDividerInput): VoltageDividerResult {
  const warnings: string[] = [];
  const { vin, voutTarget, rTotalTarget } = input;
  if (vin <= 0 || voutTarget <= 0 || rTotalTarget <= 0) {
    warnings.push('Vin, Vout target, and total resistance must be positive.');
  }
  if (voutTarget >= vin) {
    warnings.push('Passive divider output must satisfy 0 < Vout < Vin.');
  }
  const ratio = Math.max(0.001, Math.min(0.999, voutTarget / Math.max(vin, 1e-6)));
  const rBottomOhm = rTotalTarget * ratio;
  const rTopOhm = rTotalTarget * (1 - ratio);
  const e24TopOhm = nearestE24(rTopOhm);
  const e24BottomOhm = nearestE24(rBottomOhm);
  const denom = Math.max(e24TopOhm + e24BottomOhm, 1e-9);
  const actualVout = vin * (e24BottomOhm / denom);
  const errorPct = voutTarget !== 0 ? ((actualVout - voutTarget) / voutTarget) * 100 : 0;
  const powerDissW = (vin * vin) / denom;
  if (powerDissW > 0.25) {
    warnings.push('Divider dissipation exceeds 250 mW; consider higher resistor values.');
  }
  return {
    rTopOhm,
    rBottomOhm,
    e24TopOhm,
    e24BottomOhm,
    actualVout,
    errorPct,
    powerDissW,
    warnings,
  };
}
