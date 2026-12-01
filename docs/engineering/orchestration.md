# Orchestration — Task Dependencies, SAGA, Additional Nodes

> Consolidated from `engineering/orchestration.md`, `engineering/orchestration.md`, `engineering/orchestration.md` (2026-12-01).

## Task-Orchestration

# Task Orchestration – Dependencies, Tiered Versions, SAGA

> **Purpose:** Detailed description of how tasks in QOC depend on each other, are
> tiered, versioned and executed as a SAGA – including durable persistence,
> cross-session wake and task quota.
>
> **Status:** 2026-11-09 (analysis / planning, not implemented)
>
> **References:** [`engineering/resilience.md`](./resilience.md),
> [`engineering/core.md`](./core.md), [`engineering/storage.md`](./storage.md).

## 1. Starting Point in QOC

Already available:

| Building block | File | What it can do |
|---|---|---|
| `BackgroundTasks` | `engine/.../runtime/tool/subagent/BackgroundTasks.java` | In-memory registry per parent: `create`, `succeed`, `fail`, `cancel`, `await`, `list`, `get` |
| `SubagentTool` | `.../SubagentTool.java` | `background=true` → virtual thread; `tasks=[...]` → batch (`executeBatch`, sequential/fail-fast by default; `parallel=true` → bounded fan-out with partial results) |
| `SubagentSessionRegistry` | `.../SubagentSessionRegistry.java` | Parent→Child mapping |
| HTTP Tasks | `HttpApi.java:513,525` | `GET /session/{id}/tasks`, `POST .../tasks/{taskId}/cancel` |
| SSE | `Engine.java:2404/2437/2448/2454` | `SubagentStarted/Finished/Cancelled` |

**What is missing:** Dependencies between tasks, tiers (Research … Saga),
version/schema versioning, compensation on partial failures, persistence across
restarts.

---

## 2. Task Dependencies (`dependsOn`)

### 2.1 Model

A task can specify a list of task IDs that must be completed before it.

```java
public record TaskNode(
    String id,
    String agent,
    String prompt,
    List<String> dependsOn,          // Task-IDs
    TaskTier tier,                   // research | analyze | execute | saga
    int version,                     // Definitionsversion
    TaskState state,
    Option<String> result,
    Instant created,
    Instant finished
) {}
```

### 2.2 Semantics

- A task with `dependsOn` does not start immediately but enters the state
  `WAITING`.
- It becomes `READY` once **all** predecessors have `SUCCEEDED`.
- If a predecessor fails (`FAILED`/`CANCELLED`), the successor becomes
  `BLOCKED` (or `CANCELLED`, depending on policy).
- A task without `dependsOn` is immediately `READY`.

**Why useful:** Prevents task B from working with incomplete data from A;
enables parallel execution of independent tasks; makes data flow explicit.

### 2.3 Concrete in QOC

- `TaskNode` gets `List<String> dependsOn`.
- `BackgroundTasks.create(parent, agent, dependsOn)` checks that all IDs
  exist.
- `tryStartReady(parent)` starts all tasks whose predecessors have all
  `SUCCEEDED` and a slot is free.

---

## 3. DAG Scheduler

### 3.1 Concept

A lightweight scheduler for directed acyclic graphs (DAG) of tasks. Tasks can
have multiple predecessors (diamond) and multiple successors (fan-out); no
cycles allowed.

### 3.2 Flow

```
1. Task is created → check predecessors → WAITING or READY
2. Scheduler finds all READY tasks (all predecessors SUCCEEDED)
3. Starts as many as there are free slots (quota)
4. On terminal event of a task:
   a. Update predecessor status
   b. Re-run tryStartReady()
   c. Possibly mark successors as BLOCKED
```

### 3.3 Advantages over `executeBatch` (today)

| `executeBatch` (default) | DAG scheduler (proposed) |
|---|---|
| Strictly sequential | Parallel where possible |
| Fail-fast (first error aborts everything) | Configurable: block or cancel |
| `parallel=true`: bounded fan-out, partial results | same, plus dependencies |
| No result passing | Result interpolation |
| No dependencies | Explicit `dependsOn` |
| Single tool call | Multiple tasks with quota |

### 3.4 Diamond DAG Example

```
        ┌─► Task B (analyze API) ─┐
Task A (research) ─┤                  ├─► Task D (implement)
        └─► Task C (analyze DB) ─┘
```

A runs first. B and C run in parallel. D starts only once both B and C are
finished.

---

## 4. Result Interpolation

### 4.1 What

The result of a predecessor task is inserted into the prompt of a successor
task.

### 4.2 Mechanisms

| Mechanism | Description | Suitability |
|---|---|---|
| **Text interpolation** | `{{task_<id>.result}}` in the prompt is replaced by the result text | simple, readable |
| **Structured** | Result as JSON object in the prompt context | type-safe, complex |
| **Artifact reference** | `artifact://task_<id>/result` → successor reads via `read` tool | for large results |

### 4.3 Example

```
Task A (research): "Recherchiere REST-API-Best-Practices"
  → Ergebnis: "1. Pagination via cursor, 2. Rate-Limiting via Token-Bucket, ..."

Task B (analyze, dependsOn=[A]):
  Prompt: "Analyze the following best practices for relevance to QOC:
           {{task_A.result}}"
```

### 4.4 Limits

- Result size: large results should be referenced as artifacts, not inlined.
- The agent must know that it is working with an interpolated result.
- On a `FAILED` predecessor: interpolation fails → successor `BLOCKED`.

---

## 5. Tier Model (research / analyze / execute / saga)

### 5.1 What

Four levels that determine the character of a task. Each level has its own
tool access, step limits, sandbox and durability.

| Tier | Character | Tools | maxSteps | Sandbox | Durable |
|---|---|---|---|---|---|
| **research** | read-only, no side effects | read, glob, grep, webfetch, websearch | 5 | read-only | no |
| **analyze** | analysis, may write drafts | research + write/edit (scratch) | 10 | workspace-write | no |
| **execute** | execution with side effects | full catalog | 20 | configurable | yes |
| **saga** | multi-step, transactional | full catalog + compensations | 50+ | configurable | yes |

### 5.2 Why Tiers?

