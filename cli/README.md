# QOC CLI

Command-line client for the QOC engine (REST/SSE). Java 21, Picocli 4.7.7.

## Build

```bash
cd qoc
mvn -pl cli -am package -DskipTests
```

Produces `cli/target/qoc-cli-1.0.0-SNAPSHOT.jar` (shaded, ~3.7 MB) with Main-Class `de.augmentia.qoc.cli.QocCli`.

## Start

```bash
java -jar cli/target/qoc-cli-1.0.0-SNAPSHOT.jar --help
```

## Global Options

Options belong to the respective subcommand (not the root):

```bash
java -jar qoc-cli-1.0.0-SNAPSHOT.jar health -u http://localhost:8081
```

| Option | Env | Description |
|---|---|---|
| `-u, --url` | `QOC_URL` | QOC server base URL (default: `http://localhost:8080`) |
| `-t, --token` | `QOC_TOKEN` | Bearer token for OIDC mode |

## Commands

### health

```bash
qoc health -u http://localhost:8081
```

Checks `GET /api/health`.

### session

```bash
qoc session list -u http://localhost:8081
qoc session create -a build -u http://localhost:8081
qoc session show <id> -u http://localhost:8081
qoc session delete <id> -u http://localhost:8081
```

Session ID is stored at `~/.qoc/session` on `create` and reused by `run`/`chat`.

### run

```bash
qoc run -u http://localhost:8081 -a build "Briefly explain what QOC is."
```

Single prompt; output to stdout, metadata to stderr.

### chat

```bash
qoc chat -u http://localhost:8081 -a build
```

Interactive REPL (JLine). Empty input or `exit`/`quit` ends the session.

### agent

```bash
qoc agent list -u http://localhost:8081
```

### model

```bash
qoc model list -u http://localhost:8081
```

Prints the raw JSON of the `/api/model` response.

## Notes

- The CLI default port is `8080`; deployments typically run on `8070`/`8071`/`8081`. Set `-u` accordingly.
- `run` and `chat` stream live events via `GET /api/event` (SSE): text deltas are printed immediately, tool/subagent events go to stderr.
- Live SSE events and replay envelopes (`{seq,type,data}`) are both normalized to the live shape before rendering.
- Tests: `mvn -pl cli test` (7 client tests, no server required). Package with `mvn -pl cli package`.
- TLS/custom CA and retry logic are not implemented.

## Related

- `deploy/README.md` – deployment variants and ports
- `docs/settings.md` – server configuration