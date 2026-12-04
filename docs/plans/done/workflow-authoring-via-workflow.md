# Plan: Workflow-Authoring als QOC-Workflow

**Status:** Implemented (2026-12-04) — `WorkflowPlanCompiler`,
`WorkflowPersistenceService`, `node_workflow_plan_build` /
`node_workflow_persist`, `sub_workflow_authoring`, `GenerateConfig`-Flag,
Tests; vollständiges `mvn test` grün.
**Basis:** `docs/plans/done/workflow-generate.md` (MVP), aktueller `WorkflowGenerator`
**Ziel:** Den bestehenden `WorkflowGenerator` als regulären QOC-Workflow
(`sub_workflow_authoring`) ausführbar machen — mit deterministischer
Validierung, Repair-Loop, Persistenz erst nach erfolgreicher Prüfung und
optionaler HITL-Freigabe.

## Implementierungsnotizen (2026-12-04)

- Die Authoring-Nodes sind **Built-ins** im `DefaultNodeDispatcher`, weil sie
  Zugriff auf `WorkflowDefinitionStore` und `AgentStorePort` benötigen. Ein
  separater ServiceLoader-Contributor hätte diese Abhängigkeiten nicht.
- Die Architect-/Reviewer-Agenten liegen **inline** in
  `sub_workflow_authoring.json`. Dadurch ist der Workflow auch im
  Standalone-Runner ohne externen AgentStore lauffähig.
- Der neue API-Pfad ist über
  `ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW` opt-in; der Legacy-Pfad bleibt
  Default.
- `wf_all_tools.json` und `node_registry.yaml` enthalten die neuen Nodes, damit
  UI und All-Nodes-Coverage vollständig bleiben.
- `max_retries` wird über den State-Key `maxIterations:n_retry` an den
  Loop-Node übergeben; `GenerateConfig.maxRetries()` liefert den Default.

---

## 1. Kurzfazit

Ja, der Ablauf ist als Workflow umsetzbar, aber **nicht mit den vorhandenen
Built-in-Nodes allein**. Der LLM-Teil (Planung, optionales Contract-Review)
wird zu Agenten-Nodes. Die deterministische Kernlogik — Fences strippen,
Plan parsen, DAG validieren, `WorkflowDefinition` bauen, Agenten persistieren,
`GraphCompiler` prüfen, `store.save` — bleibt Java und wird über einen neuen
deterministischen Node-Handler in den Workflow eingebettet.

Der Workflow liefert dabei, was dem heutigen Generator fehlt:

- Repair-Loop mit Fehler-Feedback an den Architekten
- Persistenz erst nach erfolgreicher Validierung (keine verwaisten Agenten)
- strukturierte Fehler/Warnungen im Node-Output
- Auditierbarkeit über Run-Journal und UI
- HITL-/Policy-Gate für riskante generierte Agenten
- einheitliche Modell-/Budget-/Permission-Konfiguration über Agenten-Nodes

---

## 2. Ist-Zustand und Befunde

### 2.1 Pipeline

`WorkflowGenerator.generate(prompt)` (`WorkflowGenerator.java:69-171`):

1. `SYSTEM_PROMPT` + User-Prompt an `llmCaller` (`:73-75`)
2. `StripFences.strip(raw)` (`:75`)
3. `WorkflowPlanParser.parseSteps(...)` (`:76`)
   - JSON lesen, `steps` extrahieren, Duplikate ablehnen
   - `dependsOn`-Existenz und Zyklen prüfen (`WorkflowPlanParser.java:45-111`)
4. `WorkflowBuilder.build(result)` (`:77`)
   - ein Agent pro `agentRole`
   - `start`, Agent-Nodes, `end`
   - Kanten aus `dependsOn`, Wurzel-/Blatt-Kanten (`WorkflowBuilder.java:20-117`)
5. Generierte Agenten persistieren (`:83-146`)
   - IDs `gen-<wfId>-<role>`
   - `agentStore.save(...)`
   - Agent-Refs in Nodes umschreiben
