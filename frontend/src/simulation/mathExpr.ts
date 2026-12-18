/**
 * Safe recursive-descent parser and evaluator for oscilloscope waveform math expressions.
 *
 * Grammar & Precedence (lowest to highest):
 *   expr    := addSub
 *   addSub  := mulDiv (('+' | '-') mulDiv)*
 *   mulDiv  := unary (('*' | '/') unary)*
 *   unary   := ('+' | '-') unary | power
 *   power   := primary ('^' unary)?       // right-associative; -2^2 === -(2^2) === -4
 *   primary := number | signal | func '(' args ')' | '(' expr ')'
 *
 * Built-ins & Semantics:
 * - Signal lookup is case-insensitive over own properties of `signals`; `time`/`t` resolve to `time`, `pi` resolves to `Math.PI`.
 * - Function-style probes `V(...)` and `I(...)` are tokenized as signal references; all other `ident(...)` calls invoke waveform functions (unknown names throw).
 * - Domain clamping: division by zero yields `0`; `sqrt(x <= 0)` yields `0`; non-finite intermediate values are sanitized to `0`.
 * - `avg` and `rms` use trapezoidal time-weighted integration when `time` spans > 0, falling back to unweighted sample averages otherwise.
 */

/** Persisted user-defined waveform math trace definition. */
export interface MathChannelDef {
  /** Unique channel identifier. */
  id: string;
  /** Output trace name displayed in the scope legend and measurements. */
  name: string;
  /** Mathematical expression string (e.g. `V(out) * I(L.1)`). */
  expr: string;
  /** Whether the math trace is actively evaluated and plotted. */
  enabled: boolean;
}

/** Result of evaluating a waveform math expression over a simulation run. */
export type MathEvalResult =
  | { ok: true; values: number[] }
  | { ok: false; error: string };

const MAX_AST_DEPTH = 64;

const SI_MULTIPLIERS: Record<string, number> = {
  f: 1e-15,
  p: 1e-12,
  n: 1e-9,
  u: 1e-6,
  µ: 1e-6,
  m: 1e-3,
  k: 1e3,
  K: 1e3,
  M: 1e6,
  meg: 1e6,
  MEG: 1e6,
  G: 1e9,
  T: 1e12,
};

const MATH_FUNCTIONS = new Set([
  'abs',
  'sqrt',
  'sin',
  'cos',
  'min',
  'max',
  'deriv',
  'integ',
  'avg',
  'rms',
]);

type Token =
  | { kind: 'num'; value: number }
  | { kind: 'ident'; name: string }
  | { kind: 'signal'; name: string }
  | { kind: 'op'; op: '+' | '-' | '*' | '/' | '^' }
  | { kind: 'lparen' }
  | { kind: 'rparen' }
  | { kind: 'comma' };

