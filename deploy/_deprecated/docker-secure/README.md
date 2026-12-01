# Hardened Deployment (Port 8075)

Production-like variant without hot-reload and without source code mount. The
definition lives in `deploy/docker-compose.yml` (profile `secure`).

## Start

```bash
cd deploy
docker compose up -d qoc-secure
```

- UI: http://localhost:8075/
- Health: http://localhost:8075/api/health/ready

## Configuration

| Setting | Value |
|---|---|
| `ENGINE_PERMISSION_DEFAULT` | `least-privilege` |
| `ENGINE_PERMISSION_ASK_MODE` | `deny` |
| `ENGINE_AGENT_AUTHORING_ENABLED` | `false` |
| `ENGINE_SETTINGS_WORKSPACE_ENABLED` | `false` |
| `ENGINE_EMAIL_ENABLED` / `ENGINE_EMAIL_READ_ENABLED` | `false` |
| Shell-Sandbox | `false` (host does not allow namespaces) |

## Isolation

- read-only container root, `/data` and `/tmp` as tmpfs
- `cap_drop: ALL`, `no-new-privileges`, `pids_limit: 256`
- no source code mount, no Maven cache, no Docker socket
- only two bind-mounts:
  - `deploy/docker-secure/workspace` → `/data/workspace`
  - `deploy/docker-secure/home` → `/data/home`
- Log and LLM trace files are disabled; logs go to `docker logs`

## Difference from `qoc-secure-shell`

`qoc-secure` still has a workspace **and** a HOME. The variant
`qoc-secure-shell` (Port 8076) mounts only `/data/home`, so the shell cannot
reach other data paths.