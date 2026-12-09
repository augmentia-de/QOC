# FEATURES.md – Funktionsübersicht QOC

> **Status:** 2026-12-09
> **Geltungsbereich:** `qoc/` – Engine, Workflow-Runner, Team-Modul, Quarkus-App und React-UI
> **Quelle der Wahrheit:** Code, `quarkus/src/main/resources/application.properties`, `qoc-config/`
> **Zweck:** Kompaktes Inventar der vorhandenen Funktionen, getrennt nach Chat, Workflow und Team, inklusive der wichtigsten Schalter und der Übergänge zwischen den drei Flächen.
> **Legende:** `implementiert` = im Code vorhanden und verdrahtet · `partial` = Kernpfad vorhanden, benannte Lücken · `design` = Zielbild, nicht als Feature zählen.

Dieses Dokument ist kein Marketingtext und keine Spezifikation. Es beschreibt den
aktuellen Stand. Wo eine Funktion nur unter einem Build-Profil, einem Flag oder
einem Add-on verfügbar ist, steht das ausdrücklich dabei.

---

## 1. Gesamtbild

QOC hat drei Produktflächen und einen gemeinsamen Unterbau:

| Fläche | Rolle | Einstieg |
|---|---|---|
| **Chat** | Interaktive Session mit Agent, Tools, Freigaben und Live-Stream | React-UI `/chat`, REST/SSE unter `/api/session`, `/api/event` |
| **Workflow** | Deterministische Graph-Ausführung mit Agenten, Gates, HITL und Recovery | React-UI `/workflow/`, REST unter `/api/workflows`, `/api/hitl` |
| **Team** | Mehrere Agenten mit Lead, Routing, Diskussion, Delegation und Hiring | React-UI `/teams`, HTTP unter `/api/teams`, Team-Sessions im Chat, Workflow-Nodes `team_*` |

Gemeinsam genutzt werden:

- Sessions, Journal, Claims und Recovery
- Agenten-Katalog und Agent-Store
- Tool-Snapshot, Tool-Runtime und Berechtigungen
- HITL (Fragen, Tool-Freigaben, Workflow-Pausen)
- Persistenz (Memory, Datei, SQLite, PostgreSQL)
- Authentifizierung, Rollen und Ownership
- SSE-Events, Audit, Token-/Kosten-Abrechnung

```mermaid
flowchart LR
    UI[React-UI<br/>Chat · Workflow · HITL · Runs]
    CHAT[Chat<br/>Session + Agent + Tools]
    WF[Workflow<br/>Graph + Nodes + Gates]
    TEAM[Team<br/>Lead + Rollen + Routing]
    ENGINE[Engine<br/>Session · Journal · Tools · Permissions]
    STORE[(Memory · File<br/>SQLite · PostgreSQL)]

    UI --> CHAT
    UI --> WF
    UI --> TEAM
    CHAT --> ENGINE
    WF --> ENGINE
    TEAM --> ENGINE
    ENGINE --> STORE
    WF -. Team-Nodes .-> TEAM
    TEAM -. Team-Session .-> ENGINE
```

---

## 2. Chat

**Status:** implementiert. Der Chat ist die interaktive Oberfläche auf der
Session-Engine. Ein Workflow-Lauf ist ebenfalls eine Session, aber mit einem
Graph als Schrittquelle.

### 2.1 Sessions und Verlauf

| Funktion | Verhalten |
|---|---|
| Session anlegen | Agent optional; ohne Agent greift `engine.default-agent` (Default `build`) |
| Session-Liste | sichtbare Sessions des Aufrufers; Admins sehen mehr |
| Session-Details | Agent, Verzeichnis, Kosten, Tokens, Erstellzeit, Team-Bindung |
| Agent wechseln | `POST /api/session/{id}/agent`; Tool-Snapshot und Berechtigungen werden neu aufgebaut |
| Prompt senden | synchroner Turn über `POST /api/session/{id}/prompt` |
| Live-Stream | SSE über `/api/event?session=...&live=true`; Text-Deltas, Tool-Calls, Fehler, Retries, Subagent- und Shell-Events |
| Reconnect | UI verbindet nach 3 s neu; Replay und Live-Puffer sind getrennt begrenzt |
| Interrupt | kooperativer Abbruch des laufenden Turns |
| Resume | unterbrochene bzw. pausierte Turns fortsetzen |
| Prompt-Inbox | Engine-Modell kennt `QUEUE` und `STEER`; die UI nutzt aktuell den normalen Prompt-Pfad und `Interrupt` |
| Titel | automatisch erzeugen oder explizit setzen |
| Todo-Liste | pro Session lesen; `todowrite` schreibt sie |
| Kompaktieren | manuell und automatisch; siehe 2.4 |
| Revert | Datei-Snapshots zurückrollen; nur bei `engine.revert.snapshot.enabled=true` |
| Fork/Tree | Session-Baum lesen, an einer Nachricht forken |
| Session verschieben | Workspace-Verzeichnis wechseln (Owner-/Admin-Pfad) |
| Session löschen | explizit; Retention räumt zusätzlich nach Frist auf |
| Nachrichtenfenster | UI lädt seitenweise ältere Nachrichten nach |
| Projektion | `session_message` ist ein Read-Model des Journals; Verify/Repair und Startup-Check vorhanden |

Wichtige Endpunkte: `GET/POST /api/session`, `POST /api/session/{id}/prompt`,
`POST /api/session/{id}/interrupt`, `POST /api/session/{id}/compact`,
`POST /api/session/{id}/revert`, `POST /api/session/{id}/fork`,
`GET /api/session/{id}/tree`, `GET /api/session/{id}/messages`,
`GET /api/session/{id}/tasks`, `GET /api/session/{id}/processes`.

### 2.2 Agenten und Konfiguration

Agenten sind benannte Profile. Quellen werden nach Name zusammengeführt:
globale und Projekt-`settings.json`, globale und Projekt-Markdown-Agenten,
Baseline `build`/`plan`; der persistente Agent-Store wird ergänzend gemerged
(Engine-/Markdown-Quellen haben Vorrang).

| Feld | Wirkung |
|---|---|
| `system` | ersetzt den Basis-System-Prompt des Agenten |
| `model` | Modell-Override pro Agent |
| `steps` / `maxSteps` | maximale Modellrunden; `steps` gewinnt |
| `tools.allow` / `tools.deny` | Tool-Sichtbarkeit; `deny` gewinnt |
| `permissions` | agent-spezifische Regeln, vor Session-Regeln und gespeicherten Freigaben |
| `mcpServers` | MCP-Namespace-Allowlist |
| `skills` | `none`, `fixed`, `top-k`, `all`; `allow`, `deny`, `max`, `core`, `filter` |
| `hidden` | Agent im UI-Selektor ausblenden |
| `mode` | `all`, `primary`, `subagent` |
| Rollen | `rolesAllowed`/Rollen für Zugriff und Workflow-Ausführung |
| JSON-Output | `jsonOutput` plus `responseSchema`; synthetisches `submit_result`-Tool |
| Guardrails | Input-/Output-Regeln, Webhook, eingebaute Prüfungen (partial) |
| Hooks | zusätzliche Tool-/Guardrail-Hooks |
| Data Policy | Regeldatei pro Agent |
| Max Turns / Max Cost | Laufzeitbudget pro Agent |
| Verify-on-Stop | deklarative Prüfung vor Turn-Ende (partial: ein Loop-Punkt verdrahtet) |

Die UI bietet eine Agent-Config-Maske mit Permission-Presets, Tool-Auswahl
(Suche, Namespaces, Drag-and-Drop), Rollen, Guardrails, Hooks, Data Policy,
System-Prompt, Response-Schema, JSON-Output, Max Turns und Max Cost.
`GET /api/agent`, `GET/POST/PUT/DELETE /api/agent/{name}` liefern bzw. ändern
die Markdown-Projektion; Authoring ist standardmäßig admin-geschützt.

**Wichtig:** Workflow-Agenten erscheinen im Chat mit dem Präfix `wf:`.
Gleichnamige Engine-Agenten haben Vorrang.

### 2.3 Tools

Tool-Familien im Chat (je nach Build-Profil, Add-on-Gate und Agent-Filter):

