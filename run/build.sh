#!/usr/bin/env bash
# QOC build helper.
#
# Without arguments this prints every supported variant and option.
# Every listed variant/option is implemented below.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
QOC_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$QOC_DIR"

MVN="${MVN:-mvn}"
NPM="${NPM:-npm}"
DOCKER="${DOCKER:-docker}"
NATIVE_BUILDER_IMAGE="${QOC_NATIVE_BUILDER_IMAGE:-qoc-engine:dev-native}"

usage() {
    cat <<'EOF'
QOC Build-Helfer

Aufruf:
  ./run/build.sh                     # diese Hilfe
  ./run/build.sh <variante> [optionen]
  ./run/build.sh [optionen]          # Variante "jvm" (Standard)

  Beispiele:
    ./run/build.sh engine-only
    ./run/build.sh engine-only-native-core --clean
    ./run/build.sh native-full --docker-native --native-xmx=12g
    ./run/build.sh jvm --frontend --skip-jacoco
    ./run/build.sh test-host

Varianten:
  jvm                         Full-App als JVM-Fast-Jar (Standard)
  engine-only                 Engine-only JVM ohne workflow-runner/Workflow-UI
  native-core                 Full-App native, Core-Addons
  native-standard             Full-App native, Standard-Addons
  native-full                 Full-App native, alle Addons
  engine-only-native-core     Engine-only native, Core-Addons
  engine-only-native-standard Engine-only native, Standard-Addons
  engine-only-native-full     Engine-only native, alle Addons
  test                        Komplette Maven-Testsuite
  test-engine                 Engine-Tests
  test-host                   Spring-Host-Tests inkl. Abhängigkeiten
  test-ui                     React/Vitest-Tests
  ui                          React-UI bauen und in Quarkus kopieren
  coverage                    Engine-Tests + Coverage-Prüfung
  clean                       Maven clean + UI-dist entfernen
  install                     Full-App lokal installieren
  verify                      Maven verify (Tests + Coverage)
  help                        Diese Hilfe

Optionen:
  --skip-tests                Tests überspringen (nur JVM-/Install-Builds;
                              native Builds überspringen Tests immer)
  --skip-jacoco               JaCoCo überspringen
  --frontend                  React-UI vor dem Packaging neu bauen/kopieren
  --clean                     Vor dem Build "clean" ausführen
  --docker-native             Native Build im Mandrel-Docker-Image ausführen
                              (nur native Varianten; baut das Image bei Bedarf)
  --native-xmx=SIZE           Native-Image-Heap (Standard: 8g)
  --dry-run                   Nur den auszuführenden Befehl anzeigen
  -h, --help                  Diese Hilfe

Hinweise:
  * Engine-only lässt workflow-runner, Workflow-APIs und Workflow-UI weg,
    behält aber Core-HITL (Fragen + Tool-Permissions).
  * Packaging- und Install-Builds laufen immer mit "clean", damit beim Wechsel
    zwischen Full und Engine-only keine alten Workflow-Klassen im target
    zurückbleiben. --clean ist für Test-/Coverage-Varianten gedacht.
  * Native Varianten überspringen Tests. Für die volle Testabdeckung
    "test", "test-host" oder "verify" verwenden.
  * "--frontend" ist im Docker-Native-Builder nicht verfügbar (kein npm).
  * "--docker-native" baut bei fehlendem Image zuerst:
    deploy/docker-dev-native/deploy.sh build
EOF
}

die() {
    echo "Fehler: $*" >&2
    exit 2
}

need_cmd() {
    command -v "$1" >/dev/null 2>&1 || die "Benötigtes Kommando nicht gefunden: $1"
}

print_cmd() {
    printf '  '
    printf '%q ' "$@"
    printf '\n'
}

run_cmd() {
    if [[ "$DRY_RUN" -eq 1 ]]; then
        echo "DRY-RUN:"
        print_cmd "$@"
        return 0
    fi
    "$@"
}

