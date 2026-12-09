# QOC Software Factory — Complete Documentation

> **Status:** 2026-11-26
> **Scope:** QOC Session Engine + factory workflow system (`wf_greenfield_01_14`)
> **Sources:** `docs/archive/temp/`, `docs/reference/factory/`, `qoc-config/`, `docs/architecture/`, `docs/spec/`

---

## Detailed Specifications

This overview is complemented by the verifiable spec series
[`../factory-spec/`](../factory/spec/README.md):

| File | Topic |
|---|---|
| [01](../factory/spec/01-architecture.md) | QOC modules, layers, rules |
| [02](../factory/spec/02-session-engine.md) | sessions, journal, tools, permissions |
| [03](../factory/spec/03-workflow-engine.md) | graph model, executor, recovery |
| [04](../factory/spec/04-factory-and-terms.md) | classification, naming system, workflows |
| [05](../factory/spec/05-workflow-overview.md) | 31 nodes, 54 edges, 6 phases |
| [06](../factory/spec/06-agent-definitions.md) | agent JSON, roles, tools, guardrails |
| [07](../factory/spec/07-handoff-formats.md) | envelope + handoff schemas |
| [08](../factory/spec/08-deterministic-nodes.md) | node catalog with I/O and exit codes |
| [09](../factory/spec/09-error-handling.md) | status, error codes, budgets, retries |
| [10](../factory/spec/10-quality-gates.md) | `factory-policy.yaml` + 6 gates |
| [11](../factory/spec/11-archunit-rules.md) | 8 ArchUnit rules |
| [12](../factory/spec/12-execution-flow.md) | 22 steps end-to-end |
| [13](../factory/spec/13-subworkflows.md) | `sub_test_authoring`, `sub_verification_cascade` |
| [14](../factory/spec/14-context-execution-policy.md) | ContextAssembler, ExecutionPolicy |
| [15](../factory/spec/15-configuration.md) | `qoc-config/` + fallback chain |
| [16](../factory/spec/16-blocker-recovery.md) | diagnosis + implementation plan |
| [17](../factory/spec/17-test-infrastructure.md) | 7 core tests + 3 planned |

---

## Part I: QOC — Session Engine & Workflow Platform

### 1. What Is QOC?

QOC (Quarkus OpenCode) is a Java 21 implementation of a **session engine** for
AI-assisted software development. It combines:

- **Session management** (chat, agents, tools, permissions)
- **Workflow engine** (deterministic graph execution with agent nodes)
- **MCP integration** (Model Context Protocol for external tools)
- **RBAC** (role-based access control, ownership)
- **Persistence** (PostgreSQL/SQLite/in-memory/file)
- **Observability** (tracing, audit, retention)

### 2. Architecture

```
┌─────────────────────────────────────────────────────┐
│  Quarkus Outer Skin (de.augmentia.qoc)              │
│  HTTP/REST, OIDC, MCP client, A2A, UI               │
├─────────────────────────────────────────────────────┤
│  Engine (de.augmentia.oc.engine.http.Engine)        │
│  Wire: storage, registry, MCP, A2A, tools            │
├─────────────────────────────────────────────────────┤
│  Engine Core (de.augmentia.oc.engine.core)          │
│  Pure Java — no Quarkus/CDI/Jackson/HTTP            │
│  ┌──────────┐ ┌──────────┐ ┌──────────┐           │
│  │ Session  │ │ Workflow │ │  Tools   │           │
│  │ Service  │ │ Runner   │ │ Registry │           │
│  └──────────┘ └──────────┘ └──────────┘           │
│  ┌──────────┐ ┌──────────┐ ┌──────────┐           │
│  │ Journal  │ │ Context  │ │ Permission│           │
│  │ (Events) │ │ Builder  │ │  Engine  │           │
│  └──────────┘ └──────────┘ └──────────┘           │
├─────────────────────────────────────────────────────┤
│  Adapters (de.augmentia.oc.engine.adapter.*)        │
│  SQL (Postgres/SQLite) | Memory | FS | HTTP | Proc │
└─────────────────────────────────────────────────────┘
```

### 3. Core Components

#### 3.1 Session Engine
- **SessionService**: creates, manages, and terminates sessions
- **Conversation**: message history (user/assistant/tool)
- **Journal**: event sourcing (all actions as events)
- **Snapshot**: state snapshots for recovery
- **ToolRuntime**: tool execution with permissions and hooks

