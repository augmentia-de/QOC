# 07 — Handoff-Formate (Envelope, Agent-, Contract-, Gate-Output)

> **Status:** implementiert (Envelope-Validator + Gate-Output) · Teile Spec-only
> **Quelle der Wahrheit:**
> [`qoc-config/schemas/workflow-envelope.schema.json`](../../../qoc-config/schemas/workflow-envelope.schema.json),
> [`qoc-config/schemas/subagent-execution-handoff.llm-subset.json`](../../../qoc-config/schemas/subagent-execution-handoff.llm-subset.json),
> [`workflow-runner/.../validation/WorkflowEnvelopeValidator.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/validation/WorkflowEnvelopeValidator.java),
> [`workflow-runner/.../factory/gate/GateSupport.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateSupport.java)
> **Lesereihenfolge:** nach [06 Agents](06-agent-definitions.md)
> **Abhängig:** [09 Error-Handling](09-error-handling.md) (Status/Fehlercodes)

## 1. Warum Handoffs?

Jeder Node gibt **zwei** Dinge weiter:

1. `NodeResult.text` — kurzer Klartext (Menschen/Logs),
2. `NodeResult.structured` — `Map<String,Object>`, das die nächsten Nodes
   konsumieren (`ctx.setNodeOutput(nodeId, structured)`).

Ein „Handoff" ist ein **vertraglich zugesichertes** `structured`-Objekt. Die
Edges prüfen Felder daraus (z. B. `status == 'VALID'`). Details zur
Condition-Auswertung: [09](09-error-handling.md) §6.

## 2. Basis-Envelope (`workflow-envelope.schema.json`)

### 2.1 Pflichtfelder (Validator, nicht nur Schema)

`WorkflowEnvelopeValidator.validate()` erzwingt:

| Feld | Regel | Quelle |
|---|---|---|
| `schema_version` | String, `^\d+\.\d+\.\d+$` | BaseEnvelope |
| `run_id` | String, min. 8 Zeichen | BaseEnvelope |
| `timestamp_utc` | String (ISO-8601) | BaseEnvelope |
| `producer` | String, min. 2 Zeichen | BaseEnvelope |
| `status` | einer der 11 `GlobalStatus` | BaseEnvelope |
| `workflow_type` | String (Enum im Schema) | WorkflowState |
| `workspace` | Objekt | WorkflowState |
| `artifacts` | Array | WorkflowState |
| `budgets` | Objekt mit **12** Pflichtfeldern | WorkflowState |

### 2.2 Optional

`correlation_id`, `error_code` (Muster `^ERR_[A-Z0-9_]+$`),
`error_fingerprint`, `message`, `active_workflow`.

### 2.3 Budget-Snapshot (12 Pflichtfelder)

```json
{
  "current_workflow_iterations": 4,
  "max_workflow_iterations": 12,
  "tokens_used": 42000,
  "max_tokens": 450000,
  "cost_usd_used": 0.35,
  "max_cost_usd": 15.0,
  "tool_calls_used": 18,
  "max_tool_calls": 120,
  "subagent_invocations_used": 3,
  "max_subagent_invocations": 18,
  "elapsed_seconds": 180.0,
  "max_wall_clock_seconds": 2400
}
```

> **Pitfall:** Fehlt *ein* Budget-Feld, wirft der Validator
> `ContractViolationException` (`$.budgets.<feld>`, `required_missing`).
> Producer müssen den Snapshot vollständig liefern.

### 2.4 `workflow_type`-Enum

`MIGRATION`, `BROWNFIELD_EXTENSION`, `GREENFIELD`, `CVE_REMEDIATION`,
`REFACTORING_HEALTH`, `GOLDEN_PATH_STANDARDIZATION`, `STRANGLER_DECOUPLING`,
`TEST_COVERAGE_BOOST`.

## 3. `SubagentExecutionHandoff`

Es gibt **zwei Ebenen**:

### 3.1 LLM-Subset (das, was der Agent liefert)

Quelle: `subagent-execution-handoff.llm-subset.json`

```jsonc
{
  "outcome": "PATCH_READY",          // agent-spezifisches Enum (Pflicht)
  "rationale": "...",                 // Pflicht
  "risk_tier": "LOW_RISK | MEDIUM_RISK | HIGH_RISK",   // optional
  "contract_artifacts": [             // optional (contract_designer)
    { "kind": "...", "path": "...", "change_type": "...", "breaking_change": false }
  ],
  "transaction_boundary_plan": {      // optional
    "write_operations": [], "read_operations": [],
    "transactional_resources": [], "outbox_pattern": true,
    "idempotency": "..."
  },
  "unified_diff": "--- a/...\n+++ b/...",   // optional/null
  "synthesized_recipe": null,
  "quality_review": null,
  "pr_documentation": null
}
```

`additionalProperties: false` — unbekannte Felder sind ein Schema-Verstoß.

### 3.2 Vollständiger Handoff (deterministisch angereichert)

