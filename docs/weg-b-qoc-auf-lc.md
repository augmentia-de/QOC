# Weg B – QOC-Features auf LangChain4j-Basis

> **Stand:** 2026-12-09
> **Ziel:** Ein Gesamtsystem mit den QOC-Features (Chat, Workflow, Team, HITL,
> Persistenz) auf LangChain4j (LC) als Basis – mit einer klaren Entscheidung,
> welche QOC-Bausteine **direkt kopiert**, welche **migriert** und welche
> **neu implementiert** werden.
> **LC-Basis:** Clone von `github.com/langchain4j/langchain4j`, Commit `ddead6c`,
> Version `1.25.0-beta35-SNAPSHOT`.
> **QOC-Basis:** `/home/torsten/dev/my-projects/2oc/qoc` (Engine 484 Dateien/32.637 Zeilen,
> Workflow-Runner 149 Dateien, Team 68 Dateien, 23 SQL-Migrationen pro Dialekt).
> **Lizenz:** QOC = MIT, LangChain4j = Apache 2.0. Kopieren ist erlaubt; Copyright-
> Hinweise und Lizenztexte müssen erhalten bleiben.
> **Pfadkonvention:** QOC-Pfade relativ zu `qoc/`, LC-Pfade relativ zum LC-Clone.

---

## Inhaltsverzeichnis

