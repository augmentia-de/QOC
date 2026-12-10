# Plan: Spring-Host-Portierung (Strangler Fig)

> **Status:** In Progress — 2026-12-09
> **Parent plan:** [`spring-migration.md`](spring-migration.md) (Phase 8/9)
> **Principle:** Die Quarkus-Anwendung läuft weiter, bis der Spring-Host
> nachweislich dasselbe kann. Kein Quarkus-Modul wird entfernt, bevor eine
> Ressourcengruppe nativ portiert und paritätisch getestet ist.

## Ausgangslage

Der Quarkus-Host ist 146 Dateien / ~23 000 Zeilen: die 3 968-Zeilen-`Engine`-
Facade, ~25 REST-Ressourcen, Security, A2A/ACP/MCP, SSE, UI. Die Fachlogik
liegt bereits im engine-Modul; der Host ist Verdrahtung. Deshalb wird zuerst
die Verdrahtung nach Spring gebracht, nicht die Fachlogik neu geschrieben.

## Zielbild

1. Spring Boot Host (`qoc-spring-host`) läuft parallel zum Quarkus-Host.
2. Quarkus-Klassen laufen zunächst als Bibliothek unter Spring
   (Legacy-Brücke), damit `Engine` und alle Ressourcen ohne 23k-Zeilen-Umschreiben
   funktionieren.
3. Jede Ressourcengruppe wird danach nativ auf `@RestController` portiert und
   per Parity-Test abgenommen.
4. Erst am Ende (S6) verschwindet das `quarkus`-Modul.

## Schritte

### S1 – Legacy-Bean-Brücke (CDI → Spring)

- [x] `quarkus`-Modul als Bibliothek im Spring-Host (nur während der Migration).
- [x] Scanner registriert `@ApplicationScoped`/`@RequestScoped`/`@Path`-Klassen
      aus `de.augmentia.oc.engine.http` und `.guardrail` als Spring-Beans.
- [x] `@ConfigProperty`-Injektion aus der Spring-`Environment`.
- [x] `jakarta.enterprise.inject.Instance<T>`-Injektion aus dem Spring-Kontext.
- [x] MicroProfile-`Config`-Adapter auf die Spring-`Environment`.
- [x] `@Produces`-Methoden (z. B. Principal) als Bean registrieren.
- [x] Infrastruktur-Shims: Vert.x-`EventBus`, `MeterRegistry`, `Tracer`,
      LangChain4j-Platzhalter, Jackson2-Mapper.
- **Abnahme:** Spring-Kontext startet mit einer `Engine`-Bean, alle Felder
  injiziert, `@PostConstruct wire()` läuft (Smoke-Test mit PostgreSQL).
- **Rollback:** Bridge ist ein eigenes `@Import`; entfernen stellt den Zustand
  ohne Legacy-Beans wieder her.

### S2 – JAX-RS-Bridge (Spring MVC)

- [x] HandlerMapping, das `@Path`-Klassen und `@GET/@POST/...`-Methoden
      matcht (eigene Route-Auflösung, JAX-RS-Spezifität statt Reihenfolge).
- [x] Argument-Resolver: `@PathParam`, `@QueryParam` + `@DefaultValue`,
      `@HeaderParam`, Body als JSON/String/bytes.
- [x] Return-Value-Konvertierung für `jakarta.ws.rs.core.Response`
      (Status, Header, Entity, Text/JSON/Stream/File).
- **Abnahme:** Legacy-Ressourcen (`/api/hitl/summary`, `/api/session`) über die
  Bridge per MockMvc erreichbar; native `@RestController`-Routen haben Vorrang.
- **Rollback:** Bridge-HandlerMapping deaktivieren.

### S3 – Security-Brücke

- [x] `PrincipalContext` mit Prinzipal füllen; local mode = lokal Admin
      (`LegacyPrincipalInitializer`).
