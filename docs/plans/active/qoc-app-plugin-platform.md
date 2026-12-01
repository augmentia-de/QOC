# Plan: QOC App & Plugin Platform — unabhängige Apps auf nativer QOC-Binary

**Status:** Entwurf (Plan-Phase)  
**Datum:** 2026-12-01  
**Bezug:** `docs/factory/factory-p7-guidance-and-validation.md` (P7), `docs/plans/active/ideen2.md`, `docs/plans/next/ideen-summary.md`

---

## 1. Ziel

Eine unabhängige Applikation (z. B. die **Idea-Loop-App**) soll auf einer **vorgebauten nativen QOC-Binary** laufen, ohne dass QOC neu kompiliert werden muss. Workflows, Agents, Prompts, Policies, Registries, Skills und die UI werden als **App-Bundle** mitgeliefert. QOC selbst wird zur Runtime (Engine + Workflow-Runner + HTTP-API).

Zusätzlich soll es möglich sein, zukünftige **Nodes mit eigener UI** um einen nativen Build zu bauen — entweder ohne Rebuild (generische Nodes + Sidecar) oder mit einem Build-Time-Plugin (native-kompatibel).

---

## 2. Motivierender Use Case: Idea-Loop-App

Iterativer Ideen-Loop: **Human → Researcher → Validator → Kritiker → Human**, bis Freigabe oder Stopp. Nur Markdown + Mermaid, keine Implementation.

- Rollen: Human (Seed/Gatekeeper), Researcher (Evidenz/Markt), Validator (Wert/MVP), Kritiker (Stresstest).
- Artefakte: `idea-state.md`, `round-NN.md`, `round-NN-research.md`, `round-NN-validation.md`, `round-NN-critique.md`, `idea-brief.md`, `kill-log.md`.
- Human-Gate über HITL-Node; Anweisung wird als Datei (`human-gate.json`) übergeben, weil HITL keinen Freitext-Input annimmt.

Siehe Abschnitt 8 (Workflow-Skelett) und `docs/plans/active/ideen2.md`.

---

## 3. Die drei (bzw. vier) Wurzeln

| Variable | Property | Default | Rolle |
|---|---|---|---|
| `ENGINE_FACTORY_DATA_DIR` | `engine.factory.data-dir` | `./qoc-config` | **Konfigurationsartefakte** (read-only): `agents/*.json`, `workflows/*.json`, `policies/*.yaml`, `registries/*.yaml`, `schemas/*` |
| `ENGINE_WORKSPACE` | `engine.workspace` | `.` | **Arbeitswurzel** (read/write): Datei-API, Default-Agent-Tool-Root, AGENTS.md, Skills, User-Isolation (`user-ws/<user>`) |
| `ENGINE_QOC_CONFIG_DIR` | `engine.qoc-config.dir` | `` | **Skills-Root** (`skills/`, `.opencode/skills`) — separat von Factory-Data-Dir, oft identisch |
| `ENGINE_UI_DIR` | `engine.ui.dir` | **existiert nicht** | **UI-Wurzel** (read-only, neu) |

**Nuance Run-Workspace:** Ein Workflow-Run kann über `workspace_path` im Run-Input einen eigenen Root setzen (`WorkflowExecutor.resolveRunWorkspace`). Dann nutzen die Agenten diesen Root; sonst `ENGINE_WORKSPACE`.

**Problem heute:** Config und Daten liegen im selben Ordner (`WorkflowStore`/`AgentStore` schreiben nach `engine.factory.data-dir`). `ENGINE_WORKFLOW_STORAGE_DIR` existiert nur in Deploy-Skripten, ist aber **nicht verdrahtet**.

---

## 4. Generelle Lösung: QOC App & Plugin Platform

### 4.1 Vier getrennte Wurzeln

```
APP_DIR/
├── app.yaml            # Manifest
├── config/             # READ-ONLY: workflows, agents, prompts, policies, registries, schemas, skills
├── data/               # READ-WRITE: wf/, agents/, db, versions, journal
├── workspace/          # READ-WRITE: Projektdateien, ideas/, AGENTS.md
└── ui/                 # READ-ONLY: index.html, assets/, nodes/ (UI-Plugins)
```

```bash
ENGINE_APP_DIR=$APP_DIR
ENGINE_CONFIG_DIR=$APP_DIR/config        # neu, Alias für ENGINE_FACTORY_DATA_DIR
ENGINE_DATA_DIR=$APP_DIR/data            # neu
ENGINE_WORKSPACE=$APP_DIR/workspace
ENGINE_UI_DIR=$APP_DIR/ui               # neu
ENGINE_FACTORY_DATA_DIR=$APP_DIR/config
ENGINE_QOC_CONFIG_DIR=$APP_DIR/config
```