| Familie | Tools / Funktion |
|---|---|
| Dateisystem | `read`, `write`, `edit`, `patch`, `delete`, `glob`, `grep` |
| Shell/Prozesse | `shell` (PTY, Hintergrund, Timeout), `process`; Prozessliste und Kill |
| Todo | `todowrite` |
| Skills | `skill`, `skill_list` |
| Web | `webfetch`, `websearch`, optional Firecrawl |
| Secure REST | `securerest` (nur bei aktiviertem Add-on) |
| Git-Worktrees | `git_worktree_create`, `git_worktree_list`, `git_worktree_remove` |
| Subagenten | `subagent`, `task`; sequenziell oder paralleler Batch |
| Fragen | `question` (Build-Gate, siehe 2.5) |
| Memory | `memory_write`, `memory_query` |
| E-Mail | `email_send`, `email_read`, `email_fetch`, `email_move` |
| Agent-Authoring | `agent_create`, `agent_list` |
| Sessions | `session_move`, `session_rename` |
| Modelle | `models` |
| MCP | dynamische MCP-Tools, `list_mcp_resources`, `read_mcp_resource` |
| A2A | dynamische A2A-Agenten als Tools |
| Struktur | `submit_result` für Schema-Agenten |
| Undo | generierte `undo_<tool>`-Tools für deklarierte Kompensationen |

**Saga/Undo:** Tools können eine Kompensation deklarieren. Referenzpaare sind
`write → delete` (nur neu erstellte Dateien) und
`git_worktree_create → git_worktree_remove`. Das Undo wird über den
Conversation-Read-Side rekonstruiert und ist berechtigungsgeprüft.

**Subagenten:** `parallel=false` ist sequenziell und fail-fast; `parallel=true`
startet einen Batch mit lokalem Cap (Default 4) und liefert Teilergebnisse in
Deklarationsreihenfolge. Die globale Obergrenze steuert
`engine.subagent.max-concurrent` (Default 4). Die Tiefe ist auf 2 begrenzt.

### 2.4 Kontext, Skills, Memory und Kompaktion

| Bereich | Funktion |
|---|---|
| Instruktionen | `AGENTS.md`/`CLAUDE.md` aus globalen und Projekt-Pfaden; `SYSTEM.md` ersetzt den Basis-Prompt, `APPEND_SYSTEM.md` ergänzt; maximal 32 KiB pro Datei |
| Skill-Discovery | Workspace `skill/`, `skills/`, `.opencode/skills`; optional global, `qoc-config` und zusätzliche Roots |
| Skill-Anzeige | nur ID, Name und Beschreibung im Prompt; Body wird per `skill`-Tool geladen; Limits 2.000 Zeichen Description, 50.000 Zeichen Body |
| Skill-Auswahl | global und pro Agent: `none`, `fixed`, `top-k`, `all`; BM25-basierte Auswahl |
| Memory | semantische Fakten mit Provenance, Konflikten, Retirement, Import/Export und optionaler Konsolidierung |
| Memory-Injektion | Top-k und Token-Budget pro Prompt; `relevant` als Default |
| Kompaktion | proaktiv bei gemessenen Input-Tokens oberhalb `engine.compaction.threshold × context-limit`; reaktiv bei `CONTEXT_OVERFLOW` |
| Kompaktierungs-Semantik | View wird beschnitten, Journal bleibt append-only, `instruction_state.epoch` markiert die Grenze |
| Workflow-Ausnahme | im Workflow-Modus keine automatische Kompaktion; ein `compact`-Node muss explizit im Graphen stehen |
| Projektion | atomare Assistant-/User-/Synthetic-Projektion im JDBC-Pfad; Startup-Check und optionaler Drift-Monitor |

### 2.5 Freigaben, HITL und Fragen

- **Regeln:** `(action, resource, effect)`; die letzte passende Regel gewinnt.
- **Kein Match:** `ask`, nicht `allow`.
- **Reihenfolge:** `deny` vor gespeicherten Freigaben, `ask` vor `allow`.
- **Antworten:** `ONCE`, `ALWAYS`, `REJECT`.
- **Modi:** `engine.permission.default=least-privilege|allow-all`;
  `engine.permission.ask-mode=allow|deny|interactive`.
- **Dauerhafte Freigaben:** `saved_approval`; asynchrone Approvals mit Token,
  Deadline und Status.
- **MCP/HTTP:** `engine.approval.async-enabled` (Default `false`),
  Timeout 72 h; Basis-URL und optionaler SMTP-Versand.
- **Question-Tool:** pausiert den Turn, liefert Optionen/Mehrfachauswahl;
  Antwort über UI oder E-Mail-Token; Timeout Default 3 Tage.
- **Frage-Tool-Gate:** `engine.addon.question.enabled` ist im Full-Build
  standardmäßig `false`; das `engine-only`-Profil setzt es auf `true`.
  Der Frage-Endpunkt und die HITL-Aggregation sind auch ohne Tool vorhanden.
- **HITL-Übersicht:** `/api/hitl/summary` zählt Fragen und offene
  Tool-Freigaben; `/api/hitl/permissions` listet sie; die Navigation zeigt
  einen globalen HITL-Badge.
- **Sicherheitsgrenze:** Permissions sind eine Usability-/Unfallgrenze, keine
  Sandbox. Shell-Sandbox (`bwrap`) und Egress-Policy sind separate Schichten.

### 2.6 Integrationen und Betrieb im Chat

| Integration | Funktion |
|---|---|
| Provider | OpenAI-kompatibler HTTP/SSE-Adapter, LangChain4j-Adapter, Scripted-Provider für Tests |
| Retry | klassifizierte Fehler, Retry/Backoff, `retryAfter` bei Rate-Limit |
| Resilience | Loop-Erkennung, optionale LLM-Triage, Preflight-Checks, Step-Timeout, Turn-Budgets, Webhook |
| MCP-Client | lokale (stdio) und Remote-Server, Tool-Discovery, Resources, OAuth, UI-registrierte Server |
| MCP-Server | opt-in `/mcp` mit `qoc_run_agent` und `qoc_run_agent_with_config` |
| A2A-Client | externe Agenten als Tools, Agent-Card-Cache, Discovery |
| A2A-Server | opt-in JSON-RPC-Server mit fixem Agenten |
| E-Mail | SMTP/IMAP, Allowlist, Empfänger-/Attach-/Stundenlimits |
| Agent-Authoring | Markdown-Agenten anlegen/ändern/löschen, Katalog-Reload |
| Workspace | Dateien lesen/schreiben/hochladen/herunterladen, Verzeichnis-Download, Workspace wechseln |
| Observability | SSE, LLM-Trace, JSON-Logs, Token/Kosten, optional OpenTelemetry |
| Sicherheit | HMAC-Tool-Tokens, Basic/OIDC/Proxy/MCP-OAuth, Trusted-Proxy-Prüfung, Security-Header |
| Persistenz | Memory, Datei, SQLite, PostgreSQL; Recovery nur bei SQL-Backends |

LangChain4j-Addon (`engine-addons/langchain4j`, alles opt-in):

- Provider-Adapter mit typisiertem Fehler-Mapping, begrenztem
  Tool-Call-ID-Mapping und queue-basiertem Streaming.
- Tool-Search (`engine.tool.search`), Guardrail-Brücke für
  Model-Call-Hooks (`engine.guardrails.provider`), RAG mit
  `knowledge_search` (`engine.rag.enabled`), MCP-Backend
  (`engine.mcp.client`), Decision über `ChatModel`
  (`engine.decision.provider`).
- Observability-Listener auf `MetricsPort`, Skill-Source und Tool-Scoping,
  Voting-Pattern, declarative Agent-Definitionen und Supervisor-Port.
- Ohne Konfiguration verhält sich QOC unverändert; Details in
  `guides/13-provider-langchain4j.md`.

### 2.7 Chat-UI

- Sessions oben auswählen, anlegen, löschen; Teams als eigener Eintrag.
- Agent-Dropdown nach Kategorie gruppiert; `wf:`-Agenten markiert.
- Team-Session: Team-Badge statt Agent-Dropdown; Lead wird intern adressiert.
- Slash-Befehle: `/new`, `/interrupt`, `/title`, `/compact`, `/revert`, `/fork`.
- Detail-Toggle für Tool-Cards; LLM-Toggle für Request-/Response-Spuren.
- Panels: Dateien, Datei-Viewer, Tasks, Fragen, Events, LLM-Trace; resizable,
  collapsible, mobil als Drawer.
- Permission-Modal mit `Einmal`, `Immer`, `Ablehnen`.
- Fragen-Panel mit Optionen, Mehrfachauswahl und Freitext; Polling alle 5 s.
- „Ältere Nachrichten laden“ in 100er-Schritten.
- Mobile-Unterstützung inkl. Edge-Swipe für die Seitenleiste.
- Default-Agent aus `/config.js` (`engine.default-agent`) wird vorgewählt.

