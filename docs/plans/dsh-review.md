# DSH Review — übertragbare Muster und Synergien mit offenen qoc-Plänen

> **Status:** Review (2026-12-07)
> **Scope:** `deepseek-harness` (DSH) als Referenz, `qoc/docs/plans/**` als Zielbild
> **Änderungen:** Keine. Reine Lese- und Synthesearbeit.
> **Quellen:** DSH-Dokumentation und -Code; alle qoc-Plandateien unter
> `docs/plans/active/`, `docs/plans/next/`, `docs/plans/tests/`, `docs/plans/done/`.

---

## 0. Kurzfazit

1. **DSH ist kein Blaupausen-Repo für qoc.** DSH ist ein TypeScript/Cordis-Plugin-Harness;
   qoc ist ein Java-Ports-and-Adapters-System mit DB-Event-Sourcing. Übertragbar sind
   **Muster**, nicht Framework oder Code.
2. **Die größte Synergie liegt bei „durable work + event log“.** Sechs offene Pläne
   bauen jeweils eigene Varianten von Run-State, Claim, Recovery, Idempotenz und
   Lifecycle-Events: QP-06, QP-13, `subagent-crash-recovery`, `background-tasks`,
   `saga-orchestration` und die offenen HITL/Approval-Punkte.
3. **Die zweitgrößte Synergie liegt bei „Interaction/Approval“.** QP-07,
   `async-approval`, `hitl-implementation`, ACP-Permission-Bridge, Team-Approval und
   Saga-ASK brauchen dieselben Bausteine: Outcome-Vokabular, Kanal-Fan-out,
   First-Decision-Wins, Deadline/Assignee, Audit und Resume.
4. **Die drittgrößte Synergie liegt bei „Capability Seams“.** QP-05, QP-13, QP-14,
   `qoc-app-plugin-platform`, `factory-modularization`, Team-Node-Contributor und
   ACP-Adapter würden sonst jeweils eigene Registry-/Lifecycle-Lösungen erfinden.
5. **qoc ist an mehreren Stellen bereits weiter als DSH:** Multi-Tenant-Scopes,
   DB-gestützte Approvals/Fragen, Workflow-HITL, ArchUnit-Schichtung und
   Postgres/SQLite-Migrationen. DSH liefert die fehlenden **Betriebs- und
   Lifecycle-Muster**, nicht die Domäne.
6. **Die offenen Pläne sind nicht alle gleich reif.** Es gibt echte Implementierungspläne
   (QP-06, QP-13, Subagent Step 2), Design-Entwürfe (Team, Saga, Plugin-Plattform) und
   Konzeptpapiere (Runtime-Plan-Adaptation, Goal-Driven Planning, Android).
   Die Synergieanalyse muss diese Reifegrade trennen.
7. **Mehrere „done“-Pläne haben Restpunkte.** Das `done/`-Verzeichnis ist keine
   Garantie für vollständige Umsetzung; QP-14 und QP-02 sollten die Reste einsammeln.
8. **Empfehlung:** Zuerst ein gemeinsames „Durable Work Item + Event/Projection“-Design
   (S1), dann Interaction (S2), dann Capability Seams (S3). Alles andere (ACP, Team,
   Runtime-Plan, UI) sollte darauf aufsetzen, nicht parallel eigene Zustandsmodelle bauen.

---

## 1. Plan-Inventar und Status

### 1.1 Aktive Pläne

