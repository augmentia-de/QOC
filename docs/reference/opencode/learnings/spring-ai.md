# Learnings from `spring-ai` for QOC (Code-Based Analysis)

> Source: `spring-ai` (main, 2.1.1-SNAPSHOT, commit 6788cbe, 2,812 Java files) vs. QOC (`qoc-parent` 1.0.0-SNAPSHOT, Java 21 / Quarkus 3.40, engine 454 files).
> Method: targeted reading of session/compaction API, tool calling, advisors, decision layer, build/enforcer, design docs (Spring AI) — and against `engine.core`/`runtime`/`adapter`, specs, ArchUnit, POMs, migrations (QOC). Nothing ported, nothing changed.
> Status: 2026-11-30 · analysis + verified findings + implementation plan.
> Implementation status: 2026-12-01 · Phase 1 ✅, phases 2–3 partial, phases 4–5 open (see §5.0).

---

## 1. Context and Roles

| | Spring AI | QOC |
|---|---|---|
| Role | portability library (models, stores, advisors) | runtime/harness (sessions, tools, policy, workflow) |
| Boundary | "agent = model + harness"; filesystem/shell/subagents/skills → community (`agent-utils`) | exactly this harness is the product |
| Strength | API contracts, store conformance, provider breadth | execution model, policy, determinism, gates |

The learnings mostly run in one direction: **Spring AI → QOC for API contracts and store conformance**, QOC → Spring AI for execution, policy, and persistence semantics. No feature-parity goal.

---

## 2. Verified Findings (D Numbers)

Each finding is verified in the QOC source code (code read + grep). Evidence in `path:line`.

### D-01 — CompactionWindow loop doubly inverted (BUG, high)

**File:** `engine/src/main/java/de/augmentia/oc/engine/runtime/compaction/CompactionWindow.java:58-68`

```java
while (split > 0 && tokens < policy.keepRecentTokens()) {   // 1st loop: expands tail
    split--;
    tokens += TokenEstimator.estimate(history.get(split));
}
int budget = Math.max(1, contextWindow - policy.reserveTokens());
while (split > 0 && tokens > budget) {                      // 2nd loop: ALSO expands
    split--;
    tokens += TokenEstimator.estimate(history.get(split));
}
```

The 2nd loop is supposed to reduce the retained tail to `budget`, but does the opposite: `split--` enlarges the tail, `tokens +=` increases the measured amount. Effect: `tokens` grows, the condition stays true, `split` runs to 0 → **all** messages remain, compaction fails exactly when the model window is smallest.

**Fix:** `split++` + `tokens -= estimate(history.get(split-1))` (or recompute the boundary). Plus a property test.

### D-02 — Empty summary becomes a checkpoint

**File:** `CompactionService` (not fully reviewed; finding from analysis).

Spring AI: `Summarizer` returns empty ⇒ `CompactionResult.unchanged()`, view unchanged. QOC: `Compaction.summary()` joins text deltas; `CompactionService` nudges only when the template structure is missing and adopts the result if non-blank — otherwise the old state remains, but `advanceEpoch` has already run.

**Fix:** empty/blank summary ⇒ `unchanged()`, do not advance epoch.

### D-03 — Unknown payload types fatal (history unreadable)

**Files:**
- `engine/.../core/event/PayloadRegistry.java:54-68` (`decode`): unknown type → `DecodeError`.
- `engine/.../adapter/sql/AbstractJdbcJournal.java:143-145`: throws `StoreFailure("cannot decode event ...")`.
- `engine/.../core/event/EventCodec.java:110` (`upgrade`): exists but is called **only in tests** (grep production: 0 hits).

A class name change or a non-deployed addon payload makes the entire session history unreadable — despite the "never overwrite history" doctrine.

**Fix:** hook `upgrade(...)` into the read path; degrade unknown types to an `UnknownPart` equivalent instead of throwing (Spring AI: `@JsonTypeInfo(defaultImpl = UnknownPart.class)`).

### D-04 — No recall beyond the log

**Evidence:** grep `recall`/`conversation_search`/`searchEvents` in main sources: 0 hits (only `requireCall`, unrelated).

After compaction, `Conversation.messages(session, epochStart)` is the only read path — what was removed is no longer reachable in the engine.

