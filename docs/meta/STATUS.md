# Documentation Status

> **Status:** 2026-12-04 (docs check + generated test inventory)
> **Reference:** QOC Java engine under `qoc/`.
> **Purpose:** Quick overview of which documents are specification, implementation
> or working material. The status is a documentation statement, not a substitute
> for build and test results.

## Status legend

| Status | Meaning |
|---|---|
| `implemented` | Spec is implemented in code; build/tests remain authoritative |
| `partial` | Parts are implemented or coverage is not fully verified |
| `spec-only` | Specification exists, implementation still missing |
| `reference` | Analysis/reference material, not an operative spec |
| `working` | Working catalog or decision register, no commitment |

## Operative specification

| Area | Document | Status | Note |
|---|---|---|---|
| Session engine | [`spec/session-engine/`](../spec/session-engine/README.md) | `implemented` | M0–M14 per [`ROADMAP.md`](./ROADMAP.md); build remains authoritative |
| Tools – base families | [`spec/tools/`](../spec/tools/README.md) | `implemented` | Filesystem, Bash, MCP |
| Tools – Subagent | [`spec/tools/07-subagent.md`](../spec/tools/07-subagent.md) | `implemented` | `SubagentTool`/`SubagentRunner` available |
| Tools – Remote Shell | [`spec/tools/08-remote-shell.md`](../spec/tools/08-remote-shell.md) | `spec-only` | `download`/`upload` incl. recursive copy not yet implemented |
| Permissions | [`spec/permissions/`](../spec/permissions/README.md) | `implemented` | Rule chain and effect matrix |
| Provider | [`spec/provider/`](../spec/provider/README.md) | `implemented` | Classification, budget, cache, event stream |
| Persistence | [`spec/persistence/`](../spec/persistence/README.md) | `implemented` | SQLite/PostgreSQL adapter |
| Operations | [`spec/betrieb/`](../spec/betrieb/README.md) | `implemented` | HTTP/SSE, skills, credentials |
| Quality | [`spec/qualitaet/`](../spec/qualitaet/README.md) | `partial` | Engine + Quarkus ArchUnit green, including the dedicated `core.wiring` rule (A2, 2026-11-22); coverage 80.26% (2026-11-22); JaCoCo 0.80 check is bound to `mvn verify` and enforced by CI (2026-12-04) |
| Agents | [`spec/agents/`](../spec/agents/README.md) | `implemented` | Catalog, tool restrictions, MCP scoping |
| Agents – SDLC workflow | [`spec/agents/05-aisdlc-workflow.md`](../spec/agents/05-aisdlc-workflow.md) | `partial` | SDLC process as a deterministic workflow graph (SDW-01…08); ConditionEvaluator implemented (Phase 1), graph compiler checks outstanding |
| OIDC/Auth0 | [`spec/betrieb/04-oidc-auth0.md`](../spec/betrieb/04-oidc-auth0.md) | `spec-only` | Auth0 as OIDC provider (planned) |
| Optimization | [`engineering/optimization.md`](../engineering/optimization.md) | `working` | Working catalog, no obligation |
| Diagrams | [`diagrams/`](../diagrams/README.md) | `reference` | Architecture and data flow diagrams |

## Extensions (over OpenCode)

