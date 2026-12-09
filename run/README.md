# run/ — Build, CI and Operations Helpers

This directory is the single entry point for repository tooling. It replaces
the former `scripts/` directory and also owns the runtime configuration
profiles (`config/`), because `start-host.sh` loads them at startup.

## CI and quality gates

| Script | Purpose |
|---|---|
| `ci.sh` | Full local gate: Maven verify, docs check, test inventory, frontend checks, DB smoke test, coverage, catch guardrail |
| `build.sh` | Unified build helper (`./run/build.sh --help`) |
| `count-tests.sh` | Test inventory generator/checker (`--write`, `--check`) |
| `check-coverage.sh` | Engine instruction-coverage floor |
| `check-frontend-assets.sh` | Manual guard: rebuild UI and fail on stale committed Quarkus assets |
| `check-no-catch-exception.sh` | Guardrail against `catch (Exception)` in main sources |
| `validate-workflows.sh` | Validate all workflow JSON files against `WorkflowDefinition` |
| `test-db-backup.sh` | SQLite backup/restore smoke test |

## End-to-end tests

| Script | Purpose |
|---|---|
| `run-all-e2e-sequential.sh` | Runs the API E2E suite sequentially (`standard` or `secure`) |
| `e2e/` | Playwright API suite and its config |
| `e2e-workflow-test-8090.sh` | Workflow smoke test against a running host on port 8090 |
| `oidc-smoke.sh` | Keycloak bootstrap + `OidcSmokeTest` |
| `keycloak-bootstrap.sh` | Keycloak realm/client bootstrap used by `oidc-smoke.sh` |

## Workflow clients

| Script | Purpose |
|---|---|
| `start-workflow.sh` | Start or validate a workflow through the REST API, with optional upload and HITL auto-approval |
| `run-workflow-auto-resume.sh` | Minimal race-safe run/resume loop for HITL gates |
| `workflow.env.example` | Example client/engine profile for the workflow scripts |

## Database and audit

| Script | Purpose |
|---|---|
| `db-backup.sh` / `db-restore.sh` | PostgreSQL/SQLite backup and restore |
| `find-tool-call-leaks.sql` | Finds assistant messages with provider-native tool-call markup |

## Configuration

| Path | Purpose |
|---|---|
| `config/profiles/` | Eight use-case presets (chat, factory, secure, inmemory, serverless, ci, team-chat, team-factory) |
| `config/templates/` | Full `application.properties` template |
| `config/README.md` | Commented configuration reference |
| `config/settings.md` | Settings hierarchy and merge order |

## Removed legacy scripts (2026-12-09)

The following scripts referenced directories or components that no longer
exist, or were pure wrappers with no callers:

- `start-all.sh` / `stop-all.sh` / `run-workflow-full.sh` — referenced the
  removed `workflow-ui/` directory.
- `e2e-security.sh` — referenced the removed `webhook-guardrail/` module.
- `run-workflow-runner.sh` — `workflow-runner` is a library; the standalone
  server entry point was removed.
- `e2e-workflow-test.sh` — ran the library JAR as a standalone server; use
  `e2e-workflow-test-8090.sh` against the Quarkus host instead.
- `build-all.sh` / `test-all.sh` — wrappers around `build.sh`.
- `import-opencode-agents.py` — hardcoded an external checkout path.
- `select-last-200.sql` — ad-hoc debugging query without callers.
- `customize-workflow.sh` — unmaintained template helper with a stale
  `factory/config/templates` default.
