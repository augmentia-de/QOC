import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the files toolbar', async ({ page }) => {
  await open(page, '/files');

  await expect(page.getByRole('button', { name: '↻' })).toBeVisible();
  await expect(page.getByRole('button', { name: '+' })).toBeVisible();
  await expect(page.getByText('Select a file…')).toBeVisible();
});

test('lists workspace entries', async ({ page }) => {
  await open(page, '/files');
  await page.route('**/api/files**', (route) => route.fulfill({
    json: { data: [{ name: 'notes.md', directory: false, relative: 'notes.md' }] },
  }));

  await page.reload();

  await expect(page.getByText(/notes\.md/)).toBeVisible();
});

test('shows a file preview when an entry is opened', async ({ page }) => {
  await open(page, '/files');
  await page.route('**/api/files?**', (route) => route.fulfill({
    json: { data: [{ name: 'notes.md', directory: false, relative: 'notes.md' }] },
  }));
  await page.route('**/api/file?**', (route) => route.fulfill({
    json: { data: { content: 'preview text', totalChars: 12, truncated: false } },
  }));

  await page.reload();
  await page.getByText(/notes\.md/).click();

  await expect(page.getByText('preview text')).toBeVisible();
});
