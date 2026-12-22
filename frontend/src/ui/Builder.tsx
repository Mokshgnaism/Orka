import { ReactFlowProvider, useReactFlow } from '@xyflow/react';
import { Braces, CircleAlert, CircleCheck, FolderOpen, Redo2, SquareDashed, Undo2, Variable, WandSparkles, X } from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import { approvalExample, gatesExample, reviewExample } from '../examples';
import { fromDefinition, toDefinition } from '../model/definition';
import { absolute } from '../model/graph';
import { autoLayout } from '../model/layout';
import { emptyDoc, kindOf, type Doc, type Kind, type WireKind } from '../model/types';
import { validate, type Problem } from '../model/validate';
import { draft, drafts } from '../api';
import { useLive } from '../live';
import { useStore } from '../store';
import { Time } from './page';
import { addFromToolbox, type Tool } from './add';
import { Canvas, fit } from './Canvas';
import { KINDS, NO_ANSWER, WIRES } from './looks';
import { Panel } from './Panel';
import { RunButtons } from './Run';

export function Builder() {
  return <ReactFlowProvider><Editor /></ReactFlowProvider>;
}

function Editor() {
  const doc = useStore((s) => s.doc);
  const problems = useMemo(() => validate(doc), [doc]);
  const [json, setJson] = useState(false);
  const flow = useReactFlow();
  const refit = () => requestAnimationFrame(() => fit(flow));

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') useStore.getState().closeMenu();
      if (!(e.ctrlKey || e.metaKey) || (e.target as HTMLElement).closest('input, textarea, dialog')) return;
      const key = e.key.toLowerCase();
      if (key === 'z') { e.preventDefault(); if (e.shiftKey) useStore.getState().redo(); else useStore.getState().undo(); }
      if (key === 'y') { e.preventDefault(); useStore.getState().redo(); }
      // Selected text is copied as text.
      if (key === 'c' && !window.getSelection()?.toString() && useStore.getState().copy()) e.preventDefault();
      if (key === 'v') { e.preventDefault(); useStore.getState().paste(); }
      if (key === 'd') { e.preventDefault(); useStore.getState().duplicate(); }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  const open = (next: Doc) => { useStore.getState().load(next); refit(); };
  return (
    <div className="flex h-full flex-col">
      <TopBar problems={problems} onJson={() => setJson(true)} onOpen={open} onTidy={() => { useStore.getState().edit(autoLayout); refit(); }} />
      <div className="flex min-h-0 flex-1">
        <Toolbox />
        <main className="relative min-w-0 flex-1">
          <Canvas problems={problems} />
          {doc.tasks.length === 0 && (
            <div className="pointer-events-none absolute inset-0 grid place-items-center"><p className="max-w-80 text-center text-lg text-muted">Drag “Task” here to begin. Then choose what happens in it.</p></div>
          )}
          <WirePicker />
          <Notice />
        </main>
        <Panel />
      </div>
      <Menu />
      {json && <JsonDialog problems={problems} onClose={() => setJson(false)} onOpen={open} />}
    </div>
  );
}

function TopBar({ problems, onJson, onOpen, onTidy }: { problems: Problem[]; onJson: () => void; onOpen: (doc: Doc) => void; onTidy: () => void }) {
  const { doc, past, future, saved, undo, redo, edit } = useStore();
  return (
    <header className="flex h-14 shrink-0 items-center gap-1 border-b border-line bg-surface px-3">
      <h1 className="sr-only">Builder</h1>
      <input aria-label="Workflow name" className="min-w-0 max-w-72 flex-1 rounded-md px-2 py-1 text-base font-semibold hover:bg-sunken" value={doc.name} onChange={(e) => edit((d) => ({ ...d, name: e.target.value }), 'name')} />
      <button type="button" className="btn p-2" aria-label="Undo" title="Undo" disabled={past.length === 0} onClick={undo}><Undo2 size={17} /></button>
      <button type="button" className="btn p-2" aria-label="Redo" title="Redo" disabled={future.length === 0} onClick={redo}><Redo2 size={17} /></button>
      <span role="status" className="hidden text-sm text-muted xl:inline">{{ saved: '', saving: 'Saving', here: 'Saved in this browser only' }[saved] || (past.length > 0 ? 'Draft saved' : '')}</span>
      <span className="ml-auto" />
      <Problems problems={problems} />
      <Dropdown label={<><FolderOpen size={16} />Open</>}>
        {(close) => ([['Blank workflow', emptyDoc], ['Example: purchase approval', approvalExample], ['Example: two ways to go ahead', gatesExample], ['Example: draft and review', reviewExample]] as const).map(([name, make]) => (
          <button key={name} type="button" className="btn w-full justify-start! whitespace-nowrap" onClick={() => { onOpen(make()); close(); }}>{name}</button>
        )).concat(<DraftList key="drafts" onOpen={() => close()} />)}
      </Dropdown>
      <button type="button" className="btn" onClick={onTidy}><WandSparkles size={16} />Tidy up</button>
      <button type="button" className="btn" onClick={onJson}><Braces size={16} />JSON</button>
      <RunButtons problems={problems} />
    </header>
  );
}

