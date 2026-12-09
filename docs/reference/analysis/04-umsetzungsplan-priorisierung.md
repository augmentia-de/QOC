---
phase: 4
title: Umsetzungsplan, Priorisierung und Quick Wins
scope: code-first
status: complete
sources:
  - docs/reference/analysis/01-system-map-und-architektur.md
  - docs/reference/analysis/02-security-daten-laufzeit.md
  - docs/reference/analysis/03-qualitaet-betrieb-synthese.md
  - docs/analysis1/04-umsetzungsplan-priorisierung.md
  - docs/analysis2/04-umsetzungsplan-priorisierung.md
  - docs/analysis3/04-umsetzungsplan-priorisierung.md
---

# Phase 4 – Umsetzungsplan, Priorisierung und Quick Wins (konsolidiert)

Konsolidierter Plan aus drei unabhängigen Phase-4-Läufen. Grundlage sind die
konsolidierten Phasen 1–3 (`docs/reference/analysis/01…03`) und die drei Quellpläne.
Der Plan implementiert nichts und ändert keine andere Datei.

**ID-Normalisierung:** Dieser Plan verwendet ausschließlich die konsolidierten
Finding-IDs `P1-F001…P1-F026`, `P2-F001…P2-F034`, `P3-F001…P3-F010`. Die
Quellpläne verwendeten `AP-*` (analysis1), `WP-*`/`C-*` (analysis2) und
`WP-*`/`QW-*` (analysis3). Die unified Arbeitspakete sind `WP-01…WP-22`, die
Quick Wins `QW-01…QW-10`. Die Quell-IDs sind in §3.2 gemappt.

**Widerspruch P0-Umfang:** analysis1 bewertet einen engen P0-Schnitt mit
3–4 PT (MCP, Startskripte, MCP-Ownership, Inline-Agent); analysis2/3 schneiden
7–9 P0-Pakete mit ca. 20–22 PT. Dieser Plan trennt beides: **P0-Security-Stop**
= WP-01…WP-08 (ca. 20–25 PT, 2–3 Wochen), **Default-off-Quick-Wins** =
QW-01…QW-06 (ca. 3–5 PT, sofort). Das ist kein Widerspruch, sondern die
Unterscheidung zwischen „Risiko sofort senken" und „Grenze im Code schließen".

---

## 0. Umsetzungsstand (2026-12-07)

| WP | Status | Anmerkung |
|---|---|---|
| WP-16 | erledigt | Live-Turns journalisieren `StepStarted`/`TextEnded`/Tool-Events/`StepEnded`; Assistant-, User- und Synthetic-Nachrichten werden über `AtomicProjectionJournal` in derselben DB-Transaktion wie ihre Journal-Events geschrieben. Audit-Events, Verify, Drift-Scan und Startup-Self-Heal bleiben als Sicherheitsnetz. |
| WP-17 | erledigt | `owner_id`-Spalten + Index/Backfill (V23), DB-seitige Listenfilter, Owner-Übergang nur für Admins. |
| WP-18 | erledigt im Scope | Toter `qoc-plugin-api`-SPI entfernt; Projektion extrahiert; Workflow-Store-Agenten im Chat-Katalog; Quarkus-Tool-Contributors laufen ausschließlich über `QuarkusAddonRegistry`; alle ServiceLoader-Addons nutzen den gemeinsamen `AddonLoader`. Die typspezifische Registrierung bleibt bewusst getrennt. |
| WP-19 | teilweise | `engine.instance.mode=multi` wird abgelehnt; `RunTerminationProbe` liest den durable TERMINATED-Status. Vollständige HA-Koordination bleibt offen. |
| WP-20 | erledigt | Prozessausgabe, SSE-Replay, Live-Puffer und Helper-LLM (Prompt-Größe, Parallelität, Timeout, Tokens) sind begrenzt. |
| WP-21 | teilweise | Playwright deckt Chat, Editor inkl. Create/Validate/Save/Run, Settings, HITL, Workflows und Agents ab; Container-/Native-Startup-Smoke, CycloneDX-SBOM, Trivy-Advisory, Frontend-Audit, SHA-gepinnte Actions, Dependabot und PITR-Runbook. Native-SQLite bleibt außerhalb des Scopes. |
| Question-Rehydrierung | erledigt | Offene `question_request`-Zeilen werden beim Start und lazy geladen; Antworten sind DB-seitig single-use. |

## 1. Executive Summary

- **22 Arbeitspakete, 10 Quick Wins:** Der Plan deckt die konsolidierten
  P0/P1/P2/P3-Findings ab. Die P0-Spitze sind MCP-Management (`P2-F001`),
  Workspace-Security-Settings (`P2-F002`), Approval/Result-Mapping
  (`P1-F001/F002`), Workflow-Host-Execution (`P2-F007`), Agent-Autorisierung/
  Mandantentrennung (`P2-F003/F005/F006`), Token-Egress/SSRF
  (`P2-F008/F009`) und Lösch-/Secret-Ketten (`P2-F017-F020`).
- **Wichtigste 3 Maßnahmen:** `WP-01` MCP-Management-Lockdown, `WP-02`
  Workspace-Security-Settings isolieren, `WP-03` Approval-State und
  Result-Mapping reparieren.
- **Wichtigste 3 Quick Wins:** `QW-01` MCP-Endpoint default off + Admin,
  `QW-02` Security-Keys aus Projekt-Settings ablehnen, `QW-03` MCP-
  Session-Reuse mit Owner-Check.
- **P0-Security-Stop:** WP-01…WP-08, ca. 20–25 PT, in 2–3 Wochen mit zwei
  Kräften erreichbar; die Default-off-Quick-Wins senken das Risiko sofort.
- **Gesamtaufwand:** grob 95–115 PT; mit zwei parallelen Kräften 12–16 Wochen.
  Die Schätzung ist eine Planungsgröße, keine Messung.
- **Größte Blockade:** Produktentscheidungen `D1` (MCP-Management behalten?),
  `D2` (Workspace-Security-Keys behalten?) und `D6` (Single- vs.
  Multi-Instance). Ohne `D1`/`D2` ist nur Default-off möglich, keine saubere
  Produktlösung; ohne `D6` bleibt WP-19 im Schwebezustand.
- **Reihenfolge:** Default-off/Quick Wins → P0-Grenzen + Negativtests →
  Isolation/Daten/Secrets → Betrieb/HA/Performance/Refactoring.
- **Keine neue Architektur:** Der Plan härtet bestehende Grenzen; er ersetzt
  weder Engine-Kern noch Workflow-Runner. WP-18 (SSOT/Strukturreduktion) ist
  die einzige größere Refactoring-Maßnahme.
- **Test-Gate ist Teil des Plans:** Jedes P0/P1-Paket bringt seinen
  Negativtest mit; WP-12 macht diese Tests zu dauerhaften CI-Gates. Ohne
  WP-12 bleiben die P0-Fixes unfalsifizierbar.
- **Plan vollständig für die konsolidierten Findings; offen sind die
  Produktentscheidungen D1–D10.** Nicht enthalten: neue Features,
  Spezifikationsänderungen, `oc/`-Anpassungen, Commits.

---

## 2. Bewertungsgrundlage

### 2.1 Referenzierte Findings

| Quelle | Verwendung |
|---|---|
| Phase 1 | Architektur, Approval, Tool-Grenze, Ownership, Event-Modell, UI-Persistenz (`P1-F001…P1-F026`) |
| Phase 2 | P0/P1-Security, Datenlöschung, Secrets, Egress, Runtime/Concurrency (`P2-F001…P2-F034`) |
| Phase 3 | Test-/CI-/Betriebs-/Performance-/UI-Lücken (`P3-F001…P3-F010`) |

Die Quellpläne zählten 53 Findings (analysis3), 34 (analysis2) bzw. 20
(analysis1). Das ist kein inhaltlicher Widerspruch, sondern unterschiedliche
Clusterung. Dieser Plan referenziert die konsolidierten IDs; die Abdeckung ist
in §3.2 gemappt.

### 2.2 Annahmen

| ID | Annahme | Prüfen vor |
|---|---|---|
| A1 | Die Installation ist exponiert, multi-user oder mindestens mit schreibbarem Workspace betrieben. | Priorisierung P0; im Single-User-Loopback sinkt die Dringlichkeit, nicht die Korrektheit. |
| A2 | Ein `admin`/`qoc-admin`-Rollenmodell ist vorhanden (`Principal.localAdmin`/`opencode`). | WP-01, WP-05, WP-22. |
| A3 | Breaking Changes an MCP-Management und Workspace-Security-Keys sind in einem Minor/Major-Release zulässig. | D1/D2; sonst nur Default-off mit Opt-in. |
| A4 | Es gibt noch keinen externen KMS/Secret-Manager; Credential-Verschlüsselung startet applikationsseitig. | WP-08, D4. |
| A5 | Audit-Retention von 2 Tagen ist zu kurz; Ziel ist konfigurierbar, Vorschlag 90 Tage. | WP-15, D6. |
| A6 | Multi-Instance/HA ist ein Zielbild; wenn nicht, bleiben WP-19/WP-21 in P2. | D5. |
| A7 | OIDC ist ein unterstützter UI-Modus. | WP-11, D7. |
| A8 | Docker/Testcontainers sind im CI verfügbar; lokal darf ohne Docker geskippt werden. | WP-12. |
| A9 | Workflow-Autoring ist ein privilegierter Vorgang, kein Self-Service für alle authentisierten Nutzer. | WP-04, D3. |
| A10 | Die in Phase 3 gemessenen Coverage-/Surefire-Werte sind provisorisch (Reports vom 2026-12-06). | WP-12. |

### 2.3 Beweislücken

- Keine Runtime-Exploits, keine OIDC-/JWKS-/Audience-Prüfung, keine DB-At-
  Rest-, Multi-Instance- oder Sandbox-Escape-Tests.
- Keine Performance-Messung; WP-14 ist eine Code-/Hypothesen-Baseline.
- Keine Browser-/OIDC-Laufzeitprüfung; UI-Auth/XSS (`P3-F004`) ist aus Code
  abgeleitet.
- Keine Deployment-Verifikation von Terraform, Dockerfiles, Systemd-Units.
- Keine Spezifikationsprüfung; Grundlage sind Code, POMs, Properties,
  Migrationen, Tests, Reports und Deployment-Artefakte.

---

## 3. Priorisierung

### 3.1 Bewertungsmodell

- **Priorität:** P0 = akute Sicherheits-/Daten-/Korrektheitsgefahr; P1 = hohes
  Risiko/blockierender Architektur-/Betriebsfehler; P2 = relevante Qualitäts-/
  Wartbarkeits-/Betriebsverbesserung; P3 = optionale Optimierung.
- **Aufwand:** S ≤ 0,5 PT; M 1–2 PT; L 3–5 PT; XL > 5 PT.
- **Impact:** hoch/mittel/niedrig. **Confidence:** hoch/mittel/niedrig.
- **Quick Win:** Impact hoch/mittel, Aufwand S/M, überschaubares Risiko,
  keine spätere Migration blockierend.
