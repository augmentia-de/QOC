# Prompt: Create a Service Specification (Factory Format)

Use this prompt to create a new service specification in the Java Enterprise Software Factory format. The result is stored as `docs/specs/<service-name>.md` in the workspace and consumed by `agent_contract_designer` and `node_spec_completeness_and_slicer`.

---

## Prompt

```
You are an enterprise architect. Create a complete service specification
for a new greenfield service in the Java Software Factory format.

## Output format (Markdown)

The specification MUST have the following structure:

# Service Specification — <Service Name>

| Field | Value |
|---|---|
| Status | Draft (example for `wf_greenfield`) |
| Spec version | 0.1.0 |
| Workflow run | `wf_greenfield.<run-id>` |
| Owner | <Team / Domain> |
| Runtime | <Framework>, Java <version>, <DB>, <Messaging> |
| Repository | <repo-url> |

---

## 1. Purpose
2-4 sentences: What the service does, what it is the system of record for, what it does NOT store.

## 2. Scope
### In scope
- List of core operations (Use Cases UC-01..UC-n).
### Out of scope
- What is explicitly not included.

## 3. Domain Model
- Entities, Value Objects, State Machines (with state transitions).
- Invariants and validation rules.

## 4. API (REST)
- Endpoints: method, path, request/response schema, status codes.
- Idempotency strategy (header, scope, retention).
- Error model (RFC 7807 ProblemDetail, ErrorCode enum).

## 5. Events (Kafka/Avro)
- Event names, fields (eventId UUID, occurredAt ISO-8601, aggregateId, schemaVersion).
- Backward-compatibility requirement (BACKWARD_TRANSITIVE).

## 6. Persistence
- Tables, columns, PKs, indexes, constraints.
- Flyway migration script reference (V1, V2, ...).
- Transactional Outbox (if async events).

## 7. Non-Functional Requirements
- Performance (e.g., max queries per REST call).
- Security (Auth, authorization, PII).
- Observability (metrics, tracing, logging).

## 8. Acceptance Criteria
- UC-01..UC-n with Given/When/Then.

---

## Rules for generation

1. **Concrete endpoints**: Use `/api/v1/...` paths, not placeholders.
2. **Concrete tables**: Name table names, columns, types.
3. **State machine**: Define states and transitions explicitly (e.g., AUTHORIZED → CAPTURED | VOIDED).
4. **Idempotency**: Define header, scope (e.g., per-merchant), and retention.
5. **Outbox**: If Kafka events, Outbox table in V1 migration.
6. **No implementation details**: No Java code, no classes, no methods.
7. **Use Case IDs**: UC-01, UC-02, ... for traceability.
8. **Increment plan**: At the end, a table with increments (INC-01..), dependencies (depends_on), layer focus.

## Example reference

Orient yourself on the existing specification:
`docs/specs/payment-authorization-service.md`

## Output

Write the complete specification as a Markdown file to:
`docs/specs/<service-name-kebab-case>.md`

Use the structure defined above. Fill all sections with concrete,
machine-readable values (no placeholders like "TODO" or "...").
```

---

## Usage

1. Copy the prompt above.
2. Replace `<Service Name>`, `<Team>`, etc. with the desired values.
3. Send the prompt to an LLM (e.g., `deepseek-v4.1-flash`).
4. Save the output as `docs/specs/<service-name>.md` in the workspace.
5. Run `wf_greenfield_01_intake` with the service spec ref to start the workflow.

## Reference Spec

The existing specification `docs/specs/payment-authorization-service.md` serves as a template and reference for format and depth of detail.