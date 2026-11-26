# 06 — Agent-Definitionen: JSON-Format, Rollen, Tools, Guardrails

> **Status:** implementiert (14 Agent-Dateien) · `forbiddenActions`/`modelTier` nur Spec
> **Quelle der Wahrheit:** [`qoc-config/agents/`](../../../qoc-config/agents/)
> **Lesereihenfolge:** nach [05 Workflow-Übersicht](05-workflow-overview.md)
> **Abhängig:** [07 Handoffs](07-handoff-formats.md), [09 Error-Handling](09-error-handling.md)
> **Wird konsumiert von:** [12 Execution-Flow](12-execution-flow.md)

## 1. Zwei Agent-Welten (Kontext)

Die Factory-Agenten sind **QOC-Agenten** (`EngineConfig.AgentConfig`) und werden
beim Start über `WorkflowRecovery.importQocAgents()` in den **Unified Agent
Store** (`WorkflowDefinition.Agent`) importiert. Der Workflow referenziert sie
per `agentRef` (z. B. `agent_domain_builder`). Details zur Brücke:
[`../engineering/Two-Agent-Systems.md`](../engineering/Two-Agent-Systems.md).

Praktische Konsequenz für diese Datei: **Das JSON in `qoc-config/agents/` ist
das QOC-Format**, nicht das `WorkflowDefinition.Agent`-Record. Beide werden
über `QocAgentConverter` abgeglichen.

## 2. Vollständiges Feld-Inventar (Ist-Stand)

Alle 14 Dateien zusammen verwenden genau diese Schlüssel:

```jsonc
{
  "id":            "agent_contract_designer",  // kanonische ID (Pflicht)
  "name":          "agent_contract_designer",  // Anzeigename
  "version":       "1.0.0",
  "category":      "factory",
  "model":         "",            // leer = Engine-Default (engine.model.id)
  "temperature":   0.1,
  "maxTokens":     32000,
  "topP":          1.0,
  "maxTurns":      40,
  "maxCost":       1.0,           // USD-Budget pro Lauf (optional)
  "maxSteps":      0,             // optional; 0 = unbegrenzt/Default
  "mode":          "all",         // Tool-Modus (all | read-only | ...)
  "active":        true,
  "hidden":        false,
  "requiresHITL":  false,
  "rolesAllowed":  ["*"],         // RBAC; "*" = alle
  "ownerId":       "factory",
  "tools":         ["read"],
  "mcpServers":    [],            // optional; leer = keine
  "permissions":   [],            // Liste von Rule-Objekten (optional)
  "guardrailsInput":  [],
  "guardrailsOutput": [],
  "hooks":         [],
  "skills":        [],
  "dataPolicyRules": "",
  "jsonOutput":    true,
  "responseSchema": { ... },      // JSON Schema (Draft 2020-12)
  "systemPrompt":  "...",         // vollständiger Prompt (kein externer Ref)
  "system":        "..."          // optionales Alias-Feld (EngineConfig)
}
```

### 2.1 Was **nicht** existiert (Spec-only)

| Feld | Vorkommen | Konsequenz |
|---|---|---|
| `forbiddenActions` | nur in `docs/temp/factory/*` | Wird **nicht** validiert. Einschränkung erfolgt über `tools`-Allowlist + Systemprompt + deterministischen `node_patch_applier`. |
| `modelTier` | nur in Design-Specs | Es gibt keine Tier-Auflösung im Code. `model:""` → Engine-Default. |
| `systemPromptRef` | Design-Spec | Prompts liegen **inline** in `systemPrompt`. |
| `maxIterations` (Agent) | Design-Spec | Nur Node-seitig (`data.maxIterations`), nicht agent-seitig. |

> **Best Practice für neue Agenten:** keine `forbiddenActions` erfinden.
> Stattdessen (a) Tool-Allowlist klein halten, (b) Verbote im `systemPrompt`
> als „RULES & INVARIANTS" formulieren, (c) Output über `responseSchema`
> versiegeln, (d) schreibende Wirkung ausschließlich über geprüfte
> Deterministik-Nodes zulassen.

## 3. Agenten-Katalog

### 3.1 Im Combined-Workflow verwendet

