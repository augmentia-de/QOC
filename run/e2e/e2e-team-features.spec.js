const crypto = require('crypto');
const { test, expect } = require('./playwright');

const API_BASE = process.env.E2E_API_URL ?? 'http://localhost:8090';

function idOf(value) {
  if (value == null) return '';
  if (typeof value === 'string') return value;
  return value.value ?? value.id ?? '';
}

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

function projectId() {
  return `prj_${crypto.randomBytes(32).toString('hex')}`;
}

function teamSpec(name, extra = {}) {
  return {
    projectId: projectId(),
    name,
    description: 'E2E team feature coverage',
    packId: 'coding-team',
    names: {
      lead: `${name} Lead`,
      builder: `${name} Builder`,
      reviewer: `${name} Reviewer`,
    },
    answers: { repo: 'e2e/repo' },
    policy: {
      routingMode: 'direct',
      hiringMode: 'ask',
      autoHireCapPerDay: 3,
      maxDiscussionTurns: 5,
      maxTurnsPerAgent: 2,
      maxDelegationsPerRequest: 64,
    },
    workspaceHint: '/tmp/qoc-e2e-team',
    persistAgents: false,
    ...extra,
  };
}

let teamReady = false;
let teamSkipReason = 'team module is not available';

test.beforeAll(async () => {
  try {
    const res = await api('GET', '/api/teams');
    if (res.status === 200) {
      teamReady = true;
    } else if (res.status === 404) {
      teamSkipReason = 'team module not built (start with -Pteam)';
    } else if (res.status === 409) {
      teamSkipReason = 'team module is disabled (qoc.team.enabled=false)';
    } else {
      teamSkipReason = `GET /api/teams returned ${res.status}`;
    }
  } catch (error) {
    teamSkipReason = `QOC API not reachable at ${API_BASE}: ${error.message}`;
  }
});

test.beforeEach(() => {
  test.skip(!teamReady, teamSkipReason);
});

test('team packs: preview, idempotent apply, list, read and undo', async () => {
  const prefix = `E2E Team ${Date.now()}`;
  const spec = teamSpec(prefix);
  const idempotencyKey = `e2e-team-${Date.now()}`;
  let teamId = '';
  let creationId = '';

  try {
    await test.step('preview plans the pack without errors', async () => {
      const preview = await api('POST', '/api/teams/preview', spec);
      expect(preview.status).toBe(200);
      expect(preview.body.errors).toEqual([]);
      expect(preview.body.agents).toHaveLength(3);
      expect(preview.body.requiresApproval).toBe(false);
    });

    await test.step('apply creates the team and is idempotent', async () => {
      const first = await api('POST', '/api/teams', spec, { 'Idempotency-Key': idempotencyKey });
      expect(first.status).toBe(200);
      teamId = idOf(first.body.teamId);
      creationId = idOf(first.body.creationId);
      expect(teamId).toBeTruthy();
      expect(creationId).toBeTruthy();
      expect(first.body.createdAgentIds).toHaveLength(3);

      const second = await api('POST', '/api/teams', spec, { 'Idempotency-Key': idempotencyKey });
      expect(second.status).toBe(200);
      expect(idOf(second.body.teamId)).toBe(teamId);
      expect(idOf(second.body.creationId)).toBe(creationId);
    });

    await test.step('the team is visible by project and by id', async () => {
      const list = await api('GET', `/api/teams?project=${encodeURIComponent(spec.projectId)}`);
      expect(list.status).toBe(200);
      expect(list.body.some((team) => team.id === teamId)).toBe(true);

      const one = await api('GET', `/api/teams/${teamId}`);
      expect(one.status).toBe(200);
      expect(idOf(one.body.id)).toBe(teamId);
      expect(one.body.name).toBe(spec.name);
      expect(one.body.members).toHaveLength(3);
    });

    await test.step('undo archives the team and removes unused agents', async () => {
      const undo = await api('POST', `/api/teams/${teamId}/undo?creation=${encodeURIComponent(creationId)}`);
      expect(undo.status).toBe(200);
      expect(undo.body.undone).toBe(true);

      const list = await api('GET', `/api/teams?project=${encodeURIComponent(spec.projectId)}`);
      expect(list.status).toBe(200);
      expect(list.body.some((team) => team.id === teamId)).toBe(false);
      creationId = '';
    });
  } finally {
    if (teamId && creationId) {
      await api('POST', `/api/teams/${teamId}/undo?creation=${encodeURIComponent(creationId)}`).catch(() => {});
    }
  }
});

