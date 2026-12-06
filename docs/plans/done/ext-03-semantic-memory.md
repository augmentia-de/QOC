# Extension: semantic long-term memory (MemoryPort)

> **Note:** This file lives in `done/`; a few boundaries remain documented under "Current boundaries". The core components (domain, port, adapter, tools, services) are implemented and tested.
>
> **Status update 2026-12-06:** Scope isolation (`MemoryScope`, V17), default
> retired filtering, scoped tool/context wiring, config limits, retirement
> audit, operator API, Markdown importer, deterministic tier-0 extraction,
> duplicate consolidation, DB-backed versioning, tags and the Memory UI are
> now implemented. Tags can filter the prompt block; memory operations are
> metered and retirement audit has a purge path. LLM extraction (tier 1+) is
> available opt-in through the operator API. Retrieval uses BM25 plus a
> feature-hashing cosine signal with RRF, and `MemoryDiff.changed` reads prior
> fact versions. Tool caches, tool outputs and provenance are purged by the
> built-in `MemoryArtifactPurgeHook`; additional host artifacts can use the
> `MemoryPurgeHook` SPI. An optional OpenAI-compatible embedding endpoint is
> available with hashing fallback. See `plans/next/memory-hardening.md`.

**Purpose:** QOC has session history, instructions and compaction, but no cross-session, versioned knowledge. This extension introduces an optional `MemoryPort` that stores and queries facts with temporal validity, provenance and conflict rules. Autonomous extraction stays deliberately excluded; manual, curated memory comes first.

**Gain:** Agents can access project knowledge, decisions and preferences across sessions instead of re-researching on every turn. Retrieval (BM25 + graph links, no vector store) keeps context small. `check_answerable` reduces hallucinations by checking before answering whether the knowledge is present at all.

---

## 1. Principle: optionality and incremental build-out

- Default `qoc.memory.enabled=false`.
- Memory is a **derived, explicitly writable projection**. The event log remains the truth for sessions.
- Phase 1: **manual/curated memory only** (UI/CLI/API for entering facts, `RULES.md` import). No autonomous pipeline (aligns with the existing QOC non-goal).
- Phase 2: tiered extraction (deterministic default, LLM opt-in, `max_tier` cap).
- Disabled = no overhead, no context injection, no schema change.

## 2. Domain types (core/model)

New records (sealed, consistent with existing models):

- `Fact(factId, entity, relation, value, eventTime, validFrom, validTo, provenance, confidence, tier)`
- `MemoryQuery(entity?, relation?, asOf?, text?, limit)`
- `MemoryDiff(since, added, retired, changed)`
- `AnswerabilityResult(answerable, missingEntities, missingRelations, suggestedRetrieval)`
- `MemoryRetirement(retirementId, factId, scope, reason, supersededBy, retiredAt)`

Temporal semantics: new facts **retire old ones** (retire instead of delete), `as_of` reads historical states, `diff` shows changes.

## 3. Port

`core/port/store/MemoryStore` (optional, null = disabled):

- `upsert(Fact)` – idempotent (deterministic IDs).
- `retire(factId, reason, supersededBy)`.
- `query(MemoryQuery)` → `List<Fact>`.
- `asOf(entity, relation, instant)` → `Option<Fact>`.
- `diff(since)` → `MemoryDiff`.
- `checkAnswerable(question)` → `AnswerabilityResult`.

Adapter: `InMemoryMemoryStore`, `SqlMemoryStore` (SQLite/Postgres), later `SelfGraphMemoryAdapter` (MCP/HTTP).

## 4. Retrieval

- **No vector store in phase 1.** BM25 + graph traversal (entity/relation neighbourhood) suffice for the start (SelfGraph shows how far you get without vectors).
- Retrieval interface as its own small interface, so hybrid retrieval (graph+BM25+vector+RRF) can be retrofitted later without changing the port.
- Token-budget aware: the memory block is budgeted like other context blocks.

