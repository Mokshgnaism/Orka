import { Copy, Flag, Plus, Trash2, X } from 'lucide-react';
import { useState, type ReactNode } from 'react';
import type { Atom } from '../model/condition';
import { incoming, nodeType, uniqueName } from '../model/graph';
import { fromFields, toFields, type Field } from '../model/schema';
import { COMPLETED, FAILED, kindOf, newId, type Doc, type Grant, type Kind, type Mapping, type Source, type State, type Variable, type VariableType, type Wire } from '../model/types';
import { secrets } from '../api';
import { useLive } from '../live';
import { Link } from '../router';
import { useStore } from '../store';
import { setKind } from './add';
import { AtomFields, ConditionEditor, KindSelect } from './ConditionEditor';
import { PersonInput } from './People';
import { Labelled, PathInput, ValueInput, stateLabel } from './inputs';
import { KINDS, NO_ANSWER, WIRES } from './looks';

export function Panel() {
  const doc = useStore((s) => s.doc);
  const selection = useStore((s) => s.selection);
  const { select, removeSelected } = useStore.getState();
  const id = selection.length === 1 ? selection[0] : null;
  const wire = doc.wires.find((w) => w.id === id);
  const type = id ? nodeType(doc, id) : null;
  const fixed = id === COMPLETED || id === FAILED;
  const title = selection.length > 1 ? `${selection.length} things selected` : wire ? 'Wire' : type === 'end' ? (id === COMPLETED ? 'Workflow completed' : 'Workflow failed')
    : type ? { task: 'Task', state: 'State', gate: 'Gate', variable: 'Variable' }[type] : 'Workflow';
  return (
    <aside className="flex w-88 shrink-0 flex-col border-l border-line bg-surface" aria-label="Details">
      <div className="flex h-12 shrink-0 items-center gap-1 border-b border-line px-4">
        <h2 className="text-base font-semibold">{title}</h2>
        {selection.length > 0 && (
          <span className="ml-auto flex">
            {!fixed && !wire && <button type="button" className="btn p-1.5" aria-label="Duplicate" title="Duplicate (Ctrl+D). Ctrl+C and Ctrl+V also work, between workflows too" onClick={() => useStore.getState().duplicate()}><Copy size={16} /></button>}
            {!fixed && <button type="button" className="btn p-1.5" aria-label="Delete" title="Delete" onClick={() => removeSelected()}><Trash2 size={16} /></button>}
            <button type="button" className="btn p-1.5" aria-label="Close" title="Close" onClick={() => select([])}><X size={16} /></button>
          </span>
        )}
      </div>
      <div key={id ?? 'workflow'} className="min-h-0 flex-1 space-y-5 overflow-y-auto p-4">
        {selection.length > 1 ? <p>Drag to move them together, or delete them.</p>
          : wire ? <WirePanel wire={wire} /> : type === 'task' ? <TaskPanel id={id!} /> : type === 'state' ? <StatePanel state={doc.states.find((s) => s.id === id)!} />
            : type === 'gate' ? <GatePanel id={id!} /> : type === 'variable' ? <VariablePanel variable={doc.variables.find((v) => v.id === id)!} />
              : type === 'end' ? <><p className="text-muted">{id === COMPLETED ? 'The workflow finishes when this is true.' : 'The workflow stops as failed when this is true.'}</p><ConditionEditor target={id!} /></>
                : <WorkflowPanel />}
      </div>
    </aside>
  );
}

function Section({ title, hint, children }: { title: string; hint?: string; children: ReactNode }) {
  return <section className="border-t border-line pt-4"><h3 className="font-semibold">{title}</h3>{hint && <p className="mb-2 text-xs text-muted">{hint}</p>}<div className="mt-2 space-y-2">{children}</div></section>;
}
const RemoveButton = ({ label, onClick }: { label: string; onClick: () => void }) => <button type="button" className="btn p-1.5" aria-label={label} title={label} onClick={onClick}><X size={14} /></button>;
const AddButton = ({ children, onClick }: { children: ReactNode; onClick: () => void }) => <button type="button" className="btn btn-line" onClick={onClick}><Plus size={14} />{children}</button>;
const replaceAt = <T,>(list: T[], i: number, item: T) => list.map((old, j) => (j === i ? item : old));
const without = <T,>(list: T[], i: number) => list.filter((_, j) => j !== i);

