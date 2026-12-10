# QOC – AI Agent Runtime

![Java](https://img.shields.io/badge/Java-21-orange)
![Quarkus](https://img.shields.io/badge/Quarkus-3.40.1.1-blue)
![Maven](https://img.shields.io/badge/Build-Maven-red)
![Status](https://img.shields.io/badge/Status-M0--M14%20implemented-brightgreen)
![License](https://img.shields.io/badge/License-MIT-blue)

QOC is a **Java runtime for AI coding agents**. It accepts prompts, assembles
context, calls models, executes tools, streams results, persists sessions, and
enforces permissions. It is not a new agent UI or product surface; it is the
engine that makes an agent runnable.

It is built as a library (`engine`) plus a Spring Boot host (`qoc-spring-host`,
HTTP/SSE) on the migrated application layer (`qoc-legacy-web`) and runs as a JVM
application or a container.

The authoritative source of truth is [`docs/spec/`](./docs/spec/README.md), not
the code.

## Why QOC?

Most agent frameworks stop at the model call. QOC focuses on the operating
model around it: durable sessions, explicit permissions, idempotent tool calls,
human approvals, auditability, and a clean separation between the pure Java
core and its infrastructure adapters.

The goal is simple: make an agent runnable in production, not just impressive
in a demo.

---

## Highlights

- **Pure Java core:** `engine.core` without Quarkus, CDI, Jackson, or HTTP.
- **Three-layer security:** OS hardening, engine policy (deny by default), and
  a shell scanner.
- **Complete session engine:** inbox with `STEER`/`QUEUE`, snapshots/revert,
  automatic and manual compaction, subagents, parallel tool calls.
- **Tool parity:** files, shell (optional PTY), search, web, skills, subagents,
  todos, questions, worktrees, MCP tools and resources.

## Permission System (Least Privilege)

QOC uses a **deny-by-default** permission model. Every tool call is checked
against the agent's permission rules before execution.

### Default rules (least-privilege)

| Regel | Effekt | Begründung |
|-------|--------|------------|
| `*:* = deny` | DENY | Baseline: alles verboten |
| `read * = allow` | ALLOW | Lesen erlaubt |
| `external_directory * = deny` | DENY | Extern gesperrt |
| `edit * = deny` | DENY | Nichts ändern (Default) |
| `write * = deny` | DENY | Nichts schreiben (Default) |
| `patch * = deny` | DENY | Nichts patchen (Default) |
| `shell *git log* = allow` | ALLOW | Read-only Befehle |
| `shell *git status* = allow` | ALLOW | Read-only Befehle |
| `shell *git diff* = allow` | ALLOW | Read-only Befehle |
| `shell *ls* = allow` | ALLOW | Read-only Befehle |
| `shell *cat* = allow` | ALLOW | Read-only Befehle |
| `read *.env = ask` | ASK | Secrets nachfragen |
| `read *.env.* = ask` | ASK | Secrets nachfragen |
| `read *.env.example = allow` | ALLOW | Templates erlauben |

### No-Questions Mode (Headless/CI)

Für Ausführung ohne UI:
```bash
ENGINE_PERMISSION_ASK_MODE=deny   # default: fail-safe
ENGINE_PERMISSION_ASK_MODE=allow  # permissiv (Tests/CI)
```

### Agent-spezifische Regeln
Agenten können eigene Regeln definieren, die die Defaults überschreiben
(letzte passende Regel gewinnt). Beispiel: Build-Agent darf editieren:
```yaml
permissions:
  - action: edit
    resource: "*"
    effect: allow
  - action: write
    resource: "*"
    effect: allow
```
- **Context files:** automatic `AGENTS.md`/`CLAUDE.md` discovery plus
  `SYSTEM.md`/`APPEND_SYSTEM.md`.
- **Skills:** progressive disclosure, 8 KiB body limit, `allow`/`deny`/`max`,
  hidden skills via `disable-model-invocation`.
- **Operations:** SQLite or PostgreSQL, Docker (JVM/native), systemd,
  OpenTelemetry, rotating LLM trace.
- **Guardrails:** declarative rules, CDI SPI, [external webhook guardrail](docs/guides/04-security.md#webhook-guardrail-service-merged-from-webhookmd).
- **A2A:** Agent-to-Agent client (external agents as tools, `engine.a2a.urls`), discovery/UI at `/api/a2a/agents` with cached agent cards, and an opt-in JSON-RPC server (`engine.a2a.server.enabled`, agent card at `/.well-known/agent-card.json`).
- **Quality gates:** ArchUnit, JaCoCo ≥ 80 %, `mvn verify`.

---

## Workflow Mode (Hybrid Runtime)

QOC can run declarative React-Flow workflows on top of the normal agent loop.
Workflow nodes may be agents, context agents, guards, loops, or mock/tool nodes.

Safety limits:

- `engine.workflow.max-steps` (default `100`): maximum number of workflow steps per run.
- `engine.workflow.node-max-repetitions` (default `5`): circuit breaker for repeated
  nodes; prevents endless loops such as `guard -> loop -> guard`.
- Loop nodes use their own `maxIterations` (default `3` in the RFP demo).
- Guards prefer structured `status` values (`STATUS: OK`, `STATUS: LOW_MARGIN`)
  instead of loose substring matching where possible.

Example:

```bash
ENGINE_WORKFLOW_MAX_STEPS=50
ENGINE_WORKFLOW_NODE_MAX_REPETITIONS=3
```

---

## Architecture

```
qoc/
├── engine/          Pure-Java core and adapters
│   ├── core/        models, ports, contracts (no framework dependency)
│   ├── runtime/     session, execution, compaction, tools, skills, provider
│   └── adapter/     SQL, SQLite, HTTP, processes, filesystem, logging
├── engine-addons/   optional tool/SPI families (web, worktree, memory, …)
├── team/            optional team bounded context (api, impl, quarkus)
├── workflow-runner/ workflow definitions, nodes, gates, factory workflows
├── qoc-spring-host/ Spring Boot host: REST/SSE, security, configuration
├── qoc-legacy-web/  application layer (Engine facade, resources, services)
├── qoc-runtime-spring/ Spring AI runtime adapters (provider, features, agent)
├── qoc-workflow-spring/ spring-ai-graph bridge
├── qoc-persistence-jdbc/ Spring AI Session journal + store wiring
├── apps/            reactflow UI, TUI and idea-loop demo
├── run/         build, CI, E2E, inventory and config profiles
├── deploy/          Docker, Compose, systemd, runtime AGENTS
└── docs/            specification, guides, analyses, diagrams
```

Dependency direction: `qoc-spring-host` → `qoc-legacy-web` → `engine` → `engine.core`.
The core knows no Spring, Jackson, or HTTP types.

---

## Requirements

| Tool | Version | Required |
|---|---|---|
| JDK | 21 | yes |
| Maven | 3.9+ | yes |
| Docker | current | for Dev Services/containers |
| GraalVM | 21+ | native images only |

---

## Quick start

### 1. Configuration

```bash
cd qoc
cp .env.example .env
# edit .env: OPENAI_API_KEY, model, DB backend
```

Without `OPENAI_API_KEY` the application starts with the placeholder
`demo-key`; real model calls will then fail.

### 2. Start

```bash
./start.sh
```

`start.sh` loads `.env`, maps `OPENAI_*` to the engine variables, and runs the
Spring host. Alternatively:

```bash
export OPENAI_API_KEY="sk-..."
./start-host.sh up
```

- Dev mode: <http://127.0.0.1:8080>
- PostgreSQL via Quarkus Dev Services by default (Docker required).
- SQLite instead of PostgreSQL: set `ENGINE_DB_KIND=sqlite` in `.env`.

### 3. First steps

```bash
# create a session
SID=$(curl -s -X POST http://127.0.0.1:8080/api/session \
  -H 'Content-Type: application/json' \
  -d '{"agent":"build"}' | jq -r .id)

# run a prompt
curl -s -X POST "http://127.0.0.1:8080/api/session/$SID/prompt" \
  -H 'Content-Type: application/json' \
  -d '{"text":"Explain Quarkus in one sentence."}'

# stream events live (SSE)
curl -N "http://127.0.0.1:8080/api/event?session=$SID&after=0&live=true"
```

---

## HTTP API (excerpt)

All endpoints live under `/api`. The full surface is defined in
[`HttpApi.java`](./qoc-legacy-web/src/main/java/de/augmentia/oc/engine/http/HttpApi.java).

### Sessions

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/session` | create a session (`{"agent": "..."}`) |
| `GET` | `/api/session` | list sessions |
| `GET` | `/api/session/{id}` | session details (tokens, cost, agent) |
| `DELETE` | `/api/session/{id}` | delete a session |
| `POST` | `/api/session/{id}/agent` | switch agent |
| `POST` | `/api/session/{id}/prompt` | run a prompt (`{"text": "..."}`) |
| `POST` | `/api/session/{id}/command` | run a slash command |
| `POST` | `/api/session/{id}/title` | generate a title |
| `POST` | `/api/session/{id}/revert` | revert the last turn |
| `POST` | `/api/session/{id}/compact` | compact the session |
| `POST` | `/api/session/{id}/interrupt` | cancel a running execution |
| `GET` | `/api/session/{id}/messages` | message history |
| `GET` | `/api/session/{id}/message` | message page (`limit`, `cursor`) |
| `GET` | `/api/session/{id}/todo` | todos |

### Streaming, permissions, questions

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/event` | SSE stream (`session`, `after`, `live`) |
| `GET` | `/api/session/{id}/permission` | pending permission requests |
| `POST` | `/api/session/{id}/permission/{requestId}/reply` | answer a permission request |
| `GET` | `/api/permission/request` | all pending requests |
| `GET` | `/api/session/{id}/question` | pending question |
| `POST` | `/api/session/{id}/question/{questionId}/reply` | answer a question |

### Catalog, MCP, files

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/agent` | agents |
| `GET` | `/api/skill?all=true` | skills (including hidden ones) |
| `GET` | `/api/model` | active model |
| `GET` | `/api/provider` | provider |
| `GET` | `/api/config` | configuration |
| `GET` | `/api/health` | health check |
| `GET` | `/api/location` | workspace/location |
| `GET` | `/api/mcp` | MCP servers |
| `GET` | `/api/mcp/{server}/status` | MCP status |
| `GET` | `/api/mcp/{server}/authorize` | start OAuth |
| `GET` | `/api/mcp/{server}/callback` | OAuth callback |
| `GET` | `/api/files?path=...` | list a directory |
| `GET` | `/api/file?path=...` | read a text file |
| `GET` | `/api/file/download?path=...` | download a file (raw bytes) |
| `GET` | `/api/dir/download?path=...` | download a directory as ZIP |
| `POST` | `/api/file` | write a text file |
| `POST` | `/api/file/upload?path=...` | upload a file (octet-stream) |
| `DELETE` | `/api/file?path=...` | delete a file or directory (recursive) |

---

## Configuration

The most important variables (full list in
[`qoc-spring-host/src/main/resources/application.yml`](./qoc-spring-host/src/main/resources/application.yml),
[`docs/migration/config-mapping.md`](./docs/migration/config-mapping.md) and
[`.env.example`](./.env.example)):

| Variable | Default | Meaning |
|---|---|---|
| `OPENAI_API_KEY` | `demo-key` | LLM API key |
| `OPENAI_BASE_URL` | `https://api.openai.com/v1` | OpenAI-compatible base URL |
| `OPENAI_MODEL` | `gpt-4o-mini` | model ID |
| `ENGINE_PROVIDER_SCRIPTED` | `true` | deterministic test provider |
| `ENGINE_DB_KIND` | `postgresql` | `postgresql` or `sqlite` |
| `ENGINE_DB_PATH` | `./data/qoc.db` | SQLite path |
| `ENGINE_WORKSPACE` | `.` | agent workspace |
| `ENGINE_INSTRUCTIONS_ENABLED` | `true` | load AGENTS.md/CLAUDE.md |
| `ENGINE_REVERT_SNAPSHOT` | `true` | file snapshots for revert |
| `SESSION_RETENTION_DAYS` | `14` | session retention |
| `ENGINE_LLM_LOG_ENABLED` | `true` | write LLM trace |
| `ENGINE_LLM_LOG_PATH` | `./log/llm.log` | trace file (2 MiB × 20) |
| `FIRECRAWL_API_KEY` | – | web search (optional) |
| `OPENCODE_SERVER_PASSWORD` | – | HTTP Basic auth (empty = off) |
| `OTEL_ENABLED` | `false` | OpenTelemetry |

---

## Build and tests

```bash
# full gate: tests, ArchUnit, JaCoCo
mvn verify

# build a fast-jar
mvn package

# start
java -jar qoc-spring-host/target/qoc-spring-host-1.0.0-SNAPSHOT.jar
```

### Build helper

`run/build.sh` lists all supported build variants when called without
arguments and wraps the Maven/UI commands:

```bash
./run/build.sh                       # help + all variants/options
./run/build.sh jvm --skip-tests      # full app, JVM
./run/build.sh engine-only           # no workflow runner/API/UI, core HITL stays
./run/build.sh engine-only-native-core --docker-native
./run/build.sh test-host
./run/build.sh coverage
```

See `./run/build.sh --help` for all variants and options.

Quality rules:

- JaCoCo instruction coverage **≥ 80 %**.
- ArchUnit checks layers, visibility, and adapter isolation.
- `./check-no-catch-exception.sh` checks tool boundaries for `catch (Exception)`.
- Tests use a dynamic HTTP test port (`%test.quarkus.http.test-port=0`).

---

## Deployment

### Docker (JVM, PostgreSQL)

```bash
cd qoc
cp .env.example deploy/.env
# edit deploy/.env: JDBC URL, username, password
./deploy/build-image.sh
cd deploy && docker compose up -d qoc-local
```

`build-image.sh` builds the fast-jar with **PostgreSQL as a build-time
setting**. The database is external (for example Neon). `qoc-local` bind-mounts
the workspace, HOME, SQLite file and log from the host. For a single-node
SQLite deployment, use `deploy/build-image-sqlite.sh` and the SQLite values
from `.env.example`.

All deployment variants (ports, profiles, hardening) are listed in
`deploy/README.md`; the shell-isolated variant is
`deploy/docker-secure-shell/README.md`.

- UI/API: <http://127.0.0.1:8071>
- Persistence: external PostgreSQL
- Plan files: `<workspace>/plans` (inside the workspace volume)

### Native image

```bash
ENGINE_DB_KIND=postgresql ENGINE_DB_DRIVER=org.postgresql.Driver \
  QUARKUS_FLYWAY_LOCATIONS=classpath:db/migration \
  mvn -DskipTests package -Dnative     # requires GraalVM
cd deploy && docker compose --profile native up -d --build
```

The native image intentionally contains **no Git**; worktree tools are not
available there. Native binaries are database-kind specific; rebuild with the
PostgreSQL settings above when switching from SQLite.

### systemd

Prerequisites: user `qoc`, directory `/var/lib/qoc`, the Spring Boot jar at
`/opt/qoc/qoc-spring-host.jar`, and environment file `/etc/qoc/env`.

```bash
sudo install -m 644 deploy/gcp-vm/qoc.service /etc/systemd/system/qoc.service
sudo install -m 755 deploy/gcp-vm/qoc-prepare.sh /usr/local/bin/qoc-prepare.sh
sudo systemctl daemon-reload
sudo systemctl enable --now qoc
```

The unit runs as user `qoc` with `ProtectSystem=strict`, `NoNewPrivileges`,
and `ReadWritePaths=/var/lib/qoc`.

---

## Project structure

```
qoc/
├── engine/                      pure-Java engine
│   ├── src/main/java/de/augmentia/oc/engine/
│   │   ├── core/                models, ports, contracts
│   │   ├── runtime/             session, execution, compaction, tools
│   │   └── adapter/             SQL, HTTP, processes, filesystem
│   └── src/test/java/           unit, contract, and ArchUnit tests
├── engine-addons/               optional addon modules
├── engine-all/                  aggregator for engine + addons
├── team/                        optional team modules (api, impl, quarkus)
├── workflow-runner/             workflows, nodes, gates
├── workflow-runner-utils/       additional deterministic nodes
├── qoc-spring-host/             Spring Boot host
│   └── src/main/java/de/augmentia/qoc/host/        REST/SSE, security, wiring
├── qoc-legacy-web/              application layer (Engine, resources, services)
├── apps/reactflow/              web UI (chat and workflow editor)
├── apps/tui/                    terminal client
├── apps/idea-loop-app/          idea-loop demo app
├── run/                     build, CI, E2E, inventory and config profiles
├── deploy/                      Docker, Compose, systemd, AGENTS
├── docs/                        spec, guides, analyses, diagrams
├── start.sh                     local dev start with .env
└── run/check-no-catch-exception.sh  quality check
```

---

## Documentation

| Goal | Entry point |
|---|---|
| Guides and reading order | [`docs/guides/README.md`](./docs/guides/README.md) |
| Config profiles (chat/factory/secure/inmemory/…) | [`run/config/profiles/README.md`](./run/config/profiles/README.md) |
| Documentation index | [`docs/meta/INDEX.md`](./docs/meta/INDEX.md) |
| Implementation status | [`docs/meta/STATUS.md`](./docs/meta/STATUS.md) |
| Implementation order | [`docs/meta/ROADMAP.md`](./docs/meta/ROADMAP.md) |
| Operative specification | [`docs/spec/README.md`](./docs/spec/README.md) |
| Architecture and data flow | [`docs/reference/opencode/overview.md`](./docs/reference/opencode/overview.md) |
| Diagrams | [`docs/architecture/diagrams/README.md`](./docs/architecture/diagrams/README.md) |
| Open decisions | [`docs/meta/open-questions.md`](./docs/meta/open-questions.md) |

---

## Contributing

1. Read `docs/meta/ROADMAP.md` and identify the current milestone.
2. Implement only the current milestone — sequentially, not in parallel.
3. Add tests and architecture rules that protect the milestone.
4. `mvn verify` must be green (tests, ArchUnit, JaCoCo ≥ 80 %).
5. Do not change `docs/` or reference checkouts without a task.
6. Never commit secrets, API keys, or local environment data.

Conventions: Java 21, records for values, `List.copyOf`/`Map.copyOf`, typed
errors instead of `null` sentinels, public interfaces with package-private
implementations.

---

## Documentation map

| If you want to… | Start here |
|---|---|
| understand the architecture | [`docs/reference/opencode/overview.md`](./docs/reference/opencode/overview.md) → [`docs/architecture/diagrams/`](./docs/architecture/diagrams/README.md) |
| implement a milestone | [`docs/meta/ROADMAP.md`](./docs/meta/ROADMAP.md) → [`docs/spec/README.md`](./docs/spec/README.md) |
| read the tool contract | [`docs/spec/tools/README.md`](./docs/spec/tools/README.md) |
| check permissions | [`docs/spec/permissions/README.md`](./docs/spec/permissions/README.md) |
| connect a provider | [`docs/spec/provider/README.md`](./docs/spec/provider/README.md) |
| operate QOC | [`docs/spec/betrieb/README.md`](./docs/spec/betrieb/README.md) |
| review quality gates | [`docs/spec/qualitaet/README.md`](./docs/spec/qualitaet/README.md) |
| see implementation status | [`docs/meta/STATUS.md`](./docs/meta/STATUS.md) |
| optimize context or cost | [`docs/architecture/optimization.md`](./docs/architecture/optimization.md) |

## Typical request flow

1. A client creates a session and sends a prompt.
2. The engine admits the prompt to a durable inbox.
3. Context is assembled from history, instructions, skills, and tool definitions.
4. The provider streams a model response.
5. Tool calls are authorized, executed, bounded, and published as events.
6. Projections update messages, cost, tokens, and session state.
7. The client receives the final text and usage through the HTTP response or SSE.

## Deployment options

- **Development:** `./start.sh` or `./start-host.sh up`
- **JVM container:** `deploy/Dockerfile` with `deploy/docker-compose.yml`
- **Native image:** `deploy/Dockerfile.native` mit dem Profil `native` in `deploy/docker-compose.yml`
- **Bare metal:** `java -jar qoc-spring-host/target/qoc-spring-host-1.0.0-SNAPSHOT.jar`
- **systemd:** `deploy/gcp-vm/qoc.service` with the preparation script `deploy/gcp-vm/qoc-prepare.sh`

Persistent data lives under `/data` in containers: SQLite database, workspace,
logs, and plan files.

---

## Security

Please report vulnerabilities privately. See [`SECURITY.md`](./SECURITY.md)
for the responsible disclosure process and the security model.

## License

MIT License. See [`LICENSE`](./LICENSE).

Copyright (c) 2026 Torsten Schippel.
