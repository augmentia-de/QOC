# QOC – Meta Documentation

> **Status:** 2026-12-09
> **Role:** Status, roadmap, decisions, reviews and the documentation map.
> The main entry point is [`../README.md`](../README.md); the normative
> specification is [`../spec/README.md`](../spec/README.md).

## Start here

| Topic | Document |
|---|---|
| Documentation entry point | [`../README.md`](../README.md) |
| Role-based index | [`INDEX.md`](./INDEX.md) |
| Current feature inventory | [`../FEATURES.md`](../FEATURES.md) |
| Implementation status | [`STATUS.md`](./STATUS.md) |
| Roadmap and milestones | [`ROADMAP.md`](./ROADMAP.md) |
| Decisions | [`open-questions.md`](./open-questions.md) |
| Evolution narrative | [`HISTORY.md`](./HISTORY.md) |
| Reviews | [`reviews/README.md`](./reviews/README.md) |
| Current issue register | [`qoc-findings.md`](./qoc-findings.md) |
| Restructure map | [`DOCS-MAP.md`](./DOCS-MAP.md) |
| Architecture/code review (2026-11-22) | [`review.md`](./review.md) |

## Documentation structure

| Area | Purpose |
|---|---|
| [`../spec/`](../spec/README.md) | Normative engine specification |
| [`../guides/`](../guides/README.md) | Task-oriented how-tos |
| [`../architecture/`](../architecture/README.md) | Design, diagrams and trade-offs |
| [`../operations/`](../operations/README.md) | Deployment, CI/CD and runbooks |
| [`../plans/`](../plans/README.md) | Active, next and completed plans |
| [`../reference/`](../reference/README.md) | Non-normative reference material |
| [`../archive/`](../archive/README.md) | Retained superseded drafts and scratch |
| [`../templates/`](../templates/README.md) | Documentation templates |
| [`../tools/`](../tools/) | Documentation checks |

## Verification

```bash
node docs/tools/check-docs.mjs
node docs/tools/check-doc-references.mjs
./run/ci.sh
```

The full gate also runs Maven verify, the test inventory and the catch guardrail.
