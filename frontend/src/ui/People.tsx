import { useEffect, useId, useState } from 'react';
import { findUsers } from '../api';

/** Usernames that begin with the text, once typing pauses. */
function useSuggestions(text: string): string[] {
  const [found, setFound] = useState<string[]>([]);
  useEffect(() => {
    if (!text) { setFound([]); return; }
    let current = true;
    const timer = setTimeout(() => void findUsers(text).then((names) => { if (current) setFound(names); }, () => {}), 200);
    return () => { current = false; clearTimeout(timer); };
  }, [text]);
  return found;
}

export function PersonInput({ value, onChange }: { value: string; onChange: (username: string) => void }) {
  const list = useId();
  const [touched, setTouched] = useState(false);
  const names = useSuggestions(touched ? value : '');
  return <><input className="field" aria-label="Username" placeholder="Username" autoCapitalize="none" list={list} value={value} onChange={(e) => { setTouched(true); onChange(e.target.value.trim()); }} /><datalist id={list}>{names.map((n) => <option key={n} value={n} />)}</datalist></>;
}

export const splitNames = (text: string): string[] => [...new Set(text.split(/[\s,]+/).filter(Boolean))];

/** Several usernames in one field. The one being typed is completed from a list. */
export function PeopleInput({ label, value, onChange }: { label: string; value: string; onChange: (text: string) => void }) {
  const [touched, setTouched] = useState(false);
  const typed = touched ? /[^\s,]*$/.exec(value)![0] : '';
  const chosen = new Set(splitNames(value));
  const names = useSuggestions(typed).filter((n) => !chosen.has(n) || n !== typed);
  return (
    <div>
      <label className="block"><span className="mb-1 block font-medium">{label}</span><input className="field" autoCapitalize="none" autoComplete="off" value={value} onChange={(e) => { setTouched(true); onChange(e.target.value); }} /></label>
      {names.length > 0 && <ul aria-label={`Suggestions for ${label}`} className="mt-1.5 flex flex-wrap gap-1">{names.map((n) => <li key={n}><button type="button" className="btn btn-line px-2! py-0.5! text-[13px]" onClick={() => { onChange(`${value.slice(0, value.length - typed.length)}${n}, `); }}>{n}</button></li>)}</ul>}
    </div>
  );
}