- **Reihenfolge:** (1) Sicherheits-/Datenrisiko, (2) Korrektheit/Ausfallrisiko,
  (3) Architekturhebel/Blockaden, (4) Betrieb/Wartbarkeit, (5) Aufwand/Risiko.

### 3.2 Unified Work Packages und Quell-Mapping

| Unified | Thema | Quellen (A1 / A2 / A3) |
|---|---|---|
| `WP-01` | MCP-Management-Lockdown | AP-01 / WP-01 / WP-01 |
| `WP-02` | Workspace-Security-Settings isolieren | AP-02 / WP-07 / WP-02 |
| `WP-03` | Approval-State und Result-Mapping | AP-07 / WP-10 (teilw.) / WP-03 |
| `WP-04` | Workflow-Ausführung begrenzen | AP-05, AP-15 / WP-02 / WP-04 |
| `WP-05` | Agent-Autorisierung und Mandantentrennung | AP-03, AP-04 / WP-03–WP-05, WP-08 / WP-06 |
| `WP-06` | Egress-, Token- und SSRF-Policy | AP-05, AP-15 / WP-06, WP-09 / WP-07 |
| `WP-07` | Session-Delete/Memory-Purge kaskadieren | AP-06a / WP-12 / WP-08 |
| `WP-08` | Secrets at Rest: Credentials, Snapshots, LLM-Trace | AP-06a, AP-06b, AP-08 / WP-11 / WP-09, WP-11 |
| `WP-09` | Workflow-Tool-Permission und Library-Grenze | AP-05, AP-15 / WP-02-Rest / WP-05 |
| `WP-10` | Approval-Durability, ALWAYS, Guardrail-Semantik | AP-07, AP-09, AP-10 / WP-10, WP-12, WP-13 / WP-12, WP-13 |
| `WP-11` | UI-Auth, XSS und Client-Härtung | AP-11, AP-13 / WP-20, WP-21 / WP-10 |
| `WP-12` | CI/Coverage/Security-Gates und Negativtests | AP-13 / WP-17 / WP-21, WP-22 |
| `WP-13` | Observability | KB-6 / WP-18 / WP-23 |
| `WP-14` | Performance und Kapazität | AP-14, KB-1, KB-7 / WP-19 / WP-24 |
| `WP-15` | Backup/Restore, Retention, Migration | KB-5 / WP-16 / WP-25 (Teil) |
| `WP-16` | Datenkonsistenz, Event-Modell, Audit | — / WP-12, WP-23 / WP-15, WP-18 |
| `WP-17` | Ownership relational | — / WP-23 / WP-19 |
| `WP-18` | Agenten-/Addon-SSOT und Strukturreduktion | KB-9 / WP-23 / WP-20, WP-27 |
| `WP-19` | Multi-Instance und durable Execution | — / WP-14, WP-15 / WP-16 |
| `WP-20` | Output-/SSE-/Budget-Grenzen | AP-10, KB-1 / WP-19 / WP-17 |
| `WP-21` | Deployment/HA/SQLite/Native/Supply Chain | AP-02, AP-13 / WP-22 / WP-25 |
| `WP-22` | Kleine Korrektheits-/Security-Fixes | AP-09, AP-11, AP-12, AP-13 / WP-23 / WP-26 |

### 3.3 Priorisierungsmatrix

| ID | Maßnahme | Findings | Prio | Impact | Aufwand | Confidence | Quick Win | Abhängigkeiten |
|---|---|---|---|---|---|---|---|---|
| `WP-01` | MCP-Management-Lockdown | `P1-F009`, `P2-F001` | P0 | hoch | M | hoch | teilw. (`QW-01`) | `D1`, `WP-12` |
| `WP-02` | Workspace-Security-Settings isolieren | `P1-F005`, `P2-F002` | P0 | hoch | M | hoch | ja (`QW-02`) | `D2`, `WP-12` |
| `WP-03` | Approval-State und Result-Mapping | `P1-F001/F002`, `P2-F013` | P0 | hoch | L | hoch | nein | `WP-12` |
| `WP-04` | Workflow-Ausführung begrenzen | `P1-F006`, `P2-F007` | P0 | hoch | L | hoch | nein | `D3`, `WP-12` |
| `WP-05` | Agent-Autorisierung und Mandantentrennung | `P2-F003/F004/F005/F006` | P0 | hoch | M | hoch | ja (`QW-03/QW-04`) | `WP-01`, `WP-12` |
| `WP-06` | Egress-, Token- und SSRF-Policy | `P1-F010`, `P2-F008/F009` | P0 | hoch | M | hoch | ja (`QW-05`) | `WP-04`, `WP-12` |
| `WP-07` | Session-Delete/Memory-Purge kaskadieren | `P2-F019`, `P2-F013`, `P1-F012` | P0 | hoch | L | hoch | nein | `WP-12` |
| `WP-08` | Secrets at Rest | `P1-F008`, `P2-F017/F018/F020` | P0/P1 | hoch | M | hoch | ja (`QW-06`) | `D4`, `WP-12` |
| `WP-09` | Workflow-Tool-Permission und Library-Grenze | `P1-F003/F004`, `P1-F007` | P1 | hoch | L | hoch | nein | `WP-04`, `WP-12` |
| `WP-10` | Approval-Durability/ALWAYS/Guardrails | `P2-F012/F013/F032` | P1 | hoch | L | hoch | nein | `WP-03`, `WP-07` |
| `WP-11` | UI-Auth, XSS, Client-Härtung | `P1-F011`, `P1-F023`, `P3-F004` | P1 | hoch | M | hoch | ja (`QW-09`) | `D7`, `WP-12` |
| `WP-12` | CI/Coverage/Security-Gates | `P3-F001/F002/F003/F010` | P1 | hoch | L | hoch | teilw. (`QW-10`) | P0/P1-Pakete |
| `WP-13` | Observability | `P3-F005` | P1 | mittel | M | hoch | nein | `WP-12` |
| `WP-14` | Performance und Kapazität | `P3-F006`, `P2-F029/F034` | P1 | hoch | L | mittel | teilw. | `WP-08`, `WP-13` |
| `WP-15` | Backup/Restore, Retention, Migration | `P3-F008`, `P2-F019/F022` | P1 | hoch | M | hoch | nein | `D9`, `WP-07` |
| `WP-16` | Datenkonsistenz/Event/Audit | `P1-F017`, `P2-F024` | P2 | hoch | XL | mittel | nein | `WP-07`, `WP-12` |
| `WP-17` | Ownership relational | `P1-F012`, `P2-F012` | P2 | mittel | L | hoch | nein | `WP-16`, Migration |
| `WP-18` | Agenten-/Addon-SSOT/Strukturreduktion | `P1-F015/F019/F021/F022/F024` | P2 | mittel | XL | mittel | nein | `WP-17`, `D1` |
| `WP-19` | Multi-Instance/durable Execution | `P1-F018`, `P2-F026/F027/F028/F033`, `P3-F007` | P2 | hoch | XL | mittel | nein | `D5`, `WP-16` |
| `WP-20` | Output-/SSE-/Budget-Grenzen | `P2-F029/F032/F034` | P2 | mittel | L | hoch | teilw. | `WP-13`, `WP-14` |
| `WP-21` | Deployment/HA/SQLite/Native/Supply Chain | `P1-F014`, `P1-F016`, `P2-F021/F022`, `P3-F009` | P2 | hoch | L | mittel | nein | `D5`, `D8`, `WP-19` |
| `WP-22` | Kleine Korrektheits-/Security-Fixes | `P1-F013/F014/F020/F025/F026`, `P2-F010/F011/F014/F015/F016/F023/F025/F030/F031` | P2/P3 | mittel | M | hoch | ja (`QW-07/QW-08`) | keine |

---

## 4. Roadmap

### Phase 0 – Sofortige Risikominderung / Security Stop (0–3 Wochen)

**Ziel:** Kein authentisierter Nutzer kann ohne Admin-Freigabe Host-Prozesse
starten, globale Agenten überschreiben, Tokens exfiltrieren, die
Auth-Entscheidung über Workspace-Dateien beeinflussen oder fremde Daten
löschen. Approval-Pausen werden nicht mehr als `Completed` verbucht.

**Enthaltene IDs:** `WP-01`–`WP-08`; Quick Wins `QW-01`–`QW-06`.

**Exit-Kriterien:**

- MCP-Management ist default aus oder admin-only; `command:["sh","-c","id"]`
  startet keinen Prozess.
- Projekt-`settings.json` kann `auth.password`, `security.mode`,
  `trustedProxies` und MCP-Kommandos nicht mehr setzen.
- `EngineResult.Paused/Failed/Cancelled` werden typbasiert abgebildet; ein
  Agenten-Prompt mit `ASK` endet als `PAUSED` und ist resume-fähig.
- Workflow-Gate-Kommandos laufen nicht mehr ungeprüft als Host-Shell;
  `securerest` ist default aus oder allowlist-gebunden.
- Agent-Store-Create ist admin-only; Inline-Agenten erhalten keine Rechte
  oberhalb des Aufrufers; Agent-Dateitools sind pro Session/User verwurzelt.
- Session-Delete und Memory-Purge lassen keine fremden Artefakte zurück;
  Snapshots/LLM-Traces sind default aus oder redigiert.
- Die P0-Negativtests laufen grün; `mvn verify` bleibt grün.

### Phase 1 – Quick Wins und Client-/Gate-Härtung (3–6 Wochen)

**Ziel:** Sichtbare Auth-/Bedienfehler sind behoben, die billigsten
Sicherheits- und Testlücken geschlossen.

**Enthaltene IDs:** `WP-09`–`WP-15`; Quick Wins `QW-07`–`QW-10`.

**Exit-Kriterien:**

- `Runs`/`HITL` funktionieren im OIDC-Modus mit Bearer-Token; kein rohes
  `fetch`/`EventSource` ohne Auth-Wrapper in gerouteten Seiten; Markdown ist
  XSS-sicher.
- `QocEngine` ist secure-by-default oder explizit als „unsafe embed" markiert;
  Workflow-Agenten haben einen eigenen ToolRuntime-Snapshot.
- `ALWAYS`-Approvals, Deadline und Rehydrierung funktionieren oder sind
  ehrlich deprecatet.
- CI baut Frontend/TUI, führt Vitest/Playwright und die P0/P1-Negativtests aus;
  Quarkus-Coverage ist gemessen; `engine-only` wird getestet.
- Prometheus-Metriken/Histogramme und Alert-Basis existieren.
- Performance-Hot-Spots sind gemessen und die gröbsten Limits gesetzt.
- Backup/Restore ist einmal geübt; Retention ist entkoppelt.

### Phase 2 – Strukturelle Maßnahmen (6–14 Wochen)

**Ziel:** Die verbleibenden P1/P2-Strukturen sind im Code erzwungen, nicht nur
default-off.

**Enthaltene IDs:** `WP-16`–`WP-22`.

