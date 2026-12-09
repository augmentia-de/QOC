# Quarkus + Workflow-Runner Hardening

> **Status:** implemented (2026-12-05; partial items documented in §Umsetzungsstand)
> **Scope:** `quarkus`, `workflow-runner`, shared tests/docs
> **Basis:** Review `docs/meta/reviews/2026-12-04-engine-review.md`, analysis of `quarkus`/`workflow-runner` (HEAD `e67c7dd2`)
> **Non-goals:** UI redesign, new providers, full rewrite of the engine.

## Ziel

Die im Review identifizierten Sicherheits-, Datenintegritäts-, Recovery- und
Ausführungslücken schließen. Jeder Schritt wird mit Tests abgesichert und über
`./run/ci.sh` verifiziert.

## Arbeitspakete

### QW-01 – Identität und Proxy-Vertrauen

**Problem:** `X-QOC-User` wird vor dem authentifizierten Principal ausgewertet;
`X-Forwarded-For` wird als Client-IP vertraut.

**Änderungen:**
1. `SessionAccessGuard` bekommt eine zentrale `resolveUser(header)`-Methode:
   in Auth-Modi ausschließlich `PrincipalContext`, Legacy-Header nur bei
   `AuthMode.NONE`.
2. `SessionResource`, `WorkflowResource`, `CatalogResource`, `AdminResource`
   verwenden nur noch diese Methode.
3. `TrustedProxyFilter` prüft die echte Remote-Adresse (Vert.x
   `RoutingContext`/`CurrentVertxRequest`) gegen `trustedProxies`; der
   `X-Forwarded-For`-Header entscheidet nicht mehr über Vertrauen.
4. A2A-Proxy-Pfad analog auf die Remote-Adresse umstellen.

**Tests:** Unit-Test für `TrustedProxy`/Remote-Matching, HTTP-Test für
Owner-Spoofing in Proxy/OIDC, bestehende `TrustedProxyTest`-Fälle anpassen.

### QW-02 – Workflow-API: Autorisierung und Persistenz

**Problem:** `POST /workflows/run` kann bestehende Workflows überschreiben;
Versions-Endpunkte haben keinen Owner-Check.

**Änderungen:**
1. `WorkflowExecutor.executeRun` bekommt eine explizite Option
   `persistDefinition` (Default `true` für bestehende Aufrufer); `WorkflowResource.run`
   verwendet für inline-Definitionen `false`.
2. `WorkflowResource.run`: existiert die ID bereits, Owner/Admin prüfen.
3. `versions`/`version` mit `requireWorkflowAccess` absichern.
4. `run`/`runById` führen zusätzlich `GraphSemanticsValidator.validate` aus.
5. `saveWorkflow` speichert keine wiederhergestellten Knoten mehr; fehlende
   Knoten werden als Validierungsfehler gemeldet, statt still zu mergen.

**Tests:** Owner-Test für `versions`, Inline-Run darf keinen bestehenden
Workflow verändern, semantisch ungültiger Run wird abgelehnt.

### QW-03 – Retention und Recovery

**Problem:** Audit-Purge (2 Tage) löscht aktiven Workflow-Journal-State;
Multi-Instanz-Recovery resümiert Runs doppelt.

**Änderungen:**
1. `RetentionService.purgeAuditLog` löscht Events nur für terminale/abgelaufene
   Sessions; die operative Journal-Aufbewahrung ist mindestens so lang wie die
   Session-Retention.
2. `WorkflowExecutor.resume` gibt den Claim nicht mehr bedingungslos frei;
   `ClaimStore` bekommt eine besitzgebundene `release(session, claimId)`-Variante
   bzw. eine sichere Resume-Strategie.
3. `WorkflowRecovery` resümiert nur, wenn kein anderer Owner/aktiver Claim
   existiert; `scan`-Limit dokumentieren und ältere Runs als „not recovered“
   sichtbar machen.
4. Nach max. Resume-Versuchen einen terminalen `FAILED`-Event schreiben.

**Tests:** Retention-Test mit altem aktiven Run, Claim-Release-Test,
Multi-Executor-Test (zwei Executor-Instanzen, ein Run).

### QW-04 – Workspace-Sandbox

