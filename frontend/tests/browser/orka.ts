import { expect, test as base, type Page } from '@playwright/test';

/** Every test also fails on anything the browser reports as an error or warning. */
export const test = base.extend<{ quiet: void }>({
  quiet: [async ({ page }, use) => {
    const heard: string[] = [];
    page.on('console', (m) => { if (['error', 'warning'].includes(m.type())) heard.push(m.text()); });
    page.on('pageerror', (e) => heard.push(e.message));
    await use();
    expect(heard).toEqual([]);
  }, { auto: true }],
});
export { expect };

/** Answers for the server, by path. A function gets the body that was sent. */
export type Answers = Record<string, unknown | ((body: any) => unknown)>;
export const ANN = { user: { username: 'ann', email: 'ann@orka.test', taskEmails: true } };

/** Stands in for Orka's services, so that these tests need none. Returns what was sent to it. */
export async function fakeOrka(page: Page, answers: Answers = {}): Promise<{ path: string; body: any }[]> {
  const sent: { path: string; body: any }[] = [];
  const all: Answers = { '/api/auth/session': ANN, '/api/health': { services: ['DefinitionManager', 'RunManager', 'Automata', 'ScriptExecutor', 'NotificationManager'].map((name) => ({ name, running: true, lastSeen: new Date().toISOString() })) }, '/api/run/tasks': {}, '/api/drafts': { drafts: [] }, '/api/secrets': { secrets: [] }, '/api/tokens': { tokens: [] }, '/api/users': { usernames: [] }, '/api/users/unknown': { usernames: [] }, '/api/run/workflows': {}, '/api/notifications': { unread: 0, notifications: [] }, '/api/definition/workflowdefinitions': {}, ...answers };
  await page.routeWebSocket('**/ws/notifications', () => {});
  await page.route(/\/(api|create)\//, async (route) => {
    const path = new URL(route.request().url()).pathname;
    const body = route.request().postDataJSON();
    // Listing definitions is a POST too, but changes nothing.
    if (route.request().method() !== 'GET' && !path.endsWith('/workflowdefinitions')) sent.push({ path, body });
    if (/^\/api\/drafts\/[0-9a-f-]{36}$/.test(path) && !(path in all)) { await route.fulfill({ json: {} }); return; }
    const answer = all[path];
    if (answer === undefined) throw new Error(`The test has no answer for ${path}`);
    await route.fulfill({ json: typeof answer === 'function' ? answer(body) : answer });
  });
  return sent;
}
