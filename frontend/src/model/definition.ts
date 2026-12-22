import { atomKey, atoms, parse, print, type Atom, type Expr } from './condition';
import { readCondition, writeCondition } from './graph';
import {
  COMPLETED, EMPTY_SCHEMA, FAILED, emptyDoc, newId,
  type Doc, type Grant, type InternalState, type Json, type Mapping, type Op, type Script, type Source, type State, type VariableType,
} from './types';

/** The JSON that Orka's "create workflow definition" endpoint takes. */
export type Definition = { [key: string]: Json };

// ---- document -> definition ----

export function toDefinition(doc: Doc): Definition {
  const start = doc.states.find((s) => s.id === doc.start);
  if (!start) throw new Error('Choose where the workflow starts');
  const stateRef = (id: string) => {
    const state = doc.states.find((s) => s.id === id);
    if (!state) throw new Error('A condition or mapping points to a state that no longer exists');
    return { task: doc.tasks.find((t) => t.id === state.task)!.name, state: state.name };
  };
  const variableName = (id: string) => {
    const variable = doc.variables.find((v) => v.id === id);
    if (!variable) throw new Error('A condition or mapping points to a variable that no longer exists');
    return variable.name;
  };
  const dataRef = (kind: 'input' | 'output', id: string, path: string): Definition => {
    const ref = stateRef(id);
    return { [kind === 'input' ? 'stateInput' : 'stateOutput']: { taskDefinitionName: ref.task, stateDefinitionName: ref.state, jsonPath: path } };
  };
  const atomJson = (atom: Atom, name: string): Definition => {
    const expected = { expectedValue: atom.op === 'EXISTS' ? null : atom.value, comparisonOperator: atom.op };
    if (atom.kind === 'variable') return { name, workflowVariable: { workflowVariableName: variableName(atom.from), ...expected } };
    const ref = stateRef(atom.from);
    if (atom.kind === 'in' || atom.kind === 'failed') {
      return { name, [atom.kind === 'in' ? 'stateIn' : 'stateFailed']: { destinationTaskDefinitionName: ref.task, requiredStateDefinitionName: ref.state } };
    }
    return {
      name,
      [atom.kind === 'input' ? 'stateInput' : 'stateOutput']: {
        destinationTaskDefinitionName: ref.task, ...expected, dataReference: dataRef(atom.kind, atom.from, atom.path),
      },
    };
  };
  const condition = (target: string, conditionName: string): Definition => {
    const expr = readCondition(doc, target);
    if (!expr) return { conditionName, expression: '' };
    const { names, list } = nameAtoms(expr);
    return { conditionName, expression: print(expr, (a) => names.get(atomKey(a))!), atomicConditions: list.map((a) => atomJson(a, names.get(atomKey(a))!)) };
  };
  const mapping = (m: Mapping): Definition => ({
    destinationPath: m.to,
    dataReference: m.from.kind === 'constant' ? { constant: { value: m.from.value } }
      : m.from.kind === 'variable' ? { workflowVariable: { variableName: variableName(m.from.variable) } }
        : dataRef(m.from.kind, m.from.state, m.from.path),
  });
  const script = (s: Script): Definition => ({
    scriptName: s.name, dockerImage: s.image, version: s.version, entryCommand: s.command, timeout: s.timeout, maxRetries: s.maxRetries,
    environmentVariables: s.env.map((id) => ({ name: variableName(id) })),
    ...(s.secrets?.length ? { secrets: s.secrets } : {}),
  });
  const grants = (list: Grant[]): Json => list.map((g) => ({ username: g.username, authorization: g.role }));

  return {
    name: doc.name, description: doc.description, version: doc.version,
    startTaskDefinitionName: stateRef(start.id).task, startStateDefinitionName: start.name,
    authorizations: grants(doc.grants),
    workflowVariables: doc.variables.map((v) => ({ name: v.name, variableType: v.type, defaultValue: v.defaultValue })),
    taskDefinitions: doc.tasks.map((task) => ({
      name: task.name, description: task.description, authorizations: grants(task.grants),
      states: doc.states.filter((s) => s.task === task.id).map((s): Definition => ({
        name: s.name, priority: s.priority, internalState: s.internal, condition: condition(s.id, s.name),
        inputDefinition: { jsonSchema: s.inputSchema, inputBindings: s.mappings.map(mapping) },
        outputDefinition: { jsonSchema: s.outputSchema },
        ...(s.script ? { scriptDefinition: script(s.script) } : {}),
        ...(s.answerWithin ? { answerWithin: s.answerWithin } : {}),
      })),
    })),
    completedCondition: condition(COMPLETED, 'completed'),
    failedCondition: condition(FAILED, 'failed'),
    runningCondition: { conditionName: 'running', expression: '' },
  };
}

