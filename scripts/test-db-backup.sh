#!/usr/bin/env bash
# Smoke test for SQLite backup/restore scripts (no external services required).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
export ENGINE_DB_KIND=sqlite
export ENGINE_DB_PATH="$TMP/qoc.db"
export BACKUP_DIR="$TMP/backups"
printf 'original\n' > "$ENGINE_DB_PATH"
BACKUP="$("$ROOT/scripts/db-backup.sh")"
[[ -f "$BACKUP" ]] || { echo "backup file missing" >&2; exit 1; }
printf 'changed\n' > "$ENGINE_DB_PATH"
"$ROOT/scripts/db-restore.sh" "$BACKUP" --force >/dev/null
grep -q '^original$' "$ENGINE_DB_PATH" || { echo "restore did not restore content" >&2; exit 1; }
echo "db backup/restore smoke test passed"
