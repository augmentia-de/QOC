#!/usr/bin/env bash
# Restores a QOC database backup. Requires --force for safety.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ $# -lt 1 ]]; then
  echo "usage: $0 <backup-file> [--force]" >&2
  exit 2
fi
BACKUP="$1"
FORCE="${2:-}"
[[ -f "$BACKUP" ]] || { echo "backup not found: $BACKUP" >&2; exit 2; }
if [[ "$FORCE" != "--force" ]]; then
  echo "refusing to overwrite live data without --force" >&2
  exit 2
fi
KIND="${ENGINE_DB_KIND:-postgresql}"
case "${KIND,,}" in
  sqlite)
    TARGET="${ENGINE_DB_PATH:-$ROOT/data/qoc.db}"
    mkdir -p "$(dirname "$TARGET")"
    cp -- "$BACKUP" "$TARGET"
    echo "restored SQLite database to $TARGET"
    ;;
  postgres|postgresql)
    : "${PGDATABASE:?PGDATABASE must be set for PostgreSQL restores}"
    command -v pg_restore >/dev/null 2>&1 || { echo "pg_restore not found" >&2; exit 2; }
    pg_restore --clean --if-exists --dbname="$PGDATABASE" "$BACKUP"
    echo "restored PostgreSQL database $PGDATABASE"
    ;;
  *)
    echo "unsupported database kind: $KIND" >&2
    exit 2
    ;;
esac
