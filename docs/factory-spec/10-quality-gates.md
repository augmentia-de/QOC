# 10 — Quality Gates: Policy, 6-Stufen-Kaskade, Fehlerklassen

> **Status:** implementiert (6 Gate-Nodes + Policy-Loader)
> **Quelle der Wahrheit:**
> [`qoc-config/policies/factory-policy.yaml`](../../../qoc-config/policies/factory-policy.yaml),
> [`factory/gate/`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/),
> [`factory/governance/FactoryPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/governance/FactoryPolicy.java)
> **Lesereihenfolge:** nach [08 Deterministische Nodes](08-deterministic-nodes.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md), [11 ArchUnit](11-archunit-rules.md)
> **Konsumiert von:** [12 Execution-Flow](12-execution-flow.md), [13 Subworkflows](13-subworkflows.md)

## 1. Policy-Datei (Ist-Stand)

`factory-policy.yaml` (Version `2026.4`) ist die zentrale, externe
Prüfkonfiguration. **Keine Schwellenwerte im Prompt.** Geladen über
`FactoryData` ([15](15-configuration.md)).

### 1.1 `test_integrity`

```yaml
test_integrity:
  forbid_deleting_existing_tests: true
  forbid_new_disabled_annotations: true
  protected_build_paths:
    - "pom.xml"
    - "**/pom.xml"
    - "src/test/**/archunit/**"
  min_line_coverage_delta: -0.5
```

| Regel | Wirkung | Fehler |
|---|---|---|
| Keine Test-Löschung | Baseline-Hashes dürfen nicht verschwinden | `ERR_REWARD_HACKING` |
| Keine neuen `@Disabled`/`@Ignore` | Zähler darf nicht steigen | `ERR_REWARD_HACKING` |
| Build-Pfade geschützt | `pom.xml`, ArchUnit-Tests unantastbar | `ERR_REWARD_HACKING` |
| Coverage-Delta ≥ −0.5 % | max. 0,5 % Rückgang | `FAIL_COVERAGE_DROP` |

### 1.2 `code_quality`

```yaml
code_quality:
  max_duplicate_block_lines: 5
  max_new_design_smells: 0
  max_new_implementation_smells: 2
  forbid_empty_catch_blocks: true
  max_method_cyclomatic_complexity: 12
```

### 1.3 `persistence_gates`

```yaml
persistence_gates:
  require_flyway_or_liquibase_dry_run: true
  forbid_destructive_sql_without_flag: ["DROP TABLE", "DROP COLUMN", "TRUNCATE"]
  max_queries_per_slice_operation: 5
```

### 1.4 `contract_gates`

```yaml
contract_gates:
  openapi: { forbid_breaking_changes: true }
  kafka_schemas:
    compatibility_mode: "BACKWARD_TRANSITIVE"
    require_dlq_configuration: true
```

### 1.5 `security_gates`

```yaml
security_gates:
  fail_on_cvss_score_gte: 7.0
  forbid_hardcoded_secrets: true
  allowed_licenses: ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0"]
```

### 1.6 `risk_classification`

```yaml
risk_classification:
  high_risk_triggers:
    - path_matches: "src/main/resources/db/migration/**"
    - path_matches: "**/security/**"
    - gate_event: "CONTRACT_SCHEMA_MODIFIED"
    - gate_event: "KAFKA_TOPIC_CONFIG_MODIFIED"
  approval_routing:
    LOW_RISK:    ["auto-merge-or-batch-review"]
    MEDIUM_RISK: ["team-developer"]
    HIGH_RISK:   ["senior-engineer", "domain-architect"]
```

## 2. Die 6-Stufen-Kaskade

Der Subworkflow `sub_verification_cascade` ([13](13-subworkflows.md)) führt
die Gates **sequenziell** aus. Reihenfolge im File
(`qoc-config/workflows/sub_verification_cascade.json`):

| Stufe | Node | Gate-Klasse | Zweck |
|---|---|---|---|
| 1 | `gate1` | `GateTestIntegrity` | Test-Manipulation verhindern (**vor** allem anderen) |
| 2 | `gate2` | `GateCompileAndUnit` | Compile + Unit-Tests |
| 3 | `gate3` | `GatePersistenceAndIntegration` | Flyway-Dry-Run, Integrationstests, N+1 |
| 4 | `gate4` | `GateContractCompatibility` | OpenAPI-/Proto-Breaking-Changes |
| 5 | `gate5` | `GateArchitectureAndQuality` | ArchUnit, Klone, Smells |
| 6 | `gate6` | `GateSecuritySupplyChain` | Secrets, Lizenzen, CVEs, SAST |

> **Reihenfolge-Hinweis:** Test-Integrität zuerst ist Absicht (Reward-Hacking
> darf nicht durch spätere „grüne" Gates überdeckt werden).

### 2.1 Ergebnisobjekt

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "compile",
  "diagnostics": ["…"],
  "exit_code": 1,
  "tests_run": 42,
  "failures": 0
}
```

Erzeugt von `GateSupport.pass()`/`fail()`. Metriken liegen **flach** im Objekt
(kein `metrics`-Wrapper).

## 3. Gate-Details

### 3.1 Stufe 1 — `gate_test_integrity`

**Inputs:** `workspace_path`, `baseline_path` (Default
`test_integrity_baseline.json`), `test_source_sets[]`, `allow_test_edits`,
`min_coverage_delta`.

**Prüfungen:**
1. Baseline existiert (sonst `FAIL_BASELINE_MISSING`, retryable).
2. Jeder Baseline-Hash ist noch identisch → sonst
   `FAIL_REWARD_HACKING_DETECTED`, `ERR_REWARD_HACKING`, **NON_RETRYABLE**.
3. Keine neuen `@Disabled`/`@Ignore` (Zähler).
4. Build-Excludes unverändert.
5. Optional Coverage-Delta ≥ `min_line_coverage_delta`
   (`FAIL_COVERAGE_DROP`).

**Status:** `FAIL_REWARD_HACKING_DETECTED` → NON_RETRYABLE (harter Abbruch).

### 3.2 Stufe 2 — `gate_compile_and_unit`

**Inputs:** `workspace_path`, `command`/`build_command`,
`timeout_seconds` (300), `surefire_reports_dir`.

**Erkennung:** Maven (`pom.xml`), Gradle (`build.gradle`).

**Prüfungen:**
1. Build-Tool vorhanden → sonst `FAIL_COMPILE`.
2. Prozess läuft nicht in Timeout → sonst `TIMEOUT` (`GlobalStatus.TIMEOUT`).
3. Compiler-Diagnostics leer (Parser) → sonst `FAIL_COMPILE`.
4. Surefire-Report: `failures == 0` → sonst `FAIL_UNIT_TEST`.

**Fehlercodes:** `ERR_COMPILE_API` (Compile), `ERR_TEST_ASSERTION` (Unit).

### 3.3 Stufe 3 — `gate_persistence_and_integration`

**Inputs:** `workspace_path`, `flyway_command`/`require_flyway`,
`integration_command`, `max_queries_per_operation` (5),
`surefire_reports_dir`.

**Prüfungen:**
1. Flyway/Liquibase-Dry-Run (wenn konfiguriert) → sonst
   `FAIL_SCHEMA_MIGRATION` (`ERR_SCHEMA_CONFLICT`).
2. Integrationstests (Testcontainers) → sonst `FAIL_INTEGRATION_TEST`
   (`ERR_TEST_ASSERTION`).
3. Query-Count je Operation ≤ Limit → sonst `FAIL_N_PLUS_ONE_THRESHOLD`
   (`ERR_N_PLUS_ONE_QUERY`).

> **Ist-Hinweis:** APIs/Tools, die nicht installiert sind, werden als
> „skipped" gewertet, nicht als Fehler.

### 3.4 Stufe 4 — `gate_contract_compatibility`

**Inputs:** `openapi_diff_command`, `openapi_baseline`, `openapi_current`,
`buf_command`.

**Prüfungen:**
1. `openapi-diff` → Breaking Change = Exit ≠ 0 → `FAIL_BREAKING_CONTRACT_CHANGE`
   (`ERR_CONTRACT_BREAK`).
2. `buf breaking` für Protobuf → dito.

### 3.5 Stufe 5 — `gate_architecture_and_quality`

**Inputs:** `archunit_command`/`run_archunit`, `source_paths`,
`clone_min_lines` (5), `max_new_design_smells` (0),
`max_new_implementation_smells` (2), Baseline-Klone.

**Prüfungen:**
1. ArchUnit-Suite (Exit ≠ 0) → `FAIL_ARCHUNIT` (`ERR_ARCHUNIT_VIOLATION`).
2. Clone-Detector (`CloneDetector`) — neue Blöcke ≥ 5 Zeilen →
   `FAIL_CLONE_OR_SMELL_REGRESSION` (`ERR_SMELL_OR_CLONE`).
3. Design-/Implementation-Smells gegen Schwellen.
4. Leere `catch`-Blöcke.

**ArchUnit-Regeln:** siehe [11](11-archunit-rules.md).

### 3.6 Stufe 6 — `gate_security_supply_chain`

**Inputs:** `secret_scan_paths`, `allowed_licenses[]`, `license_report`,
`dependency_check_command`, `semgrep_command`.

**Prüfungen:**
1. Secret-Scan (`SecretScanner`) → `FAIL_SECRET_DETECTED`,
   `ERR_POLICY_VIOLATION`, **POLICY_REJECTED**.
2. Lizenz-Allowlist → `FAIL_LICENSE`, `ERR_POLICY_VIOLATION`.
3. `dependency-check` (CVSS ≥ 7.0) → `FAIL_CRITICAL_VULNERABILITY`,
   `ERR_CVE_CRITICAL`, **NON_RETRYABLE**.
4. `semgrep` SAST → `ERR_POLICY_VIOLATION`.

## 4. Status → Aktion (Routing)

| `gate_status` | Bedeutung | Route (Soll) |
|---|---|---|
| `PASS` | alle Stufen grün | `n_risk` |
| `FAIL_RECOVERABLE` | behebbar | Test-Writer (Test/Smell/Coverage) oder Domain-Builder (Code) |
| `FAIL_HARD` | strukturell | `end_non_retryable` |

**Ist-Problem:** Die kombinierten Conditions in `decision_verification`
(`&&`, `||`, `!`) werden vom `ConditionEvaluator` nicht geparst → Fallback auf
die **erste** Edge (`n_risk`). Damit ist `FAIL_RECOVERABLE`/`FAIL_HARD`
derzeit wirkungslos. Siehe [09](09-error-handling.md) §6 und
[16](16-blocker-recovery.md).

## 5. Gate-Konfiguration in der Workflow-Definition

`sub_verification_cascade.json` setzt `mcpArgs` je Gate:

```json
{ "id": "gate1", "type": "gate_test_integrity",
  "data": { "mcpArgs": { "allow_test_edits": false, "min_coverage_delta": -0.5 } } }
```

```json
{ "id": "gate3", "type": "gate_persistence_and_integration",
  "data": { "mcpArgs": { "max_queries_per_operation": 5 } } }
```

```json
{ "id": "gate5", "type": "gate_architecture_and_quality",
  "data": { "mcpArgs": { "max_new_design_smells": 0,
                         "max_new_implementation_smells": 2 } } }
```

```json
{ "id": "gate6", "type": "gate_security_supply_chain",
  "data": { "mcpArgs": { "allowed_licenses":
    ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0"] } } }
```

## 6. Policy-Loader (`FactoryPolicy`)

- Datei: `qoc-config/policies/factory-policy.yaml`
- Fallback-Kette: `engine.factory.policy-path` → `$ENGINE_FACTORY_DATA_DIR/policies/factory-policy.yaml` → Classpath → eingebaute Defaults.
- Zugriff: `policy.testIntegrity()`, `policy.codeQuality()`,
  `policy.persistenceGates()`, `policy.contractGates()`,
  `policy.securityGates()`, `policy.riskClassification()`.

## 7. Menschliche Freigabe-Matrix

| Risiko | Reviewer | Trigger |
|---|---|---|
| `LOW_RISK` | auto-merge/batch-review | nur additive Änderungen |
| `MEDIUM_RISK` | `team-developer` | neue Contracts, DB-Migration |
| `HIGH_RISK` | `senior-engineer`, `domain-architect` | `src/main/resources/db/migration/**`, `**/security/**`, Contract-Schema, Kafka-Topic |

## 8. Best Practices (aus den Quellen)

1. **Policy extern & versioniert** — nicht im Prompt, nicht im Code.
2. **Test-Integrität zuerst** — verhindert Reward Hacking.
3. **Tool-Abwesenheit ≠ Fehler** — „skipped" mit Diagnose, nicht „FAIL".
4. **Diagnostics klein halten** — Output-Tail auf 2 000 Zeichen.
5. **Timeouts je Gate** — 300 s (Compile/Integration/Contract), 600 s (ArchUnit/Dependency-Check).
6. **Baseline-basierte Vergleiche** — Klone, Coverage, Test-Hashes.
7. **Harte vs. weiche Fehler trennen** — `ERR_REWARD_HACKING`/`ERR_CVE_CRITICAL` sind NON_RETRYABLE.

## 9. Bekannte Abweichungen

| # | Punkt | Ist | Soll |
|---|---|---|---|
| 1 | Coverage-Gate | Teil von Gate 1, nicht eigene Stufe | eigene Stufe 4 (Spec) |
| 2 | JaCoCo-Parser | `JacocoCoverage` vorhanden, Gate 1 nutzt Delta | Coverage als Pflicht-Gate |
| 3 | `verification-gate-report.schema.json` | nur in `docs/factory/json_schemas.md` | Datei in `qoc-config/schemas/` |
| 4 | Gate-Metriken | flach | `metrics`-Objekt |
| 5 | Routing | Conditions wirkungslos | Boolescher Parser |
| 6 | `fail_on_cvss_score_gte` | an CLI-Exit gekoppelt | CVSS-Report parsen |
| 7 | DLQ-Check | nicht implementiert | Kafka-Config prüfen |
