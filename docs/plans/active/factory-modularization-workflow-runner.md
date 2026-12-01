# Plan 7 — Workflow-Runner ohne Factory (Modularisierung)

**Ziel:** workflow-runner zu einem reinen Workflow-Engine-Kern machen, der ohne Factory-Module lauffähig ist. Factory wird ein optionales Addon (wie engine-addon-*).

**Bezug:** `docs/factory/factory-modularization.md`, `docs/plans/done/modularization-existing.md`, `docs/temp/addon-architecture-analysis.md`

---

## 1. Ist-Zustand: Was ist "Factory" im workflow-runner?

### Factory-spezifische Packages in workflow-runner

| Package | Inhalt | Heavy Deps? |
|---|---|---|
| `factory/gate/` | 6 Gate-Nodes + CloneDetector, SqlQueryCounter, SurefireReportParser, CompilerLogParser, JacocoCoverage, GateSupport, GateOptions | Testcontainers, externe CLIs |
| `factory/delivery/` | AuditLogger, PrCreator, TelemetryCollector, AuditRecord, AuditLoggerAndPrCreator | GitHub REST API |
| `factory/governance/` | PolicyRiskClassifier, FactoryPolicy, GovernanceDeliveryNodeContributor | keine (reine Logik) |
| `factory/patch/` | PatchApplier | keine (NIO + git CLI) |
| `factory/scaffold/` | Scaffolder | keine (Template-Rendering) |
| `factory/security/` | SecretScanner | keine (Regex + Entropy) |
| `factory/testintegrity/` | TestIntegritySnapshot | keine (Datei-Hashing) |

### Factory-Infrastruktur in workflow-runner (bleibt im Kern)

| Package | Inhalt | Warum im Kern |
|---|---|---|
| `model/` | `GlobalStatus`, `ErrorCode`, `ErrorFingerprint` | Allgemeine Status-/Fehlermodelle |
| `config/` | `FactoryData` | Config-Loader (generisch) |
| `policy/` | `ExecutionPolicy`, `ExecutionPolicyLoader`, `BudgetGuard` | Budget-Management (nicht factory-spezifisch) |
| `registry/` | `NodeRegistry`, `NodeRegistryLoader`, `NodeContributor` | Dispatch-Infrastruktur |
| `validation/` | `WorkflowEnvelopeValidator`, `GraphCompiler` | Validierung |
| `runner/` | `WorkflowPolicyGate`, `DefaultNodeDispatcher`, `BuiltInNodeContributor` | Run-Loop |
| `model/` (Records) | `AuditRecord`, `TelemetryEvent` | Daten-Records |

### Node-Typen in DefaultNodeDispatcher

Built-in (bleiben im Kern): `agent`, `start`, `end`, `decision`, `loop`, `fork`, `join`, `hitl`, `subworkflow`, `mcp_call`, `rest_call`, `context_agent_executor`, `compact`, `guard`, `inject`, `classify`

Factory (müssen extrahiert werden): `node_*`, `gate_*`, `patch_applier`, `deterministic_scaffolder`, `test_integrity_snapshot`, `policy_risk_classifier`, `audit_logger_and_pr_creator`, `telemetry_collector`

---

## 2. Ziel-Architektur: workflow-runner ohne Factory

```
engine (core: Session, ToolRuntime, Ports, Model, Storage)
  │
  ├── workflow-runner (core workflow engine)
  │     ├── model/          GlobalStatus, ErrorCode, ErrorFingerprint
  │     ├── config/         FactoryData (generischer Config-Loader)
  │     ├── policy/         ExecutionPolicy, BudgetGuard, WorkflowPolicyGate
  │     ├── registry/       NodeRegistry, NodeContributor (SPI), NodeHandler
  │     ├── validation/     WorkflowEnvelopeValidator, GraphCompiler
  │     ├── runner/         DefaultNodeDispatcher, WorkflowExecutor, WorkflowStepProviderImpl
  │     ├── runner/         BuiltInNodeContributor (nur Built-in Node-Typen)
  │     └── (keine factory/-Packages mehr!)
  │
  ├── factory (optional addon, depends on workflow-runner)
  │     ├── factory/gate/           6 Gate-Nodes + Helpers
  │     ├── factory/delivery/       AuditLogger, PrCreator, TelemetryCollector
  │     ├── factory/governance/     PolicyRiskClassifier, FactoryPolicy
  │     ├── factory/patch/          PatchApplier
  │     ├── factory/scaffold/       Scaffolder
  │     ├── factory/security/       SecretScanner
  │     ├── factory/testintegrity/  TestIntegritySnapshot
  │     ├── BuiltInNodeContributor  (registriert alle factory Node-Typen)
  │     ├── factory-policy.yaml     (in resources oder qoc-config)
  │     └── error_catalog.yaml     (in resources oder qoc-config)
  │
  └── quarkus (host: CDI, HTTP, UI)
        ├── WorkflowRecovery (installNodeRegistry, importFileWorkflows, importQocAgents)
        └── (factory-Modul optional auf Classpath)
```

