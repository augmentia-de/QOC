#!/usr/bin/env bash
# Prüft die Engine-Instruction-Coverage gegen eine explizite Untergrenze.
# Der Regelwert 0.80 bleibt in engine/pom.xml; QOC_COVERAGE_MIN erlaubt eine
# dokumentierte, zeitlich befristete Ausnahme (aktuell 0.78).
# Usage: QOC_COVERAGE_MIN=0.78 ./scripts/check-coverage.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
QOC_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$QOC_DIR"

REPORT="engine/target/site/jacoco/jacoco.xml"
if [[ ! -f "$REPORT" ]]; then
  mvn -q -pl engine test
fi

COVERAGE="$(python3 - "$REPORT" <<'PY'
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
counters = {
    c.attrib['type']: (int(c.attrib['missed']), int(c.attrib['covered']))
    for c in root.findall('counter')
}
missed, covered = counters['INSTRUCTION']
print(f"{covered / (missed + covered):.4f}")
PY
)"

FLOOR="${QOC_COVERAGE_MIN:-0.78}"
if awk -v actual="$COVERAGE" -v floor="$FLOOR" 'BEGIN { exit !(actual < floor) }'; then
  echo "Engine-Coverage ${COVERAGE} liegt unter der Freigabegrenze ${FLOOR}."
  exit 1
fi

echo "Engine-Instruction-Coverage: ${COVERAGE} (Grenze: ${FLOOR})"
if awk -v actual="$COVERAGE" -v target="0.80" 'BEGIN { exit !(actual < target) }'; then
  echo "Hinweis: unter dem Regelziel 0.80; Ausnahme ist dokumentiert und freigegeben."
fi
