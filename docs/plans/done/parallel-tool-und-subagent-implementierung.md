# Implementation plan: parallel tool execution and parallel subagent execution

> **Status:** Implemented (2026-11-23) — see § 11
> **Date:** 2026-11-22, implementation 2026-11-23
> **Project:** `qoc`
> **References:** `docs/guides/09-subagent-delegation-and-worker-pools.md`, `docs/architecture/engineering/resilience.md`,
> `docs/architecture/engineering/orchestration.md`, existing E2E plan
> `/home/torsten/.opencode/plan/e2e-subagent-parallel-tests.md`

---

## 1. Goal

This plan describes how to

1. **execute tool calls in parallel within a model step** and
2. **run multiple agents in parallel via the `subagent` tool**,

without breaking existing invariants.

Important: item 1 is already implemented in the engine core. The plan documents
the current state and focuses the implementation on the still-missing parallel
batch execution in the `subagent` tool and the thread safety it requires.

---

## 2. Starting point (verified in code)

### 2.1 Parallel tool execution

| Aspect | Location | Behaviour |
|---|---|---|
| Parallel executor | `engine/.../runtime/step/Step.java:35` | `MAX_PARALLEL_TOOLS = 8` |
| Fan-out | `Step.java:143–181` | `Semaphore(8)` + `VirtualThreadPerTaskExecutor` + `invokeAll` |
| Result ordering | `Step.java:168–181` | results sorted back by call index (`G-05`) |
| Special case `question` | `Step.java:128–131` | all calls run sequentially when a `question` is involved |
| Timeout exception | `ToolRuntime.java:98–99` | `subagent`/`task` are exempt from the step timeout |
| Tests | `ParallelToolExecutionTest.java` | parallelism, `question` sequencing, cap at 8 |

**Conclusion:** no reimplementation is needed for basic parallelism.
Optionally the cap can be made configurable (see WP 5).

### 2.2 Parallel agent execution

| Route | Location | Behaviour |
|---|---|---|
| Multiple `subagent` calls in one step | `Step.java` + `SubagentParallelTest.twoSubagentCallsRunConcurrently…` | **parallel**, bounded by the global semaphore |
| `subagent(tasks=[...])` | `SubagentTool.executeBatch` (`SubagentTool.java:136–162`) | **sequential and fail-fast** |
| Global subagent limit | `Engine.java:2329–2333` | `MAX_CONCURRENT_SUBAGENTS = 4` |
| Depth limit | `Engine.java:2492–2495` | max. 2 |
| Background tasks | `BackgroundTasks.java` | in-memory, virtual threads, thread-safe |
| Parent token accumulation | `Engine.runSubagent` | read-modify-write on `SessionStore` — **not atomic** |

**Contradiction:** `docs/guides/09-subagent-delegation-and-worker-pools.md` §9/§11 describes
`tasks[]` as **parallel** with partial results. The code and
`SubagentParallelTest.batchTasksRunSequentially…` currently say
**sequential, fail-fast**.

---

## 3. Target picture

### 3.1 Guiding decisions

| ID | Decision | Rationale |
|---|---|---|
| D1 | `tasks[]` stays **sequential by default** | backwards compatibility, deterministic fail-fast |
| D2 | parallel batch only via **opt-in** `parallel=true` | no silent semantic change; existing tests stay valid |
| D3 | parallel batch returns **partial results** | one failing task must not block the others |
| D4 | output stays **index-stable** | result order independent of completion order |
| D5 | fan-out bounded by the existing **global subagent semaphore (4)** | no overload; no new competing limit |
| D6 | token accumulation is **serialised** | prevents lost updates with parallel child runs |
| D7 | `background=true` and `tasks[]` remain separate initially | no implicit semantic change; background stays single-task |

### 3.2 New tool signature (planned)

