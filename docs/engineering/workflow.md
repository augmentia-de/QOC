# Workflow — Orchestration, Quarkus Integration, ReactFlow, Startup

> Consolidated from `engineering/workflow.md`, `Quarkus-engineering/workflow.md`, `engineering/workflow.md`, `engineering/workflow.md` (2026-12-01).

## Workflow

# Workflow – QOC Workflow Orchestration & ReactFlow Integration

> **Purpose:** Documentation of how AgentFlow uses the QOC Session Engine as an embedded
> Java library (in-memory variant), analogous to `quad-core`. Contains
> the implementation of the [`engineering/storage.md`](./storage.md) phases 0, 1, and B.
>
> **Status:** 2026-12-04 (QOC-side addons/memory/provenance updated; AgentFlow integration remains external)
>
> **References:** [`engineering/storage.md`](./storage.md), [`engineering/storage.md`](./storage.md),
> [`engineering/core.md`](./core.md), [`engineering/storage.md`](./storage.md),
> [`engineering/core.md`](./core.md).

---

## 1. Architecture Decision

AgentFlow (Spring Boot + Temporal + LangGraph4j + Spring AI) uses QOC not as a
service but as an **embedded library** (`de.augmentia.qoc:engine`), analogous
to `quad-core`. The in-memory variant avoids DB overhead in AgentFlow;
Temporal handles durability.

```
AgentFlow (Spring Boot)                          QOC Engine (Library)
┌─────────────────────────────────────┐          ┌──────────────────────────────┐
│ Temporal Workflows                  │          │ QocEngine (Facade)           │
│ LangGraph4j Graph                   │  calls   │   ├─ StorageFactory          │
│ Spring AI (Model)                   │ ───────► │   ├─ Stores (SessionStore,   │
│ quad-core (Tools/Skills/Guardrails) │          │   │  Journal, Conversation,  │
│                                     │          │   │  ClaimStore, ...)        │
│ QocEngine Bean (Spring @Configuration) │      │   ├─ Coordinator             │
│                                     │          │   ├─ SessionService         │
└─────────────────────────────────────┘          │   ├─ PermissionEngine       │
                                                 │   └─ ContextBuilder          │
                                                 └──────────────────────────────┘
```

## 2. Multi-Memory Implementation (Phases 0, 1, B)

The implementation follows [`engineering/storage.md`](./storage.md) and comprises three phases.

### 2.1 Phase 0: Refactoring (no semantic change)

**Files:**

| File | Package | Contents |
|---|---|---|
| `core/wiring/StorageKind.java` | `core.wiring` | Enum: `MEMORY`, `SQLITE`, `POSTGRES` |
| `core/wiring/Stores.java` | `core.wiring` | Record of all 11 storage ports |
| `core/wiring/StorageConfig.java` | `core.wiring` | Per-port configuration (`defaultKind` + overrides) |
| `adapter/StorageFactory.java` | `adapter` | Single switch: `StorageKind` → adapter instance |
| `adapter/sql/SqlStores.java` | `adapter.sql` | PostgreSQL factory (bundles `Sql*` adapters) |
| `adapter/sqlite/SqliteStores.java` | `adapter.sqlite` | SQLite factory (bundles `Sqlite*` adapters) |
| `quarkus/.../Engine.java` | `quarkus.http` | `Engine.wire()` switched from `boolean sqlite` to `StorageFactory.create()` |

**Core change:** `Engine.wire()` now uses `StorageFactory.create(config, ...)` instead of
direct `sqlite ? new SqliteX() : new SqlX()` calls. The `sqlite` boolean chain
disappears.

### 2.2 Phase 1: In-Memory Adapter

**Package:** `engine/adapter/memory/`

| File | Port | Description |
|---|---|---|
| `RuntimeState.java` | – | Container for all maps/logs, per-session locks |
| `MemoryBudget.java` | – | Byte accounting, throws `MemoryLimitExceeded` |
| `MemoryLimitExceeded.java` | – | Typed error |
| `MemoryStores.java` | – | Factory: creates all in-memory adapters via `RuntimeState` |
| `InMemorySessionStore.java` | `SessionStore` + `SessionWorkspaceStore` | ConcurrentHashMap, per-session lock |
| `InMemoryJournal.java` | `Journal` | Append-only log per aggregate, gapless seq |
| `InMemoryConversationStore.java` | `ConversationStore` | ArrayList + AtomicLong seq |
| `InMemoryClaimStore.java` | `ClaimStore` | `putIfAbsent` for atomic acquire |
| `InMemoryApprovalStore.java` | `ApprovalStore` | CopyOnWriteArraySet per project |
| `InMemoryInstructionStore.java` | `InstructionStore` | State/entries/blobs per session |
| `InMemoryCredentialStore.java` | `CredentialStore` | ConcurrentHashMap |
| `InMemorySnapshotStore.java` | `SnapshotStore` | Map per snapshot |
| `InMemoryToolOutputStore.java` | `ToolOutputStore` | Content-addressed blobs |
| `InMemoryToolResultCache.java` | `ToolResultCache` | LRU-like cache |

**Configuration:**

```properties
engine.storage.default=memory
engine.recovery.enabled=false
engine.memory.max-sessions=1000
engine.memory.max-bytes=314572800
engine.memory.max-tool-output-bytes=8388608
engine.memory.max-snapshot-bytes=67108864
engine.memory.max-messages-per-session=10000
engine.memory.journal-ring-events=50000
```

**Startup guard:** Memory mode disables `DatabaseMigration` and `Recovery`.

### 2.3 Phase B: QocEngine Facade

**File:** `engine/runtime/QocEngine.java`

Framework-neutral facade that uses `StorageFactory` + `Stores` and is instantiable
without Quarkus/Spring/CDI:

```java
// AgentFlow Spring Boot @Configuration
@Bean
public QocEngine qocEngine() {
    StorageConfig config = new StorageConfig(StorageKind.MEMORY);
    Stores stores = StorageFactory.create(config, null, null,
            new SystemClock(), new NioFileSystem(Path.of(".")));
    return QocEngine.create(stores, config, new SystemClock(), false);
}
```