- [x] `LegacySecurityFilter`: Port des `BasicAuthFilter` (local mode, HTTP
      Basic, System-Token, Bearer-Challenge für OIDC).
- [x] OIDC-Bridge: Spring Security Resource Server (optional `qoc.security.oidc.issuer-uri`), JWT → Legacy-`Principal` (`OidcPrincipalBridgeFilter`); PROXY/MCP-OAuth offen.
- [ ] Echte Request-Scope-Brücke (PrincipalContext/SessionAccessGuard laufen
      als Singleton, weil Engine sie beim Start anfasst).
- [x] Capability-Rate-Limit als Servlet-Filter portiert.
- [x] `TrustedProxyServletFilter` (PROXY-Modus, Identity-Header nur vom Trusted Peer).
- [x] ACP-Startup als Spring-Listener portiert.
- **Abnahme:** Auth-Mode-Matrix (`NONE`, `BASIC` ohne/mit Prinzipal,
      OIDC-Challenge) per MockMvc.
- **Rollback:** Operations laufen weiter im Quarkus-Host.

### S4 – SSE/EventBus

- [x] Vert.x `EventBus` im Spring-Kontext (echte Instanz).
- [x] SSE-Bridge: `Publisher`/`Multi<String>` wird als `text/event-stream`
      geschrieben (data-Zeilen, Flush, Timeout, Cancel bei Fehler).
- [ ] SSE über `SseEmitter`/Async statt blockierendem Servlet-Thread.
- **Abnahme:** Eventreihenfolge und Format gegen Golden-Stream.

### S5 – Ressourcen nativ portieren (Gruppe für Gruppe)

Reihenfolge nach Risiko: UI/Config → Test/Health → Messages → Permissions/Questions
→ Catalog/Agents → Sessions → Workflow → Team → MCP/A2A → Admin/Memory.

- [ ] pro Gruppe: nativ portieren, Quarkus-Test als Parity-Test,
      Legacy-Route abschalten.
- **Abnahme:** alle 177 Pfade nativ, HTTP-Parity-Korpus grün.

### S6 – Cut-over

- [x] Anwendungsschicht als `qoc-legacy-web` aus dem Quarkus-Modul herausgelöst
      (137 Dateien, kompiliert und läuft ohne Quarkus-Runtime; das
      `quarkus`-Modul bleibt unverändert und baut weiter seinen Host).
- [x] Spring-Host hängt nur noch von `qoc-legacy-web` ab – kein
      `io.quarkus`-Artefakt mehr auf seinem Klassenpfad.
- [x] `quarkus`-Modul aus dem Build entfernt (Reactor). A2A-Server läuft auf Spring MVC,
      Rate-Limit, ACP und OIDC sind portiert; Native-Reflection-Config entfällt auf dem JVM-Host.
- [x] Startskripte auf das Spring-Boot-Jar umgestellt (`start-host.sh`,
      `start-secure.sh`, `start-native.sh`).
- [ ] Startskripte, Dockerfile, README, Architektur-Doku auf Spring umstellen.
- **Abnahme:** `mvn verify` grün ohne Quarkus-Artefakt auf dem Klassenpfad.

### S5 – Ressourcen nativ portieren (Stand)

Die Legacy-Brücke bedient bereits alle Ressourcen. Nativ portiert:
`HealthController`, `WorkflowRedirectController`, `SessionMessageController`,
`ExternalUiController`, `UiConfigController`, `TestServiceController`,
`PermissionController`, `QuestionController`, `SchemaController`,
`NodeTypesController`, `HitlController`, `CatalogController`,
`AgentController`, `AgentStoreController`, `SessionTaskController`,
`WorkspaceFileController`, `A2AAgentsController`, `AdminController`,
`McpController`, `McpClientController`, `McpServerController`, `SessionController`,
`MemoryController`, `TeamController`, `WorkflowController`.
Der **Parity-Harness** (`ResourceParityTest`) vergleicht pro Gruppe die native
Spring-Route mit der Legacy-Brücke (Status, Content-Type, normalisiertes JSON).
Die übrigen Gruppen werden nach dem Muster in
[`spring-migration.md`](spring-migration.md) übernommen; jede Portierung
ersetzt die Legacy-Route automatisch (Handler-Mapping-Reihenfolge).

