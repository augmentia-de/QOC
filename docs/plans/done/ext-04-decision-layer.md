# Extension: Decision layer (engine-wide decision layer)

**Purpose:** QOC uses decision models only in the workflow runner (`classify` node). Routing, relation judgements, risk and context sufficiency have no general, engine-wide decision path and fall back to the LLM or are hard-coded. This extension turns decision models into an optional, engine-wide port, reuses the existing `/v1/systemone` client and enables Flide as a self-hosted backend.

**Gain:** Faster and cheaper decisions (routing, triage, prompt relation, risk, answerability) on a specialised decision model instead of the large chat LLM. Flide can serve as a self-hosted drop-in without code changes. Disabled by default; on failure, falls back to existing behaviour.

---

## 1. Principle: optionality

- Default `engine.decision.enabled=false`.
- The decision model is a **port**, not a mandatory path. Disabled = all consumers fall back to existing behaviour (NoOp/LLM).
- Fail-open by default: a decision-model outage blocks no turn. A `failClosed` mode is deliberately not implemented.
- The port is framework-neutral and testable (fake adapter for tests).

## 2. Port

`core/port/runtime/DecisionModel`:

```java
public interface DecisionModel {
    DecisionResult decide(DecisionRequest request);
    default boolean isAvailable() { return true; }
}
```

- `DecisionRequest(taskType, question, questions, context, options)`.
- `DecisionResult(taskType, answer, answers, probabilities, margin, noul, latencyMillis)` with `confidence()`.
- Null/unavailable = `NoOpDecisionModel` (`isAvailable() == false`, `noul = true`); the consumer decides the fallback.

Adapter: `runtime/provider/client/TypeSafeDecisionAdapter` (HTTP, `/v1/systemone`, uses `core.json.Json`, no Jackson). Flide uses the same adapter (only `baseUrl`/`model` differ); a separate `FlideDecisionAdapter` is not needed. `OllamaDecisionAdapter` is optional and not implemented.

## 3. Reuse existing infrastructure

- `TypeSafeDecisionClient` (already in the workflow runner) speaks `/v1/systemone`. The logic was generalised into `runtime/provider/client/TypeSafeDecisionAdapter`; the workflow-runner delegation is still open (D2/F5).
- Flide serves the same API → **no new code**, only configuration (`baseUrl`, `model`).
- The `classify` node stays unchanged; it uses the same port (once the workflow runner later delegates).

## 4. Consumers (opt-in, all fail-safe)

| Consumer | Location | Current behaviour | With decision layer |
|---|---|---|---|
| **Triage** | `runtime/resilience/TriageService` | LLM-based or NoOp | Decision model for retry classification |
| **Loop detection** | `runtime/resilience/LoopDetector` | Heuristic | Optional decision-model confirmation |
| **Prompt relation** | `runtime/session/core/Admission` or new `PromptRelationClassifier` | hard-coded STEER/QUEUE | Classification supplement/correction/independent/cancel/status |
| **Permission risk** | `runtime/permission/engine/PermissionEngine` | Rule chain | Optional risk scoring for ASK escalation |
| **Context sufficiency** | `runtime/context/ContextBuilder` + preflight | none | `check_answerable`-style check |
| **Triage/verify-on-stop** | `runtime/resilience/*` | LLM | Decision model |

Each consumer checks `DecisionModel != null` and otherwise falls back to existing behaviour.

## 5. Prompt-relation router (L-06)

- New optional stage on prompt admission.
- Mapping onto existing QOC semantics:
  - `supplement`/`correction` → `STEER`
  - `independent` → `QUEUE`
  - `cancel` → `interrupt`
  - `status` → immediate progress answer without a new turn
- Decision model with confidence; below the threshold QOC falls back to today's behaviour (no silent reinterpretation).
- New event `PromptRelationClassified` (model, confidence, chosen delivery). No new source of truth.

## 6. Where in QOC

