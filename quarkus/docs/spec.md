# Spec — hello-world REST API (`GET /api/greeting`)

Status: draft for review | Change type: feature (greenfield) | Verdict: READY_WITH_ASSUMPTIONS

## 1. Raw input

> Spec for a hello-world REST API. GET /api/greeting returns {message, timestamp}. Java 21, Quarkus.

## 2. Restatement

A single-endpoint HTTP service built with Java 21 and Quarkus. An unauthenticated
`GET /api/greeting` responds with HTTP 200 and a JSON body containing at least the
two fields `message` (string) and `timestamp`. Nothing beyond this endpoint is in scope.

## 3. Purpose

Minimal, verifiable service that exercises the Quarkus REST stack end to end
(build → run → call → assert JSON contract) and serves as a smoke/baseline target
for later work.

## 4. Functional scope

| ID | Requirement |
|----|-------------|
| FS-1 | `GET /api/greeting` returns HTTP 200 with `Content-Type: application/json`. |
| FS-2 | Body is a JSON object with exactly the fields `message` and `timestamp`. |
| FS-3 | `message` is a non-empty string; static for this scope: `"Hello, World!"`. |
| FS-4 | `timestamp` is generated server-side per request, UTC, ISO-8601 / RFC-3339 string (e.g. `2024-05-01T12:34:56.789Z`). |
| FS-5 | No request parameters, no request body, no headers required. |
| FS-6 | Every call is stateless and independent; no persistence. |
| FS-7 | Framework defaults apply for unknown paths (404) and unsupported methods (405). |

## 5. Project layout

```
.
├── pom.xml
├── docs/
│   └── spec.md
└── src/
    ├── main/
    │   ├── java/com/example/greeting/
    │   │   ├── GreetingResource.java      # JAX-RS resource, GET /api/greeting
    │   │   └── GreetingResponse.java      # record(message, timestamp)
    │   └── resources/
    │       └── application.properties     # port, defaults only
    └── test/
        └── java/com/example/greeting/
            └── GreetingResourceTest.java  # @QuarkusTest + RestAssured
```

## 6. Non-functional requirements

- **NFR-1** Java 21 (`maven.compiler.release=21`), Quarkus current stable BOM.
- **NFR-2** Port 8080, plain HTTP, no TLS, no external config or secrets.
- **NFR-3** Stateless: no database, no cache, no outbound calls.
- **NFR-4** Reproducible build: `mvn -q package` yields a runnable artifact; `mvn test` green.
- **NFR-5** Startup (dev mode) < 3 s; local p95 latency < 100 ms.
- **NFR-6** At least one integration test asserting 200 + both fields.
- **NFR-7** Minimal dependencies: Quarkus REST (RESTEasy Reactive) + Jackson only.
- **NFR-8** Default Quarkus logging; no secrets in logs, no PII.

## 7. Assumptions

- **A-1** Endpoint is public/unauthenticated; no API versioning beyond `/api`.
- **A-2** `message` is a constant English string, no localization, no `?name=` parameter.
- **A-3** `timestamp` is a JSON **string** in ISO-8601 UTC, not epoch millis, not a nested object.
- **A-4** Field names exactly `message` and `timestamp` (camelCase), no additional fields.
- **A-5** Build tool is Maven; single module; single instance deployment.
- **A-6** No CORS requirement (same-origin / server-to-server consumers only).
- **A-7** Tests use Quarkus `@QuarkusTest` with RestAssured.

## 8. Open points

- **O-1** Exact `message` text and whether personalization (`?name=`) is wanted → assumed static.
- **O-2** Timestamp representation (ISO-8601 string vs epoch millis) → assumed ISO-8601 string, UTC.
- **O-3** Strictness of JSON shape (are extra fields tolerated?) → assumed exactly two fields.
- **O-4** Maven vs Gradle → assumed Maven.
- **O-5** Whether health/metrics endpoints (`/q/health`, `/q/metrics`) are expected → assumed out of scope.
- **O-6** Deployment artifacts (container image, K8s manifests, CI) → assumed out of scope.

## 9. Won't have

- No persistence, database, ORM or migrations.
- No authentication, authorization or rate limiting.
- No additional endpoints, no POST/PUT/PATCH/DELETE, no CRUD.
- No health/metrics extensions, no tracing, no dashboards.
- No Dockerfile, no K8s manifests, no CI pipeline.
- No UI, no OpenAPI/Swagger contract authoring (only free framework defaults).
- No i18n, no caching layer, no pagination, no HATEOAS.

## 10. Acceptance criteria seed

- **AC-1** Given the service is running, When `GET /api/greeting`, Then HTTP 200 and `Content-Type: application/json`.
- **AC-2** Given a successful response, When the body is parsed, Then it is a JSON object whose keys are exactly `message` and `timestamp`.
- **AC-3** Given a successful response, Then `message` is a non-empty string equal to the configured greeting.
- **AC-4** Given a successful response, Then `timestamp` parses as an ISO-8601 UTC instant within ±5 s of the test clock.
- **AC-5** Given two consecutive calls, Then both succeed and the returned timestamps are non-decreasing.
- **AC-6** Given `POST /api/greeting`, Then HTTP 405; Given an unknown path, Then HTTP 404.
- **AC-7** Given a clean checkout on JDK 21, When `mvn test`, Then all tests pass.

## 11. Change classification

| Field | Value |
|-------|-------|
| `type` | feature (greenfield service) |
| `scope` | small — one endpoint, one response model, one test |
| `contract_impact` | yes — introduces a new public HTTP/JSON contract (additive; no existing consumers) |
| `breaking` | no |

## 12. Verdict

**READY_WITH_ASSUMPTIONS** — the request is unambiguous about framework, language and
endpoint contract. All gaps (message text, timestamp encoding, build tool, deployment)
are covered by safe, reversible defaults (A-1 … A-7). Implementation may proceed;
O-1 and O-2 should be confirmed before the contract is considered frozen.
