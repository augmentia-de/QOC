import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';

const SESSION = {
  id: 's1',
  title: 'E2E Chat',
  agent: 'build',
  directory: '/tmp/workspace',
  created: '2026-12-09T10:00:00Z',
  teamId: '',
  teamName: '',
};

async function mockChat(page: Page) {
  await page.route('**/api/session', route => route.fulfill({
    json: { data: [SESSION] },
  }));
  await page.route('**/api/session/s1', route => route.fulfill({ json: SESSION }));
  await page.route('**/api/session/s1/messages**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/tasks', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/processes', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/permission**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/todo', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agent', route => route.fulfill({
    json: { data: [{ id: 'build', name: 'build' }] },
  }));
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));
  await page.route('**/api/event**', route => route.fulfill({
    status: 200, contentType: 'text/event-stream', body: '',
  }));
}

test('sends a prompt and renders the server response', async ({ page }) => {
  await mockChat(page);
  await page.route('**/api/session/s1/prompt', route => route.fulfill({
    json: { text: 'Antwort vom Server', finish: 'stop' },
  }));

  await page.goto('/chat');
  await page.getByTestId('chat-input').fill('Hallo E2E');
  await page.getByTestId('chat-send').click();

  await expect(page.getByText('Hallo E2E')).toBeVisible();
  await expect(page.getByText('Antwort vom Server')).toBeVisible();
});

test('reload keeps the session agent instead of the process default', async ({ page }) => {
  await mockChat(page);
  const sessionWithAgent = { ...SESSION, agent: 'agt_skill' };
  await page.route('**/api/session', route => route.fulfill({ json: { data: [sessionWithAgent] } }));
  await page.route('**/api/session/s1', route => route.fulfill({ json: sessionWithAgent }));
  await page.route('**/api/agent', route => route.fulfill({
    json: { data: [{ id: 'agt_build', name: 'build' }, { id: 'agt_skill', name: 'skillloader' }] },
  }));
  await page.route('**/config.js', route => route.fulfill({
    status: 200,
    contentType: 'application/javascript',
    body: 'window.QOC_AUTH = { defaultAgent: "build" };',
  }));

  await page.goto('/chat');
  // The session agent wins over the configured default, also after a reload.
  await expect(page.getByTestId('chat-agent-select')).toHaveValue('agt_skill');
  await page.reload();
  await expect(page.getByTestId('chat-agent-select')).toHaveValue('agt_skill');
});

test('shows a permission request and replies with ONCE', async ({ page }) => {
  await mockChat(page);
  let releasePrompt: (() => void) | undefined;
  const promptGate = new Promise<void>(resolve => { releasePrompt = resolve; });
  await page.route('**/api/session/s1/prompt', async route => {
    await promptGate;
    await route.fulfill({ json: { text: 'fertig', finish: 'stop' } });
  });
  await page.route('**/api/session/s1/permission**', async route => {
    if (route.request().url().endsWith('/reply')) {
      return route.fulfill({ json: { ok: true } });
    }
    return route.fulfill({
      json: {
        data: [{
          id: 'perm-1',
          sessionId: 's1',
          action: 'shell',
          resources: ['ls -la'],
          message: 'E2E permission',
        }],
      },
    });
  });

  let replyBody: any = null;
  await page.route('**/api/session/s1/permission/perm-1/reply', async route => {
    replyBody = route.request().postDataJSON();
    await route.fulfill({ json: { ok: true } });
  });

  await page.goto('/chat');
  await page.getByTestId('chat-input').fill('Bitte ausführen');
  await page.getByTestId('chat-send').click();

  await expect(page.getByText('Permission required')).toBeVisible({ timeout: 10_000 });
  await page.getByRole('button', { name: 'Einmal', exact: true }).click();
  await expect.poll(() => replyBody?.reply).toBe('ONCE');
  releasePrompt?.();
});

test('renders pending questions and sends an answer', async ({ page }) => {
  await mockChat(page);
  await page.route('**/api/questions', route => route.fulfill({
    json: {
      data: [{
        id: 'q1',
        sessionId: 's1',
        questions: [{
          question: 'Welche Option?',
          options: [{ label: 'A' }, { label: 'B' }],
        }],
      }],
    },
  }));

  let replyBody: any = null;
  await page.route('**/api/session/s1/question/q1/reply', async route => {
    replyBody = route.request().postDataJSON();
    await route.fulfill({ json: { ok: true } });
  });

  await page.goto('/chat');
  await expect(page.getByText('Welche Option?')).toBeVisible();
  await page.getByRole('button', { name: 'Antworten', exact: true }).click();
  await expect.poll(() => replyBody !== null).toBe(true);
});

test('runs the compact slash command through the session API', async ({ page }) => {
  await mockChat(page);
  let compactCalls = 0;
  await page.route('**/api/session/s1/compact', route => {
    compactCalls++;
    return route.fulfill({ json: { compacted: false, reason: 'nothing to compact' } });
  });

  await page.goto('/chat');
  await page.getByTestId('chat-input').fill('/compact');
  await page.getByTestId('chat-send').click();

  await expect.poll(() => compactCalls).toBe(1);
  await expect(page.locator('.chat-msg.user').filter({ hasText: '/compact' })).toBeVisible();
});
