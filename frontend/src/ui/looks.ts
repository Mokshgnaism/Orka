import { CircleCheck, CircleSlash, Footprints, LogOut, MapPin, SquareTerminal, TextCursorInput, TriangleAlert, UserRound, Variable, type LucideIcon } from 'lucide-react';
import { OPS } from '../model/condition';
import type { Json, Kind, Wire, WireKind } from '../model/types';

export const WIRES: Record<WireKind, { name: string; hint: string; color: string; dash?: string; icon: LucideIcon }> = {
  in: { name: 'Is in state', hint: 'While that task is in this state', color: 'var(--wire-in)', icon: MapPin },
  input: { name: 'Input', hint: 'What a person entered, or data it was given', color: 'var(--wire-input)', icon: TextCursorInput },
  output: { name: 'Output', hint: 'A result its script wrote', color: 'var(--wire-output)', icon: LogOut },
  failed: { name: 'Script failed', hint: 'When its script has used up all retries', color: 'var(--wire-failed)', dash: '9 6', icon: TriangleAlert },
  variable: { name: 'Variable', hint: 'A workflow variable compared to a value', color: 'var(--wire-variable)', dash: '2 6', icon: Variable },
};

export const KINDS: Record<Kind, { name: string; hint: string; icon: LucideIcon }> = {
  person: { name: 'Ask a person', hint: 'Waits until someone fills in a form', icon: UserRound },
  script: { name: 'Run a script', hint: 'Runs a command in a container', icon: SquareTerminal },
  step: { name: 'Step', hint: 'A point on the way, nothing runs', icon: Footprints },
  done: { name: 'Done', hint: 'The task ends well here', icon: CircleCheck },
  cancelled: { name: 'Cancelled', hint: 'The task is stopped here', icon: CircleSlash },
};

export function timeText(seconds: number): string {
  const [n, unit] = seconds % 86_400 === 0 ? [seconds / 86_400, 'day'] : seconds % 3600 === 0 ? [seconds / 3600, 'hour'] : [Math.round(seconds / 60), 'minute'];
  return `${n} ${unit}${n === 1 ? '' : 's'}`;
}
export const show = (value: Json): string => (value === true ? 'yes' : value === false ? 'no' : value === null || value === '' ? '?' : typeof value === 'string' ? value : JSON.stringify(value));
export const fieldName = (path: string): string => path.replace(/^\$\./, '');

/** A wire of this kind from someone who is asked is about time, not about a script. */
export const NO_ANSWER = { name: 'No answer in time', hint: 'When the time to answer is up' };

export function wireText(wire: Wire, fromPerson = false): string {
  if (wire.kind === 'gate') return '';
  if (wire.kind === 'in') return 'is in state';
  if (wire.kind === 'failed') return fromPerson ? 'no answer in time' : 'script failed';
  const compared = wire.op === 'EXISTS' ? OPS.EXISTS.words : `${OPS[wire.op].symbol} ${show(wire.value)}`;
  return wire.kind === 'variable' ? compared : `${fieldName(wire.path) || '?'} ${compared}`;
}
