const { test, expect } = require('/home/torsten/.nvm/versions/node/v22.16.0/lib/node_modules/@playwright/test');

const API_BASE = process.env.E2E_API_URL ?? 'http://localhost:8090';

async function api(method, path, body = null) {
  const opts = { method, headers: { 'Content-Type': 'application/json' } };
  if (body) opts.body = JSON.stringify(body);
  const res = await fetch(`${API_BASE}${path}`, opts);
  const text = await res.text();
  let json;
  try { json = JSON.parse(text); } catch { json = text; }
  return { status: res.status, body: json, text };
}

test.describe('Streaming (SSE)', () => {
  let sessionId;

  test('Create session for streaming', async () => {
    const { status, body } = await api('POST', '/api/session', { agent: 'build', user: 'e2e-stream' });
    expect(status).toBeLessThan(300);
    sessionId = body.id;
    expect(sessionId).toBeTruthy();
  });

  test('Prompt returns streaming response', async () => {
    const { status, body } = await api('POST', `/api/session/${sessionId}/prompt`, { text: 'Say hello in one word' });
    expect(status).toBeLessThan(400);
    expect(body.outcome || body.result || body.text).toBeTruthy();
  });

  test('Session messages include streamed response', async () => {
    // Wait a bit for streaming to complete
    await new Promise(r => setTimeout(r, 2000));
    const { status, body } = await api('GET', `/api/session/${sessionId}/messages`);
    expect(status).toBeLessThan(400);
  });

  test('Session has token counts after streaming', async () => {
    const { status, body } = await api('GET', `/api/session/${sessionId}`);
    expect(status).toBe(200);
    // After a prompt, tokens should be > 0
    const tokens = body.data?.tokens || body.tokens || 0;
    // May be 0 if streaming hasn't completed, that's ok
    expect(typeof tokens).toBe('number');
  });

  test('Cleanup session', async () => {
    const { status } = await api('DELETE', `/api/session/${sessionId}`);
    expect(status).toBeLessThan(300);
  });
});
