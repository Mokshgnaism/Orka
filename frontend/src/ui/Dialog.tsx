import { X } from 'lucide-react';
import { useEffect, useRef, type ReactNode } from 'react';

export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => { dialog.current?.showModal(); }, []);
  return (
    <dialog ref={dialog} aria-label={title} onClose={onClose} className="m-auto max-h-[90vh] w-[min(30rem,92vw)] rounded-xl border border-line bg-surface p-5 text-ink backdrop:bg-black/40">
      <div className="mb-4 flex items-center"><h2 className="text-lg font-semibold">{title}</h2><button type="button" className="btn ml-auto p-1.5" aria-label="Close" onClick={onClose}><X size={17} /></button></div>
      {children}
    </dialog>
  );
}