| Location | Change | Status |
|---|---|---|
| `core/port/runtime/DecisionModel` | **New** (optional, null = NoOp). | ✅ |
| `core/model/` | `DecisionRequest`, `DecisionResult`, `PromptRelation`, `SessionEvent.PromptRelationClassified`. | ✅ |
| `runtime/provider/client/` | `SystemOneHttpClient` (shared transport), `TypeSafeDecisionAdapter`. `FlideDecisionAdapter` is dropped (config-only). | ✅ |
| `runtime/resilience/` | `DecisionTriageService`, `DecisionLoopDetector`; engine-core wiring. `DecisionPreflightChecker` removed. | ✅ |
| `runtime/session/core/` | `Admission`/`SessionService.setDecisionModel(...)`; routing in `Engine.runPrompt` (D7). | ✅ |
| `runtime/permission/engine/` | `PermissionEngine.isHighRisk(...)` + `decide()` escalation. | ✅ |
| `runtime/context/` | `ContextBuilder.isAnswerable(...)` + `prepare()` system block. | ✅ |
| `workflow-runner/` | `classify` node uses the same HTTP transport; mapping stays separate. | ✅ |
| `runtime/QocEngine` | Wiring of the optional port + wrapping of resilience components + `classifyPromptRelationDetailed`. | ✅ |
| Tests | `DecisionConsumerTest`, `TypeSafeDecisionAdapterTest`, `SystemOneHttpClientTest`, `EventCodecTest`, `QocEngineTest`; bake-off (E1), replay (E2). | ✅ unit tests; ❌ E1/E2 |

## 7. Configuration

The code follows the existing convention `engine.*` (not `qoc.*`). The original plan names are assigned for completeness:

| Plan (original) | Implemented (`@ConfigProperty`) | Status |
|---|---|---|
| `qoc.decision.enabled` | `engine.decision.enabled` | used |
| `qoc.decision.baseUrl` | `engine.decision.base-url` | used |
| `qoc.decision.model` | `engine.decision.model` | used |
| `qoc.decision.timeout` | `engine.decision.timeout-seconds` | used |
| — | `engine.decision.api-key` | used (fallback `TYPESAFE_API_KEY`) |
| — | `engine.decision.max-retries` | used |
| `qoc.decision.promptRelation.enabled` | `engine.decision.prompt-relation.enabled` | used (D7) |
| `qoc.decision.promptRelation.threshold` | `engine.decision.prompt-relation.threshold` | used (D7) |

**No longer present:** `engine.decision.backend` (Flide is the same adapter with a different `base-url`) and `engine.decision.fail-closed` (the adapter is deliberately always fail-open).

**Recommended environment variables:** SmallRye maps `engine.decision.*` automatically to:
`ENGINE_DECISION_ENABLED`, `ENGINE_DECISION_BASE_URL`, `ENGINE_DECISION_MODEL`,
`ENGINE_DECISION_API_KEY`, `ENGINE_DECISION_TIMEOUT_SECONDS`, `ENGINE_DECISION_MAX_RETRIES`,
`ENGINE_DECISION_PROMPT_RELATION_ENABLED`, `ENGINE_DECISION_PROMPT_RELATION_THRESHOLD`.
The values are documented in `.env.example`; the local `.env` (not committed)
contains the active Ollama values.

**Local Ollama/tev1** (the model must serve `/v1/systemone`; `tev1:4b` has the
`decision` capability):
```bash
ENGINE_DECISION_ENABLED=true
ENGINE_DECISION_BASE_URL=http://127.0.0.1:11434
ENGINE_DECISION_MODEL=tev1:4b
ENGINE_DECISION_MAX_RETRIES=0
ENGINE_DECISION_TIMEOUT_SECONDS=60
ENGINE_DECISION_PROMPT_RELATION_ENABLED=true
ENGINE_DECISION_PROMPT_RELATION_THRESHOLD=0.7
```

**Smoke test against the real model** (opt-in; skipped without
`ENGINE_DECISION_ENABLED=true`):
```bash
ENGINE_DECISION_ENABLED=true \
ENGINE_DECISION_BASE_URL=http://127.0.0.1:11434 \
ENGINE_DECISION_MODEL=tev1:4b \
mvn -pl engine test -Dtest=OllamaDecisionSmokeTest
```
The test checks `prompt_relation` (choice), `answerable`, `permission_risk` and
`triage` against the running model and prints the `DecisionResult`s.

**Note:** `prompt_relation` is sent as a choice question with the five relations
(`SUPPLEMENT`, `CORRECTION`, `INDEPENDENT`, `CANCEL`, `STATUS`). A yes/no
question would only yield `yes`/`no` and could not represent a relation.

## 8. Flide as a backend (L-01)