6. `GraphCompiler.validate(def)` (`:148-151`)
7. Contract-Prüfung (`:153-164`)
   - deterministisch: `WorkflowContractValidator.validate(def)`
   - LLM-basiert: `WorkflowContractValidator.validateWithLlm(def, llmCaller)`
   - Warnungen werden nur geloggt
8. `store.save(id, def)` (`:166-170`)

Aufrufer:

- Quarkus: `WorkflowResource.generate(...)` → `engine.generateText(p)`
  (`WorkflowResource.java:216-242`)
- Standalone: `WorkflowRunnerMain` → `engine.runPrompt(null, "build", ...)`
  (`WorkflowRunnerMain.java:208-251`)

### 2.2 Befunde

1. **Agenten werden vor der Validierung persistiert** (`:83-146` vs. `:148-151`).
   Schlägt `GraphCompiler.validate` fehl, bleiben generierte Agenten als
   Waisen im Agent-Store.
2. **Nur `GraphCompiler.validate`**, nicht `GraphSemanticsValidator` oder
   `validateForExecution`. Der Validate-Endpoint der UI prüft Semantik
   zusätzlich (`WorkflowResource.java:186-213`); der Generate-Endpoint nicht.
3. **Kein Repair-Loop**: Ungültiges JSON, fehlende Dependencies oder
   Validierungsfehler werfen eine Exception.
4. **Contract-Warnungen sind nur Logs**: kein Gate, keine HITL-Freigabe,
   keine Entscheidung.
5. **`GenerateConfig.model()` und `maxSteps()`** (`GenerateConfig.java:15-26`)
   werden im Generator nicht verwendet.
6. **Zwei unterschiedliche LLM-Pfade**: Quarkus nutzt `generateText`,
   Standalone `runPrompt(..., "build", ...)`. Modell, Policies und
   Tool-Snapshot können auseinanderlaufen.
7. **Keine Risikoprüfung** für generierte Agenten: Der Plan kann Agenten mit
   `shell`, `write`, `edit` usw. erzeugen; `PolicyRiskClassifier`/HITL werden
   nicht genutzt.
8. **Kein Workflow-Node vorhanden**: `BuiltInNodeContributor` und
   `node_registry.yaml` kennen keinen Workflow-Authoring-Node.
9. **`WorkflowBuilder` erzeugt pro Build eine neue ID** (`wf-<timestamp>`).
   In einem Retry-Loop würden mehrere IDs/Varianten entstehen.
10. **Im Standalone-Pfad wird `agentStore=null` übergeben**; generierte
    Agenten werden dort nicht standalone persistiert.

---

## 3. Zielarchitektur

### 3.1 Schichten

```text
Quarkus / CLI
  └── WorkflowResource / WorkflowRunnerMain
        └── WorkflowAuthoringService (neu, optional)
              └── WorkflowExecutor
                    └── sub_workflow_authoring (qoc-config/workflows)
                          ├── n_architect        (Agent)
                          ├── n_plan_build       (deterministischer Node)
                          ├── n_gate             (decision/guard)
                          ├── n_retry            (loop)
                          ├── n_contract_review  (Agent, optional)
                          └── n_persist          (deterministischer Node)
```

### 3.2 Workflow-Graph

```text
start
  │
  ▼
n_architect                 Agent: Prompt → Plan-JSON
  │
  ▼
n_plan_build                deterministisch: strip + parse + build + validate
  │
  ▼
n_gate                      decision:
  ├── VALID   ─────────────▶ n_contract_review   (Agent, optional)
  │                               │
  │                               ▼
  │                          n_persist            (deterministisch)
  │                               │
  │                               ▼
  │                             end
  │
  └── INVALID ─────────────▶ n_retry              (loop, max. 3)
                                  │  start
                                  ▼
                              n_architect
                                  │  out
                                  ▼
                             end_failed
```

