import type { Page } from '@playwright/test';
import { AxeBuilder } from '@axe-core/playwright';
import { approvalExample } from '../../src/examples';
import { toSource } from '../../src/model/source';
import { ANN, expect, fakeOrka, test } from './orka';

const minutesAgo = (n: number) => new Date(Date.now() - n * 60_000).toISOString();
const REASON = 'Task "Approval" stopped at "Ask manager": no condition leads on from there.';
const RUNS = [
  { id: 'r1', workflowDefinitionId: 'd1', workflowDefinitionName: 'Purchase approval', status: 'RUNNING', startedBy: 'ann', startedAt: minutesAgo(5), numberOfTasks: 2, controllable: true, variables: { limit: 5 } },
  { id: 'r2', workflowDefinitionId: 'd1', workflowDefinitionName: 'Purchase approval', status: 'FAILED', statusReason: REASON, startedBy: 'bob', startedAt: minutesAgo(90), completedAt: minutesAgo(80), numberOfTasks: 2, controllable: true },
  { id: 'r3', workflowDefinitionId: 'd2', workflowDefinitionName: 'Onboarding', status: 'COMPLETED', startedBy: 'ann', startedAt: minutesAgo(3000), completedAt: minutesAgo(2990), numberOfTasks: 1 },
  ...Array.from({ length: 12 }, (_, i) => ({ id: `h${i}`, workflowDefinitionId: 'd1', workflowDefinitionName: 'Purchase approval', status: i % 5 === 3 ? 'CANCELLED' : i % 4 === 2 ? 'FAILED' : 'COMPLETED', startedBy: 'ann', scheduled: i % 3 === 0, startedAt: minutesAgo(200 + i * 60), completedAt: minutesAgo(195 + i * 60 - (i * 7) % 60), numberOfTasks: 2 })),
];
const WAITING = {
  id: 't1', taskDefinitionName: 'Approval', currentStateDefinitionName: 'Ask manager', currentInternalState: 'WAITING_FOR_INPUT', status: 'RUNNING', startedAt: minutesAgo(5),
  workflowRunId: 'r1', workflowDefinitionName: 'Purchase approval', workflowRunStatus: 'RUNNING', waitingForYou: true, waitingSince: minutesAgo(5),
};
const ORDER = { id: 't2', taskDefinitionName: 'Order', status: 'READY', workflowRunId: 'r1', workflowDefinitionName: 'Purchase approval', workflowRunStatus: 'RUNNING' };
const RETRIED = { ...ORDER, id: 't3', workflowRunId: 'r9', taskDefinitionName: 'Send invoice', currentStateDefinitionName: 'Send', status: 'RUNNING', retryCount: 2, startedAt: minutesAgo(9) };
const HALTED = { ...WAITING, id: 't4', workflowRunId: 'r2', waitingForYou: false, waitingSince: '', workflowRunStatus: 'FAILED', retryable: true };
const OLD = RUNS.slice(3).flatMap((r) => [
  { ...ORDER, id: `${r.id}a`, taskDefinitionName: 'Approval', currentStateDefinitionName: 'Approved', currentInternalState: 'COMPLETED', status: r.status === 'CANCELLED' ? 'CANCELLED' : 'COMPLETED', workflowRunId: r.id, workflowRunStatus: r.status, startedAt: r.startedAt },
  { ...ORDER, id: `${r.id}b`, ...(r.status === 'CANCELLED' ? {} : { currentStateDefinitionName: r.status === 'FAILED' ? 'Place order' : 'Ordered', status: r.status }), workflowRunId: r.id, workflowRunStatus: r.status, startedAt: r.startedAt },
]);
const doc = approvalExample();
const STATE = { stateRunId: 's1', inputSchema: doc.states[0].inputSchema, inputValue: { amount: 120, note: 'from the form before' } };
const EVENTS = [
  { kind: 'STOPPED', at: minutesAgo(80), message: REASON }, { kind: 'ANSWERED', at: minutesAgo(80), taskName: 'Approval', stateName: 'Ask manager', actor: 'bob' },
  { kind: 'ENTERED', at: minutesAgo(90), taskName: 'Approval', stateName: 'Ask manager' }, { kind: 'STARTED', at: minutesAgo(90), actor: 'bob' },
];
const ATTEMPTS = [
  { stateName: 'Place order', attempt: 1, startedAt: minutesAgo(3), completedAt: minutesAgo(2), exitCode: 7, stderr: 'no connection', error: 'script exited with code 7' },
  { stateName: 'Place order', attempt: 2, startedAt: minutesAgo(2), running: true, stdout: 'connecting\nsending the order' },
];
const NOTES = { unread: 1, notifications: [{ id: 'n1', kind: 'TASK_WAITING', title: '"Approval" is waiting for you', message: 'Step "Ask manager" of "Purchase approval"', link: '/tasks/t1', createdAt: minutesAgo(5), read: false }] };
const MINE = { manageable: true, startable: true, openable: true };
const DEFINITIONS = [
  { id: 'd1', name: 'Purchase approval', version: 2, createdBy: 'ann', createdAt: minutesAgo(20_000), numberOfTasks: 2, taskNames: ['Approval', 'Order'], description: 'Asks a manager before anything is bought', cron: '30 9 * * 1-5', zone: 'Asia/Kolkata', nextRunAt: minutesAgo(-700), ...MINE },
  { id: 'd0', name: 'Purchase approval', version: 1, createdBy: 'ann', createdAt: minutesAgo(30_000), numberOfTasks: 2, taskNames: ['Approval', 'Order'], ...MINE },
  { id: 'd2', name: 'Onboarding', version: 1, createdBy: 'bob', numberOfTasks: 1, taskNames: ['Accounts'], paused: true },
];
const FULL = {
  '/api/run/workflows': { workflowRuns: RUNS }, '/api/run/tasks': { taskRuns: [WAITING, ORDER, RETRIED, HALTED, ...OLD] }, '/api/notifications': NOTES,
  '/api/definition/workflowdefinitions': { workflowDefinitions: DEFINITIONS },
  '/api/definition/workflowdefinitions/d1': { source: JSON.stringify(toSource(doc)) },
  '/api/definition/workflowdefinitions/d0': { source: JSON.stringify(toSource({ ...doc, states: doc.states.map((s, i) => (i ? s : { ...s, answerWithin: 3600 })) })) },
  '/api/run/workflow/r1': { workflowRun: RUNS[0], taskRuns: [{ taskRun: WAITING, currentStateRun: STATE }, { taskRun: ORDER }], events: [{ kind: 'ENTERED', at: minutesAgo(5), taskName: 'Approval', stateName: 'Ask manager' }, { kind: 'STARTED', at: minutesAgo(5), actor: 'ann' }] },
  '/api/run/workflow/r2': { workflowRun: RUNS[1], taskRuns: [{ taskRun: HALTED, currentStateRun: STATE }, { taskRun: { ...ORDER, workflowRunId: 'r2', workflowRunStatus: 'FAILED' } }], events: EVENTS },
  '/api/run/task/t1': { taskRun: WAITING, currentStateRun: STATE }, '/api/run/task/t2/logs': { attempts: ATTEMPTS },
};
const menu = (page: Page, name: string) => page.getByRole('navigation', { name: 'Main', exact: true }).locator(`a[title="${name}"]`);

