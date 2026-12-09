# Learnings for QOC from seven agent, graph and inference projects

**Status:** 22 November 2026
**Read:** `qoc/README.md`, `qoc/docs/meta/STATUS.md`
**Additionally consulted:** `docs/meta/ROADMAP.md`, `docs/meta/STATUS.md`, `docs/meta/ROADMAP.md`, `docs/reference/opencode/learnings.md`, `docs/plans/done/typesafe-decision-model-integration.md`, ports and contracts in the engine code
**Project basis:** `REPOS.md` with the analysis of the seven repositories
**Analysed projects:** git-ontology-agent, Flide, Omnigraph, kagent, SelfGraph, TrustGraph, OpenComputer

---

## 0. Executive summary

QOC is already well ahead of most references: pure Java core, event log as truth, SQLite/PostgreSQL, claims, a durable session inbox model with `STEER`/`QUEUE`, snapshots/revert, compaction, subagents, MCP, A2A, a workflow runner with 16 node types, deny-by-default permissions and a `classify` node based on a decision model.

The seven projects therefore provide **no missing core function**, but references for four concrete gaps:

1. **Execution isolation:** QOC's tools run on the host. Permissions are not a sandbox.
2. **Provenance and data governance:** QOC has an event log and LLM trace, but no first-class model of which sources, context blocks and tool results influenced an answer, and no data filtering below the tool level.
3. **Semantic long-term memory:** QOC has session history, instructions and compaction, but no cross-session, versioned knowledge graph.
4. **Decision layer:** QOC uses decision models only in the workflow runner (`classify`). For routing, relation judgements, risk and context sufficiency there is no general, engine-wide decision path yet.

### Top 5 recommendations

| # | Recommendation | Source | Why first? |
|---|---|---|---|
| 1 | **Flide as an optional backend for the existing `classify` node** | Flide | QOC already speaks `/v1/systemone`; Flide is a possible self-hosted drop-in. Very small effort, well measurable. |
| 2 | **Provenance for context and answers** | TrustGraph, git-ontology-agent | Makes QOC auditable and explainable without replacing the event log. |
| 3 | **Container sandbox behind the existing ports** | OpenComputer | Closes the largest security gap when executing agent code. |
| 4 | **Prompt-relation router on `STEER`/`QUEUE`** | git-ontology-agent | Uses the existing inbox and improves multiple concurrent requests without new session semantics. |
| 5 | **Artifact store for large tool outputs** | Omnigraph | QOC has `ArtifactRef` and `tool_output`; object storage prevents DB growth. |

### What QOC should deliberately not adopt

- No Git/claim model as primary truth. The event log remains the truth.
- No graph DB, no RDF/OWL/SHACL and no Cedar policy as a core dependency.
- No Kubernetes CRDs as the primary configuration model.
- No Cloudflare-Workers/Slack stack in the core.
- No Python/PyTorch inference inside the Java process. Flide is connected over HTTP.
- No autonomous memory pipeline at this stage. First manual, curated memory and `RULES.md`, as recorded in the existing learnings document.

---

### Detailed implementation plans (four concrete gaps)

For each of the four gaps there is a separate file with a detailed description of where in QOC what can be implemented, with clean separation and optional character:

| File | Gap | Short description |
|---|---|---|
| `ext-01-execution-isolation.md` | Execution isolation | Optional per-session container sandbox behind existing ports (ProcessRunner/FileSystem/HttpTransport), egress policy, checkpoints. |
| `ext-02-provenance-governance.md` | Provenance & data governance | Optional provenance model (IDs/hashes, no RDF) + data-policy hook (allow/filter/deny) for tool outputs. |
| `ext-03-semantic-memory.md` | Semantic long-term memory | Optional `MemoryPort` with temporal facts, BM25+graph retrieval, `check_answerable`; manual first. |
| `ext-04-decision-layer.md` | Decision layer | Optional `DecisionModel` port, engine-wide consumers (triage, prompt relation, risk, answerability), Flide as backend. |

All four are disabled by default and can be switched on and off without core changes.

---

## 1. Evaluation framework

### 1.1 QOC baseline

