# QOC Documentation

> **Status:** 2026-12-09
> **Purpose:** Single entry point into the QOC documentation. The normative
> specification is [`spec/`](./spec/README.md); everything else is a guide,
> reference, plan or archived material.

## Start here

| I want to … | Start here |
|---|---|
| understand the system | [architecture/README.md](./architecture/README.md) |
| implement or verify the engine | [spec/README.md](./spec/README.md) → [architecture/](./architecture/README.md) |
| follow a task | [guides/README.md](./guides/README.md) |
| deploy or operate QOC | [operations/README.md](./operations/README.md) |
| see the current feature inventory | [FEATURES.md](./FEATURES.md) |
| know what is implemented | [meta/STATUS.md](./meta/STATUS.md) |
| find current and planned work | [plans/README.md](./plans/README.md) |
| look up a decision | [meta/open-questions.md](./meta/open-questions.md) |
| read reviews and analyses | [meta/reviews/README.md](./meta/reviews/README.md) · [reference/README.md](./reference/README.md) |
| read old or superseded material | [archive/README.md](./archive/README.md) |
| find documentation rules/tooling | [meta/INDEX.md](./meta/INDEX.md) · [tools/](./tools/) |

## Structure

```text
docs/
  spec/          normative engine specification (stable)
  guides/        task-oriented how-tos (stable)
  architecture/  design and diagrams
  operations/    deployment, CI/CD and runbooks
  plans/         active/next/done
  reference/     non-normative reference material (OpenCode analysis, factory, SDLC)
  archive/       superseded drafts, reviews and scratch material
  meta/          status, roadmap, decisions, reviews and DOCS-MAP
  templates/     documentation templates
  tools/         documentation checks
```

Configuration profiles and `.env` templates live **outside** `docs/` under
`run/config/`; the docs link to them but do not duplicate them.

## History and status

- Historical material is retained. See [meta/DOCS-MAP.md](./meta/DOCS-MAP.md)
  for every move (old path → new path) and [archive/README.md](./archive/README.md).
- A document marked `historical`, `reference` or `working` is **not** an
  operative spec. The normative source remains `spec/`.
- The current implementation status is in [meta/STATUS.md](./meta/STATUS.md);
  the feature inventory is [FEATURES.md](./FEATURES.md).

## Verify documentation

```bash
node docs/tools/check-docs.mjs
node docs/tools/check-doc-references.mjs
```

For the full repository gate:

```bash
./run/ci.sh
```

The docs check validates links, heading anchors and marker pairs in the active
documentation. `archive/` and `reference/` are excluded from strict link checking because
they contain retained historical/reference material; their section indexes and
the DOCS-MAP are checked.
