# 13 — Subworkflows: `sub_test_authoring` und `sub_verification_cascade`

> **Status:** implementiert (Subworkflow-Executor), Ergebnis-Propagation lückenhaft
> **Quelle der Wahrheit:**
> [`qoc-config/workflows/sub_test_authoring.json`](../../../qoc-config/workflows/sub_test_authoring.json),
> [`qoc-config/workflows/sub_verification_cascade.json`](../../../qoc-config/workflows/sub_verification_cascade.json),
> [`DefaultNodeDispatcher.handleSubworkflow`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/DefaultNodeDispatcher.java),
> [`SubWorkflowExpander`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/SubWorkflowExpander.java)
> **Lesereihenfolge:** nach [12 Execution-Flow](12-execution-flow.md)
> **Abhängig:** [08 Nodes](08-deterministic-nodes.md), [10 Gates](10-quality-gates.md)

## 1. Subworkflow-Mechanik

### 1.1 Aufruf

Ein Node mit `type: subworkflow` und `data.workflowRef` lädt die Definition aus
dem `WorkflowDefinitionStore`, expandiert sie (`SubWorkflowExpander`) und führt
sie in einem **eigenen Run** aus.

```java
WorkflowDefinition subWf = store.get(ref);
WorkflowDefinition expanded = expander.expand(subWf);
WorkflowExecution execution = new WorkflowExecutor(...).executeRun(expanded, input, principal);
```

### 1.2 Grenzen

| Grenze | Wert | Quelle |
|---|---|---|
| Max. Verschachtelungstiefe | `MAX_SUBWORKFLOW_DEPTH` | `DefaultNodeDispatcher` |
| Übergabe | `input` (String/JSON) + `contextRefs` | Runner |
| Ergebnis | `execution.result()` + Metadaten | Runner |

**Pause/Fail propagieren:**

- `execution.paused()` → `NodeResult.paused(approvalId, structured)`
- `execution.failed()` → `NodeResult.failed("SUBWORKFLOW_FAILED", msg)`

### 1.3 Ergebnis-Propagation (Ist-Stand — wichtig)

```java
structured.put("subworkflow", ref);
structured.put("runId", execution.runId());
structured.put("sessionId", execution.sessionId());
structured.put("failed", execution.failed());
structured.put("paused", execution.paused());
```

`ctx.setNodeOutput(node.id(), execution.result())` wird **anschließend** vom
Runner mit diesem Metadaten-Objekt überschrieben (`output = result.structured()`).
**Folge:** Das fachliche Ergebnis des Subworkflows (z. B. `gate_status`) ist
für nachfolgende Conditions **nicht** sichtbar.

> **Empfehlung:** `structured.putAll(execution.result())` (bei Map) oder ein
> dediziertes Feld `result` + Condition-Syntax `<node>.output.result.gate_status`.

## 2. `sub_test_authoring`

### 2.1 Definition (Ist)

`qoc-config/workflows/sub_test_authoring.json` — 6 Nodes, 5 Edges, keine
Conditions (linear).

| # | Node-ID | Typ | Agent | Aufgabe |
|---|---|---|---|---|
| 1 | `start` | `start` | — | Einstieg |
| 2 | `coverage` | `agent` | `agent_test_writer` | Coverage-/Pfad-Analyse |
| 3 | `write_tests` | `agent` | `agent_test_writer` | Tests schreiben |
| 4 | `compile_check` | `agent` | `agent_test_writer` | Compile-/Ausführungs-Check |
| 5 | `quality_guard` | `agent` | `agent_quality_evaluator` | Test-Quality-Guard |
| 6 | `end` | `end` | — | Ende |

Edges: `start→coverage→write_tests→compile_check→quality_guard→end`.

### 2.2 Agenten

`agents[]` der Datei deklariert `agent_test_writer` und
`agent_quality_evaluator` (Modell `gpt-4o-mini` als Platzhalter).

### 2.3 Soll-Spezifikation (Design)

Die Master-Spec
([`docs/temp/greenfield.md`](../temp/greenfield.md) §4.5) beschreibt einen
anspruchsvolleren Ablauf:

```
agent_test_writer (SPECIFICATION)
   → node_patch_applier (Guarded, nur src/test/**)
   → deterministischer Test-Smell-Check
        (leere Tests, @Disabled, Thread.sleep, Query-Count)
```

**Mehrwert der Soll-Version:**

