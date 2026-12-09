# QOC – Deployments

This directory bundles all deployment variants of the QOC engine:
local Docker containers (JVM and native) as well as VM/cloud deployments
(GCP, AWS). Each variant is self-contained and has its own
`docker-compose.yml`, its own ports, and its own `README.md`.

> The authoritative specification is under `qoc/docs/`.
> This document describes the **operations** perspective.

Backup, Restore und PITR: [`BACKUP-RESTORE.md`](BACKUP-RESTORE.md).

---

## Overview

| Variant | Directory | Container / Service | Host Port | Runtime | Storage | Auth | Purpose |
|---|---|---|---|---|---|---|---|
| JVM Dev | `docker-dev/` | `qoc-dev` | **8070** (UI), **5006** (JDWP) | JVM, Quarkus Dev Mode (hot reload) | Postgres from `.env` + workflow files | off (local `allow-all`) | development, debugging |
| Native Dev | `docker-dev-native/` | `qoc-dev-native` | **8082** | Native (Mandrel 25) | Postgres from `.env` | **off** (`none`, `allow-all`) | native test without login |
| Native OIDC | `docker-oidc-native/` | `qoc-oidc-native` | **8081** | Native (Mandrel 25) | Postgres from `.env` | **OIDC** (local Keycloak) | login/token tests |
| Keycloak | `keycloak/` | `keycloak-local` | **8180** | Keycloak 26.0 | volume `qoc-keycloak-data` | – | local identity provider |
| GCP VM (DB) | `gcp-vm/` | systemd `qoc.service` | internal **8081**, external **443** (nginx) | Native | Neon PostgreSQL | Auth0/OIDC (or Basic) | test/prod on GCP VM |
| GCP VM (Memory) | `gcp-native-memory/` | systemd `qoc-memory.service` | internal **8081** | Native | heap + `/data/wf` (files) | Auth0/OIDC | lean VM without database |
| AWS ECS | `aws-ecs-minimal/` | ECS Fargate `qoc-test-service` | **8080** (task IP) | Native (memory) | EFS `/mnt/workspace` | HTTP Basic | minimal cloud test stack |
| Deprecated | `_deprecated/` | – | – | – | – | – | do not use anymore |

### Ports on the Host

| Port | Variant |
|---|---|
| 8070 | `qoc-dev` (JVM Dev Mode) |
| 8081 | `qoc-oidc-native` (Native + Keycloak) |
| 8082 | `qoc-dev-native` (Native, without OIDC/security) |
| 5006 | JDWP debug of `qoc-dev` |
| 8180 | `keycloak-local` |

