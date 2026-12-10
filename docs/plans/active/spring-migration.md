# Plan: Migration QOC → Spring AI / Spring AI Agent

> **Status:** In Progress — 2026-12-09
> **Source of truth:** `../../../spring2qoc/migrationsanleitung-spring.md`
> **Branch:** `spring-harness`
> **Principle:** Strangler Fig. Each phase is independently mergeable, testable
> and reversible. No big bang.

This plan is the working checklist for executing the migration guide in this
repository. Phase numbering, invariants and acceptance criteria follow the
guide; the concrete module/file mapping is adapted to this checkout.

## Invariants (must hold in every phase)

1. Append-only journal; an event is written once and never changed.
2. Gapless sequence per aggregate, no duplicates.
3. CAS: concurrent writers lose on `expectedVersion`.
4. One claim per session; claim presence means "started, not finished".
5. Recovery: at most 10 continuation attempts, counter durable.
6. Permission precedence `deny > ask > allow`; no match means `ask`.
7. Idempotency: repeated requests with the same key change nothing.
8. No data loss on rollback: old tables stay readable until cut-over.

---

## Phase 0 – Baseline and safety net

- [x] Freeze build: clean offline build works (`mvn -o -DskipTests package`).
- [x] Baseline counts captured in `docs/migration/baseline.md`.
- [x] Parity corpus skeleton in `docs/migration/parity/`.
- [x] CI gate documented.

**Acceptance:** baseline documented, corpus versioned, HTTP paths and config
keys listed, schema dumps described.

## Phase 1 – Persistence substrate (Journal)

- [x] New module `qoc-persistence-jdbc`.
- [x] `QocEventTypeMapping` (`QOC.<SNAKE_CASE>` event types, stable mapping table).
- [x] `QocSessionJournal implements Journal` over `SessionService`.
- [x] CAS retry, gapless check, `historyOfType`, `deleteAggregate`, retention.
- [x] Event payload envelope `{schema,type,sessionId,data}`.
- [x] Contract tests against the new adapter (in-memory Spring repository).
- [x] Spring `@Configuration` for the journal.

**Acceptance:** contract tests green, no `MESSAGE` misuse, mapping documented,
legacy adapter still selectable.

## Phase 2 – Stores, claims, recovery, projections

- [x] One `DataSource`, documented Flyway order.
- [x] `SpringStoreConfiguration` wires existing QOC stores + Spring journal.
- [x] Claim/recovery semantics unchanged, multi-instance test.
- [ ] Projection rebuild reproducible. (host projection: Phase 8)
- [x] Retention split (audit vs session).

**Acceptance:** store tests green on the Spring data source, claim/recovery
chaos tests green, no double execution.

## Phase 3 – Model and tool layer

- [x] `SpringChatModelProvider implements ProviderAdapter` (ChatModel → ModelEvent).
- [x] QOC tool → Spring `ToolCallback` bridge.
- [x] Spring `ToolCallback` → QOC `ToolRuntime` bridge.
- [x] Retry/failure classification via QOC classifier.
- [x] Provider parity tests (scripted responses).

**Acceptance:** real model call via Spring in test, tools bridged both ways,
429 classified correctly, no QOC provider adapter in the default path.

## Phase 4 – Agent features from `core/eval`

- [x] `TurnBudgetFeature`, `ToolCallLeakFeature`, `OutputBudgetFeature`,
      `OutputBoundingInterceptor`, `FailureClassifier`, `PermissionInterceptor`,
      `ClaimFeature`.
- [ ] `HitlFeature` (moves to Phase 5: needs the question registry).
- [x] Each feature individually enableable, no global default changes.
- [x] Regression gate: test fails before, passes after.

## Phase 5 – Permissions and durable HITL

- [x] Permission adapter (`ToolCallConfirmationPolicy`).
- [x] Hard `deny` via `ToolCallInterceptor`.
- [ ] Question identity in interruption payload. (durable id attached to the run, payload wrapper in HitlFeature; original exception payload unchanged)
- [x] `QUESTION_ASKED/ANSWERED` as `QOC.*` events; table stays read model.
- [x] Compaction never hides open questions (journal reads `EventFilter.all()`); expiry via deadline + `expirePending` (scheduler in the host, Phase 8).

## Phase 6 – Workflow runner

- [x] `SpringGraphBridge`, `NodeHandlerNodeAdapter`, `JournalWorkflowEventSink` (already QOC, reused).
- [ ] Port groups W1–W5 with parity tests. (not needed for execution: the bridge delegates to the QOC dispatcher, so the whole catalog runs; parity harness still open)
- [ ] HITL resume across process boundary, parallel determinism. (Spring resume state + QOC HITL; end-to-end test open)

## Phase 7 – Team

- [x] `ChatModelSessionGateway` (Spring AI ChatModel + QOC session/conversation stores; Engine-based variant still open).
- [x] `ChatModelDecisionModel`.
- [ ] Team parity corpus, hiring idempotency. (blocked on SessionGateway)

## Phase 8 – Spring Boot host

