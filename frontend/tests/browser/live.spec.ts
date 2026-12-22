import type { APIRequestContext, Page } from '@playwright/test';
import { expect, test } from '@playwright/test';

/** Creates accounts and runs, so it only runs when asked to: ORKA_LIVE=1, with Orka on a throwaway database and the local mailbox. */
test.skip(!process.env.ORKA_LIVE, 'needs running services');

const MAIL = 'http://localhost:8025/api/v1';
async function newest(request: APIRequestContext, to: string, subject: RegExp): Promise<{ Subject: string; Text: string }> {
  let found: any;
  await expect.poll(async () => {
    const { messages } = await (await request.get(`${MAIL}/search?query=${encodeURIComponent(`to:${to}`)}`)).json();
    found = messages.find((m: any) => subject.test(m.Subject));
    return !!found;
  }, { timeout: 30_000 }).toBe(true);
  return (await request.get(`${MAIL}/message/${found.ID}`)).json();
}
async function join(page: Page, request: APIRequestContext, prefix: string): Promise<string> {
  const name = `${prefix}${Date.now()}`;
  await page.goto('/');
  await page.getByLabel('Email').fill(`${name}@Orka.test`);
  await page.getByRole('button', { name: 'Email me a code' }).click();
  await expect(page.getByLabel('Code', { exact: true })).toBeVisible();
  const code = (await newest(request, `${name}@orka.test`, /code/)).Subject.slice(0, 6);
  await page.getByLabel('Code', { exact: true }).fill(code === '000000' ? '000001' : '000000');
  await expect(page.getByRole('alert')).toContainText('not right');
  await page.getByLabel('Code', { exact: true }).fill(code);
  await page.getByLabel('Username').fill(name);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('heading', { name: 'Nothing is waiting for you' })).toBeVisible();
  return name;
}

test('sign in by email, try a workflow, and answer it to the end', async ({ page, request }) => {
  await join(page, request, 'ann');
  await page.goto('/builder');
  // Two required fields, which cannot be sent one at a time.
  await page.locator('.react-flow__node[aria-label="State Ask manager"]').click();
  await page.getByLabel('Must be filled in').nth(1).check();
  await page.getByRole('button', { name: 'Try it' }).click();
  const run = page.getByRole('complementary', { name: 'Run' });
  await run.getByLabel('Approve this purchase?').selectOption('true');
  await run.getByLabel('Note').fill('fine by me');
  await page.screenshot({ path: 'test-results/run.png' });
  await run.getByRole('button', { name: 'Send answer' }).click();
  await expect(run.getByRole('status').first()).toHaveText('Completed', { timeout: 25_000 });
  await expect(run.getByRole('region', { name: 'Order' })).toContainText('Ordered');
  await page.screenshot({ path: 'test-results/run-done.png' });
  // The person who answered at once does not get an email about it, but is told that it is complete.
  await page.locator('a[title="Notifications"]').first().click();
  await expect(page.getByText('"Purchase approval" is complete')).toBeVisible();
});

test('someone else is emailed, answers, and a run with nowhere to go stops and says why', async ({ browser, request }) => {
  test.setTimeout(90_000);
  const [boss, worker] = await Promise.all([browser.newPage(), browser.newPage()]);
  const [bossName, workerName] = await Promise.all([join(boss, request, 'boss'), join(worker, request, 'worker')]);
  await boss.goto('/builder');
  // Without the wire for "no", that answer leads nowhere.
  await boss.locator('.wire-label', { hasText: 'approved = no' }).click();
  await boss.keyboard.press('Delete');
  const name = `Stuck ${bossName}`;
  await boss.getByLabel('Workflow name').fill(name);
  await expect(boss.getByRole('button', { name: /to check/ })).toBeVisible();
  await boss.getByRole('button', { name: 'Publish' }).click();
  await expect(boss.getByText('Published “')).toBeVisible();
  await boss.goto('/workflows');
  await boss.getByRole('row', { name }).getByRole('button', { name: `Start ${name}` }).click();
  await boss.getByRole('dialog').getByLabel('Approval').fill(workerName);
  await boss.getByRole('dialog').getByRole('button', { name: 'Start' }).click();
  await expect(boss.getByRole('complementary', { name: 'Run' })).toContainText('Ask manager');

  // The open page notices by itself, and the email leads to the task.
  await expect(worker.getByRole('heading', { name: 'One task is waiting for you' })).toBeVisible({ timeout: 8000 });
  const link = /http:\/\/localhost:8080\/tasks\/\S+/.exec((await newest(request, `${workerName}@orka.test`, /waiting for you/)).Text)![0];
  await worker.goto(link);
  await worker.getByLabel('Approve this purchase?').selectOption('false');
  await worker.getByRole('button', { name: 'Send answer' }).click();
  await expect(worker.getByText('Your answer was sent.')).toBeVisible();

  await expect(boss.getByText('Orka stopped this run.')).toBeVisible({ timeout: 15_000 });
  await expect(boss.getByLabel('The run stopped here')).toBeVisible();
  await boss.screenshot({ path: 'test-results/live-stopped.png' });
  const mail = await newest(request, `${bossName}@orka.test`, /stopped before its end/);
  expect(mail.Text).toContain('no condition leads on from there');
  await boss.getByRole('button', { name: 'Ask again' }).click();
  await boss.getByLabel('Approve this purchase?').selectOption('true');
  await boss.getByRole('button', { name: 'Send answer' }).click();
  await expect(boss.getByRole('complementary', { name: 'Run' }).getByRole('status').first()).toHaveText('Completed', { timeout: 25_000 });
  await boss.getByRole('tab', { name: 'Timeline' }).click();
  await boss.screenshot({ path: 'test-results/live-timeline.png' });
  await boss.goto(`${boss.url().split('?')[0]}?task=Order&tab=logs`);
  await expect(boss.getByLabel('Log', { exact: true })).toBeVisible();
  await boss.screenshot({ path: 'test-results/live-log.png' });
  await boss.goto('/settings');
  await boss.getByRole('button', { name: 'Sign out' }).click();
  await expect(boss.getByRole('heading', { name: 'Sign in' })).toBeVisible();
});

test('in a loop everyone sees what the other wrote', async ({ page, request }) => {
  await join(page, request, 'loop');
  await page.getByRole('button', { name: /Draft and review/ }).click();
  await page.getByRole('button', { name: 'Try it' }).click();
  const run = page.getByRole('complementary', { name: 'Run' });
  await run.getByLabel('Your text').fill('Helo');
  await run.getByRole('button', { name: 'Send answer' }).click();
  await expect(run.getByText('Helo')).toBeVisible({ timeout: 15_000 });
  await run.getByLabel('Is it good?').selectOption('false');
  await run.getByLabel(/What should change/).fill('Spell it right');
  await run.getByRole('button', { name: 'Send answer' }).click();
  await expect(run.getByText('Spell it right')).toBeVisible({ timeout: 15_000 });
  await page.screenshot({ path: 'test-results/live-loop.png' });
  // What was written before is still there to be changed.
  await expect(run.getByLabel('Your text')).toHaveValue('Helo');
});
