#!/usr/bin/env bash
# Convenience launcher for the Idea-Loop app.
# Usage: ./run.sh [up|down|logs|debug]
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$REPO_ROOT"

# Prefer a local .env; fall back to the checked-in template for a first start.
if [[ -z "${ENV_FILE:-}" ]]; then
  if [[ -f "$SCRIPT_DIR/.env" ]]; then
    ENV_FILE="$SCRIPT_DIR/.env"
  else
    ENV_FILE="$SCRIPT_DIR/.env.example"
    echo "warning: using $ENV_FILE; copy it to .env and set OPENAI_API_KEY." >&2
  fi
fi
export ENV_FILE

exec "$REPO_ROOT/start-host.sh" "${1:-up}"
