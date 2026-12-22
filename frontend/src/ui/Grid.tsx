import { CalendarClock } from 'lucide-react';
import { useEffect, useRef } from 'react';
import type { Run, Task } from '../api';
import { Link } from '../router';
import { duration, moment } from './page';
import { Square, STATUS, runStatus, runWord, taskStatus, taskWord, tint } from './status';

const seconds = (r: Run) => Math.max(0, ((r.completedAt ? Date.parse(r.completedAt) : Date.now()) - Date.parse(r.startedAt)) / 1000);

/** A row of bars, one for each run: how long it took and how it went. The newest is on the right. */
export function RunBars({ runs, height = 30 }: { runs: Run[]; height?: number }) {
  const longest = Math.max(1, ...runs.map(seconds));
  return (
    <span className="flex items-end gap-[3px]" style={{ height }}>
      {runs.map((r) => (
        <Link key={r.id} to={`/runs/${r.id}`} className="flex h-full w-[7px] items-end hover:opacity-70" aria-label={`Run of ${moment(r.startedAt)}, ${runWord(r)}`} title={`${moment(r.startedAt)}: ${runWord(r)}, ${duration(r.startedAt, r.completedAt)}`}>
          <span className="w-full rounded-t-[2px]" style={{ background: STATUS[runStatus(r)].color, height: `${barHeight(seconds(r), longest)}%` }} />
        </Link>
      ))}
    </span>
  );
}
/** Runs that wait for people take days, others seconds. The square root keeps the short ones visible. */
const barHeight = (value: number, longest: number) => 18 + 82 * Math.sqrt(value / longest);

/** Runs across, tasks down. Every square is one task in one run. */
export function Grid({ runs, names, tasks, picked, link }: {
  runs: Run[]; names: string[]; tasks: Map<string, Map<string, Task>>; picked: { run?: string; task?: string }; link: (run: string, task?: string) => string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const newest = runs.at(-1)?.id;
  useEffect(() => { if (box.current) box.current.scrollLeft = box.current.scrollWidth; }, [newest]);
  const longest = Math.max(1, ...runs.map(seconds));
  const column = (run: string) => (picked.run === run ? 'bg-accent/12' : 'group-hover/col:bg-sunken');
  return (
    <div ref={box} className="overflow-auto p-4">
      <table className="border-separate border-spacing-0">
        <thead>
          <tr>
            <td className="sticky left-0 z-1 bg-surface pr-3 align-bottom text-xs text-muted"><span className="flex h-24 flex-col justify-between text-right"><span>{duration(new Date(0).toISOString(), new Date(longest * 1000).toISOString())}</span><span>0 s</span></span></td>
            {runs.map((r) => (
              <th key={r.id} scope="col" className={`p-0 align-bottom ${column(r.id)} rounded-t`}>
                <Link to={link(r.id)} aria-current={picked.run === r.id && !picked.task ? 'true' : undefined} className="flex h-24 w-[26px] flex-col items-center justify-end rounded-t hover:bg-sunken"
                  aria-label={`Run of ${moment(r.startedAt)}, ${runWord(r)}`} title={`${moment(r.startedAt)}: ${runWord(r)}\n${duration(r.startedAt, r.completedAt)}${r.reason ? `\n${r.reason}` : ''}`}>
                  <span className="w-4 rounded-t-[3px]" style={{ background: STATUS[runStatus(r)].color, height: `${barHeight(seconds(r), longest) * 0.9}%` }} />
                </Link>
              </th>
            ))}
          </tr>
          {runs.some((r) => r.scheduled) && (
            <tr><td className="sticky left-0 z-1 bg-surface" />{runs.map((r) => <td key={r.id} className={`h-5 text-center text-muted ${column(r.id)}`}>{r.scheduled && <CalendarClock size={13} className="inline" aria-label="Started by its schedule" />}</td>)}</tr>
          )}
        </thead>
        <tbody>
          {names.map((name) => (
            <tr key={name}>
              <th scope="row" className={`sticky left-0 z-1 max-w-56 truncate border-t border-line bg-surface pr-4 text-left font-medium ${picked.task === name ? 'text-accent' : ''}`} title={name}>{name}</th>
              {runs.map((r) => {
                const t = tasks.get(r.id)?.get(name);
                const on = picked.run === r.id && picked.task === name;
                return (
                  <td key={r.id} className={`border-t border-line p-0 ${column(r.id)}`}>
                    {t && <Link to={link(r.id, name)} aria-current={on ? 'true' : undefined} className="grid h-8 w-[26px] place-items-center rounded hover:bg-line" style={on ? { outline: '2px solid var(--accent)', outlineOffset: -2 } : undefined}
                      aria-label={`${name}, ${taskWord(t)}, run of ${moment(r.startedAt)}`} title={`${name}: ${taskWord(t)}${t.state ? `\nat “${t.state}”` : ''}`}><Square status={taskStatus(t)} /></Link>}
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** What the colours mean. */
export function Legend({ keys }: { keys: (keyof typeof STATUS)[] }) {
  return <ul aria-label="Colours" className="flex flex-wrap gap-x-4 gap-y-1 px-4 py-2 text-[13px] text-muted">{keys.map((k) => <li key={k} className="flex items-center gap-1.5" style={tint(k)}><Square status={k} size={14} />{STATUS[k].word}</li>)}</ul>;
}
