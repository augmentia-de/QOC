# Plan: LangChain4j Harness Migration (Weg A)

> **Status:** In progress
> **Source:** `docs/weg-a-lc-in-qoc.md`
> **Goal:** LangChain4j als AI-Schicht ausbauen, ohne QOCs durable Runtime,
> Permission-Engine, HITL, Compaction oder Bounding aufzugeben.
> **Base:** Branch `langchain4j-harness` (von `main`).
> **LC version:** ausschließlich über die Quarkus-Platform-BOM
> (`quarkus-langchain4j-bom`, aktuell LangChain4j 1.19.3).

## 0. Leitregeln (verbindlich)

- A-P1: LC-Typen verlassen den Adapter nie.
- A-P2: Ports gehören dem Konsumenten.
- A-P3: Das Journal bleibt die Wahrheit.
- A-P4: Keine AiServices-Tool-Autoausführung im produktiven Tool-Pfad.
- A-P5: Jede Fähigkeit ist opt-in und ohne LC testbar.
- A-P6: Kein LC-Import in `engine`; ArchUnit sichert das.
- A-P7: Konfiguration statt Magie; explizites Wiring.

## 1. Arbeitsweise

Pro Arbeitspaket: **implementieren → Modultests → `mvn verify` der betroffenen
Module → Commit → nächstes Paket**. Nach jedem Meilenstein zusätzlich
`./run/ci.sh`.

Verifikationsbefehle:

```bash
mvn -q -pl engine,engine-addons/langchain4j,quarkus test
mvn -q -pl engine,engine-addons/langchain4j,quarkus verify
./run/ci.sh
```

## 2. Abhängigkeitsgraph

```text
A1 (Provider-Adapter) ──► A2 (Tool-Schema/Search) ──► A11 (Skills)
        │                        │
        ├──► A9 (Observability)  ├──► A5 (MCP)
        │                        └──► A4 (RAG)
        ├──► A3 (Guardrails)
        ├──► A10 (Decision)
        ├──► A6 (A2A)
        └──► A7 (Patterns) ──► A12 (Supervisor) / A8 (Declarative)
```

## 3. Arbeitspakete

### A1 – Provider-Adapter härten und erweitern

Ziel: `engine-addons/langchain4j` als eigenes Modul; Adapter raus aus `quarkus`.

- [x] Modul `engine-addons/langchain4j` (POM, Parent-Eintrag, Quarkus-Profil)
- [x] `LangChain4jProviderAdapter` nach
      `de.augmentia.oc.engine.adapter.langchain4j.provider` verschieben
- [x] `quarkus` verdrahtet nur noch (ProviderProducer nutzt Addon-Klasse)
- [x] Tool-Call-ID-Mapping begrenzt (bounded, pro Stream aufgeräumt),
      Original-ID bleibt für Tool-Results erhalten
- [x] Header nicht mehr über `ThreadLocal`
- [x] Typisiertes Fehler-Mapping (LC-Exceptions → `FailureKind`, §5.4)
- [x] Streaming ohne `CountDownLatch`-Deadlock; Interrupt → Timeout + Flag
- [x] `callIndex`/`summary` durchreichen
- [x] `providerOptions` (dokumentiert, soweit LC-API es erlaubt)
- [x] Modality-Mapping (Image/Audio)
- [x] Finish-Reason-Mapping vollständig
- [x] Tests: Mapping je `ModelMessage`-Variante, Tool-Call-ID-Erhalt,
      Fehler-Mapping, Streaming-Reihenfolge, Interrupt, Concurrency
- [x] `docs/guides/13-provider-langchain4j.md` aktualisiert

### A2 – Tool-Schema und Tool-Search

- [x] Port `ToolSearch` (+ `ToolSearchQuery`, `ToolSnapshot`) in `engine`
      (Paket `core.contract.tool`, weil die S0-Schichtregel `core.port` →
      `core.contract` verbietet)
- [x] `ToolDefinition → ToolSpecification` zentral in
      `engine-addons/langchain4j/tools`
