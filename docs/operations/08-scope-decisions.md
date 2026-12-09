# Scope Decisions – HA, Native SQLite, SBOM Gate

> **Status:** decided · 2026-12-08
> **Purpose:** Record deliberate non-goals so they are not re-opened as
> accidental gaps. Each section states the decision, why it was made, what is
> guaranteed today, what is explicitly not guaranteed, and what would trigger a
> revisit.

These are **scope decisions**, not missing implementations. The common theme is:
do not ship a half-working version of a capability whose failure mode is worse
than its absence.

---

## 1. Single-instance is enforced; full HA is out of scope

### Decision

QOC runs **one writer per database**. `engine.instance.mode=multi` is rejected
at startup with an explicit error. The default and only supported value is
`single`.

### Why

Several core paths are process-local:

- live SSE delivery (`EventBus`),
- HITL wakeups for questions and approvals (`WebQuestionSource`,
  `WebApprovalSource`),
- active prompt tracking (`running`),
- workflow run control (`WorkflowRunControl`).

Two instances against the same database would look healthy but silently split
these paths. A prompt could run on instance A while its approval is answered on
instance B; a terminate request on B would not interrupt A; the same workflow
run could be resumed twice. That failure mode is worse than a clear
"single instance only" error.

### What is guaranteed today

- No silent split-brain: `InstanceMode.parse("multi")` fails fast.
- One writer per database, so claims and workflow state have one owner.
- Durable claims, `ClaimLease` heartbeat, crash recovery, and a durable
  `WorkflowRunControl` termination probe already exist. They are the
  groundwork for HA, not HA itself.
- Cross-instance workflow termination is partially covered by
  `RunTerminationProbe` reading the durable `TERMINATED` state before the next
  node.

### What is explicitly not guaranteed

- no zero-downtime rolling deploy,
- no automatic failover when an instance dies,
- no horizontal scaling across nodes,
- no cross-instance delivery for all HITL and SSE paths,
- no maintenance without a restart window.

In-flight prompts and workflows are recovered after a restart, but the restart
is not seamless.

### What full HA would require

- a durable event/wakeup channel (DB queue, outbox worker, or message broker),
- cross-instance HITL delivery and SSE replay,
- lease-based, idempotent prompt and workflow execution,
- cross-instance termination for every execution path, not only workflow nodes,
- session affinity or fully shared session state,
- coordinated migrations and lock handling,
- split-brain and chaos tests.

### Revisit when

- the availability target requires failover or rolling deploys,
- more than one replica is needed for capacity,
- or multi-node operation becomes a product requirement.

Until then, the guard is the honest contract.

---

## 2. SQLite is Dev/Test only; Native SQLite is out of scope

### Decision

SQLite remains supported for local development and tests. It is **not** a
production database and **not** part of the native-image target. The native gate
smoke-tests the memory mode, not SQLite.

### Why

SQLite works in the JVM and is covered by adapter tests, including foreign keys
and WAL handling. Native SQLite is a different risk class:

- `sqlite-jdbc` needs native libraries and GraalVM reflection/resource
  configuration,
- the native build matrix grows (glibc/musl, architectures, builder images),
- SQLite has a single-writer model; multi-instance is impossible by design,
- backup, WAL checkpointing, and file locking need their own runbook,
- every GraalVM or JDBC update can break the native path,
- migrations must stay correct for both PostgreSQL and SQLite.

A native SQLite build that only works on the developer machine is worse than a
documented "not supported".

### What is guaranteed today

- PostgreSQL is the production path: backups, PITR runbook, concurrent access,
  and migrations are documented in [`BACKUP-RESTORE.md`](../../deploy/BACKUP-RESTORE.md).
- SQLite is usable for Dev/Test via the SQLite migrations and adapter tests.
- The native gate builds and starts the memory-mode runner, including a
  `/api/health` check.
- The deployment documentation states the limitation instead of implying
  support.

### What is explicitly not guaranteed

- no persistent native single-node without PostgreSQL,
- no production support for SQLite,
- no native SQLite backup/restore or WAL runbook,
- no multi-instance SQLite.

### Revisit when

- an edge/offline/appliance deployment requires local persistence,
- a demo or evaluation environment cannot provide PostgreSQL,
- or a single-binary product needs durable local state.

A revisit must include a native SQLite CI gate, a backup/restore test, WAL and
locking documentation, and an explicit "single writer only" statement.

---

## 3. SBOM is generated; the vulnerability scan is advisory

### Decision

- `mvn -P sbom verify` produces a CycloneDX SBOM (`target/qoc-sbom.json`).
- CI uploads the SBOM as an artifact.
- Trivy scans the SBOM for `CRITICAL` findings with `ignore-unfixed` and
  `exit-code: 0` — **advisory**, not blocking.
- `npm audit --omit=dev --audit-level=high` is the **blocking** frontend gate.

### Why

A blocking Java scan is only useful if its failure modes are understood:

- the vulnerability database must be reachable from CI,
- false positives need a triage and allowlist process,
- unfixed findings must not freeze development indefinitely,
- NVD/scanner updates can turn a previously green build red without a code
  change,
- a blocking gate without an exception process becomes a release blocker for
  the wrong reasons.

During the decision run, the Trivy DB download failed locally because the
container could not resolve the mirror. Enabling a blocking gate without a
verified DB path would make CI red for infrastructure reasons, not security
reasons. The SBOM and the advisory scan still provide visibility; the frontend
has a hard gate for its production dependencies.

### What is guaranteed today

- A reproducible SBOM exists for every relevant build.
- Critical Java findings are visible in the CI log and can be reviewed.
- Frontend production dependencies are checked with a blocking `npm audit`.
- The CI does not depend on Trivy DB availability for a green build.

### What is explicitly not guaranteed

- a critical Java dependency vulnerability does not automatically block a merge,
- the advisory log is not a substitute for a human review,
- no SARIF/code-scanning integration yet.

### Revisit when

- the Trivy DB is reliably reachable from CI,
- a policy exists (for example: `CRITICAL` only, `ignore-unfixed`, allowlist
  with expiry and owner),
- a triage/exception process is defined,
- SARIF upload or GitHub code scanning is available.

Then the scan can move from advisory to blocking without turning CI into a
random failure source.

---

## 4. Summary

| Area | Current guarantee | Explicit non-goal | Trigger to revisit |
|---|---|---|---|
| HA / Multi-instance | One writer per DB; `multi` fails fast; recovery and lease groundwork | Failover, rolling deploy, horizontal scaling, cross-instance HITL/SSE | Availability SLO, multiple replicas, multi-node capacity |
| SQLite / Native | PostgreSQL production path; SQLite Dev/Test; native memory smoke | Native SQLite, production SQLite, SQLite HA | Edge/offline/appliance with local persistence |
| SBOM / Supply chain | SBOM artifact; advisory Trivy; blocking `npm audit` | Automatically blocking Java CVE gate | Stable Trivy DB, triage policy, SARIF/code scanning |

The point of these decisions is **predictability**: no HA that only looks like
HA, no native database that only works on one machine, and no blocking gate
that fails for reasons unrelated to the code.
