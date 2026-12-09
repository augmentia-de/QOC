---
phase: 3
title: Qualität, Betrieb, Performance und Synthese
scope: code-first
status: complete
sources:
  - docs/reference/analysis/01-system-map-und-architektur.md
  - docs/reference/analysis/02-security-daten-laufzeit.md
  - docs/analysis1/03-qualitaet-betrieb-synthese.md
  - docs/analysis2/03-qualitaet-betrieb-synthese.md
  - docs/analysis3/03-qualitaet-betrieb-synthese.md
---

# Phase 3 – Qualität, Betrieb, Performance und Synthese (konsolidiert)

Konsolidierte Abschlussfassung aus drei unabhängigen Phase-3-Läufen. Verbindlich
sind die konsolidierte Phase 1 (`docs/reference/analysis/01-system-map-und-architektur.md`)
und Phase 2 (`docs/reference/analysis/02-security-daten-laufzeit.md`). Systemkarte,
Domänenmodell und die bereits belegten Security-/Daten-/Laufzeit-Findings
werden nicht neu erhoben; sie werden über `P1-Fxxx`/`P2-Fxxx` referenziert.
Neue Phase-3-Findings sind `P3-F001…P3-F010`.

Die drei Quelläufe verwendeten unterschiedliche Zählungen und IDs. Die
Testzahlen wurden gegen den Arbeitsbaum verifiziert und in §7 aufgelöst:
**1.991 Testmethoden in 362 Dateien** in den vier inventarisierten Modulen
(engine, quarkus, workflow-runner, cli) plus **182 Methoden in 27 Dateien** in
neun Addons und `workflow-runner-utils` = **2.173 Methoden in 389 Dateien**.
Es gibt **0 `@Disabled`**, aber **44 `Assumptions`-Stellen** und laut
Surefire-Reports **35 Laufzeit-Skips**. `oc/` und Markdown außerhalb von
`docs/analysis*` wurden nicht gelesen. Keine Implementierung, keine Commits.

---

## 1. Executive Summary

- **Gesamturteil:** Der Engine-Kern ist architektonisch überdurchschnittlich
  sauber und invariantentest-gesichert. Die Risiken liegen an der Peripherie:
  Quarkus-Wiring, Workflow-Runner, MCP-Verwaltung, Deployment-Defaults und
  einzelne Client-Pfade.
- **Zwei P0-Pfade bleiben:** MCP-Management-RCE (`P2-F001`) und
  Workspace-Auth-/RCE-Kette (`P2-F002`) — jeweils P0 in exponierten
  Deployments, P1 im ausgelieferten Loopback-Default.
- **Die P1-Spitze bleibt offen:** MCP-Inline-Agent/IDOR (`P2-F003/F004`),
  Agent-Store/Dateitools (`P2-F005/F006`), Workflow-Host-Execution
  (`P2-F007`), `securerest`-Token-Egress (`P2-F008`), Credentials/Snapshots/
  LLM-Traces (`P2-F017-F020`) und der Approval-/Ergebnisbruch
  (`P1-F001/P1-F002`).
- **Testbasis ist breit, aber falsch fokussiert:** 2.173 Testmethoden in 389
  Dateien, echte Port-Contract-Tests und ArchUnit; die riskanten
  Host-/MCP-/UI-Pfade sind dagegen kaum oder nicht negativ getestet.
- **Die Gates sind asymmetrisch:** JaCoCo 0,80 nur für `engine` (81,44 %
  Instruction); `quarkus` hat 35,39 % Instruction/25,85 % Branch und keinen
  `check`. `engine-only` setzt `maven.test.skip=true`.
- **CI deckt die Produktgrenzen nicht ab:** kein Frontend-/TUI-Build, kein
  Playwright, kein Native-Build, kein Container-/Dependency-Scan; der
  Catch-Guardrail ist Warning-only; `count-tests.sh` inventarisiert nur vier
  Module.
- **Sicherheitsrelevante Tests skippen im CI:** 35 Laufzeit-Skips, darunter
  OIDC-, Live-LLM-, E-Mail- und bwrap-Tests; die nötige Umgebung wird nicht
  bereitgestellt.
- **UI/Client ist inkonsistent:** `Runs` und `HITL` umgehen den zentralen
  `apiFetch`/`openSse`-Wrapper und senden im OIDC-Modus keinen Bearer-Token;
  `renderMarkdown` ist eine DOM-XSS-Senke, Tokens liegen in `sessionStorage`.
- **Betrieb ist eher Einzelinstanz/Demo:** ECS-Terraform nutzt Memory-Storage,
  Recovery aus und `desired_count=1`; HITL/SSE/Workflow-Control sind
  prozesslokal; Backup/Restore fehlt; Retention ist alles-oder-nichts.
- **Performance ist ungemessen:** Belegte Hot Paths sind der Workspace-Snapshot
  vor jedem Prompt (bis 20 MiB), N+1/Replay bei Run-Listen, volle
  Message-Historien, Session-Full-Scans und `generateText` ohne Slots/Budget.
- **Kernarchitektur trägt, Peripherie nicht:** Die Engine-Schichtung ist
  mechanisch erzwungen; `quarkus` und `workflow-runner` haben keine
  vergleichbaren ArchUnit-Grenzen. Das größte strukturelle Risiko bleibt der
  `Engine`-God-Object (3.598 Zeilen, 113 `@ConfigProperty`).
- **Analyse vollständig für Phase 1–3, aber nicht runtime-verifiziert.** Keine
  Exploits, Lasttests, OIDC-/DB-At-Rest-/Multi-Instance-/UI-Laufzeitprüfungen.

---

## 2. Systemkarte und Domänenmodell (Referenz)

Die Systemkarte steht unverändert in Phase 1, §2–3: 16-Modul-Reaktor, Engine
(479 Haupt-/206 Testklassen), neun Addons, Quarkus-Host (128/62),
Workflow-Runner (145/92), CLI/TUI/React, Postgres/SQLite/Memory/File,
22 Migrationen je Dialekt und 28 PostgreSQL-Tabellen. Der Kernpfad ist
`HTTP → Quarkus-Engine → QocEngine.runPrompt → Step/Provider/ToolRuntime →
Stores`; der Workflow-Pfad ist
`WorkflowResource → WorkflowExecutor → WorkflowStepProviderImpl →
DefaultNodeDispatcher`.

