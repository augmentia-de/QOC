# 10 — Greenfield-Workflow: Textlicher Ablauf

> **Status:** Beschreibt `qoc-config/workflows/wf_greenfield.json` (32 Nodes, 56 Edges) · Stand 2026-12-04
> **Hinweis:** `wf_greenfield_v2.json` (42 Nodes, 73 Edges) ergänzt agentische Slicer-/Asset-/Quality-Validierungsloops; dieser Text beschreibt die Basisvariante.
> **Zweck:** Aus einer Service-Spezifikation einen vollständigen, getesteten, reviewten und dokumentierten Java/Quarkus-Service erzeugen — von der leeren Codebasis bis zum fertigen Pull Request.

Dieses Dokument beschreibt den Ablauf in Worten, ohne dass der Leser den JSON-Graphen oder die Engine-Internals kennen muss.

---

## 0. Was ist ein „Greenfield"-Lauf?

Ein Greenfield-Lauf startet mit **nichts außer einer Spezifikation** (z. B. `docs/spec.md`) und endet mit einem **fertigen Service**: Code, Tests, Contracts, Dokumentation, Audit-Trail und optional einem Pull Request. Routing, Gates, Budgets und Status sind deterministisch; LLMs arbeiten nur in Agenten-Nodes. An wenigen Stellen gibt ein Mensch frei (HITL).

**Eingabe:** Pfad zur Spezifikation + Job-Descriptor.
**Ausgabe:** Arbeitsverzeichnis mit implementiertem Service, Tests, Contracts, AGENTS.md, PR-Dokumentation, Audit-Log, Telemetrie.
**Endzustände:** `SUCCESS_WITH_CHANGES`, `POLICY_REJECTED`, `AWAITING_INPUT`, `NON_RETRYABLE_FAILURE`.

---

## 1. Phase 1 — Intake und Spezifikationsprüfung

### Schritt 1.1: Policy Intake (`n_intake`)
**Was passiert:** Die eingehende Anfrage (Spezifikation + Job-Descriptor) wird syntaktisch und richtlinienbasiert geprüft. Ist die Anfrage zulässig? Fehlen Pflichtfelder?

**Ergebnis:**
- `VALID` → weiter zu Schritt 1.2
- `REJECTED_POLICY` → **Abbruch** (Ende: `POLICY_REJECTED`). Die Anfrage verstößt gegen Policies.
- `MISSING_INPUT` → **Abbruch** (Ende: `AWAITING_INPUT`). Eingabe unvollständig; Human muss nachliefern.

### Schritt 1.2: Spec Completeness & Slicer (`n_slicer`)
**Was passiert:** Die Spezifikation wird auf Vollständigkeit geprüft und in implementierbare Inkremente (Slices) zerlegt. Jedes Inkrement ist ein kleiner, unabhängiger Schritt (z. B. ein Endpoint, ein Event, eine Tabelle).

**Ergebnis:**
- `SPEC_COMPLETE` → weiter zu Phase 2
- `SPEC_INCOMPLETE` → **Abbruch** (Ende: `AWAITING_INPUT`). Die Spec ist zu unvollständig; Human muss nachliefern.

---

## 2. Phase 2 — Projekt-Kontext und Infrastruktur

### Schritt 2.1: Project Context Writer (`n_agents_md`)
**Was passiert:** Aus der Spezifikation und dem Job-Descriptor wird eine `AGENTS.md`-Datei generiert. Diese Datei enthält projekt-spezifische Regeln, die allen nachfolgenden Agenten als Kontext dienen (z. B. Paketstruktur, Namenskonventionen, Architekturhinweise).

**Artefakt:** `AGENTS.md` (neu oder aktualisiert).

### Schritt 2.2: Shared Asset Discovery (`n_assets`)
**Was passiert:** Das System sucht nach wiederverwendbaren Konzern-Assets: DTOs, Security-Starter, Event-Schemas, Maven/Gradle-Dependencies. Ziel: keine Duplikate, sondern Wiederverwendung bestehender Bausteine.

**Ergebnis:** `ANALYZED` → weiter.

### Schritt 2.3: Deterministic Scaffolder (`n_scaffold`)
**Was passiert:** Die Standard-Projektstruktur wird erzeugt: Verzeichnisse, POM, Basis-Klassen, Konfigurationsdateien. Alles, was deterministisch (ohne LLM) erzeugt werden kann.