- Flide serves `/v1/systemone` → same client, different `baseUrl` + `model`.
- No new code; only configuration + overlay `deploy/docker-dev/docker-compose.flide.yml` (profile `flide`, `FLIDE_IMAGE`).
- Bake-off (E1): accuracy, p50/p95, throughput, cost, operations against TypeSafe and Ollama/tev1.

## 9. What to compare exactly

- **E1 decision-backend bake-off:** 200–500 QOC decisions, golden labels, three backends, metrics accuracy/F1, p50/p95, throughput, cost, failure behaviour. Decision rule: Flide optional if accuracy is at most 2 percentage points worse and p95 no worse.
- **E2 prompt-relation replay:** 100–200 multiple requests, labels, decision model vs. heuristic vs. today's behaviour. Decision rule: adopt only if false-STEER < 2 %.

## 10. Risks

- Latency on prompt admission (decision call before delivery).
- Wrong classification leads to wrong delivery (false-STEER disturbs running turns).
- Cost at high turn volume.
- Decision-backend outage → fallback must be robust (fail-open default).

## 11. Non-goals

- No replacement of the chat LLM (decision models are for decisions, not generation).
- No Python/PyTorch inference in the JVM process (HTTP-only).
- No automatic routing without a confidence threshold and fallback.
- No change to the existing `classify` node behaviour (backend swap optional only).
- No multi-model orchestration in phase 1 (one backend per deployment).

---

## Implementation status (verified 2026-11-22)

**Fully implemented and effective in the behaviour path:**
- **D1** – Quarkus config (`engine.decision.*`) + wiring: `Engine.java` builds `TypeSafeDecisionAdapter` (or `NoOpDecisionModel`) and passes it via `ExtensionPorts` to `QocEngine.create`.
- **D2** – Shared transport: `runtime/provider/client/SystemOneHttpClient` encapsulates URL, auth, custom header, timeout, retry and 4xx behaviour. `TypeSafeDecisionAdapter` and the workflow-runner `TypeSafeDecisionClient` use it; the respective request/response mapping stays deliberately separate (engine: `DecisionRequest`/`DecisionResult`; workflow runner: rich `classify` config + normalised map).
- **D4** – `DecisionTriageService`: consults `DecisionModel` (`taskType=triage`), falls back to delegate (`LlmTriageService`/`NoOpTriageService`) on error/unavailable.
- **D5** – `DecisionLoopDetector`: heuristic first; on trigger the model confirms/vetoes (`taskType=loop_check`); error → heuristic.
- **D7** – Prompt-relation router in the admission path (`Engine.runPrompt`): with `engine.decision.prompt-relation.enabled=true` and an active session, `QocEngine.classifyPromptRelationDetailed(...)` classifies; `confidence >= threshold` → `SUPPLEMENT`/`CORRECTION`/`INDEPENDENT` = `QUEUE` (STEER is prepared but the synchronous `runPrompt` path does not consume the inbox), `CANCEL` = `QocEngine.interrupt(...)`, `STATUS` = last assistant answer without a new turn; `UNKNOWN`/below threshold = previous behaviour. Event `SessionEvent.PromptRelationClassified` is written.
- **D8** – `PermissionEngine.decide(...)`: on `Ask` and `isHighRisk(...)` → `Denied("high risk (decision model)")`; `Allowed`/`Denied` stay unchanged.
- **D9** – `ContextBuilder.prepare(...)`: on `step == 0`, existing query and `isAnswerable(...) == false` a system block (`ANSWERABILITY_PROMPT`) is added; no block without a query.
- **Engine core wiring** – `QocEngine.create` wraps `LoopDetector`/`TriageService` with the decision wrappers and sets `ContextBuilder.setDecisionModel(...)`.

**Done / removed:**
- **D6** – `DecisionPreflightChecker` was removed. Preflight checks provider/DB/workspace; answerability belongs to D9/`ContextBuilder`.
- **D3** – Flide is config-only; overlay `deploy/docker-dev/docker-compose.flide.yml` with profile `flide` and `FLIDE_IMAGE`.

**Open:**
- **F9** – Bake-off E1/E2 (real backends + golden labels; not part of this work package).
- **`engineering/core.md` (A10)** – not yet extended with the decision-layer packages (ArchUnit rule is present).

**Configuration (effective):**
- `engine.decision.enabled`, `engine.decision.base-url`, `engine.decision.model`, `engine.decision.api-key`, `engine.decision.timeout-seconds`, `engine.decision.max-retries`, `engine.decision.prompt-relation.enabled`, `engine.decision.prompt-relation.threshold`.
- Removed: `engine.decision.backend` (Flide = same adapter + `base-url`) and `engine.decision.fail-closed` (not implemented, always fail-open).

