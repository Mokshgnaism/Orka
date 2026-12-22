import {
  Background, BackgroundVariant, BaseEdge, Controls, EdgeLabelRenderer, Handle, MarkerType, MiniMap, Position, ReactFlow, getBezierPath, useReactFlow,
  type Edge, type EdgeProps, type FinalConnectionState, type Node, type NodeChange, type NodeProps, type ReactFlowInstance, type ReactFlowProps,
} from '@xyflow/react';
import { CircleAlert, CircleCheck, CircleX, Flag, Users, Variable as VariableIcon } from 'lucide-react';
import { useMemo, type DragEvent } from 'react';
import { SIZE, absolute, connectProblem, middle, taskSize } from '../model/graph';
import { COMPLETED, FAILED, kindOf, type Doc, type Gate, type State, type Task, type Variable, type Wire } from '../model/types';
import type { Problem } from '../model/validate';
import { useStore } from '../store';
import { addFromToolbox, type Tool } from './add';
import { KINDS, WIRES, show, timeText, wireText } from './looks';
import { STATUS, tint, type StatusKey } from './status';
import { stateKey } from '../model/timeline';

type Data<T> = { item: T; problem?: string };
type TaskNode = Node<Data<Task> & { empty: boolean; picked?: boolean }, 'task'>;
type StateNode = Node<Data<State> & { start: boolean; live: boolean; status?: StatusKey }, 'state'>;
type GateNode = Node<Data<Gate>, 'gate'>;
type VariableNode = Node<Data<Variable>, 'variable'>;
type EndNode = Node<Data<'completed' | 'failed'> & { reached?: boolean }, 'end'>;
type CanvasNode = TaskNode | StateNode | GateNode | VariableNode | EndNode;
type WireEdge = Edge<{ wire: Wire; at: ReturnType<typeof middle>; problem?: string; fromPerson?: boolean; plain?: 'taken' | 'open' }, 'wire'>;

const In = () => <Handle type="target" position={Position.Left} aria-label="Wire in" />;
const Out = () => <Handle type="source" position={Position.Right} aria-label="Wire out" />;
const Badge = ({ text }: { text?: string }) => (text ? <span className="problem-badge" title={text}><CircleAlert size={14} aria-label={text} /></span> : null);

function TaskView({ data }: NodeProps<TaskNode>) {
  const people = data.item.grants.length;
  return (
    <div className="task" data-picked={data.picked}>
      <div className="task-head">
        <span className="truncate">{data.item.name || 'Unnamed task'}</span>
        {people > 0 && <span className="ml-auto flex items-center gap-1 text-xs font-medium text-muted" title={data.item.grants.map((g) => g.username).join(', ')}><Users size={13} />{people}</span>}
      </div>
      {data.empty && (
        <div className="nodrag grid grid-cols-2 gap-1.5 px-3 pt-0.5">
          {(['person', 'script', 'step', 'done'] as const).map((kind) => {
            const K = KINDS[kind];
            return <button key={kind} type="button" className="task-add" title={K.hint} onClick={(e) => { e.stopPropagation(); addFromToolbox(kind, { x: data.item.pos.x + 114, y: data.item.pos.y + 83 }, data.item.id); }}><K.icon size={13} className="shrink-0" />{K.name}</button>;
          })}
        </div>
      )}
      <Badge text={data.problem} />
    </div>
  );
}
function StateView({ data }: NodeProps<StateNode>) {
  const kind = kindOf(data.item);
  const Icon = data.status ? STATUS[data.status].icon : KINDS[kind].icon;
  return (
    <div className="state" data-kind={kind} data-live={data.live} data-status={data.status} style={data.status && tint(data.status)}>
      <In />
      {data.start && <span className="start-flag"><Flag size={11} />Start</span>}
      <Icon size={18} strokeWidth={data.status ? 2.6 : 2} className={`shrink-0 ${data.status === 'running' || data.status === 'retrying' ? 'turning' : ''}`} style={data.status && { color: 'var(--s)' }} />
      <div className="min-w-0">
        <div className="state-name">{data.item.name || 'Unnamed state'}</div>
        <div className="state-note">{data.status ? STATUS[data.status].word : kind === 'script' && data.item.script?.maxRetries ? `Script, ${data.item.script.maxRetries} retries` : kind === 'person' && data.item.answerWithin ? `Ask, within ${timeText(data.item.answerWithin)}` : KINDS[kind].name}</div>
      </div>
      <Badge text={data.problem} />
      <Out />
    </div>
  );
}
function GateView({ data }: NodeProps<GateNode>) {
  return <div className="gate"><In />{data.item.op.toUpperCase()}<Badge text={data.problem} /><Out /></div>;
}
function VariableView({ data }: NodeProps<VariableNode>) {
  return <div className="variable" title={`Starts as ${show(data.item.defaultValue)}`}><VariableIcon size={14} className="shrink-0" /><span className="truncate">{data.item.name || 'Unnamed'}</span><Badge text={data.problem} /><Out /></div>;
}
function EndView({ data }: NodeProps<EndNode>) {
  const done = data.item === 'completed';
  return <div className="end" data-end={data.item} data-reached={data.reached} style={data.reached ? tint(data.item) : undefined}><In />{done ? <CircleCheck size={16} /> : <CircleX size={16} />}{done ? 'Workflow completed' : 'Workflow failed'}<Badge text={data.problem} /></div>;
}

