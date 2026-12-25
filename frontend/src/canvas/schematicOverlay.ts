/**
 * Post-simulation schematic readout & power-flow ("Energy View") computation.
 * Computes per-net voltages, per-component currents/power/temperatures, wire
 * power flow weights, and a circuit-wide input/output/loss energy ledger.
 */
import type { EditorComponent, EditorWire } from '../model/types';
import { LkComponentType } from '../model/constants';
import { getComponentMeta, isCircuitPowerComponent } from '../model/componentSchema';
import { terminalPositions } from '../model/geometry';
import { analyzeElectricalNets, type NetAnalysisResult } from './netHighlight';

/** Post-simulation voltage summary for a labeled electrical net. */
export interface NetReadout {
  /** Net label name. */
  netLabel: string;
  /** Time-mean voltage across the simulated run (V). */
  meanV: number;
  /** RMS voltage across the simulated run (V). */
  rmsV: number;
  /** Instantaneous voltage at the active scope cursor (or final sample) (V). */
  instantV: number;
}

/** Post-simulation electrical/thermal summary for a single schematic component. */
export interface ComponentReadout {
  /** Component identifier (e.g., `R_load`, `L.1`). */
  name: string;
  /** RMS branch current (A), if available. */
  currentRmsA?: number;
  /** Average dissipated or transferred power (W), if available. */
  powerAvgW?: number;
  /** Instantaneous junction/node temperature at the active cursor (°C), if available. */
  tempC?: number;
  /** True when `|powerAvgW|` exceeds an explicit component rating (`pRated`/`P_max`). */
  overstress?: boolean;
}

/** Single row in the circuit-wide Energy & Power Ledger. */
export interface EnergyLedgerEntry {
  /** Component name. */
  name: string;
  /** Average power in Watts. */
  powerW: number;
  /** Classification in the power balance (`reactive`, `magnetic`, and `auxiliary` elements are excluded from losses). */
  kind: 'source' | 'load' | 'loss' | 'reactive' | 'magnetic' | 'auxiliary';
}

/** Aggregated power balance and efficiency summary for Energy View. */
export interface EnergyLedger {
  /** Total source power magnitude (W). */
  totalInputW: number;
  /** Total load power magnitude (W). */
  totalOutputW: number;
  /** Total resistive/switching loss power magnitude (W). */
  totalLossW: number;
  /** End-to-end efficiency percentage (`totalOutputW / totalInputW * 100`), or null if undefined. */
  efficiencyPct: number | null;
  /** True when apparent efficiency exceeds 100% (non-steady-state reactive energy discharge). */
  isTransientEfficiency: boolean;
  /** Per-component breakdown entries. */
  entries: EnergyLedgerEntry[];
  /** Maximum `|powerW|` across ledger entries, used to normalize wire band widths. */
  maxAbsPowerW: number;
  /** Number of `TH_PvCHIP` thermal loss injectors in the schematic. */
  thermalChipCount: number;
  /** Sum of mean heat power injected into coupled `TH_PvCHIP` nodes (W), or null if unavailable. */
  thermalInjectedW: number | null;
}

/** Complete post-simulation schematic overlay dataset consumed by `Sheet` and `htmlReport`. */
export interface SchematicOverlayData {
  /** Per-net voltage summaries keyed by net label. */
  netReadouts: Map<string, NetReadout>;
  /** Per-component electrical & thermal summaries keyed by component name. */
  componentReadouts: Map<string, ComponentReadout>;
  /** Power-flow weight (W) mapped by wire index for Energy View bands. */
  wirePowerW: Map<number, number>;
  /** Circuit-wide power balance ledger. */
  energyLedger: EnergyLedger;
}

/** Cursor-independent precomputed overlay data plus resolved series references for fast cursor updates. */
export interface SchematicOverlayBase extends SchematicOverlayData {
  /** Resolved voltage series per net label for O(1) cursor lookup. */
  netSeries: Map<string, number[]>;
  /** Resolved temperature series per component name for O(1) cursor lookup. */
  tempSeries: Map<string, number[]>;
}