**Public API:**

| Method | Description |
|---|---|
| `create(Stores, StorageConfig, Clock, boolean)` | Factory (recoveryEnabled) |
| `stores()` | Access to all ports |
| `storageConfig()` | Per-port configuration |
| `clock()` | Time source |
| `createSession(agent, user, mode)` | Create session |
| `session(id)` | Read session |
| `listSessions(user, isAdmin)` | List sessions |
| `deleteSession(id)` | Delete session |
| `recover()` | Crash recovery (durable backends only) |

## 3. Per-Port Storage Selection (intermediate tiers)

The intermediate tiers are **configuration profiles**, not code paths:

```properties
# Tier 1: DB + memory cache
engine.storage.default=postgres
engine.storage.tool-cache=memory
engine.storage.tool-outputs=memory
engine.storage.snapshots=memory

# Tier 2: Redis hot tier (later)
engine.storage.default=postgres
engine.storage.journal=redis
engine.storage.sessions=redis
engine.storage.claims=redis
engine.storage.tool-cache=memory

# Tier 4: Full memory
engine.storage.default=memory
```

## 4. QOC Engine vs. quad-core in AgentFlow

| Capability | QOC Engine | quad-core |
|---|---|---|
| Durable sessions | ✅ | ❌ (in-memory) |
| Crash recovery | ✅ | ❌ |
| Permission system | ✅ Deny-by-default | ⚠️ RBAC |
| Tool runtime | ✅ Shell/Files/Web/MCP/Subagents | ✅ Built-in tools |
| Compaction | ✅ Auto-compaction | ❌ |
| Skills (JIT) | ✅ | ✅ |
| Guardrails | ✅ PermissionEngine | ✅ GuardrailPlugin |
| PII/GDPR | ❌ | ✅ |
| Audit | ✅ Journal (event sourcing) | ✅ AuditTrailHook |
| Saga/compensation | ✅ Revert/snapshot | ✅ SagaAgentInterceptor |
| Structured output | ✅ Java/YAML/OpenAPI schemas, `strict` flag | ✅ |
| Memory (long-term) | ✅ `engine-addon-memory` (`MemoryQueryTool`/`MemoryWriteTool`) | ✅ PersistentMemoryStore |
| Provenance | ✅ `engine-addon-provenance` | ✅ ProvenanceTracker |
| Capability search/RAG | ❌ | ✅ HNSW/PgVector |
| Orchestration | ✅ Coordinator/ExecutionRunner | ❌ (Temporal in AgentFlow) |

**Conclusion:** Complementary, not interchangeable. QOC for sessions/permissions/compaction,
quad-core for capabilities/skills/PII/RAG.

## 5. Dependency in AgentFlow

