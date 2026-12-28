/**
 * Deterministic single-header C99 or C++20 bridge & starter skeleton generator
 * for both NativeC (`C_NATIVE_C_FUNCTION`, type 88) and Script blocks exporting
 * to native firmware.
 *
 * - C mode (`language: 'c'`, default): emits `<block>_gecko.h` + `<block>.c`
 *   keeping full compatibility with `gecko_c_block.h` macros (`GECKO_IN_*`,
 *   `GECKO_OUT_*`, `gecko_step`, `gecko_slow_step`) and `#ifdef GECKO_IMPLEMENT_BRIDGE`.
 * - C++ mode (`language: 'cpp'`): emits a portable `<block>_gecko.hpp`
 *   (no host headers, `class Controller`, `Real = float|double`, optional
 *   runtime parameter hooks) + `<block>_exports.cpp` (host C ABI bridge with
 *   `constinit` instance, explicit ABI conversions, exception guards, and
 *   `gecko_param_*` exports).
 *
 * Core scalar type defaults to `float` (matching single-precision Cortex-M
 * FPUs); conversions to/from the host `double` C ABI happen exclusively at
 * the bridge boundary.
 */
import type {
  ControlBlockConfig,
  HeaderLanguage,
  HeaderScalarType,
  TaskConfig,
} from './controlBlockConfig';
import { sanitizeIdentifierLower } from './controlBlockConfig';

/** Target language for the generated NativeC bridge and starter skeleton. */
export type NativeCLanguage = HeaderLanguage;

/** Core scalar precision used inside generated Inputs/Outputs structs and callbacks. */
export type NativeCScalarType = HeaderScalarType;

/** Input options describing a control block for header generation. */
export interface NativeCHeaderOptions {
  /** Schematic block name used for filename, struct/namespace prefix, and include-guard stems. */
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
  /** Target language (`blockConfig.headerLanguage` or `'c'` default, or `'cpp'`). */
  language?: NativeCLanguage;
  /** Core scalar precision (`blockConfig.headerScalarType` or `'float'` default, or `'double'`). */
  scalarType?: NativeCScalarType;
}

/** Generated header/bridge metadata, contents, and starter source. */
export interface NativeCHeaderResult {
  /** Generated header filename (`<block>_gecko.h` or `<block>_gecko.hpp`). */
  headerFilename: string;
  /** Suggested starter source filename (`<block>.c` or `<block>_exports.cpp`). */
  skeletonFilename: string;
  /** Uppercase C preprocessor include guard symbol. */
  headerGuard: string;
  /** Complete contents of the generated header file. */
  headerCode: string;
  /** Starter firmware/bridge source code (C99 or C++20). */
  cSkeletonCode: string;
  /** Effective language used for generation. */
  language: NativeCLanguage;
  /** Effective scalar type used for generation. */
  scalarType: NativeCScalarType;
}

/** C99/C11 + C++11/14/17/20 keywords, alternative operator tokens, and contextual clashes. */
const C_CPP_KEYWORDS = new Set([
  'alignas', 'alignof', 'and', 'and_eq', 'asm', 'auto', 'bitand', 'bitor',
  'bool', 'break', 'case', 'catch', 'char', 'char8_t', 'char16_t', 'char32_t',
  'class', 'compl', 'concept', 'const', 'consteval', 'constexpr', 'constinit',
  'const_cast', 'continue', 'co_await', 'co_return', 'co_yield', 'decltype',
  'default', 'delete', 'do', 'double', 'dynamic_cast', 'else', 'enum',
  'explicit', 'export', 'extern', 'false', 'final', 'float', 'for', 'friend',
  'goto', 'if', 'inline', 'int', 'long', 'mutable', 'namespace', 'new',
  'noexcept', 'not', 'not_eq', 'nullptr', 'operator', 'or', 'or_eq', 'override',
  'private', 'protected', 'public', 'register', 'reinterpret_cast', 'requires',
  'restrict', 'return', 'short', 'signed', 'sizeof', 'static', 'static_assert',
  'static_cast', 'std', 'struct', 'switch', 'template', 'this', 'thread_local',
  'throw', 'true', 'try', 'typedef', 'typeid', 'typename', 'union', 'unsigned',
  'using', 'virtual', 'void', 'volatile', 'wchar_t', 'while', 'xor', 'xor_eq',
]);

