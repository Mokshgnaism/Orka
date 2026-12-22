import * as fc from 'fast-check';
import { describe, expect, test } from 'vitest';
import type { RunDetail, RunEvent, TaskDetail } from '../src/api';
import { approvalExample } from '../src/examples';
import { changes } from '../src/model/changes';
import { openSource, toSource } from '../src/model/source';
import { describe as say, readSchedule, writeSchedule, type Repeat, type Schedule } from '../src/model/schedule';
import { statesOf, stateKey, staysOf } from '../src/model/timeline';
import { groupVersions } from '../src/model/workflows';

describe('schedules', () => {
  test('what is chosen is read back the same', async () => {
    const two = (n: number) => String(n).padStart(2, '0');
    const schedules = fc.record({ repeat: fc.constantFrom<Repeat>('daily', 'weekdays', 'weekly', 'monthly'), hour: fc.integer({ min: 0, max: 23 }), minute: fc.integer({ min: 0, max: 59 }), weekday: fc.integer({ min: 0, max: 6 }), day: fc.integer({ min: 1, max: 31 }) });
    await fc.assert(fc.property(schedules, ({ repeat, hour, minute, weekday, day }) => {
      const given: Schedule = { repeat, time: `${two(hour)}:${two(minute)}`, weekday, day, cron: '' };
      const read = readSchedule(writeSchedule(given));
      expect([read.repeat, read.time]).toEqual([repeat, given.time]);
      if (repeat === 'weekly') expect(read.weekday).toBe(weekday);
      if (repeat === 'monthly') expect(read.day).toBe(day);
    }));
  });
  test('anything else stays as it was written', () => {
    for (const cron of ['*/5 * * * *', '0 9 1 1 *', '@daily', '0 9 * * MON', '0 9 1 * 1']) { expect(readSchedule(cron).repeat).toBe('custom'); expect(writeSchedule(readSchedule(cron))).toBe(cron); }
    expect([say(''), say('0 * * * *'), say('15 * * * *'), say('5 17 * * 5')]).toEqual(['No schedule', 'Every hour', 'Every hour at :15', 'Every Friday at 17:05']);
  });
});

const at = (s: number) => new Date(1_000_000_000_000 + s * 1000).toISOString();
const task = (change: Partial<TaskDetail>): TaskDetail => ({ id: 't', name: 'T', state: '', kind: '', status: 'RUNNING', retries: 0, startedAt: '', completedAt: '', run: 'r', workflow: 'w', runStatus: 'RUNNING', waitingForYou: false, waitingSince: '', retryable: false, dueAt: '', assignees: [], assignable: false, schema: '', input: {}, output: {}, ...change });
const detail = (status: string, ended: number | null, tasks: TaskDetail[], events: [RunEvent['kind'], number, string?, string?][]): RunDetail => ({
  run: { id: 'r', name: 'w', definition: 'd', status: status as 'RUNNING', reason: '', startedBy: '', startedAt: at(0), completedAt: ended === null ? '' : at(ended), tasks: 1, scheduled: false, controllable: true, version: 1, variables: {} },
  tasks, events: events.map(([kind, when, name = '', state = '']) => ({ kind, at: at(when), task: name, state, actor: '', message: '' })),
});

describe('the timeline', () => {
  test('a loop shows every visit, and the state it is in now goes on', () => {
    const run = detail('RUNNING', null, [task({ state: 'Write', kind: 'WAITING_FOR_INPUT', waitingSince: at(20) })], [
      ['STARTED', 0], ['ENTERED', 0, 'T', 'Write'], ['ANSWERED', 5, 'T', 'Write'], ['ENTERED', 5, 'T', 'Review'], ['ANSWERED', 20, 'T', 'Review'], ['ENTERED', 20, 'T', 'Write']]);
    const stays = staysOf(run, Date.parse(at(50)));
    expect(stays.map((s) => [s.state, s.status, (s.to - s.from) / 1000, s.open])).toEqual([['Write', 'completed', 5, false], ['Review', 'completed', 15, false], ['Write', 'waiting', 30, true]]);
    expect(statesOf(run, stays).went.get(stateKey('T', 'Write'))).toBe('waiting');
  });
  test('a script that failed ends there, also when the run goes on', () => {
    const run = detail('RUNNING', null, [task({ state: 'Run', kind: 'RUNNING', status: 'FAILED' })], [['ENTERED', 0, 'T', 'Run'], ['SCRIPT_FAILED', 8, 'T', 'Run']]);
    expect(staysOf(run, Date.parse(at(99)))).toMatchObject([{ status: 'failed', to: Date.parse(at(8)), open: false }]);
  });
  test('a run from before there was a history still says where it is', () => {
    const run = detail('COMPLETED', 9, [task({ state: 'Done', kind: 'COMPLETED', status: 'COMPLETED', runStatus: 'COMPLETED' })], []);
    expect([...statesOf(run, staysOf(run, 0)).went]).toEqual([[stateKey('T', 'Done'), 'completed']]);
  });
});

test('versions are one workflow with the newest first, but not across people', () => {
  const d = (id: string, name: string, createdBy: string, version: number, createdAt: string) => ({ id, name, createdBy, version, createdAt, description: '', openable: true, tasks: [], paused: false, cron: '', zone: '', nextRunAt: '', scheduleProblem: '', manageable: true, startable: true, archived: false, grants: [] });
  const groups = groupVersions([d('a', 'W', 'ann', 1, at(1)), d('b', 'W', 'ann', 2, at(2)), d('c', 'W', 'bob', 1, at(3)), d('old', 'W', 'ann', 1, '')]);
  expect(groups.map((g) => g.versions.map((v) => v.id))).toEqual([['b', 'a', 'old'], ['c']]);
});

describe('what changed between versions', () => {
  const doc = approvalExample();
  test('nothing, when it was only opened and drawn differently', () => {
    const again = openSource(JSON.stringify(toSource(doc)));
    expect(changes(doc, { ...again, tasks: again.tasks.map((t) => ({ ...t, pos: { x: 5, y: 7 } })) })).toEqual([]);
  });
  test('each thing is named', () => {
    const after = structuredClone(doc);
    after.description = 'New';
    after.tasks[0].grants = [{ username: 'bob', role: 'TASK_ASSIGNEE' }];
    const ask = after.states[0], place = after.states.find((s) => s.script)!;
    ask.answerWithin = 60; ask.inputSchema = '{"type":"object","properties":{"ok":{"type":"boolean"}}}';
    place.script!.maxRetries = 5;
    after.variables.push({ id: 'v1', name: 'LIMIT', type: 'INTEGER', defaultValue: 3, pos: { x: 0, y: 0 } });
    expect(changes(doc, after)).toEqual([
      'Description', 'Added the variable “LIMIT”', 'People of “Approval”',
      'Questions and time limit of “Ask manager” in “Approval”', 'Script of “Place order” in “Order”',
    ]);
    expect(changes(after, doc)).toContain('Removed the variable “LIMIT”');
  });
  test('a renamed state is one gone and one new, and what depends on it changed', () => {
    const after = structuredClone(doc);
    after.states[0].name = 'Ask the boss';
    const said = changes(doc, after);
    expect(said).toEqual(expect.arrayContaining(['Added the state “Ask the boss”', 'Removed the state “Ask manager”', 'It now starts at “Ask the boss” of “Approval”']));
    expect(said.some((s) => s === 'Condition of “Approved” in “Approval”')).toBe(true);
  });
});
