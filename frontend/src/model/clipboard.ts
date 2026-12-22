import { SIZE, taskSize, uniqueName } from './graph';
import { newId, type Doc, type Gate, type Source, type State, type Task, type Variable, type Wire } from './types';

/** A part of a workflow, to be put into the same or another one. */
export interface Piece { tasks: Task[]; states: State[]; gates: Gate[]; variables: Variable[]; wires: Wire[] }

/** What is selected, with everything in selected tasks and the wires between these things. */
export function copy(doc: Doc, ids: Iterable<string>): Piece {
  const chosen = new Set(ids);
  doc.states.forEach((s) => { if (chosen.has(s.task)) chosen.add(s.id); });
  const has = (x: { id: string }) => chosen.has(x.id);
  return {
    tasks: doc.tasks.filter(has), states: doc.states.filter(has), gates: doc.gates.filter(has), variables: doc.variables.filter(has),
    wires: doc.wires.filter((w) => chosen.has(w.from) && chosen.has(w.to)),
  };
}
export const isEmpty = (piece: Piece): boolean => piece.tasks.length + piece.states.length + piece.gates.length + piece.variables.length === 0;

/** Adds a copy a little to the side, with names that are still free. Returns the new things, to be selected. */
export function paste(doc: Doc, piece: Piece): { doc: Doc; ids: string[] } {
  const by = 36;
  const ids = new Map<string, string>();
  const fresh = (id: string, prefix: string) => { const made = newId(prefix); ids.set(id, made); return made; };
  const aside = (pos: { x: number; y: number }) => ({ x: pos.x + by, y: pos.y + by });
  const names = doc.tasks.map((t) => t.name);
  const named = (name: string) => { const free = uniqueName(name, names); names.push(free); return free; };

  // Copied tasks go below what is there already: on top of the originals nobody could see them.
  const bottom = Math.max(0, ...doc.tasks.map((t) => t.pos.y + taskSize(doc, t).h));
  const top = Math.min(...piece.tasks.map((t) => t.pos.y));
  const down = piece.tasks.length > 0 ? Math.max(by, bottom + 40 - top) : 0;
  const tasks: Task[] = piece.tasks.map((t) => ({ ...t, id: fresh(t.id, 't'), name: named(t.name), pos: { x: t.pos.x, y: t.pos.y + down } }));

  const variables: Variable[] = [];
  for (const v of piece.variables) variables.push({ ...v, id: fresh(v.id, 'v'), name: uniqueName(v.name, [...doc.variables, ...variables].map((x) => x.name)).replaceAll(' ', '_'), pos: aside(v.pos) });

  const states: State[] = [];
  for (const s of piece.states) {
    let task = ids.get(s.task) ?? (doc.tasks.some((t) => t.id === s.task) ? s.task : undefined);
    if (!task) {
      // From another workflow, without its task.
      task = fresh(s.task, 't');
      tasks.push({ id: task, name: named('Task'), description: '', pos: { x: 0, y: bottom + 40 }, grants: [] });
    }
    const moved = ids.has(s.task) && piece.tasks.some((t) => t.id === s.task);
    const taken = [...doc.states, ...states].filter((x) => x.task === task).map((x) => x.name);
    states.push({ ...s, id: fresh(s.id, 's'), task, name: uniqueName(s.name, taken), pos: moved ? s.pos : { x: s.pos.x + by, y: Math.max(SIZE.header, s.pos.y + by) } });
  }
  const gates = piece.gates.map((g) => ({ ...g, id: fresh(g.id, 'g'), pos: piece.tasks.length > 0 ? { x: g.pos.x, y: g.pos.y + down } : aside(g.pos) }));
  const wires = piece.wires.map((w) => ({ ...w, id: newId('w'), from: ids.get(w.from)!, to: ids.get(w.to)! }));

  // Data comes from the copy where that was copied too, and from the original otherwise, when there is one.
  const known = new Set([...doc.states, ...doc.variables].map((x) => x.id));
  const source = (from: Source): Source | null => {
    if (from.kind === 'constant') return from;
    const id = from.kind === 'variable' ? from.variable : from.state;
    const next = ids.get(id) ?? (known.has(id) ? id : null);
    return next === null ? null : from.kind === 'variable' ? { ...from, variable: next } : { ...from, state: next };
  };
  const linked = states.map((s) => ({
    ...s,
    mappings: s.mappings.flatMap((m) => { const from = source(m.from); return from ? [{ ...m, from }] : []; }),
    script: s.script && { ...s.script, env: s.script.env.map((id) => ids.get(id) ?? id).filter((id) => known.has(id) || variables.some((v) => v.id === id)) },
  }));
  return {
    doc: { ...doc, tasks: [...doc.tasks, ...tasks], states: [...doc.states, ...linked], gates: [...doc.gates, ...gates], variables: [...doc.variables, ...variables], wires: [...doc.wires, ...wires], start: doc.start ?? linked[0]?.id ?? null },
    ids: [...tasks, ...linked.filter((s) => !tasks.some((t) => t.id === s.task)), ...gates, ...variables].map((x) => x.id),
  };
}
