# 04 — Factory & Begriffe: Einordnung, Namenssystem, Workflow-Familien

> **Status:** implementiert (Greenfield-Kombi) · Migration/Brownfield als Draft
> **Quelle der Wahrheit:**
> [`qoc-config/workflows/`](../../../qoc-config/workflows/),
> [`qoc-config/registries/`](../../../qoc-config/registries/),
> [`docs/factory/`](../factory/),
> [`docs/temp/factory/phase_0_*`](../temp/factory/phase_0_konsolidierte_master_spezifikation_offene_punkte_p0_vertr_ge.md)
> **Lesereihenfolge:** nach [03 Workflow Engine](03-workflow-engine.md)
> **Abhängig:** [01](01-architecture.md), [02](02-session-engine.md), [03](03-workflow-engine.md)
> **Führt zu:** [05 Workflow-Übersicht](05-workflow-overview.md)

## 1. Was ist die „Software Factory"?

Die Factory ist **kein eigenes Produkt**, sondern ein **Regelwerk + Workflow-
Familie** auf QOC:

> Ein Auftrag (Job-Descriptor) wird in einem deterministischen Graphen durch
> Intake, Analyse, Scaffolding, Contracts, inkrementelle Implementierung,
> Tests, 6-Stufen-Verifikation und Delivery geführt. LLMs arbeiten nur in
> Agenten-Nodes; Routing, Gates und Budgets sind deterministisch.

### 1.1 Abgrenzung

| | QOC Engine | Factory |
|---|---|---|
| Rolle | Plattform | Anwendungsfall |
| Artefakt | Sessions, Tools, Graphen | `wf_*`, `sub_*`, `node_*`, `agent_*` |
| Konfiguration | `application.properties`, `settings.json` | `qoc-config/` |
| LLM | überall möglich | **nur** in `agent`-Nodes |
| Persistenz | Journal, Snapshots | Workflow-Definitionen + Run-Journal |

## 2. Namenssystem (verbindlich)

| Präfix | Kategorie | Bedeutung | Beispiele |
|---|---|---|---|
| `wf_` | Hauptworkflow | eigenständig auslösbar | `wf_greenfield`, `wf_migration`, `wf_brownfield_extension` |
| `sub_` | Subworkflow | wiederverwendbarer Teilablauf | `sub_test_authoring`, `sub_verification_cascade` |
| `node_` | Deterministischer Node | fester Input/Output/Exit-Code | `node_patch_applier`, `node_gate_compile_and_unit` |
| `agent_` | Subagent | LLM-Worker mit Tools/Budget | `agent_domain_builder` |
| `fn_` / `mcp.` | Funktion/Tool | atomare Operation | `fn_query_lst_symbol` |

**Regeln:**

1. Jede ID existiert in einer Registry
   (`workflow_registry.yaml`, `node_registry.yaml`, `agent_registry.yaml`,
   `tool_registry.yaml`, `artifact_registry.yaml`).
2. Kurzformen sind **Aliases** und werden auf die kanonische ID aufgelöst.
3. Nicht registrierte IDs lehnt die Engine beim Laden ab (Graph-Compiler).

## 3. Globale Statuswerte

Alle Nodes/Subworkflows/Agenten mappen auf **11** `GlobalStatus`-Werte
(`SUCCESS`, `SUCCESS_WITH_CHANGES`, `SUCCESS_NO_CHANGES`, `RETRYABLE_FAILURE`,
`NON_RETRYABLE_FAILURE`, `POLICY_REJECTED`, `AWAITING_APPROVAL`,
`AWAITING_INPUT`, `BUDGET_EXCEEDED`, `TIMEOUT`, `CANCELLED`).

Details: [09 Error-Handling](09-error-handling.md).

## 4. Fehlercodes

**11** kanonische `ERR_*`-Codes (`ERR_REWARD_HACKING`, `ERR_CIRCULAR_DEPS`,
`ERR_COMPILE_API`, `ERR_TEST_ASSERTION`, `ERR_N_PLUS_ONE_QUERY`,
`ERR_SCHEMA_CONFLICT`, `ERR_CONTRACT_BREAK`, `ERR_ARCHUNIT_VIOLATION`,
`ERR_SMELL_OR_CLONE`, `ERR_CVE_CRITICAL`, `ERR_POLICY_VIOLATION`).

Spiegel: `qoc-config/policies/error_catalog.yaml`.

## 5. Workflow-Familien

### 5.1 `wf_greenfield` — Neuentwicklung

| Datei | Nodes | Edges | Status |
|---|---|---|---|
| `wf_greenfield.json` | 16 | 19 | draft |
| `wf_greenfield_01_14.json` | **30** | **51** | draft |
| `wf_greenfield_01…14_*.json` | je 2–8 | je 1–7 | draft |

**Zweck:** Service von Spec bis PR.
**Einstieg:** `validated_job_descriptor`.
**Ausstieg:** `end_success_with_changes` / `end_policy_rejected` /
`end_awaiting_input` / `end_non_retryable`.

Details: [05](05-workflow-overview.md), [12](12-execution-flow.md).

### 5.2 `wf_migration` — Modernisierung

| Kennzahl | Wert |
|---|---|
| Nodes | 18 |
| Edges | 23 |
| Status | draft |

**Zweck:** Java/Spring/Jakarta/JUnit-Migration nach „Recipes first, AI second".
**Kernidee:** OpenRewrite deterministisch, Agenten nur für Lücken.

### 5.3 `wf_brownfield_extension` — Erweiterung

| Kennzahl | Wert |
|---|---|
| Nodes | 15 |
| Edges | 19 |
| Status | draft |

**Zweck:** Feature in bestehendem Modul, mit Contract-First und
Evaluator-Optimizer.

