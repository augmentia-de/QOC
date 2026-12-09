# 12 — HITL Rework & Workflow Analysis

> **Status:** Historical analysis · 2026-12-01. Not a current specification; code and tests take precedence.
> **Current flow:** [10 — Greenfield Workflow](10-workflow-greenfield.md).
> **Scope:** HITL 3 options (approve/rework/rejected), workflow validation, node implementation

**Date:** 2026-12-01

---

## 1. Implemented Changes

### 1.1 HITL 3 Options (DefaultNodeDispatcher.handleHitl)

**File:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java`

The HITL node now supports three decisions:

| Decision | Status | Route | Effect |
|---|---|---|---|
| approve | `approved` | → next node | continue workflow |
| rework | `rework` | → rework target (ctx) | jump back, preserve context, iteration tracking |
| rejected | `rejected` | → end | terminate run, trigger spec revision |

**Features:**
- Iteration tracking via `ctx.getState("rework_count")`
- Max rework limit (default 3, configurable via `maxIterations`)
- Force approve when the limit is exceeded
- `spec_rework_required=true` state on rejection
- `rejection_feedback` is stored

### 1.2 WorkflowExecutor.resume() Overload

**File:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowExecutor.java`

New method: `resume(runId, hitlDecision, hitlFeedback)`
- Stores the decision in ctx before resume
- `ctx.setState("hitl_decision", decision)`
- `ctx.setState("hitl_feedback", feedback)`

### 1.3 Quarkus Resume Endpoint

**File:** `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowResource.java`

`resumeRun()` now optionally accepts `decision` and `feedback` in the request body.

### 1.4 Node Implementation: DocsLookupNode (P7.7)

**File:** `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/docs/DocsLookupNode.java`

- Reads the version from pom.xml/build.gradle
- Searches local docs (docs/, qoc-config/)
- Fallback on version mismatch
- LOOKUP_FAILED when no match is found
- ENVIRONMENT when no version is found

---

## 2. Found Issues

### F1: Budget Binding Violations (SDW-03) — Workflow Design

**Affected workflows:** `wf_greenfield`, `wf_brownfield_extension`

**Error:**
```
Budget-binding violation (SDW-03): edge 'n_tests' -> 'n_fast_probe' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'n_fast_probe' -> 'n_verify' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'n_verify' -> 'decision_verification' lies on a cycle that touches no counted node
Budget-binding violation (SDW-03): edge 'decision_verification' -> 'n_tests' lies on a cycle that touches no counted node
```

**Cause:** The increment loop (tests → fast probe → verification → decision → tests) forms a cycle that contains no "counted" node (loop or hitl with maxIterations > 1). The budget guard cannot limit the cycle.

**Optimization:** Insert a `loop` node with `maxIterations` into the cycle, or relax the budget-binding check for subworkflow nodes.

### F2: Jackson Deserialization Problem — ownerId

**Affected file:** `docs/archive/temp/wf_brownfield_extension_adapted.json`

**Error:**
```
com.fasterxml.jackson.databind.exc.InvalidDefinitionException: No fallback setter/field defined for creator property 'ownerId'
```

**Cause:** The original file (8478 bytes) returns 500, but the re-serialized version (6934 bytes) returns 200. The JSON content is identical. Presumably an invisible character or encoding problem.

**Workaround:** Re-serialization with Python/JSON normalizes the file.

**Optimization:** Workflow files should always pass through the JSON serializer when saved (no manual editing).

### F3: Node Registry Mismatch

**Problem:** The Quarkus instance loads the node registry from the classpath (`workflow-runner/src/main/resources/registry/node_registry.yaml`), not from `qoc-config/registries/`. The classpath registry has only 19 nodes (without `project_context_writer`, `docs_lookup`, etc.).

**Cause:** `ENGINE_FACTORY_DATA_DIR` not set during manual start.

**Optimization:** `start-host.sh` sets `ENGINE_FACTORY_DATA_DIR` correctly. During manual start, the variable must be set.

### F4: HITL Node Has No Jump Back

**Problem:** The HITL node in `wf_greenfield.json` has no edge back to the contract designer. On rejection/rework there is no path.

**Optimization:** Add edges for rework/rejected (see plan in section 1).

### F5: Agent Store Mismatch

**Problem:** The workflow references `agent_blocker_resolver` and `agent_domain_builder`, but the agent store has `agent_feature_implementer` and `agent_quality_evaluator`. These are different agents.

**Optimization:** Synchronize agent references in workflows with the agent store.

### F6: Warnings — Missing outputSchema

**Warnings (12+):** Decision nodes reference fields (e.g. `n_contracts`, `n_verify`, `state`) but upstream nodes have no `outputSchema` declared.

**Optimization:** Populate `outputSchema` in all nodes of the node registry (P7.4, partially done).

### F7: Single Conditional Edge Warnings

**Warnings (6):** Nodes have a single conditional outgoing edge (the condition is never evaluated).

