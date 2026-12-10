import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the testbench heading and controls', async ({ page }) => {
  await open(page, '/testbench');

  await expect(page.getByRole('heading', { name: 'Testbench', level: 1 })).toBeVisible();
  await expect(page.getByRole('textbox').first()).toBeVisible();
});

test('runs a workflow through the testbench', async ({ page }) => {
  await open(page, '/testbench');
  await page.route('**/api/workflows/wf_demo', (route) => route.fulfill({
    json: { id: 'wf_demo', name: 'Demo', nodes: [], edges: [], agents: [] },
  }));
  await page.route('**/api/workflows/run', (route) => route.fulfill({
    json: { result: 'testbench ok', valid: true, order: ['start', 'end'] },
  }));

  await page.getByRole('textbox').first().fill('wf_demo');
  await page.getByRole('button', { name: /Run|Ausführen/i }).first().click();

  await expect(page.getByText(/testbench ok/)).toBeVisible();
});
