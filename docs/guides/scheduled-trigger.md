# Scheduled Trigger Node (`node_scheduled_trigger`)

A deterministic workflow node that gates execution until a schedule is met.
Use it as the first node of a workflow to run it on a schedule, or anywhere
to pause until a time condition holds.

## Node type

- Backend ID: `node_scheduled_trigger` (alias `scheduled_trigger`)
- Registered via `workflow-runner-utils` (`UtilsNodeContributor`), ServiceLoader.

## Options (node args)

| Option | Type | Default | Description |
|---|---|---|---|
| `cron` | string | `""` | Cron-like expression: `minute hour [day month weekday]` |
| `interval_seconds` | number | `0` | Recurring interval in seconds |
| `at` | string | `""` | One-time ISO datetime (with or without offset) |
| `delay_seconds` | number | `0` | Wait N seconds, then trigger |
| `recurring` | boolean | `false` | Reset the delay/interval after triggering |
| `input_path` | string | `""` | Read schedule JSON from a file |
| `timezone` | string | system default | IANA zone id (e.g. `Europe/Berlin`) |

Options can also be passed via the node input as JSON (input overrides are merged,
opts take precedence).

## Behavior

- **Not yet due** → returns `WAITING`, workflow pauses (`AWAITING_INPUT`).
- **Due** → returns `TRIGGERED`, workflow continues.
- No schedule given → triggers immediately.
- Negative `interval_seconds` / `delay_seconds` are clamped to 0.

## Examples

Cron (weekdays at 09:00):
```json
{ "cron": "0 9 * * MON-FRI" }
```

Every 5 minutes:
```json
{ "interval_seconds": 300, "recurring": true }
```

One-time:
```json
{ "at": "2026-12-01T09:00:00+01:00" }
```

Delay 60 s:
```json
{ "delay_seconds": 60 }
```

## Limitations

- Cron parsing is simplified (minute, hour, day-of-month, month, day-of-week).
  No `L`, `#`, `?`, ranges with steps beyond `*/n`.
- Timezone defaults to the JVM system default unless `timezone` is set.
- No `max_runs` / end date in v1.
