# Factory Workflow — Critical Analysis and Assessment

**Date:** 2026-12-01  
**Scope:** `qoc-config/` (workflows, subworkflows, agents, policies, registries)  
**Assessed state:** after Plan 7 implementation (P0–P7.8), `qoc-config` commit `c8ab0c6`

---

## 1. Executive Summary

The factory workflow stack (greenfield, migration, brownfield extension plus subworkflows) is an **ambitious, agent-driven orchestration experiment** with a good architectural approach: deterministic transformations (scaffolding, patching, gates) are separated from agentic judgment (contracts, build loop, blocker resolution, PR documentation), HITL gates protect critical decisions, and a 6-stage verification cascade ensures quality.

**Nevertheless, the stack is not production-ready.** The gap between "structurally green" (347 connectivity tests) and "semantically correct" is large. The routing logic relies on **implicit state conventions** and **load-bearing edge order** that agents must set without a contract enforcing it. Registry, duplicates, and backups create inconsistencies. Error paths exist in places, but not consistently.

**Verdict: Suitable for internal experiments/prototypes; autonomous factory use lacks contracts, error paths, and traceability.**

---

## 2. What Was Assessed

### 2.1 Artifacts

| Artifact | File(s) | Size |
|---|---|---|
| Main workflows | `workflows/wf_greenfield.json`, `wf_migration.json`, `wf_brownfield_extension.json` | 18–23 KB |
| Subworkflows | `sub_test_authoring.json`, `sub_verification_cascade.json`, `sub_blocker_and_error_recovery.json`, `sub_contract_and_risk_gate.json`, `sub_delivery_and_audit.json`, `sub_increment_build_loop.json`, `sub_intake_and_context.json` | 2–3 KB |
| Other workflows | `wf_spec_authoring.json`, `wf_system_orchestration.json`, `wf_all_tools.json`, `wf_hallos_20s.json`, `wf_memory_demo.json`, `wf_greenfield_modular.json`, `wf_idea_loop.json` | 1.5–4.9 KB |
| Duplicate/backup | `wf_greenfield_01_14.json` (root), `wf_brownfield_extension_backup.json`, `wf_migration_backup.json` | 8–24 KB |
| Agents | `agents/agent_*.json` (23 profiles) | 1.3–7 KB |
| Policies | `policies/factory-policy.yaml`, `execution_policy.yaml`, `error_catalog.yaml` | 0.9–2.4 KB |
| Registries | `node_registry.yaml`, `workflow_registry.yaml`, `agent_registry.yaml`, `artifact_registry.yaml`, `tool_registry.yaml` | 1.2–11.2 KB |

### 2.2 Tooling / Guards

- `AllWorkflowsStructuralValidationTest` (workflow-runner) — 1 test method, validates all workflows in the `qoc-config/workflows/` directory (347 internal assertions).
- `GraphCompiler.validate()` + `GraphSemanticsValidator` (L1–L7) — reachability, dead ends, fallback hazard, decision branch edges, loop constraints, refs.
- `ConditionEvaluator` — recursive-descent parser (`==`, `!=`, `&&`, `||`, `!`, parentheses, legacy string operators).

---

## 3. Architecture Overview

### 3.1 Greenfield Flow (Simplified)

