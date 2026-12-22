import type { Task } from '../api';
import { Link } from '../router';
import { Status, Time } from './page';

/** One task in a list. Leads to where it can be answered or looked at. */
export function TaskRow({ task }: { task: Task }) {
  return (
    <li>
      <Link to={`/tasks/${task.id}`} className="list-row">
        <span className="min-w-0 flex-1"><span className="block truncate font-semibold">{task.name}</span><span className="block truncate text-muted">{[task.state, `in ${task.workflow}`].filter(Boolean).join(', ')}{task.retries > 0 ? `, ${task.retries} ${task.retries === 1 ? 'retry' : 'retries'}` : ''}</span></span>
        {task.waitingSince
          ? <span className="text-right"><span className="block font-medium">{task.waitingForYou ? 'Waiting for you' : 'Waiting for someone'}</span><span className="text-muted"><Time at={task.waitingSince} /></span></span>
          : <Status status={task.status} />}
      </Link>
    </li>
  );
}
