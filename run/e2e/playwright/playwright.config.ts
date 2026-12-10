import { defineConfig, devices } from '@playwright/test';

/**
 * UI E2E suite for the React app. The API is mocked per test, so the suite
 * needs only the Vite dev server (started automatically unless one is
 * already running on the port).
 */
export default defineConfig({
  testDir: '.',
  timeout: 30_000,
  expect: { timeout: 10_000 },
  fullyParallel: true,
  workers: 4,
  reporter: 'list',
  use: {
    baseURL: process.env.E2E_UI_URL ?? 'http://127.0.0.1:5173',
    trace: 'on-first-retry',
  },
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 5173',
    cwd: '../../../apps/reactflow',
    url: 'http://127.0.0.1:5173',
    reuseExistingServer: true,
    timeout: 120_000,
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
  ],
});
