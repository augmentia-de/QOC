# 17 — Test-Infrastruktur: 7 Kern-Tests + 3 geplante

> **Status:** 62 Testklassen / 384 `@Test`-Methoden / 1 IT im `workflow-runner`
> **Quelle der Wahrheit:** [`workflow-runner/src/test/`](../../workflow-runner/src/test/)
> **Lesereihenfolge:** zuletzt
> **Abhängig:** [08](08-deterministic-nodes.md), [10](10-quality-gates.md), [13](13-subworkflows.md), [16](16-blocker-recovery.md)

## 1. Teststrategie

### 1.1 Pyramide

```
        ┌──────────────────────┐
        │ 1 IT (TestRunnerLive)│   echte Engine + Provider (optional)
        ├──────────────────────┤
        │ 61 Unit/Slice-Tests  │   deterministisch, keine LLM-Calls
        └──────────────────────┘
```

### 1.2 Prinzipien

| # | Prinzip |
|---|---|
| 1 | **Determinismus:** Unit-Tests rufen kein echtes LLM. |
| 2 | **Temp-Workspaces:** jeder Datei-Test nutzt `@TempDir`. |
| 3 | **Fake-Executables:** Gates testen `ProcessRunner` mit Skripten, nicht mit Maven. |
| 4 | **Schema-first:** Agent-/Handoff-Tests prüfen `responseSchema`. |
| 5 | **Ein Test = ein Verhalten.** |
| 6 | **Deutsche/englische Namen gemischt** — Methodennamen sind die Doku. |
| 7 | **Keine `@Disabled`** (verboten durch Gate 1, gilt auch hier). |

## 2. Die 7 Kern-Tests (implementiert)

### T1 — `ScaffoldEndToEndTest` (7 Tests)

**Pfad:** `factory/scaffold/ScaffoldEndToEndTest.java`

| Prüft | Warum wichtig |
|---|---|
| Rendert ein echtes Quarkus-Projekt | Template + Variablen |
| `pom.xml` enthält erwartete Dependencies | Buildbarkeit |
| `Application.java`, `HealthController.java` entstehen | Struktur |
| ArchUnit-Test wird erzeugt | Gate 5 vorbereitet |
| Idempotenz: zweiter Lauf ohne Konflikt | [08](08-deterministic-nodes.md) §3.1 |
| Abweichende Datei → `TEMPLATE_CONFLICT` | Schutz vor Overwrite |
| `basePackage`/`basePackagePath` korrekt | Pfad-Rendering |

### T2 — `DeterministicFactoryNodeDispatcherTest` (6 Tests)

**Pfad:** `runner/DeterministicFactoryNodeDispatcherTest.java`

| Prüft |
|---|
| Alle Factory-Node-Typen sind registriert |
| Aliases (`patch_applier` → `node_patch_applier`) funktionieren |
| Unbekannter Typ → `UNKNOWN_NODE_TYPE` |
| Input-Merging (`mcpArgs` überschreibt Input) |
| `GlobalStatus`/`ErrorCode` werden gesetzt |
| Handler-Reihenfolge (Contributor überschreibt nicht Built-ins) |

### T3 — `GateArchitectureAndQualityTest` (3 Tests)

**Pfad:** `factory/gate/GateArchitectureAndQualityTest.java`

| Prüft |
|---|
| ArchUnit-Fehler → `FAIL_ARCHUNIT` + `ERR_ARCHUNIT_VIOLATION` |
| Neue Klone → `FAIL_CLONE_OR_SMELL_REGRESSION` + `ERR_SMELL_OR_CLONE` |
| Schwellenwerte (`max_new_design_smells`, `max_new_implementation_smells`) |

### T4 — `GateCompileAndUnitTest` (4 Tests)

**Pfad:** `factory/gate/GateCompileAndUnitTest.java`

| Prüft |
|---|
| Fehlendes Build-File → `FAIL_COMPILE` |
| Compiler-Fehler → Diagnostics + `ERR_COMPILE_API` |
| Surefire-Report mit Failures → `FAIL_UNIT_TEST` + `ERR_TEST_ASSERTION` |
| Timeout → `TIMEOUT` + `GlobalStatus.TIMEOUT` |

### T5 — `GateContractCompatibilityTest` (3 Tests)

**Pfad:** `factory/gate/GateContractCompatibilityTest.java`

