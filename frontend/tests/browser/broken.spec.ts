import { expect, test } from '@playwright/test';
import { fakeOrka } from './orka';

test('a page that breaks says so, and the menu still works', async ({ page }) => {
  // A list where the page expects text.
  await fakeOrka(page, { '/api/run/workflows': { workflowRuns: [{ id: 'r', status: 'FAILED', workflowDefinitionName: { odd: true } }] } });
  await page.goto('/runs');
  await expect(page.getByRole('alert')).toContainText('This page could not be shown');
  await page.locator('a[title="Settings"]').first().click();
  await expect(page.getByRole('heading', { level: 1, name: 'Settings' })).toBeVisible();
});