**Exit-Kriterien:**

- Journal/Projektionen sind konsistent oder rebuild-fähig; Tool-/Approval-
  Events sind auditierbar.
- Ownership ist relational erzwungen; Agenten-/Addon-Quellen sind eine SSOT.
- Multi-Instance-Termination, Session-Updates und HITL-Delivery sind durable
  oder Single-Instance ist explizit erzwungen.
- Output-/SSE-/Budget-Grenzen sind implementiert und durch Lasttests belegt.
- Deployment-Defaults sind entschieden: DB statt Memory, definierte Heap-/
  CPU-Limits, Backup/Restore, HA oder Single-Instance-Erklärung.
- Die Quarkus-Fassade ist in benannte Services zerlegt; tote Abstraktionen
  sind entfernt oder verdrahtet.

### Milestones/Releases

| Milestone | Inhalt | Kalender | Freigabe |
|---|---|---|---|
| `M0 Security Stop` | Phase 0 komplett | 3 Wochen | Security-Review, P0-Negativtests, Rollback geprobt |
| `M1 Quick-Win Release` | Phase 1 komplett | 6 Wochen | Produkt-/UX-Review, CI-Gate grün |
| `M2 Structural Hardening` | Phase 2 komplett | 14 Wochen | Security-/Daten-Review, Migration geprobt |
| `M3 Production Readiness` | Phase 2 + WP-19/WP-21 | 16–18 Wochen | Betriebs-/HA-/Backup-Abnahme |

---

## 5. Detaillierte Arbeitspakete

### WP-01 – MCP-Management-Lockdown

- **Ziel:** Der Management-Endpunkt kann keine lokalen Prozesse ohne
  Admin-Freigabe starten oder persistieren; Remote-Server sind
  egress-beschränkt.
- **Analysebezug:** `P1-F009`, `P2-F001`, `P2-F009`, `P3-F002`.
- **Warum jetzt:** P0; ein POST startet beliebige OS-Kommandos und persistiert
  sie über Neustarts. Der Host nutzt `JdkProcessRunner`, nicht die Sandbox.
- **Module:** `quarkus`, `engine`, Konfiguration, Tests.
- **Code-Links:**
  - [McpClientResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpClientResource.java):104 — `addServer` — freie `command`-Liste.
  - [McpServerManager.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/mcp/McpServerManager.java):42 — `add` — startet Discovery.
  - [McpStdioClient.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/mcp/McpStdioClient.java):142 — `ensureStarted` — Prozessstart.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1116 — `new JdkProcessRunner()`.
  - [application.properties](../../quarkus/src/main/resources/application.properties):86 — `engine.addon.mcp.enabled` gated nur das Tool-Addon.
- **Umsetzung:**
  1. `requireRole("admin")` auf alle schreibenden MCP-Client-Endpunkte;
     Audit-Event mit Principal, Server, Typ.
  2. `type=local` per Default aus; Command-/Arg-Allowlist; persistierte
     Server beim Start validieren/quarantänisieren.
  3. Spawn über `SandboxedProcessRunner` + Env-Allowlist; Fehler sichtbar
     machen statt still zu schlucken.
  4. Remote-URLs durch `HttpEgressPolicy`/Host-Allowlist; TLS-Pflicht
     konfigurierbar; Metadata/Loopback nach DNS blocken.
  5. Feature-Flag `engine.mcp.client.enabled=false` als Default; Opt-in
     dokumentieren.
- **Tests:** Unit (Allowlist), Integration (admin/non-admin), Security-
  Negativtest (`command:["sh","-c","id"]`), Restart-Persistenz, Remote-SSRF.
- **Akzeptanz:** Nicht-Admin 403; Default-off; kein Prozessstart bei
  deaktiviertem Feature; Audit-Event vorhanden.
- **Risiken/Rollback:** Bestehende MCP-Konfigurationen werden ungültig →
  Migrationshinweis, Opt-in, Rollback über Flag. **Aufwand:** M.
  **Abhängigkeiten:** `D1`, WP-12.

### WP-02 – Workspace-Security-Settings isolieren

- **Ziel:** Projekt-`settings.json` kann Auth-Modus, Passwort,
  `trustedProxies`, Agenten-/Permission-Sicherheitskeys und MCP-Prozesse
  nicht mehr setzen.
- **Analysebezug:** `P1-F005`, `P2-F002`, `P3-F002`.
- **Warum jetzt:** P0; Workspace-Schreibzugriff ist faktisch Admin-/Host-
  Zugriff. `SecurityConfig` wertet die Datei pro Request aus.
- **Module:** `quarkus` (`EngineConfig`, `SecurityConfig`), Tests.
- **Code-Links:**
  - [EngineConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java):197 — `load` — Projekt-Merge.
  - [EngineConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java):238 — `auth.password`.
  - [SecurityConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/security/SecurityConfig.java):32 — `mode`.
  - [SecurityConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/security/SecurityConfig.java):39 — `trustedProxies`.
  - [BasicAuthFilter.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/BasicAuthFilter.java):79 — `localAdmin`.
- **Umsetzung:**
  1. Security-Key-Allowlist: `auth.*`, `security.*`, `mcp.*`,
     `provider.url`, Agenten-/Permission-Keys aus Projektdatei ablehnen.
  2. `engine.settings.workspace-enabled=false` als Produktionsdefault;
     nicht-sicherheitsrelevante Keys (Workspace, Skills, Guardrails) dürfen
     bleiben, wenn explizit opt-in.
  3. `SecurityConfig` nur globale/admin-Config lesen; Projektdatei nicht mehr
     als Auth-Quelle.
  4. Startup-Warnung, wenn `NONE` + Nicht-Loopback-Bind; Health-Check.
- **Tests:** `EngineConfigTest` erweitern; Workspace-Datei mit
  `security.mode=none`/leerem Passwort; OIDC-Request bleibt 401.
- **Akzeptanz:** Projektdatei ändert Auth-Modus/Proxy/Passwort nicht;
  Admin-Config gewinnt; Doku aktualisiert.
- **Risiken/Rollback:** Bestehende Workspace-Setups brechen → Migrations-
  hinweis, globalen Config-Pfad anbieten. **Aufwand:** M. **Abhängigkeiten:**
  `D2`, WP-12.

### WP-03 – Approval-State und Result-Mapping

- **Ziel:** `EngineResult.Paused/Failed/Cancelled/Busy` werden typbasiert auf
  `TurnOutcome` abgebildet; Pausen sind resume-fähig; Fehler-/Retry-Semantik
  bleibt erhalten.
- **Analysebezug:** `P1-F001`, `P1-F002`, `P2-F013`.
- **Warum jetzt:** P0; HITL im Agentenpfad ist faktisch tot. Der Kern erzeugt
  `Paused`, die Fassade verbucht `Completed`.
- **Module:** `quarkus` (`Engine`, `PromptResponses`), `engine`
  (`EngineResult`), Tests.
- **Code-Links:**
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):1484 — `EngineResult.Paused`.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):2317 — Finish-Mapping.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):2006 — `resume`/`pausedPrompts`.
  - [EngineResult.java](../../engine/src/main/java/de/augmentia/oc/engine/core/model/EngineResult.java):45 — Varianten.
  - [PermissionEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/permission/engine/PermissionEngine.java):126 — `assertAllowedAsync`.
- **Umsetzung:**
  1. `switch` über `EngineResult`-Varianten statt `finish`-String; HTTP-
     Status/Retryability/Approval-ID erhalten.
  2. `pausedPrompts` beim Pausieren befüllen oder Paused-Prompt aus der
     Session-Projektion lesen; `resume()` mit Approval-ID.
  3. `ask-mode`-Default prüfen: `deny` ist kein HITL-Modus; Doku/Startprofile
     korrigieren.
  4. `PromptResponses` um `Paused`/`Failed`/`Cancelled`/`Busy` ergänzen.
- **Tests:** Unit-Mapping aller Varianten; E2E Prompt → Approval → Paused →
  Resume → Completed; Failed bleibt Failed; Cancelled bleibt Cancelled.
- **Akzeptanz:** `TurnOutcome.Paused` nicht mehr 0 % bedeckt; Resume findet
  den Pausenpunkt; Fehlermeldung/Retryability korrekt.
- **Risiken/Rollback:** Verhaltensänderung an der HTTP-Grenze → Feature-Flag
  für altes Mapping, Tests, Rollback. **Aufwand:** L. **Abhängigkeiten:**
  WP-12.

### WP-04 – Workflow-Ausführung begrenzen

- **Ziel:** Workflow-Authoring ist eine privilegierte Operation; Gate-/Check-
  Shell, JDBC und Datei-I/O laufen sandboxed/allowlisted und nicht mit
  Host-Env.
- **Analysebezug:** `P1-F006`, `P2-F007`.
- **Warum jetzt:** P0; jeder authentifizierte Workflow-Autor kann beliebige
  Kommandos/JDBC/Datei-I/O ausführen.
- **Module:** `quarkus` (`WorkflowResource`), `workflow-runner`,
  `workflow-runner-utils`, Tests.
- **Code-Links:**
  - [WorkflowResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java):83 — Create ohne Guard.
  - [WorkflowResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java):375 — Run ohne Guard.
  - [GateCompileAndUnit.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateCompileAndUnit.java):31 — Command-Ausführung.
  - [ProcessRunner.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/ProcessRunner.java):37 — `sh -c`.
  - [DatabaseQueryNode.java](../../workflow-runner-utils/src/main/java/de/augmentia/qoc/workflowrunner/utils/DatabaseQueryNode.java):19 — JDBC-Config.
  - [GateOptions.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateOptions.java):198 — absolute Pfade.
- **Umsetzung:**
  1. Workflow-Create/-Run admin-/trust-gated; Registry-Mode blockt Runs.
  2. Gate-/Check-Shell über `SandboxedProcessRunner` + Env-Allowlist;
     Command-/Arg-Allowlist; keine freien `command`-Felder.
  3. `workspace_path` auf Engine-Workspace clippen; absolute Pfade ablehnen.
  4. JDBC-URLs gegen Allowlist; Credentials per `secretRef`; keine Passwörter
     im Workflow-JSON.
  5. Node-Capability-Modell (DB/File/Shell/HTTP) als langfristige Grenze.
- **Tests:** Workflow-Command als Nicht-Admin blockiert; Marker außerhalb
  Workspace entsteht nicht; JDBC-Allowlist; absolute Pfade 400.
- **Akzeptanz:** Kein ungeprüfter Host-Shell-/DB-/Datei-Zugriff; Admin-Pfad
  dokumentiert; Audit.
- **Risiken/Rollback:** Bestehende Workflows brechen → Trust-Level/
  Migrationspfad, Feature-Flag. **Aufwand:** L. **Abhängigkeiten:** `D3`,
  WP-12.

### WP-05 – Agent-Autorisierung und Mandantentrennung