| Prüft |
|---|
| `openapi-diff` Exit ≠ 0 → `FAIL_BREAKING_CONTRACT_CHANGE` + `ERR_CONTRACT_BREAK` |
| `buf` Exit ≠ 0 → Breaking Proto |
| Tool fehlt (Exit 127) → „skipped", kein Fehler |

### T6 — `GatePersistenceAndIntegrationTest` (4 Tests)

**Pfad:** `factory/gate/GatePersistenceAndIntegrationTest.java`

| Prüft |
|---|
| Flyway-Dry-Run fehlgeschlagen → `FAIL_SCHEMA_MIGRATION` + `ERR_SCHEMA_CONFLICT` |
| Integrationstest fehlgeschlagen → `FAIL_INTEGRATION_TEST` |
| Query-Count > Limit → `FAIL_N_PLUS_ONE_THRESHOLD` + `ERR_N_PLUS_ONE_QUERY` |
| Fehlendes Command → skipped |

### T7 — `GateSecuritySupplyChainTest` (4 Tests)

**Pfad:** `factory/gate/GateSecuritySupplyChainTest.java`

| Prüft |
|---|
| Secret gefunden → `FAIL_SECRET_DETECTED` + `ERR_POLICY_VIOLATION` (POLICY_REJECTED) |
| Verbotene Lizenz → `FAIL_LICENSE` |
| Critical CVE → `FAIL_CRITICAL_VULNERABILITY` + `ERR_CVE_CRITICAL` |
| SAST-Finding → `ERR_POLICY_VIOLATION` |

## 3. Die 3 geplanten Tests

### P1 — `GreenfieldWorkflowValidationTest`

**Ziel:** `wf_greenfield_01_14.json` statisch validieren.

| Assertion |
|---|
| 30 Nodes, 51 Edges |
| Jede Node-ID eindeutig |
| Jede Edge referenziert existierende Nodes |
| Jeder `agentRef` existiert in `qoc-config/agents/` |
| Jeder `workflowRef` existiert in `qoc-config/workflows/` |
| Jede `condition` ist syntaktisch gültig (Parser!) |
| Jede Condition nutzt nur gesetzte Felder |
| Kein Zyklus außer den beabsichtigten Loops |
| Alle `contextRefs` existieren |

**Warum:** Hätte die Condition-Defekte aus [16](16-blocker-recovery.md)
früh gefunden.

### P2 — `GreenfieldIncrementStateTest`

**Ziel:** Increment-Lifecycle deterministisch prüfen.

| Assertion |
|---|
| `depends_on` wird respektiert |
| `completed_increments` schreitet fort |
| `ALL_COMPLETED` wird erkannt |
| `retry_count`/`recovery_count` Limits |
| Kein Inkrement wird doppelt dispatcht |

### P3 — `PatchApplierGuardTest`

**Ziel:** Pfad- und Inhalts-Guards.

| Assertion |
|---|
| `..`-Pfade werden abgelehnt (`PATH_POLICY_VIOLATION`) |
| Absolute Pfade außerhalb Workspace abgelehnt |
| `pom.xml` ohne Allowlist abgelehnt |
| Secret im Diff → Reject |
| `git apply --check` Fehler → `PATCH_CONFLICT` |
| Gültiger Diff → `PATCH_APPLIED` + Dateiinhalt |

## 4. Weitere implementierte Tests (Auszug)

### 4.1 Nodes & Handler

| Test | Tests | Prüft |
|---|---|---|
| `PatchApplierTest` | 8 | Pfade, Diff, Konflikt, Secret |
| `TestIntegritySnapshotTest` | 9 | Hashes, `@Disabled`, Excludes, Baseline |
| `PolicyIntakeValidatorTest` | 6 | Pflichtfelder, Risiko, Policy |
| `SpecCompletenessAndSlicerTest` | 5 | Nested Descriptor, Increments |
| `ContractValidatorTest` | 3 | OpenAPI/Avro/SQL |
| `IncrementDispatcherTest` | 4 | `depends_on`, Dispatch |
| `OpenRewriteExecutorTest` | 2 | Recipes, Changed Files |
| `SharedAssetDiscoveryTest` | 3 | BOMs, Reuse |
| `ScaffolderTest` | 4 | Rendering, Konflikt |
| `GovernanceDeliveryTest` | 4 | Risk, Audit, Telemetry |
| `GateTestIntegrityTest` | 3 | Reward Hacking |
| `DeterministicFactoryNodeDispatcherTest` | 6 | Dispatch |

### 4.2 Runner & Modell

