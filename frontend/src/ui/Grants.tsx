import { Plus, X } from 'lucide-react';
import type { ReactNode } from 'react';
import type { Grant } from '../model/types';
import { PersonInput } from './People';

export const RemoveButton = ({ label, onClick }: { label: string; onClick: () => void }) => <button type="button" className="btn p-1.5" aria-label={label} title={label} onClick={onClick}><X size={14} /></button>;
export const AddButton = ({ children, onClick }: { children: ReactNode; onClick: () => void }) => <button type="button" className="btn btn-line" onClick={onClick}><Plus size={14} />{children}</button>;
export const replaceAt = <T,>(list: T[], i: number, item: T) => list.map((old, j) => (j === i ? item : old));
export const without = <T,>(list: T[], i: number) => list.filter((_, j) => j !== i);

export const WORKFLOW_ROLES = { WORKFLOW_DEFINITION_VIEWER: 'Can view', WORKFLOW_DEFINITION_CONFIGURATOR: 'Can start runs', WORKFLOW_DEFINITION_MANAGER: 'Manager' };
export const TASK_ROLES = { TASK_DEFINITION_CANDIDATE_ASSIGNEE: 'Can do it', TASK_DEFINITION_VIEWER: 'Can view', TASK_DEFINITION_CONFIGURATOR: 'Configurator', TASK_DEFINITION_MANAGER: 'Manager' };

export function Grants({ grants, roles, onChange }: { grants: Grant[]; roles: Record<string, string>; onChange: (grants: Grant[]) => void }) {
  return (
    <>
      {grants.map((g, i) => (
        <div key={i} className="flex gap-1.5">
          <PersonInput value={g.username} onChange={(username) => onChange(replaceAt(grants, i, { ...g, username }))} />
          <select className="field w-auto!" aria-label="Role" value={g.role} onChange={(e) => onChange(replaceAt(grants, i, { ...g, role: e.target.value }))}>
            {!(g.role in roles) && <option value={g.role}>{g.role || 'Choose'}</option>}{Object.entries(roles).map(([role, name]) => <option key={role} value={role}>{name}</option>)}
          </select>
          <RemoveButton label="Remove person" onClick={() => onChange(without(grants, i))} />
        </div>
      ))}
      <AddButton onClick={() => onChange([...grants, { username: '', role: Object.keys(roles)[0] }])}>Add person</AddButton>
    </>
  );
}
