---
phase: 1
title: Systemkarte, Domäne und Architektur
scope: code-first
status: complete
sources:
  - docs/analysis1/01-system-map-und-architektur.md
  - docs/analysis2/01-system-map-und-architektur.md
  - docs/analysis3/01-system-map-und-architektur.md
  - qoc working tree f61961c3
---

# Phase 1 – Systemkarte, Domäne und Architektur (konsolidiert)

Konsolidierte Fassung aus drei unabhängigen Phase-1-Läufen. Grundlage sind die
drei Quelldateien sowie gezielte Codeprüfungen zur Auflösung von Widersprüchen.
Es wurden keine Markdown-Dateien außerhalb von `docs/analysis*` gelesen; `oc/`
wurde nicht gelesen. Die Codebasis ist der Arbeitsbaum `f61961c3`
(2026-12-06 16:08 +0100).

Evidenzmarker:

- **VERIFIZIERT** – im aktuellen Code direkt gelesen (`path:line`, Symbol).
- **INFERIERT** – aus mehreren verifizierten Stellen geschlossen, Begründung angegeben.
- **OFFEN** – mit dem vorhandenen Aufwand nicht abschließend geklärt.

ID-Konvention dieser Fassung: `P1-F001…P1-F026` sind die konsolidierten
Findings; die Spalte „Quellen“ nennt die abweichenden IDs der drei Läufe
(`A1` = analysis1, `A2` = analysis2, `A3` = analysis3). `P1-I…` sind
Querschnitts-Inferenzen. Die Quelldateien verwendeten teilweise dieselben IDs
für unterschiedliche Sachverhalte; diese Kollision ist hier bewusst aufgelöst.

---

## 1. Executive Summary

- **16-Modul-Reaktor, klarer Kern:** Java 21, Quarkus 3.40.1.1, eine
  framework-neutrale Engine (479 Haupt-/206 Testklassen), neun Addons, ein
  Quarkus-Host (128/62), Workflow-Runner (145/92), CLI, Plugin-API sowie
  separate React-/TUI-Clients. `test-client` ist nicht im Root-Reaktor
  (`pom.xml:14-31`).
- **Architektonisch tragfähig:** Ports-and-Adapters, event-sourced Sessions,
  Claim-basierte Ausführung, 12 Store-Ports, 28 PostgreSQL-Tabellen und je
  22 Flyway-Migrationen für PostgreSQL und SQLite. ArchUnit erzwingt
  Schichtrichtung, Adapter-Isolation, Zyklenfreiheit und `no Impl`
  (`ArchitectureTest.java:22-160`).
- **Permission-Kern ist fail-closed, das Host-Wiring nicht:** Die reine
  Regelkette ist sauber (DENY_ALL, No-Match=ASK, Ask dominiert Allow,
  Policy-Deny final). Aber `QocEngine.create` verdrahtet standardmäßig einen
  No-Op-Gate und `ALLOW *`; der Quarkus-Gate übergibt leere Approvals/Policies
  und fällt bei Agent-Auflösungsfehlern auf `allow *` zurück
  (`QocEngine.java:593,629-630,647`; `Engine.java:1047-1074`).
- **HITL-Tool-Approvals sind im Quarkus-Standardpfad faktisch tot:** Der Kern
  erzeugt `EngineResult.Paused`, die Fassade wertet aber nur `finish()` aus und
  macht daraus `Completed`; `pausedPrompts` wird nie befüllt, `resume()` findet
  deshalb keinen Prompt. Zusätzlich ist `engine.permission.ask-mode` default
  `deny`, sodass ASK standardmäßig automatisch abgelehnt wird
  (`QocEngine.java:1484-1487`; `Engine.java:2317-2340,2006-2011,602`;
  `application.properties:231`). Workflow-HITL ist davon getrennt und getestet.
- **Weitere P1-Risiken:** Workspace-`settings.json` darf standardmäßig Agenten,
  Permissions sowie `security.mode`/`trustedProxies` beeinflussen
  (`EngineConfig.java:197-220`; `SecurityConfig.java:32-60`); Workflow-Factory-
  Nodes führen `sh -c`-Kommandos aus Node-Argumenten aus, ohne den
  Engine-Sandbox-Runner (`ProcessRunner.java:37-41`); die Workflow-Tool-
  Allow-List ist nur Prompt-Sicht, keine Ausführungsgrenze
  (`DefaultNodeDispatcher.java:1362-1380`); Credentials liegen im Klartext in
  der DB (`V1__engine.sql:82-91`).
- **Daten- und Betriebsrisiken:** 17 von 22 Migrationen unterscheiden sich
  zwischen PostgreSQL und SQLite; Event-Log und Chat-Projektion driften, es gibt
  keinen Projection-Rebuild; Background-Subagent-Tasks sind nur in-memory;
  Recovery schluckt Fehler und ist best-effort.
- **Provider-Default ist gefährlich für den Direktstart:**
  `engine.provider.scripted=true` ist voreingestellt; nur `start.sh` setzt
  `false`. Ein Jar-Start ohne Startskript liefert Mock-Antworten
  (`application.properties:29`; `start.sh:16-17`).
- **Der Plugin-Vertrag ist tot:** `qoc-plugin-api` deklariert `QocPlugin`, wird
  aber von keinem Modul implementiert oder geladen; die realen
  Erweiterungspunkte sind `ToolContributor`, `NodeContributor` und
  `GuardrailContributor` (`QocPlugin.java:14-26`; Suche ohne Treffer).
- **Stärken:** Sealed Types, Wertvalidierung, typisierte Fehler, Contract-Tests
  über Backends, breite E2E-/Negativtests, klare Ports, Workflow-Run-Journal
  mit Definitions-/Agent-Hash-Bindung.
- **Kein P0 mit reproduziertem Exploit-Beleg.** Die höchsten Risiken sind P1
  und betreffen Approval-/Permission-Wiring, Workspace-Trust, Workflow-
  Ausführungsgrenzen und Secret-at-rest; Phase 2 muss Ausnutzbarkeit und
  Reichweite verifizieren.

---

## 2. Systemkarte

### 2.1 Maven-Reaktor und Größen

Der Root-Aggregator enthält 16 Module (`pom.xml:14-31`). Zählung mit
`find ... -name '*.java' | wc -l`:

| Modul | Rolle | main/test Java | Beleg |
|---|---|---:|---|
| `engine` | Framework-neutraler Kern: Modell, Ports, Runtime, SQL/SQLite/Memory/FS/Prozess/Netz-Adapter, Flyway | 479 / 206 | `engine/pom.xml:15` |
| `engine-addon-*` (9) | Optionale Tool-/Port-Erweiterungen | 37 / 23 | `engine-addon-*/pom.xml` |
| `engine-all` | POM-Aggregator (keine Quellen) | 0 / 0 | `engine-all/pom.xml:15-16` |
| `quarkus` | Host: REST/SSE, CDI-Wiring, Security, Provider, A2A/ACP, UI-Auslieferung | 128 / 62 | `quarkus/pom.xml:15` |
| `workflow-runner` | Graph-Engine, Node-Dispatcher, Factory-Nodes, Spec-Stores | 145 / 92 | `workflow-runner/pom.xml:16` |
| `workflow-runner-utils` | Generische Nodes: HTTP, JSON, Datei, DB, E-Mail | 11 / 4 | `workflow-runner-utils/pom.xml:16` |
| `cli` | Picocli/JLine-Client gegen REST/SSE | 14 / 2 | `cli/pom.xml:14-16,65` |
| `qoc-plugin-api` | Deklarierter Plugin-Vertrag | 2 / 0 | `qoc-plugin-api/pom.xml:13-14` |
| `test-client` | Separater Spring-Boot-Testclient, **nicht** im Root-Reaktor | 2 / 0 | `test-client/pom.xml` |

Nicht-Maven-Projekte: `apps/reactflow` (React 19/Vite/xyflow, 60 Dateien in
`src`, davon 54 TS/TSX), `apps/tui` (Bun/TypeScript, 7 Dateien) und
`apps/idea-loop-app` (App-Bundle). Die API-E2E-Suite liegt unter
`run/e2e` (Playwright-Specs plus Webhook-Helfer). `factory/`, `deploy/`,
`wf-data/`, `data/`, `log/` und `run/` sind Betriebs-/Werkzeugverzeichnisse,
kein Reactor-Produktionscode.

### 2.2 Build- und Laufzeitprofile

- `frontend`: baut `../apps/reactflow` via `npm run build:qoc` und kopiert die UI
  nach `quarkus/src/main/resources/META-INF/resources` (`quarkus/pom.xml:156-186`).
- `engine-only`: setzt `workflow.scope=provided`, `maven.test.skip=true` und
  kopiert `src/main/java` nach `target/engine-only-src` mit einer festen
  Ausschlussliste von zehn Workflow-Klassen (`quarkus/pom.xml:188-235`).
- `native`: A2A-SDK auf `provided` („threading incompatible with GraalVM“)
  (`quarkus/pom.xml:237-254`).
- `addons-full` ist standardmäßig aktiv; `native-core`, `native-standard` und
  `native-full` variieren die Addon-Menge (`quarkus/pom.xml:255-353`).
- JaCoCo-Gate 0.80 nur im `engine`-Modul (`engine/pom.xml:126-162`); Quarkus
  hat Report, aber keinen `check` (`quarkus/pom.xml:447-465`).

### 2.3 Entry Points

| Entry Point | Beschreibung | Beleg |
|---|---|---|
| Quarkus-HTTP | 25 `@Path`-Klassen, 140 HTTP-Methoden, 216 `@Path`-Annotationen; Bind default `127.0.0.1:8080` | `application.properties:1,142`; Zählung über `quarkus/src/main/java` |
| REST `/api/**` | Sessions, Prompts, Permissions, Approvals, Questions, Memory, Workflows, Agents, MCP, A2A, Admin, Health | `HttpApi.java:15`; Ressourceninventar |
| SSE | `/api/event` (Replay-then-Subscribe, Access-Guard), `/api/events` (admin-only) | `HttpApi.java:31-55,60-70` |
| CLI | `de.augmentia.qoc.cli.QocCli`, Shade-Jar | `cli/pom.xml:65,86-88` |
| TUI | Bun/TypeScript-Client gegen REST/SSE | `apps/tui/src/index.ts` |
| Workflow-Runner standalone | JDK-`HttpServer` Port 8097, Bind default `127.0.0.1` (`QOC_RUNNER_HOST`), In-Memory-Engine | `WorkflowRunnerMain.java:53-58,90-95` |
| A2A-Server | JSON-RPC plus AgentCard; default aus | `application.properties:217`; `QocAgentExecutor.java:54-63` |
| ACP-Server | stdio JSON-RPC; default aus (`ENGINE_ACP_ENABLED`) | `AcpConfig.java:10-14`; `AcpStartup.java:22-39` |
| React-SPA | Fallback-Resource liefert UI ohne Auth (Bootstrap) | `RootSpaFallbackResource.java`; `application.properties:345-351` |
| Playwright-E2E | gegen `http://localhost:8090` (API) bzw. `:8091` (UI) | `tests/e2e-comprehensive.spec.js:3`; `playwright.config.js:3-7` |

### 2.4 Laufzeitkarte