### 5.4 Subworkflows

| ID | Zweck | Details |
|---|---|---|
| `sub_test_authoring` | Tests erzeugen/prüfen | [13](13-subworkflows.md) |
| `sub_verification_cascade` | 6-Stufen-Gate | [10](10-quality-gates.md), [13](13-subworkflows.md) |

### 5.5 Weitere Workflows

`wf_migration`, `wf_brownfield_extension` (Draft), Test-Workflows
(`test_decision_node`, `test_hitl_node`), `wf_agent_config_roundtrip`.

## 6. Die drei Steuerungsebenen

```
1. Graph        Nodes + Edges + Conditions      (deterministisch)
2. Policy       factory-policy, execution_policy, error_catalog
3. Agent        Prompt + Tools + responseSchema  (probabilistisch)
```

**Regel:** Ebene 3 darf Ebene 1/2 **nicht** überschreiben. Agenten liefern
Vorschläge (Diffs, Pläne); die Engine entscheidet.

## 7. Was ist implementiert, was Spec?

### 7.1 Implementiert

| Baustein | Nachweis |
|---|---|
| 30/51-Greenfield-Graph | `wf_greenfield_01_14.json` |
| 12 Agenten | `qoc-config/agents/` |
| 15 deterministische Nodes + 6 Gates | `factory/**` |
| Status-/Fehlermodell | `GlobalStatus`, `ErrorCode` |
| Budget/Fingerprint-Guard | `BudgetGuard`, `WorkflowPolicyGate` |
| 2 Subworkflows | `workflows/sub_*.json` |
| Registries/Policies | `qoc-config/` |
| Tests | 62 Klassen, 384 Tests ([17](17-test-infrastructure.md)) |

### 7.2 Spec-only / offen

| Baustein | Status |
|---|---|
| `agent_blocker_resolver` | geplant ([16](16-blocker-recovery.md)) |
| `fn_*`-Tools (LST, Callgraph) | spezifiziert, nicht implementiert |
| Echte OpenRewrite-Ausführung | Stub |
| Boolesche Conditions | fehlen ([09](09-error-handling.md)) |
| 14 Handoff-Schemas als Dateien | 2 vorhanden ([07](07-handoff-formats.md)) |
| Coverage als eigene Gate-Stufe | fehlt ([10](10-quality-gates.md)) |
| 8 ArchUnit-Regeln im Scaffold | 1 vorhanden ([11](11-archunit-rules.md)) |

## 8. Typischer Auftrag (Job-Descriptor)

```json
{
  "job_id": "wf_greenfield.demo-001",
  "workflow_type": "GREENFIELD",
  "target_repo": "https://git.example.com/platform/payment-authorization-service",
  "target_branch": "main",
  "build_tool": "MAVEN",
  "target_java_version": 21,
  "runtime_stack": "SPRING_BOOT",
  "architecture_template_id": "tpl-spring-boot-hexagonal-kafka-pg-v2",
  "service_spec_ref": "docs/specs/payment-authorization-service.md",
  "db_engine_profile": "POSTGRESQL_16",
  "allow_existing_test_modification": false,
  "scope": {
    "target_modules": ["payment-authorization-service"],
    "affected_bounded_context": "payments",
    "feature_spec_ref": null,
    "service_spec_ref": "docs/specs/payment-authorization-service.md",
    "cve_ids": []
  }
}
```

`workflow_type`-Enum: `MIGRATION`, `BROWNFIELD_EXTENSION`, `GREENFIELD`,
`CVE_REMEDIATION`, `REFACTORING_HEALTH`, `GOLDEN_PATH_STANDARDIZATION`,
`STRANGLER_DECOUPLING`, `TEST_COVERAGE_BOOST`.

## 9. Risikoklassen

| Klasse | Bedeutung | Freigabe |
|---|---|---|
| `LOW_RISK` | additiv, keine Contracts/DB | auto/team |
| `MEDIUM_RISK` | neue Contracts, DB-Migration | team-developer |
| `HIGH_RISK` | DB-Migration, Security, Breaking Contract | senior + architect |

Trigger: `src/main/resources/db/migration/**`, `**/security/**`,
`CONTRACT_SCHEMA_MODIFIED`, `KAFKA_TOPIC_CONFIG_MODIFIED`.

## 10. Qualitätsversprechen

1. **Kein Reward Hacking** — Test-Integrität zuerst.
2. **Keine ungeprüften Contracts** — Dry-Run vor Code.
3. **Keine ungetesteten Inkremente** — 6-Stufen-Gate.
4. **Keine Secrets** — Secret-Scan in Patch und Gate.
5. **Keine unkontrollierten Kosten** — Budgets + Fingerprint-Guard.
6. **Jede Entscheidung nachvollziehbar** — Events, Audit, PR-Doku.

## 11. Lesepfad

```
01 Architektur
  → 02 Session Engine
    → 03 Workflow Engine
      → 04 Factory & Begriffe   (diese Datei)
        → 09 Error-Handling
          → 05 Workflow-Übersicht
            → 08 Deterministische Nodes
              → 07 Handoffs
                → 06 Agents
                  → 10 Gates → 11 ArchUnit
                    → 13 Subworkflows
                      → 14 Context & Policy
                        → 12 Execution-Flow
                          → 15 Konfiguration
                            → 16 Blocker-Recovery
                              → 17 Tests
```

## 12. Weiterlesen

- [`../factory.md`](../factory.md) — Gesamtdokument
- [`../factory/`](../factory/) — P0–P6-Design
- [`../temp/factory/`](../temp/factory/) — Master-Spec und Node-Katalog
- [`../temp/greenfield.md`](../temp/greenfield.md) — Greenfield-Detail-Spec
