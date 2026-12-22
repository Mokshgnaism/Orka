import { useEffect, type ReactNode } from 'react';
import type { Json } from '../model/types';
import { show } from './looks';

export function Page({ title, actions, children, narrow }: { title: string; actions?: ReactNode; children: ReactNode; narrow?: boolean }) {
  useEffect(() => { document.title = `${title} - Orka`; }, [title]);
  return (
    <main className="min-w-0 flex-1 overflow-y-auto">
      <div className={`px-4 py-5 md:px-7 md:py-6 ${narrow ? 'mx-auto max-w-2xl' : 'max-w-[1500px]'}`}>
        <div className="mb-4 flex flex-wrap items-center gap-3"><h1 className="text-xl font-semibold" style={{ fontStretch: '92%' }}>{title}</h1>{actions && <div className="ml-auto flex gap-2">{actions}</div>}</div>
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
/** When something has to be done by; stands out once there is little time left. */
export function Due({ at }: { at: string }) {
  const left = Date.parse(at) - Date.now();
  if (Number.isNaN(left)) return null;
  const text = left <= 0 ? 'Time is up' : `Due in ${duration(new Date(0).toISOString(), new Date(left).toISOString())}`;
  return <time dateTime={at} title={new Date(at).toLocaleString()} className="font-medium whitespace-nowrap" style={{ color: left < 3_600_000 ? 'var(--failed)' : undefined }}>{text}</time>;
}
export const Time = ({ at }: { at: string }) => (at ? <time dateTime={at} title={new Date(at).toLocaleString()} className="whitespace-nowrap">{ago(at)}</time> : null);

export function duration(from: string, to: string, now = Date.now()): string {
  const seconds = Math.round(((to ? Date.parse(to) : now) - Date.parse(from)) / 1000);
  if (!(seconds >= 0)) return '';
  if (seconds < 60) return `${seconds} s`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)} min${seconds < 600 && seconds % 60 ? ` ${seconds % 60} s` : ''}`;
  return seconds < 86_400 ? `${Math.floor(seconds / 3600)} h ${Math.round((seconds % 3600) / 60)} min` : `${Math.round(seconds / 86_400)} days`;
}
/** Short, for a run among others: today only the time. */
export function moment(time: string, now = new Date()): string {
  const at = new Date(time);
  if (Number.isNaN(at.getTime())) return '';
  const clock = at.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  return at.toDateString() === now.toDateString() ? clock : `${at.toLocaleDateString([], { day: 'numeric', month: 'short' })}, ${clock}`;
}

export function Values({ values }: { values: [string, Json][] }) {
  return <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1">{values.map(([name, value]) => <div key={name} className="contents"><dt className="text-muted">{name}</dt><dd className="min-w-0 break-words">{show(value)}</dd></div>)}</dl>;
}

export function Choices({ label, value, options, onChange }: { label: string; value: string; options: [string, string][]; onChange: (value: string) => void }) {
  return (
    <div role="radiogroup" aria-label={label} className="flex max-w-full overflow-x-auto rounded-lg border border-line bg-surface p-0.5">
      {options.map(([key, name]) => <button key={key} type="button" role="radio" aria-checked={value === key} className={`btn py-1! whitespace-nowrap ${value === key ? 'bg-sunken text-ink' : 'text-muted'}`} onClick={() => onChange(key)}>{name}</button>)}
    </div>
  );
}

/** Tabs whose choice is up to the caller, who usually keeps it in the address. */
export function Tabs({ label, value, options, onChange }: { label: string; value: string; options: [string, ReactNode][]; onChange: (value: string) => void }) {
  return (
    <div role="tablist" aria-label={label} className="flex overflow-x-auto border-b border-line px-2">
      {options.map(([key, name]) => <button key={key} type="button" role="tab" aria-selected={value === key} className="tab" onClick={() => onChange(key)}>{name}</button>)}
    </div>
  );
}
