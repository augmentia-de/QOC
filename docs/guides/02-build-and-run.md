# 02 — Build and Run Configuration

Status: verified 2026-11-23 (JVM full suite + native `core`/`standard`/`full` smoke builds); configuration rows checked 2026-12-04.
Scope: how to build QOC, how to run it as JVM or native image, and how the
storage modes, addon profiles and runtime properties interact.

---

## 1. Repository layout

QOC is a multi-module Maven project rooted at `qoc/`.

| Module | Directory | Purpose |
|---|---|---|
| `engine` | `engine/` | Pure-Java session engine and SPI kernel (no Quarkus/HTTP) |
| `engine-addon-web` | `engine-addons/web/` | Web tools (`websearch`, `webfetch`, `securerest`) |
| `engine-addon-worktree` | `engine-addons/worktree/` | Git worktree tools (`git_worktree_*`) |
| `engine-addon-memory` | `engine-addons/memory/` | Memory tools (`memory_write`, `memory_query`) |
| `engine-addon-email` | `engine-addons/email/` | Email tools (`email_send`, …) |
| `engine-addon-guardrails` | `engine-addons/guardrails/` | Built-in guardrails + YAML rules |
| `engine-addon-undo` | `engine-addons/undo/` | Undo tool family (`undo_<tool>`) |
| `engine-addon-decision` | `engine-addons/decision/` | Decision-model triage/loop wrappers |
| `engine-addon-provenance` | `engine-addons/provenance/` | In-memory / SQL / SQLite provenance stores |
| `engine-addon-agent-authoring` | `engine-addons/agent-authoring/` | `agent_create`, `agent_list` |
| `engine-all` | `engine-all/` | Aggregator: engine + all addons (backwards compatible classpath) |
| `workflow-runner` | `workflow-runner/` | Workflow definitions, nodes, gates, factory workflows |
| `workflow-runner-utils` | `workflow-runner-utils/` | Additional deterministic nodes |
| `qoc-team-api` | `team/api/` | Team facade and host ports |
| `qoc-team` | `team/impl/` | Team domain, use cases and stores |
| `qoc-team-quarkus` | `team/quarkus/` | CDI, chat port and reconciler |
| `quarkus` | `quarkus/` | Quarkus outer skin (REST/SSE, config, wiring) |
| `cli` | `cli/` | Command-line client |

The UI and demo apps live under `apps/` (`reactflow`, `tui`,
`idea-loop-app`). Optional families are discovered through `ServiceLoader`.
The `engine` jar contains only the SPI interfaces, never the addon
implementations.

---

### 1.1 Build helper

`run/build.sh` is the single entry point for the supported build variants.
Without arguments it prints all variants and options:

```bash
./run/build.sh
./run/build.sh jvm --skip-tests
./run/build.sh engine-only
./run/build.sh engine-only-native-core --docker-native
./run/build.sh native-full --native-xmx=12g
./run/build.sh test-quarkus
./run/build.sh coverage
```

Packaging/install variants always run `clean` to avoid stale workflow classes
when switching between full and engine-only builds. Native variants skip tests;
use `test`, `test-quarkus` or `verify` for the test gate.

---

## 2. Prerequisites

| Tool | Version / note |
|---|---|
| JDK | 21 (Temurin or equivalent) |
| Maven | 3.9+ |
| Docker | Optional. Required for Quarkus Dev Services, Testcontainers, and the native dev container |
| Mandrel | 25.x. **Do not install on the host**; use `deploy/docker-dev-native` |
| Node.js / npm | Only for rebuilding the React frontend |

---

## 3. JVM build

Run from the repository root (`qoc/`):

```bash
# Full quality gate (tests, ArchUnit, JaCoCo)
mvn verify

# Tests only
mvn test

# Fast-jar
mvn package

# Module-scoped
mvn -pl engine test
mvn -pl workflow-runner test
mvn -pl quarkus test-compile
```

Quality rules:

- JaCoCo instruction coverage **≥ 80 %** for a commit.
- ArchUnit checks layers, visibility and adapter isolation.
- Do **not** use `mvn install -DskipTests` without `-Djacoco.skip=true`; the
  JaCoCo check still runs on `install` and fails without test data.

```bash
# Install all modules locally without tests
mvn install -DskipTests -Djacoco.skip=true
```

