# QOC Config Profiles — small, readable presets

> **Status:** 2026-12-09
> **Purpose:** One small profile per use case instead of copying the full `application.properties`.
> **Rule:** A profile is an **overlay**, not a replacement. It contains only the settings that differ from the built-in defaults.

---

## Profiles

| Profile | Port | Storage | Factory | Auth | Permissions | Use it for |
|---|---:|---|---|---|---|---|
| **chat** | 8080 | PostgreSQL | off | none (loopback) | allow-all + interactive | a single-user chat UI; no workflows, no factory |
| **factory** | 8090 | PostgreSQL | on | none (loopback) | allow-all + interactive | full workflow/factory development |
| **secure** | 8080 | PostgreSQL | on | OIDC | least-privilege + deny | hardened deployment behind TLS/reverse proxy |
| **inmemory** | 8084 | in-memory | on | none (loopback) | allow-all + allow | zero-setup demo; data lost on restart |
| **serverless** | 8080 | in-memory | off | OIDC | allow-all + deny | ephemeral leaf worker for parallel subtasks |
| **ci** | 8080 | in-memory | on | none | allow-all + allow | deterministic tests, no DB, no network, no human |
| **team-chat** | 8082 | PostgreSQL | off | none (loopback) | allow-all + interactive | team chat; no workflow/factory usage |
| **team-factory** | 8092 | PostgreSQL | on | none (loopback) | allow-all + interactive | universal feature set: team + workflow/factory + all tool addons (A2A remains opt-in) |

There are exactly **eight** profiles. The former `registry` preset was removed;
the registry role (`ENGINE_ROLE=registry`) remains available as a deployment
mode, but it is no longer a profile preset.

`chat` and `factory` use PostgreSQL by default because it is the production-tested path in this repository. `chat/application.properties` contains a commented SQLite alternative for JVM-only setups; verify the raw SQLite driver before using it in native images.

The defaults are deliberately boring:

- local profiles bind to `127.0.0.1`
- container/serverless profiles bind to `0.0.0.0`
- real-LLM profiles require `OPENAI_API_KEY` from `deploy/.env` or the
  environment; the profiles do not set the model, base URL or key
- the in-memory demo uses the scripted provider and needs no key
- only `secure` uses `least-privilege`; every other profile uses `allow-all`
- `secure` and `serverless` use `ask-mode=deny` (no human in the loop)
- `factory`, `chat`, `team-chat` and `team-factory` use `ask-mode=interactive` (local UI can approve)
- `ci` uses the scripted provider and `ask-mode=allow`
- email, worktrees, MCP, skills and agent authoring are off unless the profile needs them


---

## Team profiles (with and without workflow)

Both team profiles are **config presets**. The Maven build profile is separate
and always required for the implementation:

```bash
# Build + start with the team extension and QOC_TEAM_ENABLED=true
TEAM_ENABLED=true ./start-host.sh up
```

or manually:

```bash
mvn -Pteam,addons-full -pl quarkus -am install -DskipTests -Djacoco.skip=true
cd quarkus
QOC_TEAM_ENABLED=true mvn -Pteam,addons-full quarkus:dev
```

### `team-chat` — team chat without workflow

- Port **8082**, PostgreSQL, factory off
- `qoc.workflows.enabled=false` hides the workflow UI
- Team chat and the team API are active
- The full app still contains the workflow API and `workflow-runner`; a true
  engine-only artifact cannot include `qoc-team`, because the team
  implementation depends on `workflow-runner`

```bash
./start-host.sh up team-chat
```

The script loads the profile defaults, sets `TEAM_ENABLED=true` and uses port
8082. Secrets and host paths still come from `deploy/.env` / `ENV_FILE`.

### `team-factory` — universal profile (team + workflow)

- Port **8092**, PostgreSQL, factory/workflow on
- Team chat plus `team_apply`, `team_discuss`, `team_delegate`, `team_hire`
- All tool addons on: web, worktree, memory, email, skills, MCP, sessions,
  question, agent authoring, provenance, decision and data policy
- A2A server remains opt-in
- After the editor is already open, click **Reload Node Types** once

```bash
./start-host.sh up team-factory
```

The script loads the profile defaults, sets `TEAM_ENABLED=true` and uses port
8092.

### Runtime modes

| Build | `QOC_TEAM_ENABLED` | Result |
|---|---|---|
| default (no `-Pteam`) | – | `/api/teams` → 404, no team nodes |
| `-Pteam,addons-full` | `false` | `/api/teams` → 409 `team_disabled`, no team nodes |
| `-Pteam,addons-full` | `true` | team chat, team HTTP/tools and team workflow nodes |

Team tables are created by `V100__team.sql` for PostgreSQL/SQLite. With
`engine.storage=memory`, the in-process store is used and the migration is
skipped; team data is lost on restart.