All Docker variants can run in parallel because they use different
host ports and separate native runner files (see
[Native Builds](#native-builds)).

---

## Shared Foundations

### `deploy/.env`

The Docker variants read their runtime configuration from `deploy/.env`
(gitignored, recommended permissions `0600`). This file contains, among others:

- LLM provider: `OPENAI_API_KEY`, `OPENAI_BASE_URL`, `ENGINE_MODEL_ID`, …
- Database: `ENGINE_DB_KIND`, `ENGINE_DB_DRIVER`, `QUARKUS_DATASOURCE_*`,
  `ENGINE_FLYWAY_LOCATIONS`
- Security: `ENGINE_SECURITY_MODE`, `OPENCODE_SERVER_PASSWORD`
- Permissioning: `ENGINE_PERMISSION_DEFAULT`, `ENGINE_PERMISSION_ASK_MODE`
- Workspace/logging: `ENGINE_WORKSPACE`, `LOG_DIR`

A historical template is located at `deploy/_deprecated/.env.example`;
check the values listed there before adopting them. **Never commit
secrets.**

### Host Users, Groups, Mounts

- Containers run as host `UID:GID` (default `1000:1000`).
- `DOCKER_GID` is the GID of the Docker group
  (`stat -c '%g' /var/run/docker.sock`) and is set by Compose if a
  Docker socket is mounted for Testcontainers.
- The host `~/.m2` is mounted as the Maven repository.
- Workspace, `data/home`, and `log/` are bind mounts; `data/`, `log/`, and
  `.env` are gitignored in the variants.

### Native Builds

The host has a newer glibc than the runtime image. Native binaries are
therefore built **inside the container** (`quay.io/quarkus/ubi-quarkus-mandrel-builder-image:jdk-25`).

- Set a memory cap, otherwise GraalVM uses ~80% of RAM and the host OOM
  killer terminates the build with exit 137:
  `-Dquarkus.native.native-image-xmx=8g`
- Build UI changes first: `(cd apps/reactflow && npm run build:qoc)`
- Quarkus 3.40 requires Mandrel/JDK 25; the JDK 21 Mandrel images fail the
  version check.

The two native dev variants do **not** share the same binary:

| Variant | Runner File | OIDC in Binary |
|---|---|---|
| `docker-dev-native` | `quarkus/target/runner-dev` | no |
| `docker-oidc-native` | `quarkus/target/runner-oidc` | yes |

The entrypoint reads `RUNNER_FILE` and, after a rebuild, copies the freshly
created `*-runner` to the respective file. This prevents the containers from
overwriting each other on startup. The runner files are located under
`quarkus/target/` (gitignored) and are created on first start or rebuild.

Example of a manual OIDC build (shortened; details in
`docker-oidc-native/README.md`):

```bash
cd /home/torsten/dev/my-projects/2oc/qoc
docker run --rm \
  -v "$PWD":/app -v "$HOME/.m2:/home/qoc/.m2" \
  -e HOME=/tmp -e MAVEN_CONFIG=/home/qoc/.m2 \
  -e ENGINE_DB_KIND=postgresql -e ENGINE_DB_DRIVER=org.postgresql.Driver \
  -e ENGINE_FLYWAY_LOCATIONS=classpath:db/migration \
  -e QUARKUS_OIDC_ENABLED=true -u 1000:1000 \
  --entrypoint /bin/bash qoc-engine:dev-native \
  -lc 'cd /app && mvn -o -B -pl quarkus -am package -DskipTests -Djacoco.skip=true \
        -Dmaven.repo.local=/home/qoc/.m2/repository \
        -Dquarkus.package.type=native -Dquarkus.native.container-build=false \
        -Dquarkus.native.native-image-xmx=8g \
        -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**'
cp quarkus/target/quarkus-*-runner quarkus/target/runner-oidc
```

For the dev variant, run the same build with `QUARKUS_OIDC_ENABLED=false` and
target `runner-dev`. Alternatively, use the container rebuild
(`DEV_NATIVE_REBUILD=always`, see below).

---

## `docker-dev` – JVM Development (Hot Reload)

Full development environment with Quarkus Dev Mode, JDWP debug, and
Docker CLI/bwrap in the container.

| Property | Value |
|---|---|
| Image | `qoc-engine:dev` (`maven:3.9-eclipse-temurin-21` + Git, bwrap, Docker CLI) |
| Container | `qoc-dev` |
| UI | <http://localhost:8070> |
| Debug | `localhost:5006` (JDWP) |
| Entrypoint | `mvn quarkus:dev` in the `quarkus/` module |

Start:

```bash
./deploy/docker-dev/deploy.sh up      # builds image and starts
./deploy/docker-dev/deploy.sh logs
./deploy/docker-dev/deploy.sh down
```

Important:

- Changes to `deploy/.env` take effect only after a recreate:
  `cd deploy/docker-dev && docker compose up -d --force-recreate qoc-dev`
- The compose file sets `ENGINE_PERMISSION_DEFAULT=allow-all`,
  `ENGINE_PERMISSION_ASK_MODE=interactive`, `ENGINE_MODEL_ID=glm-5.3-flash`,
  and `ENGINE_WORKFLOW_STORAGE=file`.
- The bwrap sandbox is disabled in the container
  (`ENGINE_SHELL_SANDBOX_ENABLED=false`) because unprivileged containers cannot
  create namespaces.
- Tests: `docker compose exec qoc-dev mvn test`

Details: `docker-dev/README.md`.

---

## `docker-dev-native` – Native Without OIDC/Security

Fast native container **without login and without authentication**. Intended
for local tests where Keycloak/Auth0 do not matter.

| Property | Value |
|---|---|
| Container | `qoc-dev-native` |
| UI/API | <http://localhost:8082> |
| Runner | `quarkus/target/runner-dev` |
| OIDC | off (`DEV_NATIVE_OIDC=false`, `QUARKUS_OIDC_ENABLED=false`) |
| Security | `ENGINE_SECURITY_MODE=none` |
| Permissions | `ENGINE_PERMISSION_DEFAULT=allow-all` |
| Rebuild | `DEV_NATIVE_REBUILD=auto` (only if sources are newer) |

Start:

```bash
./deploy/docker-dev-native/deploy.sh up
./deploy/docker-dev-native/deploy.sh rebuild   # forces native rebuild
./deploy/docker-dev-native/deploy.sh down
```

The login button does **not** appear because `/config.js`
returns `oidcEnabled:false`. API calls are allowed without a token.

Quick test:

```bash
curl -sS http://localhost:8082/api/health                  # -> 200
curl -sS http://localhost:8082/config.js                   # -> oidcEnabled:false
```

---

## `docker-oidc-native` – Native With Local Keycloak

Native engine with OIDC validation against a local Keycloak
(Authorization Code + PKCE). The login button appears automatically
(`/config.js` → `oidcEnabled:true`).

| Property | Value |
|---|---|
| Container | `qoc-oidc-native` |
| UI/API | <http://localhost:8081> |
| Runner | `quarkus/target/runner-oidc` |
| OIDC | on (`QUARKUS_OIDC_ENABLED=true`) |
| Security | `ENGINE_SECURITY_MODE=oidc` |
| Rebuild | `DEV_NATIVE_REBUILD=never` (fast restarts) |
| Network | additionally `qoc-keycloak_default` (Keycloak) |

Order for the first start:

```bash
# 1. Keycloak
cd deploy/keycloak && docker compose up -d

# 2. Create realm, clients, and test users (idempotent)
cd /home/torsten/dev/my-projects/2oc/qoc
KEYCLOAK_URL=http://localhost:8180 ./deploy/keycloak/setup-keycloak.sh

# 3. Native engine with OIDC (build the runner once if needed, see above)
./deploy/docker-oidc-native/deploy.sh up
./deploy/docker-oidc-native/deploy.sh rebuild   # DEV_NATIVE_REBUILD=always
```

Access: <http://localhost:8081> → "Login" → `alice` / `alice-password`
(alternatively `bob` / `bob-password`, role `admin`).

Important configuration:

- Browser issuer: `http://localhost:8180/realms/qoc`
- JWKS is loaded internally via `http://keycloak:8080/...` because Keycloak's
  discovery returns `localhost:8180`, and `localhost` inside the container points
  to the container itself.
- Audience: `qoc-engine`

Quick test without a browser:

```bash
curl -s -X POST http://localhost:8180/realms/qoc/protocol/openid-connect/token \
  -d grant_type=password -d client_id=qoc-cli \
  -d username=alice -d password=alice-password \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])'
# use token as Bearer against http://localhost:8081/api/health -> 200
```

Without a token, `/api/*` returns **401** (expected).

Details: `docker-oidc-native/README.md`.

---

## `keycloak` – Local Identity Provider

Keycloak 26.0 for local OIDC tests.

| Property | Value |
|---|---|
| Container | `keycloak-local` |
| URL | <http://localhost:8180> |
| Admin | `admin` / `admin` |
| Realm | `qoc` |
| Clients | `qoc-engine` (confidential), `qoc-ui` (public PKCE), `qoc-cli` (direct grant) |
| Users | `alice` / `alice-password`, `bob` / `bob-password` (admin) |
| Network | `qoc-keycloak_default` (external for `qoc-oidc-native`) |
| Volume | `qoc-keycloak-data` |

```bash
cd deploy/keycloak
docker compose up -d
# Realm/clients/users:
cd /home/torsten/dev/my-projects/2oc/qoc
KEYCLOAK_URL=http://localhost:8180 ./deploy/keycloak/setup-keycloak.sh

# Cleanup including realm data:
cd deploy/keycloak && docker compose down -v
```

`KC_HOSTNAME=http://localhost:8180` is set intentionally so that browser and
backend see the same issuer. The backend loads JWKS internally via
`keycloak:8080`.

---

## `gcp-vm` – GCP VM With Database (Production/Test)

Runbook and scripts for operating the **native** binary on a GCP VM
(`quad-e2micro`, `us-central1-a`, project `gen-lang-client-0960862878`) with
**Neon PostgreSQL**, systemd, and nginx/TLS.

| Property | Value |
|---|---|
| Service | systemd `qoc.service` |
| Binary | `/opt/qoc/qoc-runner` |
| Env | `/etc/qoc/env` |
| Database | Neon PostgreSQL (`QUARKUS_DATASOURCE_JDBC_URL`) |
| External | nginx reverse proxy, TLS via Certbot |
| Internal | `127.0.0.1:8081` |
| Auth | Auth0/OIDC (recommended) or HTTP Basic |
| Runbook | `gcp-vm/vm.md` |

Important files:

| File | Purpose |
|---|---|
| `vm.md` | complete runbook (build, systemd, nginx, backup, rollback) |
| `gcp-auth0.sh` | writes OIDC values to `/etc/qoc/env` and `/etc/qoc/ui-config.js`, calls `gcp-ssl.sh` |
| `gcp-auth0.env.example` | template for `gcp-auth0.env` (gitignored) |
| `gcp-ssl.sh` | DNS/TLS/nginx setup |
| `nginx.conf` | example reverse proxy (`X-QOC-User`) |
| `qoc-native.service` | systemd unit (native, DB mode) |
| `qoc.service` | systemd unit for JVM fat jar (legacy) |
| `qoc-prepare.sh` | creates `/data/*` and sets ownership |
| `gcp-sandbox-setup.sh` | one-time bwrap setup on the VM |
| `check-prereqs.sh` | check prerequisites |

Procedure (short form):

```bash
cd qoc
# 1. Configure OIDC/Auth0
cp deploy/gcp-vm/gcp-auth0.env.example deploy/gcp-vm/gcp-auth0.env
# adjust values, then:
set -a; . deploy/gcp-vm/gcp-auth0.env; set +a
./deploy/gcp-vm/gcp-auth0.sh check
./deploy/gcp-vm/gcp-auth0.sh apply

# 2. Binary + systemd + nginx: see deploy/gcp-vm/vm.md
```

The engine is a pure OIDC resource server (bearer token validation via
Auth0 discovery/JWKS); there is **no** Auth0 client secret on the VM. The
UI remains public so that the browser can start the PKCE flow.

Note: In OIDC mode, `/api/health/live` returns `401` without a token — this is
expected and not a deployment error.

---

## `gcp-native-memory` – GCP VM Without Database

Lean deployment of the same VM infrastructure, but **fully in-memory**:
no database, no migration, no recovery. Workflow **definitions**
are stored as files under `/data/wf`; sessions and runs live in the heap.

| Aspect | Value |
|---|---|
| Service | systemd `qoc-memory.service` |
| Engine storage | `memory` |
| Workflow storage | `file` (`/data/wf`) |
| Recovery | disabled |
| Database | none (no JDBC URL, no Flyway) |
| Auth | Auth0/OIDC |
| Memory budget | `ENGINE_MEMORY_MAX_BYTES` (default 1 GiB) |

Files:

| File | Purpose |
|---|---|
| `env.memory.example` | template for `/etc/qoc/env` |
| `qoc-memory.service` | systemd unit (native, memory) |
| `qoc-prepare-memory.sh` | creates `/data`, `/data/wf`, `/data/workspace`, `/data/home` |
| `build-memory.sh` | native build in memory mode |
| `deploy.sh` | provisions binary, env, unit, and directories on the VM |

```bash
cd qoc
./deploy/gcp-native-memory/build-memory.sh
export GCP_PROJECT=gen-lang-client-0960862878
export GCP_ZONE=us-central1-a
export GCP_VM=quad-e2micro
./deploy/gcp-native-memory/deploy.sh
```

Then enable Auth0/OIDC as for `gcp-vm` via
`deploy/gcp-vm/gcp-auth0.sh`. Not suitable for multi-node or
persistent sessions — use `gcp-vm` (DB mode) for that.

Details: `gcp-native-memory/README.md`.

---

## `aws-ecs-minimal` – AWS ECS Fargate (Minimal Test Stack)

Minimal cloud test stack analogous to GCP memory mode: **native binary**,
**no database**, workflow definitions as files on EFS, sessions in the
heap.

| Property | Value |
|---|---|
| Region | `us-east-1` |
| Cluster / Service | `qoc-test-cluster` / `qoc-test-service` |
| Task definition | `qoc-test-task` |
| ECR | `336129193871.dkr.ecr.us-east-1.amazonaws.com/qoc-test-native` |
| EFS | `fs-007960e4d7fc061bf`, access point `fsap-0223840081a0b6485` |
| Workspace | `/mnt/workspace` (EFS) |
| Workflow files | `/mnt/workspace/wf` (EFS) |
| Auth | HTTP Basic (`opencode` / `OPENCODE_SERVER_PASSWORD`) |
| Secret | `qoc-test-secrets` (key `OPENCODE_SERVER_PASSWORD`) |

Deployment:

```bash
cd qoc
./deploy/gcp-native-memory/build-memory.sh        # native binary (memory)
./deploy/aws-ecs-minimal/deploy-native.sh         # image -> ECR, task/service
```

The task IP is ephemeral; always read URL, password, and IP fresh from AWS
(see `aws-ecs-minimal/README.md`). `/api/health` and `/` require Basic
Auth; `/config.js` is public.

**Why Basic Auth and not OIDC?** The stack has no ALB, no stable
domain, and no TLS; Auth0 callbacks, however, require a stable HTTPS URL.
For OIDC on ECS, first add an ALB + ACM certificate and build the binary with
`QUARKUS_OIDC_ENABLED=true`.

Local JVM/Postgres emulation (independent of ECS operation):

```bash
cd deploy/aws-ecs-minimal
cp .env.example .env    # adjust values
docker compose up -d --build
curl -sS http://localhost:8080/api/health
```

Details: `aws-ecs-minimal/README.md`.

---

## `_deprecated` – Do Not Use Anymore

Contains the former consolidated compose file with many profiles
(`qoc-local`, `qoc-memory`, `qoc-minimal`, `qoc-secure`, `qoc-native`, …)
as well as old images/scripts. These variants are no longer maintained and
have been replaced by the standalone folders above.

The `README.md` there still describes the old state
(`deploy/docker-compose.yml`); the READMEs of the active variants are authoritative.

---

## Quick Check (Running Local Containers)

```bash
# Which variants are running?
docker ps --format '{{.Names}}\t{{.Ports}}' | grep -E 'qoc-dev|qoc-oidc|keycloak'

# Native dev (without auth): 200
curl -sS http://localhost:8082/api/health
curl -sS http://localhost:8082/config.js        # oidcEnabled:false

# Native OIDC (with auth): 401 without token
curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8081/api/health
curl -sS http://localhost:8081/config.js        # oidcEnabled:true

# JVM dev: 200
curl -sS http://localhost:8070/api/health
```

Check the runner (which binary is actually running?):

```bash
docker exec qoc-dev-native  readlink /proc/1/exe   # -> .../runner-dev
docker exec qoc-oidc-native readlink /proc/1/exe   # -> .../runner-oidc
```

Logs:

```bash
docker logs -f qoc-dev
docker logs -f qoc-dev-native
docker logs -f qoc-oidc-native
docker logs -f keycloak-local
```

---

## Further Documentation

- `docker-dev/README.md` – JVM development, debugging, Testcontainers
- `docker-oidc-native/README.md` – Keycloak setup, OIDC details, native build
- `keycloak/setup-keycloak.sh` – realm/clients/users (idempotent)
- `gcp-vm/README.md`, `gcp-vm/vm.md` – GCP VM runbook (DB mode, Auth0, TLS)
- `gcp-native-memory/README.md` – GCP VM without database
- `aws-ecs-minimal/README.md` – AWS ECS Fargate minimal stack
- `../docs/` – specification, architecture, operations, and quality rules
