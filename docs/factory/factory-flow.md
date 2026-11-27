# Factory Flow: `wf_greenfield_01_14`

**Workflow:** `wf_greenfield_01_14` (31 Nodes, 54 Edges, v0.1.0)
**Spec:** `docs/specs/payment-authorization-service.md` (Payment Authorization Service)
**Workspace:** `docs/temp/project-workspace/`

---

## 1. Alle 31 Nodes

### Phase 0: Intake

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 1 | `n_intake` | `node_policy_intake_validator` | Deterministisch | Validiert Job-Descriptor (Pflichtfelder, Policy-Regeln, Risiko-Klassifikation) |
| 2 | `n_slicer` | `node_spec_completeness_and_slicer` | Deterministisch | Prüft Spec-Vollständigkeit, sliced in 5 Increments (INC-01…INC-05) mit depends_on |
| 3 | `n_assets` | `node_shared_asset_discovery` | Deterministisch | Entdeckt Shared Libraries, BOM-Versionen, Reuse-Kandidaten |
| 4 | `n_scaffold` | `node_deterministic_scaffolder` | Deterministisch | Erzeugt 12 Scaffold-Dateien (pom.xml, Application.java, HealthController, ArchUnit, etc.) |
| 5 | `n_rewrite` | `node_openrewrite_executor` | Deterministisch | Wendet OpenRewrite-Standard-Recipes an (Format, Cleanup, Imports) |
| 6 | `n_snapshot` | `node_test_integrity_snapshot` | Deterministisch | Erstellt SHA-256-Baseline aller Test-Dateien |

### Phase 1: Contract Design

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 7 | `n_contracts` | `agent` | `agent_contract_designer` | Liest Spec, designed OpenAPI 3.1, Avro-Schemas, Flyway-Migration, Transaction-Boundary-Plan |
| 8 | `decision_contract_risk` | `decision` | Deterministisch | Routet nach Risiko: CONTRACT_DEFINED + !HIGH_RISK → n_apply_contracts; HIGH_RISK → n_hitl_contracts |
| 9 | `n_apply_contracts` | `node_patch_applier` | Deterministisch | Wendet Contract-Bundle an (CONTRACT_BUNDLE mode): erstellt Contract-Dateien |
| 10 | `n_contract_validate` | `node_contract_validator` | Deterministisch | Dry-Run: OpenAPI/Avro/SQL validieren |
| 11 | `n_hitl_contracts` | `hitl` | Deterministisch | HITL-Genehmigung für High-Risk-Contracts |

### Phase 2: Increment Dispatch & Domain Build

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 12 | `n_increment_dispatcher` | `node_increment_dispatcher` | Deterministisch | Wählt nächstes dispatchbares Inkrement (PLANNED + depends_on erfüllt) |
| 13 | `n_build_loop` | `agent` | `agent_domain_builder` | LLM-Agent: implementiert ein Inkrement (Domain/Application/Persistence/API/Messaging) |
| 14 | `n_blocker_handler` | `agent` | `agent_blocker_resolver` | LLM-Agent: analysiert BLOCKED/FAILED, klassifiziert Blocker, schlägt Recovery vor |
| 15 | `n_apply_code` | `node_patch_applier` | Deterministisch | Wendet unified_diff an (UNIFIED_DIFF mode) oder verifiziert (wenn Agent direkt schrieb) |

### Phase 3: Test & Quality

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 16 | `n_tests` | `subworkflow` | `sub_test_authoring` | LLM-gestützte Test-Authoring (Unit, Slice, Integration Tests) |
| 17 | `n_quality` | `agent` | `agent_quality_evaluator` | LLM-Agent: unabhängiger Code-Review (Anti-Duplication, Simplicity, Fit) |

### Phase 4: Verification

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 18 | `n_fast_probe` | `node_gate_compile_and_unit` | Deterministisch | Schneller Compile+Unit-Test-Gate (Gate 2) |
| 19 | `n_verify` | `subworkflow` | `sub_verification_cascade` | 6-Stage Verification Cascade (Test Integrity, Compile, Persistence, Contract, Arch, Security) |
| 20 | `decision_verification` | `decision` | Deterministisch | Routet nach Gate-Ergebnis: PASS → n_risk; FAIL_HARD → end; FAIL_RECOVERABLE → n_tests/n_build_loop/decision_escalation |

