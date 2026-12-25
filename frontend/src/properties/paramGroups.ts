/**
 * Groups component ParameterDefs into scannable collapsible sections when a
 * component exposes more than 3 parameters.
 */
import type { ParameterDef } from '../model/componentSchema';

/** Logical parameter section produced by {@link groupComponentParameters}. */
export interface ParameterGroup {
  /** Stable bucket identifier (`all`, `electrical`, `switching`, `thermal`, `control`, or `general`). */
  id: string;
  /** Human-readable section heading shown in the Properties Panel. */
  label: string;
  /** Parameter definitions belonging to this section, in schema order. */
  parameters: ParameterDef[];
}

const GROUP_ORDER: { id: string; label: string }[] = [
  { id: 'electrical', label: 'Electrical' },
  { id: 'switching', label: 'Switching & Timing' },
  { id: 'thermal', label: 'Thermal & Losses' },
  { id: 'magnetic', label: 'Magnetic & Saturation' },
  { id: 'mechanical', label: 'Mechanical, Load & Rotor Lock' },
  { id: 'control', label: 'Control & Limits' },
  { id: 'general', label: 'General' },
];

function classifyParameter(def: ParameterDef): string {
  const key = def.key.toLowerCase();
  // Strip Greek symbols like β before ASCII word-boundary matching so βR doesn't match \br\b
  const label = def.label.toLowerCase().replace(/β/g, 'beta');
  const text = `${key} ${label}`;

  if (/\b(rth|cth|temp|temperature|tj|ta|loss|losses|heatsink|junction|ambient|core loss|rc|alpha_cu|alpha_pm|t_ref|t_stator|t_rotor|α_cu|α_pm)\b/.test(text)) {
    return 'thermal';
  }
  if (/\b(inertia|friction|coulomb|pole|torque|load|lock|cogging|holding|t_hold|t_lock|k1|k2|rotor lock)\b/.test(text)) {
    return 'mechanical';
  }
  if (/\b(reluctance|permeance|flux|saturation|phi_sat|rm0|mmf|turns|curve|permeability|mu_r|magnetic|knee|cross-coupling|bemf|back-emf|harmonic|h5|h7)\b/.test(text)) {
    return 'magnetic';
  }
  if (/\b(freq|frequency|duty|phase|delay|rise|fall|period|width|ton|toff|dead|ts|t_s|omega|shift|pwm|trigger|reload|sample)\b/.test(text)) {
    return 'switching';
  }
  if (/\b(voffset|ioffset|dc offset)\b/.test(text)) {
    return 'electrical';
  }
  if (/\b(k[pid]?|ti|tn|speed|gain|limit|limits|thresh|threshold|hyst|hysteresis|min|max|clamp)\b/.test(text)) {
    return 'control';
  }
  if (/\b(r|l|c|ron|roff|uf|vf|turns|ratio|esr|esl|resistance|inductance|capacitance|voltage|current|amplitude|source|winding)\b/.test(text)) {
    return 'electrical';
  }
  return 'general';
}

/**
 * Groups parameter definitions into collapsible semantic sections when a
 * component exposes more than 3 parameters, or returns a single flat group otherwise.
 */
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
