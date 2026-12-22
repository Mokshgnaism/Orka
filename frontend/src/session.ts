import { create } from 'zustand';
import * as api from './api';
import { useStore } from './store';

export interface Session { username: string; email: string; taskEmails: boolean }

interface Store {
  /** undefined while it is not known yet, null when nobody is signed in. */
  user: Session | null | undefined;
  /** Orka could not be asked who is signed in. */
  problem: string | null;
  load(): Promise<void>;
  set(user: Session): void;
  signOut(): Promise<void>;
}
export const useSession = create<Store>()((set) => ({
  user: undefined, problem: null,
  load: async () => {
    try { set({ user: await api.session(), problem: null }); } catch (e) { set({ problem: (e as Error).message }); }
  },
  set: (user) => set({ user }),
  signOut: async () => { await api.signOut(); useStore.getState().forget(); set({ user: null }); },
}));
api.onSignedOut(() => useSession.setState({ user: null }));