```text
React-SPA / Core-UI / TUI / CLI / A2A / ACP
        │ HTTP/JSON, SSE, A2A-JSON-RPC, ACP-stdio
        ▼
Quarkus-Außenschicht
  ├─ ContainerRequestFilter: TrustedProxyFilter, OIDC, BasicAuthFilter
  ├─ REST-Ressourcen (25 @Path-Klassen, 140 HTTP-Methoden)
  └─ Engine-Fassade (@ApplicationScoped, wire())
        │
        ├─ SessionService ──► Journal (SessionEvent, append-only)
        ├─ PermissionEngine ──► ApprovalSource / ApprovalStore
        ├─ ContextBuilder ──► ConversationStore, Instructions, Skills, Memory
        ├─ ToolRegistry / ToolRuntime ──► FS, Shell, MCP, Web, Subagent, Memory, Question
        └─ QocEngine (framework-neutral)
              │
              ├─ runPrompt / Run-Loop
              │     ├─ Claim-Acquire (1 Ausführung/Session)
              │     ├─ prepareTurn → ContextBuilder → ModelRequest
              │     ├─ Step.run → ProviderAdapter.stream → ModelEvent
              │     ├─ ToolRuntime.execute → ToolDefinition.execute
              │     └─ TurnPersistence → ConversationStore/Journal
              │
              └─ Workflow-Modus
                    └─ WorkflowStepProviderImpl → DefaultNodeDispatcher
                          ├─ agent node → QocEngine.runPrompt(child session)
                          ├─ hitl node → NodeResult.PAUSED
                          └─ JournalWorkflowEventSink → WorkflowRun*-Events
        │
        ▼
StorageFactory / Adapter
  Postgres (28 Tabellen, 22 Flyway-Versionen) | SQLite (Spiegel) | Memory | File
```

Kernpfad im Detail:

1. `SessionResource`/`HttpApi` nehmen den Request an und prüfen – wo vorhanden –
   `SessionAccessGuard`.
2. Die Quarkus-`Engine`-Fassade (3.598 Zeilen, 113 `@ConfigProperty`) regelt
   Thread-/Semaphore-Begrenzung, Snapshot vor dem Turn und Workspace-Runtime.
3. `QocEngine.runPrompt` erwirbt den Claim, persistiert Prompt/Events und
   führt den Step-Loop aus (`QocEngine.java:1147-1827`).
4. `Step.run` konsumiert den Provider-Stream, repariert DSML-Leaks und führt
   Tool-Calls parallel (max. 8; sequenziell bei `question`) aus
   (`Step.java:67-318`).
5. `ToolRuntime` macht Pre-Hook → Snapshot-Lookup → Input-Decode → Permission →
   Idempotenz-Cache → Timeout → Execute → Output-Decode → Post-Hook →
   DataPolicy → OutputBounding (`ToolRuntime.java:93-229`).
6. `TurnPersistence` schreibt Assistant-Nachrichten und Tool-Karten in
   `session_message`; der Event-Log bleibt separat.

### 2.5 Persistenz, Konfiguration, externe Systeme

- **PostgreSQL/SQLite/Memory/File:** `engine.storage` default `postgres`
  (`application.properties:78`), `engine.db.kind` default `postgresql`
  (`:89`). SQLite erhält WAL (`Engine.java:963`); Memory-Modus verbietet
  Recovery (`Engine.java:934-937`); `file` nutzt dateibasierte Workflow-/
  Agent-Stores.
- **28 Tabellen / 22 Migrationen je Dialekt:** `event`, `event_sequence`,
  `session`, `session_claim`, `resume_counter`, `session_message`,
  `session_inbox`, `saved_approval`, `pending_approval`, `credential`,
  `instruction_*`, `tool_output`, `tool_result_cache`, `snapshot*`,
  `question_request`, `human_task`, `workflow_definition`, `workflow_version`,
  `agent_definition`, `mcp_server`, `provenance_record`, `memory_*`,
  `a2a_task_owner` (`V1__engine.sql` bis `V22`; `DatabaseMigration.java:34-70`).
- **28 PostgreSQL-Tabellen** aus 29 `create table`-Statements (einmal `IF NOT
  EXISTS`-Artefakt); SQLite ist ein paralleler, manuell gepflegter Satz.
- **Konfiguration:** `application.properties` mit ~397 Zeilen; 209
  `@ConfigProperty`-Injektionen im Quarkus-Modul, davon 113 in `Engine.java`;
  97 direkte `System.getenv`/`System.getProperty`-Zugriffe in Engine/Runner;
  zusätzlich `settings.json` (global/Workspace) und Env-Defaults.
- **Externe Systeme:** OpenAI-kompatibler HTTP/SSE-Provider oder LangChain4j;
  MCP lokal (stdio) oder remote (HTTP/OAuth); A2A-Client/-Server; SMTP/IMAP;
  OIDC (Auth0/Keycloak); PostgreSQL/SQLite; OpenTelemetry/Micrometer;
  Firecrawl; TypeSafe/Decision-API; Webhook-Guardrails.

---

## 3. Fachliches Modell

### 3.1 Zentrale Begriffe und Aggregate

| Begriff | Typ/Aggregat | Kern |
|---|---|---|
| Session | `SessionId`, `SessionInfo` | Aggregate-Wurzel für Konversation, Events, Inbox, Claim, Approval-Kontext |
| Agent | `AgentConfig`/`AgentProfile` | Modell, Prompt, Tools, Rechte, VerifyOnStop, AskMode, maxSteps |
| Turn/Prompt | `EngineResult` (Completed/Failed/Cancelled/Paused/Busy) | Abschluss eines Prompts inkl. Text, Finish, Tokens, Structured |
| Claim | `Claim`, `ClaimStore`, `ClaimLease` | „at most one active execution per session“ |
| Inbox | `InboxItem` (STEER/QUEUE), `Admission` | Zustellung und Idempotenz |
| Tool | `ToolCall`, `ToolDefinition`, `ToolSnapshot`, `ToolOutcome` | Ausführung mit Snapshot, Schema, Permission, Cache |
| Permission | `Rule(action, resource, effect)`, `PermissionRequest`, `PermissionDecision`, `AskMode`, `SavedApproval` | Regelkette und HITL |
| Approval/HITL | `ApprovalResult` (Approved/Denied/Paused), `ApprovalSource`, `DurableApprovalSource`, `HumanTask` | Tool-Approval vs. Workflow-HITL |
| Memory | `Fact` (temporal), `MemoryScope` (tenant/project/owner) | Retire statt Delete, `asOf`, Scope-Isolation |
| Workflow | `WorkflowDefinition` (ReactFlow) | Nodes/Edges/Agents, NodeData inkl. `requiresHumanApproval`, `maxIterations` |
| Workflow-Run | `WorkflowRunJournal`, `WorkflowRunSnapshot` | Laufzustand aus `WorkflowRun*`-Events |
| Credential | `Credential`, `CredentialStore` | Integration/Secret, aktiv/inaktiv |
| Project/Location | `Location`, `ProjectId` | Workspace-Pfad und Projektidentität |

### 3.2 Invarianten und Zustandsübergänge

**Session/Execution**

- Eine aktive Ausführung pro Session: DB-Claim, `Engine.running`-Map und
  `QocEngine.directExecutions` (`AbstractJdbcClaims.java:33-44`;
  `Engine.java:1921`; `QocEngine.java:1187,1825`).
- Event-Sequenz pro Aggregat ist eindeutig und lückenlos
  (`V1__engine.sql:3-15`; `AbstractJdbcJournal.java:96-145`).
- `InterruptReason.USER` gibt den Claim frei; `SHUTDOWN` behält ihn für
  Recovery (`Coordinator.java:119-126`).
- Recovery übernimmt offene Claims, maximal 10 Versuche, schreibt danach
  `ExecutionFailed` (`QocEngine.java:892-975`; `Recovery.java:19-65`).
- Memory-Modus verbietet Recovery (`Engine.java:934-937`).

**Tool-Ausführung**

- Reihenfolge: Pre-Hook → Snapshot `require` → Input-Schema-Decode →
  Permission → Idempotenz-Cache → Timeout (30 s; `subagent|task|question`
  ausgenommen) → Execute → Output-Schema-Decode → Post-Hook (fail-open) →
  DataPolicy → OutputBounding (`ToolRuntime.java:93-229`).
- „Tools disabled“ ist Engine-Invariante, nicht nur Provider-Hinweis
  (`Step.java:190-203`).
- Parallel max. 8; sequenziell, wenn ein `question`-Call dabei ist
  (`Step.java:212-237`).
- `Paused` beendet den Step sofort (`Step.java:302-309`).

**Permission-Kette**

- Agenten-Regeln zuerst, dann Session-Regeln; die letzte passende Regel gewinnt
  (`PermissionCheck.java:28-38`).
- Kein Agent → Denied; keine Regeln → `DENY_ALL`; No-Match → `ASK`
  (`PermissionRules.java:33,47-55`).
- Policy-Deny hat finale Autorität, auch über gespeicherte Approvals
  (`PermissionRules.java:56-60`).
- Denial-Pre-Check über die konfigurierten Regeln; ein `DENY` auf einer
  Ressource blockiert die gesamte Operation, sofern keine Policy-Allow-Regel
  die Regel-Deny aufhebt (`PermissionRules.java:63-70,111-123`).
- Gespeicherte Approvals werden als `ALLOW` angehängt und können `ASK`/`DENY`
  der Regeln aufheben (`PermissionRules.java:73,142-148`).
- Ask dominiert Allow; No-Match = ASK (`PermissionRules.java:75-86`).
- Extension-Hook zuletzt; Hook-Fehler → `Defect` (`PermissionRules.java:91-105`).
- `AskMode`: `ALLOW` auto-allow, `DENY` auto-deny, `INTERACTIVE` fragt die
  ApprovalSource (`PermissionEngine.java:126-190`). Global default `deny`
  (`application.properties:231`); Subagents laufen in `DENY`.
- High-Risk-Gate: DecisionModel fail-open; High-Risk + Ask → direktes Denied
  (`PermissionEngine.java:59-81,110-118`).

**Approval/HITL**

- Sync-Pfad: `assertAllowed` hält Pending-Registry und blockt auf Antwort
  (`PermissionEngine.java:169-207`).
- Async-Pfad: `assertAllowedAsync` persistiert und wirft `PausedException`
  (`PermissionEngine.java:126-165`); `QocEngine` macht daraus
  `EngineResult.Paused` (`QocEngine.java:1484-1487`).
- Durable-Pfad (opt-in, default false): SecureRandom-Token, sha256 in DB,
  NotificationChannel, Poll; Timeout default 72 h
  (`DurableApprovalSource.java:52-145`; `application.properties:41-42`).
- Antworten: `ONCE | ALWAYS | REJECT`; REJECT lehnt auch weitere Pending-
  Requests der Session ab; ALWAYS speichert Patterns und re-evaluiert offene
  Pending-Checks (`PermissionEngine.java:219-266`).
- Nutzer-Reject ohne Feedback → `Aborted` (Modell sieht nichts); mit Feedback
  → `PermissionDenied` (modellsichtbar) (`PermissionEngine.java:232-238`).

**Memory**

- `Fact` ist temporal (`validFrom`/`validTo`); neue Fakten retirieren alte;
  `asOf` liest historische Zustände (`Fact.java:7-60`; `MemoryStore.java:62-69`).
