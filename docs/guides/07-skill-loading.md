# 07 — Skill Loading in QOC

> **Status:** Implemented · 2026-12-04
> **Target:** `de.augmentia.oc.engine` (Java 21 / Quarkus)
> **Related:** [02 — Build and Run](02-build-and-run.md), [`history/understand.md`](../reference/opencode/understand.md), [`engineering/optimization.md`](../architecture/optimization.md), [`spec/betrieb/02-skills.md`](../spec/betrieb/02-skills.md)

---

## 1. Overview

A skill is text with metadata. The model sees only ID, name and description in
the system prompt and loads the body on demand via the `skill` tool. Nothing is
executed.

QOC uses one shared **agent skill policy** for both worlds:

| Level | Scope | Config |
|---|---|---|
| Global | all agents | `skills.*` in `settings.json` |
| Per agent | one chat agent | `agents[].skills` in `settings.json` |
| Per agent | one workflow agent | `skills` in `qoc-config/agents/*.json` |

The canonical per-agent form is an object. The legacy workflow form
`"skills": ["a", "b"]` is still accepted and means `mode: fixed`.

Permissions remain the hard boundary. No policy can grant a skill that a
`permission` rule denies.

---

## 2. Discovery

Skills are disabled until runtime discovery is enabled:

```properties
ENGINE_ADDON_SKILLS_ENABLED=true  # build-time addon (default true)
ENGINE_SKILLS_ENABLED=true        # runtime discovery (default false)
```

The engine scans these roots in order. Later roots win on ID collisions.

| Root | Source | Enabled by |
|---|---|---|
| `<workspace>/skill` | project | `ENGINE_SKILLS_LOAD_WORKSPACE=true` (default) |
| `<workspace>/skills` | project | dito |
| `<workspace>/.opencode/skills` | project | dito |
| `~/.config/opencode/skills` | global | `ENGINE_SKILLS_LOAD_GLOBAL=true` |
| `qoc-config/skills` | external config | `ENGINE_SKILLS_LOAD_QOC_CONFIG=true` |
| `qoc-config/.opencode/skills` | external config | dito |
| `skills.paths[]` | `settings.json` | always when discovery is enabled |
| `ENGINE_SKILLS_ROOTS` | environment | always when discovery is enabled |

For `qoc-config`, set `ENGINE_QOC_CONFIG_DIR` to the absolute path. The fallback
is `<workspace>/../qoc-config`, which is not always the repository's
`qoc-config`.

### Workspace-only safety switch

To avoid side effects from global, qoc-config or extra skill roots:

```properties
ENGINE_SKILLS_WORKSPACE_ONLY=true
```

When enabled, the engine reads **only**:

```text
<workspace>/skills
```

Global skills, qoc-config, `skills.paths`, `ENGINE_SKILLS_ROOTS`,
`<workspace>/skill` and `<workspace>/.opencode/skills` are ignored. This is the
recommended mode when a workflow must be fully isolated from the host's skill
installation.

`SkillScanner` rules:

| Rule | Value |
|---|---|
| maximum depth | 6 |
| maximum files per skill | 10 |
| directory with `SKILL.md` | one skill, no recursion below it |
| flat `*.md` | only at the root level |
| invalid skill | logged, skipped |

`SkillParser` reads the frontmatter:

```yaml
---
name: deploy
description: Use when the user asks to deploy.
metadata:
  opencode/autoinvoke: true
disable-model-invocation: false
---
```

- `name` defaults to the ID.
- `description` is the only text the model sees beforehand.
- `description` ≤ 2,000 characters, body ≤ 50,000 characters. Limits count
  Unicode code points, not bytes.
- `metadata.opencode/autoinvoke: false` or `disable-model-invocation: true`
  hides the skill from the prompt.
- `when-to-use` is documentation only; it is not evaluated. Put trigger words
  in `description` or `name` because BM25 indexes only ID, name and description.

---

## 3. Visibility

A skill is **listed** when it has a description, `autoinvoke` is not false and
no permission denies it:

```java
public boolean listed() {
    return !description.isBlank() && autoinvoke;
}
```

