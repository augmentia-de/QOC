# 08 — Deterministische Nodes: Katalog, Ein-/Ausgaben, Exit-Codes

> **Status:** implementiert · 15 deterministische Node-Typen (+ 6 Gate-Typen)
> **Quelle der Wahrheit:**
> [`factory/`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/),
> [`DefaultNodeDispatcher`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java),
> [`registries/node_registry.yaml`](../../../qoc-config/registries/node_registry.yaml)
> **Lesereihenfolge:** nach [07 Handoffs](07-handoff-formats.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md), [10 Quality Gates](10-quality-gates.md)

## 1. Mechanik

### 1.1 Handler-Registrierung

Jeder deterministische Node ist ein `NodeHandler`:

```java
NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                  WorkflowContext ctx, String input)
```

Registriert über das **NodeContributor-SPI** (`ServiceLoader`):

| Contributor | Nodes |
|---|---|
| `FactoryIntakeContributor` | `policy_intake_validator`, `spec_completeness_and_slicer`, `shared_asset_discovery` |
| `FactoryScaffoldContributor` | `deterministic_scaffolder`, `openrewrite_executor`, `test_integrity_snapshot`, `contract_validator`, `increment_dispatcher` |
| `FactoryPatchContributor` | `patch_applier` |
| `GateNodeContributor` | 6 Gates |
| `GovernanceDeliveryNodeContributor` | `policy_risk_classifier`, `audit_logger_and_pr_creator`, `telemetry_collector` |

Jede ID existiert **zweimal**: mit `node_`-Präfix (kanonisch) und ohne
(Alias). Beide zeigen auf denselben Handler.

### 1.2 Input-Auflösung

Deterministische Nodes lesen ihre Parameter aus **zwei Quellen**, gemerged
(`GateOptions.from` / `mcpOptions`):

1. JSON-Input des Vorgängers (Runtime-Daten),
2. `node.data.mcpArgs` (statische Konfiguration, überschreibt).

Zusätzlich injiziert der Runner `contextRefs` in den Input
([14](14-context-execution-policy.md)).

### 1.3 Output-Konvention

- `ctx.setNodeOutput(node.id(), structured)` — für Folge-Nodes sichtbar.
- `NodeResult.text` — kurzer Status (z. B. `"PATCH_APPLIED"`).
- `NodeResult.structured` — Map mit `status`/`outcome`/Feldern.
- `NodeResult.globalStatus` — kanonischer `GlobalStatus` ([09](09-error-handling.md)).
- `NodeResult.errorCode`/`errorFingerprint` — für Gates/Retries.

> ⚠️ **Zentrale Falle:** Edge-Conditions der Form `status == 'X'` lesen
> `ctx.lastStatus`, das **nur** aus `structured["status"]` oder aus Text der
> Form `status: X` gesetzt wird. Nodes, die nur `outcome` liefern (Scaffolder,
> PatchApplier, OpenRewrite, IncrementDispatcher, RiskClassifier, Audit), setzen
> `lastStatus` **nicht**. Details + Risiken: §5.4.

## 2. Intake & Analyse

### 2.1 `node_policy_intake_validator`

**Quelle:** `factory/intake/PolicyIntakeValidator.java`

| | |
|---|---|
| Zweck | Job-Descriptor syntaktisch + Policy prüfen, Initial-Risiko |
| Eingaben | `ticket_payload`/Job-JSON; optional `policy_rules` |
| Ausgaben | `outcome`, `initial_risk_tier`, `validated_job_descriptor`, `missing_fields[]`, `policy_violations[]`, `rationale` |
| Exit | `VALID` → SUCCESS; `MISSING_INPUT` → AWAITING_INPUT; `REJECTED_POLICY` → POLICY_REJECTED |
| Edge | e1 / e1c / e1b |

**Risiko-Klassifikation (deterministisch):** `db_engine_profile != NONE` oder
`auth`/`*-db`-Modul → `MEDIUM_RISK`/`HIGH_RISK`; sonst `LOW_RISK`.

> **Debug-Leiche:** `DefaultNodeDispatcher.dispatchPolicyIntakeValidator`
> schreibt `/tmp/intake-debug.txt`. Muss vor Produktion entfernt werden.

