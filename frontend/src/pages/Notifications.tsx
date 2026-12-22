import { CircleAlert, CircleCheck, UserRound } from 'lucide-react';
import { useState } from 'react';
import { markRead, notifications, type Notes } from '../api';
import { useLive } from '../live';
import { Link } from '../router';
import { Empty, Loading, Page, Time } from '../ui/page';

const ICONS = { TASK_WAITING: UserRound, RUN_COMPLETED: CircleCheck, RUN_FAILED: CircleAlert };

export function Notifications() {
  const live = useLive(notifications);
  const [changed, setChanged] = useState<{ from: Notes | undefined; to: Notes } | null>(null);
  // Shows the effect of a click at once, until the next look at the server.
  const data = changed && changed.from === live.data ? changed.to : live.data;
  const read = (id?: string) => void markRead(id).then((to) => setChanged({ from: live.data, to }), () => live.reload());
  return (
    <Page title="Notifications" narrow actions={data && data.unread > 0 && <button type="button" className="btn btn-line" onClick={() => read()}>Mark all as read</button>}>
      {!data ? <Loading problem={live.problem} /> : data.notifications.length === 0 ? <Empty>Nothing yet. You are told here when a task needs your answer, and when a workflow you started ends.</Empty> : (
        <ul className="list">
          {data.notifications.map((n) => {
            const Icon = ICONS[n.kind] ?? CircleAlert;
            return (
              <li key={n.id}><Link to={n.link} className={`list-row items-start! ${n.read ? 'text-muted' : ''}`} onClick={() => { if (!n.read) read(n.id); }}>
                <Icon size={18} className="mt-0.5 shrink-0" />
                <span className="min-w-0 flex-1"><span className={`block ${n.read ? '' : 'font-semibold'}`}>{n.title}{!n.read && <span className="sr-only"> (new)</span>}</span>{n.message && <span className="block text-muted">{n.message}</span>}</span>
                <span className="text-muted"><Time at={n.createdAt} /></span>
              </Link></li>
            );
          })}
        </ul>
      )}
    </Page>
  );
}
