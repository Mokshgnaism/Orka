import { runs, tasks, type Run } from '../api';
import { useLive } from '../live';
import { Link } from '../router';
import { Empty, Loading, Mark, Page, Time } from '../ui/page';
import { TaskRow } from '../ui/TaskRow';

export function Dashboard() {
  const { data, problem } = useLive(async () => { const [r, t] = await Promise.all([runs(), tasks()]); return { runs: r, tasks: t }; });
  if (!data) return <Page title="Dashboard"><Loading problem={problem} /></Page>;
  const mine = data.tasks.filter((t) => t.waitingForYou).sort((a, b) => a.waitingSince.localeCompare(b.waitingSince));
  const count = (...status: Run['status'][]) => data.runs.filter((r) => status.includes(r.status)).length;
  const stopped = data.runs.filter((r) => r.status === 'FAILED');
  const retried = data.tasks.filter((t) => t.retries > 0 && t.status === 'RUNNING');
  const cancelled = data.tasks.filter((t) => t.status === 'CANCELLED');
  return (
    <Page title={mine.length === 0 ? 'Nothing is waiting for you' : mine.length === 1 ? 'One task is waiting for you' : `${mine.length} tasks are waiting for you`}>
      {problem && <p role="alert" className="mb-4 font-medium">{problem}</p>}
      {mine.length > 0 && <ul className="list">{mine.slice(0, 5).map((t) => <TaskRow key={t.id} task={t} />)}</ul>}
      {mine.length > 5 && <Link to="/tasks" className="btn mt-2">All {mine.length} tasks</Link>}
      {data.runs.length === 0 ? (
        <Empty>
          <p className="mb-3">No workflow has run yet. Draw one and try it, or start one that someone shared with you.</p>
          <div className="flex gap-2"><Link to="/builder" className="btn btn-ink">Open the builder</Link><Link to="/workflows" className="btn btn-line">See workflows</Link></div>
        </Empty>
      ) : (
        <>
          <h2 className="mb-2 mt-9 text-lg font-semibold">Workflow runs</h2>
          <div className="flex flex-wrap gap-2">
            {([['RUNNING', 'running', count('RUNNING', 'CREATED')], ['COMPLETED', 'completed', count('COMPLETED')], ['FAILED', 'stopped or failed', count('FAILED')]] as const).map(([status, word, n]) => (
              <Link key={status} to={`/runs?status=${status}`} className="btn btn-line px-4! py-2.5!"><Mark status={status} /><b>{n}</b>{word}</Link>
            ))}
          </div>
          <div className="mt-9 grid gap-x-8 gap-y-9 lg:grid-cols-2">
            <section aria-label="Stopped or failed">
              <h2 className="mb-2 text-lg font-semibold">Stopped or failed lately</h2>
              {stopped.length === 0 ? <Empty>No run has stopped or failed.</Empty> : (
                <ul className="list">{stopped.slice(0, 5).map((r) => (
                  <li key={r.id}><Link to={`/runs/${r.id}`} className="list-row items-start!">
                    <span className="min-w-0 flex-1"><span className="block font-semibold">{r.name}</span><span className="block text-muted">{r.reason || 'It reached the point where it counts as failed.'}</span></span>
                    <span className="text-muted"><Time at={r.completedAt} /></span>
                  </Link></li>
                ))}</ul>
              )}
            </section>
            <section aria-label="Tasks to look at">
              <h2 className="mb-2 text-lg font-semibold">Retried or cancelled tasks</h2>
              {retried.length + cancelled.length === 0 ? <Empty>No task had to be retried or was cancelled.</Empty> : <ul className="list">{[...retried, ...cancelled].slice(0, 5).map((t) => <TaskRow key={t.id} task={t} />)}</ul>}
            </section>
          </div>
          <h2 className="mb-2 mt-9 text-lg font-semibold">Latest</h2>
          <ul className="list">{data.runs.slice(0, 5).map((r) => (
            <li key={r.id}><Link to={`/runs/${r.id}`} className="list-row"><Mark status={r.status} /><span className="min-w-0 flex-1 truncate font-semibold">{r.name}</span><span className="text-muted"><Time at={r.startedAt} /></span></Link></li>
          ))}</ul>
        </>
      )}
    </Page>
  );
}
