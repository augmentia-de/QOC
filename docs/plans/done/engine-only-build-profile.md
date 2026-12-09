# Engine-only Build Profile without Workflow Runner (with Core HITL)

> **Status:** Implemented (first iteration) · 2026-12-04
> **Project:** `qoc`
> **Scope:** Maven/Quarkus build profile, core SPI, UI feature flags, core HITL
> **Related:** [`../active/hitl-implementation.md`](../active/hitl-implementation.md), [`../../../run/config/profiles/README.md`](../../../run/config/profiles/README.md), [`../../guides/01-system-overview.md`](../../guides/01-system-overview.md)

---

## 1. Goal

Provide a deployable **QOC engine-only** build that:

- contains the QOC engine, core tools, sessions, chat, agents, MCP, A2A and settings,
- does **not** contain `workflow-runner` or `workflow-runner-utils` at runtime,
- has no workflow REST API, no workflow editor, no Runs page and no workflow HITL,
- **keeps core HITL** for tool permissions and questions, including human input,
- leaves the existing full QOC app unchanged.

Implemented build command:

```bash
mvn -Pengine-only -pl quarkus -am clean package
```

Native variant:

```bash
mvn -Pengine-only,native-core -pl quarkus -am clean package -Dnative
```

The profile sets `maven.test.skip=true` because workflow tests import the
excluded workflow layer. Core HITL tests run in the default full build.

---

## 2. Non-goals for this iteration

- No new workflow engine.
- No second HITL implementation for workflows.
- No removal of workflow tables from the database.
- No change to the default full build or its tests.
- No `quarkus-core` / `quarkus-workflow` / `quarkus-engine` Maven module split.
  The source-filter profile below is the first deployable iteration. A clean
  module split remains a follow-up if the compile stubs become a maintenance
  problem. They are intentionally avoided in the final artifact.

---

## 3. Implemented architecture

```text
engine/
engine-addon-*/
workflow-runner/          full app only
workflow-runner-utils/    full app only

quarkus/                  one module, two build profiles
  src/main/java           all core + workflow sources
  engine-only profile     copies src/main/java to target/engine-only-src,
                          excludes workflow-specific classes, compiles that
                          directory instead of src/main/java
```

The engine-only artifact therefore contains no `workflow-runner` JARs and no
`de.augmentia.qoc.workflowrunner.*` classes. The core SPI (`WorkflowAgentProvider`,
`WorkflowLifecycle`) is the only workflow-facing surface in core code.

### 3.1 Excluded workflow classes in `-Pengine-only`

- `WorkflowResource`
- `WorkflowRecovery`
- `WorkflowAgentProviderBean`
- `WorkflowBeans`
- `WorkflowReflectionConfig`
- `NodeTypesResource`
- `SchemaResource`
- `AgentStoreResource`
- `AgentMarkdownExporter`
- `QocAgentConverter`

The full build compiles all of them.

---

## 4. Core SPI for workflow-specific state

Core code no longer imports workflow-runner types.

### 4.1 `WorkflowAgentView`

Neutral record in `de.augmentia.oc.engine.http.spi` with the fields needed by
chat and session code: id/name, model parameters, prompt, tools, guardrails,
hooks, schema, permissions, skills, mode and limits.

### 4.2 `WorkflowAgentProvider`

```java
public interface WorkflowAgentProvider {
    WorkflowAgentView find(String idOrName);
    List<WorkflowAgentView> list();
}
```

- Engine-only: no implementation; `Instance<WorkflowAgentProvider>` is empty.
- Full app: `WorkflowAgentProviderBean` maps `AgentStorePort` and
  `WorkflowDefinition.Agent` into `WorkflowAgentView`.

### 4.3 `WorkflowLifecycle`

```java
public interface WorkflowLifecycle {
    void importAgents();
}
```

- Engine-only: no implementation.
- Full app: `WorkflowRecovery implements WorkflowLifecycle` and delegates
  `importAgents()` to `importQocAgents()`.

### 4.4 Refactored callers

- `Engine` uses `Instance<WorkflowAgentProvider>` for workflow-agent lookup and
  `Instance<WorkflowLifecycle>` for post-reload re-import.