Wichtige, für die Synthese relevante Eigenschaften:

- **Engine-Kern:** hexagonale Schichtung, sealed Types, Claim-basierte
  Ausführung, Event-Journal, Contract-Tests über Backends.
- **Quarkus-Host:** zentrale Wiring-/Policy-/HTTP-Schicht mit 3.598 Zeilen und
  113 `@ConfigProperty`; hier liegen die meisten P1-/P2-Wiring-Risiken.
- **Workflow-Runner:** zweite Ausführungsebene mit eigenem Graph-Interpreter,
  eigenen Node-Registrierungen und eigenen Prozess-/DB-/Datei-Pfaden; die
  Engine-Permission-Gates gelten dort nicht uniform.
- **UI/Clients:** React-19-SPA mit zentralem `apiFetch`/`openSse`, aber
  mehreren Seiten, die diesen Wrapper umgehen; CLI/TUI als HTTP-Clients.

---

## 3. Konsolidierte Findings-Tabelle

Die Tabelle führt die bestehenden P0/P1/P2-Findings nur referenziert und
priorisiert; Details/Evidenz stehen in Phase 1/2. Neue Phase-3-Findings sind
vollständig beschrieben.

### 3.1 Bestehende P0/P1-Findings (Referenz)

| ID | Bereich | Sev | Kurz | Primärbeleg |
|---|---|---|---|---|
| `P2-F001` | MCP-Management-RCE | P0/P1 | Keine RBAC, freie lokale Kommandos, Persistenz, unsandboxed | Phase 2 §2.1 |
| `P2-F002` | Workspace-Auth/RCE | P0/P1 | Projekt-Settings steuern Auth, Proxy, Agenten, MCP | Phase 2 §2.1 |
| `P1-F001` | Approval/HITL | P1 | `EngineResult.Paused` wird als `Completed` verbucht; Resume findet keinen Prompt | Phase 1 §3.4; Phase 2 §5 |
| `P1-F002` | Ergebnis-Mapping | P1 | `Failed` → Cancelled, `Cancelled`/`Paused` → Completed | Phase 1 §5 |
| `P1-F006` | Workflow-Shell | P1 | `sh -c` aus Node-Args, keine Sandbox | Phase 2 §2.1 |
| `P1-F007` | Workflow-Tool-Grenze | P1 | Allowlist nur Prompt-Sicht; globaler Step führt aus | Phase 1 §3.4; Phase 2 §5 |
| `P1-F008` | Credentials | P1 | Klartext in DB und Workflow-JSON | Phase 2 §2.2 |
| `P2-F003` | MCP-Server/Inline-Agent | P1 | Default aktiv, Rollen/Rechte aus Payload | Phase 2 §2.1 |
| `P2-F004` | MCP-Session-IDOR | P2 | `sessionMode=reuse` ohne Owner-Check | Phase 2 §2.1 |
| `P2-F005` | Agent-Store | P1 | Create ohne RBAC, Überschreiben fremder IDs | Phase 2 §2.1 |
| `P2-F006` | Agent-Dateitools | P1 | Globaler Workspace statt `user-ws/<user>` | Phase 2 §2.1 |
| `P2-F007` | Workflow-Host-Execution | P1 | Shell/JDBC/File ohne Permission-Gate | Phase 2 §2.1 |
| `P2-F008` | `securerest`-Token | P1 | Rohes OIDC-Token an modellgewählte URL | Phase 2 §2.1 |
| `P2-F009` | SSRF | P2 | `UrlSafety` ohne DNS; Remote-MCP ohne Egress | Phase 2 §2.2 |
| `P2-F017` | Secrets at rest | P1 | Credentials/DB-Passwörter im Klartext | Phase 2 §2.2 |
| `P2-F018` | LLM-Trace | P2 | Volle Prompts/Tool-Outputs, default an, keine Retention | Phase 2 §2.2 |
| `P2-F019` | Löschketten | P1/P2 | Keine Kaskade über Artefakte; Memory-Purge kann fremde Sessions treffen | Phase 2 §2.2 |
| `P2-F020` | Snapshots | P2 | `settings.json`/Secrets in `snapshot_file` | Phase 2 §2.2 |
| `P2-F026-F028` | Coordinator/Claim/Recovery | P2 | Kein `try/finally`, falsche Lease-Zeit, anonyme Recovery | Phase 2 §4 |
| `P2-F029-F034` | Streaming/HITL/Control/LLM | P2 | SSE/EventBus, Question-Slots, Workflow-Control, `generateText` | Phase 2 §4 |

### 3.2 Neue Phase-3-Findings

#### P3-F001 – CI/Test-Gate deckt die Produktgrenzen nicht ab

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Test/CI.
- **Evidenz:** `.github/workflows/ci.yml:1-25` (nur `./run/ci.sh`);
  `run/ci.sh:7-17` (`mvn verify`, Docs-Check, Test-Inventar,
  Catch-Guardrail); `quarkus/pom.xml:188-235` (`engine-only` mit
  `maven.test.skip=true`); `playwright.config.js:1` (absoluter Home-Pfad);
  `run/check-coverage.sh` wird von `ci.sh` nicht aufgerufen;
  `quarkus/pom.xml:156-186` (Frontend-Profil nicht default aktiv).
- **Impact:** CI kann grün sein, obwohl Frontend/TUI, Playwright, Native,
  Container, Coverage-Floor und `engine-only` ungetestet sind. Die
  riskanten UI-/E2E-/Sicherheitspfade werden nicht regressionsgesichert.
- **Empfehlung:** CI-Jobs für `npm run typecheck/test` (reactflow, tui),
  Playwright gegen eine gestartete Instanz, JaCoCo-`check` für Quarkus,
  Native-Build (mind. `native-core`), `-Pengine-only`-Testlauf,
  Dependency-/Secret-/Container-Scan.

