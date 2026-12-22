import { isOver, runs, type Run } from '../api';
import { useLive } from '../live';
import { Link, navigate, useParam } from '../router';
import { Choices, Empty, Loading, Page, Status, Time } from '../ui/page';

const SORTS: Record<string, (a: Run, b: Run) => number> = {
  '': (a, b) => b.startedAt.localeCompare(a.startedAt), oldest: (a, b) => a.startedAt.localeCompare(b.startedAt),
  name: (a, b) => a.name.localeCompare(b.name) || b.startedAt.localeCompare(a.startedAt),
};
export function took(run: Pick<Run, 'startedAt' | 'completedAt'>): string {
  const seconds = Math.round((Date.parse(run.completedAt) - Date.parse(run.startedAt)) / 1000);
  if (!(seconds >= 0)) return '';
  return seconds < 60 ? `${seconds} s` : seconds < 3600 ? `${Math.round(seconds / 60)} min` : seconds < 86_400 ? `${Math.round(seconds / 3600)} h` : `${Math.round(seconds / 86_400)} days`;
}

export function Runs() {
  const { data, problem } = useLive(runs);
  const [status, setStatus] = useParam('status');
  const [search, setSearch] = useParam('q');
  const [sort, setSort] = useParam('sort');
  const words = search.toLowerCase();
  const list = data?.filter((r) => !status || (status === 'RUNNING' ? !isOver(r.status) : r.status === status))
    .filter((r) => `${r.name} ${r.startedBy} ${r.reason} ${r.id}`.toLowerCase().includes(words)).sort(SORTS[sort] ?? SORTS['']);
  return (
    <Page title="Workflow runs" actions={<Link to="/workflows" className="btn btn-ink">Start a workflow</Link>}>
      <div className="mb-4 flex flex-wrap gap-3">
        <Choices label="Status" value={status} onChange={setStatus} options={[['', 'All'], ['RUNNING', 'Running'], ['COMPLETED', 'Completed'], ['FAILED', 'Stopped or failed']]} />
        <input className="field w-60!" type="search" aria-label="Search runs" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
        <select className="field w-auto!" aria-label="Sort" value={sort} onChange={(e) => setSort(e.target.value)}><option value="">Newest first</option><option value="oldest">Oldest first</option><option value="name">By name</option></select>
      </div>
      {!list ? <Loading problem={problem} /> : list.length === 0 ? <Empty>{search || status ? 'No run matches.' : 'Nothing has run yet. Start a workflow to see it here.'}</Empty> : (
        <div className="overflow-x-auto rounded-lg border border-line bg-surface">
          <table className="w-full text-left">
            <thead className="border-b border-line text-muted"><tr>{['Workflow', 'Status', 'Started', 'Took', 'Started by'].map((h, i) => <th key={h} scope="col" className={`px-4 py-2 font-medium ${i > 2 ? 'hidden sm:table-cell' : ''}`}>{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-line">
              {list.slice(0, 200).map((r) => (
                <tr key={r.id} className="cursor-pointer hover:bg-sunken" onClick={(e) => { if (!(e.target as HTMLElement).closest('a')) navigate(`/runs/${r.id}`); }}>
                  <td className="px-4 py-3"><Link to={`/runs/${r.id}`} className="font-semibold">{r.name}</Link>{r.reason && <span className="block max-w-md text-muted">{r.reason}</span>}</td>
                  <td className="px-4 py-3 align-top"><Status status={r.status} reason={r.reason} /></td>
                  <td className="px-4 py-3 align-top"><Time at={r.startedAt} /></td>
                  <td className="hidden px-4 py-3 align-top whitespace-nowrap sm:table-cell">{took(r)}</td>
                  <td className="hidden px-4 py-3 align-top sm:table-cell">{r.startedBy}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {list && list.length > 200 && <p className="mt-2 text-muted">Showing the first 200 of {list.length}. Search to find others.</p>}
    </Page>
  );
}
