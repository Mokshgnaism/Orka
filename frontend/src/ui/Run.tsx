import { Play } from 'lucide-react';
import { useState } from 'react';
import { publish, startRun } from '../api';
import type { Problem } from '../model/validate';
import { navigate } from '../router';
import { useSession } from '../session';
import { useStore } from '../store';

/** Publish, and publish with a run to try it: every task is given to whoever tries it. */
export function RunButtons({ problems }: { problems: Problem[] }) {
  const [busy, setBusy] = useState(false);
  const blocked = problems.some((p) => p.level === 'error');
  const go = async (what: 'publish' | 'try') => {
    const { doc, notify } = useStore.getState();
    setBusy(true);
    try {
      const definition = await publish(doc);
      // Publishing again makes the next version.
      useStore.setState((s) => ({ doc: { ...s.doc, version: doc.version + 1 } }));
      if (what === 'try') {
        const me = useSession.getState().user!.username;
        navigate(`/runs/${await startRun(definition, Object.fromEntries(doc.tasks.map((t) => [t.name, [me]])))}`);
        return;
      }
      notify(`Published “${doc.name}”, version ${doc.version}`);
    } catch (e) { notify((e as Error).message); }
    setBusy(false);
  };
  const title = blocked ? 'Fix the problems first' : undefined;
  return (
    <>
      <button type="button" className="btn btn-line" disabled={blocked || busy} title={title} onClick={() => void go('publish')}>Publish</button>
      <button type="button" className="btn btn-ink" disabled={blocked || busy} title={title ?? 'Publishes it and starts a run you can answer yourself'} onClick={() => void go('try')}><Play size={15} />Try it</button>
    </>
  );
}
