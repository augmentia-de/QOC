#!/usr/bin/env bash
# Start a QOC workflow through the REST API.
#
# Two ways to use it:
#   1. Start a workflow that already exists in the QOC store (UI / DB / file).
#   2. Optionally upload agent/workflow JSON files first (useful for CI and
#      script-only environments), then start the workflow.
#
# The script uses the synchronous run endpoint: it returns when the run
# completes, fails, or pauses at a HITL gate. With --auto-approve it resumes
# paused runs automatically (bounded by --max-resumes).
#
# Usage:
#   scripts/start-workflow.sh <workflow-id> [input] [options]
#
# Examples:
#   # Existing workflow, inline JSON input
#   scripts/start-workflow.sh wf_email_organizer \
#     --input '{"mailbox":"INBOX","max_emails":20}'
#
#   # Input from a file and auto-approve HITL gates
#   scripts/start-workflow.sh wf_system_orchestration_debezium \
#     --input-file /tmp/system-input.json --auto-approve
#
#   # Local profile, upload agent + workflow definitions first
#   scripts/start-workflow.sh wf_email_organizer \
#     --env-file ~/.config/qoc/workflow.env.local \
#     --agent-file ../qoc-config/agents/agent_email_organizer.json \
#     --workflow-file ../qoc-config/workflows/wf_email_organizer.json \
#     --input '{"mailbox":"INBOX"}'
#
# Options:
#   -e, --env-file FILE      Client profile (default: .env or $QOC_ENV_FILE)
#   -b, --base-url URL       QOC base URL (default: $QOC_BASE_URL or auto: 8007/8090)
#   -i, --input JSON|TEXT    Inline workflow input; "-" reads stdin
#   -f, --input-file FILE    Workflow input from file (JSON or plain text)
#   -U, --user USER          X-QOC-User header (default: $QOC_USER or "dev")
#   -a, --auto-approve       Approve every HITL pause automatically
#   -m, --max-resumes N      Max auto-approvals (default: 20)
#   -t, --timeout SECONDS    curl timeout per request (default: 0 = none)
#   -o, --output FILE        Save the final JSON response to FILE
#       --agent-file FILE    Upload an agent JSON before running (repeatable)
#       --workflow-file FILE Upload a workflow JSON before running (overwrites store)
#       --validate-only      Only load + validate the workflow, do not run
#   -h, --help               Show this help
#
# Exit codes:
#   0  workflow COMPLETED
#   1  run failed, HTTP/connection error, or invalid invocation
#   2  workflow paused (HITL/AWAITING_INPUT) and was not auto-approved
#   3  workflow definition validation failed
set -euo pipefail

CALLER_PWD="$(pwd)"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
QOC_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$QOC_DIR"

usage() {
    awk 'NR > 1 && /^set -euo/ { exit } NR > 1 { sub(/^# ?/, ""); print }' "$0"
}

die() {
    echo "ERROR: $*" >&2
    exit 1
}

abspath() {
    python3 -c 'import os,sys; p=os.path.expanduser(sys.argv[1]); print(p if os.path.isabs(p) else os.path.abspath(os.path.join(sys.argv[2], p)))' "$1" "$CALLER_PWD"
}

is_http_success() {
    case "$1" in
        2??) return 0 ;;
        *) return 1 ;;
    esac
}

