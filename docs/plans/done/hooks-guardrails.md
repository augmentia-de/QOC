# Plan: Hooks and Guardrails Integration

> **Status:** Implemented (2026-11-22) — Phase 1-5: Guardrail interface, built-in guardrails, registry, adapter, per-agent wiring in `Engine.runPrompt` (CompositeHooks: global webhook + per-agent built-ins), DataPolicy from agent `dataPolicyRules` path applied to `ToolRuntime`, Verify-on-Stop node override with agent-level default slot, UI multi-select guardrails + DataPolicy path + hooks. Default webhook URL remains the global fallback.
> **Goal:** Fix guardrails to be actually applied, create named guardrail registry, integrate DataPolicy and Verify-on-Stop into agent config.

## 1. Current State: Existing Hooks

### 1.1 Tool-level Hooks (`Hooks` interface)

**Location:** `engine/core/contract/tool/Hooks.java`

| Method | Purpose |
|---|---|
| `beforeToolCall(context, call)` | Intercept/modify/block tool calls before execution |
| `afterToolCall(context, result)` | Modify/redact tool results after execution |
| `evaluatePermission(evaluation)` | Modify permission decisions |

**Implementation:** `GuardrailHooks` (Quarkus, `@ApplicationScoped`)
- Webhook-based: calls external webhook before/after tool execution
- Can block tool calls (`shouldBlockBefore`)
- Can rewrite tool input (`rewrite` decision)
- Can redact tool output (`shouldRedactAfter`)
- Fail-open on webhook errors

### 1.2 Webhook Guardrail (`GuardrailRegistry` + `WebhookClient`)

**Config:** `engine.webhook.enabled`, `engine.webhook.url`, `engine.webhook.format`

| Feature | Description |
|---|---|
| `tool.before` event | Webhook called before tool execution with full context |
| `tool.after` event | Webhook called after execution with result |
| Block | Throws exception if webhook returns `block` decision |
| Rewrite | Replaces tool input if webhook returns `rewrite` + new input |
| Redact | Filters sensitive content from tool output |

### 1.3 Permission Hooks (in `PermissionEngine`)

| Hook | Purpose |
|---|---|
| `PermissionHook` | Can reverse permission decisions (allow → deny or vice versa) |
| `PermissionAuthorizer` | Custom authorization logic (e.g., webhook-based) |
| `WebhookPermissionAuthorizer` | Delegates permission checks to external webhook |

### 1.4 Data Policy (ext-02)

**Location:** `core/contract/permission/DataPolicy.java`

| Effect | Purpose |
|---|---|
| `ALLOW` | Output unchanged |
| `FILTER` | Output filtered (fields/rows removed) |
| `DENY` | Output replaced with error |

Applied in `ToolRuntime` after execution, before caching. Configurable via `DataPolicyRules` (JSON file).

### 1.5 Verify-on-Stop Guards

**Location:** `core/eval/VerifyRule.java`, `VerifyCondition.java`, `VerifyAction.java`

| Condition | Purpose |
|---|---|
| `ToolCalled` | Required tool must have been called |
| `ToolCalledWith` | Required tool with specific params |
| `AnyOf` / `AllOf` | Composite conditions |

Actions: `CONTINUE` (retry), `WARN` (mark incomplete), `FAIL` (fail run).

### 1.6 Shell Scanner (in PermissionEngine)

Scans shell commands for dangerous patterns (rm -rf, sudo, etc.) before execution.

## 2. Current Agent Config Integration

### 2.1 AgentConfig Fields

| Field | Type | UI Representation | Status |
|---|---|---|---|
| `guardrailsInput` | `List<String>` | Comma-separated text input | Stored but not actively used in engine |
| `guardrailsOutput` | `List<String>` | Comma-separated text input | Stored but not actively used in engine |
| `hooks` | `List<String>` | Comma-separated text input | Stored but not actively used in engine |
| `permissionRules` | `List<Rule>` | Textarea (JSON) | Used by PermissionEngine |
| `permissionPreset` | `String` | Dropdown | Selects preset, resets rules+tools |

### 2.2 Problems

1. **guardrailsInput/Output are stored but not applied.** The engine doesn't read these fields. The actual guardrails come from the webhook config (global, not per-agent).
2. **hooks field is a list of strings** with no defined semantics. No hook registry maps string names to implementations.
3. **No per-agent webhook configuration.** GuardrailHooks is global (`@ApplicationScoped`), not per-agent.
4. **No UI for DataPolicy rules.** Rules are loaded from a file path, not editable in the UI.
5. **Verify-on-Stop is not in the agent config UI.** It's a separate field on NodeData, not on Agent.

## 3. Proposed Improvements

### 3.1 Per-Agent Guardrail Configuration

Instead of global webhook-only guardrails, allow per-agent configuration:

```json
{
  "guardrails": {
    "input": ["pii-redaction", "prompt-injection-check"],
    "output": ["secret-scan", "pii-redaction"],
    "webhook": { "url": "...", "events": ["tool.before", "tool.after"] }
  }
}
```

**Implementation:**
- Create a `GuardrailConfig` record in `core/model/`
- Add to `AgentConfig` and `WorkflowDefinition.Agent`
- Register guardrail implementations by name in a `GuardrailRegistry`
- Apply per-agent in `ToolRuntime` (before/after tool execution)

### 3.2 Guardrail Registry (named guardrails)

Instead of comma-separated strings, use a named registry:

```java
public interface Guardrail {
    String name();
    ToolCall beforeToolCall(ToolContext ctx, ToolCall call);
    ToolResult afterToolCall(ToolContext ctx, ToolResult result);
}
```

Built-in guardrails:
- `pii-redaction` — redacts PII from tool output
- `secret-scan` — detects secrets in output
- `prompt-injection-check` — checks tool input for injection patterns
- `path-guard` — validates file paths against workspace

