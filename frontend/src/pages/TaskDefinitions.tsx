import { definitions, runs, tasks } from '../api';
import { useLive } from '../live';
import { groupVersions, runsOf, tasksByRun } from '../model/workflows';
import { Link, useParam } from '../router';
import { Empty, Loading, Page } from '../ui/page';
import { Square, taskStatus, taskWord } from '../ui/status';

/** Every task of every workflow you can see, with how much is going on in it. */
export function TaskDefinitions() {
  const { data, problem } = useLive(async () => { const [d, r, t] = await Promise.all([definitions(), runs(), tasks()]); return { definitions: d, runs: r, tasks: tasksByRun(t) }; });
  const [search, setSearch] = useParam('q');
  const rows = (data ? groupVersions(data.definitions).filter((w) => !w.latest.archived) : []).flatMap((workflow) => {
    const own = runsOf(workflow, data!.runs);
    return [...new Set(workflow.versions.flatMap((v) => v.tasks))].map((task) => ({ task, workflow, all: own.map((r) => data!.tasks.get(r.id)?.get(task)).filter((t) => t !== undefined) }));
  }).filter((r) => `${r.task} ${r.workflow.name}`.toLowerCase().includes(search.toLowerCase())).sort((a, b) => a.workflow.name.localeCompare(b.workflow.name) || a.task.localeCompare(b.task));
  return (
    <Page title="Task definitions">
      <input className="field mb-4 w-60!" type="search" aria-label="Search task definitions" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
      {!data ? <Loading problem={problem} /> : rows.length === 0 ? <Empty>{search ? 'No task matches your search.' : 'Tasks appear here once a workflow with them is published.'}</Empty> : (
        <div className="panel">
          <table className="table">
            <thead><tr>{['Task', 'Workflow', 'Active now', 'Waiting for a person', 'Recently'].map((h) => <th key={h} scope="col">{h}</th>)}</tr></thead>
            <tbody>
              {rows.map(({ task, workflow, all }) => {
                const active = all.filter((t) => ['running', 'retrying', 'waiting'].includes(taskStatus(t)));
                return (
                  <tr key={workflow.key + task}>
                    <td className="font-semibold">{task}</td>
                    <td><Link to={`/workflows/${workflow.latest.id}`} className="link">{workflow.name}</Link></td>
                    <td>{active.length > 0 ? <Link to={`/tasks?show=active&q=${encodeURIComponent(task)}`} className="link">{active.length}</Link> : <span className="text-muted">0</span>}</td>
                    <td>{active.filter((t) => t.waitingSince).length || <span className="text-muted">0</span>}</td>
                    <td><span className="flex gap-1">{all.slice(0, 12).reverse().map((t) => <Link key={t.id} to={`/runs/${t.run}?${new URLSearchParams({ task })}`} aria-label={taskWord(t)} title={taskWord(t)}><Square status={taskStatus(t)} /></Link>)}</span></td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Page>
  );
}
