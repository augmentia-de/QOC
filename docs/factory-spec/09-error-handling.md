# 09 — Error-Handling: Statusmodell, Fehlercodes, Budgets, Retries

> **Status:** implementiert (Enums, Guard, Fingerprint) · HITL-Routing teilweise
> **Quelle der Wahrheit:**
> [`model/GlobalStatus.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/GlobalStatus.java),
> [`model/ErrorCode.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/ErrorCode.java),
> [`model/ErrorFingerprint.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/model/ErrorFingerprint.java),
> [`policy/ExecutionPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/ExecutionPolicy.java),
> [`runner/WorkflowPolicyGate.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowPolicyGate.java),
> [`qoc-config/policies/`](../../../qoc-config/policies/)
> **Lesereihenfolge:** **zuerst** (Grundlage für 05, 07, 08, 12–14, 16)
> **Abhängig:** keine

## 1. Leitprinzip

> **Fail-Loud, Triage-First, Human-on-Ambiguity.**

1. **Fail-Loud:** Kein stilles Verschlucken. Jeder Fehler trägt Status,
   Code, Message und — wo möglich — Fingerprint.
2. **Triage-First:** Erst deterministisch klassifizieren, dann (nur falls
   nötig) ein LLM einbeziehen.
3. **Human-on-Ambiguity:** Uneindeutige Fälle gehen an einen Menschen
   (`AWAITING_APPROVAL`/`AWAITING_INPUT`), nicht in eine Rate-Schleife.

Quelle des Konzepts (ausführlich):
[`../factory/systemweites_fehlerhandling_blocker_recovery.md`](../factory/systemweites_fehlerhandling_blocker_recovery.md).

## 2. Das 4-Stufen-Eskalationsmodell

```
Stufe 1  Deterministischer Guard     Budget, Fingerprint, Ping-Pong   → sofortiger Abbruch/Stop
Stufe 2  Node-lokale Recovery        Retry mit Hinweis (gleicher Node) → 1–2 Versuche
Stufe 3  Agenten-Triage              agent_blocker_resolver / gap_fixer → Re-Scope oder HITL
Stufe 4  Human-in-the-Loop           HITL-Node (approve/reject)         → Fortsetzung oder Ende
```

**Ist-Stand:**

| Stufe | Implementiert? | Ort |
|---|---|---|
| 1 | ✅ | `WorkflowPolicyGate`, `BudgetGuard`, `ErrorFingerprint` |
| 2 | ✅ (Graph-Edges + Retry-Zähler) | `n_quality` → `n_build_loop` (max 2), `n_verify` → Rework |
| 3 | ❌ | geplant: `agent_blocker_resolver` ([16](16-blocker-recovery.md)) |
| 4 | ✅ (HITL-Nodes) | `n_hitl_contracts`, `n_hitl_pr`, `n_hitl_escalation` |

## 3. `GlobalStatus` — 11 kanonische Werte

Enum: `de.augmentia.qoc.workflowrunner.model.GlobalStatus`

| # | Status | Gruppe | Bedeutung | Erlaubte Folgeaktion |
|---|---|---|---|---|
| 1 | `SUCCESS` | Erfolg | Abgeschlossen ohne Änderung | nächster Schritt |
| 2 | `SUCCESS_WITH_CHANGES` | Erfolg | Abgeschlossen mit Änderungen | nächster Schritt / Verifikation |
| 3 | `SUCCESS_NO_CHANGES` | Erfolg | Nichts zu tun | nächster relevanter Schritt |
| 4 | `RETRYABLE_FAILURE` | Fehler | durch Nacharbeit behebbar | Retry gemäß Policy |
| 5 | `NON_RETRYABLE_FAILURE` | Fehler | struktureller Defekt / Reward Hacking | harter Abbruch + Alert |
| 6 | `POLICY_REJECTED` | Governance | Richtlinienverstoß | Abbruch / Compliance |
| 7 | `AWAITING_APPROVAL` | HITL | Freigabe erforderlich | Pause bis Entscheidung |
| 8 | `AWAITING_INPUT` | HITL | Kontext unvollständig | Pause + Rückfrage |
| 9 | `BUDGET_EXCEEDED` | Limit | Budget erreicht | kontrolliert beenden |
| 10 | `TIMEOUT` | Limit | Zeitlimit überschritten | Abbruch + Teilstand |
| 11 | `CANCELLED` | Steuerung | expliziter Abbruch | sauberes Ende + Audit |

### 3.1 Mapping auf `NodeResult`

`NodeResult` hat zwei Sichten, die synchron gehalten werden:

| `NodeResult.Status` | Default-`GlobalStatus` | Bedeutung |
|---|---|---|
| `COMPLETED` | `SUCCESS` | Node fertig |
| `PAUSED` | `AWAITING_APPROVAL` | HITL-Pause |
| `FAILED` | `RETRYABLE_FAILURE` | Node-Fehler |

Explizite Gates setzen `GlobalStatus` direkt (z. B. PATH_POLICY_VIOLATION →
`POLICY_REJECTED`).

## 4. `ErrorCode` — 11 kanonische Codes

Enum: `de.augmentia.qoc.workflowrunner.model.ErrorCode`

| Code | Status | Retry? | Ursache | Standard-Recovery |
|---|---|---|---|---|
| `ERR_REWARD_HACKING` | `NON_RETRYABLE_FAILURE` | ❌ | Test gelöscht/`@Disabled`/Excludes geändert | harter Abbruch, Branch verwerfen, Audit |
| `ERR_CIRCULAR_DEPS` | `NON_RETRYABLE_FAILURE` | ❌ | zirkuläre Modulabhängigkeiten | Abbruch + Architektur-Eskalation |
| `ERR_COMPILE_API` | `RETRYABLE_FAILURE` | ✅ | inkompatible API / fehlender Import | `agent_gap_fixer` mit Compiler-Log |
| `ERR_TEST_ASSERTION` | `RETRYABLE_FAILURE` | ✅ | fachlicher Test fehlgeschlagen | Diagnose an Subagent; ggf. `AWAITING_INPUT` |
| `ERR_N_PLUS_ONE_QUERY` | `RETRYABLE_FAILURE` | ✅ | zu viele SQL-Statements | JPA-Fetch/Query-Optimierung |
| `ERR_SCHEMA_CONFLICT` | `AWAITING_APPROVAL` | ❌ | inkonsistente Flyway/Liquibase-Änderung | Architekten-/DBA-Checkpoint |
| `ERR_CONTRACT_BREAK` | `RETRYABLE_FAILURE` | ✅ | unbeabsichtigter OpenAPI/Avro/Proto-Bruch | Kompatibilität wiederherstellen / Major-Pfad |
| `ERR_ARCHUNIT_VIOLATION` | `RETRYABLE_FAILURE` | ✅ | Schichtverletzung/Zyklus | Refactoring + erneuter Lauf |
| `ERR_SMELL_OR_CLONE` | `RETRYABLE_FAILURE` | ✅ | neue Klone ≥ 5 Zeilen oder Smell-Zuwachs | Konsolidierung |
| `ERR_CVE_CRITICAL` | `RETRYABLE_FAILURE` | ✅ | CVSS ≥ 7.0 | OpenRewrite/BOM-Update |
| `ERR_POLICY_VIOLATION` | `POLICY_REJECTED` | ❌ | verbotene Lizenz/Secret/gesperrter Pfad | sofortige Blockade |

**YAML-Spiegel:** `qoc-config/policies/error_catalog.yaml` (gleiche 11 Codes,
identische Semantik).

**Parsing:** `ErrorCode.fromString("compile_api")` normalisiert zu
`ERR_COMPILE_API`; unbekannt → `null` (kein Rate-Ergebnis).

## 5. `ErrorFingerprint` — Loop-Erkennung

```java
record ErrorFingerprint(String stageOrNode, ErrorCode errorCode, String normalizedMessage)
```

`normalize()` entfernt Zeilennummern (`:42:`, `line 42`) und kollabiert
Whitespace. Dadurch erkennt der Guard „denselben Fehler" auch bei wechselnden
Zeilennummern.

`key()` = `stageOrNode|ERROR_CODE|normalizedMessage`.

### 5.1 Guard-Verhalten (`WorkflowPolicyGate`)

| Zustand | Verdict | Wirkung |
|---|---|---|
| Budget überschritten | `ABORT_BUDGET` | Lauf stoppen |
| gleicher Fingerprint ≥ N (Default 2) in Folge | `ABORT_REPEATED_FAILURE` | Lauf stoppen, „ask for input" |
| sonst | `CONTINUE` | weiter |

State-Keys:

- `lastErrorFingerprint`
- `lastErrorFingerprintRepeats`

### 5.2 Beobachteter Fall (DB, 2026-11-24)

`n_apply_code` schlug 4× mit `PATCH_CONFLICT` fehl → Guard stoppte mit
`workflow-repeated-failure` („aborting to ask for input"). Das ist
**korrektes** Guard-Verhalten, aber die falsche Recovery (siehe [16](16-blocker-recovery.md)).

## 6. Bedingungs-Sprache (kritisch für Error-Routing)

`ConditionEvaluator` unterstützt **nur**:

| Syntax | Semantik |
|---|---|
| `state.<key> == 'x'` / `!=` | Workflow-State |
| `status == 'x'` | Alias für `lastStatus` |
| `<node>.output == 'x'` | Node-Output (String) |
| `<node>.output.<field> == 'x'` | Feld im Node-Output |
| `<` / `>` / `<=` / `>=` | numerischer oder lexikographischer Vergleich |
| `contains:`, `notcontains:`, `starts:`, `equals:`, `truthy:`, `falsy:` | Legacy-String |

**Nicht unterstützt:**

- `outcome == 'x'` (linke Seite nicht erkannt → Fallback `false`)
- `&&`, `||`, `!`, Klammern
- Zahlen-/Bool-Vergleiche außer String-Form

### 6.1 Warum das für Error-Handling zählt

Die Edges `e9b` (`outcome == 'BLOCKED'`), `e18`–`e18c` (kombiniert mit `&&`),
`e19a` (`status == 'CLASSIFIED' && !hitl_required`) werden **nicht wie
geschrieben ausgewertet**. Der Executor nimmt dann die **erste ausgehende
Edge** als Default. Effekt:

- `BLOCKED` → landet auf `n_apply_code` statt `end_non_retryable`.
- `FAIL_RECOVERABLE` → landet auf der ersten Edge (`n_risk`) statt Rework.
- `HIGH_RISK` → landet auf `n_pr_doc` statt `n_hitl_pr`.

**Das ist der wichtigste offene Fehler im Error-Routing.** Er wird in
[16](16-blocker-recovery.md) adressiert.

## 7. Budgets (`execution_policy.yaml`)

### 7.1 Global (Datei)

```yaml
global_limits:
  max_total_workflow_iterations: 100
  max_wall_clock_seconds: 2400
  max_total_tokens_per_run: 450000
  max_total_cost_usd_per_run: 15.00
  max_tool_calls_per_run: 120
  max_subagent_invocations_per_run: 18
```

### 7.2 Global (Code-Default)

`ExecutionPolicy.GlobalLimits.defaults()` = `(8, 2400, 450000, 15.0, 120, 18)`.

> ⚠️ **Diskrepanz:** YAML sagt 100 Iterationen, Code-Default 8. Wird die YAML
> geladen (`ExecutionPolicyLoader`), gilt 100; sonst 8.

### 7.3 Per Component (Datei)

```yaml
per_component_limits:
  wf_migration:            { max_fix_iterations: 3, max_recipe_synthesis_attempts: 2 }
  wf_brownfield_extension: { max_evaluator_optimizer_cycles: 2, max_gate_recovery_cycles: 2 }
  wf_greenfield:           { max_increments: 12, max_retries_per_increment: 2 }
  sub_test_authoring:      { max_test_refinement_cycles: 1 }
```

### 7.4 Retry & Backoff

```yaml
retry_and_backoff:
  default_backoff_seconds: 5
  backoff_multiplier: 2.0
  max_backoff_seconds: 60
  abort_on_identical_error_fingerprint_count: 2
  detect_agent_ping_pong: true
  ping_pong_window_steps: 4
  escalate_to_hitl_on_exhaustion: true
```

### 7.5 Live-Counter

`BudgetGuard` liest aus dem Workflow-State:

| Key | Bedeutung |
|---|---|
| `tokens_used` | verbrauchte Tokens |
| `cost_usd_used` | Kosten |
| `tool_calls_used` | Tool-Aufrufe |
| `subagent_invocations_used` | Subagent-Aufrufe |
| `startedAtMillis` | Startzeit für Wall-Clock |

Fehlen die Keys, greifen nur Iterations-/Zeitlimits.

## 8. Retry-Matrizen (Soll)

### 8.1 Quality-Loop

| Ereignis | Ziel | Max |
|---|---|---|
| `NEEDS_REFACTORING` | `n_build_loop` | 2 (`retries < 2`) |
| `NEEDS_REFACTORING` danach | `decision_escalation` | — |
| `FAIL` (Fast Probe) | `n_build_loop` | 2 |
| `FAIL` danach | `decision_escalation` | — |

### 8.2 Verification-Loop

| `gate_status` / `failed_stage` | Ziel | Bedingung |
|---|---|---|
| `PASS` | `n_risk` | — |
| `FAIL_HARD` | `end_non_retryable` | — |
| `FAIL_RECOVERABLE` + `TEST_SMELL`/`COVERAGE` | `n_tests` | `budget_ok && fp<2 && !ping_pong` |
| `FAIL_RECOVERABLE` + andere | `n_build_loop` | dito |
| `FAIL_RECOVERABLE` + erschöpft | `decision_escalation` | — |

### 8.3 Contract-Loop

| Ereignis | Ziel | Max |
|---|---|---|
| `INVALID` | `n_contracts` | 2 (`contract_retries < 2`) |
| `INVALID` danach | `end_non_retryable` | — |

### 8.4 Escalation

| Bedingung | Ziel |
|---|---|
| `budget_ok && fp<2` | `n_build_loop` |
| `!budget_ok && fp>=2` | `n_hitl_escalation` |
| sonst | `end_non_retryable` |

## 9. Runbooks (Ops)

| Runbook | Inhalt |
|---|---|
| [`qoc-config/ops/runbook-budget-exceeded.md`](../../../qoc-config/ops/runbook-budget-exceeded.md) | Budget überschritten: Diagnose, Reset, Grenzen |
| [`qoc-config/ops/runbook-failed-gate.md`](../../../qoc-config/ops/runbook-failed-gate.md) | Gate-Fehler: Stage, Fehlercode, Recovery |

## 10. Implementierungs-Checkliste

- [x] 11 `GlobalStatus`
- [x] 11 `ErrorCode` + Retry-Flag
- [x] `ErrorFingerprint` mit Normalisierung
- [x] `BudgetGuard` + `WorkflowPolicyGate`
- [x] `execution_policy.yaml` + Loader
- [x] `error_catalog.yaml`
- [x] Runbooks
- [ ] Bedingungs-Parser für `&&`/`||`/`!` ([16](16-blocker-recovery.md))
- [ ] `outcome`-Alias im Evaluator
- [ ] `budget_ok`/`fingerprint_count`/`ping_pong` zentral in den Gate-Output
- [ ] `agent_blocker_resolver` (Stufe 3)

## 11. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Iterationslimit | YAML 100 / Code 8 | einheitlich |
| Bedingungs-Parser | nur einfache Vergleiche | Boolesche Ausdrücke |
| Status-Felder | teils `status`, teils `outcome` | einheitlich |
| HITL-Routing | `hitl_required` fehlt | Feld setzen |
| Wall-Clock | nur mit `startedAtMillis` | automatisch |
| Backoff | Policy vorhanden, im Run-Loop nicht angewendet | Retry-Loop mit Backoff |