Hidden skills stay loadable via `skill(id)` and appear in `skill_list`.

---

## 4. Global configuration

```json
{
  "skills": {
    "enabled": true,
    "paths": [".agents/skills"],
    "allow": ["aisdlc-*"],
    "deny": ["experimental-*"],
    "max": 30,
    "filter": {
      "enabled": true,
      "strategy": "bm25",
      "topK": 12,
      "minScore": 0.25,
      "thresholdCount": 20,
      "alwaysInclude": ["code-review"]
    }
  }
}
```

| Field | Meaning |
|---|---|
| `enabled` | `false` disables discovery completely |
| `paths` | additional roots, relative to the workspace or absolute |
| `allow` | empty = all; wildcard patterns |
| `deny` | wins over `allow` |
| `max` | caps loaded skills, `0` = unlimited; applied after sorting by ID |
| `filter` | BM25 options for prompt injection |

`skills.max` is **alphabetical**, not relevance-based. Prefer a per-agent
`max` with `mode: top-k` when relevance matters.

The global filter is also the fallback for agents without an explicit policy.
Its `thresholdCount` suppresses filtering for small catalogs. An explicit
per-agent `top-k` policy does not use that threshold: it always ranks.

---

## 5. Per-agent policy

Canonical form, valid in `settings.json` and in `qoc-config/agents/*.json`:

```json
{
  "skills": {
    "enabled": true,
    "mode": "top-k",
    "fixed": ["skill-loading-proof"],
    "allow": ["skill-*"],
    "deny": ["experimental-*"],
    "max": 5,
    "filter": {
      "enabled": true,
      "strategy": "bm25",
      "topK": 3,
      "minScore": 0.25,
      "thresholdCount": 0,
      "alwaysInclude": []
    }
  }
}
```

| Field | Type | Meaning |
|---|---|---|
| `enabled` | boolean | `false` disables the prompt block; default `true` when the block exists |
| `mode` | string | `none`, `fixed`, `top-k` (default), `all` |
| `fixed` | string[] | patterns that are always rendered; priority over dynamic skills |
| `allow` | string[] | empty = all; only matching IDs are visible and loadable |
| `deny` | string[] | wins over `allow` |
| `max` | int | cap for the prompt block, `0` = unlimited |
| `filter` | object | BM25 options for `top-k` |

Legacy aliases are accepted:

- `prompt` → `mode`
- `core` → `fixed`
- `"skills": ["a", "b"]` → `mode: fixed`, `fixed: ["a", "b"]`

### Modes

| Mode | Behaviour |
|---|---|
| `none` | No skill block; `skill(id)` still works if allowed |
| `fixed` | Only the `fixed` patterns (after permissions) |
| `top-k` | `fixed` always included; BM25 adds dynamically relevant skills |
| `all` | Every permitted and listed skill |

`fixed` is **not** a permission. It only controls what appears in the prompt.
Loading is still governed by `allow`/`deny` and the agent permissions. The
`skill` tool must also be present in the agent's `tools` list.

`max` caps the merged result. Fixed skills have priority; if there are more
fixed skills than `max`, the effective cap is raised so a mandatory skill is
not silently dropped.

---

## 6. Selection pipeline

`ContextBuilder.prepare(...)` builds the system blocks in this order:

1. base prompt or `agent.system`
2. project instructions (AGENTS.md etc.)
3. skill block (`<available_skills>`)
4. compaction checkpoint
5. history

With a `SkillSelection`, `SkillCatalog.select(...)` applies:

1. `listed(rules)` – description, autoinvoke, permissions,
2. mode:
   - `NONE` – empty block,
   - `CORE` – only the fixed patterns,
   - `TOP_K` – fixed patterns plus BM25-selected skills,
   - `ALL` – all permitted and listed skills,
3. `max` cap for non-`TOP_K` modes; `TOP_K` caps after merging and keeps fixed
   skills first,
4. render as `<available_skills>` sorted by ID.

For explicit per-agent `TOP_K`:

- the query is the chat prompt or the resolved workflow `nodeInput`,
- BM25 runs over ID, name and description,
- `topK` and `minScore` narrow the dynamic part,
- `alwaysInclude` adds exact IDs,
- no "all candidates" fallback is used; if nothing matches, only fixed skills
  remain,
- the global `thresholdCount` optimisation is intentionally bypassed.

Without a per-agent block the global filter is used with the user prompt as
query. Global filtering keeps its `thresholdCount` behaviour.

### Permissions

The effective rule chain is:

```text
agent skill allow/deny  →  agent permissions  →  session permissions
```

`allow`/`deny` are compiled into permission rules with action `skill`:

- `allow` non-empty → `deny *`, then one `allow <pattern>` per entry.
- `deny` → `deny <pattern>`.
- The last matching rule wins.

The rules apply to the prompt block, `skill(id)` and `skill_list`. `DENY` hides
and blocks. `ASK` is enforced by the normal permission gate.

### `tools.allow` vs. skills

`tools.allow` controls which tools exist, not which skills are listed. If
`tools.allow` omits `skill`, the model can still see the skill block but cannot
load a skill. Configure both:

```json
"tools": { "allow": ["read", "grep", "glob", "list", "skill", "skill_list"], "deny": [] }
```

An empty or missing `tools.allow` means **no tools**.

---

## 7. Chat and workflow agents

### Chat agents from `settings.json`

The full per-agent policy applies. The chat UI selects the agent by engine ID
(`agt_...`) and the skill block is built with the agent's mode, fixed skills and
filter.

### Workflow agents from `qoc-config/agents/*.json`

Workflow agents use exactly the same `skills` object. The workflow node only
references the agent:

```json
{
  "type": "agent",
  "data": {
    "agentRef": "agent_skill_loading_proof"
  }
}
```

`DefaultNodeDispatcher` converts the policy to a `SkillSelection` and uses the
resolved `nodeInput` as the BM25 query. The legacy array form is still valid.

### Loading a workflow agent in chat

The chat UI shows store agents with the prefix `(wf)` and sends
`{"agent": "wf:<store-id>"}`. `SessionResource` resolves the store agent and
registers it in the engine agent catalogue. It now carries:

- system prompt, mode, model, tools, roles,
- store permissions,
- the shared skill policy (`skills` object or legacy array).

The bridge is used for new sessions, agent switches and forks.

If an engine agent with the same name exists in `settings.json`, the engine
agent wins in the UI and the store agent is not used for that name. Use unique
names or define a chat agent in `settings.json` when you need full control.

---

## 8. On-demand loading

| Tool | Behaviour | Permission |
|---|---|---|
| `skill(id)` | returns `<skill_content>` with body, base directory and up to 10 files | `skill` / skill ID |
| `skill_list` | lists every catalog entry, including hidden ones | `skill` / `*` |

`SkillAuthorizer` maps the permission resource to the skill ID so rules such as
`{"action":"skill","resource":"deploy-*","effect":"deny"}` work.

Permissions are checked before the executor. The `DENY` check inside
`SkillTool` is defense in depth.

---

## 9. Reload

There is no file watcher. After changing `settings.json` or skills:

```bash
curl -X POST http://localhost:8090/api/config/reload
```

`Engine.reloadConfig()`:

1. reloads `settings.json`,
2. reloads the agent catalogue,
3. re-scans all skill roots (respecting `skills.workspace-only`),
4. rebuilds the `SkillCatalog`,
5. rebuilds the `ContextBuilder`.

The next prompt sees the new catalog. Running sessions keep their history.

---

## 10. Limitations

| Limitation | Impact | Workaround |
|---|---|---|
| No per-agent skill roots | all agents share the configured roots | separate workspaces, `workspace-only`, or global `deny` |
| Global `skills.max` is alphabetical | may drop relevant skills | use per-agent `max` with `mode: top-k` |
| `tools.deny: ["skill"]` does not hide the prompt block | model sees skills it cannot load | also add a `skill` permission deny |
| No file watcher | skill edits need a reload | `POST /api/config/reload` |
| `UserItem.skills` not wired | prompt-side skill attachments are spec-only | use the `skill` tool |
| `when-to-use` is ignored | it does not influence retrieval | put trigger words in `description` |
| Workspace-only ignores `skill/` | only `<workspace>/skills` is read | move skills to `<workspace>/skills` |

