# 05 — Workflow-Übersicht: `wf_greenfield_01_14`

> **Status:** implementiert (Konfiguration), graph-validiert (`valid: true`)
> **Quelle der Wahrheit:** [`qoc-config/wf_greenfield_01_14.json`](../../../qoc-config/wf_greenfield_01_14.json)
> **Letzte Synchronisation:** 2026-11-27 — Graph aus dem Rückbau `99bc2e3` wiederhergestellt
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
| Nodes | **32** |
| Edges | **52** |
| Agent-Nodes | 4 (`n_contracts`, `n_build_loop`, `n_blocker_handler`, `n_pr_doc`) |
| Deterministische Nodes | 15 (alle `node_*`-Typen, inkl. 3× `node_patch_applier`) |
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
| 2 | `n_contracts`, `decision_contract_risk`, `n_hitl_contracts`, `n_apply_contracts`, `n_context_writer`, `n_contract_validate`, `n_increment_dispatcher` | Verträge einfrieren vor Code | `DISPATCHED` / `ALL_COMPLETED` |
| 3 | `n_build_loop`, `n_apply_code`, `n_blocker_handler` | Inkremente implementieren + Blocker-Recovery | `PATCH_APPLIED` |
| 4 | `n_tests` (`sub_test_authoring`) | Tests erzeugen + prüfen | `failed == false` |
| 5 | `n_fast_probe`, `n_verify` (`sub_verification_cascade`), `decision_verification`, `decision_escalation`, `n_hitl_escalation` | Compile-Gate + 6-Stufen-Gate + Recovery | `failed == false` |
| 6 | `n_risk`, `n_hitl_pr`, `n_pr_doc`, `n_audit`, `n_telemetry` | Risiko, PR, Audit, Telemetrie | `PR_CREATED` |

> **Geändert gegenüber dem Stand vom 24.11.:** `n_quality` entfällt
> (entfernt in `a5f8c12`); `n_blocker_handler` und `n_context_writer` sind
> neu (hinzugefügt in `02160ad` / `2475ce3`).

## 3. Vollständige Node-Tabelle

Legende: **Typ** = `data.type` (ReactFlow-Node-Typ). **Ref** = `agentRef`,
`workflowRef`. **Ctx** = `contextRefs`. **Iter** = `maxIterations`.

| # | Node-ID | Typ | Ref | Ctx | Iter |
|---|---|---|---|---|---|
| 1 | `start` | `start` | — | — | — |
| 2 | `n_intake` | `node_policy_intake_validator` | — | — | — |
| 3 | `n_slicer` | `node_spec_completeness_and_slicer` | — | `n_intake` | — |
| 4 | `n_assets` | `node_shared_asset_discovery` | — | — | — |
| 5 | `n_scaffold` | `node_deterministic_scaffolder` | — | `n_assets` | — |
| 6 | `n_rewrite` | `node_openrewrite_executor` | — | — | — |
| 7 | `n_snapshot` | `node_test_integrity_snapshot` | — | — | — |
| 8 | `n_contracts` | `agent` | `agent_contract_designer` | `n_slicer,n_assets,n_intake` | 3 |
| 9 | `decision_contract_risk` | `decision` | — | — | — |
| 10 | `n_apply_contracts` | `node_patch_applier` | — | — | — |
| 11 | `n_contract_validate` | `node_contract_validator` | — | — | — |
| 12 | `n_hitl_contracts` | `hitl` | — | — | — |
| 13 | `n_increment_dispatcher` | `node_increment_dispatcher` | — | `n_slicer,n_contracts` | — |
| 14 | `n_build_loop` | `agent` | `agent_domain_builder` | — | 36 |
| 15 | `n_blocker_handler` | `agent` | `agent_blocker_resolver` | `n_build_loop,n_slicer,n_contracts,n_assets` | 2 |
| 16 | `n_apply_code` | `node_patch_applier` | — | — | — |
| 17 | `n_tests` | `subworkflow` | `sub_test_authoring` | `n_slicer,n_scaffold,n_build_loop` | — |
| 18 | `n_hitl_escalation` | `hitl` | — | — | — |
| 19 | `end_policy_rejected` | `end` | — | — | — |
| 20 | `end_awaiting_input` | `end` | — | — | — |
| 21 | `end_non_retryable` | `end` | — | — | — |
| 22 | `n_context_writer` | `node_patch_applier` | — | `n_slicer,n_contracts,n_assets` | — |
| 23 | `n_fast_probe` | `node_gate_compile_and_unit` | — | — | 3 |
| 24 | `n_verify` | `subworkflow` | `sub_verification_cascade` | `n_build_loop,n_tests,n_fast_probe` | — |
| 25 | `decision_verification` | `decision` | — | — | — |
| 26 | `n_risk` | `node_policy_risk_classifier` | — | `n_contracts,n_verify` | — |
| 27 | `n_hitl_pr` | `hitl` | — | — | — |
| 28 | `n_pr_doc` | `agent` | `agent_pr_documenter` | `n_verify,n_contracts,n_slicer` | 1 |
| 29 | `n_audit` | `node_audit_logger_and_pr_creator` | — | `n_pr_doc` | — |
| 30 | `n_telemetry` | `node_telemetry_collector` | — | — | — |
| 31 | `decision_escalation` | `decision` | — | — | — |
| 32 | `end_success_with_changes` | `end` | — | — | — |