# ---------------------------------------------------------------- arguments
if [[ $# -eq 0 ]]; then
    usage
    exit 0
fi

VARIANT="jvm"
if [[ "${1:-}" != -* ]]; then
    VARIANT="$1"
    shift
fi

SKIP_TESTS=0
SKIP_JACOCO=0
FRONTEND=0
CLEAN=0
DOCKER_NATIVE=0
DRY_RUN=0
NATIVE_XMX="8g"
NATIVE_XMX_SET=0

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --skip-tests)
            SKIP_TESTS=1
            ;;
        --skip-jacoco)
            SKIP_JACOCO=1
            ;;
        --frontend)
            FRONTEND=1
            ;;
        --clean)
            CLEAN=1
            ;;
        --docker-native)
            DOCKER_NATIVE=1
            ;;
        --native-xmx=*)
            NATIVE_XMX="${1#*=}"
            NATIVE_XMX_SET=1
            [[ -n "$NATIVE_XMX" ]] || die "--native-xmx darf nicht leer sein"
            ;;
        --native-xmx)
            shift
            [[ $# -gt 0 ]] || die "--native-xmx erwartet einen Wert"
            NATIVE_XMX="$1"
            NATIVE_XMX_SET=1
            ;;
        --dry-run)
            DRY_RUN=1
            ;;
        -*)
            die "Unbekannte Option: $1 (Hilfe: ./run/build.sh)"
            ;;
        *)
            die "Unerwartetes Argument: $1 (Hilfe: ./run/build.sh)"
            ;;
    esac
    shift
done

case "$VARIANT" in
    help|-h|--help) usage; exit 0 ;;
    jvm|full|package) VARIANT="jvm" ;;
    engine-only|engine) VARIANT="engine-only" ;;
    native-core|native-standard|native-full) ;;
    engine-only-native-core|engine-only-native-standard|engine-only-native-full) ;;
    test|test-engine|test-host|test-ui|ui|coverage|clean|install|verify) ;;
    *)
        echo "Unbekannte Variante: $VARIANT" >&2
        echo >&2
        usage >&2
        exit 2
        ;;
esac

IS_NATIVE=0
IS_JVM_BUILD=0
IS_UI=0
case "$VARIANT" in
    jvm|engine-only|install) IS_JVM_BUILD=1 ;;
    native-core|native-standard|native-full|\
    engine-only-native-core|engine-only-native-standard|engine-only-native-full) IS_NATIVE=1 ;;
    ui|test-ui) IS_UI=1 ;;
esac

case "$VARIANT" in
    test|test-engine|test-host|test-ui|verify|coverage) IS_TEST=1 ;;
    *) IS_TEST=0 ;;
esac

# Packaging/install always starts clean. Switching between full and
# engine-only leaves incompatible classes in target/classes, and Quarkus may
# still index stale workflow beans otherwise.
case "$VARIANT" in
    jvm|engine-only|native-core|native-standard|native-full|\
    engine-only-native-core|engine-only-native-standard|engine-only-native-full|install)
        CLEAN=1
        ;;
esac

# ---------------------------------------------------------------- validation
if [[ "$DOCKER_NATIVE" -eq 1 && "$IS_NATIVE" -eq 0 ]]; then
    die "--docker-native ist nur für native Varianten erlaubt"
fi
if [[ "$FRONTEND" -eq 1 && "$IS_UI" -eq 1 ]]; then
    die "--frontend ist bei UI-Varianten nicht nötig; nutze 'ui' oder 'test-ui'"
fi
if [[ "$FRONTEND" -eq 1 && "$IS_NATIVE" -eq 0 && "$IS_JVM_BUILD" -eq 0 ]]; then
    die "--frontend ist nur für jvm-, engine-only- und native Varianten erlaubt"
fi
if [[ "$DOCKER_NATIVE" -eq 1 && "$FRONTEND" -eq 1 ]]; then
    die "--frontend ist im Docker-Native-Builder nicht verfügbar (kein npm im Image)"
fi
if [[ "$SKIP_TESTS" -eq 1 && "$IS_NATIVE" -eq 1 ]]; then
    die "Native Builds überspringen Tests immer; --skip-tests ist nur für JVM/Install nötig"
fi
if [[ "$SKIP_TESTS" -eq 1 && "$IS_TEST" -eq 1 ]]; then
    die "--skip-tests ist bei Test-/Verify-Varianten nicht erlaubt"
