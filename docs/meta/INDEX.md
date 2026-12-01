# Documentation Index

> **Status:** 2026-11-22
> **Purpose:** Role-based entry into `docs`. The operative specification
> is under `spec/`; analysis and reference material is kept separate.

## By role

| I want to … | Start here |
|---|---|
| understand the architecture | `history/overview.md` -> `diagrams/` |
| see the current feature inventory | `meta/STATUS.md` |
| implement the Java engine | `ROADMAP.md` -> `spec/module-plan.md` -> `spec/java-packages.md` |
| understand the session engine flow | `spec/session-engine/README.md` -> `spec/session-engine/04-algorithms.md` |
| build or check tools | `spec/tools/README.md` -> `spec/tools/05-contract-invariants.md` |
| understand or extend saga/undo | `plans/done/saga-undo-tools.md` -> `plans/active/saga-orchestration.md` |
| understand or extend workflows | `engineering/Workflow.md` -> `workflow-runner/` |
| understand RBAC / OIDC | `engineering/Workflow-OIDC.md` |
| understand structured output | `engineering/Structured-Output.md` |
| integrate MCP servers/tools in the UI | `engineering/MCP-UI-Integration.md` |
| understand the ACP adapter | `plans/active/acp-adapter.md` |
| configure tools and permissions | `plans/active/tool-configuration.md` -> `spec/permissions/` |
| understand rights and policies | `spec/permissions/README.md` -> `spec/permissions/02-evaluation.md` |
| integrate providers | `spec/provider/README.md` -> `spec/provider/02-event-stream.md` |
| understand persistence | `spec/persistence/README.md` -> `spec/persistence/01-jdbc-flyway.md` |
| operate QOC | `spec/betrieb/README.md` -> `spec/betrieb/01-http-streaming.md` |
| deploy QOC | `deployment/README.md` |
| understand server/serverless/worker modes | `guides/deployment-modes.md` |
| run QOC as an agent registry | `guides/Agent-Registry.md` |
| design subagent delegation and worker pools | `guides/Subagent-Delegation.md` |
| check quality and tests | `spec/qualitaet/README.md` -> `spec/qualitaet/01-tests.md` |
| review architecture and code | `review.md` (§7: engine architecture 2026-11-22) |
| prioritize optimizations | `engineering/optimization.md` |
| see open decisions | `open-questions.md` |
| see documentation status | `STATUS.md` |
| see planned / not-yet-implemented work | `FUTURE-WORK.md` |

## Top documents

1. `guides/enterprise.md` - Erweiterungen gegenueber OpenCode
2. `guides/enterprise.md` - Enterprise-Readiness (vier Saeulen)
3. `README.md` - entry point and documentation roles
4. `STATUS.md` - implemented / partial / spec-only
5. `ROADMAP.md` - M0-M14 + M15+
6. `FUTURE-WORK.md` - planned and not-yet-implemented parts
7. `spec/README.md` - language-neutral specs
8. `spec/module-plan.md` - modules and ports
9. `spec/java-packages.md` - Java packages and ArchUnit
10. `spec/session-engine/README.md` - session engine
11. `spec/tools/README.md` - tool families
12. `open-questions.md` - decisions
13. `engineering/optimization.md` - optimization catalog
14. `engineering/optimization.md` - prompt minimization and context economy
15. `guides/security.md` - security model and OAuth target picture
16. `deployment/cicd.md` - CI/CD-Pipeline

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

QOC-specific implementation guides; the operative spec remains under `spec/`:

- `guides/langchain4j.md` - LangChain4j integration and replacement potential
- `history/learnings/deepseek-harness.md` - learnings from deepseek-harness for QOC
- `guides/OS-based-guides/security.md` - running under a dedicated OS user
- `guides/LoadAgentConfig.md` - reloading agent configuration
- `guides/a2a.md` - A2A client and server configuration
- `guides/skill-loading.md` - skill discovery, filtering and per-agent configuration
- `engineering/optimization.md` - ideas and sketch catalog
- `guides/deployment-modes.md` - Server/Serverless-Modi (planned, spec-only)
- `guides/research-agent.md` - Research-Agent (async, parallel)

## Modules

| Module | Role |
|---|---|
| `engine/` | Pure Java core: contract, model, ports, runtime, adapters; no Quarkus/Jackson/CDI/HTTP in `core` |
| `quarkus/` | Outer skin: HTTP/SSE, OIDC/Keycloak, MCP/A2A, ACP, RBAC guards, static UI |
| `workflow-runner/` | Workflow library: store, graph compiler, executor, sub-workflows, node contracts, context agents |
| `reactflow/` | React UI: chat at `/`, workflow editor at `/workflow/` |
| `cli/` | Java CLI client |
| `tui/` | Terminal UI |
| `deploy/` | Docker, GCP native memory, AWS ECS, Keycloak, dev stacks |

## Engineering

Architecture and implementation notes for the workflow stack, security and storage:

- `engineering/Workflow.md` - workflow orchestration + ReactFlow integration
- `engineering/Workflow-OIDC.md` - RBAC, system user, OIDC
- `engineering/Workflow-SDLC.md` - AI-SDLC workflow graph
- `engineering/Workflow-Startup.md` - workflow stack startup guide
- `engineering/Quarkus-Workflow.md` - Quarkus workflow integration
- `engineering/Structured-Output.md` - JSON-schema output for agents/workflows
- `engineering/MCP-UI-Integration.md` - MCP tools in the UI
- `engineering/Task-Orchestration.md` - dependencies, tiered versions, SAGA
- `engineering/SAGA.md` - task-level SAGA concept (tool-level MVP: `plans/done/saga-undo-tools.md`)
- `engineering/InMemory.md` - in-memory runtime
- `engineering/Native-Deployment.md` - native deployment
- `engineering/Unified-Storage.md` - unified storage configuration
- `engineering/Multi-Memory.md` - selectable storage backends
- `engineering/Storage-alternative.md` - storage alternatives per port
- `engineering/Two-Agent-Systems.md` - QOC agents vs workflow agents
- `engineering/Directory-Scoping.md` - per-task writable directories
- `engineering/Additional-Nodes.md` - dynamic node registration
- `engineering/Async-use.md` - async agent calls and heartbeat
- `engineering/ReAct-Workflow.md` / `engineering/ReAct-Implementation.md` - ReAct design
- `engineering/ReactFlow-temporal.md` - ReactFlow + engine analysis
- `engineering/Test.md` - manual test plan

## Plans

Time-limited implementation plans (not operative spec):

- `plans/active/async-approval.md` - async approvals (phases 1+2+3 implemented)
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
- `guides/memory.md` - memory usage and DB/file storage during a task
- `engineering/Unified-Storage.md` - unified storage configuration (engine.storage, MCP, Agents, RBAC)
- `review.md` - Code review 2026-11-09, addendum 2026-11-22, engine architecture review §7
