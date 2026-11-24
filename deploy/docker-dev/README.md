# QOC – Entwicklungsumgebung (JVM, Port 8070)

Kein Hot Reload: Der Container baut beim Start ein Quarkus **Fast-Jar** und
startet es. Die Konfiguration entspricht `start-host.sh`; `qoc-config` ist die
gemeinsame externe Konfigurationswurzel.

## Start

```bash
./deploy/docker-dev/deploy.sh up
# oder
cd deploy/docker-dev
docker compose up -d --build
```

- UI: http://localhost:8070/
- Logs: `./deploy/docker-dev/deploy.sh logs`
- Stop: `./deploy/docker-dev/deploy.sh down`

## Konfiguration

Die Werte kommen aus `deploy/.env` und dem `environment`-Block der
`docker-compose.yml`. Die wichtigsten Paritäten zu `start-host.sh`:

| Bereich | Wert |
|---|---|
| Workspace | `/app` (Repo-Root im Container) |
| Factory-Data / Workflows / Agents | `/data/qoc-config` (Mount von `../../qoc-config`) |
| Guardrails | `/data/qoc-config/guardrails/guardrails.yaml` |
| Permissions | `/data/qoc-config/permissions/defaults.yaml` |
| Templates | `/data/qoc-config/templates` |
| Storage | `postgres` / `postgresql` |
| Permissions | `ENGINE_PERMISSION_DEFAULT=allow-all`, `ASK_MODE=interactive` |
| Shell-Sandbox | aus (`ENGINE_SHELL_SANDBOX_ENABLED=false`) |
| Logs | `/data/log/llm.log`, JSON aus |

`qoc-config` wird als Ganzes nach `/data/qoc-config` gemountet. Damit werden
Node-Registry, Policies, Schemas, Workflows, Guardrails, Permissions und
Templates aus derselben Wurzel gelesen.

## Rebuild-Verhalten

| Variable | Bedeutung |
|---|---|
| `DEV_JVM_REBUILD=auto` (Default) | Baut neu, wenn das Fast-Jar fehlt oder Quellen neuer sind |
| `DEV_JVM_REBUILD=always` | Baut bei jedem Containerstart neu |
| `DEV_JVM_REBUILD=never` | Startet nur ein vorhandenes Fast-Jar |

Der Build läuft als `mvn -pl quarkus -am package -DskipTests`. Build-Time-
Einstellungen wie `ENGINE_DB_KIND`, `ENGINE_MEMORY_ENABLED` oder
`QUARKUS_OIDC_ENABLED` müssen beim Containerstart gesetzt sein, weil sie in das
Fast-Jar eingehen.

## Debugging

JDWP ist opt-in:

```bash
DEV_JVM_DEBUG=true docker compose up -d
```

Dann lauscht der Container auf `*:5006` (gemappt auf `localhost:5006`).

## Hinweise

- Das Host-`~/.m2` wird nach `/home/ubuntu/.m2` gemountet.
- Der Container läuft als `UID:GID` (Default `1000:1000`).
- `data/`, `log/` und `.env` sind gitignored.
- Die bwrap-Sandbox bleibt aus: unprivilegierte Container können hier keine
  Namespaces erzeugen.
- Der `ollama-bridge`-Dienst bleibt docker-spezifisch und ist nicht Teil der
  Host-Parität.