| Plan | Status | Offener Kern | DSH-Relevanz |
|---|---|---|---|
| `active/quarkus-workflow-runner-hardening.md` | **done** (QW-01…QW-10) | Nur Rest-/Doku-Punkte | Sandbox, HITL, Claim-Lease, Fehlersemantik |
| `active/ext-04-decision-layer.md` | **done/partiell** | F9-Bake-off offen | Decision/Guard-Muster |
| `active/parallel-tool-und-subagent-implementierung.md` | **done/optional** | WP5 (Caps/Metrics) offen | Subagent/Jobs |
| `active/engine-only-build-profile.md` | **done/Basis; Follow-ups offen** | Modul-Split, Engine-only-Tests, Vite-Entry, PG-/Native-Smoke | Profile/Composition, Engine-Split |
| `active/async-approval.md` | **partiell** | Suspended-State, Idempotenz, Phase 3, Multi-Instance | Approval-Seam, Audit, Resume |
| `active/hitl-implementation.md` | **partiell** | Durable HumanTask, Channels, Security/Ops (P1–P3) | Interaction/Approval |
| `active/verify-on-stop-guards.md` | **partiell** | 2 Loop-Integrationen, Exporter, paramPattern, Tests | Guard/Policy |
| `active/tool-configuration.md` | **partiell** | Virtualisierung, Accessibility, Tests; Datei enthält versehentlich Prompt-Fragment | Permission-Presets, Config |
| `active/acp-adapter.md` | **~30 %** | Event-Translator, Permission-/Elicitation-Bridge, Streaming, Tests | ACP/Interaction |
| `active/rbac-implementation-plan.md` | **partiell** | Step 8b, Step 9–12 | Approval/Ownership |
| `active/background-tasks-non-blocking-sse.md` | **offen** | WP2–WP6: Lifecycle-Events, SSE, Wait-Caps, UI, Tests | Jobs, Process-Lifecycle |
| `active/subagent-crash-recovery.md` | **Step 1 done, Step 2 offen** | Durable Invocation Record, Exact Resume, Parent-Handoff, Turn-Checkpoint, durable Background-Tasks | Session-Persistence, Jobs |
| `active/e2e-security-test.md` | **Testplan, nicht automatisiert** | Auth, Proxy, OIDC, Webhook, Egress, Ownership, MCP, A2A | Testing/Trust Boundaries |
| `active/factory-modularization-workflow-runner.md` | **offen** | Factory-Pakete aus `workflow-runner` extrahieren; NodeContributor ist Voraussetzung | Capability Seams, Profile |
| `active/qoc-app-plugin-platform.md` | **Draft** | P0.1–P0.5: Roots, UI-Dir, Descriptor, Plugin-API | Plugin/Capability Seams, Profile |
| `active/team-module-integration.md` | **Draft** | Gesamtes `qoc-team`-Modul, Persistenz, Node-/Quarkus-Adapter | Team/Subagent/Jobs |
| `active/saga-orchestration.md` | **Draft** | M5–M10: Scope, Compensation, Recovery, Safety, API/UI | Durable Work, Idempotenz, Recovery |
| `active/frontend-output-limit-and-tool-checkbox.md` | **offen** | Windowing, Tool-Checkbox-Persistenz, SSE-Limits | Spill/UI/Event-Stream |

### 1.2 Next-/Konzeptpläne

| Plan | Status | Offener Kern | DSH-Relevanz |
|---|---|---|---|
| `next/qoc-engineering-hardening.md` | **P0 done; P1/P2 partiell** | QP-05, QP-06, QP-08, QP-09, QP-11, QP-12, QP-13, QP-14 | Praktisch alle DSH-Muster |
| `next/memory-hardening.md` | **done** | Keine wesentlichen Reste | Session-Query/Retrieval |
| `next/runtime-plan-adaptation.md` | **Konzept** | RequirementChecker, AdaptationPlan, RuntimePlan, Resume, Blast Radius | Plan/Goal/Session |
| `next/goal-driven-planning-comparison.md` | **Konzept** | Phase 0 Goal→Plan, Tool-Registry, GraphCompiler-Validierung | Plan/Goal |
| `next/ideen2.md` | **Roadmap** | Phase 0/A–F: Observe, Repair, Plan Adaptation, SAGA, Goal→Plan | Plan/Goal/Jobs |
| `next/ideen-summary.md` | **Konzept** | Isomorphes Modell, OODA, NodeGoal, persistente Agent-Sessions | Plan/Goal/Team |
| `next/ui-improvements.md` | **Backlog** | File-Journal, Config-UI, MCP-Tests, Mobile, Theme, Shortcuts | Session-Query/UI |
| `next/android-qoc-lite.md` | **Konzept** | Memory + AndroidFileSystem + OkHttp + ThreadPool; kein volles Factory | SDK/Profile/Engine-only |

### 1.3 Testpläne

| Plan | Status | Offener Kern |
|---|---|---|
| `tests/ui-security-tests.md` | Testplan | Auth, Ownership, Proxy, Egress, MCP-OAuth, UI-Sichtbarkeit automatisieren |
| `tests/ui-workflow-editor-tests.md` | Testplan | User-Journeys J1–J8, aria/testids, Persistenz nach Reload, Flake-Freiheit |

### 1.4 Done-Pläne mit Restpunkten

Diese Pläne liegen in `done/`, sind aber nicht vollständig abgeschlossen:

| Plan | Rest |
|---|---|
| `done/modularization-existing.md` | Sagt „ToolContributor Phase 1 ✅, Phasen 2–4 pending“, obwohl FACTS/ARCHITECTURE die Phasen 2–4 als umgesetzt führen. Plan ist stale. |
| `done/strict-structured-outputs.md` | Tests und Config-Doku offen. |
| `done/node-data-contracts-and-context-economy.md` | Testklassen, UI Phase 5b, Config-Flags offen. |
| `done/WorkflowMode-ContextAgent.md` | InjectNodeTest, DynamicJumpTest, Integration/E2E, `mcp_call`-Artifact-Storage fehlen. |
| `done/mobile-workflow-ui.md` | Phase 4 (Tests & Polish) offen. |
| `done/qoc-weaknesses-remediation.md` | P2-Items explizit deferred (Runtime-Adaptation, Temporal, MCP-OAuth-Stubs, A2A-Hardening, Agent-Store-Cleanup). |

**Plan-Hygiene:** `active/tool-configuration.md` endet mit einem versehentlich
eingefügten Implementierungs-Prompt („Now implement. Step 1: …“), `next/ideen-summary.md`
enthält am Ende ein Shell-Fragment. Beides sollte QP-14/QP-02 bereinigen.

