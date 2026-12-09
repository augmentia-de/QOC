# QOC Team-Modul – Integrationsplan (v3)

> **Layout-Hinweis (2026-12-09):** Die Team-Module wurden nach `team/api`
> (`qoc-team-api`), `team/impl` (`qoc-team`) und `team/quarkus`
> (`qoc-team-quarkus`) verschoben. Pfadangaben unten beziehen sich auf den
> Stand vor dem Move.
>
> **Version:** 3 (2026-12-08) – Variante 2: `qoc-team-api` (immer), `qoc-team` (Impl), `qoc-team-quarkus` (Extension im `team`-Profil)
>
> **Status:** Entwurf / Design – keine Produktivänderung
>
> **Scope:** `qoc`, `engine`, `workflow-runner`, `workflow-runner-utils`, `quarkus`, `qoc-team-api`, `qoc-team`, `qoc-team-quarkus`
>
> **Basis:** Plan v2, Entscheidungen E-T01…E-T12, statische Prüfung gegen `qoc@a5e86cfc` (v2: `d669a43b`)
>
> **Prüfung:** statische Code- und Logikprüfung. Kein `mvn verify`, kein Native-Build, kein Testlauf.
>
> **Leitentscheidung:** Teams werden ein **optionaler Bounded Context**. Die API (`qoc-team-api`) liegt immer im Quarkus-Build; die Implementierung (`qoc-team`) und die Quarkus-Extension (`qoc-team-quarkus`) nur im `team`-Profil. `engine` und `workflow-runner` bleiben teamfrei.

---

## 0. Was sich gegenüber v1/v2 geändert hat

### v3 (2026-12-08) – Variante 2

Die Machbarkeitsprüfung gegen `qoc@a5e86cfc` hat gezeigt, dass die Optionalität nicht über eine Profil-Dependency allein entsteht. v3 teilt das Team-Modul deshalb in drei Module und zieht die Quarkus-Adapter aus dem App-Modul heraus:

| # | v2 | v3 |
|---:|---|---|
| 1 | ein Modul `qoc-team` | `qoc-team-api` (immer), `qoc-team` (Impl), `qoc-team-quarkus` (Extension) |
| 2 | `quarkus` importiert `qoc-team` je nach Profil | `quarkus` importiert **nur** `qoc-team-api` und generische SPIs; `qoc-team`/`qoc-team-quarkus` nur über das `team`-Profil |
| 3 | Team-Routen und CDI-Beans direkt in `quarkus/src/main/java` | HTTP, CDI, Chat-Port, Migration, Reconciler in `qoc-team-quarkus` |
| 4 | `TeamBeans` instanziiert `JdbcTeamStore`/`DefaultTeamFacade` | Extension nutzt `TeamStoreFactory`, `TeamFacadeFactory`, `TeamNodeFactory`; Implementierungen bleiben paketprivat |
| 5 | `TeamNodeCatalogInstaller` kennt `TeamFacade`/`TeamNodeProvider` | `NodeTypeCatalogService` mergt generische `NodeRegistryContributor`; `WorkflowResource`/`WorkflowRecovery` nutzen `Instance<NodeContributor>` |
| 6 | `GraphCompiler.useNodeCatalog(...)` | entfällt; `GraphCompiler` bleibt statisch, Validierung bekommt den Katalog als Parameter |
| 7 | `TeamTx`/Port-Skizzen unvollständig | `TeamTx` wird vom JDBC-Adapter implementiert; `saveMember`, `pendingCreations`, `mayCreateTeam`, `hasNewWork(since)` ergänzt |
| 8 | `AgentId` wurde an namensbasierte Engine-Methoden gegeben | `SessionGateway` löst `AgentId` zu Namen auf; `Engine.runPrompt(..., principal)` statt `prompt(...)` |
| 9 | Agenten nur über `AgentCatalogue.define` (in-memory) | `AgentDirectory.create` persistiert über `AgentStorePort` oder legt bewusst session-lokal an; Rollen/Permissions werden geschnitten |
| 10 | kein Schreibpfad für `team_session` | `TeamFacade.openSession`/`attachSession`, `TeamStore.saveSession`, HTTP-Endpoint |
| 11 | Migrationspfad `db/migration-team` | `db/migration/V100__team.sql` und `db/migration-sqlite/V100__team.sql` im `qoc-team`-JAR |
| 12 | Startup-Reihenfolge ohne Priorität auf `DatabaseMigration` | `DatabaseMigration` `@Priority(50)`, `TeamReconciler` `@Priority(200)`, `WorkflowRecovery` danach |
| 13 | ArchUnit-Scan nur `de.augmentia.qoc` | zusätzlich `de.augmentia.oc.engine`; App-→Impl-Regel und Fabrik-Sichtbarkeit |
| 14 | `Option<String>` direkt als HTTP-DTO | getrennte HTTP-DTOs mit nullable Feldern; `Option` bleibt API-intern |
| 15 | Logikfehler in Delegation/Diskussion | Failure-Streak mit Mindestanzahl, definierter `lastText`, Lead-Slot statt `get(0)`, vollständiges `TeamError`-Mapping |

Die v2-Korrekturen bleiben gültig. Die folgende Tabelle dokumentiert sie als Historie:

### v2 (2026-12-06) – Korrekturen gegenüber v1

v1 war ein Architekturentwurf. Die Prüfung gegen den Code ergab folgende Korrekturen und Ergänzungen:

| # | v1 | v2 |
|---:|---|---|
| 1 | Team-Migrationen über `quarkus.flyway.locations` | **Korrektur:** `DatabaseMigration` hardcodet die Locations (`DatabaseMigration.java:58-62`). v2 entscheidet zwischen reserviertem Versionsbereich und eigener Team-History. |
| 2 | `NodeCallContext` nutzt `cacheKey` als Run-ID | **Korrektur:** `cacheKey` ist die Session-ID (`WorkflowExecutor.java:561-562`). v2 führt `runId` explizit. |
| 3 | `NodeResult.failed("POLICY_REJECTED")` | **Korrektur:** `ErrorCode.fromString` kennt den Code nicht → `RETRYABLE_FAILURE`. v2 nutzt `ERR_POLICY_VIOLATION` oder expliziten `GlobalStatus`. |
| 4 | `legacyPrompt(...)` | **Korrektur:** der bestehende Pfad ist `PromptResponses.run(...)` (`SessionResource.java:224`). |
| 5 | Team-Chat-Port fällt bei leerem Ergebnis still auf Legacy zurück | **Korrektur:** kein stiller Fallback. Ein Team-Turn ohne Port ist ein expliziter Fehler. |
| 6 | `qoc-team` in `engine-all` | **Korrektur:** `engine-all` ist „engine plus Addons“; `qoc-team` zieht `workflow-runner` ein. Nur Quarkus-Profile. |
| 7 | `apply(TeamPlan)`, `discuss(Plan)`, `delegate(Plan)` | **Korrektur:** ein Client-Plan ist fälschbar. v2 plant serverseitig neu und übergibt nur `TeamSpec`/Prompt/Hinweis. |
| 8 | `teamOfSession` ohne Speicher | **Ergänzung:** Tabelle `team_session`. |
| 9 | `AgentDirectory` ohne Schreiboperation | **Ergänzung:** `create`, `remove`, `hasNewWork`. |
| 10 | `TeamStore.inTransaction(Work<T>)` | **Präzisiert:** transaktionsgebundener `TeamTx` mit ThreadLocal-Connection beim JDBC-Adapter. |
| 11 | Katalog-Merge per `@PostConstruct` | **Korrektur:** `WorkflowRecovery` läuft über `StartupEvent` (`WorkflowRecovery.java:67`). v2 ordnet per `@Priority`. |
| 12 | `knownHandlers()` cached | **Korrektur:** Cache muss invalidiert werden, sonst fehlen Team-Handler nach dem Provider-Setzen. |
| 13 | `TeamNodeContributor` per ServiceLoader | **Korrektur:** ServiceLoader braucht einen No-Arg-Konstruktor. v2 empfiehlt Host-Verdrahtung; Standalone nur über `TeamRuntimeProvider`. |
| 14 | `ValidationResult` als Record mit Cast auf `ArrayList` | **Korrektur:** einfache finale Klasse. |
| 15 | Pack-`workspace` wird übernommen | **Korrektur:** nur ein Hinweis; der Pfad kommt von der Person und wird auf Kollisionen geprüft. |
| 16 | Native Reflection nur mit Konstruktoren | **Korrektur:** Jackson braucht Felder/Methoden; v2 ergänzt sie. |
| 17 | Undo entfernt Agenten | **Gap geschlossen:** Team-Session und Chat werden archiviert, nicht gelöscht – wie kwants `archived-team-*`. |
| 18 | Kwant-Konstanten fehlen | **Ergänzung:** Anhang B mit allen Werten und Quellen. |
| 19 | Delegations-Guards nur Prosa | **Ergänzung:** konkrete Guard-Implementierung (Abschnitt 14). |
| 20 | Kein HTTP-Fehlermapping | **Ergänzung:** `TeamError` → Status/Codes (Abschnitt 11). |
| 21 | Quarkus-Extension nicht betrachtet | **Idee ergänzt:** ausgelagertes `qoc-team-quarkus`-Extension-Modul, Optionen und Nahtstellen in §11.10. |

---

## 1. Entscheidung in einem Satz

`qoc-team` wird in drei Maven-Module geteilt: `qoc-team-api` (öffentliche Fassade, Ports, SPI), `qoc-team` (Domäne, Use Cases, Persistenz, Workflow-Node-Adapter) und `qoc-team-quarkus` (Quarkus-Extension: HTTP, CDI, Chat-Port, Startup, Migration). `qoc-team-api` liegt immer im Quarkus-Build; `qoc-team` und `qoc-team-quarkus` nur im `team`-Profil. `engine` bleibt teamfrei; `workflow-runner` bekommt nur generische SPIs (`NodeCallContext`, `NodeRegistryContributor`, Contributor-Injektion); `quarkus` verdrahtet nur API-Typen und generische SPIs.

```text
Chat ohne Impl      -> bestehender Session-/Engine-Pfad; qoc-team-api ist inert
Workflow ohne Impl  -> bestehende Built-in-Nodes; team_* ist unbekannt
Chat mit Team       -> TeamChatPort (qoc-team-api) -> qoc-team-quarkus -> TeamFacade
Workflow mit Team   -> NodeContributor/NodeRegistryContributor (generisch) -> qoc-team
Impl nicht da       -> Team-Routen 404; keine Nodes/Tools; API-Typen allein bewirken nichts
Impl da, Flag aus   -> Team-Routen antworten 409 team_disabled; keine Team-Wirkung
```

---

## 2. Ziele und Nicht-Ziele

### Ziele

1. **Drei Module, eine Domäne:** `qoc-team-api` (API/Ports/SPI), `qoc-team` (Impl), `qoc-team-quarkus` (Extension).
2. **Keine** Team-Logik in `engine`, `ContextBuilder`, `QocEngine` oder `SessionResource`-Kernlogik; die App nutzt nur API-Typen und generische SPIs.
3. **Workflow-Node-Integration** ohne zweite Implementierung: Node ruft dieselbe `TeamFacade` auf.
4. **Optionale Ausführbarkeit:** `qoc-team-api` ist immer da; `qoc-team`/`qoc-team-quarkus` nur im `team`-Profil. Ohne Impl laufen Chat und Workflow exakt wie heute; API-only-Team-Routen liefern 404, es gibt keine Team-Nodes oder -Tools.
5. **Testbarkeit:** API, Domäne und Use Cases ohne Quarkus, ohne HTTP, ohne echte Datenbank; Extension separat.
6. **Sicherheit:** Packs/Templates können keine Rechte, Tools, MCP-Server, Provider oder Approvals mitbringen; Agenten erhalten höchstens die Capabilities des Aufrufers.
7. **Klare Fehler:** Ein Team-Workflow ohne Impl wird validiert und abgelehnt; eine Team-Session ohne Impl bleibt eine normale Session; kein stiller Fallback auf eine andere Team-Semantik.
8. **Nachvollziehbarkeit:** jede Team-Erstellung, Delegation und jeder Hire hat einen Datensatz und ist undo-bar.

### Nicht-Ziele

- Kein neues Agenten-/Session-Modell.
- Keine Änderung an `Principal`, `SessionId`, `PermissionRules` oder `ToolRuntime` außer der in §11 beschriebenen generischen Principal-Abbildung.
- Keine Team-Logik in `engine`-Core.
- Kein dynamisches Nachladen von Team-JARs zur Laufzeit; `qoc-team-quarkus` ist eine Compile-Zeit-Extension im `team`-Profil.
- Keine Team-Implementierung im Default-Build; `qoc-team-api` ist als API-Modul erlaubt und inert.
- Keine UI-Vollintegration in diesem Schritt; die UI setzt später auf dieselbe HTTP-API.
- Keine Feature-Parität mit allen kwant-Produktfunktionen (Pockets, Missions, Zombie usw.).

---

## 3. Betriebsmodi

| Modus | `qoc-team-api` | `qoc-team`/`qoc-team-quarkus` | Flag | Verhalten |
|---|---|---|---|---|
| **A – ohne Impl** | ja | nein | – | Chat/Workflow wie heute; API-Typen sind inert; Team-Routen liefern 404; keine Team-Nodes, -Tools |
| **B – Impl da, Team aus** | ja | ja | `qoc.team.enabled=false` | Extension geladen; Team-Routen antworten `409 team_disabled`; Chat/Workflow wie A. Die Migration kann inert Tabellen anlegen (siehe §7). |
| **C – Impl + Flag, kein Team-Kontext** | ja | ja | `true` | Chat/Workflow normal; `TeamFacade` wird nicht aufgerufen |
| **D – Team-Kontext** | ja | ja | `true` | Routing, Diskussion, Delegation, Hiring aktiv |

Default ist **B**: `qoc.team.enabled=false`. Modus A ist die einzige Variante ohne `qoc-team`-Implementierung im Build; `qoc-team-api` bleibt als kleine, verhaltensfreie API immer vorhanden.

---

## 4. Abhängigkeiten und ArchUnit-Regeln

```text
                         ┌──────────────────────────┐
                         │        quarkus           │
                         │ HTTP · CDI · Tools       │
                         └───────┬──────────┬───────┘
                                 │ immer    │ nur -Pteam
                         ┌───────▼──────┐  ┌▼─────────────────────┐
                         │ qoc-team-api │  │ qoc-team-quarkus     │
                         │ API · Ports  │  │ CDI · HTTP · Startup │
                         └───────┬──────┘  └──────┬───────────────┘
                                 │                │
                         ┌───────▼────────────────▼───────┐
                         │           qoc-team             │
                         │ domain · app · adapter · workflow│
                         └───────┬─────────────────┬───────┘
                                 │                 │
                         ┌───────▼──────┐  ┌───────▼──────────┐
                         │    engine    │  │ workflow-runner  │
                         │ Agent/Session│  │ Node-SPI         │
                         └──────────────┘  └──────────────────┘
```

Regeln:

1. `engine` importiert nie `qoc-team*`.
2. `workflow-runner` importiert nie `qoc-team*`.
3. `qoc-team-api` importiert nie `qoc-team`, `quarkus`, `jakarta.*`, `javax.ws.rs.*`, `java.sql`, Jackson oder Flyway. Es hängt nur von `engine`-Core-Modelltypen ab.
4. `qoc-team` importiert nie `quarkus`, `jakarta.*`, `javax.ws.rs.*`; `java.sql`/Jackson/Flyway nur in `adapter` bzw. der Persistenz in `app`.
5. `qoc-team-quarkus` importiert `qoc-team-api`, `qoc-team` und Quarkus-APIs; **nie** das `quarkus`-App-Modul (`de.augmentia.oc.engine.http..`).
6. `quarkus` importiert in `src/main/java` nur `qoc-team-api` und generische SPIs (`NodeContributor`, `NodeRegistryContributor`); **nie** `qoc-team` oder `qoc-team-quarkus`.
7. `quarkus` hängt immer von `qoc-team-api` ab; `qoc-team`/`qoc-team-quarkus` nur im `team`-Profil.
8. `qoc-team` und `qoc-team-quarkus` sind nicht Teil von `engine-all` und nicht in `addons-full`.

