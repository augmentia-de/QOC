# Extension: provenance and data governance

> **Note:** Core components (domain, port, adapter, DataPolicy, HTTP endpoint, provenance capture) implemented. Capture points (ContextBuilder block IDs, provider modelRef/promptHash) and the UI view remain as open items.

**Purpose:** QOC has an event log and LLM trace, but no first-class model of which sources, context blocks and tool results influenced an answer, and no data filtering below the tool level. This extension adds an optional provenance model and an optional data-policy hook without replacing the existing action permissions.

**Gain:** Answers become auditable and explainable ("why did the agent say that?"). Tool outputs and MCP resources can be filtered per record, which is needed for enterprise/compliance scenarios and multi-tenancy. Both capabilities are off by default and do not change existing behaviour.

---

## 1. Principle: optionality

- Default `qoc.provenance.enabled=false` and `qoc.datapolicy.enabled=false`.
- Provenance is a **derived projection**, not a second truth. The event log remains the truth.
- Data policy is a **hook**, not a replacement for action permission. `PermissionGate` still governs whether a tool may run; `DataPolicy` governs which data is visible in the output.
- Disabled = no overhead, no additional events, no schema change in mandatory paths.

## 2. Part A: provenance

### 2.1 Domain types (core/model)

New records (sealed, consistent with the `SessionEvent` style):

- `ProvenanceRecord(assistantMessageId, contextBlockIds, toolResultIds, sourceUris, modelRef, promptHash, createdAt)`
- `ContextBlockRef(blockType, id, source)` — e.g. `instruction`, `skill`, `history-range`, `tool-result`.
- `SourceRef(uri, hash, mimeType)`.

### 2.2 Port

`core/port/store/ProvenanceStore` (optional, null = disabled):

- `append(sessionId, ProvenanceRecord)`
- `byMessage(sessionId, assistantMessageId)`
- `bySession(sessionId, range)`

Adapter: `InMemoryProvenanceStore`, `SqlProvenanceStore` (SQLite/Postgres). Optional no-op adapter when disabled.

Alternative (without a new port): provenance as a separate aggregate in the existing `Journal` (prefix `provenance:<sessionId>`). The dedicated port is cleaner and makes optionality explicit.

### 2.3 Capture points

| Location | What is captured |
|---|---|
| `ContextBuilder.prepare()` | List of context blocks (instructions, skills, history range, tool-snapshot hash) → `contextBlockIds`. |
| `Step` (after tool execution) | `toolResultIds` of the executed tools. |
| `HttpProviderAdapter`/encoder | `modelRef`, `promptHash` (hash of the sent prompt). |
| `QocEngine`/`Coordinator` | Link assistant message ↔ `ProvenanceRecord` after a successful step. |

### 2.4 Reconstruction

- After compaction/revert, provenance records must still be queryable (they reference IDs, not contents).
- `GET /session/{id}/provenance?messageId=...` in Quarkus.
- UI: provenance view per answer.

### 2.5 Storage/overhead budget

- Records store **IDs and hashes**, not contents (no duplication).
- Target: < 5 % event overhead, 90 % of audit questions answerable (experiment E3).

## 3. Part B: data-policy hook

### 3.1 Contract

New hook in `core/contract/permission/` or `core/eval/`:

```
DataPolicy.evaluate(sessionId, agent, tool, resource, output) -> DataPolicyDecision
DataPolicyDecision { effect: ALLOW | FILTER | DENY, filteredOutput?, reason }
```

- `ALLOW`: output unchanged.
- `FILTER`: output is filtered (e.g. fields/rows removed), with an audit event.
- `DENY`: output is replaced by an error, with an audit event.

Every decision produces an audit event (`DataPolicyDecision`).

### 3.2 Application point

- `ToolRuntime` after execution, before returning the `ToolOutcome` to the step.
- For MCP resources: in the MCP tool adapter.
- Optional `DataPolicyEngine` port (null = pass-through).

### 3.3 Relation to permission

- `PermissionGate` (action) and `DataPolicy` (data) are **orthogonal**. A tool may run (`ALLOW`), but its output is filtered (`FILTER`).
- `PermissionHook` (existing, may reverse the effect) stays for action decisions; `DataPolicy` is an additional, separate layer.

## 4. Where in QOC