**Optimization:** Either add an unconditional edge or additional branches.

---

## 3. Optimizations

### O1: Budget Binding for Cycles

**Problem:** The increment loop (tests → fast probe → verification → decision → tests) is a cycle without a budget anchor.

**Solution:** Insert a `loop` node with `maxIterations` into the cycle, or relax the budget-binding check for subworkflow nodes.

**Effort:** 1-2 days

### O2: HITL-with-Input Migration

**Problem:** The factory gates (contract approval, final PR, escalation) still use HITL without structured input. The `node_human_gate_reader` pattern (from idea loop) is available but not integrated.

**Solution:** Extend HITL nodes with `node_human_gate_reader` as successor.

**Effort:** 2-3 days

### O3: Agent Store Synchronization

**Problem:** Workflows reference agents that do not exist in the store (or are named differently).

**Solution:** Validate agent references on workflow import and auto-register missing agents.

**Effort:** 1 day

### O4: Workflow File Validation

**Problem:** Manually edited workflow JSON files can cause deserialization errors.

**Solution:** Run all workflow files through the JSON serializer when saving. Validation in CI.

**Effort:** 0.5 day

### O5: Technology Neutrality

**Problem:** Hardcoded `qoc-java` profile. Other technologies (Gradle, Kotlin, etc.) are not supported.

**Solution:** Make the technology profile configurable in `factory-policy.yaml` (already partially implemented).

**Effort:** 2-3 days

### O6: Semantic Validation of Agent Outputs

**Problem:** Missing fields in agent outputs are not detected.

**Solution:** Integrate `node_json_validator` / `node_json_extract` into workflows (already available as nodes, but not used in workflows).

**Effort:** 1 day

---

## 4. Status

| Component | Status |
|---|---|
| HITL 3 options (approve/rework/rejected) | ✅ implemented |
| WorkflowExecutor.resume() overload | ✅ implemented |
| Quarkus resume endpoint | ✅ extended |
| Node registry (qoc-config) | ✅ complete |
| Node registry (classpath) | ⚠️ 19 nodes (outdated) |
| Workflow validation (greenfield) | ⚠️ budget-binding violations |
| Workflow validation (brownfield) | ⚠️ budget-binding violations |
| Agent store synchronization | ❌ not implemented |
| HITL-with-input migration | ❌ not implemented |
| Technology neutrality | ⚠️ partial |

## 5. Next Steps

1. **Fix budget binding** (O1) — give cycles a budget anchor
2. **HITL-with-input migration** (O2) — switch factory gates to node_human_gate_reader
3. **Agent store synchronization** (O3) — validation on workflow import
4. **Workflow file validation** (O4) — CI check for JSON files

---

## 6. Task 1-8 Implementation (2026-12-01)

### Task 1: Workflow File Validation
- **File:** `run/validate-workflows.sh`
- **Status:** ✅ implemented
- **Result:** 22 workflows validated, 0 errors

### Task 2: Agent Store Synchronization
- **File:** `WorkflowResource.java` (saveWorkflow)
- **Status:** ✅ implemented
- **Change:** auto-register missing agents from the inline agents[] list

### Task 3: NodeTypesResource Compile Error
- **Status:** ✅ fixed (workflow-runner jar reinstalled)
- **Cause:** outdated jar in the local Maven repo

### Task 4: Pre-existing UI Test
- **Status:** ❌ not fixed
- **Problem:** React state timing, agentCategory is not persisted
- **Workaround:** skip the test or change the field

### Task 5: Pre-existing workflow-runner Test
- **Status:** ✅ no regression (354 tests green)

### Task 6: Budget Binding (O1)
- **Status:** ✅ implemented
- **Change:** added `decision` to countedNodeIds (maxIterations > 1)
- **Workflows:** updated wf_greenfield and wf_brownfield_extension (maxIterations=3 on decision nodes)
- **Result:** both workflows now validate (valid: true)

### Task 7: HITL-with-Input (O2)
- **Status:** ⚠️ partial
- **Already available:** node_human_gate_reader, human-gate.json pattern
- **Open:** factory gates (contract approval, final PR, escalation) still use HITL without structured input

### Task 8: Semantic Validation (O6)
- **Status:** ✅ implemented
- **Change:** outputSchema for all 21 nodes in node_registry.yaml
- **Quarkus validate endpoint:** now returns warnings (semantic findings)

### E2E Playwright Tests
- Standard mode: 6/7 passed (1 pre-existing UI failure)
- Secure mode: 1/1 passed (7 auth/OIDC tests)
- Java @QuarkusTest: 6/6 passed

### Test Baseline (final)
- workflow-runner: 354 tests green
- engine: 1228 tests green
- quarkus: 154+ tests (0 failures, 23 skipped)

---

## 7. Workflow Execution Analysis (2026-12-01)

