# Plan: Hintergrundprozesse ohne Blockade des Nutzerflows (SSE)

> **Status:** Implemented (backend) (2026-11-23)
> **Date:** 2026-11-23  
> **Projekt:** `qoc`  
> **Bezug:** `docs/plans/active/parallel-tool-und-subagent-implementierung.md`,
> `engine/.../runtime/tool/shell/ShellTool.java`,
> `engine/.../runtime/tool/shell/ProcessTool.java`,
> `engine/.../runtime/tool/subagent/BackgroundTasks.java`,
> `quarkus/.../http/HttpApi.java`,
> `quarkus/.../http/Engine.java`  
> **Ziel:** Eine Tool-Message „Hintergrundprozess gestartet“ darf den
> Nutzerfluss nicht abbrechen. Die Session/SSE-Verbindung bleibt offen, der
> Prozess wird über Events und Status-Endpunkte weiterverfolgt.

---

## 1. Problem

Bei langen Kommandos kommt im UI/Agent-Loop die Meldung:

```text
Command moved to the background. Shell ID: sh_...
Use process(action=status|output|wait|kill, id=sh_...) to inspect it.
```

Diese Meldung ist korrekt, kann aber fälschlich wie ein Abbruch wirken, wenn:

1. der Agent danach implizit auf das Ende wartet,
2. die SSE-Verbindung durch den Turn-Abschluss geschlossen wird,
3. das UI keinen Status für den Hintergrundprozess kennt,
4. ein `process(action=wait)` mit langem Timeout den Turn blockiert.

Das Ziel ist nicht „kein Hintergrund“, sondern **Hintergrund ohne Blockade**.

---

## 2. Ist-Zustand (verifiziert im Code)

### 2.1 Shell-Hintergrund

| Aspekt | Ort | Verhalten |
|---|---|---|
| Tool-Schema | `engine/.../tool/shell/ShellTool.java:55-59` | `background` als optionales Boolean |
| Start | `ShellTool.java:120-127` | `processes.start(spec)` + `registry.register(...)` |
| Antwort | `ShellTool.java:123-127` | sofort `ToolOutcome.Ok` mit `shellId`, `status=running` |
| Prozess-Registry | `engine/.../tool/shell/ProcessRegistry.java` | in-memory, session-scoped, stabiler `sh_`-ID |
| Status/Wait/Kill | `ProcessTool.java` | `status`, `output`, `wait`, `kill` |
| Wait-Cap | `ProcessTool.java:20-21` | Default 30 s, Max 300 s |

**Wichtig:** `ShellTool(background=true)` blockiert bereits nicht. Es gibt
sofort ein Ergebnis zurück.

### 2.2 Subagent-Hintergrund

| Aspekt | Ort | Verhalten |
|---|---|---|
| Registry | `BackgroundTasks.java` | in-memory, session-scoped, `task_`-ID |
| Start | `SubagentTool.executeBackground` | sofortige Rückgabe mit `taskId` |
| Status/Wait | `TaskTool.java` | `list`, `status`, `wait`, `cancel` |
| Events | `Engine.java:2655-2697` | `SubagentStarted`, `SubagentFinished`, `SubagentCancelled` auf `EventBus` |

### 2.3 SSE

| Aspekt | Ort | Verhalten |
|---|---|---|
| Endpoint | `HttpApi.java:31-53` | `@GET /api/event` als `SERVER_SENT_EVENTS` |
| Replay | `HttpApi.java:45-52` | erst EventBus subscriben, dann Historie replayen |
| Live-Feed | `EventBus.java` | in-process, `subscribeLive`/`publishLive` |
| Session bleibt offen | `Multi.createFrom().emitter(...)` | bleibt bis Client-Disconnect oder Termination |

### 2.4 Lücken

1. **Keine Shell-Lifecycle-Events im SSE-Feed.**  
   `ProcessRegistry` hat einen optionalen Listener, wird aber ohne Listener
   erzeugt (`CoreToolContributor`, `Engine.buildWorkspaceRuntime`).

2. **SSE kennt keine Hintergrund-Shells.**  
   Das UI sieht nur das initiale Tool-Result, keine späteren
   `ShellEnded`-Events.

3. **Wait kann den Turn blockieren.**  
   `process(action=wait)` und `task(action=wait)` erlauben bis zu 300 s. Wenn
   der Agent das automatisch aufruft, bleibt der Turn offen.

4. **Keine explizite UI-Semantik für „läuft im Hintergrund“.**  
   Das Tool-Result ist ein normales `Ok`, wird aber nicht als eigener
   UI-Zustand („Background Task“) dargestellt.

5. **Keine Trennung zwischen Harness- und QOC-Hintergrund.**  
   Das OpenCode-Harness kann Vordergrundbefehle automatisch in den Hintergrund
   verschieben. Das ist unabhängig von `ShellTool(background=true)` und muss
   auf Harness-Ebene gelöst werden.

---

## 3. Zielbild

