# Konfigurierbare und dynamisch ladbare Nodes (Weg A)

> **Status:** Implementiert (2026-12-04)
> **Geltungsbereich:** Workflow-Engine ohne externe Node-JARs.
> **Entscheidung:** Neue Node-Typen entstehen aus Deskriptoren und vorhandenen
> Handlern. Java-Code wird für einen neuen Typ nicht benötigt.

## 1. Zwei Ebenen

### Node-Typ (Deskriptor)

Ein Deskriptor beschreibt, welche Node-Typen die Engine kennt:

- kanonische `id`
- `handler`, der den Typ ausführt
- `displayName`, `description`, `type`
- `inputSchema`/`outputSchema`
- `ui` mit Icon, Kategorie, Ports und Formularfeldern
- `defaults`, die für jede Instanz gelten
- optionale `aliases`, `version`, `enabled`, `deprecated`

Der Handler ist immer ein bereits vorhandener Handler. Typische Handler sind:

| Handler | Zweck |
|---|---|
| `mcp_call` | MCP-Tool aufrufen |
| `rest_call` | HTTP-Aufruf mit Methode/Headern/Body |
| `node_http_request` | HTTP-Aufruf mit Retry/Timeout |
| `node_json_extract` | JSON-Pfad aus Datei oder Inline-Daten lesen |

Ein Deskriptor darf einen Handler unter einem neuen Typnamen wiederverwenden.
Beispiel: `node_rest_json_request` nutzt `handler: rest_call`.

### Node-Instanz (Workflow-JSON)

Der Workflow setzt die konkreten `args` der Instanz. Instanzwerte überschreiben
Deskriptor-Defaults. Verschachtelte Maps werden rekursiv gemerged: Ein Preset
kann Standard-Header definieren, und eine Instanz kann einzelne Header
überschreiben, ohne alle zu wiederholen.

## 2. Ablage

```text
qoc-config/
├── registries/
│   ├── node_registry.yaml          # Basis, weiterhin gültig
│   └── node_types/
│       ├── mcp.yaml
│       ├── rest.yaml
│       ├── http.yaml
│       └── json.yaml
```

Ladereihenfolge:

1. `<factory-data>/registries/node_registry.yaml` (oder Classpath-Fallback)
2. `<factory-data>/registries/node_types/*.yaml`, sortiert nach Dateiname
3. `engine.registry.node.path` (`ENGINE_REGISTRY_NODE_PATH`), ersetzt
   Duplikate aus den vorherigen Quellen

Ein Duplikat zwischen Basis und `node_types/` ist ein Fehler. Nur der explizite
Override darf ersetzen.

## 3. Deskriptor-Beispiel

```yaml
- id: node_rest_json_request
  handler: rest_call
  type: deterministic
  displayName: REST JSON Request
  description: POSTet einen JSON-Body an einen Endpoint.
  version: 1
  allowedStatuses: [SUCCESS, RETRYABLE_FAILURE, NON_RETRYABLE_FAILURE]
  defaults:
    args:
      method: POST
      headers:
        Content-Type: application/json
  inputSchema:
    type: object
    properties:
      url: { type: string }
      method: { type: string, enum: [GET, POST, PUT, PATCH, DELETE] }
      headers: { type: object }
      body: { type: string }
    required: [url]
  outputSchema:
    type: object
    properties:
      status: { type: string }
      http_status: { type: integer }
      body: { }
  ui:
    icon: rest
    category: integration
    ports: { in: true, out: true, error: true }
    fields:
      - { name: url, label: URL, type: text, required: true }
      - { name: method, label: Method, type: select, options: [GET, POST, PUT, PATCH, DELETE] }
      - { name: headers, label: Headers (JSON), type: textarea }
      - { name: body, label: Request Body, type: textarea }
```

Der Workflow verwendet `type: node_rest_json_request`. Die Engine löst
`handler: rest_call` auf und merged die Defaults mit den Instanz-Args.

## 4. Mitgelieferte Presets

| Typ | Handler | Zweck |
|---|---|---|
| `node_mcp_builtin_hash_check` | `mcp_call` | Built-in `hash_checker` mit festem Server/Tool |
| `node_rest_json_request` | `rest_call` | JSON-POST mit Default-Headern |
| `node_http_json_request` | `node_http_request` | HTTP mit Timeout/Retry-Defaults |
| `node_json_extract_status` | `node_json_extract` | `status`-Feld extrahieren |

Die vorhandenen Typen `mcp_call`, `rest_call`, `node_http_request` und
`node_json_extract` bleiben unverändert verwendbar. Die Presets sind additiv.

## 5. Dynamischer Reload

```http
POST /api/node-types/reload
POST /api/node-types/reload?mode=warn
```

Ablauf:

1. YAML-Dateien neu lesen.
2. Deskriptoren validieren: IDs, Aliases, Handler, Schemas.
3. Gespeicherte Workflows gegen den neuen Catalog prüfen.
4. Catalog atomar tauschen.
5. Neue Types sind für neue Läufe und die UI sichtbar.