test('team workflow node: team_apply creates a team from a graph', async () => {
  const suffix = Date.now();
  const spec = teamSpec(`E2E Team Node ${suffix}`);
  const workflowId = `wf-e2e-team-node-${suffix}`;
  let teamId = '';
  let creationId = '';

  const workflow = {
    id: workflowId,
    name: `E2E Team Node ${suffix}`,
    version: '1.0.0',
    status: 'draft',
    nodes: [
      { id: 'start', type: 'start', position: { x: 0, y: 0 }, data: { title: 'Start' } },
      {
        id: 'team_apply',
        type: 'team_apply',
        position: { x: 200, y: 0 },
        data: {
          title: 'Create team',
          args: {
            project_id: spec.projectId,
            name: spec.name,
            description: spec.description,
            pack_id: 'coding-team',
            names: spec.names,
            policy: spec.policy,
            workspace_hint: spec.workspaceHint,
            persist_agents: false,
          },
        },
      },
      { id: 'end', type: 'end', position: { x: 400, y: 0 }, data: { title: 'Done' } },
    ],
    edges: [
      { id: 'e-start-team', source: 'start', target: 'team_apply', type: 'default' },
      { id: 'e-team-end', source: 'team_apply', target: 'end', type: 'default' },
    ],
    agents: [],
  };

  try {
    await test.step('run a workflow with team_apply', async () => {
      const saved = await api('PUT', `/api/workflows/${encodeURIComponent(workflowId)}`, workflow);
      expect(saved.status).toBeLessThan(300);

      const run = await api('POST', '/api/workflows/run', {
        workflow,
        input: 'create the team',
      });
      expect(run.status).toBe(200);
      expect(run.body.valid).toBe(true);
      expect(run.body.finish).toBe('COMPLETED');

      const detail = await api('GET', `/api/workflows/runs/${run.body.runId}`);
      expect(detail.status).toBe(200);
      const output = detail.body.nodeOutputs.team_apply;
      expect(output).toBeTruthy();
      teamId = output.team_id;
      creationId = output.creation_id;
      expect(teamId).toBeTruthy();
      expect(creationId).toBeTruthy();
    });

    await test.step('the created team is visible and undoable', async () => {
      const team = await api('GET', `/api/teams/${teamId}`);
      expect(team.status).toBe(200);
      expect(idOf(team.body.id)).toBe(teamId);

      const undo = await api('POST', `/api/teams/${teamId}/undo?creation=${encodeURIComponent(creationId)}`);
      expect(undo.status).toBe(200);
      expect(undo.body.undone).toBe(true);
      creationId = '';
    });
  } finally {
    if (teamId && creationId) {
      await api('POST', `/api/teams/${teamId}/undo?creation=${encodeURIComponent(creationId)}`).catch(() => {});
    }
    await api('DELETE', `/api/workflows/${encodeURIComponent(workflowId)}`).catch(() => {});
  }
});