```mermaid
flowchart TD
    S[start] --> I[n_intake: Policy Intake]
    I -->|VALID| SL[n_slicer: Spec Completeness]
    I -->|REJECTED_POLICY| EPR[end_policy_rejected]
    I -->|MISSING_INPUT| EAI[end_awaiting_input]
    SL -->|SPEC_COMPLETE| AM[n_agents_md: Project Context Writer]
    SL -->|SPEC_INCOMPLETE| EAI
    AM --> AS[n_assets: Shared Asset Discovery]
    AS --> SC[n_scaffold: Scaffolder]
    SC --> RW[n_rewrite: OpenRewrite]
    RW --> SN[n_snapshot: Test Integrity]
    SN --> CT[n_contracts: Agent]
    CT --> DCR{decision_contract_risk}
    DCR -->|CONTRACT_DEFINED && !HIGH_RISK| AC[n_apply_contracts: Patch]
    DCR -->|HIGH_RISK| HC[n_hitl_contracts: HITL]
    HC -->|APPROVED| AC
    HC -->|REJECTED| EPR
    AC --> CW[n_context_writer: Patch]
    CW --> CV[n_contract_validate: Contract Validator]
    CV -->|VALID| ID[n_increment_dispatcher]
    CV -->|INVALID && retries<2| CT
    CV -->|INVALID && retries>=2| ENR[end_non_retryable]
    ID -->|DISPATCHED| BL[n_build_loop: Agent]
    ID -->|ALL_COMPLETED| NV[n_verify: Subworkflow]
    BL -->|PATCH_READY| AP[n_apply_code: Patch]
    BL -->|BLOCKED| BH[n_blocker_handler: Agent]
    AP -->|PATCH_APPLIED| T[n_tests: Subworkflow]
    AP -->|PATCH_CONFLICT| BH
    AP -->|default| ENR
    T -->|FAIL| ENR
    T --> FP[n_fast_probe: Gate]
    FP -->|!=PASS| BL
    FP -->|PASS && !all_done| ID
    FP -->|PASS && all_done| NV
    NV --> DV{decision_verification}
    DV -->|PASS| RK[n_risk: Risk Classifier]
    DV -->|FAIL_RECOVERABLE recoverable| T
    DV -->|FAIL_RECOVERABLE other| BL
    DV -->|FAIL_RECOVERABLE exhausted| DE{decision_escalation}
    DV -->|None/fallback| ENR
    DE -->|budget_ok && fp<2| BL
    DE -->|!budget_ok && fp>=2| HE[n_hitl_escalation: HITL]
    HE -->|APPROVED| BL
    HE -->|REJECTED| EPR
    DE -->|default| ENR
    BH -->|RESCOPED| ID
    BH -->|REPAIR| BL
    BH -->|NEEDS_HUMAN| HE
    BH -->|UNRECOVERABLE| ENR
    RK -->|CLASSIFIED && !hitl| PD[n_pr_doc: Agent]
    RK -->|CLASSIFIED && hitl| HP[n_hitl_pr: HITL]
    HP -->|APPROVED| PD
    HP -->|REJECTED| EPR
    PD --> NA[n_audit: Audit+PR]
    NA --> NT[n_telemetry: Telemetry]
    NT --> ESC[end_success_with_changes]
```

### 3.2 Subworkflows Used

| Subworkflow | Nodes | Purpose |
|---|---|---|
| `sub_test_authoring` | 7 | coverage baseline → test generation → compile check → quality guard |
| `sub_verification_cascade` | 9 | 6-stage gate cascade (test integrity, compile, persistence, contract, arch, security) |
| `sub_blocker_and_error_recovery` | 7 | blocker resolver → recovery applier → routing (rescoped/needs-human/unrecoverable) |

---

## 4. Strengths (Detailed)

### 4.1 End-to-End Coverage

The greenfield workflow covers the entire lifecycle: policy intake, spec completeness, AGENTS.md generation, shared asset discovery, scaffolding, OpenRewrite transformations, test integrity snapshot, contract design (agentic), contract validation, incremental build loop with fast probe, 6-stage verification, risk classification, HITL gates, PR documentation, audit, telemetry. That is remarkably complete for a declarative JSON workflow.

### 4.2 HITL Gates in the Right Places

- `n_hitl_contracts` — for high-risk contract changes (before patch application).
- `n_hitl_pr` — when risk classification is `hitl_required` (before PR creation).
- `n_hitl_escalation` — on budget exhaustion or ping-pong (before another retry).

