# Umsetzungsstand: Weg A und Weg B

> **Stand:** 2026-12-10
> **Quellen:** `docs/weg-a-lc-in-qoc.md`, `docs/weg-b-qoc-auf-lc.md`
> **Detailplan Weg A:** `docs/plans/active/langchain4j-harness-migration.md`
> **Integrationsleitfaden:** `docs/guides/13-provider-langchain4j.md`
> **Architekturdiagramme vorher/nachher:** `docs/architecture/diagrams/13-langchain4j-addon.md`

## Kurzfassung

- **Weg A (B3) ist umgesetzt.** LangChain4j ist die AI-Schicht hinter
  QOC-Ports; die durable Runtime (Journal, Sessions, Claims, Permissions,
  HITL, Compaction, Bounding) bleibt QOC.
- **Weg B im Sinne von B1/B2 ist nicht umgesetzt.** Das Dokument selbst
  ordnet seine Variante **B3 als „Weg A"** ein
  (`docs/weg-b-qoc-auf-lc.md` §1). B1 (QOC-Core kopiert, LC als Orchestrator)
  und B2 (alles auf LC-SPIs) würden das Laufzeitmodell ersetzen – bewusst
  nicht verfolgt.

## Weg A – Arbeitspakete

| Paket | Status | Umsetzung |
|---|---|---|
| A1 Provider-Adapter | ✅ | Eigenes Modul `engine-addons/langchain4j`; `LangChain4jProviderAdapter` mit typisiertem Fehler-Mapping, bounded Call-ID-Mapping, kein `ThreadLocal`/`CountDownLatch`, `callIndex`/`summary`, Media-Mapping, `LlmTrace` |
| A2 Tool-Schema/Tool-Search | ✅ | `ToolSpecifications` (beidseitig), `ToolSearch`-Port, LC Simple/Vector, `engine.tool.search`, Permission-Re-Filter |
| A3 Guardrail-Brücke | ✅ (LC-Limit) | `LangChain4jModelGuardrails` an Model-Call-Hooks, `engine.guardrails.provider`; Tool-Guardrails existieren in LC 1.19.3 nicht |
| A4 RAG-Addon | ✅ | `DocumentIngestion/Retrieval`-Ports, `LangChain4jRag`, `knowledge_search`, `/api/knowledge/*`, `engine.rag.*`, Memory-Embedding über LC |
| A5 MCP-Upgrade | ✅ (Teil) | `McpClient`-Port erweitert (Prompts/Subscribe/Close), `McpClientFactory`, `LangChain4jMcpClient(Factory)`, `engine.mcp.client`; Subscription-Events → Live-Event-Bus |
| A6 A2A-Client | ✅ | Multi-Turn (`context_id`/`task_id`), Turn-Metadaten, Bearer-Fallback aus Credential-Store; Server unverändert |
| A7 Agentic Patterns | ✅ | `AgenticPattern`-Port, LC-Voting, `pattern_voting`-Node inkl. Budget-Summierung und HITL-Pause |
| A8 Declarative Agents | ✅ | `AgentDefinitionSource`, LC `@SequenceAgent`/`@ParallelAgent`, `AgentDefinitionProfiles` (Konfiguration gewinnt) |
| A9 Observability | ✅ | `ListenerMetricsBridge`, `AiServiceMetricsListener`, Korrelation über Attribute, `LlmTrace` im LC-Adapter |
| A10 Decision-Adapter | ✅ (LC-Limit) | `LangChain4jDecisionModel` über `ChatModel` (LC 1.19.3 hat kein `DecisionModel`), `engine.decision.provider`, fail-open |
| A11 Skills | ✅ | `SkillSource`-Port, LC-Loader, `LangChain4jSkillTools`, `SkillToolScope` (nächster Snapshot) |
| A12 Supervisor | ✅ | `Supervisor`-Port, LC-Planner, `supervisor`-Node mit Budget- und Fingerprint-Abbruch |

**Verifikation Weg A:** `./run/ci.sh` grün (Maven verify aller Module inkl.
JaCoCo/ArchUnit, Docs, Test-Inventar, Frontend 32/32, UI-E2E 20/20,
DB-Smoke, Coverage 0.8036, Catch-Guardrail); API-E2E-Sequenz gegen einen Host
10/10; Native-Build (Mandrel/Docker) + Native-Smoke-Test erfolgreich;
UI-E2E-Suite unter `run/e2e/playwright` 47 passed (2 Live-Tests skipped),
Live-Suite gegen echtes LLM 2/2.

## Weg B – Phasen

Weg B beschreibt in §6 einen eigenen Phasenplan B0–B9 für ein QOC-artiges
System auf LC-Basis (`qoc-l4j-*`-Module). Keine dieser Phasen ist umgesetzt.

| Phase | Inhalt (Weg B §6) | Status |
|---|---|---|
| B0 | Fundament (Werttypen, Contracts, Ports) | ❌ nicht umgesetzt – QOC-Kern bleibt bestehen |
| B1 | Durable Session (Journal, Projektionen, Claims, Recovery) | ❌ nicht umgesetzt – QOC-Runtime bleibt maßgeblich |
| B2 | Tools und Permissions auf LC-SPIs | ❌ nicht umgesetzt – QOC `ToolRuntime` bleibt |
| B3 | HITL-Brücke | ❌ nicht umgesetzt – QOC-HITL bleibt |
| B4 | Kontext, Compaction, Bounding, Budget | ❌ nicht umgesetzt – QOC-Mechanik bleibt |
| B5 | Agentic-Brücke (`JournalingChatModel`, `SnapshotToolProvider`, `QocToolExecutor`, `JournalAgenticScopeStore`, `GraphPlanner`) | ❌ nicht umgesetzt; Weg A liefert stattdessen die umgekehrte Richtung (LC hinter QOC-Ports) |
| B6 | Workflow auf LC-Planner-SPI | ❌ nicht umgesetzt – QOC-Workflow-Runner bleibt |
| B7 | Team | ❌ nicht umgesetzt – QOC-Team-Modul bleibt |
| B8 | MCP, A2A, Skills, RAG, Memory | ⚠️ nur über Weg A abgedeckt (LC-Adapter hinter QOC-Ports), nicht als LC-Basis |
| B9 | HTTP/UI/Ops | ❌ nicht umgesetzt – QOC-Quarkus-Host bleibt |

Einzige inhaltliche Überschneidung: die Skizze `ListenerMetricsBridge`
(Weg B §5.6) ist in Weg A/A9 tatsächlich implementiert
(`ListenerMetricsBridge`, `AiServiceMetricsListener`).

## Begründung der Abgrenzung

Weg B (B1/B2) würde die durable Wahrheit, Permission-, HITL- und
Compaction-Semantik auf LC-SPIs verlagern. QOC hat diese Semantik bereits
getestet und spezifiziert; `AgenticScope` als zweite, nicht-durable Wahrheit
ist dort explizit ausgeschlossen (Weg A A-P3, Weg B B-P1). Weg A erweitert
stattdessen die AI-Schicht (Provider, Tools, RAG, Guardrails, MCP, Decision,
Patterns, Skills, Supervisor) ohne die Runtime zu ersetzen.
