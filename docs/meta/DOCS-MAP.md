# DOCS-MAP – old path → new path

> **Status:** 2026-12-09
> **Purpose:** One authoritative record of the documentation restructure.
> Historical documents are moved, not deleted. Git history and the mapped
> content remain available.

## Rules

- Normative specifications stay under `docs/spec/`. Its content is unchanged;
  only relative links to the moved architecture/operations/plans were adjusted.
- Guides stay under `docs/guides/`.
- Moved historical/reference material is not rewritten; only paths/links are
  adjusted.
- `archive/` and `reference/` are exempt from strict link checking; their
  section indexes and this map are checked.
- Directories ignored by `.gitignore` (`factory`, `factory-spec`, `sdlc`,
  `temp`) are retained **locally** under the new paths. They were not tracked
  before the move; the map records their new location.

## Top-level moves

| Old | New | Classification |
|---|---|---|
| `docs/engineering/` | `docs/architecture/` | design / architecture |
| `docs/diagrams/` | `docs/architecture/diagrams/` | diagrams |
| `docs/deployment/` | `docs/operations/` | deployment / operations |
| `docs/history/` | `docs/reference/opencode/` | OpenCode reference |
| `docs/analysis/` | `docs/reference/analysis/` | QOC analyses |
| `docs/factory/` | `docs/reference/factory/` | factory reference (local-only before) |
| `docs/factory-spec/` | `docs/reference/factory/spec/` | factory spec (local-only before) |
| `docs/sdlc/` | `docs/reference/sdlc/` | SDLC reference (local-only before) |
| `docs/temp/` | `docs/archive/temp/` | scratch archive (local-only before) |
| `docs/issues/qoc-findings.md` | `docs/meta/qoc-findings.md` | current issue register |
| `docs/review1204.md` | `docs/meta/reviews/2026-12-04-engine-review.md` | review |
| `docs/plans/dsh-review.md` | `docs/meta/reviews/dsh-review.md` | review |
| `docs/plans/ui-review.md` | `docs/meta/reviews/ui-review.md` | review |
| `docs/plans/langsmith-tracing.md` | `docs/plans/next/langsmith-tracing.md` | planned work |
| `docs/plans/tests/` | `docs/plans/next/tests/` | planned tests |

## Plan moves

| Old | New | Reason |
|---|---|---|
| `plans/active/background-tasks-non-blocking-sse.md` | `plans/done/` | implemented |
| `plans/active/engine-only-build-profile.md` | `plans/done/` | implemented (first iteration) |
| `plans/active/parallel-tool-und-subagent-implementierung.md` | `plans/done/` | implemented |
| `plans/active/quarkus-workflow-runner-hardening.md` | `plans/done/` | implemented |
| `plans/active/ext-04-decision-layer.md` | `plans/done/` | implemented |
| `plans/active/team-module-integration.md` | `plans/done/team/team-module-integration.md` | design completed; updated duplicate |
| `plans/active/saga-orchestration.md` | `plans/next/` | not started |
| `plans/active/qoc-app-plugin-platform.md` | `plans/next/` | not started |
| `plans/active/frontend-output-limit-and-tool-checkbox.md` | `plans/next/` | draft |
| `plans/active/e2e-security-test.md` | `plans/next/tests/` | planned test plan |
| `plans/active/team-module-integration.md` (older draft) | `archive/plans/team-module-integration-v3-draft.md` | duplicate/older draft |

## Meta changes

| Old | New |
|---|---|
| `meta/INDEX.md` | rewritten role-based entry |
| `meta/README.md` | rewritten documentation entry |
| `meta/reviews/` | new review index |
| `meta/DOCS-MAP.md` | this file |

## Verification

```bash
node docs/tools/check-docs.mjs
node docs/tools/check-doc-references.mjs
```

The docs check validates active links and anchors. The reference checker reports
stale code paths (`scripts/`, `reactflow/`, `docs/config`, old module paths) in
active documentation.
