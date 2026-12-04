# qoc-plugin-api

> **Status:** Idee / API-Skizze — **nicht produktiv verdrahtet**
> **Stufe:** P0.5 der QOC App-/Plugin-Plattform
> **Stand:** 2026-12-04

## Worum geht es?

`qoc-plugin-api` ist als öffentliche **SPI für QOC-App-Plugins** gedacht.
Ein Plugin soll eigene Workflow-Nodes, Node-Contributors und UI-Beiträge in eine
QOC-App einbringen können, ohne den QOC-Kern zu ändern.

Das ist die geplante **Tier-2-Erweiterung**:

| Stufe | Erweiterung | Native-Rebuild? |
|---|---|---|
| Tier 0 | Konfiguration: Workflows, Agents, Skills, Policies | nein |
| Tier 1 | Node-Descriptors + generische UI | nein |
| Tier 2 | Java-Plugin mit `NodeHandler`/`NodeContributor` + UI | ja |

Native-Kompatibilität ist der Grund für die Einschränkung: Plugins müssen
**compile-time** im App-Build enthalten sein. Dynamisches JAR-Nachladen ist nur
auf der JVM möglich und nicht Teil dieser API.

## Aktueller Stand

Vorhanden sind nur die API-Typen:

```text
src/main/java/de/augmentia/qoc/plugin/api/QocPlugin.java
src/main/java/de/augmentia/qoc/plugin/api/UiContribution.java
```

`QocPlugin`:

```java
public interface QocPlugin {
    String id();
    String version();
    default String engineRange() { return ">=1.0.0"; }
    default String apiVersion() { return "qoc.plugin/v1"; }

    void register(NodeRegistry registry, NodeDispatcher dispatcher);

    default List<UiContribution> ui() { return List.of(); }
    default List<NodeDescriptor> descriptors() { return List.of(); }
    default List<NodeContributor> contributors() { return List.of(); }
}
```

`UiContribution`:

```java
public record UiContribution(
        String nodeType,
        String componentModule,
        String configSchema
) {}
```

Das Modul hängt von `workflow-runner` ab, weil es `NodeRegistry`,
`NodeDispatcher`, `NodeDescriptor` und `NodeContributor` verwendet.

## Was fehlt noch?

Derzeit gibt es **keine Runtime-Integration**:

- [ ] `quarkus` hängt nicht von `qoc-plugin-api` ab
- [ ] kein `QocPluginProcessor` als Quarkus-Build-Step
- [ ] kein `ServiceLoader`-Aufruf für `QocPlugin`
- [ ] keine `META-INF/services/de.augmentia.qoc.plugin.api.QocPlugin`-Erkennung
- [ ] `register(...)` wird nirgends aufgerufen
- [ ] `UiContribution` wird von der UI nicht gelesen
- [ ] kein `qoc-app-bom` / Archetype
- [ ] kein Beispiel-Plugin und kein Integrationstest

Ein Plugin-JAR hätte aktuell daher **keine Wirkung**.

## Vorgesehene Nutzung

Ein Plugin-JAR soll:

1. `QocPlugin` implementieren,
2. sich über `META-INF/services/de.augmentia.qoc.plugin.api.QocPlugin`
   registrieren,
3. im App-Build als Dependency liegen,
4. beim Start die eigenen Nodes/Contributors registrieren,
5. optional UI-Beiträge und Node-Descriptors mitbringen.

Skizze:

```java
public final class ExamplePlugin implements QocPlugin {

    @Override
    public String id() {
        return "example-plugin";
    }

    @Override
    public String version() {
        return "1.0.0";
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        registry.register(new ExampleNodeHandler());
    }
}
```

```text
src/main/resources/META-INF/services/de.augmentia.qoc.plugin.api.QocPlugin
```

Inhalt:

```text
com.example.qoc.ExamplePlugin
```

## Abgrenzung

`qoc-plugin-api` ist **nicht** gedacht für:

- normale QOC-Addons wie Email, Web, Memory oder Guardrails
  → dafür gibt es `engine-addon-*`
- reine Konfigurations-Apps
  → dafür reichen `qoc-config` und App-Bundles
- einfache zusätzliche deterministische Nodes
  → dafür gibt es bereits `NodeContributor` +
  `META-INF/services/de.augmentia.qoc.workflowrunner.registry.NodeContributor`
- dynamisches Nachladen zur Laufzeit
  → `DynamicNodeLoader` ist JVM-only; diese API ist für Build-Time-Plugins

## Geplante nächste Schritte

1. `QocPluginProcessor` als Quarkus-Build-Step
2. Plugin-Index/ServiceLoader-Erkennung
3. Aufruf von `register(...)` beim App-Start
4. UI-Loader für `UiContribution`
5. `qoc-app-bom` und App-Archetype
6. Beispiel-Plugin im Repository
7. Tests: Plugin-Erkennung, Registrierung, Native-Build

## Referenzen

- `docs/plans/active/qoc-app-plugin-platform.md`
- `docs/guides/01-system-overview.md`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/registry/NodeContributor.java`
- `workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/runner/NodeDispatcher.java`
