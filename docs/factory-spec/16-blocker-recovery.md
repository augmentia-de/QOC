# 16 — Blocker-Recovery: Diagnose, Zielbild, Umsetzungsplan

> **Status:** Phasen A–D umgesetzt (2026-11-26); **U1–U9 geschlossen** (2026-11-27)
> **Quelle der Wahrheit:**
> [`docs/blocker-analysis.md`](../blocker-analysis.md),
> [`docs/factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md),
> [`ConditionEvaluator`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ConditionEvaluator.java),
> [`WorkflowStepProviderImpl`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`DefaultNodeDispatcher`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java)
> **Lesereihenfolge:** nach [09](09-error-handling.md), [12](12-execution-flow.md)
> **Abhängig:** [06](06-agent-definitions.md), [08](08-deterministic-nodes.md), [10](10-quality-gates.md)

## 1. Symptom

Testlauf `ses_39a8e3a6…` (2026-11-24):

```
n_increment_dispatcher  COMPLETED  DISPATCHED
n_build_loop            COMPLETED  (LLM-Output)
n_apply_code            FAILED     PATCH_CONFLICT   (4×)
→ "Repeated identical failure at node 'n_apply_code';
   aborting to ask for input: PATCH_CONFLICT"
```

Der Domain Builder meldete faktisch `BLOCKED` (fehlende JPA/Flyway/
PostgreSQL-Dependencies), aber der Workflow hatte **keinen** Recovery-Pfad.
Er lief in `n_apply_code`, scheiterte wiederholt und wurde vom
Fingerprint-Guard gestoppt.

## 2. Ursachen (verifiziert im Code)

### U1 — `outcome == '...'` wird nicht ausgewertet

`ConditionEvaluator.evalComparison` kennt nur:

- `status` / `lastStatus`
- `state.<key>`
- `<node>.output[.<field>]`
- Legacy: `contains:`, `equals:`, `truthy:`, …

`outcome` ist **keine** erkannte linke Seite → `null` → Fallback auf
String-Legacy → `false`.

**Folge:** `e9b` (`outcome == 'BLOCKED'`) ist wirkungslos.

### U2 — Fallback wählt die erste Edge

`WorkflowStepProviderImpl.getNextNodeId`:

```java
for (Edge e : outgoing) {
    if (condition != null && ConditionEvaluator.matches(...)) return e.target();
}
return outgoing.get(0).target();   // ← Default
```

**Folge:** `n_build_loop` geht immer zu `n_apply_code` (erste Edge `e9`),
auch bei `BLOCKED`.

### U3 — `status == '...'` findet kein Feld

`lastStatus` wird nur gesetzt aus:

- `structured["status"]`, oder
- Textmuster `status: X`.

Nodes wie `node_patch_applier` setzen `outcome`/`patch_status`, aber **kein**
`status`. `node_deterministic_scaffolder`, `node_openrewrite_executor`,
`node_test_integrity_snapshot`, `node_policy_risk_classifier`,
`node_audit_logger_and_pr_creator` ebenfalls nicht.

**Folge:** `e3`, `e4`, `e5b`, `e8`, `e10`, `e19a/b`, `e21` matchen nicht.

### U4 — Boolesche Conditions werden nicht geparst

`e18`/`e18b`/`e18c`/`e7a`/`e19a` enthalten `&&`, `||`, `!`.
Der Evaluator vergleicht die **ganze** linke Seite als String; das scheitert.

**Folge:** Verification-Routing (`FAIL_RECOVERABLE` → Rework) und
Risk-Routing (`HIGH_RISK` → HITL) sind unwirksam.

### U5 — Subworkflow-Ergebnis wird verdeckt

`handleSubworkflow` liefert Metadaten (`subworkflow`, `runId`, `sessionId`,
`failed`, `paused`); der Runner überschreibt den Node-Output damit. Das
fachliche Ergebnis (`gate_status`) ist danach **nicht** mehr unter
`n_verify.output` erreichbar.

**Folge:** `decision_verification` kann `PASS` nie sicher erkennen.

### U6 — Risk-Output ohne `hitl_required`

`PolicyRiskClassifier` setzt `final_risk_tier`, `required_approver_roles`,
`triggered_rules`, `diagnostics` — aber **nicht** `status=CLASSIFIED` und
**nicht** `hitl_required`.

**Folge:** `n_hitl_pr` ist unerreichbar.

### U7 — Kein Triage-Agent

Es gibt keinen `agent_blocker_resolver`. `agent_gap_fixer` ist für
Compiler/Test-Fixes gedacht und nicht in den Greenfield-Workflow verdrahtet.

### U8 — `all_increments_completed` fehlt

`n_increment_dispatcher` liefert `DISPATCHED` auch ohne offenes Inkrement;
`all_increments_completed` wird nirgends deterministisch berechnet.

> **Behoben (2026-11-27):** `n_increment_dispatcher` hat jetzt eine zweite
> ausgehende Kante `outcome == 'ALL_COMPLETED' → end_success_with_changes`.
> `handleSubworkflow` propagiert das Subworkflow-Ergebnis per
> `mergeSubworkflowResult`; `n_tests`-Fehlerpfade prüfen
> `n_tests.output.failed`.

**Folge:** Der Build-Loop kann endlos weiterlaufen (bis Budget/Fingerprint).

## 3. Zielbild (4-Stufen-Pyramide)

```
Node-Fehler/Blocker
   │
   ▼
Stufe 1  Deterministischer Guard
         Hard-Stop: ERR_REWARD_HACKING, ERR_POLICY_VIOLATION, Secret-Leak
         Soft: Fingerprint, Budget, Ping-Pong
   │
   ▼ (recoverable)
Stufe 2  Triage-Agent `agent_blocker_resolver` (read-only)
         Klassifiziert: CODE_OR_TEST_DEFECT | CONTRACT_OR_SCHEMA_MISMATCH |
                        MISSING_DEPENDENCY_OR_ENV | SCOPE_OR_SPEC_AMBIGUITY |
                        RESOURCE_OR_BUDGET_LIMIT | SECURITY_OR_INTEGRITY_VIOLATION
         Entscheidet: REPAIR | RESCOPE | NEEDS_HUMAN | UNRECOVERABLE
   │
   ├─ REPAIR/RESCOPE ──► Stufe 3  Recovery-Applier + Rücksprung
   └─ NEEDS_HUMAN ─────► Stufe 4  HITL mit Optionen
```

### 3.1 Blocker-Taxonomie

| Klasse | Auslöser | Strategie | Zuständig |
|---|---|---|---|
| `CODE_OR_TEST_DEFECT` | Compiler, Tests, ArchUnit, N+1, Smells | **REPAIR** | `agent_gap_fixer` / Builder |
| `CONTRACT_OR_SCHEMA_MISMATCH` | OpenAPI/Avro/SQL ungültig, Inkrement ≠ Vertrag | **REPAIR/RESCOPE** | `agent_contract_designer` |
| `MISSING_DEPENDENCY_OR_ENV` | fehlende Maven-Dependency, DB-Feature | **RESCOPE/CLARIFY** | HITL für Build-Änderung |
| `SCOPE_OR_SPEC_AMBIGUITY` | widersprüchliche Spec, zu großes Inkrement | **RESCOPE/CLARIFY** | HITL |
| `RESOURCE_OR_BUDGET_LIMIT` | Token/Kosten/Iterationen | **CLARIFY** | `decision_escalation` |
| `SECURITY_OR_INTEGRITY_VIOLATION` | Reward Hacking, Secret, Pfadverletzung | **ABORT** | Guard |

### 3.2 `BlockerResolutionHandoff` (Ziel-Schema)

```json
{
  "outcome": "REPAIR | RESCOPE | NEEDS_HUMAN | UNRECOVERABLE",
  "blocker_class": "MISSING_DEPENDENCY_OR_ENV",
  "target_node": "n_increment_dispatcher",
  "recovery_plan": {
    "action": "UPDATE_INCREMENT_SCOPE",
    "increment_id": "INC-01",
    "mutations": {
      "layer_focus": ["DOMAIN"],
      "deferred_layers": ["PERSISTENCE"],
      "follow_up_action": "REQUEST_DEPENDENCY_APPROVAL"
    },
    "remediation_instructions": "Implementiere zuerst das reine Domänenmodell ohne JPA/Flyway."
  },
  "hitl_request": {
    "title": "Fehlende Persistence-Dependencies in pom.xml",
    "severity": "MEDIUM",
    "options": [
      { "option_id": "APPROVE_DEPS", "label": "Dependencies ergänzen", "resume_target": "n_scaffold" },
      { "option_id": "RESCOPE_DOMAIN", "label": "Nur DOMAIN umsetzen", "resume_target": "n_build_loop" },
      { "option_id": "ABORT", "label": "Lauf abbrechen", "resume_target": "end_policy_rejected" }
    ]
  },
  "rationale": "INC-01 verlangt PERSISTENCE, aber pom.xml enthält keine DB-Starter."
}
```

## 4. Umsetzungsplan (5 Phasen)

### Phase A — Condition-Engine ertüchtigen (Voraussetzung)

**Ziel:** Conditions müssen das tun, was sie sagen.

1. `outcome` als Alias auf den letzten strukturierten Output
   (`lastStructuredResult.outcome`).
2. Boolescher Mini-Parser für `&&`, `||`, `!`, Klammern.
3. Optional: `<node>.output.<field> == <zahl|bool>` typisiert.
4. **Unbekannte linke Seite = harter Validierungsfehler** beim Graph-Load
   (nicht still `false`).

**Tests:** `ConditionEvaluatorTest` erweitern (Wahrheitstafeln),
`GraphCompiler`-Validierung für unbekannte Pfade.

### Phase B — Output-Vereinheitlichung

1. Jeder deterministische Node setzt **`status`** (kanonisch) **und**
   `outcome` (fachlich).
2. `NodeResult.text` = `status`.
3. Subworkflow: `structured.putAll(execution.result())` (Map) bzw.
   `structured.put("result", execution.result())`.

**Tests:** `NodeDataContractTest`, `StrictResolutionNodeSetTest`,
Subworkflow-Propagationstest.

### Phase C — Recovery-Agent + Graph

1. `qoc-config/agents/agent_blocker_resolver.json` ✅ erstellt (read-only, jsonOutput,
   Schema = `BlockerResolutionHandoff`).
2. `qoc-config/agents/agent_recovery_applier`? **Nein** — deterministisch:
   `node_recovery_applier` (State-Mutationen, keine Dateien).
3. Graph-Änderungen in `wf_greenfield_01_14.json` ✅ (31 Nodes, 54 Edges):

| Von | Nach | Bedingung |
|---|---|---|
| `n_build_loop` | `n_blocker_handler` | `outcome == 'BLOCKED'` |
| `n_apply_code` | `n_blocker_handler` | `status == 'PATCH_REJECTED'` |
| `n_contract_validate` | `n_blocker_handler` | `status == 'INVALID'` (nach 2 Retries) |
| `n_quality` | `n_blocker_handler` | `outcome == 'NEEDS_REFACTORING'` (nach 2) |
| `n_blocker_handler` | `n_increment_dispatcher` | `outcome == 'RESCOPED'` |
| `n_blocker_handler` | `n_hitl_escalation` | `outcome == 'NEEDS_HUMAN'` |
| `n_blocker_handler` | `end_non_retryable` | `outcome == 'UNRECOVERABLE'` |

4. Guardrails:
   - `recovery_count` pro Inkrement (State), `>= 2` → `NEEDS_HUMAN`.
   - Harte Klassen (`SECURITY…`) direkt `end_policy_rejected`.

### Phase D — Risk/HITL reparieren

1. `PolicyRiskClassifier` setzt `status=CLASSIFIED` und `hitl_required`
   (aus `final_risk_tier == HIGH_RISK` oder Trigger-Regeln).
2. `decision_verification` nutzt `n_verify.output.gate_status` (nach Phase B
   verfügbar).
3. `budget_ok`/`fingerprint_count`/`ping_pong` zentral im Runner in den
   Gate-Output schreiben.

### Phase E — Increment-Lifecycle

1. `IncrementDispatcher` liefert `ALL_COMPLETED` (eigener Status) statt
   `DISPATCHED` ohne ID.
2. `all_increments_completed` als State-Key setzen.
3. `completed_increments` aus `n_apply_code`-Erfolgen fortschreiben.

## 5. Akzeptanzkriterien

| # | Szenario | Erwartung |
|---|---|---|
| 1 | `n_build_loop` → `BLOCKED` | `n_blocker_handler` läuft, Klassifikation + Plan |
| 2 | `MISSING_DEPENDENCY` | `NEEDS_HUMAN` → `n_hitl_escalation` |
| 3 | `SCOPE_TOO_BROAD` | `RESCOPED` → `n_increment_dispatcher` mit angepasstem `layer_focus` |
| 4 | `UNRECOVERABLE` | `end_non_retryable` |
| 5 | 2× Recovery ohne Erfolg | `NEEDS_HUMAN` (kein dritter Versuch) |
| 6 | `FAIL_HARD` im Gate | `end_non_retryable` (nicht `n_risk`) |
| 7 | `FAIL_RECOVERABLE` (Coverage) | `n_tests` (nicht `n_risk`) |
| 8 | `HIGH_RISK` | `n_hitl_pr` |
| 9 | alle Inkremente fertig | `ALL_COMPLETED` → `n_verify` |
| 10 | `ERR_REWARD_HACKING` | sofort `POLICY_REJECTED`, kein Recovery |

## 6. Teststrategie

| Test | Inhalt |
|---|---|
| `ConditionEvaluatorTruthTableTest` | `&&`, `\|\|`, `!`, Klammern, `outcome` |
| `GraphConditionValidationTest` | unbekannte Pfade = Load-Fehler |
| `BlockerResolverSchemaTest` | Agent-Output gegen Schema |
| `RecoveryRoutingTest` | 10 Akzeptanzszenarien als Graph-Tests |
| `SubworkflowResultPropagationTest` | `gate_status` sichtbar |
| `RiskClassifierHitlTest` | `hitl_required` korrekt |
| `IncrementCompletionTest` | `ALL_COMPLETED` |

## 7. Risiken

| Risiko | Auswirkung | Gegenmaßnahme |
|---|---|---|
| Condition-Parser ändert Bestandsverhalten | andere Workflows routen neu | Feature-Flag + Tests aller Workflows |
| Recovery-Agent halluziniert Re-Scope | falsche Inkremente | deterministischer Applier validiert Mutationen |
| Endlosschleife Recovery | Kosten | `recovery_count >= 2` + Budget |
| HITL-Flut | Betrieb | nur `NEEDS_HUMAN`-Klassen, Rest automatisch |
| Graph-Änderung bricht Edges | Lauf hängt | GraphCompiler + Edge-Validierung |

## 8. Reihenfolge (kritischer Pfad)

```
A (Condition-Engine)
  └─► B (Output-Vereinheitlichung)
        ├─► D (Risk/HITL)
        ├─► E (Increment-Lifecycle)
        └─► C (Recovery-Agent + Graph)
                └─► Tests + Doku
```

**A und B sind Voraussetzung für alles andere.** Ohne sie bleibt jede
Recovery-Edge unwirksam.

## 9. Aufwand (Schätzung)

| Phase | Aufwand |
|---|---|
| A | 2–3 Tage |
| B | 1–2 Tage |
| C | 2–3 Tage |
| D | 1 Tag |
| E | 1 Tag |
| Tests/Doku | 2 Tage |
| **Summe** | **~9–12 Tage** |

## 10. Referenzen

- [`../blocker-analysis.md`](../blocker-analysis.md) — erste Analyse
- [`../factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md) — Architektur-Entwurf
- [`../factory/opencode-analyse-verbesserungen.md`](../factory/) — verwandte Ideen (falls vorhanden)