fi
if [[ "$SKIP_JACOCO" -eq 1 && "$VARIANT" == "coverage" ]]; then
    die "--skip-jacoco ist bei 'coverage' nicht erlaubt"
fi
if [[ "$NATIVE_XMX_SET" -eq 1 && "$IS_NATIVE" -eq 0 ]]; then
    die "--native-xmx ist nur für native Varianten erlaubt"
fi

# ---------------------------------------------------------------- command
MVN_ARGS=()
if [[ "$SKIP_JACOCO" -eq 1 ]]; then
    MVN_ARGS+=(-Djacoco.skip=true)
fi
if [[ "$SKIP_TESTS" -eq 1 ]]; then
    MVN_ARGS+=(-DskipTests)
fi

PROFILES=()
case "$VARIANT" in
    engine-only) PROFILES+=(engine-only) ;;
    native-core) PROFILES+=(native-core) ;;
    native-standard) PROFILES+=(native-standard) ;;
    native-full) PROFILES+=(native-full) ;;
    engine-only-native-core) PROFILES+=(engine-only native-core) ;;
    engine-only-native-standard) PROFILES+=(engine-only native-standard) ;;
    engine-only-native-full) PROFILES+=(engine-only native-full) ;;
esac
if [[ "$FRONTEND" -eq 1 ]]; then
    PROFILES+=(frontend)
fi