### 2.8 Wichtige Chat-Optionen

| Property | Default | Bedeutung |
|---|---|---|
| `engine.storage` | `postgres` | `memory`, `file`, `sqlite`, `postgres` |
| `engine.provider.type` | `http` | `http`, `langchain4j`; `scripted` separat |
| `engine.provider.scripted` | `false` | Scripted-Provider für Demos/Tests |
| `engine.tool.search` | `none` | `none`, `simple`, `vector` (LC-Tool-Search) |
| `engine.guardrails.provider` | `internal` | `internal`, `langchain4j` (Model-Call-Hooks) |
| `engine.rag.enabled` | `false` | RAG-Addon + `knowledge_search` |
| `engine.mcp.client` | `internal` | `internal`, `langchain4j` |
| `engine.decision.provider` | `auto` | `auto`, `noop`, `typesafe`, `langchain4j` |
| `engine.provider.url` / `engine.provider.api-key` | OpenAI / `demo-key` | Provider-Endpunkt und Schlüssel |
| `engine.model.id` | `gpt-4o-mini` | Standardmodell |
| `engine.model.context-limit` | `512000` | Kontextfenster für Kompaktierung |
| `engine.model.output-limit` | `128000` | Output-Obergrenze |
| `engine.compaction.threshold` | `0.7` | proaktive Kompaktierung |
| `engine.turn.max.tokens` | `0` | Turn-Budget; `0` = kein zusätzliches Limit |
| `engine.permission.default` | `least-privilege` | sichere Default-Regeln |
| `engine.permission.ask-mode` | `deny` | headless: `allow`, `deny`, `interactive` |
| `engine.shell.sandbox.enabled` | `true` | `bwrap`-Sandbox für Shell |
| `engine.instructions.enabled` | `true` | `AGENTS.md` laden |
| `engine.instructions.load-global` | `false` | globale Instruktionen nur opt-in |
| `engine.instructions.load-ancestors` | `true` | Projekt-Instruktionen aus Vorfahren |
| `engine.instructions.max-bytes` | `32768` | Limit pro Instruktionsdatei |
| `engine.skills.enabled` | `false` | Runtime-Skill-Discovery |
| `engine.skills.load-workspace` | `true` | Workspace-Skills scannen |
| `engine.skills.load-global` | `false` | globale Skills scannen |
| `engine.skills.load-qoc-config` | `false` | `qoc-config/skills` scannen |
| `engine.memory.enabled` | `false` | semantisches Memory |
| `engine.memory.backend` | `auto` | Memory-Backend |
| `engine.memory.inject-top-k` | `5` | Memory-Fakten pro Prompt |
| `engine.memory.inject-token-budget` | `400` | Token-Budget für Memory |
| `engine.revert.snapshot.enabled` | `false` | Datei-Snapshots/Revert |
| `engine.session.retention-days` | `7` | Session-Aufbewahrung |
| `engine.audit.retention-days` | `2` | Audit-/Tool-Output-Aufbewahrung |
| `engine.sse.replay-limit` | `2000` | Replay-Seite |
| `engine.sse.live-buffer` | `256` | Live-Puffer |
| `engine.approval.async-enabled` | `false` | asynchrone Freigaben |
| `engine.default-agent` | `build` | Default für neue Sessions |
| `engine.addon.web.enabled` | `true` | Web-Tools |
| `engine.addon.question.enabled` | `false` | Question-Tool (Build-Gate) |
| `engine.addon.sessions.enabled` | `false` | Session-Tools |
| `engine.addon.mcp.enabled` | `false` | MCP-Tools |
| `engine.addon.web.securerest.enabled` | `false` | `securerest`-Tool |
| `engine.worktree.enabled` | `false` | Git-Worktree-Tools |
| `engine.mcp.client.enabled` | `false` | MCP-Client |
| `engine.a2a.server.enabled` | `false` | A2A-Server |
| `engine.email.enabled` | `true` | E-Mail-Add-on (Build-Gate) |

---

## 3. Workflow

**Status:** implementiert. Workflow-Läufe sind normale Sessions mit dem Titel
`workflow:<workflowId>`; der Graph ist die Schrittquelle derselben Engine.

### 3.1 Authoring und Verwaltung

| Funktion | Verhalten |
|---|---|
| Workflow-Liste | `GET /api/workflows`; sichtbar nach Ownership |
| Anlegen/Speichern | `POST /api/workflows`, `PUT /api/workflows/{id}`; Admin-Gate standardmäßig aktiv |
| Dokument-Import/-Export | native Workflow-JSON-Dokumente, `POST /api/workflows/import-document` |
| Löschen | `DELETE /api/workflows/{id}` mit Owner-Prüfung |
| Validierung | `POST /api/workflows/validate`; Struktur, Node-Typen, Agent-Refs, Templates, Semantik L1–L7 |
| Versionen | unveränderliche Versionen und Content-Hash; `GET /api/workflows/{id}/versions` |
| Owner | `owner_id` am Workflow; nur Admins dürfen den Owner wechseln |
| Editor | React Flow mit Save, Save to file, Undo/Redo, Validate, Reload Node Types, Auto-Layout (ELK), Run |
| Palette | Katalog aus `/api/node-types`, gruppiert nach `ui.category`; generische Renderer für unbekannte Typen |
| Node-Konfiguration | `ui.fields` zuerst, dann bekannte Felder, dann JSON-Args-Editor |
| Spezialeditoren | Agent-Config-Overlay, Decision-Branches, Schema-Source (Java/OpenAPI/YAML) |
| Import/Export | Datei-Import und Export aus dem Editor |
| Workflow-Generator | `POST /api/workflows/generate` erzeugt aus einem Prompt einen Graphen; optional über `sub_workflow_authoring` |
| Testbench | Workflow mit Eingabe ausführen und Ergebnis prüfen |
| Mobile | responsive Editor-/Run-Ansichten |

**Wichtig:** Workflow-Authoring und die Run-Endpunkte sind standardmäßig
admin-only (`engine.workflow.authoring.admin-only=true`). Nicht-Admins können
je nach Guards lesen, aber keine Workflows anlegen/ändern/starten.

### 3.2 Node-Katalog

**Kern-Nodes**

| Typ | Zweck |
|---|---|
| `start`, `end` | Einstieg und terminierender Abschluss |
| `agent` | Kind-Session mit Agent, Prompt, Tools und optionalem Schema |
| `agent_followup` | Folge-Turn auf einer bestehenden Agent-Session |
| `context_agent_executor` | Kontextmodus `FULL`, `ARTIFACTS`, `CUSTOM` mit Budget-Gate |
| `decision` | benannte Branches und Bedingungen |
| `loop` | Iterationen, Abbruchbedingung, `nextNode` |
| `hitl` | durable Pause mit Entscheidung und Feedback |
| `subworkflow` | verschachtelter Lauf, Tiefenlimit 3 |
| `fork`, `join` | strukturelle Verzweigung; Ausführung sequenziell und deterministisch |
| `compact` | Kontextkompaktierung als expliziter Graph-Schritt |
| `guard`, `inject` | Korrekturrunden und Kontext-Injektion |
| `classify` | typisierte Klassifikation über Decision-Model |
| `mcp_call`, `rest_call` | MCP-Tool bzw. HTTP-Endpunkt |

**Integration und Utility**

| Typ | Zweck |
|---|---|
| `node_http_request` | HTTP mit Timeout/Retry |
| `node_json_validator` | JSON gegen JSON-Schema prüfen |
| `node_json_extract` | JSON-Pfad aus Datei oder Inline-Daten lesen |
| `node_file_reader`, `node_file_writer` | Dateien lesen/schreiben |
| `node_file_json` | JSON-Datei lesen |
| `node_database_query` | SQL-Abfrage |
| `node_email_sender` | E-Mail senden |
| `node_scheduled_trigger` | Zeit-/Intervall-/Cron-Gate |
| `node_human_gate_reader` | `human-gate.json` lesen |
| `node_docs_lookup` | Dokumentations-Lookup |
| REST-/MCP-Presets | konfigurierbare Handler-Presets |

**Factory- und Gate-Nodes**

