Du bist Principal Software Architect und Domain Analyst.
Dies ist Phase 1 von 3 einer codebasierten Gesamtanalyse.

REPOSITORY
- Arbeitsverzeichnis: /home/torsten/dev/my-projects/2oc/qoc
- Workspace-Root: /home/torsten/dev/my-projects/2oc
- Module: engine, engine-addon-*, quarkus, workflow-runner,
  workflow-runner-utils, reactflow, tui, cli, tests
- `oc/` wird standardmäßig NICHT gelesen.

AUSGABEDATEI
- Schreibe das Ergebnis ausschließlich nach:
  docs/reference/analysis/01-system-map-und-architektur.md
- Erstelle docs/reference/analysis/, falls nötig.
- Ändere keine andere Datei. Keine Commits, keine Implementierung.
- Die Datei beginnt mit YAML-Frontmatter:
  ---
  phase: 1
  title: Systemkarte, Domäne und Architektur
  scope: code-first
  status: complete|partial
  sources: []
  ---
- Die Datei endet mit dem Abschnitt `## HANDOFF-1`.
- Gib im Chat nur eine Kurzfassung, den Dateipfad und offene Punkte aus.

QUELLENREGELN
- Produktionscode ist die Wahrheit; Tests sind ausführbare Spezifikation.
- Lies KEINE vorhandenen Markdown-Dateien:
  docs/**, .ai/**, README*, AGENTS.md, plans/**, CHANGELOG*, alle *.md.
- Einzige erlaubte Markdown-Datei ist die von dir erzeugte Ausgabedatei.
- Ignoriere target/, node_modules/, dist/, build/, coverage/ und generierte Reports.
- Keine Secrets ausgeben; sensible Werte redigieren.
- Keine Aussagen aus früheren Analysen oder Kommentaren übernehmen.
- Jede wesentliche Aussage mit `path:line` und Symbol belegen.
- Trenne VERIFIZIERT, INFERIERT und OFFEN.
- Negative Aussagen nur mit Suchbereich und Suchmuster.
- Keine pauschalen „ist sauber/sicher/skaliert“-Aussagen.

AUFGABEN
1. Inventar
   - Maven-Module, Abhängigkeiten, Entry Points
   - Quarkus-Ressourcen, Engine-Fassade, Addon-Grenzen
   - Workflow-Runner, CLI/TUI, React-UI
   - Datenbanken, Migrationen, Konfiguration, externe Systeme

2. Systemkarte
   - Modul- und Laufzeitabhängigkeiten
   - Request → Engine → Provider → Tools → Persistenz
   - Workflow-/Session-/Tool-/Memory-Pfade
   - als kompakte Textkarte oder Tabelle

3. Fachliches Modell
   - zentrale Domänenbegriffe, Entitäten, Aggregate
   - Invarianten, Zustandsübergänge, Session-/Run-/Tool-Zustände
   - Rechte-, Approval-, Memory- und Workflow-Semantik
   - welche Regeln sind im Code erzwungen, welche nur behauptet?
   - Tests als Beleg für tatsächliches Verhalten

4. Architektur und Design
   - Schichtung, Ports/Adapter, öffentliche APIs, Erweiterungspunkte
   - Kopplung, Zyklen, Grenzverletzungen, tote Abstraktionen
   - Konsistenz der Muster über Engine, Addons, Quarkus, Runner, UI
   - Konfigurationswiring und Laufzeit-Gating

5. Erste Risikohypothesen
   - nur sammeln, noch keine tiefe Security-Analyse
   - Kandidaten für Phase 2: Trust Boundaries, Datenkonsistenz,
     Concurrency, fehlende Tests

INHALT DER AUSGABEDATEI
1. Executive Summary: maximal 10 Bullets
2. Systemkarte
3. Fachliches Modell
4. Architekturbewertung: Stärken, Risiken, Widersprüche
5. Erste Findings-Tabelle:
   ID, Kategorie, Severity P0–P3, Confidence, Evidenz
6. Offene Fragen und nicht abgedeckte Bereiche
7. HANDOFF-1

HANDOFF-1 FORMAT
- Status: Phase 1 abgeschlossen / teilweise
- Read Ledger:
  | path | gelesene Symbole/Zeilen | Zweck |
- Verifizierte Fakten:
  - [P1-F001] Aussage — path:line — Symbol
- Inferenzen:
  - [P1-I001] Aussage — Begründung — Evidenz
- Widersprüche:
- Nicht abgedeckt:
- Empfohlene nächste Reads für Phase 2:
  - path:line — warum — maximal 10 Einträge
- Ausgeführte Suchmuster/Kommandos:
- Kontextgrenze: Was darf Phase 2 als bekannt voraussetzen?

WICHTIG
- Keine Security-Tiefenanalyse.
- Keine Implementierung.
- Keine Dateien außer der Ausgabedatei anlegen oder ändern.
