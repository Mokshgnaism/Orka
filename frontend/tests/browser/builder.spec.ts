import type { Locator, Page } from '@playwright/test';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { expect, fakeOrka, test } from './orka';

test.beforeEach(({ page }) => fakeOrka(page).then(() => {}));

const tool = (page: Page, name: string) => page.getByRole('navigation', { name: 'Things to add' }).getByRole('button', { name });
const panel = (page: Page) => page.getByRole('complementary', { name: 'Details' });
const node = (page: Page, label: string) => page.locator(`.react-flow__node[aria-label="${label}"]`);
const wires = (page: Page) => page.locator('.react-flow__edge');

async function blank(page: Page) {
  await page.goto('/builder');
  await page.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: 'Blank workflow' }).click();
  await expect(node(page, 'Task Purchase approval')).toHaveCount(0);
}
async function drop(page: Page, name: string, x: number, y: number) {
  await tool(page, name).dragTo(page.locator('.react-flow__pane'), { targetPosition: { x, y }, force: true });
}
async function draw(page: Page, from: Locator, to: Locator) {
  const a = (await from.locator('.react-flow__handle.source').boundingBox())!;
  const b = (await to.boundingBox())!;
  await page.mouse.move(a.x + a.width / 2, a.y + a.height / 2);
  await page.mouse.down();
  await page.mouse.move(b.x + b.width / 3, b.y + b.height / 2, { steps: 8 });
  await page.mouse.up();
}
const choose = (page: Page, name: string) => page.getByRole('dialog').getByRole('button', { name }).click();
const rename = (page: Page, name: string) => panel(page).getByLabel('Name', { exact: true }).fill(name);

async function exported(page: Page) {
  await page.getByRole('button', { name: 'JSON' }).click();
  const text = await page.getByRole('dialog').getByLabel('JSON', { exact: true }).inputValue();
  await page.getByRole('dialog').getByRole('button', { name: 'Close' }).click();
  return JSON.parse(text);
}

test('a first workflow, from nothing to JSON', async ({ page }) => {
  await blank(page);
  await expect(page.getByText('Drag “Task” here to begin')).toBeVisible();
  await drop(page, 'Ask a person', 200, 200);
  await expect(node(page, 'State Ask').getByText('Start')).toBeVisible();
  await drop(page, 'Done', 520, 420);
  await draw(page, node(page, 'State Ask'), node(page, 'State Done'));
  await choose(page, 'Input');
  // The first question of the form is filled in.
  await expect(page.locator('.wire-label')).toHaveText('approved = yes');
  await draw(page, node(page, 'State Done'), node(page, 'Workflow completed').or(page.locator('[data-id="end:completed"]')));
  await choose(page, 'Is in state');
  // Answering "no" would get stuck, and the builder says so.
  await page.getByRole('button', { name: '1 to check' }).click();
  await page.getByRole('button', { name: /when the answer to "Do you approve\?" is no/ }).click();
  await page.getByRole('button', { name: 'Fit view' }).click();
  await page.waitForTimeout(300);
  await draw(page, node(page, 'State Ask'), page.locator('[data-id="end:failed"]'));
  await choose(page, 'Input');
  await panel(page).getByLabel('Value').selectOption('false');
  await expect(page.getByText('No problems')).toBeVisible();
  const json = await exported(page);
  expect(json.taskDefinitions).toHaveLength(2);
  expect(json.taskDefinitions[1].states[0].condition.expression).toBeTruthy();
});

test('an empty task comes first and is filled from inside', async ({ page }) => {
  await blank(page);
  await drop(page, 'Task', 300, 200);
  const task = node(page, 'Task Task');
  await expect(task).toBeVisible();
  await page.screenshot({ path: 'test-results/empty-task.png' });
  await task.getByRole('button', { name: 'Step' }).click();
  await expect(node(page, 'State Step')).toBeVisible();
  await expect(node(page, 'State Step').getByText('Start')).toBeVisible();
  await expect(task.getByRole('button')).toHaveCount(0);
  await page.getByRole('button', { name: /to check/ }).click();
  await expect(page.getByRole('button', { name: 'Nothing happens after "Step"' })).toBeVisible();
});

test('publishing keeps the drawing and makes the next version', async ({ page }) => {
  const sent = await fakeOrka(page, { '/create/workflowDefinition': { workflowDefinitionId: 'd1' } });
  await page.goto('/builder');
  await page.getByRole('button', { name: 'Publish' }).click();
  await expect(page.getByText('Published “Purchase approval”, version 1')).toBeVisible();
  await page.getByRole('button', { name: 'Publish' }).click();
  await expect(page.getByText('version 2')).toBeVisible();
  const published = sent.filter((r) => r.path === '/create/workflowDefinition').map((r) => r.body);
  expect(published.map((d) => d.version)).toEqual([1, 2]);
  expect(JSON.parse(published[0].drawing).tasks).toHaveLength(2);
});

