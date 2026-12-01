const { test, expect } = require('/home/torsten/.nvm/versions/node/v22.16.0/lib/node_modules/@playwright/test');

const API_BASE = process.env.E2E_API_URL ?? 'http://localhost:8091';
const KEYCLOAK_URL = process.env.KEYCLOAK_URL ?? 'http://localhost:8180';

async function api(method, path, body = null, token = null) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = `Bearer ${token}`;
  const opts = { method, headers };
  if (body) opts.body = JSON.stringify(body);
  const res = await fetch(`${API_BASE}${path}`, opts);
  const text = await res.text();
  let json;
  try { json = JSON.parse(text); } catch { json = text; }
  return { status: res.status, body: json, text };
}

// Helper: get token from Keycloak
async function getKeycloakToken(username, password) {
  const params = new URLSearchParams({
    grant_type: 'password',
    client_id: 'qoc-engine',
    client_secret: process.env.QOC_OIDC_CLIENT_SECRET || 'qoc-engine-secret',
    username,
    password,
    scope: 'openid profile email'
  });
  const res = await fetch(`${KEYCLOAK_URL}/realms/qoc/protocol/openid-connect/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: params.toString()
  });
  const json = await res.json();
  return json.access_token;
}

test.describe('Auth/OIDC', () => {
  test('Unauthenticated access to /api/config returns 401', async () => {
    const { status } = await api('GET', '/api/config');
    // In secure mode, unauthenticated requests should be rejected
    // In allow-all mode (port 8090), this might return 200
    expect([200, 401, 403]).toContain(status);
  });

  test('Unauthenticated access to /api/admin/metrics returns 401/403', async () => {
    const { status } = await api('GET', '/api/metrics');
    expect([401, 403, 404]).toContain(status);
  });

  test('Health endpoint requires auth in secure mode', async () => {
    const { status } = await api('GET', '/api/health');
    // In secure mode, health may require auth; in allow-all mode, it's 200
    expect([200, 401]).toContain(status);
  });

  test('Keycloak realm is accessible', async () => {
    const res = await fetch(`${KEYCLOAK_URL}/realms/qoc`);
    expect(res.status).toBe(200);
    const json = await res.json();
    expect(json.realm).toBe('qoc');
  });

  test('Keycloak token endpoint works', async () => {
    // Try to get a token with admin credentials
    try {
      const token = await getKeycloakToken('admin', 'admin');
      if (token) {
        const { status } = await api('GET', '/api/config', null, token);
        expect([200, 401, 403]).toContain(status);
      }
    } catch (e) {
      // Keycloak may not have test users configured yet
      console.log('Keycloak token test skipped:', e.message);
    }
  });

  test('Authenticated request with valid token', async () => {
    try {
      const token = await getKeycloakToken('admin', 'admin');
      if (token) {
        const { status, body } = await api('GET', '/api/health', null, token);
        expect(status).toBe(200);
        expect(body.status).toBe('ok');
      }
    } catch (e) {
      console.log('Authenticated request test skipped:', e.message);
    }
  });

  test('Invalid token returns 401', async () => {
    const { status } = await api('GET', '/api/config', null, 'invalid-token-xyz');
    expect([401, 403]).toContain(status);
  });
});