function WorkflowPanel() {
  const doc = useStore((s) => s.doc);
  const edit = useStore((s) => s.edit);
  return (
    <>
      <Labelled label="Name"><input className="field" value={doc.name} onChange={(e) => edit((d) => ({ ...d, name: e.target.value }), 'name')} /></Labelled>
      <Labelled label="Description"><textarea className="field" rows={2} value={doc.description} onChange={(e) => edit((d) => ({ ...d, description: e.target.value }), 'description')} /></Labelled>
      <Section title="Variables" hint="Values the whole workflow can use. Draw a wire from one to check it.">
        {doc.variables.map((v) => (
          <button key={v.id} type="button" className="btn btn-line w-full justify-start!" onClick={() => useStore.getState().select([v.id])}>{v.name || 'Unnamed'}</button>
        ))}
        <AddButton onClick={() => {
          const id = newId('v');
          edit((d) => ({ ...d, variables: [...d.variables, { id, name: uniqueName('variable', d.variables.map((v) => v.name)), type: 'STRING', defaultValue: '', pos: freeSpot(d) }] }));
          useStore.getState().select([id]);
        }}>Add variable</AddButton>
      </Section>
      <Section title="Who has access" hint="You always do, as its creator.">
        <Grants grants={doc.grants} roles={WORKFLOW_ROLES} onChange={(grants) => edit((d) => ({ ...d, grants }), 'grants')} />
      </Section>
    </>
  );
}
const freeSpot = (doc: Doc) => ({ x: Math.min(0, ...doc.tasks.map((t) => t.pos.x)) + doc.variables.length * 162, y: Math.min(0, ...doc.tasks.map((t) => t.pos.y)) - 76 });

const WORKFLOW_ROLES = { WORKFLOW_DEFINITION_VIEWER: 'Can view', WORKFLOW_DEFINITION_CONFIGURATOR: 'Can start runs', WORKFLOW_DEFINITION_MANAGER: 'Manager' };
const TASK_ROLES = { TASK_DEFINITION_CANDIDATE_ASSIGNEE: 'Can do it', TASK_DEFINITION_VIEWER: 'Can view', TASK_DEFINITION_CONFIGURATOR: 'Configurator', TASK_DEFINITION_MANAGER: 'Manager' };

function Grants({ grants, roles, onChange }: { grants: Grant[]; roles: Record<string, string>; onChange: (grants: Grant[]) => void }) {
  return (
    <>
      {grants.map((g, i) => (
        <div key={i} className="flex gap-1.5">
          <PersonInput value={g.username} onChange={(username) => onChange(replaceAt(grants, i, { ...g, username }))} />
          <select className="field w-auto!" aria-label="Role" value={g.role} onChange={(e) => onChange(replaceAt(grants, i, { ...g, role: e.target.value }))}>
            {!(g.role in roles) && <option value={g.role}>{g.role || 'Choose'}</option>}{Object.entries(roles).map(([role, name]) => <option key={role} value={role}>{name}</option>)}
          </select>
          <RemoveButton label="Remove person" onClick={() => onChange(without(grants, i))} />
        </div>
      ))}
      <AddButton onClick={() => onChange([...grants, { username: '', role: Object.keys(roles)[0] }])}>Add person</AddButton>
    </>
  );
}

function TaskPanel({ id }: { id: string }) {
  const task = useStore((s) => s.doc.tasks.find((t) => t.id === id)!);
  const edit = useStore((s) => s.edit);
  const set = (change: Partial<typeof task>, key: string) => edit((d) => ({ ...d, tasks: d.tasks.map((t) => (t.id === id ? { ...t, ...change } : t)) }), `${key}:${id}`);
  return (
    <>
      <Labelled label="Name"><input className="field" value={task.name} onChange={(e) => set({ name: e.target.value }, 'name')} /></Labelled>
      <Labelled label="Description"><textarea className="field" rows={2} value={task.description} onChange={(e) => set({ description: e.target.value }, 'description')} /></Labelled>
      <Section title="People" hint="People who can do it see the task when it needs them."><Grants grants={task.grants} roles={TASK_ROLES} onChange={(grants) => set({ grants }, 'grants')} /></Section>
    </>
  );
}

