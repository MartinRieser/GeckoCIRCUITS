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
  let bestDiff = Math.abs(candidates[0] - value);
  for (let i = 1; i < candidates.length; i++) {
    const diff = Math.abs(candidates[i] - value);
    if (diff < bestDiff) {
      bestDiff = diff;
      best = candidates[i];
    }
  }
  return roundSig(best, 4);
}

function allFinitePositive(...vals: number[]): boolean {
  return vals.every((v) => Number.isFinite(v) && v > 0);
}

/** Input specification for an ideal synchronous/asynchronous CCM Buck converter stage. */
export interface BuckInput {
  /** DC input voltage (V, > 0). */
  vin: number;
  /** Target DC output voltage (V, > 0 and < Vin). */
  vout: number;
  /** DC load current (A, > 0). */
  iout: number;
  /** Switching frequency (Hz, > 0). */
  fsw: number;
  /** Peak-to-peak inductor current ripple as % of `iout` (%, > 0). */
  rippleCurrentPct: number;
  /** Peak-to-peak output voltage ripple as % of `vout` (%, > 0; zero-ESR cap assumption). */
  rippleVoltagePct: number;
}

/** Computed Buck converter stage component values and current stresses. */
export interface BuckResult {
  /** Nominal CCM duty ratio D = Vout / Vin. */
  duty: number;
  /** Analytical inductance L = Vout*(1 - D) / (fsw * ΔIL) (H). */
  inductanceH: number;
  /** Analytical output capacitance C = ΔIL / (8 * fsw * ΔVout) (F). */
  capacitanceF: number;
  /** Nearest E24 inductance (H). */
  e24InductanceH: number;
  /** Nearest E24 capacitance (F). */
  e24CapacitanceF: number;
  /** Peak inductor current Iout + ΔIL / 2 (A). */
  ilPeakA: number;
  /** RMS inductor current sqrt(Iout^2 + ΔIL^2 / 12) (A). */
  ilRmsA: number;
  /** Design or input validation warnings. */
  warnings: string[];
}

/**
 * Designs an ideal CCM Buck converter output LC filter stage assuming negligible
 * capacitor ESR and ideal switches.
 */
