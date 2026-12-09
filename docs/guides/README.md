# QOC Guides — Reading Order and Index

> **Status:** 2026-12-04
> **Purpose:** Numbered guide set for understanding, configuring and operating QOC.
> **Rule:** Code wins over prose. Each guide states whether it is implemented, partial, design or historical.

---

## Start here

| # | Guide | Status | Read it when you want to … |
|---|---|---|---|
| [01](01-system-overview.md) | **System Overview** | implemented | understand modules, runtime forms, core concepts and configuration axes |
| [02](02-build-and-run.md) | **Build and Run** | implemented | build JVM/native, choose storage, run the host or containers |
| [03](03-deployment-modes.md) | **Deployment Modes** | server + registry implemented · serverless partial · worker design | choose server, serverless, registry or worker mode |
| [04](04-security.md) | **Security** | specification + partial implementation | configure auth, permissions, OIDC, MCP/A2A security and OS hardening |
| [05](05-agent-configuration-and-reload.md) | **Agent Configuration and Reload** | reload implemented · gateway/orchestrator design | understand agent sources, reload and the execution-gateway target |
| [06](06-agent-registry.md) | **Agent Registry Mode** | implemented | run QOC as an agent catalogue without execution |
| [07](07-skill-loading.md) | **Skill Loading** | implemented | discover, filter and inject skills per agent |
| [08](08-a2a-client-and-server.md) | **A2A Client and Server** | implemented | call remote A2A agents or expose QOC agents over A2A |
| [09](09-subagent-delegation-and-worker-pools.md) | **Subagent Delegation and Worker Pools** | local parallel batch implemented · worker pool design | delegate subtasks to local or remote workers |
| [10](10-workflow-greenfield.md) | **Greenfield Workflow** | current workflow + known gaps | follow a complete greenfield run from spec to PR |
| [11](11-workflow-system-orchestration-debezium.md) | **System Orchestration with Debezium** | historical run report | see a successful multi-increment orchestration run |
| [12](12-workflow-hitl-rework-analysis.md) | **HITL Rework Analysis** | historical analysis | understand the HITL/rework fixes from 2026-12-01 |
| [13](13-provider-langchain4j.md) | **Provider: LangChain4j** | adapter implemented · analysis | use or evaluate the LangChain4j provider adapter |
| [14](14-memory-and-storage.md) | **Memory and Storage** | reference analysis (2026-11-05) | understand heap, DB and file usage during a task |
| [15](15-maintenance-and-cleanup.md) | **Maintenance and Cleanup** | operational snapshot (2026-11-18) | inspect DB growth, retention and cleanup options |
| [16](16-idea-loop-app.md) | **Idea Loop App** | implemented app bundle | run the Idea-Loop application on QOC |
| [17](17-research-agent.md) | **Research Agent** | design | build asynchronous/parallel research agents |
| [18](18-scheduled-trigger.md) | **Scheduled Trigger Node** | implemented node | gate a workflow on time or interval |
| [19](19-enterprise-readiness.md) | **Enterprise Readiness** | assessment (2026-10-31) | assess transactions, idempotency, audit and approval |

---

## Recommended reading paths

### 1. Understand the system

`01` → `02` → `03` → `04` → `05` → `07` → `09` → `10`

This path explains what QOC is, how to build it, which modes exist, how identity and permissions work, how agents and skills are loaded, how subagents work, and how a workflow runs end to end.

### 2. Configure a deployment

`02` → `03` → `04` → `05` → `06` → `07` → `08` → `09` → `18`

Use this path when you need to decide storage, authentication, deployment mode, agent sources, skills, A2A, worker delegation and scheduled runs.

### 3. Operate and debug

`02` → `04` → `11` → `13` → `14` → `15`

Use this path for runtime configuration, security, a known-good workflow run, provider behavior, memory/storage analysis and database maintenance.

### 4. Extend workflows and apps

`05` → `09` → `10` → `16` → `17` → `18`

Use this path when you build workflows, subagents, an app bundle or custom nodes.

### 5. Assess enterprise fit

`01` → `03` → `04` → `19` → `12`

Use this path for architecture decisions, distributed-systems gaps and historical rework context.

---

## Naming and rename map

The guides were numbered and renamed to make the reading order explicit. All references in the repository were updated.

| Old name | New name |
|---|---|
| `build-and-run.md` | `02-build-and-run.md` |
| `deployment-modes.md` | `03-deployment-modes.md` |
| `security.md` | `04-security.md` |
| `LoadAgentConfig.md` | `05-agent-configuration-and-reload.md` |
| `Agent-Registry.md` | `06-agent-registry.md` |
| `skill-loading.md` | `07-skill-loading.md` |
| `a2a.md` | `08-a2a-client-and-server.md` |
| `Subagent-Delegation.md` | `09-subagent-delegation-and-worker-pools.md` |
| `greenfield-run-walkthrough.md` | `10-workflow-greenfield.md` |
| `system-orchestration-debezium-run.md` | `11-workflow-system-orchestration-debezium.md` |
| `hitl-rework-analysis.md` | `12-workflow-hitl-rework-analysis.md` |
| `langchain4j.md` | `13-provider-langchain4j.md` |
| `memory.md` | `14-memory-and-storage.md` |
| `maintenance.md` | `15-maintenance-and-cleanup.md` |
| `idea-loop-app.md` | `16-idea-loop-app.md` |
| `research-agent.md` | `17-research-agent.md` |
| `scheduled-trigger.md` | `18-scheduled-trigger.md` |
| `enterprise.md` | `19-enterprise-readiness.md` |

---

## How to keep these guides correct

1. **Check the code first.** Configuration names live in `quarkus/src/main/resources/application.properties` and `EngineConfig`; workflow facts live in `qoc-config/workflows/`.
2. **Label the status.** Use `implemented`, `partial`, `design` or `historical` at the top of every guide.
3. **Date snapshots.** Run reports and analyses must carry a date; line numbers and table sizes drift.
4. **Do not mix design and current state.** Put target pictures under a clearly marked section.
5. **Prefer links over copies.** Link to the spec, workflow file or code path instead of duplicating it.
6. **Test links.** After renaming files, run a repository-wide search for the old path.

---

## Related documentation outside this folder

| Topic | Location |
|---|---|
| Operative specification | `docs/spec/` |
| Architecture diagrams | `docs/architecture/diagrams/` |
| Engineering notes | `docs/architecture/` |
| Deployment recipes | `docs/operations/` |
| Documentation index | `docs/meta/INDEX.md` |
| Status and roadmap | `docs/meta/STATUS.md`, `docs/meta/ROADMAP.md` |
| Factory specification | `docs/reference/factory/spec/` |
