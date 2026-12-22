import type { Atom, Expr } from './condition';
import {
  COMPLETED, FAILED, newId,
  type Doc, type GateOp, type Json, type Op, type Point, type Task, type Wire, type WireKind,
} from './types';

export const SIZE = {
  state: { w: 184, h: 58 }, gate: { w: 46, h: 46 }, variable: { w: 148, h: 36 }, end: { w: 200, h: 44 },
  pad: 22, header: 46, minTask: { w: 228, h: 126 },
};

export type NodeType = 'task' | 'state' | 'variable' | 'gate' | 'end';
export function nodeType(doc: Doc, id: string): NodeType | null {
  if (id === COMPLETED || id === FAILED) return 'end';
  if (doc.states.some((s) => s.id === id)) return 'state';
  if (doc.gates.some((g) => g.id === id)) return 'gate';
  if (doc.variables.some((v) => v.id === id)) return 'variable';
  return doc.tasks.some((t) => t.id === id) ? 'task' : null;
}

export function taskSize(doc: Doc, task: Task): { w: number; h: number } {
  const inside = doc.states.filter((s) => s.task === task.id);
  const ids = new Set(inside.map((s) => s.id));
  const back = doc.wires.filter((w) => ids.has(w.from) && ids.has(w.to) && isBack(doc, w)).length;
  return {
    w: Math.max(SIZE.minTask.w, ...inside.map((s) => s.pos.x + SIZE.state.w + SIZE.pad)),
    h: Math.max(SIZE.minTask.h, ...inside.map((s) => s.pos.y + SIZE.state.h + SIZE.pad + (back && 12 + back * LANE))),
  };
}

/** Position on the canvas; a state's own position is relative to its task. */
export function absolute(doc: Doc, id: string): Point {
  if (id === COMPLETED || id === FAILED) return doc.ends[id];
  const state = doc.states.find((s) => s.id === id);
  if (state) {
    const task = doc.tasks.find((t) => t.id === state.task)!;
    return { x: task.pos.x + state.pos.x, y: task.pos.y + state.pos.y };
  }
  const other = doc.gates.find((g) => g.id === id) ?? doc.variables.find((v) => v.id === id) ?? doc.tasks.find((t) => t.id === id);
  return other?.pos ?? { x: 0, y: 0 };
}

export function sizeOf(doc: Doc, id: string): { w: number; h: number } {
  const task = doc.tasks.find((t) => t.id === id);
  if (task) return taskSize(doc, task);
  const type = nodeType(doc, id);
  return type === null || type === 'task' ? { w: 0, h: 0 } : SIZE[type];
}

const LANE = 27;
/** A wire to something further left, as in a loop. It runs below everything it passes, or it would be hidden behind it. */
function isBack(doc: Doc, wire: Wire): boolean {
  return absolute(doc, wire.to).x < absolute(doc, wire.from).x + sizeOf(doc, wire.from).w - 20;
}
function lane(doc: Doc, wire: Wire): number {
  const span = (w: Wire) => ({ left: absolute(doc, w.to).x - 20, right: absolute(doc, w.from).x + sizeOf(doc, w.from).w + 20 });
  const { left, right } = span(wire);
  const passed = [...doc.states, ...doc.gates].map((n) => ({ ...absolute(doc, n.id), ...sizeOf(doc, n.id) })).filter((n) => n.x < right && n.x + n.w > left);
  const ends = [absolute(doc, wire.from).y + sizeOf(doc, wire.from).h, absolute(doc, wire.to).y + sizeOf(doc, wire.to).h];
  // Several of them run side by side.
  const before = doc.wires.slice(0, doc.wires.indexOf(wire)).filter((w) => isBack(doc, w) && span(w).left < right && span(w).right > left).length;
  return Math.max(...ends, ...passed.map((n) => n.y + n.h)) + 22 + before * LANE;
}