## Regeln

- Jede Stufe ist einzeln mergebar; der Quarkus-Host bleibt bis S6 lauffähig.
- Kein Quarkus-Code wird während S1–S5 verändert.
- Neue native Ports werden im Host unter
  `de.augmentia.qoc.host.*` abgelegt, nie im `quarkus`-Modul.
- Ein Parity-Test vergleicht Statuscode, Content-Type und fachliches JSON.


---

## A2A: Was spring-ai-agent bereitstellt (2026-12-10)

| Modul | Klassen | Bedeutung |
|---|---|---|
| `spring-ai-agent-a2a-server` | `ConvertingAgent`, `ConvertingAgentBuilder`, `AgentExecutorAdapter` | Jeder Spring-`Agent` wird als A2A-`AgentExecutor` exponiert (inkl. Resume/Interrupt-Mapping). |
| `spring-ai-agent-a2a-client` | `A2ARemoteAgent`, `A2ANativeRemoteAgent`, `A2AClientEvent` | Remote-A2A-Agent als Spring-`Agent` (mit Resume). |

Was QOC davon bereits übernommen hatte: **nichts** – der Host nutzte direkt das A2A SDK
(`QocAgentExecutor`, `A2AToolProvider`, `A2AAgentCardCache`). Die Module wurden
lokal aus `../spring-ai-agent` gebaut und installiert.

Jetzt genutzt:
- [x] A2A-JSON-RPC-Transport auf Spring MVC (`A2AJsonRpcController`) über den
      container-neutralen SDK-`JSONRPCHandler` + `DefaultRequestHandler`
      (inkl. Agent-Card-Endpunkt, SSE für Streaming, JSON-RPC-Fehlerabbildung).
- [x] `ConvertingAgent`/`AgentExecutorAdapter` verfügbar für den A2A-Server-Agent
      (Executor-Brücke); QOC behält vorerst `QocAgentExecutor` für Engine-Streaming.
- [ ] `A2ARemoteAgent` als Outbound-A2A-Client im Team-/Host-Modul einsetzen
      (die Engine nutzt weiterhin ihren framework-freien A2A-Tool-Provider).


## spring-ai-agent-Nutzung (2026-12-10)

| spring-ai-agent-Baustein | Verwendung in QOC |
|---|---|
| `Agent`/`AbstractAgent`/`AbstractAgentBuilder` | `QocEngineAgent` in `qoc-runtime-spring`: die QOC-Engine als Spring-Agent, mit `EngineAgentRuntime` im Host. |
| `Feature`/`ExecutionPipeline` (Hooks, Interceptors) | `TurnBudgetFeature`, `ClaimFeature`, `ToolCallLeakFeature`, `OutputBoundingFeature`, `OutputBudgetFeature`, `PermissionGateFeature`, `HitlFeature`. |
| `Graph`/`GraphWalker` | `SpringGraphBridge` kompiliert `WorkflowDefinition` → Spring Graph. |
| `AgentExecutorAdapter` + `ConvertingAgent` (A2A) | A2A-Executor des Spring-Hosts um `QocEngineAgent`; der Legacy-`QocAgentExecutor` bleibt als Fallback. |
| SDK `JSONRPCHandler` + `DefaultRequestHandler` | A2A-JSON-RPC-Transport auf Spring MVC (`A2AJsonRpcController`). |
| `CheckpointFeature`/`CheckpointStore` | verfügbar (Modul gebaut), noch nicht verdrahtet – es braucht einen Graph-/ChatClient-Agent, damit die Node-/Turn-Hooks greifen. |