---

### 3.1 Engine-only build (no workflow runner)

The full `quarkus` module contains both the core engine UI and the workflow
runner. For a deployable chat/HITL app without workflows, build the engine-only
profile:

```bash
mvn -Pengine-only -pl quarkus -am clean package
```

Native variant:

```bash
mvn -Pengine-only,native-core -pl quarkus -am clean package -Dnative
```

The profile:

- removes `workflow-runner` and `workflow-runner-utils` from the runtime,
- excludes workflow REST resources, node types, schema and workflow HITL,
- sets `qoc.workflows.enabled=false` and `qoc.workflow.generate.enabled=false`,
- enables the question addon and interactive approvals at build time,
- keeps core sessions, chat, MCP/A2A, tool permissions and questions.

The workflow UI routes are not registered; `/workflows`, `/editor`, `/runs`,
`/agents`, `/testbench` and `/generate` are unavailable. Core HITL stays in
`/hitl` with the **Fragen** and **Tool-Permissions** tabs.

The profile skips the `quarkus` module tests because workflow tests import the
excluded layer. Run the full test suite without `-Pengine-only` to cover them.
See [`../plans/active/engine-only-build-profile.md`](../plans/done/engine-only-build-profile.md)
for the endpoint matrix and verification.

---

## 4. Native build

Native builds run inside the Mandrel 25 container. The image is built once:

```bash
./deploy/docker-dev-native/deploy.sh build
```

The reproducible one-shot build (no long-running container):

```bash
cd qoc

docker run --rm --entrypoint mvn \
  -u "$(id -u):$(id -g)" \
  -e HOME=/home/qoc -e MAVEN_CONFIG=/home/qoc/.m2 \
  -e ENGINE_DB_KIND=postgresql \
  -e ENGINE_DB_DRIVER=org.postgresql.Driver \
  -e ENGINE_FLYWAY_LOCATIONS=classpath:db/migration \
  -e QUARKUS_OIDC_ENABLED=false \
  -v "$HOME/.m2:/home/qoc/.m2" \
  -v "$PWD:/app" \
  -w /app \
  qoc-engine:dev-native \
  -B -pl quarkus -am package -DskipTests -Djacoco.skip=true \
  -Dquarkus.package.type=native \
  -Pnative-core \
  -Dquarkus.native.native-image-xmx=8g \
  -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**
```

Replace `-Pnative-core` with `-Pnative-standard` or `-Pnative-full` for the
other profiles. The resulting runner is:

```
quarkus/target/quarkus-1.0.0-SNAPSHOT-runner
```

### Native profiles

| Profile | Modules compiled by `-am` | Features |
|---|---|---|
| `native-core` | `engine`, `workflow-runner`, `quarkus` | Core tools only; no web/worktree/memory/email/undo/agent-authoring/guardrails/decision/provenance addons |
| `native-standard` | core + web, worktree, memory, guardrails, undo, decision, provenance | Web, worktree, memory, undo, skills; no email/agent-authoring |
| `native-full` | core + all addons | Everything, including email and `agent_create`/`agent_list` |

`addons-full` is active by default for JVM/dev builds. Activating any explicit
`native-*` profile deactivates that default.

> The table describes the full app. With `-Pengine-only,native-core` the
> `workflow-runner` module is still built by `-am`, but it is `provided` and is
> not part of the native runtime; workflow APIs and workflow UI are absent.
> Use `-Pengine-only,native-standard` or `-Pengine-only,native-full` for the
> same engine-only split with more addons.

### Build-time vs runtime

Some properties are fixed when the native image is built:

| Property | Env | Why build-time |
|---|---|---|
| `engine.db.kind` | `ENGINE_DB_KIND` | Quarkus `quarkus.datasource.db-kind` is a build-time setting |
| `engine.email.enabled` | `ENGINE_EMAIL_ENABLED` | `@IfBuildProperty` on `EmailToolContributor` |
| `engine.addon.*.enabled` | `ENGINE_ADDON_*_ENABLED` | `@IfBuildProperty` on Quarkus contributors |

`engine.storage`, `engine.recovery.enabled`, the provider URL/key, workspace
and most tool settings remain runtime properties.

A native binary built with `ENGINE_DB_KIND=postgresql` cannot switch to SQLite
at runtime (and vice versa).

