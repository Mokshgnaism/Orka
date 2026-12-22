import { CalendarClock, Play, SquarePen, X } from 'lucide-react';
import { useState } from 'react';
import { definitions, deleteDraft, draft, drafts, isOver, runs as loadRuns, type Definition, type DraftItem } from '../api';
import { useLive } from '../live';
import { emptyDoc } from '../model/types';
import { groupVersions, runsOf } from '../model/workflows';
import { Link, navigate, useParam } from '../router';
import { useStore } from '../store';
import { RunBars } from '../ui/Grid';
import { Choices, Empty, Loading, Page, Time, moment } from '../ui/page';
import { Badge, runStatus, runWord } from '../ui/status';
import { PauseSwitch, ScheduleDialog, StartDialog, openInBuilder, scheduleText } from '../ui/WorkflowActions';

/** What you are still drawing. Nobody else sees these. */
function Drafts() {
  const { data, reload } = useLive(drafts);
  const [asking, setAsking] = useState<string | null>(null);
  if (!data?.length) return null;
  const open = (d: DraftItem) => void draft(d.id).then((doc) => { useStore.getState().load(doc, d.id); navigate('/builder'); });
  return (
    <section aria-label="Your drafts" className="mb-5">
      <h2 className="mb-2 font-semibold">Your drafts</h2>
      <ul className="flex flex-wrap gap-2">
        {data.map((d) => (
          <li key={d.id} className="flex items-center rounded-lg border border-dashed border-line bg-surface pl-1">
            <button type="button" className="btn" onClick={() => open(d)}><SquarePen size={15} className="text-muted" /><span className="max-w-64 truncate">{d.name || 'Unnamed'}</span><span className="font-normal text-muted"><Time at={d.updatedAt} /></span></button>
            {asking === d.id
              ? <button type="button" autoFocus className="btn py-1! text-[13px]" style={{ color: 'var(--failed)' }} onBlur={() => setAsking(null)} onClick={() => void deleteDraft(d.id).then(reload)}>Delete it</button>
              : <button type="button" className="btn p-1.5" aria-label={`Delete draft ${d.name}`} title="Delete" onClick={() => setAsking(d.id)}><X size={14} /></button>}
          </li>
        ))}
      </ul>
    </section>
  );
}

/** Every workflow you can see, one row for all versions of it, with how its last runs went. */
export function Workflows() {
  const { data, problem, reload } = useLive(async () => { const [d, r] = await Promise.all([definitions(), loadRuns()]); return { definitions: d, runs: r }; });
  const [search, setSearch] = useParam('q');
  const [show, setShow] = useParam('show');
  const [open, setOpen] = useState<{ what: 'start' | 'schedule'; definition: Definition } | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const all = (data ? groupVersions(data.definitions) : []).map((workflow) => ({ workflow, d: workflow.latest, runs: runsOf(workflow, data!.runs) }));
  const passes = ({ d, runs }: (typeof all)[number]) => (show === 'active' ? !d.paused : show === 'paused' ? d.paused : show === 'running' ? runs.some((r) => !isOver(r.status)) : show === 'failed' ? runs[0]?.status === 'FAILED' : true) && d.archived === (show === 'archived');
  const list = all.filter(passes).filter(({ d }) => `${d.name} ${d.createdBy} ${d.description}`.toLowerCase().includes(search.toLowerCase()))
    .sort((a, b) => (b.runs[0]?.startedAt ?? b.d.createdAt).localeCompare(a.runs[0]?.startedAt ?? a.d.createdAt) || a.d.name.localeCompare(b.d.name));
  const fresh = () => { useStore.getState().load(emptyDoc()); navigate('/builder'); };
  return (
    <Page title="Workflows" actions={<button type="button" className="btn btn-ink" onClick={fresh}>New workflow</button>}>
      <div className="mb-4 flex flex-wrap gap-3">
        <Choices label="Which workflows" value={show} onChange={setShow} options={[['', 'All'], ['active', 'Active'], ['paused', 'Paused'], ['running', 'Running'], ['failed', 'Last run failed'], ['archived', 'Archived']]} />
        <input className="field w-60!" type="search" aria-label="Search workflows" placeholder="Search" value={search} onChange={(e) => setSearch(e.target.value)} />
      </div>
      {message && <p role="alert" className="mb-4 font-medium">{message}</p>}
      {show === '' && !search && <Drafts />}
      {!data ? <Loading problem={problem} /> : list.length === 0 ? <Empty>{search || show ? 'No workflow matches.' : 'No workflows yet. Draw one in the builder and publish it.'}</Empty> : (
        <div className="panel">
          <table className="table">
            <thead><tr><th><span className="sr-only">Active</span></th><th>Workflow</th><th>Schedule</th><th>Last run</th><th className="hidden md:table-cell">Next run</th><th className="hidden lg:table-cell">Recent runs</th><th><span className="sr-only">Actions</span></th></tr></thead>
            <tbody>
              {list.map(({ workflow, d, runs }) => (
                <tr key={workflow.key} aria-label={d.name} className="hover:bg-sunken">
                  <td className="w-0 pr-0!"><PauseSwitch definition={d} onChanged={(p) => { setMessage(p ?? null); reload(); }} /></td>
                  <td><Link to={`/workflows/${d.id}`} className="link font-semibold">{d.name}</Link><span className="block text-[13px] text-muted">{d.tasks.length} {d.tasks.length === 1 ? 'task' : 'tasks'}{d.version > 1 ? `, version ${d.version}` : ''}{d.createdBy ? `, by ${d.createdBy}` : ''}</span></td>
                  <td><button type="button" className="btn -mx-2.5 font-normal!" disabled={!d.manageable} onClick={() => setOpen({ what: 'schedule', definition: d })}><CalendarClock size={15} className="text-muted" />{scheduleText(d)}</button></td>
                  <td>{runs[0] ? <Link to={`/runs/${runs[0].id}`} className="inline-flex flex-wrap items-center gap-x-2 gap-y-1"><Badge status={runStatus(runs[0])}>{runWord(runs[0])}</Badge><span className="text-muted"><Time at={runs[0].startedAt} /></span></Link> : <span className="text-muted">Never</span>}</td>
                  <td className="hidden whitespace-nowrap md:table-cell">{d.nextRunAt ? moment(d.nextRunAt) : <span className="text-muted">{d.paused ? 'Paused' : ''}</span>}</td>
                  <td className="hidden lg:table-cell"><RunBars runs={runs.slice(0, 14).toReversed()} /></td>
                  <td className="w-0"><span className="flex justify-end gap-1">
                    <button type="button" className="btn p-2" aria-label={`Edit ${d.name}`} title="Open in the builder" disabled={!d.openable} onClick={() => void openInBuilder(d).catch((e: Error) => setMessage(e.message))}><SquarePen size={16} /></button>
                    <button type="button" className="btn p-2" aria-label={`Start ${d.name}`} title={d.paused ? 'It is paused' : 'Start'} disabled={d.paused || !d.startable} onClick={() => setOpen({ what: 'start', definition: d })}><Play size={16} /></button>
                  </span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {open?.what === 'start' && <StartDialog definition={open.definition} onClose={() => setOpen(null)} />}
      {open?.what === 'schedule' && <ScheduleDialog definition={open.definition} onClose={() => setOpen(null)} onChanged={reload} />}
    </Page>
  );
}