- **Safety:** A research task cannot destroy anything.
- **Cost:** Research needs fewer steps and no durability.
- **Clarity:** The caller states what they want ("research" vs.
  "implement").
- **Quota:** Research tasks can be parallelized more aggressively.

### 5.3 Implementation

```java
public enum TaskTier { RESEARCH, ANALYZE, EXECUTE, SAGA }

public record AgentProfile(..., TaskTier tier) { ... }
// Or at call time:
// subagent(agent="researcher", prompt="...", tier="research")
```

The tier definition controls: `maxSteps`, `tools.allow/deny`, `sandbox`,
`durable`, `compensations` (only for `saga`).

**Tier as data, not code:** JSON config or agent frontmatter, not
hardcoded `if` chains. Adjustable without rebuild.

```json
{
  "tiers": {
    "research": { "maxSteps": 5, "tools": ["read","glob","grep","webfetch","websearch"], "sandbox": "read-only", "durable": false },
    "analyze":  { "maxSteps": 10, "tools": ["read","write","edit","glob","grep"], "sandbox": "workspace-write", "durable": false },
    "execute":  { "maxSteps": 20, "tools": "*", "sandbox": "workspace-write", "durable": true },
    "saga":     { "maxSteps": 50, "tools": "*", "sandbox": "workspace-write", "durable": true, "compensations": true }
  }
}
```

---

## 6. SAGA with Compensations

### 6.1 Concept

A SAGA task consists of several **steps**, each of which has a
**compensation** (undo action). On failure, compensations run in **reverse
order**.

```
Saga: [Step1, Step2, Step3]
  Step1 OK → Comp1 registered
  Step2 OK → Comp2 registered
  Step3 FAIL → Comp2 → Comp1 (backwards)
  → Saga FAILED (with compensation status)
```

### 6.2 Data Model

```java
public record SagaStep(
    String name, String agent, String prompt,
    String compensationAgent, String compensationPrompt) {}

public record SagaDefinition(
    String id, int version, List<SagaStep> steps, List<String> dependsOn) {}

public record SagaExecution(
    String sagaId, String taskId, int currentStep,
    List<String> completedSteps, List<String> compensationsRun, SagaState state) {}
```

### 6.3 Compensation Rules

1. Every completed step can have a compensation.
2. On failure: compensations in **reverse** order.
3. Compensations must be **idempotent**.
4. Compensations are logged in the journal
   (`SagaCompensationStarted/Ended`).
5. If a compensation fails: `SagaCompensationFailed` →
   manual intervention (alert).

### 6.4 Journal Events for SAGA

```
SagaStarted, SagaStepStarted, SagaStepCompleted, SagaStepFailed,
SagaCompensationStarted, SagaCompensationCompleted,
SagaCompensationFailed, SagaCompleted, SagaFailed, SagaCancelled
```

### 6.5 Persistence

- SAGA tasks **must** be durable (journal + claim).
- On restart: running SAGA → `ORPHANED`; recovery decides
  (resume or compensate).
- The `BackgroundTasks` registry alone is not enough; it must be
  supplemented by journal-based persistence.

---

## 7. Version and Schema Versioning

### 7.1 Definition Version

- Every task/saga carries `version` (integer or SemVer).
- When the definition changes, the version is incremented.
- Running tasks keep their version (no upgrade mid-flight).
- Results carry the version (`TaskResult.metadata.version`).

### 7.2 Schema Versioning

- Task payloads are JSON with an optional `schemaVersion` field.
- Missing field → assume default version.
- Migration: old payloads are normalized on load.

### 7.3 Agent Configuration

- Agent definitions already have `hash` and `updatedAt`
  (`Engine.agent()`).
- The agent hash is stored at task start.
- On resume it is checked whether the definition changed
  (warning, no automatic upgrade).

**Why important?** Without versioning, an update to agent definitions
breaks all running tasks. With versioning, old definitions can keep
running while new tasks use the new version.

---

## 8. Durable Task Persistence

### 8.1 What

Tasks survive process restarts. Currently the `BackgroundTasks` registry is
**in-memory** and loses everything.

### 8.2 Solution (Journal-based)

```
TaskStarted   { taskId, parentSession, agent, promptHash, created }
TaskHeartbeat { taskId, at, phase }
TaskProgress  { taskId, at, message, percent? }
TaskSucceeded { taskId, at, childSession, text, usage }
TaskFailed    { taskId, at, error }
TaskCancelled { taskId, at, reason }
```

### 8.3 Flow

1. Task start: `Journal.append(TaskStarted)` (durable).
2. Heartbeat: periodically `TaskHeartbeat` (durable or in-memory only).
3. Terminal: `TaskSucceeded/Failed/Cancelled` (durable).
4. `BackgroundTasks` becomes the **read model** from the journal.
5. On restart: `TaskStarted` without terminal → `ORPHANED`; recovery
   decides (restart or mark as `FAILED(orphaned)`).

### 8.4 Claim Interaction

A durable task must hold the parent session's claim while it runs. On
restart the claim is recognized as "open" and task recovery is started.

---

## 9. Cross-Session Wake on Task Completion

### 9.1 What

When a background task (e.g. subagent) finishes, the parent session is
**automatically woken**, instead of polling.

### 9.2 Today vs. Goal

| Aspect | Today | Goal |
|---|---|---|
| Mechanism | `taskPoll` (`index.html:1331`), polling every 5 s | Event-driven |
| Latency | up to 5 s | immediate |
| Parent state | must be running | is woken |
| Result delivery | fetch via `GET /tasks` | Inbox delivery (`steer`) |

### 9.3 Flow (Goal)

```
Task finished → Journal.append(TaskSucceeded)
             → InboxEnqueued(parent, result)
             → SessionWake.wake(parent)
             → Parent step: Delivery → new step with result
```

### 9.4 Advantages

- No polling, no latency.
- Parent can do other work or sleep in the meantime.
- Result arrives as a `steer` item in the inbox.

### 9.5 Limits

- Result size: large results as `ArtifactRef` in the inbox, not
  inline.
- Ordering: Delivery happens at safe step boundaries.
- The parent must be able to run to process the result (or is woken at the
  next wake).

---

