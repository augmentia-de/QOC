# Umsetzungsplan: Factory-Workflow-Resilienz & Datenfluss

**Status:** Abgeschlossen (2026-11-26) — Phasen 1–7 umgesetzt
**Bezug:** `docs/factory-spec/16-blocker-recovery.md`, `docs/factory/systemweites_fehlerhandling_blocker_recovery.md`, `docs/factory-spec/09-error-handling.md`
**Ziel:** Bedingungs-Parser fixen, Output-Felder vereinheitlichen, Subworkflow-Ergebnis propagieren, Recovery-Pfad implementieren, Tests.

---

## Phase 0 — Vorbereitung (bereits abgeschlossen)

- [x] Code-Analyse: ConditionEvaluator, WorkflowStepProviderImpl, DefaultNodeDispatcher
- [x] Datenfluss-Analyse: status vs. outcome, lastStatus, Fingerprint-Guard
- [x] Dokumentation: `docs/factory-spec/16-blocker-recovery.md` (8 Ursachen)
- [x] Build grün: `mvn -pl workflow-runner test` (384 Tests, 0 Failures)
- [x] Commits: Foundation, Detail-Specs, Consolidated, Code-Fixes

---

## Phase 1 — Condition-Engine ertüchtigen

**Ziel:** Conditions müssen tun, was sie sagen.

### 1.1 Booleschen Mini-Parser implementieren

**Datei:** `ConditionEvaluator.java`

**Aktuell:** Nur einfache Vergleiche (`==`, `!=`), keine `&&`/`||`/`!`/Klammern.

**Änderung:** Rekursiver-Descent-Parser für boolesche Ausdrücke:
```
expr     := or
or       := and ( "||" and )*
and      := not ( "&&" not )*
not      := "!" not | primary
primary  := "(" expr ")" | comparison
comparison := left op right
left/right := identifier | string-literal | number
```

**Tests:** Wahrheitstafeln für alle Operatoren, Klammern, Negation.

### 1.2 `outcome` als Alias

**Datei:** `ConditionEvaluator.java` (evalComparison)

**Änderung:** Wenn `left` nicht `status`/`state.`/`<node>.output`, prüfe ob es ein
Schlüssel in `ctx.lastStructuredResult` ist. Falls ja, vergleiche.

### 1.3 Unbekannte Pfade als Validierungsfehler

**Datei:** `GraphCompiler.java`

**Änderung:** Beim Laden einer Workflow-Definition Conditions parsen und
unbekannte Pfade/Operatoren als Validierungsfehler melden (nicht still `false`).

**Tests:** `GraphConditionValidationTest` — ungültige Conditions werden abgelehnt.

### 1.4 Status quo dokumentieren

**Datei:** `docs/factory-spec/09-error-handling.md` §6

**Status:** ✅ Bereits dokumentiert (Ist-Stand).

---

## Phase 2 — Output-Vereinheitlichung

**Ziel:** Jeder Node setzt `status` und `outcome` (falls fachlich).

### 2.1 Deterministische Nodes

**Dateien:** `DefaultNodeDispatcher.java` (dispatch*-Methoden)

| Node | Aktuell | Ergänzen |
|---|---|---|
| `dispatchPolicyIntakeValidator` | `outcome` | `status` = outcome |
| `dispatchSpecCompletenessAndSlicer` | `outcome` | `status` = outcome |
| `dispatchSharedAssetDiscovery` | `outcome` | `status` = outcome |
| `dispatchScaffolder` | `outcome` | `status` = outcome |
| `dispatchOpenRewriteExecutor` | `outcome` | `status` = outcome |
| `dispatchTestIntegritySnapshot` | `outcome` | `status` = outcome |
| `dispatchContractValidator` | `status` + `outcome` | ✅ bereits |
| `dispatchIncrementDispatcher` | `status` + `outcome` | ✅ bereits |
| `dispatchPatchApplier` | `outcome` + `patch_status` | `status` = outcome |
| `PolicyRiskClassifier` | `final_risk_tier` | `status = "CLASSIFIED"`, `hitl_required` |
| `AuditLoggerAndPrCreator` | `audit_id`, `pr_url` | `status = "PR_CREATED"` |
| `TelemetryCollector` | Metriken | `status = "COLLECTED"` |

### 2.2 Agenten-Nodes

Agenten liefern `outcome` im Structured-Output. Der Runner setzt
`lastStatus` aus `structured["status"]`. Da Agenten `status` nicht setzen,
wird `lastStatus` nicht aktualisiert.

**Änderung:** In `runAgent`, falls `structured` kein `status` enthält,
setze `structured["status"] = structured["outcome"]` (Fallback).

### 2.3 Subworkflow-Ergebnis-Propagation

**Datei:** `DefaultNodeDispatcher.handleSubworkflow`

**Änderung:** `structured.putAll(execution.result())` (falls Map) oder
`structured.put("result", execution.result())`. Damit `n_verify.output.gate_status`
sichtbar wird.

### 2.4 Tests

- `NodeDataContractTest` erweitern: prüfe dass `status` in allen Node-Outputs
  vorhanden ist.
- `SubworkflowResultPropagationTest`: `gate_status` unter `n_verify.output`.

---

## Phase 3 — Increment-Lifecycle

### 3.1 `all_increments_completed` berechnen

**Datei:** `DefaultNodeDispatcher.dispatchIncrementDispatcher`

**Änderung:** Wenn kein dispatchbares Inkrement gefunden:
- `status = "ALL_COMPLETED"` (neuer Status statt `DISPATCHED`)
- `all_increments_completed = true`

### 3.2 `completed_increments` fortschreiben

**Datei:** `DefaultNodeDispatcher.dispatchPatchApplier` (PATCH_APPLIED)

