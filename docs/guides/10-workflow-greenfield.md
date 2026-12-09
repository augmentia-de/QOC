# 10 — Greenfield Workflow: Textual Flow

> **Status:** Describes `qoc-config/workflows/wf_greenfield.json` (32 nodes, 56 edges) · as of 2026-12-04
> **Note:** `wf_greenfield_v2.json` (42 nodes, 73 edges) adds agentic slicer/asset/quality validation loops; this text describes the base variant.
> **Purpose:** Generate a complete, tested, reviewed, and documented Java/Quarkus service from a service specification — from an empty codebase to a finished pull request.

This document describes the flow in words, without requiring the reader to know the JSON graph or engine internals.

---

## 0. What Is a "Greenfield" Run?

A greenfield run starts with **nothing but a specification** (e.g. `docs/spec.md`) and ends with a **finished service**: code, tests, contracts, documentation, audit trail, and optionally a pull request. Routing, gates, budgets, and status are deterministic; LLMs work only in agent nodes. At a few points, a human approves (HITL).

**Input:** Path to the specification + job descriptor.
**Output:** Working directory with the implemented service, tests, contracts, AGENTS.md, PR documentation, audit log, telemetry.
**Final states:** `SUCCESS_WITH_CHANGES`, `POLICY_REJECTED`, `AWAITING_INPUT`, `NON_RETRYABLE_FAILURE`.

---

## 1. Phase 1 — Intake and Specification Review

### Step 1.1: Policy Intake (`n_intake`)
**What happens:** The incoming request (specification + job descriptor) is checked syntactically and against policies. Is the request allowed? Are mandatory fields missing?

**Result:**
- `VALID` → continue to step 1.2
- `REJECTED_POLICY` → **abort** (end: `POLICY_REJECTED`). The request violates policies.
- `MISSING_INPUT` → **abort** (end: `AWAITING_INPUT`). Input is incomplete; a human must provide it.

### Step 1.2: Spec Completeness & Slicer (`n_slicer`)
**What happens:** The specification is checked for completeness and decomposed into implementable increments (slices). Each increment is a small, independent step (e.g. an endpoint, an event, a table).

**Result:**
- `SPEC_COMPLETE` → continue to phase 2
- `SPEC_INCOMPLETE` → **abort** (end: `AWAITING_INPUT`). The spec is too incomplete; a human must provide it.

---

## 2. Phase 2 — Project Context and Infrastructure

### Step 2.1: Project Context Writer (`n_agents_md`)
**What happens:** An `AGENTS.md` file is generated from the specification and job descriptor. This file contains project-specific rules that serve as context for all subsequent agents (e.g. package structure, naming conventions, architecture notes).

**Artifact:** `AGENTS.md` (new or updated).

### Step 2.2: Shared Asset Discovery (`n_assets`)
**What happens:** The system searches for reusable corporate assets: DTOs, security starters, event schemas, Maven/Gradle dependencies. Goal: no duplicates, but reuse of existing building blocks.

**Result:** `ANALYZED` → continue.

### Step 2.3: Deterministic Scaffolder (`n_scaffold`)
**What happens:** The standard project structure is created: directories, POM, base classes, configuration files. Everything that can be generated deterministically (without an LLM).

**Result:** `SCAFFOLDED` → continue.

### Step 2.4: OpenRewrite Standard Recipes (`n_rewrite`)
**What happens:** Deterministic mass transformations at the AST/LST level (e.g. import cleanup, formatting, standard annotations).

**Result:** `APPLIED_WITH_CHANGES` or `NO_CHANGES_NEEDED` → continue.

### Step 2.5: Test Integrity Snapshot (`n_snapshot`)
**What happens:** A tamper-proof baseline of all tests is created. This baseline later serves as a reference for detecting reward hacking (test manipulation).

**Result:** `SNAPSHOT_CREATED` → continue to phase 3.

---

## 3. Phase 3 — Contract Design (Agentic)

