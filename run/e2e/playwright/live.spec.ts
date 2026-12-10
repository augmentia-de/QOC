import { expect, test } from '@playwright/test';
import { LIVE_MODE, boot } from './helpers/ui';

/**
 * Opt-in suite against a real backend and a real LLM.
 *
 * Prerequisites:
 *   - QOC host on http://localhost:8090 (Vite proxies /api there)
 *   - real provider configured: OPENAI_API_KEY, optionally OPENAI_BASE_URL
 *     and OPENAI_MODEL
 *   - run with `E2E_LIVE=1`
 *
 * The deterministic suite stays fully mocked; this file is the only place
 * that talks to a real model.
 */
test.describe('Live LLM', () => {
  test.skip(!LIVE_MODE, 'set E2E_LIVE=1 (and run a QOC host with a real provider) to enable');

  test('chat prompt returns a real model answer', async ({ page }) => {
    await boot(page);
    // Create the session before the chat page mounts, so the session select
    // already contains it.
    const sessionResponse = await page.request.post('http://localhost:8090/api/session', { data: {} });
    expect(sessionResponse.ok()).toBeTruthy();
    const session = await sessionResponse.json() as { id: string };

    await page.goto('/chat');
    await page.getByTestId('chat-session-select').selectOption(session.id);
    await page.getByTestId('chat-input').fill('Antworte mit genau einem kurzen Satz: Was ist 2+2?');
    await page.getByTestId('chat-send').click();

    await expect(page.getByTestId('chat-input')).toBeEnabled({ timeout: 90_000 });
    // The projection is written asynchronously; poll until the assistant
    // message is durable instead of reading once.
    await expect.poll(async () => {
      const messages = await page.request.get(
        `http://localhost:8090/api/session/${session.id}/messages`);
      return messages.ok() ? await messages.text() : '';
    }, { timeout: 90_000 }).toContain('AssistantMessage');
  });

  test('workflow agent node runs with the real model', async ({ page }) => {
    await boot(page);
    await page.goto('/editor');

    const definition = {
      id: 'wf-live-' + Date.now(),
      name: 'wf-live',
      version: '1.0.0',
      status: 'draft',
      nodes: [
        { id: 'start', type: 'start', position: { x: 0, y: 0 }, data: { title: 'Start' } },
        { id: 'agent', type: 'agent', position: { x: 200, y: 0 },
          data: { title: 'Agent', agentRef: 'build', requiresHumanApproval: false } },
        { id: 'end', type: 'end', position: { x: 400, y: 0 }, data: { title: 'End' } },
      ],
      edges: [
        { id: 'e1', source: 'start', target: 'agent', type: 'default' },
        { id: 'e2', source: 'agent', target: 'end', type: 'default' },
      ],
      agents: [],
    };
    const run = await page.request.post('http://localhost:8090/api/workflows/run', {
      data: { workflow: definition, input: 'Sage kurz hallo.' },
    });

    expect(run.ok()).toBeTruthy();
    const body = await run.text();
    expect(body).not.toContain('"valid":false');
  });
});