| Area | Available today | Consequence for extensions |
|---|---|---|
| **Persistence** | Event log as truth, projections, claims, SQLite/PostgreSQL, Flyway V1–V12, 22 tables | New state must be event or projection, not a second notion of truth. |
| **Sessions** | Durable inbox with `STEER`/`QUEUE`, pause/resume, claims, resume counter, crash recovery, fork/tree, snapshots, revert | Relation judgements can build on the inbox; no new session engine needed. |
| **Tools** | Files, shell incl. PTY/background/timeout, search, web, skills, todos, questions, worktrees, MCP, A2A, email, remote shell, `submit_result` | New capabilities as tool or adapter, not a special path in the core. |
| **Permissions** | Deny-by-default, wildcards, last matching rule, `deny > ask > allow`, stored approvals, shell scanner, directory boundaries, OS hardening | Action rights are strong. Data and output rights are missing as their own layer. |
| **HITL** | Durable approval, approval URL, questions via UI/email, token/deadline/status | Good base for new gates (e.g. PR delivery, data release). |
| **Provider** | OpenAI-compatible, streaming, error classification, retry/backoff, budgets, cache affinity, LLM trace | Decision models belong in their own port or in the workflow runner, not in the chat provider. |
| **Workflows** | ReactFlow graphs, 16 node types, `classify`, GraphCompiler, versions with content hash, journal resume, recovery, ContextAssembler | New node types are the natural place for delivery, memory and policy steps. |
| **Interop** | MCP client, A2A client and optional A2A server, HTTP/SSE | kagent is the best comparison reference for A2A/MCP/OTel hardening. |
| **Observability** | SSE, OpenTelemetry, rotating LLM trace, token/cost accounting | Provenance and GenAI semantic conventions are the next steps. |
| **Deployment** | Docker JVM/native, systemd, ECS/Fargate, GCP/AWS docs | Helm/Kubernetes is missing; an operator is a strategic, not a core, decision. |
| **Memory** | Instructions, `AGENTS.md`/`CLAUDE.md`, `SYSTEM.md`, compaction, no vector or graph memory | Long-term memory is the largest conceptual gap, but not an immediate need. |
| **Sandbox** | Shell scanner, OS hardening, `docker-secure-shell` variant, remote shell | No per-session isolation, no egress policy, no environment snapshots. |

### 1.2 Filter criteria

An extension is only "sensible" if it:

1. **solves a real QOC pain** (production, security, cost, quality, audit),
2. **fits the architecture** (port/adapter, event log, pure core, Java 21),
3. is **not a duplicate** of existing QOC functions,
4. is **measurable** (experiment, clear success threshold),
5. remains **reversible** (optional adapter, configuration, no one-way door),
6. produces **no operational ballast** that contradicts QOC's "runtime, not platform" thesis.

### 1.3 Priority terms

- **Now:** after the existing P0 production blockers (durable approvals, idempotency, outcome algebra, recovery, compaction, prompt stability, limits, observability) and with small effort or high security gain.
- **Next:** clearly sensible, but medium effort or dependent on an experiment.
- **Later/observe:** strategically interesting, but no proven need yet.
- **Reject:** does not fit QOC's core or would dilute existing invariants.

---

## 2. Overall matrix