### Step 3.1: Contract Designer (`n_contracts`)
**What happens:** An agent (LLM) designs the interface contracts: REST endpoints, events, database tables, serialization formats. It analyzes the spec, assets, and intake result and produces a contract bundle.

**Result:** `CONTRACT_DEFINED` (with risk tier) or `HIGH_RISK_CHANGE`.

### Step 3.2: Contract Risk Decision (`decision_contract_risk`)
**What happens:** Based on the contract's risk tier, the system decides:

- **Low/medium risk** (`CONTRACT_DEFINED` && `risk_tier != HIGH_RISK`) → contracts are applied automatically (step 3.4).
- **High risk** (`HIGH_RISK_CHANGE` or `risk_tier == HIGH_RISK`) → **HITL gate** (step 3.3): a human must approve the contract change. Structured input (reason/decision) via `human-gate.json` + `node_human_gate_reader` (see section 9.1).

### Step 3.3: HITL — High-Risk Contract Approval (`n_hitl_contracts`) [high risk only]
**What happens:** A human reviews the high-risk contract change. **In the target state**, the decision (APPROVE/REJECT) plus reason is transported in a structured way via `human-gate.json` and validated by the successor `node_human_gate_reader` (analogous to the idea loop, see section 9.1). **Currently**, the HITL node pauses and is continued via resume.

**Result:**
- `APPROVED` → continue to step 3.4 (Apply Contract Artifacts)
- `REJECTED` → **abort** (end: `POLICY_REJECTED`)

### Step 3.4: Apply Contract Artifacts (`n_apply_contracts`)
**What happens:** The contract artifacts (OpenAPI specs, Avro schemas, SQL DDL) are written to the workspace.

**Result:**
- `PATCH_APPLIED` → continue to the contract validator
- `PATCH_REJECTED` → **abort** (end: `NON_RETRYABLE_FAILURE`)

> **Note:** `n_context_writer` exists only in the brownfield workflow. In the greenfield workflow, `n_agents_md` writes the project context in phase 2; there is no separate context writer node.

### Step 3.5: Contract Validator (`n_contract_validate`)
**What happens:** The contracts are checked syntactically and semantically (OpenAPI/Avro/SQL dry run). Breaking changes are detected.

**Result:**
- `VALID` → continue to phase 4 (increment dispatcher)
- `INVALID` with `contract_retries < 2` → back to step 3.1 (contract designer) with feedback
- `INVALID` with `contract_retries >= 2` → **abort** (end: `NON_RETRYABLE_FAILURE`)

---

## 4. Phase 4 — Incremental Build Loop

### Step 4.1: Increment Dispatcher (`n_increment_dispatcher`)
**What happens:** Based on the dependencies (`depends_on`) of the increments, the next increment to implement is selected. Each increment is a small, self-contained step.

**Result:**
- `DISPATCHED` → continue (an increment was selected)
- `ALL_COMPLETED` → all increments done → continue to phase 5 (verification)

### Step 4.2: Domain Builder (`n_build_loop`)
**What happens:** An agent (LLM) implements the selected increment: production code and configuration. Tests follow in the `sub_test_authoring` subworkflow. It works in the workspace and uses the existing contracts, assets, and AGENTS.md as context.

**Result:**
- `PATCH_READY` → code was generated → continue (patch applier)
- `BLOCKED` → blocker detected → continue (blocker handler)

### Step 4.3: Blocker Handler (`n_blocker_handler`) [BLOCKED only]
**What happens:** An agent analyzes the blocker and decides:

- `RESCOPED` → scope was reduced → back to the increment dispatcher (next increment)
- `REPAIR` → repair attempted → back to the build loop
- `NEEDS_HUMAN` → HITL escalation (step 5.4)
- `UNRECOVERABLE` → **abort** (end: `NON_RETRYABLE_FAILURE`)

### Step 4.4: Patch Applier (`n_apply_code`)
**What happens:** The generated code patch is written to the workspace and pre-checked syntactically.

