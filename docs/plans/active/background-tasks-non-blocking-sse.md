# Plan: Background Processes Without Blocking the User Flow (SSE)

> **Status:** Implemented (backend) (2026-11-23)
> **Date:** 2026-11-23  
> **Project:** `qoc`  
> **Reference:** `docs/plans/active/parallel-tool-und-subagent-implementierung.md`,
> `engine/.../runtime/tool/shell/ShellTool.java`,
> `engine/.../runtime/tool/shell/ProcessTool.java`,
> `engine/.../runtime/tool/subagent/BackgroundTasks.java`,
> `quarkus/.../http/HttpApi.java`,
> `quarkus/.../http/Engine.java`  
> **Goal:** A tool message "background process started" must not interrupt the
> user flow. The session/SSE connection stays open, and the process continues
> to be tracked via events and status endpoints.

---

## 1. Problem

For long-running commands, the UI/agent loop shows the message:

```text
Command moved to the background. Shell ID: sh_...
Use process(action=status|output|wait|kill, id=sh_...) to inspect it.
```

This message is correct, but can falsely appear like an abort when:

1. the agent afterwards implicitly waits for completion,
2. the SSE connection is closed by the end of the turn,
3. the UI does not know any status for the background process,
4. a `process(action=wait)` with a long timeout blocks the turn.

The goal is not "no background", but **background without blocking**.

---

## 2. Current State (Verified in Code)

### 2.1 Shell Background

| Aspect | Location | Behavior |
|---|---|---|
| Tool schema | `engine/.../tool/shell/ShellTool.java:55-59` | `background` as optional boolean |
| Start | `ShellTool.java:120-127` | `processes.start(spec)` + `registry.register(...)` |
| Response | `ShellTool.java:123-127` | immediate `ToolOutcome.Ok` with `shellId`, `status=running` |
| Process registry | `engine/.../tool/shell/ProcessRegistry.java` | in-memory, session-scoped, stable `sh_` ID |
| Status/wait/kill | `ProcessTool.java` | `status`, `output`, `wait`, `kill` |
| Wait cap | `ProcessTool.java:20-21` | default 30 s, max 300 s |

**Important:** `ShellTool(background=true)` already does not block. It returns
a result immediately.

### 2.2 Subagent Background

| Aspect | Location | Behavior |
|---|---|---|
| Registry | `BackgroundTasks.java` | in-memory, session-scoped, `task_` ID |
| Start | `SubagentTool.executeBackground` | immediate return with `taskId` |
| Status/wait | `TaskTool.java` | `list`, `status`, `wait`, `cancel` |
| Events | `Engine.java:2655-2697` | `SubagentStarted`, `SubagentFinished`, `SubagentCancelled` on the `EventBus` |

### 2.3 SSE

| Aspect | Location | Behavior |
|---|---|---|
| Endpoint | `HttpApi.java:31-53` | `@GET /api/event` as `SERVER_SENT_EVENTS` |
| Replay | `HttpApi.java:45-52` | subscribe to EventBus first, then replay history |
| Live feed | `EventBus.java` | in-process, `subscribeLive`/`publishLive` |
| Session stays open | `Multi.createFrom().emitter(...)` | stays open until client disconnect or termination |

### 2.4 Gaps

1. **No shell lifecycle events in the SSE feed.**  
   `ProcessRegistry` has an optional listener, but is created without a
   listener (`CoreToolContributor`, `Engine.buildWorkspaceRuntime`).

2. **SSE does not know about background shells.**  
   The UI sees only the initial tool result, not later
   `ShellEnded` events.

3. **Wait can block the turn.**  
   `process(action=wait)` and `task(action=wait)` allow up to 300 s. If
   the agent calls this automatically, the turn stays open.

4. **No explicit UI semantics for "running in the background".**  
   The tool result is a normal `Ok`, but is not shown as its own
   UI state ("Background Task").

