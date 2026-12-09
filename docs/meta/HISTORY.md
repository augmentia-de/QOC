# History – How QOC came to be

> Consolidated evolution narrative. Sources: `changes-2026-11-05.md`,
> `changes-2026-11-22.md`, `meta/INDEX.md`, `meta/ROADMAP.md`,
> `meta/STATUS.md`, and the git log. Newest first.

## changes-2026-11-22.md
# Changes since 2026-11-05 (snapshot 2026-11-22)

This file summarizes the work merged after `changes-2026-11-05.md`. The history is
dominated by the workflow stack, RBAC/security, structured outputs, the ACP adapter,
tool configuration and the saga/undo MVP. Individual commits are referenced where useful.

## 1. Architecture & modules

- Repository split into `engine`, `quarkus`, `workflow-runner`, `cli`; the React frontend
  lives in `apps/reactflow/`, the terminal UI in `apps/tui/`, deployment assets in `deploy/`.
- `workflow-runner` is a **library** (no Temporal dependency): store, compiler, executor,
  sub-workflows, node contracts, context assembly, generation and main runner.
  Temporal and `temporal-ui` were removed.
- `quarkus` remains the outer skin: HTTP/SSE, OIDC/Keycloak, MCP/A2A resources, ACP,
  RBAC guards, workflow wiring and the static UI.

## 2. Workflow engine (`workflow-runner`)

- `GraphCompiler`, `WorkflowExecutor`, `DefaultNodeDispatcher`, `TopologicalSort`,
  `ConditionEvaluator`, `SubWorkflowExpander`, `TemplateResolver`, `ContextAssembler`,
  `ContextBudgetGate`, `WorkflowRunJournal`, `WorkflowRunnerMain`.
- Stores: `InMemoryWorkflowStore`, `SqliteWorkflowStore`, `PostgresWorkflowStore`;
  `AgentStore` equivalents (`InMemory`, `Sqlite`, `Postgres`).
- Node contracts: `NodeContractValidator`, `WorkflowContractValidator`,
  `ContractViolationException`, LLM-based semantic review (`validateWithLlm`),
  `verifyOnStop` integration.
- Structured outputs: `StructuredOutputConverter`, `JavaSourceToJsonSchema`,
  `YamlToJsonSchema`, `OpenApiToJsonSchema`, `SchemaSource`, `strict` flag,
  automatic `contextRefs`, configurable output limit.
- Context agents: `compactAfterRun`, compact nodes, default user task
  `engine.context.default-task` (default `start`); no `title`/`mcpArgs` misuse.
- Workflow safety: explicit workflow loop (no implicit LLM fallback), configurable
  `ENGINE_WORKFLOW_MAX_STEPS`, `maxTurns=0` (unlimited) for build/plan agents.
- `WorkflowGenerator`, `GenerateConfig`, `TypeSafeDecisionClient` (env config, validation,
  retries, logging, input truncation).

## 3. Workflow UI (`apps/reactflow/`, served under `/workflow/`)

- Pages: Workflows, Runs, Agents, Dashboard, Generate, HITL, LLM trace, MCP servers,
  Observe, Settings, Testbench, Files, A2A.
- ReactFlow editor: node property panel, data-contract section, edge conditions,
  multi-select tools, data-piping hints, ELK layout, explicit “Apply JSON”, drag fixes,
  node/edge persistence.
- i18n (DE/EN), mobile optimizations, agent edit overlay, agent grouping/sorting,
  Agent Store CRUD, SSOT reload after save.
- Chat UI (`/`): workspace switcher, files/settings pages, file tree/viewer, LLM trace
  panel, mobile Send/Cancel fix (`uid()` works in insecure contexts).

## 4. Security & RBAC

- Principal propagation through `ToolContext` and `QocEngine`; `ToolAuthorizer` audit
  metadata.
- HMAC `ToolTokenService` / `HmacToolTokenService`; `SecureRestTool`; MCP tool token
  forwarding with config allow-list; A2A OIDC token forwarding; protected admin ping.
- RBAC foundation: `Principal.system()`, system-token auth, `ownerId`/`rolesAllowed` on
  workflow/agent definitions, journal `ownerId`, owner filtering, agent-store guards,
  `ExecutionGuards`, `SessionAccessGuard`, ownership integration tests.
