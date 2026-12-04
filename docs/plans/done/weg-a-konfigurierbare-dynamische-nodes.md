# Plan: Weg A — Konfigurierbare und dynamisch ladbare Nodes ohne externe JARs

**Status:** Implemented (2026-12-04 23:05)
**Entscheidung:** Für den aktuellen Bedarf werden **keine externen JARs** geladen.
Neue Nodes entstehen ausschließlich aus **Deskriptoren + vorhandenen generischen
Handlern**. Die vorhandenen Nodes `mcp_call`, `rest_call`, `node_json_extract`
und `node_http_request` werden descriptor-getrieben, konfigurierbar und zur
Laufzeit reloadbar.
**Nicht Teil dieses Plans:** `DynamicNodeLoader`, `QocPlugin`,
`qoc-plugin-api`, externe Plugin-JARs, neue Java-Handler in Fremd-JARs.

## Umsetzung (Kurzfassung)

- `NodeDescriptor` trägt `handler`, `defaults`, `aliases`, `version`, `enabled`
  und `deprecated`.
- `NodeTypeCatalog` + `NodeTypeCatalogLoader` laden Basisdatei,
  `registries/node_types/*.yaml` und den expliziten Override.
- `GraphCompiler` validiert gegen den Catalog-Snapshot und prüft statische
  Node-Args gegen `inputSchema`.
- `DefaultNodeDispatcher` löst den Deskriptor-Handler auf und merged Defaults
  mit den Instanzwerten (`NodeConfigMerger`).
- `WorkflowExecutor`/`WorkflowRecovery`/`WorkflowRunnerMain` arbeiten mit
  einem Catalog-Snapshot pro Lauf.
- `POST /api/node-types/reload` lädt Deskriptoren neu; Strict blockiert das
  Entfernen verwendeter Typen, `?mode=warn` installiert trotzdem.
- `qoc-config/registries/node_types/` enthält Presets für `mcp_call`,
  `rest_call`, `node_http_request` und `node_json_extract`.
- Die ReactFlow-Palette und das NodeConfigPanel nutzen `/api/node-types` und
  `ui.fields`, inklusive Reload-Button.
- Tests: 456 workflow-runner-Tests, neue Catalog-/Merge-/Defaults-/
  GraphCompiler-Tests, Quarkus-Service-/Resource-Tests; `mvn test` grün.

---

## 1. Ziel

Ein Node-Typ soll nicht mehr allein durch Java-Code in
`BuiltInNodeContributor`/`DefaultNodeDispatcher` entstehen, sondern durch einen
Eintrag in `qoc-config`:

- **Deskriptor** beschreibt ID, Handler, Kategorie, Schemas, UI und Defaults.
- **Handler** ist ein bereits vorhandener generischer Handler
  (`mcp_call`, `rest_call`, `node_json_extract`, `node_http_request`, …).
- **Dynamisch ladbar** heißt: Deskriptoren werden beim Start und per Reload
  geladen; neue/entfernte/geänderte Node-Typen werden ohne JVM-Neustart
  wirksam.
- **Konfigurierbar** heißt: Defaults, Aliases, Schemas und UI-Felder stehen in
  YAML, nicht im Java-Code.
- **Kein Java-Plugin**: Wenn eine neue fachliche Logik nötig ist, wird sie
  über `mcp_call`/`rest_call` an einen externen Dienst delegiert oder in einem
  späteren Plan (Weg B/C) als JAR/Plugin ergänzt.

---

## 2. Nicht-Ziele

- Kein `URLClassLoader`, kein `ServiceLoader` für neue Node-Handler aus JARs.
- Keine Änderung an `qoc-plugin-api`.
- Keine neue native Plugin-Infrastruktur.
- Keine freie Java-Ausführung aus YAML.
- Keine automatische Übernahme beliebiger Klassen aus dem Classpath.
- Keine Änderung der Workflow-Definitionen für bestehende Nodes, außer wo
  Deskriptoren ergänzt werden.

---

## 3. Ist-Zustand und Befunde

### 3.1 Was heute existiert

- `NodeDescriptor` (`workflow-runner/.../registry/NodeDescriptor.java`) enthält
  bereits:
  - `id`, `type`, `displayName`, `description`
  - `inputSchema`, `outputSchema`
  - `ui`
  - `allowedStatuses`