**Ergebnis:** `SCAFFOLDED` → weiter.

### Schritt 2.4: OpenRewrite Standard Recipes (`n_rewrite`)
**Was passiert:** Deterministische Massentransformationen auf AST/LST-Ebene (z. B. Import-Bereinigung, Formatierung, Standard-Annotationen).

**Ergebnis:** `APPLIED_WITH_CHANGES` oder `NO_CHANGES_NEEDED` → weiter.

### Schritt 2.5: Test Integrity Snapshot (`n_snapshot`)
**Was passiert:** Eine manipulationssichere Baseline aller Tests wird erstellt. Diese Baseline dient später als Referenz, um Reward-Hacking (Test-Manipulation) zu erkennen.

**Ergebnis:** `SNAPSHOT_CREATED` → weiter zu Phase 3.

---

## 3. Phase 3 — Contract-Design (agentisch)

### Schritt 3.1: Contract Designer (`n_contracts`)
**Was passiert:** Ein Agent (LLM) entwirft die Schnittstellen-Verträge: REST-Endpoints, Events, Datenbank-Tabellen, Serialisierungsformate. Er analysiert Spec, Assets und Intake-Ergebnis und produziert einen Contract-Bundle.

**Ergebnis:** `CONTRACT_DEFINED` (mit Risk-Tier) oder `HIGH_RISK_CHANGE`.

### Schritt 3.2: Contract Risk Decision (`decision_contract_risk`)
**Was passiert:** Basierend auf dem Risk-Tier des Contracts wird entschieden:

- **Niedriges/Mittleres Risiko** (`CONTRACT_DEFINED` && `risk_tier != HIGH_RISK`) → Contracts werden automatisch angewendet (Schritt 3.4).
- **Hohes Risiko** (`HIGH_RISK_CHANGE` oder `risk_tier == HIGH_RISK`) → **HITL-Gate** (Schritt 3.3): ein Mensch muss die Contract-Änderung freigeben. Strukturierte Eingabe (Begründung/Entscheidung) via `human-gate.json` + `node_human_gate_reader` (siehe Abschnitt 9.1).

### Schritt 3.3: HITL — High-Risk Contract Approval (`n_hitl_contracts`) [nur bei High Risk]
**Was passiert:** Ein Mensch prüft die High-Risk-Contract-Änderung. **Im Zielbild** wird die Entscheidung (APPROVE/REJECT) plus Begründung strukturiert über `human-gate.json` transportiert und vom Nachfolger `node_human_gate_reader` validiert (analog Idea-Loop, siehe Abschnitt 9.1). **Aktuell** pausiert der HITL-Node und wird per Resume fortgesetzt.

**Ergebnis:**
- `APPROVED` → weiter zu Schritt 3.4 (Apply Contract Artifacts)
- `REJECTED` → **Abbruch** (Ende: `POLICY_REJECTED`)

### Schritt 3.4: Apply Contract Artifacts (`n_apply_contracts`)
**Was passiert:** Die Contract-Artefakte (OpenAPI-Specs, Avro-Schemas, SQL-DDL) werden in den Workspace geschrieben.

**Ergebnis:**
- `PATCH_APPLIED` → weiter zum Contract Validator
- `PATCH_REJECTED` → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

> **Hinweis:** `n_context_writer` existiert nur im Brownfield-Workflow. Im Greenfield-Workflow schreibt `n_agents_md` in Phase 2 den Projektkontext; es gibt keinen separaten Context-Writer-Node.

### Schritt 3.5: Contract Validator (`n_contract_validate`)
**Was passiert:** Die Contracts werden syntaktisch und semantisch geprüft (OpenAPI/Avro/SQL Dry-Run). Breaking Changes werden erkannt.

**Ergebnis:**
- `VALID` → weiter zu Phase 4 (Increment Dispatcher)
- `INVALID` mit `contract_retries < 2` → zurück zu Schritt 3.1 (Contract Designer) mit Feedback
- `INVALID` mit `contract_retries >= 2` → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

---

## 4. Phase 4 — Inkrementeller Build-Loop