- Local Keycloak deployment (`deploy/keycloak`, `deploy/docker-oidc-native`) and OIDC
  token usage; Auth0 remains spec-only.
- Workflow-OIDC plan (RBAC, system user, OIDC) and `docs/architecture/Workflow-OIDC.md`.
  Core RBAC/system-token/ownerId is implemented; Auth0 mapping and the full OIDC phase
  set remain spec-only.

## 5. MCP server persistence

- V12 migration (`V12__mcp_server.sql`) and `SqlMcpServerStore` /
  `McpServerPersistence`; `McpServerResource` CRUD + reload; UI page `McpServers`.

## 6. ACP adapter

- `docs/plans/active/acp-adapter.md` (bidirectional JSON-RPC over stdio).
- `AcpConfig`, `AcpTransport`, `AcpServer`, `AcpSessionManager`, `AcpHandler`,
  `AcpStartup`: `session/new`, `prompt`, `cancel`, `load`, `list`, `delete`, `close`,
  `config`, `mode`, `auth` (Phase 2–5; Phase 6 tests outstanding).

## 7. Tool configuration & permissions

- Dynamic tool list with search, drag-drop, namespaces and stale handling
  (`AgentConfigOverlay`).
- Presets (`readonly`, `retrieval`, `editor`, `full`, `context-agent`) materialize into
  concrete `tools` + `permissions` JSON (`agentPresets.ts`).
- Permission-check endpoint (`AgentStoreResource`), `rolesAllowed` vs `permissions`
  semantics clarified; least-privilege default; empty tool list = none, `*` = all.
- Tool-permission action alignment: `write`/`edit`/`patch`/`delete` = `edit`;
  skill tools = `skill_load`/`skill_list`.
- Agent editor: no model persistence; default system prompt when empty; `active` flag
  persisted; agents sorted by group/name; Engine Agents page removed.
- Saga/undo: `UndoSpec`, `UndoRegistry`, `UndoToolFactory`, `UndoRuntime`, generated
  `undo_<tool>`, `write → delete` (creations only), `worktree_create → worktree_remove`;
  complete saga plan `saga-orchestration.md` (M5–M10, opt-in `SagaPolicy`).

## 8. Deployment

- `deploy/docker-dev` (JVM dev, 8070), `deploy/docker-dev-native` (native, 8082),
  `deploy/docker-oidc-native` (Keycloak), `deploy/gcp-native-memory` (no DB),
  `deploy/aws-ecs-minimal`, `deploy/gcp-vm`, `deploy/keycloak`.
- Workspace points at the `qoc` folder on host and docker-dev; relative paths;
  `ENGINE_PERMISSION_DEFAULT=allow-all`, `ASK_MODE=interactive` on host, `allow` in
  docker-dev (no prompts in dev).
- Native memory mode, GCP native, ECS/Fargate; remote debug (JDWP 5005) and file logging
  (2 MiB × 10) in start scripts.
- Sandbox fallback: `SandboxedProcessRunner` probes `bwrap -- true`; falls back to direct
  execution (`ENGINE_SHELL_SANDBOX_ENABLED=false` on hosts without user namespaces).

## 9. Quality & tests

- Instruction coverage raised above 80% (2026-11-22: 80.26% engine).
- Contract tests, NodeContractValidator tests, workflow runner tests, RBAC ownership
  tests, E2E security tests.
- 2026-11-22 snapshot: **1191 engine tests** (after A2; 4 sandbox skips),
  **143 Quarkus tests** (23 skips), **233 workflow-runner tests** (1 skip), 0 failures.
- Documentation checks: `node docs/tools/check-docs.mjs` (pre-existing `sdlc/skills`
  broken links remain).
- Engine architecture review 2026-11-22 (`review.md` §7): validated import directions
  (`core → runtime`: 1 leak in `ToolDependencies`), corrected byte/line figures,
  identified the `core.wiring` ArchUnit gap; revised improvements A1–A11.
- Layering hygiene A1/A2 (2026-11-22): new core-owned `ToolRegistrar`; `ToolDependencies`
  no longer imports `runtime.tool.registry.ToolRegistry`; engine ArchUnit gained
  `wiringDoesNotDependOnRuntimeOrAdapter` and the module-boundary guard against
  `workflow-runner`/`http`. Engine 1191 tests green, workflow-runner 233 green, quarkus
  143 green.