**Aktueller Gate-Drift (2026-12-07):** `./scripts/count-tests.sh --check` ist rot.
Das Inventar nennt für `engine` 206 Testklassen / 1295 Tests, der Baum enthält
207 / 1297 (Gesamt 391 / 2178 vs. 392 / 2180). Der Docs-Check ist grün. Das ist
ein QP-01/QP-02-Fall und sollte vor dem nächsten Commit bereinigt werden; die
neue Review-Datei verursacht den Drift nicht.

---

## 2. DSH-Muster mit direktem qoc-Bezug

| # | DSH-Muster | DSH-Evidenz | qoc-Lücke | qoc-Pläne, die es adressieren |
|---|---|---|---|---|
| D1 | **Model-visible ⟺ logged**; Session-Log ist die Quelle der Modell-Historie; Projektionen sind pure Folds | `deepseek-harness/docs/architecture.md:130-138`; `docs/subsystems/session-projection.md:5-9` | Chat-Historie liegt separat in `TurnPersistence`/ConversationStore; Tool-/Text-/Usage-Events fehlen; kein Projektions-Rebuild | QP-05, QP-06, QP-11, QP-12, Saga M5, Background WP3 |
| D2 | **Capability Seam**: Service Definition / Provider / Consumer; Registrierungen sind reversible Effects | `docs/architecture.md:9-11,142-148`; `AGENTS.md:133,139-145` | ServiceLoader + CDI/Reflexion parallel; Fehler werden geschluckt; `QocPlugin` tot; kein Disposer/Lifecycle | QP-05, QP-13, QP-14, App-Plugin-Plattform, Factory-Modularisierung, Team-Node-Contributor, ACP |
| D3 | **Sandbox fail-closed**: `confine(argv, policy)`, `full`/`partial` Enforcement, kein stiller Passthrough | `docs/subsystems/sandbox.md:30,164`; `packages/sandbox/README.md:12,30` | `SandboxedProcessRunner` fällt still zurück; Workflow-Gates nutzen `sh -c`; MCP/Subprozesse uneinheitlich | QP-04, E2E-Security, Background-Tasks, Team-Pack-Validation, Saga-Irreversible-Policy |
| D4 | **Credentials als Referenzen + Provider**: `CredentialRef`/`CredentialKey`, Auflösung pro Operation, maskiertes `describe`, Authorization-Flow | `docs/subsystems/credentials.md:5,23-58,68-125`; `packages/credentials/README.md:12,29-31` | CredentialCipher ist optional und ohne Key Klartext; keine Rotation/Versionierung; keine Referenz-/Provider-Trennung | QP-12 (PII/Secrets), App-Plugin-Plattform (Roots/Config), E2E-Security |
| D5 | **Approval/Interaction fail-closed**: nur `allowed-once`; `unavailable` bei fehlendem Answerer; Ask/Decision-Audit-Paar; Permission-Presets | `docs/subsystems/approval.md:21-47,84-88`; `packages/interaction/README.md:31` | Tool-Permission und Workflow-HITL getrennt, aber ohne gemeinsames Outcome-/Audit-/Channel-Modell; kein explizites `unavailable` | QP-07, Async-Approval, HITL P1–P3, ACP-Bridge, Team-Approval, Saga-ASK |
| D6 | **Durable Jobs**: Owner-Fencing, `job/registered`/`job/settled`, Completion-Notices, Cancel/Await | `docs/subsystems/jobs.md:27-31,88-99`; `packages/jobs/README.md:12-29` | `BackgroundTasks` in-memory; Shell-/Subagent-Lifecycle nicht durable; kein generischer Job-Seam | QP-06, QP-13, Subagent Step 2, Background-Tasks, Saga M5/M6, Async-Approval |
| D7 | **Session-Format-Versionierung + Crash-Recovery**: Handle, Flush-Checkpoint, unveränderliche Generationen, adjacent migrations | `docs/subsystems/persistence.md:7,104-114,130-198`; `docs/cookbook/reviewing-persistence-type-changes.md` | `EventCodec` kennt nur Version 1; Chat-Projektion separat; kein Flush-/Rebuild-Vertrag | QP-06, QP-11, Saga M5, Subagent Step 2 |
| D8 | **Testen nach Evidenz**: per-file Coverage, Snapshot/Replay, Real Entry Path, World Verification | `docs/testing.md:9-51` | Quarkus ohne Coverage-Gate; kein recorded-session Replay; P0-Fixes ohne durchgängige E2E | QP-01/QP-04, E2E-Security, UI-Tests, ACP-/Background-/Saga-Tests, QP-14 |

---

## 3. Synergie-Cluster

Die Cluster sind nach Nutzen und Abhängigkeit sortiert. Jedes Cluster bündelt Pläne,
die **dieselbe fehlende primitive Fähigkeit** brauchen. Ohne Bündelung entstehen
mehrere parallele State Machines.