#### P3-F002 – Sicherheits-Negativtests und Coverage der riskanten Schicht fehlen

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Testqualität.
- **Evidenz:** Suche in `engine/src/test`, `quarkus/src/test`,
  `workflow-runner/src/test`, `tests` nach `McpClientResource`,
  `securerest`, `purgeMemory`, `EngineResult.Paused`,
  `permission.ask-mode` → 0 Treffer; Quarkus-JaCoCo-Report 35,39 %
  Instruction/25,85 % Branch, `McpClientResource` 0 %, `Engine` 4,52 %,
  `HttpApi` 12,20 %; `engine` 81,44 % Instruction.
- **Impact:** Die P0/P1-Fixes aus Phase 2 sind nicht falsifizierbar. Die
  Schicht, in der die kritischen Findings liegen, hat die schwächste
  Abdeckung; die gut abgedeckte Engine ist architektonisch bereits diszipliniert.
- **Empfehlung:** Die zehn PoCs aus Phase 2 als priorisierte Negativtests
  umsetzen (MCP-Add, Workspace-Auth, Session-Reuse, Inline-Agent,
  `securerest`, Workflow-Command, Memory-Purge, Session-Delete,
  Snapshot-/LLM-Secret, Restart/Expiry); Quarkus-Coverage messen und mit
  realistischer Schwelle gaten.

#### P3-F003 – Test-/Qualitätshygiene: Inventar, Catch-Gate, Coverage-Wahrheit, Supply Chain

- **Severity:** P3. **Confidence:** hoch. **Kategorie:** Qualitätspolitik.
- **Evidenz:** `run/count-tests.sh:12` (`MODULES=(engine workflow-runner
  quarkus cli)`; 182 Methoden/27 Dateien in Addons/Utils fehlen);
  `check-no-catch-exception.sh:6,13-14` (Warning-only, nur Engine; 36 Treffer
  in Engine, 101 in Quarkus, 75 im Runner); `run/check-coverage.sh:4-5`
  (0,78-Ausnahme) vs. `engine/pom.xml:126-162` (0,80); `run/e2e-security.sh:13`
  verweist auf nicht existierendes `webhook-guardrail/`;
  `.github/workflows/ci.yml` nutzt Actions per Tag, keine Scans/SBOM.
- **Impact:** Das Test-Inventar ist blind für 27 Dateien; „0 disabled“ ist
  korrekt, aber 35 Laufzeit-Skips erscheinen nicht als deaktiviert; der
  Catch-Guardrail ist wirkungslos; es gibt zwei Coverage-Wahrheiten; das
  Security-E2E-Skript bricht ab; Supply-Chain-Härtung fehlt.
- **Empfehlung:** Alle Module ins Inventar; Laufzeit-Skips zählen und
  fail-closed behandeln; Catch-Gate nach Cleanup scharf schalten oder
  entfernen; Coverage-Wert vereinheitlichen; `e2e-security.sh` reparieren
  oder entfernen; Actions per SHA pinnen, Dependency-/Secret-Scan/SBOM.

#### P3-F004 – UI/Client-Security: Auth-Inkonsistenz und DOM-XSS

- **Severity:** P2 (P1 bei exponierten Multi-User-Deployments).
  **Confidence:** hoch. **Kategorie:** UI/Client.
- **Evidenz:** `apps/reactflow/src/pages/Runs.tsx:48,144,157,173` (rohes `fetch`
  bzw. `EventSource` mit `X-QOC-User`, kein Bearer);
  `apps/reactflow/src/pages/HITL.tsx:51-56,88,103,119` (rohes `fetch` mit
  `X-QOC-User`); `apps/reactflow/src/pages/Observe.tsx:10` (ungenutzt, gleiches
  Muster); `apps/reactflow/shared/auth.ts:186-210` (zentraler `apiFetch`);
  `SessionAccessGuard.java:41-56` (`X-QOC-User` nur in `AuthMode.NONE`);
  `apps/reactflow/shared/markdown.ts:12-18` (escaped nur `&`, `<`, `>`; Link-Href
  ohne Quote-/Schema-Validierung); `ChatPage.tsx:417` und
  `apps/reactflow/core/src/main.ts:96,105` (`dangerouslySetInnerHTML` mit
  `renderMarkdown`); `shared/auth.ts:119-122` (Access-/Refresh-Token in
  `sessionStorage`).
- **Impact:** Im OIDC-Modus erhalten `Runs`/`HITL` 401, weil sie keinen
  Bearer-Token senden; die Seiten sind funktional kaputt. Ein Agent-/Tool-
  Output (WebFetch, Datei, MCP) kann über Markdown-Links `javascript:` oder
  Attribut-Injection in DOM-XSS umsetzen; bei `sessionStorage`-Tokens ist
  Token-Diebstahl möglich.
- **Empfehlung:** `Runs`/`HITL`/`Observe` auf `apiFetch`/`openSse` umstellen;
  `EventSource` durch fetch-basiertes SSE mit Authorization ersetzen;
  Markdown mit DOMPurify/React-Elementen rendern; URL-Schema-Allowlist;
  CSP ergänzen; Tokens kurzlebig im Memory oder HttpOnly-Cookie + BFF.
- **Quellen:** A3:P3-F107; A2:C-33/C-34.

#### P3-F005 – Observability ist prozesslokal und nicht alarmierbar

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Betrieb.
- **Evidenz:** `EngineMetrics.java:13-60` (Prozess-Counter, `observe` ruft
  `adder.reset()` und hält nur den letzten Wert; keine Histogramme);
  `/api/metrics` ist admin-only (`AdminResource.java:92-99`); kein
  `MeterRegistry`/Prometheus in `quarkus/src/main`; OTel-Metriken default aus
  (`application.properties:156`); Log-Level default DEBUG
  (`application.properties:160-166`); keine Alarm-/SLO-Definitionen.
- **Impact:** Keine Latenz-/Fehlerverteilung, keine Scrape-Schnittstelle,
  keine Aggregation über Instanzen; Zähler sind nach Neustart weg.
  DB-Latenz, Claim-Stau und Recovery-Fehler sind nicht alarmierbar.
- **Empfehlung:** Micrometer-Prometheus-Registry, echte Counter/Timer/
  Histogramme, Alert-Regeln (ready=false, Claim-Stau, Recovery-Fehler,
  DB-Fehler), Log-Level in Prod INFO, `/q/metrics` bereitstellen.

#### P3-F006 – Performance-Hot-Paths: Snapshot, Run-Liste, Message-Historie, LLM-Hilfsaufrufe