The principle "automatic as long as possible, HITL only on escalation" is implemented consistently.

### 4.3 Recovery Design

`n_blocker_handler` (agent) returns four outcomes:
- `RESCOPED` → back to the increment dispatcher (scope reduced)
- `REPAIR` → back to the build loop
- `NEEDS_HUMAN` → HITL escalation
- `UNRECOVERABLE` → hard abort

Separate subworkflow `sub_blocker_and_error_recovery` with recovery applier. This is a well-designed error-handling model.

### 4.4 Retry Budgets and Ping-Pong Detection

`decision_verification` checks:
- `budget_ok` (wall clock, iterations, tokens, cost, tool calls, subagents)
- `fingerprint_count < 2` (no identical errors in a row)
- `!ping_pong` (no agent ping-pong)

On exhaustion → `decision_escalation` → HITL or abort. This prevents endless retry loops.

### 4.5 Deterministic vs. Agentic

Clear separation:
- **Deterministic:** scaffolding, OpenRewrite, patch applier, contract validator, gates, risk classifier, audit, telemetry.
- **Agentic:** contract designer, build loop (patch generation), blocker handler, PR documentation.

This is architecturally clean and uses the strengths of both approaches.

### 4.6 Context Writing

`n_agents_md` (project context writer) generates AGENTS.md from spec + job descriptor. `n_context_writer` (patch applier) writes the context into the workspace. This integrates the spec as a living artifact into the flow.

### 4.7 Structural Guards

`AllWorkflowsStructuralValidationTest` checks:
- reachability from `start`
- reachability of an `end` from every node
- dead ends (non-end without outgoing)
- fallback hazard (conditional edge before unconditional default)
- single conditional edge (never evaluated)
- decision branch edges (must exist)
- loop constraints (maxIterations, start/out handles)

This is a solid safety net against structural errors.

---

## 5. Critical Weaknesses (Detailed)

### 5.1 Fragile, Implicit State Conventions

**Problem:** The routing logic relies on state keys that agents must set without a contract (schema/output contract) enforcing them.

**Evidence:**

| State key | Set by | Read in | Risk |
|---|---|---|---|
| `n_contracts.output.outcome` | agent `n_contracts` | `decision_contract_risk` | if agent does not set `outcome` → `"null"` → all conditions false → fallback |
| `n_contracts.output.risk_tier` | agent `n_contracts` | `decision_contract_risk` | if empty → `"null" != 'HIGH_RISK'` → true → apply_contracts (high-risk bypass!) |
| `n_verify.output.gate_status` | subworkflow `n_verify` | `decision_verification` | if empty → fallback → `end_non_retryable` |
| `n_verify.output.failed_stage` | subworkflow `n_verify` | `decision_verification` | if empty → no retry routing |
| `n_verify.output.budget_ok` | subworkflow `n_verify` | `decision_verification` | if empty → no budget check |
| `n_verify.output.fingerprint_count` | subworkflow `n_verify` | `decision_verification` | if empty → no ping-pong protection |
| `n_verify.output.ping_pong` | subworkflow `n_verify` | `decision_verification` | if empty → no ping-pong protection |
| `n_blocker_handler.output.outcome` | agent `n_blocker_handler` | `n_blocker_handler` edges | if empty → fallback → `n_increment_dispatcher` (RESCOPED) |
| `all_increments_completed` | agent `n_build_loop`? | `n_fast_probe` edge | if empty → `!all_increments_completed` → true → n_increment_dispatcher (endless loop?) |
| `contract_retries` | agent `n_contracts`? | `n_contract_validate` edges | if empty → `contract_retries < 2` → true → retry (endless loop?) |
| `hitl_required` | agent `n_risk` | `n_risk` edges | if empty → `!hitl_required` → true → auto-merge (HITL bypass!) |

**Critical:** The agents have `responseSchema`, but the workflows do not check whether the schema contains the routing-relevant fields. There is no `outputContract` validation in the graph. An agent that forgets a field routes silently incorrectly.