```json
{
  "parallel": true,
  "tasks": [
    {"name": "source-1", "agent": "web-researcher", "prompt": "URL A"},
    {"name": "source-2", "agent": "web-researcher", "prompt": "URL B"}
  ]
}
```

- `parallel` is optional, default `false`.
- Without `tasks[]`, `parallel` has no effect (single-task behaviour).
- `background` and `tasks[]` remain mutually exclusive.

---

## 4. Work packages

### WP 1 – Make token accumulation thread-safe (prerequisite)

**Problem:** `Engine.runSubagent` reads the parent's `SessionInfo`, adds
tokens and calls `sessions.put(...)`. Two parallel subagents can overwrite
each other.

**Change:**
- Introduce a dedicated `ReentrantLock` (or a narrow lock structure per parent)
  in `Engine`.
- Helper `recordSubagentUsage(SessionId parent, int input, int output)`:
  - acquire lock
  - `sessions.info(parent)`
  - new `SessionInfo` with added tokens
  - `sessions.put(...)`
  - release lock
- No `synchronized` on `SessionId`, since `SessionId` is not a canonical
  instance per value.

**Alternative (cleaner but larger):** extend `SessionStore` with an atomic
`addTokens(SessionId, TokenCount)` operation. That requires changes in
`InMemorySessionStore`, `AbstractJdbcSessions` and possibly further
implementations. For the MVP the lock in `Engine` suffices.

**Acceptance:** two parallel subagent runs add their tokens correctly.

---

### WP 2 – extend `SubagentTool` with opt-in parallel batch

**File:** `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/SubagentTool.java`

**2.1 Schema**
- Add `parallel` as an optional `bool` in `definition(...)`.
- Leave existing fields unchanged.

**2.2 Execution**
- Split `executeBatch(...)` into two paths:
  - `executeBatchSequential(...)` – exactly current behaviour.
  - `executeBatchParallel(...)` – new path.
- Common helper `runTask(runner, permissionGate, tasksRegistry, task, context, index)`
  that executes a single task and returns a `TaskOutcome`:
  ```java
  record TaskOutcome(int index, String name, String agent,
                     ToolOutcome outcome, TokenCount usage) {}
  ```
- In the parallel path:
  - `ExecutorService` with virtual threads (static or per call).
  - `Semaphore` with `Math.min(tasks.size(), MAX_BATCH_PARALLEL)`.
  - `Future<TaskOutcome>` per task; `invokeAll` or manual `submit`.
  - write results into an array at index position.
  - on `InterruptedException`: cancel all futures, restore interrupt,
    mark remaining tasks as `cancelled`.
- The sequential path keeps the existing fail-fast behaviour.

**2.3 Result format (parallel)**
```
source-1: ok
source-2: failed: <error message>
```
- Metadata:
  - `tasks`: total count
  - `succeeded`: number succeeded
  - `failed`: number failed
  - `tokens`: sum of task tokens
- Return is `ToolOutcome.Ok` as long as the batch itself could execute.
  Individual task failures are in the text and metadata.
- Optional: `ToolOutcome.Failed` if **all** tasks fail (separate decision,
  see § 8).

**2.4 Permission**
- Each task still runs the permission check with `action=subagent`
  and `agent=<agent>`.
- In parallel mode a denied task only blocks itself; in sequential mode
  fail-fast remains.

**2.5 Cancellation**
- `Future.cancel(true)` for still-running tasks.
- `BackgroundTasks` entries are set to `CANCELLED` on abort.
- Document: a running `SubagentRunner` must respect interrupts;
  otherwise the thread stays active until its natural end.

---

### WP 3 – `Engine` wiring and concurrency

**File:** `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java`

- The global `subagentSemaphore` remains the hard upper bound (4).
- A parallel batch may **not** additionally start more than 4 subagents at
  once. Therefore:
  - set the batch semaphore to `min(tasks, MAX_CONCURRENT_SUBAGENTS)`, or
  - use the global semaphore directly (simpler, but less locally bounded).