- `NodeRegistry` lädt `node_registry.yaml` und hält Descriptors + Aliases.
- `NodeRegistryLoader` löst eine Datei auf:
  1. `engine.registry.node.path`
  2. `<factory-data>/registries/node_registry.yaml`
  3. Classpath `/registry/node_registry.yaml`
  4. leer.
- `GraphCompiler.validNodeTypes()` = `BUILT_IN_NODE_TYPES` ∪ Registry-IDs ∪
  Aliases (`GraphCompiler.java:104-110`).
- `DefaultNodeDispatcher` registriert Built-in-Handler, eine hardcodierte
  Factory-Contributor-Liste und ServiceLoader-Contributors.
- `mcp_call` und `rest_call` sind Built-in-Handler
  (`DefaultNodeDispatcher.handleMcpCall/handleRestCall`).
- `node_json_extract` und `node_http_request` sind Handler aus
  `workflow-runner-utils` (`UtilsNodeContributor`), mit Registry-Einträgen.
- `NodeTypesResource` liefert `/api/node-types` aus Registry + fehlenden
  Built-ins.
- `WorkflowRecovery.installNodeRegistry()` installiert die Registry beim Start.
- `Engine.reloadConfig()` lädt Skills/Agents/Tools neu, aber **nicht** die
  Node-Registry.

### 3.2 Konkrete Lücken

1. **Built-in-Liste ist hartkodiert**
   - `GraphCompiler.BUILT_IN_NODE_TYPES` enthält Typen, die nicht aus der
     Registry kommen. `mcp_call`/`rest_call` sind z. B. nur dort, nicht in
     `node_registry.yaml`.
2. **Handler und Typ sind gekoppelt**
   - Ein Typ wird über `node.type()` direkt im Handler-Map gesucht. Es gibt
     keine Möglichkeit, einen vorhandenen Handler unter einem neuen,
     konfigurierten Typnamen zu verwenden (Preset).
3. **Keine Defaults aus Deskriptoren**
   - `mcp_call` liest `mcpServer`/`mcpTool` aus `NodeData`, `rest_call` liest
     `url`/`method` aus `args`. Deskriptoren können keine Defaults liefern.
4. **Registry ist nur eine Datei**
   - `NodeRegistryLoader` lädt genau eine YAML-Datei. Es gibt kein
     `node_types/*.yaml`-Verzeichnis und keinen Merge.
5. **Kein Reload**
   - `GraphCompiler` und `DefaultNodeDispatcher` halten die Registry bzw.
     Handler-Map. Änderungen an `node_registry.yaml` benötigen einen Neustart.
6. **Keine Validierung der Node-Args**
   - `inputSchema`/`outputSchema` eines Deskriptors werden von der UI genutzt,
     aber nicht beim Speichern/Ausführen eines Workflows validiert.
7. **UI nutzt `/api/node-types` nicht**
   - Die ReactFlow-Palette und der Node-Config-Panel sind derzeit hartkodiert;
     Deskriptoren kommen dort nicht an.
8. **Globaler statischer GraphCompiler-Zustand**
   - `GraphCompiler.useNodeRegistry(...)` ist prozessglobal. Mehrere
     Engines/Apps mit unterschiedlichen Node-Sets teilen sich den Zustand.
9. **Typ/Handler-Divergenz**
   - Ein Typ kann in `BUILT_IN_NODE_TYPES` stehen, aber der Handler fehlt
     (z. B. Factory deaktiviert). Umgekehrt kann ein Handler existieren, aber
     der Typ ist nicht validierbar.
10. **Tests prüfen nur eine Quelle**
    - `AllNodesHandlerCoverageTest` prüft Registry + Built-in-Contributor;
      Deskriptor-Defaults, Presets und Reload sind nicht abgedeckt.

---

## 4. Zielarchitektur

```text
qoc-config/
├── registries/
│   ├── node_registry.yaml         # Basis/legacy, bleibt gültig
│   └── node_types/                # neu: einzelne Deskriptoren
│       ├── mcp.yaml
│       ├── rest.yaml
│       ├── json.yaml
│       └── http.yaml

NodeTypeCatalog (pro Engine/App, atomar austauschbar)
├── Descriptors (id, handler, defaults, schemas, ui, aliases)
├── Handler-Mapping (descriptor.handler -> vorhandener NodeHandler)
└── Validierungsregeln

GraphCompiler.validate(def, catalog)
DefaultNodeDispatcher(catalog)
        │
        └── effektive Node-Konfiguration = descriptor.defaults + node.data
```