### S1 — Durable Work Item + Event/Projection (höchste Priorität)

**Beteiligte Pläne:**

- `next/qoc-engineering-hardening.md` QP-06 (Durable Subworkflow-State-Machine), QP-13 (External Durable Execution SPI), QP-11 (Workflow-Dokument/Versionierung)
- `active/subagent-crash-recovery.md` Step 2 (Durable Invocation Record, Exact Resume, Parent-Handoff, Turn-Checkpoint, durable Background-Tasks)
- `active/background-tasks-non-blocking-sse.md` WP2/WP3 (Process-Lifecycle, SSE, durable Shell-Events)
- `active/saga-orchestration.md` M5/M6 (SagaScope/SagaCall/SagaStore, Compensation-State, CAS/Lease, Recovery)
- `active/async-approval.md` Phase 2/3 (Suspended-State, Idempotenz, Multi-Instance)
- `active/hitl-implementation.md` P1/P3 (HumanTask, First-Decision-Wins, Multi-Instance)
- QP-10 (Agent-Config-Pinning) als Konsument der Versionierung

**Gemeinsame fehlende Primitive:**

- Eine **Work-Item-ID** mit Owner (Session/Run/Node/Task) und Lifetime.
- Ein **expliziter Zustandsautomat** (z. B. `QUEUED → RUNNING → WAITING_CHILD/WAITING_HUMAN → COMPLETED | FAILED | CANCELLED | COMPENSATED`).
- **Durable Events** für Start/Ende/Wait/Resume/Fail, replaybar.
- **Claim + Lease + Fencing** für genau einen aktiven Treiber.
- **Idempotenzkey** und **Checkpoint** vor Seiteneffekt.
- **Recovery-Route** für jeden offenen Zustand.

**DSH-Referenz:** D6 (Jobs), D7 (Persistence/Flush/Crash), D1 (Session-Log/Projektionen).

**Empfehlung:** Ein gemeinsames Design-Dokument „Durable Work Item“ vor QP-06/QP-13/
Subagent Step 2/Saga M5. Die vorhandenen `ClaimStore`/`ClaimLease`/`Coordinator`-
Primitive erweitern, nicht daneben neue Claims erfinden. `WorkflowRunSnapshot`,
`BackgroundTasks.Snapshot`, `SagaScope` und `HumanTask` teilen dann dieselbe
Lifecycle-Sprache.

**Akzeptanz für das Bündel:**

- Ein Crash-Test kann jeden offenen Zustand nach Restart wieder aufnehmen oder
  explizit `FAILED`/`ORPHANED` melden.
- Jeder Run/Job/Task hat genau einen terminalen Zustand und ein Audit-Event.
- `WAITING_CHILD`, `WAITING_HUMAN` und `RUNNING` sind unterscheidbar und werden
  nicht als „stale“ gesweept.
- Kein Plan führt eine zweite Claim-/Lease-Implementierung ein.

### S2 — Interaction/Approval-Plane

**Beteiligte Pläne:**

- QP-07 (HITL Operator-Abschluss)
- `active/async-approval.md` Phase 2/3
- `active/hitl-implementation.md` P1–P3
- `active/acp-adapter.md` Permission-/Elicitation-Bridge
- `active/team-module-integration.md` `team_apply`-Approval (offene Entscheidung)
- `active/saga-orchestration.md` ASK/Preflight und irreversible Tools
- `active/background-tasks-non-blocking-sse.md` Completion-Notices

**Gemeinsame fehlende Primitive:**

- Geschlossenes Outcome-Vokabular: `allowed-once`, `rejected`, `cancelled`, `unavailable`, `expired`.
- Ein **Request** mit ID, Owner, Kontext, Deadline, Assignee, Kanal.
- **Kanal-Fan-out** (UI/SSE, E-Mail, Webhook, ACP) mit First-Decision-Wins.
- **Audit-Paar** „asked/decided“ mit Principal, Kanal, Zeit.
- **Resume** nach Entscheidung, idempotent und multi-instanzfähig.
- **Permission-Presets**, die Sandbox-Modus + Approval-Policy koppeln.

**DSH-Referenz:** D5 (Approval), D3 (Sandbox-Policy), D8 (Tests).

**Empfehlung:** Tool-Permission und Workflow-HITL **semantisch getrennt lassen**
(QP-07 und HITL-Plan sagen das bereits), aber ein gemeinsames
`InteractionRequest`/`InteractionDecision`-Contract und ein gemeinsames
Audit-/Channel-/Deadline-Modell einführen. ACP wird ein weiterer Kanal, keine
zweite Approval-Implementierung.

**Akzeptanz für das Bündel:**

- Jede Entscheidung ist genau einmal wirksam; die zweite Antwort ist idempotent.
- `unavailable`/`expired` führen fail-closed zu „nicht ausführen“, nie zu „erlauben“.
- Ein Restart verliert keine offene Entscheidung.
- ACP, UI und E-Mail nutzen denselben Request, nicht drei Formate.

### S3 — Capability Seams und Plugin-Lifecycle