| Agent | Node | turns | tokens | temp | jsonOutput | Tools | Zweck |
|---|---|---|---|---|---|---|---|
| `agent_contract_designer` | `n_contracts` (max 3) | 40 | 32 000 | 0.1 | ✅ | `read` | OpenAPI/Avro/Flyway/Transaction-Plan |
| `agent_domain_builder` | `n_build_loop` (max 36) | 60 | 64 000 | 0.1 | ✅ | `read, grep, glob` | Inkrement-Diff erzeugen |
| `agent_quality_evaluator` | `n_quality` (max 2) | 30 | 16 000 | 0.0 | ✅ | `read, grep, glob` | Review (read-only) |
| `agent_test_writer` | `sub_test_authoring` | 50 | 32 000 | 0.1 | ✅ | `read, grep, glob` | Test-Diff erzeugen |
| `agent_pr_documenter` | `n_pr_doc` (max 1) | 15 | 8 000 | 0.2 | ✅ | — | PR-Beschreibung |

### 3.2 Weitere Agenten (Standalone / andere Workflows)

| Agent | jsonOutput | Tools | Zweck |
|---|---|---|---|
| `agent_policy_intake_validator` | ✅ | — | Job-Descriptor validieren |
| `agent_spec_slicer` | ✅ | `read` | Spec in Inkremente schneiden |
| `agent_shared_asset_discovery` | ✅ | `read` | Shared Assets finden |
| `agent_gap_fixer` | ❌ | `read, write, edit, grep, glob, shell` | Compiler-/Test-Lücken schließen |
| `agent_recipe_synthesizer` | ❌ | `read, grep, glob, shell` | OpenRewrite-Rezepte |
| `agent_refactorer` | ❌ | `read, write, edit, grep, glob, shell` | Konsolidierung |
| `agent_feature_implementer` | ❌ | `read, write, edit, grep, glob, shell` | Feature-Implementierung |
| `build` / `plan` | ❌ | allow `*` | Baseline-Agenten der Engine |

> **Beobachtung (Audit):** Die schreibenden Agenten (`gap_fixer`,
> `refactorer`, `feature_implementer`) sind **nicht** im Combined-Workflow
> verdrahtet. Im Greenfield-Pfad schreibt ausschließlich der deterministische
> Patch-Applier. Das ist Absicht (Patch-Guard), sollte aber bei Erweiterungen
> beachtet werden — siehe [`../factory/analyse_der_agenten_konfigurationen.md`](../factory/analyse_der_agenten_konfigurationen.md).

## 4. Rollen im Detail

### 4.1 `agent_contract_designer`

**Rolle:** Verträge vor Code einfrieren. Kein Produktionscode.

**Harte Regeln (Systemprompt):**
1. REST-Pfade `/api/v1/...`, RFC-9457 `ProblemDetail`, Idempotency-Header.
2. Avro/Protobuf `BACKWARD_TRANSITIVE`; Pflichtfelder `eventId`, `occurredAt`,
   `aggregateId`, `schemaVersion`.
3. SQL nur additiv; `DROP`/`TRUNCATE` verboten.
4. Shared Assets wiederverwenden statt neu definieren.
5. Kein Java, keine Tests, keine Build-Dateien.
6. Breaking Change explizit markieren (`breaking_change=true`,
   `outcome="HIGH_RISK_CHANGE"`).
7. Outbox-Tabelle in V1, wenn asynchrone Events geplant sind.

**Output-Schema (Auszug):**

```json
{
  "type": "object",
  "additionalProperties": false,
  "required": ["outcome", "risk_tier", "contract_artifacts",
               "transaction_boundary_plan", "rationale"],
  "properties": {
    "outcome": { "enum": ["CONTRACT_DEFINED", "HIGH_RISK_CHANGE"] },
    "risk_tier": { "enum": ["LOW_RISK", "MEDIUM_RISK", "HIGH_RISK"] },
    "contract_artifacts": {
      "type": "array",
      "items": {
        "required": ["kind", "path", "change_type", "breaking_change"],
        "properties": {
          "kind": { "enum": ["OPENAPI", "PROTOBUF", "AVRO", "JSON_SCHEMA",
                             "DB_MIGRATION", "TRANSACTION_PLAN"] },
          "path": { "type": "string" },
          "change_type": { "enum": ["ADDED", "MODIFIED", "REMOVED", "UNCHANGED"] },
          "breaking_change": { "type": "boolean" }
        }
      }
    },
    "transaction_boundary_plan": {
      "required": ["write_operations", "read_operations",
                   "transactional_resources", "outbox_pattern", "idempotency"],
      "properties": {
        "outbox_pattern": { "type": "boolean" },
        "idempotency": { "type": "string" }
      }
    },
    "rationale": { "type": "string" }
  }
}
```