ArchUnit (Auszug):

```java
@AnalyzeClasses(packages = {"de.augmentia.qoc", "de.augmentia.oc.engine"})
class TeamArchitectureTest {

    @ArchTest
    static final ArchRule engine_does_not_depend_on_team =
            noClasses().that().resideInAPackage("de.augmentia.oc.engine..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("de.augmentia.qoc.team..");

    @ArchTest
    static final ArchRule workflow_does_not_depend_on_team =
            noClasses().that().resideInAPackage("de.augmentia.qoc.workflowrunner..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("de.augmentia.qoc.team..");

    @ArchTest
    static final ArchRule app_uses_only_team_api =
            noClasses().that().resideInAPackage("de.augmentia.oc.engine.http..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "de.augmentia.qoc.team.store..",
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..",
                            "de.augmentia.qoc.team.workflow..",
                            "de.augmentia.qoc.team.quarkus..");

    @ArchTest
    static final ArchRule team_core_does_not_depend_on_host =
            noClasses().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.api..",
                            "de.augmentia.qoc.team.port..",
                            "de.augmentia.qoc.team.store..",
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("jakarta..", "io.quarkus..", "javax.ws.rs..");

    @ArchTest
    static final ArchRule team_quarkus_does_not_depend_on_app =
            noClasses().that().resideInAPackage("de.augmentia.qoc.team.quarkus..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("de.augmentia.oc.engine.http..");

    @ArchTest
    static final ArchRule only_factories_are_public_in_impl =
            classes().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..")
                    .and().haveSimpleNameNotEndingWith("Factory")
                    .should().notBePublic();
}
```

`api` und `port` bleiben öffentlich. In `qoc-team` sind die Fabriken (`TeamFacadeFactory`, `TeamStoreFactory`, `TeamPackSourceFactory`, `TeamNodeFactory`) öffentlich; `app` und `adapter` sind sonst paketprivat. Die Domänen-Records (`Team`, `TeamDelegation`, `TeamHire`, `TeamPack`) sind public, weil `TeamStore`/`TeamPackSource` sie zurückgeben; sie sind nicht Teil der API.

## 5. Modulstruktur

### 5.1 `qoc-team-api` (immer im Quarkus-Build)

```text
qoc-team-api/
  pom.xml
  src/main/java/de/augmentia/qoc/team/
    api/
      TeamFacade.java
      TeamId.java · TeamView.java · TeamSpec.java · TeamPreview.java
      TeamResult.java · TeamCreation.java · CreationId.java · IdempotencyKey.java
      TeamMember.java · TeamPolicy.java · TeamSession.java
      CollaborationHint.java · TeamAnswer.java
      HireProposal.java · HireDecision.java · HireId.java
      TeamError.java · UndoResult.java
    port/
      AgentDirectory.java
      SessionGateway.java
      MessageDirectory.java
      TeamEventSink.java
      Clock.java
      TeamChatPort.java
  src/main/resources/META-INF/native-image/de.augmentia.qoc/qoc-team-api/reflect-config.json
```

`api` und `port` sind öffentlich. Das Modul enthält keine Implementierung, kein Quarkus, kein JAX-RS, kein Jackson und kein `java.sql`.

### 5.2 `qoc-team` (nur `team`-Profil)

```text
qoc-team/
  pom.xml
  src/main/java/de/augmentia/qoc/team/
    domain/
      Team.java · TeamPack.java · TeamDelegation.java · TeamHire.java
      Plan.java · PlannedAgent.java · PlannedSkill.java · PlannedRoutine.java
    app/
      DefaultTeamFacade.java
      TeamFacadeFactory.java          (öffentlich)
      TeamProvisioner.java
      TeamSessionService.java
      TeamRouter.java
      TeamDiscussion.java
      TeamDelegationService.java
      TeamHiringService.java
      TeamPackValidator.java
      SecretScan.java
    store/
      TeamStore.java · TeamTx.java · TeamSessionRow.java
      TeamPackSource.java
    adapter/
      TeamStoreFactory.java           (öffentlich)
      JdbcTeamStore.java
      InMemoryTeamStore.java
      TeamPackSourceFactory.java      (öffentlich)
      ClasspathTeamPackSource.java
      FileTeamPackSource.java
    workflow/
      TeamNodeFactory.java            (öffentlich)
      TeamNodeDescriptors.java
      TeamNodeHandlers.java
  src/main/resources/
    db/migration/V100__team.sql
    db/migration-sqlite/V100__team.sql
    META-INF/native-image/de.augmentia.qoc/qoc-team/reflect-config.json
```

`qoc-team` enthält Domäne, Use Cases, Persistenz, Workflow-Nodes und die Fabriken. Es hängt von `qoc-team-api`, `engine` und `workflow-runner` ab. `java.sql`/Jackson/Flyway nur in `adapter`/`app`-Persistenz. Keine Quarkus-/Jakarta-Abhängigkeit.

### 5.3 `qoc-team-quarkus` (Extension, nur `team`-Profil)

```text
qoc-team-quarkus/
  pom.xml
  src/main/java/de/augmentia/qoc/team/quarkus/
    TeamBeans.java
    QocTeamChatPort.java
    TeamMigration.java
    TeamReconciler.java
    TeamNodeContributors.java
    TeamNodeRegistryContributor.java
  src/main/resources/
    META-INF/beans.xml
    META-INF/native-image/de.augmentia.qoc/qoc-team-quarkus/reflect-config.json
```

Die Extension verdrahtet CDI, Chat-Port, Migration, Reconciler und die generischen Node-SPIs. HTTP und Tool-Registrierung bleiben API-only im App-Modul. Die Extension hängt **nicht** vom `quarkus`-App-Modul ab; die Ports (`AgentDirectory`, `SessionGateway`, `MessageDirectory`) werden im App-Modul implementiert und per CDI injiziert.

### 5.4 Fabriken statt öffentlicher Implementierungen

Die Extension importiert keine `DefaultTeamFacade`, `JdbcTeamStore` oder `TeamApplyHandler`. Sie nutzt nur:

```java
TeamFacade facade = TeamFacadeFactory.create(store, agents, sessions, messages, events, clock, () -> enabled);
TeamStore store = TeamStoreFactory.jdbc(dataSource);       // oder TeamStoreFactory.inMemory(clock)
NodeContributor nodes = TeamNodeFactory.contributor(facade, () -> enabled);
NodeRegistry registry = TeamNodeFactory.registry();
```

Damit bleiben `app` und `adapter` (außer den Fabriken) paketprivat; `domain`-Records sind public, weil die Store-Ports sie zurückgeben. Die ArchUnit-Regel erlaubt Public nur für die Fabriken und die Store-/Domain-Typen.

## 6. Öffentliche API (v3)

### 6.1 Fassade

```java
package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;

import java.util.List;
import java.util.Optional;

/**
 * Einzige öffentliche API des Team-Moduls.
 *
 * <p>HTTP, Workflow-Nodes und Tools rufen ausschließlich diese Fassade auf.
 * Kein Client sendet einen fertigen Ausführungsplan: die Fassade plant und
 * validiert jede Aktion selbst.</p>
 */
public interface TeamFacade {

    // --- Provisioning -----------------------------------------------------

    /** Trockenlauf: was würde entstehen, mit Warnungen/Fehlern. Nicht ausführbar. */
    TeamPreview preview(TeamSpec spec, Principal principal);

    /** Plant die Spezifikation erneut (serverseitig) und legt alles an. */
    TeamResult apply(TeamSpec spec, IdempotencyKey key, Principal principal);

    /** Nimmt eine Erstellung innerhalb des Undo-Fensters zurück. */
    UndoResult undo(CreationId creation, Principal principal);

    // --- Lesen ------------------------------------------------------------

    Optional<TeamView> find(TeamId id, Principal principal);

    List<TeamView> list(ProjectId project, Principal principal);

    // --- Kollaboration ----------------------------------------------------

    /** Beratender Hinweis für die UI; keine Ausführungsberechtigung. */
    CollaborationHint route(TeamId team, String prompt, Principal principal);

    /** Führt den Hinweis aus; die Fassade prüft Sprecher und Limits erneut. */
    TeamAnswer answer(TeamId team, String prompt, CollaborationHint hint, Principal principal);

    TeamAnswer answerDirect(TeamId team, String prompt, Principal principal);

    TeamAnswer discuss(TeamId team, String prompt, Principal principal);

    TeamAnswer delegate(TeamId team, String prompt, Principal principal);

    // --- Hiring -----------------------------------------------------------

    HireDecision proposeHire(TeamId team, HireProposal proposal, Principal principal);

    HireDecision decideHire(HireId hire, boolean accept, Principal principal);

    // --- Sessions ---------------------------------------------------------

    /** Legt eine neue Team-Chat-Session an und bindet sie an das Team. */
    TeamSession openSession(TeamId team, Principal principal);

    /** Bindet eine bestehende Session an das Team (Ownership geprüft). */
    TeamSession attachSession(TeamId team, SessionId session, Principal principal);

    /** Team, zu dem eine Session gehört; leer für normale Einzel-Chats. */
    Optional<TeamSession> sessionOf(SessionId session);
}
```

**Warum keine `TeamPlan`-Ausführung mehr?** Ein Plan über HTTP ist frei manipulierbar. `preview` ist reine Anzeige; `apply` bekommt die Spezifikation und plant erneut. `answer/discuss/delegate` bekommen nur den Prompt und einen Hinweis, nie eine Sprecherliste vom Client.

### 6.2 Wertobjekte

```java
package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record TeamId(String value) {
    public TeamId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("team id must not be blank");
    }
}

public record CreationId(String value) {
    public CreationId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("creation id must not be blank");
    }
}

public record IdempotencyKey(String value) {
    public IdempotencyKey {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("idempotency key must not be blank");
        if (value.length() > 200) throw new IllegalArgumentException("idempotency key is longer than 200");
    }
}

public record TeamMember(AgentId agentId, String role, boolean lead) {
    public TeamMember {
        if (agentId == null) throw new IllegalArgumentException("agentId must not be null");
        if (role == null) role = "";
    }
}

/**
 * Team-Verhalten. Die Defaults spiegeln die kwant-Grenzen, damit die Logik
 * vergleichbar bleibt; ein Host darf sie über die Owner-Konfiguration ändern.
 */
public record TeamPolicy(
        String routingMode,          // auto | direct | discuss | delegate
        String hiringMode,           // ask | auto
        int autoHireCapPerDay,        // kwant: 3
        int maxDiscussionTurns,       // kwant: 5
        int maxTurnsPerAgent,         // kwant: 2
        int maxDelegationsPerRequest  // kwant: 64
) {
    public static TeamPolicy defaults() {
        return new TeamPolicy("auto", "ask", 3, 5, 2, 64);
    }

    public TeamPolicy {
        if (routingMode == null || routingMode.isBlank()) routingMode = "auto";
        if (!Set.of("auto", "direct", "discuss", "delegate").contains(routingMode)) {
            throw new IllegalArgumentException("unknown routing mode: " + routingMode);
        }
        if (hiringMode == null || hiringMode.isBlank()) hiringMode = "ask";
        if (!Set.of("ask", "auto").contains(hiringMode)) {
            throw new IllegalArgumentException("unknown hiring mode: " + hiringMode);
        }
        if (autoHireCapPerDay < 0) throw new IllegalArgumentException("autoHireCapPerDay must not be negative");
        if (maxDiscussionTurns <= 0) throw new IllegalArgumentException("maxDiscussionTurns must be positive");
        if (maxTurnsPerAgent <= 0) throw new IllegalArgumentException("maxTurnsPerAgent must be positive");
        if (maxDelegationsPerRequest <= 0) throw new IllegalArgumentException("maxDelegationsPerRequest must be positive");
    }
}

/**
 * Was eine Person anlegen möchte. Der Server darf Felder ergänzen oder
 * ablehnen; er führt nie einen mitgeschickten Plan aus.
 */
public record TeamSpec(
        ProjectId projectId,
        String name,
        String description,
        Option<String> packId,
        List<TeamMember> members,
        Map<String, String> names,     // Pack-Slots -> gewählte Namen
        Map<String, String> answers,  // Antworten auf die Pack-Asks
        TeamPolicy policy,
        String workspaceHint,
        boolean persistAgents   // true = Agenten global persistieren; braucht Approval (E-T04)
) {
    public TeamSpec {
        if (projectId == null) throw new IllegalArgumentException("projectId must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("team name must not be blank");
        members = members == null ? List.of() : List.copyOf(members);
        names = names == null ? Map.of() : Map.copyOf(names);
        answers = answers == null ? Map.of() : Map.copyOf(answers);
        policy = policy == null ? TeamPolicy.defaults() : policy;
        if (workspaceHint == null) workspaceHint = "";
    }
}

public record TeamPreview(
        String sha256,
        List<PlannedAgent> agents,
        List<PlannedSkill> skills,
        List<PlannedRoutine> routines,
        List<String> warnings,
        List<String> errors,
        boolean requiresApproval,
        String approvalReason
) {
    public TeamPreview {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        errors = errors == null ? List.of() : List.copyOf(errors);
        if (approvalReason == null) approvalReason = "";
    }
    public boolean ok() { return errors.isEmpty(); }
}

public record PlannedAgent(String slot, String name, String role, String model, List<String> tools) {}
public record PlannedSkill(String ownerSlot, String name) {}
public record PlannedRoutine(String ownerSlot, String name, String cron) {}

public record TeamResult(
        TeamId teamId,
        List<AgentId> createdAgentIds,
        List<String> createdSkillIds,
        List<String> createdRoutineIds,
        CreationId creationId
) {}

public record TeamCreation(
        CreationId id,
        TeamId teamId,
        String requestSha256,
        TeamResult result,
        String status,          // pending | applied | undone | failed
        Instant createdAt,
        Instant undoUntil
) {}

public record UndoResult(boolean undone, List<String> removed, List<String> kept) {}

public record CollaborationHint(Kind kind, List<AgentId> suggestedSpeakers, String reason) {
    public enum Kind { DIRECT, DISCUSS, DELEGATE }

    public CollaborationHint {
        suggestedSpeakers = suggestedSpeakers == null ? List.of() : List.copyOf(suggestedSpeakers);
        if (reason == null) reason = "";
    }
}

public record TeamAnswer(
        String text,
        List<AgentId> contributors,
        long inputTokens,
        long outputTokens,
        Map<String, Object> meta
) {}

public record TeamSession(TeamId teamId, SessionId sessionId) {}

public record HireId(String value) {
    public HireId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("hire id must not be blank");
    }
}

public record HireProposal(
        String name,
        String role,
        String instructions,
        String model,
        List<String> tools,
        String reason,
        Map<String, Object> evidence
) {}

public record HireDecision(
        HireId hireId,
        boolean accepted,
        TeamId teamId,
        List<AgentId> createdAgentIds
) {}

public record TeamView(
        TeamId id,
        ProjectId projectId,
        String name,
        String description,
        AgentId leadAgentId,
        List<TeamMember> members,
        TeamPolicy policy,
        Instant createdAt
) {}
```

### 6.3 Fehler

