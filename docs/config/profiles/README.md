# QOC Config Profiles — small, readable presets

> **Status:** 2026-12-04
> **Purpose:** One small profile per use case instead of copying the full `application.properties`.
> **Rule:** A profile is an **overlay**, not a replacement. It contains only the settings that differ from the built-in defaults.

---

## Profiles

| Profile | Port | Storage | Factory | Auth | Permissions | Use it for |
|---|---:|---|---|---|---|---|
| **chat** | 8080 | PostgreSQL | off | none (loopback) | least-privilege + interactive | a single-user chat UI; no workflows, no factory |
| **factory** | 8090 | PostgreSQL | on | none (loopback) | least-privilege + interactive | full workflow/factory development |
| **secure** | 8080 | PostgreSQL | on | OIDC | least-privilege + deny | hardened deployment behind TLS/reverse proxy |
| **inmemory** | 8084 | in-memory | on | none (loopback) | allow-all + allow | zero-setup demo; data lost on restart |
| **serverless** | 8080 | in-memory | off | OIDC | least-privilege + deny | ephemeral leaf worker for parallel subtasks |
| **registry** | 8074 | PostgreSQL | off | OIDC | least-privilege + deny | agent catalogue/authoring only; no execution |
| **ci** | 8080 | in-memory | on | none | allow-all + allow | deterministic tests, no DB, no network, no human |

`chat` and `factory` use PostgreSQL by default because it is the production-tested path in this repository. `chat/application.properties` contains a commented SQLite alternative for JVM-only setups; verify the raw SQLite driver before using it in native images.

The defaults are deliberately boring:

- local profiles bind to `127.0.0.1`
- container/serverless profiles bind to `0.0.0.0`
- real-LLM profiles require `OPENAI_API_KEY`
- the in-memory demo uses the scripted provider and needs no key
- `secure`, `serverless` and `registry` use `ask-mode=deny` (no human in the loop)
- `factory` and `chat` use `ask-mode=interactive` (local UI can approve)
- `ci` uses the scripted provider, `allow-all` and `ask-mode=allow`
- email, worktrees, MCP, skills and agent authoring are off unless the profile needs them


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
[`../../plans/active/engine-only-build-profile.md`](../../plans/active/engine-only-build-profile.md)
for the endpoint matrix and verification.

---

## How to use a profile

### 1. Environment variables (recommended)

```bash
cp docs/config/profiles/factory/.env.example deploy/.env
# edit deploy/.env: API key, database password, workspace
./start-host.sh up
```

`start-host.sh` reads `deploy/.env` and uses `${VAR:-default}` for these knobs, so profile values win over its host defaults. `start.sh` also reads `.env` from the repository root and does not override the profile switches.

### 2. Additional properties file

Keep the built-in `quarkus/src/main/resources/application.properties` and load the profile as an extra config location:

```bash
QUARKUS_CONFIG_LOCATIONS=file:docs/config/profiles/factory/application.properties \
  mvn -pl quarkus quarkus:dev
```

Or on the command line:

```bash
mvn -pl quarkus quarkus:dev \
  -Dquarkus.config.locations=file:docs/config/profiles/factory/application.properties
```

Environment variables still override properties. That is useful for secrets and host-specific paths.

### 3. Copy values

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
| `OPENAI_API_KEY` | LLM key |
| `OPENAI_BASE_URL` | OpenAI-compatible base URL (optional) |
| `ENGINE_MODEL_ID` | model id |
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

---

## Tests that anchor these defaults

| Test | What it confirms | Profile |
|---|---|---|
| `EngineConfigTest` | agent baseline (`build`, `plan`), skill parsing, least-privilege/allow-all defaults | all |
| `MemoryModeTest` | no database, in-memory storage, scripted provider, approvals without persistence | `inmemory`, `ci` |
| `RegistryModeTest` | `engine.role=registry`; agent API stays available, execution returns 503 | `registry` |
| `UiConfigResourceTest` | OIDC UI values and defaults | `secure` |
| `A2AConfigTest` | A2A self-endpoint detection | `secure`, `serverless`, `registry` |
| `ConfigConsumerAuditTest` | policy/registry config files are present and non-empty | `factory`, `secure` |

## Safety notes

- `chat` disables factory nodes in the full app; the bundled SPA still contains the workflow editor. For a chat-only surface without workflow APIs or workflow UI, use the engine-only build above (or restrict `/workflow/` at the reverse proxy in the full app).
- `inmemory` uses `allow-all`; it is a demo profile, not a production profile.
- `secure` intentionally fails if `ENGINE_TOOL_TOKEN_SIGNING_KEY` is missing.
- The OIDC profiles (`secure`, `serverless`, `registry`) need `ENGINE_SECURITY_MODE=oidc` in `.env` or `"security": {"mode": "oidc"}` in `settings.json`; enabling `quarkus.oidc` alone is not enough.
- `secure` disables prompt logging (`engine.llm-log.enabled=false`); enable it only with a redaction/retention policy.
- The profiles set `shell.sandbox.enabled=true` except `ci`. On hosts without unprivileged user namespaces, set `ENGINE_SHELL_SANDBOX_ENABLED=false` or run in a container that supports the sandbox.
- **Build-time gates:** `engine.addon.*.enabled` and `engine.email.enabled` are resolved when the JVM/native image is built. `engine.memory.enabled` is a runtime gate: it can be enabled or disabled without rebuilding, provided the memory addon is on the classpath. For hardened images, build with `native-core` or `native-standard` and set build-time gates before the build.
- The serverless leaf tool policy is not implemented yet; a serverless image still exposes the normal tool catalog unless the image is built with a reduced profile. Do not expose it directly to untrusted callers.
- `factory` enables worktrees, skills, MCP and agent authoring. Review its permissions before exposing it to a network.
- `registry` still uses the normal QOC UI for agent authoring. Put it behind OIDC and do not expose it publicly without authentication.