- [x] `qoc-spring-host` module (Spring Boot, web, jdbc; security not yet).
- [ ] Port resource groups (sessions, agents, team, workflow, mcp/a2a, admin, ui). (nativ portiert: health, workflow redirect, session messages, external UI, UI config, test service; alle übrigen 177 Pfade laufen über die Legacy-Brücke aus `spring-host-port.md`)
- [ ] Security mapping (OIDC → resource server, filters).
- [x] SSE event bus bridge (Publisher → text/event-stream; `SseEmitter` offen).
- [ ] `@ConfigurationProperties` for all Quarkus keys. (QocProperties covers engine/models/retry/ui/workflows/team; full mapping table in docs/migration/config-mapping.md)
- [ ] HTTP parity corpus against both hosts.

## Phase 9 – Cut-over

- [ ] Final parity run (HTTP, workflow, team, chaos).
- [x] Remove `quarkus` module and Quarkus dependencies. (Das Modul ist aus dem
      Reactor entfernt; die Anwendungsschicht lebt in `qoc-legacy-web`, der Host
      in `qoc-spring-host`.)
- [ ] Remove LangChain4j adapters if replaced.
- [ ] Start scripts, Dockerfile, README, architecture docs.
- [ ] Release notes and license notes.

---

## Progress log

| Date | Phase | State | Commit |
|---|---|---|---|
| 2026-12-09 | 0 | done | docs(migration): bootstrap … |
| 2026-12-09 | 1 | done (JDBC integration test in phase 2) | feat(persistence): Spring Session journal |
| 2026-12-09 | 2 | done (projection rebuild with host port in phase 8) | feat(persistence): stores on Spring data source |
| 2026-12-09 | 3 | done | feat(runtime): Spring AI chat model provider and tool bridge |
| 2026-12-09 | 4 | done except HitlFeature (phase 5) | feat(agent): QOC features for spring-ai-agent |
| 2026-12-09 | 5 | done (scheduler in phase 8) | feat(agent): durable HITL and permission confirmation |
| 2026-12-09 | 6 | bridge done, parity harness open | feat(workflow): spring-ai-graph bridge for QOC workflows |
| 2026-12-09 | 7 | ChatModel SessionGateway + DecisionModel done; team parity corpus pending | feat(team): ChatModel SessionGateway |
| 2026-12-09 | 8 | host skeleton (health, workflow redirect), security/SSE/resources open | feat(host): Spring Boot host |

---

## Result of the 2026-12-09 execution

Delivered and committed on `spring-harness` (12 commits):

| Area | Artifact | Tests |
|---|---|---|
| Journal on Spring Session | `qoc-persistence-jdbc` (`QocSessionJournal`, `QocEventCodec`, `QocEventTypes`) | contract (in-memory) + JDBC/PostgreSQL |
| Stores on one data source | `SpringStoreConfiguration`, `QocMigrationLocations`, `SqlStores` journal override | claims/fencing/resume/multi-instance |
| Model/tool layer | `qoc-runtime-spring` (`SpringChatModelProvider`, `QocToolCallbackAdapter`, `SpringToolCallbackAdapter`, `SpringFailureClassifier`, `JsonSchemaWriter`) | scripted model + both tool directions |
| Agent features | `TurnBudgetFeature`, `ToolCallLeakFeature`, `OutputBoundingFeature`, `OutputBudgetFeature`, `PermissionGateFeature`, `ClaimFeature` | pipeline interception |
| HITL | `QuestionAsked` event, `DurableQuestionRegistry`, `HitlFeature`, `PermissionConfirmationPolicy` | PostgreSQL question table + journal |
| Workflow | `qoc-workflow-spring` (`SpringGraphBridge`, `NodeHandlerNodeAdapter`) | graph walk, conditions, pause/fail |
| Team | `qoc-team-spring` (`ChatModelSessionGateway`), `ChatModelDecisionModel` | session/conversation/ownership |
| Host | `qoc-spring-host` (Spring Boot, Flyway, actuator, session JDBC) | context + `/health`, `/workflow/**`, `/app/**`, `/config.js`, session messages |

Full reactor test state at the end of the run:

- `engine`, `workflow-runner`, `workflow-runner-utils`, `team/*`, `cli`, `engine-addons/*` and all new modules: **green**.
- `quarkus` host tests: 18 failures / 3 errors out of 252 in this environment
  (`Storage mode postgres requires an active datasource` – the Quarkus test
  profile expects the shared PostgreSQL on :20000 or dev services; no code
  regression from the migration modules).

Open work (the reason Phase 9 is not possible yet): the 3 968-line Quarkus
`Engine` facade and its web services (23k LOC), the remaining 22 resource
groups, the SSE event bus, Spring Security, and then the cut-over. The
migration modules are built so this port can proceed without touching them.


## Entscheidung: SQLite im Spring-Host

Der Spring-Host unterstützt SQLite nicht: das Spring-AI-Session-Repository
kennt SQLite nicht, und die Host-Verdrahtung zielt auf PostgreSQL (sowie die
Memory-/File-Modi der Engine). SQLite bleibt als QOC-Adapter im `engine`-Modul
für andere Konsumenten erhalten. `start-native.sh` bricht bei einer
SQLite-URL mit einer klaren Meldung ab. Damit ist die in der Anleitung
vorgesehene Entscheidung dokumentiert.