/** The middle of a wire, where its label goes. It moves up or down when a state or gate would hide it. */
export function middle(doc: Doc, wire: Wire): Point & { bent: boolean; back?: boolean } {
  const from = absolute(doc, wire.from), to = absolute(doc, wire.to);
  const a = sizeOf(doc, wire.from), b = sizeOf(doc, wire.to);
  const x = (from.x + a.w + to.x) / 2;
  if (isBack(doc, wire)) return { x, y: lane(doc, wire), bent: true, back: true };
  const straight = (from.y + a.h / 2 + to.y + b.h / 2) / 2;
  const label = { w: 50, h: 14 };
  const boxes = [...doc.states, ...doc.gates].filter((n) => n.id !== wire.from && n.id !== wire.to).map((n) => ({ ...absolute(doc, n.id), ...sizeOf(doc, n.id) }));
  const hiddenBy = (y: number) => boxes.find((n) => x + label.w > n.x && x - label.w < n.x + n.w && y + label.h > n.y && y - label.h < n.y + n.h);
  const free = (step: -1 | 1) => {
    let y = straight;
    for (let hit = hiddenBy(y); hit; hit = hiddenBy(y)) y = step < 0 ? hit.y - label.h - 4 : hit.y + hit.h + label.h + 4;
    return y;
  };
  const [up, down] = [free(-1), free(1)];
  const y = straight - up <= down - straight ? up : down;
  return { x, y, bent: y !== straight };
}

/** AND and OR take any number of wires; everything else takes exactly one. */
export function takesMany(doc: Doc, id: string): boolean {
  const gate = doc.gates.find((g) => g.id === id);
  return gate !== undefined && gate.op !== 'not';
}

export const incoming = (doc: Doc, id: string): Wire[] => doc.wires.filter((w) => w.to === id);

/** Why these two cannot be connected, or null when they can. */
export function connectProblem(doc: Doc, from: string, to: string): string | null {
  const source = nodeType(doc, from);
  const target = nodeType(doc, to);
  if (source === null || source === 'task' || source === 'end') return 'Start a wire from a state, a gate or a variable';
  if (target === null || target === 'task' || target === 'variable') return 'End a wire on a state, a gate or an end point';
  if (from === to) return 'A wire cannot loop back to where it starts';
  if (source === 'gate' && target === 'gate') {
    for (let at: string | undefined = to; at; at = doc.wires.find((w) => w.from === at)?.to) {
      if (at === from) return 'Gates cannot form a loop';
      if (nodeType(doc, at) !== 'gate') break;
    }
  }
  return null;
}

export interface Check { kind: WireKind; path: string; op: Op; value: Json }

/** True when connecting needs the question "all of these, or any of these?". */
export function needsJoin(doc: Doc, from: string, to: string): boolean {
  // A gate has one way out: connecting it again moves that wire, so it does not count as already there.
  return !takesMany(doc, to) && incoming(doc, to).some((w) => !(w.kind === 'gate' && w.from === from));
}

/** Connects two nodes. When the target is taken, `join` says which gate combines the old wire with the new one. */
export function connect(doc: Doc, from: string, to: string, check: Check | null, join?: 'and' | 'or'): { doc: Doc; wire: string } {
  const problem = connectProblem(doc, from, to);
  if (problem) throw new Error(problem);
  const fromGate = nodeType(doc, from) === 'gate';
  const asksToJoin = needsJoin(doc, from, to);
  const base = fromGate ? { ...doc, wires: doc.wires.filter((w) => w.from !== from) } : doc;
  const wire: Wire = {
    id: newId('w'), from, to, kind: fromGate ? 'gate' : check!.kind,
    path: check?.path ?? '', op: check?.op ?? 'EQUAL', value: check?.value ?? null,
  };
  if (!asksToJoin) return { doc: { ...base, wires: [...base.wires, wire] }, wire: wire.id };
  if (!join) throw new Error('This already has a wire; combine them with a gate');

  const existing = incoming(base, to)[0];
  const feeding = base.gates.find((g) => g.id === existing.from);
  if (feeding?.op === join) return { doc: { ...base, wires: [...base.wires, { ...wire, to: feeding.id }] }, wire: wire.id };
  const at = absolute(base, to);
  const gate = { id: newId('g'), op: join, pos: { x: at.x - 96, y: at.y + 6 } };
  const out: Wire = { id: newId('w'), from: gate.id, to, kind: 'gate', path: '', op: 'EQUAL', value: null };
  return {
    doc: {
      ...base, gates: [...base.gates, gate],
      wires: [...base.wires.map((w) => (w.id === existing.id ? { ...w, to: gate.id } : w)), { ...wire, to: gate.id }, out],
    },
    wire: wire.id,
  };
}