function WireView({ id, data, selected, markerEnd, ...at }: EdgeProps<WireEdge>) {
  const { x, y, bent, back } = data!.at;
  const quarter = Math.max(40, Math.abs(at.targetX - at.sourceX) / 4);
  const path = back
    ? `M${at.sourceX},${at.sourceY} C${at.sourceX + 54},${at.sourceY} ${at.sourceX + 54},${y} ${at.sourceX},${y} L${at.targetX},${y} C${at.targetX - 60},${y} ${at.targetX - 60},${at.targetY} ${at.targetX},${at.targetY}`
    : bent
    ? `M${at.sourceX},${at.sourceY} C${at.sourceX + quarter},${at.sourceY} ${x - quarter},${y} ${x},${y} S${at.targetX - quarter},${at.targetY} ${at.targetX},${at.targetY}`
    : getBezierPath(at)[0];
  const wire = data!.wire;
  const look = wire.kind === 'gate' ? null : WIRES[wire.kind];
  const plain = data!.plain;
  const color = plain === 'taken' ? 'var(--ink)' : plain ? 'var(--wire-open)' : look?.color ?? 'var(--ink)';
  return (
    <>
      <BaseEdge id={id} path={path} markerEnd={markerEnd} interactionWidth={22} style={{ stroke: color, strokeWidth: selected ? 5 : plain ? 2 : 3, strokeDasharray: look?.dash, strokeLinecap: 'round' }} />
      {look && (
        <EdgeLabelRenderer>
          <button type="button" className="wire-label nodrag nopan" data-selected={selected ?? false} title={data!.problem ?? look.hint}
            style={{ transform: `translate(-50%, -50%) translate(${x}px, ${y}px)`, color: plain ? 'var(--wire-open)' : color }} onClick={() => useStore.getState().select([id])}>
            {data!.problem ? <CircleAlert size={13} className="shrink-0" /> : <look.icon size={13} className="shrink-0" />}<span>{wireText(wire, data!.fromPerson)}</span>
          </button>
        </EdgeLabelRenderer>
      )}
    </>
  );
}
const NOTHING: string[] = [];
const nodeTypes = { task: TaskView, state: StateView, gate: GateView, variable: VariableView, end: EndView };
const edgeTypes = { wire: WireView };