- Hard-Delete nur als GDPR-/Operator-Pfad; Retirement-Audit pro Scope
  (`MemoryStore.java:31-42`).
- Scopes: `global()` legacy; `workspace()` = sha256 des kanonischen
  Workspace-Pfads; Storage-Key `scope|factId` (`MemoryScope.java:39-67`).
- Konflikt-Policy default `retire-on-conflict`; Injection default `relevant`,
  top-k 5, Budget 400 Tokens; Memory-Feature default aus
  (`application.properties:359-371`).

**Workflow**

- Run-State lebt im Engine-Journal; Workflow wird als Spec plus immuter
  Graph-Snapshot persistiert (`WorkflowExecutor.java:33-35`).
- Agent-Namen mit `wf:Name:Version`-Prefix (`WorkflowExecutor.java:30-31`).
- Budgets: `max-steps=100`, `node-max-repetitions=14`,
  `max-resume-attempts=10` (`application.properties:312-316`).
- Resume prüft Definition-Version/Content-Hash und Agent-Config-Hash
  (`WorkflowExecutor.java:374-450`).
- HITL-Gate akzeptiert eine feste Decision-Menge; Workflow-HITL ist per
  E2E-Test abgesichert (`WorkflowExecutor.java:41-44`;
  `WorkflowApiTest.java:235-310`).
- Workflow-Modus: kein TurnPolicy/Forced-Final; Compaction-Anforderung ist ein
  harter Fehler; maxSteps ohne `WorkflowDone` → Failed
  (`QocEngine.java:1189-1195,1478-1482,1670-1673,1767-1770`).

**Agent-Turn-Resilienz** (code-erzwungen, `QocEngine.java:1373-1765`)

- Step-Budget aus Agent/Workflow; interaktive Soft-Grenze mit Continue-Frage.
- DSML-Leak: Salvage im Step plus genau ein Repair-Retry, dann Failed.
- Fehlerklassifikation PERMANENT/CORRECTABLE; Retry mit `retryAfter` oder
  Policy-Delays; PERMANENT → Webhook + Failed.
- Loop-Detection über die letzten 20 Tool-Calls (Threshold default 5).
- `ANSWER_NOW`/`FAIL_TURN` erzwingen einen Final-Step mit deaktivierten Tools.
- Verify-on-Stop: FAIL → Failed, CONTINUE → weiter, sonst WARN + Ende.
- Proaktive Compaction an gemessenen Tokens (0.7 des Kontextfensters),
  reactive `NeedsCompaction` mit Retry.

### 3.3 Zustandsübergänge

| Objekt | Zustände | Beleg |
|---|---|---|
| Ausführung | kein Claim → Claim gehalten → ggf. renewed → released; Interrupt `USER`/`SHUTDOWN` | `ClaimLease.java:60-100`; `Coordinator.java:75-126` |
| Turn | `CONTINUE` → `ANSWER_NOW`/`FAIL_TURN`; Abschluss `NORMAL`, `LENGTH_LIMIT`, `CONTENT_FILTER`, `ABORTED` | `TurnPolicy.java:26-39`; `FinishReason.java:3-5` |
| Session | `active`/`completed`/`cleanup_pending`/`expired` als freie Strings; zusätzlich `idle`, `suspended`, `archived` | `V4__execution_mode.sql`; `SessionWorkspaceStore.java:10-30` |
| Workflow-Run | `RUNNING` → `PAUSED` → `RUNNING` → `COMPLETED`/`FAILED`/`TERMINATED`/`CANCELLED` | `WorkflowRunJournal.java:85-180` |
| Tool | `Streaming` → `Running` → `Completed`/`Failed`; `Paused` separat | `ToolState.java:6-25`; `ToolOutcome.java:13-80` |
| Approval | `PENDING` → `DECIDED`/`EXPIRED`/`ORPHANED`; Ergebnis `Approved`/`Denied`/`Paused` | `WebApprovalSource.java:30-45`; `ApprovalResult.java` |
| HumanTask | `OPEN` → `DECIDED`/`EXPIRED`/`CANCELLED` | `HumanTask.java:24-44` |
| Memory-Fakt | aktiv → retired (`validTo` gesetzt); Historien-/Änderungslog | `Fact.java:12-60`; `V18`, `V21` |

### 3.4 Erzwungen vs. nur behauptet

| Regel/Behauptung | Status | Befund | Beleg |
|---|---|---|---|
| Eine Ausführung pro Session | **Erzwungen** | Claim + Running-Map + DirectExecutions | `AbstractJdbcClaims.java:33-44`; `Engine.java:1921`; `QocEngine.java:1187` |
| Permission-Regelkette | **Erzwungen (pure Funktion)** | DENY_ALL, No-Match=ASK, Ask dominiert Allow, Policy-Deny final | `PermissionRules.java:33-105` |
| Tool-Schema-Validierung Input/Output | **Erzwungen** | Fehler → ToolFailure | `ToolRuntime.java:103,166-169` |
| Permission vor Cache | **Erzwungen** | Cache-Read erst nach Gate | `ToolRuntime.java:108-122` |
| Post-Hook fail-open | **Erzwungen** | gebrochener Hook macht Tool nicht kaputt | `ToolRuntime.java:171-180` |
| „ALWAYS wirkt über Turns“ | **Nicht im Quarkus-Pfad** | Gate übergibt leere Approvals; nur Pending-Re-Evaluation | `Engine.java:1070`; `PermissionEngine.java:240-266` |
| „HITL is always asynchronous“ | **Nur teilweise** | Paused wird erzeugt, aber als Completed verbucht; Resume findet keinen Prompt | `Engine.java:1071-1074,2317-2340,2006-2011` |
| „Engine ist secure by default“ | **Nein** | No-Op-Gate + `ALLOW *`; Host muss Gate setzen | `QocEngine.java:593,629-630,647,876-883` |
| „Agenten/Permissions nur aus globaler settings.json“ | **Nein** | Workspace-Merge default true, inkl. Agenten/Permissions | `EngineConfig.java:197-220,138`; `application.properties:38` |
| „Workflow-Tool-Allow-List ist Ausführungsgrenze“ | **Nein** | Nur Prompt-Snapshot; globaler Step führt aus | `DefaultNodeDispatcher.java:1362-1380`; `QocEngine.java:1231-1234` |
| „Workflow-Factory ist sandboxed“ | **Nein** | `sh -c` direkt; Engine-Sandbox nicht genutzt | `ProcessRunner.java:37-41`; `CheckTools.java:292-300` |
| „Credentials sind verschlüsselt“ | **Nein** | `secret text`, direkte Speicherung | `V1__engine.sql:82-91`; `AbstractJdbcCredentials.java:68-72` |
| „Event-Log ist vollständige Historie“ | **Nein** | Chat in `session_message`; viele Events nie emittiert; kein Rebuild | `TurnPersistence.java:30-110`; `SessionEvent.java:19-153` |
| „Recovery schlägt hart fehl“ | **Nein** | max. 10 Versuche, aber `RuntimeException` wird geloggt und übersprungen | `QocEngine.java:892-975` |
| „Background-Tasks sind durable“ | **Nein** | explizit in-memory | `BackgroundTasks.java:18-22` |
| „Plugin-API ist aktiver Erweiterungspunkt“ | **Nein** | deklariert, aber ungenutzt | `QocPlugin.java:14-26`; Suche 0 |
| „Per-Port-Storage-Overrides sind verdrahtet“ | **Nein** | API vorhanden, Host nutzt nur Default-Kind | `StorageConfig.java:13-17`; `Engine.java:972-976` |
| „StorageFactory ist einziger Backend-Kenner“ | **Zu stark** | Zentral für 12 Stores; Engine erzeugt Revert-Snapshots direkt | `StorageFactory.java:35-38`; `Engine.java:1036-1040` |
| „Migrationen sind konsistent“ | **Nein** | 17 von 22 Dateien differieren | `diff -rq` beide Verzeichnisse |
| „Sandbox ist immer aktiv“ | **Nein** | stiller Fallback bei fehlgeschlagener bwrap-Probe | `SandboxedProcessRunner.java:62-67,84-88` |
| „Provider ist real by default“ | **Nein** | `scripted=true`; nur `start.sh` setzt false | `application.properties:29`; `start.sh:16-17` |
| „CLI/TUI unterstützen Basic Auth“ | **Nein** | senden nur Bearer; Server erwartet Basic | `QocClient.java:48-50`; `BasicAuthFilter.java:99-125` |
| „FAIL_TURN ist ein Fehlerzustand“ | **Nein** | wird wie `ANSWER_NOW` behandelt | `TurnPolicy.java:26-39`; `QocEngine.java:1732-1745` |
| „Plugin-API wird geladen“ | **Nein** | kein Provider/Service-File | `qoc-plugin-api`; Suche 0 |
| „Session-Ownership gilt auch für Workflows/Agents“ | **Teilweise** | Sessions ja; Workflows/Agents JSON-Owner + App-Filter | `SessionAccessGuard.java:86-99`; `WorkflowResource.java:190-207` |

### 3.5 Tests als Beleg

- Testklassen: engine 206, quarkus 62, workflow-runner 92, Addons 23,
  workflow-runner-utils 4, cli 2; `qoc-plugin-api` 0.
- ArchUnit: 14 Regeln in `ArchitectureTest.java:22-160` (Staging, Wiring,
  Runtime↔Adapter, `java.sql` nur in SQL-Adaptern, Quarkus/HTTP/Jackson-Freiheit,
  kein `Impl`, keine Zyklen, Ports sind Interfaces, QocEngine kennt keine
  Addon-Implementierungen).
- Contract-Tests: `engine/src/test/java/.../contract/` (Journal, ApprovalStore,
  MemoryStore, SessionReader u. a.) gegen Memory/SQLite/Postgres;
  `*Contract.java` läuft als Surefire-Test (`engine/pom.xml:99-110`).
- Quarkus-Integration: `AuthTest`, `TrustedProxySpoofTest`,
  `SessionIsolationTest`, `PermissionResourceTest`, `QuestionResourceTest`,
  `WorkflowApiTest`, `MemoryModeTest`, `StreamingE2ETest`,
  `WorkflowOwnershipTest`.
- E2E: 7 Playwright-Specs (Auth/OIDC, Streaming, Subworkflows, Decision-Nodes,
  Guardrails, Agent-Config-Roundtrip) plus Webhook-Helfer.
- Keine `@Disabled`/`@Ignore` in engine/quarkus/workflow-runner-Tests gefunden.
- **Lücke:** kein E2E-Test für den Agenten-Permission-Pause-Pfad; JaCoCo-Gate
  nur Engine; UI-Tests dünn.

---

## 4. Architektur- und Designbewertung

### 4.1 Stärken (VERIFIZIERT)

1. **Klare Kernschichtung mit mechanischen Gates:** `core.model`/`core.port`/
   `core.contract` → `core.eval` → `runtime` → `adapter`; ArchUnit erzwingt
   Richtung, Adapter-Isolation, Zyklenfreiheit und `no Impl`
   (`ArchitectureTest.java:22-160`).
