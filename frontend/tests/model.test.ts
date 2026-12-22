import { copy, paste } from '../src/model/clipboard';
import * as fc from 'fast-check';
import { describe, expect, it } from 'vitest';
import { atomKey, evaluate, parse, print, type Atom, type Expr, type Group } from '../src/model/condition';
import { fromDefinition, toDefinition } from '../src/model/definition';
import { SIZE, absolute, connect, connectProblem, incoming, middle, needsJoin, readCondition, remove, taskSize, writeCondition } from '../src/model/graph';
import { approvalExample, gatesExample, reviewExample } from '../src/examples';
import { autoLayout } from '../src/model/layout';
import { fromFields, toFields } from '../src/model/schema';
import { COMPLETED, EMPTY_SCHEMA, emptyDoc, type Doc, type InternalState, type Json, type State } from '../src/model/types';
import { openSource } from '../src/model/source';
import { validate } from '../src/model/validate';
import approval from './approval-buy.json';

function doc(...tasks: [string, ...string[]][]): Doc {
  const d = emptyDoc();
  for (const [task, ...states] of tasks) {
    d.tasks.push({ id: task, name: task, description: '', pos: { x: 0, y: 0 }, grants: [] });
    for (const name of states) d.states.push(state(task, name));
  }
  d.start = d.states[0]?.id ?? null;
  return d;
}
function state(task: string, name: string, internal: InternalState = 'RUNNING'): State {
  return { id: `${task}.${name}`, task, name, internal, priority: 1, pos: { x: 0, y: 0 }, inputSchema: EMPTY_SCHEMA, outputSchema: EMPTY_SCHEMA, mappings: [], script: null };
}
const isIn = { kind: 'in', path: '', op: 'EQUAL', value: null } as const;
const gives = (value: number) => ({ kind: 'output', path: '$.o', op: 'EQUAL', value }) as const;

/** The value of a definition's condition, computed from the exported JSON alone. */
function evaluateJson(condition: any, truth: (atomic: any) => boolean): boolean {
  if (!condition.atomicConditions?.length) return false;
  const byName = new Map<string, any>(condition.atomicConditions.map((a: any) => [a.name, a]));
  const expr = parse(condition.expression, (name) => ({ t: 'atom', kind: 'in', from: name, path: '', op: 'EQUAL', value: null }));
  return evaluate(expr, (a) => truth(byName.get(a.from)));
}

describe('the example with two ANDs into an OR', () => {
  const base = { ...doc(['T1', 'S1', 'S2'], ['T2', 'S2'], ['T3', 'S3'], ['T', 'X']) };
  const gate = (id: string, op: 'and' | 'or') => ({ id, op, pos: { x: 0, y: 0 } });
  let d: Doc = { ...base, gates: [gate('and1', 'and'), gate('and2', 'and'), gate('or', 'or')] };
  const wire = (from: string, to: string, check: any = null) => { d = connect(d, from, to, check).doc; };
  wire('T1.S2', 'and1', isIn); wire('T3.S3', 'and1', isIn);
  wire('T1.S1', 'and2', gives(4)); wire('T2.S2', 'and2', gives(5));
  wire('and1', 'or'); wire('and2', 'or'); wire('or', 'T.X');

  it('exports the expression the engine expects', () => {
    const states = (toDefinition(d).taskDefinitions as any[])[3].states;
    expect(states[0].condition.expression).toBe('( ( c1 && c2 ) || ( c3 && c4 ) )');
    expect(states[0].condition.atomicConditions[2]).toEqual({
      name: 'c3',
      stateOutput: {
        destinationTaskDefinitionName: 'T1', expectedValue: 4, comparisonOperator: 'EQUAL',
        dataReference: { stateOutput: { taskDefinitionName: 'T1', stateDefinitionName: 'S1', jsonPath: '$.o' } },
      },
    });
  });
});

