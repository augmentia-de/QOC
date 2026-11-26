# 05 — Workflow-Übersicht: `wf_greenfield_01_14`

> **Status:** implementiert (Konfiguration), Run-getestet bis Node 12
> **Quelle der Wahrheit:** [`qoc-config/wf_greenfield_01_14.json`](../../../qoc-config/wf_greenfield_01_14.json)
> **Lesereihenfolge:** nach [09 Error-Handling](09-error-handling.md)
> **Abhängig:** [06 Agents](06-agent-definitions.md), [08 Nodes](08-deterministic-nodes.md), [13 Subworkflows](13-subworkflows.md)

## 1. Metadaten

| Feld | Wert |
|---|---|
| `id` | `wf_greenfield_01_14` |
| `name` | Greenfield 01-14 – Combined |
| `version` | `0.1.0` |
| `status` | `draft` |
| `ownerId` | `factory` |
| Nodes | **30** |
| Edges | **51** |
| Agent-Nodes | 4 (`n_contracts`, `n_build_loop`, `n_quality`, `n_pr_doc`) |
| Deterministische Nodes | 15 |
| Decision-Nodes | 3 |
| HITL-Nodes | 3 |
| Subworkflow-Nodes | 2 |
| End-Nodes | 4 |
| Start-Node | 1 |

Der Orchestrator-Systemprompt (Workflow-Ebene):

> „Validate and slice specs first, scaffold deterministically, freeze
> contracts before code, build incrementally with patch guards, and verify
> via the 6-stage cascade."

## 2. Die 6 Phasen

```mermaid
flowchart LR
    P0["Phase 0<br/>Intake & Analyse"]
    P1["Phase 1<br/>Scaffolding"]
    P2["Phase 2<br/>Contract Design"]
    P3["Phase 3<br/>Domain Build Loop"]
    P4["Phase 4<br/>Test Authoring"]
    P5["Phase 5<br/>Quality & Verify"]
    P6["Phase 6<br/>Delivery"]
    P0 --> P1 --> P2 --> P3 --> P4 --> P5 --> P6
```

| Phase | Nodes | Ziel | Ausstieg |
|---|---|---|---|
| 0 | `n_intake`, `n_slicer`, `n_assets` | Auftrag prüfen, Spec schneiden, Assets finden | `ANALYZED` |
| 1 | `n_scaffold`, `n_rewrite`, `n_snapshot` | Lauffähiges Gerüst + Test-Baseline | `SNAPSHOT_CREATED` |
| 2 | `n_contracts`, `decision_contract_risk`, `n_hitl_contracts`, `n_apply_contracts`, `n_contract_validate`, `n_increment_dispatcher` | Verträge einfrieren vor Code | `DISPATCHED` |
| 3 | `n_build_loop`, `n_apply_code` | Inkremente implementieren | `PATCH_APPLIED` |
| 4 | `n_tests` (`sub_test_authoring`) | Tests erzeugen + prüfen | `SUCCESS` |
| 5 | `n_quality`, `n_fast_probe`, `n_verify` (`sub_verification_cascade`), `decision_verification`, `decision_escalation`, `n_hitl_escalation` | Review + 6-Stufen-Gate + Recovery | `gate_status == PASS` |
| 6 | `n_risk`, `n_hitl_pr`, `n_pr_doc`, `n_audit`, `n_telemetry` | Risiko, PR, Audit, Telemetrie | `PR_CREATED` |

## 3. Vollständige Node-Tabelle

Legende: **Typ** = `data.type` (ReactFlow-Node-Typ). **Ref** = `agentRef`,
`mcpTool` oder `workflowRef`. **Ctx** = `contextRefs` (zusätzliche
Node-Inputs). **Iter** = `maxIterations`.

