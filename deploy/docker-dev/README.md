# QOC – Development Environment (JVM, Port 8070)

No hot reload: the container builds a Quarkus **Fast-Jar** on startup and
launches it. Configuration matches `start-host.sh`; `qoc-config` is the shared
external configuration root.

## Start

```bash
./deploy/docker-dev/deploy.sh up
# or
cd deploy/docker-dev
docker compose up -d --build
```

- UI: http://localhost:8070/
- Logs: `./deploy/docker-dev/deploy.sh logs`
- Stop: `./deploy/docker-dev/deploy.sh down`

## Configuration

Values come from `deploy/.env` and the `environment` block of
`docker-compose.yml`. The most important parities with `start-host.sh`:

| Area | Value |
|---|---|
| Workspace | `/app` (repo root in container) |
| Factory-Data / Workflows / Agents | `/data/qoc-config` (mount from `../../qoc-config`) |
| Guardrails | `/data/qoc-config/guardrails/guardrails.yaml` |
| Permissions | `/data/qoc-config/permissions/defaults.yaml` |
| Templates | `/data/qoc-config/templates` |
| Storage | `postgres` / `postgresql` |
| Permissions | `ENGINE_PERMISSION_DEFAULT=allow-all`, `ASK_MODE=interactive` |
| Shell-Sandbox | off (`ENGINE_SHELL_SANDBOX_ENABLED=false`) |
| Logs | `/data/log/llm.log`, JSON off |

`qoc-config` is mounted as a whole to `/data/qoc-config`. Node registry,
policies, schemas, workflows, guardrails, permissions, and templates are all
read from the same root.

## Rebuild Behavior

| Variable | Meaning |
|---|---|
| `DEV_JVM_REBUILD=auto` (default) | Rebuilds if the Fast-Jar is missing or sources are newer |
| `DEV_JVM_REBUILD=always` | Rebuilds on every container start |
| `DEV_JVM_REBUILD=never` | Starts only an existing Fast-Jar |

The build runs as `mvn -pl quarkus -am package -DskipTests`. Build-time
settings such as `ENGINE_DB_KIND`, `ENGINE_MEMORY_ENABLED`, or
`QUARKUS_OIDC_ENABLED` must be set at container start, because they are baked
into the Fast-Jar.

## Debugging

JDWP is opt-in:

```bash
DEV_JVM_DEBUG=true docker compose up -d
```

The container then listens on `*:5006` (mapped to `localhost:5006`).

## Notes

- The host `~/.m2` is mounted to `/home/ubuntu/.m2`.
- The container runs as `UID:GID` (default `1000:1000`).
- `data/`, `log/`, and `.env` are gitignored.
- The bwrap sandbox stays off: unprivileged containers cannot create
  namespaces here.
- The `ollama-bridge` service remains docker-specific and is not part of the
  host parity.