- **Ziel:** Agent-Store-Create ist admin-only; Inline-Agenten erhalten keine
  Rechte oberhalb des Aufrufers; `sessionMode=reuse` prüft Owner;
  Agent-Dateitools sind pro Session/User verwurzelt.
- **Analysebezug:** `P2-F003`, `P2-F004`, `P2-F005`, `P2-F006`.
- **Warum jetzt:** P0; mehrere Pfade erlauben Rechteausweitung/Cross-Tenant-
  Zugriff auf Dateien und Sessions.
- **Module:** `quarkus` (`AgentStoreResource`, `McpServerResource`, `Engine`),
  `engine` (`FileAccess`), Tests.
- **Code-Links:**
  - [AgentStoreResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AgentStoreResource.java):74 — Create ohne RBAC.
  - [AgentStoreResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AgentStoreResource.java):201 — `withId`.
  - [McpServerResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpServerResource.java):213 — Inline-Agent.
  - [McpServerResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpServerResource.java):270 — Session-Reuse.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1044 — globales `FileAccess`.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1508 — `user-ws/<user>`.
- **Umsetzung:**
  1. `POST /api/agents` admin-only; Existenz-/Owner-Check; keine
     `permissions`/`rolesAllowed` aus Nutzer-Payload für globale Agenten.
  2. Inline-Agenten: Rechte-Schnittmenge mit Caller; `roles:["*"]` für
     Nicht-Admin verweigern; `defaultRules` nicht blind übernehmen.
  3. `sessionMode=reuse`: `SessionAccessGuard.requireAccess`/Owner zentral in
     `Engine.prompt`.
  4. Pro Session `FileAccess`/`ToolSnapshot` auf `session.location()` bzw.
     `user-ws/<user>`; Cross-Tenant als `external_directory`.
- **Tests:** Zwei Principals, fremde Session-ID → 403; `roles:["*"]` als
  Nicht-Admin → 403; Agent A liest `user-ws/B` nicht; Agent-Store-Overwrite
  → 403/409.
- **Akzeptanz:** Keine Rechteausweitung, keine Cross-Tenant-Datei/Session;
  Audit.
- **Risiken/Rollback:** Bestehende Agenten-Workflows brechen → Admin-Migration,
  Rollback-Flag. **Aufwand:** M. **Abhängigkeiten:** WP-01, WP-12.

### WP-06 – Egress-, Token- und SSRF-Policy

- **Ziel:** `securerest` sendet kein rohes OIDC-Token an modellgewählte Ziele;
  Web-Tools/Remote-MCP nutzen eine DNS-aware Egress-Policy.
- **Analysebezug:** `P1-F010`, `P2-F008`, `P2-F009`.
- **Warum jetzt:** P0; Token-Exfiltration/SSRF ist über Prompt-Injection
  erreichbar.
- **Module:** `engine-addon-web`, `engine`, `quarkus`, Tests.
- **Code-Links:**
  - [SecureRestTool.java](../../engine-addons/web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/SecureRestTool.java):57 — Token-Egress.
  - [UrlSafety.java](../../engine-addons/web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/UrlSafety.java):17 — Literal-Blocklist.
  - [WebFetchTool.java](../../engine-addons/web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/WebFetchTool.java):66 — `webfetch`.
  - [HttpEgressPolicy.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/security/HttpEgressPolicy.java):96 — DNS-aware.
  - [McpClientResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpClientResource.java):122 — Remote-URL.
- **Umsetzung:**
  1. `securerest` default aus; Ziel-Allowlist; TLS-Pflicht;
     `useIssuedToken=true` mit kurzlebigem, resource-gebundenem Token.
  2. `webfetch`/Remote-MCP auf `HttpEgressPolicy` umstellen; DNS auflösen,
     alle A/AAAA-Records prüfen, IP pinnen, Redirects blockieren.
  3. Private/link-local/metadata immer deny; Fehler auditieren.
- **Tests:** `securerest` gegen externen Host ohne Raw-Token; `webfetch` gegen
  `127.0.0.1`/`169.254.169.254`/numerische IPs; Remote-MCP-SSRF.
- **Akzeptanz:** Kein Raw-OIDC-Token an nicht-allowlistete Ziele; SSRF-Tests
  blocken.
- **Risiken/Rollback:** Integrationen brechen → Allowlist-Migration,
  Opt-in. **Aufwand:** M. **Abhängigkeiten:** WP-04, WP-12.

### WP-07 – Session-Delete/Memory-Purge kaskadieren

- **Ziel:** Session-Delete entfernt alle zugehörigen Artefakte; Memory-Purge
  löscht nur eigene, existierende Sessions.
- **Analysebezug:** `P2-F019`, `P2-F013`, `P1-F012`.
- **Warum jetzt:** P0; GDPR-/Retention-Lücke und Cross-Session-Delete.
- **Module:** `engine` (Ports/Adapter), `quarkus` (`Engine`,
  `MemoryResource`), Tests.
- **Code-Links:**
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1460 — `deleteSession`.
  - [AbstractJdbcSessions.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcSessions.java):103 — `delete`.
  - [SessionRetention.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/session/core/SessionRetention.java):32 — `delete`.
  - [MemoryArtifactPurgeHook.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/memory/MemoryArtifactPurgeHook.java):34 — Cross-Session-Purge.
  - [MemoryResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/MemoryResource.java):260 — Provenance.
- **Umsetzung:**
  1. Kaskadierendes Delete über Tool-Outputs, Snapshots, Provenance,
     Approvals, Questions, HumanTasks, Tool-Cache.
  2. Memory-Purge: Provenance-Session-IDs gegen Owner/Existenz prüfen;
     fremde Sessions nie löschen; Admin-Full-Purge separat.
  3. Tombstone/Purge-Job für verwaiste Artefakte; Tests über alle Ports.
- **Tests:** Session mit allen Artefakten löschen → 0; fremder Purge lässt
  Victim unverändert; DB-/FS-Pfade.
- **Akzeptanz:** Keine Waisen, keine Cross-Tenant-Löschung.
- **Risiken/Rollback:** Löscht zu viel → Dry-Run/Tombstone, Backup,
  Rollback. **Aufwand:** L. **Abhängigkeiten:** WP-12.

### WP-08 – Secrets at Rest

- **Ziel:** Credentials, Workflow-DB-Passwörter, Snapshots und LLM-Traces
  sind verschlüsselt/redigiert oder default aus; keine Klartext-Secrets in
  DB/Logs/Snapshots.
- **Analysebezug:** `P1-F008`, `P2-F017`, `P2-F018`, `P2-F020`, `P2-F023`.
- **Warum jetzt:** P0/P1; DB-Dump/Backup/Snapshot/Log exponiert Integrationen
  und Prompt-Inhalte.
- **Module:** `engine` (`AbstractJdbcCredentials`, `RotatingLlmTrace`,
  `SnapshotService`), `quarkus`, Tests.
- **Code-Links:**
  - [V1__engine.sql](../../engine/src/main/resources/db/migration/V1__engine.sql):82 — `credential.secret text`.
  - [AbstractJdbcCredentials.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcCredentials.java):68 — `create`.
  - [RotatingLlmTrace.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/logging/RotatingLlmTrace.java):58 — Full-Body.
  - [SnapshotService.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/SnapshotService.java):106 — Workspace-Walk.
  - [application.properties](../../quarkus/src/main/resources/application.properties):104 — LLM-Log default.
- **Umsetzung:**
  1. Credential-Verschlüsselung (KMS/Env-Master-Key) mit Migration;
     `Credential.toString` redigieren; Rotation.
  2. Workflow-`DatabaseQueryNode` auf `secretRef`/`CredentialStore`
     umstellen; keine Passwörter im Workflow-JSON.
  3. LLM-Trace default aus, Redaction vor Write, zeitliche Retention, 0600.
  4. Snapshot: `settings.json`/Secret-Dateien ausschließen; optional
     verschlüsseln; default off in Produktion.
- **Tests:** Sentinel-Secret nicht in DB/Log/Snapshot; Credential-Roundtrip;
  Rotation; Snapshot-Ausschluss.
- **Akzeptanz:** Keine Klartext-Secrets an den genannten Stellen; Retention.
- **Risiken/Rollback:** Key-Verlust → KMS/Backup, Fallback-Key, Migration.
  **Aufwand:** M. **Abhängigkeiten:** `D4`, WP-12.

### WP-09 – Workflow-Tool-Permission und Library-Grenze

- **Ziel:** Workflow-Agenten führen nur die Tools aus, die ihre Allowlist
  erlaubt; `QocEngine` ist secure-by-default oder explizit „unsafe embed".
- **Analysebezug:** `P1-F003`, `P1-F004`, `P1-F007`.
- **Warum jetzt:** P1; die Allowlist ist derzeit nur Prompt-Sicht.
- **Module:** `engine` (`QocEngine`, `Step`, `ToolRuntime`),
  `workflow-runner`, Tests.
- **Code-Links:**
  - [DefaultNodeDispatcher.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java):1362 — Snapshot-Filter.
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):1231 — globaler Step.
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):593 — No-Op-Gate.
  - [ToolRuntime.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/runtime/ToolRuntime.java):95 — `snapshot.require`.
- **Umsetzung:**
  1. Workflow-Agenten einen eigenen `Step`/`ToolRuntime` mit gefiltertem
     Snapshot geben; Allowlist im Runtime prüfen.
  2. `QocEngine`-Default: secure-by-default oder explizites
     `UnsafeEmbed`-Opt-in; Doku/Tests.
  3. `responseSchema`-Pfad nicht mit No-Op-Gate; Host-Gate durchreichen.
- **Tests:** Workflow-Agent mit Allowlist `read` kann kein `shell`/`write`;
  Embedder ohne Gate schlägt bewusst fehl/verlangt Opt-in.
- **Akzeptanz:** Allowlist ist Ausführungsgrenze; Library-Verhalten
  dokumentiert.
- **Risiken/Rollback:** Bestehende Workflows mit breiten Tools brechen →
  Allowlist-Migration. **Aufwand:** L. **Abhängigkeiten:** WP-04, WP-12.

### WP-10 – Approval-Durability, ALWAYS, Guardrail-Semantik

- **Ziel:** `ALWAYS`-Approvals wirken über Requests oder sind ehrlich
  deprecatet; Deadlines/Rehydrierung funktionieren; Webhook-Deny/Registry/
  DataPolicy/AskMode sind konsistent.
- **Analysebezug:** `P1-F004`, `P2-F011`, `P2-F012`, `P2-F013`, `P2-F032`.
- **Warum jetzt:** P1; Erwartungsbruch und Guardrail-Umgehung.
- **Module:** `engine` (`PermissionEngine`, `PermissionRules`,
  `ToolRuntime`), `quarkus` (`WebhookPermissionAuthorizer`,
  `ExecutionGuards`), Tests.
