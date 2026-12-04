# AGENTS.md – Project Constitution (`qoc`)

> **Project Path:** `/home/torsten/dev/my-projects/2oc/qoc`
> **Company-OS Path:** `/home/torsten/dev/my-projects/company`

## 1. Top-Level Directives (execute before EVERY task)
1. **Load company brain:** Read the central guardrails in Company-OS first:
   * `/home/torsten/dev/my-projects/company/AGENTS.md`
   * `/home/torsten/dev/my-projects/company/brain/TASTE_PRINCIPLES.md`
   * `/home/torsten/dev/my-projects/company/brain/VOICE.md`
   * `/home/torsten/dev/my-projects/company/brain/memory/ANTI_PATTERNS.md`
2. **Load project context:** Then read the local state of this Java/Maven project:
   * `.ai/FACTS.md`
   * `.ai/ARCHITECTURE.md`
   * `.ai/memory/LESSONS_LEARNED.md` (if present)
3. **Respect hard gates:** Check `/home/torsten/dev/my-projects/company/fleet/gates/HARD_GATES.md` before any critical action.
4. **Never overwrite history:** Always append to log, memory, and ADR files chronologically with timestamp (`YYYY-MM-DD HH:MM`).

## 2. Java / Maven / MCP Working Rules
* **Build & Tests:** Every code change must compile and pass via Maven. The fast loop is `mvn test`; the commit gate is `mvn verify` (runs JaCoCo 0.80 and ArchUnit). The full local gate is `./scripts/ci.sh` (Maven verify, docs check, test inventory, catch guardrail).
* **Java Validation:** Use Java for application, artifact, and publication validation. Final examples and reader commands must run without Python. Use the existing Java verifier before creating new validation helpers. Keep temporary development helpers outside delivered artifacts.
* **Docs & Test Inventory:** After changing docs/status, run `node docs/tools/check-docs.mjs`. After adding/removing tests, run `./scripts/count-tests.sh --write` and commit `docs/meta/TEST-INVENTORY.md` together with the tests.
* **MCP Tool Hygiene:** Every MCP tool needs precise, unambiguous descriptions (per `VOICE.md`) and strict input validation.
* **Skills & Roles:** Use the central roles and skills from `/home/torsten/dev/my-projects/company/fleet/roles/` and `/home/torsten/dev/my-projects/company/skills/`.

## 2a. Framework Edges (Code Graph)
* A symbol with `in_degree = 0` in the code graph is **not** necessarily unused. Framework entry points (Quarkus `@BuildStep`, Spring `@Bean`, CDI producers) have no incoming call edges but are invoked by the framework. Check framework conventions before deleting.
* Verify code-graph results via `read`/`grep` before code changes (Edge Provenance: EXTRACTED vs. INFERRED).

## 3. Mandatory Completion (close the loop)
After every completed task in `qoc`:
0. Run `./scripts/ci.sh` (or the affected module's `mvn verify` plus the docs/test-inventory checks). No commit without a green gate.
1. Record new project facts or changed MCP tools in `.ai/FACTS.md` / `.ai/ARCHITECTURE.md`.
2. Enter important Java/MCP insights in `.ai/memory/LESSONS_LEARNED.md` (and cross-project lessons in Company-OS).
3. Log costs and results in the central ledger `/home/torsten/dev/my-projects/company/ops/cost_ledger.csv` (with project tag `qoc`).