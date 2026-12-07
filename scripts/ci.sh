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

echo "==> Coverage floor"
./scripts/check-coverage.sh

echo "==> Guardrail: catch (Exception) in main sources"
./check-no-catch-exception.sh

echo "CI gate passed."