test('signing in: email, code, and a username for someone new', async ({ page }) => {
  let user: object | null = null;
  const sent = await fakeOrka(page, {
    '/api/auth/session': () => ({ user }), '/api/auth/code': { sent: true }, '/api/auth/verify': { ticket: 'proof' }, '/api/auth/account': () => { user = ANN.user; return {}; },
  });
  await page.goto('/runs');
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await page.screenshot({ path: 'test-results/sign-in.png' });
  await page.getByLabel('Email').fill('ann@orka.test');
  await page.getByRole('button', { name: 'Email me a code' }).click();
  await page.screenshot({ path: 'test-results/sign-in-code.png' });
  await expect(page.getByRole('button', { name: /New code in/ })).toBeDisabled();
  await page.getByLabel('Code', { exact: true }).fill('123456');
  await page.getByLabel('Username').fill('ann');
  await page.getByRole('button', { name: 'Create account' }).click();
  // Back at the page that was asked for.
  await expect(page.getByRole('heading', { name: 'Workflow runs' })).toBeVisible();
  expect(sent.map((r) => [r.path, r.body])).toEqual([
    ['/api/auth/code', { email: 'ann@orka.test' }], ['/api/auth/verify', { email: 'ann@orka.test', code: '123456' }], ['/api/auth/account', { ticket: 'proof', username: 'ann' }],
  ]);
});