/** Names the different checks in a condition c1, c2, ...; the same check twice shares a name. */
export function nameAtoms(expr: Expr): { names: Map<string, string>; list: Atom[] } {
  const names = new Map<string, string>();
  const list: Atom[] = [];
  for (const atom of atoms(expr)) {
    const key = atomKey(atom);
    if (names.has(key)) continue;
    names.set(key, `c${names.size + 1}`);
    list.push(atom);
  }
  return { names, list };
}

// ---- definition -> document ----

const INTERNAL: InternalState[] = ['CREATED', 'RUNNING', 'WAITING_FOR_INPUT', 'COMPLETED', 'ABORTED'];
const OPS: Op[] = ['EQUAL', 'NOT_EQUAL', 'GREATER_THAN', 'GREATER_THAN_EQUAL', 'LESS_THAN', 'LESS_THAN_EQUAL', 'EXISTS'];
const VARIABLE_TYPES: VariableType[] = ['STRING', 'INTEGER', 'BOOLEAN', 'ENUM', 'JSON'];

/** Reads fields by their camelCase or snake_case name; protobuf JSON allows both. */
class Reader {
  constructor(private readonly value: { [key: string]: Json }, private readonly where: string) {}
  static of(value: Json | undefined, where: string): Reader {
    if (value === undefined || value === null) return new Reader({}, where);
    if (typeof value !== 'object' || Array.isArray(value)) throw new Error(`${where} should be an object`);
    return new Reader(value, where);
  }
  raw(name: string): Json | undefined {
    return this.value[name] ?? this.value[name.replace(/[A-Z]/g, (c) => `_${c.toLowerCase()}`)];
  }
  has(name: string): boolean { return this.raw(name) !== undefined; }
  text(name: string): string {
    const v = this.raw(name) ?? '';
    if (typeof v !== 'string') throw new Error(`${this.where}: "${name}" should be text`);
    return v;
  }
  number(name: string): number {
    const v = Number(this.raw(name) ?? 0);
    if (!Number.isInteger(v)) throw new Error(`${this.where}: "${name}" should be a whole number`);
    return v;
  }
  oneOf<T extends string>(name: string, allowed: T[]): T {
    const v = this.raw(name);
    if (!allowed.includes(v as T)) throw new Error(`${this.where}: "${name}" should be one of ${allowed.join(', ')}`);
    return v as T;
  }
  child(name: string): Reader { return Reader.of(this.raw(name), `${this.where} / ${name}`); }
  texts(name: string): string[] {
    const items = this.raw(name);
    return Array.isArray(items) ? items.filter((x) => typeof x === 'string') : [];
  }
  list(name: string): Reader[] {
    const v = this.raw(name) ?? [];
    if (!Array.isArray(v)) throw new Error(`${this.where}: "${name}" should be a list`);
    return v.map((item, i) => Reader.of(item, `${this.where} / ${name} ${i + 1}`));
  }
}