| Test | Tests | Prüft |
|---|---|---|
| `ConditionEvaluatorTest` | 12 | **nur** unterstützte Syntax |
| `ContextRefResolverTest` | 11 | Refs, verschachtelte Pfade |
| `ContextAssemblerTest` | 3 | FULL/FOCUSED/ARTIFACTS |
| `WorkflowContextTest` | 4 | State, Outputs, Artefakte |
| `WorkflowPolicyGateTest` | 11 | Budget, Fingerprint |
| `NodeDataContractTest` | 11 | Node-Data-Felder |
| `StrictResolutionNodeSetTest` | 10 | Registry-Validierung |
| `WorkflowEnvelopeValidatorTest` | — | 12 Budget-Felder |
| `NodeRegistryLoaderTest` | — | YAML-Laden |
| `GraphCompilerTest` | — | Graph-Validierung |

### 4.3 Gesamt

| Kennzahl | Wert |
|---|---|
| Testklassen | 62 |
| `@Test`-Methoden | 384 |
| Integrationstests | 1 (`TestRunnerLiveIT`) |
| Fabrik-Testklassen | 17 |

## 5. Test-Kommandos

```bash
cd qoc

# Alle Runner-Tests
mvn -pl workflow-runner test

# Einzelne Klasse
mvn -pl workflow-runner test -Dtest=ScaffoldEndToEndTest

# Muster
mvn -pl workflow-runner test -Dtest='Gate*Test'

# Gesamtrepo (Engine + Quarkus)
mvn test
```

**Hinweis:** Die Quarkus-Suite nutzt Testcontainers und kann > 2 min dauern.
Für schnelle Iteration nur `-pl workflow-runner` ausführen.

### 5.1 Debug

```bash
mvn -pl workflow-runner test -Dtest=GateCompileAndUnitTest -X
```

Surefire-Reports: `workflow-runner/target/surefire-reports/`.

## 6. Testdaten & Fixtures

| Fixture | Verwendung |
|---|---|
| `@TempDir` | alle Datei-Tests |
| Fake-Executables (`#!/bin/sh`, Exit-Code) | Gate-Tests |
| Inline-JSON | Handoff-/Schema-Tests |
| `qoc-config/templates/` | Scaffold-Test |
| `test_integrity_baseline.json` | Gate-1-Test |
| `docs/temp/wf-steps/*.json` | manuelle Lauf-Referenz |

## 7. Best Practices

| # | Praxis |
|---|---|
| 1 | Kein Netzwerk in Unit-Tests |
| 2 | Kein echtes LLM; `scripted`-Provider für Agent-Flows |
| 3 | Fake-Executables statt Maven in Gates |
| 4 | `@TempDir` + relative Pfade |
| 5 | Ein Assertion-Cluster pro Test (max 3–4) |
| 6 | Diagnose-Strings prüfen (`ERR_…`, `FAIL_…`) |
| 7 | Tests als Regressionsschutz für jede Condition-Änderung |
| 8 | Kein `Thread.sleep` (Awaitility oder deterministisch) |
| 9 | Coverage-Ziel ≥ 80 % (JaCoCo, Repo-Gate) |
| 10 | Neue Node-Typen: eigener Test + Registry-Test |

## 8. Bekannte Lücken

| # | Lücke | Risiko | Empfehlung |
|---|---|---|---|
| 1 | Kein Test für `wf_greenfield_01_14` | Condition-Defekte unentdeckt | P1 |
| 2 | Kein Increment-Lifecycle-Test | Endlosschleife | P2 |
| 3 | `PatchApplierTest` deckt Guards teilweise | Pfadverletzung | P3 |
| 4 | Keine Subworkflow-Propagation | `gate_status` verloren | neuer Test |
| 5 | Keine Condition-Validierung beim Load | stille Fallbacks | Parser + Validator |
| 6 | `TestRunnerLiveIT` nicht in CI | Engine-Integration ungetestet | CI-Job mit Provider-Mock |
| 7 | Keine Performance-/Timeout-Tests | Gate-Laufzeiten | eigener Slow-Test-Tag |

## 9. CI-Vorschlag

```yaml
jobs:
  unit:
    steps:
      - run: mvn -pl workflow-runner test
  engine:
    steps:
      - run: mvn -pl engine test
  quarkus:
    services: [postgres]
    steps:
      - run: mvn -pl quarkus test
  quality:
    steps:
      - run: mvn verify   # JaCoCo ≥ 80 %
```

Details zur Quarkus-Testumgebung: [`../engineering/Test.md`](../engineering/Test.md).
