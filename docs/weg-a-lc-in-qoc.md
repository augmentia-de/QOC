# Weg A – LangChain4j in QOC

> **Stand:** 2026-12-09
> **Ziel:** LangChain4j (LC) als AI-Schicht in QOC ausbauen, ohne QOCs durable Runtime,
> Permission-Engine, HITL, Compaction oder Bounding aufzugeben.
> **LC-Basis:** Clone von `github.com/langchain4j/langchain4j`, Commit `ddead6c`,
> Version `1.25.0-beta35-SNAPSHOT` (Clone `/tmp/opencode/langchain4j`).
> **QOC-Basis:** `/home/torsten/dev/my-projects/2oc/qoc`.
> **Pfadkonvention:** QOC-Pfade relativ zu `qoc/`, LC-Pfade relativ zum LC-Clone.
> **Leitregel:** Jedes Arbeitspaket ist opt-in, einzeln testbar und ohne LC im
> Engine-Core baubar.

---

## Inhaltsverzeichnis

1. [Zielbild und Leitprinzipien](#1-zielbild-und-leitprinzipien)
2. [Ausgangslage im Code](#2-ausgangslage-im-code)
3. [Zielarchitektur](#3-zielarchitektur)
4. [Arbeitspakete](#4-arbeitspakete)
   - A1 [Provider-Adapter härten und erweitern](#a1--provider-adapter-härten-und-erweitern)
   - A2 [Tool-Schema und Tool-Search](#a2--tool-schema-und-tool-search)
   - A3 [Guardrail-Brücke](#a3--guardrail-brücke)
   - A4 [RAG-Addon](#a4--rag-addon)
   - A5 [MCP-Protokoll-Upgrade](#a5--mcp-protokoll-upgrade)
   - A6 [A2A-Client verbessern](#a6--a2a-client-verbessern)
   - A7 [Agentic Patterns als Workflow-Nodes](#a7--agentic-patterns-als-workflow-nodes)
   - A8 [Declarative Agent-Konfiguration](#a8--declarative-agent-konfiguration)
   - A9 [Observability-Brücke](#a9--observability-brücke)
   - A10 [Decision-Model-Adapter](#a10--decision-model-adapter)
   - A11 [Skills: LC-Tool-Scoping ergänzen](#a11--skills-lc-tool-scoping-ergänzen)
   - A12 [Supervisor als QOC-Baustein](#a12--supervisor-als-qoc-baustein)
5. [Querschnitt](#5-querschnitt)
6. [Rollout und Abnahme](#6-rollout-und-abnahme)
7. [Anti-Patterns](#7-anti-patterns)
8. [Checkliste](#8-checkliste)
9. [Quellen](#9-quellen)

---

## 1. Zielbild und Leitprinzipien

Weg A verändert QOCs Architektur nicht. QOC bleibt die Runtime mit Journal,
Sessions, Claims, Permissions, HITL und Compaction. LangChain4j übernimmt das,
was es nachweislich besser kann: Provider-Transport, Tool-Serialisierung,
RAG-Bausteine, Guardrail-Komposition, MCP-Protokollbreite, Agentic-Patterns,
Declarative APIs, Decision Models und Observability.

**Leitprinzipien (verbindlich):**

| # | Prinzip | Konsequenz |
|---|---|---|
| A-P1 | **LC-Typen verlassen den Adapter nie.** | `ChatRequest`, `ToolSpecification`, `AiMessage`, `ChatMemory` enden an der Portgrenze. QOC-Verträge (`ProviderAdapter`, `ToolDefinition`, `ModelEvent`) bleiben die Sprache der Engine. |
| A-P2 | **Ports gehören dem Konsumenten.** | Ein neuer LC-basierter Baustein bekommt seinen Port im konsumierenden QOC-Modul, nicht im Adapter. |
| A-P3 | **Journal bleibt Wahrheit.** | LC-Memory oder `AgenticScope` dürfen nie eine zweite, nicht-durable Wahrheit werden. |
| A-P4 | **Keine AiServices-Tool-Autoausführung im produktiven Tool-Pfad.** | Tool-Ausführung läuft über `ToolRuntime` (Permission → Idempotenz → Ausführung → Bounding). LC `AiServices` nur dort, wo keine QOC-Tools ausgeführt werden (z. B. interne RAG-/Routing-Aufrufe). |
| A-P5 | **Jede Fähigkeit ist opt-in und ohne LC testbar.** | Engine-Tests laufen mit Scripted/NoOp-Adaptern; LC-Tests sitzen im Adaptermodul. |
| A-P6 | **Kein LC-Import in `engine`.** | ArchUnit-Regel: `engine` darf `dev.langchain4j..` nicht importieren; nur Adaptermodule dürfen das. |
| A-P7 | **Konfiguration statt Magie.** | Kein Spring/CDI-Scan im Adapter; Wiring explizit in `core/wiring` bzw. `EngineConfig`. |

---

## 2. Ausgangslage im Code

### 2.1 Heutige LC-Nutzung

| Ort | Inhalt |
|---|---|
| `quarkus/pom.xml` | `quarkus-langchain4j-bom`, `quarkus-langchain4j-openai` |
| `quarkus/src/main/java/de/augmentia/oc/engine/http/LangChain4jProviderAdapter.java` | 479 Zeilen: `ProviderAdapter` über `ChatModel`/`StreamingChatModel` |
| `quarkus/src/main/java/de/augmentia/oc/engine/http/ProviderProducer.java` | CDI-Auswahl `engine.provider.type=http|langchain4j` |
| `engine/pom.xml`, `engine/src/main/java` | **keine** LangChain4j-Abhängigkeit |
| `docs/guides/13-provider-langchain4j.md` | Integrationsleitfaden; nennt LC 1.19.3 via Quarkus LangChain4j 1.13.3 |

### 2.2 Was der Adapter heute leistet

- Mapping `ModelRequest` → `ChatRequest`:
  - `system()` → `SystemMessage`
  - `ModelMessage.User` → `UserMessage`
  - `ModelMessage.Assistant` → `AiMessage` mit Text und `ToolExecutionRequest`
  - `ModelMessage.ToolResult` → `ToolExecutionResultMessage`
  - `GenerationOptions` → `DefaultChatRequestParameters` (temperature, topP, maxOutputTokens, stopSequences)
  - `ToolDefinition` → `ToolSpecification` inkl. `JsonObjectSchema` und strict-Modus für `submit_result`
  - `Choice` → `ToolChoice.AUTO/NONE/REQUIRED`
- Streaming-Callbacks (`onPartialResponse`, `onPartialThinking`, `onCompleteToolCall`,
  `onCompleteResponse`, `onError`) → `ModelEvent`.
- Finish-Reason- und Token-Usage-Mapping.
- Heuristische Fehlerklassifikation über Nachrichtentext (`classify(Throwable)`).

### 2.3 Beobachtete Schwachstellen (Ausgangspunkt für A1)

1. **Fehlerklassifikation über Text** (`lower.contains("rate limit")` …) statt über
   typisierte LC-Exceptions.
2. **Tool-Call-IDs werden neu erzeugt** (`CallId.create()` + `originalToolCallIds`-Map);
   die Map ist instanzweit und wächst; sie muss pro Request/Stream begrenzt sein.
3. **`REQUEST_HEADERS` als `ThreadLocal`** – in virtuellen Threads/async nicht tragfähig:
   Header müssen durch den Request-Kontext wandern.
4. **Blockierendes `CountDownLatch`** im Streaming-Pfad; Timeout nur über den LC-Client.
5. **`callIndex`/`summary`** werden vom Interface angeboten, aber nicht genutzt.
6. **Kein Metadaten-Durchreichen** außer `modelName`.
7. **Keine Modality-/Vision-Unterstützung**, keine Cache-Header, kein `providerOptions`.
8. **Der Adapter liegt im `quarkus`-Modul**, obwohl er reines Java + LC ist –
   unnötige Kopplung an CDI/Quarkus.

---

## 3. Zielarchitektur

```text
qoc/
├── engine/                     (unverändert: reines Java, keine LC-Typen)
│   ├── core/                   Ports & Verträge
│   └── runtime/                Step, ToolRuntime, Session, Execution
├── engine-addons/
│   └── langchain4j/            NEU: LC-Adapter + Brücken (nur engine + LC)
│       ├── provider/           LangChain4jProviderAdapter
│       ├── tools/              ToolSpecification-Mapping, ToolSearch-Brücke
│       ├── guardrails/         Input/Output/Tool-Guardrail-Brücken
│       ├── rag/                RAG-Ports + LC-Implementierung
│       ├── mcp/                LC-MCP-Client hinter QOC-MCP-Port
│       ├── observability/      AgentListener/AiServiceListener → MetricsPort
│       └── decision/           LC DecisionModel → QOC DecisionModel
├── quarkus/                    Wiring/CDI/Config (kein Mapping mehr)
└── workflow-runner/            konsumiert Patterns über einen Port
```

**Regeln:**

- `engine-addons/langchain4j` hängt von `engine` und LC, aber nicht von Quarkus.
- `quarkus` hängt von `engine-addons/langchain4j` und verdrahtet nur.
- `workflow-runner` konsumiert einen Pattern-Port aus `engine`, nicht LC direkt.

---

## 4. Arbeitspakete

### A1 – Provider-Adapter härten und erweitern

**Ziel:** Ein robustes, testbares Provider-Adapter-Modul, das LC-Provider vollständig nutzt,
ohne QOCs Fehler-, Budget- und Compaction-Semantik zu verlieren.

**Ausgangslage:** `quarkus/.../http/LangChain4jProviderAdapter.java` (§2.2/§2.3).

**Design:**

| QOC | LC | Regel |
|---|---|---|
| `ModelRequest.system` | `SystemMessage` | unverändert |
| `ModelMessage.User` | `UserMessage` | Multimodalität später: `TextContent`/`ImageContent` |
| `ModelMessage.Assistant` | `AiMessage` | Tool-Calls mit **originaler** ID |
| `ModelMessage.ToolResult` | `ToolExecutionResultMessage` | `isError` aus `OutcomePayload` |
| `ModelEvent.*` | Handler-Callbacks | 1:1, inkl. Reasoning |
| `FailureKind.*` | LC-Exception-Typen | Mapping-Tabelle (§5.4) |
| `GenerationOptions` | `ChatRequestParameters` | inkl. `stopSequences`, `toolChoice` |
| `headers` | `customHeaders` pro Request | nicht `ThreadLocal` |

**Schritte:**

1. Adapter aus `quarkus` nach `engine-addons/langchain4j/provider` verschieben; Paket
   `de.augmentia.oc.engine.adapter.langchain4j.provider`. Quarkus verdrahtet nur noch.
2. `CallId`-Mapping pro Stream in einem lokalen Map halten und im `finally` verwerfen;
   besser: originale LC-ID als `CallId` verwenden, wenn QOC das zulässt
   (siehe `core/model/CallId.java` Validierung).
3. Header über den Request-Kontext übergeben (`InvocationContext`/eigener Parameter),
   nicht über `ThreadLocal`.
4. `classify(Throwable)` durch typisiertes Mapping ersetzen:
   `dev.langchain4j.exception.RateLimitException`/`AuthenticationException`/
   `InvalidRequestException`/`TimeoutException` (Klassen im LC-Exception-Paket prüfen) →
   QOC `FailureKind`. Unbekannte Exceptions → `ProviderInternal(Option.none())`.
5. Streaming ohne `CountDownLatch`-Deadlock: LC-Callback ist terminal (`onCompleteResponse`,
   `onError`); bei `InterruptedException` → `FailureKind.Timeout` und Interrupt-Flag erhalten.
6. `callIndex` für Multi-Call-Requests durchreichen (Provider-Telemetrie);
   `summary` an den `LlmTrace` hängen (§A9).
7. `providerOptions` → provider-spezifische Parameter (nur wenn LC-API es erlaubt,
   sonst dokumentiert ignorieren).
8. Modality-Mapping: `ModelContent.Image`/`Audio` auf LC-Content-Typen, sobald LC sie
   im `UserMessage` anbietet.
9. `FinishReason` vollständig mappen (inkl. `CONTENT_FILTER`, `LENGTH`, `TOOL_EXECUTION`) –
   ohne Verlust in `FinishReason.UNKNOWN`.
10. Cache-Header/Kosten: `CacheAffinity.headers(...)` an LC-Custom-Headers übergeben,
    sofern der Provider Cache unterstützt.

**Code-Skizze (Fehler-Mapping):**

```java
static FailureKind classify(Throwable error) {
    Throwable t = error == null ? null : (error.getCause() != null ? error.getCause() : error);
    if (t instanceof dev.langchain4j.exception.AuthenticationException)
        return new FailureKind.Authentication(Option.none());
    if (t instanceof dev.langchain4j.exception.RateLimitException)
        return new FailureKind.RateLimited(Option.none());
    if (t instanceof dev.langchain4j.exception.TimeoutException)
        return new FailureKind.Timeout();
    if (t instanceof dev.langchain4j.exception.InvalidRequestException ir) {
        // Nur wenn der Provider-Text sicher auf Overflow deutet; sonst OTHER.
        return new FailureKind.InvalidRequest(InvalidRequestClassification.OTHER);
    }
    return new FailureKind.ProviderInternal(Option.none());
}
```

**Tests:**

- Mapping-Unit-Tests: jede `ModelMessage`-Variante → LC-Typ → zurück.
- Tool-Call-ID-Erhalt: Request → LC → Response → `ModelEvent.ToolCallRequested` mit gleicher ID.
- Fehler-Mapping: typisierte Exceptions und Fallback.
- Streaming: Text-, Reasoning- und Tool-Deltas in Reihenfolge; Fehler mitten im Stream.
- Interrupt: Flag gesetzt, `FailureKind.Timeout` emittiert, kein Thread-Leak.
- Concurrent: 100 virtuelle Threads mit unterschiedlichen Headern (kein ThreadLocal-Leak).

**Risiken:** LC-API-Änderungen (Beta); Provider-Module haben unterschiedliche Exception-Typen.

**Definition of Done:** Adapter liegt außerhalb `quarkus`; alle Tests grün; `engine` hat
weiterhin 0 LC-Importe; `docs/guides/13-provider-langchain4j.md` aktualisiert.

---

### A2 – Tool-Schema und Tool-Search

**Ziel:** LC `ToolSpecification`/`JsonObjectSchema` für die Serialisierung nutzen und
LC `ToolSearchStrategy` als QOC-Port ergänzen.

**Ausgangslage:** `LangChain4jProviderAdapter.toToolSpecification(...)`, QOC
`ToolRegistry.snapshot(rules)`; QOC hat **kein** Tool-Search.

**Design:**

```java
// engine: neuer Port im konsumierenden Modul
package de.augmentia.oc.engine.core.port.runtime;

public interface ToolSearch {
    /** Liefert zusätzlich sichtbare Tool-Namen für den nächsten Request. */
    Set<ToolName> discover(ToolSearchQuery query, ToolSnapshot snapshot);
}
```

- Der Adapter implementiert `ToolSearch` über LC `ToolSearchStrategy`.
- Der Such-Tool-Aufruf selbst läuft als normales QOC-Tool durch `ToolRuntime`
  (Permission/ Bounding), nicht durch LC-AiServices.
- Ergebnisse werden in den Snapshot der nächsten Runde aufgenommen; der
  Snapshot bleibt pro Request eingefroren.

**Schritte:**
1. `ToolDefinition` → `ToolSpecification` zentral in `engine-addons/langchain4j/tools` (nicht im Provider).
2. `JsonSchema` → `JsonObjectSchema` für alle `Schema`-Varianten (heute im Adapter).
3. `ToolSearchStrategy`-Adapter (`Simple`, `Vector`, `DecisionModel`).
4. Permission-Filter: Suche darf nur Tools liefern, die `ToolRegistry.snapshot(rules)`
   erlaubt – **nach** der Suche erneut filtern.
5. Konfigurationsschlüssel: `engine.tool.search=none|simple|vector|decision`.

**Tests:** Schema-Roundtrip für jede `Schema`-Variante; Suche liefert nur erlaubte Tools;
Snapshot bleibt stabil; unbekanntes Tool → `ToolOutcome.Unavailable`.

**DoD:** Tool-Search ist opt-in; ohne LC-Strategie verhält sich QOC unverändert.

---

### A3 – Guardrail-Brücke

**Ziel:** LC Input-/Output-/Tool-Guardrails als QOC-Hooks nutzbar machen, ohne die
Permission-Reihenfolge zu verletzen.

**Ausgangslage:** QOC `Guardrail` (`beforeToolCall`/`afterToolCall`),
`GuardrailRegistry`, `GuardrailHooksAdapter`; LC `InputGuardrail`, `OutputGuardrail`,
`ToolInputGuardrail`, `ToolOutputGuardrail`.

**Design:**

- Ein `Guardrail`-Adapter um eine LC-Liste:
  `beforeToolCall` → `ToolInputGuardrail.validate(ToolInputGuardrailRequest)`,
  `afterToolCall` → `ToolOutputGuardrail.validate(ToolOutputGuardrailRequest)`
  (die LC-Executors übernehmen die Ketten-/Rewrite-Auswertung).
- Input-/Output-Guardrails (Modell-Ein-/Ausgabe) brauchen einen erweiterten QOC-Hook:
  `HookRegistry.beforeModelCall/afterModelCall` (existiert) – dort einhängen.
- Reihenfolge im Tool-Pfad bleibt:
  `beforeToolCall-Hook → Permission → Tool → afterToolCall-Hook → DataPolicy → Bounding`.
  Guardrails dürfen die Permission nicht umgehen oder vorwegnehmen.
- Rewrite-Semantik: LC kann Argumente umschreiben; das umgeschriebene Argument ist das,
  was ausgeführt wird, aber das Journal speichert den ursprünglichen Call plus die
  Guardrail-Entscheidung.

**Schritte:**
1. Adapterklassen in `engine-addons/langchain4j/guardrails`.
2. Bridge für `ToolInputGuardrailResult` (success/failure/fatal, rewritten args).
3. Bridge für `InputGuardrailResult` (successWith, failure, fatal) am Model-Call-Hook.
4. Konfiguration: `engine.guardrails.provider=internal|langchain4j`, Namen aus
   `GuardrailRegistry`.
5. YAML/PII-Guardrails aus `engine-addons/guardrails` bleiben unverändert.

**Tests:** Reihenfolge mit Mock-Permission (Guardrail darf nicht vor Permission laufen);
Rewrite wird ausgeführt, Original bleibt im Journal; fataler Fehler bricht den Turn ab;
Streaming-Guardrail.

**DoD:** Kein Guardrail kann ohne Permission einen Tool-Call auslösen.

---

### A4 – RAG-Addon

**Ziel:** Einen RAG-Stack als QOC-Addon, ohne die Engine-Core-Abhängigkeiten zu verletzen.

**Ausgangslage:** QOC hat keinen RAG-Stack (nur Memory-BM25 + Hashing-Embeddings).
LC hat Loader/Parser/Splitter/Embedding-Modelle/Stores/Retrieval-Augmentor.

**Design:**

```java
// engine: Ports
package de.augmentia.oc.engine.core.port.world;
public interface DocumentIngestion {
    String ingest(SourceRef source, Map<String, String> options);
}
public interface DocumentRetrieval {
    List<RetrievedChunk> retrieve(String query, int topK);
}
```

- LC-Implementierung in `engine-addons/langchain4j/rag` (Loader → Parser → Splitter →
  EmbeddingModel → EmbeddingStore → Retriever).
- Der RAG-Konsum im Agenten erfolgt über ein **Tool** `knowledge_search`
  (ToolRuntime: Permission, Bounding, Data Policy) – nicht durch automatische
  Message-Augmentation im Step-Loop.
- Optional: `RetrievalAugmentor` für interne LC-Agenten (Routing/Summary) erlaubt,
  aber nie im produktiven Tool-Pfad.

**Schritte:**
1. Ports + `RetrievedChunk`-Modell.
2. LC-Adapter mit konfigurierbarem Store (In-Memory für Tests, PGVector/Chroma als Addon).
3. Tool `knowledge_search` mit Input-Schema und Output-Bounding.
4. Ingestion-Kommando/CLI oder Admin-Endpoint.
5. Memory-Anbindung: `MemoryEmbeddingProvider` kann LC `EmbeddingModel` nutzen
   (Adapter im Addon, Port bleibt).

**Tests:** Ingestion → Retrieval Roundtrip mit In-Memory-Store; Bounding greift;
Permission für `knowledge_search`; Data Policy filtert Chunks.

**Risiken:** LC-Embedding-Modelle ziehen große Abhängigkeiten; Addon-Gate nötig.

**DoD:** RAG ist ein Addon, `engine` bleibt unberührt, ohne Addon läuft alles wie zuvor.

---

### A5 – MCP-Protokoll-Upgrade

**Ziel:** LC-MCP-Client für Protokollbreite nutzen, QOC-Tool-Registrierung/Permission behalten.

**Ausgangslage:** QOC `runtime/tool/mcp` (17 Klassen: stdio, JSON-RPC, Discovery,
Registrar, Resources, OAuth, Auth-Status, Server-Manager); LC `langchain4j-mcp`
(Tools, Resources, Prompts, Subscriptions, Roots, Logging, Progress, WebSocket,
Streamable HTTP, Listener).

**Design:**

- QOC-Port `McpConnection` (start/tools/resources/prompts/read/subscribe/close).
- LC-Adapter implementiert ihn.
- `McpRegistrar` registriert Tools weiterhin in `ToolRegistry`; Permission/Bounding
  bleiben im QOC-Pfad.
- Zwei Backends: `engine.mcp.client=internal|langchain4j`.
- OAuth/Auth-Status bleibt QOC (oder LC-Header-Supplier + QOC-CredentialStore).

**Schritte:**
1. Port extrahieren (`McpConnection`, `McpToolSpec`, `McpResource`, `McpPrompt`).
2. LC-Adapter in `engine-addons/langchain4j/mcp`.
3. Server-Manager bleibt QOC; Adapter pro Server.
4. Subscription-/Resource-Events in QOC-Events übersetzen (optional Journal-Event).
5. Auth: LC `McpHeadersSupplier` an QOC-CredentialStore anbinden.

**Tests:** stdio-Server-Fixture (LC Testserver), Tool-Liste, Resource-Read, Auth-Header,
Reconnect, Permission-Filter.

**DoD:** Beide Backends erfüllen denselben Contract-Test.

---

### A6 – A2A-Client verbessern

**Ziel:** LC-A2A-Client-Konzepte (Multi-Turn, Tenant, Streaming) im QOC-A2A-Tool nutzen;
QOC-Server bleibt.

**Ausgangslage:** QOC `runtime/tool/a2a` (A2ATool, Provider, Egress, AgentCardCache),
Server in `quarkus/.../http/a2a`; LC `langchain4j-agentic-a2a` (Client).

**Schritte:**
1. A2A-Tool um `contextId`/`taskId` für Multi-Turn erweitern.
2. Streaming-Listener-Events in QOC-`ModelEvent`/`ToolOutcome` übersetzen.
3. Tenant/Header aus QOC-CredentialStore.
4. Server unverändert; Ownership/Auth bleibt QOC.
5. Contract-Tests gegen einen lokalen A2A-Testserver.

**DoD:** Multi-Turn-Konversation mit Task-Fortsetzung funktioniert; Server-Tests unverändert.

---

### A7 – Agentic Patterns als Workflow-Nodes

**Ziel:** LC-Patterns (Voting, Debate, Blackboard, P2P, GOAP, BDI, Decision Router,
Cascade, Scheduler) als QOC-Workflow-Node-Typen verfügbar machen.

**Ausgangslage:** QOC Workflow-Runner (Node-Registry, Dispatcher), LC
`langchain4j-agentic-patterns`.

**Design:**

- Port im Workflow-Runner: `AgenticPattern` mit `PatternRequest(List<AgentRef>, input)`.
- LC-Adapter baut aus dem Pattern einen LC-Agenten/Planner und ruft ihn auf.
- QOC-Budget/Fingerprint-Gate bleibt **vor** jedem Pattern-Aufruf.
- Pattern-Agenten sind QOC-Agenten (Kind-Sessions) – nicht LC-Subagenten mit eigener
  in-memory Scope-Wahrheit.

**Schritte:**
1. `PatternPort` + `PatternDescriptor` (Name, Inputs, Outputs).
2. LC-Adapter pro Pattern (Voting zuerst – kleinster Nutzen/Risiko).
3. Node-Typen `pattern_voting`, `pattern_debate`, … registrieren.
4. Mapping `AgenticScope` → QOC-Node-Output; Scope wird nach dem Node verworfen.
5. Budget zählt Subagent-Invocations.

**Tests:** je Pattern ein deterministischer Test mit Scripted-Agenten; Budget-Abbruch;
Resume nach HITL im Pattern.

**DoD:** Patterns sind Nodes, aber die Run-Wahrheit bleibt das QOC-Journal.

---

### A8 – Declarative Agent-Konfiguration

**Ziel:** LC-Annotationsstil als alternative Agent-Definition prüfen – nicht als Pflicht.

**Ausgangslage:** QOC Agent-Profile aus Markdown/JSON/Settings (`runtime/context/AgentProfile`).

**Design:**
- Ein `AgentDefinitionSource`-Port: Markdown/JSON (heute) + optional
  LC-Annotationen (`@Agent`, `@SequenceAgent`, …).
- Die Annotation erzeugt ein `AgentProfile` – nicht umgekehrt.
- Kein automatischer Klassen-Scan; Registrierung explizit.

**Schritte:**
1. `AgentDefinitionSource` portieren.
2. LC-Adapter liest annotierte Interfaces über `AgenticServices`-Metadaten.
3. Mapping: `@Agent(name, description, outputKey)` → `AgentProfile`.
4. Konfliktregel: Markdown/Settings gewinnt, Annotation ist Fallback.

**Tests:** Annotation → Profil; Konfliktfälle; unbekannte Attribute.

**DoD:** Bestehende Agent-Konfigurationen verhalten sich unverändert.

---

### A9 – Observability-Brücke

**Ziel:** LC-Listener-Events in QOC-Metrics und Live-Events übersetzen.

**Ausgangslage:** QOC `MetricsPort`, `CorrelationContext`, SSE, `LlmTrace`;
LC `ChatModelListener`, `AiServiceListener`, `AgentListener`.

**Design:**

```java
public final class ListenerMetricsBridge implements dev.langchain4j.observability.api.listener.AiServiceListener<AiServiceStartedEvent> {
    private final MetricsPort metrics;
    private final CorrelationContext correlation;
    // onEvent(...) -> metrics.counter("llm.calls", tags)
}
```

- Ein Listener pro Event-Klasse; registriert nur im LC-Adaptermodul.
- Token-Usage/Finish-Reason kommen aus dem Provider-Adapter; Listener liefert
  Latenz, Fehler, Tool-Round-Timing.
- `AgentListener.onPlannerModelResponse` für Supervisor/Planner-Kosten.

**Schritte:**
1. Bridge-Klassen + Mapping-Tabelle Event → Metric.
2. Korrelation: Session-ID/Turn-ID aus QOC-Kontext in LC `InvocationContext`-Attribute.
3. `LlmTrace` um LC-Request-ID ergänzen.
4. Micrometer nur im Quarkus-Modul verdrahten.

**Tests:** Fake-Metrics zeichnet Events auf; Fehler-Event; keine Doppelzählung.

**DoD:** Ohne LC-Listener bleibt QOC-Observability unverändert.

---

### A10 – Decision-Model-Adapter

**Ziel:** LC `DecisionModel` als QOC-`DecisionModel`-Port.

**Ausgangslage:** QOC `core/port/runtime/DecisionModel`, `TypeSafeDecisionAdapter`,
`NoOpDecisionModel`; LC `dev.langchain4j.model.decision.DecisionModel`.

**Schritte:**
1. Mapping QOC `DecisionRequest` → LC `DecisionRequest` (Typen: yes/no, choice, scale).
2. Mapping LC `DecisionResponse` → QOC `DecisionResult`.
3. Konfiguration `engine.decision.provider=noop|langchain4j|typesafe`.
4. Nutzung: Permission-Risiko, Prompt-Relation, Team-Routing.

**Tests:** Alle Decision-Typen; Timeout; nicht verfügbares Modell → fail-open
(gleiches Verhalten wie heute).

**DoD:** Kein QOC-Entscheidungspfad ändert sich ohne explizite Konfiguration.

---

### A11 – Skills: LC-Tool-Scoping ergänzen

**Ziel:** LC-Skill-Scoping (skill-scoped Tools, Tool-/Shell-Mode) mit QOCs
Sichtbarkeit/Ranking kombinieren.

**Ausgangslage:** QOC `SkillCatalog` (Allow/Deny/Wildcard, `max`, BM25, `listed(rules)`),
`SkillTool`, `SkillAuthorizer`; LC `langchain4j-skills` (ActivateSkillTool,
ReadResourceTool, Tool-Mode/Shell-Mode, Classpath/FileSystem-Loader).

**Design:**
- QOC bleibt Eigentümer der Auswahl (`SkillSelection`: none/fixed/top-k/all,
  `listed(rules)`).
- LC übernimmt das Laden (Classpath/FS) und das Tool-Scoping der aktivierten Skill.
- Port `SkillSource` (list/get/resources) mit QOC- und LC-Implementierung.

**Schritte:**
1. `SkillSource`-Port.
2. LC-Loader-Adapter.
3. Aktivierte Skill-Tools in den QOC-`ToolRegistry`-Snapshot der nächsten Runde aufnehmen
   (nicht rückwirkend in laufende Requests).
4. Shell-Mode als experimentelles Addon, nur mit Permission.

**Tests:** Sichtbarkeit, Ranking, Tool-Scoping, Deaktivierung.

**DoD:** Skill-Aktivierung bleibt permission-gefiltert.

---

### A12 – Supervisor als QOC-Baustein

**Ziel:** LC `SupervisorPlanner`-Idee als QOC-Tool/Workflow-Node anbieten – auf QOC-Sessions.

**Ausgangslage:** LC Supervisor (ChatModel wählt Subagenten, `SupervisorContextStrategy`,
`SupervisorResponseStrategy`, maxAgentsInvocations); QOC Team-Router/Subagenten.

**Design:**
- Supervisor ist ein QOC-Node/Tool, das einen Plan über verfügbare Agenten erzeugt
  (DecisionModel oder ChatModel) und jeden Schritt als Subagent-Session ausführt.
- Kein LC-`AgenticScope` als Wahrheit; Plan und Schritte liegen im Journal.
- Max-Agent-Invocations = Budget des Workflow-Node.

**Schritte:**
1. `SupervisorPort` mit `next(plan, state) -> AgentId`.
2. LC-Adapter (ChatModel-Prompt) oder QOC DecisionModel.
3. Ausführung als Subagent-Tool; Ergebnis in den Node-Output.
4. Loop-Abbruch über Budget/Fingerprint.

**Tests:** deterministischer Plan mit Scripted-Model; Budget-Abbruch; HITL dazwischen.

**DoD:** Supervisor ist ein Node, keine neue Runtime.

---

## 5. Querschnitt

### 5.1 Dependency Management

- LC-Version ausschließlich über die Quarkus-Platform-BOM in `quarkus/pom.xml`.
- `engine-addons/langchain4j` importiert dieselbe BOM; keine freien Versionsnummern.
- Maven Enforcer (neu konfigurieren) im `engine`-Modul: `bannedDependencies` auf `dev.langchain4j:*`.
- Kein LC-Modul im `engine`-Testclasspath, das nicht über das Addon kommt.
- Upgrade-Prozess: LC-Release → Quarkus-BOM-Update → `mvn -pl engine-addons/langchain4j verify`.

### 5.2 ArchUnit-Regeln

```java
@ArchTest
static final ArchRule engine_has_no_langchain4j =
    noClasses().that().resideInAPackage("de.augmentia.oc.engine..")
        .should().dependOnClassesThat().resideInAnyPackage("dev.langchain4j..");

@ArchTest
static final ArchRule lc_types_stay_in_adapter =
    noClasses().that().resideOutsideOfPackages("de.augmentia.oc.engine.adapter.langchain4j..")
        .should().dependOnClassesThat().resideInAnyPackage("dev.langchain4j..");

@ArchTest
static final ArchRule adapters_are_used_only_by_wiring =
    noClasses().that().resideOutsideOfPackages("de.augmentia.oc.engine.adapter..",
            "de.augmentia.oc.engine.http..")
        .should().dependOnClassesThat().resideInAPackage("de.augmentia.oc.engine.adapter..");
```

### 5.3 Teststrategie

| Ebene | Ort | Inhalt |
|---|---|---|
| Unit | `engine-addons/langchain4j/src/test` | Mapping, Fehler, Schema-Roundtrips |
| Contract | `engine/src/test` + Addon | Port-Contract-Tests für beide Backends |
| Integration | `quarkus/src/test` | CDI-Wiring, echter LC-Provider (mock server) |
| Engine | `engine/src/test` | unverändert; LC-frei |

Test-Doubles: `ScriptedChatModel` (LC-Testmodul), Mockito für LC-Interfaces,
Fake-`MetricsPort`, In-Memory-Stores.

### 5.4 Fehler-Mapping-Tabelle (LC → QOC)

| LC-Exception (typisiert prüfen) | QOC `FailureKind` | Retry? |
|---|---|---|
| Authentication/Authorization | `Authentication` | nein |
| Rate limit | `RateLimited(retryAfter)` | ja |
| Quota/Billing | `QuotaExceeded` | nein |
| Content filter/moderation | `ContentPolicy` | nein |
| Invalid request + Overflow-Hinweis | `InvalidRequest(CONTEXT_OVERFLOW)` | Compaction |
| Invalid request (sonst) | `InvalidRequest(OTHER)` | nein |
| Timeout | `Timeout` | ja |
| Transport/IO | `Transport(delivery, operation)` | abhängig von Delivery |
| Unbekannt | `ProviderInternal(Option.none())` | ja |

Die Abbildung ist **geschlossen**: Unbekanntes ist nie retrybar, außer es ist
`ProviderInternal` (konservativ).

### 5.5 Konfigurationsschlüssel (Vorschlag)

```properties
engine.provider.type=http|langchain4j
engine.tool.search=none|simple|vector|decision
engine.guardrails.provider=internal|langchain4j
engine.rag.enabled=false
engine.mcp.client=internal|langchain4j
engine.decision.provider=noop|langchain4j|typesafe
engine.a2a.client=internal|langchain4j
```

Jeder Schlüssel: Default = bisheriges Verhalten; unbekannter Wert → Startfehler
(fail fast), nicht stiller Fallback.

### 5.6 Security

- Permission läuft **immer** vor LC-Tool-Ausführung.
- Guardrails dürfen Permission nicht ersetzen.
- Kein Secret/API-Key in Logs (`LlmTrace` redigiert Header).
- MCP/A2A-Auth über QOC-CredentialStore, nicht über statische Header im Code.
- LC-Deserialisierung (AgenticScope) nur mit Allowlist – RAG/Scope-Typen explizit registrieren.

### 5.7 Versionierung und Dokumentation

- `docs/guides/13-provider-langchain4j.md` ist die lebende Integrationsanleitung.
- Jedes Arbeitspaket aktualisiert: Status, Konfiguration, Ports, Tests.
- `docs/meta/STATUS.md`/`FEATURES.md` nur bei tatsächlich implementierten Features.
- Nach Doku-Änderungen: `node docs/tools/check-docs.mjs`.

---

## 6. Rollout und Abnahme

| Meilenstein | Pakete | Abnahme |
|---|---|---|
| A-M1 (Fundament) | A1, A9 | Adapter außerhalb Quarkus; Fehler-Mapping; Metrics-Bridge; `mvn -pl engine-addons/langchain4j,quarkus verify` |
| A-M2 (Sicherheit) | A3, A10 | Guardrail-Reihenfolge getestet; Decision-Adapter fail-open |
| A-M3 (Tools) | A2, A11, A5 | Tool-Search opt-in; Skills gescoped; MCP-Contract-Tests |
| A-M4 (Wissen) | A4, A6 | RAG-Addon; A2A-Multi-Turn |
| A-M5 (Agentic) | A7, A12, A8 | Patterns als Nodes; Supervisor-Node; Declarative optional |

**Verifikation nach jedem Meilenstein:**

```bash
cd qoc
mvn -q -pl engine,engine-addons/langchain4j,quarkus test
mvn -q -pl engine,engine-addons/langchain4j,quarkus verify
./run/ci.sh
```

(Die genaue Modulliste beim Anlegen des Addons im Parent-POM ergänzen.)

---

## 7. Anti-Patterns

1. **AiServices für produktive Tool-Ausführung** – umgeht `ToolRuntime`.
2. **`ChatMemory` als Session-Wahrheit** – zweite, nicht-durable Wahrheit.
3. **LC-Typen in Engine-Ports** – bricht A-P1/A-P6.
4. **AgenticScope persistieren und parallel Journal führen** – zwei Wahrheiten.
5. **`ThreadLocal` für Request-Kontext** – bricht bei virtuellen Threads.
6. **Retry über Nachrichtentext** – instabil; typisierte Fehler nutzen.
7. **LC-Provider direkt in Engine-Tests** – langsam und netzwerkabhängig.
8. **Feature ohne Konfigurationsschalter** – Weg A ist opt-in.

---

## 8. Checkliste

- [ ] A1: Adapter in `engine-addons/langchain4j`, Quarkus nur Wiring
- [ ] A1: typisiertes Fehler-Mapping, keine Text-Heuristik
- [ ] A1: kein `ThreadLocal`, kein `CountDownLatch`-Deadlock
- [ ] A2: Tool-Schema zentral, Tool-Search opt-in, Permission-Filter
- [ ] A3: Guardrail-Reihenfolge getestet (Permission vor Tool)
- [ ] A4: RAG als Addon + Tool, Engine unberührt
- [ ] A5: MCP-Port + zwei Backends, Auth über CredentialStore
- [ ] A6: A2A Multi-Turn, Server unverändert
- [ ] A7: Patterns als Nodes, Scope nach Node verworfen
- [ ] A8: Annotation → AgentProfile, keine Pflicht
- [ ] A9: Listener → MetricsPort, Korrelation
- [ ] A10: Decision-Adapter fail-open
- [ ] A11: Skill-Sichtbarkeit bleibt bei QOC
- [ ] A12: Supervisor als Node, Budget/Fingerprint
- [ ] ArchUnit: `engine` ohne `dev.langchain4j..`
- [ ] Jedes Paket ohne LC-Konfiguration rückwärtskompatibel
- [ ] Docs aktualisiert und `check-docs.mjs` grün

---

## 9. Quellen

**QOC**
- `quarkus/src/main/java/de/augmentia/oc/engine/http/LangChain4jProviderAdapter.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/ProviderProducer.java`
- `engine/src/main/java/de/augmentia/oc/engine/core/contract/provider/ProviderAdapter.java`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/runtime/ToolRuntime.java`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/registry/ToolRegistry.java`
- `engine/src/main/java/de/augmentia/oc/engine/core/eval/ProviderClassifier.java`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/guardrail/*`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/mcp/*`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/a2a/*`
- `engine/src/main/java/de/augmentia/oc/engine/runtime/skill/*`
- `docs/guides/13-provider-langchain4j.md`

**LangChain4j**
- `langchain4j-core/src/main/java/dev/langchain4j/model/chat/ChatModel.java`
- `langchain4j-core/src/main/java/dev/langchain4j/model/chat/StreamingChatModel.java`
- `langchain4j/src/main/java/dev/langchain4j/service/AiServices.java`
- `langchain4j/src/main/java/dev/langchain4j/service/tool/ToolProvider.java`
- `langchain4j/src/main/java/dev/langchain4j/service/tool/ToolExecutionRound.java`
- `langchain4j-core/src/main/java/dev/langchain4j/guardrail/*`
- `langchain4j-mcp/src/main/java/dev/langchain4j/mcp/client/*`
- `langchain4j-skills/src/main/java/dev/langchain4j/skills/*`
- `langchain4j-agentic/src/main/java/dev/langchain4j/agentic/*`
- `langchain4j-agentic-patterns/src/main/java/dev/langchain4j/agentic/patterns/*`
