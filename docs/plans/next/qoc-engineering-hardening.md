# Plan: QOC Engineering Hardening and Extensibility

> **Status:** In progress (2026-12-04) – P0 implemented; selected P1 started  
> **Date:** 2026-12-04  
> **Scope:** `qoc/` – `engine`, `workflow-runner`, `quarkus`, addons, docs, CI  
> **Goal:** Close the correctness, security, extensibility and operational gaps that
> currently slow down or endanger QOC – in a prioritized order with measurable
> acceptance criteria.
>
> **Implementation snapshot:** QP-01, QP-02, QP-03, QP-04, QP-07 and QP-10 are
> implemented (QP-07 base); QP-05, QP-06, QP-08, QP-09, QP-11, QP-12 and QP-13
> remain partial; QP-14 is open.
> See [§13](#13-umsetzungsstand-2026-12-04).
>
> **Non-goals:**
> - no UI redesign,
> - no new LLM provider,
> - no Kafka/Temporal runtime inside QOC,
> - no multi-tenant SaaS features,
> - no breaking HTTP API changes without a versioned migration.
>
> **Related plans:**
> [`active/hitl-implementation.md`](../active/hitl-implementation.md),
> [`active/async-approval.md`](../active/async-approval.md),
> [`active/rbac-implementation-plan.md`](../active/rbac-implementation-plan.md),
> [`active/saga-orchestration.md`](../active/saga-orchestration.md),
> [`active/subagent-crash-recovery.md`](../active/subagent-crash-recovery.md),
> [`done/hooks-guardrails.md`](../done/hooks-guardrails.md),
> [`done/qoc-weaknesses-remediation.md`](../done/qoc-weaknesses-remediation.md).

---

## 1. Ausgangslage

QOC ist architektonisch weit: reines Java-Core, Ports/Adapter, Event-Journal,
Claims, Inbox, Delivery-Transaktion, Compaction mit Epoche, Revert, ArchUnit und
Contract-Tests. Die offenen Punkte liegen weniger im Kern als in **Grenzen,
Erweiterbarkeit und Betrieb**:

| Befund | Beleg | Wirkung |
|---|---|---|
| Keine sichtbare CI-Konfiguration | kein `.github/` im Repo | Gates laufen nur lokal, Drift bleibt unentdeckt |
| Docs-Check referenziert, aber nicht vorhanden | `docs/meta/STATUS.md:86`, `docs/meta/README.md:114`; `docs/tools/check-docs.mjs` fehlt | Links/Status/Tabellen können still veralten |
| JaCoCo-Check an `verify` gebunden, AGENTS nennt `mvn test` | `engine/pom.xml:144-158`; `AGENTS.md` | 80-%-Gate wird im Alltag nicht zwangsläufig ausgeführt |
| `quarkus.Engine` ist eine God-Class | aktuell 4.021 Zeilen | hohe Änderungsrisiken, schlecht testbar |
| `QocEngine` ist eine große Facade | aktuell 2.035 Zeilen, viele `create`-Overloads | Ergonomie und Testbarkeit leiden |
| Direktes SQL / PG-spezifische Retention in `quarkus.Engine` | `review.md` H1/H8 | SQLite-Retention schlägt still fehl |
| Hooks nur auf Tool-Ebene | `core/contract/tool/Hooks.java:4-11` | Guardrails/PII/Audit können Modell- und Agent-Grenzen nicht sauber abdecken |
| Subworkflow-Semantik implizit | `SubWorkflowExpander` inlined; `handleSubworkflow` startet verschachtelt | Crash/Resume/Cancel sind nicht explizit modelliert |
| HITL ist weit, aber nicht vollständig | `active/hitl-implementation.md:20-33` | Deadline/Assignee/Email/durable Task fehlen |
| Metriken ad-hoc | `review.md` A8/L8 | keine einheitliche Observability, keine Korrelation |
| Agent-Config nicht im Run gepinnt | `WorkflowDefinition.Agent` hat keinen `contentHash` | Resume kann nach Agent-Änderung andere Semantik sehen |
| Workflow-Format ist ReactFlow-primär | `WorkflowDefinition.java:18` | semantische Validierung und Portabilität sind an UI-Form gekoppelt |
| PII/GDPR fehlt | `docs/engineering/workflow.md:157-176` | Compliance-Anforderungen sind nicht abgedeckt |

Dieser Plan ändert **nur QOC**. Er ist so geschnitten, dass jeder Arbeitsblock
einzeln grün werden kann und keinen großen Big-Bang voraussetzt.

---

## 2. Überblick: Priorisierung und Aufwand

Aufwand ist Netto-Entwicklungsaufwand (Personentage, PD), ohne Review-/CI-Wartezeit.
Größen: **S** = 1–2 PD, **M** = 3–5 PD, **L** = 6–10 PD.

| ID | Arbeitsblock | Prio | Aufwand | Abhängig von | Ergebnis |
|---|---|---|---|---|---|
| QP-01 | CI und Qualitätsgates | **P0** | 2–3 PD (S) | – | Jeder Push prüft Build, Tests, Coverage, Docs, Testinventar |
| QP-02 | Dokumentation wahrheitsgemäß und prüfbar | **P0** | 2–3 PD (S) | QP-01 | Keine widersprüchlichen Statusaussagen, keine toten Links |
| QP-03 | Persistenz-Grenze reparieren | **P0** | 3–4 PD (M) | – | Retention/Purge portbasiert, SQLite korrekt |
| QP-04 | Security-Grenzentests | **P0** | 4–5 PD (M) | – | Pfad/Symlink/SSRF/Session-Isolation maschinell geprüft |
| QP-05 | Lifecycle-Hook-SPI | **P1** | 6–8 PD (L) | QP-01, QP-04 | Guardrails/PII/Audit/Observability an Agent-/Modell-/Tool-Grenzen |
| QP-06 | Durable Subworkflow-State-Machine | **P1** | 5–7 PD (L) | QP-03 | Parent/Kind-Runs explizit, crash- und cancel-fest |
| QP-07 | HITL Operator-Abschluss | **P1** | 4–5 PD (M) | QP-03, `active/hitl-implementation.md` | Deadline/Assignee/Kanal/durable Task |
| QP-08 | MetricsPort und Korrelation | **P1** | 3–4 PD (M) | QP-05 | Einheitliche Metriken, keine Ad-hoc-Zähler |
| QP-09 | `quarkus.Engine` splitten (Phase 1) | **P1** | 5–7 PD (L) | QP-03 | `Engine` < 800 Zeilen, testbare Services |
| QP-10 | Agent-Config im Run pinnen | **P1** | 2–3 PD (S) | – | Resume nutzt exakt die gestartete Agent-Config |
| QP-11 | Kanonisches Workflow-Dokument | **P2** | 6–9 PD (L) | QP-06, QP-10 | Semantisches IR + ReactFlow-Projektion, fail-closed |
| QP-12 | PII/GDPR-Addon | **P2** | 8–10 PD (L) | QP-05 | Redaction, Audit-Chain, Export/Delete mit Tombstones |
| QP-13 | Externe Durable-Execution-SPI | **P2** | 5–7 PD (L) | QP-06, QP-08 | QOC als embedded/service/external-fähiger Kern |
| QP-14 | Dead Code und Feature-Flags aufräumen | **P2** | 3–4 PD (M) | QP-02 | Keine „implementiert, aber unerreichbar“-Reste |

**Summe:** ca. **58–79 PD** (P0: 11–15, P1: 25–34, P2: 22–30).
Das ist als **Portfolio** zu lesen, nicht als ein einzelner Sprint. Die Wellen in
§8 schneiden es in lieferbare Abschnitte.

---

## 3. P0 – Sofort: Vertrauen und Korrektheit

### QP-01 – CI und Qualitätsgates

**Problem.** Es gibt kein sichtbares CI. `mvn test` ist der dokumentierte
Schnellpfad, aber der JaCoCo-`check` hängt an `verify`. Docs- und Testzahlen
können driften, ohne dass es auffällt.

**Änderungen.**
1. `.github/workflows/ci.yml` (oder äquivalenter CI-Provider) mit Matrix:
   - JDK 21, Maven-Cache,
   - `mvn -q -pl engine -am verify`,
   - `mvn -q -pl workflow-runner -am verify`,
   - `mvn -q -pl quarkus -am verify`,
   - `mvn -q -pl cli -am verify`.
2. `scripts/count-tests.sh`:
   - zählt `@Test`/`@Disabled` je Testklasse,
   - prüft Surefire-Default-Includes (`Test*`, `*Test`, `*Tests`, `*TestCase`),
   - `--check` vergleicht eine markierte Tabelle in `docs/meta/STATUS.md` oder
     einer eigenen Inventardatei.
3. `docs/tools/check-docs.mjs`:
   - prüft relative Links, Markdown-Anker und Tabellen-Marker,
   - prüft, dass jede Zeile mit Status `implemented` einen Code-/Test-Link hat,
   - schlägt bei fehlenden Dateien oder toten Links fehl.
4. `scripts/check-no-catch-exception.sh` in CI aufnehmen; bestehende Treffer
   entweder fixen oder mit Begründung in eine Allowlist.
5. `AGENTS.md` angleichen:
   - schneller Loop: `mvn test`,
   - Freigabe-Gate: `mvn verify`,
   - Coverage-Gate ist `verify`, nicht `test`.

**Tests.**
- CI lokal mit `act` oder einem Trockenlauf der Skripte.
- Docs-Check gegen absichtlich gebrochenen Link (muss rot werden).
- Testzähl-Check gegen absichtlich umbenannte Testklasse (muss rot werden).
- `mvn -q verify` für alle Module grün.

**Akzeptanz.**
- Jeder Push/PR läuft Build + Tests + Coverage + Docs + Testinventar.
- Ein kaputter Link, eine nicht einsammelbare Testklasse oder Coverage < 80 %
  bricht den Build.
- `AGENTS.md` nennt exakt die Kommandos, die die CI ausführt.

**Risiken.** Erste CI-Läufe können flaky sein (DB/Testcontainers). Mit
`-Dquarkus.http.test-port=0` und ohne Netzwerkzugriffe bleiben die meisten
Tests deterministisch; Testcontainers-Jobs bekommen Docker-Socket.

---

### QP-02 – Dokumentation wahrheitsgemäß und prüfbar

**Problem.** `docs/meta/STATUS.md:31` sagt „POM gate not enforced“, während
`engine/pom.xml` einen JaCoCo-Check konfiguriert. `docs/engineering/workflow.md`
ist vom 2026-11-10 und listet PII/GDPR und Memory als „❌“, obwohl es dafür
inzwischen Addons gibt. `docs/tools/check-docs.mjs` wird an fünf Stellen
referenziert, existiert aber nicht.

**Änderungen.**
1. Status-Audit in:
   - `docs/meta/STATUS.md`,
   - `docs/meta/README.md`, `docs/meta/INDEX.md`,
   - `docs/engineering/workflow.md`,
   - `docs/guides/*.md`,
   - `docs/spec/README.md`, `docs/spec/CONVENTIONS.md`, `docs/spec/INVARIANTS.md`.
2. Jede Statuszeile bekommt:
   - `Status` (`implemented`/`partial`/`spec-only`/`experimental`),
   - `Evidence` (Klasse, Test oder HTTP-Endpunkt),
   - `Last verified` (Datum).
3. Widersprüche auflösen:
   - JaCoCo-Gate: existiert und hängt an `verify`;
   - HITL: implementiert, offene Punkte verweisen auf
     `active/hitl-implementation.md`;
   - Addons: Memory, Provenance, Undo, Guardrails, Email, Web, Worktree,
     Agent-Authoring korrekt listen;
   - PII/GDPR: `not implemented` oder auf QP-12 verweisen.
4. `docs/tools/check-docs.mjs` aus QP-01 als verbindlich aufnehmen; die
   Maintenance-Regel in `STATUS.md`/`CONVENTIONS.md` darauf umstellen.
5. Veraltete oder doppelte Dokumente entweder löschen oder mit
   `> **Historical (superseded by …)**` kennzeichnen.

**Tests.**
- Docs-Check grün.
- Stichproben: fünf „implemented“-Zeilen manuell gegen Code/Test prüfen.
- Keine Referenz auf nicht existierende Dateien (`check-docs.mjs`).

**Akzeptanz.**
- Keine widersprüchlichen Statusaussagen mehr.
- Jede „implemented“-Aussage ist mit einem Test oder einer Klasse belegt.
- „spec-only“ und „experimental“ sind klar getrennt.

---

### QP-03 – Persistenz-Grenze reparieren

**Problem.** `quarkus.Engine` und die `Durable*Source`-Klassen enthalten direktes
JDBC. Die Retention nutzt PostgreSQL-Syntax (`now() - interval '…'`), die in
SQLite still fehlschlägt. Das ist ein Korrektheitsfehler, kein Schönheitsfehler.

**Änderungen.**
1. Neue Ports in `engine/core/port/store`:
   - `PendingApprovalStore` (`create`, `find`, `resolve`, `deleteDecidedBefore`),
   - `QuestionStore` (`createPending`, `listPending`, `findByToken`, `resolve`,
     `deleteResolvedBefore`).
2. `ToolResultCache` um `int deleteCreatedBefore(Instant cutoff)` erweitern.
3. Implementierungen in `adapter/sql` und `adapter/sqlite`:
   - `SqlPendingApprovals`, `SqlitePendingApprovals`,
   - `SqlQuestions`, `SqliteQuestions`,
   - `SqlToolResultCache.deleteCreatedBefore`,
   - `SqliteToolResultCache.deleteCreatedBefore`.
4. `DurableApprovalSource`/`DurableQuestionSource` auf die Ports umstellen;
   Notification/Polling bleibt im Quarkus-Layer.
5. `Engine.purgeDecidedApprovals()`, `purgeToolResultCache()`,
   `purgeAuditLog()` rufen nur noch Ports auf.
6. ArchUnit-Regel in `quarkus`: `java.sql` nur in `..adapter..`; Health-Check
   als dokumentierte Ausnahme.
7. Migrations prüfen: `pending_approval.created_at` (SQLite `integer`,
   PostgreSQL `timestamptz`), `question_request`, `tool_result_cache`.

**Tests.**
- Contract-Tests für `PendingApprovalStore` und `QuestionStore` gegen
  In-Memory/SQL/SQLite.
- Retention-Test mit fixem `Instant`: alte Zeilen weg, neue bleiben.
- SQLite-Integrationstest: Purge läuft ohne Warnung.
- `grep`-Check: kein `now() - interval` außerhalb der Adapter.

**Akzeptanz.**
- Retention funktioniert in PostgreSQL **und** SQLite.
- Kein direktes SQL in `Engine` außer Readiness/Preflight (dokumentiert).
- ArchUnit ist grün.

---

### QP-04 – Security-Grenzentests

**Problem.** Die schwierigen Fehler liegen an Grenzen: Pfad-Traversal,
Symlink-Escape, SSRF, Session-Isolation, Shell-Scanner-Lücken. Unit-Tests mit
sauberen Eingaben finden sie nicht.

**Änderungen.**
1. `FileAccessSecurityTest`:
   - `..`-Traversal, absolute Pfade, Windows-Pfade,
   - Symlink im Workspace nach außen,
   - Granted-Directory read-only vs. read-write,
   - Race zwischen `realPath()` und Öffnen (best effort dokumentieren).
2. `WebFetchSsrfTest` / `SecureRestSsrfTest`:
   - Loopback, link-local, Metadata-IPs (`169.254.169.254`),
   - Redirect auf internes Ziel,
   - DNS-Rebinding (Host-Allowlist nach Auflösung prüfen),
   - Timeout/Größenlimit.
3. `HttpApiOwnershipTest`:
   - alle Session-Endpunkte (messages, question, permission, processes,
     tasks, tree, move, files) für fremden User → 403/404,
   - Admin-Bypass,
   - anonym/leerer Principal im Shared-Mode.
4. `PortableScannerTest`:
   - `$HOME`, `$(...)`, Backticks, `&&`/`;`/Pipe-Ketten,
   - dokumentieren, was der Scanner **nicht** kann; keine falsche Sicherheit.
5. MCP/A2A-Token-Tests:
   - Token-Weitergabe, Audience, Ablauf,
   - kein Token-Leak in Logs/SSE.
6. Gefundene Lücken fixen; verbleibende Risiken in `docs/guides/04-security.md`
   als „residual risk“ dokumentieren.

**Tests.** Die oben genannten Klassen; zusätzlich ein kleiner Fuzz-Test für
Pfadnormalisierung (z. B. jqwik oder ein deterministischer Seed-Korpus).

**Akzeptanz.**
- Adversarial-Suite ist grün.
- Jeder Session-Endpunkt hat einen Ownership-Test.
- SSRF- und Symlink-Tests würden bei Regression rot.
- Restrisiken sind dokumentiert, nicht verschwiegen.

---

## 4. P1 – Nächste Iteration: Erweiterbarkeit und Workflow-Semantik

### QP-05 – Lifecycle-Hook-SPI

**Problem.** `Hooks` kennt nur `beforeToolCall`, `afterToolCall` und
`evaluatePermission`. Guardrails, PII, Audit, Provenance, Metrics und
Cost-Tracking können damit nicht an der Modell- oder Agent-Grenze eingreifen.
Die vorhandenen `GuardrailContributor`/`GuardrailRegistry`-Pfade sind
tool-zentriert.

**Änderungen.**
1. Neues Paket `engine/core/contract/hook`:
   - `EngineHook` mit Default-Methoden:
     `beforeAgent`, `afterAgent`, `beforeModelCall`, `afterModelCall`,
     `beforeToolCall`, `afterToolCall`,
   - typisierte Context-Records (`BeforeAgentContext`, `AfterAgentContext`, …),
   - sealed `HookResult`: `Continue`, `Replace<T>`, `Reject(reason)`,
     `Retry(reason)`,
   - `HookFailurePolicy` (`ISOLATE`, `CHAIN_ABORT`).
2. Neues Paket `engine/runtime/hook`:
   - `HookRegistry` (thread-safe, stabile Ordnung, Snapshot-Semantik),
   - `CompositeHooks` für global + per-Agent,
   - `HookDiagnostics` (Name, Dauer, Fehler) für Observability.
3. Integration:
   - `QocEngine`/`Step`: `beforeModelCall`/`afterModelCall` um den
     Provider-Stream; `beforeAgent`/`afterAgent` um den Turn.
   - `ToolRuntime`: bestehende Tool-Hooks bleiben, werden aber über denselben
     Registry-Typ verdrahtet.
   - `ContextBuilder`: Hook darf Nachrichten/Tools **kopieren und ersetzen**,
     nie die laufende Transkription in-place mutieren.
4. Guardrails:
   - `GuardrailPhase` (`INPUT`, `OUTPUT`) einführen,
   - `GuardrailRegistry` liefert benannte Guardrails weiter,
   - `GuardrailHooksAdapter` mappt auf `beforeModelCall`/`afterModelCall`.
5. Invarianten bleiben im Kern:
   - Permission-Check **vor** Tool-Ausführung,
   - Journal **vor** Seiteneffekt,
   - genau ein terminales Event pro Call,
   - Hooks dürfen diese Reihenfolge nicht umgehen.

**Tests.**
- Ordnung: `order()` deterministisch, gleiche Ordnung bei gleichem Set.
- `Replace`/`Reject`/`Retry` an Modell- und Tool-Grenze.
- `ISOLATE` loggt und macht weiter; `CHAIN_ABORT` bricht ab.
- Guardrail blockt Modell-Input, bevor der Provider aufgerufen wird.
- Bestehende Permission-/Journal-Invarianten bleiben grün.
- Parallelität: zwei Sessions, keine Hook-Überkreuzung.

**Akzeptanz.**
- Guardrails laufen per Agent auf Input **und** Output.
- PII/Audit/Provenance können als Hooks implementiert werden, ohne
  `Step`/`ToolRuntime` zu ändern.
- Kein `Object`-Cast im Registry; Context und Ergebnis sind typisiert.
- Bestehende 1.191 Engine-Tests bleiben grün (Zahl nach Lauf aktualisieren).

**Risiken.** Hooks können Semantik verwässern. Deshalb: nur explizite
Interceptionspunkte, keine freie Mutation, Invarianten-Tests als Regressionsnetz.

---

### QP-06 – Durable Subworkflow-State-Machine

**Problem.** `SubWorkflowExpander` inlined Kind-Knoten; `handleSubworkflow`
startet zusätzlich eine verschachtelte Ausführung mit `parentRunId`. Damit gibt
es zwei Semantiken. Crash/Resume/Cancel eines Parent, der auf ein Kind wartet,
sind nicht explizit modelliert.

**Änderungen.**
1. Run-State erweitern:
   - `WorkflowRunSnapshot`/`WorkflowRunJournal` um `parentRunId`,
     `parentNodeId`, `childRunId`, `waitingSince`,
   - neuer Status `WAITING_CHILD` (routing-terminal, nicht stale-sweepbar).
2. Events:
   - `WorkflowChildStarted`, `WorkflowChildCompleted`, `WorkflowChildFailed`,
   - Verknüpfung im `WorkflowRunStarted` des Kindes.
3. `DefaultNodeDispatcher.handleSubworkflow`:
   - Kind-Run starten, Link schreiben, Parent in `WAITING_CHILD` parken,
   - bei Kind-Abschluss Parent mit Kind-Output fortsetzen,
   - bei Kind-Fehler Parent fehlschlagen (fail-closed) und HITL/Ticket öffnen.
4. `WorkflowExecutor`:
   - Parent-Resume über Link,
   - Cancel-Kaskade Parent → Kind,
   - Lock-Reihenfolge: Kind vor Parent (dokumentieren und testen),
   - unbekannter `workflowRef` → Validierungsfehler, kein stiller Skip.
5. `SubWorkflowExpander` nur noch für Authoring/Validierung verwenden; die
   Ausführung nutzt den expliziten Kind-Run.
6. Migration für Parent-Link-Spalten, falls die Stores sie noch nicht haben.

**Tests.**
- Spawn: Parent wartet, Kind läuft, Kind completes → Parent weiter.
- Kind-Fehler → Parent `FAILED`, Ticket.
- Crash zwischen Spawn und Link → Recovery erkennt den Zustand und fails closed.
- Cancel Parent → Kind wird gecancelt.
- Depth-Limit und Zyklus-Schutz.
- Zwei Parents mit demselben Kind-Workflow bleiben getrennt.

**Akzeptanz.**
- Kein Parent hängt unbegrenzt auf einem verlorenen Kind.
- `WAITING_CHILD` wird nicht als „stale“ gesweept.
- Kind-Output und Kind-Fehler sind im Parent sichtbar.
- `SubWorkflowExpander` wird nicht mehr als Ausführungsmechanismus verwendet.

---

### QP-07 – HITL Operator-Abschluss

**Problem.** HITL ist im Kern implementiert (Pause/Resume, Decisions, API, UI).
Offen sind laut `active/hitl-implementation.md`: Email-Kanal, Channel-Registry,
durable `human_task`-Tabelle, Deadline/Assignee-Enforcement und
„first decision wins“.

**Änderungen.**
1. `human_task`-Tabelle (neue Migration):
   - `id`, `run_id`, `node_id`, `assignee`, `status`, `deadline`,
     `decision`, `feedback`, `channel`, `created_at`, `decided_at`.
2. `DefaultNodeDispatcher.handleHitl`:
   - Task anlegen/lesen, nicht nur aus dem Journal ableiten,
   - `assignee` prüfen (Policy: `any`/`role`/`user`),
   - Deadline: konfigurierbar `reject`/`escalate`/`continue`,
   - Entscheidung idempotent (erste gewinnt).
3. `HitlChannel`-SPI:
   - `HttpSseChannel`, `EmailChannel`, `WebhookChannel`,
   - Fan-out, aber genau eine Entscheidung wird committed.
4. `EmailNotificationChannel` anbinden (existiert bereits, ist nicht verdrahtet).
5. REST:
   - `GET /api/hitl/tasks?status=OPEN&assignee=…`,
   - `POST /api/hitl/tasks/{id}/decide`,
   - `POST /api/hitl/tasks/{id}/reassign`.
6. Audit: jede Entscheidung mit Principal, Kanal, Zeitstempel.

**Tests.**
- Deadline abgelaufen → konfigurierte Aktion.
- Fremder Assignee → 403.
- Zwei Entscheidungen parallel → genau eine gewinnt, zweite ist idempotent.
- Email-Kanal verschickt und Entscheidung kommt zurück.
- Restart: Task bleibt offen und resume-fähig.

**Akzeptanz.**
- HITL überlebt Restart ohne Journal-Raten.
- Deadline und Assignee werden durchgesetzt.
- Email-Kanal funktioniert.
- Doppelte Entscheidungen sind sicher.

---

### QP-08 – MetricsPort und Korrelation

**Problem.** Metriken sind ad-hoc (`AtomicLong` in `QocEngine`), es gibt keine
einheitlichen Namen und keine Korrelation über Session/Step/Tool. A8 ist offen.

**Änderungen.**
1. `core/port/runtime/MetricsPort`:
   - `counter(name, tags)`, `gauge`, `timer`,
   - `NoOpMetrics`, `InMemoryMetrics` (Tests),
   - `MicrometerMetrics` im Quarkus-Adapter.
2. Instrumentierung:
   - `Coordinator`/`SessionExecution`: Queue-Länge, aktive Runs, Claim-Wartezeit,
   - `Recovery`: recovered/failed/skipped,
   - `Delivery`: promote/cancel/steer,
   - `Step`: Modell-Latenz, Tokens, Tool-Calls, Compaction,
   - `ToolRuntime`: Tool-Latenz, Fehlerklassen, Timeouts.
3. `CorrelationContext` explizit über Thread-Grenzen tragen (kein loses
   ThreadLocal); `sessionId`, `runId`, `stepNo`, `callId`, `toolName`.
4. `/api/metrics` mit stabilen Namen und Help-Texten.
5. `QocEngine`-Zähler durch `MetricsPort` ersetzen.

**Tests.**
- Fake-Metrics: erwartete Counter/Timer werden inkrementiert.
- Parallelität: zwei Sessions, korrekte Tags.
- NoOp-Default: keine NPE, keine Kosten.
- Quarkus: `/api/metrics` enthält die neuen Namen.

**Akzeptanz.**
- Keine Ad-hoc-`AtomicLong`-Metriken mehr im Engine-Pfad.
- Jede Metrik hat eine dokumentierte Bedeutung.
- Correlation-ID ist in Logs, SSE und Metriken konsistent.

---

### QP-09 – `quarkus.Engine` splitten (Phase 1)

**Problem.** `quarkus.Engine` ist aktuell 4.021 Zeilen und vereint Wiring,
Session-Lifecycle, Prompt-Loop, Subagenten, MCP/A2A, Retention, Workspace und
File-API. Das ist der größte Änderungsrisiko-Faktor im Repo.

**Änderungen.**
1. Strangler-Ansatz, keine Big-Bang-Extraktion:
   - `PromptExecutionService`: `runPrompt`-Loop, Preflight, Retry, Triage,
     Compaction, Budgets, Idle-Outcome.
   - `WorkspaceManager`: `user-ws`/ephemeral, `allowedBaseFor`, File-API,
     Snapshots.
   - `RetentionService`: `purgeExpiredSessions`, `purgeAuditLog`,
     `purgeDecidedApprovals`, `purgeToolResultCache`, Sweeps.
   - `SubagentOrchestrator`: Depth, Semaphore, Registry, Background, Wake.
   - `McpA2aService`: Discovery/Setup, getrennt von HTTP.
   - `SessionFacade`: die API, die `HttpApi` nutzt.
2. `Engine` bleibt Facade/Wiring, Ziel < 800 Zeilen.
3. Jede extrahierte Klasse bekommt Konstruktor-Injection (keine CDI-Felder)
   und einen Unit-Test mit Fakes.
4. `HttpApi` in Phase 2 nach Resource splitten (nicht Teil dieses WP).

**Tests.**
- Bestehende Quarkus-Tests bleiben unverändert grün.
- Neue Unit-Tests für `RetentionService` und `WorkspaceManager`.
- ArchUnit: keine Zyklen zwischen den neuen Services.

**Akzeptanz.**
- `Engine.java` < 800 Zeilen.
- Jede neue Service-Klasse < 500 Zeilen.
- Kein Verhalten geändert (Charakterisierungstests).

---

### QP-10 – Agent-Config im Run pinnen

**Problem.** Der Workflow-Content-Hash deckt eingebettete Agenten ab. Wenn
Agenten aus einem globalen Store kommen und sich nach dem Start ändern, kann ein
Resume eine andere Config sehen.

**Änderungen.**
1. Beim Run-Start die aufgelösten Agent-Configs kanonisieren und hashen.
2. `WorkflowRunStarted`/`WorkflowRunSnapshot` um `agentConfigHash` und eine
   kompakte Config-Referenz erweitern.
3. Resume lädt die gepinnte Config; bei Hash-Mismatch:
   - Default: fail closed mit klarer Meldung,
   - opt-in: Warnung + Neuauflösung.
4. `WorkflowDefinition.Agent` bekommt optional `contentHash` (für Export/Import).
5. Doku: „Run = Definition + Agent-Config + Input“.

**Tests.**
- Agent nach Start ändern → Resume nutzt alte Config.
- Hash-Mismatch → konfiguriertes Verhalten.
- Export/Import erhält den Hash.

**Akzeptanz.**
- Ein Run ist reproduzierbar, auch wenn der Agent-Store sich ändert.
- Mismatch ist sichtbar, nicht still.

---

## 5. P2 – Danach: Compliance und Plattform

### QP-11 – Kanonisches Workflow-Dokument

**Problem.** `WorkflowDefinition` ist ReactFlow-primär (`nodes` + `edges`).
Semantische Validierung, Versionierung und ein möglicher Export/Import sind
damit an die Editor-Form gekoppelt. `NodeData.extraFields` fängt Unbekanntes
zwar auf, aber es gibt kein explizites semantisches IR.

**Änderungen.**
1. `WorkflowDocument` als semantisches Modell:
   - `format`/`schemaVersion` (`qoc.workflow/v1`),
   - `id`, `name`, `version`, `status`, `contentHash`,
   - `nodes` mit typisierten Feldern (`agentRef`, `dependsOn`, `branches`,
     `joinType`, `hitl`, `subworkflow`, `end`),
   - `agents[]` mit `contentHash`,
   - `x-qoc-*`-Extension-Bag für Runtime-Hinweise.
2. `WorkflowDefinition` bleibt UI-DTO; ein `ReactFlowProjection`-Adapter
   übersetzt in beide Richtungen.
3. `GraphCompiler` validiert das semantische Dokument (nicht die UI-Form):
   - genau ein `end`, azyklisch, auflösbare Referenzen,
   - Budget-/Gate-Invarianten,
   - fail-closed Publishing.
4. `WorkflowJson`/Store:
   - Versionen unveränderlich, `contentHash` beim Publish,
   - `findByHash` für Resume,
   - Upcaster für ältere Versionen.
5. Verlustbehaftete Mappings dokumentieren und testen (z. B. UI-Positionen,
   Runtime-Hinweise, nicht abbildbare Felder).

**Tests.**
- Round-trip `WorkflowDocument` → ReactFlow → `WorkflowDocument`.
- Ungültige Dokumente werden abgelehnt (kein `end`, Zyklus, fehlende Ref).
- Publish füllt Hash und Status.
- Resume nutzt die gepinnte Version.
- Bestehende ReactFlow-Workflows laufen unverändert.

**Akzeptanz.**
- Ein Workflow kann ohne UI exportiert/importiert werden, ohne Semantikverlust.
- Validierung ist unabhängig von ReactFlow.
- Kein stiller Feldverlust; Erweiterungen sind namespaced.

**Hinweis.** QP-11 ist groß. Wenn QP-06 vorher startet, die neuen
Run-State-Felder so schneiden, dass sie in das spätere IR passen.

---

### QP-12 – PII/GDPR-Addon

**Problem.** QOC hat weder PII-Redaction noch GDPR-Export/Delete. Das
Event-Journal macht naives Löschen gefährlich (Projektionen, Blobs, Caches).

**Änderungen.**
1. Neues Addon `engine-addon-pii` (oder `engine-addon-guardrails` erweitern):
   - `PiiRedactionHook` für E-Mail, Telefon, Kreditkarte, Namen, Adressen,
   - konfigurierbare Masken (`[REDACTED]`, Hash, Typ),
   - Input- und Output-Phase,
   - keine In-place-Mutation der Live-Liste.
2. Audit:
   - `AuditTrail` mit Hash-Chain (`hashPrevious`, `hashPayload`),
   - Export/Verify-Endpunkt.
3. GDPR:
   - `GET /api/gdpr/export?subject=…` (Events, Messages, Artifacts),
   - `POST /api/gdpr/delete` schreibt `RedactionRequested` + `Redacted`-Events,
     überschreibt Payloads/Tombstones, löscht Blobs/Caches,
   - Projektionen werden aus dem Journal rebuildable gehalten.
3. Doku: was gelöscht wird, was als Tombstone bleibt, wie Export aussieht.
4. Tests:
   - PII wird vor dem Provider-Aufruf redigiert,
   - Delete hinterlässt keinen Klartext in DB/Blobs/Logs,
   - Audit-Chain verifiziert,
   - Export ist vollständig und maschinenlesbar.

**Akzeptanz.**
- Kein PII im Modell-Request bei aktivem Hook.
- GDPR-Delete ist nachweisbar, nicht nur ein HTTP-200.
- Audit-Chain erkennt Manipulation.

**Risiken.** GDPR-Löschung in einem Event-Log ist ein eigenes Design.
Tombstone-Semantik früh mit Legal/Compliance abstimmen; keine stillen
`DELETE FROM`-Aktionen.

---

### QP-13 – Externe Durable-Execution-SPI

**Problem.** QOC ist heute entweder embedded (Memory) oder Service
(SQLite/Postgres) mit eigenem Coordinator/Recovery. Wer Durability an einen
externen Orchestrator geben will, muss den Kern verzweigen.

**Änderungen.**
1. Port `DurableExecutionPort` (oder `ExecutionStepProvider`):
   - `claim(session)`, `step(session)`, `checkpoint(...)`, `complete(...)`,
     `fail(...)`, `resume(...)`.
2. Lokale Implementierung `LocalDurableExecution` (bestehender Coordinator).
3. Contract-Tests, die von jeder Implementierung erfüllt werden müssen:
   - Claim-Lease, Recovery, genau ein aktiver Run pro Session,
   - idempotenter Step, terminales Event.
4. Dokumentation:
   - Embedded-Modus (Memory, keine Recovery),
   - Service-Modus (SQL, Recovery),
   - External-Modus (Orchestrator besitzt Durability, QOC liefert Step).
5. Beispiel/Integrationstest mit einem Fake-Orchestrator, der Steps treibt.

**Akzeptanz.**
- Ein externer Orchestrator kann eine Session über den Port ausführen, ohne
  `QocEngine` zu ändern.
- Dieselben Contract-Tests laufen gegen lokal und Fake-extern.
- Modus ist in der Config explizit, nicht implizit.

---

### QP-14 – Dead Code und Feature-Flags aufräumen

**Problem.** Mehrere Features sind „implementiert“, aber nicht verdrahtet, oder
hinter Flags versteckt. Das erschwert Vertrauen und Wartung.

**Änderungen.**
1. Inventar aller Addons und `spec-only`-Features aus `docs/meta/STATUS.md`.
2. Für jede Position entscheiden:
   - **keep** (mit Test + Aufrufpfad),
   - **wire** (Aufwand schätzen, in QP überführen),
   - **remove** (Code, Tests, Docs, Config),
   - **experimental** (klar markieren, Flag-Default `off`, eigene Doku).
3. `mvn dependency:analyze` und ein einfacher Klassen-Referenz-Check
   (jdeps/grep) als Hinweis, kein Beweis.
4. Tote Konfigurationsschlüssel und `NoOp*`-Adapter prüfen: entweder
   Capability-Flag oder explizite `Unsupported`-Exception.

**Akzeptanz.**
- Keine Zeile „implemented“ ohne erreichbaren Aufrufpfad.
- Jedes experimentelle Feature ist als solches markiert.
- `mvn verify` bleibt grün.

---

## 6. Reihenfolge und Wellen

Die Wellen sind so geschnitten, dass nach jeder Welle ein nutzbarer,
prüfbarer Zustand entsteht.

### Welle 0 – „Vertrauen“ (ca. 1 Woche)

- **QP-01** CI und Gates.
- **QP-02** Docs-Wahrheit.
- Parallel: **QP-04** Security-Tests beginnen (Finding-Sammlung).

**Ergebnis:** Jeder Push ist geprüft; Status/Docs lügen nicht mehr; bekannte
Security-Lücken sind als Tests sichtbar.

### Welle 1 – „Korrektheit“ (ca. 1,5–2 Wochen)

- **QP-03** Persistenz-Grenze.
- **QP-04** Security-Tests abschließen und fixen.
- **QP-09** Engine-Split starten (Phase 1, erste Extraktionen).

**Ergebnis:** SQLite-Retention korrekt; Session-/Pfad-/SSRF-Grenzen getestet;
Engine wird kleiner, ohne Verhalten zu ändern.

### Welle 2 – „Erweiterbarkeit“ (ca. 2–2,5 Wochen)

- **QP-05** Lifecycle-Hook-SPI.
- **QP-08** MetricsPort (kann parallel zu QP-05 laufen, nutzt Hook-Diagnostics).
- **QP-07** HITL Operator-Abschluss (parallel, wenn die Migration frei ist).

**Ergebnis:** Guardrails/PII/Audit/Metrics können andocken; HITL ist
betriebstauglich; Metriken sind einheitlich.

### Welle 3 – „Workflow-Härte“ (ca. 2 Wochen)

- **QP-06** Durable Subworkflow-State-Machine.
- **QP-10** Agent-Config-Pinning.
- **QP-09** Engine-Split abschließen.

**Ergebnis:** Subworkflows sind crash-/cancel-fest; Runs sind reproduzierbar;
`Engine` ist wieder wartbar.

### Welle 4 – „Plattform“ (ca. 3–4 Wochen)

- **QP-11** Kanonisches Workflow-Dokument.
- **QP-12** PII/GDPR.
- **QP-13** Externe Durable-Execution-SPI.
- **QP-14** Dead Code/Feature-Flags.

**Ergebnis:** Portables Workflow-IR, Compliance, externe Orchestrierung und
ein ehrlicher Feature-Stand.

---

## 7. Aufwandssummary

| Priorität | Work Packages | Aufwand |
|---|---|---:|
| **P0** | QP-01 … QP-04 | **11–15 PD** |
| **P1** | QP-05 … QP-10 | **25–34 PD** |
| **P2** | QP-11 … QP-14 | **22–30 PD** |
| **Gesamt** | 14 Arbeitsblöcke | **58–79 PD** |

Die Spanne ist bewusst: Security-Tests und Hook-Integration können je nach
gefundenen Lücken bzw. bestehender Verdrahtung nach oben ausschlagen. Die
Schätzung ist **Netto-Entwicklung**, ohne Review, CI-Wartezeit und
Dokumentationsreview.

---

## 8. Definition of Done (für alle Arbeitsblöcke)

Ein Arbeitsblock ist nur „done“, wenn:

1. `mvn -q verify` im betroffenen Modul (und bei Engine-Änderungen in den
   Konsumenten) grün ist.
2. Neue/geänderte öffentliche Typen und nicht offensichtliche Semantik
   dokumentiert sind.
3. Tests Normalpfad, Grenzfall und die im Block genannten Invarianten abdecken.
4. Kein `catch (Exception)` ohne Begründung an einer neuen Grenze.
5. Keine stillen `null`-Sentinel; Fehler sind typisiert.
6. ArchUnit/Contract-Tests grün; bei neuen Ports gibt es einen Contract-Test.
7. Docs/Status aktualisiert und vom Docs-Check erfasst.
8. Kein toter Code, kein „implementiert“ ohne Aufrufpfad.
9. Der CI-Lauf ist grün; bei Security-Blöcken zusätzlich die Adversarial-Suite.

**Gesamt-DoD für diesen Plan:**

- CI ist Pflicht und grün.
- `Engine.java` < 800 Zeilen, `HttpApi.java` perspektivisch < 400 Zeilen.
- HITL, Subworkflow, Hooks, Metrics und Agent-Pinning haben je einen
  Integrationstest, der einen Crash/Restart oder eine parallele Entscheidung
  abdeckt.
- `docs/meta/STATUS.md` und `docs/engineering/workflow.md` sind konsistent.
- Es gibt eine aktuelle Feature-Inventur mit Evidenz.

---

## 9. Risiken und Gegenmaßnahmen

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Hook-SPI wird zu mächtig | Semantik wird unklar, Invarianten brechen | nur feste Interceptionspunkte, typisierte Ergebnisse, Invarianten-Tests |
| Engine-Split ändert Verhalten | Regressionen in Quarkus | Strangler, Charakterisierungstests, keine Big-Bang-Extraktion |
| Workflow-IR wird zu groß | Monate ohne Lieferung | QP-11 erst nach QP-06; ReactFlow bleibt funktionsfähig; schrittweise Adapter |
| GDPR-Tombstones sind rechtlich unklar | Compliance-Risiko | früh abstimmen; Export/Delete als eigenes Design dokumentieren |
| CI wird flaky | Gate wird ignoriert | feste Ports, Testcontainers, keine Netzabhängigkeit, Retry nur für Infrastruktur |
| Zuwenig Zeit für P0 | alte Schulden bleiben | P0 ist klein (11–15 PD) und explizit vor Feature-Arbeit |

---

## 10. Überlappung mit bestehenden Plänen

| Bestehender Plan | Überlappung | Umgang |
|---|---|---|
| `active/hitl-implementation.md` | QP-07 schließt die dort offenen Punkte | QP-07 verweist auf den Plan, dupliziert keine bereits erledigten Teile |
| `active/async-approval.md` | Tool-Approvals vs. Workflow-HITL | getrennt lassen; QP-07 betrifft Workflow-HITL |
| `active/rbac-implementation-plan.md` | QP-04 testet die RBAC-/Ownership-Grenzen | QP-04 ergänzt Tests, ändert keine Rollenlogik |
| `active/subagent-crash-recovery.md` | QP-06 betrifft Workflow-Subworkflows, nicht Tool-Subagenten | getrennt halten; gemeinsame Run-State-Helfer prüfen |
| `done/hooks-guardrails.md` | QP-05 erweitert Tool-Hooks um Lifecycle-Hooks | bestehende Guardrail-Registry weiterverwenden |
| `done/qoc-weaknesses-remediation.md` | QP-03/QP-09 setzen offene H1/H6/H8/H13 um | als Nachfolger zitieren, nicht neu erfinden |
| `active/qoc-app-plugin-platform.md` | QP-13 (Execution-SPI) und QP-11 (Workflow-IR) berühren Plugin-Grenzen | Reihenfolge: QP-11/QP-13 vor größeren Plugin-Erweiterungen |

---

## 11. Anhang: betroffene Dateien (grobe Karte)

| Bereich | Dateien |
|---|---|
| CI/Gates | `.github/workflows/ci.yml`, `scripts/count-tests.sh`, `docs/tools/check-docs.mjs`, `scripts/check-no-catch-exception.sh`, `AGENTS.md` |
| Persistenz | `engine/core/port/store/PendingApprovalStore.java`, `QuestionStore.java`, `ToolResultCache.java`; `engine/adapter/sql/*`, `engine/adapter/sqlite/*`; `quarkus/.../DurableApprovalSource.java`, `DurableQuestionSource.java`, `Engine.java` |
| Security | `engine/src/test/.../tool/fs/*`, `runtime/tool/web/*`, `runtime/tool/shell/PortableScanner*`, `quarkus/src/test/.../HttpApi*` |
| Hooks | `engine/core/contract/hook/*`, `engine/runtime/hook/*`, `runtime/step/Step.java`, `runtime/ToolRuntime.java`, `runtime/guardrail/*`, `runtime/QocEngine.java` |
| Subworkflow | `workflow-runner/runner/DefaultNodeDispatcher.java`, `WorkflowExecutor.java`, `WorkflowRunJournal.java`, `WorkflowRunSnapshot.java`, `SubWorkflowExpander.java`, Stores/Migrations |
| HITL | `workflow-runner/runner/DefaultNodeDispatcher.java`, `WorkflowRunJournal.java`; `quarkus/.../WorkflowResource.java`, `Hitl*`; neue `human_task`-Migration; `engine-addon-email` |
| Metrics | `engine/core/port/runtime/MetricsPort.java`, `engine/runtime/observability/*`, `engine/runtime/execution/*`, `runtime/step/Step.java`, `runtime/ToolRuntime.java`, `quarkus/.../Metrics*` |
| Engine-Split | `quarkus/.../http/Engine.java` + neue Services in `quarkus/.../http/service/` |
| Workflow-IR | `workflow-runner/model/WorkflowDefinition.java`, neues `WorkflowDocument.java`, `WorkflowJson.java`, `GraphCompiler.java`, `WorkflowExecutor.java`, `reactflow/src/*` |
| PII/GDPR | neues `engine-addon-pii/*`, `engine-addon-guardrails/*`, `engine/core/event/*`, Migrationen, `quarkus/.../Gdpr*` |
| External SPI | `engine/core/port/runtime/*`, `engine/runtime/execution/*`, `docs/engineering/storage.md` |

---

## 12. Erste konkrete Schritte (nächste 5 Tage)

1. **Tag 1:** QP-01 starten – CI-Skelett, `mvn verify` für `engine` und
   `workflow-runner`, Cache, JDK 21.
2. **Tag 2:** QP-02 – Status-Audit, `docs/tools/check-docs.mjs` anlegen,
   die fünf Referenzen reparieren.
3. **Tag 3:** QP-04 – Testliste für Pfad/Symlink/SSRF/Session-Isolation
   anlegen; die ersten drei Tests schreiben, die aktuell rot werden.
4. **Tag 4:** QP-03 – Ports `PendingApprovalStore`/`QuestionStore` entwerfen;
   `ToolResultCache.deleteCreatedBefore` implementieren.
5. **Tag 5:** Review der Woche, Wellenplan bestätigen, QP-01/QP-02
   abschließen, offene Findings in QP-04/QP-03 einsortieren.

Damit ist nach einer Woche der wichtigste Zustand erreicht: **Der Build sagt
die Wahrheit, die Docs sagen die Wahrheit, und die nächsten Änderungen haben
ein Sicherheitsnetz.**

---

## 13. Umsetzungsstand (2026-12-04)

| ID | Status | Beleg |
|---|---|---|
| QP-01 | **done** | `.github/workflows/ci.yml`, `scripts/ci.sh`, `docs/tools/check-docs.mjs`, `scripts/count-tests.sh`, `docs/meta/TEST-INVENTORY.md` |
| QP-02 | **done** | toten Docs-Link entfernt, `STATUS.md`/`workflow.md` konsistent, Docs-Check grün (243 Dateien) |
| QP-03 | **done** | Ports `PendingApprovalStore`/`QuestionStore`, `ToolResultCache.deleteCreatedBefore`, `RetentionService`, ArchUnit `javaSqlOnlyInSqlAdapter` bereits vorhanden und verifiziert |
| QP-04 | **done (Basis)** | `FileAccessSecurityTest` (Traversal/Symlink), `WebFetchToolTest` (IPv6/Private/Metadata, inkl. Fix für `[::1]`), `SecureRestToolTest` (SSRF/Non-HTTP), `UrlSafety` als gemeinsamer Guard |
| QP-05 | **partial** | `EngineHook`/`HookContexts`/`HookResult`, `HookRegistry`, `Step`-Integration für `beforeModelCall`/`afterModelCall`; Guardrail-Modelladapter, Agent-Hooks und per-Agent-Wiring offen |
| QP-06 | **partial** | `parentRunId`/`parentNodeId` werden im Kind-Run persistiert; ein bereits abgeschlossenes Kind wird beim Parent-Resume wiederverwendet; `terminateTree` existiert. Expliziter `WAITING_CHILD`-Status und asynchrones Parent-Warten offen |
| QP-07 | **done (Basis)** | `HumanTask`/`HumanTaskStore` mit V15-Migration, In-Memory/PostgreSQL/SQLite-Adaptern; Dispatcher legt Tasks an, entscheidet und expired sie; `HitlDeadline`/`HitlAssignee` aktiv; `HitlChannel`/`HitlChannels` mit Logging- und Email-Kanal, Fehlerisolation und First-Decision-Wins. SMTP-Versand wird nur bei Konfiguration aktiv; kein echter Mailserver im Test |
| QP-08 | **partial** | `MetricsPort`, `InMemoryMetrics`, `EngineMetrics`-Adapter, `QocEngine`-Instrumentierung; Micrometer/OTel-Export und Histogramme offen |
| QP-09 | **partial** | `RetentionService`, `WorkspaceFileService`, `AgentCatalogueService` und `SnapshotService` sind extrahiert; `quarkus.Engine` ist von 4.021 auf 3.718 Zeilen gefallen, weitere Splits offen |
| QP-10 | **done (Basis)** | `agentConfigHash` in `WorkflowRunStarted`/`WorkflowRunSnapshot`, Pinning beim Start, fail-closed Check beim Resume, `WorkflowJsonHashTest` |
| QP-11 | **partial** | `WorkflowDocument`-Envelope (`qoc.workflow`/v1), Codec, Hash- und Schema-Validierung, Extension-Bag, `GET /api/workflows/{id}/document` und `POST /api/workflows/import-document`; semantisches IR unabhängig von ReactFlow und verlustfreie Projektion offen |
| QP-12 | **partial** | `PiiRedactionHook` (E-Mail/Telefon/Kreditkarte) für Modell-Input und gestreamte Text-Events, Tests; GDPR-Export/Delete, Audit-Chain und Host-Wiring offen |
| QP-13 | **partial** | `ExecutionControlPort` (`wake`/`interrupt`/`active`/`shutdown`) und `Coordinator`-Implementierung; `QocEngine.executionControl()` als Host-Seam. Vollständige Claim/Step/Checkpoint/Complete-SPI und externe Contract-Tests offen |
| QP-14 | **open** | – |

### 13.1 Tests, die den aktuellen Stand absichern

- `engine`: `mvn -q -pl engine verify` grün, Instruction-Coverage **80,09 %**.
- `workflow-runner`: `mvn -q -pl workflow-runner test` grün.
- `engine-addon-web`: `mvn -q -pl engine-addon-web test` grün.
- Docs: `node docs/tools/check-docs.mjs` grün.
- Testinventar: `./scripts/count-tests.sh --check` grün.

### 13.2 Bewusst noch nicht umgesetzt

QP-06, QP-07, QP-09, QP-11, QP-12, QP-13 und QP-14 sind jeweils
**eigenständige, mehrtägige Arbeitsblöcke** (5–10 PD). Sie werden nicht
zusammen mit den P0-Gates „nebenbei“ umgesetzt, weil sie Schema-, Event-,
HTTP- oder Modulgrenzen ändern. Der nächste sinnvolle Schnitt ist:

1. **QP-09 Phase 1** (Engine-Split) – senkt das Risiko für alle folgenden
   Änderungen.
2. **QP-06** (Subworkflow-State-Machine) – baut auf dem dann kleineren
   Engine-/Runner-Zuschnitt auf.
3. **QP-07** (HITL Operator) – schließt den bereits laufenden HITL-Plan ab.
4. **QP-11/QP-13** (Workflow-IR und Execution-SPI) – langfristige Plattform.
5. **QP-12/QP-14** – Compliance und Aufräumen.

Die P0-Gates sind die Voraussetzung dafür: Ohne CI, Docs-Check und
Testinventar würden die großen Blöcke wieder unsichtbar driften.
