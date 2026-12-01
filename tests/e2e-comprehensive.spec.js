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

test.describe('Health & Admin', () => {
  test('GET /api/health returns ok', async () => {
    const { status, body } = await api('GET', '/api/health');
    expect(status).toBe(200);
    expect(body.status).toBe('ok');
    expect(body.role).toBe('server');
  });

  test('GET /api/admin/ping returns ok', async () => {
    const { status } = await api('GET', '/api/admin/ping');
    // May require admin role in secured mode
    expect([200, 403]).toContain(status);
  });

  test('GET /api/health (ready) returns ok', async () => {
    const { status } = await api('GET', '/api/health');
    expect(status).toBe(200);
  });

  test('GET /api/config returns config', async () => {
    const { status, body } = await api('GET', '/api/config');
    expect(status).toBe(200);
    expect(typeof body).toBe('object');
  });

  test('GET /api/location returns location', async () => {
    const { status } = await api('GET', '/api/location');
    expect(status).toBe(200);
  });
});

test.describe('Agents CRUD', () => {
  const testAgentId = 'e2e-test-agent-' + Date.now();

  test('POST /api/agents creates agent', async () => {
    const agent = {
      id: testAgentId,
      name: 'E2E Test Agent',
      version: '1.0.0',
      category: 'test',
      model: 'deepseek-v4.1-flash',
      temperature: 0.5,
      maxTokens: 1000,
      topP: 1.0,
      tools: ['read'],
      guardrailsInput: [],
      guardrailsOutput: [],
      hooks: [],
      jsonOutput: false,
      active: true,
      systemPrompt: 'Test agent for E2E.'
    };
    const { status } = await api('POST', '/api/agents', agent);
    expect(status).toBeLessThan(300);
  });

  test('GET /api/agents lists agents', async () => {
    const { status, body } = await api('GET', '/api/agents');
    expect(status).toBe(200);
    expect(Array.isArray(body.agents || body)).toBe(true);
  });

  test('GET /api/agents/{id} returns agent', async () => {
    const { status, body } = await api('GET', `/api/agents/${testAgentId}`);
    expect(status).toBe(200);
    expect(body.id || body.name).toBeTruthy();
  });

  test('PUT /api/agents/{id} updates agent', async () => {
    const agent = {
      id: testAgentId,
      name: 'E2E Test Agent Updated',
      version: '1.1.0',
      category: 'test',
      model: 'deepseek-v4.1-flash',
      temperature: 0.7,
      maxTokens: 2000,
      topP: 1.0,
      tools: ['read', 'write'],
      guardrailsInput: [],
      guardrailsOutput: [],
      hooks: [],
      jsonOutput: true,
      active: true,
      systemPrompt: 'Updated test agent.'
    };
    const { status } = await api('PUT', `/api/agents/${testAgentId}`, agent);
    expect(status).toBeLessThan(300);
  });

  test('DELETE /api/agents/{id} deletes agent', async () => {
    const { status } = await api('DELETE', `/api/agents/${testAgentId}`);
    expect(status).toBeLessThan(300);
  });

  test('GET /api/agents/{id} returns 404 after delete', async () => {
    const { status } = await api('GET', `/api/agents/${testAgentId}`);
    expect(status).toBeGreaterThanOrEqual(400);
  });
});

