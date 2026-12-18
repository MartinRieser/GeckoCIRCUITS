/**
 * Smart probe suggestions for empty oscilloscopes based on schematic topology
 * and recorded simulation signals.
 */
import type { EditorComponent, EditorWire } from '../model/types';
import { LkComponentType, SENTINEL_UNSET } from '../model/constants';
import { isCircuitPowerComponent } from '../model/componentSchema';
import { isGroundSignal } from './chartData';

const SUGGESTED_CURRENT_TYPES = new Set<number>([
  LkComponentType.INDUCTOR,
  LkComponentType.CAPACITOR,
  LkComponentType.RESISTOR,
  LkComponentType.DIODE,
  LkComponentType.MOSFET,
  LkComponentType.IGBT,
  LkComponentType.IDEAL_SWITCH,
  LkComponentType.THYRISTOR,
  LkComponentType.VOLTAGE_SOURCE,
  LkComponentType.CURRENT_SOURCE,
  LkComponentType.COUPLED_INDUCTOR,
]);

/**
 * Suggests up to `maxSuggestions` prioritized probe signals for an empty scope.
 * When `results` is present, only signals recorded in `results` are returned.
 */
export function suggestKeySignals(
  components: EditorComponent[],
  wires: EditorWire[],
  results: Record<string, number[]> | null,
  maxSuggestions = 4,
): string[] {
  const candidates: { name: string; score: number }[] = [];
  const seen = new Set<string>();
  const recordedKeys = results ? new Set(Object.keys(results)) : null;

  const addCandidate = (name: string, score: number) => {
    const clean = name.trim();
    const inner = clean.replace(/^[VI]\((.+)\)$/i, '$1');
    if (!clean || clean === SENTINEL_UNSET || isGroundSignal(clean) || isGroundSignal(inner) || seen.has(clean)) {
      return;
    }
    if (recordedKeys && !recordedKeys.has(clean)) return;
    seen.add(clean);
    candidates.push({ name: clean, score });
  };

  if (results) {
    for (const key of Object.keys(results)) {
      if (key === 'time') continue;
      const lower = key.toLowerCase();
      let score = 10;
      if (lower.includes('out')) score += 50;
      if (lower.startsWith('v(') || lower.startsWith('u_')) score += 25;
      if (lower.startsWith('i(') || lower.startsWith('i_')) score += 20;
      if (lower.includes('gate') || lower.includes('pwm')) score += 15;
      addCandidate(key, score);
    }
  }

  for (const w of wires) {
    const lbl = w.label?.trim();
    if (!lbl || lbl === SENTINEL_UNSET) continue;
    const isCtrl = (w.type || 'LK').toUpperCase() === 'CONTROL';
    const sig = isCtrl || /^[VI]\(/i.test(lbl) ? lbl : `V(${lbl})`;
    const lower = lbl.toLowerCase();
    let score = 15;
    if (lower.includes('out')) score += 45;
    if (lower.includes('in')) score += 20;
    addCandidate(sig, score);
  }

  for (const comp of components) {
    if (!isCircuitPowerComponent(comp) || !SUGGESTED_CURRENT_TYPES.has(comp.type)) continue;
    const lower = comp.name.toLowerCase();
    if (comp.type === LkComponentType.INDUCTOR || lower.includes('load')) {
      addCandidate(`I(${comp.name})`, 30);
    }
  }

  candidates.sort((a, b) => b.score - a.score);
  return candidates.slice(0, maxSuggestions).map((c) => c.name);
}
