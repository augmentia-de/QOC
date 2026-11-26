# 12 — Execution-Flow: 22 Schritte End-to-End

> **Status:** implementiert · reale Laufzeit-Semantik dokumentiert
> **Quelle der Wahrheit:** Kombination aus
> [`wf_greenfield_01_14.json`](../../../qoc-config/wf_greenfield_01_14.json),
> [`WorkflowStepProviderImpl`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowStepProviderImpl.java),
> [`ConditionEvaluator`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ConditionEvaluator.java),
> Event-Log in PostgreSQL (`event`-Tabelle)
> **Lesereihenfolge:** nach [05](05-workflow-overview.md), [08](08-deterministic-nodes.md), [09](09-error-handling.md)
> **Abhängig:** [13 Subworkflows](13-subworkflows.md), [14 Context & Policy](14-context-execution-policy.md)

## 1. Laufzeit-Mechanik (vorab)

### 1.1 Schritt-Schleife

```
getNextNodeId(def, ctx)
   ├─ currentId == null           → start-Node
   ├─ keine ausgehende Edge       → DONE
   ├─ genau eine ausgehende Edge  → dieses Ziel
   └─ mehrere:
        erste Edge, deren condition == true
        sonst: outgoing.get(0)      ← Default/Fallback
```

Danach: Node dispatchen → Ergebnis in `WorkflowContext` schreiben →
`lastResult`/`lastStatus` setzen → Journal-Event → nächster Schritt.

### 1.2 Drei Semantiken, die man kennen muss

1. **Fallback = erste Edge.** Wenn keine Condition matcht, gewinnt die
   Dateireihenfolge. Umsortieren der Edges ändert das Verhalten.
2. **`status` ist nicht der Node-Status**, sondern `ctx.lastStatus`
   (gesetzt aus `structured.status` oder Text `status: X`).
3. **`outcome == '...'` wird nicht geparst** — nur
   `<node>.output.<field> == '...'`, `state.<key> == ...`, `status == ...`.