### 4.2 Drei Erweiterungsstufen

| Stufe | Was | Native-Rebuild? | Für |
|---|---|---|---|
| **Tier 0 — Config-only** | Workflows/Agents/Prompts/Policies/Registries + externe UI; nur Built-in-Nodes | **Nein** | Die meisten Apps (Idea-Loop) |
| **Tier 1 — Descriptor-Nodes + generische UI** | Node-Descriptor mit `inputSchema`/`outputSchema`/`ui.fields`; generische Built-in-Nodes oder Sidecar | **Nein** | App-spezifische deterministische Gates |
| **Tier 2 — Build-Time-Plugin** | Java-`NodeHandler` + `NodeContributor` + React-UI-Contribution, einkompiliert | **Ja** | Komplexe Nodes, In-Process-Integration |

**Native-Einschränkung:** `DynamicNodeLoader` nutzt `URLClassLoader`/`ServiceLoader` — im GraalVM-Native-Image nicht nutzbar. Tier 2 erfordert Build-Time-Registrierung.

### 4.3 Tier 1: Node-Descriptor + generische UI

Registry-Descriptor (YAML) wird um `ui` erweitert:

```yaml
- id: node_human_gate_reader
  type: deterministic
  displayName: Human Gate Reader
  description: Liest human-gate.json und liefert action/instruction.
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

- `GET /api/node-types` liefert alle Descriptors.
- `NodeConfigPanel`: hardcodierte Felder gewinnen, sonst `ui.fields`, sonst JSON-Args-Editor.
- `GenericNode` für unbekannte Typen mit Icon/Ports aus Descriptor.
- Optional: `ui/nodes/<type>.js` als ES-Modul, das der Editor zur Laufzeit lädt.

Implementierungsseite: generische Built-in-Nodes (`node_json_extract`, `node_file_json`, `node_http_json`) oder Sidecar.

### 4.4 Tier 2: Build-Time-Plugin

```java
public interface QocPlugin {
    String id();
    String version();
    void register(NodeRegistry registry, NodeDispatcher dispatcher);
    default List<UiContribution> ui() { return List.of(); }
}
```

- `META-INF/qoc/plugins` oder `@QocPlugin` + Annotation-Processor → `PluginIndex`.
- Quarkus-Build-Step (`QocPluginProcessor`) sammelt Plugins vor Native-Image-Erzeugung.
- `qoc-app-bom` + `qoc-app-archetype` für App-Skelett.
- App-Build: `mvn -Pnative package` → `target/<app>-runner`.

### 4.5 Versionierung

| Vertrag | Version | Prüfung |
|---|---|---|
| Engine ↔ App | `app.yaml: engine: ">=1.0 <2.0"` | Startup-Fail-fast |
| Plugin ↔ QOC | `qoc.plugin/v1` | Build-Step + Startup |
| UI ↔ QOC | `qoc.ui/v1` | `/api/node-types` + UI-Manifest |
| Node-Descriptor | `apiVersion: qoc.node/v1` | Registry-Loader |

---

## 5. Konkrete QOC-Erweiterungen (priorisiert)

### P0 — Fundament

| # | Erweiterung | Dateien |
|---|---|---|
| 1 | **Config/Data trennen**: `ENGINE_APP_DIR`, `ENGINE_CONFIG_DIR`, `ENGINE_DATA_DIR`; `ENGINE_WORKFLOW_STORAGE_DIR`/`ENGINE_AGENT_STORAGE_DIR` verdrahten | `WorkflowBeans.java`, `WorkflowStore.java`, `AgentStore.java`, `application.properties` |
| 2 | **`ENGINE_UI_DIR`**: externes Static-UI mit SPA-Fallback | `RootSpaFallbackResource.java`, neuer `ExternalUiResource.java` |
| 3 | **Node-Descriptor + `/api/node-types`**; `inputSchema`/`outputSchema`/`ui` nutzen; generischer Config-Panel | `NodeDescriptor.java`, `NodeRegistry.java`, `NodeTypesResource.java`, `NodeConfigPanel.tsx`, `nodeTypes.tsx` |
| 4 | **Generische JSON-Nodes**: `node_json_extract`, `node_file_json`, `node_http_json` (Response parsen + JSONPath) | `workflow-runner-utils/...`, `UtilsNodeContributor.java`, Registry-YAML |
| 5 | **Plugin-API + Build-Step + `qoc-app-bom`/Archetype** | neues Modul `qoc-plugin-api`, `quarkus/.../plugin/QocPluginProcessor.java`, `pom.xml` |

### P1 — Betrieb

| # | Erweiterung | Nutzen |
|---|---|---|
| 6 | Hot-Reload für Workflows/Registry/Policies; `ENGINE_CONFIG_PRECEDENCE=file\|db` | App-Bundle-Updates ohne Restart |
| 7 | `app.yaml`-Loader + `/api/app` + Versionsprüfung | Reproduzierbare App-Identität |
| 8 | Release-Artefakt `qoc-runner` + `qoc app run` | Deployment ohne Maven/GraalVM |
| 9 | CORS oder Single-Origin-UI; App-Rollen → QOC-`Principal` | Eigene App-Auth |
| 10 | Per-Workflow-Limits + Cancel/Archive-API | Endlose HITL-Loops sauber betreiben |

### P2 — Komfort

| # | Erweiterung |
|---|---|
| 11 | UI-ES-Modul-Plugins + Micro-Frontend-Host |
| 12 | `node_artifact_guard` (nur `.md`/`.json`) |
| 13 | Run-History-File-Sink |
| 14 | Multi-App-Bundles (mehrere Apps in einer Binary) |

---

## 6. Idea-Loop-App (konkreter Use Case)

### 6.1 Workflow-Skelett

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

### 6.2 Human-Gate-Mechanik

- `hitl` pausiert den Run; die spezielle UI übernimmt.
- UI schreibt vor Resume `human-gate.json`:
  ```json
  { "action": "NEXT", "round": 2, "instruction": "Prüfe, ob Teams < 10 Personen für X zahlen.", "notes": "..." }
  ```
- `node_human_gate_reader` liest/validiert, schreibt `round-NN.md` (Abschnitt 1) deterministisch, setzt State.
- Fail-closed bei ungültigem JSON/Action.

### 6.3 Spezielle UI (Human-Interface)

1. Run-Liste: `GET /api/workflows/runs?limit=100`, filtern auf `wf_idea_loop` + `PAUSED`.
2. Lagebild: `GET /api/workflows/runs/{runId}` → `nodeOutputs` (`state_updater`, `critic`, `human_gate_reader`).
3. Dateien: `GET /api/files?path=ideas/active/<slug>` + `GET /api/file?path=…`; Markdown rendern, Mermaid (MVP: Codeblock + Link; P1: `mermaid`-Paket).
4. Formular: Textarea „Direkte Anweisung an den Researcher“ + Buttons **Nächste Runde / Freigeben / Stoppen**.
5. Submit: `POST /api/file` mit `human-gate.json`, dann `POST /api/workflows/runs/{runId}/resume`.
6. Neue Idee: `GET /api/workspace` → `idea-state.md` + `human-gate.json` anlegen; `POST /api/workflows/wf_idea_loop/run` mit `{ "input": "{\"idea_slug\":\"…\",\"workspace_path\":\"<workspace>/ideas/active/<slug>\"}" }`.
7. Archiv: bei APPROVE/STOP schreibt der Workflow `idea-brief.md`/`kill-log.md`; UI kann optional nach `ideas/approved/` bzw. `ideas/killed/` kopieren.

### 6.4 Agenten & Prompts

| Agent | Tools (nur Dateien, **kein shell**) | Output |
|---|---|---|
| `agent_idea_researcher` | `read`, `glob`, `grep`, `write` | `round-NN-research.md` |
| `agent_idea_validator` | `read`, `glob`, `grep`, `write` | `round-NN-validation.md` |
| `agent_idea_critic` | `read`, `glob`, `grep`, `write` | `round-NN-critique.md` |
| `agent_idea_state_updater` | `read`, `glob`, `write`, `edit` | `idea-state.md` |
| `agent_idea_finalizer` | `read`, `glob`, `write` | `idea-brief.md` |
| `agent_idea_killer` | `read`, `glob`, `write` | `kill-log.md` |

Prompts (unter `qoc-config/prompts/idea/*.md` und als `systemPrompt` in Agent-JSON) = Gemini-Rollen, ergänzt um: „Lies `round-NN.md` und **alle** bisherigen Runden“, „Schreibe ausschließlich Markdown; keine Code-/Build-Dateien“, „Researcher: Fakten vs. `[ANNAHME]` strikt trennen“, „Critic: prüfe, ob frühere Kritikpunkte gelöst oder nur umformuliert wurden“.

### 6.5 Datei-Konventionen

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
  approved/         (optional per UI-Kopie)
  killed/           (optional per UI-Kopie)
```

### 6.6 Loop-Grenzen

| Limit | Default | Wirkung |
|---|---|---|
| `engine.workflow.node-max-repetitions` | **13** | Circuit-Breaker pro Node |
| `engine.workflow.max-steps` | **100** | Run endet nach 100 Steps (~14 Runden) |
| `policies/execution_policy.yaml` | 100 Iterationen, 2400 s, 450k Tokens, $15 | Policy-Gate bricht Run ab |

**Empfehlung:** Für den Idea-Loop globale Werte anheben (z. B. 400 Iterationen, 8 h, 2M Tokens, $40) und `node-max-repetitions=60`, `max-steps=1000`. Der Reader erzwingt zusätzlich `max_rounds` (Default 30).

### 6.7 Validierung/Tests

- `AllWorkflowsStructuralValidationTest` + `GraphSemanticsValidator` (L1–L7) automatisch.
- Unit-Tests für `HumanGateReaderNode`: NEXT/APPROVE/STOP, fehlende Datei, ungültiges JSON, `MAX_ROUNDS`, Path-Traversal, Round-File-Materialisierung.
- E2E: simulierter Human (schreibt `human-gate.json`, resumiert).

---

## 7. MVP vs. Full

| | **MVP (0 QOC-Änderungen)** | **Full (P0)** |
|---|---|---|
| Loop-Modell | Ein Run **pro Runde**; UI startet neu | Ein Run, HITL-Resume mit Input |
| Menschliche Anweisung | Run-Input-JSON (`contextRefs: ["start"]`) | Resume-Payload |
| Aktion NEXT/APPROVE/STOP | UI entscheidet, welchen Run sie startet | Decision-Node im Workflow |
| UI | Extern via nginx/CORS | `ENGINE_UI_DIR` |
| Deterministische Gates | Agent oder `node_json_validator` | `node_json_extract` |
| Hot-Reload | Restart | `/api/config/reload` inkl. Workflows |
| Limits | Global anpassen | Per-Workflow |
| Cancel | Run bleibt `PAUSED` | Cancel-API |

**Empfehlung:** MVP zuerst (beweist die App-Idee), dann P0.1 + P0.2 + P0.4 für den Single-Run-Loop, dann P1.1/P1.2/P1.4 für Betrieb.

---

## 8. Offene Entscheidungen

1. **UI:** Neue Seite `/ideas` oder bestehende `/hitl`-Seite erweitern? *(Empfehlung: neue Seite, `/hitl` bleibt für Tool-Permissions.)*
2. **Loop-Modell:** MVP mit Run-pro-Runde oder direkt Single-Run-Loop (P0.1 + P0.4)?
3. **`human-gate.json` + Reader-Node** akzeptabel, oder soll stattdessen das Resume-API um ein Input-Payload erweitert werden? *(Empfehlung: Reader-Node, klein und deterministisch.)*
4. **Mermaid** in v1 wirklich rendern oder zunächst als Codeblock + Link? *(Empfehlung: MVP Codeblock, P1 Rendering.)*
5. **Wo liegen die Ideen?** Unter `ENGINE_WORKSPACE/ideas/` oder in einem separaten konfigurierbaren Ideen-Root? *(Empfehlung: unter `ENGINE_WORKSPACE/ideas/`.)*
6. **Storage:** `memory` (stateless, einfach) oder `sqlite`/`postgres` (durable Run-Historie)?
7. **Custom-Logik:** Sidecar (HTTP, kein Rebuild) oder QOC-Built-in-Nodes (Rebuild)?

---

## 9. Reihenfolge (empfohlen)

1. P0.1 + P0.2 (Roots + externe UI) → App ohne QOC-Rebuild updatebar.
2. P0.3 + P0.4 (Descriptor + generische JSON-Nodes) → zukünftige Nodes mit UI ohne Java.
3. P0.5 (Plugin-API) → nur für Nodes, die zwingend in-process/native laufen müssen.
4. P1.6–P1.10 → Betriebsreife.

---

*Quellen: `qoc/docs/plans/active/ideen2.md`, `docs/factory/factory-p7-guidance-and-validation.md`, `deploy/gcp-native-memory/*`, `start-host.sh`, `WorkflowBeans.java`, `WorkflowStore.java`, `AgentStore.java`, `RootSpaFallbackResource.java`, `NodeRegistry.java`, `NodeDescriptor.java`.*