## 10. Known limitations / next

- Complete saga (M5–M10): scope, durable compensation, recovery, backup/restore,
  REST/UI — plan only (`plans/active/saga-orchestration.md`).
- `write` overwrite, `edit`, `patch`, `delete` have no complete undo yet (backup/restore
  planned in M8).
- SDLC workflow graph: Phase 1 (ConditionEvaluator) done; graph compiler checks and
  semantic review remain partial (`spec/agents/05-aisdlc-workflow.md`).
- Task-level SAGA (`docs/architecture/engineering/orchestration.md`) remains a concept; the implemented saga
  MVP operates at the tool-call level.
- Directory-Scoping, Task-Orchestration, Async-use, ReAct architecture docs are still
  plans/analyses.
- Remote Shell download/upload, Lambda serverless, OIDC/Auth0 (Auth0) remain spec-only.
- Persistent PTY, native image rebuild on the build host.

## 11. Verification

| Check | Result |
|---|---|
| `mvn -pl engine test` | 1191 tests, 0 failures (4 sandbox skips; includes the A2 ArchUnit rule) |
| `mvn -pl workflow-runner test` | 233 tests, 0 failures (1 skip) |
| `mvn -pl quarkus test` | 143 tests, 0 failures (23 skips) |
| `mvn -DskipTests package` | BUILD SUCCESS (engine, quarkus, cli, workflow-runner) |
| JaCoCo instructions | 53850/67094 = 80.26% |
| Host 8090 `/api/tool` | 200; contains `delete`, `undo_write` |
| Docker-dev 8070 `/api/tool` | 200; contains `delete`, `undo_write` |
| Frontend | `index-CpdB2B0I.js` served on both |

## changes-2026-11-05.md
# Changes – 05.11.2026

## 1. Least-Privilege Permission System

### ContextBuilder: defaultPermissions
- **File:** `engine/src/main/java/de/augmentia/oc/engine/runtime/context/ContextBuilder.java`
- New field `defaultPermissions` (List<Rule>)
- New constructor with `List<Rule> defaultPermissions` parameter
- Existing constructors delegate with `List.of()` (no change for existing callers)
- `prepare()` prepends `defaultPermissions` before Agent and Session rules

### Static Factory: leastPrivilegeDefaults()
Static method in `ContextBuilder` returns a preconfigured rule set
(**real least privilege** – deny all, everything asks, nothing is changed):

1. `*:* = deny` (Baseline: everything forbidden)
2. `read * = ask` (Reading asks – in workspace)
3. `external_directory * = deny` (External locked out)
4. `edit * = deny`, `write * = deny`, `patch * = deny` (Nothing changes)
5. `shell * = ask` (Shell asks – incl. git, ls, cat)
6. `glob * = ask`, `grep * = ask` (Search asks)
7. `skill * = ask`, `subagent * = ask` (Skill/Subagent ask)
8. `webfetch * = ask`, `websearch * = ask` (Web asks)
9. `question * = ask` (Questions ask)
10. `read *.env = ask`, `read *.env.* = ask`, `read *.env.example = ask` (Secrets)

### Engine.java: Default-Permissions
- `agentProfile()`: Empty Permissions → `ContextBuilder.leastPrivilegeDefaults()` instead of `*:*=allow`
- `ContextBuilder` instantiation: `leastPrivilegeDefaults()` passed as defaultPermissions

### Implicit rules (documented)
With real least privilege there are **no** implicit allow rules.
Every action asks individually (ask), outside the workspace everything is denied.
The "implications" are now explicit ask rules, not auto-allows.

### Plan folder in workspace root (EngineConfig.java)
The plan folder was moved from `~/.opencode/plan` to `<workspace>/.opencode/plan`:
- Inside the workspace → no `external_directory` permission needed
- User-isolated (each user has their own plan folder)
- `planDirectory()` now uses the workspace path

### Plan folder: `.opencode/plan/` → `plans/` (workspace root)
The plan folder was renamed from `.opencode/plan/` to `plans/` (in the workspace root):
- No longer OpenCode-compatible (was `~/.opencode/plan`)
- Inside the workspace → no `external_directory` permission needed
- User-isolated (each user has their own plan folder under `user-ws/<user>/plans/`)
- `planDirectory()` now uses `<workspace>/plans`