function StatePanel({ state }: { state: State }) {
  const isStart = useStore((s) => s.doc.start === state.id);
  const edit = useStore((s) => s.edit);
  const update = (change: (s: State) => State, key?: string) => edit((d) => ({ ...d, states: d.states.map((s) => (s.id === state.id ? change(s) : s)) }), key && `${key}:${state.id}`);
  const set = (change: Partial<State>, key?: string) => update((s) => ({ ...s, ...change }), key);
  const kind = kindOf(state);
  return (
    <>
      <Labelled label="Name"><input className="field" value={state.name} onChange={(e) => set({ name: e.target.value }, 'name')} /></Labelled>
      <Labelled label="What happens here" hint={KINDS[kind].hint}>
        <select className="field" value={kind} onChange={(e) => update((s) => setKind(s, e.target.value as Kind))}>{(Object.keys(KINDS) as Kind[]).map((k) => <option key={k} value={k}>{KINDS[k].name}</option>)}</select>
      </Labelled>
      {isStart ? <p className="flex items-center gap-1.5 font-medium"><Flag size={14} />The workflow starts here</p>
        : <button type="button" className="btn btn-line" onClick={() => edit((d) => ({ ...d, start: state.id }))}><Flag size={14} />Start the workflow here</button>}

      {kind === 'person' && <Section title="Form" hint="What the person fills in."><Fields schema={state.inputSchema} onChange={(inputSchema) => set({ inputSchema }, 'form')} /></Section>}
      {kind === 'person' && <TimeLimit seconds={state.answerWithin ?? 0} onChange={(answerWithin) => set({ answerWithin: answerWithin || undefined }, 'answerWithin')} />}
      {kind === 'script' && <ScriptSection state={state} set={set} />}
      <Section title="Enter when" hint={isStart ? 'The start is entered by itself. A condition here is only needed to come back to it.' : undefined}><ConditionEditor target={state.id} /></Section>
      <Section title="Data it receives" hint="Copied in from elsewhere in the workflow."><Mappings state={state} onChange={(mappings) => set({ mappings }, 'mappings')} /></Section>
      <details className="border-t border-line pt-4">
        <summary className="font-semibold">Advanced</summary>
        <div className="mt-3 space-y-3">
          <Labelled label="Priority" hint="When several states could be entered, the highest number wins.">
            <input className="field" type="number" step={1} value={state.priority} onChange={(e) => set({ priority: Math.trunc(Number(e.target.value)) }, 'priority')} />
          </Labelled>
          <Labelled label="Input schema"><textarea className="field font-mono text-xs" rows={4} spellCheck={false} value={state.inputSchema} onChange={(e) => set({ inputSchema: e.target.value }, 'inputSchema')} /></Labelled>
          <Labelled label="Output schema"><textarea className="field font-mono text-xs" rows={4} spellCheck={false} value={state.outputSchema} onChange={(e) => set({ outputSchema: e.target.value }, 'outputSchema')} /></Labelled>
        </div>
      </details>
    </>
  );
}

const UNITS = { 60: 'minutes', 3600: 'hours', 86400: 'days' };
function TimeLimit({ seconds, onChange }: { seconds: number; onChange: (seconds: number) => void }) {
  const [unit, setUnit] = useState(seconds % 86_400 === 0 && seconds > 0 ? 86_400 : seconds % 3600 === 0 ? 3600 : 60);
  return (
    <Section title="Time to answer" hint={seconds ? 'After that, a “No answer in time” wire can lead on. Without one the run stops.' : 'Leave it empty to wait as long as it takes.'}>
      <div className="flex gap-1.5">
        <input className="field" type="number" min={1} step={1} aria-label="Time to answer" placeholder="No limit" value={seconds ? seconds / unit : ''} onChange={(e) => onChange(Math.max(0, Math.round(Number(e.target.value) * unit)))} />
        <select className="field w-auto!" aria-label="Unit" value={unit} onChange={(e) => { const next = Number(e.target.value); setUnit(next); onChange((seconds / unit) * next); }}>{Object.entries(UNITS).map(([size, name]) => <option key={size} value={size}>{name}</option>)}</select>
      </div>
    </Section>
  );
}

