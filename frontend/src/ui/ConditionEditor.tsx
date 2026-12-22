import { Plus, X } from 'lucide-react';
import { useState } from 'react';
import { atomKey, isComplete, parse, print, OPS, type Atom, type Expr } from '../model/condition';
import { nameAtoms } from '../model/definition';
import { readCondition, writeCondition } from '../model/graph';
import { kindOf, type Doc, type Op, type WireKind } from '../model/types';
import { suggest, useStore } from '../store';
import { NO_ANSWER, WIRES, fieldName, show } from './looks';
import { PathInput, ValueInput, stateLabel } from './inputs';

/** The same condition as the wires on the canvas, as rows. */
export function ConditionEditor({ target }: { target: string }) {
  const doc = useStore((s) => s.doc);
  const edit = useStore((s) => s.edit);
  const [typing, setTyping] = useState(false);
  const expr = readCondition(doc, target);
  const write = (next: Expr | null) => edit((d) => writeCondition(d, target, next), `condition:${target}`);
  const addRow = () => {
    const atom = firstAtom(doc, target);
    if (atom) write(!expr ? atom : expr.t === 'and' || expr.t === 'or' ? { ...expr, items: [...expr.items, atom] } : { t: 'and', items: [expr, atom] });
  };
  return (
    <div className="space-y-2">
      {expr ? <Node expr={expr} target={target} onChange={write} /> : <p className="text-muted">Nothing yet. Draw a wire to it on the canvas, or add a condition here.</p>}
      <div className="flex flex-wrap gap-2">
        <button type="button" className="btn btn-line" onClick={addRow}><Plus size={14} />Add condition</button>
        {expr && <button type="button" className="btn" onClick={() => setTyping(!typing)} aria-expanded={typing}>{typing ? 'Hide expression' : 'Type it instead'}</button>}
      </div>
      {typing && expr && (isComplete(expr) ? <Typed key={JSON.stringify(expr)} expr={expr} onApply={write} /> : <p>Fill the empty groups first.</p>)}
    </div>
  );
}

function firstAtom(doc: Doc, target: string): Atom | null {
  const source = doc.states.find((s) => s.id !== target);
  return source ? { t: 'atom', from: source.id, ...suggest(doc, source.id, 'in') } : null;
}

function Node({ expr, target, onChange }: { expr: Expr; target: string; onChange: (next: Expr | null) => void }) {
  const doc = useStore((s) => s.doc);
  const negated = expr.t === 'not';
  const inner = expr.t === 'not' ? expr.item : expr;
  const setInner = (next: Expr | null) => onChange(expr.t === 'not' ? (next ? { ...expr, item: next } : null) : next);
  const buttons = (
    <>
      <button type="button" aria-pressed={negated} title="True when the rest is not" onClick={() => onChange(negated ? inner : { t: 'not', item: expr })}
        className={`btn px-2 py-0.5 ${negated ? 'btn-ink' : 'text-muted'}`}>Not</button>
      <button type="button" className="btn p-1" aria-label="Remove" onClick={() => onChange(null)}><X size={14} /></button>
    </>
  );
  if (!inner) {
    return <div className="flex items-center gap-1 rounded-md border border-line p-2">Not of nothing yet<span className="ml-auto flex">
      <button type="button" className="btn" onClick={() => setInner(firstAtom(doc, target))}>Add</button>{buttons}</span></div>;
  }
  if (inner.t === 'atom') return <Row atom={inner} onChange={setInner}>{buttons}</Row>;
  if (inner.t === 'not') return <div className="rounded-md border border-line p-2"><div className="mb-1 flex justify-end">{buttons}</div><Node expr={inner} target={target} onChange={setInner} /></div>;
  const addItem = (item: Expr | null) => item && setInner({ ...inner, items: [...inner.items, item] });
  const atom = firstAtom(doc, target);
  return (
    <div className="rounded-lg border border-line bg-sunken p-2">
      <div className="mb-2 flex items-center gap-1">
        <select className="field w-auto! py-1 font-medium" aria-label="How to combine" value={inner.t} onChange={(e) => setInner({ ...inner, t: e.target.value as 'and' | 'or' })}>
          <option value="and">All of these</option><option value="or">Any of these</option>
        </select>
        <span className="ml-auto flex">{buttons}</span>
      </div>
      <div className="space-y-2">
        {inner.items.map((item, i) => (
          <Node key={item.id ?? i} expr={item} target={target}
            onChange={(next) => setInner({ ...inner, items: next ? inner.items.map((old, j) => (j === i ? next : old)) : inner.items.filter((_, j) => j !== i) })} />
        ))}
      </div>
      <div className="mt-1 flex">
        <button type="button" className="btn text-muted" onClick={() => addItem(atom)}><Plus size={13} />Condition</button>
        <button type="button" className="btn text-muted" onClick={() => atom && addItem({ t: inner.t === 'and' ? 'or' : 'and', items: [atom] })}><Plus size={13} />Group</button>
      </div>
    </div>
  );
}

