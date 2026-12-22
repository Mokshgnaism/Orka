/** The workflow being edited. Immutable: every change returns a new document. */
export type Json = null | boolean | number | string | Json[] | { [key: string]: Json };
export interface Point { x: number; y: number }

/** What a wire checks. A wire coming out of a gate has the kind 'gate'. */
export type WireKind = 'in' | 'output' | 'input' | 'failed' | 'variable';
export type Op = 'EQUAL' | 'NOT_EQUAL' | 'GREATER_THAN' | 'GREATER_THAN_EQUAL' | 'LESS_THAN' | 'LESS_THAN_EQUAL' | 'EXISTS';
export type GateOp = 'and' | 'or' | 'not';
export type InternalState = 'CREATED' | 'RUNNING' | 'WAITING_FOR_INPUT' | 'COMPLETED' | 'ABORTED';
export type VariableType = 'STRING' | 'INTEGER' | 'BOOLEAN' | 'ENUM' | 'JSON';

export interface Grant { username: string; role: string }
export type Source =
  | { kind: 'constant'; value: Json }
  | { kind: 'input' | 'output'; state: string; path: string }
  | { kind: 'variable'; variable: string };
export interface Mapping { to: string; from: Source }
export interface Script {
  name: string; image: string; command: string; version: number;
  /** Seconds; 0 means the server's default. */
  timeout: number; maxRetries: number;
  /** Ids of the workflow variables passed as environment variables. */
  env: string[];
  /** Names of the publisher's secrets it gets. Left out when there are none. */
  secrets?: string[];
}
export interface State {
  id: string; task: string; name: string; internal: InternalState; priority: number;
  /** Relative to its task. */
  pos: Point;
  inputSchema: string; outputSchema: string; mappings: Mapping[]; script: Script | null;
  /** For a state that asks a person: seconds until it counts as failed. Left out when there is no limit. */
  answerWithin?: number;
}
export interface Task { id: string; name: string; description: string; pos: Point; grants: Grant[] }
export interface Variable { id: string; name: string; type: VariableType; defaultValue: Json; pos: Point }
export interface Gate { id: string; op: GateOp; pos: Point }
export interface Wire {
  id: string; from: string; to: string; kind: WireKind | 'gate';
  /** Only for output, input and (without a path) variable wires. */
  path: string; op: Op; value: Json;
}
export const COMPLETED = 'end:completed';
export const FAILED = 'end:failed';
export interface Doc {
  name: string; description: string; version: number; grants: Grant[];
  tasks: Task[]; states: State[]; variables: Variable[]; gates: Gate[]; wires: Wire[];
  start: string | null;
  ends: { [COMPLETED]: Point; [FAILED]: Point };
}

export type Kind = 'person' | 'script' | 'done' | 'cancelled' | 'step';
export function kindOf(state: Pick<State, 'internal' | 'script'>): Kind {
  if (state.internal === 'WAITING_FOR_INPUT') return 'person';
  if (state.internal === 'COMPLETED') return 'done';
  if (state.internal === 'ABORTED') return 'cancelled';
  return state.script ? 'script' : 'step';
}

let counter = 0;
export function newId(prefix: string): string {
  return `${prefix}-${Date.now().toString(36)}${(counter++).toString(36)}`;
}
export const EMPTY_SCHEMA = '{"type":"object"}';
export function emptyDoc(): Doc {
  return {
    name: 'Untitled workflow', description: '', version: 1, grants: [], tasks: [], states: [], variables: [], gates: [],
    wires: [], start: null, ends: { [COMPLETED]: { x: 900, y: 80 }, [FAILED]: { x: 900, y: 200 } },
  };
}