### Native reflection

Each addon ships
`META-INF/native-image/de.augmentia.qoc/<module>/reflect-config.json` so that
ServiceLoader providers and reflection-based tool factories are instantiable
in the native image. `quarkus.native.resources.includes` already contains
`META-INF/services/**`.

If a new addon is introduced:

1. Add a `META-INF/services/<spi>` file.
2. Register the provider class in `reflect-config.json` (constructors for
   ServiceLoader; public methods for reflection-based factories).
3. Add the module to `engine-all`, `addons-full`/`native-*` as appropriate.

---

## 5. Run

### 5.1 Development mode

```bash
# Loads .env from the repository root, maps OPENAI_* to ENGINE_*, runs Quarkus dev
./start.sh

# Or manually
export OPENAI_API_KEY="sk-..."
mvn -pl quarkus quarkus:dev
```

Defaults:

- HTTP: `http://127.0.0.1:8080` (`application.properties`); `start.sh` uses
  `QUARKUS_HTTP_PORT` with default `8007`.
- Dev Services starts PostgreSQL automatically when Docker is available.
- SQLite instead of PostgreSQL: set `ENGINE_DB_KIND=sqlite`.

### 5.2 Fast-jar

```bash
mvn package
java -jar quarkus/target/quarkus-app/quarkus-run.jar
```

### 5.3 Docker (JVM, no hot reload)

```bash
./deploy/docker-dev/deploy.sh up
# UI: http://localhost:8070
```

The container builds a Quarkus **fast-jar** and runs it with `java -jar`. No
dev mode, no hot reload. It rebuilds when sources are newer than the runner
(`DEV_JVM_REBUILD=auto`) or always (`DEV_JVM_REBUILD=always`).

The configuration mirrors `start-host.sh`; `qoc-config` is mounted at
`/data/qoc-config` and used as the single external root (agents, workflows,
registries, policies, schemas, guardrails, permissions, templates).

### 5.4 Docker (native dev)

```bash
./deploy/docker-dev-native/deploy.sh up
# UI: http://localhost:8082
```

The native dev container rebuilds the runner when sources are newer than the
binary (`DEV_NATIVE_REBUILD=auto`), or always with `DEV_NATIVE_REBUILD=always`.

> Do not run a Quarkus dev-mode container (or any build that rewrites
> `target/classes`) on the same bind-mounted source while host Maven builds are
> running. It causes intermittent `NoClassDefFoundError`s. The JVM dev
> container in this repository no longer uses hot reload; it runs a packaged
> fast-jar.

---

## 6. Runtime configuration

### 6.1 Core properties