describe('connecting', () => {
  it('lets a state have one wire in, and joins a second one with a gate', () => {
    let d = doc(['A', 'a'], ['B', 'b'], ['C', 'c'], ['T', 'x']);
    d = connect(d, 'A.a', 'T.x', isIn).doc;
    expect(needsJoin(d, 'B.b', 'T.x')).toBe(true);
    expect(() => connect(d, 'B.b', 'T.x', isIn)).toThrow();
    d = connect(d, 'B.b', 'T.x', isIn, 'and').doc;
    expect(incoming(d, 'T.x')).toHaveLength(1);
    expect(d.gates).toHaveLength(1);
    // A third one with the same answer goes into the gate that is already there.
    d = connect(d, 'C.c', 'T.x', isIn, 'and').doc;
    expect(d.gates).toHaveLength(1);
    expect(incoming(d, d.gates[0].id)).toHaveLength(3);
    expect(readCondition(d, 'T.x')).toMatchObject({ t: 'and', items: [{ from: 'A.a' }, { from: 'B.b' }, { from: 'C.c' }] });
  });

  it('gives a NOT gate one wire in and every gate one wire out', () => {
    let d: Doc = { ...doc(['A', 'a'], ['B', 'b'], ['T', 'x', 'y']), gates: [{ id: 'n', op: 'not', pos: { x: 0, y: 0 } }] };
    d = connect(d, 'A.a', 'n', isIn).doc;
    expect(needsJoin(d, 'B.b', 'n')).toBe(true);
    d = connect(d, 'n', 'T.x', null).doc;
    d = connect(d, 'n', 'T.y', null).doc;
    expect(d.wires.filter((w) => w.from === 'n').map((w) => w.to)).toEqual(['T.y']);
  });

  it('refuses loops between gates and impossible ends', () => {
    let d: Doc = { ...doc(['A', 'a']), gates: ['g1', 'g2', 'g3'].map((id) => ({ id, op: 'and' as const, pos: { x: 0, y: 0 } })) };
    d = connect(d, 'g1', 'g2', null).doc;
    d = connect(d, 'g2', 'g3', null).doc;
    expect(connectProblem(d, 'g3', 'g1')).toMatch(/loop/);
    expect(connectProblem(d, 'g1', 'g3')).toBeNull();
    expect(connectProblem(d, COMPLETED, 'A.a')).not.toBeNull();
    expect(connectProblem(d, 'A.a', 'A')).not.toBeNull();
  });

  it('deletes the wires of whatever is deleted', () => {
    let d = doc(['A', 'a'], ['B', 'b']);
    d = connect(d, 'A.a', 'B.b', isIn).doc;
    const after = remove(d, ['A']);
    expect(after.states.map((s) => s.id)).toEqual(['B.b']);
    expect(after.wires).toEqual([]);
    expect(after.start).toBeNull();
  });
});

describe('expressions', () => {
  const a = (name: string): Atom => ({ t: 'atom', kind: 'in', from: name, path: '', op: 'EQUAL', value: null });
  it('reads brackets without spaces, and precedence', () => {
    const e = parse('A||B&&!(C||D)', a);
    expect(e).toEqual({ t: 'or', items: [a('A'), { t: 'and', items: [a('B'), { t: 'not', item: { t: 'or', items: [a('C'), a('D')] } }] }] });
  });
  it('explains what is wrong', () => {
    expect(() => parse('A &&', a)).toThrow('ends too early');
    expect(() => parse('( A', a)).toThrow('closing bracket');
    expect(() => parse('A B', a)).toThrow('Unexpected "B"');
    expect(() => parse('X', () => undefined)).toThrow('no condition called "X"');
  });
});

