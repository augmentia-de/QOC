# Core & Layering — Agent Runtime, Agent Loop, Layering

> Consolidated from `engineering/core.md` and `engineering/core.md` (2026-12-01).

## Core

# Core – the extended agent-loop core

> **Purpose:** Synthesis and reference work for the *extended Core* of the
> agent loop: scope, components, ports, invariants, current state of the
> Java port, and the extraction boundary to the Outer Skin.
>
> **Relation to the Spec:** This document summarizes and organizes. In case of
> contradictions, the Spec under
> [`spec/session-engine/`](../spec/session-engine/README.md) applies, in
> particular
> [`12-execution-model.md`](../spec/session-engine/12-execution-model.md) and
> [`04-algorithms.md`](../spec/session-engine/04-algorithms.md).
>
> **Status:** 2026-11-09

## 1. Terms

| Term | Meaning |
|---|---|
| **Execution** | A "busy period" per session: Claim → Drain(s) → exactly one terminal event. |
| **Drain** | A runner pass: execute steps until no input remains or a control element (Move/Compaction) forms the boundary. |
| **Step** | Exactly one model call plus the tool executions resulting from it. |
| **Attempt** | A single model call within a Step (Retry/Continuation/Compaction create multiple Attempts per Step). |
| **Turn** | Conceptually: one user prompt until the finished answer; technically several Steps. |
| **Minimal core** | A single Step: build context → call model → execute tools → result. |
| **Extended core** | Minimal core **plus** Execution-Lifecycle: Admission, Delivery, Coordinator, Multi-Step-Drain, Compaction, Recovery. |

## 2. Scope of the extended core

### 2.1 Minimal core (A)

| Building block | Role |
|---|---|
| **Step** | A model call; consume stream, execute tool calls in parallel, normalize result. |
| **ContextBuilder** | Assemble agent, tools, instructions, history and model into a `Prepared` request. |
| **ProviderAdapter** | LLM interface (streaming, model metadata, error classification). |
| **ToolRuntime / ToolAuthorizer** | Tool snapshot, pre/post hooks, execution, authorization at the leaf. |
| **PermissionEngine** | Rule chain: Deny → Allow → Ask; stored approvals; hook. |
| **CompactionService** | Auto-compaction before a request when the context window fills up. |
| **Resilience** | `RetryPolicy`, `LoopDetector`, `ErrorClassifier`, `TriageService`, `PreflightChecker`. |

### 2.2 Extended core (A + B)

| Building block | Role |
|---|---|
| **Coordinator** | Exactly one Execution per session, Claim (Write-Ahead), Doorbell (Coalescing), Terminal-Event. |
| **ExecutionRunner / Drain** | The actual loop: `reach_boundary` → `run_step` → next Step, until `Done`/`Moved`/`Reloaded`. |
| **Admission** | Idempotent enqueue into the Inbox, hooks/attachments, then `wake`. |
| **Delivery** | Deliver steers/queue at safe boundaries; only delivered input is model-visible. |
| **Revert** | Commit open reverts before new work. |
| **Recovery** | Collect claims after process crash, Resume-Budget (max. 10), Synthetic-Message. |
| **SessionService / Retention** | Session lifecycle and cleanup. |
| **Ports** | Stores, Clock, Approval/Question/Policy sources, Wake, Notification. |

## 3. Components and responsibilities

### 3.1 Orchestration

| Class | Package | Responsibility |
|---|---|---|
| `Coordinator` | `runtime.execution` | `wake`/`interrupt`/`shutdown`; acquire Claim; exactly one terminal event; follow-up Execution via Doorbell. |
| `ExecutionRunner` | `runtime.execution` | Interface `run(session, execution, scope) → ExecutionOutcome`. **The Drain logic lives here.** |
| `ExecutionScope` | `runtime.execution` | Scope merge (`Input` dominates `Control`). |
| `SessionExecution` | `runtime.execution` | Runtime state of an Execution: Doorbell, Stop-Flag, interrupt reason. |
| `ExecutionOutcome` | `runtime.execution` | `Succeeded` / `Failed` / `Interrupted`. |
| `Recovery` | `runtime.execution` | Open claims after restart; resume counter; Synthetic-Message. |
| `Step` | `runtime.step` | A model call; parallel tool calls (max. 8, FIFO); `Finished`/`Failed`/`NeedsCompaction`/`Paused`. |
| `StepResult` | `runtime.step` | Result types of a Step (`Finished`, `Failed`, `NeedsCompaction`, `Paused`). |

### 3.2 Context and request

| Class | Package | Responsibility |
|---|---|---|
| `ContextBuilder` | `runtime.context` | `prepare(...)`: System-Prompt, Instructions, History, Tools, Tool-Choice, Header, Cache-Key. |
| `Prepared` | `runtime.context` | Frozen request for exactly one Step; `toRequest()`. |
| `AgentProfile` | `runtime.context` | Agent configuration (System, `maxSteps`, Permissions, Plan-Mode, Ask-Mode). |
| `ContextSize`, `ConversationFolding`, `TitleGenerator` | `runtime.context` | Context size, folding, title generation. |
| `ModelRequest`, `ModelMessage`, `GenerationOptions` | `core.contract.provider` | Provider-neutral request model. |

### 3.3 Model and tools

