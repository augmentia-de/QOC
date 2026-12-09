# qoc-team – Modulstruktur und Separierbarkeit (v3 / Variante 2)

> **Layout-Hinweis (2026-12-09):** Die Module liegen jetzt unter `team/api`
> (`qoc-team-api`), `team/impl` (`qoc-team`) und `team/quarkus`
> (`qoc-team-quarkus`). Pfade in diesem Dokument beziehen sich auf den Stand
> vor dem Move.
>
> **Status:** geplant / Design – noch kein Modulcode, keine `pom.xml`, keine Migration.
> **Basis:** `docs/plans/done/team/team-module-integration.md` (v3, Variante 2) und
> `/home/torsten/.opencode/plan/team-module-integration-entscheidungen.md` (E-T01…E-T12).
> **Zweck:** Modulgrenzen und die beabsichtigte Separierbarkeit des optionalen Team-Kontexts dokumentieren.
> Dieses Dokument beschreibt den Zielzustand; es ist keine Implementierungsanweisung.

Legende:
- **Default** = heutiger Stand ohne Team-Implementierung; `qoc-team-api` ist als kleine API immer vorhanden.
- **Team** = Zielzustand mit `qoc-team` und `qoc-team-quarkus` (Profil `team`, `qoc.team.enabled=true`).
- Durchgezogene Kante = Compile-Abhängigkeit. Gestrichelte Kante = optionale/profile-/runtime-abhängige Kante.

---

## 1. Default – Build-/Modulgraph

```mermaid
flowchart TD
    Q["quarkus<br/>Host"]
    A["qoc-team-api<br/>API · Ports · SPI"]
    E["engine"]
    W["workflow-runner"]
    U["workflow-runner-utils"]
    C["cli"]
    EA["engine-all<br/>(POM-Aggregator)"]

    Q --> A
    Q --> E
    Q --> W
    Q --> U

    A --> E

    Q -.->|"Profil addons-full<br/>(Default aktiv)"| A1["engine-addon-web"] & A2["engine-addon-worktree"] & A3["engine-addon-memory"] & A4["engine-addon-email"] & A5["engine-addon-guardrails"] & A6["engine-addon-undo"] & A7["engine-addon-decision"] & A8["engine-addon-provenance"] & A9["engine-addon-agent-authoring"]

    A1 & A2 & A3 & A4 & A5 & A6 & A7 & A8 & A9 --> E
    A2 --> A6

    W --> E
    U --> W

    EA --> E
    EA --> A1 & A2 & A3 & A4 & A5 & A6 & A7 & A8 & A9

    C -.->|"nur HTTP/SSE"| Q
```

Anmerkungen:
- `quarkus` hängt **immer** von `qoc-team-api` ab. Das Modul enthält nur Fassade, DTOs, Ports und `TeamChatPort`; keine Implementierung, kein Quarkus, kein JAX-RS, kein Jackson, kein `java.sql`.
- `quarkus` enthält API-only-Klassen (`TeamResource`, `TeamToolContributor`, Port-Implementierungen), die `qoc-team-api` importieren. Sie sind im Default-Build vorhanden, aber ohne Impl wirkungslos: Team-Routen liefern `404`, Tools werden nicht registriert.
- `engine-all` bleibt „Engine plus Addons“; `qoc-team-api` ist kein Engine-Addon und nicht enthalten.
- `cli` hat keine Compile-Abhängigkeit zu Engine/Runner; sie spricht nur HTTP.
- `workflow-runner-utils` hängt von `workflow-runner`; `engine-addon-worktree` zusätzlich von `engine-addon-undo`.
- `reactflow`, `tui`, `tests` sind keine Maven-Module.

---

## 2. Default – Laufzeit-Topologie

