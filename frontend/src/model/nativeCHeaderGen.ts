/**
 * Deterministic C header & C99 skeleton generator for `C_NATIVE_C_FUNCTION` (type 88)
 * following the contract in `docs/api/nativec-header-contract.md`.
 */

/** Input options describing a `C_NATIVE_C_FUNCTION` (type 88) block for header generation. */
export interface NativeCHeaderOptions {
  /** Schematic block name used for filename and include-guard stems. */
  blockName: string;
  /** Ordered input pin labels mapped to `GECKO_IN_*` indices. */
  inputLabels: string[];
  /** Ordered output pin labels mapped to `GECKO_OUT_*` indices. */
  outputLabels: string[];
  /** Fast ISR execution mode (`0`=every step, `1`=fixed Hz, `2`=external trigger). */
  execMode: number;
  /** Slow task scheduling mode (`0`=disabled, `>0`=enabled). */
  slowTaskMode: number;
}

/** Generated `*_pins.h` header metadata, header contents, and C99 starter skeleton. */
export interface NativeCHeaderResult {
  /** Generated header filename (`<block>_pins.h`). */
  headerFilename: string;
  /** Uppercase C preprocessor include guard symbol. */
  headerGuard: string;
  /** Complete contents of the generated `*_pins.h` header file. */
  headerCode: string;
  /** Starter C99 firmware source implementing `gecko_init`, optional `gecko_slow_step`, and `gecko_step`. */
  cSkeletonCode: string;
}

function sanitizeIdentifier(raw: string, fallback: string): string {
  let cleaned = raw
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
  if (!cleaned) {
    cleaned = fallback;
  }
  if (/^[0-9]/.test(cleaned)) {
    cleaned = `B_${cleaned}`;
  }
  return cleaned;
}

function buildUniqueMacroNames(labels: string[], prefix: string, fallbackStem: string): string[] {
  const seen = new Set<string>();
  return labels.map((label, idx) => {
    const base = `${prefix}${sanitizeIdentifier(label, `${fallbackStem}${idx}`)}`;
    let candidate = base;
    let suffix = idx;
    while (seen.has(candidate)) {
      candidate = `${base}_${suffix++}`;
    }
    seen.add(candidate);
    return candidate;
  });
}

/**
 * Generates a deterministic `*_pins.h` header and C99 starter skeleton for a NativeC block.
 *
 * @param opts block name, pin labels, and dual-rate execution configuration
 * @returns generated header filename, include guard, header source, and C99 skeleton
 */
export function generateNativeCHeader(opts: NativeCHeaderOptions): NativeCHeaderResult {
  const safeBlock = sanitizeIdentifier(opts.blockName, 'CONTROL').toLowerCase();
  const headerFilename = `${safeBlock}_pins.h`;
  const headerGuard = `${sanitizeIdentifier(opts.blockName, 'CONTROL')}_PINS_H`;
  const inMacros = buildUniqueMacroNames(opts.inputLabels, 'GECKO_IN_', 'PIN');
  const outMacros = buildUniqueMacroNames(opts.outputLabels, 'GECKO_OUT_', 'PIN');

  const lines: string[] = [
    `#ifndef ${headerGuard}`,
    `#define ${headerGuard}`,
    '',
    `/* Auto-generated from GeckoCIRCUITS block '${opts.blockName}' */`,
    `#define GECKO_NUM_INPUTS  ${opts.inputLabels.length}`,
    `#define GECKO_NUM_OUTPUTS ${opts.outputLabels.length}`,
    '',
  ];

  inMacros.forEach((m, i) => lines.push(`#define ${m.padEnd(28)} ${i}`));
  if (opts.execMode === 2 && opts.inputLabels.length > 0) {
    lines.push('#define GECKO_TRIGGER_IN_INDEX       (GECKO_NUM_INPUTS - 1)');
  }
  lines.push('');
  outMacros.forEach((m, j) => lines.push(`#define ${m.padEnd(28)} ${j}`));
  lines.push('', `#endif /* ${headerGuard} */`, '');

  const cLines: string[] = [
    '#include "gecko_c_block.h"',
    `#include "${headerFilename}"`,
    '',
    'void gecko_init(void) {',
    '    /* Initialize controller state here */',
    '}',
    '',
  ];
  if (opts.slowTaskMode > 0) {
    cLines.push(
      'void gecko_slow_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_slow) {',
      '    (void)xIN; (void)n_in; (void)yOUT; (void)n_out; (void)t; (void)dt_slow;',
      '    /* Outer speed/torque loop runs before gecko_step on shared ticks */',
      '}',
      '',
    );
  }
  cLines.push(
    'void gecko_step(const double* xIN, int n_in, double* yOUT, int n_out, double t, double dt_isr) {',
    '    (void)xIN; (void)n_in; (void)yOUT; (void)n_out; (void)t; (void)dt_isr;',
    '    /* Fast current/PWM loop */',
    '}',
    '',
  );

  return {
    headerFilename,
    headerGuard,
    headerCode: lines.join('\n'),
    cSkeletonCode: cLines.join('\n'),
  };
}