### Was sich ändert

| Aspekt | Vorher | Nachher |
|---|---|---|
| workflow-runner enthält | Kern + Factory-Code | Nur Kern |
| Factory-Node-Typen | Hardcoded in DefaultNodeDispatcher | Via NodeContributor-SPI (ServiceLoader) |
| Factory-Policies | In workflow-runner/resources | In factory-Modul/resources |
| Factory-Agents/Workflows | In qoc-config/ | In factory-Modul/resources + qoc-config/ (Override) |
| Native-Build `core` | Enthält Factory-Code | Ohne Factory-Code (kleiner) |
| Native-Build `full` | Enthält alles | Enthält alles |

---

## 3. Was muss aus workflow-runner herausgelöst werden

### 3.1 Code (Move nach factory-Modul)

| Quelle | Ziel | Heavy Deps? |
|---|---|---|
| `factory/gate/` (gesamtes Package) | `factory/factory/gate/` | Testcontainers, externe CLIs |
| `factory/delivery/` (gesamtes Package) | `factory/factory/delivery/` | GitHub REST API |
| `factory/governance/` (gesamtes Package) | `factory/factory/governance/` | keine |
| `factory/patch/` (PatchApplier) | `factory/factory/patch/` | keine |
| `factory/scaffold/` (Scaffolder) | `factory/factory/scaffold/` | keine |
| `factory/security/` (SecretScanner) | `factory/factory/security/` | keine |
| `factory/testintegrity/` (TestIntegritySnapshot) | `factory/factory/testintegrity/` | keine |

### 3.2 Daten (Move nach factory-Modul/resources + qoc-config)

| Daten | Quelle | Ziel |
|---|---|---|
| Factory-Agents (9 Profile) | `qoc-config/agents/agent_*.json` | `factory/src/main/resources/agents/` + Override in qoc-config |
| Factory-Workflows (wf_*, sub_*) | `qoc-config/workflows/` | `factory/src/main/resources/workflows/` + Override |
| factory-policy.yaml | `qoc-config/policies/` | `factory/src/main/resources/policies/` + Override |
| error_catalog.yaml | `qoc-config/policies/` | `factory/src/main/resources/policies/` + Override |
| Handoff-Schemas (14) | Spec (docs/temp/factory/) | `factory/src/main/resources/schemas/` |

### 3.3 Infrastruktur (bleibt in workflow-runner, aber anpassen)

| Datei | Änderung |
|---|---|
| `DefaultNodeDispatcher` | Entferne factory Node-Typen aus switch. Nur Built-in Typen. Factory-Typen via NodeContributor-SPI (ServiceLoader). |
| `BuiltInNodeContributor` | Entferne factory Node-Registrierungen. Nur Built-in Typen. |
| `GraphCompiler` | `BUILT_IN_NODE_TYPES` bleibt (nur Built-ins). Registry-Integration bleibt (additiv). |
| `WorkflowRecovery` | `installNodeRegistry()` bleibt. Factory-Registries werden vom factory-Modul geladen (via ServiceLoader oder Resource-Scan). |

---

## 4. Voraussetzung: NodeContributor-SPI (Prompt 3)

Die NodeContributor-SPI ist die zentrale Voraussetzung. Ohne sie können factory-Node-Typen nicht dynamisch registriert werden.

