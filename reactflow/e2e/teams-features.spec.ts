import { expect, test } from '@playwright/test';

const TEAM = {
  id: 'team-1',
  name: 'Coding Team',
  description: 'Plans, builds and reviews changes.',
  memberCount: 3,
  leadAgentId: 'agt_lead',
};

const PACK = {
  id: 'coding-team',
  version: '1.0.0',
  label: 'Coding Team',
  description: 'Plans, builds and reviews changes.',
  instructions: 'Work in small increments.',
  workspaceHint: '/tmp/team-workspace',
  agents: [
    { slot: 'lead', lead: true, name: 'TechLead', role: 'Tech Lead', model: 'auto' },
    { slot: 'builder', lead: false, name: 'Builder', role: 'Implementation', model: 'auto' },
    { slot: 'reviewer', lead: false, name: 'Reviewer', role: 'Review', model: 'auto' },
  ],
  asks: [{ id: 'repo', label: 'Which repository?', example: 'owner/name' }],
  firstPrompts: ['Look around the repository'],
  skillCount: 0,
  routineCount: 0,
};

const PREVIEW = {
  agents: PACK.agents.map((agent) => ({ name: agent.name, role: agent.role, model: agent.model })),
  skills: [],
  routines: [],
  warnings: [],
  errors: [],
  requiresApproval: false,
  approvalReason: '',
};

const UI_CONFIG = `
window.QOC_AUTH = Object.assign({}, window.QOC_AUTH, {
  teamsEnabled: true,
  workflowsEnabled: true,
  generateEnabled: true,
  oidcEnabled: false,
  defaultAgent: 'build'
});
`;

/** Project id the engine derives for the workspace; the wizard must use it. */
const DERIVED_PROJECT = 'prj_' + 'a'.repeat(64);

async function mockTeamsConfig(page) {
  await page.route('**/config.js', route => route.fulfill({
    status: 200,
    contentType: 'application/javascript',
    body: UI_CONFIG,
  }));
  await page.route('**/api/workspace', route => route.fulfill({
    json: {
      location: { directory: '/tmp/ws', project: { id: DERIVED_PROJECT, directory: '/tmp/ws', canonical: '/tmp/ws' } },
      workspace: '/tmp/ws',
      userWorkspace: '/tmp/ws',
    },
  }));
  await page.route('**/api/session', route => route.fulfill({ json: { data: [{ id: 's1', agent: 'build' }] } }));
  await page.route('**/api/teams/packs/**', route => route.fulfill({ json: PACK }));
  await page.route('**/api/teams/preview', route => route.fulfill({ json: PREVIEW }));
  await page.route('**/api/teams', route => route.fulfill({ json: { teams: [] } }));
}