```java
package de.augmentia.qoc.team.api;

public sealed class TeamError extends RuntimeException
        permits TeamError.NotFound, TeamError.Forbidden, TeamError.Conflict,
                TeamError.Invalid, TeamError.PolicyDenied, TeamError.Disabled {

    public TeamError(String message) { super(message); }

    public static final class NotFound extends TeamError {
        public NotFound(String what) { super(what + " not found"); }
    }

    public static final class Forbidden extends TeamError {
        public Forbidden(String why) { super(why); }
    }

    public static final class Conflict extends TeamError {
        public Conflict(String why) { super(why); }
    }

    public static final class Invalid extends TeamError {
        public Invalid(String why) { super(why); }
    }

    public static final class PolicyDenied extends TeamError {
        public PolicyDenied(String why) { super(why); }
    }

    public static final class Disabled extends TeamError {
        public Disabled() { super("teams are turned off on this server"); }
    }
}
```

### 6.4 Ports

Die Ports sind bewusst getrennt: **Host-Ports** liegen in `qoc-team-api` und verwenden nur API-/Engine-Core-Typen; **Persistenz-Ports** liegen in `qoc-team/store`, weil sie Domänentypen zurückgeben. So hängt `qoc-team-api` nicht von der Implementierung ab.

**Host-Ports (`qoc-team-api`)**:

```java
package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AgentDirectory {
    Optional<AgentInfo> find(AgentId id);
    List<AgentInfo> list(ProjectId project);
    boolean mayUse(AgentId id, Principal principal, ProjectId project);
    boolean mayCreateTeam(ProjectId project, Principal principal);
    boolean exists(ProjectId project, String name);

    /** Legt einen Agenten an; Tools/Rechte werden auf den Aufrufer geschnitten. */
    AgentId create(NewAgent agent, Principal principal);

    /** Entfernt einen Agenten, wenn der Aufrufer es darf. */
    boolean remove(AgentId id, Principal principal);

    /** Ob seit {@code since} neue Arbeit des Agenten existiert (Undo löscht dann nicht). */
    boolean hasNewWork(AgentId id, Instant since);
}

public record AgentInfo(AgentId id, String name, String role, List<String> tools,
                        boolean persistent) {}

public record NewAgent(String name, String role, String persona, String soul,
                       String model, List<String> allowedTools, boolean persistent) {}

public interface SessionGateway {
    SessionId createSession(AgentId agent, SessionOptions options, Principal principal);
    SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal);
    SessionResult runChild(SessionId parent, AgentId child, String prompt,
                           SessionOptions options, Principal principal);
}

public record SessionResult(String text, SessionId sessionId, long inputTokens, long outputTokens) {}

public record SessionOptions(String purpose, String idempotencyKey, int maxTurns) {}

public interface MessageDirectory {
    /** Ob `id` eine Nachricht der Person im Projekt `project` ist. */
    boolean isPersonMessage(MessageId id, ProjectId project);
}

public interface TeamEventSink {
    void emit(String type, java.util.Map<String, Object> data);
}

public interface Clock {
    Instant now();
}

public interface TeamChatPort {
    boolean handles(SessionId session);
    /** Wirft {@link de.augmentia.qoc.team.api.TeamError}, nie ein leeres Optional. */
    TeamChatResult prompt(SessionId session, String text, Principal principal);
}

public record TeamChatResult(String text, String finish, long inputTokens, long outputTokens) {}
```

**Persistenz-Ports (`qoc-team/store`)**:

```java
package de.augmentia.qoc.team.store;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.qoc.team.api.*;
import de.augmentia.qoc.team.domain.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TeamStore {

    Optional<Team> find(TeamId id);
    List<Team> list(ProjectId project);
    void save(Team team);
    void saveMember(TeamId team, AgentId agent, String role, boolean lead);
    void archive(TeamId id, Instant at);

    Optional<TeamCreation> creation(CreationId id);
    Optional<TeamCreation> creationByKey(ProjectId project, IdempotencyKey key);
    List<TeamCreation> pendingCreations();
    void saveCreation(TeamCreation creation);
    void markCreation(CreationId id, String status);

    Optional<TeamSessionRow> session(SessionId session);
    void saveSession(TeamSessionRow row);
    void archiveSessions(TeamId team, Instant at);

    Optional<TeamDelegation> delegation(String id);
    void saveDelegation(TeamDelegation delegation);

    Optional<TeamHire> hire(HireId id);
    List<TeamHire> hires(TeamId team, String status);
    void saveHire(TeamHire hire);

    <T> T inTransaction(TransactionWork<T> work);

    @FunctionalInterface
    interface TransactionWork<T> {
        T run(TeamTx tx);
    }
}

/** Transaktionsgebundene Sicht; der JDBC-Adapter implementiert dieses Interface. */
public interface TeamTx extends TeamStore {}

public record TeamSessionRow(SessionId sessionId, TeamId teamId, Instant createdAt,
                             Option<Instant> archivedAt) {}
```

**HTTP-DTOs:** `TeamSpec` und die übrigen API-Records werden nicht direkt als Request-Body verwendet. Die Quarkus-Extension mappt auf getrennte DTOs mit nullable Feldern; `Option` wird nicht über Jackson serialisiert.

**Bewusst gestrichen:** ein eigener `ApprovalGateway`. Team-Approvals nutzen die vorhandenen Workflow-Pause-/HITL-Mechanismen (`NodeResult.paused`) bzw. die Person-Aktionen `decideHire`/`undo`. Ein zweites Approval-System neben `PermissionEngine` wäre eine Sicherheitslücke.

---

## 7. Persistenz und Migrationen

### 7.1 Tabellen

```sql
-- qoc-team/src/main/resources/db/migration/V100__team.sql
create table team (
  id              text primary key,
  project_id      text not null,
  name            text not null,
  description     text,
  lead_agent_id   text not null,
  policy_json     text not null,
  workspace_hint  text,
  created_at      text not null,
  archived_at     text
);

create unique index team_project_name
  on team (project_id, lower(name)) where archived_at is null;

create table team_member (
  team_id    text not null references team(id) on delete cascade,
  agent_id   text not null,
  role       text not null default '',
  position   integer not null,
  is_lead    integer not null default 0,
  primary key (team_id, agent_id)
);

-- Eine Team-Session (Chat) und ihr Archivzustand. Kein FK auf session:
-- das Team-Modul bleibt ohne Engine-Schema entfernbar.
create table team_session (
  session_id  text primary key,
  team_id     text not null references team(id) on delete cascade,
  created_at  text not null,
  archived_at text
);
create index team_session_by_team on team_session (team_id);

create table team_creation (
  id              text primary key,
  project_id      text not null,
  idempotency_key text,
  request_sha256  text not null,
  team_id         text not null,
  result_json     text,
  status          text not null check (status in ('pending','applied','undone','failed')),
  undo_until      text,
  created_at      text not null
);

create unique index team_creation_idem
  on team_creation (project_id, idempotency_key)
  where idempotency_key is not null;

create table team_delegation (
  id                  text primary key,
  team_id             text not null references team(id) on delete cascade,
  lead_agent_id       text not null,
  specialist_agent_id text not null,
  parent_session_id   text,
  child_session_id    text,
  task                text not null,
  status              text not null check (status in ('queued','running','done','failed','cancelled')),
  result_text         text,
  input_tokens        integer not null default 0,
  output_tokens       integer not null default 0,
  error_code          text,
  created_at          text not null,
  updated_at          text not null
);
create index team_delegation_by_team on team_delegation (team_id, created_at);

create table team_hire (
  id               text primary key,
  team_id          text not null references team(id) on delete cascade,
  proposed_by      text not null,
  name             text not null,
  role             text not null,
  instructions     text not null,
  model            text not null,
  tools_json       text not null,
  evidence_json    text not null,
  status           text not null check (status in ('pending','accepted','denied','auto_accepted','undone')),
  created_agent_id text,
  created_at       text not null,
  decided_at       text,
  decided_by       text
);

create table team_policy_denial (
  team_id     text not null references team(id) on delete cascade,
  role_key    text not null,
  name        text not null,
  denied_at   text not null,
  primary key (team_id, role_key)
);
```

Für SQLite dieselben Tabellen mit SQLite-Typen (`integer` für Booleans, `datetime('now')` zulässig).

### 7.2 Migrationsentscheidung (korrigiert)

**Fakt:** `DatabaseMigration.java:58-62` wählt im JVM-Modus selbst `classpath:db/migration` bzw. `classpath:db/migration-sqlite`. `quarkus.flyway.locations` (`application.properties:26`) wird dort **nicht** gelesen. Im Native-Modus ruft `DatabaseMigration` den Quarkus-`Flyway`-Bean auf, dessen Locations aus der Property kommen.

**Deshalb gibt es zwei tragfähige Wege:**

**Option A – reservierter Versionsbereich (empfohlen für Native-Sicherheit):**

- Team-Migrationen heißen `V100__team.sql` (Postgres) und `V100__team.sql` (SQLite) und liegen im **`qoc-team`-JAR** unter demselben Resource-Pfad `db/migration` bzw. `db/migration-sqlite`. `DatabaseMigration` scannt diesen Pfad; die Dateien müssen nicht im `engine`-JAR liegen.
- Kein neuer Flyway-Aufruf; Flyway sieht sie in JVM und Native, sobald das `qoc-team`-JAR auf dem Classpath liegt.
- Ist die Implementierung im Build, werden die Tabellen auch bei `qoc.team.enabled=false` angelegt (leer und inert).
- Ist die Implementierung nicht im Build, fehlen die SQL-Dateien und damit die Tabellen.
- Vorteil: keine zweite Flyway-Instanz, keine Native-Scan-Probleme.
- Nachteil: „Flag aus“ ist nicht schema-identisch zu „Impl nicht da“.

**Betriebsrisiko History-Entfernung:** Wurde `V100` bereits angewendet und das `qoc-team`-JAR wird später aus dem Build entfernt, fehlt die Migration in der Flyway-History. Je nach Konfiguration scheitert dann die Validierung beim nächsten Start. Der Wechsel „Impl da → Impl weg“ muss deshalb getestet und dokumentiert werden; Alternativen sind eine dauerhaft mitgelieferte SQL-Datei, `ignoreMissingMigrations` oder Option B.

**Option B – eigenes Team-Flyway mit eigener History (strikt optional, `qoc-team-quarkus`):**

```java
// Nur in qoc-team-quarkus; nicht in qoc-team-api oder qoc-team.
@ApplicationScoped
public class TeamMigration {
    @Inject Instance<DataSource> dataSource;
    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false") boolean enabled;
    @ConfigProperty(name = "engine.db.kind", defaultValue = "postgresql") String dbKind;

    void onStart(@Observes @Priority(75) StartupEvent event) {
        if (!enabled || dataSource.isUnsatisfied()) return;
        String location = "sqlite".equalsIgnoreCase(dbKind)
                ? "classpath:db/migration-team-sqlite"
                : "classpath:db/migration-team";
        Flyway.configure()
                .dataSource(dataSource.get())
                .locations(location)
                .table("flyway_schema_history_team")
                .load()
                .migrate();
    }
}
```

- Vorteil: keine Team-Tabellen bei Flag aus; keine Kollision mit der Engine-History.
- Nachteil: In Native muss Flyway die Ressourcen sehen. Das erfordert `quarkus.flyway.locations` inklusive Team-Verzeichnis (damit Quarkus sie beim Build registriert) **und** eine getestete eigene History. Solange das nicht in Native verifiziert ist, bleibt Option A der sichere Default.
- `TeamMigration` gehört in `qoc-team-quarkus`, nicht in `qoc-team-api` oder `qoc-team`; sonst zieht das Kernmodul Quarkus/Flyway ein.

**Beschluss für v3:** Option A als Default, Option B als dokumentierte Alternative, bis ein Native-Test Option B beweist. `quarkus.flyway.locations` allein ist **keine** Lösung. Die Team-Migrationen liegen im `qoc-team`-JAR unter `db/migration[-sqlite]`; `db/migration-team*` ist ausschließlich der Pfad für Option B.

---

## 8. Pack-Validierung

### 8.1 Manifest

```json
{
  "schema_version": 1,
  "id": "coding-team",
  "version": "1.0.0",
  "label": "Coding Team",
  "description": "Plans, builds and tests changes.",
  "instructions": "How this team works together.",
  "agents": [
    {
      "slot": "lead",
      "lead": true,
      "name": "TechLead",
      "role": "Tech Lead",
      "persona": "You plan and split the work...",
      "soul": "Calm, methodical...",
      "model": "auto"
    }
  ],
  "skills": [
    { "owner": "lead", "name": "release-checklist", "description": "...", "body": "..." }
  ],
  "routines": [
    { "owner": "lead", "name": "Morning check", "cron": "0 9 * * 1-5", "prompt": "Check open work." }
  ],
  "asks": [
    { "id": "repo", "label": "Which repo?", "example": "owner/name" }
  ],
  "workspace_hint": "a folder the person will pick",
  "first_prompts": ["Look around the repo"]
}
```

**Kein `tools`, `mcpServers`, `permissions`, `approvals`, `policy`, `hiring`, `routing`, `provider`, `auth`.** `workspace_hint` ist nur Text für die Anzeige.

### 8.2 Validator

```java
package de.augmentia.qoc.team.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class TeamPackValidator {

    public static final int MAX_AGENTS = 6;
    public static final int MAX_FILES = 64;
    public static final int MAX_FILE_BYTES = 256 * 1024;
    public static final int MAX_ROUTINES = 10;
    public static final int MAX_ASKS = 10;

    /** Schlüssel, die Autorität verleihen oder umlenken: nie aus einem Pack. */
    private static final Set<String> FORBIDDEN = Set.of(
            "permissions", "permission", "approval", "approvals", "approvalmode",
            "tools", "toolallow", "tooldeny", "allowedtools", "disallowedtools",
            "mcpservers", "mcp", "mcpserver",
            "provider", "providerurl", "baseurl", "apikey", "auth", "security",
            "credentials", "env", "headers", "sandbox", "executionmode", "devmode",
            "policy", "hiring", "routing", "roles", "rolesallowed");

    public ValidationResult validate(PackFiles pack) {
        ValidationResult out = new ValidationResult();
        if (pack.files().size() > MAX_FILES) out.error("more than " + MAX_FILES + " files");
        for (Map.Entry<String, byte[]> file : pack.files().entrySet()) {
            String path = file.getKey();
            if (path.split("/").length > 0 && path.startsWith(".")) out.error("hidden file: " + path);
            if (file.getValue().length > MAX_FILE_BYTES) out.error(path + " is over 256 KB");
            String text = new String(file.getValue(), java.nio.charset.StandardCharsets.UTF_8);
            if (SecretScan.hasSecret(text)) out.error(path + " has what looks like a key, token or password");
        }
        Manifest manifest = pack.manifest(); // parst strikt mit unbekannten Feldern als Fehler
        walkKeys(manifest.raw(), "", out);
        if (manifest.agents().isEmpty() || manifest.agents().size() > MAX_AGENTS) {
            out.error("a pack has 1 to " + MAX_AGENTS + " agents");
        }
        long leads = manifest.agents().stream().filter(AgentDef::lead).count();
        if (leads != 1) out.error("exactly one agent must be the lead");
        if (manifest.routines().size() > MAX_ROUTINES) out.error("more than " + MAX_ROUTINES + " routines");
        if (manifest.asks().size() > MAX_ASKS) out.error("more than " + MAX_ASKS + " asks");
        // Routinen sind immer aus; enabled wird gar nicht gelesen.
        // Namen eindeutig, Slots existieren, Skill-Limits, keine Symlinks (im CLI-Loader).
        return out;
    }

    private void walkKeys(Object node, String path, ValidationResult out) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                String normalized = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "").replace(" ", "");
                if (FORBIDDEN.contains(normalized)) {
                    out.error("forbidden authority key at " + path + ": " + key);
                }
                walkKeys(e.getValue(), path + "/" + key, out);
            }
        } else if (node instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) walkKeys(list.get(i), path + "[" + i + "]", out);
        }
    }

    public interface Manifest {
        Object raw();
        List<AgentDef> agents();
        List<RoutineDef> routines();
        List<AskDef> asks();
    }

    public record AgentDef(String slot, boolean lead, String name, String role,
                           String persona, String soul, String model) {}
    public record RoutineDef(String owner, String name, String cron, String prompt) {}
    public record AskDef(String id, String label, String example) {}
    public record PackFiles(Map<String, byte[]> files, Manifest manifest) {}

    public static final class ValidationResult {
        private final List<String> errors = new ArrayList<>();

        public void error(String message) { errors.add(message); }
        public List<String> errors() { return List.copyOf(errors); }
        public boolean ok() { return errors.isEmpty(); }
    }
}
```