export function calcBuckStage(input: BuckInput): BuckResult {
  const warnings: string[] = [];
  const { vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct } = input;
  if (!allFinitePositive(vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct)) {
    warnings.push('All inputs must be finite positive values.');
    return {
      duty: 0,
      inductanceH: 0,
      capacitanceF: 0,
      e24InductanceH: 0,
      e24CapacitanceF: 0,
      ilPeakA: 0,
      ilRmsA: 0,
      warnings,
    };
  }
  if (vout >= vin) {
    warnings.push('Buck topology requires Vout < Vin (duty clamped below 100%).');
  }
  const duty = Math.max(0.001, Math.min(0.999, vout / vin));
  const deltaI = Math.max(iout * (rippleCurrentPct / 100), 1e-9);
  const inductanceH = (vout * (1 - duty)) / (fsw * deltaI);
  const deltaV = Math.max(vout * (rippleVoltagePct / 100), 1e-9);
  const capacitanceF = deltaI / (8 * fsw * deltaV);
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

/** Input specification for an ideal CCM Boost converter stage. */
export interface BoostInput {
  /** DC input voltage (V, > 0). */
  vin: number;
  /** Target DC output voltage (V, > Vin). */
  vout: number;
  /** DC load current (A, > 0). */
  iout: number;
  /** Switching frequency (Hz, > 0). */
  fsw: number;
  /** Peak-to-peak inductor current ripple as % of average input current (%, > 0). */
  rippleCurrentPct: number;
  /** Peak-to-peak output voltage ripple as % of `vout` (%, > 0; zero-ESR cap assumption). */
  rippleVoltagePct: number;
}

/** Computed Boost converter stage component values and current stresses. */
export interface BoostResult {
  /** Nominal CCM duty ratio D = 1 - Vin / Vout. */
  duty: number;
  /** Analytical boost inductance L = Vin * D / (fsw * ΔIL) (H). */
  inductanceH: number;
  /** Analytical output capacitance C = Iout * D / (fsw * ΔVout) (F). */
  capacitanceF: number;
  /** Nearest E24 inductance (H). */
  e24InductanceH: number;
  /** Nearest E24 capacitance (F). */
  e24CapacitanceF: number;
  /** Average input inductor current (Vout * Iout) / Vin (A). */
  iinAvgA: number;
  /** Peak inductor current Iin + ΔIL / 2 (A). */
  ilPeakA: number;
  /** RMS inductor current sqrt(Iin^2 + ΔIL^2 / 12) (A). */
  ilRmsA: number;
  /** Design or input validation warnings. */
  warnings: string[];
}

/**
 * Designs an ideal CCM Boost converter power stage assuming ideal switches and zero ESR.
 */
export function calcBoostStage(input: BoostInput): BoostResult {
  const warnings: string[] = [];
  const { vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct } = input;
  if (!allFinitePositive(vin, vout, iout, fsw, rippleCurrentPct, rippleVoltagePct)) {
    warnings.push('All inputs must be finite positive values.');
    return {
      duty: 0,
      inductanceH: 0,
      capacitanceF: 0,
      e24InductanceH: 0,
      e24CapacitanceF: 0,
      iinAvgA: 0,
      ilPeakA: 0,
      ilRmsA: 0,
      warnings,
    };
  }
  if (vout <= vin) {
    warnings.push('Boost topology requires Vout > Vin.');
  }
  const safeVout = Math.max(vout, vin + 1e-3);
  const rawDuty = 1 - vin / safeVout;
  const duty = Math.max(0.01, Math.min(0.95, rawDuty));
  if (rawDuty < 0.01 || rawDuty > 0.95) {
    warnings.push('Duty cycle clamped to [1%, 95%] operating bounds.');
  }
  if (duty > 0.85) {
    warnings.push('High duty cycle (>85%) increases switch stress and RHP zero constraints.');
  }
  const iinAvgA = (vout * iout) / vin;
  const deltaI = Math.max(iinAvgA * (rippleCurrentPct / 100), 1e-9);
  const inductanceH = (vin * duty) / (fsw * deltaI);
  const deltaV = Math.max(vout * (rippleVoltagePct / 100), 1e-9);
  const capacitanceF = (iout * duty) / (fsw * deltaV);
  const ilPeakA = iinAvgA + deltaI / 2;
  const ilRmsA = Math.sqrt(iinAvgA * iinAvgA + (deltaI * deltaI) / 12);
  if (rippleCurrentPct > 60) {
    warnings.push('Inductor ripple > 60% may push converter toward discontinuous conduction (DCM).');
  }
  return {
    duty,
    inductanceH,
    capacitanceF,
    e24InductanceH: nearestE24(inductanceH),
    e24CapacitanceF: nearestE24(capacitanceF),
    iinAvgA,
    ilPeakA,
    ilRmsA,
    warnings,
  };
}

/** Input specification for a Half-Bridge LLC resonant tank (FHA design). */
export interface LlcInput {
  /** Nominal DC bus input voltage (V, > 0; half-bridge tank drive is Vin/2). */
  vinNominal: number;
  /** Regulated DC output voltage (V, > 0). */
  vout: number;
  /** Rated output power (W, > 0). */
  pOut: number;
  /** Series resonant frequency fr = 1 / (2π√(Lr*Cr)) (Hz, > 0). */
  fRes: number;
  /** Loaded quality factor Q = Z0 / Rac (> 0). */
  qFactor: number;
  /** Inductance ratio Ln = Lm / Lr (> 0). */
  lnRatio: number;
}

/** Computed Half-Bridge LLC resonant tank parameters using First Harmonic Approximation (FHA). */
export interface LlcResult {
  /** Transformer turns ratio n = Vin / (2 * Vout) for half-bridge unity gain at fr. */
  turnsRatioN: number;
  /** Reflected AC equivalent load resistance Rac = (8 / π²) * n² * (Vout² / Pout) (Ω). */
  rAcOhm: number;
  /** Series resonant inductance Lr (H). */
  lrH: number;
  /** Resonant capacitance Cr (F). */
  crF: number;
  /** Magnetizing inductance Lm = Ln * Lr (H). */
  lmH: number;
  /** Nearest E24 series resonant inductance (H). */
  e24LrH: number;
  /** Nearest E24 resonant capacitance (F). */
  e24CrF: number;
  /** Nearest E24 magnetizing inductance (H). */
  e24LmH: number;
  /** Characteristic tank impedance Z0 = sqrt(Lr / Cr) (Ω). */
  z0Ohm: number;
  /** Series resonant frequency fr (Hz). */
  fResHz: number;
  /** Lower pole resonant frequency fm = fr / sqrt(1 + Ln) (Hz). */
  fMinHz: number;
  /** Design or input validation warnings. */
  warnings: string[];
}

/**
 * Computes Half-Bridge LLC resonant tank parameters via First Harmonic Approximation (FHA)
 * assuming unity resonant gain at `fRes` and negligible rectifier diode drop.
 */
export function calcLlcTank(input: LlcInput): LlcResult {
  const warnings: string[] = [];
  const { vinNominal, vout, pOut, fRes, qFactor, lnRatio } = input;
  if (!allFinitePositive(vinNominal, vout, pOut, fRes, qFactor, lnRatio)) {
    warnings.push('All LLC tank inputs must be finite positive values.');
    return {
      turnsRatioN: 0,
      rAcOhm: 0,
      lrH: 0,
      crF: 0,
      lmH: 0,
      e24LrH: 0,
      e24CrF: 0,
      e24LmH: 0,
      z0Ohm: 0,
      fResHz: 0,
      fMinHz: 0,
      warnings,
    };
  }
  const turnsRatioN = vinNominal / (2 * vout);
  const rAcOhm = (8 / (Math.PI * Math.PI)) * turnsRatioN * turnsRatioN * ((vout * vout) / pOut);
  const z0Ohm = qFactor * rAcOhm;
  const omega = 2 * Math.PI * fRes;
  const lrH = z0Ohm / omega;
  const crF = 1 / (omega * z0Ohm);
  const lmH = lnRatio * lrH;
  const fMinHz = fRes / Math.sqrt(1 + lnRatio);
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
    fResHz: fRes,
    fMinHz,
    warnings,
  };
}

