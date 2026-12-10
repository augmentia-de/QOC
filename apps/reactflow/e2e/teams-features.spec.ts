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
    { slot: 'lead', lead: true, name: 'TechLead', role: 'Tech Lead', model: 'auto', persona: 'Plan and split the work.' },
    { slot: 'builder', lead: false, name: 'Builder', role: 'Implementation', model: 'auto', persona: 'Implement in small steps.' },
    { slot: 'reviewer', lead: false, name: 'Reviewer', role: 'Review', model: 'auto', persona: 'Review the diff.' },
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

/** Candidates of GET /api/teams/agents; tools and persistence are host-owned. */
const AGENT_OPTIONS = [
  { id: 'agt_lead', name: 'Lead Agent', role: 'lead', tools: ['read', 'write'], persistent: true },
  { id: 'agt_dev', name: 'Dev Agent', role: 'dev', tools: ['read'], persistent: false },
  { id: 'agt_ops', name: 'Ops Agent', role: 'ops', tools: [], persistent: true },
];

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
  await expect(page.getByText(/Tools und Permissions kommen aus dem Host/)).toBeVisible();
  await page.getByLabel('Which repository?').fill('owner/repo');

  // Each slot starts from the pack persona with the default tool set.
  const leadPrompt = page.getByLabel('Prompt lead', { exact: true });
  await expect(leadPrompt).toHaveValue('Plan and split the work.');
  await leadPrompt.fill('Custom lead prompt');

  await page.getByRole('button', { name: 'Vorschau', exact: true }).click();
  await expect(page.getByText('3 Agent(en) geplant')).toBeVisible();
  // The wizard prefers the engine-derived project id over its fallback.
  expect(previewBody.projectId).toBe(DERIVED_PROJECT);
  expect(previewBody.overrides.lead).toEqual({
    prompt: 'Custom lead prompt',
    tools: ['read', 'write', 'edit'],
  });

  await page.getByRole('button', { name: 'Anlegen', exact: true }).click();
  await expect(page.getByText(/Team angelegt/)).toBeVisible();
  expect(createBody.projectId).toBe(DERIVED_PROJECT);
  expect(createBody.packId).toBe('coding-team');

  await page.getByRole('button', { name: 'Rückgängig', exact: true }).click();
  await page.getByTestId('confirm-yes').click();
  await expect.poll(() => undone).toBe(true);
});

test('member mode composes a team from existing catalogue agents', async ({ page }) => {
  await mockTeamsConfig(page);
  await page.route('**/api/teams/agents**', route => route.fulfill({ json: AGENT_OPTIONS }));
  let previewBody: any = null;
  let createBody: any = null;
  await page.route('**/api/teams/preview', async route => {
    previewBody = route.request().postDataJSON();
    await route.fulfill({ json: PREVIEW });
  });
  await page.route('**/api/teams', async route => {
    if (route.request().method() === 'POST') {
      createBody = route.request().postDataJSON();
      return route.fulfill({
        json: {
          teamId: 'team-2',
          creationId: 'creation-2',
          createdAgentIds: ['agt_lead', 'agt_dev'],
          createdSkillIds: [],
          createdRoutineIds: [],
        },
      });
    }
    return route.fulfill({ json: [] });
  });

  await page.goto('/teams');
  await page.getByRole('button', { name: 'Bestehende Agenten', exact: true }).click();

  await expect(page.getByText('Dev Agent')).toBeVisible();
  await expect(page.getByText('session-lokal').first()).toBeVisible();
  // Without a complete selection with exactly one lead there is no preview.
  await expect(page.getByRole('button', { name: 'Vorschau', exact: true })).toBeDisabled();

  await page.getByRole('checkbox', { name: 'Lead Agent', exact: true }).check();
  await page.getByRole('checkbox', { name: 'Dev Agent', exact: true }).check();
  await page.getByRole('checkbox', { name: 'Lead: Dev Agent' }).check();
  // Naming a second lead clears the first one: the lead is exclusive.
  await expect(page.getByRole('checkbox', { name: 'Lead: Lead Agent' })).not.toBeChecked();

  await page.getByRole('button', { name: 'Vorschau', exact: true }).click();
  expect(previewBody.packId).toBeUndefined();
  expect(previewBody.members).toEqual([
    { agentId: 'agt_lead', role: 'lead', lead: false },
    { agentId: 'agt_dev', role: 'dev', lead: true },
  ]);

  await page.getByRole('button', { name: 'Anlegen', exact: true }).click();
  await expect(page.getByText(/Team angelegt/)).toBeVisible();
  expect(createBody.packId).toBeUndefined();
  expect(createBody.members).toHaveLength(2);
});