### 4.1 Zwei Ebenen der Konfiguration

1. **Node-Typ-Ebene (Deskriptor)**
   - Welche Typen existieren?
   - Welcher Handler führt sie aus?
   - Welche Defaults, Schemas, UI-Felder und Aliases gelten?
2. **Node-Instanz-Ebene (Workflow-JSON)**
   - Welche konkreten `args` setzt der Workflow-Autor?
   - Instanz-Args überschreiben Deskriptor-Defaults.

### 4.2 Handler-Mapping statt Klassenname

Ein Deskriptor bekommt ein neues Feld `handler`. Es verweist auf einen
**vorhandenen** Handler, nicht auf eine Klasse aus einem JAR:

```yaml
- id: node_rest_payment_authorize
  handler: rest_call
  displayName: Payment Authorize
  defaults:
    args:
      method: POST
      url: "https://payments.example/authorize"
      headers:
        Content-Type: application/json
  inputSchema:
    type: object
    properties:
      amount: { type: number }
      currency: { type: string }
```

Der Dispatcher löst `handler: rest_call` gegen die vorhandene Handler-Map auf.
Ein neuer Java-Handler ist dafür nicht nötig.

### 4.3 Effektive Node-Konfiguration

Vor dem Dispatch wird eine **effektive Node-Kopie** gebaut:

1. `descriptor.defaults` (Basisschicht)
2. `node.data()` (Workflow-Instanz, gewinnt)
3. Template-Auflösung wie bisher zur Laufzeit

Für `mcp_call` werden `mcpServer`/`mcpTool` aus Defaults in die effektiven
`NodeData`-Felder übernommen; für `rest_call`/`node_http_request`/`node_json_extract`
werden `defaults.args` mit `node.data.args` zusammengeführt (Instanz gewinnt).

---

## 5. Deskriptor-Schema (Erweiterung)

Bestehende Felder bleiben kompatibel. Neu:

```yaml
- id: node_http_request_example
  handler: node_http_request          # neu; default = id
  type: deterministic
  displayName: HTTP Request (Example)
  description: ...
  version: 1
  enabled: true
  deprecated: false
  aliases: [http_example]             # optional; Alias -> kanonische ID
  defaults:                           # neu
    args:
      method: GET
      timeout_seconds: 30
      retries: 1
    mcpServer: ""                     # nur für mcp_call relevant
    mcpTool: ""
  inputSchema: { ... }
  outputSchema: { ... }
  ui:
    icon: http
    category: integration
    ports: { in: true, out: true, error: true }
    fields:
      - { name: url, label: URL, type: text, required: true }
      - { name: method, label: Method, type: select, options: [GET, POST, PUT, PATCH, DELETE] }
```

### Regeln

- `id` ist kanonisch und eindeutig.
- `handler` muss in der Handler-Map existieren; sonst ist der Deskriptor
  ungültig (fail-fast beim Laden).
- `handler` darf auf einen Built-in- oder Utils-Handler zeigen.
- `defaults` werden nur auf fehlende Felder angewendet; Instanzwerte gewinnen.
- `aliases` müssen auf existierende IDs zeigen; doppelte Aliases sind ein
  Fehler.
- `inputSchema`/`outputSchema` müssen gültige JSON-Schemas sein.
- `ui.fields` sind optional; ohne sie gilt der generische JSON-Args-Editor.
- Keine `className`-/`class`-Felder. Kein dynamisches Java-Laden.

---

## 6. Beispiele für die vorhandenen Nodes

### 6.1 `mcp_call`

`mcp_call` bleibt ein generischer Handler. Ein Deskriptor kann ihn als
benannten, vorkonfigurierten Node-Typ anbieten:

```yaml
- id: node_mcp_hash_check
  handler: mcp_call
  type: deterministic
  displayName: MCP Hash Check
  description: Ruft den Built-in-MCP-Tool hash_checker auf.
  defaults:
    mcpServer: builtin
    mcpTool: hash_checker
    args:
      algorithm: sha256
  inputSchema:
    type: object
    properties:
      file: { type: string }
    required: [file]
  outputSchema:
    type: object
    properties:
      status: { type: string }
      hash: { type: string }
  ui:
    icon: mcp
    fields:
      - { name: file, label: File, type: text, required: true }
```

Der Workflow kann dann `type: node_mcp_hash_check` verwenden, ohne
`mcpServer`/`mcpTool` bei jeder Instanz zu wiederholen.

### 6.2 `rest_call`

```yaml
- id: node_rest_payment_authorize
  handler: rest_call
  type: deterministic
  displayName: Payment Authorize
  description: POST auf den Payment-Authorize-Endpunkt.
  defaults:
    args:
      method: POST
      url: "https://payments.example/authorize"
      headers:
        Content-Type: application/json
  inputSchema:
    type: object
    properties:
      amount: { type: number }
      currency: { type: string, pattern: "^[A-Z]{3}$" }
      idempotencyKey: { type: string }
    required: [amount, currency]
  ui:
    icon: rest
    fields:
      - { name: amount, label: Amount, type: number, required: true }
      - { name: currency, label: Currency, type: text, required: true }
      - { name: idempotencyKey, label: Idempotency Key, type: text }
```

Instanz-Args im Workflow überschreiben `amount`, `currency`, optional
`idempotencyKey`; URL/Method/Headers kommen aus den Defaults.

### 6.3 `node_http_request`

```yaml
- id: node_http_request_json
  handler: node_http_request
  type: deterministic
  displayName: HTTP JSON Request
  description: HTTP-Aufruf mit JSON-Antwort und Retry.
  defaults:
    args:
      method: GET
      timeout_seconds: 30
      retries: 1
  inputSchema:
    type: object
    properties:
      url: { type: string }
      method: { type: string, enum: [GET, POST, PUT, PATCH, DELETE] }
      headers: { type: object }
      body: { type: string }
      timeout_seconds: { type: integer, minimum: 1 }
      retries: { type: integer, minimum: 0 }
    required: [url]
  outputSchema:
    type: object
    properties:
      status: { type: string }
      http_status: { type: integer }
      response_json: {}
  ui:
    icon: http
    fields:
      - { name: url, label: URL, type: text, required: true }
      - { name: method, label: Method, type: select, options: [GET, POST, PUT, PATCH, DELETE] }
```

### 6.4 `node_json_extract`

`node_json_extract` ist bereits descriptor-fähig. Ergänzt werden Defaults und
eine UI-Feldliste:

```yaml
- id: node_json_extract_status
  handler: node_json_extract
  type: deterministic
  displayName: JSON Status Extract
  description: Extrahiert das Feld status aus einer JSON-Datei.
  defaults:
    args:
      jsonPath: "status"
      outputKey: "status"
      stateKey: "lastStatus"
  inputSchema:
    type: object
    properties:
      file: { type: string }
      data: { type: string }
      jsonPath: { type: string, default: "status" }
      outputKey: { type: string, default: "status" }
      stateKey: { type: string, default: "lastStatus" }
  ui:
    icon: json
    fields:
      - { name: file, label: File, type: text }
      - { name: jsonPath, label: JSON Path, type: text, default: "status" }
```

---

## 7. Dynamisches Laden und Reload

### 7.1 Quellen

`NodeTypeCatalogLoader` lädt:

1. `registries/node_registry.yaml` (Basis, abwärtskompatibel)
2. `registries/node_types/*.yaml` (optional, sortiert nach Dateiname)
3. external override: `engine.registry.node.path` (eine Datei) — gewinnt
4. classpath `/registry/node_registry.yaml` (Fallback für Tests/Standalone)

Für Weg A gibt es **keine** JAR-Fragmente, keine `META-INF/qoc`-Suche.

### 7.2 Reload-Endpoint

**Empfehlung:** `POST /api/node-types/reload`

Ablauf:

1. YAML-Dateien neu einlesen.
2. Descriptors parsen und validieren:
   - IDs/Aliases eindeutig
   - `handler` existiert
   - Schemas gültig
   - Defaults typkompatibel