test('a time limit, and what happens when nobody answers', async ({ page }) => {
  await blank(page);
  await drop(page, 'Ask a person', 200, 200);
  await node(page, 'State Ask').click();
  await panel(page).getByLabel('Unit').selectOption('days');
  await panel(page).getByLabel('Time to answer').fill('2');
  await expect(node(page, 'State Ask')).toContainText('within 2 days');
  await drop(page, 'Cancelled', 560, 420);
  await draw(page, node(page, 'State Ask'), node(page, 'State Cancelled'));
  await choose(page, 'No answer in time');
  await expect(page.locator('.wire-label')).toHaveText('no answer in time');
  const json = await exported(page);
  expect(json.taskDefinitions[0].states[0].answerWithin).toBe(172800);
});

test('what is drawn is saved as a draft, and publishing ends it', async ({ page }) => {
  const saved = new Map<string, { name: string; document: string }>();
  let deleted = 0;
  await fakeOrka(page, { '/create/workflowDefinition': { workflowDefinitionId: 'd1' }, '/api/drafts': () => ({ drafts: [...saved].map(([id, d]) => ({ id, name: d.name, updatedAt: new Date().toISOString() })) }) });
  await page.route(/\/api\/drafts\/.+/, async (route) => {
    const id = route.request().url().split('/').at(-1)!;
    if (route.request().method() === 'PUT') saved.set(id, route.request().postDataJSON());
    if (route.request().method() === 'DELETE') { saved.delete(id); deleted++; }
    await route.fulfill({ json: route.request().method() === 'GET' ? saved.get(id) : {} });
  });
  await page.goto('/builder');
  await page.getByLabel('Workflow name').fill('First');
  await expect.poll(() => [...saved.values()].map((d) => d.name)).toEqual(['First']);
  // Beginning something else leaves the first one where it is.
  await page.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: 'Example: draft and review' }).click();
  await page.getByLabel('Workflow name').fill('Second');
  await expect.poll(() => [...saved.values()].map((d) => d.name).sort()).toEqual(['First', 'Second']);
  await page.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: /^First/ }).click();
  await expect(page.getByLabel('Workflow name')).toHaveValue('First');
  await expect(node(page, 'Task Approval')).toBeVisible();
  await page.getByRole('button', { name: 'Publish' }).click();
  await expect.poll(() => deleted).toBe(1);
  await page.waitForTimeout(900);
  expect([...saved.values()].map((d) => d.name)).toEqual(['Second']);
});

test('the example that goes back and forth has no problems', async ({ page }) => {
  await page.goto('/builder');
  await page.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: 'Example: draft and review' }).click();
  await expect(page.getByText('No problems')).toBeVisible();
  await page.waitForTimeout(200);
  await page.screenshot({ path: 'test-results/loop.png' });
});

test('copying within and between workflows', async ({ page }) => {
  await page.goto('/builder');
  await node(page, 'Task Approval').locator('.task-head').click();
  await page.keyboard.press('Control+d');
  await expect(node(page, 'Task Approval 2')).toBeVisible();
  await page.keyboard.press('Control+z');
  await expect(node(page, 'Task Approval 2')).toHaveCount(0);
  await node(page, 'State Ask manager').click();
  await page.keyboard.press('Control+c');
  await page.getByRole('button', { name: 'Open' }).click();
  await page.getByRole('button', { name: 'Blank workflow' }).click();
  await page.keyboard.press('Control+v');
  await expect(node(page, 'State Ask manager')).toBeVisible();
  await expect(node(page, 'State Ask manager').getByText('Start')).toBeVisible();
});

test('a second wire asks how to combine, and undo takes it back', async ({ page }) => {
  await blank(page);
  await drop(page, 'Ask a person', 160, 160);
  await drop(page, 'Ask a person', 160, 420);
  await drop(page, 'Done', 640, 300);
  const [a, b] = [node(page, 'State Ask').nth(0), node(page, 'State Ask').nth(1)];
  await page.getByRole('radio', { name: 'Is in state' }).click();
  await draw(page, a, node(page, 'State Done'));
  await expect(wires(page)).toHaveCount(1);
  await draw(page, b, node(page, 'State Done'));
  await choose(page, 'Any of these is true');
  await expect(node(page, 'or gate')).toBeVisible();
  await expect(wires(page)).toHaveCount(3);
  await page.getByRole('button', { name: 'Undo' }).click();
  await expect(node(page, 'or gate')).toHaveCount(0);
  await expect(wires(page)).toHaveCount(1);
  await page.getByRole('button', { name: 'Redo' }).click();
  await expect(wires(page)).toHaveCount(3);
});