1. [Grundsatzentscheidung](#1-grundsatzentscheidung)
2. [Zielarchitektur und Modulplan](#2-zielarchitektur-und-modulplan)
3. [Was LangChain4j als Basis liefert – und was nicht](#3-was-langchain4j-als-basis-liefert--und-was-nicht)
4. [Die Übernahme-Matrix: Kopieren, Migrieren, Neu](#4-die-übernahme-matrix-kopieren-migrieren-neu)
5. [Die LangChain4j-Brücken (Code-Skizzen)](#5-die-langchain4j-brücken-code-skizzen)
6. [Phasenplan B0–B9](#6-phasenplan-b0b9)
7. [Test- und Qualitätsstrategie](#7-test--und-qualitätsstrategie)
8. [Risiken und Gegenmaßnahmen](#8-risiken-und-gegenmaßnahmen)
9. [Aufwandsrahmen](#9-aufwandsrahmen)
10. [Definition of Done](#10-definition-of-done)
11. [Quellen](#11-quellen)

---

## 1. Grundsatzentscheidung

Weg B baut ein QOC-artiges Gesamtsystem, in dem LangChain4j die **Agentic- und
AI-Schicht** ist. Die entscheidende Architekturfrage ist nicht „LC ja/nein",
sondern:

> **Wo liegt die durable Wahrheit?**

Antwort für Weg B: **nicht in `AgenticScope`.** LC persistiert `AgenticScope`
als JSON-Snapshot über eine SPI; im Repo existiert dafür keine SQL-Implementierung.
Ein System mit QOC-Features braucht aber ein Event-Journal, Claims, Permissions,
HITL-Tasks und Projektionen. Deshalb gilt:

```
┌────────────────────────────────────────────────────────────────────┐
│ Wahrheit:  QOC-artiges Journal (Event-Log + Projektionen + Claims) │
├────────────────────────────────────────────────────────────────────┤
│ Ausführung: LC-Agentic (Agent, Planner, AgenticScope als Sicht)    │
├────────────────────────────────────────────────────────────────────┤
│ AI-Schicht: LC ChatModel/Streaming, Tools, Guardrails, MCP, RAG    │
├────────────────────────────────────────────────────────────────────┤
│ Speicher:  PostgreSQL · SQLite · Filesystem · In-Memory            │
└────────────────────────────────────────────────────────────────────┘
```

**Drei Varianten von Weg B:**

| Variante | Beschreibung | LC-Anteil | Risiko |
|---|---|---|---|
| **B1 – LC als Orchestrator, QOC-Core kopiert** (empfohlen) | Durable Layer und Werttypen aus QOC übernehmen; LC für Agenten/Tools/RAG/Guardrails | hoch | mittel |
| **B2 – LC als einzige Basis** | Alles auf LC-SPIs neu bauen, ohne QOC-Code | höchster LC-Anteil | sehr hoch |
| **B3 – Hybrid** | QOC-Prozess bleibt für Persistenz, LC nur für Agentic | wie Weg A | gering |

Dieses Dokument beschreibt B1 als Hauptweg und markiert, wo B2 sinnvoll wäre.
B3 ist Weg A (`weg-a-lc-in-qoc.md`).

**Leitprinzipien für B:**

| # | Prinzip |
|---|---|
| B-P1 | Das Journal ist die einzige durable Wahrheit; `AgenticScope` ist eine Sicht/Projektion. |
| B-P2 | Jede Nebenwirkung ist vor Ausführung permissioniert und nach Ausführung journalisiert. |
| B-P3 | Kern-Werttypen und reine Evaluatoren werden kopiert, nicht neu erfunden. |
| B-P4 | LC-Typen bleiben in der `agentic`-Brücke; Domänen- und Runtime-Code sprechen QOC-Verträge. |
| B-P5 | Jeder Port hat einen Contract-Test, jede Kopie einen Herkunftsvermerk. |
| B-P6 | Kein Modul importiert „nach oben"; Schichtregeln werden mit ArchUnit geprüft. |

---

## 2. Zielarchitektur und Modulplan

```text
qoc-l4j/
├── qoc-l4j-core            Werttypen, JSON, Contracts, Ports, reine Evaluatoren
├── qoc-l4j-durable         Journal, Projektionen, Claims, Recovery, SQL-Adapter
├── qoc-l4j-policy          Permission-Engine, HITL, Guardrails, Data Policy
├── qoc-l4j-context         Instructions, Compaction, Bounding, Budget, Memory
├── qoc-l4j-tools           ToolRuntime, FS, Shell, MCP, A2A, Skills, Subagenten
├── qoc-l4j-agentic         LC-Brücken: ChatModel, ToolProvider/Executor, Scope, Listener
├── qoc-l4j-workflow        Graph-Modell, Validierung, GraphPlanner, Node-Dispatch
├── qoc-l4j-team            Team-Domäne, Packs, Hiring, Diskussion, Store
├── qoc-l4j-http            REST/SSE/API
└── qoc-l4j-app             Wiring, Konfiguration, Start
```

**Erlaubte Abhängigkeiten (ArchUnit):**

```text
core        → (nur JDK)
durable     → core
policy      → core, durable
context     → core, durable
tools       → core, durable, policy, context
agentic     → core, tools            (+ dev.langchain4j:*)
workflow    → core, durable, tools, agentic
team        → core, durable, agentic
http        → alle
app         → alle
```

**Verboten:**
- `core` → LC, JDBC, Quarkus, Jackson.
- `durable`/`policy`/`context` → LC.
- `agentic` → `workflow`/`team`/`http`.
- LC-Typen außerhalb von `qoc-l4j-agentic` (Ausnahme: `http`-Wiring).

---

## 3. Was LangChain4j als Basis liefert – und was nicht

| Fähigkeit | LC-Basis | Für QOC-Features nutzbar | Lücke |
|---|---|---|---|
| ChatModel/StreamingModel + Provider | ja, sehr breit | Agenten-Inferenz | Fehlertaxonomie, Budget |
| Tool-Spezifikation/-Ausführung | ja (`ToolService`, `ToolExecutionRound`) | Tool-Loop | Permission, Bounding, Idempotenz, Snapshot |
| Agenten/Workflows/Planner | ja (`langchain4j-agentic`) | Orchestrierung, Patterns | Graphmodell, Budget, durable Run-State |
| AgenticScope + Persistenz-SPI | ja (JSON) | Ausführungszustand | Event-Log, Claims, SQL-Stores |
| HITL | ja (Agent, SuspendAction) | Unterbrechung | Task-Store, Kanäle, Expiry |
| Guardrails | ja (Input/Output/Tool) | Inhaltsprüfung | keine Permission-Engine |
| MCP-Client | ja, breit | Tool-Quelle | QOC-Permission/Tool-Registry |
| A2A | ja, Client (`langchain4j-agentic-a2a`) | Agent-zu-Agent | Server/Ownership |
| Skills | ja (`langchain4j-skills`) | Tool-Scoping | Permission-Sichtbarkeit, Ranking |
| RAG | ja, vollständig | Wissens-Tool | keine durabelen Artefakte |
| Memory | `ChatMemory` (kurzzeitig) | Konversationsfenster | Langzeit-Fakten-Gedächtnis |
| Observability | Listener, Micrometer | Metriken | Journal-Korrelation |
| Decision Models | ja | Routing/Risiko | – |

**Fazit:** LC deckt die AI- und Agenten-Schicht. Die System-Eigenschaften von
QOC (Durability, Permissions, HITL-Tasks, Compaction, Bounding, Kosten) sind
**nicht** in LC enthalten und müssen aus QOC übernommen oder neu gebaut werden.

---

## 4. Die Übernahme-Matrix: Kopieren, Migrieren, Neu

### 4.1 Legende und Entscheidungsbaum

| Kürzel | Bedeutung |
|---|---|
| **K** | **Kopieren:** Datei/Cluster übernehmen, Paket umbenennen, Herkunftsvermerk. |
| **M** | **Migrieren:** Code übernehmen, aber Interfaces/Abhängigkeiten an das neue Modul anpassen. |
| **N** | **Neu implementieren:** Konzept übernehmen, Code neu (LC-spezifisch oder weil an QocEngine gekoppelt). |

**Entscheidungsbaum pro Datei:**

1. Hängt sie von `QocEngine`, `Step`, `ExecutionRunner`, `Quarkus` oder HTTP ab?
   → **N** (oder **M** mit Schnitt).
2. Hängt sie nur von `core.*`-Typen ab?
   → **K** (Cluster mitkopieren).
3. Hängt sie von JDBC/Ports ab?
   → **M** (Code übernehmen, Port-Signatur prüfen).
4. Ist sie LC-spezifisch (Adapter, Mapping)?
   → **N**.

### 4.2 Direkt kopieren (K)

Diese Pakete sind frei von Framework-Abhängigkeiten (verifiziert über `import de`-Analyse):

| QOC-Paket | Dateien | Abhängigkeiten | Ziel |
|---|---|---|---|
| `engine/core/json` | 8 | keine (nur JDK) | `qoc-l4j-core` |
| `engine/core/pattern` | 2 | keine | `qoc-l4j-core` |
| `engine/core/shell/scan` | 6 | keine | `qoc-l4j-core` |
| `engine/core/model` | 82 | `core/json` | `qoc-l4j-core` |
| `engine/core/error` | 5 | keine | `qoc-l4j-core` |
| `engine/core/contract/*` | 53 | `core/model`, `core/json` | `qoc-l4j-core` |
| `engine/core/port/*` | 44 | `core/model` | `qoc-l4j-core` |
| `engine/core/eval` | 20 | `core/contract`, `core/model`, `core/error`, `PromptLoader` | `qoc-l4j-core` |
| `engine/core/event` | 5 | `core/json`, `core/model` | `qoc-l4j-core` |
| `engine/src/main/resources/prompts/*` | 17 | – | `qoc-l4j-core` |
| `engine/adapter/memory` | 17 | `core.*` | `qoc-l4j-durable` (Tests/Dev) |
| `engine/adapter/sql` | 37 | `core.*`, JDBC | `qoc-l4j-durable` |
| `engine/adapter/sqlite` | 15 | `core.*`, JDBC | `qoc-l4j-durable` |
| `engine/src/main/resources/db/migration*` | 46 | – | `qoc-l4j-durable` |
| `engine/adapter/fs` | 4 | `core.*`, NIO | `qoc-l4j-durable` |
| `engine/adapter/net`, `process`, `security`, `time`, `logging` | 6 | `core.*`, JDK | `qoc-l4j-durable`/`tools` |
| `engine-addons/guardrails` | ~5 | `core/contract` | `qoc-l4j-policy` |
| `engine/runtime/compaction/{CompactionWindow,CompactionPolicy}` | 2 | `core/model` | `qoc-l4j-context` |

**Kopierregeln:**
1. Paket umbenennen (`de.augmentia.oc.engine.core.model` → `de.augmentia.qocl4j.core.model`).
2. Datei-Header mit Herkunft ergänzen:
   `// Derived from QOC (MIT) – https://... – original: qoc/engine/.../File.java`.
3. Keine inhaltlichen Änderungen im ersten Schritt; Anpassungen als eigener Commit.
4. Cluster kopieren: `core/model` braucht `core/json`; `core/eval` braucht Contracts + Prompt-Ressourcen.
5. Tests des Clusters mitkopieren und grün machen.

### 4.3 Migrieren (M)

| QOC-Baustein | Pfad | Anpassung | Zielmodul |
|---|---|---|---|
| Journal/SQL-Stores | `adapter/sql/*`, `adapter/sqlite/*` | Ports bleiben; Paket/DI; Flyway einbinden | `qoc-l4j-durable` |
| Claims/Coordinator | `runtime/execution/*`, `runtime/claim/*` | an LC-Invocation-Lebenszyklus koppeln; Claim pro Session, nicht pro LC-Scope | `qoc-l4j-durable` |
| Permission-Engine | `runtime/permission/engine/*` | unverändert übernehmen; HITL-Ports an LC-Suspend koppeln | `qoc-l4j-policy` |
| HITL-Kanäle | `runtime/hitl/*`, `core/port/human/*` | Kanäle bleiben; LC-Suspend als Auslöser | `qoc-l4j-policy` |
| Guardrail-Registry | `runtime/guardrail/*` | Hooks bleiben; LC-Guardrails als zusätzliche Implementierung | `qoc-l4j-policy` |
| ContextBuilder | `runtime/context/*` | Prompt-Komposition bleibt; LC-Messages nur in der Brücke | `qoc-l4j-context` |
| CompactionService | `runtime/compaction/*` | `ProviderAdapter` durch LC `ChatModel` ersetzen (über Brücke) | `qoc-l4j-context` |
| Memory-Services | `runtime/memory/*` | Ports bleiben; LC-Embeddings optional | `qoc-l4j-context` |
| Skills | `runtime/skill/*` | Loader optional LC; Auswahl bleibt | `qoc-l4j-tools` |
| ToolRuntime | `runtime/tool/runtime/*` | bleibt; als LC `ToolExecutor` exponieren | `qoc-l4j-tools` |
| FS-/Shell-/Meta-Tools | `runtime/tool/{fs,shell,meta,structured,undo,validation}/*` | Ports/DI | `qoc-l4j-tools` |
| MCP | `runtime/tool/mcp/*` | entweder intern behalten oder LC-Client unter Port | `qoc-l4j-tools` |
| A2A | `runtime/tool/a2a/*` | Client; Server bleibt separat | `qoc-l4j-tools` |
| Subagenten | `runtime/tool/subagent/*` | Kind-Sessions; LC-Agent als Ausführung | `qoc-l4j-tools` |
| Resilience | `runtime/resilience/*` | Retry/Classifier behalten | `qoc-l4j-context` |
| SessionService | `runtime/session/*` | bleibt | `qoc-l4j-durable` |
| Workflow-Graphmodell | `workflow-runner/model/*`, `validation/*` | kopieren (Jackson-Nutzung prüfen) | `qoc-l4j-workflow` |
| Workflow-Executor | `workflow-runner/runner/WorkflowExecutor`, `WorkflowStepProviderImpl` | → LC `GraphPlanner` | `qoc-l4j-workflow` |
| Node-Dispatcher | `workflow-runner/runner/DefaultNodeDispatcher` | Handler bleiben; Agent-Aufrufe über LC-Brücke | `qoc-l4j-workflow` |
| Workflow-Policy | `workflow-runner/policy/*`, `WorkflowPolicyGate` | bleibt | `qoc-l4j-workflow` |
| Workflow-Store | `workflow-runner/store/*` | auf `durable`-Journal/DB | `qoc-l4j-workflow` |
| Team-Domäne/Store | `team/api/*`, `team/impl/domain/*`, `store/*` | bleibt | `qoc-l4j-team` |
| Team-Routing/Diskussion | `team/impl/app/TeamRouter`, `TeamDiscussion` | Agent-Aufrufe über LC oder QOC-Session | `qoc-l4j-team` |

### 4.4 Neu implementieren (N)

| Baustein | Warum neu | Grundlage |
|---|---|---|
| `QocEngine`-Orchestrierung | an Step/Session/Execution gekoppelt; LC-Agentic übernimmt Teilaufgaben | QOC-Konzept + LC-Agentic |
| `Step`-Loop | LC `AiServices`/Agenten-Loop ersetzt Modellrunde; Tool-Runde über `ToolExecutionRound` | LC + QOC ToolRuntime |
| LC-ChatModel-Brücke | neu (Decorator, Fehler-Mapping, Journaling) | LC `ChatModel` |
| LC-ToolProvider/ToolExecutor-Brücke | neu | LC `ToolProvider`/`ToolExecutor` |
| LC-AgenticScopeStore-Brücke | neu (Scope → Journal-Projektion) | LC `AgenticScopeStore` |
| `GraphPlanner` | neu (QOC-Graph auf LC-Planner-SPI) | LC `Planner` |
| LC-Listener-Brücke | neu | LC `AgentListener` |
| RAG-Tool | neu | LC RAG |
| HTTP/SSE-API | neu (heute in Quarkus) | QOC-API-Verträge |
| LC-basierte Team-Session-Bindung | neu | LC Agenten |
| Agent-Authoring/Config auf LC-Seite | neu | QOC-Konfigmodell |

### 4.5 Kurzübersicht

| Bereich | K | M | N |
|---|---|---|---|
| Core (Typen/Contracts/Eval) | **dominant** | – | – |
| Persistenz/Execution | – | **dominant** | Claims-Bindung an LC |
| Tools/Permissions/HITL | – | **dominant** | – |
| Agentic-Brücke | – | – | **dominant** |
| Workflow | Graphmodell | Executor/Store | **GraphPlanner** |
| Team | Domäne/API/Store | Routing/Diskussion | **Session-Bindung** |
| HTTP/UI | – | – | **dominant** |

---

## 5. Die LangChain4j-Brücken (Code-Skizzen)

### 5.1 `JournalingChatModel` – jeder Modellaufruf im Journal

```java
package de.augmentia.qocl4j.agentic.provider;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import de.augmentia.qocl4j.core.port.store.Journal;
import de.augmentia.qocl4j.core.model.*;

/** Decorator: journalisiert Request/Response/Failure, delegiert an den echten Provider. */
public final class JournalingChatModel implements ChatModel {
    private final ChatModel delegate;
    private final Journal journal;
    private final SessionId session;

    public JournalingChatModel(ChatModel delegate, Journal journal, SessionId session) {
        this.delegate = delegate;
        this.journal = journal;
        this.session = session;
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        journal.append(new EventDraft(session.value(), 1,
                new SessionEvent.ModelCallRequested(session, request.modelName())));
        try {
            ChatResponse response = delegate.doChat(request);
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.ModelCallCompleted(session,
                            response.tokenUsage() == null ? TokenCount.zero() : map(response.tokenUsage()))));
            return response;
        } catch (RuntimeException failure) {
            journal.append(new EventDraft(session.value(), 1,
                    new SessionEvent.ModelCallFailed(session, failure.getMessage())));
            throw failure;
        }
    }
}
```

> Hinweis: `ModelCallRequested/Completed/Failed` sind in QOC heute nicht als
> SessionEvent vorhanden – als neue Event-Varianten ergänzen (sealed Interface
> erzwingt dann die Projektions-Anpassungen).

### 5.2 `SnapshotToolProvider` – QOC-Tools als LC-Tools

```java
package de.augmentia.qocl4j.agentic.tools;

import dev.langchain4j.service.tool.*;
import de.augmentia.qocl4j.core.contract.tool.*;
import de.augmentia.qocl4j.core.contract.permission.PermissionGate;
import de.augmentia.qocl4j.tools.ToolRuntime;

public final class SnapshotToolProvider implements ToolProvider {
    private final ToolRegistry registry;
    private final PermissionGate permission;
    private final ToolRuntime runtime;

    @Override
    public ToolProviderResult provideTools(ToolProviderRequest request) {
        ToolSnapshot snapshot = registry.snapshot(permission.rulesFor(request));
        ToolProviderResult.Builder builder = ToolProviderResult.builder();
        for (ToolDefinition definition : snapshot.definitions()) {
            builder.add(ToolSpecifications.toLc(definition),
                    new QocToolExecutor(definition, runtime, request));
        }
        return builder.build();
    }

    /** Die Tool-Menge darf sich zwischen Modellrunden ändern, aber nie mitten in einer. */
    @Override
    public boolean isDynamic() {
        return true;
    }
}
```

### 5.3 `QocToolExecutor` – Permission/Bounding/Idempotenz bleiben

```java
final class QocToolExecutor implements ToolExecutor {
    private final ToolDefinition definition;
    private final ToolRuntime runtime;
    private final ToolProviderRequest request;

    @Override
    public String execute(ToolExecutionRequest call, Object memoryId) {
        ToolContext context = ToolContexts.from(request, call, memoryId);
        ToolOutcome outcome = runtime.execute(
                new ToolCall(CallId.of(call.id()), ToolName.of(call.name()), Json.parse(call.arguments())),
                context);
        return ToolOutcomeJson.encode(outcome).toString();
    }

    @Override
    public ToolExecutionResult executeWithContext(ToolExecutionRequest call, InvocationContext context) {
        return ToolExecutionResult.builder().resultText(execute(call, context.chatMemoryId())).build();
    }
}
```

**Wichtig:** Kein LC-Tool wird ohne `ToolRuntime` ausgeführt. Ein `@Tool`-Objekt aus
`AiServices.tools(...)` ist im produktiven Pfad verboten.

### 5.4 `JournalAgenticScopeStore` – Scope als Projektion

```java
public final class JournalAgenticScopeStore implements AgenticScopeStore {
    private final Journal journal;

    @Override
    public boolean save(AgenticScopeKey key, DefaultAgenticScope scope) {
        journal.append(new EventDraft(key.memoryId().toString(), 1,
                new SessionEvent.AgenticScopeCheckpoint(
                        SessionId.parse(key.memoryId().toString()),
                        AgenticScopeSerializer.toJson(scope)))); // Projektion, keine Wahrheit
        return true;
    }

    @Override
    public Optional<DefaultAgenticScope> load(AgenticScopeKey key) {
        // letzter Checkpoint als Basis; der Rest wird aus dem Journal rekonstruiert
        return journal.lastOfType(key.memoryId().toString(), "AgenticScopeCheckpoint")
                .map(event -> AgenticScopeSerializer.fromJson(((AgenticScopeCheckpoint) event.payload()).json()));
    }

    @Override public boolean delete(AgenticScopeKey key) { /* Event append: CheckpointDeleted */ return true; }
    @Override public Set<AgenticScopeKey> getAllKeys() { /* Journal-Scan, begrenzt */ return Set.of(); }
}
```

**Regel:** Wenn Scope und Journal widersprechen, gewinnt das Journal; der Scope wird
bei Bedarf aus Journal-Events neu aufgebaut. Der Checkpoint ist nur eine Abkürzung.

### 5.5 `GraphPlanner` – QOC-Workflow auf der LC-Planner-SPI

```java
package de.augmentia.qocl4j.workflow;

import dev.langchain4j.agentic.planner.*;
import dev.langchain4j.agentic.scope.AgenticScope;
import java.util.*;

/**
 * Führt einen gerichteten QOC-Graphen auf der LC-Agentic-SPI aus.
 * Knoten sind LC-Agenten (AgentInstance), Kanten Bedingungen über dem AgenticScope.
 */
public final class GraphPlanner implements Planner {
    private final WorkflowGraph graph;          // aus QOC model/validation kopiert
    private final ConditionEvaluator conditions;
    private Map<String, AgentInstance> agentsByNode;
    private String currentNodeId;
    private final Map<String, Integer> visits = new HashMap<>();

    @Override
    public void init(InitPlanningContext context) {
        this.agentsByNode = new HashMap<>();
        for (AgentInstance agent : context.subagents()) {
            agentsByNode.put(agent.name(), agent);   // Node-ID == Agent-Name
        }
        this.currentNodeId = graph.startNodeId();
    }

    @Override
    public Action firstAction(PlanningContext context) {
        return currentNodeId == null ? done() : call(agentsByNode.get(currentNodeId));
    }

    @Override
    public Action nextAction(PlanningContext context) {
        AgenticScope scope = context.agenticScope();
        String lastNode = context.previousAgentInvocation() == null
                ? null : context.previousAgentInvocation().agentName();
        int count = visits.merge(lastNode == null ? "" : lastNode, 1, Integer::sum);
        if (graph.maxVisits(lastNode) > 0 && count > graph.maxVisits(lastNode)) {
            return done(scope.readState("__workflowError", "max node repetitions exceeded"));
        }
        currentNodeId = graph.nextNodeId(lastNode, scope::readState, conditions);
        if (currentNodeId == null) {
            return done(scope.readState(graph.outputKey()));
        }
        return call(agentsByNode.get(currentNodeId));
    }

    @Override
    public AgenticSystemTopology topology() {
        return AgenticSystemTopology.SEQUENCE; // Graph wird als Sequenz mit Verzweigung gefahren
    }

    @Override
    public Map<String, Object> executionState() {
        return Map.of("currentNode", currentNodeId == null ? "" : currentNodeId,
                "visits", new LinkedHashMap<>(visits));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void restoreExecutionState(Map<String, Object> state) {
        this.currentNodeId = (String) state.getOrDefault("currentNode", graph.startNodeId());
        Object saved = state.get("visits");
        if (saved instanceof Map<?, ?> map) {
            map.forEach((k, v) -> visits.put((String) k, ((Number) v).intValue()));
        }
    }
}
```

**Wiring:**

```java
UntypedAgent workflow = AgenticServices.plannerBuilder()
        .planner(() -> new GraphPlanner(graph, new ConditionEvaluator()))
        .subAgents(agentNodes)                 // ein LC-Agent pro Graph-Node
        .outputKey(graph.outputKey())
        .agenticScopeStore(new JournalAgenticScopeStore(journal))
        .build();
```

**Was fehlt und trotzdem gebaut werden muss:** Fork/Join (mehrere Agenten in
einem `call(...)`), HITL-Knoten (`suspend()`), Subworkflow (Nested Agentic
Service), Loop-Zähler, Budget-Gate vor jedem `nextAction`, Node-Handler, die
keine Agenten sind (`decision`, `classify`, `compact`, `inject`, `guard`,
`mcp_call`, `rest_call`). Diese Knoten werden entweder LC-Agenten (auch
„Non-AI-Agenten") oder Planner-Logik.

### 5.6 `ListenerMetricsBridge`

```java
public final class ListenerMetricsBridge {
    public static AgentListener agentListener(MetricsPort metrics) {
        return new AgentListener() {
            @Override public void beforeAgentInvocation(AgentRequest request) {
                metrics.counter("agent.invocations", Map.of("agent", request.agentName()));
            }
            @Override public void onAgentInvocationError(AgentInvocationError error) {
                metrics.counter("agent.errors", Map.of("agent", error.agentName()));
            }
            @Override public void onPlannerModelResponse(PlannerModelResponse response) {
                metrics.counter("agent.planner.model.calls", Map.of());
            }
        };
    }
}
```

---

## 6. Phasenplan B0–B9

Jede Phase endet mit grünen Tests, ArchUnit-Checks und einem aktualisierten
Statusabschnitt.

### B0 – Fundament

**Ziel:** Modulgerüst, kopierter Core, Build und ArchUnit.

**Schritte:**
1. Maven-Multimodul `qoc-l4j/` mit den Modulen aus §2 anlegen.
2. Core-Cluster kopieren (§4.2): `json`, `pattern`, `shell/scan`, `model`, `error`,
   `contract`, `port`, `eval`, `event`, `prompts`.
3. Paketumbenennung + Herkunftsvermerke.
4. `mvn -q test` für `qoc-l4j-core`.
5. ArchUnit-Regeln aus §2 als Test.

**Tests:** Alle übernommenen Core-Tests laufen; ArchUnit grün.

**Abnahme:** `qoc-l4j-core` ist LC-frei und grün.

**Risiko:** S – rein mechanisch; Aufwand liegt im Dependency-Auflösen.

---

### B1 – Durable Session

**Ziel:** Journal, Projektionen, Claims, Recovery, SQL-Stores.

**Schritte:**
1. `adapter/sql`, `adapter/sqlite`, Migrationen und `adapter/memory` migrieren.
2. `Journal`, `Conversation`, `SessionReader`, `ClaimStore` als Ports aktivieren.
3. `SessionService`, `Coordinator`, `Recovery`, `TurnPersistence` an den
   LC-Invocation-Lebenszyklus koppeln (Claim pro Session, Terminal-Event pro Run).
4. Flyway in beiden Dialekten einbinden; Migrationstests mit Testcontainers
   (PostgreSQL) und SQLite.
5. In-Memory-Adapter für schnelle Tests behalten.

**Tests:** Journal-Contract-Test (append/history/seq/delete), Claim-Contract
(acquire/release/open), Recovery (offener Claim → Resume, max. 10 Versuche),
Projektions-Reparatur, Migration von leerer DB.

**Abnahme:** Eine Session kann gestartet, unterbrochen und wieder aufgenommen
werden – ausschließlich aus dem Journal.

**Risiko:** M – höchste Priorität, weil hier die Wahrheit entsteht.

---

### B2 – Tools und Permissions

**Ziel:** `ToolRuntime` + `PermissionEngine` + Standard-Tools.

**Schritte:**
1. `runtime/permission/engine` und `core/eval/PermissionRules` migrieren.
2. `ToolRuntime` migrieren (Hook → Snapshot → Decode → Permission → Cache →
   Execute → Decode → Post-Hook → DataPolicy → Bounding).
3. `ToolRegistry` + Scoped Registrations migrieren.
4. FS-Tools (`read/write/edit/patch/delete/glob/grep`) und Shell-Tool
   (`ProcessRunner`, `SandboxedProcessRunner`) migrieren.
5. Permission-HITL: Ask → ApprovalSource; Deny → modellseitige Ablehnung.
6. Guardrails aus `engine-addons/guardrails` kopieren.

**Tests:** Permission-Reihenfolge, Wildcards, gespeicherte Approvals, Ask-Modi,
Tool-Timeout, parallele Tool-Ausführung mit `question`-Serialisierung,
Bounding mit Volltext-Store.

**Abnahme:** Kein Tool läuft ohne Permission; jeder Aufruf ist journalisiert.

**Risiko:** L – viele bewegliche Teile, aber Code ist vorhanden.

---

### B3 – HITL

**Ziel:** Durable Human-Tasks mit Pause/Resume.

**Schritte:**
1. `HumanTaskStore`, `ApprovalStore`, `QuestionStore`, `PendingApprovalStore` migrieren.
2. `HitlChannel`-Fan-out migrieren; LoggingChannel als Default.
3. LC-Brücke: `Action.suspend()` (Planner) bzw. HITL-Agent → QOC-HumanTask öffnen.
4. Resume: Antwort aus Store in `AgenticScope` schreiben, Claim erneut erwerben,
   Graph an der pausierten Node fortsetzen.
5. Expiry/Deadline.

**Tests:** Pause → Prozess-Neustart → Resume; Approval ONCE/ALWAYS/REJECT;
Question-Timeout; Multi-Channel-Fan-out mit kaputtem Kanal.

**Abnahme:** Ein Lauf kann zwischen zwei JVMs pausiert und fortgesetzt werden.

**Risiko:** M – LC-Suspend und QOC-Task müssen sauber synchronisiert sein.

---

### B4 – Kontext, Compaction, Bounding, Budget

**Ziel:** Prompt-Zusammenbau und Kontextkontrolle.

**Schritte:**
1. `ContextBuilder`, Instructions, Skills-Rendering migrieren.
2. `CompactionService` migrieren; Provider durch LC-`ChatModel`-Brücke ersetzen.
3. `OutputBounding` + `ToolOutputStore` aktivieren (bereits in B2 verdrahtet).
4. `TokenEstimator`, `OutputBudget`, `OverflowCompaction`, `CacheAffinity` kopieren.
5. `ProviderClassifier` kopieren; Fehler der LC-Brücke darauf mappen.
6. Budget/TurnPolicy aus der Engine übernehmen.

**Tests:** Proaktive/reaktive Compaction, genau ein Retry, Rohhistorie unverändert,
Bounding-Grenzen, Budget-Abbruch.

**Abnahme:** Ein Overflow führt zu Compaction + Retry, nicht zu Datenverlust.

**Risiko:** M.

---

### B5 – Agentic-Brücke

**Ziel:** LC-Agenten laufen auf QOC-Tools und QOC-Persistenz.

**Schritte:**
1. `JournalingChatModel`, `SnapshotToolProvider`, `QocToolExecutor`,
   `JournalAgenticScopeStore`, `ListenerMetricsBridge` implementieren.
2. `AiServices`-Builder mit diesen Brücken verdrahten; `tools(...)` verbieten.
3. LC-`Agent`s als Standard-Agenten-Ausführung anbieten (`AgenticServices.agentBuilder`).
4. QOC-`Step` durch eine `AgentStep`-Implementierung ersetzen, die einen LC-Agenten
   aufruft und das Ergebnis in QOC-`StepResult` übersetzt.
5. Fehler-Mapping LC → QOC `FailureKind`.

**Tests:** Agent ruft QOC-Tool; Permission greift; Journal enthält Modell- und
Tool-Events; Scope-Checkpoint ist wiederherstellbar; Fehler werden korrekt
klassifiziert.

**Abnahme:** Ein vollständiger Turn läuft mit LC-Agenten und QOC-Tools.

**Risiko:** L – hier treffen zwei Modelle aufeinander.

---

### B6 – Workflow

**Ziel:** Graph-Workflow als LC-Planner.

**Schritte:**
1. Graphmodell, Compiler und Validierung aus `workflow-runner` kopieren
   (Jackson durch QOC-JSON ersetzen).
2. `GraphPlanner` implementieren (§5.5).
3. Node-Handler: `agent` → LC-Agent; `decision`/`classify` → LC-DecisionModel;
   `hitl` → suspend + HumanTask; `subworkflow` → verschachtelter Planner;
   `fork/join` → `call(List<AgentInstance>)`; `loop` → Planner-Zähler;
   `compact`/`guard`/`inject` → Planner-/Tool-Logik; `mcp_call`/`rest_call` → QOC-Tools.
4. Workflow-Store auf `durable`-DB; Workflow-Spec + Version.
5. Budget-Gate (`ExecutionPolicy`, `BudgetGuard`, Error-Fingerprint) vor jedem Node.
6. Workflow-Generierung/Authoring optional später.

**Tests:** Sequenz, Verzweigung, Loop, Fork/Join, HITL-Pause/Resume,
Subworkflow, Budget-Abbruch, Fingerprint-Abbruch, Node-Wiederholung.

**Abnahme:** Ein Workflow kann mit denselben Semantik-Tests wie QOC laufen
(oder einer dokumentierten Teilmenge).

**Risiko:** XL – größter Einzelblock.

---

### B7 – Team

**Ziel:** Team-Domäne auf LC-Agenten.

**Schritte:**
1. `team/api`, `team/impl/domain`, `TeamStore` (JDBC/In-Memory), `TeamPack*`
   kopieren/migrieren.
2. `SessionGateway` durch eine Schnittstelle auf QOC-Sessions ersetzen
   (Team-Mitglied = QOC-Agent in eigener Session).
3. `TeamRouter` (DecisionModel + Heuristik), `TeamDiscussion` (max. 5 Turns,
   `[PASS]`, `[ASK_USER]`), `TeamDelegationService`, `TeamHiringService`
   (Policy, Denial-Memory) migrieren.
4. Optional LC-`DebatePlanner`/`Supervisor` als alternative Diskussionsstrategie.
5. Workflow-Nodes (`team_*`) an `GraphPlanner` anbinden.

**Tests:** Routing, Diskussionsgrenzen, Hiring-Policy, Multi-Tenant-Store,
Workflow-Node.

**Abnahme:** Ein Team antwortet, diskutiert begrenzt, delegiert und kann Mitglieder anwerben.

**Risiko:** L.

---

### B8 – MCP, A2A, Skills, RAG, Memory

**Ziel:** Die Peripherie.

**Schritte:**
1. MCP: LC-Client hinter QOC-Port **oder** internen MCP-Client migrieren;
   Tools in `ToolRegistry`, Permission/Bounding davor.
2. A2A: Client-Tool migrieren; Server optional später (Quarkus/HTTP).
3. Skills: `SkillCatalog`, Scanner, Parser, Ranking migrieren; LC-Skill-Tool-Scoping optional.
4. RAG: LC-RAG als Tool `knowledge_search` + Ingestion; Embedding-Adapter.
5. Memory: `MemoryStore`, `RetrievalService`, Consolidation migrieren;
   LC-Embedding als Backend.

**Tests:** MCP-Contract-Test, A2A-Roundtrip, Skill-Sichtbarkeit/Ranking,
RAG-Roundtrip, Memory-Retirement/asOf.

**Abnahme:** Alle optionalen Fähigkeiten sind opt-in und ohne sie läuft das System.

**Risiko:** M–L.

---

### B9 – HTTP/UI/Ops

**Ziel:** API und Betrieb.

**Schritte:**
1. REST/SSE-Endpunkte aus `quarkus` auf einen neuen `qoc-l4j-http`-Layer portieren
   (Sessions, Prompt, Events, Approvals, Fragen, Workflows, Team, Health).
2. Auth/Ownership aus QOC übernehmen.
3. Konfiguration (application.properties → eigenes Config-Modell).
4. Deployment (Docker, Health, Metriken).
5. UI-Anbindung (bestehende React-UI-Kontrakte prüfen).

**Tests:** API-Contract-Tests, SSE-Reconnect, Auth, Ownership.

**Abnahme:** Die UI kann Chat, Workflow und Team bedienen.

**Risiko:** L.

---

## 7. Test- und Qualitätsstrategie

| Ebene | Werkzeug | Regel |
|---|---|---|
| Core-Unit | JUnit 5, AssertJ | kopierte Tests bleiben |
| Port-Contract | JUnit + Testcontainers | jeder Port: In-Memory + SQL |
| Architektur | ArchUnit | Schichtregeln aus §2 |
| Brücke | Mockito + LC-Testmodelle | LC-Typen nur hier |
| Workflow | Graph-Fixtures | Semantik-Tests pro Node-Typ |
| Recovery | Crash-Simulation | Claim offen lassen → neuer Prozess → Resume |
| Coverage | JaCoCo | ≥ 80 % Instructions (QOC-Regel) |

**Test-Doubles:**
- `ScriptedChatModel` (LC-Testmodul) für deterministische Agenten.
- `InMemory*`-Stores aus QOC für schnelle Tests.
- `RecordingMetrics`/`NoOpMetrics` für Observability.
- `ScriptedHitlChannel` für HITL.

**Verifikation pro Phase:**

```bash
mvn -q test
mvn -q verify        # JaCoCo + ArchUnit
```

---

## 8. Risiken und Gegenmaßnahmen

| # | Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|---|
| R1 | LC-Agentic-API ist Beta (1.25.0-beta35) | Breaking Changes | Brücke isolieren (`qoc-l4j-agentic`), LC-API nur dort; Contract-Tests |
| R2 | Zwei Wahrheiten (Scope vs. Journal) | inkonsistente Resumes | B-P1: Journal gewinnt; Scope nur Checkpoint; Reconciliation-Test |
| R3 | `AgenticScope`-JSON-Allowlist | Deserialisierungsfehler/Security | Domain-Typen explizit registrieren; keine ungeprüften Klassen |
| R4 | Keine SQL-`AgenticScopeStore` in LC | Persistenz selbst bauen | Journal-Store-Brücke (§5.4) |
| R5 | LC hat keine Claims/Idempotenz | Doppelausführung | QOC-Claims + Idempotenz + Tool-Result-Cache |
| R6 | Workflow-Graph-Semantik komplex | Semantikverlust | Node-für-Node-Paritätstests gegen QOC |
| R7 | Team-Policy/Hiring komplex | Featureverlust | Domäne kopieren, nicht neu erfinden |
| R8 | Umfang | Dauer | B1–B6 als MVP; B7–B9 danach |
| R9 | Version/Quarkus-Kopplung | Build-Konflikt | LC-Version über BOM; kein Quarkus in Core |
| R10 | Copy ohne Herkunft | Lizenz-/Wartungsproblem | Header + NOTICE + Cluster-Dokumentation |

---

## 9. Aufwandsrahmen

Grobe Planungsschätzung (keine Messung; erfahrene Java-Entwickler, ein Team):

| Phase | Größe | Schätzung |
|---|---|---|
| B0 Fundament | S | 1–2 Personenwochen |
| B1 Durable Session | L | 4–6 |
| B2 Tools/Permissions | L | 4–6 |
| B3 HITL | M | 2–4 |
| B4 Kontext/Compaction | M | 3–5 |
| B5 Agentic-Brücke | L | 3–5 |
| B6 Workflow | XL | 8–12 |
| B7 Team | L | 4–6 |
| B8 MCP/A2A/Skills/RAG/Memory | L | 4–6 |
| B9 HTTP/UI/Ops | L | 4–6 |
| **Summe** | | **≈ 37–58 Personenwochen** |

**MVP (B0–B6):** ≈ 23–36 Personenwochen – Chat + durable Sessions + Tools +
Permissions + HITL + Kontext + Workflow.
**Vollbild (B0–B9):** ≈ 37–58 Personenwochen.

B2-Variante („LC als einzige Basis", ohne QOC-Code) wäre deutlich teurer, weil
Werttypen, SQL-Stores, Permission-Engine, HITL und Workflow-Semantik neu
erfunden werden müssten – realistisch das 1,5- bis 2-fache.

---

## 10. Definition of Done

Ein Weg-B-System ist fertig, wenn:

- [ ] Eine Session ausschließlich aus dem Journal wiederherstellbar ist (Crash-Test).
- [ ] Genau eine Execution pro Session läuft (Claim-Test mit zwei Prozessen).
- [ ] Kein Tool ohne Permission ausgeführt wird (Negativtest).
- [ ] Tool-Outputs gebounded und Volltexte nachladbar sind.
- [ ] HITL über Prozessgrenzen pausiert/resumiert.
- [ ] Overflow zu genau einer Compaction + Retry führt.
- [ ] Provider-Fehler typisiert und retryability-korrekt behandelt werden.
- [ ] Ein Graph-Workflow Sequenz, Verzweigung, Loop, Fork/Join, HITL und
      Subworkflow kann.
- [ ] Ein Team routet, diskutiert begrenzt, delegiert und hire-t.
- [ ] LC-Typen nur in `qoc-l4j-agentic` vorkommen (ArchUnit).
- [ ] JaCoCo ≥ 80 %, alle Contract-Tests grün.
- [ ] Kopierte Dateien haben Herkunftsvermerke; MIT- und Apache-2.0-Texte liegen bei.

---

## 11. Quellen

**QOC**
- `engine/src/main/java/de/augmentia/oc/engine/core/{json,model,contract,port,eval,event,error,pattern,shell}/`
- `engine/src/main/java/de/augmentia/oc/engine/adapter/{sql,sqlite,memory,fs,net,process,security,time,logging}/`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/{session,execution,claim,permission,hitl,compaction,context,skill,memory,guardrail,tool}/`
- `engine/src/main/resources/db/migration*/` (23 Migrationen, 25+ Tabellen)
- `engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/{model,validation,registry,runner,store,policy}/`
- `team/{api,impl,quarkus}/src/main/java/`
- `docs/spec/module-plan.md`, `docs/spec/java-packages.md`
- `docs/architecture/{core,orchestration,workflow,storage}.md`

**LangChain4j**
- `langchain4j-agentic/src/main/java/dev/langchain4j/agentic/planner/{Planner,Action,AgentInstance,InitPlanningContext,PlanningContext,AgenticService,PlannerBasedService}.java`
- `langchain4j-agentic/src/main/java/dev/langchain4j/agentic/scope/{AgenticScope,AgenticScopeStore,AgenticScopeSerializer}.java`
- `langchain4j/src/main/java/dev/langchain4j/service/tool/{ToolProvider,ToolProviderResult,ToolExecutor,ToolExecutionRound}.java`
- `langchain4j/src/main/java/dev/langchain4j/service/AiServices.java`
- `langchain4j-core/src/main/java/dev/langchain4j/model/chat/{ChatModel,StreamingChatModel}.java`
- `langchain4j-agentic-patterns/src/main/java/dev/langchain4j/agentic/patterns/`
- `docs/docs/tutorials/agents.md` (Recoverability, HITL, Patterns)