### Default Build/Plan Agents (EngineConfig.java)
The default agents now use `leastPrivilegeDefaults()` instead of `*:* = ALLOW`:

**Build-Agent:**
- `*:* = deny` (Baseline from defaults)
- `read * = allow`, `edit * = allow`, `write * = allow`, `patch * = allow` (explicit)
- `shell * = ask` (ask)
- `external_directory planDir/* = allow` (Plan folder)

**Plan-Agent:**
- `*:* = deny` (Baseline from defaults)
- `edit * = deny` (no changes)
- `read * = allow` (reading allowed)
- `shell * = ask` (ask)
- `external_directory planDir/* = allow` (only plan folder)

Difference: Build agent may edit, plan agent may not. Both use least-privilege defaults.

**Note:** QOC has no real implicit rules – every action is independent.
The configuration makes the implications explicit through separate rules.

---

## 2. Auth0 OIDC Integration (GCP VM)

### Auth0 configuration
- **Tenant:** `dev-1kxf4iy7txwbmdks.us.auth0.com`
- **Application:** QOC (Regular Web Application)
- **API/Audience:** `qoc-engine`
- **Users:** `admin@qoc.test` / `login` (role: admin), `user@qoc.test` / `login` (role: user)
- **Post-Login Action:** `qoc-role-claim` – sets namespaced claims:
  - `https://qoc.augmentia.de/role` → "admin" or "user"
  - `https://qoc.augmentia.de/roles` → ["admin"] or ["user"]
  - `https://qoc.augmentia.de/username` → email

### OidcPrincipalProducer (Auth0 claim mapping)
- Reads `realm_access.roles` (Keycloak) + namespaced claims (Auth0)
- Iterates over all claim names, checks `endsWith("/roles")` and `endsWith("/role")`
- `stripQuotes()` removes quotation marks from role strings
- Mapping: Auth0 "admin" → QOC "admin", Auth0 "user" → QOC "user"

### GCP VM
- **Domain:** test.schippel.info + test.augmentia.de
- **Service:** active (systemd, native binary)
- **Agents:** research-agent, research-orchestrator in `/data/workspace/.opencode/agents/`
- **Nginx:** OIDC mode (no Basic Auth), serves `/config.js` from `/etc/qoc/ui-config.js`
- **Login button:** visible on both domains (static index.html via Nginx)

### Verified
- Admin token: role=admin, roles=['admin'] → /api/metrics: 200
- User token: role=user, roles=['user'] → /api/metrics: 403
- User can create sessions and run prompts
- User cannot delete agents (403)

---

## 3. Login-Button UI Change

### index.html
- Login button moved from end of header bar → directly next to "QOC Engine" (h1)
- "not logged in" status text removed
- `updateAuthStatus()` simplified (only button text updated)

### Docker (local)
- `.env.oidc` extended with `ENGINE_UI_OIDC_ENABLED=true` and Keycloak issuer
- Docker image rebuilt (index.html change)

### GCP VM
- Updated `index.html` copied to `/var/www/qoc/index.html`
- Nginx serves static index.html for `/` (overrides native binary)

---

## 4. Keycloak Test Users

| User | Password | Role |
|------|----------|------|
| `admin` | `login` | `qoc-admin` |
| `user` | `login` | `qoc-user` |

Created via `kcadm` in Keycloak container. Auth0 users analogous:
- `admin@qoc.test` / `login` → role: admin
- `user@qoc.test` / `login` → role: user

---

## 5. Files changed

| File | Change |
|------|--------|
| `engine/.../ContextBuilder.java` | +defaultPermissions, +leastPrivilegeDefaults() |
| `quarkus/.../Engine.java` | agentProfile() default, ContextBuilder call |
| `quarkus/.../HttpApi.java` | hasRole() + stripQuotes for Auth0 roles |
| `quarkus/.../OidcPrincipalProducer.java` | stripQuotes() for role strings |
| `quarkus/.../index.html` | Login button moved, status text removed |
| `deploy/.env.oidc` | +ENGINE_UI_OIDC_ENABLED=true |
| `agent/least-privilege.md` | New agent configuration (deny-by-default) |