### 3.1 Leitentscheidungen

| ID | Entscheidung | Begründung |
|---|---|---|
| B1 | `shell(background=true)` bleibt sofort erfolgreich | kein Blockieren des Modell-Turns |
| B2 | Jeder Hintergrundprozess hat eine stabile ID | Status/Kill/Output ohne Kontextverlust |
| B3 | SSE bleibt offen, solange der Client verbunden ist | Nutzer kann weiterarbeiten |
| B4 | Lifecycle-Events für Shells werden live publiziert | UI und Agent sehen Start/Ende |
| B5 | `wait` ist explizit und gecappt | kein implizites Warten im Standardfluss |
| B6 | Ein fehlgeschlagener/abgebrochener Hintergrundprozess beendet nicht die Session | Fehler bleiben sichtbar, Session bleibt nutzbar |
| B7 | Harness-Auto-Background ist kein QOC-Feature | klare Abgrenzung und Dokumentation |

### 3.2 Soll-Verhalten

```text
User prompt
  -> Agent ruft shell(background=true) auf
  -> ToolResult: "Command moved to the background. Shell ID: sh_..."
  -> SSE: ShellStarted { id, command, state: running }
  -> Agent fährt fort oder antwortet
  -> Prozess endet
  -> SSE: ShellEnded { id, exit, output }
  -> Optional: process(action=status|output) liefert Details
```

Die Session bleibt währenddessen offen. Der Client entscheidet, ob er die
SSE-Verbindung schließt.

---

## 4. Architektur

### 4.1 Prozess-Lifecycle-Events

`ProcessRegistry` erhält einen Lifecycle-Listener:

```java
public interface Listener {
    void onStarted(Snapshot snapshot);
    void onFinished(Snapshot snapshot);
}
```

oder einen einzelnen `Consumer<Snapshot>`, der bei `register(...)` und bei
Terminalzustand aufgerufen wird.

**Quarkus-Wiring:**

```java
ProcessRegistry registry = new ProcessRegistry(snapshot -> {
    String type = snapshot.running() ? "ShellStarted" : "ShellEnded";
    String json = ...; // ContractCodec-kompatibel
    eventBus.publishLive(snapshot.session().value(), json);
});
```

**Engine-Wiring (core):** `CoreToolContributor` erzeugt derzeit
`new ProcessRegistry()`. Dort kann ein optionaler Publisher aus
`ToolContributorContext` genutzt werden. Für den ersten Schritt reicht das
Quarkus-Wiring, da SSE ein Quarkus-Feature ist.

### 4.2 SSE-Event-Schema

Neue Live-Events (nicht zwingend durable):

```json
{
  "_type": "ShellStarted",
  "id": "sh_...",
  "command": "mvn test",
  "state": "running"
}
```

```json
{
  "_type": "ShellEnded",
  "id": "sh_...",
  "command": "mvn test",
  "state": "completed",
  "exit": 0,
  "output": "..."
}
```

Optional durable über `SessionEvent.ShellStarted`/`ShellEnded` (existieren
bereits in `SessionEvent.java:73-75`), damit Replay nach Reconnect funktioniert.

### 4.3 Status-Endpunkte

Bereits vorhanden:

- `GET /api/session/{id}/processes`
- `POST /api/session/{id}/processes/{processId}/kill`
- `GET /api/session/{id}/tasks`
- `POST /api/session/{id}/tasks/{taskId}/cancel`

Ergänzend sinnvoll:

- `GET /api/session/{id}/processes/{processId}` (einzelner Status)
- `GET /api/session/{id}/tasks/{taskId}` (einzelner Status)
- `GET /api/session/{id}/background` (kombinierte Liste)

### 4.4 Agent-Loop

Der Agent-Loop darf nach einem `background=true`-Result **nicht automatisch**
`process(action=wait)` aufrufen. Das ist eine Prompt-/Tool-Policy-Frage:

- Tool-Beschreibung: „Returns immediately; use status/output to poll.“
- Kein automatisches Wait im Engine-Code.
- `wait` bleibt ein explizites Modell-Tool.

Zusätzlich: `process.wait`/`task.wait` Max-Timeout auf einen konfigurierbaren
Wert begrenzen, z. B. `engine.background.wait-max-seconds` (Default 120 s).

---

## 5. Arbeitspakete

### WP1 – Vertrag und Doku

- Tool-Beschreibungen für `shell(background=true)`, `process`, `task` schärfen.
- Dokumentieren: „Background startet sofort; Session bleibt offen.“
- Harness-Auto-Background vs. QOC-Hintergrund erklären.

**Akzeptanz:** Doku beschreibt das Verhalten und die Grenzen.

### WP2 – ProcessRegistry-Lifecycle

- Listener in `ProcessRegistry` bei `register(...)` und Terminalzustand aufrufen.
- Listener darf Fehler nicht den Prozess/Engine-Start abbrechen lassen.
- Tests: Start- und End-Event genau einmal.