- **Severity:** P2. **Confidence:** mittel-hoch (Codebeleg, nicht gemessen).
  **Kategorie:** Performance.
- **Evidenz:**
  - **Snapshot:** `SnapshotService.java:34-36,59-68,111-143` (max. 2.000
    Dateien, 1 MiB/Datei, 20 MiB gesamt), Aufruf vor jedem Prompt
    (`Engine.java:1934`); bei 16 parallelen Prompts bis 320 MiB.
  - **Run-Liste:** `WorkflowRunJournal.scan:184-201` listet Sessions und lädt
    pro Run die vollständige Journal-Historie; `WorkflowResource.visibleRuns:
    486-500` zusätzlich eine Session-Abfrage pro Run.
  - **Message-Historie:** `SessionMessageResource.java:39-55` lädt alle
    Messages und fenstert erst danach.
  - **Session-Liste:** `AbstractJdbcSessions.java:224-231` (`select *` ohne
    Limit) + `Engine.listSessions:3076-3082` (Filter/Sort/Limit 25 in Java);
    der Index `session_owner_updated` (`V9`) wird nicht genutzt.
  - **LLM-Hilfsaufrufe:** `Engine.generateText:536-574` ruft den Provider
    direkt ohne `promptSlots`, Budget, Audit; `WorkflowResource:255-270` und
    `MemoryResource:170-190` nutzen es; `PermissionEngine.isHighRisk:59-81`
    ruft das DecisionModel pro Ask synchron auf.
- **Impact:** Latenz und DB-/Heap-Last wachsen mit Workspace-Größe,
  Session-/Run-Zahl und Message-Historie; `generateText` ermöglicht
  Kosten-/Quota-DoS außerhalb der Engine-Limits. Keine Messung vorhanden.
- **Empfehlung:** Snapshot opt-in/inkrementell/asynchron; Run-Snapshots als
  Projektion oder inkrementelles Journal-Loading; Message-Paging per
  Seq-Cursor; DB-seitiger Owner-Filter + Limit; gemeinsamer LLM-Semaphore/
  Rate-Limiter; Decision-Model-Timeout/Cache; Lasttest mit 16 parallelen
  Prompts und großem Workspace.

#### P3-F007 – Multi-Instance/HITL/SSE sind prozesslokal

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Betrieb/Concurrency.
- **Evidenz:** `EventBus.java:17-20` (In-Process-Maps),
  `WebQuestionSource.java:33-38` (In-Memory-Futures),
  `WebApprovalSource.java:41-48` (In-Memory-Pending/Decisions),
  `Engine.java:1004-1006` (`SessionWake` no-op),
  `WorkflowRunControl.java:13-23,50-52` (prozesslokal);
  `AbstractJdbcClaims.java:33-44` (Claims dagegen DB-atomar).
- **Impact:** Bei Lastverteilung sieht ein SSE-Client nur Events der Instanz,
  an der er hängt; eine auf Instanz A wartende Approval/Question kann über die
  UI auf Instanz B nicht aufgelöst werden; Workflow-Termination wirkt nicht
  über Instanzen. Execution-Koordination ist durabel, HITL-Delivery nicht.
- **Empfehlung:** Single-Instance explizit als Betriebsmodell dokumentieren
  und im Deployment erzwingen — oder Event-Bus/Question-/Approval-Wakeups
  über DB-Polling/Queue externalisieren; durable Cancellation-Flag.

#### P3-F008 – Backup/Restore fehlt; Retention ist alles-oder-nichts

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Betrieb/Daten.
- **Evidenz:** `DatabaseMigration.java:34-70` (Migration beim Start,
  forward-only, keine Validierung/Backup/Rollback);
  `RetentionService.start:84` (`if (sessionRetentionDays <= 0) return;` —
  dann laufen auch Audit-, Approval- und Cache-Purges nicht);
  `application.properties:108` (Session 7 Tage), `:256` (Audit 2 Tage);
  keine `pg_dump`/Backup-/Restore-Skripte in `run/`/`deploy/`;
  `P2-F013/P2-F019` (Approval-/Question-Reste).
- **Impact:** Fehlgeschlagene Migration oder versehentliches Löschen ist ohne
  PITR nicht rückholbar; `SESSION_RETENTION_DAYS=0` deaktiviert still das
  gesamte Housekeeping; 2 Tage Audit sind für Rechteentscheidungen kurz.
- **Empfehlung:** Backup-/Restore-Runbook und automatisierte DB-Snapshots;
  Migrationsschritt separat vom App-Start; Purge-Jobs entkoppeln; Audit-
  Retention an Compliancebedarf ausrichten; Restore-Test.

#### P3-F009 – Deployment-Härtung und Defaults sind inkonsistent

- **Severity:** P2. **Confidence:** hoch. **Kategorie:** Deployment.
- **Evidenz:** `start-host.sh:70-75` (`ENGINE_PERMISSION_DEFAULT=allow-all`,
  `ENGINE_SHELL_SANDBOX_ENABLED=false`); `start-secure.sh:55-57`
  (`deny`/`interactive`, aber Sandbox `false`);
  `deploy/docker-dev/docker-compose.yml:32-33,40` (allow-all, `0.0.0.0`);
  `deploy/aws-ecs-minimal/main.tf:240,250-251,291` (`0.0.0.0`,
  `ENGINE_STORAGE=memory`, `ENGINE_RECOVERY_ENABLED=false`,
  `desired_count=1`); `deploy/aws-ecs-minimal/Dockerfile.jvm:13`
  (`-Xms256m -Xmx512m`); `deploy/gcp-vm/qoc.service:13` (`-Xmx256m`).
- **Impact:** Der Convenience-Start ist de facto allow-all + keine Sandbox +
  Auth NONE; das Dev-Compose ist bei Exposition eine ungehärtete Remote-
  Admin-Shell; das ECS-Terraform verliert Session-/Event-Daten bei Neustart
  und hat keine HA; die Heap-Limits sind für 16 parallele Prompts knapp.
- **Empfehlung:** Startskripte auf least-privilege/Sandbox-on; Dev-Compose auf
  `127.0.0.1`; Memory-Mode nur als expliziten Demo-Modus; Ressourcenlimits,
  Healthcheck, Backup-Hook; Prod-Profil verweigert NONE bei Nicht-Loopback.