**Example — high-risk bypass:** If `n_contracts` (agent) does not set `risk_tier`, then `"null" != 'HIGH_RISK'` → true → `n_apply_contracts` is executed even though the change might be high-risk. This is a **security problem**.

### 5.2 Edge Order Is Load-Bearing

`getNextNodeId` evaluates edges in list order and falls back to `outgoing.get(0)`. Correct routing depends on the JSON order.

**Example — greenfield `decision_verification`:**

```json
"edges": [
  { "source": "decision_verification", "target": "end_non_retryable", "condition": "None" },
  { "source": "decision_verification", "target": "n_risk", "condition": "n_verify.output.gate_status == 'PASS'" },
  { "source": "decision_verification", "target": "n_tests", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && (...)" },
  { "source": "decision_verification", "target": "n_build_loop", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && !(...)" },
  { "source": "decision_verification", "target": "decision_escalation", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && (...)" }
]
```

- `"None"` is not a valid condition → ConditionEvaluator returns `false`.
- For `gate_status == 'FAIL_HARD'` (not PASS, not FAIL_RECOVERABLE): all conditions false → fallback = `outgoing.get(0)` = `end_non_retryable`.
- **Accidental correctness through fallback**, not through explicit logic.
- If someone changes the edge order (e.g. during refactoring), routing breaks silently.

**Further examples:**
- Brownfield `risk_classification`: unconditional edge `-> implementation_retry_loop` first, then conditional. Works only because of the order.
- Migration `compile_check`: unconditional `-> step_4_pattern_triage` first, then `-> step_6_full_verification` (cond PASS). On PASS, it skips pattern triage — intended, but implicit.

The **L4 check** only warns about "conditional edge before unconditional default". It does not recognize that the fallback itself is an implicit default.

### 5.3 Dead/Implicit Branches

- `decision_verification` has a branch with condition `"None"` — never matching, but declared as a branch. In the UI/editor, this looks like a valid path.
- `decision_contract_risk` in greenfield: `n_contracts.output.risk_tier != 'HIGH_RISK'` — but what if `risk_tier` is null/empty? Then `"null" != 'HIGH_RISK'` → true → apply_contracts (high-risk bypass).
- Brownfield `quality_result -> step_6_full_verification` (unconditional) and `-> implementation_retry_loop` (cond NEEDS_REFACTORING). If `quality_status` is neither → full_verification. OK, but implicit.

### 5.4 Stale/Inconsistent Registry

`workflow_registry.yaml` lists only 6 workflows + 2 subworkflows. In reality, 19 workflows + 7 subworkflows exist.

**Missing from the registry:**
- `wf_idea_loop`, `wf_all_tools`, `wf_hallos_20s`, `wf_memory_demo`, `wf_greenfield_modular`, `wf_system_orchestration`
- `sub_blocker_and_error_recovery`, `sub_contract_and_risk_gate`, `sub_delivery_and_audit`, `sub_increment_build_loop`, `sub_intake_and_context`
- `wf_brownfield_extension_backup`, `wf_migration_backup`

**Consequence:** The registry is not a reliable index. New workflows/agents cannot be found via the registry. Structural validation validates all files in the directory, but the registry itself is stale.

### 5.5 Duplication and Ambiguity

| Problem | Details |
|---|---|
| `wf_greenfield_01_14.json` in the root | Not in `workflows/`, but explicitly loaded by `AllWorkflowsStructuralValidationTest`. Two greenfield variants, unclear which is canonical. |
| Backup files in the workflow folder | `wf_brownfield_extension_backup.json`, `wf_migration_backup.json` are also validated by structural validation (347 tests). This distorts the test count and can mark outdated structures as "green". |
| `sub_*` duplicates | `sub_test_authoring.json` and `sub_verification_cascade.json` also exist in the root of `qoc-config/`. |
| `n_context_writer` (patch_applier) | Name suggests writing AGENTS.md; the implementation is patch application. Unclear what exactly is patched. |