```xml
<!-- agentflow-app/pom.xml -->
<dependency>
    <groupId>de.augmentia.qoc</groupId>
    <artifactId>engine</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

AgentFlow uses `QocEngine` as a Spring bean:

```java
@Configuration
public class QocEngineConfig {
    @Bean
    public QocEngine qocEngine() {
        StorageConfig config = new StorageConfig(StorageKind.MEMORY);
        Stores stores = StorageFactory.create(config, null, null,
                new SystemClock(), new NioFileSystem(Path.of(".")));
        return QocEngine.create(stores, config, new SystemClock(), false);
    }
}
```

## 6. Separation: Library vs. Service

| Aspect | Library (embedded) | Service (HTTP) |
|---|---|---|
| Latency | 0 (in-process) | 10–50 ms |
| Deployment | One process | Two processes |
| State | Same JVM | Separate process |
| Versioning | Maven dependency | API versioning |
| Crash isolation | None (shared JVM) | Full |
| Recommended for | Single-node, ephemeral sessions | Multi-node, durable sessions, HA |

Both modes are supported: `MEMORY` for embedded, `POSTGRES`/`SQLITE` for service.

## 7. Next Steps

1. **Phase 2 (Redis):** `engine/adapter/redis/` — only if multi-node demand.
2. **Phase 3 (Tiered):** `engine/adapter/tiered/` — optional.
3. **AgentFlow integration:** `QocEngine` as Spring bean, session lifecycle in Temporal activities.
4. **TCK (contract tests):** Same semantics across all adapters (Memory, SQLite, Postgres).
5. **Maven profile `storage-memory`:** Lean build without DB extensions.

## 8. References

| Topic | Path |
|---|---|
| Multi-memory plan | [`engineering/storage.md`](./storage.md) |
| In-memory description | [`engineering/storage.md`](./storage.md) |
| Storage analysis | [`engineering/storage.md`](./storage.md) |
| Layering decision | [`engineering/core.md`](./core.md) |
| Core description | [`engineering/core.md`](./core.md) |
| Async/heartbeat | [`engineering/resilience.md`](./resilience.md) |
| Task orchestration | [`engineering/orchestration.md`](./orchestration.md) |
| Test matrix | [`Test.md`](./Test.md) |
| Storage ports | `engine/core/port/store/` |
| Adapter (sql) | `engine/adapter/sql/` |
| Adapter (sqlite) | `engine/adapter/sqlite/` |
| Adapter (memory) | `engine/adapter/memory/` |
| StorageFactory | `engine/adapter/StorageFactory.java` |
| Stores | `engine/core/wiring/Stores.java` |
| StorageConfig | `engine/core/wiring/StorageConfig.java` |
| StorageKind | `engine/core/wiring/StorageKind.java` |
| QocEngine facade | `engine/runtime/QocEngine.java` |
| Engine wiring (Quarkus) | `quarkus/http/Engine.java` (lines 498–560) |

---

## 9. Workflow Runner & Workflow UI (ReactFlow, Option A)

**Status:** 2026-11-10 (implemented)

### 9.1 Architecture Decision

Option A: Use the ReactFlow format directly, no v2 format (dependsOn).

- **workflow-runner** (Java, plain Java): HTTP server on port 8097, ReactFlow format (Nodes + Edges)
- **workflow-ui** (React + ReactFlow): graph editor with property panel for agent config
- **QocEngine**: Full LLM execution (analogous to Quarkus Engine.runPrompt, without security)

### 9.2 workflow-runner Module

| Component | Path | Description |
|---|---|---|
| Data model | `workflow-runner/model/WorkflowDefinition.java` | ReactFlow format: Node (id, type, position, data), Edge (id, source, target), Agent |
| Topological sort | `workflow-runner/runner/TopologicalSort.java` | Kahn's algorithm on edges, cycle detection |
| HTTP server | `workflow-runner/WorkflowRunnerServer.java` | Port 8097: GET /health, POST /workflows/run |
| Execution | WorkflowRunnerServer.run() | Topology → node execution (agent→QocEngine.runPrompt, end→done) |

**Verified:** Topological sort a→b→end, agent nodes create sessions.

### 9.3 workflow-ui Module (React + ReactFlow)

| Component | Path | Description |
|---|---|---|
| Graph editor | `workflow-ui/src/pages/GraphEditor.tsx` | ReactFlow canvas, custom node types (agent, end), drag & drop, click-to-connect |
| Property panel | `workflow-ui/src/components/PropertyPanel.tsx` | Agent config: model, temperature, system prompt, HITL checkbox |
| Types | `workflow-ui/src/types/workflow.ts` | WorkflowNode, WorkflowEdge, Agent, WorkflowDefinition (ReactFlow format) |
| Build | Vite + React 19 + TypeScript + Tailwind | `npm run build` succeeds, `npm run dev` on port 5173 |

### 9.4 QocEngine.runPrompt (full LLM execution)

- **Wired:** ContextBuilder, Step, ToolRuntime (no-op PermissionGate), ToolSnapshot (empty), ModelInfo, ProviderAdapter (optional)
- **Flow:** Create session → save prompt → build context → invoke Step → extract LLM response
- **Without security:** no-op PermissionGate, empty tools, no permission checks
- **Provider:** Optional (HttpProviderAdapter from OPENAI_API_KEY/OPENAI_BASE_URL/OPENAI_MODEL)
- **Verified:** End-to-end LLM call works (deepseek-v4.1-flash)

### 9.5 QocEngineMain

- Main class in `temporal/QocEngineMain.java`
- Wired provider from .env variables
- Runs a prompt and returns the LLM response
- Script: `scripts/run-qoc-engine-main.sh`

### 9.6 Scripts

| Script | Description |
|---|---|
| `scripts/run-qoc-engine-main.sh` | Loads .env, runs QocEngineMain |
| `scripts/run-workflow-runner.sh` | Loads .env, starts WorkflowRunnerServer (port 8097) |

### 9.7 Agent Naming: `wf:AgentName:Version`

Workflow agents receive the prefix `wf:` + name + `:` + version to avoid name
conflicts with QOC-internal agents (e.g. "build", "plan").

**Rules:**
1. **Prefix:** `wf:` for all workflow agents
2. **Version:** Included in the name (`wf:Name:Version`), so different versions can coexist
3. **Lookup:** If an agent with this name already exists (registry/DB), the stored config is used (not overwritten)
4. **Concurrency:** Each session has its own AgentId (UUID) — concurrent execution of the same agent is possible
5. **Fallback:** If no stored agent exists, the supplied config is used and stored

**Data flow:**
```
Workflow Definition → agents: [{ id, name, version, model, systemPrompt, ... }]
  → WorkflowExecutor: prefixedName = "wf:Name:Version"
  → QocEngine.runPrompt(prefixedName, input, AgentConfig)
    → lookupAgent(prefixedName)  // Registry/DB
    → createSession(prefixedName, ...)
    → buildAgentProfile(config) + buildModelInfo(config)
    → Step.run(...)  // LLM call with stored config
```

**Why this works under concurrent execution:**
- Agent config is immutable — stored on first call, never overwritten
- Session has its own AgentId (UUID) — each execution is independent
- Config is resolved by name — not by ID
- No locking needed — config is only read, never written after first store

### 9.8 Temporal Integration in the Workflow Runner

**Decision:** Temporal is integrated directly into the workflow-runner (Option A).
The workflow-runner is the primary execution engine (ReactFlow format) and becomes
durable through Temporal (HITL, saga, recovery, run visibility).

#### Architecture

```
workflow-runner (with Temporal SDK)
├── Temporal Worker (task queue: workflow-runner-queue)
├── ReactFlowWorkflow (@WorkflowInterface)
│   └── Takes a WorkflowDefinition (ReactFlow) as input
│   └── Executes topologically (activities per node)
├── Activities: RunAgentActivity, EvaluateConditionActivity, ...
├── QocEngine (in-memory, for agent execution)
├── HTTP server (port 8097): starts Temporal workflows, run visibility
└── Temporal signals: decide(boolean) for HITL
```

#### Why Temporal in the Workflow Runner

1. **Durability:** Workflows survive crash/restart (Temporal replay)
2. **HITL:** Pause + resume via Temporal signals
3. **Saga/compensation:** Compensating actions on errors
4. **Run visibility:** Temporal provides list/detail/events/terminate out of the box
5. **Streaming:** SSE events for live updates

#### Consolidation with the temporal module

Long-term, `temporal` and `workflow-runner` should merge into one module,
since both use QocEngine + Temporal. Short-term, workflow-runner uses Temporal
independently. The `temporal` module is marked as "legacy".

#### Implementation Plan

| Phase | Task | Effort |
|-------|------|--------|
| 1 | Temporal SDK in workflow-runner, worker + HTTP server | 1 day |
| 2 | ReactFlowWorkflow + activities (RunAgent, Condition, ...) | 3-5 days |
| 3 | Durable execution, recovery, run visibility | 2-3 days |
| 4 | HITL via signals, saga/compensation | 2-3 days |
| 5 | Consolidation (temporal → workflow-runner) | 2-3 days |
| **Total** | | **~10-15 days** |

#### Dependencies (workflow-runner pom.xml)

```xml
<!-- Temporal SDK -->
<dependency>
    <groupId>io.temporal</groupId>
    <artifactId>temporal-sdk</artifactId>
    <version>1.40.0</version>