function summarizeSeries(
  arr: number[] | undefined,
  cursorIndex?: number | null,
): { mean: number; rms: number; instant: number } | null {
  if (!arr || arr.length === 0) return null;
  let sum = 0;
  let sumSq = 0;
  let count = 0;
  for (let i = 0; i < arr.length; i++) {
    const v = arr[i];
    if (!Number.isFinite(v)) continue;
    sum += v;
    sumSq += v * v;
    count++;
  }
  if (count === 0) return null;
  const idx =
    cursorIndex !== undefined && cursorIndex !== null && cursorIndex >= 0 && cursorIndex < arr.length
      ? cursorIndex
      : arr.length - 1;
  const instant = Number.isFinite(arr[idx]) ? arr[idx] : sum / count;
  return {
    mean: sum / count,
    rms: Math.sqrt(sumSq / count),
    instant,
  };
}

function buildLowerKeyMap(results: Record<string, number[]>): Map<string, string> {
  const lowerMap = new Map<string, string>();
  for (const k of Object.keys(results)) {
    lowerMap.set(k.toLowerCase(), k);
  }
  return lowerMap;
}

function findSeriesCI(
  results: Record<string, number[]>,
  lowerMap: Map<string, string>,
  candidates: string[],
): number[] | undefined {
  for (const cand of candidates) {
    if (results[cand] && results[cand].length > 0) return results[cand];
  }
  for (const cand of candidates) {
    const match = lowerMap.get(cand.toLowerCase());
    if (match && results[match]?.length > 0) return results[match];
  }
  return undefined;
}

function sampleAtCursor(arr: number[] | undefined, fallback: number, cursorIndex?: number | null): number {
  if (!arr || arr.length === 0) return fallback;
  const idx =
    cursorIndex !== undefined && cursorIndex !== null && cursorIndex >= 0 && cursorIndex < arr.length
      ? cursorIndex
      : arr.length - 1;
  return Number.isFinite(arr[idx]) ? arr[idx] : fallback;
}

/**
 * Computes the cursor-independent portion of the schematic overlay (net RMS/mean,
 * component power/losses, wire power weights, and energy ledger). Pair with
 * {@link applySchematicOverlayCursor} for O(1) cursor-scrubbing updates.
 */
