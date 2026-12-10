import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the workflows heading and create form', async ({ page }) => {
  await open(page, '/workflows');

  await expect(page.getByRole('heading', { name: 'Workflows', level: 1 })).toBeVisible();
  await expect(page.getByRole('textbox').first()).toBeVisible();
});

test('lists workflows from the API', async ({ page }) => {
  await open(page, '/workflows');
  // The list endpoint returns ids; the page resolves each name via GET.
  await page.route('**/api/workflows', (route) => route.fulfill({
    json: { workflows: ['wf_demo'] },
  }));
  await page.route('**/api/workflows/wf_demo', (route) => route.fulfill({
    json: { id: 'wf_demo', name: 'Demo Workflow', nodes: [], edges: [], agents: [] },
  }));

  await page.reload();

  await expect(page.getByText('Demo Workflow')).toBeVisible();
});

test('opens a workflow in the editor', async ({ page }) => {
  await open(page, '/workflows');
  await page.route('**/api/workflows', (route) => route.fulfill({
    json: { workflows: ['wf_demo'] },
  }));
  await page.route('**/api/workflows/wf_demo', (route) => route.fulfill({
    json: { id: 'wf_demo', name: 'Demo Workflow', nodes: [], edges: [], agents: [] },
  }));

  await page.reload();
  await page.getByText('Demo Workflow').first().click();

  await expect(page.getByTestId('workflow-canvas')).toBeVisible();
});