test('the dashboard shows what needs someone, and every page opens from the menu', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'One task is waiting for you' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Stopped or failed' })).toContainText('no condition leads on');
  await expect(page.getByRole('region', { name: 'Tasks to look at' })).toContainText('Send invoice');
  await expect(page.getByRole('region', { name: 'History' })).toContainText('Waiting for a person');
  await expect(menu(page, 'Tasks')).toContainText('1');
  await page.screenshot({ path: 'test-results/dashboard.png', fullPage: true });
  for (const name of ['Workflows', 'Workflow runs', 'Tasks', 'Task definitions', 'Notifications', 'Settings']) {
    await menu(page, name).click();
    await expect(page.getByRole('heading', { level: 1, name, exact: true })).toBeVisible();
    await page.waitForTimeout(150);
    await page.screenshot({ path: `test-results/page-${name.toLowerCase().replace(' ', '-')}.png` });
  }
  await page.getByRole('button', { name: 'Dark colours' }).click();
  await page.goto('/runs/r1');
  await expect(page.locator('.state[data-live="true"]')).toBeVisible();
  await page.waitForTimeout(200);
  await page.screenshot({ path: 'test-results/run-dark.png' });
  await page.getByRole('button', { name: 'Light colours' }).click();
  await page.goto('/settings');
  await menu(page, 'Builder').click();
  await expect(page.getByRole('navigation', { name: 'Things to add' })).toBeVisible();
  await page.screenshot({ path: 'test-results/page-builder.png' });
  await page.goBack();
  await expect(page.getByRole('heading', { level: 1, name: 'Settings' })).toBeVisible();
});

test('the grid leads from a workflow to a run to a task and its log', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/workflows');
  await page.getByRole('link', { name: 'Purchase approval' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Purchase approval' })).toBeVisible();
  // Both versions are one workflow, and the runs of others are not in it.
  await expect(page.getByText('14 runs')).toBeVisible();
  await page.waitForTimeout(150);
  await page.screenshot({ path: 'test-results/workflow.png' });
  await page.getByRole('link', { name: /Order, Not started/ }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Order' })).toBeVisible();
  await expect(page.getByRole('link', { name: /Order, Not started/ })).toHaveAttribute('aria-current', 'true');
  await page.getByRole('tab', { name: 'Logs' }).click();
  await expect(page.getByLabel('Log', { exact: true })).toContainText('sending the order');
  await page.getByRole('radio', { name: 'Place order 1' }).click();
  await expect(page.getByRole('alert')).toHaveText('Script exited with code 7');
  await page.screenshot({ path: 'test-results/task-logs.png' });
  await page.goBack();
  await expect(page.getByRole('complementary', { name: 'Workflow details' })).toBeVisible();
});

test('a workflow is paused and put on a schedule', async ({ page }) => {
  const sent = await fakeOrka(page, { ...FULL, '/api/definition/workflowdefinitions/d1/settings': DEFINITIONS[0] });
  await page.goto('/workflows');
  const row = page.getByRole('row', { name: 'Purchase approval' });
  await expect(row).toContainText('Weekdays at 09:30');
  await expect(page.getByRole('row', { name: 'Onboarding' }).getByRole('button', { name: 'Start Onboarding' })).toBeDisabled();
  await row.getByRole('switch').click();
  await row.getByRole('button', { name: 'Weekdays at 09:30' }).click();
  const dialog = page.getByRole('dialog', { name: 'Schedule' });
  await dialog.getByLabel('Start it').selectOption('weekly');
  await dialog.locator('select').nth(1).selectOption('Friday');
  await dialog.getByLabel('Time').fill('17:05');
  await page.screenshot({ path: 'test-results/schedule.png' });
  await dialog.getByRole('button', { name: 'Save schedule' }).click();
  await expect(dialog).toHaveCount(0);
  expect(sent.map((r) => r.body).filter((b) => 'paused' in b || 'cron' in b)).toEqual([{ paused: true }, { cron: '5 17 * * 5', zone: 'Asia/Kolkata' }]);
});

test('a run is cancelled only after asking, and a halted task is retried', async ({ page }) => {
  const sent = await fakeOrka(page, { ...FULL, '/api/run/workflow/r1/cancel': {}, '/api/run/task/t4/retry': {} });
  const did = () => sent.map((r) => r.path).filter((path) => /cancel|retry/.test(path));
  await page.goto('/runs/r1');
  await page.getByRole('button', { name: 'Cancel run' }).click();
  expect(did()).toEqual([]);
  await page.getByRole('button', { name: 'Cancel the run' }).click();
  await expect.poll(did).toEqual(['/api/run/workflow/r1/cancel']);
  await page.goto('/runs/r2');
  await page.getByRole('button', { name: 'Ask again' }).click();
  await expect.poll(did).toContain('/api/run/task/t4/retry');
});

test('runs are filtered and searched, and the address keeps it', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/runs');
  const rows = page.locator('tbody tr');
  await expect(rows).toHaveCount(15);
  await page.getByRole('radio', { name: 'Stopped or failed' }).click();
  await expect(rows).toHaveCount(4);
  await page.reload();
  await expect(rows).toHaveCount(4);
  await page.getByRole('radio', { name: 'All' }).click();
  await page.getByLabel('Search runs').fill('onboard');
  await expect(rows).toHaveText(/Onboarding/);
});

test('a stopped run says where and why on its drawing', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/runs/r2');
  await expect(page.getByRole('complementary', { name: 'Run' })).toContainText(REASON);
  await expect(page.locator('.react-flow__node[aria-label="State Ask manager"]').getByLabel('The run stopped here')).toBeVisible();
  await page.waitForTimeout(200);
  await page.screenshot({ path: 'test-results/run-stopped.png' });
  await page.getByRole('tab', { name: 'Timeline' }).click();
  await expect(page.getByRole('img', { name: /Ask manager: Failed/ })).toBeVisible();
  await page.screenshot({ path: 'test-results/run-timeline.png' });
  await page.getByRole('tab', { name: 'Events' }).click();
  await expect(page.getByRole('row', { name: /Answered “Ask manager”.*bob/ })).toBeVisible();
});