| ID | Extension | Source | QOC anchor | Benefit | Effort | Risk | Recommendation | Horizon |
|---|---|---|---|---|---|---|---|---|
| L-01 | Flide as decision backend | Flide | `TypeSafeDecisionClient`, `classify` | high | S | low | **Adopt, optional** | Now |
| L-02 | Provenance for context/answers | TrustGraph, git-ontology-agent | `Journal`, `LlmTrace`, HTTP API | high | M | medium | **Adopt** | Now |
| L-03 | A2A/MCP/OTel hardening | kagent | A2A server, MCP, OTel | high | S/M | low | **Adopt** | Now |
| L-04 | Container sandbox | OpenComputer | `ProcessRunner`, `FileSystem` | very high | M/L | medium | **Spike, then adopt** | Next |
| L-05 | Egress policy for tools | OpenComputer | `HttpTransport`, shell, MCP | high | M | medium | **Adopt** | Next |
| L-06 | Prompt-relation router | git-ontology-agent | `session_inbox`, `STEER`/`QUEUE` | medium | M | medium | **Adapt** | Next |
| L-07 | Artifact store (S3-compatible) | Omnigraph | `ToolOutputStore`, `ArtifactRef` | medium | M | low | **Adopt when DB grows** | Next |
| L-08 | Plan/apply for definitions | Omnigraph, kagent | `workflow_version`, `agent_definition`, CLI | medium | M | medium | **Adapt** | Later |
| L-09 | MemoryPort and answerability | SelfGraph, TrustGraph | `ContextBuilder`, new port | high | L | high | **Spike** | Later |
| L-10 | PR delivery workflow | OpenComputer | Workflow nodes, worktrees, saga | medium | S/M | low | **Adapt** | Later |
| L-11 | Helm/Kubernetes packaging | kagent | `deploy/` | medium | M | low | **Optional** | Later |
| L-12 | Data-policy hook | TrustGraph | `PermissionHook` | medium | M | medium | **Observe** | Later |
| L-13 | Agent templates/inheritance | kagent | `AgentDefinition` | low | M | low | **Observe** | Later |
| L-14 | Graph DB/RDF/Cedar in core | Omnigraph, TrustGraph | – | low | L | high | **Reject** | – |

**Most important insight:** QOC's biggest gains do not lie in more agent features, but in **isolation, provenance and a small, well-placed decision layer**. The graph and ontology projects are valuable as a thinking model and optional adapters, not as new core dependencies.

---

## 3. Project by project

### 3.1 git-ontology-agent

**What the project shows:** Every user request is a Git branch; the working state is a typed claim list with `depends_on`; a decision model classifies new messages as supplement, correction, independent, cancel or progress. Only dependent claims are recomputed, the merge follows type rules, and answers carry their origin.

**Relevance for QOC:** QOC already has `STEER`/`QUEUE` as a delivery model for messages during a running turn, but no semantic classification. There is session fork/tree, snapshots and revert, but no partial recomputation at claim level. The most valuable part is the **relation classification**, not the Git store model.

**Concrete extension L-06: prompt-relation router**

- New optional stage on prompt admission: `supplement`, `correction`, `independent`, `cancel`, `status`.
- Mapping onto existing QOC semantics:
  - `supplement`/`correction` → `STEER` into the running session,
  - `independent` → `QUEUE` as a new task,
  - `cancel` → `interrupt`/abort,
  - `status` → immediate progress answer without a new turn.
- Decision model with confidence; below the threshold QOC falls back to today's behaviour (no silent reinterpretation).
- New event `PromptRelationClassified` with model, confidence and chosen delivery; no new source of truth.
- No Git branch per request. The existing session and inbox structure remains.

**What to compare exactly:**

- QOC's `STEER`/`QUEUE` semantics against the five relations: which cases are already covered today, which are missing?
- Classification quality and latency on real QOC sessions; especially the **false-STEER rate**, because a wrong supplement disturbs a running turn.
- Behaviour with already executed tool calls: may a correction revise completed side effects? QOC has snapshots/saga-undo, but no claim invalidation.
- Claim merge rules against QOC's event log: what would be projection, what new truth?

**Recommendation:** Evaluate L-06 as a medium-term extension. Do not adopt the claim/branch mechanics; they would duplicate QOC's event sourcing and session model.

---

### 3.2 Flide

**What the project shows:** An inference engine specialised on decision models. It computes the shared prompt state once and answers several typed questions in a single forward pass. It serves the Jev API `/v1/systemone`, exactly the interface that QOC's `TypeSafeDecisionClient` already uses.

**Relevance for QOC:** QOC already has a `classify` node in the workflow runner with TypeSafe, Ollama/tev1 and fail-open/fail-closed. Flide is therefore not a new feature but a possible **second backend adapter** for the same node. This is the cheapest lever in this whole analysis.

**Concrete extension L-01: Flide as an optional decision backend**