**Problem:** Symlink-Escapes, unbegrenzte Reads/Downloads/ZIPs.

**Änderungen:**
1. `WorkspaceFileService`: nach `realPath` erneut gegen `allowedBase` prüfen;
   Schreibpfade mit `realPath` des Parents validieren.
2. Größenlimits für Read/Download/ZIP; ZIP streamen statt im Speicher bauen.
3. Benutzername `admin` nur bei tatsächlicher Admin-Rolle als Root behandeln.

**Tests:** Symlink-Read/Write außerhalb wird abgelehnt; Größenlimit;
bestehende File-API-Tests bleiben grün.

### QW-05 – HITL/Fragen

**Problem:** Frage-IDOR, XSS, E-Mail-ID-Mismatch, blockierende Threads,
inkonsistente Approval-Entscheidungen.

**Änderungen:**
1. `WebQuestionSource.resolve` prüft Session-Zugehörigkeit; Frage-IDs
   sessiongebunden/zufällig.
2. `QuestionResource` escaped `'` und verwendet doppelte Attribute.
3. `DurableQuestionSource` verwendet eine stabile ID für DB und Future; E-Mail-
   Antwort aktualisiert DB und Future idempotent.
4. Approval-Entscheidungen auf ein Enum normalisieren (`approve`, `approved`,
   `deny`, `denied`, `rework`, `reject`).
5. Keine ungebremsten Platform-Threads; Timeouts konfigurierbar und durch
   Virtual Threads/Executor begrenzt.

**Tests:** IDOR-Test, XSS-Escaping-Test, E-Mail-Roundtrip, Approval-Vokabular.

### QW-06 – Admin-/A2A-Datenexposition

**Problem:** Globale LLM-Traces und alle Pending-Permissions für jeden
authentifizierten Nutzer; A2A-Sessions erhalten Admin-Rechte.

**Änderungen:**
1. `/api/llm/trace` und `/api/permission/request` admin-/owner-gefiltert.
2. A2A-Sessions erhalten keine hartkodierte Admin-Rolle; Task-Ownership wird
   persistent oder aus dem Principal abgeleitet.
3. MCP-OAuth-`clientSecret` nicht mehr als Query-Parameter akzeptieren.

**Tests:** Rollen-/Owner-Tests, A2A-Rollen-Test.

### QW-07 – Persistenz und Dateispeicher

**Problem:** Stille SQL-/Dateifehler, nicht-atomare Updates, Path Traversal.

**Änderungen:**
1. `McpServerPersistence`/`SqlMcpServerStore` werfen Fehler statt sie zu
   verschlucken; atomare Datei-Updates.
2. `AgentStore`/`WorkflowStore` validieren IDs (Slug-Regex) und schreiben
   atomar; feste Temp-Namen durch eindeutige ersetzen.
3. `AgentStoreResource`-Rename prüft Ziel-ID/Owner und ist atomar.
4. Standalone `WorkflowRunnerMain` validiert IDs und Request-Größen.

**Tests:** Contract-Tests für Stores, Path-Traversal-Test, paralleler Save.

### QW-08 – Workflow-Runner: Fehler- und Routing-Semantik

**Problem:** Infrastruktur-/Policy-Fehler werden als `COMPLETED` modelliert;
Bedingungen/routing fallen still zurück; Graph-Validierung hat Lücken.

**Änderungen:**
1. `NodeResult` bekommt eine explizite `failure(...)`-Semantik für
   Infrastruktur-/Policy-/Berechtigungsfehler; alle Dispatcher-Stellen, die
   heute `COMPLETED` mit Fehlertext liefern, liefern `FAILED` oder einen
   dokumentierten Fehler-Edge.
2. `WorkflowStepProviderImpl` behandelt `GlobalStatus != SUCCESS` als
   nicht erfolgreich.
3. `ConditionEvaluator`: strikte Syntax, unbekannte Identifier sind Fehler,
   `!=` mit unbekannter Seite ist nicht automatisch true.
4. `WorkflowStepProviderImpl`: eine bedingte Kante ohne Default ist ein Fehler;
   kein Fallback auf die erste Kante.