| Class | Package | Responsibility |
|---|---|---|
| `HttpProviderAdapter` | `runtime.provider.client` | HTTP/SSE adapter, event translation, stream validation. |
| `OpenAiRequestEncoder`, `JsonEventTranslator`, `SseReader` | `runtime.provider.client` | OpenAI-compatible serialization/deserialization. |
| `ToolRegistry` | `runtime.tool.registry` | Registration of tool definitions. |
| `ToolRuntime` | `runtime.tool.runtime` | Tool execution: hooks, decode, authorizer, PermissionGate, output normalization. |
| `ToolAuthorizer` | `runtime.tool.runtime` | Decides whether a tool is executable in the current snapshot. |
| `ToolCall`, `ToolOutcome`, `ToolDefinition`, `ToolContext` | `core.contract.tool` | Domain types of the tool layer. |

### 3.4 Permissions

| Class | Package | Responsibility |
|---|---|---|
| `PermissionEngine` | `runtime.permission.engine` | `decide`/`assertAllowed`/`reply`; Ask-Mode; stored approvals. |
| `PendingApprovals` | `runtime.permission.engine` | Open approval requests per session. |
| `PermissionCheck`, `PermissionDecision`, `PermissionRules` | `core.eval` | Rule evaluation, Deny-before-Allow, Ask dominance. |
| `ApprovalStore`, `ApprovalSource` | `core.port.store` / `core.port.human` | Persistence and human response source. |

### 3.5 Compaction

| Class | Package | Responsibility |
|---|---|---|
| `CompactionService` | `runtime.compaction` | Produce summary, set epoch, journal events. |
| `CompactionPolicy`, `CompactionWindow`, `CompactionContext` | `runtime.compaction` | When/how much to compact. |
| `OverflowCompaction` | `core.eval` | Detection "context overflow → compaction possible". |

### 3.6 Admission and delivery

| Class | Package | Responsibility |
|---|---|---|
| `Admission` | `runtime.session.core` | Idempotent enqueue, hooks/attachments, `wake`. |
| `AdmissionResult` | `runtime.session.core` | `admitted`, `new`, error cases. |
| `Delivery` | `runtime.session.delivery` | Steers before queue, control elements first; makes input visible. |
| `Revert` | `runtime.session.revert` | Commit open reverts before new input. |
| `SessionService`, `SessionRetention` | `runtime.session.core` | Lifecycle, retention. |

### 3.7 Cross-cutting

| Type | Package | Role |
|---|---|---|
| `EventBus`, `Journal`, `PayloadCodec` | `core.event` / `core.port.store` | Events, durable log, serialization. |
| `Clock` | `core.port.runtime` | Time source (testable). |
| `SessionWake` | `core.port.runtime` | Decoupling Admission → Coordinator. |
| `ApprovalSource`, `QuestionSource`, `PolicySource`, `NotificationChannel` | `core.port.human` | Human interaction. |
| `Json`, `JsonValue`, `Schema` | `core.json` | Value model and schema. |

## 4. Flow of the extended core

### 4.1 Execution (Coordinator)

```
wake(session, scope)
  ├─ already running? → Doorbell := merge(Doorbell, scope); return
  └─ otherwise: acquire Claim
       ├─ Claim empty → end
       └─ publish ExecutionStarted
            → runner.run(session, execution, scope)   ← Drain
            → Terminal-Event (Succeeded/Failed/Interrupted)
            → release Claim (except Shutdown)
            → Doorbell set? → wake(...) (Follow-up)
```

### 4.2 Drain (target state per Spec)

```
drain(session, scope, continuation)
  plugins.awaitActivation
  cleanOrphanedCompactions / cleanOrphanedToolCalls
  step := continuation.step ?? 1
  while true:
      r := reachBoundary(session, scope, step, entering, continuation)
      if r != Ready: return r
      continuation := r.continuation
      done := runStep(r.context, step)
      step += 1
      entering := false
```

`reachBoundary` decides:
- **Control elements** (Compaction/Move) → precedence, possibly new context.
- **Delivery** (Steers immediately, Queue only at calm boundary).
- **Abort** when nothing remains (`Done`).
- **Step-Reset** on new input.

### 4.3 Step (implemented in `Step`)

```
runStep(prepared, context)
  events := provider.stream(prepared.toRequest())
  toolCalls := []
  for e in events:
      publish(e)
      if e = ToolCallRequested: toolCalls += e
      if e = Finished: finish, usage
      if e = ProviderFailed:
          needsCompaction? → NeedsCompaction
          otherwise → Failed
  if finish == null → Failed(INCOMPLETE_STREAM)
  if toolsDisabled && ToolCallLeak → Failed
  if toolsDisabled && toolCalls not empty → all Calls Failed
  if hasQuestion → execute sequentially
  else → parallel (max. 8) via ExecutorService
  return Finished(finish, usage, events, outcomes)
```

### 4.4 Attempt/retry boundary

- **One Step = exactly one model call** (G-06). The next Step reloads the History.
- **Retry** (same Assistant-Message-ID) on transient errors before output.
- **Continuation** on errors after output (Synthetic-Message, new ID).
- **Compaction** on context overflow (new ID, new context).
- **OutputLimit** → Synthetic-Message "Split the work", new ID.
- **Paused** (Approval/Question) ends the Step in a typed way and is continued later.

## 5. Ports and adapters (hexagonal boundary)

The core knows **only interfaces**. Concrete technology lives in `engine.adapter.*`
and in the Quarkus-Skin.