### Schritt 4.1: Increment Dispatcher (`n_increment_dispatcher`)
**Was passiert:** Basierend auf den Abhängigkeiten (`depends_on`) der Inkremente wird das nächste zu implementierende Inkrement ausgewählt. Jedes Inkrement ist ein kleiner, abgeschlossener Schritt.

**Ergebnis:**
- `DISPATCHED` → weiter (ein Inkrement wurde ausgewählt)
- `ALL_COMPLETED` → alle Inkremente fertig → weiter zu Phase 5 (Verification)

### Schritt 4.2: Domain Builder (`n_build_loop`)
**Was passiert:** Ein Agent (LLM) implementiert das ausgewählte Inkrement: Produktionscode und Konfiguration. Tests folgen im Subworkflow `sub_test_authoring`. Er arbeitet im Workspace und nutzt die vorhandenen Contracts, Assets und die AGENTS.md als Kontext.

**Ergebnis:**
- `PATCH_READY` → Code wurde erzeugt → weiter (Patch Applier)
- `BLOCKED` → Blocker erkannt → weiter (Blocker Handler)

### Schritt 4.3: Blocker Handler (`n_blocker_handler`) [nur bei BLOCKED]
**Was passiert:** Ein Agent analysiert den Blocker und entscheidet:

- `RESCOPED` → Scope wurde reduziert → zurück zum Increment Dispatcher (nächstes Inkrement)
- `REPAIR` → Reparatur versucht → zurück zum Build-Loop
- `NEEDS_HUMAN` → HITL-Eskalation (Schritt 5.4)
- `UNRECOVERABLE` → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

### Schritt 4.4: Patch Applier (`n_apply_code`)
**Was passiert:** Der erzeugte Code-Patch wird in den Workspace geschrieben und syntaktisch vorgeprüft.

**Ergebnis:**
- `PATCH_APPLIED` → weiter (Tests)
- `PATCH_CONFLICT` → zurück zum Blocker Handler
- (kein Status / Default) → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

### Schritt 4.5: Test Authoring (`n_tests`) [Subworkflow]
**Was passiert:** Der Subworkflow `sub_test_authoring` besteht aktuell aus `start → write_tests (agent_test_writer) → end`. Der Agent schreibt und aktualisiert die Tests für das aktuelle Inkrement. Eine eigene Coverage-Baseline, ein Compile-Check oder ein Quality-Guard sind im Subworkflow **nicht** enthalten; diese Prüfungen liegen in der Verification Cascade (`sub_verification_cascade`).

**Ergebnis:**
- `TESTS_READY` → weiter (Fast Probe)
- `TEST_FAILED` → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

### Schritt 4.6: Increment Fast Probe (`n_fast_probe`)
**Was passiert:** Ein schneller Compile- und Unit-Test-Durchlauf für das gerade implementierte Inkrement. Schnelles Feedback, bevor die volle Verification-Kaskade läuft.

**Ergebnis:**
- `FAIL_UNIT_TEST` → zurück zu Test Authoring (`n_tests`)
- anderer Status `!= PASS` → zurück zum Build-Loop
- `PASS` && nicht alle Inkremente fertig → zurück zum Increment Dispatcher (nächstes Inkrement)
- `PASS` && alle Inkremente fertig → weiter zu Phase 5 (Verification Cascade)

---

## 5. Phase 5 — Verification Cascade (6-Stufen-Gate)

### Schritt 5.1: Verification Cascade (`n_verify`) [Subworkflow]
**Was passiert:** Der Subworkflow `sub_verification_cascade` führt die 6-Stufen-Gate-Kaskade aus:

| Stufe | Gate | Prüft |
|---|---|---|
| 1 | Test Integrity | Keine Test-Manipulation, keine Coverage-Einbrüche |
| 2 | Compile & Unit | Kompilierbarkeit, Unit-/Slice-Tests |
| 3 | Persistence & Integration | DB-Migrationen, Transaktionen, N+1-Erkennung |
| 4 | Contract Compatibility | Breaking-Change-Detection an REST/gRPC/Event-Schnittstellen |
| 5 | Architecture & Quality | ArchUnit, Clone-Detection, Smell-Delta |
| 6 | Security & Supply Chain | SAST, CVE, Secrets, Lizenzen |