3. Neuen `NodeTypeCatalog` bauen.
4. Kompatibilitätsprüfung:
   - Standard: **strict** — wenn ein gespeicherter Workflow einen entfernten
     Typ referenziert, Reload ablehnen (`409 Conflict` mit Liste).
   - Optional: `?mode=warn` — Reload zulassen, aber Workflows als „invalid“
     markieren.
5. Atomarer Swap (`AtomicReference<NodeTypeCatalog>`).
6. `GraphCompiler`/`DefaultNodeDispatcher`/`/api/node-types` lesen den neuen
   Catalog.
7. Antwort: geladene Typen, Aliases, Warnungen, ggf. abgelehnte Workflows.

### 7.3 In-Flight-Runs

- `WorkflowExecutor` erzeugt pro Run einen `DefaultNodeDispatcher` mit dem
  **beim Run-Start aktuellen** Catalog.
- Ein Reload wirkt nur auf neue Runs.
- Laufende Runs behalten ihren Catalog-Snapshot; das verhindert, dass ein
  laufender Graph plötzlich einen anderen Handler/Typ sieht.
- Optional: `WorkflowRunSnapshot` speichert den Catalog-Hash für Audits.

### 7.4 Startup

- `WorkflowRecovery.installNodeRegistry()` baut den Catalog und übergibt ihn
  an `GraphCompiler` (per Engine) und an den Dispatcher.
- Kein globaler statischer `GraphCompiler`-State mehr nötig; für
  Rückwärtskompatibilität bleibt `useNodeRegistry` als Brücke.

---

## 8. Validierung

### 8.1 Beim Laden eines Deskriptors

- `id` nicht leer, keine Duplikate.
- `handler` nicht leer und in der Handler-Map vorhanden.
- `defaults` nur bekannte Felder? (Warnung bei unbekannten).
- `inputSchema`/`outputSchema` parsebar (`JsonSchema`).
- `aliases` eindeutig und nicht auf sich selbst.
- `enabled=false` → Typ wird nicht validiert/angeboten, Handler bleibt intern.

### 8.2 Beim Speichern/Validieren eines Workflows

- `GraphCompiler.validate` nutzt den Catalog.
- Für jeden Node:
  - Typ im Catalog?
  - `handler` auflösbar?
  - effektive Args gegen `inputSchema` validieren (Template-Platzhalter
    überspringen).
- `outputSchema` optional: Warnung, wenn der Node keinen `outputContract`
  deklariert, aber einen Output-Schema-Descriptor hat.

### 8.3 Beim Reload

- Alle gespeicherten Workflows gegen den neuen Catalog prüfen.
- Strict-Mode: Reload blockieren, wenn ein Workflow invalide würde.
- Warn-Mode: Reload zulassen, Workflows markieren; UI zeigt Warnung.

---

## 9. UI

### 9.1 `/api/node-types`

- Liefert jetzt zusätzlich:
  - `handler`
  - `defaults`
  - `ui.category`, `ui.icon`, `ui.fields`, `ui.ports`
  - `aliases`
  - `enabled`, `deprecated`, `version`
- Gruppierung nach `ui.category`/Contributor.

### 9.2 ReactFlow

- Palette aus `/api/node-types` statt hartkodierter `NODE_PALETTE`.
- GenericNode rendert unbekannte Typen anhand `ui.icon`/`ui.ports`.
- `NodeConfigPanel`:
  1. Spezialisierte Panels (z. B. Agent, HITL) gewinnen.
  2. Sonst `ui.fields` rendern.
  3. Sonst JSON-Args-Editor.
- `node.data.args` wird gegen `inputSchema` validiert; Fehler inline.
- Reload-Button/Status in der UI; nach Reload Palette aktualisieren.

### 9.3 Bestehende Workflows

- Keine Migration nötig: `mcp_call`/`rest_call`/`node_json_extract`/
  `node_http_request` bleiben unter ihren IDs verwendbar.
- Neue Presets sind additiv.
- Entfernte/umbenannte Typen werden im Strict-Reload blockiert.

---

## 10. Datei- und Code-Änderungen

### 10.1 `workflow-runner`

- `registry/NodeDescriptor.java`
  - `handler`, `defaults`, `aliases`, `version`, `enabled`, `deprecated`
  - `ui` bleibt `JsonNode`; Helfer für `category`/`fields`.