| Property | Env | Default | Meaning |
|---|---|---|---|
| `quarkus.http.port` | `QUARKUS_HTTP_PORT` | `8080` | HTTP port |
| `quarkus.http.host` | `QUARKUS_HTTP_HOST` | `127.0.0.1` | Bind address |
| `engine.workspace` | `ENGINE_WORKSPACE` | `.` | Agent workspace |
| `engine.agents.baseline-dir` | `ENGINE_AGENTS_BASELINE_DIR` | empty | Optional directory with `build.json` / `plan.json` overrides |
| `engine.agents.build.path` | `ENGINE_AGENTS_BUILD_PATH` | empty | Explicit `build.json` path (highest precedence) |
| `engine.agents.plan.path` | `ENGINE_AGENTS_PLAN_PATH` | empty | Explicit `plan.json` path (highest precedence) |
| `engine.provider.type` | `ENGINE_PROVIDER_TYPE` | `http` | `http` (custom JDK adapter) or `langchain4j` |
| `engine.provider.scripted` | `ENGINE_PROVIDER_SCRIPTED` | `true` in `application.properties`; `false` in `start.sh` | Use the scripted demo provider |
| `engine.provider.url` | `ENGINE_PROVIDER_URL` / `OPENAI_BASE_URL` | OpenAI endpoint | OpenAI-compatible provider; `start.sh` appends `/chat/completions` when only `OPENAI_BASE_URL` is set |
| `engine.provider.api-key` | `OPENAI_API_KEY` / `ENGINE_PROVIDER_API_KEY` (via `start.sh`) | `demo-key` | API key |
| `engine.model.id` | `ENGINE_MODEL_ID` / `OPENAI_MODEL` | `gpt-4o-mini` | Model ID |
| `engine.permission.default` | `ENGINE_PERMISSION_DEFAULT` | `least-privilege` | `least-privilege` or `allow-all` |
| `engine.auth.password` | `OPENCODE_SERVER_PASSWORD` | empty | HTTP Basic auth (empty = off) |
| `engine.storage` | `ENGINE_STORAGE` | `postgres` | Storage mode (see 6.2) |
| `engine.db.kind` | `ENGINE_DB_KIND` | `postgresql` | `postgresql` or `sqlite` (build-time in native) |
| `engine.db.path` | `ENGINE_DB_PATH` | `./data/qoc.db` | SQLite database file |
| `engine.recovery.enabled` | `ENGINE_RECOVERY_ENABLED` | `true` | Crash recovery |
| `engine.workflow.storage` | `ENGINE_WORKFLOW_STORAGE` | `auto` | Workflow/agent store kind |
| `engine.factory.data-dir` | `ENGINE_FACTORY_DATA_DIR` | `./qoc-config` | Single external root: agents, workflows, registries, policies, schemas, guardrails, permissions, templates |
| `engine.data-dir` | `ENGINE_DATA_DIR` | `./qoc-config` | Writable data root for independent apps (workflow/agent stores, journal); falls back to `engine.factory.data-dir` |
| `engine.workflow.storage-dir` | `ENGINE_WORKFLOW_STORAGE_DIR` | `./qoc-config` | Override for the workflow file store directory (separate from read-only config) |
| `engine.agent.storage-dir` | `ENGINE_AGENT_STORAGE_DIR` | `./qoc-config` | Override for the agent file store directory |
| `engine.ui.dir` | `ENGINE_UI_DIR` | empty | External UI directory served under `/app/` (SPA fallback); empty = bundled UI only |
| `engine.skills.enabled` | `ENGINE_SKILLS_ENABLED` | `false` | Runtime skill discovery; the build-time addon is separate (`engine.addon.skills.enabled`) |
| `engine.llm-log.enabled` | `ENGINE_LLM_LOG_ENABLED` | `true` | Write LLM request/response traces |
| `engine.llm-log.path` | `ENGINE_LLM_LOG_PATH` | `${LOG_DIR:../log}/llm.log` | Trace file |

### 6.2 Storage modes (`engine.storage`)

| | `memory` | `file` | `sqlite` | `postgres` |
|---|---|---|---|---|
| Datasource | none | none | active SQLite | active PostgreSQL |
| Runtime stores | in-memory | in-memory | SQLite | PostgreSQL |
| Crash recovery | forbidden | forbidden | on | on |
| Workflows/agents (`auto`) | in-memory (imported from `qoc-config`) | `qoc-config` files | SQLite | PostgreSQL |
| Approvals/instructions/credentials | no-op | no-op | DB | DB |
| Snapshots | no-op | no-op | DB | DB |
| Tool outputs | in-memory | in-memory | filesystem (`tool-output/`) | filesystem (`tool-output/`) |
| Tool-result cache | no-op | no-op | DB | DB |

Important details:

- **`memory`** and **`file`** both set `memoryMode = true`. With the default
  `ENGINE_RECOVERY_ENABLED=true` the application **fails at startup**; set
  `ENGINE_RECOVERY_ENABLED=false`.
- **`file`** keeps the runtime in memory but loads and stores workflow/agent
  definitions under `engine.factory.data-dir` (default `./qoc-config`). They
  survive a restart; sessions do not.
- **`memory`** keeps definitions in memory after importing them from
  `qoc-config` at startup; they are lost on restart.
- **`postgres`** is the default. It requires an active datasource and runs
  Flyway migrations at startup (`DatabaseMigration`). The Quarkus
  `migrate-at-start` flag is off; the startup bean performs the migration.
- **`sqlite`** requires `ENGINE_DB_KIND=sqlite` as well. Setting only
  `ENGINE_STORAGE=sqlite` while the datasource is PostgreSQL produces SQLite
  adapters against a PostgreSQL connection.
- `ENGINE_STORAGE=inmemory` is **not** a valid value and falls back to
  `postgres`. `inmemory` is only accepted by `engine.memory.backend` and
  `engine.provenance.backend`.