function tokenize(input: string): Token[] {
  const tokens: Token[] = [];
  let i = 0;
  const len = input.length;

  while (i < len) {
    const ch = input[i];
    if (/\s/.test(ch)) {
      i++;
      continue;
    }
    if (ch === '+' || ch === '-' || ch === '*' || ch === '/' || ch === '^') {
      tokens.push({ kind: 'op', op: ch });
      i++;
      continue;
    }
    if (ch === '(') {
      tokens.push({ kind: 'lparen' });
      i++;
      continue;
    }
    if (ch === ')') {
      tokens.push({ kind: 'rparen' });
      i++;
      continue;
    }
    if (ch === ',') {
      tokens.push({ kind: 'comma' });
      i++;
      continue;
    }
    if (ch === '[') {
      const closeIdx = input.indexOf(']', i + 1);
      if (closeIdx === -1) {
        throw new Error('Unclosed "[" in signal reference');
      }
      const sigName = input.slice(i + 1, closeIdx).trim();
      if (!sigName) {
        throw new Error('Empty signal reference "[]"');
      }
      tokens.push({ kind: 'signal', name: sigName });
      i = closeIdx + 1;
      continue;
    }

    // Number literal (with optional scientific notation or SI suffix)
    if (/[0-9]/.test(ch) || (ch === '.' && i + 1 < len && /[0-9]/.test(input[i + 1]))) {
      const start = i;
      while (i < len && /[0-9.]/.test(input[i])) i++;
      if (i < len && (input[i] === 'e' || input[i] === 'E')) {
        const expStart = i;
        i++;
        if (i < len && (input[i] === '+' || input[i] === '-')) i++;
        if (i < len && /[0-9]/.test(input[i])) {
          while (i < len && /[0-9]/.test(input[i])) i++;
        } else {
          i = expStart;
        }
      }
      const numVal = Number(input.slice(start, i));
      if (!Number.isFinite(numVal)) {
        throw new Error(`Invalid number literal "${input.slice(start, i)}"`);
      }
      let mult = 1;
      if (i + 3 <= len && (input.slice(i, i + 3) === 'meg' || input.slice(i, i + 3) === 'MEG')) {
        const nextCh = input[i + 3];
        if (!nextCh || !/[a-zA-Z0-9_]/.test(nextCh)) {
          mult = 1e6;
          i += 3;
        }
      } else if (i < len && Object.prototype.hasOwnProperty.call(SI_MULTIPLIERS, input[i])) {
        const nextCh = input[i + 1];
        if (!nextCh || !/[a-zA-Z0-9_]/.test(nextCh)) {
          mult = SI_MULTIPLIERS[input[i]];
          i += 1;
        }
      }
      tokens.push({ kind: 'num', value: numVal * mult });
      continue;
    }

    // Identifier or V(...)/I(...) probe signal reference
    if (/[a-zA-Z_$]/.test(ch)) {
      const start = i;
      while (i < len && /[a-zA-Z0-9_.|$]/.test(input[i])) i++;
      const ident = input.slice(start, i);

      // Look ahead for '(' — only V(...) and I(...) are probe syntax; other idents are function calls
      let j = i;
      while (j < len && /\s/.test(input[j])) j++;
      const upper = ident.toUpperCase();
      if (j < len && input[j] === '(' && (upper === 'V' || upper === 'I')) {
        let depth = 0;
        let k = j;
        while (k < len) {
          if (input[k] === '(') depth++;
          else if (input[k] === ')') {
            depth--;
            if (depth === 0) break;
          }
          k++;
        }
        if (k >= len) {
          throw new Error(`Unclosed "(" in signal "${ident}("`);
        }
        const inner = input.slice(j + 1, k).trim();
        const sigName = `${ident}(${inner})`;
        tokens.push({ kind: 'signal', name: sigName });
        i = k + 1;
        continue;
      }

      tokens.push({ kind: 'ident', name: ident });
      continue;
    }

    throw new Error(`Unexpected character "${ch}"`);
  }

  return tokens;
}

interface OwnSignalMaps {
  exact: Map<string, number[]>;
  lower: Map<string, number[]>;
}

function buildOwnSignalMaps(signals: Record<string, number[]>): OwnSignalMaps {
  const exact = new Map<string, number[]>();
  const lower = new Map<string, number[]>();
  for (const key of Object.keys(signals)) {
    if (!Object.prototype.hasOwnProperty.call(signals, key)) continue;
    const arr = signals[key];
    if (!Array.isArray(arr)) continue;
    exact.set(key, arr);
    const lKey = key.toLowerCase();
    if (!lower.has(lKey)) {
      lower.set(lKey, arr);
    }
  }
  return { exact, lower };
}

function lookupSignal(
  name: string,
  maps: OwnSignalMaps,
  time: number[],
): number[] | null {
  const exactHit = maps.exact.get(name);
  if (exactHit) return exactHit;
  const lower = name.toLowerCase();
  if (lower === 'time' || lower === 't') return time;
  return maps.lower.get(lower) ?? null;
}

function sanitize(v: number): number {
  return Number.isFinite(v) ? v : 0;
}

/**
 * Safely parses and evaluates a mathematical expression over simulation waveforms.
 * Never uses `eval` or `Function`.
 */
