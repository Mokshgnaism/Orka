import { Play, SquarePen, X } from 'lucide-react';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { definitions, definitionSource, startRun, type Definition } from '../api';
import { useLive } from '../live';
import { openSource } from '../model/source';
import { emptyDoc } from '../model/types';
import { navigate, useParam } from '../router';
import { useSession } from '../session';
import { useStore } from '../store';
import { Labelled } from '../ui/inputs';
import { Empty, Loading, Page, Time } from '../ui/page';

export async function openInBuilder(definition: Definition): Promise<void> {
  const doc = openSource(await definitionSource(definition.id));
  useStore.getState().load({ ...doc, version: definition.version + 1 });
  useStore.getState().notify(`Opened “${definition.name}”. Undo brings back what you had before.`);
  navigate('/builder');
}

export function Workflows() {
  const { data, problem } = useLive(definitions);
  const [search, setSearch] = useParam('q');
  const [starting, setStarting] = useState<Definition | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const list = data?.filter((d) => `${d.name} ${d.createdBy}`.toLowerCase().includes(search.toLowerCase()))
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt) || a.name.localeCompare(b.name) || b.version - a.version);
  const fresh = () => { useStore.getState().load(emptyDoc()); useStore.getState().notify('A new workflow. Undo brings back what you had before.'); navigate('/builder'); };
  return (
    <Page title="Workflows" actions={<button type="button" className="btn btn-ink" onClick={fresh}>New workflow</button>}>
      <input className="field mb-4 w-60!" type="search" aria-label="Search workflows" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
      {message && <p role="alert" className="mb-4 font-medium">{message}</p>}
      {!list ? <Loading problem={problem} /> : list.length === 0 ? <Empty>{search ? 'No workflow matches your search.' : 'No workflows yet. Draw one in the builder and publish it.'}</Empty> : (
        <ul className="list">
          {list.map((d) => (
            <li key={d.id} aria-label={d.name} className="flex flex-wrap items-center gap-x-3 gap-y-2 px-4 py-3">
              <span className="min-w-48 flex-1"><span className="block font-semibold">{d.name}{d.version > 0 && <span className="ml-2 font-normal text-muted">version {d.version}</span>}</span>
                <span className="block text-muted">{d.tasks.length} {d.tasks.length === 1 ? 'task' : 'tasks'}{d.createdBy ? `, by ${d.createdBy}` : ''} <Time at={d.createdAt} /></span></span>
              <button type="button" className="btn btn-line" disabled={!d.openable} title={d.openable ? undefined : 'Published before Orka kept drawings, so it cannot be opened'} onClick={() => void openInBuilder(d).catch((e: Error) => setMessage(e.message))}><SquarePen size={15} />Open</button>
              <button type="button" className="btn btn-line" onClick={() => setStarting(d)}><Play size={15} />Start</button>
            </li>
          ))}
        </ul>
      )}
      {starting && <StartDialog definition={starting} onClose={() => setStarting(null)} />}
    </Page>
  );
}

function StartDialog({ definition, onClose }: { definition: Definition; onClose: () => void }) {
  const me = useSession((s) => s.user)!.username;
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => { dialog.current?.showModal(); }, []);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setBusy(true); setMessage(null);
    try {
      const people = Object.fromEntries(definition.tasks.map((task, i) => [task, String(form.get(`task${i}`) ?? '').split(/[\s,]+/).filter(Boolean)]));
      navigate(`/runs/${await startRun(definition.id, people)}`);
    } catch (error) { setMessage((error as Error).message); setBusy(false); }
  };
  return (
    <dialog ref={dialog} aria-label={`Start ${definition.name}`} onClose={onClose} className="m-auto max-h-[90vh] w-[min(28rem,92vw)] rounded-xl border border-line bg-surface p-5 text-ink backdrop:bg-black/40">
      <form onSubmit={(e) => void submit(e)} className="space-y-4">
        <div className="flex items-center"><h2 className="text-lg font-semibold">Start “{definition.name}”</h2><button type="button" className="btn ml-auto p-1.5" aria-label="Close" onClick={onClose}><X size={17} /></button></div>
        <p className="text-muted">Who does each task? Give usernames, separated by commas. They get an email when it is their turn. You can answer every task yourself too.</p>
        {definition.tasks.map((task, i) => <Labelled key={task} label={task}><input className="field" name={`task${i}`} defaultValue={me} autoCapitalize="none" /></Labelled>)}
        {message && <p role="alert" className="font-medium">{message}</p>}
        <button type="submit" className="btn btn-ink" disabled={busy}><Play size={15} />Start</button>
      </form>
    </dialog>
  );
}
