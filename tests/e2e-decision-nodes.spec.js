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

function agentNode(id, title, agentRef) {
  return { id, type: 'agent', position: { x: 0, y: 0 }, data: { title, agentRef: agentRef || id, requiresHumanApproval: false } };
}

function endNode(id, title) {
  return { id, type: 'end', position: { x: 300, y: 0 }, data: { title: title || 'Done' } };
}

function decisionNode(id, title, condition, branches, defaultTarget) {
  return {
    id, type: 'decision', position: { x: 150, y: 0 },
    data: { title, condition: condition || '', branches: branches || [], defaultTarget: defaultTarget || '' }
  };
}

function makeAgent(id, name, prompt) {
  return { id, name, version: '1.0.0', category: 'test', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: [], guardrailsOutput: [], hooks: [], jsonOutput: false, active: true, systemPrompt: prompt || 'Reply briefly.' };
}

test.describe.serial('Decision Nodes', () => {
  let wfId;

  test('Create workflow with decision node', async () => {
    const { status, body } = await api('POST', '/api/workflows', { name: 'E2E Decision Workflow' });
    expect(status).toBeLessThan(300);
    wfId = body.id;

    const wf = makeWorkflow(wfId, 'E2E Decision Workflow', [
      startNode('start', 'Start'),
      decisionNode('dec', 'Score Check', 'score >= 80', [
        { condition: 'score >= 80', target: 'high-agent' },
        { condition: 'score >= 50', target: 'medium-agent' }
      ], 'low-agent'),
      agentNode('high-agent', 'High', 'high-agent'),
      agentNode('medium-agent', 'Medium', 'medium-agent'),
      agentNode('low-agent', 'Low', 'low-agent'),
      endNode('end', 'Done')
    ], [
      { id: 'e1', source: 'start', target: 'dec', type: 'default' },
      { id: 'e2', source: 'dec', target: 'high-agent', type: 'branch', label: 'high', condition: 'score >= 80' },
      { id: 'e3', source: 'dec', target: 'medium-agent', type: 'branch', label: 'medium', condition: 'score >= 50' },
      { id: 'e4', source: 'dec', target: 'low-agent', type: 'default' },
      { id: 'e5', source: 'high-agent', target: 'end', type: 'default' },
      { id: 'e6', source: 'medium-agent', target: 'end', type: 'default' },
      { id: 'e7', source: 'low-agent', target: 'end', type: 'default' }
    ], [
      makeAgent('high-agent', 'High', 'Reply: excellent'),
      makeAgent('medium-agent', 'Medium', 'Reply: pass'),
      makeAgent('low-agent', 'Low', 'Reply: fail')
    ]);

    const { status: s2 } = await api('PUT', `/api/workflows/${wfId}`, wf);
    expect(s2).toBeLessThan(300);
  });

  test('Validate decision workflow', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    expect(body.nodes.some(n => n.type === 'decision')).toBe(true);
  });

  test('Run decision workflow with high score', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    const { status: s2, body: b2 } = await api('POST', '/api/workflows/run', { workflow: body, input: 'Score: 90' });
    expect(s2).toBeLessThan(400);
    expect(b2.valid).toBe(true);
  });

  test('Run decision workflow with medium score', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    const { status: s2, body: b2 } = await api('POST', '/api/workflows/run', { workflow: body, input: 'Score: 60' });
    expect(s2).toBeLessThan(400);
    expect(b2.valid).toBe(true);
  });

  test('Run decision workflow with low score', async () => {
    const { status, body } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBe(200);
    const { status: s2, body: b2 } = await api('POST', '/api/workflows/run', { workflow: body, input: 'Score: 30' });
    expect(s2).toBeLessThan(400);
    expect(b2.valid).toBe(true);
  });

  test('DELETE cleans up', async () => {
    await api('DELETE', `/api/workflows/${wfId}`);
    const { status } = await api('GET', `/api/workflows/${wfId}`);
    expect(status).toBeGreaterThanOrEqual(400);
  });
});