function DraftList({ onOpen }: { onOpen: () => void }) {
  const { data } = useLive(drafts);
  const flow = useReactFlow();
  const current = useStore((s) => s.draft);
  const others = data?.filter((d) => d.id !== current).slice(0, 8) ?? [];
  if (others.length === 0) return null;
  const open = (id: string) => void draft(id).then((doc) => { useStore.getState().load(doc, id); requestAnimationFrame(() => fit(flow)); onOpen(); }, (e: Error) => useStore.getState().notify(e.message));
  return <div className="mt-1 border-t border-line pt-1"><p className="px-2.5 py-1 text-xs text-muted">Your drafts</p>{others.map((d) => <button key={d.id} type="button" className="btn w-full justify-start!" onClick={() => open(d.id)}><span className="max-w-60 truncate">{d.name || 'Unnamed'}</span><span className="ml-auto pl-3 text-xs font-normal text-muted"><Time at={d.updatedAt} /></span></button>)}</div>;
}

function Dropdown({ label, children }: { label: React.ReactNode; children: (close: () => void) => React.ReactNode }) {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const away = (e: Event) => { if (!(e instanceof KeyboardEvent ? e.key === 'Escape' : !box.current?.contains(e.target as globalThis.Node))) return; setOpen(false); };
    document.addEventListener('pointerdown', away, true);
    document.addEventListener('keydown', away);
    return () => { document.removeEventListener('pointerdown', away, true); document.removeEventListener('keydown', away); };
  }, [open]);
  return (
    <div ref={box} className="relative">
      <button type="button" className="btn" aria-expanded={open} onClick={() => setOpen(!open)}>{label}</button>
      {open && <div className="absolute right-0 top-full z-20 mt-1 max-h-96 overflow-y-auto rounded-lg border border-line bg-surface p-1.5 shadow-lg">{children(() => setOpen(false))}</div>}
    </div>
  );
}

function Problems({ problems }: { problems: Problem[] }) {
  const flow = useReactFlow();
  const show = (p: Problem) => {
    if (!p.target) { useStore.getState().select([]); return; }
    useStore.getState().select([p.target]);
    const { doc } = useStore.getState();
    const at = absolute(doc, doc.wires.find((w) => w.id === p.target)?.to ?? p.target);
    void flow.setCenter(at.x + 90, at.y + 30, { zoom: Math.max(0.8, flow.getZoom()), duration: 250 });
  };
  const errors = problems.filter((p) => p.level === 'error').length;
  if (problems.length === 0) return <span className="flex items-center gap-1.5 px-2 font-medium"><CircleCheck size={16} />No problems</span>;
  return (
    <Dropdown label={<><CircleAlert size={16} />{errors > 0 ? `${errors} to fix` : `${problems.length} to check`}</>}>
      {(close) => problems.map((p, i) => (
        <button key={i} type="button" className="btn w-80 justify-start! text-left font-normal!" onClick={() => { show(p); close(); }}>
          <span className="w-12 shrink-0 text-xs font-semibold">{p.level === 'error' ? 'Fix' : 'Check'}</span>{p.text}
        </button>
      ))}
    </Dropdown>
  );
}

const Item = ({ tool, title, onAdd, children }: { tool: Tool; title: string; onAdd: (tool: Tool) => void; children: React.ReactNode }) => (
  <button type="button" draggable title={title} className="btn w-full cursor-grab! justify-start! py-2" onClick={() => onAdd(tool)}
    onDragStart={(e) => { e.dataTransfer.setData('application/orka', tool); e.dataTransfer.effectAllowed = 'copy'; }}>{children}</button>
);