describe('any condition', () => {
  const NAMES = ['A.a', 'B.b', 'C.c', 'D.d'];
  const atom = fc.record({ from: fc.constantFrom(...NAMES), kind: fc.constantFrom('in' as const, 'failed' as const) })
    .map((r): Atom => ({ t: 'atom', path: '', op: 'EQUAL', value: null, ...r }));
  const { expr } = fc.letrec<{ expr: Expr }>((tie) => ({
    expr: fc.oneof({ depthSize: 'small', withCrossShrink: true }, atom,
      fc.record({ t: fc.constantFrom('and' as const, 'or' as const), items: fc.array(tie('expr'), { minLength: 1, maxLength: 3 }) }),
      fc.record({ t: fc.constant('not' as const), item: tie('expr') })),
  }));
  const keys = NAMES.flatMap((n) => (['in', 'failed'] as const).map((kind) => atomKey({ t: 'atom', kind, from: n, path: '', op: 'EQUAL', value: null })));

  it('means the same as a tree, as wires, as JSON, and after opening that JSON again', async () => {
    await fc.assert(fc.property(expr, fc.array(fc.integer({ min: 0, max: 255 }), { minLength: 12, maxLength: 12 }), (e, rows) => {
      const base = doc(['A', 'a'], ['B', 'b'], ['C', 'c'], ['D', 'd'], ['T', 'x']);
      const drawn = writeCondition(base, 'T.x', e);
      for (const id of ['T.x', ...drawn.gates.filter((g) => g.op === 'not').map((g) => g.id)]) expect(incoming(drawn, id)).toHaveLength(1);
      const json = JSON.parse(JSON.stringify(toDefinition(drawn)));
      const again = JSON.parse(JSON.stringify(toDefinition(fromDefinition(json))));
      for (const row of rows) {
        const truth = (x: Atom) => ((row >> keys.indexOf(atomKey(x))) & 1) === 1;
        const jsonTruth = (x: any) => {
          const ref = x.stateIn ?? x.stateFailed;
          return truth({ t: 'atom', kind: x.stateIn ? 'in' : 'failed', from: `${ref.destinationTaskDefinitionName}.${ref.requiredStateDefinitionName}`, path: '', op: 'EQUAL', value: null });
        };
        const expected = evaluate(e, truth);
        expect(evaluate(readCondition(drawn, 'T.x')!, truth)).toBe(expected);
        expect(evaluateJson(json.taskDefinitions[4].states[0].condition, jsonTruth)).toBe(expected);
        expect(evaluateJson(again.taskDefinitions[4].states[0].condition, jsonTruth)).toBe(expected);
      }
    }), { numRuns: 300 });
  });

  it('never prints two NOTs in a row', async () => {
    await fc.assert(fc.property(expr, (e) => { expect(print(e, () => 'c')).not.toMatch(/! \( !|! !/); }), { numRuns: 2000 });
  });

  it('keeps the place of gates that stay when it is edited', () => {
    const base = doc(['A', 'a'], ['B', 'b'], ['T', 'x']);
    const first = writeCondition(base, 'T.x', { t: 'and', items: [{ t: 'atom', from: 'A.a', ...isIn }] });
    const moved = { ...first, gates: first.gates.map((g) => ({ ...g, pos: { x: 7, y: 9 } })) };
    const e = readCondition(moved, 'T.x') as Group;
    const edited = writeCondition(moved, 'T.x', { ...e, items: [...e.items, { t: 'atom', from: 'B.b', ...isIn }] });
    expect(edited.gates).toEqual(moved.gates);
    expect(edited.wires.length).toBe(3);
  });
});

describe('opening existing definitions', () => {
  it('opens the approval workflow and exports it with the same content', () => {
    const d = fromDefinition(approval as Json);
    expect(d.states.map((s) => s.name)).toEqual(['AskingApproval', 'Approved', 'Buying', 'Done']);
    expect(d.states.find((s) => s.id === d.start)?.name).toBe('AskingApproval');
    const out = toDefinition(d) as any;
    expect(out.taskDefinitions[0].authorizations).toEqual(approval.taskDefinitions[0].authorizations);
    expect(out.taskDefinitions[0].states[1].condition.atomicConditions[0].stateInput).toEqual((approval as any).taskDefinitions[0].states[1].condition.atomicConditions[0].stateInput);
    expect(out.workflowVariables).toEqual(approval.workflowVariables);
    expect(toDefinition(fromDefinition(out))).toEqual(out);
    expect(validate(d).filter((p) => p.level === 'error')).toEqual([]);
  });

  it('refuses what it cannot show, and says where', () => {
    const broken = structuredClone(approval) as any;
    broken.taskDefinitions[1].states[0].condition.atomicConditions[0].stateIn.requiredStateDefinitionName = 'Nope';
    expect(() => fromDefinition(broken)).toThrow('Buy / Buying refers to an unknown state "Approval / Nope"');
    expect(() => fromDefinition([] as Json)).toThrow();
    expect(() => fromDefinition({ hello: 1 })).toThrow('does not look like');
  });

  it('accepts snake_case names', () => {
    const snake = (v: any): any => (Array.isArray(v) ? v.map(snake) : v && typeof v === 'object'
      ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k.replace(/[A-Z]/g, (c) => `_${c.toLowerCase()}`), snake(x)])) : v);
    expect(toDefinition(fromDefinition(snake(approval)))).toEqual(toDefinition(fromDefinition(approval as Json)));
  });

  it('keeps scripts, mappings and comparisons of every kind', () => {
    const d = doc(['A', 'a'], ['B', 'b']);
    d.variables.push({ id: 'v', name: 'budget', type: 'INTEGER', defaultValue: 100, pos: { x: 0, y: 0 } });
    d.states[0].script = { name: 's', image: 'alpine', command: 'echo "hi"', version: 2, timeout: 30, maxRetries: 3, env: ['v'] };
    d.states[1].mappings = [
      { to: '$.x', from: { kind: 'constant', value: { deep: [1, null] } } }, { to: '$.y', from: { kind: 'output', state: 'A.a', path: '$.r.ok' } },
      { to: '$.z', from: { kind: 'variable', variable: 'v' } },
    ];
    const items: Expr[] = [
      { t: 'atom', kind: 'variable', from: 'v', path: '', op: 'GREATER_THAN', value: 5 }, { t: 'atom', kind: 'output', from: 'A.a', path: '$.r', op: 'EXISTS', value: null },
      { t: 'atom', kind: 'input', from: 'A.a', path: '$.r', op: 'NOT_EQUAL', value: 'x' }, { t: 'atom', kind: 'failed', from: 'A.a', path: '', op: 'EQUAL', value: null },
    ];
    const out = toDefinition(writeCondition(d, 'B.b', { t: 'or', items }));
    expect(toDefinition(fromDefinition(JSON.parse(JSON.stringify(out))))).toEqual(out);
  });
});