| # | Node-ID | Typ | Ref | Ctx | Iter | Aufgabe |
|---|---|---|---|---|---|---|
| 1 | `n_intake` | `node_policy_intake_validator` | — | — | — | Job-Descriptor validieren, Initial-Risiko |
| 2 | `n_slicer` | `node_spec_completeness_and_slicer` | — | `n_intake` | — | Spec-Vollständigkeit, Increment-Plan |
| 3 | `n_assets` | `node_shared_asset_discovery` | — | — | — | Shared Libs, BOMs, Reuse-Kandidaten |
| 4 | `n_scaffold` | `node_deterministic_scaffolder` | — | `n_assets` | — | Projektgerüst rendern |
| 5 | `n_rewrite` | `node_openrewrite_executor` | — | — | — | OpenRewrite-Rezepte |
| 6 | `n_snapshot` | `node_test_integrity_snapshot` | — | — | — | Test-Baseline (SHA-256) |
| 7 | `n_contracts` | `agent` | `agent_contract_designer` | `n_slicer`,`n_assets`,`n_intake` | **3** | OpenAPI/Avro/Flyway/Transaction-Plan |
| 8 | `decision_contract_risk` | `decision` | — | — | — | HIGH_RISK → HITL |
| 9 | `n_hitl_contracts` | `hitl` | — | — | — | Vertrags-Freigabe |
| 10 | `n_apply_contracts` | `node_patch_applier` | — | — | — | Contract-Bundle anwenden |
| 11 | `n_contract_validate` | `node_contract_validator` | — | — | — | OpenAPI/Avro/SQL Dry-Run |
| 12 | `n_increment_dispatcher` | `node_increment_dispatcher` | — | — | — | Nächstes PLANNED-Inkrement |
| 13 | `n_build_loop` | `agent` | `agent_domain_builder` | `n_slicer`,`n_contracts`,`n_assets` | **36** | Inkrement implementieren |
| 14 | `n_apply_code` | `node_patch_applier` | — | — | — | Code-Diff anwenden |
| 15 | `n_tests` | `subworkflow` | `sub_test_authoring` | `n_slicer`,`n_scaffold`,`n_build_loop` | — | Tests erzeugen/prüfen |
| 16 | `n_quality` | `agent` | `agent_quality_evaluator` | `n_build_loop`,`n_tests` | **2** | Evaluator-Optimizer-Review |
| 17 | `n_fast_probe` | `node_gate_compile_and_unit` | — | — | — | Schneller Compile/Unit-Check |
| 18 | `n_verify` | `subworkflow` | `sub_verification_cascade` | `n_build_loop`,`n_tests`,`n_quality` | — | 6-Stufen-Gate |
| 19 | `decision_verification` | `decision` | — | — | — | Gate-Ergebnis routen |
| 20 | `n_risk` | `node_policy_risk_classifier` | — | `n_contracts`,`n_verify` | — | Risiko + Reviewer |
| 21 | `n_hitl_pr` | `hitl` | — | — | — | Finale PR-Freigabe |
| 22 | `n_pr_doc` | `agent` | `agent_pr_documenter` | `n_verify`,`n_contracts`,`n_slicer` | **1** | PR-Text |
| 23 | `n_audit` | `node_audit_logger_and_pr_creator` | — | `n_pr_doc` | — | Audit-Log + PR |
| 24 | `n_telemetry` | `node_telemetry_collector` | — | — | — | Metriken |
| 25 | `decision_escalation` | `decision` | — | — | — | Budget/HITL/Escalation |
| 26 | `n_hitl_escalation` | `hitl` | — | — | — | Menschliche Rettung |
| 27 | `end_policy_rejected` | `end` | — | — | — | Policy-Verstoß |
| 28 | `end_awaiting_input` | `end` | — | — | — | Spec unvollständig |
| 29 | `end_non_retryable` | `end` | — | — | — | Harter Fehler |
| 30 | `end_success_with_changes` | `end` | — | — | — | Erfolgreich |

## 4. Vollständige Edge-Tabelle (51)

Bedingungen sind **deterministisch** (kein LLM). Details zur Auswertung:
[09 Error-Handling](09-error-handling.md) §6.

### 4.1 Intake & Analyse

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e1` | `n_intake` | `n_slicer` | `status == 'VALID'` |
| `e1b` | `n_intake` | `end_policy_rejected` | `status == 'REJECTED_POLICY'` |
| `e1c` | `n_intake` | `end_awaiting_input` | `status == 'MISSING_INPUT'` |
| `e2` | `n_slicer` | `n_assets` | `outcome == 'SPEC_COMPLETE'` |
| `e2b` | `n_slicer` | `end_awaiting_input` | `outcome == 'SPEC_INCOMPLETE'` |
| `e5` | `n_assets` | `n_scaffold` | `outcome == 'ANALYZED'` |

### 4.2 Scaffolding

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e3` | `n_scaffold` | `n_rewrite` | `status == 'SCAFFOLDED'` |
| `e4` | `n_rewrite` | `n_snapshot` | `status == 'APPLIED_WITH_CHANGES' \|\| status == 'NO_CHANGES_NEEDED'` |
| `e5b` | `n_snapshot` | `n_contracts` | `status == 'SNAPSHOT_CREATED'` |