function Toolbox() {
  const flow = useReactFlow();
  const addInView = (tool: Tool) => {
    // Clicking adds to the selected task when there is one, otherwise in the middle of what is visible.
    const { doc, selection } = useStore.getState();
    const task = doc.tasks.find((t) => t.id === selection[0]) ?? doc.tasks.find((t) => t.id === doc.states.find((s) => s.id === selection[0])?.task);
    if (task && tool in KINDS) {
      const inside = doc.states.filter((s) => s.task === task.id);
      const y = inside.length ? Math.max(...inside.map((s) => s.pos.y)) + 84 : 54;
      addFromToolbox(tool, { x: task.pos.x + 114, y: task.pos.y + y + 29 }, task.id);
      return;
    }
    const box = document.querySelector('.react-flow')!.getBoundingClientRect();
    addFromToolbox(tool, flow.screenToFlowPosition({ x: box.x + box.width / 2 + (Math.random() - 0.5) * 80, y: box.y + box.height / 2 + (Math.random() - 0.5) * 80 }));
  };
  return (
    <nav aria-label="Things to add" className="flex w-44 shrink-0 flex-col overflow-y-auto border-r border-line bg-surface p-2">
      <p className="px-2.5 pb-1 pt-1 text-sm text-muted">Drag onto the canvas</p>
      <Item onAdd={addInView} tool="task" title="An empty task. Choose what happens in it afterwards"><SquareDashed size={17} />Task</Item>
      <hr className="my-2 border-line" />
      <p className="px-2.5 pb-1 text-sm text-muted">What happens in it</p>
      {(Object.keys(KINDS) as Kind[]).map((k) => { const K = KINDS[k]; return <Item key={k} onAdd={addInView} tool={k} title={K.hint}><K.icon size={17} />{K.name}</Item>; })}
      <hr className="my-2 border-line" />
      <Item onAdd={addInView} tool="variable" title="A value the whole workflow can use"><Variable size={17} />Variable</Item>
      <hr className="my-2 border-line" />
      <p className="px-2.5 pb-1 text-sm text-muted">Combine wires</p>
      {([['and', 'All of these'], ['or', 'Any of these'], ['not', 'The opposite']] as const).map(([op, words]) => (
        <Item key={op} onAdd={addInView} tool={op} title={words}><span className="gate size-8! text-[11px]!">{op.toUpperCase()}</span>{words}</Item>
      ))}
    </nav>
  );
}

/** Doubles as the legend for the wire colours. */
function WirePicker() {
  const mode = useStore((s) => s.wireMode);
  const kinds = (Object.keys(WIRES) as WireKind[]).filter((k) => k !== 'variable');
  return (
    <div role="radiogroup" aria-label="New wires check" className="absolute bottom-4 left-1/2 flex max-w-[calc(100%-7rem)] -translate-x-1/2 items-center gap-0.5 overflow-x-auto rounded-lg border border-line bg-surface p-1 whitespace-nowrap">
      <button type="button" role="radio" aria-checked={mode === 'ask'} className={`btn ${mode === 'ask' ? 'btn-ink' : ''}`} onClick={() => useStore.getState().setWireMode('ask')}>Ask me</button>
      {kinds.map((k) => {
        const W = WIRES[k];
        return (
          <button key={k} type="button" role="radio" aria-checked={mode === k} title={W.hint} className={`btn ${mode === k ? 'btn-ink' : ''}`} onClick={() => useStore.getState().setWireMode(k)}>
            <svg width="24" height="6" aria-hidden><line x1="2" y1="3" x2="22" y2="3" stroke={W.color} strokeWidth="4" strokeDasharray={W.dash && '6 5'} strokeLinecap="round" /></svg>{W.name}
          </button>
        );
      })}
    </div>
  );
}

const Choice = ({ title, hint, onClick, mark }: { title: string; hint: string; onClick: () => void; mark: React.ReactNode }) => (
  <button type="button" className="btn w-full items-start! justify-start! text-left" onClick={onClick}>{mark}<span><span className="block">{title}</span><span className="block text-xs font-normal text-muted">{hint}</span></span></button>
);

