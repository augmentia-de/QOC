# Plan: QOC App & Plugin Platform — Independent Apps on a Native QOC Binary

**Status:** Draft (planning phase)  
**Date:** 2026-12-01  
**Reference:** `docs/reference/factory/factory-p7-guidance-and-validation.md` (P7), `docs/plans/next/ideen2.md`, `docs/plans/next/ideen-summary.md`

---

## 1. Goal

An independent application (e.g. the **Idea Loop app**) should run on a **prebuilt native QOC binary** without having to recompile QOC. Workflows, agents, prompts, policies, registries, skills, and the UI are shipped as an **app bundle**. QOC itself becomes the runtime (engine + workflow runner + HTTP API).

In addition, it should be possible to build future **nodes with their own UI** around a native build — either without a rebuild (generic nodes + sidecar) or with a build-time plugin (native-compatible).

---

## 2. Motivating Use Case: Idea Loop App

Iterative idea loop: **Human → Researcher → Validator → Critic → Human**, until approval or stop. Markdown + Mermaid only, no implementation.

- Roles: Human (seed/gatekeeper), Researcher (evidence/market), Validator (value/MVP), Critic (stress test).
- Artifacts: `idea-state.md`, `round-NN.md`, `round-NN-research.md`, `round-NN-validation.md`, `round-NN-critique.md`, `idea-brief.md`, `kill-log.md`.
- Human gate via HITL node; the instruction is passed as a file (`human-gate.json`) because HITL does not accept free-text input.

See section 8 (workflow skeleton) and `docs/plans/next/ideen2.md`.

---

## 3. The Three (or Four) Roots

| Variable | Property | Default | Role |
|---|---|---|---|
| `ENGINE_FACTORY_DATA_DIR` | `engine.factory.data-dir` | `./qoc-config` | **Configuration artifacts** (read-only): `agents/*.json`, `workflows/*.json`, `policies/*.yaml`, `registries/*.yaml`, `schemas/*` |
| `ENGINE_WORKSPACE` | `engine.workspace` | `.` | **Working root** (read/write): file API, default agent tool root, AGENTS.md, skills, user isolation (`user-ws/<user>`) |
| `ENGINE_QOC_CONFIG_DIR` | `engine.qoc-config.dir` | `` | **Skills root** (`skills/`, `.opencode/skills`) — separate from the factory data dir, often identical |
| `ENGINE_UI_DIR` | `engine.ui.dir` | **does not exist** | **UI root** (read-only, new) |

**Nuance: run workspace:** A workflow run can set its own root via `workspace_path` in the run input (`WorkflowExecutor.resolveRunWorkspace`). Agents then use this root; otherwise `ENGINE_WORKSPACE`.

**Problem today:** Config and data live in the same folder (`WorkflowStore`/`AgentStore` write to `engine.factory.data-dir`). `ENGINE_WORKFLOW_STORAGE_DIR` exists only in deploy scripts but is **not wired**.

---

## 4. General Solution: QOC App & Plugin Platform

### 4.1 Four Separate Roots

```
APP_DIR/
├── app.yaml            # manifest
├── config/             # READ-ONLY: workflows, agents, prompts, policies, registries, schemas, skills
├── data/               # READ-WRITE: wf/, agents/, db, versions, journal
├── workspace/          # READ-WRITE: project files, ideas/, AGENTS.md
└── ui/                 # READ-ONLY: index.html, assets/, nodes/ (UI plugins)
```

```bash
ENGINE_APP_DIR=$APP_DIR
ENGINE_CONFIG_DIR=$APP_DIR/config        # new, alias for ENGINE_FACTORY_DATA_DIR
ENGINE_DATA_DIR=$APP_DIR/data            # new
ENGINE_WORKSPACE=$APP_DIR/workspace
ENGINE_UI_DIR=$APP_DIR/ui               # new
ENGINE_FACTORY_DATA_DIR=$APP_DIR/config
ENGINE_QOC_CONFIG_DIR=$APP_DIR/config
```

### 4.2 Three Extension Tiers

