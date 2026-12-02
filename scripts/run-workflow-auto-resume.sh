#!/usr/bin/env bash
# Runs a workflow and auto-approves every HITL gate.
#
# Usage:
#   scripts/run-workflow-auto-resume.sh <workflow-id> <input-json-file> [base-url]
#
# The input file contains the value that is sent as the workflow "input"
# (normally a JSON job descriptor or a JSON string). The script uses the
# synchronous run/resume endpoints: each call returns only when the run pauses
# at a HITL gate, completes, or fails. This deliberately avoids polling while a
# long node is executing — concurrent resume calls would start parallel
# executions of the same run and corrupt the workspace.
set -euo pipefail

WF_ID="${1:?workflow id required}"
INPUT_FILE="${2:?input json file required}"
BASE_URL="${3:-http://localhost:8090}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

payload="$(mktemp /tmp/qoc-workflow-payload.XXXXXX.json)"
response="$(mktemp /tmp/qoc-workflow-response.XXXXXX.json)"
cleanup() { rm -f "$payload" "$response"; }
trap cleanup EXIT

python3 - "$INPUT_FILE" "$payload" <<'PY'
import json, sys
value = json.load(open(sys.argv[1], encoding="utf-8"))
json.dump({"input": value}, open(sys.argv[2], "w", encoding="utf-8"), ensure_ascii=False)
PY

echo "Starting $WF_ID ..."
curl -sS --max-time 7200 -X POST "$BASE_URL/api/workflows/$WF_ID/run" \
    -H "Content-Type: application/json" --data-binary "@$payload" -o "$response"

for _ in $(seq 1 20); do
    line="$(python3 - "$response" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print("ERROR\t\t\tunparseable response")
    raise SystemExit(0)
print("\t".join([
    str(d.get("finish", "ERROR")),
    str(d.get("runId", "")),
    str(d.get("currentNodeId", "")),
    str(d.get("error", ""))[:1000].replace("\t", " ").replace("\n", " "),
]))
PY
)"
    finish="$(printf '%s' "$line" | cut -f1)"
    run_id="$(printf '%s' "$line" | cut -f2)"
    node="$(printf '%s' "$line" | cut -f3)"
    error="$(printf '%s' "$line" | cut -f4)"

    case "$finish" in
        PAUSED)
            echo "PAUSED at $node -> approve"
            curl -sS --max-time 7200 -X POST "$BASE_URL/api/workflows/runs/$run_id/resume" \
                -H "Content-Type: application/json" \
                -d '{"decision":"approve","feedback":"Approved by automated run"}' -o "$response"
            ;;
        COMPLETED|FAILED)
            echo "Final status: $finish"
            echo "currentNode: $node"
            echo "error: $error"
            exit 0
            ;;
        *)
            echo "Unexpected response; aborting." >&2
            cat "$response" >&2
            exit 1
            ;;
    esac
done

echo "Too many HITL pauses; aborting." >&2
exit 2