- **Code-Links:**
  - [PermissionEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/permission/engine/PermissionEngine.java):240 — `always`.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1070 — leere Approvals.
  - [PendingApprovalSql.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/PendingApprovalSql.java):70 — Deadline.
  - [QuestionSql.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/QuestionSql.java):51 — Token.
  - [WebhookPermissionAuthorizer.java](../../quarkus/src/main/java/de/augmentia/oc/engine/guardrail/WebhookPermissionAuthorizer.java):55 — Deny-Action.
  - [ToolRuntime.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/runtime/ToolRuntime.java):185 — DataPolicy.
- **Umsetzung:**
  1. ApprovalStore im Gate laden; stabile Projekt-ID; `ALWAYS` über mehrere
     Requests testen — oder Feature deprecaten und Doku angleichen.
  2. Deadline in jeder Reply-Query; atomarer Single-Use; Startup-
     Rehydrierung; Expiry-Job.
  3. Webhook-Deny als explizite Deny-Entscheidung; Registry-Mode in allen
     Ausführungsendpunkten; DataPolicy vor Seiteneffekten.
  4. AskMode `DENY` nicht als Read-only dokumentieren; Read-only über
     Deny-Regeln/Snapshot.
- **Tests:** ALWAYS über zwei Requests; abgelaufener Token 404/410;
  Webhook-Deny + `* ALLOW` bleibt denied; Registry-Run blockiert;
  DataPolicy vor Datei-/Mail-Seiteneffekt.
- **Akzeptanz:** Semantik stimmt mit Doku/Code; keine stillen Guardrail-
  Umgehungen.
- **Risiken/Rollback:** Verhaltensänderung Approval → Feature-Flag/Doku.
  **Aufwand:** L. **Abhängigkeiten:** WP-03, WP-07.

### WP-11 – UI-Auth, XSS und Client-Härtung

- **Ziel:** `Runs`/`HITL`/`Observe` nutzen den zentralen Auth-Wrapper;
  Markdown ist XSS-sicher; Tokens/Refresh/TUI sind gehärtet.
- **Analysebezug:** `P1-F011`, `P1-F023`, `P3-F004`.
- **Warum jetzt:** P1; OIDC-UI ist funktional kaputt und XSS kann Tokens
  stehlen.
- **Module:** `reactflow`, `tui`, `cli`, Tests.
- **Code-Links:**
  - [Runs.tsx](../../apps/reactflow/src/pages/Runs.tsx):48 — rohes `fetch`.
  - [Runs.tsx](../../apps/reactflow/src/pages/Runs.tsx):144 — `EventSource` ohne Auth.
  - [HITL.tsx](../../apps/reactflow/src/pages/HITL.tsx):51 — `X-QOC-User`.
  - [markdown.ts](../../apps/reactflow/shared/markdown.ts):12 — Link-Href.
  - [ChatPage.tsx](../../apps/reactflow/src/features/chat/ChatPage.tsx):417 — `dangerouslySetInnerHTML`.
  - [auth.ts](../../apps/reactflow/shared/auth.ts):186 — `apiFetch`.
- **Umsetzung:**
  1. `Runs`/`HITL`/`Observe` auf `apiFetch`/`openSse`; fetch-basiertes SSE
     mit Bearer.
  2. Markdown mit DOMPurify/React-Elementen; URL-Schema-Allowlist; CSP.
  3. Token-Storage härten (Memory/kurzlebig oder HttpOnly-Cookie+BFF);
     zentraler 401-Refresh; CLI-Token nicht via argv; TUI auf Stream-Ende.
- **Tests:** OIDC-E2E Runs/HITL; `javascript:`-Link rendert nicht;
  Component-/Vitest-Tests; Token-Refresh.
- **Akzeptanz:** Keine geroutete Seite ohne Auth-Wrapper; kein DOM-XSS über
  Markdown; Tokens nicht im Klartext-argv.
- **Risiken/Rollback:** UI-Refactor → Feature-Flag, schrittweise Seiten.
  **Aufwand:** M. **Abhängigkeiten:** `D7`, WP-12.

### WP-12 – CI/Coverage/Security-Gates und Negativtests

- **Ziel:** CI deckt Frontend/TUI, E2E, Native, `engine-only`, Coverage und
  die P0/P1-Negativtests ab; Test-Inventar/Portabilität sind korrekt.
- **Analysebezug:** `P3-F001`, `P3-F002`, `P3-F003`, `P3-F010`.
- **Warum jetzt:** P1; ohne dieses Paket sind die P0-Fixes unfalsifizierbar.
- **Module:** CI, `run/`, `pom.xml`, Tests.
- **Code-Links:**
  - [.github/workflows/ci.yml](../../.github/workflows/ci.yml):1 — nur `ci.sh`.
  - [ci.sh](../../run/ci.sh):7 — Maven/Docs/Inventory/Catch.
  - [count-tests.sh](../../run/count-tests.sh):12 — vier Module.
  - [check-no-catch-exception.sh](../../run/check-no-catch-exception.sh):13 — Warning-only.
  - [check-coverage.sh](../../run/check-coverage.sh):4 — 0,78-Ausnahme.
  - [playwright.config.js](../../run/e2e/playwright.config.js):1 — absoluter Pfad.
- **Umsetzung:**
  1. CI-Jobs: `npm run typecheck/test` (reactflow, tui), Playwright,
     `-Pengine-only`, Native `native-core`, JaCoCo-`check` für Quarkus.
  2. Die zehn P0/P1-Negativtests aus Phase 2/3 als Pflichtsuite; Test-
     Inventar um Addons/Utils + Skips erweitern.
  3. Catch-Gate nach Cleanup scharf oder entfernen; Coverage-Wert
     vereinheitlichen; `e2e-security.sh` reparieren/entfernen.
  4. Playwright relativ auflösen; PostgresSupport `disabledWithoutDocker`.
- **Tests:** CI rot bei UI-/OIDC-/Security-Regression; Coverage-Gate;
  `engine-only` grün.
- **Akzeptanz:** P0/P1-Negativtests laufen in CI; Frontend/E2E/Native/
  engine-only sind Gates; Inventar vollständig.
- **Risiken/Rollback:** Längere CI-Laufzeit → Jobs parallel, Nightly für
  Live-Tests. **Aufwand:** L. **Abhängigkeiten:** P0/P1-Pakete.

### WP-13 – Observability

- **Ziel:** Prometheus-Metriken, Histogramme, Alerts und konfigurierbares
  Log-Level.
- **Analysebezug:** `P3-F005`.
- **Module:** `quarkus` (`EngineMetrics`, `AdminResource`), Properties.
- **Code-Links:**
  - [EngineMetrics.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EngineMetrics.java):13 — Prozess-Counter.
  - [AdminResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AdminResource.java):92 — `/api/metrics`.
  - [application.properties](../../quarkus/src/main/resources/application.properties):156 — OTel-Metriken.
- **Umsetzung:** Micrometer-Prometheus-Registry, Counter/Timer/Histogramme,
  Alert-Regeln (ready=false, Claim-Stau, Recovery-Fehler, DB-Fehler),
  Log-Level INFO in Prod, `/q/metrics`.
- **Tests:** Metrik-Endpunkt, Histogramm, Alert-Simulation.
- **Akzeptanz:** Scrape-Endpunkt + Alerts; keine prozesslokalen Blindstellen.
- **Aufwand:** M. **Abhängigkeiten:** WP-12.

### WP-14 – Performance und Kapazität

- **Ziel:** Snapshot, Run-Liste, Message-Historie, Session-Liste und
  LLM-Hilfsaufrufe sind begrenzt/messbar.
- **Analysebezug:** `P3-F006`, `P2-F029`, `P2-F034`.
- **Module:** `quarkus`, `engine`, `workflow-runner`, Tests.
- **Code-Links:**
  - [SnapshotService.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/SnapshotService.java):34 — 2.000/20 MiB.
  - [WorkflowRunJournal.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunJournal.java):184 — N+1/Replay.
  - [SessionMessageResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/SessionMessageResource.java):39 — volle Historie.
  - [AbstractJdbcSessions.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcSessions.java):224 — `select *`.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):536 — `generateText`.
- **Umsetzung:** Snapshot opt-in/inkrementell/asynchron; Run-Projektion/
  inkrementelles Journal; Message-Paging; DB-seitiger Owner-Filter + Limit;
  gemeinsamer LLM-Semaphore/Rate-Limiter; Decision-Model-Timeout/Cache.
- **Tests:** Lasttest 16 parallele Prompts, großer Workspace, lange Sessions;
  p95/Heap/Fehlerrate.
- **Akzeptanz:** Messwerte dokumentiert; keine unbegrenzten Historien;
  `generateText` im Budget.
- **Aufwand:** L. **Abhängigkeiten:** WP-08, WP-13.

### WP-15 – Backup/Restore, Retention, Migration

- **Ziel:** DB-Backup/Restore/PITR, separater Migrationsschritt, entkoppelte
  Purge-Jobs.
- **Analysebezug:** `P3-F008`, `P2-F019`, `P2-F022`.
- **Module:** `quarkus` (`DatabaseMigration`, `RetentionService`), `deploy`,
  `scripts`.
- **Code-Links:**
  - [DatabaseMigration.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/DatabaseMigration.java):34 — Migration beim Start.
  - [RetentionService.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/RetentionService.java):84 — Alles-oder-nichts.
  - [application.properties](../../quarkus/src/main/resources/application.properties):108 — Session-Retention.
- **Umsetzung:** Backup-/Restore-Runbook + automatisierte Snapshots;
  Migrationsjob separat; Purge-Jobs entkoppeln; Audit-Retention
  konfigurierbar (Vorschlag 90 Tage); Restore-Test.
- **Tests:** Restore-Probe; Migration vor/nach; Retention bei 0.
- **Akzeptanz:** Restore einmal erfolgreich; kein Datenverlust bei
  Retention=0; Audit-Retention entschieden.
- **Aufwand:** M. **Abhängigkeiten:** `D9`, WP-07.

### WP-16 – Datenkonsistenz, Event-Modell, Audit

- **Ziel:** Journal/Projektionen sind konsistent oder rebuild-fähig;
  Tool-/Approval-Events sind auditierbar; Tool-Output-Pfad ist eindeutig.
- **Analysebezug:** `P1-F017`, `P2-F024`.
- **Module:** `engine` (`Journal`, `TurnPersistence`, `AuditSql`),
  `quarkus`, Tests.
- **Code-Links:**
  - [AbstractJdbcJournal.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcJournal.java):40 — Transaktion.
  - [TurnPersistence.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/execution/TurnPersistence.java):30 — separate Projektion.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):1607 — Audit-Filter.
  - [StorageFactory.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/StorageFactory.java):171 — FS-Tool-Output.
  - [AuditSql.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AuditSql.java):19 — DB-Delete.
- **Umsetzung:** Projection-Rebuild; Transaktion/Outbox für Journal+
  Projektion; Tool-/Approval-/Permission-Events emittieren; `idle_outcome`
  lesen; ein Tool-Output-Backend oder FS-Sweep; Audit append-only.
- **Tests:** Crash zwischen Append/Projektion; Rebuild; Audit enthält
  Tool/Approval; FS-Sweep.