| Tier | What | Native Rebuild? | For |
|---|---|---|---|
| **Tier 0 — Config-only** | Workflows/agents/prompts/policies/registries + external UI; built-in nodes only | **No** | Most apps (Idea Loop) |
| **Tier 1 — Descriptor nodes + generic UI** | Node descriptor with `inputSchema`/`outputSchema`/`ui.fields`; generic built-in nodes or sidecar | **No** | App-specific deterministic gates |
| **Tier 2 — Build-time plugin** | Java `NodeHandler` + `NodeContributor` + React UI contribution, compiled in | **Yes** | Complex nodes, in-process integration |

**Native limitation:** `DynamicNodeLoader` uses `URLClassLoader`/`ServiceLoader` — not usable in a GraalVM native image. Tier 2 requires build-time registration.

### 4.3 Tier 1: Node Descriptor + Generic UI

The registry descriptor (YAML) is extended with `ui`:

```yaml
- id: node_human_gate_reader
  type: deterministic
  displayName: Human Gate Reader
  description: Reads human-gate.json and returns action/instruction.
  allowedStatuses: [SUCCESS, INVALID]
  inputSchema:
    type: object
    properties:
      file: { type: string, default: human-gate.json }
      maxRounds: { type: integer, minimum: 1 }
  outputSchema:
    type: object
    properties:
      action: { type: string, enum: [NEXT, APPROVE, STOP] }
      round: { type: integer }
      instruction: { type: string }
  ui:
    icon: gate
    ports: { in: true, out: true, error: true }
    fields:
      - { name: file, label: File, type: text, default: human-gate.json }
      - { name: maxRounds, label: Max Rounds, type: number, min: 1 }
```

- `GET /api/node-types` returns all descriptors.
- `NodeConfigPanel`: hardcoded fields win, otherwise `ui.fields`, otherwise the JSON args editor.
- `GenericNode` for unknown types with icon/ports from the descriptor.
- Optional: `ui/nodes/<type>.js` as an ES module that the editor loads at runtime.

Implementation side: generic built-in nodes (`node_json_extract`, `node_file_json`, `node_http_json`) or a sidecar.

### 4.4 Tier 2: Build-Time Plugin

```java
public interface QocPlugin {
    String id();
    String version();
    void register(NodeRegistry registry, NodeDispatcher dispatcher);
    default List<UiContribution> ui() { return List.of(); }
}
```

- `META-INF/qoc/plugins` or `@QocPlugin` + annotation processor → `PluginIndex`.
- Quarkus build step (`QocPluginProcessor`) collects plugins before native image creation.
- `qoc-app-bom` + `qoc-app-archetype` for the app skeleton.
- App build: `mvn -Pnative package` → `target/<app>-runner`.

### 4.5 Versioning

| Contract | Version | Check |
|---|---|---|
| Engine ↔ App | `app.yaml: engine: ">=1.0 <2.0"` | startup fail-fast |
| Plugin ↔ QOC | `qoc.plugin/v1` | build step + startup |
| UI ↔ QOC | `qoc.ui/v1` | `/api/node-types` + UI manifest |
| Node descriptor | `apiVersion: qoc.node/v1` | registry loader |

---

## 5. Concrete QOC Extensions (Prioritized)

### P0 — Foundation

| # | Extension | Files |
|---|---|---|
| 1 | **Separate config/data**: `ENGINE_APP_DIR`, `ENGINE_CONFIG_DIR`, `ENGINE_DATA_DIR`; wire `ENGINE_WORKFLOW_STORAGE_DIR`/`ENGINE_AGENT_STORAGE_DIR` | `WorkflowBeans.java`, `WorkflowStore.java`, `AgentStore.java`, `application.properties` |
| 2 | **`ENGINE_UI_DIR`**: external static UI with SPA fallback | `RootSpaFallbackResource.java`, new `ExternalUiResource.java` |
| 3 | **Node descriptor + `/api/node-types`**; use `inputSchema`/`outputSchema`/`ui`; generic config panel | `NodeDescriptor.java`, `NodeRegistry.java`, `NodeTypesResource.java`, `NodeConfigPanel.tsx`, `nodeTypes.tsx` |
| 4 | **Generic JSON nodes**: `node_json_extract`, `node_file_json`, `node_http_json` (parse response + JSONPath) | `workflow-runner-utils/...`, `UtilsNodeContributor.java`, registry YAML |
| 5 | **Plugin API + build step + `qoc-app-bom`/archetype** | new module `qoc-plugin-api`, `quarkus/.../plugin/QocPluginProcessor.java`, `pom.xml` |