**Beteiligte Pläne:**

- QP-05 (Lifecycle-Hook-SPI)
- QP-13 (External Durable Execution SPI)
- QP-14 (Dead Code/Feature-Flags)
- `active/qoc-app-plugin-platform.md` P0.5 (`QocPlugin`, Build-Step, BOM/Archetype)
- `active/factory-modularization-workflow-runner.md` (Factory als optionales Modul)
- `active/team-module-integration.md` (Team-Node-Contributor)
- `active/acp-adapter.md` (ACP als Transport-Plugin)
- `active/engine-only-build-profile.md` (Modul-Split statt Source-Filter)

**Gemeinsame fehlende Primitive:**

- Ein **Service Definition / Provider / Consumer**-Vertrag pro Capability.
- Eine **Registrierung mit Disposer**, nicht nur `ServiceLoader.load(...)`.
- Ein **Lifecycle** (Start/Stop/Reload) und eine **fail-loud**-Discovery.
- **Profile/Bundles** (welche Provider sind in welchem Deployment aktiv?).
- Eine **einheitliche Plugin-Inventur** (was ist installiert, was ist tot?).

**DSH-Referenz:** D2 (Capability Seams, Effects), D7 (Versionierung), D8 (Tests).

**Empfehlung:** Ein „Capability & Plugin“-Design vor QP-05/QP-13/QP-14 und vor
App-Plugin-Plattform P0.5. `QocPlugin` entweder als echten Build-Time-SPI
implementieren oder streichen; der reale SPI heute ist `NodeContributor`.
Factory-Extraktion und Team-Modul werden dann nur noch Provider dieses SPI.

**Akzeptanz für das Bündel:**

- Jede Capability hat genau eine Definition, mindestens einen Provider und einen
  sichtbaren Consumer.
- Ein fehlender Provider ist ein klarer Fehler, kein stiller Skip.
- Ein Reload/Unload gibt alle Registrierungen frei.
- `qoc-plugin-api` hat einen Aufrufer oder ist gelöscht.
- `engine` bleibt frei von `workflow-runner`, `quarkus` und Team.

### S4 — Security/Trust-Boundaries

**Beteiligte Pläne:**

- QP-04 (Security-Grenzentests)
- `active/e2e-security-test.md`
- `tests/ui-security-tests.md`
- `active/background-tasks-non-blocking-sse.md` (Prozess-Lifecycle)
- `active/team-module-integration.md` (Pack-Validator, Capability-Intersection)
- `active/saga-orchestration.md` (irreversible Tools, Preflight)
- `active/acp-adapter.md` (Permission-Bridge)

**Gemeinsame fehlende Primitive:**

- Eine **per-Call-Policy** für Sandbox, Egress, Approval und Secret-Zugriff.
- Ein **fail-closed**-Verhalten bei fehlendem Backend/Policy.
- Eine **einheitliche Evidenz** (Test + Log + Audit), nicht nur ein Boolean.

**DSH-Referenz:** D3 (Sandbox), D5 (Approval), D4 (Credentials), D8 (Tests).

**Empfehlung:** Ein „Invocation Policy“-Modell pro Tool/Node:
`SandboxMode`, `EgressPolicy`, `ApprovalPolicy`, `CredentialScope`.
Die E2E-Security- und UI-Security-Testpläne werden die Akzeptanzmatrix für dieses
Modell; sie sollten nicht als separate Test-Silos enden.

### S5 — Observability/Operations

**Beteiligte Pläne:**

- QP-08 (MetricsPort/Korrelation)
- QP-07 (HITL-Audit)
- `active/background-tasks-non-blocking-sse.md` (SSE/Lifecycle)
- `active/saga-orchestration.md` (Metrics/Logs)
- `active/acp-adapter.md` (Event-Translation)
- `active/team-module-integration.md` (Team-Audit)
- QP-09 (Engine-Split, damit Instrumentierung nicht in der God-Class landet)

**Gemeinsame fehlende Primitive:**

- Ein **Correlation Context** über Session/Run/Node/Tool/Call.
- Ein **einheitliches Event-Schema** für Lifecycle, Approval, Job, Saga.
- Ein **MetricsPort** mit stabilen Namen, nicht Ad-hoc-`AtomicLong`.

**DSH-Referenz:** D1 (Events), D6 (Jobs), D8 (Tests).

**Empfehlung:** Zuerst das Event-Schema (S1) und die Correlation-ID festlegen, dann
QP-08 instrumentieren. Sonst erfindet jeder Plan eigene Zähler und Event-Namen.

### S6 — Testing/CI/Quality

**Beteiligte Pläne:**

- QP-01/QP-04, QP-14
- `active/e2e-security-test.md`
- `tests/ui-security-tests.md`
- `tests/ui-workflow-editor-tests.md`
- `active/acp-adapter.md` (Tests fehlen)
- `active/background-tasks-non-blocking-sse.md` (WP6)
- `active/saga-orchestration.md` (Test Strategy)
- `next/qoc-engineering-hardening.md` QP-02/QP-14

