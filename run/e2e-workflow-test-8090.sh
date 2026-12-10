#!/usr/bin/env bash
# End-to-End test for workflow-runner against a running Quarkus instance on port 8090
# Usage: ./run/e2e-workflow-test-8090.sh
# Prerequisite: Backend running on port 8090 (./start-host.sh up)
set -euo pipefail

QOC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PORT="${PORT:-8090}"
BASE="http://localhost:$PORT/api"

echo "=== E2E Workflow Test (port $PORT) ==="

# Check health
echo "Checking health..."
HEALTH=$(curl -sS --max-time 5 "http://localhost:$PORT/api/health")
echo "Health: $HEALTH"
if ! echo "$HEALTH" | grep -q '"ok"'; then
    echo "FAIL: Server not healthy on port $PORT"
    exit 1
fi

# List workflows
echo "Listing workflows..."
WORKFLOWS=$(curl -sS --max-time 5 "$BASE/workflows")
echo "Workflows: $(echo "$WORKFLOWS" | python3 -c 'import sys,json; d=json.load(sys.stdin); print(len(d.get("workflows",[])))' 2>/dev/null || echo "unknown")"

# Create workflow
echo "Creating workflow..."
CREATE_RESP=$(curl -sS --max-time 5 -X POST "$BASE/workflows" -H "Content-Type: application/json" -d '{"name":"E2E Test Workflow 8090"}')
echo "Create: $CREATE_RESP"
WF_ID=$(echo "$CREATE_RESP" | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])' 2>/dev/null || echo "")
if [ -z "$WF_ID" ]; then
    echo "FAIL: Could not create workflow"
    echo "$CREATE_RESP"
    exit 1
fi
echo "Workflow ID: $WF_ID"

# Save workflow with nodes
echo "Saving workflow definition..."
python3 -c "
import json
d = {
  'id': '$WF_ID',
  'name': 'E2E Test Workflow 8090',
  'version': '1.0.0',
  'status': 'draft',
  'nodes': [
    {'id': 'start', 'type': 'start', 'position': {'x': 0, 'y': 0}, 'data': {'title': 'Start', 'agentRef': '', 'requiresHumanApproval': False, 'assignee': 'human', 'maxIterations': 3, 'exitCondition': '', 'bodySteps': [], 'joinType': 'all', 'branches': [], 'defaultTarget': '', 'workflowRef': ''}},
    {'id': 'n_agent', 'type': 'agent', 'position': {'x': 150, 'y': 0}, 'data': {'title': 'Agent', 'agentRef': 'build', 'requiresHumanApproval': False, 'assignee': 'human', 'maxIterations': 3, 'exitCondition': '', 'bodySteps': [], 'joinType': 'all', 'branches': [], 'defaultTarget': '', 'workflowRef': ''}},
    {'id': 'end', 'type': 'end', 'position': {'x': 300, 'y': 0}, 'data': {'title': 'Done', 'agentRef': '', 'requiresHumanApproval': False, 'assignee': 'human', 'maxIterations': 3, 'exitCondition': '', 'bodySteps': [], 'joinType': 'all', 'branches': [], 'defaultTarget': '', 'workflowRef': ''}}
  ],
  'edges': [
    {'id': 'e1', 'source': 'start', 'target': 'n_agent', 'type': 'default'},
    {'id': 'e2', 'source': 'n_agent', 'target': 'end', 'type': 'default'}
  ],
  'agents': [{'id': 'build', 'name': 'Build Agent', 'version': '1.0.0', 'category': '', 'model': 'deepseek-v4.1-flash', 'temperature': 0.3, 'maxTokens': 256, 'topP': 1.0, 'tools': [], 'guardrailsInput': [], 'guardrailsOutput': [], 'hooks': [], 'jsonOutput': False, 'active': True, 'systemPrompt': 'Reply in one sentence.'}]
}
json.dump(d, open('/tmp/e2e_save.json', 'w'))
"
curl -sS --max-time 5 -X PUT "$BASE/workflows/$WF_ID" \
  -H "Content-Type: application/json" \
  -d @/tmp/e2e_save.json > /tmp/save_resp.txt
cat /tmp/save_resp.txt | head -c 200
echo

# Validate
echo "Validating..."
VALIDATE=$(curl -sS --max-time 5 -X POST "$BASE/workflows/validate" -H "Content-Type: application/json" -d @/tmp/e2e_save.json)
echo "Validate: $VALIDATE"

# Run workflow
echo "Running workflow..."
RUN_RESULT=$(curl -sS --max-time 60 -X POST "$BASE/workflows/run" -H "Content-Type: application/json" -d "{\"workflow\":$(cat /tmp/e2e_save.json),\"input\":\"Say hello\"}")
echo "Run result: $(echo "$RUN_RESULT" | head -c 300)"

# Check result
if echo "$RUN_RESULT" | python3 -c 'import sys,json; d=json.load(sys.stdin); print("valid" if d.get("valid") else "INVALID"); sys.exit(0 if d.get("valid") else 1)' 2>/dev/null; then
    echo "✅ E2E Test PASSED"
else
    echo "❌ E2E Test FAILED"
    echo "Run result: $RUN_RESULT"
    exit 1
fi

# List versions
echo "Versions:"
curl -sS --max-time 5 "$BASE/workflows/$WF_ID/versions"
echo

# Cleanup: delete test workflow
echo "Cleaning up..."
curl -sS --max-time 5 -X DELETE "$BASE/workflows/$WF_ID" > /dev/null 2>&1 || true

echo "=== All E2E tests passed ==="
