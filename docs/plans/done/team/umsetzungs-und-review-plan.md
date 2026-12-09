# qoc-team – Umsetzungs- und Review-Plan (für einen implementierenden Agenten)

> **Layout-Hinweis (2026-12-09):** Die Module liegen jetzt unter `team/api`
> (`qoc-team-api`), `team/impl` (`qoc-team`) und `team/quarkus`
> (`qoc-team-quarkus`). Pfade in diesem Dokument beziehen sich auf den Stand
> vor dem Move.
>
> **Version:** 1 (2026-12-08)
> **Basis:** Integrationsplan v3 (`docs/plans/done/team/team-module-integration.md`), Modulstruktur v3 (`qoc-team/modulstruktur-und-separierbarkeit.md`), Entscheidungen E-T01…E-T12.
> **Modus:** Ein Agent implementiert in Stufen; nach jeder Stufe Build → Review → Test → Loop, bis das Gate grün ist. Nach jedem Meilenstein vollständige Regression („wieder von vorn").
> **Gültigkeit:** Spec ist Quelle der Wahrheit. Abweichungen werden gemeldet und in die Spec geschrieben, nie still im Code entschieden.

---

## 1. Rollen

| Rolle | Aufgabe | Regeln |
|---|---|---|
| **Implementierer** | Stufe gemäß §7 umsetzen (Code + Tests + Doku) | liest vorab die genannte Spec-Stelle und die gelisteten Code-Dateien; keine Platzhalter, kein TODO-Slop |
| **Reviewer** | Diff gegen Spec und Checkliste prüfen; Befunde mit `Datei:Zeile` | reviewed nur, implementiert nicht; derselbe Agent mit explizitem Rollenwechsel ist erlaubt, ab Meilenstein besser ein zweiter Agent |
| **Plan-Owner** | Eskalationen, Spec-Änderungen, Größen-Anpassungen | bei Architektur-Befund: Spec ändern, nicht im Code workaronden |

**Verbote für beide:** keine Änderungen an `oc/` oder `docs/spec/` ohne Auftrag; keine Commits ohne grüne Gates (siehe §2); keine Secrets; kein stiller `catch`, keine festen Sleeps, `@Disabled` nur mit Eintrag und Grund.

---

## 2. Rahmen und Befehle

Alle Befehle aus `qoc/` (Repository-Root des Maven-Builds).

| Zweck | Befehl | Wann |
|---|---|---|
| Schneller Build | `mvn -q -pl qoc-team-api -am test-compile` (bzw. die betroffenen Module) | nach jedem Inkrement (~30–90 min) |
| Zielteste | `mvn -q -pl qoc-team -am test -Dtest=TeamProvisionerTest` | nach jedem Inkrement |
| Stufen-Gate | `mvn -q -pl qoc-team-api,qoc-team,qoc-team-quarkus -am verify` | Ende jeder Stufe |
| App-Verdrahtung | `mvn -q -Pteam,addons-full -pl quarkus -am package` | wenn `quarkus`/`workflow-runner` berührt sind |
| Meilenstein-Gate | `./run/ci.sh` | Ende jedes Meilensteins (ab M1) |
| Doku-Check | `node docs/tools/check-docs.mjs` | nach Doku-/Status-Änderungen |
| Testinventar | `./run/count-tests.sh --write` | nach jedem Hinzufügen/Entfernen von Tests; `docs/meta/TEST-INVENTORY.md` mitcommitten |
| Coverage | `mvn verify` (JaCoCo-Gate) bzw. `./run/check-coverage.sh` | Commit-Bedingung: ≥ 0.80 Instructions im betroffenen Modul |

**Betriebshinweis:** Postgres-Contract-Tests laufen über Testcontainers (Docker nötig). Ohne Docker: SQLite/In-Memory lokal ausführen, Postgres-Tests im CI-Job führen; sie dürfen nicht still übersprungen werden.

**Commit-Regel (Repo-Verfassung):** ein Commit pro abgeschlossener Stufe, nur wenn Stufen-Gate grün und Coverage ≥ 0.80. Danach: `.ai/FACTS.md`-Eintrag, bei Fehlern `.ai/memory/LESSONS_LEARNED.md`, Kostenzeile im zentralen Ledger, `docs/meta/TEST-INVENTORY.md` aktuell.

---

## 3. Größenrichtlinien („sinnvolle Größe")

| Ebene | Größe | Regel |
|---|---|---|
| Inkrement | 30–90 min, eine Dateigruppe | danach sofort `test-compile` + Zielteste; nie zwei Themen in einem Inkrement |
| Stufe | **≤ 1 PT**, ≤ 15 neue/geänderte Dateien, ≤ ~800 Zeilen inkl. Tests, genau ein Thema | endet immer grün; driftet eine Stufe über ~1,5 PT → splitten, nicht aufblasen |
| Meilenstein | 2–5 Stufen | endet mit voller Regression + `./run/ci.sh` + Deep-Review |
| Gesamt | ~45–70 PT (E-T08) inkl. Reviews und Nacharbeit | entspricht Spec §16; Puffer für Native ist in M8 |

**Anti-Sizing:** keine 3-PT-Stufen (Review wird unbrauchbar), keine 30-Minuten-Stufen (Gate-Overhead frisst die Zeit). Im Zweifel an der thematischen Kohäsion orientieren, nicht an Zeilen.

---

## 4. Der Loop pro Stufe

```text
┌── Stufe n ─────────────────────────────────────────────────────┐
│ A Implement   Produktion + Tests zusammen, in Inkrementen      │
│ B Build       test-compile + Zielteste (schnell)               │
│ C Review      Checkliste §6.1 + Diff gegen Spec-Stelle          │
│ D Test        Stufen-Gate: mvn verify (+ App-Build falls nötig)│
│ E Loop        Befunde → zurück zu A (gleiche Stufe)            │
│               sonst: FACTS + Commit + nächste Stufe             │
└────────────────────────────────────────────────────────────────┘
```

| Phase | Inhalt | Exit-Kriterium |
|---|---|---|
| **A Implement** | Code und Tests gemeinsam je Inkrement; nur die genannte Spec-Stelle; offene Fragen sofort in den Stage-Report statt Eigenentscheid | alle Dateien der Stufe geschrieben, kein TODO |
| **B Build** | `test-compile` + Zielteste je Inkrement | kompiliert, Zielteste grün |
| **C Review** | Selbstreview mit Checkliste §6.1 (10 Punkte); Diff-Stat gegen Zeilenbudget; jede Abweichung von der Spec als Befund notieren | Checkliste leer oder Befunde dokumentiert |
| **D Test** | alle T-IDs der Stufe grün; Stufen-Gate `mvn -q ... verify`; Coverage ≥ 0.80; `git diff --check` sauber | Gate grün |
| **E Loop** | Blocker/Major → A (gleiche Stufe); Minor < 15 min direkt fixen, sonst Backlog-Eintrag für die Folgestufe | Stage-Report komplett, Commit erfolgt |

---

## 5. Eskalation und Abbruch

1. **2 fehlgeschlagene Loops** in einer Stufe → Stufe splitten (nie Umfang heimlich erweitern).
2. **3 fehlgeschlagene Loops** → Stop, Stage-Report an Plan-Owner, Rückfrage statt weiterer Versuche.
3. **Architektur-Befund** (z. B. Extension wird nicht indexiert, CDI-Ambiguität) → Spec-Änderung vorschlagen (Integrationplan v3 + Entscheidungen), nicht im Code workaronden.
4. **Test kann ohne Docker nicht laufen** → als Testcontainer-Job deklarieren, nicht `@Disabled` setzen.

---

## 6. Review-Verfahren

### 6.1 Stufen-Review (jede Stufe, ~10 Minuten)

1. Diff ≤ Zeilen-/Dateienbudget der Stufe?
2. Nur die geplanten Dateien berührt? (`git status`)
3. Spec-Stelle vollständig umgesetzt, ohne stille Abweichung?
4. `quarkus/src/main/java` importiert **kein** `qoc-team`/`qoc-team-quarkus` (nur `qoc-team-api` + generische SPIs)?
5. CDI: genau **ein** Bean pro injiziertem Typ (kein Producer parallel zu `@ApplicationScoped`-Klasse, keine Selbstinjektion von Producer-Typen)?
6. Keine Änderung an `GraphCompiler` (kein `useNodeCatalog`), Migrationspfad `db/migration[-sqlite]`?
7. Neue Tests mappe 1:1 auf die T-IDs der Stufe?
8. Kein stiller `catch`, kein `Thread.sleep`, kein `@Disabled` ohne Eintrag?
9. `git diff --check` sauber, `node docs/tools/check-docs.mjs` grün (falls Doku berührt)?
10. FACTS-Eintrag geschrieben; Coverage ≥ 0.80?

### 6.2 Meilenstein-Review (30–60 Minuten, möglichst zweiter Agent)

- Stichprobe aller Stufen-Reviews; Diff des Meilensteins insgesamt gegen Zeilenbudget.
- **Befundliste aus der Machbarkeitsprüfung** als Checkliste (v3-Änderungstabelle §0 des Integrationsplans, insbesondere: Fabriken statt öffentlicher Implementierungen, `TeamStore` in `qoc-team/store`, `AgentId`→Name vor `runSubagent`, `runPrompt(..., principal)`, `DatabaseMigration @Priority(50)`, CDI-Einzelbean-Regel, `beans.xml` Discovery, `-Pteam,addons-full`).
- Alle bisherigen T-IDs laufen lassen (Regression).
- `./run/ci.sh`.
- Lessons-Learned-Eintrag, bei Plan-Abweichung: Plan aktualisieren (dieses Dokument), nicht nur den Code.

### 6.3 Befund-Format (Reviewer → Implementierer)

```text
B-n | Stufe | Schwere: blocker|major|minor | Datei:Zeile | Befund | Vorschlag
```

- **Blocker/Major:** zurück zu Phase A derselben Stufe; erst weiter, wenn behoben und Gate wieder grün.
- **Minor:** < 15 min Aufwand → direkt in der Stufe fixen; sonst Backlog für die Folgestufe, im Stage-Report dokumentiert.

---

## 7. Stufenplan

Legende je Stufe: **Vorab lesen** (Spec-§ + Code-Dateien), **Ufang** (Richtwert), **Tests** (T-IDs aus Integrationsplan §15), **Gate** (zusätzlich zum Standard-Stufen-Gate).

### M0 – Fundament und Extension-PoC (3–5 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 0.1 | Drei Modul-Skelette: `qoc-team-api`, `qoc-team`, `qoc-team-quarkus`; Root-Aggregator; `team`-Profil in `quarkus/pom.xml` (nur Extension); `qoc.team.enabled=false`; leere Paketstruktur; `TeamArchitectureTest` (Scan `de.augmentia.qoc` **und** `de.augmentia.oc.engine`) | Spec §4, §5, §11.1; `pom.xml`, `quarkus/pom.xml` (Profile) | ~8 Dateien, ~250 Zeilen | T-19 (vakuum-sicher), T-21 via Dependency-Tree | `mvn -q verify` grün, nichts wird geladen |
| 0.2 | `qoc-team-api`: Records und `TeamError` (alle Wertobjekte inkl. Validierung; `TeamPolicy` prüft statt zu klemmen; `TeamCreation.createdAt`; `persistAgents`; `requiresApproval`) | Spec §6.1–§6.3 | ~12 Dateien, ~400 Zeilen | DTO-Validierungstests (Normalfall + Grenzfall je Record) | API-Modul allein grün |
| 0.3 | `qoc-team-api`: Host-Ports und SPI (`AgentDirectory`, `SessionGateway`, `MessageDirectory`, `TeamEventSink`, `Clock`, `TeamChatPort` + Records) | Spec §6.4 | ~8 Dateien, ~300 Zeilen | Contract-Tests mit Test-Fakes | API-Modul grün |
| 0.4a | Extension-PoC Teil 1: `qoc-team-quarkus` mit `beans.xml` (`bean-discovery-mode="all"`), `TeamBeans` (produziert `Clock`, `TeamStore` in-memory, `TeamFacade` mit `() -> enabled`), App-seitig `TeamResource` (API-only, 404/409) und `TeamErrors` | Spec §11.5, §11.7; `QuarkusAddonRegistry.java` (Instance-Muster) | ~8 Dateien, ~400 Zeilen | T-22 (Indexierung), Modus A: Route 404; Modus B: 409 | `-Pteam,addons-full -pl quarkus -am package` grün **und** Default-Build grün |
| 0.4b | Extension-PoC Teil 2: `NodeRegistryContributor` (generisch in `workflow-runner`), Merge in `NodeTypeCatalogService` (leere Registry bei Flag aus), `DatabaseMigration @Priority(50)`, `TeamReconciler` über leerem Store | Spec §10.8, §11.8; `DatabaseMigration.java`, `NodeTypeCatalogService.java` | ~7 Dateien, ~350 Zeilen | Startup-Reihenfolge; `NodeTypeCatalogService`-Merge/Reload | wie 0.4a |

**Bewusster Schnitt (melden, nicht still ändern):** `NodeContributor`-Verdrahtung in `WorkflowResource`/`WorkflowRecovery` gehört erst zu M3, weil die Dispatcher-/Executor-Änderung dort das Thema ist; der PoC beweist dieselbe Naht über `NodeRegistryContributor` + CDI.

### M1 – Persistenz und Migration (5–8 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 1.1 | `qoc-team/domain` + `qoc-team/store` (`TeamStore`, `TeamTx`, `TeamSessionRow`, `TeamPackSource`) + `InMemoryTeamStore` + `TeamStoreFactory` | Spec §5.2, §6.4, §9.1 | ~10 Dateien, ~600 Zeilen | Store-Contract (Memory) | Modul grün, Coverage ≥ 0.80 |
| 1.2 | `JdbcTeamStore` (implementiert `TeamTx`), `V100__team.sql` in `db/migration` **und** `db/migration-sqlite`, `TeamStoreFactory.jdbc` | Spec §7.1, §9.1; `DatabaseMigration.java:58-63` | ~6 Dateien, ~500 Zeilen | Store-Contract SQLite + Postgres (Testcontainers) | beides grün |
| 1.3 | `DatabaseMigration @Priority(50)`, `engine.storage`-Gating in `TeamBeans`, `TeamReconciler` vollständig (`pendingCreations` → applied/failed inkl. Agenten-Aufräumung) | Spec §11.7, §11.8 | ~4 Dateien, ~300 Zeilen | T-18 (JVM-Teil), Reconciler-Test | Migration in JVM nachweisbar |

### M2 – Provisioning (8–12 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 2.1 | Pack: Manifest-Parser, `TeamPackValidator`, `SecretScan`, `TeamPackSourceFactory` (Classpath/File) | Spec §8 | ~8 Dateien, ~500 Zeilen | T-01, T-02, T-20 | Modul grün |
| 2.2 | App-Ports: `EngineAgentDirectory` (session-lokal via `AgentCatalogue.define`, `mayCreateTeam` über Rollen), `Engine.hasTurnsSince`, `EngineSessionGateway` (`runPrompt` mit Principal, `catalogue.nameOf` vor `runSubagent`), `EngineMessageDirectory` | Spec §11.3; `Engine.java:2306-2324`, `AgentCatalogue.java:245-248` | ~7 Dateien, ~450 Zeilen | T-24 (Identitäts-Teil), T-25 | App-Build grün |
| 2.3 | `TeamProvisioner`: preview (sha256, requiresApproval fail-closed), apply (Idempotenz, `pending`, Lead-Slot, Kompensation, `saveMember`) | Spec §9.2 | ~4 Dateien, ~400 Zeilen | T-03, T-04 | Modul grün |
| 2.4 | Undo (archiviert, `hasNewWork(since)`, Entfernen nur mit Recht) | Spec §9.3 | ~2 Dateien, ~200 Zeilen | T-05 | Modul grün |
| 2.5 | `TeamSessionService` (openSession/attachSession, Ownership), `TeamStore.saveSession`, App-`TeamEventSinkBean` (EventBus) | Spec §9.4, §11.7 | ~4 Dateien, ~300 Zeilen | T-06, T-23 | Chat-Session-Lifecycle grün |

### M3 – Workflow-Naht (5–8 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 3.1 | `workflow-runner`: `NodeCallContext`, `NodeHandler`-Default-Overload, `DefaultNodeDispatcher` (runId, hostContributors, `knownHandlerTypes(Iterable)`), `WorkflowExecutor`-Contributors inkl. **Nested-Executor** | Spec §10.2–§10.4; `DefaultNodeDispatcher.java:119-148,703`, `WorkflowExecutor.java:559-561` | ~6 Dateien, ~450 Zeilen | Dispatcher-/Executor-Tests | `workflow-runner` grün |
| 3.2 | `WorkflowResource`/`WorkflowRecovery` injizieren `Instance<NodeContributor>`; `NodeTypeCatalogService`-Merge/Reload/Invalidierung vollständig | Spec §10.4, §10.8 | ~4 Dateien, ~250 Zeilen | Reload behält Team-Nodes; `knownHandlers` | App-Build grün |
| 3.3 | `qoc-team/workflow`: `TeamNodeFactory`, `TeamNodeDescriptors` (nur `team_apply`), `TeamApplyHandler` (vollständiges `TeamError`-Mapping), Extension-Producer; ein Workflow legt ein Team an | Spec §10.1, §10.5–§10.7 | ~8 Dateien, ~500 Zeilen | T-11, T-12, T-13 | E2E: Workflow → Team in DB |

### M4 – Kollaboration (5–8 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 4.1 | `TeamRouter` (Heuristik + `DecisionModel.decide`-Adapter, Parsing gegen Roster) | Spec §14.1; `DecisionRequest.java`, `DecisionResult.java` | ~3 Dateien, ~300 Zeilen | T-07 | Modul grün |
| 4.2 | `TeamDiscussion` (Turns, `[PASS]`, `[ASK_USER]`, `lastText`, Summary) + `team_discuss` | Spec §14.2, §10.1 | ~4 Dateien, ~350 Zeilen | T-08 | Node-Test grün |

### M5 – Delegation (8–12 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 5.1 | `TeamDelegationService` + Guards (Dedupe, Streak ≥ 3 Statuswerte, Relay, Credit-only, Still-on-it, Ordnung) | Spec §14.3 | ~4 Dateien, ~450 Zeilen | T-09 | Modul grün |
| 5.2 | `team_delegate` + Budget-Pause (`DelegationOutcome`) | Spec §14.3, §10.1 | ~3 Dateien, ~250 Zeilen | T-09 (Node-Teil) | E2E grün |

### M6 – Hiring und Capability (5–8 PT; **erst gemeinsam mit WP-03/WP-04 starten**, E-T09)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 6.1 | `AgentCapabilityPolicy` (Tools **und Permissions und Rollen** schneiden), `EngineAgentDirectory` globale Persistenz via `AgentStorePort`, `Engine.capabilitiesOf` | Spec §11.3, §13; `AgentStorePort.java:18-33`, `EngineConfig.java:886-901` | ~5 Dateien, ~400 Zeilen | T-24 vollständig | kein Agent kann mächtiger werden |
| 6.2 | `TeamHiringService` + `HiringEvidence` (specialist/repeated, `MessageId`-Fehler → `TeamError.Invalid`) + Policy/Cap/Denial-Memory + `team_hire` | Spec §14.4, §13 | ~5 Dateien, ~450 Zeilen | T-10 | Node + Service grün |

### M7 – Chat, HTTP und Tools (5–8 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 7.1 | App: `SessionAccessGuard.currentPrincipal` (Security- → Engine-Principal), `SessionResource`-Vorcheck, `TeamDtos` (nullable, kein `Option` im Body), `TeamResource` vollständig | Spec §11.4, §11.5 | ~6 Dateien, ~450 Zeilen | T-15, T-17, T-25 | App-Build grün |
| 7.2 | Extension: `QocTeamChatPort` funktional (archivierte Sessions gefiltert); App: `TeamToolContributor`/`TeamTools` (Principal aus `ToolContext`) | Spec §11.4, §11.6; `QuarkusAddonRegistry.java:29-39` | ~5 Dateien, ~400 Zeilen | T-20, Chat-E2E über Team-Session | Modus B/C/D-Matrix grün |

### M8 – Härtung, Native und CI (3–5 PT)

| Stufe | Ziel | Vorab lesen | Umfang | Tests | Gate |
|---|---|---|---|---|---|
| 8.1 | CI-Matrix: default (API-only, T-21 via `jdeps`), `team-jvm` (`-Pteam,addons-full`), `native-core` teamfrei; T-26 (History-Entfernung) | Spec §11.10, §12, §15 | ~4 Dateien, ~300 Zeilen | T-21, T-22, T-26, T-18 | CI-Matrix grün |
| 8.2 | `native-team`: Reflection-Config für API/Impl/Extension, `beans.xml`-Indexierung im Native-Build, Doku-Update (nur wenn beauftragt) | Spec §11.10 | ~3 Dateien, ~200 Zeilen | T-18 (Native-Teil) | `./run/ci.sh` grün |

---

## 8. Meilenstein-Regression („wieder von vorn")

- **Nach jedem Meilenstein:** alle bisherigen Stufen-Tests laufen lassen (`mvn -q verify` über die Team-Module; kritische T-IDs zusätzlich gezielt), danach `./run/ci.sh` (ab M1). Damit ist der „von vorn"-Loop im Kleinen: jede neue Stufe muss den ganzen bisherigen Stand wieder beweisen.
- **Nach M8 einmal vollständig von vorn:** M0–M8 durchlaufen als reiner Verifikationslauf (keine neuen Features), inkl. Default-Build, `-Pteam,addons-full`, native-team. Erst danach gilt das Vorhaben als done.

---

## 9. Definition of Done (gesamtes Vorhaben)

1. T-01 bis T-26 grün; Postgres-Pfade über Testcontainers.
2. `./run/ci.sh` grün; Coverage ≥ 0.80 in allen drei Team-Modulen.
3. Default-Build enthält `qoc-team-api`, aber keine Team-Impl (T-21 bewiesen).
4. `-Pteam,addons-full` liefert Modus B–D wie in Spec §12.
5. `native-core` teamfrei; `native-team` getestet.
6. ArchUnit-Regeln aus Spec §4 aktiv und grün.
7. `.ai/FACTS.md`, `LESSONS_LEARNED.md`, `docs/meta/TEST-INVENTORY.md` gepflegt; Ledger-Einträge vorhanden.
8. Keine offenen Blocker/Major-Befunde; Minors dokumentiert.

---

## 10. Anhang: Vorlagen

### Stage-Report (pro Stufe, kurz)

```text
Stufe:      M?.?
Gate:       mvn verify grün | Coverage 0.xx | App-Build grün (falls nötig)
Tests:      T-xx, T-yy (neu: a, geändert: b)
Loops:      n (Befunde: ...)
Befunde:    B-1 … (blocker/major/minor, Datei:Zeile)
Abweichungen von der Spec: keine | <Liste + Spec-Ticket>
FACTS/Ledger: erledigt
Commit:     <hash>
```

### Befund (Reviewer)

```text
B-n | Stufe M?.? | Schwere | Datei:Zeile | Befund | Vorschlag
```

---

**Start:** Stufe 0.1. Der Plan ist die Arbeitsreihenfolge; die Spec bleibt die Quelle der Wahrheit. Bei Widerspruch: Spec-Änderung vorschlagen, dann Plan aktualisieren, dann weiter.
