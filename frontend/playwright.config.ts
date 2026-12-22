import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'tests/browser',
  timeout: 30_000,
  fullyParallel: true,
  use: { baseURL: 'http://localhost:8080', channel: 'chrome', viewport: { width: 1496, height: 860 } },
  webServer: { command: 'npm run dev', url: 'http://localhost:8080', reuseExistingServer: true },
});