**Gemeinsame fehlende Primitive:**

- **Real Entry Path**: Quarkus-App/CLI/ACP starten, nicht nur Unit-Fakes.
- **World Verification**: Datei/DB/HTTP extern prüfen, nicht Self-Report.
- **Keyless Replay**: gespeicherte Session/Workflow-Szenarien ohne LLM-Key.
- **Coverage auf kritischen Modulen**, nicht nur Engine.
- **Ein Test pro P0-Fix**, der ohne den Fix rot ist.

**DSH-Referenz:** D8.

**Empfehlung:** Eine Testmatrix pro Capability Seam (S1–S5) statt pro Plan. Die
vorhandenen Testpläne (`tests/ui-*`, `active/e2e-security-test`) werden zu
Akzeptanz-Suiten; ACP/Background/Saga liefern ihre Szenarien dorthin.

### S7 — Composition/Profiles/App-Roots

**Beteiligte Pläne:**

- `active/qoc-app-plugin-platform.md` P0.1/P0.2 (Config/Data/UI-Roots)
- `active/engine-only-build-profile.md` (Modul-Split, Vite-Entry)
- `active/factory-modularization-workflow-runner.md`
- QP-11 (kanonisches Workflow-Dokument)
- QP-13 (Execution-Modus)
- QP-14 (Flags/Tote Pfade)
- `next/android-qoc-lite.md` (Embedded/Profile)

**Gemeinsame fehlende Primitive:**

- Klare **Config-/Data-/Workspace-/UI-Roots** statt gemischter `factory-data`-Rolle.
- **Profile/Bundles** (core, workflow, factory, team, full).
- **Explizite Modi** (embedded/service/external; memory/sqlite/postgres).
- **Version/Compat-Checks** beim Start.

**DSH-Referenz:** D2 (Profiles/Bundles), D7 (Versionierung).

**Empfehlung:** Erst die Roots/Profile definieren, dann Factory-Extraktion und
App-Plugin-Plattform. `engine-only` wird ein Profil dieses Modells, kein
Source-Filter.

### S8 — Planning/Adaptation/Team

**Beteiligte Pläne:**

- `next/runtime-plan-adaptation.md`
- `next/goal-driven-planning-comparison.md`
- `next/ideen2.md`
- `next/ideen-summary.md`
- `active/team-module-integration.md`

**Gemeinsame fehlende Primitive:**

- **Plan-/Lineage-Modell** mit Versionen, Hash, Rejoin und Blast Radius.
- **Runtime-Plan-Container**, der einen laufenden Plan adaptiert, ohne ihn zu mutieren.
- **Team-Task-Board** für Subagenten (DSH `team`), getrennt von qoc-Team-Packs/Routing.
- **Durable Goal/Plan-State**, nicht nur Prompt-Texte.

**DSH-Referenz:** `packages/team/README.md:12,27-28` (Task-Board für Subagent-Trees);
`docs/architecture.md:142-148` (Seams); D6 (Jobs).

**Empfehlung:** Diese Pläne setzen auf S1 (Run-State/Journal) und S2 (HITL) auf.
Ohne diese Basis würden Runtime-Plan und Team eigene Journal-/Approval-Modelle
erfinden. Die qoc-Team-Domäne (Packs, Routing, Hiring) ist **nicht** DSH-Team;
übernommen wird das Task-Board-/Ownership-Muster für Subagenten.

---

## 4. Empfohlene Bündel und Reihenfolge

| Welle | Bündel | Enthaltene Pläne/Items | Voraussetzung | Ergebnis |
|---|---|---|---|---|
| **0** | **Fundament absichern** | QP-01/QP-02/QP-03/QP-04 (done), QW-Hardening (done), Memory-Hardening (done), Plan-Hygiene (tool-configuration/ideen-summary) | – | CI, Docs, Security-Basis, keine stale Pläne |
| **1** | **Durable Work + Events** (S1) | QP-06, QP-13, Subagent Step 2, Background WP2/WP3, Saga M5/M6, Async-Approval Phase 2, HITL P1 | Welle 0 | Ein Run-/Job-/Task-State-Modell; Crash-/Resume-Tests |
| **2** | **Interaction/Approval** (S2) | QP-07, Async-Approval Phase 3, HITL P2/P3, ACP Permission/Elicitation, Team-Approval, Saga-ASK | Welle 1 | Ein Decision-Contract, Kanäle, First-Wins, Audit, Presets |
| **3** | **Capability/Plugin Seams** (S3) | QP-05, QP-13-Erweiterung, QP-14, App-Plugin P0.5, Factory-Modul, Team-Node-Contributor, ACP-Transport | Welle 1/2 | Ein Plugin-Lifecycle; keine Doppel-Registrierung; tote API entfernt |
| **4** | **Security/Policy + E2E** (S4/S6) | QP-04-Rest, E2E-Security, UI-Security, Sandbox fail-closed, MCP/Egress, Team-Pack, Saga-Irreversible | Welle 1/2 | Per-Call-Policy + Akzeptanzmatrix |
| **5** | **Observability + Engine-Split** (S5) | QP-08, QP-09, Background-SSE, Saga-Metrics, Team-Audit, ACP-Event-Translation | Welle 1 | Correlation, Metrics, kleinere Engine |
| **6** | **Composition/Profiles** (S7) | App-Roots, Engine-only-Split, Factory-Modul, QP-11, QP-13-Modi, Android Lite | Welle 3 | Profile/Bundles, externe UI, Embedded/Service/External |
| **7** | **Planning/Team/UI** (S8) | Runtime-Plan Phase A, Goal-Driven Phase 0, Ideen2 Phase A, Team-Modul, UI-/Workflow-Tests | Welle 1/2/6 | Plan-Adaptation und Team auf stabilem Fundament |

