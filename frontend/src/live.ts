import { useCallback, useEffect, useRef, useState } from 'react';
import { forgetLists } from './api';

const listeners = new Set<() => void>();
// Comes before the same event of those who then ask again.
document.addEventListener('visibilitychange', forgetLists);
let soon: ReturnType<typeof setTimeout> | undefined;
/** One event in a workflow sends several messages; look once for all of them. */
const tell = () => { clearTimeout(soon); soon = setTimeout(() => { forgetLists(); listeners.forEach((l) => l()); }, 250); };

/** Keeps a connection open on which Orka says that something changed. Returns how to close it. */
export function listen(): () => void {
  let socket: WebSocket | undefined;
  let wait = 1000;
  let closed = false;
  const open = () => {
    socket = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws/notifications`);
    socket.onopen = () => { wait = 1000; tell(); };
    socket.onmessage = tell;
    socket.onclose = () => { if (!closed) { timer = setTimeout(open, wait); wait = Math.min(wait * 2, 30_000); } };
  };
  let timer = setTimeout(open, 0);
  return () => { closed = true; clearTimeout(timer); socket?.close(); };
}

/** Loads something and keeps it fresh: when Orka says so, when the page is looked at again, and every so often. */
export function useLive<T>(load: () => Promise<T>, key = '', every = 15_000): { data: T | undefined; problem: string | null; reload: () => void } {
  const [state, setState] = useState<{ key: string; data?: T; problem: string | null }>({ key, problem: null });
  const loader = useRef(load);
  loader.current = load;
  const turn = useRef(0);
  const reload = useCallback(() => {
    const mine = ++turn.current;
    loader.current().then(
      (data) => { if (mine === turn.current) setState({ key, data, problem: null }); },
      (e: Error) => { if (mine === turn.current) setState((s) => ({ key, data: s.key === key ? s.data : undefined, problem: e.message })); },
    );
  }, [key]);
  useEffect(() => {
    reload();
    const look = () => { if (!document.hidden) reload(); };
    const timer = setInterval(look, every);
    listeners.add(look);
    document.addEventListener('visibilitychange', look);
    return () => { turn.current++; clearInterval(timer); listeners.delete(look); document.removeEventListener('visibilitychange', look); };
  }, [reload, every]);
  return { data: state.key === key ? state.data : undefined, problem: state.problem, reload };
}
