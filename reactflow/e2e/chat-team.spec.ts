import { expect, test } from '@playwright/test';

const SESSION = {
  id: 's1',
  title: '',
  agent: 'Lead',
  directory: '/tmp/workspace',
  created: '2026-12-08T10:00:00Z',
  teamId: 'team-1',
  teamName: 'Demo Team',
};

const SECOND = {
  ...SESSION,
  id: 's2',
};

async function mockChat(page) {
  // The chat only loads teams when /config.js says the module is active.
  await page.route('**/config.js', route => route.fulfill({
    status: 200,
    contentType: 'application/javascript',
    body: 'window.QOC_AUTH = { teamsEnabled: true };',
  }));
  await page.route('**/api/session', route => route.fulfill({
    json: { data: [SESSION, SECOND] },
  }));
  await page.route('**/api/session/s1', route => route.fulfill({ json: SESSION }));
  await page.route('**/api/session/s2', route => route.fulfill({ json: SECOND }));
  await page.route('**/api/session/s*/messages**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s*/tasks', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s*/processes', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s*/permission**', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/session/s*/todo', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/questions', route => route.fulfill({ json: { data: [] } }));
  await page.route('**/api/agent', route => route.fulfill({
    json: { data: [{ id: 'lead', name: 'Lead' }] },
  }));
  await page.route('**/api/agents', route => route.fulfill({ json: { agents: [] } }));
  await page.route('**/api/event**', route => route.fulfill({
    status: 200, contentType: 'text/event-stream', body: '',
  }));
  await page.route('**/api/teams**', route => {
    const url = route.request().url();
    if (url.endsWith('/api/teams')) {
      return route.fulfill({
        json: [{ id: 'team-1', name: 'Demo Team', description: '', memberCount: 2 }],
      });
    }
    if (route.request().method() === 'POST' && url.endsWith('/api/teams/team-1/sessions')) {
      return route.fulfill({ json: { teamId: 'team-1', sessionId: 's2', teamName: 'Demo Team' } });
    }
    return route.fulfill({ status: 404, json: { message: 'not found' } });
  });
}

test('renders a team session as one team entry', async ({ page }) => {
  await mockChat(page);
  await page.goto('/chat');

  await expect(page.getByTestId('chat-team-badge')).toHaveText('Team: Demo Team');
  await expect(page.getByTestId('chat-session-select')).toContainText('Team: Demo Team');
});

test('creates a team session from the chat session actions', async ({ page }) => {
  await mockChat(page);
  await page.goto('/chat');

  await page.getByTestId('chat-session-actions').selectOption('team:team-1');

  await expect(page.getByTestId('chat-team-badge')).toHaveText('Team: Demo Team');
  await expect(page.getByTestId('chat-session-select')).toHaveValue('s2');
});