test('team wizard loads a pack, previews and creates a team with a valid project id', async ({ page }) => {
  await mockTeamsConfig(page);
  let previewBody: any = null;
  let createBody: any = null;
  let created = false;
  let undone = false;

  await page.route('**/api/teams/preview', async route => {
    previewBody = route.request().postDataJSON();
    await route.fulfill({ json: PREVIEW });
  });
  await page.route('**/api/teams/team-1/undo**', async route => {
    undone = true;
    await route.fulfill({ json: { undone: true, removed: [], kept: [] } });
  });
  await page.route('**/api/teams/team-1', route => route.fulfill({
    json: {
      id: 'team-1',
      name: 'Coding Team',
      description: 'Plans, builds and reviews changes.',
      leadAgentId: 'agt_lead',
      members: PACK.agents.map((agent) => ({ agentId: `agt_${agent.slot}`, role: agent.role, lead: agent.lead })),
      policy: { routingMode: 'auto', hiringMode: 'ask' },
      createdAt: '2026-12-09T10:00:00Z',
    },
  }));
  await page.route('**/api/teams/team-1/hires', route => route.fulfill({ json: [] }));
  await page.route('**/api/teams', async route => {
    if (route.request().method() === 'POST') {
      createBody = route.request().postDataJSON();
      created = true;
      return route.fulfill({
        json: {
          teamId: 'team-1',
          creationId: 'creation-1',
          createdAgentIds: ['agt_lead', 'agt_builder', 'agt_reviewer'],
          createdSkillIds: [],
          createdRoutineIds: [],
        },
      });
    }
    return route.fulfill({ json: created ? [{ id: 'team-1', name: 'Coding Team', memberCount: 3 }] : [] });
  });

  await page.goto('/teams');
  await expect(page.getByRole('heading', { name: 'Teams', level: 1 })).toBeVisible();

  await page.getByRole('button', { name: 'Pack laden', exact: true }).click();
  await expect(page.getByText('Coding Team')).toBeVisible();
  await page.getByLabel('Which repository?').fill('owner/repo');

  await page.getByRole('button', { name: 'Vorschau', exact: true }).click();
  await expect(page.getByText('3 Agent(en) geplant')).toBeVisible();
  // The wizard prefers the engine-derived project id over its fallback.
  expect(previewBody.projectId).toBe(DERIVED_PROJECT);

  await page.getByRole('button', { name: 'Anlegen', exact: true }).click();
  await expect(page.getByText(/Team angelegt/)).toBeVisible();
  expect(createBody.projectId).toBe(DERIVED_PROJECT);
  expect(createBody.packId).toBe('coding-team');

  await page.getByRole('button', { name: 'Rückgängig', exact: true }).click();
  await page.getByTestId('confirm-yes').click();
  await expect.poll(() => undone).toBe(true);
});

test('team detail shows members and decides a hire proposal', async ({ page }) => {
  await mockTeamsConfig(page);
  await page.route('**/api/teams', route => route.fulfill({ json: [TEAM] }));
  await page.route('**/api/teams/team-1', route => route.fulfill({
    json: {
      id: 'team-1',
      name: 'Coding Team',
      description: 'Plans, builds and reviews changes.',
      leadAgentId: 'agt_lead',
      members: PACK.agents.map((agent) => ({ agentId: `agt_${agent.slot}`, role: agent.role, lead: agent.lead })),
      policy: { routingMode: 'auto', hiringMode: 'ask' },
      createdAt: '2026-12-09T10:00:00Z',
    },
  }));
  await page.route('**/api/teams/team-1/hires', route => route.fulfill({
    json: [{
      hireId: 'hire-1',
      name: 'Specialist',
      role: 'Reviewer',
      instructions: 'Review the E2E change.',
      status: 'pending',
      proposedBy: 'lead',
      createdAt: '2026-12-09T10:00:00Z',
    }],
  }));

  let decisionAccepted: boolean | null = null;
  await page.route('**/api/teams/hires/hire-1/decision**', async route => {
    const url = new URL(route.request().url());
    decisionAccepted = url.searchParams.get('accept') === 'true';
    await route.fulfill({ json: { hireId: 'hire-1', accepted: decisionAccepted, teamId: 'team-1', createdAgentIds: [] } });
  });

  await page.goto('/teams');
  await page.getByRole('button', { name: 'Detail', exact: true }).click();
  await expect(page.getByText('Tech Lead')).toBeVisible();
  await expect(page.getByText('Specialist')).toBeVisible();
  await page.getByRole('button', { name: 'Ablehnen', exact: true }).click();

  await expect.poll(() => decisionAccepted).toBe(false);
});

test('open team chat navigates to the chat with the team session', async ({ page }) => {
  await mockTeamsConfig(page);
  await page.route('**/api/teams', route => route.fulfill({ json: [TEAM] }));
  let openedSession = '';
  await page.route('**/api/teams/team-1/sessions', async route => {
    openedSession = 'ses_team';
    await route.fulfill({ json: { teamId: 'team-1', sessionId: 'ses_team', teamName: 'Coding Team' } });
  });
  await page.route('**/api/session', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/event**', route => route.fulfill({ status: 200, contentType: 'text/event-stream', body: '' }));
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agent', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));

  await page.goto('/teams');
  await page.getByRole('button', { name: 'Chat öffnen', exact: true }).click();

  await expect.poll(() => openedSession).toBe('ses_team');
  await expect(page).toHaveURL(/\/chat$/);
});
