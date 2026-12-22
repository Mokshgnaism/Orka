import { definitions, isOver, tasks } from '../api';
import { useLive } from '../live';
import { Link, useParam } from '../router';
import { Empty, Loading, Page } from '../ui/page';

/** Every task of every workflow you can see, with how much is going on in it. */
export function TaskDefinitions() {
  const { data, problem } = useLive(async () => { const [d, t] = await Promise.all([definitions(), tasks()]); return { definitions: d, tasks: t }; });
  const [search, setSearch] = useParam('q');
  const going = new Map<string, { active: number; waiting: number }>();
  data?.tasks.filter((t) => t.state && !isOver(t.runStatus) && !isOver(t.status)).forEach((t) => {
    const key = JSON.stringify([t.workflow, t.name]);
    const now = going.get(key) ?? { active: 0, waiting: 0 };
    going.set(key, { active: now.active + 1, waiting: now.waiting + (t.waitingSince ? 1 : 0) });
  });
  // Versions of a workflow repeat its tasks; runs do not say which version they are of, so show each task once.
  const rows = [...new Map((data?.definitions ?? []).flatMap((d) => d.tasks.map((task) => [JSON.stringify([d.name, task]), { task, workflow: d.name, by: d.createdBy }] as const)))]
    .filter(([, r]) => `${r.task} ${r.workflow}`.toLowerCase().includes(search.toLowerCase())).sort(([, a], [, b]) => a.workflow.localeCompare(b.workflow) || a.task.localeCompare(b.task));
  return (
    <Page title="Task definitions">
      <input className="field mb-4 w-60!" type="search" aria-label="Search task definitions" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
      {!data ? <Loading problem={problem} /> : rows.length === 0 ? <Empty>{search ? 'No task matches your search.' : 'Tasks appear here once a workflow with them is published.'}</Empty> : (
        <div className="overflow-x-auto rounded-lg border border-line bg-surface">
          <table className="w-full text-left">
            <thead className="border-b border-line text-muted"><tr>{['Task', 'Workflow', 'Active now', 'Waiting for a person'].map((h) => <th key={h} scope="col" className="px-4 py-2 font-medium">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {rows.map(([key, r]) => (
                <tr key={key}>
                  <td className="px-4 py-3 font-semibold">{r.task}</td>
                  <td className="px-4 py-3"><Link to={`/workflows?q=${encodeURIComponent(r.workflow)}`} className="underline">{r.workflow}</Link></td>
                  <td className="px-4 py-3">{going.has(key) ? <Link to={`/tasks?show=active&q=${encodeURIComponent(r.task)}`} className="underline">{going.get(key)!.active}</Link> : 0}</td>
                  <td className="px-4 py-3">{going.get(key)?.waiting ?? 0}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Page>
  );
}
