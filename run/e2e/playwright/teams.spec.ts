import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

const TEAM_AUTH = { teamsEnabled: true };

test('team tab and wizard are visible when the team module is enabled', async ({ page }) => {
  await open(page, '/teams', { auth: TEAM_AUTH });

  await expect(page.getByRole('heading', { name: 'Teams', level: 1 })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Team anlegen' })).toBeVisible();
});

test('team tab is hidden without the team module', async ({ page }) => {
  await open(page, '/', { auth: { teamsEnabled: false } });

  await expect(page.locator('nav').first().getByRole('link', { name: 'Teams', exact: true }))
    .toHaveCount(0);
});

test('lists existing teams', async ({ page }) => {
  await open(page, '/teams', { auth: TEAM_AUTH });
  await page.route('**/api/teams', (route) => route.fulfill({
    json: [{ id: 'team_1', name: 'Coding Team' }],
  }));

  await page.reload();

  await expect(page.getByText('Coding Team').first()).toBeVisible();
});