Der Engine-Teil ergänzt `schema_version`, `run_id`, `timestamp_utc`,
`producer`, `status`, Hashes, Budgets. Diese Felder **darf das LLM nicht
setzen**.

### 3.3 Agent-spezifische Outcomes

| Agent | `outcome`-Werte | Konsumiert von |
|---|---|---|
| `agent_contract_designer` | `CONTRACT_DEFINED`, `HIGH_RISK_CHANGE` | `decision_contract_risk` (e7a/e7b) |
| `agent_domain_builder` | `PATCH_READY`, `BLOCKED` | `n_apply_code` (e9), `end_non_retryable` (e9b) |
| `agent_test_writer` | `TESTS_READY`, `BLOCKED` | `sub_test_authoring`-Interna |
| `agent_quality_evaluator` | `ACCEPTABLE`, `NEEDS_REFACTORING` | `n_fast_probe` (e13), Rework (e12/e12b) |
| `agent_pr_documenter` | `PR_DOC_READY` | `n_audit` (e20) |
| `agent_policy_intake_validator` | `VALID`, `REJECTED_POLICY`, `MISSING_INPUT` | e1/e1b/e1c |
| `agent_spec_slicer` | `SPEC_COMPLETE`, `SPEC_INCOMPLETE` | e2/e2b |

## 4. `ContractDesignBundle` (Node `n_contracts`)

Das ist der **fachlich reichste** Handoff. Er kommt aus
`agent_contract_designer` und geht an `node_patch_applier` (CONTRACT_BUNDLE).

```json
{
  "outcome": "CONTRACT_DEFINED",
  "risk_tier": "MEDIUM_RISK",
  "contract_artifacts": [
    { "kind": "OPENAPI",     "path": "src/main/resources/contracts/openapi/payment-authorization-v1.yaml",
      "change_type": "ADDED", "breaking_change": false },
    { "kind": "AVRO",        "path": "src/main/avro/PaymentAuthorizedEvent.avsc",
      "change_type": "ADDED", "breaking_change": false },
    { "kind": "DB_MIGRATION","path": "src/main/resources/db/migration/V1__create_payment_authorization.sql",
      "change_type": "ADDED", "breaking_change": false }
  ],
  "transaction_boundary_plan": {
    "write_operations": ["PaymentAuthorizationService#authorize"],
    "read_operations": ["PaymentAuthorizationRepository#findById"],
    "transactional_resources": ["PostgreSQL", "Kafka"],
    "outbox_pattern": true,
    "idempotency": "Idempotency-Key header + unique constraint"
  },
  "rationale": "OpenAPI 3.1 with Idempotency-Key, Avro BACKWARD_TRANSITIVE, initial Flyway DDL."
}
```

**Konsum:**
- `decision_contract_risk` liest `n_contracts.output.outcome` und
  `n_contracts.output.risk_tier`.
- `n_apply_contracts` (Patch Applier, `CONTRACT_BUNDLE`) liest
  `contract_artifacts` aus dem Node-Output (Fallback: Input, siehe
  `DefaultNodeDispatcher`).
- `n_increment_dispatcher` und `n_build_loop` lesen `contextRefs` auf
  `n_slicer`, `n_contracts`, `n_assets`.

## 5. `VerificationCascade`-Report (Node `n_verify`)

Der Gate-Output ist **kein** Agenten-Handoff, sondern deterministisch
erzeugt (`GateSupport.structured()`).

```json
{
  "gate": "gate_compile_and_unit",
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "COMPILE | UNIT_TEST | PERSISTENCE | CONTRACT | ARCHITECTURE | SECURITY | TEST_SMELL | COVERAGE",
  "diagnostics": ["build exited with code 1", "..."],
  "exit_code": 0,
  "metrics": { "tests_run": 42, "tests_failed": 0 }
}
```

> **Ist-Zustand:** `GateSupport` legt Metriken **flach** in das Objekt
> (`out.get(key)`), nicht unter `metrics`. Der Schema-Entwurf
> (`verification-gate-report.schema.json`) sieht `metrics` verschachtelt vor —
> siehe „Bekannte Abweichungen".

### 5.1 Felder, die die Edges prüfen

| Feld | Verwendet von |
|---|---|
| `gate_status` | `decision_verification` (e17a/e17b/e18/e18b/e18c) |
| `failed_stage` | e18 vs. e18b |
| `budget_ok` | e18/Escalation |
| `fingerprint_count` | e18/Escalation |
| `ping_pong` | e18/Escalation |

> **Wichtig:** `budget_ok`, `fingerprint_count`, `ping_pong` werden nicht von
> jedem Gate gesetzt. Fehlen sie, werten die Conditions sie als „nicht
> erfüllt" → Route in den Default (`end_non_retryable`). Das ist ein
> **bekanntes Risiko** und gehört zur Blocker-Recovery-Arbeit
> ([16](16-blocker-recovery.md)).

## 6. `WorkflowStateEnvelope` (Laufzeit-Kontext)

