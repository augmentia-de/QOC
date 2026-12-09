# Docker Native + OIDC (Local Keycloak) — QOC

This variant starts the QOC engine as a **native** container behind a
local **Keycloak** (port 8180). Login uses Authorization Code + PKCE;
the login button appears automatically because `/config.js` returns `oidcEnabled:true`.

## 1. Start Keycloak (One-Time)

```bash
cd deploy/keycloak
docker compose up -d            # Keycloak on http://localhost:8180 (container keycloak-local)
```

## 2. Create Realm/Clients/Users (One-Time, Idempotent)

```bash
cd /home/torsten/dev/my-projects/2oc/qoc
KEYCLOAK_URL=http://localhost:8180 ./deploy/keycloak/setup-keycloak.sh
```

Creates: realm `qoc`, clients `qoc-engine` (confidential), `qoc-ui` (public PKCE),
`qoc-cli` (direct grant; for curl tests only), users:

| User  | Password        | Role           |
|-------|-----------------|----------------|
| alice | `alice-password`| normal         |
| bob   | `bob-password`  | admin          |

## 3. Start QOC Native

```bash
cd deploy/docker-oidc-native
docker compose up -d
```

Important: `qoc-oidc-native` must be attached to the Keycloak network (already
registered in the compose file as the external network `qoc-keycloak_default`).

Access: **http://localhost:8081** → "Login" → `alice` / `alice-password`.

## Configuration (Already Set)

Backend (token validation):
```
ENGINE_SECURITY_MODE=oidc
QUARKUS_OIDC_ENABLED=true
QUARKUS_OIDC_AUTH_SERVER_URL=http://keycloak:8080/realms/qoc
QUARKUS_OIDC_TOKEN_ISSUER=http://localhost:8180/realms/qoc   # browser issuer
QUARKUS_OIDC_JWKS_PATH=http://keycloak:8080/realms/qoc/protocol/openid-connect/certs
QUARKUS_OIDC_TOKEN_AUDIENCE=qoc-engine
```

UI (`/config.js`, read by the browser):
```
ENGINE_UI_OIDC_ENABLED=true
ENGINE_UI_OIDC_ISSUER=http://localhost:8180/realms/qoc
ENGINE_UI_OIDC_CLIENT_ID=qoc-ui
ENGINE_UI_OIDC_AUDIENCE=qoc-engine
```

### Why the JWKS URL Is Set Explicitly

Keycloak runs with `KC_HOSTNAME=http://localhost:8180`. As a result, the
discovery document contains `jwks_uri=http://localhost:8180/...` — but inside the container,
`localhost` points to the container itself (not the host). Therefore the
backend loads the JWKS via the internal name `keycloak:8080`. Browser and backend
see the same issuer (`localhost:8180`) but fetch the keys internally.

## Native Build

The native binary **must be built inside the container** (the host has a newer
glibc than the container image). `DEV_NATIVE_REBUILD=never` ensures that
container restarts are immediate and do not rebuild every time.

If source code/UI has changed, rebuild once (memory-limited, otherwise
the host OOM killer kills the build with exit 137):

```bash
cd /home/torsten/dev/my-projects/2oc/qoc
# UI (if changed):
(cd apps/reactflow && npm run build:qoc)
# Native binary in the container:
docker run --rm \
  -v "$PWD":/app -v "$HOME/.m2:/home/qoc/.m2" \
  -e HOME=/tmp -e MAVEN_CONFIG=/home/qoc/.m2 \
  -e ENGINE_DB_KIND=postgresql -e ENGINE_DB_DRIVER=org.postgresql.Driver \
  -e ENGINE_FLYWAY_LOCATIONS=classpath:db/migration \
  -e QUARKUS_OIDC_ENABLED=true -u 1000:1000 \
  --entrypoint /bin/bash qoc-engine:dev-native \
  -lc 'cd /app && mvn -B -pl quarkus -am package -DskipTests -Djacoco.skip=true \
        -Dmaven.repo.local=/home/qoc/.m2/repository \
        -Dquarkus.package.type=native -Dquarkus.native.container-build=false \
        -Dquarkus.native.native-image-xmx=8g \
        -Dquarkus.arc.exclude-types=org.a2aproject.sdk.**'
# afterwards:
cd deploy/docker-oidc-native && docker compose restart
```

## Quick Test (Without Browser)

```bash
# Get a token via the test client (aud contains qoc-engine)
curl -s -X POST http://localhost:8180/realms/qoc/protocol/openid-connect/token \
  -d grant_type=password -d client_id=qoc-cli \
  -d username=alice -d password=alice-password \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])'
# -> use as Bearer against http://localhost:8081/api/health (200)
```

## Cleanup

Remove Keycloak including data:
```bash
cd deploy/keycloak && docker compose down -v   # -v deletes the realm volume
```