**Warum diese Reihenfolge?**

- Welle 1 verhindert, dass sechs Pläne eigene Claims/States/Events erfinden.
- Welle 2 verhindert, dass Approval, HITL, ACP und Team jeweils eigene
  Deadline-/Channel-/Audit-Logik bauen.
- Welle 3 verhindert, dass Plugin-Plattform, Factory, Team und ACP jeweils eigene
  Registries bauen.
- Welle 4/5 machen die neuen Pfade test- und beobachtbar.
- Welle 6/7 bauen Produktfeatures auf dem Fundament, nicht daneben.

---

## 5. Doppelarbeit und Konflikte

| Konflikt | Risiko | Auflösung |
|---|---|---|
| **QP-06 vs. `subagent-crash-recovery` Step 2** | Beide bauen Run-State/Recovery für Parent/Kind; unterschiedliche Domänen (Workflow-Subworkflow vs. Tool-Subagent) | Gemeinsame Run-State-/Claim-/Event-Helfer, getrennte Semantik. QP-06 bleibt Workflow; Subagent bleibt Tool-Subagent. |
| **`background-tasks` vs. Subagent Step 2 / QP-13** | Background-Plan sagt explizit „keine durable Tasks, kein generisches Job-System“; Subagent/QP-13 wollen genau das | Background-Plan als kurzfristige SSE-/Lifecycle-Schicht; durable Jobs als eigenes S1-Bündel. Keine stillen Überschneidungen. |
| **`async-approval` vs. `hitl-implementation`/QP-07** | Zwei Approval-Pfade (Tool-Permission vs. Workflow-HITL) mit ähnlichen Channels/Deadlines | Semantik getrennt lassen, gemeinsamen Interaction-Contract/Channels/Audit teilen. |
| **`qoc-app-plugin-platform` QocPlugin vs. `qoc-plugin-api` vs. `NodeContributor`** | Drei „Plugin“-Begriffe; `qoc-plugin-api` ist tot | QP-14: Entscheidung „QocPlugin echt machen oder löschen“; `NodeContributor` bleibt der reale Node-SPI. |
| **`factory-modularization` vs. App-Plugin-Plattform Tier 2** | Beide extrahieren Build-Time-Plugins | Ein Plugin-/Provider-Modell; Factory ist ein Provider, kein zweites Plugin-System. |
| **`engine-only` Source-Filter vs. Modul-Split** | Source-Filter ist fragil; DSH-Profile sind Modul-/Bundle-basiert | Engine-only als Profil des Composition-Modells (S7), nicht als Ausschlussliste. |
| **`team-module` vs. DSH `team`** | DSH-Team ist ein Task-Board für Subagent-Trees; qoc-Team ist Packs/Routing/Hiring | Nur das Task-Board-/Ownership-Muster übernehmen; qoc-Team-Domäne bleibt eigenständig. |
| **`saga-orchestration` vs. `runtime-plan-adaptation`** | Beide brauchen Idempotenz, Compensation, Journal, Resume | Gemeinsame Idempotenz-/CAS-/Claim-Primitive aus S1; Saga ist ein Consumer, kein zweites Recovery-System. |
| **`memory-hardening` done vs. neue Memory-Ideen** | Relativ ausgereift; neue Ideen könnten es erneut aufreißen | Memory als stabile Basis behandeln; neue Memory-Features nur mit konkretem Bedarf (QP-12/GDPR, Session-Query). |
| **`tool-configuration.md` / `ideen-summary.md`** | Enthalten versehentlich eingefügte Prompt-/Shell-Fragmente | QP-02/QP-14: bereinigen, sonst werden Pläne als Code-Quelle missverstanden. |
| **QP-09-Zeilenzahl** | Plan nennt `Engine` 4.021 Zeilen; aktueller Stand ist 3.598 | QP-02: Statuszahlen gegen Code prüfen, nicht aus alten Plänen übernehmen. |

---

## 6. Was qoc nicht von DSH übernehmen sollte

1. **Cordis/TypeScript-Plugin-Runtime.** qoc hat Java-Ports/Adapter und ArchUnit;
   ein Frameworkwechsel würde die vorhandene Stabilität zerstören.
