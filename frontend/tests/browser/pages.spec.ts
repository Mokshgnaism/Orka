import type { Page } from '@playwright/test';
import { approvalExample } from '../../src/examples';
import { toSource } from '../../src/model/source';
import { ANN, expect, fakeOrka, test } from './orka';

const minutesAgo = (n: number) => new Date(Date.now() - n * 60_000).toISOString();
const REASON = 'Task "Approval" stopped at "Ask manager": no condition leads on from there.';
const RUNS = [
  { id: 'r1', workflowDefinitionId: 'd1', workflowDefinitionName: 'Purchase approval', status: 'RUNNING', startedBy: 'ann', startedAt: minutesAgo(5), numberOfTasks: 2 },
  { id: 'r2', workflowDefinitionId: 'd1', workflowDefinitionName: 'Purchase approval', status: 'FAILED', statusReason: REASON, startedBy: 'bob', startedAt: minutesAgo(90), completedAt: minutesAgo(80), numberOfTasks: 2 },
  { id: 'r3', workflowDefinitionId: 'd1', workflowDefinitionName: 'Onboarding', status: 'COMPLETED', startedBy: 'ann', startedAt: minutesAgo(3000), completedAt: minutesAgo(2990), numberOfTasks: 4 },
];
const WAITING = {
  id: 't1', taskDefinitionName: 'Approval', currentStateDefinitionName: 'Ask manager', currentInternalState: 'WAITING_FOR_INPUT', status: 'RUNNING', startedAt: minutesAgo(5),
  workflowRunId: 'r1', workflowDefinitionName: 'Purchase approval', workflowRunStatus: 'RUNNING', waitingForYou: true, waitingSince: minutesAgo(5),
};
const ORDER = { id: 't2', taskDefinitionName: 'Order', status: 'READY', workflowRunId: 'r1', workflowDefinitionName: 'Purchase approval', workflowRunStatus: 'RUNNING' };
const RETRIED = { ...ORDER, id: 't3', taskDefinitionName: 'Send invoice', currentStateDefinitionName: 'Send', status: 'RUNNING', retryCount: 2, startedAt: minutesAgo(9) };
const doc = approvalExample();
const STATE = { stateRunId: 's1', inputSchema: doc.states[0].inputSchema, inputValue: { amount: 120, note: 'from the form before' } };
const NOTES = { unread: 1, notifications: [{ id: 'n1', kind: 'TASK_WAITING', title: '"Approval" is waiting for you', message: 'Step "Ask manager" of "Purchase approval"', link: '/tasks/t1', createdAt: minutesAgo(5), read: false }] };
const FULL = {
  '/api/run/workflows': { workflowRuns: RUNS }, '/api/run/tasks': { taskRuns: [WAITING, ORDER, RETRIED] }, '/api/notifications': NOTES,
  '/api/definition/workflowdefinitions': { workflowDefinitions: [{ id: 'd1', name: 'Purchase approval', version: 2, createdBy: 'ann', createdAt: minutesAgo(200), openable: true, numberOfTasks: 2, taskNames: ['Approval', 'Order'] }, { id: 'd0', name: 'Old one', version: 1, createdBy: 'bob', numberOfTasks: 1, taskNames: ['T'] }] },
  '/api/definition/workflowdefinitions/d1': { source: JSON.stringify(toSource(doc)) },
  '/api/run/workflow/r1': { workflowRun: RUNS[0], taskRuns: [{ taskRun: WAITING, currentStateRun: STATE }, { taskRun: ORDER }] },
  '/api/run/workflow/r2': { workflowRun: RUNS[1], taskRuns: [{ taskRun: { ...WAITING, waitingForYou: false, waitingSince: '', workflowRunStatus: 'FAILED' }, currentStateRun: STATE }, { taskRun: ORDER }] },
  '/api/run/task/t1': { taskRun: WAITING, currentStateRun: STATE },
};
const menu = (page: Page, name: string) => page.getByRole('navigation', { name: 'Main', exact: true }).getByRole('link', { name });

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
  await expect(menu(page, 'Tasks')).toContainText('1');
  await page.screenshot({ path: 'test-results/dashboard.png', fullPage: true });
  for (const [link, heading] of [['Tasks', 'Tasks'], ['Workflow runs', 'Workflow runs'], ['Workflows', 'Workflows'], ['Task definitions', 'Task definitions'], ['Notifications', 'Notifications'], ['Settings', 'Settings']]) {
    await page.getByRole('navigation', { name: 'Main', exact: true }).getByRole('link', { name: link, exact: true }).or(menu(page, link)).first().click();
    await expect(page.getByRole('heading', { level: 1, name: heading, exact: true })).toBeVisible();
    await page.waitForTimeout(150);
    await page.screenshot({ path: `test-results/page-${link.toLowerCase().replace(' ', '-')}.png` });
  }
  await menu(page, 'Builder').click();
  await expect(page.getByRole('navigation', { name: 'Things to add' })).toBeVisible();
  await page.screenshot({ path: 'test-results/page-builder.png' });
  await page.goBack();
  await expect(page.getByRole('heading', { level: 1, name: 'Settings' })).toBeVisible();
});

test('runs are filtered and searched, and the address keeps it', async ({ page }) => {
  await fakeOrka(page, FULL);
  await page.goto('/runs');
  const rows = page.locator('tbody tr');
  await expect(rows).toHaveCount(3);
  await page.getByRole('radio', { name: 'Stopped or failed' }).click();
  await expect(rows).toHaveCount(1);
  await page.reload();
  await expect(rows).toHaveCount(1);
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
    await expect(page.getByText('amount')).toBeVisible();
    await page.screenshot({ path: 'test-results/phone-task.png' });
    await page.getByLabel('Approve this purchase?').selectOption('false');
    await page.getByRole('button', { name: 'Send answer' }).click();
    await expect(page.getByText('Your answer was sent.')).toBeVisible();
    expect(sent[0].body.inputVal.approved).toBe(false);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  });
});

test('opening and starting a published workflow', async ({ page }) => {
  const sent = await fakeOrka(page, { ...FULL, '/api/run/startWorkflow': { id: 'r1' } });
  await page.goto('/workflows');
  await expect(page.getByRole('listitem', { name: 'Old one' }).getByRole('button', { name: 'Open' })).toBeDisabled();
  const item = page.getByRole('listitem', { name: 'Purchase approval' });
  await item.getByRole('button', { name: 'Start' }).click();
  await page.getByRole('dialog').getByLabel('Approval').fill('bob, carol');
  await page.getByRole('dialog').getByRole('button', { name: 'Start' }).click();
  await expect(page).toHaveURL(/\/runs\/r1$/);
  expect(sent.find((r) => r.path.endsWith('startWorkflow'))!.body.taskRunAuthorization[0]).toEqual({ name: 'Approval', taskRunAuthorizations: [{ username: 'bob', authRole: 'TASK_RUN_ASSIGNEE' }, { username: 'carol', authRole: 'TASK_RUN_ASSIGNEE' }] });
  await page.goto('/workflows');
  await item.getByRole('button', { name: 'Open' }).click();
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