test.describe('Workflows CRUD', () => {
  let wfId;

  test('POST /api/workflows creates workflow', async () => {
    const { status, body } = await api('POST', '/api/workflows', { name: 'E2E Comprehensive WF' });
    expect(status).toBeLessThan(300);
    wfId = body.id;
    expect(wfId).toBeTruthy();
  });

  test('GET /api/workflows lists workflows', async () => {
    const { status, body } = await api('GET', '/api/workflows');
    expect(status).toBe(200);
    expect(Array.isArray(body.workflows)).toBe(true);
  });

  test('GET /api/workflows/{id} returns workflow', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    expect(body.id || body.name).toBeTruthy();
  });

  test('PUT /api/workflows/{id} saves workflow', async () => {
    const wf = {
      id: wfId,
      name: 'E2E Comprehensive WF',
      version: '1.0.0',
      status: 'draft',
      nodes: [
        { id: 'start', type: 'agent', position: { x: 0, y: 0 }, data: { title: 'Start', agentRef: 'build', requiresHumanApproval: false } },
        { id: 'end', type: 'end', position: { x: 300, y: 0 }, data: { title: 'Done' } }
      ],
      edges: [{ id: 'e1', source: 'start', target: 'end', type: 'default' }],
      agents: [{ id: 'build', name: 'Build', version: '1.0.0', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: [], guardrailsOutput: [], hooks: [], jsonOutput: false, active: true, systemPrompt: 'Reply briefly.' }]
    };
    const { status } = await api('PUT', `/api/workflows/${wfId}`, wf);
    expect(status).toBeLessThan(300);
  });

  test('POST /api/workflows/validate validates workflow', async () => {
    const wf = {
      id: wfId,
      name: 'E2E Comprehensive WF',
      version: '1.0.0',
      status: 'draft',
      nodes: [
        { id: 'start', type: 'agent', position: { x: 0, y: 0 }, data: { title: 'Start', agentRef: 'build' } },
        { id: 'end', type: 'end', position: { x: 300, y: 0 }, data: { title: 'Done' } }
      ],
      edges: [{ id: 'e1', source: 'start', target: 'end', type: 'default' }],
      agents: [{ id: 'build', name: 'Build', version: '1.0.0', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: [], guardrailsOutput: [], hooks: [], jsonOutput: false, active: true, systemPrompt: 'Reply briefly.' }]
    };
    const { status } = await api('POST', '/api/workflows/validate', wf);
    expect(status).toBeLessThan(400);
  });

  test('POST /api/workflows/run runs workflow', async () => {
    const wf = {
      id: wfId,
      name: 'E2E Comprehensive WF',
      version: '1.0.0',
      status: 'draft',
      nodes: [
        { id: 'start', type: 'agent', position: { x: 0, y: 0 }, data: { title: 'Start', agentRef: 'build' } },
        { id: 'end', type: 'end', position: { x: 300, y: 0 }, data: { title: 'Done' } }
      ],
      edges: [{ id: 'e1', source: 'start', target: 'end', type: 'default' }],
      agents: [{ id: 'build', name: 'Build', version: '1.0.0', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: [], guardrailsOutput: [], hooks: [], jsonOutput: false, active: true, systemPrompt: 'Reply in one sentence.' }]
    };
    const { status, body } = await api('POST', '/api/workflows/run', { workflow: wf, input: 'Say hello' });
    expect(status).toBeLessThan(400);
    expect(body.valid).toBe(true);
  });

  test('GET /api/workflows/{id}/versions lists versions', async () => {
    const { status } = await api('GET', `/api/workflows/${wfId}/versions`);
    expect(status).toBe(200);
  });

  test('DELETE /api/workflows/{id} deletes workflow', async () => {
    const { status } = await api('DELETE', `/api/workflows/${wfId}`);
    expect(status).toBeLessThan(300);
  });

  test('GET /api/workflows/{id} returns 404 after delete', async () => {
    const { status } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBeGreaterThanOrEqual(400);
  });
});

test.describe('Sessions', () => {
  let sessionId;

  test('POST /api/session creates session', async () => {
    const { status, body } = await api('POST', '/api/session', { agent: 'build', user: 'e2e-test' });
    expect(status).toBeLessThan(300);
    sessionId = body.id || body.sessionId;
    expect(sessionId).toBeTruthy();
  });

  test('GET /api/session/{id} returns session', async () => {
    const { status, body } = await api('GET', `/api/session/${sessionId}`);
    expect(status).toBe(200);
    expect(body.id || body.sessionId).toBeTruthy();
  });

  test('GET /api/session lists sessions', async () => {
    const { status } = await api('GET', '/api/session');
    expect(status).toBe(200);
  });

  test('POST /api/session/{id}/prompt sends prompt', async () => {
    const { status } = await api('POST', `/api/session/${sessionId}/prompt`, { text: 'Hello' });
    expect(status).toBeLessThan(400);
  });

  test('GET /api/session/{id}/messages returns messages', async () => {
    const { status } = await api('GET', `/api/session/${sessionId}/messages`);
    expect(status).toBeLessThan(400);
  });

  test('GET /api/session/{id}/todo returns todos', async () => {
    const { status } = await api('GET', `/api/session/${sessionId}/todo`);
    expect(status).toBeLessThan(500);
  });

  test('DELETE /api/session/{id} deletes session', async () => {
    const { status } = await api('DELETE', `/api/session/${sessionId}`);
    expect(status).toBeLessThan(300);
  });
});

