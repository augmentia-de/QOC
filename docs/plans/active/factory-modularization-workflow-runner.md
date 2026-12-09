# Plan 7 — Workflow Runner Without Factory (Modularization)

**Goal:** Make workflow-runner a pure workflow engine core that can run without factory modules. Factory becomes an optional addon (like engine-addon-*).

**Reference:** `docs/reference/factory/factory-modularization.md`, `docs/plans/done/modularization-existing.md`, `docs/archive/temp/addon-architecture-analysis.md`

---

## 1. Current State: What Is "Factory" in workflow-runner?

### Factory-Specific Packages in workflow-runner

| Package | Content | Heavy Deps? |
|---|---|---|
| `factory/gate/` | 6 gate nodes + CloneDetector, SqlQueryCounter, SurefireReportParser, CompilerLogParser, JacocoCoverage, GateSupport, GateOptions | Testcontainers, external CLIs |
| `factory/delivery/` | AuditLogger, PrCreator, TelemetryCollector, AuditRecord, AuditLoggerAndPrCreator | GitHub REST API |
| `factory/governance/` | PolicyRiskClassifier, FactoryPolicy, GovernanceDeliveryNodeContributor | none (pure logic) |
| `factory/patch/` | PatchApplier | none (NIO + git CLI) |
| `factory/scaffold/` | Scaffolder | none (template rendering) |
| `factory/security/` | SecretScanner | none (regex + entropy) |
| `factory/testintegrity/` | TestIntegritySnapshot | none (file hashing) |

### Factory Infrastructure in workflow-runner (Stays in the Core)

| Package | Content | Why It Stays in the Core |
|---|---|---|
| `model/` | `GlobalStatus`, `ErrorCode`, `ErrorFingerprint` | General status/error models |
| `config/` | `FactoryData` | Config loader (generic) |
| `policy/` | `ExecutionPolicy`, `ExecutionPolicyLoader`, `BudgetGuard` | Budget management (not factory-specific) |
| `registry/` | `NodeRegistry`, `NodeRegistryLoader`, `NodeContributor` | Dispatch infrastructure |
| `validation/` | `WorkflowEnvelopeValidator`, `GraphCompiler` | Validation |
| `runner/` | `WorkflowPolicyGate`, `DefaultNodeDispatcher`, `BuiltInNodeContributor` | Run loop |
| `model/` (records) | `AuditRecord`, `TelemetryEvent` | Data records |

### Node Types in DefaultNodeDispatcher

Built-in (stay in the core): `agent`, `start`, `end`, `decision`, `loop`, `fork`, `join`, `hitl`, `subworkflow`, `mcp_call`, `rest_call`, `context_agent_executor`, `compact`, `guard`, `inject`, `classify`

Factory (must be extracted): `node_*`, `gate_*`, `patch_applier`, `deterministic_scaffolder`, `test_integrity_snapshot`, `policy_risk_classifier`, `audit_logger_and_pr_creator`, `telemetry_collector`

---

## 2. Target Architecture: workflow-runner Without Factory

```
engine (core: session, tool runtime, ports, model, storage)
  │
  ├── workflow-runner (core workflow engine)
  │     ├── model/          GlobalStatus, ErrorCode, ErrorFingerprint
  │     ├── config/         FactoryData (generic config loader)
  │     ├── policy/         ExecutionPolicy, BudgetGuard, WorkflowPolicyGate
  │     ├── registry/       NodeRegistry, NodeContributor (SPI), NodeHandler
  │     ├── validation/     WorkflowEnvelopeValidator, GraphCompiler
  │     ├── runner/         DefaultNodeDispatcher, WorkflowExecutor, WorkflowStepProviderImpl
  │     ├── runner/         BuiltInNodeContributor (built-in node types only)
  │     └── (no factory/ packages anymore!)
  │
  ├── factory (optional addon, depends on workflow-runner)
  │     ├── factory/gate/           6 gate nodes + helpers
  │     ├── factory/delivery/       AuditLogger, PrCreator, TelemetryCollector
  │     ├── factory/governance/     PolicyRiskClassifier, FactoryPolicy
  │     ├── factory/patch/          PatchApplier
  │     ├── factory/scaffold/       Scaffolder
  │     ├── factory/security/       SecretScanner
  │     ├── factory/testintegrity/  TestIntegritySnapshot
  │     ├── BuiltInNodeContributor  (registers all factory node types)
  │     ├── factory-policy.yaml     (in resources or qoc-config)
  │     └── error_catalog.yaml     (in resources or qoc-config)
  │
  └── quarkus (host: CDI, HTTP, UI)
        ├── WorkflowRecovery (installNodeRegistry, importFileWorkflows, importQocAgents)
        └── (factory module optional on the classpath)
```

### What Changes

| Aspect | Before | After |
|---|---|---|
| workflow-runner contains | Core + factory code | Core only |
| Factory node types | Hardcoded in DefaultNodeDispatcher | Via NodeContributor SPI (ServiceLoader) |
| Factory policies | In workflow-runner/resources | In factory module resources |
| Factory agents/workflows | In qoc-config/ | In factory module resources + qoc-config/ (override) |
| Native build `core` | Contains factory code | Without factory code (smaller) |
| Native build `full` | Contains everything | Contains everything |

---

## 3. What Must Be Extracted from workflow-runner

### 3.1 Code (Move to factory Module)