### P1 — Operations

| # | Extension | Benefit |
|---|---|---|
| 6 | Hot reload for workflows/registry/policies; `ENGINE_CONFIG_PRECEDENCE=file\|db` | App bundle updates without restart |
| 7 | `app.yaml` loader + `/api/app` + version check | Reproducible app identity |
| 8 | Release artifact `qoc-runner` + `qoc app run` | Deployment without Maven/GraalVM |
| 9 | CORS or single-origin UI; app roles → QOC `Principal` | Own app auth |
| 10 | Per-workflow limits + cancel/archive API | Operate endless HITL loops cleanly |

### P2 — Convenience

| # | Extension |
|---|---|
| 11 | UI ES module plugins + micro-frontend host |
| 12 | `node_artifact_guard` (`.md`/`.json` only) |
| 13 | Run history file sink |
| 14 | Multi-app bundles (multiple apps in one binary) |

---

## 6. Idea Loop App (Concrete Use Case)

### 6.1 Workflow Skeleton

```json
{
  "id": "wf_idea_loop",
  "name": "Idea Loop (Research · Validate · Critique · Human Gate)",
  "version": "1.0.0",
  "status": "draft",
  "ownerId": "factory",
  "inputSchema": {
    "type": "object",
    "required": ["idea_slug", "workspace_path"],
    "properties": {
      "idea_slug": { "type": "string" },
      "idea_title": { "type": "string" },
      "workspace_path": { "type": "string" },
      "max_rounds": { "type": "integer", "default": 30 }
    }
  },
  "nodes": [
    { "id": "start", "type": "start", "data": { "title": "Start" } },
    { "id": "human_gate", "type": "hitl", "data": { "title": "Human Gate — Idea Round", "assignee": "human", "maxIterations": 30 } },
    { "id": "human_gate_reader", "type": "node_human_gate_reader", "data": { "title": "Read Human Decision", "args": { "file": "human-gate.json", "maxRounds": 30 } } },
    { "id": "decision_action", "type": "decision", "data": { "title": "Human Action", "branches": [
      { "branchId": "next", "condition": "human_gate_reader.output.action == 'NEXT'", "target": "researcher" },
      { "branchId": "approve", "condition": "human_gate_reader.output.action == 'APPROVE'", "target": "finalizer" },
      { "branchId": "stop", "condition": "human_gate_reader.output.action == 'STOP'", "target": "killer" }
    ], "defaultTarget": "researcher" } },
    { "id": "researcher", "type": "agent", "data": { "title": "Researcher", "agentRef": "agent_idea_researcher", "contextRefs": ["human_gate_reader", "state_updater"] } },
    { "id": "validator", "type": "agent", "data": { "title": "Validator", "agentRef": "agent_idea_validator", "contextRefs": ["human_gate_reader", "state_updater", "researcher"] } },
    { "id": "critic", "type": "agent", "data": { "title": "Critic", "agentRef": "agent_idea_critic", "contextRefs": ["human_gate_reader", "state_updater", "researcher", "validator"] } },
    { "id": "state_updater", "type": "agent", "data": { "title": "State Updater", "agentRef": "agent_idea_state_updater", "contextRefs": ["human_gate_reader", "researcher", "validator", "critic"] } },
    { "id": "finalizer", "type": "agent", "data": { "title": "Finalize Idea Brief", "agentRef": "agent_idea_finalizer", "contextRefs": ["human_gate_reader", "state_updater", "researcher", "validator", "critic"] } },
    { "id": "killer", "type": "agent", "data": { "title": "Write Kill Log", "agentRef": "agent_idea_killer", "contextRefs": ["human_gate_reader", "state_updater", "researcher", "validator", "critic"] } },
    { "id": "end_approved", "type": "end", "data": { "title": "Approved" } },
    { "id": "end_stopped", "type": "end", "data": { "title": "Stopped" } }
  ],
  "edges": [
    { "source": "start", "target": "human_gate" },
    { "source": "human_gate", "target": "human_gate_reader" },
    { "source": "human_gate_reader", "target": "decision_action" },
    { "source": "decision_action", "target": "researcher", "condition": "human_gate_reader.output.action == 'NEXT'" },
    { "source": "decision_action", "target": "finalizer", "condition": "human_gate_reader.output.action == 'APPROVE'" },
    { "source": "decision_action", "target": "killer", "condition": "human_gate_reader.output.action == 'STOP'" },
    { "source": "researcher", "target": "validator" },
    { "source": "validator", "target": "critic" },
    { "source": "critic", "target": "state_updater" },
    { "source": "state_updater", "target": "human_gate" },
    { "source": "finalizer", "target": "end_approved" },
    { "source": "killer", "target": "end_stopped" }
  ],
  "agents": []
}
```

