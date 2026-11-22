# Spec Review — hello-world REST API (`GET /api/greeting`)

## Raw input

> Spec for a hello-world REST API. GET /api/greeting returns {message, timestamp}. Java 21, Quarkus.

## Restatement

Build a minimal, greenfield HTTP service using Quarkus on Java 21 that exposes exactly one
read-only endpoint: `GET /api/greeting`. The endpoint returns a JSON object with two fields,
`message` (a human-readable greeting string) and `timestamp` (a point-in-time marker for
when the response was produced). No persistence, no auth, no request parameters, no state.

## Purpose

Establish a smallest-possible, verifiable REST service that proves the toolchain
(Java 21 + Quarkus build, packaging, run) end-to-end and serves as a template/skeleton for
subsequent services. Success is measured by: build passes, service starts, endpoint returns
a well-formed response.

## Functional scope

In scope:

- F1 — `GET /api/greeting` responds with HTTP 200 and `Content-Type: application/json`.
- F2 — Response body is a JSON object containing exactly the keys `message` and `timestamp`.
- F3 — `message` is a non-empty string (default content fixed at implementation time, see Open points).
- F4 — `timestamp` is a server-generated point-in-time value, produced per request.
- F5 — The endpoint accepts no query parameters, no path parameters, no request body;
  any supplied body is ignored (no `400` on body presence for `GET`).
- F6 — Service is runnable locally on a configurable port (Quarkus default `8080`).

Out of scope (see *Won't have*): persistence, multi-language/i18n greetings, auth, rate limiting,
additional endpoints, UI.

## Project layout

```
.
├── pom.xml                        # Quarkus BOM, Java 21 (maven.compiler.release=21)
├── src/main/java/<group>/<artifact>/
│   ├── GreetingResource.java      # JAX-RS @Path("/api/greeting"), GET handler
│   └── GreetingResponse.java      # record GreetingResponse(String message, String timestamp)
├── src/main/resources/
│   └── application.properties     # quarkus.http.port, log config
├── src/test/java/<group>/<artifact>/
│   └── GreetingResourceTest.java  # QuarkusTest / REST Assured contract test
└── docs/spec.md                   # this document
```

Notes:
- `<group>`/`<artifact>` package naming to be fixed at implementation time (Open point O1).
- Quarkus extension required: `quarkus-rest` (RESTEasy Reactive / `quarkus-rest-jackson`) for
  JSON serialization.
- Tests use `quarkus-junit5` + `rest-assured`.

## Non-functional requirements

- NFR1 — Runtime: Java 21 (LTS). Compilation target and toolchain release 21.
- NFR2 — Framework: Quarkus (current stable release line); no Spring, no additional frameworks.
- NFR3 — Response latency: p95 < 50 ms for `GET /api/greeting` under local single-client load
  (trivial workload; this is a smoke-level target, not a benchmark).
- NFR4 — Cold start / build: `mvn package` completes in a standard CI environment; startup in
  dev mode under a few seconds.
- NFR5 — Statelessness: no server-side state, no sessions, no DB; horizontally scalable by nature.
- NFR6 — Observability: standard Quarkus access/application logging; no custom metrics required.
- NFR7 — Testability: at least one automated integration test covering the contract (status,
  content type, fields, field types).
- NFR8 — No secrets, no external network calls at runtime.
- NFR9 — Idempotent and safe (`GET` semantics; no side effects).

## Assumptions

- A1 — Greenfield: no existing codebase to integrate with; repository may be empty.
- A2 — Build tool is Maven (Gradle not implied by the input; Maven chosen as Quarkus default).
- A3 — Maven coordinates default to `com.example.hello` / `hello-api` unless told otherwise.
- A4 — `message` is a static constant (e.g. `"Hello, World!"`).
- A5 — `timestamp` is serialized as ISO-8601 with offset (e.g. `2024-01-01T12:00:00Z`),
  generated server-side, in UTC.
- A6 — No authentication/authorization is required for this service.
- A7 — Default HTTP port `8080`; overridable via configuration/environment.
- A8 — Single deployment target (local / container later); no cloud-specific requirements.
- A9 — English-only content; no i18n.
- A10 — API versioning is not required for this endpoint.

## Open points

- O1 — Target package name and Maven `groupId`/`artifactId` (defaulting to `com.example.hello` /
  `hello-api` if unconfirmed).
- O2 — Exact `message` content — fixed literal vs. parameterized (e.g. `?name=`). Input implies
  static; parameterization would be a separate change.
- O3 — Exact `timestamp` representation: ISO-8601 string (assumed) vs. epoch milliseconds
  (numeric). Contract-affecting if changed later — must be pinned before implementation.
- O4 — Timezone semantics: UTC (assumed) vs. server-local.
- O5 — Required Quarkus version pinning policy (latest stable vs. fixed LTS).
- O6 — Whether a Dockerfile / native build (`quarkus.native`) is in scope. Not implied; excluded.
- O7 — Error-shape contract (problem+json vs. default) — not applicable to a single happy-path
  endpoint, but undefined.
- O8 — Whether `timestamp` should be the request-received or response-generated instant.

## Won't have

- No write endpoints (POST/PUT/PATCH/DELETE), no additional resources or routes.
- No database, ORM, migrations, or any persistence.
- No authentication, authorization, API keys, or TLS termination configuration.
- No rate limiting, caching headers, ETags, or conditional requests.
- No i18n / localization / multi-language greetings.
- No pagination, filtering, sorting, request parameters.
- No frontend/UI, no OpenAPI/Swagger generation requirement (may be added without spec change).
- No metrics/tracing stack (OpenTelemetry, Prometheus), no health/readiness endpoints — unless
  later requested as a separate change.
- No native-image build, no Dockerfile, no CI pipeline definition.
- No versioning scheme (`/api/v1/...`) at this stage.

## Acceptance criteria seed

- AC1 — Given the service is running, when `GET /api/greeting` is called, then the response status
  is `200`.
- AC2 — Given the same, the response `Content-Type` is `application/json`.
- AC3 — The JSON body has exactly the properties `message` and `timestamp` (no extra, none missing).
- AC4 — `message` is a non-empty string.
- AC5 — `timestamp` is present and parseable as the agreed representation (O3/O4).
- AC6 — Two consecutive calls produce timestamps that are non-decreasing (per-request generation,
  F4).
- AC7 — `mvn package` succeeds on Java 21 with no test failures.
- AC8 — An automated `GreetingResourceTest` asserts AC1–AC4.
- AC9 — Response is unchanged in shape when a request body is supplied to the `GET` (F5).

## Change classification

| Field | Value |
|---|---|
| `type` | `feature` (greenfield, new capability) |
| `scope` | `small` — 1 resource, 1 response DTO, 1 test, build config |
| `contract_impact` | `additive` — introduces a new public HTTP contract (`GET /api/greeting`) with a fixed 2-field response shape; no existing contract altered |
| `breaking` | `false` — no consumers exist yet; nothing is removed or changed |
| `risk` | `low` — no persistence, no auth, no external dependencies |

## Verdict

`READY_WITH_ASSUMPTIONS`

The change is small, well-bounded, and contractually unambiguous in shape (two named fields on a
single `GET`). It is implementable now under stated assumptions A1–A10. Blocking-quality gaps do
not exist, but two contract-affecting details are under-specified and must be confirmed before
implementation to avoid rework: the `timestamp` representation (O3) and its timezone semantics
(O4). Naming/coordinates (O1) and message content (O2) are low-cost to adopt as assumed defaults.
