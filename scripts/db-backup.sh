#!/usr/bin/env bash
# Creates a database backup for the configured QOC storage backend.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BACKUP_DIR="${BACKUP_DIR:-$ROOT/backups}"
mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
KIND="${ENGINE_DB_KIND:-postgresql}"

case "${KIND,,}" in
  sqlite)
    SOURCE="${ENGINE_DB_PATH:-$ROOT/data/qoc.db}"
    [[ -f "$SOURCE" ]] || { echo "SQLite database not found: $SOURCE" >&2; exit 2; }
    TARGET="$BACKUP_DIR/qoc-$STAMP.db"
    cp -- "$SOURCE" "$TARGET"
    echo "$TARGET"
    ;;
  postgres|postgresql)
    : "${PGDATABASE:?PGDATABASE must be set for PostgreSQL backups}"
    command -v pg_dump >/dev/null 2>&1 || { echo "pg_dump not found" >&2; exit 2; }
    TARGET="$BACKUP_DIR/qoc-$STAMP.dump"
    pg_dump --format=custom --file="$TARGET" "$PGDATABASE"
    echo "$TARGET"
    ;;
  memory|file)
    echo "storage backend '$KIND' has no durable database backup" >&2
    exit 2
    ;;
  *)
    echo "unsupported database kind: $KIND" >&2
    exit 2
    ;;
esac