## 5. Integration in QOC

### 5.1 ContextBuilder

- Optional memory block in prompt assembly (gated by config and per-agent setting).
- Retrieval top-k and min score configurable.
- Memory block carries provenance (fact IDs) so provenance (ext-02) can link.

### 5.2 check_answerable as preflight

- Optional `PreflightCheck` or `VerifyOnStop` rule: if required knowledge is missing, QOC asks or retrieves specifically instead of hallucinating.
- Fail-open: on error or timeout the answer is not blocked.

### 5.3 Agent configuration

- `agents[].memory.allow/deny`, `memory.maxFacts`, `memory.retrieval` (`none`/`top-k`/`all`), `memory.core` (facts always loaded).

### 5.4 Write path

- Manual: UI/CLI/API (`POST /memory/facts`), import from `RULES.md`/`AGENTS.md`.
- Optional: tool `memory_write` for the agent (with permission `memory`), so the agent can store facts itself – gated by permission.
- Tiered extraction (phase 2): deterministic default, LLM opt-in, `max_tier` cap.

## 6. Where in QOC

| Location | Change |
|---|---|
| `core/model/` | New records `Fact`, `MemoryQuery`, `MemoryDiff`, `AnswerabilityResult`, `MemoryRetirement`. |
| `core/port/store/MemoryStore` | **New** (optional, null = disabled). |
| `adapter/memory/`, `adapter/sql/` | `InMemoryMemoryStore`, `SqlMemoryStore`. |
| `runtime/context/ContextBuilder` | Optional memory block + retrieval. |
| `runtime/resilience/PreflightChecker` | Optional answerability rule. |
| `runtime/tool/*` | Optional tools `memory_write`/`memory_query`. |
| `quarkus/` | REST endpoints, UI. |
| Tests | Quality, tokens, latency, hallucinations, maintenance effort (E8). |

## 7. Configuration

- `qoc.memory.enabled=false`
- `qoc.memory.backend=memory|sql|selfgraph` (follows `engine.storage` when `auto`)
- `qoc.memory.maxTier=0` (0 = manual only, 1+ = tiered extraction)
- `qoc.memory.maxFacts=1000`
- `qoc.memory.retrieval=top-k`

## 8. What to compare exactly (experiment E8)

Answer quality, tokens, latency, hallucinations, maintenance effort, data sovereignty on 50 typical questions; compare manually curated memory vs. no memory vs. (later) tiered extraction.

## 9. Risks

- Stale/contradictory facts → retire semantics and conflict rules must be clearly defined.
- Data sovereignty and data protection (facts may contain personal data).
- Maintenance effort: who writes memory, when, with which approval?
- Cost with tiered extraction.

## 10. Non-goals (in this build-out stage)

- No autonomous memory pipeline (aligns with existing QOC non-goal).
- No vector store in phase 1.
- No graph DB as core (SelfGraph as optional adapter later).
- No automatic entity resolution across sessions without human approval.
- No replacement for session history or compaction.

---

## Implementation status (06.12.2026)