## 10. Task Quota per Session

### 10.1 What

Limit on how many background tasks a session may have at the same time.

### 10.2 Today vs. Proposal

| Quota | Today | Proposal |
|---|---|---|
| Global (all sessions) | 4 (`Engine.java:2249`) | configurable |
| Per session | – | 2 (new) |
| Per parent (depth) | max. 2 (`DEFAULT_MAX_DEPTH`) | stays |
| Per task queue | – | 100 (new) |
| Task runtime (hard limit) | – | configurable (new) |

### 10.3 Enforcement

```java
public String create(SessionId parent, String agent, List<String> dependsOn) {
    int running = runningCount(parent);
    if (running >= perSessionQuota) {
        throw new TaskQuotaExceededException(parent, running, perSessionQuota);
    }
    ...
}
```

**Backpressure:** When the queue is full, the call is rejected
(`429`/`TaskQuotaExceeded`), not blocked. Blocking would occupy the
execution thread.

---

## 11. Implementation in QOC: what exists, what is missing

| Capability | Status | File |
|---|---|---|
| Background-task registry (in-memory) | ✅ | `BackgroundTasks.java` |
| Virtual-thread execution | ✅ | `SubagentTool.java:183` |
| Batch execution (sequential default) | ✅ | `SubagentTool.executeBatch` |
| Parallel batch (opt-in) | ✅ | `SubagentTool.executeBatchParallel` |
| Task status/wait/cancel/list | ✅ | `TaskTool.java` |
| Parent/child tracking | ✅ | `SubagentSessionRegistry` |
| Live events (start/finish/cancel) | ✅ | `Engine.java:2404-2454` |
| HTTP tasks endpoints | ✅ | `HttpApi.java:513,525` |
| Task dependencies (`dependsOn`) | ❌ | new |
| DAG scheduler | ❌ | new |
| Result interpolation | ❌ | new |
| Tier model (research/analyze/execute/saga) | ❌ | new |
| SAGA with compensations | ❌ | new |
| Version/schema versioning | ❌ | new |
| Durable task persistence | ❌ | new (see `engineering/resilience.md`) |
| Cross-session wake on task completion | ❌ | new |
| Task quota per session | ❌ | new |

---

## 12. Implementation Plan (phased)

1. **Task dependencies** (`dependsOn`, DAG scheduler, result interpolation)
2. **Tier model** (research/analyze/execute/saga)
3. **SAGA** with compensations
4. **Version/schema versioning**
5. **Durable task persistence** (journal)
6. **Cross-session wake** (inbox delivery)
7. **Task quota per session**

Each phase builds on the previous one. Phases 1+2 are relatively small and
high-value. Phase 3 (SAGA) is the most complex and should only be
implemented after durable persistence (phase 5).

---

## 13. Example: Research → Analyze → Execute → Saga

```
Task A (research)   → researches facts
  └─ Task B (analyze, dependsOn=[A]) → analyzes A's result
       └─ Task C (execute, dependsOn=[B]) → implements
            └─ Task D (saga, dependsOn=[C]) → multi-step with compensation
```

- A: read-only, 5 steps, no durability.
- B: write in scratch, 10 steps.
- C: full catalog, 20 steps, durable.
- D: 50 steps, compensations on failure.

On failure in C: B and A remain (no compensation needed, since C has not
completed yet). On failure in D: compensations for D's completed steps,
then C's compensation (if defined).

---

## 14. Open Questions

1. Should `dependsOn` refer to task IDs or session IDs?
2. Should a failed predecessor **block** or **cancel** the successor
   (policy per task)?
3. Should the tier model be hard (tool filter) or soft (only maxSteps)?
4. Who defines SAGA compensations – the agent, the user, or code?
5. Should a task result be an `ArtifactRef` or text in the inbox?
6. How to handle parallel predecessors (`dependsOn=[A,B]`) – do both have
   to SUCCEEDED?
7. Should there be a global task queue or only per-session registries?

## 15. References

- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/BackgroundTasks.java`
- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/SubagentTool.java`
- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/TaskTool.java`
- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/SubagentSessionRegistry.java`
- `qoc/quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` (Subagent wiring, live events, semaphore)
- `qoc/quarkus/src/main/java/de/augmentia/oc/engine/http/HttpApi.java` (Tasks endpoints)
- `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/execution/Coordinator.java` (Claim, doorbell)
- [`engineering/resilience.md`](./resilience.md) (Variant B/C, heartbeat, recovery)
- [`engineering/core.md`](./core.md) (Coordinator, journal, inbox)
- [`engineering/storage.md`](./storage.md) (Persistence, journal as source of truth)
## SAGA

# SAGA – Durable Multi-Step Execution with Compensations

> **Purpose:** Explains how a SAGA task is executed, persisted, recovered, and
> compensated in QOC. Based on the concepts in
> [`engineering/orchestration.md`](./orchestration.md) §6 and the existing
> recovery implementation in `engine/runtime/execution/Recovery.java`.
>
> **Status:** 2026-11-10 – Concept + storage requirements documented;
> `Recovery` is wired up, a dedicated `SagaStore` does not yet exist.
>
> **Update 2026-11-22:** Tool-level undo is implemented
> ([`plans/done/saga-undo-tools.md`](../plans/done/saga-undo-tools.md)) and the complete
> tool-level saga is planned in
> [`plans/active/saga-orchestration.md`](../plans/active/saga-orchestration.md). This document
> describes the **task/workflow-step-level** SAGA; its `SagaStore` and durable
> step compensations are still not implemented. The two levels share the
> compensation idea but operate on different units (workflow step vs. tool call).
>
> **Code references:**
> - `engine/runtime/execution/Recovery.java` – Crash recovery (Claims)
> - `engine/runtime/execution/Coordinator.java` – Claim acquire/release
> - `engine/runtime/QocEngine.java` – `recover()`, Claim guard in `runPrompt`
> - `quarkus/.../http/Engine.java` – invocation of `qocEngine.recover()` at startup
> - `temporal/.../workflow/SagaWorkflowImpl.java` – Temporal example (toy)

---

## 1. What is a SAGA in QOC?

