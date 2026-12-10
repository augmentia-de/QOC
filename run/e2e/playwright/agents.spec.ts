import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the agents heading', async ({ page }) => {
  await open(page, '/agents');
  await expect(page.getByRole('heading', { name: 'Agents', level: 1 })).toBeVisible();
});

test('lists agents from the API', async ({ page }) => {
  await open(page, '/agents');
  await page.route('**/api/agents', (route) => route.fulfill({
    json: { agents: [{ id: 'a1', name: 'Alpha Agent', model: 'gpt-4o-mini', tools: [] }] },
  }));

  await page.reload();

  await expect(page.getByText('Alpha Agent')).toBeVisible();
});

test('agent tab is reachable from navigation', async ({ page }) => {
  await open(page, '/');
  await page.locator('nav').first().getByRole('link', { name: 'Agents', exact: true }).click();

  await expect(page).toHaveURL(/\/agents$/);
  await expect(page.getByRole('heading', { name: 'Agents', level: 1 })).toBeVisible();
});
