#!/usr/bin/env bash
# Secure-mode host start script for E2E testing of Auth/OIDC, Guardrails, etc.
# Starts Keycloak on 8180 + QOC on 8091 with OIDC enabled and least-privilege permissions.
#
# Usage:
#   ./start-secure.sh [up|down|logs|keycloak-only]
#
#   up            - start Keycloak + QOC in secure mode (default)
#   down          - stop both
#   logs          - tail QOC log
#   keycloak-only - start only Keycloak (for manual QOC config)
#
# Prerequisites:
#   - Docker (for Keycloak)
#   - PostgreSQL on port 20000 (or set ENGINE_DATASOURCE_URL)
#   - deploy/.env with LLM/DB settings

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$SCRIPT_DIR"
QUARKUS_DIR="$REPO_ROOT/quarkus"
LOG_FILE="${LOG_DIR:-$REPO_ROOT/log}/qoc-secure.log"
PORT="${PORT:-8091}"
KEYCLOAK_PORT="${KEYCLOAK_PORT:-8180}"
KEYCLOAK_CONTAINER="${KEYCLOAK_CONTAINER:-keycloak-local}"
DEBUG_PORT="${DEBUG_PORT:-5006}"
DEBUG_ENABLED="${DEBUG_ENABLED:-false}"

# Load .env
if [ -f "$REPO_ROOT/deploy/.env" ]; then
    set -a
    . "$REPO_ROOT/deploy/.env"
    set +a
fi

# Rewrite host.docker.internal -> localhost
export ENGINE_DATASOURCE_URL="${ENGINE_DATASOURCE_URL//host.docker.internal/localhost}"
export QUARKUS_DATASOURCE_JDBC_URL="${QUARKUS_DATASOURCE_JDBC_URL//host.docker.internal/localhost}"

export ENGINE_LLM_LOG_PATH=../log/llm.log
export ENGINE_LLM_LOG_LIMIT_BYTES=200000

# Defaults
export ENGINE_MODEL_ID="${ENGINE_MODEL_ID:-deepseek-v4.1-flash}"
export ENGINE_WORKSPACE="${ENGINE_WORKSPACE:-$REPO_ROOT/workspace}"
export ENGINE_FACTORY_DATA_DIR="${ENGINE_FACTORY_DATA_DIR:-$REPO_ROOT/qoc-config}"
export ENGINE_DATA_DIR="${ENGINE_DATA_DIR:-$REPO_ROOT/data}"

# Resolve relative roots against the repository root (qoc/).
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
export ENGINE_STORAGE="${ENGINE_STORAGE:-postgres}"
export ENGINE_DB_KIND="${ENGINE_DB_KIND:-postgresql}"
export ENGINE_DB_DRIVER="${ENGINE_DB_DRIVER:-org.postgresql.Driver}"
export ENGINE_FLYWAY_LOCATIONS="${ENGINE_FLYWAY_LOCATIONS:-classpath:db/migration}"
export QUARKUS_FLYWAY_LOCATIONS="${QUARKUS_FLYWAY_LOCATIONS:-classpath:db/migration}"

# SECURE MODE: least-privilege (not allow-all)
export ENGINE_PERMISSION_DEFAULT="deny"
export ENGINE_PERMISSION_ASK_MODE="interactive"
export ENGINE_SHELL_SANDBOX_ENABLED="${ENGINE_SHELL_SANDBOX_ENABLED:-true}"

# Enable addons
export ENGINE_ADDON_WEB_ENABLED="true"
export ENGINE_WORKTREE_ENABLED="true"
export ENGINE_MEMORY_ENABLED="true"
export ENGINE_EMAIL_ENABLED="true"
export ENGINE_ADDON_SKILLS_ENABLED="true"
export ENGINE_ADDON_AGENT_AUTHORING_ENABLED="true"
export ENGINE_ADDON_QUESTION_ENABLED="true"
export ENGINE_ADDON_MCP_ENABLED="true"
export ENGINE_ADDON_SESSIONS_ENABLED="true"
export ENGINE_QUESTION_TIMEOUT_SECONDS="259200"
export ENGINE_PROVENANCE_ENABLED="true"
export ENGINE_DECISION_ENABLED="true"
export ENGINE_DATAPOLICY_ENABLED="true"
export ENGINE_LOG_JSON=false

