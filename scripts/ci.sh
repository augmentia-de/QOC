#!/usr/bin/env bash
# Local equivalent of the CI gate. Run from the qoc/ repository root.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

echo "==> Maven verify (tests, JaCoCo check, ArchUnit)"
mvn -q -B verify

echo "==> Documentation links and markers"
node docs/tools/check-docs.mjs

echo "==> Test inventory"
./scripts/count-tests.sh --check

echo "==> Frontend typecheck and unit tests"
if [ -d reactflow/node_modules ]; then
    (cd reactflow && npm run typecheck && npm test)
else
    echo "reactflow/node_modules missing; skipping frontend checks"
fi

echo "==> DB backup/restore smoke test"
./scripts/test-db-backup.sh

echo "==> Coverage floor"
./scripts/check-coverage.sh

echo "==> Guardrail: catch (Exception) in main sources"
./check-no-catch-exception.sh

echo "CI gate passed."