- [x] `Schema → JsonObjectSchema` für alle Varianten
- [x] LC `ToolSearchStrategy`-Adapter (`simple`, `vector`; `decision` gibt es
      in LC 1.19.3 nicht → expliziter Startfehler)
- [x] Permission-Filter nach der Suche (`ContextBuilder` wendet Regeln erneut an)
- [x] Konfiguration `engine.tool.search=none|simple|vector|decision`
- [x] Tests: Schema-Roundtrip, nur erlaubte Tools, stabiler Snapshot,
      fail-open bei Suchfehler

### A3 – Guardrail-Brücke

- [x] LC-Adapter für `InputGuardrail`/`OutputGuardrail` (Tool-Guardrails
      existieren in LC 1.19.3 nicht → QOC-Tool-Pfad bleibt unverändert)
- [x] LC `InputGuardrail`/`OutputGuardrail` am Model-Call-Hook
      (`LangChain4jModelGuardrails` als `EngineHook`)
- [x] Reihenfolge: Guardrail-Hook → Permission → Tool → After-Hook → Bounding
      (Hook läuft vor dem Modell, Permission bleibt im ToolRuntime)
- [x] Rewrite-Semantik: rewritten args werden ausgeführt, Original ins Journal
      (Input-Rewrite ersetzt den User-Text; Output-Rewrite ersetzt Textevents)
- [x] Konfiguration `engine.guardrails.provider=internal|langchain4j`
- [x] Tests: Reihenfolge, Rewrite, fataler Abbruch, Retry ohne zweiten Call

### A4 – RAG-Addon

- [x] Ports `DocumentIngestion`, `DocumentRetrieval` + `RetrievedChunk`
- [x] LC-Adapter (Loader → Splitter → EmbeddingModel → Store → Retriever)
- [x] Tool `knowledge_search` (Permission/Bounding/Data Policy)
- [x] Ingestion-Kommando/Admin-Endpoint (`/api/knowledge/ingest`, `search`)
- [x] Optional: `MemoryEmbeddingProvider` über LC `EmbeddingModel`
      (`LangChain4jMemoryEmbedding`, `engine.memory.embedding.provider`)
- [x] Tests: Ingestion→Retrieval, Bounding, Tool-Outcomes, Data Policy
- [x] Konfiguration `engine.rag.enabled=false` (Default aus)

### A5 – MCP-Protokoll-Upgrade

- [x] Ports `McpConnection`, `McpToolSpec`, `McpResource`, `McpPrompt` extrahieren
      (bestehender `McpClient`-Port erweitert: prompts/subscribe/close;
      `McpClientFactory` als Backend-Naht)
- [x] LC-MCP-Adapter in `engine-addons/langchain4j/mcp`
- [x] `McpRegistrar`/Permission/Bounding bleiben QOC
- [x] `engine.mcp.client=internal|langchain4j`
- [x] Subscription-/Resource-Events → QOC-Events (`McpResourceUpdate` →
      Live-Event-Bus; Port `onResourceUpdated`, `subscribeResource`)
- [x] Auth über `McpHeadersSupplier`-äquivalent + QOC-`CredentialStore`
- [x] Contract-Tests für beide Backends (LC-Adapter gemappt; intern behält
      seine bestehenden Tests)

### A6 – A2A-Client verbessern

- [x] A2A-Tool um `contextId`/`taskId` (Multi-Turn) erweitern
- [x] Streaming-Listener-Events → `ToolOutcome`-Metadata (task_state,
      context_id, task_id; ein Tool emittiert keine `ModelEvent`s)
- [x] Tenant/Header aus `CredentialStore` (`a2a:<id>` als Bearer-Fallback)
- [x] Server unverändert
- [x] Contract-Tests gegen lokalen A2A-Testserver (Multi-Turn-Body,
      Turn-Metadaten, bestehender Text-Test)

### A7 – Agentic Patterns als Workflow-Nodes

- [x] `AgenticPattern`-Port + `PatternDescriptor` (Descriptor/Request/Result,
      neutrale Agent-Invoker-Naht)
- [x] LC-Adapter pro Pattern (Voting zuerst: `LangChain4jVotingPattern` nutzt
      LC `VotingStrategy` majority/average/highest)