**Akzeptanz:** Unit-Tests für `started`, `completed`, `failed`, `killed`.

### WP3 – Quarkus-Wiring und SSE

- `ProcessRegistry` in `Engine.buildWorkspaceRuntime` mit `EventBus`-Listener
  erzeugen.
- `ShellStarted`/`ShellEnded` als Live-JSON publizieren.
- Optional: durable Events über Journal append.

**Akzeptanz:** SSE-Client empfängt Start- und End-Event für `shell(background=true)`.

### WP4 – Warte-Grenzen

- `process.wait`/`task.wait` Max-Timeout konfigurierbar machen.
- Default 30 s, Max 120 s (oder konfiguriert).
- Kein implizites Wait im Agent-Loop.

**Akzeptanz:** Wait blockiert nie länger als der Cap; Tests für Default/Max.

### WP5 – UI

- Background-Prozess als eigener UI-Zustand (Card/Badge).
- SSE-Events `ShellStarted`/`ShellEnded` verarbeiten.
- Session-Ansicht bleibt offen; „Running“-Indikator.
- Fehler/Exit-Code sichtbar, aber Session bleibt nutzbar.

**Akzeptanz:** E2E: Start → Event sichtbar → Ende → Event sichtbar.

### WP6 – Tests

- Unit: `ProcessRegistry` Listener, Event-Serialisierung.
- Integration: `ShellTool(background=true)` + `ProcessTool(status/output)`.
- SSE: `HttpApi.events` liefert `ShellStarted`/`ShellEnded`.
- E2E: Session bleibt nach Background-Start offen; neuer Prompt funktioniert.
- Negativ: Prozess-Fehler beendet Session nicht.

**Akzeptanz:** Alle Tests grün, inkl. Native-Smoke.

---

## 6. Testmatrix

| Szenario | Erwartung |
|---|---|
| `shell(background=true)` | sofort `Ok`, `shellId`, `background=true` |
| SSE nach Start | `ShellStarted` |
| Prozess endet | `ShellEnded` mit Exit/Output |
| Prozess schlägt fehl | `ShellEnded` mit Fehler; Session bleibt offen |
| `process(status)` | aktueller Zustand, kein Blockieren |
| `process(wait)` | max. Cap, danach „still running“ |
| `process(kill)` | `ShellEnded`/`killed`; Session bleibt offen |
| Client disconnect/reconnect | Replay der durable Events (falls implementiert) |
| Subagent background | `SubagentStarted`/`Finished` wie heute |

---

## 7. Akzeptanzkriterien

- [ ] `shell(background=true)` blockiert den Turn nicht.
- [ ] SSE bleibt offen; Client kann weiter Prompts senden.
- [ ] `ShellStarted`/`ShellEnded` werden live publiziert.
- [ ] `process.wait`/`task.wait` sind gecappt und explizit.
- [ ] Ein Hintergrundfehler beendet nicht die Session.
- [ ] UI zeigt laufende Background-Prozesse.
- [ ] Tests und Native-Smoke sind grün.
- [ ] Harness-Auto-Background ist dokumentiert und abgegrenzt.

---

## 8. Nicht-Ziele

- Kein Ersatz für das OpenCode-Harness-Backgrounding.
- Keine Persistenz von Hintergrundprozessen über Engine-Restarts.
- Kein generisches Job-System für alle Tools (nur Shell/Subagent).
- Keine Änderung der bestehenden Subagent-Semantik.

---

## 9. Risiken und Gegenmaßnahmen

| Risiko | Gegenmaßnahme |
|---|---|
| SSE-Listener-Leak | `onTermination`/Unsubscribe testen |
| Event-Duplikate | Listener genau einmal pro Zustandswechsel |
| UI bekommt Events nach Session-Löschung | Session-ID prüfen, Events verwerfen |
| Wait blockiert trotzdem | Max-Cap + Prompt-Policy |
| Native-Image-Reflection für neue Event-Typen | `NativeReflectionConfig` ergänzen |
| Bestehende Clients brechen | neue `_type`-Events additiv, keine Breaking Changes |

---

## 10. Rollout

1. WP1 + WP2 + WP3 (Backend-Events) implementieren.
2. WP4 (Wait-Caps) und WP5 (UI) nachziehen.
3. WP6 Tests + Native-Smoke.
4. Feature-Flag `engine.background.events.enabled` (Default `true`) einführen,
   falls Clients zunächst stabil bleiben sollen.
5. Doku und Release Notes aktualisieren.

---

## 11. Offene Fragen

1. Sollen `ShellStarted`/`ShellEnded` durable im Journal landen (Replay) oder
   nur live?
2. Soll die kombinierte Background-API unter `/api/session/{id}/background`
   oder getrennt bleiben?
3. Welcher Default-Cap für `wait` ist sinnvoll: 30 s, 60 s oder 120 s?
4. Soll der Agent bei laufenden Background-Tasks automatisch weiterarbeiten
   oder nur auf Nachfrage?
