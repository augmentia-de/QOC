# E2E Tests

This directory contains the API-level end-to-end suite against a running QOC
server. The UI suite lives in [`apps/reactflow/e2e`](../../apps/reactflow/e2e) and runs in CI.

**Feature inventory:** [`docs/FEATURES.md`](../../docs/FEATURES.md)

---

## Suites

| Area | Test | Covers |
|---|---|---|
| Chat | `e2e-chat-features.spec.js` | session create, prompt, messages, title, tree, fork, todo, HITL summary, pending permissions |
| Chat stream | `e2e-streaming.spec.js` | prompt and streamed response, message persistence, token fields |
| Agent config | `agent-config-roundtrip.spec.js` | agent config load/edit/save/reload with workflow persistence |
| Workflow | `e2e-comprehensive.spec.js` | health, catalog, agents, workflows CRUD/validate/run/versions, sessions, files, MCP, schema, errors |
| Workflow HITL | `e2e-workflow-lifecycle.spec.js` | HITL pause/approve, run list, terminate, resume rejection, versions, node catalog/reload |
| Subworkflows | `e2e-subworkflows.spec.js` | nested workflow creation and execution |
| Decisions | `e2e-decision-nodes.spec.js` | decision branches and workflow runs |
| Guardrails | `e2e-guardrails.spec.js` | guarded agents and workflow runs |
| Team | `e2e-team-features.spec.js` | pack preview/apply/idempotency/undo, explicit members, team session, chat prompt, routing, discussion, delegation, hiring, `team_apply` workflow node |
| Auth | `e2e-auth-oidc.spec.js` | OIDC/secure-mode checks (secure mode only) |

The team suite skips itself when `/api/teams` is absent (`404`) or disabled
(`409 team_disabled`). Run it against a build with `-Pteam` and
`qoc.team.enabled=true`.

---

## UI suite (`apps/reactflow/e2e`, CI)

| Test | Covers |
|---|---|
| `smoke.spec.ts` | app shell, navigation, workflow/agent/settings/HITL pages, editor create/validate/save/run |
| `chat-team.spec.ts` | team session projection and team session creation |
| `chat-features.spec.ts` | chat prompt/response, permission modal, question reply, compact command |
| `workflow-features.spec.ts` | HITL approval, runs resume, node-type reload |
| `teams-features.spec.ts` | Teams-Wizard (Pack, Preview, Apply, Undo), Detail/Hire und Chat-Öffnen |

Run:

```bash
cd apps/reactflow
npm ci
npx playwright install --with-deps chromium
npm run test:e2e
```

---

## Run

The recommended local server is a dedicated, disposable QOC instance:

```bash
ENGINE_STORAGE=memory \
ENGINE_RECOVERY_ENABLED=false \
ENGINE_WORKFLOW_STORAGE=memory \
ENGINE_WORKFLOW_RECOVERY_ENABLED=false \
ENGINE_WORKFLOW_NODE_MAX_REPETITIONS=14 \
ENGINE_WORKFLOW_MAX_STEPS=100 \
ENGINE_WORKFLOW_MAX_RESUME_ATTEMPTS=10 \
ENGINE_PROVIDER_SCRIPTED=true \
ENGINE_INSTRUCTIONS_ENABLED=false \
ENGINE_SKILLS_ENABLED=false \
ENGINE_SESSION_RETENTION_DAYS=0 \
ENGINE_AUDIT_RETENTION_DAYS=0 \
ENGINE_WORKSPACE=/tmp/qoc-e2e/workspace \
ENGINE_FACTORY_DATA_DIR=/absolute/path/to/qoc/qoc-config \
QUARKUS_HTTP_PORT=8095 \
java -jar quarkus/target/quarkus-app/quarkus-run.jar
```

For team coverage, build with the team profile first:

```bash
mvn -q -B -Pteam,addons-full -pl quarkus -am package -DskipTests -Djacoco.skip=true
```

Run one file:

```bash
E2E_API_URL=http://localhost:8095 \
  ./apps/reactflow/node_modules/.bin/playwright test \
  --config run/e2e/playwright.config.js \
  run/e2e/e2e-team-features.spec.js --reporter=list
```

Run the standard sequence:

```bash
E2E_API_URL=http://localhost:8095 ./run/run-all-e2e-sequential.sh standard
```

Secure/OIDC mode expects the secure server and Keycloak:

```bash
E2E_API_URL=http://localhost:8091 ./run/run-all-e2e-sequential.sh secure
```

---

## Coverage gaps (deliberate)

These features are covered by Quarkus integration/unit tests rather than this
external E2E suite:

- Team chat tools (`team_list`, `team_get`, `team_route`, `team_propose_hire`)
  are exercised at the tool/API layer, not through a live LLM.
- MCP/OAuth, A2A transport, email delivery and remote workers need external
  services and are not part of the default E2E run.
- Compaction and revert depend on provider/snapshot settings; they are covered
  by engine/Quarkus tests.