# OIDC / Keycloak
export QOC_OIDC_ISSUER="http://localhost:${KEYCLOAK_PORT}/realms/qoc"
export QOC_OIDC_CLIENT_ID="qoc-engine"
export QOC_OIDC_CLIENT_SECRET="${QOC_OIDC_CLIENT_SECRET:-qoc-engine-secret}"
export QOC_OIDC_AUDIENCE="qoc-engine"
export QUARKUS_OIDC_ENABLED="true"
export QUARKUS_OIDC_AUTH_SERVER_URL="http://localhost:${KEYCLOAK_PORT}/realms/qoc"
export QUARKUS_OIDC_CLIENT_ID="qoc-engine"
export QUARKUS_OIDC_CREDENTIALS_SECRET="${QOC_OIDC_CLIENT_SECRET:-qoc-engine-secret}"
export QUARKUS_OIDC_TOKEN_ISSUER="http://localhost:${KEYCLOAK_PORT}/realms/qoc"
export QUARKUS_OIDC_TOKEN_AUDIENCE="qoc-engine"
export ENGINE_SECURITY_MODE="oidc"

export MAVEN_CONFIG="${MAVEN_CONFIG:-$HOME/.m2}"
export MAVEN_OPTS="${MAVEN_OPTS:--Duser.home=$HOME}"
export MAVEN_REPO="${MAVEN_REPO:-$HOME/.m2}"

mkdir -p "$(dirname "$LOG_FILE")"

ACTION="${1:-up}"

start_keycloak() {
    if docker ps --format '{{.Names}}' | grep -q "^${KEYCLOAK_CONTAINER}$"; then
        echo "Keycloak already running on port $KEYCLOAK_PORT"
        return 0
    fi
    if docker ps -a --format '{{.Names}}' | grep -q "^${KEYCLOAK_CONTAINER}$"; then
        echo "Starting existing Keycloak container..."
        docker start "$KEYCLOAK_CONTAINER"
    else
        echo "Starting Keycloak on port $KEYCLOAK_PORT..."
        docker run -d --name "$KEYCLOAK_CONTAINER" \
            -p "${KEYCLOAK_PORT}:8080" \
            -e KEYCLOAK_ADMIN=admin \
            -e KEYCLOAK_ADMIN_PASSWORD=admin \
            -e KC_HOSTNAME="http://localhost:${KEYCLOAK_PORT}" \
            -e KC_HOSTNAME_STRICT=false \
            -e KC_HTTP_ENABLED=true \
            -e KC_HEALTH_ENABLED=true \
            quay.io/keycloak/keycloak:26.0 start-dev --features=token-exchange \
            >/dev/null 2>&1
    fi
    echo "Waiting for Keycloak to be ready..."
    for i in $(seq 1 60); do
        if curl -sf "http://localhost:${KEYCLOAK_PORT}/health/ready" >/dev/null 2>&1; then
            echo "Keycloak is ready."
            # Run keycloak setup (realm, roles, clients, users)
            if [ -f "$REPO_ROOT/deploy/keycloak/setup-keycloak.sh" ]; then
                echo "Running Keycloak realm setup..."
                KEYCLOAK_URL="http://localhost:${KEYCLOAK_PORT}" bash "$REPO_ROOT/deploy/keycloak/setup-keycloak.sh" 2>&1 | tail -5
            fi
            if [ -f "$REPO_ROOT/deploy/keycloak/setup-viewer-user.sh" ]; then
                echo "Creating viewer user..."
                KEYCLOAK_URL="http://localhost:${KEYCLOAK_PORT}" bash "$REPO_ROOT/deploy/keycloak/setup-viewer-user.sh" 2>&1 | tail -5
            fi
            return 0
        fi
        sleep 2
    done
    echo "ERROR: Keycloak did not become ready within 120s"
    return 1
}