#### P3-F010 – Testportabilität: Docker- und Playwright-Abhängigkeiten

- **Severity:** P3. **Confidence:** hoch. **Kategorie:** Testbarkeit.
- **Evidenz:** `PostgresSupport.java:18-25` startet den Container
  unbedingt, ohne `disabledWithoutDocker`; sechs `@QuarkusTest`-Klassen ohne
  Profil hängen an DevServices-PostgreSQL (`application.properties:139`);
  `playwright.config.js:1` require't Playwright aus einem absoluten
  Home-Pfad; `run/e2e-security.sh:13` verweist auf ein fehlendes
  `webhook-guardrail/`.
- **Impact:** Contract-Tests schlagen ohne Docker fehl statt zu skippen;
  E2E/Security-Skripte sind nicht portabel; CI/Developer-Setup divergiert.
- **Empfehlung:** `disabledWithoutDocker`/Testcontainers-Profil; relative
  Playwright-Auflösung; fehlende Verzeichnisse reparieren oder Skripte
  entfernen; reproduzierbare Test-Profile.

### 3.3 Severity- und Statusübersicht

| Severity | Bestehende Findings (Referenz) | Neue Phase-3-Findings |
|---|---|---|
| P0 | `P2-F001`, `P2-F002` (jeweils exponiert) | — |
| P1 | `P1-F001/F002/F006/F008`, `P2-F003/F005/F006/F007/F008/F017/F019` | `P3-F004` (P1 bei Exposition) |
| P2 | `P2-F004/F009/F018/F020/F026-F034`, `P1-F003/F004` | `P3-F001/F002/F005/F006/F007/F008/F009` |
| P3 | `P2-F012/F013/F014/F015/F016/F021-F025`, `P1-F021-F026` | `P3-F003/F010` |

**Zählung:** 2 P0 (konditional), 15 P1, 22 P2, 18 P3 (inkl. Referenzen;
Doppelzählungen zwischen Phase 1/2 sind über die IDs aufgelöst).

---

## 4. Architektur- und Designurteil

**Urteil: Der Kern ist tragfähig; die Peripherie ist keine belastbare
Produktgrenze.**

**Stärken**

- **Mechanisch erzwungene Kernschichtung:** `ArchitectureTest` prüft
  Stage-Richtung, Adapter-Isolation, Zyklenfreiheit, `no Impl`,
  Standard-Streams und generische Exceptions (`ArchitectureTest.java:22-160`).
- **Ports/Adapter mit Contract-Tests:** dieselben Verträge gegen Memory,
  SQLite und PostgreSQL; seltene, wertvolle Eigenschaft.
- **Sealed Types und Wertvalidierung:** `SessionEvent`, `Message`,
  `ToolOutcome`, `EngineResult`, `StepResult`; IDs validieren an den Grenzen.
- **Fehlersemantik:** typisierte Fehler und Ergebnis-Typen statt `null`-
  Sentinel; Kanaltrennung im PermissionEngine.
- **Workflow-Reproduzierbarkeit:** Run bindet Definition-Version, Content-Hash
  und Agent-Config-Hash; Resume validiert sie.
- **Testbasis:** 2.173 Methoden/389 Dateien; echte Invarianten-Tests für
  Permission, Tool-Kette, Recovery, Coordinator, Subagent-Parallelität.

**Schwächen**

- **Quarkus-`Engine` ist ein God Object:** 3.598 Zeilen, 113
  `@ConfigProperty`, monolithisches `wire()`, direkte Adapter-Erzeugung. Jede
  Änderung hat hohes Regressionsrisiko; die Testabdeckung ist niedrig
  (`P3-F002`).
- **Zweite Ausführungsebene ohne gleiche Garantien:** Der Workflow-Runner
  führt deterministische Shell-/JDBC-/Datei-Nodes ohne Engine-Permission-
  Gate/Sandbox aus (`P2-F007`); die Tool-Allow-List ist nur Prompt-Sicht
  (`P1-F007`).
- **Addon-/Wiring-Duplikate:** ServiceLoader im Core plus CDI/Reflexion im
  Host; gleiche Tool-Familien an zwei Orten, Fehler werden geschluckt
  (`P1-F015`).
- **`engine-only` ist eine Quellen-Ausschlussliste, keine Modulgrenze**
  (`P1-F016`), mit `maven.test.skip=true`.
- **Tote Abstraktionen:** `qoc-plugin-api` ohne Konsument/Provider;
  `StorageConfig`-Overrides nicht verdrahtet; `Coordinator` im direkten
  Prompt-Pfad ungenutzt (`P1-F022/F024`).
- **ArchUnit endet an der Modulgrenze:** Für `quarkus`/`workflow-runner` gibt
  es keine vergleichbaren Schicht-/Zyklusregeln; die Peripherie ist
  architektonisch ungeschützt.
- **Event-Log ist nicht die vollständige Historie:** Chat liegt in
  `session_message`; viele Events werden nie emittiert; kein
  Projection-Rebuild (`P1-F017`).

---

## 5. Security- und Datenurteil

**Urteil: Für Single-User-Loopback mittel; für Multi-Tenant/exponiert hoch,
bis die P0/P1-Klassen geschlossen sind.**

- **Die gefährlichsten Flächen sind administrative Neben-Eingänge, nicht die
  Agenten-Tools:** MCP-Management (`P2-F001`), Workspace-Settings
  (`P2-F002`), Workflow-Authoring (`P2-F007`), Agent-Store/Dateitools
  (`P2-F005/F006`). Die Permission-Kette im Agenten-Loop ist dagegen
  vergleichsweise gut getestet.
- **Autorisierung ist inkonsistent:** `SessionAccessGuard` ist ein guter
  zentraler Baustein, wird aber nicht von jedem Endpunkt genutzt; MCP,
  Agent-Store und Workflow-Run sind die sichtbarsten Lücken.
- **Secret-at-rest ist an mehreren Stellen ungelöst:** Credentials,
  Workflow-JSON, LLM-Trace, Snapshots, Tool-Cache. `P2-F017-F020`.