| Gruppe | Nodes |
|---|---|
| Intake | `policy_intake_validator`, `spec_completeness_and_slicer`, `shared_asset_discovery`, `lst_and_dependency_analyzer` |
| Kontext/Planung | `project_context_writer`, `plan_validator`, `node_workflow_plan_build`, `node_workflow_persist` |
| Scaffolding/Patch | `deterministic_scaffolder`, `openrewrite_executor`, `patch_applier`, `change_surface_validator` |
| Testintegrität | `test_integrity_snapshot` |
| Verträge | `contract_validator` |
| Inkremente | `increment_dispatcher` |
| Gates | `gate_test_integrity`, `gate_compile_and_unit`, `gate_persistence_and_integration`, `gate_contract_compatibility`, `gate_architecture_and_quality`, `gate_security_supply_chain` |
| Recovery | `recovery_applier`, `gate_triage` |
| Governance | `policy_risk_classifier`, `audit_logger_and_pr_creator`, `telemetry_collector` |

**Team-Nodes** (nur mit Team-Profil und aktivem Flag):
`team_apply`, `team_discuss`, `team_delegate`, `team_hire`.

### 3.3 Ausführung und Datenfluss

- Ein Lauf startet am `start`-Node und folgt Kanten; genau ein Start-Node ist
  Pflicht.
- Bei mehreren ausgehenden Kanten gewinnt die erste passende Bedingung; eine
  unbedingte Default-Kante ist der Fallback. Eine einzelne Bedingung an einer
  einzigen Kante ist wirkungslos und wird von der Semantikprüfung erkannt.
- Bedingungen kennen `status`, `outcome`, `state.*`, `lastResult`,
  `<node>.output.*` und bare Identifier.
- Node-Ausgaben, `ctx.state`, `lastResult`, `lastStatus` und der strukturierte
  Input (`_initialInput`) fließen in Templates (`${...}`) und Folge-Nodes.
- `inputSchema` validiert den Lauf-Input; `outputContract`/`responseSchema`
  validieren Agenten-Ausgaben.
- `strict`-Modus erzwingt strukturierte Outputs; partielle Ergebnisse bleiben
  zulässig, wenn kein Envelope-Diskriminator gesetzt ist.
- Template-Auflösung ist strikt: unbekannte Referenzen sind Fehler.
- Node-Fehler sind typisiert; Policy-/Infrastrukturfehler werden nicht als
  `COMPLETED` gewertet.
- Subworkflows erben Input und Parent-Links; die Tiefe ist auf 3 begrenzt.
- `fork`/`join` führen Zweige sequenziell in deterministischer Reihenfolge aus;
  der Join schiebt die Branch-Queue weiter.
- Agent-Nodes laufen in Kind-Sessions und nutzen den Run-Workspace sowie den
  Kontext-Builder des Laufs.
- `context_agent_executor` baut Kontext nach `FULL`, `ARTIFACTS` oder `CUSTOM`
  und prüft das Kontextbudget.
- Im Workflow-Modus werden Preflight, TurnPolicy, Verify-on-Stop und
  automatische Kompaktion übersprungen; der Graph muss `compact` explizit
  enthalten.

### 3.4 Ausdauer, Recovery und Kontrolle

| Funktion | Verhalten |
|---|---|
| Run = Session | Run-ID ist Session-ID; kein separater `workflow_run`-Table |
| Journal | `WorkflowRunStarted`, `WorkflowNodeStarted`, `WorkflowNodeCompleted`, `WorkflowNodeFailed`, `WorkflowRunResumed`, `WorkflowRunFinished`, `WorkflowRunFailed` |
| Pause | HITL-Pause ist ein eigener Zustand; `pausedNodeId` bleibt getrennt vom `currentNodeId` |
| Resume | lädt Definition/Version, prüft Claim, setzt am letzten erfolgreichen Node fort |
| Recovery | `WorkflowRecovery` resümiert unterbrochene `RUNNING`-Runs, keine pausierten HITL-Gates |
| Claim-Lease | gemeinsame Lease für Engine- und Resume-Claims; Renewal alle 5 Minuten, Verlust unterbricht den Owner |
| Concurrency | pro Run ein atomarer Ausführungs-Slot; parallele Resumes werden abgewiesen |
| Terminate | beendet Run und Nachfahren, setzt `TERMINATED`, best-effort Interrupt und Frage-/Approval-Cancel |
| Max Steps | `engine.workflow.max-steps` (Default 100) |
| Circuit Breaker | `engine.workflow.node-max-repetitions` (Default 14) pro Node |
| Resume-Versuche | `engine.workflow.max-resume-attempts` (Default 10) |
| Run-Liste | `GET /api/workflows/runs`; Owner-Filter, Live-Stream, `resumable`/`active` |
| Abbruch | `POST /api/workflows/runs/{runId}/terminate` |
| Wiederaufnahme | `POST /api/workflows/runs/{runId}/resume` bzw. HITL-Decision |

### 3.5 HITL und Runs in der UI

- **HITL-Seite:** Workflow-Tasks, Tool-Freigaben, Fragen, Assignee-Filter,
  Feedback, Entscheidungen `approve`, `continue`, `rework`, `rejected`.
- **Runs-Seite:** Workflow-, Agent- und Subworkflow-Läufe; Auto-Refresh,
  Live-Events, Node-Outputs, Kind-Sessions, Resume/Terminate, pending Questions.
- **Testbench:** Workflow mit Eingabe starten und Ergebnis prüfen.
- **Generate:** Prompt-basierte Workflow-Erzeugung aus der UI.
- **Globaler Badge:** HITL-Zähler in der Navigation, Polling nur bei sichtbarem
  Tab, sofortiger Refresh nach Entscheidungen.
- **Run-Detail:** Status, aktueller Node, Fehler, Node-Sessions, Outputs,
  Timeline; Start des synchronen Runs aus dem Editor, Beobachtung auf `/runs`.

### 3.6 Gates und deterministische Fabrik

Die sechs Verification-Gates sind deterministische Nodes mit strukturiertem
Report (`gate_status`, `failed_stage`, `diagnostics`, Metriken) und typisiertem
`NodeResult`:

1. **Test Integrity** – Hash-Baseline, deaktivierte/entfernte Tests, Coverage.
2. **Compile & Unit** – Kompilierung und isolierte Tests.
3. **Persistence & Integration** – Migrationen, Transaktionsgrenzen, N+1.
4. **Contract Compatibility** – OpenAPI/gRPC/Event-Breaking-Changes.
5. **Architecture & Quality** – ArchUnit, Klone, Smell-Delta.
6. **Security & Supply Chain** – SAST, SCA/CVE, Secrets, Lizenzen.

Gate 1 und 6 sind harte Fehler; Gates 2–5 sind wiederholbar. Externe Prüfer
(`mvn`, `openapi-diff`, `buf`, `dependency-check`, `semgrep`) sind optional: ein
fehlendes Werkzeug wird als „skipped“ gemeldet, nicht als Fehler. Der
Scaffolder, Patch-Applier, Change-Surface-Validator, Contract-Validator und
Increment-Dispatcher sind ebenfalls deterministisch.

### 3.7 Konfigurierbare Nodes

- Node-Typen können als YAML-Deskriptoren unter
  `qoc-config/registries/node_types/*.yaml` angelegt werden.
- Ein Deskriptor referenziert einen **vorhandenen** Handler; es werden keine
  externen Node-JARs geladen.
- `defaults` werden tief mit den Instanz-Args gemerged; Instanz gewinnt.
- `ui.fields`, `ui.category`, `ui.icon` und `ui.ports` steuern die Palette und
  den generischen Renderer.
- `POST /api/node-types/reload` lädt neu; `strict` (Default) blockiert bei
  Konflikten mit gespeicherten Workflows, `?mode=warn` tauscht trotzdem.
- Laufende Workflows behalten ihren Katalog-Snapshot.
- Statische Args werden gegen `inputSchema` geprüft; Template-Platzhalter
  überspringen die Prüfung.

### 3.8 Mitgelieferte Workflows

| Datei | Zweck |
|---|---|
| `wf_greenfield.json` | Greenfield-Basis: Intake, Slicer, Scaffold, Kontrakte, Build-Loop, Gates, PR |
| `wf_greenfield_v2.json` | agentische Zerlegung, Assets und Qualitäts-Schleifen |
| `wf_brownfield_extension_v2.json` | kontrollierte Erweiterung eines bestehenden Moduls |
| `wf_idea_loop.json` | Research → Validate → Critique → Human Gate |
| `wf_email_organizer.json` | E-Mail lesen und kategorisieren |
| `wf_skill_loading_proof.json` | autonome Skill-Auswahl und Nachweis |
| `wf_all_tools.json` | Werkzeug-/Node-Referenzworkflow |
| `sub_verification_cascade.json` | sechsstufige Verification-Kaskade |
| `sub_workflow_authoring.json` | Workflow-Erzeugung als Workflow |