**Result:**
- `PATCH_APPLIED` → continue (tests)
- `PATCH_CONFLICT` → back to the blocker handler
- (no status / default) → **abort** (end: `NON_RETRYABLE_FAILURE`)

### Step 4.5: Test Authoring (`n_tests`) [subworkflow]
**What happens:** The `sub_test_authoring` subworkflow currently consists of `start → write_tests (agent_test_writer) → end`. The agent writes and updates the tests for the current increment. A separate coverage baseline, compile check, or quality guard are **not** included in the subworkflow; these checks live in the verification cascade (`sub_verification_cascade`).

**Result:**
- `TESTS_READY` → continue (fast probe)
- `TEST_FAILED` → **abort** (end: `NON_RETRYABLE_FAILURE`)

### Step 4.6: Increment Fast Probe (`n_fast_probe`)
**What happens:** A quick compile and unit test run for the increment just implemented. Fast feedback before the full verification cascade runs.

**Result:**
- `FAIL_UNIT_TEST` → back to test authoring (`n_tests`)
- any other status `!= PASS` → back to the build loop
- `PASS` && not all increments done → back to the increment dispatcher (next increment)
- `PASS` && all increments done → continue to phase 5 (verification cascade)

---

## 5. Phase 5 — Verification Cascade (6-Stage Gate)

### Step 5.1: Verification Cascade (`n_verify`) [subworkflow]
**What happens:** The `sub_verification_cascade` subworkflow runs the 6-stage gate cascade:

| Stage | Gate | Checks |
|---|---|---|
| 1 | Test Integrity | no test manipulation, no coverage drops |
| 2 | Compile & Unit | compilability, unit/slice tests |
| 3 | Persistence & Integration | DB migrations, transactions, N+1 detection |
| 4 | Contract Compatibility | breaking-change detection on REST/gRPC/event interfaces |
| 5 | Architecture & Quality | ArchUnit, clone detection, smell delta |
| 6 | Security & Supply Chain | SAST, CVE, secrets, licenses |

**Result:** `gate_status` = `PASS`, `FAIL_RECOVERABLE`, or `FAIL_HARD`, plus `failed_stage`, `budget_ok`, `fingerprint_count`, `ping_pong`.

### Step 5.2: Verification Result Decision (`decision_verification`)
**What happens:** Based on `gate_status`, the system decides:

- **PASS** → continue (risk classifier)
- **FAIL_RECOVERABLE** with stage `TEST_SMELL` or `COVERAGE` + `budget_ok` + `fingerprint_count < 2` + no ping-pong → back to test authoring
- **FAIL_RECOVERABLE** with another stage + `budget_ok` + `fingerprint_count < 2` + no ping-pong → back to the build loop
- **FAIL_RECOVERABLE** with `!budget_ok` or `fingerprint_count >= 2` or ping-pong → continue (escalation decision)
- **FAIL_HARD** (or no match) → **abort** (end: `NON_RETRYABLE_FAILURE`)

### Step 5.3: Escalation Decision (`decision_escalation`) [exhaustion only]
**What happens:**

- `budget_ok == true` && `fingerprint_count < 2` → back to the build loop (model upgrade attempted)
- `budget_ok == false` **or** `fingerprint_count >= 2` **or** `ping_pong == true` → HITL escalation (step 5.4)
- (default) → **abort** (end: `NON_RETRYABLE_FAILURE`)

### Step 5.4: HITL — Escalation Rescue (`n_hitl_escalation`) [exhaustion only]
**What happens:** A human reviews the escalation (budget exhausted or ping-pong). **Target state:** structured input (APPROVE/REJECT + repair hint) via `human-gate.json` + `node_human_gate_reader` (see section 9.1); currently pause/resume.

**Result:**
- `APPROVED` → back to the build loop
- `REJECTED` → **abort** (end: `POLICY_REJECTED`)

---

## 6. Phase 6 — Risk Classification and Approval

### Step 6.1: Risk Classifier (`n_risk`)
**What happens:** The policy risk classifier assesses the overall risk of the change (code, contracts, security) and assigns reviewers.