A SAGA is a **multi-step task**, where each step can have a
**compensation** (undo action). If a step fails, the compensations of the
already completed steps are executed in **reverse order**.

```
Saga: [Step1, Step2, Step3]
  Step1 OK  → Comp1 registered
  Step2 OK  → Comp2 registered
  Step3 FAIL → Comp2 → Comp1 (backwards)
  → Saga FAILED (with compensation status)
```

Properties:

- **Durable**: State must survive restarts.
- **At-least-once with idempotency**: Steps and compensations may be
  re-triggered during recovery, but must be idempotent.
- **Journal-based**: Every transition is logged as an event.
- **Claim-protected**: Exactly one active execution per session/saga.

## 2. Data Model

```java
public record SagaStep(
    String name, String agent, String prompt,
    String compensationAgent, String compensationPrompt) {}

public record SagaDefinition(
    String id, int version, List<SagaStep> steps, List<String> dependsOn) {}

public record SagaExecution(
    String sagaId, String taskId, int currentStep,
    List<String> completedSteps, List<String> compensationsRun, SagaState state) {}
```

States (`SagaState`):

```
RUNNING → (error) → COMPENSATING → (compensations done) → FAILED | COMPLETED
CANCELLED (manual)
ORPHANED (after crash, before recovery)
MANUAL_INTERVENTION (compensation failed)
```

## 3. Journal Events for SAGA

All transitions are recorded as `SessionEvent`/`Payload` in the journal:

```
SagaStarted
SagaStepStarted
SagaStepCompleted
SagaStepFailed
SagaCompensationStarted
SagaCompensationCompleted
SagaCompensationFailed
SagaCompleted
SagaFailed
SagaCancelled
```

Plus the normal execution events:

```
ExecutionStarted
ExecutionSucceeded
ExecutionFailed
ExecutionInterrupted
SyntheticRaised   (recovery hint to the model)
```

The journal is the **source of truth**. Projections (Session, Conversation,
Saga-State) are read models.

## 4. Required Storage Stores

### P0 – durable before every side effect

| Store | Tables | Rationale |
|---|---|---|
| `journal` | `event`, `event_sequence` | Timeline, replay, recovery decisions |
| `claims` | `session_claim`, `resume_counter` | Exactly one active execution; crash detection |
| `sessions` + `sessionReader` | `session`, `session_inbox` | Identity, agent, location, inbox |
| `conversation` | `session_message` | Context for each step |
| **new `SagaStore`** | see §5 | Materialized state for fast recovery |
| **durable `IdempotencyStore`** | see §6 | Exactly-once for forward/compensation steps |

### P1 – must survive restart

| Store | Tables | Rationale |
|---|---|---|
| `approvals` | `saved_approval`, `pending_approval` | HITL steps |
| `instructions` | `instruction_state`, `instruction_entry`, `instruction_blob` | Reproducibility |
| `workspaces` | columns in `session` | Workspace per step, pause state |
| `credentials` | `credential` | External calls |

### P2 – non-critical / derivable

| Store | Tables | Rationale |
|---|---|---|
| `snapshots` | `snapshot`, `snapshot_file` | File compensation / revert |
| `tool-outputs` | `tool_output` | Evidence, not state |
| `tool-cache` | `tool_result_cache` | Performance; no durability guarantee |

## 5. Proposal: SagaStore Schema

```sql
create table saga_definition (
  saga_id     text primary key,
  version     int  not null,
  definition  jsonb not null,
  created_at  timestamptz not null default now()
);

create table saga_execution (
  saga_id      text primary key,
  task_id      text not null,
  state        text not null,          -- RUNNING | COMPENSATING | COMPLETED | FAILED | CANCELLED | ORPHANED | MANUAL_INTERVENTION
  current_step int  not null default 0,
  version      int  not null,
  owner_id     text,
  updated_at   timestamptz not null default now()
);

create table saga_step (
  saga_id    text not null,
  step_no    int  not null,
  name       text not null,
  state      text not null,            -- PENDING | RUNNING | COMPLETED | FAILED | COMPENSATED
  attempts   int  not null default 0,
  idem_key   text not null,
  error      text,
  updated_at timestamptz not null default now(),
  primary key (saga_id, step_no)
);

create table saga_compensation (
  saga_id    text not null,
  step_no    int  not null,
  state      text not null,
  attempts   int  not null default 0,
  idem_key   text not null,
  error      text,
  updated_at timestamptz not null default now(),
  primary key (saga_id, step_no)
);
```

The journal remains the source of truth; `saga_execution`/`saga_step` are
materialized read models for fast recovery.

## 6. Idempotency – do not use the tool cache

`tool_result_cache` is **not** a durability guarantee:

- only populated when an `IdempotencyKey` is set
- deleted after 1 day (`RetentionService`)
- may be missing in memory mode

SAGA requires its own table:

```sql
create table idempotency_record (
  scope       text not null,          -- saga | tool | compensation
  key         text not null,
  status      text not null,          -- STARTED | SUCCEEDED | FAILED
  result      jsonb,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  primary key (scope, key)
);
```

Rule: Write `STARTED` **before** every side effect, then
`SUCCEEDED`/`FAILED`. During recovery, a `STARTED` record is found and the
action is not blindly repeated.

## 7. Compensation Rules

1. Every completed step may have a compensation.
2. On failure: compensations in **reverse** order.
3. Compensations must be **idempotent**.
4. Compensations are recorded in the journal
   (`SagaCompensationStarted/Ended`).
5. If a compensation fails: `SagaCompensationFailed` → state
   `MANUAL_INTERVENTION` + alert.

## 8. Restart/Recovery Flow

### Claim-based recovery (exists)

`Recovery.recover()` iterates over open claims:

1. Read `claims.open()`.
2. If the session is active in this process → skip.
3. `resumeAttempts >= MAX_RESUME_ATTEMPTS` (10) → `ExecutionFailed`, release claim.
4. Otherwise: append `SyntheticRaised` ("server was restarted"), release claim,
   then run `runPrompt` with the synthetic prompt.
5. `runPrompt` acquires a new claim and runs normally.

### SAGA recovery (to be implemented)

