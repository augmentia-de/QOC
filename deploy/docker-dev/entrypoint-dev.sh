#!/bin/sh
# Dev entrypoint (JVM, no hot reload).
#
# Builds a Quarkus fast-jar and runs it. No dev mode, no hot reload, no
# continuous testing. The configuration mirrors start-host.sh:
#   - same storage / DB / permission / logging defaults
#   - qoc-config is the single external configuration root
#     (factory data, workflows, agents, guardrails, permissions, templates)
#
# DEV_JVM_REBUILD:
#   auto   (default) rebuild when the runner is missing or sources are newer
#   always          always rebuild on container start
#   never           never rebuild; fail if no runner exists
#
# DEV_JVM_DEBUG:
#   true/false (default false). Enables JDWP on *:5006 (suspend=n).
set -eu

umask 000

APP_DIR="${APP_DIR:-/app}"
M2_REPO="${MAVEN_REPO:-$HOME/.m2}"
M2_LOCAL="${M2_REPO}/repository"
RUNNER_JAR="$APP_DIR/quarkus/target/quarkus-app/quarkus-run.jar"
REBUILD="${DEV_JVM_REBUILD:-auto}"

# --- Configuration mirrored from start-host.sh ---------------------------
# Defaults only apply when the container environment / .env does not set them.
export ENGINE_MODEL_ID="${ENGINE_MODEL_ID:-deepseek-v4.1-flash}"
export ENGINE_WORKSPACE="${ENGINE_WORKSPACE:-$APP_DIR}"
export ENGINE_FACTORY_DATA_DIR="${ENGINE_FACTORY_DATA_DIR:-/data/qoc-config}"
export ENGINE_STORAGE="${ENGINE_STORAGE:-postgres}"
export ENGINE_DB_KIND="${ENGINE_DB_KIND:-postgresql}"
export ENGINE_DB_DRIVER="${ENGINE_DB_DRIVER:-org.postgresql.Driver}"
export ENGINE_FLYWAY_LOCATIONS="${ENGINE_FLYWAY_LOCATIONS:-classpath:db/migration}"
export QUARKUS_FLYWAY_LOCATIONS="${QUARKUS_FLYWAY_LOCATIONS:-$ENGINE_FLYWAY_LOCATIONS}"
export ENGINE_PERMISSION_DEFAULT="${ENGINE_PERMISSION_DEFAULT:-allow-all}"
export ENGINE_PERMISSION_ASK_MODE="${ENGINE_PERMISSION_ASK_MODE:-interactive}"
export ENGINE_SHELL_SANDBOX_ENABLED="${ENGINE_SHELL_SANDBOX_ENABLED:-false}"
export ENGINE_LOG_JSON="${ENGINE_LOG_JSON:-false}"
export ENGINE_LLM_LOG_PATH="${ENGINE_LLM_LOG_PATH:-/data/log/llm.log}"
export ENGINE_LLM_LOG_LIMIT_BYTES="${ENGINE_LLM_LOG_LIMIT_BYTES:-200000}"
export QUARKUS_HTTP_HOST="${QUARKUS_HTTP_HOST:-0.0.0.0}"
export QUARKUS_HTTP_PORT="${QUARKUS_HTTP_PORT:-8080}"

cd "$APP_DIR"

sources_newer_than() {
    reference="$1"
    [ -n "$reference" ] || return 1
    [ -n "$(find \
        engine/src/main/java engine/src/main/resources \
        engine-addons/*/src/main/java engine-addons/*/src/main/resources \
        workflow-runner/src/main/java workflow-runner/src/main/resources \
        quarkus/src/main/java quarkus/src/main/resources \
        pom.xml */pom.xml engine-addons/*/pom.xml \
        -newer "$reference" -print -quit 2>/dev/null)" ]
}

build_jvm() {
    echo "[dev-jvm] building fast-jar (no hot reload)..."
    mvn -B -pl quarkus -am package \
        -DskipTests \
        -Djacoco.skip=true \
        -Dmaven.repo.local="$M2_LOCAL"
}

case "$REBUILD" in
    always)
        build_jvm
        ;;
    auto)
        if [ ! -f "$RUNNER_JAR" ] || sources_newer_than "$RUNNER_JAR"; then
            build_jvm
        fi
        ;;
    never)
        ;;
    *)
        echo "[dev-jvm] invalid DEV_JVM_REBUILD='$REBUILD' (use auto|always|never)" >&2
        exit 2
        ;;
esac

if [ ! -f "$RUNNER_JAR" ]; then
    echo "[dev-jvm] no fast-jar found at $RUNNER_JAR" >&2
    echo "[dev-jvm] set DEV_JVM_REBUILD=always or check the build output" >&2
    exit 1
fi

JAVA_OPTS="${JAVA_OPTS:-}"
if [ "${DEV_JVM_DEBUG:-false}" = "true" ]; then
    JAVA_OPTS="$JAVA_OPTS -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5006"
fi

echo "[dev-jvm] workspace=$ENGINE_WORKSPACE"
echo "[dev-jvm] factory-data=$ENGINE_FACTORY_DATA_DIR"
echo "[dev-jvm] storage=$ENGINE_STORAGE db=$ENGINE_DB_KIND"
echo "[dev-jvm] http=$QUARKUS_HTTP_HOST:$QUARKUS_HTTP_PORT"
echo "[dev-jvm] starting $RUNNER_JAR"

# shellcheck disable=SC2086
exec java $JAVA_OPTS -jar "$RUNNER_JAR"
