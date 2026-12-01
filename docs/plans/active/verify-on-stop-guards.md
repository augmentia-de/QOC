# Implementation Plan: Verify-on-Stop Guards

Status: Partially implemented (2026-11-22) — core data model, one loop integration, prompt injection done; 2 loop points, exporter, paramPattern matching and tests still open
Reference: `engine/.../QocEngine.java` (Agent Loop, lines 844-1260), Paper "Harness Engineering" §16 (Design Recommendations), Observation "Verify-on-Stop Guards"

## 1. Problem

The agent loop in `QocEngine.runPrompt` ends as soon as:
- `hasToolCalls == false` (no further tool calls) and TurnPolicy says `ANSWER_NOW`/`FAIL_TURN`, or
- `maxSteps` is reached, or
- a loop is detected.

There is **no deterministic check** whether the agent has actually completed the task (e.g. whether `verify_stock` was called, whether tests ran, whether a `submit_result` occurred). The agent can report "done" even though critical steps are missing.


## Implementation Status (2026-11-22)

### Implemented
- **Data model:** `VerifyRule`, `VerifyCondition` (sealed), `VerifyAction` — `core/eval/`
- **QocEngine.AgentConfig** field `verifyOnStop` (Default `List.of()`)
- **AgentProfile** field `verifyOnStop`
- **Loop integration (1/3):** "no more tool calls" case (`QocEngine.java` ~line 1385) with CONTINUE/WARN/FAIL logic
- **evaluateVerifyCondition:** ToolCalled, ToolCalledWith, AnyOf, AllOf
- **System prompt injection:** `buildSystemPromptWithVerify`
- **EngineConfig / AgentMarkdownLoader:** Frontmatter parsing for `verifyOnStop`
- **WorkflowDefinition.NodeData:** field `verifyOnStop`
- **DefaultNodeDispatcher:** Conversion of tool names → VerifyRules
- **Metrics:** `verifyFailures` in `resilienceMetrics()`

### Still open
- **2 of 3 loop integrations:** TurnPolicy ANSWER_NOW (planned ~line 1190) and maxSteps reached (planned ~line 899) are missing.
- **AgentMarkdownExporter:** Does not export `verifyOnStop`.
- **ToolCalledWith paramPattern:** `evaluateVerifyCondition` only checks tool names, not the `paramPattern`.
- **Tests:** No tests for Verify-on-Stop exist yet.

## 2. Goal

Before a run completes (before `break`/`return`), a **Verify-on-Stop Guard** is executed that:
1. Checks the list of called tools (tracker: `recentToolCalls`).
2. Evaluates required completion conditions (e.g. "at least one test tool called", "submit_result called").
3. On violation: either continue the loop (with a hint to the LLM) or mark the run as "incomplete".

## 3. Data model

### 3.1 AgentConfig (QocEngine + quarkus EngineConfig)

New field:
- `verifyOnStop: List<VerifyRule>` - Default `List.of()` = no check (backwards compatible).

```java
public record VerifyRule(String name, VerifyCondition condition, VerifyAction onFail) {}
```

### 3.2 VerifyCondition (sealed interface)

```java
public sealed interface VerifyCondition {
    record ToolCalled(String toolName) implements VerifyCondition {}
    record ToolCalledWith(String toolName, String paramPattern) implements VerifyCondition {}
    record AnyOf(List<VerifyCondition> conditions) implements VerifyCondition {}
    record AllOf(List<VerifyCondition> conditions) implements VerifyCondition {}
}
```

### 3.3 VerifyAction

```java
public enum VerifyAction {
    CONTINUE,   // continue loop, hint to LLM
    WARN,       // mark run as incomplete but complete
    FAIL        // mark run as failed
}
```

### 3.4 Agent frontmatter / Markdown

New frontmatter key:
```yaml
verifyOnStop:
  - condition: tool_called
    tool: run_tests
    onFail: continue
  - condition: tool_called
    tool: submit_result
    onFail: warn
```

### 3.5 Workflow node (NodeData)

New field in `NodeData`:
- `verifyOnStop: List<VerifyRule>` (Default `null` = inherits from agent).

## 4. Implementation

### 4.1 Tracker (already present)

`QocEngine` already has `recentToolCalls: List<ToolCall>` (line 866) and `finished.toolCalls()`. The tracker is maintained per run.

### 4.2 Guard evaluation

New method in `QocEngine`:

```java
private List<VerifyRule> evaluateVerifyOnStop(List<VerifyRule> rules,
        List<ToolCall> calledTools) {
    List<VerifyRule> failed = new ArrayList<>();
    for (VerifyRule rule : rules) {
        boolean ok = switch (rule.condition()) {
            case ToolCalled tc -> calledTools.stream()
                    .anyMatch(c -> c.name().value().equals(tc.toolName()));
            case ToolCalledWith tcw -> calledTools.stream()
                    .anyMatch(c -> c.name().value().equals(tcw.toolName())
                            && matches(c.input(), tcw.paramPattern()));
            case AnyOf ao -> ao.conditions().stream().anyMatch(c -> evaluate(c, calledTools));
            case AllOf ao -> ao.conditions().stream().allMatch(c -> evaluate(c, calledTools));
        };
        if (!ok) failed.add(rule);
    }
    return failed;
}
```

### 4.3 Integration into the agent loop

At three points in the loop (lines ~1174, ~1190, ~1240):

**Point 1: No more tool calls (line 1174)**
```java
if (!hasToolCalls) {
    List<VerifyRule> failed = evaluateVerifyOnStop(agent.verifyOnStop(), recentToolCalls);
    if (!failed.isEmpty()) {
        // CONTINUE: hint to LLM, continue loop
        // WARN: mark as incomplete but complete
        // FAIL: mark as failed
        handleVerifyFailure(failed, ...);
        if (shouldContinue) { stepNo++; continue; }
    }
    break;
}
```

**Point 2: TurnPolicy ANSWER_NOW (line 1190)**
Same check; on CONTINUE -> `continue` instead of forced final step.

**Point 3: maxSteps reached (line 899)**
Same check; on FAIL -> `EngineResult.failed(...)`.

### 4.4 Handling on violation

```java
private void handleVerifyFailure(List<VerifyRule> failed, ...) {
    String tools = failed.stream().map(r -> r.condition().toString())
            .collect(Collectors.joining(", "));
    String message = "\n\n**[Verify-on-Stop] Incomplete:** Required steps not executed: "
            + tools + ". Please execute the missing steps.";
    statusSink.accept(message);
    // CONTINUE: continue loop (stepNo++ + continue)
    // WARN: mark as incomplete (EngineResult with warning)
    // FAIL: EngineResult.failed(...)
}
```

### 4.5 System prompt injection

If `verifyOnStop` is non-empty, append to system prompt:
```
"Completion conditions: Before you finish, make sure the following tools were called: [run_tests, submit_result]."
```

## 5. Files

### New
- `engine/.../core/eval/VerifyRule.java` (record)
- `engine/.../core/eval/VerifyCondition.java` (sealed interface)
- `engine/.../core/eval/VerifyAction.java` (enum)

### Changed
- `engine/.../runtime/QocEngine.java` (AgentConfig + loop integration + prompt injection)
- `quarkus/.../http/EngineConfig.java` (AgentConfig + frontmatter parsing)
- `quarkus/.../http/AgentMarkdownLoader.java` (frontmatter parsing for verifyOnStop)
- `quarkus/.../http/AgentMarkdownExporter.java` (export)
- `workflow-runner/.../model/WorkflowDefinition.java` (NodeData.verifyOnStop)
- `workflow-runner/.../runner/DefaultNodeDispatcher.java` (prompt injection)

### Tests
- `QocEngineTest` - Verify-on-Stop cases (CONTINUE, WARN, FAIL).
- `EngineConfigTest` - Frontmatter parsing.
- `WorkflowBuilderTest` - NodeData mapping.

## 6. Implementation order

1. **Day 1:** Data model (VerifyRule, VerifyCondition, VerifyAction) + AgentConfig field.
2. **Day 1-2:** Guard evaluation + loop integration (3 points).
3. **Day 2:** System prompt injection + frontmatter parsing/export.
4. **Day 2-3:** Workflow node integration (NodeData + DefaultNodeDispatcher).
5. **Day 3:** Tests (QocEngineTest, EngineConfigTest).
6. **Day 3:** Docs (spec/tools, spec/agents).

## 7. Risks

- **Infinite loop:** If CONTINUE is chosen and the agent cannot satisfy the condition, the loop could run until maxSteps. Mitigation: maxSteps as hard limit (already present).
- **False positives:** If a tool is called with a wrong name (e.g. `run_test` instead of `run_tests`), the check fails. Mitigation: fuzzy matching or alias list.
- **Token cost:** System prompt injection increases the prompt. Mitigation: only when verifyOnStop is non-empty.

## 8. Open questions

1. Should Verify-on-Stop be configurable **globally** (per agent) or **per run**?
2. On `FAIL`, should the run be marked as failed, or should it end as "incomplete" (with warning)?
3. Should the check also apply **negatively** (e.g. "tool X must not have been called")?
