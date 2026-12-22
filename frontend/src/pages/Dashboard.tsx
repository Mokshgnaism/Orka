import { definitions, health, isOver, runs, tasks, type Run } from '../api';
import { EXAMPLES } from '../examples';
import { useLive } from '../live';
import { emptyDoc } from '../model/types';
import { groupVersions } from '../model/workflows';
import { Link, navigate, useParam } from '../router';
import { useStore } from '../store';
import { Choices, Empty, Loading, Page, Time } from '../ui/page';
import { STATUS, Square, runStatus, taskStatus, type StatusKey } from '../ui/status';
import { TaskRow, mostUrgent } from '../ui/TaskRow';

const DAY = 86_400_000;
const SPANS: Record<string, number> = { '': DAY, week: 7 * DAY, month: 30 * DAY, all: Infinity };

export function Dashboard() {
  const { data, problem } = useLive(async () => { const [r, t, d] = await Promise.all([runs(), tasks(), definitions()]); return { runs: r, tasks: t, workflows: groupVersions(d).filter((w) => !w.latest.archived) }; });
  const [span, setSpan] = useParam('time');
  if (!data) return <Page title="Dashboard"><Loading problem={problem} /></Page>;
  const mine = data.tasks.filter((t) => t.waitingForYou).sort(mostUrgent);
  const stopped = data.runs.filter((r) => r.status === 'FAILED');
  const retried = data.tasks.filter((t) => t.retries > 0 && !isOver(t.runStatus));
  const since = Date.now() - (SPANS[span] ?? DAY);
  const recent = data.runs.filter((r) => Date.parse(r.startedAt) >= since);
  const ids = new Set(recent.map((r) => r.id));
  const scheduled = data.workflows.filter((w) => w.latest.cron && !w.latest.paused).length;
  const Card = ({ to, status, n, word }: { to: string; status?: StatusKey; n: number; word: string }) => <Link to={to} className="flex min-w-36 flex-1 items-center gap-3 rounded-lg border border-line bg-surface px-4 py-3 hover:bg-sunken">{status && <Square status={status} size={22} />}<span><b className="block text-xl leading-6">{n}</b><span className="text-muted">{word}</span></span></Link>;
  return (
    <Page title={mine.length === 0 ? 'Nothing is waiting for you' : mine.length === 1 ? 'One task is waiting for you' : `${mine.length} tasks are waiting for you`}>
      {problem && <p role="alert" className="mb-4 font-medium">{problem}</p>}
      {mine.length > 0 && <ul className="list">{mine.slice(0, 5).map((t) => <TaskRow key={t.id} task={t} />)}</ul>}
      {mine.length > 5 && <Link to="/tasks" className="btn mt-2">All {mine.length} tasks</Link>}
      {data.runs.length === 0 ? (
        <div className="rounded-lg border border-line bg-surface p-6">
          <h2 className="mb-1 text-base font-semibold">No workflow has run yet</h2>
          <p className="mb-4 max-w-prose text-muted">A workflow says who is asked what, which scripts run, and what leads to what. Begin with an example and press “Try it”, or with an empty one.</p>
          <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
            {[...EXAMPLES, { name: 'Empty workflow', hint: 'Draw your own from the start', make: emptyDoc }].map((x) => (
              <li key={x.name}><button type="button" className="flex h-full w-full flex-col items-start rounded-lg border border-line p-4 text-left hover:border-accent hover:bg-sunken" onClick={() => { useStore.getState().load(x.make()); navigate('/builder'); }}><span className="block font-semibold text-accent">{x.name}</span><span className="mt-1 block text-muted">{x.hint}</span></button></li>
            ))}
          </ul>
          {data.workflows.length > 0 && <p className="mt-4"><Link to="/workflows" className="link">Or start one of the {data.workflows.length} workflows you can see</Link></p>}
        </div>
      ) : (
        <>
          <div className="mt-6 flex flex-wrap gap-3">
            <Card to="/runs?status=RUNNING" status="running" n={data.runs.filter((r) => !isOver(r.status)).length} word="runs going on" />
            <Card to="/workflows?show=failed" status="failed" n={data.workflows.filter((w) => data.runs.find((r) => w.versions.some((v) => v.id === r.definition))?.status === 'FAILED').length} word="workflows whose last run failed" />
            <Card to="/workflows?show=active" n={data.workflows.filter((w) => !w.latest.paused).length} word="active workflows" />
            <Card to="/workflows" n={scheduled} word="on a schedule" />
          </div>
          <Health />
          <section aria-label="History" className="mt-8">
            <div className="mb-2 flex flex-wrap items-center gap-3"><h2 className="text-base font-semibold">History</h2><Choices label="Time" value={span} onChange={setSpan} options={[['', '24 hours'], ['week', '7 days'], ['month', '30 days'], ['all', 'All']]} /></div>
            <div className="grid gap-3 lg:grid-cols-2">
              <Shares title="Runs" all={recent.map(runStatus)} keys={['completed', 'running', 'failed', 'cancelled']} />
              <Shares title="Tasks" all={data.tasks.filter((t) => ids.has(t.run)).map(taskStatus)} keys={['completed', 'running', 'retrying', 'waiting', 'failed', 'cancelled', 'none', 'skipped']} />
            </div>
          </section>
          <div className="mt-8 grid gap-x-6 gap-y-8 lg:grid-cols-2">
            <section aria-label="Stopped or failed">
              <h2 className="mb-2 text-base font-semibold">Stopped or failed lately</h2>
              {stopped.length === 0 ? <Empty>No run has stopped or failed.</Empty> : <ul className="list">{stopped.slice(0, 5).map((r) => <RunRow key={r.id} run={r} />)}</ul>}
            </section>
            <section aria-label="Tasks to look at">
              <h2 className="mb-2 text-base font-semibold">Tasks that needed a retry</h2>
              {retried.length === 0 ? <Empty>No task of a current run had to be retried.</Empty> : <ul className="list">{retried.slice(0, 5).map((t) => <TaskRow key={t.id} task={t} />)}</ul>}
            </section>
          </div>
        </>
      )}
    </Page>
  );
}
const RunRow = ({ run: r }: { run: Run }) => (
  <li><Link to={`/runs/${r.id}`} className="list-row items-start!"><Square status={runStatus(r)} /><span className="min-w-0 flex-1"><span className="block font-semibold">{r.name}</span><span className="block text-muted">{r.reason || 'It reached the point where it counts as failed.'}</span></span><span className="text-muted"><Time at={r.completedAt || r.startedAt} /></span></Link></li>
);