function Row({ atom, onChange, children }: { atom: Atom; onChange: (next: Atom) => void; children: React.ReactNode }) {
  return (
    <div className="rounded-md border border-line border-l-4 bg-surface p-2" style={{ borderLeftColor: WIRES[atom.kind].color }}>
      <div className="mb-1.5 flex items-center">
        <KindSelect atom={atom} onChange={onChange} /><span className="ml-auto flex">{children}</span>
      </div>
      <AtomFields atom={atom} onChange={onChange} />
    </div>
  );
}

export function KindSelect({ atom, onChange }: { atom: Atom; onChange: (next: Atom) => void }) {
  const doc = useStore((s) => s.doc);
  const asks = doc.states.some((s) => s.id === atom.from && kindOf(s) === 'person');
  const setKind = (kind: WireKind) => {
    const wasVariable = atom.kind === 'variable';
    const from = kind === 'variable' ? doc.variables[0]?.id : wasVariable ? doc.states[0]?.id : atom.from;
    if (from) onChange({ ...atom, from, ...suggest(doc, from, kind) });
  };
  return (
    <select className="field w-auto! py-1" aria-label="What to check" value={atom.kind} onChange={(e) => setKind(e.target.value as WireKind)}>
      {(Object.keys(WIRES) as WireKind[]).map((k) => <option key={k} value={k} disabled={k === 'variable' && doc.variables.length === 0}>{k === 'failed' && asks ? NO_ANSWER.name : WIRES[k].name}</option>)}
    </select>
  );
}

export function AtomFields({ atom, onChange }: { atom: Atom; onChange: (next: Atom) => void }) {
  const doc = useStore((s) => s.doc);
  const compares = atom.kind === 'input' || atom.kind === 'output' || atom.kind === 'variable';
  return (
    <div className="space-y-1.5">
      <select className="field" aria-label={atom.kind === 'variable' ? 'Variable' : 'State'} value={atom.from}
        onChange={(e) => onChange({ ...atom, from: e.target.value, ...(atom.kind === 'variable' ? {} : { path: '' }) })}>
        {atom.kind === 'variable' ? doc.variables.map((v) => <option key={v.id} value={v.id}>{v.name}</option>) : doc.states.map((s) => <option key={s.id} value={s.id}>{stateLabel(doc, s)}</option>)}
      </select>
      {(atom.kind === 'input' || atom.kind === 'output') && <PathInput label="Field" source={{ state: atom.from, kind: atom.kind }} path={atom.path} onChange={(path) => onChange({ ...atom, path })} />}
      {compares && (
        <div className="flex gap-1.5">
          <select className="field w-auto!" aria-label="Comparison" value={atom.op} onChange={(e) => onChange({ ...atom, op: e.target.value as Op, value: e.target.value === 'EXISTS' ? null : atom.value ?? '' })}>
            {(Object.keys(OPS) as Op[]).map((op) => <option key={op} value={op}>{OPS[op].words}</option>)}
          </select>
          {atom.op !== 'EXISTS' && <ValueInput label="Value" value={atom.value} hint={{ from: atom.from, kind: atom.kind, path: atom.path }} onChange={(value) => onChange({ ...atom, value })} />}
        </div>
      )}
      {atom.kind === 'in' && <p className="text-xs text-muted">True only while the task is in that state.</p>}
    </div>
  );
}

function Typed({ expr, onApply }: { expr: Expr; onApply: (next: Expr) => void }) {
  const doc = useStore((s) => s.doc);
  const { names, list } = nameAtoms(expr);
  const [text, setText] = useState(print(expr, (a) => names.get(atomKey(a))!));
  const [problem, setProblem] = useState<string | null>(null);
  const describe = (a: Atom) => {
    const state = doc.states.find((s) => s.id === a.from);
    const what = state ? stateLabel(doc, state) : doc.variables.find((v) => v.id === a.from)?.name;
    return `${a.kind === 'failed' && state && kindOf(state) === 'person' ? NO_ANSWER.name : WIRES[a.kind].name}: ${what}${a.path ? `, ${fieldName(a.path)}` : ''}${a.kind === 'in' || a.kind === 'failed' ? '' : ` ${OPS[a.op].words} ${a.op === 'EXISTS' ? '' : show(a.value)}`}`;
  };
  const apply = () => {
    try {
      // Without ids: a condition used twice must become two wires.
      onApply(parse(text, (name) => { const a = list.find((x) => names.get(atomKey(x)) === name); return a && { ...a, id: undefined }; }));
      setProblem(null);
    } catch (e) { setProblem((e as Error).message); }
  };
  return (
    <div className="space-y-1.5 rounded-md border border-line p-2">
      <textarea className="field font-mono" rows={2} aria-label="Expression" value={text} onChange={(e) => setText(e.target.value)} spellCheck={false} />
      <ul className="text-xs text-muted">{list.map((a) => <li key={atomKey(a)}><b className="text-ink">{names.get(atomKey(a))}</b> {describe(a)}</li>)}</ul>
      <p className="text-xs text-muted">Use &amp;&amp; for and, || for or, ! for not, and brackets.</p>
      {problem && <p role="alert" className="font-medium">{problem}</p>}
      <button type="button" className="btn btn-line" onClick={apply}>Apply</button>
    </div>
  );
}