test('team detail shows members and decides a hire proposal', async ({ page }) => {
  await mockTeamsConfig(page);
  await page.route('**/api/teams', route => route.fulfill({ json: [TEAM] }));
  await page.route('**/api/teams/team-1', route => route.fulfill({
    json: {
      id: 'team-1',
      projectId: DERIVED_PROJECT,
      name: 'Coding Team',
      description: 'Plans, builds and reviews changes.',
      leadAgentId: 'agt_lead',
      members: PACK.agents.map((agent) => ({ agentId: `agt_${agent.slot}`, role: agent.role, lead: agent.lead })),
      policy: { routingMode: 'auto', hiringMode: 'ask' },
      createdAt: '2026-12-09T10:00:00Z',
    },
  }));
  // The detail joins members with their catalogue entries: persistent
  // agents get the editor link, ephemeral pack agents stay session-local.
  await page.route('**/api/teams/agents**', route => route.fulfill({
    json: [
      { id: 'agt_lead', name: 'TechLead', role: 'Tech Lead', tools: ['read'], persistent: true },
      { id: 'agt_builder', name: 'Builder', role: 'Implementation', tools: ['read', 'write'], persistent: false },
    ],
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

  let memberUpdate: any = null;
  await page.route('**/api/teams/team-1/members/*', async route => {
    memberUpdate = route.request().postDataJSON();
    await route.fulfill({
      json: { id: 'agt_lead', name: 'TechLead', role: 'Tech Lead', tools: ['read', 'write'], persistent: true, prompt: 'Updated prompt' },
    });
  });

  await page.goto('/teams');
  await page.getByRole('button', { name: 'Detail', exact: true }).click();
  await expect(page.getByText('Tech Lead')).toBeVisible();
  await expect(page.getByText('Specialist')).toBeVisible();
  // Every member is editable in place, session-local pack agents included.
  await expect(page.getByRole('button', { name: 'Prompt & Tools' }).first()).toBeVisible();
  await expect(page.getByText('session-lokal')).toBeVisible();
  await page.getByRole('button', { name: 'Ablehnen', exact: true }).click();

  await expect.poll(() => decisionAccepted).toBe(false);

  await page.getByRole('button', { name: 'Prompt & Tools' }).first().click();
  await page.getByLabel('Prompt', { exact: true }).fill('Updated prompt');
  await page.getByLabel('Tools', { exact: true }).fill('read, write');
  await page.getByRole('button', { name: 'Speichern', exact: true }).click();
  await expect.poll(() => memberUpdate).toEqual({ prompt: 'Updated prompt', tools: ['read', 'write'] });

  // The member link opens the existing agent editor by name.
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));
  await page.getByRole('button', { name: 'Agent-Editor' }).click();
  await expect(page).toHaveURL(/\/agents\?agent=TechLead$/);
});

test('team detail deletes a team and can remove its agents', async ({ page }) => {
  await mockTeamsConfig(page);
  await page.route('**/api/teams', route => route.fulfill({ json: [TEAM] }));
  await page.route('**/api/teams/team-1', route => route.fulfill({
    json: {
      id: 'team-1',
      projectId: DERIVED_PROJECT,
      name: 'Coding Team',
      description: 'Plans, builds and reviews changes.',
      leadAgentId: 'agt_lead',
      members: [
        { agentId: 'agt_lead', role: 'Tech Lead', lead: true },
        { agentId: 'agt_builder', role: 'Implementation', lead: false },
      ],
      policy: { routingMode: 'auto', hiringMode: 'ask' },
      createdAt: '2026-12-09T10:00:00Z',
    },
  }));
  await page.route('**/api/teams/agents**', route => route.fulfill({
    json: [
      { id: 'agt_lead', name: 'TechLead', role: 'Tech Lead', tools: ['read'], persistent: true },
      { id: 'agt_builder', name: 'Builder', role: 'Implementation', tools: ['read'], persistent: false },
    ],
  }));
  await page.route('**/api/teams/team-1/hires', route => route.fulfill({ json: [] }));

  let deleteQuery = '';
  await page.route(/\/api\/teams\/team-1\?agents=/, async route => {
    if (route.request().method() !== 'DELETE') return route.fallback();
    deleteQuery = new URL(route.request().url()).search;
    await route.fulfill({
      json: { teamId: 'team-1', deletedAgentIds: ['agt_lead', 'agt_builder'], keptAgentIds: [] },
    });
  });

  await page.goto('/teams');
  await page.getByRole('button', { name: 'Detail', exact: true }).click();
  await page.getByRole('button', { name: 'Team löschen', exact: true }).click();

  const dialog = page.getByTestId('delete-team-dialog');
  await expect(dialog).toBeVisible();
  // The dialog lists the team's agents before anything is deleted.
  await expect(dialog.getByText(/TechLead/)).toBeVisible();
  await expect(dialog.getByText(/Builder/)).toBeVisible();
  await dialog.getByLabel('Agenten ebenfalls löschen').check();
  await page.getByTestId('delete-team-confirm').click();

  await expect.poll(() => deleteQuery).toBe('?agents=true');
  await expect(page.getByText(/Team gelöscht/)).toBeVisible();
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
