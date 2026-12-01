# QOC Software Factory — Gesamtdokumentation

> **Status:** 2026-11-26
> **Scope:** QOC Session Engine + Factory-Workflow-System (`wf_greenfield_01_14`)
> **Quellen:** `docs/temp/`, `docs/factory/`, `qoc-config/`, `docs/engineering/`, `docs/spec/`

---

## Detail-Spezifikationen

Diese Übersicht wird ergänzt durch die prüfbare Spec-Reihe
[`../factory-spec/`](../factory-spec/README.md):

| Datei | Thema |
|---|---|
| [01](../factory-spec/01-architecture.md) | QOC-Module, Schichten, Regeln |
| [02](../factory-spec/02-session-engine.md) | Sessions, Journal, Tools, Permissions |
| [03](../factory-spec/03-workflow-engine.md) | Graph-Modell, Executor, Recovery |
| [04](../factory-spec/04-factory-and-terms.md) | Einordnung, Namenssystem, Workflows |
| [05](../factory-spec/05-workflow-overview.md) | 31 Nodes, 54 Edges, 6 Phasen |
| [06](../factory-spec/06-agent-definitions.md) | Agent-JSON, Rollen, Tools, Guardrails |
| [07](../factory-spec/07-handoff-formats.md) | Envelope + Handoff-Schemas |
| [08](../factory-spec/08-deterministic-nodes.md) | Node-Katalog mit I/O und Exit-Codes |
| [09](../factory-spec/09-error-handling.md) | Status, Fehlercodes, Budgets, Retries |
| [10](../factory-spec/10-quality-gates.md) | `factory-policy.yaml` + 6 Gates |
| [11](../factory-spec/11-archunit-rules.md) | 8 ArchUnit-Regeln |
| [12](../factory-spec/12-execution-flow.md) | 22 Schritte End-to-End |
| [13](../factory-spec/13-subworkflows.md) | `sub_test_authoring`, `sub_verification_cascade` |
| [14](../factory-spec/14-context-execution-policy.md) | ContextAssembler, ExecutionPolicy |
| [15](../factory-spec/15-configuration.md) | `qoc-config/` + Fallback-Kette |
| [16](../factory-spec/16-blocker-recovery.md) | Diagnose + Umsetzungsplan |
| [17](../factory-spec/17-test-infrastructure.md) | 7 Kern-Tests + 3 geplante |

---

## Teil I: QOC — Session Engine & Workflow-Plattform

### 1. Was ist QOC?

QOC (Quarkus OpenCode) ist eine Java-21-Implementierung einer **Session Engine** für
KI-gestützte Softwareentwicklung. Sie kombiniert:

- **Session-Management** (Chat, Agenten, Tools, Permissions)
- **Workflow-Engine** (deterministische Graph-Ausführung mit Agenten-Nodes)
- **MCP-Integration** (Model Context Protocol für externe Tools)
- **RBAC** (rollenbasierte Zugriffskontrolle, Ownership)
- **Persistenz** (PostgreSQL/SQLite/In-Memory/File)
- **Observability** (Tracing, Audit, Retention)

### 2. Architektur