**Warum kein `write`-Tool?** Der Agent liefert nur `contract_artifacts`-Pfade
+ Inhalte im Structured Output; der deterministische `node_patch_applier`
(CONTRACT_BUNDLE) schreibt sie mit Pfad-Allowlist und Secret-Scan.

### 4.2 `agent_domain_builder`

**Rolle:** Genau ein Inkrement (`INCREMENT_ID`) implementieren.

**Invarianten:**
- `api` → `application` → `domain`; `api` darf `persistence`/`@Entity` **nie**
  direkt sehen.
- `@Transactional` nur in `application`; Domain Events via Outbox.
- Java 21: `record` für DTOs/Value Objects/Events.
- Constructor Injection; `jakarta.*` only; SLF4J/JBoss Logging (kein `System.out`).
- JPA: `FetchType.LAZY` auf `@OneToMany`/`@ManyToMany`, `JOIN FETCH`/`@EntityGraph`.
- Nur `target_packages` unter `src/main/**`; **nie** `pom.xml`,
  `contracts/**`, `db/migration/**`, `src/test/**`.

**Output:** `outcome ∈ {PATCH_READY, BLOCKED}`, `unified_diff`, `rationale`.

**Exploration-Guard (Prompt):**
> „Read pom.xml and the contract files referenced in the input ONCE … If a
> blocker is found … immediately call submit_result with outcome=BLOCKED and
> stop exploring."

**Output-Disziplin:**
> „You MUST call submit_result exactly once before finishing, even when
> blocked. A text-only summary without a submit_result call is a failure."

Das ist die direkte Antwort auf das beobachtete `BLOCKED`-Verhalten
([16 Blocker-Recovery](16-blocker-recovery.md)).

### 4.3 `agent_quality_evaluator`

**Rolle:** Unabhängiger Reviewer im Evaluator-Optimizer-Loop, strikt read-only.

| Dimension | Finding-Kategorie | Regel |
|---|---|---|
| Anti-Duplikation | `CLONE_DETECTED` | Kopierte Blöcke / Reimplementierung von Shared Assets |
| Einfachheit | `OVER_ENGINEERING`, `UNNECESSARY_ABSTRACTION` | Single-Impl-Interfaces, leere Wrapper |
| Fehlerbehandlung | `ERROR_MASKING` | leere `catch`, generische `RuntimeException` |
| Wartbarkeit | `LONG_STATEMENT`, `TEST_SMELL` | komplexe Methoden, fehlendes AAA |

**Entscheidungsregel:** `NEEDS_REFACTORING` nur mit konkretem `file` + `line`
+ `refactoring_hint`. Kosmetik ist kein Finding.

**Output:** `outcome ∈ {ACCEPTABLE, NEEDS_REFACTORING}`, `findings[]`,
`rationale`.

### 4.4 `agent_test_writer`

**Rolle:** Tests unter `src/test/java/**` (SPECIFICATION-Modus).

**Test-Pyramide:**
- Domain/Application: JUnit 5 + AssertJ, keine Container.
- API: `@WebMvcTest`/`@QuarkusTest`, Statuscodes, 400, 409, ProblemDetail.
- Persistenz/Messaging: Testcontainers (PostgreSQL/Kafka) + echte Flyway-Migration.

**Runtime-Guards:** N+1-Query-Guard (`QueryCountHolder`, max
`MAX_QUERIES_PER_OPERATION`), Kafka-Idempotenz/DLQ.

**Verbotene Smells:** leere Tests, Assertion-Roulette (> 4 Assertions),
`@Disabled`, `@Ignore`, `Thread.sleep` (statt Awaitility).

**Output:** `outcome ∈ {TESTS_READY, BLOCKED}`, `unified_diff`, `rationale`.

### 4.5 `agent_pr_documenter`

**Rolle:** PR-Text ausschließlich aus verifizierten Daten (Gate-Report,
Contracts, Inkrement-Zusammenfassung). Keine Erfindungen.

**Output:** `outcome = PR_DOC_READY`, `pr_documentation {title,
markdown_body, risk_summary?}`, `rationale`.

## 5. Modell-Auswahl (Ist)

Es gibt **keine** Tier-Auflösung im Code. Praktisch gilt:

| Feld | Wirkung |
|---|---|
| `model: ""` | Engine-Default (`engine.model.id`, z. B. `gpt-4o-mini`) |
| `model: "..."` | explizites Modell für diesen Agenten |
| `temperature` | 0.0 für Reviewer/Validator, 0.1 für Code-Generierung, 0.2 für Doku |
| `maxTokens` | 8k (Doku) … 64k (Domain Builder) |
| `maxTurns` | 2 (Intake-Validator) … 60 (Domain Builder) |
| `maxCost` | USD-Obergrenze, sofern der Runner sie durchsetzt |

**Design-Empfehlung (Spec):** Tiers als Registry-Metadaten einführen, nicht
als Agent-Feld — dann bleibt das Agenten-JSON portabel. Siehe
`docs/temp/factory/phase_0_*.md` (Tier-Tabelle) als Zielbild.

## 6. Tools & Berechtigungen

### 6.1 Tool-Allowlist

`tools` ist eine **Allowlist** (leer = keine Tools). Die schreibenden Agenten
haben `write`/`edit`/`shell`; die Factory-JSON-Agenten bewusst nur Lesetools.
Der eigentliche Schreibpfad ist:

```
agent (read-only) → unified_diff → node_patch_applier → Workspace
```

### 6.2 Permission-Rules

`permissions` ist eine Liste von Rule-Objekten (`action`, `resource`,
`effect`). Defaults liegen in `qoc-config/permissions/defaults.yaml`
(`least-privilege`). Im Zweifel: `"permissions": []` bedeutet
„Engine-Default", nicht „alles erlaubt".

### 6.3 RBAC

`rolesAllowed` wird beim Import in den Unified Store übernommen und vom
`DefaultNodeDispatcher.agentAllowed()` geprüft:

- `["*"]` → alle
- leer → nur Owner + Admin
- Admin → immer

### 6.4 Guardrails

`guardrailsInput`/`guardrailsOutput` referenzieren Regeln aus
`qoc-config/guardrails/guardrails.yaml` (PII-Redaktion, Secret-Scan). Der
globale Guardrail-Lauf ist unabhängig von `tools`.

## 7. Prompt-Konventionen (Best Practices aus den 14 Dateien)

1. **Rollenkopf** in Backticks: „You are the \`agent_x\` of a hybrid Java
   Enterprise Software Factory."
2. **RULES & INVARIANTS** nummeriert, jeder Punkt prüfbar.
3. **Keine Schwellenwerte duplizieren** — sie gehören in
   `factory-policy.yaml`/`execution_policy.yaml` und werden über
   `{{PLACEHOLDER}}` injiziert (Zielbild; aktuell teils hartkodiert).
4. **OUTPUT FORMAT** mit exaktem Schema und `submit_result`-Pflicht.
5. **EXPLORATION GUARD** gegen Token-Verbrennung (nur Domain Builder).
6. **MANDATORY OUTPUT** gegen stille Fehlschläge ohne Ergebnis.
7. Sprachlich konsistent Englisch (Prompts) / Deutsch (Doku).

## 8. Checkliste für neue Agenten

- [ ] `id` = Dateiname ohne `.json`, Präfix `agent_`.
- [ ] `rolesAllowed` gesetzt (Default `["*"]` nur für Factory-Pool).
- [ ] `tools` minimal; Schreiben nur wenn kein Patch-Applier dazwischen liegt.
- [ ] `jsonOutput: true` + `responseSchema` mit `additionalProperties: false`.
- [ ] `responseSchema.required` deckt alle vom Workflow konsumierten Felder ab.
- [ ] Enum-Werte exakt wie in den Edge-Conditions ([05](05-workflow-overview.md)).
- [ ] `maxTurns`/`maxTokens`/`maxCost` gesetzt.
- [ ] Prompt enthält OUTPUT FORMAT + MANDATORY OUTPUT.
- [ ] `ownerId: "factory"`.
- [ ] Test: `AgentJsonSchemaTest`/Round-trip über `AgentStoreResource`.

## 9. Bekannte Abweichungen

| Punkt | Ist | Ziel |
|---|---|---|
| `modelTier` | fehlt | Registry-Metadaten |
| `forbiddenActions` | fehlt | optional als Guardrail-Regeln |
| `systemPromptRef` | fehlt (inline) | externe Prompt-Dateien für Versionierung |
| `maxCost` | nur teilweise durchgesetzt | BudgetGuard pro Agent |
| Schreibende Agenten | nicht im Combined-Workflow | bewusst; bei Bedarf eigener Pfad |
