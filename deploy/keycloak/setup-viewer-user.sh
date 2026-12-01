#!/usr/bin/env bash
# Add a 'viewer' user to the local Keycloak realm.
# Viewer has read-only access (qoc-user role, no qoc-admin).
set -euo pipefail

KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
KEYCLOAK_CONTAINER="${KEYCLOAK_CONTAINER:-keycloak-local}"
REALM="${QOC_REALM:-qoc}"
ADMIN_USER="${KEYCLOAK_ADMIN:-admin}"
ADMIN_PASSWORD="${KEYCLOAK_ADMIN_PASSWORD:-admin}"
VIEWER_USER="${QOC_VIEWER_USER:-viewer}"
VIEWER_PASSWORD="${QOC_VIEWER_PASSWORD:-viewer-password}"

command -v jq >/dev/null 2>&1 || { echo "jq required" >&2; exit 1; }
docker inspect "$KEYCLOAK_CONTAINER" >/dev/null 2>&1 || { echo "Keycloak container not found" >&2; exit 1; }

kcadm() { docker exec -i "$KEYCLOAK_CONTAINER" /opt/keycloak/bin/kcadm.sh "$@"; }

echo "Waiting for Keycloak at $KEYCLOAK_URL ..."
ready=0
for _ in $(seq 1 90); do
  if curl -fsS "$KEYCLOAK_URL/realms/master" >/dev/null 2>&1; then
    ready=1; break
  fi
  sleep 2
done
[ "$ready" -eq 1 ] || { echo "Keycloak not ready" >&2; exit 1; }

kcadm config credentials --server http://localhost:8080 --realm master \
  --user "$ADMIN_USER" --password "$ADMIN_PASSWORD" >/dev/null

# Create viewer user
uid="$(kcadm get users -r "$REALM" -q username="$VIEWER_USER" 2>/dev/null | jq -r '.[0].id // empty')"
if [ -z "$uid" ]; then
  kcadm create users -r "$REALM" \
    -s username="$VIEWER_USER" -s enabled=true \
    -s email="$VIEWER_USER@example.test" \
    -s firstName="$VIEWER_USER" -s lastName=QOC \
    -s emailVerified=true >/dev/null
  echo "  user $VIEWER_USER created"
else
  kcadm update "users/$uid" -r "$REALM" -s enabled=true >/dev/null
  echo "  user $VIEWER_USER updated"
fi
kcadm set-password -r "$REALM" --username "$VIEWER_USER" --new-password "$VIEWER_PASSWORD" >/dev/null

# Assign qoc-user role only (no admin)
kcadm add-roles -r "$REALM" --uusername "$VIEWER_USER" --rolename qoc-user >/dev/null 2>&1 || true

# Audience mapper for viewer's client
CLI_ID="$(kcadm get clients -r "$REALM" -q clientId=qoc-cli 2>/dev/null | jq -r '.[0].id // empty')"
if [ -n "$CLI_ID" ]; then
  existing="$(kcadm get "clients/$CLI_ID/protocol-mappers/models" -r "$REALM" 2>/dev/null | jq -r '.[] | select(.name=="qoc-engine-audience") | .id' | head -1)"
  if [ -z "$existing" ]; then
    kcadm create "clients/$CLI_ID/protocol-mappers/models" -r "$REALM" \
      -s name=qoc-engine-audience -s protocol=openid-connect \
      -s protocolMapper=oidc-audience-mapper \
      -s 'config={"included.custom.audience":"qoc-engine","access.token.claim":"true","id.token.claim":"false","userinfo.token.claim":"false","introspection.token.claim":"true"}' >/dev/null
    echo "  audience mapper added to qoc-cli"
  fi
fi

echo
echo "Viewer user ready:"
echo "  Username: $VIEWER_USER"
echo "  Password: $VIEWER_PASSWORD"
echo "  Role:     qoc-user (read-only)"
