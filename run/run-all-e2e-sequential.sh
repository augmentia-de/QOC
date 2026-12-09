#!/usr/bin/env bash
# Sequential E2E test runner.
# Runs all Playwright and Bash E2E tests in sequence (not parallel).
# Usage: ./run/run-all-e2e-sequential.sh [standard|secure]
#
# Modes:
#   standard - tests against port 8090 (allow-all, no OIDC)
#   secure   - tests against port 8091 (OIDC + Keycloak)
set -euo pipefail

MODE="${1:-standard}"
QOC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$QOC_DIR"

if [ "$MODE" = "secure" ]; then
    API_URL="http://localhost:8091"
    export E2E_API_URL="$API_URL"
    export KEYCLOAK_URL="http://localhost:8180"
else
    API_URL="http://localhost:8090"
    export E2E_API_URL="$API_URL"
fi

echo "========================================"
echo "Sequential E2E Test Runner (mode: $MODE)"
echo "API: $API_URL"
echo "========================================"
echo ""

FAILED=0
PASSED=0
TOTAL=0

PLAYWRIGHT=("$QOC_DIR/apps/reactflow/node_modules/.bin/playwright")
if [ ! -x "${PLAYWRIGHT[0]}" ]; then
    PLAYWRIGHT=(npx playwright)
fi

run_playwright() {
    local file="$1"
    local desc="$2"
    TOTAL=$((TOTAL + 1))
    echo "[$TOTAL] Running: $desc ($file)"
    if "${PLAYWRIGHT[@]}" test --config "$QOC_DIR/run/e2e/playwright.config.js" "$file" --reporter=list 2>&1 | tail -3; then
        PASSED=$((PASSED + 1))
        echo "  ✅ PASSED"
    else
        FAILED=$((FAILED + 1))
        echo "  ❌ FAILED"
    fi
    echo ""
}

run_bash() {
    local script="$1"
    local desc="$2"
    TOTAL=$((TOTAL + 1))
    echo "[$TOTAL] Running: $desc ($script)"
    if bash "$script"; then
        PASSED=$((PASSED + 1))
        echo "  ✅ PASSED"
    else
        FAILED=$((FAILED + 1))
        echo "  ❌ FAILED"
    fi
    echo ""
}

# --- Standard mode tests (only in standard mode) ---
if [ "$MODE" = "standard" ]; then
    echo "=== Core E2E Tests ==="
    run_playwright "run/e2e/e2e-comprehensive.spec.js" "Comprehensive API Tests"
    run_playwright "run/e2e/e2e-chat-features.spec.js" "Chat Session Features"
    run_playwright "run/e2e/e2e-workflow-lifecycle.spec.js" "Workflow HITL and Run Lifecycle"
    run_playwright "run/e2e/e2e-team-features.spec.js" "Team Features (skips without team module)"
    run_playwright "run/e2e/agent-config-roundtrip.spec.js" "Agent Config Roundtrip"
    run_playwright "run/e2e/e2e-subworkflows.spec.js" "Subworkflows"
    run_playwright "run/e2e/e2e-decision-nodes.spec.js" "Decision Nodes"
    run_playwright "run/e2e/e2e-guardrails.spec.js" "Guardrails"
    run_playwright "run/e2e/e2e-streaming.spec.js" "Streaming"
    run_bash "run/e2e-workflow-test-8090.sh" "Workflow E2E (bash)"
fi

# --- Secure mode tests (only in secure mode) ---
if [ "$MODE" = "secure" ]; then
    echo "=== Secure/OIDC Tests ==="
    run_playwright "run/e2e/e2e-auth-oidc.spec.js" "Auth/OIDC"
fi

echo "========================================"
echo "Results: $PASSED passed, $FAILED failed, $TOTAL total"
echo "========================================"

if [ "$FAILED" -gt 0 ]; then
    exit 1
fi