- `SessionResource` resolves `wf:` selectors through `WorkflowAgentProvider`
  and has no direct `AgentStorePort` injection.
- Missing/empty providers are normal in engine-only; no stub agent store and no
  startup failure.

---

## 5. Feature flags and UI

`UiConfigResource` emits:

```js
window.QOC_AUTH = {
  oidcEnabled: false,
  clientId: "qoc-ui",
  workflowsEnabled: false,
  workflowHitlEnabled: false,
  hitlEnabled: true,
  generateEnabled: false
};
```

Configuration:

```properties
qoc.workflows.enabled=${QOC_WORKFLOWS_ENABLED:true}
qoc.workflow.generate.enabled=${QOC_WORKFLOW_GENERATE_ENABLED:true}
%engine-only.qoc.workflows.enabled=false
%engine-only.qoc.workflow.generate.enabled=false
```

### 5.1 Navigation and routes

`App.tsx` always keeps `HITL` and core pages. With `workflowsEnabled=false` it
hides and does not register:

- `/workflows`, `/workflows/:id`
- `/editor`
- `/runs`
- `/agents` (workflow agent store)
- `/testbench`
- `/generate`

Direct calls to disabled paths redirect to `/chat`. The Dashboard hides
workflow/runs cards and links. The legacy core UI hides its Workflows link.

### 5.2 Chat

`ChatPage` always uses `/api/questions`; it loads `/api/agents` (workflow store)
only when workflows are enabled. Engine agents remain available through
`/api/agent`.

### 5.3 HITL page

`HITL.tsx` has three tabs:

| Tab | Engine-only | Full |
|---|---|---|
| **Fragen** | yes | yes |
| **Tool-Permissions** | yes | yes |
| **Workflow HITL** | no | yes |

- Questions: options as radio buttons, free-text answer,
  `POST /api/session/{id}/question/{questionId}/reply`.
- Permissions: action/resources/message, feedback textarea,
  `ONCE` / `ALWAYS` / `REJECT`,
  `POST /api/session/{id}/permission/{requestId}/reply`.
- The Permissions tab no longer loads workflow runs; it uses
  `/api/hitl/permissions`.
- The Workflow tab only loads `/api/hitl/tasks` when `workflowsEnabled=true`.

### 5.4 HITL nav counter

`useHitlTaskCount` always reads `/api/hitl/summary` and counts
`questions + permissions`. In the full app it additionally adds the
`/api/hitl/tasks` count. A malformed/older summary is treated as zero.

---

## 6. Core HITL backend

New core resource:

```http
GET /api/hitl/summary
→ { "questions": 2, "permissions": 1, "workflowTasks": 0 }
```

```http
GET /api/hitl/permissions
→ { "data": [ { id, sessionId, action, resources, save, message } ] }
```

Implementation:

1. `SessionAccessGuard` supplies user/admin.
2. `Engine.listSessions(user, admin)` selects visible sessions.
3. `Engine.pendingPermissions(session.id())` aggregates pending approvals.
4. `WebQuestionSource.listPending()` counts visible questions.

Core endpoints kept in engine-only:

- `/api/questions`
- `/api/session/{id}/question`
- `/api/session/{id}/question/{questionId}/reply`
- `/api/session/{id}/permission`
- `/api/session/{id}/permission/{requestId}/reply`
- `/api/hitl/summary`
- `/api/hitl/permissions`

`WebApprovalSource` timeout is configurable:

```properties
engine.approval.interactive-timeout-seconds=${ENGINE_APPROVAL_INTERACTIVE_TIMEOUT_SECONDS:300}
%engine-only.engine.approval.interactive-timeout-seconds=3600
```

### 6.1 Question tool in engine-only

Because `engine.addon.question.enabled` is a build-time gate, the
`engine-only` profile sets:

```properties
%engine-only.engine.addon.question.enabled=true
%engine-only.engine.permission.ask-mode=interactive
%engine-only.engine.approval.interactive-timeout-seconds=3600
```

The engine-only smoke test confirmed `question` is registered in `/api/tool`.

---

