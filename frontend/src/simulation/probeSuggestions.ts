/**
 * Smart probe suggestions for empty oscilloscopes based on schematic topology
 * and recorded simulation signals.
 */
import type { EditorComponent, EditorWire } from '../model/types';
import { isGroundSignal } from './chartData';

export function suggestKeySignals(
  components: EditorComponent[],
  wires: EditorWire[],
  results: Record<string, number[]> | null,
  maxSuggestions = 4,
): string[] {
  const candidates: { name: string; score: number }[] = [];
  const seen = new Set<string>();

  const addCandidate = (name: string, score: number) => {
    const clean = name.trim();
    const inner = clean.replace(/^[VI]\((.+)\)$/i, '$1');
    if (!clean || isGroundSignal(clean) || isGroundSignal(inner) || seen.has(clean)) return;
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
    if (!lbl) continue;
    const lower = lbl.toLowerCase();
    const sig = (w.type || 'LK').toUpperCase() === 'CONTROL' ? lbl : `V(${lbl})`;
    let score = 15;
    if (lower.includes('out')) score += 45;
    if (lower.includes('in')) score += 20;
    addCandidate(sig, score);
  }

  for (const comp of components) {
    const lower = comp.name.toLowerCase();
    if (lower.startsWith('l') || lower.includes('load')) {
      addCandidate(`I(${comp.name})`, 30);
    }
  }

  candidates.sort((a, b) => b.score - a.score);
  return candidates.slice(0, maxSuggestions).map((c) => c.name);
}
