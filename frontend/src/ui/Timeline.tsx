import { useEffect, useState } from 'react';
import type { RunDetail } from '../api';
import { staysOf } from '../model/timeline';
import { Link } from '../router';
import { duration, moment } from './page';
import { STATUS } from './status';

/** Time goes to the right; every bar is a task in one state. */
export function Timeline({ detail, link }: { detail: RunDetail; link: (task: string) => string }) {
  const { run, tasks } = detail;
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    if (run.completedAt) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [run.completedAt]);
  const stays = staysOf(detail, now);
  if (stays.length === 0) return <p className="p-4 text-muted">{run.completedAt || detail.events.length === 0 ? 'This run is from before Orka kept a history.' : 'Nothing has happened yet.'}</p>;
  const from = Math.min(Date.parse(run.startedAt), ...stays.map((s) => s.from));
  const to = Math.max(run.completedAt ? Date.parse(run.completedAt) : now, ...stays.map((s) => s.to), from + 1000);
  const x = (time: number) => ((time - from) / (to - from)) * 100;
  const iso = (time: number) => new Date(time).toISOString();
  const names = [...new Set([...stays.map((s) => s.task), ...tasks.map((t) => t.name)])];
  return (
    <div className="overflow-x-auto p-4">
      <div className="grid min-w-[460px] grid-cols-[minmax(80px,auto)_1fr] gap-x-3">
        <span />
        <div className="relative mb-1 h-5 text-xs text-muted">{[0, 0.25, 0.5, 0.75].map((f) => <span key={f} className="absolute" style={{ left: `${f * 100}%` }}>{f === 0 ? moment(iso(from)) : `+${duration(iso(from), iso(from + (to - from) * f))}`}</span>)}</div>
        {names.map((name) => (
          <div key={name} className="contents">
            <Link to={link(name)} className="truncate border-t border-line py-2 font-medium hover:text-accent">{name}</Link>
            <div className="relative border-t border-line" style={{ backgroundImage: 'linear-gradient(to right, var(--line) 1px, transparent 1px)', backgroundSize: '25% 100%' }}>
              {stays.filter((s) => s.task === name).map((s, i) => {
                const title = `${s.state}: ${STATUS[s.status].word}\n${moment(iso(s.from))}, ${duration(iso(s.from), iso(s.to))}`;
                const instant = s.to === s.from;
                return <span key={i} role="img" aria-label={title.replace('\n', ', ')} title={title} className={`absolute top-2 h-5 ${instant ? 'w-2.5 -translate-x-1/2 rounded-full' : 'overflow-hidden rounded-[3px] px-1.5 text-xs leading-5 font-medium whitespace-nowrap'}`}
                  style={{ left: `${Math.min(x(s.from), 99)}%`, width: instant ? undefined : `max(3px, ${x(s.to) - x(s.from)}%)`, background: STATUS[s.status].color, color: 'var(--surface)' }}>{!instant && x(s.to) - x(s.from) > 14 ? s.state : ''}</span>;
              })}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