- **UI verschärft die Lage:** `Runs`/`HITL` umgehen den Auth-Wrapper; im
  OIDC-Modus brechen sie. Markdown-Links sind eine DOM-XSS-Senke; Tokens
  liegen in `sessionStorage` (`P3-F004`).
- **Datenintegrität:** Event-Sourcing, Claim-/Sequenz-Atomizität und
  Memory-Scope sind strukturell solide. Die Schwächen liegen in Löschung,
  Projektionen, Audit und Retention (`P1-F017`, `P2-F019/F024`, `P3-F008`).
- **Kein verifizierter Runtime-Exploit:** Die P0/P1-Bewertungen sind
  statisch; Ausnutzbarkeit, OIDC-Validierung, Sandbox-Escape und DB-At-Rest
  sind offen.

---

## 6. Test-, Betriebs- und Performanceurteil

### 6.1 Testqualität

- **Stark:** Port-Contract-Tests gegen Memory/SQLite/Postgres, ArchUnit,
  Permission-/Tool-/Recovery-/Coordinator-/Workflow-HITL-Tests,
  Session-Isolation, Proxy-Spoofing, Basic-Auth, Patch-/Pfad-Policies.
- **Schwach:** Keine Negativtests für die P0/P1-Host-Pfade; Quarkus-Coverage
  35,39 %/25,85 %; `McpClientResource` 0 %; `EngineResult.Paused` 0 %;
  UI-/E2E-/Native-/Multi-Instance-Tests fehlen im CI.
- **Täuschend:** „0 disabled“ ist korrekt, aber 35 Tests skippen per
  `Assumptions`; das Inventar zählt nur vier Module und keine Skips.
- **Flakiness:** 44 `Assumptions`-Stellen, mehrere feste `Thread.sleep`
  (u. a. 60 s/5 s); Testcontainers ohne Docker-Skip; Playwright mit absolutem
  Pfad.

### 6.2 Betrieb

- **Positiv:** Health/Readiness prüfen DB und Workspace; JSON-Logging,
  Rotation, Migrations beim Start, Workflow-Recovery, Retention-Invariante
  „Audit nie aggressiver als Session“; systemd-Unit mit
  `NoNewPrivileges`/`ProtectSystem`.
- **Negativ:** Kein Backup/Restore/PITR; forward-only Migrationen; kein
  Prometheus/Histogramme/Alarme; Retention alles-oder-nichts; Multi-Instance-
  HITL/SSE prozesslokal; Dev-Compose 0.0.0.0/allow-all/Docker-Socket;
  ECS Memory-Storage/Recovery aus/`desired_count=1`; Startskripte ohne
  Sandbox.
- **Deployment-Realität konterkariert Security-Defaults:** Der Convenience-
  Start ist allow-all + Sandbox aus + Auth NONE; die sicheren Defaults aus
  `application.properties` gelten nur im Container/Prod-Pfad.

### 6.3 Performance

- **Belegt (Code, nicht gemessen):** Snapshot vor jedem Prompt (bis 20 MiB),
  Run-Liste N+1/Replay, volle Message-Historien, Session-Full-Scan,
  `generateText` ohne Slots/Budget, DecisionModel pro Ask, unbounded
  Prozess-/SSE-Ausgaben, SQLite-JVM-Write-Lock.
- **Positive Begrenzungen:** Prompt-Slots 16, Tool-Parallelität 8,
  Subagent 4, Output-Bounding 2.000 Zeilen/50 KiB, Snapshot 20 MiB,
  Datei-/HTTP-Limits, gedeckelter SSE-Backoff im Client.
- **Ungemessen:** Heap, GC, p95/p99, Durchsatz, Multi-Instance, große
  Workspaces, langsame SSE-Clients. Es gibt keine Benchmarks/Lasttests.

---

## 7. Widersprüche und offene Fragen

### 7.1 Aufgelöste Widersprüche

| # | Widerspruch | Auflösung | Beleg |
|---|---|---|---|
| W1 | A1: 1.991 Tests/362 Klassen; A3: 2.173 Tests/389 Dateien | **Beides korrekt, unterschiedlicher Scope:** 1.991/362 in engine+quarkus+runner+cli; 182/27 in Addons+Utils; Summe 2.173/389. | Zählung `@Test` |
| W2 | „0 disabled“ vs. 35 Skips | **Kein `@Disabled`**, aber 44 `Assumptions`-Stellen und 35 Surefire-Skips (OIDC/LLM/E-Mail/bwrap). | `@Disabled`-Suche 0; Surefire |
| W3 | A1: Frontend „solide“; A3/A2: `Runs`/`HITL` ohne Auth, Markdown-XSS | **Beides:** zentraler `apiFetch`/`openSse` existiert, aber mehrere Seiten umgehen ihn; `renderMarkdown` ist eine XSS-Senke. | `P3-F004` |
| W4 | A1 C-18: Memory-Version per-JVM | **Falsch:** `AbstractJdbcMemoryStore.version()` liest `memory_version` aus der DB; AtomicLong nur Fallback. | Phase 2 §5 W15 |
| W5 | P2-F001/P2-F002 P0 vs. P1 | **Konditional:** P0 in exponierten Deployments, P1 im Loopback-Default. | Phase 2 §2.1 |
| W6 | Coverage 0,80 vs. 0,78 | **Zwei Quellen:** POM-Gate 0,80; `check-coverage.sh` dokumentiert 0,78-Ausnahme, ist aber nicht in CI. | `P3-F003` |
| W7 | „Workflow-HITL funktioniert“ vs. Multi-Instance-Bruch | **Lokal/getestet ja; cross-instance nein:** `WorkflowRunControl` ist prozesslokal. | `P2-F033`, `P3-F007` |
| W8 | „MCP-Prozess kann sandboxed werden“ vs. Realität | **Korrektur:** Host verdrahtet `JdkProcessRunner` für MCP; keine Sandbox. | Phase 2 §5 W11 |
| W9 | „Claims/Execution sind durabel“ vs. „HITL/SSE prozesslokal“ | **Beides:** Claims DB-atomar; Live-Events/Question-/Approval-Futures in-process. | `P3-F007` |
| W10 | „Retention räumt auf“ vs. „Löschung unvollständig“ | **Teilweise:** Session-/Audit-Retention existiert, kaskadiert aber nicht über alle Artefakte; `sessionRetentionDays<=0` deaktiviert alles. | `P2-F019`, `P3-F008` |