```mermaid
flowchart LR
    subgraph CL["Clients (nicht Maven)"]
        UI["reactflow UI"]
        TUI["tui (Bun)"]
        CLI["cli (Picocli)"]
    end

    Q["quarkus<br/>REST/SSE · Auth · Wiring"]
    A["qoc-team-api<br/>(inert)"]
    E["engine<br/>Sessions · Tools · Provider"]
    W["workflow-runner<br/>Graph · Nodes · Factory"]
    DB[("Postgres / SQLite / Memory")]
    FS[("Workspace-Dateien")]
    LLM["LLM-Provider<br/>(HTTP/SSE oder LangChain4j)"]
    EXT["MCP · A2A · SMTP/IMAP"]

    UI & TUI & CLI -->|"HTTP/SSE"| Q
    Q --> A
    Q --> E
    Q --> W
    W --> E
    E --> DB
    W --> DB
    E --> FS
    E --> LLM
    Q --> EXT
    W --> EXT
```

`qoc-team-api` hat im Default-Build keine aktive Rolle. Es gibt keine Team-Routen mit Verhalten, keine Team-Nodes und keine Team-Tools. Die API-Typen sind nur dann sichtbar, wenn die App sie für die spätere Extension kompiliert.

---

## 3. Team – Build-/Modulgraph (Delta)

```mermaid
flowchart TD
    Q["quarkus"]
    A["qoc-team-api<br/>API · Ports · SPI"]
    T["qoc-team<br/>Impl"]
    X["qoc-team-quarkus<br/>Extension"]
    E["engine"]
    W["workflow-runner"]
    EA["engine-all"]

    Q --> A
    Q -.->|"nur -Pteam"| X
    X --> T
    X --> A
    T --> A
    T --> E
    T --> W

    Q --> E
    Q --> W
    EA --> E
    W --> E
    EA -.->|"bewusst nicht enthalten"| T
```

Das Team-Modul bringt keine neuen Kanten in `engine` oder `workflow-runner`; beide bleiben teamfrei. Die Migration `V100__team.sql` liegt im `qoc-team`-JAR unter `db/migration` bzw. `db/migration-sqlite` (E-T02). `qoc-team-quarkus` ist eine Quarkus-Extension mit `META-INF/beans.xml`/Jandex.

---

## 4. Team – interne Modulstruktur

```mermaid
flowchart TD
    API["qoc-team-api<br/>api · port"]
    APP["qoc-team/app<br/>DefaultTeamFacade · TeamProvisioner<br/>TeamRouter · TeamDiscussion<br/>TeamDelegationService · TeamHiringService<br/>TeamPackValidator · SecretScan"]
    DOM["qoc-team/domain<br/>Team · TeamPack · Plan<br/>TeamDelegation · TeamHire"]
    STORE["qoc-team/store<br/>TeamStore · TeamTx<br/>TeamPackSource"]
    AD["qoc-team/adapter<br/>JdbcTeamStore · InMemoryTeamStore<br/>Classpath/FileTeamPackSource"]
    WF["qoc-team/workflow<br/>TeamNodeFactory · Descriptors · Handlers"]
    QX["qoc-team-quarkus<br/>TeamBeans · QocTeamChatPort<br/>TeamReconciler · TeamMigration · Node-Contributors"]
    QA["quarkus<br/>TeamResource · TeamTools · TeamErrors<br/>(API-only)"]
    DB[("DB")]
    SQL["resources/db/migration<br/>V100__team.sql"]

    APP --> API
    APP --> DOM
    APP --> STORE
    AD -.->|"implementiert"| API
    AD --> STORE
    STORE --> API
    STORE --> DOM
    WF --> API
    QA --> API
    QX --> API
    QX --> APP
    QX --> AD
    QX --> STORE
    QX --> WF
    AD --> DB
    SQL -.->|"Flyway"| DB
```

Schichtregeln (per ArchUnit zu prüfen):

| Von | Nach | Erlaubt? |
|---|---|---|
| `qoc-team-api` | `engine`-Core | ja |
| `qoc-team/app` | `qoc-team-api`, `qoc-team/store`, `domain`, `engine`-Core | ja |
| `qoc-team/adapter` | `qoc-team-api`, `qoc-team/store`, `domain` | ja |
| `qoc-team/workflow` | `qoc-team-api`, `workflow-runner`-SPI | ja |
| `qoc-team-quarkus` | `qoc-team-api`, `qoc-team`, `qoc-team/store`, Quarkus-APIs | ja |
| `qoc-team-quarkus` | `quarkus`-App (`de.augmentia.oc.engine.http..`) | **nein** |
| `quarkus` | `qoc-team-api`, generische SPIs | ja |
| `quarkus` | `qoc-team`, `qoc-team-quarkus` | **nein** |
| `engine` | `qoc-team*` | **nein** |
| `workflow-runner` | `qoc-team*` | **nein** |
| `qoc-team` (außer Adapter) | Quarkus, Jakarta, JAX-RS, `java.sql` | **nein** |

