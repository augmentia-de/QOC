import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the settings sections', async ({ page }) => {
  await open(page, '/settings');

  await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Oberfläche' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Engine-Konfiguration' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Workspace' })).toBeVisible();
});

test('changes the UI mode and persists it', async ({ page }) => {
  await open(page, '/settings', { mode: 'simple' });

  await page.getByRole('combobox').first().selectOption('expert');

  await expect.poll(() => page.evaluate(() => localStorage.getItem('qoc.uiMode')))
    .toBe('expert');
  await expect(page.getByRole('link', { name: 'Editor', exact: true })).toBeVisible();
});

test('links to the MCP server management', async ({ page }) => {
  await open(page, '/settings');

  await page.getByRole('link', { name: /MCP-Server verwalten/ }).click();

  await expect(page).toHaveURL(/\/mcp-servers$/);
  await expect(page.getByRole('heading', { name: 'MCP Servers', level: 1 })).toBeVisible();
});
