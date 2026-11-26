# 03 — Workflow Engine: Definition, Executor, Kontext, Recovery

> **Status:** implementiert
> **Quelle der Wahrheit:**
> [`model/WorkflowDefinition.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/WorkflowDefinition.java),
> [`runner/WorkflowExecutor.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java),
> [`runner/WorkflowStepProviderImpl.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`runner/WorkflowContext.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowContext.java),
> [`validation/GraphCompiler.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/validation/GraphCompiler.java)
> **Lesereihenfolge:** nach [02 Session Engine](02-session-engine.md)
> **Abhängig:** [01](01-architecture.md), [02](02-session-engine.md)
> **Führt zu:** [05 Workflow-Übersicht](05-workflow-overview.md)

## 1. Datenmodell (ReactFlow-Format)

```java
record WorkflowDefinition(
    String id, String name, String version, String status,
    List<Node> nodes, List<Edge> edges, List<Agent> agents,
    String ownerId, String systemPrompt, Map<String,Object> inputSchema)
```

### 1.1 `Node`

```java
record Node(String id, String type, Point position, NodeData data)
```

### 1.2 `NodeData` (vollständig)

| Feld | Typ | Zweck |
|---|---|---|
| `title` | String | Anzeige |
| `agentRef` | String | Agent-Referenz |
| `requiresHumanApproval` | boolean | HITL |
| `assignee` | String | `human`/`system` |
| `maxIterations` | int | Loop-/Agent-Limit |
| `exitCondition` | String | Loop-Abbruch |
| `bodySteps` | List | Loop-Body |
| `joinType` | String | `all`/`any` |
| `joinN` | Integer | N-of-M |
| `branches` | List<Branch> | Decision-Branches |
| `defaultTarget` | String | Decision-Default |
| `workflowRef` | String | Subworkflow |
| `responseSchema` | Map | Structured Output |
| `mcpServer` | String | MCP-Server |
| `mcpTool` | String | MCP-Tool |
| `mcpArgs` | Map | statische Args |
| `jsonOutput` | Boolean | JSON erzwingen |
| `outputContract` | Map | erwartete Felder |
| `contextRefs` | List<String> | zusätzlicher Kontext |
| `strict` | Boolean | strikte Auflösung |
| `verifyOnStop` | List<String> | Prüfungen am Ende |
| `extraFields` | Map | Vorwärtskompatibilität |

### 1.3 `Edge`

```java
record Edge(String id, String source, String target, String type,
            String condition, String sourceHandle, String targetHandle)
```

### 1.4 `Agent`

```java
record Agent(
    String id, String name, String version, String category,
    String model, double temperature, int maxTokens, double topP,
    List<String> tools, List<String> guardrailsInput, List<String> guardrailsOutput,
    List<String> hooks, boolean jsonOutput, boolean active,
    String systemPrompt, Map<String,Object> responseSchema,
    String ownerId, List<String> rolesAllowed, String mode, List<String> skills)
```

## 2. Node-Typen

### 2.1 Steuerung

| Typ | Aufgabe |
|---|---|
| `start` | Einstieg, reicht Input weiter |
| `end` | Ende, Text „done" |
| `decision` | Branch-Auswahl per Condition |
| `loop` | Iteration mit `maxIterations`/`exitCondition` |
| `fork` | parallele Zweige |
| `join` | Zusammenführung (`joinType`, `joinN`) |
| `hitl` | Pause bis Freigabe |
| `subworkflow` | eingebetteter Workflow |
| `compact` | Kontext komprimieren |
| `guard` | Post-Guard (State/Next) |
| `inject` | Kontext injizieren |
| `classify` | Klassifikation |

### 2.2 Ausführung

| Typ | Aufgabe |
|---|---|
| `agent` | LLM-Agent |
| `context_agent_executor` | Agent im Workflow-Kontext |
| `mcp_call` | MCP-Tool |
| `rest_call` | HTTP-Aufruf |
| `*` (Registry) | deterministische Factory-Nodes ([08](08-deterministic-nodes.md)) |

**Validierung:** `GraphCompiler` prüft Node-Typen gegen Built-ins **plus**
`NodeRegistry` (kanonische IDs + Aliases).

## 3. Ausführung

### 3.1 WorkflowExecutor

```
createRun(definition, input, principal)
  → RunSnapshot (RUNNING)
  → loop: getNextNodeId → dispatch → NodeResult → Journal
  → COMPLETED | FAILED | PAUSED
```

Eigenschaften:

- **Run-ID** = Session-ID (`ses_…`) für Korrelation.
- **Snapshot** in `workflow_run`-Tabelle.
- **Journal** über `WorkflowRunJournal` (Event-Sourcing).
- **Pause** bei HITL (`NodeResult.paused`).
- **Resume** über `executor.resume(runId)`.

### 3.2 Node-Dispatch

`DefaultNodeDispatcher`:

1. Registry-Alias auflösen.
2. Handler aus Map (`handlers`).
3. Fallback: Built-in-Switch.
4. `validateOutputContract` (wenn `outputContract` gesetzt).

Handler-Quellen:

- Built-ins (`handleAgent`, `handleStart`, `handleEnd`, …)
- `NodeContributor`-SPI ([08](08-deterministic-nodes.md))
- Tests/Embedded (`registerHandler`)

### 3.3 Nächster Node

```java
String getNextNodeId(def, ctx) {
  if (currentId == null) return start;
  outgoing = edges from current;
  if (outgoing.isEmpty()) return "DONE";
  if (outgoing.size() == 1) return outgoing[0].target;
  for (edge : outgoing) if (matches(edge.condition, ctx)) return edge.target;
  return outgoing[0].target;   // Fallback
}
```

**Fallback-Semantik** und Condition-Grammatik sind kritisch:
[09 §6](09-error-handling.md#6-bedingungs-sprache-kritisch-für-error-routing).

### 3.4 Decision-Node

`handleDecision` prüft `data.branches[].condition` **einzeln** und nimmt den
ersten Treffer; sonst `defaultTarget`.

### 3.5 HITL

```java
approvalId = "hitl:" + nodeId + ":" + runKey
NodeResult.paused(approvalId, state)
```

- Pause persistiert im Run-Snapshot.
- Resume über Approval (API/UI).
- Approval-Quellen: `ApprovalSource`, `DurableApprovalSource`.

### 3.6 Subworkflow

- Laden aus `WorkflowDefinitionStore`.
- `SubWorkflowExpander` flacht verschachtelte Definitionen ab.
- Tiefenlimit `MAX_SUBWORKFLOW_DEPTH`.
- Ergebnis-Propagation: siehe [13 §1.3](13-subworkflows.md) (Ist-Lücke).

### 3.7 Loop

`loop`-Node mit `maxIterations` und `exitCondition`; Body über
`bodySteps`/Edges. Agenten-Nodes haben zusätzlich `maxIterations`
(z. B. `n_build_loop` = 36).

## 4. WorkflowContext

```java
class WorkflowContext {
  String initialPrompt;
  Map<String,Object> nodeOutputs;
  Map<String,Object> workflowState;   // lastResult, lastStatus, …
  Map<String,ArtifactRef> artifacts;
  List<String> contextInclude/contextExclude;
  List<String> completedNodes;
  String currentNodeId;
}
```

Wichtige Konventionen:

| Key | Inhalt |
|---|---|
| `lastResult` | Text des letzten Nodes |
| `lastStatus` | `structured.status` oder `status: X` |
| `lastErrorFingerprint` | Loop-Erkennung |
| `_nodeExecutionCounts` | Iterationszähler |

Details: [14 Context & Policy](14-context-execution-policy.md).

## 5. Persistenz & Recovery

### 5.1 Tabellen

| Tabelle | Inhalt |
|---|---|
| `workflow_definition` | Definition (jsonb) + Hash |
| `workflow_version` | Versionshistorie |
| `session` | Run-Session |
| `event` | Journal (WorkflowRunStarted, NodeStarted/Completed/Failed, …) |
| `snapshot` | Workspace-Snapshots |

### 5.2 Event-Typen (Factory)

| Event | Bedeutung |
|---|---|
| `WorkflowRunStarted` | Start (input, ownerId, runId) |
| `WorkflowRunFinished` | Ende (status) |
| `WorkflowNodeStarted` | Node-Start |
| `WorkflowNodeCompleted` | Node-Erfolg (Output, stateDelta) |
| `WorkflowNodeFailed` | Node-Fehler |
| `ExecutionStarted/Succeeded/Failed` | Ausführungsrahmen |
| `SessionCreated`, `SessionAgentSelected` | Session |

### 5.3 Crash-Recovery

`WorkflowRecovery.onStart`:

1. Memory/File-Modus: nur Agent-/Workflow-Import, keine Recovery.
2. DB-Modus: Migration, Import, dann `Thread.startVirtualThread(this::recover)`.
3. Scannt `WorkflowRunSnapshot` (max 200), resumiert `RUNNING`/`PAUSED`
   bis `maxResumeAttempts` (10).

## 6. Validierung

| Prüfung | Klasse |
|---|---|
| Graph-Struktur, Node-Typen, Start/End | `GraphCompiler` |
| Template-Platzhalter | `TemplateResolver`, `TemplateValidationTest` |
| Envelope-Schema | `WorkflowEnvelopeValidator` |
| Node-Registry | `NodeRegistryLoader` |
| Bedingungen | `ConditionEvaluator` (nur Laufzeit) |

**Empfehlung:** Condition-Validierung beim Load (siehe [16](16-blocker-recovery.md)).

## 7. UI

| Modul | Zweck |
|---|---|
| `workflow-ui` (React) | Graph-Editor, Property-Panel, Runs, Agents, MCP |
| Quarkus-UI | ausgeliefert unter `/workflow/` |
| SSE | Live-Events (`/api/event?session=…`) |

Details: [`../ReactFlow-temporal.md`](../engineering/ReactFlow-temporal.md).

## 8. Standalone-Betrieb

| Weg | Beschreibung |
|---|---|
| `WorkflowRunnerServer` | HTTP auf 8097 (alt) |
| `QocEngineMain` | CLI/Beispiel |
| `WorkflowExecutor` | eingebettet in Tests/Tools |
| Quarkus-REST | `/api/workflows/*` (produktiv) |

## 9. Grenzen & Best Practices

| # | Praxis |
|---|---|
| 1 | Jede Edge mit Condition braucht ein **tatsächlich gesetztes Feld**. |
| 2 | Default-Edge bewusst als **erste** Edge platzieren (Fallback). |
| 3 | Deterministische Gates statt LLM-Entscheidungen. |
| 4 | `contextRefs` explizit setzen (FOCUSED sonst leer). |
| 5 | Agenten liefern Diffs, geschrieben wird deterministisch. |
| 6 | HITL nur für irreversible Schritte. |
| 7 | Journal-Events nicht umschreiben. |
| 8 | Subworkflows klein halten (max. Tiefe). |

## 10. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Condition-Parser | einfache Vergleiche | boolesche Ausdrücke |
| Edge-Fallback | erste Edge | expliziter Default |
| Subworkflow-Ergebnis | Metadaten | fachliches Ergebnis |
| Loop-Exit | teils extern | deterministisch |
| Registry-Validierung | Node-Typen | auch Conditions |

## 11. Weiterlesen

- [05 Workflow-Übersicht](05-workflow-overview.md) — konkreter Graph
- [08 Deterministische Nodes](08-deterministic-nodes.md) — Handler-Katalog
- [09 Error-Handling](09-error-handling.md) — Status/Retry
- [`../engineering/Workflow.md`](../engineering/Workflow.md) — Historie/Design
- [`../engineering/ReactFlow-temporal.md`](../engineering/ReactFlow-temporal.md) — Temporal-Integration