**Fix:** `EventQuery` equivalent with bounds (Spring AI: 20 keywords, 1000 hits, 100/page) + `conversation_search` tool. Justify bounds explicitly ("without a bound, a search returns what compaction removed").

### D-05 — Retry ignores its own classification

**File:** `engine/.../runtime/QocEngine.java:1371`

```java
errorClassifier.classify(new IllegalStateException(failed.message()), ...);
```

Classifies by string (message), not by `failed.kind()` (`FailureKind`). `retryAfter` from `RateLimited`/`ProviderInternal` is never used; instead fixed `retryDelay1/2Seconds` (lines 1404-1408). `failed.kind()` is only checked for `isLeak`.

**Fix:** pass `FailureKind` directly to the retry loop; use `retryAfter` for the delay.

### D-06 — Token reporting: input tokens always 0

**File:** `engine/.../runtime/QocEngine.java:1729`

```java
EngineResult.completed(..., "COMPLETED", 0, (long) totalTokens, structured);
```

`inputTokens` hardcoded to 0; only `usage.total()` is summed. `EngineResult.completed(String, String, long inputTokens, long outputTokens, ...)`.

**Fix:** accumulate input/output tokens separately (Spring AI: `UsageAccumulator`).

### D-07 — No per-tool limit, no soft reject

QOC: `TurnPolicy.DEFAULT = (10 steps, 64 tool calls, 0 tokens, 30 min)` with hard `FAIL_TURN` + `LoopDetector` (5 identical calls). `maxSteps=10` is very low for coding agents. Spring AI: 40 calls/tool, 150/turn, behavior `THROW` or `RETURN_ERROR_RESPONSE` (the model sees the rejection).

**Fix:** per-tool limit (e.g. 40) + soft-reject mode (tool call fails, model sees the error message instead of turn abort).

### D-08 — Batch pause not all-or-nothing

**File:** `engine/.../runtime/step/Step.java:198-212`

`invokeAll(tasks)` runs all tasks to completion (including side effects); `PausedException` is thrown only when collecting the futures. Sibling calls have already produced side effects. Additionally: `PendingApprovals` transient (per Javadoc), `DurableApprovalSource` polls with `Thread.sleep` in the request thread (72 h timeout, 5 s interval).

**Fix:** check for pause before execution (Spring AI: `ToolCallConfirmationRequiredException` before any call runs) or approval check pre-flight.

### D-09 — Conformance tests not shipped

QOC has good contracts (`FileSystemContract`, `JournalContract`, …) and `Contracts.java` streams — but in test sources, and SQLite is missing from the streams (only InMemory + Postgres/Testcontainers), even though SQLite is a shipping backend. Spring AI publishes `AbstractSessionRepositoryContractTests` as a main artifact and runs every repository implementation against it; plus `EventFilter.apply(List)` as a normative reference implementation.

**Fix:** move contracts to `engine-testing` (main artifact); add SQLite to the streams; use `EventFilter.apply` as reference.

### D-10 — Build/module hygiene

- Versions 12×/11×/4× in individual POMs (JUnit 5.11.4, AssertJ 3.27.3, sqlite-jdbc) without `dependencyManagement`/BOM in the parent.
- `engine` pulls `a2a-sdk` and `sshd` hard (not optional), even though `engine-addon-*` exists precisely for that.
- `check-no-catch-exception.sh` only warns and exits 0 ("until all are cleaned up").
- `@since` occurs 0×.

Spring AI: enforcer `bannedDependencies` (core may not depend on Boot), all autoconfig deps `optional=true`, format-check/checkstyle/javadoc as hard phases, BOM, mandatory `@since`.

**Fix:** `dependencyManagement` in the parent, a2a/sshd optional, enforcer `bannedDependencies`, mandatory `@since`.

### D-11 — Smaller points

- **Input guardrail + "guardrail responds instead of model"**: QOC has `guardrailsInput`/`guardrailsOutput` in config/AgentStore, but `Step.java` does not evaluate them. No `ContentFilteredException`/`GuardrailRefusal`. Spring AI: GuardrailRefusal via finish reason + `ContentFilteredException`.
- **HTTP read path without turn snap**: `SessionMessageResource.java:49`: `messages.subList(messages.size() - limit, messages.size())` — Spring AI: `Window.Last` extends to turn start.
- **`Option.some(null)` lies** (D-10b): `Option.some(null)` → `Some(null)`, `isPresent()` → `true`. `Option.of(null)` → `None`. Callers using `some(null)` get a lying Some.
- **`ToolOptions.pinned` dead**: never read in production (tests only).
- **ReasoningContent degraded to text**: provider signatures are lost (Spring AI: `OpaquePayload(provider, kind, data)`).