### 3.9 Scheduled Trigger

`node_scheduled_trigger` (aus `workflow-runner-utils`) ist ein deterministisches
Zeit-Gate. Es ist kein Scheduler-Prozess: `cron`, `interval_seconds` und `at`
liefern `TRIGGERED` oder `WAITING` (`AWAITING_INPUT`) und müssen extern
resümiert werden.

| Option | Default | Wirkung |
|---|---|---|
| `cron` / `schedule` | leer | `minute hour [day month weekday]`; `*`, `*/n`, Zahlen, Ranges, Listen; keine Namen, `L`, `#` |
| `interval_seconds` / `interval` | `0` | Intervall seit dem letzten Trigger |
| `at` / `datetime` / `trigger_at` | leer | einmaliger ISO-Zeitpunkt |
| `delay_seconds` / `delay` | `0` | blockiert den Node bis zum Ablauf |
| `recurring` | `false` | nur für `delay_seconds`; startet den nächsten Delay |
| `input_path` | leer | Schedule-JSON aus Datei lesen |
| `timezone` | Systemzone | IANA-Zone, z. B. `Europe/Berlin` |

Ohne Schedule triggert der Node sofort. `at`/`interval_seconds`/`cron` schlafen
nicht; `delay_seconds` blockiert einen Worker-Thread. Bekannte Grenzen: kein
`max_runs`/Enddatum, keine Sekundenauflösung, keine Cron-Namen.

### 3.10 Wichtige Workflow-Optionen

| Property | Default | Bedeutung |
|---|---|---|
| `engine.workflow.storage` | `auto` | `auto`, `file`, `memory`, `sqlite`, `postgres` |
| `engine.workflow.max-steps` | `100` | Obergrenze pro Lauf |
| `engine.workflow.node-max-repetitions` | `14` | Circuit Breaker pro Node |
| `engine.workflow.recovery.enabled` | `true` | Startup-Recovery |
| `engine.workflow.max-resume-attempts` | `10` | maximale Resume-Versuche |
| `engine.workflow.authoring.admin-only` | `true` | Authoring und Run admin-only |
| `engine.workflow.command-policy.enabled` | `true` | Kommandopfad-Policy |
| `engine.workflow.command-allowlist` | leer | erlaubte Kommandos |
| `engine.factory.enabled` | `true` | Factory-Nodes registrieren |
| `engine.factory.data-dir` | `./qoc-config` | externe Fabrikdaten |
| `engine.scaffold.templates-dir` | leer | externe Scaffolder-Templates |
| `engine.context.assembly.path` | leer | Context-Assembly-Datei |
| `qoc.workflows.enabled` | `true` | Workflow-UI/API |
| `qoc.workflow.generate.enabled` | `true` | KI-Workflow-Generator |
| `engine.http.egress.enabled` | `true` | SSRF-Schutz für HTTP-Nodes |
| `engine.http.egress.allow-private` | `false` | private Ziele nur opt-in |
| `engine.http.egress.allowed-hosts` | leer | Hosts/CIDRs allowlisten |
| `engine.http.egress.require-tls` | `false` | TLS erzwingen |

---

## 4. Team

**Status:** Backend, API, Chat-Bindung und Workflow-Nodes implementiert. Das
Team-Modul ist optional: `qoc-team-api` liegt immer im Build, `qoc-team` und
`qoc-team-quarkus` kommen nur über das Maven-Profil `team` (bzw.
`native-team`). Ohne Implementierung antworten Team-Routen mit `404`; mit
Implementierung und `qoc.team.enabled=false` mit `409 team_disabled`.

### 4.1 Betriebsmodi

| Modus | API | Impl | Flag | Verhalten |
|---|---|---|---|---|
| A | ja | nein | – | Chat/Workflow wie ohne Team; Team-Routen 404; keine Team-Nodes/-Tools |
| B | ja | ja | `false` | Team-Routen 409; Chat/Workflow unverändert; Team-Sessions bleiben sichtbar, Prompt liefert 409 |
| C | ja | ja | `true` | Team-Fassade vorhanden, aber kein Team-Kontext |
| D | ja | ja | `true` | Routing, Diskussion, Delegation, Hiring aktiv |

### 4.2 Provisioning-Lebenszyklus

| Schritt | Funktion |
|---|---|
| `preview` | Trockenlauf mit geplanten Agenten, Skills, Routinen, Warnungen, Fehlern, Approval-Bedarf und kanonischem SHA-256 |
| `apply` | serverseitiges Neu-Planen und Anlegen; Client sendet nur eine `TeamSpec`, keinen Ausführungsplan |
| Idempotenz | `Idempotency-Key`-Header; gleicher Key + gleicher Body liefert die bestehende Creation, gleicher Key + anderer Body ist ein Konflikt |
| Undo | innerhalb von 24 Stunden; entfernt nur Agenten ohne neue Arbeit, archiviert Team und Sessions, markiert Creation `undone` |
| Delete | `DELETE /api/teams/{id}?agents=true|false`; löscht Team und team-scoped Zeilen (Mitglieder, Session-Bindungen, Delegationen, Hires, Denials); mit `agents=true` zusätzlich die Mitglieds-Agenten, nicht entfernbare bleiben und werden in der Antwort gemeldet |
| Persistenz | Team-Agenten werden immer im Agent-Store persistiert; Tools werden auf den Aufrufer begrenzt |
| Events | `team.applied`, `team.undone`, `team.deleted`, `team.delegated`, `team.hire.proposed`, `team.hire.decided`, `team.session.opened`; Log + Live-Feed |
| Reconciler | schließt das Crash-Fenster zwischen Agent-Erstellung und Journal; `pending` wird `applied` oder `failed` |
| Rollen | Team-Erstellung/Undo/Hire-Entscheidung nur für Admin, `qoc-admin`, `owner`, `team-owner` oder Claim `team_owner` |

### 4.3 Team-Packs

Mitgeliefert: `team-packs/coding-team.json` (TechLead, Builder, Reviewer; ein
Ask; Workspace-Hinweis; First Prompt).

| Regel | Wert |
|---|---|
| Manifest | `schema_version`, `id`, `version`, `label`, `description`, `instructions`, `agents`, `skills`, `routines`, `asks`, `workspace_hint`, `first_prompts` |
| Agenten pro Pack | 1–6, genau ein Lead |
| Routinen | max. 10, immer deaktiviert angelegt |
| Asks | max. 10 |
| Slots/Names | eindeutig; Skill-/Routine-Owner muss ein Slot sein |
| Modell | `auto` oder ein Host-erlaubtes Modell (`qoc.team.allowed-models`) |
| Verbotene Keys | u. a. `tools`, `permissions`, `mcpServers`, `provider`, `approvals`, `policy`, `routing`, `roles`, `env`, `apiKey` |
| Secret-Scan | Private Keys, API-Keys, Tokens, Passwörter |
| Quelle | Classpath `team-packs/<id>.json` oder `file:`-Verzeichnis (`qoc.team.packs.location`) |
| Workspace | `workspace_hint` ist nur Anzeige; der echte Workspace kommt von der Person |

Packs mit Skills oder Routinen benötigen optionale Host-Ports
(`SkillDirectory`, `RoutineDirectory`). Im aktuellen Quarkus-Wiring sind diese
Ports nicht gesetzt; solche Packs werden deshalb explizit abgelehnt, nicht
still verkürzt.

### 4.4 Mitglieder, Policy und Routing

`TeamSpec` enthält Projekt, Name, Beschreibung, optional Pack oder explizite
Mitglieder, Namen/Ask-Antworten, Policy, Workspace-Hinweis und
Slot-Overrides (Prompt/Tools). `TeamPolicy`:

| Feld | Default | Wirkung |
|---|---|---|
| `routingMode` | `auto` | `auto`, `direct`, `discuss`, `delegate` |
| `hiringMode` | `ask` | `ask`, `auto` |
| `autoHireCapPerDay` | `3` | Auto-Hires pro Tag |
| `maxDiscussionTurns` | `5` | harte Obergrenze 5 |
| `maxTurnsPerAgent` | `2` | harte Obergrenze 2 |
| `maxDelegationsPerRequest` | `64` | harte Obergrenze 64 |

**Routing:** `auto` nutzt ein Decision-Model, wenn eines verfügbar ist, sonst
eine Heuristik (Komplexitätswörter, Rollen-/Namensscore, maximal drei
Sprecher). Ein Hinweis ist nur beratend; die Fassade prüft Sprecher und Limits
beim Ausführen erneut.

