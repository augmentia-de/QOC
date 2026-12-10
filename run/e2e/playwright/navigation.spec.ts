import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

const EXPERT_TABS = ['Dashboard', 'Chat', 'Workflows', 'Editor', 'Agents', 'Testbench',
  'Runs', 'HITL', 'MCP', 'A2A', 'Dateien', 'Memory', 'LLM-Trace', 'Settings'];
const EXPERT_ONLY = ['Editor', 'Testbench', 'MCP', 'A2A', 'LLM-Trace'];
const ALWAYS = ['Dashboard', 'Chat', 'Workflows', 'Agents', 'Runs', 'HITL', 'Dateien',
  'Memory', 'Settings'];

test('expert mode shows every tab', async ({ page }) => {
  await open(page, '/', { mode: 'expert' });
  const nav = page.locator('nav').first();
  for (const label of EXPERT_TABS) {
    await expect(nav.getByRole('link', { name: label, exact: true })).toBeVisible();
  }
});

test('simple mode hides expert-only tabs', async ({ page }) => {
  await open(page, '/', { mode: 'simple' });
  const nav = page.locator('nav').first();
  for (const label of ALWAYS) {
    await expect(nav.getByRole('link', { name: label, exact: true })).toBeVisible();
  }
  for (const label of EXPERT_ONLY) {
    await expect(nav.getByRole('link', { name: label, exact: true })).toHaveCount(0);
  }
});

test('mode toggle persists the choice', async ({ page }) => {
  await open(page, '/', { mode: 'simple' });
  await page.getByRole('button', { name: 'Experte' }).click();

  await expect(page.getByRole('link', { name: 'Editor', exact: true })).toBeVisible();
  await expect.poll(() => page.evaluate(() => localStorage.getItem('qoc.uiMode')))
    .toBe('expert');
});