/** Opens a definition. Throws, naming the place, when something cannot be shown exactly. Positions are left at zero. */
export function fromDefinition(json: Json): Doc {
  const root = Reader.of(json, 'Workflow');
  let doc: Doc = { ...emptyDoc(), name: root.text('name'), description: root.text('description'), version: root.number('version') || 1, grants: grantsOf(root) };
  if (!doc.name && !root.has('taskDefinitions')) throw new Error('This does not look like a workflow definition');

  doc.variables = root.list('workflowVariables').map((v) => ({
    id: newId('v'), name: v.text('name'), type: v.oneOf('variableType', VARIABLE_TYPES), defaultValue: v.raw('defaultValue') ?? null, pos: { x: 0, y: 0 },
  }));
  const variable = (name: string, where: string) => {
    const found = doc.variables.find((v) => v.name === name);
    if (!found) throw new Error(`${where} refers to an unknown variable "${name}"`);
    return found.id;
  };

  const pending: { target: string; condition: Reader; where: string }[] = [];
  const mappings: { state: State; list: Reader[] }[] = [];
  for (const t of root.list('taskDefinitions')) {
    const task = { id: newId('t'), name: t.text('name'), description: t.text('description'), pos: { x: 0, y: 0 }, grants: grantsOf(t) };
    if (doc.tasks.some((other) => other.name === task.name)) throw new Error(`There are two tasks called "${task.name}"`);
    doc.tasks.push(task);
    for (const s of t.list('states')) {
      const where = `${task.name} / ${s.text('name')}`;
      if (doc.states.some((other) => other.task === task.id && other.name === s.text('name'))) throw new Error(`There are two states called "${where}"`);
      const sd = s.child('scriptDefinition');
      const state: State = {
        id: newId('s'), task: task.id, name: s.text('name'), internal: s.oneOf('internalState', INTERNAL), priority: s.number('priority'), pos: { x: 0, y: 0 },
        inputSchema: s.child('inputDefinition').text('jsonSchema') || EMPTY_SCHEMA, outputSchema: s.child('outputDefinition').text('jsonSchema') || EMPTY_SCHEMA,
        mappings: [],
        ...(s.number('answerWithin') > 0 ? { answerWithin: s.number('answerWithin') } : {}),
        script: s.has('scriptDefinition') ? {
          name: sd.text('scriptName'), image: sd.text('dockerImage'), command: sd.text('entryCommand'), version: sd.number('version'),
          timeout: sd.number('timeout'), maxRetries: sd.number('maxRetries'),
          env: sd.list('environmentVariables').map((e) => variable(e.text('name'), where)),
          ...(sd.texts('secrets').length > 0 ? { secrets: sd.texts('secrets') } : {}),
        } : null,
      };
      doc.states.push(state);
      pending.push({ target: state.id, condition: s.child('condition'), where });
      mappings.push({ state, list: s.child('inputDefinition').list('inputBindings') });
    }
  }
  pending.push({ target: COMPLETED, condition: root.child('completedCondition'), where: 'Workflow completed' });
  pending.push({ target: FAILED, condition: root.child('failedCondition'), where: 'Workflow failed' });

  const stateId = (taskName: string, stateName: string, where: string) => {
    const task = doc.tasks.find((t) => t.name === taskName);
    const found = doc.states.find((s) => s.task === task?.id && s.name === stateName);
    if (!found) throw new Error(`${where} refers to an unknown state "${taskName} / ${stateName}"`);
    return found.id;
  };
  doc.start = stateId(root.text('startTaskDefinitionName'), root.text('startStateDefinitionName'), 'The start');

  for (const { state, list } of mappings) {
    const where = `The data mapping of "${state.name}"`;
    state.mappings = list.map((b) => ({ to: b.text('destinationPath'), from: sourceOf(b.child('dataReference'), where, stateId, variable) }));
  }

  for (const { target, condition, where } of pending) {
    const byName = new Map<string, Atom>();
    for (const a of condition.list('atomicConditions')) {
      const name = a.text('name');
      const ref = (key: string): Atom => {
        const c = a.child(key);
        return { t: 'atom', kind: key === 'stateIn' ? 'in' : 'failed', from: stateId(c.text('destinationTaskDefinitionName'), c.text('requiredStateDefinitionName'), where), path: '', op: 'EQUAL', value: null };
      };
      const compared = (key: string): Pick<Atom, 'op' | 'value'> => {
        const op = a.child(key).oneOf('comparisonOperator', OPS);
        return { op, value: op === 'EXISTS' ? null : a.child(key).raw('expectedValue') ?? null };
      };
      if (a.has('stateIn')) byName.set(name, ref('stateIn'));
      else if (a.has('stateFailed')) byName.set(name, ref('stateFailed'));
      else if (a.has('workflowVariable')) {
        byName.set(name, { t: 'atom', kind: 'variable', from: variable(a.child('workflowVariable').text('workflowVariableName'), where), path: '', ...compared('workflowVariable') });
      } else if (a.has('stateInput') || a.has('stateOutput')) {
        const key = a.has('stateInput') ? 'stateInput' : 'stateOutput';
        const source = a.child(key).child('dataReference').child(key);
        byName.set(name, {
          t: 'atom', kind: key === 'stateInput' ? 'input' : 'output', path: source.text('jsonPath'),
          from: stateId(source.text('taskDefinitionName'), source.text('stateDefinitionName'), where), ...compared(key),
        });
      } else throw new Error(`${where}: the condition "${name}" is of an unknown type`);
    }
    // The server ignores the expression when there is nothing to check.
    if (byName.size === 0) continue;
    try {
      doc = writeCondition(doc, target, parse(condition.text('expression'), (name) => byName.get(name)));
    } catch (e) { throw new Error(`${where}: ${(e as Error).message}`); }
  }
  return doc;
}

function grantsOf(reader: Reader): Grant[] {
  return reader.list('authorizations').map((g) => ({ username: g.text('username'), role: g.text('authorization') }));
}

function sourceOf(ref: Reader, where: string, stateId: (t: string, s: string, w: string) => string, variable: (n: string, w: string) => string): Source {
  if (ref.has('constant')) return { kind: 'constant', value: ref.child('constant').raw('value') ?? null };
  if (ref.has('workflowVariable')) return { kind: 'variable', variable: variable(ref.child('workflowVariable').text('variableName'), where) };
  for (const kind of ['input', 'output'] as const) {
    const key = kind === 'input' ? 'stateInput' : 'stateOutput';
    if (ref.has(key)) {
      const r = ref.child(key);
      return { kind, state: stateId(r.text('taskDefinitionName'), r.text('stateDefinitionName'), where), path: r.text('jsonPath') };
    }
  }
  throw new Error(`${where} has no source`);
}