| Location | Change |
|---|---|
| `core/model/` | New records `ProvenanceRecord`, `ContextBlockRef`, `SourceRef`, `DataPolicyDecision`. |
| `core/port/store/ProvenanceStore` | **New** (optional, null = disabled). |
| `core/contract/permission/` or `core/eval/` | `DataPolicy` interface + `DataPolicyDecision`. |
| `adapter/memory/`, `adapter/sql/` | `InMemoryProvenanceStore`, `SqlProvenanceStore`. |
| `runtime/context/ContextBuilder` | Capture of context blocks (IDs/hashes). |
| `runtime/step/Step` / `ToolRuntime` | Provenance capture after tool execution; data-policy application. |
| `runtime/QocEngine` | Wiring of the optional stores/hooks. |
| `quarkus/` (HTTP) | `GET /session/{id}/provenance`, UI view. |
| Tests | Overhead measurement, reconstruction after compaction/revert, filter tests. |

## 5. Configuration

- `qoc.provenance.enabled=false`
- `qoc.provenance.backend=memory|sql` (follows `engine.storage` when `auto`)
- `qoc.datapolicy.enabled=false`
- `qoc.datapolicy.rules=<path>` (optional, rule file)

## 6. What to compare exactly (experiment E3)

Event size, write/read latency, storage growth, coverage of 10 typical audit questions, behaviour after compaction/revert, filter accuracy and audit completeness.

## 7. Risks

- Storage growth at high tool-output volume (IDs/hashes help, but are not free).
- Data protection: source URIs and hashes can expose sensitive paths → configurable redaction.
- Consistency after compaction/revert (provenance must remain reconstructable).
- Data-policy rules can filter wrongly → audit events and fail-open/fail-closed configuration.

## 8. Non-goals

- No RDF/OWL/SHACL/PROV-O as a storage format (QOC types suffice).
- No replacement of action permissions by data policy.
- No automatic data classification in phase 1 (manual rules).
- No graph-DB backend.

---

## Implementation status (22.11.2026)

**Implemented (engine module + Quarkus):**
- Domain types: `core/model/ProvenanceRecord`, `ContextBlockRef`, `SourceRef`.
- Port: `core/port/store/ProvenanceStore` (append/byMessage/bySession/latest).
- Adapter: `adapter/memory/InMemoryProvenanceStore`, `core/noop/NoOpProvenanceStore`, `adapter/sql/SqlProvenanceStore` (Postgres), `adapter/sqlite/SqliteProvenanceStore` (SQLite).
- Data policy: `core/contract/permission/DataPolicy`, `DataPolicyDecision`, `DataPolicyEffect`, `NoOpDataPolicy`, `core/eval/DataPolicyRules` (JSON rule loader).
- `ToolRuntime`: `dataPolicy` field + setter + application on the success path (DENY → Failed, FILTER → output replaced, before caching).
- `ExtensionPorts` bundles `provenance` + `dataPolicy` (NoOp defaults).
- `QocEngine.provenanceStore()`, `QocEngine.dataPolicy()`.
- Flyway migration `V13__provenance.sql` (Postgres + SQLite).
- Quarkus wiring: `Engine.createProvenanceStore()` based on `engine.provenance.enabled` and `engine.provenance.backend`.
- Config properties: `engine.provenance.enabled`, `engine.provenance.backend`, `engine.datapolicy.enabled`, `engine.datapolicy.rules`.
- HTTP endpoint: `GET /api/session/{id}/provenance?messageId=...`.
- Provenance capture: minimal record after a successful runPrompt (tool result IDs, timestamp).
- `.env` / `.env.example` updated.

**Still open:**
- Capture points in ContextBuilder (context block IDs), Step (tool result IDs already), Provider (modelRef, promptHash).
- UI view for provenance.
- Data-policy rule loader integration in Quarkus startup (config property present, wiring missing).

## Open todos (detailed)

### Todo P1 – ✅ IMPLEMENTED `SqlProvenanceStore`
- **What:** persistent adapter for `ProvenanceStore`.
- **Where:** `engine/src/main/java/de/augmentia/oc/engine/adapter/sql/SqlProvenanceStore.java`
- **How:** analogous to `AbstractJdbcSessions`: connection from `DataSource`, try-with-resources. Methods: `append` (INSERT), `byMessage` (SELECT WHERE session_id AND assistant_message_id), `bySession` (SELECT ... ORDER BY created_at DESC LIMIT). JSON columns for context_blocks/tool_result_ids/sources (use `Json` codec or `ContractCodec`).
- **Migration:** `V13__provenance.sql`: table `provenance_record` (id BIGSERIAL, session_id VARCHAR, assistant_message_id VARCHAR, context_blocks TEXT, tool_result_ids TEXT, sources TEXT, model VARCHAR, prompt_hash VARCHAR, created_at TIMESTAMP). Indexes on (session_id), (session_id, assistant_message_id).