#### 3.2 Workflow Engine
- **WorkflowDefinition**: graph of nodes + edges + conditions
- **NodeDispatcher**: executes nodes (agent, MCP, deterministic, HITL, decision, loop, subworkflow)
- **ConditionEvaluator**: deterministic condition evaluation for edges
- **WorkflowContext**: shared state between nodes
- **WorkflowRunJournal**: event sourcing for workflow runs (crash recovery)
- **WorkflowExecutor**: orchestrates execution

#### 3.3 Node Types

| Type | Description | Example |
|---|---|---|
| `start` | entry point | `n_start` |
| `end` | endpoint (with outcome) | `end_success_with_changes` |
| `agent` | LLM agent (subagent) | `n_contracts`, `n_build_loop` |
| `mcp` | deterministic MCP node | `n_intake`, `n_scaffold` |
| `hitl` | human-in-the-loop (pause) | `n_hitl_contracts` |
| `decision` | branch (condition) | `decision_contract_risk` |
| `loop` | loop with maxIterations | `n_build_loop` (maxIterations: 36) |
| `subworkflow` | embedded subworkflow | `n_tests`, `n_verify` |
| `compact` | context compression | — |

#### 3.4 Agent System (Two Levels)

**QOC agents** (Markdown/config):
- defined in `qoc-config/agents/*.json` or `.md`
- loaded via `EngineConfig` (settings.json)
- own tools, permissions, model tier

**Workflow agents** (unified store):
- `WorkflowDefinition.Agent` record (id, name, model, tools, permissions, rolesAllowed, mode, skills)
- SSOT: `AgentStorePort` (file/in-memory/SQLite/Postgres)
- import from QOC agents on startup (`WorkflowRecovery.importQocAgents()`)

#### 3.5 Tools & MCP
- **Built-in tools**: read, write, edit, glob, grep, shell, web_fetch, etc.
- **MCP servers**: external tools via Model Context Protocol
- **MCP client resource**: `/api/mcp-client/servers` (CRUD, reload, tools)
- **Persistence**: `./mcp-servers.json` (UI-registered servers survive restarts)
- **Relative URLs**: `/api/test/mcp` → `http://localhost:<port>/api/test/mcp`

#### 3.6 Permissions & RBAC
- **PermissionEngine**: least privilege or allow-all (config: `engine.permission.default`)
- **RBAC**: `ownerId` + `rolesAllowed` on WorkflowDefinition/Agent
- **Principal**: user, admin, system (via `X-System-Token`)
- **SessionAccessGuard**: manual authorization (no `@RolesAllowed` on proxy classes)

#### 3.7 Persistence

| Mode | Engine runtime | Workflows | Agents | MCP servers |
|---|---|---|---|---|
| `memory` | in-memory (ephemeral) | in-memory | in-memory | JSON file |
| `file` | in-memory (ephemeral) | file (JSON) | file (JSON) | JSON file |
| `sqlite` | SQLite DB | SQLite DB | SQLite DB | JSON file |
| `postgres` | Postgres DB | Postgres DB | Postgres DB | JSON file |

File first, DB override: files are loaded first, DB data takes precedence.

---

## Part II: Software Factory — `wf_greenfield_01_14`

### 4. What Is the Software Factory?

The **Java Software Factory** is a deterministically controlled workflow that
automates complete greenfield software development:

```
Spec → Intake → Slice → Scaffold → Contracts → Build → Test → Verify → Deliver
```

All steps run as a QOC workflow (`wf_greenfield_01_14`), controlled by
a graph of nodes, edges, and conditions. LLM agents work only
**inside** agent nodes; routing, branching, and gates are deterministic.

### 5. Workflow Overview (31 Nodes, 54 Edges)

#### 5.1 Phase 0: Intake & Analysis

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_intake` | mcp | `node_policy_intake_validator` | validate job descriptor, classify risk |
| `n_slicer` | mcp | `node_spec_completeness_and_slicer` | slice spec into increments |
| `n_assets` | mcp | `node_shared_asset_discovery` | discover shared assets |

**Intake check:** mandatory fields, repository suitability, initial risk
(MEDIUM_RISK if DB engine ≠ NONE).

**Slicer:** decomposes the spec into increments with `layer_focus`, `target_packages`,
`depends_on`, `contract_refs`. Supports nested `validated_job_descriptor`.

**Asset discovery:** finds reusable libraries, enterprise starters,
BOM versions.

#### 5.2 Phase 1: Scaffolding

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_scaffold` | mcp | `node_deterministic_scaffolder` | generate project skeleton |
| `n_rewrite` | mcp | `node_openrewrite_executor` | apply standard recipes |
| `n_snapshot` | mcp | `node_test_integrity_snapshot` | test baseline (SHA-256) |