### 7.2 Offene Fragen

1. **Ist Multi-Instance ein erklärtes Produktziel?** Wenn ja, müssen
   EventBus, HITL-Antworten, Question-Futures und Workflow-Control
   externalisiert werden; wenn nein, muss Single-Instance im Deployment
   erzwungen und dokumentiert werden.
2. **Welche Backup-/PITR-Erwartung gibt es?** Das Repo enthält kein
   ausführbares Backup-/Restore-Tooling.
3. **Ist die Markdown-XSS-Kette im Browser ausnutzbar?** Die Code-Senke ist
   belegt; CSP/Browser-Kontext wurden nicht geprüft.
4. **Soll `security.mode`/`trustedProxies` aus Workspace-Settings komplett
   verschwinden?** Phase 2 empfiehlt ja; eine Produktentscheidung steht aus.
5. **Wie soll die Quarkus-Coverage-Schwelle aussehen?** 35,39 % sind der
   Ist-Stand; ein 0,80-Gate wäre sofort rot.
6. **Sollen OIDC-/Live-LLM-Tests im CI mit Secrets laufen?** Derzeit skippen
   sie; ein separater Nightly-Job wäre möglich.
7. **Ist Native+SQLite ein unterstützter Modus?** Die Flyway-Location-Wahl
   ist im Native-Pfad nicht dialektabhängig erzwungen.
8. **Fängt der produktive `ExecutionRunner` alle Exceptions?** Dann wäre
   `P2-F026` (Coordinator ohne `finally`) nur theoretisch; der Core-Coordinator
   fängt nichts.
9. **Sind die 2 Tage Audit-Retention ausreichend?** Für Incident-Forensik und
   Rechteentscheidungen erscheinen sie kurz.
10. **Sind die Deployment-Artefakte (Compose vs. Terraform) konsistent?**
    Das Compose startet PostgreSQL/Redis, das Terraform nutzt Memory; Redis
    wird im Java-Code nicht referenziert.

---

## 8. Priorisierte Roadmap

Die Roadmap priorisiert nach Risiko, nicht nach Modul. Jede Maßnahme nennt die
abzusichernden Findings und eine prüfbare Abnahme. Aufwand: S ≤ 1 Tag,
M 2–5 Tage, L > 1 Woche (grobe Schätzung).

### P0 – sofort (0–14 Tage)

1. **MCP-Management abschalten oder hart absichern.**
   - Findings: `P2-F001`, `P3-F002`.
   - Maßnahme: Endpoint per Default aus; Admin-Rolle + Feature-Gate; lokale
     Server nur aus signierter Allowlist; keine freie `command`-Liste; kein
     Persistieren ungeprüfter Kommandos; `SandboxedProcessRunner`.
   - Abnahme: Anonymer/nicht-admin Request → 401/403;
     `engine.addon.mcp.enabled=false` deaktiviert auch den Management-
     Endpoint; `command:["sh","-c","id"]` führt nichts aus.
   - Aufwand: M. Risiko: hoch. Confidence: hoch.

2. **Workspace-Settings als Security-Grenze entfernen.**
   - Findings: `P2-F002`, `P1-F005`.
   - Maßnahme: `auth.password`, `security.mode`, `trustedProxies`, MCP-
     Prozessdefinitionen ausschließlich global/admin; Projektdatei für diese
     Keys ablehnen; `engine.settings.workspace-enabled=false` als
     Produktionsdefault.
   - Abnahme: Projekt-`settings.json` mit `mode=none` ändert den Auth-Modus
     nicht; Test mit schreibbarem Workspace.
   - Aufwand: S. Risiko: hoch. Confidence: hoch.

3. **Approval-Pause/Resume und `EngineResult`-Mapping reparieren.**
   - Findings: `P1-F001/F002`, `P3-F002`.
   - Maßnahme: `EngineResult.Paused/Failed/Cancelled/Busy` typbasiert auf
     `TurnOutcome` abbilden; `pausedPrompts` beim Pausieren befüllen oder aus
     der Session-Projektion lesen; `resume()` mit Approval-ID; HTTP-Status
     und Retryability erhalten.
   - Abnahme: E2E „Prompt → Approval → Paused → Resume → Completed“;
     `Failed` bleibt `Failed`, `Cancelled` bleibt `Cancelled`;
     `TurnOutcome.Paused` ist nicht mehr 0 % bedeckt.
   - Aufwand: M. Risiko: hoch. Confidence: hoch.

4. **Workflow-Ausführung, Agent-Store und Dateitools absichern.**
   - Findings: `P2-F003/F005/F006/F007`.
   - Maßnahme: Workflow-Authoring admin-/trust-gated; deterministische Nodes
     unter Permission-Policy/Sandbox; Agent-Store-Create admin-only;
     per-Session-`FileAccess` statt globalem Workspace.
   - Abnahme: Workflow-`command:"id"` als Nicht-Admin blockiert;
     `POST /api/agents` als Nicht-Admin 403; Agent A kann `user-ws/B` nicht
     lesen.
   - Aufwand: M–L. Risiko: hoch. Confidence: hoch.

5. **Token-Egress/SSRF und Secrets stoppen.**
   - Findings: `P2-F008/F009/F017/F019/F020`.
   - Maßnahme: `securerest` default aus + Ziel-Allowlist + issued Token;
     DNS-aware Egress für Web-Tools/Remote-MCP; Credentials/Workflow-
     Passwörter verschlüsseln; Session-Delete kaskadierend; Snapshots/LLM-
     Traces default aus oder redigiert/verschlüsselt.
   - Abnahme: Kein rohes OIDC-Token an nicht-allowlistete Ziele; Sentinel-
     Secret nicht in `snapshot_file`/`llm.log`; Session-Delete hinterlässt
     keine Artefakte.
   - Aufwand: M. Risiko: hoch. Confidence: hoch.

