#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# Load .env if exists
if [[ -f "$SCRIPT_DIR/.env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source "$SCRIPT_DIR/.env"
  set +a
fi

# Defaults (the ENGINE_* contract is mapped to engine.* by the host)
export ENGINE_WORKSPACE="${ENGINE_WORKSPACE:-$SCRIPT_DIR/workspace}"
export LOG_DIR="${LOG_DIR:-$SCRIPT_DIR/log}"
export HOME="${QOC_HOME:-$SCRIPT_DIR/.home}"
export QOC_PORT="${QOC_PORT:-8007}"

# Database: QOC_DB_URL wins, the former Quarkus variable is accepted as fallback.
if [[ -z "${QOC_DB_URL:-}" && -n "${QUARKUS_DATASOURCE_JDBC_URL:-}" ]]; then
  export QOC_DB_URL="$QUARKUS_DATASOURCE_JDBC_URL"
fi
if [[ "${QOC_DB_URL:-}" == jdbc:sqlite:* ]]; then
  echo "SQLite is not supported by the Spring host (see docs/plans/active/spring-migration.md)." >&2
  exit 2
fi
export QOC_DB_URL="${QOC_DB_URL:-jdbc:postgresql://localhost:5432/qoc}"
export QOC_DB_USER="${QOC_DB_USER:-${QUARKUS_DATASOURCE_USERNAME:-qoc}}"
export QOC_DB_PASSWORD="${QOC_DB_PASSWORD:-${QUARKUS_DATASOURCE_PASSWORD:-qoc}}"

JAR="${QOC_HOST_JAR:-$SCRIPT_DIR/qoc-spring-host/target/qoc-spring-host-1.0.0-SNAPSHOT.jar}"
if [[ ! -f "$JAR" ]]; then
  echo "Host jar not found: $JAR" >&2
  echo "Build it with: mvn -pl qoc-spring-host -am package -DskipTests" >&2
  exit 1
fi

mkdir -p "$ENGINE_WORKSPACE" "$LOG_DIR" "$HOME"

echo "Starting qoc (Spring host):"
echo "  WORKSPACE=$ENGINE_WORKSPACE"
echo "  DB=$QOC_DB_URL"
echo "  PORT=$QOC_PORT"
exec java ${JAVA_OPTS:-} -jar "$JAR" \
  --server.port="$QOC_PORT" \
  --spring.datasource.url="$QOC_DB_URL" \
  --spring.datasource.username="$QOC_DB_USER" \
  --spring.datasource.password="$QOC_DB_PASSWORD"