| Port | Package | Adapter (examples) |
|---|---|---|
| `SessionStore`, `SessionReader` | `core.port.store` | `adapter.sql.SqlSessions`, `adapter.sqlite.SqliteSessions` |
| `ConversationStore`, `Conversation` | `core.port.store` | `adapter.sql.SqlConversation` |
| `Journal` | `core.port.store` | `adapter.sql.SqlJournal`, `adapter.sqlite.SqliteJournal` |
| `ClaimStore` | `core.port.store` | SQL/SQLite implementations |
| `SnapshotStore` | `core.port.store` | `adapter.sql.SqlSnapshots` |
| `ApprovalStore` | `core.port.store` | `adapter.sql.SqlApprovals` |
| `ToolOutputStore`, `ToolResultCache` | `core.port.store` | SQL/SQLite |
| `InstructionStore` | `core.port.store` | SQL/SQLite |
| `CredentialStore` | `core.port.store` | SQL/SQLite |
| `FileSystem` | `core.port.world` | `adapter.fs.NioFileSystem`, `CachedFileSystem` |
| `ProcessRunner` | `core.port.world` | `adapter.process.JdkProcessRunner`, `SandboxedProcessRunner` |
| `RemoteShell` | `core.port.world` | `adapter.ssh.MinaSshRemoteShell` |
| `HttpTransport` | `core.port.world` | `adapter.net.JdkHttpTransport` |
| `InstructionLoader` | `core.port.world` | `adapter.fs.NioInstructionLoader` |
| `Clock` | `core.port.runtime` | `adapter.time` (System-Clock, Test-Clock) |
| `SessionWake` | `core.port.runtime` | Coordinator-Wake |
| `ApprovalSource`, `QuestionSource`, `PolicySource` | `core.port.human` | HTTP/UI-Adapter |
| `ProviderAdapter` | `core.contract.provider` | `runtime.provider.client.HttpProviderAdapter` |

**Rule:** `engine.core.*` remains free of Quarkus, Jackson, CDI, HTTP and
database drivers. All technical concerns belong in `engine.adapter.*` or in the
Quarkus-Skin.

## 6. Invariants

### 6.1 Execution (X-series)

| # | Invariant |
|---|---|
| X-1 | At most one active Execution per session; further Wakes set exactly **one** Doorbell. |
| X-2 | An Execution = a virtual thread. |
| X-3 | Tool calls of a Step run in parallel, limited by a quota (default 8, configurable 1–32, FIFO). |
| X-4 | No blocking I/O under a lock; `ReentrantLock`, critical section only for state change. |
| X-5 | No `ThreadLocal` for session context; session ID is passed through. |
| X-6 | Abort is Interrupt **plus** its own channel; never reinterpreted as an error. |
| X-7 | Shutdown leaves the Claim standing (Recovery); user abort releases it. |
| X-8 | Waiting sessions hold no thread (Inbox). |

### 6.2 Ordering (G-series)

| # | Guarantee |
|---|---|
| G-01 | Admission before Execution: Inbox row exists before work is scheduled. |
| G-02 | Delivery before visibility: only `InboxDelivered` makes input model-visible. |
| G-03 | `ToolCalled` before the side effect. |
| G-04 | Terminal-Event after the side effect. |
| G-05 | Tool calls parallel, **publication** in call order. |
| G-06 | One Step = one model call; the next Step reloads the History. |
| G-07 | Terminal-Events after cleanup (immediate confirmation on interrupt). |
| G-08 | Interrupt ends running tool calls without discarding parked inputs. |

### 6.3 Recovery

- Recovery is **at-least-once**: it prevents parallel runs, not
  repeated side effects after an abort.
- Resume-Budget: **max. 10 attempts** per session; afterwards
  `ExecutionFailed` and Claim release.
- Before resuming, `SyntheticRaised` ("Server was restarted") is
  published.

## 7. Current state of the Java port

### 7.1 Present (engine module, pure Java)

| Area | Status |
|---|---|
| `Step` (a model call, parallel tools, Paused/Compaction/Failed) | ✅ implemented |
| `ContextBuilder` + `Prepared` | ✅ implemented |
| `ToolRuntime`, `ToolRegistry`, `ToolAuthorizer` | ✅ implemented |
| `PermissionEngine`, `PendingApprovals` | ✅ implemented |
| `CompactionService` | ✅ implemented |
| `Admission`, `Delivery`, `Revert` | ✅ implemented |
| `Coordinator`, `Recovery`, `SessionExecution` | ✅ implemented |
| Ports (`core.port.*`) + SQL/SQLite/FS/Process/SSH adapters | ✅ implemented |
| Provider-Client (`HttpProviderAdapter`) | ✅ implemented |
| `TurnPolicy` | ⚠️ defined, but **not used** |

### 7.2 Not yet in the core

| Gap | Details |
|---|---|
| **ExecutionRunner implementation** | Only the interface exists. The Drain loop (`advanceToStep`, `reach_boundary`, `Moved`/`Reloaded`) is **not ported**. |
| **Coordinator in the productive path** | `Coordinator` is currently only instantiated in tests. The productive loop runs in `quarkus/.../Engine.prompt` (`while (true)` with Step-Budget, Retry, Triage, Persistence). |
| **Cross-Step persistence** | Tool results/History are persisted in the Quarkus `Engine`, not in the core runner. |
| **Multi-Step boundary** | Delivery/Compaction/Move as Step boundary is described in the Spec, but not yet wired in the Java core. |

> **Consequence:** The "extended Core" is conceptually and in its building
> blocks present, but currently **split in two**: the individual parts live
> in the `engine` module, while the orchestrating Multi-Step-Loop is still in
> the Quarkus-Skin (`Engine.prompt`). A real extraction must first port the
> Drain loop into the core.

## 8. Extraction boundary

### 8.1 What belongs in the core

