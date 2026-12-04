# 18 — Scheduled Trigger Node (`node_scheduled_trigger`)

> **Status:** Implemented in `workflow-runner-utils`; cron parsing is deliberately small.
> **Source:** `workflow-runner-utils/src/main/java/de/augmentia/qoc/workflowrunner/utils/ScheduledTriggerNode.java`

A deterministic workflow node that gates execution until a schedule is met. Use it as the first node of a workflow to run it on a schedule, or anywhere to pause until a time condition holds.

## Node type

- Backend ID: `node_scheduled_trigger` (alias `scheduled_trigger`)
- Registered via `workflow-runner-utils` (`UtilsNodeContributor`), ServiceLoader
- Output: `status` / `outcome` = `TRIGGERED` or `WAITING`, plus `trigger_reason` and timing fields
- Global status: `SUCCESS` when triggered, `AWAITING_INPUT` when waiting

## Options (node args)

| Option | Type | Default | Description |
|---|---|---|---|
| `cron` (alias `schedule`) | string | `""` | Cron-like expression: `minute hour [day month weekday]` |
| `interval_seconds` (alias `interval`) | number | `0` | Recurring interval in seconds |
| `at` (aliases `datetime`, `trigger_at`) | string | `""` | One-time ISO datetime, with offset or local |
| `delay_seconds` (alias `delay`) | number | `0` | Wait N seconds, then trigger |
| `recurring` | boolean | `false` | Reset the delay after triggering; only used by `delay_seconds` |
| `input_path` (aliases `inputPath`, `file`, `file_path`, `filePath`) | string | `""` | Read schedule JSON from a file |
| `timezone` (aliases `tz`, `zone`) | string | system default | IANA zone id (e.g. `Europe/Berlin`) |

Options can also be passed via the node input as JSON. Input values are merged first; explicit node options take precedence. A non-JSON input that looks like a cron expression is treated as `cron`.

## Behaviour

| Configuration | Behaviour |
|---|---|
| **No schedule** | Triggers immediately (`TRIGGERED`). |
| `at` | If now is at/after the timestamp → `TRIGGERED`; otherwise `WAITING` (`AWAITING_INPUT`). Does **not** sleep. |
| `delay_seconds` | Blocks the node until the delay has elapsed, then `TRIGGERED`. With `recurring=true`, the next delay starts after the trigger. |
| `interval_seconds` | If the interval since `scheduled_trigger_last` has elapsed → `TRIGGERED` and updates the timestamp; otherwise `WAITING`. |
| `cron` | Matches the current minute; if it matches → `TRIGGERED`; otherwise `WAITING`. |
| `input_path` | Reads the file; on error falls back to the node input and records `input_error`. |
| Invalid `at` | `WAITING` with `at_error`. |
| Invalid `timezone` | Falls back to the system default and records `timezone_error`. |

### Important semantics

- `cron` and `interval_seconds` are **gates, not schedulers**. The workflow pauses at `AWAITING_INPUT` and must be resumed externally; the node does not spawn a timer.
- `delay_seconds` is the exception: it sleeps inside the node. Long delays block a worker thread and are unsuitable for serverless/request-scoped runtimes.
- `recurring` only affects `delay_seconds`. `interval_seconds` always updates `scheduled_trigger_last` when it triggers.
- Negative `interval_seconds` / `delay_seconds` from explicit options are clamped to 0. **Known gap:** negative values read from the input JSON are not re-clamped after parsing.

## Cron syntax

Supported fields (2–5):

```text
minute hour [day-of-month month day-of-week]
```

| Syntax | Supported | Example |
|---|---|---|
| `*` | yes | `*` |
| `*/n` | yes | `*/5` |
| number | yes | `9` |
| range `a-b` | yes | `1-5` |
| comma list | yes | `1,3,5` |
| names (`MON`, `JAN`) | **no** | use `1-5` |
| `?`, `L`, `#` | **no** | — |
| range with step (`1-5/2`) | **no** | — |

Day-of-week: `1` = Monday … `7` = Sunday.

## Examples

Weekdays at 09:00:

```json
{ "cron": "0 9 * * 1-5" }
```

Every 5 minutes (the workflow resumes and checks the interval):

```json
{ "interval_seconds": 300 }
```

One-time:

```json
{ "at": "2026-12-01T09:00:00+01:00" }
```

Delay 60 seconds (blocks the node):

```json
{ "delay_seconds": 60 }
```

Recurring delay:

```json
{ "delay_seconds": 60, "recurring": true }
```

## Limitations

- No `max_runs` or end date in v1.
- Cron matching is minute-granular; there is no exact-second trigger.
- No persisted scheduler process; the workflow must be resumed.
- `delay_seconds` blocks a worker thread; use `at` or `interval_seconds` for long waits.
- Cron names (`MON-FRI`) are not supported.
- Negative values from input JSON are not clamped (code gap).