## 7. Endpoint matrix (engine-only artifact)

Absent (404), verified:

- `/api/workflows`
- `/api/workflows/runs`
- `/api/agents`
- `/api/hitl/tasks`
- `/api/node-types`
- `/api/schema/*`

Available, verified:

- `/api/health/live`
- `/api/session`
- `/api/tool` (includes `question`)
- `/api/questions`
- `/api/hitl/summary`
- `/api/hitl/permissions`
- `/config.js`

---

## 8. Verification

### 8.1 Build

```bash
mvn -Pengine-only -pl quarkus -am clean package
```

Result: success. `quarkus/target/quarkus-app/lib` contains no
`*workflow*` JAR; `quarkus/target/classes` contains no
`de/augmentia/qoc/workflowrunner/**` classes and no workflow resources.

### 8.2 Runtime smoke (memory, scripted provider)

```bash
ENGINE_STORAGE=memory ENGINE_RECOVERY_ENABLED=false \
ENGINE_WORKFLOW_STORAGE=memory ENGINE_WORKFLOW_RECOVERY_ENABLED=false \
ENGINE_PROVIDER_SCRIPTED=true ENGINE_WORKFLOW_NODE_MAX_REPETITIONS=14 \
java -jar quarkus/target/quarkus-app/quarkus-run.jar
```

Observed:

- `config.js` → `workflowsEnabled:false`, `workflowHitlEnabled:false`,
  `hitlEnabled:true`, `generateEnabled:false`
- `/api/hitl/summary` → `{"questions":0,"permissions":0,"workflowTasks":0}`
- `/api/hitl/permissions` → `{"data":[]}`
- `/api/session` creates a session
- `/api/tool` includes `question`
- workflow endpoints return 404

### 8.3 Tests

- `PermissionResourceTest` covers durable pending permissions and the new
  `/api/hitl/permissions` + `/api/hitl/summary` endpoints.
- `WorkflowApiTest` covers the full-app workflow HITL endpoints
  `/api/hitl/tasks`; `HitlResource` uses `@Path("/api")` with method-level
  `/hitl/...` paths so it does not shadow `WorkflowResource`.
- Full Quarkus module: 167 tests, 0 failures, 23 skipped.
- `QuestionResourceTest` covers question listing and reply.
- `UiConfigResourceTest` covers `workflowsEnabled`, `workflowHitlEnabled`,
  `hitlEnabled` and `generateEnabled`.
- React: `npm test` (15 tests) and `npm run typecheck` pass.

### 8.4 Full app

The default full build compiles and the targeted HITL tests pass. The full app
still includes workflow APIs and the workflow HITL tab.

---

## 9. Remaining follow-ups

- Clean Maven module split (`quarkus-core`, `quarkus-workflow`,
  `quarkus-engine`) instead of source filtering.
- Engine-only test source filtering so `-Pengine-only test` can run core tests
  instead of skipping all tests.
- A separate engine-only Vite entry to remove workflow/ReactFlow code from the
  shipped JS bundle; the current runtime flag disables the UI but does not
  tree-shake those modules.
- PostgreSQL-backed engine-only smoke test.
- Native engine-only smoke test.
- Optional direct `PendingApprovalSql.pendingAll` query for large deployments.

---

## 10. Acceptance checklist

- [x] `mvn -Pengine-only -pl quarkus -am clean package` succeeds.
- [x] Engine-only runtime has no `workflow-runner` / `workflow-runner-utils`
  JARs.
- [x] Engine-only runtime has no `de/augmentia/qoc/workflowrunner/**` classes.
- [x] Engine-only app starts with memory storage and scripted provider.
- [x] `GET /api/health/live` works.
- [x] `GET /api/session`, `/api/tool`, `/api/questions`, `/api/hitl/summary`
  work.
- [x] Workflow endpoints and `/api/agents` return 404.
- [x] Core HITL questions and permissions are available with input fields.
- [x] Full app still compiles and its targeted HITL tests pass.
- [ ] Engine-only UI bundle without workflow/ReactFlow chunks (deferred).
- [ ] Engine-only PostgreSQL/native smoke (deferred).