### 6.2 Human Gate Mechanics

- `hitl` pauses the run; the special UI takes over.
- Before resuming, the UI writes `human-gate.json`:
  ```json
  { "action": "NEXT", "round": 2, "instruction": "Check whether teams of fewer than 10 people would pay for X.", "notes": "..." }
  ```
- `node_human_gate_reader` reads/validates, writes `round-NN.md` (section 1) deterministically, and sets state.
- Fail-closed on invalid JSON/action.

### 6.3 Special UI (Human Interface)

1. Run list: `GET /api/workflows/runs?limit=100`, filter by `wf_idea_loop` + `PAUSED`.
2. Situation view: `GET /api/workflows/runs/{runId}` → `nodeOutputs` (`state_updater`, `critic`, `human_gate_reader`).
3. Files: `GET /api/files?path=ideas/active/<slug>` + `GET /api/file?path=…`; render Markdown, Mermaid (MVP: code block + link; P1: `mermaid` package).
4. Form: textarea "Direct instruction to the researcher" + buttons **Next Round / Approve / Stop**.
5. Submit: `POST /api/file` with `human-gate.json`, then `POST /api/workflows/runs/{runId}/resume`.
6. New idea: `GET /api/workspace` → create `idea-state.md` + `human-gate.json`; `POST /api/workflows/wf_idea_loop/run` with `{ "input": "{\"idea_slug\":\"…\",\"workspace_path\":\"<workspace>/ideas/active/<slug>\"}" }`.
7. Archive: on APPROVE/STOP the workflow writes `idea-brief.md`/`kill-log.md`; the UI can optionally copy to `ideas/approved/` or `ideas/killed/`.

### 6.4 Agents & Prompts

| Agent | Tools (files only, **no shell**) | Output |
|---|---|---|
| `agent_idea_researcher` | `read`, `glob`, `grep`, `write` | `round-NN-research.md` |
| `agent_idea_validator` | `read`, `glob`, `grep`, `write` | `round-NN-validation.md` |
| `agent_idea_critic` | `read`, `glob`, `grep`, `write` | `round-NN-critique.md` |
| `agent_idea_state_updater` | `read`, `glob`, `write`, `edit` | `idea-state.md` |
| `agent_idea_finalizer` | `read`, `glob`, `write` | `idea-brief.md` |
| `agent_idea_killer` | `read`, `glob`, `write` | `kill-log.md` |

Prompts (under `qoc-config/prompts/idea/*.md` and as `systemPrompt` in agent JSON) = Gemini roles, extended with: "Read `round-NN.md` and **all** previous rounds", "Write Markdown only; no code/build files", "Researcher: strictly separate facts from `[ANNAHME]`", "Critic: check whether earlier criticisms were resolved or merely rephrased".

### 6.5 File Conventions

