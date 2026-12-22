import type { Atom, Expr } from './model/condition';
import { writeCondition } from './model/graph';
import { autoLayout } from './model/layout';
import { fromFields, type Field } from './model/schema';
import { COMPLETED, EMPTY_SCHEMA, FAILED, emptyDoc, type Doc, type InternalState, type Script } from './model/types';

const at = { x: 0, y: 0 };
const field = (name: string, title: string, type: Field['type'], required = true): Field => ({ name, title, type, required, choices: [] });

function build(name: string, tasks: Record<string, Record<string, { internal: InternalState; form?: Field[]; results?: Field[]; script?: Script }>>): Doc {
  const doc: Doc = { ...emptyDoc(), name };
  for (const [taskName, states] of Object.entries(tasks)) {
    doc.tasks.push({ id: `t:${taskName}`, name: taskName, description: '', pos: at, grants: [] });
    for (const [stateName, s] of Object.entries(states)) {
      doc.states.push({
        id: `s:${taskName}.${stateName}`, task: `t:${taskName}`, name: stateName, internal: s.internal, priority: 1, pos: at,
        inputSchema: s.form ? fromFields(s.form) : EMPTY_SCHEMA, outputSchema: s.results ? fromFields(s.results) : EMPTY_SCHEMA,
        mappings: [], script: s.script ?? null,
      });
    }
  }
  doc.start = doc.states[0].id;
  return doc;
}
const wire = (kind: Atom['kind'], from: string, path = '', op: Atom['op'] = 'EQUAL', value: Atom['value'] = null): Atom => ({ t: 'atom', kind, from: `s:${from}`, path, op, value });
function finish(doc: Doc, conditions: [string, Expr][]): Doc {
  return autoLayout(conditions.reduce((d, [target, expr]) => writeCondition(d, target, expr), doc));
}

export function approvalExample(): Doc {
  const doc = build('Purchase approval', {
    Approval: {
      'Ask manager': { internal: 'WAITING_FOR_INPUT', form: [field('approved', 'Approve this purchase?', 'yesno'), field('note', 'Note', 'text', false)] },
      Approved: { internal: 'COMPLETED' }, Declined: { internal: 'COMPLETED' },
    },
    Order: {
      'Place order': {
        internal: 'RUNNING', results: [field('ordered', 'Ordered', 'yesno')],
        script: { name: 'place-order', image: 'alpine:3.20', command: 'echo \'{"ordered":true}\' > /orka/output.json', version: 1, timeout: 60, maxRetries: 2, env: [] },
      },
      Ordered: { internal: 'COMPLETED' }, 'Order by hand': { internal: 'WAITING_FOR_INPUT', form: [field('done', 'Have you placed the order?', 'yesno')] },
    },
  });
  return finish(doc, [
    ['s:Approval.Approved', wire('input', 'Approval.Ask manager', '$.approved', 'EQUAL', true)],
    ['s:Approval.Declined', wire('input', 'Approval.Ask manager', '$.approved', 'EQUAL', false)],
    ['s:Order.Place order', wire('in', 'Approval.Approved')],
    ['s:Order.Order by hand', wire('failed', 'Order.Place order')],
    ['s:Order.Ordered', { t: 'or', items: [wire('output', 'Order.Place order', '$.ordered', 'EQUAL', true), wire('input', 'Order.Order by hand', '$.done', 'EQUAL', true)] }],
    [COMPLETED, { t: 'or', items: [wire('in', 'Order.Ordered'), wire('in', 'Approval.Declined')] }],
    [FAILED, wire('input', 'Order.Order by hand', '$.done', 'EQUAL', false)],
  ]);
}

/** Two ANDs into an OR, the pattern for "this and this, or that and that". */
export function gatesExample(): Doc {
  const ask = (name: string, title: string): { internal: InternalState; form: Field[] } => ({ internal: 'WAITING_FOR_INPUT', form: [field(name, title, 'integer')] });
  const doc = build('Two ways to go ahead', {
    Request: { Ask: { internal: 'WAITING_FOR_INPUT', form: [field('ready', 'Ready to start?', 'yesno')] }, Sent: { internal: 'COMPLETED' } },
    Legal: { Review: ask('score', 'Legal score from 1 to 5'), Cleared: { internal: 'COMPLETED' } },
    Finance: { Review: ask('score', 'Finance score from 1 to 5'), Cleared: { internal: 'COMPLETED' } },
    Launch: { 'Go ahead': { internal: 'COMPLETED' } },
  });
  return finish(doc, [
    ['s:Request.Sent', wire('input', 'Request.Ask', '$.ready', 'EQUAL', true)],
    ['s:Legal.Review', wire('in', 'Request.Sent')], ['s:Finance.Review', wire('in', 'Request.Sent')],
    ['s:Legal.Cleared', wire('input', 'Legal.Review', '$.score', 'GREATER_THAN_EQUAL', 3)],
    ['s:Finance.Cleared', wire('input', 'Finance.Review', '$.score', 'GREATER_THAN_EQUAL', 3)],
    ['s:Launch.Go ahead', {
      t: 'or', items: [
        { t: 'and', items: [wire('in', 'Legal.Cleared'), wire('in', 'Finance.Cleared')] },
        { t: 'and', items: [wire('input', 'Legal.Review', '$.score', 'EQUAL', 4), wire('input', 'Finance.Review', '$.score', 'EQUAL', 5)] },
      ],
    }],
    [COMPLETED, wire('in', 'Launch.Go ahead')],
  ]);
}

/** Goes back and forth until the text is good, and reminds nobody forever: the review has a time limit. */
export function reviewExample(): Doc {
  const doc = build('Draft and review', {
    Text: {
      Write: { internal: 'WAITING_FOR_INPUT', form: [field('text', 'Your text', 'text')] },
      Review: { internal: 'WAITING_FOR_INPUT', form: [field('good', 'Is it good?', 'yesno'), field('comment', 'What should change?', 'text', false)] },
      Published: { internal: 'COMPLETED' }, 'Nobody reviewed it': { internal: 'ABORTED' },
    },
  });
  const [write, review] = doc.states;
  review.answerWithin = 3 * 86_400;
  // Each sees what the other wrote.
  review.mappings = [{ to: '$.text_to_review', from: { kind: 'input', state: write.id, path: '$.text' } }];
  write.mappings = [{ to: '$.please_change', from: { kind: 'input', state: review.id, path: '$.comment' } }];
  return finish(doc, [
    ['s:Text.Write', wire('input', 'Text.Review', '$.good', 'EQUAL', false)],
    ['s:Text.Review', wire('input', 'Text.Write', '$.text', 'EXISTS')],
    ['s:Text.Published', wire('input', 'Text.Review', '$.good', 'EQUAL', true)],
    ['s:Text.Nobody reviewed it', wire('failed', 'Text.Review')],
    [COMPLETED, wire('in', 'Text.Published')],
    [FAILED, wire('in', 'Text.Nobody reviewed it')],
  ]);
}

/** What a newcomer can begin with. */
export const EXAMPLES = [
  { name: 'Purchase approval', hint: 'A manager decides, then a script places the order', make: approvalExample },
  { name: 'Draft and review', hint: 'Goes back and forth until the text is good', make: reviewExample },
  { name: 'Two ways to go ahead', hint: 'AND and OR gates over several tasks', make: gatesExample },
];
