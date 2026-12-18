/**
 * Post-simulation schematic readout & power-flow ("Energy View") computation.
 * Computes per-net voltages, per-component currents/power/temperatures, wire
 * power flow weights, and a circuit-wide input/output/loss energy ledger.
 */
import type { EditorComponent, EditorWire } from '../model/types';
import { LkComponentType } from '../model/constants';
import { isCircuitPowerComponent } from '../model/componentSchema';
import { analyzeElectricalNets } from './netHighlight';

export interface NetReadout {
  netLabel: string;
  meanV: number;
  rmsV: number;
  instantV: number;
}

export interface ComponentReadout {
  name: string;
  currentRmsA?: number;
  voltageRmsV?: number;
  powerAvgW?: number;
  tempC?: number;
  overstress?: boolean;
}

export interface EnergyLedgerEntry {
  name: string;
  powerW: number;
  kind: 'source' | 'load' | 'loss';
}

export interface EnergyLedger {
  totalInputW: number;
  totalOutputW: number;
  totalLossW: number;
  efficiencyPct: number | null;
  entries: EnergyLedgerEntry[];
  maxAbsPowerW: number;
}

export interface SchematicOverlayData {
  netReadouts: Map<string, NetReadout>;
  componentReadouts: Map<string, ComponentReadout>;
  wirePowerW: Map<number, number>;
  energyLedger: EnergyLedger;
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

function findSeriesCI(
  results: Record<string, number[]>,
  candidates: string[],
): number[] | undefined {
  for (const cand of candidates) {
    if (results[cand] && results[cand].length > 0) return results[cand];
  }
  const lowerMap = new Map<string, string>();
  for (const k of Object.keys(results)) {
    lowerMap.set(k.toLowerCase(), k);
  }
  for (const cand of candidates) {
    const match = lowerMap.get(cand.toLowerCase());
    if (match && results[match]?.length > 0) return results[match];
  }
  return undefined;
}

export function computeSchematicOverlay(
  components: EditorComponent[],
  wires: EditorWire[],
  results: Record<string, number[]> | null,
  cursorIndex?: number | null,
): SchematicOverlayData {
  const netReadouts = new Map<string, NetReadout>();
  const componentReadouts = new Map<string, ComponentReadout>();
  const wirePowerW = new Map<number, number>();
  const emptyLedger: EnergyLedger = {
    totalInputW: 0,
    totalOutputW: 0,
    totalLossW: 0,
    efficiencyPct: null,
    entries: [],
    maxAbsPowerW: 0,
  };

  if (!results || Object.keys(results).length === 0) {
    return { netReadouts, componentReadouts, wirePowerW, energyLedger: emptyLedger };
  }

  const netAnalysis = analyzeElectricalNets(wires, components);
  for (const net of netAnalysis.nets) {
    const label = net.label?.trim();
    if (!label) continue;
    const clean = label.replace(/[^a-zA-Z0-9_]/g, '');
    const series = findSeriesCI(results, [`V(${label})`, `u_${label}`, `v_${label}`, `u_${clean}`, `v_${clean}`, label]);
    const stats = summarizeSeries(series, cursorIndex);
    if (stats) {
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
    const clean = comp.name.replace(/[^a-zA-Z0-9]/g, '');
    const vSeries = findSeriesCI(results, [`V(${comp.name})`, `u_${comp.name}`, `v_${comp.name}`, `u_${clean}`]);
    const iSeries = findSeriesCI(results, [`I(${comp.name})`, `i_${comp.name}`, `i${clean}`]);
    const pSeries = findSeriesCI(results, [`P(${comp.name})`, `p_${comp.name}`]);
    const tSeries = findSeriesCI(results, [`T(${comp.name})`, `Tj(${comp.name})`, `T_${comp.name}`]);

    const vStats = summarizeSeries(vSeries, cursorIndex);
    const iStats = summarizeSeries(iSeries, cursorIndex);
    const pStats = summarizeSeries(pSeries, cursorIndex);
    const tStats = summarizeSeries(tSeries, cursorIndex);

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
      const rVal = Number(comp.parameters?.param0 ?? comp.parameters?.R ?? comp.parameters?.r ?? 0);
      if (Number.isFinite(rVal) && rVal > 0) {
        if (iStats) powerAvgW = iStats.rms * iStats.rms * rVal;
        else if (vStats) powerAvgW = (vStats.rms * vStats.rms) / rVal;
      }
    }

    if (vStats || iStats || powerAvgW !== undefined || tStats) {
      const pRated = Number(comp.parameters?.pRated ?? comp.parameters?.P_max ?? NaN);
      const overstress =
        powerAvgW !== undefined && Number.isFinite(pRated) && pRated > 0 && Math.abs(powerAvgW) > pRated;

      componentReadouts.set(comp.name, {
        name: comp.name,
        currentRmsA: iStats?.rms,
        voltageRmsV: vStats?.rms,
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
      const lowerName = comp.name.toLowerCase();
      const isLoad =
        !isSource &&
        (lowerName.includes('load') || lowerName.includes('out') || lowerName.startsWith('r_l'));

      const kind: EnergyLedgerEntry['kind'] = isSource ? 'source' : isLoad ? 'load' : 'loss';
      entries.push({ name: comp.name, powerW: powerAvgW, kind });
      if (kind === 'source') totalInputW += absP;
      else if (kind === 'load') totalOutputW += absP;
      else totalLossW += absP;
    }
  }

  // Assign power weights to LK wires based on connected net components or net voltage
  for (const wire of wires) {
    if ((wire.type || 'LK').toUpperCase() === 'CONTROL') continue;
    const net = netAnalysis.wireIndexToNet.get(wire.index);
    if (!net) continue;
    let maxNetPower = 0;
    for (const comp of components) {
      if (!isCircuitPowerComponent(comp)) continue;
      const cr = componentReadouts.get(comp.name);
      if (!cr || cr.powerAvgW === undefined) continue;
      // Check if any terminal cell touches this net
      const px = `${comp.position[0]},${comp.position[1]}`;
      if (net.pointKeys.has(px) || net.terminalKeys.size > 0) {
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

  const efficiencyPct =
    totalInputW > 0 && totalOutputW > 0
      ? Math.min(100, (totalOutputW / totalInputW) * 100)
      : null;

  return {
    netReadouts,
    componentReadouts,
    wirePowerW,
    energyLedger: {
      totalInputW,
      totalOutputW,
      totalLossW,
      efficiencyPct,
      entries,
      maxAbsPowerW,
    },
  };
}