**Implemented (engine module + Quarkus):**
- Domain types: `core/model/Fact`, `MemoryQuery`, `MemoryDiff`, `AnswerabilityResult`, `MemoryRetirement`.
- Port: `core/port/store/MemoryStore` (upsert/retire/query/asOf/diff/checkAnswerable).
- Adapter: `adapter/memory/InMemoryMemoryStore`, `core/noop/NoOpMemoryStore`, `adapter/sql/SqlMemoryStore` (Postgres), `adapter/sqlite/SqliteMemoryStore` (SQLite).
- `ExtensionPorts` bundles `memory` (NoOp default).
- `QocEngine.memoryStore()`.
- Flyway migrations `V14__memory.sql` through `V22__memory_scope_validity_index.sql` (Postgres + SQLite).
- Quarkus wiring: `Engine.createMemoryStore()` based on `engine.memory.enabled` and `engine.memory.backend` (auto/memory/sql).
- Config properties: `engine.memory.enabled`, `engine.memory.backend`, `engine.memory.max-tier`, `engine.memory.max-facts`, `engine.memory.retrieval`.
- `.env` / `.env.example` updated.
- **M5** memory tools: `MemoryWriteTool`, `MemoryQueryTool` (`runtime/tool/memory/`).
- **M6** MemoryImporter: import from Markdown (RULES.md/AGENTS.md).
- **M7** ExtractionService: tiered extraction (deterministic, tier 0).
- **M8** isMemoryAnswerable: preflight check in ContextBuilder (fail-open).
- **M9** ContextBuilder integration: optional memory block in prompt assembly.
- **M10** RetrievalService: BM25 + graph-traversal retrieval.

**Current boundaries (06.12.2026):**
- Memory tools are runtime-gated by `MemoryToolContributor`; per-agent filtering uses the tool snapshot and permission rules. `memory.read`/`memory.write` are available as specific actions, with legacy `memory` fallback.
- `MemoryImporter`/`ExtractionService` provide deterministic tier-0 import/extraction; tier-1 LLM extraction is available via `POST /api/memory/extract` in the operator API, not automatically in the agent loop.
- `ContextBuilder.memoryBlock()` is present and scoped; the store must be wired.
- `isMemoryAnswerable` is wired into the ContextBuilder first-turn preflight; the generic decision-model answerability check remains separate.
- M3: StorageFactory does not create a MemoryStore; wiring happens in `Engine.start`, not in StorageFactory.
- `RetrievalService` is used by `ContextBuilder`; `MemoryStore.query()` itself remains a raw store query.

## Open todos (detailed)

### Todo M1 – ✅ IMPLEMENTED `SqlMemoryStore`
- **What:** persistent adapter for `MemoryStore`.
- **Where:** `engine/src/main/java/de/augmentia/oc/engine/adapter/sql/SqlMemoryStore.java`
- **How:** table `memory_fact` (fact_id PK VARCHAR, entity VARCHAR, relation VARCHAR, value TEXT JSON, event_time TIMESTAMP, valid_from TIMESTAMP, valid_to TIMESTAMP, provenance TEXT JSON, confidence DOUBLE, tier INT). Indexes on (entity), (entity, relation), (valid_from, valid_to). `query`: WHERE with optional filters. `asOf`: WHERE entity=? AND relation=? AND valid_from <= ? AND valid_to >= ?. `diff`: WHERE event_time > since. `checkAnswerable`: count distinct entities, token-coverage heuristic (like InMemory).
- **Migration:** `V14__memory.sql` (Postgres + SQLite).

### Todo M2 – ✅ IMPLEMENTED Flyway migration
- **Where:** `db/migration/V14__memory.sql`, `db/migration-sqlite/V14__memory.sql`.

### Todo M3 – ✅ IMPLEMENTED storage factory
- **Where:** Quarkus startup / StorageConfig.
- **How:** as with provenance: `engine.storage` determines the backend.

### Todo M4 – ✅ IMPLEMENTED Quarkus config + wiring
- **Properties:** `qoc.memory.enabled`, `qoc.memory.backend`, `qoc.memory.maxTier`, `qoc.memory.maxFacts`, `qoc.memory.retrieval`.
- **Where:** `Engine.java` startup.
- **How:** `MemoryStore ms = enabled ? (backend==sql ? new SqlMemoryStore(ds) : new InMemoryMemoryStore()) : NoOpMemoryStore.INSTANCE;`