```
┌─────────────────────────────────────────────────────┐
│  Quarkus Outer Skin (de.augmentia.qoc)              │
│  HTTP/REST, OIDC, MCP-Client, A2A, UI               │
├─────────────────────────────────────────────────────┤
│  Engine (de.augmentia.oc.engine.http.Engine)        │
│  Wire: Storage, Registry, MCP, A2A, Tools            │
├─────────────────────────────────────────────────────┤
│  Engine Core (de.augmentia.oc.engine.core)          │
│  Reines Java — keine Quarkus/CDI/Jackson/HTTP       │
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

### 3. Kernkomponenten

#### 3.1 Session Engine
- **SessionService**: Erstellt, verwaltet und beendet Sessions
- **Conversation**: Nachrichtenverlauf (User/Assistant/Tool)
- **Journal**: Event-Sourcing (alle Aktionen als Events)
- **Snapshot**: Zustandssnapshots für Recovery
- **ToolRuntime**: Tool-Ausführung mit Permissions und Hooks

#### 3.2 Workflow Engine
- **WorkflowDefinition**: Graph aus Nodes + Edges + Conditions
- **NodeDispatcher**: Führt Nodes aus (Agent, MCP, Deterministisch, HITL, Decision, Loop, Subworkflow)
- **ConditionEvaluator**: Deterministische Bedingungsauswertung für Edges
- **WorkflowContext**: Geteilter Zustand zwischen Nodes
- **WorkflowRunJournal**: Event-Sourcing für Workflow-Runs (Crash-Recovery)
- **WorkflowExecutor**: Orchestriert die Ausführung

#### 3.3 Node-Typen

| Typ | Beschreibung | Beispiel |
|---|---|---|
| `start` | Einstiegspunkt | `n_start` |
| `end` | Endpunkt (mit Outcome) | `end_success_with_changes` |
| `agent` | LLM-Agent (Subagent) | `n_contracts`, `n_build_loop` |
| `mcp` | Deterministischer MCP-Node | `n_intake`, `n_scaffold` |
| `hitl` | Human-in-the-Loop (Pause) | `n_hitl_contracts` |
| `decision` | Verzweigung (Condition) | `decision_contract_risk` |
| `loop` | Schleife mit maxIterations | `n_build_loop` (maxIterations: 36) |
| `subworkflow` | Eingebetteter Subworkflow | `n_tests`, `n_verify` |
| `compact` | Kontext-Kompression | — |

#### 3.4 Agent-System (Zwei Ebenen)

**QOC-Agents** (Markdown/Config):
- Definiert in `qoc-config/agents/*.json` oder `.md`
- Geladen via `EngineConfig` (settings.json)
- Eigene Tools, Permissions, Model-Tier

**Workflow-Agents** (Unified Store):
- `WorkflowDefinition.Agent` Record (id, name, model, tools, permissions, rolesAllowed, mode, skills)
- SSOT: `AgentStorePort` (File/InMemory/Sqlite/Postgres)
- Import aus QOC-Agents beim Start (`WorkflowRecovery.importQocAgents()`)

#### 3.5 Tools & MCP
- **Built-in Tools**: read, write, edit, glob, grep, shell, web_fetch, etc.
- **MCP-Server**: Externe Tools via Model Context Protocol
- **MCP-Client-Resource**: `/api/mcp-client/servers` (CRUD, Reload, Tools)
- **Persistenz**: `./mcp-servers.json` (UI-registrierte Server überleben Neustarts)
- **Relative URLs**: `/api/test/mcp` → `http://localhost:<port>/api/test/mcp`

#### 3.6 Permissions & RBAC
- **PermissionEngine**: least-privilege oder allow-all (Config: `engine.permission.default`)
- **RBAC**: `ownerId` + `rolesAllowed` auf WorkflowDefinition/Agent
- **Principal**: User, Admin, System (via `X-System-Token`)
- **SessionAccessGuard**: Manuelle Autorisierung (kein `@RolesAllowed` auf Proxy-Klassen)

#### 3.7 Persistenz

| Modus | Engine-Runtime | Workflows | Agents | MCP-Server |
|---|---|---|---|---|
| `memory` | In-Memory (ephemeral) | In-Memory | In-Memory | JSON-File |
| `file` | In-Memory (ephemeral) | File (JSON) | File (JSON) | JSON-File |
| `sqlite` | SQLite DB | SQLite DB | SQLite DB | JSON-File |
| `postgres` | Postgres DB | Postgres DB | Postgres DB | JSON-File |

File-First, DB-Override: Dateien werden zuerst geladen, DB-Daten haben Vorrang.

---

## Teil II: Software Factory — `wf_greenfield_01_14`

### 4. Was ist die Software Factory?

Die **Java Software Factory** ist ein deterministisch gesteuerter Workflow, der
eine vollständige Greenfield-Softwareentwicklung automatisiert:

```
Spec → Intake → Slice → Scaffold → Contracts → Build → Test → Verify → Deliver
```

Alle Schritte laufen als QOC-Workflow (`wf_greenfield_01_14`), gesteuert durch
einen Graphen aus Nodes, Edges und Conditions. LLM-Agenten arbeiten nur
**innerhalb** der Agent-Nodes; Routing, Branching und Gates sind deterministisch.

### 5. Workflow-Übersicht (31 Nodes, 54 Edges)

#### 5.1 Phase 0: Intake & Analyse

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_intake` | mcp | `node_policy_intake_validator` | Job-Descriptor validieren, Risiko einstufen |
| `n_slicer` | mcp | `node_spec_completeness_and_slicer` | Spec in Increments schneiden |
| `n_assets` | mcp | `node_shared_asset_discovery` | Gemeinsame Assets entdecken |

**Intake-Prüfung:** Pflichtfelder, Repository-Eignung, initiales Risiko
(MEDIUM_RISK bei DB-Engine ≠ NONE).

**Slicer:** Zerlegt Spec in Increments mit `layer_focus`, `target_packages`,
`depends_on`, `contract_refs`. Unterstützt nested `validated_job_descriptor`.

**Asset Discovery:** Findet wiederverwendbare Libraries, Enterprise-Starter,
BOM-Versions.

#### 5.2 Phase 1: Scaffolding

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_scaffold` | mcp | `node_deterministic_scaffolder` | Projektgerüst generieren |
| `n_rewrite` | mcp | `node_openrewrite_executor` | Standard-Rezepte anwenden |
| `n_snapshot` | mcp | `node_test_integrity_snapshot` | Test-Baseline (SHA-256) |

**Scaffolder:** Rendert Templates (Maven, ArchUnit, Logging, Docker, CI).
Idempotent: identische Dateien = kein Konflikt.

**OpenRewrite:** Java 21 Upgrade, Jakarta-Migration, JUnit 5, etc.

**Snapshot:** SHA-256-Hashes über `src/test/**` + Build-Config (Schutz gegen
Reward Hacking).

#### 5.3 Phase 2: Contract Design

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_contracts` | agent | `agent_contract_designer` | OpenAPI, Avro, Flyway, Transaction Boundary |
| `decision_contract_risk` | decision | — | Risk-basierte Verzweigung |
| `n_apply_contracts` | mcp | `node_patch_applier` | Contract-Artefakte anwenden |
| `n_contract_validate` | mcp | `node_contract_validator` | OpenAPI/Avro/SQL Dry-Run |
| `n_increment_dispatcher` | mcp | `node_increment_dispatcher` | Increments verteilen |
| `n_hitl_contracts` | hitl | — | HITL bei HIGH_RISK |

**Contract Designer:** Entwirft OpenAPI 3.1, Avro-Schemas (BACKWARD_TRANSITIVE),
Flyway-Migrationen (V1), Transaction Boundary Plan. Kein Production Code.

**Patch Applier:** Pfad-Schutz (nur erlaubte Pfade), `git apply --check`,
Secret-Scan. Exit: `PATCH_APPLIED`, `PATH_POLICY_VIOLATION`, `PATCH_CONFLICT`.

**Contract Validator:** Dry-Run-Validierung von OpenAPI/Avro/SQL.

#### 5.4 Phase 3: Domain Build (Loop)

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_build_loop` | agent (loop) | `agent_domain_builder` | Domain-Code pro Inkrement (max 36 Iterationen) |
| `n_apply_code` | mcp | `node_patch_applier` | Code-Patches anwenden |

**Domain Builder:** Implementiert ein Inkrement gegen approved Contracts.
- Layering: `api` → `application` → `domain` → `persistence`
- Java 21: Records, Constructor Injection, Jakarta
- JPA: LAZY Fetch, N+1 Prevention
- Scope: nur `target_packages` unter `src/main/**`
- Verboten: Contract-Files, ArchUnit-Tests, Existing Tests, POM

**Exit:** `PATCH_READY` (mit unified_diff) oder `BLOCKED`

**Problem:** Bei `BLOCKED` → `end_non_retryable` (kein Recovery). Geplant:
`agent_blocker_resolver` für Re-Scope/HITL.

#### 5.5 Phase 4: Test Authoring

| Node | Typ | Beschreibung |
|---|---|---|
| `n_tests` | subworkflow | `sub_test_authoring` (SPECIFICATION-Modus) |

**Subworkflow `sub_test_authoring`:**
1. `agent_test_writer` — JUnit 5 + Testcontainers
2. `node_patch_applier` (Guarded) — Pfad-Schutz für `src/test/**`
3. Test-Smell-Check (leere Tests, `@Disabled`, `Thread.sleep`, Query-Count)

**Test Writer:** Unit, Slice, Integration Tests. N+1-Query-Guard, Kafka-DLQ.
Verboten: Production Code, ArchUnit-Tests, Test-Löschung.

#### 5.6 Phase 5: Quality & Verification

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_quality` | agent | `agent_quality_evaluator` | Code-Review (Evaluator-Optimizer) |
| `n_fast_probe` | mcp | `node_gate_compile_and_unit` | Schnelltest |
| `n_verify` | subworkflow | `sub_verification_cascade` | 6-Stufen-Verifikation |

**Quality Evaluator:** Read-Only Reviewer.
- Anti-Duplication (Clone-Detection ≥ 5 Zeilen)
- Simplicity (keine Single-Impl-Interfaces)
- Error Handling (kein Error-Masking)
- Maintainability (Complexity, Smells)
- Exit: `ACCEPTABLE` oder `NEEDS_REFACTORING` (mit Findings)

**Verification Cascade (6 Stufen):**

| Stufe | Name | Prüfung | Fehler-Code | Rücksprung |
|---|---|---|---|---|
| 1 | Compile & ArchUnit | `mvn compile` + ArchUnit | `ERR_ARCHUNIT_VIOLATION` | step_7a |
| 2 | Unit-Tests | JUnit 5 + AssertJ | `ERR_UNIT_TEST_FAILURE` | step_7a/7b |
| 3 | Integration/Testcontainers | PG + Kafka, Flyway | `ERR_INTEGRATION_TEST_FAILURE` | step_7a |
| 4 | JaCoCo Coverage | ≥ 80% Instructions | `ERR_COVERAGE_BELOW_THRESHOLD` | step_7b |
| 5 | Static Analysis | SpotBugs/PMD/OWASP | `ERR_STATIC_ANALYSIS_FAILURE` | step_7a |
| 6 | Test-Integrity | Kein `@Disabled`, `Thread.sleep`, Query-Count | `ERR_TEST_SMELL` / `ERR_N_PLUS_ONE_QUERY` | step_7b |

**Verification-Decision:**
- `PASS` → `n_risk`
- `FAIL_HARD` → `end_non_retryable`
- `FAIL_RECOVERABLE` (Test/Smell) + Budget OK → `n_tests` (Rework)
- `FAIL_RECOVERABLE` (Code) + Budget OK → `n_build_loop` (Rework)
- `FAIL_RECOVERABLE` + Budget exhausted → `decision_escalation`

#### 5.7 Phase 6: Delivery

| Node | Typ | Tool/Agent | Beschreibung |
|---|---|---|---|
| `n_risk` | mcp | `node_policy_risk_classifier` | Risiko einstufen |
| `n_hitl_pr` | hitl | — | HITL: Finale PR-Freigabe |
| `n_pr_doc` | agent | `agent_pr_documenter` | PR-Dokumentation |
| `n_audit` | mcp | `node_audit_logger_and_pr_creator` | Audit + PR erstellen |
| `n_telemetry` | mcp | `node_telemetry_collector` | Telemetrie sammeln |

**Risk Classifier:** LOW/MEDIUM/HIGH basierend auf geänderten Pfaden
(DB-Migration, Security, Contract-Änderung).

**PR Documenter:** Generiert PR-Titel + Markdown-Body aus Gate-Reports,
Contract-Artefakten, Inkrement-Zusammenfassung.

---

### 6. Agent-Definitionen (JSON-Format)

Alle Agenten in `qoc-config/agents/*.json`:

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

**Modell-Tiers:**

| Tier | Verwendung | maxTokens | maxTurns |
|---|---|---|---|
| `reasoning-high` | Contract Design, Quality Eval | 16k-32k | 30-40 |
| `coding-high` | Domain Builder | 64k | 60 |
| `coding-standard` | Test Writer | 32k | 50 |
| `fast-standard` | PR Documenter | 8k | 15 |

**Tools:** Allowlist pro Agent (kein Shell-Catch-All).
**Forbidden Actions:** Explizite Verbote (z. B. `MODIFY_POM_OR_GRADLE`).

---

### 7. Handoff-Formate (JSON)

#### 7.1 SubagentExecutionHandoff (Basis)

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

#### 7.4 WorkflowStateEnvelope (Gesamtzustand)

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

### 8. Deterministische Nodes (Katalog)

#### 8.1 Intake & Analyse

| Node | Eingaben | Ausgaben | Exit-Codes |
|---|---|---|---|
| `node_policy_intake_validator` | ticket_payload, repo_metadata, policy_rules | validated_job_descriptor, initial_risk_tier | VALID, REJECTED_POLICY, MISSING_INPUT |
| `node_spec_completeness_and_slicer` | service_spec_ref, base_package | increment_plan[], missing_spec_items | SPEC_COMPLETE, SPEC_INCOMPLETE |
| `node_shared_asset_discovery` | workspace_path | mandatory_shared_dependencies, reuse_candidates | ANALYZED |
| `node_lst_and_dependency_analyzer` | workspace_path, target_modules | partial_dependency_graph, circular_dependencies | ANALYZED, BUILD_ENV_BROKEN, CIRCULAR_DEPENDENCY_DETECTED |

#### 8.2 Transformations & Scaffolding

| Node | Eingaben | Ausgaben | Exit-Codes |
|---|---|---|---|
| `node_deterministic_scaffolder` | template_id, service_name, base_package, bom_versions | scaffolded_files[], initial_archunit_rules | SCAFFOLDED, TEMPLATE_CONFLICT |
| `node_openrewrite_executor` | workspace_path, recipe_list | git_diff_patch, applied_recipes_report | APPLIED_WITH_CHANGES, NO_CHANGES_NEEDED, RECIPE_EXECUTION_ERROR |
| `node_patch_applier` | workspace_path, candidate_patch | applied_files[], patch_status | PATCH_APPLIED, PATH_POLICY_VIOLATION, PATCH_CONFLICT |
| `node_test_integrity_snapshot` | workspace_path | test_integrity_baseline (SHA-256) | SNAPSHOT_CREATED |

#### 8.3 Verifikation & Quality

| Node | Eingaben | Ausgaben | Exit-Codes |
|---|---|---|---|
| `node_gate_compile_and_unit` | workspace_path | compile_status, test_results | PASS, FAIL |
| `node_contract_validator` | contract_artifacts | validation_result | VALID, INVALID |
| `node_increment_dispatcher` | increment_plan, contract_artifacts | dispatched_increment | DISPATCHED |
| `node_policy_risk_classifier` | changed_files, gate_report | risk_tier, hitl_required | CLASSIFIED |
| `node_audit_logger_and_pr_creator` | pr_documentation, gate_report | pr_url, audit_entry | PR_CREATED |
| `node_telemetry_collector` | run_metrics | telemetry_report | COLLECTED |

---

### 9. Error-Handling & Statusmodell

#### 9.1 Globale Statuswerte

| Status | Gruppe | Bedeutung | Folgeaktion |
|---|---|---|---|
| `SUCCESS` | Erfolg | Abgeschlossen ohne Änderung | Nächster Schritt |
| `SUCCESS_WITH_CHANGES` | Erfolg | Abgeschlossen mit Änderungen | Nächster Schritt / Verifikation |
| `SUCCESS_NO_CHANGES` | Erfolg | Keine Änderungen nötig | Direkt zum nächsten relevanten Schritt |
| `RETRYABLE_FAILURE` | Fehler | Behebbar durch Nacharbeit | Retry (mit Backoff & Budget) |
| `NON_RETRYABLE_FAILURE` | Fehler | Struktureller Defekt / Reward Hacking | Sofortiger Abbruch + Alert |
| `POLICY_REJECTED` | Governance | Richtlinienverstoß | Abbruch oder Compliance-Eskalation |
| `AWAITING_APPROVAL` | HITL | Menschliche Freigabe | Pause bis Freigabe/Ablehnung |
| `AWAITING_INPUT` | HITL | Unvollständige Spec | Pause + Rückfrage |
| `BUDGET_EXCEEDED` | Limit | Budget erreicht | Kontrolliertes Ende + Diagnose |
| `TIMEOUT` | Limit | Zeitlimit überschritten | Abbruch + Teilstand |
| `CANCELLED` | Steuerung | Expliziter Abbruch | Sauberes Ende + Audit |

#### 9.2 Standard-Fehlercodes

| Code | Status | Retry? | Ursache | Recovery |
|---|---|---|---|---|
| `ERR_REWARD_HACKING` | NON_RETRYABLE | Nein | Test gelöscht/@Disabled/Excludes geändert | Harter Abbruch, Branch verwerfen |
| `ERR_CIRCULAR_DEPS` | NON_RETRYABLE | Nein | Zirkuläre Modulabhängigkeiten | Abbruch + Eskalation |
| `ERR_COMPILE_API` | RETRYABLE | Ja | Inkompatible API | Gap-Fixer mit Compiler-Log |
| `ERR_TEST_ASSERTION` | RETRYABLE | Ja | Fachlicher Test fehlgeschlagen | Diagnose an Subagent |
| `ERR_N_PLUS_ONE_QUERY` | RETRYABLE | Ja | Zu viele SQL-Statements | JPA-Fetch/Query-Optimierung |
| `ERR_SCHEMA_CONFLICT` | AWAITING_APPROVAL | Bedingt | Inkonsistente DB-Änderung | Architekten-Checkpoint |
| `ERR_CONTRACT_BREAK` | RETRYABLE | Ja (außer Major) | Unbeabsichtigter Vertragsbruch | Kompatibilität wiederherstellen |
| `ERR_ARCHUNIT_VIOLATION` | RETRYABLE | Ja | Schichtverletzung | Refactoring + erneuter Lauf |
| `ERR_SMELL_OR_CLONE` | RETRYABLE | Ja | Code-Klone ≥ 5 Zeilen | Konsolidierung |
| `ERR_CVE_CRITICAL` | RETRYABLE | Ja | Verwundbare Dependency (CVSS ≥ 7) | OpenRewrite/BOM-Update |
| `ERR_POLICY_VIOLATION` | POLICY_REJECTED | Nein | Verbotene Lizenz/Secret/Pfad | Sofortige Blockade |

#### 9.3 Budget-Policy (execution_policy.yaml)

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

#### 9.4 Retry-Regeln

- **Quality Gate Rework:** `NEEDS_REFACTORING` → zurück zu Domain Builder (max 2 Retries)
- **Verification Rework:** `FAIL_RECOVERABLE` → zurück zu Test Writer (Test/Smell) oder Domain Builder (Code)
- **Fingerprint-Guard:** Bei ≥ 2 identischen Fehler-Fingerprints → Escalation
- **Ping-Pong-Guard:** Alternierende Fehler zwischen Nodes → Escalation
- **Budget-Guard:** Bei Budget-Überschreitung → `decision_escalation`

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

### 11. Architektur-Fitness-Tests (ArchUnit)

Wiederverwendbare Regeln in `EnterpriseArchitectureFitnessTest.java`:

1. **Schichtentrennung:** `api` → `application` → `domain` → `persistence` (keine Umkehrung)
2. **Keine zirkulären Paketabhängigkeiten**
3. **Keine Field Injection** (`@Autowired` auf Feldern verboten)
4. **Kein `System.out`/`System.err`** (strukturiertes Logging)
5. **JPA-Entities nicht in API-Schicht**
6. **JPA Collections: LAZY Fetching**
7. **Kafka-Consumer in Messaging-Package**
8. **Keine leeren Catch-Blöcke**

---

### 12. Execution-Flow (Schritt für Schritt)

```
1. Intake (n_intake)
   └─ Validiert Job-Descriptor, stuft Risiko ein
   └─ VALID → Slicer | REJECTED_POLICY → end_policy_rejected | MISSING_INPUT → end_awaiting_input

2. Spec-Slicer (n_slicer)
   └─ Zerlegt Spec in Increments (layer_focus, target_packages, depends_on)
   └─ SPEC_COMPLETE → Assets | SPEC_INCOMPLETE → end_awaiting_input

3. Asset Discovery (n_assets)
   └─ Findet wiederverwendbare Libraries, Starter, BOM-Versions
   └─ ANALYZED → Scaffold

4. Scaffolding (n_scaffold)
   └─ Rendert Projektgerüst (Maven, ArchUnit, Docker, CI)
   └─ SCAFFOLDED → OpenRewrite

5. OpenRewrite (n_rewrite)
   └─ Java 21, Jakarta, JUnit 5, etc.
   └─ APPLIED → Snapshot

6. Test Snapshot (n_snapshot)
   └─ SHA-256-Hashes über src/test/**
   └─ SNAPSHOT_CREATED → Contracts

7. Contract Design (n_contracts) [AGENT]
   └─ OpenAPI 3.1, Avro, Flyway, Transaction Boundary
   └─ CONTRACT_DEFINED → Risk Decision

8. Risk Decision (decision_contract_risk)
   └─ LOW/MEDIUM → Apply | HIGH → HITL

9. Apply Contracts (n_apply_contracts)
   └─ Patch anwenden (Pfad-Schutz)
   └─ PATCH_APPLIED → Contract Validate

10. Contract Validate (n_contract_validate)
    └─ Dry-Run-Validierung
    └─ VALID → Increment Dispatcher | INVALID (retries < 2) → Contracts

11. Increment Dispatcher (n_increment_dispatcher)
    └─ Verteilt Increments
    └─ DISPATCHED → Build Loop

12. Domain Build (n_build_loop) [AGENT, LOOP]
    └─ Implementiert Inkrement (max 36 Iterationen)
    └─ PATCH_READY → Apply Code | BLOCKED → end_non_retryable (⚠️ kein Recovery!)

13. Apply Code (n_apply_code)
    └─ Code-Patch anwenden
    └─ PATCH_APPLIED → Test Authoring

14. Test Authoring (n_tests) [SUBWORKFLOW]
    └─ Unit/Slice/Integration Tests
    └─ SUCCESS → Quality Eval

15. Quality Eval (n_quality) [AGENT]
    └─ Code-Review (Evaluator-Optimizer)
    └─ ACCEPTABLE → Fast Probe | NEEDS_REFACTORING (retries < 2) → Build Loop

16. Fast Probe (n_fast_probe)
    └─ Schnelltest (Compile + Unit)
    └─ PASS (not all done) → Increment Dispatcher | PASS (all done) → Verify

17. Verification (n_verify) [SUBWORKFLOW]
    └─ 6-Stufen-Kaskade
    └─ PASS → Risk | FAIL_HARD → end_non_retryable
    └─ FAIL_RECOVERABLE (Test/Smell) + Budget → Test Authoring
    └─ FAIL_RECOVERABLE (Code) + Budget → Build Loop
    └─ FAIL_RECOVERABLE + Budget exhausted → Escalation

18. Risk Classifier (n_risk)
    └─ Risiko einstufen
    └─ CLASSIFIED (no HITL) → PR Doc | CLASSIFIED (HITL) → HITL PR

19. HITL PR (n_hitl_pr)
    └─ Finale Freigabe
    └─ APPROVED → PR Doc

20. PR Documenter (n_pr_doc) [AGENT]
    └─ PR-Titel + Markdown-Body
    └─ PR_DOC_READY → Audit

21. Audit (n_audit)
    └─ Audit-Log + PR erstellen
    └─ PR_CREATED → Telemetry

22. Telemetry (n_telemetry)
    └─ Metriken sammeln
    └─ → end_success_with_changes
```

---

### 13. Subworkflows

#### 13.1 `sub_test_authoring` (SPECIFICATION-Modus)

```
agent_test_writer → node_patch_applier (Guarded) → Test-Smell-Check
```

- **Test Writer:** JUnit 5 + Testcontainers, N+1-Guard, Kafka-DLQ
- **Patch Applier:** Pfad-Schutz (`src/test/**`), Prüfung gegen `src/main/**`
- **Smell-Check:** Leere Tests, `@Disabled`, `Thread.sleep`, Query-Count

#### 13.2 `sub_verification_cascade` (6-Stufen)

```
Compile & ArchUnit → Unit-Tests → Integration/Testcontainers → JaCoCo → Static Analysis → Test-Integrity
```

Jede Stufe kann `FAIL_RECOVERABLE` oder `FAIL_HARD` zurückgeben.
Rücksprung-Ziele: Domain Builder oder Test Writer (je nach Stufe).

---

### 14. ContextAssembler & ExecutionPolicy

#### 14.1 ContextAssembler

- **Policy:** `FOCUSED` (nur relevante Daten, keine Duplikation)
- **ContextRefs:** Nodes können zusätzliche Daten aus vorherigen Nodes referenzieren
  (z. B. `n_contracts` braucht `n_slicer` + `n_assets` + `n_intake`)
- **Deduplication:** Identische Daten werden nicht doppelt injiziert

#### 14.2 ExecutionPolicy

- **max_total_workflow_iterations:** 8
- **max_wall_clock_seconds:** 2400 (40 Minuten)
- **max_total_tokens_per_run:** 450.000
- **max_total_cost_usd_per_run:** $15.00
- **max_tool_calls_per_run:** 120
- **Error-Fingerprint-Guard:** Bei ≥ 2 identischen Fehlern → Escalation
- **Ping-Pong-Guard:** Alternierende Fehler → Escalation

---

### 15. Konfiguration (qoc-config/)

```
qoc-config/
├── agents/                    # Agent-Definitionen (JSON)
│   ├── agent_contract_designer.json
│   ├── agent_domain_builder.json
│   ├── agent_test_writer.json
│   ├── agent_quality_evaluator.json
│   ├── agent_pr_documenter.json
│   ├── agent_gap_fixer.json
│   ├── build.json
│   └── plan.json
├── workflows/                 # Workflow-Definitionen (JSON)
│   ├── wf_greenfield_01_14.json  # Combined (30 Nodes)
│   ├── wf_greenfield.json         # Greenfield (ältere Version)
│   ├── wf_greenfield_01_intake.json
│   ├── ... (01-14 einzeln)
│   ├── sub_test_authoring.json
│   └── sub_verification_cascade.json
├── schemas/                   # JSON-Schemas
├── templates/                 # Scaffold-Templates
├── permissions/               # Permission-Defaults
├── guardrails/                # Guardrail-Regeln
├── registries/                # Node/Agent/Tool-Registries
├── context/                   # Kontext-Konfiguration
├── ops/                       # Operations
├── policies/                  # Policies
└── README.md
```

---

### 16. Blocker-Recovery (offen)

**Problem:** `BLOCKED` → `end_non_retryable` (kein Recovery)

**Geplant:** `agent_blocker_resolver` mit Blocker-Klassifikation:
- `SCOPE_TOO_BROAD` → Re-Scope (pure DOMAIN)
- `MISSING_DEPENDENCY` → HITL
- `UNRECOVERABLE` → Stop

**Guardrails:**
- `recovery_count >= 2` → HITL statt Re-Scope
- Wiederverwendung von `n_hitl_escalation`

**Betroffene Dateien:**
- `qoc-config/agents/agent_blocker_resolver.json` (neu)
- `qoc-config/workflows/wf_greenfield_01_14.json` (Node + Edges)
- `qoc-config/workflows/wf_greenfield_08_domain_build.json` (optional)

---

### 17. Test-Infrastruktur

| Test | Beschreibung | Status |
|---|---|---|
| `ScaffoldEndToEndTest` | Echtes Quarkus-Projekt scaffolden (7 Tests) | ✅ |
| `DeterministicFactoryNodeDispatcherTest` | Factory-Nodes | ✅ |
| `GateArchitectureAndQualityTest` | Architektur-Quality-Gates | ✅ |
| `GateCompileAndUnitTest` | Compile + Unit-Tests | ✅ |
| `GateContractCompatibilityTest` | Contract-Kompatibilität | ✅ |
| `GatePersistenceAndIntegrationTest` | Persistenz + Integration | ✅ |
| `GreenfieldWorkflowValidationTest` | Workflow-Validierung | Geplant |
| `GreenfieldIncrementStateTest` | Increment-State | Geplant |
| `PatchApplierGuardTest` | Patch-Applier-Guards | Geplant |

---

### 18. Referenzen

| Dokument | Inhalt |
|---|---|
| `docs/blocker-analysis.md` | Blocker-Analyse + Maßnahmen |
| `docs/blocker-recovery.md` | Ursprüngliche Blocker-Analyse |
| `docs/temp/todo.md` | TODO-Liste (Phasen 1-5) |
| `docs/temp/greenfield.md` | Greenfield-Spezifikation (Handoffs, Prompts) |
| `docs/temp/factory/katalog_der_deterministischen_workflow_nodes_und_funktionen.md` | Node-Katalog |
| `docs/temp/factory/phase_0_konsolidierte_master_spezifikation_offene_punkte_p0_vertr_ge.md` | Phase 0 Master-Spec |
| `docs/temp/factory/detaillierte_workflow_definitionen_hauptworkflows_subworkflows_subagents.md` | Detaillierte Workflows |
| `docs/temp/factory/json_schemas_f_r_workflow_envelope_und_node_bergabepunkte.md` | JSON-Schemas |
| `docs/temp/factory/best_practice_regeln_und_quality_gate_konfiguration_java_maven_jpa_kafka_quarkus_spring_boot.md` | Best Practices |
| `docs/temp/factory/inkrementelle_test_matrix_und_fixture_liste.md` | Test-Matrix |
| `docs/temp/project-log/execution-log.md` | Ausführungs-Log |
| `docs/engineering/Workflow-SDLC.md` | SDLC als Workflow-Graph |
| `docs/engineering/engineering/storage.md` | Speicher-Konfiguration |
| `docs/engineering/engineering/workflow.md` | Workflow-Engine-Doku |
| `docs/config/README.md` | Beispiel-Konfigurationen |