```
workflow-runner (core)
  └── registry/NodeContributor.java (SPI)
        └── factory (addon) implementiert NodeContributor
              └── ServiceLoader entdeckt factory's Contributor
                    └── DefaultNodeDispatcher registriert factory Node-Typen
```

---

## 5. Was "noch mehr sinnvoll" ist

### 5.1 `workflow-runner` als reines Core-Modul

Nach der Extraktion enthält `workflow-runner` nur:
- DAG-Execution (TopologicalSort, WorkflowExecutor, WorkflowStepProviderImpl)
- Node-Dispatch (DefaultNodeDispatcher, NodeContributor-SPI)
- State-Management (WorkflowContext, WorkflowRunSnapshot, WorkflowRunJournal)
- Context-Assembly (ContextAssembler, ContextBuilder-Integration)
- Policy-Enforcement (WorkflowPolicyGate, BudgetGuard, ExecutionPolicy)
- Store-Interfaces (WorkflowStore, AgentStore, CheckpointStore)
- Validierung (GraphCompiler, WorkflowEnvelopeValidator, NodeContractValidator)

Keine factory-spezifischen Node-Implementierungen, keine factory-Policies, keine factory-Agents.

### 5.2 Factory als optionales Maven-Modul

```
factory/ (neues Modul, depends on workflow-runner)
  ├── factory/gate/          (6 Gates)
  ├── factory/delivery/      (Audit, PR, Telemetry)
  ├── factory/governance/    (Risk-Classifier, FactoryPolicy)
  ├── factory/patch/         (PatchApplier)
  ├── factory/scaffold/      (Scaffolder)
  ├── factory/security/      (SecretScanner)
  ├── factory/testintegrity/ (TestIntegritySnapshot)
  ├── BuiltInNodeContributor (registriert alle factory Node-Typen)
  ├── resources/             (agents, workflows, registries, policies, schemas)
  └── META-INF/services/     (NodeContributor)
```

Ohne `factory` auf dem Classpath: workflow-runner läuft mit Built-in Node-Typen only. Mit `factory`: alle factory Node-Typen verfügbar.

### 5.3 Native-Profile

```
quarkus/pom.xml:
  native-core:     engine + workflow-runner (kein factory, kein web, kein worktree)
  native-standard: engine + workflow-runner + factory + web + worktree + memory
  native-full:     alles
```

### 5.4 Factory-Agents/Workflows als Modul-Resources

Factory-Agents und -Workflows leben als JSON-Dateien in `factory/src/main/resources/`. Sie werden beim Start via ServiceLoader oder Resource-Scan geladen. Override durch externe Dateien in `qoc-config/` (FactoryData-Fallback).

### 5.5 Was NICHT extrahiert werden sollte

| Baustein | Warum hier bleiben |
|---|---|
| `GlobalStatus`, `ErrorCode`, `ErrorFingerprint` | Allgemeine Status-/Fehlermodelle, von factory und core genutzt |
| `ExecutionPolicy`, `BudgetGuard`, `WorkflowPolicyGate` | Budget-Management ist core, nicht factory-spezifisch |
| `NodeRegistry`, `NodeContributor` (SPI) | Dispatch-Infrastruktur |
| `FactoryData` | Generischer Config-Loader |
| `WorkflowEnvelopeValidator` | Envelope-Validierung ist core |
| `GraphCompiler` | Validierung ist core (nutzt Registry additiv) |

---

## 6. Empfohlene Reihenfolge

```
1. NodeContributor-SPI implementieren (Prompt 3) ← Voraussetzung
2. factory-Modul anlegen (Move aller factory/-Packages aus workflow-runner)
3. BuiltInNodeContributor in factory anpassen (nur factory Node-Typen)
4. DefaultNodeDispatcher in workflow-runner anpassen (nur Built-in Typen)
5. Factory-Agents/Workflows als Modul-Resources
6. Native-Profile in quarkus/pom.xml
7. Tests: workflow-runner ohne factory (nur Built-ins)
8. Tests: workflow-runner + factory (alle Node-Typen)
```

**Aufwand:** ~2-3 Wochen.

**Nächster Schritt:** NodeContributor-SPI implementieren (Prompt 3), dann factory-Modul anlegen.
```