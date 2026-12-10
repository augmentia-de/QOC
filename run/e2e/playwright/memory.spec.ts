import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the memory page with the add-fact form', async ({ page }) => {
  await open(page, '/memory');

  await expect(page.getByRole('heading', { name: 'Memory', level: 1 })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Add fact' })).toBeVisible();
  await expect(page.getByRole('heading', { name: /Import/ })).toBeVisible();
});

test('lists stored facts', async ({ page }) => {
  await open(page, '/memory');
  await page.route('**/api/memory/facts**', (route) => route.fulfill({
    json: { data: [{ id: 'fact_1', entity: 'Quarkus', relation: 'version', value: '3.40' }] },
  }));

  await page.reload();

  await expect(page.getByText('Quarkus').first()).toBeVisible();
});

test('empty state without facts', async ({ page }) => {
  await open(page, '/memory');

  await expect(page.getByRole('heading', { name: 'Memory', level: 1 })).toBeVisible();
  // The import textarea keeps its example; no fact rows are rendered.
  await expect(page.locator('textarea').first()).toHaveValue(/- Quarkus: version = 3.40/);
});