**Result:**
- `CLASSIFIED` && `!hitl_required` → continue (PR documenter)
- `CLASSIFIED` && `hitl_required` → HITL gate (step 6.2)

### Step 6.2: HITL — Final PR Approval (`n_hitl_pr`) [hitl_required only]
**What happens:** A human approves the pull request. **Target state:** structured input (APPROVE/REJECT + reviewer comment) via `human-gate.json` + `node_human_gate_reader` (see section 9.1); currently pause/resume.

**Result:**
- `APPROVED` → continue (PR documenter)
- `REJECTED` → **abort** (end: `POLICY_REJECTED`)

### Step 6.3: PR Documenter (`n_pr_doc`)
**What happens:** An agent creates the PR documentation: description, change overview, test results, risk notes.

**Result:** `PR_DOC_READY` → continue.

### Step 6.4: Audit + PR Creator (`n_audit`)
**What happens:** Audit-proof logging of all steps and creation of the pull request (with audit trail).

**Result:** (no condition) → continue.

### Step 6.5: Telemetry Collector (`n_telemetry`)
**What happens:** Collection of technical and business metrics (duration, cost, token usage, number of retries, gate results).

**Result:** (no condition) → **success** (end: `SUCCESS_WITH_CHANGES`).

---

## 7. Final States

| Final state | Meaning | When reached |
|---|---|---|
| `SUCCESS_WITH_CHANGES` | Service fully implemented, tested, verified, documented, PR created | all phases completed successfully |
| `POLICY_REJECTED` | Policy violation or human rejected | intake rejection, HITL rejection, escalation rejection |
| `AWAITING_INPUT` | Input incomplete | intake or slicer detects a missing spec |
| `NON_RETRYABLE_FAILURE` | Unrecoverable error | patch rejection, contract validation exhaustion, test failure, hard fail, unrecoverable blocker |

---

## 8. Artifacts (What the Run Produces)

| Artifact | Phase | Description |
|---|---|---|
| `AGENTS.md` | 2.1 | project-specific agent rules and context |
| Project structure + POM | 2.3 | deterministically generated directories and build files |
| Contract bundle (OpenAPI, Avro, SQL) | 3.3 | interface contracts |
| Implemented code + tests | 4.2–4.5 | Java/Quarkus code with unit/integration tests |
| Test integrity snapshot | 2.5 | baseline for reward-hacking detection |
| Verification report | 5.1 | results of all 6 gates |
| Risk classification | 6.1 | risk assessment + reviewer assignment |
| PR documentation | 6.3 | description, change overview, test results |
| Audit log | 6.4 | audit-proof logging of all steps |
| Telemetry | 6.5 | duration, cost, tokens, retries, gate results |

---

## 9. HITL Gates (with Structured Input)

> **Current state 2026-12-04:** `wf_greenfield` uses the three HITL nodes as pause/resume. `node_human_gate_reader` is implemented (e.g. in `wf_all_tools`) and the idea loop pattern works, but the greenfield gates have not been migrated yet. The following steps describe the target state.

The three human gates in the greenfield run can — analogous to the idea loop app pattern —
accept **structured input**. Since the `hitl` node itself does not accept
free-text input (resume continues at the successor), the input is transported
via a file in the run workspace:

1. **HITL node pauses** the run (UI takes over).
2. **Special UI** (or an agent) writes a gate file, e.g.
   `human-gate.json`:
   ```json
   { "action": "APPROVE", "round": 1, "instruction": "Approve the contract change", "notes": "" }
   ```
3. **Resume** → successor `node_human_gate_reader` (P0.4) reads/validates the file,
   materializes `round-NN.md` (section 1), and sets state (`human_action`,
   `human_round`, `human_instruction`).
4. **Decision node** routes based on `human_gate_reader.output.action`.

### Gate Overview

