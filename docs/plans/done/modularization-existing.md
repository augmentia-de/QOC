# Modularizing Existing QOC Parts (engine-addon-*)

**Status:** Plan (2026-11-23)
**Reference:** `docs/archive/temp/addon-architecture-analysis.md`, `docs/archive/temp/addon-migration-implementation-guide.md`

## Goal

Move existing optional engine parts (Decision, Provenance, Guardrails, A2A, Memory, Undo)
into separate Maven modules, analogous to `engine-addon-web`/`worktree`,
so that they are loaded dynamically via SPI + ServiceLoader and can be
selectively included/excluded in native builds.

## Candidates (Existing Code)

| Module | Source Packages | Heavy Deps | NoOp Fallback Available? |
|---|---|---|---|
| `engine-addon-memory` | `adapter/memory/`, `adapter/sql/SqlMemoryStore`, `runtime/tool/memory/`, `runtime/memory/` | none (SQL via engine) | ✅ NoOpMemoryStore |
| `engine-addon-decision` | `runtime/provider/client/TypeSafeDecisionAdapter`, `SystemOneHttpClient`, `runtime/decision/*` (triage, loop detector) | none (HTTP via SystemOneHttpClient) | ✅ NoOpDecisionModel |
| `engine-addon-provenance` | `adapter/sql/SqlProvenanceStore`, `adapter/sqlite/SqliteProvenanceStore`, `runtime/provenance/*` | none | ✅ NoOpProvenanceStore |
| `engine-addon-guardrails` | `runtime/guardrail/BuiltInGuardrails` | none | ✅ (registry empty) |
| `engine-addon-undo` | `runtime/tool/undo/*` | none | ✅ (no undo tools) |
| `engine-addon-a2a` | `http/a2a/*` (Quarkus side) | Quarkus A2A | Quarkus extension pattern |

## Prerequisite: ToolContributor SPI (Phase 1 ✅, Phases 2–4 pending)

The addon migration is already described in detail in `docs/archive/temp/addon-migration-implementation-guide.md`
(phases 1–4). Phase 1 (SPI) is implemented.
Phase 2 (addon contributors as packages) and Phase 3 (Maven modules) are still pending.

## Additional Steps for Decision/Provenance/Guardrails

These three use the `ExtensionPorts` pattern (NoOp defaults) but are
currently compiled directly into the `engine` module. To extract them as modules:

1. **Extend the SPI:** `ExtensionPortContributor` alongside `ToolContributor`:
   ```java
   public interface ExtensionPortContributor {
       void contribute(ExtensionPorts.Builder builder, EngineConfig config);
       default boolean enabled(EngineConfig config) { return true; }
   }
   ```
2. **Engine.create** loads contributors via ServiceLoader and builds `ExtensionPorts`.
3. **Move the module:** Code into `engine-addon-decision/` etc., with
   `META-INF/services/...ExtensionPortContributor`.
4. **NoOp fallback:** If the module is missing → NoOp (as today).

## Effort

| Phase | Content | Effort |
|---|---|---|
| Phase 2 (addon contributors as packages) | Web, Worktree as contributor classes | 2–4 days |
| Phase 3 (Maven modules + native profiles) | Module split, ServiceLoader, native profiles | 3–7 days |
| Phase 4 (Quarkus addons build-time) | CDI `@IfBuildProperty` | 3–5 days |
| ExtensionPort SPI + Decision/Provenance/Guardrails | New SPI + 3 modules | 3–5 days |

**Total:** ~2–3 weeks for complete modularization of the existing parts.

## Impact on Chat

See `docs/reference/factory/externalization-audit.md` sections 1–2. The chat core always
remains available; optional features degrade gracefully (NoOp/tool missing).
No loss of functionality in standard operation (`engine-all` aggregator bundles everything).

## Next Step

Implement Phase 2 of the addon migration: extract `WebToolContributor` and
`WorktreeToolContributor` as classes (still in the `engine` module),
then Phase 3 (module split). Or first the `ExtensionPortContributor` SPI
for Decision/Provenance/Guardrails.