```java
package de.augmentia.qoc.team.app;

import java.util.regex.Pattern;

/** Kleiner Secret-Scan; keine Abhängigkeit von Engine-internen Importern. */
public final class SecretScan {

    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?i)-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----"),
            Pattern.compile("(?i)\\b(sk|pk|rk)-[a-z0-9_-]{16,}"),
            Pattern.compile("(?i)\\b(ghp|gho|ghu|ghs|ghr)_[a-z0-9]{20,}"),
            Pattern.compile("(?i)\\bxox[baprs]-[a-z0-9-]{10,}"),
            Pattern.compile("(?i)api[_-]?key\\s*[=:]\\s*['\"]?[^\\s'\"]{12,}"),
            Pattern.compile("(?i)(password|passwd|secret|token)\\s*[=:]\\s*['\"]?[^\\s'\"]{8,}")
    };

    private SecretScan() {}

    public static boolean hasSecret(String text) {
        if (text == null) return false;
        for (Pattern p : PATTERNS) {
            if (p.matcher(text).find()) return true;
        }
        return false;
    }
}
```

**Regeln:**

- `model` nur `auto` oder ein vom Host erlaubter Engine-/Modellname.
- Der Pack-Validierer erzeugt **keine** `AgentSpec.allowedTools`. Diese kommen aus der Policy des Hosts und der Schnittmenge mit dem Aufrufer.
- `workspace_hint` wird nur angezeigt. Der tatsächliche Workspace wird von der Person gewählt und wie ein Team-Ordner auf Kollisionen geprüft.

---

## 9. Provisioning: atomar, idempotent, undo-bar

### 9.1 Transaktionsbindung

```java
public final class JdbcTeamStore implements TeamTx {

    private final DataSource dataSource;
    private final ThreadLocal<java.sql.Connection> bound = new ThreadLocal<>();

    public JdbcTeamStore(DataSource dataSource) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        this.dataSource = dataSource;
    }

    @Override
    public <T> T inTransaction(TransactionWork<T> work) {
        if (work == null) throw new IllegalArgumentException("work must not be null");
        if (bound.get() != null) return work.run(this); // bereits in einer Transaktion
        try (java.sql.Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            bound.set(c);
            try {
                T result = work.run(this);
                c.commit();
                return result;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                bound.remove();
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("database transaction failed", e);
        }
    }

    private java.sql.Connection connection() {
        java.sql.Connection c = bound.get();
        if (c == null) throw new IllegalStateException("not inside a transaction");
        return c;
    }
}
```

`TeamTx` ist dieselbe Instanz; die Methoden nutzen `connection()`. Das ist der konkrete Weg, wie die v1-Skizze funktioniert.

### 9.2 Apply mit Idempotenz und Kompensation

```java
public final class TeamProvisioner {

    private final TeamStore store;
    private final AgentDirectory agents;
    private final Clock clock;

    public TeamResult apply(TeamSpec spec, IdempotencyKey key, Principal principal) {
        if (!agents.mayCreateTeam(spec.projectId(), principal)) {
            throw new TeamError.Forbidden("only a team owner may create a team here");
        }
        TeamPreview preview = preview(spec, principal);
        if (!preview.ok()) throw new TeamError.Invalid(String.join("; ", preview.errors()));
        if (preview.requiresApproval()) {
            // S2 bindet hier die bestehende Approval-Infrastruktur an; bis dahin fail-closed.
            throw new TeamError.PolicyDenied("approval required: " + preview.approvalReason());
        }

        List<AgentId> made = new ArrayList<>();
        try {
            TeamCreation creation = store.inTransaction(tx -> {
                if (key != null) {
                    Optional<TeamCreation> prior = tx.creationByKey(spec.projectId(), key);
                    if (prior.isPresent()) {
                        TeamCreation c = prior.get();
                        if (!c.requestSha256().equals(preview.sha256())) {
                            throw new TeamError.Conflict("idempotency key reused with another body");
                        }
                        return c;
                    }
                }
                TeamId teamId = new TeamId(java.util.UUID.randomUUID().toString());
                PlannedAgent lead = preview.agents().stream()
                        .filter(a -> "lead".equals(a.slot()))
                        .findFirst()
                        .orElseThrow(() -> new TeamError.Invalid("pack has no lead"));
                tx.save(new Team(teamId, spec.projectId(), spec.name(), spec.description(),
                        lead.name(), spec.policy(), spec.workspaceHint(),
                        clock.now(), Option.none()));
                for (PlannedAgent planned : preview.agents()) {
                    AgentId agentId = agents.create(new NewAgent(
                            planned.name(), planned.role(), "", "", planned.model(),
                            planned.tools(), spec.persistAgents()), principal);
                    made.add(agentId);
                    tx.saveMember(teamId, agentId, planned.role(), planned.slot().equals("lead"));
                }
                // Skills und Routinen ebenfalls in dieser Transaktion anlegen.
                TeamResult result = new TeamResult(teamId, List.copyOf(made),
                        List.of(), List.of(), new CreationId(java.util.UUID.randomUUID().toString()));
                tx.saveCreation(new TeamCreation(result.creationId(), teamId, preview.sha256(),
                        result, "pending", clock.now(),
                        clock.now().plus(24, java.time.temporal.ChronoUnit.HOURS)));
                return tx.creation(result.creationId()).orElseThrow();
            });
            store.inTransaction(tx -> {
                tx.markCreation(creation.id(), "applied");
                return null;
            });
            return creation.result();
        } catch (RuntimeException e) {
            // Agenten liegen außerhalb der DB-Transaktion: kompensieren.
            for (AgentId id : made) {
                try { agents.remove(id, principal); } catch (RuntimeException ignored) {}
            }
            throw e;
        }
    }
}
```

**Wichtig:** Agenten werden über einen externen Port angelegt. Deshalb ist die DB-Transaktion allein nicht atomar über alles. Die `team_creation`-Zeile ist zuerst `pending`; nach Erfolg wird sie `applied`. Ein Startup-Reconciler (§11.8) entfernt `pending`-Reste oder vervollständigt sie. Skills/Routinen werden entweder in derselben DB-Transaktion angelegt oder in die Kompensation aufgenommen; der Reconciler prüft sie mit.

**Approval (E-T04):** `TeamPreview.requiresApproval` ist die Bedingung. Der Approval-Parameter und die Anbindung an die bestehende Approval-Infrastruktur werden in S2 ergänzt; bis dahin gilt fail-closed: `apply` mit `requiresApproval=true` wird ohne gültige Approval abgelehnt.

### 9.3 Undo

```java
public UndoResult undo(CreationId id, Principal principal) {
    return store.inTransaction(tx -> {
        TeamCreation c = tx.creation(id).orElseThrow(() -> new TeamError.NotFound("creation"));
        if (!"applied".equals(c.status())) throw new TeamError.Conflict("this creation cannot be undone (" + c.status() + ")");
        if (clock.now().isAfter(c.undoUntil())) throw new TeamError.Conflict("the undo window has passed");

        List<String> removed = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (AgentId agent : c.result().createdAgentIds()) {
            if (agents.hasNewWork(agent, c.createdAt())) {
                kept.add(agent.value());
            } else if (agents.remove(agent, principal)) {
                removed.add(agent.value());
            } else {
                kept.add(agent.value());
            }
        }
        // Wie kwants archived-team-<name>: Chat und Nachrichten bleiben lesbar.
        tx.archiveSessions(c.teamId(), clock.now());
        tx.archive(c.teamId(), clock.now());
        tx.markCreation(id, "undone");
        return new UndoResult(true, removed, kept);
    });
}
```

**Ergebnis:** Undo löscht keine Konversation. Es entfernt nur unbeschäftigte Agenten, archiviert Team und Sessions und lässt Historie prüfbar. `AgentDirectory.remove` muss den Aufrufer prüfen; ein Team-Owner ohne Admin-Rolle darf nur die von ihm erzeugten, nicht global persistierten Agenten entfernen. Für den Reconciler gibt es einen expliziten System-Prinzipal.

### 9.4 Team-Session anlegen

```java
public TeamSession openSession(TeamId teamId, Principal principal) {
    Team team = store.find(teamId).orElseThrow(() -> new TeamError.NotFound("team"));
    if (!agents.mayUse(team.leadAgentId(), principal, team.projectId())) {
        throw new TeamError.Forbidden("not a team member");
    }
    SessionId session = sessions.createSession(
            team.leadAgentId(), new SessionOptions("team-chat", "", 0), principal);
    store.inTransaction(tx -> {
        tx.saveSession(new TeamSessionRow(session, teamId, clock.now(), Option.none()));
        return null;
    });
    return new TeamSession(teamId, session);
}
```

`attachSession(teamId, sessionId, principal)` prüft die Ownership der bestehenden Session und schreibt dieselbe `team_session`-Zeile. `QocTeamChatPort.handles(session)` findet damit die Session; ohne diesen Schreibpfad ist der Team-Chat nicht erreichbar.

---

## 10. Workflow-Integration

### 10.1 Node-Descriptors

```java
package de.augmentia.qoc.team.workflow;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import de.augmentia.qoc.workflowrunner.registry.NodeDescriptor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TeamNodeDescriptors {

    public static final String TEAM_APPLY = "team_apply";
    public static final String TEAM_DISCUSS = "team_discuss";
    public static final String TEAM_DELEGATE = "team_delegate";
    public static final String TEAM_HIRE = "team_hire";

    public static Set<String> ids() { return Set.of(TEAM_APPLY, TEAM_DISCUSS, TEAM_DELEGATE, TEAM_HIRE); }

    public static NodeRegistry registry() {
        NodeRegistry registry = NodeRegistry.empty();
        registry.register(apply(), false);
        registry.register(discuss(), false);
        registry.register(delegate(), false);
        registry.register(hire(), false);
        return registry;
    }

    private static NodeDescriptor apply() {
        return new NodeDescriptor(
                TEAM_APPLY, "team", "Apply team bundle",
                "Creates a validated team bundle and returns its team id.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "AWAITING_APPROVAL", "POLICY_REJECTED"),
                "team_apply", Map.of(), List.of("team_create"), 1, true, false);
    }

    private static NodeDescriptor discuss() {
        return new NodeDescriptor(
                TEAM_DISCUSS, "team", "Team discussion",
                "Runs a bounded team discussion and returns the lead's summary.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "BUDGET_EXCEEDED", "AWAITING_INPUT"),
                "team_discuss", Map.of(), List.of(), 1, true, false);
    }

    private static NodeDescriptor delegate() {
        return new NodeDescriptor(
                TEAM_DELEGATE, "team", "Team delegation",
                "The lead hands tasks to specialists and answers once with every result.",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "BUDGET_EXCEEDED", "RETRYABLE_FAILURE"),
                "team_delegate", Map.of(), List.of(), 1, true, false);
    }

    private static NodeDescriptor hire() {
        return new NodeDescriptor(
                TEAM_HIRE, "team", "Propose a hire",
                "Proposes a new agent; the person decides (or the policy does).",
                JsonNodeFactory.instance.objectNode(), JsonNodeFactory.instance.objectNode(),
                null, List.of("SUCCESS", "AWAITING_APPROVAL", "POLICY_REJECTED"),
                "team_hire", Map.of(), List.of(), 1, true, false);
    }
}
```

### 10.2 NodeCallContext (neu)

```java
package de.augmentia.qoc.workflowrunner.runner;

import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.SessionId;

/**
 * Actor und Korrelation eines Node-Aufrufs. Keine Workflow-Definition und
 * kein Team-Wissen.
 */
public record NodeCallContext(
        Principal principal,
        SessionId sessionId,
        String runId,
        String nodeId,
        String idempotencyKey
) {
    public NodeCallContext {
        if (principal == null) principal = Principal.anonymous();
        if (runId == null) runId = "";
        if (nodeId == null) nodeId = "";
        if (idempotencyKey == null) idempotencyKey = "";
    }

    /**
     * Baut den Kontext aus den Werten, die der Dispatcher hat. `cacheKey` ist
     * im Produkt die Session-ID; `runId` kommt vom WorkflowExecutor. Ohne
     * Run-ID wird der journalierte Startzeitpunkt zur Unterscheidung benutzt,
     * damit zwei Runs derselben Session nicht denselben Key teilen.
     */
    public static NodeCallContext of(Principal principal, String cacheKey, String runId,
                                     String nodeId, WorkflowContext ctx) {
        SessionId session = parse(cacheKey);
        String run = (runId == null || runId.isBlank())
                ? "ctx:" + cacheKey + ":" + ctx.getState("startedAtMillis")
                : "run:" + runId;
        return new NodeCallContext(principal, session, runId,
                nodeId, run + ":" + nodeId);
    }

    private static SessionId parse(String raw) {
        try { return raw == null ? null : SessionId.parse(raw); }
        catch (IllegalArgumentException e) { return null; }
    }
}
```

### 10.3 NodeHandler-Erweiterung

```java
public interface NodeHandler {
    NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                      WorkflowContext ctx, String input);

    default NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                              WorkflowContext ctx, String input, NodeCallContext call) {
        return handle(node, def, ctx, input);
    }
}
```

Bestehende Handler bleiben unverändert. Team-Handler überschreiben die neue Überladung.

### 10.4 Dispatcher-Verdrahtung

```java
// DefaultNodeDispatcher: neue Felder
private final String runId;
private final List<NodeContributor> hostContributors;

// additiver Konstruktor (bestehende delegieren mit ""/List.of())
public DefaultNodeDispatcher(QocEngine engine, WorkflowDefinitionStore store,
                             McpServerManager mcpManager, AgentStorePort agentStore,
                             Principal principal, String cacheKey, String defaultContextTask,
                             NodeTypeCatalog catalog, String runId,
                             List<NodeContributor> hostContributors) {
    // bestehende Initialisierung ...
    this.runId = runId == null ? "" : runId;
    this.hostContributors = hostContributors == null ? List.of() : List.copyOf(hostContributors);
    // ...
    loadContributors();
}

private void loadContributors() {
    for (NodeContributor c : hostContributors) registerContributor(c);
    // bestehender ServiceLoader-Pfad folgt
}

@Override
public NodeResult dispatch(WorkflowDefinition.Node node, WorkflowDefinition def,
                           WorkflowContext ctx, String input) {
    NodeCallContext call = NodeCallContext.of(principal, cacheKey, runId, node.id(), ctx);
    NodeResult result = dispatchImpl(node, def, ctx, input, call);
    validateOutputContract(node, result);
    return result;
}

private NodeResult dispatchImpl(WorkflowDefinition.Node node, WorkflowDefinition def,
                                WorkflowContext ctx, String input, NodeCallContext call) {
    // wie bisher auflösen ...
    NodeResult result = handler.handle(node, def, ctx, input, call);
    // ...
    return result;
}
```

```java
// WorkflowExecutor: Contributors als Feld, runId bleibt ein run(...)-Parameter
private final List<NodeContributor> nodeContributors;

DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
        engine, store, mcpManager, agentStore, principal,
        session.value(), defaultContextTask, catalog, runId, nodeContributors)
        .withMaxNodeRepetitions(maxNodeRepetitions);
```

`WorkflowStepProviderImpl` ruft weiter `dispatcher.dispatch(node, def, ctx, input)` auf; die Signatur bleibt gleich.

**Nested Executor:** `DefaultNodeDispatcher` erzeugt für Subworkflows einen eigenen `WorkflowExecutor`. Er muss `hostContributors` mitgeben, sonst funktionieren Team-Nodes nur im äußersten Workflow:

```java
WorkflowExecutor executor = new WorkflowExecutor(engine, store, mcpManager, agentStore,
        maxNodeRepetitions, defaultContextTask, null, null, catalog, hostContributors);
```

**Host-Verdrahtung:** `WorkflowResource` und `WorkflowRecovery` injizieren `Instance<NodeContributor>` und übergeben `List.copyOf(contributors)` an den Executor. Damit bleibt `quarkus` frei von Team-Imports; die Extension liefert den Contributor als CDI-Bean.

### 10.5 NodeResult-Mapping (korrigiert)

```java
// NICHT so:
// return NodeResult.failed("POLICY_REJECTED", message);
// -> ErrorCode.fromString findet "ERR_POLICY_REJECTED" nicht
// -> GlobalStatus.RETRYABLE_FAILURE

// Sondern:
static NodeResult policy(String code, String message) {
    return new NodeResult(message, Map.of("code", code), null,
            NodeResult.Status.FAILED, null, null,
            de.augmentia.oc.engine.core.model.TokenCount.zero(),
            GlobalStatus.POLICY_REJECTED, ErrorCode.ERR_POLICY_VIOLATION, code);
}

static NodeResult retry(String code, String message) {
    return new NodeResult(message, Map.of("code", code), null,
            NodeResult.Status.FAILED, null, null,
            de.augmentia.oc.engine.core.model.TokenCount.zero(),
            GlobalStatus.RETRYABLE_FAILURE, ErrorCode.fromString(code), code);
}

static NodeResult ok(String text, Map<String, Object> out) {
    return new NodeResult(text, out, null,
            NodeResult.Status.COMPLETED, null, null,
            de.augmentia.oc.engine.core.model.TokenCount.zero(),
            GlobalStatus.SUCCESS, null, "");
}
```

### 10.6 Handler

```java
public final class TeamApplyHandler implements NodeHandler {

    private final TeamFacade team;

    public TeamApplyHandler(TeamFacade team) { this.team = team; }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        return retry("TEAM_NODE_CONTEXT_MISSING", "this node needs the workflow call context");
    }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input, NodeCallContext call) {
        try {
            TeamSpec spec = TeamNodeInputs.teamSpec(node.data().args(), input, call.principal());
            TeamResult result = team.apply(spec, new IdempotencyKey(call.idempotencyKey()), call.principal());
            Map<String, Object> out = Map.of(
                    "team_id", result.teamId().value(),
                    "agent_ids", result.createdAgentIds(),
                    "creation_id", result.creationId().value());
            ctx.setNodeOutput(node.id(), out);
            return ok("team created", out);
        } catch (TeamError.PolicyDenied e) {
            return policy("TEAM_POLICY_DENIED", e.getMessage());
        } catch (TeamError.Invalid | TeamError.NotFound | TeamError.Disabled e) {
            return policy("TEAM_REJECTED", e.getMessage());
        } catch (TeamError.Conflict e) {
            return retry("TEAM_CONFLICT", e.getMessage());
        } catch (TeamError.Forbidden e) {
            return policy("TEAM_FORBIDDEN", e.getMessage());
        } catch (RuntimeException e) {
            return retry("TEAM_FAILED", "team apply failed: " + e.getMessage());
        }
    }
}
```

### 10.7 Contributor und generische Node-Registry

```java
public final class TeamNodeContributor implements NodeContributor {

    private final TeamFacade team;

    public TeamNodeContributor(TeamFacade team) { this.team = team; }

    @Override public String contributorId() { return "team"; }
    @Override public String contributorDisplayName() { return "Team Nodes"; }
    @Override public Set<String> contributedNodeIds() { return TeamNodeDescriptors.ids(); }
    @Override public boolean enabled() { return team != null; }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_APPLY, new TeamApplyHandler(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_DISCUSS, new TeamDiscussHandler(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_DELEGATE, new TeamDelegateHandler(team));
        dispatcher.registerHandler(TeamNodeDescriptors.TEAM_HIRE, new TeamHireHandler(team));
    }
}
```

**Kein ServiceLoader-Eintrag für `TeamNodeContributor`.** Die Klasse hat keinen No-Arg-Konstruktor. Die Extension erzeugt sie über `TeamNodeFactory.contributor(team)` und stellt sie als CDI-Bean bereit. Für den Standalone-Runner gilt: keine Team-Nodes.

### 10.8 Katalog-Merge und Startup-Reihenfolge

Der Katalog bleibt im App-Modul (`NodeTypeCatalogService`), wird aber über eine **generische** Schnittstelle gespeist. `workflow-runner` bekommt:

```java
package de.augmentia.qoc.workflowrunner.registry;

public interface NodeRegistryContributor {
    NodeRegistry registry();
}
```

`NodeTypeCatalogService` mergt beim ersten `current()` und bei jedem `reload()`:

```java
@Inject Instance<NodeRegistryContributor> registryContributors;
@Inject Instance<NodeContributor> handlerContributors;

public synchronized NodeTypeCatalog current() {
    if (current == null) current = merge(loadSafe());
    return current;
}

private NodeTypeCatalog merge(NodeTypeCatalog base) {
    NodeRegistry merged = base.registry();
    for (NodeRegistryContributor c : registryContributors) {
        merged = merged.mergedWith(c.registry(), true);
    }
    return new NodeTypeCatalog(merged);
}

public synchronized void merge(NodeRegistry extra) {
    if (extra == null || extra.size() == 0) return;
    current = new NodeTypeCatalog(current().registry().mergedWith(extra, true));
    invalidateHandlers();
}

public void invalidateHandlers() { knownHandlers = null; }

private Set<String> knownHandlers() {
    if (knownHandlers == null) {
        knownHandlers = DefaultNodeDispatcher.knownHandlerTypes(handlerContributors);
    }
    return knownHandlers;
}
```

`DefaultNodeDispatcher.knownHandlerTypes()` bekommt eine Überladung, die die Host-Contributors berücksichtigt:

```java
public static Set<String> knownHandlerTypes() {
    return knownHandlerTypes(List.of());
}

public static Set<String> knownHandlerTypes(Iterable<NodeContributor> extra) {
    // Built-ins + extra + ServiceLoader; keine Team-Imports
}
```

`GraphCompiler` bleibt statisch. Es gibt **kein** `GraphCompiler.useNodeCatalog(...)`; die Validierungsstellen (`WorkflowResource`, `WorkflowRecovery`, `NodeTypeCatalogService`) übergeben bereits den Katalog-Snapshot.

**Startup-Reihenfolge:**

1. `DatabaseMigration` mit `@Priority(50)` – legt V100 an, bevor Team-Code liest.
2. `NodeTypeCatalogService.current()` mergt die Contributor beim ersten Zugriff; kein separater Team-Installer nötig.
3. `TeamReconciler` mit `@Priority(200)` – verarbeitet `pending`-Creations.
4. `WorkflowRecovery` mit Default-Priorität – sieht den gemergten Katalog und den aufgeräumten Zustand.

`WorkflowRecovery` darf nicht vor `DatabaseMigration` laufen. Die bisherige Annahme „DatabaseMigration läuft zuerst“ war falsch, weil der Observer keine Priorität hatte.

## 11. Quarkus-Integration (Variante 2)

### 11.1 Maven-Module und Profile

```xml
<!-- pom.xml -->
<modules>
  ...
  <module>workflow-runner</module>
  <module>qoc-team-api</module>
  <module>qoc-team</module>
  <module>qoc-team-quarkus</module>
  <module>quarkus</module>
  ...
</modules>
```

`quarkus/pom.xml`:

```xml
<!-- immer: kleine API, keine Implementierung -->
<dependency>
  <groupId>de.augmentia.qoc</groupId>
  <artifactId>qoc-team-api</artifactId>
  <version>${project.version}</version>
</dependency>

<profile>
  <id>team</id>
  <dependencies>
    <dependency>
      <groupId>de.augmentia.qoc</groupId>
      <artifactId>qoc-team-quarkus</artifactId>
      <version>${project.version}</version>
    </dependency>
  </dependencies>
</profile>
```

- `qoc-team-api` ist immer im App-Build, enthält aber nur API/Ports/SPI und keine Team-Logik.
- `qoc-team-quarkus` zieht `qoc-team` transitiv; `qoc-team` wird **nicht** direkt von `quarkus` referenziert.
- Hinweis: `addons-full` ist `activeByDefault`; `-Pteam` allein deaktiviert es. Der Team-Build ist deshalb `-Pteam,addons-full` (oder das `team`-Profil aktiviert `addons-full` selbst).
- `engine-all` bleibt unverändert.
- `native-core` enthält `qoc-team-api`, aber keine Impl/Extension; `native-team` entsteht mit S8.
- `qoc-team-quarkus` ist eine Quarkus-Extension mit `META-INF/beans.xml` (oder Jandex), damit CDI, `@Path` und `@Observes` indexiert werden.

### 11.2 Verantwortlichkeiten

| Ort | Inhalt | Darf nicht |
|---|---|---|
| `qoc-team-api` | Fassade, DTOs, Ports, `TeamChatPort` | Quarkus, JAX-RS, Jackson, `java.sql`, Team-Impl |
| `qoc-team` | Domäne, Use Cases, JDBC/In-Memory, Workflow-Nodes, Fabriken | Quarkus, Jakarta, JAX-RS; `java.sql` nur im Adapter |
| `qoc-team-quarkus` | CDI-Produzenten, Chat-Port, Migration, Reconciler, Node-Contributors | `quarkus`-App-Modul (`de.augmentia.oc.engine.http..`) |
| `quarkus` | API-only HTTP-Resource, Tool-Contributor, Port-Implementierungen, generische SPIs | `qoc-team`, `qoc-team-quarkus` in `src/main/java` |

Die App bleibt damit im Default-Build ohne Team-Implementierung. `qoc-team-api` ist die einzige Team-Abhängigkeit der App; sie ist verhaltensfrei.

### 11.3 App-seitige Port-Implementierungen

Die Ports brauchen `Engine`, `AgentCatalogue` und den Agent-Store. Deshalb bleiben ihre Implementierungen im App-Modul; sie importieren nur `qoc-team-api`. Sie sind `@ApplicationScoped`-Beans, damit die Extension sie per CDI injizieren kann – dasselbe Muster wie `QuarkusAddonRegistry` (`Instance<QuarkusToolContributor>`).

```java
// quarkus: de.augmentia.oc.engine.http.team.EngineAgentDirectory
public final class EngineAgentDirectory implements AgentDirectory {

    private final AgentStorePort store;
    private final AgentCatalogue catalogue;
    private final Engine engine;
    private final AgentCapabilityPolicy capabilities;

    @Override
    public AgentId create(NewAgent spec, Principal principal) {
        List<String> tools = capabilities.clampTools(spec.allowedTools(), principal);
        List<de.augmentia.oc.engine.core.eval.Rule> permissions = capabilities.clampPermissions(principal);
        List<String> roles = capabilities.rolesFor(principal);
        EngineConfig.AgentConfig cfg = new EngineConfig.AgentConfig(
                spec.name(), spec.persona(), false, "subagent", spec.model(), 0,
                tools, List.of(), permissions, List.of(), roles);
        if (spec.persistent()) {
            Agent stored = store.save(idFor(spec.name()), toWorkflowAgent(cfg));
            catalogue.define(spec.name(), cfg, null);
            return AgentId.parse(stored.id());
        }
        catalogue.define(spec.name(), cfg, null);
        return catalogue.resolve(spec.name());
    }

    @Override
    public boolean remove(AgentId id, Principal principal) {
        String name = catalogue.nameOf(id);
        if (name == null) return false;
        if (!capabilities.mayRemove(id, principal)) return false;
        if (store.get(id.value()) != null) store.delete(id.value());
        catalogue.remove(name);
        return true;
    }

    @Override
    public boolean hasNewWork(AgentId id, Instant since) {
        return engine.hasTurnsSince(id, since);
    }

    @Override
    public boolean mayCreateTeam(ProjectId project, Principal principal) {
        return capabilities.mayCreateTeam(project, principal);
    }
}
```

- `AgentCapabilityPolicy` ist die gemeinsame Utility aus E-T09 (WP-03/WP-04). Sie schneidet Tools, Permissions und Rollen gegen den Aufrufer; `AgentCatalogue.define` allein reicht nicht.
- `AgentStorePort` ist der persistente SSOT. `spec.persistent()==false` legt den Agenten bewusst nur session-lokal an; dann überlebt er keinen Neustart und `TeamReconciler` darf ihn nicht als „vorhanden“ erwarten.
- `Engine.hasTurnsSince(AgentId, Instant)` und die Capability-Methoden sind neue Host-Methoden; sie bleiben im App-Modul, nicht in `engine`.

```java
// quarkus: EngineSessionGateway
public final class EngineSessionGateway implements SessionGateway {

    private final Engine engine;
    private final AgentCatalogue catalogue;

    @Override
    public SessionId createSession(AgentId agent, SessionOptions options, Principal principal) {
        return engine.createSession(catalogue.nameOf(agent), principal.id(),
                "workspace", false, principal.roles());
    }

    @Override
    public SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal) {
        SessionId session = createSession(agent, options, principal);
        Engine.PromptResult result = engine.runPrompt(
                session, prompt, null, Option.none(), principal); // Principal explizit!
        return new SessionResult(result.text(), session, result.inputTokens(), result.outputTokens());
    }

    @Override
    public SessionResult runChild(SessionId parent, AgentId child, String prompt,
                                  SessionOptions options, Principal principal) {
        var result = engine.runSubagent(parent, catalogue.nameOf(child), prompt, 0, principal);
        return new SessionResult(result.text(), result.childSession(),
                result.usage().input(), result.usage().output());
    }
}
```

- `Engine.createSession` akzeptiert Name oder ID; `runSubagent` nur den Namen. Deshalb immer `catalogue.nameOf(...)`.
- `run` nutzt `runPrompt(..., principal)`, nicht `prompt(...)`: `prompt` liest den request-scoped `PrincipalContext` und ist in Workflow-/Recovery-Threads nicht verfügbar.

`EngineMessageDirectory` implementiert `isPersonMessage` über den Engine-Message-Store; es prüft Projekt und Autor. Die genaue Engine-Methode ist in S1 zu ergänzen.

### 11.4 Team-Chat ohne stillen Fallback

`TeamChatPort` liegt in `qoc-team-api`; die App injiziert `Instance<TeamChatPort>`. Die Extension implementiert ihn:

```java
@ApplicationScoped
public class QocTeamChatPort implements TeamChatPort {

    private final TeamStore store;
    private final TeamFacade team;

    @Inject
    public QocTeamChatPort(TeamStore store, TeamFacade team) {
        this.store = store;
        this.team = team;
    }

    @Override
    public boolean handles(SessionId session) {
        // Auch bei Flag aus true: eine Team-Session soll 409 liefern, kein Normal-Chat werden.
        return store.session(session)
                .filter(row -> row.archivedAt().isEmpty())
                .isPresent();
    }

    @Override
    public TeamChatResult prompt(SessionId session, String text, Principal principal) {
        TeamSession teamSession = team.sessionOf(session)
                .orElseThrow(() -> new TeamError.NotFound("team session"));
        CollaborationHint hint = team.route(teamSession.teamId(), text, principal);
        TeamAnswer answer = switch (hint.kind()) {
            case DIRECT -> team.answerDirect(teamSession.teamId(), text, principal);
            case DISCUSS -> team.discuss(teamSession.teamId(), text, principal);
            case DELEGATE -> team.delegate(teamSession.teamId(), text, principal);
        };
        return new TeamChatResult(answer.text(), "stop", answer.inputTokens(), answer.outputTokens());
    }
}
```

`SessionResource.prompt` — nach den bestehenden Guards, vor `PromptResponses.run`:

```java
@Inject Instance<TeamChatPort> teamChat;

// ... bestehende Guards und responseSchema-Auflösung ...

SessionId session = SessionId.parse(id);
if (teamChat.isResolvable() && teamChat.get().handles(session)) {
    try {
        TeamChatResult r = teamChat.get().prompt(session, request.text(), accessGuard.currentPrincipal());
        return Response.ok(new PromptResponse("COMPLETED", r.finish(),
                r.inputTokens(), r.outputTokens(), r.text(), null)).build();
    } catch (TeamError e) {
        return TeamErrors.http(e);
    }
}
return PromptResponses.run(engine, id, request.text(), responseSchema);
```

`SessionAccessGuard.currentPrincipal` liefert den **Engine**-Principal, nicht den Security-Principal:

```java
public de.augmentia.oc.engine.core.model.Principal currentPrincipal() {
    var p = principalContext == null ? null : principalContext.get();
    if (p == null) return de.augmentia.oc.engine.core.model.Principal.anonymous();
    return new de.augmentia.oc.engine.core.model.Principal(
            p.id(), p.name(), p.roles(), p.groups(), p.claims(), p.accessToken());
}
```

Wenn `qoc.team.enabled=false`, wirft die Fassade `TeamError.Disabled`; `TeamErrors.http` mappt auf `409 team_disabled`.

### 11.5 HTTP-Ressource in der App (API-only)

`TeamResource` bleibt im App-Modul, importiert aber nur `qoc-team-api`. Wenn keine Impl vorhanden ist, liefert die Route `404`; wenn die Impl da und das Flag aus ist, `409`.

```java
@Path("/api/teams")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TeamResource {

    @Inject Instance<TeamFacade> team;
    @Inject SessionAccessGuard accessGuard;

    private TeamFacade facade() {
        if (!team.isResolvable()) throw new TeamError.NotFound("team module");
        return team.get();
    }

    @GET
    public Response list(@QueryParam("project") String project) {
        try {
            return Response.ok(facade().list(ProjectId.parse(project), accessGuard.currentPrincipal())).build();
        } catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/sessions")
    public Response openSession(@PathParam("id") String id) {
        try {
            return Response.ok(facade().openSession(new TeamId(id), accessGuard.currentPrincipal())).build();
        } catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/sessions/{sessionId}/attach")
    public Response attachSession(@PathParam("id") String id, @PathParam("sessionId") String sessionId) {
        try {
            return Response.ok(facade().attachSession(new TeamId(id),
                    SessionId.parse(sessionId), accessGuard.currentPrincipal())).build();
        } catch (TeamError e) { return TeamErrors.http(e); }
    }

    // preview, apply, undo, route, discuss, delegate, hires: wie oben beschrieben,
    // aber immer über facade() und mit TeamErrors.http.
}
```

`TeamErrors` bleibt im App-Modul (JAX-RS + `TeamError` API). `TeamErrors.http` mappt `NotFound` 404, `Forbidden` 403, `Conflict` 409, `Invalid` 400, `PolicyDenied` 422, `Disabled` 409.

**HTTP-DTOs:** `TeamSpec` und die API-Records werden nicht direkt serialisiert. `TeamResource` verwendet `TeamSpecDto`/`HireProposalDto` mit nullable Feldern und mappt auf die API-Records. `Option` bleibt API-intern. `project`, `id`, `idempotencyKey` und der Body werden vor dem Mapping validiert; `ProjectId.parse(null)`/`new IdempotencyKey(null)` werden zu `TeamError.Invalid` (400), nicht zu 500.

### 11.6 Tools in der App (API-only)

`TeamToolContributor` bleibt im App-Modul und registriert nur, wenn die Fassade vorhanden und das Flag an ist:

```java
@ApplicationScoped
public class TeamToolContributor implements QuarkusToolContributor {

    @Inject Instance<TeamFacade> team;
    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false") boolean enabled;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        if (!enabled || !team.isResolvable()) return;
        registry.register(TeamTools.list(team.get(), context));
        registry.register(TeamTools.get(team.get(), context));
        registry.register(TeamTools.route(team.get(), context));
        registry.register(TeamTools.proposeHire(team.get(), context));
        // team_create bleibt bewusst draußen: Owner-/Policy-Entscheidung über HTTP.
    }
}
```

Jede Tool-Definition zieht den `Principal` aus dem invocation-scoped `ToolContext`, nicht aus Tool-Argumenten. `QuarkusToolContext` ist nur der Registrierungs-Kontext und enthält keinen Principal.

### 11.7 Extension: CDI-Produzenten

`qoc-team-quarkus` enthält die Implementierungs-Verdrahtung. Die App-Ports werden injiziert; die Extension importiert keine App-Klasse.

```java
@ApplicationScoped
public class TeamBeans {

    @Inject Instance<DataSource> dataSource;
    @Inject AgentDirectory agents;
    @Inject SessionGateway sessions;
    @Inject MessageDirectory messages;
    @Inject TeamEventSink events;

    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false")
    boolean enabled;

    @ConfigProperty(name = "engine.storage", defaultValue = "postgres")
    String storage;

    @Produces @ApplicationScoped
    public Clock clock() {
        return Instant::now;
    }

    @Produces @ApplicationScoped
    public TeamStore teamStore(Clock clock) {
        boolean memory = "memory".equalsIgnoreCase(storage) || "file".equalsIgnoreCase(storage);
        return (!memory && dataSource.isResolvable())
                ? TeamStoreFactory.jdbc(dataSource.get())
                : TeamStoreFactory.inMemory(clock);
    }

    @Produces @ApplicationScoped
    public TeamFacade teamFacade(TeamStore store, Clock clock) {
        return TeamFacadeFactory.create(store, agents, sessions, messages, events, clock,
                () -> enabled); // wirft TeamError.Disabled bei false
    }
}
```

`TeamChatPort` wird bewusst **nicht** produziert: `QocTeamChatPort` ist selbst ein CDI-Bean (Konstruktor-Injektion). Ein zusätzlicher Producer würde `Instance<TeamChatPort>` in der App ambig machen. Ebenso injiziert `TeamBeans` kein `Clock`-Feld, während es `Clock` produziert – Producer-Parameter statt Feld-Injektion vermeiden den Kreis.

`TeamFacadeFactory.create` bleibt öffentlich; `DefaultTeamFacade` bleibt paketprivat. `TeamStoreFactory` wählt JDBC oder In-Memory; `JdbcTeamStore`/`InMemoryTeamStore` bleiben paketprivat. `TeamEventSink` wird von der App als CDI-Bean bereitgestellt (`TeamEventSinkBean` auf dem vorhandenen `EventBus`/Audit); es gibt keinen No-op-Sink.

### 11.8 Node-Contributors und Startup

```java
@ApplicationScoped
public class TeamNodeContributors {

    @Inject TeamFacade team;
    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false") boolean enabled;

    @Produces @ApplicationScoped
    public NodeContributor teamNodeContributor() {
        return TeamNodeFactory.contributor(team, () -> enabled);
    }

    @Produces @ApplicationScoped
    public NodeRegistryContributor teamNodeRegistry() {
        return TeamNodeFactory.registryContributor(() -> enabled);
    }
}
```

- `TeamNodeFactory.contributor(...)` liefert einen `NodeContributor`, dessen `enabled()` das Flag prüft.
- `TeamNodeFactory.registryContributor(...)` liefert bei Flag aus eine leere Registry; dann bleibt `team_*` für `GraphCompiler` unbekannt.
- Die App injiziert `Instance<NodeContributor>` in `WorkflowResource`/`WorkflowRecovery` und `Instance<NodeRegistryContributor>` in `NodeTypeCatalogService`.
- `TeamReconciler` (Extension) prüft `qoc.team.enabled` und danach `pending`-Creations; `TeamMigration` (Extension) nur bei Option B und nur bei aktivem Flag.

Startup:

1. `DatabaseMigration` `@Priority(50)`.
2. `TeamMigration` (nur Option B) `@Priority(75)`.
3. `NodeTypeCatalogService.current()` / `reload()` mergt die Contributor.
4. `TeamReconciler` `@Priority(200)`.
5. `WorkflowRecovery` mit Default-Priorität.

### 11.9 Konfiguration

```properties
# quarkus/src/main/resources/application.properties
qoc.team.enabled=false
qoc.team.routing.default=auto
qoc.team.discuss.max-turns=5
qoc.team.delegation.max-per-request=64
qoc.team.hiring.mode=ask
qoc.team.hiring.auto-cap-per-day=3
```

Owner-Änderungen kommen über die Personen-HTTP-Routen, nicht aus dem Workspace. Die Extension liest dieselben Properties; `qoc.team.enabled=false` ist der Laufzeit-Default.

### 11.10 Native Image

- `qoc-team-api`: Reflection für alle API-Records/Enums (`TeamSpec`, `TeamPreview`, `TeamResult`, `TeamCreation`, `TeamPolicy`, `TeamMember`, `TeamView`, `TeamAnswer`, `CollaborationHint`, `HireProposal`, `HireDecision`, `UndoResult`, `TeamChatResult`).
- `qoc-team`: Reflection für JDBC-JSON-Typen (`Team`, `TeamDelegation`, `TeamHire`, `TeamCreation`), sofern Jackson sie serialisiert.
- `qoc-team-quarkus`: eigene `reflect-config.json` für CDI-Produzenten/Reconciler; `TeamResource` und HTTP-DTOs gehören zur App.
- `quarkus.native.resources.includes=db/**` deckt die Migrationen ab, sofern sie unter `db/migration[-sqlite]` liegen.
- `qoc-team-quarkus` braucht `META-INF/beans.xml` mit `bean-discovery-mode="all"` (oder einen Jandex-Index); ohne beides indexiert Quarkus die Extension nicht. Alle Extension-Klassen sind `@ApplicationScoped`.
- `native-core` baut mit `qoc-team-api`, aber ohne `qoc-team`/`qoc-team-quarkus`; `native-team` ist S8.

### 11.11 Was bewusst nicht gemacht wird

- Kein JAX-RS-Filter für Team-Chat (E-T11); der Vorcheck in `SessionResource` ist wartbarer.
- Kein Wrapper-Modul um die `quarkus`-App; eine Quarkus-App ist keine Bibliothek.
- Keine direkten `quarkus`-Imports in `qoc-team`/`qoc-team-api`.
- Keine `qoc-team`-Imports in `quarkus/src/main/java` außer `qoc-team-api`.
- Keine öffentlichen Implementierungen in `qoc-team`; die Extension nutzt die Fabriken.

## 12. Chat und Workflow ohne Team

### 12.1 Chat-Matrix

| Situation | Verhalten |
|---|---|
| Nur `qoc-team-api` (Modus A) | bestehender Chat-Pfad (`PromptResponses.run`); `TeamChatPort` nicht auflösbar; Team-Routen → `404` |
| Impl da, `qoc.team.enabled=false` | bestehender Chat-Pfad; `TeamChatPort` vorhanden, aber `prompt` → `409 team_disabled` |
| Impl + Flag, Session ohne `team_session`-Zeile | bestehender Chat-Pfad |
| Impl + Flag, Team-Session | `TeamChatPort` → `TeamFacade` |
| Team-Session, Impl da, Flag aus | `409 team_disabled` (der Port erkennt die `team_session`-Zeile) |
| Team-Session, Impl nicht da | Normale Session, kein Team-Guard; Team-Routen → `404`. Das ist der bewusste Preis der echten Optionalität. |

### 12.2 Workflow-Matrix

| Workflow-Inhalt | Nur API (Modus A) | Impl, Flag aus | Impl, Flag an |
|---|---|---|---|
| Nur Built-ins | läuft | läuft | läuft |
| Built-in + `team_*` | `UNKNOWN_NODE_TYPE` beim Validieren | `UNKNOWN_NODE_TYPE` (Contributor liefert leere Registry) | `team_*` über `TeamFacade` |
| Nur `team_*` | Validierungsfehler | Validierungsfehler | läuft mit Team/Policy |

**Kein Silent-Skip.** Ein Team-Workflow wird ohne Impl oder bei Flag aus bei der Validierung abgelehnt. Die Chat-Session bleibt ohne Impl eine normale Session; das ist die einzige bewusste Ausnahme, weil die App ohne Team-Store die `team_session`-Zeile nicht interpretieren kann.

---

## 13. Sicherheit und Autorisierung

1. **Projekt-/Team-Zugehörigkeit** wird bei jeder Fassadenmethode geprüft.
2. **Rollen:** Owner/Admin für `apply`, `undo`, `proposeHire`-Policy, `decideHire`; Viewer darf lesen und höchstens eigene Prompts ausführen.
3. **Agenten-Sichtbarkeit:** `AgentDirectory.mayUse(agent, principal, project)`.
4. **Capability-Intersection:** neue Agenten und Delegationen erhalten höchstens die Tools **und Permissions und Rollen** des Aufrufers. `AgentCapabilityPolicy` (E-T09) ist die gemeinsame Implementierung; `AgentCatalogue.define` allein ist keine Autorisierung.
5. **Pack-Verbot:** Autoritätsfelder werden abgelehnt; Workspace ist nur ein Hinweis.
6. **Kein Client-Plan:** `apply` plant serverseitig neu; `discuss/delegate` bekommen nur Hinweise.
7. **Kein stiller Fallback:** Team-Session mit Impl und Flag aus ist ein expliziter Fehler; ohne Impl bleibt sie eine normale Session (dokumentiert).
8. **Kein globaler AgentCreate-Default:** `agent_create` darf keine `*`-Rechte erzeugen; siehe Kandidaten-Dokument.
9. **Audit:** jede Änderung emittiert ein `TeamEventSink`-Event mit Principal, Team, Aktion, Ergebnis.
10. **Session-Ownership:** `SessionAccessGuard.requireAccess` läuft vor dem Team-Port.
11. **API/Impl-Trennung:** `engine` und `workflow-runner` importieren kein Team; `quarkus` importiert nur `qoc-team-api`; die Impl liegt in `qoc-team`/`qoc-team-quarkus`.
12. **Agenten-Persistenz:** session-lokale Agenten bleiben in `AgentCatalogue`; globale Agenten gehen über `AgentStorePort` und brauchen Approval (E-T04). Der Unterschied ist im `AgentInfo.persistent` sichtbar.
13. **Principal-Propagation:** `EngineSessionGateway.run` nutzt `runPrompt(..., principal)`; `SessionAccessGuard.currentPrincipal` mappt den Security- auf den Engine-Principal; Resume muss Rollen erhalten oder mit einem explizit scoped System-Prinzipal arbeiten.

---

## 14. Kwant-Logik-Mapping

| Bereich | Kwant-Quelle | Exakte Logik | QOC-Umsetzung |
|---|---|---|---|
| Packs | `src/teams/packs.rs` | 6 Bots, 64 Dateien, 256 KB, 10 Routinen, 10 Asks, ein Lead, Routinen aus, Secret-Scan, verbotene Autoritäts-Keys | `TeamPackValidator` §8 |
| Atomare Erstellung | `src/db/team_templates.rs` | eine Transaktion, `UNDO_HOURS=24`, `IDEMPOTENCY_HOURS=24`, `request_sha256` | `TeamProvisioner` §9 |
| Team-Chat | `src/db/mod.rs:886-1073` | `team-<name>`, Rename zieht mit, Delete archiviert, Startup-Reparatur | `team_session` + `undo` archiviert §7/§9.3 |
| Routing | `src/router/team.rs` | Laya zuerst, Heuristik-Fallback, Direct bei einfach/geklärt, Discuss mit Lead + bis zu 2 | `TeamRouter` §14.1 |
| Diskussion | `src/server/discussion.rs` | `MAX_TURNS=5`, `MAX_TURNS_PER_KWANT=2`, `[PASS]`, `[ASK_USER]`, Summary ab 2 Beitragenden | `TeamDiscussion` §14.2 |
| Hand-off | `src/server/routes.rs` | `MAX_HANDOFFS=4` pro Nachricht | `TeamDelegationService` §14.3 |
| Delegation | `src/server/routes.rs:1703ff` | `MAX_DELEGATIONS_PER_REQUEST=64`, Failure-Streak 3, Dedupe, Relay, Credit-only, Still-on-it, `wait_on`, Budget-Pause | `TeamDelegationService` §14.3 |
| Hiring | `src/server/hires.rs`, `src/db/hires.rs` | 1 Vorschlag/Turn, 3 Auto-Hires/Tag, Teamgröße 6, Evidence specialist/repeated (min. 3), Deny/Accept/Always, Denial-Memory, Undo | `TeamHiringService` §14.4 |