**Fabriken statt öffentlicher Implementierungen:** `qoc-team` exportiert nur `TeamFacadeFactory`, `TeamStoreFactory`, `TeamPackSourceFactory` und `TeamNodeFactory`. `DefaultTeamFacade`, `JdbcTeamStore`, `InMemoryTeamStore` und die Handler bleiben paketprivat. Die Domain-Records (`Team`, `TeamDelegation`, `TeamHire`, `TeamPack`) sind public, weil `TeamStore`/`TeamPackSource` sie zurückgeben; sie sind nicht Teil der API. Die Extension importiert die Fabriken, die Store-Ports und die API.

---

## 5. Team – Laufzeit-Topologie

```mermaid
flowchart LR
    UI["UI / CLI / TUI"] -->|"HTTP/SSE"| Q["quarkus"]
    Q --> E["engine"]
    Q --> W["workflow-runner"]

    Q -.->|"Instance<TeamChatPort><br/>nur qoc.team.enabled=true"| X["qoc-team-quarkus"]
    X --> T["qoc-team"]
    X --> P["App-Ports<br/>AgentDirectory · SessionGateway<br/>MessageDirectory"]

    T --> E
    T --> W
    T --> DB[("DB + V100-Tabellen")]
    E --> DB
    W --> DB
```

Zwei Pfade, eine Fassade:
- **Chat:** `SessionResource`-Vorcheck (E-T11) → `TeamChatPort` → `TeamFacade`.
- **Workflow:** `WorkflowResource`/`WorkflowRecovery` → `Instance<NodeContributor>` → `TeamNodeFactory` → `TeamFacade`.
- **Katalog:** `NodeTypeCatalogService` → `Instance<NodeRegistryContributor>` → `TeamNodeFactory.registry()`.
- **HTTP:** `TeamResource` (App, API-only) → `Instance<TeamFacade>` → Extension-Impl.

---

## 6. Build-Profile im Vergleich

```mermaid
flowchart LR
    B["Build"] --> D["default<br/>quarkus + addons-full<br/>+ qoc-team-api, ohne Impl"]
    B --> T["-Pteam<br/>+ qoc-team + qoc-team-quarkus"]
    B --> EO["-Pengine-only<br/>ohne workflow-runner/Team"]
    B --> NC["-Pnative-core<br/>engine, ohne Addons/Team-Impl"]
    B --> NS["-Pnative-standard<br/>+ Standard-Addons"]
    B --> NF["-Pnative-full<br/>+ alle Addons"]
    B --> NT["-Pnative-team<br/>erst mit S8"]
```

`-Pteam` ist mit Addon-/Native-Profilen kombinierbar, außer `engine-only` (kein `workflow-runner`). `qoc.team.enabled=false` bleibt der Laufzeit-Default.

---

## 7. Separierbarkeit

Die Separierbarkeit ist bewusst **modular, nicht mikroservice-artig**. `qoc-team-api`, `qoc-team` und `qoc-team-quarkus` laufen im selben Prozess und derselben Datenbank, aber mit klaren Grenzen, eigenem Profil und eigenen Tests.

### 7.1 Build-Separierbarkeit

**Mechanismus**
- `qoc-team-api` ist immer im `quarkus`-Build; es enthält keine Implementierung.
- `qoc-team` und `qoc-team-quarkus` werden nur über das Maven-/Quarkus-Profil `team` eingebunden.
- `quarkus` importiert in `src/main/java` nur `qoc-team-api` und generische SPIs; kein `qoc-team`/`qoc-team-quarkus`.
- `native-core`/`native-standard` bleiben ohne Team-Impl; `native-team` separat ab S8.

