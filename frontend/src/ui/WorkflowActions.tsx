import { Play } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { definitionSource, saveAccess, saveWorkflowSettings, startRun, unknownUsers, type Definition } from '../api';
import { useLive } from '../live';
import { describe, readSchedule, WEEKDAYS, writeSchedule, type Repeat } from '../model/schedule';
import { openSource } from '../model/source';
import type { Json, Variable } from '../model/types';
import { navigate } from '../router';
import { useSession } from '../session';
import { useStore } from '../store';
import { Dialog } from './Dialog';
import { PeopleInput, splitNames } from './People';
import { Grants, WORKFLOW_ROLES } from './Grants';
import { Labelled } from './inputs';

export async function openInBuilder(definition: Definition): Promise<void> {
  const doc = openSource(await definitionSource(definition.id));
  // Versions belong to whoever made the workflow.
  const mine = !definition.createdBy || definition.createdBy === useSession.getState().user?.username;
  useStore.getState().load({ ...doc, version: mine ? definition.version + 1 : 1 });
  useStore.getState().notify(mine ? `Opened “${definition.name}”. Publish it to make the next version.` : `Opened a copy of “${definition.name}”. Published, it is a workflow of your own.`);
  navigate('/builder');
}

/** On while people and its schedule may start the workflow. */
export function PauseSwitch({ definition, onChanged }: { definition: Definition; onChanged: (problem?: string) => void }) {
  const [busy, setBusy] = useState(false);
  const on = !definition.paused;
  return (
    <button type="button" role="switch" aria-checked={on} aria-label={`${definition.name} can be started`} disabled={busy || !definition.manageable}
      title={!definition.manageable ? 'Only its managers can pause it' : on ? 'Pause: nobody can start it, and its schedule stops' : 'Let it be started again'}
      className="relative h-5 w-9 shrink-0 rounded-full transition-colors disabled:opacity-50" style={{ background: on ? 'var(--accent)' : 'var(--idle)' }}
      onClick={() => { setBusy(true); void saveWorkflowSettings(definition.id, { paused: on }).then(() => onChanged(), (e: Error) => onChanged(e.message)).finally(() => setBusy(false)); }}>
      <span className="absolute top-0.5 left-0.5 size-4 rounded-full bg-white transition-transform" style={{ transform: on ? 'translateX(16px)' : undefined }} />
    </button>
  );
}

/** `like` fills it in as an earlier run was started. */
export function StartDialog({ definition, onClose, like }: { definition: Definition; onClose: () => void; like?: { people: Record<string, string[]>; variables: Record<string, Json> } }) {
  const me = useSession((s) => s.user)!.username;
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [people, setPeople] = useState<Record<string, string>>(() => Object.fromEntries(definition.tasks.map((task) => [task, like?.people[task]?.join(', ') ?? me])));
  const variables = useLive(async () => (definition.openable ? openSource(await definitionSource(definition.id)).variables : []), definition.id, 3_600_000).data ?? [];
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setBusy(true); setMessage(null);
    try {
      const given = Object.fromEntries(definition.tasks.map((task) => [task, splitNames(people[task] ?? '')]));
      const unknown = await unknownUsers([...new Set(Object.values(given).flat())]);
      if (unknown.length > 0) throw new Error(`Nobody is called ${unknown.map((n) => `“${n}”`).join(' or ')}. People need to have signed in once.`);
      const values = Object.fromEntries(variables.map((v) => [v.name, valueOf(v, String(form.get(`var:${v.name}`) ?? ''))]).filter(([, value]) => value !== undefined));
      navigate(`/runs/${await startRun(definition.id, given, values)}`);
    } catch (error) { setMessage((error as Error).message); setBusy(false); }
  };
  return (
    <Dialog title={`Start “${definition.name}”`} onClose={onClose}>
      <form onSubmit={(e) => void submit(e)} className="space-y-4">
        <p className="text-muted">Who does each task? Type usernames, separated by commas. They get an email when it is their turn. You can answer every task yourself too.</p>
        {definition.tasks.map((task) => <PeopleInput key={task} label={task} value={people[task] ?? ''} onChange={(text) => setPeople({ ...people, [task]: text })} />)}
        {variables.length > 0 && (
          <fieldset className="space-y-3 border-t border-line pt-3"><legend className="sr-only">Variables</legend><p className="font-semibold">Variables</p>
            {variables.map((v) => ({ ...v, defaultValue: like?.variables[v.name] ?? v.defaultValue })).map((v) => <Labelled key={v.id} label={v.name}>{v.type === 'BOOLEAN'
              ? <select className="field" name={`var:${v.name}`} defaultValue={String(v.defaultValue)}><option value="true">Yes</option><option value="false">No</option></select>
              : <input className="field" name={`var:${v.name}`} type={v.type === 'INTEGER' ? 'number' : 'text'} step={1} defaultValue={v.type === 'JSON' ? JSON.stringify(v.defaultValue) : v.defaultValue === null ? '' : String(v.defaultValue)} />}</Labelled>)}
          </fieldset>
        )}
        {message && <p role="alert" className="font-medium">{message}</p>}
        <button type="submit" className="btn btn-ink" disabled={busy}><Play size={15} />Start</button>
      </form>
    </Dialog>
  );
}
/** undefined leaves the default. */
function valueOf(variable: Variable, text: string): Json | undefined {
  if (variable.type === 'BOOLEAN') return text === 'true';
  if (variable.type === 'STRING' || variable.type === 'ENUM') return text;
  if (text.trim() === '') return undefined;
  if (variable.type === 'INTEGER') return Number(text);
  try { return JSON.parse(text) as Json; } catch { throw new Error(`The value of “${variable.name}” is not valid JSON.`); }
}

