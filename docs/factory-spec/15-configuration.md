# 15 — Konfiguration: `qoc-config/` und Fallback-Kette

> **Status:** implementiert (`FactoryData`, Registries, Policies)
> **Quelle der Wahrheit:**
> [`qoc-config/`](../../../qoc-config/),
> [`config/FactoryData.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/config/FactoryData.java),
> [`../factory/external-directory-spec.md`](../factory/external-directory-spec.md),
> [`../factory/externalization-audit.md`](../factory/externalization-audit.md)
> **Lesereihenfolge:** nach [12](12-execution-flow.md)
> **Abhängig:** alle vorherigen (die Dateien beschreiben die Inhalte)

## 1. Prinzip

> **Code kennt Defaults. Externe Dateien überschreiben sie. Nichts ist Pflicht.**

`qoc-config/` ist das **externe Datenverzeichnis** der Factory. Es enthält
Registries, Policies, Schemas, Agenten, Workflows, Templates, Guardrails,
Permissions und Runbooks. Fehlt eine Datei, greift die nächste Stufe der Kette.

## 2. Ablageort (Ist-Stand, wichtig)

```
2oc/
├── qoc/                     # Git-Repo (Engine, Runner, UI)
│   └── qoc-config -> ../qoc-config     # Symlink
└── qoc-config/              # eigenes Git-Repo (Konfiguration)
    └── .git/
```

**Konsequenzen:**

- `qoc-config/` ist ein **separates Repository**. Änderungen dort werden
  separat committet.
- Der Symlink `qoc/qoc-config` macht die Dateien für lokale Läufe sichtbar.
- `qoc-config.bak/` existiert als Sicherung (in `.gitignore`).
- `factory-data/` ist der historische Name; `engine.factory.data-dir` kann auf
  beide zeigen.

## 3. Fallback-Kette (pro Artefakt)

`FactoryData.open(kind, fileName, classpathResource, explicitPaths)`:

```
1. Expliziter Pfad        engine.<typ>.path / ENGINE_<TYP>_PATH
2. Externes Verzeichnis    $ENGINE_FACTORY_DATA_DIR/<kind>/<datei>
                           (Default: ./factory-data, praktisch ./qoc-config)
3. Classpath               /policy/…, /registry/…, /schemas/…
4. Eingebaute Defaults     z. B. ExecutionPolicy.defaults()
```

**Kein Artefakt ist Pflicht.** Fehlt alles, läuft die Engine mit Defaults.
Unlesbarer Inhalt ist dagegen ein Fehler (kein stilles Ignorieren).

### 3.1 Konfigurationsschlüssel

| Schlüssel | Env | Default | Bedeutung |
|---|---|---|---|
| `engine.factory.data-dir` | `ENGINE_FACTORY_DATA_DIR` | `./factory-data` | Wurzelverzeichnis |
| `engine.policy.execution.path` | `ENGINE_POLICY_EXECUTION_PATH` | – | Explizite Execution-Policy |
| `engine.policy.factory.path` | `ENGINE_POLICY_FACTORY_PATH` | – | Explizite Factory-Policy |
| `engine.registry.node.path` | `ENGINE_REGISTRY_NODE_PATH` | – | Explizite Node-Registry |
| `engine.scaffold.templates-dir` | `ENGINE_SCAFFOLD_TEMPLATES_DIR` | – | Scaffold-Templates |
| `engine.workspace` | `ENGINE_WORKSPACE` | `.` | Ziel-Workspace |
| `engine.storage` | `ENGINE_STORAGE` | `postgres` | memory/file/sqlite/postgres |

> **Property vs. Env:** `FactoryData.read()` liest zuerst System-Property,
> dann Env. Quarkus mappt `ENGINE_*` auf `engine.*` (Bridge in
> `Engine`/`GenerateConfig`).

## 4. Verzeichnis-Layout

```
qoc-config/
├── README.md                  # Kurzdoku + Ladereihenfolge
├── .gitignore
├── agents/                    # Agent-Profile (JSON)
│   ├── agent_contract_designer.json
│   ├── agent_domain_builder.json
│   ├── agent_quality_evaluator.json
│   ├── agent_test_writer.json
│   ├── agent_pr_documenter.json
│   ├── agent_policy_intake_validator.json
│   ├── agent_spec_slicer.json
│   ├── agent_shared_asset_discovery.json
│   ├── agent_gap_fixer.json
│   ├── agent_recipe_synthesizer.json
│   ├── agent_refactorer.json
│   ├── agent_feature_implementer.json
│   ├── build.json
│   └── plan.json
├── workflows/                 # Workflow-Definitionen (neu)
│   ├── wf_greenfield.json
│   ├── wf_migration.json
│   ├── wf_brownfield_extension.json
│   ├── sub_test_authoring.json
│   └── sub_verification_cascade.json
├── *.json                     # Legacy: Step-Workflows + Combined (Root)
│   ├── wf_greenfield_01_14.json     # Combined (31/54) — AKTIV
│   ├── wf_greenfield_01…14_*.json   # Einzelschritte
│   ├── sub_test_authoring.json      # Duplikat von workflows/
│   └── sub_verification_cascade.json# Duplikat von workflows/
├── registries/
│   ├── node_registry.yaml
│   ├── workflow_registry.yaml
│   ├── agent_registry.yaml
│   ├── tool_registry.yaml
│   └── artifact_registry.yaml
├── policies/
│   ├── execution_policy.yaml
│   ├── factory-policy.yaml
│   └── error_catalog.yaml
├── schemas/
│   ├── workflow-envelope.schema.json
│   └── subagent-execution-handoff.llm-subset.json
├── context/
│   └── context-assembly.yaml
├── templates/
│   ├── maven-pom.mustache
│   └── spring-boot-service/
│       ├── pom.xml.tmpl
│       ├── README.md.tmpl
│       └── src/…/*.tmpl
├── guardrails/
│   └── guardrails.yaml
├── permissions/
│   └── defaults.yaml
└── ops/
    ├── runbook-budget-exceeded.md
    └── runbook-failed-gate.md
```

> ⚠️ **Duplikate:** `sub_test_authoring.json` und `sub_verification_cascade.json`
> existieren **sowohl** im Root **als auch** in `workflows/`. Die Inhalte sind
> aktuell identisch. Perspektivisch: nur `workflows/` behalten.

## 5. Registries

### 5.1 `node_registry.yaml`

- Kanonische IDs (`node_*`) + `type`, `displayName`, `description`,
  `allowedStatuses`.
- `aliases:` Kurzform → kanonisch (z. B. `patch_applier: node_patch_applier`).
- Wird von `NodeRegistryLoader` in `GraphCompiler.useNodeRegistry(...)`
  installiert. Danach sind Built-ins **plus** Registry-IDs/Aliases gültig.

### 5.2 `workflow_registry.yaml`

Main: `wf_migration`, `wf_brownfield_extension`, `wf_greenfield`;
Sub: `sub_verification_cascade`, `sub_test_authoring`; Aliases.

### 5.3 `agent_registry.yaml`

9 kanonische Agenten + Aliases. **Achtung:** Die Registry listet
`agent_feature_implementer`, aber nicht `agent_policy_intake_validator`,
`agent_spec_slicer`, `agent_shared_asset_discovery` — die Dateien existieren,
die Registry ist unvollständig.

### 5.4 `tool_registry.yaml`

`fn_*`-Funktionen (LST, Callers, Similar Methods, Spring Beans, JPA Graph,
Dependency Tree, Targeted Test, OpenRewrite Recipe, Compiler Log, Churn,
Budget Guard). Die meisten sind **spezifiziert, aber nicht als
MCP-Tools implementiert**.

### 5.5 `artifact_registry.yaml`

Artefakt-Kinds (`LST`, `JSON`, …) inkl. Beschreibung.

## 6. Policies

| Datei | Zweck | Gelesen von |
|---|---|---|
| `execution_policy.yaml` | Limits, Retry, Backoff | `ExecutionPolicyLoader` |
| `factory-policy.yaml` | Quality Gates, Risiko | `FactoryPolicy` |
| `error_catalog.yaml` | 11 Fehlercodes | Doku/Mapping; Code hat `ErrorCode` |

Details: [09](09-error-handling.md), [10](10-quality-gates.md).

## 7. Schemas

| Datei | Zweck |
|---|---|
| `workflow-envelope.schema.json` | Basis-Envelope + State |
| `subagent-execution-handoff.llm-subset.json` | LLM-Ausgabeschema |

Weitere Schemas (Patch, Risk, Audit, Telemetry, Verification) existieren nur in
`docs/factory/json_schemas.md` (Spec) — siehe [07](07-handoff-formats.md) §9.

## 8. Templates

- `maven-pom.mustache` — Basis-POM.
- `spring-boot-service/` — vollständiges Service-Gerüst:
  - `pom.xml.tmpl`
  - `src/main/java/{{basePackagePath}}/Application.java.tmpl`
  - `src/main/java/{{basePackagePath}}/health/HealthController.java.tmpl`
  - `src/test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl`
  - `README.md.tmpl`

Platzhalter: `{{{basePackage}}}`, `{{{basePackagePath}}}`, `{{{serviceName}}}`,
`{{{javaVersion}}}`, `{{{springBootVersion}}}`.

**Lücke:** ArchUnit-Template enthält nur 1 von 8 Regeln
([11](11-archunit-rules.md) §5).

## 9. Guardrails & Permissions

### 9.1 `guardrails/guardrails.yaml`

```yaml
input:
  - name: pii-redaction
    type: regex
    patterns: ["…email…", "…phone…", "…ssn…"]
    action: redact
    replacement: "[REDACTED]"
  - name: secret-scan
    type: regex
    patterns: ["(?i)(api[_-]?key|password|secret|token|credential)\\s*[=:]…"]
    action: redact
    replacement: "[REDACTED-SECRET]"
output:
  - name: pii-redaction
    ...
```

### 9.2 `permissions/defaults.yaml`

Named Rule-Sets:

```yaml
least-privilege:
  - { action: "*", resource: "*", effect: DENY }
  - { action: "read", resource: "*", effect: ALLOW }
  - { action: "external_directory", resource: "*", effect: DENY }
  - { action: "edit", resource: "*", effect: DENY }
  - { action: "write", resource: "*", effect: DENY }
  - { action: "patch", resource: "*", effect: DENY }
  - { action: "shell", resource: "*", effect: ASK }
  - { action: "read", resource: "*.env", effect: ASK }
  - { action: "read", resource: "*.env.*", effect: ASK }
```

**Regel:** DENY gewinnt; „nicht erwähnt" = DENY (least privilege).

## 10. Ops-Runbooks

| Datei | Wann |
|---|---|
| `runbook-budget-exceeded.md` | `ABORT_BUDGET` |
| `runbook-failed-gate.md` | `FAIL_HARD`/`FAIL_RECOVERABLE` |

## 11. Best Practices

| # | Praxis | Begründung |
|---|---|---|
| 1 | Ein SSOT-Verzeichnis (`qoc-config/`) | keine verstreuten Kopien |
| 2 | Policies versionieren | Audit, Reproduzierbarkeit |
| 3 | Keine Secrets in `qoc-config/` | Guardrails/Secret-Scan |
| 4 | Env überschreibt Datei (Quarkus-Standard) | 12-Factor |
| 5 | Fehlende Datei = Default, kaputte Datei = Fehler | vorhersagbar |
| 6 | Registries bei neuen IDs **und** Aliases pflegen | GraphCompiler-Validierung |
| 7 | Workflows nur unter `workflows/` | keine Duplikate |
| 8 | Nested Git-Repos bewusst behandeln | getrennte Commits |

## 12. Bekannte Abweichungen

| # | Punkt | Ist | Soll |
|---|---|---|---|
| 1 | Workflow-Duplikate | Root + `workflows/` | nur `workflows/` |
| 2 | `agent_registry.yaml` | 9 von 12 Agenten | vollständig |
| 3 | `tool_registry.yaml` | `fn_*` spezifiziert, nicht implementiert | MCP-Tools oder entfernen |
| 4 | Schemas | 2 Dateien | 14 Schemas |
| 5 | `context-assembly.yaml` | dokumentarisch | vom Code geladen |
| 6 | Nested `.git` in `qoc-config` | vorhanden | bewusst/entfernt |
| 7 | `qoc-config.bak/` | lokal | nicht versionieren |
| 8 | `factory-data` vs. `qoc-config` | zwei Namen | ein Name |