- `registry/NodeRegistry.java`
  - `register(NodeDescriptor)`, `addAlias`, `merge`, `remove` (nur intern)
  - `handlerOf(id)`, `defaultsOf(id)`
  - Duplikat-/Alias-Validierung.
- `registry/NodeRegistryLoader.java`
  - Laden von Basisdatei + `node_types/*.yaml`
  - Merge-Reihenfolge, Fehler bei Duplikaten.
- `registry/NodeTypeCatalog.java` (neu)
  - Descriptors + Handler-Map + Validierung
  - `handler(String id)`, `descriptor(String id)`, `effectiveConfig(...)`.
- `registry/NodeTypeCatalogLoader.java` (neu)
  - Dateien/Verzeichnis laden, Catalog bauen.
- `validation/GraphCompiler.java`
  - `validate(def, NodeTypeCatalog)`; Built-in-Liste nur noch Fallback.
  - `useNodeRegistry` bleibt für Altlasten, aber per Engine bevorzugt.
- `runner/DefaultNodeDispatcher.java`
  - Konstruktor mit Catalog.
  - Dispatch: Typ → Descriptor → Handler; Defaults anwenden.
  - `mcp_call`/`rest_call`-Defaults berücksichtigen.
- `runner/WorkflowExecutor.java`
  - Catalog beim Run-Start auflösen, an Dispatcher geben.
  - Catalog-Snapshot im Context für In-Flight-Runs.

### 10.2 `workflow-runner-utils`

- Keine neuen Handler.
- `node_http_request`/`node_json_extract` bleiben unverändert; sie werden
  lediglich descriptor-getrieben aufgerufen.
- Ggf. `HttpRequestNode`/`JsonExtractNode` um `defaults`-kompatible
  Argumentlesung ergänzen (falls nicht schon über `NodeDispatchHelper`).

### 10.3 `quarkus`

- `NodeTypesResource`
  - Catalog statt globaler GraphCompiler-Registry.
  - Neue Felder ausgeben.
- Neuer `NodeTypeReloadResource` oder Erweiterung von `POST /api/config/reload`
  um `POST /api/node-types/reload`.
- `WorkflowRecovery`
  - Catalog bauen, an GraphCompiler/Executor übergeben.
- `WorkflowResource`
  - Validierung mit Catalog; Fehlermeldungen mit Typ/Handler.

### 10.4 `qoc-config`

- `registries/node_registry.yaml`: Deskriptoren für `mcp_call`, `rest_call`
  ergänzen; `node_json_extract`/`node_http_request` um `handler`, `defaults`,
  `ui.fields` erweitern.
- `registries/node_types/` neu:
  - `mcp.yaml`, `rest.yaml`, `json.yaml`, `http.yaml`
  - Beispiel-Presets (siehe §6)
- `registries/node_registry.yaml` bleibt als Basis; die neuen Dateien sind
  additiv.
- `workflows/wf_all_tools.json` ggf. um Preset-Nodes ergänzen (nur wenn
  gewünscht; die Original-IDs bleiben).

### 10.5 ReactFlow

- `services/nodeTypes.ts` (neu): `/api/node-types` laden, cachen, Reload.
- `components/workflowNodes.tsx`: Palette/GenericNode aus Deskriptoren.
- `components/NodeConfigPanel.tsx` (oder bestehendes Panel): `ui.fields`.
- `EditorPage.tsx`: Reload-Button/Status.

### 10.6 Tests

- `NodeDescriptorTest`
- `NodeRegistryMergeTest`
- `NodeTypeCatalogTest`
- `NodeTypeCatalogReloadTest`
- `GraphCompilerConfiguredNodesTest`
- `DefaultNodeDispatcherDefaultsTest`
- `NodeTypeReloadResourceTest`
- `AllNodesHandlerCoverageTest` an Catalog anpassen
- E2E: `mcp_call` (builtin), `rest_call` gegen lokalen HTTP-Server,
  `node_http_request`, `node_json_extract`.
- UI: Palette/Config-Panel-Test.

---

## 11. Implementierungsphasen

### Phase 0 — Deskriptor-Modell (ohne Verhalten)

1. `NodeDescriptor` um `handler`/`defaults`/`aliases`/`version`/`enabled`
   erweitern.