2. **Domänenmodell als Wertetypen:** opake IDs mit Validierung, Records und
   sealed Interfaces (`SessionEvent`, `Message`, `ToolOutcome`, `EngineResult`,
   `StepResult`), `List.copyOf`/`Map.copyOf` an Grenzen.
3. **Fehlersemantik statt Sentinel:** `Defect`, `Aborted`, `PausedException`,
   `PermissionDenied`, `StoreFailure`, `Result<T>`, `EngineResult`.
4. **Erweiterungspunkte:** ServiceLoader-Addons (Tool/Guardrail/Undo/Decision/
   Provenance), CDI-Contributors im Host, `NodeContributor` im Runner; jeweils
   fail-open gegen einzelne kaputte Addons.
5. **Betriebsfeatures:** Sättigungsschutz, Metrics-Port, Tracing, JSON-Logging,
   LLM-Trace-Rotation, Retention/Jobs, Recovery, Instance-Affinity.
6. **Testtiefe:** Contract-Tests über Backends, E2E-/Negativtests,
   ArchUnit-Regeln, Workflow-HITL-Test.

### 4.2 Risiken (konsolidiert, Details in §5)

- **P1:** HITL-/Approval-Bruch, `EngineResult`-Mapping, Engine-Default-Gate,
  Quarkus-Gate-Approvals/Fallback, Workspace-Settings-Trust,
  Workflow-Factory-Shell, Workflow-Tool-Allow-List, Klartext-Credentials.
- **P2:** MCP-Prozessfläche, Egress/DNS, Auth-/Ownership-Perimeter,
  Migrationsdrift, Addon-Doppelwiring, `engine-only`-Quellenkopie,
  Event-/Read-Model-Drift, Recovery/Background-Tasks, Konfigurationsfläche,
  Provider-Scripted-Default.
- **P3:** God Classes, tote Plugin-API, Client-/UI-Fallbacks, Semantik-/
  Storage-Dokumentationsdrift, Idempotenz-Cache, Prompt-Leak, Build-/Coverage-
  Hygiene, SQLite-Multi-Instance (offen).

### 4.3 Kopplung, Zyklen, Grenzverletzungen, tote Abstraktionen

- **Modulkopplung:** `quarkus → engine`, `quarkus → workflow-runner → engine`,
  `workflow-runner-utils → workflow-runner`, `qoc-plugin-api → workflow-runner`.
  Die Engine hängt nicht von Quarkus oder dem Runner ab (ArchUnit).
- **Workflow-Kopplung:** `DefaultNodeDispatcher` instanziiert
  Factory-spezifische Handler direkt (`FactoryNodeHandlers`,
  `WorkflowAuthoringHandlers`), obwohl der Built-in-Contributor nur neutrale
  Nodes beansprucht (`DefaultNodeDispatcher.java:67-68,130-139`).
- **Addon-Kopplung:** Core lädt per ServiceLoader; Quarkus registriert dieselben
  Familien zusätzlich per CDI/Reflexion (`WebToolContributor.java:12`;
  `AgentAuthoringToolContributor.java:22`). Zwei Registrierungswege.
- **Direkte Adapter-Nutzung:** `Engine` erzeugt `SqlSnapshots`/
  `SqliteSnapshots` direkt (`Engine.java:1036-1040`); `StorageFactory` ist
  nicht mehr der einzige Backend-Kenner.
- **Tote Abstraktionen:** `StorageConfig`-Overrides sind nicht an
  Konfiguration angebunden; `QocPlugin` ist unbenutzt;
  `registerWebToolsIfAvailable`/`registerWorktreeToolsIfAvailable` in `Engine`
  haben keine Aufrufer (`Engine.java:3313,3341`); der `Coordinator` wird im
  direkten `QocEngine.runPrompt`-Pfad nicht genutzt (`QocEngine.java:514-516`).
- **UI-Persistenz:** Der Editor speichert primär über die API, fällt bei
  Fehlern aber auf `localStorage` zurück (`EditorPage.tsx:886-899`);
  `workflowStore.ts`/`agentStore.ts` sind localStorage-basiert.

### 4.4 Aufgelöste Widersprüche und Korrekturen

Die folgende Tabelle dokumentiert die wesentlichen Abweichungen zwischen den
drei Läufen und ihre Auflösung gegen den aktuellen Code. Damit ist die
konsolidierte Fassung widerspruchsfrei; die Quelldateien bleiben unverändert.

| # | Widerspruch / Unterschied | Auflösung | Beleg |
|---|---|---|---|
| W1 | A1: `ALWAYS`-Approvals wirken nicht; A2: „wird projektweit gespeichert“ | **Beides ist layerabhängig:** Die reine Regelkette kann gespeicherte Approvals als ALLOW anhängen; der Quarkus-Gate übergibt jedoch `List.of()`. `ALWAYS` wird persistiert, wirkt aber nicht auf neue Checks im Standard-HTTP-Pfad. | `PermissionRules.java:73`; `Engine.java:1070`; `PermissionEngine.java:240-266` |
| W2 | A1: HITL async funktioniert; A3: Pause/Resume ist tot | **A3 ist für den Quarkus-Tool-Approval-Pfad korrekt:** `EngineResult.Paused` wird nicht typbasiert behandelt; `pausedPrompts` wird nie befüllt. Workflow-HITL ist separat und funktioniert. | `Engine.java:2317-2340,2006-2011,602`; `QocEngine.java:1484-1487` |
| W3 | A1/A2 erwähnen das `EngineResult`-Mapping nicht; A3 nennt es als Bruch | **A3 ist korrekt:** nur `finish()` wird ausgewertet; `Failed` → Cancelled, `Cancelled`/`Paused` → Completed. | `Engine.java:2321-2336`; `EngineResult.java:45-94` |
| W4 | A3: Workspace-`settings.json` definiert Agenten/Rechte; A1/A2 nur „settings.json“ | **A3 ist korrekt:** Workspace-Merge ist default true und erlaubt Agenten/Permissions; der Kommentar „ONLY global“ widerspricht dem Code. | `EngineConfig.java:197-220,138`; `application.properties:38`; `EngineConfigTest.java:43-60` |
| W5 | A2: Permission-Defaults sind fail-closed; A1/A3: Engine-Default ist permissiv | **Beides ist richtig, aber auf verschiedenen Ebenen:** `PermissionRules` ist fail-closed; `QocEngine.create` verdrahtet standardmäßig No-Op-Gate/`ALLOW *`; die Quarkus-Fassade setzt den echten Gate. | `PermissionRules.java:33-105`; `QocEngine.java:593,629-630,647` |
| W6 | A3: Workflow-Tool-Allow-List ist nur Prompt-Sicht; A1/A2 erwähnen sie nicht | **A3 ist korrekt:** der gefilterte Snapshot geht nur in `prepareTurn`; `runStep` bleibt der globale Step mit globalem `ToolRuntime`. | `DefaultNodeDispatcher.java:1362-1380`; `QocEngine.java:1231-1234,1395-1439` |
| W7 | A1: `StorageFactory` ist einzige Backend-Schaltstelle; A3: Engine erzeugt SQL-Snapshots direkt | **A3 ist präziser:** `StorageFactory` ist zentral für die 12 `Stores`-Ports; `Engine.buildWorkspaceRuntime()` erzeugt Revert-Snapshots direkt. | `StorageFactory.java:35-38`; `Engine.java:1036-1040` |
| W8 | A1: Per-Port-Overrides sind ein Feature; A3: nicht verdrahtet | **A3 ist für den Quarkus-Host korrekt:** `StorageConfig` kann Overrides programmatisch, aber `Engine` konstruiert nur `new StorageConfig(kind)`. | `StorageConfig.java:13-17`; `Engine.java:972-976` |
| W9 | A1: Plugin-API ist Erweiterungspunkt; A2/A3: tot | **A2/A3 sind korrekt:** keine Implementierung, kein Provider, kein Service-File außerhalb des Moduls. | `QocPlugin.java:14-26`; Suche 0 |
| W10 | A1: Credentials Klartext; A2: Secret-Handling offen | **A1 ist korrekt:** `secret text`, direkte Speicherung, keine Cipher-Nutzung. | `V1__engine.sql:82-91`; `AbstractJdbcCredentials.java:68-72` |
| W11 | A2: Workflow-Factory führt Shell-Kommandos aus; A1/A3 erwähnen es nicht | **A2 ist korrekt:** `sh -c`/`cmd.exe /c`, Kommando aus Node-Args, ohne Engine-Sandbox. | `ProcessRunner.java:37-41`; `CheckTools.java:292-300`; `GateCommandResolver.java:35-45` |
| W12 | A2: MCP startet beliebige Prozesse; A1/A3 erwähnen es nicht | **A2 ist korrekt, mit Sandbox-Vorbehalt:** Kommando/Env sind frei konfigurierbar; der Host kann `SandboxedProcessRunner` verwenden, der aber still fallbackt. | `McpServerConfig.java:17-30`; `McpStdioClient.java:140-150`; `Engine.java:3246` |
| W13 | A2: Egress prüft keine DNS-Auflösung; A1/A3 erwähnen es nicht | **A2 ist korrekt:** `UrlSafety` prüft literale IPs; `A2AEgress` ist default-open. | `UrlSafety.java:8-70`; `A2AEgress.java:10-27` |
| W14 | A2: 17/22 Migrationen differieren; A1/A3: je 22 Migrationen | **A2 ist korrekt:** 22 je Dialekt, 17 Dateien unterschiedlich. | `diff -rq`; `db/migration` vs. `db/migration-sqlite` |
| W15 | A3: Event-Log ist unvollständige Historie; A1/A2: Sessions event-sourced | **A3 ist korrekt für die Chat-Historie:** Workflow-State ist event-sourced; Chat liegt in `session_message`; viele Events werden nie emittiert; kein Rebuild. | `SessionEvent.java:19-153`; `EventCodec.java:22-73`; `TurnPersistence.java:30-110` |
| W16 | A2: Recovery schluckt Fehler; A3: max. 10 Versuche | **Beides:** max. 10 und `ExecutionFailed`, aber `RuntimeException` wird pro Claim/Scan geloggt und übersprungen. | `QocEngine.java:892-975`; `Recovery.java:19-65` |
| W17 | A3: Provider default scripted; A1/A2: OpenAI-Provider | **A3 ist korrekt:** `scripted=true`; nur `start.sh` setzt false. | `application.properties:29`; `start.sh:16-17` |
| W18 | A3: CLI/TUI unterstützen Basic nicht; A1/A2 erwähnen es nicht | **A3 ist korrekt:** Clients senden nur Bearer; BasicAuthFilter erwartet Basic. | `QocClient.java:48-50`; `apps/tui/src/client.ts:32-34`; `BasicAuthFilter.java:99-125` |
| W19 | A3: `FAIL_TURN` ist ein Fehlerzustand; Code-Kommentar sagt „forced final step“ | **Der Code behandelt `FAIL_TURN` wie `ANSWER_NOW`.** Das ist bewusst implementiert, aber semantisch irreführend; keine harte Fehlerbehandlung. | `TurnPolicy.java:26-39`; `QocEngine.java:1732-1745` |
| W20 | A1: Policy-Allow hebt ein matchendes DENY auf; A3: ein DENY blockiert die gesamte Ressourcenliste | **Beides ist richtig:** Der Denial-Pre-Check blockiert bei Regel-DENY; eine Policy-Allow-Regel kann diese Regel-DENY im `evaluate` überspringen; Policy-Deny bleibt final. | `PermissionRules.java:56-70,111-123` |
| W21 | A1: 9 `create()`-Überladungen, 25+ `engine.*`-Properties; A2: 113 `@ConfigProperty` in `Engine.java` | **A2 ist präziser:** 8 `create()`-Überladungen; 113 `@ConfigProperty`-Injektionen in `Engine.java` (davon 113 distinct Namen), 209 im Quarkus-Modul. | `QocEngine.java:417-679`; `Engine.java:188-300` |
| W22 | A1: `ToolOutcome` hat 4 Varianten; A2/A3 nennen mehr | **Aktueller Code hat 6:** `Ok`, `Failed`, `Paused`, `Empty`, `InvalidArgument`, `Unavailable`. `EngineResult` hat zusätzlich `Busy`. | `ToolOutcome.java:13-80`; `EngineResult.java:96-105` |
| W23 | A3: UI fällt „still“ auf localStorage zurück; Code zeigt einen Toast | **Kein stiller Fallback:** Der Editor zeigt „Speichern fehlgeschlagen – lokal gespeichert“; die Stores sind dennoch localStorage-basiert und können divergieren. | `EditorPage.tsx:886-899`; `workflowStore.ts:1-12` |
| W24 | A2: `validate`/`generate` ohne Guard; A3: Owner-Felder client-setzbar | **Beides ist im Code vorhanden:** `validate`/`generate` haben keinen Access-Guard; `saveWorkflow`/`AgentStoreResource` übernehmen Owner aus dem Body. `validate` ist read-only; `generate` kann Definitionen erzeugen. | `WorkflowResource.java:224,255,190-207`; `AgentStoreResource.java:135-136,201-202` |
| W25 | A2: MCP-Prozess sei „beliebig“; Host nutzt Sandbox | **Kommando/Env sind beliebig; der Sandbox-Runner kann sie wrappen, fällt aber still zurück.** Die Aussage „beliebiger Prozess“ bleibt für die Konfigurationsfläche korrekt. | `McpServerConfig.java:17-30`; `SandboxedProcessRunner.java:62-67` |

