# HITL Rework & Workflow-Analyse — Fehler und Optimierungen

**Datum:** 2026-12-01
**Scope:** HITL 3-Optionen (approve/rework/rejected), Workflow-Validierung, Node-Implementierung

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
