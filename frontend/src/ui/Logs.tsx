import { Download, WrapText } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { attempts, type Attempt } from '../api';
import { useLive } from '../live';
import { Empty, Loading, duration, moment } from './page';
import { Square, type StatusKey } from './status';

const statusOf = (a: Attempt): StatusKey => (a.running ? 'running' : a.error || a.exitCode !== 0 ? 'failed' : 'completed');
const textOf = (a: Attempt): string => [a.stdout, a.stderr && `${a.stdout ? '\n--- errors ---\n' : ''}${a.stderr}`].filter(Boolean).join('');

/** What the scripts of a task printed, one tab for each try. Grows while the script runs. */
export function Logs({ task, name }: { task: string; name: string }) {
  const { data, problem } = useLive(() => attempts(task), task, 2500);
  const [chosen, setChosen] = useState<number | null>(null);
  const [wrap, setWrap] = useState(true);
  const box = useRef<HTMLPreElement>(null);
  const shown = data?.find((_, i) => i === chosen) ?? data?.at(-1);
  const text = shown ? textOf(shown) : '';
  // Follows a running script, unless someone has scrolled up to read.
  useEffect(() => { const b = box.current; if (b && shown?.running && b.scrollHeight - b.scrollTop - b.clientHeight < 200) b.scrollTop = b.scrollHeight; }, [text, shown?.running]);
  if (!data) return <div className="p-4"><Loading problem={problem} /></div>;
  if (!shown) return <div className="p-4"><Empty>No script has run in this task. Steps that ask a person have no log.</Empty></div>;
  const save = () => {
    const link = document.createElement('a');
    link.href = URL.createObjectURL(new Blob([text], { type: 'text/plain' }));
    link.download = `${name}-${shown.state}-${shown.number}.log`.replace(/[^\w.-]+/g, '_');
    link.click();
    URL.revokeObjectURL(link.href);
  };
  return (
    <div className="flex min-h-0 flex-1 flex-col p-4">
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <div role="radiogroup" aria-label="Try" className="flex flex-wrap gap-1">
          {data.map((a, i) => <button key={i} type="button" role="radio" aria-checked={a === shown} className={`btn btn-line py-1! ${a === shown ? 'border-accent!' : ''}`} onClick={() => setChosen(i)}><Square status={statusOf(a)} size={14} />{a.state} {a.number}</button>)}
        </div>
        <button type="button" className="btn ml-auto p-1.5" aria-label="Wrap lines" aria-pressed={wrap} title="Wrap lines" onClick={() => setWrap(!wrap)}><WrapText size={16} /></button>
        <button type="button" className="btn p-1.5" aria-label="Save log" title="Save log" onClick={save}><Download size={16} /></button>
      </div>
      <p className="mb-2 text-muted">{shown.running ? `Running since ${moment(shown.startedAt)}` : `Ran ${moment(shown.startedAt)} for ${duration(shown.startedAt, shown.completedAt)}, exit code ${shown.exitCode}`}</p>
      {shown.error && <p role="alert" className="mb-3 font-medium" style={{ color: 'var(--failed)' }}>{shown.error.charAt(0).toUpperCase() + shown.error.slice(1)}</p>}
      <pre ref={box} tabIndex={0} aria-label="Log" className={`max-h-[60vh] min-h-24 flex-1 overflow-auto rounded-md bg-[#0d1520] p-3 font-mono text-[13px] leading-relaxed text-[#dbe5ee] ${wrap ? 'break-words whitespace-pre-wrap' : ''}`}>{text || (shown.running ? 'Nothing printed yet.' : 'The script printed nothing.')}</pre>
    </div>
  );
}
