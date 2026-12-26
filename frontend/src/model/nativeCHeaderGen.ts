/**
 * Deterministic single-header C/C++ bridge & starter skeleton generator
 * (`<block>_gecko.h`) for both NativeC (`C_NATIVE_C_FUNCTION`, type 88) and
 * Script blocks exporting to C/C++.
 *
 * Keeps full compatibility with the legacy `gecko_c_block.h` macros
 * (`GECKO_IN_*`, `GECKO_OUT_*`, `gecko_step`, `gecko_slow_step`) while adding:
 * - Typed `<Block>Inputs` / `<Block>Outputs` structs
 * - Timing/task macros per task
 * - Named callback prototypes `void <task>(const <Block>Inputs*, <Block>Outputs*, double t, double dt)`
 * - `#ifdef GECKO_IMPLEMENT_BRIDGE` generating all `GECKO_EXPORT gecko_task_<name>` FFM entry points
 */
import type { ControlBlockConfig, TaskConfig } from './controlBlockConfig';
import { sanitizeIdentifierLower } from './controlBlockConfig';

/** Input options describing a control block for header generation. */
export interface NativeCHeaderOptions {
  /** Schematic block name used for filename, struct prefix, and include-guard stems. */
  blockName: string;
  /** Ordered input port names (already alias-resolved when available). */
  inputLabels: string[];
  /** Ordered output port names (already alias-resolved when available). */
  outputLabels: string[];
  /** Legacy fast ISR execution mode (`0`=every step, `1`=fixed Hz, `2`=external trigger). */
  execMode: number;
  /** Legacy slow task scheduling mode (`0`=disabled, `>0`=enabled). */
  slowTaskMode: number;
  /** Optional rich multi-task configuration from `blockConfig`. */
  blockConfig?: ControlBlockConfig;
}

/** Generated `<block>_gecko.h` header metadata, contents, and C99 starter source. */
export interface NativeCHeaderResult {
  /** Generated header filename (`<block>_gecko.h`). */
  headerFilename: string;
  /** Uppercase C preprocessor include guard symbol. */
  headerGuard: string;
  /** Complete contents of the generated `<block>_gecko.h` header file. */
  headerCode: string;
  /** Starter C99 firmware source defining `GECKO_IMPLEMENT_BRIDGE` and stub callbacks. */
  cSkeletonCode: string;
}

function sanitizeUpper(raw: string, fallback: string): string {
  let cleaned = raw
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
  if (!cleaned) cleaned = fallback;
  if (/^[0-9]/.test(cleaned)) cleaned = `B_${cleaned}`;
  return cleaned;
}

function toPascalCase(raw: string, fallback: string): string {
  const parts = raw
    .trim()
    .split(/[^A-Za-z0-9]+/)
    .filter(Boolean);
  if (parts.length === 0) return fallback;
  const joined = parts
    .map((p) => p.charAt(0).toUpperCase() + p.slice(1).toLowerCase())
    .join('');
  return /^[0-9]/.test(joined) ? `B${joined}` : joined;
}

function buildUniqueIdentifiers(
  labels: string[],
  transform: (raw: string, fallback: string) => string,
  prefix: string,
  fallbackStem: string,
): string[] {
  const seen = new Set<string>();
  return labels.map((label, idx) => {
    const base = `${prefix}${transform(label, `${fallbackStem}${idx}`)}`;
    let candidate = base;
    let suffix = idx;
    while (seen.has(candidate)) {
      candidate = `${base}_${suffix++}`;
    }
    seen.add(candidate);
    return candidate;
  });
}

function resolveEffectiveTasks(opts: NativeCHeaderOptions): TaskConfig[] {
  if (opts.blockConfig && opts.blockConfig.tasks.length > 0) {
    return opts.blockConfig.tasks;
  }
  const tasks: TaskConfig[] = [];
  if (opts.slowTaskMode > 0) {
    tasks.push({
      name: 'slow_step',
      triggerMode: opts.slowTaskMode === 1 ? 'FIXED_FREQ' : 'TASK_DIVIDER',
      freqHz: 1000,
      phaseOffsetSec: 0,
      triggerPin: 0,
      triggerSignal: '',
      edgeMode: 'RISING',
      threshold: 0.5,
      pwmBlock: '',
      pwmEvent: 'VALLEY',
      pwmPhase: 0,
      divider: 10,
      parentTask: 'step',
      pipelineDelay: 0,
      code: '',
    });
  }
  tasks.push({
    name: 'step',
    triggerMode: opts.execMode === 1 ? 'FIXED_FREQ' : opts.execMode === 2 ? 'PIN_EDGE' : 'EVERY_STEP',
    freqHz: 10000,
    phaseOffsetSec: 0,
    triggerPin: Math.max(0, opts.inputLabels.length - 1),
    triggerSignal: '',
    edgeMode: 'RISING',
    threshold: 0.5,
    pwmBlock: '',
    pwmEvent: 'VALLEY',
    pwmPhase: 0,
    divider: 1,
    parentTask: '',
    pipelineDelay: 0,
    code: '',
  });
  return tasks;
}