5. `GraphCompiler`: genau ein Startknoten, Startpflicht, Semantikprüfung immer
   für Executions, Katalog pro Host statt statisch.
6. `NodeData.maxIterations`-Default so ändern, dass fehlende Budgets erkannt
   werden können (Validierung auf Rohdaten).

**Tests:** Truth-Table-/Fuzz-Tests für Bedingungen, Fehler-als-Erfolg-Tests,
Graph-Validierungstests.

### QW-09 – Fork/Join, Subworkflow, Resume

**Problem:** Fork/Join ist dekorativ, Child-Runs werden nicht fortgesetzt,
Resume verliert Workspace/Tool-Snapshot.

**Änderungen:**
1. Fork/Join entweder als nicht unterstützt validieren oder sequenziell
   deterministisch ausführen; keine stillen Einzelpfad-Runs.
2. `handleSubworkflow` übernimmt `maxNodeRepetitions` und Default-Context-Task
   des Parents; pausierte Child-Runs werden über `resume` fortgesetzt.
3. `resume` stellt Workspace, `_toolSnapshot` und `_contextBuilder` aus der
   Session bzw. dem Run-Snapshot wieder her.
4. Artefakt-Restore reparieren oder das tote Artefakt-Subsystem entfernen.

**Tests:** Fork/Join-Semantik, pausierter Child-Run, Resume-Workspace,
Artefakt-Roundtrip.

### QW-10 – Dead Code und Qualität

**Problem:** Ungenutzte Klassen/Features, God Classes, breite Catch-Blöcke.

**Änderungen:**
1. `ResilienceMetrics`, `GreetingResource`, `ChatResource`/`Assistant`-Demo,
   `GateResult`, `ContextAssemblyConfig`, `ArtifactStore`/`InMemoryArtifactStore`,
   `DynamicNodeLoader` entfernen (sofern keine produktive Referenz).
2. `RolesAllowedFilter` entfernen, da kein `@RolesAllowed` existiert; oder
   Annotationen einführen. Entscheidung: entfernen, Autorisierung bleibt zentral.
3. `Engine`/`DefaultNodeDispatcher` nicht im Big Bang splitten; nur eindeutige
   Duplikate/Imports und tote Methoden entfernen. Struktureller Split bleibt
   separater Plan.
4. `System.out` im Runner durch Logging ersetzen.
5. Tests für alle Fixes ergänzen; Quarkus-Coverage-Gate dokumentieren.

## Umsetzungsstand (2026-12-06 08:30)

| Paket | Status | Umgesetzt |
|---|---|---|
| QW-01 | done | Legacy-Header nur in `AuthMode.NONE`; Proxy-Trust über TCP-Peer; Quarkus-Proxy-Header-Forwarding deaktiviert; Tests `SessionAccessGuardTest`, `TrustedProxySpoofTest`, `TrustedProxyRulesTest` |
| QW-02 | done | Transient-Runs speichern keine bestehende Definition; Owner-Check für inline Runs; Versions-Owner-Check; Semantikprüfung für Runs; kein stiller Node-Merge |
| QW-03 | done | Audit-Purge nie aggressiver als Session-Retention; besitzgebundene Claim-Freigabe; normaler `QocEngine`-Lauf und Resume nutzen die gemeinsame 5-Minuten-`ClaimLease`; Recovery markiert erschöpfte Runs terminal |
| QW-04 | done | Symlink-Escape-Schutz nach `realPath`; Read-/ZIP-Limits; `admin`-Sonderfall nur noch über Rolle |
| QW-05 | done | Frage-IDOR, XSS, E-Mail-ID-Mapping, virtuelle Poller, Entscheidungsvokabular; Web- und Durable-Quellen öffnen Fragen/Approvals nicht-blockierend, pausieren den Run und resume konsumiert die Antwort; `future.get` bleibt nur als Legacy-`ask`-Kompatibilitätsmethode |
| QW-06 | done | Globale Traces/Permissions nur noch Admin; A2A-Sessions ohne hartkodierte Admin-Rolle; MCP-Secret nicht mehr im Query-String; A2A-Task-Ownership ist durable (`a2a_task_owner`, V16) mit Memory-Fallback |
| QW-07 | done | MCP-Persistenz atomar/fehlertolerant statt still; SQL-Rollback; Store-ID-Validierung; atomare Agent-/Workflow-Dateien; Rename-Zielprüfung; Standalone-Body-/Bind-Härtung |
| QW-08 | done | Infrastruktur-/Policy-Fehler werden nicht mehr als Erfolg geroutet; strikte Bedingungen und Default-Kanten; Startknoten exactly-one; Semantikfehler bei Executions; Fork/Join sequenziell statt dekorativ; GraphCompiler-Catalog ist pro Aufruf/Host explizit, kein statischer Installationszustand; `NodeData.maxIterations` bleibt roh (0 = fehlend), Laufzeit nutzt `effectiveMaxIterations()` |
| QW-09 | done | Fork/Join-Branches laufen deterministisch; Subworkflow übernimmt Budget/Default-Task; pausierte Child-Runs werden resümiert; Resume stellt Workspace/Tool-/Context-Snapshot wieder her |
| QW-10 | done (inkrementell) | Tote Klassen entfernt, doppelte Imports bereinigt, Logging statt `System.out`; inkrementeller Struktursplit: `FactoryNodeHandlers`, `WorkflowAuthoringHandlers`, `HitlNodeHandler`, `SessionTreeService`; Engine bleibt bewusst Composition Root für Konfiguration/Wiring |