Details: [09 §6](09-error-handling.md#6-bedingungs-sprache-kritisch-für-error-routing).

## 2. Die 22 Schritte

### Schritt 1 — `n_intake`

| | |
|---|---|
| Typ | `node_policy_intake_validator` |
| Input | Job-Descriptor (JSON) |
| Output | `outcome`, `initial_risk_tier`, `validated_job_descriptor`, … |
| Erfolg | `outcome=VALID` → `n_slicer` |
| Alternativen | `MISSING_INPUT` → `end_awaiting_input`; `REJECTED_POLICY` → `end_policy_rejected` |
| Realität | Action-Node; Edges `e1`/`e1b`/`e1c` nutzen `status`, wird nicht gesetzt → Fallback `e1` |

### Schritt 2 — `n_slicer`

| | |
|---|---|
| Typ | `node_spec_completeness_and_slicer` |
| Input | `validated_job_descriptor`, `service_spec_ref`, `base_package` |
| Output | `increment_plan[]`, `missing_spec_items[]`, `outcome` |
| Erfolg | `SPEC_COMPLETE` → `n_assets` |
| Alternativ | `SPEC_INCOMPLETE` → `end_awaiting_input` |
| Hinweis | liest `service_spec_ref` auch **nested** im Job-Descriptor |

### Schritt 3 — `n_assets`

| | |
|---|---|
| Typ | `node_shared_asset_discovery` |
| Output | `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]` |
| Erfolg | `ANALYZED` → `n_scaffold` |

### Schritt 4 — `n_scaffold`

| | |
|---|---|
| Typ | `node_deterministic_scaffolder` |
| Input | `template_id`, `service_name`, `base_package`, `bom_versions`, `template_root` |
| Output | `outcome`, `scaffolded_files[]`, `initial_archunit_rules[]` |
| Erfolg | `SCAFFOLDED` → `n_rewrite` |
| Fehler | `TEMPLATE_CONFLICT` → (derzeit Fallback `n_rewrite`, sollte End sein) |
| Idempotenz | identische Datei = ok; abweichend = Konflikt |

### Schritt 5 — `n_rewrite`

| | |
|---|---|
| Typ | `node_openrewrite_executor` |
| Output | `outcome`, `applied_recipes[]`, `changed_files[]` |
| Erfolg | `APPLIED_WITH_CHANGES` oder `NO_CHANGES_NEEDED` → `n_snapshot` |
| Ist | Stub/Proxy (kein echter OpenRewrite-Lauf) |

### Schritt 6 — `n_snapshot`

| | |
|---|---|
| Typ | `node_test_integrity_snapshot` |
| Output | `outcome=SNAPSHOT_CREATED`, `baseline_id`, `aggregate_test_sha256`, `test_file_hashes[]`, `active_test_count`, `existing_disabled_count` |
| Datei | `<workspace>/test_integrity_baseline.json` |
| Erfolg | → `n_contracts` |

### Schritt 7 — `n_contracts` (Agent)

| | |
|---|---|
| Typ | `agent`, `agent_contract_designer`, `maxIterations=3` |
| ContextRefs | `n_slicer`, `n_assets`, `n_intake` |
| Output | `outcome`, `risk_tier`, `contract_artifacts[]`, `transaction_boundary_plan`, `rationale` |
| Erfolg | `CONTRACT_DEFINED` → `decision_contract_risk` |
| Hochrisiko | `HIGH_RISK_CHANGE` / `HIGH_RISK` → `n_hitl_contracts` |

### Schritt 8 — `decision_contract_risk`

| | |
|---|---|
| Typ | `decision` |
| Branch A | `n_contracts.output.outcome == 'CONTRACT_DEFINED' && ...` → `n_apply_contracts` |
| Branch B | `... == 'HIGH_RISK_CHANGE' ...` → `n_hitl_contracts` |
| Realität | Decision-Handler prüft Conditions **einzeln**; die `&&`-Ausdrücke
werden als String-Fallback `false` → Default-Target `n_apply_contracts` |

### Schritt 9 — `n_hitl_contracts`

| | |
|---|---|
| Typ | `hitl`, `requiresHumanApproval=true` |
| Bei Freigabe | `APPROVED` → `n_apply_contracts` |
| Bei Ablehnung | `REJECTED` → `end_policy_rejected` |
| Ist | Nur erreichbar, wenn Decision korrekt routet (derzeit selten) |

### Schritt 10 — `n_apply_contracts`

| | |
|---|---|
| Typ | `node_patch_applier` (CONTRACT_BUNDLE) |
| Input | `contract_artifacts[]` aus `n_contracts` |
| Output | `outcome=PATCH_APPLIED`, `patch_status`, `applied_files[]` |
| Erfolg | → `n_contract_validate` |
| Fehler | `PATH_POLICY_VIOLATION` / `PATCH_CONFLICT` |

### Schritt 11 — `n_contract_validate`

| | |
|---|---|
| Typ | `node_contract_validator` |
| Output | `status=VALID|INVALID`, `errors[]` |
| Erfolg | `VALID` → `n_increment_dispatcher` |
| Retry | `INVALID && contract_retries < 2` → `n_contracts` |
| Ende | `INVALID && >= 2` → `end_non_retryable` |

### Schritt 12 — `n_increment_dispatcher`

| | |
|---|---|
| Typ | `node_increment_dispatcher` |
| Input | `increment_plan[]`, `completed_increments[]` |
| Output | `status=DISPATCHED`, `active_increment_id` |
| Erfolg | → `n_build_loop` |
| Problem | liefert auch `DISPATCHED` ohne ID, wenn nichts mehr offen ist |

### Schritt 13 — `n_build_loop` (Agent + Loop)

| | |
|---|---|
| Typ | `agent`, `agent_domain_builder`, `maxIterations=36` |
| ContextRefs | `n_slicer`, `n_contracts`, `n_assets` |
| Output | `outcome ∈ {PATCH_READY, BLOCKED}`, `unified_diff`, `rationale` |
| Erfolg | `PATCH_READY` → `n_apply_code` |
| Blocker | `BLOCKED` → `end_non_retryable` (Edge `e9b`) |
| Realität | `e9b` nutzt `outcome ==`, wird nicht geparst → Fallback `e9` → `n_apply_code` |

### Schritt 14 — `n_apply_code`

| | |
|---|---|
| Typ | `node_patch_applier` (UNIFIED_DIFF) |
| Input | `unified_diff` aus dem Agent-Output |
| Output | `outcome`, `patch_status`, `applied_files[]` |
| Erfolg | `PATCH_APPLIED` → `n_tests` |
| Fehler | `PATCH_CONFLICT` → `end_non_retryable` (Edge `e10_fail`) |
| Realität | Beobachteter Lauf: 4× `PATCH_CONFLICT` → Repeated-Failure-Guard stoppt |

### Schritt 15 — `n_tests` (Subworkflow)

| | |
|---|---|
| Typ | `subworkflow: sub_test_authoring` |
| Input | ContextRefs `n_slicer`, `n_scaffold`, `n_build_loop` |
| Output | Status des Subworkflows (`SUCCESS`/`FAIL`) |
| Erfolg | → `n_quality` |
| Details | [13](13-subworkflows.md) |

### Schritt 16 — `n_quality` (Agent)

| | |
|---|---|
| Typ | `agent`, `agent_quality_evaluator`, `maxIterations=2` |
| ContextRefs | `n_build_loop`, `n_tests` |
| Output | `outcome ∈ {ACCEPTABLE, NEEDS_REFACTORING}`, `findings[]` |
| Erfolg | `ACCEPTABLE` → `n_fast_probe` |
| Rework | `NEEDS_REFACTORING && retries < 2` → `n_build_loop` |
| Eskalation | `retries >= 2` → `decision_escalation` |
| Realität | `outcome ==` nicht geparst → Fallback `e12` (Rework) |

### Schritt 17 — `n_fast_probe`

| | |
|---|---|
| Typ | `node_gate_compile_and_unit` |
| Output | `gate_status`, `failed_stage`, `diagnostics[]` (Gate-Schema) |
| Erfolg | `PASS && !all_increments_completed` → `n_increment_dispatcher` |
| Letztes Inkrement | `PASS && all_increments_completed` → `n_verify` |
| Fehler | `FAIL` → `n_build_loop` (retry) / Eskalation |
| Realität | Edge nutzt `status`, Node setzt `gate_status` → Fallback |

### Schritt 18 — `n_verify` (Subworkflow)

| | |
|---|---|
| Typ | `subworkflow: sub_verification_cascade` |
| ContextRefs | `n_build_loop`, `n_tests`, `n_quality` |
| Output | `gate_status ∈ {PASS, FAIL_RECOVERABLE, FAIL_HARD}`, `failed_stage`, `diagnostics[]` |
| Erfolg | → `decision_verification` |
| Details | [10](10-quality-gates.md), [13](13-subworkflows.md) |

### Schritt 19 — `decision_verification`

| | |
|---|---|
| Typ | `decision` |
| Soll | `PASS` → `n_risk`; `FAIL_HARD` → Ende; `FAIL_RECOVERABLE` → Rework |
| Realität | `n_verify.output.gate_status == 'PASS'` ist die **einzige** korrekt
geparste Bedingung; die `&&`-Ausdrücke scheitern → Fallback `e17a` → `n_risk` |

### Schritt 20 — `n_risk`

| | |
|---|---|
| Typ | `node_policy_risk_classifier` |
| ContextRefs | `n_contracts`, `n_verify` |
| Output | `final_risk_tier`, `required_approver_roles[]`, `triggered_rules[]`, `diagnostics[]` |
| Soll | `CLASSIFIED && !hitl_required` → `n_pr_doc`; `hitl_required` → `n_hitl_pr` |
| Realität | `status`/`hitl_required` werden nicht gesetzt → Fallback `e19a` |

### Schritt 21 — `n_hitl_pr` / `n_pr_doc`

| | |
|---|---|
| `n_hitl_pr` | `hitl` — finale Freigabe (`APPROVED`/`REJECTED`) |
| `n_pr_doc` | `agent`, `agent_pr_documenter`, max 1 Iteration; Output `PR_DOC_READY`, `pr_documentation{title, markdown_body}` |
| Folge | → `n_audit` |

### Schritt 22 — `n_audit` → `n_telemetry` → `end_success_with_changes`

| | |
|---|---|
| `n_audit` | `node_audit_logger_and_pr_creator`; Output `audit_id`, `pr_url`, `diagnostics[]` |
| `n_telemetry` | `node_telemetry_collector`; Output Dauer, Gate-Error-Rate, Smells, Churn, Kosten |
| Ende | `end_success_with_changes` (bedingungslos) |

## 3. Sequenzdiagramm (Happy Path)

```mermaid
sequenceDiagram
    autonumber
    participant O as Orchestrator
    participant N as Deterministic Node
    participant A as Agent
    participant G as Gate
    participant H as Human

    O->>N: n_intake
    N-->>O: VALID
    O->>N: n_slicer
    N-->>O: SPEC_COMPLETE + increment_plan
    O->>N: n_assets
    N-->>O: ANALYZED
    O->>N: n_scaffold
    N-->>O: SCAFFOLDED
    O->>N: n_rewrite
    N-->>O: APPLIED/NO_CHANGES
    O->>N: n_snapshot
    N-->>O: SNAPSHOT_CREATED
    O->>A: n_contracts
    A-->>O: CONTRACT_DEFINED
    O->>N: n_apply_contracts
    N-->>O: PATCH_APPLIED
    O->>N: n_contract_validate
    N-->>O: VALID
    O->>N: n_increment_dispatcher
    N-->>O: DISPATCHED
    loop pro Inkrement
        O->>A: n_build_loop
        A-->>O: PATCH_READY
        O->>N: n_apply_code
        N-->>O: PATCH_APPLIED
        O->>A: n_tests (Subworkflow)
        A-->>O: SUCCESS
        O->>A: n_quality
        A-->>O: ACCEPTABLE
        O->>G: n_fast_probe
        G-->>O: PASS
    end
    O->>G: n_verify (6 Gates)
    G-->>O: PASS
    O->>N: n_risk
    N-->>O: CLASSIFIED
    opt HITL
        O->>H: n_hitl_pr
        H-->>O: APPROVED
    end
    O->>A: n_pr_doc
    A-->>O: PR_DOC_READY
    O->>N: n_audit
    N-->>O: PR_CREATED
    O->>N: n_telemetry
    O->>O: end_success_with_changes
```

## 4. Reale Laufspur (DB-Event-Log, 2026-11-24)

Auszug aus `event` (`aggregate_id = ses_39a8…`), rückwärts gelesen:

```
n_increment_dispatcher  COMPLETED  "DISPATCHED"
n_contract_validate     COMPLETED  "VALID"
n_apply_contracts       COMPLETED  "PATCH_APPLIED"
n_build_loop            COMPLETED  "Session … LLM response: …"
n_apply_code            FAILED     "PATCH_CONFLICT"  (4×)
→ WorkflowNodeFailed: "Repeated identical failure at node 'n_apply_code';
   aborting to ask for input: PATCH_CONFLICT"
```

**Interpretation:**

1. Der Vorbau (Intake → Contracts) funktionierte.
2. `n_build_loop` lieferte einen Output, aber keinen anwendbaren Diff.
3. `n_apply_code` scheiterte 4× mit `PATCH_CONFLICT`.
4. Der Fingerprint-Guard stoppte korrekt.
5. Es gab **keine** Recovery (kein Re-Scope, kein HITL) — genau der Blocker
   aus [16](16-blocker-recovery.md).

## 5. Ablauf-Varianten

### 5.1 Contract zu Riskant

```
n_contracts → decision_contract_risk → n_hitl_contracts
   APPROVED → n_apply_contracts
   REJECTED → end_policy_rejected
```

### 5.2 Contract ungültig

```
n_contract_validate --INVALID, <2--> n_contracts
n_contract_validate --INVALID, >=2--> end_non_retryable
```

### 5.3 Quality-Rework

```
n_quality --NEEDS_REFACTORING, <2--> n_build_loop
n_quality --NEEDS_REFACTORING, >=2--> decision_escalation
```

### 5.4 Verification-Rework

```
n_verify --PASS--> n_risk
n_verify --FAIL_HARD--> end_non_retryable
n_verify --FAIL_RECOVERABLE--> n_tests | n_build_loop | decision_escalation
```

### 5.5 Blocker (Ist — fehlerhaft)

```
n_build_loop --BLOCKED--> (soll) end_non_retryable
                       → (ist) n_apply_code → PATCH_CONFLICT → Guard-Stop
```

## 6. Timing / Kosten (Richtwerte)

| Phase | Dauer | Tokens | Kosten |
|---|---|---|---|
| Intake–Snapshot | Sekunden | ~0 | ~0 |
| Contracts | 1–3 min | ~20–30k | ~$0.10–0.30 |
| Build-Loop (pro Inkrement) | 2–6 min | ~20–60k | ~$0.20–0.80 |
| Tests | 1–4 min | ~15–30k | ~$0.10–0.40 |
| Verify (6 Gates) | 1–10 min | ~0 | ~0 |
| Delivery | < 1 min | ~5k | ~$0.05 |

Gesamtbudget: 450k Tokens / $15 / 2400 s ([09](09-error-handling.md) §7).

## 7. Checkliste für neue Schritte

- [ ] Node-Typ im Registry + `GraphCompiler` gültig.
- [ ] `status` **oder** `outcome` — aber Condition passend dazu.
- [ ] Condition-Syntax aus [09 §6](09-error-handling.md) verwenden.
- [ ] Bei mehreren ausgehenden Edges: Default-Edge **bewusst** als erste setzen.
- [ ] `contextRefs` für Multi-Source-Nodes.
- [ ] `NodeResult.globalStatus` + `errorCode` setzen.
- [ ] Journal-Event prüfen (`WorkflowNodeStarted/Completed/Failed`).
- [ ] HITL-Node für irreversible Schritte.