```
agent-kernel/
  core/
    contract/      ProviderAdapter, ToolExecutor, ToolGate, Hooks, ModelRequest
    eval/          TurnPolicy, PermissionRules, OutputBounding, ProviderClassifier
    model/         SessionId, AgentId, Messages, Events, Fehler
    port/          Stores, Clock, Approval/Question/Policy, FileSystem, ProcessRunner
    event/         EventBus, Journal, PayloadCodec
    json/          Json, Schema
  runtime/
    execution/     Coordinator, ExecutionRunner, Recovery, SessionExecution
    session/       Admission, Delivery, Revert, SessionService
    context/       ContextBuilder, Prepared, AgentProfile
    step/          Step, StepResult
    tool/          ToolRuntime, ToolRegistry, ToolAuthorizer
    permission/    PermissionEngine, PendingApprovals
    compaction/    CompactionService, CompactionPolicy
    resilience/    RetryPolicy, LoopDetector, ErrorClassifier, TriageService
    provider/      HttpProviderAdapter (or keep as adapter)
```

### 8.2 What stays outside

- `engine.adapter.*` – SQL/SQLite, FS, Process, SSH, Net, Logging
- `quarkus/` – HTTP-API, SSE, Security (OIDC/Basic), UI, Metrics, Native-Config
- `deploy/`, `cli/`, `apps/tui/`, `test-client/` – Tools and skins
- UI, Auth0, Deployment

### 8.3 Dependency rules

1. `core.*` must **not** know anything from `runtime.*` or `adapter.*`.
2. `runtime.*` may know `core.*` and Ports, but no concrete adapter.
3. `adapter.*` implements Ports; must not make `core.*` and `runtime.*` depend downward.
4. The Quarkus-Skin wires everything via CDI and only calls
   `ExecutionRunner`/`Coordinator`/`Admission`.
5. No `Impl` classes outside the adapter layer.

## 9. Open points / next steps

1. **Port the Drain loop** (`ExecutionRunner` implementation):
   `reachBoundary`, Delivery, Compaction, Move, Step-Reset.
2. **Bring `Coordinator` into the productive path** and switch `Engine.prompt`
   to `Admission` + `Coordinator`.
3. **Activate `TurnPolicy`** (Step/Tool/Token/Wall-Time budget centrally
   instead of in the skin).
4. **Pull persistence into the runner**: Tool results, Assistant-Messages,
   Step endings and Terminal-Events must be published from the core.
5. **Add ArchUnit rules** for the core/adapter boundary.
6. **Load tests** for X-2/X-3/X-8 (virtual threads, tool quota, 1,000
   waiting sessions).

## 10. References

- [`spec/session-engine/README.md`](../spec/session-engine/README.md)
- [`spec/session-engine/04-algorithms.md`](../spec/session-engine/04-algorithms.md)
- [`spec/session-engine/12-execution-model.md`](../spec/session-engine/12-execution-model.md)
- [`spec/session-engine/07-invariants.md`](../spec/session-engine/07-invariants.md)
- [`spec/java-packages.md`](../spec/java-packages.md)
- [`history/flow-db-service/02-stufe-2-execution-runner.md`](../history/flow-db-service/02-stufe-2-execution-runner.md)

## Layering

# Layering – Agent Runtime vs. Workflow Orchestration

> **Purpose:** Defines the layer boundary between the Agent Runtime (core)
> and workflow orchestration. Clarifies where subagents/tools live and where
> resilience, SAGA, dependencies and cross-session wake belong.
>
> **Status:** 2026-11-09 (Decision)
>
> **References:** [`engineering/core.md`](./core.md),
> [`engineering/orchestration.md`](./orchestration.md),
> [`engineering/resilience.md`](./resilience.md),
> [`engineering/storage.md`](./storage.md).

## 1. Decision

**Both layers make sense.** Subagents live in the **core**, but only as
**helpers (primitives)** – without resilience, saga or dependencies.
Workflow orchestration sits **on top** and uses subagents as **workers**.

| Level | Question | Knows subagents/tools as … |
|---|---|---|
| **Agent Runtime (core)** | "How do I execute **one** turn?" | **Tool** – `subagent` is a tool the agent can call. |
| **Workflow layer (top)** | "How do I distribute **multiple** tasks across multiple agents?" | **Participant** – subagents are workers controlled by the workflow. |

## 2. What belongs in the core (Agent Runtime)

Everything that executes a **single** agent turn:

| Building block | Role |
|---|---|
| `Step` | One model call + parallel tool execution |
| `ContextBuilder` / `Prepared` | Context of a turn |
| `ToolRuntime` / `ToolAuthorizer` | Tool execution |
| `PermissionEngine` | Authorization per turn |
| `CompactionService` | Context management |
| `Coordinator` (single-session) | Claim, doorbell, terminal event of **one** session |
| `Admission` / `Delivery` | Inbox of a session |
| `Recovery` (single-session) | Claim-based resumption |
| `ProviderAdapter` | LLM call |

### 2.1 Subagents in the core – only as helpers

The core provides the **primitives** so the agent can delegate:

| Building block | Role in the core |
|---|---|
| `SubagentTool` | `ToolDefinition` in the snapshot – the agent can call `subagent` |
| `SubagentRunner` | Execution primitive: `run(session, agent, prompt)` |
| `BackgroundTasks` | Primitive registry: task ID, status, result (in-memory) |
| `SubagentSessionRegistry` | Parent/child tracking |
| `PermissionGate` | Authorization of delegation |
| `ToolRuntime` | Hooks, decode, encode |

**The core knows nothing about:** dependencies, DAGs, tiers, compensations,
durable persistence, cross-session wake, quotas, versioning.