2. **„Everything is a plugin“ für den Kern.** Session, ToolRuntime und Storage
   sollten Kern bleiben; Seams nur dort, wo es echte Varianten gibt.
3. **Per-File-100%-Coverage als Blankoziel.** Sinnvoll für kritische Pfade
   (Approval, Sandbox, Claims, Persistence), nicht als globales Dogma.
4. **DSH-Session-/JSONL-Modell.** qoc ist mit DB-Event-Sourcing, Multi-Tenant-Scopes
   und Migrationen weiter; nicht zurückbauen.
5. **DSH-Workflow-Modell.** DSH führt modellgeschriebene Orchestrierungs-Skripte aus;
   qoc hat visuelle ReactFlow-Workflows. Das ist eine andere Produktentscheidung.

---

## 7. Nächste konkrete Schritte

1. **QP-14 starten:** Inventar aller offenen/partiellen Pläne, toten APIs und
   Flags; `tool-configuration.md`/`ideen-summary.md` bereinigen.
2. **Design-Note „Durable Work Item“** (S1): Work-Item-ID, State-Machine, Events,
   Claim/Lease, Idempotenz, Checkpoint, Recovery. Inputs: QP-06, QP-13,
   Subagent Step 2, Background, Saga M5/M6, Async-Approval, HITL P1.
3. **Design-Note „Interaction Plane“** (S2): Request/Decision, Channels,
   First-Wins, Deadline/Assignee, Audit, Presets. Inputs: QP-07, Async-Approval,
   HITL, ACP, Team, Saga.
4. **Design-Note „Capability & Plugin“** (S3): Service Definition/Provider/Consumer,
   Disposer, Profile/Bundles, fail-loud Discovery. Inputs: QP-05, QP-13, QP-14,
   App-Plugin, Factory, Team, ACP.
5. **Erst danach implementieren:** Welle 1 (S1), dann Welle 2 (S2), dann Welle 3 (S3).
6. **Testmatrix parallel aufbauen:** E2E-Security/UI-Security/Workflow-Editor plus
   ACP/Background/Saga-Szenarien; jeder P0-Fix bekommt einen Test, der ohne Fix rot ist.
7. **Nach jeder Welle:** `docs/meta/STATUS.md`, `docs/meta/TEST-INVENTORY.md`,
   `.ai/FACTS.md` und `.ai/ARCHITECTURE.md` aktualisieren; `./scripts/ci.sh` laufen lassen.

---

## 8. Read Ledger

### DSH

- `deepseek-harness/README.md`
- `deepseek-harness/AGENTS.md`
- `deepseek-harness/docs/architecture.md`
- `deepseek-harness/docs/testing.md`
- `deepseek-harness/docs/defensive-patterns/README.md`
- `deepseek-harness/docs/defensive-patterns/general.md`
- `deepseek-harness/docs/subsystems/sandbox.md`
- `deepseek-harness/docs/subsystems/persistence.md`
- `deepseek-harness/docs/subsystems/approval.md`
- `deepseek-harness/docs/subsystems/credentials.md`
- `deepseek-harness/docs/subsystems/jobs.md`
- `deepseek-harness/docs/subsystems/session-projection.md`
- `deepseek-harness/docs/cookbook/reviewing-persistence-type-changes.md`
- `deepseek-harness/packages/README.md`
- `deepseek-harness/packages/sandbox/README.md`
- `deepseek-harness/packages/credentials/README.md`
- `deepseek-harness/packages/interaction/README.md`
- `deepseek-harness/packages/jobs/README.md`
- `deepseek-harness/packages/session/README.md`
- `deepseek-harness/packages/skill/README.md`
- `deepseek-harness/packages/compaction/README.md`
- `deepseek-harness/packages/spill/README.md`
- `deepseek-harness/packages/workflow/README.md`
- `deepseek-harness/packages/team/README.md`

### qoc-Pläne

- `docs/plans/active/*.md` — alle 18 Dateien inventarisiert; Status-/Offen-Abschnitte
  gelesen.
- `docs/plans/next/*.md` — alle 8 Markdown-Dateien plus `ideen.txt` inventarisiert;
  Status-/Offen-Abschnitte gelesen.
- `docs/plans/tests/*.md` — beide Testpläne gelesen.
- `docs/plans/done/*.md` — alle 20 Dateien über Heading/Status inventarisiert;
  Restpunkte in `done/` geprüft.
- Zusätzlich: `docs/meta/STATUS.md`-Bezug aus QP-02, `docs/meta/TEST-INVENTORY.md`
  als Gate, `.ai/FACTS.md`, `.ai/ARCHITECTURE.md`, `.ai/memory/LESSONS_LEARNED.md`.

### Bewusste Grenzen

- Keine Laufzeitausführung von `mvn verify`, Playwright oder Native-Builds.
- Keine Tiefenanalyse von DSH-Code außerhalb der genannten Docs/Package-READMEs.
- Keine Änderung an qoc-Code oder bestehenden Plänen; nur diese Review-Datei.
