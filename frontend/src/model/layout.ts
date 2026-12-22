import dagre from '@dagrejs/dagre';
import { SIZE, nodeType, taskSize } from './graph';
import { COMPLETED, FAILED, type Doc, type Point, type Wire } from './types';

type Box = { id: string; w: number; h: number };
type Link = { from: string; to: string; plain: boolean };
const LABEL = { width: 118, height: 24 };

function arrange(boxes: Box[], links: Link[], nodesep: number): Map<string, Point> {
  const graph = new dagre.graphlib.Graph();
  graph.setGraph({ rankdir: 'LR', nodesep, ranksep: 44, acyclicer: 'greedy' });
  boxes.forEach((b) => graph.setNode(b.id, { width: b.w, height: b.h }));
  // Room is kept for the label of a wire. A gate should stay before what it leads to, so its wire weighs more.
  links.forEach((l) => { if (l.from !== l.to) graph.setEdge(l.from, l.to, l.plain ? { weight: 4 } : { weight: 1, labelpos: 'c', ...LABEL }); });
  dagre.layout(graph);
  return new Map(boxes.map((b) => {
    const n = graph.node(b.id) as { x: number; y: number };
    return [b.id, { x: Math.round(n.x - b.w / 2), y: Math.round(n.y - b.h / 2) }];
  }));
}

/** Places everything left to right: states inside their task, then tasks, gates and the rest around each other. */
export function autoLayout(doc: Doc): Doc {
  const taskOf = new Map(doc.states.map((s) => [s.id, s.task]));
  const isGate = (id: string) => nodeType(doc, id) === 'gate';
  const link = (from: string, to: string, w: Wire): Link => ({ from, to, plain: w.kind === 'gate' });
  const sources = (id: string): string[] => doc.wires.filter((w) => w.to === id).flatMap((w) => (isGate(w.from) ? sources(w.from) : [w.from]));
  const target = (id: string): string | undefined => { const to = doc.wires.find((w) => w.from === id)?.to; return to && isGate(to) ? target(to) : to; };

  // A gate that only concerns one task is placed among the states of that task.
  for (const gate of doc.gates) {
    const task = taskOf.get(target(gate.id) ?? '');
    const from = sources(gate.id).filter((id) => nodeType(doc, id) === 'state');
    if (task && from.length > 0 && from.every((id) => taskOf.get(id) === task)) taskOf.set(gate.id, task);
  }

  const inside = new Map<string, Point>();
  for (const task of doc.tasks) {
    const here = (id: string) => taskOf.get(id) === task.id;
    const boxes = [...doc.states.map((s) => ({ id: s.id, ...SIZE.state })), ...doc.gates.map((g) => ({ id: g.id, ...SIZE.gate }))].filter((b) => here(b.id));
    const places = arrange(boxes, doc.wires.filter((w) => here(w.from) && here(w.to)).map((w) => link(w.from, w.to, w)), 26);
    places.forEach((p, id) => inside.set(id, { x: p.x + SIZE.pad, y: p.y + SIZE.header + 8 }));
  }
  const inner = { ...doc, states: doc.states.map((s) => ({ ...s, pos: inside.get(s.id) ?? s.pos })) };

  const boxes: Box[] = [
    ...doc.tasks.map((t) => ({ id: t.id, ...taskSize(inner, t) })),
    ...doc.gates.filter((g) => !inside.has(g.id)).map((g) => ({ id: g.id, ...SIZE.gate })),
    ...doc.variables.filter((v) => doc.wires.some((w) => w.from === v.id)).map((v) => ({ id: v.id, ...SIZE.variable })),
    { id: COMPLETED, ...SIZE.end }, { id: FAILED, ...SIZE.end },
  ];
  const outer = (id: string) => taskOf.get(id) ?? id;
  const places = arrange(boxes, doc.wires.map((w) => link(outer(w.from), outer(w.to), w)), 40);
  // An end point nothing leads to would float to the far left; keep the pair together on the right.
  const right = Math.max(0, ...boxes.filter((b) => b.id !== COMPLETED && b.id !== FAILED).map((b) => places.get(b.id)!.x + b.w));
  const wired = (id: string) => doc.wires.some((w) => w.to === id);
  const completed = wired(COMPLETED) ? places.get(COMPLETED)! : { x: right + 110, y: 0 };
  const failed = wired(FAILED) ? places.get(FAILED)! : { x: completed.x, y: completed.y + 90 };
  const gateAt = (id: string): Point => {
    const p = inside.get(id);
    const task = places.get(outer(id))!;
    return p ? { x: task.x + p.x, y: task.y + p.y } : task;
  };
  let shelf = 0;
  return {
    ...inner,
    tasks: doc.tasks.map((t) => ({ ...t, pos: places.get(t.id)! })),
    gates: doc.gates.map((g) => ({ ...g, pos: gateAt(g.id) })),
    variables: doc.variables.map((v) => ({ ...v, pos: places.get(v.id) ?? { x: SIZE.pad + (shelf++) * (SIZE.variable.w + 14), y: -80 } })),
    ends: { [COMPLETED]: completed, [FAILED]: failed },
  };
}
