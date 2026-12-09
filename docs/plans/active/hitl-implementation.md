# Plan: HITL (Human-in-the-Loop)

> **Status:** In Progress — 2026-12-02
> **Scope:** Workflow HITL, pause/resume, in-app inbox, HTTP API
> **Not included:** Email/Discord/Slack channels, separate `human_task` table, deadlines
> **Related:** [`async-approval.md`](async-approval.md), [`qoc-app-plugin-platform.md`](../next/qoc-app-plugin-platform.md)

---

## 1. Goal

A workflow should pause durably at a `hitl` node and continue only after a
human decision. The decision must:

- not block the running workflow,
- be possible via HTTP/UI and later via external channels,
- be idempotent and traceable,
- route the graph correctly (`approve`, `continue`, `rework`, `reject`),
- survive a process restart.

---

## 2. Current State

| Area | Status | Note |
|---|---|---|
| HITL pause in workflow | ✅ implemented | `NodeResult.PAUSED`, `StepResult.Paused` |
| Resume re-enters HITL node | ✅ implemented | `pausedNodeId`, `currentNodeId` stays at the predecessor |
| Decisions | ✅ implemented | `approve`, `continue`, `rework`, `reject`/`stop` |
| Non-retryable reject | ✅ implemented | `FailureKind.InvalidRequest` |
| HITL HTTP API | ✅ implemented | `GET/POST /api/hitl/tasks...` |
| React HITL inbox | ✅ implemented | workflow tasks + tool permissions tab |
| Idea loop integration | ✅ implemented | `human-gate.json` + `decision: "continue"` |
| Tool permissions | ✅ unchanged | separate path via `pending_approval` |
| Email notification | ⏳ open | existing `EmailNotificationChannel` not yet connected |
| Discord/webhook/Slack | ⏳ open | channel registry not yet implemented |
| Durable `human_task` table | ⏳ open | task is currently derived from the run journal |
| Deadline/assignee enforcement | ⏳ open | `assignee` is currently only metadata |
| Multi-channel "first decision wins" | ⏳ open | no fan-out yet |

---

## 3. Implemented Semantics

### 3.1 Journal and Resume

- `WorkflowNodeCompleted("PAUSED")` is **not** a completed graph step.
- `WorkflowRunJournal` tracks `pausedNodeId` separately and leaves `currentNodeId`
  at the predecessor.
- `WorkflowRunResumed` sets the status to `RUNNING`; a crash during
  resume is therefore detected by `WorkflowRecovery` as an interrupted run.
- `WorkflowRecovery` now resumes only `RUNNING` runs. Paused HITL gates
  wait for a human and are not continued automatically.

Files:

- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunJournal.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunSnapshot.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowRecovery.java`

### 3.2 Decisions

`DefaultNodeDispatcher.handleHitl()` handles:

| Decision | Result | Routing |
|---|---|---|
| `approve` / `approved` | `APPROVED` | via outgoing edges |
| `continue` / `next` / `resume` / `ack` | `CONTINUED` | via outgoing edges |
| `rework` | `REWORK` | via `status == 'REWORK'`; `rework_count` is incremented |
| `reject` / `rejected` / `deny` / `denied` / `stop` | `REJECTED` | run ends with `HITL_REJECTED` |

Additionally:

- `reworkTarget` is read from `NodeData.extraFields()`.
- `maxIterations` limits reworks; when exceeded, the result is force-approved.
- Decisions are removed from the context after processing.
- A pause/resume cycle counts as **one** visit for circuit-breaker purposes.

Files:

- `workflow-runner/.../DefaultNodeDispatcher.java`
- `workflow-runner/.../WorkflowStepProviderImpl.java`
- `workflow-runner/.../WorkflowContext.java`

### 3.3 HTTP API

```http
GET  /api/hitl/tasks?limit=100&assignee=human
GET  /api/hitl/tasks/{runId}
POST /api/hitl/tasks/{runId}/decision
```

Decision body:

```json
{
  "decision": "approve",
  "feedback": "Looks good."
}
```

The response includes, among other things, `runId`, `paused`, `finish`, `failed`, `error`.

**Important:** The task ID is currently the run ID. A run can pass through
multiple HITL nodes in sequence; there is no stable per-node task ID yet.

File:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`

