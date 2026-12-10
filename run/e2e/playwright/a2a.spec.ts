import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the A2A agents page', async ({ page }) => {
  await open(page, '/a2a');

  await expect(page.getByRole('heading', { name: 'A2A-Agents', level: 1 })).toBeVisible();
});

test('lists discovered A2A agents', async ({ page }) => {
  await open(page, '/a2a');
  await page.route('**/api/a2a/agents**', (route) => route.fulfill({
    json: { data: [{ id: 'a2a_1', name: 'Remote Agent', url: 'http://127.0.0.1:9999' }] },
  }));

  await page.reload();

  await expect(page.getByText('Remote Agent')).toBeVisible();
});

test('shows an empty state without agents', async ({ page }) => {
  await open(page, '/a2a');

  await expect(page.getByText(/keine|no .*agent|empty/i).first()).toBeVisible();
});
