import type { GateOp, Json, Op, WireKind } from './types';

/** A condition as a tree. Ids point back at the wire or gate each part was read from. */
export interface Atom { t: 'atom'; id?: string; kind: WireKind; from: string; path: string; op: Op; value: Json }
export interface Group { t: 'and' | 'or'; id?: string; items: Expr[] }
export interface Not { t: 'not'; id?: string; item: Expr | null }
export type Expr = Atom | Group | Not;

/** True when every gate has something to work with. */
export function isComplete(expr: Expr): boolean {
  if (expr.t === 'atom') return true;
  if (expr.t === 'not') return expr.item !== null && isComplete(expr.item);
  return expr.items.length > 0 && expr.items.every(isComplete);
}

export function atoms(expr: Expr | null): Atom[] {
  if (!expr) return [];
  if (expr.t === 'atom') return [expr];
  return expr.t === 'not' ? atoms(expr.item) : expr.items.flatMap(atoms);
}

export function atomKey(a: Atom): string {
  return JSON.stringify([a.kind, a.from, a.path, a.op, a.value]);
}

/** A group of one means the same as what is in it. */
const unwrap = (expr: Expr): Expr => ((expr.t === 'and' || expr.t === 'or') && expr.items.length === 1 ? unwrap(expr.items[0]) : expr);

export function print(expr: Expr, nameOf: (atom: Atom) => string): string {
  if (expr.t === 'atom') return nameOf(expr);
  if (expr.t === 'not') {
    if (!expr.item) throw new Error('A NOT gate has no input');
    const item = unwrap(expr.item);
    // Two NOTs cancel out.
    return item.t === 'not' && item.item ? print(item.item, nameOf) : `( ! ${print(item, nameOf)} )`;
  }
  if (expr.items.length === 0) throw new Error(`An ${expr.t.toUpperCase()} gate has no inputs`);
  if (expr.items.length === 1) return print(expr.items[0], nameOf);
  return `( ${expr.items.map((item) => print(item, nameOf)).join(expr.t === 'and' ? ' && ' : ' || ')} )`;
}

/** Reads `a && !(b || c)`; spaces are optional. `!` binds tightest, then `&&`, then `||`. */
export function parse(text: string, lookup: (name: string) => Atom | undefined): Expr {
  const tokens = text.replace(/&&|\|\||[!()]/g, ' $& ').trim().split(/\s+/).filter(Boolean);
  let at = 0;
  const chain = (t: 'and' | 'or', symbol: string, next: () => Expr): Expr => {
    const items = [next()];
    while (tokens[at] === symbol) { at++; items.push(next()); }
    return items.length === 1 ? items[0] : { t, items };
  };
  const any = (): Expr => chain('or', '||', all);
  const all = (): Expr => chain('and', '&&', one);
  const one = (): Expr => {
    const token = tokens[at++];
    if (token === undefined) throw new Error('The condition ends too early');
    if (token === '!') return { t: 'not', item: one() };
    if (token === '(') {
      const inner = any();
      if (tokens[at++] !== ')') throw new Error('A closing bracket is missing');
      return inner;
    }
    if (token === ')' || token === '&&' || token === '||') throw new Error(`Unexpected "${token}"`);
    const atom = lookup(token);
    if (!atom) throw new Error(`There is no condition called "${token}"`);
    return { ...atom };
  };
  const result = any();
  if (at < tokens.length) throw new Error(`Unexpected "${tokens[at]}"`);
  return result;
}

export function evaluate(expr: Expr, truth: (atom: Atom) => boolean): boolean {
  if (expr.t === 'atom') return truth(expr);
  if (expr.t === 'not') return !evaluate(expr.item!, truth);
  return expr.t === 'and' ? expr.items.every((i) => evaluate(i, truth)) : expr.items.some((i) => evaluate(i, truth));
}

export const OPS: Record<Op, { symbol: string; words: string }> = {
  EQUAL: { symbol: '=', words: 'is' },
  NOT_EQUAL: { symbol: '≠', words: 'is not' },
  GREATER_THAN: { symbol: '>', words: 'is more than' },
  GREATER_THAN_EQUAL: { symbol: '≥', words: 'is at least' },
  LESS_THAN: { symbol: '<', words: 'is less than' },
  LESS_THAN_EQUAL: { symbol: '≤', words: 'is at most' },
  EXISTS: { symbol: 'exists', words: 'has a value' },
};
export const GATE_WORDS: Record<GateOp, string> = { and: 'All of these', or: 'Any of these', not: 'Not' };