- No new Java dependency. Flide runs as a sidecar/container and is reached over HTTP.
- Configuration via the existing `TYPESAFE_BASE_URL` or a more neutral name `DECISION_BASE_URL`; model name, timeout and retries stay node configuration.
- Optionally a Docker Compose profile `flide` for self-hosted deployments.
- The `classify` node code stays unchanged as long as the wire format matches.

**What to compare exactly:**

- **Wire compatibility:** request/response for YesNo, Choice, Scale, `noul`, probabilities, margins. Where does Flide deviate from the TypeSafe format?
- **Model quality:** the same 200–500 QOC decisions (routing, guard, `low_margin`, classification) against TypeSafe and Ollama/tev1.
- **Latency/throughput:** p50/p95 per decision, several questions per call, batch size.
- **Operations:** GPU type and memory, startup, model download, licence, update path, failure behaviour.
- **Cost:** GPU hours against API prices at QOC's expected volume.

**Recommendation:** Implement L-01 immediately as a small bake-off. Flide stays optional; TypeSafe stays the default as long as no clear cost/latency improvement is proven.

---

### 3.3 Omnigraph

**What the project shows:** An object-storage-native graph DB with typed ontology, graph branches, three-way merge, time travel, hybrid retrieval (graph + vector + BM25 + RRF), Cedar policies and declarative clusters with `plan`/`apply`.

**Relevance for QOC:** QOC already has versions with content hash for workflows and an agent SSOT. What is missing is a declarative bundle with diff/apply/rollback. Large tool outputs also sit in SQLite/PostgreSQL; an object-storage adapter would be a natural addition. The graph DB itself is too heavy for QOC's core.

**Concrete extensions:**

- **L-08 Plan/apply for agent and workflow definitions:** A `qoc.yaml` bundle declares agents, workflows, MCP servers and policies. `qoc plan` shows the diff, `qoc apply` publishes transactionally, `qoc rollback` returns to a version. Owner checks and audit events are reused.
- **L-07 Artifact store:** An `ArtifactStore` port for S3-compatible storage; `ArtifactRef` and SHA-256 remain the stable reference. SQL stores metadata, the blob lives in object storage.
- **L-09a Retrieval interface:** For later memory, do not adopt the graph DB, but model the "hybrid retrieval with RRF and filtering" pattern as an interface.
- **Policy concepts:** Scopes, server-resolved actors and audit events are good ideas. Cedar itself is too heavy for QOC and would replace the existing rule chain.

**What to compare exactly:**

- QOC's CRUD/versioning against `plan`/`apply`: what is really missing to manage definitions via GitOps?
- DB growth and p95 latency of large tool outputs against object storage; failure and retention behaviour.
- Retrieval quality and operational cost of a hybrid memory interface against simple BM25 search.
- Policy expressiveness: QOC's rule chain vs. Cedar for data and action rights.

**Recommendation:** Evaluate L-07 and L-08 as medium-term extensions. No graph DB and no Cedar in the core.

---

### 3.4 kagent

**What the project shows:** A Kubernetes-native agent platform with CRDs for Agent, AgentTemplate, Harness and ModelConfig, shared MCP servers, A2A, PostgreSQL sessions, a Substrate runtime, OTel and Helm.

**Relevance for QOC:** QOC already has agents, MCP and A2A, but no Kubernetes packaging and no explicit separation of behaviour (template) and runtime (harness). The most important learnings lie less in new features than in **interop hardening and operational conventions**.

**Concrete extensions:**

- **L-03 A2A/MCP/OTel hardening:** Compare QOC's open points (A2A token validation, per-service allowlist, token refresh) against kagent's implementation. Test agent card format, task lifecycle, streaming, cancellation and error mapping. Compare MCP server catalogue and per-agent scoping (QOC M17) with kagent's `RemoteMCPServer`. Unify OTel GenAI attributes and trace propagation across A2A/MCP/subagents.
- **L-11 Helm/Kubernetes:** First a Helm chart for QOC (deployment, service, PostgreSQL, secrets, OTel). An operator with CRDs only makes sense when platform teams want to run QOC declaratively.
- **L-13 Agent templates:** Evaluate light inheritance/composition for `AgentDefinition` (base template + overrides) without copying kagent's harness concept.