| Feature | Document | Status | Note |
|---|---|---|---|
| OC-plus overview | [`guides/19-enterprise-readiness.md`](../guides/19-enterprise-readiness.md) | `reference` | Extensions over OpenCode |
| Enterprise readiness | [`guides/19-enterprise-readiness.md`](../guides/19-enterprise-readiness.md) | `working` | Four pillars + implementation plan |
| Async approvals | [`plans/active/async-approval.md`](../plans/active/async-approval.md) | `partial` | Phases 1+2+3 implemented; suspend/resume + tool result cache live |
| Skills | [`guides/07-skill-loading.md`](../guides/07-skill-loading.md) | `implemented` | BM25, per-agent allow/deny/prompt |
| A2A | [`guides/08-a2a-client-and-server.md`](../guides/08-a2a-client-and-server.md) | `implemented` | Client + opt-in Server |
| Server/Serverless-Modi | [`guides/03-deployment-modes.md`](../guides/03-deployment-modes.md) | `partial` | Server implemented; serverless fetch/inline config implemented, leaf policy/ephemeral cleanup planned; worker planned |
| AWS ECS minimal | [`deployment/04-aws-ecs-minimal.md`](../deployment/04-aws-ecs-minimal.md) | `implemented` | Test-Stack (ECS/Fargate/EFS/Neon) |
| AWS Lambda Serverless | [`deployment/05-aws-lambda-serverless.md`](../deployment/05-aws-lambda-serverless.md) | `spec-only` | Lambda-specific (planned) |
| Webhook Guardrail | [`guides/04-security.md`](../guides/04-security.md) | `partial` | Specification + service |
| SDLC-Workflow-Graph | [`engineering/Workflow-SDLC.md`](../engineering/Workflow-SDLC.md) | `working` | Complete definition (Nodes/Edges/Agents); migration plan Phase 1 (ConditionEvaluator) done 2026-11-14 |
| Workflow engine | [`engineering/engineering/workflow.md`](../engineering/workflow.md) | `implemented` | `workflow-runner`: graph compiler, executor, stores (memory/SQLite/Postgres), sub-workflows, context agents, node contracts, structured output, `verifyOnStop`, workflow generator |
| Configurable nodes | [`guides/20-configurable-nodes.md`](../guides/20-configurable-nodes.md) | `implemented` | YAML descriptors, handler presets, `node_types/*.yaml`, per-run catalog snapshot, `/api/node-types/reload`; no external node JARs |
| Workflow UI | [`engineering/engineering/workflow.md`](../engineering/workflow.md) | `implemented` | ReactFlow editor under `/workflow/`: workflows, runs, agents, MCP servers, settings, i18n, mobile |
| RBAC & security | [`engineering/Workflow-OIDC.md`](../engineering/Workflow-OIDC.md) | `partial` | Principal propagation, HMAC tool tokens, `SecureRest`, A2A OIDC, system-token, `ownerId`/`rolesAllowed`, execution/session guards; local Keycloak. Auth0 mapping and full OIDC phases remain spec-only |
| Structured output | [`engineering/engineering/core.md`](../engineering/core.md) | `implemented` | Java/YAML/OpenAPI schema sources, `strict` flag, automatic `contextRefs`, configurable output limit |
| MCP server persistence | [`engineering/MCP-UI-Integration.md`](../engineering/MCP-UI-Integration.md) | `implemented` | V12 migration, `SqlMcpServerStore`, CRUD/reload API, UI page |
| ACP adapter | [`plans/active/acp-adapter.md`](../plans/active/acp-adapter.md) | `partial` | Phase 2–5: JSON-RPC over stdio, session/new, prompt, cancel, load, list, delete, close, config, mode, auth; Phase 6 tests outstanding |
| Context agents | [`engineering/engineering/workflow.md`](../engineering/workflow.md) | `implemented` | `compactAfterRun`, compact nodes, `engine.context.default-task` (default `start`) |
| Tool configuration | [`plans/active/tool-configuration.md`](../plans/active/tool-configuration.md) | `implemented` | Dynamic tool list, presets, permission-check endpoint, `rolesAllowed` vs `permissions`, least-privilege default |
| Deployment – native memory | [`deployment/README.md`](../deployment/README.md) | `implemented` | `deploy/gcp-native-memory` (no DB), native memory runner, GCP/AWS ECS |
| Deployment – Keycloak | [`deployment/README.md`](../deployment/README.md) | `implemented` | Local Keycloak (`deploy/keycloak`, `deploy/docker-oidc-native`); Auth0 remains spec-only (`deployment/03-gcp-auth0.md`) |
| Resilience & retry | [`engineering/resilience.md`](../engineering/resilience.md) | `partial` | Error classification, retry policy, loop detector, webhook alerter, optional LLM triage; `SessionWake` is an intentional no-op |
| In-memory runtime | [`engineering/engineering/storage.md`](../engineering/storage.md) | `implemented` | All storage/coordination ports replaceable by in-memory adapters (no restart recovery) |
| Memory/storage analysis | [`guides/14-memory-and-storage.md`](../guides/14-memory-and-storage.md) | `reference` | Memory and DB/file storage during a task |
| Saga / Undo (M1–M4) | [`plans/done/saga-undo-tools.md`](../plans/done/saga-undo-tools.md) | `implemented` | Contract, registry, generated `undo_<tool>`, Engine wiring; reference pairs `write → delete` and `git_worktree_create → git_worktree_remove`; test counts in [`TEST-INVENTORY.md`](./TEST-INVENTORY.md) |
| Saga orchestration (M5–M10) | [`plans/active/saga-orchestration.md`](../plans/active/saga-orchestration.md) | `spec-only` | Complete saga: scope, durable compensation state machine, recovery, backup/restore, REST/UI; opt-in via `SagaPolicy` (`off/manual/observe/best-effort/strict`) |