**Was das garantiert**
- Der Default-Build enthält API-Typen, aber keine Team-Implementierung, keine Team-Routen mit Verhalten, keine Team-Nodes und keine Team-Tools.
- Das ist per Dependency-Tree, `jdeps` und ArchUnit prüfbar (T-21).
- `qoc-team-quarkus` wird nur im `team`-Profil indexiert; `beans.xml`/Jandex ist Pflicht.

**Grenze**
- „Default-Build teamfrei“ bedeutet **frei von Team-Implementierung**, nicht frei von API-Typen. Die API ist klein und inert; ein byte-code-freier Default wäre nur mit einem weiteren generischen SPI-Modul und ohne API-only-Resource möglich.

### 7.2 Laufzeit-Separierbarkeit (Betriebsmodi)

| Modus | `qoc-team-api` | `qoc-team`/`qoc-team-quarkus` | Flag | Verhalten |
|---|---|---|---|---|
| A | ja | nein | – | exakt heutiger Chat-/Workflow-Pfad; Team-Routen 404; keine Team-Nodes/-Tools |
| B | ja | ja | `false` | Team-Routen 409; Chat/Workflow wie A; Migration kann inerte Tabellen anlegen |
| C | ja | ja | `true` | Team-Fassade vorhanden, wird aber nicht aufgerufen |
| D | ja | ja | `true` + Team-Kontext | Routing, Diskussion, Delegation, Hiring aktiv |

**Kein stiller Fallback:** Eine Team-Session mit Impl und Flag aus liefert `409 team_disabled`; ein Workflow mit `team_*`-Nodes ohne Impl oder bei Flag aus wird bei der Validierung abgelehnt. Ohne Impl bleibt eine Team-Session eine normale Session; die App kann die `team_session`-Zeile nicht interpretieren. Das ist dokumentiert und getestet (T-15).

**Grenze**
- Modus B ist schema-seitig nicht identisch zu Modus A: Option A legt `V100` auch bei Flag aus an (leer, inert). Das ist der Preis für Native-Sicherheit (E-T02).

### 7.3 Code-/Domänen-Separierbarkeit

**Mechanismus**
- `qoc-team-api` ist die öffentliche API/Ports/SPI-Schicht; `qoc-team` implementiert sie; `qoc-team-quarkus` verdrahtet Quarkus.
- Team-Logik liegt nicht in `Engine`, `ContextBuilder`, `QocEngine` oder der Kernlogik von `SessionResource`.
- Zwei dünne Adapter: Workflow-Node (`TeamNodeFactory`) und Quarkus (`qoc-team-quarkus`).
- `TeamFacade` ist die einzige Naht, die beide Adapter nutzen.

**Was das garantiert**
- Die Domäne ist ohne Quarkus, ohne HTTP und ohne echte DB testbar.
- Ein Host-Wechsel ändert nur die Extension, nicht die Fassade.
- `engine` und `workflow-runner` bleiben unabhängig von Team-Begriffen.

**Grenze**
- `qoc-team` nutzt die SPI von `engine` und `workflow-runner`; Änderungen an diesen SPI können Team brechen. Die Abhängigkeit ist bewusst einseitig (Team → Engine/Runner), nicht umgekehrt.
- Die App bleibt von `qoc-team-api` abhängig; das ist eine bewusste, kleine Kante.

### 7.4 Daten-Separierbarkeit

**Mechanismus**
- Eigene Tabellen (`team`, `team_session`, `team_hire`, `team_delegation`, `team_creation`, …) und eigene `TeamStore`-/`TeamTx`-Ports.
- Keine direkten Fremdzugriffe auf Engine-Tabellen; Zugriff nur über Ports (`AgentDirectory`, `SessionGateway`, `MessageDirectory`).
- Retention folgt der Session-Retention; Undo archiviert, löscht nicht sofort (E-T06).
- `TeamSession` wird über `openSession`/`attachSession` geschrieben; ohne diesen Pfad ist der Chat nicht erreichbar.

**Was das garantiert**
- Team-Daten können unabhängig exportiert, geprüft und gelöscht werden, solange die Ports das hergeben.
- Ein Team-Datenfehler muss nicht die Engine-Projektionen korrumpieren.
- Löschpfade sind an dieselbe Retention gekoppelt; keine unbegrenzte Aufbewahrung.

