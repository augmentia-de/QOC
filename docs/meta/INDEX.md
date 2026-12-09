# Documentation Index

> **Status:** 2026-12-09
> **Purpose:** Role-based entry into the documentation. The normative
> specification is [`../spec/`](../spec/README.md); the main entry point is
> [`../README.md`](../README.md).

## By role

| I want to … | Start here |
|---|---|
| understand the system | [`../architecture/README.md`](../architecture/README.md) |
| implement the Java engine | [`ROADMAP.md`](./ROADMAP.md) → [`../spec/module-plan.md`](../spec/module-plan.md) → [`../spec/java-packages.md`](../spec/java-packages.md) |
| understand the session engine | [`../spec/session-engine/README.md`](../spec/session-engine/README.md) |
| build or check tools | [`../spec/tools/README.md`](../spec/tools/README.md) |
| understand permissions | [`../spec/permissions/README.md`](../spec/permissions/README.md) |
| understand providers | [`../spec/provider/README.md`](../spec/provider/README.md) |
| understand persistence | [`../spec/persistence/README.md`](../spec/persistence/README.md) |
| operate/deploy QOC | [`../operations/README.md`](../operations/README.md) |
| choose a config profile | [`../../run/config/profiles/README.md`](../../run/config/profiles/README.md) |
| understand workflows | [`../architecture/workflow.md`](../architecture/workflow.md) → [`../../workflow-runner/`](../../workflow-runner) |
| understand RBAC/OIDC | [`../architecture/Workflow-OIDC.md`](../architecture/Workflow-OIDC.md) |
| understand structured output | [`../architecture/core.md`](../architecture/core.md) |
| integrate MCP in the UI | [`../architecture/MCP-UI-Integration.md`](../architecture/MCP-UI-Integration.md) |
| understand ACP | [`../plans/active/acp-adapter.md`](../plans/active/acp-adapter.md) |
| schedule a workflow | [`../guides/18-scheduled-trigger.md`](../guides/18-scheduled-trigger.md) |
| see current/planned work | [`../plans/README.md`](../plans/README.md) |
| see open decisions | [`open-questions.md`](./open-questions.md) |
| see implementation status | [`STATUS.md`](./STATUS.md) |
| review architecture and code | [`reviews/README.md`](./reviews/README.md) |
| read reference material | [`../reference/README.md`](../reference/README.md) |
| read archived material | [`../archive/README.md`](../archive/README.md) |
| understand the docs restructure | [`DOCS-MAP.md`](./DOCS-MAP.md) |

## Top documents

1. [`../README.md`](../README.md) – entry point
2. [`../FEATURES.md`](../FEATURES.md) – current feature inventory
3. [`STATUS.md`](./STATUS.md) – implemented / partial / spec-only
4. [`ROADMAP.md`](./ROADMAP.md) – milestones
5. [`../spec/README.md`](../spec/README.md) – normative specification
6. [`open-questions.md`](./open-questions.md) – decisions
7. [`../architecture/README.md`](../architecture/README.md) – design and diagrams
8. [`../guides/README.md`](../guides/README.md) – reading order for guides
9. [`../operations/README.md`](../operations/README.md) – deployment and operations
10. [`DOCS-MAP.md`](./DOCS-MAP.md) – old → new paths

## Spec map

| Area | Entry | Status |
|---|---|---|
| Session engine | [`../spec/session-engine/`](../spec/session-engine/README.md) | implemented |
| Tools | [`../spec/tools/`](../spec/tools/README.md) | implemented + spec-only |
| Permissions | [`../spec/permissions/`](../spec/permissions/README.md) | implemented |
| Provider | [`../spec/provider/`](../spec/provider/README.md) | implemented |
| Persistence | [`../spec/persistence/`](../spec/persistence/README.md) | implemented |
| Operations | [`../spec/betrieb/`](../spec/betrieb/README.md) | implemented |
| Quality | [`../spec/qualitaet/`](../spec/qualitaet/README.md) | partial |
| Agents | [`../spec/agents/`](../spec/agents/README.md) | implemented |

## Documentation rules

- Specifications follow [`../spec/CONVENTIONS.md`](../spec/CONVENTIONS.md).
- Historical material is retained; see [`DOCS-MAP.md`](./DOCS-MAP.md).
- Verify links with [`../tools/check-docs.mjs`](../tools/check-docs.mjs).