`engine.workflow.storage` can override the workflow/agent store independently:

```bash
# Runtime in memory, definitions from qoc-config files
ENGINE_STORAGE=memory ENGINE_RECOVERY_ENABLED=false \
ENGINE_WORKFLOW_STORAGE=file ENGINE_FACTORY_DATA_DIR=./qoc-config
```

### 6.3 App roots (independent apps on a native build)

For an independent application that ships its own workflows, agents, prompts,
policies, registries and UI on top of a native QOC binary, four roots must be
kept **separate**:

| Root | Env | Read/Write | Contents |
|---|---|---|---|
| Config | `ENGINE_FACTORY_DATA_DIR` / `ENGINE_CONFIG_DIR` | read-only | `workflows/`, `agents/`, `prompts/`, `policies/`, `registries/`, `schemas/`, `skills/` |
| Data | `ENGINE_DATA_DIR` (or `ENGINE_WORKFLOW_STORAGE_DIR` / `ENGINE_AGENT_STORAGE_DIR`) | read-write | workflow/agent stores, version snapshots, journal (when `file`/`sqlite`) |
| Workspace | `ENGINE_WORKSPACE` | read-write | project files, `ideas/`, `AGENTS.md`, project-level skills |
| UI | `ENGINE_UI_DIR` | read-only | `index.html`, `assets/`, `nodes/` (UI plugins) |

**Why separate?** Today `WorkflowStore` and `AgentStore` write into
`engine.factory.data-dir`. A read-only mounted app bundle would break on
import/store-write. The new `engine.data-dir` (and the per-store overrides)
decouple writable state from read-only config.

**Recommended layout:**

```
APP_DIR/
├── app.yaml
├── config/          # read-only bundle
├── data/            # writable (mounted volume)
├── workspace/       # writable (mounted volume)
└── ui/              # read-only bundle
```

```bash
ENGINE_APP_DIR=$APP_DIR
ENGINE_CONFIG_DIR=$APP_DIR/config
ENGINE_DATA_DIR=$APP_DIR/data
ENGINE_WORKSPACE=$APP_DIR/workspace
ENGINE_UI_DIR=$APP_DIR/ui
ENGINE_FACTORY_DATA_DIR=$APP_DIR/config
ENGINE_QOC_CONFIG_DIR=$APP_DIR/config
```

**UI serving:** when `ENGINE_UI_DIR` points at a directory containing
`index.html`, QOC serves it under `/app/...` with SPA fallback. When unset,
only the bundled QOC UI is available.

**Node descriptors:** registered node types (including app-contributed ones)
are exposed via `GET /api/node-types` with `inputSchema`, `outputSchema` and
`ui.fields`, so an app UI can render configuration forms generically.

### 6.4 Addon and tool gates

| Feature | Property (env) | Default | Notes |
|---|---|---|---|
| Web tools | `engine.addon.web.enabled` (`ENGINE_ADDON_WEB_ENABLED`) | on | `enableIfMissing=true` |
| Worktree tools | `engine.worktree.enabled` (`ENGINE_WORKTREE_ENABLED`) | bean on, tools require `true` | Also needs a git workspace |
| Memory tools | `engine.memory.enabled` (`ENGINE_MEMORY_ENABLED`) | off | Runtime gate; the addon classpath is checked reflectively |
| Email tools | `engine.email.enabled` (`ENGINE_EMAIL_ENABLED`) | on | Requires IMAP/SMTP host; build-time gate |
| Skills | `engine.addon.skills.enabled` (`ENGINE_ADDON_SKILLS_ENABLED`) | on | `enableIfMissing=true` |
| Agent authoring | `engine.addon.agent-authoring.enabled` (`ENGINE_ADDON_AGENT_AUTHORING_ENABLED`) | on | `enableIfMissing=true` |
| Question tool | `engine.addon.question.enabled` (`ENGINE_ADDON_QUESTION_ENABLED`) | off | Set to `true` to expose `question`; `engine.question.timeout-seconds` defaults to `259200` (3 days) |
| MCP tools | `engine.addon.mcp.enabled` (`ENGINE_ADDON_MCP_ENABLED`) | off | Set to `true` to expose MCP tooling |
| Session tools | `engine.addon.sessions.enabled` (`ENGINE_ADDON_SESSIONS_ENABLED`) | off | Set to `true` to expose session tooling |

