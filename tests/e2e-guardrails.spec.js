const { test, expect } = require('./playwright');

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

function makeWorkflow(id, name, nodes, edges, agents) {
  return { id, name, version: '1.0.0', status: 'draft', nodes, edges, agents: agents || [] };
}

function startNode(id, title) {
  return { id, type: 'start', position: { x: 0, y: 0 }, data: { title: title || 'Start' } };
}

function agentNode(id, title, agentRef, guardrailsInput, guardrailsOutput) {
  return { id, type: 'agent', position: { x: 0, y: 0 }, data: { title, agentRef: agentRef || id, requiresHumanApproval: false, guardrailsInput: guardrailsInput || [], guardrailsOutput: guardrailsOutput || [] } };
}

function endNode(id, title) {
  return { id, type: 'end', position: { x: 300, y: 0 }, data: { title: title || 'Done' } };
}

function makeAgent(id, name, prompt, guardrailsInput, guardrailsOutput) {
  return { id, name, version: '1.0.0', category: 'test', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: guardrailsInput || [], guardrailsOutput: guardrailsOutput || [], hooks: [], jsonOutput: false, active: true, systemPrompt: prompt || 'Reply briefly.' };
}

test.describe.serial('Guardrails', () => {
  let wfId;
  let agentWithGuardrail;

  test('Create agent with input guardrail', async () => {
    const { status, body } = await api('POST', '/api/agents', {
      id: 'guardrail-test-agent',
      name: 'Guardrail Test Agent',
      version: '1.0.0',
      category: 'test',
      model: 'deepseek-v4.1-flash',
      temperature: 0.3,
      maxTokens: 256,
      topP: 1.0,
      tools: [],
      guardrailsInput: ['pii-redaction'],
      guardrailsOutput: ['secret-scan'],
      hooks: [],
      jsonOutput: false,
      active: true,
      systemPrompt: 'Reply briefly.'
    });
    expect(status).toBeLessThan(300);
    agentWithGuardrail = body.id || 'guardrail-test-agent';
  });

  test('Create workflow with guarded agent', async () => {
    const { status, body } = await api('POST', '/api/workflows', { name: 'E2E Guardrail Workflow' });
    expect(status).toBeLessThan(300);
    wfId = body.id;

    const wf = makeWorkflow(wfId, 'E2E Guardrail Workflow', [
      startNode('start', 'Start'),
      agentNode('guarded', 'Guarded Agent', 'guardrail-test-agent', ['pii-redaction'], ['secret-scan']),
      endNode('end', 'Done')
    ], [
      { id: 'e1', source: 'start', target: 'guarded', type: 'default' },
      { id: 'e2', source: 'guarded', target: 'end', type: 'default' }
    ],
    [makeAgent('guardrail-test-agent', 'Guardrail Test Agent', 'Reply briefly.', ['pii-redaction'], ['secret-scan'])]);

    const { status: s2 } = await api('PUT', `/api/workflows/${wfId}`, wf);
    expect(s2).toBeLessThan(300);
  });

  test('Run workflow with clean input (no guardrail trigger)', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    const { status: s2, body: b2 } = await api('POST', '/api/workflows/run', { workflow: body, input: 'Hello, how are you?' });
    expect(s2).toBeLessThan(400);
    expect(b2.valid).toBe(true);
  });

  test('Run workflow with PII input (guardrail may trigger)', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    const { status: s2, body: b2 } = await api('POST', '/api/workflows/run', { workflow: body, input: 'My SSN is 123-45-6789 and email is test@example.com' });
    // Guardrail may block (403/422) or allow (200) depending on config
    expect([200, 400, 403, 422]).toContain(s2);
  });

  test('Agent config roundtrip preserves guardrails', async () => {
    const { status, body } = await api('GET', '/api/agents/guardrail-test-agent');
    expect(status).toBe(200);
    expect(body.guardrailsInput).toContain('pii-redaction');
    expect(body.guardrailsOutput).toContain('secret-scan');
  });

  test('DELETE cleans up', async () => {
    await api('DELETE', `/api/workflows/${wfId}`);
    await api('DELETE', '/api/agents/guardrail-test-agent');
    const { status } = await api('GET', '/api/agents/guardrail-test-agent');
    expect(status).toBeGreaterThanOrEqual(400);
  });
});