### 3.4 UI

- `apps/reactflow/src/pages/HITL.tsx`
  - workflow tasks from `GET /api/hitl/tasks`
  - detail view with title, workflow, node, assignee, run ID, feedback
  - buttons: Approve, Continue, Rework, Reject
  - tool permissions remain as a second tab
- `apps/reactflow/src/pages/Runs.tsx`
  - PAUSED runs redirect to the HITL inbox instead of blindly resuming

### 3.5 Idea Loop

- `idea-loop-app/ui/app.js` still writes `human-gate.json`.
- Additionally, `POST /api/hitl/tasks/{runId}/decision` is sent with
  `{"decision":"continue","feedback":"<instruction>"}`.
- `human_gate_reader` reads the file and routes NEXT/APPROVE/STOP.

This makes the idea loop compatible with the corrected
HITL resume semantics again.

---

## 4. Tests

| Test | Scope |
|---|---|
| `WorkflowApiTest` | 8 tests: approve, no-decision, continue, reject, rework, terminate |
| `WorkflowStepProviderImplTest` | 11 tests, incl. pause/re-entry and circuit-breaker rollback |
| `WorkflowRunJournalTest` | 7 tests, incl. `pausedNodeId` |
| React | `npm run typecheck`, `npm test` (9 tests), `npm run build:qoc` |

Verification:

```bash
mvn test
```

Full Maven reactor: **green** (2026-12-02).

---

## 5. Open Points / Next Steps

### P1 — Durable HumanTask

- New table `human_task` (or extension of `pending_approval` with
  `kind`, `run_id`, `node_id`, `title`, `assignee`, `metadata`).
- Stable `taskId` per pause, not per run.
- State machine: `PENDING -> APPROVED | REWORK | REJECTED | EXPIRED | CANCELLED`.
- Idempotent `decide`: first winner, later responses → `409`.
- Deadline and `onTimeout` policy.

### P2 — Channels

- `HumanTaskChannel` port with implementations:
  - UI (inbox/SSE)
  - email (existing SMTP configuration)
  - generic webhook
  - Discord webhook (MVP: message + link)
  - later Discord bot/buttons, Slack, Telegram
- Configuration per node/workflow/app:
  ```json
  "channels": ["ui", "email", "discord"]
  ```
- Fan-out in parallel; one task, many deliveries; first decision wins.

### P3 — Security and Operations

- Single-use token, hashed, with TTL.
- No GET that approves directly (email scanners).
- Audit: `decidedBy`, `decidedChannel`, time.
- Multi-instance: DB + claim, resume exactly once.
- Metrics: open tasks, age, expired, delivery failures.

---

## 6. Risks / Notes

- The HITL task is currently only reconstructable from the journal. If the
  workflow definition is deleted, run and task remain visible, but title/
  assignee can fall back to the node ID.
- `requiresHumanApproval`, `assignee`, and approval message are not yet
  enforced; they are metadata.
- Tool permissions (`pending_approval`) and workflow HITL are separate
  paths. A later `human_task` table can merge both, but must
  preserve permission semantics.
- `WorkflowNodeCompleted("PAUSED")` is historically a completion event. The
  special handling in the journal is intentional and must be preserved in
  future event extensions.

---

## 7. Next Concrete Step

1. Introduce `human_task` table + `HumanTaskService`.
2. Switch `WorkflowResource`/`WorkflowExecutor` from `runId` to `taskId`.
3. Connect email channel (extend existing `EmailNotificationChannel`).
4. Then Discord webhook as a generic webhook channel.