Hinweis: Für die strukturelle Validierung müssen die Kanten des `decision`-
Nodes passende Conditions tragen (`n_plan_build.output.status == 'VALID'`
bzw. `== 'INVALID'`). `AllWorkflowsStructuralValidationTest` prüft, dass
Branch-Targets als Kanten existieren und dass es keine mehrdeutigen
unbedingten Kanten gibt.

### 3.3 Node-Verträge

#### `n_architect` (`agent`)

- Agent: `agent_workflow_architect`
- System-Prompt: heutiger `WorkflowGenerator.SYSTEM_PROMPT`
  (`WorkflowGenerator.java:22-43`), ergänzt um Repair-Hinweis:
  „Wenn im Kontext Fehler aus einem vorherigen Build stehen, korrigiere sie.“
- `jsonOutput: true`, optional `responseSchema` für das Plan-Schema.
- `tools: []` (keine Tools nötig; `submit_result` wird vom Engine ergänzt).
- Output: Plan-JSON.

#### `n_plan_build` (`node_workflow_plan_build`)

Input:

- `n_architect`-Output (Plan-JSON) als Node-Input
- optional `workflowId` aus dem Workflow-State (für stabile IDs)

Verarbeitung:

1. `StripFences.strip(...)`
2. `WorkflowPlanParser.parseSteps(...)`
3. `WorkflowBuilder.build(result, workflowId)`
4. `GraphCompiler.validate(def)` (Authoring-Modus, Cycle-Budgets)
5. `GraphSemanticsValidator.validate(def, nodeRegistry())`
6. `WorkflowContractValidator.validate(def)`

Output (structured):

```json
{
  "status": "VALID|INVALID",
  "workflow": { "...": "WorkflowDefinition" },
  "errors": ["..."],
  "warnings": ["..."],
  "rawPlan": "original planner JSON"
}
```

Wichtig: Korrigierbare Fehler (JSON, DAG, GraphCompiler, Semantik) werden als
`NodeResult.Status.COMPLETED` mit `status=INVALID` zurückgegeben. Ein
`NodeResult.failed(...)` würde in `WorkflowStepProviderImpl.java:194-230` zu
einem Run-Fehler bzw. Node-Retry und käme nicht in den Repair-Loop.

#### `n_gate` (`decision` oder `guard`)

- Bedingung: `n_plan_build.output.status == 'VALID'`
- `VALID` → `n_contract_review`
- `INVALID` → `n_retry`
- Bei `decision`: Branches mit passenden Targets und Kanten-Conditions.
- Bei `guard`: `onTrue`/`onFalse` und Kanten-Conditions, damit die
  Strukturvalidierung nicht wegen mehrdeutiger unbedingter Kanten fehlschlägt.

#### `n_retry` (`loop`)

- `maxIterations: 3` (konfigurierbar über Input `max_retries`)
- `sourceHandle: "start"` → `n_architect`
- `sourceHandle: "out"` → `end_failed`
- `exitCondition`: `n_plan_build.output.status == 'VALID'`
  (wird nur erreicht, wenn der Gate nicht schon vorher geroutet hat)
- Der Loop-Node ist erforderlich, weil `GraphCompiler` im Authoring-Modus
  Zyklen nur mit gezähltem Anchor akzeptiert (`GraphCompiler.java:245-290`,
  SDW-03).

#### `n_contract_review` (`agent`, optional)

- Agent: `agent_workflow_contract_reviewer`
- System-Prompt: `WorkflowContractValidator.LLM_SYSTEM_PROMPT`
  (`WorkflowContractValidator.java:20-32`)
- Input: `n_plan_build`-Output
- Output: `{ "warnings": ["..."] }` (strukturiert)
- Fehlerverhalten: Der heutige LLM-Review ist best-effort und verschluckt
  Exceptions. Im Workflow gibt es zwei Optionen:
  1. **Advisory** (Default): Review ist optional; ein Agent-Fehler beendet den
     Run nicht. Dafür den Review in einem deterministischen Node mit
     try/catch kapseln oder als separaten, nicht-blockierenden Pfad führen.
  2. **Strict**: Reviewer-Fehler sind Run-Fehler. Nur wenn gewünscht.