test('team chat: session binding, routing, discussion, delegation and hiring', async () => {
  const suffix = Date.now();
  const agents = await api('GET', '/api/agent');
  expect(agents.status).toBe(200);
  const build = (agents.body.data || []).find((agent) => agent.name === 'build');
  const plan = (agents.body.data || []).find((agent) => agent.name === 'plan');
  test.skip(!build || !plan, 'build/plan agents are not available');

  const project = projectId();
  const spec = {
    projectId: project,
    name: `E2E Team Chat ${suffix}`,
    description: 'Explicit-member team for collaboration E2E',
    members: [
      { agentId: build.id, role: 'Lead', lead: true },
      { agentId: plan.id, role: 'Planner', lead: false },
    ],
    policy: {
      routingMode: 'discuss',
      hiringMode: 'ask',
      autoHireCapPerDay: 0,
      maxDiscussionTurns: 2,
      maxTurnsPerAgent: 1,
      maxDelegationsPerRequest: 4,
    },
    workspaceHint: '/tmp/qoc-e2e-team-chat',
    persistAgents: false,
  };

  let teamId = '';
  let creationId = '';
  let sessionId = '';

  try {
    await test.step('apply an explicit-member team', async () => {
      const applied = await api('POST', '/api/teams', spec, {
        'Idempotency-Key': `e2e-team-chat-${suffix}`,
      });
      expect(applied.status).toBe(200);
      teamId = idOf(applied.body.teamId);
      creationId = idOf(applied.body.creationId);
      expect(teamId).toBeTruthy();
      expect(applied.body.createdAgentIds).toEqual([]);
    });

    await test.step('open and resolve a team chat session', async () => {
      const opened = await api('POST', `/api/teams/${teamId}/sessions`);
      expect(opened.status).toBe(200);
      sessionId = opened.body.sessionId;
      expect(sessionId).toBeTruthy();

      const binding = await api('GET', `/api/teams/sessions/${sessionId}`);
      expect(binding.status).toBe(200);
      expect(binding.body.teamId).toBe(teamId);
      expect(binding.body.sessionId).toBe(sessionId);
    });

    await test.step('a team-session prompt is routed through the team facade', async () => {
      const prompt = await api('POST', `/api/session/${sessionId}/prompt`, {
        text: 'What should we build first?',
      });
      expect(prompt.status).toBe(200);
      expect(typeof prompt.body.text).toBe('string');
      expect(prompt.body.text.length).toBeGreaterThan(0);
    });

    await test.step('route, discuss and delegate use the saved team policy', async () => {
      const route = await api('POST', `/api/teams/${teamId}/route`, {
        prompt: 'Compare two implementation options.',
      });
      expect(route.status).toBe(200);
      expect(['DIRECT', 'DISCUSS', 'DELEGATE']).toContain(route.body.kind);

      const discussion = await api('POST', `/api/teams/${teamId}/discuss`, {
        prompt: 'Compare two implementation options.',
      });
      expect(discussion.status).toBe(200);
      expect(typeof discussion.body.text).toBe('string');

      const delegation = await api('POST', `/api/teams/${teamId}/delegate`, {
        prompt: '@plan: Outline the first increment.',
      });
      expect(delegation.status).toBe(200);
      expect(Array.isArray(delegation.body.contributors)).toBe(true);
    });

    await test.step('hire proposals are stored and can be rejected', async () => {
      const proposal = await api('POST', `/api/teams/${teamId}/hires`, {
        name: `E2E Specialist ${suffix}`,
        role: 'Specialist',
        instructions: 'Handle the specialized E2E work.',
        model: 'auto',
        tools: [],
        reason: 'The project needs a focused specialist.',
        evidence: {
          basis: 'specialist',
          needs: ['instructions'],
          gap: 'The current team has no dedicated specialist for this task.',
        },
      });
      expect(proposal.status).toBe(200);
      expect(proposal.body.accepted).toBe(false);
      const hireId = idOf(proposal.body.hireId);
      expect(hireId).toBeTruthy();

      const decision = await api(
        'POST',
        `/api/teams/hires/${hireId}/decision?accept=false`,
      );
      expect(decision.status).toBe(200);
      expect(decision.body.accepted).toBe(false);
    });
  } finally {
    if (sessionId) {
      await api('DELETE', `/api/session/${sessionId}`).catch(() => {});
    }
    if (teamId && creationId) {
      await api('POST', `/api/teams/${teamId}/undo?creation=${encodeURIComponent(creationId)}`).catch(() => {});
    }
  }
});
