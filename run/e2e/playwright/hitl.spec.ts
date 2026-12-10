import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the HITL heading', async ({ page }) => {
  await open(page, '/hitl');

  await expect(page.getByRole('heading', { name: /HITL/ })).toBeVisible();
});

test('shows an empty task list', async ({ page }) => {
  await open(page, '/hitl');

  await expect(page.getByText(/keine|no .*task|0/i).first()).toBeVisible();
});

test('HITL tab is reachable from navigation', async ({ page }) => {
  await open(page, '/');
  await page.locator('nav').first().getByRole('link', { name: /HITL/ }).click();

  await expect(page).toHaveURL(/\/hitl$/);
  await expect(page.getByRole('heading', { name: /HITL/ })).toBeVisible();
});
