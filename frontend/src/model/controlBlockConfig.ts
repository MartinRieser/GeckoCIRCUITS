/**
 * Shared structured configuration for Script (`CTRL_SCRIPT` / 1016,
 * `C_JAVA_FUNCTION` / 61) and NativeC (`C_NATIVE_C_FUNCTION` / 88) blocks.
 *
 * Mirrors `gecko.core.control.calculators.ControlBlockConfig` on the backend
 * and is persisted as Base64-encoded JSON under `<namedParams>` key `blockConfig`.
 */
import type { EditorComponent } from './types';
import { ControlComponentType } from './constants';

export const BLOCK_CONFIG_PARAM_KEY = 'blockConfig';

/**
 * Returns true if the component is a programmable code block
 * (Script, Native C, or legacy Java Function).
 */
export function isCodeBlockComponent(
  component: { family?: string; type?: number } | null | undefined,
): boolean {
  if (!component || (component.family && component.family !== 'CONTROL')) return false;
  return (
    component.type === ControlComponentType.SCRIPT ||
    component.type === ControlComponentType.NATIVE_C ||
    component.type === ControlComponentType.LEGACY_JAVA_FUNCTION
  );
}

export type TriggerMode =
  | 'EVERY_STEP'
  | 'FIXED_FREQ'
  | 'PIN_EDGE'
  | 'SIGNAL_EDGE'
  | 'PWM_EVENT'
  | 'TASK_DIVIDER';

export type EdgeMode = 'RISING' | 'FALLING' | 'BOTH';
export type PwmEventMode = 'VALLEY' | 'PEAK' | 'VALLEY_PEAK' | 'CUSTOM_PHASE';
export type HeaderLanguage = 'c' | 'cpp';
export type HeaderScalarType = 'float' | 'double';

export interface PinConfig {
  /** Optional local alias overriding the schematic wire net label for internal code/structs. */
  alias: string;
  /** Output pins only: bypass per-task shadow-register pipeline delay when true. */
  immediate: boolean;
}

export interface TaskConfig {
  name: string;
  triggerMode: TriggerMode;
  freqHz: number;
  phaseOffsetSec: number;
  triggerPin: number;
  triggerSignal: string;
  edgeMode: EdgeMode;
  threshold: number;
  pwmBlock: string;
  pwmEvent: PwmEventMode;
  pwmPhase: number;
  divider: number;
  parentTask: string;
  pipelineDelay: number;
  code: string;
}

export interface ControlBlockConfig {
  inputPins: PinConfig[];
  outputPins: PinConfig[];
  tasks: TaskConfig[];
  /** Integer grid half-width (`0` = legacy `2`; `2`, `3`, `4` when auto-widened). */
  boxHalfWidth: number;
  /** Relative path for NativeC `<block>_gecko.h` (default `<block>_gecko.h` next to `.ipes`). */
  headerPath: string;
  /** Auto-save generated header next to the circuit on save in desktop mode. */
  headerAutoSync: boolean;
  /** Generated header/bridge target language (`'c'` default, or `'cpp'`). */
  headerLanguage: HeaderLanguage;
  /** Core scalar precision for generated structs/callbacks (`'float'` default, or `'double'`). */
  headerScalarType: HeaderScalarType;
}

export function emptyControlBlockConfig(): ControlBlockConfig {
  return {
    inputPins: [],
    outputPins: [],
    tasks: [],
    boxHalfWidth: 0,
    headerPath: '',
    headerAutoSync: false,
    headerLanguage: 'c',
    headerScalarType: 'float',
  };
}

export function createDefaultTask(name = 'step', code = ''): TaskConfig {
  return {
    name: sanitizeIdentifierLower(name, 'step'),
    triggerMode: 'EVERY_STEP',
    freqHz: 10000,
    phaseOffsetSec: 0,
    triggerPin: 0,
    triggerSignal: '',
    edgeMode: 'RISING',
    threshold: 0.5,
    pwmBlock: '',
    pwmEvent: 'VALLEY',
    pwmPhase: 0,
    divider: 1,
    parentTask: '',
    pipelineDelay: 0,
    code,
  };
}

