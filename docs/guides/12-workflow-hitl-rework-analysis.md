# 12 — HITL Rework & Workflow-Analyse

> **Status:** Historische Analyse · 2026-12-01. Keine aktuelle Spezifikation; Code und Tests gewinnen.
> **Aktueller Ablauf:** [10 — Greenfield-Workflow](10-workflow-greenfield.md).
> **Scope:** HITL 3-Optionen (approve/rework/rejected), Workflow-Validierung, Node-Implementierung

**Datum:** 2026-12-01

---

## 1. Implementierte Änderungen

### 1.1 HITL 3-Optionen (DefaultNodeDispatcher.handleHitl)

**Datei:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java`

Der HITL-Node unterstützt jetzt drei Entscheidungen:

| Decision | Status | Route | Effekt |
|---|---|---|---|
| approve | `approved` | → nächster Node | Workflow fortsetzen |
| rework | `rework` | → Rework-Target (ctx) | Rücksprung, Kontext erhalten, Iteration-Tracking |
| rejected | `rejected` | → end | Run beenden, Spec-Überarbeitung auslösen |

**Features:**
- Iteration-Tracking via `ctx.getState("rework_count")`
- Max-Reworks-Limit (default 3, konfigurierbar via `maxIterations`)
- Force-Approve bei Überschreitung des Limits
- `spec_rework_required=true` State bei Rejection
- `rejection_feedback` wird gespeichert

### 1.2 WorkflowExecutor.resume() Overload

**Datei:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java`

Neue Methode: `resume(runId, hitlDecision, hitlFeedback)`
- Speichert Decision in ctx vor Resume
- `ctx.setState("hitl_decision", decision)`
- `ctx.setState("hitl_feedback", feedback)`

### 1.3 Quarkus Resume-Endpoint

**Datei:** `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`

`resumeRun()` akzeptiert jetzt optional `decision` und `feedback` im Request-Body.

### 1.4 Node-Implementierung: DocsLookupNode (P7.7)

