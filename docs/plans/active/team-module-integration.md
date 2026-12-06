# QOC Team-Modul – Integrationsplan (v2)

> **Version:** 2 (2026-12-06) – korrigiert und erweitert nach einer Code- und Logikprüfung gegen `qoc@d669a43b` und `kwant@8aa935d1`  
> **Status:** Entwurf / Design – keine Produktivänderung  
> **Scope:** `qoc`, `engine`, `workflow-runner`, `workflow-runner-utils`, `quarkus`  
> **Basis:** QOC-Analyse, [Review 2026-12-04](../../review1204.md), [Kwant ↔ QOC-Vergleich](../../analysis/kwant-vs-qoc-vergleich.md)  
> **Prüfung:** statische Code- und Logikprüfung. Kein `mvn verify`, kein Native-Build, kein Testlauf.  
> **Leitentscheidung:** Teams werden ein **optionaler Bounded Context** `qoc-team`, kein Querschnitt durch `Engine`, `DefaultNodeDispatcher` und die HTTP-Ressourcen.

---

## 0. Was sich gegenüber v1 geändert hat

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

`qoc-team` wird ein eigenes Maven-Modul mit einer öffentlichen `TeamFacade`, eigenen Ports, eigener Persistenz und zwei dünnen Adaptern: einem **Workflow-Node-Adapter** und einem **Quarkus-Adapter**. `engine` bleibt teamfrei; `workflow-runner` bekommt nur eine additive Möglichkeit, optionale Node-Handler und einen Aufruf-Kontext zu injizieren; `quarkus` verdrahtet HTTP, Chat, Tools und Startup.

```text
Chat ohne Team      -> bestehender Session-/Engine-Pfad
Workflow ohne Team  -> bestehende Built-in-Nodes
Chat mit Team       -> qoc-team-Fassade
Workflow mit Team   -> qoc-team-Node-Adapter
Modul nicht da      -> klarer Fehler, kein stiller Fallback
```

---

## 2. Ziele und Nicht-Ziele

### Ziele

1. **Ein** Modul für Team-Domäne: Team, Mitglieder, Pack, Routing, Diskussion, Delegation, Hiring.
2. **Keine** Team-Logik in `engine`, `ContextBuilder`, `QocEngine` oder `SessionResource`-Kernlogik.
3. **Workflow-Node-Integration** ohne zweite Implementierung: Node ruft dieselbe `TeamFacade` auf.
4. **Optionale Ausführbarkeit:** Chat und Workflow laufen ohne `qoc-team` und ohne Flag exakt wie heute.
5. **Testbarkeit:** Domäne und Use Cases ohne Quarkus, ohne HTTP, ohne echte Datenbank.
6. **Sicherheit:** Packs/Templates können keine Rechte, Tools, MCP-Server, Provider oder Approvals mitbringen.
7. **Klare Fehler:** Ein Team-Workflow ohne Team-Modul wird validiert und abgelehnt; kein Silent-Skip.
8. **Nachvollziehbarkeit:** jede Team-Erstellung, Delegation und jeder Hire hat einen Datensatz und ist undo-bar.

### Nicht-Ziele

- Kein neues Agenten-/Session-Modell.
- Keine Änderung an `Principal`, `SessionId`, `PermissionRules` oder `ToolRuntime`.
- Keine Team-Logik in `engine`-Core.
- Kein dynamisches Nachladen von Team-JARs zur Laufzeit.
- Keine UI-Vollintegration in diesem Schritt; die UI setzt später auf dieselbe HTTP-API.
- Keine Feature-Parität mit allen kwant-Produktfunktionen (Pockets, Missions, Zombie usw.).

---

## 3. Betriebsmodi

| Modus | `qoc-team` im Build | Flag | Verhalten |
|---|---|---|---|
| **A – ohne Modul** | nein | – | Chat/Workflow wie heute; keine Team-Klassen, -Nodes, -Tools, -Routen |
| **B – Modul da, Team aus** | ja | `qoc.team.enabled=false` | Team-Adapter nicht registriert; Chat/Workflow wie A. Die Migration kann inert Tabellen anlegen (siehe §7). |
| **C – Modul + Flag, kein Team-Kontext** | ja | `true` | Chat/Workflow normal; `TeamFacade` wird nicht aufgerufen |
| **D – Team-Kontext** | ja | `true` | Routing, Diskussion, Delegation, Hiring aktiv |

Default ist **B**: `qoc.team.enabled=false`.

---

## 4. Abhängigkeiten und ArchUnit-Regeln

```text
                         ┌────────────────────┐
                         │      quarkus       │
                         │ HTTP · CDI · Tools │
                         └─────────┬──────────┘
                                   │ depends on
                         ┌─────────▼──────────┐
                         │      qoc-team      │
                         │ domain · app · spi │
                         └───────┬─────┬──────┘
                                 │     │
                    ┌────────────▼┐  ┌─▼──────────────┐
                    │   engine    │  │ workflow-runner │
                    │ Agent/Session│ │ Node-SPI        │
                    └─────────────┘  └─────────────────┘
```

Regeln:

1. `engine` importiert **nie** `qoc-team`. Heute hat `engine/src/main/java` **0** Treffer für „team“.
2. `workflow-runner` importiert **nie** `qoc-team`.
3. `qoc-team` importiert **nie** `quarkus`, `jakarta.*`, `javax.ws.rs.*`; `java.sql` nur im JDBC-Adapter.
4. `quarkus` importiert `qoc-team` nur im `addons-full`- oder einem eigenen `team`-Profil.
5. `qoc-team` ist nicht Teil von `engine-all`.

```java
@AnalyzeClasses(packages = "de.augmentia.qoc")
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
    static final ArchRule team_core_does_not_depend_on_host =
            noClasses().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.api..",
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.port..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("jakarta..", "io.quarkus..", "javax.ws.rs..");

    @ArchTest
    static final ArchRule only_api_is_public =
            classes().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..")
                    .should().notBePublic();
}
```

---

## 5. Modulstruktur