export function evaluateMathExpression(
  expr: string,
  time: number[],
  signals: Record<string, number[]>,
): MathEvalResult {
  const trimmed = expr.trim();
  if (!trimmed) {
    return { ok: false, error: 'Expression cannot be empty' };
  }

  const signalMaps = buildOwnSignalMaps(signals);
  let sampleCount = time.length;
  if (sampleCount === 0) {
    for (const arr of signalMaps.exact.values()) {
      if (arr.length > 0) {
        sampleCount = arr.length;
        break;
      }
    }
  }
  if (sampleCount === 0) {
    return { ok: false, error: 'No simulation samples available' };
  }

  let tokens: Token[];
  try {
    tokens = tokenize(trimmed);
  } catch (err) {
    return { ok: false, error: (err as Error).message };
  }

  if (tokens.length === 0) {
    return { ok: false, error: 'Expression cannot be empty' };
  }

  let pos = 0;
  let depth = 0;
  const enter = () => {
    depth++;
    if (depth > MAX_AST_DEPTH) {
      throw new Error(`Expression exceeds maximum nesting depth (${MAX_AST_DEPTH})`);
    }
  };
  const leave = () => {
    depth--;
  };

  const peek = (): Token | undefined => tokens[pos];
  const consume = (): Token => tokens[pos++];

  const makeConst = (val: number): number[] => new Array<number>(sampleCount).fill(sanitize(val));

  const parseExpr = (): number[] => {
    enter();
    try {
      return parseAddSub();
    } finally {
      leave();
    }
  };

  const parseAddSub = (): number[] => {
    let left = parseMulDiv();
    while (true) {
      const tok = peek();
      if (tok?.kind === 'op' && (tok.op === '+' || tok.op === '-')) {
        consume();
        const right = parseMulDiv();
        const out = new Array<number>(sampleCount);
        if (tok.op === '+') {
          for (let i = 0; i < sampleCount; i++) out[i] = sanitize(left[i] + right[i]);
        } else {
          for (let i = 0; i < sampleCount; i++) out[i] = sanitize(left[i] - right[i]);
        }
        left = out;
      } else {
        break;
      }
    }
    return left;
  };

  const parseMulDiv = (): number[] => {
    let left = parseUnary();
    while (true) {
      const tok = peek();
      if (tok?.kind === 'op' && (tok.op === '*' || tok.op === '/')) {
        consume();
        const right = parseUnary();
        const out = new Array<number>(sampleCount);
        if (tok.op === '*') {
          for (let i = 0; i < sampleCount; i++) out[i] = sanitize(left[i] * right[i]);
        } else {
          for (let i = 0; i < sampleCount; i++) {
            const d = right[i];
            out[i] = d === 0 ? 0 : sanitize(left[i] / d);
          }
        }
        left = out;
      } else {
        break;
      }
    }
    return left;
  };

  const parseUnary = (): number[] => {
    enter();
    try {
      const tok = peek();
      if (tok?.kind === 'op' && tok.op === '+') {
        consume();
        return parseUnary();
      }
      if (tok?.kind === 'op' && tok.op === '-') {
        consume();
        const operand = parseUnary();
        const out = new Array<number>(sampleCount);
        for (let i = 0; i < sampleCount; i++) out[i] = sanitize(-operand[i]);
        return out;
      }
      return parsePower();
    } finally {
      leave();
    }
  };

  const parsePower = (): number[] => {
    enter();
    try {
      const base = parsePrimary();
      const tok = peek();
      if (tok?.kind === 'op' && tok.op === '^') {
        consume();
        const exp = parseUnary();
        const out = new Array<number>(sampleCount);
        for (let i = 0; i < sampleCount; i++) {
          out[i] = sanitize(Math.pow(base[i], exp[i]));
        }
        return out;
      }
      return base;
    } finally {
      leave();
    }
  };

  const applyFunction = (fnName: string, args: number[][]): number[] => {
    const fn = fnName.toLowerCase();
    const isBinaryOptional = fn === 'min' || fn === 'max';
    if (!isBinaryOptional && args.length !== 1) {
      throw new Error(`Function "${fnName}" expects 1 argument, got ${args.length}`);
    }
    if (isBinaryOptional && (args.length < 1 || args.length > 2)) {
      throw new Error(`Function "${fnName}" expects 1 or 2 arguments, got ${args.length}`);
    }
    const a = args[0];
    const out = new Array<number>(sampleCount);
    switch (fn) {
      case 'abs':
        for (let i = 0; i < sampleCount; i++) out[i] = Math.abs(a[i]);
        return out;
      case 'sqrt':
        for (let i = 0; i < sampleCount; i++) out[i] = a[i] <= 0 ? 0 : Math.sqrt(a[i]);
        return out;
      case 'sin':
        for (let i = 0; i < sampleCount; i++) out[i] = Math.sin(a[i]);
        return out;
      case 'cos':
        for (let i = 0; i < sampleCount; i++) out[i] = Math.cos(a[i]);
        return out;
      case 'min': {
        if (args.length === 2) {
          const b = args[1];
          for (let i = 0; i < sampleCount; i++) out[i] = Math.min(a[i], b[i]);
          return out;
        }
        let m = Infinity;
        for (let i = 0; i < sampleCount; i++) if (a[i] < m) m = a[i];
        return makeConst(Number.isFinite(m) ? m : 0);
      }
      case 'max': {
        if (args.length === 2) {
          const b = args[1];
          for (let i = 0; i < sampleCount; i++) out[i] = Math.max(a[i], b[i]);
          return out;
        }
        let m = -Infinity;
        for (let i = 0; i < sampleCount; i++) if (a[i] > m) m = a[i];
        return makeConst(Number.isFinite(m) ? m : 0);
      }
      case 'avg': {
        let weightedSum = 0;
        let totalDt = 0;
        for (let i = 1; i < sampleCount; i++) {
          const dt = (time[i] ?? i) - (time[i - 1] ?? i - 1);
          if (dt > 0) {
            weightedSum += 0.5 * (a[i] + a[i - 1]) * dt;
            totalDt += dt;
          }
        }
        if (totalDt > 0) {
          return makeConst(weightedSum / totalDt);
        }
        let sum = 0;
        for (let i = 0; i < sampleCount; i++) sum += a[i];
        return makeConst(sum / sampleCount);
      }
      case 'rms': {
        let weightedSqSum = 0;
        let totalDt = 0;
        for (let i = 1; i < sampleCount; i++) {
          const dt = (time[i] ?? i) - (time[i - 1] ?? i - 1);
          if (dt > 0) {
            weightedSqSum += 0.5 * (a[i] * a[i] + a[i - 1] * a[i - 1]) * dt;
            totalDt += dt;
          }
        }
        if (totalDt > 0) {
          return makeConst(Math.sqrt(Math.max(0, weightedSqSum / totalDt)));
        }
        let sumSq = 0;
        for (let i = 0; i < sampleCount; i++) sumSq += a[i] * a[i];
        return makeConst(Math.sqrt(sumSq / sampleCount));
      }
      case 'deriv': {
        if (sampleCount === 1) return makeConst(0);
        for (let i = 0; i < sampleCount; i++) {
          const i0 = Math.max(0, i - 1);
          const i1 = Math.min(sampleCount - 1, i + 1);
          const dt = (time[i1] ?? i1) - (time[i0] ?? i0);
          out[i] = dt > 0 ? sanitize((a[i1] - a[i0]) / dt) : 0;
        }
        return out;
      }
      case 'integ': {
        let acc = 0;
        out[0] = 0;
        for (let i = 1; i < sampleCount; i++) {
          const dt = (time[i] ?? i) - (time[i - 1] ?? i - 1);
          if (dt > 0) {
            acc += 0.5 * (a[i] + a[i - 1]) * dt;
          }
          out[i] = sanitize(acc);
        }
        return out;
      }
      default:
        throw new Error(`Unknown function "${fnName}"`);
    }
  };

  const parsePrimary = (): number[] => {
    const tok = peek();
    if (!tok) {
      throw new Error('Unexpected end of expression');
    }

    if (tok.kind === 'num') {
      consume();
      return makeConst(tok.value);
    }

    if (tok.kind === 'signal') {
      consume();
      const series = lookupSignal(tok.name, signalMaps, time);
      if (!series) {
        throw new Error(`Unknown signal "${tok.name}"`);
      }
      const out = new Array<number>(sampleCount);
      for (let i = 0; i < sampleCount; i++) {
        out[i] = sanitize(series[i] ?? 0);
      }
      return out;
    }

    if (tok.kind === 'ident') {
      consume();
      if (peek()?.kind === 'lparen') {
        if (!MATH_FUNCTIONS.has(tok.name.toLowerCase())) {
          throw new Error(`Unknown function "${tok.name}"`);
        }
        consume(); // '('
        const args: number[][] = [];
        if (peek()?.kind !== 'rparen') {
          args.push(parseExpr());
          while (peek()?.kind === 'comma') {
            consume();
            args.push(parseExpr());
          }
        }
        if (peek()?.kind !== 'rparen') {
          throw new Error(`Expected ")" after arguments to "${tok.name}"`);
        }
        consume();
        return applyFunction(tok.name, args);
      }

      if (tok.name.toLowerCase() === 'pi') {
        return makeConst(Math.PI);
      }
      const series = lookupSignal(tok.name, signalMaps, time);
      if (!series) {
        throw new Error(`Unknown signal "${tok.name}"`);
      }
      const out = new Array<number>(sampleCount);
      for (let i = 0; i < sampleCount; i++) {
        out[i] = sanitize(series[i] ?? 0);
      }
      return out;
    }

    if (tok.kind === 'lparen') {
      consume();
      const val = parseExpr();
      if (peek()?.kind !== 'rparen') {
        throw new Error('Missing closing ")"');
      }
      consume();
      return val;
    }

    throw new Error('Unexpected token in expression');
  };

  try {
    const values = parseExpr();
    if (pos < tokens.length) {
      throw new Error('Unexpected trailing input in expression');
    }
    return { ok: true, values };
  } catch (err) {
    return { ok: false, error: (err as Error).message };
  }
}