---

## 5. Konsolidierte Findings-Tabelle

Severity: P1 = hohes Sicherheits-/Korrektheitsrisiko, P2 = relevantes
Architektur-/Betriebsrisiko, P3 = Hygiene/Wartbarkeit. Confidence: hoch/mittel/
niedrig. „Quellen“ nennt die abweichenden IDs der drei Läufe.

| ID | Kategorie | Sev | Conf | Aussage (konsolidiert) | Evidenz | Quellen |
|---|---|---|---|---|---|---|
| P1-F001 | Approval/HITL | P1 | hoch | Tool-Approvals sind im Quarkus-Standardpfad faktisch tot: `EngineResult.Paused` wird als `Completed` verbucht, `pausedPrompts` wird nie befüllt, `resume()` findet keinen Prompt; `ask-mode=deny` lehnt ASK zusätzlich automatisch ab. Workflow-HITL ist separat und funktioniert. | `QocEngine.java:1484-1487`; `Engine.java:2317-2340,2006-2011,602`; `application.properties:231`; `WorkflowApiTest.java:235-310` | A1:P1-F06; A3:P1-F001,P1-F029 |
| P1-F002 | Fehler-/Ergebnismapping | P1 | hoch | Die Fassade wertet nur `EngineResult.finish()` aus: `Failed` → `Cancelled`, `Cancelled`/`Paused` → `Completed`; Fehlerursache, Retryability und Approval-URL gehen verloren. | `EngineResult.java:45-94`; `Engine.java:2321-2336`; `PromptResponses.java:44-90` | A3:P1-F029 |
| P1-F003 | Security/Engine-Default | P1 | hoch | `QocEngine.create` verdrahtet No-Op-PermissionGate und `ALLOW *`; der direkte Prompt ist laut Javadoc „without security/permission checks“. Der `responseSchema`-Pfad baut zusätzlich einen `Step` mit No-Op-Gate; er ist über Workflow-Agenten mit Schema erreichbar. | `QocEngine.java:593,629-630,647,876-883,1240-1263`; `Engine.java:2295-2314` | A1:P1-F01; A3:P1-F003 (+ neu) |
| P1-F004 | Permission-Wiring | P1 | hoch | Der Quarkus-Gate übergibt leere Approvals/Policies; gespeicherte `ALWAYS`-Freigaben wirken nicht auf neue Checks. Bei Agent-Auflösungsfehlern fällt der Gate auf `allow *` plus `grep ask` zurück. `assertAllowedAsync` wird immer aufgerufen. | `Engine.java:1047-1074`; `PermissionRules.java:73,142-148`; `PermissionEngine.java:240-266` | A1:P1-F06; A2:§3.3; A3:§3.4 |
| P1-F005 | Trust Boundary/Config | P1 | hoch | Workspace-`settings.json` wird default gemerged und darf Agenten/Permissions definieren; der Kommentar behauptet „ONLY global“. `SecurityConfig` liest `security.mode` und `trustedProxies` ebenfalls aus der Workspace-Datei. | `EngineConfig.java:197-220,138`; `application.properties:38`; `SecurityConfig.java:32-60,99-112`; `EngineConfigTest.java:43-60` | A3:P1-F002 |
| P1-F006 | Command Execution/Workflow | P1 | hoch | Workflow-Factory-/Check-Nodes führen `sh -c`/`cmd.exe /c` aus; das Kommando kann aus Node-Args/Input kommen. Der Engine-Sandbox-Runner wird nicht genutzt; bwrap fällt zudem still zurück. | `ProcessRunner.java:37-41`; `CheckTools.java:292-300`; `GateCommandResolver.java:35-45`; `SandboxedProcessRunner.java:62-67` | A2:P1-F001; A1:P1-F04 |
| P1-F007 | Tool-Grenze/Workflow | P1 | hoch | Der Workflow-Agent filtert den Tool-Snapshot nur für den Prompt; `runStep` bleibt der globale Step mit globalem `ToolRuntime`. Ein Modell-Tool-Call außerhalb der Allow-List kann trotzdem ausgeführt werden. | `DefaultNodeDispatcher.java:1362-1380`; `QocEngine.java:1231-1234,1395-1439`; `ToolRuntime.java:95-105` | A3:P1-F004 |
| P1-F008 | Secret at rest | P1 | hoch | `credential.secret` ist eine Klartextspalte in PostgreSQL und SQLite; `AbstractJdbcCredentials.create` speichert den Secret direkt; keine Cipher-/Encrypt-Nutzung im Engine-Code. | `V1__engine.sql:82-91`; `migration-sqlite/V1__engine.sql:82-89`; `AbstractJdbcCredentials.java:68-72` | A1:P1-F02 |
| P1-F009 | MCP/Prozessausführung | P2 | mittel-hoch | Lokale MCP-Server erlauben beliebige Kommandos, `cwd` und Environment; `McpStdioClient.ensureStarted` startet sie über den injizierten `ProcessRunner`. Der Host kann sandboxen, aber die Konfigurationsfläche bleibt eine Prozessausführungsgrenze. | `McpServerConfig.java:17-30`; `McpStdioClient.java:140-150`; `Engine.java:3246` | A2:P1-F002 |
| P1-F010 | Egress/SSRF | P2 | hoch | `UrlSafety` blockt nur literale private/loopback/link-local/metadata-Ziele, keine DNS-Auflösung; `A2AEgress` ist default-open, wenn keine Listen/TLS-Pflicht konfiguriert sind. | `UrlSafety.java:8-70`; `A2AEgress.java:10-27,48-70` | A2:P1-F003 |
| P1-F011 | Auth/Client | P2 | hoch | `AuthMode.NONE` mit leerem Passwort setzt `Principal.localAdmin()`; `X-QOC-User` gilt nur in NONE. CLI/TUI senden nur Bearer, der Basic-Modus erwartet Basic. Loopback-Bind ist der Hauptschutz. | `BasicAuthFilter.java:80-85,99-125`; `SessionAccessGuard.java:41-56`; `application.properties:142`; `QocClient.java:48-50`; `apps/tui/src/client.ts:32-34` | A2:P1-F004; A3:P3-F011 |
| P1-F012 | Ownership/Autorisierung | P2 | hoch | Session-Ownership ist erzwungen; Workflow-/Agent-Owner liegen im JSON. Leerer Workflow-Owner = „shared“; `saveWorkflow` stempelt nur leere Owner und übernimmt sonst den Body-Wert; `AgentStoreResource` setzt bei Updates `owner=null` und nutzt `body.ownerId()`. `validate`/`generate` haben keinen Access-Guard. | `SessionAccessGuard.java:86-99`; `WorkflowResource.java:63-80,190-207,224,255`; `AgentStoreResource.java:135-136,201-202`; `V10`, `V11` | A2:P1-F004; A3:P2-F010; A1:§4.3(5) |
| P1-F013 | Perimeter | P2 | hoch | HTTP-Policy ist permit-all; Approval-/Question-Reply sind token-basiert und policy-öffentlich; kein Rate-Limit/429 in HTTP-Ressourcen gefunden. `/api/config` und `/api/location` haben keinen Rollencheck; `/api/config` maskiert nur `auth.password`. Der Standalone-Runner (:8097) hat keine Auth. | `application.properties:345-351`; `HttpApi.java:72-117`; `AdminResource.java:118-140`; `EngineConfig.java:321-329`; `WorkflowRunnerMain.java:90-95,100-230` | A1:P1-F03; A2:P1-F012,P1-F013 |
| P1-F014 | Datenkonsistenz/Migrationen | P2 | hoch | 22 Flyway-Versionen je Dialekt; 17 von 22 Dateien unterscheiden sich. Schemaänderungen müssen manuell in beiden Dialekten gepflegt werden; kein Drift-Test gefunden. | `db/migration/V1..V22`; `db/migration-sqlite/V1..V22`; `diff -rq`; `DatabaseMigration.java:34-70` | A2:P1-F005; A3:P1-F025 |
| P1-F015 | Addon-Wiring | P2 | hoch | Addons registrieren per ServiceLoader; der Quarkus-Host registriert dieselben Familien zusätzlich per CDI/Reflexion. Reflexionsfehler werden geschluckt; doppelte Contributor-Klassen erzeugen zwei Gates/Registrierungspfade. | `QocEngine.java:390-412`; `quarkus/WebToolContributor.java:20-49`; `MemoryToolContributor.java:14-33`; `WorktreeToolContributor.java:44-47` | A2:P1-F006; A3:P2-F008 |
| P1-F016 | Build/Profil | P2 | hoch | `engine-only` entfernt Workflow-Klassen über eine feste Ausschlussliste aus einer Quellenkopie und setzt `maven.test.skip=true`; neue Workflow-Importe in nicht ausgeschlossenen Klassen brechen den Build. | `quarkus/pom.xml:188-235` | A2:P1-F007 |
| P1-F017 | Event-Sourcing/Read Models | P2 | hoch | Der Event-Log ist nicht die vollständige Chat-Historie: `TurnPersistence` schreibt separat; viele `SessionEvent`-Varianten werden nie emittiert; `idle_outcome` wird geschrieben, aber nicht gelesen; kein Projection-Rebuild; Journal und Projektionen sind separate Transaktionen. | `SessionEvent.java:19-153`; `EventCodec.java:22-73`; `TurnPersistence.java:30-110`; `AbstractJdbcJournal.java:40-43`; `QocEngine.java:796-802`; `AbstractJdbcSessions.java:68-75,302-330` | A3:P1-F005,P1-F006,P2-F006 |
| P1-F018 | Recovery/Background | P2 | hoch | `QocEngine.recover()` respektiert max. 10 Versuche und schreibt `ExecutionFailed`, fängt aber `RuntimeException` pro Claim/Scan und loggt nur. `BackgroundTasks` ist explizit in-memory und überlebt keinen Neustart. | `QocEngine.java:892-975`; `Recovery.java:19-65`; `BackgroundTasks.java:18-22` | A2:P1-F011; A3:§3.2 |
| P1-F019 | Konfiguration | P2 | hoch | 209 `@ConfigProperty` im Quarkus-Modul, 113 in `Engine.java`; 97 direkte `System.getenv`/`System.getProperty`-Zugriffe in Engine/Runner; vier Mechanismen parallel. Hohe Drift-/Reihenfolgekomplexität. | `Engine.java:188-300,927-929`; `TypeSafeDecisionClient.java:141-148`; `CheckTools.java:174-190`; `application.properties` | A2:P1-F008; A1:P1-F09 |
| P1-F020 | Betrieb/Provider | P2 | hoch | `engine.provider.scripted` defaultet auf `true`; nur `start.sh` setzt `false`. Ein direkter Jar-Start ohne Startskript liefert Mock-Antworten. | `application.properties:29`; `start.sh:16-17`; `ProviderProducer.java:35-80` | A3:P3-F012 |
| P1-F021 | Wartbarkeit/God Classes | P3 | hoch | `Engine.java` 3.598 Zeilen/113 Config-Properties, `QocEngine.java` 2.010, `DefaultNodeDispatcher.java` 2.012, `EngineConfig.java` 1.007. `Engine.wire()` ist ein monolithischer Composition Root. | `Engine.java:140,925-1424`; `QocEngine.java:41`; `DefaultNodeDispatcher.java:53`; `EngineConfig.java:37` | A1:P1-F08; A2:P1-F009; A3:P2-F009 |
| P1-F022 | Tote Abstraktion | P3 | hoch | `qoc-plugin-api` deklariert `QocPlugin`/`UiContribution`, wird aber außerhalb des Moduls nicht referenziert; kein Provider/Service-File. Die realen SPIs sind `ToolContributor`, `NodeContributor`, `GuardrailContributor`. | `QocPlugin.java:14-26`; Suche `QocPlugin|qoc.plugin.api` außerhalb Modul = 0 | A2:P1-F010; A3:P3-F013 |
| P1-F023 | UI/Client-Qualität | P3 | hoch | Editor fällt bei API-Fehler auf `localStorage` zurück (Toast „lokal gespeichert“); `workflowStore`/`agentStore` sind localStorage-basiert. `playwright.config.js:1` require't Playwright aus einem absoluten Home-Pfad. | `EditorPage.tsx:886-899`; `workflowStore.ts:1-12`; `agentStore.ts:1-12`; `playwright.config.js:1` | A3:P3-F016,P3-F017 |
| P1-F024 | Semantik/Storage-Doku | P3 | hoch | `FAIL_TURN` wird wie `ANSWER_NOW` behandelt; `StorageConfig`-Overrides sind nicht an Properties/CDI angebunden; `StorageFactory` ist nicht der einzige Backend-Kenner; `StorageFactory`-Doku ist zu stark. | `TurnPolicy.java:26-39`; `QocEngine.java:1732-1745`; `StorageConfig.java:13-17`; `Engine.java:972-976,1036-1040`; `StorageFactory.java:35-38` | A1/A2/A3 (Doku-Korrektur) |
| P1-F025 | Idempotenz/Datenkonsistenz | P3 | mittel | Permission wird vor dem Cache geprüft (gut), aber Failed/Denied-Outcomes werden gecacht und bei Replay zurückgegeben; ein nun erlaubter Replay erhält das alte Fehlerergebnis. | `ToolRuntime.java:108-122,156-158,210-217` | A1:P1-F05 |
| P1-F026 | Info Disclosure | P3 | hoch | Die Fehlermeldung des `EngineResult` bettet den normalisierten Prompt ein (`... (prompt: ...)`); Prompt-Inhalte können in HTTP-Fehlern/Logs erscheinen. | `QocEngine.java:1819-1821` | A1:P1-F10 |

