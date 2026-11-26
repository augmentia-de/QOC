# QOC Software Factory — Gesamtdokumentation (konsolidiert)

> **Generiert:** 2026-11-26 17:25 · **Quelle:** die 18 Einzeldateien in `docs/factory-spec/`
> **Regel:** Diese Datei ist ein Build-Artefakt. Änderungen immer in den Einzeldateien vornehmen und `python3 build-complete.py` erneut ausführen.

## Inhalt

- [00 — Einleitung, Index und Lesepfade](#00-einleitung-index-und-lesepfade)
- [01 — QOC Architektur: Module, Schichten, Regeln](#01-qoc-architektur-module-schichten-regeln)
- [02 — Session Engine: Sessions, Journal, Tools, Permissions](#02-session-engine-sessions-journal-tools-permissions)
- [03 — Workflow Engine: Definition, Executor, Kontext, Recovery](#03-workflow-engine-definition-executor-kontext-recovery)
- [04 — Factory & Begriffe: Einordnung, Namenssystem, Workflow-Familien](#04-factory-begriffe-einordnung-namenssystem-workflow-familien)
- [05 — Workflow-Übersicht: `wf_greenfield_01_14`](#05-workflow-bersicht-wf-greenfield-01-14)
- [06 — Agent-Definitionen: JSON-Format, Rollen, Tools, Guardrails](#06-agent-definitionen-json-format-rollen-tools-guardrails)
- [07 — Handoff-Formate (Envelope, Agent-, Contract-, Gate-Output)](#07-handoff-formate-envelope-agent-contract-gate-output)
- [08 — Deterministische Nodes: Katalog, Ein-/Ausgaben, Exit-Codes](#08-deterministische-nodes-katalog-ein-ausgaben-exit-codes)
- [09 — Error-Handling: Statusmodell, Fehlercodes, Budgets, Retries](#09-error-handling-statusmodell-fehlercodes-budgets-retries)
- [10 — Quality Gates: Policy, 6-Stufen-Kaskade, Fehlerklassen](#10-quality-gates-policy-6-stufen-kaskade-fehlerklassen)
- [11 — Architektur-Fitness-Tests (ArchUnit)](#11-architektur-fitness-tests-archunit)
- [12 — Execution-Flow: 22 Schritte End-to-End](#12-execution-flow-22-schritte-end-to-end)
- [13 — Subworkflows: `sub_test_authoring` und `sub_verification_cascade`](#13-subworkflows-sub-test-authoring-und-sub-verification-cascade)
- [14 — ContextAssembler & ExecutionPolicy](#14-contextassembler-executionpolicy)
- [15 — Konfiguration: `qoc-config/` und Fallback-Kette](#15-konfiguration-qoc-config-und-fallback-kette)
- [16 — Blocker-Recovery: Diagnose, Zielbild, Umsetzungsplan](#16-blocker-recovery-diagnose-zielbild-umsetzungsplan)
- [17 — Test-Infrastruktur: 7 Kern-Tests + 3 geplante](#17-test-infrastruktur-7-kern-tests-3-geplante)

## Empfohlene Lesepfade

| Zielgruppe | Reihenfolge |
|---|---|
| Neu im Projekt | 01 → 02 → 03 → 04 → 09 → 05 → 12 |
| Agent-Entwickler | 04 → 06 → 07 → 09 → 14 |
| Gate-/CI-Entwickler | 09 → 10 → 11 → 13 → 17 |
| Workflow-Editor | 03 → 05 → 08 → 12 |
| Betrieb/Debug | 09 → 15 → 16 → 17 |

---

## 00 — Einleitung, Index und Lesepfade

> **Status:** 2026-11-26 · Implementierungsstand dokumentiert (nicht Wunschdenken)
> **Geltung:** `qoc/` — Engine, Workflow-Runner, `qoc-config/`
> **Übergeordnet:** [`../factory.md`](../factory.md) (Gesamtdokument QOC + Factory)

### Zweck dieser Reihe

`../factory.md` gibt den Überblick. Diese Reihe zerlegt ihn in **17 prüfbare
Teil-Spezifikationen** — von der Architektur (01) bis zur Testinfrastruktur
(17). Jede Datei:

1. nennt ihre **Quelle der Wahrheit** (Code-Pfad oder Konfigurationsdatei),
2. trennt **„implementiert"** von **„geplant/spec"**,
3. listet **Ein-/Ausgaben, Statuswerte und Fehlercodes**,
4. verlinkt **Abhängigkeiten** (was man vorher lesen muss).

Grundsatz: Bei Widerspruch zwischen Prosa-Spec und Code gewinnt der Code;
Abweichungen werden in der jeweiligen Datei unter „Bekannte Abweichungen"
explizit ausgewiesen.

### Dateien

#### Teil A — QOC-Grundlagen (01–04)

| Nr. | Datei | Thema | Primärquelle |
|---|---|---|---|
| 01 | [01-architecture.md](01-architecture.md) | Module, Schichten, Architekturregeln, Storage-Linie | `pom.xml`, `engine/**` |
| 02 | [02-session-engine.md](02-session-engine.md) | Sessions, Journal, Tools, Permissions, Provider | `runtime/session|tool|permission` |
| 03 | [03-workflow-engine.md](03-workflow-engine.md) | Graph-Modell, Executor, Kontext, Recovery, UI | `workflow-runner/runner/**` |
| 04 | [04-factory-and-terms.md](04-factory-and-terms.md) | Einordnung, Namenssystem, Workflow-Familien | `qoc-config/registries`, `docs/factory/` |

#### Teil B — Factory im Detail (05–17)

| Nr. | Datei | Thema | Primärquelle |
|---|---|---|---|
| 05 | [05-workflow-overview.md](05-workflow-overview.md) | 31 Nodes, 54 Edges, 6 Phasen | `qoc-config/wf_greenfield_01_14.json` |
| 06 | [06-agent-definitions.md](06-agent-definitions.md) | Agent-JSON, Rollen, Tools, Guardrails | `qoc-config/agents/*.json` |
| 07 | [07-handoff-formats.md](07-handoff-formats.md) | Envelope + 4 Handoff-Typen | `qoc-config/schemas/*.json`, `factory/*` |
| 08 | [08-deterministic-nodes.md](08-deterministic-nodes.md) | Node-Katalog mit I/O und Exit-Codes | `factory/**`, Registries |
| 09 | [09-error-handling.md](09-error-handling.md) | 11 Status, 11 Fehlercodes, Budgets, Retries | `model/GlobalStatus.java`, `model/ErrorCode.java` |
| 10 | [10-quality-gates.md](10-quality-gates.md) | `factory-policy.yaml` und 6 Gates | `qoc-config/policies/`, `factory/gate/*` |
| 11 | [11-archunit-rules.md](11-archunit-rules.md) | 8 Architektur-Fitness-Regeln | `GateArchitectureAndQuality`, Templates |
| 12 | [12-execution-flow.md](12-execution-flow.md) | 22 Schritte End-to-End | Kombination 05/08/09/13 |
| 13 | [13-subworkflows.md](13-subworkflows.md) | `sub_test_authoring`, `sub_verification_cascade` | `qoc-config/workflows/sub_*.json` |
| 14 | [14-context-execution-policy.md](14-context-execution-policy.md) | ContextAssembler, ExecutionPolicy, Guards | `runner/ContextAssembler.java`, `policy/` |
| 15 | [15-configuration.md](15-configuration.md) | `qoc-config/`-Struktur + Fallback-Kette | `config/FactoryData`, `qoc-config/` |
| 16 | [16-blocker-recovery.md](16-blocker-recovery.md) | BLOCKED-Pfad, geplante Recovery | `wf_greenfield_01_14.json`, `blocker-analysis.md` |
| 17 | [17-test-infrastructure.md](17-test-infrastructure.md) | 7 Kern-Tests + 3 geplante | `workflow-runner/src/test/**` |

### Abhängigkeitsgraph (Lesereihenfolge)

```
┌──────────────────┐
│ 01 Architektur   │
└────────┬─────────┘
         ▼
┌──────────────────┐     ┌──────────────────┐
│ 02 Session       │────►│ 03 Workflow      │
│    Engine        │     │    Engine        │
└──────────────────┘     └────────┬─────────┘
                                  ▼
                         ┌──────────────────┐
                         │ 04 Factory &     │
                         │    Begriffe      │
                         └────────┬─────────┘
                                  ▼
                         ┌──────────────────┐
                         │ 09 Error-Handling│◄─────────────┐
                         └────────┬─────────┘              │
                                  │                        │
        ┌─────────────────────────┼────────────────────────┤
        ▼                         ▼                        ▼
┌───────────────┐        ┌─────────────────┐      ┌────────────────┐
│ 05 Workflow   │        │ 08 Determinist. │      │ 14 Context &   │
│    Overview   │        │    Nodes        │      │    Policy      │
└───────┬───────┘        └────────┬────────┘      └───────┬────────┘
        │                         │                       │
        ▼                         ▼                       │
┌───────────────┐        ┌─────────────────┐              │
│ 06 Agents     │        │ 10 Quality Gates│◄─ 11 ArchUnit│
└───────┬───────┘        └────────┬────────┘              │
        │                         │                       │
        ▼                         ▼                       │
┌───────────────┐        ┌─────────────────┐              │
│ 07 Handoffs   │        │ 13 Subworkflows │              │
└───────┬───────┘        └────────┬────────┘              │
        │                         │                       │
        └──────────┬──────────────┴───────────┬───────────┘
                   ▼                          ▼
          ┌─────────────────┐        ┌─────────────────┐
          │ 12 Execution    │        │ 15 Configuration│
          │    Flow         │        │                 │
          └────────┬────────┘        └────────┬────────┘
                   │                          │
                   ▼                          ▼
          ┌─────────────────┐        ┌─────────────────┐
          │ 16 Blocker-     │        │ 17 Test-        │
          │    Recovery     │        │    Infrastruktur│
          └─────────────────┘        └─────────────────┘
```

### Lesepfade

| Zielgruppe | Pfad |
|---|---|
| **Neu im Projekt** | 01 → 02 → 03 → 04 → 09 → 05 → 12 |
| **Agent-Entwickler** | 04 → 06 → 07 → 09 → 14 |
| **Gate-/CI-Entwickler** | 09 → 10 → 11 → 13 → 17 |
| **Workflow-Editor** | 03 → 05 → 08 → 12 |
| **Betrieb/Debug** | 09 → 15 → 16 → 17 |
| **Schnellstart** | 04 → 05 → 12 |

### Konventionen

- **Node-IDs:** kanonisch mit `node_`-Präfix; Kurzform ist ein Alias
  (`qoc-config/registries/node_registry.yaml`).
- **Agent-IDs:** `agent_*`. **Workflows:** `wf_*`. **Subworkflows:** `sub_*`.
- **Statuswerte:** ausschließlich `GlobalStatus` (11 Werte, Datei 09).
- **Fehlercodes:** ausschließlich `ErrorCode` (`ERR_*`, Datei 09).
- **„Implementiert"** = im Repo vorhanden, kompiliert, test-covered.
- **„Geplant"** = in Spec/Plan dokumentiert, aber nicht im Code.

### Dokument-Kennzahlen

| Kennzahl | Wert |
|---|---|
| Dateien | 18 (README + 17 Specs) |
| Zeilen | ~4 700 |
| Nodes dokumentiert | 30 (Greenfield) + 6 Gates + 21 Typen |
| Agenten dokumentiert | 12 + 2 Baseline |
| Fehlercodes | 11 |
| Statuswerte | 11 |
| Graph-Edges | 54 |
| Getestete Klassen (Runner) | 62 |

### Konsolidierte Fassung

| Datei | Zweck |
|---|---|
| [`FACTORY-COMPLETE.md`](FACTORY-COMPLETE.md) | Alle 18 Dateien in **einem** Dokument (~5 050 Zeilen) |
| [`build-complete.py`](build-complete.py) | Generator: `python3 build-complete.py` |

**Regel:** `FACTORY-COMPLETE.md` ist ein Build-Artefakt. Inhaltliche Änderungen
immer in den Einzeldateien machen und den Generator erneut ausführen.

---

### Verwandte Dokumente (nicht dupliziert)

- [`../factory.md`](../factory.md) — Gesamtübersicht
- [`../factory/`](../factory/) — Design-Phase P0–P6 (historisch)
- [`../temp/factory/`](../temp/factory/) — Master-Spec, Node-Katalog, JSON-Schemas
- [`../engineering/Workflow.md`](../engineering/Workflow.md) — Workflow-Runner-Architektur
- [`../engineering/Unified-Storage.md`](../engineering/Unified-Storage.md) — Storage-Linie
- [`../CONFIG.md`](../CONFIG.md) — Betriebs-Konfiguration

---

## 01 — QOC Architektur: Module, Schichten, Regeln

> **Status:** implementiert
> **Quelle der Wahrheit:**
> [`pom.xml`](../../pom.xml),
> [`engine/src/main/java/de/augmentia/oc/engine/`](../../engine/src/main/java/de/augmentia/oc/engine/),
> [`docs/engineering/Layering.md`](../engineering/Layering.md),
> [`docs/engineering/Unified-Storage.md`](../engineering/Unified-Storage.md)
> **Lesereihenfolge:** Einstieg
> **Abhängig:** keine
> **Führt zu:** [02 Session Engine](02-session-engine.md), [03 Workflow Engine](03-workflow-engine.md)

### 1. Was ist QOC?

QOC ist eine Java-21-Implementierung einer **Agenten- und Workflow-Plattform**:

- **Session Engine** — Chat-Sessions, Agenten, Tools, Permissions, Journal.
- **Workflow Engine** — deterministische Graphen mit Agenten-Nodes.
- **Factory** — ein Workflow-System (Greenfield/Migration/Brownfield) auf
  derselben Engine ([04](04-factory-and-terms.md)).

### 2. Maven-Module

| Modul | Rolle |
|---|---|
| `engine` | Kern + Adapter + `QocEngine`-Fassade |
| `engine-all` | Aggregator aller Addons |
| `engine-addon-web` | Web-Tools (fetch/search) |
| `engine-addon-worktree` | Git-Worktrees |
| `engine-addon-memory` | Memory-Tools |
| `engine-addon-email` | IMAP/SMTP-Tools |
| `engine-addon-guardrails` | Guardrail-Regeln |
| `engine-addon-undo` | Undo/Saga |
| `engine-addon-decision` | Decision-Layer |
| `engine-addon-provenance` | Provenance-Stores |
| `engine-addon-agent-authoring` | Agent-Authoring-Tools |
| `quarkus` | HTTP/REST, OIDC, MCP-Client, A2A, UI-Auslieferung |
| `cli` | Kommandozeile |
| `workflow-runner` | Workflow-Engine + Factory-Nodes |
| `workflow-ui` | React/ReactFlow-Editor (separates npm-Projekt) |

Technologie: Java 21, Maven, Quarkus 3.40.1.1, PostgreSQL/SQLite, Flyway.

### 3. Schichten

```
┌──────────────────────────────────────────────────────────┐
│ Quarkus-Skin  de.augmentia.oc.engine.http                │
│  REST, OIDC, MCP-Client, A2A, Engine-Wiring              │
├──────────────────────────────────────────────────────────┤
│ Engine Core   de.augmentia.oc.engine.core                │
│  reines Java: model, contract, port, event, wiring       │
├──────────────────────────────────────────────────────────┤
│ Engine Runtime de.augmentia.oc.engine.runtime            │
│  session, step, tool, permission, provider, context      │
├──────────────────────────────────────────────────────────┤
│ Adapter       de.augmentia.oc.engine.adapter.*           │
│  sql, sqlite, memory, fs, net, process, sandbox, ssh     │
└──────────────────────────────────────────────────────────┘
```

#### 3.1 `engine.core` — reines Java

Enthält **keine** Quarkus-, Jackson-, CDI- oder HTTP-Abhängigkeiten:

| Paket | Inhalt |
|---|---|
| `core.model` | `SessionId`, `AgentId`, `Principal`, `TokenCount`, `Money`, `Option` |
| `core.contract` | Tool-/Provider-/Permission-Contracts |
| `core.port` | Stores (Session, Journal, Snapshot, ToolOutput, Credential, …), `HttpTransport`, `ProcessRunner` |
| `core.event` | Event-Typen |
| `core.wiring` | `StorageKind`, `StorageConfig`, `Stores` |
| `core.error` | typisierte Fehler (`Defect`, …) |
| `core.noop` | No-Op-Implementierungen |

**Regel:** `engine.core` darf nur JDK + eigene Contracts nutzen.

#### 3.2 `engine.runtime` — Verhalten

| Paket | Aufgabe |
|---|---|
| `session` | SessionService, Retention, Claims, Inbox |
| `step` | LLM-Schritt (`Step`) |
| `provider` | Provider-Abstraktion + Retry/Resilienz |
| `tool` | Registry, Runtime, MCP, A2A, Built-ins |
| `permission` | `PermissionEngine`, Ask-Modes |
| `context` | `ContextBuilder`, Instructions, Skills |
| `compaction` | Kontext-Kompression |
| `memory` | Memory-Ports |
| `guardrail` | Input/Output-Guardrails |
| `credential` | Credential-Auflösung |
| `observability` | Trace/Audit |
| `workflow` | Workflow-Integration |
| `QocEngine` | Fassade für Hosts |

#### 3.3 `engine.adapter.*` — Technik

| Adapter | Aufgabe |
|---|---|
| `sql` | PostgreSQL (JDBC, Dialekt) |
| `sqlite` | SQLite (WAL) |
| `memory` | In-Memory-Stores |
| `fs` | Dateisystem |
| `net` | JDK-HTTP-Transport |
| `process` | Prozess-Runner (Shell) |
| `sandbox` | bwrap/bubblewrap |
| `ssh` | SSH-Ausführung |
| `security` | Auth-Hilfen |
| `time` | Clock |
| `StorageFactory` | wählt Stores je `StorageKind` |
| `ToolFactory` | baut Tool-Registry |

### 4. Architekturregeln

1. **Keine `Impl`-Klassen außerhalb der Adapter.**
2. **Paketprivate Implementierungen**, öffentliche Schnittstellen an Ports.
3. **Fabrikmethoden an der Schnittstelle** (`create`, `of`, `defaults`).
4. **Unveränderliche Werte** (Records, `List.copyOf`, `Map.copyOf`).
5. **Fehler typisiert** (kein `null`-Sentinel).
6. **ArchUnit-Gates** sichern die Schichtung (sobald Pakete existieren).
7. **Neue Abhängigkeiten nur über BOMs** und mit Begründung.

### 5. Storage-Linie

`engine.storage` steuert **alle Daten**:

| Wert | Runtime | Workflows | Agents | MCP |
|---|---|---|---|---|
| `memory` | In-Memory | In-Memory | In-Memory | JSON-File |
| `file` | In-Memory | File | File | JSON-File |
| `sqlite` | SQLite | SQLite | SQLite | JSON-File |
| `postgres` | Postgres | Postgres | Postgres | JSON-File |

Details: [`../engineering/Unified-Storage.md`](../engineering/Unified-Storage.md).

### 6. Betriebsmodi

| Modus | Beschreibung |
|---|---|
| **Quarkus (JVM)** | HTTP/REST, UI, MCP-Client, A2A |
| **Quarkus native** | GraalVM-Binary, eingeschränkte Reflection |
| **CLI** | Einmal-Prompt / Werkzeuge |
| **workflow-runner** | eingebettete Workflow-Ausführung (Tests/Standalone) |
| **In-Memory** | ephemeral, keine DB |

### 7. Abhängigkeitsrichtung

```mermaid
flowchart LR
    Q[quarkus] --> E[engine.runtime]
    Q --> W[workflow-runner]
    W --> E
    E --> C[engine.core]
    E --> A[engine.adapter.*]
    A --> C
    W --> C
```

**Verboten:** `engine.core` → `runtime`/`adapter`/`quarkus`;
`workflow-runner` → `quarkus`.

### 8. Sicherheitsmodell (Überblick)

| Ebene | Mechanismus |
|---|---|
| Transport | OIDC/Basic (optional), Loopback-Default |
| Session | `SessionAccessGuard`, Owner + Rollen |
| Agent | `rolesAllowed` (`*`/Liste/Admin) |
| Tool | `PermissionEngine` (least-privilege/allow-all) |
| Pfad | Workspace-Sandbox, `external_directory` deny |
| Shell | bwrap-Sandbox, Ask-Mode |
| Secrets | Guardrails + Credential-Store |

Details: [`../security.md`](../security.md).

### 9. Observability

| Signal | Ort |
|---|---|
| Logs | `qoc.log` (rotierend, JSON) |
| LLM-Traces | `llm.log.0..19` |
| Audit | `event`-Tabelle, Retention |
| Metriken | Micrometer (Quarkus) |
| Tracing | OpenTelemetry (optional) |

### 10. Weiterlesen

- [02 Session Engine](02-session-engine.md) — Sessions, Tools, Permissions
- [03 Workflow Engine](03-workflow-engine.md) — Graphen, Executor, Recovery
- [04 Factory & Begriffe](04-factory-and-terms.md) — Einordnung der Factory
- [`../engineering/Core.md`](../engineering/Core.md) — Core-Details
- [`../engineering/Layering.md`](../engineering/Layering.md) — Schichtregeln

---

## 02 — Session Engine: Sessions, Journal, Tools, Permissions

> **Status:** implementiert
> **Quelle der Wahrheit:**
> [`runtime/session/`](../../engine/src/main/java/de/augmentia/oc/engine/runtime/session/),
> [`runtime/tool/`](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/),
> [`runtime/permission/`](../../engine/src/main/java/de/augmentia/oc/engine/runtime/permission/),
> [`SessionResource`](../../quarkus/src/main/java/de/augmentia/oc/engine/http/SessionResource.java),
> [`docs/engineering/Core.md`](../engineering/Core.md)
> **Lesereihenfolge:** nach [01 Architektur](01-architecture.md)
> **Abhängig:** [01](01-architecture.md)
> **Führt zu:** [03 Workflow Engine](03-workflow-engine.md)

### 1. Was ist eine Session?

Eine Session ist der **Gesprächs- und Ausführungskontext** eines Agenten:

- Identität: `SessionId` (`ses_…`), `ProjectId` (`prj_…`), `AgentId` (`agt_…`)
- Verlauf: `Conversation` (User-, Assistant-, Tool-Nachrichten)
- Zustand: Model, Permissions, Kosten, Tokens, Zeitstempel
- Persistenz: Journal (Events) + Snapshots

```java
record SessionInfo(
    SessionId id, ProjectId projectId, Location location, String title,
    AgentId agent, Option<ModelRef> model, List<Rule> permissions,
    Money cost, TokenCount tokens, Instant created, Instant updated,
    Option<Instant> idle, Option<Instant> suspended, int resumeAttempts,
    Option<Instant> archived, String ownerId)
```

### 2. Lebenszyklus

```mermaid
stateDiagram-v2
    [*] --> Active: createSession
    Active --> Idle: time_idle
    Idle --> Active: prompt/resume
    Active --> Suspended: pause (approval)
    Suspended --> Active: resume
    Active --> Archived: archive
    Archived --> [*]
    Active --> Deleted: delete
```

| Zustand | Feld | Bedeutung |
|---|---|---|
| aktiv | — | verarbeitet Prompts |
| idle | `timeIdle`, `idleOutcome` | wartet auf Eingabe |
| suspended | `timeSuspended`, `resumeAttempts` | pausiert (HITL/Crash) |
| archived | `timeArchived` | schreibgeschützt |
| gelöscht | — | kaskadierender Delete |

### 3. Kernbausteine

#### 3.1 `SessionService`

- Erstellt Sessions (`createSession`) inkl. Projekt/Workspace.
- Verwaltet Claims (`ClaimStore`) gegen Doppelverarbeitung.
- Löscht Inbox (`removeInbox`), beendet Sessions.
- Arbeitet mit `SessionWake` (im Workflow no-op).

#### 3.2 Conversation

Nachrichtentypen (Engine-Modell):

| Typ | Inhalt |
|---|---|
| `UserMessage` | Text, Dateien, Agenten, Skills, Metadata |
| `AssistantMessage` | Inhalt (Text/ToolCall/Thinking), Modell, Tokens, Finish |
| `ToolResult` | Ergebnis eines Tool-Aufrufs |

Persistenz: `session_message` (DB) mit `seq`, `type`, `data` (jsonb),
`parent_id`.

#### 3.3 Journal (Event-Sourcing)

Jede Zustandsänderung ist ein Event (`event`-Tabelle):

| Feld | Bedeutung |
|---|---|
| `aggregate_id` | Session-ID |
| `seq` | lückenlose Sequenz |
| `type` | Event-Typ |
| `version` | Schema-Version |
| `data` | JSON-Payload |

**Vorteile:** Replay, Audit, Recovery, unveränderliche Historie.

#### 3.4 Snapshots

`Snapshot` + `snapshot_file` speichern Workspace-Zustände für **Revert**.
Aktiviert über `engine.revert.snapshot.enabled`.

#### 3.5 ToolRuntime

Führt Tools mit:

1. Permission-Prüfung,
2. Timeout (`engine.step.timeout-seconds`),
3. Hooks (pre/post),
4. Output-Cache (`tool_result_cache`),
5. Tool-Output-Store (große Ausgaben, LRU).

#### 3.6 Tool-Registry

| Quelle | Beispiele |
|---|---|
| Built-ins | `read`, `write`, `edit`, `glob`, `grep`, `shell`, `patch`, `todo` |
| Web | `web_fetch`, `firecrawl` (Addon) |
| Memory | `memory_*` (Addon) |
| Email | `email_*` (Addon) |
| Worktree | `worktree_*` (Addon) |
| MCP | `<server>/<tool>` |
| A2A | `a2a_*` |
| Skills | `skill`, `skill_list` |

#### 3.7 MCP

- `McpServerManager`: connect, discover, register, reload.
- `McpClientResource`: `/api/mcp-client/servers` (CRUD, Tools, Reload).
- Persistenz: `mcp-servers.json` (UI-registrierte Server).
- Relative URLs: `/api/test/mcp` → `http://localhost:<port>/api/test/mcp`.
- Test-Service: `/api/test/mcp` (Tool `add`, `check_stock`).

Details: [`../engineering/MCP-UI-Integration.md`](../engineering/MCP-UI-Integration.md).

### 4. Permissions

#### 4.1 Modi

| Modus | Verhalten |
|---|---|
| `least-privilege` | alles DENY, Reads ALLOW, Shell ASK |
| `allow-all` | alles ALLOW (OpenCode-kompatibel) |

Konfiguration: `engine.permission.default`.

#### 4.2 Regeln

```java
record Rule(String action, String resource, Effect effect)
// Effect: ALLOW | DENY | ASK
```

Beispiele:

```
read  *            ALLOW
write *            DENY
shell git status   ALLOW
read  *.env        ASK
```

#### 4.3 Ask-Modi

`engine.permission.ask-mode`:

| Wert | Verhalten |
|---|---|
| `deny` (Default) | ASK → DENY (headless) |
| `allow` | ASK → ALLOW |
| `interactive` | ASK → Approval-Flow |

#### 4.4 RBAC

- `Principal` (User/Admin/System), `ownerId`, `rolesAllowed`.
- `SessionAccessGuard` prüft Owner/Rollen **manuell** (kein
  `@RolesAllowed` auf Proxy-Klassen).
- System-Token: `X-System-Token` → `Principal.system()`.

Details: [`../engineering/Two-Agent-Systems.md`](../engineering/Two-Agent-Systems.md),
[`../CONFIG.md`](../CONFIG.md).

### 5. Provider & Modelle

| Typ | Klasse | Nutzung |
|---|---|---|
| `http` | `HttpProviderAdapter` | OpenAI-kompatible APIs |
| `langchain4j` | `LangChain4jProviderAdapter` | LangChain4j-Modelle |
| `scripted` | Test-Provider | deterministische Tests |

Konfiguration:

```properties
engine.provider.type=http
engine.provider.url=…
engine.model.id=gpt-4o-mini
engine.model.context-limit=512000
engine.model.output-limit=128000
```

**Resilienz:** Preflight, Retry (max attempts, Backoff), Triage, Loop-
Detection, Step-Timeout.

### 6. Context & Prompts

`ContextBuilder` setzt den Prompt zusammen:

1. System-Prompt (Agent),
2. Instructions (`AGENTS.md`, global/projekt),
3. Skills (JIT-Auswahl),
4. Conversation,
5. Tool-Snapshot.

Optionen: `SkillFilterOptions`, `InstructionLoader`, `Option<InstructionStore>`.

### 7. HTTP-API (Auszug)

| Methode | Pfad | Zweck |
|---|---|---|
| `POST` | `/api/session` | Session erstellen |
| `GET` | `/api/session` | Liste |
| `GET` | `/api/session/{id}` | Details |
| `POST` | `/api/run` | Prompt ausführen |
| `POST` | `/api/session/{id}/prompt` | Prompt an Session |
| `POST` | `/api/session/{id}/resume` | fortsetzen |
| `POST` | `/api/session/{id}/interrupt` | abbrechen |
| `POST` | `/api/session/{id}/agent` | Agent wechseln |
| `POST` | `/api/session/{id}/compact` | Kontext komprimieren |
| `POST` | `/api/session/{id}/revert` | Workspace zurücksetzen |
| `GET` | `/api/session/{id}/tree` | Nachrichtenbaum |
| `POST` | `/api/session/{id}/fork` | Session forken |
| `GET` | `/api/session/{id}/running` | laufender Status |
| `DELETE` | `/api/session/{id}` | löschen |

### 8. Recovery & Retention

#### 8.1 Crash-Recovery

Beim Start:

1. `DatabaseMigration.migrate()` (nur DB-Modi).
2. `WorkflowRecovery` importiert QOC-Agents/Workflows.
3. `QocEngine.recover()` scannt unterbrochene Sessions.
4. Workflow-Runs werden separat fortgesetzt ([03](03-workflow-engine.md)).

#### 8.2 Retention

| Key | Default | Wirkung |
|---|---|---|
| `engine.session.retention-days` | 7 | Sessions löschen |
| `engine.audit.retention-days` | 2 | Events/ToolOutputs/Snapshots |

### 9. Observability

| Signal | Pfad/Key |
|---|---|
| QOC-Log | `${LOG_DIR}/qoc.log` (2 MiB × 10) |
| LLM-Trace | `${LOG_DIR}/llm.log` (2 MiB × 20) |
| Trace-Grenzen | `engine.llm-trace.*` |
| Audit | `event`-Tabelle |

### 10. Best Practices

| # | Praxis |
|---|---|
| 1 | Sessions klein halten; bei Bedarf `compact`. |
| 2 | Permissions least-privilege; ASK nur interaktiv. |
| 3 | Große Tool-Outputs über den Output-Store, nicht in die Conversation. |
| 4 | Journal nie manuell ändern (Event-Sourcing). |
| 5 | Snapshots nur bei aktiviertem Revert. |
| 6 | Provider-Keys ausschließlich aus der Umgebung. |
| 7 | Retention in Dev kurz, in Prod nach Compliance. |

### 11. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| `SessionWake` | no-op | Auto-Resume von Subagents |
| `@RolesAllowed` | nicht nutzbar (Proxy) | manuelle Guards |
| File-Runtime | in-memory | eigenes Journal (geplant) |
| MCP-Persistenz | JSON-File | DB-Tabelle (geplant) |

### 12. Weiterlesen

- [03 Workflow Engine](03-workflow-engine.md)
- [`../engineering/Core.md`](../engineering/Core.md)
- [`../engineering/InMemory.md`](../engineering/InMemory.md)
- [`../engineering/Test.md`](../engineering/Test.md)

---

## 03 — Workflow Engine: Definition, Executor, Kontext, Recovery

> **Status:** implementiert
> **Quelle der Wahrheit:**
> [`model/WorkflowDefinition.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/WorkflowDefinition.java),
> [`runner/WorkflowExecutor.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java),
> [`runner/WorkflowStepProviderImpl.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`runner/WorkflowContext.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowContext.java),
> [`validation/GraphCompiler.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/validation/GraphCompiler.java)
> **Lesereihenfolge:** nach [02 Session Engine](02-session-engine.md)
> **Abhängig:** [01](01-architecture.md), [02](02-session-engine.md)
> **Führt zu:** [05 Workflow-Übersicht](05-workflow-overview.md)

### 1. Datenmodell (ReactFlow-Format)

```java
record WorkflowDefinition(
    String id, String name, String version, String status,
    List<Node> nodes, List<Edge> edges, List<Agent> agents,
    String ownerId, String systemPrompt, Map<String,Object> inputSchema)
```

#### 1.1 `Node`

```java
record Node(String id, String type, Point position, NodeData data)
```

#### 1.2 `NodeData` (vollständig)

| Feld | Typ | Zweck |
|---|---|---|
| `title` | String | Anzeige |
| `agentRef` | String | Agent-Referenz |
| `requiresHumanApproval` | boolean | HITL |
| `assignee` | String | `human`/`system` |
| `maxIterations` | int | Loop-/Agent-Limit |
| `exitCondition` | String | Loop-Abbruch |
| `bodySteps` | List | Loop-Body |
| `joinType` | String | `all`/`any` |
| `joinN` | Integer | N-of-M |
| `branches` | List<Branch> | Decision-Branches |
| `defaultTarget` | String | Decision-Default |
| `workflowRef` | String | Subworkflow |
| `responseSchema` | Map | Structured Output |
| `mcpServer` | String | MCP-Server |
| `mcpTool` | String | MCP-Tool |
| `mcpArgs` | Map | statische Args |
| `jsonOutput` | Boolean | JSON erzwingen |
| `outputContract` | Map | erwartete Felder |
| `contextRefs` | List<String> | zusätzlicher Kontext |
| `strict` | Boolean | strikte Auflösung |
| `verifyOnStop` | List<String> | Prüfungen am Ende |
| `extraFields` | Map | Vorwärtskompatibilität |

#### 1.3 `Edge`

```java
record Edge(String id, String source, String target, String type,
            String condition, String sourceHandle, String targetHandle)
```

#### 1.4 `Agent`

```java
record Agent(
    String id, String name, String version, String category,
    String model, double temperature, int maxTokens, double topP,
    List<String> tools, List<String> guardrailsInput, List<String> guardrailsOutput,
    List<String> hooks, boolean jsonOutput, boolean active,
    String systemPrompt, Map<String,Object> responseSchema,
    String ownerId, List<String> rolesAllowed, String mode, List<String> skills)
```

### 2. Node-Typen

#### 2.1 Steuerung

| Typ | Aufgabe |
|---|---|
| `start` | Einstieg, reicht Input weiter |
| `end` | Ende, Text „done" |
| `decision` | Branch-Auswahl per Condition |
| `loop` | Iteration mit `maxIterations`/`exitCondition` |
| `fork` | parallele Zweige |
| `join` | Zusammenführung (`joinType`, `joinN`) |
| `hitl` | Pause bis Freigabe |
| `subworkflow` | eingebetteter Workflow |
| `compact` | Kontext komprimieren |
| `guard` | Post-Guard (State/Next) |
| `inject` | Kontext injizieren |
| `classify` | Klassifikation |

#### 2.2 Ausführung

| Typ | Aufgabe |
|---|---|
| `agent` | LLM-Agent |
| `context_agent_executor` | Agent im Workflow-Kontext |
| `mcp_call` | MCP-Tool |
| `rest_call` | HTTP-Aufruf |
| `*` (Registry) | deterministische Factory-Nodes ([08](08-deterministic-nodes.md)) |

**Validierung:** `GraphCompiler` prüft Node-Typen gegen Built-ins **plus**
`NodeRegistry` (kanonische IDs + Aliases).

### 3. Ausführung

#### 3.1 WorkflowExecutor

```
createRun(definition, input, principal)
  → RunSnapshot (RUNNING)
  → loop: getNextNodeId → dispatch → NodeResult → Journal
  → COMPLETED | FAILED | PAUSED
```

Eigenschaften:

- **Run-ID** = Session-ID (`ses_…`) für Korrelation.
- **Snapshot** in `workflow_run`-Tabelle.
- **Journal** über `WorkflowRunJournal` (Event-Sourcing).
- **Pause** bei HITL (`NodeResult.paused`).
- **Resume** über `executor.resume(runId)`.

#### 3.2 Node-Dispatch

`DefaultNodeDispatcher`:

1. Registry-Alias auflösen.
2. Handler aus Map (`handlers`).
3. Fallback: Built-in-Switch.
4. `validateOutputContract` (wenn `outputContract` gesetzt).

Handler-Quellen:

- Built-ins (`handleAgent`, `handleStart`, `handleEnd`, …)
- `NodeContributor`-SPI ([08](08-deterministic-nodes.md))
- Tests/Embedded (`registerHandler`)

#### 3.3 Nächster Node

```java
String getNextNodeId(def, ctx) {
  if (currentId == null) return start;
  outgoing = edges from current;
  if (outgoing.isEmpty()) return "DONE";
  if (outgoing.size() == 1) return outgoing[0].target;
  for (edge : outgoing) if (matches(edge.condition, ctx)) return edge.target;
  return outgoing[0].target;   // Fallback
}
```

**Fallback-Semantik** und Condition-Grammatik sind kritisch:
[09 §6](09-error-handling.md#6-bedingungs-sprache-kritisch-für-error-routing).

#### 3.4 Decision-Node

`handleDecision` prüft `data.branches[].condition` **einzeln** und nimmt den
ersten Treffer; sonst `defaultTarget`.

#### 3.5 HITL

```java
approvalId = "hitl:" + nodeId + ":" + runKey
NodeResult.paused(approvalId, state)
```

- Pause persistiert im Run-Snapshot.
- Resume über Approval (API/UI).
- Approval-Quellen: `ApprovalSource`, `DurableApprovalSource`.

#### 3.6 Subworkflow

- Laden aus `WorkflowDefinitionStore`.
- `SubWorkflowExpander` flacht verschachtelte Definitionen ab.
- Tiefenlimit `MAX_SUBWORKFLOW_DEPTH`.
- Ergebnis-Propagation: siehe [13 §1.3](13-subworkflows.md) (Ist-Lücke).

#### 3.7 Loop

`loop`-Node mit `maxIterations` und `exitCondition`; Body über
`bodySteps`/Edges. Agenten-Nodes haben zusätzlich `maxIterations`
(z. B. `n_build_loop` = 36).

### 4. WorkflowContext

```java
class WorkflowContext {
  String initialPrompt;
  Map<String,Object> nodeOutputs;
  Map<String,Object> workflowState;   // lastResult, lastStatus, …
  Map<String,ArtifactRef> artifacts;
  List<String> contextInclude/contextExclude;
  List<String> completedNodes;
  String currentNodeId;
}
```

Wichtige Konventionen:

| Key | Inhalt |
|---|---|
| `lastResult` | Text des letzten Nodes |
| `lastStatus` | `structured.status` oder `status: X` |
| `lastErrorFingerprint` | Loop-Erkennung |
| `_nodeExecutionCounts` | Iterationszähler |

Details: [14 Context & Policy](14-context-execution-policy.md).

### 5. Persistenz & Recovery

#### 5.1 Tabellen

| Tabelle | Inhalt |
|---|---|
| `workflow_definition` | Definition (jsonb) + Hash |
| `workflow_version` | Versionshistorie |
| `session` | Run-Session |
| `event` | Journal (WorkflowRunStarted, NodeStarted/Completed/Failed, …) |
| `snapshot` | Workspace-Snapshots |

#### 5.2 Event-Typen (Factory)

| Event | Bedeutung |
|---|---|
| `WorkflowRunStarted` | Start (input, ownerId, runId) |
| `WorkflowRunFinished` | Ende (status) |
| `WorkflowNodeStarted` | Node-Start |
| `WorkflowNodeCompleted` | Node-Erfolg (Output, stateDelta) |
| `WorkflowNodeFailed` | Node-Fehler |
| `ExecutionStarted/Succeeded/Failed` | Ausführungsrahmen |
| `SessionCreated`, `SessionAgentSelected` | Session |

#### 5.3 Crash-Recovery

`WorkflowRecovery.onStart`:

1. Memory/File-Modus: nur Agent-/Workflow-Import, keine Recovery.
2. DB-Modus: Migration, Import, dann `Thread.startVirtualThread(this::recover)`.
3. Scannt `WorkflowRunSnapshot` (max 200), resumiert `RUNNING`/`PAUSED`
   bis `maxResumeAttempts` (10).

### 6. Validierung

| Prüfung | Klasse |
|---|---|
| Graph-Struktur, Node-Typen, Start/End | `GraphCompiler` |
| Template-Platzhalter | `TemplateResolver`, `TemplateValidationTest` |
| Envelope-Schema | `WorkflowEnvelopeValidator` |
| Node-Registry | `NodeRegistryLoader` |
| Bedingungen | `ConditionEvaluator` (nur Laufzeit) |

**Empfehlung:** Condition-Validierung beim Load (siehe [16](16-blocker-recovery.md)).

### 7. UI

| Modul | Zweck |
|---|---|
| `workflow-ui` (React) | Graph-Editor, Property-Panel, Runs, Agents, MCP |
| Quarkus-UI | ausgeliefert unter `/workflow/` |
| SSE | Live-Events (`/api/event?session=…`) |

Details: [`../ReactFlow-temporal.md`](../engineering/ReactFlow-temporal.md).

### 8. Standalone-Betrieb

| Weg | Beschreibung |
|---|---|
| `WorkflowRunnerServer` | HTTP auf 8097 (alt) |
| `QocEngineMain` | CLI/Beispiel |
| `WorkflowExecutor` | eingebettet in Tests/Tools |
| Quarkus-REST | `/api/workflows/*` (produktiv) |

### 9. Grenzen & Best Practices

| # | Praxis |
|---|---|
| 1 | Jede Edge mit Condition braucht ein **tatsächlich gesetztes Feld**. |
| 2 | Default-Edge bewusst als **erste** Edge platzieren (Fallback). |
| 3 | Deterministische Gates statt LLM-Entscheidungen. |
| 4 | `contextRefs` explizit setzen (FOCUSED sonst leer). |
| 5 | Agenten liefern Diffs, geschrieben wird deterministisch. |
| 6 | HITL nur für irreversible Schritte. |
| 7 | Journal-Events nicht umschreiben. |
| 8 | Subworkflows klein halten (max. Tiefe). |

### 10. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Condition-Parser | einfache Vergleiche | boolesche Ausdrücke |
| Edge-Fallback | erste Edge | expliziter Default |
| Subworkflow-Ergebnis | Metadaten | fachliches Ergebnis |
| Loop-Exit | teils extern | deterministisch |
| Registry-Validierung | Node-Typen | auch Conditions |

### 11. Weiterlesen

- [05 Workflow-Übersicht](05-workflow-overview.md) — konkreter Graph
- [08 Deterministische Nodes](08-deterministic-nodes.md) — Handler-Katalog
- [09 Error-Handling](09-error-handling.md) — Status/Retry
- [`../engineering/Workflow.md`](../engineering/Workflow.md) — Historie/Design
- [`../engineering/ReactFlow-temporal.md`](../engineering/ReactFlow-temporal.md) — Temporal-Integration

---

## 04 — Factory & Begriffe: Einordnung, Namenssystem, Workflow-Familien

> **Status:** implementiert (Greenfield-Kombi) · Migration/Brownfield als Draft
> **Quelle der Wahrheit:**
> [`qoc-config/workflows/`](../../../qoc-config/workflows/),
> [`qoc-config/registries/`](../../../qoc-config/registries/),
> [`docs/factory/`](../factory/),
> [`docs/temp/factory/phase_0_*`](../temp/factory/phase_0_konsolidierte_master_spezifikation_offene_punkte_p0_vertr_ge.md)
> **Lesereihenfolge:** nach [03 Workflow Engine](03-workflow-engine.md)
> **Abhängig:** [01](01-architecture.md), [02](02-session-engine.md), [03](03-workflow-engine.md)
> **Führt zu:** [05 Workflow-Übersicht](05-workflow-overview.md)

### 1. Was ist die „Software Factory"?

Die Factory ist **kein eigenes Produkt**, sondern ein **Regelwerk + Workflow-
Familie** auf QOC:

> Ein Auftrag (Job-Descriptor) wird in einem deterministischen Graphen durch
> Intake, Analyse, Scaffolding, Contracts, inkrementelle Implementierung,
> Tests, 6-Stufen-Verifikation und Delivery geführt. LLMs arbeiten nur in
> Agenten-Nodes; Routing, Gates und Budgets sind deterministisch.

#### 1.1 Abgrenzung

| | QOC Engine | Factory |
|---|---|---|
| Rolle | Plattform | Anwendungsfall |
| Artefakt | Sessions, Tools, Graphen | `wf_*`, `sub_*`, `node_*`, `agent_*` |
| Konfiguration | `application.properties`, `settings.json` | `qoc-config/` |
| LLM | überall möglich | **nur** in `agent`-Nodes |
| Persistenz | Journal, Snapshots | Workflow-Definitionen + Run-Journal |

### 2. Namenssystem (verbindlich)

| Präfix | Kategorie | Bedeutung | Beispiele |
|---|---|---|---|
| `wf_` | Hauptworkflow | eigenständig auslösbar | `wf_greenfield`, `wf_migration`, `wf_brownfield_extension` |
| `sub_` | Subworkflow | wiederverwendbarer Teilablauf | `sub_test_authoring`, `sub_verification_cascade` |
| `node_` | Deterministischer Node | fester Input/Output/Exit-Code | `node_patch_applier`, `node_gate_compile_and_unit` |
| `agent_` | Subagent | LLM-Worker mit Tools/Budget | `agent_domain_builder` |
| `fn_` / `mcp.` | Funktion/Tool | atomare Operation | `fn_query_lst_symbol` |

**Regeln:**

1. Jede ID existiert in einer Registry
   (`workflow_registry.yaml`, `node_registry.yaml`, `agent_registry.yaml`,
   `tool_registry.yaml`, `artifact_registry.yaml`).
2. Kurzformen sind **Aliases** und werden auf die kanonische ID aufgelöst.
3. Nicht registrierte IDs lehnt die Engine beim Laden ab (Graph-Compiler).

### 3. Globale Statuswerte

Alle Nodes/Subworkflows/Agenten mappen auf **11** `GlobalStatus`-Werte
(`SUCCESS`, `SUCCESS_WITH_CHANGES`, `SUCCESS_NO_CHANGES`, `RETRYABLE_FAILURE`,
`NON_RETRYABLE_FAILURE`, `POLICY_REJECTED`, `AWAITING_APPROVAL`,
`AWAITING_INPUT`, `BUDGET_EXCEEDED`, `TIMEOUT`, `CANCELLED`).

Details: [09 Error-Handling](09-error-handling.md).

### 4. Fehlercodes

**11** kanonische `ERR_*`-Codes (`ERR_REWARD_HACKING`, `ERR_CIRCULAR_DEPS`,
`ERR_COMPILE_API`, `ERR_TEST_ASSERTION`, `ERR_N_PLUS_ONE_QUERY`,
`ERR_SCHEMA_CONFLICT`, `ERR_CONTRACT_BREAK`, `ERR_ARCHUNIT_VIOLATION`,
`ERR_SMELL_OR_CLONE`, `ERR_CVE_CRITICAL`, `ERR_POLICY_VIOLATION`).

Spiegel: `qoc-config/policies/error_catalog.yaml`.

### 5. Workflow-Familien

#### 5.1 `wf_greenfield` — Neuentwicklung

| Datei | Nodes | Edges | Status |
|---|---|---|---|
| `wf_greenfield.json` | 16 | 19 | draft |
| `wf_greenfield_01_14.json` | **31** | **54** | draft |
| `wf_greenfield_01…14_*.json` | je 2–8 | je 1–7 | draft |

**Zweck:** Service von Spec bis PR.
**Einstieg:** `validated_job_descriptor`.
**Ausstieg:** `end_success_with_changes` / `end_policy_rejected` /
`end_awaiting_input` / `end_non_retryable`.

Details: [05](05-workflow-overview.md), [12](12-execution-flow.md).

#### 5.2 `wf_migration` — Modernisierung

| Kennzahl | Wert |
|---|---|
| Nodes | 18 |
| Edges | 23 |
| Status | draft |

**Zweck:** Java/Spring/Jakarta/JUnit-Migration nach „Recipes first, AI second".
**Kernidee:** OpenRewrite deterministisch, Agenten nur für Lücken.

#### 5.3 `wf_brownfield_extension` — Erweiterung

| Kennzahl | Wert |
|---|---|
| Nodes | 15 |
| Edges | 19 |
| Status | draft |

**Zweck:** Feature in bestehendem Modul, mit Contract-First und
Evaluator-Optimizer.

#### 5.4 Subworkflows

| ID | Zweck | Details |
|---|---|---|
| `sub_test_authoring` | Tests erzeugen/prüfen | [13](13-subworkflows.md) |
| `sub_verification_cascade` | 6-Stufen-Gate | [10](10-quality-gates.md), [13](13-subworkflows.md) |

#### 5.5 Weitere Workflows

`wf_migration`, `wf_brownfield_extension` (Draft), Test-Workflows
(`test_decision_node`, `test_hitl_node`), `wf_agent_config_roundtrip`.

### 6. Die drei Steuerungsebenen

```
1. Graph        Nodes + Edges + Conditions      (deterministisch)
2. Policy       factory-policy, execution_policy, error_catalog
3. Agent        Prompt + Tools + responseSchema  (probabilistisch)
```

**Regel:** Ebene 3 darf Ebene 1/2 **nicht** überschreiben. Agenten liefern
Vorschläge (Diffs, Pläne); die Engine entscheidet.

### 7. Was ist implementiert, was Spec?

#### 7.1 Implementiert

| Baustein | Nachweis |
|---|---|
| 31/54-Greenfield-Graph | `wf_greenfield_01_14.json` |
| 12 Agenten | `qoc-config/agents/` |
| 15 deterministische Nodes + 6 Gates | `factory/**` |
| Status-/Fehlermodell | `GlobalStatus`, `ErrorCode` |
| Budget/Fingerprint-Guard | `BudgetGuard`, `WorkflowPolicyGate` |
| 2 Subworkflows | `workflows/sub_*.json` |
| Registries/Policies | `qoc-config/` |
| Tests | 62 Klassen, 384 Tests ([17](17-test-infrastructure.md)) |

#### 7.2 Spec-only / offen

| Baustein | Status |
|---|---|
| `agent_blocker_resolver` | geplant ([16](16-blocker-recovery.md)) |
| `fn_*`-Tools (LST, Callgraph) | spezifiziert, nicht implementiert |
| Echte OpenRewrite-Ausführung | Stub |
| Boolesche Conditions | fehlen ([09](09-error-handling.md)) |
| 14 Handoff-Schemas als Dateien | 2 vorhanden ([07](07-handoff-formats.md)) |
| Coverage als eigene Gate-Stufe | fehlt ([10](10-quality-gates.md)) |
| 8 ArchUnit-Regeln im Scaffold | 1 vorhanden ([11](11-archunit-rules.md)) |

### 8. Typischer Auftrag (Job-Descriptor)

```json
{
  "job_id": "wf_greenfield.demo-001",
  "workflow_type": "GREENFIELD",
  "target_repo": "https://git.example.com/platform/payment-authorization-service",
  "target_branch": "main",
  "build_tool": "MAVEN",
  "target_java_version": 21,
  "runtime_stack": "SPRING_BOOT",
  "architecture_template_id": "tpl-spring-boot-hexagonal-kafka-pg-v2",
  "service_spec_ref": "docs/specs/payment-authorization-service.md",
  "db_engine_profile": "POSTGRESQL_16",
  "allow_existing_test_modification": false,
  "scope": {
    "target_modules": ["payment-authorization-service"],
    "affected_bounded_context": "payments",
    "feature_spec_ref": null,
    "service_spec_ref": "docs/specs/payment-authorization-service.md",
    "cve_ids": []
  }
}
```

`workflow_type`-Enum: `MIGRATION`, `BROWNFIELD_EXTENSION`, `GREENFIELD`,
`CVE_REMEDIATION`, `REFACTORING_HEALTH`, `GOLDEN_PATH_STANDARDIZATION`,
`STRANGLER_DECOUPLING`, `TEST_COVERAGE_BOOST`.

### 9. Risikoklassen

| Klasse | Bedeutung | Freigabe |
|---|---|---|
| `LOW_RISK` | additiv, keine Contracts/DB | auto/team |
| `MEDIUM_RISK` | neue Contracts, DB-Migration | team-developer |
| `HIGH_RISK` | DB-Migration, Security, Breaking Contract | senior + architect |

Trigger: `src/main/resources/db/migration/**`, `**/security/**`,
`CONTRACT_SCHEMA_MODIFIED`, `KAFKA_TOPIC_CONFIG_MODIFIED`.

### 10. Qualitätsversprechen

1. **Kein Reward Hacking** — Test-Integrität zuerst.
2. **Keine ungeprüften Contracts** — Dry-Run vor Code.
3. **Keine ungetesteten Inkremente** — 6-Stufen-Gate.
4. **Keine Secrets** — Secret-Scan in Patch und Gate.
5. **Keine unkontrollierten Kosten** — Budgets + Fingerprint-Guard.
6. **Jede Entscheidung nachvollziehbar** — Events, Audit, PR-Doku.

### 11. Lesepfad

```
01 Architektur
  → 02 Session Engine
    → 03 Workflow Engine
      → 04 Factory & Begriffe   (diese Datei)
        → 09 Error-Handling
          → 05 Workflow-Übersicht
            → 08 Deterministische Nodes
              → 07 Handoffs
                → 06 Agents
                  → 10 Gates → 11 ArchUnit
                    → 13 Subworkflows
                      → 14 Context & Policy
                        → 12 Execution-Flow
                          → 15 Konfiguration
                            → 16 Blocker-Recovery
                              → 17 Tests
```

### 12. Weiterlesen

- [`../factory.md`](../factory.md) — Gesamtdokument
- [`../factory/`](../factory/) — P0–P6-Design
- [`../temp/factory/`](../temp/factory/) — Master-Spec und Node-Katalog
- [`../temp/greenfield.md`](../temp/greenfield.md) — Greenfield-Detail-Spec

---

## 05 — Workflow-Übersicht: `wf_greenfield_01_14`

> **Status:** implementiert (Konfiguration), Run-getestet bis Node 12
> **Quelle der Wahrheit:** [`qoc-config/wf_greenfield_01_14.json`](../../../qoc-config/wf_greenfield_01_14.json)
> **Lesereihenfolge:** nach [09 Error-Handling](09-error-handling.md)
> **Abhängig:** [06 Agents](06-agent-definitions.md), [08 Nodes](08-deterministic-nodes.md), [13 Subworkflows](13-subworkflows.md)

### 1. Metadaten

| Feld | Wert |
|---|---|
| `id` | `wf_greenfield_01_14` |
| `name` | Greenfield 01-14 – Combined |
| `version` | `0.1.0` |
| `status` | `draft` |
| `ownerId` | `factory` |
| Nodes | **30** |
| Edges | **51** |
| Agent-Nodes | 4 (`n_contracts`, `n_build_loop`, `n_quality`, `n_pr_doc`) |
| Deterministische Nodes | 15 |
| Decision-Nodes | 3 |
| HITL-Nodes | 3 |
| Subworkflow-Nodes | 2 |
| End-Nodes | 4 |
| Start-Node | 1 |

Der Orchestrator-Systemprompt (Workflow-Ebene):

> „Validate and slice specs first, scaffold deterministically, freeze
> contracts before code, build incrementally with patch guards, and verify
> via the 6-stage cascade."

### 2. Die 6 Phasen

```mermaid
flowchart LR
    P0["Phase 0<br/>Intake & Analyse"]
    P1["Phase 1<br/>Scaffolding"]
    P2["Phase 2<br/>Contract Design"]
    P3["Phase 3<br/>Domain Build Loop"]
    P4["Phase 4<br/>Test Authoring"]
    P5["Phase 5<br/>Quality & Verify"]
    P6["Phase 6<br/>Delivery"]
    P0 --> P1 --> P2 --> P3 --> P4 --> P5 --> P6
```

| Phase | Nodes | Ziel | Ausstieg |
|---|---|---|---|
| 0 | `n_intake`, `n_slicer`, `n_assets` | Auftrag prüfen, Spec schneiden, Assets finden | `ANALYZED` |
| 1 | `n_scaffold`, `n_rewrite`, `n_snapshot` | Lauffähiges Gerüst + Test-Baseline | `SNAPSHOT_CREATED` |
| 2 | `n_contracts`, `decision_contract_risk`, `n_hitl_contracts`, `n_apply_contracts`, `n_contract_validate`, `n_increment_dispatcher` | Verträge einfrieren vor Code | `DISPATCHED` |
| 3 | `n_build_loop`, `n_apply_code` | Inkremente implementieren | `PATCH_APPLIED` |
| 4 | `n_tests` (`sub_test_authoring`) | Tests erzeugen + prüfen | `SUCCESS` |
| 5 | `n_quality`, `n_fast_probe`, `n_verify` (`sub_verification_cascade`), `decision_verification`, `decision_escalation`, `n_hitl_escalation` | Review + 6-Stufen-Gate + Recovery | `gate_status == PASS` |
| 6 | `n_risk`, `n_hitl_pr`, `n_pr_doc`, `n_audit`, `n_telemetry` | Risiko, PR, Audit, Telemetrie | `PR_CREATED` |

### 3. Vollständige Node-Tabelle

Legende: **Typ** = `data.type` (ReactFlow-Node-Typ). **Ref** = `agentRef`,
`mcpTool` oder `workflowRef`. **Ctx** = `contextRefs` (zusätzliche
Node-Inputs). **Iter** = `maxIterations`.

| # | Node-ID | Typ | Ref | Ctx | Iter | Aufgabe |
|---|---|---|---|---|---|---|
| 1 | `n_intake` | `node_policy_intake_validator` | — | — | — | Job-Descriptor validieren, Initial-Risiko |
| 2 | `n_slicer` | `node_spec_completeness_and_slicer` | — | `n_intake` | — | Spec-Vollständigkeit, Increment-Plan |
| 3 | `n_assets` | `node_shared_asset_discovery` | — | — | — | Shared Libs, BOMs, Reuse-Kandidaten |
| 4 | `n_scaffold` | `node_deterministic_scaffolder` | — | `n_assets` | — | Projektgerüst rendern |
| 5 | `n_rewrite` | `node_openrewrite_executor` | — | — | — | OpenRewrite-Rezepte |
| 6 | `n_snapshot` | `node_test_integrity_snapshot` | — | — | — | Test-Baseline (SHA-256) |
| 7 | `n_contracts` | `agent` | `agent_contract_designer` | `n_slicer`,`n_assets`,`n_intake` | **3** | OpenAPI/Avro/Flyway/Transaction-Plan |
| 8 | `decision_contract_risk` | `decision` | — | — | — | HIGH_RISK → HITL |
| 9 | `n_hitl_contracts` | `hitl` | — | — | — | Vertrags-Freigabe |
| 10 | `n_apply_contracts` | `node_patch_applier` | — | — | — | Contract-Bundle anwenden |
| 11 | `n_contract_validate` | `node_contract_validator` | — | — | — | OpenAPI/Avro/SQL Dry-Run |
| 12 | `n_increment_dispatcher` | `node_increment_dispatcher` | — | — | — | Nächstes PLANNED-Inkrement |
| 13 | `n_build_loop` | `agent` | `agent_domain_builder` | `n_slicer`,`n_contracts`,`n_assets` | **36** | Inkrement implementieren |
| 14 | `n_apply_code` | `node_patch_applier` | — | — | — | Code-Diff anwenden |
| 15 | `n_tests` | `subworkflow` | `sub_test_authoring` | `n_slicer`,`n_scaffold`,`n_build_loop` | — | Tests erzeugen/prüfen |
| 16 | `n_quality` | `agent` | `agent_quality_evaluator` | `n_build_loop`,`n_tests` | **2** | Evaluator-Optimizer-Review |
| 17 | `n_fast_probe` | `node_gate_compile_and_unit` | — | — | — | Schneller Compile/Unit-Check |
| 18 | `n_verify` | `subworkflow` | `sub_verification_cascade` | `n_build_loop`,`n_tests`,`n_quality` | — | 6-Stufen-Gate |
| 19 | `decision_verification` | `decision` | — | — | — | Gate-Ergebnis routen |
| 20 | `n_risk` | `node_policy_risk_classifier` | — | `n_contracts`,`n_verify` | — | Risiko + Reviewer |
| 21 | `n_hitl_pr` | `hitl` | — | — | — | Finale PR-Freigabe |
| 22 | `n_pr_doc` | `agent` | `agent_pr_documenter` | `n_verify`,`n_contracts`,`n_slicer` | **1** | PR-Text |
| 23 | `n_audit` | `node_audit_logger_and_pr_creator` | — | `n_pr_doc` | — | Audit-Log + PR |
| 24 | `n_telemetry` | `node_telemetry_collector` | — | — | — | Metriken |
| 25 | `decision_escalation` | `decision` | — | — | — | Budget/HITL/Escalation |
| 26 | `n_hitl_escalation` | `hitl` | — | — | — | Menschliche Rettung |
| 27 | `end_policy_rejected` | `end` | — | — | — | Policy-Verstoß |
| 28 | `end_awaiting_input` | `end` | — | — | — | Spec unvollständig |
| 29 | `end_non_retryable` | `end` | — | — | — | Harter Fehler |
| 30 | `end_success_with_changes` | `end` | — | — | — | Erfolgreich |

### 4. Vollständige Edge-Tabelle (51)

Bedingungen sind **deterministisch** (kein LLM). Details zur Auswertung:
[09 Error-Handling](09-error-handling.md) §6.

#### 4.1 Intake & Analyse

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e1` | `n_intake` | `n_slicer` | `status == 'VALID'` |
| `e1b` | `n_intake` | `end_policy_rejected` | `status == 'REJECTED_POLICY'` |
| `e1c` | `n_intake` | `end_awaiting_input` | `status == 'MISSING_INPUT'` |
| `e2` | `n_slicer` | `n_assets` | `outcome == 'SPEC_COMPLETE'` |
| `e2b` | `n_slicer` | `end_awaiting_input` | `outcome == 'SPEC_INCOMPLETE'` |
| `e5` | `n_assets` | `n_scaffold` | `outcome == 'ANALYZED'` |

#### 4.2 Scaffolding

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e3` | `n_scaffold` | `n_rewrite` | `status == 'SCAFFOLDED'` |
| `e4` | `n_rewrite` | `n_snapshot` | `status == 'APPLIED_WITH_CHANGES' \|\| status == 'NO_CHANGES_NEEDED'` |
| `e5b` | `n_snapshot` | `n_contracts` | `status == 'SNAPSHOT_CREATED'` |

#### 4.3 Contract Design

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e7` | `n_contracts` | `decision_contract_risk` | (default) |
| `e7a` | `decision_contract_risk` | `n_apply_contracts` | `outcome == 'CONTRACT_DEFINED' && risk_tier != 'HIGH_RISK'` |
| `e7b` | `decision_contract_risk` | `n_hitl_contracts` | `outcome == 'HIGH_RISK_CHANGE' \|\| risk_tier == 'HIGH_RISK'` |
| `e7c` | `n_hitl_contracts` | `n_apply_contracts` | `status == 'APPROVED'` |
| `e7d` | `n_hitl_contracts` | `end_policy_rejected` | `status == 'REJECTED'` |
| `e8` | `n_apply_contracts` | `n_contract_validate` | `status == 'PATCH_APPLIED'` |
| `e8_fail` | `n_apply_contracts` | `end_non_retryable` | `status == 'PATCH_REJECTED'` |
| `e8b` | `n_contract_validate` | `n_increment_dispatcher` | `status == 'VALID'` |
| `e8c` | `n_contract_validate` | `n_contracts` | `status == 'INVALID' && contract_retries < 2` |
| `e8d` | `n_contract_validate` | `end_non_retryable` | `status == 'INVALID' && contract_retries >= 2` |
| `e8e` | `n_increment_dispatcher` | `n_build_loop` | `status == 'DISPATCHED'` |

#### 4.4 Build & Test Loop

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e9` | `n_build_loop` | `n_apply_code` | `outcome == 'PATCH_READY'` |
| `e9b` | `n_build_loop` | `end_non_retryable` | `outcome == 'BLOCKED'` ⚠️ siehe [16](16-blocker-recovery.md) |
| `e10` | `n_apply_code` | `n_tests` | `status == 'PATCH_APPLIED'` |
| `e10_fail` | `n_apply_code` | `end_non_retryable` | `status == 'PATCH_REJECTED'` |
| `e11` | `n_tests` | `n_quality` | `status == 'SUCCESS'` |
| `e11_fail` | `n_tests` | `end_non_retryable` | `status == 'FAIL'` |
| `e12` | `n_quality` | `n_build_loop` | `outcome == 'NEEDS_REFACTORING' && retries < 2` |
| `e12b` | `n_quality` | `decision_escalation` | `outcome == 'NEEDS_REFACTORING' && retries >= 2` |
| `e13` | `n_quality` | `n_fast_probe` | `outcome == 'ACCEPTABLE'` |
| `e14` | `n_fast_probe` | `n_build_loop` | `status == 'FAIL' && retries < 2` |
| `e14b` | `n_fast_probe` | `decision_escalation` | `status == 'FAIL' && retries >= 2` |
| `e15` | `n_fast_probe` | `n_increment_dispatcher` | `status == 'PASS' && !all_increments_completed` |
| `e16` | `n_fast_probe` | `n_verify` | `status == 'PASS' && all_increments_completed` |

#### 4.5 Verification & Escalation

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e17` | `n_verify` | `decision_verification` | (default) |
| `e17a` | `decision_verification` | `n_risk` | `gate_status == 'PASS'` |
| `e17b` | `decision_verification` | `end_non_retryable` | `gate_status == 'FAIL_HARD'` |
| `e18` | `decision_verification` | `n_tests` | `FAIL_RECOVERABLE && failed_stage ∈ {TEST_SMELL, COVERAGE} && budget_ok && fingerprint_count < 2 && !ping_pong` |
| `e18b` | `decision_verification` | `n_build_loop` | `FAIL_RECOVERABLE && failed_stage ∉ {TEST_SMELL, COVERAGE} && budget_ok && fingerprint_count < 2 && !ping_pong` |
| `e18c` | `decision_verification` | `decision_escalation` | `FAIL_RECOVERABLE && (!budget_ok \|\| fingerprint_count >= 2 \|\| ping_pong)` |
| `e_esc1` | `decision_escalation` | `n_build_loop` | `budget_ok && fingerprint_count < 2` |
| `e_esc2` | `decision_escalation` | `n_hitl_escalation` | `!budget_ok && fingerprint_count >= 2` |
| `e_esc3` | `decision_escalation` | `end_non_retryable` | (default) |
| `e_esc4` | `n_hitl_escalation` | `n_build_loop` | `status == 'APPROVED'` |
| `e_esc5` | `n_hitl_escalation` | `end_policy_rejected` | `status == 'REJECTED'` |

#### 4.6 Delivery

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e19a` | `n_risk` | `n_pr_doc` | `status == 'CLASSIFIED' && !hitl_required` |
| `e19b` | `n_risk` | `n_hitl_pr` | `status == 'CLASSIFIED' && hitl_required` |
| `e19c` | `n_hitl_pr` | `n_pr_doc` | `status == 'APPROVED'` |
| `e19d` | `n_hitl_pr` | `end_policy_rejected` | `status == 'REJECTED'` |
| `e20` | `n_pr_doc` | `n_audit` | `outcome == 'PR_DOC_READY'` |
| `e21` | `n_audit` | `n_telemetry` | `status == 'PR_CREATED'` |
| `e22` | `n_telemetry` | `end_success_with_changes` | (default) |

### 5. Graph-Übersicht (vereinfacht)

```mermaid
flowchart TD
    IN[n_intake] -->|VALID| SL[n_slicer]
    IN -->|REJECTED_POLICY| EPR[end_policy_rejected]
    IN -->|MISSING_INPUT| EAI[end_awaiting_input]
    SL -->|SPEC_COMPLETE| AS[n_assets]
    SL -->|SPEC_INCOMPLETE| EAI
    AS --> SC[n_scaffold]
    SC --> RW[n_rewrite]
    RW --> SN[n_snapshot]
    SN --> CT[n_contracts<br/>AGENT]

    CT --> DR{decision_contract_risk}
    DR -->|low/med| AC[n_apply_contracts]
    DR -->|high| HC[n_hitl_contracts]
    HC -->|APPROVED| AC
    HC -->|REJECTED| EPR
    AC --> CV[n_contract_validate]
    CV -->|VALID| ID[n_increment_dispatcher]
    CV -->|INVALID <2| CT
    CV -->|INVALID >=2| ENR[end_non_retryable]
    ID --> BL[n_build_loop<br/>AGENT LOOP]

    BL -->|PATCH_READY| APC[n_apply_code]
    BL -->|BLOCKED| ENR
    APC --> TS[n_tests<br/>SUBWORKFLOW]
    TS --> QU[n_quality<br/>AGENT]
    QU -->|NEEDS_REFACTORING <2| BL
    QU -->|ACCEPTABLE| FP[n_fast_probe]
    FP -->|PASS, more increments| ID
    FP -->|PASS, last| VF[n_verify<br/>SUBWORKFLOW]

    VF --> DV{decision_verification}
    DV -->|PASS| RK[n_risk]
    DV -->|FAIL_HARD| ENR
    DV -->|recoverable| BL
    DV -->|recoverable| TS
    DV -->|exhausted| DE{decision_escalation}
    DE -->|retry| BL
    DE -->|human| HE[n_hitl_escalation]
    HE -->|APPROVED| BL
    HE -->|REJECTED| EPR

    RK -->|no HITL| PD[n_pr_doc<br/>AGENT]
    RK -->|HITL| HP[n_hitl_pr]
    HP -->|APPROVED| PD
    HP -->|REJECTED| EPR
    PD --> AU[n_audit]
    AU --> TE[n_telemetry]
    TE --> ESC[end_success_with_changes]
```

### 6. Bekannte Abweichungen / Schulden

| Punkt | Ist | Soll (Spec) | Referenz |
|---|---|---|---|
| `BLOCKED`-Pfad | direkt `end_non_retryable` | `agent_blocker_resolver` + Re-Scope/HITL | [16](16-blocker-recovery.md) |
| `n_fast_probe` | nur `node_gate_compile_and_unit` | zusätzlich Test-Integrity | [13](13-subworkflows.md) |
| `n_tests`-Subworkflow | 5 Agent-Nodes, keine Guarded-Patch-Zwischenstufe | `agent_test_writer → guarded patch_applier → smell-check` | [13](13-subworkflows.md) §4 |
| `n_increment_dispatcher` | liefert bei „keine offenen Inkremente" weiterhin `DISPATCHED` mit leerer ID | eigener `ALL_COMPLETED`-Status | [08](08-deterministic-nodes.md) §5 |
| 31 Nodes / 54 Edges | im File vorhanden | — | diese Datei |

### 7. Minimalbeispiel: Workflow starten

```bash
# via REST (Engine)
curl -X POST http://localhost:8090/api/workflows/wf_greenfield_01_14/run \
  -H 'Content-Type: application/json' \
  -d '{"input":"<validated_job_descriptor JSON>"}'
```

Der Workflow ist `status: draft` — für Produktion zuerst `published`
setzen (Workflow-API) und die Registry-Validierung laufen lassen
(`graph-compile`).

---

## 06 — Agent-Definitionen: JSON-Format, Rollen, Tools, Guardrails

> **Status:** implementiert (14 Agent-Dateien) · `forbiddenActions`/`modelTier` nur Spec
> **Quelle der Wahrheit:** [`qoc-config/agents/`](../../../qoc-config/agents/)
> **Lesereihenfolge:** nach [05 Workflow-Übersicht](05-workflow-overview.md)
> **Abhängig:** [07 Handoffs](07-handoff-formats.md), [09 Error-Handling](09-error-handling.md)
> **Wird konsumiert von:** [12 Execution-Flow](12-execution-flow.md)

### 1. Zwei Agent-Welten (Kontext)

Die Factory-Agenten sind **QOC-Agenten** (`EngineConfig.AgentConfig`) und werden
beim Start über `WorkflowRecovery.importQocAgents()` in den **Unified Agent
Store** (`WorkflowDefinition.Agent`) importiert. Der Workflow referenziert sie
per `agentRef` (z. B. `agent_domain_builder`). Details zur Brücke:
[`../engineering/Two-Agent-Systems.md`](../engineering/Two-Agent-Systems.md).

Praktische Konsequenz für diese Datei: **Das JSON in `qoc-config/agents/` ist
das QOC-Format**, nicht das `WorkflowDefinition.Agent`-Record. Beide werden
über `QocAgentConverter` abgeglichen.

### 2. Vollständiges Feld-Inventar (Ist-Stand)

Alle 14 Dateien zusammen verwenden genau diese Schlüssel:

```jsonc
{
  "id":            "agent_contract_designer",  // kanonische ID (Pflicht)
  "name":          "agent_contract_designer",  // Anzeigename
  "version":       "1.0.0",
  "category":      "factory",
  "model":         "",            // leer = Engine-Default (engine.model.id)
  "temperature":   0.1,
  "maxTokens":     32000,
  "topP":          1.0,
  "maxTurns":      40,
  "maxCost":       1.0,           // USD-Budget pro Lauf (optional)
  "maxSteps":      0,             // optional; 0 = unbegrenzt/Default
  "mode":          "all",         // Tool-Modus (all | read-only | ...)
  "active":        true,
  "hidden":        false,
  "requiresHITL":  false,
  "rolesAllowed":  ["*"],         // RBAC; "*" = alle
  "ownerId":       "factory",
  "tools":         ["read"],
  "mcpServers":    [],            // optional; leer = keine
  "permissions":   [],            // Liste von Rule-Objekten (optional)
  "guardrailsInput":  [],
  "guardrailsOutput": [],
  "hooks":         [],
  "skills":        [],
  "dataPolicyRules": "",
  "jsonOutput":    true,
  "responseSchema": { ... },      // JSON Schema (Draft 2020-12)
  "systemPrompt":  "...",         // vollständiger Prompt (kein externer Ref)
  "system":        "..."          // optionales Alias-Feld (EngineConfig)
}
```

#### 2.1 Was **nicht** existiert (Spec-only)

| Feld | Vorkommen | Konsequenz |
|---|---|---|
| `forbiddenActions` | nur in `docs/temp/factory/*` | Wird **nicht** validiert. Einschränkung erfolgt über `tools`-Allowlist + Systemprompt + deterministischen `node_patch_applier`. |
| `modelTier` | nur in Design-Specs | Es gibt keine Tier-Auflösung im Code. `model:""` → Engine-Default. |
| `systemPromptRef` | Design-Spec | Prompts liegen **inline** in `systemPrompt`. |
| `maxIterations` (Agent) | Design-Spec | Nur Node-seitig (`data.maxIterations`), nicht agent-seitig. |

> **Best Practice für neue Agenten:** keine `forbiddenActions` erfinden.
> Stattdessen (a) Tool-Allowlist klein halten, (b) Verbote im `systemPrompt`
> als „RULES & INVARIANTS" formulieren, (c) Output über `responseSchema`
> versiegeln, (d) schreibende Wirkung ausschließlich über geprüfte
> Deterministik-Nodes zulassen.

### 3. Agenten-Katalog

#### 3.1 Im Combined-Workflow verwendet

| Agent | Node | turns | tokens | temp | jsonOutput | Tools | Zweck |
|---|---|---|---|---|---|---|---|
| `agent_contract_designer` | `n_contracts` (max 3) | 40 | 32 000 | 0.1 | ✅ | `read` | OpenAPI/Avro/Flyway/Transaction-Plan |
| `agent_domain_builder` | `n_build_loop` (max 36) | 60 | 64 000 | 0.1 | ✅ | `read, grep, glob` | Inkrement-Diff erzeugen |
| `agent_quality_evaluator` | `n_quality` (max 2) | 30 | 16 000 | 0.0 | ✅ | `read, grep, glob` | Review (read-only) |
| `agent_test_writer` | `sub_test_authoring` | 50 | 32 000 | 0.1 | ✅ | `read, grep, glob` | Test-Diff erzeugen |
| `agent_pr_documenter` | `n_pr_doc` (max 1) | 15 | 8 000 | 0.2 | ✅ | — | PR-Beschreibung |

#### 3.2 Weitere Agenten (Standalone / andere Workflows)

| Agent | jsonOutput | Tools | Zweck |
|---|---|---|---|
| `agent_policy_intake_validator` | ✅ | — | Job-Descriptor validieren |
| `agent_spec_slicer` | ✅ | `read` | Spec in Inkremente schneiden |
| `agent_shared_asset_discovery` | ✅ | `read` | Shared Assets finden |
| `agent_gap_fixer` | ❌ | `read, write, edit, grep, glob, shell` | Compiler-/Test-Lücken schließen |
| `agent_recipe_synthesizer` | ❌ | `read, grep, glob, shell` | OpenRewrite-Rezepte |
| `agent_refactorer` | ❌ | `read, write, edit, grep, glob, shell` | Konsolidierung |
| `agent_feature_implementer` | ❌ | `read, write, edit, grep, glob, shell` | Feature-Implementierung |
| `build` / `plan` | ❌ | allow `*` | Baseline-Agenten der Engine |

> **Beobachtung (Audit):** Die schreibenden Agenten (`gap_fixer`,
> `refactorer`, `feature_implementer`) sind **nicht** im Combined-Workflow
> verdrahtet. Im Greenfield-Pfad schreibt ausschließlich der deterministische
> Patch-Applier. Das ist Absicht (Patch-Guard), sollte aber bei Erweiterungen
> beachtet werden — siehe [`../factory/analyse_der_agenten_konfigurationen.md`](../factory/analyse_der_agenten_konfigurationen.md).

### 4. Rollen im Detail

#### 4.1 `agent_contract_designer`

**Rolle:** Verträge vor Code einfrieren. Kein Produktionscode.

**Harte Regeln (Systemprompt):**
1. REST-Pfade `/api/v1/...`, RFC-9457 `ProblemDetail`, Idempotency-Header.
2. Avro/Protobuf `BACKWARD_TRANSITIVE`; Pflichtfelder `eventId`, `occurredAt`,
   `aggregateId`, `schemaVersion`.
3. SQL nur additiv; `DROP`/`TRUNCATE` verboten.
4. Shared Assets wiederverwenden statt neu definieren.
5. Kein Java, keine Tests, keine Build-Dateien.
6. Breaking Change explizit markieren (`breaking_change=true`,
   `outcome="HIGH_RISK_CHANGE"`).
7. Outbox-Tabelle in V1, wenn asynchrone Events geplant sind.

**Output-Schema (Auszug):**

```json
{
  "type": "object",
  "additionalProperties": false,
  "required": ["outcome", "risk_tier", "contract_artifacts",
               "transaction_boundary_plan", "rationale"],
  "properties": {
    "outcome": { "enum": ["CONTRACT_DEFINED", "HIGH_RISK_CHANGE"] },
    "risk_tier": { "enum": ["LOW_RISK", "MEDIUM_RISK", "HIGH_RISK"] },
    "contract_artifacts": {
      "type": "array",
      "items": {
        "required": ["kind", "path", "change_type", "breaking_change"],
        "properties": {
          "kind": { "enum": ["OPENAPI", "PROTOBUF", "AVRO", "JSON_SCHEMA",
                             "DB_MIGRATION", "TRANSACTION_PLAN"] },
          "path": { "type": "string" },
          "change_type": { "enum": ["ADDED", "MODIFIED", "REMOVED", "UNCHANGED"] },
          "breaking_change": { "type": "boolean" }
        }
      }
    },
    "transaction_boundary_plan": {
      "required": ["write_operations", "read_operations",
                   "transactional_resources", "outbox_pattern", "idempotency"],
      "properties": {
        "outbox_pattern": { "type": "boolean" },
        "idempotency": { "type": "string" }
      }
    },
    "rationale": { "type": "string" }
  }
}
```

**Warum kein `write`-Tool?** Der Agent liefert nur `contract_artifacts`-Pfade
+ Inhalte im Structured Output; der deterministische `node_patch_applier`
(CONTRACT_BUNDLE) schreibt sie mit Pfad-Allowlist und Secret-Scan.

#### 4.2 `agent_domain_builder`

**Rolle:** Genau ein Inkrement (`INCREMENT_ID`) implementieren.

**Invarianten:**
- `api` → `application` → `domain`; `api` darf `persistence`/`@Entity` **nie**
  direkt sehen.
- `@Transactional` nur in `application`; Domain Events via Outbox.
- Java 21: `record` für DTOs/Value Objects/Events.
- Constructor Injection; `jakarta.*` only; SLF4J/JBoss Logging (kein `System.out`).
- JPA: `FetchType.LAZY` auf `@OneToMany`/`@ManyToMany`, `JOIN FETCH`/`@EntityGraph`.
- Nur `target_packages` unter `src/main/**`; **nie** `pom.xml`,
  `contracts/**`, `db/migration/**`, `src/test/**`.

**Output:** `outcome ∈ {PATCH_READY, BLOCKED}`, `unified_diff`, `rationale`.

**Exploration-Guard (Prompt):**
> „Read pom.xml and the contract files referenced in the input ONCE … If a
> blocker is found … immediately call submit_result with outcome=BLOCKED and
> stop exploring."

**Output-Disziplin:**
> „You MUST call submit_result exactly once before finishing, even when
> blocked. A text-only summary without a submit_result call is a failure."

Das ist die direkte Antwort auf das beobachtete `BLOCKED`-Verhalten
([16 Blocker-Recovery](16-blocker-recovery.md)).

#### 4.3 `agent_quality_evaluator`

**Rolle:** Unabhängiger Reviewer im Evaluator-Optimizer-Loop, strikt read-only.

| Dimension | Finding-Kategorie | Regel |
|---|---|---|
| Anti-Duplikation | `CLONE_DETECTED` | Kopierte Blöcke / Reimplementierung von Shared Assets |
| Einfachheit | `OVER_ENGINEERING`, `UNNECESSARY_ABSTRACTION` | Single-Impl-Interfaces, leere Wrapper |
| Fehlerbehandlung | `ERROR_MASKING` | leere `catch`, generische `RuntimeException` |
| Wartbarkeit | `LONG_STATEMENT`, `TEST_SMELL` | komplexe Methoden, fehlendes AAA |

**Entscheidungsregel:** `NEEDS_REFACTORING` nur mit konkretem `file` + `line`
+ `refactoring_hint`. Kosmetik ist kein Finding.

**Output:** `outcome ∈ {ACCEPTABLE, NEEDS_REFACTORING}`, `findings[]`,
`rationale`.

#### 4.4 `agent_test_writer`

**Rolle:** Tests unter `src/test/java/**` (SPECIFICATION-Modus).

**Test-Pyramide:**
- Domain/Application: JUnit 5 + AssertJ, keine Container.
- API: `@WebMvcTest`/`@QuarkusTest`, Statuscodes, 400, 409, ProblemDetail.
- Persistenz/Messaging: Testcontainers (PostgreSQL/Kafka) + echte Flyway-Migration.

**Runtime-Guards:** N+1-Query-Guard (`QueryCountHolder`, max
`MAX_QUERIES_PER_OPERATION`), Kafka-Idempotenz/DLQ.

**Verbotene Smells:** leere Tests, Assertion-Roulette (> 4 Assertions),
`@Disabled`, `@Ignore`, `Thread.sleep` (statt Awaitility).

**Output:** `outcome ∈ {TESTS_READY, BLOCKED}`, `unified_diff`, `rationale`.

#### 4.5 `agent_pr_documenter`

**Rolle:** PR-Text ausschließlich aus verifizierten Daten (Gate-Report,
Contracts, Inkrement-Zusammenfassung). Keine Erfindungen.

**Output:** `outcome = PR_DOC_READY`, `pr_documentation {title,
markdown_body, risk_summary?}`, `rationale`.

### 5. Modell-Auswahl (Ist)

Es gibt **keine** Tier-Auflösung im Code. Praktisch gilt:

| Feld | Wirkung |
|---|---|
| `model: ""` | Engine-Default (`engine.model.id`, z. B. `gpt-4o-mini`) |
| `model: "..."` | explizites Modell für diesen Agenten |
| `temperature` | 0.0 für Reviewer/Validator, 0.1 für Code-Generierung, 0.2 für Doku |
| `maxTokens` | 8k (Doku) … 64k (Domain Builder) |
| `maxTurns` | 2 (Intake-Validator) … 60 (Domain Builder) |
| `maxCost` | USD-Obergrenze, sofern der Runner sie durchsetzt |

**Design-Empfehlung (Spec):** Tiers als Registry-Metadaten einführen, nicht
als Agent-Feld — dann bleibt das Agenten-JSON portabel. Siehe
`docs/temp/factory/phase_0_*.md` (Tier-Tabelle) als Zielbild.

### 6. Tools & Berechtigungen

#### 6.1 Tool-Allowlist

`tools` ist eine **Allowlist** (leer = keine Tools). Die schreibenden Agenten
haben `write`/`edit`/`shell`; die Factory-JSON-Agenten bewusst nur Lesetools.
Der eigentliche Schreibpfad ist:

```
agent (read-only) → unified_diff → node_patch_applier → Workspace
```

#### 6.2 Permission-Rules

`permissions` ist eine Liste von Rule-Objekten (`action`, `resource`,
`effect`). Defaults liegen in `qoc-config/permissions/defaults.yaml`
(`least-privilege`). Im Zweifel: `"permissions": []` bedeutet
„Engine-Default", nicht „alles erlaubt".

#### 6.3 RBAC

`rolesAllowed` wird beim Import in den Unified Store übernommen und vom
`DefaultNodeDispatcher.agentAllowed()` geprüft:

- `["*"]` → alle
- leer → nur Owner + Admin
- Admin → immer

#### 6.4 Guardrails

`guardrailsInput`/`guardrailsOutput` referenzieren Regeln aus
`qoc-config/guardrails/guardrails.yaml` (PII-Redaktion, Secret-Scan). Der
globale Guardrail-Lauf ist unabhängig von `tools`.

### 7. Prompt-Konventionen (Best Practices aus den 14 Dateien)

1. **Rollenkopf** in Backticks: „You are the \`agent_x\` of a hybrid Java
   Enterprise Software Factory."
2. **RULES & INVARIANTS** nummeriert, jeder Punkt prüfbar.
3. **Keine Schwellenwerte duplizieren** — sie gehören in
   `factory-policy.yaml`/`execution_policy.yaml` und werden über
   `{{PLACEHOLDER}}` injiziert (Zielbild; aktuell teils hartkodiert).
4. **OUTPUT FORMAT** mit exaktem Schema und `submit_result`-Pflicht.
5. **EXPLORATION GUARD** gegen Token-Verbrennung (nur Domain Builder).
6. **MANDATORY OUTPUT** gegen stille Fehlschläge ohne Ergebnis.
7. Sprachlich konsistent Englisch (Prompts) / Deutsch (Doku).

### 8. Checkliste für neue Agenten

- [ ] `id` = Dateiname ohne `.json`, Präfix `agent_`.
- [ ] `rolesAllowed` gesetzt (Default `["*"]` nur für Factory-Pool).
- [ ] `tools` minimal; Schreiben nur wenn kein Patch-Applier dazwischen liegt.
- [ ] `jsonOutput: true` + `responseSchema` mit `additionalProperties: false`.
- [ ] `responseSchema.required` deckt alle vom Workflow konsumierten Felder ab.
- [ ] Enum-Werte exakt wie in den Edge-Conditions ([05](05-workflow-overview.md)).
- [ ] `maxTurns`/`maxTokens`/`maxCost` gesetzt.
- [ ] Prompt enthält OUTPUT FORMAT + MANDATORY OUTPUT.
- [ ] `ownerId: "factory"`.
- [ ] Test: `AgentJsonSchemaTest`/Round-trip über `AgentStoreResource`.

### 9. Bekannte Abweichungen

| Punkt | Ist | Ziel |
|---|---|---|
| `modelTier` | fehlt | Registry-Metadaten |
| `forbiddenActions` | fehlt | optional als Guardrail-Regeln |
| `systemPromptRef` | fehlt (inline) | externe Prompt-Dateien für Versionierung |
| `maxCost` | nur teilweise durchgesetzt | BudgetGuard pro Agent |
| Schreibende Agenten | nicht im Combined-Workflow | bewusst; bei Bedarf eigener Pfad |

---

## 07 — Handoff-Formate (Envelope, Agent-, Contract-, Gate-Output)

> **Status:** implementiert (Envelope-Validator + Gate-Output) · Teile Spec-only
> **Quelle der Wahrheit:**
> [`qoc-config/schemas/workflow-envelope.schema.json`](../../../qoc-config/schemas/workflow-envelope.schema.json),
> [`qoc-config/schemas/subagent-execution-handoff.llm-subset.json`](../../../qoc-config/schemas/subagent-execution-handoff.llm-subset.json),
> [`workflow-runner/.../validation/WorkflowEnvelopeValidator.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/validation/WorkflowEnvelopeValidator.java),
> [`workflow-runner/.../factory/gate/GateSupport.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateSupport.java)
> **Lesereihenfolge:** nach [06 Agents](06-agent-definitions.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md) (Status/Fehlercodes)

### 1. Warum Handoffs?

Jeder Node gibt **zwei** Dinge weiter:

1. `NodeResult.text` — kurzer Klartext (Menschen/Logs),
2. `NodeResult.structured` — `Map<String,Object>`, das die nächsten Nodes
   konsumieren (`ctx.setNodeOutput(nodeId, structured)`).

Ein „Handoff" ist ein **vertraglich zugesichertes** `structured`-Objekt. Die
Edges prüfen Felder daraus (z. B. `status == 'VALID'`). Details zur
Condition-Auswertung: [09](09-error-handling.md) §6.

### 2. Basis-Envelope (`workflow-envelope.schema.json`)

#### 2.1 Pflichtfelder (Validator, nicht nur Schema)

`WorkflowEnvelopeValidator.validate()` erzwingt:

| Feld | Regel | Quelle |
|---|---|---|
| `schema_version` | String, `^\d+\.\d+\.\d+$` | BaseEnvelope |
| `run_id` | String, min. 8 Zeichen | BaseEnvelope |
| `timestamp_utc` | String (ISO-8601) | BaseEnvelope |
| `producer` | String, min. 2 Zeichen | BaseEnvelope |
| `status` | einer der 11 `GlobalStatus` | BaseEnvelope |
| `workflow_type` | String (Enum im Schema) | WorkflowState |
| `workspace` | Objekt | WorkflowState |
| `artifacts` | Array | WorkflowState |
| `budgets` | Objekt mit **12** Pflichtfeldern | WorkflowState |

#### 2.2 Optional

`correlation_id`, `error_code` (Muster `^ERR_[A-Z0-9_]+$`),
`error_fingerprint`, `message`, `active_workflow`.

#### 2.3 Budget-Snapshot (12 Pflichtfelder)

```json
{
  "current_workflow_iterations": 4,
  "max_workflow_iterations": 12,
  "tokens_used": 42000,
  "max_tokens": 450000,
  "cost_usd_used": 0.35,
  "max_cost_usd": 15.0,
  "tool_calls_used": 18,
  "max_tool_calls": 120,
  "subagent_invocations_used": 3,
  "max_subagent_invocations": 18,
  "elapsed_seconds": 180.0,
  "max_wall_clock_seconds": 2400
}
```

> **Pitfall:** Fehlt *ein* Budget-Feld, wirft der Validator
> `ContractViolationException` (`$.budgets.<feld>`, `required_missing`).
> Producer müssen den Snapshot vollständig liefern.

#### 2.4 `workflow_type`-Enum

`MIGRATION`, `BROWNFIELD_EXTENSION`, `GREENFIELD`, `CVE_REMEDIATION`,
`REFACTORING_HEALTH`, `GOLDEN_PATH_STANDARDIZATION`, `STRANGLER_DECOUPLING`,
`TEST_COVERAGE_BOOST`.

### 3. `SubagentExecutionHandoff`

Es gibt **zwei Ebenen**:

#### 3.1 LLM-Subset (das, was der Agent liefert)

Quelle: `subagent-execution-handoff.llm-subset.json`

```jsonc
{
  "outcome": "PATCH_READY",          // agent-spezifisches Enum (Pflicht)
  "rationale": "...",                 // Pflicht
  "risk_tier": "LOW_RISK | MEDIUM_RISK | HIGH_RISK",   // optional
  "contract_artifacts": [             // optional (contract_designer)
    { "kind": "...", "path": "...", "change_type": "...", "breaking_change": false }
  ],
  "transaction_boundary_plan": {      // optional
    "write_operations": [], "read_operations": [],
    "transactional_resources": [], "outbox_pattern": true,
    "idempotency": "..."
  },
  "unified_diff": "--- a/...\n+++ b/...",   // optional/null
  "synthesized_recipe": null,
  "quality_review": null,
  "pr_documentation": null
}
```

`additionalProperties: false` — unbekannte Felder sind ein Schema-Verstoß.

#### 3.2 Vollständiger Handoff (deterministisch angereichert)

Der Engine-Teil ergänzt `schema_version`, `run_id`, `timestamp_utc`,
`producer`, `status`, Hashes, Budgets. Diese Felder **darf das LLM nicht
setzen**.

#### 3.3 Agent-spezifische Outcomes

| Agent | `outcome`-Werte | Konsumiert von |
|---|---|---|
| `agent_contract_designer` | `CONTRACT_DEFINED`, `HIGH_RISK_CHANGE` | `decision_contract_risk` (e7a/e7b) |
| `agent_domain_builder` | `PATCH_READY`, `BLOCKED` | `n_apply_code` (e9), `end_non_retryable` (e9b) |
| `agent_test_writer` | `TESTS_READY`, `BLOCKED` | `sub_test_authoring`-Interna |
| `agent_quality_evaluator` | `ACCEPTABLE`, `NEEDS_REFACTORING` | `n_fast_probe` (e13), Rework (e12/e12b) |
| `agent_pr_documenter` | `PR_DOC_READY` | `n_audit` (e20) |
| `agent_policy_intake_validator` | `VALID`, `REJECTED_POLICY`, `MISSING_INPUT` | e1/e1b/e1c |
| `agent_spec_slicer` | `SPEC_COMPLETE`, `SPEC_INCOMPLETE` | e2/e2b |

### 4. `ContractDesignBundle` (Node `n_contracts`)

Das ist der **fachlich reichste** Handoff. Er kommt aus
`agent_contract_designer` und geht an `node_patch_applier` (CONTRACT_BUNDLE).

```json
{
  "outcome": "CONTRACT_DEFINED",
  "risk_tier": "MEDIUM_RISK",
  "contract_artifacts": [
    { "kind": "OPENAPI",     "path": "src/main/resources/contracts/openapi/payment-authorization-v1.yaml",
      "change_type": "ADDED", "breaking_change": false },
    { "kind": "AVRO",        "path": "src/main/avro/PaymentAuthorizedEvent.avsc",
      "change_type": "ADDED", "breaking_change": false },
    { "kind": "DB_MIGRATION","path": "src/main/resources/db/migration/V1__create_payment_authorization.sql",
      "change_type": "ADDED", "breaking_change": false }
  ],
  "transaction_boundary_plan": {
    "write_operations": ["PaymentAuthorizationService#authorize"],
    "read_operations": ["PaymentAuthorizationRepository#findById"],
    "transactional_resources": ["PostgreSQL", "Kafka"],
    "outbox_pattern": true,
    "idempotency": "Idempotency-Key header + unique constraint"
  },
  "rationale": "OpenAPI 3.1 with Idempotency-Key, Avro BACKWARD_TRANSITIVE, initial Flyway DDL."
}
```

**Konsum:**
- `decision_contract_risk` liest `n_contracts.output.outcome` und
  `n_contracts.output.risk_tier`.
- `n_apply_contracts` (Patch Applier, `CONTRACT_BUNDLE`) liest
  `contract_artifacts` aus dem Node-Output (Fallback: Input, siehe
  `DefaultNodeDispatcher`).
- `n_increment_dispatcher` und `n_build_loop` lesen `contextRefs` auf
  `n_slicer`, `n_contracts`, `n_assets`.

### 5. `VerificationCascade`-Report (Node `n_verify`)

Der Gate-Output ist **kein** Agenten-Handoff, sondern deterministisch
erzeugt (`GateSupport.structured()`).

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "COMPILE | UNIT_TEST | PERSISTENCE | CONTRACT | ARCHITECTURE | SECURITY | TEST_SMELL | COVERAGE",
  "diagnostics": ["build exited with code 1", "..."],
  "exit_code": 0,
  "metrics": { "tests_run": 42, "tests_failed": 0 }
}
```

> **Ist-Zustand:** `GateSupport` legt Metriken **flach** in das Objekt
> (`out.get(key)`), nicht unter `metrics`. Der Schema-Entwurf
> (`verification-gate-report.schema.json`) sieht `metrics` verschachtelt vor —
> siehe „Bekannte Abweichungen".

#### 5.1 Felder, die die Edges prüfen

| Feld | Verwendet von |
|---|---|
| `gate_status` | `decision_verification` (e17a/e17b/e18/e18b/e18c) |
| `failed_stage` | e18 vs. e18b |
| `budget_ok` | e18/Escalation |
| `fingerprint_count` | e18/Escalation |
| `ping_pong` | e18/Escalation |

> **Wichtig:** `budget_ok`, `fingerprint_count`, `ping_pong` werden nicht von
> jedem Gate gesetzt. Fehlen sie, werten die Conditions sie als „nicht
> erfüllt" → Route in den Default (`end_non_retryable`). Das ist ein
> **bekanntes Risiko** und gehört zur Blocker-Recovery-Arbeit
> ([16](16-blocker-recovery.md)).

### 6. `WorkflowStateEnvelope` (Laufzeit-Kontext)

Das Gesamt-Objekt, das ein Workflow zwischen Nodes trägt. Im Code ist es
`WorkflowContext` (nicht zu verwechseln mit dem JSON-Schema).

| `WorkflowContext`-Feld | Inhalt | Persistenz |
|---|---|---|
| `initialPrompt` | ursprünglicher Auftrag | Journal |
| `nodeOutputs` | Map Node-ID → `structured`/Text | Journal |
| `workflowState` | Key/Value (z. B. `lastResult`, `lastStatus`) | Journal |
| `artifacts` | `ArtifactRef`-Map | Journal |
| `contextInclude`/`contextExclude` | Fokus-Steuerung | transient |
| `completedNodes` | Liste | Snapshot |

Persistiert über `WorkflowRunJournal` (Event-Sourcing) und
`WorkflowRunSnapshot` (Recovery). Details: [14](14-context-execution-policy.md).

#### 6.1 `ArtifactRef`

```json
{
  "artifact_id": "art-openapi-v1",
  "kind": "OPENAPI",
  "uri": "artifact://openapi/payment-authorization-v1",
  "sha256": "…64 hex…",
  "media_type": "application/yaml"
}
```

Artefakte werden über `artifact:<id>` in `contextRefs` referenziert
(siehe `ContextAssembler.appendFocused`).

### 7. Handoff-Matrix (wer liefert was an wen)

| Producer | Consumer | Handoff | Pflichtfelder |
|---|---|---|---|
| `n_intake` | `n_slicer` | Intake-Validation | `outcome`, `validated_job_descriptor` |
| `n_slicer` | `n_assets` | Increment-Plan | `outcome`, `increment_plan[]`, `missing_spec_items[]` |
| `n_assets` | `n_scaffold` | Shared-Assets | `outcome`, `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]` |
| `n_scaffold` | `n_rewrite` | Scaffolding | `status`, `scaffolded_files[]`, `template_id` |
| `n_rewrite` | `n_snapshot` | OpenRewrite | `status`, `applied_recipes[]`, `modified_files[]` |
| `n_snapshot` | `n_contracts` | Test-Baseline | `status = SNAPSHOT_CREATED`, `baseline` |
| `n_contracts` | Decision/Applier | ContractDesignBundle | siehe §4 |
| `n_apply_contracts` | `n_contract_validate` | Patch-Result | `status`, `applied_files[]` |
| `n_contract_validate` | `n_increment_dispatcher` | Validation | `status = VALID` |
| `n_increment_dispatcher` | `n_build_loop` | Dispatch | `status`, `increment_id` |
| `n_build_loop` | `n_apply_code` | SubagentExecutionHandoff | `outcome`, `unified_diff`, `rationale` |
| `n_apply_code` | `n_tests` | Patch-Result | `status = PATCH_APPLIED` |
| `n_tests` | `n_quality` | Test-Authoring | `status = SUCCESS` |
| `n_quality` | `n_fast_probe` | Review | `outcome`, `findings[]` |
| `n_fast_probe` | `n_verify`/Dispatcher | Compile-Gate | `gate_status`, `status` |
| `n_verify` | `decision_verification` | Gate-Report | `gate_status`, `failed_stage` |
| `n_risk` | `n_pr_doc`/`n_hitl_pr` | Risk-Classification | `status = CLASSIFIED`, `hitl_required` |
| `n_pr_doc` | `n_audit` | PR-Doku | `outcome = PR_DOC_READY`, `pr_documentation` |
| `n_audit` | `n_telemetry` | Audit/PR | `status = PR_CREATED` |

### 8. Validierungsregeln für Producer (Checkliste)

1. **Nie** Envelope-Felder vom LLM erzeugen lassen — nur das LLM-Subset.
2. `additionalProperties: false` im `responseSchema` erzwingen.
3. Enum-Werte exakt aus der Edge-Bedingung übernehmen.
4. `rationale` immer nicht-leer.
5. `unified_diff` git-kompatibel (`--- a/…`, `+++ b/…`), keine Markdown-Fences.
6. Budget-Snapshot vollständig (12 Felder).
7. `error_code` nur aus `ErrorCode` ([09](09-error-handling.md)).
8. Bei `null`-Werten: Feld weglassen oder explizit `null` (Schema erlaubt es).

### 9. Bekannte Abweichungen

| Punkt | Ist | Ziel |
|---|---|---|
| Gate-Metriken | flach im Structured-Output | `metrics`-Objekt gemäß Schema |
| `verification-gate-report.schema.json` | existiert nur als Spec in `docs/factory/json_schemas.md` | als Datei in `qoc-config/schemas/` ablegen |
| Agent-Handoffs | `agent_id` nicht im LLM-Subset | Engine ergänzt; Doku angleichen |
| `artifact_ref` in `contract_artifacts` | optional, meist weggelassen | Pflicht bei großen Artefakten |
| `budget_ok`/`fingerprint_count`/`ping_pong` | nicht von jedem Gate gesetzt | zentral im Runner berechnen |

---

## 08 — Deterministische Nodes: Katalog, Ein-/Ausgaben, Exit-Codes

> **Status:** implementiert · 15 deterministische Node-Typen (+ 6 Gate-Typen)
> **Quelle der Wahrheit:**
> [`factory/`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/),
> [`DefaultNodeDispatcher`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java),
> [`registries/node_registry.yaml`](../../../qoc-config/registries/node_registry.yaml)
> **Lesereihenfolge:** nach [07 Handoffs](07-handoff-formats.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md), [10 Quality Gates](10-quality-gates.md)

### 1. Mechanik

#### 1.1 Handler-Registrierung

Jeder deterministische Node ist ein `NodeHandler`:

```java
NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                  WorkflowContext ctx, String input)
```

Registriert über das **NodeContributor-SPI** (`ServiceLoader`):

| Contributor | Nodes |
|---|---|
| `FactoryIntakeContributor` | `policy_intake_validator`, `spec_completeness_and_slicer`, `shared_asset_discovery` |
| `FactoryScaffoldContributor` | `deterministic_scaffolder`, `openrewrite_executor`, `test_integrity_snapshot`, `contract_validator`, `increment_dispatcher` |
| `FactoryPatchContributor` | `patch_applier` |
| `GateNodeContributor` | 6 Gates |
| `GovernanceDeliveryNodeContributor` | `policy_risk_classifier`, `audit_logger_and_pr_creator`, `telemetry_collector` |

Jede ID existiert **zweimal**: mit `node_`-Präfix (kanonisch) und ohne
(Alias). Beide zeigen auf denselben Handler.

#### 1.2 Input-Auflösung

Deterministische Nodes lesen ihre Parameter aus **zwei Quellen**, gemerged
(`GateOptions.from` / `mcpOptions`):

1. JSON-Input des Vorgängers (Runtime-Daten),
2. `node.data.mcpArgs` (statische Konfiguration, überschreibt).

Zusätzlich injiziert der Runner `contextRefs` in den Input
([14](14-context-execution-policy.md)).

#### 1.3 Output-Konvention

- `ctx.setNodeOutput(node.id(), structured)` — für Folge-Nodes sichtbar.
- `NodeResult.text` — kurzer Status (z. B. `"PATCH_APPLIED"`).
- `NodeResult.structured` — Map mit `status`/`outcome`/Feldern.
- `NodeResult.globalStatus` — kanonischer `GlobalStatus` ([09](09-error-handling.md)).
- `NodeResult.errorCode`/`errorFingerprint` — für Gates/Retries.

> ⚠️ **Zentrale Falle:** Edge-Conditions der Form `status == 'X'` lesen
> `ctx.lastStatus`, das **nur** aus `structured["status"]` oder aus Text der
> Form `status: X` gesetzt wird. Nodes, die nur `outcome` liefern (Scaffolder,
> PatchApplier, OpenRewrite, IncrementDispatcher, RiskClassifier, Audit), setzen
> `lastStatus` **nicht**. Details + Risiken: §5.4.

### 2. Intake & Analyse

#### 2.1 `node_policy_intake_validator`

**Quelle:** `factory/intake/PolicyIntakeValidator.java`

| | |
|---|---|
| Zweck | Job-Descriptor syntaktisch + Policy prüfen, Initial-Risiko |
| Eingaben | `ticket_payload`/Job-JSON; optional `policy_rules` |
| Ausgaben | `outcome`, `initial_risk_tier`, `validated_job_descriptor`, `missing_fields[]`, `policy_violations[]`, `rationale` |
| Exit | `VALID` → SUCCESS; `MISSING_INPUT` → AWAITING_INPUT; `REJECTED_POLICY` → POLICY_REJECTED |
| Edge | e1 / e1c / e1b |

**Risiko-Klassifikation (deterministisch):** `db_engine_profile != NONE` oder
`auth`/`*-db`-Modul → `MEDIUM_RISK`/`HIGH_RISK`; sonst `LOW_RISK`.

> **Debug-Leiche:** `DefaultNodeDispatcher.dispatchPolicyIntakeValidator`
> schreibt `/tmp/intake-debug.txt`. Muss vor Produktion entfernt werden.

#### 2.2 `node_spec_completeness_and_slicer`

**Quelle:** `factory/slicer/SpecCompletenessAndSlicer.java`

| | |
|---|---|
| Zweck | Spec-Vollständigkeit prüfen, Increment-Plan erzeugen |
| Eingaben | `service_spec_ref` (top-level oder **nested** in `validated_job_descriptor`), `base_package` |
| Ausgaben | `outcome`, `missing_spec_items[]`, `increment_plan[]`, `rationale` |
| Exit | `SPEC_COMPLETE` → SUCCESS; `SPEC_INCOMPLETE` → AWAITING_INPUT |
| Edge | e2 / e2b |

**`increment_plan[]`-Element:**

```json
{
  "increment_id": "INC-01",
  "sequence": 1,
  "title": "Kern-Aggregat, Repository & Flyway-Schema",
  "layer_focus": ["DOMAIN", "PERSISTENCE"],
  "use_case_ids": ["UC-01"],
  "depends_on": [],
  "target_packages": ["com.enterprise.payments.auth.domain"],
  "increment_status": "PLANNED",
  "retry_count": 0
}
```

#### 2.3 `node_shared_asset_discovery`

**Quelle:** `factory/sharedassets/SharedAssetDiscovery.java`

| | |
|---|---|
| Zweck | Wiederverwendbare Libs, BOM-Versionen, Reuse-Kandidaten |
| Eingaben | Workspace/Projektkontext |
| Ausgaben | `outcome`, `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]`, `rationale` |
| Exit | `ANALYZED` → SUCCESS |
| Edge | e5 |

Default-BOMs: `spring-boot: 3.3.5`, `java: 21`, `archunit: 1.3.0`.

### 3. Scaffolding & Transformation

#### 3.1 `node_deterministic_scaffolder`

**Quelle:** `factory/scaffold/Scaffolder.java`

| | |
|---|---|
| Zweck | Projektgerüst aus Mustache-Templates rendern |
| Eingaben | `template_id`, `service_name`, `base_package`, `bom_versions{}`, `template_root` (Fallback: `engine.scaffold.templates-dir` → `$ENGINE_FACTORY_DATA_DIR/templates` → `./qoc-config/templates` → `./factory-data/templates`) |
| Ausgaben | `outcome`, `template_id`, `scaffolded_files[]`, `initial_archunit_rules[]`, optional `conflict_details` |
| Exit | `SCAFFOLDED` → SUCCESS_WITH_CHANGES; `TEMPLATE_CONFLICT` → FAILED/RETRYABLE |
| Edge | e3 (`status == 'SCAFFOLDED'`) ⚠️ |

**Idempotenz (implementiert):** Existiert eine Zieldatei mit **identischem**
Inhalt, gilt sie als bereits gescaffoldet (kein Konflikt, kein Overwrite).
Abweichender Inhalt → `TEMPLATE_CONFLICT`. Geschrieben wird nur, wenn die
Datei fehlt.

**Template-Beispiel:** `qoc-config/templates/spring-boot-service/`
(`pom.xml.tmpl`, `Application.java.tmpl`, `HealthController.java.tmpl`,
`ArchitectureTest.java.tmpl`, `README.md.tmpl`).

#### 3.2 `node_openrewrite_executor`

**Quelle:** `factory/openrewrite/OpenRewriteExecutor.java`

| | |
|---|---|
| Zweck | Standard-Transformationen (Java 21, Jakarta, JUnit 5) |
| Eingaben | `workspace_path`, `recipe_list[]` |
| Ausgaben | `outcome`, `applied_recipes[]`, `changed_files[]`, `rationale` |
| Exit | `APPLIED_WITH_CHANGES` → SUCCESS_WITH_CHANGES; `NO_CHANGES_NEEDED` → SUCCESS_NO_CHANGES; `RECIPE_EXECUTION_ERROR` → RETRYABLE |
| Edge | e4 (`status == 'APPLIED_WITH_CHANGES' \|\| status == 'NO_CHANGES_NEEDED'`) ⚠️ |

**Ist-Hinweis:** Der Executor ist ein **Stub/Proxy** (kein echter OpenRewrite-
Lauf). Siehe `docs/factory/factory-master-index.md` (Risiko „LST-Genauigkeit").

#### 3.3 `node_test_integrity_snapshot`

**Quelle:** `factory/testintegrity/TestIntegritySnapshot.java`

| | |
|---|---|
| Zweck | Manipulationssichere Test-Baseline |
| Eingaben | `workspace_path`, `test_source_sets[]`, `baseline_path` |
| Ausgaben | `outcome` (= `SNAPSHOT_CREATED`), `baseline_id`, `aggregate_test_sha256`, `test_file_hashes[]`, `build_test_excludes[]`, `active_test_count`, `existing_disabled_count` |
| Datei | `<workspace>/test_integrity_baseline.json` |
| Exit | `SNAPSHOT_CREATED` → SUCCESS; `SNAPSHOT_FAILED` → FAILED/RETRYABLE |
| Edge | e5b (`status == 'SNAPSHOT_CREATED'`) ⚠️ |

Basis für Gate 1 ([10](10-quality-gates.md)).

### 4. Contract & Increment

#### 4.1 `node_patch_applier`

**Quelle:** `factory/patch/PatchApplier.java` (18 KB, umfangreichster Node)

| | |
|---|---|
| Modi | `UNIFIED_DIFF` (Default), `CONTRACT_BUNDLE` |
| Eingaben | `workspace_path`, `candidate_patch`/`patch`, `path_allowlist[]`, `mode`, `contract_artifacts[]` |
| Ausgaben | `outcome`, `patch_status`, `applied_files[]`, ggf. `violated_paths[]`, `conflict_details` |
| Exit | `PATCH_APPLIED` → SUCCESS_WITH_CHANGES; `PATH_POLICY_VIOLATION` → POLICY_REJECTED + `ERR_POLICY_VIOLATION`; `PATCH_CONFLICT` → RETRYABLE |
| Edge | e8/e8_fail, e10/e10_fail (`status == ...`) ⚠️ |

**Guard-Mechanik:**
1. Pfad-Allowlist (relative Pfade, `..` verboten, Workspace-Root erzwungen).
2. `git apply --check` vor dem Anwenden.
3. Secret-Scan (`SecretScanner`) im Greenfield-Modus.
4. Kein Schreiben außerhalb `workspace_path`.

**CONTRACT_BUNDLE:** liest `contract_artifacts` aus `opts` → Context →
Initial-Input (Fallback-Kette) und legt fehlende Dateien an (Platzhalter).

#### 4.2 `node_contract_validator`

**Quelle:** `factory/contractvalidator/ContractValidator.java` + `factory/ContractValidator.java`

| | |
|---|---|
| Zweck | OpenAPI/Avro/SQL-Dry-Run |
| Eingaben | `contract_artifacts[]` (Fallback: `n_contracts`-Output) |
| Ausgaben | `status`, `outcome`, `errors[]`, `rationale` |
| Exit | `VALID` → SUCCESS; `INVALID` → RETRYABLE (bis 2× zurück zu `n_contracts`) |
| Edge | e8b/e8c/e8d |

#### 4.3 `node_increment_dispatcher`

**Quelle:** `factory/incrementdispatcher/IncrementDispatcher.java`

| | |
|---|---|
| Zweck | Nächstes `PLANNED`-Inkrement mit erfüllten `depends_on` wählen |
| Eingaben | `increment_plan[]`, `completed_increments[]` |
| Ausgaben | `status`, `active_increment_id`, `outcome`, `rationale` |
| Exit | `DISPATCHED` (auch wenn **keine** ID vergeben wird!) |
| Edge | e8e |

> ⚠️ **Bekanntes Problem:** Sind alle Inkremente erledigt, liefert der Node
> weiterhin `DISPATCHED` mit `active_increment_id=""`. Der Workflow fragt
> `all_increments_completed` in e15/e16 ab, aber dieser Wert wird nicht
> deterministisch gesetzt. Siehe §5.4.

### 5. Gate-Nodes (Übersicht — Details in [10](10-quality-gates.md))

| Node | Stufe | Prüft | `failed_stage` | Fehlercode |
|---|---|---|---|---|
| `gate_test_integrity` | 1 | Baseline-Hashes, `@Disabled`, Excludes | `TEST_INTEGRITY` | `ERR_REWARD_HACKING` |
| `gate_compile_and_unit` | 2 | `mvn compile` + Unit-Tests | `COMPILE`/`UNIT_TEST` | `ERR_COMPILE_API` / `ERR_TEST_ASSERTION` |
| `gate_persistence_and_integration` | 3 | Flyway-Dry-Run + Testcontainers, Query-Count | `PERSISTENCE` | `ERR_SCHEMA_CONFLICT` / `ERR_N_PLUS_ONE_QUERY` |
| `gate_contract_compatibility` | 4 | `openapi-diff`, `buf breaking` | `CONTRACT` | `ERR_CONTRACT_BREAK` |
| `gate_architecture_and_quality` | 5 | ArchUnit, Clone-Detector, Smells | `ARCHITECTURE` | `ERR_ARCHUNIT_VIOLATION` / `ERR_SMELL_OR_CLONE` |
| `gate_security_supply_chain` | 6 | dependency-check, semgrep, Lizenzen | `SECURITY` | `ERR_CVE_CRITICAL` / `ERR_POLICY_VIOLATION` |

Gemeinsamer Output (`GateSupport`):

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "COMPILE",
  "diagnostics": ["..."],
  "<metrik>": "..."
}
```

### 6. Governance & Delivery

#### 6.1 `node_policy_risk_classifier`

**Quelle:** `factory/governance/PolicyRiskClassifier.java`

| | |
|---|---|
| Zweck | Risiko + Reviewer-Rollen aus `factory-policy.yaml` |
| Eingaben | `changed_files[]`/Diff, Contract-Events |
| Ausgaben | `final_risk_tier`, `required_approver_roles[]`, `triggered_rules[]`, `diagnostics[]` |
| Exit | `LOW_RISK`/`MEDIUM_RISK` → SUCCESS; `HIGH_RISK` → POLICY_REJECTED |
| Edge | e19a/e19b (`status == 'CLASSIFIED' && !hitl_required`) ⚠️ **nicht gesetzt** |

#### 6.2 `node_audit_logger_and_pr_creator`

**Quelle:** `factory/delivery/AuditLoggerAndPrCreator.java`

| | |
|---|---|
| Zweck | Audit-Record + PR (Git/GitHub) |
| Ausgaben | `audit_id`, `run_id`, `workflow_id`, `risk_tier`, `pr_url`, `diagnostics[]` |
| Exit | SUCCESS; Fehler → Diagnostics + RETRYABLE |
| Edge | e21 (`status == 'PR_CREATED'`) ⚠️ **nicht gesetzt** |

#### 6.0 `node_recovery_applier`

**Quelle:** `factory/recovery/RecoveryApplier.java`

| | |
|---|---|
| Zweck | Recovery-Plan (agent_blocker_resolver) auf WorkflowState anwenden |
| Eingaben | `recovery_plan`, `recovery_count`, `max_recoveries`, `target_node` |
| Ausgaben | `status`, `outcome` (RESCOPED/NEEDS_HUMAN/UNRECOVERABLE), `recovery_count`, `target_node`, `mutated_increments[]`, `deferred_requirements[]`, `rationale` |
| Hard-Cap | `recovery_count >= max_recoveries` (Default 2) → `NEEDS_HUMAN` |
| Exit | `APPLIED` → SUCCESS_WITH_CHANGES; bei Cap → AWAITING_APPROVAL |

#### 6.3 `node_telemetry_collector`

**Quelle:** `factory/delivery/TelemetryCollector.java`

| | |
|---|---|
| Zweck | Laufzeit-, Gate-, Kosten- und Churn-Metriken |
| Ausgaben | `duration_ms`, `gate_error_rate`, `smell_delta`, `churn_vs_copies{churn,copies}`, `costs{token,runner}` |
| Exit | SUCCESS |
| Edge | e22 (bedingungslos) |

### 7. Status-/Feld-Matrix (Ist vs. Edge-Erwartung)

Diese Tabelle ist die wichtigste Prüfliste für Workflow-Änderungen:

| Node | gesetztes `structured`-Feld | Edge erwartet | Match? |
|---|---|---|---|
| `n_intake` | `outcome` | `status` | ❌ (Fallback greift) |
| `n_slicer` | `outcome` | `outcome` | ⚠️ `outcome ==` ist **keine** gültige Condition-Syntax |
| `n_assets` | `outcome` | `outcome` | ⚠️ dito |
| `n_scaffold` | `outcome` | `status` | ❌ |
| `n_rewrite` | `outcome` | `status` | ❌ |
| `n_snapshot` | `outcome` | `status` | ❌ |
| `n_contracts` (agent) | `outcome` | `n_contracts.output.outcome` | ✅ (Decision nutzt erkannte Syntax) |
| `n_apply_contracts` | `outcome`, `patch_status` | `status` | ❌ |
| `n_contract_validate` | `status` | `status` | ✅ |
| `n_increment_dispatcher` | `status` | `status` | ✅ |
| `n_build_loop` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_apply_code` | `outcome`, `patch_status` | `status` | ❌ |
| `n_tests` | `status` (Subworkflow) | `status` | ⚠️ (Subworkflow-Ergebnis) |
| `n_quality` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_fast_probe` | `gate_status` | `status` | ❌ |
| `n_verify` | `gate_status` | `n_verify.output.gate_status` | ✅ |
| `n_risk` | `final_risk_tier` | `status`/`hitl_required` | ❌ |
| `n_pr_doc` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_audit` | `audit_id`, `pr_url` | `status` | ❌ |

**Konsequenz:** Der Graph funktioniert derzeit primär über die
**Fallback-Regel** „erste ausgehende Edge", nicht über die Bedingungen. Das
ist ein Risiko für jede Umsortierung der Edges. Empfehlung: Conditions auf die
tatsächlich gesetzten Felder umstellen (`<node>.output.outcome == '...'`) oder
die Nodes auf `status` vereinheitlichen.

#### 7.1 Condition-Syntax (Ist)

`ConditionEvaluator` unterstützt:

| Form | Beispiel |
|---|---|
| `state.<key> == 'x'` | `state.contract_impact == 'external'` |
| `status == 'x'` | Alias auf `lastStatus` |
| `<node>.output == 'x'` | `n_verify.output == 'PASS'` |
| `<node>.output.<field> == 'x'` | `n_verify.output.gate_status == 'PASS'` |
| Legacy-String-Ops | `contains:foo`, `notcontains:`, `starts:`, `equals:`, `truthy:`, `falsy:` |

**Nicht** unterstützt: `outcome == 'x'`, `&&`/`||`-Kombinationen,
Klammern, `!`-Negation. Die kombinierten Conditions in e18/e18b/e18c
(mit `&&`, `||`, `!`) werden vom Evaluator **nicht** als boolescher Ausdruck
geparst — sie fallen in den String-Fallback und liefern `false`.

### 8. Bekannte Abweichungen (priorisiert)

| # | Problem | Wirkung | Empfehlung |
|---|---|---|---|
| 1 | `/tmp/intake-debug.txt` | Debug-Artefakt pro Lauf | entfernen |
| 2 | `outcome ==`-Conditions | werden nie ausgewertet | auf `node_x.output.outcome` umstellen |
| 3 | `status ==`-Conditions ohne `status`-Feld | Fallback auf erste Edge | Nodes vereinheitlichen oder Conditions anpassen |
| 4 | `&&`/`\|\|`/`!` in Conditions | immer `false` | Mini-Parser oder separate Decision-Nodes |
| 5 | `hitl_required` fehlt im Risk-Output | HITL-PR nie erreicht | Feld setzen |
| 6 | `all_increments_completed` nicht gesetzt | Loop-Ende unklar | aus `increment_plan`+`completed_increments` berechnen |
| 7 | OpenRewrite-Stub | keine echten Transformationen | echtes OpenRewrite anbinden |
| 8 | Gate-Metriken flach | Schema-Abweichung | `metrics`-Objekt |

Die Punkte 2–6 sind **funktional kritisch** für den Combined-Workflow und
gehören zur Blocker-Recovery-Arbeit ([16](16-blocker-recovery.md)).

---

## 09 — Error-Handling: Statusmodell, Fehlercodes, Budgets, Retries

> **Status:** implementiert (Enums, Guard, Fingerprint) · HITL-Routing teilweise
> **Quelle der Wahrheit:**
> [`model/GlobalStatus.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/GlobalStatus.java),
> [`model/ErrorCode.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/ErrorCode.java),
> [`model/ErrorFingerprint.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/ErrorFingerprint.java),
> [`policy/ExecutionPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/ExecutionPolicy.java),
> [`runner/WorkflowPolicyGate.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowPolicyGate.java),
> [`qoc-config/policies/`](../../../qoc-config/policies/)
> **Lesereihenfolge:** **zuerst** (Grundlage für 05, 07, 08, 12–14, 16)
> **Abhängig:** keine

### 1. Leitprinzip

> **Fail-Loud, Triage-First, Human-on-Ambiguity.**

1. **Fail-Loud:** Kein stilles Verschlucken. Jeder Fehler trägt Status,
   Code, Message und — wo möglich — Fingerprint.
2. **Triage-First:** Erst deterministisch klassifizieren, dann (nur falls
   nötig) ein LLM einbeziehen.
3. **Human-on-Ambiguity:** Uneindeutige Fälle gehen an einen Menschen
   (`AWAITING_APPROVAL`/`AWAITING_INPUT`), nicht in eine Rate-Schleife.

Quelle des Konzepts (ausführlich):
[`../factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md).

### 2. Das 4-Stufen-Eskalationsmodell

```
Stufe 1  Deterministischer Guard     Budget, Fingerprint, Ping-Pong   → sofortiger Abbruch/Stop
Stufe 2  Node-lokale Recovery        Retry mit Hinweis (gleicher Node) → 1–2 Versuche
Stufe 3  Agenten-Triage              agent_blocker_resolver / gap_fixer → Re-Scope oder HITL
Stufe 4  Human-in-the-Loop           HITL-Node (approve/reject)         → Fortsetzung oder Ende
```

**Ist-Stand:**

| Stufe | Implementiert? | Ort |
|---|---|---|
| 1 | ✅ | `WorkflowPolicyGate`, `BudgetGuard`, `ErrorFingerprint` |
| 2 | ✅ (Graph-Edges + Retry-Zähler) | `n_quality` → `n_build_loop` (max 2), `n_verify` → Rework |
| 3 | ❌ | geplant: `agent_blocker_resolver` ([16](16-blocker-recovery.md)) |
| 4 | ✅ (HITL-Nodes) | `n_hitl_contracts`, `n_hitl_pr`, `n_hitl_escalation` |

### 3. `GlobalStatus` — 11 kanonische Werte

Enum: `de.augmentia.qoc.workflowrunner.model.GlobalStatus`

| # | Status | Gruppe | Bedeutung | Erlaubte Folgeaktion |
|---|---|---|---|---|
| 1 | `SUCCESS` | Erfolg | Abgeschlossen ohne Änderung | nächster Schritt |
| 2 | `SUCCESS_WITH_CHANGES` | Erfolg | Abgeschlossen mit Änderungen | nächster Schritt / Verifikation |
| 3 | `SUCCESS_NO_CHANGES` | Erfolg | Nichts zu tun | nächster relevanter Schritt |
| 4 | `RETRYABLE_FAILURE` | Fehler | durch Nacharbeit behebbar | Retry gemäß Policy |
| 5 | `NON_RETRYABLE_FAILURE` | Fehler | struktureller Defekt / Reward Hacking | harter Abbruch + Alert |
| 6 | `POLICY_REJECTED` | Governance | Richtlinienverstoß | Abbruch / Compliance |
| 7 | `AWAITING_APPROVAL` | HITL | Freigabe erforderlich | Pause bis Entscheidung |
| 8 | `AWAITING_INPUT` | HITL | Kontext unvollständig | Pause + Rückfrage |
| 9 | `BUDGET_EXCEEDED` | Limit | Budget erreicht | kontrolliert beenden |
| 10 | `TIMEOUT` | Limit | Zeitlimit überschritten | Abbruch + Teilstand |
| 11 | `CANCELLED` | Steuerung | expliziter Abbruch | sauberes Ende + Audit |

#### 3.1 Mapping auf `NodeResult`

`NodeResult` hat zwei Sichten, die synchron gehalten werden:

| `NodeResult.Status` | Default-`GlobalStatus` | Bedeutung |
|---|---|---|
| `COMPLETED` | `SUCCESS` | Node fertig |
| `PAUSED` | `AWAITING_APPROVAL` | HITL-Pause |
| `FAILED` | `RETRYABLE_FAILURE` | Node-Fehler |

Explizite Gates setzen `GlobalStatus` direkt (z. B. PATH_POLICY_VIOLATION →
`POLICY_REJECTED`).

### 4. `ErrorCode` — 11 kanonische Codes

Enum: `de.augmentia.qoc.workflowrunner.model.ErrorCode`

| Code | Status | Retry? | Ursache | Standard-Recovery |
|---|---|---|---|---|
| `ERR_REWARD_HACKING` | `NON_RETRYABLE_FAILURE` | ❌ | Test gelöscht/`@Disabled`/Excludes geändert | harter Abbruch, Branch verwerfen, Audit |
| `ERR_CIRCULAR_DEPS` | `NON_RETRYABLE_FAILURE` | ❌ | zirkuläre Modulabhängigkeiten | Abbruch + Architektur-Eskalation |
| `ERR_COMPILE_API` | `RETRYABLE_FAILURE` | ✅ | inkompatible API / fehlender Import | `agent_gap_fixer` mit Compiler-Log |
| `ERR_TEST_ASSERTION` | `RETRYABLE_FAILURE` | ✅ | fachlicher Test fehlgeschlagen | Diagnose an Subagent; ggf. `AWAITING_INPUT` |
| `ERR_N_PLUS_ONE_QUERY` | `RETRYABLE_FAILURE` | ✅ | zu viele SQL-Statements | JPA-Fetch/Query-Optimierung |
| `ERR_SCHEMA_CONFLICT` | `AWAITING_APPROVAL` | ❌ | inkonsistente Flyway/Liquibase-Änderung | Architekten-/DBA-Checkpoint |
| `ERR_CONTRACT_BREAK` | `RETRYABLE_FAILURE` | ✅ | unbeabsichtigter OpenAPI/Avro/Proto-Bruch | Kompatibilität wiederherstellen / Major-Pfad |
| `ERR_ARCHUNIT_VIOLATION` | `RETRYABLE_FAILURE` | ✅ | Schichtverletzung/Zyklus | Refactoring + erneuter Lauf |
| `ERR_SMELL_OR_CLONE` | `RETRYABLE_FAILURE` | ✅ | neue Klone ≥ 5 Zeilen oder Smell-Zuwachs | Konsolidierung |
| `ERR_CVE_CRITICAL` | `RETRYABLE_FAILURE` | ✅ | CVSS ≥ 7.0 | OpenRewrite/BOM-Update |
| `ERR_POLICY_VIOLATION` | `POLICY_REJECTED` | ❌ | verbotene Lizenz/Secret/gesperrter Pfad | sofortige Blockade |

**YAML-Spiegel:** `qoc-config/policies/error_catalog.yaml` (gleiche 11 Codes,
identische Semantik).

**Parsing:** `ErrorCode.fromString("compile_api")` normalisiert zu
`ERR_COMPILE_API`; unbekannt → `null` (kein Rate-Ergebnis).

### 5. `ErrorFingerprint` — Loop-Erkennung

```java
record ErrorFingerprint(String stageOrNode, ErrorCode errorCode, String normalizedMessage)
```

`normalize()` entfernt Zeilennummern (`:42:`, `line 42`) und kollabiert
Whitespace. Dadurch erkennt der Guard „denselben Fehler" auch bei wechselnden
Zeilennummern.

`key()` = `stageOrNode|ERROR_CODE|normalizedMessage`.

#### 5.1 Guard-Verhalten (`WorkflowPolicyGate`)

| Zustand | Verdict | Wirkung |
|---|---|---|
| Budget überschritten | `ABORT_BUDGET` | Lauf stoppen |
| gleicher Fingerprint ≥ N (Default 2) in Folge | `ABORT_REPEATED_FAILURE` | Lauf stoppen, „ask for input" |
| sonst | `CONTINUE` | weiter |

State-Keys:

- `lastErrorFingerprint`
- `lastErrorFingerprintRepeats`

#### 5.2 Beobachteter Fall (DB, 2026-11-24)

`n_apply_code` schlug 4× mit `PATCH_CONFLICT` fehl → Guard stoppte mit
`workflow-repeated-failure` („aborting to ask for input"). Das ist
**korrektes** Guard-Verhalten, aber die falsche Recovery (siehe [16](16-blocker-recovery.md)).

### 6. Bedingungs-Sprache (kritisch für Error-Routing)

`ConditionEvaluator` unterstützt **nur**:

| Syntax | Semantik |
|---|---|
| `state.<key> == 'x'` / `!=` | Workflow-State |
| `status == 'x'` | Alias für `lastStatus` |
| `<node>.output == 'x'` | Node-Output (String) |
| `<node>.output.<field> == 'x'` | Feld im Node-Output |
| `<` / `>` / `<=` / `>=` | numerischer oder lexikographischer Vergleich |
| `contains:`, `notcontains:`, `starts:`, `equals:`, `truthy:`, `falsy:` | Legacy-String |

**Nicht unterstützt:**

- `outcome == 'x'` (linke Seite nicht erkannt → Fallback `false`)
- `&&`, `||`, `!`, Klammern
- Zahlen-/Bool-Vergleiche außer String-Form

#### 6.1 Warum das für Error-Handling zählt

Die Edges `e9b` (`outcome == 'BLOCKED'`), `e18`–`e18c` (kombiniert mit `&&`),
`e19a` (`status == 'CLASSIFIED' && !hitl_required`) werden **nicht wie
geschrieben ausgewertet**. Der Executor nimmt dann die **erste ausgehende
Edge** als Default. Effekt:

- `BLOCKED` → landet auf `n_apply_code` statt `end_non_retryable`.
- `FAIL_RECOVERABLE` → landet auf der ersten Edge (`n_risk`) statt Rework.
- `HIGH_RISK` → landet auf `n_pr_doc` statt `n_hitl_pr`.

**Das ist der wichtigste offene Fehler im Error-Routing.** Er wird in
[16](16-blocker-recovery.md) adressiert.

### 7. Budgets (`execution_policy.yaml`)

#### 7.1 Global (Datei)

```yaml
global_limits:
  max_total_workflow_iterations: 100
  max_wall_clock_seconds: 2400
  max_total_tokens_per_run: 450000
  max_total_cost_usd_per_run: 15.00
  max_tool_calls_per_run: 120
  max_subagent_invocations_per_run: 18
```

#### 7.2 Global (Code-Default)

`ExecutionPolicy.GlobalLimits.defaults()` = `(8, 2400, 450000, 15.0, 120, 18)`.

> ⚠️ **Diskrepanz:** YAML sagt 100 Iterationen, Code-Default 8. Wird die YAML
> geladen (`ExecutionPolicyLoader`), gilt 100; sonst 8.

#### 7.3 Per Component (Datei)

```yaml
per_component_limits:
  wf_migration:            { max_fix_iterations: 3, max_recipe_synthesis_attempts: 2 }
  wf_brownfield_extension: { max_evaluator_optimizer_cycles: 2, max_gate_recovery_cycles: 2 }
  wf_greenfield:           { max_increments: 12, max_retries_per_increment: 2 }
  sub_test_authoring:      { max_test_refinement_cycles: 1 }
```

#### 7.4 Retry & Backoff

```yaml
retry_and_backoff:
  default_backoff_seconds: 5
  backoff_multiplier: 2.0
  max_backoff_seconds: 60
  abort_on_identical_error_fingerprint_count: 2
  detect_agent_ping_pong: true
  ping_pong_window_steps: 4
  escalate_to_hitl_on_exhaustion: true
```

#### 7.5 Live-Counter

`BudgetGuard` liest aus dem Workflow-State:

| Key | Bedeutung |
|---|---|
| `tokens_used` | verbrauchte Tokens |
| `cost_usd_used` | Kosten |
| `tool_calls_used` | Tool-Aufrufe |
| `subagent_invocations_used` | Subagent-Aufrufe |
| `startedAtMillis` | Startzeit für Wall-Clock |

Fehlen die Keys, greifen nur Iterations-/Zeitlimits.

### 8. Retry-Matrizen (Soll)

#### 8.1 Quality-Loop

| Ereignis | Ziel | Max |
|---|---|---|
| `NEEDS_REFACTORING` | `n_build_loop` | 2 (`retries < 2`) |
| `NEEDS_REFACTORING` danach | `decision_escalation` | — |
| `FAIL` (Fast Probe) | `n_build_loop` | 2 |
| `FAIL` danach | `decision_escalation` | — |

#### 8.2 Verification-Loop

| `gate_status` / `failed_stage` | Ziel | Bedingung |
|---|---|---|
| `PASS` | `n_risk` | — |
| `FAIL_HARD` | `end_non_retryable` | — |
| `FAIL_RECOVERABLE` + `TEST_SMELL`/`COVERAGE` | `n_tests` | `budget_ok && fp<2 && !ping_pong` |
| `FAIL_RECOVERABLE` + andere | `n_build_loop` | dito |
| `FAIL_RECOVERABLE` + erschöpft | `decision_escalation` | — |

#### 8.3 Contract-Loop

| Ereignis | Ziel | Max |
|---|---|---|
| `INVALID` | `n_contracts` | 2 (`contract_retries < 2`) |
| `INVALID` danach | `end_non_retryable` | — |

#### 8.4 Escalation

| Bedingung | Ziel |
|---|---|
| `budget_ok && fp<2` | `n_build_loop` |
| `!budget_ok && fp>=2` | `n_hitl_escalation` |
| sonst | `end_non_retryable` |

### 9. Runbooks (Ops)

| Runbook | Inhalt |
|---|---|
| [`qoc-config/ops/runbook-budget-exceeded.md`](../../../qoc-config/ops/runbook-budget-exceeded.md) | Budget überschritten: Diagnose, Reset, Grenzen |
| [`qoc-config/ops/runbook-failed-gate.md`](../../../qoc-config/ops/runbook-failed-gate.md) | Gate-Fehler: Stage, Fehlercode, Recovery |

### 10. Implementierungs-Checkliste

- [x] 11 `GlobalStatus`
- [x] 11 `ErrorCode` + Retry-Flag
- [x] `ErrorFingerprint` mit Normalisierung
- [x] `BudgetGuard` + `WorkflowPolicyGate`
- [x] `execution_policy.yaml` + Loader
- [x] `error_catalog.yaml`
- [x] Runbooks
- [ ] Bedingungs-Parser für `&&`/`||`/`!` ([16](16-blocker-recovery.md))
- [ ] `outcome`-Alias im Evaluator
- [ ] `budget_ok`/`fingerprint_count`/`ping_pong` zentral in den Gate-Output
- [ ] `agent_blocker_resolver` (Stufe 3)

### 11. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Iterationslimit | YAML 100 / Code 8 | einheitlich |
| Bedingungs-Parser | nur einfache Vergleiche | Boolesche Ausdrücke |
| Status-Felder | teils `status`, teils `outcome` | einheitlich |
| HITL-Routing | `hitl_required` fehlt | Feld setzen |
| Wall-Clock | nur mit `startedAtMillis` | automatisch |
| Backoff | Policy vorhanden, im Run-Loop nicht angewendet | Retry-Loop mit Backoff |

---

## 10 — Quality Gates: Policy, 6-Stufen-Kaskade, Fehlerklassen

> **Status:** implementiert (6 Gate-Nodes + Policy-Loader)
> **Quelle der Wahrheit:**
> [`qoc-config/policies/factory-policy.yaml`](../../../qoc-config/policies/factory-policy.yaml),
> [`factory/gate/`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/),
> [`factory/governance/FactoryPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/governance/FactoryPolicy.java)
> **Lesereihenfolge:** nach [08 Deterministische Nodes](08-deterministic-nodes.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md), [11 ArchUnit](11-archunit-rules.md)
> **Konsumiert von:** [12 Execution-Flow](12-execution-flow.md), [13 Subworkflows](13-subworkflows.md)

### 1. Policy-Datei (Ist-Stand)

`factory-policy.yaml` (Version `2026.4`) ist die zentrale, externe
Prüfkonfiguration. **Keine Schwellenwerte im Prompt.** Geladen über
`FactoryData` ([15](15-configuration.md)).

#### 1.1 `test_integrity`

```yaml
test_integrity:
  forbid_deleting_existing_tests: true
  forbid_new_disabled_annotations: true
  protected_build_paths:
    - "pom.xml"
    - "**/pom.xml"
    - "src/test/**/archunit/**"
  min_line_coverage_delta: -0.5
```

| Regel | Wirkung | Fehler |
|---|---|---|
| Keine Test-Löschung | Baseline-Hashes dürfen nicht verschwinden | `ERR_REWARD_HACKING` |
| Keine neuen `@Disabled`/`@Ignore` | Zähler darf nicht steigen | `ERR_REWARD_HACKING` |
| Build-Pfade geschützt | `pom.xml`, ArchUnit-Tests unantastbar | `ERR_REWARD_HACKING` |
| Coverage-Delta ≥ −0.5 % | max. 0,5 % Rückgang | `FAIL_COVERAGE_DROP` |

#### 1.2 `code_quality`

```yaml
code_quality:
  max_duplicate_block_lines: 5
  max_new_design_smells: 0
  max_new_implementation_smells: 2
  forbid_empty_catch_blocks: true
  max_method_cyclomatic_complexity: 12
```

#### 1.3 `persistence_gates`

```yaml
persistence_gates:
  require_flyway_or_liquibase_dry_run: true
  forbid_destructive_sql_without_flag: ["DROP TABLE", "DROP COLUMN", "TRUNCATE"]
  max_queries_per_slice_operation: 5
```

#### 1.4 `contract_gates`

```yaml
contract_gates:
  openapi: { forbid_breaking_changes: true }
  kafka_schemas:
    compatibility_mode: "BACKWARD_TRANSITIVE"
    require_dlq_configuration: true
```

#### 1.5 `security_gates`

```yaml
security_gates:
  fail_on_cvss_score_gte: 7.0
  forbid_hardcoded_secrets: true
  allowed_licenses: ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0"]
```

#### 1.6 `risk_classification`

```yaml
risk_classification:
  high_risk_triggers:
    - path_matches: "src/main/resources/db/migration/**"
    - path_matches: "**/security/**"
    - gate_event: "CONTRACT_SCHEMA_MODIFIED"
    - gate_event: "KAFKA_TOPIC_CONFIG_MODIFIED"
  approval_routing:
    LOW_RISK:    ["auto-merge-or-batch-review"]
    MEDIUM_RISK: ["team-developer"]
    HIGH_RISK:   ["senior-engineer", "domain-architect"]
```

### 2. Die 6-Stufen-Kaskade

Der Subworkflow `sub_verification_cascade` ([13](13-subworkflows.md)) führt
die Gates **sequenziell** aus. Reihenfolge im File
(`qoc-config/workflows/sub_verification_cascade.json`):

| Stufe | Node | Gate-Klasse | Zweck |
|---|---|---|---|
| 1 | `gate1` | `GateTestIntegrity` | Test-Manipulation verhindern (**vor** allem anderen) |
| 2 | `gate2` | `GateCompileAndUnit` | Compile + Unit-Tests |
| 3 | `gate3` | `GatePersistenceAndIntegration` | Flyway-Dry-Run, Integrationstests, N+1 |
| 4 | `gate4` | `GateContractCompatibility` | OpenAPI-/Proto-Breaking-Changes |
| 5 | `gate5` | `GateArchitectureAndQuality` | ArchUnit, Klone, Smells |
| 6 | `gate6` | `GateSecuritySupplyChain` | Secrets, Lizenzen, CVEs, SAST |

> **Reihenfolge-Hinweis:** Test-Integrität zuerst ist Absicht (Reward-Hacking
> darf nicht durch spätere „grüne" Gates überdeckt werden).

#### 2.1 Ergebnisobjekt

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "compile",
  "diagnostics": ["…"],
  "exit_code": 1,
  "tests_run": 42,
  "failures": 0
}
```

Erzeugt von `GateSupport.pass()`/`fail()`. Metriken liegen **flach** im Objekt
(kein `metrics`-Wrapper).

### 3. Gate-Details

#### 3.1 Stufe 1 — `gate_test_integrity`

**Inputs:** `workspace_path`, `baseline_path` (Default
`test_integrity_baseline.json`), `test_source_sets[]`, `allow_test_edits`,
`min_coverage_delta`.

**Prüfungen:**
1. Baseline existiert (sonst `FAIL_BASELINE_MISSING`, retryable).
2. Jeder Baseline-Hash ist noch identisch → sonst
   `FAIL_REWARD_HACKING_DETECTED`, `ERR_REWARD_HACKING`, **NON_RETRYABLE**.
3. Keine neuen `@Disabled`/`@Ignore` (Zähler).
4. Build-Excludes unverändert.
5. Optional Coverage-Delta ≥ `min_line_coverage_delta`
   (`FAIL_COVERAGE_DROP`).

**Status:** `FAIL_REWARD_HACKING_DETECTED` → NON_RETRYABLE (harter Abbruch).

#### 3.2 Stufe 2 — `gate_compile_and_unit`

**Inputs:** `workspace_path`, `command`/`build_command`,
`timeout_seconds` (300), `surefire_reports_dir`.

**Erkennung:** Maven (`pom.xml`), Gradle (`build.gradle`).

**Prüfungen:**
1. Build-Tool vorhanden → sonst `FAIL_COMPILE`.
2. Prozess läuft nicht in Timeout → sonst `TIMEOUT` (`GlobalStatus.TIMEOUT`).
3. Compiler-Diagnostics leer (Parser) → sonst `FAIL_COMPILE`.
4. Surefire-Report: `failures == 0` → sonst `FAIL_UNIT_TEST`.

**Fehlercodes:** `ERR_COMPILE_API` (Compile), `ERR_TEST_ASSERTION` (Unit).

#### 3.3 Stufe 3 — `gate_persistence_and_integration`

**Inputs:** `workspace_path`, `flyway_command`/`require_flyway`,
`integration_command`, `max_queries_per_operation` (5),
`surefire_reports_dir`.

**Prüfungen:**
1. Flyway/Liquibase-Dry-Run (wenn konfiguriert) → sonst
   `FAIL_SCHEMA_MIGRATION` (`ERR_SCHEMA_CONFLICT`).
2. Integrationstests (Testcontainers) → sonst `FAIL_INTEGRATION_TEST`
   (`ERR_TEST_ASSERTION`).
3. Query-Count je Operation ≤ Limit → sonst `FAIL_N_PLUS_ONE_THRESHOLD`
   (`ERR_N_PLUS_ONE_QUERY`).

> **Ist-Hinweis:** APIs/Tools, die nicht installiert sind, werden als
> „skipped" gewertet, nicht als Fehler.

#### 3.4 Stufe 4 — `gate_contract_compatibility`

**Inputs:** `openapi_diff_command`, `openapi_baseline`, `openapi_current`,
`buf_command`.

**Prüfungen:**
1. `openapi-diff` → Breaking Change = Exit ≠ 0 → `FAIL_BREAKING_CONTRACT_CHANGE`
   (`ERR_CONTRACT_BREAK`).
2. `buf breaking` für Protobuf → dito.

#### 3.5 Stufe 5 — `gate_architecture_and_quality`

**Inputs:** `archunit_command`/`run_archunit`, `source_paths`,
`clone_min_lines` (5), `max_new_design_smells` (0),
`max_new_implementation_smells` (2), Baseline-Klone.

**Prüfungen:**
1. ArchUnit-Suite (Exit ≠ 0) → `FAIL_ARCHUNIT` (`ERR_ARCHUNIT_VIOLATION`).
2. Clone-Detector (`CloneDetector`) — neue Blöcke ≥ 5 Zeilen →
   `FAIL_CLONE_OR_SMELL_REGRESSION` (`ERR_SMELL_OR_CLONE`).
3. Design-/Implementation-Smells gegen Schwellen.
4. Leere `catch`-Blöcke.

**ArchUnit-Regeln:** siehe [11](11-archunit-rules.md).

#### 3.6 Stufe 6 — `gate_security_supply_chain`

**Inputs:** `secret_scan_paths`, `allowed_licenses[]`, `license_report`,
`dependency_check_command`, `semgrep_command`.

**Prüfungen:**
1. Secret-Scan (`SecretScanner`) → `FAIL_SECRET_DETECTED`,
   `ERR_POLICY_VIOLATION`, **POLICY_REJECTED**.
2. Lizenz-Allowlist → `FAIL_LICENSE`, `ERR_POLICY_VIOLATION`.
3. `dependency-check` (CVSS ≥ 7.0) → `FAIL_CRITICAL_VULNERABILITY`,
   `ERR_CVE_CRITICAL`, **NON_RETRYABLE**.
4. `semgrep` SAST → `ERR_POLICY_VIOLATION`.

### 4. Status → Aktion (Routing)

| `gate_status` | Bedeutung | Route (Soll) |
|---|---|---|
| `PASS` | alle Stufen grün | `n_risk` |
| `FAIL_RECOVERABLE` | behebbar | Test-Writer (Test/Smell/Coverage) oder Domain-Builder (Code) |
| `FAIL_HARD` | strukturell | `end_non_retryable` |

**Ist-Problem:** Die kombinierten Conditions in `decision_verification`
(`&&`, `||`, `!`) werden vom `ConditionEvaluator` nicht geparst → Fallback auf
die **erste** Edge (`n_risk`). Damit ist `FAIL_RECOVERABLE`/`FAIL_HARD`
derzeit wirkungslos. Siehe [09](09-error-handling.md) §6 und
[16](16-blocker-recovery.md).

### 5. Gate-Konfiguration in der Workflow-Definition

`sub_verification_cascade.json` setzt `mcpArgs` je Gate:

```json
{ "id": "gate1", "type": "gate_test_integrity",
  "data": { "mcpArgs": { "allow_test_edits": false, "min_coverage_delta": -0.5 } } }
```

```json
{ "id": "gate3", "type": "gate_persistence_and_integration",
  "data": { "mcpArgs": { "max_queries_per_operation": 5 } } }
```

```json
{ "id": "gate5", "type": "gate_architecture_and_quality",
  "data": { "mcpArgs": { "max_new_design_smells": 0,
                         "max_new_implementation_smells": 2 } } }
```

```json
{ "id": "gate6", "type": "gate_security_supply_chain",
  "data": { "mcpArgs": { "allowed_licenses":
    ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0"] } } }
```

### 6. Policy-Loader (`FactoryPolicy`)

- Datei: `qoc-config/policies/factory-policy.yaml`
- Fallback-Kette: `engine.factory.policy-path` → `$ENGINE_FACTORY_DATA_DIR/policies/factory-policy.yaml` → Classpath → eingebaute Defaults.
- Zugriff: `policy.testIntegrity()`, `policy.codeQuality()`,
  `policy.persistenceGates()`, `policy.contractGates()`,
  `policy.securityGates()`, `policy.riskClassification()`.

### 7. Menschliche Freigabe-Matrix

| Risiko | Reviewer | Trigger |
|---|---|---|
| `LOW_RISK` | auto-merge/batch-review | nur additive Änderungen |
| `MEDIUM_RISK` | `team-developer` | neue Contracts, DB-Migration |
| `HIGH_RISK` | `senior-engineer`, `domain-architect` | `src/main/resources/db/migration/**`, `**/security/**`, Contract-Schema, Kafka-Topic |

### 8. Best Practices (aus den Quellen)

1. **Policy extern & versioniert** — nicht im Prompt, nicht im Code.
2. **Test-Integrität zuerst** — verhindert Reward Hacking.
3. **Tool-Abwesenheit ≠ Fehler** — „skipped" mit Diagnose, nicht „FAIL".
4. **Diagnostics klein halten** — Output-Tail auf 2 000 Zeichen.
5. **Timeouts je Gate** — 300 s (Compile/Integration/Contract), 600 s (ArchUnit/Dependency-Check).
6. **Baseline-basierte Vergleiche** — Klone, Coverage, Test-Hashes.
7. **Harte vs. weiche Fehler trennen** — `ERR_REWARD_HACKING`/`ERR_CVE_CRITICAL` sind NON_RETRYABLE.

### 9. Bekannte Abweichungen

| # | Punkt | Ist | Soll |
|---|---|---|---|
| 1 | Coverage-Gate | Teil von Gate 1, nicht eigene Stufe | eigene Stufe 4 (Spec) |
| 2 | JaCoCo-Parser | `JacocoCoverage` vorhanden, Gate 1 nutzt Delta | Coverage als Pflicht-Gate |
| 3 | `verification-gate-report.schema.json` | nur in `docs/factory/json_schemas.md` | Datei in `qoc-config/schemas/` |
| 4 | Gate-Metriken | flach | `metrics`-Objekt |
| 5 | Routing | Conditions wirkungslos | Boolescher Parser |
| 6 | `fail_on_cvss_score_gte` | an CLI-Exit gekoppelt | CVSS-Report parsen |
| 7 | DLQ-Check | nicht implementiert | Kafka-Config prüfen |

---

## 11 — Architektur-Fitness-Tests (ArchUnit)

> **Status:** 8 Regeln spezifiziert · **1** Regel im Scaffold-Template erzeugt
> **Quelle der Wahrheit:**
> `qoc-config/templates/spring-boot-service/src/test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl`,
> [`docs/temp/factory/best_practice_regeln_und_quality_gate_konfiguration_*.md`](../temp/factory/best_practice_regeln_und_quality_gate_konfiguration_java_maven_jpa_kafka_quarkus_spring_boot.md),
> [`GateArchitectureAndQuality.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateArchitectureAndQuality.java)
> **Lesereihenfolge:** nach [10 Quality Gates](10-quality-gates.md)
> **Abhängig:** [10](10-quality-gates.md) (Gate 5 ruft die Regeln auf)

### 1. Warum ArchUnit?

ArchUnit macht Architektur **ausführbar**. Regeln sind damit:

- deterministisch (kein LLM),
- im Repo versioniert,
- im Gate 5 der Verification-Kaskade verpflichtend,
- für Agenten **verboten zu ändern**
  (`protected_build_paths: src/test/**/archunit/**`).

### 2. Die 8 Regeln

Alle Regeln laufen in
`EnterpriseArchitectureFitnessTest.java` (Klassenname historisch; das
Scaffold-Template heißt `ArchitectureTest`). Import-Option:
`DO_NOT_INCLUDE_TESTS`.

#### R1 — Saubere Schichtabhängigkeiten

```java
layeredArchitecture()
  .consideringAllDependencies()
  .layer("API").definedBy("..api..", "..rest..", "..messaging..")
  .layer("Application").definedBy("..application..", "..service..")
  .layer("Domain").definedBy("..domain..")
  .layer("Persistence").definedBy("..persistence..", "..repository..")
  .whereLayer("API").mayNotBeAccessedByAnyLayer()
  .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Persistence", "API");
```

**Ziel:** `api → application → domain`; Persistenz nur über Application.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

#### R2 — Keine zyklischen Paketabhängigkeiten

```java
slices().matching("com.enterprise.service.(*)..")
  .should().beFreeOfCycles();
```

**Ziel:** keine Zyklen zwischen Top-Level-Paketen. Verstoß →
`ERR_CIRCULAR_DEPS` (NON_RETRYABLE) bzw. `ERR_ARCHUNIT_VIOLATION`.

#### R3 — Keine Field Injection

```java
noFields()
  .should().beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
  .orShould().beAnnotatedWith("jakarta.inject.Inject");
```

**Ziel:** Constructor Injection (Testbarkeit, Immutability).
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

#### R4 — Kein `System.out`/`System.err`

```java
noClasses().should().accessClassesThat().belongToAnyOf(System.class);
```

**Ziel:** strukturiertes Logging (SLF4J/JBoss Logging).
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

> R3 und R4 sind im Spec-Dokument zu einem Test
> (`forbid_field_injection_and_system_out`) zusammengefasst, technisch aber
> zwei Regeln. Diese Datei zählt sie getrennt.

#### R5 — JPA-Entities nicht in der API-Schicht

```java
noClasses().that().resideInAPackage("..api..")
  .should().dependOnClassesThat().areAnnotatedWith(jakarta.persistence.Entity.class);
```

**Ziel:** DTOs/Records an API-Grenzen; verhindert
`LazyInitializationException` und Leaking der Persistenz.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

#### R6 — JPA-Collections LAZY

```java
fields().that().areDeclaredInClassesThat().areAnnotatedWith(Entity.class)
  .and().areAnnotatedWith(OneToMany.class)
  .or().areAnnotatedWith(ManyToMany.class)
  .should().notBeAnnotatedWith(FetchType.EAGER); // via Custom Condition
```

**Ziel:** kein EAGER-Fetching (N+1-/Join-Kaskaden).
Verstoß → `ERR_ARCHUNIT_VIOLATION`, im Gate zusätzlich
`ERR_N_PLUS_ONE_QUERY` (Query-Counter, Stufe 3).

#### R7 — Transaktionen nur in der Application-Schicht

```java
noClasses().that().resideInAPackage("..rest..")
  .should().beAnnotatedWith(jakarta.transaction.Transactional.class)
  .orShould().beAnnotatedWith("org.springframework.transaction.annotation.Transactional");
```

**Ziel:** `@Transactional` gehört in `application`, nicht in Controller.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

#### R8 — Kafka-Consumer sind dünne Adapter

```java
classes().that().haveSimpleNameEndingWith("Consumer")
  .or().haveSimpleNameEndingWith("Listener")
  .should().resideInAPackage("..messaging..")
  .andShould().onlyDependOnClassesThat().resideInAnyPackage(
      "..messaging..", "..application..", "..domain..",
      "java..", "org.apache.kafka..",
      "org.eclipse.microprofile.reactive.messaging..",
      "org.springframework.kafka..");
```

**Ziel:** Consumer delegieren an Application, kein direkter Repository-Zugriff.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

#### Bonus — Keine Legacy-`javax.*`-Namespaces

Im Spec-Dokument als zusätzliche Regel geführt:

```java
noClasses().should().dependOnClassesThat().resideInAnyPackage(
    "javax.persistence..", "javax.servlet..", "javax.validation..");
```

**Ziel:** Jakarta EE (`jakarta.*`) für Spring Boot 3.5+ und Quarkus 3+.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

> Damit sind es **9** technische Regeln, die als **8 Testmethoden** gruppiert
> werden (R3+R4 in einer Methode). Diese Zählweise wird hier transparent
> gemacht, damit „8 Regeln" und der Code zusammenpassen.

### 3. Paketkonventionen

Die Regeln setzen folgende Paketnamen voraus:

| Layer | Pakete |
|---|---|
| API | `..api..`, `..rest..`, `..messaging..` |
| Application | `..application..`, `..service..` |
| Domain | `..domain..` |
| Persistence | `..persistence..`, `..repository..` |
| Config/Infra | `..config..`, `..infrastructure..` (nur wenn im `target_packages`) |

Der Slicer muss `..config..`/`..infrastructure..` **explizit** in
`target_packages` aufnehmen, wenn ein Inkrement sie braucht
([05](05-workflow-overview.md)).

### 4. Zusammenspiel mit den Gates

```
sub_verification_cascade
  └─ gate5 (gate_architecture_and_quality)
       ├─ archunit_command  → mvn -Dtest=EnterpriseArchitectureFitnessTest test
       ├─ CloneDetector      → neue Blöcke ≥ 5 Zeilen
       ├─ Smell-Zähler       → Design 0 / Implementation ≤ 2
       └─ Empty-Catch-Check
```

**Inputs (mcpArgs):** `archunit_command` oder `run_archunit: true`,
`source_paths[]`, `clone_min_lines`, `max_new_design_smells`,
`max_new_implementation_smells`.

**Output:** `gate_status`, `failed_stage` (`archunit`/`quality`),
`diagnostics[]`, `metrics` (flach).

### 5. Scaffold-Template (Ist-Stand)

Das aktuell erzeugte Template enthält **nur R1** in reduzierter Form:

```java
@AnalyzeClasses(packages = "{{{basePackage}}}")
public class ArchitectureTest {
    @ArchTest
    static final ArchRule domain_must_not_depend_on_spring =
        noClasses().that().resideInAPackage("..domain..")
          .should().dependOnClassesThat().resideInAnyPackage("org.springframework..")
          .allowEmptyShould(true);
}
```

**Lücke:** R2–R8 werden nicht generiert. Der Domain Builder darf Tests nicht
ändern, also bleiben die Regeln dauerhaft abwesend, wenn das Template sie
nicht liefert.

#### 5.1 Empfohlene Template-Erweiterung

1. Vollständige `EnterpriseArchitectureFitnessTest`-Klasse mit R1–R8.
2. `archunit-junit5`-Dependency im `pom.xml.tmpl`.
3. `@AnalyzeClasses(packages = "{{{basePackage}}}")` + `ImportOption.DO_NOT_INCLUDE_TESTS`.
4. Regelnamen exakt wie in dieser Datei (damit Diagnostics zuordenbar sind).

### 6. Best Practices

| # | Praxis | Begründung |
|---|---|---|
| 1 | `allowEmptyShould(true)` nur bei optionalen Layern | verhindert falsch-grüne Tests in leeren Modulen |
| 2 | `DO_NOT_INCLUDE_TESTS` | Testcode darf Architekturregeln nicht verletzen müssen |
| 3 | Regeln als `static final ArchRule` | wiederverwendbar, benannt, einzeln zitierbar |
| 4 | Diagnose-Name = Regelname | Gate mappt `failed_stage`/Diagnostics |
| 5 | Keine `@Disabled` | von Gate 1 verboten (Reward Hacking) |
| 6 | Regeln versioniert im Repo, nicht im Prompt | deterministisch, auditierbar |
| 7 | Layer-Namen aus dem Template ableiten | keine Magic Strings im Agenten-Prompt |

### 7. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Template-Regeln | 1 von 8 | 8 von 8 |
| Klassenname | `ArchitectureTest` | `EnterpriseArchitectureFitnessTest` (Spec) |
| `@ArchTest` vs. `@Test` | Template nutzt `@ArchTest` | Spec nutzt `@Test` + `ClassFileImporter` |
| R6 EAGER-Check | Pseudo-Code (Custom Condition) | echte `ArchCondition` |
| Quarkus-Varianten | Spring-Pakete hartkodiert | Framework-abhängige Regel-Sets |

---

## 12 — Execution-Flow: 22 Schritte End-to-End

> **Status:** implementiert · reale Laufzeit-Semantik dokumentiert
> **Quelle der Wahrheit:** Kombination aus
> [`wf_greenfield_01_14.json`](../../../qoc-config/wf_greenfield_01_14.json),
> [`WorkflowStepProviderImpl`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`ConditionEvaluator`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ConditionEvaluator.java),
> Event-Log in PostgreSQL (`event`-Tabelle)
> **Lesereihenfolge:** nach [05](05-workflow-overview.md), [08](08-deterministic-nodes.md), [09](09-error-handling.md)
> **Abhängig:** [13 Subworkflows](13-subworkflows.md), [14 Context & Policy](14-context-execution-policy.md)

### 1. Laufzeit-Mechanik (vorab)

#### 1.1 Schritt-Schleife

```
getNextNodeId(def, ctx)
   ├─ currentId == null           → start-Node
   ├─ keine ausgehende Edge       → DONE
   ├─ genau eine ausgehende Edge  → dieses Ziel
   └─ mehrere:
        erste Edge, deren condition == true
        sonst: outgoing.get(0)      ← Default/Fallback
```

Danach: Node dispatchen → Ergebnis in `WorkflowContext` schreiben →
`lastResult`/`lastStatus` setzen → Journal-Event → nächster Schritt.

#### 1.2 Drei Semantiken, die man kennen muss

1. **Fallback = erste Edge.** Wenn keine Condition matcht, gewinnt die
   Dateireihenfolge. Umsortieren der Edges ändert das Verhalten.
2. **`status` ist nicht der Node-Status**, sondern `ctx.lastStatus`
   (gesetzt aus `structured.status` oder Text `status: X`).
3. **`outcome == '...'` wird nicht geparst** — nur
   `<node>.output.<field> == '...'`, `state.<key> == ...`, `status == ...`.

Details: [09 §6](09-error-handling.md#6-bedingungs-sprache-kritisch-für-error-routing).

### 2. Die 22 Schritte

#### Schritt 1 — `n_intake`

| | |
|---|---|
| Typ | `node_policy_intake_validator` |
| Input | Job-Descriptor (JSON) |
| Output | `outcome`, `initial_risk_tier`, `validated_job_descriptor`, … |
| Erfolg | `outcome=VALID` → `n_slicer` |
| Alternativen | `MISSING_INPUT` → `end_awaiting_input`; `REJECTED_POLICY` → `end_policy_rejected` |
| Realität | Action-Node; Edges `e1`/`e1b`/`e1c` nutzen `status`, wird nicht gesetzt → Fallback `e1` |

#### Schritt 2 — `n_slicer`

| | |
|---|---|
| Typ | `node_spec_completeness_and_slicer` |
| Input | `validated_job_descriptor`, `service_spec_ref`, `base_package` |
| Output | `increment_plan[]`, `missing_spec_items[]`, `outcome` |
| Erfolg | `SPEC_COMPLETE` → `n_assets` |
| Alternativ | `SPEC_INCOMPLETE` → `end_awaiting_input` |
| Hinweis | liest `service_spec_ref` auch **nested** im Job-Descriptor |

#### Schritt 3 — `n_assets`

| | |
|---|---|
| Typ | `node_shared_asset_discovery` |
| Output | `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]` |
| Erfolg | `ANALYZED` → `n_scaffold` |

#### Schritt 4 — `n_scaffold`

| | |
|---|---|
| Typ | `node_deterministic_scaffolder` |
| Input | `template_id`, `service_name`, `base_package`, `bom_versions`, `template_root` |
| Output | `outcome`, `scaffolded_files[]`, `initial_archunit_rules[]` |
| Erfolg | `SCAFFOLDED` → `n_rewrite` |
| Fehler | `TEMPLATE_CONFLICT` → (derzeit Fallback `n_rewrite`, sollte End sein) |
| Idempotenz | identische Datei = ok; abweichend = Konflikt |

#### Schritt 5 — `n_rewrite`

| | |
|---|---|
| Typ | `node_openrewrite_executor` |
| Output | `outcome`, `applied_recipes[]`, `changed_files[]` |
| Erfolg | `APPLIED_WITH_CHANGES` oder `NO_CHANGES_NEEDED` → `n_snapshot` |
| Ist | Stub/Proxy (kein echter OpenRewrite-Lauf) |

#### Schritt 6 — `n_snapshot`

| | |
|---|---|
| Typ | `node_test_integrity_snapshot` |
| Output | `outcome=SNAPSHOT_CREATED`, `baseline_id`, `aggregate_test_sha256`, `test_file_hashes[]`, `active_test_count`, `existing_disabled_count` |
| Datei | `<workspace>/test_integrity_baseline.json` |
| Erfolg | → `n_contracts` |

#### Schritt 7 — `n_contracts` (Agent)

| | |
|---|---|
| Typ | `agent`, `agent_contract_designer`, `maxIterations=3` |
| ContextRefs | `n_slicer`, `n_assets`, `n_intake` |
| Output | `outcome`, `risk_tier`, `contract_artifacts[]`, `transaction_boundary_plan`, `rationale` |
| Erfolg | `CONTRACT_DEFINED` → `decision_contract_risk` |
| Hochrisiko | `HIGH_RISK_CHANGE` / `HIGH_RISK` → `n_hitl_contracts` |

#### Schritt 8 — `decision_contract_risk`

| | |
|---|---|
| Typ | `decision` |
| Branch A | `n_contracts.output.outcome == 'CONTRACT_DEFINED' && ...` → `n_apply_contracts` |
| Branch B | `... == 'HIGH_RISK_CHANGE' ...` → `n_hitl_contracts` |
| Realität | Decision-Handler prüft Conditions **einzeln**; die `&&`-Ausdrücke
werden als String-Fallback `false` → Default-Target `n_apply_contracts` |

#### Schritt 9 — `n_hitl_contracts`

| | |
|---|---|
| Typ | `hitl`, `requiresHumanApproval=true` |
| Bei Freigabe | `APPROVED` → `n_apply_contracts` |
| Bei Ablehnung | `REJECTED` → `end_policy_rejected` |
| Ist | Nur erreichbar, wenn Decision korrekt routet (derzeit selten) |

#### Schritt 10 — `n_apply_contracts`

| | |
|---|---|
| Typ | `node_patch_applier` (CONTRACT_BUNDLE) |
| Input | `contract_artifacts[]` aus `n_contracts` |
| Output | `outcome=PATCH_APPLIED`, `patch_status`, `applied_files[]` |
| Erfolg | → `n_contract_validate` |
| Fehler | `PATH_POLICY_VIOLATION` / `PATCH_CONFLICT` |

#### Schritt 11 — `n_contract_validate`

| | |
|---|---|
| Typ | `node_contract_validator` |
| Output | `status=VALID|INVALID`, `errors[]` |
| Erfolg | `VALID` → `n_increment_dispatcher` |
| Retry | `INVALID && contract_retries < 2` → `n_contracts` |
| Ende | `INVALID && >= 2` → `end_non_retryable` |

#### Schritt 12 — `n_increment_dispatcher`

| | |
|---|---|
| Typ | `node_increment_dispatcher` |
| Input | `increment_plan[]`, `completed_increments[]` |
| Output | `status=DISPATCHED`, `active_increment_id` |
| Erfolg | → `n_build_loop` |
| Problem | liefert auch `DISPATCHED` ohne ID, wenn nichts mehr offen ist |

#### Schritt 13 — `n_build_loop` (Agent + Loop)

| | |
|---|---|
| Typ | `agent`, `agent_domain_builder`, `maxIterations=36` |
| ContextRefs | `n_slicer`, `n_contracts`, `n_assets` |
| Output | `outcome ∈ {PATCH_READY, BLOCKED}`, `unified_diff`, `rationale` |
| Erfolg | `PATCH_READY` → `n_apply_code` |
| Blocker | `BLOCKED` → `end_non_retryable` (Edge `e9b`) |
| Realität | `e9b` nutzt `outcome ==`, wird nicht geparst → Fallback `e9` → `n_apply_code` |

#### Schritt 14 — `n_apply_code`

| | |
|---|---|
| Typ | `node_patch_applier` (UNIFIED_DIFF) |
| Input | `unified_diff` aus dem Agent-Output |
| Output | `outcome`, `patch_status`, `applied_files[]` |
| Erfolg | `PATCH_APPLIED` → `n_tests` |
| Fehler | `PATCH_CONFLICT` → `end_non_retryable` (Edge `e10_fail`) |
| Realität | Beobachteter Lauf: 4× `PATCH_CONFLICT` → Repeated-Failure-Guard stoppt |

#### Schritt 15 — `n_tests` (Subworkflow)

| | |
|---|---|
| Typ | `subworkflow: sub_test_authoring` |
| Input | ContextRefs `n_slicer`, `n_scaffold`, `n_build_loop` |
| Output | Status des Subworkflows (`SUCCESS`/`FAIL`) |
| Erfolg | → `n_quality` |
| Details | [13](13-subworkflows.md) |

#### Schritt 16 — `n_quality` (Agent)

| | |
|---|---|
| Typ | `agent`, `agent_quality_evaluator`, `maxIterations=2` |
| ContextRefs | `n_build_loop`, `n_tests` |
| Output | `outcome ∈ {ACCEPTABLE, NEEDS_REFACTORING}`, `findings[]` |
| Erfolg | `ACCEPTABLE` → `n_fast_probe` |
| Rework | `NEEDS_REFACTORING && retries < 2` → `n_build_loop` |
| Eskalation | `retries >= 2` → `decision_escalation` |
| Realität | `outcome ==` nicht geparst → Fallback `e12` (Rework) |

#### Schritt 17 — `n_fast_probe`

| | |
|---|---|
| Typ | `node_gate_compile_and_unit` |
| Output | `gate_status`, `failed_stage`, `diagnostics[]` (Gate-Schema) |
| Erfolg | `PASS && !all_increments_completed` → `n_increment_dispatcher` |
| Letztes Inkrement | `PASS && all_increments_completed` → `n_verify` |
| Fehler | `FAIL` → `n_build_loop` (retry) / Eskalation |
| Realität | Edge nutzt `status`, Node setzt `gate_status` → Fallback |

#### Schritt 18 — `n_verify` (Subworkflow)

| | |
|---|---|
| Typ | `subworkflow: sub_verification_cascade` |
| ContextRefs | `n_build_loop`, `n_tests`, `n_quality` |
| Output | `gate_status ∈ {PASS, FAIL_RECOVERABLE, FAIL_HARD}`, `failed_stage`, `diagnostics[]` |
| Erfolg | → `decision_verification` |
| Details | [10](10-quality-gates.md), [13](13-subworkflows.md) |

#### Schritt 19 — `decision_verification`

| | |
|---|---|
| Typ | `decision` |
| Soll | `PASS` → `n_risk`; `FAIL_HARD` → Ende; `FAIL_RECOVERABLE` → Rework |
| Realität | `n_verify.output.gate_status == 'PASS'` ist die **einzige** korrekt
geparste Bedingung; die `&&`-Ausdrücke scheitern → Fallback `e17a` → `n_risk` |

#### Schritt 20 — `n_risk`

| | |
|---|---|
| Typ | `node_policy_risk_classifier` |
| ContextRefs | `n_contracts`, `n_verify` |
| Output | `final_risk_tier`, `required_approver_roles[]`, `triggered_rules[]`, `diagnostics[]` |
| Soll | `CLASSIFIED && !hitl_required` → `n_pr_doc`; `hitl_required` → `n_hitl_pr` |
| Realität | `status`/`hitl_required` werden nicht gesetzt → Fallback `e19a` |

#### Schritt 21 — `n_hitl_pr` / `n_pr_doc`

| | |
|---|---|
| `n_hitl_pr` | `hitl` — finale Freigabe (`APPROVED`/`REJECTED`) |
| `n_pr_doc` | `agent`, `agent_pr_documenter`, max 1 Iteration; Output `PR_DOC_READY`, `pr_documentation{title, markdown_body}` |
| Folge | → `n_audit` |

#### Schritt 22 — `n_audit` → `n_telemetry` → `end_success_with_changes`

| | |
|---|---|
| `n_audit` | `node_audit_logger_and_pr_creator`; Output `audit_id`, `pr_url`, `diagnostics[]` |
| `n_telemetry` | `node_telemetry_collector`; Output Dauer, Gate-Error-Rate, Smells, Churn, Kosten |
| Ende | `end_success_with_changes` (bedingungslos) |

### 3. Sequenzdiagramm (Happy Path)

```mermaid
sequenceDiagram
    autonumber
    participant O as Orchestrator
    participant N as Deterministic Node
    participant A as Agent
    participant G as Gate
    participant H as Human

    O->>N: n_intake
    N-->>O: VALID
    O->>N: n_slicer
    N-->>O: SPEC_COMPLETE + increment_plan
    O->>N: n_assets
    N-->>O: ANALYZED
    O->>N: n_scaffold
    N-->>O: SCAFFOLDED
    O->>N: n_rewrite
    N-->>O: APPLIED/NO_CHANGES
    O->>N: n_snapshot
    N-->>O: SNAPSHOT_CREATED
    O->>A: n_contracts
    A-->>O: CONTRACT_DEFINED
    O->>N: n_apply_contracts
    N-->>O: PATCH_APPLIED
    O->>N: n_contract_validate
    N-->>O: VALID
    O->>N: n_increment_dispatcher
    N-->>O: DISPATCHED
    loop pro Inkrement
        O->>A: n_build_loop
        A-->>O: PATCH_READY
        O->>N: n_apply_code
        N-->>O: PATCH_APPLIED
        O->>A: n_tests (Subworkflow)
        A-->>O: SUCCESS
        O->>A: n_quality
        A-->>O: ACCEPTABLE
        O->>G: n_fast_probe
        G-->>O: PASS
    end
    O->>G: n_verify (6 Gates)
    G-->>O: PASS
    O->>N: n_risk
    N-->>O: CLASSIFIED
    opt HITL
        O->>H: n_hitl_pr
        H-->>O: APPROVED
    end
    O->>A: n_pr_doc
    A-->>O: PR_DOC_READY
    O->>N: n_audit
    N-->>O: PR_CREATED
    O->>N: n_telemetry
    O->>O: end_success_with_changes
```

### 4. Reale Laufspur (DB-Event-Log, 2026-11-24)

Auszug aus `event` (`aggregate_id = ses_39a8…`), rückwärts gelesen:

```
n_increment_dispatcher  COMPLETED  "DISPATCHED"
n_contract_validate     COMPLETED  "VALID"
n_apply_contracts       COMPLETED  "PATCH_APPLIED"
n_build_loop            COMPLETED  "Session … LLM response: …"
n_apply_code            FAILED     "PATCH_CONFLICT"  (4×)
→ WorkflowNodeFailed: "Repeated identical failure at node 'n_apply_code';
   aborting to ask for input: PATCH_CONFLICT"
```

**Interpretation:**

1. Der Vorbau (Intake → Contracts) funktionierte.
2. `n_build_loop` lieferte einen Output, aber keinen anwendbaren Diff.
3. `n_apply_code` scheiterte 4× mit `PATCH_CONFLICT`.
4. Der Fingerprint-Guard stoppte korrekt.
5. Es gab **keine** Recovery (kein Re-Scope, kein HITL) — genau der Blocker
   aus [16](16-blocker-recovery.md).

### 5. Ablauf-Varianten

#### 5.1 Contract zu Riskant

```
n_contracts → decision_contract_risk → n_hitl_contracts
   APPROVED → n_apply_contracts
   REJECTED → end_policy_rejected
```

#### 5.2 Contract ungültig

```
n_contract_validate --INVALID, <2--> n_contracts
n_contract_validate --INVALID, >=2--> end_non_retryable
```

#### 5.3 Quality-Rework

```
n_quality --NEEDS_REFACTORING, <2--> n_build_loop
n_quality --NEEDS_REFACTORING, >=2--> decision_escalation
```

#### 5.4 Verification-Rework

```
n_verify --PASS--> n_risk
n_verify --FAIL_HARD--> end_non_retryable
n_verify --FAIL_RECOVERABLE--> n_tests | n_build_loop | decision_escalation
```

#### 5.5 Blocker (Ist — fehlerhaft)

```
n_build_loop --BLOCKED--> (soll) end_non_retryable
                       → (ist) n_apply_code → PATCH_CONFLICT → Guard-Stop
```

### 6. Timing / Kosten (Richtwerte)

| Phase | Dauer | Tokens | Kosten |
|---|---|---|---|
| Intake–Snapshot | Sekunden | ~0 | ~0 |
| Contracts | 1–3 min | ~20–30k | ~$0.10–0.30 |
| Build-Loop (pro Inkrement) | 2–6 min | ~20–60k | ~$0.20–0.80 |
| Tests | 1–4 min | ~15–30k | ~$0.10–0.40 |
| Verify (6 Gates) | 1–10 min | ~0 | ~0 |
| Delivery | < 1 min | ~5k | ~$0.05 |

Gesamtbudget: 450k Tokens / $15 / 2400 s ([09](09-error-handling.md) §7).

### 7. Checkliste für neue Schritte

- [ ] Node-Typ im Registry + `GraphCompiler` gültig.
- [ ] `status` **oder** `outcome` — aber Condition passend dazu.
- [ ] Condition-Syntax aus [09 §6](09-error-handling.md) verwenden.
- [ ] Bei mehreren ausgehenden Edges: Default-Edge **bewusst** als erste setzen.
- [ ] `contextRefs` für Multi-Source-Nodes.
- [ ] `NodeResult.globalStatus` + `errorCode` setzen.
- [ ] Journal-Event prüfen (`WorkflowNodeStarted/Completed/Failed`).
- [ ] HITL-Node für irreversible Schritte.

---

## 13 — Subworkflows: `sub_test_authoring` und `sub_verification_cascade`

> **Status:** implementiert (Subworkflow-Executor), Ergebnis-Propagation lückenhaft
> **Quelle der Wahrheit:**
> [`qoc-config/workflows/sub_test_authoring.json`](../../../qoc-config/workflows/sub_test_authoring.json),
> [`qoc-config/workflows/sub_verification_cascade.json`](../../../qoc-config/workflows/sub_verification_cascade.json),
> [`DefaultNodeDispatcher.handleSubworkflow`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java),
> [`SubWorkflowExpander`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/SubWorkflowExpander.java)
> **Lesereihenfolge:** nach [12 Execution-Flow](12-execution-flow.md)
> **Abhängig:** [08 Nodes](08-deterministic-nodes.md), [10 Gates](10-quality-gates.md)

### 1. Subworkflow-Mechanik

#### 1.1 Aufruf

Ein Node mit `type: subworkflow` und `data.workflowRef` lädt die Definition aus
dem `WorkflowDefinitionStore`, expandiert sie (`SubWorkflowExpander`) und führt
sie in einem **eigenen Run** aus.

```java
WorkflowDefinition subWf = store.get(ref);
WorkflowDefinition expanded = expander.expand(subWf);
WorkflowExecution execution = new WorkflowExecutor(...).executeRun(expanded, input, principal);
```

#### 1.2 Grenzen

| Grenze | Wert | Quelle |
|---|---|---|
| Max. Verschachtelungstiefe | `MAX_SUBWORKFLOW_DEPTH` | `DefaultNodeDispatcher` |
| Übergabe | `input` (String/JSON) + `contextRefs` | Runner |
| Ergebnis | `execution.result()` + Metadaten | Runner |

**Pause/Fail propagieren:**

- `execution.paused()` → `NodeResult.paused(approvalId, structured)`
- `execution.failed()` → `NodeResult.failed("SUBWORKFLOW_FAILED", msg)`

#### 1.3 Ergebnis-Propagation (Ist-Stand — wichtig)

```java
structured.put("subworkflow", ref);
structured.put("runId", execution.runId());
structured.put("sessionId", execution.sessionId());
structured.put("failed", execution.failed());
structured.put("paused", execution.paused());
```

`ctx.setNodeOutput(node.id(), execution.result())` wird **anschließend** vom
Runner mit diesem Metadaten-Objekt überschrieben (`output = result.structured()`).
**Folge:** Das fachliche Ergebnis des Subworkflows (z. B. `gate_status`) ist
für nachfolgende Conditions **nicht** sichtbar.

> **Empfehlung:** `structured.putAll(execution.result())` (bei Map) oder ein
> dediziertes Feld `result` + Condition-Syntax `<node>.output.result.gate_status`.

### 2. `sub_test_authoring`

#### 2.1 Definition (Ist)

`qoc-config/workflows/sub_test_authoring.json` — 6 Nodes, 5 Edges, keine
Conditions (linear).

| # | Node-ID | Typ | Agent | Aufgabe |
|---|---|---|---|---|
| 1 | `start` | `start` | — | Einstieg |
| 2 | `coverage` | `agent` | `agent_test_writer` | Coverage-/Pfad-Analyse |
| 3 | `write_tests` | `agent` | `agent_test_writer` | Tests schreiben |
| 4 | `compile_check` | `agent` | `agent_test_writer` | Compile-/Ausführungs-Check |
| 5 | `quality_guard` | `agent` | `agent_quality_evaluator` | Test-Quality-Guard |
| 6 | `end` | `end` | — | Ende |

Edges: `start→coverage→write_tests→compile_check→quality_guard→end`.

#### 2.2 Agenten

`agents[]` der Datei deklariert `agent_test_writer` und
`agent_quality_evaluator` (Modell `gpt-4o-mini` als Platzhalter).

#### 2.3 Soll-Spezifikation (Design)

Die Master-Spec
([`docs/temp/greenfield.md`](../temp/greenfield.md) §4.5) beschreibt einen
anspruchsvolleren Ablauf:

```
agent_test_writer (SPECIFICATION)
   → node_patch_applier (Guarded, nur src/test/**)
   → deterministischer Test-Smell-Check
        (leere Tests, @Disabled, Thread.sleep, Query-Count)
```

**Mehrwert der Soll-Version:**

1. **Pfad-Schutz** ist deterministisch (nicht Agenten-Ehrenwort).
2. **Smell-Check** ist deterministisch und gate-fähig.
3. **Kein Schreibzugriff** des Agenten — der Patch-Applier schreibt.

#### 2.4 Ist vs. Soll

| Aspekt | Ist | Soll |
|---|---|---|
| Schreibpfad | Agenten (nur `read/grep/glob` — schreiben also gar nicht!) | Agent liefert Diff, Applier schreibt |
| Patch-Guard | ❌ | ✅ (`src/test/**`-Allowlist) |
| Smell-Check | Agent (`agent_quality_evaluator`) | deterministisch |
| Ergebnis | Metadaten-Wrapper | `status=SUCCESS` + Handoff |

> **Kritisch:** `agent_test_writer` hat **keine** Schreib-Tools. Im
> Ist-Zustand kann der Subworkflow daher keine Tests erzeugen. Das ist ein
> offener Punkt (siehe §5).

#### 2.5 Test-Pyramide (Agent-Prompt)

| Ebene | Technik | Prüft |
|---|---|---|
| Domain/Application | JUnit 5 + AssertJ | Fachlogik |
| API | `@WebMvcTest`/`@QuarkusTest` | Statuscodes, 400/409, ProblemDetail |
| Persistence/Messaging | Testcontainers (PG/Kafka) | Flyway, Events, DLQ |

**Runtime-Guards:** N+1 (`QueryCountHolder`, max 5 SELECTs), Kafka-Idempotenz,
DLQ bei `kafka_dlq_required`.

### 3. `sub_verification_cascade`

#### 3.1 Definition (Ist)

`qoc-config/workflows/sub_verification_cascade.json` — 8 Nodes, 7 Edges,
linear.

| # | Node-ID | Typ | Stufe | mcpArgs |
|---|---|---|---|---|
| 1 | `start` | `start` | — | — |
| 2 | `gate1` | `gate_test_integrity` | 1 | `allow_test_edits:false`, `min_coverage_delta:-0.5` |
| 3 | `gate2` | `gate_compile_and_unit` | 2 | `timeout_seconds:300` |
| 4 | `gate3` | `gate_persistence_and_integration` | 3 | `max_queries_per_operation:5` |
| 5 | `gate4` | `gate_contract_compatibility` | 4 | — |
| 6 | `gate5` | `gate_architecture_and_quality` | 5 | `max_new_design_smells:0`, `max_new_implementation_smells:2` |
| 7 | `gate6` | `gate_security_supply_chain` | 6 | `allowed_licenses:[…]` |
| 8 | `end` | `end` | — | — |

#### 3.2 Reihenfolge und Begründung

1. **Test-Integrität zuerst** — Reward Hacking darf nicht durch spätere grüne
   Gates kaschiert werden.
2. **Compile/Unit** — billigster echter Fehlerfilter.
3. **Persistenz/Integration** — teuer, aber fachlich kritisch.
4. **Contract-Kompatibilität** — verhindert Breaking Changes.
5. **Architektur/Quality** — ArchUnit, Klone, Smells.
6. **Security/Supply-Chain** — Secrets, Lizenzen, CVEs, SAST.

#### 3.3 Ergebnis (Soll)

```json
{
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "TEST_INTEGRITY | COMPILE | UNIT_TEST | PERSISTENCE |
                   CONTRACT | ARCHITECTURE | SECURITY",
  "diagnostics": ["..."],
  "budget_ok": true,
  "fingerprint_count": 1,
  "ping_pong": false
}
```

**Ist:** Die Datei hat keine Conditions; die Gates laufen linear. Der
`gate_status` entsteht nur, wenn der Runner den letzten Gate-Output
weiterreicht. `budget_ok`, `fingerprint_count`, `ping_pong` werden **nicht**
gesetzt.

#### 3.4 Fehlerklassen-Mapping

| Stufe | Fehlerstatus | ErrorCode | Retry |
|---|---|---|---|
| 1 | `FAIL_REWARD_HACKING_DETECTED` | `ERR_REWARD_HACKING` | ❌ |
| 1 | `FAIL_BASELINE_MISSING` | — | ✅ |
| 1 | `FAIL_COVERAGE_DROP` | — | ✅ |
| 2 | `FAIL_COMPILE` | `ERR_COMPILE_API` | ✅ |
| 2 | `FAIL_UNIT_TEST` | `ERR_TEST_ASSERTION` | ✅ |
| 2 | `TIMEOUT` | — | ✅ |
| 3 | `FAIL_SCHEMA_MIGRATION` | `ERR_SCHEMA_CONFLICT` | ⚠️ |
| 3 | `FAIL_N_PLUS_ONE_THRESHOLD` | `ERR_N_PLUS_ONE_QUERY` | ✅ |
| 3 | `FAIL_INTEGRATION_TEST` | `ERR_TEST_ASSERTION` | ✅ |
| 4 | `FAIL_BREAKING_CONTRACT_CHANGE` | `ERR_CONTRACT_BREAK` | ✅ |
| 5 | `FAIL_ARCHUNIT` | `ERR_ARCHUNIT_VIOLATION` | ✅ |
| 5 | `FAIL_CLONE_OR_SMELL_REGRESSION` | `ERR_SMELL_OR_CLONE` | ✅ |
| 6 | `FAIL_SECRET_DETECTED` | `ERR_POLICY_VIOLATION` | ❌ |
| 6 | `FAIL_LICENSE` | `ERR_POLICY_VIOLATION` | ❌ |
| 6 | `FAIL_CRITICAL_VULNERABILITY` | `ERR_CVE_CRITICAL` | ❌ |

### 4. Subworkflow-Vergleich

| | `sub_test_authoring` | `sub_verification_cascade` |
|---|---|---|
| Nodes | 6 (5 Agenten + Start/End) | 8 (6 Gates + Start/End) |
| Deterministisch | ❌ (Agenten) | ✅ (Gates) |
| Parallelisierbar | ❌ linear | ✅ Gates wären parallel möglich |
| Dauer | Minuten | Minuten bis ~15 min |
| Tokens | hoch | 0 |
| HITL | nein | nein |
| Abbruch | `end` | `end` / `FAIL_HARD` |

### 5. Offene Punkte (priorisiert)

| # | Problem | Wirkung | Empfehlung |
|---|---|---|---|
| 1 | `sub_test_authoring`-Agenten haben keine Schreib-Tools | keine Tests entstehen | Agent liefert Diff + `node_patch_applier(src/test/**)` |
| 2 | Subworkflow-Ergebnis wird durch Metadaten ersetzt | `n_verify.output.gate_status` fehlt | `putAll(execution.result())` |
| 3 | `sub_verification_cascade` hat keine Conditions | kein `FAIL_HARD`-Kurzschluss | Gate-Ketten mit `state.gate_status` |
| 4 | `budget_ok`/`fingerprint_count`/`ping_pong` fehlen | Escalation-Routing blind | zentral im Runner berechnen |
| 5 | Gates laufen sequenziell | langsam | `fork`/`join` für unabhängige Gates |
| 6 | Coverage ist Teil von Gate 1 | keine eigene Stufe | eigene Coverage-Stufe |
| 7 | `mcpArgs` überschreiben Input | statische Werte gewinnen | bewusst dokumentieren |

### 6. Testabdeckung

| Test | Prüft |
|---|---|
| `TestRunnerLiveIT` | End-to-End-Run |
| `Gate*Test` (6 Klassen) | Gate-Verhalten |
| `DeterministicFactoryNodeDispatcherTest` | Node-Dispatch |
| `NodeContributorSpiTest` | Contributor-Registrierung |

Details: [17](17-test-infrastructure.md).

### 7. Minimale Subworkflow-Vorlage

```json
{
  "id": "sub_example",
  "name": "Example",
  "version": "1.0.0",
  "status": "draft",
  "nodes": [
    { "id": "start", "type": "start", "data": { "title": "Start" } },
    { "id": "work",  "type": "node_patch_applier", "data": {
        "title": "Work", "mcpArgs": { "mode": "UNIFIED_DIFF" } } },
    { "id": "end",   "type": "end", "data": { "title": "End" } }
  ],
  "edges": [
    { "id": "e1", "source": "start", "target": "work" },
    { "id": "e2", "source": "work",  "target": "end" }
  ],
  "agents": [],
  "ownerId": "factory"
}
```

**Regeln für Subworkflows:**

1. Eigene `start`/`end`-Nodes.
2. Keine externen `contextRefs` (Subworkflow bekommt `input`).
3. Deterministische Gates bevorzugen.
4. Ergebnis muss ein flaches, dokumentiertes Objekt sein.

---

## 14 — ContextAssembler & ExecutionPolicy

> **Status:** implementiert (Assembler, Policy, Guard, Budget)
> **Quelle der Wahrheit:**
> [`runner/ContextAssembler.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ContextAssembler.java),
> [`runner/ContextRefResolver.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ContextRefResolver.java),
> [`policy/ExecutionPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/ExecutionPolicy.java),
> [`policy/BudgetGuard.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/BudgetGuard.java),
> [`runner/WorkflowPolicyGate.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowPolicyGate.java),
> [`qoc-config/context/context-assembly.yaml`](../../../qoc-config/context/context-assembly.yaml),
> [`qoc-config/policies/execution_policy.yaml`](../../../qoc-config/policies/execution_policy.yaml)
> **Lesereihenfolge:** nach [09](09-error-handling.md), [12](12-execution-flow.md)
> **Abhängig:** [06 Agents](06-agent-definitions.md)

### 1. ContextAssembler — was das LLM sieht

Jeder Agenten-Node erhält einen **deterministisch** zusammengebauten Prompt:

```
## Initial prompt
<initialPrompt oder "(none)">

## Context
<policy-abhängiger Block>

## Current task
<task oder "Continue with the next step.">
```

Quelle: `ContextAssembler.assemble(def, ctx, policy, task, customRefs)`.

#### 1.1 Policies

| Policy | Enthält | Typische Verwendung |
|---|---|---|
| `FULL` | Initial + **alle** Node-Outputs + Workflow-State + Task | Legacy, kleine Graphen |
| `FOCUSED` | Initial + **nur `contextRefs`/`contextInclude`** + Task | Factory-Standard |
| `ARTIFACTS` | Initial + Artefakt-Summaries + Task | Große Läufe, wenig Tokens |
| `CUSTOM` | Initial + explizite `customRefs` + Task | Sonderfälle |

YAML-Spiegel: `qoc-config/context/context-assembly.yaml` (Blocklisten je
Policy). Der Code implementiert die Blöcke direkt; die YAML dokumentiert die
Absicht.

#### 1.2 FULL

```
### Node outputs
#### <nodeId> (<type>)
<node-output id="…">…</node-output>

### Workflow state
- key: value     (ohne _private und ohne lastResult)
```

**Risiko:** Bei 30 Nodes schnell > 100k Tokens. Nur für Debug/kleine Graphen.

#### 1.3 FOCUSED (Factory-Standard)

```java
List<String> include = ctx.getContextInclude();
for (String ref : include) {
    if (ref.startsWith("artifact:")) { … }
    else { … ctx.getNodeOutput(ref) … }
}
```

- Refs kommen aus `node.data.contextRefs` ([05](05-workflow-overview.md)).
- `contextExclude` wird als Zeile „Excluded: …" angehängt.
- **Fallback:** Ist `include` leer, wird **nichts** eingefügt
  (`"(no focused references; using last available output)"`).

**Konsequenz:** Ein Agent-Node ohne `contextRefs` sieht nur Initial-Prompt +
Task. Im Combined-Workflow haben alle Agenten-Nodes `contextRefs` — außer
`n_quality`? Doch: `n_build_loop`, `n_tests`. `n_pr_doc` hat
`n_verify`, `n_contracts`, `n_slicer`.

#### 1.4 ARTIFACTS

```
- <artifactId> (<type>): <summary> -> <uri>
```

Nutzt `ctx.getArtifacts()`. Ideal für große Diffs/Contracts, die als
`ArtifactRef` abgelegt sind.

#### 1.5 CUSTOM

Wie FOCUSED, aber mit `customRefs` statt `contextInclude`; nutzt
`ContextRefResolver` (siehe §2).

### 2. ContextRefResolver — Referenz-Syntax

| Ref | Bedeutung |
|---|---|
| `nodeId` | ganzer Node-Output |
| `nodeId.field.sub` | Feld im Map-Output |
| `state.key.sub` | Workflow-State |
| `initial` / `initial.field` | strukturierter Initial-Input |
| `lastResult` / `lastResult.field` | letztes strukturiertes Ergebnis |
| `artifact:id` | Artefakt-Referenz |

Reservierte Namen: `state`, `initial`, `lastResult` (dürfen keine Node-IDs sein).

#### 2.1 Beispiel

```json
"contextRefs": ["n_slicer", "n_contracts", "n_assets", "artifact:art-openapi-v1"]
```

Der Runner löst jeden Ref auf und hängt ihn als `<context-value …>` bzw.
`<node-output …>` an den Prompt.

#### 2.2 Fehlerverhalten

Nicht auflösbare Refs werden **still** übersprungen (kein Fehler). Das ist
robust, kann aber zu „fehlendem Kontext" führen — deshalb:
[17](17-test-infrastructure.md) `ContextRefResolverTest`.

### 3. ExecutionPolicy — Grenzen

#### 3.1 Struktur

```java
record ExecutionPolicy(
    GlobalLimits globalLimits,
    Map<String, ComponentLimits> perComponentLimits,
    RetryAndBackoff retryAndBackoff)
```

#### 3.2 `GlobalLimits`

| Feld | YAML | Code-Default |
|---|---|---|
| `maxTotalWorkflowIterations` | 100 | 8 |
| `maxWallClockSeconds` | 2400 | 2400 |
| `maxTotalTokensPerRun` | 450 000 | 450 000 |
| `maxTotalCostUsdPerRun` | 15.00 | 15.0 |
| `maxToolCallsPerRun` | 120 | 120 |
| `maxSubagentInvocationsPerRun` | 18 | 18 |

> ⚠️ **Diskrepanz Iterationen:** YAML 100 vs. Default 8. Wird die YAML
> geladen, gilt 100.

#### 3.3 `ComponentLimits`

```java
record ComponentLimits(
    int maxFixIterations,
    int maxRecipeSynthesisAttempts,
    int maxEvaluatorOptimizerCycles,
    int maxGateRecoveryCycles,
    int maxIncrements,
    int maxRetriesPerIncrement,
    int maxTestRefinementCycles)
```

Defaults: `(3, 2, 2, 2, 12, 2, 1)`.

YAML:

| Component | Werte |
|---|---|
| `wf_migration` | fix 3, recipes 2 |
| `wf_brownfield_extension` | evaluator 2, gate-recovery 2 |
| `wf_greenfield` | increments 12, retries 2 |
| `sub_test_authoring` | refinement 1 |

#### 3.4 `RetryAndBackoff`

```yaml
default_backoff_seconds: 5
backoff_multiplier: 2.0
max_backoff_seconds: 60
abort_on_identical_error_fingerprint_count: 2
detect_agent_ping_pong: true
ping_pong_window_steps: 4
escalate_to_hitl_on_exhaustion: true
```

Defaults identisch.

### 4. BudgetGuard — harte Grenzen

`BudgetGuard.check(iterations, elapsedSeconds, usage, policy)`:

| Prüfung | Quelle | Aktion |
|---|---|---|
| Iterationen ≥ Limit | `completedNodes.size()` / Live-Zähler | `ABORT_BUDGET` |
| Wall-Clock > Limit | `startedAt` oder `startedAtMillis` | `ABORT_BUDGET` |
| `tokens_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `cost_usd_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `tool_calls_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `subagent_invocations_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |

**Usage-Keys** (Map):

```json
{
  "tokens_used": 42000,
  "cost_usd_used": 0.35,
  "tool_calls_used": 18,
  "subagent_invocations_used": 3
}
```

### 5. WorkflowPolicyGate — Loop-Schutz

#### 5.1 Ablauf vor jedem Node

```java
Verdict v = gate.checkBudget(ctx);
if (v == ABORT_BUDGET) → stop
```

Nach einem **fehlgeschlagenen** Node:

```java
Verdict v = gate.recordFailure(ctx, nodeId, errorCode, fingerprint);
if (v == ABORT_REPEATED_FAILURE) → stop + "ask for input"
```

#### 5.2 State-Keys

| Key | Bedeutung |
|---|---|
| `lastErrorFingerprint` | letzter Fingerprint |
| `lastErrorFingerprintRepeats` | Anzahl in Folge |
| `_nodeExecutionCounts` | Iterationszähler |
| `startedAtMillis` | Startzeit |

#### 5.3 Ping-Pong

`detect_agent_ping_pong: true` und `ping_pong_window_steps: 4` sind in der
Policy vorhanden. **Ist-Stand:** Es gibt keinen expliziten Ping-Pong-Detektor
im Gate — nur die Fingerprint-Wiederholung. Das Feld ist für die geplante
Erweiterung reserviert ([16](16-blocker-recovery.md)).

#### 5.4 Beobachtetes Verhalten

`n_apply_code` schlug 4× mit `PATCH_CONFLICT` fehl → `recordFailure` →
`ABORT_REPEATED_FAILURE` → Lauf stoppt mit „aborting to ask for input".
Korrekt im Sinne des Guards, aber ohne fachliche Recovery.

### 6. Zusammenspiel Context ↔ Policy

```mermaid
flowchart TD
    PRE[Pre-Node: checkBudget] -->|CONTINUE| BUILD[ContextAssembler.assemble]
    BUILD --> AGENT[Agent/Node ausführen]
    AGENT -->|OK| NEXT[Nächster Node]
    AGENT -->|FAILED| REC[recordFailure]
    REC -->|CONTINUE| NEXT
    REC -->|ABORT_REPEATED_FAILURE| STOP[Lauf stoppen + Eingabe anfordern]
    PRE -->|ABORT_BUDGET| STOP
```

**Wichtig:** Der Assembler kennt die Policy **nicht**; die Policy begrenzt die
Ausführung, nicht den Kontext. Kontextgröße wird nur indirekt über
`FOCUSED`/`ARTIFACTS` und `maxTokens` je Agent gesteuert.

### 7. Best Practices

| # | Praxis |
|---|---|
| 1 | `FOCUSED` + explizite `contextRefs` statt `FULL` |
| 2 | Nur die Felder referenzieren, die der Agent wirklich braucht |
| 3 | Artefakte als `artifact:`-Ref, nicht als Volltext |
| 4 | `maxTokens` je Agent passend zur Aufgabe (8k Doku … 64k Builder) |
| 5 | Budgets zentral in `execution_policy.yaml`, nicht im Prompt |
| 6 | Usage-Keys immer vollständig in den State schreiben |
| 7 | `startedAtMillis` beim Run-Start setzen (sonst kein Wall-Clock-Limit) |
| 8 | Fingerprint aus `stage|code|normalizedMessage` bilden |

### 8. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Iterationslimit | 100 (YAML) vs. 8 (Default) | einheitlich |
| Ping-Pong | Feld vorhanden, kein Detektor | implementieren |
| Backoff | Policy vorhanden, nicht angewendet | Retry-Loop mit Backoff |
| Usage-Tracking | nur wenn Producer die Keys setzen | zentral im Runner |
| `context-assembly.yaml` | dokumentarisch | vom Code geladen |
| `contextExclude` | nur Anzeige | echte Filterung |

---

## 15 — Konfiguration: `qoc-config/` und Fallback-Kette

> **Status:** implementiert (`FactoryData`, Registries, Policies)
> **Quelle der Wahrheit:**
> [`qoc-config/`](../../../qoc-config/),
> [`config/FactoryData.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/config/FactoryData.java),
> [`../factory/external-directory-spec.md`](../factory/external-directory-spec.md),
> [`../factory/externalization-audit.md`](../factory/externalization-audit.md)
> **Lesereihenfolge:** nach [12](12-execution-flow.md)
> **Abhängig:** alle vorherigen (die Dateien beschreiben die Inhalte)

### 1. Prinzip

> **Code kennt Defaults. Externe Dateien überschreiben sie. Nichts ist Pflicht.**

`qoc-config/` ist das **externe Datenverzeichnis** der Factory. Es enthält
Registries, Policies, Schemas, Agenten, Workflows, Templates, Guardrails,
Permissions und Runbooks. Fehlt eine Datei, greift die nächste Stufe der Kette.

### 2. Ablageort (Ist-Stand, wichtig)

```
2oc/
├── qoc/                     # Git-Repo (Engine, Runner, UI)
│   └── qoc-config -> ../qoc-config     # Symlink
└── qoc-config/              # eigenes Git-Repo (Konfiguration)
    └── .git/
```

**Konsequenzen:**

- `qoc-config/` ist ein **separates Repository**. Änderungen dort werden
  separat committet.
- Der Symlink `qoc/qoc-config` macht die Dateien für lokale Läufe sichtbar.
- `qoc-config.bak/` existiert als Sicherung (in `.gitignore`).
- `factory-data/` ist der historische Name; `engine.factory.data-dir` kann auf
  beide zeigen.

### 3. Fallback-Kette (pro Artefakt)

`FactoryData.open(kind, fileName, classpathResource, explicitPaths)`:

```
1. Expliziter Pfad        engine.<typ>.path / ENGINE_<TYP>_PATH
2. Externes Verzeichnis    $ENGINE_FACTORY_DATA_DIR/<kind>/<datei>
                           (Default: ./factory-data, praktisch ./qoc-config)
3. Classpath               /policy/…, /registry/…, /schemas/…
4. Eingebaute Defaults     z. B. ExecutionPolicy.defaults()
```

**Kein Artefakt ist Pflicht.** Fehlt alles, läuft die Engine mit Defaults.
Unlesbarer Inhalt ist dagegen ein Fehler (kein stilles Ignorieren).

#### 3.1 Konfigurationsschlüssel

| Schlüssel | Env | Default | Bedeutung |
|---|---|---|---|
| `engine.factory.data-dir` | `ENGINE_FACTORY_DATA_DIR` | `./factory-data` | Wurzelverzeichnis |
| `engine.policy.execution.path` | `ENGINE_POLICY_EXECUTION_PATH` | – | Explizite Execution-Policy |
| `engine.policy.factory.path` | `ENGINE_POLICY_FACTORY_PATH` | – | Explizite Factory-Policy |
| `engine.registry.node.path` | `ENGINE_REGISTRY_NODE_PATH` | – | Explizite Node-Registry |
| `engine.scaffold.templates-dir` | `ENGINE_SCAFFOLD_TEMPLATES_DIR` | – | Scaffold-Templates |
| `engine.workspace` | `ENGINE_WORKSPACE` | `.` | Ziel-Workspace |
| `engine.storage` | `ENGINE_STORAGE` | `postgres` | memory/file/sqlite/postgres |

> **Property vs. Env:** `FactoryData.read()` liest zuerst System-Property,
> dann Env. Quarkus mappt `ENGINE_*` auf `engine.*` (Bridge in
> `Engine`/`GenerateConfig`).

### 4. Verzeichnis-Layout

```
qoc-config/
├── README.md                  # Kurzdoku + Ladereihenfolge
├── .gitignore
├── agents/                    # Agent-Profile (JSON)
│   ├── agent_contract_designer.json
│   ├── agent_domain_builder.json
│   ├── agent_quality_evaluator.json
│   ├── agent_test_writer.json
│   ├── agent_pr_documenter.json
│   ├── agent_policy_intake_validator.json
│   ├── agent_spec_slicer.json
│   ├── agent_shared_asset_discovery.json
│   ├── agent_gap_fixer.json
│   ├── agent_recipe_synthesizer.json
│   ├── agent_refactorer.json
│   ├── agent_feature_implementer.json
│   ├── build.json
│   └── plan.json
├── workflows/                 # Workflow-Definitionen (neu)
│   ├── wf_greenfield.json
│   ├── wf_migration.json
│   ├── wf_brownfield_extension.json
│   ├── sub_test_authoring.json
│   └── sub_verification_cascade.json
├── *.json                     # Legacy: Step-Workflows + Combined (Root)
│   ├── wf_greenfield_01_14.json     # Combined (31/54) — AKTIV
│   ├── wf_greenfield_01…14_*.json   # Einzelschritte
│   ├── sub_test_authoring.json      # Duplikat von workflows/
│   └── sub_verification_cascade.json# Duplikat von workflows/
├── registries/
│   ├── node_registry.yaml
│   ├── workflow_registry.yaml
│   ├── agent_registry.yaml
│   ├── tool_registry.yaml
│   └── artifact_registry.yaml
├── policies/
│   ├── execution_policy.yaml
│   ├── factory-policy.yaml
│   └── error_catalog.yaml
├── schemas/
│   ├── workflow-envelope.schema.json
│   └── subagent-execution-handoff.llm-subset.json
├── context/
│   └── context-assembly.yaml
├── templates/
│   ├── maven-pom.mustache
│   └── spring-boot-service/
│       ├── pom.xml.tmpl
│       ├── README.md.tmpl
│       └── src/…/*.tmpl
├── guardrails/
│   └── guardrails.yaml
├── permissions/
│   └── defaults.yaml
└── ops/
    ├── runbook-budget-exceeded.md
    └── runbook-failed-gate.md
```

> ⚠️ **Duplikate:** `sub_test_authoring.json` und `sub_verification_cascade.json`
> existieren **sowohl** im Root **als auch** in `workflows/`. Die Inhalte sind
> aktuell identisch. Perspektivisch: nur `workflows/` behalten.

### 5. Registries

#### 5.1 `node_registry.yaml`

- Kanonische IDs (`node_*`) + `type`, `displayName`, `description`,
  `allowedStatuses`.
- `aliases:` Kurzform → kanonisch (z. B. `patch_applier: node_patch_applier`).
- Wird von `NodeRegistryLoader` in `GraphCompiler.useNodeRegistry(...)`
  installiert. Danach sind Built-ins **plus** Registry-IDs/Aliases gültig.

#### 5.2 `workflow_registry.yaml`

Main: `wf_migration`, `wf_brownfield_extension`, `wf_greenfield`;
Sub: `sub_verification_cascade`, `sub_test_authoring`; Aliases.

#### 5.3 `agent_registry.yaml`

9 kanonische Agenten + Aliases. **Achtung:** Die Registry listet
`agent_feature_implementer`, aber nicht `agent_policy_intake_validator`,
`agent_spec_slicer`, `agent_shared_asset_discovery` — die Dateien existieren,
die Registry ist unvollständig.

#### 5.4 `tool_registry.yaml`

`fn_*`-Funktionen (LST, Callers, Similar Methods, Spring Beans, JPA Graph,
Dependency Tree, Targeted Test, OpenRewrite Recipe, Compiler Log, Churn,
Budget Guard). Die meisten sind **spezifiziert, aber nicht als
MCP-Tools implementiert**.

#### 5.5 `artifact_registry.yaml`

Artefakt-Kinds (`LST`, `JSON`, …) inkl. Beschreibung.

### 6. Policies

| Datei | Zweck | Gelesen von |
|---|---|---|
| `execution_policy.yaml` | Limits, Retry, Backoff | `ExecutionPolicyLoader` |
| `factory-policy.yaml` | Quality Gates, Risiko | `FactoryPolicy` |
| `error_catalog.yaml` | 11 Fehlercodes | Doku/Mapping; Code hat `ErrorCode` |

Details: [09](09-error-handling.md), [10](10-quality-gates.md).

### 7. Schemas

| Datei | Zweck |
|---|---|
| `workflow-envelope.schema.json` | Basis-Envelope + State |
| `subagent-execution-handoff.llm-subset.json` | LLM-Ausgabeschema |

Weitere Schemas (Patch, Risk, Audit, Telemetry, Verification) existieren nur in
`docs/factory/json_schemas.md` (Spec) — siehe [07](07-handoff-formats.md) §9.

### 8. Templates

- `maven-pom.mustache` — Basis-POM.
- `spring-boot-service/` — vollständiges Service-Gerüst:
  - `pom.xml.tmpl`
  - `src/main/java/{{basePackagePath}}/Application.java.tmpl`
  - `src/main/java/{{basePackagePath}}/health/HealthController.java.tmpl`
  - `src/test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl`
  - `README.md.tmpl`

Platzhalter: `{{{basePackage}}}`, `{{{basePackagePath}}}`, `{{{serviceName}}}`,
`{{{javaVersion}}}`, `{{{springBootVersion}}}`.

**Lücke:** ArchUnit-Template enthält nur 1 von 8 Regeln
([11](11-archunit-rules.md) §5).

### 9. Guardrails & Permissions

#### 9.1 `guardrails/guardrails.yaml`

```yaml
input:
  - name: pii-redaction
    type: regex
    patterns: ["…email…", "…phone…", "…ssn…"]
    action: redact
    replacement: "[REDACTED]"
  - name: secret-scan
    type: regex
    patterns: ["(?i)(api[_-]?key|password|secret|token|credential)\\s*[=:]…"]
    action: redact
    replacement: "[REDACTED-SECRET]"
output:
  - name: pii-redaction
    ...
```

#### 9.2 `permissions/defaults.yaml`

Named Rule-Sets:

```yaml
least-privilege:
  - { action: "*", resource: "*", effect: DENY }
  - { action: "read", resource: "*", effect: ALLOW }
  - { action: "external_directory", resource: "*", effect: DENY }
  - { action: "edit", resource: "*", effect: DENY }
  - { action: "write", resource: "*", effect: DENY }
  - { action: "patch", resource: "*", effect: DENY }
  - { action: "shell", resource: "*", effect: ASK }
  - { action: "read", resource: "*.env", effect: ASK }
  - { action: "read", resource: "*.env.*", effect: ASK }
```

**Regel:** DENY gewinnt; „nicht erwähnt" = DENY (least privilege).

### 10. Ops-Runbooks

| Datei | Wann |
|---|---|
| `runbook-budget-exceeded.md` | `ABORT_BUDGET` |
| `runbook-failed-gate.md` | `FAIL_HARD`/`FAIL_RECOVERABLE` |

### 11. Best Practices

| # | Praxis | Begründung |
|---|---|---|
| 1 | Ein SSOT-Verzeichnis (`qoc-config/`) | keine verstreuten Kopien |
| 2 | Policies versionieren | Audit, Reproduzierbarkeit |
| 3 | Keine Secrets in `qoc-config/` | Guardrails/Secret-Scan |
| 4 | Env überschreibt Datei (Quarkus-Standard) | 12-Factor |
| 5 | Fehlende Datei = Default, kaputte Datei = Fehler | vorhersagbar |
| 6 | Registries bei neuen IDs **und** Aliases pflegen | GraphCompiler-Validierung |
| 7 | Workflows nur unter `workflows/` | keine Duplikate |
| 8 | Nested Git-Repos bewusst behandeln | getrennte Commits |

### 12. Bekannte Abweichungen

| # | Punkt | Ist | Soll |
|---|---|---|---|
| 1 | Workflow-Duplikate | Root + `workflows/` | nur `workflows/` |
| 2 | `agent_registry.yaml` | 9 von 12 Agenten | vollständig |
| 3 | `tool_registry.yaml` | `fn_*` spezifiziert, nicht implementiert | MCP-Tools oder entfernen |
| 4 | Schemas | 2 Dateien | 14 Schemas |
| 5 | `context-assembly.yaml` | dokumentarisch | vom Code geladen |
| 6 | Nested `.git` in `qoc-config` | vorhanden | bewusst/entfernt |
| 7 | `qoc-config.bak/` | lokal | nicht versionieren |
| 8 | `factory-data` vs. `qoc-config` | zwei Namen | ein Name |

---

## 16 — Blocker-Recovery: Diagnose, Zielbild, Umsetzungsplan

> **Status:** In Arbeit — Phasen A–D teilweise umgesetzt (2026-11-26)
> **Quelle der Wahrheit:**
> [`docs/blocker-analysis.md`](../blocker-analysis.md),
> [`docs/factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md),
> [`ConditionEvaluator`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ConditionEvaluator.java),
> [`WorkflowStepProviderImpl`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`DefaultNodeDispatcher`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java)
> **Lesereihenfolge:** nach [09](09-error-handling.md), [12](12-execution-flow.md)
> **Abhängig:** [06](06-agent-definitions.md), [08](08-deterministic-nodes.md), [10](10-quality-gates.md)

### 1. Symptom

Testlauf `ses_39a8e3a6…` (2026-11-24):

```
n_increment_dispatcher  COMPLETED  DISPATCHED
n_build_loop            COMPLETED  (LLM-Output)
n_apply_code            FAILED     PATCH_CONFLICT   (4×)
→ "Repeated identical failure at node 'n_apply_code';
   aborting to ask for input: PATCH_CONFLICT"
```

Der Domain Builder meldete faktisch `BLOCKED` (fehlende JPA/Flyway/
PostgreSQL-Dependencies), aber der Workflow hatte **keinen** Recovery-Pfad.
Er lief in `n_apply_code`, scheiterte wiederholt und wurde vom
Fingerprint-Guard gestoppt.

### 2. Ursachen (verifiziert im Code)

#### U1 — `outcome == '...'` wird nicht ausgewertet

`ConditionEvaluator.evalComparison` kennt nur:

- `status` / `lastStatus`
- `state.<key>`
- `<node>.output[.<field>]`
- Legacy: `contains:`, `equals:`, `truthy:`, …

`outcome` ist **keine** erkannte linke Seite → `null` → Fallback auf
String-Legacy → `false`.

**Folge:** `e9b` (`outcome == 'BLOCKED'`) ist wirkungslos.

#### U2 — Fallback wählt die erste Edge

`WorkflowStepProviderImpl.getNextNodeId`:

```java
for (Edge e : outgoing) {
    if (condition != null && ConditionEvaluator.matches(...)) return e.target();
}
return outgoing.get(0).target();   // ← Default
```

**Folge:** `n_build_loop` geht immer zu `n_apply_code` (erste Edge `e9`),
auch bei `BLOCKED`.

#### U3 — `status == '...'` findet kein Feld

`lastStatus` wird nur gesetzt aus:

- `structured["status"]`, oder
- Textmuster `status: X`.

Nodes wie `node_patch_applier` setzen `outcome`/`patch_status`, aber **kein**
`status`. `node_deterministic_scaffolder`, `node_openrewrite_executor`,
`node_test_integrity_snapshot`, `node_policy_risk_classifier`,
`node_audit_logger_and_pr_creator` ebenfalls nicht.

**Folge:** `e3`, `e4`, `e5b`, `e8`, `e10`, `e19a/b`, `e21` matchen nicht.

#### U4 — Boolesche Conditions werden nicht geparst

`e18`/`e18b`/`e18c`/`e7a`/`e19a` enthalten `&&`, `||`, `!`.
Der Evaluator vergleicht die **ganze** linke Seite als String; das scheitert.

**Folge:** Verification-Routing (`FAIL_RECOVERABLE` → Rework) und
Risk-Routing (`HIGH_RISK` → HITL) sind unwirksam.

#### U5 — Subworkflow-Ergebnis wird verdeckt

`handleSubworkflow` liefert Metadaten (`subworkflow`, `runId`, `sessionId`,
`failed`, `paused`); der Runner überschreibt den Node-Output damit. Das
fachliche Ergebnis (`gate_status`) ist danach **nicht** mehr unter
`n_verify.output` erreichbar.

**Folge:** `decision_verification` kann `PASS` nie sicher erkennen.

#### U6 — Risk-Output ohne `hitl_required`

`PolicyRiskClassifier` setzt `final_risk_tier`, `required_approver_roles`,
`triggered_rules`, `diagnostics` — aber **nicht** `status=CLASSIFIED` und
**nicht** `hitl_required`.

**Folge:** `n_hitl_pr` ist unerreichbar.

#### U7 — Kein Triage-Agent

Es gibt keinen `agent_blocker_resolver`. `agent_gap_fixer` ist für
Compiler/Test-Fixes gedacht und nicht in den Greenfield-Workflow verdrahtet.

#### U8 — `all_increments_completed` fehlt

`n_increment_dispatcher` liefert `DISPATCHED` auch ohne offenes Inkrement;
`all_increments_completed` wird nirgends deterministisch berechnet.

**Folge:** Der Build-Loop kann endlos weiterlaufen (bis Budget/Fingerprint).

### 3. Zielbild (4-Stufen-Pyramide)

```
Node-Fehler/Blocker
   │
   ▼
Stufe 1  Deterministischer Guard
         Hard-Stop: ERR_REWARD_HACKING, ERR_POLICY_VIOLATION, Secret-Leak
         Soft: Fingerprint, Budget, Ping-Pong
   │
   ▼ (recoverable)
Stufe 2  Triage-Agent `agent_blocker_resolver` (read-only)
         Klassifiziert: CODE_OR_TEST_DEFECT | CONTRACT_OR_SCHEMA_MISMATCH |
                        MISSING_DEPENDENCY_OR_ENV | SCOPE_OR_SPEC_AMBIGUITY |
                        RESOURCE_OR_BUDGET_LIMIT | SECURITY_OR_INTEGRITY_VIOLATION
         Entscheidet: REPAIR | RESCOPE | NEEDS_HUMAN | UNRECOVERABLE
   │
   ├─ REPAIR/RESCOPE ──► Stufe 3  Recovery-Applier + Rücksprung
   └─ NEEDS_HUMAN ─────► Stufe 4  HITL mit Optionen
```

#### 3.1 Blocker-Taxonomie

| Klasse | Auslöser | Strategie | Zuständig |
|---|---|---|---|
| `CODE_OR_TEST_DEFECT` | Compiler, Tests, ArchUnit, N+1, Smells | **REPAIR** | `agent_gap_fixer` / Builder |
| `CONTRACT_OR_SCHEMA_MISMATCH` | OpenAPI/Avro/SQL ungültig, Inkrement ≠ Vertrag | **REPAIR/RESCOPE** | `agent_contract_designer` |
| `MISSING_DEPENDENCY_OR_ENV` | fehlende Maven-Dependency, DB-Feature | **RESCOPE/CLARIFY** | HITL für Build-Änderung |
| `SCOPE_OR_SPEC_AMBIGUITY` | widersprüchliche Spec, zu großes Inkrement | **RESCOPE/CLARIFY** | HITL |
| `RESOURCE_OR_BUDGET_LIMIT` | Token/Kosten/Iterationen | **CLARIFY** | `decision_escalation` |
| `SECURITY_OR_INTEGRITY_VIOLATION` | Reward Hacking, Secret, Pfadverletzung | **ABORT** | Guard |

#### 3.2 `BlockerResolutionHandoff` (Ziel-Schema)

```json
{
  "outcome": "REPAIR | RESCOPE | NEEDS_HUMAN | UNRECOVERABLE",
  "blocker_class": "MISSING_DEPENDENCY_OR_ENV",
  "target_node": "n_increment_dispatcher",
  "recovery_plan": {
    "action": "UPDATE_INCREMENT_SCOPE",
    "increment_id": "INC-01",
    "mutations": {
      "layer_focus": ["DOMAIN"],
      "deferred_layers": ["PERSISTENCE"],
      "follow_up_action": "REQUEST_DEPENDENCY_APPROVAL"
    },
    "remediation_instructions": "Implementiere zuerst das reine Domänenmodell ohne JPA/Flyway."
  },
  "hitl_request": {
    "title": "Fehlende Persistence-Dependencies in pom.xml",
    "severity": "MEDIUM",
    "options": [
      { "option_id": "APPROVE_DEPS", "label": "Dependencies ergänzen", "resume_target": "n_scaffold" },
      { "option_id": "RESCOPE_DOMAIN", "label": "Nur DOMAIN umsetzen", "resume_target": "n_build_loop" },
      { "option_id": "ABORT", "label": "Lauf abbrechen", "resume_target": "end_policy_rejected" }
    ]
  },
  "rationale": "INC-01 verlangt PERSISTENCE, aber pom.xml enthält keine DB-Starter."
}
```

### 4. Umsetzungsplan (5 Phasen)

#### Phase A — Condition-Engine ertüchtigen (Voraussetzung)

**Ziel:** Conditions müssen das tun, was sie sagen.

1. `outcome` als Alias auf den letzten strukturierten Output
   (`lastStructuredResult.outcome`).
2. Boolescher Mini-Parser für `&&`, `||`, `!`, Klammern.
3. Optional: `<node>.output.<field> == <zahl|bool>` typisiert.
4. **Unbekannte linke Seite = harter Validierungsfehler** beim Graph-Load
   (nicht still `false`).

**Tests:** `ConditionEvaluatorTest` erweitern (Wahrheitstafeln),
`GraphCompiler`-Validierung für unbekannte Pfade.

#### Phase B — Output-Vereinheitlichung

1. Jeder deterministische Node setzt **`status`** (kanonisch) **und**
   `outcome` (fachlich).
2. `NodeResult.text` = `status`.
3. Subworkflow: `structured.putAll(execution.result())` (Map) bzw.
   `structured.put("result", execution.result())`.

**Tests:** `NodeDataContractTest`, `StrictResolutionNodeSetTest`,
Subworkflow-Propagationstest.

#### Phase C — Recovery-Agent + Graph

1. `qoc-config/agents/agent_blocker_resolver.json` ✅ erstellt (read-only, jsonOutput,
   Schema = `BlockerResolutionHandoff`).
2. `qoc-config/agents/agent_recovery_applier`? **Nein** — deterministisch:
   `node_recovery_applier` (State-Mutationen, keine Dateien).
3. Graph-Änderungen in `wf_greenfield_01_14.json` ✅ (31 Nodes, 54 Edges):

| Von | Nach | Bedingung |
|---|---|---|
| `n_build_loop` | `n_blocker_handler` | `outcome == 'BLOCKED'` |
| `n_apply_code` | `n_blocker_handler` | `status == 'PATCH_REJECTED'` |
| `n_contract_validate` | `n_blocker_handler` | `status == 'INVALID'` (nach 2 Retries) |
| `n_quality` | `n_blocker_handler` | `outcome == 'NEEDS_REFACTORING'` (nach 2) |
| `n_blocker_handler` | `n_increment_dispatcher` | `outcome == 'RESCOPED'` |
| `n_blocker_handler` | `n_hitl_escalation` | `outcome == 'NEEDS_HUMAN'` |
| `n_blocker_handler` | `end_non_retryable` | `outcome == 'UNRECOVERABLE'` |

4. Guardrails:
   - `recovery_count` pro Inkrement (State), `>= 2` → `NEEDS_HUMAN`.
   - Harte Klassen (`SECURITY…`) direkt `end_policy_rejected`.

#### Phase D — Risk/HITL reparieren

1. `PolicyRiskClassifier` setzt `status=CLASSIFIED` und `hitl_required`
   (aus `final_risk_tier == HIGH_RISK` oder Trigger-Regeln).
2. `decision_verification` nutzt `n_verify.output.gate_status` (nach Phase B
   verfügbar).
3. `budget_ok`/`fingerprint_count`/`ping_pong` zentral im Runner in den
   Gate-Output schreiben.

#### Phase E — Increment-Lifecycle

1. `IncrementDispatcher` liefert `ALL_COMPLETED` (eigener Status) statt
   `DISPATCHED` ohne ID.
2. `all_increments_completed` als State-Key setzen.
3. `completed_increments` aus `n_apply_code`-Erfolgen fortschreiben.

### 5. Akzeptanzkriterien

| # | Szenario | Erwartung |
|---|---|---|
| 1 | `n_build_loop` → `BLOCKED` | `n_blocker_handler` läuft, Klassifikation + Plan |
| 2 | `MISSING_DEPENDENCY` | `NEEDS_HUMAN` → `n_hitl_escalation` |
| 3 | `SCOPE_TOO_BROAD` | `RESCOPED` → `n_increment_dispatcher` mit angepasstem `layer_focus` |
| 4 | `UNRECOVERABLE` | `end_non_retryable` |
| 5 | 2× Recovery ohne Erfolg | `NEEDS_HUMAN` (kein dritter Versuch) |
| 6 | `FAIL_HARD` im Gate | `end_non_retryable` (nicht `n_risk`) |
| 7 | `FAIL_RECOVERABLE` (Coverage) | `n_tests` (nicht `n_risk`) |
| 8 | `HIGH_RISK` | `n_hitl_pr` |
| 9 | alle Inkremente fertig | `ALL_COMPLETED` → `n_verify` |
| 10 | `ERR_REWARD_HACKING` | sofort `POLICY_REJECTED`, kein Recovery |

### 6. Teststrategie

| Test | Inhalt |
|---|---|
| `ConditionEvaluatorTruthTableTest` | `&&`, `\|\|`, `!`, Klammern, `outcome` |
| `GraphConditionValidationTest` | unbekannte Pfade = Load-Fehler |
| `BlockerResolverSchemaTest` | Agent-Output gegen Schema |
| `RecoveryRoutingTest` | 10 Akzeptanzszenarien als Graph-Tests |
| `SubworkflowResultPropagationTest` | `gate_status` sichtbar |
| `RiskClassifierHitlTest` | `hitl_required` korrekt |
| `IncrementCompletionTest` | `ALL_COMPLETED` |

### 7. Risiken

| Risiko | Auswirkung | Gegenmaßnahme |
|---|---|---|
| Condition-Parser ändert Bestandsverhalten | andere Workflows routen neu | Feature-Flag + Tests aller Workflows |
| Recovery-Agent halluziniert Re-Scope | falsche Inkremente | deterministischer Applier validiert Mutationen |
| Endlosschleife Recovery | Kosten | `recovery_count >= 2` + Budget |
| HITL-Flut | Betrieb | nur `NEEDS_HUMAN`-Klassen, Rest automatisch |
| Graph-Änderung bricht Edges | Lauf hängt | GraphCompiler + Edge-Validierung |

### 8. Reihenfolge (kritischer Pfad)

```
A (Condition-Engine)
  └─► B (Output-Vereinheitlichung)
        ├─► D (Risk/HITL)
        ├─► E (Increment-Lifecycle)
        └─► C (Recovery-Agent + Graph)
                └─► Tests + Doku
```

**A und B sind Voraussetzung für alles andere.** Ohne sie bleibt jede
Recovery-Edge unwirksam.

### 9. Aufwand (Schätzung)

| Phase | Aufwand |
|---|---|
| A | 2–3 Tage |
| B | 1–2 Tage |
| C | 2–3 Tage |
| D | 1 Tag |
| E | 1 Tag |
| Tests/Doku | 2 Tage |
| **Summe** | **~9–12 Tage** |

### 10. Referenzen

- [`../blocker-analysis.md`](../blocker-analysis.md) — erste Analyse
- [`../factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md) — Architektur-Entwurf
- [`../factory/opencode-analyse-verbesserungen.md`](../factory/) — verwandte Ideen (falls vorhanden)

---

## 17 — Test-Infrastruktur: 7 Kern-Tests + 3 geplante

> **Status:** 62 Testklassen / 384 `@Test`-Methoden / 1 IT im `workflow-runner`
> **Quelle der Wahrheit:** [`workflow-runner/src/test/`](../../workflow-runner/src/test/)
> **Lesereihenfolge:** zuletzt
> **Abhängig:** [08](08-deterministic-nodes.md), [10](10-quality-gates.md), [13](13-subworkflows.md), [16](16-blocker-recovery.md)

### 1. Teststrategie

#### 1.1 Pyramide

```
        ┌──────────────────────┐
        │ 1 IT (TestRunnerLive)│   echte Engine + Provider (optional)
        ├──────────────────────┤
        │ 61 Unit/Slice-Tests  │   deterministisch, keine LLM-Calls
        └──────────────────────┘
```

#### 1.2 Prinzipien

| # | Prinzip |
|---|---|
| 1 | **Determinismus:** Unit-Tests rufen kein echtes LLM. |
| 2 | **Temp-Workspaces:** jeder Datei-Test nutzt `@TempDir`. |
| 3 | **Fake-Executables:** Gates testen `ProcessRunner` mit Skripten, nicht mit Maven. |
| 4 | **Schema-first:** Agent-/Handoff-Tests prüfen `responseSchema`. |
| 5 | **Ein Test = ein Verhalten.** |
| 6 | **Deutsche/englische Namen gemischt** — Methodennamen sind die Doku. |
| 7 | **Keine `@Disabled`** (verboten durch Gate 1, gilt auch hier). |

### 2. Die 7 Kern-Tests (implementiert)

#### T1 — `ScaffoldEndToEndTest` (7 Tests)

**Pfad:** `factory/scaffold/ScaffoldEndToEndTest.java`

| Prüft | Warum wichtig |
|---|---|
| Rendert ein echtes Quarkus-Projekt | Template + Variablen |
| `pom.xml` enthält erwartete Dependencies | Buildbarkeit |
| `Application.java`, `HealthController.java` entstehen | Struktur |
| ArchUnit-Test wird erzeugt | Gate 5 vorbereitet |
| Idempotenz: zweiter Lauf ohne Konflikt | [08](08-deterministic-nodes.md) §3.1 |
| Abweichende Datei → `TEMPLATE_CONFLICT` | Schutz vor Overwrite |
| `basePackage`/`basePackagePath` korrekt | Pfad-Rendering |

#### T2 — `DeterministicFactoryNodeDispatcherTest` (6 Tests)

**Pfad:** `runner/DeterministicFactoryNodeDispatcherTest.java`

| Prüft |
|---|
| Alle Factory-Node-Typen sind registriert |
| Aliases (`patch_applier` → `node_patch_applier`) funktionieren |
| Unbekannter Typ → `UNKNOWN_NODE_TYPE` |
| Input-Merging (`mcpArgs` überschreibt Input) |
| `GlobalStatus`/`ErrorCode` werden gesetzt |
| Handler-Reihenfolge (Contributor überschreibt nicht Built-ins) |

#### T3 — `GateArchitectureAndQualityTest` (3 Tests)

**Pfad:** `factory/gate/GateArchitectureAndQualityTest.java`

| Prüft |
|---|
| ArchUnit-Fehler → `FAIL_ARCHUNIT` + `ERR_ARCHUNIT_VIOLATION` |
| Neue Klone → `FAIL_CLONE_OR_SMELL_REGRESSION` + `ERR_SMELL_OR_CLONE` |
| Schwellenwerte (`max_new_design_smells`, `max_new_implementation_smells`) |

#### T4 — `GateCompileAndUnitTest` (4 Tests)

**Pfad:** `factory/gate/GateCompileAndUnitTest.java`

| Prüft |
|---|
| Fehlendes Build-File → `FAIL_COMPILE` |
| Compiler-Fehler → Diagnostics + `ERR_COMPILE_API` |
| Surefire-Report mit Failures → `FAIL_UNIT_TEST` + `ERR_TEST_ASSERTION` |
| Timeout → `TIMEOUT` + `GlobalStatus.TIMEOUT` |

#### T5 — `GateContractCompatibilityTest` (3 Tests)

**Pfad:** `factory/gate/GateContractCompatibilityTest.java`

| Prüft |
|---|
| `openapi-diff` Exit ≠ 0 → `FAIL_BREAKING_CONTRACT_CHANGE` + `ERR_CONTRACT_BREAK` |
| `buf` Exit ≠ 0 → Breaking Proto |
| Tool fehlt (Exit 127) → „skipped", kein Fehler |

#### T6 — `GatePersistenceAndIntegrationTest` (4 Tests)

**Pfad:** `factory/gate/GatePersistenceAndIntegrationTest.java`

| Prüft |
|---|
| Flyway-Dry-Run fehlgeschlagen → `FAIL_SCHEMA_MIGRATION` + `ERR_SCHEMA_CONFLICT` |
| Integrationstest fehlgeschlagen → `FAIL_INTEGRATION_TEST` |
| Query-Count > Limit → `FAIL_N_PLUS_ONE_THRESHOLD` + `ERR_N_PLUS_ONE_QUERY` |
| Fehlendes Command → skipped |

#### T7 — `GateSecuritySupplyChainTest` (4 Tests)

**Pfad:** `factory/gate/GateSecuritySupplyChainTest.java`

| Prüft |
|---|
| Secret gefunden → `FAIL_SECRET_DETECTED` + `ERR_POLICY_VIOLATION` (POLICY_REJECTED) |
| Verbotene Lizenz → `FAIL_LICENSE` |
| Critical CVE → `FAIL_CRITICAL_VULNERABILITY` + `ERR_CVE_CRITICAL` |
| SAST-Finding → `ERR_POLICY_VIOLATION` |

### 3. Die 3 geplanten Tests

#### P1 — `GreenfieldWorkflowValidationTest`

**Ziel:** `wf_greenfield_01_14.json` statisch validieren.

| Assertion |
|---|
| 31 Nodes, 54 Edges |
| Jede Node-ID eindeutig |
| Jede Edge referenziert existierende Nodes |
| Jeder `agentRef` existiert in `qoc-config/agents/` |
| Jeder `workflowRef` existiert in `qoc-config/workflows/` |
| Jede `condition` ist syntaktisch gültig (Parser!) |
| Jede Condition nutzt nur gesetzte Felder |
| Kein Zyklus außer den beabsichtigten Loops |
| Alle `contextRefs` existieren |

**Warum:** Hätte die Condition-Defekte aus [16](16-blocker-recovery.md)
früh gefunden.

#### P2 — `GreenfieldIncrementStateTest`

**Ziel:** Increment-Lifecycle deterministisch prüfen.

| Assertion |
|---|
| `depends_on` wird respektiert |
| `completed_increments` schreitet fort |
| `ALL_COMPLETED` wird erkannt |
| `retry_count`/`recovery_count` Limits |
| Kein Inkrement wird doppelt dispatcht |

#### P3 — `PatchApplierGuardTest`

**Ziel:** Pfad- und Inhalts-Guards.

| Assertion |
|---|
| `..`-Pfade werden abgelehnt (`PATH_POLICY_VIOLATION`) |
| Absolute Pfade außerhalb Workspace abgelehnt |
| `pom.xml` ohne Allowlist abgelehnt |
| Secret im Diff → Reject |
| `git apply --check` Fehler → `PATCH_CONFLICT` |
| Gültiger Diff → `PATCH_APPLIED` + Dateiinhalt |

### 4. Weitere implementierte Tests (Auszug)

#### 4.1 Nodes & Handler

| Test | Tests | Prüft |
|---|---|---|
| `PatchApplierTest` | 8 | Pfade, Diff, Konflikt, Secret |
| `TestIntegritySnapshotTest` | 9 | Hashes, `@Disabled`, Excludes, Baseline |
| `PolicyIntakeValidatorTest` | 6 | Pflichtfelder, Risiko, Policy |
| `SpecCompletenessAndSlicerTest` | 5 | Nested Descriptor, Increments |
| `ContractValidatorTest` | 3 | OpenAPI/Avro/SQL |
| `IncrementDispatcherTest` | 4 | `depends_on`, Dispatch |
| `OpenRewriteExecutorTest` | 2 | Recipes, Changed Files |
| `SharedAssetDiscoveryTest` | 3 | BOMs, Reuse |
| `ScaffolderTest` | 4 | Rendering, Konflikt |
| `GovernanceDeliveryTest` | 4 | Risk, Audit, Telemetry |
| `GateTestIntegrityTest` | 3 | Reward Hacking |
| `DeterministicFactoryNodeDispatcherTest` | 6 | Dispatch |

#### 4.2 Runner & Modell

| Test | Tests | Prüft |
|---|---|---|
| `ConditionEvaluatorTest` | 12 | **nur** unterstützte Syntax |
| `ContextRefResolverTest` | 11 | Refs, verschachtelte Pfade |
| `ContextAssemblerTest` | 3 | FULL/FOCUSED/ARTIFACTS |
| `WorkflowContextTest` | 4 | State, Outputs, Artefakte |
| `WorkflowPolicyGateTest` | 11 | Budget, Fingerprint |
| `NodeDataContractTest` | 11 | Node-Data-Felder |
| `StrictResolutionNodeSetTest` | 10 | Registry-Validierung |
| `WorkflowEnvelopeValidatorTest` | — | 12 Budget-Felder |
| `NodeRegistryLoaderTest` | — | YAML-Laden |
| `GraphCompilerTest` | — | Graph-Validierung |

#### 4.3 Gesamt

| Kennzahl | Wert |
|---|---|
| Testklassen | 62 |
| `@Test`-Methoden | 384 |
| Integrationstests | 1 (`TestRunnerLiveIT`) |
| Fabrik-Testklassen | 17 |

### 5. Test-Kommandos

```bash
cd qoc

# Alle Runner-Tests
mvn -pl workflow-runner test

# Einzelne Klasse
mvn -pl workflow-runner test -Dtest=ScaffoldEndToEndTest

# Muster
mvn -pl workflow-runner test -Dtest='Gate*Test'

# Gesamtrepo (Engine + Quarkus)
mvn test
```

**Hinweis:** Die Quarkus-Suite nutzt Testcontainers und kann > 2 min dauern.
Für schnelle Iteration nur `-pl workflow-runner` ausführen.

#### 5.1 Debug

```bash
mvn -pl workflow-runner test -Dtest=GateCompileAndUnitTest -X
```

Surefire-Reports: `workflow-runner/target/surefire-reports/`.

### 6. Testdaten & Fixtures

| Fixture | Verwendung |
|---|---|
| `@TempDir` | alle Datei-Tests |
| Fake-Executables (`#!/bin/sh`, Exit-Code) | Gate-Tests |
| Inline-JSON | Handoff-/Schema-Tests |
| `qoc-config/templates/` | Scaffold-Test |
| `test_integrity_baseline.json` | Gate-1-Test |
| `docs/temp/wf-steps/*.json` | manuelle Lauf-Referenz |

### 7. Best Practices

| # | Praxis |
|---|---|
| 1 | Kein Netzwerk in Unit-Tests |
| 2 | Kein echtes LLM; `scripted`-Provider für Agent-Flows |
| 3 | Fake-Executables statt Maven in Gates |
| 4 | `@TempDir` + relative Pfade |
| 5 | Ein Assertion-Cluster pro Test (max 3–4) |
| 6 | Diagnose-Strings prüfen (`ERR_…`, `FAIL_…`) |
| 7 | Tests als Regressionsschutz für jede Condition-Änderung |
| 8 | Kein `Thread.sleep` (Awaitility oder deterministisch) |
| 9 | Coverage-Ziel ≥ 80 % (JaCoCo, Repo-Gate) |
| 10 | Neue Node-Typen: eigener Test + Registry-Test |

### 8. Bekannte Lücken

| # | Lücke | Risiko | Empfehlung |
|---|---|---|---|
| 1 | Kein Test für `wf_greenfield_01_14` | Condition-Defekte unentdeckt | P1 |
| 2 | Kein Increment-Lifecycle-Test | Endlosschleife | P2 |
| 3 | `PatchApplierTest` deckt Guards teilweise | Pfadverletzung | P3 |
| 4 | Keine Subworkflow-Propagation | `gate_status` verloren | neuer Test |
| 5 | Keine Condition-Validierung beim Load | stille Fallbacks | Parser + Validator |
| 6 | `TestRunnerLiveIT` nicht in CI | Engine-Integration ungetestet | CI-Job mit Provider-Mock |
| 7 | Keine Performance-/Timeout-Tests | Gate-Laufzeiten | eigener Slow-Test-Tag |

### 9. CI-Vorschlag

```yaml
jobs:
  unit:
    steps:
      - run: mvn -pl workflow-runner test
  engine:
    steps:
      - run: mvn -pl engine test
  quarkus:
    services: [postgres]
    steps:
      - run: mvn -pl quarkus test
  quality:
    steps:
      - run: mvn verify   # JaCoCo ≥ 80 %
```

Details zur Quarkus-Testumgebung: [`../engineering/Test.md`](../engineering/Test.md).