/** The condition that activates a node, read by walking back along its wires. */
export function readCondition(doc: Doc, target: string): Expr | null {
  const wire = incoming(doc, target)[0];
  return wire ? readWire(doc, wire) : null;
}
function readWire(doc: Doc, wire: Wire): Expr {
  if (wire.kind !== 'gate') {
    return { t: 'atom', id: wire.id, kind: wire.kind, from: wire.from, path: wire.path, op: wire.op, value: wire.value };
  }
  const gate = doc.gates.find((g) => g.id === wire.from)!;
  const inputs = incoming(doc, gate.id).map((w) => readWire(doc, w));
  return gate.op === 'not' ? { t: 'not', id: gate.id, item: inputs[0] ?? null } : { t: gate.op, id: gate.id, items: inputs };
}

/** Replaces the wires and gates that activate a node. Parts that keep their id keep their place. */
export function writeCondition(doc: Doc, target: string, expr: Expr | null): Doc {
  const old = new Set<string>();
  const collect = (id: string) => incoming(doc, id).forEach((w) => {
    old.add(w.id);
    if (w.kind === 'gate') { old.add(w.from); collect(w.from); }
  });
  collect(target);
  const gates = doc.gates.filter((g) => !old.has(g.id));
  const wires = doc.wires.filter((w) => !old.has(w.id));
  const used = new Set<string>();
  const keep = (id: string | undefined, prefix: string) => {
    const result = id && !used.has(id) ? id : newId(prefix);
    used.add(result);
    return result;
  };
  const place = (node: Expr, to: string, at: Point) => {
    if (node.t === 'atom') {
      wires.push({ id: keep(node.id, 'w'), from: node.from, to, kind: node.kind, path: node.path, op: node.op, value: node.value });
      return;
    }
    const id = keep(node.id, 'g');
    const pos = doc.gates.find((g) => g.id === id)?.pos ?? at;
    gates.push({ id, op: node.t, pos });
    const outId = doc.wires.find((w) => w.from === id)?.id;
    wires.push({ id: keep(outId, 'w'), from: id, to, kind: 'gate', path: '', op: 'EQUAL', value: null });
    const items = node.t === 'not' ? (node.item ? [node.item] : []) : node.items;
    items.forEach((item, i) => place(item, id, { x: pos.x - 96, y: pos.y + (i - (items.length - 1) / 2) * 70 }));
  };
  const at = absolute(doc, target);
  if (expr) place(expr, target, { x: at.x - 96, y: at.y + 6 });
  return { ...doc, gates, wires };
}

/** Deletes nodes and wires, with everything that hangs on them. */
export function remove(doc: Doc, ids: Iterable<string>): Doc {
  const gone = new Set(ids);
  gone.delete(COMPLETED);
  gone.delete(FAILED);
  doc.states.forEach((s) => gone.has(s.task) && gone.add(s.id));
  return {
    ...doc,
    tasks: doc.tasks.filter((t) => !gone.has(t.id)),
    states: doc.states.filter((s) => !gone.has(s.id)),
    gates: doc.gates.filter((g) => !gone.has(g.id)),
    variables: doc.variables.filter((v) => !gone.has(v.id)),
    wires: doc.wires.filter((w) => !gone.has(w.id) && !gone.has(w.from) && !gone.has(w.to)),
    start: doc.start && gone.has(doc.start) ? null : doc.start,
  };
}

export function uniqueName(base: string, taken: string[]): string {
  if (!taken.includes(base)) return base;
  let n = 2;
  while (taken.includes(`${base} ${n}`)) n++;
  return `${base} ${n}`;
}

/** What a new wire checks by default, given what it comes from. */
export function defaultCheck(doc: Doc, from: string, kind: WireKind): Check {
  if (kind === 'variable') return { kind, path: '', op: 'EQUAL', value: doc.variables.find((v) => v.id === from)?.defaultValue ?? '' };
  if (kind === 'in' || kind === 'failed') return { kind, path: '', op: 'EQUAL', value: null };
  return { kind, path: '', op: 'EQUAL', value: true };
}
export function asAtom(check: Check, from: string): Atom { return { t: 'atom', from, ...check }; }
export type { GateOp };
