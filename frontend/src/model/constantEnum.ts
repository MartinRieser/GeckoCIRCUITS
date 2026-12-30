/**
 * Enum value definitions and pure helpers for Constant control blocks
 * (`CTRL_CONSTANT` / type 1005 and legacy `CONTROL` / type 3).
 *
 * Persisted as JSON under `<namedParams>` key `enumOptions` so any Constant
 * block can present named enum options (dropdown, schematic badge, context menu,
 * and simulation configuration selectors) while outputting a standard numeric
 * value to the simulation engine.
 */
import type { EditorComponent } from './types';
import { ControlComponentType } from './constants';

export const ENUM_OPTIONS_PARAM_KEY = 'enumOptions';
export const DEFAULT_CONSTANT_VALUE = 1;

const ENUM_VALUE_TOLERANCE = 1e-9;

export interface ConstantEnumOption {
  value: number;
  label: string;
  hint?: string;
}

/**
 * Returns true for modern `CTRL_CONSTANT` (1005) and legacy CONTROL-family
 * Constant blocks (type 3). Never matches `LK_C` capacitors (family `LK`, type 3).
 */
export function isConstantBlock(
  component: { family?: string; type?: number } | null | undefined,
): boolean {
  if (!component || component.family?.toUpperCase() !== 'CONTROL') {
    return false;
  }
  return (
    component.type === ControlComponentType.CONSTANT ||
    component.type === ControlComponentType.LEGACY_CONSTANT
  );
}

/**
 * Parses `component.parameters.enumOptions` JSON safely.
 * Keeps entries with finite numeric `value` and non-empty trimmed `label`,
 * optional trimmed non-empty `hint`, deduplicating by numeric `value`.
 */
export function parseConstantEnumOptions(
  component: { parameters?: Record<string, unknown> } | null | undefined,
): ConstantEnumOption[] {
  const raw = component?.parameters?.[ENUM_OPTIONS_PARAM_KEY];
  if (typeof raw !== 'string' || !raw.trim()) {
    return [];
  }
  try {
    const parsed = JSON.parse(raw) as unknown;
    if (!Array.isArray(parsed)) {
      return [];
    }
    const result: ConstantEnumOption[] = [];
    for (const item of parsed) {
      if (!item || typeof item !== 'object') continue;
      const rec = item as Record<string, unknown>;
      const numVal = rec.value;
      const label = typeof rec.label === 'string' ? rec.label.trim() : '';
      if (typeof numVal !== 'number' || !Number.isFinite(numVal) || !label) continue;
      if (result.some((existing) => Math.abs(existing.value - numVal) < ENUM_VALUE_TOLERANCE)) {
        continue;
      }
      const hint = typeof rec.hint === 'string' ? rec.hint.trim() : '';
      result.push(hint ? { value: numVal, label, hint } : { value: numVal, label });
    }
    return result;
  } catch {
    return [];
  }
}

/**
 * Serializes enum options into canonical JSON, or `''` when empty.
 */
export function serializeConstantEnumOptions(options: ConstantEnumOption[]): string {
  const cleaned: ConstantEnumOption[] = [];
  for (const item of options) {
    const numVal = Number(item.value);
    const label = item.label.trim();
    if (!Number.isFinite(numVal) || !label) continue;
    if (cleaned.some((existing) => Math.abs(existing.value - numVal) < ENUM_VALUE_TOLERANCE)) {
      continue;
    }
    const hint = item.hint?.trim() ?? '';
    cleaned.push(hint ? { value: numVal, label, hint } : { value: numVal, label });
  }
  return cleaned.length === 0 ? '' : JSON.stringify(cleaned);
}

/**
 * Resolves the currently active enum option matching `param0` (within 1e-9).
 */
export function resolveActiveConstantEnumOption(
  component: { parameters?: Record<string, unknown> } | null | undefined,
  options?: ConstantEnumOption[],
): ConstantEnumOption | null {
  const opts = options ?? parseConstantEnumOptions(component);
  if (opts.length === 0) {
    return null;
  }
  const current = Number(component?.parameters?.param0 ?? DEFAULT_CONSTANT_VALUE);
  if (!Number.isFinite(current)) {
    return null;
  }
  return opts.find((opt) => Math.abs(opt.value - current) < ENUM_VALUE_TOLERANCE) ?? null;
}

/**
 * Returns all Constant control blocks in the circuit that have enum options configured.
 */
export function findEnumConstantBlocks(components: EditorComponent[]): EditorComponent[] {
  return components.filter(
    (c) => isConstantBlock(c) && parseConstantEnumOptions(c).length > 0,
  );
}

/**
 * Returns the smallest non-negative integer value not already used by `options`.
 */
export function nextAvailableEnumValue(options: ConstantEnumOption[]): number {
  let candidate = 0;
  while (options.some((opt) => Math.abs(opt.value - candidate) < ENUM_VALUE_TOLERANCE)) {
    candidate++;
  }
  return candidate;
}
