import { useId, type ReactNode } from 'react';
import { propertiesOf } from '../model/schema';
import type { Doc, Json, State, WireKind } from '../model/types';
import { firstValue, useStore } from '../store';
import { fieldName } from './looks';

export const stateLabel = (doc: Doc, state: State): string => `${doc.tasks.find((t) => t.id === state.task)?.name ?? '?'} / ${state.name}`;

export function Labelled({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return <div><label className="block"><span className="mb-1 block font-medium">{label}</span>{children}</label>{hint && <p className="mt-1 text-xs text-muted">{hint}</p>}</div>;
}

/** A field of a state's input or output, shown by name and stored as a path. */
export function PathInput({ label, source, path, onChange }: { label: string; source?: { state: string; kind: 'input' | 'output' }; path: string; onChange: (path: string) => void }) {
  const list = useId();
  const state = useStore((s) => s.doc.states.find((x) => x.id === source?.state));
  const names = state ? propertiesOf(source!.kind === 'input' ? state.inputSchema : state.outputSchema).map((p) => p.name) : [];
  return (
    <>
      <input className="field" aria-label={label} placeholder={names[0] ? `Field, such as ${names[0]}` : 'Field name'} list={list} value={fieldName(path)}
        onChange={(e) => onChange(e.target.value.trim() ? `$.${e.target.value.trim().replace(/^\$\./, '')}` : '')} />
      <datalist id={list}>{names.map((n) => <option key={n} value={n} />)}</datalist>
    </>
  );
}

/** Edits a value using the type of the field or variable it is compared to, or lets the user pick one. */
export function ValueInput({ label, value, hint, onChange }: { label: string; value: Json; hint?: { from: string; kind: WireKind; path: string }; onChange: (value: Json) => void }) {
  const doc = useStore((s) => s.doc);
  const { type, choices } = expected(doc, hint);
  const actual = type ?? (typeof value === 'boolean' ? 'boolean' : typeof value === 'number' ? 'number' : value !== null && typeof value === 'object' ? 'json' : 'string');
  return (
    <div className="flex min-w-0 flex-1 gap-1.5">
      {!type && (
        <select className="field w-auto!" aria-label="Type of value" value={actual} onChange={(e) => onChange(e.target.value === 'json' ? {} : firstValue(e.target.value))}>
          <option value="string">Text</option><option value="number">Number</option><option value="boolean">Yes or no</option><option value="json">JSON</option>
        </select>
      )}
      {choices ? (
        <select className="field" aria-label={label} value={String(value)} onChange={(e) => onChange(e.target.value)}>
          {!choices.includes(value) && <option value={String(value)}>Choose</option>}{choices.map((c) => <option key={String(c)}>{String(c)}</option>)}
        </select>
      ) : actual === 'boolean' ? (
        <select className="field" aria-label={label} value={String(value)} onChange={(e) => onChange(e.target.value === 'true')}>
          {typeof value !== 'boolean' && <option value={String(value)}>Choose</option>}<option value="true">Yes</option><option value="false">No</option>
        </select>
      ) : actual === 'number' || actual === 'integer' ? (
        <input className="field" type="number" step={actual === 'integer' ? 1 : 'any'} aria-label={label} value={typeof value === 'number' ? value : ''} onChange={(e) => onChange(e.target.value === '' ? '' : Number(e.target.value))} />
      ) : actual === 'json' ? <JsonInput key={hint?.from} label={label} value={value} onChange={onChange} />
        : <input className="field" aria-label={label} value={typeof value === 'string' ? value : value === null ? '' : JSON.stringify(value)} onChange={(e) => onChange(e.target.value)} />}
    </div>
  );
}

function JsonInput({ label, value, onChange }: { label: string; value: Json; onChange: (value: Json) => void }) {
  return (
    <input className="field font-mono" aria-label={label} defaultValue={JSON.stringify(value)}
      onChange={(e) => { try { onChange(JSON.parse(e.target.value)); e.target.setCustomValidity(''); } catch { e.target.setCustomValidity('Not valid JSON'); } e.target.reportValidity(); }} />
  );
}

function expected(doc: Doc, hint?: { from: string; kind: WireKind; path: string }): { type?: string; choices?: Json[] } {
  if (!hint) return {};
  if (hint.kind === 'variable') {
    const type = doc.variables.find((v) => v.id === hint.from)?.type;
    return { type: type && ({ STRING: 'string', ENUM: 'string', INTEGER: 'integer', BOOLEAN: 'boolean', JSON: 'json' } as const)[type] };
  }
  const state = doc.states.find((s) => s.id === hint.from);
  const property = state && propertiesOf(hint.kind === 'input' ? state.inputSchema : state.outputSchema).find((p) => p.name === fieldName(hint.path));
  return property?.type && ['string', 'number', 'integer', 'boolean'].includes(property.type) ? { type: property.type, choices: property.choices } : {};
}