/** Input specification for a 2nd-order Butterworth LC low-pass filter. */
export interface LcFilterInput {
  /** Desired -3 dB cutoff frequency fc (Hz, > 0). */
  fCutoff: number;
  /** Terminating load impedance Zload (Ω, > 0). */
  zLoad: number;
}

/** Computed singly-terminated Butterworth LC low-pass filter values (ζ = 1/√2). */
export interface LcFilterResult {
  /** Filter inductance L = √2 * Zload / ωc (H). */
  inductanceH: number;
  /** Filter capacitance C = 1 / (√2 * ωc * Zload) (F). */
  capacitanceF: number;
  /** Nearest E24 inductance (H). */
  e24InductanceH: number;
  /** Nearest E24 capacitance (F). */
  e24CapacitanceF: number;
  /** Exact stopband attenuation magnitude at 10 * fc (dB). */
  attenuationAt10xDb: number;
  /** Input validation warnings. */
  warnings: string[];
}

/**
 * Designs a maximally flat 2nd-order Butterworth LC low-pass filter (`ζ = 1/√2`,
 * -3 dB at `fCutoff`) terminated into `zLoad`.
 */
export function calcLcFilter(input: LcFilterInput): LcFilterResult {
  const warnings: string[] = [];
  const { fCutoff, zLoad } = input;
  if (!allFinitePositive(fCutoff, zLoad)) {
    warnings.push('Cutoff frequency and characteristic load impedance must be finite positive values.');
    return {
      inductanceH: 0,
      capacitanceF: 0,
      e24InductanceH: 0,
      e24CapacitanceF: 0,
      attenuationAt10xDb: 0,
      warnings,
    };
  }
  const omega = 2 * Math.PI * fCutoff;
  const inductanceH = (Math.SQRT2 * zLoad) / omega;
  const capacitanceF = 1 / (Math.SQRT2 * omega * zLoad);
  const attenuationAt10xDb = Number((20 * Math.log10(Math.sqrt(1 + Math.pow(10, 4)))).toFixed(3));
  return {
    inductanceH,
    capacitanceF,
    e24InductanceH: nearestE24(inductanceH),
    e24CapacitanceF: nearestE24(capacitanceF),
    attenuationAt10xDb,
    warnings,
  };
}

/** Input specification for steady-state semiconductor heatsink thermal budgeting. */
export interface HeatsinkInput {
  /** Total device power dissipation (W, > 0). */
  pLossW: number;
  /** Ambient air temperature (°C). */
  tAmbientC: number;
  /** Maximum allowable junction temperature (°C, > `tAmbientC`). */
  tJunctionMaxC: number;
  /** Junction-to-case thermal resistance Rθjc (K/W, >= 0). */
  rThetaJc: number;
  /** Case-to-sink interface material thermal resistance Rθcs (K/W, >= 0). */
  rThetaCs: number;
}

/** Steady-state thermal resistance budget and temperature limits. */
export interface HeatsinkResult {
  /** Maximum allowable heatsink-to-ambient thermal resistance Rθsa (K/W). */
  rThetaSaMax: number;
  /** Maximum allowable case temperature Tc,max = Tj,max - P * Rθjc (°C). */
  tCaseMaxC: number;
  /** Junction temperature even with an ideal 0 K/W heatsink (°C). */
  tJunctionAtZeroSaC: number;
  /** Remaining thermal temperature margin Tj,max - Tj(0 K/W) (°C). */
  marginC: number;
  /** Thermal or input validation warnings. */
  warnings: string[];
}