const DOES: Record<string, string> = {
  DefinitionManager: 'publishing workflows', RunManager: 'starting runs, answers and schedules', Automata: 'moving runs on', ScriptExecutor: 'running scripts', NotificationManager: 'alerts and emails', AuthorizationManager: 'almost everything, as permissions cannot be checked',
};
/** Quiet while all is well; says what does not work when a service is down. */
function Health() {
  const services = useLive(health).data;
  if (!services) return null;
  const down = services.filter((s) => !s.running);
  return (
    <section aria-label="Services" className="mt-4 flex flex-wrap items-center gap-x-5 gap-y-1 text-[13px]">
      {services.map((s) => <span key={s.name} className="flex items-center gap-1.5" title={s.lastSeen ? `Last heard of ${new Date(s.lastSeen).toLocaleString()}` : 'Never heard of'}><span className="size-2 rounded-full" style={{ background: s.running ? 'var(--completed)' : 'var(--failed)' }} /><span className={s.running ? 'text-muted' : 'font-semibold'}>{s.name}{s.running ? '' : ' is not running'}</span></span>)}
      {down.length > 0 && <p role="alert" className="basis-full font-medium" style={{ color: 'var(--failed)' }}>Not working now: {down.map((s) => DOES[s.name] ?? s.name).join(', ')}.</p>}
    </section>
  );
}

/** One bar, divided by how things went. */
function Shares({ title, all, keys }: { title: string; all: StatusKey[]; keys: StatusKey[] }) {
  const parts = keys.map((key) => ({ key, n: all.filter((s) => s === key).length })).filter((p) => p.n > 0);
  return (
    <div className="rounded-lg border border-line bg-surface p-4">
      <h3 className="mb-3 font-medium">{title} <span className="text-muted">{all.length}</span></h3>
      <div className="flex h-3 gap-0.5 overflow-hidden rounded-full bg-sunken" aria-hidden>{parts.map((p) => <span key={p.key} style={{ width: `${(p.n / all.length) * 100}%`, minWidth: 4, background: STATUS[p.key].color, opacity: p.key === 'none' || p.key === 'skipped' ? 0.45 : 1 }} />)}</div>
      <ul className="mt-3 flex flex-wrap gap-x-5 gap-y-1.5">{parts.length === 0 ? <li className="text-muted">Nothing in this time.</li> : parts.map((p) => <li key={p.key} className="flex items-center gap-1.5"><Square status={p.key} size={15} /><b>{p.n}</b><span className="text-muted">{STATUS[p.key].word}</span></li>)}</ul>
    </div>
  );
}