### 4.3 Contract Design

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e7` | `n_contracts` | `decision_contract_risk` | (default) |
| `e7a` | `decision_contract_risk` | `n_apply_contracts` | `outcome == 'CONTRACT_DEFINED' && risk_tier != 'HIGH_RISK'` |
| `e7b` | `decision_contract_risk` | `n_hitl_contracts` | `outcome == 'HIGH_RISK_CHANGE' \|\| risk_tier == 'HIGH_RISK'` |
| `e7c` | `n_hitl_contracts` | `n_apply_contracts` | `status == 'APPROVED'` |
| `e7d` | `n_hitl_contracts` | `end_policy_rejected` | `status == 'REJECTED'` |
| `e8` | `n_apply_contracts` | `n_contract_validate` | `status == 'PATCH_APPLIED'` |
| `e8_fail` | `n_apply_contracts` | `end_non_retryable` | `status == 'PATCH_REJECTED'` |
| `e8b` | `n_contract_validate` | `n_increment_dispatcher` | `status == 'VALID'` |
| `e8c` | `n_contract_validate` | `n_contracts` | `status == 'INVALID' && contract_retries < 2` |
| `e8d` | `n_contract_validate` | `end_non_retryable` | `status == 'INVALID' && contract_retries >= 2` |
| `e8e` | `n_increment_dispatcher` | `n_build_loop` | `status == 'DISPATCHED'` |

### 4.4 Build & Test Loop

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e9` | `n_build_loop` | `n_apply_code` | `outcome == 'PATCH_READY'` |
| `e9b` | `n_build_loop` | `end_non_retryable` | `outcome == 'BLOCKED'` ⚠️ siehe [16](16-blocker-recovery.md) |
| `e10` | `n_apply_code` | `n_tests` | `status == 'PATCH_APPLIED'` |
| `e10_fail` | `n_apply_code` | `end_non_retryable` | `status == 'PATCH_REJECTED'` |
| `e11` | `n_tests` | `n_quality` | `status == 'SUCCESS'` |
| `e11_fail` | `n_tests` | `end_non_retryable` | `status == 'FAIL'` |
| `e12` | `n_quality` | `n_build_loop` | `outcome == 'NEEDS_REFACTORING' && retries < 2` |
| `e12b` | `n_quality` | `decision_escalation` | `outcome == 'NEEDS_REFACTORING' && retries >= 2` |
| `e13` | `n_quality` | `n_fast_probe` | `outcome == 'ACCEPTABLE'` |
| `e14` | `n_fast_probe` | `n_build_loop` | `status == 'FAIL' && retries < 2` |
| `e14b` | `n_fast_probe` | `decision_escalation` | `status == 'FAIL' && retries >= 2` |
| `e15` | `n_fast_probe` | `n_increment_dispatcher` | `status == 'PASS' && !all_increments_completed` |
| `e16` | `n_fast_probe` | `n_verify` | `status == 'PASS' && all_increments_completed` |

