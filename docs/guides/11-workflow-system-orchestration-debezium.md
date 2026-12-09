# 11 — System Orchestration with Debezium: Successful Run (2026-12-02)

> **Status:** Historical run report. Not a current specification; re-run before relying on counts, node IDs or gate results.
> **Related:** [10 — Greenfield-Workflow](10-workflow-greenfield.md), [12 — HITL Rework Analysis](12-workflow-hitl-rework-analysis.md).

## Result

- Workflow: `wf_system_orchestration_debezium`
- Run: `ses_4015e7faebca0c009614bddd173fedf1`
- Status: **COMPLETED**, final node `end`
- HITL: `sub_spec_authoring/hitl_review` approved (resume count 1)
- Increments: `INC-01` … `INC-05` completed
- Verification gates 1–6: **PASS**
- Decision `sub_verification.output.gate_status == 'PASS'` → `end`

## Generated system

Workspace: `docs/archive/temp/project-workspace`

- `payment-service` (Spring Boot 3.3.5, Java 21, base package `com.example.payment`)
  - 58 main Java files, 6 test files
  - REST API for authorize/capture/void/refund and user management
  - PostgreSQL/Flyway migration, Avro event schemas, transactional outbox
  - `mvn test`: **BUILD SUCCESS**, 39 tests, 0 failures
  - `ArchitectureTest` (ArchUnit) green
- `docs/system-spec.md`: the approved system specification
- `infra/debezium/`
  - `docker-compose.yml` (PostgreSQL 20000, Kafka 20002, Debezium Connect 21000)
  - `connector.json` (`payment-service-cdc-connector`)
  - `application.properties`
  - `src/main/java/com/example/payment/cdc/CdcEventConsumer.java`

## What made the run possible

The workflow was not only "run"; several defects in the engine and in the
workflow/agent definitions had to be fixed first:

1. **Sub-workflow inlining scoping** (`SubWorkflowExpander`)
   - Conditions, `${node.output}` templates, `contextRefs`, branch targets and
     default targets are now prefixed together with the node IDs.
   - `${...}` placeholders now accept slash-separated inlined IDs
     (`${sub_payment_service/start.output}`).
2. **Agent resolution** (`DefaultNodeDispatcher.findAgent`)
   - The global agent store is authoritative. Inline agent stubs in workflow
     files no longer shadow the real prompt, tools and `maxTokens`.
3. **Import modes**
   - `ENGINE_AGENT_IMPORT_OVERWRITE=true` and
     `ENGINE_WORKFLOW_IMPORT_OVERWRITE=true` make `qoc-config` authoritative on
     host restart; `start-host.sh` enables both for development.
4. **Increment progress** (`IncrementDispatcher`)
   - Completed increments are skipped. Previously `INC-01` was selected forever.
5. **Scoped node lookups**
   - `n_slicer`, `n_contracts` and `n_assets` are resolved relative to the
     current inlined node prefix, not only at the graph root.
6. **Gate status propagation** (`WorkflowStepProviderImpl`)
   - `gate_status` is mirrored into `lastStatus`, so `status == 'PASS'` edges
     work for deterministic gates.
7. **Provider robustness**
   - Well-formed DeepSeek DSML tool-call markup is recovered and executed
     (`ToolCallLeakParser`); orphan tool results are ignored instead of aborting
     the turn.
   - Agent `maxTokens` now overrides the global output limit; factory agents get
     a 200-step work budget.
8. **Workflow I/O**
   - Structured job descriptors are sent as JSON (not `Map.toString()`).
   - `FileWriter` writes relative to the run workspace and can return content.
   - The missing `project-default.md.tmpl` exists in classpath and `qoc-config`.
9. **Factory gates**
   - Real SQL migrations are statically validated when no Flyway command/plugin
     is configured; placeholder-only files are ignored.
10. **Deterministic system spec review**
    - `wf_system_spec_review` writes the provided system spec and pauses for HITL
      approval. This avoids the repository AGENTS.md context leaking into the
      spec interviewer (which previously produced a spec for the wrong domain).
11. **Test authoring repair loop**
    - `sub_test_authoring` is one writer + end; the real gate is `n_fast_probe`.
    - Unit-test failures route back to test authoring; compile failures route to
      the build loop.
12. **Auto-resume script**
    - `run/run-workflow-auto-resume.sh` now uses the synchronous run/resume
      endpoints with long timeouts. Polling plus short resume timeouts caused
      concurrent executions of the same run and corrupted workspaces.

## Reproduce

```bash
cd /home/torsten/dev/my-projects/2oc/qoc
./start-host.sh up          # development host, port 8090
rm -rf docs/archive/temp/project-workspace && mkdir -p docs/archive/temp/project-workspace
run/run-workflow-auto-resume.sh \
  wf_system_orchestration_debezium \
  /tmp/system-input.json
```

Input used:

```json
"Create a payment authorization service with user management. Expose REST endpoints for authorize, capture, void and refund; persist payment authorizations in PostgreSQL with Flyway; publish Kafka domain events through a transactional outbox; achieve at least 80% test coverage. Add Debezium CDC infrastructure for the PostgreSQL database."
```

## Verification

Full Maven suite in `qoc/`:

```bash
mvn test
```

Result: **BUILD SUCCESS** (exit 0).