- **Akzeptanz:** Keine stillen Geschichtsverluste; Audit vollständig.
- **Aufwand:** XL. **Abhängigkeiten:** WP-07, WP-12.

### WP-17 – Ownership relational

- **Ziel:** Workflow-/Agent-Owner als indizierte Spalte mit FK/Constraint;
  DB-seitige Filterung statt O(n)-App-Filter.
- **Analysebezug:** `P1-F012`, `P2-F012`.
- **Module:** `workflow-runner` (Stores/Migrationen), `quarkus`.
- **Code-Links:**
  - [V10__workflow_specification.sql](../../engine/src/main/resources/db/migration/V10__workflow_specification.sql):1 — Owner im JSON.
  - [V11__agent_specification.sql](../../engine/src/main/resources/db/migration/V11__agent_specification.sql):1 — Owner im JSON.
  - [WorkflowResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java):63 — App-Filter.
  - [AgentStoreResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AgentStoreResource.java):201 — Owner-Update.
- **Umsetzung:** Migration Owner-Spalte + Index/FK; Backfill aus JSON;
  DB-seitige Filter; Owner-Übergänge validieren.
- **Tests:** Zwei Nutzer, fremde IDs; DB-Filter; Migration.
- **Akzeptanz:** Ownership relational erzwungen; keine O(n)-Liste.
- **Aufwand:** L. **Abhängigkeiten:** WP-16, Migration.

### WP-18 – Agenten-/Addon-SSOT und Strukturreduktion

- **Ziel:** Eine Agenten-SSOT und ein Addon-Registrierungspfad; `Engine`
  weiter zerlegen; tote Abstraktionen entfernen/verdrahten.
- **Analysebezug:** `P1-F015`, `P1-F019`, `P1-F021`, `P1-F022`, `P1-F024`.
- **Module:** `engine`, `quarkus`, `workflow-runner`.
- **Code-Links:**
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):390 — ServiceLoader.
  - [WebToolContributor.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WebToolContributor.java):20 — CDI/Reflexion.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):925 — `wire`.
  - [StorageConfig.java](../../engine/src/main/java/de/augmentia/oc/engine/core/wiring/StorageConfig.java):13 — Overrides.
  - `qoc-plugin-api`/`QocPlugin`: toter SPI, ohne Konsument oder Provider —
    im Zuge der Umsetzung entfernt.
- **Umsetzung:** Agenten-SSOT definieren; einen Addon-Pfad wählen;
  `Engine` in Services zerlegen; `QocPlugin`/StorageConfig-Overrides
  entfernen oder verdrahten.
- **Tests:** Agenten-Merge; Addon-Registrierung; ArchUnit für Quarkus/
  Workflow-Runner.
- **Akzeptanz:** Eine Quelle, ein Pfad; keine toten Abstraktionen.
- **Aufwand:** XL. **Abhängigkeiten:** WP-17, `D1`.

### WP-19 – Multi-Instance und durable Execution

- **Ziel:** Multi-Instance-Termination, Session-Updates und HITL-Delivery
  sind durable — oder Single-Instance ist explizit erzwungen.
- **Analysebezug:** `P1-F018`, `P2-F026`, `P2-F027`, `P2-F028`, `P2-F033`, `P3-F007`.
- **Module:** `engine` (`Coordinator`, `ClaimLease`), `quarkus`
  (`EventBus`, `WebApprovalSource`, `WebQuestionSource`), `workflow-runner`.
- **Code-Links:**
  - [Coordinator.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/execution/Coordinator.java):84 — kein `finally`.
  - [ClaimLease.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/claim/ClaimLease.java):47 — Renew.
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):960 — anonyme Recovery.
  - [WorkflowRunControl.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunControl.java):13 — prozesslokal.
  - [EventBus.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EventBus.java):17 — in-process.
- **Umsetzung:** `try/finally`; Lease aus Claim-Zeit; Owner/Principal
  rekonstruieren; durable Cancellation-Flag/Lease; EventBus/Question/
  Approval-Wakeups über DB/Queue oder Single-Instance erzwingen.
- **Tests:** Werfender Runner; zwei Instanzen; Terminate/Resume; HITL auf
  anderer Instanz; Crash.
- **Akzeptanz:** Kein Claim-/Active-Leak; Termination cross-instance oder
  Single-Instance dokumentiert/erzwungen.
- **Aufwand:** XL. **Abhängigkeiten:** `D5`, WP-16.

### WP-20 – Output-/SSE-/Budget-Grenzen

- **Ziel:** Prozess-/SSE-/LLM-Ausgaben sind begrenzt; EventBus/SSE haben
  Backpressure; `generateText`/DecisionModel sind budgetiert.
- **Analysebezug:** `P2-F029`, `P2-F032`, `P2-F034`.
- **Module:** `engine` (`JdkProcessRunner`, `ToolRuntime`), `quarkus`
  (`EventBus`, `HttpApi`), `workflow-runner`.
- **Code-Links:**
  - [JdkProcessRunner.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/process/JdkProcessRunner.java):132 — Output-Pump.
  - [EventBus.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EventBus.java):54 — synchron.
  - [HttpApi.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/HttpApi.java):31 — SSE-Replay.
  - [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java):536 — `generateText`.
- **Umsetzung:** Ringpuffer/Byte-Cap; Prozess bei Limit killen; SSE-Queue/
  Backpressure; bounded Replay; gemeinsamer LLM-Semaphore; DecisionModel-
  Timeout/Cache.
- **Tests:** High-Output-Shell; langsamer SSE-Client; `generateText`-Rate.
- **Akzeptanz:** Kein unbegrenztes Wachstum; p95 unter Last dokumentiert.
- **Aufwand:** L. **Abhängigkeiten:** WP-13, WP-14.

### WP-21 – Deployment/HA/SQLite/Native/Supply Chain

- **Ziel:** Deployment-Defaults sind sicher und konsistent; SQLite/Native
  sind dokumentiert; Supply Chain ist gehärtet.
- **Analysebezug:** `P1-F014`, `P1-F016`, `P2-F021`, `P2-F022`, `P3-F009`.
- **Module:** `deploy`, `quarkus/pom.xml`, `start-*.sh`, CI.
- **Code-Links:**
  - [start-host.sh](../../start-host.sh):70 — allow-all/Sandbox aus.
  - [start-secure.sh](../../start-secure.sh):55 — Sandbox aus.
  - [docker-compose.yml](../../deploy/docker-dev/docker-compose.yml):32 — 0.0.0.0/allow-all.
  - [main.tf](../../deploy/aws-ecs-minimal/main.tf):250 — Memory/Recovery aus.
  - [qoc.service](../../deploy/gcp-vm/qoc.service):13 — `-Xmx256m`.
  - [Sqlite.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sqlite/Sqlite.java):132 — FK/WAL.
- **Umsetzung:** Startskripte least-privilege/Sandbox-on; Dev-Compose
  loopback; Memory nur Demo; Ressourcenlimits/Healthcheck; Backup-Hook;
  SQLite-FK pro Connection/Native-Location; Actions SHA-pinnen, Scans/SBOM.
- **Tests:** Compose-/Systemd-Smoke; FK-Cascade; Native+SQLite; Supply-
  Chain-Scan.
- **Akzeptanz:** Keine unsicheren Defaults; SQLite/Native dokumentiert;
  HA- oder Single-Instance-Entscheidung.
- **Aufwand:** L. **Abhängigkeiten:** `D5`, `D8`, WP-19.

### WP-22 – Kleine Korrektheits-/Security-Fixes

- **Ziel:** Die verbleibenden kleinen, aber konkreten Findings schließen.
- **Analysebezug:** `P1-F013`, `P1-F014`, `P1-F020`, `P1-F025`, `P1-F026`,
  `P2-F010`, `P2-F011`, `P2-F014`, `P2-F015`, `P2-F016`, `P2-F023`,
  `P2-F025`, `P2-F030`, `P2-F031`.
- **Module:** `quarkus`, `engine`, `cli`, `reactflow`, `workflow-runner`.
- **Code-Links:**
  - [AdminResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AdminResource.java):118 — Config/Location.
  - [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java):1819 — Prompt-Leak.
  - [application.properties](../../quarkus/src/main/resources/application.properties):29 — Provider scripted.
  - [EmailLimits.java](../../engine-addons/email/src/main/java/de/augmentia/oc/engine/runtime/tool/email/EmailLimits.java):41 — Allowlist.
  - [BasicAuthFilter.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/BasicAuthFilter.java):126 — String.equals.
  - [Admission.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/session/core/Admission.java):64 — `enqueuedSeq`.
- **Umsetzung:**
  1. Config/Location admin-only; Prompt-Text aus Fehlermeldung; Provider
     scripted default false.
  2. Email-Allowlist Prod-Pflicht; Rate-Limit/constant-time auf Capability-
     Endpunkten.
  3. Session-Move auf erlaubte Basis; DataPolicy vor Seiteneffekt; AskMode-
     Doku; FAIL_TURN als Fehler.
  4. Idempotenz-Cache: Failed/Denied nicht cachen; `enqueuedSeq` aus Append;
     `engine.factory.enabled` MP-Config.
  5. Memory-Scope kanonisch; SQLite FK pro Connection; Test-Inventar.
- **Tests:** Jeweils Unit/Integration; Config-Leak; Prompt-Leak; Rate-Limit;
  Session-Move; Idempotenz; Queue-Reihenfolge.
- **Akzeptanz:** Kleine Findings geschlossen; keine Regression.
- **Aufwand:** M. **Abhängigkeiten:** keine.

---

## 6. Quick Wins

Nur echte Quick Wins: Impact hoch/mittel, Aufwand S/M, überschaubares Risiko,
keine spätere Migration blockierend.

| ID | Nutzen | Aufwand | Risiko | Code-Link | Warum sofort machbar |
|---|---|---|---|---|---|
| `QW-01` | MCP-Management default off + Admin | S | niedrig | `McpClientResource.java:104` | Nur Guard/Flag; keine Datenmigration |
| `QW-02` | Security-Keys aus Projekt-Settings ablehnen | S | niedrig | `EngineConfig.java:197` | Reine Validierung; globaler Pfad bleibt |
| `QW-03` | MCP-`sessionMode=reuse` Owner-Check | S | niedrig | `McpServerResource.java:270` | Zentraler Guard; Test mit zwei Nutzern |
| `QW-04` | Inline-Agent `roles:["*"]` für Nicht-Admin deny | S | niedrig | `McpServerResource.java:213` | Konservativvariante; Clip folgt |
| `QW-05` | `securerest` default off | S | niedrig | `SecureRestTool.java:57` | Feature-Flag; Allowlist folgt |
| `QW-06` | LLM-Trace/Snapshot default off + `settings.json` ausschließen | S/M | niedrig | `application.properties:104`; `SnapshotService.java:106` | Default/Exclude; keine Migration |
| `QW-07` | `/api/config`/`/api/location` admin-only | S | niedrig | `AdminResource.java:118` | Rollencheck; Response bleibt |
| `QW-08` | `engine.provider.scripted` default false | S | niedrig | `application.properties:29` | Ein Default; `start.sh` setzt bereits false |
| `QW-09` | `Runs`/`HITL` auf `apiFetch`/`openSse` | S/M | mittel | `Runs.tsx:48`; `HITL.tsx:51` | Zentraler Wrapper existiert |
| `QW-10` | Test-Inventar/Playwright/E2E-Skript reparieren | S | niedrig | `count-tests.sh:12`; `playwright.config.js:1` | Skript-/Pfadänderung |