describe('problems', () => {
  const texts = (d: Doc) => validate(d).map((p) => p.text);
  it('are found where the user made them', () => {
    expect(texts(emptyDoc())).toContain('Add a task to begin');
    const d: Doc = { ...doc(['A', 'a', 'b']), gates: [{ id: 'g', op: 'and', pos: { x: 0, y: 0 } }], start: null };
    expect(texts(d)).toEqual(expect.arrayContaining([
      'Choose which state the workflow starts in', 'An AND gate has nothing going in', 'An AND gate leads nowhere', 'Nothing leads to "a"',
      'Nothing leads to "Workflow completed". It only counts as completed if every task ends in Done',
    ]));
    const wired = connect(doc(['A', 'a'], ['B', 'b']), 'A.a', 'B.b', { kind: 'output', path: '', op: 'EQUAL', value: '' }).doc;
    expect(texts(wired)).toEqual(expect.arrayContaining(['A wire needs a field to check', 'A wire has nothing to compare with']));
  });
});

describe('form fields', () => {
  it('turn into a schema and back', () => {
    const fields = [
      { name: 'ok', title: 'Approve?', type: 'yesno' as const, required: true, choices: [] },
      { name: 'why', title: '', type: 'choice' as const, required: false, choices: ['a', 'b'] },
    ];
    expect(toFields(fromFields(fields))).toEqual(fields);
    expect(toFields(EMPTY_SCHEMA)).toEqual([]);
  });
  it('are not offered for a schema they would lose part of', () => {
    expect(toFields('{"type":"object","properties":{"a":{"type":"string","minLength":3}}}')).toBeNull();
    expect(toFields('{"type":"object","additionalProperties":false}')).toBeNull();
    expect(toFields('nope')).toBeNull();
  });
});

