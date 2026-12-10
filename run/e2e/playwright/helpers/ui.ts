import type { Page } from '@playwright/test';

/**
 * Live mode: run against a real backend and a real LLM instead of mocks.
 * Enabled with `E2E_LIVE=1`; the backend must be reachable through the Vite
 * proxy (default `http://localhost:8090`) and configured with a real provider
 * (`OPENAI_API_KEY`, `OPENAI_BASE_URL`, `OPENAI_MODEL`).
 */
export const LIVE_MODE = process.env.E2E_LIVE === '1';

/**
 * Seeds app state before the bundle boots: UI mode (localStorage) and the
 * optional runtime flags that normally come from the backend `/config.js`.
 */
export async function boot(
  page: Page,
  options: { mode?: 'simple' | 'expert'; auth?: Record<string, unknown> } = {},
): Promise<void> {
  const mode = options.mode ?? 'expert';
  const auth = options.auth ?? {};
  await page.addInitScript(
    ({ mode, auth }) => {
      try {
        localStorage.setItem('qoc.uiMode', mode);
      } catch {
        // blocked storage: the app falls back to simple mode
      }
      (window as unknown as { QOC_AUTH?: Record<string, unknown> }).QOC_AUTH = auth;
    },
    { mode, auth },
  );
}

/**
 * Answers every `/api/**` call with a small, shape-aware default so pages
 * render without a backend. Individual tests override specific routes by
 * registering a more specific route after this one (last registered wins).
 */
export async function mockApi(page: Page): Promise<void> {
  await page.route('**/api/**', async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const method = request.method();
    if (path === '/api/health' || path.startsWith('/api/health/')) {
      return route.fulfill({ json: { status: 'ok', check: 'live' } });
    }
    if (path === '/api/session') {
      return method === 'POST'
        ? route.fulfill({ json: { id: 'ses_test', agent: 'build' } })
        : route.fulfill({ json: { data: [] } });
    }
    if (path.startsWith('/api/session')) {
      if (path.endsWith('/prompt')) {
        return route.fulfill({
          json: { outcome: 'COMPLETED', finish: 'NORMAL', text: 'Testantwort', inputTokens: 1, outputTokens: 1 },
        });
      }
      if (path.endsWith('/messages')) return route.fulfill({ json: { data: [] } });
      return route.fulfill({ json: {} });
    }
    if (path === '/api/workflows') {
      return route.fulfill({ json: { workflows: [] } });
    }
    if (path.startsWith('/api/workflows/runs') || path.startsWith('/api/runs')) {
      return route.fulfill({ json: { runs: [] } });
    }
    if (path.startsWith('/api/workflows')) {
      return route.fulfill({ json: { id: 'wf_test', name: 'Test', nodes: [], edges: [], agents: [] } });
    }
    if (path === '/api/agents') {
      return route.fulfill({ json: { agents: [] } });
    }
    if (path.startsWith('/api/agents')) {
      return route.fulfill({ json: {} });
    }
    if (path.startsWith('/api/memory')) {
      return route.fulfill({ json: { data: [] } });
    }
    if (path.startsWith('/api/mcp')) {
      return route.fulfill({ json: { servers: [] } });
    }
    if (path.startsWith('/api/a2a')) {
      return route.fulfill({ json: { data: [] } });
    }
    if (path.startsWith('/api/files')) {
      return route.fulfill({ json: { data: [] } });
    }
    if (path.startsWith('/api/questions')) {
      return route.fulfill({ json: [] });
    }
    if (path.startsWith('/api/hitl')) {
      return route.fulfill({ json: { tasks: [], pending: [] } });
    }
    if (path.startsWith('/api/metrics')) {
      return route.fulfill({ json: {} });
    }
    return route.fulfill({ json: {} });
  });
}

/** Convenience: boots the page and installs the API defaults (or no mocks in live mode). */
export async function open(
  page: Page,
  path: string,
  options: { mode?: 'simple' | 'expert'; auth?: Record<string, unknown> } = {},
): Promise<void> {
  await boot(page, options);
  if (!LIVE_MODE) await mockApi(page);
  await page.goto(path);
}