**Zusatzhinweise ohne eigene Finding-ID**

- **Build-/Coverage-Hygiene:** JaCoCo 0.80 nur Engine; Quarkus ohne `check`;
  kompilierte Frontend-Assets unter `META-INF/resources/assets`; Jackson
  2.17.2 (CLI) vs. 2.18.2 (Runner); doppelte `javaparser`-/`jackson-yaml`-
  Deklarationen in `workflow-runner/pom.xml` (`engine/pom.xml:126-162`;
  `quarkus/pom.xml:447-465`; `cli/pom.xml:27`; `workflow-runner/pom.xml:30,42-66`).
- **SQLite-Multi-Instance:** WAL ist aktiv (`Engine.java:963`), aber
  Locking/Lease-Verhalten über Instanzen und SQLite-Grenzen ist nicht
  verifiziert; als OFFEN für Phase 2 markiert (`A2:P1-F014`).
- **Durable-Approval-Timeout:** 72 h Poll im opt-in Durable-Modus
  (`DurableApprovalSource.java:52-145`; `application.properties:42`). Wegen
  `ask-mode=deny` und F001 derzeit praktisch nachrangig.

---

## 6. Offene Fragen und nicht abgedeckte Bereiche

### 6.1 Offene Fragen

1. **Soll der Agenten-Permission-Pause-Pfad überhaupt genutzt werden?** Die
   Async-Approval-Infrastruktur, `ApprovalResult.Paused`, `StepResult.Paused`
   und `EngineResult.Paused` existieren; die Quarkus-Fassade verbucht das
   Ergebnis aber als `Completed`. Soll `resume()` den Paused-Prompt aus der
   Session-Projektion lesen, oder soll der Prompt-Thread synchron warten?
2. **Wie sollen `EngineResult.Failed`/`Cancelled`/`Paused`/`Busy` auf
   HTTP-Outcomes abgebildet werden?** Derzeit wird nur `finish` ausgewertet;
   Fehlerursache und Retryability gehen verloren.
3. **Ist `QocEngine` als „secure by default“-Library gedacht?** Der direkte
   Pfad ist explizit ohne Permission-Checks; die Quarkus-Fassade ist die
   einzige echte Durchsetzung.
4. **Ist die Workspace-`settings.json` vertrauenswürdig?** Der Code erlaubt
   standardmäßig Agenten/Permissions und liest `security.mode`/
   `trustedProxies`; der Kommentar sagt das Gegenteil. Welche Deployment-Rolle
   setzt `engine.settings.workspace-enabled=false`?
5. **Ist die Workflow-Tool-Allow-List als Sicherheitsgrenze gedacht?** Wenn
   ja, muss sie im `ToolRuntime`/Step durchgesetzt werden, nicht nur im
   Prompt-Snapshot.
6. **Ist der Event-Log als vollständige Historie gedacht?** Viele Events
   werden definiert, aber nie emittiert; die Chat-Historie liegt in
   `session_message`; ein Rebuild fehlt.
7. **Sind die 22+22 Migrationen eingefroren?** Gibt es einen Drift-Test, oder
   werden beide Dialekte manuell gepflegt?
8. **Ist `engine.storage=file` ein vollwertiger Modus?** Er nutzt In-Memory-
   Sessions, dateibasierte Workflow-/Agent-Stores und deaktiviert Recovery.
9. **Ist `qoc-plugin-api` noch supported?** Der Vertrag ist im Reaktor, wird
   aber von keinem Modul implementiert oder geladen.
10. **Ist Basic Auth für CLI/TUI ein unterstützter Modus?** Die Clients senden
    nur Bearer; der Server akzeptiert Basic.
11. **Ist SQLite-Multi-Instance supported?** Claim-Acquire ist DB-atomar, aber
    Lease-/Locking-Semantik und Single-Writer-Grenzen sind ungeprüft.
12. **Ist der `responseSchema`-Pfad ohne Permission-Gate beabsichtigt?** Der
    Pfad baut einen eigenen `Step` mit No-Op-Gate; falls er produktiv genutzt
    wird, ist das eine Umgehung der Permission-Kette.
13. **Ist `security.mode` aus der Workspace-`settings.json` beabsichtigt?**
    Das ist eine unabhängige Trust Boundary neben `EngineConfig`.
14. **Ist `FAIL_TURN` ein Fehler oder ein Answer-Now-Signal?** Der Code
    behandelt beides gleich; die Benennung suggeriert einen Fehlerzustand.
15. **Ist der Provider-Scripted-Default nur für Entwicklung gedacht?** Ein
    Direktstart ohne `start.sh` liefert Mock-Antworten.

### 6.2 Nicht abgedeckt

- Keine Laufzeitausführung von `mvn test`, `mvn verify`, Playwright oder
  UI-Builds; alle Aussagen sind quellcodebasiert, mit gezielten Codeprüfungen.
- Keine Tiefenanalyse der SQL-Adapter (Transaktionsisolation, Locking,
  Migrationsdrift, SQLite-/Postgres-Dialektunterschiede).
- Keine Concurrency-Stresstests; Claims, `running`-Map und
  `directExecutions` wurden nur statisch verglichen.
- Keine tiefe Security-Analyse von OIDC, Proxy-Trust, MCP-OAuth, A2A-
  Authentisierung, Tool-Token, Sandbox-Ausbrüchen oder Secret-Handling.
- Keine Protokollanalyse von A2A, ACP oder MCP; nur Einstiegspunkte und
  Engine-Anbindung.
- Keine vollständige React-/Core-UI-Analyse; nur Editor/App/Router/Shared-API
  und Persistenz-Fallbacks.
- Keine Native-Image-/GraalVM-Profile.
- `oc/`, `docs/` und alle Markdown-Quellen außerhalb von `docs/analysis*`
  wurden nicht gelesen.

---

## HANDOFF-1

### Status

**Phase 1 abgeschlossen (konsolidiert).** Die drei Phase-1-Läufe wurden
vereinigt, Widersprüche gegen den aktuellen Code aufgelöst und die
Systemkarte, das Domänenmodell, die Architektur und 26 konsolidierte Findings
dokumentiert. Keine Security-Tiefenanalyse, keine Implementierung, keine
Commits. Die Aussagen sind quellcodebasiert; Laufzeitverifikation (Build/Tests/
E2E) war nicht Teil dieser Phase.

### Read Ledger