Strict ist der Default. Wenn ein gespeicherter Workflow einen entfernten Typ
oder einen nicht verfügbaren Handler verwendet, antwortet der Endpoint mit
`409 Conflict` und tauscht den Catalog nicht. `?mode=warn` tauscht trotzdem und
liefert die Konflikte als Warnungen.

Laufende Workflows behalten den Catalog-Snapshot, den ihr Executor beim Start
erhalten hat. Ein Reload wirkt nur auf neue Läufe.

## 6. Validierung

- `GraphCompiler` akzeptiert Built-ins, aktive Catalog-IDs und Aliases.
- Deaktivierte Deskriptoren (`enabled: false`) werden weder angeboten noch
  validiert.
- Statische Node-Args werden gegen `inputSchema` geprüft. Enthält ein Wert
  einen Template-Platzhalter (`${...}`), wird die Schema-Prüfung für diesen
  Node übersprungen; die Auflösung erfolgt zur Laufzeit.
- Ein Deskriptor-Handler, der im Dispatcher fehlt, wird beim Laden als Warnung
  gemeldet. Verwendet ein Workflow ihn, blockiert der Strict-Reload.

## 7. UI

`GET /api/node-types` liefert:

- `handler`, `defaults`, `aliases`, `version`, `enabled`, `deprecated`
- `ui.category`, `ui.icon`, `ui.ports`, `ui.fields`
- `inputSchema`/`outputSchema`

Die ReactFlow-Palette gruppiert nach `ui.category` (Fallback: `type`) und
rendert unbekannte Typen mit dem generischen Node-Renderer. Das
`NodeConfigPanel` nutzt zuerst `ui.fields`; ohne Felder fällt es auf die
bisherigen Felddefinitionen und danach auf den JSON-Args-Editor zurück.
`Reload Node Types` ruft den Reload-Endpoint auf und aktualisiert die Palette.

## 8. Neuen Node-Typ anlegen

1. YAML-Datei unter `qoc-config/registries/node_types/` anlegen.
2. Einen vorhandenen Handler referenzieren.
3. Defaults, `inputSchema` und `ui.fields` setzen.
4. `POST /api/node-types/reload` ausführen.
5. Workflow speichern/validieren und in der Palette verwenden.

Wenn neue fachliche Logik nötig ist, die kein vorhandener Handler abdeckt:
`mcp_call`/`rest_call` an einen externen Dienst delegieren. Externe Node-JARs
sind nicht Teil von Weg A.

## 9. Egress- und SSRF-Schutz

`rest_call` und `node_http_request` prüfen jede URL vor dem HTTP-Aufruf mit
`HttpEgressPolicy`:

- Nur `http` und `https` sind erlaubt.
- Loopback, Link-Local, Site-Local und IPv6-Unique-Local sind standardmäßig
  blockiert.
- Die Cloud-Metadata-Adressen `169.254.169.254` und `fd00:ec2::254` sind auch
  mit `allow-private` blockiert, außer sie stehen explizit in der Allowlist.
- Ein blockierter Aufruf liefert `status: EGRESS_BLOCKED` und
  `GlobalStatus.POLICY_REJECTED`; die Begründung steht in `reason`.

Konfiguration über System-Property oder Umgebungsvariable:

| Property | Env | Default |
|---|---|---|
| `engine.http.egress.enabled` | `ENGINE_HTTP_EGRESS_ENABLED` | `true` |
| `engine.http.egress.allowed-hosts` | `ENGINE_HTTP_EGRESS_ALLOWED_HOSTS` | leer |
| `engine.http.egress.allow-private` | `ENGINE_HTTP_EGRESS_ALLOW_PRIVATE` | `false` |
| `engine.http.egress.require-tls` | `ENGINE_HTTP_EGRESS_REQUIRE_TLS` | `false` |

`allowed-hosts` akzeptiert Hostnamen, exakte IPs und CIDRs, kommasepariert.
`*` erlaubt jeden Host, hält aber die Scheme-/TLS-Prüfung aktiv.

```bash
# Interner Service im vertrauenswürdigen Netz
export ENGINE_HTTP_EGRESS_ALLOWED_HOSTS="payments.internal,10.20.0.0/16"
```

Die Prüfung löst den Host auf und prüft alle zurückgegebenen Adressen. Ein
DNS-Rebinding zwischen Prüfung und Verbindung ist damit nicht vollständig
ausgeschlossen; für Hochsicherheits-Deployments gehört zusätzlich ein
Netzwerk-Egress-Proxy dazu.

## 10. Native

Weg A ist native-kompatibel, solange keine Node-JARs geladen werden. YAML-
Deskriptoren liegen als Resource oder im externen `qoc-config`-Verzeichnis.
ServiceLoader wird nur für die vorhandenen Handler-Module genutzt, nicht für
Node-Typen aus externen JARs.

## 11. Referenzen

- [`docs/plans/done/weg-a-konfigurierbare-dynamische-nodes.md`](../plans/done/weg-a-konfigurierbare-dynamische-nodes.md)
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/registry/NodeTypeCatalogLoader.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/NodeConfigMerger.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/NodeTypeCatalogService.java`
- [`docs/plans/active/qoc-app-plugin-platform.md`](../plans/active/qoc-app-plugin-platform.md) (Abgrenzung zu JAR-Plugins)