- Recommendation: a local `Semaphore` with `MAX_BATCH_PARALLEL = 4` plus the
  global semaphore inside `runSubagent`. Double bounding is deliberate:
  - local: bounds thread creation in the batch,
  - global: protects all sessions and nested subagents.
- Optionally make `MAX_CONCURRENT_SUBAGENTS` configurable
  (`engine.subagent.max-concurrency`, default 4). Optional and deferrable
  to a later WP.

---

### WP 4 – Tests

**Unit tests (`engine/src/test/.../subagent/`)**

| Test | Purpose |
|---|---|
| `SubagentToolParallelBatchTest.twoTasksRunConcurrently` | `maxActive == 2` with `parallel=true` |
| `...preservesIndexOrder` | output stays `source-1`, `source-2` even with reversed completion |
| `...partialFailureDoesNotAbortOthers` | task 1 throws, task 2 still returns `ok` |
| `...permissionDeniedOnlyAffectsTask` | one denied task, others continue |
| `...sequentialRemainsDefault` | without `parallel` still `maxActive == 1` and fail-fast |
| `...cancelsRemainingOnInterrupt` | interrupt → remaining tasks `cancelled` |
| `SubagentParallelTest` | keep the existing sequential test; add a parallel test |

**Engine test**

| Test | Purpose |
|---|---|
| `EngineSubagentUsageTest.concurrentRunsAccumulateTokens` | two parallel `runSubagent` calls → parent tokens = sum |

**E2E tests**

- Extend the existing plan `/home/torsten/.opencode/plan/e2e-subagent-parallel-tests.md`:
  - variant B (batch) once with `parallel=false` (sequential, fail-fast)
  - variant B (batch) once with `parallel=true` (parallel, partial results)
- FakeLlm must pass `parallel` through in the tool input correctly.

**Regression**

- All existing engine tests must stay green.
- `SubagentParallelTest.batchTasksRunSequentially…` stays as the default test.

---

### WP 5 – Optional hardening of tool parallelism

These items are **not a prerequisite** for WP 1–4 but worthwhile:

1. **Configurable cap**
   - Move `MAX_PARALLEL_TOOLS` from `Step` into `QocEngine.EngineConfig` or
     `EngineConfig` (`engine.step.max-parallel-tools`, default 8,
     range 1–32).
   - `Step` receives the value via constructor or configuration object.
2. **Metrics/logging**
   - Number of parallel calls, wait time on the semaphore, queue length.
3. **Documentation**
   - Update `docs/architecture/engineering/core.md` X-3 with the actual default and the
     configuration path.

---

## 5. File change list (planned)

| File | Change |
|---|---|
| `engine/.../runtime/tool/subagent/SubagentTool.java` | `parallel` flag, batch split, parallel path, partial results |
| `quarkus/.../http/Engine.java` | token accumulation lock, optional batch limit, optional config |
| `engine/.../runtime/step/Step.java` | only if WP 5 (configurable cap) is implemented |
| `engine/src/test/.../subagent/SubagentToolParallelBatchTest.java` | new |
| `engine/src/test/.../subagent/SubagentParallelTest.java` | keep default test, add parallel test |
| `quarkus/src/test/.../EngineSubagentUsageTest.java` | new (token race) |
| `docs/guides/09-subagent-delegation-and-worker-pools.md` | align §9/§11 with actual behaviour |
| `docs/architecture/engineering/resilience.md` | update known gaps / status |
| `.ai/FACTS.md`, `.ai/ARCHITECTURE.md` | append chronologically after implementation |

---

## 6. Rollout / phases

| Phase | Content | Dependency |
|---|---|---|
| **Phase 0** | Baseline: `mvn test` green, capture existing tests | – |
| **Phase 1** | WP 1 (token lock) + test | independent, low risk |
| **Phase 2** | WP 2 + WP 3 (opt-in parallel batch) + unit tests | WP 1 |
| **Phase 3** | E2E tests, documentation alignment | WP 2 |
| **Phase 4** | Optional: WP 5 (configurable cap), metrics | WP 2 |

