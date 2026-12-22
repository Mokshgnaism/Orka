import { Bell, Inbox, LayoutDashboard, ListChecks, Moon, Play, Settings as SettingsIcon, SquareDashed, SquarePen, Sun, Workflow, type LucideIcon } from 'lucide-react';
import { Suspense, lazy, useEffect, useState } from 'react';
import * as api from './api';
import { listen, useLive } from './live';
import { Dashboard } from './pages/Dashboard';
import { Notifications } from './pages/Notifications';
import { Runs } from './pages/Runs';
import { Settings } from './pages/Settings';
import { SignIn } from './pages/SignIn';
import { TaskDefinitions } from './pages/TaskDefinitions';
import { TaskPage } from './pages/TaskPage';
import { Tasks } from './pages/Tasks';
import { Workflows } from './pages/Workflows';
import { Link, useLocation } from './router';
import { useSession } from './session';
import { useStore } from './store';
import { Broken } from './ui/Broken';
import { Empty, Page } from './ui/page';

// The canvas is large, and most people come to answer a task.
const Builder = lazy(() => import('./ui/Builder').then((m) => ({ default: m.Builder })));
const WorkflowPage = lazy(() => import('./pages/WorkflowPage').then((m) => ({ default: m.WorkflowPage })));

export function App() {
  const theme = useStore((s) => s.theme);
  const { user, problem, load } = useSession();
  useEffect(() => { document.documentElement.dataset.theme = theme; }, [theme]);
  useEffect(() => { void load(); }, [load]);
  if (user) return <Shell key={user.username} />;
  if (user === null) return <SignIn />;
  return problem
    ? <div className="grid h-full place-items-center p-6 text-center"><div><p role="alert" className="mb-4 max-w-96 font-medium">{problem}</p><button type="button" className="btn btn-ink" onClick={() => void load()}>Try again</button></div></div>
    : null;
}

/** `phone` items are the ones in the bar at the bottom of a small screen. `short` fits under an icon. */
const PLACES: { to: string; name: string; short: string; icon: LucideIcon; phone?: boolean }[] = [
  { to: '/', name: 'Dashboard', short: 'Home', icon: LayoutDashboard, phone: true },
  { to: '/workflows', name: 'Workflows', short: 'Workflows', icon: Workflow, phone: true },
  { to: '/runs', name: 'Workflow runs', short: 'Runs', icon: Play },
  { to: '/tasks', name: 'Tasks', short: 'Tasks', icon: Inbox, phone: true },
  { to: '/task-definitions', name: 'Task definitions', short: 'Definitions', icon: ListChecks },
  { to: '/builder', name: 'Builder', short: 'Builder', icon: SquarePen },
  { to: '/notifications', name: 'Notifications', short: 'Alerts', icon: Bell, phone: true },
  { to: '/settings', name: 'Settings', short: 'Settings', icon: SettingsIcon, phone: true },
];

function Place({ to, name, short, icon: Icon, here, count, slim }: (typeof PLACES)[number] & { here: boolean; count: number; slim?: boolean }) {
  return (
    <Link to={to} className="rail-item" title={name} aria-current={here ? 'page' : undefined}>
      <Icon size={20} className="shrink-0" /><span className={slim ? 'sr-only' : ''}>{short}</span>
      {count > 0 && <span className="count absolute top-0.5 right-0.5 min-w-4! px-1! leading-4!">{count > 99 ? '99+' : count}<span className="sr-only"> new</span></span>}
    </Link>
  );
}

function Shell() {
  const { pathname } = useLocation();
  const { theme, toggleTheme } = useStore();
  const user = useSession((s) => s.user)!;
  const [, page = '', id = ''] = pathname.split('/');
  useEffect(listen, []);
  const waiting = useLive(async () => (await api.tasks()).filter((t) => t.waitingForYou).length).data ?? 0;
  const unread = useLive(async () => (await api.notifications()).unread).data ?? 0;
  const count = (to: string) => (to === '/tasks' ? waiting : to === '/notifications' ? unread : 0);
  const here = (to: string) => (to === '/' ? page === '' : `/${page}` === to);
  // The builder needs the width, so there the menu shows only its icons.
  const slim = page === 'builder';
  return (
    <div className="flex h-full flex-col md:flex-row">
      <nav aria-label="Main" className={`hidden shrink-0 flex-col gap-1 overflow-y-auto border-r border-line bg-surface p-1.5 md:flex ${slim ? 'w-14' : 'w-[84px]'}`}>
        <Link to="/" className="mt-1.5 mb-2 grid justify-items-center" aria-label="Orka"><svg width="30" height="30" viewBox="0 0 20 20" aria-hidden><circle cx="10" cy="10" r="10" fill="var(--accent)" /><circle cx="10" cy="10" r="3.6" fill="var(--surface)" /></svg></Link>
        {PLACES.map((p) => <Place key={p.to} {...p} here={here(p.to)} count={count(p.to)} slim={slim} />)}
        <button type="button" className="rail-item mt-auto" aria-label={theme === 'dark' ? 'Light colours' : 'Dark colours'} title={theme === 'dark' ? 'Light colours' : 'Dark colours'} onClick={toggleTheme}>{theme === 'dark' ? <Sun size={20} /> : <Moon size={20} />}</button>
        <p className="truncate px-1 pb-1 text-center text-xs text-muted" title={`${user.username}, ${user.email}`}>{user.username}</p>
      </nav>
      <div className="flex min-h-0 min-w-0 flex-1">
        <Broken key={pathname}><Suspense fallback={null}>{page === '' ? <Dashboard /> : page === 'tasks' ? (id ? <TaskPage key={id} id={id} /> : <Tasks />) : page === 'runs' ? (id ? <WorkflowPage run={id} /> : <Runs />)
          : page === 'workflows' ? (id ? <WorkflowPage definition={id} /> : <Workflows />) : page === 'task-definitions' ? <TaskDefinitions /> : page === 'notifications' ? <Notifications /> : page === 'settings' ? <Settings />
            : page === 'builder' ? <BuilderPage /> : <Page title="Nothing here"><p>This page does not exist. <Link to="/" className="link">Go to the dashboard</Link></p></Page>}</Suspense></Broken>
      </div>
      <nav aria-label="Main, small" className="flex shrink-0 justify-around border-t border-line bg-surface p-1 md:hidden">
        {PLACES.filter((p) => p.phone).map((p) => <Place key={p.to} {...p} here={here(p.to)} count={count(p.to)} />)}
      </nav>
    </div>
  );
}

function BuilderPage() {
  const [wide, setWide] = useState(window.innerWidth >= 768);
  useEffect(() => {
    document.title = 'Builder - Orka';
    const measure = () => setWide(window.innerWidth >= 768);
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  }, []);
  return wide ? <div className="min-w-0 flex-1"><Builder /></div> : <Page title="Builder"><Empty><SquareDashed className="mb-2" />Drawing a workflow needs a wider screen. Open this page on a computer.</Empty></Page>;
}
