# 02 — Session Engine: Sessions, Journal, Tools, Permissions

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

## 1. Was ist eine Session?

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

## 2. Lebenszyklus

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

## 3. Kernbausteine

### 3.1 `SessionService`

- Erstellt Sessions (`createSession`) inkl. Projekt/Workspace.
- Verwaltet Claims (`ClaimStore`) gegen Doppelverarbeitung.
- Löscht Inbox (`removeInbox`), beendet Sessions.
- Arbeitet mit `SessionWake` (im Workflow no-op).

### 3.2 Conversation

Nachrichtentypen (Engine-Modell):

| Typ | Inhalt |
|---|---|
| `UserMessage` | Text, Dateien, Agenten, Skills, Metadata |
| `AssistantMessage` | Inhalt (Text/ToolCall/Thinking), Modell, Tokens, Finish |
| `ToolResult` | Ergebnis eines Tool-Aufrufs |

Persistenz: `session_message` (DB) mit `seq`, `type`, `data` (jsonb),
`parent_id`.

### 3.3 Journal (Event-Sourcing)

Jede Zustandsänderung ist ein Event (`event`-Tabelle):

| Feld | Bedeutung |
|---|---|
| `aggregate_id` | Session-ID |
| `seq` | lückenlose Sequenz |
| `type` | Event-Typ |
| `version` | Schema-Version |
| `data` | JSON-Payload |

**Vorteile:** Replay, Audit, Recovery, unveränderliche Historie.

### 3.4 Snapshots

`Snapshot` + `snapshot_file` speichern Workspace-Zustände für **Revert**.
Aktiviert über `engine.revert.snapshot.enabled`.

### 3.5 ToolRuntime

Führt Tools mit:

1. Permission-Prüfung,
2. Timeout (`engine.step.timeout-seconds`),
3. Hooks (pre/post),
4. Output-Cache (`tool_result_cache`),
5. Tool-Output-Store (große Ausgaben, LRU).

### 3.6 Tool-Registry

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

### 3.7 MCP

- `McpServerManager`: connect, discover, register, reload.
- `McpClientResource`: `/api/mcp-client/servers` (CRUD, Tools, Reload).
- Persistenz: `mcp-servers.json` (UI-registrierte Server).
- Relative URLs: `/api/test/mcp` → `http://localhost:<port>/api/test/mcp`.
- Test-Service: `/api/test/mcp` (Tool `add`, `check_stock`).

Details: [`../engineering/MCP-UI-Integration.md`](../engineering/MCP-UI-Integration.md).

## 4. Permissions

### 4.1 Modi

| Modus | Verhalten |
|---|---|
| `least-privilege` | alles DENY, Reads ALLOW, Shell ASK |
| `allow-all` | alles ALLOW (OpenCode-kompatibel) |

Konfiguration: `engine.permission.default`.

### 4.2 Regeln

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

### 4.3 Ask-Modi

`engine.permission.ask-mode`:

| Wert | Verhalten |
|---|---|
| `deny` (Default) | ASK → DENY (headless) |
| `allow` | ASK → ALLOW |
| `interactive` | ASK → Approval-Flow |

### 4.4 RBAC

- `Principal` (User/Admin/System), `ownerId`, `rolesAllowed`.
- `SessionAccessGuard` prüft Owner/Rollen **manuell** (kein
  `@RolesAllowed` auf Proxy-Klassen).
- System-Token: `X-System-Token` → `Principal.system()`.

Details: [`../engineering/Two-Agent-Systems.md`](../engineering/Two-Agent-Systems.md),
[`../CONFIG.md`](../CONFIG.md).

## 5. Provider & Modelle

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

## 6. Context & Prompts

`ContextBuilder` setzt den Prompt zusammen:

1. System-Prompt (Agent),
2. Instructions (`AGENTS.md`, global/projekt),
3. Skills (JIT-Auswahl),
4. Conversation,
5. Tool-Snapshot.

Optionen: `SkillFilterOptions`, `InstructionLoader`, `Option<InstructionStore>`.

## 7. HTTP-API (Auszug)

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

## 8. Recovery & Retention

### 8.1 Crash-Recovery

Beim Start:

1. `DatabaseMigration.migrate()` (nur DB-Modi).
2. `WorkflowRecovery` importiert QOC-Agents/Workflows.
3. `QocEngine.recover()` scannt unterbrochene Sessions.
4. Workflow-Runs werden separat fortgesetzt ([03](03-workflow-engine.md)).

### 8.2 Retention

| Key | Default | Wirkung |
|---|---|---|
| `engine.session.retention-days` | 7 | Sessions löschen |
| `engine.audit.retention-days` | 2 | Events/ToolOutputs/Snapshots |

## 9. Observability

| Signal | Pfad/Key |
|---|---|
| QOC-Log | `${LOG_DIR}/qoc.log` (2 MiB × 10) |
| LLM-Trace | `${LOG_DIR}/llm.log` (2 MiB × 20) |
| Trace-Grenzen | `engine.llm-trace.*` |
| Audit | `event`-Tabelle |

## 10. Best Practices

| # | Praxis |
|---|---|
| 1 | Sessions klein halten; bei Bedarf `compact`. |
| 2 | Permissions least-privilege; ASK nur interaktiv. |
| 3 | Große Tool-Outputs über den Output-Store, nicht in die Conversation. |
| 4 | Journal nie manuell ändern (Event-Sourcing). |
| 5 | Snapshots nur bei aktiviertem Revert. |
| 6 | Provider-Keys ausschließlich aus der Umgebung. |
| 7 | Retention in Dev kurz, in Prod nach Compliance. |

## 11. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| `SessionWake` | no-op | Auto-Resume von Subagents |
| `@RolesAllowed` | nicht nutzbar (Proxy) | manuelle Guards |
| File-Runtime | in-memory | eigenes Journal (geplant) |
| MCP-Persistenz | JSON-File | DB-Tabelle (geplant) |

## 12. Weiterlesen

- [03 Workflow Engine](03-workflow-engine.md)
- [`../engineering/Core.md`](../engineering/Core.md)
- [`../engineering/InMemory.md`](../engineering/InMemory.md)
- [`../engineering/Test.md`](../engineering/Test.md)