1. **Pfad-Schutz** ist deterministisch (nicht Agenten-Ehrenwort).
2. **Smell-Check** ist deterministisch und gate-fähig.
3. **Kein Schreibzugriff** des Agenten — der Patch-Applier schreibt.

### 2.4 Ist vs. Soll

| Aspekt | Ist | Soll |
|---|---|---|
| Schreibpfad | Agenten (nur `read/grep/glob` — schreiben also gar nicht!) | Agent liefert Diff, Applier schreibt |
| Patch-Guard | ❌ | ✅ (`src/test/**`-Allowlist) |
| Smell-Check | Agent (`agent_quality_evaluator`) | deterministisch |
| Ergebnis | Metadaten-Wrapper | `status=SUCCESS` + Handoff |

> **Kritisch:** `agent_test_writer` hat **keine** Schreib-Tools. Im
> Ist-Zustand kann der Subworkflow daher keine Tests erzeugen. Das ist ein
> offener Punkt (siehe §5).

### 2.5 Test-Pyramide (Agent-Prompt)

| Ebene | Technik | Prüft |
|---|---|---|
| Domain/Application | JUnit 5 + AssertJ | Fachlogik |
| API | `@WebMvcTest`/`@QuarkusTest` | Statuscodes, 400/409, ProblemDetail |
| Persistence/Messaging | Testcontainers (PG/Kafka) | Flyway, Events, DLQ |

**Runtime-Guards:** N+1 (`QueryCountHolder`, max 5 SELECTs), Kafka-Idempotenz,
DLQ bei `kafka_dlq_required`.

## 3. `sub_verification_cascade`

### 3.1 Definition (Ist)

`qoc-config/workflows/sub_verification_cascade.json` — 8 Nodes, 7 Edges,
linear.

| # | Node-ID | Typ | Stufe | mcpArgs |
|---|---|---|---|---|
| 1 | `start` | `start` | — | — |
| 2 | `gate1` | `gate_test_integrity` | 1 | `allow_test_edits:false`, `min_coverage_delta:-0.5` |
| 3 | `gate2` | `gate_compile_and_unit` | 2 | `timeout_seconds:300` |
| 4 | `gate3` | `gate_persistence_and_integration` | 3 | `max_queries_per_operation:5` |
| 5 | `gate4` | `gate_contract_compatibility` | 4 | — |
| 6 | `gate5` | `gate_architecture_and_quality` | 5 | `max_new_design_smells:0`, `max_new_implementation_smells:2` |
| 7 | `gate6` | `gate_security_supply_chain` | 6 | `allowed_licenses:[…]` |
| 8 | `end` | `end` | — | — |

### 3.2 Reihenfolge und Begründung

1. **Test-Integrität zuerst** — Reward Hacking darf nicht durch spätere grüne
   Gates kaschiert werden.
2. **Compile/Unit** — billigster echter Fehlerfilter.
3. **Persistenz/Integration** — teuer, aber fachlich kritisch.
4. **Contract-Kompatibilität** — verhindert Breaking Changes.
5. **Architektur/Quality** — ArchUnit, Klone, Smells.
6. **Security/Supply-Chain** — Secrets, Lizenzen, CVEs, SAST.

### 3.3 Ergebnis (Soll)

```json
{
  "gate_status": "PASS | FAIL_RECOVERABLE | FAIL_HARD",
  "failed_stage": "TEST_INTEGRITY | COMPILE | UNIT_TEST | PERSISTENCE |
                   CONTRACT | ARCHITECTURE | SECURITY",
  "diagnostics": ["..."],
  "budget_ok": true,
  "fingerprint_count": 1,
  "ping_pong": false
}
```

**Ist:** Die Datei hat keine Conditions; die Gates laufen linear. Der
`gate_status` entsteht nur, wenn der Runner den letzten Gate-Output
weiterreicht. `budget_ok`, `fingerprint_count`, `ping_pong` werden **nicht**
gesetzt.

### 3.4 Fehlerklassen-Mapping

