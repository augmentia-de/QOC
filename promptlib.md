# Prompt Library – `promptlib.md`

> **Purpose:** Document all texts that reach the model or control its behavior
> in one place: source, trigger, influence. The texts are stored
> as resources under `engine/src/main/resources/prompts/` and loaded via
> `PromptLoader` (PR-1: engine prompts as resources, no loose
> string literals; tool descriptions are exempt, see §3).
>
> **As of:** 2026-10-25. The information has been checked against the code. Build and
> tests remain authoritative.

## 0. Loading Mechanism

- `PromptLoader.get(id)` loads `/prompts/<id>.txt` from the classpath, caches the
  result, and throws an `IllegalArgumentException` if the prompt is missing
  (defect, no fallback).
- `PromptLoader.render(id, vars)` replaces `{key}` placeholders.
- `stripTrailing()` is applied during loading.
- **There is no `manifest.json`, no version, and no checksum.**
  PR-1 is therefore only partially fulfilled: the identifier is the filename.
  Golden tests (PR-10) protect the texts.

## 1. System Part (Level 1)

| ID | Resource | Trigger | Influence |
|---|---|---|---|
| `SYS-BASE` | `base-prompt.txt` | every request without `agent.system` | role, rules, tool list (`${tools}`). Defines the base behavior. |
| `SYS-GUIDE` | `sys-guide.txt` | at least one of `shell`, `write`, `edit` in the snapshot | tool hints. **Open gap:** currently the entire file is appended; the sections are not filtered per tool. |
| `SYS-PROVIDER-*` | – | – | removed (PRM-A/PRM-B). `agent.system` or `SYS-BASE` applies. |

## 2. Messages (Level 2)

| ID | Resource | Trigger | Influence |
|---|---|---|---|
| `CTX-MAX-STEPS` | `step-limit.txt` | last allowed step | inserted as an **assistant message**; tools are locked for this step (PR-13). |
| `MODE-PLAN-ENTER` / `MODE-PLAN-LEAVE` | `mode-plan-enter.txt` / `mode-plan-leave.txt` | agent mode changes to/from `plan` | transient `ModelMessage.User` in `ContextBuilder.history`. **Not persisted**, no `SyntheticRaised` event. |
| `SERVER-RESTARTED` | `server-restarted.txt` | recovery after process termination | informs the model about the restart (`Recovery`). |
| `TTL-MESSAGE` / `TTL-CONVERSATION` | `ttl-message.txt` / `ttl-conversation.txt` | new session / regeneration | title from the first message or history. 8000 characters of context, 2000 first message, 100 characters output (PR-9). |

## 3. Tool and Structure Hints (Level 3)

| ID | Resource / Location | Trigger | Influence |
|---|---|---|---|
| `SKILL-GUIDANCE` | `skill-guidance.txt` (`SkillCatalog`) | visible skills | `<available_skills>` block in the instruction part. |
| `NO-SKILLS` | `no-skills.txt` (`SkillCatalog`) | no visible skills | `No skills are currently available.` |
| `UNABLE-TO-LOAD-SKILL` | `unable-to-load-skill.txt` (`SkillTool`) | unknown skill ID | error text for the tool call. |
| `BOUNDING-HINT` | `bounding-hint.txt` (`OutputBounding`) | output > 2000 lines or > 50 KiB | `[showing lines 1-n of total; full output saved to path]`. |
| `MCP-INSTRUCTIONS` | `mcp-instructions.txt` (`McpInstructions`) | MCP server with not fully denied tools | `<mcp_instructions>` block; blocked servers are omitted entirely. |
| `TOOL-*` | Java literals in `ToolDefinition` | tool registration | **22 static tool names** plus dynamic MCP tools. Part of the model contract (PR-10). Not extracted as a resource. |

## 4. Compaction (Level 4)

| ID | Resource | Trigger | Influence |
|---|---|---|---|
| `CTX-SUMMARY` | `ctx-summary.txt` | compaction without predecessor | structured summary. |
| `CTX-SUMMARY-UPDATE` | `ctx-summary-update.txt` | compaction with predecessor (`hasPredecessor`) | consolidates the existing summary; newer history wins (PR-8). |
| `CTX-NUDGE` | `ctx-nudge.txt` (`CtxNudge`) | response violates the summary template | one-time re-prompt; requires a provider. |
| `CTX-CHECKPOINT` | `ctx-checkpoint.txt` (`ConversationFolding`) | every `CompactionMessage` | wrapper `<conversation-checkpoint>` around summary + recent context. **Open gap:** `recent` is currently always passed as empty. |

