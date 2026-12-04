# QOC – Documentation

> **Status:** 2026-11-22
> **Reference:** QOC Java engine (Java 21, Quarkus, LangChain4j).
> **Role:** Entry point into the documentation. The operative specification
> is under [`spec/`](../spec/README.md); analysis and reference material is kept
> separate.

## Start here

| If you want to … | Start here |
|---|---|
| get an overview | [`INDEX.md`](./INDEX.md) |
| see the current feature inventory | [`meta/STATUS.md`](../meta/STATUS.md) |
| see the implementation status | [`STATUS.md`](./STATUS.md) |
| implement | [`ROADMAP.md`](./ROADMAP.md) → [`spec/README.md`](../spec/README.md) |
| understand the architecture | [`overview.md`](../history/overview.md) → [`diagrams/`](../diagrams/README.md) |
| look up decisions | [`open-questions.md`](./open-questions.md) |
| read the architecture/code review | [`review.md`](./review.md) (§7: engine architecture 2026-11-22) |
| understand or extend workflows | [`engineering/workflow.md`](../engineering/workflow.md) → [`workflow-runner/`](../../workflow-runner) |
| understand RBAC / OIDC | [`engineering/Workflow-OIDC.md`](../engineering/Workflow-OIDC.md) |
| understand structured output | [`engineering/core.md`](../engineering/core.md) |
| integrate MCP servers in the UI | [`engineering/MCP-UI-Integration.md`](../engineering/MCP-UI-Integration.md) |
| understand the ACP adapter | [`plans/active/acp-adapter.md`](../plans/active/acp-adapter.md) |
| see implementation plans | [`plans/active/saga-orchestration.md`](../plans/active/saga-orchestration.md) · [`plans/done/saga-undo-tools.md`](../plans/done/saga-undo-tools.md) · [`plans/active/async-approval.md`](../plans/active/async-approval.md) |
| optimize | [`engineering/optimization.md`](../engineering/optimization.md) |

## Two roles

### Operative specification

Authoritative for the Java implementation:

| Document | Content |
|---|---|
| [`spec/README.md`](../spec/README.md) | Language-neutral specs, dependencies, reading order |
| [`spec/module-plan.md`](../spec/module-plan.md) | Modules, ports, topological order |
| [`spec/java-packages.md`](../spec/java-packages.md) | Java packages, visibility, ArchUnit |
| [`spec/session-engine/`](../spec/session-engine/README.md) | Session engine, events, algorithms, invariants |
| [`spec/tools/`](../spec/tools/README.md) | Tool contract, filesystem, Bash, MCP, Subagent, Remote Shell |
| [`spec/permissions/`](../spec/permissions/README.md) | Rule chain, wildcards, effects |
| [`spec/provider/`](../spec/provider/README.md) | Model call, stream, errors, budget, cache |
| [`spec/persistence/`](../spec/persistence/README.md) | Database, transactions, migrations |
| [`spec/betrieb/`](../spec/betrieb/README.md) | HTTP/SSE, skills, credentials |
| [`spec/qualitaet/`](../spec/qualitaet/README.md) | Tests, architecture gates, implementability |
| [`spec/agents/`](../spec/agents/README.md) | Agent profiles, tool restrictions, MCP scoping |
| [`ROADMAP.md`](./ROADMAP.md) | M0–M14 and the current hardening phase |
| [`open-questions.md`](./open-questions.md) | Decision register |
| [`engineering/optimization.md`](../engineering/optimization.md) | Optimization catalog (working state) |
| [`engineering/optimization.md`](../engineering/optimization.md) | Prompt minimization and context economy |
| [`STATUS.md`](./STATUS.md) | implemented / partial / spec-only |
| [`spec/CONVENTIONS.md`](../spec/CONVENTIONS.md) | Writing and structure rules |
| [`spec/INVARIANTS.md`](../spec/INVARIANTS.md) | Invariant register |

### QOC guides and working notes

QOC-specific implementation aids, but not normative spec:

| Document | Content |
|---|---|
| [`13-provider-langchain4j.md`](../guides/13-provider-langchain4j.md) | LangChain4j integration in the Java engine |
| [`04-security.md`](../guides/04-security.md) | Security model, OAuth target and OS-based hardening |
| [`05-agent-configuration-and-reload.md`](../guides/05-agent-configuration-and-reload.md) | Reloading agent configuration at runtime |
| [`engineering/optimization.md`](../engineering/optimization.md) | Ideas and sketch catalog |

### Reference and analysis material

These documents are valuable for context, but **not** an operative
implementation specification:

| Document | Content |
|---|---|
| [`overview.md`](../history/overview.md) | Architecture and feature overview of OpenCode V2 |
| [`01-use-cases.md`](../history/01-use-cases.md) | Use cases, business rules, requirements |
| [`02-data-flow.md`](../history/02-data-flow.md) | Data flow, events, tables, lifecycles |
| [`03-bounded-contexts.md`](../history/03-bounded-contexts.md) | Module boundaries, coupling, strangler plan |
| [`04-change-impact.md`](../history/04-change-impact.md) | Hotspots, invariants, impact matrix |
| [`flow-db-service/`](../history/flow-db-service/README.md) | Deep data flow of a prompt |
| [`guides/14-memory-and-storage.md`](../guides/14-memory-and-storage.md) | Memory usage and DB/file storage during a task |
| [`ANALYSIS-ARCHITECTURE-JAVA.md`](../history/ANALYSIS-ARCHITECTURE-JAVA.md) | meta-analysis of the Java architecture |
| [`history/learnings/pi.md`](../history/learnings/pi.md) | Experiences from the pi coding agent |
| [`history/learnings/oc-open.md`](../history/learnings/oc-open.md) | Learnings from OpenCode for QOC |

## Documentation tools

| Tool | Purpose |
|---|---|
| [`tools/check-docs.mjs`](../tools/check-docs.mjs) | Link, table, marker and index check |
| [`tools/coupling-analysis.mjs`](../tools/coupling-analysis.mjs) | Coupling and hub analysis |
| [`diagrams/README.md`](../diagrams/README.md) | Diagram index and deterministic legend |

## Four analysis workflows (reference)

The analysis documents follow four workflows:

1. **Use Cases & Business Logic** – `01-use-cases.md`
2. **Data Flow & Lineage** – `02-data-flow.md`
3. **Bounded Contexts** – `03-bounded-contexts.md`
4. **Change Impact & Guardrails** – `04-change-impact.md`

They describe the investigated OpenCode reference. For the QOC implementation,
[`spec/`](../spec/README.md) is authoritative.

## Conventions

- Statements with source references; interpretation is marked as such.
- Diagrams as Mermaid in code blocks.
- Specs follow [`spec/CONVENTIONS.md`](../spec/CONVENTIONS.md).
- No changes to product code as part of pure documentation work.

## Verification

```bash
node docs/tools/check-docs.mjs
```

When code changes are involved, additionally:

```bash
mvn test
```

A commit is only permitted once `mvn test` is green and JaCoCo reaches at
least 80% instructions.