const FIELD_TYPES: Record<Field['type'], string> = { yesno: 'Yes or no', text: 'Text', integer: 'Whole number', number: 'Number', choice: 'Choice' };
function Fields({ schema, onChange }: { schema: string; onChange: (schema: string) => void }) {
  const fields = toFields(schema);
  if (!fields) return <p className="text-muted">This uses schema features the form editor does not show. Edit it under Advanced.</p>;
  const write = (next: Field[]) => onChange(fromFields(next));
  const set = (i: number, change: Partial<Field>) => {
    // Two fields with one name would silently become one.
    if (change.name !== undefined && fields.some((f, j) => j !== i && f.name === change.name)) return;
    write(replaceAt(fields, i, { ...fields[i], ...change }));
  };
  return (
    <>
      {fields.map((f, i) => (
        <div key={i} className="space-y-1.5 rounded-md border border-line p-2">
          <div className="flex gap-1.5">
            <input className="field" aria-label="Question" placeholder="Question or label" value={f.title} onChange={(e) => set(i, { title: e.target.value })} />
            <RemoveButton label="Remove field" onClick={() => write(without(fields, i))} />
          </div>
          <div className="flex gap-1.5">
            <input className="field" aria-label="Field name" value={f.name} onChange={(e) => set(i, { name: e.target.value.replace(/[^\w-]/g, '') })} />
            <select className="field w-auto!" aria-label="Type" value={f.type} onChange={(e) => set(i, { type: e.target.value as Field['type'], choices: e.target.value === 'choice' ? ['Option 1', 'Option 2'] : [] })}>
              {Object.entries(FIELD_TYPES).map(([t, name]) => <option key={t} value={t}>{name}</option>)}
            </select>
          </div>
          {f.type === 'choice' && <textarea className="field" rows={3} aria-label="Choices, one per line" value={f.choices.join('\n')} onChange={(e) => set(i, { choices: e.target.value.split('\n') })} />}
          <label className="flex items-center gap-2"><input type="checkbox" checked={f.required} onChange={(e) => set(i, { required: e.target.checked })} />Must be filled in</label>
        </div>
      ))}
      <AddButton onClick={() => write([...fields, { name: uniqueName('field', fields.map((f) => f.name)).replace(' ', ''), title: '', type: 'text', required: false, choices: [] }])}>Add field</AddButton>
    </>
  );
}

function ScriptSection({ state, set }: { state: State; set: (change: Partial<State>, key?: string) => void }) {
  const variables = useStore((s) => s.doc.variables);
  const script = state.script!;
  const update = (change: Partial<typeof script>) => set({ script: { ...script, ...change } }, 'script');
  return (
    <>
      <Section title="Script">
        <Labelled label="Command" hint="Read /orka/input.json and write the result as JSON to /orka/output.json.">
          <textarea className="field font-mono text-xs" rows={4} spellCheck={false} value={script.command} onChange={(e) => update({ command: e.target.value })} />
        </Labelled>
        <Labelled label="Docker image"><input className="field" value={script.image} onChange={(e) => update({ image: e.target.value.trim() })} /></Labelled>
        <div className="grid grid-cols-2 gap-2">
          <Labelled label="Retries"><input className="field" type="number" min={0} max={100} value={script.maxRetries} onChange={(e) => update({ maxRetries: Math.trunc(Number(e.target.value)) })} /></Labelled>
          <Labelled label="Seconds allowed" hint="0 means 500"><input className="field" type="number" min={0} value={script.timeout} onChange={(e) => update({ timeout: Math.trunc(Number(e.target.value)) })} /></Labelled>
        </div>
        {variables.length > 0 && (
          <fieldset><legend className="mb-1 font-medium">Variables it can use</legend>
            {variables.map((v) => (
              <label key={v.id} className="flex items-center gap-2"><input type="checkbox" checked={script.env.includes(v.id)} onChange={(e) => update({ env: e.target.checked ? [...script.env, v.id] : script.env.filter((x) => x !== v.id) })} />{v.name}</label>
            ))}
          </fieldset>
        )}
        <Secrets chosen={script.secrets ?? []} onChange={(secrets) => update({ secrets: secrets.length ? secrets : undefined })} />
      </Section>
      <Section title="Results" hint="The fields the script writes, so wires can check them."><Fields schema={state.outputSchema} onChange={(outputSchema) => set({ outputSchema }, 'results')} /></Section>
    </>
  );
}