The `engine.addon.*` and `engine.email.enabled` properties are
`@IfBuildProperty` gates. In a packaged JVM/native image they must be set
**before the build** (in dev mode: before startup). `engine.memory.enabled` is
a runtime gate; the memory store can be enabled without rebuilding.

### 6.5 Extension ports

| Port | Property | Default | Behaviour |
|---|---|---|---|
| Memory store | `engine.memory.enabled` + `engine.memory.backend` | off / `auto` | `auto` → in-memory in `memory`/`file`, SQL in `postgres`, SQLite in `sqlite` |
| Provenance | `engine.provenance.enabled` + `engine.provenance.backend` | off / `auto` | Same selection; needs the provenance addon in the build |
| Decision model | `engine.decision.enabled` | off | Wraps triage/loop detection fail-open |
| Data policy | `engine.datapolicy.enabled` + `engine.datapolicy.rules` | off | Loads rules from a file |

If an addon is absent from the build (e.g. `native-core`), the related port
falls back to a no-op instead of failing. This is intentional: storage modes
and addon profiles are orthogonal.

### 6.6 Agent definition load hierarchy

Agents are assembled from several sources. Later sources override earlier
sources by **agent name**; the baseline agents `build` and `plan` are always
ensured. The full order:

1. **Global `settings.json`** (`engine.settings.global`) `agents[]`
2. **Workspace/project `settings.json`** (`engine.settings.workspace-enabled=true`)
3. **Global Markdown agents** – `~/.config/opencode/agents/*.md`
4. **Project Markdown agents** – `.opencode/agents/*.md` from the workspace up
   to the filesystem root
5. **Baseline agents** (`build`, `plan`) – resolved through their own chain:
   1. explicit `engine.agents.build.path` / `engine.agents.plan.path`
   2. `engine.agents.baseline-dir` (if set)
   3. `${engine.factory.data-dir}/agents/build.json|plan.json`
      (optional external override, default `./qoc-config`)
   4. classpath `/agents/build.json` / `/agents/plan.json`
      (**built-in default shipped with the application**)
   5. Java defaults in `EngineConfig` (final fallback)
6. **Unified `AgentStore`** (`postgres` / `sqlite` / `file` / `memory`):
   `importQocAgents()` imports baseline agents first, then config agents, then
   Markdown agents. Existing store entries are never overwritten.

Notes:

- Only `.md` files are processed by `AgentMarkdownLoader`. JSON agent files
  under `qoc-config/agents/` in the **workflow agent shape** (`id`,
  `systemPrompt`, …) are imported into the unified store by `WorkflowRecovery`.
  `build.json`/`plan.json` use the `settings.json` shape and are handled by the
  baseline chain above.
- Every JSON baseline file uses the `settings.json` agent shape. An empty
  `permissions` array means "inherit the Java baseline permissions"; a
  non-empty array replaces them.
- Because the classpath defaults are part of the application, no `qoc-config`
  directory is required. External files are pure overrides.
- Native images include the defaults via
  `quarkus.native.resources.includes=agents/**`.

### 6.7 Security and authentication

| Feature | Property / env |
|---|---|
| HTTP Basic auth | `OPENCODE_SERVER_PASSWORD` (empty = off) |
| OIDC | `QUARKUS_OIDC_ENABLED`, `QOC_OIDC_ISSUER`, `QOC_OIDC_CLIENT_ID`, `QOC_OIDC_CLIENT_SECRET` |
| Tool tokens | `ENGINE_TOOL_TOKEN_ENABLED`, `ENGINE_TOOL_TOKEN_SIGNING_KEY` |
| Shell sandbox | `ENGINE_SHELL_SANDBOX_ENABLED` (bubblewrap required) |

---

## 7. Native profile matrix

| Capability | `native-core` | `native-standard` | `native-full` |
|---|---|---|---|
| Core tools (read/write/edit/glob/grep/shell/process/subagent/task/todo/skill) | yes | yes | yes |
| Web (`websearch`, `webfetch`, `securerest`) | – | yes | yes |
| Worktree (`git_worktree_*`) | – | yes (git workspace + `ENGINE_WORKTREE_ENABLED=true`) | yes (same) |
| Memory (`memory_write`, `memory_query`) | – | yes (build with `ENGINE_MEMORY_ENABLED=true`) | yes (same) |
| Email (`email_send`, …) | – | – | yes (requires IMAP/SMTP host) |
| Undo (`undo_<tool>`) | – | yes | yes |
| Guardrails | – | yes | yes |
| Decision wrappers | – | yes | yes |
| Provenance stores | – | yes | yes |
| Agent authoring (`agent_create`, `agent_list`) | – | – | yes |