1. `select * from saga_execution where state in ('RUNNING','COMPENSATING')`.
2. Acquire lease/claim via CAS on `owner_id` + heartbeat.
3. Reconstruct step status from `saga_step` and journal.
4. `RUNNING` → resume from `current_step`; before each step persist
   `SagaStepStarted` + idempotency key.
5. On error → `state = COMPENSATING`; compensations backwards; persist each
   compensation durably.
6. Compensation failed → `SagaCompensationFailed`, state
   `MANUAL_INTERVENTION`, alert.
7. Terminal: `SagaCompleted`/`SagaFailed`/`SagaCancelled`.

### Current State

- `Recovery` is wired up (`QocEngine.recover()`, invocation in
  `Engine.wire()`), but uses `stores.claims()` and `Coordinator`.
- `QocEngine.runPrompt` acquires/releases claims; execution events are
  appended (`ExecutionStarted`, `ExecutionSucceeded`, `ExecutionFailed`).
- `QocEngine.recover()` resumes open claims with a synthetic prompt.
- There is **no** `SagaStore` and **no** saga events in `SessionEvent`.
- SAGA exists only as a Temporal example (`SagaWorkflowImpl`).

## 9. Alternative: Temporal

If SAGA runs via Temporal, **Temporal itself** is the durable store:

- Workflow history, retries, timers, signals, and activity results live in
  Temporal.
- QOC then only needs `journal` + `conversation` for trace and agent context.
- No QOC `SagaStore` needed.
- The existing `SagaWorkflowImpl` is only an example and is not connected to
  the QOC engine.

## 10. Configuration for Durable Runs

```properties
ENGINE_STORAGE=postgres          # or sqlite
ENGINE_RECOVERY_ENABLED=true
ENGINE_AUDIT_RETENTION_DAYS=0   # no event deletion
SESSION_RETENTION_DAYS=0        # no session deletion / no paused sweep
ENGINE_REVERT_SNAPSHOT=true
```

Note: `SESSION_RETENTION_DAYS=0` disables the entire
`RetentionService` executor, including audit purge and paused sweep. This is
desired for SAGA/long-running tasks.

## 11. Risks and Trade-offs

| Topic | Risk | Mitigation |
|---|---|---|
| At-least-once | duplicate side effects | Idempotency keys + `idempotency_record` |
| Claim leakage | session blocked after crash | `Recovery` + `MAX_RESUME_ATTEMPTS` |
| Compensation failed | manual intervention | `SagaCompensationFailed` + alert |
| Retention | states get deleted | retention set to 0 |
| Multi-node | SQLite not shareable | Phase 4: Redis/etcd/Kafka |

## 12. Open Questions

1. Should SAGA be implemented in QOC itself or in Temporal?
2. Is `SagaStore` modeled as its own port or as a projection from the journal?
3. How are compensations defined – by the agent, the user, or code?
4. Should `IdempotencyStore` replace or complement `ToolResultCache`?
5. Should snapshots be used for file compensation or explicit compensation
   scripts?

## 13. Sources

| Topic | Path |
|---|---|
| SAGA concept | `qoc/docs/engineering/engineering/orchestration.md` §6 |
| Storage priorities | `qoc/docs/engineering/engineering/storage.md` §4 |
| Recovery implementation | `qoc/engine/.../execution/Recovery.java` |
| Coordinator/Claims | `qoc/engine/.../execution/Coordinator.java` |
| QocEngine recovery | `qoc/engine/.../runtime/QocEngine.java` (`recover()`) |
| Temporal saga | `qoc/temporal/.../workflow/SagaWorkflowImpl.java` |
| Retention | `qoc/quarkus/.../http/RetentionService.java` |

## Additional-Nodes

# Additional Nodes — Dynamic Node Registration

**Status:** Plan (2026-11-11) · Reference: `engineering/react.md`, `engineering/react.md`

## Problem

`DefaultNodeDispatcher` has a **monolithic switch statement**. Every new node type requires:
1. A change in `DefaultNodeDispatcher` (new case)
2. A change in `GraphCompiler` (VALID_NODE_TYPES)
3. A change in the frontend (node component + PropertyPanel + types)

This is not scalable and violates the Open/Closed principle.

## Solution: NodeHandler Registry (analogous to ToolRegistry)

```
┌─────────────────────────────────────────────────────┐
│  NodeHandlerRegistry                                 │
│  ├── Map<String, NodeHandler> handlers               │
│  ├── register(type, handler)                        │
│  ├── dispatch(node, def, ctx, input) → NodeResult    │
│  └── listTypes() → Set<String>                      │
│                                                      │
│  Built-in Handlers:                                  │
│  ├── AgentNodeHandler                                │
│  ├── DecisionNodeHandler                             │
│  ├── StartNodeHandler                                │
│  ├── EndNodeHandler                                  │
│  ├── LoopNodeHandler                                 │
│  ├── ForkNodeHandler                                 │
│  ├── JoinNodeHandler                                 │
│  ├── HitlNodeHandler                                 │
│  ├── SubworkflowNodeHandler                          │
│  ├── LlmEvalNodeHandler                              │
│  ├── LlmSummarizeNodeHandler                         │
│  ├── EmailSendNodeHandler                            │
│  ├── EmailFetchNodeHandler                           │
│  └── EmailReadNodeHandler                            │
│                                                      │
│  Custom Handlers (via SPI/ServiceLoader):            │
│  └── MyCustomNodeHandler (provided by the user)     │
└─────────────────────────────────────────────────────┘
```

## Implementation

### 1. NodeHandler Interface

```java
public interface NodeHandler {
    /** The node type handled by this handler. */
    String type();

    /** Executes the node and returns the result. */
    NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                      WorkflowContext ctx, String input, NodeHandlerContext context);

    /** Validates the node configuration. */
    default List<String> validate(WorkflowDefinition.Node node) {
        return List.of();
    }
}
```

### 2. NodeHandlerContext (Shared Dependencies)

```java
public record NodeHandlerContext(
    QocEngine engine,
    WorkflowStore store,
    SubWorkflowExpander expander,
    EmailClient emailClient,
    TemplateResolver templateResolver
) {}
```

### 3. NodeHandlerRegistry