The core executes a `subagent` call and returns a result. Period.

## 3. What belongs in the workflow layer (top)

Orchestration of **multiple** agent turns:

| Building block | Role |
|---|---|
| `TaskNode` + `dependsOn` | Task model with dependencies |
| DAG scheduler | Ordering, parallelism, fan-out/fan-in |
| `TaskTier` (research/analyze/execute/saga) | Policy over agent profiles |
| `SagaRunner` + compensations | Multi-step transactions |
| `BackgroundTaskStore` (durable) | Persistence across restarts |
| `TaskResultDelivery` | Inbox-steer to parent |
| Task quota per session | Resource governance |
| Version/schema versioning | Lifecycle of definitions |
| Heartbeat (task/worker) | Observability across sessions |
| Scheduler/webhook triggers | External entry points |

### 3.1 Subagents in the workflow layer – as workers

Here subagents are not tools but **participants** in a plan:

- "Start research subagent A, then analysis subagent B, then execute C."
- "Run A and B in parallel, wait for both, then C."
- "If C fails, compensate B and A."

The workflow layer decides:
- **When** a subagent starts (dependencies).
- **Which tier** it uses (research/analyze/execute/saga).
- **Whether** it must be durable.
- **How** the result is forwarded (inbox delivery).

## 4. Communication between the layers

The workflow layer uses the core **only through ports**, never through internals:

```
┌─────────────────────────────────────────────────────┐
│ Workflow layer (runtime/workflow)                   │
│   TaskService, DAG-Scheduler, SagaRunner,           │
│   TaskStore, HeartbeatPublisher, Quota              │
│        │  Ports (SessionStore, Journal, Inbox,      │
│        │  ClaimStore, SessionWake, ToolRuntime)     │
└────────┼────────────────────────────────────────────┘
         │
┌────────┼────────────────────────────────────────────┐
│ Agent Runtime (engine core)                        │
│   Session, Coordinator, Step, ContextBuilder,       │
│   ToolRuntime, PermissionEngine, Compaction         │
└────────────────────────────────────────────────────┘
```

| Workflow action | Core port used |
|---|---|
| Task starts subagent | `SessionService.create` + `Coordinator.wake` |
| Task result to parent | `Admission.admit` + `SessionWake.wake` |
| Task claim (durable) | `ClaimStore.acquire/release` |
| Task events | `Journal.append` |
| Tool execution in task | `ToolRuntime` (via `Step`) |
| Permission in task | `PermissionEngine` |
| Heartbeat | `EventBus.publishLive` + Journal |
| Quota | Semaphore (runtime primitive) |

**Rule:** The core imports **nothing** from the workflow layer.
The dependency points only downward (Workflow → Core).

## 5. Allocation: where things live

| Concept | Core (Runtime) | Workflow layer |
|---|---|---|
| `SubagentTool` as tool definition | ✅ | ❌ (uses it only indirectly) |
| `SubagentRunner.run(session, agent, prompt)` | ✅ | ✅ (calls it) |
| `BackgroundTasks` (registry) | ✅ (primitive) | ✅ (controls lifecycle) |
| `SubagentSessionRegistry` | ✅ | ❌ |
| Task dependencies, DAG | ❌ | ✅ |
| Tier model | ❌ | ✅ |
| SAGA + compensations | ❌ | ✅ |
| Durable task persistence | ❌ | ✅ |
| Cross-session wake | ❌ | ✅ (uses `SessionWake`) |
| Task quota per session | ❌ | ✅ |
| Version/schema versioning | ❌ | ✅ |
| Heartbeat (execution, single-session) | ✅ | ❌ |
| Heartbeat (task/worker) | ❌ | ✅ |
| Permission check for subagent | ✅ | ❌ (delegates to core) |
| Tool snapshot filtering | ✅ | ❌ (delegates to core) |

## 6. Why not just one layer?

| Approach | Problem |
|---|---|
| **Core only** (subagents as tools, no workflow) | No dependencies, no SAGA, no durable tasks, no cross-session wake. The agent must orchestrate everything itself → complex, error-prone. |
| **Workflow only** (everything orchestrated) | Workflow would have to know about tool execution, permissions, context building, compaction → violates single responsibility, hard to test. |
| **Both (core + workflow)** | Clear separation: core = "one turn", workflow = "coordinate many turns". |

**Mnemonic:** The core provides the **primitive** "execute subagent X".
The workflow layer **composes** plans with dependencies, tiers and
compensations from it. Resilience and saga live **only** at the top.

## 7. Current state in QOC (mixed)

In the code the separation is not yet clean:

| Building block | Current location | Should be |
|---|---|---|
| `BackgroundTasks` | `runtime/tool/subagent/` | `runtime/workflow/` |
| `SubagentTool.executeBackground` | `runtime/tool/subagent/` | `runtime/workflow/` (calls `SubagentRunner`) |
| `TaskTool` | `runtime/tool/subagent/` | `runtime/workflow/` (or HTTP API) |
| `SubagentSessionRegistry` | `runtime/tool/subagent/` | `runtime/workflow/` |
| `Engine` (Quarkus) | orchestrates subagents + live events | Workflow layer uses `Engine` as core API |
| `MAX_CONCURRENT_SUBAGENTS` | `Engine.java:2249` | `TaskQuota` in workflow layer |

## 8. Migration steps

1. Move `BackgroundTasks` + `SubagentTool.executeBackground` + `TaskTool` +
   `SubagentSessionRegistry` out of `runtime/tool/subagent/` into
   `runtime/workflow/` (pure package rename).