**Grenze**
- Gemeinsame DB und gemeinsame Flyway-History (Option A): keine physische Datentrennung, kein eigenes Schema.
- Wird das `qoc-team`-JAR nach angewendetem V100 entfernt, kann die Flyway-Validierung fehlschlagen. Das ist ein dokumentiertes Betriebsrisiko; Option B ist die Alternative.

### 7.5 Sicherheits-Separierbarkeit

**Mechanismus**
- Packs/Templates können keine Rechte, Tools, MCP-Server, Provider oder Approvals mitbringen; der Validator lehnt Autoritätsfelder ab.
- Capability-Intersection bei Hiring und Agent-Erzeugung (E-T05, E-T09): Tools, Permissions und Rollen werden gegen den Aufrufer geschnitten.
- Owner/Admin für schreibende Team-Operationen; Viewer nur lesen/eigene Prompts (E-T03).
- Team-Chat läuft durch `SessionAccessGuard`; `TeamFacade` prüft Team-/Projektzugehörigkeit.
- Approval für global persistierte Agenten oder > 3 Agenten (E-T04).
- Principal-Propagation: `EngineSessionGateway.run` nutzt `runPrompt(..., principal)`; `SessionAccessGuard.currentPrincipal` mappt Security- auf Engine-Principal.

**Was das garantiert**
- Ein Pack ist Daten, keine Rechtequelle.
- Team kann die bestehenden P0-Lücken (Agent-Store/MCP/Inline-Agenten) nicht auf einem neuen Pfad wieder öffnen, wenn E-T05/E-T09 umgesetzt sind.
- Persistente Agenten sind explizit (`persistAgents`), nicht ein Nebenprodukt.

**Grenze**
- Die Sicherheit hängt an der gemeinsamen Capability-Policy; solange WP-03/WP-04 aus Phase 4 nicht umgesetzt sind, bleibt die Team-Fassade ein zusätzlicher Aufrufer derselben Agent-Erzeugung.
- `AgentCatalogue.define` ist in-memory und keine Persistenz; `AgentStorePort` ist der SSOT für globale Agenten.

### 7.6 Test-Separierbarkeit

**Mechanismus**
- API-/Domänen-/Use-Case-Tests ohne Quarkus, HTTP, DB (In-Memory-Adapter).
- Contract-Tests für `TeamStore` gegen In-Memory, SQLite und Postgres.
- ArchUnit T-19/T-21: `engine`/`workflow-runner` importieren kein Team; `quarkus` importiert nur `qoc-team-api`; Team-Core importiert kein Quarkus/JAX-RS; `qoc-team-quarkus` importiert keine App-Klasse.
- T-15/T-16: Chat/Workflow ohne Impl bleiben unverändert; `team_*` ohne Impl ist ein Validierungsfehler.
- T-18/T-26: Migration in JVM und Native; Verhalten beim Entfernen des JARs.
- T-23/T-24/T-25: Session-Lebenszyklus, Agent-Identität/Persistenz, Principal-Propagation.

**Was das garantiert**
- Die Team-Domäne kann schnell und isoliert getestet werden.
- Die Abwesenheit der Team-Impl ist ein testbares Kriterium, kein Gefühl.

**Grenze**
- Die Quarkus-Integration bleibt ein `@QuarkusTest`; ein vollständiger Host-Start ist teuer und bleibt in der CI-Matrix.
- Die Extension-Indexierung (`beans.xml`/Jandex) muss explizit getestet werden (T-22).

### 7.7 Betriebliche Separierbarkeit

**Mechanismus**
- Team-Phase 1 ist Single-Instance (E-T07).
- Kein eigener Prozess, kein eigenes Deployment, kein eigener Port.
- Health/Doctor kann Team-Status melden, ohne den Kern zu beeinflussen.
- `qoc-team-api` ist immer vorhanden; die Impl/Extension ist im `team`-Profil sichtbar.

**Was das garantiert**
- Ein Team-Fehler kann (im Rahmen der gemeinsamen JVM) isoliert diagnostiziert werden.
- Kein zusätzlicher Betriebsgegenstand für Release 1.