| Source | Target | Heavy Deps? |
|---|---|---|
| `factory/gate/` (entire package) | `factory/factory/gate/` | Testcontainers, external CLIs |
| `factory/delivery/` (entire package) | `factory/factory/delivery/` | GitHub REST API |
| `factory/governance/` (entire package) | `factory/factory/governance/` | none |
| `factory/patch/` (PatchApplier) | `factory/factory/patch/` | none |
| `factory/scaffold/` (Scaffolder) | `factory/factory/scaffold/` | none |
| `factory/security/` (SecretScanner) | `factory/factory/security/` | none |
| `factory/testintegrity/` (TestIntegritySnapshot) | `factory/factory/testintegrity/` | none |

### 3.2 Data (Move to factory Module resources + qoc-config)

| Data | Source | Target |
|---|---|---|
| Factory agents (9 profiles) | `qoc-config/agents/agent_*.json` | `factory/src/main/resources/agents/` + override in qoc-config |
| Factory workflows (wf_*, sub_*) | `qoc-config/workflows/` | `factory/src/main/resources/workflows/` + override |
| factory-policy.yaml | `qoc-config/policies/` | `factory/src/main/resources/policies/` + override |
| error_catalog.yaml | `qoc-config/policies/` | `factory/src/main/resources/policies/` + override |
| Handoff schemas (14) | Spec (docs/archive/temp/factory/) | `factory/src/main/resources/schemas/` |

### 3.3 Infrastructure (Stays in workflow-runner, but Adjust)

| File | Change |
|---|---|
| `DefaultNodeDispatcher` | Remove factory node types from the switch. Built-in types only. Factory types via NodeContributor SPI (ServiceLoader). |
| `BuiltInNodeContributor` | Remove factory node registrations. Built-in types only. |
| `GraphCompiler` | `BUILT_IN_NODE_TYPES` remains (built-ins only). Registry integration remains (additive). |
| `WorkflowRecovery` | `installNodeRegistry()` remains. Factory registries are loaded by the factory module (via ServiceLoader or resource scan). |

---

## 4. Prerequisite: NodeContributor SPI (Prompt 3)

The NodeContributor SPI is the central prerequisite. Without it, factory node types cannot be registered dynamically.

```
workflow-runner (core)
  └── registry/NodeContributor.java (SPI)
        └── factory (addon) implements NodeContributor
              └── ServiceLoader discovers factory's contributor
                    └── DefaultNodeDispatcher registers factory node types
```

---

## 5. What Else Makes Sense

### 5.1 `workflow-runner` as a Pure Core Module

After extraction, `workflow-runner` contains only:
- DAG execution (TopologicalSort, WorkflowExecutor, WorkflowStepProviderImpl)
- Node dispatch (DefaultNodeDispatcher, NodeContributor SPI)
- State management (WorkflowContext, WorkflowRunSnapshot, WorkflowRunJournal)
- Context assembly (ContextAssembler, ContextBuilder integration)
- Policy enforcement (WorkflowPolicyGate, BudgetGuard, ExecutionPolicy)
- Store interfaces (WorkflowStore, AgentStore, CheckpointStore)
- Validation (GraphCompiler, WorkflowEnvelopeValidator, NodeContractValidator)

No factory-specific node implementations, no factory policies, no factory agents.

### 5.2 Factory as an Optional Maven Module

```
factory/ (new module, depends on workflow-runner)
  ├── factory/gate/          (6 gates)
  ├── factory/delivery/      (audit, PR, telemetry)
  ├── factory/governance/    (risk classifier, FactoryPolicy)
  ├── factory/patch/         (PatchApplier)
  ├── factory/scaffold/      (Scaffolder)
  ├── factory/security/      (SecretScanner)
  ├── factory/testintegrity/ (TestIntegritySnapshot)
  ├── BuiltInNodeContributor (registers all factory node types)
  ├── resources/             (agents, workflows, registries, policies, schemas)
  └── META-INF/services/     (NodeContributor)
```

Without `factory` on the classpath: workflow-runner runs with built-in node types only. With `factory`: all factory node types are available.

### 5.3 Native Profiles

```
quarkus/pom.xml:
  native-core:     engine + workflow-runner (no factory, no web, no worktree)
  native-standard: engine + workflow-runner + factory + web + worktree + memory
  native-full:     everything
```

### 5.4 Factory Agents/Workflows as Module Resources

Factory agents and workflows live as JSON files in `factory/src/main/resources/`. They are loaded at startup via ServiceLoader or resource scan. Override via external files in `qoc-config/` (FactoryData fallback).

### 5.5 What Should NOT Be Extracted

| Component | Why It Stays Here |
|---|---|
| `GlobalStatus`, `ErrorCode`, `ErrorFingerprint` | General status/error models, used by factory and core |
| `ExecutionPolicy`, `BudgetGuard`, `WorkflowPolicyGate` | Budget management is core, not factory-specific |
| `NodeRegistry`, `NodeContributor` (SPI) | Dispatch infrastructure |
| `FactoryData` | Generic config loader |
| `WorkflowEnvelopeValidator` | Envelope validation is core |
| `GraphCompiler` | Validation is core (uses registry additively) |

---

## 6. Recommended Order

```
1. Implement NodeContributor SPI (Prompt 3) ← prerequisite
2. Create factory module (move all factory/ packages out of workflow-runner)
3. Adjust BuiltInNodeContributor in factory (factory node types only)
4. Adjust DefaultNodeDispatcher in workflow-runner (built-in types only)
5. Factory agents/workflows as module resources
6. Native profiles in quarkus/pom.xml
7. Tests: workflow-runner without factory (built-ins only)
8. Tests: workflow-runner + factory (all node types)
```

**Effort:** ~2-3 weeks.

**Next step:** Implement the NodeContributor SPI (Prompt 3), then create the factory module.