## 4. Vollständige Edge-Tabelle (52)

Bedingungen werden deterministisch ausgewertet ([09](09-error-handling.md) §6).
Anerkannte linke Seiten: `status`/`lastStatus`, `outcome`/`lastOutcome`,
`state.<key>`, `<nodeId>.output[.<feld>]`, bare Identifier (State).

| Quelle | Ziel | Bedingung |
|---|---|---|
| `start` | `n_intake` | `(default)` |
| `n_intake` | `n_slicer` | `status == 'VALID'` |
| `n_intake` | `end_policy_rejected` | `status == 'REJECTED_POLICY'` |
| `n_intake` | `end_awaiting_input` | `status == 'MISSING_INPUT'` |
| `n_slicer` | `n_assets` | `outcome == 'SPEC_COMPLETE'` |
| `n_slicer` | `end_awaiting_input` | `outcome == 'SPEC_INCOMPLETE'` |
| `n_assets` | `n_scaffold` | `(default)` |
| `n_scaffold` | `n_rewrite` | `(default)` |
| `n_rewrite` | `n_snapshot` | `(default)` |
| `n_snapshot` | `n_contracts` | `(default)` |
| `n_apply_contracts` | `end_non_retryable` | `status == 'PATCH_REJECTED'` |
| `n_contract_validate` | `n_increment_dispatcher` | `status == 'VALID'` |
| `n_contract_validate` | `n_contracts` | `status == 'INVALID' && n_contract_validate.output.contract_retries < 2` |
| `n_contract_validate` | `end_non_retryable` | `status == 'INVALID' && n_contract_validate.output.contract_retries >= 2` |
| `n_increment_dispatcher` | `n_build_loop` | `status == 'DISPATCHED'` |
| `n_build_loop` | `n_apply_code` | `outcome == 'PATCH_READY'` |
| `n_build_loop` | `n_blocker_handler` | `n_build_loop.output.outcome == 'BLOCKED'` |
| `n_apply_code` | `n_tests` | `status == 'PATCH_APPLIED'` |
| `n_apply_code` | `n_blocker_handler` | `n_apply_code.output.outcome == 'PATCH_CONFLICT'` |
| `n_contracts` | `decision_contract_risk` | `(default)` |
| `decision_contract_risk` | `n_apply_contracts` | `n_contracts.output.outcome == 'CONTRACT_DEFINED' && n_contracts.output.risk_tier != 'HIGH_RISK'` |
| `decision_contract_risk` | `n_hitl_contracts` | `n_contracts.output.outcome == 'HIGH_RISK_CHANGE' \|\| n_contracts.output.risk_tier == 'HIGH_RISK'` |
| `n_hitl_contracts` | `n_apply_contracts` | `status == 'APPROVED'` |
| `n_hitl_contracts` | `end_policy_rejected` | `status == 'REJECTED'` |
| `n_hitl_escalation` | `n_build_loop` | `status == 'APPROVED'` |
| `n_hitl_escalation` | `end_policy_rejected` | `status == 'REJECTED'` |
| `n_blocker_handler` | `n_increment_dispatcher` | `n_blocker_handler.output.outcome == 'RESCOPED'` |
| `n_blocker_handler` | `n_hitl_escalation` | `n_blocker_handler.output.outcome == 'NEEDS_HUMAN'` |
| `n_blocker_handler` | `end_non_retryable` | `n_blocker_handler.output.outcome == 'UNRECOVERABLE'` |
| `n_blocker_handler` | `n_build_loop` | `n_blocker_handler.output.outcome == 'REPAIR'` |
| `n_apply_contracts` | `n_context_writer` | `n_apply_contracts.output.outcome == 'PATCH_APPLIED'` |
| `n_context_writer` | `n_contract_validate` | `(default)` |
| `n_tests` | `end_non_retryable` | `n_tests.output.failed == 'true'` |
| `n_increment_dispatcher` | `end_success_with_changes` | `outcome == 'ALL_COMPLETED'` |
| `n_tests` | `n_fast_probe` | `n_tests.output.failed == 'false'` |
| `n_fast_probe` | `n_build_loop` | `outcome == 'FAIL'` |
| `n_fast_probe` | `n_increment_dispatcher` | `outcome == 'PASS' && !all_increments_completed` |
| `n_fast_probe` | `n_verify` | `outcome == 'PASS' && all_increments_completed` |
| `n_verify` | `decision_verification` | `(default)` |
| `decision_verification` | `n_risk` | `n_verify.output.failed == 'false'` |
| `decision_verification` | `end_non_retryable` | `n_verify.output.failed == 'true'` |
| `decision_verification` | `decision_escalation` | `n_verify.output.failed == 'true'` |
| `decision_escalation` | `n_build_loop` | `state.recovery_count < 2` |
| `decision_escalation` | `n_hitl_escalation` | `state.recovery_count >= 2` |
| `decision_escalation` | `end_non_retryable` | `(default)` |
| `n_risk` | `n_pr_doc` | `n_risk.output.hitl_required == 'false'` |
| `n_risk` | `n_hitl_pr` | `n_risk.output.hitl_required == 'true'` |
| `n_hitl_pr` | `n_pr_doc` | `status == 'APPROVED'` |
| `n_hitl_pr` | `end_policy_rejected` | `status == 'REJECTED'` |
| `n_pr_doc` | `n_audit` | `(default)` |
| `n_audit` | `n_telemetry` | `(default)` |
| `n_telemetry` | `end_success_with_changes` | `(default)` |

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
    AC --> CW[n_context_writer]
    CW --> CV[n_contract_validate]
    CV -->|VALID| ID[n_increment_dispatcher]
    CV -->|INVALID <2| CT
    CV -->|INVALID >=2| ENR[end_non_retryable]

    ID -->|DISPATCHED| BL[n_build_loop<br/>AGENT]
    ID -->|ALL_COMPLETED| ESC[end_success_with_changes]

    BL -->|PATCH_READY| APC[n_apply_code]
    BL -->|BLOCKED| BH[n_blocker_handler<br/>AGENT]
    APC -->|PATCH_APPLIED| TS[n_tests<br/>SUBWORKFLOW]
    APC -->|PATCH_CONFLICT| BH
    BH -->|REPAIR| BL
    BH -->|RESCOPED| ID
    BH -->|NEEDS_HUMAN| HE[n_hitl_escalation]
    BH -->|UNRECOVERABLE| ENR

    TS -->|failed=false| FP[n_fast_probe<br/>GATE]
    TS -->|failed=true| ENR
    FP -->|FAIL| BL
    FP -->|PASS, more increments| ID
    FP -->|PASS, last| VF[n_verify<br/>SUBWORKFLOW]

    VF --> DV{decision_verification}
    DV -->|failed=false| RK[n_risk]
    DV -->|failed=true| ENR
    DV -->|failed=true| DE{decision_escalation}
    DE -->|retry| BL
    DE -->|human| HE
    DE -->|default| ENR
    HE -->|APPROVED| BL
    HE -->|REJECTED| EPR

    RK -->|hitl_required=false| PD[n_pr_doc<br/>AGENT]
    RK -->|hitl_required=true| HP[n_hitl_pr]
    HP -->|APPROVED| PD
    HP -->|REJECTED| EPR
    PD -->|PR_DOC_READY| AU[n_audit]
    AU -->|PR_CREATED| TE[n_telemetry]
    TE --> ESC
