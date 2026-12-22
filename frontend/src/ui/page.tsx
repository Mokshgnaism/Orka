import { useEffect, type ReactNode } from 'react';
import type { Json } from '../model/types';
import { show } from './looks';

export function Page({ title, actions, children, narrow }: { title: string; actions?: ReactNode; children: ReactNode; narrow?: boolean }) {
  useEffect(() => { document.title = `${title} - Orka`; }, [title]);
  return (
    <main className="min-w-0 flex-1 overflow-y-auto">
      <div className={`mx-auto px-4 py-6 md:px-8 md:py-8 ${narrow ? 'max-w-2xl' : 'max-w-5xl'}`}>
        <div className="mb-5 flex flex-wrap items-center gap-3"><h1 className="text-2xl font-semibold" style={{ fontStretch: '90%' }}>{title}</h1>{actions && <div className="ml-auto flex gap-2">{actions}</div>}</div>
        {children}
      </div>
    </main>
  );
}

/** What to show before there is something to show. */
export function Loading({ problem, children }: { problem: string | null; children?: ReactNode }) {
  return problem ? <p role="alert" className="font-medium">{problem}</p> : <p className="text-muted">{children ?? 'Loading'}</p>;
}
export const Empty = ({ children }: { children: ReactNode }) => <div className="rounded-lg border border-dashed border-line px-5 py-8 text-muted">{children}</div>;

/** The same shapes as on the canvas: filled is where things are now, a double ring is a good end. */
export function Mark({ status }: { status: string }) {
  const ring = { cx: 8, cy: 8, r: 6.2, fill: 'none', stroke: 'currentColor', strokeWidth: 1.8 };
  return (
    <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden className="shrink-0">
      {status === 'RUNNING' ? <circle cx="8" cy="8" r="7" fill="currentColor" />
        : status === 'COMPLETED' ? <><circle {...ring} /><circle cx="8" cy="8" r="3.2" fill="currentColor" /></>
          : status === 'FAILED' || status === 'CANCELLED' ? <><circle {...ring} strokeDasharray="3.2 2.4" /><path d="M5.8 5.8l4.4 4.4M10.2 5.8l-4.4 4.4" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" /></>
            : <circle {...ring} />}
    </svg>
  );
}
export const statusWord = (status: string, reason = ''): string => ({ CREATED: 'Starting', RUNNING: 'Running', COMPLETED: 'Completed', FAILED: reason ? 'Stopped' : 'Failed', CANCELLED: 'Cancelled', READY: 'Not started', WAITING: 'Not started' })[status] ?? (status ? status.charAt(0) + status.slice(1).toLowerCase().replaceAll('_', ' ') : 'Not started');
export const Status = ({ status, reason }: { status: string; reason?: string }) => <span className="inline-flex items-center gap-1.5 whitespace-nowrap"><Mark status={status} />{statusWord(status, reason)}</span>;

const relative = new Intl.RelativeTimeFormat('en', { numeric: 'auto', style: 'short' });
export function ago(time: string, now = Date.now()): string {
  const seconds = (Date.parse(time) - now) / 1000;
  if (Number.isNaN(seconds)) return '';
  if (Math.abs(seconds) < 60) return 'just now';
  for (const [unit, size, limit] of [['minute', 60, 3600], ['hour', 3600, 86_400], ['day', 86_400, 86_400 * 30]] as const) {
    if (Math.abs(seconds) < limit) return relative.format(Math.round(seconds / size), unit);
  }
  return new Date(time).toLocaleDateString();
}
export const Time = ({ at }: { at: string }) => (at ? <time dateTime={at} title={new Date(at).toLocaleString()} className="whitespace-nowrap">{ago(at)}</time> : null);

export function Values({ values }: { values: [string, Json][] }) {
  return <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">{values.map(([name, value]) => <div key={name} className="contents"><dt className="text-muted">{name}</dt><dd className="min-w-0 break-words">{show(value)}</dd></div>)}</dl>;
}

export function Choices({ label, value, options, onChange }: { label: string; value: string; options: [string, string][]; onChange: (value: string) => void }) {
  return (
    <div role="radiogroup" aria-label={label} className="flex max-w-full overflow-x-auto rounded-lg border border-line bg-surface p-0.5">
      {options.map(([key, name]) => <button key={key} type="button" role="radio" aria-checked={value === key} className={`btn whitespace-nowrap ${value === key ? 'btn-ink' : ''}`} onClick={() => onChange(key)}>{name}</button>)}
    </div>
  );
}