### 14.1 Routing

```java
public final class TeamRouter {

    public CollaborationHint route(Team team, List<AgentInfo> roster, String prompt) {
        // 1. DecisionModel, wenn verfügbar: echte API ist decide(DecisionRequest)
        if (decisionModel != null && decisionModel.isAvailable()) {
            DecisionResult result = decisionModel.decide(new DecisionRequest(
                    "team_route", prompt, List.of(), rosterText(roster),
                    Map.of("agents", rosterNames(roster))));
            Optional<CollaborationHint> parsed = parseDecision(result, roster);
            if (parsed.isPresent()) return parsed.get();
        }
        // 2. Heuristik: ein Spezialist oder eine begrenzte Diskussion, nie "alle"
        AgentInfo best = pick(prompt, roster, team.leadAgentId());
        if (roster.size() == 1 || !isComplex(prompt) || settlesWithoutDiscussion(prompt, best)) {
            return new CollaborationHint(CollaborationHint.Kind.DIRECT, List.of(best.id()), "one specialist is enough");
        }
        List<AgentId> speakers = new ArrayList<>();
        speakers.add(team.leadAgentId());
        for (AgentInfo m : relevantOthers(prompt, roster, team.leadAgentId())) {
            if (speakers.size() >= 3) break;
            speakers.add(m.id());
        }
        if (speakers.size() == 1) {
            return new CollaborationHint(CollaborationHint.Kind.DIRECT, List.of(best.id()), "nobody else adds anything");
        }
        return new CollaborationHint(CollaborationHint.Kind.DISCUSS, speakers, "several perspectives asked for");
    }
}
```

Die Komplexitätswörter entsprechen kwant (`plan`, `architecture`, `review`, `refactor`, `migration`, `compare`, `vs`, …). Der Hinweis ist **beratend**; `discuss` prüft die Sprecher erneut gegen die Rollen des Aufrufers.

### 14.2 Diskussion

```java
public final class DiscussionLimits {
    public static final int MAX_TURNS = 5;
    public static final int MAX_TURNS_PER_AGENT = 2;
    public static final String PASS = "[PASS]";
    public static final String ASK_USER = "[ASK_USER]";
}
```

```java
public TeamAnswer discuss(Team team, String prompt, Principal principal) {
    int turns = 0;
    boolean waitingForUser = false;
    Map<AgentId, Integer> spoke = new HashMap<>();
    List<AgentId> contributors = new ArrayList<>();
    Deque<AgentId> queue = new ArrayDeque<>(List.of(team.leadAgentId()));

    String lastText = "";
    while (!queue.isEmpty() && turns < DiscussionLimits.MAX_TURNS) {
        AgentId speaker = queue.removeFirst();
        if (spoke.getOrDefault(speaker, 0) >= DiscussionLimits.MAX_TURNS_PER_AGENT) continue;
        turns++;
        String reply = sessions.run(speaker, discussionPrompt(prompt, speaker), options(turns), principal).text();
        lastText = reply;
        if (reply.startsWith(DiscussionLimits.PASS)) continue;
        if (reply.contains(DiscussionLimits.ASK_USER) && turns == 1) {
            waitingForUser = true;
            break;
        }
        spoke.merge(speaker, 1, Integer::sum);
        if (!contributors.contains(speaker)) contributors.add(speaker);
        for (AgentId mentioned : mentioned(reply, team, principal)) {
            queue.remove(mentioned);
            queue.addFirst(mentioned);
        }
    }
    if (!waitingForUser && contributors.size() >= 2) {
        String summary = sessions.run(team.leadAgentId(),
                summaryPrompt(prompt, contributors), options(turns + 1), principal).text();
        return new TeamAnswer(summary, List.copyOf(contributors), 0, 0, Map.of("turns", turns));
    }
    return new TeamAnswer(lastText, List.copyOf(contributors), 0, 0, Map.of("turns", turns));
}
```

### 14.3 Delegation und Guards

```java
public final class DelegationLimits {
    public static final int MAX_DELEGATIONS_PER_REQUEST = 64;
    public static final int MAX_HANDOFFS_PER_MESSAGE = 4;
    public static final int FAILURE_STREAK = 3;
}

public final class DelegationGuards {

    /** Warum dieser Task jetzt nicht an den Spezialisten geht; leer = starten. */
    public static Optional<String> whyNot(AgentId specialist, String normalizedTask, Window w) {
        if (w.sentThisRequest() >= DelegationLimits.MAX_DELEGATIONS_PER_REQUEST) {
            return Optional.of("the request's delegation limit is reached");
        }
        if (w.tasksSentTo(specialist).contains(normalizedTask)) {
            return Optional.of("already asked this exactly");
        }
        List<String> recent = w.lastStatuses(specialist, DelegationLimits.FAILURE_STREAK);
        if (recent.size() >= DelegationLimits.FAILURE_STREAK
                && recent.stream().allMatch("failed"::equals)) {
            return Optional.of("failed three times here");
        }
        if (w.relayChain().contains(specialist)) {
            return Optional.of("already worked on this chain");
        }
        if (w.creditOnly(specialist)) {
            return Optional.of("that only credited the result");
        }
        if (w.openTaskFor(specialist)) {
            return Optional.of("still working on an earlier task");
        }
        return Optional.empty();
    }

    /** Topologische Ordnung: "X, nachdem Y" startet X nach Y. */
    public static List<DelegationTask> order(List<DelegationTask> tasks) {
        List<DelegationTask> out = new ArrayList<>();
        Set<AgentId> done = new HashSet<>();
        while (out.size() < tasks.size()) {
            boolean moved = false;
            for (DelegationTask t : tasks) {
                if (out.contains(t) || !done.containsAll(t.afterAgentIds())) continue;
                out.add(t);
                done.add(t.specialist());
                moved = true;
            }
            if (!moved) throw new TeamError.Invalid("delegation dependencies have a cycle");
        }
        return out;
    }
}

public record DelegationTask(AgentId specialist, String task, List<AgentId> afterAgentIds) {}

public interface Window {
    int sentThisRequest();
    Set<String> tasksSentTo(AgentId specialist);
    List<String> lastStatuses(AgentId specialist, int n);
    Set<AgentId> relayChain();
    boolean creditOnly(AgentId specialist);
    boolean openTaskFor(AgentId specialist);
}
```

Budget-Pause ist ein Ergebnis, kein Absturz:

```java
public sealed interface DelegationOutcome {
    record Done(TeamAnswer answer) implements DelegationOutcome {}
    record Paused(String noticeId, List<AgentId> waiting) implements DelegationOutcome {}
}
```

### 14.4 Hiring-Evidence

```java
public final class HiringEvidence {

    public static Evidence check(HireProposal proposal, ProjectId project,
                                 MessageDirectory messages, Team team) {
        Map<String, Object> evidence = proposal.evidence();
        String basis = String.valueOf(evidence.get("basis"));
        return switch (basis) {
            case "specialist" -> {
                List<String> needs = strings(evidence.get("needs"));
                if (needs.isEmpty() || needs.stream().anyMatch(n ->
                        !Set.of("instructions", "tools", "schedule", "model").contains(n))) {
                    throw new TeamError.Invalid("evidence.needs must name instructions, tools, schedule or model");
                }
                String gap = String.valueOf(evidence.getOrDefault("gap", "")).trim();
                if (gap.length() < 20) throw new TeamError.Invalid("evidence.gap must say what is missing");
                yield new Evidence("specialist", needs, gap, List.of());
            }
            case "repeated" -> {
                List<String> ids = strings(evidence.get("similar_requests"));
                if (ids.size() < 3) throw new TeamError.Invalid("evidence needs at least 3 earlier requests");
                for (String id : ids) {
                    MessageId messageId;
                    try {
                        messageId = MessageId.parse(id);
                    } catch (IllegalArgumentException e) {
                        throw new TeamError.Invalid("invalid message id: " + id);
                    }
                    if (!messages.isPersonMessage(messageId, project)) {
                        throw new TeamError.Invalid("not a message from the person here: " + id);
                    }
                }
                yield new Evidence("repeated", List.of(), "", ids);
            }
            default -> throw new TeamError.Invalid("evidence.basis must be specialist or repeated");
        };
    }
}
```

---

## 15. Testplan

| ID | Test | Erwartung |
|---|---|---|
| T-01 | `TeamPackValidatorTest` | verbotene Keys (`permissions`, `tools`, `mcp`, `provider`, `policy`, `hiring`), Secrets, Größen, doppelte Namen, kein Lead → Fehler |
| T-02 | `TeamPackWorkspaceTest` | Pack-Workspace wird nur als Hinweis angezeigt, nie automatisch angewandt |
| T-03 | `TeamProvisionerTest` | Fehler nach Agent 2 → kompensiert, keine halben Objekte |
| T-04 | `TeamIdempotencyTest` | gleicher Key + gleicher Body → ein Team; anderer Body → Konflikt |
| T-05 | `TeamUndoTest` | Undo entfernt nur Erzeugtes, archiviert Team/Session, fremde Änderungen bleiben; `hasNewWork(since)` berücksichtigt nur Arbeit seit Erstellung |
| T-06 | `TeamSessionTest` | `openSession`/`attachSession` schreiben `team_session`; `sessionOf` findet sie; nach Undo ist sie archiviert, nicht gelöscht |
| T-07 | `TeamRouterTest` | einfach → DIRECT; komplex → DISCUSS; DecisionModel-Antwort wird gegen das Roster geparst; Team-Policy respektiert; nie „alle“ |
| T-08 | `TeamDiscussionTest` | max. 5 Turns, max. 2 pro Agent, `[PASS]`, `[ASK_USER]`, definierter `lastText`, Summary ab 2 Beitragenden |
| T-09 | `TeamDelegationTest` | Dedupe, Failure-Streak erst ab 3 Statuswerten, Dependency-Ordnung, Relay-Schutz, Credit-only, Still-on-it, Budget-Pause |
| T-10 | `TeamHiringTest` | Evidence specialist/repeated, falsche Message-ID → `TeamError.Invalid`, Policy ask/auto, Cap 3, Denial-Memory, Capability-Intersection |
| T-11 | `TeamNodeContributorTest` | Descriptors, Handler, unbekannter Node → `UNKNOWN_NODE_TYPE` |
| T-12 | `TeamNodeRetryTest` | gleiche `runId:nodeId` → kein zweites Team |
| T-13 | `TeamNodePolicyStatusTest` | Policy-/Invalid-/NotFound-Fehler → `GlobalStatus.POLICY_REJECTED`, nicht retryable |
| T-14 | `TeamStartupOrderTest` | Nach Restart wird ein pausierter Team-Workflow mit Team-Nodes korrekt validiert und resumed; Resume-Prinzipal hat die nötigen Rollen |
| T-15 | `TeamDisabledChatTest` | bestehende Chat-Tests unverändert; mit Impl und Flag aus: Team-Session → 409; ohne Impl: normale Session |
| T-16 | `TeamWorkflowWithoutModuleTest` | Workflow mit `team_*` ohne Impl oder bei Flag aus → Validierungsfehler |
| T-17 | `TeamForgedPlanTest` | Client kann keine Agenten/Tools/Sprecher über einen Plan einschleusen |
| T-18 | `TeamMigrationTest` | Option A: V100 läuft in JVM und Native; Pfade `db/migration[-sqlite]`; Option B (falls gewählt): eigene History, Flag aus → keine Tabellen |
| T-19 | `TeamArchitectureTest` | `engine`/`workflow-runner` importieren kein Team; `quarkus` importiert nur `qoc-team-api`; Team-Core importiert kein Quarkus/JAX-RS; `qoc-team-quarkus` importiert keine App-Klasse |
| T-20 | `TeamSecretTest` | Prompt/Credential/LLM-Trace enthalten keine Secrets |
| T-21 | `TeamApiSeparationTest` | Default-Build enthält `qoc-team-api`, aber keine `qoc-team`/`qoc-team-quarkus`-Klassen; `jdeps`/Dependency-Tree bestätigt es |
| T-22 | `TeamExtensionTest` | `qoc-team-quarkus` wird über `beans.xml`/Jandex indexiert; Route, CDI-Beans, `NodeContributor` und `NodeRegistryContributor` sind vorhanden |
| T-23 | `TeamSessionLifecycleTest` | `openSession` erzeugt eine Engine-Session und eine `team_session`-Zeile; `attachSession` prüft Ownership; Chat funktioniert danach |
| T-24 | `TeamAgentIdentityTest` | `AgentId` wird für `runSubagent` zu `AgentInfo.name()` aufgelöst; persistente Agenten überleben Restart; session-lokale nicht; Rollen/Permissions sind geschnitten |
| T-25 | `TeamPrincipalTest` | `SessionAccessGuard.currentPrincipal` mappt Security- auf Engine-Principal; `EngineSessionGateway.run` nutzt `runPrompt(..., principal)`; Workflow-Threads laufen nicht als `anonymous` |
| T-26 | `TeamMigrationRemovalTest` | Verhalten beim Entfernen des `qoc-team`-JARs nach angewendetem V100 ist dokumentiert und getestet (History-Validierung oder Cleanup) |

**Testregeln:** Ein neuer Sicherheitstest muss ohne den Fix scheitern. Keine festen Sleeps. `@Disabled` nur mit Eintrag und Grund. Postgres-Pfade laufen in Testcontainers, nicht nur in skipped Tests. Die API/Impl-Trennung wird zusätzlich über `jdeps`/Maven-Dependency-Tree geprüft.

---

## 16. Umsetzungsschritte

| Schritt | Inhalt | Akzeptanz |
|---|---|---|
| **S0** | Drei Module (`qoc-team-api`, `qoc-team`, `qoc-team-quarkus`), `team`-Profil, `qoc.team.enabled=false`, ArchUnit | `mvn verify` grün; Default-Build enthält API, aber keine Impl; keine Team-Wirkung |
| **S0.5** | Extension-PoC: `beans.xml`, CDI-Route, Tool, Startup-Observer, `NodeContributor`, `NodeRegistryContributor`; API/SPI-Nähte | `mvn -q -Pteam -pl quarkus -am package` grün; `quarkus/src/main/java` importiert kein `qoc-team`; Native-Smoke-Test geplant |
| **S1** | API/Ports, `TeamStore`, `TeamTx`, JDBC/In-Memory, `team_session`, Migration (Option A), `DatabaseMigration`-Priorität | CRUD-Tests in Memory und SQLite/Postgres; `engine` unverändert; Ports kompilieren |
| **S2** | Pack-Validierung, Secret-Scan, `preview`, `apply`, Idempotenz, Undo mit Archivierung, `openSession`/`attachSession`, Approval-Bedingung | T-01 bis T-06 grün; Team-Session ist erreichbar |
| **S3** | `NodeCallContext`, `NodeHandler`-Overload, Dispatcher-`runId`+Contributors, `team_apply`, Katalog-Contributor, Nested-Executor, Startup-Reihenfolge | T-11 bis T-14 grün; ein Workflow legt ein Team an |
| **S4** | `TeamRouter` (echte `DecisionModel.decide`-API), `TeamDiscussion`, `team_discuss` | T-07/T-08 grün |
| **S5** | `TeamDelegationService`, Guards, `team_delegate`, Budget-Pause | T-09 grün |
| **S6** | `TeamHiringService`, Evidence, Policy, `team_hire`, `agent_create` absichern | T-10 grün; kein Agent kann mächtiger werden; gemeinsame `AgentCapabilityPolicy` mit WP-03/04 |
| **S7** | `TeamChatPort`, `TeamResource` (API-only in der App), Tools, `SessionResource`-Integration, `SessionAccessGuard.currentPrincipal` | T-15, T-17, T-20, T-23 bis T-25 grün |
| **S8** | CI-Matrix, Native-Config, Docs, `doctor`/Health, `native-team` | Native-Core ohne Impl, `native-team` mit Extension getestet; T-18/T-22/T-26 grün |

