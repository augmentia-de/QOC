# Plan: HITL (Human-in-the-Loop)

> **Status:** In Progress — 2026-12-02
> **Scope:** Workflow-HITL, Pause/Resume, In-App-Postfach, HTTP-API
> **Nicht enthalten:** E-Mail-/Discord-/Slack-Kanäle, separate `human_task`-Tabelle, Deadlines
> **Verwandt:** [`async-approval.md`](async-approval.md), [`qoc-app-plugin-platform.md`](qoc-app-plugin-platform.md)

---

## 1. Ziel

Ein Workflow soll an einem `hitl`-Node durabel pausieren und erst nach einer
menschlichen Entscheidung weiterlaufen. Die Entscheidung muss:

- den laufenden Workflow nicht blockieren,
- über HTTP/UI und später über externe Kanäle möglich sein,
- idempotent und nachvollziehbar sein,
- den Graphen korrekt routen (`approve`, `continue`, `rework`, `reject`),
- einen Prozess-Restart überleben.

---

## 2. Aktueller Stand

| Bereich | Status | Anmerkung |
|---|---|---|
| HITL-Pause im Workflow | ✅ umgesetzt | `NodeResult.PAUSED`, `StepResult.Paused` |
| Resume re-entert HITL-Node | ✅ umgesetzt | `pausedNodeId`, `currentNodeId` bleibt beim Vorgänger |
| Entscheidungen | ✅ umgesetzt | `approve`, `continue`, `rework`, `reject`/`stop` |
| Non-retryable Reject | ✅ umgesetzt | `FailureKind.InvalidRequest` |
| HITL-HTTP-API | ✅ umgesetzt | `GET/POST /api/hitl/tasks...` |
| React-HITL-Postfach | ✅ umgesetzt | Workflow-Tasks + Tool-Permissions-Tab |
| Idea-Loop-Anbindung | ✅ umgesetzt | `human-gate.json` + `decision: "continue"` |
| Tool-Permissions | ✅ unverändert | eigener Pfad über `pending_approval` |
| E-Mail-Benachrichtigung | ⏳ offen | bestehende `EmailNotificationChannel` noch nicht angebunden |
| Discord/Webhook/Slack | ⏳ offen | Kanal-Registry noch nicht implementiert |
| Durable `human_task`-Tabelle | ⏳ offen | Task wird aktuell aus dem Run-Journal abgeleitet |
| Deadline/Assignee-Enforcement | ⏳ offen | `assignee` ist aktuell nur Metadatum |
| Multi-Channel „erste Entscheidung gewinnt“ | ⏳ offen | noch kein Fan-out |

---

## 3. Umgesetzte Semantik

### 3.1 Journal und Resume

- `WorkflowNodeCompleted("PAUSED")` ist **kein** abgeschlossener Graph-Schritt.
- `WorkflowRunJournal` führt `pausedNodeId` separat und lässt `currentNodeId`
  beim Vorgänger.
- `WorkflowRunResumed` setzt den Status auf `RUNNING`; ein Crash während des
  Resume wird dadurch von `WorkflowRecovery` als unterbrochener Run erkannt.
- `WorkflowRecovery` resumiert nur noch `RUNNING`-Runs. Pausierte HITL-Gates
  warten auf einen Menschen und werden nicht automatisch fortgesetzt.

Dateien:

- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunJournal.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunSnapshot.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowRecovery.java`

### 3.2 Entscheidungen

`DefaultNodeDispatcher.handleHitl()` verarbeitet:

| Decision | Ergebnis | Routing |
|---|---|---|
| `approve` / `approved` | `APPROVED` | über ausgehende Edges |
| `continue` / `next` / `resume` / `ack` | `CONTINUED` | über ausgehende Edges |
| `rework` | `REWORK` | über `status == 'REWORK'`; `rework_count` wird erhöht |
| `reject` / `rejected` / `deny` / `denied` / `stop` | `REJECTED` | Run endet mit `HITL_REJECTED` |

Zusätzlich:

- `reworkTarget` wird aus `NodeData.extraFields()` gelesen.
- `maxIterations` begrenzt Reworks; bei Überschreitung wird zwangs-approved.
- Decisions werden nach der Verarbeitung aus dem Context gelöscht.
- Ein Pause-/Resume-Zyklus zählt circuit-breaker-technisch als **eine** Visite.

Dateien:

- `workflow-runner/.../DefaultNodeDispatcher.java`
- `workflow-runner/.../WorkflowStepProviderImpl.java`
- `workflow-runner/.../WorkflowContext.java`

### 3.3 HTTP-API

```http
GET  /api/hitl/tasks?limit=100&assignee=human
GET  /api/hitl/tasks/{runId}
POST /api/hitl/tasks/{runId}/decision
```

Decision-Body:

```json
{
  "decision": "approve",
  "feedback": "Sieht gut aus."
}
```

Antwort enthält u. a. `runId`, `paused`, `finish`, `failed`, `error`.

**Wichtig:** Die Task-ID ist aktuell die Run-ID. Ein Run kann nacheinander
mehrere HITL-Nodes durchlaufen; es gibt noch keine stabile Per-Node-Task-ID.

Datei:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`

