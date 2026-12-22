import { ReactFlowProvider } from '@xyflow/react';
import { useMemo } from 'react';
import { definitionSource, isOver, run, type Run, type TaskDetail } from '../api';
import { useLive } from '../live';
import { openSource } from '../model/source';
import { kindOf } from '../model/types';
import type { Problem } from '../model/validate';
import { Link } from '../router';
import { Answer } from '../ui/Answer';
import { Canvas } from '../ui/Canvas';
import { Loading, Page, Status, Time, Values } from '../ui/page';
import { took } from './Runs';

/** A run on the canvas of its workflow, with every task beside it. */
export function RunPage({ id }: { id: string }) {
  const { data, problem, reload } = useLive(() => run(id), id, 3000);
  const definition = data?.run.definition;
  // A definition never changes, so its drawing is loaded once.
  const drawn = useLive(async () => (definition ? { text: await definitionSource(definition).catch(() => '') } : undefined), definition ?? '', 3_600_000).data;
  if (!data) return <Page title="Workflow run"><Loading problem={problem} /></Page>;
  return (
    <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-y-auto lg:flex-row lg:overflow-visible">
      {drawn && <Picture text={drawn.text} run={data.run} tasks={data.tasks} />}
      <RunPanel run={data.run} tasks={data.tasks} problem={problem} reload={reload} alone={!!drawn && !drawn.text} />
    </div>
  );
}

function Picture({ text, run: r, tasks }: { text: string; run: Run; tasks: TaskDetail[] }) {
  const doc = useMemo(() => { try { return text ? openSource(text) : null; } catch { return null; } }, [text]);
  const at = JSON.stringify(tasks.filter((t) => t.state).map((t) => ({ task: t.name, state: t.state })));
  const view = useMemo(() => (doc ? { doc, at: JSON.parse(at) as { task: string; state: string }[] } : null), [doc, at]);
  const stuck = useMemo((): Problem[] => {
    if (!view || r.status !== 'FAILED' || !r.reason) return [];
    return view.doc.states.filter((s) => !['done', 'cancelled'].includes(kindOf(s)) && view.at.some((a) => a.state === s.name && a.task === view.doc.tasks.find((t) => t.id === s.task)?.name))
      .map((s) => ({ level: 'error', text: 'The run stopped here', target: s.id }));
  }, [view, r.status, r.reason]);
  if (!view) return null;
  return <section aria-label="Workflow" className="canvas-view h-[55vh] shrink-0 lg:h-auto lg:min-w-0 lg:flex-1"><ReactFlowProvider><Canvas problems={stuck} view={view} /></ReactFlowProvider></section>;
}

function RunPanel({ run: r, tasks, problem, reload, alone }: { run: Run; tasks: TaskDetail[]; problem: string | null; reload: () => void; alone: boolean }) {
  const over = isOver(r.status);
  return (
    <aside aria-label="Run" className={`bg-surface lg:overflow-y-auto ${alone ? 'mx-auto w-full max-w-2xl border-x border-line' : 'shrink-0 border-line max-lg:border-t lg:w-92 lg:border-l'}`}>
      <div className="border-b border-line p-4">
        <Link to="/runs" className="text-muted underline">Workflow runs</Link>
        <h1 className="mt-1 text-lg font-semibold">{r.name}</h1>
        <p className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1"><span role="status" className="font-medium"><Status status={r.status} reason={r.reason} /></span><span className="text-muted">{r.startedBy ? `Started by ${r.startedBy} ` : 'Started '}<Time at={r.startedAt} />{over && took(r) ? `, took ${took(r)}` : ''}</span></p>
        {over && r.status === 'FAILED' && <p className="mt-3 rounded-md border border-ink p-3">{r.reason ? <><b>Orka stopped this run.</b> {r.reason} To change that, open the workflow in the builder and add a wire from there.</> : 'It reached the point where the workflow counts as failed.'}</p>}
        {alone && <p className="mt-3 text-muted">This workflow is older than the builder, so there is no drawing of it.</p>}
        {problem && <p role="alert" className="mt-3 font-medium">{problem}</p>}
      </div>
      <div className="space-y-3 p-4">
        {tasks.map((t) => (
          <section key={t.id} aria-label={t.name} className="rounded-md border border-line p-3">
            <div className="flex items-start gap-2"><h2 className="min-w-0 flex-1 font-semibold break-words"><Link to={`/tasks/${t.id}`} className="hover:underline">{t.name}</Link></h2>{t.waitingSince ? <span className="whitespace-nowrap">{t.waitingForYou ? 'Waiting for you' : 'Waiting'}</span> : over && t.status === 'RUNNING' ? <Status status="FAILED" reason="stopped" /> : <Status status={t.state ? t.status : ''} />}</div>
            {t.state && <p className="text-muted">At “{t.state}”{t.retries > 0 ? `, ${t.retries} ${t.retries === 1 ? 'retry' : 'retries'}` : ''}</p>}
            {t.waitingForYou && <div className="mt-3"><Answer key={t.waitingSince} taskRun={t.id} schema={t.schema} given={t.input} onSent={reload} /></div>}
            {Object.keys(t.output).length > 0 && <div className="mt-2 border-t border-line pt-2"><Values values={Object.entries(t.output)} /></div>}
          </section>
        ))}
      </div>
    </aside>
  );
}
