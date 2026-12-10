import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the MCP servers page', async ({ page }) => {
  await open(page, '/mcp-servers');

  await expect(page.getByRole('heading', { name: 'MCP Servers', level: 1 })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Add Server' })).toBeVisible();
});

test('lists a configured server', async ({ page }) => {
  await open(page, '/mcp-servers');
  await page.route('**/api/mcp-client/servers', (route) => route.fulfill({
    json: { servers: [{ name: 'demo-server', status: 'CONNECTED', tools: 2 }] },
  }));

  await page.reload();

  await expect(page.getByText('demo-server')).toBeVisible();
});

test('opens the server form fields', async ({ page }) => {
  await open(page, '/mcp-servers');

  await expect(page.getByRole('textbox').first()).toBeVisible();
  await expect(page.getByRole('button', { name: /Add|Hinzufügen|Save/i }).first()).toBeVisible();
});