- Empfehlung: Phase 1 ohne LLM-Review starten; Phase 2 als optionalen Agenten
  mit advisory Semantik ergänzen.

#### `n_persist` (`node_workflow_persist`)

Input:

- `workflow` aus `n_plan_build`
- `warnings` aus `n_contract_review`
- `persist`-Flag aus dem Workflow-Input (Default `true`)
- `workflowId` aus dem Workflow-State

Verarbeitung:

1. Nur bei `status == VALID` persistieren.
2. Generierte Agenten mit stabilen IDs speichern
   (`gen-<workflowId>-<role>`); vorhandene IDs überschreiben.
3. Agent-Refs in den Nodes auf die persistierten IDs umschreiben.
4. `store.save(workflowId, def)`.
5. Ergebnis: `{status: "PERSISTED"|"SKIPPED", workflowId, workflow, warnings}`.

Wichtig: Persistenz erst **nach** erfolgreicher Validierung. Bei
`persist=false` wird nur die Definition zurückgegeben, nicht gespeichert.

#### `n_hitl` (optional, Phase 3)

- Vor `n_persist`, wenn generierte Agenten riskante Tools
  (`shell`, `write`, `edit`, `patch`) oder breite Permissions enthalten.
- `PolicyRiskClassifier` kann die Risikoklasse bestimmen.
- HITL-Entscheidung: `approve` → persistieren; `reject`/`rework` → zurück zum
  Architekten oder `end_failed`.

### 3.4 Stabile Workflow-ID

`WorkflowBuilder` erzeugt heute `wf-<System.currentTimeMillis()>`.
Für den Workflow:

- Beim Start eine ID erzeugen (z. B. `wf-<runId>` oder Input `workflow_id`).
- In `WorkflowContext` als `generatedWorkflowId` ablegen.
- `WorkflowBuilder.build(result, workflowId)` als neue Überladung.
- `n_plan_build` und `n_persist` verwenden dieselbe ID; Retries erzeugen keine
  neuen Varianten.

---

## 4. Code-Änderungen

### 4.1 Deterministischen Kern extrahieren

**Neu:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/generate/WorkflowPlanCompiler.java`

```java
public final class WorkflowPlanCompiler {
    public record BuildResult(
            Status status,              // VALID | INVALID
            WorkflowDefinition workflow,
            List<String> errors,
            List<String> warnings
    ) {}

    public BuildResult compile(String rawPlan, String workflowId);
}
```

Verantwortung:

- `StripFences`
- `WorkflowPlanParser`
- `WorkflowBuilder` (mit ID-Overload)
- `GraphCompiler.validate`
- `GraphSemanticsValidator`
- `WorkflowContractValidator.validate`

Keine LLM-Aufrufe, keine Persistenz. Dadurch kann derselbe Kern vom alten
`WorkflowGenerator` und vom neuen Node-Handler genutzt werden.

**Neu:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/generate/WorkflowPersistenceService.java`

- Extrahiert die Agent-Persistenz aus `WorkflowGenerator.java:83-146`.
- `persistAgents(WorkflowDefinition def, String workflowId)`
- `persistWorkflow(WorkflowDefinition def)`
- Wird von `WorkflowGenerator` (Legacy-Pfad) und `node_workflow_persist`
  verwendet.
- Persistiert nur nach erfolgreicher Validierung.

**Änderung:** `WorkflowGenerator.java`

- `generate(prompt)` bleibt als öffentliche API erhalten.
- Intern:
  1. LLM-Call
  2. `WorkflowPlanCompiler.compile(...)`
  3. bei `INVALID` → `IllegalArgumentException` (bisheriges Verhalten)
  4. `WorkflowPersistenceService` (Agenten + Workflow)
