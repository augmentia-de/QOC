#!/usr/bin/env bash
# Convenience launcher for the Idea-Loop app.
# Usage: ./run.sh [up|down|logs|debug]
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"
export ENV_FILE="$SCRIPT_DIR/.env.example"
exec "$REPO_ROOT/start-host.sh" "${1:-up}"
EOF
chmod +x /home/torsten/dev/my-projects/2oc/qoc/idea-loop-app/run.sh
