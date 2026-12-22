import type { Session } from './session';
import { toSource } from './model/source';
import type { Doc, Json } from './model/types';

export class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}
const messageOf = (body: any): string => body?.error || body?.httpResponse?.error || body?.json || '';

let signedOut = () => {};
/** What to do when Orka no longer knows who is asking. */
export const onSignedOut = (action: () => void) => { signedOut = action; };

async function call(path: string, body?: unknown, method = body === undefined ? 'GET' : 'POST'): Promise<any> {
  let response: Response;
  try {
    response = await fetch(path, { method, headers: { 'Content-Type': 'application/json', Accept: 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch { throw new ApiError(0, 'Orka is not running. Start its services and try again.'); }
  const data = await response.json().catch(() => ({}));
  if (response.ok) return data;
  if (response.status === 401 && !path.startsWith('/api/auth/')) { signedOut(); throw new ApiError(401, 'Sign in again to go on.'); }
  // This development server answers 500 or 502 without a body when it cannot reach a service.
  const down = response.status >= 500 && !messageOf(data) && !response.headers.get('content-type')?.includes('json');
  throw new ApiError(response.status, messageOf(data) || (down ? 'Orka is not running, or is still starting. Try again in a moment.'
    : response.status === 403 ? 'You do not have permission to do that.' : response.status === 404 ? 'This does not exist, or you may not see it.' : `Orka answered with error ${response.status}.`));
}

// ---- signing in ----
export const session = async (): Promise<Session | null> => (await call('/api/auth/session')).user ?? null;
export const sendCode = (email: string) => call('/api/auth/code', { email });
/** Signed in when there is a username; a ticket means that the address is new and needs one. */
export const verifyCode = (email: string, code: string): Promise<{ username?: string; ticket?: string }> => call('/api/auth/verify', { email, code });
export const createAccount = (ticket: string, username: string) => call('/api/auth/account', { ticket, username });
export const signOut = () => call('/api/auth/sign-out', {});
export const saveSettings = (settings: { taskEmails: boolean }): Promise<Session> => call('/api/me', settings, 'PUT');

// ---- workflows ----
export interface Definition { id: string; name: string; version: number; createdBy: string; createdAt: string; openable: boolean; tasks: string[] }
const definitionOf = (d: any): Definition => ({ id: d.id, name: d.name ?? '', version: d.version ?? 0, createdBy: d.createdBy ?? '', createdAt: d.createdAt ?? '', openable: d.openable ?? false, tasks: d.taskNames ?? [] });
export const definitions = async (): Promise<Definition[]> => ((await call('/api/definition/workflowdefinitions', {})).workflowDefinitions ?? []).map(definitionOf);
/** The definition as it was submitted; empty when it is older than Orka keeping that. */
export const definitionSource = async (id: string): Promise<string> => (await call(`/api/definition/workflowdefinitions/${id}`)).source ?? '';
export async function publish(doc: Doc): Promise<string> {
  return (await call('/create/workflowDefinition', toSource(doc))).workflowDefinitionId;
}

// ---- runs ----
export type RunStatus = 'CREATED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
export interface Run { id: string; name: string; definition: string; status: RunStatus; reason: string; startedBy: string; startedAt: string; completedAt: string; tasks: number }
const runOf = (r: any): Run => ({
  id: r.id, name: r.workflowDefinitionName ?? '', definition: r.workflowDefinitionId ?? '', status: r.status ?? 'CREATED', reason: r.statusReason ?? '',
  startedBy: r.startedBy ?? '', startedAt: r.startedAt ?? '', completedAt: r.completedAt ?? '', tasks: r.numberOfTasks ?? 0,
});
export const isOver = (status: string) => status === 'COMPLETED' || status === 'FAILED' || status === 'CANCELLED';

export interface Task {
  id: string; name: string; state: string; kind: string; status: string; retries: number; startedAt: string; completedAt: string;
  run: string; workflow: string; runStatus: string; waitingForYou: boolean; waitingSince: string;
}
const taskOf = (t: any): Task => ({
  id: t.id, name: t.taskDefinitionName ?? '', state: t.currentStateDefinitionName ?? '', kind: t.currentInternalState ?? '', status: t.status ?? '', retries: t.retryCount ?? 0,
  startedAt: t.startedAt ?? '', completedAt: t.completedAt ?? '', run: t.workflowRunId ?? '', workflow: t.workflowDefinitionName ?? '', runStatus: t.workflowRunStatus ?? '',
  waitingForYou: t.waitingForYou ?? false, waitingSince: t.waitingSince ?? '',
});
/** A task with the state it is in: what is asked, what it was given and what came out. */
export interface TaskDetail extends Task { schema: string; input: Record<string, Json>; output: Record<string, Json> }
const objectOf = (v: any): Record<string, Json> => (v && typeof v === 'object' && !Array.isArray(v) ? v : {});
const detailOf = (r: any): TaskDetail => ({ ...taskOf(r.taskRun ?? {}), schema: r.currentStateRun?.inputSchema || '{"type":"object"}', input: objectOf(r.currentStateRun?.inputValue), output: objectOf(r.currentStateRun?.outputValue) });

const newest = <T extends { startedAt: string }>(items: T[]) => items.sort((a, b) => b.startedAt.localeCompare(a.startedAt));
export const runs = async (): Promise<Run[]> => newest(((await call('/api/run/workflows')).workflowRuns ?? []).map(runOf));
export async function run(id: string): Promise<{ run: Run; tasks: TaskDetail[] }> {
  const r = await call(`/api/run/workflow/${id}`);
  return { run: runOf(r.workflowRun), tasks: (r.taskRuns ?? []).map(detailOf) };
}
export const tasks = async (): Promise<Task[]> => newest(((await call('/api/run/tasks')).taskRuns ?? []).map(taskOf));
export const task = async (id: string): Promise<TaskDetail> => detailOf(await call(`/api/run/task/${id}`));

/** Starts a run; each task is given to the people named for it. */
export async function startRun(definition: string, people: Record<string, string[]>): Promise<string> {
  const taskRunAuthorization = Object.entries(people).filter(([, names]) => names.length > 0)
    .map(([name, names]) => ({ name, taskRunAuthorizations: names.map((username) => ({ username, authRole: 'TASK_RUN_ASSIGNEE' })) }));
  return (await call('/api/run/startWorkflow', { id: definition, taskRunAuthorization })).id;
}
/** Sends the whole form at once: its schema is checked as a whole. */
export const sendInput = (taskRunId: string, values: Record<string, Json>) => call('/api/run/provideInput', { taskRunId, path: '$', inputVal: values });

// ---- notifications ----
export interface Note { id: string; kind: 'TASK_WAITING' | 'RUN_COMPLETED' | 'RUN_FAILED'; title: string; message: string | null; link: string; createdAt: string; read: boolean }
export interface Notes { unread: number; notifications: Note[] }
export const notifications = (): Promise<Notes> => call('/api/notifications');
export const markRead = (id?: string): Promise<Notes> => call(`/api/notifications/read${id ? `?id=${id}` : ''}`, {});
