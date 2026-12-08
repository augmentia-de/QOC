import { expect, test } from '@playwright/test';

test('renders the application shell and primary navigation', async ({ page }) => {
  await page.goto('/');

  await expect(page.locator('#root')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Chat', exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Settings', exact: true })).toBeVisible();
});

test('routes to the workflow and agent pages', async ({ page }) => {
  await page.goto('/workflows');
  await expect(page.getByRole('heading', { name: 'Workflows', level: 1 })).toBeVisible();

  await page.goto('/agents');
  await expect(page.getByRole('heading', { name: 'Agents', level: 1 })).toBeVisible();
});

test('renders settings and HITL pages', async ({ page }) => {
  await page.goto('/settings');
  await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();

  await page.goto('/hitl');
  await expect(page.getByRole('heading', { name: /HITL/ })).toBeVisible();
});

test('renders the workflow editor shell', async ({ page }) => {
  await page.goto('/editor');

  await expect(page.getByTestId('workflow-canvas')).toBeVisible();
  await expect(page.getByTestId('toolbar-save')).toBeVisible();
  await expect(page.getByRole('textbox', { name: 'Workflow-Name' })).toBeVisible();
});

test('creates and validates a workflow in the editor', async ({ page }) => {
  await page.route('**/api/workflows/**', route => {
    if (route.request().url().endsWith('/validate')) {
      return route.fulfill({ json: { valid: true, summary: 'ok', errors: [] } });
    }
    if (route.request().method() === 'PUT') {
      return route.fulfill({ json: { id: 'untitled', name: 'untitled' } });
    }
    return route.fulfill({ json: { workflows: [] } });
  });

  await page.goto('/editor');
  await page.getByTestId('toolbar-new').click();

  await expect(page.getByRole('textbox', { name: 'Workflow-Name' })).toHaveValue('untitled');
  await expect(page.locator('.react-flow__node')).toHaveCount(2);

  await page.getByTestId('toolbar-validate').click();
  await expect(page.getByText(/Workflow is valid/)).toBeVisible();

  await page.getByTestId('toolbar-save').click();
  await expect(page.getByText('Gespeichert', { exact: true })).toBeVisible();
});

test('runs a workflow from the editor overlay', async ({ page }) => {
  await page.route('**/api/workflows/run', route => route.fulfill({
    json: { result: 'ok', order: ['start', 'end'] },
  }));

  await page.goto('/editor');
  await page.getByTestId('toolbar-new').click();
  await expect(page.locator('.react-flow__node')).toHaveCount(2);
  await page.getByTestId('toolbar-run').click();

  const overlay = page.getByTestId('run-overlay');
  await expect(overlay).toBeVisible();
  await overlay.locator('textarea').fill('hello');
  await overlay.getByRole('button', { name: 'Run', exact: true }).click();

  await expect(page.getByText(/Ergebnis: ok/)).toBeVisible();
});

test('renders a mocked chat session', async ({ page }) => {
  await page.route('**/api/session', route => route.fulfill({
    json: { data: [{ id: 's1', title: 'Test', agent: 'build' }] },
  }));
  await page.route('**/api/session/s1', route => route.fulfill({
    json: { id: 's1', title: 'Test', agent: 'build' },
  }));
  await page.route('**/api/session/s1/messages**', route => route.fulfill({
    json: { data: [
      { type: 'UserMessage', text: 'hello from user' },
      { type: 'AssistantMessage', text: 'hello from assistant' },
    ] },
  }));
  await page.route('**/api/session/s1/tasks', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/processes', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/permission**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agent', route => route.fulfill({
    json: { data: [{ id: 'build', name: 'build' }] },
  }));
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));
  await page.route('**/api/event**', route => route.fulfill({
    status: 200, contentType: 'text/event-stream', body: '',
  }));

  await page.goto('/chat');

  await expect(page.getByText('hello from user')).toBeVisible();
  await expect(page.getByText('hello from assistant')).toBeVisible();
});