- [x] Node-Typen `pattern_voting` im Workflow-Runner registrieren
      (`BuiltInNodeContributor`, `GraphCompiler`, Node-Registry,
      `wf_all_tools.json`)
- [x] `AgenticScope` → Node-Output; Scope wird nach dem Node verworfen (kein
      LC-Scope im Adapter)
- [x] Budget zählt Subagent-Invocations (Token der Kind-Sessions werden im
      `NodeResult` summiert; der BudgetGuard misst sie)
- [x] Tests: deterministischer Voting-Test, Descriptor, leere Agentenliste,
      Pattern-Node-Dispatch (Erfolg, unbekanntes Pattern, fehlende Agenten,
      Exception)

### A8 – Declarative Agent-Konfiguration

- [x] Port `AgentDefinitionSource`
- [x] LC-Adapter liest annotierte Interfaces (`@SequenceAgent`,
      `@ParallelAgent` auf Methoden)
- [x] Mapping: Annotation → `AgentProfile` (`AgentDefinitionProfiles`)
- [x] Konfliktregel: Markdown/Settings gewinnt, Annotation ist Fallback
- [x] Tests: Annotation → Profil, Konfliktfälle, unannotierte Typen

### A9 – Observability-Brücke

- [x] Bridge-Klassen (LC Listener → `MetricsPort`) + Mapping-Tabelle
      (`ListenerMetricsBridge`, `AiServiceMetricsListener`)
- [x] Korrelation: Session-/Turn-ID in LC `InvocationContext`-Attribute
- [x] `LlmTrace` um LC-Request-ID ergänzen (Adapter gibt Request/Response aus;
      LC-Response-ID landet im `Finished`-Rohobjekt)
- [x] Micrometer nur im Quarkus-Modul verdrahten (`ObservabilityBeans`)
- [x] Tests: Fake-Metrics, Fehler-Event, keine Doppelzählung

### A10 – Decision-Model-Adapter

- [x] QOC `DecisionRequest` → LC `ChatModel`-Entscheidung (yes/no, choice,
      scale; LC 1.19.3 hat kein `DecisionModel`, daher strikter Prompt)
- [x] LC `DecisionResponse` → QOC `DecisionResult`
- [x] `engine.decision.provider=noop|langchain4j|typesafe` (`auto` = altes
      Verhalten)
- [x] Tests: alle Decision-Typen, Timeout/Fehler, fail-open, Prompt-Bau

### A11 – Skills: LC-Tool-Scoping ergänzen

- [x] Port `SkillSource` (list/get/resources) + `SkillDescriptor`/`SkillResourceRef`
- [x] LC-Loader-Adapter (`LangChain4jSkillSource`: FileSystem/Classpath)
- [x] Aktivierte Skill-Tools in den nächsten `ToolRegistry`-Snapshot
      (`SkillToolScope`: activate/deactivate/clear pro Session, keine
      rückwirkende Injektion)
- [x] Shell-Mode nicht übernommen (LC-Skill-Tools laufen durch QOC
      ToolRuntime; experimenteller Shell-Mode bleibt außen vor)
- [x] Tests: Sichtbarkeit, Session-Isolation, Tool-Scoping, Deaktivierung,
      LC-Mapping

### A12 – Supervisor als QOC-Baustein

- [x] `Supervisor`-Port mit `next(plan, state) -> Decision` (Agent-Name,
      Plan/State journalfähig)
- [x] LC-Adapter (ChatModel-Prompt) mit striktem Antwortformat
- [x] Ausführung als Node (`supervisor`-Node, `SupervisorLoop`,
      Ergebnis im Node-Output, HITL-Pause wird durchgereicht)
- [x] Loop-Abbruch über Budget/Fingerprint (`SupervisorLoop`: budget,
      fingerprint)
- [x] Tests: deterministischer Plan, unbekannter Agent terminiert,
      Modellfehler terminiert, Prompt-Inhalt, Node-Dispatch, Budget,
      Fingerprint

## 4. Meilensteine