```

> **Loop-Terminierung:** Der Build-Loop schließt sich über
> `n_fast_probe → n_increment_dispatcher` und endet über
> `n_increment_dispatcher --ALL_COMPLETED--> end_success_with_changes`.
> Beide Ausgänge sind zwingend: `getNextNodeId` nimmt eine **einzelne**
> ausgehende Kante ohne Bedingungsprüfung.
>
> **Rundenzahl:** `n_increment_dispatcher` wird `N+1`-mal betreten (N Inkremente
> + `ALL_COMPLETED`). Mit `max_increments: 12` sind das 13 Runden — der
> Circuit Breaker (`engine.workflow.node-max-repetitions`, Default 5) muss
> daher auf **≥ 14** stehen, sonst bricht der Lauf vor der fachlichen
> Terminierung ab.
>
> **Circuit-Breaker-Hinweis:** Für alle übrigen Nodes bleibt der Wert ein
> Sicherheitsnetz; 14 ist bewusst nur so hoch wie nötig.
>
> **Bedingungen an Einzelkanten wurden entfernt.** Wo ein Node nur einen
> Nachfolger hat (`n_assets`, `n_scaffold`, `n_rewrite`, `n_snapshot`,
> `n_context_writer`, `n_pr_doc`, `n_audit`), ist eine Bedingung wirkungslos
> und wurde gestrichen — sie hätte eine Verzweigung suggeriert, die es nicht
> gibt.
>
> **`contract_retries`** liefert `n_contract_validate` als Node-Output-Feld
> (abgeleitet aus `ctx.getNodeExecutionCount(nodeId) - 1`), damit der
> Contract-Loop nach 2 Wiederholungen deterministisch endet.

## 6. Bekannte Abweichungen / Schulden

| Punkt | Ist | Soll (Spec) | Referenz |
|---|---|---|---|
| `BLOCKED`-Pfad | direkt `end_non_retryable` | `agent_blocker_resolver` + Re-Scope/HITL | [16](16-blocker-recovery.md) |
| `n_fast_probe` | nur `node_gate_compile_and_unit` | zusätzlich Test-Integrity | [13](13-subworkflows.md) |
| `n_tests`-Subworkflow | 5 Agent-Nodes, keine Guarded-Patch-Zwischenstufe | `agent_test_writer → guarded patch_applier → smell-check` | [13](13-subworkflows.md) §4 |
| `n_increment_dispatcher` | liefert bei „keine offenen Inkremente" weiterhin `DISPATCHED` mit leerer ID | eigener `ALL_COMPLETED`-Status | [08](08-deterministic-nodes.md) §5 |
| 31 Nodes / 54 Edges | im File vorhanden | — | diese Datei |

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