## Reihenfolge und Gates

1. QW-01, QW-02, QW-03 (Sicherheit/Datenintegrität)
2. QW-04, QW-05, QW-06 (Sandbox/HITL/Exposition)
3. QW-07, QW-08 (Persistenz/Workflow-Semantik)
4. QW-09, QW-10 (Rest/Qualität)
5. Nach jedem Paket: betroffene Maven-Tests; am Ende `./run/ci.sh`.

## Akzeptanz

- Jede Änderung hat einen reproduzierbaren Test.
- Keine stillen Fehler in den geänderten Pfaden.
- `./run/ci.sh` ist grün.
- `docs/meta/TEST-INVENTORY.md` ist bei Teständerungen aktualisiert.
- `.ai/FACTS.md` und `.ai/memory/LESSONS_LEARNED.md` sind chronologisch ergänzt.

## Verifikation (2026-12-06 09:10)

`./run/ci.sh` ist grün: Maven `verify` inklusive JaCoCo/ArchUnit,
Docs-Check (247 Markdown-Dateien), Testinventar und Catch-Guardrail.
Testinventar: 357 Testdateien / 1.971 Tests. Kein Commit erstellt
(nicht beauftragt).

## Nachtrag – Restarbeiten abgeschlossen (2026-12-06 15:55)

Umgesetzt und getestet:

1. **Async-HITL:** `QuestionSource` hat einen nicht-blockierenden
   `open`/`active`/`consumeAnswer`-Vertrag. `WebQuestionSource` und
   `DurableQuestionSource` pausieren über `PausedException`; der Prompt-Thread
   wartet nicht auf eine UI-/E-Mail-Antwort. `QuestionResource` und
   `PermissionResource` wecken die Session nach der Antwort per Virtual Thread.
   `WebApprovalSource.requestAsync` persistiert bzw. hält die Anfrage und
   liefert sofort `Paused`; `Engine` nutzt immer `assertAllowedAsync`.
2. **GraphCompiler:** Statische `useNodeRegistry`/`useNodeCatalog`-Felder
   entfernt. Hosts übergeben `NodeTypeCatalog` explizit an Validierung,
   Dispatcher und Executor. `maxIterations = 0` bleibt diagnostizierbar;
   `effectiveMaxIterations()` liefert den Laufzeit-Default 3.
3. **Struktursplit:** `DefaultNodeDispatcher` delegiert Factory-, Authoring-
   und HITL-Knoten an eigene Klassen; `Engine` delegiert Session-Tree/Fork an
   `SessionTreeService` und Workspace-Dateizugriffe an `WorkspaceFileService`.

Verifikation: `mvn clean test` grün (362 Testdateien / 1.991 Tests), Details im
Testinventar. Der dev-Container `qoc-dev` wurde gestoppt, weil er über den
Bind-Mount stale `/app`-Quarkus-Modelle in `quarkus/target` schrieb.
