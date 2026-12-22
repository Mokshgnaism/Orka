import { incoming } from './graph';
import { parseSchema, propertiesOf, toFields } from './schema';
import { COMPLETED, kindOf, type Doc, type Json, type State, type VariableType, type Wire } from './types';

/** `error` stops publishing; `warning` is probably a mistake. `target` is the node or wire to show. */
export interface Problem { level: 'error' | 'warning'; text: string; target?: string }

const PATH = /^\$(\.[^.\s]+)+$/;
export const validPath = (path: string): boolean => PATH.test(path);

export function matchesType(type: VariableType, value: Json): boolean {
  if (type === 'INTEGER') return Number.isInteger(value);
  if (type === 'BOOLEAN') return typeof value === 'boolean';
  return type === 'JSON' || typeof value === 'string';
}

export function validate(doc: Doc): Problem[] {
  const problems: Problem[] = [];
  const error = (text: string, target?: string) => problems.push({ level: 'error', text, target });
  const warn = (text: string, target?: string) => problems.push({ level: 'warning', text, target });
  const stateIds = new Set(doc.states.map((s) => s.id));
  const variableIds = new Set(doc.variables.map((v) => v.id));

  if (!doc.name.trim()) error('Give the workflow a name');
  if (doc.tasks.length === 0) { error('Add a task to begin'); return problems; }
  if (doc.states.length === 0) error('Add what happens in the task');
  else if (!doc.start) error('Choose which state the workflow starts in');

  duplicates(doc.tasks).forEach((t) => error(`Two tasks are called "${t.name}"`, t.id));
  duplicates(doc.variables).forEach((v) => error(`Two variables are called "${v.name}"`, v.id));
  for (const task of doc.tasks) {
    const inside = doc.states.filter((s) => s.task === task.id);
    if (!task.name.trim()) error('A task has no name', task.id);
    if (inside.length === 0) warn(`"${task.name}" has no states yet`, task.id);
    duplicates(inside).forEach((s) => error(`"${task.name}" has two states called "${s.name}"`, s.id));
    if (task.grants.some((g) => !g.username.trim())) error(`Someone in "${task.name}" has no username`, task.id);
  }
  if (doc.grants.some((g) => !g.username.trim())) error('Someone with access to the workflow has no username');

  for (const v of doc.variables) {
    if (!v.name.trim()) error('A variable has no name', v.id);
    if (!matchesType(v.type, v.defaultValue)) error(`The starting value of "${v.name}" does not fit its type`, v.id);
  }

  for (const s of doc.states) {
    if (!s.name.trim()) error('A state has no name', s.id);
    if (!parseSchema(s.inputSchema)) error(`The input schema of "${s.name}" is not valid JSON`, s.id);
    if (!parseSchema(s.outputSchema)) error(`The output schema of "${s.name}" is not valid JSON`, s.id);
    if (kindOf(s) === 'person' && parseSchema(s.inputSchema) && propertiesOf(s.inputSchema).length === 0) warn(`"${s.name}" asks a person but has no form fields`, s.id);
    if (s.id !== doc.start && incoming(doc, s.id).length === 0) warn(`Nothing leads to "${s.name}"`, s.id);
    if (s.script) {
      if (!s.script.image.trim()) error(`The script of "${s.name}" needs a Docker image`, s.id);
      if (!s.script.command.trim()) error(`The script of "${s.name}" has no command`, s.id);
      if (!(s.script.maxRetries >= 0 && s.script.maxRetries <= 100)) error(`Retries of "${s.name}" must be between 0 and 100`, s.id);
      if (!(s.script.timeout >= 0)) error(`The time limit of "${s.name}" cannot be negative`, s.id);
      const both = s.script.secrets?.find((name) => doc.variables.some((v) => s.script!.env.includes(v.id) && v.name === name));
      if (both) error(`The script of "${s.name}" uses both a secret and a variable called "${both}"`, s.id);
      if (s.script.env.some((id) => !variableIds.has(id))) error(`The script of "${s.name}" uses a deleted variable`, s.id);
    }
    for (const m of s.mappings) {
      if (!validPath(m.to)) error(`A data mapping of "${s.name}" has no field to fill`, s.id);
      if (m.from.kind === 'variable' && !variableIds.has(m.from.variable)) error(`A data mapping of "${s.name}" needs a variable`, s.id);
      if ((m.from.kind === 'input' || m.from.kind === 'output')) {
        if (!stateIds.has(m.from.state)) error(`A data mapping of "${s.name}" needs a state to read from`, s.id);
        else if (!validPath(m.from.path)) error(`A data mapping of "${s.name}" needs a field to read`, s.id);
      }
    }
  }

  for (const g of doc.gates) {
    const inputs = incoming(doc, g.id).length;
    const name = g.op.toUpperCase();
    if (inputs === 0) error(`${g.op === 'or' ? 'An' : g.op === 'and' ? 'An' : 'A'} ${name} gate has nothing going in`, g.id);
    else if (inputs === 1 && g.op !== 'not') warn(`An ${name} gate has only one wire going in`, g.id);
    if (!doc.wires.some((w) => w.from === g.id)) error(`${g.op === 'not' ? 'A' : 'An'} ${name} gate leads nowhere`, g.id);
  }

  for (const w of doc.wires) {
    if ((w.kind === 'input' || w.kind === 'output') && !validPath(w.path)) error('A wire needs a field to check', w.id);
    if (w.kind === 'input' || w.kind === 'output' || w.kind === 'variable') {
      if (w.op !== 'EXISTS' && (w.value === null || w.value === '')) error('A wire has nothing to compare with', w.id);
      if (/THAN/.test(w.op) && typeof w.value !== 'number') error('More than and less than need a number', w.id);
    }
    if (w.kind === 'failed') {
      const source = doc.states.find((s) => s.id === w.from);
      if (source && kindOf(source) === 'person') { if (!source.answerWithin) warn(`"${source.name}" has no time limit, so it never runs out of time`, w.id); }
      else if (source && !source.script) warn(`"${source.name}" has no script, so it can never fail`, w.id);
    }
  }
  for (const s of doc.states) deadEnds(doc, s).forEach((text) => warn(text, s.id));
  if (doc.states.length > 0 && incoming(doc, COMPLETED).length === 0) warn('Nothing leads to "Workflow completed". It only counts as completed if every task ends in Done', COMPLETED);
  return problems.sort((a, b) => Number(a.level === 'warning') - Number(b.level === 'warning'));
}