**What to compare exactly:**

- A2A: agent card, auth/token propagation, task states, streaming, cancellation, error codes.
- MCP: server catalogue, health/status, OAuth, tool scoping per agent, shared use.
- OTel: span names and attributes, trace propagation, cost/token attribution.
- Sessions: checkpoint/fork/suspend/resume semantics against QOC's fork/tree, snapshots and claims.
- Deployment: QOC's Docker/systemd/ECS against Helm/K8s; effort, secrets, scaling, session affinity.

**Recommendation:** L-03 now, L-11 and L-13 later. QOC should not become a Kubernetes operator just because kagent is one.

---

### 3.5 SelfGraph

**What the project shows:** An SDK that turns text into a versioned knowledge graph. Facts carry event time, new facts retire old ones, `as_of` reads historical states, `graph.diff` shows changes, an ontology grounds questions, and `check_answerable` checks whether the graph can answer a question at all. A `level` control keeps the default deterministic and makes LLM tiers opt-in.

**Relevance for QOC:** QOC has no cross-session semantic memory. The existing history is turn-based and gets compacted, not converted into entities and relations. SelfGraph is therefore the best reference for a **memory layer**, but QOC's own learnings document explicitly marks autonomous memory pipelines as a non-goal. The recommendation must therefore start smaller.

**Concrete extensions:**

- **L-09 MemoryPort:** A new port `MemoryStore` with entities, relations, event time, provenance and conflict rules. Adapter: SQL-based initially, later SelfGraph via MCP/HTTP. The event log remains the truth for sessions; memory is a derived, explicitly written projection.
- **Answerability as preflight:** `check_answerable` as an optional `PreflightCheck` or `VerifyOnStop` rule: if required knowledge is missing, QOC asks or retrieves specifically instead of hallucinating.
- **Tiered extraction:** Deterministic extraction as the default, LLM only for undecided cases, with a `max_tier` cap. This fits QOC's cost and fail-safe thinking.
- **Temporal semantics:** `as_of`, retire instead of delete and `diff` as a model for "what changed since the last turn?".

**What to compare exactly:**

- Memory semantics: append-only, retire, contradiction policy, entity resolution. What fits QOC's event log and what would duplicate it?
- Retrieval: BM25 + graph traversal vs. vector. QOC has no vector store; SelfGraph shows how far you can get without one.
- `check_answerable`: quality, latency, false-positive/negative rate on QOC tasks.
- Cost and maintenance effort: who writes memory, when, with which approval?
- Integration: SQL adapter vs. SelfGraph MCP; data sovereignty, operations, failure behaviour.

**Recommendation:** L-09 as a spike, not an immediate product feature. First curated project memory and `RULES.md`, then a MemoryPort with a simple SQL adapter. SelfGraph as a reference and optional adapter, not a core dependency.

---

### 3.6 TrustGraph

**What the project shows:** An ontology runtime with RDF/OWL/SHACL-AF/PROV-O, ontology-grounded extraction, GraphRAG, provenance from document through chunk to edge, three-valued policy evaluation (Allowed/Filtered/Violation), decision scoring and multi-tenancy.

**Relevance for QOC:** Two ideas are directly valuable without adopting the RDF stack: **provenance** and **data filtering**. QOC has the event log and the LLM trace, but no structured answer to "which sources and tool results influenced this answer?". QOC's permissions govern actions, not the visibility of individual records in tool outputs.

**Concrete extensions:**

- **L-02 Provenance:** A `ContextProvenance` event/projection model, inspired by PROV-O but as simple QOC types: answer → context blocks → tool results → sources. Contains hashes and IDs, not the contents themselves. Queryable via the HTTP API and displayable in the UI.
- **L-12 Data-policy hook:** A separate hook for tool outputs and MCP resources with `allow`/`filter`/`deny`, independent of action permission. Every decision produces an audit event. QOC's rule chain stays responsible for actions.
- **L-09b Ontology:** Only relevant if QOC later ingests documents or structured data. Then evaluate TrustGraph's extraction and validation as a reference, not RDF as a storage format.
- **L-12b Multi-tenancy:** Workspaces, API keys, capabilities and rate limits against QOC's RBAC plan and open points (resource ACL, per-user rate limit).

