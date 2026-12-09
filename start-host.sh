#!/usr/bin/env bash
# Host-based JVM start script mirroring docker-dev-native configuration.
# Runs Quarkus in dev mode on the host (no Docker, no native build).
#
# Usage:
#   ./start-host.sh [up|down|logs|debug] [profile]
#   PROFILE=chat ./start-host.sh up
#
#   Profiles for this host script: chat, factory, inmemory, team-chat,
#   team-factory. The profile supplies non-secret defaults from its
#   .env.example; deploy/.env and ENV_FILE still override secrets/paths.
#
#   up     - build & start (default)
#   debug  - build & start with JDWP remote debugging enabled (port $DEBUG_PORT, default 5005)
#   down   - stop the running instance
#   logs   - tail the host log
#
# Remote debugging:
#   DEBUG_ENABLED=true ./start-host.sh up
#   DEBUG_PORT=5006 DEBUG_ENABLED=true ./start-host.sh up
#   ./start-host.sh debug
#   Then attach your IDE to localhost:$DEBUG_PORT (suspend=n).
#
# Optional team module:
#   TEAM_ENABLED=true ./start-host.sh up
#   Builds qoc-team-api/impl/extension with -Pteam,addons-full and sets
#   QOC_TEAM_ENABLED=true. Default is the API-only build with teams disabled.
#
# Reads LLM/DB settings from deploy/.env (gitignored). host.docker.internal
# is rewritten to localhost for host execution.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$SCRIPT_DIR"
QUARKUS_DIR="$REPO_ROOT/quarkus"

ACTION="up"
if [ "$#" -gt 0 ]; then
    case "$1" in
        up|down|logs|debug) ACTION="$1"; shift ;;
    esac
fi
PROFILE="${PROFILE:-${1:-team-factory}}"

PROFILE_DIR=""
if [ -n "$PROFILE" ]; then
    case "$PROFILE" in
        chat|factory|inmemory|team-chat|team-factory)
            PROFILE_DIR="$REPO_ROOT/run/config/profiles/$PROFILE"
            ;;
        *)
            echo "Unknown profile: $PROFILE" >&2
            echo "Use one of: chat, factory, inmemory, team-chat, team-factory" >&2
            exit 2
            ;;
    esac
fi