test('a run is answered beside its drawing', async ({ page }) => {
  const sent = await fakeOrka(page, { ...FULL, '/api/run/provideInput': {} });
  await page.goto('/runs/r1');
  await expect(page.locator('.state[data-live="true"]')).toHaveText(/Ask manager/);
  await page.getByLabel('Approve this purchase?').selectOption('true');
  await page.getByRole('button', { name: 'Send answer' }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].body).toEqual({ taskRunId: 't1', path: '$', inputVal: { approved: true, note: 'from the form before' } });
});

test.describe('on a phone', () => {
  test.use({ viewport: { width: 390, height: 780 } });
  test('a task is found and answered', async ({ page }) => {
    const sent = await fakeOrka(page, { ...FULL, '/api/run/provideInput': {} });
    await page.goto('/');
    await page.screenshot({ path: 'test-results/phone-home.png' });
    await page.getByRole('link', { name: /Approval.*Waiting for you/ }).click();
    await expect(page.getByText('Amount')).toBeVisible();
    await page.screenshot({ path: 'test-results/phone-task.png' });
    await page.getByLabel('Approve this purchase?').selectOption('false');
    await page.getByRole('button', { name: 'Send answer' }).click();
    await expect(page.getByText('Your answer was sent.')).toBeVisible();
    expect(sent[0].body.inputVal.approved).toBe(false);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  });
});