stop_keycloak() {
    if docker ps --format '{{.Names}}' | grep -q "^${KEYCLOAK_CONTAINER}$"; then
        echo "Stopping Keycloak..."
        docker stop "$KEYCLOAK_CONTAINER" >/dev/null 2>&1 || true
    fi
}

case "$ACTION" in
    up|debug)
        if [ "$ACTION" = "debug" ]; then
            DEBUG_ENABLED=true
        fi
        start_keycloak
        echo "Installing engine + workflow-runner into local Maven repo..."
        cd "$REPO_ROOT"
        mvn -q -pl engine,workflow-runner -am clean install -DskipTests -Djacoco.skip=true
        echo "Starting Quarkus dev mode on port $PORT (SECURE/OIDC mode)..."
        cd "$QUARKUS_DIR"
        DEBUG_ARGS=()
        if [ "$DEBUG_ENABLED" = "true" ]; then
            DEBUG_ARGS+=("-Ddebug=${DEBUG_PORT}")
            echo "JDWP remote debug enabled on port ${DEBUG_PORT}"
        fi
        nohup mvn quarkus:dev \
            -Dquarkus.dev-services.enabled=false \
            -Dquarkus.observability.enabled=false \
            -Dquarkus.http.host=0.0.0.0 \
            -Dquarkus.http.port="$PORT" \
            -Dquarkus.test.continuous-testing=disabled \
            -Dmaven.test.skip=true \
            -Dquarkus.oidc.enabled=true \
            -Dquarkus.oidc.auth-server-url="http://localhost:${KEYCLOAK_PORT}/realms/qoc" \
            -Dquarkus.oidc.client-id="qoc-engine" \
            -Dquarkus.oidc.credentials.secret="${QOC_OIDC_CLIENT_SECRET:-qoc-engine-secret}" \
            -Dquarkus.oidc.token.issuer="http://localhost:${KEYCLOAK_PORT}/realms/qoc" \
            -Dquarkus.oidc.token.audience="qoc-engine" \
            -Dengine.security.mode="oidc" \
            -Dengine.permission.default="deny" \
            "${DEBUG_ARGS[@]}" \
            > "$LOG_FILE" 2>&1 &
        echo "PID: $!"
        echo "Logs: $LOG_FILE"
        echo "QOC UI: http://localhost:$PORT"
        echo "Keycloak Admin: http://localhost:${KEYCLOAK_PORT}/admin (admin/admin)"
        echo "Keycloak Realm: http://localhost:${KEYCLOAK_PORT}/realms/qoc"
        if [ "$DEBUG_ENABLED" = "true" ]; then
            echo "Debug: localhost:${DEBUG_PORT} (JDWP, suspend=n)"
        fi
        ;;
    down)
        pkill -f "quarkus.http.port=$PORT" 2>/dev/null || true
        stop_keycloak
        echo "Stopped secure instance on port $PORT."
        ;;
    logs)
        tail -f "$LOG_FILE"
        ;;
    keycloak-only)
        start_keycloak
        echo "Keycloak started. Configure QOC manually with:"
        echo "  QUARKUS_OIDC_ENABLED=true QOC_OIDC_ISSUER=http://localhost:${KEYCLOAK_PORT}/realms/qoc ./start-host.sh up"
        ;;
    *)
        echo "Usage: $0 [up|down|logs|keycloak-only]"
        echo "  DEBUG_ENABLED=true DEBUG_PORT=5006 $0 up   # enable JDWP remote debug"
        exit 2
        ;;
esac
