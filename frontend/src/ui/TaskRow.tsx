import type { Task } from '../api';
import { Link } from '../router';
import { Time } from './page';
import { Badge, taskStatus, taskWord } from './status';

/** One task in a list. Leads to where it can be answered or looked at. */
export function TaskRow({ task }: { task: Task }) {
  return (
    <li>
      <Link to={`/tasks/${task.id}`} className="list-row">
        <span className="min-w-0 flex-1"><span className="block truncate font-semibold">{task.name}</span><span className="block truncate text-muted">{[task.state, `in ${task.workflow}`].filter(Boolean).join(', ')}{task.retries > 0 ? `, ${task.retries} ${task.retries === 1 ? 'retry' : 'retries'}` : ''}</span></span>
        <span className="flex flex-col items-end gap-1 sm:flex-row sm:items-center sm:gap-3"><span className="text-muted"><Time at={task.waitingSince || task.startedAt} /></span><Badge status={taskStatus(task)}>{taskWord(task)}</Badge></span>
      </Link>
    </li>
  );
}