**Recommendation:** do not enable `parallel=true` by default. Decide after E2E
and load tests whether to change the default.

---

## 7. Risks and countermeasures

| Risk | Impact | Countermeasure |
|---|---|---|
| Lost update on parent tokens | wrong cost/usage | WP 1: lock around read-modify-write |
| Non-thread-safe `SessionStore` | corrupted session info | WP 1 + targeted concurrency test |
| Overload from too many subagents | provider rate limits, memory | global semaphore (4) + local batch limit |
| Non-deterministic error ordering | confusing tool output | index-stable aggregation, partial-result format |
| Interrupt ignored by runner | tasks keep running | document; runner must be cooperative; `Future.cancel(true)` |
| Semantic change for existing users | regression | opt-in `parallel=false` as default; keep existing tests |
| `background` + `tasks[]` | unclear semantics | still exclude, document clearly |

---

## 8. Decisions (implemented)

1. **Default of `parallel`:** `false`. Existing callers stay
   sequential and fail-fast.
2. **Return on complete batch failure:** all tasks failed →
   `ToolOutcome.Failed` (`batch_failed`); partial failures → `ToolOutcome.Ok` with
   `succeeded`/`failed` metadata.
3. **Batch limit:** local `Semaphore(4)` (`MAX_PARALLEL_BATCH`) plus the
   existing global subagent semaphore (4).
4. **Configurability:** `MAX_PARALLEL_TOOLS` and
   `MAX_CONCURRENT_SUBAGENTS` stay hard-coded for now (optional WP 5).
5. **DAG scheduler:** still not part of this plan.

---

## 9. Acceptance criteria

- [x] `mvn test` in `qoc/` is green.
- [x] Without `parallel`, `tasks[]` behaves exactly as before
  (sequential, fail-fast, stable order).
- [x] With `parallel=true`, independent tasks run demonstrably concurrently
  (`maxActive > 1`).
- [x] Output stays index-stable, independent of completion order.
- [x] One failing task does not abort the others in parallel mode.
- [x] The global subagent limit (4) is never exceeded.
- [x] Parent tokens are summed correctly on parallel runs.
- [x] Existing tests and the 80 % JaCoCo hurdle stay satisfied.
- [x] Documentation describes default and opt-in behaviour correctly.

---

## 11. Implementation evidence (2026-11-23)

- `SubagentTool`: `parallel` schema, `executeBatchParallel`,
  `MAX_PARALLEL_BATCH = 4`, partial results, index-stable output,
  `background=false` path unchanged.
- `Engine`: `accumulateSubagentUsage(...)` serialises the
  read-modify-write of parent tokens via a `ReentrantLock`.
- Tests:
  - `SubagentToolParallelBatchTest` (8 tests: parallelism, ordering,
    partial failure, all-fail, permission, default sequencing, validation,
    interrupt).
  - `EngineSubagentUsageTest` (2 tests: no lost updates, no-ops).
  - `ParallelSubagentE2ETest` extended with a `parallel=true` batch
    (2 tests).
- Verification:
  - `mvn test` (root): BUILD SUCCESS.
  - `mvn -pl engine verify`: 1332 tests, 0 failures, 9 skipped,
    JaCoCo ≥ 80 %.
  - Quarkus: 146 tests, 0 failures, 23 skipped.
- Optional WP 5 (configurable caps, metrics) remains open.

---

## 10. Not part of this plan

- DAG scheduler with `dependsOn`, `WAITING/READY/BLOCKED`, result interpolation.
- Durable background tasks across restarts.
- Remote worker pool / MCP routing (`SubagentRouter`, `WorkerRegistry`).
- Changes in `oc/` (external reference checkout).
- The implementation itself – this plan only describes the implementation.