**Grenze**
- Keine HA-/Multi-Instance-Zusage für Team; Live-Events/HITL bleiben prozesslokal, bis E-01 aus Phase 4 entschieden und umgesetzt ist.

---

## 8. Bewusste Grenzen der Separierbarkeit

1. **Kein Plugin, kein dynamisches Nachladen.** `qoc-team-quarkus` ist eine Compile-Zeit-Extension im `team`-Profil.
2. **API immer dabei.** `qoc-team-api` liegt auch im Default-Build; „teamfrei“ heißt frei von Implementierung, nicht frei von API-Typen.
3. **Gemeinsame DB, gemeinsame Flyway-History.** Option A liefert Native-Sicherheit, aber keine physische Trennung; die History-Entfernung ist ein Betriebsrisiko.
4. **Gemeinsamer Quarkus-Host.** Ohne Quarkus gibt es keine Team-HTTP-/Chat-Integration; der Workflow-Node-Adapter kann theoretisch standalone genutzt werden, ist aber nicht der primäre Pfad.
5. **SPI-Abhängigkeit.** Team hängt von `engine` und `workflow-runner`; die Richtung ist bewusst einseitig.
6. **Single-Instance.** Keine verteilte Team-Koordination in Phase 1.
7. **Sicherheitskopplung.** Die Team-Autorisierung ist nur so gut wie die gemeinsame Agent-Capability-Policy (E-T09).
8. **Keine App-Impl-Imports.** `quarkus` importiert nur `qoc-team-api`; die Extension importiert keine App-Klasse. Das ist per ArchUnit zu prüfen.

---

## 9. Prüfbare Kriterien (nach S0/S1)

| Kriterium | Prüfung |
|---|---|
| Default-Build ohne Team-Impl | `mvn -q -Pengine-only -pl quarkus -am package`; `jdeps`/Dependency-Tree ohne `qoc-team`/`qoc-team-quarkus` |
| API immer vorhanden | `quarkus` hat `qoc-team-api` im Default-Build; `TeamResource` liefert ohne Impl 404 |
| Team-Build nur im Profil | `mvn -q -Pteam -pl quarkus -am package`; `qoc-team`/`qoc-team-quarkus` im Klassenpfad |
| Keine verbotene Kante | ArchUnit T-19/T-21: `engine`/`workflow-runner` ↛ `qoc-team*`; `quarkus` ↛ `qoc-team`-Impl |
| Flag aus = keine Wirkung | Start mit `qoc.team.enabled=false`; Team-Routen 409; keine Team-Nodes/-Tools |
| Kein Silent-Fallback | Team-Session mit Impl/Flag aus → `409 team_disabled`; `team_*`-Workflow ohne Impl → Validierungsfehler |
| Migration | T-18 in JVM und Native; Tabellen existieren, sind bei Flag aus leer; Pfade `db/migration[-sqlite]` |
| Migrations-History | T-26: Verhalten beim Entfernen des `qoc-team`-JARs nach V100 dokumentiert/getestet |
| Team-Session | T-23: `openSession` schreibt `team_session`; `attachSession` prüft Ownership |
| Agent-Identität | T-24: `AgentId` → Name bei `runSubagent`; `persistAgents` überlebt Restart |
| Principal | T-25: `runPrompt(..., principal)`; `currentPrincipal`-Mapping; Resume-Rollen |
| Retention | Team-Daten folgen der Session-Retention; Undo archiviert |

---

## 10. Referenzen

- `docs/plans/done/team/team-module-integration.md` – Integrationsplan v3 (§3 Betriebsmodi, §4 ArchUnit, §7 Migration, §9 Provisioning, §10 Workflow, §11 Quarkus, §13 Sicherheit, §15 Testplan, §16 Schritte, §18 Dateiplan).
- `/home/torsten/.opencode/plan/team-module-integration-entscheidungen.md` – E-T01…E-T12.
- `docs/analysis2/02-security-daten-laufzeit.md` – P2-SEC-02/03, P2-DATA-03/05, C-15, C-23.
- `docs/analysis2/04-umsetzungsplan-priorisierung.md` – WP-03, WP-04, WP-12, WP-17, E-01.
