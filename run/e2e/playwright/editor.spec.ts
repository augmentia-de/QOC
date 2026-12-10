import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the editor shell', async ({ page }) => {
  await open(page, '/editor');

  await expect(page.getByTestId('workflow-canvas')).toBeVisible();
  await expect(page.getByTestId('toolbar-save')).toBeVisible();
  await expect(page.getByRole('textbox', { name: 'Workflow-Name' })).toBeVisible();
});

test('creates a new start/end workflow', async ({ page }) => {
  await open(page, '/editor');

  await page.getByTestId('toolbar-new').click();

  await expect(page.getByRole('textbox', { name: 'Workflow-Name' })).toHaveValue('untitled');
  await expect(page.locator('.react-flow__node')).toHaveCount(2);
});

test('validates the workflow through the API', async ({ page }) => {
  await open(page, '/editor');
  await page.route('**/api/workflows/validate', (route) => route.fulfill({
    json: { valid: true, summary: 'ok', errors: [], warnings: [] },
  }));
  await page.getByTestId('toolbar-new').click();

  await page.getByTestId('toolbar-validate').click();

  await expect(page.getByText(/Workflow is valid/)).toBeVisible();
});
