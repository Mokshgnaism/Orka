import { useState } from 'react';
import { isOver, task, tasks, type TaskDetail } from '../api';
import { useLive } from '../live';
import { propertiesOf } from '../model/schema';
import type { Json } from '../model/types';
import { Link } from '../router';
import { Answer } from '../ui/Answer';
import { Due, Empty, Loading, Page, Time, Values } from '../ui/page';
import { Badge, taskStatus, taskWord } from '../ui/status';

/** What was given to the task beforehand and is not asked again in the form. */
const given = (t: TaskDetail): [string, Json][] => { const asked = new Set(propertiesOf(t.schema).map((p) => p.name)); return Object.entries(t.input).filter(([name]) => !asked.has(name)); };

export function TaskPage({ id }: { id: string }) {
  const { data: t, problem, reload } = useLive(() => task(id), id, 5000);
  const [sent, setSent] = useState(false);
  if (!t) return <Page title="Task" narrow><Loading problem={problem} /></Page>;
  const facts = given(t);
  // The same task may ask something else next.
  const asking = t.waitingForYou && t.waitingSince;
  return (
    <Page title={t.name} narrow>
      <p className="-mt-3 mb-6 text-muted">In <Link to={`/runs/${t.run}?${new URLSearchParams({ task: t.name })}`} className="link font-medium">{t.workflow}</Link>{t.startedAt && <>, started <Time at={t.startedAt} /></>}{t.dueAt && <span className="ml-3"><Due at={t.dueAt} /></span>}</p>
      {problem && <p role="alert" className="mb-4 font-medium">{problem}</p>}
      {sent && <div className="mb-5"><Sent id={id} /></div>}
      {asking && (
        <section aria-label={t.state} className="rounded-lg border border-line bg-surface p-5">
          <h2 className="mb-4 text-lg font-semibold">{t.state}</h2>
          {facts.length > 0 && <div className="mb-5 border-b border-line pb-4"><Values values={facts} /></div>}
          <Answer key={t.waitingSince} taskRun={id} schema={t.schema} given={t.input} onSent={() => { setSent(true); reload(); }} />
        </section>
      )}
      {!asking && !sent && <Closed t={t} />}
    </Page>
  );
}

function Closed({ t }: { t: TaskDetail }) {
  const out = Object.entries(t.output), into = Object.entries(t.input);
  return (
    <div className="space-y-5">
      <Empty>
        <p className="font-medium text-ink">{t.waitingSince ? `"${t.state}" waits for someone else's answer.` : isOver(t.runStatus) ? 'This workflow has ended, so the task needs no answer.' : t.state ? 'This task does not need an answer now.' : 'This task has not started yet.'}</p>
        {t.state && <p className="mt-2 flex flex-wrap gap-x-4">Now at “{t.state}” <Badge status={taskStatus(t)}>{taskWord(t)}</Badge></p>}
      </Empty>
      {into.length > 0 && <section><h2 className="mb-2 font-semibold">Given</h2><Values values={into} /></section>}
      {out.length > 0 && <section><h2 className="mb-2 font-semibold">Result</h2><Values values={out} /></section>}
    </div>
  );
}

function Sent({ id }: { id: string }) {
  const next = useLive(tasks).data?.find((t) => t.waitingForYou && t.id !== id);
  return (
    <div role="status" className="rounded-lg border bg-surface p-5" style={{ borderColor: 'var(--completed)' }}>
      <p className="mb-3 font-semibold">Your answer was sent.</p>
      <div className="flex flex-wrap gap-2">
        {next ? <Link to={`/tasks/${next.id}`} className="btn btn-ink">Next: {next.name}</Link> : <span className="py-1.5 pr-2 text-muted">Nothing else is waiting for you.</span>}
        <Link to="/tasks" className="btn btn-line">All tasks</Link>
      </div>
    </div>
  );
}