**What to compare exactly:**

- Provenance granularity: which question must be answerable (audit, debugging, compliance)? Which data may be stored?
- Overhead: event size, write/read latency, storage growth, behaviour after compaction/revert.
- Data policy: is a hook with `allow/filter/deny` enough, or is a policy language needed? How are wrong decisions audited?
- Tenancy: QOC's owner/project against TrustGraph's workspaces and capabilities.

**Recommendation:** L-02 now as a lean spike, L-12 later. No RDF/OWL/SHACL in the core.

---

### 3.7 OpenComputer

**What the project shows:** A coding agent in Slack that runs per session in an isolated environment (rootless Podman for the Calvin sessions; the self-hosting platform underneath uses QEMU/KVM sandboxes), is outbound-only networked, persists its state locally and git-backed, and delivers the result as a pull request.

**Relevance for QOC:** This is the most important security reference. QOC runs shell, files and processes on the host and protects them through permissions, a shell scanner and OS hardening. That is fine for trusted developers, but not a sandbox for arbitrary agent code.

**Concrete extensions:**

- **L-04 Container sandbox:** An `ExecutionEnvironment` port or adapter for `ProcessRunner`/`FileSystem` that runs a session in a rootless container. Workspace mount, resource limits, cleanup, PTY, background processes and MCP-stdio must be preserved. MicroVM (QEMU/KVM) as a later option.
- **L-05 Egress policy:** Route network access from shell, web and MCP tools through a proxy or allowlist; default outbound-only. QOC's `HttpTransport` is the natural anchor.
- **L-10 PR delivery workflow:** A workflow node or skill for commit, push, PR, waiting for CI and reporting the result. QOC has worktrees, git tools, saga/undo and HITL; the delivery semantics are missing.
- **L-04b Checkpoints:** Compare container/workspace snapshots against QOC's file snapshots. VM hibernation is probably too heavy for QOC; a container checkpoint or workspace snapshot may suffice.

**What to compare exactly:**

- Isolation: escape tests, filesystem boundaries, network, processes, secrets, resource limits.
- Compatibility: PTY, background processes, signals, MCP-stdio, worktrees, Git.
- Performance: container start, p95 tool latency, memory/CPU, cleanup.
- Checkpoints: granularity, restore time, storage cost, consistency with the event log.
- Delivery: time to PR, CI-green rate, human interventions, handling of errors.

**Recommendation:** Prioritise L-04 and L-05 as a security spike. L-10 later as a workflow extension. Do not adopt the Cloudflare/Slack stack.

---

## 4. Comparison plan: what should be measured exactly

### 4.1 Comparison dimensions

| Dimension | Guiding question | Metric |
|---|---|---|
| **Quality** | Does the extension solve the task better? | Task success, accuracy/F1, groundedness, audit coverage |
| **Latency** | Does QOC stay fast enough? | p50/p95 per tool call, decision, turn |
| **Throughput** | Does it scale? | decisions/s, parallel sessions, batch size |
| **Cost** | Does it pay off? | tokens, GPU hours, API cost, storage |
| **Security** | Does it withstand attacks? | escape tests, egress block, permission bypass, secret leak |
| **Reliability** | Does it survive crash and retry? | lost approvals, duplicates, recovery time |
| **Operations** | Does it stay maintainable? | dependencies, deployment, backup/restore, observability |
| **Architecture fit** | Does it fit QOC? | ports/adapters, core purity, ArchUnit, LOC |
| **Data sovereignty** | Where does data live? | local/cloud, encryption, retention, export |

### 4.2 Experiments

#### E1: decision-backend bake-off (Flide vs. TypeSafe vs. Ollama/tev1)

- **Hypothesis:** Flide delivers comparable decision quality at better latency/cost and stays self-hosted.
- **Setup:** 200–500 real QOC decisions from `classify` nodes and guard scenarios, with golden labels. Same prompts, three backends, several questions per call.
- **Metrics:** accuracy/F1, p50/p95, throughput, GPU/CPU, cost, error behaviour, model availability.
- **Decision rule:** Flide becomes an optional backend if accuracy is at most 2 percentage points worse and p95 no worse than TypeSafe; otherwise TypeSafe stays the default.

