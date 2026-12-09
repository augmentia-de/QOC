# Documentation Index

> **Status:** 2026-11-22
> **Purpose:** Role-based entry into `docs`. The operative specification
> is under `spec/`; analysis and reference material is kept separate.

## By role

| I want to … | Start here |
|---|---|
| understand the architecture | `history/overview.md` -> `diagrams/` |
| see the current feature inventory | `FEATURES.md` |
| see the documentation status | `meta/STATUS.md` |
| implement the Java engine | `ROADMAP.md` -> `spec/module-plan.md` -> `spec/java-packages.md` |
| understand the session engine flow | `spec/session-engine/README.md` -> `spec/session-engine/04-algorithms.md` |
| build or check tools | `spec/tools/README.md` -> `spec/tools/05-contract-invariants.md` |
| understand or extend saga/undo | `plans/done/saga-undo-tools.md` -> `plans/active/saga-orchestration.md` |
| understand or extend workflows | `engineering/workflow.md` -> `workflow-runner/` |
| schedule a workflow (cron/interval) | `guides/18-scheduled-trigger.md` |
| understand RBAC / OIDC | `engineering/Workflow-OIDC.md` |
| understand structured output | `engineering/core.md` |
| integrate MCP servers/tools in the UI | `engineering/MCP-UI-Integration.md` |
| understand the ACP adapter | `plans/active/acp-adapter.md` |
| choose a config profile (chat/factory/secure/inmemory) | `run/config/profiles/README.md` |
| configure tools and permissions | `plans/active/tool-configuration.md` -> `spec/permissions/` |
| understand rights and policies | `spec/permissions/README.md` -> `spec/permissions/02-evaluation.md` |
| integrate providers | `spec/provider/README.md` -> `spec/provider/02-event-stream.md` |
| understand persistence | `spec/persistence/README.md` -> `spec/persistence/01-jdbc-flyway.md` |
| operate QOC | `spec/betrieb/README.md` -> `spec/betrieb/01-http-streaming.md` |
| deploy QOC | `deployment/README.md` |
| understand server/serverless/worker modes | `guides/03-deployment-modes.md` |
| run QOC as an agent registry | `guides/06-agent-registry.md` |
| design subagent delegation and worker pools | `guides/09-subagent-delegation-and-worker-pools.md` |
| check quality and tests | `spec/qualitaet/README.md` -> `spec/qualitaet/01-tests.md` |
| review architecture and code | `review.md` (§7: engine architecture 2026-11-22) · `../review1204.md` (2026-12-04) |
| prioritize optimizations | `engineering/optimization.md` |
| see open decisions | `open-questions.md` |
| see documentation status | `STATUS.md` |
| see planned / not-yet-implemented work | `ROADMAP.md` and `STATUS.md` |

## Top documents

1. `guides/README.md` - numbered reading order for the guides
2. `guides/01-system-overview.md` - system orientation
3. `guides/19-enterprise-readiness.md` - extensions over OpenCode and enterprise assessment
4. `README.md` - entry point and documentation roles
5. `STATUS.md` - implemented / partial / spec-only
6. `ROADMAP.md` - M0-M14 + M15+
7. `spec/README.md` - language-neutral specs
8. `spec/module-plan.md` - modules and ports
9. `spec/java-packages.md` - Java packages and ArchUnit
10. `spec/session-engine/README.md` - session engine
11. `spec/tools/README.md` - tool families
12. `open-questions.md` - decisions
13. `engineering/optimization.md` - optimization catalog
14. `engineering/optimization.md` - prompt minimization and context economy
15. `guides/04-security.md` - security model and OAuth target picture
16. `deployment/cicd.md` - CI/CD-Pipeline
17. [Kwant ↔ QOC – Codevergleich und Übernahme-Roadmap](../analysis/kwant-vs-qoc-vergleich.md) - security defaults, sandbox, audit and ordered adoption plan

## Spec map

| Area | Entry | Files | Status |
|---|---|---:|---|
| Session engine | `spec/session-engine/` | 14 | implemented |
| Tools | `spec/tools/` | 9 | implemented + 1 spec-only |
| Permissions | `spec/permissions/` | 6 | implemented |
| Provider | `spec/provider/` | 7 | implemented |
| Persistence | `spec/persistence/` | 3 | implemented |
| Operations | `spec/betrieb/` | 4 | implemented |
| Quality | `spec/qualitaet/` | 4 | partial |
| Agents | `spec/agents/` | 5 | implemented |
| OIDC/Auth0 | `spec/betrieb/04-oidc-auth0.md` | 1 | spec-only |

## Cross-cutting and tools

- `spec/CONVENTIONS.md` - writing rules
- `spec/INVARIANTS.md` - invariant register
- `diagrams/README.md` - diagram index and legend
- `tools/check-docs.mjs` - link, table and index check
- `tools/coupling-analysis.mjs` - coupling analysis

## Guides

Numbered reading order: [`guides/README.md`](../guides/README.md). QOC-specific implementation guides; the operative spec remains under `spec/`:

- `guides/13-provider-langchain4j.md` - LangChain4j integration and replacement potential
- `history/learnings/deepseek-harness.md` - learnings from deepseek-harness for QOC
- `guides/04-security.md#consolidated-os-based-security` - running under a dedicated OS user
- `guides/05-agent-configuration-and-reload.md` - reloading agent configuration
- `guides/08-a2a-client-and-server.md` - A2A client and server configuration
- `guides/07-skill-loading.md` - skill discovery, filtering and per-agent configuration
- `engineering/optimization.md` - ideas and sketch catalog
- `guides/03-deployment-modes.md` - server implemented, serverless partial, worker planned
- `guides/17-research-agent.md` - Research-Agent (async, parallel)

## Modules

| Module | Role |
|---|---|
| `engine/` | Pure Java core: contract, model, ports, runtime, adapters; no Quarkus/Jackson/CDI/HTTP in `core` |
| `engine-addons/` | Optional tool/SPI addons (`web`, `worktree`, `memory`, …) |
| `team/` | Optional team bounded context (`api`, `impl`, `quarkus`) |
| `quarkus/` | Outer skin: HTTP/SSE, OIDC/Keycloak, MCP/A2A, ACP, RBAC guards, static UI |
| `workflow-runner/` | Workflow library: store, graph compiler, executor, sub-workflows, node contracts, context agents |
| `apps/reactflow/` | React UI: chat at `/`, workflow editor at `/workflow/` |
| `cli/` | Java CLI client |
| `apps/tui/` | Terminal UI |
| `apps/idea-loop-app/` | Idea-loop demo app bundle |
| `deploy/` | Docker, GCP native memory, AWS ECS, Keycloak, dev stacks |

## Engineering

Architecture and implementation notes for the workflow stack, security and storage:

- `engineering/workflow.md` - workflow orchestration + ReactFlow integration
- `engineering/Workflow-OIDC.md` - RBAC, system user, OIDC
- `engineering/Workflow-SDLC.md` - AI-SDLC workflow graph
- `engineering/workflow.md` - workflow stack startup guide
- `engineering/workflow.md` - Quarkus workflow integration
- `engineering/core.md` - JSON-schema output for agents/workflows
- `engineering/MCP-UI-Integration.md` - MCP tools in the UI
- `engineering/orchestration.md` - dependencies, tiered versions, SAGA
- `engineering/orchestration.md` - task-level SAGA concept (tool-level MVP: `plans/done/saga-undo-tools.md`)
- `engineering/storage.md` - in-memory runtime
- `deployment/README.md` - native deployment
- `engineering/storage.md` - unified storage configuration
- `engineering/storage.md` - selectable storage backends
- `engineering/storage.md` - storage alternatives per port
- `history/overview.md` - QOC agents vs workflow agents
- `engineering/core.md` - per-task writable directories
- `engineering/orchestration.md` - dynamic node registration
- `engineering/resilience.md` - async agent calls and heartbeat
- `engineering/react.md` / `engineering/react.md` - ReAct design
- `engineering/workflow.md` - ReactFlow + engine analysis
- `engineering/Test.md` - manual test plan

## Plans

Time-limited implementation plans (not operative spec):

- `plans/active/async-approval.md` - async approvals (phases 1+2+3 implemented)
- `plans/active/team-module-integration.md` - qoc-team module, workflow-node and Quarkus integration (design)
- `plans/done/saga-undo-tools.md` - saga undo MVP M1–M4 (implemented)
- `plans/active/saga-orchestration.md` - complete saga M5–M10 (planned; opt-in via `SagaPolicy`)
- `plans/active/e2e-security-test.md` - E2E security test plan

## Change logs

- `changes-2026-11-22.md` - saga undo MVP, `delete` tool, permission action alignment,
  skill tool visibility, complete saga plan
- `changes-2026-11-05.md` - least-privilege permission system, Auth0 OIDC

## Deployment

- `deployment/README.md` - Uebersicht aller Zielumgebungen
- `deployment/01-local-docker.md` - JVM/native Container
- `deployment/02-gcp-native.md` - GCP VM + nginx + systemd
- `deployment/03-gcp-auth0.md` - Auth0 OIDC auf GCP
- `deployment/04-aws-ecs-minimal.md` - ECS/Fargate/EFS/Neon
- `deployment/05-aws-lambda-serverless.md` - Lambda-spezifisch
- `deployment/06-security-hardening.md` - Mounts, Sandbox, Egress, Secrets
- `deployment/07-serverless-free-tier.md` - free-tier comparison and configuration

## Reference material

These documents are analysis and reference material, not an operative
implementation specification:

- `history/overview.md`
- `history/01-use-cases.md`
- `history/02-data-flow.md`
- `history/03-bounded-contexts.md`
- `history/04-change-impact.md`
- `history/flow-db-service/README.md`
- `guides/14-memory-and-storage.md` - memory usage and DB/file storage during a task
- `engineering/storage.md` - unified storage configuration (engine.storage, MCP, Agents, RBAC)
- `review.md` - Code review 2026-11-09, addendum 2026-11-22, engine architecture review §7