**Tests/coverage:**
- `DecisionConsumerTest` (triage/loop/permission/context/admission/SessionService)
- `TypeSafeDecisionAdapterTest`, `SystemOneHttpClientTest` (HTTP success, 4xx/5xx, retry, custom header, URL normalisation, parse errors, truncation)
- `EventCodecTest` (`PromptRelationClassified` round-trip), `QocEngineTest` (`decisionModel()`, `classifyPromptRelation(...)`, `classifyPromptRelationDetailed(...)`)
- Engine: 1262 tests, 0 failures, 9 skipped (5 of them Ollama smoke tests); JaCoCo 80.00 %.

## Todos with status

### Todo D1 – Quarkus config + wiring — **DONE**
- **Properties:** `engine.decision.enabled`, `engine.decision.base-url`, `engine.decision.model`, `engine.decision.api-key`, `engine.decision.timeout-seconds`, `engine.decision.max-retries`.
- **Where:** `quarkus/.../Engine.java` startup.
- **How:** `DecisionModel dm = enabled ? new TypeSafeDecisionAdapter(baseUrl, model, apiKey, timeout, maxRetries) : new NoOpDecisionModel();` → `ExtensionPorts(..., dm, ...)`.

### Todo D2 – generalise TypeSafe client — **DONE**
- `runtime/provider/client/SystemOneHttpClient` is the shared HTTP transport.
- `TypeSafeDecisionAdapter` (engine) and `TypeSafeDecisionClient` (workflow runner) use it.
- The mapping stays separate because the workflow runner supports richer question types and output mapping.

### Todo D3 – Flide backend (config-only) — **PARTIAL (bake-off open)**
- Flide works via `engine.decision.base-url` + `engine.decision.model` with the same adapter.
- Overlay `deploy/docker-dev/docker-compose.flide.yml` (profile `flide`, `FLIDE_IMAGE`).
- **Open:** bake-off E1.
- **E1 decision rule:** Flide optional if accuracy ≤ 2 percentage points worse and p95 no worse than TypeSafe.

### Todo D4 – TriageService uses DecisionModel — **DONE**
- `DecisionTriageService` implements `TriageService`; consults `DecisionModel` (`taskType=triage`), fallback to delegate on error/unavailable.
- Engine-core wiring in `QocEngine.create`.

### Todo D5 – LoopDetector uses DecisionModel — **DONE**
- `DecisionLoopDetector`: heuristic first; on trigger `DecisionModel.decide("loop_check", ...)`.
- Semantics: model `NO`/`FALSE` → veto (no loop); otherwise confirmation. Error → heuristic (fail-open).

### Todo D6 – PreflightChecker uses DecisionModel — **REMOVED**
- `DecisionPreflightChecker` was removed. Preflight checks provider/DB/workspace, not answerability.
- Answerability is now implemented in D9/`ContextBuilder.prepare`.

### Todo D7 – prompt-relation router in admission — **DONE (without STEER)**
- **Where:** `Engine.runPrompt` (admission/delivery path), `QocEngine.classifyPromptRelationDetailed(...)`, `QocEngine.interrupt(...)`.
- **Mapping:** `SUPPLEMENT`/`CORRECTION`/`INDEPENDENT` → `QUEUE`; `CANCEL` → `interrupt`; `STATUS` → last assistant answer; `UNKNOWN`/below threshold → previous behaviour.
- **Limitation:** real `STEER` requires the running turn to consume delivered inbox items between steps. The synchronous `runPrompt` path does not do that; a STEER item would be delivered and removed without being processed. Hence `SUPPLEMENT`/`CORRECTION` stays `QUEUE` for now.
- **Event:** `SessionEvent.PromptRelationClassified` (registered in `EventCodec`, `NativeReflectionConfig`).
- **Note:** `Admission`/`SessionService.setDecisionModel(...)` remains as a subordinate hook; the routing decision lives in `runPrompt` because the `Delivery` is set there.
- **Replay test (E2):** 100–200 multiple requests, labels, false-STEER < 2 % (open, F9).