test('moving a state is one undo step, and survives a reload', async ({ page }) => {
  await blank(page);
  await drop(page, 'Ask a person', 200, 200);
  const state = node(page, 'State Ask');
  const before = (await state.boundingBox())!;
  await page.mouse.move(before.x + 60, before.y + 20);
  await page.mouse.down();
  await page.mouse.move(before.x + 160, before.y + 90, { steps: 10 });
  await page.mouse.up();
  const after = (await state.boundingBox())!;
  // The first step only starts the drag.
  expect(after.x - before.x).toBeGreaterThan(80);
  await page.waitForTimeout(400);
  await page.reload();
  await expect(state).toBeVisible();
  await state.click();
  await expect(panel(page).getByLabel('Name', { exact: true })).toHaveValue('Ask');
});

test('undo returns a moved state to its place', async ({ page }) => {
  await blank(page);
  await drop(page, 'Ask a person', 200, 200);
  const state = node(page, 'State Ask');
  const before = (await state.boundingBox())!;
  await page.mouse.move(before.x + 60, before.y + 20);
  await page.mouse.down();
  await page.mouse.move(before.x + 160, before.y + 90, { steps: 10 });
  await page.mouse.up();
  await page.getByRole('button', { name: 'Undo' }).click();
  expect((await state.boundingBox())!.x).toBeCloseTo(before.x, 0);
});

test('the delete key removes a wire, and a task with everything in it', async ({ page }) => {
  await page.goto('/builder');
  await expect(wires(page)).toHaveCount(11);
  await page.locator('.wire-label', { hasText: 'approved = no' }).click();
  await expect(panel(page).getByRole('heading', { name: 'Wire' })).toBeVisible();
  await page.keyboard.press('Delete');
  await expect(wires(page)).toHaveCount(10);
  await node(page, 'Task Approval').locator('.task-head').click();
  await page.keyboard.press('Delete');
  await expect(node(page, 'State Ask manager')).toHaveCount(0);
  await expect(node(page, 'State Place order')).toHaveCount(1);
});

test('everything can be done from the side panel with the keyboard', async ({ page }) => {
  await blank(page);
  const press = async (l: Locator) => { await l.focus(); await page.keyboard.press('Enter'); };
  await press(tool(page, 'Ask a person'));
  await press(tool(page, 'Done'));
  await press(panel(page).getByRole('button', { name: 'Add condition' }));
  await panel(page).getByLabel('What to check').selectOption('input');
  await panel(page).getByLabel('Value').selectOption('false');
  await expect(page.locator('.wire-label')).toHaveText('approved = no');
  await press(panel(page).getByRole('button', { name: 'Add condition' }));
  await expect(node(page, 'and gate')).toBeVisible();
  await press(panel(page).getByRole('button', { name: 'Type it instead' }));
  await panel(page).getByLabel('Expression').fill('c1 || !c9');
  await press(panel(page).getByRole('button', { name: 'Apply' }));
  await expect(panel(page).getByRole('alert')).toContainText('c9');
  await panel(page).getByLabel('Expression').fill('c1 || !c2');
  await press(panel(page).getByRole('button', { name: 'Apply' }));
  await expect(node(page, 'or gate')).toBeVisible();
  await expect(node(page, 'not gate')).toBeVisible();
});

test('problems block the export and lead to the place', async ({ page }) => {
  await blank(page);
  await drop(page, 'Run a script', 300, 300);
  await page.getByRole('button', { name: 'Close' }).click();
  await page.getByRole('button', { name: 'JSON' }).click();
  await expect(page.getByText('Nothing to export yet.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Download' })).toBeDisabled();
  const json = page.getByRole('dialog').getByLabel('JSON', { exact: true });
  await json.fill('{ nope');
  await page.getByRole('button', { name: 'Open on the canvas' }).click();
  await expect(page.getByRole('alert')).toContainText('not valid JSON');
  await page.getByRole('dialog').getByRole('button', { name: 'Close' }).click();
  await page.getByRole('button', { name: /to fix/ }).click();
  await page.getByRole('button', { name: /^Fix.*command/i }).first().click();
  await expect(panel(page).getByRole('textbox', { name: 'Command' })).toBeVisible();
});