### 2.2 `node_spec_completeness_and_slicer`

**Quelle:** `factory/slicer/SpecCompletenessAndSlicer.java`

| | |
|---|---|
| Zweck | Spec-Vollständigkeit prüfen, Increment-Plan erzeugen |
| Eingaben | `service_spec_ref` (top-level oder **nested** in `validated_job_descriptor`), `base_package` |
| Ausgaben | `outcome`, `missing_spec_items[]`, `increment_plan[]`, `rationale` |
| Exit | `SPEC_COMPLETE` → SUCCESS; `SPEC_INCOMPLETE` → AWAITING_INPUT |
| Edge | e2 / e2b |

**`increment_plan[]`-Element:**

```json
{
  "increment_id": "INC-01",
  "sequence": 1,
  "title": "Kern-Aggregat, Repository & Flyway-Schema",
  "layer_focus": ["DOMAIN", "PERSISTENCE"],
  "use_case_ids": ["UC-01"],
  "depends_on": [],
  "target_packages": ["com.enterprise.payments.auth.domain"],
  "increment_status": "PLANNED",
  "retry_count": 0
}
```

### 2.3 `node_shared_asset_discovery`

**Quelle:** `factory/sharedassets/SharedAssetDiscovery.java`

| | |
|---|---|
| Zweck | Wiederverwendbare Libs, BOM-Versionen, Reuse-Kandidaten |
| Eingaben | Workspace/Projektkontext |
| Ausgaben | `outcome`, `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]`, `rationale` |
| Exit | `ANALYZED` → SUCCESS |
| Edge | e5 |

Default-BOMs: `spring-boot: 3.3.5`, `java: 21`, `archunit: 1.3.0`.

## 3. Scaffolding & Transformation

### 3.1 `node_deterministic_scaffolder`

**Quelle:** `factory/scaffold/Scaffolder.java`

| | |
|---|---|
| Zweck | Projektgerüst aus Mustache-Templates rendern |
| Eingaben | `template_id`, `service_name`, `base_package`, `bom_versions{}`, `template_root` (Fallback: `engine.scaffold.templates-dir` → `$ENGINE_FACTORY_DATA_DIR/templates` → `./qoc-config/templates` → `./factory-data/templates`) |
| Ausgaben | `outcome`, `template_id`, `scaffolded_files[]`, `initial_archunit_rules[]`, optional `conflict_details` |
| Exit | `SCAFFOLDED` → SUCCESS_WITH_CHANGES; `TEMPLATE_CONFLICT` → FAILED/RETRYABLE |
| Edge | e3 (`status == 'SCAFFOLDED'`) ⚠️ |

**Idempotenz (implementiert):** Existiert eine Zieldatei mit **identischem**
Inhalt, gilt sie als bereits gescaffoldet (kein Konflikt, kein Overwrite).
Abweichender Inhalt → `TEMPLATE_CONFLICT`. Geschrieben wird nur, wenn die
Datei fehlt.

**Template-Beispiel:** `qoc-config/templates/spring-boot-service/`
(`pom.xml.tmpl`, `Application.java.tmpl`, `HealthController.java.tmpl`,
`ArchitectureTest.java.tmpl`, `README.md.tmpl`).

### 3.2 `node_openrewrite_executor`

**Quelle:** `factory/openrewrite/OpenRewriteExecutor.java`

| | |
|---|---|
| Zweck | Standard-Transformationen (Java 21, Jakarta, JUnit 5) |
| Eingaben | `workspace_path`, `recipe_list[]` |
| Ausgaben | `outcome`, `applied_recipes[]`, `changed_files[]`, `rationale` |
| Exit | `APPLIED_WITH_CHANGES` → SUCCESS_WITH_CHANGES; `NO_CHANGES_NEEDED` → SUCCESS_NO_CHANGES; `RECIPE_EXECUTION_ERROR` → RETRYABLE |
| Edge | e4 (`status == 'APPLIED_WITH_CHANGES' \|\| status == 'NO_CHANGES_NEEDED'`) ⚠️ |

