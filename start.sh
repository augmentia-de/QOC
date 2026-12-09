#!/usr/bin/env bash
# Startet das qoc-Engine-Demo mit der lokalen .env-Konfiguration.
set -euo pipefail

cd "$(dirname "$0")"

if [ -f .env ]; then
    set -a
    # shellcheck disable=SC1091
    . ./.env
    set +a
fi

# LLM-Konfiguration aus .env (OpenAI-kompatibel) in die Engine-Variablen
# translate, unless explicitly set.
: "${ENGINE_PROVIDER_SCRIPTED:=false}"
export ENGINE_PROVIDER_SCRIPTED

if [ -z "${ENGINE_PROVIDER_URL:-}" ] && [ -n "${OPENAI_BASE_URL:-}" ]; then
    # Remove trailing slash, then append /chat/completions.
    base="${OPENAI_BASE_URL%/}"
    export ENGINE_PROVIDER_URL="${base}/chat/completions"
fi

if [ -z "${ENGINE_PROVIDER_API_KEY:-}" ] && [ -n "${OPENAI_API_KEY:-}" ]; then
    export ENGINE_PROVIDER_API_KEY="$OPENAI_API_KEY"
fi

if [ -z "${ENGINE_MODEL_ID:-}" ] && [ -n "${OPENAI_MODEL:-}" ]; then
    export ENGINE_MODEL_ID="$OPENAI_MODEL"
fi

export OPENAI_API_KEY="${OPENAI_API_KEY:-${ENGINE_PROVIDER_API_KEY:-}}"
# Workspace from .env (ENGINE_WORKSPACE or WORKSPACE/OPENCODE_WORKSPACE/PROJECT_DIR).
# Relative paths (./... or ../...) are resolved against the project root (qoc/).
# Default is ./workspace, not the repository root: the agent must not edit the
# build tree (pom.xml, quarkus/) just because no workspace was configured.
if [ -z "${ENGINE_WORKSPACE:-}" ]; then
    if [ -n "${WORKSPACE:-}" ]; then
        ENGINE_WORKSPACE="$WORKSPACE"
    elif [ -n "${OPENCODE_WORKSPACE:-}" ]; then
        ENGINE_WORKSPACE="$OPENCODE_WORKSPACE"
    elif [ -n "${PROJECT_DIR:-}" ]; then
        ENGINE_WORKSPACE="$PROJECT_DIR"
    else
        ENGINE_WORKSPACE="workspace"
    fi
fi
case "$ENGINE_WORKSPACE" in
    /*) : ;;
    *) ENGINE_WORKSPACE="$(cd "$(dirname "$0")" && pwd)/${ENGINE_WORKSPACE#./}" ;;
esac
mkdir -p "$ENGINE_WORKSPACE"
export ENGINE_WORKSPACE
export OPENCODE_SERVER_PASSWORD="${OPENCODE_SERVER_PASSWORD:-}"

echo "Engine-Konfiguration:"
echo "  Provider:  ${ENGINE_PROVIDER_URL:-<skripted>}"
echo "  Modell:    ${ENGINE_MODEL_ID:-<default>}"
echo "  Workspace: ${ENGINE_WORKSPACE}"
echo "  Auth:      $([ -n "$OPENCODE_SERVER_PASSWORD" ] && echo 'basic (opencode)' || echo 'aus (nur loopback)')"
echo
# Logs by default into project ./log (absolute), so the folder is predictable.
: "${LOG_DIR:=$PWD/log}"
export LOG_DIR
# Writable data root for file/sqlite stores (absolute, outside the build tree).
: "${ENGINE_DATA_DIR:=$PWD/data}"
mkdir -p "$ENGINE_DATA_DIR"
export ENGINE_DATA_DIR
# Resolve the read-only config root the same way.
if [ -n "${ENGINE_FACTORY_DATA_DIR:-}" ]; then
    case "$ENGINE_FACTORY_DATA_DIR" in
        /*) : ;;
        *) ENGINE_FACTORY_DATA_DIR="$PWD/${ENGINE_FACTORY_DATA_DIR#./}" ;;
    esac
    export ENGINE_FACTORY_DATA_DIR
fi

# Remote debug for IntelliJ (JVM debug). Default port 5005; overridable via DEBUG_PORT=...
: "${DEBUG_PORT:=5005}"
echo "Remote-Debug: localhost:${DEBUG_PORT} (suspend=n)"

# DB-Backend (postgresql/sqlite) und zugehoerige Flyway-Migrationen.
: "${ENGINE_DB_KIND:=postgresql}"
export ENGINE_DB_KIND
if [ "$ENGINE_DB_KIND" = "sqlite" ]; then
    : "${ENGINE_DB_DRIVER:=org.sqlite.JDBC}"
    : "${ENGINE_DB_PATH:=$PWD/data/qoc.db}"
    mkdir -p "$(dirname "$ENGINE_DB_PATH")"
    : "${ENGINE_FLYWAY_LOCATIONS:=classpath:db/migration-sqlite}"
    export QUARKUS_DATASOURCE_JDBC_URL="jdbc:sqlite:${ENGINE_DB_PATH}"
else
    : "${ENGINE_DB_DRIVER:=}"
    : "${ENGINE_DB_PATH:=}"
    : "${ENGINE_FLYWAY_LOCATIONS:=classpath:db/migration}"
    export QUARKUS_DATASOURCE_JDBC_URL="jdbc:postgresql://${ENGINE_DB_HOST:-localhost}:${ENGINE_DB_PORT:-20000}/${ENGINE_DB_NAME:-qoc}"
fi
export ENGINE_DB_DRIVER ENGINE_DB_PATH ENGINE_FLYWAY_LOCATIONS
export QUARKUS_FLYWAY_LOCATIONS="$ENGINE_FLYWAY_LOCATIONS"
echo "Starte Quarkus-Dev-Modus ..."
# Default HTTP port (overridable via QUARKUS_HTTP_PORT / PORT).
: "${QUARKUS_HTTP_PORT:=8007}"
export QUARKUS_HTTP_PORT
echo "HTTP port: ${QUARKUS_HTTP_PORT}"

exec mvn -pl quarkus quarkus:dev -Ddebug="${DEBUG_PORT}" -Dquarkus.http.port="${QUARKUS_HTTP_PORT}" "$@"