/** Ways to leave a state that no wire covers. Orka stops a run that gets stuck there. */
function deadEnds(doc: Doc, state: State): string[] {
  const kind = kindOf(state);
  const all = doc.wires.filter((w) => w.from === state.id);
  // A wire for when nobody answers says nothing about the answers.
  const out = kind === 'person' ? all.filter((w) => w.kind !== 'failed') : all;
  if (kind === 'done' || kind === 'cancelled') {
    return out.length === 0 && incoming(doc, COMPLETED).length > 0 ? [`Nothing happens after "${state.name}". If nothing else is going on then, the run stops`] : [];
  }
  const late = kind === 'person' && state.answerWithin && all.length === out.length ? [`Nothing happens when nobody answers "${state.name}" in time. The run stops then`] : [];
  if (out.length === 0) return [`Nothing happens after "${state.name}". A run that gets there stops`];
  if (kind === 'script' && out.every((w) => w.kind === 'failed')) return [`Nothing happens after the script of "${state.name}" succeeds`];
  if (kind !== 'person') return [];
  return [...late, ...unanswered(doc, state, out)];
}

function unanswered(doc: Doc, state: State, out: Wire[]): string[] {

  // Only when every wire looks at the same question is it certain which answers are left over.
  const field = out[0].kind === 'input' ? out[0].path : null;
  if (!field || out.some((w) => w.kind !== 'input' || w.path !== field || leadsToNot(doc, w.to))) return [];
  const question = toFields(state.inputSchema)?.find((f) => `$.${f.name}` === field);
  const answers: Json[] = question?.type === 'yesno' ? [true, false] : question?.type === 'choice' ? question.choices : [];
  const covers = (answer: Json) => out.some((w) => w.op === 'EXISTS' || (w.op === 'EQUAL' && w.value === answer) || (w.op === 'NOT_EQUAL' && w.value !== answer));
  const left = answers.filter((a) => !covers(a)).map((a) => (a === true ? 'yes' : a === false ? 'no' : `"${String(a)}"`));
  return left.length > 0 ? [`Nothing happens after "${state.name}" when the answer to "${question!.title || question!.name}" is ${left.join(' or ')}`] : [];
}

function leadsToNot(doc: Doc, id: string): boolean {
  const gate = doc.gates.find((g) => g.id === id);
  return !!gate && (gate.op === 'not' || doc.wires.some((w) => w.from === id && leadsToNot(doc, w.to)));
}

function duplicates<T extends { name: string }>(items: T[]): T[] {
  return items.filter((item, i) => item.name.trim() !== '' && items.findIndex((other) => other.name === item.name) < i);
}
