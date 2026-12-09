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

- [ ] `PrincipalContext` mit Spring-Prinzipal füllen; local mode = lokal Admin.
- [ ] Quarkus-Security-Klassen (`SecurityIdentity`, `ChallengeData`, …) als
      No-Op-Shims für den No-Auth-Modus.
- **Abnahme:** Auth-Mode-Matrix (`NONE`, `BASIC` ohne/mit Prinzipal).
- **Rollback:** Operations laufen weiter im Quarkus-Host.

### S4 – SSE/EventBus

- [ ] Vert.x `EventBus` im Spring-Kontext (echte Instanz).
- [ ] SSE-Endpunkte über `SseEmitter`.
- **Abnahme:** Eventreihenfolge und Format gegen Golden-Stream.

### S5 – Ressourcen nativ portieren (Gruppe für Gruppe)

Reihenfolge nach Risiko: UI/Config → Test/Health → Messages → Permissions/Questions
→ Catalog/Agents → Sessions → Workflow → Team → MCP/A2A → Admin/Memory.

- [ ] pro Gruppe: nativ portieren, Quarkus-Test als Parity-Test,
      Legacy-Route abschalten.
- **Abnahme:** alle 177 Pfade nativ, HTTP-Parity-Korpus grün.

### S6 – Cut-over

- [ ] `quarkus`-Modul aus dem Build, Legacy-Brücke löschen.
- [ ] Startskripte, Dockerfile, README, Architektur-Doku.
- **Abnahme:** `mvn verify` grün ohne Quarkus-Artefakt auf dem Klassenpfad.

## Regeln

- Jede Stufe ist einzeln mergebar; der Quarkus-Host bleibt bis S6 lauffähig.
- Kein Quarkus-Code wird während S1–S5 verändert.
- Neue native Ports werden im Host unter
  `de.augmentia.qoc.host.*` abgelegt, nie im `quarkus`-Modul.
- Ein Parity-Test vergleicht Statuscode, Content-Type und fachliches JSON.
