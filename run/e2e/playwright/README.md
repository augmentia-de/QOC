# UI E2E suite (Playwright)

Browser tests for every tab of the React app. The API is mocked per test, so
the suite only needs the Vite dev server; it starts it automatically
(`webServer` in `playwright.config.ts`) unless one is already running.

## Run

```bash
cd run/e2e/playwright
npm test            # mocked suite, starts the Vite server if needed
npm run test:live   # opt-in: real backend + real LLM
```

`npm test` sets `NODE_PATH` to the Playwright install of
`apps/reactflow/node_modules`, so no extra install is needed in this folder.

Config overrides:

| Variable | Default | Meaning |
|---|---|---|
| `E2E_UI_URL` | `http://127.0.0.1:5173` | Base URL of the running UI |
| `E2E_LIVE` | `0` | `1` enables the live suite (`live.spec.ts`) |

## Live mode against a real LLM

`live.spec.ts` talks to a real backend and a real model instead of mocks. It is
skipped unless `E2E_LIVE=1`.

Prerequisites:

1. A QOC host on `http://localhost:8090` (the Vite dev server proxies `/api`
   there, see `apps/reactflow/vite.config.js`).
2. A real provider configured for the host, e.g.:

   ```bash
   OPENAI_API_KEY=sk-...
   OPENAI_BASE_URL=https://api.openai.com/v1   # optional
   OPENAI_MODEL=gpt-4o-mini                    # optional
   ```

3. Run:

   ```bash
   npm run test:live
   ```

The live tests create a chat session and a workflow run and assert that the
model produced a usable answer (no `LLM failed`, valid run). They are slower
and non-deterministic by nature; the deterministic suite remains the default
gate.

## Layout

- `helpers/ui.ts` – seeding of UI mode/`QOC_AUTH`, the API mock defaults and
  the live-mode switch.
- one spec per tab: `dashboard`, `chat`, `workflows`, `editor`, `agents`,
  `teams`, `testbench`, `runs`, `hitl`, `mcp`, `a2a`, `files`, `memory`,
  `llm-trace`, `settings`, plus `navigation` and `live`.
