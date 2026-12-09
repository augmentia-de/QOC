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

function hitlWorkflow(id, title) {
  return {
    id,
    name: `E2E HITL ${id}`,
    version: '1.0.0',
    status: 'draft',
    nodes: [
      { id: 'start', type: 'start', position: { x: 0, y: 0 }, data: { title: 'Start' } },
      {
        id: 'hitl',
        type: 'hitl',
        position: { x: 200, y: 0 },
        data: { title, assignee: 'human', input: 'Please approve this E2E gate.' },
      },
      { id: 'end', type: 'end', position: { x: 400, y: 0 }, data: { title: 'Done' } },
    ],
    edges: [
      { id: 'e-start-hitl', source: 'start', target: 'hitl', type: 'default' },
      { id: 'e-hitl-end', source: 'hitl', target: 'end', type: 'default' },
    ],
    agents: [],
  };
}

test.describe('Workflow HITL and run lifecycle', () => {
  test('pauses, lists, decides, resumes and terminates a workflow run', async () => {
    const suffix = Date.now();
    const approveId = `wf-e2e-hitl-approve-${suffix}`;
    const terminateId = `wf-e2e-hitl-terminate-${suffix}`;
    let approveRunId = '';
    let terminateRunId = '';

    try {
      await test.step('save an HITL workflow and pause its run', async () => {
        const workflow = hitlWorkflow(approveId, 'E2E Approve Gate');
        const saved = await api('PUT', `/api/workflows/${encodeURIComponent(approveId)}`, workflow);
        expect(saved.status).toBeLessThan(300);

        const run = await api('POST', '/api/workflows/run', {
          workflow,
          input: 'run the approval workflow',
        });
        expect(run.status).toBe(200);
        expect(run.body.valid).toBe(true);
        expect(run.body.finish).toBe('PAUSED');
        approveRunId = run.body.runId;
        expect(approveRunId).toBeTruthy();
      });

      await test.step('the run exposes pausedNodeId and a HITL task', async () => {
        const run = await api('GET', `/api/workflows/runs/${approveRunId}`);
        expect(run.status).toBe(200);
        expect(run.body.status).toBe('PAUSED');
        expect(run.body.pausedNodeId).toBe('hitl');
        expect(run.body.currentNodeId).toBe('start');

        const tasks = await api('GET', '/api/hitl/tasks?limit=100');
        expect(tasks.status).toBe(200);
        const task = tasks.body.tasks.find((entry) => entry.runId === approveRunId);
        expect(task).toBeTruthy();
        expect(task.nodeId).toBe('hitl');
        expect(task.title).toBe('E2E Approve Gate');
      });

      await test.step('approve resumes the run to completion', async () => {
        const decision = await api(
          'POST',
          `/api/hitl/tasks/${approveRunId}/decision`,
          { decision: 'approve', feedback: 'E2E approved' },
        );
        expect(decision.status).toBe(200);
        expect(decision.body.finish).toBe('COMPLETED');

        const run = await api('GET', `/api/workflows/runs/${approveRunId}`);
        expect(run.status).toBe(200);
        expect(run.body.status).toBe('COMPLETED');
        expect(run.body.completedNodes).toContain('hitl');
      });

      await test.step('terminate stops a paused run and blocks resume', async () => {
        const workflow = hitlWorkflow(terminateId, 'E2E Terminate Gate');
        const saved = await api('PUT', `/api/workflows/${encodeURIComponent(terminateId)}`, workflow);
        expect(saved.status).toBeLessThan(300);

        const run = await api('POST', '/api/workflows/run', {
          workflow,
          input: 'run the terminate workflow',
        });
        expect(run.status).toBe(200);
        expect(run.body.finish).toBe('PAUSED');
        terminateRunId = run.body.runId;

        const terminate = await api('POST', `/api/workflows/runs/${terminateRunId}/terminate`);
        expect(terminate.status).toBe(200);
        expect(terminate.body.terminated).toBe(true);
        expect(terminate.body.affected).toContain(terminateRunId);

        const after = await api('GET', `/api/workflows/runs/${terminateRunId}`);
        expect(after.status).toBe(200);
        expect(after.body.status).toBe('TERMINATED');
        expect(after.body.resumable).toBe(false);

        const resume = await api('POST', `/api/workflows/runs/${terminateRunId}/resume`, {
          decision: 'approve',
        });
        expect(resume.status).toBe(409);
      });

      await test.step('versions and run list expose the workflow', async () => {
        const versions = await api('GET', `/api/workflows/${encodeURIComponent(approveId)}/versions`);
        expect(versions.status).toBe(200);
        expect(versions.body.versions.length).toBeGreaterThan(0);

        const runs = await api('GET', '/api/workflows/runs?limit=100');
        expect(runs.status).toBe(200);
        expect(runs.body.runs.some((entry) => entry.runId === approveRunId)).toBe(true);
      });
    } finally {
      await api('DELETE', `/api/workflows/${encodeURIComponent(approveId)}`).catch(() => {});
      await api('DELETE', `/api/workflows/${encodeURIComponent(terminateId)}`).catch(() => {});
    }
  });

  test('node catalog exposes built-in, utility and reloadable node types', async () => {
    const catalog = await api('GET', '/api/node-types');
    expect(catalog.status).toBe(200);
    const ids = (catalog.body.data || []).map((entry) => entry.id);
    expect(ids).toEqual(expect.arrayContaining(['start', 'end', 'agent', 'hitl']));

    const reload = await api('POST', '/api/node-types/reload?mode=warn');
    expect([200, 409]).toContain(reload.status);
    expect(typeof reload.body.reloaded).toBe('boolean');
    expect(typeof reload.body.nodeTypes).toBe('number');

    if (!ids.includes('node_scheduled_trigger')) {
      test.info().annotations.push({
        type: 'feature-gap',
        description: 'node_scheduled_trigger is not advertised by this catalog',
      });
      return;
    }

    const suffix = Date.now();
    const workflowId = `wf-e2e-schedule-${suffix}`;
    const workflow = {
      id: workflowId,
      name: `E2E Scheduled Trigger ${suffix}`,
      version: '1.0.0',
      status: 'draft',
      nodes: [
        { id: 'start', type: 'start', position: { x: 0, y: 0 }, data: { title: 'Start' } },
        {
          id: 'trigger',
          type: 'node_scheduled_trigger',
          position: { x: 200, y: 0 },
          data: { title: 'Trigger', args: { at: '2020-01-01T00:00:00Z' } },
        },
        { id: 'end', type: 'end', position: { x: 400, y: 0 }, data: { title: 'Done' } },
      ],
      edges: [
        { id: 'e-start-trigger', source: 'start', target: 'trigger', type: 'default' },
        { id: 'e-trigger-end', source: 'trigger', target: 'end', type: 'default' },
      ],
      agents: [],
    };

    try {
      const saved = await api('PUT', `/api/workflows/${encodeURIComponent(workflowId)}`, workflow);
      expect(saved.status).toBeLessThan(300);
      const run = await api('POST', '/api/workflows/run', {
        workflow,
        input: 'scheduled e2e',
      });
      expect(run.status).toBe(200);
      expect(run.body.valid).toBe(true);
      expect(run.body.finish).toBe('COMPLETED');
      const detail = await api('GET', `/api/workflows/runs/${run.body.runId}`);
      expect(detail.status).toBe(200);
      expect(detail.body.nodeOutputs.trigger.status).toBe('TRIGGERED');
    } finally {
      await api('DELETE', `/api/workflows/${encodeURIComponent(workflowId)}`).catch(() => {});
    }
  });
});