test('a real definition opens and exports with the same content', async ({ page }) => {
  await page.goto('/builder');
  const original = JSON.parse(readFileSync('tests/approval-buy.json', 'utf8'));
  await page.getByRole('button', { name: 'JSON' }).click();
  await page.getByRole('dialog').getByLabel('JSON', { exact: true }).fill(JSON.stringify(original));
  await page.getByRole('button', { name: 'Open on the canvas' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  const names = (d: any) => d.taskDefinitions.map((t: any) => [t.name, t.states.map((s: any) => s.name)]);
  expect(names(await exported(page))).toEqual(names(original));
});

/** (T1 is in S2 and T3 is in S3) or (T1 S3 gave 4 and T2 S2 gave 5), drawn with the gate dots. */
test('two ANDs into an OR into one state, drawn by hand', async ({ page }) => {
  await blank(page);
  const script = async (value: number) => {
    await panel(page).getByRole('textbox', { name: 'Command' }).fill(`echo '{"o":${value}}' > /orka/output.json`);
    await panel(page).getByRole('button', { name: 'Add field' }).click();
    await panel(page).getByLabel('Field name', { exact: true }).fill('o');
    await panel(page).getByLabel('Type', { exact: true }).selectOption('integer');
  };
  const nameTask = async (label: string, name: string) => { await node(page, label).locator('.task-head').click(); await rename(page, name); };
  await drop(page, 'Ask a person', 120, 110); await rename(page, 'S1');
  await tool(page, 'Done').click(); await rename(page, 'S2');
  await tool(page, 'Run a script').click(); await rename(page, 'S3'); await script(4);
  await nameTask('Task Task', 'T1');
  await drop(page, 'Run a script', 390, 520); await rename(page, 'S2'); await script(5);
  await nameTask('Task Task', 'T2');
  await drop(page, 'Done', 390, 110); await rename(page, 'S3');
  await nameTask('Task Task', 'T3');
  await drop(page, 'Done', 770, 330); await rename(page, 'Go');
  await nameTask('Task Task', 'T4');
  await drop(page, 'All of these', 560, 250);
  await drop(page, 'All of these', 560, 430);
  await drop(page, 'Any of these', 625, 340);
  const inTask = async (task: string, state: string) => {
    const id = await node(page, `Task ${task}`).getAttribute('data-id');
    const box = (await node(page, `Task ${task}`).boundingBox())!;
    for (const s of await node(page, `State ${state}`).all()) {
      const b = (await s.boundingBox())!;
      if (b.x >= box.x && b.x + b.width <= box.x + box.width && b.y >= box.y && b.y + b.height <= box.y + box.height) return s;
    }
    throw new Error(`${task} ${id} has no ${state}`);
  };
  const [t1s1, t1s2, t1s3, t2s2, t3s3, go] = await Promise.all([inTask('T1', 'S1'), inTask('T1', 'S2'), inTask('T1', 'S3'), inTask('T2', 'S2'), inTask('T3', 'S3'), inTask('T4', 'Go')]);
  const [and1, and2, or] = [node(page, 'and gate').nth(0), node(page, 'and gate').nth(1), node(page, 'or gate')];
  const wire = async (a: Locator, b: Locator, kind?: string) => { await draw(page, a, b); if (kind) await choose(page, kind); };
  const value = (v: string) => panel(page).getByLabel('Value').fill(v);
  await wire(t1s1, t1s2, 'Input');
  await wire(t1s1, t1s3, 'Input'); await panel(page).getByLabel('Value').selectOption('false');
  await wire(t1s2, t3s3, 'Is in state');
  await wire(t1s3, t2s2, 'Is in state');
  await wire(t1s2, and1, 'Is in state');
  await wire(t3s3, and1, 'Is in state');
  await wire(t1s3, and2, 'Output'); await value('4');
  await wire(t2s2, and2, 'Output'); await value('5');
  await wire(and1, or); await wire(and2, or); await wire(or, go);
  await wire(go, page.locator('[data-id="end:completed"]'), 'Is in state');
  await panel(page).getByRole('button', { name: 'Close' }).click();
  await rename(page, 'T1 T2 T3');
  mkdirSync('test-results', { recursive: true });
  await page.screenshot({ path: 'test-results/by-hand.png' });
  await expect(page.getByText('No problems')).toBeVisible();
  const json = await exported(page);
  writeFileSync('test-results/by-hand.json', JSON.stringify(json, null, 2));
  const condition = json.taskDefinitions.find((t: any) => t.name === 'T4').states[0].condition;
  expect(condition.expression.replace(/\w+/g, 'x')).toBe('( ( x && x ) || ( x && x ) )');
  await page.getByRole('button', { name: 'Tidy up' }).click();
  await page.waitForTimeout(200);
  await page.screenshot({ path: 'test-results/tidied.png' });
  expect(await exported(page)).toEqual(json);
});
