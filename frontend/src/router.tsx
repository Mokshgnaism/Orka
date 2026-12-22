import { useSyncExternalStore, type AnchorHTMLAttributes, type MouseEvent } from 'react';

const listeners = new Set<() => void>();
const changed = () => listeners.forEach((l) => l());
window.addEventListener('popstate', changed);

export function navigate(to: string, replace = false) {
  if (replace) history.replaceState(null, '', to); else { history.pushState(null, '', to); window.scrollTo(0, 0); }
  changed();
}
export function useLocation(): URL {
  const href = useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l); }, () => location.href);
  return new URL(href);
}
/** A value kept in the address, so that a filtered list can be linked to and survives a reload. */
export function useParam(name: string): [string, (value: string) => void] {
  const url = useLocation();
  return [url.searchParams.get(name) ?? '', (value) => {
    const next = new URL(location.href);
    if (value) next.searchParams.set(name, value); else next.searchParams.delete(name);
    navigate(next.pathname + next.search, true);
  }];
}
export function Link({ to, onClick, ...rest }: { to: string } & AnchorHTMLAttributes<HTMLAnchorElement>) {
  const go = (e: MouseEvent<HTMLAnchorElement>) => {
    onClick?.(e);
    if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    e.preventDefault();
    navigate(to);
  };
  return <a href={to} onClick={go} {...rest} />;
}
