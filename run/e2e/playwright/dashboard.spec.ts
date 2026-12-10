import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the dashboard heading', async ({ page }) => {
  await open(page, '/');
  await expect(page.getByRole('heading', { name: 'Dashboard', level: 1 })).toBeVisible();
});

test('marks the dashboard tab as active', async ({ page }) => {
  await open(page, '/');
  await expect(page.locator('nav').first().getByRole('link', { name: 'Dashboard', exact: true }))
    .toHaveAttribute('aria-current', 'page');
});

test('navigates to the chat tab', async ({ page }) => {
  await open(page, '/');
  await page.locator('nav').first().getByRole('link', { name: 'Chat', exact: true }).click();

  await expect(page).toHaveURL(/\/chat$/);
  await expect(page.getByTestId('chat-input')).toBeVisible();
});