# Parse KEY=VALUE profiles without executing shell code. This also tolerates
# values containing spaces (e.g. MAVEN_OPTS) which plain `source .env` rejects.
load_env_file() {
    local file="$1" line key value
    while IFS= read -r line || [[ -n "$line" ]]; do
        line="${line%$'\r'}"
        [[ "$line" =~ ^[[:space:]]*$ ]] && continue
        [[ "$line" =~ ^[[:space:]]*# ]] && continue
        line="${line#"${line%%[![:space:]]*}"}"
        if [[ "$line" == export[[:space:]]* ]]; then
            line="${line#export}"
            line="${line#"${line%%[![:space:]]*}"}"
        fi
        [[ "$line" == *=* ]] || continue
        key="${line%%=*}"
        value="${line#*=}"
        [[ "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || continue
        value="${value#"${value%%[![:space:]]*}"}"
        if [[ "$value" == \"* ]]; then
            value="${value#\"}"
            value="${value%%\"*}"
        elif [[ "$value" == \'* ]]; then
            value="${value#\'}"
            value="${value%%\'*}"
        else
            value="${value%%[[:space:]]#*}"
            value="${value%"${value##*[![:space:]]}"}"
        fi
        export "$key=$value"
    done < "$file"
}

WF_ID=""
INPUT_ARG=""
INPUT_FILE=""
ENV_FILE="${QOC_ENV_FILE:-$QOC_DIR/.env}"
ENV_REQUIRED=false
[[ -n "${QOC_ENV_FILE:-}" ]] && ENV_REQUIRED=true
CLI_BASE_URL=""
CLI_USER=""
AUTO_APPROVE=false
MAX_RESUMES="${QOC_MAX_RESUMES:-20}"
TIMEOUT="${QOC_WORKFLOW_TIMEOUT:-0}"
OUTPUT=""
VALIDATE_ONLY=false
WORKFLOW_FILE=""
AGENT_FILES=()

while [[ $# -gt 0 ]]; do
    case "$1" in
        -e|--env-file)
            [[ $# -ge 2 ]] || die "missing value for $1"
            ENV_FILE="$2"
            ENV_REQUIRED=true
            shift 2
            ;;
        -b|--base-url)
            [[ $# -ge 2 ]] || die "missing value for $1"
            CLI_BASE_URL="$2"
            shift 2
            ;;
        -i|--input)
            [[ $# -ge 2 ]] || die "missing value for $1"
            INPUT_ARG="$2"
            shift 2
            ;;
        -f|--input-file)
            [[ $# -ge 2 ]] || die "missing value for $1"
            INPUT_FILE="$2"
            shift 2
            ;;
        -U|--user)
            [[ $# -ge 2 ]] || die "missing value for $1"
            CLI_USER="$2"
            shift 2
            ;;
        --agent-file)
            [[ $# -ge 2 ]] || die "missing value for $1"
            AGENT_FILES+=("$2")
            shift 2
            ;;
        --workflow-file)
            [[ $# -ge 2 ]] || die "missing value for $1"
            WORKFLOW_FILE="$2"
            shift 2
            ;;
        -a|--auto-approve)
            AUTO_APPROVE=true
            shift
            ;;
        -m|--max-resumes)
            [[ $# -ge 2 ]] || die "missing value for $1"
            MAX_RESUMES="$2"
            shift 2
            ;;
        -t|--timeout)
            [[ $# -ge 2 ]] || die "missing value for $1"
            TIMEOUT="$2"
            shift 2
            ;;
        -o|--output)
            [[ $# -ge 2 ]] || die "missing value for $1"
            OUTPUT="$2"
            shift 2
            ;;
        --validate-only|--dry-run)
            VALIDATE_ONLY=true
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        --)
            shift
            while [[ $# -gt 0 ]]; do
                if [[ -z "$WF_ID" ]]; then
                    WF_ID="$1"
                elif [[ -z "$INPUT_ARG" && -z "$INPUT_FILE" ]]; then
                    INPUT_ARG="$1"
                else
                    die "unexpected positional argument: $1"
                fi
                shift
            done
            ;;
        -*)
            die "unknown option: $1 (use --help)"
            ;;
        *)
            if [[ -z "$WF_ID" ]]; then
                WF_ID="$1"
            elif [[ -z "$INPUT_ARG" && -z "$INPUT_FILE" ]]; then
                INPUT_ARG="$1"
            else
                die "unexpected positional argument: $1"
            fi
            shift
            ;;
    esac
done

# Resolve user-supplied paths relative to the caller, not the repository root.
if [[ -n "$ENV_FILE" ]]; then
    ENV_FILE="$(abspath "$ENV_FILE")"
fi
if [[ -n "$INPUT_FILE" ]]; then
    INPUT_FILE="$(abspath "$INPUT_FILE")"
    [[ -f "$INPUT_FILE" ]] || die "input file not found: $INPUT_FILE"
fi
if [[ -n "$WORKFLOW_FILE" ]]; then
    WORKFLOW_FILE="$(abspath "$WORKFLOW_FILE")"
    [[ -f "$WORKFLOW_FILE" ]] || die "workflow file not found: $WORKFLOW_FILE"
fi
if [[ -n "$OUTPUT" ]]; then
    OUTPUT="$(abspath "$OUTPUT")"
fi
if [[ ${#AGENT_FILES[@]} -gt 0 ]]; then
    for i in "${!AGENT_FILES[@]}"; do
        AGENT_FILES[$i]="$(abspath "${AGENT_FILES[$i]}")"
        [[ -f "${AGENT_FILES[$i]}" ]] || die "agent file not found: ${AGENT_FILES[$i]}"
    done
fi

if [[ -f "$ENV_FILE" ]]; then
    load_env_file "$ENV_FILE"
elif [[ "$ENV_REQUIRED" == true ]]; then
    die "env file not found: $ENV_FILE"
fi

if [[ -n "$WF_ID" && ! "$WF_ID" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]]; then
    die "invalid workflow id: $WF_ID"
fi
if [[ -n "$INPUT_ARG" && -n "$INPUT_FILE" ]]; then
    die "use either --input or --input-file, not both"
fi
if [[ "$INPUT_ARG" == "-" ]]; then
    INPUT_ARG="$(cat)"
fi
[[ "$MAX_RESUMES" =~ ^[0-9]+$ ]] || die "--max-resumes must be an integer"
[[ "$TIMEOUT" =~ ^[0-9]+$ ]] || die "--timeout must be an integer (seconds, 0 = no limit)"
command -v curl >/dev/null 2>&1 || die "curl is required"
command -v python3 >/dev/null 2>&1 || die "python3 is required"

BASE_URL="${CLI_BASE_URL:-${QOC_BASE_URL:-http://localhost:${QUARKUS_HTTP_PORT:-8007}}}"
BASE_URL="${BASE_URL%/}"
if [[ "$BASE_URL" == */api ]]; then
    API_BASE="$BASE_URL"
else
    API_BASE="$BASE_URL/api"
fi
QOC_USER="${CLI_USER:-${QOC_USER:-dev}}"

AUTH=()
if [[ -n "${OPENCODE_SERVER_PASSWORD:-}" ]]; then
    AUTH+=(-u "opencode:${OPENCODE_SERVER_PASSWORD}")
fi
if [[ -n "${ENGINE_SYSTEM_TOKEN:-}" && "${ENGINE_SYSTEM_TOKEN}" != "disabled" ]]; then
    AUTH+=(-H "X-System-Token: ${ENGINE_SYSTEM_TOKEN}")
fi
HEADERS=(-H "Content-Type: application/json" -H "X-QOC-User: ${QOC_USER}")
CONNECT_TIMEOUT="${QOC_CONNECT_TIMEOUT:-5}"
CURL=(curl -sS --connect-timeout "$CONNECT_TIMEOUT" --max-time "$TIMEOUT")
HEALTH_CURL=(curl -sS --connect-timeout 3 --max-time 5)

# Convenience: when no URL was configured, probe the two usual dev ports.
if [[ -z "$CLI_BASE_URL" && -z "${QOC_BASE_URL:-}" ]]; then
    for candidate in "http://localhost:${QUARKUS_HTTP_PORT:-8007}" "http://localhost:8090"; do
        candidate="${candidate%/}"
        if [[ "$candidate" == */api ]]; then
            candidate_api="$candidate"
        else
            candidate_api="$candidate/api"
        fi
        if "${HEALTH_CURL[@]}" "${AUTH[@]}" --fail -o /dev/null "$candidate_api/health" 2>/dev/null; then
            BASE_URL="$candidate"
            API_BASE="$candidate_api"
            break
        fi
    done
fi

TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/qoc-workflow.XXXXXX")"
cleanup() { rm -rf "$TMP_DIR"; }
trap cleanup EXIT
RESP_TMP="$TMP_DIR/response.json"
PARSE_TMP="$TMP_DIR/parsed.tsv"
PAYLOAD_TMP="$TMP_DIR/payload.json"
WF_TMP="$TMP_DIR/workflow.json"
VALIDATE_TMP="$TMP_DIR/validate.json"
HTTP_TMP="$TMP_DIR/http-body.json"

echo "QOC workflow start"
echo "  API:      $API_BASE"
echo "  User:     $QOC_USER"
echo "  Env file: $([[ -f "$ENV_FILE" ]] && echo "$ENV_FILE" || echo '(none)')"
echo "  Auth:     $([[ ${#AUTH[@]} -gt 0 ]] && echo 'configured' || echo 'none')"
echo

if ! "${HEALTH_CURL[@]}" "${AUTH[@]}" --fail -o /dev/null "$API_BASE/health"; then
    cat >&2 <<EOF
QOC is not reachable at $API_BASE/health.

Start the engine first, for example:
  QOC_ENV_FILE=scripts/workflow.env.local ./scripts/start-all.sh
  # or
  ./start-host.sh up

Then run this script again. The base URL can be changed with
QOC_BASE_URL / --base-url.
EOF
    exit 1
fi

save_json_resource() {
    local kind="$1" file="$2"
    local id code
    id="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("id", ""))' "$file")"
    [[ -n "$id" ]] || die "$file has no id"
    code=$("${CURL[@]}" "${AUTH[@]}" "${HEADERS[@]}" -o "$HTTP_TMP" -w '%{http_code}' \
        -X PUT "$API_BASE/$kind/$id" --data-binary "@$file")
    if ! is_http_success "$code"; then
        cat "$HTTP_TMP" >&2
        die "saving $kind $id failed (HTTP $code)"
    fi
    echo "  saved $kind: $id"
}

if [[ ${#AGENT_FILES[@]} -gt 0 ]]; then
    for agent_file in "${AGENT_FILES[@]}"; do
        save_json_resource "agents" "$agent_file"
    done
fi

if [[ -n "$WORKFLOW_FILE" ]]; then
    file_wf_id="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8")).get("id", ""))' "$WORKFLOW_FILE")"
    [[ -n "$file_wf_id" ]] || die "$WORKFLOW_FILE has no id"
    if [[ -n "$WF_ID" && "$WF_ID" != "$file_wf_id" ]]; then
        die "workflow id '$WF_ID' does not match id '$file_wf_id' in $WORKFLOW_FILE"
    fi
    WF_ID="$file_wf_id"
    echo "  uploading workflow definition (overwrites the store version)"
    save_json_resource "workflows" "$WORKFLOW_FILE"
fi

[[ -n "$WF_ID" ]] || die "workflow id or --workflow-file is required (use --help)"

code=$("${CURL[@]}" "${AUTH[@]}" "${HEADERS[@]}" -o "$WF_TMP" -w '%{http_code}' \
    "$API_BASE/workflows/$WF_ID")
if [[ "$code" == "404" ]]; then
    cat "$WF_TMP" >&2
    cat >&2 <<EOF

Workflow '$WF_ID' is not in the store.
Options:
  - upload its definition:  --workflow-file path/to/$WF_ID.json
  - restart the engine with  ENGINE_WORKFLOW_IMPORT_OVERWRITE=true
    and ENGINE_FACTORY_DATA_DIR pointing at qoc-config
EOF
    exit 1
fi
if ! is_http_success "$code"; then
    cat "$WF_TMP" >&2
    die "loading workflow '$WF_ID' failed (HTTP $code)"
fi

code=$("${CURL[@]}" "${AUTH[@]}" "${HEADERS[@]}" -o "$VALIDATE_TMP" -w '%{http_code}' \
    -X POST "$API_BASE/workflows/validate" --data-binary "@$WF_TMP")
if ! is_http_success "$code"; then
    cat "$VALIDATE_TMP" >&2
    die "validation request failed (HTTP $code)"
fi

VALID="$(python3 - "$VALIDATE_TMP" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception as exc:
    print("false")
    print(f"cannot parse validation response: {exc}", file=sys.stderr)
    raise SystemExit(0)
print("true" if d.get("valid") else "false")
for e in d.get("errors") or []:
    print(f"ERROR: {e}", file=sys.stderr)
for w in d.get("warnings") or []:
    print(f"WARN:  {w}", file=sys.stderr)
PY
)"
if [[ "$VALID" != "true" ]]; then
    echo "Workflow validation failed." >&2
    exit 3
fi
echo "  validation: OK"
if [[ "$VALIDATE_ONLY" == true ]]; then
    echo "Dry run only; workflow was not started."
    exit 0
fi

if [[ -n "$INPUT_FILE" ]]; then
    INPUT_SOURCE="$INPUT_FILE"
    INPUT_MODE="file"
else
    INPUT_SOURCE="$INPUT_ARG"
    INPUT_MODE="inline"
fi

INPUT_KIND="$(python3 - "$INPUT_MODE" "$INPUT_SOURCE" "$PAYLOAD_TMP" <<'PY'
import json, pathlib, sys
mode, source, out = sys.argv[1], sys.argv[2], sys.argv[3]
if mode == "file":
    text = pathlib.Path(source).read_text(encoding="utf-8")
elif source:
    text = source
else:
    text = ""
if not text.strip():
    value = {}
else:
    try:
        value = json.loads(text)
    except json.JSONDecodeError:
        value = text
with open(out, "w", encoding="utf-8") as fh:
    json.dump({"input": value}, fh, ensure_ascii=False)
if isinstance(value, dict):
    print(f"JSON object ({len(value)} keys)")
elif isinstance(value, list):
    print(f"JSON array ({len(value)} entries)")
elif isinstance(value, str):
    print(f"string ({len(value)} chars)")
else:
    print(type(value).__name__)
PY
)"
echo "  input:    $INPUT_KIND"
echo

echo "Starting $WF_ID ..."
code=$("${CURL[@]}" "${AUTH[@]}" "${HEADERS[@]}" -o "$RESP_TMP" -w '%{http_code}' \
    -X POST "$API_BASE/workflows/$WF_ID/run" --data-binary "@$PAYLOAD_TMP")
if ! is_http_success "$code"; then
    cat "$RESP_TMP" >&2
    die "workflow start failed (HTTP $code)"
fi

parse_response() {
    python3 - "$1" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception as exc:
    print("ERROR\t\t\t" + str(exc).replace("\t", " ").replace("\n", " "))
    raise SystemExit(0)

def val(key):
    v = d.get(key)
    return "" if v is None else str(v)

err = val("error").replace("\t", " ").replace("\n", " ")
print("\t".join([
    val("finish") or val("status"),
    val("runId") or val("run_id"),
    val("currentNodeId"),
    err,
]))
PY
}

resume_count=0
current_run_id=""
while :; do
    parse_response "$RESP_TMP" > "$PARSE_TMP"
    IFS=$'\t' read -r finish run_id node error < "$PARSE_TMP"

    if [[ -n "$run_id" ]]; then
        current_run_id="$run_id"
    else
        run_id="$current_run_id"
    fi

    case "$finish" in
        COMPLETED)
            echo "Status: COMPLETED"
            [[ -n "$run_id" ]] && echo "Run:    $run_id"
            if [[ -n "$OUTPUT" ]]; then
                mkdir -p "$(dirname "$OUTPUT")"
                cp "$RESP_TMP" "$OUTPUT"
                echo "Response written to: $OUTPUT"
            fi
            python3 - "$RESP_TMP" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    raise SystemExit(0)
if "result" not in d:
    raise SystemExit(0)
r = d["result"]
text = r if isinstance(r, str) else json.dumps(r, ensure_ascii=False, indent=2)
if len(text) > 8000:
    text = text[:8000] + "\n... (truncated; use --output to save the full response)"
print("Result:")
print(text)
PY
            exit 0
            ;;
        PAUSED)
            echo "Status: PAUSED at ${node:-unknown node}"
            [[ -n "$run_id" ]] && echo "Run:    $run_id"
            if [[ "$AUTO_APPROVE" != true ]]; then
                cat >&2 <<EOF
Workflow paused and --auto-approve is not set.
Resume manually:
  curl -X POST "$API_BASE/workflows/runs/$run_id/resume" \\
    -H "Content-Type: application/json" \\
    -H "X-QOC-User: $QOC_USER" \\
    -d '{"decision":"approve","feedback":"..."}'
Or run this script with --auto-approve.
EOF
                exit 2
            fi
            if (( resume_count >= MAX_RESUMES )); then
                echo "Too many HITL pauses (limit $MAX_RESUMES); aborting." >&2
                exit 2
            fi
            resume_count=$((resume_count + 1))
            echo "Auto-approve $resume_count/$MAX_RESUMES ..."
            code=$("${CURL[@]}" "${AUTH[@]}" "${HEADERS[@]}" -o "$RESP_TMP" -w '%{http_code}' \
                -X POST "$API_BASE/workflows/runs/$run_id/resume" \
                -d '{"decision":"approve","feedback":"Approved by start-workflow.sh"}')
            if ! is_http_success "$code"; then
                cat "$RESP_TMP" >&2
                die "resume failed (HTTP $code)"
            fi
            ;;
        AWAITING_INPUT)
            echo "Status: AWAITING_INPUT"
            [[ -n "$run_id" ]] && echo "Run:    $run_id"
            echo "The workflow needs more input; continue it in the UI or via the resume endpoint." >&2
            exit 2
            ;;
        FAILED|TERMINATED|CANCELLED)
            echo "Status: $finish" >&2
            [[ -n "$run_id" ]] && echo "Run:    $run_id" >&2
            [[ -n "$error" ]] && echo "Error:  $error" >&2
            [[ -n "$OUTPUT" ]] && cp "$RESP_TMP" "$OUTPUT" 2>/dev/null || true
            exit 1
            ;;
        "")
            echo "Unexpected empty response:" >&2
            cat "$RESP_TMP" >&2
            exit 1
            ;;
        *)
            echo "Unexpected workflow status: $finish" >&2
            [[ -n "$error" ]] && echo "Error: $error" >&2
            cat "$RESP_TMP" >&2
            exit 1
            ;;
    esac
done