The shipped pack is `team-packs/coding-team.json`. An external pack directory
is configured with `QOC_TEAM_PACKS_LOCATION=file:/path/to/team-packs`.

---

## Engine-only build (no workflow runner)

The `chat` profile still ships the full app. For a deployable engine-only
artifact without `workflow-runner`, no workflow APIs and no workflow UI, build
the dedicated profile:

```bash
mvn -Pengine-only -pl quarkus -am clean package
```

Native variant:

```bash
mvn -Pengine-only,native-core -pl quarkus -am clean package -Dnative
```

The profile:

- excludes `workflow-runner` / `workflow-runner-utils` from runtime,
- removes workflow REST resources, node types, schema and workflow HITL,
- sets `qoc.workflows.enabled=false` and `qoc.workflow.generate.enabled=false`,
- enables the question addon and interactive approvals at build time,
- keeps core HITL: questions and tool permissions.

The engine-only app still uses the normal `application.properties`. Add a
profile from this directory on top when you need different storage, auth or
permission defaults. See
[`../../../docs/plans/active/engine-only-build-profile.md`](../../../docs/plans/active/engine-only-build-profile.md)
for the endpoint matrix and verification.

---

## How to use a profile

### 1. `start-host.sh` profile selector (recommended for host runs)

The host script knows the five local profiles:

```bash
./start-host.sh up chat
./start-host.sh up factory
./start-host.sh up inmemory
./start-host.sh up team-chat
./start-host.sh up team-factory
# or: PROFILE=team-chat ./start-host.sh up
```

It loads the profile's non-secret defaults from
`run/config/profiles/<profile>/.env.example` (API keys, passwords and tokens
are skipped), then overlays `deploy/.env` and `ENV_FILE`. Secrets and
host-specific paths therefore stay authoritative.

`secure`, `serverless` and `ci` are not host-script profiles: they target
OIDC/proxy deployments, ephemeral containers and CI.

### 2. Environment variables (manual)

```bash
cp run/config/profiles/factory/.env.example deploy/.env
# edit deploy/.env: API key, database password
./start-host.sh up
```

`start-host.sh` reads `deploy/.env` and uses `${VAR:-default}` for these knobs, so profile values win over its host defaults. `start.sh` also reads `.env` from the repository root and does not override the profile switches.

### 3. Additional properties file

Keep the built-in `quarkus/src/main/resources/application.properties` and load the profile as an extra config location:

```bash
QUARKUS_CONFIG_LOCATIONS=file:run/config/profiles/factory/application.properties \
  mvn -pl quarkus quarkus:dev
```

Or on the command line:

```bash
mvn -pl quarkus quarkus:dev \
  -Dquarkus.config.locations=file:run/config/profiles/factory/application.properties
```

Environment variables still override properties. That is useful for secrets and host-specific paths.

### 4. Copy values

If you prefer one file, copy the values you need into your own `.env` or `application.properties`. Do not copy the whole file blindly; the profile is intentionally short.

---

## What is in each profile

Each profile has two files:

| File | Purpose |
|---|---|
| `application.properties` | non-secret defaults for the use case |
| `.env.example` | secrets and deployment-specific overrides |

The `.env.example` files contain **placeholders only**. Never commit a real `.env`.

The property file carries the non-secret profile defaults; the `.env.example` carries secrets and host-specific overrides. The important switches overlap so that either path works: `application.properties` for Quarkus config locations, `.env` for the start scripts. You do not need both at once.

---

## Common overrides

| Variable | Meaning |
|---|---|
| `OPENAI_API_KEY` | LLM key (from `deploy/.env` or environment; never from a profile) |
| `OPENAI_BASE_URL` | OpenAI-compatible base URL (optional, environment) |
| `ENGINE_MODEL_ID` | model id (from `deploy/.env` or environment) |
| `ENGINE_WORKSPACE` | project/workspace directory |
| `ENGINE_FACTORY_DATA_DIR` | read-only `qoc-config` root |
| `ENGINE_DATA_DIR` | writable data root |
| `ENGINE_UI_DIR` | optional external UI under `/app/` |
| `QUARKUS_HTTP_PORT` / `QUARKUS_HTTP_HOST` | HTTP listener |
| `QUARKUS_DATASOURCE_JDBC_URL` / `USERNAME` / `PASSWORD` | PostgreSQL |
| `QOC_OIDC_ISSUER` / `CLIENT_ID` / `CLIENT_SECRET` | OIDC |
| `ENGINE_SECURITY_MODE` | `none`, `basic`, `oidc`, `proxy`, `mcp-oauth` |
| `ENGINE_PERMISSION_DEFAULT` | `least-privilege` or `allow-all` |
| `ENGINE_PERMISSION_ASK_MODE` | `interactive`, `deny` or `allow` |
| `ENGINE_TOOL_TOKEN_SIGNING_KEY` | required by the secure profile |
| `ENGINE_AGENT_SOURCE_URL` | registry/server URL for serverless |
| `ENGINE_AGENT_SOURCE_TOKEN` | fallback token for agent fetch |
| `QOC_TEAM_ENABLED` | team runtime flag (`true`/`false`) |
| `QOC_TEAM_PACKS_LOCATION` | `classpath:` or `file:/path/to/team-packs` |
| `QOC_TEAM_ALLOWED_MODELS` | CSV of model names allowed in packs |
| `QOC_TEAM_ROUTING_DEFAULT` / `QOC_TEAM_HIRING_MODE` | team policy defaults |