### 4.5 Kollaboration

| Modus | Verhalten |
|---|---|
| **Direct** | ein Sprecher (Lead oder bester Spezialist) antwortet in einer eigenen Session |
| **Discuss** | begrenzte Diskussion mit `[PASS]` und `[ASK_USER]`; nach mindestens zwei Beitragenden fasst der Lead zusammen; `meta.turns` und `waitingForUser` |
| **Delegate** | Lead verteilt Aufgaben an Spezialisten, sammelt Ergebnisse und antwortet einmal; `@name: task`-Zeilen oder Fallback auf besten Spezialisten |
| **Answer** | führt einen vorhandenen Hinweis aus, prüft die Sprecherliste erneut |
| **AnswerDirect** | erzwingt den Direct-Modus |

Delegations-Guards: maximal 4 Handoffs pro Nachricht, exakte Task-Deduplizierung,
drei Fehlschläge in Folge, Relay-Ketten, „still working“-Schutz und
Dependency-Zyklusprüfung. Ergebnisse werden als `team_delegation` persistiert.

### 4.6 Hiring

- Vorschlag über `team_propose_hire` (Tool) oder `POST /api/teams/{id}/hires`.
- Evidenz: `specialist` mit konkretem Gap und Bedarf (`instructions`, `tools`,
  `schedule`, `model`) oder `repeated` mit mindestens drei echten
  Personen-Nachrichten.
- `ask` wartet auf eine Person; `auto` akzeptiert bis zum Tages-Cap.
- Grenzen: max. 6 Teammitglieder, 30 Tage Denial-Memory, Cap pro Tag.
- Neue Agenten werden über `AgentDirectory` angelegt; Tools, Permissions und
  Rollen werden auf die Fähigkeiten des Aufrufers geschnitten. Ein Agent wird
  nie mächtiger als sein Ersteller (Admin-Ausnahme).

### 4.7 Team-Sessions und Team-Chat

- `POST /api/teams/{id}/sessions` legt eine Team-Session an und bindet sie.
- `POST /api/teams/{id}/sessions/{sessionId}/attach` bindet eine bestehende
  Session, wenn der Aufrufer sie besitzt.
- `GET /api/teams/sessions/{sessionId}` liefert die Bindung; normale Sessions
  liefern `404`.
- Im Chat erscheint eine Team-Session als ein Eintrag mit Team-Badge und
  Teamname; das Agent-Dropdown ist ausgeblendet.
- Ein Prompt auf einer Team-Session läuft über `TeamChatPort` und die
  `TeamFacade`: `route` entscheidet `DIRECT`, `DISCUSS` oder `DELEGATE`.
- Kein stiller Fallback: Ist das Team-Flag aus, antwortet der Prompt mit
  `409 team_disabled`; fehlt die Implementierung, existiert die Bindung nicht.
- `GET /api/teams` ohne Projekt-ID liefert alle sichtbaren Teams für die
  Chat-Auswahl; `GET /api/teams?project=...` filtert nach Projekt.
- `GET /api/teams/agents?project=...` liefert die Katalog-Agenten, die der
  Aufrufer als Mitglieder nutzen darf, inklusive Tools, Prompt und
  Persistenz-Flag; `GET /api/teams/packs/{id}` den Pack-Inhalt (Slots mit
  Persona, Asks, Skills/Routinen – bewusst ohne Tools und Permissions).
- `PUT /api/teams/{id}/members/{agentId}` ändert Prompt und Tool-Wunsch eines
  Mitglieds. Der Host schneidet die Tools auf die Fähigkeiten des Aufrufers;
  Agenten, die der Aufrufer nicht ändern darf, liefern `403`.
- Team-Agenten werden immer im Agent-Store persistiert (kein Approval mehr)
  und überleben einen Neustart; Skills/Routinen aus Packs bleiben host-gebunden.
- Sichtbarkeit: wer den Lead oder mindestens ein Mitglied verwenden darf, darf
  das Team lesen; Zusammenarbeit prüft jeden Sprecher erneut.
- Die React-Seite `/teams` bietet zwei Anlege-Modi: den Pack-Wizard (Pack
  laden, Asks beantworten, pro Slot Prompt und Tools bearbeiten – mit Hinweis,
  dass Berechtigungen aus dem Host kommen, nicht aus dem Pack) und
  „Bestehende Agenten“ (Kandidaten aus `GET /api/teams/agents` mit
  Tool-Chips, `global`/`session-lokal`-Kennzeichnung, Rollenfeld und exklusivem
  Lead). Danach Vorschau, Anlegen, Undo sowie Detailansicht mit Mitgliedern und
  offenen Hire-Vorschlägen. Jedes Mitglied ist über „Prompt & Tools“ inline
  editierbar; persistente Agenten verlinken zusätzlich auf den Agent-Editor
  (`/agents?agent=<name>`). `Chat öffnen` springt in die Team-Session.
- `teamsEnabled` aus `/config.js` blendet Navigation und Route aus, wenn die
  Team-Implementierung fehlt oder `qoc.team.enabled=false` ist.

### 4.8 Team-Workflow-Nodes

| Node | Eingaben (Auszug) | Ergebnis |
|---|---|---|
| `team_apply` | `project_id`, `name`, `pack_id` oder `members`, `policy`, `workspace_hint`, `overrides` | `team_id`, `agent_ids`, `skill_ids`, `routine_ids`, `creation_id` |
| `team_discuss` | `team_id`, `prompt` | `text`, `contributors`, Token, `meta` |
| `team_delegate` | `team_id`, `prompt` | `text`, `contributors`, Token, `meta` |
| `team_hire` | `team_id`, `name`, `role`, `instructions`, `model`, `tools`, `reason`, `evidence` | `hire_id`, `accepted`, `team_id`, `agent_ids`; bei Ask pausiert der Node mit `AWAITING_APPROVAL` |

`team_apply` nutzt `runId:nodeId` als Idempotenz-Key, wenn kein Key im
`NodeCallContext` steht. Policy-Fehler werden `POLICY_REJECTED`, Konflikte
`RETRYABLE_FAILURE`; der Prinzipal kommt aus dem Workflow-Kontext. Die
Hire-Entscheidung läuft über `POST /api/teams/hires/{hireId}/decision`, nicht
über die generischen HITL-Entscheidungswerte.

### 4.9 Team-Tools im Chat

| Tool | Zweck |
|---|---|
| `team_list` | sichtbare Teams eines Projekts lesen |
| `team_get` | Team, Lead, Mitglieder, Policy lesen |
| `team_route` | beratenden Hinweis (`DIRECT`/`DISCUSS`/`DELEGATE`) holen |
| `team_propose_hire` | Neueinstellung vorschlagen; legt nichts selbst an |

`team_create` fehlt bewusst: Team-Erstellung ist eine Personenentscheidung über
HTTP, kein Chat-Tool. Die Tools werden nur bei vorhandener Fassade und
`qoc.team.enabled=true` registriert.

### 4.10 Persistenz, Sicherheit und Grenzen

- Tabellen: `team`, `team_member`, `team_session`, `team_creation`,
  `team_delegation`, `team_hire`, `team_policy_denial` (V100, PostgreSQL und
  SQLite).
- Migration liegt im `qoc-team`-JAR; der Reconciler läuft nach der Migration
  und vor der Workflow-Recovery.
- Undo löscht keine Historie: Team und Sessions werden archiviert; Agenten
  bleiben erhalten, wenn sie bereits neue Arbeit haben.
- Architektur: `engine` und `workflow-runner` bleiben teamfrei; die App nutzt
  nur `qoc-team-api` und generische SPIs; die Extension importiert keine
  App-Klasse.
- Grenzen: Die Teams-Seite deckt beide Anlege-Modi (Pack und bestehende
  Agenten), Detail, Hire-Entscheidungen und das Öffnen einer Team-Session ab.
  Prompt und Tools jedes Mitglieds sind im Detail editierbar
  (`PUT /api/teams/{id}/members/{agentId}`); persistente Agenten verlinken
  zusätzlich auf den Agent-Editor. Packs mit Skills/Routinen brauchen
  Host-Ports; das optionale Decision-Model für Routing ist im
  Quarkus-Wiring nicht gesetzt, daher greift die Heuristik.

### 4.11 Wichtige Team-Optionen

