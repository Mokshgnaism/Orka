import type { RunDetail, TaskDetail } from '../api';
import type { StatusKey } from '../ui/status';

/** A stretch of time a task spent in one state. */
export interface Stay { task: string; state: string; from: number; to: number; status: StatusKey; open: boolean }

/** What happened in a run, read from its history: where each task was, for how long, and how that ended. */
export function staysOf({ run, tasks, events }: RunDetail, now: number): Stay[] {
  const over = run.completedAt ? Date.parse(run.completedAt) : now;
  const stays: Stay[] = [];
  const open = new Map<string, Stay>();
  const byName = new Map(tasks.map((t) => [t.name, t]));
  for (const e of events) {
    if (!e.task) continue;
    const at = Date.parse(e.at);
    const current = open.get(e.task);
    if (e.kind === 'ENTERED' || e.kind === 'TASK_RETRIED') {
      if (current?.open) { current.to = at; current.open = false; if (current.status === 'running') current.status = 'completed'; }
      const stay: Stay = { task: e.task, state: e.state, from: at, to: at, status: 'running', open: true };
      stays.push(stay);
      open.set(e.task, stay);
    } else if (current && current.state === e.state) {
      if (e.kind === 'ANSWERED') current.status = 'completed';
      if (e.kind === 'SCRIPT_FINISHED') current.status = 'completed';
      if (e.kind === 'SCRIPT_FAILED' || e.kind === 'TIMED_OUT') { current.status = 'failed'; current.to = at; }
    }
  }
  for (const [name, stay] of open) {
    const task = byName.get(name);
    if (!stay.open || !task) continue;
    stay.status = settled(task, stay.status, run.status);
    // A task that is through does not stay in its last state; it only got there.
    if (['COMPLETED', 'ABORTED'].includes(task.kind)) { stay.to = stay.from; stay.status = task.kind === 'COMPLETED' ? 'completed' : 'cancelled'; stay.open = false; continue; }
    if (stay.status !== 'failed' || stay.to === stay.from) stay.to = over;
    stay.open = !run.completedAt && stay.status !== 'failed';
  }
  return stays;
}
function settled(task: TaskDetail, soFar: StatusKey, run: string): StatusKey {
  if (task.waitingSince) return 'waiting';
  if (soFar === 'failed') return 'failed';
  return run === 'FAILED' ? 'failed' : run === 'CANCELLED' ? 'cancelled' : run === 'COMPLETED' ? 'skipped' : soFar;
}

/** How each state of each task went, as "task|state" keys, and where the tasks are now. */
export function statesOf(detail: RunDetail, stays: Stay[]): { went: Map<string, StatusKey>; at: Set<string> } {
  const went = new Map<string, StatusKey>();
  for (const s of stays) went.set(stateKey(s.task, s.state), s.status);
  const at = new Set<string>();
  for (const t of detail.tasks) {
    if (!t.state) continue;
    const key = stateKey(t.name, t.state);
    at.add(key);
    // Runs from before there was a history only tell where they are.
    if (!went.has(key)) went.set(key, t.kind === 'COMPLETED' ? 'completed' : t.kind === 'ABORTED' ? 'cancelled' : settled(t, 'running', detail.run.status));
  }
  return { went, at };
}
export const stateKey = (task: string, state: string): string => JSON.stringify([task, state]);
