# QOC event types in the Spring Session log

> **Status:** 2026-12-09 · Phase 1
> **Adapter:** `qoc-persistence-jdbc` → `QocEventTypes`, `QocEventCodec`

## Rule

Every QOC domain event is written as a Spring AI Session event with type

```
QOC.<SNAKE_CASE of the SessionEvent record simple name>
```

`QOC.` + the name is at most 64 characters (`EventType.MAX_NAME_LENGTH`).
**Once written, a name never changes.** The QOC simple name is stored in the
payload envelope, so decoding never depends on reversing the snake case.

Spring `MESSAGE` events stay `MESSAGE` (conversation, compaction); everything
else is `QOC.*`.

## Envelope

```json
{
  "schema": 1,
  "type": "ExecutionStarted",
  "version": 1,
  "sessionId": "…",
  "data": "{\"sessionId\":\"…\"}"
}
```

| Key | Meaning |
|---|---|
| `schema` | envelope version, currently `1` |
| `type` | QOC `SessionEvent` simple name (decode key) |
| `version` | event payload version from `EventDraft.version()` |
| `sessionId` | aggregate id (= Spring session id) |
| `data` | exact JSON text produced by the QOC `EventCodec` |

`data` is embedded as JSON text instead of a nested object so the payload
round-trips losslessly (notably `BigDecimal` numbers and `Option` values)
without requiring a shared Jackson mapper object model in the engine.

The QOC sequence (`Seq`) is the 1-based position among the `QOC.*` events of a
session. Spring `MESSAGE`/`COMPACTION` events do not consume a QOC sequence.

## Mapping table

| QOC event | Spring event type |
|---|---|
| `SessionCreated` | `QOC.SESSION_CREATED` |
| `SessionRenamed` | `QOC.SESSION_RENAMED` |
| `SessionArchived` | `QOC.SESSION_ARCHIVED` |
| `SessionUnarchived` | `QOC.SESSION_UNARCHIVED` |
| `SessionMetadataUpdated` | `QOC.SESSION_METADATA_UPDATED` |
| `SessionPermissions` | `QOC.SESSION_PERMISSIONS` |
| `PermissionDecided` | `QOC.PERMISSION_DECIDED` |
| `QuestionAnswered` | `QOC.QUESTION_ANSWERED` |
| `SessionAgentSelected` | `QOC.SESSION_AGENT_SELECTED` |
| `SessionModelSelected` | `QOC.SESSION_MODEL_SELECTED` |
| `SessionViewed` | `QOC.SESSION_VIEWED` |
| `SessionMoved` | `QOC.SESSION_MOVED` |
| `SessionForked` | `QOC.SESSION_FORKED` |
| `SessionDeleted` | `QOC.SESSION_DELETED` |
| `InboxEnqueued` | `QOC.INBOX_ENQUEUED` |
| `InboxDelivered` | `QOC.INBOX_DELIVERED` |
| `InboxCancelled` | `QOC.INBOX_CANCELLED` |
| `InboxDeliveryChanged` | `QOC.INBOX_DELIVERY_CHANGED` |
| `PromptRelationClassified` | `QOC.PROMPT_RELATION_CLASSIFIED` |
| `InstructionsUpdated` | `QOC.INSTRUCTIONS_UPDATED` |
| `SyntheticRaised` | `QOC.SYNTHETIC_RAISED` |
| `SkillActivated` | `QOC.SKILL_ACTIVATED` |
| `ShellStarted` | `QOC.SHELL_STARTED` |
| `ShellEnded` | `QOC.SHELL_ENDED` |
| `StepStarted` | `QOC.STEP_STARTED` |
| `StepStreamed` | `QOC.STEP_STREAMED` |
| `StepEnded` | `QOC.STEP_ENDED` |
| `StepFailed` | `QOC.STEP_FAILED` |
| `TextStarted` | `QOC.TEXT_STARTED` |
| `TextEnded` | `QOC.TEXT_ENDED` |
| `ReasoningStarted` | `QOC.REASONING_STARTED` |
| `ReasoningEnded` | `QOC.REASONING_ENDED` |
| `ToolInputStarted` | `QOC.TOOL_INPUT_STARTED` |
| `ToolInputEnded` | `QOC.TOOL_INPUT_ENDED` |
| `ToolCalled` | `QOC.TOOL_CALLED` |
| `ToolSucceeded` | `QOC.TOOL_SUCCEEDED` |
| `ToolFailed` | `QOC.TOOL_FAILED` |
| `ExecutionStarted` | `QOC.EXECUTION_STARTED` |
| `ExecutionSucceeded` | `QOC.EXECUTION_SUCCEEDED` |
| `ExecutionFailed` | `QOC.EXECUTION_FAILED` |
| `ExecutionInterrupted` | `QOC.EXECUTION_INTERRUPTED` |
| `ChildSessionOrphaned` | `QOC.CHILD_SESSION_ORPHANED` |
| `CompactionStarted` | `QOC.COMPACTION_STARTED` |
| `CompactionEnded` | `QOC.COMPACTION_ENDED` |
| `CompactionFailed` | `QOC.COMPACTION_FAILED` |
| `RevertStaged` | `QOC.REVERT_STAGED` |
| `RevertCleared` | `QOC.REVERT_CLEARED` |
| `RevertCommitted` | `QOC.REVERT_COMMITTED` |
| `RetryScheduled` | `QOC.RETRY_SCHEDULED` |
| `UsageRecorded` | `QOC.USAGE_RECORDED` |
| `WorkflowRunStarted` | `QOC.WORKFLOW_RUN_STARTED` |
| `WorkflowNodeStarted` | `QOC.WORKFLOW_NODE_STARTED` |
| `WorkflowNodeCompleted` | `QOC.WORKFLOW_NODE_COMPLETED` |
| `WorkflowNodeFailed` | `QOC.WORKFLOW_NODE_FAILED` |
| `WorkflowRunResumed` | `QOC.WORKFLOW_RUN_RESUMED` |
| `WorkflowRunFinished` | `QOC.WORKFLOW_RUN_FINISHED` |
| `WorkflowRunFailed` | `QOC.WORKFLOW_RUN_FAILED` |

The completeness of this table is enforced by `QocEventTypesTest`: it walks
all permitted `SessionEvent` variants and asserts a unique, valid mapping.