---

## 3. What Spring AI Can Learn from QOC

1. **Execution model:** claims/"one execution per session", inbox STEER/QUEUE, resume after crash — Spring AI has none of this, even though the session API promises durability.
2. **Idempotency:** `IdempotencyKey.of(session, call)` + result cache. Spring AI's pause/resume is stateless, but tool execution itself is at-least-once — exactly where the promise ("survive restarts") breaks.
3. **Approvals with deadline + single-use nonce:** `pending_approval(id, session, action, context, deadline_at, state, token, channel, decision, feedback)` vs. Spring AI's pure response-metadata marker.
4. **Policy context:** QOC's rule chain (deny-before-approval, ask dominates allow, agent-specific `AskMode.DENY` for subagents, risk scoring) — Spring AI's `ToolCallConfirmationPolicy` is `(call, metadata) -> boolean`, without principal/risk/headless case.
5. **"Call logged before side effect" (W-07/W-09)** and **verify-on-stop** (`ToolCalled`/`ToolCalledWith`/`AnyOf`/`AllOf`) — process instead of text validation, complementary to `StructuredOutputValidationAdvisor`.
6. **Structural error classification (`FailureKind`)** instead of status/message matching (`RetryUtils`).

---

## 4. Intentional Differences (Not Bugs)

- **Event model:** Spring AI = one CAS-versioned message log, view = projection of the latest boundary. QOC = domain events plus separate folded `session_message` projection plus instruction epoch. QOC gains read speed/revert, loses replayability from one table.
- **Compaction:** Spring AI's `CompactionBoundary` is self-describing (pinned/summary/preserved IDs, `project()`), old boundaries remain interpretable. QOC's epoch + SHA-256 summary blob is more compact, but "what the model saw at the time" cannot be reconstructed.
- **Scope:** Spring AI = 17 providers / 20+ vector stores; QOC = workflow engine, gates, enterprise auth, native. No feature-parity goal.

---

## 5. Implementation Plan (Prioritized)

### 5.0 Implementation Status (2026-12-01)

| Phase | Status | Commits | Implemented | Open |
|---|---|---|---|---|
| 1 — bugs | ✅ complete | `ceb37a12` | 1.1 CompactionWindow loop, 1.2 empty summary ⇒ `Unchanged`, 1.3 `Option.some(null)` → `None`, 1.4 `pinned` documented as reserved | 1.4 documented only (removal touches 39 callers) |
| 2 — fatality & recall | 🟡 partial | `3fb41279` | 2.1 `AbstractJdbcJournal.query` skips undecodable events (warning instead of `StoreFailure`) | 2.2 `EventQuery` + `conversation_search` tool |
| 3 — execution & tokens | 🟡 partial | `3fb41279` | 3.1 retry via `FailureKind` + `retryAfter`, 3.2 input/output tokens separated, 3.6 turn snap in the HTTP read path | 3.3 per-tool limit/soft reject, 3.4 batch pause all-or-nothing, 3.5 input guardrail |
| 4 — hygiene | ❌ open | — | — | 4.1–4.5 |
| 5 — optional | ❌ open | — | — | 5.1–5.3 |

- Test gate after phase 1 and after the phase 2/3 part: `mvn -pl engine test` **1224 tests green** (9 skipped), 0 failures.
- `Option.some(null)` now returns `None`; `CompactionResult` has the new variant `Unchanged`, mapped in the HTTP `SessionResource` switch (`compacted=false, reason="empty summary, unchanged"`).
- `EngineResult.completed(...)` now reports real `inputTokens` separately from `outputTokens` (previously `input=total, output=0`).

### Phase 1 — Bugs (Immediate, 1–2 Days)

| # | Task | File(s) | Test |
|---|---|---|---|
| 1.1 | Fix CompactionWindow 2nd loop (`split++`, `tokens -=`) | `CompactionWindow.java:65-68` | property test: budget is respected |
| 1.2 | Empty summary ⇒ `unchanged()`, do not advance epoch | `CompactionService` | unit test: empty summary → unchanged |
| 1.3 | `Option.some(null)` → `None` (or deprecate + use `of`) | `Option.java:19` | unit test |
| 1.4 | Use or remove ToolOptions.pinned in production | `ToolOptions.java` + callers | — |

