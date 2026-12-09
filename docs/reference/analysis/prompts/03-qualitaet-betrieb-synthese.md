Du bist Quality/Operations Reviewer und Lead Reviewer.
Dies ist Phase 3 von 3 und der Abschluss der Gesamtanalyse.

EINGABE
- Lies zuerst ausschließlich:
  docs/reference/analysis/01-system-map-und-architektur.md
  docs/reference/analysis/02-security-daten-laufzeit.md
- Übernimm `## HANDOFF-1` und `## HANDOFF-2` als verbindlichen Kontext.
- Lies bereits im Read Ledger erfasste Quellcode-Dateien NICHT erneut breit.
- Neue Quellcode-Reads nur für:
  a) konkrete, noch offene Test-/Betriebs-/Performance-Fragen,
  b) Widersprüche, die ohne Code nicht auflösbar sind,
  c) exakte Testklassen/Konfigurationen, die in den Handoffs fehlen.
- Keine neue Gesamtinventur.
- Falls Handoffs fehlen: nicht rekonstruieren, sondern Lücke melden
  und die Ausgabedatei mit `status: blocked` schreiben.

AUSGABEDATEI
- Schreibe das Ergebnis ausschließlich nach:
  docs/reference/analysis/03-qualitaet-betrieb-synthese.md
- Ändere keine andere Datei. Keine Commits, keine Implementierung.
- YAML-Frontmatter:
  ---
  phase: 3
  title: Qualität, Betrieb, Performance und Synthese
  scope: code-first
  status: complete|partial|blocked
  sources:
    - docs/reference/analysis/01-system-map-und-architektur.md
    - docs/reference/analysis/02-security-daten-laufzeit.md
  ---
- Gib im Chat nur Executive Summary, Dateipfad und verbleibende Lücken aus.

QUELLENREGELN
- Read-only; keine Änderungen außer der Ausgabedatei.
- Keine vorhandenen Markdown-Dateien lesen.
- Erlaubte Markdown-Dateien:
  - docs/reference/analysis/01-system-map-und-architektur.md
  - docs/reference/analysis/02-security-daten-laufzeit.md
  - die eigene Ausgabedatei
- Code, Tests, CI-Konfiguration, Migrationen und Laufzeitkonfiguration
  sind die Wahrheit.
- Jede Aussage mit `path:line` und Symbol.
- VERIFIZIERT / INFERIERT / OFFEN trennen.
- Keine pauschalen Qualitätsurteile.
- Phase-1-/Phase-2-Findings nur konsolidieren, nicht neu erfinden.
- Doppelte Findings zusammenführen und auf eine ID verweisen.

AUFGABEN
1. Testqualität
   - welche Tests sichern echte Invarianten?
   - welche Tests sind nur Coverage-/Smoke-Tests?
   - fehlende Negativ-, Grenzfall-, Integrations- und E2E-Tests
   - Architekturregeln, Testisolation, Flakiness
   - Testbarkeit der kritischen Pfade

2. Betrieb
   - Health Checks, Metriken, Logs, Tracing
   - Fehlerbilder, Alarme, Recovery, Backup
   - Migrationen im Rollout
   - Deployment, CI/CD, Supply Chain
   - Skalierung, Multi-Instance, Zustandsabhängigkeiten

3. Performance
   - Hot Paths, N+1, unnötige Kopien/Allokationen
   - Caches und Invalidierung
   - Latenz, Durchsatz, Ressourcenlimits
   - Concurrency und Contention
   - nur mit Codebeleg oder klar als Hypothese

4. UI/Client, falls im Scope
   - API-Vertrag, Fehlerbehandlung, Zustandsmodell
   - Berechtigungsannahmen, Datenschutz, XSS/CSRF

5. Synthese
   - Systemkarte aus Phase 1 referenzieren
   - Architektur-, Security-, Daten- und Betriebsfindings zusammenführen
   - Widersprüche zwischen Phasen auflösen
   - Priorisierung nach P0–P3, Aufwand, Risiko, Confidence
   - klare Restgrenzen der Analyse nennen

INHALT DER AUSGABEDATEI
1. Executive Summary: maximal 12 Bullets
2. Systemkarte und Domänenmodell: nur Referenz/Zusammenfassung
3. Konsolidierte Findings-Tabelle:
   ID, Kategorie, Severity, Confidence, Evidenz, Impact, Empfehlung
4. Architektur- und Designurteil
5. Security- und Datenurteil
6. Test-/Betriebs-/Performanceurteil
7. Widersprüche und offene Fragen
8. Priorisierte Roadmap P0/P1/P2
9. Analysegrenzen:
   - gelesene Pfade
   - nicht gelesene Bereiche
   - ausgeführte Suchmuster/Kommandos
   - getroffene Annahmen
10. Abschluss: „Analyse vollständig“ oder „Analyse teilweise, weil …“

WICHTIG
- Der Bericht ist Entscheidungsgrundlage, keine Implementierungsanweisung.
- Keine Dateien außer der Ausgabedatei anlegen oder ändern.
- Keine Architektur neu erfinden, die bereits in Phase 1 belegt wurde.
- Keine Security-Findings wiederholen, die in Phase 2 bereits belegt wurden;
  stattdessen referenzieren und priorisieren.