2. Add `TaskNode` + `dependsOn`; `TaskService` as facade.
3. Implement DAG scheduler (`TaskScheduler`).
4. Introduce tier definitions as data.
5. Define `BackgroundTaskStore` port; memory and SQL adapters.
6. Cross-session wake via `Admission`/`SessionWake`.
7. SAGA + compensations (durable, journal events).
8. Heartbeat (`HeartbeatPublisher`) as workflow component.
9. Quota per session in `TaskService`.
10. ArchUnit rules for the layer boundary.

## 9. When does the separation pay off, when not?

| Criterion | Separation pays off | Separation not needed |
|---|---|---|
| **Scope** | Multi-session workflows, SAGA, durable tasks | Only single subagents, no DAG |
| **Testability** | Workflow tests against fake core | Simple subagent calls |
| **Scaling** | Workflow as own service | Single process |
| **Team** | Separate responsibility core/workflow | Small team |
| **Complexity** | Dependencies, compensations, versions | No dependencies |

**Recommendation for QOC:** The separation pays off because:
- The building blocks already exist and are only misplaced.
- The spec already describes a layering (Coordinator = single-session,
  workflow = multi-session).
- Durable tasks and SAGA require persistence the core should not know
  about.
- The hexagonal architecture fits: workflow is a `runtime.*` module that
  uses `core.*`, but not the other way around.

**If you only need simple subagents** (no DAG, no SAGA, no persistence),
the current structure is sufficient. The separation becomes relevant once
you need **dependencies, versions or compensations**.

## 10. References

