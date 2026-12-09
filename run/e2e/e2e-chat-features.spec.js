const { test, expect } = require('./playwright');

const API_BASE = process.env.E2E_API_URL ?? 'http://localhost:8090';

async function api(method, path, body = null, headers = {}) {
  const options = {
    method,
    headers: { 'Content-Type': 'application/json', ...headers },
  };
  if (body !== null && body !== undefined) options.body = JSON.stringify(body);
  const res = await fetch(`${API_BASE}${path}`, options);
  const text = await res.text();
  let parsed;
  try {
    parsed = text ? JSON.parse(text) : {};
  } catch {
    parsed = text;
  }
  return { status: res.status, body: parsed, text };
}

test.describe('Chat session features', () => {
  test('prompt, messages, title, tree, fork, todo and HITL summary', async () => {
    let sessionId = '';
    let forkedId = '';

    try {
      await test.step('create a session and run a prompt', async () => {
        const created = await api('POST', '/api/session', { agent: 'build', user: 'e2e-chat' });
        expect(created.status).toBeLessThan(300);
        sessionId = created.body.id ?? created.body.sessionId;
        expect(sessionId).toBeTruthy();

        const prompt = await api('POST', `/api/session/${sessionId}/prompt`, {
          text: 'Say hello in one short sentence.',
        });
        expect(prompt.status).toBeLessThan(400);
        expect(typeof prompt.body.text).toBe('string');
      });

      await test.step('messages contain the user and assistant turns', async () => {
        const messages = await api('GET', `/api/session/${sessionId}/messages?details=true`);
        expect(messages.status).toBe(200);
        expect(Array.isArray(messages.body.data)).toBe(true);
        expect(messages.body.data.length).toBeGreaterThanOrEqual(2);
        const types = messages.body.data.map((message) => message.type || '');
        expect(types.some((type) => type.includes('User'))).toBe(true);
        expect(types.some((type) => type.includes('Assistant'))).toBe(true);
      });

      await test.step('title, tree and todo endpoints are available', async () => {
        const title = await api('POST', `/api/session/${sessionId}/title`);
        expect(title.status).toBe(200);
        expect(typeof title.body.title).toBe('string');

        const tree = await api('GET', `/api/session/${sessionId}/tree`);
        expect(tree.status).toBe(200);
        expect(tree.body.leaf).toBeTruthy();

        const todo = await api('GET', `/api/session/${sessionId}/todo`);
        expect(todo.status).toBe(200);
      });

      await test.step('fork creates a second session at the selected boundary', async () => {
        const tree = await api('GET', `/api/session/${sessionId}/tree`);
        const fork = await api('POST', `/api/session/${sessionId}/fork`, {
          boundary: tree.body.leaf,
        });
        expect(fork.status).toBeLessThan(300);
        forkedId = fork.body.id ?? fork.body.sessionId;
        expect(forkedId).toBeTruthy();
        expect(forkedId).not.toBe(sessionId);
      });

      await test.step('HITL summary and pending permission endpoints answer', async () => {
        const summary = await api('GET', '/api/hitl/summary');
        expect(summary.status).toBe(200);
        expect(typeof summary.body.questions).toBe('number');
        expect(typeof summary.body.permissions).toBe('number');

        const permissions = await api('GET', `/api/session/${sessionId}/permission?includeChildren=true`);
        expect(permissions.status).toBe(200);
        expect(Array.isArray(permissions.body.data)).toBe(true);
      });
    } finally {
      if (forkedId) await api('DELETE', `/api/session/${forkedId}`).catch(() => {});
      if (sessionId) await api('DELETE', `/api/session/${sessionId}`).catch(() => {});
    }
  });
});
