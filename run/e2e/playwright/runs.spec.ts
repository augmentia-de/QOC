import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the runs heading and refresh controls', async ({ page }) => {
  await open(page, '/runs');

  await expect(page.getByRole('heading', { name: 'Runs', level: 1 })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Aktualisieren' })).toBeVisible();
  await expect(page.getByRole('button', { name: /Auto-Refresh/ })).toBeVisible();
});

test('shows the empty state without runs', async ({ page }) => {
  await open(page, '/runs');

  await expect(page.getByText('Keine Runs vorhanden.')).toBeVisible();
});

test('lists a run from the API', async ({ page }) => {
  await open(page, '/runs');
  await page.route('**/api/workflows/runs**', (route) => route.fulfill({
    json: { runs: [{ runId: 'run_1', status: 'COMPLETED', workflowName: 'Demo Run' }] },
  }));

  await page.reload();

  await expect(page.getByText(/run_1|Demo Run/).first()).toBeVisible();
});
