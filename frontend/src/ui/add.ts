import { SIZE, taskSize, uniqueName } from '../model/graph';
import { fromFields } from '../model/schema';
import { EMPTY_SCHEMA, newId, type Doc, type GateOp, type Kind, type Point, type Script, type State } from '../model/types';
import { useStore } from '../store';

export type Tool = 'task' | 'variable' | GateOp | Kind;

export const newScript = (): Script => ({ name: 'script', image: 'alpine:3.20', command: '', version: 1, timeout: 0, maxRetries: 0, env: [] });
const ASK_FORM = fromFields([{ name: 'approved', title: 'Do you approve?', type: 'yesno', required: true, choices: [] }]);
const NAMES: Record<Kind, string> = { person: 'Ask', script: 'Run', step: 'Step', done: 'Done', cancelled: 'Cancelled' };

export function setKind(state: State, kind: Kind): State {
  const internal = { person: 'WAITING_FOR_INPUT', script: 'RUNNING', step: 'RUNNING', done: 'COMPLETED', cancelled: 'ABORTED' } as const;
  return {
    ...state, internal: internal[kind], answerWithin: kind === 'person' ? state.answerWithin : undefined, script: kind === 'script' ? state.script ?? newScript() : null,
    inputSchema: kind === 'person' && state.inputSchema === EMPTY_SCHEMA ? ASK_FORM : state.inputSchema,
  };
}

/** Adds what was dropped at a point on the canvas. A state dropped outside every task gets a task of its own. */
export function addFromToolbox(tool: Tool, at: Point, inTask?: string): void {
  const id = newId('n');
  const { edit, select } = useStore.getState();
  edit((doc) => add(doc, tool, at, id, inTask));
  select([id]);
}

/** Moves a new task down until it does not cover another one. */
function freePlace(doc: Doc, at: Point): Point {
  const gap = 24;
  const covers = (y: number) => doc.tasks.find((t) => {
    const size = taskSize(doc, t);
    return at.x < t.pos.x + size.w + gap && at.x + SIZE.minTask.w + gap > t.pos.x && y < t.pos.y + size.h + gap && y + SIZE.minTask.h + gap > t.pos.y;
  });
  let y = at.y;
  for (let hit = covers(y); hit; hit = covers(y)) y = hit.pos.y + taskSize(doc, hit).h + gap;
  return { x: at.x, y };
}

export function add(doc: Doc, tool: Tool, at: Point, id: string, inTask?: string): Doc {
  const pos = (size: { w: number; h: number }) => ({ x: Math.round(at.x - size.w / 2), y: Math.round(at.y - size.h / 2) });
  if (tool === 'and' || tool === 'or' || tool === 'not') return { ...doc, gates: [...doc.gates, { id, op: tool, pos: pos(SIZE.gate) }] };
  if (tool === 'variable') {
    const name = uniqueName('variable', doc.variables.map((v) => v.name));
    return { ...doc, variables: [...doc.variables, { id, name, type: 'STRING', defaultValue: '', pos: pos(SIZE.variable) }] };
  }
  const newTask = (taskId: string, taskAt: Point) => ({ id: taskId, name: uniqueName('Task', doc.tasks.map((t) => t.name)), description: '', pos: freePlace(doc, taskAt), grants: [] });
  if (tool === 'task') return { ...doc, tasks: [...doc.tasks, newTask(id, pos(SIZE.minTask))] };

  let task = doc.tasks.find((t) => {
    if (inTask) return t.id === inTask;
    const size = taskSize(doc, t);
    return at.x >= t.pos.x && at.x <= t.pos.x + size.w && at.y >= t.pos.y && at.y <= t.pos.y + size.h;
  });
  const tasks = task ? doc.tasks : [...doc.tasks, (task = newTask(newId('t'), { x: at.x - SIZE.state.w / 2 - SIZE.pad, y: at.y - SIZE.header - SIZE.state.h / 2 }))];
  const p = pos(SIZE.state);
  const siblings = doc.states.filter((s) => s.task === task.id).map((s) => s.name);
  const state = setKind({
    id, task: task.id, name: uniqueName(NAMES[tool], siblings), internal: 'RUNNING', priority: 1,
    pos: { x: Math.max(12, p.x - task.pos.x), y: Math.max(SIZE.header, p.y - task.pos.y) },
    inputSchema: EMPTY_SCHEMA, outputSchema: EMPTY_SCHEMA, mappings: [], script: null,
  }, tool);
  return { ...doc, tasks, states: [...doc.states, state], start: doc.start ?? id };
}