### 3.3 DataPolicy in Agent Config

Add a `dataPolicy` field to agent config:

```json
{
  "dataPolicy": {
    "rules": [
      { "tool": "shell", "resource": "*", "effect": "DENY", "reason": "shell output may contain secrets" },
      { "tool": "read", "resource": "*.env", "effect": "FILTER", "reason": "redact env values" }
    ]
  }
}
```

### 3.4 Verify-on-Stop in Agent Config

Move verify-on-stop from NodeData to Agent (with NodeData override):

```json
{
  "verifyOnStop": [
    { "condition": "tool_called", "tool": "run_tests", "onFail": "continue" },
    { "condition": "tool_called", "tool": "submit_result", "onFail": "warn" }
  ]
}
```

### 3.5 UI Improvements

#### Current State (AgentConfigOverlay)
- `guardrailsInput`: comma-separated text input (no validation, no autocomplete)
- `guardrailsOutput`: comma-separated text input
- `hooks`: comma-separated text input
- `permissionRules`: JSON textarea (no validation)
- No DataPolicy editor
- No Verify-on-Stop editor

#### Proposed UI

Replace comma-separated inputs with:

1. **Guardrails Section** (collapsible):
   - Multi-select checkboxes for built-in guardrails (input + output)
   - Webhook URL input (optional, per-agent override)
   - Preview of active guardrails as chips

2. **Permission Rules Section** (collapsible, expert mode):
   - Table editor (action | resource | effect dropdown)
   - Preset selector (already exists)
   - Dirty flag for custom edits

3. **Data Policy Section** (collapsible, expert mode):
   - Table editor (tool | resource | effect | reason)
   - Load from file button
   - Preview of active rules

4. **Verify-on-Stop Section** (collapsible):
   - List of rules (condition type dropdown, tool name, onFail dropdown)
   - Add/remove buttons
   - Preview of conditions

#### Proposed AgentForm Extension

```typescript
export type AgentForm = {
  // ... existing fields ...
  guardrails: {
    input: string[];    // selected guardrail names
    output: string[];   // selected guardrail names
    webhookUrl: string; // optional per-agent webhook
  };
  dataPolicy: {
    rules: { tool: string; resource: string; effect: string; reason: string }[];
    rulesFile: string;  // optional file path
  };
  verifyOnStop: {
    condition: string;  // tool_called, tool_called_with, any_of, all_of
    tool: string;
    paramPattern: string;
    onFail: string;     // continue, warn, fail
  }[];
}
```

## 4. Implementation Priority

| Priority | Item | Effort |
|---|---|---|
| P0 | Fix guardrailsInput/Output to actually be applied in the engine | Medium |
| P1 | Create named Guardrail registry with built-in guardrails | Medium |
| P2 | Add DataPolicy to agent config (core + UI) | Medium |
| P3 | Add Verify-on-Stop to agent config (core + UI) | Low (already exists on NodeData) |
| P4 | Improve UI: multi-select chips instead of comma-separated | Low |
| P5 | Per-agent webhook configuration | High |

## 5. Implementation Plan

### Phase 1 — Apply guardrails in the engine (P0) ✅ IMPLEMENTED
1. Create `GuardrailConfig` record in `core/model/`
2. Add `guardrailConfig` field to `AgentConfig` (QocEngine) and `EngineConfig.AgentConfig` (Quarkus)
3. Wire guardrail names → implementations in `ToolRuntime` (before/after tool execution)
4. Apply per-agent in `QocEngine.runPrompt()` (filter tools/output based on guardrail config)

### Phase 2 — Named Guardrail Registry (P1) ✅ IMPLEMENTED
1. Create `Guardrail` interface in `core/contract/tool/`
2. Create built-in guardrails: `PiiRedactionGuardrail`, `SecretScanGuardrail`, `PathGuardGuardrail`
3. Create `GuardrailRegistry` in `runtime/guardrail/`
4. Register guardrails by name; resolve from agent config

### Phase 3 — DataPolicy in Agent Config (P2)
1. Add `dataPolicy` field to `AgentConfig` (QocEngine + Quarkus EngineConfig)
2. Load rules from `DataPolicyRules` when config specifies a rules file
3. Apply in `ToolRuntime` (already has dataPolicy field + setter)
4. Wire in `Engine.start()` based on agent config

### Phase 4 — Verify-on-Stop in Agent Config (P3)
1. Move verify-on-stop from `NodeData` to `Agent` (with NodeData override)
2. Already implemented on NodeData; add agent-level default
3. UI: add verify-on-stop editor to agent config overlay

### Phase 5 — UI Improvements (P4, P5)
1. Replace comma-separated guardrails with multi-select chips
2. Add DataPolicy rules table editor
3. Add Verify-on-Stop rules editor
4. Per-agent webhook URL input

## 6. Files to Change

### Backend
- `core/model/GuardrailConfig.java` (new)
- `core/contract/permission/DataPolicy.java` (exists, needs rule loader integration)
- `core/eval/VerifyRule.java` (exists, needs agent-level support)
- `runtime/QocEngine.java` (AgentConfig, apply guardrails)
- `runtime/tool/runtime/ToolRuntime.java` (apply per-agent guardrails)

### Frontend
- `reactflow/src/components/AgentConfigOverlay.tsx` (extend with new sections)
- `reactflow/src/components/GuardrailSelector.tsx` (new)
- `reactflow/src/components/DataPolicyEditor.tsx` (new)
- `reactflow/src/components/VerifyOnStopEditor.tsx` (new)

### Tests
- Unit tests for GuardrailConfig serialization
- Integration tests for per-agent guardrails
- UI smoke tests for new editors
EOF