```text
qoc-team/
  pom.xml
  src/main/java/de/augmentia/qoc/team/
    api/
      TeamFacade.java
      TeamId.java · TeamView.java · TeamSpec.java · TeamPreview.java
      TeamResult.java · TeamCreation.java · CreationId.java · IdempotencyKey.java
      TeamMember.java · TeamPolicy.java · TeamSession.java
      CollaborationHint.java · TeamAnswer.java
      HireProposal.java · HireDecision.java · HireId.java
      TeamError.java
    domain/
      Team.java · TeamPack.java · TeamDelegation.java · TeamHire.java
      Plan.java · PlannedAgent.java · PlannedSkill.java · PlannedRoutine.java
    app/
      DefaultTeamFacade.java
      TeamProvisioner.java
      TeamRouter.java
      TeamDiscussion.java
      TeamDelegationService.java
      TeamHiringService.java
      TeamPackValidator.java
      SecretScan.java
    port/
      TeamStore.java · TeamTx.java
      TeamPackSource.java
      AgentDirectory.java
      SessionGateway.java
      MessageDirectory.java
      TeamEventSink.java
      Clock.java
    adapter/
      InMemoryTeamStore.java
      JdbcTeamStore.java
      ClasspathTeamPackSource.java
      FileTeamPackSource.java
    workflow/
      TeamNodeDescriptors.java
      TeamNodeHandlers.java
  src/main/resources/
    db/migration-team/V100__team.sql
    db/migration-team-sqlite/V100__team.sql
  src/test/java/...
```

`api` ist öffentlich; `domain`, `app`, `port`, `adapter` bleiben intern (ArchUnit).

---

