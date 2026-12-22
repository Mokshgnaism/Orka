import { tasks, type Task } from '../api';
import { useLive } from '../live';
import { useParam } from '../router';
import { Choices, Empty, Loading, Page } from '../ui/page';
import { taskStatus } from '../ui/status';
import { TaskRow } from '../ui/TaskRow';

const FILTERS: Record<string, (t: Task) => boolean> = {
  '': (t) => t.waitingForYou, active: (t) => t.status === 'RUNNING' && t.runStatus === 'RUNNING', retried: (t) => t.retries > 0,
  over: (t) => ['COMPLETED', 'FAILED', 'CANCELLED'].includes(t.status), failed: (t) => taskStatus(t) === 'failed', all: () => true,
};

export function Tasks() {
  const { data, problem } = useLive(tasks);
  const [show, setShow] = useParam('show');
  const [search, setSearch] = useParam('q');
  const words = search.toLowerCase();
  const list = data?.filter(FILTERS[show] ?? FILTERS['']).filter((t) => `${t.name} ${t.workflow} ${t.state}`.toLowerCase().includes(words))
    .sort((a, b) => (show === '' ? b.waitingSince.localeCompare(a.waitingSince) : 0));
  return (
    <Page title="Tasks">
      <div className="mb-4 flex flex-wrap gap-3">
        <Choices label="Which tasks" value={show} onChange={setShow} options={[['', 'Waiting for me'], ['active', 'Active'], ['failed', 'Failed'], ['retried', 'Retried'], ['over', 'Ended'], ['all', 'All']]} />
        <input className="field w-60!" type="search" aria-label="Search tasks" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
      </div>
      {!list ? <Loading problem={problem} /> : list.length === 0
        ? <Empty>{search ? 'No task matches your search.' : show === '' ? 'Nothing is waiting for you. When a task needs your answer it appears here, and you get an email.' : 'No tasks here.'}</Empty>
        : <><ul className="list">{list.slice(0, 200).map((t) => <TaskRow key={t.id} task={t} />)}</ul>{list.length > 200 && <p className="mt-2 text-muted">Showing the first 200 of {list.length}. Search to find others.</p>}</>}
    </Page>
  );
}