#### E2: prompt-relation replay (git-ontology-agent)

- **Hypothesis:** A relation router reduces wrong deliveries and improves multiple concurrent requests.
- **Setup:** 100–200 multiple requests from QOC sessions, labels `supplement/correction/independent/cancel/status`. Decision model against heuristic and against today's `STEER`/`QUEUE` behaviour.
- **Metrics:** accuracy, false-STEER rate, latency, impact on running tool calls, user corrections.
- **Decision rule:** Adopt only if false-STEER stays below 2 % and the UX gain is visible in tests; otherwise keep today's behaviour.

#### E3: provenance overhead (TrustGraph/git-ontology-agent)

- **Hypothesis:** Context and answer provenance is possible with low overhead and answers audit questions.
- **Setup:** `ContextProvenance` event for 20 sessions; linking answer → context blocks → tool results → sources; reconstruction after compaction and revert.
- **Metrics:** event size, write/read latency, storage growth, coverage of 10 typical audit questions.
- **Decision rule:** Adopt if overhead stays below 5 % and at least 9 of 10 audit questions are answerable.

#### E4: sandbox isolation (OpenComputer)

- **Hypothesis:** A container sandbox per session is possible with acceptable overhead and closes the most important escape paths.
- **Setup:** One session in rootless Podman, workspace mount, PTY, background process, MCP-stdio, egress test, secret test, cleanup.
- **Metrics:** container start, p95 tool latency, CPU/memory, isolation tests, compatibility, cleanup time.
- **Decision rule:** Adopt as an optional profile if all isolation tests are green and p95 is at most twice as high as locally; otherwise rework or reject.

#### E5: artifact store (Omnigraph)

- **Hypothesis:** Large tool outputs burden SQLite/PostgreSQL and belong in object storage.
- **Setup:** 30 days of representative tool outputs; SQL vs. S3-compatible store; retention and failure tests.
- **Metrics:** DB growth, p95 read/write, cost, consistency, recovery.
- **Decision rule:** Build the adapter if DB growth or p95 rises noticeably; otherwise later.

#### E6: plan/apply for definitions (Omnigraph/kagent)

- **Hypothesis:** A declarative bundle with diff/apply/rollback eases enterprise and GitOps operation.
- **Setup:** `qoc.yaml` with 3 agents and 2 workflows; `plan`, `apply`, `rollback`, concurrent changes, owner checks.
- **Metrics:** diff accuracy, apply duration, rollback success, conflicts, audit completeness.
- **Decision rule:** Adopt if at least two real users/GitOps scenarios confirm the need.

#### E7: interop matrix (kagent)

- **Hypothesis:** QOC and kagent can interoperate reliably via A2A/MCP/OTel.
- **Setup:** QOC A2A server against kagent client and vice versa; shared MCP server with two agents; trace propagation across A2A/MCP/subagents.
- **Metrics:** successful tasks, token validation, error mapping, trace completeness, cancellation/timeout.
- **Decision rule:** All mandatory cases green; open gaps are captured as concrete issues with priority.

#### E8: memory and answerability (SelfGraph/TrustGraph)

- **Hypothesis:** A small, curated memory layer improves answer quality and reduces tokens without exploding operational complexity.
- **Setup:** Curated project memory (Markdown/SQL) with BM25 and graph links; `check_answerable` as preflight; 50 typical questions.
- **Metrics:** answer quality, tokens, latency, hallucinations, maintenance effort, data sovereignty.
- **Decision rule:** Pursue only if quality or tokens clearly improve and maintenance is feasible for a team; otherwise stay with manual memory/`RULES.md`.

---

## 5. Prioritised roadmap

### 5.1 Now (after the existing P0 blockers)

1. **L-01 Flide backend bake-off** (S): same `classify` node, only configuration and measurement.
2. **L-03 A2A/MCP/OTel hardening** (S/M): close QOC's open points, test interop with kagent.
3. **L-02 Provenance spike** (M): event/projection for one session, validate audit questions.
4. **L-04 Sandbox spike** (M/L): check container profile in parallel, because it is the largest security gap.