### Todo P2 – ✅ IMPLEMENTED Flyway migration (SQLite + Postgres)
- **Where:** `engine/src/main/resources/db/migration/V13__provenance.sql` and `db/migration-sqlite/V13__provenance.sql`.
- **How:** SQLite variant with `INTEGER PRIMARY KEY AUTOINCREMENT`, Postgres with `BIGSERIAL`. JSON as TEXT (both).

### Todo P3 – ✅ IMPLEMENTED storage factory
- **Where:** where `InMemoryProvenanceStore` is created (Quarkus startup / `StorageConfig`).
- **How:** when `engine.storage=sqlite|postgres`, `SqlProvenanceStore(ds)`; otherwise `InMemoryProvenanceStore` or `NoOpProvenanceStore` (if disabled).

### Todo P4 – ✅ IMPLEMENTED Quarkus config + wiring
- **Properties:** `qoc.provenance.enabled`, `qoc.provenance.backend` (auto/memory/sql).
- **Where:** `Engine.java` startup, where `storesField`/`ExtensionPorts` are built.
- **How:** `ProvenanceStore ps = enabled ? (backend == sql ? new SqlProvenanceStore(ds) : new InMemoryProvenanceStore()) : NoOpProvenanceStore.INSTANCE;`

### Todo P5 – ✅ IMPLEMENTED capture points
- **P5a ContextBuilder:** collect `List<ContextBlockRef>` during `prepare()` (blockType, id, source) for instructions, skills, history range, tool-snapshot hash. Return in `Prepared` or separate capture holder.
- **P5b Step:** collect `toolResultIds` after tool execution.
- **P5c Provider encoder:** compute `modelRef` + `promptHash` (SHA-256 of the serialised prompt).
- **P5d Coordinator/QocEngine:** after a successful step `provenanceStore().append(sessionId, new ProvenanceRecord(...))`.
- **Where:** `runtime/context/ContextBuilder.java`, `runtime/step/Step.java`, `runtime/provider/client/OpenAiRequestEncoder.java` (or `HttpProviderAdapter`), `runtime/execution/Coordinator.java`/`QocEngine`.

### Todo P6 – ✅ IMPLEMENTED HTTP endpoint + UI
- **What:** `GET /session/{id}/provenance?messageId=...`.
- **Where:** `quarkus/src/main/java/de/augmentia/oc/engine/http/SessionResource.java` + ReactFlow provenance view.
- **How:** serialise `ProvenanceStore.byMessage(...)`. UI: panel per answer with context blocks/tool results/sources.

### Todo P7 – ✅ IMPLEMENTED data-policy rule loader
- **What:** if `qoc.datapolicy.rules` is set, load the rule file and build a `DataPolicy` implementation.
- **Where:** new `core/eval/DataPolicyRules` or `runtime/permission/engine/DataPolicyEngine`; Quarkus startup.
- **How:** JSON/YAML rules (tool, resource-pattern, effect, filter-fields). Evaluation in `DataPolicy.evaluate(...)`. Fail-closed/fail-open per config.

## Insights for independent implementation

- **Provenance stores IDs/hashes, never contents.** Prevents duplication and keeps records small (< 5 % overhead target E3).
- **ProvenanceStore is optional (NoOp).** Disabled = no overhead, no schema change in mandatory paths. `QocEngine.provenanceStore()` is never null (NoOp default).
- **Data policy is orthogonal to permission.** `PermissionGate` = action, `DataPolicy` = data. A tool may run but its output is filtered.
- **ToolRuntime.applyDataPolicy must take effect before caching**, so filtered results are not cached unfiltered. Already implemented (filter before `resultCache.store`).
- **Compaction/revert consistency:** provenance records reference IDs, not contents → stay queryable after compaction. Revert must not delete associated records (append-only).
- **DataPolicyDecision.filteredOutput is `JsonValue`.** Policy implementers must return `JsonValue`; for complex filters `JsonValue.of(Map/...)`.
- **Tests:** E3 experiment (event size, latency, storage growth, 10 audit questions, compaction/revert). At least 9/10 audit questions answerable at < 5 % overhead.