### 4.5 Verification & Escalation

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e17` | `n_verify` | `decision_verification` | (default) |
| `e17a` | `decision_verification` | `n_risk` | `gate_status == 'PASS'` |
| `e17b` | `decision_verification` | `end_non_retryable` | `gate_status == 'FAIL_HARD'` |
| `e18` | `decision_verification` | `n_tests` | `FAIL_RECOVERABLE && failed_stage ∈ {TEST_SMELL, COVERAGE} && budget_ok && fingerprint_count < 2 && !ping_pong` |
| `e18b` | `decision_verification` | `n_build_loop` | `FAIL_RECOVERABLE && failed_stage ∉ {TEST_SMELL, COVERAGE} && budget_ok && fingerprint_count < 2 && !ping_pong` |
| `e18c` | `decision_verification` | `decision_escalation` | `FAIL_RECOVERABLE && (!budget_ok \|\| fingerprint_count >= 2 \|\| ping_pong)` |
| `e_esc1` | `decision_escalation` | `n_build_loop` | `budget_ok && fingerprint_count < 2` |
| `e_esc2` | `decision_escalation` | `n_hitl_escalation` | `!budget_ok && fingerprint_count >= 2` |
| `e_esc3` | `decision_escalation` | `end_non_retryable` | (default) |
| `e_esc4` | `n_hitl_escalation` | `n_build_loop` | `status == 'APPROVED'` |
| `e_esc5` | `n_hitl_escalation` | `end_policy_rejected` | `status == 'REJECTED'` |

### 4.6 Delivery

| Edge | Quelle | Ziel | Bedingung |
|---|---|---|---|
| `e19a` | `n_risk` | `n_pr_doc` | `status == 'CLASSIFIED' && !hitl_required` |
| `e19b` | `n_risk` | `n_hitl_pr` | `status == 'CLASSIFIED' && hitl_required` |
| `e19c` | `n_hitl_pr` | `n_pr_doc` | `status == 'APPROVED'` |
| `e19d` | `n_hitl_pr` | `end_policy_rejected` | `status == 'REJECTED'` |
| `e20` | `n_pr_doc` | `n_audit` | `outcome == 'PR_DOC_READY'` |
| `e21` | `n_audit` | `n_telemetry` | `status == 'PR_CREATED'` |
| `e22` | `n_telemetry` | `end_success_with_changes` | (default) |

## 5. Graph-Übersicht (vereinfacht)

```mermaid
flowchart TD
    IN[n_intake] -->|VALID| SL[n_slicer]
    IN -->|REJECTED_POLICY| EPR[end_policy_rejected]
    IN -->|MISSING_INPUT| EAI[end_awaiting_input]
    SL -->|SPEC_COMPLETE| AS[n_assets]
    SL -->|SPEC_INCOMPLETE| EAI
    AS --> SC[n_scaffold]
    SC --> RW[n_rewrite]
    RW --> SN[n_snapshot]
    SN --> CT[n_contracts<br/>AGENT]

    CT --> DR{decision_contract_risk}
    DR -->|low/med| AC[n_apply_contracts]
    DR -->|high| HC[n_hitl_contracts]
    HC -->|APPROVED| AC
    HC -->|REJECTED| EPR
    AC --> CV[n_contract_validate]
    CV -->|VALID| ID[n_increment_dispatcher]
    CV -->|INVALID <2| CT
    CV -->|INVALID >=2| ENR[end_non_retryable]
    ID --> BL[n_build_loop<br/>AGENT LOOP]

    BL -->|PATCH_READY| APC[n_apply_code]
    BL -->|BLOCKED| ENR
    APC --> TS[n_tests<br/>SUBWORKFLOW]
    TS --> QU[n_quality<br/>AGENT]
    QU -->|NEEDS_REFACTORING <2| BL
    QU -->|ACCEPTABLE| FP[n_fast_probe]
    FP -->|PASS, more increments| ID
    FP -->|PASS, last| VF[n_verify<br/>SUBWORKFLOW]

    VF --> DV{decision_verification}
    DV -->|PASS| RK[n_risk]
    DV -->|FAIL_HARD| ENR
    DV -->|recoverable| BL
    DV -->|recoverable| TS
    DV -->|exhausted| DE{decision_escalation}
    DE -->|retry| BL
    DE -->|human| HE[n_hitl_escalation]
    HE -->|APPROVED| BL
    HE -->|REJECTED| EPR

    RK -->|no HITL| PD[n_pr_doc<br/>AGENT]
    RK -->|HITL| HP[n_hitl_pr]
    HP -->|APPROVED| PD
    HP -->|REJECTED| EPR
    PD --> AU[n_audit]
    AU --> TE[n_telemetry]
    TE --> ESC[end_success_with_changes]
```

## 6. Bekannte Abweichungen / Schulden

| Punkt | Ist | Soll (Spec) | Referenz |
|---|---|---|---|
| `BLOCKED`-Pfad | direkt `end_non_retryable` | `agent_blocker_resolver` + Re-Scope/HITL | [16](16-blocker-recovery.md) |
| `n_fast_probe` | nur `node_gate_compile_and_unit` | zusätzlich Test-Integrity | [13](13-subworkflows.md) |
| `n_tests`-Subworkflow | 5 Agent-Nodes, keine Guarded-Patch-Zwischenstufe | `agent_test_writer → guarded patch_applier → smell-check` | [13](13-subworkflows.md) §4 |
| `n_increment_dispatcher` | liefert bei „keine offenen Inkremente" weiterhin `DISPATCHED` mit leerer ID | eigener `ALL_COMPLETED`-Status | [08](08-deterministic-nodes.md) §5 |
| 30 Nodes / 51 Edges | im File vorhanden | — | diese Datei |

## 7. Minimalbeispiel: Workflow starten

```bash
# via REST (Engine)
curl -X POST http://localhost:8090/api/workflows/wf_greenfield_01_14/run \
  -H 'Content-Type: application/json' \
  -d '{"input":"<validated_job_descriptor JSON>"}'
```

Der Workflow ist `status: draft` — für Produktion zuerst `published`
setzen (Workflow-API) und die Registry-Validierung laufen lassen
(`graph-compile`).