### 5.6 Agent Store Precedence as a Silent Error Source

Agents from `qoc-config/agents/*.json` are **only imported if they are not already in the store** (DB wins). In a dev environment with Postgres, old agent definitions remain even after JSON changes. This leads to subtle inconsistencies that are hard to debug. There is no "force reload" mechanism (other than clearing the DB).

**Example:** `agent_data_producer` is referenced in `wf_followup_example.json` but does not exist in `qoc-config/agents/`. The workflow would fail at runtime with "Agent not found" — but structural validation does not catch this (it only checks connectivity, not agent existence).

### 5.7 Missing Error Paths for Agent Nodes

| Node | Routing on success | Routing on error |
|---|---|---|
| `n_contracts` (agent) | `decision_contract_risk` | **run aborts** (no retry, no fallback) |
| `n_build_loop` (agent) | `n_apply_code` / `n_blocker_handler` | **run aborts** |
| `n_pr_doc` (agent) | `n_audit` (only if `outcome == 'PR_DOC_READY'`) | **run aborts** |
| `n_contract_validate` (deterministic) | retry logic (`contract_retries < 2`) | fallback to `end_non_retryable` |

**Inconsistency:** Deterministic nodes have retry logic; agent nodes do not. An agent error (e.g. LLM timeout) aborts the entire run even though a retry would make sense.

### 5.8 Telemetry/Audit as Terminal, Error-Prone Steps

`n_audit -> n_telemetry -> end_success_with_changes`. If telemetry or audit fails, the run fails **after** a successful build. The success is lost. No "best-effort" handling (e.g. "log warning, continue to end").

### 5.9 Technology Neutrality Is Declarative, Not Implemented

`factory-policy.yaml` defines a single `technology` profile (`qoc-java`, Maven, Java 21, Quarkus). The spec (`docs/reference/factory/spec/18-technology-neutrality.md`) promises neutrality, but there are no mechanisms for other stacks (Gradle, Kotlin, Spring Boot). The profile is a document, not an abstraction. There are no profiles for `qoc-kotlin`, `spring-boot-java`, `gradle-java`.

### 5.10 No Rollback/Undo Integration

`engine-addon-undo` exists, but no workflow references it. A failed patch (`n_apply_code -> end_non_retryable`) leaves the workspace in an undefined state. No automatic revert. The `Recovery Applier` (`n_recovery_applier`) exists as a node but is only used in `sub_blocker_and_error_recovery` — not in the main flow.

### 5.11 Complexity Without Modeling Support

Greenfield: 33 nodes, 56 edges. Structural validation checks connectivity, but not:
- whether all referenced state keys are ever set.
- whether agent outputs contain the expected fields.
- whether conditions are semantically meaningful (syntax only, not semantics).
- whether HITL gates are placed at sensible points.
- whether there are circular dependencies between nodes (other than explicit loops).

---

## 6. Architecture/Maintenance Risks

| # | Risk | Impact | Probability |
|---|---|---|---|
| 1 | Implicit state conventions | agent changes break routing silently | high |
| 2 | Edge order dependency | refactoring the JSON file can change routing | medium |
| 3 | Registry staleness | new workflows/agents not discoverable | high (already occurred) |
| 4 | Duplicates/backups | unclear canonicality, distorted test counts | medium |
| 5 | Agent store precedence | silent inconsistencies in dev | high |
| 6 | Missing error paths | single agent errors abort the entire run | medium |
| 7 | Telemetry as terminal gate | successful builds are lost on telemetry error | low |
| 8 | Technology neutrality not implemented | factory not transferable to other stacks | high (for multi-stack) |
| 9 | No rollback integration | workspace in undefined state after errors | medium |
| 10 | Complexity without semantic checks | errors only become visible at runtime | high |