**Änderung:** Bei erfolgreichem Patch den aktiven Inkrement-ID zu
`completed_increments` hinzufügen (Workflow-State).

### 3.3 Tests

- `GreenfieldIncrementStateTest`: `ALL_COMPLETED`-Erkennung, keine Duplikate.

---

## Phase 4 — Risk-Classifier reparieren

### 4.1 `hitl_required` setzen

**Datei:** `PolicyRiskClassifier.handle`

**Änderung:**
```java
structured.put("status", "CLASSIFIED");
structured.put("hitl_required", "HIGH_RISK".equals(riskTier) || !triggeredRules.isEmpty());
```

### 4.2 Tests

- `PolicyRiskClassifierTest`: `hitl_required` korrekt gesetzt.

---

## Phase 5 — Recovery-Agent + Graph

### 5.1 Agent anlegen

**Datei:** `qoc-config/agents/agent_blocker_resolver.json`

**Schema:** `BlockerResolutionHandoff` (outcome, blocker_class, target_node,
recovery_plan, hitl_request, rationale).

**Tools:** `read`, `grep`, `glob` (read-only).
**jsonOutput:** true.
**maxTurns:** 20, **maxTokens:** 16000, **maxCost:** 0.5.

### 5.2 Deterministischer Recovery-Applier

**Datei:** `factory/recovery/RecoveryApplier.java` (neu)

**Aufgabe:** `recovery_plan` auf WorkflowState anwenden:
- `recovery_count` hochzählen.
- `increment_plan`/`increment_state` mutieren (layer_focus, deferred_layers).
- Hard-Cap: `recovery_count >= 2` → `NEEDS_HUMAN`.

### 5.3 Graph-Änderungen

**Datei:** `qoc-config/workflows/wf_greenfield_01_14.json`

Neuer Node `n_blocker_handler` + Edges (siehe [16](16-blocker-recovery.md) §4.5).

### 5.4 Tests

- `BlockerResolverSchemaTest`: Agent-Output gegen Schema.
- `RecoveryRoutingTest`: 10 Akzeptanzszenarien.

---

## Phase 6 — Condition-Engine Validierung

### 6.1 Boolescher Parser

**Datei:** `ConditionEvaluator.java`

Rekursiver-Descent-Parser für `&&`, `||`, `!`, Klammern.

### 6.2 Graph-Validierung

**Datei:** `GraphCompiler.java`

Unbekannte Pfade/Operatoren → Validierungsfehler beim Load.

### 6.3 Tests

- `ConditionEvaluatorTruthTableTest`: alle Operatoren.
- `GraphConditionValidationTest`: ungültige Conditions.

---

## Phase 7 — Tests & Doku

### 7.1 Neue Tests

| Test | Inhalt | Phase |
|---|---|---|
| `ConditionEvaluatorTruthTableTest` | Wahrheitstafeln | 6 |
| `GraphConditionValidationTest` | Condition-Validierung | 6 |
| `NodeDataContractTest` (erweitert) | status in allen Outputs | 2 |
| `SubworkflowResultPropagationTest` | gate_status sichtbar | 2 |
| `GreenfieldIncrementStateTest` | Increment-Lifecycle | 3 |
| `PolicyRiskClassifierTest` | hitl_required | 4 |
| `BlockerResolverSchemaTest` | Agent-Schema | 5 |
| `RecoveryRoutingTest` | 10 Szenarien | 5 |

### 7.2 Doku aktualisieren

- `docs/factory-spec/09-error-handling.md` §6 (Condition-Grammatik)
- `docs/factory-spec/16-blocker-recovery.md` (Status → Implementiert)
- `docs/factory-spec/05-workflow-overview.md` (Edge-Tabelle korrigieren)

---

## Abhängigkeiten

```
Phase 1 (Condition-Parser) ──► Phase 6 (Validierung)
Phase 2 (Output-Vereinheitlichung) ──► Phase 3 (Increment-Lifecycle)
Phase 2 ──► Phase 4 (Risk-Classifier)
Phase 1 + 2 ──► Phase 5 (Recovery)
Phase 1–5 ──► Phase 7 (Tests & Doku)
```

## Geschätzter Aufwand

| Phase | Aufwand |
|---|---|
| 1 | 2–3 Tage |
| 2 | 1–2 Tage |
| 3 | 1 Tag |
| 4 | 1 Tag |
| 5 | 2–3 Tage |
| 6 | 1 Tag |
| 7 | 2 Tage |
| **Summe** | **~10–13 Tage** |

## Status-Tracking

| Phase | Status | Notizen |
|---|---|---|
| 0 | ✅ Abgeschlossen | Analyse + Doku |
| 1 | ✅ Umgesetzt | Condition-Parser (&&, ||, !, Klammern, outcome-Alias) |
| 2 | ✅ Umgesetzt | Output-Vereinheitlichung (status/outcome/gate_status via Runner) |
| 3 | ✅ Umgesetzt | Increment-Lifecycle (ALL_COMPLETED, all_increments_completed) |
| 4 | ✅ Umgesetzt | Risk-Classifier (status=CLASSIFIED, hitl_required) |
| 5 | ✅ Umgesetzt | agent_blocker_resolver + Registry + node_recovery_applier + FactoryRecoveryContributor |
| 6 | ✅ Umgesetzt | Condition-Validierung (Syntax + Node-Referenzen) in GraphCompiler |
| 7 | ✅ Umgesetzt | ConditionEvaluatorTruthTable (12), GraphConditionValidation (4), RecoveryApplier (4), DeterministicFactory (+1), RecoveryRouting (10), GreenfieldIncrementState (6), PatchApplierGuard (5) |