/**
 * Generates a deterministic single-header bridge (`<block>_gecko.h`) and C99 starter
 * skeleton for a NativeC or Script block.
 */
export function generateNativeCHeader(opts: NativeCHeaderOptions): NativeCHeaderResult {
  const safeStemLower = sanitizeIdentifierLower(opts.blockName, 'control');
  const safeStemUpper = sanitizeUpper(opts.blockName, 'CONTROL');
  const structPrefix = toPascalCase(opts.blockName, 'Control');
  const headerFilename = `${safeStemLower}_gecko.h`;
  const headerGuard = `${safeStemUpper}_GECKO_H`;
  const inStruct = `${structPrefix}Inputs`;
  const outStruct = `${structPrefix}Outputs`;

  const inMacros = buildUniqueIdentifiers(opts.inputLabels, sanitizeUpper, 'GECKO_IN_', 'PIN');
  const outMacros = buildUniqueIdentifiers(opts.outputLabels, sanitizeUpper, 'GECKO_OUT_', 'PIN');
  const inFields = buildUniqueIdentifiers(opts.inputLabels, sanitizeIdentifierLower, '', 'in');
  const outFields = buildUniqueIdentifiers(opts.outputLabels, sanitizeIdentifierLower, '', 'out');
  const tasks = resolveEffectiveTasks(opts);

  const lines: string[] = [
    `#ifndef ${headerGuard}`,
    `#define ${headerGuard}`,
    '',
    `/* Auto-generated single-header SIL bridge for GeckoCIRCUITS block '${opts.blockName}' */`,
    '/* Define GECKO_IMPLEMENT_BRIDGE in ONE .c/.cpp file before including this header. */',
    '',
    '#include "gecko_c_block.h"',
    '',
    `#define GECKO_NUM_INPUTS  ${opts.inputLabels.length}`,
    `#define GECKO_NUM_OUTPUTS ${opts.outputLabels.length}`,
    '',
  ];

  // Legacy index macros (preserved for existing C firmware)
  inMacros.forEach((m, i) => lines.push(`#define ${m.padEnd(28)} ${i}`));
  if (opts.execMode === 2 && opts.inputLabels.length > 0 && !(opts.blockConfig && opts.blockConfig.tasks.length > 0)) {
    lines.push('#define GECKO_TRIGGER_IN_INDEX       (GECKO_NUM_INPUTS - 1)');
  }
  lines.push('');
  outMacros.forEach((m, j) => lines.push(`#define ${m.padEnd(28)} ${j}`));

  // Task timing macros
  lines.push('', '/* Task schedule metadata */');
  tasks.forEach((t, idx) => {
    const tu = sanitizeUpper(t.name, `TASK_${idx}`);
    lines.push(`#define ${safeStemUpper}_TASK_${tu}_PRIORITY ${idx}`);
    if (t.triggerMode === 'FIXED_FREQ' && t.freqHz > 0) {
      lines.push(`#define ${safeStemUpper}_TASK_${tu}_FREQ_HZ  ${t.freqHz}`);
    }
    if (t.divider > 1) {
      lines.push(`#define ${safeStemUpper}_TASK_${tu}_DIVIDER  ${t.divider}`);
    }
    if (t.pipelineDelay > 0) {
      lines.push(`#define ${safeStemUpper}_TASK_${tu}_DELAY    ${t.pipelineDelay}`);
    }
  });

  // Typed structs
  lines.push('', '#ifdef __cplusplus', 'extern "C" {', '#endif', '');
  lines.push('typedef struct {');
  if (inFields.length === 0) {
    lines.push('    double _unused;');
  } else {
    inFields.forEach((f, i) => lines.push(`    double ${f}; /* xIN[${i}] */`));
  }
  lines.push(`} ${inStruct};`, '');

  lines.push('typedef struct {');
  if (outFields.length === 0) {
    lines.push('    double _unused;');
  } else {
    outFields.forEach((f, j) => {
      const imm = opts.blockConfig?.outputPins[j]?.immediate ? ' (immediate)' : '';
      lines.push(`    double ${f}; /* yOUT[${j}]${imm} */`);
    });
  }
  lines.push(`} ${outStruct};`, '');

  // Clean user callback declarations
  lines.push('/* User firmware callbacks to implement */');
  lines.push(`void ${safeStemLower}_init(void);`);
  lines.push(`void ${safeStemLower}_deinit(void);`);
  tasks.forEach((t) => {
    lines.push(
      `void ${t.name}(const ${inStruct}* in, ${outStruct}* out, double t, double dt);`,
    );
  });

  // Inline pack/unpack helpers
  lines.push(
    '',
    `static inline void ${safeStemLower}_unpack_inputs(const double* xIN, int n_in, ${inStruct}* in) {`,
  );
  inFields.forEach((f, i) => lines.push(`    in->${f} = (${i} < n_in) ? xIN[${i}] : 0.0;`));
  lines.push('    (void)xIN; (void)n_in; (void)in;', '}', '');

  lines.push(
    `static inline void ${safeStemLower}_unpack_outputs(const double* yOUT, int n_out, ${outStruct}* out) {`,
  );
  outFields.forEach((f, j) => lines.push(`    out->${f} = (${j} < n_out) ? yOUT[${j}] : 0.0;`));
  lines.push('    (void)yOUT; (void)n_out; (void)out;', '}', '');

  lines.push(
    `static inline void ${safeStemLower}_pack_outputs(const ${outStruct}* out, double* yOUT, int n_out) {`,
  );
  outFields.forEach((f, j) => lines.push(`    if (${j} < n_out) yOUT[${j}] = out->${f};`));
  lines.push('    (void)out; (void)yOUT; (void)n_out;', '}', '');

  // Auto-generated FFM bridge section
  lines.push('#ifdef GECKO_IMPLEMENT_BRIDGE', '');
  lines.push('GECKO_EXPORT void gecko_init(void) {');
  lines.push(`    ${safeStemLower}_init();`);
  lines.push('}', '');
  lines.push('GECKO_EXPORT void gecko_deinit(void) {');
  lines.push(`    ${safeStemLower}_deinit();`);
  lines.push('}', '');

  tasks.forEach((t) => {
    lines.push(
      `GECKO_EXPORT void gecko_task_${t.name}(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {`,
      `    ${inStruct} in;`,
      `    ${outStruct} out;`,
      `    ${safeStemLower}_unpack_inputs(xIN, n_in, &in);`,
      `    ${safeStemLower}_unpack_outputs(yOUT, n_out, &out);`,
      `    ${t.name}(&in, &out, t, dt);`,
      `    ${safeStemLower}_pack_outputs(&out, yOUT, n_out);`,
      '}',
      '',
    );
  });

  // Legacy gecko_step wrapper pointing at the primary task
  const primaryTask = tasks[tasks.length - 1];
  lines.push(
    '/* Legacy entry point forwarding to the primary task */',
    'GECKO_EXPORT void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {',
    `    gecko_task_${primaryTask.name}(xIN, n_in, yOUT, n_out, t, dt);`,
    '}',
  );
  if (tasks.length >= 2) {
    lines.push(
      '',
      'GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow) {',
      `    gecko_task_${tasks[0].name}(xIN, n_in, yOUT, n_out, t, dt_slow);`,
      '}',
    );
  }

  lines.push('', '#endif /* GECKO_IMPLEMENT_BRIDGE */', '');
  lines.push('#ifdef __cplusplus', '} /* extern "C" */', '#endif', '');
  lines.push(`#endif /* ${headerGuard} */`, '');

  // Starter C99 source file
  const cLines: string[] = [
    '#define GECKO_IMPLEMENT_BRIDGE',
    `#include "${headerFilename}"`,
    '',
    `void ${safeStemLower}_init(void) {`,
    '    /* Initialize persistent controller state here */',
    '}',
    '',
    `void ${safeStemLower}_deinit(void) {`,
    '    /* Release any allocated resources here */',
    '}',
    '',
  ];
  tasks.forEach((t) => {
    cLines.push(
      `void ${t.name}(const ${inStruct}* in, ${outStruct}* out, double t, double dt) {`,
      '    (void)in; (void)out; (void)t; (void)dt;',
      `    /* Implement task '${t.name}' */`,
      '}',
      '',
    );
  });

  return {
    headerFilename,
    headerGuard,
    headerCode: lines.join('\n'),
    cSkeletonCode: cLines.join('\n'),
  };
}
