#!/usr/bin/env bash
# Local equivalent of the CI gate. Run from the qoc/ repository root.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

echo "==> Maven verify (tests, JaCoCo check, ArchUnit)"
mvn -q -B verify

echo "==> Documentation links and markers"
node docs/tools/check-docs.mjs

echo "==> Documentation references (active docs)"
node docs/tools/check-doc-references.mjs

echo "==> Test inventory"
./run/count-tests.sh --check

echo "==> Frontend typecheck and unit tests"
if [ -d apps/reactflow/node_modules ]; then
    (cd apps/reactflow && npm run typecheck && npm test)
else
    echo "apps/reactflow/node_modules missing; skipping frontend checks"
fi

echo "==> Frontend Playwright smoke test"
if [ -d apps/reactflow/node_modules ] && [ -d "${PLAYWRIGHT_BROWSERS_PATH:-$HOME/.cache/ms-playwright}" ]; then
    (cd apps/reactflow && npm run test:e2e)
else
    echo "Playwright browsers missing; run (cd apps/reactflow && npm run test:e2e:install) to enable"
fi

echo "==> DB backup/restore smoke test"
./run/test-db-backup.sh

echo "==> Coverage floor"
./run/check-coverage.sh

echo "==> Guardrail: catch (Exception) in main sources"
./run/check-no-catch-exception.sh

echo "CI gate passed."