- [`engineering/core.md`](./core.md) §2 (core scope), §8 (extraction boundary)
- [`engineering/orchestration.md`](./orchestration.md) (task dependencies, tiers, SAGA)
- [`engineering/resilience.md`](./resilience.md) (variants B/C, heartbeat, recovery)
- [`engineering/storage.md`](./storage.md) (persistence, journal as source of truth)
- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/` (current building blocks to be moved)
- `qoc/quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` (subagent wiring, live events)
- `qoc/docs/spec/session-engine/12-execution-model.md` (execution model)
- `qoc/docs/spec/session-engine/04-algorithms.md` (algorithms)


## Consolidated: QocEngine Loop (simple view + tables)

# QocEngine Loop – Parallel Isomorphic Usage

> **Purpose:** The same `QocEngine.runPrompt` loop and the same `StepResult` contract – once as a **deterministic workflow run**, once as an **LLM-driven agent run**.

![QocEngine Loop – workflow run at top, shared tables in the middle, agent run at bottom](qocengine-loop.svg)

> **Note:** The SVG is the authoritative representation. The earlier Mermaid draft has been removed because Mermaid does not support fixed positions. The workflow run runs at the top; the agent run is started from the agent node (`W4`) and returns its result to `W5` via `childSessionId`.

## Can you specify positions in Mermaid?

**No** – Mermaid does not support absolute coordinates for nodes. Ordering can only be influenced indirectly:

- `direction TB` / `LR` per graph and subgraph
- order of declaration
- grouping into subgraphs
- invisible edges (`~~~`) for forced ordering
- `linkStyle` only for lines, not for positions

For exact positions you need a different tool:

- **Graphviz DOT** with `neato -n` and `pos` attributes
- **draw.io**, **Excalidraw** or **tldraw** (manual layout)
- **Mermaid + ELK** (`%%{init: {"layout": "elk"}}%%`) for better automation, but still without fixed coordinates

## The identical logic

| Phase | Workflow-Run | Agent-Run |
|---|---|---|
| **WHILE** | `stepNo <= maxSteps` | `stepNo <= maxSteps` |
| **STEP** | determine next node | LLM call |
| **TOOL** | execute node (agent, mcp_call, decision, …) | execute tool |
| **RESULT** | `StepResult` | `StepResult` |
| **Self-link** | `RESULT → WHILE` | `RESULT → WHILE` |
| **End** | `WorkflowDone` | `Finished` |

## What is the "child session"?

The child session is the session of the agent node. It is created with `engine.createSession(...)` and contains:

- its own `WHILE` loop,
- its own `session_message` history (user/assistant/tool messages),
- its own `event` entries (`Step*`, `Tool*`, `Execution*`),
- its own result, which is returned to the workflow node as `NodeResult`.

The link is recorded in the workflow journal:

| From | To | Field |
|---|---|---|
| Workflow-Node | Agent-Run | `WorkflowNodeCompleted.childSessionId` |
| Workflow-Run | Workflow-Session | `session.id = runId` |
| Agent-Run | Agent-Session | `session.id = childSessionId` |

## Important tables (dual-use)

> **Legend:** "yes" = used directly in this loop; "indirect" = via the nested agent/tool run; "no" = not in this loop.

| Table | Content | Workflow-Run | Agent-Run | Note |
|---|---|---|---|---|
| `session` | Session header | **yes** | **yes** | `runId` vs. `childSessionId` |
| `session_message` | Conversation (`id`, `session_id`, `seq`, `type`, `data`, `parent_id`) | **yes** | **yes** | Workflow: prompt + node output as `AssistantMessage`; Agent: complete turns including tool cards. `SystemMessage` is a `type` value, not a separate table. |
| `event` | Event journal (`aggregate_id`, `seq`, `type`, `data`) | **yes** | **yes** | Workflow: `WorkflowRun*` / `WorkflowNode*`; Agent-Run: `Step*` / `Tool*` / `Execution*` |
| `event_sequence` | Sequence counter per `aggregate_id` | **yes** | **yes** | |
| `session_claim` | Active execution claim | **yes** | **yes** | prevents parallel runs |
| `resume_counter` | Resume attempts | **yes** | **yes** | |
| `session_inbox` | Steering/queue messages | **yes** | **yes** | |
| `pending_approval` | HITL approvals | indirect | **yes** | Workflow HITL pauses; agent tools create approvals |
| `question_request` | Questions to humans | indirect | **yes** | |
| `saved_approval` | Saved approval rules | indirect | **yes** | project-scoped approval rules |
| `tool_output` | Tool artifacts | no | **yes** | `mcp_call` uses MCP directly, not the `ToolOutputStore` |
| `tool_result_cache` | Idempotency cache | no | **yes** | |
| `instruction_state` | Instruction state | no | **yes** | `workflowMode` does not invoke `ContextBuilder` per step |
| `instruction_entry` | Instruction values | no | **yes** | |
| `instruction_blob` | Instruction blobs | no | **yes** | |
| `snapshot` | File snapshots | no | **yes** | tool runs / revert |
| `snapshot_file` | Snapshot files | no | **yes** | |
| `workflow_definition` | Workflow spec (SSOT) | **yes** | no | |
| `workflow_version` | Workflow versions | **yes** | no | |
| `agent_definition` | Agent spec (DB) | **yes** | **yes** | Workflow node references, agent run executes |
| `mcp_server` | MCP server config | **yes** | **yes** | `mcp_call` and MCP tools |
| `credential` | MCP/integration credentials | **yes** | **yes** | OAuth/secrets for MCP |

> **Note:** There is no separate table `system_messages`. System messages live in `session_message` with `type = 'SystemMessage'`. The combined table nodes in the middle band group tables of the same role; all mentioned tables are included.

## Key takeaway

There is **no separate workflow-run table**. The workflow state is replayed from `event` (`WorkflowRunJournal`). Workflow run and agent run are both normal sessions; they are distinguished only by `session_id` / `aggregate_id`. As a result, `session_message`, `event`, and the session tables are genuine dual-use tables.
## Consolidated: Directory Scoping

# Per-Task Directory-Scoping (only certain directories writable)

> Status: Plan (2026-11-14)
> Reference: `history/overview.md`, `engineering/workflow.md`, `config/README.md`

## 1. Goal

For a task (workflow node), code changes should only be allowed in certain
directories; all other paths are **read-only**. The agent must **know** about
this restriction (awareness), must not work around it (no code duplication, no
wrappers/abstractions, no evading), and the restriction must be **adjustable
per task** or resettable via `reloadConfig`.

## 2. Problem

- OpenCode permissions are **static per agent ID**, not session- or
  task-dependent. A session inherits the permissions of its agent.
- Workflow agents receive no permission rules in `Engine.runPrompt`, because
  `agentCatalogue.config(prefixedName)` returns null → `agentRules =
  ContextBuilder.defaults(...)` (everything allowed). `sessionRules` is empty.
- If the agent only gets a generic "permission denied", it typically tries to
  work around it (duplicate code, build wrappers, evade into allowed paths) —
  exactly what should be prevented.

## 3. Data model

### 3.1 `WorkflowDefinition.Agent`

New field:

- `allowedWritePaths: List<String>` — Default `List.of()` = unrestricted.
  Non-empty = allowlist (only these paths writable).

### 3.2 `WorkflowDefinition.NodeData`

New field:

- `allowedWritePaths: List<String>` — Default `null` = inherits from agent.
  Non-null = override for this node (adjustable per task).

### 3.3 `QocEngine.AgentConfig`

New field:

- `allowedWritePaths: List<String>` — passed to the permission system at
  runtime.

## 4. Agent awareness (system prompt injection)

In `DefaultNodeDispatcher` (during `runAgent`/`toAgentConfig`):

- Effective paths = `node.data().allowedWritePaths()` if non-null, otherwise
  `agent.allowedWritePaths()`.
- If non-empty: append to the system prompt:

> ## Writable directories
> You may only modify files under: <paths>. All other paths are read-only.
> IMPORTANT: Do not duplicate code into writable directories, do not create
> wrapper/abstraction layers to bypass this restriction, and do not rename/move
> files to work around it. If a required change falls in a read-only path, stop
> and report it to the user instead of working around it.

This way the agent plans from the start only within the allowed paths.

## 5. Enforcement

### 5.1 Problem

Workflow agents receive no permission rules (see section 2).

### 5.2 Solution (Option A — recommended)

Extend `Engine.createSession(...)` with a `List<Rule> permissions` parameter
(or attach rules to `SessionInfo` afterwards). In `runAgent`, translate the
effective `allowedWritePaths` into rules:

- `deny edit *`
- `allow edit <path>/**` for each path

and attach them to the session. The existing `permissionGate` then checks
`sessionRules` automatically (last match wins, deny overrides stored
approvals).

Advantages:
- Uses the existing permission infrastructure (sessionRules, deny-override,
  audit).
- No special handling in the Engine.
- Rules are per session, hence per task; a new run automatically uses the
  current values.

### 5.3 Deny text (instructive)

When a write attempt falls outside `allowedWritePaths`, the permission check
should not just return "denied" but an explicit instruction:

> Write denied: `<path>` is read-only. Allowed write paths: `<paths>`.
> Do NOT duplicate code, create wrappers, or work around this restriction.
> If the required change is in a read-only path, stop and report the limitation
> to the user.

### 5.4 Deny vs. Ask

- **Recommendation: `deny` (hard)**, not `ask`. Reason: `ask` would prompt the
  user, and the agent could still try to build workarounds upon approval. A
  hard `deny` with a clear message makes it unambiguous to the agent that the
  path is off-limits.
- The user can adjust `allowedWritePaths` for the task and restart (or
  `reloadConfig`) as needed.

### 5.5 Shell protection

The shell scanner checks inferred directories, but `echo > file` or `sed -i`
in a read-only path could slip through. Therefore:

- If `allowedWritePaths` is non-empty: set `shell` to `ask` by default (or
  `deny` for known write commands).
- Alternatively: mark shell commands that write to read-only paths as `deny`
  in the scanner.

### 5.6 Symlinks / traversal

Canonicalize paths (like `external_directory`), otherwise bypass.

## 6. Per-task adjustability + reload

- `NodeData.allowedWritePaths` is defined per node → different tasks (nodes)
  can have different scopes.
- `Agent.allowedWritePaths` as default for all nodes using this agent.
- Override in the UI (PropertyPanel) per node.
- On change: `reloadConfig()` or a new workflow run uses the new values (no
  cache problem, since recomputed per run).

## 7. Failure case: agent behavior on deny

- The agent should **not** duplicate code, build wrappers, or evade into
  allowed paths.
- On a deny: **skip** the affected part and report it in the result instead
  of improvising.
- Record NodeResult with a warning so the user sees:
  - Which path was blocked,
  - Which `allowedWritePaths` were active,
  - That the agent stopped/reported.
- The workflow run should **continue** (not fail immediately), but record the
  warning in the log.

## 8. Import/Export (SSOT)

- `QocAgentConverter.fromQoc` / `fromQocRuntime`: adopt `allowedWritePaths`
  (default empty).
- `AgentMarkdownExporter.toMarkdown`: write `allowedWritePaths` as a
  frontmatter list (`allowedWritePaths:`).
- `AgentMarkdownLoader`: parse it (analogous to the `toolAllow` block).

## 9. UI

- `workflow-ui`: `PropertyPanel.tsx` — field "Writable directories" (list of
  paths) for agent nodes.
- `Agents.tsx` — field for global agents.
- Extend TypeScript types (`workflow.ts`).

## 10. Tests

- Unit: `DefaultNodeDispatcher` — `allowedWritePaths` from node overrides
  agent; empty = unrestricted.
- Enforcement: permission check denies on write attempt outside paths
  (integration with PermissionGate).
- Round-trip: Markdown export/import of paths.
- Behavior: agent receives instructive deny text and system prompt hint.

## 11. Implementation order

1. Data model (Agent, NodeData, QocEngine.AgentConfig) — compiles.
2. System prompt injection (awareness) — low risk.
3. Enforcement via session rules (Option A) — core.
4. Import/Export + UI.
5. Tests.

## 12. Risks / open questions

- **Shell tools:** The shell scanner checks inferred directories;
  `allowedWritePaths` as `edit` rules cover `write`/`edit`/`patch`, but not
  shell-based write operations (e.g. `echo > file`). For those, additional
  `shell` rules or the scanner would be needed.
- **Symlinks / traversal:** Canonicalize paths (like `external_directory`),
  otherwise bypass.
- **Empty = unrestricted vs. read-only everywhere:** Default should be `[]` =
  unrestricted (backwards compatibility). If "read-only everywhere" is desired,
  explicitly `[]` with a `deny edit *` rule — but that's a different
  semantics. Recommendation: `[]` = unrestricted, non-empty = allowlist.
- **Partial restriction:** If the agent needs a change that touches both
  allowed and read-only paths, it should make the change in the allowed paths
  where possible and stop and report for the read-only parts — not try to
  "relocate" the functionality into allowed paths.

## Consolidated: Structured Output

# Structured Output (JSON Schema) for Agents and Workflows

## Overview

Agents and workflow nodes can define a `responseSchema` (JSON Schema).
The LLM is then forced via the synthetic `submit_result` tool to produce a
structured result. The result ends up in
`EngineResult.structured()` / `NodeResult.structured` and is converted
into a `Map<String,Object>` via `StructuredOutputConverter.toMap(...)`.

## HTTP Path (Quarkus)

```http
POST /api/session/{id}/prompt
Content-Type: application/json

{ "text": "…", "responseSchema": { "type": "object", "properties": { "answer": { "type": "string" } }, "required": ["answer"] } }
```

Server-side: `JsonSchema.parse(JsonValues.fromJava(request.responseSchema()))`.

## Workflow Path

- `WorkflowDefinition.Agent.responseSchema: Map<String,Object>` (JSON Schema)
- `NodeData.responseSchema` (override per node)
- `DefaultNodeDispatcher` parses the schema and passes it to `QocEngine.runPrompt(..., Option<Schema>)`.
- `EngineResult.structured()` is populated from the `submit_result` tool call.

## Converter

- `JavaRecordToJsonSchema.fromClass(Class<?>)` – reflection over Records/POJOs.
- `OpenApiToJsonSchema.fromSpec(spec, schemaName)` – OpenAPI 3.x → JSON Schema.
- Endpoints: `POST /api/schema/from-class`, `/from-openapi`, `/validate`.

## UI

- `Agents.tsx`: Textarea "Response Schema" + import buttons.
- `PropertyPanel.tsx`: toggle + schema textarea.
- `GraphEditor.tsx`: badge on agent nodes with schema.
- `Testbench.tsx`: uses the HTTP path (usable immediately).
- `Runs.tsx` / `Observe.tsx`: structured result as a JSON tree.

## Validation

Client: `JSON.parse`. Server: `JsonSchema.parse(...)` → `Result.Err` on an invalid schema.