test('opening and starting a published workflow', async ({ page }) => {
  let unknown = ['bbo'];
  const sent = await fakeOrka(page, { ...FULL, '/api/run/startWorkflow': { id: 'r1' }, '/api/users': { usernames: ['carol', 'carl'] }, '/api/users/unknown': () => ({ usernames: unknown }) });
  await page.goto('/workflows');
  const item = page.getByRole('row', { name: 'Purchase approval' });
  await item.getByRole('button', { name: 'Start Purchase approval' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Approval').first().fill('bbo');
  await dialog.getByRole('button', { name: 'Start' }).click();
  await expect(dialog.getByRole('alert')).toContainText('Nobody is called “bbo”');
  unknown = [];
  await dialog.getByLabel('Approval').first().fill('bob, ca');
  await dialog.getByRole('button', { name: 'carol' }).click();
  await page.screenshot({ path: 'test-results/start.png' });
  await dialog.getByRole('button', { name: 'Start' }).click();
  await expect(page).toHaveURL(/\/runs\/r1$/);
  expect(sent.find((r) => r.path.endsWith('startWorkflow'))!.body.taskRunAuthorization[0]).toEqual({ name: 'Approval', taskRunAuthorizations: [{ username: 'bob', authRole: 'TASK_RUN_ASSIGNEE' }, { username: 'carol', authRole: 'TASK_RUN_ASSIGNEE' }] });
  await page.goto('/workflows');
  await item.getByRole('button', { name: 'Edit Purchase approval' }).click();
  await expect(page.locator('.react-flow__node[aria-label="State Ask manager"]')).toBeVisible();
});

test('news from Orka leaves the menu and the toolbox where they are', async ({ page }) => {
  let tasks = [WAITING];
  await fakeOrka(page, { ...FULL, '/api/run/tasks': () => ({ taskRuns: tasks }) });
  await page.goto('/builder');
  await expect(menu(page, 'Tasks')).toContainText('1');
  const step = await page.getByRole('navigation', { name: 'Things to add' }).getByRole('button', { name: 'Step' }).elementHandle();
  await menu(page, 'Workflow runs').focus();
  tasks = [WAITING, { ...WAITING, id: 't9' }];
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await expect(menu(page, 'Tasks')).toContainText('2');
  await expect(menu(page, 'Workflow runs')).toBeFocused();
  expect(await step!.evaluate((e) => e.isConnected)).toBe(true);
});

test('a service that is down is named, with what does not work', async ({ page }) => {
  await fakeOrka(page, { ...FULL, '/api/health': { services: [{ name: 'Automata', running: true, lastSeen: minutesAgo(0) }, { name: 'ScriptExecutor', running: false, lastSeen: minutesAgo(9) }] } });
  await page.goto('/');
  await expect(page.getByRole('region', { name: 'Services' }).getByRole('alert')).toHaveText('Not working now: running scripts.');
});

test('a waiting task is given to someone else, and a workflow is put away', async ({ page }) => {
  const mine = { ...WAITING, assignable: true, assignees: ['bob'] };
  const sent = await fakeOrka(page, { ...FULL, '/api/run/workflow/r1': { workflowRun: RUNS[0], taskRuns: [{ taskRun: mine, currentStateRun: STATE }], events: [] }, '/api/run/task/t1/assignees': {}, '/api/users': { usernames: ['carol'] }, '/api/definition/workflowdefinitions/d1/settings': DEFINITIONS[0] });
  await page.goto('/runs/r1');
  await expect(page.getByText('Given to bob')).toBeVisible();
  await page.getByRole('button', { name: 'Change' }).click();
  await page.getByLabel('Who does this task').first().fill('ca');
  await page.getByRole('button', { name: 'carol' }).click();
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Given to bob')).toBeVisible();
  await page.goto('/workflows/d1');
  await page.getByRole('button', { name: 'Archive' }).click();
  await expect.poll(() => sent.filter((r) => !/drafts/.test(r.path)).map((r) => r.body)).toEqual([{ assignees: ['carol'] }, { archived: true }]);
});

for (const theme of ['light', 'dark']) {
  test(`every page can be read and used by everyone, ${theme}`, async ({ page }) => {
    test.setTimeout(60_000);
    await fakeOrka(page, FULL);
    await page.addInitScript((t) => localStorage.setItem('orka.theme', t), theme);
    const found: string[] = [];
    for (const path of ['/', '/workflows', '/workflows/d1', '/workflows/d1?view=graph&tab=versions', '/runs', '/runs/r1', '/runs/r2?tab=timeline', '/runs/r1?task=Order&tab=logs&view=grid', '/tasks', '/tasks/t1', '/task-definitions', '/notifications', '/settings', '/builder']) {
      await page.goto(path);
      await expect(page.getByRole('navigation', { name: 'Main', exact: true })).toBeVisible();
      await page.waitForTimeout(250);
      const { violations } = await new AxeBuilder({ page }).analyze();
      for (const v of violations) for (const n of v.nodes) found.push(`${path} ${v.id}: ${n.target.join(' ')} ${n.any[0]?.message ?? ''}`.slice(0, 260));
    }
    expect([...new Set(found)]).toEqual([]);
  });
}

test('a run is started again as it was', async ({ page }) => {
  const sent = await fakeOrka(page, { ...FULL, '/api/run/startWorkflow': { id: 'r1' }, '/api/run/workflow/r2': { workflowRun: RUNS[1], taskRuns: [{ taskRun: { ...HALTED, assignees: ['bob', 'carol'] }, currentStateRun: STATE }], events: EVENTS } });
  await page.goto('/runs/r2');
  await page.getByRole('button', { name: 'Start again' }).click();
  await expect(page.getByRole('dialog').getByLabel('Approval').first()).toHaveValue('bob, carol');
  await page.getByRole('dialog').getByRole('button', { name: 'Start' }).click();
  await expect(page).toHaveURL(/\/runs\/r1/);
  expect(sent.at(-1)!.body.taskRunAuthorization[0].taskRunAuthorizations.map((a: any) => a.username)).toEqual(['bob', 'carol']);
});

test('secrets go in, and only their names come out', async ({ page }) => {
  const kept: { name: string; updatedAt: string }[] = [];
  const sent = await fakeOrka(page, { '/api/secrets': () => ({ secrets: kept }), '/api/secrets/API_KEY': () => { kept.push({ name: 'API_KEY', updatedAt: minutesAgo(0) }); return {}; } });
  await page.goto('/settings');
  await page.getByLabel('Name', { exact: true }).fill('API_KEY');
  await page.getByLabel('Value').fill('s3cret');
  await page.getByRole('button', { name: 'Save secret' }).click();
  await expect(page.getByRole('list', { name: 'Your secrets' })).toContainText('API_KEY');
  await expect(page.getByLabel('Value')).toHaveValue('');
  expect(sent.at(-1)!.body).toEqual({ value: 's3cret' });
  await page.screenshot({ path: 'test-results/secrets.png' });
  await page.goto('/builder');
  await page.locator('.react-flow__node[aria-label="State Place order"]').click();
  await page.getByLabel('API_KEY').check();
  await page.getByRole('button', { name: 'JSON' }).click();
  expect(JSON.parse(await page.getByRole('dialog').getByLabel('JSON', { exact: true }).inputValue()).taskDefinitions[1].states[0].scriptDefinition.secrets).toEqual(['API_KEY']);
});

test('a workflow is shared after it was published', async ({ page }) => {
  const shared = { ...DEFINITIONS[0], authorizations: [{ username: 'bob', authorization: 'WORKFLOW_DEFINITION_VIEWER' }] };
  const sent = await fakeOrka(page, { ...FULL, '/api/definition/workflowdefinitions': { workflowDefinitions: [shared, ...DEFINITIONS.slice(1)] }, '/api/definition/workflowdefinitions/d1/access': shared });
  await page.goto('/workflows/d1');
  await page.getByRole('button', { name: 'Share (1)' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByLabel('Username')).toHaveValue('bob');
  await dialog.getByRole('button', { name: 'Add person' }).click();
  await dialog.getByLabel('Username').nth(1).fill('carol');
  await dialog.getByLabel('Role').nth(1).selectOption('Can start runs');
  await page.screenshot({ path: 'test-results/share.png' });
  await dialog.getByRole('button', { name: 'Save' }).click();
  await expect(dialog).toHaveCount(0);
  expect(sent.at(-1)!.body.authorizations).toEqual([{ username: 'bob', authorization: 'WORKFLOW_DEFINITION_VIEWER' }, { username: 'carol', authorization: 'WORKFLOW_DEFINITION_CONFIGURATOR' }]);
});

test('versions say what changed in them', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/workflows/d1?tab=versions');
  await expect(page.getByRole('list', { name: 'Changes in version 2' })).toHaveText('Time limit of “Ask manager” in “Approval”');
  await page.screenshot({ path: 'test-results/versions.png' });
});

test('a token for a program is shown once and can be deleted', async ({ page }) => {
  let kept: object[] = [{ id: 'k1', name: 'Old script', expiresAt: minutesAgo(5), lastUsedAt: '' }];
  const sent = await fakeOrka(page, {
    '/api/tokens': (body: unknown) => { if (!body) return { tokens: kept }; kept = [{ id: 'k2', name: 'Nightly build', expiresAt: minutesAgo(-40_000), lastUsedAt: '' }, ...kept]; return { token: 'orka_abc123' }; },
    '/api/tokens/k1': () => { kept = kept.slice(0, 1); return {}; },
  });
  await page.goto('/settings');
  await page.getByLabel('What it is for').fill('Nightly build');
  await page.getByRole('button', { name: 'Create token' }).click();
  await expect(page.getByLabel('New token')).toHaveValue('orka_abc123');
  await expect(page.getByRole('list', { name: 'Your tokens' })).toContainText('Nightly build');
  await page.screenshot({ path: 'test-results/tokens.png', fullPage: true });
  await page.getByRole('button', { name: 'Done' }).click();
  await expect(page.getByLabel('New token')).toHaveCount(0);
  await page.getByRole('button', { name: 'Delete Old script' }).click();
  await page.getByRole('button', { name: 'Delete it' }).click();
  await expect(page.getByRole('list', { name: 'Your tokens' })).not.toContainText('Old script');
  expect(sent[0].body).toEqual({ name: 'Nightly build', days: 90 });
});