PROFILE_ARG=""
if [[ ${#PROFILES[@]} -gt 0 ]]; then
    PROFILE_ARG="-P$(IFS=,; echo "${PROFILES[*]}")"
fi

if [[ "$VARIANT" == "ui" || "$VARIANT" == "test-ui" ]]; then
    need_cmd "$NPM"
else
    need_cmd "$MVN"
fi
if [[ "$DOCKER_NATIVE" -eq 1 ]]; then
    need_cmd "$DOCKER"
fi

echo "=== QOC build ==="
echo "Variante: $VARIANT"
if [[ -n "$PROFILE_ARG" ]]; then
    echo "Profile:  $PROFILE_ARG"
fi
echo ""

case "$VARIANT" in
    native-core|native-standard|native-full|\
    engine-only-native-core|engine-only-native-standard|engine-only-native-full)
        echo "Native-Builds werden vom Spring-Host nicht unterstützt (JVM-Jar)." >&2
        exit 2
        ;;
    jvm|engine-only)
        if [[ "$DOCKER_NATIVE" -eq 1 ]]; then
            DOCKER_CMD=("$DOCKER" run --rm --entrypoint mvn
                -u "$(id -u):$(id -g)"
                -e HOME=/home/qoc
                -e MAVEN_CONFIG=/home/qoc/.m2
                -e ENGINE_DB_KIND=postgresql
                -e ENGINE_DB_DRIVER=org.postgresql.Driver
                -e ENGINE_FLYWAY_LOCATIONS=classpath:db/migration
                -e QUARKUS_OIDC_ENABLED=false
                -v "$HOME/.m2:/home/qoc/.m2"
                -v "$QOC_DIR:/app"
                -w /app
                "$NATIVE_BUILDER_IMAGE"
                -B -pl quarkus -am)
            if [[ "$CLEAN" -eq 1 ]]; then
                DOCKER_CMD+=(clean)
            fi
            DOCKER_CMD+=(package -DskipTests -Djacoco.skip=true
                -Dquarkus.package.type=native
                -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**
                "-Dquarkus.native.native-image-xmx=$NATIVE_XMX")
            if [[ -n "$PROFILE_ARG" ]]; then
                DOCKER_CMD+=("$PROFILE_ARG")
            fi

            if [[ "$DRY_RUN" -eq 1 ]]; then
                echo "DRY-RUN: Docker-Image-Prüfung/Bau wird übersprungen."
            elif ! "$DOCKER" image inspect "$NATIVE_BUILDER_IMAGE" >/dev/null 2>&1; then
                echo "Native-Builder-Image fehlt, baue $NATIVE_BUILDER_IMAGE ..."
                "$QOC_DIR/deploy/docker-dev-native/deploy.sh" build
            fi
            run_cmd "${DOCKER_CMD[@]}"
        else
            CMD=("$MVN" -B -pl quarkus -am)
            if [[ "$CLEAN" -eq 1 ]]; then
                CMD+=(clean)
            fi
            CMD+=(package)
            if [[ -n "$PROFILE_ARG" ]]; then
                CMD+=("$PROFILE_ARG")
            fi
            CMD+=("${MVN_ARGS[@]}")
            if [[ "$IS_NATIVE" -eq 1 ]]; then
                CMD+=(-DskipTests
                    -Dquarkus.package.type=native
                    -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**
                    "-Dquarkus.native.native-image-xmx=$NATIVE_XMX")
            fi
            run_cmd "${CMD[@]}"
        fi
        ;;
    install)
        CMD=("$MVN" -B -pl quarkus -am)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(install)
        if [[ -n "$PROFILE_ARG" ]]; then
            CMD+=("$PROFILE_ARG")
        fi
        CMD+=("${MVN_ARGS[@]}")
        run_cmd "${CMD[@]}"
        ;;
    test)
        CMD=("$MVN" -B)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(test "${MVN_ARGS[@]}")
        run_cmd "${CMD[@]}"
        ;;
    test-engine)
        CMD=("$MVN" -B -pl engine)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(test "${MVN_ARGS[@]}")
        run_cmd "${CMD[@]}"
        ;;
    test-host)
        echo "[1/2] Abhängigkeiten bauen (ohne Tests)..."
        CMD=("$MVN" -B -pl qoc-spring-host -am)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(install -DskipTests -Djacoco.skip=true)
        run_cmd "${CMD[@]}"
        echo ""
        echo "[2/2] Spring-Host-Tests..."
        CMD=("$MVN" -B -pl qoc-spring-host test "${MVN_ARGS[@]}")
        run_cmd "${CMD[@]}"
        ;;
    verify)
        CMD=("$MVN" -B)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(verify "${MVN_ARGS[@]}")
        run_cmd "${CMD[@]}"
        ;;
    coverage)
        echo "[1/2] Engine-Tests..."
        CMD=("$MVN" -B -pl engine)
        if [[ "$CLEAN" -eq 1 ]]; then
            CMD+=(clean)
        fi
        CMD+=(test)
        run_cmd "${CMD[@]}"
        echo ""
        echo "[2/2] Coverage-Prüfung..."
        if [[ "$DRY_RUN" -eq 1 ]]; then
            echo "DRY-RUN:"
            print_cmd "$QOC_DIR/run/check-coverage.sh"
        else
            "$QOC_DIR/run/check-coverage.sh"
        fi
        ;;
    clean)
        CMD=("$MVN" -B clean)
        run_cmd "${CMD[@]}"
        if [[ "$DRY_RUN" -eq 1 ]]; then
            echo "DRY-RUN:"
            print_cmd rm -rf "$QOC_DIR/apps/reactflow/dist"
        else
            rm -rf "$QOC_DIR/apps/reactflow/dist"
        fi
        ;;
    ui)
        if [[ "$CLEAN" -eq 1 ]]; then
            if [[ "$DRY_RUN" -eq 1 ]]; then
                echo "DRY-RUN:"
                print_cmd rm -rf "$QOC_DIR/apps/reactflow/dist"
            else
                rm -rf "$QOC_DIR/apps/reactflow/dist"
            fi
        fi
        if [[ ! -d "$QOC_DIR/apps/reactflow/node_modules" ]]; then
            ( cd "$QOC_DIR/apps/reactflow" && run_cmd "$NPM" ci )
        fi
        ( cd "$QOC_DIR/apps/reactflow" && run_cmd "$NPM" run build:qoc )
        ;;
    test-ui)
        if [[ ! -d "$QOC_DIR/apps/reactflow/node_modules" ]]; then
            ( cd "$QOC_DIR/apps/reactflow" && run_cmd "$NPM" ci )
        fi
        ( cd "$QOC_DIR/apps/reactflow" && run_cmd "$NPM" test )
        ;;
    *)
        die "Nicht implementierte Variante: $VARIANT"
        ;;
esac

echo ""
if [[ "$DRY_RUN" -eq 1 ]]; then
    echo "=== Dry-Run beendet ==="
else
    echo "=== Fertig: $VARIANT ==="
fi
