# 13 – LangChain4j-Addon: Architektur vorher/nachher

> **Stand:** 2026-12-10
> **Basis:** `docs/weg-a-lc-in-qoc.md` (Weg A) und der umgesetzte
> Migrationsplan `docs/plans/active/langchain4j-harness-migration.md`.
> **Leitregel:** QOC bleibt die Runtime (Journal, Sessions, Claims,
> Permissions, HITL, Compaction, Bounding); LangChain4j liefert nur die
> AI-Schicht hinter QOC-Ports.

## Vorher

LangChain4j war ausschließlich als Quarkus-Extension vorhanden; der einzige
LC-Code – der Provider-Adapter samt Tool-Schema-Mapping – lag direkt im
`quarkus`-Modul unter `de.augmentia.oc.engine.http`. Alle übrigen
AI-nahen Fähigkeiten (Guardrails, MCP, A2A, Decision, Skills) waren
QOC-eigene Implementierungen ohne LC-Bezug.

```mermaid
flowchart TB
    subgraph ENGINE["engine – reines Java"]
        PA["ProviderAdapter (Port)"]
        CONTRACTS["ModelRequest · ModelEvent · FailureKind<br/>ToolDefinition · Schema · ToolSnapshot"]
        RUNTIME["ContextBuilder · ToolRuntime · Step · Journal<br/>Permission · Compaction · Skills · Guardrails (intern)"]
        MCP_I["MCP-Client (intern, stdio/HTTP/OAuth)"]
        A2A_I["A2A-Tool (a2a-java-sdk)"]
        DEC_I["DecisionModel: TypeSafe / NoOp"]
    end
    subgraph QUARKUS["quarkus – CDI/HTTP-Wiring"]
        LCA["LangChain4jProviderAdapter<br/>(engine.http, ~479 Zeilen)<br/>Mapping + Tool-Schemas + Fehler-Heuristik"]
        PP["ProviderProducer<br/>engine.provider.type=http|langchain4j"]
        HTTPA["HttpProviderAdapter<br/>(engine.runtime, Referenz/Fallback)"]
        REST["REST/SSE · HITL · MCP-Routen · A2A-Server"]
    end
    LC["LangChain4j 1.19.3<br/>(quarkus-langchain4j-openai)"]
    ENGINE --> QUARKUS
    PP --> LCA
    PP --> HTTPA
    LCA --> LC
```

Kennzeichen vorher:

- LC-Typen (`ChatRequest`, `ToolSpecification`, `AiMessage`) wurden im
  Quarkus-Modul verarbeitet – die Portgrenze war nur informell.
- Fehlerklassifikation über Nachrichtentext (Heuristik).
- Header pro Request über `ThreadLocal`; Streaming über `CountDownLatch`.
- Kein Tool-Search, kein RAG, kein LC-Backend für MCP, kein Muster-/Supervisor-Port.

## Nachher

Ein eigenes, Quarkus-freies Adaptermodul `engine-addons/langchain4j` bündelt
alle LC-Brücken. Das `engine`-Modul besitzt weiterhin alle Ports und
Verträge; `quarkus` verdrahtet nur noch, `workflow-runner` konsumiert
Pattern-/Supervisor-Ports aus `engine`.