**Ergebnis:** `gate_status` = `PASS`, `FAIL_RECOVERABLE` oder `FAIL_HARD`, plus `failed_stage`, `budget_ok`, `fingerprint_count`, `ping_pong`.

### Schritt 5.2: Verification Result Decision (`decision_verification`)
**Was passiert:** Basierend auf dem `gate_status` wird entschieden:

- **PASS** → weiter (Risk Classifier)
- **FAIL_RECOVERABLE** mit Stage `TEST_SMELL` oder `COVERAGE` + `budget_ok` + `fingerprint_count < 2` + kein Ping-Pong → zurück zu Test Authoring
- **FAIL_RECOVERABLE** mit anderer Stage + `budget_ok` + `fingerprint_count < 2` + kein Ping-Pong → zurück zum Build-Loop
- **FAIL_RECOVERABLE** mit `!budget_ok` oder `fingerprint_count >= 2` oder Ping-Pong → weiter (Escalation Decision)
- **FAIL_HARD** (oder kein Match) → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

### Schritt 5.3: Escalation Decision (`decision_escalation`) [nur bei Erschöpfung]
**Was passiert:**

- `budget_ok == true` && `fingerprint_count < 2` → zurück zum Build-Loop (Modell-Upgrade versucht)
- `budget_ok == false` **oder** `fingerprint_count >= 2` **oder** `ping_pong == true` → HITL-Eskalation (Schritt 5.4)
- (Default) → **Abbruch** (Ende: `NON_RETRYABLE_FAILURE`)

### Schritt 5.4: HITL — Escalation Rescue (`n_hitl_escalation`) [nur bei Erschöpfung]
**Was passiert:** Ein Mensch prüft die Eskalation (Budget erschöpft oder Ping-Pong). **Zielbild:** strukturierte Eingabe (APPROVE/REJECT + Reparatur-Hinweis) via `human-gate.json` + `node_human_gate_reader` (siehe Abschnitt 9.1); aktuell Pause/Resume.

**Ergebnis:**
- `APPROVED` → zurück zum Build-Loop
- `REJECTED` → **Abbruch** (Ende: `POLICY_REJECTED`)

---

## 6. Phase 6 — Risk Classification und Freigabe

### Schritt 6.1: Risk Classifier (`n_risk`)
**Was passiert:** Der Policy Risk Classifier bewertet das Gesamtrisiko der Änderung (Code, Contracts, Security) und weist Reviewer zu.

**Ergebnis:**
- `CLASSIFIED` && `!hitl_required` → weiter (PR Documenter)
- `CLASSIFIED` && `hitl_required` → HITL-Gate (Schritt 6.2)

### Schritt 6.2: HITL — Final PR Approval (`n_hitl_pr`) [nur bei hitl_required]
**Was passiert:** Ein Mensch gibt den Pull Request frei. **Zielbild:** strukturierte Eingabe (APPROVE/REJECT + Reviewer-Kommentar) via `human-gate.json` + `node_human_gate_reader` (siehe Abschnitt 9.1); aktuell Pause/Resume.

**Ergebnis:**
- `APPROVED` → weiter (PR Documenter)
- `REJECTED` → **Abbruch** (Ende: `POLICY_REJECTED`)

### Schritt 6.3: PR Documenter (`n_pr_doc`)
**Was passiert:** Ein Agent erstellt die PR-Dokumentation: Beschreibung, Änderungsübersicht, Testergebnisse, Risiko-Hinweise.

**Ergebnis:** `PR_DOC_READY` → weiter.

### Schritt 6.4: Audit + PR Creator (`n_audit`)
**Was passiert:** Revisionssichere Protokollierung aller Schritte und Erstellung des Pull Requests (mit Audit-Trail).

**Ergebnis:** (kein Condition) → weiter.

### Schritt 6.5: Telemetry Collector (`n_telemetry`)
**Was passiert:** Erfassung technischer und betriebswirtschaftlicher Kennzahlen (Dauer, Kosten, Token-Verbrauch, Anzahl Retries, Gate-Ergebnisse).

**Ergebnis:** (kein Condition) → **Erfolg** (Ende: `SUCCESS_WITH_CHANGES`).

---

## 7. Endzustände

