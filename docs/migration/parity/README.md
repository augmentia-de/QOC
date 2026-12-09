# Parity corpus

Five scenarios are recorded as durable event streams plus the observable
result. They are the regression net for every migration phase.

| # | Scenario | Recorded as | Used from |
|---|---|---|---|
| 1 | Session: prompt → tool call → tool result → answer | journal event stream | Phase 1 |
| 2 | HITL interruption → resume | journal event stream | Phase 5 |
| 3 | Workflow run (simple, 3 nodes) | `WorkflowRun*` event stream | Phase 6 |
| 4 | Team answer | team answer + participant order | Phase 7 |
| 5 | Crash in the middle of a step | journal + recovery counter | Phase 2 |

## Format

Each scenario lives in its own file:

```json
{
  "scenario": "session-tool-call",
  "recordedAt": "2026-12-09T00:00:00Z",
  "source": "qoc",
  "normalization": {
    "drop": ["timestamps", "generatedIds", "mapOrder"],
    "version": 1
  },
  "events": [
    {"seq": 1, "type": "QOC.EXECUTION_STARTED", "payload": {"schema": 1, "data": {}}}
  ],
  "result": {}
}
```

Comparison rules (from the guide §15.3):

- timestamps, generated ids and map ordering are normalized before the diff;
  the normalization is versioned in this file,
- event stream: type, order, business payload; no DB-internal ids,
- HTTP: status code, content type, business JSON,
- every deviation needs an entry in `deviations.md` with reason and approval.

## Status

- [x] Skeleton and format
- [x] Scenario 1 recorded (`session-tool-call.json`)
- [x] Scenario 2 recorded (`hitl-interrupt-resume.json`)
- [x] Scenario 3 recorded (`workflow-run.json`)
- [ ] Scenario 4 recorded (`team-answer.json` pending, blocked on SessionGateway)
- [x] Scenario 5 recorded (`crash-mid-step.json`)
