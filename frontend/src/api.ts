import type { Session } from './session';
import { toSource } from './model/source';
import type { Doc, Grant, Json } from './model/types';

export class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}
const messageOf = (body: any): string => body?.error || body?.httpResponse?.error || body?.json || '';

let signedOut = () => {};
/** What to do when Orka no longer knows who is asking. */
export const onSignedOut = (action: () => void) => { signedOut = action; };

/** Lists that several parts of the page want at the same moment are asked for once. */
const asked = new Map<string, Promise<any>>();
/** For when there is news: a list from before it is of no use. */
export const forgetLists = () => asked.clear();
function shared(path: string, body?: unknown): Promise<any> {
  const known = asked.get(path);
  if (known) return known;
  const answer = call(path, body);
  asked.set(path, answer);
  const forget = () => setTimeout(() => asked.delete(path), 150);
  answer.then(forget, forget);
  return answer;
}

async function call(path: string, body?: unknown, method = body === undefined ? 'GET' : 'POST'): Promise<any> {
  const text = body === undefined ? undefined : JSON.stringify(body);
  // A draft saved while the page is being closed must still arrive. Browsers allow that up to 64 kB.
  const keepalive = method === 'PUT' && (text?.length ?? 0) < 20_000;
  let response: Response;
  try {
    response = await fetch(path, { method, headers: { 'Content-Type': 'application/json', Accept: 'application/json' }, body: text, keepalive });
  } catch { throw new ApiError(0, 'Orka is not running. Start its services and try again.'); }
  const data = await response.json().catch(() => ({}));
  if (response.ok) {
    // Something may have changed, so nobody should be handed a list from before.
    if (method !== 'GET' && path !== '/api/definition/workflowdefinitions') asked.clear();
    return data;
  }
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

// ---- Orka itself ----
export interface Service { name: string; running: boolean; lastSeen: string }
export const health = async (): Promise<Service[]> => (await call('/api/health')).services ?? [];

// ---- people ----
export const findUsers = async (start: string): Promise<string[]> => (await call(`/api/users?q=${encodeURIComponent(start)}`)).usernames ?? [];
/** Those of the names that nobody has. */
export const unknownUsers = async (names: string[]): Promise<string[]> => (names.length === 0 ? [] : (await call(`/api/users/unknown?${new URLSearchParams(names.map((n) => ['names', n]))}`)).usernames ?? []);

// ---- workflows ----
export interface Definition {
  id: string; name: string; description: string; version: number; createdBy: string; createdAt: string; openable: boolean; tasks: string[];
  paused: boolean; cron: string; zone: string; nextRunAt: string; scheduleProblem: string; manageable: boolean; startable: boolean; archived: boolean;
  /** Whom it is shared with; only for its managers. */
  grants: Grant[];
}
const definitionOf = (d: any): Definition => ({ id: d.id, name: d.name ?? '', version: d.version ?? 0, createdBy: d.createdBy ?? '', createdAt: d.createdAt ?? '', openable: d.openable ?? false, tasks: d.taskNames ?? [],
  description: d.description ?? '', paused: d.paused ?? false, cron: d.cron ?? '', zone: d.zone ?? '', nextRunAt: d.nextRunAt ?? '', scheduleProblem: d.scheduleProblem ?? '', manageable: d.manageable ?? false, startable: d.startable ?? false, archived: d.archived ?? false,
  grants: (d.authorizations ?? []).map((g: any) => ({ username: g.username, role: g.authorization })) });
export const definitions = async (): Promise<Definition[]> => ((await shared('/api/definition/workflowdefinitions', {})).workflowDefinitions ?? []).map(definitionOf);
/** Pause and schedule. They belong to all versions of the workflow. */
export const saveWorkflowSettings = async (id: string, settings: { paused?: boolean; archived?: boolean; cron?: string; zone?: string }): Promise<Definition> => definitionOf(await call(`/api/definition/workflowdefinitions/${id}/settings`, settings));
/** Whom it is shared with, in all versions. */
export const saveAccess = async (id: string, grants: Grant[]): Promise<Definition> => definitionOf(await call(`/api/definition/workflowdefinitions/${id}/access`, { authorizations: grants.map((g) => ({ username: g.username, authorization: g.role })) }, 'PUT'));
/** The definition as it was submitted. */
export const definitionSource = async (id: string): Promise<string> => (await call(`/api/definition/workflowdefinitions/${id}`)).source ?? '';
export async function publish(doc: Doc): Promise<string> {
  return (await call('/create/workflowDefinition', toSource(doc))).workflowDefinitionId;
}

// ---- secrets ----
export interface SecretItem { name: string; updatedAt: string }
export const secrets = async (): Promise<SecretItem[]> => (await call('/api/secrets')).secrets ?? [];
export const saveSecret = (name: string, value: string) => call(`/api/secrets/${encodeURIComponent(name)}`, { value }, 'PUT');
export const deleteSecret = (name: string) => call(`/api/secrets/${encodeURIComponent(name)}`, undefined, 'DELETE');

// ---- tokens for programs ----
export interface TokenItem { id: string; name: string; expiresAt: string; lastUsedAt: string }
export const tokens = async (): Promise<TokenItem[]> => (await call('/api/tokens')).tokens ?? [];
export const createToken = async (name: string, days: number): Promise<string> => (await call('/api/tokens', { name, days })).token;
export const deleteToken = (id: string) => call(`/api/tokens/${id}`, undefined, 'DELETE');

// ---- drafts ----
export interface DraftItem { id: string; name: string; updatedAt: string }
export const drafts = async (): Promise<DraftItem[]> => (await call('/api/drafts')).drafts ?? [];
export const draft = async (id: string): Promise<Doc> => JSON.parse((await call(`/api/drafts/${id}`)).document) as Doc;
export const saveDraft = (id: string, doc: Doc) => call(`/api/drafts/${id}`, { name: doc.name, document: JSON.stringify(doc) }, 'PUT');
export const deleteDraft = (id: string) => call(`/api/drafts/${id}`, undefined, 'DELETE');

// ---- runs ----
export type RunStatus = 'CREATED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
export interface Run { id: string; name: string; definition: string; status: RunStatus; reason: string; startedBy: string; startedAt: string; completedAt: string; tasks: number; scheduled: boolean; controllable: boolean; version: number; variables: Record<string, Json> }
const runOf = (r: any): Run => ({
  id: r.id, name: r.workflowDefinitionName ?? '', definition: r.workflowDefinitionId ?? '', status: r.status ?? 'CREATED', reason: r.statusReason ?? '',
  startedBy: r.startedBy ?? '', startedAt: r.startedAt ?? '', completedAt: r.completedAt ?? '', tasks: r.numberOfTasks ?? 0,
  scheduled: r.scheduled ?? false, controllable: r.controllable ?? false, version: r.workflowDefinitionVersion ?? 0, variables: r.variables ?? {},
});
export const isOver = (status: string) => status === 'COMPLETED' || status === 'FAILED' || status === 'CANCELLED';

export interface Task {
  id: string; name: string; state: string; kind: string; status: string; retries: number; startedAt: string; completedAt: string;
  run: string; workflow: string; runStatus: string; waitingForYou: boolean; waitingSince: string; retryable: boolean; dueAt: string; assignees: string[]; assignable: boolean;
}
const taskOf = (t: any): Task => ({
  id: t.id, name: t.taskDefinitionName ?? '', state: t.currentStateDefinitionName ?? '', kind: t.currentInternalState ?? '', status: t.status ?? '', retries: t.retryCount ?? 0,
  startedAt: t.startedAt ?? '', completedAt: t.completedAt ?? '', run: t.workflowRunId ?? '', workflow: t.workflowDefinitionName ?? '', runStatus: t.workflowRunStatus ?? '',
  waitingForYou: t.waitingForYou ?? false, waitingSince: t.waitingSince ?? '', retryable: t.retryable ?? false, dueAt: t.dueAt ?? '', assignees: t.assignees ?? [], assignable: t.assignable ?? false,
});
/** A task with the state it is in: what is asked, what it was given and what came out. */
export interface TaskDetail extends Task { schema: string; input: Record<string, Json>; output: Record<string, Json> }
const objectOf = (v: any): Record<string, Json> => (v && typeof v === 'object' && !Array.isArray(v) ? v : {});
const detailOf = (r: any): TaskDetail => ({ ...taskOf(r.taskRun ?? {}), schema: r.currentStateRun?.inputSchema || '{"type":"object"}', input: objectOf(r.currentStateRun?.inputValue), output: objectOf(r.currentStateRun?.outputValue) });

const newest = <T extends { startedAt: string }>(items: T[]) => items.sort((a, b) => b.startedAt.localeCompare(a.startedAt));
/** The newest, and the last few of every workflow. With a definition: those of that workflow only, in any version. */
export const runs = async (of = ''): Promise<Run[]> => newest(((await shared(`/api/run/workflows${of && `?workflow=${of}`}`)).workflowRuns ?? []).map(runOf));
/** One line in the history of a run. */
export interface RunEvent { kind: 'STARTED' | 'ENTERED' | 'ANSWERED' | 'SCRIPT_RETRIED' | 'SCRIPT_FINISHED' | 'SCRIPT_FAILED' | 'TIMED_OUT' | 'TASK_RETRIED' | 'ASSIGNED' | 'COMPLETED' | 'FAILED' | 'STOPPED' | 'CANCELLED'; at: string; task: string; state: string; actor: string; message: string }
const eventOf = (e: any): RunEvent => ({ kind: e.kind, at: e.at ?? '', task: e.taskName ?? '', state: e.stateName ?? '', actor: e.actor ?? '', message: e.message ?? '' });
export interface RunDetail { run: Run; tasks: TaskDetail[]; events: RunEvent[] }
export async function run(id: string): Promise<RunDetail> {
  const r = await call(`/api/run/workflow/${id}`);
  return { run: runOf(r.workflowRun), tasks: (r.taskRuns ?? []).map(detailOf), events: (r.events ?? []).map(eventOf).reverse() };
}
export const tasks = async (of = ''): Promise<Task[]> => newest(((await shared(`/api/run/tasks${of && `?workflow=${of}`}`)).taskRuns ?? []).map(taskOf));
export const task = async (id: string): Promise<TaskDetail> => detailOf(await call(`/api/run/task/${id}`));

/** Starts a run; each task is given to the people named for it. */
export async function startRun(definition: string, people: Record<string, string[]>, variables: Record<string, Json> = {}): Promise<string> {
  const taskRunAuthorization = Object.entries(people).filter(([, names]) => names.length > 0)
    .map(([name, names]) => ({ name, taskRunAuthorizations: names.map((username) => ({ username, authRole: 'TASK_RUN_ASSIGNEE' })) }));
  return (await call('/api/run/startWorkflow', { id: definition, taskRunAuthorization, variables })).id;
}
export const cancelRun = (id: string) => call(`/api/run/workflow/${id}/cancel`, {});
/** Does the state a task halted in again. */
export const retryTask = (id: string) => call(`/api/run/task/${id}/retry`, {});

/** Gives the task to these people and nobody else. */
export const assignTask = (id: string, assignees: string[]) => call(`/api/run/task/${id}/assignees`, { assignees }, 'PUT');

/** One try of a script, with what it printed so far. */
export interface Attempt { state: string; number: number; running: boolean; startedAt: string; completedAt: string; exitCode: number; stdout: string; stderr: string; error: string }
export const attempts = async (task: string): Promise<Attempt[]> => ((await call(`/api/run/task/${task}/logs`)).attempts ?? []).map((a: any) => ({
  state: a.stateName ?? '', number: a.attempt ?? 1, running: a.running ?? false, startedAt: a.startedAt ?? '', completedAt: a.completedAt ?? '', exitCode: a.exitCode ?? 0, stdout: a.stdout ?? '', stderr: a.stderr ?? '', error: a.error ?? '',
}));
/** Sends the whole form at once: its schema is checked as a whole. */
export const sendInput = (taskRunId: string, values: Record<string, Json>) => call('/api/run/provideInput', { taskRunId, path: '$', inputVal: values });

// ---- notifications ----
export interface Note { id: string; kind: 'TASK_WAITING' | 'RUN_COMPLETED' | 'RUN_FAILED'; title: string; message: string | null; link: string; createdAt: string; read: boolean }
export interface Notes { unread: number; notifications: Note[] }
export const notifications = (): Promise<Notes> => shared('/api/notifications');
export const markRead = (id?: string): Promise<Notes> => call(`/api/notifications/read${id ? `?id=${id}` : ''}`, {});