| Property / Schalter | Default | Bedeutung |
|---|---|---|
| `qoc.team.enabled` | `false` | Team-Funktionen scharf schalten |
| `qoc.team.routing.default` | `auto` | `auto`, `direct`, `discuss`, `delegate` |
| `qoc.team.discuss.max-turns` | `5` | Diskussionsrunden (harte Obergrenze 5) |
| `qoc.team.delegation.max-per-request` | `64` | Delegationen pro Request |
| `qoc.team.hiring.mode` | `ask` | `ask` oder `auto` |
| `qoc.team.hiring.auto-cap-per-day` | `3` | Auto-Hires pro Tag |
| `qoc.team.packs.location` | `classpath:` | `file:`-Pfad oder Classpath |
| `qoc.team.allowed-models` | `auto` | erlaubte Modellnamen (CSV) |
| `teamsEnabled` (`/config.js`) | `false` | Team-Navigation und `/teams`-Route |
| Maven-Profil `team` | – | `qoc-team` + `qoc-team-quarkus` in den Build |
| Maven-Profil `native-team` | – | Team im Native-Image |
| `Idempotency-Key` | – | Idempotenz beim `apply` |
| `TeamSpec.overrides` | leer | Prompt/Tools je Pack-Slot; Tools werden geclampt |
| `TeamSpec.policy` | Host-Defaults | per Team überschreibbar |

---

## 5. Querschnitt: gemeinsamer Unterbau

Diese Funktionen gelten für Chat, Workflow und Team gleichermaßen.

### 5.1 Persistenz und Zustand

| Modus | Runtime | Definitionen | Recovery |
|---|---|---|---|
| `memory` | In-Memory | aus `qoc-config` importiert | nein |
| `file` | In-Memory | Dateien unter dem Factory-/Data-Root | nein |
| `sqlite` | SQLite | SQLite | ja |
| `postgres` | PostgreSQL | PostgreSQL | ja |

- `engine.workflow.storage` kann Workflow-/Agent-Stores unabhängig überschreiben.
- Das Journal ist die Wahrheit; Nachrichten, Tool-Cards und Runs sind Projektionen.
- Claims verhindern parallele Ausführung derselben Session; die Lease erneuert
  sich alle 5 Minuten.
- `engine.instance.mode=multi` wird abgelehnt, solange EventBus, HITL-Wakeups
  und Run-Control prozesslokal sind.

### 5.2 Identität, Rollen und Sicherheit

- Auth-Modi: `none`, `basic`, `oidc`, `proxy`, `mcp-oauth`.
- `X-QOC-User` gilt nur im Modus `none`; in authentifizierten Modi ist der
  Principal maßgeblich.
- Rollen: Admin, Owner, Agent-Rollen, `rolesAllowed` an Workflows/Agenten.
- Owner: `owner_id` an Workflow- und Agent-Definitionen; Admin darf transferieren.
- Tool-Tokens: HMAC-signiert, TTL-begrenzt.
- Trusted-Proxy: TCP-Peer-Prüfung; `X-Forwarded-For` wird nicht blind übernommen.
- Shell-Sandbox: `bwrap`, Workspace-Schreibgrenze, UID/GID, Env-Allowlist.
- HTTP-Egress: `rest_call`/`node_http_request` blockieren Loopback,
  Link-Local, Site-Local, ULA und Cloud-Metadata standardmäßig.
- Data Policy und Provenance sind optionale Add-ons.

### 5.3 Deployment und Build-Profile

| Form | Zweck |
|---|---|
| JVM Dev | `mvn -pl quarkus quarkus:dev` / `./start.sh` |
| Host JVM | `./start-host.sh up` mit PostgreSQL und UI |
| Fast-Jar | `java -jar quarkus/target/quarkus-app/quarkus-run.jar` |
| Docker JVM | `./deploy/docker-dev/deploy.sh up` |
| Engine-only | Chat/HITL ohne Workflow-Runner und Workflow-UI |
| Native | `native-core`, `native-standard`, `native-full`, `native-team` |
| Team | `-Pteam` bzw. `-Pteam,addons-full` |
| CLI | Java-Client unter `cli/` (HTTP) |

Konfigurationsprofile unter `run/config/profiles/`: `chat`, `factory`,
`secure`, `inmemory`, `serverless`, `registry`, `ci`.

Betriebsmodi: `server` (implementiert), `registry` (implementiert, keine
Ausführung), `serverless` (partial), `worker` (design). Die Modus-Wahl läuft
über `ENGINE_MODE`/`ENGINE_ROLE`.

### 5.4 Beobachtbarkeit und Betrieb

- SSE-Live-Stream mit Replay und begrenztem Live-Puffer.
- LLM-Log/Trace mit Rotation; Token-, Kosten- und Turn-Accounting.
- Strukturierte JSON-Logs; optional OpenTelemetry.
- Audit-Events, Run-Journal, Tool-Outputs und Snapshots mit Retention.
- Projektions-Monitor und Startup-Repair für Nachrichten.
- HITL-Zähler und Badge; Run-Liste mit Live-Status.
- Backup/Restore-Skripte und Retention für Session/Audit.
- UI-Seiten: Dashboard, Chat, Workflows, Editor, Runs, Agents, Teams (nur bei
  aktiviertem Team-Modul), MCP Servers, Testbench, HITL, Memory, Settings;
  `Generate` nur bei aktivierter Workflow-Generierung, Workflow-Navigation
  entfällt im Engine-only-Build.

### 5.5 Wichtige Plattform-Optionen

| Property | Default | Bedeutung |
|---|---|---|
| `engine.storage` | `postgres` | Storage-Modus |
| `engine.recovery.enabled` | `true` | Crash-Recovery; bei `memory`/`file` muss sie aus sein |
| `engine.instance.mode` | `single` | `multi` wird abgelehnt |
| `engine.security.mode` | `none` | `none`, `basic`, `oidc`, `proxy`, `mcp-oauth` |
| `engine.auth.password` | leer | Basic-Auth |
| `engine.system.token` | `disabled` | Systemuser für Hintergrundjobs |
| `engine.session.retention-days` | `7` | Session-Retention |
| `engine.audit.retention-days` | `2` | Audit-Retention |
| `engine.projection.startup-check.enabled` | `true` | Projektion beim Start prüfen |
| `engine.projection.monitor.enabled` | `false` | Drift-Monitor |
| `engine.helper-llm.max-concurrent` | `2` | Helper-LLM-Pool |
| `engine.helper-llm.timeout-seconds` | `60` | Helper-Timeout |
| `engine.webhook.enabled` | `false` | Guardrail-/Alert-Webhook |
| `engine.datapolicy.enabled` | `false` | Data-Policy-Regeln |
| `engine.provenance.enabled` | `false` | Provenance-Erfassung |

---

## 6. Wie Chat, Workflow und Team zusammenarbeiten

### 6.1 Gemeinsame Objekte

| Objekt | Chat | Workflow | Team |
|---|---|---|---|
| Session | interaktiver Verlauf | Run ist eine Session | Team-Session ist eine Bindung |
| Agent | Auswahl pro Session | Node-Referenz oder inline | Lead/Mitglieder |
| Tool-Snapshot | pro Agent/Session | pro Run/Node | geclippt auf Ersteller |
| Permissions | pro Agent/Session | pro Workflow/Agent | pro Aufrufer |
| HITL | Fragen, Tool-Freigaben | Pausen, Decisions, Feedback | Hire-Pause, Hire-API |
| Journal | Verlauf/Wahrheit | Run-State/Recovery | Bindungen/Delegationen |
| Storage | Sessions/Events | Definitionen/Versionen | Team-Tabellen |

### 6.2 Chat ↔ Workflow

- **Gleiche Engine:** Ein Workflow-Lauf ist eine Session; Agent-Nodes starten
  Kind-Sessions. Chat und Workflow teilen Claim, Journal, SSE und Recovery.
- **Sichtbarkeit:** Workflow-Agenten erscheinen im Chat als `wf:`-Agenten.
  Umgekehrt können Chat-Agenten in Workflow-Nodes referenziert werden.
- **Runs:** Die Runs-Seite zeigt Workflow-, Agent- und Subworkflow-Läufe,
  Live-Events und Node-Outputs; der Chat zeigt seine Session parallel.
- **Fragen:** Workflow-Agenten können Fragen auslösen; sie erscheinen in der
  HITL-/Runs-Oberfläche und werden über die Question-API beantwortet.
- **HITL:** Workflow-Pausen werden als Tasks gelistet; Chat-Freigaben laufen
  über dieselbe HITL-Aggregation.