/** Member names already generated on C++ `Controller` that task methods must not shadow. */
const CPP_RESERVED_CONTROLLER_MEMBERS = new Set([
  'reset_state',
  'parameter_count',
  'parameter_name',
  'set_parameter',
  'controller',
  'inputs',
  'outputs',
  'real',
]);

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

/** Sanitizes a lowercase identifier and escapes C/C++ keywords or reserved names. */
function sanitizeCodeIdentifier(
  raw: string,
  fallback: string,
  reserved?: ReadonlySet<string>,
): string {
  const base = sanitizeIdentifierLower(raw, fallback);
  if (C_CPP_KEYWORDS.has(base) || reserved?.has(base)) {
    return `${base}_`;
  }
  return base;
}

function buildUniqueIdentifiers(
  labels: string[],
  transform: (raw: string, fallback: string) => string,
  prefix: string,
  fallbackStem: string,
  reserved?: ReadonlySet<string>,
): string[] {
  const seen = new Set<string>();
  return labels.map((label, idx) => {
    const base = `${prefix}${transform(label, `${fallbackStem}${idx}`)}`;
    let candidate = base;
    let suffix = idx;
    while (seen.has(candidate) || reserved?.has(candidate)) {
      candidate = `${base.replace(/_+$/, '')}_${suffix++}`;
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

function generateCBridge(
  opts: NativeCHeaderOptions,
  scalarType: NativeCScalarType,
): NativeCHeaderResult {
  const safeStemLower = sanitizeIdentifierLower(opts.blockName, 'control');
  const safeStemUpper = sanitizeUpper(opts.blockName, 'CONTROL');
  const structPrefix = toPascalCase(opts.blockName, 'Control');
  const headerFilename = `${safeStemLower}_gecko.h`;
  const skeletonFilename = `${safeStemLower}.c`;
  const headerGuard = `${safeStemUpper}_GECKO_H`;
  const inStruct = `${structPrefix}Inputs`;
  const outStruct = `${structPrefix}Outputs`;
  const isFloat = scalarType === 'float';
  const toCore = (expr: string) => (isFloat ? `(${scalarType})(${expr})` : expr);
  const toHost = (expr: string) => (isFloat ? `(double)(${expr})` : expr);

  const inMacros = buildUniqueIdentifiers(opts.inputLabels, sanitizeUpper, 'GECKO_IN_', 'PIN');
  const outMacros = buildUniqueIdentifiers(opts.outputLabels, sanitizeUpper, 'GECKO_OUT_', 'PIN');
  const inFields = buildUniqueIdentifiers(
    opts.inputLabels,
    (raw, fb) => sanitizeCodeIdentifier(raw, fb),
    '',
    'in',
    C_CPP_KEYWORDS,
  );
  const outFields = buildUniqueIdentifiers(
    opts.outputLabels,
    (raw, fb) => sanitizeCodeIdentifier(raw, fb),
    '',
    'out',
    C_CPP_KEYWORDS,
  );
  const tasks = resolveEffectiveTasks(opts);
  const cReservedCallbacks = new Set<string>([
    ...C_CPP_KEYWORDS,
    `${safeStemLower}_init`,
    `${safeStemLower}_deinit`,
    `${safeStemLower}_unpack_inputs`,
    `${safeStemLower}_unpack_outputs`,
    `${safeStemLower}_pack_outputs`,
    'gecko_init',
    'gecko_deinit',
    'gecko_step',
    'gecko_slow_step',
    'gecko_param_count',
    'gecko_param_name',
    'gecko_param_set',
  ]);
  const taskExportStems = buildUniqueIdentifiers(
    tasks.map((t) => t.name),
    sanitizeIdentifierLower,
    '',
    'task',
  );
  const taskCallbacks = buildUniqueIdentifiers(
    tasks.map((t) => t.name),
    (raw, fb) => sanitizeCodeIdentifier(raw, fb, cReservedCallbacks),
    '',
    'task',
    cReservedCallbacks,
  );

  const lines: string[] = [
    `#ifndef ${headerGuard}`,
    `#define ${headerGuard}`,
    '',
    `/* Auto-generated single-header SIL bridge for GeckoCIRCUITS block '${opts.blockName}' */`,
    `/* Core scalar type: ${scalarType} (converted at the host double C ABI boundary). */`,
    '/* Define GECKO_IMPLEMENT_BRIDGE in ONE .c/.cpp file before including this header. */',
    '',
    '#include "gecko_c_block.h"',
    '',
    `#define GECKO_NUM_INPUTS  ${opts.inputLabels.length}`,
    `#define GECKO_NUM_OUTPUTS ${opts.outputLabels.length}`,
    '',
  ];

  inMacros.forEach((m, i) => lines.push(`#define ${m.padEnd(28)} ${i}`));
  if (opts.execMode === 2 && opts.inputLabels.length > 0 && !(opts.blockConfig && opts.blockConfig.tasks.length > 0)) {
    lines.push('#define GECKO_TRIGGER_IN_INDEX       (GECKO_NUM_INPUTS - 1)');
  }
  lines.push('');
  outMacros.forEach((m, j) => lines.push(`#define ${m.padEnd(28)} ${j}`));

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

  lines.push('', '#ifdef __cplusplus', 'extern "C" {', '#endif', '');
  lines.push(`typedef ${scalarType} ${structPrefix}Real;`, '');

  lines.push('typedef struct {');
  if (inFields.length === 0) {
    lines.push(`    ${scalarType} _unused;`);
  } else {
    inFields.forEach((f, i) => lines.push(`    ${scalarType} ${f}; /* xIN[${i}] */`));
  }
  lines.push(`} ${inStruct};`, '');

  lines.push('typedef struct {');
  if (outFields.length === 0) {
    lines.push(`    ${scalarType} _unused;`);
  } else {
    outFields.forEach((f, j) => {
      const imm = opts.blockConfig?.outputPins[j]?.immediate ? ' (immediate)' : '';
      lines.push(`    ${scalarType} ${f}; /* yOUT[${j}]${imm} */`);
    });
  }
  lines.push(`} ${outStruct};`, '');

  lines.push('/* User firmware callbacks to implement */');
  lines.push(`void ${safeStemLower}_init(void);`);
  lines.push(`void ${safeStemLower}_deinit(void);`);
  taskCallbacks.forEach((cb) => {
    lines.push(
      `void ${cb}(const ${inStruct}* in, ${outStruct}* out, ${scalarType} t, ${scalarType} dt);`,
    );
  });

  const zeroLit = isFloat ? '0.0f' : '0.0';
  lines.push(
    '',
    `static inline void ${safeStemLower}_unpack_inputs(const double* xIN, int n_in, ${inStruct}* in) {`,
  );
  inFields.forEach((f, i) =>
    lines.push(`    in->${f} = (${i} < n_in) ? ${toCore(`xIN[${i}]`)} : ${zeroLit};`),
  );
  lines.push('    (void)xIN; (void)n_in; (void)in;', '}', '');

  lines.push(
    `static inline void ${safeStemLower}_unpack_outputs(const double* yOUT, int n_out, ${outStruct}* out) {`,
  );
  outFields.forEach((f, j) =>
    lines.push(`    out->${f} = (${j} < n_out) ? ${toCore(`yOUT[${j}]`)} : ${zeroLit};`),
  );
  lines.push('    (void)yOUT; (void)n_out; (void)out;', '}', '');

  lines.push(
    `static inline void ${safeStemLower}_pack_outputs(const ${outStruct}* out, double* yOUT, int n_out) {`,
  );
  outFields.forEach((f, j) =>
    lines.push(`    if (${j} < n_out) yOUT[${j}] = ${toHost(`out->${f}`)};`),
  );
  lines.push('    (void)out; (void)yOUT; (void)n_out;', '}', '');

  lines.push('#ifdef GECKO_IMPLEMENT_BRIDGE', '');
  lines.push('GECKO_EXPORT void gecko_init(void) {');
  lines.push(`    ${safeStemLower}_init();`);
  lines.push('}', '');
  lines.push('GECKO_EXPORT void gecko_deinit(void) {');
  lines.push(`    ${safeStemLower}_deinit();`);
  lines.push('}', '');

  tasks.forEach((_, idx) => {
    const exp = taskExportStems[idx];
    const cb = taskCallbacks[idx];
    lines.push(
      `GECKO_EXPORT void gecko_task_${exp}(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {`,
      `    ${inStruct} in;`,
      `    ${outStruct} out;`,
      `    ${safeStemLower}_unpack_inputs(xIN, n_in, &in);`,
      `    ${safeStemLower}_unpack_outputs(yOUT, n_out, &out);`,
      `    ${cb}(&in, &out, ${toCore('t')}, ${toCore('dt')});`,
      `    ${safeStemLower}_pack_outputs(&out, yOUT, n_out);`,
      '}',
      '',
    );
  });

  const primaryExport = taskExportStems[taskExportStems.length - 1];
  lines.push(
    '/* Legacy entry point forwarding to the primary task */',
    'GECKO_EXPORT void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {',
    `    gecko_task_${primaryExport}(xIN, n_in, yOUT, n_out, t, dt);`,
    '}',
  );
  if (tasks.length >= 2) {
    lines.push(
      '',
      'GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow) {',
      `    gecko_task_${taskExportStems[0]}(xIN, n_in, yOUT, n_out, t, dt_slow);`,
      '}',
    );
  }

  lines.push('', '#endif /* GECKO_IMPLEMENT_BRIDGE */', '');
  lines.push('#ifdef __cplusplus', '} /* extern "C" */', '#endif', '');
  lines.push(`#endif /* ${headerGuard} */`, '');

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
  tasks.forEach((t, idx) => {
    const cb = taskCallbacks[idx];
    cLines.push(
      `void ${cb}(const ${inStruct}* in, ${outStruct}* out, ${scalarType} t, ${scalarType} dt) {`,
      '    (void)in; (void)out; (void)t; (void)dt;',
      `    /* Implement task '${t.name}' */`,
      '}',
      '',
    );
  });

  return {
    headerFilename,
    skeletonFilename,
    headerGuard,
    headerCode: lines.join('\n'),
    cSkeletonCode: cLines.join('\n'),
    language: 'c',
    scalarType,
  };
}

function generateCppBridge(
  opts: NativeCHeaderOptions,
  scalarType: NativeCScalarType,
): NativeCHeaderResult {
  const safeStemLower = sanitizeIdentifierLower(opts.blockName, 'control');
  const safeStemUpper = sanitizeUpper(opts.blockName, 'CONTROL');
  const headerFilename = `${safeStemLower}_gecko.hpp`;
  const skeletonFilename = `${safeStemLower}_exports.cpp`;
  const headerGuard = `${safeStemUpper}_GECKO_HPP`;
  const ns = sanitizeCodeIdentifier(opts.blockName, 'control');
  const isFloat = scalarType === 'float';
  const expectedSize = isFloat ? 4 : 8;

  const inConsts = buildUniqueIdentifiers(opts.inputLabels, toPascalCase, 'kIn', 'Pin');
  const outConsts = buildUniqueIdentifiers(opts.outputLabels, toPascalCase, 'kOut', 'Pin');
  const inFields = buildUniqueIdentifiers(
    opts.inputLabels,
    (raw, fb) => sanitizeCodeIdentifier(raw, fb),
    '',
    'in',
    C_CPP_KEYWORDS,
  );
  const outFields = buildUniqueIdentifiers(
    opts.outputLabels,
    (raw, fb) => sanitizeCodeIdentifier(raw, fb),
    '',
    'out',
    C_CPP_KEYWORDS,
  );
  const tasks = resolveEffectiveTasks(opts);
  const cppReservedMethods = new Set<string>([
    ...C_CPP_KEYWORDS,
    ...CPP_RESERVED_CONTROLLER_MEMBERS,
  ]);
  const taskExportStems = buildUniqueIdentifiers(
    tasks.map((t) => t.name),
    sanitizeIdentifierLower,
    '',
    'task',
  );
  const taskMethods = buildUniqueIdentifiers(
    tasks.map((t) => t.name),
    (raw, fb) => sanitizeCodeIdentifier(raw, fb, cppReservedMethods),
    '',
    'task',
    cppReservedMethods,
  );
  const taskConstStems = buildUniqueIdentifiers(
    tasks.map((t) => t.name),
    toPascalCase,
    'kTask',
    'Task',
  );

  const headerLines: string[] = [
    `#ifndef ${headerGuard}`,
    `#define ${headerGuard}`,
    '',
    `/* Auto-generated portable C++20 controller header for GeckoCIRCUITS block '${opts.blockName}' */`,
    `/* Core scalar type: ${scalarType} (no host headers; safe for bare-metal MCU reuse). */`,
    '',
    `namespace ${ns} {`,
    '',
    `using Real = ${scalarType};`,
    `static_assert(sizeof(Real) == ${expectedSize}, "Expected ${expectedSize}-byte ${scalarType} Real");`,
    '',
    `inline constexpr int kNumInputs = ${opts.inputLabels.length};`,
    `inline constexpr int kNumOutputs = ${opts.outputLabels.length};`,
    '',
  ];

  inConsts.forEach((c, i) => headerLines.push(`inline constexpr int ${c} = ${i};`));
  if (opts.execMode === 2 && opts.inputLabels.length > 0 && !(opts.blockConfig && opts.blockConfig.tasks.length > 0)) {
    headerLines.push('inline constexpr int kTriggerInIndex = kNumInputs - 1;');
  }
  if (inConsts.length > 0) headerLines.push('');
  outConsts.forEach((c, j) => headerLines.push(`inline constexpr int ${c} = ${j};`));
  if (outConsts.length > 0) headerLines.push('');

  headerLines.push('/* Task schedule metadata */');
  tasks.forEach((t, idx) => {
    const stem = taskConstStems[idx];
    headerLines.push(`inline constexpr int ${stem}Priority = ${idx};`);
    if (t.triggerMode === 'FIXED_FREQ' && t.freqHz > 0) {
      headerLines.push(`inline constexpr Real ${stem}FreqHz = static_cast<Real>(${t.freqHz});`);
    }
    if (t.divider > 1) {
      headerLines.push(`inline constexpr int ${stem}Divider = ${t.divider};`);
    }
    if (t.pipelineDelay > 0) {
      headerLines.push(`inline constexpr int ${stem}Delay = ${t.pipelineDelay};`);
    }
  });

  headerLines.push('', 'struct Inputs {');
  if (inFields.length === 0) {
    headerLines.push('    Real _unused{};');
  } else {
    inFields.forEach((f, i) => headerLines.push(`    Real ${f}{}; // xIN[${i}]`));
  }
  headerLines.push('};', '');

  headerLines.push('struct Outputs {');
  if (outFields.length === 0) {
    headerLines.push('    Real _unused{};');
  } else {
    outFields.forEach((f, j) => {
      const imm = opts.blockConfig?.outputPins[j]?.immediate ? ' (immediate)' : '';
      headerLines.push(`    Real ${f}{}; // yOUT[${j}]${imm}`);
    });
  }
  headerLines.push('};', '');

  headerLines.push(
    '/**',
    ' * Portable trivially destructible controller class.',
    ' * Instantiate in static storage (`constinit`) for deterministic power-on reset.',
    ' */',
    'class Controller final {',
    'public:',
    '    constexpr Controller() noexcept = default;',
    '',
    '    /** Resets runtime state while preserving runtime-overridden config values. */',
    '    void reset_state() noexcept {',
    '        // Reset integrators, state machines, and observer states here.',
    '    }',
    '',
  );

  tasks.forEach((t, idx) => {
    const method = taskMethods[idx];
    headerLines.push(
      `    /** Scheduled task '${t.name}'. */`,
      `    void ${method}(const Inputs& in, Outputs& out, Real t, Real dt) noexcept {`,
      '        (void)in; (void)out; (void)t; (void)dt;',
      `        // Implement task '${t.name}' here.`,
      '    }',
      '',
    );
  });

  headerLines.push(
    '    /** Optional runtime parameter override hooks (ComponentName.param = value). */',
    '    static constexpr int parameter_count() noexcept { return 0; }',
    '    static constexpr const char* parameter_name(int index) noexcept {',
    '        (void)index;',
    '        return nullptr;',
    '    }',
    '    int set_parameter(const char* name, Real value) noexcept {',
    '        (void)name; (void)value;',
    '        return 0; // return >0 if applied, 0 if unknown, <0 on error',
    '    }',
    '};',
    '',
    `} // namespace ${ns}`,
    '',
    `#endif // ${headerGuard}`,
    '',
  );

  const cppLines: string[] = [
    `/* Auto-generated host NativeC C++20 ABI bridge for GeckoCIRCUITS block '${opts.blockName}' */`,
    `/* Core scalar type: ${scalarType} (converted only at the double C ABI boundary). */`,
    '',
    '#include "gecko_c_block.h"',
    '',
    '#include <cmath>',
    '#include <limits>',
    '#include <type_traits>',
    '',
    `#include "${headerFilename}"`,
    '',
    'namespace {',
    '',
    `constinit ${ns}::Controller g_controller{};`,
    `static_assert(std::is_trivially_destructible_v<${ns}::Controller>,`,
    '              "controller must be safe to place in static storage");',
    '',
    `${ns}::Inputs read_inputs(const double* xIN, int n_in) noexcept {`,
    `    ${ns}::Inputs in{};`,
  ];

  if (inFields.length > 0) {
    cppLines.push('    if (xIN != nullptr) {');
    inFields.forEach((f, i) =>
      cppLines.push(
        `        if (n_in > ${ns}::${inConsts[i]}) in.${f} = static_cast<${ns}::Real>(xIN[${ns}::${inConsts[i]}]);`,
      ),
    );
    cppLines.push('    }');
  } else {
    cppLines.push('    (void)xIN; (void)n_in;');
  }

  cppLines.push(
    '    return in;',
    '}',
    '',
    `${ns}::Outputs read_outputs(const double* yOUT, int n_out) noexcept {`,
    `    ${ns}::Outputs out{};`,
  );

  if (outFields.length > 0) {
    cppLines.push('    if (yOUT != nullptr) {');
    outFields.forEach((f, j) =>
      cppLines.push(
        `        if (n_out > ${ns}::${outConsts[j]}) out.${f} = static_cast<${ns}::Real>(yOUT[${ns}::${outConsts[j]}]);`,
      ),
    );
    cppLines.push('    }');
  } else {
    cppLines.push('    (void)yOUT; (void)n_out;');
  }

  cppLines.push(
    '    return out;',
    '}',
    '',
    `void write_outputs(double* yOUT, int n_out, const ${ns}::Outputs& out) noexcept {`,
  );

  if (outFields.length > 0) {
    cppLines.push(
      '    if (yOUT == nullptr || n_out <= 0) {',
      '        return;',
      '    }',
    );
    outFields.forEach((f, j) =>
      cppLines.push(
        `    if (n_out > ${ns}::${outConsts[j]}) yOUT[${ns}::${outConsts[j]}] = static_cast<double>(out.${f});`,
      ),
    );
  } else {
    cppLines.push('    (void)yOUT; (void)n_out; (void)out;');
  }

  cppLines.push(
    '}',
    '',
    '} // namespace',
    '',
    'extern "C" {',
    '',
    'GECKO_EXPORT void gecko_init(void) {',
    '    g_controller.reset_state();',
    '}',
    '',
    'GECKO_EXPORT void gecko_deinit(void) {',
    '    // Controller lives in static storage; nothing dynamically allocated.',
    '}',
    '',
    'GECKO_EXPORT int gecko_param_count(void) {',
    `    return ${ns}::Controller::parameter_count();`,
    '}',
    '',
    'GECKO_EXPORT const char* gecko_param_name(int index) {',
    `    return ${ns}::Controller::parameter_name(index);`,
    '}',
    '',
    'GECKO_EXPORT int gecko_param_set(const char* name, double value) {',
    '    if (!std::isfinite(value)) {',
    '        return -1;',
    '    }',
  );

  if (isFloat) {
    cppLines.push(
      `    constexpr double kRealMax = static_cast<double>(std::numeric_limits<${ns}::Real>::max());`,
      '    if (value > kRealMax || value < -kRealMax) {',
      '        return -1;',
      '    }',
    );
  }

  cppLines.push(
    `    return g_controller.set_parameter(name, static_cast<${ns}::Real>(value));`,
    '}',
    '',
  );

  tasks.forEach((_, idx) => {
    const exp = taskExportStems[idx];
    const method = taskMethods[idx];
    cppLines.push(
      `GECKO_EXPORT void gecko_task_${exp}(const double* xIN, int n_in,`,
      `                                      double* yOUT, int n_out,`,
      `                                      double t, double dt) {`,
      `    ${ns}::Outputs out = read_outputs(yOUT, n_out);`,
      '#if defined(__cpp_exceptions)',
      '    try {',
      '#endif',
      `        const ${ns}::Inputs in = read_inputs(xIN, n_in);`,
      `        g_controller.${method}(in, out, static_cast<${ns}::Real>(t), static_cast<${ns}::Real>(dt));`,
      '#if defined(__cpp_exceptions)',
      '    } catch (...) {',
      '        // Never let a C++ exception escape the C ABI.',
      '    }',
      '#endif',
      '    write_outputs(yOUT, n_out, out);',
      '}',
      '',
    );
  });

  const primaryExport = taskExportStems[taskExportStems.length - 1];
  cppLines.push(
    '/* Legacy entry point forwarding to the primary task */',
    'GECKO_EXPORT void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt) {',
    `    gecko_task_${primaryExport}(xIN, n_in, yOUT, n_out, t, dt);`,
    '}',
  );
  if (tasks.length >= 2) {
    cppLines.push(
      '',
      'GECKO_EXPORT void gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow) {',
      `    gecko_task_${taskExportStems[0]}(xIN, n_in, yOUT, n_out, t, dt_slow);`,
      '}',
    );
  }

  cppLines.push('', '} // extern "C"', '');

  return {
    headerFilename,
    skeletonFilename,
    headerGuard,
    headerCode: headerLines.join('\n'),
    cSkeletonCode: cppLines.join('\n'),
    language: 'cpp',
    scalarType,
  };
}

/**
 * Generates a deterministic single-header C99 bridge or portable C++20
 * controller + host ABI bridge for a NativeC or Script block.
 *
 * Defaults to `blockConfig.headerLanguage` (or `'c'`) and
 * `blockConfig.headerScalarType` (or `'float'`).
 */
export function generateNativeCHeader(opts: NativeCHeaderOptions): NativeCHeaderResult {
  const language: NativeCLanguage = opts.language ?? opts.blockConfig?.headerLanguage ?? 'c';
  const scalarType: NativeCScalarType = opts.scalarType ?? opts.blockConfig?.headerScalarType ?? 'float';
  return language === 'cpp'
    ? generateCppBridge(opts, scalarType)
    : generateCBridge(opts, scalarType);
}
