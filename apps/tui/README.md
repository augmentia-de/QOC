# QOC TUI (TypeScript client)

Minimal TypeScript client for the QOC engine REST API. Runs with Bun or Node.

## Run

```bash
cd apps/tui
bun install   # installs the TypeScript dev dependency for typecheck
QOC_URL=http://localhost:8080 bun run src/index.ts health
QOC_URL=http://localhost:8080 bun run src/index.ts run "sage hallo"
QOC_URL=http://localhost:8080 bun run src/index.ts chat
```

Set `QOC_TOKEN` for bearer-authenticated deployments.

## Tests

```bash
cd apps/tui
bun test
bun run typecheck
```

## Commands

- `health` – server health
- `agents` – list agents
- `sessions` – list sessions
- `run <prompt>` – one-shot prompt (streams live events)
- `chat` – interactive REPL (streams live events)

## Options

```bash
bun run src/index.ts run --format jsonl --thinking "hello"
bun run src/index.ts run --format pretty --tool-input "hello"
bun run src/index.ts run --quiet "hello"
```

| Option | Env | Description |
|---|---|---|
| `-u, --url` | `QOC_URL` | Server URL |
| `-t, --token` | `QOC_TOKEN` | Bearer token |
| `--format` | `QOC_FORMAT` | `auto`, `text`, `pretty`, `plain`, `json`, `jsonl`, `markdown` |
| `--json` | – | Shortcut for `--format json` |
| `--thinking` | `QOC_THINKING` | Show reasoning events |
| `--tool-input` | `QOC_TOOL_INPUT` | Show tool arguments |
| `--verbose` | `QOC_VERBOSE` | Show all diagnostic events |
| `--quiet` | `QOC_QUIET` | Print only the final result |
| `--color` | `QOC_COLOR` | `auto`, `always`, `never` |
| `--no-color` | `NO_COLOR` | Disable ANSI |
| `--max-tool-output` | `QOC_MAX_TOOL_OUTPUT` | Tool result truncation limit |
| `--full` | `QOC_FULL` | Never truncate tool results |
| `-a, --agent` | – | Agent for `run`/`chat` |
| `-s, --session` | – | Reuse an existing session |

Optional config: `~/.config/qoc/tui.json` or `$XDG_CONFIG_HOME/qoc/tui.json`.
Precedence: flags > environment > config file > defaults.

`auto` resolves to `pretty` in a TTY and `plain` otherwise. Text goes to
stdout; tools/subagents/retries/errors and finish metadata go to stderr.

JSONL emits one normalized event per line and a final `{"type":"result",...}`.
