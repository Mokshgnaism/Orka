import { useState, type ReactNode } from 'react';
import { saveSettings } from '../api';
import { navigate } from '../router';
import { useSession } from '../session';
import { useStore } from '../store';
import { Choices, Page } from '../ui/page';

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
        <Setting title="Colours"><div className="w-fit"><Choices label="Colours" value={theme} options={[['light', 'Light'], ['dark', 'Dark']]} onChange={(v) => { if (v !== theme) toggleTheme(); }} /></div></Setting>
      </div>
    </Page>
  );
}
