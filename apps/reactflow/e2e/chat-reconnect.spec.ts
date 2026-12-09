import { expect, test } from '@playwright/test';

const SESSION = {
  id: 's1',
  title: 'Reconnect',
  agent: 'build',
  directory: '/tmp/workspace',
  created: '2026-12-09T10:00:00Z',
};

test('keeps the session and reconciles the answer after returning from HITL', async ({ page }) => {
  let messages: Array<{ type: string; text: string; tools?: unknown[] }> = [
    { type: 'UserMessage', text: 'Bitte prüfen' },
  ];

  await page.route('**/config.js', route => route.fulfill({
    status: 200,
    contentType: 'application/javascript',
    body: 'window.QOC_AUTH = {};',
  }));
  await page.route('**/api/session', route => route.fulfill({ json: { data: [SESSION] } }));
  await page.route('**/api/session/s1', route => route.fulfill({ json: SESSION }));
  await page.route('**/api/session/s1/messages**', route => route.fulfill({ json: { data: messages } }));
  await page.route('**/api/session/s1/tasks', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/processes', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s*/permission**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agent', route => route.fulfill({ json: { data: [{ id: 'build', name: 'build' }] } }));
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));
  // The live stream stays empty: the missed events can only be recovered by
  // reloading the persisted history after the reconnect.
  await page.route('**/api/event**', route => route.fulfill({
    status: 200, contentType: 'text/event-stream', body: '',
  }));
  await page.route('**/api/hitl/**', route => route.fulfill({ json: { data: [] } }));

  await page.goto('/chat');
  await expect(page.getByText('Bitte prüfen')).toBeVisible();
  await expect(page.locator('[data-testid="chat-session-select"]')).toHaveValue('s1');

  // Leave the chat for the HITL page; the turn finishes in the background.
  await page.goto('/hitl');
  await page.goto('/chat');
  await expect(page.locator('[data-testid="chat-session-select"]')).toHaveValue('s1');

  // Arrives after the remount and without any SSE event.
  messages = [...messages, { type: 'AssistantMessage', text: 'Fertige Antwort', tools: [] }];
  await expect(page.getByText('Fertige Antwort')).toBeVisible({ timeout: 10000 });
});
