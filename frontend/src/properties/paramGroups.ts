/**
 * Groups component ParameterDefs into scannable collapsible sections when a
 * component exposes more than 3 parameters.
 */
import type { ParameterDef } from '../model/componentSchema';

export interface ParameterGroup {
  id: string;
  label: string;
  parameters: ParameterDef[];
}

const GROUP_ORDER: { id: string; label: string }[] = [
  { id: 'electrical', label: 'Electrical' },
  { id: 'switching', label: 'Switching & Timing' },
  { id: 'thermal', label: 'Thermal & Losses' },
  { id: 'control', label: 'Control & Limits' },
  { id: 'general', label: 'General' },
];

function classifyParameter(def: ParameterDef): string {
  const key = def.key.toLowerCase();
  const label = def.label.toLowerCase();
  const text = `${key} ${label}`;

  if (/\b(rth|cth|temp|temperature|tj|ta|loss|losses|heatsink|junction|ambient)\b/.test(text)) {
    return 'thermal';
  }
  if (/\b(freq|frequency|duty|phase|delay|rise|fall|period|width|ton|toff|dead|ts|t_s|omega|shift)\b/.test(text)) {
    return 'switching';
  }
  if (/\b(k[pid]?|gain|limit|limits|thresh|threshold|hyst|hysteresis|offset|min|max|clamp)\b/.test(text)) {
    return 'control';
  }
  if (/\b(r|l|c|ron|roff|uf|vf|turns|ratio|esr|esl|resistance|inductance|capacitance|voltage|current|amplitude|source)\b/.test(text)) {
    return 'electrical';
  }
  return 'general';
}

export function groupComponentParameters(defs: ParameterDef[]): ParameterGroup[] {
  if (defs.length <= 3) {
    return defs.length > 0 ? [{ id: 'all', label: 'Parameters', parameters: defs }] : [];
  }

  const buckets = new Map<string, ParameterDef[]>();
  for (const g of GROUP_ORDER) {
    buckets.set(g.id, []);
  }
  for (const def of defs) {
    const bucketId = classifyParameter(def);
    buckets.get(bucketId)?.push(def);
  }

  const result: ParameterGroup[] = [];
  for (const g of GROUP_ORDER) {
    const list = buckets.get(g.id);
    if (list && list.length > 0) {
      result.push({ id: g.id, label: g.label, parameters: list });
    }
  }
  return result;
}