The addon-dependent capabilities are absent, not broken: the Quarkus
contributors are still compiled but skip via `ClassNotFoundException` when the
addon jar is not on the classpath.

For an engine-only native image without workflows, combine the profiles:
`-Pengine-only,native-core` (or `native-standard` / `native-full` for more
tools).

---

## 8. Examples

### 8.1 Local demo, no database

```bash
ENGINE_STORAGE=memory \
ENGINE_RECOVERY_ENABLED=false \
ENGINE_PERMISSION_DEFAULT=allow-all \
ENGINE_PROVIDER_SCRIPTED=true \
mvn -pl quarkus quarkus:dev
```

### 8.2 File-based workflow definitions

```bash
ENGINE_STORAGE=file \
ENGINE_RECOVERY_ENABLED=false \
ENGINE_FACTORY_DATA_DIR=./qoc-config \
mvn -pl quarkus quarkus:dev
```

### 8.3 PostgreSQL

```bash
ENGINE_STORAGE=postgres \
ENGINE_DB_KIND=postgresql \
ENGINE_RECOVERY_ENABLED=true \
QUARKUS_DATASOURCE_JDBC_URL=jdbc:postgresql://localhost:5432/qoc \
QUARKUS_DATASOURCE_USERNAME=qoc \
QUARKUS_DATASOURCE_PASSWORD=secret \
mvn -pl quarkus quarkus:dev
```

### 8.4 SQLite

```bash
ENGINE_STORAGE=sqlite \
ENGINE_DB_KIND=sqlite \
ENGINE_DB_PATH=./data/qoc.db \
ENGINE_RECOVERY_ENABLED=true \
mvn -pl quarkus quarkus:dev
```

### 8.5 Native full with memory tools

```bash
docker run --rm --entrypoint mvn \
  -u "$(id -u):$(id -g)" \
  -e HOME=/home/qoc -e MAVEN_CONFIG=/home/qoc/.m2 \
  -e ENGINE_DB_KIND=postgresql \
  -e ENGINE_DB_DRIVER=org.postgresql.Driver \
  -e ENGINE_FLYWAY_LOCATIONS=classpath:db/migration \
  -e ENGINE_MEMORY_ENABLED=true \
  -e ENGINE_WORKTREE_ENABLED=true \
  -e QUARKUS_OIDC_ENABLED=false \
  -v "$HOME/.m2:/home/qoc/.m2" \
  -v "$PWD:/app" \
  -w /app \
  qoc-engine:dev-native \
  -B -pl quarkus -am package -DskipTests -Djacoco.skip=true \
  -Dquarkus.package.type=native -Pnative-full \
  -Dquarkus.native.native-image-xmx=8g \
  -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**
```

Run the binary with the same storage settings:

```bash
ENGINE_STORAGE=postgres \
ENGINE_RECOVERY_ENABLED=true \
ENGINE_MEMORY_ENABLED=true \
ENGINE_WORKTREE_ENABLED=true \
./quarkus/target/quarkus-1.0.0-SNAPSHOT-runner
```

---

### 8.6 Host run with `start-host.sh`

`start-host.sh` mirrors the native dev container but runs Quarkus in dev mode on the host. It reads `deploy/.env` (and optional `ENV_FILE`), uses PostgreSQL by default, and serves the UI on port `8090`.

```bash
./start-host.sh up
# UI: http://localhost:8090/
#     http://localhost:8090/workflow/
./start-host.sh logs
./start-host.sh down
```

The script uses `${VAR:-default}` for these values, so anything set in `deploy/.env`, `ENV_FILE` or the shell wins. Defaults are:

- `ENGINE_STORAGE=postgres`, `ENGINE_DB_KIND=postgresql`
- `ENGINE_FACTORY_DATA_DIR=./qoc-config`
- `ENGINE_WORKSPACE=$REPO_ROOT/workspace` (one shared workspace for every profile)
- `ENGINE_PERMISSION_DEFAULT=allow-all` for local runs
- all optional addons enabled (`web`, `worktree`, `memory`, `email`, `skills`, `agent-authoring`, `question`, `mcp`, `sessions`)
- question timeout `259200` seconds (3 days)

> **Workspace note:** `start-host.sh` creates `qoc/workspace` and uses it for
> all host profiles; profile `.env.example` files do not set
> `ENGINE_WORKSPACE`. An explicit value in `deploy/.env`, `ENV_FILE` or the
> shell still wins. Relative overrides resolve against `qoc/`.

Do not use `start-host.sh` defaults as production defaults.

### 8.7 Idea-Loop app bundle (external UI + config, memory storage)

```bash
cd qoc
ENV_FILE=apps/idea-loop-app/.env.example ./start-host.sh up
# UI: http://localhost:8080/app/   (Idea-Loop)
#     http://localhost:8080/       (QOC)
```

Or with the app's own launcher:

```bash
cd qoc/apps/idea-loop-app
./run.sh up
```

The app bundle ships its own workflows, agents, prompts, policies, registries and UI under `config/` and `ui/`. See [16 — Idea Loop App](16-idea-loop-app.md) and `docs/plans/next/qoc-app-plugin-platform.md`.

---

## 9. Verification and troubleshooting

### 9.1 Inspect the active tool set

```bash
curl -s http://127.0.0.1:8080/api/tool | jq -r '.data[].name' | sort
```

Expected by profile:

- `native-core`: no `websearch`, `webfetch`, `securerest`, `git_worktree_*`,
  `memory_*`, `email_*`, `agent_create`, `agent_list`, `undo_*`.
- `native-standard`: web, worktree, memory, undo; no email/agent authoring.
- `native-full`: all of the above.

### 9.2 ServiceLoader/provider not found in native

Symptom: `ServiceConfigurationError: Provider ... not found` at runtime.

Cause: the service file is included, but the provider class is not registered
for reflection.

Fix: add the provider to the addon's `reflect-config.json`:

```json
[
  {
    "name": "de.augmentia.oc.engine.runtime.tool.undo.DefaultUndoSupport",
    "allDeclaredConstructors": true,
    "allPublicConstructors": true
  }
]
```

### 9.3 Tool missing in a packaged image

Check whether the controlling property is a build-time gate. For example,
`ENGINE_MEMORY_ENABLED=true` only at runtime does **not** add memory tools to a
native binary built without it. Rebuild with the property set.

### 9.4 `ENGINE_STORAGE` values

- Use `memory`, not `inmemory`.
- `memory`/`file` require `ENGINE_RECOVERY_ENABLED=false`.
- `sqlite` requires `ENGINE_DB_KIND=sqlite` (and a native build with that
  `db-kind`).

### 9.5 Concurrent builds on a bind-mounted source

Do not run `mvn quarkus:dev` in the dev container while running host Maven
builds on the same checkout. Both write `target/classes`; the result is
intermittent `NoClassDefFoundError`. Stop the container
(`docker stop qoc-dev`) or use a separate worktree.

### 9.6 Database migrations

`DatabaseMigration` runs Flyway at startup for `postgres`/`sqlite`. In native
images it uses Quarkus' build-time migration registry. Current migrations end
at `V14`; the `audit_record` table (`V15`, governance/delivery) is not yet
present. If a workflow or endpoint needs it, add the migration before relying
on audit persistence.

---

## 10. Reference

- `run/config/README.md` – example `.env`/property configurations per profile.
- `docs/spec/` – operative specification.
- `docs/reference/factory/` – factory workflows, agents and prompts.
- `deploy/docker-dev/` – JVM dev container.
- `deploy/docker-dev-native/` – Mandrel native dev container.
- `README.md` – quick start and HTTP API excerpt.

Useful endpoints:

| Endpoint | Purpose |
|---|---|
| `GET /api/tool` | Active tool set |
| `GET /api/skill` | Discovered skills |
| `GET /api/model` | Active model |
| `GET /api/provider` | Provider configuration |
| `POST /api/session` | Create a session |
| `POST /api/session/{id}/prompt` | Run a prompt |
| `GET /api/event?session=…&live=true` | SSE event stream |