test.describe('Catalog', () => {
  test('GET /api/tool returns tools', async () => {
    const { status } = await api('GET', '/api/tool');
    expect(status).toBe(200);
  });

  test('GET /api/skill returns skills', async () => {
    const { status } = await api('GET', '/api/skill');
    expect(status).toBe(200);
  });

  test('GET /api/model returns models', async () => {
    const { status } = await api('GET', '/api/model');
    expect(status).toBe(200);
  });

  test('GET /api/provider returns providers', async () => {
    const { status } = await api('GET', '/api/provider');
    expect(status).toBe(200);
  });

  test('GET /api/a2a returns a2a agents', async () => {
    const { status } = await api('GET', '/api/a2a');
    expect(status).toBe(200);
  });

  test('GET /api/integration returns integrations', async () => {
    const { status } = await api('GET', '/api/integration');
    expect(status).toBe(200);
  });

  test('GET /api/credential returns credentials', async () => {
    const { status } = await api('GET', '/api/credential');
    expect(status).toBe(200);
  });
});

test.describe('Permissions', () => {
  test('GET /api/session/{id}/permission returns permissions', async () => {
    const { body: session } = await api('POST', '/api/session', { agent: 'build', user: 'e2e-perm' });
    const sid = session.id || session.sessionId;
    const { status } = await api('GET', `/api/session/${sid}/permission`);
    expect(status).toBeLessThan(400);
    await api('DELETE', `/api/session/${sid}`);
  });
});

test.describe('Workspace Files', () => {
  test('GET /api/files lists files', async () => {
    const { status } = await api('GET', '/api/files');
    expect(status).toBe(200);
  });

  test('POST /api/file creates file', async () => {
    const { status } = await api('POST', '/api/file', { path: 'e2e-test.txt', content: 'Hello E2E' });
    expect(status).toBeLessThan(400);
  });

  test('GET /api/file reads file', async () => {
    const { status } = await api('GET', '/api/file?path=e2e-test.txt');
    expect(status).toBeLessThan(400);
  });

  test('DELETE /api/file deletes file', async () => {
    const { status } = await api('DELETE', '/api/file?path=e2e-test.txt');
    expect(status).toBeLessThan(400);
  });
});

test.describe('MCP', () => {
  test('GET /api/mcp-client/servers lists servers', async () => {
    const { status } = await api('GET', '/api/mcp-client/servers');
    expect(status).toBe(200);
  });

  test('GET /api/mcp-client/tools lists tools', async () => {
    const { status } = await api('GET', '/api/mcp-client/tools');
    expect(status).toBe(200);
  });
});

test.describe('Schema', () => {
  test('POST /api/schema/from-class generates schema', async () => {
    const { status } = await api('POST', '/api/schema/from-class', { className: 'java.lang.String' });
    expect(status).toBeLessThan(500);
  });

  test('POST /api/schema/validate validates schema', async () => {
    const { status } = await api('POST', '/api/schema/validate', {
      schema: { type: 'object', properties: { name: { type: 'string' } } },
      data: { name: 'test' }
    });
    expect(status).toBeLessThan(500);
  });
});

test.describe('A2A Agents', () => {
  test('GET /api/a2a/agents lists a2a agents', async () => {
    const { status } = await api('GET', '/api/a2a/agents');
    expect(status).toBe(200);
  });
});

test.describe('Error Handling', () => {
  test('GET /api/agents/nonexistent returns 404', async () => {
    const { status } = await api('GET', '/api/agents/nonexistent-agent-xyz');
    expect(status).toBeGreaterThanOrEqual(400);
  });

  test('GET /api/workflows/nonexistent returns 404', async () => {
    const { status } = await api('GET', '/api/workflows/nonexistent-workflow-xyz');
    expect(status).toBeGreaterThanOrEqual(400);
  });

  test('GET /api/session/nonexistent returns 404', async () => {
    const { status } = await api('GET', '/api/session/nonexistent-session-xyz');
    expect(status).toBeGreaterThanOrEqual(400);
  });

  test('POST /api/workflows/run with invalid workflow returns error', async () => {
    const { status } = await api('POST', '/api/workflows/run', { workflow: { id: 'bad', name: 'bad' }, input: 'test' });
    expect(status).toBeGreaterThanOrEqual(400);
  });

  test('POST /api/workflows/validate with invalid data returns invalid', async () => {
    const { status, body } = await api('POST', '/api/workflows/validate', { invalid: true });
    expect(status).toBe(200);
    expect(body.valid).toBe(false);
  });
});
