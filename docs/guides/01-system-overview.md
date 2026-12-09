# 01 — QOC System Overview

> **Status:** 2026-12-04 · Orientation document
> **Source of truth:** `pom.xml`, `quarkus/src/main/resources/application.properties`, `engine/`, `workflow-runner/`, `qoc-config/`
> **Purpose:** Explain the moving parts before you read the configuration and deployment guides.

---

## 1. What QOC is

QOC is a Java 21 / Quarkus implementation of an agent runtime with three layers:

1. **Session engine** — sessions, conversations, journal, snapshots, compaction, permissions, tools, providers.
2. **Workflow engine** — deterministic graph execution with agent, MCP, HITL, decision, loop, sub-workflow and deterministic nodes.
3. **Quarkus outer skin** — HTTP/SSE, authentication, MCP/A2A, UI, configuration wiring, persistence.

The core (`engine.core`) is plain Java: no Quarkus, CDI, Jackson or HTTP. Framework code belongs to adapters and the Quarkus module.

The project is a Java/Quarkus reimplementation of the OpenCode engine. The `oc/` checkout is a reference only; it is never modified.

---

## 2. Module map

Root: `qoc/`.

| Module | Directory | Purpose |
|---|---|---|
| `engine` | `engine/` | Pure-Java session engine and SPI kernel |
| `engine-addon-web` | `engine-addons/web/` | `websearch`, `webfetch`, `securerest` |
| `engine-addon-worktree` | `engine-addons/worktree/` | `git_worktree_*` tools |
| `engine-addon-memory` | `engine-addons/memory/` | `memory_write`, `memory_query` |
| `engine-addon-email` | `engine-addons/email/` | `email_send`, … |
| `engine-addon-guardrails` | `engine-addons/guardrails/` | Guardrails and YAML rules |
| `engine-addon-undo` | `engine-addons/undo/` | `undo_<tool>` family |
| `engine-addon-decision` | `engine-addons/decision/` | Decision-model triage/loop wrappers |
| `engine-addon-provenance` | `engine-addons/provenance/` | In-memory / SQL / SQLite provenance stores |
| `engine-addon-agent-authoring` | `engine-addons/agent-authoring/` | `agent_create`, `agent_list` |
| `engine-all` | `engine-all/` | Aggregator: engine + all addons |
| `workflow-runner` | `workflow-runner/` | Workflow definitions, nodes, gates, factory workflows |
| `workflow-runner-utils` | `workflow-runner-utils/` | Additional deterministic nodes (e.g. scheduled trigger) |
| `qoc-team-api` | `team/api/` | Team facade, records and host ports |
| `qoc-team` | `team/impl/` | Team domain, use cases and stores |
| `qoc-team-quarkus` | `team/quarkus/` | CDI, chat port and reconciler |
| `quarkus` | `quarkus/` | HTTP/SSE, OIDC, MCP/A2A, UI, wiring |
| `cli` | `cli/` | Command-line client |
| `reactflow` | `apps/reactflow/` | React UI (chat and workflow editor), not a Maven module |
| `tui` | `apps/tui/` | TypeScript terminal client |
| `idea-loop-app` | `apps/idea-loop-app/` | Idea-loop demo app |

---

## 3. Runtime forms

| Form | How | Use |
|---|---|---|
| **JVM dev** | `mvn -pl quarkus quarkus:dev` or `./start.sh` | Development, hot reload |
| **Host JVM** | `./start-host.sh up` | Local host with PostgreSQL and bundled UI |
| **Fast-jar** | `mvn package`, then `java -jar quarkus/target/quarkus-app/quarkus-run.jar` | Simple JVM deployment |
| **Docker JVM** | `./deploy/docker-dev/deploy.sh up` | Reproducible JVM container |
| **Engine-only** | `mvn -Pengine-only -pl quarkus -am clean package` | Chat/HITL without workflow runner or workflow UI |
| **Native** | `-Pnative-core`, `-Pnative-standard`, `-Pnative-full` | Lower memory / faster startup |
| **Tests** | `mvn test` / `mvn verify` | Unit, integration, ArchUnit, JaCoCo |

Native profiles differ in the addons compiled into the image. Build-time gates (`engine.email.enabled`, `engine.addon.*.enabled`) must be set before the build. `engine.memory.enabled` is a runtime gate and can be changed without rebuilding.

---

## 4. Core concepts

### Session

A persistent aggregate with:

- conversation messages
- append-only journal
- inbox for queued/steering prompts
- optional workspace
- snapshots for revert
- retention and cleanup

### Agent

An agent configuration combines:

- system prompt
- model / provider
- tools (`allow` / `deny`)
- permissions
- MCP namespace allow-list
- skill policy
- roles and visibility

Sources are merged by name: global/project `settings.json`, global/project Markdown agents, baseline `build`/`plan`, then the unified agent store.

### Skill

A Markdown document with frontmatter. The model sees only ID, name and description; the body is loaded on demand through the `skill` tool. Nothing is executed.

Skills can be filtered globally and per agent, with `none`, `fixed`, `top-k` or `all` modes.

### Tool

Tools come from:

- built-in core (read/write/edit/glob/grep/shell/process/subagent/task/todo/skill)
- addons (web, worktree, memory, email, undo, …)
- MCP servers
- A2A agents

Tool calls pass through permissions, guardrails and audit.

### Workflow

A workflow is a graph of nodes and edges. Node types include:

- `start`, `end`
- `agent`
- `mcp`
- `decision`
- `loop`
- `hitl`
- `subworkflow`
- deterministic nodes (`patch_applier`, gates, risk classifier, audit/PR, telemetry, …)

Workflow runs are persisted; HITL pauses can be resumed.

### Storage

`engine.storage` selects the runtime storage mode:

| Mode | Runtime stores | Definitions | Recovery |
|---|---|---|---|
| `memory` | in-memory | imported from `qoc-config` at startup | forbidden |
| `file` | in-memory | files under the factory/data root | forbidden |
| `sqlite` | SQLite | SQLite | on |
| `postgres` | PostgreSQL | PostgreSQL | on |

`engine.workflow.storage` can override the workflow/agent store independently.

### Security

Authentication modes: `none`, `basic`, `oidc`, `proxy`, `mcp-oauth`. Authentication is optional; authorization still follows the permission default. `engine.permission.default=least-privilege` is the safe default; `allow-all` is a local convenience.

### Operating modes

| Mode | Config | Purpose |
|---|---|---|
| Server | `ENGINE_MODE=server` | Interactive sessions, authoring, orchestration |
| Serverless | `ENGINE_MODE=serverless` | Ephemeral leaf worker for parallel subtasks |
| Registry | `ENGINE_MODE=server`, `ENGINE_ROLE=registry` | Agent catalogue only; no execution |
| Worker | `ENGINE_ROLE=worker` | Planned: shared workspace, read-only agent config |

---

## 5. Configuration axes

| Axis | Main properties / files | Guide |
|---|---|---|
| Use-case presets | `run/config/profiles/` (chat, factory, secure, inmemory, serverless, CI, team-chat, team-factory) | [`profiles/README.md`](../../run/config/profiles/README.md) |
| Build profile | `engine-only`, `addons-full`, `native-core`, `native-standard`, `native-full` | [02](02-build-and-run.md) |
| Storage | `engine.storage`, `engine.workflow.storage`, `engine.db.kind`, `engine.db.path` | [02](02-build-and-run.md) |
| App roots | `ENGINE_CONFIG_DIR`, `ENGINE_DATA_DIR`, `ENGINE_WORKSPACE`, `ENGINE_UI_DIR` | [02](02-build-and-run.md) |
| Deployment mode | `ENGINE_MODE`, `ENGINE_ROLE` | [03](03-deployment-modes.md) |
| Authentication | `engine.security.mode`, `engine.auth.password`, OIDC properties | [04](04-security.md) |
| Addon gates | `engine.addon.*.enabled`, `engine.email.enabled`; memory runtime gate `engine.memory.enabled` | [02](02-build-and-run.md) |
| Agents | `settings.json`, `.opencode/agents/*.md`, `qoc-config/agents/*.json`, agent store | [05](05-agent-configuration-and-reload.md), [06](06-agent-registry.md) |
| Skills | `engine.skills.*`, per-agent `skills` block | [07](07-skill-loading.md) |
| MCP | `settings.json` `mcp` block, `/api/mcp-client` | [02](02-build-and-run.md), [04](04-security.md) |
| A2A | `engine.a2a.*` | [08](08-a2a-client-and-server.md) |
| Subagents | `subagent` / `task` tools, worker pool design | [09](09-subagent-delegation-and-worker-pools.md) |
| Workflows | `qoc-config/workflows/*.json`, DB, UI editor | [10](10-workflow-greenfield.md) |
| Provider | `engine.provider.type`, `engine.provider.url`, `engine.model.id` | [02](02-build-and-run.md), [13](13-provider-langchain4j.md) |
| Observability | `engine.llm-log.*`, events, audit | [02](02-build-and-run.md), [14](14-memory-and-storage.md) |
| Maintenance | retention, cleanup, DB jobs | [15](15-maintenance-and-cleanup.md) |

---

## 6. Reading paths

### Understand the system

`01` → `02` → `03` → `04` → `05` → `07` → `09` → `10`

### Configure a deployment

`02` → `03` → `04` → `05` → `06` → `07` → `08` → `09` → `18`

### Operate and debug

`02` → `04` → `11` → `13` → `14` → `15`

### Extend workflows and apps

`05` → `09` → `10` → `16` → `17` → `18`

### Assess enterprise fit

`01` → `03` → `04` → `19` → `12`

---

## 7. Status and conventions

The guides use four labels:

| Label | Meaning |
|---|---|
| **implemented** | Present in the code and exercised by tests or a documented run |
| **partial** | Core path exists; named gaps remain |
| **design** | Target picture; not implemented or not fully wired |
| **historical** | A dated analysis or run report; not a current specification |

Rules:

- Code wins over prose. If a guide contradicts the code, fix the guide or mark the contradiction.
- Run reports and analyses are snapshots; verify line numbers and results before relying on them.
- Configuration examples are starting points, not production defaults.
- `allow-all` permissions and disabled authentication are development-only.

---

## 8. Quick start

```bash
cd qoc

# Full quality gate
mvn verify

# Host run (reads deploy/.env; PostgreSQL; port 8090)
./start-host.sh up

# UI
# http://localhost:8090/
# http://localhost:8090/workflow/
```

For a no-database demo:

```bash
ENGINE_STORAGE=memory \
ENGINE_RECOVERY_ENABLED=false \
ENGINE_PERMISSION_DEFAULT=allow-all \
ENGINE_PROVIDER_SCRIPTED=true \
mvn -pl quarkus quarkus:dev
```

See [02 — Build and Run](02-build-and-run.md) for the full matrix.