**Nicht als Quick Win geführt:** Credential-Verschlüsselung (Migration/KMS),
Session-Delete-Kaskade (mehrere Ports), Workflow-Capability-Modell,
Multi-Instance, UI-XSS-Sanitizer + CSP (M, aber Test-/Regressionsaufwand).
Diese sind Arbeitspakete, keine verkleideten Großprojekte.

---

## 7. Abhängigkeitsgraph

### 7.1 Ketten

```text
WP-01 → WP-04 → WP-06 → WP-09 → WP-16 → WP-19
WP-02 → WP-10
WP-03 → WP-10
WP-05 → WP-17
WP-07 → WP-15
WP-08 → WP-14
WP-12 → WP-13 → WP-14 → WP-20
WP-16 → WP-17 → WP-18
WP-19 → WP-21
```

### 7.2 Kritischer Pfad

`WP-01 → WP-04 → WP-06 → WP-09 → WP-16 → WP-19 → WP-21`

Begründung: MCP/Workflow/Egress sind die akuten Host-Grenzen; WP-09 macht die
Workflow-Tool-Grenze zur Ausführungsgrenze; WP-16/WP-19 sind die
Voraussetzungen für belastbaren Multi-Instance-Betrieb; WP-21 schließt
Deployment/HA ab.

### 7.3 Parallele Ströme

- **Security-Stop:** WP-01, WP-02, WP-03, WP-05, WP-07, WP-08 können nach
  dem Default-off-Quick-Win parallel laufen.
- **Client/Test:** WP-11 und WP-12 laufen parallel zu P0, solange die
  Negativtests die P0-Pakete nicht blockieren.
- **Betrieb:** WP-13, WP-14, WP-15 nach WP-12/WP-08.
- **Struktur:** WP-17, WP-18, WP-20, WP-21 nach WP-16/WP-19.
- **Nicht parallel:** WP-19 und WP-21 nur nach der Betriebsentscheidung `D5`;
  WP-18 erst nach WP-17 (Ownership) und `D1`.

---

## 8. Test- und Abnahmestrategie

### 8.1 Testpyramide und Gates

| Ebene | Umfang | Gate |
|---|---|---|
| Unit | Permission-Regeln, Mapping, Parser, Config-Validierung, Sanitizer | `mvn test`; neue Tests pro WP |
| Integration | Quarkus-Ressourcen, DB-Adapter, Approval/Question, Snapshot | `mvn verify`; Testcontainers |
| Contract | Store-Ports gegen Memory/SQLite/Postgres; API-Verträge | `*Contract.java`; Docker-Skip |
| E2E | OIDC, Runs/HITL, Workflow, Streaming | Playwright + gestartete Instanz |
| Security/Negativ | MCP-Add, Workspace-Auth, Session-Reuse, Inline-Agent, `securerest`, Workflow-Command, Memory-Purge, Session-Delete, Snapshot/LLM-Secret, XSS | Pflichtsuite in CI |
| Coverage | Engine ≥ 0,80; Quarkus Zielwert (Start 40 %, Ziel 60 %); neue Packages ≥ 80 % | JaCoCo-`check` |
| ArchUnit | Engine-Regeln; neue Regeln für Quarkus/Workflow-Runner | `mvn verify` |

### 8.2 Neue Tests pro Arbeitspaket (Mindestumfang)

- **WP-01:** MCP-Add als anon/non-admin/admin; local command; remote SSRF;
  Persistenz/Restart; Feature-Flag.
- **WP-02:** Workspace-Settings mit `mode=none`/Passwort/Proxy; OIDC-Request;
  globale Config gewinnt.
- **WP-03:** Mapping aller `EngineResult`-Varianten; Pause/Resume-E2E;
  Failed/Cancelled; Approval-ID.
- **WP-04:** Workflow-Command als Nicht-Admin; absoluter `workspace_path`;
  JDBC-Allowlist; Sandbox-Marker.
- **WP-05:** Fremde Session-ID; `roles:["*"]`; Agent-Store-Overwrite; Agent A
  liest `user-ws/B`.
- **WP-06:** `securerest`-Header-Assertion; `webfetch` numerische IP/DNS;
  Remote-MCP.
- **WP-07:** Session mit Tool-Output/Snapshot/Approval/Question/HumanTask
  löschen; fremder Memory-Purge.
- **WP-08:** Credential-Roundtrip/Encryption; Sentinel in Log/Snapshot;
  Workflow-`secretRef`.
- **WP-09:** Workflow-Allowlist `read` vs. `shell`/`write`; Embedder ohne Gate.
- **WP-10:** ALWAYS über zwei Requests; Deadline 404/410; Webhook-Deny;
  Registry-Mode; DataPolicy vor Seiteneffekt.
- **WP-11:** OIDC-E2E Runs/HITL; `javascript:`-Link; 401-Refresh; TUI-Stream.
- **WP-12:** CI-Gate-Selbsttest; Coverage; Inventar; Playwright/Docker-Skip.
- **WP-13:** Metrik-Endpunkt/Histogramm/Alert.
- **WP-14:** Lasttest 16 Prompts, großer Workspace, lange Session.
- **WP-15:** Restore; Migration; Retention=0.
- **WP-16:** Crash Append/Projektion; Rebuild; Audit.
- **WP-17:** Owner-Migration; DB-Filter.
- **WP-18:** Agenten-SSOT; Addon-Registrierung; ArchUnit.
- **WP-19:** Werfender Runner; zwei Instanzen; Terminate/Resume; HITL.
- **WP-20:** High-Output-Shell; langsamer SSE-Client; LLM-Rate.
- **WP-21:** Compose/Systemd/Native/SQLite/Supply-Chain.
- **WP-22:** Config-Leak, Prompt-Leak, Rate-Limit, Session-Move, Idempotenz,
  Queue-Reihenfolge.

### 8.3 Bestehende Tests, die angepasst werden müssen

- `EngineConfigTest` (Workspace-Security-Keys).
- `PermissionEngineTest`/`PermissionRulesTest` (ALWAYS/Deadline/AskMode).
- `ToolRuntimeTest` (DataPolicy/Idempotenz).
- `WorkflowApiTest`/`WorkflowOwnershipTest` (Command/Owner).
- `SessionIsolationTest` (MCP/Agent-Tools).
- `AuthTest`/`TrustedProxySpoofTest` (Workspace-Settings).
- `SnapshotServiceTest`/`RetentionServiceTest` (Secrets/Delete).
- `EventBusTest`/`StreamingE2ETest` (SSE/Auth).
- `EditorPage`/`Runs`/`HITL`-Tests (neu).

### 8.4 Coverage-/ArchUnit-/Contract-Auswirkungen

- **Coverage:** Engine-Gate 0,80 bleibt; Quarkus-/Workflow-Runner-Gate wird
  neu eingeführt (Startwert realistisch, neue Pakete ≥ 80 %).
- **ArchUnit:** Engine-Regeln bleiben; neue Regeln für Quarkus
  (HTTP→Adapter, keine Zyklen) und Workflow-Runner (keine direkten
  Host-Zugriffe außerhalb der Node-Capability).
- **Contract:** Store-Verträge bleiben; neue Tests für gelöschte Sessions,
  Ownership und Approval-/Question-Deadlines.

### 8.5 Definition of Done pro Arbeitspaket

1. Code + Tests + Doku (inkl. `docs/meta/TEST-INVENTORY.md`, falls Tests
   geändert).
2. `mvn verify` grün; neue Negativtests laufen.
3. Keine neuen P0/P1-Findings; bestehende P0/P1-Tests grün.
4. Rollback beschrieben und geprobt (bei Migration/Feature-Flag).
5. Code-Links und Finding-IDs im PR nachvollziehbar.
6. Keine Secrets/API-Keys in Commits.

---

## 9. Risiken und offene Entscheidungen

### 9.1 Technische Risiken

- **Feature-Flag-Drift:** Default-off-Flags können später wieder aktiviert
  werden; Startup-Warnung/Audit nötig.
- **Migrationen:** Credential-Verschlüsselung, Owner-Spalten, Event-Rebuild
  sind migrationskritisch; Backup/Rollback vorher.
- **Doppel-Wiring:** Addon-/Agenten-SSOT kann Tool-Sets verändern; Tests.
- **Multi-Instance:** Durable Termination/EventBus ist ein größerer Umbau;
  ohne `D5` nicht starten.
- **Performance:** Snapshot-/Run-List-Änderungen können Revert/History
  brechen; Feature-Flag + Tests.

### 9.2 Betriebsrisiken

- **Default-off bricht bestehende Setups:** MCP/Workspace-Settings/UI-Seiten;
  Migrationshinweise, Opt-in, Release Notes.
- **CI-Laufzeit:** Zusätzliche Jobs können den 45-min-Timeout sprengen;
  parallelisieren, Nightly für Live-Tests.
- **Backup/Restore:** Ohne PITR ist jede Migration ein Risiko; WP-15 vor
  WP-08/WP-17.
- **HA-Versprechen:** ECS Memory/`desired_count=1` ist keine HA; nicht
  bewerben, bevor WP-19/WP-21 stehen.

### 9.3 Produkt-/Architekturentscheidungen

| ID | Entscheidung | Optionen | Empfehlung |
|---|---|---|---|
| `D1` | MCP-Management behalten? | Admin-only + Allowlist / entfernen / Default-off | Admin-only + Allowlist; Default-off |
| `D2` | Workspace-Security-Keys behalten? | verbieten / global admin / opt-in | verbieten; global admin |
| `D3` | Workflow-Authoring-Trust | Admin-only / Capability-Modell / Self-Service | Admin-only starten, Capability später |
| `D4` | Secret-Management | KMS / App-Encryption / SecretRef | KMS oder App-Encryption + SecretRef |
| `D5` | Single- vs. Multi-Instance | Single-Instance / HA | Single-Instance dokumentieren; HA später |
| `D6` | Audit-Retention | 7 / 30 / 90 Tage | 90 Tage für Rechteentscheidungen |
| `D7` | OIDC-UI unterstützt? | ja / nein | ja; WP-11 |
| `D8` | SQLite/Native | Dev-only / Production / Native | Dev-only; Native separat prüfen |
| `D9` | Backup/PITR | extern / App-Skript / beides | extern + Runbook |
| `D10` | Coverage-Ziel Quarkus | 40 / 60 / 80 % | Start 40 %, Ziel 60 %, neue Pakete 80 % |