5. **No separation between harness and QOC background.**  
   The OpenCode harness can automatically move foreground commands to the
   background. This is independent of `ShellTool(background=true)` and must
   be solved at the harness level.

---

## 3. Target State

### 3.1 Guiding Decisions

| ID | Decision | Rationale |
|---|---|---|
| B1 | `shell(background=true)` remains immediately successful | no blocking of the model turn |
| B2 | Every background process has a stable ID | status/kill/output without losing context |
| B3 | SSE stays open as long as the client is connected | user can continue working |
| B4 | Lifecycle events for shells are published live | UI and agent see start/end |
| B5 | `wait` is explicit and capped | no implicit waiting in the standard flow |
| B6 | A failed/cancelled background process does not terminate the session | errors remain visible, session remains usable |
| B7 | Harness auto-background is not a QOC feature | clear separation and documentation |

### 3.2 Intended Behavior

```text
User prompt
  -> Agent calls shell(background=true)
  -> ToolResult: "Command moved to the background. Shell ID: sh_..."
  -> SSE: ShellStarted { id, command, state: running }
  -> Agent continues or responds
  -> Process ends
  -> SSE: ShellEnded { id, exit, output }
  -> Optional: process(action=status|output) returns details
```

The session stays open during this time. The client decides whether to close
the SSE connection.

---

## 4. Architecture

### 4.1 Process Lifecycle Events

`ProcessRegistry` gets a lifecycle listener:

```java
public interface Listener {
    void onStarted(Snapshot snapshot);
    void onFinished(Snapshot snapshot);
}
```

or a single `Consumer<Snapshot>` that is called on `register(...)` and on a
terminal state.

**Quarkus wiring:**

```java
ProcessRegistry registry = new ProcessRegistry(snapshot -> {
    String type = snapshot.running() ? "ShellStarted" : "ShellEnded";
    String json = ...; // ContractCodec-compatible
    eventBus.publishLive(snapshot.session().value(), json);
});
```

**Engine wiring (core):** `CoreToolContributor` currently creates
`new ProcessRegistry()`. An optional publisher from
`ToolContributorContext` can be used there. For the first step, the
Quarkus wiring is sufficient because SSE is a Quarkus feature.

### 4.2 SSE Event Schema

New live events (not necessarily durable):

```json
{
  "_type": "ShellStarted",
  "id": "sh_...",
  "command": "mvn test",
  "state": "running"
}
```

```json
{
  "_type": "ShellEnded",
  "id": "sh_...",
  "command": "mvn test",
  "state": "completed",
  "exit": 0,
  "output": "..."
}
```

Optionally durable via `SessionEvent.ShellStarted`/`ShellEnded` (already
exist in `SessionEvent.java:73-75`), so replay after reconnect works.

### 4.3 Status Endpoints

Already available:

- `GET /api/session/{id}/processes`
- `POST /api/session/{id}/processes/{processId}/kill`
- `GET /api/session/{id}/tasks`
- `POST /api/session/{id}/tasks/{taskId}/cancel`

Useful additions:

- `GET /api/session/{id}/processes/{processId}` (single status)
- `GET /api/session/{id}/tasks/{taskId}` (single status)
- `GET /api/session/{id}/background` (combined list)

### 4.4 Agent Loop

After a `background=true` result, the agent loop **must not automatically**
call `process(action=wait)`. This is a prompt/tool policy question:

- Tool description: "Returns immediately; use status/output to poll."
- No automatic wait in engine code.
- `wait` remains an explicit model tool.

Additionally: cap `process.wait`/`task.wait` max timeout at a configurable
value, e.g. `engine.background.wait-max-seconds` (default 120 s).

---

## 5. Work Packages

### WP1 — Contract and Docs

- Sharpen tool descriptions for `shell(background=true)`, `process`, `task`.
- Document: "Background starts immediately; session stays open."
- Explain harness auto-background vs. QOC background.

**Acceptance:** Docs describe the behavior and limits.

### WP2 — ProcessRegistry Lifecycle