| Meilenstein | Pakete | Abnahme |
|---|---|---|
| A-M1 Fundament | A1, A9 | Adapter außerhalb Quarkus; Fehler-Mapping; Metrics-Bridge |
| A-M2 Sicherheit | A3, A10 | Guardrail-Reihenfolge; Decision fail-open |
| A-M3 Tools | A2, A11, A5 | Tool-Search opt-in; Skills gescoped; MCP-Contracts |
| A-M4 Wissen | A4, A6 | RAG-Addon; A2A-Multi-Turn |
| A-M5 Agentic | A7, A12, A8 | Patterns als Nodes; Supervisor; Declarative optional |

## 5. Commit-Strategie

Ein Commit pro Arbeitspaket, Format:

```text
feat(langchain4j): A<n> <kurztitel>
```

Jeder Commit enthält Code + Tests + ggf. Doku. Kein Commit ohne grünen
Modul-Build. Nach jedem Meilenstein ein Integrations-Commit mit
`./run/ci.sh`-Ergebnis in der Commit-Message.

## 6. Verifikationsprotokoll

- `mvn -pl engine,engine-addons/langchain4j,quarkus verify -DskipITs` →
  BUILD SUCCESS (engine inkl. JaCoCo/ArchUnit, Addon-Tests, Quarkus-Suite).
- `mvn -pl quarkus test` nach einem DevServices-Postgres-Port-Flake →
  BUILD SUCCESS.
- Docs-Checks (`check-docs`, `check-doc-references`), Test-Inventar,
  Frontend-Typecheck + Vitest (32), Playwright (20), DB-Backup-Smoke,
  Coverage-Untergrenze (0.8036) und Catch-Guardrail: grün.
- `./run/ci.sh` als Ganzes: erster Lauf scheiterte an flakigen
  DevServices-Postgres-Verbindungen (Umgebung, kein Codebezug); Wiederholung
  grün („CI gate passed").
- Native: Container-Build mit `quay.io/quarkus/ubi9-quarkus-mandrel-builder-image:jdk-25`
  erfolgreich (135 MB Runner). Smoke-Test im Memory-Profil: `/api/health/live`
  UP, Session angelegt, Prompt `COMPLETED` („Hallo aus der Session Engine.",
  1/8 Tokens), Messages persistiert, `/api/metrics` completed=1.
  Ein echter LC-Provider-Call ist ohne API-Key in dieser Umgebung nicht
  getestet.

## 7. Abnahme

Stand der Checkboxen aus `docs/weg-a-lc-in-qoc.md` §8:

- [x] A1: Adapter in `engine-addons/langchain4j`, Quarkus nur Wiring
- [x] A1: typisiertes Fehler-Mapping, keine Text-Heuristik
- [x] A1: kein `ThreadLocal`, kein `CountDownLatch`-Deadlock
- [x] A2: Tool-Schema zentral, Tool-Search opt-in, Permission-Filter
- [x] A3: Guardrail-Reihenfolge getestet (Permission vor Tool)
- [x] A4: RAG als Addon + Tool, Engine unberührt
- [x] A5: MCP-Port + zwei Backends, Auth über CredentialStore
- [x] A6: A2A Multi-Turn, Server unverändert
- [x] A7: Patterns als Nodes, Scope nach Node verworfen
- [x] A8: Annotation → AgentProfile, keine Pflicht
- [x] A9: Listener → MetricsPort, Korrelation
- [x] A10: Decision-Adapter fail-open
- [x] A11: Skill-Sichtbarkeit bleibt bei QOC
- [x] A12: Supervisor als Node, Budget/Fingerprint
- [x] ArchUnit: `engine` ohne `dev.langchain4j..`
- [x] Jedes Paket ohne LC-Konfiguration rückwärtskompatibel
- [x] Docs aktualisiert und `check-docs.mjs` grün

Native-E2E: Smoke-Test erfolgreich (siehe Verifikationsprotokoll). Die
Reflection-Registrierung für den ServiceLoader-Pattern-Provider liegt unter
`engine-addons/langchain4j/src/main/resources/META-INF/native-image/`.