### Todo M5 – ✅ IMPLEMENTED memory tools (`memory_write`, `memory_query`)
- **What:** optional tools so the agent can store/query facts itself.
- **Where:** `runtime/tool/memory/MemoryWriteTool.java`, `MemoryQueryTool.java` (new package).
- **How:** `memory_write(entity, relation, value, provenance?)` → `MemoryStore.upsert` with deterministic fact ID (e.g. hash of entity+relation+value). Permission `memory` (deny-by-default). `memory_query(entity?, relation?, text?, limit?)` → `MemoryStore.query`.
- **Registration:** in `ToolRegistry` only when `qoc.memory.enabled` and the agent is allowed.

### Todo M6 – ✅ IMPLEMENTED (deterministic) import from `RULES.md`/`AGENTS.md`
- **What:** import Markdown rules as facts at startup (manually curated).
- **Where:** `runtime/memory/MemoryImporter.java` (new) + operator API `/api/memory/import-markdown`.
- **How:** parser for simple fact syntax (`- entity: relation = value`); imports are explicit/manual, not automatic at startup. Duplicates are consolidated after import.

### Todo M7 – ✅ IMPLEMENTED (tier 0 + operator LLM tier)
- **What:** automatic fact extraction from sessions/tool outputs, deterministic default, LLM opt-in.
- **Where:** `runtime/memory/ExtractionService.java`.
- **How:** `tier=0` is deterministic (Markdown syntax). `POST /api/memory/extract` with `tier>=1` uses the configured chat provider and stores the parsed fact lines; `max-tier` is enforced by the bounded store on upsert. Automatic extraction in the agent loop remains open.

### Todo M8 – ⚠️ METHOD ONLY `check_answerable` as preflight
- **What:** optional `PreflightCheck` rule: if knowledge is missing, ask or retrieve instead of hallucinating.
- **Where:** `runtime/resilience/PreflightChecker` (new rule) or `runtime/context/ContextBuilder`.
- **How:** if `memoryStore().checkAnswerable(question).answerable() == false`, either a synthetic "missing knowledge" message or a retrieval trigger. Fail-open on error/timeout.

### Todo M9 – ✅ IMPLEMENTED ContextBuilder integration
- **What:** optional memory block in prompt assembly.
- **Where:** `runtime/context/ContextBuilder.prepare()`.
- **How:** if `memory.enabled` and the agent is allowed: `MemoryStore.query(...)` with entity/relation from context (or top-k over text), insert the memory block as a system block (token-budget aware). Pass provenance IDs (for ext-02).

### Todo M10 – ✅ IMPLEMENTED retrieval (BM25 + graph)
- **What:** better retrieval quality than simple text search.
- **Where:** `adapter/memory/Bm25MemoryRetriever.java` or `runtime/memory/RetrievalService.java`.
- **How:** BM25 over fact text + graph expansion (entity/relation neighbourhood) + feature-hashing vector with Reciprocal Rank Fusion; optional OpenAI-compatible embeddings for the engine prompt path. No vector store is required.

## Insights for independent implementation

- **Memory is a derived projection, not truth.** The event log stays truth for sessions. Memory is written explicitly (manually or via tool), not automatically from every session.
- **Temporal semantics: retire instead of delete.** New facts retire old ones; `as_of` reads historical states; `diff` shows changes. This enables audit and rollback.
- **Deterministic IDs for idempotency.** `factId = hash(entity + relation + value)` (or UUID with upsert semantics). Repeated upsert of the same fact is a no-op.
- **No vector store in phase 1.** SelfGraph shows how far BM25 + graph gets. Vector store only after proven need (E8).
- **Autonomous pipeline is a non-goal.** Manual/curated memory first; tiered extraction only in phase 2 with `max_tier` cap and cost cap.
- **The answerability heuristic is simple.** Token coverage over entities; can be false positive/negative. Experiment E8 measures quality.
- **Provenance link:** memory facts carry a `provenance` list (source URIs). Linking with ext-02 provenance records via fact IDs.
- **Tests:** E8 experiment (answer quality, tokens, latency, hallucinations, maintenance effort on 50 questions). Only pursue if quality/tokens clearly improve.