2. Parser/Loader anpassen; bestehende YAML bleibt gültig.
3. Tests für Parsing/Defaults.

**Akzeptanz:** `mvn test` grün; bestehende Workflows unverändert.

### Phase 1 — Catalog + GraphCompiler/Dispatcher

1. `NodeTypeCatalog` + Loader.
2. `GraphCompiler.validate(def, catalog)`.
3. `DefaultNodeDispatcher` nutzt Catalog + Handler-Mapping.
4. `WorkflowExecutor`/`WorkflowRecovery` übergeben den Catalog.
5. `mcp_call`/`rest_call`/`node_json_extract`/`node_http_request` als
   Deskriptoren mit `handler`.

**Akzeptanz:** Ein Workflow mit `node_rest_payment_authorize` (Preset)
validiert und läuft; Handler ist `rest_call`.

### Phase 2 — Dynamischer Reload

1. `POST /api/node-types/reload`.
2. Atomarer Swap; Strict-/Warn-Modus.
3. In-Flight-Run-Snapshot.
4. `/api/node-types` liefert neue Typen.

**Akzeptanz:** Neuer Deskriptor wird ohne Neustart sichtbar; entfernter Typ
wird im Strict-Mode blockiert.

### Phase 3 — Validierung + UI

1. Effektive Args gegen `inputSchema`.
2. UI-Palette aus `/api/node-types`.
3. GenericNode/NodeConfigPanel mit `ui.fields`.
4. Reload-Status in der UI.

**Akzeptanz:** Ein neuer Node-Typ erscheint in der Palette und ist ohne
JSON-Handarbeit konfigurierbar.

### Phase 4 — Beispiele + Doku

1. Presets für `mcp_call`/`rest_call`/`node_json_extract`/`node_http_request`.
2. `wf_all_tools`/Tests erweitern.
3. Doku: neues `docs/guides/20-configurable-nodes.md`.
4. `.ai/FACTS.md`, `.ai/memory/LESSONS_LEARNED.md`, Ledger.

---

## 12. Testplan im Detail

### Unit

- **Descriptor-Parsing**
  - `handler` fehlt → Default = `id`
  - `defaults` werden korrekt gelesen
  - ungültige Aliases/Duplikate → Fehler
- **Registry-Merge**
  - Basis + `node_types/*.yaml`
  - externe Datei überschreibt Basis
  - Duplikat ohne Override → Fehler
- **Catalog**
  - Handler-Mapping vorhanden
  - fehlender Handler → Fehler
  - `effectiveConfig` merged Defaults + Instanz
- **GraphCompiler**
  - konfigurierter Typ gültig
  - unbekannter Typ ungültig
  - Alias gültig
- **Dispatcher**
  - `mcp_call`-Preset setzt `mcpServer`/`mcpTool`
  - `rest_call`-Preset setzt `url`/`method`
  - Instanz-Args überschreiben Defaults
  - unbekannter Handler → deterministischer Fehler

### Integration

- **Reload**
  - Typ hinzufügen → `/api/node-types` enthält ihn
  - Workflow mit neuem Typ speichern/validieren
  - Typ entfernen → Strict-Reload 409; Warn-Reload 200 + Workflow-Warnung
  - laufender Run behält alten Catalog
- **E2E**
  - `mcp_call` mit `mcpServer=builtin`, `mcpTool=hash_checker`
  - `rest_call` gegen lokalen `HttpServer` (200/400/Timeout)
  - `node_http_request` mit Retry/Timeout
  - `node_json_extract` aus Datei und Inline-Daten
- **UI**
  - Palette lädt Deskriptoren
  - `ui.fields` rendert Felder
  - Reload aktualisiert Palette

### Regressions

- `AllWorkflowsStructuralValidationTest`
- `AllNodesWorkflowTest`
- `AllNodesHandlerCoverageTest`
- bestehende `mcp_call`/`rest_call`-Workflows
- `wf_all_tools`

---

## 13. Risiken und offene Fragen

1. **Config-Tippfehler** können viele Workflows invalidieren.
   - Gegenmaßnahme: fail-fast, Strict-Reload, Validierung aller Workflows.