**Reihenfolge-Begründung:** S0.5 entscheidet vor dem Ausbau, ob die Extension-Naht wirklich ohne App-Impl-Import funktioniert. S1/S2 zuerst, weil ohne Persistenz, Session-Lebenszyklus und Plan-Validierung jede weitere Automatisierung unsicher ist. S3 früh, weil der Workflow-Node beweist, ob die Fassade wirklich host-neutral ist.

---

## 17. Risiken und offene Entscheidungen

| Risiko | Gegenmaßnahme |
|---|---|
| Optionalität nur auf dem Papier | API/Impl/Extension-Trennung, T-21/T-22, `jdeps`, Default-Build ohne Impl |
| Team-Modul wird ein Mini-Monolith | eine Fassade, Ports, Fabriken, ArchUnit, keine direkten Engine-/DB-Zugriffe |
| Workflow-Runner wird teamabhängig | Contributor-Liste additiv; keine Team-Imports; `List.of()` als Default |
| Zwei Persistenzpfade (DB + JSON) | DB ist SSOT; Exporte nur nach Commit, atomar |
| Migration kollidiert oder läuft nicht | Option A (V100) mit `db/migration[-sqlite]`; Option B nur mit Native-Test |
| Startup-Reihenfolge bricht Recovery | `DatabaseMigration` `@Priority(50)`, `TeamReconciler` `@Priority(200)`, T-14 |
| Team-Chat verhält sich still anders | `409 team_disabled` statt Silent-Fallback; ohne Impl dokumentierte normale Session |
| `agent_create` bleibt Hintertür | S6: gemeinsame Capability-Intersection für Tools, Permissions und Rollen |
| Agent-Erstellung außerhalb der DB-Tx | `pending`-Journal + Kompensation + Reconciler; `AgentStorePort` als SSOT |
| Agenten überleben Neustart nicht | `persistent`-Flag, `AgentStorePort`, T-24; session-lokale Agenten explizit dokumentieren |
| `team_session` wird nie geschrieben | `openSession`/`attachSession`, `TeamStore.saveSession`, T-06/T-23 |
| `AgentId` wird als Name missverstanden | `catalogue.nameOf(...)` vor `runSubagent`; T-24 |
| Principal geht im Workflow-Thread verloren | `runPrompt(..., principal)`, `currentPrincipal`-Mapping, Resume-Rollen, T-25 |
| ArchUnit-Regel ist vakuum-grün | `@AnalyzeClasses` inkl. `de.augmentia.oc.engine`; App-→Impl-Regel; T-19 |
| Native Image scheitert | vollständige Reflection-Config für API/Impl/Extension, Option A, `native-team` |

**Entschieden (E-T12):** Variante 2 – `qoc-team-api` immer, `qoc-team`/`qoc-team-quarkus` nur im `team`-Profil; App nur API + generische SPIs.

**Offene Entscheidungen:**

1. Sollen Team-Agenten standardmäßig session-lokal (`persistAgents=false`) oder global persistent (`true`, mit Approval) sein?
   - Empfehlung: session-lokal als Default; global nur mit explizitem Flag und Approval.
2. Wie wird die Approval für `team_apply` an die bestehende Approval-Infrastruktur angebunden?
   - Empfehlung: S2 gegen `DurableApprovalSource`/`NodeResult.paused`, fail-closed; kein zweites Approval-System.
3. Wird `TeamResource` in Modus A mit `404` oder gar nicht ausgeliefert?
   - Empfehlung: API-only-Route mit `404`; die Route ist klein und Teil der API, die Impl bleibt draußen.
4. Wird `native-team` schon in S8 oder erst nach einem separaten Native-PoC gebaut?
   - Empfehlung: PoC in S0.5, CI-Job in S8.

---

## 18. Anhang A: Dateiplan

### Neue Module und Dateien

```text
pom.xml                                                    (Module qoc-team-api, qoc-team, qoc-team-quarkus)

qoc-team-api/pom.xml
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamFacade.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamSpec.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamPreview.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamResult.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamCreation.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamPolicy.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamMember.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamView.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamSession.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/CollaborationHint.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamAnswer.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/HireProposal.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/HireDecision.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/HireId.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/TeamError.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/api/UndoResult.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/AgentDirectory.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/SessionGateway.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/MessageDirectory.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/TeamEventSink.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/Clock.java
qoc-team-api/src/main/java/de/augmentia/qoc/team/port/TeamChatPort.java
qoc-team-api/src/main/resources/META-INF/native-image/de.augmentia.qoc/qoc-team-api/reflect-config.json

qoc-team/pom.xml
qoc-team/src/main/java/de/augmentia/qoc/team/domain/Team.java
qoc-team/src/main/java/de/augmentia/qoc/team/domain/TeamPack.java
qoc-team/src/main/java/de/augmentia/qoc/team/domain/TeamDelegation.java
qoc-team/src/main/java/de/augmentia/qoc/team/domain/TeamHire.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/DefaultTeamFacade.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamFacadeFactory.java      (öffentlich)
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamProvisioner.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamSessionService.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamRouter.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamDiscussion.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamDelegationService.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamHiringService.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamPackValidator.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/SecretScan.java
qoc-team/src/main/java/de/augmentia/qoc/team/store/TeamStore.java
qoc-team/src/main/java/de/augmentia/qoc/team/store/TeamTx.java
qoc-team/src/main/java/de/augmentia/qoc/team/store/TeamSessionRow.java
qoc-team/src/main/java/de/augmentia/qoc/team/store/TeamPackSource.java
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/TeamStoreFactory.java   (öffentlich)
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/JdbcTeamStore.java
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/InMemoryTeamStore.java
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/TeamPackSourceFactory.java (öffentlich)
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/ClasspathTeamPackSource.java
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/FileTeamPackSource.java
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeFactory.java  (öffentlich)
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeDescriptors.java
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeHandlers.java
qoc-team/src/main/resources/db/migration/V100__team.sql
qoc-team/src/main/resources/db/migration-sqlite/V100__team.sql
qoc-team/src/main/resources/META-INF/native-image/de.augmentia.qoc/qoc-team/reflect-config.json

qoc-team-quarkus/pom.xml
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/TeamBeans.java
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/QocTeamChatPort.java
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/TeamReconciler.java
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/TeamMigration.java   (nur Option B)
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/TeamNodeContributors.java
qoc-team-quarkus/src/main/java/de/augmentia/qoc/team/quarkus/TeamNodeRegistryContributor.java
qoc-team-quarkus/src/main/resources/META-INF/beans.xml
qoc-team-quarkus/src/main/resources/META-INF/native-image/de.augmentia.qoc/qoc-team-quarkus/reflect-config.json
```

### Geänderte Dateien

```text
pom.xml                                                   (drei Module)
quarkus/pom.xml                                           (qoc-team-api immer; qoc-team-quarkus im team-Profil)
quarkus/src/main/resources/application.properties         (qoc.team.*, Default false)
quarkus/src/main/java/.../DatabaseMigration.java          (@Priority(50) für Team-V100)
quarkus/src/main/java/.../SessionResource.java             (TeamChatPort-Vorcheck, API-only)
quarkus/src/main/java/.../SessionAccessGuard.java          (currentPrincipal: Security- → Engine-Principal)
quarkus/src/main/java/.../NodeTypeCatalogService.java      (NodeRegistryContributor, knownHandlers-Invalidierung)
quarkus/src/main/java/.../WorkflowResource.java            (Instance<NodeContributor> an Executor)
quarkus/src/main/java/.../WorkflowRecovery.java            (Instance<NodeContributor> an Executor)
quarkus/src/main/java/.../TeamResource.java                (neu, API-only; 404/409)
quarkus/src/main/java/.../TeamErrors.java                  (neu, TeamError → HTTP)
quarkus/src/main/java/.../TeamDtos.java                    (neu, HTTP-DTOs; Option nicht serialisieren)
quarkus/src/main/java/.../TeamToolContributor.java          (neu, API-only)
quarkus/src/main/java/.../TeamTools.java                   (neu, API-only)
quarkus/src/main/java/.../EngineAgentDirectory.java         (neu, AgentStorePort + AgentCapabilityPolicy)
quarkus/src/main/java/.../EngineSessionGateway.java         (neu, runPrompt mit Principal)
quarkus/src/main/java/.../EngineMessageDirectory.java       (neu)
quarkus/src/main/java/.../AgentCapabilityPolicy.java         (neu, gemeinsame Utility)
quarkus/src/main/java/.../TeamEventSinkBean.java             (neu, EventBus/Audit)
quarkus/src/main/java/.../Engine.java                       (hasTurnsSince, capabilitiesOf)
workflow-runner/.../runner/NodeHandler.java                (Default-Overload)
workflow-runner/.../runner/NodeCallContext.java            (neu)
workflow-runner/.../runner/DefaultNodeDispatcher.java      (runId, Host-Contributors, NodeCallContext, nested Executor)
workflow-runner/.../runner/WorkflowExecutor.java           (Contributors durchreichen)
workflow-runner/.../registry/NodeRegistryContributor.java (neu, generisch)
workflow-runner/.../validation/GraphCompiler.java          (unverändert; Katalog bleibt Parameter)
```

### Nicht geänderte Kerne

```text
engine/src/main/java/.../QocEngine.java
engine/src/main/java/.../ContextBuilder.java
engine/src/main/java/.../runtime/tool/runtime/ToolRuntime.java
engine/src/main/java/.../core/eval/PermissionRules.java
workflow-runner/.../runner/BuiltInNodeContributor.java
```

---

## 19. Anhang B: Kwant-Konstanten

| Bereich | Konstante | Wert | Quelle |
|---|---|---:|---|
| Packs | `MAX_BOTS` | 6 | `src/teams/packs.rs` |
| Packs | `MAX_FILES` | 64 | `src/teams/packs.rs` |
| Packs | `MAX_FILE_BYTES` | 256 KB | `src/teams/packs.rs` |
| Packs | `MAX_ROUTINES` | 10 | `src/teams/packs.rs` |
| Packs | `MAX_ASKS` | 10 | `src/teams/packs.rs` |
| Team-Template | `UNDO_HOURS` | 24 | `src/db/team_templates.rs` |
| Team-Template | `IDEMPOTENCY_HOURS` | 24 | `src/db/team_templates.rs` |
| Team-Template | `NEEDS_SCAN_MESSAGES` | 50 | `src/db/team_templates.rs` |
| Diskussion | `MAX_TURNS` | 5 | `src/server/discussion.rs` |
| Diskussion | `MAX_TURNS_PER_KWANT` | 2 | `src/server/discussion.rs` |
| Hand-off | `MAX_HANDOFFS` | 4 | `src/server/routes.rs` |
| Delegation | `MAX_DELEGATIONS_PER_REQUEST` | 64 | `src/server/routes.rs` |
| Delegation | `FAILURE_STREAK_LEN` | 3 | `src/server/routes.rs` |
| Hiring | `MAX_PROPOSALS_PER_TURN` | 1 | `src/db/hires.rs` |
| Hiring | `AUTO_HIRES_PER_DAY` | 3 | `src/db/hires.rs` |
| Hiring | `MAX_TEAM_SIZE` | 6 | `src/server/hires.rs` |
| Hiring | `MIN_SIMILAR_REQUESTS` | 3 | `src/server/hires.rs` |
| Suggest | `SUGGESTION_MINUTES` | 60 | `src/server/teams.rs` |
| Suggest | `MAX_PATHS` | 20.000 | `src/teams/discover.rs` |
| Suggest | `MAX_MANIFESTS` | 400 | `src/teams/discover.rs` |
| Suggest | `MAX_TOTAL_BYTES` | 2 MB | `src/teams/discover.rs` |
| Suggest | Budget | 10 s | `src/teams/discover.rs` |
| Turns | `DEFAULT_PER_AGENT` | 3 | `src/server/turns.rs` |
| Turns | `DEFAULT_GLOBAL` | 6 | `src/server/turns.rs` |
| Subagent | `DEFAULT_MAX_DEPTH` | 2 | `src/drivers/cli.rs` (`SubagentTool`) |

---

## 20. Anhang C: Glossar

| Begriff | Bedeutung |
|---|---|
| **Team** | Persistente Gruppe von Agenten mit Lead, Policy und Session(s). |
| **TeamSpec** | Was eine Person anlegen möchte; wird serverseitig zu einem Preview. |
| **TeamPreview** | Trockenlauf mit geplanten Agenten/Skills/Routinen und Fehlern. |
| **TeamSession** | Chat-Session, die zu einem Team gehört (`team_session`). |
| **CollaborationHint** | Beratender Routing-Hinweis; keine Ausführungsberechtigung. |
| **Delegation** | Eine Aufgabe eines Leads an einen Spezialisten in einer Kind-Session. |
| **Hire** | Vorschlag, einen neuen Agenten anzulegen; Person/Policy entscheidet. |
| **Capability-Intersection** | Kind erhält höchstens die Tools, Permissions und Rollen des Aufrufers. |
| **Owner-Control-Plane** | Nur Owner/Admin änderbare Konfiguration (Auth, Provider, MCP, Agenten, Permissions). |
| **Fail-closed** | Fehlt eine Sicherheitskomponente, wird abgelehnt statt unsicher ausgeführt. |
| **`qoc-team-api`** | Immer im App-Build; Fassade, DTOs, Ports und `TeamChatPort`; keine Implementierung. |
| **`qoc-team`** | Implementierung: Domäne, Use Cases, JDBC/In-Memory, Workflow-Nodes, Fabriken. |
| **`qoc-team-quarkus`** | Quarkus-Extension im `team`-Profil: CDI, HTTP, Chat-Port, Migration, Reconciler. |
| **Team-Fabrik** | Öffentlicher Einstiegspunkt in `qoc-team` (`TeamFacadeFactory`, `TeamStoreFactory`, `TeamPackSourceFactory`, `TeamNodeFactory`); Implementierungen bleiben paketprivat. |
| **`NodeRegistryContributor`** | Generische SPI in `workflow-runner`; Extension liefert Node-Descriptors ohne Team-Import im App-Modul. |
| **`TeamChatPort`** | API-SPI in `qoc-team-api`; die Extension implementiert den Team-Chat, die App prüft ihn vor `PromptResponses.run`. |
| **`persistAgents`** | `TeamSpec`-Flag: `false` = session-lokal, `true` = global über `AgentStorePort` mit Approval (E-T04). |

---

**Gesamturteil:** Variante 2 ist die tragfähige Umsetzung der Optionalität. `qoc-team-api` liegt immer im App-Build, ist aber verhaltensfrei; `qoc-team` und `qoc-team-quarkus` kommen nur über das `team`-Profil dazu. Die App importiert nur API-Typen und generische SPIs, die Extension importiert keine App-Klasse. `engine` und `workflow-runner` bleiben teamfrei.

Die v3-Korrekturen adressieren die konkreten Machbarkeitsbefunde: Ports und Fabriken, Team-Session-Lebenszyklus, Agent-Identität/Persistenz, Principal-Propagation, Migrationspfad und -historie, Katalog-Contributor, ArchUnit-Scan und Native-Reflection. Der Plan ist damit implementierungsreif; vor S1 bleibt S0.5 als Extension-PoC der kritische Beweis. Die Prüfung war statisch; `mvn verify`, Native-Build und Testlauf stehen noch aus.