## 6. Öffentliche API (v2)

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
        if (hiringMode == null || hiringMode.isBlank()) hiringMode = "ask";
        autoHireCapPerDay = Math.max(0, autoHireCapPerDay);
        maxDiscussionTurns = maxDiscussionTurns <= 0 ? 5 : maxDiscussionTurns;
        maxTurnsPerAgent = maxTurnsPerAgent <= 0 ? 2 : maxTurnsPerAgent;
        maxDelegationsPerRequest = maxDelegationsPerRequest <= 0 ? 64 : maxDelegationsPerRequest;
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
        String workspaceHint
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
        List<String> errors
) {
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

public record HireId(String value) {}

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

```java
package de.augmentia.qoc.team.port;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Principal;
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
    void archive(TeamId id, Instant at);

    Optional<TeamCreation> creation(CreationId id);
    Optional<TeamCreation> creationByKey(ProjectId project, IdempotencyKey key);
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

/** Transaktionsgebundene Sicht auf {@link TeamStore}; beim JDBC-Adapter dieselbe Instanz. */
public interface TeamTx extends TeamStore {}
```

```java
public record TeamSessionRow(SessionId sessionId, TeamId teamId, Instant createdAt, Option<Instant> archivedAt) {}

public interface AgentDirectory {
    Optional<AgentInfo> find(AgentId id);
    List<AgentInfo> list(ProjectId project);
    boolean mayUse(AgentId id, Principal principal, ProjectId project);
    boolean exists(ProjectId project, String name);

    /** Legt einen Agenten an; Tools werden auf die Rechte des Aufrufers geschnitten. */
    AgentId create(NewAgent agent, Principal principal);

    /** Entfernt einen Agenten, wenn der Aufrufer es darf. */
    boolean remove(AgentId id, Principal principal);

    /** Ob seit der Erstellung neue Arbeit des Agenten existiert (Undo löscht dann nicht). */
    boolean hasNewWork(AgentId id);
}

public record AgentInfo(AgentId id, String name, String role, List<String> tools) {}

public record NewAgent(String name, String role, String persona, String soul,
                       String model, List<String> allowedTools) {}

public interface SessionGateway {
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
```

**Bewusst gestrichen:** ein eigener `ApprovalGateway`. Team-Approvals nutzen die vorhandenen Workflow-Pause-/HITL-Mechanismen (`NodeResult.paused`) bzw. die Person-Aktionen `decideHire`/`undo`. Ein zweites Approval-System neben `PermissionEngine` wäre eine Sicherheitslücke.

---

## 7. Persistenz und Migrationen

### 7.1 Tabellen

```sql
-- qoc-team/src/main/resources/db/migration-team/V100__team.sql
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

- Team-Migrationen heißen `V100__team.sql` (Postgres) und `V100__team.sql` (SQLite) und liegen in den **bestehenden** `db/migration`-/`db/migration-sqlite`-Verzeichnissen.
- Kein Code muss geändert werden; Flyway sieht sie in JVM und Native.
- Ist das JAR vorhanden, werden die Tabellen auch bei `qoc.team.enabled=false` angelegt (leer und inert).
- Ist das JAR nicht vorhanden, fehlen die SQL-Dateien und damit die Tabellen.
- Vorteil: keine zweite Flyway-Instanz, keine Native-Scan-Probleme.
- Nachteil: „Flag aus“ ist nicht schema-identisch zu „Modul nicht da“.

**Option B – eigenes Team-Flyway mit eigener History (strikt optional):**

```java
@ApplicationScoped
public class TeamMigration {
    @Inject Instance<DataSource> dataSource;
    @ConfigProperty(name = "qoc.team.enabled", defaultValue = "false") boolean enabled;
    @ConfigProperty(name = "engine.db.kind", defaultValue = "postgresql") String dbKind;

    void onStart(@Observes @Priority(100) StartupEvent event) {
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

- Vorteil: keine Team-Tabellen bei Flag aus.
- Nachteil: In Native muss Flyway die Ressourcen sehen. Das erfordert `quarkus.flyway.locations` inklusive Team-Verzeichnis (damit Quarkus sie beim Build registriert) **und** eine getestete eigene History. Solange das nicht in Native verifiziert ist, bleibt Option A der sichere Default.

**Beschluss für v2:** Option A als Default, Option B als dokumentierte Alternative, bis ein Native-Test Option B beweist. `quarkus.flyway.locations` allein ist **keine** Lösung.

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
public final class JdbcTeamStore implements TeamStore {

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
            throw new TeamStoreFailure("database transaction failed", e);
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

        List<AgentId> made = new ArrayList<>();
        boolean[] agentsDone = {false};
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
                tx.save(new Team(teamId, spec.projectId(), spec.name(), spec.description(),
                        preview.agents().get(0).name(), spec.policy(), spec.workspaceHint(),
                        clock.now(), Option.none()));
                for (PlannedAgent planned : preview.agents()) {
                    AgentId agentId = agents.create(new NewAgent(
                            planned.name(), planned.role(), "", "", planned.model(), planned.tools()), principal);
                    made.add(agentId);
                    tx.saveMember(teamId, agentId, planned.role(), planned.slot().equals("lead"));
                }
                // Skills und Routinen ebenfalls in dieser Transaktion anlegen.
                TeamResult result = new TeamResult(teamId, List.copyOf(made),
                        List.of(), List.of(), new CreationId(java.util.UUID.randomUUID().toString()));
                tx.saveCreation(new TeamCreation(result.creationId(), teamId, preview.sha256(),
                        result, "pending", clock.now().plus(24, java.time.temporal.ChronoUnit.HOURS)));
                agentsDone[0] = true;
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

**Wichtig:** Agenten werden über einen externen Port angelegt. Deshalb ist die DB-Transaktion allein nicht atomar über alles. Die `team_creation`-Zeile ist zuerst `pending`; nach Erfolg wird sie `applied`. Ein Startup-Reconciler (§11.7) entfernt `pending`-Reste oder vervollständigt sie.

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
            if (agents.hasNewWork(agent)) {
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

**Ergebnis:** Undo löscht keine Konversation. Es entfernt nur unbeschäftigte Agenten, archiviert Team und Sessions und lässt Historie prüfbar.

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

// additiver Konstruktor (bestehende delegieren mit null/List.of())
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
// WorkflowExecutor.run: runId durchreichen
DefaultNodeDispatcher dispatcher = new DefaultNodeDispatcher(
        engine, store, mcpManager, agentStore, principal,
        session.value(), defaultContextTask, catalog, runId, nodeContributors)
        .withMaxNodeRepetitions(maxNodeRepetitions);
```

`WorkflowStepProviderImpl` ruft weiter `dispatcher.dispatch(node, def, ctx, input)` auf; die Signatur bleibt gleich.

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

### 10.7 Contributor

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

**Kein ServiceLoader-Eintrag für `TeamNodeContributor` in v2.** Die Klasse hat keinen No-Arg-Konstruktor; ein Eintrag in `META-INF/services` würde beim Start mit `ServiceConfigurationError` scheitern. Für den Standalone-Runner gilt: keine Team-Nodes. Für einen späteren Standalone-Betrieb wäre ein `TeamRuntimeProvider`-SPI mit No-Arg-Konstruktor nötig – ausdrücklich außerhalb dieses Plans.

### 10.8 Katalog-Merge und Startup-Reihenfolge

`WorkflowRecovery` ist ein `StartupEvent`-Observer (`WorkflowRecovery.java:67`) und installiert dort den Katalog (`:107`). Ein `@PostConstruct`-Installer ist nicht geordnet. v2 nutzt deshalb einen priorisierten Observer:

```java
@ApplicationScoped
public class TeamNodeCatalogInstaller {

    @Inject NodeTypeCatalogService catalogs;
    @Inject TeamFacade team;
    @Inject TeamNodeProvider provider;

    void onStart(@Observes @jakarta.annotation.Priority(100) StartupEvent event) {
        if (!enabled()) return;
        catalogs.merge(TeamNodeDescriptors.registry());
        provider.set(List.of(new TeamNodeContributor(team)));
    }

    private boolean enabled() {
        return io.smallrye.config.SmallRyeConfigProviderResolver.instance()
                .getConfig().getOptionalValue("qoc.team.enabled", Boolean.class).orElse(false);
    }
}
```

Alternativ kann `NodeTypeCatalogService.current()` den Team-Katalog lazy mergen. v2 bevorzugt den priorisierten Observer, weil er die Abhängigkeit sichtbar lässt.

```java
// NodeTypeCatalogService – additive Methode
public synchronized void merge(NodeRegistry extra) {
    if (extra == null || extra.size() == 0) return;
    NodeTypeCatalog next = new NodeTypeCatalog(current().registry().mergedWith(extra, true));
    current = next;
    GraphCompiler.useNodeCatalog(next);
}
```

```java
// knownHandlers: Cache entfernen oder invalidieren
public void invalidateHandlers() { knownHandlers = null; }

private Set<String> knownHandlers() {
    if (knownHandlers == null) {
        knownHandlers = DefaultNodeDispatcher.knownHandlerTypes(teamNodes.get());
    }
    return knownHandlers;
}
```

`TeamNodeProvider.set(...)` ruft `catalogs.invalidateHandlers()` auf. Andernfalls meldet der nächste Reload Team-Handler als fehlend.

---

## 11. Quarkus-Integration

### 11.1 Maven

`qoc-team` ist ein eigenes Top-Level-Modul:

```xml
<!-- pom.xml -->
<modules>
  ...
  <module>workflow-runner</module>
  <module>qoc-team</module>
  <module>quarkus</module>
  ...
</modules>
```

Nur im Quarkus-Profil:

```xml
<!-- quarkus/pom.xml, Profil addons-full (oder ein neues team-Profil) -->
<dependency>
  <groupId>de.augmentia.qoc</groupId>
  <artifactId>qoc-team</artifactId>
  <version>${project.version}</version>
</dependency>
```

`engine-all` bleibt unverändert: Es ist ein Aggregat aus `engine` + `engine-addon-*`; `qoc-team` ist kein Engine-Addon und würde `workflow-runner` in Engine-Consumer ziehen.

`native-core` enthält `qoc-team` nicht.

### 11.2 CDI-Produzenten

```java
package de.augmentia.oc.engine.http.team;

import de.augmentia.qoc.team.adapter.JdbcTeamStore;
import de.augmentia.qoc.team.api.TeamFacade;
import de.augmentia.qoc.team.app.DefaultTeamFacade;
import de.augmentia.qoc.team.port.*;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import javax.sql.DataSource;

@ApplicationScoped
public class TeamBeans {

    @Inject DataSource dataSource;
    @Inject Engine engine;
    @Inject TeamEventSink events;

    @Produces @ApplicationScoped
    public TeamStore teamStore() { return new JdbcTeamStore(dataSource); }

    @Produces @ApplicationScoped
    public AgentDirectory agentDirectory() { return new EngineAgentDirectory(engine); }

    @Produces @ApplicationScoped
    public SessionGateway sessionGateway() { return new EngineSessionGateway(engine); }

    @Produces @ApplicationScoped
    public MessageDirectory messageDirectory() { return new EngineMessageDirectory(engine); }

    @Produces @ApplicationScoped
    public TeamFacade teamFacade(TeamStore store, AgentDirectory agents,
                                 SessionGateway sessions, MessageDirectory messages,
                                 TeamEventSink events) {
        return new DefaultTeamFacade(store, agents, sessions, messages, events);
    }
}
```

### 11.3 Konkrete Adapter (Auszug)

```java
// AgentDirectory: nutzt den vorhandenen AgentStore und die Engine-Rechte
public final class EngineAgentDirectory implements AgentDirectory {

    private final AgentStorePort store;
    private final AgentCatalogue catalogue;
    private final Engine engine;

    @Override
    public AgentId create(NewAgent spec, Principal principal) {
        List<String> allowed = clampToCaller(spec.allowedTools(), principal);
        EngineConfig.AgentConfig cfg = new EngineConfig.AgentConfig(
                spec.name(), spec.persona(), false, "subagent", spec.model(), 0,
                allowed, List.of(), List.of(), List.of(), List.of());
        catalogue.define(spec.name(), cfg, null);
        return catalogue.resolve(spec.name());
    }

    @Override
    public boolean remove(AgentId id, Principal principal) {
        String name = catalogue.nameOf(id);
        if (name == null || !principal.roles().contains("admin")) return false;
        catalogue.remove(name);
        return true;
    }

    @Override
    public boolean hasNewWork(AgentId id) {
        return engine.hasTurnsSince(id, java.time.Instant.EPOCH); // Host-Methode, siehe unten
    }

    private List<String> clampToCaller(List<String> wanted, Principal principal) {
        Set<String> mine = engine.toolsOf(principal);
        return wanted.stream().filter(mine::contains).toList();
    }
}
```

**Nicht behauptet:** `Engine.hasTurnsSince`/`Engine.toolsOf` existieren heute nicht. Sie sind kleine Host-Methoden, die in S1 ergänzt werden (Engine liest Session-/Agent-Daten). Der Plan markiert sie ausdrücklich als neu.

```java
// SessionGateway: nutzt die vorhandenen Engine-Methoden
public final class EngineSessionGateway implements SessionGateway {

    private final Engine engine;

    @Override
    public SessionResult run(AgentId agent, String prompt, SessionOptions options, Principal principal) {
        SessionId session = engine.createSession(agent.value(), principal.id(),
                "workspace", false, principal.roles());
        Engine.PromptResult result = engine.prompt(session, prompt, de.augmentia.oc.engine.core.model.Option.none());
        return new SessionResult(result.text(), session, result.inputTokens(), result.outputTokens());
    }

    @Override
    public SessionResult runChild(SessionId parent, AgentId child, String prompt,
                                  SessionOptions options, Principal principal) {
        var result = engine.runSubagent(parent, child.value(), prompt, 0, principal);
        return new SessionResult(result.text(), result.childSession(),
                result.usage().input(), result.usage().output());
    }
}
```

### 11.4 Team-Chat-Port (kein stiller Fallback)

```java
public interface TeamChatPort {
    boolean handles(SessionId session);
    /** Wirft {@link de.augmentia.qoc.team.api.TeamError}, nie ein leeres Optional. */
    TeamChatResult prompt(SessionId session, String text, Principal principal);
}

public record TeamChatResult(String text, String finish, long inputTokens, long outputTokens) {}
```

```java
@ApplicationScoped
public class QocTeamChatPort implements TeamChatPort {

    @Inject TeamFacade team;

    @Override
    public boolean handles(SessionId session) {
        return team.sessionOf(session).isPresent();
    }

    @Override
    public TeamChatResult prompt(SessionId session, String text, Principal principal) {
        TeamId teamId = team.sessionOf(session)
                .orElseThrow(() -> new TeamError.NotFound("team session"))
                .teamId();
        CollaborationHint hint = team.route(teamId, text, principal);
        TeamAnswer answer = switch (hint.kind()) {
            case DIRECT -> team.answerDirect(teamId, text, principal);
            case DISCUSS -> team.discuss(teamId, text, principal);
            case DELEGATE -> team.delegate(teamId, text, principal);
        };
        return new TeamChatResult(answer.text(), "stop", answer.inputTokens(), answer.outputTokens());
    }
}
```

Integration in `SessionResource.prompt` – nach den bestehenden Guards, vor dem Legacy-Pfad:

```java
@Inject jakarta.enterprise.inject.Instance<TeamChatPort> teamChat;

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

`TeamErrors.http` ist ein kleiner Mapper im Quarkus-Adapter, keine Team-Domänenlogik:

```java
public final class TeamErrors {
    public static Response http(TeamError e) {
        return switch (e) {
            case TeamError.NotFound n -> Response.status(404)
                    .entity(Map.of("_tag", "NotFound", "message", n.getMessage())).build();
            case TeamError.Forbidden f -> Response.status(403)
                    .entity(Map.of("_tag", "Forbidden", "message", f.getMessage())).build();
            case TeamError.Conflict c -> Response.status(409)
                    .entity(Map.of("_tag", "Conflict", "message", c.getMessage())).build();
            case TeamError.Invalid i -> Response.status(400)
                    .entity(Map.of("_tag", "InvalidRequestError", "message", i.getMessage())).build();
            case TeamError.PolicyDenied p -> Response.status(422)
                    .entity(Map.of("_tag", "PolicyRejected", "message", p.getMessage())).build();
            case TeamError.Disabled d -> Response.status(409)
                    .entity(Map.of("_tag", "TeamDisabled", "code", "team_disabled", "message", d.getMessage())).build();
        };
    }
}
```

`SessionAccessGuard` bekommt nur eine additive Methode:

```java
public de.augmentia.oc.engine.core.model.Principal currentPrincipal() {
    var p = principalContext == null ? null : principalContext.get();
    return p == null ? de.augmentia.oc.engine.core.model.Principal.anonymous() : p;
}
```

### 11.5 HTTP-Ressource (vollständig)

```java
@Path("/api/teams")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TeamResource {

    @Inject TeamFacade team;
    @Inject SessionAccessGuard accessGuard;

    @GET
    public Response list(@QueryParam("project") String project) {
        try { return Response.ok(team.list(ProjectId.parse(project), accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @GET @Path("/{id}")
    public Response get(@PathParam("id") String id) {
        try {
            return team.find(new TeamId(id), accessGuard.currentPrincipal())
                    .map(v -> Response.ok(v).build())
                    .orElseGet(() -> Response.status(404).build());
        } catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/preview")
    public Response preview(TeamSpec spec) {
        try { return Response.ok(team.preview(spec, accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/apply")
    public Response apply(ApplyRequest body) {
        try {
            return Response.ok(team.apply(body.spec(), new IdempotencyKey(body.idempotencyKey()),
                    accessGuard.currentPrincipal())).build();
        } catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/creations/{id}/undo")
    public Response undo(@PathParam("id") String id) {
        try { return Response.ok(team.undo(new CreationId(id), accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/route")
    public Response route(@PathParam("id") String id, PromptBody body) {
        try { return Response.ok(team.route(new TeamId(id), body.prompt(), accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/discuss")
    public Response discuss(@PathParam("id") String id, PromptBody body) {
        try { return Response.ok(team.discuss(new TeamId(id), body.prompt(), accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/delegate")
    public Response delegate(@PathParam("id") String id, PromptBody body) {
        try { return Response.ok(team.delegate(new TeamId(id), body.prompt(), accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/{id}/hires")
    public Response proposeHire(@PathParam("id") String id, HireProposal body) {
        try { return Response.ok(team.proposeHire(new TeamId(id), body, accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/hires/{id}/accept")
    public Response acceptHire(@PathParam("id") String id) {
        try { return Response.ok(team.decideHire(new HireId(id), true, accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    @POST @Path("/hires/{id}/deny")
    public Response denyHire(@PathParam("id") String id) {
        try { return Response.ok(team.decideHire(new HireId(id), false, accessGuard.currentPrincipal())).build(); }
        catch (TeamError e) { return TeamErrors.http(e); }
    }

    public record ApplyRequest(TeamSpec spec, String idempotencyKey) {}
    public record PromptBody(String prompt) {}
}
```

### 11.6 Tools

```java
@ApplicationScoped
public class TeamToolContributor implements QuarkusToolContributor {

    @Inject TeamFacade team;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        registry.register(TeamTools.list(team, context));
        registry.register(TeamTools.get(team, context));
        registry.register(TeamTools.route(team, context));
        registry.register(TeamTools.proposeHire(team, context));
        // team_create bleibt bewusst draußen: Owner-/Policy-Entscheidung über HTTP.
    }
}
```

Jede Tool-Definition zieht den `Principal` aus dem `ToolContext`/`QuarkusToolContext`, nie aus Tool-Argumenten.

### 11.7 Startup und Reconciler

- `DatabaseMigration` (bestehend) läuft zuerst.
- `TeamNodeCatalogInstaller` mit `@Priority(100)`.
- `WorkflowRecovery` (bestehend, ohne Priorität) danach.
- Ein `TeamReconciler` (neu) prüft `team_creation.status='pending'`:
  - Sind alle Agenten da? → `applied`.
  - Fehlen Agenten? → entfernen und `failed`.

```java
@ApplicationScoped
public class TeamReconciler {
    @Inject TeamStore store;
    @Inject AgentDirectory agents;
    @Inject Clock clock;

    void onStart(@Observes @Priority(200) StartupEvent event) {
        store.inTransaction(tx -> {
            for (TeamCreation c : tx.pendingCreations()) {
                boolean complete = c.result().createdAgentIds().stream()
                        .allMatch(id -> agents.find(id).isPresent());
                tx.markCreation(c.id(), complete ? "applied" : "failed");
            }
            return null;
        });
    }
}
```

### 11.8 Konfiguration

```properties
# quarkus/src/main/resources/application.properties
qoc.team.enabled=false
qoc.team.routing.default=auto
qoc.team.discuss.max-turns=5
qoc.team.delegation.max-per-request=64
qoc.team.hiring.mode=ask
qoc.team.hiring.auto-cap-per-day=3
```

Owner-Änderungen kommen über die Personen-HTTP-Routen, nicht aus dem Workspace.

### 11.9 Native Image

`qoc-team` braucht:

- Reflection für die REST-DTOs (Records): Konstruktoren, Felder, Methoden,
- Reflection für Jackson (falls die DTOs über Jackson laufen),
- die Flyway-Ressourcen (bei Option A bereits durch `db/**` abgedeckt),
- keine dynamischen Klassen.

```json
[
  {
    "name": "de.augmentia.qoc.team.api.TeamSpec",
    "allDeclaredConstructors": true,
    "allDeclaredFields": true,
    "allDeclaredMethods": true
  },
  {
    "name": "de.augmentia.qoc.team.api.TeamPreview",
    "allDeclaredConstructors": true,
    "allDeclaredFields": true,
    "allDeclaredMethods": true
  }
]
```

`quarkus.native.resources.includes` enthält bereits `db/**` und `META-INF/services/**`; bei Option A sind keine weiteren Ressourcen nötig.

### 11.10 Idee: ausgelagertes Quarkus-Extension-Modul (`qoc-team-quarkus`)

**Frage:** Lässt sich die Quarkus-Schicht unverändert lassen, indem die Team-Features als eigenes Quarkus-Extension-JAR statt als Änderungen im `quarkus`-Modul implementiert werden?

**Kurzantwort:** Ja für den Quarkus-**Java-Code**, wenn die Extension von Quarkus indexiert wird. Zwei Nahtstellen bleiben: der Workflow-Actor/Run-ID und der Katalog-Reload. Ein „Wrapper-Modul um Quarkus“ ist ohne Prototyp kein unterstütztes Muster.

#### Was eine Extension ohne Quarkus-Java-Änderung kann

| Feature | Weg | Beleg im QOC-Code |
|---|---|---|
| CDI-Beans | `@ApplicationScoped` im indexierten Extension-JAR | Quarkus-Discovery über `beans.xml`/Jandex |
| HTTP-Routen | `@Path`-Ressource im Extension-JAR | RESTEasy Reactive scannt den Index |
| Chat-Interception | `ContainerRequestFilter` | `BasicAuthFilter`, `TrustedProxyFilter` existieren bereits |
| Startup-Hooks | `@Observes StartupEvent` mit `@Priority` | `WorkflowRecovery.java:67`, `DatabaseMigration.java:34` |
| Tools | `QuarkusToolContributor` | `Engine.java:521`, `:1100` |
| Katalog-Merge (bis Reload) | `GraphCompiler.useNodeCatalog(...)` | `GraphCompiler.java:111` |
| Migrationen | eigener Flyway-Aufruf auf injizierter `DataSource` | `DatabaseMigration.java:39-63` |
| Konfig-Defaults | `META-INF/microprofile-config.properties` | SmallRye Config liest alle JARs |
| Native-Reflection | eigenes `META-INF/native-image` | `META-INF/services/**` und `db/**` sind bereits included |

**Voraussetzung:** Das Extension-JAR braucht `META-INF/beans.xml` (leer reicht) oder einen Jandex-Index. Ohne eines davon indexiert Quarkus die Dependency nicht, und weder CDI-Beans noch `@Path`-Ressourcen werden entdeckt. Im Repo existiert heute **keine** `beans.xml`; die Extension bringt sie selbst mit.

#### Chat-Interception per Filter

```java
@Provider
@Priority(Priorities.AUTHORIZATION)
public class TeamChatFilter implements ContainerRequestFilter {

    private static final java.util.regex.Pattern PROMPT =
            java.util.regex.Pattern.compile("session/([^/]+)/prompt");

    @Inject TeamChatPort team;
    @Inject PrincipalContext principal;
    @Inject ObjectMapper mapper;

    @Override
    public void filter(ContainerRequestContext request) throws IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) return;
        var match = PROMPT.matcher(request.getUriInfo().getPath());
        if (!match.find()) return;
        SessionId session = SessionId.parse(match.group(1));
        if (!team.handles(session)) return; // Body bleibt unangetastet

        byte[] body = request.getEntityStream().readAllBytes();
        PromptRequest prompt = mapper.readValue(body, PromptRequest.class);
        try {
            TeamChatResult result = team.prompt(session, prompt.text(), principal.get());
            request.abortWith(Response.ok(Map.of(
                    "text", result.text(),
                    "finish", result.finish(),
                    "inputTokens", result.inputTokens(),
                    "outputTokens", result.outputTokens())).build());
        } catch (TeamError e) {
            request.abortWith(TeamErrors.http(e));
        }
    }
}
```

**Risiko:** Der Filter dupliziert Guards und Response-Mapping der Ressource. `PromptResponses` ist package-private (`PromptResponses.java:19`), der Filter läge in einem anderen Paket und müsste das Mapping nachbauen. Eine kleine Änderung in `SessionResource.prompt` bleibt wartbarer. Der Filter ist die „keine Quarkus-Änderung“-Variante, nicht die robustere.

#### Workflow-Node ohne Runner-Änderung

| Teil | Möglich? | Warum |
|---|---|---|
| Handler registrieren | ja | `NodeContributor` per ServiceLoader (`DefaultNodeDispatcher.java:176ff`) |
| Descriptor bereitstellen | ja, bis Reload | `NodeTypeCatalogService.reload` ersetzt den Katalog (`:93`) |
| Principal erhalten | **nein** | `NodeHandler` bekommt keinen; `WorkflowContext` hat keinen Principal |
| Run-ID erhalten | **nein** | `runId` ist im `WorkflowExecutor` vorhanden (`:552`), wird aber nicht an den Dispatcher gegeben (`:561-563`) |
| Idempotenz garantieren | nur schwach | `startedAtMillis` + Node-ID ist journaliert, aber kein Principal |

**Zero-Change-Alternative:** Workflows rufen die Team-HTTP-API über den vorhandenen `rest_call`-Node auf. Dann gibt es keinen typisierten Team-Node und keine Pause-/Approval-Integration, aber auch keine Änderung am Workflow-Runner.

#### Katalog-Reload

Ein Extension-Merge hält nur bis zum nächsten Reload. Workarounds:

1. Team-Descriptors als YAML-Fragment unter `<factory-data>/registries/node_types/team.yaml` ablegen (jeder Load findet sie; die Extension schreibt in Owner-Konfiguration).
2. Nach Team-Änderungen neu starten.
3. Team-Nodes als `rest_call`-Presets (Daten, keine neuen Handler).
4. Kleinste saubere Lösung: `merge`-Methode in `NodeTypeCatalogService` ergänzen.

#### Vier Wege im Vergleich

| Option | Quarkus-Java ändern | Sonstige Änderungen | Verbleibende Seams | Bewertung |
|---|---|---|---|---|
| **A – In-Process-Extension** `qoc-team-quarkus` + Profil-Dependency | **0** | `quarkus/pom.xml`, neues Modul, 1 kleines Workflow-Runner-Paket | Katalog-Reload, Filter-Duplikation | **Empfohlen** |
| **B – Extension strikt ohne fremde Änderungen** | 0 | nur `quarkus/pom.xml` | System-Prinzipal im Node, Katalog-Reload, Filter dupliziert Prompt-Logik | Möglich, aber schwächer |
| **C – Team-Sidecar/Gateway** | 0 | neuer Dienst, Auth, Deployment, Frontend; Workflow via `rest_call` | zweite Auth-/State-Grenze, kein typisierter Node | **Echte Null-Änderung**, mehr Betrieb |
| **D – Wrapper-Modul um `quarkus`** | 0 | neues App-Modul, das `quarkus` einpackt | Quarkus-App als Dependency ist nicht das unterstützte Modell; unverifiziert | **Nicht empfehlen ohne Prototyp** |

#### Ist „Wrapper um Quarkus“ möglich?

`quarkus` ist eine Quarkus-Applikation mit `quarkus-maven-plugin` (`quarkus/pom.xml:413-423`), kein Bibliotheks-JAR. Ein neues Modul, das `quarkus` als Dependency einpackt, müsste:

- die App-Klassen und Ressourcen erben,
- eine eigene `application.properties` mitbringen (Dependency-Properties werden nicht gelesen),
- mit doppelten `META-INF`-/Index-Einträgen umgehen,
- Dev-Mode und Native-Build bestehen.

Das ist weder dokumentiert noch im Repo erprobt. Wenn ein separates Artefakt gewünscht ist, ist ein **Assembly-Modul** (Kopie der App-Konfiguration plus Extension) ehrlicher als ein App-Wrapper. Vor jeder Entscheidung: ein Prototyp mit `mvn package` und einem Smoke-Test.

#### Empfohlene Struktur, falls die Idee umgesetzt wird

```text
qoc-team/                 Domäne, Ports, API (kein Quarkus)
qoc-team-quarkus/         Extension: HTTP, CDI, Tools, Filter, Migration
quarkus/                  Java-Code unverändert
quarkus/pom.xml           team-Profil: qoc-team-quarkus als Dependency
workflow-runner/          optional: generisches NodeCallContext
```

#### Akzeptanzkriterien für die Extension-Idee

- `mvn -Pteam verify` baut mit Extension; `quarkus/src/main/java` bleibt unverändert.
- Ohne Extension im Classpath: keine Team-Beans, -Routen, -Filter, -Nodes.
- Mit Extension, `qoc.team.enabled=false`: keine Team-Wirkung.
- Team-Chat funktioniert über Filter **oder** eine explizite Route.
- Ein Workflow mit Team-Nodes läuft über `rest_call` **oder** wird klar abgelehnt.
- Native-Build mit Extension (beans.xml/Jandex, Reflection-Config) ist getestet.
- `node docs/tools/check-docs.mjs` bleibt grün.

**Entscheidung im Dokument:** Option A ist die Zielrichtung. Option C ist die einzige echte Null-Änderung, kostet aber einen zweiten Dienst. Option D bleibt eine zu prüfende Idee, keine Zusage.

---

## 12. Chat und Workflow ohne Team

### 12.1 Chat-Matrix

| Situation | Verhalten |
|---|---|
| Kein `qoc-team` im Build | bestehender Chat-Pfad (`PromptResponses.run`); keine Team-Abfrage |
| Modul da, `qoc.team.enabled=false` | bestehender Chat-Pfad; `TeamChatPort` nicht registriert |
| Modul + Flag, Session ohne `team_session`-Zeile | bestehender Chat-Pfad |
| Modul + Flag, Team-Session | `TeamChatPort` → `TeamFacade` |
| Team-Session, Modul da, Flag aus | `409 team_disabled` (der Guard erkennt die `team_session`-Zeile) |
| Team-Session, Modul nicht da | Normale Session, kein Team-Guard; Team-Routen fehlen → `404` |

### 12.2 Workflow-Matrix

| Workflow-Inhalt | Ohne Modul | Mit Modul, Flag aus | Mit Modul, Flag an |
|---|---|---|---|
| Nur Built-ins | läuft | läuft | läuft |
| Built-in + `team_*` | `UNKNOWN_NODE_TYPE` beim Validieren | `UNKNOWN_NODE_TYPE` | `team_*` über `TeamFacade` |
| Nur `team_*` | Validierungsfehler | Validierungsfehler | läuft mit Team/Policy |

**Kein Silent-Skip.** Ein Team-Workflow wird ohne Team-Modul klar abgelehnt.

---

## 13. Sicherheit und Autorisierung

1. **Projekt-/Team-Zugehörigkeit** wird bei jeder Fassadenmethode geprüft.
2. **Rollen:** Owner/Admin für `apply`, `undo`, `proposeHire`-Policy, `decideHire`; Viewer darf lesen und höchstens eigene Prompts ausführen.
3. **Agenten-Sichtbarkeit:** `AgentDirectory.mayUse(agent, principal, project)`.
4. **Capability-Intersection:** neue Agenten und Delegationen erhalten höchstens die Tools/Rechte des Aufrufers.
5. **Pack-Verbot:** Autoritätsfelder werden abgelehnt; Workspace ist nur ein Hinweis.
6. **Kein Client-Plan:** `apply` plant serverseitig neu; `discuss/delegate` bekommen nur Hinweise.
7. **Kein stiller Fallback:** Team-Session ohne Port/Flag ist ein expliziter Fehler.
8. **Kein globaler AgentCreate-Default:** `agent_create` darf keine `*`-Rechte erzeugen; siehe Kandidaten-Dokument.
9. **Audit:** jede Änderung emittiert ein `TeamEventSink`-Event mit Principal, Team, Aktion, Ergebnis.
10. **Session-Ownership:** `SessionAccessGuard.requireAccess` läuft vor dem Team-Port.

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
        // 1. Laya/DecisionModel, wenn verfügbar
        Optional<DecisionModel.Selection> laya = decisionModel.choose(prompt, roster);
        if (laya.isPresent()) {
            DecisionModel.Selection s = laya.get();
            return new CollaborationHint(s.kind(), s.speakers(), "picked by the team router");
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

    while (!queue.isEmpty() && turns < DiscussionLimits.MAX_TURNS) {
        AgentId speaker = queue.removeFirst();
        if (spoke.getOrDefault(speaker, 0) >= DiscussionLimits.MAX_TURNS_PER_AGENT) continue;
        turns++;
        String reply = sessions.run(speaker, discussionPrompt(prompt, speaker), options(turns), principal).text();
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
        if (w.lastStatuses(specialist, DelegationLimits.FAILURE_STREAK).stream()
                .allMatch("failed"::equals)) {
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
                    if (!messages.isPersonMessage(MessageId.parse(id), project)) {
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
| T-05 | `TeamUndoTest` | Undo entfernt nur Erzeugtes, archiviert Team/Session, fremde Änderungen bleiben |
| T-06 | `TeamSessionTest` | `sessionOf` findet die Session; nach Undo ist sie archiviert, nicht gelöscht |
| T-07 | `TeamRouterTest` | einfach → DIRECT; komplex → DISCUSS; Team-Policy respektiert; nie „alle“ |
| T-08 | `TeamDiscussionTest` | max. 5 Turns, max. 2 pro Agent, `[PASS]`, `[ASK_USER]`, Summary ab 2 Beitragenden |
| T-09 | `TeamDelegationTest` | Dedupe, Failure-Streak 3, Dependency-Ordnung, Relay-Schutz, Credit-only, Still-on-it, Budget-Pause |
| T-10 | `TeamHiringTest` | Evidence specialist/repeated, falsche Message-ID → Fehler, Policy ask/auto, Cap 3, Denial-Memory, Capability-Intersection |
| T-11 | `TeamNodeContributorTest` | Descriptors, Handler, unbekannter Node → `UNKNOWN_NODE_TYPE` |
| T-12 | `TeamNodeRetryTest` | gleiche `runId:nodeId` → kein zweites Team |
| T-13 | `TeamNodePolicyStatusTest` | Policy-Fehler → `GlobalStatus.POLICY_REJECTED`, nicht retryable |
| T-14 | `TeamStartupOrderTest` | Nach Restart wird ein pausierter Team-Workflow mit Team-Nodes korrekt validiert und resumed |
| T-15 | `TeamDisabledChatTest` | bestehende Chat-Tests unverändert; kein Team-Port; Team-Session → 409 |
| T-16 | `TeamWorkflowWithoutModuleTest` | Workflow mit `team_*` → Validierungsfehler |
| T-17 | `TeamForgedPlanTest` | Client kann keine Agenten/Tools/Sprecher über einen Plan einschleusen |
| T-18 | `TeamMigrationTest` | Option A: V100 läuft in JVM und Native; Option B (falls gewählt): eigene History, Flag aus → keine Tabellen |
| T-19 | `TeamArchitectureTest` | `engine`/`workflow-runner` importieren kein Team; Team-Core importiert kein Quarkus/JAX-RS |
| T-20 | `TeamSecretTest` | Prompt/Credential/LLM-Trace enthalten keine Secrets |

**Testregeln:** Ein neuer Sicherheitstest muss ohne den Fix scheitern. Keine festen Sleeps. `@Disabled` nur mit Eintrag und Grund. Postgres-Pfade laufen in Testcontainers, nicht nur in skipped Tests.

---

## 16. Umsetzungsschritte

| Schritt | Inhalt | Akzeptanz |
|---|---|---|
| **S0** | `qoc-team` als Maven-Modul, ArchUnit-Regeln, `qoc.team.enabled=false` | `mvn verify` grün, nichts wird geladen |
| **S1** | Domäne, `TeamStore`, `TeamTx`, JDBC/In-Memory, `team_session`, Migration (Option A) | CRUD-Tests in Memory und SQLite/Postgres; `engine` unverändert |
| **S2** | Pack-Validierung, Secret-Scan, `preview`, `apply`, Idempotenz, Undo mit Archivierung | T-01 bis T-06 grün |
| **S3** | `NodeCallContext`, `NodeHandler`-Overload, Dispatcher-`runId`+Contributors, `team_apply`, Startup-Reihenfolge | T-11 bis T-14 grün; ein Workflow legt ein Team an |
| **S4** | `TeamRouter`, `TeamDiscussion`, `team_discuss` | T-07/T-08 grün |
| **S5** | `TeamDelegationService`, Guards, `team_delegate`, Budget-Pause | T-09 grün |
| **S6** | `TeamHiringService`, Evidence, Policy, `team_hire`, `agent_create` absichern | T-10 grün; kein Agent kann mächtiger werden |
| **S7** | `TeamChatPort`, `TeamResource`, Tools, `SessionResource`-Integration | T-15, T-17, T-20 grün |
| **S8** | CI-Matrix, Native-Config, Docs, `doctor`/Health | Native-Core ohne Team, Addons-Full mit Team getestet |

**Reihenfolge-Begründung:** S1/S2 zuerst, weil ohne Persistenz und Plan-Validierung jede weitere Automatisierung unsicher ist. S3 früh, weil der Workflow-Node beweist, ob die Fassade wirklich host-neutral ist.

---

## 17. Risiken und offene Entscheidungen

| Risiko | Gegenmaßnahme |
|---|---|
| Team-Modul wird ein Mini-Monolith | eine Fassade, Ports, ArchUnit, keine direkten Engine-/DB-Zugriffe |
| Workflow-Runner wird teamabhängig | Contributor-Liste additiv; keine Team-Imports; `List.of()` als Default |
| Zwei Persistenzpfade (DB + JSON) | DB ist SSOT; Exporte nur nach Commit, atomar |
| Migration kollidiert oder läuft nicht | Option A (V100) als Default; Option B nur mit Native-Test |
| Startup-Reihenfolge bricht Recovery | priorisierter `StartupEvent`-Observer + T-14 |
| Team-Chat verhält sich still anders | `409 team_disabled` statt Silent-Fallback |
| `agent_create` bleibt Hintertür | S6: Capability-Intersection, `*` nur Admin |
| Agent-Erstellung außerhalb der DB-Tx | `pending`-Journal + Kompensation + Reconciler |
| Native Image scheitert | Reflection-Config, Option A, `native-core`-Test |

**Offene Entscheidungen:**

1. `qoc-team` im `addons-full`-Profil aktivieren oder ein eigenes `team`-Profil?
   - Empfehlung: eigenes Profil `team` plus `addons-full` optional, Default `qoc.team.enabled=false`.
2. Migration Option A oder B?
   - Empfehlung: Option A, bis Option B in Native bewiesen ist.
3. Dürfen Viewer Teams erstellen?
   - Empfehlung: nein; nur Owner/Admin.
4. Soll `team_apply` eine Approval-Karte haben?
   - Empfehlung: ja für Packs mit > 3 Agenten oder wenn Agenten global persistiert würden.
5. Soll `agent_create` bleiben oder durch `agent_propose` ersetzt werden?
   - Empfehlung: beides – `agent_propose` für Agenten, `agent_create` nur Admin/Owner mit Capability-Intersection.

---

## 18. Anhang A: Dateiplan

### Neue Dateien

```text
qoc-team/pom.xml
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamFacade.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamSpec.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamPreview.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamResult.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamCreation.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamPolicy.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/CollaborationHint.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamAnswer.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/HireProposal.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/HireDecision.java
qoc-team/src/main/java/de/augmentia/qoc/team/api/TeamError.java
qoc-team/src/main/java/de/augmentia/qoc/team/domain/Team.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/DefaultTeamFacade.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamProvisioner.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamRouter.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamDiscussion.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamDelegationService.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamHiringService.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamPackValidator.java
qoc-team/src/main/java/de/augmentia/qoc/team/app/SecretScan.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/TeamStore.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/TeamTx.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/AgentDirectory.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/SessionGateway.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/MessageDirectory.java
qoc-team/src/main/java/de/augmentia/qoc/team/port/TeamEventSink.java
qoc-team/src/main/java/de/augmentia/qoc/team/adapter/JdbcTeamStore.java
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeDescriptors.java
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeContributor.java
qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamApplyHandler.java
qoc-team/src/main/resources/db/migration-team/V100__team.sql
qoc-team/src/main/resources/db/migration-team-sqlite/V100__team.sql
qoc-team/src/main/resources/META-INF/native-image/de.augmentia.qoc/qoc-team/reflect-config.json
```

### Geänderte Dateien

```text
pom.xml                                                   (Modul qoc-team)
quarkus/pom.xml                                           (qoc-team nur im team/addons-full-Profil)
quarkus/src/main/resources/application.properties         (qoc.team.*, Default false)
quarkus/src/main/java/.../SessionResource.java             (TeamChatPort-Vorcheck)
quarkus/src/main/java/.../SessionAccessGuard.java          (currentPrincipal)
quarkus/src/main/java/.../NodeTypeCatalogService.java      (merge, Handler-Invalidierung)
quarkus/src/main/java/.../WorkflowResource.java            (RunID + TeamNodeProvider an Executor)
quarkus/src/main/java/.../WorkflowRecovery.java            (RunID + TeamNodeProvider an Executor)
workflow-runner/.../runner/NodeHandler.java                (Default-Overload)
workflow-runner/.../runner/NodeCallContext.java            (neu)
workflow-runner/.../runner/DefaultNodeDispatcher.java      (runId, Host-Contributors, NodeCallContext)
workflow-runner/.../runner/WorkflowExecutor.java           (runId + Contributors durchreichen)
```

### Nicht geänderte Kerne

```text
engine/src/main/java/.../QocEngine.java
engine/src/main/java/.../ContextBuilder.java
engine/src/main/java/.../runtime/tool/runtime/ToolRuntime.java
engine/src/main/java/.../core/eval/PermissionRules.java
workflow-runner/.../validation/GraphCompiler.java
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
| **Capability-Intersection** | Kind erhält höchstens die Tools/Rechte des Aufrufers. |
| **Owner-Control-Plane** | Nur Owner/Admin änderbare Konfiguration (Auth, Provider, MCP, Agenten, Permissions). |
| **Fail-closed** | Fehlt eine Sicherheitskomponente, wird abgelehnt statt unsicher ausgeführt. |

---

**Gesamturteil:** Die Modulgrenze ist durch den QOC-Code gedeckt (`engine` hat heute keinen Team-Begriff). v2 korrigiert die konkreten Entwurfsfehler aus v1 und hält die Kernaussage: **Teams sind ein optionales Modul, kein Querschnitt.** Chat und Workflow bleiben ohne Team-Logik ausführbar; ein Team-Workflow ohne Modul wird klar abgelehnt.