**Ist-Hinweis:** Der Executor ist ein **Stub/Proxy** (kein echter OpenRewrite-
Lauf). Siehe `docs/factory/factory-master-index.md` (Risiko „LST-Genauigkeit").

### 3.3 `node_test_integrity_snapshot`

**Quelle:** `factory/testintegrity/TestIntegritySnapshot.java`

| | |
|---|---|
| Zweck | Manipulationssichere Test-Baseline |
| Eingaben | `workspace_path`, `test_source_sets[]`, `baseline_path` |
| Ausgaben | `outcome` (= `SNAPSHOT_CREATED`), `baseline_id`, `aggregate_test_sha256`, `test_file_hashes[]`, `build_test_excludes[]`, `active_test_count`, `existing_disabled_count` |
| Datei | `<workspace>/test_integrity_baseline.json` |
| Exit | `SNAPSHOT_CREATED` → SUCCESS; `SNAPSHOT_FAILED` → FAILED/RETRYABLE |
| Edge | e5b (`status == 'SNAPSHOT_CREATED'`) ⚠️ |

Basis für Gate 1 ([10](10-quality-gates.md)).

## 4. Contract & Increment

### 4.1 `node_patch_applier`

**Quelle:** `factory/patch/PatchApplier.java` (18 KB, umfangreichster Node)

| | |
|---|---|
| Modi | `UNIFIED_DIFF` (Default), `CONTRACT_BUNDLE` |
| Eingaben | `workspace_path`, `candidate_patch`/`patch`, `path_allowlist[]`, `mode`, `contract_artifacts[]` |
| Ausgaben | `outcome`, `patch_status`, `applied_files[]`, ggf. `violated_paths[]`, `conflict_details` |
| Exit | `PATCH_APPLIED` → SUCCESS_WITH_CHANGES; `PATH_POLICY_VIOLATION` → POLICY_REJECTED + `ERR_POLICY_VIOLATION`; `PATCH_CONFLICT` → RETRYABLE |
| Edge | e8/e8_fail, e10/e10_fail (`status == ...`) ⚠️ |

**Guard-Mechanik:**
1. Pfad-Allowlist (relative Pfade, `..` verboten, Workspace-Root erzwungen).
2. `git apply --check` vor dem Anwenden.
3. Secret-Scan (`SecretScanner`) im Greenfield-Modus.
4. Kein Schreiben außerhalb `workspace_path`.

**CONTRACT_BUNDLE:** liest `contract_artifacts` aus `opts` → Context →
Initial-Input (Fallback-Kette) und legt fehlende Dateien an (Platzhalter).

### 4.2 `node_contract_validator`

**Quelle:** `factory/contractvalidator/ContractValidator.java` + `factory/ContractValidator.java`

| | |
|---|---|
| Zweck | OpenAPI/Avro/SQL-Dry-Run |
| Eingaben | `contract_artifacts[]` (Fallback: `n_contracts`-Output) |
| Ausgaben | `status`, `outcome`, `errors[]`, `rationale` |
| Exit | `VALID` → SUCCESS; `INVALID` → RETRYABLE (bis 2× zurück zu `n_contracts`) |
| Edge | e8b/e8c/e8d |

### 4.3 `node_increment_dispatcher`

**Quelle:** `factory/incrementdispatcher/IncrementDispatcher.java`

| | |
|---|---|
| Zweck | Nächstes `PLANNED`-Inkrement mit erfüllten `depends_on` wählen |
| Eingaben | `increment_plan[]`, `completed_increments[]` |
| Ausgaben | `status`, `active_increment_id`, `outcome`, `rationale` |
| Exit | `DISPATCHED` (auch wenn **keine** ID vergeben wird!) |
| Edge | e8e |

> ⚠️ **Bekanntes Problem:** Sind alle Inkremente erledigt, liefert der Node
> weiterhin `DISPATCHED` mit `active_increment_id=""`. Der Workflow fragt
> `all_increments_completed` in e15/e16 ab, aber dieser Wert wird nicht
> deterministisch gesetzt. Siehe §5.4.

## 5. Gate-Nodes (Übersicht — Details in [10](10-quality-gates.md))

| Node | Stufe | Prüft | `failed_stage` | Fehlercode |
|---|---|---|---|---|
| `gate_test_integrity` | 1 | Baseline-Hashes, `@Disabled`, Excludes | `TEST_INTEGRITY` | `ERR_REWARD_HACKING` |
| `gate_compile_and_unit` | 2 | `mvn compile` + Unit-Tests | `COMPILE`/`UNIT_TEST` | `ERR_COMPILE_API` / `ERR_TEST_ASSERTION` |
| `gate_persistence_and_integration` | 3 | Flyway-Dry-Run + Testcontainers, Query-Count | `PERSISTENCE` | `ERR_SCHEMA_CONFLICT` / `ERR_N_PLUS_ONE_QUERY` |
| `gate_contract_compatibility` | 4 | `openapi-diff`, `buf breaking` | `CONTRACT` | `ERR_CONTRACT_BREAK` |
| `gate_architecture_and_quality` | 5 | ArchUnit, Clone-Detector, Smells | `ARCHITECTURE` | `ERR_ARCHUNIT_VIOLATION` / `ERR_SMELL_OR_CLONE` |
| `gate_security_supply_chain` | 6 | dependency-check, semgrep, Lizenzen | `SECURITY` | `ERR_CVE_CRITICAL` / `ERR_POLICY_VIOLATION` |

Gemeinsamer Output (`GateSupport`):

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "COMPILE",
  "diagnostics": ["..."],
  "<metrik>": "..."
}
```

## 6. Governance & Delivery

### 6.1 `node_policy_risk_classifier`

**Quelle:** `factory/governance/PolicyRiskClassifier.java`

| | |
|---|---|
| Zweck | Risiko + Reviewer-Rollen aus `factory-policy.yaml` |
| Eingaben | `changed_files[]`/Diff, Contract-Events |
| Ausgaben | `final_risk_tier`, `required_approver_roles[]`, `triggered_rules[]`, `diagnostics[]` |
| Exit | `LOW_RISK`/`MEDIUM_RISK` → SUCCESS; `HIGH_RISK` → POLICY_REJECTED |
| Edge | e19a/e19b (`status == 'CLASSIFIED' && !hitl_required`) ⚠️ **nicht gesetzt** |

### 6.2 `node_audit_logger_and_pr_creator`

**Quelle:** `factory/delivery/AuditLoggerAndPrCreator.java`

| | |
|---|---|
| Zweck | Audit-Record + PR (Git/GitHub) |
| Ausgaben | `audit_id`, `run_id`, `workflow_id`, `risk_tier`, `pr_url`, `diagnostics[]` |
| Exit | SUCCESS; Fehler → Diagnostics + RETRYABLE |
| Edge | e21 (`status == 'PR_CREATED'`) ⚠️ **nicht gesetzt** |

### 6.0 `node_recovery_applier`

**Quelle:** `factory/recovery/RecoveryApplier.java`

| | |
|---|---|
| Zweck | Recovery-Plan (agent_blocker_resolver) auf WorkflowState anwenden |
| Eingaben | `recovery_plan`, `recovery_count`, `max_recoveries`, `target_node` |
| Ausgaben | `status`, `outcome` (RESCOPED/NEEDS_HUMAN/UNRECOVERABLE), `recovery_count`, `target_node`, `mutated_increments[]`, `deferred_requirements[]`, `rationale` |
| Hard-Cap | `recovery_count >= max_recoveries` (Default 2) → `NEEDS_HUMAN` |
| Exit | `APPLIED` → SUCCESS_WITH_CHANGES; bei Cap → AWAITING_APPROVAL |

### 6.3 `node_telemetry_collector`

**Quelle:** `factory/delivery/TelemetryCollector.java`

| | |
|---|---|
| Zweck | Laufzeit-, Gate-, Kosten- und Churn-Metriken |
| Ausgaben | `duration_ms`, `gate_error_rate`, `smell_delta`, `churn_vs_copies{churn,copies}`, `costs{token,runner}` |
| Exit | SUCCESS |
| Edge | e22 (bedingungslos) |

## 7. Status-/Feld-Matrix (Ist vs. Edge-Erwartung)

Diese Tabelle ist die wichtigste Prüfliste für Workflow-Änderungen:

| Node | gesetztes `structured`-Feld | Edge erwartet | Match? |
|---|---|---|---|
| `n_intake` | `outcome` | `status` | ❌ (Fallback greift) |
| `n_slicer` | `outcome` | `outcome` | ⚠️ `outcome ==` ist **keine** gültige Condition-Syntax |
| `n_assets` | `outcome` | `outcome` | ⚠️ dito |
| `n_scaffold` | `outcome` | `status` | ❌ |
| `n_rewrite` | `outcome` | `status` | ❌ |
| `n_snapshot` | `outcome` | `status` | ❌ |
| `n_contracts` (agent) | `outcome` | `n_contracts.output.outcome` | ✅ (Decision nutzt erkannte Syntax) |
| `n_apply_contracts` | `outcome`, `patch_status` | `status` | ❌ |
| `n_contract_validate` | `status` | `status` | ✅ |
| `n_increment_dispatcher` | `status` | `status` | ✅ |
| `n_build_loop` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_apply_code` | `outcome`, `patch_status` | `status` | ❌ |
| `n_tests` | `status` (Subworkflow) | `status` | ⚠️ (Subworkflow-Ergebnis) |
| `n_quality` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_fast_probe` | `gate_status` | `status` | ❌ |
| `n_verify` | `gate_status` | `n_verify.output.gate_status` | ✅ |
| `n_risk` | `final_risk_tier` | `status`/`hitl_required` | ❌ |
| `n_pr_doc` (agent) | `outcome` | `outcome` | ⚠️ |
| `n_audit` | `audit_id`, `pr_url` | `status` | ❌ |

**Konsequenz:** Der Graph funktioniert derzeit primär über die
**Fallback-Regel** „erste ausgehende Edge", nicht über die Bedingungen. Das
ist ein Risiko für jede Umsortierung der Edges. Empfehlung: Conditions auf die
tatsächlich gesetzten Felder umstellen (`<node>.output.outcome == '...'`) oder
die Nodes auf `status` vereinheitlichen.

### 7.1 Condition-Syntax (Ist)

`ConditionEvaluator` unterstützt:

| Form | Beispiel |
|---|---|
| `state.<key> == 'x'` | `state.contract_impact == 'external'` |
| `status == 'x'` | Alias auf `lastStatus` |
| `<node>.output == 'x'` | `n_verify.output == 'PASS'` |
| `<node>.output.<field> == 'x'` | `n_verify.output.gate_status == 'PASS'` |
| Legacy-String-Ops | `contains:foo`, `notcontains:`, `starts:`, `equals:`, `truthy:`, `falsy:` |

**Nicht** unterstützt: `outcome == 'x'`, `&&`/`||`-Kombinationen,
Klammern, `!`-Negation. Die kombinierten Conditions in e18/e18b/e18c
(mit `&&`, `||`, `!`) werden vom Evaluator **nicht** als boolescher Ausdruck
geparst — sie fallen in den String-Fallback und liefern `false`.

## 8. Bekannte Abweichungen (priorisiert)

| # | Problem | Wirkung | Empfehlung |
|---|---|---|---|
| 1 | `/tmp/intake-debug.txt` | Debug-Artefakt pro Lauf | entfernen |
| 2 | `outcome ==`-Conditions | werden nie ausgewertet | auf `node_x.output.outcome` umstellen |
| 3 | `status ==`-Conditions ohne `status`-Feld | Fallback auf erste Edge | Nodes vereinheitlichen oder Conditions anpassen |
| 4 | `&&`/`\|\|`/`!` in Conditions | immer `false` | Mini-Parser oder separate Decision-Nodes |
| 5 | `hitl_required` fehlt im Risk-Output | HITL-PR nie erreicht | Feld setzen |
| 6 | `all_increments_completed` nicht gesetzt | Loop-Ende unklar | aus `increment_plan`+`completed_increments` berechnen |
| 7 | OpenRewrite-Stub | keine echten Transformationen | echtes OpenRewrite anbinden |
| 8 | Gate-Metriken flach | Schema-Abweichung | `metrics`-Objekt |

Die Punkte 2–6 sind **funktional kritisch** für den Combined-Workflow und
gehören zur Blocker-Recovery-Arbeit ([16](16-blocker-recovery.md)).
