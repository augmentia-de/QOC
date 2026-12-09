# QOC Documentation

This directory has been restructured. Entry points:

- **Overview/status:** [`meta/README.md`](./meta/README.md)
- **Feature inventory:** [`FEATURES.md`](./FEATURES.md)
- **Role-based entry:** [`meta/INDEX.md`](./meta/INDEX.md)
- **Roadmap:** [`meta/ROADMAP.md`](./meta/ROADMAP.md)
- **Status:** [`meta/STATUS.md`](./meta/STATUS.md)

## Structure

| Directory | Content |
|---|---|
| `spec/` | Operative specification (source of truth) |
| `history/` | Reference analysis of OpenCode (non-normative) |
| `diagrams/` | Architecture diagrams |
| `guides/` | How-tos |
| `deployment/` | Deployment documentation |
| `engineering/` | Design and test documents |
| `plans/` | Planning documents (`active/`, `done/`, `next/`, `tests/`) |
| `issues/` | Findings |
| `meta/` | Status, roadmap, index, history, review, open questions |
| `templates/` | Templates |
| `tools/` | Doc tooling |

Configuration profiles and templates live outside `docs/` under
`run/config/` because `start-host.sh` loads them at runtime.