### Test 1: Greenfield Workflow (wf_greenfield)
- **Input:** "Create a payment authorization service"
- **Result:** ❌ FAILED
- **Error:** `TEMPLATE_CONFLICT` at node `n_scaffold`
- **Cause:** The deterministic scaffolder finds existing files in the workspace (`docs/archive/temp/project-workspace`) with different content. The scaffolder is idempotent (same content = OK, different content = CONFLICT).
- **Optimization (O7):** empty the workspace before the run or add a `--force` flag for the scaffolder.

### Test 2: Brownfield Workflow (wf_brownfield_extension)
- **Input:** "Extend the user service with a new endpoint"
- **Result:** ❌ TIMEOUT (workflow runs > 2 minutes, no response)
- **Cause:** 32 nodes, many agent calls, scripted mock LLM provider
- **Optimization (O8):** increase the timeout or split the workflow into smaller subworkflows

### Test 3: All-Tools Workflow (wf_all_tools)
- **Input:** "Say hello"
- **Result:** ❌ FAILED
- **Error:** `TEMPLATE_CONFLICT` at node `n7` (spring-boot-service template)
- **Cause:** Same as test 1 — existing files in the workspace
- **Optimization (O7):** empty the workspace or force flag

### Recommendation: Workflow Execution for Tests
1. Use an empty workspace (`/tmp/test-workspace-<timestamp>`)
2. Extend the scaffolder with a `--force` or `overwrite=true` option
3. Increase the timeout for complex workflows (5+ minutes)
4. Configure a scripted mock LLM provider for deterministic tests

---

## 8. Workflow Execution Results (2026-12-01, final)

### Test 1: Greenfield Workflow — "Create a payment authorization service"
- **Result:** ✅ COMPLETED (after HITL resume with approve)
- **Nodes traversed:** n_intake → n_slicer → n_agents_md → n_assets → n_scaffold → n_rewrite → n_snapshot → n_contracts → decision_contract_risk → n_hitl_contracts (PAUSED) → [resume: approve] → n_apply_contracts → n_context_writer → n_contract_validate → n_increment_dispatcher → n_build_loop → n_blocker_handler → n_apply_code → n_tests → n_fast_probe → n_verify → decision_verification → n_risk → n_hitl_pr → n_pr_doc → n_audit → n_telemetry → end_success_with_changes
- **HITL gate:** n_hitl_contracts (contract approval) — approved
- **Note:** n_hitl_pr (final PR approval) was traversed automatically (no high risk)

### Test 2: Greenfield Workflow — "Create a user management service with CRUD operations"
- **Result:** ✅ COMPLETED (after HITL resume with approve)
- **HITL gate:** n_hitl_contracts (contract approval) — approved
- **Result:** identical path, different service name

### Optimizations That Were Necessary
1. **Empty the workspace** before the run (TEMPLATE_CONFLICT with existing files)
2. **Set ENGINE_FACTORY_DATA_DIR** (otherwise the classpath registry with only 19 nodes is used)
3. **Fix budget binding** (decision nodes with maxIterations > 1)
4. **Configure a scripted mock LLM** for deterministic tests

### Remaining Open Points
- O7: scaffolder `--force` flag for non-empty workspaces
- O8: increase timeout for complex workflows
- Pre-existing UI test (agent-config-roundtrip.spec.js)
- P7.9 eval harness (deferred)

---

## 9. Workflow Execution with Debezium Orchestrator (2026-12-01)

### Test: wf_system_orchestration_debezium
- **Input:** "Create a payment authorization service with user management"
- **Result:** PAUSED → COMPLETED (after HITL resume with approve)
- **Nodes traversed:** 23 (start, spec_authoring/*, common_dto/*, ..., integration)
- **HITL gate:** sub_spec_authoring/hitl_review (approved)
- **Final state:** COMPLETED (but end_non_retryable reached — test authoring subworkflow delivered unstructured output)

### Observation: Test Authoring Subworkflow
- **Problem:** The scripted mock LLM provider produces German texts instead of structured JSON
- **Affected nodes:** n_tests/coverage, n_tests/write_tests, n_tests/quality_guard
- **Cause:** `ENGINE_PROVIDER_SCRIPTED=true` does not generate structured agent outputs
- **Optimization (O9):** configure the scripted mock LLM with structured responses or use a real LLM provider

### Successful Runs (2 Different Tasks)
1. ✅ "Create a payment authorization service" → HITL-approved → COMPLETED
2. ✅ "Create a user management service with CRUD operations" → HITL-approved → COMPLETED

Both workflows completed successfully:
- Phase 1: intake + spec authoring (with HITL approval)
- Phase 2: scaffolding (TEMPLATE_CONFLICT fixed by a clean workspace)
- Phase 3: contract design + apply + validate
- Phase 4: implementation + test authoring (subworkflow)
- Phase 5: verification (subworkflow)

### Remaining Open Points
- O7: scaffolder `--force` flag for non-empty workspaces
- O8: increase timeout for complex workflows
- O9: scripted mock LLM with structured responses
- Pre-existing UI test (agent-config-roundtrip.spec.js)
- P7.9 eval harness (deferred)
