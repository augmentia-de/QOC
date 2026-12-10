import { expect, test } from '@playwright/test';
import { open } from './helpers/ui';

test('renders the chat shell', async ({ page }) => {
  await open(page, '/chat');

  await expect(page.getByTestId('chat-input')).toBeVisible();
  await expect(page.getByTestId('chat-send')).toBeVisible();
  await expect(page.getByTestId('chat-interrupt')).toBeVisible();
  await expect(page.getByTestId('chat-session-select')).toBeVisible();
});

test('send stays disabled without an active session', async ({ page }) => {
  await open(page, '/chat');

  await page.getByTestId('chat-input').fill('hello');

  await expect(page.getByTestId('chat-send')).toBeDisabled();
});

test('lists sessions and sends a prompt', async ({ page }) => {
  await open(page, '/chat');
  await page.route('**/api/session', (route) => route.fulfill({
    json: { data: [{ id: 'ses_1234567890ab', title: 'Session Eins', agent: 'build' }] },
  }));

  await page.reload();
  const select = page.getByTestId('chat-session-select');
  await expect(select.getByRole('option', { name: /Session Eins/ })).toHaveCount(1);

  await select.selectOption('ses_1234567890ab');
  await page.getByTestId('chat-input').fill('Hallo');
  await expect(page.getByTestId('chat-send')).toBeEnabled();
  await page.getByTestId('chat-send').click();

  await expect(page.getByText('Testantwort')).toBeVisible();
});