| Gate | Node | When | Input | Decision |
|---|---|---|---|---|
| Contract Approval | `n_hitl_contracts` | high-risk contract change | `action: APPROVE/REJECT` + reason | APPROVED → apply / REJECTED → POLICY_REJECTED |
| Final PR Approval | `n_hitl_pr` | risk classifier sets `hitl_required` | `action: APPROVE/REJECT` + reviewer comment | APPROVED → PR doc / REJECTED → POLICY_REJECTED |
| Escalation Rescue | `n_hitl_escalation` | budget exhaustion or ping-pong | `action: APPROVE/REJECT` + repair hint | APPROVED → build loop / REJECTED → POLICY_REJECTED |

### Available Infrastructure (P0)

- `node_human_gate_reader` — deterministic reader (validates action, enforces maxRounds, materializes round file, sets state).
- `node_file_json` — reads a JSON file and exposes fields as node output (for conditions/templates).
- `node_json_extract` — extracts a (dotted) JSON path into output/state.
- `HttpRequestNode` — parses the response as `response_json` (for sidecar gates).

**Advantage:** The human gates are now not only pause points, but can
transport **structured decisions with reasons** — analogous to the
idea loop app pattern (`apps/idea-loop-app/ui/app.js` + `human-gate.json`).

### 9.1 HITL with Structured Input (Analogous to Idea Loop)

To make a factory gate input-capable, the HITL node is extended with a
successor `node_human_gate_reader`:

```
n_hitl_contracts (hitl, pauses)
  → human_gate_reader (node_human_gate_reader, reads human-gate.json)
  → decision_contracts (decision: APPROVE/REJECT)
      → n_apply_contracts   (APPROVE)
      → end_policy_rejected (REJECT)
```

The special UI (or an agent) writes `human-gate.json` with
`{action, round, instruction, notes}` before resume. The reader validates, materializes
`round-NN.md` (section 1), and sets state. Decision nodes route based on
`human_gate_reader.output.action`.

**Note:** This pattern is already implemented in `wf_idea_loop.json` and
serves as a template for the factory gates.

---

## 10. Recovery Mechanisms

| Mechanism | Where | What |
|---|---|---|
| Blocker handler | phase 4.3 | analyzes blockers, decides RESCOPED/REPAIR/NEEDS_HUMAN/UNRECOVERABLE |
| Contract retry | phase 3.5 | on INVALID: back to contract designer (max. 2 retries) |
| Verification retry | phase 5.2 | on FAIL_RECOVERABLE: back to tests or build loop |
| Escalation | phase 5.3/5.4 | on exhaustion: HITL or abort |
| Test integrity snapshot | phase 2.5 | baseline for reward-hacking detection |

---

## 11. What the Run Does (Still) NOT Do (Known Gaps)

- **No rollback/undo** on a failed patch (workspace remains in an undefined state).
- **No automatic retry** for agent nodes (`n_contracts`, `n_build_loop`, `n_pr_doc`) — the run aborts.
- **Telemetry/audit are terminal** — a failure there loses the successful build.
- **No semantic validation** of agent outputs (missing fields are not detected; now partially possible via `node_json_validator` / `node_json_extract`).
- **Technology neutrality** is declarative (a hardcoded `qoc-java` profile).
- **HITL-with-input** is now available via `node_human_gate_reader` + `human-gate.json` (analogous to idea loop), but the factory gates do not use it yet (currently pause + resume without input). Migration of the 3 gates is P1.
- **Condition expressions:** The `ConditionEvaluator` supports `state.<key>`, `status`, `<node>.output`, and `<node>.output.<field>` plus comparisons, but **not** `&&`, `||`, `!`, or `outcome == ...`. Multiple conditions in the workflow are therefore not evaluated as written; in doubt, the first outgoing edge wins. See [12 — HITL Rework Analysis](12-workflow-hitl-rework-analysis.md).

*Sources: `qoc-config/workflows/wf_greenfield.json`, `sub_test_authoring.json`, `sub_verification_cascade.json`; historical: `qoc-config/workflows/old/sub_blocker_and_error_recovery.json`, [`docs/reference/opencode/factory-workflow-assessment.md`](../reference/opencode/factory-workflow-assessment.md)*
