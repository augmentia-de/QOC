# 01 — QOC Architektur: Module, Schichten, Regeln

> **Status:** implementiert
> **Quelle der Wahrheit:**
> [`pom.xml`](../../pom.xml),
> [`engine/src/main/java/de/augmentia/oc/engine/`](../../engine/src/main/java/de/augmentia/oc/engine/),
> [`docs/engineering/Layering.md`](../engineering/Layering.md),
> [`docs/engineering/Unified-Storage.md`](../engineering/Unified-Storage.md)
> **Lesereihenfolge:** Einstieg
> **Abhängig:** keine
> **Führt zu:** [02 Session Engine](02-session-engine.md), [03 Workflow Engine](03-workflow-engine.md)

## 1. Was ist QOC?

QOC ist eine Java-21-Implementierung einer **Agenten- und Workflow-Plattform**:

- **Session Engine** — Chat-Sessions, Agenten, Tools, Permissions, Journal.
- **Workflow Engine** — deterministische Graphen mit Agenten-Nodes.
- **Factory** — ein Workflow-System (Greenfield/Migration/Brownfield) auf
  derselben Engine ([04](04-factory-and-terms.md)).

## 2. Maven-Module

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

## 3. Schichten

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

### 3.1 `engine.core` — reines Java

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

### 3.2 `engine.runtime` — Verhalten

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

### 3.3 `engine.adapter.*` — Technik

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

## 4. Architekturregeln

1. **Keine `Impl`-Klassen außerhalb der Adapter.**
2. **Paketprivate Implementierungen**, öffentliche Schnittstellen an Ports.
3. **Fabrikmethoden an der Schnittstelle** (`create`, `of`, `defaults`).
4. **Unveränderliche Werte** (Records, `List.copyOf`, `Map.copyOf`).
5. **Fehler typisiert** (kein `null`-Sentinel).
6. **ArchUnit-Gates** sichern die Schichtung (sobald Pakete existieren).
7. **Neue Abhängigkeiten nur über BOMs** und mit Begründung.

## 5. Storage-Linie

`engine.storage` steuert **alle Daten**:

| Wert | Runtime | Workflows | Agents | MCP |
|---|---|---|---|---|
| `memory` | In-Memory | In-Memory | In-Memory | JSON-File |
| `file` | In-Memory | File | File | JSON-File |
| `sqlite` | SQLite | SQLite | SQLite | JSON-File |
| `postgres` | Postgres | Postgres | Postgres | JSON-File |

Details: [`../engineering/Unified-Storage.md`](../engineering/Unified-Storage.md).

## 6. Betriebsmodi

| Modus | Beschreibung |
|---|---|
| **Quarkus (JVM)** | HTTP/REST, UI, MCP-Client, A2A |
| **Quarkus native** | GraalVM-Binary, eingeschränkte Reflection |
| **CLI** | Einmal-Prompt / Werkzeuge |
| **workflow-runner** | eingebettete Workflow-Ausführung (Tests/Standalone) |
| **In-Memory** | ephemeral, keine DB |

## 7. Abhängigkeitsrichtung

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

## 8. Sicherheitsmodell (Überblick)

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

## 9. Observability

| Signal | Ort |
|---|---|
| Logs | `qoc.log` (rotierend, JSON) |
| LLM-Traces | `llm.log.0..19` |
| Audit | `event`-Tabelle, Retention |
| Metriken | Micrometer (Quarkus) |
| Tracing | OpenTelemetry (optional) |

## 10. Weiterlesen

- [02 Session Engine](02-session-engine.md) — Sessions, Tools, Permissions
- [03 Workflow Engine](03-workflow-engine.md) — Graphen, Executor, Recovery
- [04 Factory & Begriffe](04-factory-and-terms.md) — Einordnung der Factory
- [`../engineering/Core.md`](../engineering/Core.md) — Core-Details
- [`../engineering/Layering.md`](../engineering/Layering.md) — Schichtregeln