</dependency>
```

#### ReactFlowWorkflow (draft)

```java
@WorkflowInterface
public interface ReactFlowWorkflow {
    @WorkflowMethod
    WorkflowResult run(WorkflowDefinition def, String input);

    @SignalMethod
    void decide(boolean approved);
}

public class ReactFlowWorkflowImpl implements ReactFlowWorkflow {
    private final RunAgentActivity activities = Workflow.newActivityStub(...);

    @Override
    public WorkflowResult run(WorkflowDefinition def, String input) {
        List<String> order = TopologicalSort.sort(def);
        Map<String, String> results = new HashMap<>();
        String context = input;

        for (String nodeId : order) {
            Node node = findNode(def, nodeId);
            switch (node.type()) {
                case "agent" -> {
                    String agentRef = node.data().agentRef();
                    Agent agentDef = findAgent(def, agentRef);
                    String prefixedName = "wf:" + agentDef.name() + ":" + agentDef.version();
                    AgentConfig config = toAgentConfig(agentDef, prefixedName);
                    results.put(nodeId, activities.runAgent(prefixedName, context, config));
                    context = results.get(nodeId);
                }
                case "decision" -> {
                    // Evaluate branches, determine next node
                }
                case "end" -> {
                    // Final result
                }
            }
        }
        return new WorkflowResult(results, context);
    }
}
```

### 9.9 Next Steps

1. **workflow-runner:** Port ConditionEvaluator, DeclarativePlanner, DeclarativeAgentWorkflow
2. **workflow-runner:** WorkflowStore (persistence, versions), GraphCompiler (validation)
3. **workflow-runner:** REST endpoints (CRUD, validate, save, versions)
4. **workflow-ui:** All pages (dashboard, runs, workflows, agents, etc.)
5. **workflow-ui:** SSE streaming, settings, observability, testbench
6. **workflow-ui:** elkjs auto-layout, undo/redo, multi-select
7. **workflow-ui:** Backend integration (API client on workflow-runner)

## Quarkus-Workflow

# Quarkus Workflow Integration

## Goal

Integrate the workflow runner (ReactFlow-based workflows) and the workflow-ui (React) into the Quarkus stack, so that a single native binary serves both the Agent-Chat-UI (`/`) and the Workflow Editor (`/workflow`) and exposes the Workflow REST API under `/api/workflows*`.

## Architecture (Target)

```
┌─────────────────────────────────────────────┐
│  Quarkus Native Binary (port 8080)          │
│                                             │
│  /            → Agent-Chat-UI (index.html)  │
│  /workflow    → Workflow-Editor (React SPA) │
│  /api/*       → JAX-RS (Agents, Sessions,  │
│                 Workflows, Admin, ...)       │
│  /mcp         → MCP Server                  │
│                                             │
│  Shared: QocEngine, WorkflowStore,           │
│          GraphCompiler, WorkflowExecutor     │
└─────────────────────────────────────────────┘
```

## Steps

### Step 1 – Dependency & Bean-Wiring
- Add `workflow-runner` as a dependency in `quarkus/pom.xml` (exclude slf4j-simple).
- CDI beans: `WorkflowStore`, `CheckpointStore` (path configurable via `engine.workflow.storage-dir`).
- Config: `engine.workflow.storage-dir=${ENGINE_WORKFLOW_STORAGE_DIR:./wf-data}`.

### Step 2 – Port the JAX-RS Resource
- `WorkflowResource` under `/api/workflows` (CRUD, validate, versions, run).
- Uses `engine.qocEngine()` + `WorkflowStore`.
- Instantiate `WorkflowExecutor` per request.

### Step 3 – Native Reflection (Jackson)
- `@RegisterForReflection` on `WorkflowDefinition` etc. OR `reflect-config.json`.
- Test: `mvn -Pnative package` starts without Jackson errors.

### Step 4 – Include UI Assets (React)
- `npm run build` in `workflow-ui/` → `dist/`.
- Copy into `quarkus/src/main/resources/META-INF/resources/workflow/`.
- Optional `ui` profile in the quarkus pom (frontend-maven-plugin).

### Step 5 – SPA Fallback
- Option A: Hash router in React (no server changes).
- Option B: JAX-RS `@Path("/workflow/{path:.*}")` → `index.html`.

### Step 6 – API Alignment
- workflow-ui uses `baseURL: '/api'` + `/workflows` → matches Quarkus.
- Vite proxy in dev to `:8080`.

### Step 7 – Navigation
- Link from `/` → `/workflow` and back.

### Step 8 – Test
- JVM mode: CRUD + Run (Multi-Node) + UI.
- Native mode: Binary starts, assets are served.

### Step 9 – Cleanup
- Keep `WorkflowRunnerMain` as standalone dev server (optional).
- Adjust scripts.

## Status

- [x] Step 1 – Dependency & Bean-Wiring
- [x] Step 2 – JAX-RS Resource
- [x] Step 3 – Native Reflection
- [x] Step 4 – UI Assets
- [x] Step 5 – SPA Fallback
- [x] Step 6 – API Alignment
- [x] Step 7 – Navigation
- [x] Step 8 – Test (JVM)
- [x] Step 9 – Cleanup

## Risks

- Jackson reflection in native (most common source of errors).
- SPA routing (fallback).
- WorkflowStore file I/O in container (volume mount).
- Shared QocEngine instance (session/state consistency).
"
## ReactFlow-temporal

# ReactFlow + QOC Engine — Plan & Analysis

**Status:** Draft (2026-11-10) · Goal: React UI with ReactFlow graph editor + QOC Engine as backend

---

## 1. Goal

A new React-based UI with ReactFlow as the graph editor, using the QOC Engine (not agentflow-app/quad-core) as the backend. Workflows are defined and executed in the ReactFlow format (Nodes + Edges). Agent configuration is performed via an integrated property window inside the graph editor.

---

## 2. Motivation

| Aspect | Current (Angular + agentflow-app) | Target (React + QOC Engine) |
|--------|-----------------------------------|---------------------------|
| UI framework | Angular 20 | React 19 |
| Graph editor | Custom SVG (~700 lines) | ReactFlow (@xyflow/react) |
| Backend | agentflow-app (Spring Boot + quad-core) | Temporal module (plain Java + QOC Engine) |
| Agent runtime | quad-core (mature, 289 tests) | QOC Engine (early stage, runPrompt = placeholder) |
| Storage | In-memory (quad-core) | Memory/SQLite/Postgres per port (QOC) |
| Workflow format | v2 (dependsOn arrays) | ReactFlow (Nodes + Edges) |

---

## 3. Is a "property window for agent config" included in agentflow?

**Partially.** agentflow has two separate views:

| Aspect | agentflow (Angular) | Desired (React) |
|--------|---------------------|-------------------|
| Node properties in the graph editor | ✅ Side panel (ID, Title, Type, Dependencies, Agent-Ref, HITL-Assignee, Loop-Body, Branches, Join-Type) | ✅ Same, as a ReactFlow side panel |
| Agent config (Model, Temperature, SystemPrompt, Tools, Guardrails) | ❌ **Not** in the graph editor. Separate page `/agents` with a form | ✅ **Property window** in the graph editor: select an agent node → edit agent config directly |
| Agent-Ref dropdown | ✅ In the graph editor | ✅ Same, plus inline editing |

**Conclusion:** agentflow has node properties in the graph editor, but agent config lives on a separate page. An **integrated property window** (agent config directly in the graph editor side panel) is **new** and is not part of agentflow.

---

## 4. ReactFlow format vs. agentflow v2 format

### 4.1 agentflow v2 format (dependsOn arrays)

```json
{
  "format": "quad.workflow",
  "schemaVersion": 2,
  "mainWorkflow": {
    "id": "support-triage",
    "name": "Customer Support Triage",
    "nodes": [
      { "id": "classify", "type": "agent", "title": "Classify ticket", "agent": { "ref": "ex-support-classifier" }, "requiresHumanApproval": true },
      { "id": "playbook", "type": "agent", "title": "Find playbook", "dependsOn": ["classify"], "agent": { "ref": "ex-playbook-finder" } },
      { "id": "respond", "type": "agent", "title": "Draft reply", "dependsOn": ["playbook"], "agent": { "ref": "ex-support-writer" } },
      { "id": "end", "type": "end", "title": "Done", "dependsOn": ["respond"] }
    ]
  },
  "agents": [
    { "id": "ex-support-classifier", "name": "Support Classifier", "model": "deepseek-v4.1-flash", "temperature": 0.1, "maxTokens": 1024, "systemPrompt": "..." }
  ]
}
```

**Structure:** Nodes have `dependsOn: string[]` — implicit edges. No explicit edge objects.

### 4.2 ReactFlow format (Nodes + Edges)

```json
{
  "nodes": [
    { "id": "classify", "type": "agent", "position": { "x": 0, "y": 0 }, "data": { "title": "Classify ticket", "agentRef": "ex-support-classifier", "requiresHumanApproval": true } },
    { "id": "playbook", "type": "agent", "position": { "x": 250, "y": 0 }, "data": { "title": "Find playbook", "agentRef": "ex-playbook-finder" } },
    { "id": "respond", "type": "agent", "position": { "x": 500, "y": 0 }, "data": { "title": "Draft reply", "agentRef": "ex-support-writer" } },
    { "id": "end", "type": "end", "position": { "x": 750, "y": 0 }, "data": { "title": "Done" } }
  ],
  "edges": [
    { "id": "e-classify-playbook", "source": "classify", "target": "playbook" },
    { "id": "e-playbook-respond", "source": "playbook", "target": "respond" },
    { "id": "e-respond-end", "source": "respond", "target": "end" }
  ],
  "agents": [
    { "id": "ex-support-classifier", "name": "Support Classifier", "model": "deepseek-v4.1-flash", "temperature": 0.1, "maxTokens": 1024, "systemPrompt": "..." }
  ]
}
```

**Structure:** Explicit nodes with position + edges. ReactFlow-native.

### 4.3 Conversion (ReactFlow ↔ v2)

| ReactFlow | v2 (agentflow) |
|-----------|----------------|
| `node.id` | `node.id` |
| `node.type` | `node.type` |
| `node.data.title` | `node.title` |
| `node.data.agentRef` | `node.agent.ref` |
| `node.data.requiresHumanApproval` | `node.requiresHumanApproval` |
| `edges.filter(e => e.target === node.id).map(e => e.source)` | `node.dependsOn` |
| `node.position` | (not in v2, but in localStorage/DB) |

**Recommendation:** Use the ReactFlow format internally (for the editor), convert to v2 for execution (for the backend). Or: accept the ReactFlow format directly in the backend.

---

## 5. Workflow execution based on the ReactFlow format

### 5.1 How agentflow executes

agentflow uses **LangGraph4j** (Java) for execution. The `DeclarativePlanner` flattens the v2 definition into a graph, and `DeclarativeAgentWorkflow` interprets it.

**Steps:**
1. `DeclarativePlanner.flatten()` — resolve sub-workflows inline
2. `DeclarativeAgentWorkflow.run()` — execute node by node
3. Per node: run the agent (LLM call), evaluate branches, handle loops, wait for HITL
4. Dependencies: `dependsOn` determines the order

### 5.2 How the QOC Engine should execute

The QOC Engine has a `Coordinator` and `ExecutionRunner`, but `runPrompt()` is a placeholder. The execution must be implemented from scratch.

**Approach: ReactFlow graph → QOC Session Engine**

```
ReactFlow JSON (Nodes + Edges)
    ↓
Conversion to v2 (dependsOn from Edges)
    ↓
DeclarativePlanner (learn from agentflow)
    ↓
ExecutionRunner (QOC Coordinator)
    ↓
Per node: QocEngine.runPrompt() (LLM call, once implemented)
```

### 5.3 What can be learned from agentflow

| Component | agentflow | QOC (new) | Action |
|-----------|-----------|-----------|--------|
| DeclarativePlanner | `DeclarativePlanner.java` (flatten, alias) | Adopt | Port (pure Java) |
| ConditionEvaluator | `ConditionEvaluator.java` (contains, equals, regex) | Adopt | Port (pure Java) |
| Node runner | `DeclarativeAgentWorkflow.java` (LangGraph4j) | New | Use QOC Coordinator |
| Agent execution | `AgentBuilder` + `Agent.execute()` | QOC `runPrompt()` | Wire LLM into QOC |
| HITL | Temporal Signal `decide` | Already in HitlWorkflow | Reuse |
| Sub-workflows | Inline flatten | Adopt | Port |

### 5.4 What differs (QOC vs. quad-core)

| Aspect | quad-core (agentflow) | QOC Engine | Consequence |
|--------|----------------------|------------|-------------|
| Agent builder | `AgentBuilder` with ModelFactory, Tools, Guardrails, Hooks | `AgentId` + Session (no builder) | Agent config must be stored as session metadata in QOC |
| LLM call | `Agent.execute()` / `executeStructured()` | `QocEngine.runPrompt()` (placeholder) | **Must be implemented**: ContextBuilder + ProviderAdapter in QOC |
| Tools | ToolRegistry + SseMcpProxy | ToolRuntime (separate) | Wire ToolRuntime into QOC |
| Memory | PersistentMemoryStore + MemoryCategory | SessionStore + JournalStore | Use memory adapter |
| Provenance | ProvenanceTracker | (not available) | Optional: add ProvenanceStore to QOC |
| Guardrails | GuardrailPlugin + PiiAnonymizerHook + AuditTrailHook | PermissionEngine | Use PermissionEngine in QOC |
| Storage | In-memory (quad-core) | Memory/SQLite/Postgres per port | Use QOC storage backends |

---

## 6. Storage in agentflow vs. QOC (in-memory mode)

### 6.1 agentflow (quad-core) storage

agentflow uses quad-core, which stores **in-memory**:
- `PersistentMemoryStore` — in-memory with optional persistence (file/DB)
- `CheckpointService` — in-memory or SQLite (via `CheckpointStore`)
- Session state — in-memory

**No** configurable storage backends per port. Global in-memory or SQLite.

### 6.2 QOC storage (per port)

QOC has **StorageFactory** + **Stores** + **StorageConfig**:

```java
// Per-port configurable
StorageConfig config = new StorageConfig(StorageKind.MEMORY);
// Or: engine.storage.session-store=sqlite
// Or: engine.storage.journal-store=postgres
```

**Ports:**
- `SessionStore` — session metadata
- `JournalStore` — event journal
- `ClaimStore` — distributed claims
- `MemoryStore` — agent memory
- `CheckpointStore` — graph checkpoints
- `ProviderStore` — LLM provider config
- `IntegrationStore` — integrations

**Backends:** MEMORY, SQLITE, POSTGRES (configurable per port)

### 6.3 Differences

| Aspect | agentflow (quad-core) | QOC Engine |
|--------|----------------------|------------|
| Storage granularity | Global (in-memory or SQLite) | Per port (Memory/SQLite/Postgres) |
| Configuration | `agentflow.checkpoint.path` | `engine.storage.<port>=memory\|sqlite\|postgres` |
| Adapter pattern | None (directly in-memory) | StorageFactory + Stores record |
| Scaling | Single node | Multi-node (Postgres) |
| Persistence | Optional (file) | Always (when SQLite/Postgres) |

### 6.4 In-memory mode in QOC

For the Temporal module (in-memory), `StorageKind.MEMORY` is used:

```java
Stores stores = StorageFactory.create(StorageKind.MEMORY, memoryBudget);
StorageConfig config = new StorageConfig(StorageKind.MEMORY);
QocEngine engine = QocEngine.create(stores, config, clock, false);
```

**Consequence:** Data is not persistent. Temporal provides durability via workflow replay. Storage backends are for session state, not workflow state.

---

## 7. Agent config: global vs. defined in AgentConfig

### 7.1 How agentflow handles agent config

In agentflow, agents are defined in the workflow definition as an `agents[]` array:

```json
{
  "agents": [
    {
      "id": "ex-support-classifier",
      "name": "Support Classifier",
      "model": "deepseek-v4.1-flash",
      "temperature": 0.1,
      "maxTokens": 1024,
      "topP": 1.0,
      "tools": [],
      "guardrailsInput": [],
      "guardrailsOutput": [],
      "hooks": [],
      "jsonOutput": true,
      "active": true,
      "systemPrompt": "You classify customer support tickets..."
    }
  ]
}
```

**Agent config is part of the workflow definition.** Each workflow has its own agents. No global agent registry.

### 7.2 How QOC should handle agent config

In QOC there are **no** agent definitions. QOC uses `AgentId` (UUID) and `SessionInfo`. Agent properties (Model, Temperature, etc.) are not part of the session.

**Options:**

| Option | Description | Recommendation |
|--------|-------------|----------------|
| **A: Agent config in the workflow definition** (like agentflow) | Agents as part of the workflow JSON, referenced via `agent.ref` | ✅ Recommended (compatible with agentflow) |
| **B: Global agent registry** | Separate `/agents` endpoint, workflows reference agent IDs | 🟡 For reusable agents |
| **C: Agent config in QOC session** | Agent properties as session metadata | ❌ Session is for runtime state, not config |

**Recommendation: Option A** — agent config in the workflow definition (like agentflow). That is compatible and proven. Optionally add Option B for a global agent registry.

### 7.3 Property window for agent config

In the ReactFlow graph editor, when an agent node is selected:

```
Property Panel (side panel):
├── Node Properties
│   ├── ID: classify
│   ├── Type: agent
│   ├── Title: Classify ticket
│   ├── Agent-Ref: [dropdown: ex-support-classifier]
│   ├── requiresHumanApproval: [checkbox]
│   └── Dependencies: [checkboxes]
│
└── Agent Config (when Agent-Ref is chosen)
    ├── Name: Support Classifier
    ├── Model: [dropdown: deepseek-v4.1-flash, gpt-4o, ...]
    ├── Temperature: [slider: 0.0 - 2.0]
    ├── Max Tokens: [number: 1024]
    ├── Top P: [slider: 0.0 - 1.0]
    ├── System Prompt: [textarea]
    ├── Tools: [multi-select]
    ├── Guardrails Input: [checkboxes: pii, sql-injection, prompt-injection]
    ├── Guardrails Output: [checkboxes: pii, sql-injection, prompt-injection]
    ├── Hooks: [checkboxes: pii-masking, audit]
    └── JSON Output: [checkbox]
```

**Behavior:**
- Select an agent node → property panel shows node properties + agent config
- Change Agent-Ref → agent config is loaded from `agents[]`
- Change agent config → `agents[]` is updated
- "Save" → workflow definition (with agents) is saved

---

## 8. React project plan

### 8.1 Project structure

```
qoc/react-ui/                    # New React project
├── package.json
├── vite.config.ts
├── tsconfig.json
├── src/
│   ├── main.tsx
│   ├── App.tsx
│   ├── components/
│   │   ├── GraphEditor.tsx      # ReactFlow-based
│   │   ├── PropertyPanel.tsx    # Agent-config property window
│   │   ├── NodeTypes/           # Custom ReactFlow node components
│   │   │   ├── AgentNode.tsx
│   │   │   ├── DecisionNode.tsx
│   │   │   ├── LoopNode.tsx
│   │   │   ├── ForkNode.tsx
│   │   │   ├── JoinNode.tsx
│   │   │   ├── HitlNode.tsx
│   │   │   ├── SubworkflowNode.tsx
│   │   │   └── EndNode.tsx
│   │   ├── Sidebar.tsx
│   │   ├── Topbar.tsx
│   │   └── Toast.tsx
│   ├── pages/
│   │   ├── Dashboard.tsx
│   │   ├── Runs.tsx
│   │   ├── RunDetail.tsx
│   │   ├── Workflows.tsx
│   │   ├── WorkflowDetail.tsx
│   │   ├── Generate.tsx
│   │   ├── Agents.tsx
│   │   ├── Testbench.tsx
│   │   ├── Hitl.tsx
│   │   ├── Observe.tsx
│   │   ├── Examples.tsx
│   │   └── Settings.tsx
│   ├── services/
│   │   ├── api.ts               # REST client (fetch/axios)
│   │   └── runStream.ts         # SSE streaming
│   ├── store/
│   │   └── useWorkflowStore.ts  # Zustand or Jotai
│   ├── types/
│   │   ├── workflow.ts          # v2 + ReactFlow types
│   │   └── agent.ts             # Agent-config type
│   └── utils/
│       ├── convert.ts           # ReactFlow ↔ v2 conversion
│       └── autoLayout.ts        # elkjs integration
```

### 8.2 Dependencies

```json
{
  "dependencies": {
    "react": "^19.0.0",
    "react-dom": "^19.0.0",
    "react-router-dom": "^7.0.0",
    "@xyflow/react": "^12.0.0",
    "elkjs": "^0.9.0",
    "zustand": "^5.0.0",
    "axios": "^1.7.0",
    "react-hook-form": "^7.50.0",
    "zod": "^3.23.0",
    "tailwindcss": "^4.0.0",
    "@radix-ui/react-dialog": "^1.1.0",
    "@radix-ui/react-select": "^2.1.0",
    "lucide-react": "^0.400.0"
  }
}
```

### 8.3 Property window design

```
┌─────────────────────────────────────────────────────────────┐
│  Graph Editor (ReactFlow Canvas)          │  Property Panel  │
│                                           │                  │
│  ┌──────┐   ┌──────┐   ┌──────┐         │  Node: classify  │
│  │classify│──▶│playbook│──▶│respond│         │  Type: agent     │
│  └──────┘   └──────┘   └──────┘         │  Title: Classify │
│                                           │  Agent: [dropdown]│
│  ┌──────┐                                 │                  │
│  │  end  │                                 │  ┌─ Agent Config ─┐│
│  └──────┘                                 │  │ Model: deepseek ││
│                                           │  │ Temp: 0.1      ││
│                                           │  │ MaxTokens: 1024 ││
│                                           │  │ SystemPrompt:   ││
│                                           │  │ [textarea]      ││
│                                           │  │ Tools: [list]   ││
│                                           │  │ Guardrails:     ││
│                                           │  │ [checkboxes]    ││
│                                           │  └────────────────┘│
│                                           │                  │
│                                           │  [Save] [Reset]  │
└─────────────────────────────────────────────────────────────┘
```

---

## 9. Implementation order

### Phase 1: Set up the React project
1. Vite + React 19 + TypeScript
2. Install ReactFlow (@xyflow/react)
3. Configure Tailwind CSS
4. Basic routing (react-router-dom)
5. API client (axios) with proxy to the Temporal module

### Phase 2: Graph editor with ReactFlow
1. ReactFlow canvas with custom node types
2. Auto-layout (elkjs)
3. Drag & drop, click-to-connect
4. Node CRUD (add, delete, rename)
5. Property panel (side panel) for node properties
6. **Property window for agent config** (Model, Temperature, SystemPrompt, Tools, Guardrails)

### Phase 3: Conversion ReactFlow ↔ v2
1. `convert.ts`: ReactFlow → v2 (edges → dependsOn)
2. `convert.ts`: v2 → ReactFlow (dependsOn → edges)
3. Position persistence (localStorage + backend)

### Phase 4: Backend extension (Temporal module)
1. `POST /workflows/run` — accept ReactFlow JSON
2. Port `DeclarativePlanner` (pure Java)
3. Port `ConditionEvaluator` (pure Java)
4. Implement `QocEngine.runPrompt()` (LLM call)
5. Node runner with QOC Coordinator

### Phase 5: Full UI
1. All 13 pages (Dashboard, Runs, Workflows, etc.)
2. SSE streaming (RunStreamService)
3. Settings, observability, testbench
4. Examples (5 business cases)

---

## 10. What can be learned concretely from agentflow

| agentflow file | What to learn | Port to |
|-----------------|---------------|---------|
| `DeclarativePlanner.java` | Flattening of sub-workflows, alias to `end` | `temporal/.../planner/DeclarativePlanner.java` |
| `ConditionEvaluator.java` | Condition evaluation (contains, equals, regex) | `temporal/.../evaluator/ConditionEvaluator.java` |
| `DeclarativeAgentWorkflow.java` | Node interpretation (agent/decision/loop/fork/join/hitl/end) | `temporal/.../workflow/DeclarativeWorkflow.java` |
| `graph-model.ts` (Angular) | Node-VM mapping, auto-layout | `react-ui/src/utils/convert.ts` |
| `workflow-detail.ts` (Angular) | Graph editor integration, save/validate/version | `react-ui/src/pages/WorkflowDetail.tsx` |
| `agents.ts` (Angular) | Agent editor form | `react-ui/src/components/PropertyPanel.tsx` |
| `models.ts` (Angular) | Type definitions | `react-ui/src/types/workflow.ts` |

---

## 11. Open questions (still to be checked)

1. **QOC Engine LLM wiring:** When will `runPrompt()` be implemented? (ContextBuilder + ProviderAdapter in the QOC Engine)
2. **Agent config in QOC:** Where are agent properties (Model, Temperature, SystemPrompt) stored? In the workflow definition (like agentflow) or in a separate store?
3. **Tool integration:** How are tools (MCP, built-in) integrated into the QOC Engine? ToolRuntime exists but is not coupled to the LLM call.
4. **Guardrails:** How are guardrails (PII, SQL injection, etc.) implemented in the QOC Engine? PermissionEngine exists but is not coupled to agent execution.
5. **Provenance:** Does the QOC Engine need a ProvenanceTracker? (Optional for v1, but important for observability)
6. **Storage in in-memory mode:** Temporal provides durability via workflow replay. But session state (memory, checkpoints) is in-memory in QOC and is lost on restart. Is that acceptable for v1?
7. **ReactFlow ↔ v2 conversion:** Should the backend accept the ReactFlow format directly, or convert internally to v2? (Recommendation: backend accepts the ReactFlow format and converts internally)
8. **Property window scope:** Should the property window show only agent config, or also node properties (dependencies, branches, etc.)? (Recommendation: both, separated into tabs/accordion)

---

## 12. References

- agentflow UI design: `/home/torsten/dev/my-projects/agentflow-standalone/UI.md`
- agentflow Workflow-v2: `/home/torsten/dev/my-projects/agentflow-standalone/agentflow-app/src/main/resources/workflows/support-triage.json`
- QOC Engine: `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java`
- Temporal module: `qoc/temporal/src/main/java/de/augmentia/qoc/temporal/TemporalServer.java`
- Temporal-Engine.md: `qoc/docs/engineering/Temporal-Engine.md` (§9: AgentFlow analysis, ports)
- engineering/storage.md: `qoc/docs/engineering/engineering/storage.md`
- ReactFlow: https://reactflow.dev/
- elkjs: https://github.com/kieler/elkjs
- @xyflow/react: https://www.npmjs.com/package/@xyflow/react
## Workflow-Startup

# Workflow Stack – Startup Guide

## Quick Start (Docker)

```bash
cd deploy
docker compose -f docker-compose.workflow.yml up -d
```

URLs:
- Temporal UI:     http://localhost:8233
- workflow-runner: http://localhost:8097
- workflow-ui:     http://localhost:5173

## Manual Start (without Docker)

### 1. Temporal (Docker)
```bash
docker run -d --name qoc-temporal -p 7233:7233 -p 8233:8233 temporalio/auto-setup:latest
```

### 2. workflow-runner
```bash
cd qoc
export $(grep -v '^#' .env | xargs)
mvn -pl workflow-runner -am package -DskipTests -B
java -jar workflow-runner/target/workflow-runner-1.0.0-SNAPSHOT.jar ./wf-data
```
→ http://localhost:8097

### 3. workflow-ui
```bash
cd qoc/workflow-ui
npm install
npm run dev
```
→ http://localhost:5173

### 4. QOC Engine (optional, for LLM execution)
```bash
cd qoc
export $(grep -v '^#' .env | xargs)
mvn -pl quarkus -am package -DskipTests -B
java -jar quarkus/target/quarkus-app/quarkus-run.jar
```
→ http://localhost:8080

## Using Temporal

### Start a durable workflow
```bash
curl -X POST http://localhost:8097/workflows/run-durable \
  -H "Content-Type: application/json" \
  -d '{"workflow":{...},"input":"Hello"}'
```

### Check run status
```bash
curl http://localhost:8097/runs
curl http://localhost:8097/runs/{workflowId}
curl http://localhost:8097/runs/{workflowId}/events
```

### Terminate a run
```bash
curl -X POST http://localhost:8097/runs/{workflowId}/terminate
```

### SSE stream (live events)
```bash
curl -N http://localhost:8097/runs/{workflowId}/stream
```

### Temporal Web UI
http://localhost:8233 – shows all workflows, history, and status

## Tests
```bash
# E2E Test
bash scripts/e2e-workflow-test.sh

# Unit Tests
cd qoc && mvn test
```

