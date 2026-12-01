# GCP VM Deployment

This folder bundles the configuration and runbooks for operating QOC on a
GCP VM (native binary, systemd, nginx, Auth0/OIDC).

## Files

| File | Purpose |
|---|---|
| `vm.md` | Complete VM runbook (build, systemd, nginx, verification, rollback) |
| `gcp-auth0.sh` | Sets up Auth0/OIDC values, writes `/etc/qoc/env` and `/etc/qoc/ui-config.js`, calls `gcp-ssl.sh` |
| `gcp-auth0.env.example` | Template for `gcp-auth0.env` (gitignored) |
| `gcp-ssl.sh` | DNS/TLS/nginx setup (Certbot, reverse proxy, Basic/OIDC mode) |
| `nginx.conf` | Example nginx reverse proxy with `X-QOC-User` |
| `qoc-native.service` | systemd unit for the native binary |
| `qoc.service` | systemd unit for the JVM fat-jar (legacy) |
| `qoc-prepare.sh` | Creates data/workspace directories and sets ownership |
| `gcp-sandbox-setup.sh` | One-time shell sandbox setup (bubblewrap) on the VM |

## Order

```bash
cd qoc

# 1. Prepare Auth0 configuration
cp deploy/gcp-vm/gcp-auth0.env.example deploy/gcp-vm/gcp-auth0.env
# Adjust values in deploy/gcp-vm/gcp-auth0.env

set -a; . deploy/gcp-vm/gcp-auth0.env; set +a
./deploy/gcp-vm/gcp-auth0.sh check
./deploy/gcp-vm/gcp-auth0.sh apply
```

The complete procedure including binary build, systemd installation,
verification, and rollback is in `vm.md`.

## Notes

- `deploy/gcp-vm/gcp-auth0.env` and `deploy/gcp-vm/gcp-ssl.sh` are
  gitignored (local credentials or environment-specific TLS setup).
- `vm.md` is versioned as a runbook; local adjustments should be clearly
  marked.
- The scripts use `SCRIPT_DIR`, so they can be called from this folder.
- General Docker/image builds remain directly under `deploy/`.