/** Passwords and keys for the script. Only their names are part of the workflow. */
function Secrets({ chosen, onChange }: { chosen: string[]; onChange: (names: string[]) => void }) {
  const mine = useLive(secrets, '', 60_000).data;
  if (!mine) return null;
  const names = [...new Set([...mine.map((s) => s.name), ...chosen])];
  return (
    <fieldset><legend className="mb-1 font-medium">Secrets it can use</legend>
      {names.map((name) => (
        <label key={name} className="flex items-center gap-2"><input type="checkbox" checked={chosen.includes(name)} onChange={(e) => onChange(e.target.checked ? [...chosen, name] : chosen.filter((x) => x !== name))} />{name}{!mine.some((s) => s.name === name) && <span className="text-xs" style={{ color: 'var(--failed)' }}>you have no such secret</span>}</label>
      ))}
      <p className="text-xs text-muted">{names.length === 0 ? 'Passwords and keys do not belong in the command. ' : 'The script reads them as environment variables, such as $NAME. '}<Link to="/settings" className="link">{names.length === 0 ? 'Add a secret in the settings' : 'Manage secrets'}</Link></p>
    </fieldset>
  );
}

function Mappings({ state, onChange }: { state: State; onChange: (mappings: Mapping[]) => void }) {
  const doc = useStore((s) => s.doc);
  const others = doc.states.filter((s) => s.id !== state.id);
  const list = state.mappings;
  const newSource = (kind: Source['kind']): Source => (kind === 'constant' ? { kind, value: '' } : kind === 'variable' ? { kind, variable: doc.variables[0]?.id ?? '' } : { kind, state: others[0]?.id ?? '', path: '' });
  return (
    <>
      {list.map((m, i) => {
        const setFrom = (from: Source) => onChange(replaceAt(list, i, { ...m, from }));
        const from = m.from;
        return (
          <div key={i} className="space-y-1.5 rounded-md border border-line p-2">
            <div className="flex gap-1.5">
              <PathInput label="Field to fill" source={{ state: state.id, kind: 'input' }} path={m.to} onChange={(to) => onChange(replaceAt(list, i, { ...m, to }))} />
              <RemoveButton label="Remove mapping" onClick={() => onChange(without(list, i))} />
            </div>
            <select className="field" aria-label="Where from" value={from.kind} onChange={(e) => setFrom(newSource(e.target.value as Source['kind']))}>
              <option value="input">from the input of a state</option><option value="output">from the output of a state</option>
              <option value="variable" disabled={doc.variables.length === 0}>from a variable</option><option value="constant">a fixed value</option>
            </select>
            {from.kind === 'constant' && <ValueInput label="Fixed value" value={from.value} onChange={(value) => setFrom({ kind: 'constant', value })} />}
            {from.kind === 'variable' && <select className="field" aria-label="Variable" value={from.variable} onChange={(e) => setFrom({ kind: 'variable', variable: e.target.value })}>{doc.variables.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</select>}
            {(from.kind === 'input' || from.kind === 'output') && (
              <>
                <select className="field" aria-label="State" value={from.state} onChange={(e) => setFrom({ ...from, state: e.target.value, path: '' })}>
                  {!doc.states.some((s) => s.id === from.state) && <option value={from.state}>Choose a state</option>}{doc.states.map((s) => <option key={s.id} value={s.id}>{stateLabel(doc, s)}</option>)}
                </select>
                <PathInput label="Field to read" source={{ state: from.state, kind: from.kind }} path={from.path} onChange={(path) => setFrom({ ...from, path })} />
              </>
            )}
          </div>
        );
      })}
      <AddButton onClick={() => onChange([...list, { to: '', from: newSource(others.length ? 'input' : 'constant') }])}>Add data</AddButton>
    </>
  );
}

function VariablePanel({ variable }: { variable: Variable }) {
  const edit = useStore((s) => s.edit);
  const set = (change: Partial<Variable>, key?: string) => edit((d) => ({ ...d, variables: d.variables.map((v) => (v.id === variable.id ? { ...v, ...change } : v)) }), key && `${key}:${variable.id}`);
  const types: Record<VariableType, string> = { STRING: 'Text', INTEGER: 'Whole number', BOOLEAN: 'Yes or no', ENUM: 'Choice', JSON: 'JSON' };
  const first: Record<VariableType, Variable['defaultValue']> = { STRING: '', ENUM: '', INTEGER: 0, BOOLEAN: false, JSON: {} };
  return (
    <>
      <Labelled label="Name"><input className="field" value={variable.name} onChange={(e) => set({ name: e.target.value.trim() }, 'name')} /></Labelled>
      <Labelled label="Type"><select className="field" value={variable.type} onChange={(e) => set({ type: e.target.value as VariableType, defaultValue: first[e.target.value as VariableType] })}>{Object.entries(types).map(([t, name]) => <option key={t} value={t}>{name}</option>)}</select></Labelled>
      <Labelled label="Starts as"><ValueInput label="Starts as" value={variable.defaultValue} hint={{ from: variable.id, kind: 'variable', path: '' }} onChange={(defaultValue) => set({ defaultValue }, 'value')} /></Labelled>
    </>
  );
}

function GatePanel({ id }: { id: string }) {
  const doc = useStore((s) => s.doc);
  const edit = useStore((s) => s.edit);
  const gate = doc.gates.find((g) => g.id === id)!;
  const inputs = incoming(doc, id).length;
  const hints = { and: 'True when every wire going in is true.', or: 'True when at least one wire going in is true.', not: 'True when the wire going in is not. That includes the time before anything has happened there.' };
  return (
    <Labelled label="True when" hint={hints[gate.op]}>
      <select className="field" value={gate.op} onChange={(e) => edit((d) => ({ ...d, gates: d.gates.map((g) => (g.id === id ? { ...g, op: e.target.value as typeof g.op } : g)) }))}>
        <option value="and">All of these (AND)</option><option value="or">Any of these (OR)</option>
        <option value="not" disabled={inputs > 1}>Not (NOT){inputs > 1 ? ', takes only one wire' : ''}</option>
      </select>
    </Labelled>
  );
}

function WirePanel({ wire }: { wire: Wire }) {
  const doc = useStore((s) => s.doc);
  const edit = useStore((s) => s.edit);
  const name = (id: string) => {
    const state = doc.states.find((s) => s.id === id);
    const gate = doc.gates.find((g) => g.id === id);
    return state ? stateLabel(doc, state) : gate ? `${gate.op.toUpperCase()} gate` : id === COMPLETED ? 'Workflow completed' : id === FAILED ? 'Workflow failed' : doc.variables.find((v) => v.id === id)?.name;
  };
  if (wire.kind === 'gate') return <p>Carries the result of the {name(wire.from)} to {name(wire.to)}.</p>;
  const atom: Atom = { t: 'atom', kind: wire.kind, from: wire.from, path: wire.path, op: wire.op, value: wire.value };
  const onChange = ({ kind, from, path, op, value }: Atom) => edit((d) => ({ ...d, wires: d.wires.map((w) => (w.id === wire.id ? { ...w, kind, from, path, op, value } : w)) }), `wire:${wire.id}`);
  return (
    <>
      <div className="space-y-2 border-l-4 pl-3" style={{ borderColor: WIRES[wire.kind].color }}>
        <KindSelect atom={atom} onChange={onChange} /><p className="text-xs text-muted">{wire.kind === 'failed' && doc.states.some((s) => s.id === wire.from && kindOf(s) === 'person') ? NO_ANSWER.hint : WIRES[wire.kind].hint}</p>
        <AtomFields atom={atom} onChange={onChange} />
      </div>
      <p>Leads to <b>{name(wire.to)}</b></p>
    </>
  );
}