describe('a wire', () => {
  it('goes around a state in its way, by the shorter side', () => {
    const d = doc(['A', 'a'], ['B', 'b'], ['C', 'c']);
    d.tasks.forEach((t, i) => { t.pos = { x: i * 400, y: 0 }; });
    const drawn = connect(d, 'A.a', 'C.c', isIn).doc;
    const at = middle(drawn, drawn.wires[0]);
    const b = absolute(drawn, 'B.b');
    expect(at.bent).toBe(true);
    expect(at.y < b.y || at.y > b.y + SIZE.state.h).toBe(true);
    const direct = connect(d, 'A.a', 'B.b', isIn).doc;
    expect(middle(direct, direct.wires[0]).bent).toBe(false);
  });

  it('a wire that goes back runs below what it passes, inside its task', () => {
    const doc = reviewExample();
    const id = (name: string) => doc.states.find((s) => s.name === name)!.id;
    const back = doc.wires.find((w) => w.from === id('Review') && w.to === id('Write'))!;
    const at = middle(doc, back);
    expect(at.back).toBe(true);
    for (const s of doc.states.filter((x) => ['Write', 'Review'].includes(x.name))) expect(at.y).toBeGreaterThan(absolute(doc, s.id).y + SIZE.state.h);
    expect(at.y + 14).toBeLessThan(doc.tasks[0].pos.y + taskSize(doc, doc.tasks[0]).h);
    expect(doc.wires.filter((w) => middle(doc, w).back)).toEqual([back]);
  });
});

describe('layout', () => {
  it('puts a gate before the state it leads to, in both examples', () => {
    for (const d of [approvalExample(), gatesExample()]) {
      for (const w of d.wires.filter((x) => x.kind === 'gate')) {
        expect(absolute(d, w.from).x + SIZE.gate.w, `${d.name}: ${w.to}`).toBeLessThan(absolute(d, w.to).x);
      }
    }
  });
  it('does not put boxes on top of each other', () => {
    const d = autoLayout(fromDefinition(approval as Json));
    const [a, b] = d.tasks;
    expect(b.pos.x).toBeGreaterThan(a.pos.x + 200);
    expect(d.ends[COMPLETED].x).toBeGreaterThan(b.pos.x + 200);
    const [s1, s2] = d.states;
    expect(s2.pos.x).toBeGreaterThan(s1.pos.x + 180);
  });
});

