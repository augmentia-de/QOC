import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the LLM trace page', async ({ page }) => {
  await open(page, '/llm-trace');

  await expect(page.getByRole('heading', { name: 'LLM-Trace', level: 1 })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Neu laden' })).toBeVisible();
});

test('shows the loaded trace text and total', async ({ page }) => {
  await open(page, '/llm-trace');
  await page.route('**/api/llm/trace**', (route) => route.fulfill({
    json: { data: 'request line\nresponse line', total: 2, hasMore: false },
  }));

  await page.reload();

  await expect(page.getByText(/request line/)).toBeVisible();
  await expect(page.getByText(/total: 2/)).toBeVisible();
});

test('empty trace renders without content', async ({ page }) => {
  await open(page, '/llm-trace');

  await expect(page.getByText(/total: 0/)).toBeVisible();
});