- **Kontext:** Workflow-Agenten erhalten den Run-Workspace, `AGENTS.md` und
  Skills; Chat-Agenten erhalten den Session-Workspace. Die Kontextquelle ist
  dieselbe Engine, die Auflösung ist pro Lauf/Session getrennt.
- **Grenze:** Automatische Kompaktierung gilt im Chat, nicht im Workflow-Loop;
  dort muss ein `compact`-Node im Graphen stehen.

### 6.3 Chat ↔ Team

- **Ein Eintrag:** Eine Team-Session ist im Engine-Modell eine normale Session
  mit einer `team_session`-Bindung. Die UI projiziert sie als einen Eintrag mit
  Team-Badge und Teamname.
- **Prompt-Route:** `POST /api/session/{id}/prompt` erkennt die Bindung und
  ruft `TeamChatPort` → `TeamFacade` auf. Es gibt keinen stillen Fallback auf
  einen normalen Agenten.
- **Kein Agent-Dropdown:** Bei Team-Sessions wird der Agent bewusst nicht
  angeboten; der Lead wird intern adressiert.
- **Team-Tools:** Chat-Agenten können `team_list`, `team_get`, `team_route`
  und `team_propose_hire` nutzen; die Erstellung bleibt eine Personenaktion
  über HTTP.
- **Sichtbarkeit:** `GET /api/teams` ohne Projekt-ID versorgt die Chat-Auswahl;
  `SessionDto.teamId/teamName` liefert die Bindung.
- **Teams-Seite:** `/teams` bietet Pack-Wizard, Preview/Apply/Undo, Detail mit
  Mitgliedern und Hire-Entscheidungen sowie `Chat öffnen`; die Chat-Auswahl
  bleibt der zweite Weg in eine Team-Session.
- **Grenze:** Die Teams-Seite startet nur den Pack-Pfad; eine explizite
  Mitgliederauswahl ohne Pack ist derzeit API-only.

### 6.4 Workflow ↔ Team

- **Gleiche Fassade:** `team_apply`/`team_discuss`/`team_delegate`/`team_hire`
  rufen dieselbe `TeamFacade` wie HTTP und Chat. Policy, Limits, Ownership und
  Fehlercodes sind identisch.
- **Profilabhängig:** Ohne `qoc-team`-JAR sind die Node-Typen unbekannt und
  werden von der Validierung abgelehnt; mit JAR und Flag aus sind sie nicht
  registriert. Es gibt keinen stillen Fallback auf generische Agenten.
- **Prinzipal und Idempotenz:** Der Workflow reicht `Principal`, `runId` und
  `NodeCallContext` durch; `team_apply` nutzt `runId:nodeId` als Key.
- **Hire:** `team_hire` kann mit `AWAITING_APPROVAL` pausieren und liefert eine
  `hire_id`; die Entscheidung läuft über die Team-Hire-API. Der Run bleibt bis
  zur Entscheidung pausiert.
- **Katalog:** `NodeRegistryContributor` merged die Team-Node-Deskriptoren
  additiv in den Node-Katalog; ein Reload invalidiert den Handler-Cache.
- **Grenze:** Team-Nodes haben derzeit keine ausgeprägten `ui.fields`; sie
  erscheinen generisch und werden über JSON-Args konfiguriert.

### 6.5 Team ↔ Engine

- **Agenten:** Team-Agenten sind echte Katalog-Agenten. Persistente Agenten
  landen im Agent-Store und werden beim Reload in den Katalog gemerged.
- **Sessions:** `SessionGateway.run` legt für jeden Direct-/Discuss-/Delegate-
  Turn eine eigene Session an; die Team-Session bleibt die Bindung.
- **Capabilities:** Tools werden mit dem Tool-Claim des Aufrufers geschnitten,
  Permissions aus dessen Permission-Claim übernommen, Rollen auf dessen Rollen
  begrenzt.
- **Ownership:** Team-Erstellung, Undo und Hire-Entscheidung prüfen
  `mayCreateTeam`; Lesen und Mitarbeiten prüfen die Nutzbarkeit der Agenten.
- **Events:** Team-Ereignisse gehen über den `TeamEventSink` in Log und
  Live-Feed.

### 6.6 Wann welche Fläche?

| Ziel | Empfehlung |
|---|---|
| Ad-hoc-Frage, Recherche, Dateiänderung | **Chat** |
| Wiederholbarer, prüfbarer Ablauf mit Gates und Journal | **Workflow** |
| Mehrere Perspektiven, Lead + Spezialisten, Hiring | **Team** |
| Workflow mit menschlicher Freigabe | **Workflow + HITL** |
| Workflow, der ein Team erzeugt oder einsetzt | **Workflow + Team-Nodes** |
| Team-Chat mit einem sichtbaren Verlauf | **Team-Session im Chat** |
| Parallele, unabhängige Teilaufgaben | **Chat-Subagenten** (lokal) |
| Externe Agenten anbinden | **A2A**; externe Tools über **MCP** |

---

## 7. Status und bewusste Abgrenzung

### 7.1 Vorhanden und verdrahtet

- Session-Engine mit Journal, Claims, Compaction, Revert, Fork, Projektion.
- Chat-UI mit SSE, Tools, Fragen, Freigaben, Dateien, Tasks, LLM-Trace.
- Workflow-Editor, Validierung, Versionen, Runs, Resume, HITL, Gates.
- Konfigurierbare Node-Typen und dynamischer Katalog.
- Team-API, Team-Domäne, Team-Chat, Team-Workflow-Nodes, Team-Tools.
- Persistenz für Memory/File/SQLite/PostgreSQL; Auth, Rollen, Ownership.
- Native-Profile, Docker, Engine-only, MCP/A2A, Egress-/Sandbox-Schutz.

### 7.2 Partial oder mit Lücken

| Bereich | Status | Lücke |
|---|---|---|
| Team-UI | `implemented` | Pack-Wizard inkl. Prompt/Tool-Editor pro Slot, Detail mit Inline-Editor, Hire-Entscheidungen, Chat-Öffnen; offen: Archivieren |
| Team-Packs mit Skills/Routinen | `partial` | Host-Ports im Quarkus-Wiring nicht gesetzt; Apply lehnt ab |
| Team-Agent-Persistenz | `implemented` | Agenten werden immer persistiert; Tools bleiben auf den Aufrufer begrenzt |
| Team-Routing mit Decision-Model | `partial` | Decision-Model im Quarkus-Wiring nicht injiziert; Heuristik aktiv |
| ACP-Adapter | `partial` | Transport/Session-CRUD vorhanden; Event-/Permission-Bridges und Tests offen |
| Remote Shell | `design` | SSH-Download/Upload nicht implementiert |
| Worker-Pool | `design` | WorkerRegistry/Router/Remote-Pool nicht implementiert |
| Serverless | `partial` | Leaf-Policy, Ephemeral-Cleanup und Teile der OIDC-Kette offen |
| Multi-Instance | `design` | `engine.instance.mode=multi` wird abgelehnt |

Diese Punkte sind hier nur zur Abgrenzung genannt. Sie zählen nicht als
implementierte Features.

---

## 8. Referenzen

- [Systemüberblick](guides/01-system-overview.md)
- [Build und Laufzeit](guides/02-build-and-run.md)
- [Deployment-Modi](guides/03-deployment-modes.md)
- [Security](guides/04-security.md)
- [Agent-Konfiguration und Reload](guides/05-agent-configuration-and-reload.md)
- [Skill-Loading](guides/07-skill-loading.md)
- [A2A](guides/08-a2a-client-and-server.md)
- [Subagenten und Worker-Pools](guides/09-subagent-delegation-and-worker-pools.md)
- [Greenfield-Workflow](guides/10-workflow-greenfield.md)
- [Scheduled Trigger](guides/18-scheduled-trigger.md)
- [Konfigurierbare Nodes](guides/20-configurable-nodes.md)
- [Config-Profile](../run/config/profiles/README.md)
- [Team-Integrationsplan](plans/done/team/team-module-integration.md)
- [Session-Engine-Spezifikation](spec/session-engine/README.md)
- [Permissions-Spezifikation](spec/permissions/README.md)
- [Tool-Spezifikation](spec/tools/README.md)
- [Agent-Spezifikation](spec/agents/01-agent-config.md)
- [Workflow-Spezifikation](spec/agents/04-workflows.md)
- [Persistence-Spezifikation](spec/persistence/README.md)
- [Dokumentationsstatus](meta/STATUS.md)
- [Roadmap](meta/ROADMAP.md)
- [E2E-Abdeckung und Testläufe](../run/e2e/README.md)