| Endzustand | Bedeutung | Wann erreicht |
|---|---|---|
| `SUCCESS_WITH_CHANGES` | Service vollständig implementiert, getestet, verifiziert, dokumentiert, PR erstellt | Alle Phasen erfolgreich durchlaufen |
| `POLICY_REJECTED` | Policy-Verstoß oder Human hat abgelehnt | Intake-Rejection, HITL-Rejection, Escalation-Rejection |
| `AWAITING_INPUT` | Eingabe unvollständig | Intake oder Slicer erkennt fehlende Spec |
| `NON_RETRYABLE_FAILURE` | Nicht behebbarer Fehler | Patch-Rejection, Contract-Validation-Exhaustion, Test-Failure, Hard-Fail, Unrecoverable Blocker |

---

## 8. Artefakte (was der Lauf erzeugt)

| Artefakt | Phase | Beschreibung |
|---|---|---|
| `AGENTS.md` | 2.1 | Projekt-spezifische Agenten-Regeln und Kontext |
| Projektstruktur + POM | 2.3 | Deterministisch erzeugte Verzeichnisse und Build-Dateien |
| Contract-Bundle (OpenAPI, Avro, SQL) | 3.3 | Schnittstellen-Verträge |
| Implementierter Code + Tests | 4.2–4.5 | Java/Quarkus-Code mit Unit-/Integration-Tests |
| Test-Integrity-Snapshot | 2.5 | Baseline für Reward-Hacking-Erkennung |
| Verification-Report | 5.1 | Ergebnisse aller 6 Gates |
| Risk-Classification | 6.1 | Risiko-Bewertung + Reviewer-Zuweisung |
| PR-Dokumentation | 6.3 | Beschreibung, Änderungsübersicht, Testergebnisse |
| Audit-Log | 6.4 | Revisionssichere Protokollierung aller Schritte |
| Telemetrie | 6.5 | Dauer, Kosten, Token, Retries, Gate-Ergebnisse |

---

## 9. HITL-Gates (mit strukturierter Eingabe)

> **Ist-Stand 2026-12-04:** `wf_greenfield` nutzt die drei HITL-Nodes als Pause/Resume. `node_human_gate_reader` ist implementiert (z. B. in `wf_all_tools`) und das Idea-Loop-Pattern funktioniert, aber die Greenfield-Gates sind noch nicht migriert. Die folgenden Schritte beschreiben das Zielbild.

Die drei Human-Gates im Greenfield-Lauf können — analog zum Idea-Loop-App-Pattern —
**strukturierte Eingaben** entgegennehmen. Da der `hitl`-Node selbst keine
Freitext-Eingabe annimmt (Resume setzt am Nachfolger fort), wird die Eingabe
über eine Datei in den Run-Workspace transportiert:

1. **HITL-Node pausiert** den Run (UI übernimmt).
2. **Spezielle UI** (oder ein Agent) schreibt eine Gate-Datei, z. B.
   `human-gate.json`:
   ```json
   { "action": "APPROVE", "round": 1, "instruction": "Freigabe der Contract-Änderung", "notes": "" }
   ```
3. **Resume** → Nachfolger `node_human_gate_reader` (P0.4) liest/validiert die Datei,
   materialisiert `round-NN.md` (Abschnitt 1) und setzt State (`human_action`,
   `human_round`, `human_instruction`).
4. **Decision-Node** routet basierend auf `human_gate_reader.output.action`.

### Gate-Übersicht

| Gate | Node | Wann | Eingabe | Entscheidung |
|---|---|---|---|---|
| Contract Approval | `n_hitl_contracts` | High-Risk-Contract-Änderung | `action: APPROVE/REJECT` + Begründung | APPROVED → Apply / REJECTED → POLICY_REJECTED |
| Final PR Approval | `n_hitl_pr` | Risk-Classifier setzt `hitl_required` | `action: APPROVE/REJECT` + Reviewer-Kommentar | APPROVED → PR Doc / REJECTED → POLICY_REJECTED |
| Escalation Rescue | `n_hitl_escalation` | Budget-Exhaustion oder Ping-Pong | `action: APPROVE/REJECT` + Reparatur-Hinweis | APPROVED → Build-Loop / REJECTED → POLICY_REJECTED |

### Verfügbare Infrastruktur (P0)