### 5.2 Next

5. **L-05 Egress policy** (M): allowlist/proxy for shell, web and MCP.
6. **L-06 Prompt-relation router** (M): decision model on the existing inbox.
7. **L-07 Artifact store** (M): S3 adapter if measurement shows DB growth.
8. **L-08 Plan/apply** (M): declarative agent/workflow bundles.
9. **L-10 PR delivery** (S/M): workflow node or skill for commit/push/PR/CI.

### 5.3 Later/observe

10. **L-09 MemoryPort + answerability** (L): only after curated memory and clear need.
11. **L-11 Helm/Kubernetes** (M): only on platform demand; operator even later.
12. **L-12 Data-policy hook** (M): only when external data sources with row/field rights are added.
13. **L-13 Agent templates** (M): convenience, not a production blocker.

### 5.4 Reject

| Idea | Why not |
|---|---|
| Git branches/claims as primary session truth | Duplicates QOC's event log and session model; adopt only relation router and provenance. |
| Graph DB in core | QOC is a runtime, not a database; conceivable as an external memory adapter later. |
| RDF/OWL/SHACL/Cedar in core | Too heavy, too much operations, replaces QOC's simple and testable rule chain. |
| Kubernetes CRDs as primary configuration model | QOC must also run without a cluster; Helm/operator optional. |
| Cloudflare Workers/Slack/PR UI | Product surface, not engine core. |
| Python/PyTorch inference in the JVM process | Flide over HTTP, not as a Java dependency. |
| Autonomous memory pipeline | Contradicts the existing QOC non-goal; manual memory first. |
| Exactly-once promise | Stay at least-once plus idempotency; no over-promising. |
| Multi-agent swarm runtime | QOC has subagents, workflows and A2A; no additional swarm layer. |

---

## 6. Open questions

1. **Primary deployment:** single VM, container, Kubernetes or serverless? This decides Helm/operator and sandbox.
2. **Threat model:** are shell tools intended for trusted developers or for arbitrary agent code? Without this answer the sandbox priority is unclear.
3. **Memory product or plugin?** Is cross-session knowledge a QOC feature or an external MCP service?
4. **Enterprise data:** which sources need data filtering below the tool level?
5. **Decision budget:** how many classification calls per turn are acceptable, and what latency is allowed?
6. **GitOps:** must agents and workflows be deployable from Git, or is the DB/UI enough?
7. **Interop partners:** which A2A/MCP clients and servers are really relevant?
8. **Audit requirements:** which questions must QOC be able to answer afterwards? This determines provenance granularity.

---

## 7. Sources and scope

- **QOC:** `README.md`, `docs/meta/STATUS.md`, `docs/meta/ROADMAP.md`, `docs/meta/STATUS.md`, `docs/meta/ROADMAP.md`, `docs/reference/opencode/learnings.md`, `docs/plans/done/typesafe-decision-model-integration.md`, `docs/plans/done/node-data-contracts-and-context-economy.md`, `docs/plans/active/rbac-implementation-plan.md` and the ports/contracts under `engine/src/main/java/de/augmentia/oc/engine/core/`.
- **Seven projects:** `REPOS.md` with detailed profiles, architecture, code orientation and maturity.
- **GitHub metadata:** retrieved on 22.11.2026.
- **Not part of this analysis:** concrete implementation, estimates in person-days, detailed cost models. Efforts are relative sizes (S/M/L), not commitments.
- **Important limitation:** the seven projects are predominantly Python, Rust and TypeScript. Direct code reuse is minimal; the value lies in semantics, protocols, operational models and test ideas.

---

## 8. Recommendation in one sentence

QOC should adopt from the seven projects **not their stacks**, but three ways of thinking: **OpenComputer's isolation**, **TrustGraph's provenance and data governance** and **Flide's specialised decision layer**, complemented by **SelfGraph's temporal memory semantics** and **git-ontology-agent's relation judgement**. All of it as optional adapters and projects, never as a replacement for QOC's event log, core purity and deny-by-default permissions.