```mermaid
flowchart TB
    subgraph ENGINE["engine – reines Java, kein LC-Import (ArchUnit)"]
        PA["ProviderAdapter (Port)"]
        PORTS["Neue Ports/Verträge<br/>ToolSearch · DocumentIngestion/Retrieval<br/>SkillSource · SkillToolScope<br/>AgenticPattern · AgentDefinitionSource · Supervisor<br/>McpClient(Factory/Prompt/ResourceUpdate)"]
        RUNTIME["ContextBuilder · ToolRuntime · Step · Journal<br/>Permission · Compaction · HITL · Bounding"]
    end
    subgraph ADDON["engine-addons/langchain4j – LC-Adapter, kein Quarkus"]
        PROV["provider<br/>LangChain4jProviderAdapter<br/>FailureClassifier · EventStream · ToolCallIdMapping"]
        TOOLS["tools<br/>ToolSpecifications · LangChain4jToolSearch"]
        GUARD["guardrails<br/>LangChain4jModelGuardrails"]
        RAG["rag<br/>LangChain4jRag · KnowledgeSearchTool"]
        MCPLC["mcp<br/>LangChain4jMcpClient(Factory)"]
        DECLC["decision<br/>LangChain4jDecisionModel"]
        OBS["observability<br/>ListenerMetricsBridge · AiServiceMetricsListener"]
        SKILLS["skills<br/>LangChain4jSkillSource/Tools"]
        PAT["patterns · agentic · supervisor<br/>Voting · AgentDefinitions · Supervisor"]
        MEM["memory<br/>LangChain4jMemoryEmbedding"]
    end
    subgraph QUARKUS["quarkus – nur Wiring/CDI/HTTP"]
        PP["ProviderProducer"]
        WIRE["RagSupport/RagToolContributor · ObservabilityBeans<br/>KnowledgeResource · McpRegistry<br/>DecisionPortContributor · LangChain4jNodeContributor"]
        HTTPA["HttpProviderAdapter<br/>(Referenz/Fallback)"]
        REST["REST/SSE · HITL · MCP-Routen · A2A-Server"]
    end
    subgraph RUNNER["workflow-runner"]
        NODES["pattern_voting-Node · supervisor-Node<br/>(konsumieren engine-Ports)"]
    end
    LC["LangChain4j 1.19.3<br/>Version nur über die Quarkus-Platform-BOM"]
    ADDON --> ENGINE
    QUARKUS --> ADDON
    RUNNER --> ENGINE
    ADDON --> LC
```

## Was wanderte wohin

| Bereich | Vorher | Nachher |
|---|---|---|
| Provider-Mapping | `quarkus/.../http/LangChain4jProviderAdapter` | `engine-addons/langchain4j` `adapter.langchain4j.provider` |
| Tool-Schema | im Provider-Adapter | `adapter.langchain4j.tools.ToolSpecifications` (inkl. Rück-Mapping) |
| Fehler-Mapping | Text-Heuristik (`contains("rate limit")`) | typisierte LC-/JDK-Exceptions → `FailureKind` |
| Call-IDs | unbeschränkte Map | begrenzte LRU (Default 10 000) |
| Request-Header | `ThreadLocal` | kein ThreadLocal; statische Header am Modell, per-Request-Header dokumentiert begrenzt |
| Streaming | `CountDownLatch` | Queue-Bridge mit Inaktivitäts-Timeout und Interrupt-Erhalt |
| Guardrails | QOC-intern | QOC-intern + optional LC Model-Call-Hooks |
| MCP | QOC-intern | QOC-intern + optional LC-Backend (`engine.mcp.client`) |
| A2A | a2a-java-sdk | unverändert; Multi-Turn-IDs und Turn-Metadaten ergänzt |
| Decision | TypeSafe/NoOp | zusätzlich LC `ChatModel` (`engine.decision.provider`) |
| Skills | QOC-eigene Auswahl | QOC-Auswahl + LC-Loader/Tool-Scoping |
| RAG | nicht vorhanden | opt-in Addon + `knowledge_search` |
| Observability | LlmTrace/SSE | zusätzlich LC-Listener → `MetricsPort` |
| Patterns/Supervisor/Declarative | nicht vorhanden | engine-Ports + LC-Slices + Workflow-Nodes |
| Architekturregel | – | ArchUnit `engineHasNoLangChain4j` (A-P6) |

## Grenzen der gepinnten LangChain4j-Version (1.19.3)

- Keine Tool-Input/Output-Guardrails → Tool-Pfad bleibt vollständig QOC.
- Kein LC `DecisionModel` → Decision läuft über einen stricten `ChatModel`-Prompt.
- Kein `@Agent`-Annotationstyp → `@SequenceAgent`/`@ParallelAgent` auf Methoden.
- Keine `decision`-Tool-Search-Strategie → `none|simple|vector`, `decision` bricht
  explizit mit Startfehler ab.
- Per-Request-Header sind an ein bereits gebautes LC-Modell nicht anhängbar.

Siehe auch [`../../guides/13-provider-langchain4j.md`](../../guides/13-provider-langchain4j.md).