/** Appears where a wire was dropped. */
function Menu() {
  const menu = useStore((s) => s.menu);
  const doc = useStore((s) => s.doc);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => { box.current?.querySelector('button')?.focus(); }, [menu?.step, menu?.to]);
  if (!menu) return null;
  const { chooseKind, chooseJoin, closeMenu } = useStore.getState();
  const source = doc.states.find((s) => s.id === menu.from);
  const kinds = (['in', 'input', 'output', 'failed'] as const).filter((k) => k !== 'failed' || source?.script || (source && kindOf(source) === 'person'));
  return (
    <div className="fixed inset-0 z-30" onPointerDown={(e) => { if (e.target === e.currentTarget) closeMenu(); }}>
      <div ref={box} role="dialog" aria-label={menu.step === 'kind' ? 'What should this wire check?' : 'Combine with the wire already there'} className="absolute w-72 rounded-lg border border-line bg-surface p-1.5 shadow-lg"
        style={{ left: Math.min(menu.x + 8, window.innerWidth - 300), top: Math.min(menu.y + 8, window.innerHeight - 270) }}>
        <p className="px-2.5 py-1.5 font-semibold">{menu.step === 'kind' ? 'What should this wire check?' : 'There is a wire here already. Continue when…'}</p>
        {menu.step === 'kind' ? kinds.map((k) => { const W = k === 'failed' && !source?.script ? { ...WIRES[k], ...NO_ANSWER } : WIRES[k]; return <Choice key={k} title={W.name} hint={W.hint} onClick={() => chooseKind(k)} mark={<W.icon size={17} className="mt-0.5 shrink-0" style={{ color: W.color }} />} />; })
          : ([['and', 'All of these are true', 'Adds an AND gate'], ['or', 'Any of these is true', 'Adds an OR gate']] as const).map(([op, title, hint]) => (
            <Choice key={op} title={title} hint={hint} onClick={() => chooseJoin(op)} mark={<span className="gate size-8! shrink-0 text-[11px]!">{op.toUpperCase()}</span>} />
          ))}
      </div>
    </div>
  );
}

function Notice() {
  const notice = useStore((s) => s.notice);
  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => useStore.getState().notify(null), 5000);
    return () => clearTimeout(timer);
  }, [notice]);
  return <div role="status" className="pointer-events-none absolute left-1/2 top-4 z-10 -translate-x-1/2">{notice && <p className="rounded-md bg-ink px-3 py-2 font-medium text-on-ink">{notice}</p>}</div>;
}

function JsonDialog({ problems, onClose, onOpen }: { problems: Problem[]; onClose: () => void; onOpen: (doc: Doc) => void }) {
  const doc = useStore((s) => s.doc);
  const errors = problems.filter((p) => p.level === 'error');
  const exported = useMemo(() => (errors.length > 0 ? '' : JSON.stringify(toDefinition(doc), null, 2)), [doc, errors.length]);
  const [text, setText] = useState(exported);
  const [message, setMessage] = useState<string | null>(null);
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => { dialog.current?.showModal(); }, []);
  const openText = () => {
    try { onOpen(autoLayout(fromDefinition(JSON.parse(text)))); onClose(); } catch (e) { setMessage(e instanceof SyntaxError ? `This is not valid JSON: ${e.message}` : (e as Error).message); }
  };
  const download = () => {
    const url = URL.createObjectURL(new Blob([exported], { type: 'application/json' }));
    Object.assign(document.createElement('a'), { href: url, download: `${doc.name.trim().toLowerCase().replace(/[^a-z0-9]+/g, '-') || 'workflow'}.json` }).click();
    URL.revokeObjectURL(url);
  };
  return (
    <dialog ref={dialog} aria-label="Workflow as JSON" onClose={onClose} className="m-auto flex h-[min(44rem,90vh)] w-[min(52rem,92vw)] flex-col rounded-xl border border-line bg-surface p-5 text-ink backdrop:bg-black/40">
      <div className="flex items-center"><h2 className="text-lg font-semibold">Workflow as JSON</h2><button type="button" className="btn ml-auto p-1.5" aria-label="Close" onClick={onClose}><X size={17} /></button></div>
      <p className="mb-3 text-muted">This is what Orka runs. Paste a definition here to open it on the canvas.</p>
      {errors.length > 0 && <p className="mb-3 rounded-md border border-ink p-2.5"><b>Nothing to export yet.</b> First fix: {errors.slice(0, 3).map((p) => p.text).join('; ')}{errors.length > 3 ? `; and ${errors.length - 3} more` : ''}.</p>}
      <textarea className="field min-h-0 flex-1 resize-none font-mono text-xs" aria-label="JSON" spellCheck={false} placeholder="Paste a workflow definition" value={text} onChange={(e) => { setText(e.target.value); setMessage(null); }} />
      {message && <p role="alert" className="mt-2 font-medium">{message}</p>}
      <div className="mt-3 flex gap-2">
        <button type="button" className="btn btn-line" disabled={!exported} onClick={() => void navigator.clipboard.writeText(exported).then(() => setMessage('Copied'), () => setMessage('Your browser did not allow copying. Select the text and copy it.'))}>Copy</button>
        <button type="button" className="btn btn-line" disabled={!exported} onClick={download}>Download</button>
        <button type="button" className="btn btn-ink ml-auto" disabled={!text.trim() || text === exported} onClick={openText}>Open on the canvas</button>
      </div>
    </dialog>
  );
}
