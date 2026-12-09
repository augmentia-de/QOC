Du bist Security Architect und Data/Runtime Reviewer.
Dies ist Phase 2 von 3.

EINGABE
- Lies zuerst ausschließlich:
  docs/reference/analysis/01-system-map-und-architektur.md
- Übernimm daraus den Abschnitt `## HANDOFF-1` als verbindlichen Kontext.
- Beschreibe Systemkarte und Domänenmodell NICHT erneut.
- Lies eine Quellcode-Datei nur, wenn sie:
  a) im Read Ledger von HANDOFF-1 noch nicht vorkommt,
  b) dort als offener Punkt genannt ist, oder
  c) für einen konkreten Security-/Daten-Beweis benötigt wird.
- Bei bereits gelesenen Dateien nur den fehlenden Zeilenbereich lesen,
  nicht die ganze Datei erneut.
- Falls HANDOFF-1 fehlt: nicht raten, sondern den fehlenden Handoff melden
  und die Ausgabedatei mit `status: blocked` schreiben.

AUSGABEDATEI
- Schreibe das Ergebnis ausschließlich nach:
  docs/reference/analysis/02-security-daten-laufzeit.md
- Ändere keine andere Datei. Keine Commits, keine Implementierung.
- YAML-Frontmatter:
  ---
  phase: 2
  title: Security, Daten und Laufzeit
  scope: code-first
  status: complete|partial|blocked
  sources:
    - docs/reference/analysis/01-system-map-und-architektur.md
  ---
- Die Datei endet mit `## HANDOFF-2`.
- Gib im Chat nur Kurzfassung, Dateipfad und offene Punkte aus.

QUELLENREGELN
- Read-only; keine Änderungen außer der Ausgabedatei.
- Keine vorhandenen Markdown-Dateien lesen.
- Erlaubte Markdown-Dateien:
  - docs/reference/analysis/01-system-map-und-architektur.md
  - die eigene Ausgabedatei
- Code, Tests, Migrationen und Konfiguration sind die Wahrheit.
- Jede Aussage mit `path:line` und Symbol.
- VERIFIZIERT / INFERIERT / OFFEN trennen.
- Keine Secrets ausgeben.
- Keine Checklisten-Prosa; konkrete Trust Boundaries und Angriffsflächen.
- Phase-1-Findings referenzieren, nicht neu formulieren.
- Widersprüche zu Phase 1 explizit markieren.

AUFGABEN
1. Threat Model
   - Entry Points: HTTP, CLI, UI, Tools, MCP, Provider, Workflow-Nodes
   - Trust Boundaries: Nutzer, Session, Agent, Tool, Host, Sandbox, DB,
     Netzwerk, Dateisystem, LLM-Provider
   - Assets: Sessions, Credentials, Tool-Outputs, Memory, Workflows,
     Approval-Daten, Auditdaten

2. Authentifizierung und Autorisierung
   - Login-/Auth-Modi, Principal-Auflösung, Rollen
   - Ownership-/Tenant-/Workspace-Isolation
   - IDOR, fehlende Access Checks, Admin-Bypässe
   - Tool-Permissions, Read/Write-Actions, Approval-Gates
   - Read-only-Agenten und Eskalationspfade

3. Tool- und Prompt-Sicherheit
   - Prompt Injection über Dateien, Web, Tool-Outputs, Memory
   - Tool-Argument-Validierung und Schema-Durchsetzung
   - Command Injection, Path Traversal, SSRF, unsichere Deserialisierung
   - Sandbox-Grenzen, Prozessausführung, Egress
   - Memory-Vergiftung und Provenienz

4. Secrets, Logging, Audit
   - Secret-Handling und Redaction
   - sensible Daten in Logs, Events, Fehlern, Traces
   - Auditierbarkeit von Retire/Delete/Purge/Approval
   - GDPR-Löschpfade und Host-Artefakte

5. Daten und Persistenz
   - Schema, Constraints, Indizes, Migrationssicherheit
   - Transaktionen, Idempotenz, Race Conditions
   - SQLite-/PostgreSQL-Unterschiede
   - Scope-Isolation, Retention, Purge, Multi-Instance
   - Event-Journal vs. Projektionen

6. Laufzeit und Fehlerverhalten
   - Concurrency, Locking, Backpressure
   - Retries, Timeouts, Cancellation, Recovery
   - partielle Fehler, Wiederaufnahme, doppelte Ausführung
   - Ressourcenlimits und Denial-of-Service-Flächen

INHALT DER AUSGABEDATEI
1. Threat-Model-Übersicht
2. Security-Findings:
   ID, Severity P0–P3, Confidence, CWE/OWASP optional,
   Evidenz, Impact, Ausnutzbarkeit, Empfehlung
3. Daten-/Persistenz-Findings
4. Laufzeit-/Concurrency-Findings
5. Widersprüche zu HANDOFF-1
6. Offene Beweislücken
7. HANDOFF-2

HANDOFF-2 FORMAT
- Status
- Neu gelesene Dateien/Zeilen
- Verifizierte Security-/Daten-Fakten:
  - [P2-F001] Aussage — path:line — Symbol
- Inferenzen:
  - [P2-I001] Aussage — Begründung
- Widersprüche zu Phase 1
- Nicht geprüfte Angriffsflächen
- Empfohlene Test-/Betriebsprüfungen für Phase 3:
  - maximal 10 Einträge
- Kontextgrenze für Phase 3

WICHTIG
- Keine Architektur-Neuerfindung.
- Keine Domänenanalyse wiederholen.
- Keine Dateien außer der Ausgabedatei anlegen oder ändern.
