#!/usr/bin/env bash
# customize-workflow.sh — Initialize a technology-agnostic workflow for a specific project
#
# Usage:
#   ./customize-workflow.sh \
#     --template-id quarkus-service \
#     --service-name my-chat-backend \
#     --base-package com.example.myapp \
#     --workspace-path /path/to/workspace \
#     --template-root /path/to/templates \
#     --build-command "mvn test" \
#     --output /path/to/output-workflow.json
#
# Defaults:
#   template_id: spring-boot-service
#   service_name: my-service
#   base_package: com.example.service
#   workspace_path: ./workspace
#   template_root: ./factory/config/templates
#   build_command: mvn test
#   output: ./wf_greenfield_custom.json

set -euo pipefail

# Defaults
TEMPLATE_ID="spring-boot-service"
SERVICE_NAME="my-service"
BASE_PACKAGE="com.example.service"
WORKSPACE_PATH="./workspace"
TEMPLATE_ROOT="./factory/config/templates"
BUILD_COMMAND="mvn test"
OUTPUT="./wf_greenfield_custom.json"
BOM_VERSIONS='{"java_version":"21","archunit_version":"1.3.0"}'

# Parse arguments
while [[ $# -gt 0 ]]; do
  case "$1" in
    --template-id) TEMPLATE_ID="$2"; shift 2 ;;
    --service-name) SERVICE_NAME="$2"; shift 2 ;;
    --base-package) BASE_PACKAGE="$2"; shift 2 ;;
    --workspace-path) WORKSPACE_PATH="$2"; shift 2 ;;
    --template-root) TEMPLATE_ROOT="$2"; shift 2 ;;
    --build-command) BUILD_COMMAND="$2"; shift 2 ;;
    --bom-versions) BOM_VERSIONS="$2"; shift 2 ;;
    --output) OUTPUT="$2"; shift 2 ;;
    -h|--help)
      echo "Usage: $0 [options]"
      echo ""
      echo "Options:"
      echo "  --template-id ID       Template to use (default: spring-boot-service)"
      echo "  --service-name NAME    Service name (default: my-service)"
      echo "  --base-package PKG     Base Java package (default: com.example.service)"
      echo "  --workspace-path PATH  Workspace directory (default: ./workspace)"
      echo "  --template-root PATH   Templates directory (default: ./factory/config/templates)"
      echo "  --build-command CMD    Build command (default: mvn test)"
      echo "  --bom-versions JSON    BOM versions JSON (default: {java_version:21, archunit_version:1.3.0})"
      echo "  --output PATH          Output workflow file (default: ./wf_greenfield_custom.json)"
      echo ""
      echo "Available templates:"
      ls "$TEMPLATE_ROOT" 2>/dev/null || echo "  (none found)"
      exit 0
      ;;
    *) echo "Unknown option: $1"; exit 1 ;;
  esac
done

# Validate template exists
if [[ ! -d "$TEMPLATE_ROOT/$TEMPLATE_ID" ]]; then
  echo "ERROR: Template '$TEMPLATE_ID' not found in '$TEMPLATE_ROOT'"
  echo "Available templates:"
  ls "$TEMPLATE_ROOT" 2>/dev/null || echo "  (none)"
  exit 1
fi

# Read the template workflow
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TEMPLATE_WF="$SCRIPT_DIR/qoc-config/wf_greenfield.json"

if [[ ! -f "$TEMPLATE_WF" ]]; then
  echo "ERROR: Template workflow not found: $TEMPLATE_WF"
  exit 1
fi

# Use Python to do the replacement
python3 - "$TEMPLATE_WF" "$OUTPUT" "$TEMPLATE_ID" "$SERVICE_NAME" "$BASE_PACKAGE" "$WORKSPACE_PATH" "$TEMPLATE_ROOT" "$BUILD_COMMAND" "$BOM_VERSIONS" << 'PYEOF'
import json, sys

template_wf = sys.argv[1]
output = sys.argv[2]
template_id = sys.argv[3]
service_name = sys.argv[4]
base_package = sys.argv[5]
workspace_path = sys.argv[6]
template_root = sys.argv[7]
build_command = sys.argv[8]
bom_versions = json.loads(sys.argv[9])

wf = json.load(open(template_wf))

# Replace placeholders in all nodes
for n in wf['nodes']:
    if n['id'] == 'n_scaffold':
        n['data']['mcpArgs'] = {
            "template_id": template_id,
            "service_name": service_name,
            "base_package": base_package,
            "workspace_path": workspace_path,
            "template_root": template_root,
            "bom_versions": bom_versions
        }
    if n['id'] in ('n_fast_probe', 'n_rewrite', 'n_snapshot', 'n_apply_code'):
        if 'mcpArgs' not in n['data']:
            n['data']['mcpArgs'] = {}
        n['data']['mcpArgs']['workspace_path'] = workspace_path
        if n['id'] == 'n_fast_probe':
            n['data']['mcpArgs']['command'] = build_command

# Replace any remaining placeholders in the JSON
text = json.dumps(wf, indent=2)
text = text.replace("{{TEMPLATE_ID}}", template_id)
text = text.replace("{{SERVICE_NAME}}", service_name)
text = text.replace("{{BASE_PACKAGE}}", base_package)
text = text.replace("{{WORKSPACE_PATH}}", workspace_path)
text = text.replace("{{TEMPLATE_ROOT}}", template_root)
text = text.replace("{{BUILD_COMMAND}}", build_command)

json.dump(json.loads(text), open(output, 'w'), indent=2)
print(f"Workflow customized: {output}")
print(f"  Template: {template_id}")
print(f"  Service:  {service_name}")
print(f"  Package:  {base_package}")
print(f"  Workspace: {workspace_path}")
PYEOF

echo ""
echo "Done. Run the workflow with:"
echo "  curl -X POST http://localhost:8090/api/workflows/run \\"
echo "    -H 'Content-Type: application/json' \\"
echo "    -d '{\"workflow\": '$(cat $OUTPUT)', \"input\": \"<job_descriptor>\"}'"