- Call listener in `ProcessRegistry` on `register(...)` and terminal state.
- A listener must not let errors abort the process/engine start.
- Tests: start and end events exactly once.

**Acceptance:** Unit tests for `started`, `completed`, `failed`, `killed`.

### WP3 — Quarkus Wiring and SSE

- Create `ProcessRegistry` in `Engine.buildWorkspaceRuntime` with an `EventBus` listener.
- Publish `ShellStarted`/`ShellEnded` as live JSON.
- Optional: append durable events via journal.

**Acceptance:** SSE client receives start and end event for `shell(background=true)`.

### WP4 — Wait Limits

- Make `process.wait`/`task.wait` max timeout configurable.
- Default 30 s, max 120 s (or configured).
- No implicit wait in the agent loop.

**Acceptance:** Wait never blocks longer than the cap; tests for default/max.

### WP5 — UI

- Background process as its own UI state (card/badge).
- Handle SSE events `ShellStarted`/`ShellEnded`.
- Session view stays open; "Running" indicator.
- Error/exit code visible, but session remains usable.

**Acceptance:** E2E: start → event visible → end → event visible.

### WP6 — Tests

- Unit: `ProcessRegistry` listener, event serialization.
- Integration: `ShellTool(background=true)` + `ProcessTool(status/output)`.
- SSE: `HttpApi.events` returns `ShellStarted`/`ShellEnded`.
- E2E: session stays open after background start; new prompt works.
- Negative: process failure does not terminate the session.

**Acceptance:** All tests green, including native smoke.

---

## 6. Test Matrix

| Scenario | Expectation |
|---|---|
| `shell(background=true)` | immediate `Ok`, `shellId`, `background=true` |
| SSE after start | `ShellStarted` |
| Process ends | `ShellEnded` with exit/output |
| Process fails | `ShellEnded` with error; session stays open |
| `process(status)` | current state, no blocking |
| `process(wait)` | max cap, then "still running" |
| `process(kill)` | `ShellEnded`/`killed`; session stays open |
| Client disconnect/reconnect | replay of durable events (if implemented) |
| Subagent background | `SubagentStarted`/`Finished` as today |

---

## 7. Acceptance Criteria

- [ ] `shell(background=true)` does not block the turn.
- [ ] SSE stays open; client can continue sending prompts.
- [ ] `ShellStarted`/`ShellEnded` are published live.
- [ ] `process.wait`/`task.wait` are capped and explicit.
- [ ] A background error does not terminate the session.
- [ ] UI shows running background processes.
- [ ] Tests and native smoke are green.
- [ ] Harness auto-background is documented and separated.

---

## 8. Non-Goals

- No replacement for OpenCode harness backgrounding.
- No persistence of background processes across engine restarts.
- No generic job system for all tools (shell/subagent only).
- No change to existing subagent semantics.

---

## 9. Risks and Mitigations

| Risk | Mitigation |
|---|---|
| SSE listener leak | Test `onTermination`/unsubscribe |
| Event duplicates | Listener exactly once per state change |
| UI receives events after session deletion | Check session ID, discard events |
| Wait still blocks | Max cap + prompt policy |
| Native image reflection for new event types | Extend `NativeReflectionConfig` |
| Existing clients break | New `_type` events are additive, no breaking changes |

---

## 10. Rollout

1. Implement WP1 + WP2 + WP3 (backend events).
2. Follow up with WP4 (wait caps) and WP5 (UI).
3. WP6 tests + native smoke.
4. Introduce feature flag `engine.background.events.enabled` (default `true`)
   if clients should initially remain stable.
5. Update docs and release notes.

---

## 11. Open Questions

1. Should `ShellStarted`/`ShellEnded` be stored durably in the journal (replay) or
   live only?
2. Should the combined background API live under `/api/session/{id}/background`
   or remain separate?
3. Which default cap for `wait` makes sense: 30 s, 60 s, or 120 s?
4. Should the agent automatically continue working while background tasks are
   running, or only on request?