**Scaffolder:** renders templates (Maven, ArchUnit, logging, Docker, CI).
Idempotent: identical files = no conflict.

**OpenRewrite:** Java 21 upgrade, Jakarta migration, JUnit 5, etc.

**Snapshot:** SHA-256 hashes over `src/test/**` + build config (protection against
reward hacking).

#### 5.3 Phase 2: Contract Design

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_contracts` | agent | `agent_contract_designer` | OpenAPI, Avro, Flyway, transaction boundary |
| `decision_contract_risk` | decision | — | risk-based branching |
| `n_apply_contracts` | mcp | `node_patch_applier` | apply contract artifacts |
| `n_contract_validate` | mcp | `node_contract_validator` | OpenAPI/Avro/SQL dry run |
| `n_increment_dispatcher` | mcp | `node_increment_dispatcher` | dispatch increments |
| `n_hitl_contracts` | hitl | — | HITL on HIGH_RISK |

**Contract designer:** designs OpenAPI 3.1, Avro schemas (BACKWARD_TRANSITIVE),
Flyway migrations (V1), transaction boundary plan. No production code.

**Patch applier:** path protection (allowed paths only), `git apply --check`,
secret scan. Exit: `PATCH_APPLIED`, `PATH_POLICY_VIOLATION`, `PATCH_CONFLICT`.

**Contract validator:** dry-run validation of OpenAPI/Avro/SQL.

#### 5.4 Phase 3: Domain Build (Loop)

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_build_loop` | agent (loop) | `agent_domain_builder` | domain code per increment (max 36 iterations) |
| `n_apply_code` | mcp | `node_patch_applier` | apply code patches |

**Domain builder:** implements one increment against approved contracts.
- Layering: `api` → `application` → `domain` → `persistence`
- Java 21: records, constructor injection, Jakarta
- JPA: LAZY fetch, N+1 prevention
- Scope: only `target_packages` under `src/main/**`
- Forbidden: contract files, ArchUnit tests, existing tests, POM

**Exit:** `PATCH_READY` (with unified_diff) or `BLOCKED`

**Problem:** on `BLOCKED` → `end_non_retryable` (no recovery). Planned:
`agent_blocker_resolver` for re-scope/HITL.

#### 5.5 Phase 4: Test Authoring

| Node | Type | Description |
|---|---|---|
| `n_tests` | subworkflow | `sub_test_authoring` (SPECIFICATION mode) |

**Subworkflow `sub_test_authoring`:**
1. `agent_test_writer` — JUnit 5 + Testcontainers
2. `node_patch_applier` (guarded) — path protection for `src/test/**`
3. test smell check (empty tests, `@Disabled`, `Thread.sleep`, query count)

**Test writer:** unit, slice, integration tests. N+1 query guard, Kafka DLQ.
Forbidden: production code, ArchUnit tests, test deletion.

