# 14 — ContextAssembler & ExecutionPolicy

> **Status:** implementiert (Assembler, Policy, Guard, Budget)
> **Quelle der Wahrheit:**
> [`runner/ContextAssembler.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ContextAssembler.java),
> [`runner/ContextRefResolver.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/ContextRefResolver.java),
> [`policy/ExecutionPolicy.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/ExecutionPolicy.java),
> [`policy/BudgetGuard.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/policy/BudgetGuard.java),
> [`runner/WorkflowPolicyGate.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/WorkflowPolicyGate.java),
> [`qoc-config/context/context-assembly.yaml`](../../../qoc-config/context/context-assembly.yaml),
> [`qoc-config/policies/execution_policy.yaml`](../../../qoc-config/policies/execution_policy.yaml)
> **Lesereihenfolge:** nach [09](09-error-handling.md), [12](12-execution-flow.md)
> **Abhängig:** [06 Agents](06-agent-definitions.md)

## 1. ContextAssembler — was das LLM sieht

Jeder Agenten-Node erhält einen **deterministisch** zusammengebauten Prompt:

```
## Initial prompt
<initialPrompt oder "(none)">

## Context
<policy-abhängiger Block>

## Current task
<task oder "Continue with the next step.">
```

Quelle: `ContextAssembler.assemble(def, ctx, policy, task, customRefs)`.

### 1.1 Policies

| Policy | Enthält | Typische Verwendung |
|---|---|---|
| `FULL` | Initial + **alle** Node-Outputs + Workflow-State + Task | Legacy, kleine Graphen |
| `FOCUSED` | Initial + **nur `contextRefs`/`contextInclude`** + Task | Factory-Standard |
| `ARTIFACTS` | Initial + Artefakt-Summaries + Task | Große Läufe, wenig Tokens |
| `CUSTOM` | Initial + explizite `customRefs` + Task | Sonderfälle |

YAML-Spiegel: `qoc-config/context/context-assembly.yaml` (Blocklisten je
Policy). Der Code implementiert die Blöcke direkt; die YAML dokumentiert die
Absicht.

### 1.2 FULL

```
### Node outputs
#### <nodeId> (<type>)
<node-output id="…">…</node-output>

### Workflow state
- key: value     (ohne _private und ohne lastResult)
```

**Risiko:** Bei 30 Nodes schnell > 100k Tokens. Nur für Debug/kleine Graphen.

### 1.3 FOCUSED (Factory-Standard)

```java
List<String> include = ctx.getContextInclude();
for (String ref : include) {
    if (ref.startsWith("artifact:")) { … }
    else { … ctx.getNodeOutput(ref) … }
}
```

- Refs kommen aus `node.data.contextRefs` ([05](05-workflow-overview.md)).
- `contextExclude` wird als Zeile „Excluded: …" angehängt.
- **Fallback:** Ist `include` leer, wird **nichts** eingefügt
  (`"(no focused references; using last available output)"`).

**Konsequenz:** Ein Agent-Node ohne `contextRefs` sieht nur Initial-Prompt +
Task. Im Combined-Workflow haben alle Agenten-Nodes `contextRefs` — außer
`n_quality`? Doch: `n_build_loop`, `n_tests`. `n_pr_doc` hat
`n_verify`, `n_contracts`, `n_slicer`.

### 1.4 ARTIFACTS

```
- <artifactId> (<type>): <summary> -> <uri>
```

Nutzt `ctx.getArtifacts()`. Ideal für große Diffs/Contracts, die als
`ArtifactRef` abgelegt sind.

### 1.5 CUSTOM

Wie FOCUSED, aber mit `customRefs` statt `contextInclude`; nutzt
`ContextRefResolver` (siehe §2).

## 2. ContextRefResolver — Referenz-Syntax

| Ref | Bedeutung |
|---|---|
| `nodeId` | ganzer Node-Output |
| `nodeId.field.sub` | Feld im Map-Output |
| `state.key.sub` | Workflow-State |
| `initial` / `initial.field` | strukturierter Initial-Input |
| `lastResult` / `lastResult.field` | letztes strukturiertes Ergebnis |
| `artifact:id` | Artefakt-Referenz |

Reservierte Namen: `state`, `initial`, `lastResult` (dürfen keine Node-IDs sein).

### 2.1 Beispiel

```json
"contextRefs": ["n_slicer", "n_contracts", "n_assets", "artifact:art-openapi-v1"]
```

Der Runner löst jeden Ref auf und hängt ihn als `<context-value …>` bzw.
`<node-output …>` an den Prompt.

### 2.2 Fehlerverhalten

Nicht auflösbare Refs werden **still** übersprungen (kein Fehler). Das ist
robust, kann aber zu „fehlendem Kontext" führen — deshalb:
[17](17-test-infrastructure.md) `ContextRefResolverTest`.

## 3. ExecutionPolicy — Grenzen

### 3.1 Struktur

```java
record ExecutionPolicy(
    GlobalLimits globalLimits,
    Map<String, ComponentLimits> perComponentLimits,
    RetryAndBackoff retryAndBackoff)
```

### 3.2 `GlobalLimits`

| Feld | YAML | Code-Default |
|---|---|---|
| `maxTotalWorkflowIterations` | 100 | 8 |
| `maxWallClockSeconds` | 2400 | 2400 |
| `maxTotalTokensPerRun` | 450 000 | 450 000 |
| `maxTotalCostUsdPerRun` | 15.00 | 15.0 |
| `maxToolCallsPerRun` | 120 | 120 |
| `maxSubagentInvocationsPerRun` | 18 | 18 |

> ⚠️ **Diskrepanz Iterationen:** YAML 100 vs. Default 8. Wird die YAML
> geladen, gilt 100.

### 3.3 `ComponentLimits`

```java
record ComponentLimits(
    int maxFixIterations,
    int maxRecipeSynthesisAttempts,
    int maxEvaluatorOptimizerCycles,
    int maxGateRecoveryCycles,
    int maxIncrements,
    int maxRetriesPerIncrement,
    int maxTestRefinementCycles)
```

Defaults: `(3, 2, 2, 2, 12, 2, 1)`.

YAML:

| Component | Werte |
|---|---|
| `wf_migration` | fix 3, recipes 2 |
| `wf_brownfield_extension` | evaluator 2, gate-recovery 2 |
| `wf_greenfield` | increments 12, retries 2 |
| `sub_test_authoring` | refinement 1 |

### 3.4 `RetryAndBackoff`

```yaml
default_backoff_seconds: 5
backoff_multiplier: 2.0
max_backoff_seconds: 60
abort_on_identical_error_fingerprint_count: 2
detect_agent_ping_pong: true
ping_pong_window_steps: 4
escalate_to_hitl_on_exhaustion: true
```

Defaults identisch.

## 4. BudgetGuard — harte Grenzen

`BudgetGuard.check(iterations, elapsedSeconds, usage, policy)`:

| Prüfung | Quelle | Aktion |
|---|---|---|
| Iterationen ≥ Limit | `completedNodes.size()` / Live-Zähler | `ABORT_BUDGET` |
| Wall-Clock > Limit | `startedAt` oder `startedAtMillis` | `ABORT_BUDGET` |
| `tokens_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `cost_usd_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `tool_calls_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |
| `subagent_invocations_used` ≥ Limit | Workflow-State | `ABORT_BUDGET` |

**Usage-Keys** (Map):

```json
{
  "tokens_used": 42000,
  "cost_usd_used": 0.35,
  "tool_calls_used": 18,
  "subagent_invocations_used": 3
}
```

## 5. WorkflowPolicyGate — Loop-Schutz

### 5.1 Ablauf vor jedem Node

```java
Verdict v = gate.checkBudget(ctx);
if (v == ABORT_BUDGET) → stop
```

Nach einem **fehlgeschlagenen** Node:

```java
Verdict v = gate.recordFailure(ctx, nodeId, errorCode, fingerprint);
if (v == ABORT_REPEATED_FAILURE) → stop + "ask for input"
```

### 5.2 State-Keys

| Key | Bedeutung |
|---|---|
| `lastErrorFingerprint` | letzter Fingerprint |
| `lastErrorFingerprintRepeats` | Anzahl in Folge |
| `_nodeExecutionCounts` | Iterationszähler |
| `startedAtMillis` | Startzeit |

### 5.3 Ping-Pong

`detect_agent_ping_pong: true` und `ping_pong_window_steps: 4` sind in der
Policy vorhanden. **Ist-Stand:** Es gibt keinen expliziten Ping-Pong-Detektor
im Gate — nur die Fingerprint-Wiederholung. Das Feld ist für die geplante
Erweiterung reserviert ([16](16-blocker-recovery.md)).

### 5.4 Beobachtetes Verhalten

`n_apply_code` schlug 4× mit `PATCH_CONFLICT` fehl → `recordFailure` →
`ABORT_REPEATED_FAILURE` → Lauf stoppt mit „aborting to ask for input".
Korrekt im Sinne des Guards, aber ohne fachliche Recovery.

## 6. Zusammenspiel Context ↔ Policy

```mermaid
flowchart TD
    PRE[Pre-Node: checkBudget] -->|CONTINUE| BUILD[ContextAssembler.assemble]
    BUILD --> AGENT[Agent/Node ausführen]
    AGENT -->|OK| NEXT[Nächster Node]
    AGENT -->|FAILED| REC[recordFailure]
    REC -->|CONTINUE| NEXT
    REC -->|ABORT_REPEATED_FAILURE| STOP[Lauf stoppen + Eingabe anfordern]
    PRE -->|ABORT_BUDGET| STOP
```

**Wichtig:** Der Assembler kennt die Policy **nicht**; die Policy begrenzt die
Ausführung, nicht den Kontext. Kontextgröße wird nur indirekt über
`FOCUSED`/`ARTIFACTS` und `maxTokens` je Agent gesteuert.

## 7. Best Practices

| # | Praxis |
|---|---|
| 1 | `FOCUSED` + explizite `contextRefs` statt `FULL` |
| 2 | Nur die Felder referenzieren, die der Agent wirklich braucht |
| 3 | Artefakte als `artifact:`-Ref, nicht als Volltext |
| 4 | `maxTokens` je Agent passend zur Aufgabe (8k Doku … 64k Builder) |
| 5 | Budgets zentral in `execution_policy.yaml`, nicht im Prompt |
| 6 | Usage-Keys immer vollständig in den State schreiben |
| 7 | `startedAtMillis` beim Run-Start setzen (sonst kein Wall-Clock-Limit) |
| 8 | Fingerprint aus `stage|code|normalizedMessage` bilden |

## 8. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Iterationslimit | 100 (YAML) vs. 8 (Default) | einheitlich |
| Ping-Pong | Feld vorhanden, kein Detektor | implementieren |
| Backoff | Policy vorhanden, nicht angewendet | Retry-Loop mit Backoff |
| Usage-Tracking | nur wenn Producer die Keys setzen | zentral im Runner |
| `context-assembly.yaml` | dokumentarisch | vom Code geladen |
| `contextExclude` | nur Anzeige | echte Filterung |