- `node_human_gate_reader` — deterministischer Reader (validiert Action, erzwingt maxRounds, materialisiert Round-File, setzt State).
- `node_file_json` — liest JSON-Datei und exponiert Felder als Node-Output (für Conditions/Templates).
- `node_json_extract` — extrahiert einen (dotted) JSON-Pfad in Output/State.
- `HttpRequestNode` — parst Response als `response_json` (für Sidecar-Gates).

**Vorteil:** Die Human-Gates sind jetzt nicht nur Pause-Punkte, sondern können
**strukturierte Entscheidungen mit Begründung** transportieren — analog zum
Idea-Loop-App-Pattern (`idea-loop-app/ui/app.js` + `human-gate.json`).

### 9.1 HITL mit strukturierter Eingabe (analog Idea-Loop)

Um ein Factory-Gate input-fähig zu machen, wird der HITL-Node um einen
Nachfolger `node_human_gate_reader` erweitert:

```
n_hitl_contracts (hitl, pausiert)
  → human_gate_reader (node_human_gate_reader, liest human-gate.json)
  → decision_contracts (decision: APPROVE/REJECT)
      → n_apply_contracts   (APPROVE)
      → end_policy_rejected (REJECT)
```

Die spezielle UI (oder ein Agent) schreibt vor Resume `human-gate.json` mit
`{action, round, instruction, notes}`. Der Reader validiert, materialisiert
`round-NN.md` (Abschnitt 1) und setzt State. Decision-Nodes routen basierend
auf `human_gate_reader.output.action`.

**Hinweis:** Dieses Pattern ist in `wf_idea_loop.json` bereits umgesetzt und
dient als Vorlage für die Factory-Gates.

---

## 10. Recovery-Mechanismen

| Mechanismus | Wo | Was |
|---|---|---|
| Blocker Handler | Phase 4.3 | Analysiert Blocker, entscheidet RESCOPED/REPAIR/NEEDS_HUMAN/UNRECOVERABLE |
| Contract Retry | Phase 3.5 | Bei INVALID: zurück zum Contract Designer (max. 2 Retries) |
| Verification Retry | Phase 5.2 | Bei FAIL_RECOVERABLE: zurück zu Tests oder Build-Loop |
| Escalation | Phase 5.3/5.4 | Bei Erschöpfung: HITL oder Abbruch |
| Test Integrity Snapshot | Phase 2.5 | Baseline für Reward-Hacking-Erkennung |

---

## 11. Was der Lauf (noch) NICHT tut (Bekannte Lücken)

- **Kein Rollback/Undo** bei fehlgeschlagenem Patch (Workspace bleibt in undefiniertem Zustand).
- **Kein automatisches Retry** für Agent-Nodes (`n_contracts`, `n_build_loop`, `n_pr_doc`) — Run bricht ab.
- **Telemetrie/Audit sind terminal** — ein Fehler dort verliert den erfolgreichen Build.
- **Keine semantische Validierung** der Agent-Outputs (fehlende Felder werden nicht erkannt; jetzt teilweise möglich via `node_json_validator` / `node_json_extract`).
- **Technologie-Neutralität** ist deklarativ (ein hardcodiertes `qoc-java`-Profil).
- **HITL-with-Input** ist jetzt über `node_human_gate_reader` + `human-gate.json` verfügbar (analog Idea-Loop), aber die Factory-Gates nutzen es noch nicht (aktuell Pause + Resume ohne Eingabe). Migration der 3 Gates ist P1.
- **Condition-Ausdrücke:** Der `ConditionEvaluator` unterstützt `state.<key>`, `status`, `<node>.output` und `<node>.output.<field>` sowie Vergleiche, aber **nicht** `&&`, `||`, `!` oder `outcome == ...`. Mehrere Bedingungen im Workflow werden daher nicht wie geschrieben ausgewertet; im Zweifel greift die erste ausgehende Edge. Siehe [12 — HITL Rework Analysis](12-workflow-hitl-rework-analysis.md).

*Quellen: `qoc-config/workflows/wf_greenfield.json`, `sub_test_authoring.json`, `sub_verification_cascade.json`; historisch: `qoc-config/workflows/old/sub_blocker_and_error_recovery.json`, [`docs/history/factory-workflow-assessment.md`](../history/factory-workflow-assessment.md)*
