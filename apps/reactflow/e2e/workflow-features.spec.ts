import { expect, test } from '@playwright/test';

test('HITL page renders a workflow task and approves it', async ({ page }) => {
  const task = {
    taskId: 'run-1',
    runId: 'run-1',
    nodeId: 'hitl',
    title: 'E2E Approve Gate',
    status: 'PAUSED',
    workflowId: 'wf-e2e',
    workflowName: 'E2E Workflow',
    assignee: 'human',
    updatedAt: '2026-12-09T10:00:00Z',
    input: 'Please approve',
  };

  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/hitl/summary', route => route.fulfill({
    json: { questions: 0, permissions: 0, workflowTasks: 1 },
  }));
  await page.route('**/api/hitl/permissions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/hitl/tasks?limit=100', route => route.fulfill({ json: { tasks: [task] } }));

  let decision: any = null;
  await page.route('**/api/hitl/tasks/run-1/decision', async route => {
    decision = route.request().postDataJSON();
    await route.fulfill({ json: { result: 'ok' } });
  });

  await page.goto('/hitl');
  await page.getByRole('button', { name: /Workflow HITL/ }).click();
  await page.getByText('E2E Approve Gate', { exact: true }).click();
  await page.getByRole('button', { name: 'Approve', exact: true }).click();

  await expect.poll(() => decision?.decision).toBe('approve');
});

test('Runs page renders a run and resumes it', async ({ page }) => {
  const run = {
    runId: 'run-1',
    sessionId: 's1',
    workflowId: 'wf-e2e',
    workflowName: 'E2E Workflow',
    status: 'RUNNING',
    currentNodeId: 'agent',
    startedAt: '2026-12-09T10:00:00Z',
    updatedAt: '2026-12-09T10:00:01Z',
    active: true,
    resumable: true,
  };
  const detail = {
    ...run,
    nodeOutputs: {},
    nodeSessions: {},
    completedNodes: ['start'],
  };

  let resumes = 0;
  await page.route('**/api/workflows/runs**', async route => {
    const url = route.request().url();
    if (url.includes('/runs/run-1/resume')) {
      resumes++;
      return route.fulfill({ json: { result: 'OK' } });
    }
    if (url.includes('/runs/run-1')) {
      return route.fulfill({ json: detail });
    }
    return route.fulfill({ json: { runs: [run] } });
  });
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s1/question', route => route.fulfill({ status: 404, json: {} }));
  page.on('dialog', dialog => dialog.accept());

  await page.goto('/runs');
  await expect(page.getByText('E2E Workflow', { exact: true })).toBeVisible();
  await page.getByText('E2E Workflow', { exact: true }).click();
  await expect(page.getByText('Detail', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Resume', exact: true }).first().click();

  await expect.poll(() => resumes).toBe(1);
});

test('Run dialog closes before the workflow response arrives', async ({ page }) => {
  await page.route('**/api/node-types', route => route.fulfill({
    json: {
      data: [
        { id: 'start', type: 'core', displayName: 'Start', ui: { category: 'core', fields: [] } },
        { id: 'end', type: 'core', displayName: 'End', ui: { category: 'core', fields: [] } },
      ],
      nodeTypes: 2,
      aliases: 0,
      warnings: [],
    },
  }));
  await page.route('**/api/workflows', route => route.fulfill({ json: { workflows: [] } }));
  await page.route('**/api/agents**', route => route.fulfill({ json: { agents: [] } }));

  let release: (() => void) | undefined;
  const gate = new Promise<void>(resolve => { release = resolve; });
  let runStarted = false;
  await page.route('**/api/workflows/run', async route => {
    runStarted = true;
    await gate;
    await route.fulfill({ json: { result: 'done', order: [] } });
  });

  await page.goto('/editor');
  // Production build: no dev mock nodes, so create Start+End explicitly.
  await page.getByTestId('toolbar-new').click();
  await page.getByTestId('toolbar-run').click();
  const overlay = page.getByTestId('run-overlay');
  await expect(overlay).toBeVisible();
  await overlay.getByRole('button', { name: 'Run', exact: true }).click();

  // The dialog must close while the synchronous run endpoint is still open.
  await expect.poll(() => runStarted).toBe(true);
  await expect(overlay).toBeHidden();
  release?.();
});

test('Editor reloads node types from the catalog endpoint', async ({ page }) => {
  let reloads = 0;
  await page.route('**/api/node-types', route => route.fulfill({
    json: {
      data: [
        { id: 'start', type: 'core', displayName: 'Start', ui: { category: 'core', fields: [] } },
        { id: 'end', type: 'core', displayName: 'End', ui: { category: 'core', fields: [] } },
        { id: 'agent', type: 'core', displayName: 'Agent', ui: { category: 'core', fields: [] } },
      ],
      nodeTypes: 3,
      aliases: 0,
      warnings: [],
    },
  }));
  await page.route('**/api/node-types/reload?mode=strict', route => {
    reloads++;
    return route.fulfill({ json: { reloaded: true, nodeTypes: 3, aliases: 0, warnings: [] } });
  });
  await page.route('**/api/workflows**', route => route.fulfill({ json: { workflows: [] } }));
  await page.route('**/api/agents**', route => route.fulfill({ json: { agents: [] } }));

  await page.goto('/editor');
  await page.getByTestId('toolbar-reload-node-types').click();

  await expect.poll(() => reloads).toBe(1);
  await expect(page.getByTestId('toast')).toContainText('Node types reloaded: 3 types');
});
