/**
 * Safe recursive-descent parser and evaluator for oscilloscope waveform math expressions.
 * Supports arithmetic (+, -, *, /, ^, unary -), parentheses, SI-prefixed numbers,
 * signal references (V(out), I(L.1), bare signal names, [bracketed_name]), and
 * waveform functions (abs, sqrt, sin, cos, min, max, deriv, integ, avg, rms).
 */

export interface MathChannelDef {
  id: string;
  name: string;
  expr: string;
  enabled: boolean;
}

export type MathEvalResult =
  | { ok: true; values: number[] }
  | { ok: false; error: string };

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
      } else if (i < len && SI_MULTIPLIERS[input[i]] !== undefined) {
        const nextCh = input[i + 1];
        if (!nextCh || !/[a-zA-Z0-9_]/.test(nextCh)) {
          mult = SI_MULTIPLIERS[input[i]];
          i += 1;
        }
      }
      tokens.push({ kind: 'num', value: numVal * mult });
      continue;
    }

    // Identifier or function-like signal reference (e.g. V(out), I(L.1), V(a|b))
    if (/[a-zA-Z_$]/.test(ch)) {
      const start = i;
      while (i < len && /[a-zA-Z0-9_.|$]/.test(input[i])) i++;
      const ident = input.slice(start, i);

      // Look ahead for '('
      let j = i;
      while (j < len && /\s/.test(input[j])) j++;
      if (j < len && input[j] === '(' && !MATH_FUNCTIONS.has(ident.toLowerCase())) {
        // Treat as function-style signal name such as V(out), I(L.1), V(a|b)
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
        const sigName = `${ident}${input.slice(j, k + 1)}`.replace(/\s+/g, '');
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

function lookupSignal(
  name: string,
  signals: Record<string, number[]>,
  time: number[],
): number[] | null {
  if (signals[name]) return signals[name];
  const lower = name.toLowerCase();
  if (lower === 'time' || lower === 't') return time;
  for (const key of Object.keys(signals)) {
    if (key.toLowerCase() === lower) return signals[key];
  }
  return null;
}

function sanitize(v: number): number {
  return Number.isFinite(v) ? v : 0;
}

export function evaluateMathExpression(
  expr: string,
  time: number[],
  signals: Record<string, number[]>,
): MathEvalResult {
  const trimmed = expr.trim();
  if (!trimmed) {
    return { ok: false, error: 'Expression cannot be empty' };
  }

  let sampleCount = time.length;
  if (sampleCount === 0) {
    const firstSeries = Object.values(signals).find((arr) => arr.length > 0);
    sampleCount = firstSeries?.length ?? 0;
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
  const peek = (): Token | undefined => tokens[pos];
  const consume = (): Token => tokens[pos++];

  const makeConst = (val: number): number[] => new Array<number>(sampleCount).fill(sanitize(val));

  const parseExpr = (): number[] => parseAddSub();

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
    let left = parsePower();
    while (true) {
      const tok = peek();
      if (tok?.kind === 'op' && (tok.op === '*' || tok.op === '/')) {
        consume();
        const right = parsePower();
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

  const parsePower = (): number[] => {
    const base = parseUnary();
    const tok = peek();
    if (tok?.kind === 'op' && tok.op === '^') {
      consume();
      const exp = parsePower();
      const out = new Array<number>(sampleCount);
      for (let i = 0; i < sampleCount; i++) {
        out[i] = sanitize(Math.pow(base[i], exp[i]));
      }
      return out;
    }
    return base;
  };

  const parseUnary = (): number[] => {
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
    return parsePrimary();
  };

  const applyFunction = (fnName: string, args: number[][]): number[] => {
    const fn = fnName.toLowerCase();
    if (args.length === 0) {
      throw new Error(`Function "${fnName}" requires at least 1 argument`);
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
        if (args.length >= 2) {
          const b = args[1];
          for (let i = 0; i < sampleCount; i++) out[i] = Math.min(a[i], b[i]);
          return out;
        }
        let m = Infinity;
        for (let i = 0; i < sampleCount; i++) if (a[i] < m) m = a[i];
        return makeConst(Number.isFinite(m) ? m : 0);
      }
      case 'max': {
        if (args.length >= 2) {
          const b = args[1];
          for (let i = 0; i < sampleCount; i++) out[i] = Math.max(a[i], b[i]);
          return out;
        }
        let m = -Infinity;
        for (let i = 0; i < sampleCount; i++) if (a[i] > m) m = a[i];
        return makeConst(Number.isFinite(m) ? m : 0);
      }
      case 'avg': {
        let sum = 0;
        for (let i = 0; i < sampleCount; i++) sum += a[i];
        return makeConst(sum / sampleCount);
      }
      case 'rms': {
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
      const series = lookupSignal(tok.name, signals, time);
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
      const series = lookupSignal(tok.name, signals, time);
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
