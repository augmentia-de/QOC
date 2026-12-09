# GCP Native Deployment (Memory Mode, no DB)

This folder bundles a QOC deployment as a **native binary** on a GCP VM, where
the engine runner runs **completely in-memory** and **workflow data is persisted
as files**. **No database** is used.

## Properties

| Aspect | Value |
|---|---|
| Engine Storage | `memory` (sessions/journal in heap) |
| Workflow Storage | `file` (`/data/wf`) |
| Agent Storage | `file` (`/data/agents`) |
| Recovery | disabled (stateless by design) |
| Database | none (no JDBC URL, no Flyway) |
| Binary | GraalVM native image |

## Prerequisites

- GCP VM (e.g., `e2-micro`), zone `us-central1-a`, running.
- gcloud CLI configured (`gcloud auth login`, `gcloud config set project`).
- GraalVM/Mandrel 25 with `native-image`, Maven 3.9+ (Quarkus 3.40 requires JDK 25).
- SSH/sudo access to the VM.

## Files

| File | Purpose |
|---|---|
| `env.memory.example` | Template for `/etc/qoc/env` |
| `qoc-memory.service` | systemd unit (native, memory) |
| `qoc-prepare-memory.sh` | Creates `/data`, `/data/wf`, `/data/workspace`, `/data/home` |
| `build-memory.sh` | Native build in memory mode |
| `deploy.sh` | Provisions the VM (binary, env, unit, prepare) |

## Procedure

### 1. Build the native binary
```bash
cd qoc
./deploy/gcp-native-memory/build-memory.sh
```

### 2. Prepare the env file (optional)
```bash
cp deploy/gcp-native-memory/env.memory.example deploy/gcp-native-memory/env.memory
# Adjust values (security, workspace, ...), then set ENV_FILE:
# export ENV_FILE=/path/to/env.memory
```

### 3. Deploy to the VM
```bash
cd qoc
export GCP_PROJECT=gen-lang-client-0960862878
export GCP_ZONE=us-central1-a
export GCP_VM=quad-e2micro
./deploy/gcp-native-memory/deploy.sh
```

### 4. Enable OIDC (Auth0) (optional, recommended)
The native binary was built with `QUARKUS_OIDC_ENABLED=true`. Runtime
configuration is written by `deploy/gcp-vm/gcp-auth0.sh`:

```bash
cd qoc
cp deploy/gcp-vm/gcp-auth0.env.example deploy/gcp-vm/gcp-auth0.env
# Check values in gcp-auth0.env, then:
set -a; . deploy/gcp-vm/gcp-auth0.env; set +a
./deploy/gcp-vm/gcp-auth0.sh check
./deploy/gcp-vm/gcp-auth0.sh apply
```

Note: `gcp-auth0.sh apply` checks health without a token; in OIDC mode
`/api/health/live` returns `401` (expected, since it is protected). The exit
code is then non-zero, but the configuration is still written. Manual check:
`curl -sk https://<domain>/api/health/live` returns `401` (not 5xx).

### 5. Verification
```bash
gcloud compute ssh quad-e2micro --zone=us-central1-a -- \
  'sudo systemctl is-active qoc && curl -fsS http://127.0.0.1:8081/api/health/live'
```

Workflow definitions are stored as files under `/data/wf` and survive
restarts. Engine sessions and workflow runs live in the heap and are lost on
restart (memory mode by design).

## Notes

- **No database**: `QUARKUS_DATASOURCE_JDBC_URL` is empty, Flyway disabled.
  `DatabaseMigration` returns early in memory mode.
- **No auto-resume**: `WorkflowRecovery` skips memory mode.
- **Not multi-node capable**: file store + memory engine are for a single
  instance.
- For production with persistence of sessions/runs, use the DB mode
  (`deploy/gcp-vm`) instead.

## Rollback

```bash
gcloud compute ssh quad-e2micro --zone=us-central1-a -- \
  'sudo systemctl stop qoc; sudo systemctl disable qoc'
```

Binary/env are preserved; to switch to DB mode, use the
`deploy/gcp-vm` variant.