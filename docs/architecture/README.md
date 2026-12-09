# Architecture

> **Status:** 2026-12-09
> **Role:** Design and architecture documentation. The normative engine
> specification is [`../spec/`](../spec/README.md); this directory explains the
> implementation and its trade-offs.

## Start here

| Topic | Document |
|---|---|
| Engine core and the isomorphic loop | [core.md](./core.md) |
| Workflow runner and orchestration | [workflow.md](./workflow.md) |
| Storage and persistence | [storage.md](./storage.md) |
| Resilience and retries | [resilience.md](./resilience.md) |
| Agent orchestration | [orchestration.md](./orchestration.md) |
| Prompts and context economy | [prompts.md](./prompts.md) |
| React/UI integration | [react.md](./react.md) |
| MCP in the UI | [MCP-UI-Integration.md](./MCP-UI-Integration.md) |
| OIDC/RBAC design | [Workflow-OIDC.md](./Workflow-OIDC.md) |
| SDLC workflow design | [Workflow-SDLC.md](./Workflow-SDLC.md) |
| Optimization catalogue | [optimization.md](./optimization.md) |
| Test architecture | [Test.md](./Test.md) |
| Diagrams | [diagrams/README.md](./diagrams/README.md) |

## Reading order

For new contributors:

1. [`../guides/01-system-overview.md`](../guides/01-system-overview.md)
2. [`core.md`](./core.md)
3. [`workflow.md`](./workflow.md)
4. [`storage.md`](./storage.md)
5. [`../spec/README.md`](../spec/README.md)

## Diagrams

The diagrams keep the original Mermaid sources. They are reference material,
not a substitute for the specification.
