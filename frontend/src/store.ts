import { create } from 'zustand';
import { connect, connectProblem, defaultCheck, needsJoin, nodeType, remove } from './model/graph';
import { copy, isEmpty, paste, type Piece } from './model/clipboard';
import { propertiesOf } from './model/schema';
import { emptyDoc, type Doc, type Json, type WireKind } from './model/types';
import { approvalExample } from './examples';
import { deleteDraft, saveDraft } from './api';

/** The draft being worked on is also kept in the browser, for when Orka cannot be reached. */
const DRAFT = 'orka.draft.v2';
const OLD_DRAFT = 'orka.draft.v1';
const THEME = 'orka.theme';
const CLIPBOARD = 'orka.clipboard';

/** The question asked after drawing a wire: what does it check, and does it combine with the one already there? */
export interface WireMenu { from: string; to: string; x: number; y: number; step: 'kind' | 'join'; kind: WireKind | null }

interface Store {
  doc: Doc;
  /** Where the document is saved. Opening something else begins another draft, and this one stays. */
  draft: string;
  saved: 'saved' | 'saving' | 'here';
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
  load(doc: Doc, draft?: string): void;
  /** Published: what is in the workflow needs no draft any more. */
  published(version: number): void;
  /** Nothing of this person stays behind in the browser. */
  forget(): void;
  select(ids: string[]): void;
  removeSelected(ids?: string[]): void;
  /** Kept in the browser, so that it can be pasted into another workflow. False when nothing that can be copied is selected. */
  copy(): boolean;
  paste(piece?: Piece): void;
  duplicate(): void;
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
    ...readDraft(), saved: 'saved', past: [], future: [], selection: [], wireMode: 'ask', menu: null, notice: null,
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
    load: (doc, draft) => {
      flush();
      lastEdit = { key: '', at: 0 };
      set({ doc, draft: draft ?? crypto.randomUUID(), past: [], future: [], selection: [], menu: null, saved: 'saved' });
      keepHere();
    },
    published: (version) => {
      clearTimeout(timer);
      unsaved = null;
      const { draft, doc } = get();
      sending = sending.then(() => deleteDraft(draft)).catch(() => {});
      set({ doc: { ...doc, version: version + 1 }, draft: crypto.randomUUID(), saved: 'saved' });
      clearTimeout(timer);
      unsaved = null;
      keepHere();
    },
    forget: () => {
      clearTimeout(timer);
      unsaved = null;
      localStorage.removeItem(DRAFT);
      localStorage.removeItem(CLIPBOARD);
      set({ doc: approvalExample(), draft: crypto.randomUUID(), past: [], future: [], selection: [], saved: 'saved' });
      clearTimeout(timer);
      unsaved = null;
    },
    select: (selection) => set({ selection }),
    removeSelected: (ids) => {
      change(remove(get().doc, ids ?? get().selection));
      set({ selection: [] });
    },
    copy: () => {
      const piece = copy(get().doc, get().selection);
      if (isEmpty(piece)) return false;
      localStorage.setItem(CLIPBOARD, JSON.stringify(piece));
      return true;
    },
    paste: (piece) => {
      const from = piece ?? (JSON.parse(localStorage.getItem(CLIPBOARD) ?? 'null') as Piece | null);
      if (!from || isEmpty(from)) return;
      const { doc, ids } = paste(get().doc, from);
      change(doc);
      set({ selection: ids });
    },
    duplicate: () => get().paste(copy(get().doc, get().selection)),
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

function readDraft(): { doc: Doc; draft: string } {
  try {
    const saved = JSON.parse(localStorage.getItem(DRAFT) ?? 'null') as { doc: Doc; draft: string } | null;
    if (saved) return { doc: { ...emptyDoc(), ...saved.doc }, draft: saved.draft };
    const old = JSON.parse(localStorage.getItem(OLD_DRAFT) ?? 'null') as Doc | null;
    if (old) return { doc: { ...emptyDoc(), ...old }, draft: crypto.randomUUID() };
  } catch { /* an unreadable draft is replaced by the example */ }
  return { doc: approvalExample(), draft: crypto.randomUUID() };
}

// ---- saving ----
let timer: ReturnType<typeof setTimeout>;
let unsaved: { draft: string; doc: Doc } | null = null;
let sending: Promise<unknown> = Promise.resolve();
function keepHere(): void {
  const { doc, draft } = useStore.getState();
  try { localStorage.setItem(DRAFT, JSON.stringify({ doc, draft })); } catch { /* full or not allowed; Orka has it */ }
}
/** Sends what is not saved yet. */
function flush(): void {
  clearTimeout(timer);
  if (!unsaved) return;
  const { draft, doc } = unsaved;
  unsaved = null;
  useStore.setState({ saved: 'saving' });
  const still = () => useStore.getState().draft === draft && !unsaved;
  // One after the other: an older version must not arrive last.
  sending = sending.then(() => saveDraft(draft, doc)).then(() => { if (still()) useStore.setState({ saved: 'saved' }); }, () => { if (still()) useStore.setState({ saved: 'here' }); });
}
useStore.subscribe((state, before) => {
  // Another draft was opened: that is no change to it.
  if (state.doc === before.doc || state.draft !== before.draft) return;
  unsaved = { draft: state.draft, doc: state.doc };
  clearTimeout(timer);
  timer = setTimeout(() => { keepHere(); flush(); }, 600);
});
if (typeof window !== 'undefined') window.addEventListener('pagehide', () => { if (unsaved) { keepHere(); flush(); } });