function toNodes(doc: Doc, selection: Set<string>, problems: Map<string, string>, view?: View): CanvasNode[] {
  const taskName = new Map(doc.tasks.map((t) => [t.id, t.name]));
  const key = (s: State) => stateKey(taskName.get(s.task) ?? '', s.name);
  const box = (id: string, size: { w: number; h: number }) => ({
    id, width: size.w, height: size.h, measured: { width: size.w, height: size.h }, selected: selection.has(id),
  });
  return [
    // Parents must come before the nodes inside them.
    ...doc.tasks.map((t): TaskNode => ({ ...box(t.id, taskSize(doc, t)), type: 'task', position: t.pos, zIndex: 0, data: { item: t, empty: !view && !doc.states.some((s) => s.task === t.id), picked: view?.picked === t.name, problem: problems.get(t.id) }, ariaLabel: `Task ${t.name}` })),
    ...doc.states.map((s): StateNode => ({
      ...box(s.id, SIZE.state), type: 'state', parentId: s.task, position: s.pos, zIndex: 3, data: { item: s, start: doc.start === s.id, live: view?.at.has(key(s)) ?? false, status: view?.went.get(key(s)), problem: problems.get(s.id) }, ariaLabel: `State ${s.name}`,
    })),
    ...doc.gates.map((g): GateNode => ({ ...box(g.id, SIZE.gate), type: 'gate', position: g.pos, zIndex: 3, data: { item: g, problem: problems.get(g.id) }, ariaLabel: `${g.op} gate` })),
    ...doc.variables.map((v): VariableNode => ({ ...box(v.id, SIZE.variable), type: 'variable', position: v.pos, zIndex: 3, data: { item: v, problem: problems.get(v.id) }, ariaLabel: `Variable ${v.name}` })),
    ...([COMPLETED, FAILED] as const).map((id): EndNode => ({
      ...box(id, SIZE.end), type: 'end', position: doc.ends[id], zIndex: 3, deletable: false, data: { item: id === COMPLETED ? 'completed' : 'failed', reached: view?.end === (id === COMPLETED ? 'completed' : 'failed'), problem: problems.get(id) },
    })),
  ];
}

function moveNodes(doc: Doc, moves: Map<string, { x: number; y: number }>): Doc {
  const moved = <T extends { id: string; pos: { x: number; y: number } }>(items: T[]) => items.map((i) => (moves.has(i.id) ? { ...i, pos: moves.get(i.id)! } : i));
  return {
    ...doc, tasks: moved(doc.tasks), gates: moved(doc.gates), variables: moved(doc.variables),
    // A state stays below the title of its task; the task grows to the right and down.
    states: moved(doc.states).map((s) => (moves.has(s.id) ? { ...s, pos: { x: Math.max(12, s.pos.x), y: Math.max(SIZE.header, s.pos.y) } } : s)),
    ends: { [COMPLETED]: moves.get(COMPLETED) ?? doc.ends[COMPLETED], [FAILED]: moves.get(FAILED) ?? doc.ends[FAILED] },
  };
}

/** A workflow to look at instead of the one being edited and, when it is of a run, how that went. States are given by their {@link stateKey}. */
export interface View { doc: Doc; went: Map<string, StatusKey>; at: Set<string>; end?: 'completed' | 'failed'; picked?: string; onPick?: (task: string) => void }

