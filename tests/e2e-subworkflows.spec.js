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

// Helper: create a simple workflow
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

function subworkflowNode(id, title, workflowRef) {
  return { id, type: 'subworkflow', position: { x: 150, y: 0 }, data: { title, workflowRef, requiresHumanApproval: false } };
}

function makeAgent(id, name, prompt) {
  return { id, name, version: '1.0.0', category: 'test', model: 'deepseek-v4.1-flash', temperature: 0.3, maxTokens: 256, topP: 1.0, tools: [], guardrailsInput: [], guardrailsOutput: [], hooks: [], jsonOutput: false, active: true, systemPrompt: prompt || 'Reply briefly.' };
}

test.describe.serial('Subworkflows', () => {
  let subWfId;
  let parentWfId;

  test('Create subworkflow', async () => {
    const { status, body } = await api('POST', '/api/workflows', { name: 'E2E Subworkflow' });
    expect(status).toBeLessThan(300);
    subWfId = body.id;
    expect(subWfId).toBeTruthy();

    const sub = makeWorkflow(subWfId, 'E2E Subworkflow', [
      startNode('start', 'Start'),
      agentNode('a1', 'Sub Agent', 'sub-agent'),
      endNode('end', 'Done')
    ], [
      { id: 'e0', source: 'start', target: 'a1', type: 'default' },
      { id: 'e1', source: 'a1', target: 'end', type: 'default' }
    ],
    [makeAgent('sub-agent', 'Sub Agent', 'Reply with: subworkflow executed')]);

    const { status: s2 } = await api('PUT', `/api/workflows/${subWfId}`, sub);
    expect(s2).toBeLessThan(300);
  });

  test('Create parent workflow with subworkflow node', async () => {
    const { status, body } = await api('POST', '/api/workflows', { name: 'E2E Parent Workflow' });
    expect(status).toBeLessThan(300);
    parentWfId = body.id;
    expect(parentWfId).toBeTruthy();

    const parent = makeWorkflow(parentWfId, 'E2E Parent Workflow', [
      startNode('start', 'Start'),
      subworkflowNode('sw', 'Sub Workflow', subWfId),
      endNode('end', 'Done')
    ], [
      { id: 'e1', source: 'start', target: 'sw', type: 'default' },
      { id: 'e2', source: 'sw', target: 'end', type: 'default' }
    ], []);

    const { status: s2 } = await api('PUT', `/api/workflows/${parentWfId}`, parent);
    expect(s2).toBeLessThan(300);
  });

  test('Run parent workflow executes subworkflow', async () => {
    const parent = makeWorkflow(parentWfId, 'E2E Parent Workflow', [
      startNode('start', 'Start'),
      subworkflowNode('sw', 'Sub Workflow', subWfId),
      endNode('end', 'Done')
    ], [
      { id: 'e1', source: 'start', target: 'sw', type: 'default' },
      { id: 'e2', source: 'sw', target: 'end', type: 'default' }
    ], []);

    const { status, body } = await api('POST', '/api/workflows/run', { workflow: parent, input: 'Run parent' });
    expect(status).toBeLessThan(400);
    expect(body.valid).toBe(true);
  });

  test('GET /api/workflows/{id} returns subworkflow', async () => {
    const { status, body } = await api('GET', `/api/workflows/${subWfId}`);
    expect(status).toBe(200);
    expect(body.id).toBe(subWfId);
  });

  test('DELETE cleans up test workflows', async () => {
    await api('DELETE', `/api/workflows/${parentWfId}`);
    await api('DELETE', `/api/workflows/${subWfId}`);
    const { status } = await api('GET', `/api/workflows/${parentWfId}`);
    expect(status).toBeGreaterThanOrEqual(400);
  });
});