```java
public class NodeHandlerRegistry {
    private final Map<String, NodeHandler> handlers = new LinkedHashMap<>();
    private final NodeHandlerContext context;

    public NodeHandlerRegistry(NodeHandlerContext context) {
        this.context = context;
        // Register built-in handlers
        register(new AgentNodeHandler());
        register(new DecisionNodeHandler());
        register(new StartNodeHandler());
        register(new EndNodeHandler());
        register(new LoopNodeHandler());
        register(new ForkNodeHandler());
        register(new JoinNodeHandler());
        register(new HitlNodeHandler());
        register(new SubworkflowNodeHandler());
        register(new LlmEvalNodeHandler());
        register(new LlmSummarizeNodeHandler());
        register(new EmailSendNodeHandler());
        register(new EmailFetchNodeHandler());
        register(new EmailReadNodeHandler());

        // Load custom handlers via ServiceLoader
        ServiceLoader.load(NodeHandler.class).forEach(this::register);
    }

    public void register(NodeHandler handler) {
        handlers.put(handler.type(), handler);
    }

    public NodeResult dispatch(WorkflowDefinition.Node node, WorkflowDefinition def,
                              WorkflowContext ctx, String input) {
        NodeHandler handler = handlers.get(node.type());
        if (handler == null) {
            ctx.setNodeOutput(node.id(), "unknown type: " + node.type());
            return new NodeResult("skipped (unknown: " + node.type() + ")", null);
        }
        return handler.handle(node, def, ctx, input, context);
    }

    public Set<String> registeredTypes() {
        return Set.copyOf(handlers.keySet());
    }

    public boolean isRegistered(String type) {
        return handlers.containsKey(type);
    }
}
```

### 4. Example: AgentNodeHandler

```java
public class AgentNodeHandler implements NodeHandler {
    @Override
    public String type() { return "agent"; }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                            WorkflowContext ctx, String input, NodeHandlerContext context) {
        String agentRef = node.data().agentRef();
        WorkflowDefinition.Agent agentDef = findAgent(def, agentRef);
        String prefixedName = prefixedName(agentDef, agentRef);
        QocEngine.AgentConfig config = toAgentConfig(agentDef, prefixedName);

        String nodeInput = input;
        List<String> incoming = TopologicalSort.incomingSources(def, node.id());
        if (!incoming.isEmpty() && incoming.size() == 1) {
            Object predOutput = ctx.getNodeOutput(incoming.get(0));
            if (predOutput != null && !predOutput.toString().isBlank()) {
                nodeInput = predOutput.toString();
            }
        }
        nodeInput = TemplateResolver.resolve(nodeInput, ctx);

        EngineResult result = context.engine().runPrompt(prefixedName, nodeInput, config);
        Map<String, Object> structured = StructuredOutputConverter.toMap(result.structured());
        ctx.setNodeOutput(node.id(), structured != null ? structured : result.text());
        return new NodeResult(result.text(), structured);
    }

    @Override
    public List<String> validate(WorkflowDefinition.Node node) {
        List<String> errors = new ArrayList<>();
        if (node.data() == null || node.data().agentRef() == null || node.data().agentRef().isBlank()) {
            errors.add("Agent node " + node.id() + " requires agentRef");
        }
        return errors;
    }
}
```

### 5. Example: Custom Node Handler (provided by the user)

```java
// In a separate module or JAR
public class SlackNotifyNodeHandler implements NodeHandler {
    @Override
    public String type() { return "slack_notify"; }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                            WorkflowContext ctx, String input, NodeHandlerContext context) {
        String channel = TemplateResolver.resolve(node.data().title(), ctx);
        String message = TemplateResolver.resolve(node.data().defaultTarget(), ctx);
        // Slack API call...
        ctx.setNodeOutput(node.id(), Map.of("status", "sent", "channel", channel));
        return new NodeResult("Slack message sent to " + channel, Map.of("status", "sent"));
    }
}
```

Registration via `META-INF/services/de.augmentia.qoc.workflowrunner.runner.NodeHandler`:
```
com.example.SlackNotifyNodeHandler
```

### Advantages over the switch statement

| Aspect | switch statement | NodeHandler Registry |
|---|---|---|
| **Open/Closed** | ❌ Must be modified | ✅ Open for extension |
| **Testability** | ❌ Monolithic | ✅ Each handler individually testable |
| **Custom Nodes** | ❌ Not possible | ✅ Via ServiceLoader |
| **Validation** | ❌ Centralized in GraphCompiler | ✅ Per handler |
| **Maintainability** | ❌ Grows with every node type | ✅ Each handler is small |
| **Frontend coupling** | ❌ Node types hardcoded | ✅ Frontend can load types from the registry |

### Frontend integration

The frontend can load the available node types from the backend:

```typescript
// GET /node-types → ["agent", "decision", "start", "end", ..., "slack_notify"]
const { data } = await api.get('/node-types');
```

The PropertyPanel then renders the config fields dynamically based on the node type (via schema/JSON-Schema).

### Implementation steps

| Step | What | Effort |
|---|---|---|
| 1 | `NodeHandler` interface + `NodeHandlerContext` record | Low |
| 2 | `NodeHandlerRegistry` with ServiceLoader | Low |
| 3 | Extract built-in handlers (Agent, Decision, Start, End, ...) | Medium |
| 4 | `DefaultNodeDispatcher` → uses registry instead of switch | Low |
| 5 | `GraphCompiler` → uses registry for VALID_NODE_TYPES | Low |
| 6 | `WorkflowRunnerMain` → create registry, pass to dispatcher | Low |
| 7 | Frontend: `/node-types` endpoint + dynamic node list | Medium |
| 8 | Tests | Medium |

### Recommendation

The NodeHandler registry is the right approach. It:
- Removes the monolithic switch statement
- Enables custom nodes without code changes
- Is consistent with the existing `ToolRegistry` pattern in engine
- Makes every node type individually testable

---

## Dynamic Tools via Webhooks — without a core rebuild

### Short answer: Yes, with limitations

There are three levels of dynamism achievable without a rebuild:

### Level 1: Generic `webhook` node (no rebuild needed)

A **built-in node type** `webhook` (or `http_request`) that calls arbitrary URLs:

```json
{
  "id": "notify_slack",
  "type": "webhook",
  "data": {
    "title": "Slack notification",
    "url": "https://hooks.slack.com/services/xxx",
    "method": "POST",
    "headers": { "Content-Type": "application/json" },
    "body": "{\"text\": \"${node_1.output.summary}\"}",
    "timeout": 10
  }
}
```

**Advantage:** Immediately usable, no code changes. The handler is built into the core.
**Disadvantage:** HTTP calls only, no complex logic.

**Implementation:** A `WebhookNodeHandler` in the core that uses `java.net.http.HttpClient` (already present in engine via `HttpTransport`).

### Level 2: Dynamic registration at runtime (without rebuild)

The `NodeHandlerRegistry` already has `register(type, handler)`. New handlers can be added at runtime:

```java
// Runtime registration (e.g. at startup or via API)
registry.register(new SlackNotifyNodeHandler());
registry.register(new JiraCreateTicketNodeHandler());
```

**API endpoint (new):**
```
POST /node-types
{
  "type": "slack_notify",
  "handler": "com.example.SlackNotifyNodeHandler",
  "jar": "/path/to/plugin.jar"  // optional
}
```

**How it works:**
1. The JAR is placed in a `plugins/` folder
2. `URLClassLoader` loads the class
3. `registry.register()` adds the handler
4. The frontend loads available types via `GET /node-types`

**Advantage:** Arbitrary Java logic can be retrofitted.
**Disadvantage:** JAR deployment, not a pure webhook.

### Level 3: Webhook-based tool registration (purely configurative)

External systems can register new "tools" (not node types) via webhook:

```
POST /tools/register
{
  "name": "send_slack_message",
  "description": "Sends a Slack message",
  "webhookUrl": "https://my-service.com/slack",
  "inputSchema": { "channel": "string", "message": "string" },
  "outputSchema": { "ok": "boolean", "ts": "string" }
}
```

The core internally creates a `WebhookToolHandler` that:
1. Sends the input as JSON to the webhook URL
2. Returns the result as a `NodeResult`
3. Supports data piping (`${node.output.field}`)

**Advantage:** No code, no JARs — purely configurable via API.
**Disadvantage:** Only request/response, no complex logic.

### Comparison

| Level | What | Rebuild? | Complexity | Flexibility |
|---|---|---|---|---|
| **1. webhook node** | Built-in HTTP node | No | Low | Medium (HTTP only) |
| **2. JAR plugin** | ServiceLoader + URLClassLoader | No | Medium | High (arbitrary Java logic) |
| **3. Webhook tool** | API-registered HTTP tools | No | Low | Medium (request/response) |

### Recommended approach: Level 1 + 3 combined

1. **Built-in `webhook` node** (Level 1) for simple HTTP calls
2. **Dynamic tool registration** (Level 3) for reusable HTTP tools
3. **ServiceLoader** (Level 2) as a fallback for complex Java logic

### Frontend integration

```
PropertyPanel → Node type: [webhook ▼]
  ├── URL: [https://hooks.slack.com/...]
  ├── Method: [POST ▼]
  ├── Headers: [JSON editor]
  ├── Body Template: [textarea] (with ${...} data piping)
  └── Timeout: [10s]
```

The user can configure arbitrary webhooks without changing the core.

### What already exists

- `NodeHandlerRegistry.register()` — dynamic registration at runtime ✅
- `ServiceLoader` — automatic discovery of custom handlers ✅
- `HttpTransport` / `JdkHttpTransport` — HTTP calls in engine ✅
- `TemplateResolver` — data piping (`${node.output.field}`) ✅
- `/node-types` endpoint (planned) — frontend can load available types

### Conclusion

**Yes, arbitrary tools can be added later via API or webhook** without rebuilding the core. The core only needs to implement the `webhook` node and dynamic registration **once**. After that, arbitrary tools can be added via API or webhook.

---

## Native Deployment (GraalVM)

### Short answer

| Mechanism | JVM mode | Native (GraalVM) |
|---|---|---|
| **Level 1: webhook node** (built-in HTTP handler) | ✅ | ✅ |
| **Level 2: JAR plugins** (ServiceLoader + URLClassLoader) | ✅ | ❌ |
| **Level 3: Webhook tool registration** (API, configurative) | ✅ | ✅ (when only configured, no new classes) |

### Why Level 2 does not work in Native

GraalVM Native Image is an **Ahead-of-Time (AOT)** compilation:
- All classes must be known at **build time**
- There is **no bytecode interpreter** at runtime
- `URLClassLoader`, `Class.forName("com.example.X")` for unknown classes fail
- `ServiceLoader` only works for classes contained in the image

→ **Loading arbitrary JARs at runtime is fundamentally impossible in Native Image.**

### What works in Native

#### ✅ Level 1: webhook node
- Built into the core (`WebhookNodeHandler` is part of the image)
- Uses `java.net.http.HttpClient` (included in GraalVM)
- No new classes at runtime → works

#### ✅ Level 3: Webhook tool registration (configurative)
- When `POST /tools/register` only stores **configuration** (URL, schema, headers)
- and internally uses the **built-in** `WebhookNodeHandler` with those parameters
- → works in Native

#### ❌ Level 2: JAR plugins
- `URLClassLoader.loadClass()` → `ClassNotFoundException` in Native
- ServiceLoader only finds classes in the image
- → **not possible** in Native

### Recommendation for a Native-compatible design

```
┌─────────────────────────────────────────────────────┐
│  Native-compatible architecture                      │
│                                                      │
│  ┌─────────────────┐    ┌──────────────────────┐    │
│  │ Built-in         │    │ Dynamic              │    │
│  │ handlers         │    │ configuration        │    │
│  │ (in image)       │    │ (at runtime)         │    │
│  │                  │    │                      │    │
│  │ • webhook        │◄───│ • URL, Method,       │    │
│  │ • agent          │    │   Headers, Body      │    │
│  │ • decision       │    │ • Schema, Timeout    │    │
│  │ • email_send     │    │                      │    │
│  │ • email_fetch    │    │ → No new classes     │    │
│  │ • email_read     │    │ → Native-compatible  │    │
│  └─────────────────┘    └──────────────────────┘    │
│                                                      │
│  JAR plugins (Level 2): JVM mode only               │
│  → For Native: compile as built-in handlers          │
│    ahead of time (build time)                        │
└─────────────────────────────────────────────────────┘
```