/** Sanitizes an arbitrary label to a valid lowercase C/script identifier. */
export function sanitizeIdentifierLower(raw: string | undefined | null, fallback: string): string {
  let cleaned = (raw ?? '')
    .trim()
    .replace(/[^A-Za-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .toLowerCase();
  if (!cleaned) {
    cleaned = fallback;
  }
  if (/^[0-9]/.test(cleaned)) {
    cleaned = `p_${cleaned}`;
  }
  return cleaned;
}

/** Parses `component.parameters.blockConfig` JSON safely. */
export function parseControlBlockConfig(
  component: { parameters?: Record<string, unknown> } | null | undefined,
): ControlBlockConfig {
  const raw = component?.parameters?.[BLOCK_CONFIG_PARAM_KEY];
  if (typeof raw !== 'string' || !raw.trim()) {
    return emptyControlBlockConfig();
  }
  try {
    const parsed = JSON.parse(raw) as Partial<ControlBlockConfig>;
    const inputPins: PinConfig[] = Array.isArray(parsed.inputPins)
      ? parsed.inputPins.map((p) => ({
          alias: typeof p?.alias === 'string' ? p.alias : '',
          immediate: Boolean(p?.immediate),
        }))
      : [];
    const outputPins: PinConfig[] = Array.isArray(parsed.outputPins)
      ? parsed.outputPins.map((p) => ({
          alias: typeof p?.alias === 'string' ? p.alias : '',
          immediate: Boolean(p?.immediate),
        }))
      : [];
    const tasks: TaskConfig[] = Array.isArray(parsed.tasks)
      ? parsed.tasks.map((t, i) => ({
          name: sanitizeIdentifierLower(t?.name, `task_${i}`),
          triggerMode: normalizeTriggerMode(t?.triggerMode),
          freqHz: Number.isFinite(Number(t?.freqHz)) ? Math.max(0, Number(t?.freqHz)) : 0,
          phaseOffsetSec: Number.isFinite(Number(t?.phaseOffsetSec))
            ? Math.max(0, Number(t?.phaseOffsetSec))
            : 0,
          triggerPin: Math.max(0, Math.round(Number(t?.triggerPin) || 0)),
          triggerSignal: typeof t?.triggerSignal === 'string' ? t.triggerSignal : '',
          edgeMode: normalizeEdgeMode(t?.edgeMode),
          threshold: Number.isFinite(Number(t?.threshold)) ? Number(t?.threshold) : 0.5,
          pwmBlock: typeof t?.pwmBlock === 'string' ? t.pwmBlock : '',
          pwmEvent: normalizePwmEvent(t?.pwmEvent),
          pwmPhase: Number.isFinite(Number(t?.pwmPhase))
            ? Math.max(0, Math.min(1, Number(t?.pwmPhase)))
            : 0,
          divider: Math.max(1, Math.round(Number(t?.divider) || 1)),
          parentTask: typeof t?.parentTask === 'string' ? sanitizeIdentifierLower(t.parentTask, '') : '',
          pipelineDelay: Math.max(0, Math.min(64, Math.round(Number(t?.pipelineDelay) || 0))),
          code: typeof t?.code === 'string' ? t.code : '',
        }))
      : [];
    const rawW = Math.round(Number(parsed.boxHalfWidth) || 0);
    return {
      inputPins,
      outputPins,
      tasks,
      boxHalfWidth: rawW >= 2 ? Math.min(6, rawW) : 0,
      headerPath: typeof parsed.headerPath === 'string' ? parsed.headerPath : '',
      headerAutoSync: Boolean(parsed.headerAutoSync),
      headerLanguage: normalizeHeaderLanguage(parsed.headerLanguage),
      headerScalarType: normalizeHeaderScalarType(parsed.headerScalarType),
    };
  } catch {
    return emptyControlBlockConfig();
  }
}

export function serializeControlBlockConfig(cfg: ControlBlockConfig): string {
  return JSON.stringify(cfg);
}

function normalizeTriggerMode(m: unknown): TriggerMode {
  const s = String(m ?? '').toUpperCase();
  switch (s) {
    case 'FIXED_FREQ':
    case 'PIN_EDGE':
    case 'SIGNAL_EDGE':
    case 'PWM_EVENT':
    case 'TASK_DIVIDER':
      return s;
    default:
      return 'EVERY_STEP';
  }
}

function normalizeEdgeMode(m: unknown): EdgeMode {
  const s = String(m ?? '').toUpperCase();
  return s === 'FALLING' || s === 'BOTH' ? s : 'RISING';
}

function normalizePwmEvent(m: unknown): PwmEventMode {
  const s = String(m ?? '').toUpperCase();
  return s === 'PEAK' || s === 'VALLEY_PEAK' || s === 'CUSTOM_PHASE' ? s : 'VALLEY';
}

function normalizeHeaderLanguage(l: unknown): HeaderLanguage {
  return String(l ?? '').trim().toLowerCase() === 'cpp' ? 'cpp' : 'c';
}

function normalizeHeaderScalarType(t: unknown): HeaderScalarType {
  return String(t ?? '').trim().toLowerCase() === 'double' ? 'double' : 'float';
}

/**
 * Updates a configured `headerPath`'s file extension to match the target language
 * (`.h` for C99, `.hpp` for C++20), leaving blank or unrelated extensions intact.
 */
export function syncHeaderPathExtension(headerPath: string, language: HeaderLanguage): string {
  if (!headerPath.trim()) {
    return headerPath;
  }
  const trailing = headerPath.match(/^([\s\S]*?)(\s*)$/);
  const body = trailing ? trailing[1] : headerPath;
  const suffix = trailing ? trailing[2] : '';
  if (language === 'cpp' && /\.h$/i.test(body)) {
    return `${body.replace(/\.h$/i, '.hpp')}${suffix}`;
  }
  if (language === 'c' && /\.(hpp|hh|hxx)$/i.test(body)) {
    return `${body.replace(/\.(hpp|hh|hxx)$/i, '.h')}${suffix}`;
  }
  return headerPath;
}

/**
 * Resolves unique sanitized port names for inputs or outputs.
 * Per-pin local `alias` overrides the schematic wire net label.
 */
export function resolvePortNames(
  netLabels: string[] | undefined,
  pinConfigs: PinConfig[],
  count: number,
  fallbackPrefix: 'in' | 'out',
): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (let i = 0; i < count; i++) {
    const alias = pinConfigs[i]?.alias?.trim() ?? '';
    const net = cleanNetLabel(netLabels?.[i]);
    const base = sanitizeIdentifierLower(alias || net, `${fallbackPrefix}${i}`);
    let candidate = base;
    let suffix = i;
    while (seen.has(candidate)) {
      candidate = `${base}_${suffix++}`;
    }
    seen.add(candidate);
    out.push(candidate);
  }
  return out;
}

/** Short display label shown inside the schematic box for one pin. */
export function resolveDisplayPinLabel(
  netLabels: string[] | undefined,
  pinConfigs: PinConfig[],
  index: number,
  fallbackPrefix: 'in' | 'out' | 'x' | 'y',
): string {
  const alias = pinConfigs[index]?.alias?.trim() ?? '';
  const net = cleanNetLabel(netLabels?.[index]);
  return alias || net || `${fallbackPrefix}${index}`;
}

export function cleanNetLabel(raw: string | undefined): string {
  if (!raw) return '';
  let s = raw.trim();
  while (s.startsWith('/')) s = s.slice(1).trim();
  if (!s || s.toUpperCase() === 'NIX_NIX_NIX') return '';
  return s;
}

/** Resolved integer grid half-width (`2` for legacy blocks, or `blockConfig.boxHalfWidth`). */
export function getCodeBlockHalfWidth(
  component: { parameters?: Record<string, unknown> } | null | undefined,
): number {
  const cfg = parseControlBlockConfig(component);
  return cfg.boxHalfWidth >= 2 ? cfg.boxHalfWidth : 2;
}

/** Computes an auto-widened integer grid half-width (2, 3, or 4) to fit pin labels cleanly. */
export function computeAutoBoxHalfWidth(inLabels: string[], outLabels: string[]): number {
  const maxIn = inLabels.reduce((m, s) => Math.max(m, s.length), 0);
  const maxOut = outLabels.reduce((m, s) => Math.max(m, s.length), 0);
  const totalChars = maxIn + maxOut;
  if (totalChars <= 8) return 2;
  if (totalChars <= 15) return 3;
  return 4;
}

/** Returns set of 0-based input pin indices used as `PIN_EDGE` triggers. */
export function getTriggeredInputPins(cfg: ControlBlockConfig): Set<number> {
  const set = new Set<number>();
  for (const t of cfg.tasks) {
    if (t.triggerMode === 'PIN_EDGE') {
      set.add(t.triggerPin);
    }
  }
  return set;
}

/** Formats a compact frequency string (e.g. `10k`, `50k`, `500`). */
function formatCompactHz(hz: number): string {
  if (hz >= 1e6) return `${+(hz / 1e6).toFixed(2)}M`;
  if (hz >= 1e3) return `${+(hz / 1e3).toFixed(1)}k`;
  return `${Math.round(hz)}`;
}

/**
 * Formats a concise header timing badge for the schematic block
 * (e.g. `PWM1 · 10k/1kHz`, `50 kHz`, `TRIG ÷2`).
 */
export function buildTimingBadge(cfg: ControlBlockConfig): string | null {
  if (cfg.tasks.length === 0) {
    return null;
  }
  const parts: string[] = [];
  for (const t of cfg.tasks) {
    switch (t.triggerMode) {
      case 'PWM_EVENT':
        parts.push(t.pwmBlock ? `${t.pwmBlock}${t.divider > 1 ? ` ÷${t.divider}` : ''}` : 'PWM');
        break;
      case 'FIXED_FREQ':
        if (t.freqHz > 0) parts.push(`${formatCompactHz(t.freqHz)}Hz`);
        break;
      case 'PIN_EDGE':
        parts.push(`x${t.triggerPin}${t.divider > 1 ? ` ÷${t.divider}` : ''}`);
        break;
      case 'SIGNAL_EDGE':
        parts.push(t.triggerSignal ? `${t.triggerSignal}${t.divider > 1 ? ` ÷${t.divider}` : ''}` : 'SIG');
        break;
      case 'TASK_DIVIDER':
        parts.push(`÷${t.divider}`);
        break;
      default:
        parts.push('dt');
        break;
    }
  }
  const joined = parts.slice(0, 3).join(' · ');
  return cfg.tasks.length > 3 ? `${joined} …` : joined;
}

/** Builds a human-readable multi-line tooltip summarizing pins and task schedule. */
export function buildScheduleTooltip(
  blockName: string,
  inNames: string[],
  outNames: string[],
  cfg: ControlBlockConfig,
): string {
  const lines = [blockName];
  if (inNames.length > 0) lines.push(`Inputs: ${inNames.map((n, i) => `[${i}] ${n}`).join(', ')}`);
  if (outNames.length > 0) {
    lines.push(
      `Outputs: ${outNames
        .map((n, i) => `[${i}] ${n}${cfg.outputPins[i]?.immediate ? ' (imm)' : ''}`)
        .join(', ')}`,
    );
  }
  if (cfg.tasks.length > 0) {
    lines.push('Tasks (top-to-bottom priority):');
    cfg.tasks.forEach((t, idx) => {
      const desc = describeTaskTrigger(t);
      const delay = t.pipelineDelay > 0 ? `, delay=${t.pipelineDelay}` : '';
      lines.push(`  ${idx + 1}. ${t.name} — ${desc}${delay}`);
    });
  }
  return lines.join('\n');
}

export function describeTaskTrigger(t: TaskConfig): string {
  switch (t.triggerMode) {
    case 'FIXED_FREQ':
      return `${formatCompactHz(t.freqHz)} Hz${t.phaseOffsetSec > 0 ? ` (+${t.phaseOffsetSec}s)` : ''}`;
    case 'PIN_EDGE':
      return `pin x${t.triggerPin} ${t.edgeMode.toLowerCase()}${t.divider > 1 ? ` ÷${t.divider}` : ''}`;
    case 'SIGNAL_EDGE':
      return `sig '${t.triggerSignal}' ${t.edgeMode.toLowerCase()}${t.divider > 1 ? ` ÷${t.divider}` : ''}`;
    case 'PWM_EVENT':
      return `${t.pwmBlock || 'PWM'} ${t.pwmEvent.toLowerCase()}${t.divider > 1 ? ` ÷${t.divider}` : ''}`;
    case 'TASK_DIVIDER':
      return `÷${t.divider} of ${t.parentTask || '?'}`;
    default:
      return 'every step (dt)';
  }
}

/** Builds the read-only Live Bindings preamble shown inside the Script IDE. */
export function buildBindingsPreamble(
  inNames: string[],
  outNames: string[],
  cfg: ControlBlockConfig,
): string {
  const lines: string[] = [
    '// Auto-generated bindings (read-only — click a chip below to insert)',
  ];
  if (inNames.length > 0) {
    lines.push(`// Inputs:  ${inNames.map((n, i) => `in.${n} (xIN[${i}])`).join(', ')}`);
  }
  if (outNames.length > 0) {
    lines.push(
      `// Outputs: ${outNames
        .map((n, i) => `out.${n} (yOUT[${i}]${cfg.outputPins[i]?.immediate ? ', immediate' : ''})`)
        .join(', ')}`,
    );
  }
  lines.push('// Timing:  t (simulation time s), dt (elapsed task interval s)');
  if (cfg.tasks.length > 0) {
    lines.push('// Tasks (priority order):');
    cfg.tasks.forEach((t, idx) => {
      lines.push(`//   ${idx + 1}. ${t.name}: ${describeTaskTrigger(t)}${t.pipelineDelay > 0 ? `, delay=${t.pipelineDelay}` : ''}`);
    });
  }
  return lines.join('\n');
}

/** Checks whether a component is a PWM / periodic carrier source usable by `PWM_EVENT`. */
export function isPwmCarrierComponent(comp: EditorComponent): boolean {
  if (comp.type === 1059) return true; // CTRL_PWM_3PH
  if (comp.type === 1004 || comp.type === 4) {
    const srcType = Math.round(Number(comp.parameters?.['0'] ?? comp.parameters?.['sourceType'] ?? 0));
    return srcType === 402 || srcType === 403 || srcType === 404; // Sine, Triangle, Rectangle
  }
  return false;
}
