import { Ban, Check, CircleDashed, LoaderCircle, Minus, RotateCw, UserRound, X, type LucideIcon } from 'lucide-react';
import type { CSSProperties } from 'react';
import { isOver, type Run, type Task } from '../api';

/** How a run, a task or a state is doing. */
export type StatusKey = 'completed' | 'running' | 'waiting' | 'failed' | 'retrying' | 'cancelled' | 'none' | 'skipped';
export const STATUS: Record<StatusKey, { word: string; color: string; icon: LucideIcon }> = {
  completed: { word: 'Completed', color: 'var(--completed)', icon: Check },
  running: { word: 'Running', color: 'var(--running)', icon: LoaderCircle },
  waiting: { word: 'Waiting for a person', color: 'var(--waiting)', icon: UserRound },
  retrying: { word: 'Retrying', color: 'var(--retrying)', icon: RotateCw },
  failed: { word: 'Failed', color: 'var(--failed)', icon: X },
  cancelled: { word: 'Cancelled', color: 'var(--cancelled)', icon: Ban },
  none: { word: 'Not started', color: 'var(--idle)', icon: CircleDashed },
  skipped: { word: 'Not reached', color: 'var(--idle)', icon: Minus },
};
export const tint = (key: StatusKey) => ({ '--s': STATUS[key].color }) as CSSProperties;

export function runStatus(run: Pick<Run, 'status'>): StatusKey {
  return ({ CREATED: 'running', RUNNING: 'running', COMPLETED: 'completed', FAILED: 'failed', CANCELLED: 'cancelled' } as const)[run.status] ?? 'none';
}
export const runWord = (run: Pick<Run, 'status' | 'reason'>): string => (run.status === 'CREATED' ? 'Starting' : run.status === 'FAILED' && run.reason ? 'Stopped' : STATUS[runStatus(run)].word);

export function taskStatus(t: Pick<Task, 'status' | 'state' | 'waitingSince' | 'runStatus' | 'retries' | 'kind'>): StatusKey {
  if (t.waitingSince) return 'waiting';
  if (!t.state) return isOver(t.runStatus) ? 'skipped' : 'none';
  if (t.status === 'COMPLETED') return 'completed';
  if (t.status === 'CANCELLED') return 'cancelled';
  // The run ended while the task was still in the middle: this is where it stopped.
  if (t.status === 'FAILED' || isOver(t.runStatus)) return t.runStatus === 'COMPLETED' ? 'skipped' : t.runStatus === 'CANCELLED' ? 'cancelled' : 'failed';
  return t.retries > 0 && t.kind !== 'WAITING_FOR_INPUT' ? 'retrying' : 'running';
}
export const taskWord = (t: Task): string => (t.waitingForYou ? 'Waiting for you' : taskStatus(t) === 'failed' && t.status !== 'FAILED' ? 'Stopped' : STATUS[taskStatus(t)].word);

export function Badge({ status, children }: { status: StatusKey; children?: string }) {
  const { icon: Icon, word, color } = STATUS[status];
  return <span className="badge" style={tint(status)}><Icon size={14} strokeWidth={2.6} style={{ color }} className={`shrink-0 ${status === 'running' || status === 'retrying' ? 'turning' : ''}`} aria-hidden />{children ?? word}</span>;
}
/** A square of a grid. Its meaning must also be in a label near or on it. */
export function Square({ status, size = 18 }: { status: StatusKey; size?: number }) {
  const { icon: Icon } = STATUS[status];
  return <span className="square" data-status={status} style={{ ...tint(status), width: size, height: size }} aria-hidden><Icon size={Math.round(size * 0.68)} strokeWidth={3} /></span>;
}