6. **UI-Auth und DOM-XSS schließen.**
   - Findings: `P3-F004`.
   - Maßnahme: `Runs`/`HITL`/`Observe` auf `apiFetch`/`openSse`; fetch-
     basiertes SSE mit Bearer; Markdown mit DOMPurify/React-Elementen;
     URL-Schema-Allowlist; CSP; Token-Storage härten.
   - Abnahme: OIDC-E2E öffnet Runs/HITL erfolgreich; `javascript:`-Link
     rendert nicht; kein `dangerouslySetInnerHTML` mit ungeprüftem Markdown.
   - Aufwand: M. Risiko: hoch. Confidence: hoch.

### P1 – kurz- bis mittelfristig (14–45 Tage)

1. **Datenkonsistenz/Event-Modell** (`P1-F017`, `P2-F024`, `P3-F008`):
   Projection-Rebuild, Transaktion/Outbox für Journal+Projektion,
   Tool-/Approval-Events, `idle_outcome` lesen, Retention entkoppeln.
2. **Recovery/Coordinator/Claim** (`P2-F026/F027/F028`): `try/finally`,
   Claim-Zeit als Lease-Quelle, Owner/Principal rekonstruieren, Tests mit
   werfendem Runner.
3. **Multi-Instance-Entscheidung** (`P3-F007`): Single-Instance erzwingen
   oder EventBus/Question/Approval/Workflow-Control externalisieren.
4. **Observability** (`P3-F005`): Micrometer/Prometheus, Histogramme,
   Alert-Regeln, Log-Level, `/q/metrics`.
5. **Performance-Baseline** (`P3-F006`): Snapshot opt-in/inkrementell,
   Run-List-Projektion, Message-Paging, Session-Liste DB-seitig,
   LLM-Semaphore/Decision-Cache; Lasttest.
6. **Backup/Restore/Migration** (`P3-F008`): PITR, separates Migrations-
   skript, Purge-Entkopplung, Restore-Test.
7. **Deployment-Härtung** (`P3-F009`): Startskripte least-privilege/Sandbox-
   on, Dev-Compose loopback, Memory-Mode nur Demo, Ressourcenlimits/Health.
8. **CI/Test-Gates** (`P3-F001/F002/F003/F010`): Frontend/TUI/E2E/Native/
   `engine-only` in CI; Quarkus-Coverage; Negativtests für P0/P1; Addons ins
   Inventar; Catch-Gate; Playwright/Docker portabel; `e2e-security.sh`
   reparieren.

### P2 – mittelfristig (45–90 Tage)

1. **Ownership relational** (`P1-F012`): Owner-Spalten mit Index/FK,
   DB-seitige Filter, Migration der JSON-Owner.
2. **Agenten-/Addon-Konsolidierung** (`P1-F015/P1-F019/P1-F022`): eine
   Agenten-SSOT, ein Registrierungspfad, `Engine` weiter zerlegen, tote
   Abstraktionen entfernen/verdrahten.
3. **UI-XSS/Client-Härtung** (`P3-F004`): Sanitizer, CSP, Token-Storage,
   zentraler 401-Refresh, `--token` nicht via argv.
4. **Qualitäts-/Supply-Chain-Hygiene** (`P3-F003`): SHA-Pinning,
   Dependency-/Secret-Scan, SBOM, Container-/Native-Build.
5. **Native/SQLite/Deployment** (`P2-F022`, `P3-F010`): dialektabhängige
   Flyway-Location, Docker-lose Testprofile, Native-Build verifizieren.
6. **Dokumentations-/Semantikkorrekturen** (`P1-F024`, Phase 2 §5):
   MCP-Sandbox, Memory-Version, AskMode, Coverage-Wahrheit, StorageFactory.

---

## 9. Analysegrenzen

- **Keine Laufzeitverifikation:** Keine `mvn test`/`mvn verify`, Playwright-,
  UI-, Native- oder Container-Builds; alle Aussagen sind statisch, sofern
  nicht als vorhandener Build-Report gekennzeichnet.
- **Vorhandene Reports, nicht neu erlaufen:** JaCoCo/Surefire-Zahlen aus
  `engine/target`, `quarkus/target`, `workflow-runner/target` (Stand
  2026-12-06) sind provisorisch; frische Läufe können abweichen.
- **Keine Exploits:** Keine Runtime-Exploits, OIDC-/JWKS-/Audience-Prüfung,
  DB-At-Rest-, Backup-, Multi-Instance-, Sandbox-Escape- oder CSRF-Tests.
- **Keine Performance-Messung:** Keine Benchmarks, Heap-Dumps, GC-Logs,
  Lasttests oder Profiling-Daten; Performanceaussagen sind INFERIERT.
- **Keine UI-Laufzeit:** Keine Browserprüfung, kein Accessibility-Audit,
  keine XSS-/CSP-Prüfung, kein echter OIDC-Login.
- **Keine Native-/Deployment-Verifikation:** Native-Profile,
  GraalVM-Reflection, Terraform, Dockerfiles und Systemd-Units wurden nur
  gelesen, nicht gebaut/gestartet.
- **Keine vollständige Factory-Tiefe:** 54 Dateien unter `factory/`; nur
  Gate-/Check-/DB-/Datei-Pfade wurden geprüft.
- **`oc/` und Markdown außerhalb `docs/analysis*`** wurden nicht gelesen.

---

## 10. Abschluss

**Analyse vollständig für die Phasen 1–3 – mit klaren Restgrenzen.**

Die konsolidierte Analyse vereinigt drei unabhängige Läufe, löst die
ID-Kollisionen auf und dokumentiert die verbleibenden Widersprüche. Der
Engine-Kern ist architektonisch tragfähig und besser getestet als der
Durchschnitt; die Produktgrenzen (MCP-Verwaltung, Workspace-Settings,
Workflow-Authoring, Agent-Store/Dateitools, Secrets-at-rest, UI-Auth) sind
jedoch nicht produktionsreif für Multi-Tenant- oder exponierte Deployments.

**Empfohlener erster Sprint:** P0-Pakete 1–6 aus §8, insbesondere
MCP-Management, Workspace-Settings, Approval-/Ergebnis-Mapping,
Workflow-/Agent-Store-/Datei-Grenzen, Token-Egress/Secrets und UI-Auth/XSS.
**Erster PR-Zuschnitt:** ein Security-Hotfix-PR pro Paket, jeweils mit dem
zugehörigen Negativtest aus Phase 2/3; keine Sammel-PRs über mehrere
Trust Boundaries.