/** Shows everything, or when that would be too small to read, the beginning at a readable size. */
export function fit(flow: Pick<ReactFlowInstance<any, any>, 'fitView' | 'setViewport'>, doc = useStore.getState().doc, readable = 0.72, focus?: string) {
  const box = document.querySelector('.react-flow')!.getBoundingClientRect();
  if (doc.tasks.length === 0) {
    // Leave the middle free for the first task.
    const end = doc.ends[COMPLETED];
    void flow.setViewport({ x: box.width - SIZE.end.w - 24 - end.x, y: box.height / 2 - 67 - end.y, zoom: 1 });
    return;
  }
  const corners = [...doc.tasks.map((t) => ({ ...t.pos, ...taskSize(doc, t) })), ...doc.gates.map((g) => ({ ...g.pos, ...SIZE.gate })), ...doc.variables.map((v) => ({ ...v.pos, ...SIZE.variable })), ...Object.values(doc.ends).map((p) => ({ ...p, ...SIZE.end }))];
  const left = Math.min(...corners.map((c) => c.x)), right = Math.max(...corners.map((c) => c.x + c.w));
  const top = Math.min(...corners.map((c) => c.y)), bottom = Math.max(...corners.map((c) => c.y + c.h));
  if ((right - left) * readable <= box.width - 80 && (bottom - top) * readable <= box.height - 140) void flow.fitView({ padding: { x: 40, top: 40, bottom: 100 }, maxZoom: 1 });
  else if (focus) {
    // Around the state that matters, without leaving empty space beyond the edges.
    const f = absolute(doc, focus);
    const x = Math.min(40 - left * readable, Math.max(box.width - 40 - right * readable, box.width / 2 - (f.x + SIZE.state.w / 2) * readable));
    const height = (bottom - top) * readable;
    const y = height < box.height - 80 ? (box.height - height) / 2 - top * readable : Math.min(40 - top * readable, Math.max(box.height - 40 - bottom * readable, box.height / 2 - (f.y + SIZE.state.h / 2) * readable));
    void flow.setViewport({ x, y, zoom: readable });
  } else void flow.setViewport({ x: 40 - left * readable, y: Math.max(50, (box.height - 60 - (bottom - top) * readable) / 2) - top * readable, zoom: readable });
}

/** Where a run is now: at a task that is not through yet, or else at any. */
function focusOf(view: View): string | undefined {
  const names = new Map(view.doc.tasks.map((t) => [t.id, t.name]));
  const now = view.doc.states.filter((s) => view.at.has(stateKey(names.get(s.task) ?? '', s.name)));
  return (now.find((s) => !['done', 'cancelled'].includes(kindOf(s))) ?? now.at(-1))?.id ?? view.doc.start ?? undefined;
}

