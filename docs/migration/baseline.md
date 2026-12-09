# Baseline – Spring-Migration

> **Date:** 2026-12-09
> **Branch:** `spring-harness` (from `main`, commit `81553119`)
> **Purpose:** reproducible starting point every migration phase is compared
> against. Numbers are measured in this checkout, not copied from the guide.

## Build and test commands

```bash
# clean offline build (dependency cache is warm)
mvn -o -DskipTests package

# full test baseline (record the surefire summary)
mvn test 2>&1 | tee baseline-tests.log
grep -E "Tests run:" baseline-tests.log | tail -1

# CI gate
./run/ci.sh
```

## Measured size (main code)

| Module | Java files | LOC | Test files |
|---|---:|---:|---:|
| `engine` | 484 | 32 637 | 208 |
| `engine-addons/*` | 37 | 3 803 | 23 |
| `workflow-runner` | 149 | 22 266 | 95 |
| `workflow-runner-utils` | 11 | 1 032 | 4 |
| `team/api` + `team/impl` + `team/quarkus` | 72 | 5 107 | 17 |
| `quarkus` | 146 | 22 987 | 81 |
| `cli` | 14 | 1 502 | 2 |

## Measured counts

| Metric | Value |
|---|---:|
| Test source files (`src/test/**/*Test*.java`) | 418 |
| `@Test` annotations | 2 298 |
| `@Path("…")` annotations in `quarkus/src/main/java` | 177 |
| Quarkus config keys (`application.properties`) | 255 |
| SQL migration files (`V*__*.sql`) | 100 |

The test inventory is maintained in [`docs/meta/TEST-INVENTORY.md`](../meta/TEST-INVENTORY.md)
and checked by `./run/count-tests.sh --check`.

## Persistence

| Area | Location |
|---|---|
| Engine SQL + SQLite schema | `engine/src/main/resources/db/migration` (QOC versions) |
| Team schema | `team/impl/src/main/resources/db/migration` (V100+) |
| Runtime data | `data/` (SQLite) or PostgreSQL via `QOC_DB_*` |

Schema dump for rollback comparison:

```bash
# PostgreSQL
pg_dump --schema-only "$QOC_DB_URL" > baseline-schema-postgres.sql
# SQLite
sqlite3 data/*.db .schema > baseline-schema-sqlite.sql
```

## HTTP contracts

```bash
grep -rhoE '@Path\("[^"]*"\)' quarkus/src/main/java | sort -u > baseline-paths.txt
```

The endpoint list is part of the Phase-8 parity corpus. Every path must exist
with the same contract after the host migration.

## Configuration

- `quarkus/src/main/resources/application.properties` (255 keys) is the
  authoritative input for the `@ConfigurationProperties` mapping in Phase 8.
- `.env.example` documents environment variable names; values never enter the
  repository.

## Parity corpus

See [`parity/README.md`](parity/README.md). The corpus is extended with real
event streams in Phase 1 and with HTTP captures in Phase 8.

## Rule

After every phase: baseline tests stay green, the test count never drops below
this baseline, and no `TODO`/`@Disabled` is added without an issue reference.