### Todo D8 – PermissionEngine risk scoring — **DONE**
- `PermissionEngine.isHighRisk(...)` (fail-open, `false` on error/unavailable).
- `PermissionEngine.decide(...)` escalates `Ask` on high risk to `Denied`; `Allowed`/`Denied` stay unchanged.

### Todo D9 – ContextBuilder answerability — **DONE**
- `ContextBuilder.isAnswerable(...)` (fail-open, `true` on error/unavailable).
- `ContextBuilder.prepare(...)` adds a system block (`ANSWERABILITY_PROMPT`) on `step == 0`, existing query and `false`.
- **Caution:** additional decision call per turn; watch latency/cost budget.

## Open follow-ups (prioritised)

### F1 – activate D7 in the admission path (prompt-relation router) — **DONE (without STEER)**
- Implemented in `Engine.runPrompt` (admission/delivery path), incl. `PromptRelationClassified` event.
- Previous behaviour is preserved below the threshold.
- Real `STEER` stays open until the turn loop consumes the inbox between steps; until then `QUEUE`.

### F2 – integrate D8 into `PermissionEngine.decide()` — **DONE**
- `Ask` + high risk → `Denied`; no change to `Allowed`/`Denied`.
- Fail-open on model error.

### F3 – integrate D9 into `ContextBuilder.prepare()` — **DONE**
- Answerability check only on `step == 0` and existing query; result is an additional system block.

### F4 – correct or remove D6 semantically — **DONE**
- `DecisionPreflightChecker` removed; preflight stays `DefaultPreflightChecker`.

### F5 – delegate D2 in the workflow runner — **DONE (transport)**
- `SystemOneHttpClient` is the common HTTP layer.
- The mapping stays separate because the workflow runner supports richer question types and output mapping.

### F6 – clean up unused config — **DONE**
- `engine.decision.backend` and `engine.decision.fail-closed` removed.
- `engine.decision.prompt-relation.enabled`/`threshold` are now read.

### F7 – Flide Docker Compose profile — **DONE**
- `deploy/docker-dev/docker-compose.flide.yml` (profile `flide`, `FLIDE_IMAGE`).

### F8 – ArchUnit/layering — **DONE**
- `providerClientsAreLeafAdapters` in `ArchitectureTest`.
- `engineering/core.md` (A10) remains as a documentation follow-up.

### F9 – bake-off E1/E2 — **OPEN (infrastructure)**
- **What:** E1 (200–500 decisions, three backends, accuracy/p50/p95/throughput/cost) and E2 (100–200 multiple requests, false-STEER < 2 %).
- **Prerequisite:** real backends + golden labels.

## Insights for independent implementation

- **`/v1/systemone` is the common API.** TypeSafe and Flide serve the same format. One adapter suffices; backend switching is config-only. Bake-off (E1) decides the default.
- **Fail-open by default.** A decision-model outage must not block a turn. `NoOpDecisionModel` returns `noul=true` + empty answers; consumers check `isAvailable()` or confidence. `failClosed` is deliberately not implemented.
- **Prompt relation must have a confidence threshold.** Below the threshold, fall back to today's behaviour (no silent reinterpretation). False-STEER is expensive (disturbs running turns).
- **`PromptRelationClassified` as a `SessionEvent` variant.** `Payload` is sealed on `SessionEvent`; a separate event would open the model. There are no exhaustive `SessionEvent` switches, so the new variant is uncritical. It is registered in `EventCodec` and `NativeReflectionConfig`.
- **Shared HTTP transport instead of shared mapping.** `SystemOneHttpClient` shares URL/auth/retry/4xx; the mapping stays separate because the workflow runner needs richer question types and output mapping.
- **Cost/latency budget** must be measured before rollout (E1, E2). Decision calls per turn accumulate; D9 only checks on `step == 0`.
- **Tests:** E1 (backend bake-off), E2 (prompt-relation replay). At least false-STEER < 2 % and p95 ≤ TypeSafe.
- **Quarkus wrapper alone is not enough.** `QocEngine.create` builds the resilience components internally from `EngineConfig`. The decision wrappers must sit there (engine core); the Quarkus-side instances are separate objects for the HTTP layer.
- **Hooks are active on the main paths.** D7 in `Engine.runPrompt`, D8 in `PermissionEngine.decide`, D9 in `ContextBuilder.prepare`. D6 was removed because preflight does not semantically fit answerability.
- **Config naming drifts.** The plan uses `qoc.decision.*`, the code `engine.decision.*`. The table in §7 is the binding mapping.