```
<ENGINE_WORKSPACE>/ideas/
  templates/ (idea-state.md, round-log.md, kill-log.md, idea-brief.md)
  prompts/   (00-human-brief-reader.md, 01-researcher.md, …)
  active/<slug>/
    idea-state.md
    human-gate.json
    round-01.md
    round-01-research.md
    round-01-validation.md
    round-01-critique.md
    …
    idea-brief.md   (APPROVE)
    kill-log.md     (STOP)
  approved/         (optional via UI copy)
  killed/           (optional via UI copy)
```

### 6.6 Loop Limits

| Limit | Default | Effect |
|---|---|---|
| `engine.workflow.node-max-repetitions` | **13** | circuit breaker per node |
| `engine.workflow.max-steps` | **100** | run ends after 100 steps (~14 rounds) |
| `policies/execution_policy.yaml` | 100 iterations, 2400 s, 450k tokens, $15 | policy gate aborts the run |

**Recommendation:** For the Idea Loop, raise the global values (e.g. 400 iterations, 8 h, 2M tokens, $40) and set `node-max-repetitions=60`, `max-steps=1000`. The reader additionally enforces `max_rounds` (default 30).

### 6.7 Validation/Tests

- `AllWorkflowsStructuralValidationTest` + `GraphSemanticsValidator` (L1–L7) automatically.
- Unit tests for `HumanGateReaderNode`: NEXT/APPROVE/STOP, missing file, invalid JSON, `MAX_ROUNDS`, path traversal, round file materialization.
- E2E: simulated human (writes `human-gate.json`, resumes).

---

## 7. MVP vs. Full

| | **MVP (0 QOC changes)** | **Full (P0)** |
|---|---|---|
| Loop model | One run **per round**; UI starts a new run | One run, HITL resume with input |
| Human instruction | run input JSON (`contextRefs: ["start"]`) | resume payload |
| Action NEXT/APPROVE/STOP | UI decides which run to start | decision node in the workflow |
| UI | external via nginx/CORS | `ENGINE_UI_DIR` |
| Deterministic gates | agent or `node_json_validator` | `node_json_extract` |
| Hot reload | restart | `/api/config/reload` incl. workflows |
| Limits | adjust globally | per workflow |
| Cancel | run stays `PAUSED` | cancel API |

**Recommendation:** MVP first (proves the app idea), then P0.1 + P0.2 + P0.4 for the single-run loop, then P1.1/P1.2/P1.4 for operations.

---

## 8. Open Decisions

1. **UI:** New `/ideas` page or extend the existing `/hitl` page? *(Recommendation: new page, `/hitl` remains for tool permissions.)*
2. **Loop model:** MVP with run-per-round or directly single-run loop (P0.1 + P0.4)?
3. **`human-gate.json` + reader node** acceptable, or should the resume API instead be extended with an input payload? *(Recommendation: reader node, small and deterministic.)*
4. **Mermaid** really render in v1 or initially as code block + link? *(Recommendation: MVP code block, P1 rendering.)*
5. **Where do the ideas live?** Under `ENGINE_WORKSPACE/ideas/` or in a separate configurable ideas root? *(Recommendation: under `ENGINE_WORKSPACE/ideas/`.)*
6. **Storage:** `memory` (stateless, simple) or `sqlite`/`postgres` (durable run history)?
7. **Custom logic:** sidecar (HTTP, no rebuild) or QOC built-in nodes (rebuild)?

---

## 9. Order (Recommended)

1. P0.1 + P0.2 (roots + external UI) → app updatable without a QOC rebuild.
2. P0.3 + P0.4 (descriptor + generic JSON nodes) → future nodes with UI without Java.
3. P0.5 (plugin API) → only for nodes that must run in-process/native.
4. P1.6–P1.10 → production readiness.

---

*Sources: `qoc/docs/plans/next/ideen2.md`, `docs/reference/factory/factory-p7-guidance-and-validation.md`, `deploy/gcp-native-memory/*`, `start-host.sh`, `WorkflowBeans.java`, `WorkflowStore.java`, `AgentStore.java`, `RootSpaFallbackResource.java`, `NodeRegistry.java`, `NodeDescriptor.java`.*