const REPEATS: [Repeat, string][] = [['none', 'Only by hand'], ['hourly', 'Every hour'], ['daily', 'Every day'], ['weekdays', 'Monday to Friday'], ['weekly', 'Every week'], ['monthly', 'Every month'], ['custom', 'Custom (cron)']];

export function ScheduleDialog({ definition, onClose, onChanged }: { definition: Definition; onClose: () => void; onChanged: () => void }) {
  const [schedule, setSchedule] = useState(() => readSchedule(definition.cron));
  const [message, setMessage] = useState<string | null>(null);
  const zone = definition.cron && definition.zone ? definition.zone : Intl.DateTimeFormat().resolvedOptions().timeZone;
  const { repeat } = schedule;
  const set = (change: Partial<typeof schedule>) => setSchedule({ ...schedule, ...change });
  const save = (e: FormEvent) => {
    e.preventDefault();
    void saveWorkflowSettings(definition.id, { cron: writeSchedule(schedule), zone }).then(() => { onChanged(); onClose(); }, (error: Error) => setMessage(error.message));
  };
  return (
    <Dialog title="Schedule" onClose={onClose}>
      <form onSubmit={save} className="space-y-4">
        <Labelled label="Start it"><select className="field" value={repeat} onChange={(e) => set({ repeat: e.target.value as Repeat, cron: e.target.value === 'custom' ? writeSchedule(schedule) || '0 9 * * *' : schedule.cron })}>{REPEATS.map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></Labelled>
        {repeat === 'weekly' && <Labelled label="Day"><select className="field" value={schedule.weekday} onChange={(e) => set({ weekday: Number(e.target.value) })}>{WEEKDAYS.map((d, i) => <option key={d} value={i}>{d}</option>)}</select></Labelled>}
        {repeat === 'monthly' && <Labelled label="Day of the month" hint={schedule.day > 28 ? 'Months without this day are skipped.' : undefined}><input className="field" type="number" min={1} max={31} required value={schedule.day} onChange={(e) => set({ day: Number(e.target.value) })} /></Labelled>}
        {repeat === 'hourly' && <Labelled label="Minutes past the hour"><input className="field" type="number" min={0} max={59} required value={Number(schedule.time.slice(3))} onChange={(e) => set({ time: `00:${e.target.value.padStart(2, '0')}` })} /></Labelled>}
        {['daily', 'weekdays', 'weekly', 'monthly'].includes(repeat) && <Labelled label="Time"><input className="field" type="time" required value={schedule.time} onChange={(e) => set({ time: e.target.value })} /></Labelled>}
        {repeat === 'custom' && <Labelled label="Cron" hint="Minute, hour, day of month, month, day of week. For example 30 9 * * 1-5"><input className="field font-mono" required value={schedule.cron} onChange={(e) => set({ cron: e.target.value })} /></Labelled>}
        {repeat !== 'none' && <p className="text-muted">Times are in {zone.replaceAll('_', ' ')}. Runs are started in your name, with the newest version. Tasks go to the people named for them in the builder, and to you.</p>}
        {message && <p role="alert" className="font-medium">{message}</p>}
        <button type="submit" className="btn btn-ink">Save schedule</button>
      </form>
    </Dialog>
  );
}
export const scheduleText = (d: Definition): string => describe(d.cron);

export function ShareDialog({ definition, onClose, onChanged }: { definition: Definition; onClose: () => void; onChanged: () => void }) {
  const [grants, setGrants] = useState(definition.grants);
  const [message, setMessage] = useState<string | null>(null);
  const save = (e: FormEvent) => {
    e.preventDefault();
    void saveAccess(definition.id, grants.filter((g) => g.username)).then(() => { onChanged(); onClose(); }, (error: Error) => setMessage(error.message));
  };
  return (
    <Dialog title={`Share “${definition.name}”`} onClose={onClose}>
      <form onSubmit={save} className="space-y-4">
        <p className="text-muted">{definition.createdBy} made it and can always do everything. Managers see all its runs, and can pause, schedule and share it. Others see only the runs they started, and the tasks they were given.</p>
        <div className="space-y-2"><Grants grants={grants} roles={WORKFLOW_ROLES} onChange={setGrants} /></div>
        {message && <p role="alert" className="font-medium">{message.charAt(0).toUpperCase() + message.slice(1)}</p>}
        <button type="submit" className="btn btn-ink">Save</button>
      </form>
    </Dialog>
  );
}
