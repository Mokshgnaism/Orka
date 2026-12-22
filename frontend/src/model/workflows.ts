import type { Definition, Run, Task } from '../api';

/** All versions of one workflow. Publishing again makes a new version with the same name. */
export interface Workflow { key: string; name: string; createdBy: string; latest: Definition; versions: Definition[] }

export function groupVersions(definitions: Definition[]): Workflow[] {
  const groups = new Map<string, Definition[]>();
  for (const d of definitions) {
    const key = JSON.stringify([d.createdBy, d.name]);
    groups.set(key, [...(groups.get(key) ?? []), d]);
  }
  return [...groups].map(([key, all]) => {
    const versions = all.sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.version - a.version);
    return { key, name: versions[0].name, createdBy: versions[0].createdBy, latest: versions[0], versions };
  });
}
export function runsOf(workflow: Workflow, runs: Run[]): Run[] {
  const ids = new Set(workflow.versions.map((v) => v.id));
  return runs.filter((r) => ids.has(r.definition));
}
/** The tasks of each run, by name. */
export function tasksByRun(tasks: Task[]): Map<string, Map<string, Task>> {
  const map = new Map<string, Map<string, Task>>();
  for (const t of tasks) {
    if (!map.has(t.run)) map.set(t.run, new Map());
    map.get(t.run)!.set(t.name, t);
  }
  return map;
}
