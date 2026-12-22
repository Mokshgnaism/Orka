import { X } from 'lucide-react';
import { useState, type FormEvent, type ReactNode } from 'react';
import { createToken, deleteSecret, deleteToken, saveSecret, saveSettings, secrets, tokens } from '../api';
import { useLive } from '../live';
import { navigate } from '../router';
import { useSession } from '../session';
import { useStore } from '../store';
import { Labelled } from '../ui/inputs';
import { Choices, Page, Time } from '../ui/page';

const Setting = ({ title, children }: { title: string; children: ReactNode }) => <section className="space-y-3 px-5 py-4"><h2 className="font-semibold">{title}</h2>{children}</section>;

export function Settings() {
  const { user, set, signOut } = useSession();
  const { theme, toggleTheme } = useStore();
  const [message, setMessage] = useState<string | null>(null);
  const fail = (e: Error) => setMessage(e.message);
  const me = user!;
  return (
    <Page title="Settings" narrow>
      {message && <p role="alert" className="mb-4 font-medium">{message}</p>}
      <div className="list">
        <Setting title="Account">
          <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-1"><dt className="text-muted">Username</dt><dd>{me.username}</dd><dt className="text-muted">Email</dt><dd className="min-w-0 break-words">{me.email}</dd></dl>
          <button type="button" className="btn btn-line" onClick={() => void signOut().then(() => navigate('/'), fail)}>Sign out</button>
        </Setting>
        <Setting title="Email">
          <label className="flex items-start gap-3"><input type="checkbox" className="mt-1 size-4 accent-(--ink)" checked={me.taskEmails} onChange={(e) => { setMessage(null); void saveSettings({ taskEmails: e.target.checked }).then(set, fail); }} />
            <span>Email me when a task is given to me, and when a workflow I started stops before its end<span className="block text-muted">Sign-in codes are always sent.</span></span></label>
        </Setting>
        <Setting title="Secrets for scripts"><Secrets /></Setting>
        <Setting title="Tokens for programs"><Tokens /></Setting>
        <Setting title="Colours"><div className="w-fit"><Choices label="Colours" value={theme} options={[['light', 'Light'], ['dark', 'Dark']]} onChange={(v) => { if (v !== theme) toggleTheme(); }} /></div></Setting>
      </div>
    </Page>
  );
}

/** Asks once more before it deletes. */
function Delete({ name, onDelete }: { name: string; onDelete: () => void }) {
  const [asking, setAsking] = useState(false);
  return asking
    ? <button type="button" autoFocus className="btn py-1! text-[13px]" style={{ color: 'var(--failed)' }} onBlur={() => setAsking(false)} onClick={onDelete}>Delete it</button>
    : <button type="button" className="btn p-1.5" aria-label={`Delete ${name}`} title="Delete" onClick={() => setAsking(true)}><X size={14} /></button>;
}

function Tokens() {
  const { data, problem, reload } = useLive(tokens);
  const [message, setMessage] = useState<string | null>(null);
  const [made, setMade] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const create = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = e.currentTarget, values = new FormData(form);
    void createToken(String(values.get('name')), Number(values.get('days'))).then((token) => { form.reset(); setMessage(null); setCopied(false); setMade(token); reload(); }, (error: Error) => setMessage(error.message));
  };
  return (
    <>
      <p className="text-muted">With a token, a program can do in your name what you can do with workflows, runs and tasks. It sends the token in the header <code className="font-mono text-[13px]">Authorization: Bearer</code>. Keep it like a password.</p>
      {made && (
        <div role="status" className="space-y-2 rounded-md border border-line p-3">
          <p className="font-medium">Copy the token now. It is not shown again.</p>
          <div className="flex gap-2"><input className="field font-mono text-[13px]" readOnly aria-label="New token" value={made} onFocus={(e) => e.target.select()} />
            <button type="button" className="btn btn-line" onClick={() => void navigator.clipboard.writeText(made).then(() => setCopied(true), () => setMessage('The browser does not allow copying. Select the token and copy it yourself.'))}>{copied ? 'Copied' : 'Copy'}</button>
            <button type="button" className="btn" onClick={() => setMade(null)}>Done</button></div>
        </div>
      )}
      {!data ? problem && <p role="alert">{problem}</p> : data.length > 0 && (
        <ul aria-label="Your tokens" className="divide-y divide-line rounded-md border border-line">{data.map((t) => (
          <li key={t.id} className="flex items-center gap-2 px-3 py-1.5"><span className="min-w-0 flex-1"><span className="block break-words">{t.name}</span>
            <span className="block text-muted">{t.lastUsedAt ? <>used <Time at={t.lastUsedAt} /></> : 'never used'}, {new Date(t.expiresAt) < new Date() ? 'expired' : 'ends'} <Time at={t.expiresAt} /></span></span>
            <Delete name={t.name} onDelete={() => void deleteToken(t.id).then(reload)} /></li>
        ))}</ul>
      )}
      <form onSubmit={create} className="flex flex-wrap items-end gap-2">
        <div className="min-w-40 flex-1"><Labelled label="What it is for"><input className="field" name="name" required maxLength={60} placeholder="Nightly build" /></Labelled></div>
        <Labelled label="Lasts"><select className="field" name="days" defaultValue="90"><option value="30">30 days</option><option value="90">90 days</option><option value="365">A year</option></select></Labelled>
        <button type="submit" className="btn btn-line">Create token</button>
      </form>
      {message && <p role="alert" className="font-medium">{message}</p>}
    </>
  );
}

function Secrets() {
  const { data, problem, reload } = useLive(secrets);
  const [message, setMessage] = useState<string | null>(null);
  const save = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = e.currentTarget, text = (name: string) => String(new FormData(form).get(name) ?? '');
    void saveSecret(text('name').trim(), text('value')).then(() => { form.reset(); setMessage(null); reload(); }, (error: Error) => setMessage(error.message));
  };
  return (
    <>
      <p className="text-muted">Passwords and keys that scripts of your workflows need. They are stored encrypted, are never shown again, and are blanked out in logs. Choose in the builder which script gets which.</p>
      {!data ? problem && <p role="alert">{problem}</p> : data.length > 0 && (
        <ul aria-label="Your secrets" className="divide-y divide-line rounded-md border border-line">{data.map((s) => (
          <li key={s.name} className="flex items-center gap-2 px-3 py-1.5"><span className="min-w-0 flex-1 truncate font-mono text-[13px]">{s.name}</span><span className="text-muted">set <Time at={s.updatedAt} /></span>
            <Delete name={s.name} onDelete={() => void deleteSecret(s.name).then(reload)} /></li>
        ))}</ul>
      )}
      <form onSubmit={save} className="flex flex-wrap items-end gap-2" autoComplete="off">
        <div className="min-w-32 flex-1"><Labelled label="Name"><input className="field font-mono" name="name" required maxLength={64} pattern="[A-Za-z_][A-Za-z0-9_]*" title="Letters, digits and underscores" placeholder="API_KEY" autoCapitalize="none" /></Labelled></div>
        <div className="min-w-40 flex-[2]"><Labelled label="Value"><input className="field" name="value" type="password" required maxLength={10000} autoComplete="new-password" /></Labelled></div>
        <button type="submit" className="btn btn-line">Save secret</button>
      </form>
      <p className="text-xs text-muted">Saving a name that exists replaces its value.</p>
      {message && <p role="alert" className="font-medium">{message}</p>}
    </>
  );
}