describe('a place where the workflow would get stuck', () => {
  const texts = (d: Doc) => validate(d).map((p) => p.text);
  const without = (d: Doc, keep: (w: Doc['wires'][number]) => boolean): Doc => ({ ...d, wires: d.wires.filter(keep) });
  const ask = 's:Approval.Ask manager';

  it('is not found in the examples', () => {
    expect(texts(approvalExample())).toEqual([]);
  });
  it('is a state that nothing follows', () => {
    const d = without(approvalExample(), (w) => w.from !== ask);
    expect(texts(d)).toContain('Nothing happens after "Ask manager". A run that gets there stops');
  });
  it('is an answer that nothing follows', () => {
    const d = without(approvalExample(), (w) => !(w.from === ask && w.value === false));
    expect(texts(d)).toContain('Nothing happens after "Ask manager" when the answer to "Approve this purchase?" is no');
  });
  it('is not reported when a NOT gate or "anything else" takes the other answers', () => {
    const d = approvalExample();
    const no = d.wires.find((w) => w.from === ask && w.value === false)!;
    const other: Doc = { ...d, wires: d.wires.map((w) => (w === no ? { ...w, op: 'NOT_EQUAL', value: true } : w)) };
    expect(texts(other)).toEqual([]);
    const gate: Doc = { ...d, gates: [...d.gates, { id: 'n', op: 'not', pos: { x: 0, y: 0 } }],
      wires: [...d.wires.filter((w) => w !== no), { ...no, id: 'a', to: 'n', value: true }, { ...no, id: 'b', from: 'n', kind: 'gate' }] };
    expect(texts(gate)).toEqual([]);
  });
  it('is a Done state that does not lead to the end', () => {
    const d = without(approvalExample(), (w) => w.from !== 's:Approval.Declined');
    expect(texts(d)).toContain('Nothing happens after "Declined". If nothing else is going on then, the run stops');
  });
  it('is a script whose success nothing follows', () => {
    const d = without(approvalExample(), (w) => !(w.from === 's:Order.Place order' && w.kind === 'output'));
    expect(texts(d)).toContain('Nothing happens after the script of "Place order" succeeds');
  });
});

describe('a drawing kept with its definition', () => {
  it('is opened again as it was, but not when it says something else than what runs', () => {
    const d = approvalExample();
    d.tasks[0] = { ...d.tasks[0], pos: { x: 777, y: 55 } };
    const source = { ...toDefinition(d), drawing: JSON.stringify(d) };
    expect(openSource(JSON.stringify(source)).tasks[0].pos).toEqual({ x: 777, y: 55 });

    const other = { ...source, name: 'Something else' };
    const opened = openSource(JSON.stringify(other));
    expect(opened.name).toBe('Something else');
    expect(opened.tasks[0].pos).not.toEqual({ x: 777, y: 55 });
  });
});

describe('copying', () => {
  const names = (doc: Doc) => doc.tasks.map((t) => `${t.name}: ${doc.states.filter((s) => s.task === t.id).map((s) => s.name).join(', ')}`);

  it('a task comes with everything in it, wired the same, and the result can be published', () => {
    const doc = approvalExample();
    const order = doc.tasks.find((t) => t.name === 'Order')!;
    const { doc: twice, ids } = paste(doc, copy(doc, [order.id]));
    expect(names(twice)).toEqual([...names(doc), names(doc)[1].replace('Order:', 'Order 2:')]);
    expect(ids).toHaveLength(1);
    const inside = new Set(twice.states.filter((s) => s.task === ids[0]).map((s) => s.id));
    const within = (d: Doc, set: Set<string>) => d.wires.filter((w) => set.has(w.from) && set.has(w.to)).length;
    expect(within(twice, inside)).toBe(within(doc, new Set(doc.states.filter((s) => s.task === order.id).map((s) => s.id))));
    expect(validate(twice).filter((p) => p.level === 'error')).toEqual([]);
    expect(() => toDefinition(twice)).not.toThrow();
    expect(new Set([...twice.tasks, ...twice.states, ...twice.gates, ...twice.wires].map((x) => x.id)).size).toBe(twice.tasks.length + twice.states.length + twice.gates.length + twice.wires.length);
  });

  it('a state pasted into another workflow gets a task, and loses data that is not there', () => {
    const doc = approvalExample();
    const state = { ...doc.states[1], mappings: [{ to: '$.a', from: { kind: 'input' as const, state: doc.states[0].id, path: '$.approved' } }, { to: '$.b', from: { kind: 'constant' as const, value: 1 } }] };
    const from = { ...doc, states: doc.states.map((s) => (s.id === state.id ? state : s)) };
    const { doc: other } = paste(emptyDoc(), copy(from, [state.id]));
    expect(other.tasks).toHaveLength(1);
    expect(other.states[0].mappings.map((m) => m.to)).toEqual(['$.b']);
    expect(other.start).toBe(other.states[0].id);
  });
});