/**
 * Computes steady-state heatsink thermal resistance requirement `Rθsa,max`
 * using the series thermal stack `Tj = Ta + P * (Rθjc + Rθcs + Rθsa)`.
 */
export function calcHeatsink(input: HeatsinkInput): HeatsinkResult {
  const warnings: string[] = [];
  const { pLossW, tAmbientC, tJunctionMaxC, rThetaJc, rThetaCs } = input;
  if (
    !Number.isFinite(pLossW) ||
    !Number.isFinite(tAmbientC) ||
    !Number.isFinite(tJunctionMaxC) ||
    !Number.isFinite(rThetaJc) ||
    !Number.isFinite(rThetaCs) ||
    pLossW <= 0 ||
    rThetaJc < 0 ||
    rThetaCs < 0
  ) {
    warnings.push('Power loss must be > 0 W and thermal resistances must be finite non-negative numbers.');
    return {
      rThetaSaMax: 0,
      tCaseMaxC: 0,
      tJunctionAtZeroSaC: 0,
      marginC: 0,
      warnings,
    };
  }
  if (tAmbientC >= tJunctionMaxC) {
    warnings.push('Ambient temperature meets or exceeds maximum junction temperature.');
  }
  const rThetaTotalMax = (tJunctionMaxC - tAmbientC) / pLossW;
  const rThetaSaMax = rThetaTotalMax - rThetaJc - rThetaCs;
  const tCaseMaxC = tJunctionMaxC - pLossW * rThetaJc;
  const tJunctionAtZeroSaC = tAmbientC + pLossW * (rThetaJc + rThetaCs);
  const marginC = tJunctionMaxC - tJunctionAtZeroSaC;
  if (rThetaSaMax < 0) {
    warnings.push(
      `Thermal budget exceeded (${tJunctionAtZeroSaC.toFixed(1)}°C > ${tJunctionMaxC}°C even with 0 K/W heatsink). Reduce loss or improve TIM.`,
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

/** Input specification for an unloaded resistive voltage divider with E24 snapping. */
export interface VoltageDividerInput {
  /** Input voltage (V, > 0). */
  vin: number;
  /** Desired unloaded output voltage (V, 0 < Vout < Vin). */
  voutTarget: number;
  /** Target series sum Rtop + Rbottom (Ω, > 0). */
  rTotalTarget: number;
}

/** Computed resistive divider values, E24-snapped actual Vout, and power loss. */
export interface VoltageDividerResult {
  /** Ideal upper resistor Rtop (Ω). */
  rTopOhm: number;
  /** Ideal lower resistor Rbottom (Ω). */
  rBottomOhm: number;
  /** Nearest E24 upper resistor (Ω). */
  e24TopOhm: number;
  /** Nearest E24 lower resistor (Ω). */
  e24BottomOhm: number;
  /** Resulting unloaded output voltage using E24 resistors (V). */
  actualVout: number;
  /** Relative output voltage error vs `voutTarget` (%). */
  errorPct: number;
  /** Steady-state power dissipation in the E24 divider (W). */
  powerDissW: number;
  /** Design or input validation warnings. */
  warnings: string[];
}

/**
 * Designs a two-resistor voltage divider and independently snaps `Rtop` and `Rbottom`
 * to standard E24 values.
 */
export function calcVoltageDivider(input: VoltageDividerInput): VoltageDividerResult {
  const warnings: string[] = [];
  const { vin, voutTarget, rTotalTarget } = input;
  if (!allFinitePositive(vin, voutTarget, rTotalTarget)) {
    warnings.push('Vin, Vout target, and total resistance must be finite positive values.');
    return {
      rTopOhm: 0,
      rBottomOhm: 0,
      e24TopOhm: 0,
      e24BottomOhm: 0,
      actualVout: 0,
      errorPct: 0,
      powerDissW: 0,
      warnings,
    };
  }
  if (voutTarget >= vin) {
    warnings.push('Passive divider output must satisfy 0 < Vout < Vin.');
  }
  const ratio = Math.max(0.001, Math.min(0.999, voutTarget / vin));
  const rBottomOhm = rTotalTarget * ratio;
  const rTopOhm = rTotalTarget * (1 - ratio);
  const e24TopOhm = nearestE24(rTopOhm);
  const e24BottomOhm = nearestE24(rBottomOhm);
  const denom = Math.max(e24TopOhm + e24BottomOhm, 1e-9);
  const actualVout = vin * (e24BottomOhm / denom);
  const errorPct = ((actualVout - voutTarget) / voutTarget) * 100;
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
