import { create } from 'zustand';
import { connect, connectProblem, defaultCheck, needsJoin, nodeType, remove } from './model/graph';
import { propertiesOf } from './model/schema';
import { emptyDoc, type Doc, type Json, type WireKind } from './model/types';
import { approvalExample } from './examples';

const DRAFT = 'orka.draft.v1';
const THEME = 'orka.theme';

/** The question asked after drawing a wire: what does it check, and does it combine with the one already there? */
export interface WireMenu { from: string; to: string; x: number; y: number; step: 'kind' | 'join'; kind: WireKind | null }

interface Store {
  doc: Doc;
  past: Doc[]; future: Doc[];
  selection: string[];
  /** The kind every new wire gets, or 'ask'. */
  wireMode: WireKind | 'ask';
  menu: WireMenu | null;
  notice: string | null;
  theme: 'light' | 'dark';
  /** Changes with the same key in quick succession are one undo step. */
  edit(change: (doc: Doc) => Doc, key?: string): void;
  dragStart(): void;
  drag(change: (doc: Doc) => Doc): void;
  dragStop(): void;
  undo(): void; redo(): void;
  load(doc: Doc): void;
  select(ids: string[]): void;
  removeSelected(ids?: string[]): void;
  setWireMode(mode: WireKind | 'ask'): void;
  drawWire(from: string, to: string, x: number, y: number): void;
  chooseKind(kind: WireKind): void;
  chooseJoin(join: 'and' | 'or'): void;
  closeMenu(): void;
  notify(text: string | null): void;
  toggleTheme(): void;
}

let lastEdit = { key: '', at: 0 };
let dragFrom: Doc | null = null;

export const useStore = create<Store>()((set, get) => {
  const change = (doc: Doc, key = '') => {
    const { doc: before, past } = get();
    if (doc === before) return;
    const now = Date.now();
    const sameStep = key !== '' && key === lastEdit.key && now - lastEdit.at < 1000;
    lastEdit = { key, at: now };
    set({ doc, past: sameStep ? past : [...past.slice(-199), before], future: [] });
  };

  const finishWire = (menu: WireMenu, join?: 'and' | 'or') => {
    const { doc } = get();
    const check = menu.kind ? suggest(doc, menu.from, menu.kind) : null;
    const result = connect(doc, menu.from, menu.to, check, join);
    change(result.doc);
    set({ menu: null, selection: [result.wire] });
  };
  /** Asks only what it needs to, then connects. */
  const advance = (menu: WireMenu) => {
    const { doc } = get();
    if (menu.step === 'kind' && menu.kind === null && nodeType(doc, menu.from) !== 'gate') { set({ menu }); return; }
    if (needsJoin(doc, menu.from, menu.to)) { set({ menu: { ...menu, step: 'join' } }); return; }
    finishWire(menu);
  };

  return {
    doc: readDraft(), past: [], future: [], selection: [], wireMode: 'ask', menu: null, notice: null,
    theme: localStorage.getItem(THEME) === 'dark' ? 'dark' : 'light',

    edit: (fn, key) => change(fn(get().doc), key),
    dragStart: () => { dragFrom = get().doc; },
    drag: (fn) => set({ doc: fn(get().doc) }),
    dragStop: () => {
      const { doc, past } = get();
      if (dragFrom && dragFrom !== doc) set({ past: [...past.slice(-199), dragFrom], future: [] });
      dragFrom = null;
      lastEdit = { key: '', at: 0 };
    },
    undo: () => {
      const { doc, past, future } = get();
      if (past.length === 0) return;
      lastEdit = { key: '', at: 0 };
      set({ doc: past[past.length - 1], past: past.slice(0, -1), future: [doc, ...future], menu: null });
    },
    redo: () => {
      const { doc, past, future } = get();
      if (future.length === 0) return;
      lastEdit = { key: '', at: 0 };
      set({ doc: future[0], past: [...past, doc], future: future.slice(1), menu: null });
    },
    load: (doc) => { change(doc); set({ selection: [], menu: null }); },
    select: (selection) => set({ selection }),
    removeSelected: (ids) => {
      change(remove(get().doc, ids ?? get().selection));
      set({ selection: [] });
    },
    setWireMode: (wireMode) => set({ wireMode }),
    drawWire: (from, to, x, y) => {
      const { doc, wireMode } = get();
      const problem = connectProblem(doc, from, to);
      if (problem) { set({ notice: problem }); return; }
      const source = nodeType(doc, from);
      const kind: WireKind | null = source === 'variable' ? 'variable' : source === 'gate' || wireMode === 'ask' || wireMode === 'variable' ? null : wireMode;
      advance({ from, to, x, y, step: 'kind', kind });
    },
    chooseKind: (kind) => { const { menu } = get(); if (menu) advance({ ...menu, kind }); },
    chooseJoin: (join) => { const { menu } = get(); if (menu) finishWire(menu, join); },
    closeMenu: () => set({ menu: null }),
    notify: (notice) => set({ notice }),
    toggleTheme: () => {
      const theme = get().theme === 'dark' ? 'light' : 'dark';
      localStorage.setItem(THEME, theme);
      set({ theme });
    },
  };
});

/** Fills in the first field of the source and a fitting value, so most wires need no typing. */
export function suggest(doc: Doc, from: string, kind: WireKind) {
  const check = defaultCheck(doc, from, kind);
  if (kind !== 'input' && kind !== 'output') return check;
  const state = doc.states.find((s) => s.id === from);
  const field = propertiesOf((kind === 'input' ? state?.inputSchema : state?.outputSchema) ?? '')[0];
  return field ? { ...check, path: `$.${field.name}`, value: firstValue(field.type, field.choices) } : { ...check, value: '' };
}
export function firstValue(type?: string, choices?: Json[]): Json {
  if (choices?.length) return choices[0];
  return type === 'boolean' ? true : type === 'number' || type === 'integer' ? 0 : '';
}

function readDraft(): Doc {
  try {
    const saved = JSON.parse(localStorage.getItem(DRAFT) ?? 'null') as Doc | null;
    if (saved) return { ...emptyDoc(), ...saved };
  } catch { /* an unreadable draft is replaced by the example */ }
  return approvalExample();
}
let timer: ReturnType<typeof setTimeout>;
useStore.subscribe((state, before) => {
  if (state.doc === before.doc) return;
  clearTimeout(timer);
  timer = setTimeout(() => localStorage.setItem(DRAFT, JSON.stringify(useStore.getState().doc)), 300);
});