2. **`rest_call`/`node_http_request` sind mächtige Egress-Pfade.**
   - SSRF/Allowlist/Policy prüfen; `rest_call` hat aktuell keinen
     Egress-Filter. Das ist ein separates Security-Thema.
3. **Template-Platzhalter vs. Schema-Validierung**
   - Args mit `${...}` können nicht statisch validiert werden; nur statische
     Werte prüfen, Rest zur Laufzeit.
4. **Reload-Sicherheit bei laufenden Runs**
   - Snapshot pro Run; alte Handler/Deskriptoren bleiben für den Run gültig.
5. **UI-Felder decken nicht alle Fälle ab**
   - Fallback JSON-Args-Editor; `ui.fields` nur für einfache Typen.
6. **`mcp_call`-Defaults**
   - `mcpServer`/`mcpTool` sind NodeData-Felder, nicht Args; die
     Default-Merge-Logik muss beide Ebenen kennen.
7. **Globaler GraphCompiler-State**
   - Vollständige Per-Engine-Umstellung ist größer; Phase 1 kann die globale
     Brücke behalten.
8. **Kein Java-Plugin**
   - Neue fachliche Logik ist auf vorhandene Handler + externe Dienste
     beschränkt. Das ist bewusst so.
9. **Native**
   - Weg A ist native-kompatibel, solange keine JARs/ServiceLoader für Nodes
     genutzt werden; YAML bleibt Resource/External Directory.

### Offene Fragen

1. Soll `node_types/` ein Verzeichnis sein oder reicht eine Datei?
2. Strict- oder Warn-Mode als Default beim Reload?
3. Sollen Presets eigene IDs haben oder nur Aliases auf bestehende Typen?
4. Soll `inputSchema` beim Speichern oder erst zur Laufzeit validiert werden?
5. Sollen entfernte Typen Workflows blockieren oder nur markieren?
6. Wird `rest_call` langfristig durch `node_http_request` ersetzt oder bleiben
   beide?
7. Soll `/api/node-types/reload` ein eigener Endpoint oder Teil von
   `/api/config/reload` sein?

---

## 14. Akzeptanzkriterien

- [ ] `mcp_call`, `rest_call`, `node_json_extract`, `node_http_request` sind
      vollständig über `node_registry.yaml`/`node_types/*.yaml` beschrieben.
- [ ] Ein neuer Node-Typ kann ohne Java-Änderung und ohne JAR angelegt werden.
- [ ] Ein Deskriptor kann einen vorhandenen Handler (`handler: rest_call`)
      wiederverwenden.
- [ ] Defaults werden angewendet; Instanz-Args gewinnen.
- [ ] `GraphCompiler` akzeptiert konfigurierte Typen und Aliases; unbekannte
      Typen/Handler werden abgelehnt.
- [ ] `POST /api/node-types/reload` lädt Deskriptoren ohne Neustart.
- [ ] Strict-Reload blockiert das Entfernen verwendeter Typen.
- [ ] Laufende Runs behalten ihren Catalog-Snapshot.
- [ ] `/api/node-types` liefert neue Felder; die UI kann die Palette und
      `ui.fields` nutzen.
- [ ] Bestehende Workflows und `wf_all_tools` bleiben grün.
- [ ] Neue Tests decken Parsing, Merge, Defaults, Reload, E2E und UI ab.
- [ ] `mvn verify` und `./scripts/ci.sh` grün.

---

## 15. Referenzen

- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/registry/NodeDescriptor.java`
- `.../registry/NodeRegistry.java`
- `.../registry/NodeRegistryLoader.java`
- `.../registry/NodeContributor.java`
- `.../runner/DefaultNodeDispatcher.java`
- `.../validation/GraphCompiler.java`
- `workflow-runner-utils/src/main/java/de/augmentia/qoc/workflowrunner/utils/HttpRequestNode.java`
- `workflow-runner-utils/src/main/java/de/augmentia/qoc/workflowrunner/utils/JsonExtractNode.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/NodeTypesResource.java`
- `quarkus/src/main/java/de/augmentia/oc/engine/http/WorkflowRecovery.java`
- `qoc-config/registries/node_registry.yaml`
- `docs/plans/active/qoc-app-plugin-platform.md` (Tier 0/1, Abgrenzung zu Tier 2)
- `docs/plans/done/workflow-authoring-via-workflow.md`