## Cross-cutting

| Document | Purpose |
|---|---|
| [`INDEX.md`](./INDEX.md) | Role-based entry |
| [`spec/CONVENTIONS.md`](../spec/CONVENTIONS.md) | Writing and structure rules for specs |
| [`spec/INVARIANTS.md`](../spec/INVARIANTS.md) | Register of invariant prefixes and sources |
| [`open-questions.md`](./open-questions.md) | Decision register (mostly decided) |
| [`ROADMAP.md`](./ROADMAP.md) | Implementation order M0–M14 |
| [`FUTURE-WORK.md`](./ROADMAP.md) | Planned and not-yet-implemented parts |
| [`deployment/`](../deployment/README.md) | Deployment documentation (GCP, AWS, Docker) |

## Maintenance rule

When changing any spec or milestone:

1. Check status in this file.
2. Update affected README indices.
3. Run `node docs/tools/check-docs.mjs`.
4. For code changes, additionally run `mvn test` in `qoc/`.

---

## Consolidated: Feature Inventory (former `docs/meta/STATUS.md`)

> **Current inventory:** [`FEATURES.md`](../FEATURES.md). The section below is
> kept as a historical snapshot (2026-11-22) and is not the current feature list.

# Features – QOC Engine and Workflow Runner

> **Purpose:** Compact feature inventory of the current state.
> **Focus:** Isomorphic loop and database/persistence.
> **Status:** Engine M0–M14 implemented; workflow mode and workflow runner are active;
> RBAC/security, ACP, structured output, MCP server persistence, tool configuration and
> saga/undo MVP added (2026-11-22).
> **Sources:** Code under `../engine/`, `../workflow-runner/`, `../quarkus/`
> as well as `./spec/` and `./engineering/`.

## Contents

