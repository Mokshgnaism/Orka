import { ReactFlowProvider } from '@xyflow/react';
import { Archive as ArchiveIcon, ArchiveRestore, CalendarClock, CircleStop, Play, RotateCw, SquarePen, Users } from 'lucide-react';
import { useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { assignTask, cancelRun, definitionSource, definitions, isOver, retryTask, run as loadRun, runs as loadRuns, saveWorkflowSettings, tasks as loadTasks, type Definition, type Run, type RunDetail, type RunEvent, type Task, type TaskDetail } from '../api';
import { useLive } from '../live';
import { changes } from '../model/changes';
import { openSource } from '../model/source';
import { kindOf } from '../model/types';
import { statesOf, staysOf, stateKey } from '../model/timeline';
import type { Problem } from '../model/validate';
import { groupVersions, runsOf, tasksByRun, type Workflow } from '../model/workflows';
import { Link, navigate, useParam } from '../router';
import { Answer, given } from '../ui/Answer';
import { Canvas } from '../ui/Canvas';
import { Grid, Legend, RunBars } from '../ui/Grid';
import { Logs } from '../ui/Logs';
import { PeopleInput, splitNames } from '../ui/People';
import { Choices, Due, Empty, Loading, Page, Tabs, Time, Values, duration, moment } from '../ui/page';
import { Badge, Square, runStatus, runWord, taskStatus, taskWord } from '../ui/status';
import { Timeline } from '../ui/Timeline';
import { PauseSwitch, ScheduleDialog, ShareDialog, StartDialog, openInBuilder, scheduleText } from '../ui/WorkflowActions';

const SHOWN = 30;
const nothing = { went: new Map(), at: new Set<string>() };

/**
 * One workflow: all its runs in a grid or its graph on the left, and on the right whatever is picked there:
 * the workflow itself, one run, or one task of a run.
 */
export function WorkflowPage({ definition, run }: { definition?: string; run?: string }) {
  const detail = useLive(async () => (run ? loadRun(run) : undefined), run ?? '', 3000);
  // Going from one run of a workflow to another keeps what is known about the workflow.
  const last = useRef(definition);
  last.current = definition ?? detail.data?.run.definition ?? last.current;
  const of = last.current;
  const all = useLive(async () => { if (!of) return undefined; const [d, r, t] = await Promise.all([definitions(), loadRuns(of), loadTasks(of)]); return { definitions: d, runs: r, tasks: t }; }, of ?? '');
  const [task] = useParam('task');
  const [view, setView] = useParam('view');
  const picture = view || (run ? 'graph' : 'grid');

  const shown = detail.data?.run.definition ?? all.data?.runs.find((r) => r.id === run)?.definition ?? of;
  const workflow = useMemo((): Workflow | undefined => {
    if (!all.data || !shown) return undefined;
    const known = groupVersions(all.data.definitions).find((g) => g.versions.some((v) => v.id === shown));
    if (known || !detail.data) return known;
    // Someone may see a run without seeing the workflow itself.
    const r = detail.data.run;
    const only: Definition = { id: r.definition, name: r.name, description: '', version: r.version, createdBy: '', createdAt: '', openable: false, tasks: detail.data.tasks.map((t) => t.name), paused: false, cron: '', zone: '', nextRunAt: '', scheduleProblem: '', manageable: false, startable: false, archived: false, grants: [] };
    return { key: r.definition, name: r.name, createdBy: '', latest: only, versions: [only] };
  }, [all.data, detail.data, shown]);
  const source = useLive(async () => (shown ? await definitionSource(shown).catch(() => '') : undefined), shown ?? '', 3_600_000).data;
  const doc = useMemo(() => { try { return source ? openSource(source) : null; } catch { return null; } }, [source]);
  const runs = useMemo(() => (workflow && all.data ? runsOf(workflow, all.data.runs) : []), [workflow, all.data]);
  const tasks = useMemo(() => tasksByRun(all.data?.tasks ?? []), [all.data]);
  const names = useMemo(() => {
    if (!workflow) return [];
    // In the order of the drawing, then those of other versions.
    const drawn = doc ? doc.tasks.toSorted((a, b) => a.pos.x - b.pos.x || a.pos.y - b.pos.y).map((t) => t.name) : [];
    return [...new Set([...drawn, ...workflow.versions.flatMap((v) => v.tasks)])];
  }, [workflow, doc]);

  const problem = (run ? detail.problem : null) ?? all.problem;
  if (!all.data || (run && !detail.data)) return <Page title={run ? 'Workflow run' : 'Workflow'}><Loading problem={problem} /></Page>;
  if (!workflow) return <Page title="Workflow"><Loading problem="This workflow does not exist, or you may not see it." /></Page>;

  const link = (r: string, t?: string) => `/runs/${r}?${new URLSearchParams({ view: picture, ...(t ? { task: t } : {}) })}`;
  const reload = () => { all.reload(); detail.reload(); };
  const picked = detail.data?.tasks.find((t) => t.name === task);
  return (
    <main className="flex min-h-0 min-w-0 flex-1 flex-col overflow-y-auto lg:overflow-hidden">
      <Head workflow={workflow} run={detail.data?.run} task={picked?.name} link={link} reload={reload} />
      {problem && <p role="alert" className="border-b border-line bg-surface px-5 py-2 font-medium">{problem}</p>}
      <div className="flex min-h-0 flex-1 flex-col lg:flex-row">
        <section aria-label="Runs" className={`flex shrink-0 flex-col border-line bg-surface max-lg:border-b lg:border-r ${picture === 'graph' ? 'lg:w-[58%]' : 'lg:w-1/2'}`}>
          <div className="flex items-center gap-3 border-b border-line px-4 py-2">
            <Choices label="Show" value={picture} options={[['grid', 'Grid'], ['graph', 'Graph']]} onChange={setView} />
            <span className="truncate text-muted">{picture === 'grid' ? (runs.length > SHOWN ? `The last ${SHOWN} of ${runs.length} runs` : `${runs.length} ${runs.length === 1 ? 'run' : 'runs'}`) : detail.data ? `Run of ${moment(detail.data.run.startedAt)}` : 'Pick a run in the grid to see how it went'}</span>
          </div>
          {picture === 'graph' ? <Picture doc={doc} loaded={source !== undefined} detail={detail.data} picked={task} onPick={run ? (t) => navigate(link(run, t)) : undefined} />
            : runs.length === 0 ? <div className="p-4"><Empty>This workflow has not run yet. Start it to see its runs here.</Empty></div>
              : <><div className="min-h-0 flex-1 overflow-auto"><Grid runs={runs.slice(0, SHOWN).toReversed()} names={names} tasks={tasks} picked={{ run, task }} link={link} /></div><div className="border-t border-line"><Legend keys={['completed', 'running', 'waiting', 'retrying', 'failed', 'cancelled', 'none', 'skipped']} /></div></>}
        </section>
        {picked && detail.data ? <TaskPanel key={picked.id} task={picked} detail={detail.data} reload={reload} />
          : detail.data ? <RunPanel key={detail.data.run.id} detail={detail.data} definition={workflow.latest} link={link} reload={reload} />
            : <WorkflowPanel workflow={workflow} runs={runs} tasks={tasks} names={names} source={source} reload={reload} />}
      </div>
    </main>
  );
}

function Head({ workflow, run, task, link, reload }: { workflow: Workflow; run?: Run; task?: string; link: (run: string, task?: string) => string; reload: () => void }) {
  const [open, setOpen] = useState<'start' | 'schedule' | 'share' | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const d = workflow.latest;
  useEffect(() => { document.title = `${[task, workflow.name].filter(Boolean).join(', ')} - Orka`; }, [task, workflow.name]);
  const crumb = 'text-muted before:mx-2 before:text-line before:content-["/"]';
  return (
    <header className="border-b border-line bg-surface px-4 py-3 md:px-5">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        {d.manageable && <PauseSwitch definition={d} onChanged={(problem) => { setMessage(problem ?? null); reload(); }} />}
        <nav aria-label="Where you are" className="min-w-0 flex-1">
          <p className="truncate text-[13px]"><Link to="/workflows" className="link">Workflows</Link>{run && <span className={crumb}><Link to={`/workflows/${d.id}`} className="link">{workflow.name}</Link></span>}{run && task && <span className={crumb}><Link to={link(run.id)} className="link">Run of {moment(run.startedAt)}</Link></span>}</p>
          <h1 className="truncate text-lg font-semibold" style={{ fontStretch: '92%' }}>{task ?? (run ? `Run of ${moment(run.startedAt)}` : workflow.name)}</h1>
        </nav>
        <button type="button" className="btn btn-line" disabled={!d.manageable} onClick={() => setOpen('schedule')} title={d.nextRunAt ? `Next: ${new Date(d.nextRunAt).toLocaleString()}` : undefined}><CalendarClock size={15} /><span className="max-sm:sr-only">{scheduleText(d)}</span></button>
        {d.manageable && <button type="button" className="btn btn-line" onClick={() => setOpen('share')}><Users size={15} /><span className="max-sm:sr-only">Share{d.grants.length > 0 ? ` (${d.grants.length})` : ''}</span></button>}
        <button type="button" className="btn btn-line" disabled={!d.openable} onClick={() => void openInBuilder(d).catch((e: Error) => setMessage(e.message))}><SquarePen size={15} /><span className="max-sm:sr-only">Edit</span></button>
        <button type="button" className="btn btn-ink" disabled={d.paused || !d.startable} title={d.paused ? 'It is paused' : undefined} onClick={() => setOpen('start')}><Play size={15} />Start</button>
      </div>
      {d.scheduleProblem && <p className="mt-2 font-medium" style={{ color: 'var(--failed)' }}>The last scheduled run was not started: {d.scheduleProblem}.</p>}
      {message && <p role="alert" className="mt-2 font-medium">{message}</p>}
      {open === 'start' && <StartDialog definition={d} onClose={() => setOpen(null)} />}
      {open === 'share' && <ShareDialog definition={d} onClose={() => setOpen(null)} onChanged={reload} />}
      {open === 'schedule' && <ScheduleDialog definition={d} onClose={() => setOpen(null)} onChanged={reload} />}
    </header>
  );
}

function Picture({ doc, loaded, detail, picked, onPick }: { doc: ReturnType<typeof openSource> | null; loaded: boolean; detail?: RunDetail; picked: string; onPick?: (task: string) => void }) {
  // The canvas is redrawn only when something changed, not with every look at the server.
  const looks = detail ? statesOf(detail, staysOf(detail, Date.now())) : nothing;
  const same = JSON.stringify([[...looks.went], [...looks.at], detail?.run.status, picked]);
  const view = useMemo(() => {
    const status = detail?.run.status;
    return doc && { doc, went: looks.went, at: looks.at, end: status === 'COMPLETED' ? 'completed' as const : status === 'FAILED' && !detail?.run.reason ? 'failed' as const : undefined, picked: picked || undefined, onPick };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [doc, same]);
  const stuck = useMemo((): Problem[] => {
    if (!view || detail?.run.status !== 'FAILED' || !detail.run.reason) return [];
    const names = new Map(view.doc.tasks.map((t) => [t.id, t.name]));
    return view.doc.states.filter((s) => !['done', 'cancelled'].includes(kindOf(s)) && view.at.has(stateKey(names.get(s.task) ?? '', s.name))).map((s) => ({ level: 'error', text: 'The run stopped here', target: s.id }));
  }, [view, detail?.run.status, detail?.run.reason]);
  if (!view) return <div className="p-4"><Empty>{loaded ? 'There is no drawing of this workflow, or you may not see it.' : 'Loading the drawing'}</Empty></div>;
  return <section aria-label="Workflow" className="canvas-view h-[55vh] min-h-0 lg:h-auto lg:flex-1"><ReactFlowProvider><Canvas key={doc!.name + doc!.version} problems={stuck} view={view} /></ReactFlowProvider></section>;
}

const Side = ({ label, children }: { label: string; children: ReactNode }) => <aside aria-label={label} className="flex min-w-0 flex-1 flex-col bg-surface lg:overflow-y-auto">{children}</aside>;

// ---- the workflow ----
function WorkflowPanel({ workflow, runs, tasks, names, source, reload }: { reload: () => void; workflow: Workflow; runs: Run[]; tasks: Map<string, Map<string, Task>>; names: string[]; source?: string }) {
  const [tab, setTab] = useParam('tab');
  const d = workflow.latest;
  const ended = runs.filter((r) => isOver(r.status));
  const good = ended.filter((r) => r.status === 'COMPLETED');
  const typical = good.map((r) => Date.parse(r.completedAt) - Date.parse(r.startedAt)).sort((a, b) => a - b)[Math.floor(good.length / 2)];
  const failed = runs.filter((r) => r.status === 'FAILED');
  const latest = (name: string) => runs.map((r) => tasks.get(r.id)?.get(name)).filter((t) => t !== undefined).slice(0, 14).reverse();
  const Fact = ({ name, children }: { name: string; children: ReactNode }) => <div><dt className="text-muted">{name}</dt><dd className="font-semibold">{children}</dd></div>;
  return (
    <Side label="Workflow details">
      <Tabs label="Workflow" value={tab} onChange={setTab} options={[['', 'Overview'], ['runs', 'Runs'], ['tasks', 'Tasks'], ['versions', 'Versions'], ['code', 'Code']]} />
      {tab === '' && (
        <div className="space-y-6 p-5">
          {d.description && <p>{d.description}</p>}
          <dl className="grid grid-cols-2 gap-x-6 gap-y-4 xl:grid-cols-4">
            <Fact name="Last run">{runs[0] ? <Link to={`/runs/${runs[0].id}`} className="link"><Time at={runs[0].startedAt} /></Link> : 'Never'}</Fact>
            <Fact name="Next run">{d.nextRunAt ? moment(d.nextRunAt) : d.paused ? 'Paused' : 'By hand'}</Fact>
            <Fact name="Completed">{ended.length ? `${Math.round((good.length / ended.length) * 100)}% of ${ended.length}` : 'None yet'}</Fact>
            <Fact name="Usually takes">{typical === undefined ? 'Not known yet' : duration(new Date(0).toISOString(), new Date(typical).toISOString())}</Fact>
          </dl>
          {runs.length > 0 && <section><h2 className="mb-2 font-semibold">Recent runs</h2><RunBars runs={runs.slice(0, 40).toReversed()} height={72} /></section>}
          <section><h2 className="mb-2 font-semibold">Stopped or failed lately</h2>
            {failed.length === 0 ? <p className="text-muted">None.</p> : <ul className="list">{failed.slice(0, 5).map((r) => <li key={r.id}><Link to={`/runs/${r.id}`} className="list-row items-start!"><Square status="failed" /><span className="min-w-0 flex-1">{r.reason || 'It reached the point where it counts as failed.'}</span><span className="text-muted"><Time at={r.completedAt} /></span></Link></li>)}</ul>}
          </section>
        </div>
      )}
      {tab === '' && d.manageable && <div className="mt-auto border-t border-line p-5"><Archive definition={d} reload={reload} /></div>}
      {tab === 'runs' && <div className="overflow-x-auto"><table className="table"><thead><tr><th>Run</th><th>Status</th><th>Took</th><th>Started by</th></tr></thead><tbody>{runs.slice(0, 200).map((r) => <tr key={r.id}><td><Link to={`/runs/${r.id}`} className="link font-medium">{moment(r.startedAt)}</Link></td><td><Badge status={runStatus(r)}>{runWord(r)}</Badge></td><td>{duration(r.startedAt, r.completedAt)}</td><td>{r.scheduled ? 'Schedule' : r.startedBy}</td></tr>)}</tbody></table>{runs.length === 0 && <p className="p-5 text-muted">No runs yet.</p>}</div>}
      {tab === 'tasks' && <ul className="divide-y divide-line">{names.map((name) => <li key={name} className="flex flex-wrap items-center gap-3 px-5 py-3"><span className="min-w-32 flex-1 font-medium">{name}</span><span className="flex gap-1">{latest(name).map((t) => <Link key={t.id} to={`/runs/${t.run}?${new URLSearchParams({ task: name })}`} aria-label={`${taskWord(t)}, ${moment(t.startedAt)}`} title={taskWord(t)}><Square status={taskStatus(t)} /></Link>)}</span></li>)}</ul>}
      {tab === 'versions' && <Versions workflow={workflow} runs={runs} />}
      {tab === 'code' && <pre tabIndex={0} aria-label="Definition" className="m-4 overflow-auto rounded-md bg-[#0d1520] p-3 font-mono text-[13px] leading-relaxed text-[#dbe5ee]">{pretty(source)}</pre>}
    </Side>
  );
}
const COMPARED = 10;
function Versions({ workflow, runs }: { workflow: Workflow; runs: Run[] }) {
  const { versions } = workflow;
  const docs = useLive(() => Promise.all(versions.slice(0, COMPARED + 1).map(async (v) => { try { return v.openable ? openSource(await definitionSource(v.id)) : null; } catch { return null; } })), versions.map((v) => v.id).join(), 3_600_000).data;
  /** Null when either of the two cannot be shown. */
  const changed = (i: number) => { const [now, before] = [docs?.[i], docs?.[i + 1]]; try { return now && before ? changes(before, now) : null; } catch { return null; } };
  return (
    <ul className="divide-y divide-line">
      {versions.map((v, i) => {
        const list = changed(i);
        return (
          <li key={v.id} className="flex items-start gap-3 px-5 py-3">
            <div className="min-w-0 flex-1">
              <span className="font-medium">Version {v.version || 1}</span>{i === 0 && <span className="ml-2 text-muted">newest, the one that starts</span>}
              <span className="block text-muted">{v.createdAt ? <>Published <Time at={v.createdAt} /></> : 'Published before Orka kept dates'}, {runs.filter((r) => r.definition === v.id).length} runs</span>
              {list && (list.length ? <><p className="mt-2 text-muted">Changed</p><ul aria-label={`Changes in version ${v.version || 1}`} className="list-disc space-y-1 pl-5 break-words">{list.map((c, n) => <li key={n}>{c}</li>)}</ul></> : <p className="mt-2">Same as the one before.</p>)}
            </div>
            <button type="button" className="btn btn-line" disabled={!v.openable} onClick={() => void openInBuilder({ ...v, version: versions[0].version })}><SquarePen size={15} />Open</button>
          </li>
        );
      })}
    </ul>
  );
}
function Archive({ definition: d, reload }: { definition: Definition; reload: () => void }) {
  const [message, setMessage] = useState<string | null>(null);
  return (
    <div className="flex flex-wrap items-center gap-3">
      <p className="min-w-48 flex-1 text-muted">{d.archived ? 'This workflow is archived. It is paused and not in the list.' : 'No longer needed? Archiving pauses it and takes it off the list. Nothing is deleted.'}</p>
      <button type="button" className="btn btn-line" onClick={() => void saveWorkflowSettings(d.id, { archived: !d.archived }).then(reload, (e: Error) => setMessage(e.message))}>{d.archived ? <ArchiveRestore size={15} /> : <ArchiveIcon size={15} />}{d.archived ? 'Bring back' : 'Archive'}</button>
      {message && <p role="alert" className="basis-full font-medium">{message}</p>}
    </div>
  );
}
function pretty(source?: string): string {
  if (!source) return source === undefined ? 'Loading' : 'You may not see the definition.';
  const { drawing: _, ...definition } = JSON.parse(source) as Record<string, unknown>;
  return JSON.stringify(definition, null, 2);
}

// ---- one run ----
function RunPanel({ detail, definition: d, link, reload }: { detail: RunDetail; definition: Definition; link: (run: string, task?: string) => string; reload: () => void }) {
  const { run: r, tasks } = detail;
  const [tab, setTab] = useParam('tab');
  const [asking, setAsking] = useState(false);
  const [again, setAgain] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const cancel = () => void cancelRun(r.id).then(() => { setAsking(false); reload(); }, (e: Error) => setMessage(e.message));
  return (
    <Side label="Run">
      <div className="border-b border-line p-4">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
          <span role="status"><Badge status={runStatus(r)}>{runWord(r)}</Badge></span>
          <span className="text-muted">{r.scheduled ? 'Started by its schedule ' : r.startedBy ? `Started by ${r.startedBy} ` : 'Started '}<Time at={r.startedAt} />{r.completedAt ? `, took ${duration(r.startedAt, r.completedAt)}` : ''}</span>
          {r.controllable && !isOver(r.status) && (asking
            ? <span className="ml-auto flex items-center gap-2">End this run?<button type="button" className="btn btn-danger py-1!" autoFocus onClick={cancel}>Cancel the run</button><button type="button" className="btn py-1!" onClick={() => setAsking(false)}>Keep it</button></span>
            : <button type="button" className="btn btn-line ml-auto py-1!" onClick={() => setAsking(true)}><CircleStop size={15} />Cancel run</button>)}
          {isOver(r.status) && d.startable && !d.paused && <button type="button" className="btn btn-line ml-auto py-1!" onClick={() => setAgain(true)}><RotateCw size={15} />Start again</button>}
          {again && <StartDialog definition={d} onClose={() => setAgain(false)} like={{ people: Object.fromEntries(tasks.filter((t) => t.assignees.length > 0).map((t) => [t.name, t.assignees])), variables: r.variables }} />}
        </div>
        {r.status === 'FAILED' && <p className="mt-3 rounded-md border p-3" style={{ borderColor: 'var(--failed)' }}>{r.reason ? <><b>Orka stopped this run.</b> {r.reason} Retry the task, or open the workflow in the builder and add a wire from there.</> : 'It reached the point where the workflow counts as failed.'}</p>}
        {r.status === 'CANCELLED' && r.reason && <p className="mt-2">{r.reason}</p>}
        {message && <p role="alert" className="mt-3 font-medium">{message}</p>}
      </div>
      <Tabs label="Run" value={tab} onChange={setTab} options={[['', 'Tasks'], ['timeline', 'Timeline'], ['events', 'Events'], ['details', 'Details']]} />
      {tab === '' && <div className="space-y-3 p-4">{tasks.map((t) => <TaskCard key={t.id} task={t} to={link(r.id, t.name)} reload={reload} />)}</div>}
      {tab === 'timeline' && <Timeline detail={detail} link={(t) => link(r.id, t)} />}
      {tab === 'events' && <Events events={detail.events} />}
      {tab === 'details' && (
        <div className="space-y-5 p-5">
          <Values values={[['Run', r.id], ['Version', r.version || 1], ['Started', new Date(r.startedAt).toLocaleString()], ...(r.completedAt ? [['Ended', new Date(r.completedAt).toLocaleString()] as [string, string]] : [])]} />
          <section><h2 className="mb-2 font-semibold">Variables</h2>{Object.keys(r.variables).length ? <Values values={Object.entries(r.variables)} /> : <p className="text-muted">This workflow has none.</p>}</section>
        </div>
      )}
    </Side>
  );
}

function TaskCard({ task: t, to, reload }: { task: TaskDetail; to: string; reload: () => void }) {
  return (
    <section aria-label={t.name} className="rounded-lg border border-line p-3">
      <div className="flex items-start gap-2"><h2 className="min-w-0 flex-1 font-semibold break-words"><Link to={to} className="hover:text-accent">{t.name}</Link></h2><Badge status={taskStatus(t)}>{taskWord(t)}</Badge></div>
      {t.state && <p className="text-muted">At “{t.state}”{t.retries > 0 ? `, ${t.retries} ${t.retries === 1 ? 'retry' : 'retries'}` : ''}{t.dueAt && <span className="ml-3"><Due at={t.dueAt} /></span>}</p>}
      {t.waitingSince && given(t).length > 0 && <div className="mt-3 border-y border-line py-3"><Values values={given(t)} /></div>}
      {t.waitingForYou && <div className="mt-3"><Answer key={t.waitingSince} taskRun={t.id} schema={t.schema} given={t.input} onSent={reload} /></div>}
      {Object.keys(t.output).length > 0 && <div className="mt-2 border-t border-line pt-2"><Values values={Object.entries(t.output)} /></div>}
      <RetryButton task={t} reload={reload} />
      {t.assignable && !['COMPLETED', 'CANCELLED'].includes(t.status) && <Assignees task={t} reload={reload} />}
    </section>
  );
}
/** Who the task was given to, for those who may change it. */
function Assignees({ task: t, reload }: { task: TaskDetail; reload: () => void }) {
  const [text, setText] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const save = (e: FormEvent) => { e.preventDefault(); void assignTask(t.id, splitNames(text ?? '')).then(() => { setText(null); setMessage(null); reload(); }, (error: Error) => setMessage(error.message)); };
  if (text === null) return <p className="mt-2 flex items-center gap-2 text-[13px] text-muted">{t.assignees.length ? `Given to ${t.assignees.join(', ')}` : 'Given to nobody in particular'}<button type="button" className="link" onClick={() => setText(t.assignees.length ? `${t.assignees.join(', ')}, ` : '')}>Change</button></p>;
  return (
    <form onSubmit={save} className="mt-3 space-y-2">
      <PeopleInput label="Who does this task" value={text} onChange={setText} />
      {message && <p role="alert" className="font-medium">{message.charAt(0).toUpperCase() + message.slice(1)}</p>}
      <div className="flex gap-2"><button type="submit" className="btn btn-ink py-1!">Save</button><button type="button" className="btn py-1!" onClick={() => { setText(null); setMessage(null); }}>Cancel</button></div>
    </form>
  );
}
function RetryButton({ task: t, reload }: { task: TaskDetail; reload: () => void }) {
  const [message, setMessage] = useState<string | null>(null);
  if (!t.retryable) return null;
  return <div className="mt-3"><button type="button" className="btn btn-line" onClick={() => void retryTask(t.id).then(reload, (e: Error) => setMessage(e.message))}><RotateCw size={15} />{t.kind === 'WAITING_FOR_INPUT' ? 'Ask again' : 'Run the script again'}</button>{message && <p role="alert" className="mt-2 font-medium">{message}</p>}</div>;
}

const EVENTS: Record<RunEvent['kind'], (e: RunEvent) => string> = {
  STARTED: () => 'Run started', ENTERED: (e) => `Entered “${e.state}”`, ANSWERED: (e) => `Answered “${e.state}”`, SCRIPT_RETRIED: (e) => `Script of “${e.state}” tried again`,
  SCRIPT_FINISHED: (e) => `Script of “${e.state}” finished`, SCRIPT_FAILED: (e) => `Script of “${e.state}” failed`, TIMED_OUT: (e) => `Nobody answered “${e.state}” in time`, ASSIGNED: () => 'Given to other people', TASK_RETRIED: (e) => `“${e.state}” done again`,
  COMPLETED: () => 'Run completed', FAILED: () => 'Run failed', STOPPED: () => 'Run stopped', CANCELLED: () => 'Run cancelled',
};
function Events({ events }: { events: RunEvent[] }) {
  if (events.length === 0) return <p className="p-5 text-muted">Orka did not keep a history when this ran.</p>;
  return (
    <div className="overflow-x-auto"><table className="table"><thead><tr><th>When</th><th>Task</th><th>What</th><th>Who</th></tr></thead>
      <tbody>{events.toReversed().map((e, i) => <tr key={i} className="align-top"><td className="whitespace-nowrap text-muted"><time dateTime={e.at} title={new Date(e.at).toLocaleString()}>{new Date(e.at).toLocaleTimeString()}</time></td><td>{e.task}</td><td>{(EVENTS[e.kind] ?? (() => e.kind))(e)}{e.message && <span className="block text-muted">{e.message}</span>}</td><td>{e.actor}</td></tr>)}</tbody></table></div>
  );
}

// ---- one task of a run ----
function TaskPanel({ task: t, detail, reload }: { task: TaskDetail; detail: RunDetail; reload: () => void }) {
  const [tab, setTab] = useParam('tab');
  const events = detail.events.filter((e) => e.task === t.name);
  const inputs = Object.entries(t.input), outputs = Object.entries(t.output);
  return (
    <Side label="Task">
      <div className="border-b border-line p-4">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1"><span role="status"><Badge status={taskStatus(t)}>{taskWord(t)}</Badge></span>
          <span className="text-muted">{t.state && `At “${t.state}”`}{t.startedAt && <>, started <Time at={t.startedAt} /></>}{t.retries > 0 ? `, ${t.retries} ${t.retries === 1 ? 'retry' : 'retries'}` : ''}</span></div>
        <RetryButton task={t} reload={reload} />
      </div>
      <Tabs label="Task" value={tab} onChange={setTab} options={[['', 'Data'], ['logs', 'Logs'], ['events', 'Events']]} />
      {tab === '' && (
        <div className="space-y-6 p-5">
          {t.waitingForYou ? <>{given(t).length > 0 && <Values values={given(t)} />}<Answer key={t.waitingSince} taskRun={t.id} schema={t.schema} given={t.input} onSent={reload} /></>
            : <section><h2 className="mb-2 font-semibold">{t.kind === 'WAITING_FOR_INPUT' ? 'Answer' : 'Input'}</h2>{inputs.length ? <Values values={inputs} /> : <p className="text-muted">{t.waitingSince ? 'Not answered yet.' : 'Nothing.'}</p>}</section>}
          {!t.waitingSince && <section><h2 className="mb-2 font-semibold">Output</h2>{outputs.length ? <Values values={outputs} /> : <p className="text-muted">Nothing.</p>}</section>}
          <p className="text-muted">These belong to {t.state ? `“${t.state}”, where the task is now` : 'the state the task is in'}.</p>
        </div>
      )}
      {tab === 'logs' && <Logs task={t.id} name={t.name} />}
      {tab === 'events' && <Events events={events} />}
    </Side>
  );
}