### 9.4 Benötigte Freigaben

- Security-Review für WP-01–WP-08, WP-11, WP-12.
- Datenschutz/DSGVO für WP-07/WP-08/WP-15.
- Betrieb für WP-15/WP-19/WP-21 (Backup/HA/Deployment).
- Produkt für `D1`–`D3`, `D7`, `D8`.
- Architektur für WP-18 (SSOT/Struktur).

### 9.5 Vor Umsetzung zu prüfende Annahmen

- Ist die Installation exponiert/multi-user? (`A1`)
- Existiert ein admin-Rollenmodell in allen Auth-Modi? (`A2`)
- Sind Breaking Changes an MCP/Workspace-Settings erlaubt? (`A3`, `D1/D2`)
- Gibt es KMS/Secret-Manager? (`A4`, `D4`)
- Ist Multi-Instance ein Ziel? (`A6`, `D5`)
- Ist OIDC-UI unterstützt? (`A7`, `D7`)
- Sind Docker/Testcontainers im CI verfügbar? (`A8`)
- Ist Workflow-Authoring privilegiert? (`A9`, `D3`)

---

## 10. Code-Link-Anhang

Alle Links sind relativ zu `docs/reference/analysis/`; Zeilennummern sind Text, keine
geratenen Anker.

### 10.1 `quarkus` – HTTP, Security, Wiring

| Datei | Zeile | Symbol | Arbeitspaket |
|---|---:|---|---|
| [McpClientResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpClientResource.java) | 104 | `addServer` | WP-01 |
| [McpServerResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpServerResource.java) | 213 | `qoc_run_agent_with_config` | WP-05 |
| [McpServerResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/McpServerResource.java) | 270 | `sessionMode=reuse` | WP-05 |
| [AgentStoreResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AgentStoreResource.java) | 74 | `create` | WP-05 |
| [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java) | 1044 | `FileAccess` global | WP-05 |
| [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java) | 1070 | PermissionCheck leer | WP-10 |
| [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java) | 1460 | `deleteSession` | WP-07 |
| [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java) | 2006 | `resume`/`pausedPrompts` | WP-03 |
| [Engine.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java) | 2317 | Finish-Mapping | WP-03 |
| [EngineConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EngineConfig.java) | 197 | Settings-Merge | WP-02 |
| [SecurityConfig.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/security/SecurityConfig.java) | 32 | `mode` | WP-02 |
| [BasicAuthFilter.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/BasicAuthFilter.java) | 79 | `localAdmin` | WP-02 |
| [WorkflowResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java) | 83 | Create ohne Guard | WP-04 |
| [WorkflowResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java) | 375 | Run ohne Guard | WP-04 |
| [AdminResource.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/AdminResource.java) | 118 | `/config` | WP-22 |
| [SnapshotService.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/SnapshotService.java) | 106 | Workspace-Walk | WP-08 |
| [RetentionService.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/RetentionService.java) | 84 | Alles-oder-nichts | WP-15 |
| [EngineMetrics.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EngineMetrics.java) | 13 | Counter | WP-13 |
| [EventBus.java](../../quarkus/src/main/java/de/augmentia/oc/engine/http/EventBus.java) | 17 | In-Process | WP-19 |

### 10.2 `engine` – Core, Runtime, Adapter

| Datei | Zeile | Symbol | Arbeitspaket |
|---|---:|---|---|
| [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java) | 593 | No-Op-Gate | WP-09 |
| [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java) | 960 | anonyme Recovery | WP-19 |
| [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java) | 1231 | globaler Step | WP-09 |
| [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java) | 1484 | `EngineResult.Paused` | WP-03 |
| [QocEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/QocEngine.java) | 1819 | Prompt-Leak | WP-22 |
| [PermissionEngine.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/permission/engine/PermissionEngine.java) | 240 | `always` | WP-10 |
| [ToolRuntime.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/runtime/ToolRuntime.java) | 95 | `snapshot.require` | WP-09 |
| [ToolRuntime.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/tool/runtime/ToolRuntime.java) | 185 | DataPolicy | WP-10 |
| [Coordinator.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/execution/Coordinator.java) | 84 | kein `finally` | WP-19 |
| [ClaimLease.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/claim/ClaimLease.java) | 47 | Renew | WP-19 |
| [TurnPersistence.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/execution/TurnPersistence.java) | 30 | Projektion | WP-16 |
| [Admission.java](../../engine/src/main/java/de/augmentia/oc/engine/runtime/session/core/Admission.java) | 64 | `enqueuedSeq` | WP-22 |
| [AbstractJdbcCredentials.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcCredentials.java) | 68 | Secret | WP-08 |
| [AbstractJdbcJournal.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcJournal.java) | 40 | Transaktion | WP-16 |
| [AbstractJdbcJournal.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcJournal.java) | 138 | Undecodable | WP-16 |
| [AbstractJdbcSessions.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcSessions.java) | 103 | `delete` | WP-07 |
| [AbstractJdbcSessions.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/AbstractJdbcSessions.java) | 224 | `select *` | WP-14 |
| [PendingApprovalSql.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/PendingApprovalSql.java) | 70 | Deadline | WP-10 |
| [QuestionSql.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sql/QuestionSql.java) | 51 | Token | WP-10 |
| [Sqlite.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/sqlite/Sqlite.java) | 132 | FK/WAL | WP-21 |
| [JdkProcessRunner.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/process/JdkProcessRunner.java) | 132 | Output-Pump | WP-20 |
| [RotatingLlmTrace.java](../../engine/src/main/java/de/augmentia/oc/engine/adapter/logging/RotatingLlmTrace.java) | 58 | Full-Body | WP-08 |

### 10.3 `workflow-runner`, Addons, Clients

| Datei | Zeile | Symbol | Arbeitspaket |
|---|---:|---|---|
| [GateCompileAndUnit.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateCompileAndUnit.java) | 31 | Command | WP-04 |
| [ProcessRunner.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/ProcessRunner.java) | 37 | `sh -c` | WP-04 |
| [GateOptions.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateOptions.java) | 198 | absolute Pfade | WP-04 |
| [DatabaseQueryNode.java](../../workflow-runner-utils/src/main/java/de/augmentia/qoc/workflowrunner/utils/DatabaseQueryNode.java) | 19 | JDBC-Config | WP-04 |
| [DefaultNodeDispatcher.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java) | 1362 | Snapshot-Filter | WP-09 |
| [WorkflowRunControl.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunControl.java) | 13 | prozesslokal | WP-19 |
| [WorkflowRunJournal.java](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowRunJournal.java) | 184 | N+1/Replay | WP-14 |
| [SecureRestTool.java](../../engine-addons/web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/SecureRestTool.java) | 57 | Token | WP-06 |
| [UrlSafety.java](../../engine-addons/web/src/main/java/de/augmentia/oc/engine/runtime/tool/web/UrlSafety.java) | 17 | Blocklist | WP-06 |
| [EmailLimits.java](../../engine-addons/email/src/main/java/de/augmentia/oc/engine/runtime/tool/email/EmailLimits.java) | 41 | Allowlist | WP-22 |
| [Runs.tsx](../../apps/reactflow/src/pages/Runs.tsx) | 48 | rohes `fetch` | WP-11 |
| [HITL.tsx](../../apps/reactflow/src/pages/HITL.tsx) | 51 | `X-QOC-User` | WP-11 |
| [markdown.ts](../../apps/reactflow/shared/markdown.ts) | 12 | Link-Href | WP-11 |
| [ChatPage.tsx](../../apps/reactflow/src/features/chat/ChatPage.tsx) | 417 | `dangerouslySetInnerHTML` | WP-11 |
| [QocClient.java](../../cli/src/main/java/de/augmentia/qoc/cli/client/QocClient.java) | 48 | Bearer | WP-11 |

### 10.4 Tests, CI, Deployment

| Datei | Zeile | Zweck | Arbeitspaket |
|---|---:|---|---|
| [.github/workflows/ci.yml](../../.github/workflows/ci.yml) | 1 | CI-Gate | WP-12 |
| [ci.sh](../../run/ci.sh) | 7 | Maven/Docs/Inventory | WP-12 |
| [count-tests.sh](../../run/count-tests.sh) | 12 | vier Module | WP-12 |
| [check-no-catch-exception.sh](../../run/check-no-catch-exception.sh) | 13 | Warning-only | WP-12 |
| [check-coverage.sh](../../run/check-coverage.sh) | 4 | 0,78-Ausnahme | WP-12 |
| [playwright.config.js](../../run/e2e/playwright.config.js) | 1 | absoluter Pfad | WP-12 |
| [PostgresSupport.java](../../engine/src/test/java/de/augmentia/oc/engine/contract/PostgresSupport.java) | 18 | Docker | WP-12 |
| [start-host.sh](../../start-host.sh) | 70 | allow-all/Sandbox | WP-21 |
| [start-secure.sh](../../start-secure.sh) | 55 | Sandbox aus | WP-21 |
| [docker-compose.yml](../../deploy/docker-dev/docker-compose.yml) | 32 | 0.0.0.0 | WP-21 |
| [main.tf](../../deploy/aws-ecs-minimal/main.tf) | 250 | Memory/Recovery | WP-21 |
| [qoc.service](../../deploy/gcp-vm/qoc.service) | 13 | `-Xmx256m` | WP-21 |

---

## 11. Abschluss

**Plan vollständig für die konsolidierten Phase-1/2/3-Findings.** Offen sind
die Produkt-/Architekturentscheidungen `D1`–`D10`, insbesondere `D1`
(MCP-Management), `D2` (Workspace-Security-Keys) und `D5` (Single- vs.
Multi-Instance). Diese Entscheidungen blockieren keine Default-off-Quick-Wins,
aber die vollständige Produktlösung.

**Empfohlener erster Sprint (2 Wochen):**

1. `QW-01` MCP-Endpoint default off + Admin (WP-01).
2. `QW-02` Security-Keys aus Projekt-Settings ablehnen (WP-02).
3. `QW-03`/`QW-04` MCP-Session-Ownership + Inline-Agent-Clip (WP-05).
4. `QW-05` `securerest` default off (WP-06).
5. `WP-03` Approval-State/Result-Mapping + E2E-Negativtest.
6. Die zugehörigen Negativtests aus WP-12 als Pflichtsuite anlegen.

**Empfohlener erster PR-Zuschnitt:** Ein PR pro Trust Boundary, nicht ein
Sammel-PR:

- PR 1: MCP-Management (WP-01/QW-01) + Tests.
- PR 2: Workspace-Security-Settings (WP-02/QW-02) + Tests.
- PR 3: Approval/Result-Mapping (WP-03) + Tests.
- PR 4: Agent-Autorisierung/Mandantentrennung (WP-05/QW-03/QW-04) + Tests.
- PR 5: Egress/Token (WP-06/QW-05) + Tests.

Jeder PR muss `mvn verify`, die neuen Negativtests und das Test-Inventar
aktualisieren; Rollback ist im PR zu beschreiben.
