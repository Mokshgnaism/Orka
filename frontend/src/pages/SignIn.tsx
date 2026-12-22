import { useEffect, useRef, useState, type FormEvent } from 'react';
import { createAccount, sendCode, session, verifyCode } from '../api';
import { useSession } from '../session';
import { Labelled } from '../ui/inputs';
import { CircleCheck, KeyRound, Mail } from 'lucide-react';

type Step = 'email' | 'code' | 'username';
/** Set by start.ps1 when mail stays on this computer. */
const MAILBOX = import.meta.env.VITE_LOCAL_MAILBOX as string | undefined;

export function SignIn() {
  const [step, setStep] = useState<Step>('email');
  const [email, setEmail] = useState('');
  const [ticket, setTicket] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [wait, setWait] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  useEffect(() => { document.title = 'Sign in - Orka'; }, []);
  useEffect(() => { form.current?.querySelector('input')?.focus(); }, [step]);
  useEffect(() => {
    if (wait <= 0) return;
    const timer = setTimeout(() => setWait(wait - 1), 1000);
    return () => clearTimeout(timer);
  }, [wait]);

  const attempt = async (what: () => Promise<void>) => {
    setBusy(true); setMessage(null);
    try { await what(); } catch (e) { setMessage((e as Error).message); }
    setBusy(false);
  };
  const enter = async () => { const user = await session(); if (user) useSession.getState().set(user); };
  const ask = () => attempt(async () => { await sendCode(email.trim()); setStep('code'); setWait(60); });
  const check = (code: string) => attempt(async () => {
    const result = await verifyCode(email.trim(), code);
    if (result.ticket) { setTicket(result.ticket); setStep('username'); } else await enter();
  });
  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const text = (name: string) => String(new FormData(e.currentTarget).get(name) ?? '').trim();
    if (step === 'email') void ask();
    else if (step === 'code') void check(text('code'));
    else { const username = text('username'); void attempt(async () => { await createAccount(ticket, username); await enter(); }); }
  };

  return (
    <div className="grid h-full overflow-y-auto lg:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)]">
      <main className="flex flex-col justify-center bg-surface px-6 py-10 sm:px-14">
        <div className="mx-auto w-full max-w-88">
          <p className="mb-10 flex items-center gap-2.5 text-2xl font-bold" style={{ fontStretch: '80%' }}>
            <svg width="26" height="26" viewBox="0 0 20 20" aria-hidden><circle cx="10" cy="10" r="10" fill="var(--accent)" /><circle cx="10" cy="10" r="3.6" fill="var(--surface)" /></svg>Orka
          </p>
          <form ref={form} key={step} onSubmit={submit} className="space-y-4">
            <h1 className="text-2xl font-semibold" style={{ fontStretch: '90%' }}>{{ email: 'Sign in', code: 'Enter your code', username: 'Choose a username' }[step]}</h1>
            {step === 'email' && (
              <>
                <p className="text-muted">We email you a code. There is no password. If you are new, this also creates your account.</p>
                <Labelled label="Email"><input className="field py-2.5!" name="email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} /></Labelled>
              </>
            )}
            {step === 'code' && (
              <>
                <p className="text-muted">We sent 6 digits to <span className="font-medium break-words text-ink">{email.trim()}</span>. They work for 10 minutes.</p>
                {MAILBOX && <p className="rounded-md border border-line p-2.5">Orka keeps its mail on this computer for now. <a className="font-medium underline" href={MAILBOX} target="_blank" rel="noreferrer">Open the mailbox</a> to see the code.</p>}
                <Labelled label="Code"><input className="field py-2.5! text-lg tracking-[.3em]" name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} title="6 digits" required
                  onChange={(e) => { if (/^\d{6}$/.test(e.target.value)) void check(e.target.value); }} /></Labelled>
              </>
            )}
            {step === 'username' && (
              <>
                <p className="text-muted">People use it to give you tasks and access. It cannot be changed later.</p>
                <Labelled label="Username"><input className="field py-2.5!" name="username" autoComplete="username" minLength={3} maxLength={30} required /></Labelled>
              </>
            )}
            {message && <p role="alert" className="font-medium">{message}</p>}
            <button type="submit" className="btn btn-ink w-full py-2.5!" disabled={busy}>{{ email: 'Email me a code', code: 'Sign in', username: 'Create account' }[step]}</button>
            {step === 'code' && (
              <div className="flex justify-between">
                <button type="button" className="btn px-0!" onClick={() => { setStep('email'); setMessage(null); }}>Use another email</button>
                <button type="button" className="btn px-0!" disabled={busy || wait > 0} onClick={() => void ask()}>{wait > 0 ? `New code in ${wait} s` : 'Send a new code'}</button>
              </div>
            )}
          </form>
        </div>
      </main>
      <Drawing step={step} />
    </div>
  );
}

const State = ({ x, y, kind, name, note, live, icon: Icon }: { x: number; y: number; kind: string; name: string; note: string; live?: boolean; icon: typeof Mail }) => (
  <div className="absolute" style={{ left: x, top: y, width: 184, height: 58 }}><div className="state" data-kind={kind} data-live={live}><Icon size={18} className="shrink-0" /><div className="min-w-0"><div className="state-name">{name}</div><div className="state-note">{note}</div></div></div></div>
);

/** Signing in is a small workflow itself, so it is drawn as one, with the step you are at filled in. */
function Drawing({ step }: { step: Step }) {
  return (
    <div aria-hidden className="hidden place-items-center overflow-hidden lg:grid" style={{ background: 'radial-gradient(var(--line) 1.4px, transparent 1.6px) 0 0 / 22px 22px, var(--paper)' }}>
      <div className="relative h-[430px] w-[480px]">
        <div className="absolute" style={{ left: 0, top: 20, width: 228, height: 126 }}><div className="task"><div className="task-head">You</div></div></div>
        <div className="absolute" style={{ left: 252, top: 160, width: 228, height: 126 }}><div className="task"><div className="task-head">Your inbox</div></div></div>
        <div className="absolute" style={{ left: 0, top: 300, width: 228, height: 126 }}><div className="task"><div className="task-head">Orka</div></div></div>
        <svg className="absolute inset-0" width="480" height="430" fill="none" strokeWidth="3" strokeLinecap="round">
          <path d="M206 97 C 260 97, 224 237, 270 237" stroke="var(--wire-input)" />
          <path d="M366 266 C 366 330, 330 377, 212 377" stroke="var(--wire-in)" />
        </svg>
        <State x={22} y={68} kind="person" name="Your email" note="Ask a person" live={step === 'email'} icon={Mail} />
        <State x={274} y={208} kind="person" name="The code" note="6 digits, works once" live={step === 'code'} icon={KeyRound} />
        <State x={22} y={348} kind="done" name="Signed in" note="Done" live={step === 'username'} icon={CircleCheck} />
      </div>
    </div>
  );
}
