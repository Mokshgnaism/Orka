import { useState, type FormEvent } from 'react';
import { sendInput } from '../api';
import { propertiesOf, toFields } from '../model/schema';
import type { Json } from '../model/types';
import { Labelled } from './inputs';

/** The form a person fills in. Fields that were given a value beforehand start with it. */
export function Answer({ taskRun, schema, given = {}, onSent }: { taskRun: string; schema: string; given?: Record<string, Json>; onSent: () => void }) {
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const fields = toFields(schema);
  const known = propertiesOf(schema);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setBusy(true); setMessage(null);
    try {
      const values: Record<string, Json> = {};
      if (fields) {
        for (const f of fields) {
          const text = String(form.get(f.name) ?? '');
          if (text === '') continue;
          values[f.name] = f.type === 'yesno' ? text === 'true' : f.type === 'number' || f.type === 'integer' ? Number(text) : text;
        }
        if (fields.length > 0 && Object.keys(values).length === 0) throw new Error('Fill in at least one field.');
      } else Object.assign(values, JSON.parse(String(form.get('json'))));
      await sendInput(taskRun, values);
      onSent();
    } catch (error) { setMessage(error instanceof SyntaxError ? 'This is not valid JSON.' : (error as Error).message); setBusy(false); }
  };
  const start = (name: string) => (given[name] === undefined || given[name] === null ? '' : String(given[name]));
  return (
    <form className="space-y-4" onSubmit={(e) => void submit(e)}>
      {fields ? fields.map((f) => (
        <Labelled key={f.name} label={`${f.title || f.name}${f.required ? '' : ' (optional)'}`}>
          {f.type === 'yesno' || f.type === 'choice' ? (
            <select className="field" name={f.name} required={f.required} defaultValue={start(f.name)}><option value="">Choose</option>
              {f.type === 'yesno' ? <><option value="true">Yes</option><option value="false">No</option></> : f.choices.map((c) => <option key={c}>{c}</option>)}
            </select>
          ) : <input className="field" name={f.name} required={f.required} type={f.type === 'text' ? 'text' : 'number'} step={f.type === 'integer' ? 1 : 'any'} defaultValue={start(f.name)} />}
        </Labelled>
      )) : <Labelled label="Answer as JSON" hint={known.length ? `Fields: ${known.map((k) => k.name).join(', ')}` : undefined}><textarea className="field font-mono text-xs" name="json" rows={5} defaultValue={JSON.stringify(given)} /></Labelled>}
      {fields?.length === 0 && <p className="text-muted">Nothing to fill in. Send it when you are done.</p>}
      {message && <p role="alert" className="font-medium">{message}</p>}
      <button type="submit" className="btn btn-ink" disabled={busy}>Send answer</button>
    </form>
  );
}
