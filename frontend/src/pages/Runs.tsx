import { isOver, runs, type Run } from '../api';
import { useLive } from '../live';
import { Link, navigate, useParam } from '../router';
import { Choices, Empty, Loading, Page, duration, moment } from '../ui/page';
import { Badge, runStatus, runWord } from '../ui/status';

const SORTS: Record<string, (a: Run, b: Run) => number> = {
  '': (a, b) => b.startedAt.localeCompare(a.startedAt), oldest: (a, b) => a.startedAt.localeCompare(b.startedAt),
  name: (a, b) => a.name.localeCompare(b.name) || b.startedAt.localeCompare(a.startedAt),
};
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
        <Choices label="Status" value={status} onChange={setStatus} options={[['', 'All'], ['RUNNING', 'Running'], ['COMPLETED', 'Completed'], ['FAILED', 'Stopped or failed'], ['CANCELLED', 'Cancelled']]} />
        <input className="field w-60!" type="search" aria-label="Search runs" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
        <select className="field w-auto!" aria-label="Sort" value={sort} onChange={(e) => setSort(e.target.value)}><option value="">Newest first</option><option value="oldest">Oldest first</option><option value="name">By name</option></select>
      </div>
      {!list ? <Loading problem={problem} /> : list.length === 0 ? <Empty>{search || status ? 'No run matches.' : 'Nothing has run yet. Start a workflow to see it here.'}</Empty> : (
        <div className="panel">
          <table className="table">
            <thead><tr>{['Workflow', 'Status', 'Started', 'Took', 'Started by'].map((h, i) => <th key={h} scope="col" className={i > 2 ? 'hidden sm:table-cell' : ''}>{h}</th>)}</tr></thead>
            <tbody>
              {list.slice(0, 200).map((r) => (
                <tr key={r.id} className="cursor-pointer align-top hover:bg-sunken" onClick={(e) => { if (!(e.target as HTMLElement).closest('a')) navigate(`/runs/${r.id}`); }}>
                  <td><Link to={`/runs/${r.id}`} className="link font-semibold">{r.name}</Link>{r.reason && <span className="block max-w-xl text-[13px] text-muted">{r.reason}</span>}</td>
                  <td><Badge status={runStatus(r)}>{runWord(r)}</Badge></td>
                  <td className="whitespace-nowrap">{moment(r.startedAt)}</td>
                  <td className="hidden whitespace-nowrap sm:table-cell">{duration(r.startedAt, r.completedAt)}</td>
                  <td className="hidden sm:table-cell">{r.scheduled ? 'Schedule' : r.startedBy}</td>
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