### Concrete consequences

1. **For Native builds:** Use only Level 1 + 3. All node types must be in the image at build time.
2. **For JVM mode:** All three levels available, including dynamic JAR plugins.
3. **Hybrid approach:** If Native is needed, custom nodes can be embedded as **GraalVM Reachability Metadata** (build time), but not added at runtime.
4. **Quarkus Native Profile** (`-Pnative`) already exists in `quarkus/pom.xml` — showing that Native is an explicit goal.

---

## MCP Integration in Workflows

### Short answer: Yes, the MCP client registry already exists

There is **no** need to build a new registry. The infrastructure is present:

| Component | Location | Role |
|---|---|---|
| `McpServerManager` | `engine/.../mcp/` | **MCP client registry** — manages servers, discovers tools, provides `McpClient` per server |
| `McpRegistry` | `quarkus/.../http/` | Wrapper around `McpServerManager` + A2A integration |
| `McpRegistrar` | `engine/.../mcp/` | Registers MCP tools in `ToolRegistry` |
| `McpClient` | `engine/.../mcp/` | Client interface (`listTools`, `callTool`, `listResources`, ...) |
| `McpServerConfig` | `engine/.../mcp/` | Configuration (local stdio + remote HTTP/SSE) |

### How MCP can be used in workflows

#### Option A: Via agent nodes (already possible)

MCP tools are registered in `ToolRegistry`. Agent nodes using QocEngine have access to these tools:

```json
{
  "id": "github_issue",
  "type": "agent",
  "data": {
    "agentRef": "github-agent:1",
    "tools": ["github/create_issue", "github/list_issues"]
  }
}
```

The agent calls MCP tools via QocEngine's ToolRuntime — **no new node type needed**.

#### Option B: Dedicated `mcp_call` node (direct invocation)

For workflows that want to call MCP tools **without an LLM** (deterministic):

```json
{
  "id": "create_issue",
  "type": "mcp_call",
  "data": {
    "server": "github",
    "tool": "create_issue",
    "args": {
      "title": "${node_1.output.title}",
      "body": "${node_1.output.description}"
    }
  }
}
```

**Implementation:** An `McpCallNodeHandler` that calls `McpServerManager.client(server).callTool(tool, args)`.

```java
public class McpCallNodeHandler implements NodeHandler {
    private final McpServerManager mcpManager;

    @Override
    public String type() { return "mcp_call"; }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                            WorkflowContext ctx, String input, NodeHandlerContext context) {
        String server = node.data().mcpServer();
        String tool = node.data().mcpTool();
        Map<String, Object> args = resolveArgs(node.data().mcpArgs(), ctx);

        McpClient client = mcpManager.client(server);
        if (client == null) {
            return new NodeResult("MCP server not found: " + server, null);
        }
        Object result = client.callTool(tool, args);
        ctx.setNodeOutput(node.id(), result);
        return new NodeResult(result.toString(), result);
    }
}
```

#### Option C: MCP via HTTP webhook (Streamable HTTP)

MCP supports **Streamable HTTP** as a transport. An MCP server can therefore be reached over HTTP — but MCP is **not a simple webhook**:

| Aspect | Webhook (Level 1) | MCP (Streamable HTTP) |
|---|---|---|
| **Protocol** | HTTP POST, arbitrary JSON | JSON-RPC 2.0 over HTTP |
| **Discovery** | None (URL known) | `tools/list`, `resources/list` |
| **Auth** | Arbitrary (headers) | OAuth 2.0, API keys |
| **Streaming** | No | SSE for notifications |
| **Tool call** | HTTP POST with body | `tools/call` JSON-RPC |

→ An MCP server **cannot** simply be called as a webhook node. The JSON-RPC protocol layer is missing.

**Solution:** `McpCallNodeHandler` (Option B) uses the existing `McpClient`, which abstracts the protocol.

### Architecture: MCP in workflows

```
┌─────────────────────────────────────────────────────┐
│  Workflow Engine                                     │
│                                                      │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────┐  │
│  │ Agent Node   │  │ mcp_call Node│  │ webhook  │  │
│  │ (LLM + Tools)│  │ (direct,     │  │ Node     │  │
│  │              │  │  without LLM)│  │ (HTTP)   │  │
│  └──────┬───────┘  └──────┬───────┘  └────┬─────┘  │
│         │                  │               │        │
│         ▼                  ▼               ▼        │
│  ┌──────────────────────────────────────────────┐   │
│  │ ToolRegistry / McpServerManager (Registry)    │   │
│  │  ├── GitHub MCP Server (stdio)               │   │
│  │  ├── Slack MCP Server (HTTP/SSE)             │   │
│  │  ├── Filesystem MCP Server (stdio)           │   │
│  │  └── Custom MCP Server (Streamable HTTP)     │   │
│  └──────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────┘
```

### Native deployment

`McpServerManager` uses:
- `HttpTransport` (JdkHttpTransport) → native-compatible ✅
- `ProcessRunner` (JdkProcessRunner) → native-compatible ✅ (for stdio servers)
- `CredentialStore` (optional) → native-compatible ✅

→ MCP integration works in Native builds.

### Implementation steps

| Step | What | Effort |
|---|---|---|
| 1 | Implement `McpCallNodeHandler` | Low |
| 2 | Extend `NodeData`: `mcpServer`, `mcpTool`, `mcpArgs` | Low |
| 3 | `GraphCompiler` VALID_NODE_TYPES: `mcp_call` | Low |
| 4 | Pass `McpServerManager` to `NodeHandlerContext` | Low |
| 5 | Frontend: `McpCallNode.tsx` + PropertyPanel section | Medium |
| 6 | Tests | Medium |

### Recommendation

- **Agent nodes** (Option A) for LLM-driven MCP calls — already possible
- **`mcp_call` node** (Option B) for deterministic MCP calls without an LLM
- **No new registry** — `McpServerManager` already exists as the MCP client registry
- **MCP ≠ webhook** — MCP is a protocol, not a simple HTTP call; therefore a separate node type is needed