- `GenerateConfig.model()`/`maxSteps()` werden genutzt oder entfernt
  (Entscheidung siehe offene Fragen).

**Änderung:** `WorkflowBuilder.java`

- Neue Überladung `build(WorkbookResult result, String workflowId)`.
- Bestehende Methode delegiert mit generierter ID (Rückwärtskompatibilität).

### 4.2 Node-Handler und Contributor

**Neu:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/generate/WorkflowAuthoringNodeContributor.java`

```java
public final class WorkflowAuthoringNodeContributor implements NodeContributor {
    public WorkflowAuthoringNodeContributor(
            WorkflowDefinitionStore store,
            AgentStorePort agentStore,
            ObjectMapper mapper) { ... }

    @Override public String contributorId() { return "workflow-authoring"; }
    @Override public Set<String> contributedNodeIds() {
        return Set.of("node_workflow_plan_build", "node_workflow_persist");
    }
    @Override public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        // registriert Descriptors + Handler
    }
}
```

Handler:

- `handlePlanBuild(node, def, ctx, input)`
  - liest `input` (Plan-JSON) und `ctx.getState("generatedWorkflowId")`
  - ruft `WorkflowPlanCompiler.compile(...)`
  - gibt `NodeResult` mit `structured` (status/errors/warnings/workflow)
    und `Status.COMPLETED` zurück
  - unerwartete Infrastrukturfehler → `NodeResult.failed(...)`
- `handlePersist(node, def, ctx, input)`
  - liest `n_plan_build`-Output aus `ctx`
  - prüft `status == VALID`
  - ruft `WorkflowPersistenceService`
  - gibt `{status, workflowId, workflow, warnings}` zurück

**Registrierung:**

- `WorkflowExecutor` erzeugt `DefaultNodeDispatcher` in `run(...)`
  (`WorkflowExecutor.java:438`). Dort nach der Erzeugung:
  ```java
  dispatcher.registerContributor(
      new WorkflowAuthoringNodeContributor(store, agentStore, WorkflowJson.mapper()));
  ```
- Alternativ: Konstruktor-Injection in `DefaultNodeDispatcher`; die
  `registerContributor`-API existiert bereits (`DefaultNodeDispatcher.java:204`).
- `GraphCompiler` muss die Node-Typen akzeptieren:
  - Entweder in `GraphCompiler.BUILT_IN_NODE_TYPES` aufnehmen
    (Core-Feature, einfach),
  - oder in `qoc-config/registries/node_registry.yaml` eintragen und
    sicherstellen, dass `WorkflowRecovery` die Registry vor der Validierung
    installiert.
  - Empfehlung: **beides** — Registry-Eintrag für UI/Discovery,
    `BUILT_IN_NODE_TYPES` als Fallback für Tests/Standalone.
- `qoc-config/registries/node_registry.yaml`:
  - `node_workflow_plan_build`
  - `node_workflow_persist`
  - Aliases nach Bedarf.

### 4.3 Agenten-Konfiguration

**Neu:** `qoc-config/agents/agent_workflow_architect.json`

- `id`: `agent_workflow_architect`
- `jsonOutput: true`
- `responseSchema`: Plan-Schema mit `workflowName`, `description`, `steps[]`
- `tools: []`
- `temperature`: 0.2
- `maxTurns`: 1–2
- `systemPrompt`: aktueller `SYSTEM_PROMPT` + Repair-Hinweis

**Neu (Phase 2):** `qoc-config/agents/agent_workflow_contract_reviewer.json`

- `jsonOutput: true`
- `responseSchema`: `{ "warnings": ["..."] }`
- `tools: []`
- System-Prompt aus `WorkflowContractValidator.LLM_SYSTEM_PROMPT`

### 4.4 Workflow-Definition

**Neu:** `qoc-config/workflows/sub_workflow_authoring.json`

- `id`: `sub_workflow_authoring`
- `type`: `sub` (über `subworkflow`-Node und API aufrufbar)
- `version`: `1.0.0`
- `status`: `draft` → nach Verifikation `active`
- `inputSchema`:
  ```json
  {
    "type": "object",
    "additionalProperties": true,
    "properties": {
      "prompt": { "type": "string" },
      "persist": { "type": "boolean", "default": true },
      "max_retries": { "type": "integer", "default": 3 },
      "workflow_id": { "type": "string" }
    },
    "required": ["prompt"]
  }
  ```
- Nodes wie in §3.2; Positionen und eindeutige Edge-IDs gemäß
  `docs/spec`/`AllWorkflowsStructuralValidationTest`.
- `contextRefs`:
  - `n_architect`: `["start", "n_plan_build"]` (Original-Prompt + letzte Fehler)
  - `n_persist`: `["n_plan_build", "n_contract_review"]`
- `end`-Node gibt das `n_persist`-Ergebnis als Workflow-Result aus.
- Optional `end_failed` mit strukturiertem Fehlerbild.

### 4.5 API-Integration

**Phase 1 (ohne Verhaltensänderung):**
- Neuer Endpoint `POST /api/workflows/author` (oder `/api/workflows/generate/v2`)
  startet `sub_workflow_authoring` und gibt `runId` + Ergebnis zurück.
- Der bestehende `POST /api/workflows/generate` bleibt unverändert.

**Phase 2 (Feature-Flag):**
- `GenerateConfig.viaWorkflow()` liest
  `ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW` (Default `false`).
- `WorkflowResource.generate`:
  - Flag `false`: bisheriger `WorkflowGenerator`.
  - Flag `true`: Workflow ausführen; Ergebnis aus `WorkflowExecution`.
- `WorkflowRunnerMain` analog.

**Phase 3 (Default):**
- Nach Stabilisierung und Tests Flag default `true`.
- `WorkflowGenerator` bleibt als Fallback/Tool erhalten.

**Offene API-Frage:** synchron oder asynchron?
- Synchron ist kompatibel zum bestehenden Endpoint, kann aber bei Retries
  lange dauern.
- Asynchron (`202 + runId`) ist besser für die UI, erfordert aber
  Polling/SSE-Anpassungen. Empfehlung: Phase 1 synchron, später optional
  asynchron.

### 4.6 UI

- Bestehende Generate-Seite kann zunächst unverändert bleiben.
- Bei Workflow-Runs: `runId` und Status anzeigen; Fehler/Warnungen aus dem
  `n_plan_build`-Output darstellen.
- Optional: Retry-Anzahl und `persist`-Flag in der UI anbieten.

---

## 5. Implementierungsreihenfolge

### Phase 0 — Vorbereitung

1. `WorkflowPlanCompiler` extrahieren; `WorkflowGenerator` darauf umstellen.
2. `WorkflowPersistenceService` extrahieren; bestehende Tests grün halten.
3. `WorkflowBuilder.build(result, workflowId)` ergänzen.

**Akzeptanz:** `WorkflowGeneratorTest` unverändert grün; keine
Verhaltensänderung am bestehenden Endpoint.

### Phase 1 — Deterministische Nodes + Workflow

1. `node_workflow_plan_build` und `node_workflow_persist` implementieren.
2. `WorkflowAuthoringNodeContributor` + Registrierung in `WorkflowExecutor`.
3. Node-Typen in `GraphCompiler`/`node_registry.yaml` registrieren.
4. `sub_workflow_authoring.json` anlegen.
5. Tests:
   - Node-Handler (valid/invalid, Persistenzreihenfolge)
   - `AllWorkflowsStructuralValidationTest`
   - `GraphCompiler`-Validierung des neuen Workflows

**Akzeptanz:** Workflow validiert; `node_workflow_plan_build` liefert bei
ungültigem Plan `COMPLETED` + `status=INVALID`; `n_persist` speichert nichts
bei `INVALID`.

### Phase 2 — API-Integration + Repair-Loop

1. `GenerateConfig` um `viaWorkflow()`/`maxRetries()` erweitern.
2. `WorkflowResource.generate` und `WorkflowRunnerMain` verzweigen.
3. `sub_workflow_authoring` mit `n_retry` und `contextRefs` verdrahten.
4. Scripted-LLM-E2E:
   - gültiger Plan → persistiert
   - ungültig → gültig → Retry erfolgreich
   - dauerhaft ungültig → `end_failed`
5. Regressionstests für den alten Pfad.

**Akzeptanz:** Feature-Flag `false` = altes Verhalten; `true` = Workflow-Pfad;
beide liefern eine gültige `WorkflowDefinition`.

### Phase 3 — HITL/Policy + Contract-Review

1. `agent_workflow_contract_reviewer` + advisory Review.
2. `PolicyRiskClassifier`/`n_hitl` vor `n_persist` für riskante Agenten.
3. `fail_on_warnings`-Input (Default `false`).
4. UI-Anzeige für Warnungen/Freigaben.

**Akzeptanz:** Riskante generierte Agenten erfordern HITL; harmlose nicht.

### Phase 4 — Default-Umschaltung + Doku

1. Flag default `true`, nachdem der Workflow-Pfad stabil ist.
2. `docs/plans/done/workflow-generate.md` als MVP referenzieren.
3. `.ai/FACTS.md`, `.ai/memory/LESSONS_LEARNED.md` ergänzen.
4. `docs/guides`/`docs/spec` um den neuen Authoring-Workflow ergänzen.

---

## 6. Testplan

### Unit-Tests

- `WorkflowPlanCompilerTest`
  - gültiger Plan
  - ungültiges JSON
  - fehlende `steps`
  - doppelte `agentRole`
  - unbekannte `dependsOn`
  - Zyklus
  - Contract-Warnungen
- `WorkflowPersistenceServiceTest`
  - Agenten + Workflow werden gespeichert
  - keine Persistenz bei `INVALID`
  - stabile IDs bei Retry
  - `persist=false`
- `WorkflowAuthoringNodeTest`
  - `node_workflow_plan_build` → `COMPLETED`/`INVALID`, nicht `FAILED`
  - `node_workflow_persist` → `PERSISTED`/`SKIPPED`
  - unerwartete Exception → `FAILED`

### Workflow-/Struktur-Tests

- `AllWorkflowsStructuralValidationTest` für `sub_workflow_authoring`
- `GraphCompiler.validate` + `GraphSemanticsValidator.validate`
- `AllNodesWorkflowTest` (falls Node-Typen dort geprüft werden)
- `NodeRegistry`/`NodeContributor`-Test

### E2E / Integration

- Scripted-LLM-Test:
  - Architekt liefert gültigen Plan → Workflow gespeichert
  - Architekt liefert ungültig, dann gültig → Retry, ein Workflow gespeichert
  - Architekt liefert dauerhaft ungültig → `end_failed`, kein Workflow
  - Contract-Warnungen werden an `n_persist`/Ende weitergegeben
- API-Test:
  - `POST /api/workflows/generate` mit Flag `false` → Legacy-Verhalten
  - mit Flag `true` → Workflow-Pfad, Ergebnis enthält `workflowId`
- Regression:
  - `WorkflowGeneratorTest`
  - bestehende Generate-UI/Endpoint-Tests

### Manuelle Verifikation

1. `ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW=true` starten.
2. `POST /api/workflows/generate` mit einem Beispiel-Prompt.
3. Run-Details prüfen: `n_architect`-Output, `n_plan_build`-Status,
   `n_persist`-Ergebnis.
4. Generierten Workflow im Editor laden und mit `validate` prüfen.
5. Ungültigen Prompt provozieren; Retry und Fehler-Endnode prüfen.

---

## 7. Akzeptanzkriterien

- [ ] `sub_workflow_authoring` existiert und validiert strukturell/semantisch.
- [ ] `node_workflow_plan_build` und `node_workflow_persist` sind
      registriert und getestet.
- [ ] Ungültige Pläne führen zu einem Repair-Loop, nicht zu einem Run-Abbruch.
- [ ] Persistenz erfolgt erst nach erfolgreicher Validierung.
- [ ] Keine verwaisten Agenten bei ungültigen Plänen.
- [ ] Retries verwenden eine stabile `workflowId`.
- [ ] `generate`-API funktioniert mit Flag `false` (Legacy) und `true`
      (Workflow).
- [ ] `GraphCompiler.validate` + `GraphSemanticsValidator` laufen im
      Authoring-Pfad.
- [ ] Full `mvn test` grün.
- [ ] Doku/`.ai`-Facts aktualisiert.

---

## 8. Risiken und offene Fragen

### Technische Risiken

1. **Node-Registrierung vs. GraphCompiler**
   - Der Contributor registriert Handler im Dispatcher; `GraphCompiler` muss
     die Node-Typen kennen. Lösung: `BUILT_IN_NODE_TYPES` + Registry-Eintrag.
2. **Retry-Semantik**
   - `NodeResult.FAILED` beendet den Run; korrigierbare Fehler müssen
     `COMPLETED` + `status=INVALID` sein.
3. **Loop/Circuit-Breaker**
   - `loop`-Node und `GraphCompiler`-Cycle-Budget müssen zusammenpassen;
     zusätzlich begrenzt `ENGINE_WORKFLOW_NODE_MAX_REPETITIONS` den Run.
4. **Stabile IDs**
   - Ohne gemeinsame `workflowId` entstehen bei Retries mehrere Varianten.
5. **Agent-Persistenz**
   - Generierte Agenten sind Seiteneffekte; Persistenz muss idempotent sein
     und darf nur nach Validierung laufen.
6. **LLM-Review**
   - Der heutige `validateWithLlm` verschluckt Fehler. Im Workflow muss
     entschieden werden: advisory (try/catch in deterministischem Node) oder
     strict (Agent-Fehler = Run-Fehler).
7. **API-Latenz**
   - Retries + zwei LLM-Calls können den synchronen Endpoint langsam machen.
8. **Rekursion/Budget**
   - Der Authoring-Workflow ist selbst ein Workflow; Budgets,
     `max_retries` und Modellkosten müssen begrenzt sein.

### Offene Fragen

1. **Persistenz-Default:** Soll `POST /api/workflows/generate` weiterhin
   automatisch speichern, oder standardmäßig nur einen Draft zurückgeben?
2. **Generierte Agenten:** Sollen sie immer standalone im Agent-Store landen,
   oder nur inline im Workflow?
3. **Contract-Review:** Blockierend, advisory oder optional per Input?
4. **HITL:** Ab welcher Risikoklasse (Tools/Permissions) ist eine Freigabe
   verpflichtend?
5. **API:** Synchron belassen oder auf `202 + runId` umstellen?
6. **Default-Flag:** Wann wird `ENGINE_WORKFLOW_GENERATE_VIA_WORKFLOW=true`
   zum Default?
7. **`GenerateConfig.model()`/`maxSteps()`:** Behalten und im Agenten
   verwenden oder entfernen?

---

## 9. Referenzen

- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/generate/WorkflowGenerator.java`
- `.../generate/WorkflowPlanParser.java`
- `.../generate/WorkflowBuilder.java`
- `.../generate/WorkflowContractValidator.java`
- `.../generate/GenerateConfig.java`
- `.../runner/BuiltInNodeContributor.java`
- `.../runner/DefaultNodeDispatcher.java`
- `.../runner/WorkflowStepProviderImpl.java`
- `.../validation/GraphCompiler.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/WorkflowRunnerMain.java`
- `docs/plans/done/workflow-generate.md`
- `qoc-config/registries/node_registry.yaml`
- `qoc-config/workflows/` (bestehende Workflow-Muster)