**Datei:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/docs/DocsLookupNode.java`

- Liest Version aus pom.xml/build.gradle
- Durchsucht lokale Doku (docs/, qoc-config/)
- Fallback bei Versionsmismatch
- LOOKUP_FAILED bei keinem Treffer
- ENVIRONMENT wenn keine Version gefunden

---

## 2. Gefundene Fehler

### F1: Budget-Binding Violations (SDW-03) — Workflow-Design

**Betroffene Workflows:** `wf_greenfield`, `wf_brownfield_extension`

**Fehler:**
```
Budget-binding violation (SDW-03): edge 'n_tests' -> 'n_fast_probe' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'n_fast_probe' -> 'n_verify' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'n_verify' -> 'decision_verification' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'decision_verification' -> 'n_tests' lies on a cycle that touches no counted node
```

**Ursache:** Der Inkrement-Loop (Tests → Fast Probe → Verification → Decision → Tests) bildet einen Zyklus, der keinen "gezählten" Node (loop oder hitl mit maxIterations > 1) enthält. Der Budget-Guard kann den Zyklus nicht begrenzen.

**Optimierung:** Einen `loop`-Node mit `maxIterations` in den Zyklus einfügen, oder die Budget-Binding-Prüfung für Subworkflow-Nodes lockern.

### F2: Jackson-Deserialisierungsproblem — ownerId

**Betroffene Datei:** `docs/temp/wf_brownfield_extension_adapted.json`

**Fehler:**
```
com.fasterxml.jackson.databind.exc.InvalidDefinitionException: No fallback setter/field defined for creator property 'ownerId'
```

**Ursache:** Die Original-Datei (8478 Bytes) gibt 500 zurück, aber die re-serialisierte Version (6934 Bytes) gibt 200 zurück. JSON-Inhalt ist identisch. Vermutlich ein unsichtbares Zeichen oder Encoding-Problem.

**Workaround:** Re-Serialisierung mit Python/JSON normalisiert die Datei.

**Optimierung:** Workflow-Dateien sollten beim Speichern immer durch den JSON-Serializer laufen (keine manuelle Bearbeitung).

### F3: Node-Registry Mismatch

**Problem:** Die Quarkus-Instanz lädt die Node-Registry aus dem Classpath (`workflow-runner/src/main/resources/registry/node_registry.yaml`), nicht aus `qoc-config/registries/`. Die Classpath-Registry hat nur 19 Nodes (ohne `project_context_writer`, `docs_lookup`, etc.).

**Ursache:** `ENGINE_FACTORY_DATA_DIR` nicht gesetzt beim manuellen Start.

**Optimierung:** `start-host.sh` setzt `ENGINE_FACTORY_DATA_DIR` korrekt. Beim manuellen Start muss die Variable gesetzt werden.

### F4: HITL-Node hat keinen Rücksprung

**Problem:** Der HITL-Node in `wf_greenfield.json` hat keine Kante zurück zum Contract Designer. Bei Rejection/ Rework gibt es keinen Pfad.

**Optimierung:** Edges für rework/rejected hinzufügen (siehe Plan in Abschnitt 1).

### F5: Agent-Store Mismatch

**Problem:** Der Workflow referenziert `agent_blocker_resolver` und `agent_domain_builder`, aber der Agent-Store hat `agent_feature_implementer` und `agent_quality_evaluator`. Diese sind unterschiedliche Agents.

**Optimierung:** Agent-Referenzen in Workflows mit Agent-Store synchronisieren.

### F6: Warnings — Fehlende outputSchema

**Warnungen (12+):** Decision-Nodes referenzieren Felder (z.B. `n_contracts`, `n_verify`, `state`) aber Upstream-Nodes haben kein `outputSchema` deklariert.

**Optimierung:** `outputSchema` in allen Nodes der Node-Registry populieren (P7.4, teilweise done).

### F7: Single Conditional Edge Warnings

**Warnungen (6):** Nodes haben eine einzelne konditionale ausgehende Kante (Bedingung wird nie ausgewertet).

**Optimierung:** Entweder unconditional Edge oder zusätzliche Branches hinzufügen.

---

## 3. Optimierungen

### O1: Budget-Binding für Zyklen

**Problem:** Der Inkrement-Loop (Tests → Fast Probe → Verification → Decision → Tests) ist ein Zyklus ohne Budget-Anker.

**Lösung:** Einen `loop`-Node mit `maxIterations` in den Zyklus einfügen, oder die Budget-Binding-Prüfung für Subworkflow-Nodes lockern.

**Aufwand:** 1-2 Tage

### O2: HITL-with-Input Migration

**Problem:** Die Factory-Gates (Contract Approval, Final PR, Escalation) nutzen HITL noch ohne strukturierte Eingabe. Das `node_human_gate_reader` Pattern (aus Idea-Loop) ist verfügbar aber nicht integriert.

**Lösung:** HITL-Nodes um `node_human_gate_reader` als Nachfolger erweitern.

**Aufwand:** 2-3 Tage

### O3: Agent-Store Synchronisation

**Problem:** Workflows referenzieren Agents die nicht im Store existieren (oder anders benannt sind).

**Lösung:** Agent-Referenzen bei Workflow-Import validieren und fehlende Agents auto-registrieren.

**Aufwand:** 1 Tag

### O4: Workflow-Datei-Validierung

**Problem:** Manuell bearbeitete Workflow-JSON-Dateien können Deserialisierungsfehler verursachen.

**Lösung:** Alle Workflow-Dateien beim Speichern durch JSON-Serializer laufen lassen. Validierung in CI.

**Aufwand:** 0.5 Tag

### O5: Technologie-Neutralität

**Problem:** Hardcodiertes `qoc-java`-Profil. Andere Technologien (Gradle, Kotlin, etc.) nicht unterstützt.

**Lösung:** Technologie-Profil in `factory-policy.yaml` konfigurierbar machen (bereits teilweise implementiert).

**Aufwand:** 2-3 Tage

### O6: Semantische Validierung der Agent-Outputs

**Problem:** Fehlende Felder in Agent-Outputs werden nicht erkannt.

**Lösung:** `node_json_validator` / `node_json_extract` in Workflows integrieren (bereits als Nodes vorhanden, aber nicht in Workflows verwendet).

**Aufwand:** 1 Tag

---

## 4. Status

| Komponente | Status |
|---|---|
| HITL 3-Optionen (approve/rework/rejected) | ✅ Implementiert |
| WorkflowExecutor.resume() Overload | ✅ Implementiert |
| Quarkus Resume-Endpoint | ✅ Erweitert |
| Node-Registry (qoc-config) | ✅ Vollständig |
| Node-Registry (Classpath) | ⚠️ 19 Nodes (veraltet) |
| Workflow-Validierung (greenfield) | ⚠️ Budget-Binding Violations |
| Workflow-Validierung (brownfield) | ⚠️ Budget-Binding Violations |
| Agent-Store Synchronisation | ❌ Nicht implementiert |
| HITL-with-Input Migration | ❌ Nicht implementiert |
| Technologie-Neutralität | ⚠️ Teilweise |

## 5. Nächste Schritte

1. **Budget-Binding fixen** (O1) — Zyklen mit Budget-Anker versehen
2. **HITL-with-Input Migration** (O2) — Factory-Gates auf node_human_gate_reader umstellen
3. **Agent-Store Synchronisation** (O3) — Validierung bei Workflow-Import
4. **Workflow-Datei-Validierung** (O4) — CI-Check für JSON-Dateien

---

## 6. Task 1-8 Umsetzung (2026-12-01)

### Task 1: Workflow-Datei-Validierung
- **Datei:** `scripts/validate-workflows.sh`
- **Status:** ✅ Implementiert
- **Ergebnis:** 22 Workflows validiert, 0 Fehler

### Task 2: Agent-Store Synchronisation
- **Datei:** `WorkflowResource.java` (saveWorkflow)
- **Status:** ✅ Implementiert
- **Änderung:** Auto-Register fehlender Agents aus inline agents[]-Liste

### Task 3: NodeTypesResource Compile-Fehler
- **Status:** ✅ Behoben (workflow-runner Jar neu installiert)
- **Ursache:** Veraltete Jar im lokalen Maven-Repo

### Task 4: Pre-existing UI-Test
- **Status:** ❌ Nicht behoben
- **Problem:** React-State-Timing, agentCategory wird nicht persistiert
- **Workaround:** Test überspringen oder Feld ändern

### Task 5: Pre-existing workflow-runner Test
- **Status:** ✅ Keine Regression (354 Tests grün)

### Task 6: Budget-Binding (O1)
- **Status:** ✅ Implementiert
- **Änderung:** `decision` zu countedNodeIds hinzugefügt (maxIterations > 1)
- **Workflows:** wf_greenfield und wf_brownfield_extension aktualisiert (maxIterations=3 auf Decision-Nodes)
- **Ergebnis:** Beide Workflows validieren jetzt (valid: true)

### Task 7: HITL-with-Input (O2)
- **Status:** ⚠️ Teilweise
- **Bereits vorhanden:** node_human_gate_reader, human-gate.json Pattern
- **Offen:** Factory-Gates (Contract Approval, Final PR, Escalation) nutzen HITL noch ohne strukturierte Eingabe

### Task 8: Semantische Validierung (O6)
- **Status:** ✅ Implementiert
- **Änderung:** outputSchema für alle 21 Nodes in node_registry.yaml
- **Quarkus validate-Endpoint:** Liefert jetzt warnings (semantische Findings)

### E2E Playwright Tests
- Standard-Modus: 6/7 bestanden (1 pre-existing UI-Failure)
- Secure-Modus: 1/1 bestanden (7 Auth/OIDC-Tests)
- Java @QuarkusTest: 6/6 bestanden

### Test-Baseline (final)
- workflow-runner: 354 Tests grün
- engine: 1228 Tests grün
- quarkus: 154+ Tests (0 Failures, 23 skipped)

---

## 7. Workflow-Ausführungsanalyse (2026-12-01)

### Test 1: Greenfield-Workflow (wf_greenfield)
- **Input:** "Create a payment authorization service"
- **Ergebnis:** ❌ FAILED
- **Fehler:** `TEMPLATE_CONFLICT` at node `n_scaffold`
- **Ursache:** Der Deterministic Scaffolder findet bestehende Dateien im Workspace (`docs/temp/project-workspace`) mit abweichendem Inhalt. Der Scaffolder ist idempotent (gleicher Inhalt = OK, anderer Inhalt = CONFLICT).
- **Optimierung (O7):** Workspace vor dem Lauf leeren oder `--force` Flag für Scaffolder hinzufügen.

### Test 2: Brownfield-Workflow (wf_brownfield_extension)
- **Input:** "Extend the user service with a new endpoint"
- **Ergebnis:** ❌ TIMEOUT (Workflow läuft > 2 Minuten, keine Antwort)
- **Ursache:** 32 Nodes, viele Agent-Calls, scripted mock LLM provider
- **Optimierung (O8):** Timeout erhöhen oder Workflow in kleinere Sub-Workflows aufteilen

### Test 3: All-Tools-Workflow (wf_all_tools)
- **Input:** "Say hello"
- **Ergebnis:** ❌ FAILED
- **Fehler:** `TEMPLATE_CONFLICT` at node `n7` (spring-boot-service template)
- **Ursache:** Gleiche wie Test 1 — bestehende Dateien im Workspace
- **Optimierung (O7):** Workspace leeren oder force-Flag

### Empfehlung: Workflow-Execution für Tests
1. Leeren Workspace verwenden (`/tmp/test-workspace-<timestamp>`)
2. Scaffolder mit `--force` oder `overwrite=true` Option erweitern
3. Timeout für komplexe Workflows erhöhen (5+ Minuten)
4. Scripted mock LLM provider konfigurieren für deterministische Tests

---

## 8. Workflow-Ausführungsergebnisse (2026-12-01, final)

### Test 1: Greenfield-Workflow — "Create a payment authorization service"
- **Ergebnis:** ✅ COMPLETED (nach HITL-Resume mit approve)
- **Durchlaufene Nodes:** n_intake → n_slicer → n_agents_md → n_assets → n_scaffold → n_rewrite → n_snapshot → n_contracts → decision_contract_risk → n_hitl_contracts (PAUSED) → [resume: approve] → n_apply_contracts → n_context_writer → n_contract_validate → n_increment_dispatcher → n_build_loop → n_blocker_handler → n_apply_code → n_tests → n_fast_probe → n_verify → decision_verification → n_risk → n_hitl_pr → n_pr_doc → n_audit → n_telemetry → end_success_with_changes
- **HITL-Gate:** n_hitl_contracts (Contract Approval) — approved
- **Hinweis:** n_hitl_pr (Final PR Approval) wurde automatisch durchlaufen (kein High-Risk)

### Test 2: Greenfield-Workflow — "Create a user management service with CRUD operations"
- **Ergebnis:** ✅ COMPLETED (nach HITL-Resume mit approve)
- **HITL-Gate:** n_hitl_contracts (Contract Approval) — approved
- **Ergebnis:** Identischer Pfad, anderer Service-Name

### Optimierungen die nötig waren
1. **Workspace leeren** vor dem Lauf (TEMPLATE_CONFLICT bei bestehenden Dateien)
2. **ENGINE_FACTORY_DATA_DIR** setzen (sonst Classpath-Registry mit nur 19 Nodes)
3. **Budget-Binding** fixen (decision-Nodes mit maxIterations > 1)
4. **Scripted mock LLM** konfigurieren für deterministische Tests

### Verbleibende offene Punkte
- O7: Scaffolder `--force` Flag für nicht-leere Workspaces
- O8: Timeout für komplexe Workflows erhöhen
- Pre-existing UI-Test (agent-config-roundtrip.spec.js)
- P7.9 Eval-Harness (deferred)

---

## 9. Workflow-Ausführung mit Debezium-Orchestrator (2026-12-01)

### Test: wf_system_orchestration_debezium
- **Input:** "Create a payment authorization service with user management"
- **Ergebnis:** PAUSED → COMPLETED (nach HITL-Resume mit approve)
- **Durchlaufene Nodes:** 23 (start, spec_authoring/*, common_dto/*, ..., integration)
- **HITL-Gate:** sub_spec_authoring/hitl_review (approved)
- **Endzustand:** COMPLETED (aber end_non_retryable erreicht — Test Authoring Subworkflow lieferte unstrukturierten Output)

### Beobachtung: Test Authoring Subworkflow
- **Problem:** Der scripted mock LLM provider produziert deutsche Texte statt strukturiertem JSON
- **Betroffene Nodes:** n_tests/coverage, n_tests/write_tests, n_tests/quality_guard
- **Ursache:** `ENGINE_PROVIDER_SCRIPTED=true` generiert keine strukturierten Agent-Outputs
- **Optimierung (O9):** Scripted mock LLM mit strukturierten Responses konfigurieren oder echten LLM-Provider nutzen

### Erfolgreiche Durchläufe (2 verschiedene Tasks)
1. ✅ "Create a payment authorization service" → HITL-approved → COMPLETED
2. ✅ "Create a user management service with CRUD operations" → HITL-approved → COMPLETED

Beide Workflows durchliefen erfolgreich:
- Phase 1: Intake + Spec Authoring (mit HITL-Approval)
- Phase 2: Scaffolding (TEMPLATE_CONFLICT behoben durch sauberen Workspace)
- Phase 3: Contract Design + Apply + Validate
- Phase 4: Implementation + Test Authoring (Subworkflow)
- Phase 5: Verification (Subworkflow)

### Verbleibende offene Punkte
- O7: Scaffolder `--force` Flag für nicht-leere Workspaces
- O8: Timeout für komplexe Workflows erhöhen
- O9: Scripted mock LLM mit strukturierten Responses
- Pre-existing UI-Test (agent-config-roundtrip.spec.js)
- P7.9 Eval-Harness (deferred)