---

## 7. Concrete Recommendations (Prioritized)

### P0 (Before Production Use)

| # | Recommendation | Rationale | Effort |
|---|---|---|---|
| 1 | **Formalize state contracts**: `outputSchema` in agent definitions + `outputContract` in nodes; `GraphSemanticsValidator` checks that conditions only access declared fields | prevents silent misrouting due to missing fields | medium |
| 2 | **Explicit defaults in decision nodes**: replace `"None"` with real conditions; remove dependency on fallback | prevents accidental correctness through edge order | low |
| 3 | **Consolidate the registry**: register all workflows/subworkflows; remove backups from `workflows/` or move them to `backups/`; resolve the `wf_greenfield_01_14.json` duplicate | registry becomes a reliable index | low |
| 4 | **Agent store precedence**: `ENGINE_CONFIG_PRECEDENCE=file` for dev; force-reload endpoint | prevents silent inconsistencies | medium |

### P1 (Robustness)

| # | Recommendation | Rationale | Effort |
|---|---|---|---|
| 5 | **Error paths for agents**: retry/blocker routing also for `n_contracts`, `n_build_loop`, `n_pr_doc` | consistent error handling | medium |
| 6 | **Telemetry/audit best-effort**: log on error, do not fail | prevents loss of successful builds | low |
| 7 | **Undo integration**: `node_patch_applier` error → automatic revert | workspace consistency after errors | medium |
| 8 | **Agent output validation**: `node_json_validator` after every agent node before the decision | detects missing fields early | low |

### P2 (Scaling/Maintainability)

| # | Recommendation | Rationale | Effort |
|---|---|---|---|
| 9 | **Workflow modularization**: split greenfield (33 nodes) into subworkflows | maintainability | high |
| 10 | **Actually implement the technology profile**: interchangeable profiles | multi-stack capability | high |
| 11 | **Extend semantic validation**: state key references, agent field references, HITL placement | errors are detected at load time, not at runtime | medium |

---

## 8. Verdict: Maturity

| Aspect | Assessment | Rationale |
|---|---|---|
| Structure / connectivity | ✅ good | 347 structural tests green, L1–L7 checked |
| Routing semantics | ⚠️ fragile | implicit state conventions, fallback dependency |
| Error handling | ⚠️ inconsistent | retry only in some places, agent nodes without retry |
| Registry/docs consistency | ❌ stale | registry incomplete, backups in the workflow folder |
| Agent contracts | ❌ none | no output validation against routing-relevant fields |
| Technology neutrality | ❌ declarative | one hardcoded profile, no abstraction |
| Rollback/undo | ❌ not integrated | addon exists but is not used |
| Production readiness | **no** | suitable for internal experiments/prototypes |

### Bottom Line

The factory workflow is an **impressive orchestration experiment** with a good architectural approach (deterministic vs. agentic, HITL gates, recovery, 6-stage verification). But it is **not a reliable production system**. The gap between "structurally green" and "semantically correct" is large and is widened by implicit state conventions, fallback dependency, and missing contracts.

Before production use, **P0.1–P0.4** are mandatory:
1. State contracts (output schema enforcement)
2. Explicit defaults (no `"None"`, no fallback routing)
3. Registry consolidation (all workflows registered, no backups in the workflow folder)
4. Agent store precedence (file-first for dev, force reload)

Without these four points, the factory workflow remains a **prototype that works on the happy path but silently misroutes on edge cases**.

---

*Sources: `qoc-config/workflows/*.json`, `qoc-config/registries/*.yaml`, `qoc-config/policies/*.yaml`, `qoc/docs/reference/factory/factory-p7-guidance-and-validation.md`, `qoc/workflow-runner/src/main/java/.../GraphCompiler.java`, `ConditionEvaluator.java`, `WorkflowStepProviderImpl.java`*