export function Canvas({ problems, view }: { problems: Problem[]; view?: View }) {
  const edited = useStore((s) => s.doc);
  const picked = useStore((s) => s.selection);
  const doc = view?.doc ?? edited;
  const selection = view ? NOTHING : picked;
  const { screenToFlowPosition } = useReactFlow();

  const { nodes, edges } = useMemo(() => {
    const selected = new Set(selection);
    // Whether a run came this way: both ends were reached. A gate is as far as what it leads to.
    const names = new Map(doc.tasks.map((t) => [t.id, t.name]));
    const reached = new Set(view ? [...doc.states.filter((s) => view.went.has(stateKey(names.get(s.task) ?? '', s.name))).map((s) => s.id), ...doc.gates.map((g) => g.id), ...(view.end ? [view.end === 'completed' ? COMPLETED : FAILED] : [])] : []);
    const people = new Set(doc.states.filter((s) => kindOf(s) === 'person').map((s) => s.id));
    const isTaken = (w: Wire) => reached.has(w.from) && reached.has(w.to);
    const byTarget = new Map(problems.toReversed().flatMap((p) => (p.target ? [[p.target, p.text] as const] : [])));
    return {
      nodes: toNodes(doc, selected, byTarget, view),
      edges: doc.wires.map((w): WireEdge => ({
        id: w.id, source: w.from, target: w.to, type: 'wire', data: { wire: w, at: middle(doc, w), problem: byTarget.get(w.id), fromPerson: people.has(w.from), plain: view && (view.went.size === 0 ? undefined : isTaken(w) ? 'taken' : 'open') }, selected: selected.has(w.id),
        zIndex: selected.has(w.id) ? 2 : 1,
        markerEnd: { type: MarkerType.ArrowClosed, color: view && view.went.size > 0 ? (isTaken(w) ? 'var(--ink)' : 'var(--wire-open)') : w.kind === 'gate' ? 'var(--ink)' : WIRES[w.kind].color, width: 13, height: 13 },
      })),
    };
  }, [doc, selection, problems, view]);

  const selectChanges = (changes: Iterable<{ type: string; id?: string; selected?: boolean }>) => {
    const picks = [...changes].filter((c) => c.type === 'select');
    if (picks.length === 0) return;
    const next = new Set(useStore.getState().selection);
    picks.forEach((c) => (c.selected ? next.add(c.id!) : next.delete(c.id!)));
    useStore.getState().select([...next]);
  };
  const onNodesChange = (changes: Iterable<NodeChange<CanvasNode>>) => {
    selectChanges(changes);
    const moves = new Map([...changes].flatMap((c) => (c.type === 'position' && c.position ? [[c.id, c.position] as const] : [])));
    if (moves.size > 0) useStore.getState().drag((d) => moveNodes(d, moves));
  };

  /** A wire may be dropped anywhere on a node, not only on its small dot. */
  const onConnectEnd = (event: MouseEvent | TouchEvent, state: FinalConnectionState) => {
    if (!state.fromNode || !state.fromHandle) return;
    const point = 'changedTouches' in event ? event.changedTouches[0] : event;
    const under = document.elementsFromPoint(point.clientX, point.clientY).map((e) => e.closest('.react-flow__node:not(.react-flow__node-task)')?.getAttribute('data-id')).find(Boolean);
    const other = state.toNode?.id ?? under;
    if (!other || other === state.fromNode.id) return;
    const [from, to] = state.fromHandle.type === 'source' ? [state.fromNode.id, other] : [other, state.fromNode.id];
    useStore.getState().drawWire(from, to, point.clientX, point.clientY);
  };

  const onDrop = (event: DragEvent) => {
    const tool = event.dataTransfer.getData('application/orka') as Tool;
    if (!tool) return;
    event.preventDefault();
    addFromToolbox(tool, screenToFlowPosition({ x: event.clientX, y: event.clientY }));
  };

  const editing: Partial<ReactFlowProps<CanvasNode, WireEdge>> = {
    onNodesChange, onEdgesChange: selectChanges,
    onNodeDragStart: () => useStore.getState().dragStart(), onNodeDragStop: () => useStore.getState().dragStop(),
    onSelectionDragStart: () => useStore.getState().dragStart(), onSelectionDragStop: () => useStore.getState().dragStop(),
    onConnectEnd, isValidConnection: (c) => connectProblem(useStore.getState().doc, c.source!, c.target!) === null,
    onBeforeDelete: async ({ nodes: n, edges: e }) => { useStore.getState().removeSelected([...n, ...e].map((x) => x.id)); return false; },
    deleteKeyCode: ['Backspace', 'Delete'], connectionRadius: 28, connectionLineStyle: { stroke: 'var(--ink)', strokeWidth: 3 },
    onDrop, onDragOver: (e) => { e.preventDefault(); e.dataTransfer.dropEffect = 'copy'; },
  };
  return (
    <ReactFlow
      nodes={nodes} edges={edges} nodeTypes={nodeTypes} edgeTypes={edgeTypes}
      {...(view ? { nodesDraggable: false, nodesConnectable: false, nodesFocusable: false, edgesFocusable: false, elementsSelectable: false, deleteKeyCode: null, onNodeClick: (_: unknown, node: CanvasNode) => { const task = node.type === 'task' ? node.id : node.type === 'state' ? node.parentId : undefined; const name = doc.tasks.find((t) => t.id === task)?.name; if (name !== undefined) view.onPick?.(name); } } : editing)}
      zIndexMode="manual" onInit={(flow) => view ? fit(flow, doc, 0.68, focusOf(view)) : fit(flow, doc)} minZoom={0.2} maxZoom={1.8}
    >
      <Background variant={BackgroundVariant.Dots} gap={22} size={1.4} color="var(--line)" />
      {view && <MiniMap position="bottom-left" pannable zoomable style={{ width: 150, height: 84 }} bgColor="var(--surface)" maskColor="color-mix(in srgb, var(--ink) 12%, transparent)" nodeStrokeWidth={0}
        nodeColor={(node) => (node.type === 'state' ? (node as StateNode).data.status ? STATUS[(node as StateNode).data.status!].color : 'var(--idle)' : node.type === 'task' ? 'var(--sunken)' : 'var(--muted)')} />}
      <Controls showInteractive={false} fitViewOptions={{ padding: 40 }} position="bottom-right" />
    </ReactFlow>
  );
}
