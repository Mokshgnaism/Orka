import { toDefinition } from './definition';
import type { Doc, Json } from './types';

type Item = { [key: string]: Json };
const same = (a: Json | undefined, b: Json | undefined) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
const items = (value: Json | undefined) => (value ?? []) as Item[];
const upper = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);
const list = (words: string[]) => (words.length < 2 ? words.join('') : `${words.slice(0, -1).join(', ')} and ${words.at(-1)}`);

/** Goes through two lists by name: what is new, what is gone, and what both have. */
function compare(before: Json | undefined, after: Json | undefined, what: string, say: string[], both: (a: Item, b: Item, name: string) => void) {
  const [old, now] = [items(before), items(after)];
  for (const b of now) {
    const a = old.find((x) => x.name === b.name);
    if (a) both(a, b, `${what} “${b.name}”`); else say.push(`Added the ${what} “${b.name}”`);
  }
  for (const a of old) if (!now.some((x) => x.name === a.name)) say.push(`Removed the ${what} “${a.name}”`);
}

/** What is different in the later version of a workflow, a line for each thing. How it is drawn does not count. */
export function changes(before: Doc, after: Doc): string[] {
  const [a, b] = [toDefinition(before), toDefinition(after)];
  const say: string[] = [];
  if (!same(a.description, b.description)) say.push('Description');
  if (!same([a.startTaskDefinitionName, a.startStateDefinitionName], [b.startTaskDefinitionName, b.startStateDefinitionName])) say.push(`It now starts at “${b.startStateDefinitionName}” of “${b.startTaskDefinitionName}”`);
  compare(a.workflowVariables, b.workflowVariables, 'variable', say, (x, y, name) => { if (!same(x, y)) say.push(upper(name)); });
  compare(a.taskDefinitions, b.taskDefinitions, 'task', say, (x, y) => {
    const about = [...(same(x.description, y.description) ? [] : ['description']), ...(same(x.authorizations, y.authorizations) ? [] : ['people'])];
    if (about.length) say.push(`${upper(list(about))} of “${y.name}”`);
    compare(x.states, y.states, 'state', say, (s, t) => {
      const inputs = (d: Item) => d.inputDefinition as Item;
      const parts = [
        ...(same(s.internalState, t.internalState) ? [] : ['kind']),
        ...(same(s.condition, t.condition) ? [] : ['condition']),
        ...(same(inputs(s).jsonSchema, inputs(t).jsonSchema) ? [] : [t.internalState === 'WAITING_FOR_INPUT' ? 'questions' : 'input']),
        ...(same(inputs(s).inputBindings, inputs(t).inputBindings) ? [] : ['data handed to it']),
        ...(same(s.scriptDefinition, t.scriptDefinition) ? [] : ['script']),
        ...(same(s.outputDefinition, t.outputDefinition) ? [] : ['output']),
        ...(same(s.answerWithin, t.answerWithin) ? [] : ['time limit']),
        ...(same(s.priority, t.priority) ? [] : ['priority']),
      ];
      if (parts.length) say.push(`${upper(list(parts))} of “${t.name}” in “${y.name}”`);
    });
  });
  if (!same(a.completedCondition, b.completedCondition)) say.push('When a run counts as completed');
  if (!same(a.failedCondition, b.failedCondition)) say.push('When a run counts as failed');
  return say;
}
