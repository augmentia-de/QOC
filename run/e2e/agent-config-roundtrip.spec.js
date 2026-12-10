const { test, expect } = require('./playwright');

const UI_BASE = process.env.E2E_BASE_URL ?? 'http://localhost:5173';
const API_BASE = process.env.E2E_API_URL ?? 'http://localhost:8090';

function workflow(name) {
  return {
    id: name,
    name,
    nodes: [
      { id: 'start', type: 'start', position: { x: 0, y: 0 }, data: { title: 'Start' } },
      {
        id: 'agent_roundtrip',
        type: 'agent',
        position: { x: 220, y: 0 },
        data: {
          title: 'Roundtrip Agent',
          label: 'Roundtrip Agent',
          agentRef: '',
          agentName: 'Roundtrip Agent',
          agentVersion: '1.2.3',
          agentCategory: 'example',
          model: 'gpt-4o-mini',
          systemPrompt: 'Return a structured verdict. Never modify files.',
          jsonOutput: true,
          responseSchema: {
            type: 'object',
            additionalProperties: false,
            required: ['verdict'],
            properties: { verdict: { type: 'string', enum: ['pass', 'fail'] } },
          },
          temperature: 0.27,
          maxTokens: 9000,
          topP: 0.85,
          active: true,
          tools: ['read'],
          permissionRules: [],
          permissionPreset: '',
          rolesAllowed: ['*'],
          permissions: [],
          guardrailsInput: ['pii-redaction'],
          guardrailsOutput: ['secret-scan'],
          hooks: ['audit-log'],
          dataPolicyRules: 'no-customer-data',
          mode: 'all',
          skills: ['code-review'],
          ownerId: 'factory',
          maxTurns: 7,
          maxCost: 0.5,
          requiresHumanApproval: false,
          customized: true,
        },
      },
      { id: 'end', type: 'end', position: { x: 460, y: 0 }, data: { title: 'End' } },
    ],
    edges: [
      { id: 'e-start-agent', source: 'start', target: 'agent_roundtrip', type: 'labeled' },
      { id: 'e-agent-end', source: 'agent_roundtrip', target: 'end', type: 'labeled' },
    ],
  };
}

function agentDialog(page) {
  return page
    .locator('div[style*="z-index: 1000"]')
    .filter({ has: page.getByRole('heading', { name: 'Agent Config' }) })
    .last();
}

let workflowId;

test.afterEach(async ({ request }) => {
  if (workflowId) {
    await request.delete(`${API_BASE}/api/workflows/${workflowId}`).catch(() => {});
    workflowId = undefined;
  }
});

test('agent config survives load, edit, save and reload', async ({ page, request }) => {
  workflowId = `wf-e2e-agent-config-${Date.now()}`;
  const definition = workflow(workflowId);

  await page.goto(`${UI_BASE}/editor`);
  await page.getByTestId('toolbar-list').click();
  await page.locator('[data-testid="list-overlay"] input[type="file"]').setInputFiles({
    name: `${workflowId}.json`,
    mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify(definition, null, 2)),
  });
  await expect(page.getByTestId('list-overlay')).toBeHidden();

  const agentNode = page
    .locator('[data-testid="workflow-canvas"]')
    .getByText('Roundtrip Agent', { exact: true })
    .first();
  await expect(agentNode).toBeVisible();
  await agentNode.click();
  await page.getByRole('button', { name: 'Edit Agent Config' }).click();

  let dialog = agentDialog(page);
  await expect(dialog.getByLabel('Category')).toHaveValue('example');
  await expect(dialog.getByLabel(/Max Turns/)).toHaveValue('7');
  await expect(dialog.getByLabel(/Max Cost/)).toHaveValue('0.5');
  await expect(dialog.getByLabel(/JSON Output/)).toBeChecked();
  await expect(dialog.getByLabel(/Response Schema/)).toHaveValue(/verdict/);
  await expect(dialog.getByLabel(/Hooks/)).toHaveValue('audit-log');

  await dialog.getByLabel('Name').fill('Roundtrip Agent Renamed');
  await dialog.getByLabel('Category').fill('example-edit');
  await dialog.getByLabel(/Max Turns/).fill('9');
  // Controlled inputs commit asynchronously; wait for the rendered value so
  // the Save click cannot race ahead of React's state update.
  await expect(dialog.getByLabel('Name')).toHaveValue('Roundtrip Agent Renamed');
  await expect(dialog.getByLabel('Category')).toHaveValue('example-edit');
  await expect(dialog.getByLabel(/Max Turns/)).toHaveValue('9');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(dialog).toBeHidden();

  // The dialog writes into the node data on save; wait until the canvas
  // reflects it before persisting, otherwise the toolbar save can race.
  await expect(page
    .locator('[data-testid="workflow-canvas"]')
    .getByText('Roundtrip Agent Renamed', { exact: true })
    .first()).toBeVisible();

  await page.getByTestId('toolbar-save').click();

  // Wait for persistence, not for the toast: the UI hides it quickly.
  await expect.poll(async () => {
    const saved = await request.get(`${API_BASE}/api/workflows/${workflowId}`);
    if (!saved.ok()) return null;
    const definition = await saved.json();
    return definition.nodes?.find((n) => n.type === 'agent')?.data?.agentCategory ?? null;
  }, { timeout: 10000 }).toBe('example-edit');

  const response = await request.get(`${API_BASE}/api/workflows/${workflowId}`);
  expect(response.ok()).toBeTruthy();
  const stored = (await response.json()).nodes.find((n) => n.type === 'agent').data;
  expect(stored.agentName).toBe('Roundtrip Agent Renamed');
  expect(stored.agentCategory).toBe('example-edit');
  expect(stored.maxTurns).toBe(9);
  expect(stored.maxTokens).toBe(9000);
  expect(stored.jsonOutput).toBe(true);
  expect(stored.responseSchema.required).toEqual(['verdict']);
  expect(stored.hooks).toEqual(['audit-log']);
  expect(stored.dataPolicyRules).toBe('no-customer-data');

  await page.reload();
  await page.getByTestId('toolbar-list').click();
  await page
    .getByTestId('list-overlay')
    .getByText(workflowId, { exact: true })
    .locator('..')
    .getByRole('button', { name: 'Load' })
    .click();

  const renamedNode = page
    .locator('[data-testid="workflow-canvas"]')
    .getByText('Roundtrip Agent Renamed', { exact: true })
    .first();
  await expect(renamedNode).toBeVisible();
  await renamedNode.click();
  await page.getByRole('button', { name: 'Edit Agent Config' }).click();

  dialog = agentDialog(page);
  await expect(dialog.getByLabel('Name')).toHaveValue('Roundtrip Agent Renamed');
  await expect(dialog.getByLabel('Category')).toHaveValue('example-edit');
  await expect(dialog.getByLabel(/Max Turns/)).toHaveValue('9');
  await expect(dialog.getByLabel(/JSON Output/)).toBeChecked();
  await expect(dialog.getByLabel(/Response Schema/)).toHaveValue(/verdict/);
  await dialog.getByRole('button', { name: 'Cancel' }).click();
});