---

## 11. Examples

### Plan agent: no deploy/release skills

```json
{
  "agents": [{
    "name": "plan",
    "tools": { "allow": ["read", "glob", "grep", "list", "skill", "skill_list"], "deny": ["write", "edit", "patch", "shell"] },
    "permissions": [{ "action": "*", "resource": "*", "effect": "allow" }],
    "skills": {
      "mode": "top-k",
      "deny": ["deploy-*", "release-*"],
      "max": 6,
      "filter": { "topK": 4, "minScore": 0.2, "thresholdCount": 0 }
    }
  }]
}
```

### Build agent: fixed plus dynamic

```json
{
  "agents": [{
    "name": "build",
    "tools": { "allow": ["*"], "deny": [] },
    "permissions": [{ "action": "*", "resource": "*", "effect": "allow" }],
    "skills": {
      "mode": "top-k",
      "fixed": ["code-review"],
      "allow": ["code-review", "tdd", "security-*"],
      "max": 5,
      "filter": { "topK": 3, "minScore": 0.25, "thresholdCount": 0 }
    }
  }]
}
```

### Fixed-only workflow agent

```json
{
  "id": "agent_skill_loading_proof",
  "tools": ["skill"],
  "skills": {
    "enabled": true,
    "mode": "fixed",
    "fixed": ["skill-loading-proof"],
    "allow": ["skill-loading-proof"],
    "max": 1
  },
  "permissions": [
    { "action": "*", "resource": "*", "effect": "ALLOW" }
  ]
}
```

### No skill block, tool still available

```json
{"name": "router", "skills": {"mode": "none"}}
```

The model sees no `<available_skills>` block but can still call `skill(id)` if
it knows the ID and the tool is allowed.

---

## 12. Code map

| Concern | File |
|---|---|
| Discovery | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillScanner.java` |
| Root resolution | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillRoots.java` |
| Shared policy | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/AgentSkillPolicy.java` |
| Parsing | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillParser.java` |
| Visibility | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/Skill.java` |
| Catalog, selection, rendering | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillCatalog.java` |
| BM25 | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/Bm25SkillRanker.java` |
| Filter options | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillFilterOptions.java` |
| Selection model | `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/SkillSelection.java` |
| Workflow agent JSON | `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/WorkflowDefinition.java` |
| Workflow policy JSON adapter | `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/AgentSkillPolicyDeserializer.java` |
| Workflow selection | `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java` |
| Chat/workflow store bridge | `quarkus/src/main/java/de/augmentia/oc/engine/http/SessionResource.java` |
| Prompt injection | `engine/src/main/java/de/augmentia/oc/engine/runtime/context/ContextBuilder.java` |
| Load/list tools | `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/skill/SkillTool.java` |
| Permission mapping | `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/skill/SkillAuthorizer.java` |
| Config | `quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java` |
| Wiring | `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` |
| Discovery contributor | `quarkus/src/main/java/de/augmentia/oc/engine/http/SkillToolContributor.java` |

---

## 13. Tests

| Test | Covers |
|---|---|
| `SkillCatalogTest` | visibility, permissions, BM25, hybrid fixed + top-k, forced small-catalog ranking, `max` |
| `AgentSkillPolicyTest` | mode mapping, legacy arrays, fixed + top-k selection, permission rules |
| `SkillRootsTest` | root order, workspace-only isolation |
| `AgentSkillPolicyJsonTest` | workflow agent `skills` as array and object, serialization |
| `SkillLoadingConfigTest` | proof agent/workflow wiring with the canonical object policy |
| `ContextBuilderTest` | prompt block, query filtering, `NONE`/`CORE` selection |
| `EngineConfigTest` | global and per-agent skill configuration |
| `EngineAgentProfileTest` | per-agent allow/deny compiled into permission rules |
| `SkillLoadingE2ETest` | chat prompt blocks, `skill` tool, permissions |