## 5. Rules (PR-1…PR-13)

| # | Rule |
|---|---|
| PR-1 | Every engine prompt is a resource with an identifier (filename). Version/checksum are **not** implemented. Tool descriptions are exempt (see PR-10). |
| PR-2 | System part: at most two blocks (base + instruction). Empty ones are removed. |
| PR-3 | `agent.system` replaces the base **completely**. |
| PR-4 | Precedence: agent → base. Provider templates have been removed (PRM-A/PRM-B). |
| PR-5 | Tool hints come from the **snapshot**, not from the registry. |
| PR-6 | The instruction block is the only mutable system part (cache-relevant). |
| PR-7 | Mode reminders are messages, not system parts. |
| PR-8 | Compaction: produce first, then update; newer history wins; the process is never mentioned. |
| PR-9 | Title: title only, no tools, 8000 characters of context, 2000 first message, 100 characters output, language of the message. |
| PR-10 | Tool description is part of the model contract; changes are intentional and golden-tested. |
| PR-11 | No prompt contains secrets, keys, or unnecessary values. |
| PR-12 | Product texts (commands, skills) are extensible; the engine only knows IDs and loads from the catalog. |
| PR-13 | Step-limit prompt is an assistant message, not a system part; tools are locked for this step. |

## 6. Code Locations (Current State)

| Class | Prompt | Status |
|---|---|---|
| `ContextBuilder` | `base-prompt`, `sys-guide`, `step-limit`, `mode-plan-*` | ✅ loaded from resources |
| `ConversationFolding` | `ctx-checkpoint` | ✅ loaded from resource; `recent` empty |
| `CompactionService` | `ctx-summary`, `ctx-summary-update` | ✅ loaded from resources |
| `CtxNudge` | `ctx-nudge` | ✅ loaded from resource |
| `SkillCatalog` | `skill-guidance`, `no-skills` | ✅ loaded from resources |
| `SkillTool` | `unable-to-load-skill` | ✅ loaded from resource |
| `OutputBounding` | `bounding-hint` | ✅ loaded from resource |
| `McpInstructions` | `mcp-instructions` | ✅ loaded from resource |
| `Recovery` | `server-restarted` | ✅ loaded from resource |
| `TitleGenerator` | `ttl-message`, `ttl-conversation` | ✅ loaded from resources |
| `ToolDefinition` (all tools) | tool descriptions | ⚠️ Java literals, not extracted |

## 7. Implementation Status

### Wired

- `SYS-BASE`, `SYS-GUIDE`, `CTX-MAX-STEPS`, `MODE-PLAN-ENTER/LEAVE`
- `CTX-SUMMARY`, `CTX-SUMMARY-UPDATE`, `CTX-NUDGE`, `CTX-CHECKPOINT`
- `TTL-MESSAGE`, `TTL-CONVERSATION`
- `SKILL-GUIDANCE`, `NO-SKILLS`, `UNABLE-TO-LOAD-SKILL`
- `BOUNDING-HINT`, `MCP-INSTRUCTIONS`, `SERVER-RESTARTED`

### Known Gaps

| Gap | Detail |
|---|---|
| `SYS-GUIDE` filtering | The entire file is appended as soon as one of `shell`/`write`/`edit` is present. |
| `CTX-CHECKPOINT` recent | `ConversationFolding` passes `recent=""`; the block remains empty. |
| `MODE-PLAN` persistence | Reminders are transient and are not logged as `SyntheticRaised`. |
| `TTL` model | `Engine.java` creates `new ModelRef(ProviderId.create(), ModelId.create())` with random IDs; problematic with a real provider. |
| `CTX-SUMMARY-UPDATE` | Wired and golden-tested, but no end-to-end test of the predecessor path. |
| Manifest/checksum | Not implemented (see §0). |
| Tool descriptions | 22 static tools, of which 9 are golden-tested; no resources. |

## 8. Golden Tests (PR-10)

- `PromptGoldenTest` (14 tests) pins the central prompt texts.
- `ToolDescriptionGoldenTest` (9 tests) pins the descriptions of `read`,
  `write`, `edit`, `patch`, `glob`, `grep`, `shell`, `skill`, and `websearch`.
- Not yet golden-tested: the remaining static tools and dynamic
  MCP tools.

## 9. Maintenance Rules

1. New prompt → resource under `prompts/`, loader key, golden test.
2. No provider control tokens (e.g. `<|end|>`) in prompt files.
3. Text changes are behavior changes and must become visible in the golden test.
4. No secrets, keys, or local paths in prompts.