| path | gelesene Symbole/Zeilen | Zweck |
|---|---|---|
| `docs/analysis1/01-system-map-und-architektur.md` | vollständig | Quelllauf 1 |
| `docs/analysis2/01-system-map-und-architektur.md` | vollständig | Quelllauf 2 |
| `docs/analysis3/01-system-map-und-architektur.md` | vollständig | Quelllauf 3 |
| `pom.xml`, `engine/pom.xml`, `quarkus/pom.xml`, `workflow-runner/pom.xml`, `cli/pom.xml`, `qoc-plugin-api/pom.xml` | Module, Profile, Dependencies, JaCoCo | Reaktor/Profile |
| `engine/.../runtime/QocEngine.java` | `create`, `runPrompt`, `recover`, `ExecutionOverrides`, `AgentConfig`, `globalToolSnapshot` | Engine-Default, Pause, Schema, Recovery |
| `engine/.../core/model/EngineResult.java`, `ToolOutcome.java`, `SessionEvent.java`, `StepResult.java`, `TurnPolicy.java` | Varianten und Zustände | Ergebnismapping/Semantik |
| `engine/.../core/eval/PermissionRules.java`, `PermissionCheck.java` | 1-160 | Regelkette, Approvals, Policy |
| `engine/.../runtime/permission/engine/PermissionEngine.java` | 95-290 | Ask-Modes, Pending, ALWAYS |
| `engine/.../runtime/tool/runtime/ToolRuntime.java` | 80-180, 210-270 | Tool-Kette, Cache, Timeout |
| `engine/.../runtime/step/Step.java` | 30-80, 165-245 | Parallelität, Tools-disabled, Paused |
| `engine/.../runtime/execution/Coordinator.java`, `Recovery.java` | vollständig | Claim/Recovery |
| `engine/.../runtime/execution/TurnPersistence.java` | 25-120 | Chat-Projektion |
| `engine/.../adapter/sql/AbstractJdbcCredentials.java` | 45-95 | Secret-Speicherung |
| `engine/.../adapter/sql/AbstractJdbcJournal.java`, `AbstractJdbcSessions.java`, `AbstractJdbcClaims.java` | Transaktionen, `idle_outcome`, Claims | Datenkonsistenz |
| `engine/.../adapter/StorageFactory.java`, `core/wiring/StorageConfig.java` | 30-75 / vollständig | Backend-Auswahl/Overrides |
| `engine/.../adapter/process/SandboxedProcessRunner.java` | 45-100, 195-220 | Sandbox/Fallback |
| `engine/.../runtime/tool/subagent/BackgroundTasks.java` | 1-80 | Flüchtige Tasks |
| `engine/.../runtime/tool/mcp/McpServerConfig.java`, `McpStdioClient.java` | 1-80 / 120-185 | MCP-Prozess |
| `engine/.../runtime/tool/a2a/A2AEgress.java`; `engine-addon-web/.../UrlSafety.java` | vollständig / 1-110 | Egress |
| `workflow-runner/.../factory/gate/ProcessRunner.java`, `GateCommandResolver.java`; `.../runner/CheckTools.java` | 1-90 / 1-80 / 275-315 | Shell-Ausführung |
| `workflow-runner/.../runner/DefaultNodeDispatcher.java` | 55-145, 1330-1405 | Agent-Node/Tool-Snapshot |
| `workflow-runner/.../WorkflowRunnerMain.java` | 45-105 | Standalone-Server |
| `quarkus/.../http/Engine.java` | 595-610, 925-1080, 1980-2020, 2290-2360, 3525-3565 | Gate, Mapping, Resume |
| `quarkus/.../http/EngineConfig.java` | 120-360 | Settings-Merge/Config-Entries |
| `quarkus/.../http/SecurityConfig.java` | 20-140 | Auth-Mode/Trusted-Proxies |
| `quarkus/.../http/BasicAuthFilter.java` | 1-135 | Auth-Modi |
| `quarkus/.../http/SessionAccessGuard.java` | 35-140 | Ownership |
| `quarkus/.../http/WorkflowResource.java` | 55-100, 190-215, 224-275, 370-430 | Workflow-Ownership/Guards |
| `quarkus/.../http/AgentStoreResource.java` | 120-145, 190-215 | Agent-Ownership |
| `quarkus/.../http/AdminResource.java` | 105-150 | Config/Location |
| `quarkus/.../http/HttpApi.java` | 70-130 | Approval-Reply |
| `quarkus/.../http/WebApprovalSource.java`; `DurableApprovalSource.java` | 55-105 / 52-145 | Approval-Pfade |
| `quarkus/src/main/resources/application.properties` | 1-397 (Auszüge) | Defaults/Gating |
| `engine/src/main/resources/db/migration/V1__engine.sql`; `migration-sqlite/V1__engine.sql` | 1-130 | Schema/Secrets |
| `engine/src/test/.../arch/ArchitectureTest.java`; `.../core/PermissionRulesTest.java`; `.../runtime/PermissionEngineTest.java`; `.../runtime/CoordinatorTest.java`; `quarkus/.../WorkflowApiTest.java`; `.../EngineConfigTest.java` | ausgewählte Tests | ausführbare Spezifikation |
| `cli/.../QocClient.java`; `apps/tui/src/client.ts`; `apps/reactflow/src/EditorPage.tsx`; `workflowStore.ts`; `agentStore.ts`; `playwright.config.js` | Auth/Persistenz/Testbarkeit | Client-/UI-Prüfung |

### Verifizierte Fakten

- [P1-F001] Tool-Approval-Pause wird als `EngineResult.Paused` erzeugt, aber von
  der Quarkus-Fassade nicht typbasiert behandelt; `pausedPrompts` wird nie
  befüllt; `resume()` findet keinen Prompt; `ask-mode` default `deny`.
  — `QocEngine.java:1484-1487`; `Engine.java:2317-2340,2006-2011,602`;
  `application.properties:231` — `QocEngine.runPrompt`, `Engine.resume`.
- [P1-F002] `EngineResult`-Varianten werden nur über `finish()` gemappt:
  `Failed` → `Cancelled`, `Cancelled`/`Paused` → `Completed`.
  — `EngineResult.java:45-94`; `Engine.java:2321-2336` — `Engine.runPrompt`.
- [P1-F003] `QocEngine.create` nutzt No-Op-Gate und `ALLOW *`; der direkte
  Prompt ist laut Javadoc ohne Permission-Checks; der `responseSchema`-Pfad
  baut einen Step mit No-Op-Gate. — `QocEngine.java:593,629-630,647,876-883,1240-1263`.
- [P1-F004] Der Quarkus-Gate übergibt leere Approvals/Policies; ALWAYS wirkt
  nur auf offene Pending-Checks; Fallback bei Agent-Auflösungsfehler ist
  `allow *` + `grep ask`. — `Engine.java:1047-1074`;
  `PermissionRules.java:73,142-148`; `PermissionEngine.java:240-266`.
- [P1-F005] Workspace-`settings.json` wird default gemerged und erlaubt
  Agenten/Permissions; `security.mode`/`trustedProxies` werden ebenfalls aus
  der Workspace-Datei gelesen. — `EngineConfig.java:197-220,138`;
  `application.properties:38`; `SecurityConfig.java:32-60,99-112`.
- [P1-F006] Workflow-Factory-/Check-Nodes führen `sh -c`/`cmd.exe /c` aus;
  Kommando aus Node-Args; Engine-Sandbox nicht genutzt; bwrap fallbackt still.
  — `ProcessRunner.java:37-41`; `CheckTools.java:292-300`;
  `GateCommandResolver.java:35-45`; `SandboxedProcessRunner.java:62-67`.
- [P1-F007] Workflow-Tool-Allow-List ist nur Prompt-Sicht; der globale Step
  führt über den globalen `ToolRuntime` aus. — `DefaultNodeDispatcher.java:1362-1380`;
  `QocEngine.java:1231-1234,1395-1439`; `ToolRuntime.java:95-105`.
- [P1-F008] `credential.secret` ist Klartext in PostgreSQL/SQLite; direkte
  Speicherung ohne Verschlüsselung. — `V1__engine.sql:82-91`;
  `migration-sqlite/V1__engine.sql:82-89`; `AbstractJdbcCredentials.java:68-72`.
- [P1-F009] Lokale MCP-Server erlauben beliebige Kommandos/Env; Start über
  den injizierten `ProcessRunner`; Host kann sandboxen.
  — `McpServerConfig.java:17-30`; `McpStdioClient.java:140-150`; `Engine.java:3246`.
- [P1-F010] `UrlSafety` prüft keine DNS-Auflösung; `A2AEgress` ist default-open.
  — `UrlSafety.java:8-70`; `A2AEgress.java:10-27,48-70`.
- [P1-F011] `AuthMode.NONE` ohne Passwort = `localAdmin`; `X-QOC-User` nur in
  NONE; CLI/TUI senden nur Bearer. — `BasicAuthFilter.java:80-85,99-125`;
  `SessionAccessGuard.java:41-56`; `QocClient.java:48-50`; `apps/tui/src/client.ts:32-34`.
- [P1-F012] Workflow-/Agent-Owner liegen im JSON; leerer Owner = shared;
  `saveWorkflow`/`AgentStoreResource` übernehmen Owner aus dem Body;
  `validate`/`generate` ohne Guard. — `SessionAccessGuard.java:86-99`;
  `WorkflowResource.java:63-80,190-207,224,255`;
  `AgentStoreResource.java:135-136,201-202`.
- [P1-F013] HTTP-Policy permit-all; Approval-/Question-Reply token-basiert;
  kein Rate-Limit gefunden; `/api/config`/`/api/location` ohne Rollencheck;
  Standalone-Runner ohne Auth. — `application.properties:345-351`;
  `HttpApi.java:72-117`; `AdminResource.java:118-140`;
  `WorkflowRunnerMain.java:90-95,100-230`.
- [P1-F014] 22 Migrationen je Dialekt; 17 Dateien differieren; 28 PostgreSQL-
  Tabellen. — `db/migration`; `db/migration-sqlite`; `diff -rq`.
- [P1-F015] Addon-Wiring doppelt (ServiceLoader + CDI/Reflexion); Reflexions-
  fehler werden geschluckt. — `QocEngine.java:390-412`;
  `quarkus/WebToolContributor.java:20-49`; `MemoryToolContributor.java:14-33`.
- [P1-F016] `engine-only` kopiert Quellen mit fester Ausschlussliste und
  überspringt Tests. — `quarkus/pom.xml:188-235`.
- [P1-F017] Event-Log und Chat-Projektion sind getrennt; mehrere Events werden
  nie emittiert; `idle_outcome` wird nicht gelesen; kein Rebuild.
  — `SessionEvent.java:19-153`; `EventCodec.java:22-73`;
  `TurnPersistence.java:30-110`; `AbstractJdbcSessions.java:68-75,302-330`.
- [P1-F018] Recovery max. 10 Versuche, aber `RuntimeException` wird geloggt;
  BackgroundTasks in-memory. — `QocEngine.java:892-975`; `Recovery.java:19-65`;
  `BackgroundTasks.java:18-22`.
- [P1-F019] 209 `@ConfigProperty` im Quarkus-Modul, 113 in `Engine.java`;
  97 direkte Env/System-Zugriffe in Engine/Runner. — Zählung; `Engine.java:188-300`.
- [P1-F020] `engine.provider.scripted=true` default; `start.sh` setzt false.
  — `application.properties:29`; `start.sh:16-17`.
- [P1-F021] God Classes: `Engine` 3598, `QocEngine` 2010,
  `DefaultNodeDispatcher` 2012, `EngineConfig` 1007 Zeilen. — `wc -l`.