- [1. Architecture](#1-architecture)
- [2. Isomorphic Loop](#2-isomorphic-loop)
- [3. QOC Engine](#3-qoc-engine)
- [4. Workflow Runner](#4-workflow-runner)
- [5. Database and Persistence](#5-database-and-persistence)
- [6. Implemented vs. Concept](#6-implemented-vs-concept)
- [7. References](#7-references)

---

## 1. Architecture

| Component | Role |
|---|---|
| **QOC Engine** (`engine/`) | Pure Java core: sessions, context, LLM steps, tools, permissions, compaction, recovery, journal. |
| **QOC Quarkus Skin** (`quarkus/`) | REST/SSE, chat UI, agent config, MCP, A2A, workflow API. |
| **Workflow Runner** (`workflow-runner/`) | Validate, store, execute, and resume ReactFlow graphs. |
| **Database** | Event log as truth, projections, claims, specifications, HITL, tool artifacts. |

The engine is the runtime. The workflow runner is a **step provider** for
the same engine. This yields the isomorphic loop.

---

## 2. Isomorphic Loop

### 2.1 One Loop, Two Modes

`QocEngine.runPrompt(...)` decides based on the arguments:

```java
LoopMode loopMode = (workflowStepProvider != null && workflowContext != null)
        ? LoopMode.WORKFLOW : LoopMode.AGENT;
```

```mermaid
flowchart TD
    A[runPrompt] --> B{LoopMode}
    B -->|AGENT| C[ContextBuilder + Step.run]
    C --> D[LLM + Tool Calls]
    D --> E[StepResult]
    B -->|WORKFLOW| F[WorkflowStepProvider.provideStep]
    F --> G[NodeDispatcher]
    G --> H[Child-Agent-Session / Tool / HITL]
    H --> E
    E --> I{Terminal?}
    I -->|no| B
    I -->|yes| J[EngineResult + Journal]
```

| Aspect | **Agent mode** | **Workflow mode** |
|---|---|---|
| Step source | `Step.run(...)` → LLM | `WorkflowStepProvider.provideStep(...)` → graph node |
| Result | `StepResult.Finished` incl. tool calls | `StepResult.Finished` with text, no tool calls |
| End | no tool calls / TurnPolicy / Verify-on-Stop | explicit `StepResult.WorkflowDone` |
| LLM call | directly in the loop | inside the node, usually as a **child session** |
| Limits | `agent.maxSteps`, TurnPolicy | `workflowMaxSteps` + node circuit breaker |
| Compaction | automatic possible | not in the workflow loop; error → "insert a compact node" |
| Shared | Session, claim, journal, live SSE, `EngineResult`, Paused/Failed | identical |

**The loop itself is identical:** `while`, `stepNo`, `StepResult`,
`EngineResult`, journaling and claim release. Only the source of the next
step is swapped.

### 2.2 Workflow Mode in Detail

- `WorkflowStepProviderImpl.provideStep(...)` delivers exactly one
  node step per call.
- The provider sets `currentNodeId` **only after success** — a retry
  re-executes exactly the interrupted node.
- On `Paused` → `StepResult.Paused`; on error → `StepResult.Failed`.
- On `WorkflowDone` the engine ends the loop successfully.
- After `workflowMaxSteps` without `WorkflowDone` → error.
- Node repetitions are counted per node; after
  `workflowNodeMaxRepetitions` the circuit breaker kicks in.
- In workflow mode the following are **skipped**: preflight, TurnPolicy,
  Verify-on-Stop, forced final LLM step, automatic compaction.

### 2.3 Navigation in the Graph

`getNextNodeId(...)`:

1. `currentNodeId == null` → start node.
2. No outgoing edge → `DONE`.
3. Exactly one edge → its target.
4. Multiple edges → first edge whose `condition` matches.
5. Otherwise → first edge.
6. Dynamic override via `state.nextNode`.
7. `DONE` or unknown node → workflow end or error.

### 2.4 Node Types

The workflow runner supports 16 backend node types (14 of them in the ReactFlow editor;
`guard` and `inject` are backend types, but not in the editor palette):

`agent`, `context_agent_executor`, `decision`, `start`, `hitl`,
`subworkflow`, `fork`, `join`, `loop`, `compact`, `guard`, `inject`,
`classify`, `mcp_call`, `rest_call`, `end`

Important semantics:

- **`agent`**: starts a child session, runs `QocEngine.runPrompt(...)`,
  returns `NodeResult.childSessionId`.
- **`context_agent_executor`**: builds context per policy `FULL`, `ARTIFACTS`
  or `CUSTOM` and checks the budget.
- **`decision` / `classify`**: evaluates branches or typed
  classification.
- **`hitl`**: pauses durably; `approvalId` is journaled.
- **`loop`**: `maxIterations`, `nextNode` override.
- **`guard` / `inject` / `compact`**: correction rounds, context injection,
  context compaction.
- **`mcp_call` / `rest_call`**: external tools and HTTP.
- **`subworkflow`**: runs the referenced workflow as a nested run (depth limit 3).
- **`fork` / `join`**: structural graph nodes; execution remains
  step-based.

### 2.5 Run Identity, Pause, and Resume

- A workflow run is a **normal session** with title
  `workflow:<workflowId>`.
- There is **no `workflow_run` table**.
- Run state is stored as events in the engine journal:
  `WorkflowRunStarted`, `WorkflowNodeStarted`, `WorkflowNodeCompleted`,
  `WorkflowNodeFailed`, `WorkflowRunResumed`, `WorkflowRunFinished`,
  `WorkflowRunFailed`.
- `WorkflowRunJournal.load(...)` replays these events and reconstructs:
  node outputs, workflow state, `currentNodeId`, child session IDs,
  resume count, and status.
- `WorkflowExecutor.resume(...)` loads the matching definition version via
  `definitionVersion` / `contentHash`, releases a stale claim, and
  continues the run at the last successful node.
- `WorkflowRecovery` scans up to 200 runs on startup and automatically
  resumes interrupted runs — limited by
  `engine.workflow.max-resume-attempts` (default 10).

---

## 3. QOC Engine

| Area | Features |
|---|---|
| **Sessions** | Create, list, delete, owner/project, execution mode, workspace root, paused prompt, archiving. |
| **Durable Execution** | Event log, claims, resume counter, crash recovery, session inbox with `STEER`/`QUEUE`. |
| **Context** | System prompt, `AGENTS.md`/`CLAUDE.md`, `SYSTEM.md`/`APPEND_SYSTEM.md`, history, conversation folding, title generation, prompt cache key. |
| **Compaction** | Automatic on overflow, manual, epoch/instruction semantics, context window. |
| **Revert/Snapshots** | Session snapshots, file snapshots, commit/abort. |
| **Skills** | Scan, frontmatter, progressive disclosure, 2,000-char description / 50,000-char body limits, `allow`/`deny`/`max`, hidden skills. |
| **Tools** | `read`, `write`, `edit`, `patch`, `glob`, `grep`, `shell` (incl. PTY/background/timeout), process tools, web fetch, Firecrawl, secure REST, skills, todos, questions, worktrees, subagent/task, MCP, A2A, email, remote shell, `submit_result`. |
| **MCP** | Stdio/HTTP, tools, resources, discovery, OAuth, server manager, UI-registered servers. |
| **A2A** | External agents as tools, agent card cache, discovery, opt-in JSON-RPC server. |
| **Permissions** | Deny-by-default, wildcards, last matching rule, `deny > ask > allow`, saved approvals, ask modes, shell scanner, directory boundaries. |
| **HITL** | Approval pause, approval URL, durable `pending_approval`, question requests via UI/email. |
| **Provider** | OpenAI-compatible adapter, streaming, event translation, error classification, retry/backoff. |
| **Resilience** | Loop detector, triage, preflight checks, webhook alerts, step timeout, turn budgets (tool calls/tokens/wall time), forced final answer. |
| **Verify-on-Stop** | Declarative rules, `CONTINUE`/`FAIL`/`WARN`, check before turn end. |
| **Agent Config** | Model, temperature, max tokens, top-p, tools, guardrails, hooks, JSON output, response schema, mode, skills, roles, max steps. |
| **Guardrails** | External webhook guardrail (block/allow/rewrite/redact/ask); no declarative rule engine. |
| **Credentials** | Integrations, active connection, OAuth renewal, env fallback. |
| **Observability** | SSE live stream, OpenTelemetry, rotating LLM trace, cost/token accounting. |
| **Operations** | Memory/SQLite/PostgreSQL, Docker (JVM/native), systemd, Quarkus Dev Services. |
| **Outer Skin** | REST/SSE, chat UI under `/core`, agent selector, MCP/A2A endpoints, workflow API. |

---

## 4. Workflow Runner

| Area | Features |
|---|---|
| **Graph Model** | ReactFlow format: nodes, edges, positions, branches, handles, agents, `inputSchema`, `systemPrompt`, owner. |
| **Node Types** | 16 types, incl. agent, context, HITL, MCP, REST, guard, loop, and classification nodes. |
| **Execution** | Stepwise navigation, conditions, loops, subworkflow expansion, fork/join, HITL pause, dynamic `nextNode`. |
| **Data Flow** | Node outputs, `lastResult`, `lastStatus`, state deltas, artifacts, context include/exclude, `_initialInput`, `_lastStructuredResult`. |
| **Templates** | Placeholder/condition validation, strict resolution, unknown references as errors. |
| **Contracts** | `inputSchema` validation, `outputContract`, `strict` mode, JSON schema conversion (Java record, Java source, OpenAPI, YAML). |
| **Context** | `ContextAssembler` with `FULL`/`ARTIFACTS`/`CUSTOM`, `ContextBudgetGate`, `ContextRefResolver`. |
| **Validation** | `GraphCompiler`: node types, IDs, edges, agent refs, at least one `end`, cycle detection, template checks, **SDW-03 budget binding**, **SDW-07 gate bypass**. |
| **Security** | Max steps, node circuit breaker, RBAC via `rolesAllowed`, owner checks, HITL gates. |
| **Persistence** | Workflow definition + immutable versions + content hash + expanded graph snapshot. Backends: `file`, `memory`, `sqlite`, `postgres`. |
| **Agent Storage** | Global agent definitions (SSOT), reference by ID/name, import from QOC config/Markdown, generated agents with `gen-...` IDs. |
| **Run Lifecycle** | `WorkflowExecution` with run ID/session ID/status; resume from journal; automatic recovery on startup. |
| **HTTP API (Standalone)** | `GET /health`, `/agents` CRUD, `/workflows` CRUD, `/workflows/validate`, `/workflows/:id/versions`, `/workflows/run`, `/workflows/generate`. Port `8097`. |
| **HTTP API (Quarkus)** | Additionally `/api/workflows/runs`, `/api/workflows/runs/{runId}`, `/api/workflows/runs/{runId}/resume`; owner/access guard on definitions, run/resume endpoints currently without ownership check. |
| **Generation** | Prompt → LLM → strip fences → parse steps → build graph → validate → persist agents → save. |
| **Check Tools** | `test_runner`, `hash_checker` for SDLC/check nodes. |
| **SDLC** | Graph invariants for gates, budgets, delta classification; workflow SDLC documentation. |

---

## 5. Database and Persistence

### 5.1 Principles

1. **The event log is the truth.** Everything else is a projection.
2. **One transaction, one aggregate.** Event + projections arise together.
3. **Do not duplicate state.**
4. **No table without a writer.**
5. **Projections are idempotent and reconstructable from the log.**

```mermaid
erDiagram
    session ||--o{ event : journal
    session ||--o{ session_message : projection
    session ||--o{ session_inbox : inbox
    session ||--o| session_claim : claim
    workflow_definition ||--o{ workflow_version : versions
```

### 5.2 Backends and Migrations

- **Memory**, **SQLite**, **PostgreSQL** — configurable per port via
  `StorageKind`.
- Flyway migrations **V1–V12** for PostgreSQL and SQLite.
- PostgreSQL uses `jsonb`, `timestamptz`, `bigserial`; SQLite uses the
  corresponding dialect variant.
- Workflow specs and agent specs may additionally reside as **files** or
  **in-memory**; Quarkus wiring chooses the engine backend via `auto`.

### 5.3 Tables by Group (current state: 22 tables)

| Group | Tables | Purpose |
|---|---|---|
| **Protocol** | `event`, `event_sequence` | Event log, sequence counter per aggregate. |
| **Session/Execution** | `session`, `session_claim`, `resume_counter`, `session_message`, `session_inbox` | Metadata, claim against concurrent execution, resume counter, chat history, `STEER`/`QUEUE` inbox. |
| **Rights/Credentials** | `saved_approval`, `credential` | Stored approvals, active integration (at most one active per integration). |
| **Instructions** | `instruction_state`, `instruction_entry`, `instruction_blob` | Dynamic instructions, deltas, blob deduplication. |
| **Tools/Artifacts** | `tool_output`, `tool_result_cache`, `snapshot`, `snapshot_file` | Tool outputs, idempotent tool execution, undo snapshots. |
| **HITL** | `pending_approval`, `question_request` | Durable approvals and questions (UI + email), token/deadline/status. |
| **Specifications** | `workflow_definition`, `workflow_version`, `agent_definition`, `mcp_server` | Workflow graph + versions + content hash, agent SSOT, UI-registered MCP servers. |

### 5.4 Workflow and DB: No Run Table

This is the most important DB point for the isomorphic loop:

- A workflow run is a **session**.
- The run state lives in `event` as `WorkflowRun*` events.
- `session_message` is the chat/history projection, **not** the
  workflow state.
- `WorkflowContext` is a **runtime object** and is restored from the journal.
- `workflow_definition` / `workflow_version` store only the
  **specification**, not the run.
- `WorkflowRunJournal` deliberately has **no run table**: it replays the
  session's events and scans workflow sessions via the title prefix
  `workflow:`.

### 5.5 Further DB Properties

- `session` contains, among others, `execution_mode`, `state`, `workspace_root`,
  `instance_id`, `retain`, `paused_prompt`, `owner_id`.
- `session_inbox.delivery` is restricted to `steer` or `queue`.
- `pending_approval` has token, channel, decision, feedback;
  `question_request` has `token_hash`, deadline, and status.
- `tool_output` was extended with `session_id`, `artifact_id`, `media_type`, `sha256`,
  `size`.
- `workflow_definition` and `workflow_version` carry `content_hash`;
  versions are immutable.
- `agent_definition` is the SSOT for agents; `mcp_server` stores
  UI-registered servers.
- `SystemMessage` is a `session_message.type` value — **no separate
  table**.

### 5.6 Spec vs. Migrations

The persistence spec partially describes a target model with different names:

- Spec: `session_v2`, `permission`, `project`, `worktree`
- Migrations: `session`, `saved_approval`, no `project`/`worktree` tables

This is not a contradiction in the loop, but important when you rely on "the
DB spec": **the current code follows migrations V1–V12, not the older
spec naming one-to-one.**

---

## 6. Implemented vs. Concept

**Implemented:**

- Engine M0–M14.
- Agent mode and workflow mode in the same `QocEngine` loop.
- Workflow runner with graph validation, execution, resume, and recovery.
- Workflow, agent, and MCP specs in DB or files.
- Quarkus workflow API and standalone runner.
- RBAC/security (core): Principal propagation, HMAC tool tokens, `SecureRest`, A2A/MCP token
  forwarding, `Principal.system()`, system-token auth, `ownerId`/`rolesAllowed`, guards.
- Structured output: Java/YAML/OpenAPI schema sources, `strict` flag, automatic
  `contextRefs`, configurable output limit.
- MCP server persistence (V12, `SqlMcpServerStore`, CRUD/reload API + UI).
- ACP adapter (Phase 2–5; JSON-RPC over stdio; session/prompt/cancel/load/list/delete/
  close/config/mode/auth).
- Tool configuration: dynamic tool list, presets, permission-check endpoint,
  `rolesAllowed` vs `permissions`.
- Saga/undo MVP: generated `undo_<tool>`, `write → delete` (creations only),
  `git_worktree_create → git_worktree_remove`; complete saga plan in `plans/active/saga-orchestration.md`.

**Spec/concept only (do not count as features):**

- **Temporal integration was removed.** The standalone runner uses an in-memory
  `QocEngine`; `temporal/` and `temporal-ui/` are no longer part of the build.
- **Runtime plan adaptation / goal-driven planning**: `RequirementChecker`,
  `RuntimePlan`, `AdaptationPlan`, `PlanValidator` do not yet exist as
  code.
- **`project`/`worktree` tables** from the persistence spec are not present
  in the current migration state.
- **`workflow_run` table** deliberately does not exist.
- **Complete saga orchestration (M5–M10)**: scope, durable compensation,
  recovery, backup/restore, REST/UI — plan only.
- **Task-level SAGA** (`engineering/engineering/orchestration.md`) and **Directory-Scoping** are concepts/
  plans.
- **Auth0 mapping / full OIDC phase set**: core RBAC is implemented; Auth0 remains
  spec-only (`deployment/03-gcp-auth0.md`).
- **ACP Phase 6 tests**: the adapter (Phase 2–5) is implemented; the test phase is
  outstanding.

---

## 7. References

| Topic | Path |
|---|---|
| Engine loop | `../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java` |
| Step results | `../engine/src/main/java/de/augmentia/oc/engine/runtime/step/StepResult.java` |
| Workflow provider | `../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java` |
| Node dispatch | `../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java` |
| Graph validation | `../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/validation/GraphCompiler.java` |
| Run journal | `../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunJournal.java` |
| Workflow execution | `../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java` |
| DB migrations | `../engine/src/main/resources/db/migration/` |
| Persistence spec | `./spec/persistence/` |
| Workflow docs | `./engineering/engineering/workflow.md` |
| Workflow SDLC | `./engineering/Workflow-SDLC.md` |
| RBAC / OIDC | `./engineering/Workflow-OIDC.md` |
| Structured output | `./engineering/engineering/core.md` |
| MCP UI integration | `./engineering/MCP-UI-Integration.md` |
| ACP adapter | `./plans/active/acp-adapter.md` |
| Tool configuration | `./plans/active/tool-configuration.md` |
| Saga/undo MVP | `./plans/done/saga-undo-tools.md` |
| Complete saga plan | `./plans/active/saga-orchestration.md` |
---

## Consolidated: Plan Status Overview (former `docs/meta/STATUS.md`)

# Plan Status Overview

Generated: 2026-11-22

## Done (fully implemented)

| File | Status |
|---|---|
| `plans/done/Hybrid.md` | Implemented — context_agent_executor node, systemPrompt, initialPrompt, compactionEnabled, buildFullContext, tests |
| `plans/done/WorkflowMode-ContextAgent.md` | Implemented — ArtifactRef/Store, ContextAssembler, guard/inject nodes, dynamic jumps, postGuard, ContextBudgetGate |
| `plans/done/ext-02-provenance-governance.md` | Implemented (core) — Domain, Port, Adapter (SQL+SQLite+InMemory), DataPolicy, HTTP endpoint, Provenance capture. Open: ContextBuilder block IDs, Provider modelRef/promptHash, UI view | Implemented — ArtifactRef/Store, ContextAssembler, guard/inject nodes, dynamic jumps, postGuard, ContextBudgetGate |
| `plans/done/ext-01-execution-isolation.md` | Implemented (S1-S4, S6) — SandboxedFileSystem, EgressProxy, SandboxLifecycle, SandboxReconciler, config. Open: S5 MicroVM, reconciler wiring, integration tests | Implemented — ArtifactRef/Store, ContextAssembler, guard/inject nodes, dynamic jumps, postGuard, ContextBudgetGate |
| `plans/done/ext-03-semantic-memory.md` | Implemented — Domain, Port, Adapter, Tools, Retrieval (BM25 + Feature-Hashing + RRF), ContextBuilder, Scope, Operator-API, Retirement-Audit/Retention, Importer, Tier-0/opt-in LLM-Extraktion, Tags/Inject-Tags, UI, Consolidation, Metriken, DB-Version, Conflict-Policy, Contract-Tests und eingebauter Artefakt-Purge. Boundary: In-Memory-Sharing ist JVM-lokal; prozessübergreifend SQL. |
| `plans/done/mobile-workflow-ui.md` | Implemented — Mobile support in reactflow (useIsMobile, responsive layout) |
| `plans/done/node-data-contracts-and-context-economy.md` | Implemented — All 8 phases (0-7), node data contract, tool outcomes, context economy |
| `plans/done/node-data-contracts-progress.md` | Implemented — Progress tracking for above plan |
| `plans/done/qoc-weaknesses-remediation.md` | Implemented — P0 (security/core) + P1 (performance/observability) done; P2 deferred |
| `plans/done/reactflow-menu-pages.md` | Implemented — All 10+ pages ported (Workflows, Agents, MCP, Generate, Runs, Observe, HITL, Testbench, Settings, Dashboard) |
| `plans/done/saga-undo-tools.md` | Implemented — M1-M4 (contract, registry, compensator, Engine wiring, tests); M5 deferred |
| `plans/done/strict-structured-outputs.md` | Implemented — Approach B (strict on ToolSpecification) via `qoc.structured-output.strict` flag |
| `plans/done/structured-output-schema-integration.md` | Implemented — Java source parsing, YAML parsing, SchemaResource endpoints, UI, tests |
| `plans/done/tool-call-leak-detection-and-retry.md` | Implemented — Tool-call leak detection, repair, retry |
| `plans/done/typesafe-decision-model-integration.md` | Implemented — `classify` node type, TypeSafeDecisionClient, tests |
| `plans/done/workflow-generate.md` | Implemented — WorkflowGenerator, WorkflowPlanParser, GenerateConfig, POST /workflows/generate, UI |

## Partially implemented

| File | Status |
|---|---|
| `plans/active/acp-adapter.md` | Partial — Transport + session CRUD (~30%); missing event translator, permission/elicitation bridges, advanced features, tests |
| `plans/active/async-approval.md` | Partial — Phase 1 (infra) done; Phase 2 (suspend/resume) partial; Phase 3 (granular) not started |
| `plans/active/rbac-implementation-plan.md` | Partial — Steps 1-7 done; Step 8 partial (ownerId only in WorkflowRunStarted); Steps 9-12 not done |
| `plans/active/subagent-crash-recovery.md` | Partial — Step 1 done; Step 2 (exact resume, durable invocation, turn checkpoint) open |
| `plans/active/tool-configuration.md` | Partial — Core (dynamic fetch, two-pane, permission chips, rule editor, presets) done; virtualization, accessibility, tests open |
| `plans/active/verify-on-stop-guards.md` | Partial — Data model, 1/3 loop points, prompt injection done; 2 loop points, exporter, paramPattern, tests open |

## Not implemented / Draft / Concept / Backlog

| File | Status |
|---|---|
| `plans/active/saga-orchestration.md` | Draft — M5-M10 not implemented (depends on saga-undo-tools M1-M4) |
| `plans/next/qoc-engineering-hardening.md` | In progress — P0/QP-01…QP-04, QP-07 (Basis), QP-10 done; QP-05/QP-06/QP-08/QP-09/QP-11/QP-12/QP-13 partial; QP-14 open |
| `plans/next/ui-improvements.md` | Backlog — Collection of UI improvement items; some partially addressed in reactflow |
| `plans/active/e2e-security-test.md` | Test plan — E2E verification scenarios for security paths |
| `plans/next/ideen2.md` | Structuring document — Bundles existing state, benefit, priorities |
| `plans/next/goal-driven-planning-comparison.md` | Concept — Compares goal-driven AI planning with deterministic workflow orchestration |
| `plans/next/ideen-summary.md` | Concept/Reference — Summarizes ideas from runtime-plan-adaptation |
| `plans/next/ideen.txt` | Ideas collection |
| `plans/next/runtime-plan-adaptation.md` | Concept — Supervisor/orchestrator for runtime plan adaptation (not implemented) |
| `plans/tests/ui-security-tests.md` | Test plan — UI security test scenarios |
| `plans/tests/ui-workflow-editor-tests.md` | Test plan — UI workflow editor test scenarios |

## Excluded (per user instruction)

| File | Reason |
|---|---|
| `plans/active/ext-04-decision-layer.md` | Excluded |
| `plans/active/Learnings.md` | Excluded |