# Load .env
if [ -f "$REPO_ROOT/deploy/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$REPO_ROOT/deploy/.env"
    set +a
fi

# Optional: load an additional env file (e.g. an app bundle's .env)
if [ -n "${ENV_FILE:-}" ] && [ -f "$ENV_FILE" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$ENV_FILE"
    set +a
fi

# Load non-secret profile defaults last so the profile controls its own
# switches (factory, workflows, storage, port). Secrets, DB URLs and DB
# identities stay from deploy/.env / ENV_FILE / the environment.
if [ -n "$PROFILE_DIR" ] && [ -f "$PROFILE_DIR/.env.example" ]; then
    PROFILE_ENV_TMP="$(mktemp)"
    awk -F= '
        /^[[:space:]]*#/ || /^[[:space:]]*$/ { next }
        {
            key=$1
            sub(/^[[:space:]]*(export[[:space:]]+)?/, "", key)
            sub(/[[:space:]]+$/, "", key)
            if (key ~ /(PASSWORD|SECRET|TOKEN|API_KEY|APIKEY)/) next
            if (key ~ /^(QUARKUS_DATASOURCE_JDBC_URL|QUARKUS_DATASOURCE_USERNAME|ENGINE_DATASOURCE_URL|ENGINE_DB_USER|ENGINE_DB_HOST|ENGINE_DB_PORT|ENGINE_DB_NAME|ENGINE_DB_PATH)$/) next
            print
        }
    ' "$PROFILE_DIR/.env.example" > "$PROFILE_ENV_TMP"
    set -a
    # shellcheck disable=SC1090
    . "$PROFILE_ENV_TMP"
    set +a
    rm -f "$PROFILE_ENV_TMP"
fi

# Now resolve defaults that may have been overridden by the env files
LOG_FILE="${LOG_DIR:-$REPO_ROOT/log}/qoc-host.log"
PORT="${PORT:-${QUARKUS_HTTP_PORT:-8090}}"
DEBUG_PORT="${DEBUG_PORT:-5005}"
DEBUG_ENABLED="${DEBUG_ENABLED:-false}"

# Rewrite host.docker.internal -> localhost for host execution
export ENGINE_DATASOURCE_URL="${ENGINE_DATASOURCE_URL//host.docker.internal/localhost}"
export QUARKUS_DATASOURCE_JDBC_URL="${QUARKUS_DATASOURCE_JDBC_URL//host.docker.internal/localhost}"

export ENGINE_LLM_LOG_PATH=../log/llm.log
export ENGINE_LLM_LOG_LIMIT_BYTES=200000

# Defaults for host runs (profile values may override switches, not the workspace).
export ENGINE_MODEL_ID="${ENGINE_MODEL_ID:-deepseek-v4.1-flash}"
# Single host workspace for every profile. Profiles do not override it.
export ENGINE_WORKSPACE="${ENGINE_WORKSPACE:-$REPO_ROOT/workspace}"
export ENGINE_FACTORY_DATA_DIR="${ENGINE_FACTORY_DATA_DIR:-$REPO_ROOT/qoc-config}"
# Writable data root for file/sqlite stores. Profiles may pick a subdirectory
# (factory -> data/factory, team-factory -> data/team-factory).
export ENGINE_DATA_DIR="${ENGINE_DATA_DIR:-$REPO_ROOT/data}"

# Resolve relative roots against the repository root (qoc/), never against the
# Maven module directory.
resolve_repo_path() {
    case "$1" in
        /*) printf '%s' "$1" ;;
        *) printf '%s/%s' "$REPO_ROOT" "${1#./}" ;;
    esac
}
for var in ENGINE_WORKSPACE ENGINE_FACTORY_DATA_DIR ENGINE_QOC_CONFIG_DIR \
           ENGINE_DATA_DIR ENGINE_WORKFLOW_STORAGE_DIR ENGINE_AGENT_STORAGE_DIR ENGINE_UI_DIR; do
    val="${!var:-}"
    if [ -n "$val" ]; then
        printf -v "$var" '%s' "$(resolve_repo_path "$val")"
        export "$var"
    fi
done
mkdir -p "$ENGINE_WORKSPACE" "$ENGINE_DATA_DIR"
# Development host: qoc-config/agents is authoritative, so prompt edits take
# effect on restart without deleting rows from the agent store.
export ENGINE_AGENT_IMPORT_OVERWRITE="${ENGINE_AGENT_IMPORT_OVERWRITE:-true}"
export ENGINE_WORKFLOW_IMPORT_OVERWRITE="${ENGINE_WORKFLOW_IMPORT_OVERWRITE:-true}"
export ENGINE_STORAGE="${ENGINE_STORAGE:-postgres}"
export ENGINE_DB_KIND="${ENGINE_DB_KIND:-postgresql}"
export ENGINE_DB_DRIVER="${ENGINE_DB_DRIVER:-org.postgresql.Driver}"
export ENGINE_FLYWAY_LOCATIONS="${ENGINE_FLYWAY_LOCATIONS:-classpath:db/migration}"
export QUARKUS_FLYWAY_LOCATIONS="${QUARKUS_FLYWAY_LOCATIONS:-classpath:db/migration}"
# Local host default: allow-all for convenience. Set ENGINE_PERMISSION_DEFAULT
# to least-privilege (and ask-mode=deny) in .env for a hardened run.
export ENGINE_PERMISSION_DEFAULT="${ENGINE_PERMISSION_DEFAULT:-allow-all}"
export ENGINE_PERMISSION_ASK_MODE="${ENGINE_PERMISSION_ASK_MODE:-interactive}"
# This host lacks unprivileged user namespaces, so bwrap cannot run.
export ENGINE_SHELL_SANDBOX_ENABLED="${ENGINE_SHELL_SANDBOX_ENABLED:-true}"

# Workflow HTTP egress guard (rest_call / node_http_request). Public HTTP(S)
# stays allowed. Private/loopback targets need an explicit allowlist or the
# opt-in below for a trusted network.
export ENGINE_HTTP_EGRESS_ENABLED="${ENGINE_HTTP_EGRESS_ENABLED:-true}"
export ENGINE_HTTP_EGRESS_ALLOW_PRIVATE="${ENGINE_HTTP_EGRESS_ALLOW_PRIVATE:-false}"
export ENGINE_HTTP_EGRESS_ALLOWED_HOSTS="${ENGINE_HTTP_EGRESS_ALLOWED_HOSTS:-}"
export ENGINE_HTTP_EGRESS_REQUIRE_TLS="${ENGINE_HTTP_EGRESS_REQUIRE_TLS:-false}"

# Enable all optional addons/tools for host runs
export ENGINE_ADDON_WEB_ENABLED="${ENGINE_ADDON_WEB_ENABLED:-true}"
export ENGINE_WORKTREE_ENABLED="${ENGINE_WORKTREE_ENABLED:-true}"
export ENGINE_MEMORY_ENABLED="${ENGINE_MEMORY_ENABLED:-true}"
export ENGINE_EMAIL_ENABLED="${ENGINE_EMAIL_ENABLED:-true}"
export ENGINE_ADDON_SKILLS_ENABLED="${ENGINE_ADDON_SKILLS_ENABLED:-true}"
# Runtime skill discovery: qoc-config/skills is the shared catalog for chat
# agents and workflow agents. Workspace-only would hide it, so it stays off.
# Per-agent tool allowlists still decide whether an agent can call
# skill/skill_list; the catalog itself is global.
export ENGINE_SKILLS_ENABLED="${ENGINE_SKILLS_ENABLED:-true}"
export ENGINE_SKILLS_WORKSPACE_ONLY="${ENGINE_SKILLS_WORKSPACE_ONLY:-false}"
export ENGINE_SKILLS_LOAD_WORKSPACE="${ENGINE_SKILLS_LOAD_WORKSPACE:-true}"
export ENGINE_SKILLS_LOAD_GLOBAL="${ENGINE_SKILLS_LOAD_GLOBAL:-false}"
export ENGINE_SKILLS_LOAD_QOC_CONFIG="${ENGINE_SKILLS_LOAD_QOC_CONFIG:-true}"
export ENGINE_QOC_CONFIG_DIR="${ENGINE_QOC_CONFIG_DIR:-${ENGINE_FACTORY_DATA_DIR:-$REPO_ROOT/qoc-config}}"
export ENGINE_ADDON_AGENT_AUTHORING_ENABLED="${ENGINE_ADDON_AGENT_AUTHORING_ENABLED:-true}"
export ENGINE_ADDON_QUESTION_ENABLED="${ENGINE_ADDON_QUESTION_ENABLED:-true}"
export ENGINE_ADDON_MCP_ENABLED="${ENGINE_ADDON_MCP_ENABLED:-true}"
export ENGINE_ADDON_SESSIONS_ENABLED="${ENGINE_ADDON_SESSIONS_ENABLED:-true}"
export ENGINE_QUESTION_TIMEOUT_SECONDS="${ENGINE_QUESTION_TIMEOUT_SECONDS:-259200}"
export ENGINE_PROVENANCE_ENABLED="${ENGINE_PROVENANCE_ENABLED:-true}"
export ENGINE_DECISION_ENABLED="${ENGINE_DECISION_ENABLED:-true}"
export ENGINE_DATAPOLICY_ENABLED="${ENGINE_DATAPOLICY_ENABLED:-true}"
export ENGINE_LOG_JSON="${ENGINE_LOG_JSON:-false}"
# Optional team module. The default build contains only qoc-team-api; the
# implementation and Quarkus extension are added by the team Maven profile.
TEAM_ENABLED="${TEAM_ENABLED:-false}"
TEAM_MAVEN_PROFILE=()
if [ "$TEAM_ENABLED" = "true" ]; then
    TEAM_MAVEN_PROFILE=("-Pteam,addons-full")
    export QOC_TEAM_ENABLED="${QOC_TEAM_ENABLED:-true}"
else
    export QOC_TEAM_ENABLED="${QOC_TEAM_ENABLED:-false}"
fi
export MAVEN_CONFIG="${MAVEN_CONFIG:-$HOME/.m2}"
export MAVEN_OPTS="${MAVEN_OPTS:--Duser.home=$HOME}"
export MAVEN_REPO="${MAVEN_REPO:-$HOME/.m2}"

mkdir -p "$(dirname "$LOG_FILE")"

case "$ACTION" in
    up|debug)
        if [ "$ACTION" = "debug" ]; then
            DEBUG_ENABLED=true
        fi
        echo "Installing engine + workflow-runner into local Maven repo..."
        cd "$REPO_ROOT"
        mvn -q "${TEAM_MAVEN_PROFILE[@]}" -pl quarkus -am clean install -DskipTests -Djacoco.skip=true
        echo "Starting Quarkus dev mode on port $PORT (profile=${PROFILE:-default}, team=$TEAM_ENABLED)..."
        echo "Workspace: $ENGINE_WORKSPACE"
        cd "$QUARKUS_DIR"
        # Remote debugging (JDWP): enabled via DEBUG_ENABLED=true or 'debug' action
        DEBUG_ARGS=()
        if [ "$DEBUG_ENABLED" = "true" ]; then
            DEBUG_ARGS+=("-Ddebug=${DEBUG_PORT}")
            echo "JDWP remote debug enabled on port ${DEBUG_PORT} (suspend=n)."
            echo "Attach your IDE to localhost:${DEBUG_PORT}"
        fi
        nohup mvn "${TEAM_MAVEN_PROFILE[@]}" quarkus:dev \
            -Dquarkus.dev-services.enabled=false \
            -Dquarkus.observability.enabled=false \
            -Dquarkus.http.host=0.0.0.0 \
            -Dquarkus.http.port="$PORT" \
            -Dquarkus.test.continuous-testing=disabled \
            -Dmaven.test.skip=true \
            "${DEBUG_ARGS[@]}" \
            > "$LOG_FILE" 2>&1 &
        echo "PID: $!"
        echo "Logs: $LOG_FILE"
        echo "UI: http://localhost:$PORT"
        if [ "${QOC_WORKFLOWS_ENABLED:-true}" != "false" ]; then
            echo "Workflow UI: http://localhost:$PORT/workflow/"
        else
            echo "Workflow UI: disabled (qoc.workflows.enabled=false)"
        fi
        if [ "$DEBUG_ENABLED" = "true" ]; then
            echo "Debug: localhost:${DEBUG_PORT} (JDWP, suspend=n)"
        fi
        ;;
    down)
        pkill -f "quarkus.http.port=$PORT" 2>/dev/null || true
        echo "Stopped instance on port $PORT."
        ;;
    logs)
        tail -f "$LOG_FILE"
        ;;
    *)
        echo "Usage: $0 [up|down|logs|debug] [profile]"
        echo "  Profiles: chat, factory, inmemory, team-chat, team-factory"
        echo "  PROFILE=chat $0 up"
        echo "  DEBUG_ENABLED=true DEBUG_PORT=5005 $0 up   # enable JDWP remote debug"
        exit 2
        ;;
esac