Das Gesamt-Objekt, das ein Workflow zwischen Nodes trägt. Im Code ist es
`WorkflowContext` (nicht zu verwechseln mit dem JSON-Schema).

| `WorkflowContext`-Feld | Inhalt | Persistenz |
|---|---|---|
| `initialPrompt` | ursprünglicher Auftrag | Journal |
| `nodeOutputs` | Map Node-ID → `structured`/Text | Journal |
| `workflowState` | Key/Value (z. B. `lastResult`, `lastStatus`) | Journal |
| `artifacts` | `ArtifactRef`-Map | Journal |
| `contextInclude`/`contextExclude` | Fokus-Steuerung | transient |
| `completedNodes` | Liste | Snapshot |

Persistiert über `WorkflowRunJournal` (Event-Sourcing) und
`WorkflowRunSnapshot` (Recovery). Details: [14](14-context-execution-policy.md).

### 6.1 `ArtifactRef`

```json
{
  "artifact_id": "art-openapi-v1",
  "kind": "OPENAPI",
  "uri": "artifact://openapi/payment-authorization-v1",
  "sha256": "…64 hex…",
  "media_type": "application/yaml"
}
```

Artefakte werden über `artifact:<id>` in `contextRefs` referenziert
(siehe `ContextAssembler.appendFocused`).

## 7. Handoff-Matrix (wer liefert was an wen)

| Producer | Consumer | Handoff | Pflichtfelder |
|---|---|---|---|
| `n_intake` | `n_slicer` | Intake-Validation | `outcome`, `validated_job_descriptor` |
| `n_slicer` | `n_assets` | Increment-Plan | `outcome`, `increment_plan[]`, `missing_spec_items[]` |
| `n_assets` | `n_scaffold` | Shared-Assets | `outcome`, `shared_libraries[]`, `bom_versions{}`, `reuse_candidates[]` |
| `n_scaffold` | `n_rewrite` | Scaffolding | `status`, `scaffolded_files[]`, `template_id` |
| `n_rewrite` | `n_snapshot` | OpenRewrite | `status`, `applied_recipes[]`, `modified_files[]` |
| `n_snapshot` | `n_contracts` | Test-Baseline | `status = SNAPSHOT_CREATED`, `baseline` |
| `n_contracts` | Decision/Applier | ContractDesignBundle | siehe §4 |
| `n_apply_contracts` | `n_contract_validate` | Patch-Result | `status`, `applied_files[]` |
| `n_contract_validate` | `n_increment_dispatcher` | Validation | `status = VALID` |
| `n_increment_dispatcher` | `n_build_loop` | Dispatch | `status`, `increment_id` |
| `n_build_loop` | `n_apply_code` | SubagentExecutionHandoff | `outcome`, `unified_diff`, `rationale` |
| `n_apply_code` | `n_tests` | Patch-Result | `status = PATCH_APPLIED` |
| `n_tests` | `n_quality` | Test-Authoring | `status = SUCCESS` |
| `n_quality` | `n_fast_probe` | Review | `outcome`, `findings[]` |
| `n_fast_probe` | `n_verify`/Dispatcher | Compile-Gate | `gate_status`, `status` |
| `n_verify` | `decision_verification` | Gate-Report | `gate_status`, `failed_stage` |
| `n_risk` | `n_pr_doc`/`n_hitl_pr` | Risk-Classification | `status = CLASSIFIED`, `hitl_required` |
| `n_pr_doc` | `n_audit` | PR-Doku | `outcome = PR_DOC_READY`, `pr_documentation` |
| `n_audit` | `n_telemetry` | Audit/PR | `status = PR_CREATED` |

## 8. Validierungsregeln für Producer (Checkliste)

1. **Nie** Envelope-Felder vom LLM erzeugen lassen — nur das LLM-Subset.
2. `additionalProperties: false` im `responseSchema` erzwingen.
3. Enum-Werte exakt aus der Edge-Bedingung übernehmen.
4. `rationale` immer nicht-leer.
5. `unified_diff` git-kompatibel (`--- a/…`, `+++ b/…`), keine Markdown-Fences.
6. Budget-Snapshot vollständig (12 Felder).
7. `error_code` nur aus `ErrorCode` ([09](09-error-handling.md)).
8. Bei `null`-Werten: Feld weglassen oder explizit `null` (Schema erlaubt es).

## 9. Bekannte Abweichungen

| Punkt | Ist | Ziel |
|---|---|---|
| Gate-Metriken | flach im Structured-Output | `metrics`-Objekt gemäß Schema |
| `verification-gate-report.schema.json` | existiert nur als Spec in `docs/factory/json_schemas.md` | als Datei in `qoc-config/schemas/` ablegen |
| Agent-Handoffs | `agent_id` nicht im LLM-Subset | Engine ergänzt; Doku angleichen |
| `artifact_ref` in `contract_artifacts` | optional, meist weggelassen | Pflicht bei großen Artefakten |
| `budget_ok`/`fingerprint_count`/`ping_pong` | nicht von jedem Gate gesetzt | zentral im Runner berechnen |