## Workspace and roots

Keep the four roots separate: read-only config, writable data, workspace, UI.
All host profiles (`chat`, `factory`, `inmemory`, `team-chat`, `team-factory`)
share the single workspace `qoc/workspace`; they do not set
`ENGINE_WORKSPACE` themselves. `start-host.sh` creates it and resolves relative
overrides against `qoc/`. Only the non-host profiles keep isolated paths.

`ENGINE_QOC_CONFIG_DIR` defaults to `ENGINE_FACTORY_DATA_DIR`; the factory
profiles set it explicitly.

| Profile | `ENGINE_WORKSPACE` | `ENGINE_FACTORY_DATA_DIR` | `ENGINE_DATA_DIR` |
|---|---|---|---|
| `chat` | `qoc/workspace` (shared) | `./qoc-config` (default) | n/a (PostgreSQL) |
| `factory` | `qoc/workspace` (shared) | `./qoc-config` | `${REPO_ROOT}/data` |
| `inmemory` | `qoc/workspace` (shared) | `./qoc-config` (default) | n/a (memory) |
| `team-chat` | `qoc/workspace` (shared) | `./qoc-config` (default) | n/a (PostgreSQL) |
| `team-factory` | `qoc/workspace` (shared) | `./qoc-config` | `${REPO_ROOT}/data` |
| `ci` | `./workspace/ci` (isolated) | `./qoc-config` (default) | n/a (memory) |
| `secure` | `/data/workspace` (isolated) | `/data/config` | `/data/data` |
| `serverless` | `/tmp/workspace` (isolated) | n/a (memory) | n/a (memory) |

The full precedence and per-store overrides are documented in
[`docs/guides/02-build-and-run.md`](../../../docs/guides/02-build-and-run.md) §6.3.

---

## Tests that anchor these defaults

| Test | What it confirms | Profile |
|---|---|---|
| `EngineConfigTest` | agent baseline (`build`, `plan`), skill parsing, least-privilege/allow-all defaults | all |
| `MemoryModeTest` | no database, in-memory storage, scripted provider, approvals without persistence | `inmemory`, `ci` |
| `UiConfigResourceTest` | OIDC UI values and defaults | `secure` |
| `A2AConfigTest` | A2A self-endpoint detection | `secure`, `serverless` |
| `ConfigConsumerAuditTest` | policy/registry config files are present and non-empty | `factory`, `secure` |
| `TeamArchitectureTest` | team API/impl/extension boundaries; default build stays API-only | `team-chat`, `team-factory` |
| `TeamChatApiTest` | team list/session binding and 409/404 modes | `team-chat`, `team-factory` |

## Safety notes

- `chat` disables factory nodes in the full app; the bundled SPA still contains the workflow editor. For a chat-only surface without workflow APIs or workflow UI, use the engine-only build above (or restrict `/workflow/` at the reverse proxy in the full app).
- All profiles except `secure` use `allow-all`; that is a local convenience, not a production configuration. `secure` is the only least-privilege profile.
- `secure` intentionally fails if `ENGINE_TOOL_TOKEN_SIGNING_KEY` is missing.
- The OIDC profiles (`secure`, `serverless`) need `ENGINE_SECURITY_MODE=oidc` in `.env` or `"security": {"mode": "oidc"}` in `settings.json`; enabling `quarkus.oidc` alone is not enough.
- `secure` disables prompt logging (`engine.llm-log.enabled=false`); enable it only with a redaction/retention policy.
- The profiles set `shell.sandbox.enabled=true` except `ci`. On hosts without unprivileged user namespaces, set `ENGINE_SHELL_SANDBOX_ENABLED=false` or run in a container that supports the sandbox.
- **Build-time gates:** `engine.addon.*.enabled` and `engine.email.enabled` are resolved when the JVM/native image is built. `engine.memory.enabled` is a runtime gate: it can be enabled or disabled without rebuilding, provided the memory addon is on the classpath. For hardened images, build with `native-core` or `native-standard` and set build-time gates before the build.
- The serverless leaf tool policy is not implemented yet; a serverless image still exposes the normal tool catalog unless the image is built with a reduced profile. Do not expose it directly to untrusted callers.
- `factory` enables worktrees, skills, MCP and agent authoring. Review its permissions before exposing it to a network.