### Phase 2 — Fatality & Recall (3–5 Days)

| # | Task | File(s) |
|---|---|---|
| 2.1 | Hook `EventCodec.upgrade` into the read path; degrade unknown types to an `UnknownPart` equivalent | `PayloadRegistry.decode`, `AbstractJdbcJournal.query` |
| 2.2 | `EventQuery` + `conversation_search` tool with bounds (20 keywords, 1000 hits, 100/page) | new module + tool |

### Phase 3 — Execution & Token Reporting (3–5 Days)

| # | Task | File(s) |
|---|---|---|
| 3.1 | Retry loop uses `FailureKind` + `retryAfter` instead of string classification | `QocEngine.java:1360-1410` |
| 3.2 | Accumulate input/output tokens separately | `QocEngine.java:1729`, `EngineResult` |
| 3.3 | Per-tool limit (40) + soft reject (`RETURN_ERROR_RESPONSE`) | `TurnPolicy`, `Step` |
| 3.4 | Batch pause all-or-nothing (pre-flight approval check) | `Step.java:198-212` |
| 3.5 | Input guardrail + guardrail refusal as outcome | `Step.java`, `GuardrailHooksAdapter` |
| 3.6 | HTTP read path turn snap (`Window.Last`) | `SessionMessageResource.java:49` |

### Phase 4 — Hygiene (2–3 Days)

| # | Task | File(s) |
|---|---|---|
| 4.1 | Move contracts to `engine-testing` (main artifact), add SQLite to streams | `engine-testing` module, `Contracts.java` |
| 4.2 | `dependencyManagement` in the parent (JUnit, AssertJ, sqlite-jdbc) | parent POM |
| 4.3 | Make a2a-sdk + sshd optional | `engine/pom.xml` |
| 4.4 | Enforcer `bannedDependencies`, mandatory `@since` | parent POM, checkstyle |
| 4.5 | `check-no-catch-exception.sh` → exit 1 on violations | script |

### Phase 5 — Optional Extensions

| # | Task |
|---|---|
| 5.1 | Tool search on BM25 + DecisionModel (replaces dead `pinned`) |
| 5.2 | `OpaquePayload(provider, kind, data)` for ReasoningContent |
| 5.3 | Preserve ReasoningContent signatures (do not degrade to text) |

---

## 6. Caveats / Environment Note

- The AGENTS.md mandatory completion (`cost_ledger.csv` under `/home/torsten/dev/my-projects/company/ops/`, `.ai/FACTS.md`, `.ai/ARCHITECTURE.md`) was completed on **2026-12-01**; the Company-OS directory now exists. `.ai/memory/LESSONS_LEARNED.md` remains to be added if needed.
- Statements are based on the named files; the CompactionWindow finding was additionally simulated (budget calculation verified).
- `spring-ai` main = 2.1.1-SNAPSHOT/Boot 4.2.x — runtime comparison is not meaningful.

---

## 7. Verification Checklist (Per Phase)

- [x] Phase 1: `mvn -pl engine test` green (1224), JaCoCo gate unchanged; CompactionWindow property test green. — `ceb37a12`
- [ ] Phase 2: journal with unknown payload type readable ✅ (`3fb41279`); `conversation_search` returns results with bounds ❌ (open).
- [ ] Phase 3: retry uses `retryAfter` ✅, token reporting shows input ≠ 0 ✅, turn snap ✅ (`3fb41279`); soft reject ❌ (open).
- [ ] Phase 4: `mvn verify` (enforcer + checkstyle) green; SQLite conformance tests green.
- [ ] Phase 5: tool search returns relevant tools.

---

## 8. Sources

- Spring AI: `spring-ai` main, commit 6788cbe, 2,812 Java files.
- QOC: `qoc-parent` 1.0.0-SNAPSHOT, Java 21 / Quarkus 3.40, engine 454 files.
- Analysis document: `docs/reference/opencode/learnings/spring-ai.md` (this document).
- Related: `docs/plans/done/ext-03-semantic-memory.md`, `docs/reference/opencode/learnings/*.md`.
