#!/usr/bin/env bash
# Validate all workflow JSON files against the WorkflowDefinition schema.
# Usage: ./scripts/validate-workflows.sh
set -euo pipefail

QOC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ERRORS=0
CHECKED=0

validate_file() {
    local file="$1"
    CHECKED=$((CHECKED + 1))
    # Basic JSON syntax check
    if ! python3 -c "import json; json.load(open('$file'))" 2>/dev/null; then
        echo "❌ INVALID JSON: $file"
        ERRORS=$((ERRORS + 1))
        return 1
    fi
    # Check required fields
    python3 -c "
import json, sys
wf = json.load(open('$file'))
required = ['id', 'name', 'version', 'nodes', 'edges']
missing = [f for f in required if f not in wf]
if missing:
    print(f'MISSING FIELDS: {missing}')
    sys.exit(1)
# Check node types
valid_types = {'start','end','agent','decision','loop','fork','join','hitl','subworkflow','compact','guard','inject','classify','mcp_call','rest_call','context_agent_executor','agent_followup', 'recovery_applier', 'contract_validator', 'patch_applier', 'policy_risk_classifier', 'audit_logger_and_pr_creator', 'telemetry_collector', 'policy_intake_validator', 'spec_completeness_and_slicer', 'shared_asset_discovery', 'deterministic_scaffolder', 'openrewrite_executor', 'test_integrity_snapshot', 'increment_dispatcher', 'project_context_writer'}
for n in wf.get('nodes', []):
    if n.get('type') not in valid_types and not n['type'].startswith('node_') and not n['type'].startswith('gate_'):
        print(f'UNKNOWN NODE TYPE: {n[\"type\"]} in {n[\"id\"]}')
        sys.exit(1)
# Check edges reference existing nodes
node_ids = {n['id'] for n in wf.get('nodes', [])}
for e in wf.get('edges', []):
    if e.get('source') not in node_ids:
        print(f'EDGE SOURCE NOT FOUND: {e[\"source\"]}')
        sys.exit(1)
    if e.get('target') not in node_ids:
        print(f'EDGE TARGET NOT FOUND: {e[\"target\"]}')
        sys.exit(1)
" 2>&1 || { echo "❌ VALIDATION FAILED: $file"; ERRORS=$((ERRORS + 1)); return 1; }
    echo "✅ OK: $file"
}

echo "=== Validating workflow JSON files ==="
for f in "$QOC_DIR"/qoc-config/workflows/*.json; do
    [ -f "$f" ] && validate_file "$f"
done
for f in "$QOC_DIR"/docs/temp/wf_*.json; do
    [ -f "$f" ] && validate_file "$f"
done

echo ""
echo "Checked: $CHECKED, Errors: $ERRORS"
if [ "$ERRORS" -gt 0 ]; then
    echo "❌ VALIDATION FAILED"
    exit 1
fi
echo "✅ All workflows valid"