export function computeSchematicOverlayBase(
  components: EditorComponent[],
  wires: EditorWire[],
  results: Record<string, number[]> | null,
  existingNetAnalysis?: NetAnalysisResult,
): SchematicOverlayBase {
  const netReadouts = new Map<string, NetReadout>();
  const componentReadouts = new Map<string, ComponentReadout>();
  const wirePowerW = new Map<number, number>();
  const netSeries = new Map<string, number[]>();
  const tempSeries = new Map<string, number[]>();
  const emptyLedger: EnergyLedger = {
    totalInputW: 0,
    totalOutputW: 0,
    totalLossW: 0,
    efficiencyPct: null,
    isTransientEfficiency: false,
    entries: [],
    maxAbsPowerW: 0,
    thermalChipCount: 0,
    thermalInjectedW: null,
  };

  if (!results || Object.keys(results).length === 0) {
    return { netReadouts, componentReadouts, wirePowerW, energyLedger: emptyLedger, netSeries, tempSeries };
  }

  const lowerMap = buildLowerKeyMap(results);
  const netAnalysis = existingNetAnalysis ?? analyzeElectricalNets(wires, components);

  for (const net of netAnalysis.nets) {
    const label = net.label?.trim();
    if (!label) continue;
    const clean = label.replace(/[^a-zA-Z0-9_]/g, '');
    const series = findSeriesCI(results, lowerMap, [
      `V(${label})`,
      `u_${label}`,
      `v_${label}`,
      `u_${clean}`,
      `v_${clean}`,
      label,
    ]);
    const stats = summarizeSeries(series);
    if (stats && series) {
      netSeries.set(label, series);
      netReadouts.set(label, {
        netLabel: label,
        meanV: stats.mean,
        rmsV: stats.rms,
        instantV: stats.instant,
      });
    }
  }

  const entries: EnergyLedgerEntry[] = [];
  let totalInputW = 0;
  let totalOutputW = 0;
  let totalLossW = 0;
  let maxAbsPowerW = 0;

  for (const comp of components) {
    // Multi-port synchronous, induction, DC, and universal motors: classify mechanical shaft output as 'load' and Cu+Fe losses as 'loss'.
    if (
      (comp.type === LkComponentType.MOTOR_PMSM ||
        comp.type === LkComponentType.MOTOR_SM_SALIENT ||
        comp.type === LkComponentType.MOTOR_SM_ROUND ||
        comp.type === LkComponentType.MOTOR_IM_CAGE ||
        comp.type === LkComponentType.MOTOR_IM ||
        comp.type === LkComponentType.MOTOR_IM_SAT ||
        comp.type === LkComponentType.MOTOR_DC ||
        comp.type === LkComponentType.MOTOR_DC_PERM) &&
      comp.family !== 'CONTROL'
    ) {
      const pMechStats = summarizeSeries(findSeriesCI(results, lowerMap, [`${comp.name}.P_mech`]));
      const pElecStats = summarizeSeries(findSeriesCI(results, lowerMap, [`${comp.name}.P_elec`]));
      const pCuStats = summarizeSeries(findSeriesCI(results, lowerMap, [`${comp.name}.P_cu`]));
      const pFeStats = summarizeSeries(findSeriesCI(results, lowerMap, [`${comp.name}.P_fe`]));
      const iStats = summarizeSeries(findSeriesCI(results, lowerMap, [`${comp.name}.ia`]));
      const pMech = pMechStats?.mean;
      const pElec = pElecStats?.mean;
      const pLoss = (pCuStats?.mean ?? 0) + (pFeStats?.mean ?? 0);

      if (pMech !== undefined || pElec !== undefined || iStats !== null) {
        componentReadouts.set(comp.name, {
          name: comp.name,
          currentRmsA: iStats?.rms,
          powerAvgW: pElec ?? pMech,
        });
      }
      if (pMech !== undefined) {
        const absOut = Math.abs(pMech);
        if (absOut > maxAbsPowerW) maxAbsPowerW = absOut;
        entries.push({ name: comp.name, powerW: pMech, kind: 'load' });
        totalOutputW += absOut;
      }
      if (pLoss > 0) {
        if (pLoss > maxAbsPowerW) maxAbsPowerW = pLoss;
        entries.push({ name: `${comp.name} (losses)`, powerW: pLoss, kind: 'loss' });
        totalLossW += pLoss;
      }
      continue;
    }

    // Average 3-phase inverter: conduction loss reported as 'loss' when power trace exists.
    if (comp.type === LkComponentType.INV_AVG && comp.family !== 'CONTROL') {
      const pStats = summarizeSeries(findSeriesCI(results, lowerMap, [`Ploss_${comp.name}`, `P(${comp.name})`]));
      if (pStats) {
        const absLoss = Math.abs(pStats.mean);
        if (absLoss > maxAbsPowerW) maxAbsPowerW = absLoss;
        componentReadouts.set(comp.name, { name: comp.name, powerAvgW: pStats.mean });
        entries.push({ name: comp.name, powerW: pStats.mean, kind: 'loss' });
        totalLossW += absLoss;
      }
      continue;
    }

    const clean = comp.name.replace(/[^a-zA-Z0-9]/g, '');
    const vSeries = findSeriesCI(results, lowerMap, [`V(${comp.name})`, `u_${comp.name}`, `v_${comp.name}`, `u_${clean}`]);
    const iSeries = findSeriesCI(results, lowerMap, [`I(${comp.name})`, `i_${comp.name}`, `i${clean}`]);
    const pSeries = findSeriesCI(results, lowerMap, [`Ploss_${comp.name}`, `P(${comp.name})`, `p_${comp.name}`]);
    const tSeries = findSeriesCI(results, lowerMap, [`Tj_${comp.name}`, `T(${comp.name})`, `Tj(${comp.name})`, `T_${comp.name}`]);

    const vStats = summarizeSeries(vSeries);
    const iStats = summarizeSeries(iSeries);
    const pStats = summarizeSeries(pSeries);
    const tStats = summarizeSeries(tSeries);

    if (tSeries && tStats) {
      tempSeries.set(comp.name, tSeries);
    }

    let powerAvgW: number | undefined;
    if (vSeries && iSeries) {
      const n = Math.min(vSeries.length, iSeries.length);
      let pSum = 0;
      let count = 0;
      for (let k = 0; k < n; k++) {
        const p = vSeries[k] * iSeries[k];
        if (Number.isFinite(p)) {
          pSum += p;
          count++;
        }
      }
      if (count > 0) powerAvgW = pSum / count;
    } else if (pStats) {
      powerAvgW = pStats.mean;
    } else if (comp.type === LkComponentType.RESISTOR) {
      const schemaDefaultR = Number(
        getComponentMeta(comp.type, comp.family, comp.name).parameters?.[0]?.defaultValue ?? 0,
      );
      const rVal = Number(
        comp.parameters?.param0 ?? comp.parameters?.R ?? comp.parameters?.r ?? schemaDefaultR,
      );
      if (Number.isFinite(rVal) && rVal > 0) {
        if (iStats) powerAvgW = iStats.rms * iStats.rms * rVal;
        else if (vStats) powerAvgW = (vStats.rms * vStats.rms) / rVal;
      }
    }

    if (iStats || powerAvgW !== undefined || tStats) {
      const pRated = Number(comp.parameters?.pRated ?? comp.parameters?.P_max ?? NaN);
      const overstress =
        powerAvgW !== undefined && Number.isFinite(pRated) && pRated > 0 && Math.abs(powerAvgW) > pRated;

      componentReadouts.set(comp.name, {
        name: comp.name,
        currentRmsA: iStats?.rms,
        powerAvgW,
        tempC: tStats?.instant,
        overstress,
      });
    }

    if (powerAvgW !== undefined && isCircuitPowerComponent(comp)) {
      const absP = Math.abs(powerAvgW);
      if (absP > maxAbsPowerW) maxAbsPowerW = absP;

      const isSource =
        comp.type === LkComponentType.VOLTAGE_SOURCE ||
        comp.type === LkComponentType.CURRENT_SOURCE;
      const isMagnetic =
        comp.type === LkComponentType.RELUCTANCE ||
        comp.type === LkComponentType.MMF ||
        comp.type === LkComponentType.NONLINEAR_RELUCTANCE;
      const isAuxiliary = comp.type === LkComponentType.OPAMP;
      const isReactive =
        comp.type === LkComponentType.INDUCTOR ||
        comp.type === LkComponentType.CAPACITOR ||
        comp.type === LkComponentType.COUPLED_INDUCTOR ||
        comp.type === LkComponentType.TRANSFORMER ||
        comp.type === LkComponentType.REL_INDUCTOR ||
        comp.type === LkComponentType.LISN;
      const lowerName = comp.name.toLowerCase();
      const isLoad =
        !isSource &&
        !isMagnetic &&
        !isAuxiliary &&
        !isReactive &&
        (lowerName.includes('load') || lowerName.includes('out') || lowerName.startsWith('r_l'));

      const kind: EnergyLedgerEntry['kind'] = isSource
        ? 'source'
        : isMagnetic
          ? 'magnetic'
          : isAuxiliary
            ? 'auxiliary'
            : isReactive
              ? 'reactive'
              : isLoad
                ? 'load'
                : 'loss';
      entries.push({ name: comp.name, powerW: powerAvgW, kind });
      if (kind === 'source') totalInputW += absP;
      else if (kind === 'load') totalOutputW += absP;
      else if (kind === 'loss') totalLossW += absP;
    }
  }

  // Precompute terminal keys per power component so wire power weights only reflect
  // components actually connected to that wire's electrical net.
  const compTerminalKeys = new Map<string, string[]>();
  for (const comp of components) {
    if (!isCircuitPowerComponent(comp)) continue;
    const cr = componentReadouts.get(comp.name);
    if (!cr || cr.powerAvgW === undefined) continue;
    const terms = terminalPositions(comp);
    const keys: string[] = [];
    for (const pt of [...terms.input, ...terms.output]) {
      keys.push(`${pt.x},${pt.y}`);
    }
    if (keys.length === 0) {
      keys.push(`${comp.position[0]},${comp.position[1]}`);
    }
    compTerminalKeys.set(comp.name, keys);
  }

  // Assign power weights to LK wires based on connected net components or net voltage
  for (const wire of wires) {
    if ((wire.type || 'LK').toUpperCase() === 'CONTROL') continue;
    const net = netAnalysis.wireIndexToNet.get(wire.index);
    if (!net) continue;
    let maxNetPower = 0;
    for (const [compName, keys] of compTerminalKeys) {
      const cr = componentReadouts.get(compName);
      if (!cr || cr.powerAvgW === undefined) continue;
      const touchesNet = keys.some((k) => net.pointKeys.has(k) || net.terminalKeys.has(k));
      if (touchesNet) {
        maxNetPower = Math.max(maxNetPower, Math.abs(cr.powerAvgW));
      }
    }
    if (maxNetPower === 0 && net.label) {
      const nr = netReadouts.get(net.label);
      if (nr && Math.abs(nr.rmsV) > 0.05) {
        maxNetPower = Math.min(1, Math.abs(nr.rmsV) * 0.05);
      }
    }
    if (maxNetPower > 0) {
      wirePowerW.set(wire.index, maxNetPower);
    }
  }

  const kindOrder: Record<EnergyLedgerEntry['kind'], number> = {
    source: 0,
    load: 1,
    loss: 2,
    reactive: 3,
    magnetic: 4,
    auxiliary: 5,
  };
  entries.sort((a, b) => {
    const orderDiff = kindOrder[a.kind] - kindOrder[b.kind];
    return orderDiff !== 0 ? orderDiff : Math.abs(b.powerW) - Math.abs(a.powerW);
  });

  const rawEff = totalInputW > 0 && totalOutputW > 0 ? (totalOutputW / totalInputW) * 100 : null;
  const efficiencyPct = rawEff !== null && Number.isFinite(rawEff) ? rawEff : null;
  const isTransientEfficiency = efficiencyPct !== null && efficiencyPct > 100;

  let thermalChipCount = 0;
  let thermalInjectedSum = 0;
  let hasThermalPowerSample = false;
  for (const comp of components) {
    if (comp.family !== 'THERM' || comp.type !== LkComponentType.THERMAL_PV_CHIP) continue;
    thermalChipCount++;
    const directHeat = findSeriesCI(results, lowerMap, [`I(${comp.name})`]);
    if (directHeat && directHeat.length > 0) {
      const mean = directHeat.reduce((s, v) => s + v, 0) / directHeat.length;
      if (Number.isFinite(mean)) {
        thermalInjectedSum += Math.abs(mean);
        hasThermalPowerSample = true;
        continue;
      }
    }
    const targetParam =
      typeof comp.parameters?.coupledComponent === 'string'
        ? comp.parameters.coupledComponent.replace(/^\//, '').trim()
        : '';
    if (targetParam) {
      const lossSeries = findSeriesCI(results, lowerMap, [
        `Ploss_${targetParam}`,
        `P_loss_${targetParam}`,
      ]);
      if (lossSeries && lossSeries.length > 0) {
        const mean = lossSeries.reduce((s, v) => s + v, 0) / lossSeries.length;
        if (Number.isFinite(mean)) {
          thermalInjectedSum += Math.abs(mean);
          hasThermalPowerSample = true;
        }
      }
    }
  }
  const thermalInjectedW =
    thermalChipCount > 0 && hasThermalPowerSample ? thermalInjectedSum : null;

  return {
    netReadouts,
    componentReadouts,
    wirePowerW,
    energyLedger: {
      totalInputW,
      totalOutputW,
      totalLossW,
      efficiencyPct,
      isTransientEfficiency,
      entries,
      maxAbsPowerW,
      thermalChipCount,
      thermalInjectedW,
    },
    netSeries,
    tempSeries,
  };
}

/** Updates only cursor-dependent instantaneous values (`instantV`, `tempC`) from precomputed base stats. */
export function applySchematicOverlayCursor(
  base: SchematicOverlayBase,
  cursorIndex?: number | null,
): SchematicOverlayData {
  if (cursorIndex === undefined || cursorIndex === null) {
    return base;
  }
  const netReadouts = new Map<string, NetReadout>();
  for (const [label, nr] of base.netReadouts) {
    const arr = base.netSeries.get(label);
    netReadouts.set(label, {
      ...nr,
      instantV: sampleAtCursor(arr, nr.meanV, cursorIndex),
    });
  }
  const componentReadouts = new Map<string, ComponentReadout>();
  for (const [name, cr] of base.componentReadouts) {
    const arr = base.tempSeries.get(name);
    componentReadouts.set(name, {
      ...cr,
      tempC: arr ? sampleAtCursor(arr, cr.tempC ?? 0, cursorIndex) : cr.tempC,
    });
  }
  return {
    netReadouts,
    componentReadouts,
    wirePowerW: base.wirePowerW,
    energyLedger: base.energyLedger,
  };
}

/** Computes complete post-simulation schematic readout and energy ledger data in one call. */
export function computeSchematicOverlay(
  components: EditorComponent[],
  wires: EditorWire[],
  results: Record<string, number[]> | null,
  cursorIndex?: number | null,
  existingNetAnalysis?: NetAnalysisResult,
): SchematicOverlayData {
  const base = computeSchematicOverlayBase(components, wires, results, existingNetAnalysis);
  return applySchematicOverlayCursor(base, cursorIndex);
}
