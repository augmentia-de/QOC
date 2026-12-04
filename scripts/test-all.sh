#!/usr/bin/env bash
# Backwards-compatible wrapper for the unified build helper.
# Usage: ./scripts/test-all.sh [--clean] [--skip-jacoco]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
exec "$SCRIPT_DIR/build.sh" test "$@"