### Phase 5: Risk & Delivery

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 21 | `n_risk` | `node_policy_risk_classifier` | Deterministisch | Klassifiziert Risiko (CLASSIFIED, hitl_required, triggered_rules) |
| 22 | `n_hitl_pr` | `hitl` | Deterministisch | HITL-Genehmigung für Final-PR (wenn hitl_required) |
| 23 | `n_pr_doc` | `agent` | `agent_pr_documenter` | LLM-Agent: erstellt PR-Beschreibung (Zusammenfassung, DB-Migrations, Contracts, Security) |
| 24 | `n_audit` | `node_audit_logger_and_pr_creator` | Deterministisch | Erstellt Audit-Record, PR, Telemetry |
| 25 | `n_telemetry` | `node_telemetry_collector` | Deterministisch | Sammelt Telemetrie-Daten |

### Phase 6: Escalation & Decision

| # | Node-ID | Typ | Agent/Handler | Beschreibung |
|---|---|---|---|---|
| 26 | `decision_contract_risk` | `decision` | Deterministisch | (siehe #8) |
| 27 | `decision_escalation` | `decision` | Deterministisch | Zentrale Eskalation: Model-Upgrade → HITL-Rescue → Abort |
| 28 | `n_hitl_escalation` | `hitl` | Deterministisch | HITL-Rescue bei Eskalation |

### Terminal Nodes

| # | Node-ID | Typ | Beschreibung |
|---|---|---|---|
| 29 | `end_policy_rejected` | `end` | End: POLICY_REJECTED |
| 30 | `end_awaiting_input` | `end` | End: AWAITING_INPUT |
| 31 | `end_non_retryable` | `end` | End: NON_RETRYABLE_FAILURE |
| 32 | `end_success_with_changes` | `end` | End: SUCCESS_WITH_CHANGES |

*(32 Nodes — der Workflow hat 31 + 1 Terminal-Node = 32, aber die Spec zählt 31 Nodes)*

---

## 2. Happy Path (optimaler Ablauf)

```
n_intake → n_slicer → n_assets → n_scaffold → n_rewrite → n_snapshot
  → n_contracts → decision_contract_risk → n_apply_contracts → n_contract_validate
  → n_increment_dispatcher → n_build_loop → n_apply_code → n_tests → n_quality
  → n_fast_probe → n_verify → decision_verification → n_risk → n_pr_doc → n_audit
  → n_telemetry → end_success_with_changes
```

### Schritt-für-Schritt Happy Path

| Schritt | Node | Input | Output | Dateien |
|---|---|---|---|---|
| 1 | `n_intake` | Job-Descriptor JSON (target_repo, build_tool, target_java_version, scope, ...) | `outcome: VALID`, `initial_risk_tier: MEDIUM_RISK` | — |
| 2 | `n_slicer` | Intake-Result (service_spec_ref) | `outcome: SPEC_COMPLETE`, `increment_plan: [INC-01..INC-05]` mit target_packages, depends_on | — |
| 3 | `n_assets` | Baseline-Snapshot | `outcome: ANALYZED`, `shared_libraries: [8]`, `bom_versions: {spring_boot: 3.3.5, java: 21}`, `reuse_candidates: [5]` | — |
| 4 | `n_scaffold` | Assets-Result (base_package, template_id) | `status: SCAFFOLDED`, 12 Dateien | `pom.xml`, `Application.java`, `HealthController.java`, `ArchitectureTest.java`, `README.md` |
| 5 | `n_rewrite` | Workspace-Pfad | `status: APPLIED_WITH_CHANGES` oder `NO_CHANGES_NEEDED` | Formatierter Code |
| 6 | `n_snapshot` | Workspace-Pfad | `status: SNAPSHOT_CREATED`, `baseline_id`, SHA-256-Hashes | `test_integrity_baseline.json` |
| 7 | `n_contracts` | Slicer-Result + Assets-Result + Intake-Result | `outcome: CONTRACT_DEFINED`, `risk_tier: MEDIUM_RISK`, `contract_artifacts: [6]`, `transaction_boundary_plan` | OpenAPI, Avro, Flyway, Transaction-Plan |
| 8 | `decision_contract_risk` | n_contracts Output | → `n_apply_contracts` (wenn !HIGH_RISK) | — |
| 9 | `n_apply_contracts` | Contract-Artefakte | `status: PATCH_APPLIED`, `applied_files: [6]` | `payment-authorization-v1.yaml`, `PaymentAuthorizedEvent.avsc`, `PaymentCapturedEvent.avsc`, `PaymentDeclinedEvent.avsc`, `PaymentVoidedEvent.avsc`, `V1__create_payment_authorization.sql`, `transaction-boundary-plan.md` |
| 10 | `n_contract_validate` | Workspace + Contracts | `status: VALID` | — |
| 11 | `n_increment_dispatcher` | Slicer-Output (increment_plan) + State (completed_increments) | `status: DISPATCHED`, `active_increment_id: INC-01` | — |
| 12 | `n_build_loop` | Increment-Dispatcher + Contracts + Assets | `outcome: PATCH_READY`, `rationale`, `unified_diff` (oder files written directly) | Domain-Klassen: `Money.java`, `AuthorizationStatus.java`, `PaymentAuthorization.java`, `PaymentAuthorizationRepository.java` |
| 13 | `n_apply_code` | n_build_loop Output (Diff) | `status: PATCH_APPLIED`, `applied_files: [...]` | Wendet Diff auf Workspace an |
| 14 | `n_tests` | Slicer + Scaffold + Build-Loop Output | `status: SUCCESS` | Test-Dateien: `MoneyTest.java`, `PaymentAuthorizationTest.java`, etc. |
| 15 | `n_quality` | Build-Loop + Tests Output | `outcome: ACCEPTABLE` oder `NEEDS_REFACTORING` | — |
| 16 | `n_fast_probe` | Workspace-Pfad | `status: PASS` oder `FAIL` | Compile + Unit-Test-Ergebnis |
| 17 | `n_verify` | Build-Loop + Tests + Quality Output | `gate_status: PASS`, `failed_stage: null`, `diagnostics: []` | 6-Gate-Report |
| 18 | `decision_verification` | n_verify Output | → `n_risk` (wenn PASS) | — |
| 19 | `n_risk` | Contracts + Verify Output | `status: CLASSIFIED`, `hitl_required: false`, `triggered_rules: []` | — |
| 20 | `n_pr_doc` | Verify + Contracts + Slicer Output | `outcome: PR_DOC_READY` | PR-Beschreibung |
| 21 | `n_audit` | PR-Doc Output | `status: PR_CREATED` | Audit-Record, PR |
| 22 | `n_telemetry` | — | `status: COLLECTED` | Telemetrie-Daten |
| 23 | `end_success_with_changes` | — | `SUCCESS_WITH_CHANGES` | — |

### Schleifen im Happy Path

- **n_build_loop** (maxIterations=36, exitCondition=ALL_INCREMENTS_COMPLETED): Wiederholt Schritte 11–16 für jedes Inkrement (INC-01 → INC-05)
- **n_quality → n_build_loop** (max 2×): Bei NEEDS_REFACTORING zurück zum Build-Loop
- **n_fast_probe → n_build_loop** (max 2×): Bei FAIL zurück zum Build-Loop
- **n_verify → n_build_loop** (bei FAIL_RECOVERABLE): Zurück zum Build-Loop
- **n_verify → n_tests** (bei TEST_SMELL/COVERAGE): Zurück zu Tests

---

## 3. Input/Output-Detail pro Node

### n_intake
- **Input:** `job_id`, `workflow_type`, `target_repo`, `target_branch`, `build_tool`, `target_java_version`, `runtime_stack`, `architecture_template_id`, `service_spec_ref`, `db_engine_profile`, `scope`
- **Output:** `outcome` (VALID/MISSING_INPUT/REJECTED_POLICY), `initial_risk_tier` (LOW/MEDIUM/HIGH_RISK), `validated_job_descriptor`
- **Dateien:** Keine

### n_slicer
- **Input:** Intake-Result (service_spec_ref, validated_job_descriptor)
- **Output:** `outcome` (SPEC_COMPLETE/SPEC_INCOMPLETE), `increment_plan` (Liste von 5 Increments mit increment_id, title, target_packages, depends_on, layer_focus, contract_refs), `missing_spec_items`
- **Dateien:** Liest `docs/specs/payment-authorization-service.md`

### n_assets
- **Input:** Baseline-Snapshot (workspace, project context)
- **Output:** `outcome` (ANALYZED/ANALYSIS_FAILED), `shared_libraries` (Liste), `bom_versions` (Map), `reuse_candidates` (Liste)
- **Dateien:** Liest `qoc-config/registries/artifact_registry.yaml`, `qoc-config/registries/agent_registry.yaml`

### n_scaffold
- **Input:** Assets-Result (base_package, template_id, bom_versions)
- **Output:** `status` (SCAFFOLDED/TEMPLATE_CONFLICT), `files` (Liste der erzeugten Dateien)
- **Dateien:** Schreibt `pom.xml`, `README.md`, `Application.java`, `HealthController.java`, `ArchitectureTest.java` in Workspace

### n_rewrite
- **Input:** Workspace-Pfad
- **Output:** `status` (APPLIED_WITH_CHANGES/NO_CHANGES_NEEDED)
- **Dateien:** Modifiziert bestehende Dateien (Format, Cleanup, Imports)

### n_snapshot
- **Input:** Workspace-Pfad, test_source_sets (optional)
- **Output:** `status` (SNAPSHOT_CREATED), `baseline_id`, `aggregate_test_sha256`, `test_file_hashes`, `active_test_count`
- **Dateien:** Schreibt `test_integrity_baseline.json`

### n_contracts
- **Input:** Slicer-Result (increment_plan), Assets-Result (bom_versions), Intake-Result (job descriptor)
- **Output:** `outcome` (CONTRACT_DEFINED/HIGH_RISK_CHANGE), `risk_tier` (LOW/MEDIUM/HIGH_RISK), `contract_artifacts` (Liste mit kind/path/change_type), `transaction_boundary_plan` (write_operations, read_operations, transactional_resources, outbox_pattern, idempotency), `rationale`
- **Dateien:** Liest `docs/specs/payment-authorization-service.md`

### decision_contract_risk
- **Input:** n_contracts Output
- **Output:** Routing-Entscheidung → n_apply_contracts oder n_hitl_contracts
- **Dateien:** Keine

### n_apply_contracts
- **Input:** Contract-Artefakte (aus n_contracts Output oder context)
- **Output:** `status` (PATCH_APPLIED/PATCH_REJECTED), `applied_files` (Liste der erstellten Dateien)
- **Dateien:** Schreibt `src/main/resources/contracts/openapi/{service}-v1.yaml`, `src/main/avro/*.avsc`, `src/main/resources/db/migration/V1__create_{service}.sql`, `docs/contracts/transaction-boundary-plan.md`

### n_contract_validate
- **Input:** Workspace + Contracts
- **Output:** `status` (VALID/INVALID), `diagnostics` (Liste), `contract_retries`
- **Dateien:** Keine (Dry-Run)

### n_hitl_contracts
- **Input:** n_contracts Output (High-Risk-Contract)
- **Output:** `status` (APPROVED/REJECTED)
- **Dateien:** Keine

### n_increment_dispatcher
- **Input:** Slicer-Output (increment_plan), State (completed_increments)
- **Output:** `status` (DISPATCHED/ALL_COMPLETED), `active_increment_id` (INC-01..INC-05), `outcome`, `rationale`
- **Dateien:** Keine

### n_build_loop
- **Input:** Increment-Dispatcher (active_increment_id), Contracts (OpenAPI, Transaction-Plan), Assets (BOMs)
- **Output:** `outcome` (PATCH_READY/BLOCKED), `rationale`, `unified_diff` (oder files written directly)
- **Dateien:** Schreibt Domain-Klassen (`Money.java`, `AuthorizationStatus.java`, `PaymentAuthorization.java`, `PaymentAuthorizationRepository.java`, etc.) in `src/main/java/com/enterprise/payments/auth/...`

### n_blocker_handler
- **Input:** Build-Loop (BLOCKED), Slicer, Contracts, Assets
- **Output:** `outcome` (RESCOPED/NEEDS_HUMAN/UNRECOVERABLE), `recovery_count`, `mutated_increments`, `deferred_requirements`, `rationale`
- **Dateien:** Keine (analysiert nur)

### n_apply_code
- **Input:** n_build_loop Output (Diff oder "files written directly")
- **Output:** `status` (PATCH_APPLIED/PATCH_CONFLICT/PATH_POLICY_VIOLATION), `applied_files`, `conflict_details`
- **Dateien:** Wendet Diff auf Workspace an oder verifiziert geschriebene Dateien

### n_tests
- **Input:** Slicer (increment_plan), Scaffold (template), Build-Loop (files)
- **Output:** `status` (SUCCESS/FAIL), `test_files` (Liste)
- **Dateien:** Schreibt Test-Dateien (`MoneyTest.java`, `PaymentAuthorizationTest.java`, etc.) in `src/test/java/...`

### n_quality
- **Input:** Build-Loop (files), Tests (test_files)
- **Output:** `outcome` (ACCEPTABLE/NEEDS_REFACTORING), `diagnostics` (Liste von Findings)
- **Dateien:** Keine (read-only)

### n_fast_probe
- **Input:** Workspace-Pfad
- **Output:** `status` (PASS/FAIL), `compile_result`, `test_result`
- **Dateien:** Keine (führt mvn compile + test aus)

### n_verify
- **Input:** Build-Loop (files), Tests (test_files), Quality (diagnostics)
- **Output:** `gate_status` (PASS/FAIL_HARD/FAIL_RECOVERABLE), `failed_stage`, `diagnostics`, `budget_ok`, `fingerprint_count`, `ping_pong`
- **Dateien:** 6-Gate-Report (Test Integrity, Compile, Persistence, Contract, Arch, Security)

### decision_verification
- **Input:** n_verify Output
- **Output:** Routing → n_risk (PASS), end_non_retryable (FAIL_HARD), n_tests (TEST_SMELL/COVERAGE), n_build_loop (andere FAIL_RECOVERABLE), decision_escalation (Budget/Fingerprint/Ping-Pong)
- **Dateien:** Keine

### n_risk
- **Input:** Contracts (contract_artifacts), Verify (gate_status)
- **Output:** `status` (CLASSIFIED), `hitl_required` (boolean), `triggered_rules` (Liste)
- **Dateien:** Keine

### n_hitl_pr
- **Input:** n_risk Output (hitl_required=true)
- **Output:** `status` (APPROVED/REJECTED)
- **Dateien:** Keine

### n_pr_doc
- **Input:** Verify (gate_status), Contracts (contract_artifacts), Slicer (increment_plan)
- **Output:** `outcome` (PR_DOC_READY)
- **Dateien:** PR-Beschreibung (Markdown)

### n_audit
- **Input:** PR-Doc Output
- **Output:** `status` (PR_CREATED)
- **Dateien:** Audit-Record, PR

### n_telemetry
- **Input:** — (sammelt aus Workflow-State)
- **Output:** `status` (COLLECTED)
- **Dateien:** Telemetrie-Daten

### decision_escalation
- **Input:** n_verify Output (budget_ok, fingerprint_count, ping_pong)
- **Output:** Routing → n_build_loop (Model-Upgrade), n_hitl_escalation (HITL-Rescue), end_non_retryable (Abort)
- **Dateien:** Keine

### n_hitl_escalation
- **Input:** decision_escalation Output
- **Output:** `status` (APPROVED/REJECTED)
- **Dateien:** Keine

---

## 4. Happy Path — Datei-Übersicht

Nach erfolgreichem Durchlauf enthält der Workspace folgende Dateien:

```
docs/temp/project-workspace/
├── pom.xml                              (Scaffold + JPA/PG/Flyway/Kafka)
├── README.md                            (Scaffold)
├── test_integrity_baseline.json         (SHA-256-Baseline)
├── src/main/java/com/enterprise/payments/auth/
│   ├── Application.java                 (Scaffold)
│   ├── health/HealthController.java     (Scaffold)
│   ├── domain/
│   │   ├── Money.java                   (INC-01: Value Object)
│   │   ├── AuthorizationStatus.java     (INC-01: Enum + State Machine)
│   │   ├── PaymentAuthorization.java    (INC-01: Aggregate)
│   │   └── PaymentAuthorizationRepository.java  (INC-01: Port)
│   ├── application/
│   │   └── PaymentAuthorizationService.java     (INC-02: Use Cases)
│   ├── api/rest/
│   │   ├── PaymentAuthorizationController.java   (INC-02/04: REST + DTOs)
│   │   └── GlobalExceptionHandler.java          (INC-04: Error Handling)
│   ├── persistence/
│   │   ├── PaymentAuthorizationEntity.java      (INC-03: JPA Entity)
│   │   └── JpaPaymentAuthorizationRepository.java (INC-03: Adapter)
│   ├── api/messaging/                            (INC-03: Kafka Publisher)
│   └── config/                                   (INC-05: Observability)
├── src/main/resources/
│   ├── application.properties           (Config)
│   ├── contracts/openapi/payment-authorization-v1.yaml  (Contract)
│   ├── db/migration/V1__create_payment_authorization.sql (Flyway)
│   └── tx/transaction-boundary-plan.json (Contract)
├── src/main/avro/
│   ├── PaymentAuthorizedEvent.avsc      (Contract)
│   ├── PaymentCapturedEvent.avsc        (Contract)
│   ├── PaymentDeclinedEvent.avsc        (Contract)
│   └── PaymentVoidedEvent.avsc         (Contract)
├── src/test/java/com/enterprise/payments/auth/
│   ├── MoneyTest.java                   (Tests)
│   ├── PaymentAuthorizationTest.java    (Tests)
│   └── ArchitectureTest.java            (ArchUnit: 8 Regeln)
└── docs/contracts/
    └── transaction-boundary-plan.md     (Contract)
```

---

## 5. Kontext-Offloading (Dateien statt Prompt)

### Aktuell: Kontext wird im Prompt geliefert

Der Workflow liefert Kontext via `contextRefs` im Prompt. Das führt zu:
- Zu großen Prompts (Spec + Contracts + Increment-Plan)
- LLM kann nicht alle Informationen verarbeiten
- Agent produziert keinen Code

### Empfehlung: Kontext in Dateien auslagern

| Kontext | Aktuell | Empfohlen |
|---|---|---|
| Spec | `docs/specs/payment-authorization-service.md` (bereits Datei) | ✅ Beibehalten |
| Contracts | `src/main/resources/contracts/...` (bereits Dateien) | ✅ Beibehalten |
| Increment-Plan | Nur in n_slicer Output (Prompt) | → `docs/increment-plan.json` schreiben |
| Shared Assets | Nur in n_assets Output (Prompt) | → `docs/shared-assets.json` schreiben |
| Transaction-Plan | Nur in n_contracts Output (Prompt) | → `docs/transaction-boundary-plan.json` schreiben |

### Workflow-Änderung

Neuer Node `n_context_writer` (deterministisch) nach `n_contracts`:
- Schreibt `increment_plan`, `shared_assets`, `transaction_boundary_plan` als JSON-Dateien
- Agent liest diese Dateien bei Bedarf (read tool)
- Prompt enthält nur: "Read docs/increment-plan.json and docs/specs/... then write code"

### Vorteile

1. **Kleinerer Prompt** — nur Aufgabe + Dateipfade, nicht der ganze Kontext
2. **Mehrfach lesbar** — Agent kann bei Bedarf nachlesen
3. **Audit Trail** — Dateien bleiben im Workspace
4. **Wiederverwendbar** — andere Nodes können dieselben Dateien lesen