- [P1-F022] `QocPlugin` wird außerhalb des Moduls nicht referenziert; kein
  Provider/Service-File. — `QocPlugin.java:14-26`; Suche 0.
- [P1-F023] UI-localStorage-Fallback mit Toast; `playwright.config.js` nutzt
  absoluten Home-Pfad. — `EditorPage.tsx:886-899`;
  `workflowStore.ts:1-12`; `playwright.config.js:1`.
- [P1-F024] `FAIL_TURN` wird wie `ANSWER_NOW` behandelt; `StorageConfig`-
  Overrides nicht verdrahtet; Engine erzeugt SQL-Snapshots direkt;
  `StorageFactory`-Doku zu stark. — `TurnPolicy.java:26-39`;
  `QocEngine.java:1732-1745`; `StorageConfig.java:13-17`;
  `Engine.java:972-976,1036-1040`; `StorageFactory.java:35-38`.
- [P1-F025] Permission vor Cache, aber gecachte Failed/Denied-Outcomes werden
  bei Replay zurückgegeben. — `ToolRuntime.java:108-122,156-158,210-217`.
- [P1-F026] Prompt-Text wird in die Fehlermeldung eingebettet.
  — `QocEngine.java:1819-1821`.

### Inferenzen

- [P1-I001] **HITL-Tool-Approvals sind im Standard-Quarkus-Pfad nicht
  funktionsfähig.** Begründung: Pause wird erzeugt, aber als Completed
  verbucht; Resume findet keinen Prompt; ask-mode default deny. Evidenz:
  `P1-F001`, `P1-F002`.
- [P1-I002] **Die Engine ist als eingebettete Library nicht secure by default.**
  Begründung: No-Op-Gate + `ALLOW *`; der Host muss die Durchsetzung liefern.
  Evidenz: `P1-F003`, `P1-F004`.
- [P1-I003] **Der Quarkus-Host ist die entscheidende Sicherheitsgrenze, aber
  mehrere Host-Pfade sind fail-open.** Begründung: leerer Approval-Kontext,
  Allow-All-Fallback, Workspace-Settings. Evidenz: `P1-F004`, `P1-F005`,
  `P1-F011`, `P1-F012`.
- [P1-I004] **Workflow-Definitionen sind eine eigene Trust Boundary.**
  Begründung: Shell-Kommandos aus Node-Args, Tool-Allow-List nur Prompt-Sicht,
  Owner im JSON. Evidenz: `P1-F006`, `P1-F007`, `P1-F012`.
- [P1-I005] **Die Event-Sourcing-Garantie gilt für Workflow-State, nicht für
  die Chat-Historie.** Begründung: separate `session_message`-Projektion,
  nicht emittierte Events, kein Rebuild. Evidenz: `P1-F017`.
- [P1-I006] **Crash-Konsistenz ist nicht garantiert.** Begründung: Journal,
  Session-, Inbox- und Message-Projektionen sind separate Transaktionen.
  Evidenz: `P1-F017`, `P1-F018`.
- [P1-I007] **Die Addon- und Build-Struktur ist fragiler als die
  Ports-and-Adapters-Erzählung.** Begründung: doppeltes Addon-Wiring,
  Quellenkopie im `engine-only`-Profil. Evidenz: `P1-F015`, `P1-F016`.
- [P1-I008] **Der Direktstart kann Mock-Antworten liefern.** Begründung:
  `scripted=true` default; nur `start.sh` überschreibt. Evidenz: `P1-F020`.
- [P1-I009] **Die Qualitätsgates decken die riskantesten Pfade nicht ab.**
  Begründung: kein E2E-Test für Agenten-Permission-Pause; JaCoCo nur Engine.
  Evidenz: `P1-F001`, `P1-F021`; Testinventar.
- [P1-I010] **Die Dokumentation und der Code driften an mehreren Stellen.**
  Begründung: „ONLY global“, „StorageFactory only“, „Plugin-API“, 9 vs. 8
  `create`-Overloads, 4 vs. 6 `ToolOutcome`-Varianten. Evidenz: `P1-F005`,
  `P1-F022`, `P1-F024`.

### Widersprüche

Die aufgelösten Widersprüche sind in §4.4 vollständig dokumentiert. Kurz:

- ALWAYS-Approvals: pure Regelkette ja, Quarkus-Wiring nein (`P1-F004`).
- HITL async: Pause wird erzeugt, aber nicht weitergereicht (`P1-F001`).
- Engine-Default: pure Regeln fail-closed, Engine-Wiring permissiv (`P1-F003`).
- Workspace-Settings: Kommentar „ONLY global“ vs. Merge (`P1-F005`).
- Workflow-Tool-Allow-List: Prompt-Sicht vs. Ausführung (`P1-F007`).
- StorageFactory: zentral für Stores, nicht für Revert-Snapshots (`P1-F024`).
- Plugin-API: deklariert, aber ungenutzt (`P1-F022`).
- Credentials: Klartext trotz Security-Annahme (`P1-F008`).
- Migrationen: 22 je Dialekt, aber 17 differieren (`P1-F014`).
- Event-Log: Workflow-State event-sourced, Chat-Historie separat (`P1-F017`).
- Recovery: max. 10 Versuche, aber best-effort (`P1-F018`).
- Provider: OpenAI-Provider vs. `scripted=true` (`P1-F020`).
- CLI/TUI: Bearer vs. Basic (`P1-F011`).
- `FAIL_TURN`: Fehler-Semantik vs. Answer-Now-Pfad (`P1-F024`).

### Nicht abgedeckt

- Laufzeitverifikation durch Build/Tests/E2E.
- Tiefenanalyse der SQL-Adapter und Migrationsdrift.
- Concurrency-Stresstests und Race-Analyse.
- Security-Tiefenanalyse (OIDC, Proxy, MCP-OAuth, A2A, Tool-Token, Sandbox,
  Secrets).
- A2A-/ACP-/MCP-Protokolldetails.
- Vollständige React-/Core-UI-Analyse.
- Native-Image-/GraalVM-Profile.
- `oc/`, `docs/` und alle Markdown-Quellen außerhalb von `docs/analysis*`.

### Empfohlene nächste Reads für Phase 2 (max. 10)

1. `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java:1045-1078`
   plus `PermissionResource.java`, `WebApprovalSource.java`,
   `DurableApprovalSource.java` — Approval-/Gate-Wiring, P1-F001/F004.
2. `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java:1980-2020,
   2310-2345` — Resume, Paused-Mapping, Ergebnisübersetzung; P1-F001/F002.
3. `workflow-runner/.../runner/DefaultNodeDispatcher.java:1330-1445` plus
   `engine/.../runtime/QocEngine.java:1230-1265` — Tool-Allow-List und
   Schema-Step; P1-F003/F007.
4. `quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java:190-330`
   plus `security/SecurityConfig.java:20-140` — Settings-/Auth-Trust-Boundary;
   P1-F005.
5. `workflow-runner/.../factory/gate/ProcessRunner.java`,
   `.../runner/CheckTools.java`, `engine/.../tool/mcp/McpStdioClient.java` —
   Command-/MCP-Grenzen; P1-F006/F009.
6. `engine-addon-web/.../UrlSafety.java`, `engine/.../tool/a2a/A2AEgress.java`,
   `HttpEgressPolicy.java` — SSRF/Egress; P1-F010.
7. `engine/.../adapter/sql/AbstractJdbcCredentials.java`,
   `engine/src/main/resources/db/migration/V1__engine.sql` — Secret-at-rest;
   P1-F008.
8. `engine/.../adapter/sql/AbstractJdbcJournal.java`,
   `AbstractJdbcSessions.java`, `runtime/execution/TurnPersistence.java` —
   Transaktionen/Projektionen; P1-F017.
9. `engine/.../runtime/QocEngine.java:892-975`,
   `runtime/execution/Recovery.java`, `runtime/tool/subagent/BackgroundTasks.java`
   — Recovery/Background; P1-F018.
10. `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`,
    `AgentStoreResource.java`, `SessionAccessGuard.java` — Ownership/Guards;
    P1-F012.

### Ausgeführte Suchmuster/Kommandos

- `find <modul>/src/main/java -name '*.java' | wc -l` und `src/test/java`
  für alle Module.
- `wc -l` für `Engine.java`, `QocEngine.java`, `EngineConfig.java`,
  `DefaultNodeDispatcher.java`.
- `grep -n "@ConfigProperty"` in `Engine.java` und im Quarkus-Modul;
  `grep -n "System.getenv|System.getProperty"` in Engine/Runner.
- `grep -n "@Path"`/`@GET|@POST|...` über `quarkus/src/main/java`.
- `grep -rn "pausedPrompts"`, `setPausedPrompt`, `EngineResult.Paused`,
  `assertAllowedAsync`, `new PermissionCheck`, `approvals().list`.
- `grep -rn "new SessionEvent.<Variante>"` für nicht emittierte Events.
- `grep -rn "QocPlugin|qoc.plugin.api"` über alle Java-Dateien.
- `grep -rn "new ProcessBuilder"` über Engine/Addons/Runner/Quarkus.
- `diff -rq engine/src/main/resources/db/migration
  engine/src/main/resources/db/migration-sqlite`.
- `grep -h "create table"` über die PostgreSQL-Migrationen.
- `grep -n "workspaceSettingsEnabled|settings.workspace|security.mode|
  trustedProxies"` in EngineConfig/SecurityConfig/Properties.
- `grep -n "localStorage"` in `apps/reactflow/src`.
- `sed -n`-Lesungen der in §4.4 und §5 genannten Codebereiche.
- Keine `mvn`-Builds, keine Playwright-Läufe, keine Commits.

### Kontextgrenze: Was darf Phase 2 als bekannt voraussetzen?

- Die Modul- und Laufzeitkarte: 16 Reactor-Module, neun Addons, Quarkus-Host,
  Workflow-Runner, CLI/TUI/React, Entry Points und Storage-Backends.
- Den Pfad `HTTP → Quarkus-Engine → QocEngine.runPrompt → Step/Provider/
  ToolRuntime → Stores` sowie den Workflow-Pfad
  `WorkflowResource → WorkflowExecutor → WorkflowStepProviderImpl →
  DefaultNodeDispatcher`.
- Die Permission-Regelkette, die drei Ask-Modes, die Approval-Kanäle und die
  Unterscheidung zwischen Tool-Approval und Workflow-HITL.
- Die Session-/Workflow-/Tool-/Memory-Zustandstypen und die wesentlichen
  Tabellen.
- Die 26 konsolidierten Findings `P1-F001…P1-F026` als prüfbare Hypothesen,
  insbesondere `P1-F001` (HITL), `P1-F003/F004` (Permission-Wiring),
  `P1-F005` (Workspace-Trust), `P1-F006/F007` (Workflow-Grenzen) und
  `P1-F008` (Secrets).
- Die layerabhängige Unterscheidung: pure `PermissionRules` sind fail-closed;
  `QocEngine`-Default und Teile des Quarkus-Wirings sind permissiv.
- **Nicht voraussetzen:** tiefe SQL-/Concurrency-Befunde, OIDC-/Proxy-/MCP-
  OAuth-/A2A-Details, Sandbox-Ausbruchsszenarien, vollständige UI-/Native-
  Analyse. Diese sind in Phase 2 zu verifizieren.