#### 5.6 Phase 5: Quality & Verification

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_quality` | agent | `agent_quality_evaluator` | code review (evaluator-optimizer) |
| `n_fast_probe` | mcp | `node_gate_compile_and_unit` | quick test |
| `n_verify` | subworkflow | `sub_verification_cascade` | 6-stage verification |

**Quality evaluator:** read-only reviewer.
- Anti-duplication (clone detection ≥ 5 lines)
- Simplicity (no single-impl interfaces)
- Error handling (no error masking)
- Maintainability (complexity, smells)
- Exit: `ACCEPTABLE` or `NEEDS_REFACTORING` (with findings)

**Verification cascade (6 stages):**

| Stage | Name | Check | Error code | Jump back |
|---|---|---|---|---|
| 1 | Compile & ArchUnit | `mvn compile` + ArchUnit | `ERR_ARCHUNIT_VIOLATION` | step_7a |
| 2 | Unit tests | JUnit 5 + AssertJ | `ERR_UNIT_TEST_FAILURE` | step_7a/7b |
| 3 | Integration/Testcontainers | PG + Kafka, Flyway | `ERR_INTEGRATION_TEST_FAILURE` | step_7a |
| 4 | JaCoCo coverage | ≥ 80% instructions | `ERR_COVERAGE_BELOW_THRESHOLD` | step_7b |
| 5 | Static analysis | SpotBugs/PMD/OWASP | `ERR_STATIC_ANALYSIS_FAILURE` | step_7a |
| 6 | Test integrity | no `@Disabled`, `Thread.sleep`, query count | `ERR_TEST_SMELL` / `ERR_N_PLUS_ONE_QUERY` | step_7b |

**Verification decision:**
- `PASS` → `n_risk`
- `FAIL_HARD` → `end_non_retryable`
- `FAIL_RECOVERABLE` (test/smell) + budget OK → `n_tests` (rework)
- `FAIL_RECOVERABLE` (code) + budget OK → `n_build_loop` (rework)
- `FAIL_RECOVERABLE` + budget exhausted → `decision_escalation`

#### 5.7 Phase 6: Delivery

| Node | Type | Tool/Agent | Description |
|---|---|---|---|
| `n_risk` | mcp | `node_policy_risk_classifier` | classify risk |
| `n_hitl_pr` | hitl | — | HITL: final PR approval |
| `n_pr_doc` | agent | `agent_pr_documenter` | PR documentation |
| `n_audit` | mcp | `node_audit_logger_and_pr_creator` | audit + create PR |
| `n_telemetry` | mcp | `node_telemetry_collector` | collect telemetry |

**Risk classifier:** LOW/MEDIUM/HIGH based on changed paths
(DB migration, security, contract change).

**PR documenter:** generates PR title + Markdown body from gate reports,
contract artifacts, increment summary.

---

### 6. Agent Definitions (JSON Format)

All agents in `qoc-config/agents/*.json`:

```json
{
  "id": "agent_contract_designer",
  "name": "Contract Designer",
  "version": "1.0.0",
  "category": "factory",
  "model": "",
  "modelTier": "reasoning-high",
  "temperature": 0.1,
  "maxTokens": 32000,
  "topP": 1.0,
  "maxTurns": 40,
  "maxCost": 1.0,
  "mode": "all",
  "active": true,
  "requiresHITL": false,
  "rolesAllowed": ["*"],
  "tools": ["read", "grep", "glob", "mcp.search.find_similar_code", "mcp.graph.get_impact_slice"],
  "forbiddenActions": ["WRITE_JAVA_PRODUCTION_CODE", "MODIFY_EXISTING_TESTS", ...],
  "jsonOutput": true,
  "systemPromptRef": "prompts/agent_contract_designer.system.md"
}
```

**Model tiers:**

| Tier | Use | maxTokens | maxTurns |
|---|---|---|---|
| `reasoning-high` | contract design, quality eval | 16k-32k | 30-40 |
| `coding-high` | domain builder | 64k | 60 |
| `coding-standard` | test writer | 32k | 50 |
| `fast-standard` | PR documenter | 8k | 15 |

**Tools:** allowlist per agent (no shell catch-all).
**Forbidden actions:** explicit prohibitions (e.g. `MODIFY_POM_OR_GRADLE`).

---

### 7. Handoff Formats (JSON)

#### 7.1 SubagentExecutionHandoff (Base)

```json
{
  "schema_version": "1.0.0",
  "run_id": "...",
  "timestamp_utc": "2026-...",
  "producer": "agent_domain_builder",
  "status": "SUCCESS_WITH_CHANGES",
  "outcome": "PATCH_READY",
  "rationale": "...",
  "unified_diff": "--- a/...\n+++ b/...\n...",
  "target_packages": ["com.enterprise.payments.auth.domain"],
  "contract_refs": [{"artifact_id": "art-openapi-v1", "kind": "OPENAPI", "uri": "..."}],
  "budgets": { "tokens_used": 42000, "max_tokens": 450000, ... }
}
```

#### 7.2 ContractDesignBundle (n_contracts)

```json
{
  "outcome": "CONTRACT_DEFINED",
  "risk_flags": [],
  "contract_design": {
    "contracts": [{"kind": "OPENAPI", "path": "...", "change_type": "ADDED"}],
    "openapi_spec": "...",
    "avro_schemas": ["..."],
    "db_migration_script_sql": "CREATE TABLE ...",
    "transaction_boundary_plan": {
      "use_cases": [{"use_case_id": "UC-01", "transactional_method": "...", "isolation_level": "READ_COMMITTED", "messaging_guarantee": "TRANSACTIONAL_OUTBOX"}]
    }
  }
}
```

#### 7.3 SubVerificationCascadeHandoff (n_verify)

```json
{
  "gate_status": "PASS" | "FAIL_RECOVERABLE" | "FAIL_HARD",
  "failed_stage": "TEST_SMELL" | "COVERAGE" | ...,
  "structured_diagnostics": [{"error_code": "ERR_N_PLUS_ONE_QUERY", "file": "...", "line": 42}],
  "fingerprint_count": 1,
  "ping_pong": false,
  "budget_ok": true
}
```

#### 7.4 WorkflowStateEnvelope (Overall State)

```json
{
  "schema_version": "1.0.0",
  "run_id": "...",
  "context": { "job_descriptor": {...}, "increment_plan": [...], "increment_state": {...} },
  "artifacts": [{"artifact_id": "...", "kind": "...", "uri": "..."}],
  "budgets": { "current_workflow_iterations": 4, "max_workflow_iterations": 12, ... },
  "status": "SUCCESS"
}
```

---

### 8. Deterministic Nodes (Catalog)

#### 8.1 Intake & Analysis

| Node | Inputs | Outputs | Exit codes |
|---|---|---|---|
| `node_policy_intake_validator` | ticket_payload, repo_metadata, policy_rules | validated_job_descriptor, initial_risk_tier | VALID, REJECTED_POLICY, MISSING_INPUT |
| `node_spec_completeness_and_slicer` | service_spec_ref, base_package | increment_plan[], missing_spec_items | SPEC_COMPLETE, SPEC_INCOMPLETE |
| `node_shared_asset_discovery` | workspace_path | mandatory_shared_dependencies, reuse_candidates | ANALYZED |
| `node_lst_and_dependency_analyzer` | workspace_path, target_modules | partial_dependency_graph, circular_dependencies | ANALYZED, BUILD_ENV_BROKEN, CIRCULAR_DEPENDENCY_DETECTED |

#### 8.2 Transformations & Scaffolding

| Node | Inputs | Outputs | Exit codes |
|---|---|---|---|
| `node_deterministic_scaffolder` | template_id, service_name, base_package, bom_versions | scaffolded_files[], initial_archunit_rules | SCAFFOLDED, TEMPLATE_CONFLICT |
| `node_openrewrite_executor` | workspace_path, recipe_list | git_diff_patch, applied_recipes_report | APPLIED_WITH_CHANGES, NO_CHANGES_NEEDED, RECIPE_EXECUTION_ERROR |
| `node_patch_applier` | workspace_path, candidate_patch | applied_files[], patch_status | PATCH_APPLIED, PATH_POLICY_VIOLATION, PATCH_CONFLICT |
| `node_test_integrity_snapshot` | workspace_path | test_integrity_baseline (SHA-256) | SNAPSHOT_CREATED |

#### 8.3 Verification & Quality

| Node | Inputs | Outputs | Exit codes |
|---|---|---|---|
| `node_gate_compile_and_unit` | workspace_path | compile_status, test_results | PASS, FAIL |
| `node_contract_validator` | contract_artifacts | validation_result | VALID, INVALID |
| `node_increment_dispatcher` | increment_plan, contract_artifacts | dispatched_increment | DISPATCHED |
| `node_policy_risk_classifier` | changed_files, gate_report | risk_tier, hitl_required | CLASSIFIED |
| `node_audit_logger_and_pr_creator` | pr_documentation, gate_report | pr_url, audit_entry | PR_CREATED |
| `node_telemetry_collector` | run_metrics | telemetry_report | COLLECTED |

---

### 9. Error Handling & Status Model

#### 9.1 Global Status Values

| Status | Group | Meaning | Follow-up action |
|---|---|---|---|
| `SUCCESS` | success | completed without changes | next step |
| `SUCCESS_WITH_CHANGES` | success | completed with changes | next step / verification |
| `SUCCESS_NO_CHANGES` | success | no changes needed | directly to the next relevant step |
| `RETRYABLE_FAILURE` | error | fixable through rework | retry (with backoff & budget) |
| `NON_RETRYABLE_FAILURE` | error | structural defect / reward hacking | immediate abort + alert |
| `POLICY_REJECTED` | governance | policy violation | abort or compliance escalation |
| `AWAITING_APPROVAL` | HITL | human approval | pause until approval/rejection |
| `AWAITING_INPUT` | HITL | incomplete spec | pause + request input |
| `BUDGET_EXCEEDED` | limit | budget reached | controlled end + diagnosis |
| `TIMEOUT` | limit | time limit exceeded | abort + partial state |
| `CANCELLED` | control | explicit abort | clean end + audit |

#### 9.2 Standard Error Codes

| Code | Status | Retry? | Cause | Recovery |
|---|---|---|---|---|
| `ERR_REWARD_HACKING` | NON_RETRYABLE | no | test deleted/@Disabled/excludes changed | hard abort, discard branch |
| `ERR_CIRCULAR_DEPS` | NON_RETRYABLE | no | circular module dependencies | abort + escalation |
| `ERR_COMPILE_API` | RETRYABLE | yes | incompatible API | gap fixer with compiler log |
| `ERR_TEST_ASSERTION` | RETRYABLE | yes | functional test failed | diagnosis to subagent |
| `ERR_N_PLUS_ONE_QUERY` | RETRYABLE | yes | too many SQL statements | JPA fetch/query optimization |
| `ERR_SCHEMA_CONFLICT` | AWAITING_APPROVAL | conditional | inconsistent DB change | architect checkpoint |
| `ERR_CONTRACT_BREAK` | RETRYABLE | yes (except major) | unintended contract break | restore compatibility |
| `ERR_ARCHUNIT_VIOLATION` | RETRYABLE | yes | layer violation | refactoring + rerun |
| `ERR_SMELL_OR_CLONE` | RETRYABLE | yes | code clones ≥ 5 lines | consolidation |
| `ERR_CVE_CRITICAL` | RETRYABLE | yes | vulnerable dependency (CVSS ≥ 7) | OpenRewrite/BOM update |
| `ERR_POLICY_VIOLATION` | POLICY_REJECTED | no | forbidden license/secret/path | immediate block |

#### 9.3 Budget Policy (execution_policy.yaml)

```yaml
global_limits:
  max_total_workflow_iterations: 8
  max_wall_clock_seconds: 2400
  max_total_tokens_per_run: 450000
  max_total_cost_usd_per_run: 15.00
  max_tool_calls_per_run: 120

node_limits:
  agent_domain_builder:
    max_iterations: 36
    max_tokens: 64000
    max_cost_usd: 1.00
  agent_contract_designer:
    max_iterations: 3
    max_tokens: 32000
    max_cost_usd: 1.00
  agent_test_writer:
    max_iterations: 5
    max_tokens: 32000
    max_cost_usd: 0.80
  agent_quality_evaluator:
    max_iterations: 2
    max_tokens: 16000
    max_cost_usd: 0.50
  agent_pr_documenter:
    max_iterations: 1
    max_tokens: 8000
    max_cost_usd: 0.20
```

#### 9.4 Retry Rules

- **Quality gate rework:** `NEEDS_REFACTORING` → back to domain builder (max 2 retries)
- **Verification rework:** `FAIL_RECOVERABLE` → back to test writer (test/smell) or domain builder (code)
- **Fingerprint guard:** ≥ 2 identical error fingerprints → escalation
- **Ping-pong guard:** alternating errors between nodes → escalation
- **Budget guard:** on budget overrun → `decision_escalation`

---

### 10. Quality Gates (factory-policy.yaml)

```yaml
test_integrity:
  forbid_deleting_existing_tests: true
  forbid_new_disabled_annotations: true
  protected_build_paths: ["pom.xml", "src/test/**/archunit/**"]
  min_line_coverage_delta: -0.5

code_quality:
  max_duplicate_block_lines: 5
  max_new_design_smells: 0
  max_new_implementation_smells: 2
  forbid_empty_catch_blocks: true
  max_method_cyclomatic_complexity: 12

persistence_gates:
  require_flyway_or_liquibase_dry_run: true
  forbid_destructive_sql_without_flag: ["DROP TABLE", "DROP COLUMN", "TRUNCATE"]
  max_queries_per_slice_operation: 5

contract_gates:
  openapi: { forbid_breaking_changes: true }
  kafka_schemas: { compatibility_mode: "BACKWARD_TRANSITIVE", require_dlq_configuration: true }

security_gates:
  fail_on_cvss_score_gte: 7.0
  forbid_hardcoded_secrets: true
  allowed_licenses: ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0"]

risk_classification:
  high_risk_triggers:
    - path_matches: "src/main/resources/db/migration/**"
    - path_matches: "**/security/**"
    - gate_event: "CONTRACT_SCHEMA_MODIFIED"
  approval_routing:
    LOW_RISK: ["auto-merge-or-batch-review"]
    MEDIUM_RISK: ["team-developer"]
    HIGH_RISK: ["senior-engineer", "domain-architect"]
```

---

### 11. Architecture Fitness Tests (ArchUnit)

Reusable rules in `EnterpriseArchitectureFitnessTest.java`:

1. **Layer separation:** `api` → `application` → `domain` → `persistence` (no reversal)
2. **No circular package dependencies**
3. **No field injection** (`@Autowired` on fields forbidden)
4. **No `System.out`/`System.err`** (structured logging)
5. **JPA entities not in the API layer**
6. **JPA collections: LAZY fetching**
7. **Kafka consumers in the messaging package**
8. **No empty catch blocks**

---

### 12. Execution Flow (Step by Step)

```
1. Intake (n_intake)
   └─ Validates job descriptor, classifies risk
   └─ VALID → slicer | REJECTED_POLICY → end_policy_rejected | MISSING_INPUT → end_awaiting_input

2. Spec slicer (n_slicer)
   └─ Decomposes spec into increments (layer_focus, target_packages, depends_on)
   └─ SPEC_COMPLETE → assets | SPEC_INCOMPLETE → end_awaiting_input

3. Asset discovery (n_assets)
   └─ Finds reusable libraries, starters, BOM versions
   └─ ANALYZED → scaffold

4. Scaffolding (n_scaffold)
   └─ Renders project skeleton (Maven, ArchUnit, Docker, CI)
   └─ SCAFFOLDED → OpenRewrite

5. OpenRewrite (n_rewrite)
   └─ Java 21, Jakarta, JUnit 5, etc.
   └─ APPLIED → snapshot

6. Test snapshot (n_snapshot)
   └─ SHA-256 hashes over src/test/**
   └─ SNAPSHOT_CREATED → contracts

7. Contract design (n_contracts) [AGENT]
   └─ OpenAPI 3.1, Avro, Flyway, transaction boundary
   └─ CONTRACT_DEFINED → risk decision

8. Risk decision (decision_contract_risk)
   └─ LOW/MEDIUM → apply | HIGH → HITL

9. Apply contracts (n_apply_contracts)
   └─ Apply patch (path protection)
   └─ PATCH_APPLIED → contract validate

10. Contract validate (n_contract_validate)
    └─ Dry-run validation
    └─ VALID → increment dispatcher | INVALID (retries < 2) → contracts

11. Increment dispatcher (n_increment_dispatcher)
    └─ Dispatches increments
    └─ DISPATCHED → build loop

12. Domain build (n_build_loop) [AGENT, LOOP]
    └─ Implements increment (max 36 iterations)
    └─ PATCH_READY → apply code | BLOCKED → end_non_retryable (⚠️ no recovery!)

13. Apply code (n_apply_code)
    └─ Apply code patch
    └─ PATCH_APPLIED → test authoring

14. Test authoring (n_tests) [SUBWORKFLOW]
    └─ Unit/slice/integration tests
    └─ SUCCESS → quality eval

15. Quality eval (n_quality) [AGENT]
    └─ Code review (evaluator-optimizer)
    └─ ACCEPTABLE → fast probe | NEEDS_REFACTORING (retries < 2) → build loop

16. Fast probe (n_fast_probe)
    └─ Quick test (compile + unit)
    └─ PASS (not all done) → increment dispatcher | PASS (all done) → verify

17. Verification (n_verify) [SUBWORKFLOW]
    └─ 6-stage cascade
    └─ PASS → risk | FAIL_HARD → end_non_retryable
    └─ FAIL_RECOVERABLE (test/smell) + budget → test authoring
    └─ FAIL_RECOVERABLE (code) + budget → build loop
    └─ FAIL_RECOVERABLE + budget exhausted → escalation

18. Risk classifier (n_risk)
    └─ Classify risk
    └─ CLASSIFIED (no HITL) → PR doc | CLASSIFIED (HITL) → HITL PR

19. HITL PR (n_hitl_pr)
    └─ Final approval
    └─ APPROVED → PR doc

20. PR documenter (n_pr_doc) [AGENT]
    └─ PR title + Markdown body
    └─ PR_DOC_READY → audit

21. Audit (n_audit)
    └─ Create audit log + PR
    └─ PR_CREATED → telemetry

22. Telemetry (n_telemetry)
    └─ Collect metrics
    └─ → end_success_with_changes
```

---

### 13. Subworkflows

#### 13.1 `sub_test_authoring` (SPECIFICATION Mode)

```
agent_test_writer → node_patch_applier (guarded) → test smell check
```

- **Test writer:** JUnit 5 + Testcontainers, N+1 guard, Kafka DLQ
- **Patch applier:** path protection (`src/test/**`), check against `src/main/**`
- **Smell check:** empty tests, `@Disabled`, `Thread.sleep`, query count

#### 13.2 `sub_verification_cascade` (6 Stages)

```
Compile & ArchUnit → unit tests → integration/Testcontainers → JaCoCo → static analysis → test integrity
```

Each stage can return `FAIL_RECOVERABLE` or `FAIL_HARD`.
Jump-back targets: domain builder or test writer (depending on the stage).

---

### 14. ContextAssembler & ExecutionPolicy

#### 14.1 ContextAssembler

- **Policy:** `FOCUSED` (relevant data only, no duplication)
- **ContextRefs:** nodes can reference additional data from previous nodes
  (e.g. `n_contracts` needs `n_slicer` + `n_assets` + `n_intake`)
- **Deduplication:** identical data is not injected twice

#### 14.2 ExecutionPolicy

- **max_total_workflow_iterations:** 8
- **max_wall_clock_seconds:** 2400 (40 minutes)
- **max_total_tokens_per_run:** 450,000
- **max_total_cost_usd_per_run:** $15.00
- **max_tool_calls_per_run:** 120
- **Error fingerprint guard:** ≥ 2 identical errors → escalation
- **Ping-pong guard:** alternating errors → escalation

---

### 15. Configuration (qoc-config/)

```
qoc-config/
├── agents/                    # agent definitions (JSON)
│   ├── agent_contract_designer.json
│   ├── agent_domain_builder.json
│   ├── agent_test_writer.json
│   ├── agent_quality_evaluator.json
│   ├── agent_pr_documenter.json
│   ├── agent_gap_fixer.json
│   ├── build.json
│   └── plan.json
├── workflows/                 # workflow definitions (JSON)
│   ├── wf_greenfield_01_14.json  # combined (30 nodes)
│   ├── wf_greenfield.json         # greenfield (older version)
│   ├── wf_greenfield_01_intake.json
│   ├── ... (01-14 individually)
│   ├── sub_test_authoring.json
│   └── sub_verification_cascade.json
├── schemas/                   # JSON schemas
├── templates/                 # scaffold templates
├── permissions/               # permission defaults
├── guardrails/                # guardrail rules
├── registries/                # node/agent/tool registries
├── context/                   # context configuration
├── ops/                       # operations
├── policies/                  # policies
└── README.md
```

---

### 16. Blocker Recovery (Open)

**Problem:** `BLOCKED` → `end_non_retryable` (no recovery)

**Planned:** `agent_blocker_resolver` with blocker classification:
- `SCOPE_TOO_BROAD` → re-scope (pure DOMAIN)
- `MISSING_DEPENDENCY` → HITL
- `UNRECOVERABLE` → stop

**Guardrails:**
- `recovery_count >= 2` → HITL instead of re-scope
- reuse of `n_hitl_escalation`

**Affected files:**
- `qoc-config/agents/agent_blocker_resolver.json` (new)
- `qoc-config/workflows/wf_greenfield_01_14.json` (node + edges)
- `qoc-config/workflows/wf_greenfield_08_domain_build.json` (optional)

---

### 17. Test Infrastructure

| Test | Description | Status |
|---|---|---|
| `ScaffoldEndToEndTest` | scaffold a real Quarkus project (7 tests) | ✅ |
| `DeterministicFactoryNodeDispatcherTest` | factory nodes | ✅ |
| `GateArchitectureAndQualityTest` | architecture quality gates | ✅ |
| `GateCompileAndUnitTest` | compile + unit tests | ✅ |
| `GateContractCompatibilityTest` | contract compatibility | ✅ |
| `GatePersistenceAndIntegrationTest` | persistence + integration | ✅ |
| `GreenfieldWorkflowValidationTest` | workflow validation | planned |
| `GreenfieldIncrementStateTest` | increment state | planned |
| `PatchApplierGuardTest` | patch applier guards | planned |

---

### 18. References

| Document | Content |
|---|---|
| `docs/blocker-analysis.md` | blocker analysis + measures |
| `docs/blocker-recovery.md` | original blocker analysis |
| `docs/archive/temp/todo.md` | TODO list (phases 1-5) |
| `docs/archive/temp/greenfield.md` | greenfield specification (handoffs, prompts) |
| `docs/archive/temp/factory/katalog_der_deterministischen_workflow_nodes_und_funktionen.md` | node catalog |
| `docs/archive/temp/factory/phase_0_konsolidierte_master_spezifikation_offene_punkte_p0_vertr_ge.md` | phase 0 master spec |
| `docs/archive/temp/factory/detaillierte_workflow_definitionen_hauptworkflows_subworkflows_subagents.md` | detailed workflows |
| `docs/archive/temp/factory/json_schemas_f_r_workflow_envelope_und_node_bergabepunkte.md` | JSON schemas |
| `docs/archive/temp/factory/best_practice_regeln_und_quality_gate_konfiguration_java_maven_jpa_kafka_quarkus_spring_boot.md` | best practices |
| `docs/archive/temp/factory/inkrementelle_test_matrix_und_fixture_liste.md` | test matrix |
| `docs/archive/temp/project-log/execution-log.md` | execution log |
| `docs/architecture/Workflow-SDLC.md` | SDLC as a workflow graph |
| `docs/architecture/engineering/storage.md` | storage configuration |
| `docs/architecture/engineering/workflow.md` | workflow engine docs |
| `docs/config/README.md` | example configurations |