### 3.4 UI

- `reactflow/src/pages/HITL.tsx`
  - Workflow-Tasks aus `GET /api/hitl/tasks`
  - Detailansicht mit Titel, Workflow, Node, Assignee, Run-ID, Feedback
  - Buttons: Approve, Continue, Rework, Reject
  - Tool-Permissions bleiben als zweiter Tab erhalten
- `reactflow/src/pages/Runs.tsx`
  - PAUSED-Runs leiten ins HITL-Postfach statt blind zu resumen

### 3.5 Idea-Loop

- `idea-loop-app/ui/app.js` schreibt weiterhin `human-gate.json`.
- Zusätzlich wird `POST /api/hitl/tasks/{runId}/decision` mit
  `{"decision":"continue","feedback":"<instruction>"}` gesendet.
- `human_gate_reader` liest die Datei und routet NEXT/APPROVE/STOP.

Damit ist die Idea-Loop wieder kompatibel mit der korrigierten
HITL-Resume-Semantik.

---

## 4. Tests

| Test | Umfang |
|---|---|
| `WorkflowApiTest` | 8 Tests: approve, no-decision, continue, reject, rework, terminate |
| `WorkflowStepProviderImplTest` | 11 Tests, inkl. Pause/Re-Entry und Circuit-Breaker-Rollback |
| `WorkflowRunJournalTest` | 7 Tests, inkl. `pausedNodeId` |
| React | `npm run typecheck`, `npm test` (9 Tests), `npm run build:qoc` |

Verifikation:

```bash
mvn test
```

Vollständiger Maven-Reactor: **grün** (2026-12-02).

---

## 5. Offene Punkte / nächste Schritte

### P1 — Durable HumanTask

- Neue Tabelle `human_task` (oder Erweiterung von `pending_approval` mit
  `kind`, `run_id`, `node_id`, `title`, `assignee`, `metadata`).
- Stabile `taskId` pro Pause, nicht pro Run.
- State Machine: `PENDING -> APPROVED | REWORK | REJECTED | EXPIRED | CANCELLED`.
- Idempotentes `decide`: erster Gewinner, spätere Antworten → `409`.
- Deadline und `onTimeout`-Policy.

### P2 — Kanäle

- `HumanTaskChannel`-Port mit Implementierungen:
  - UI (Inbox/SSE)
  - E-Mail (bestehende SMTP-Konfiguration)
  - generischer Webhook
  - Discord-Webhook (MVP: Nachricht + Link)
  - später Discord-Bot/Buttons, Slack, Telegram
- Konfiguration pro Node/Workflow/App:
  ```json
  "channels": ["ui", "email", "discord"]
  ```
- Fan-out parallel; ein Task, viele Zustellungen; erste Entscheidung gewinnt.

### P3 — Sicherheit und Betrieb

- Single-use-Token, gehasht, mit TTL.
- Kein GET, das direkt approved (E-Mail-Scanner).
- Audit: `decidedBy`, `decidedChannel`, Zeit.
- Multi-Instance: DB + Claim, Resume genau einmal.
- Metriken: offene Tasks, Alter, Expired, Zustellfehler.

---

## 6. Risiken / Hinweise

- Der HITL-Task ist aktuell nur aus dem Journal rekonstruierbar. Wird die
  Workflow-Definition gelöscht, bleiben Run und Task sichtbar, aber Titel/
  Assignee können auf die Node-ID zurückfallen.
- `requiresHumanApproval`, `assignee` und Approval-Message werden noch nicht
  erzwungen; sie sind Metadaten.
- Tool-Permissions (`pending_approval`) und Workflow-HITL sind getrennte
  Pfade. Eine spätere `human_task`-Tabelle kann beide zusammenführen, muss
  aber die Permission-Semantik erhalten.
- `WorkflowNodeCompleted("PAUSED")` ist historisch ein Completion-Event. Die
  Sonderbehandlung im Journal ist bewusst und muss bei künftigen Event-
  Erweiterungen erhalten bleiben.

---

## 7. Nächster konkreter Schritt

1. `human_task`-Tabelle + `HumanTaskService` einführen.
2. `WorkflowResource`/`WorkflowExecutor` auf `taskId` statt `runId` umstellen.
3. E-Mail-Kanal anbinden (bestehende `EmailNotificationChannel` erweitern).
4. Danach Discord-Webhook als generischen Webhook-Kanal.