| Stufe | Fehlerstatus | ErrorCode | Retry |
|---|---|---|---|
| 1 | `FAIL_REWARD_HACKING_DETECTED` | `ERR_REWARD_HACKING` | ❌ |
| 1 | `FAIL_BASELINE_MISSING` | — | ✅ |
| 1 | `FAIL_COVERAGE_DROP` | — | ✅ |
| 2 | `FAIL_COMPILE` | `ERR_COMPILE_API` | ✅ |
| 2 | `FAIL_UNIT_TEST` | `ERR_TEST_ASSERTION` | ✅ |
| 2 | `TIMEOUT` | — | ✅ |
| 3 | `FAIL_SCHEMA_MIGRATION` | `ERR_SCHEMA_CONFLICT` | ⚠️ |
| 3 | `FAIL_N_PLUS_ONE_THRESHOLD` | `ERR_N_PLUS_ONE_QUERY` | ✅ |
| 3 | `FAIL_INTEGRATION_TEST` | `ERR_TEST_ASSERTION` | ✅ |
| 4 | `FAIL_BREAKING_CONTRACT_CHANGE` | `ERR_CONTRACT_BREAK` | ✅ |
| 5 | `FAIL_ARCHUNIT` | `ERR_ARCHUNIT_VIOLATION` | ✅ |
| 5 | `FAIL_CLONE_OR_SMELL_REGRESSION` | `ERR_SMELL_OR_CLONE` | ✅ |
| 6 | `FAIL_SECRET_DETECTED` | `ERR_POLICY_VIOLATION` | ❌ |
| 6 | `FAIL_LICENSE` | `ERR_POLICY_VIOLATION` | ❌ |
| 6 | `FAIL_CRITICAL_VULNERABILITY` | `ERR_CVE_CRITICAL` | ❌ |

## 4. Subworkflow-Vergleich

| | `sub_test_authoring` | `sub_verification_cascade` |
|---|---|---|
| Nodes | 6 (5 Agenten + Start/End) | 8 (6 Gates + Start/End) |
| Deterministisch | ❌ (Agenten) | ✅ (Gates) |
| Parallelisierbar | ❌ linear | ✅ Gates wären parallel möglich |
| Dauer | Minuten | Minuten bis ~15 min |
| Tokens | hoch | 0 |
| HITL | nein | nein |
| Abbruch | `end` | `end` / `FAIL_HARD` |

## 5. Offene Punkte (priorisiert)

| # | Problem | Wirkung | Empfehlung |
|---|---|---|---|
| 1 | `sub_test_authoring`-Agenten haben keine Schreib-Tools | keine Tests entstehen | Agent liefert Diff + `node_patch_applier(src/test/**)` |
| 2 | Subworkflow-Ergebnis wird durch Metadaten ersetzt | `n_verify.output.gate_status` fehlt | `putAll(execution.result())` |
| 3 | `sub_verification_cascade` hat keine Conditions | kein `FAIL_HARD`-Kurzschluss | Gate-Ketten mit `state.gate_status` |
| 4 | `budget_ok`/`fingerprint_count`/`ping_pong` fehlen | Escalation-Routing blind | zentral im Runner berechnen |
| 5 | Gates laufen sequenziell | langsam | `fork`/`join` für unabhängige Gates |
| 6 | Coverage ist Teil von Gate 1 | keine eigene Stufe | eigene Coverage-Stufe |
| 7 | `mcpArgs` überschreiben Input | statische Werte gewinnen | bewusst dokumentieren |

## 6. Testabdeckung

| Test | Prüft |
|---|---|
| `TestRunnerLiveIT` | End-to-End-Run |
| `Gate*Test` (6 Klassen) | Gate-Verhalten |
| `DeterministicFactoryNodeDispatcherTest` | Node-Dispatch |
| `NodeContributorSpiTest` | Contributor-Registrierung |

Details: [17](17-test-infrastructure.md).

## 7. Minimale Subworkflow-Vorlage

```json
{
  "id": "sub_example",
  "name": "Example",
  "version": "1.0.0",
  "status": "draft",
  "nodes": [
    { "id": "start", "type": "start", "data": { "title": "Start" } },
    { "id": "work",  "type": "node_patch_applier", "data": {
        "title": "Work", "mcpArgs": { "mode": "UNIFIED_DIFF" } } },
    { "id": "end",   "type": "end", "data": { "title": "End" } }
  ],
  "edges": [
    { "id": "e1", "source": "start", "target": "work" },
    { "id": "e2", "source": "work",  "target": "end" }
  ],
  "agents": [],
  "ownerId": "factory"
}
```

**Regeln für Subworkflows:**

1. Eigene `start`/`end`-Nodes.
2. Keine externen `contextRefs` (Subworkflow bekommt `input`).
3. Deterministische Gates bevorzugen.
4. Ergebnis muss ein flaches, dokumentiertes Objekt sein.
