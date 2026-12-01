# QOC Lite für Android — Embedded Engine mit In-Memory, File-Access, OkHttp, ThreadPool

**Datum:** 2026-12-01  
**Frage:** Ist QOC als eingebettete Android-Engine machbar, wenn man In-Memory-Storage, Android-Dateizugriff, OkHttp statt `java.net.http` und einen ThreadPool statt Virtual Threads verwendet?  
**Antwort:** **Ja, als „QOC Lite" machbar.** Aufwand: **6–10 Wochen (1 erfahrener Dev, reduzierter Scope)** bis **2–4 Monate (2–3 Devs, solide MVP)**. Die volle Factory (Maven/Git/Shell/Gates) bleibt ausgeschlossen.

---

## 1. Warum das grundsätzlich geht

QOC ist bereits so gebaut, dass die Engine ohne Quarkus lauffähig ist:

| Baustein | Status | Relevanz für Android |
|---|---|---|
| `engine` — „Pure-Java session engine (no Quarkus/CDI/HTTP)" | ✅ | kein Quarkus nötig |
| `MemoryStores.create(state, clock, fileSystem)` | ✅ | In-Memory ist bereits vorgesehen |
| `HttpTransport`-Port + `JdkHttpTransport`-Adapter | ✅ | OkHttp-Adapter ist ein drop-in |
| `FileSystem`-Port | ✅ | Android-Adapter (filesDir/SAF) ist ein drop-in |
| `ProcessRunner`-Port | ⚠️ | auf Android deaktivieren (keine Shell/Git) |
| Virtual Threads | ❌ | 9 Stellen in 5 Dateien → ThreadPool |
| `java.net.http` | ❌ | Port + 4 direkte Stellen → OkHttp |
| `java.nio.file` (Java 11 APIs) | ⚠️ | 57× `Path.of`, 37× `Files.readString/writeString` → Shim/minSdk |
| JDBC/Postgres/Flyway | ✅ entfällt | In-Memory statt DB |
| A2A/gRPC, SSHD | ✅ entfällt | aus dem Lite-Build ausschließen |

**Kernaussage:** Man portiert **nicht Quarkus**, sondern bettet die Engine direkt ein und ersetzt vier Adapter.

---

## 2. Was „QOC Lite" kann (Scope)

### Enthalten
- Chat/Sessions (In-Memory)
- Agenten mit Tools: `read`, `write`, `edit`, `glob`, `grep`
- LLM-Provider über OkHttp (OpenAI-kompatibel, Streaming)
- Permissions/Approval (vereinfacht)
- Einfache Workflows: `start`, `agent`, `decision`, `loop`, `end`, `file_reader/writer`, `json_validator`
- Datei-Workspace im App-Speicher (`filesDir`) + optional SAF-Ordner
- Foreground Service für lange Runs + Notification
- Frage-/HITL-UI (Compose)

### Nicht enthalten (bewusst)
- Shell, Git, Maven, Worktrees
- Factory-Gates (Compile/Test/ArchUnit/Security)
- Patch-Applier/OpenRewrite/Scaffolder
- A2A/gRPC, SSHD/SFTP
- Voller `workflow-runner` mit Factory-Nodes
- Durable Sessions/Journal (nur Memory; optional Room später)

---

## 3. Die vier Substitutionen im Detail

### 3.1 In-Memory-Storage

**Vorhanden:** `MemoryStores` + `InMemorySessionStore`, `InMemoryConversationStore`, `InMemoryJournal`, `InMemoryClaimStore`, `InMemoryToolOutputStore`, No-Op-Adapters.

**Aufwand:** **0 Tage** (bereits vorhanden).

```java
RuntimeState state = new RuntimeState();
Stores stores = MemoryStores.create(state, new SystemClock(), androidFileSystem);
QocEngine engine = QocEngine.create(
    stores, new StorageConfig(StorageKind.MEMORY), new SystemClock(),
    false, provider, EngineConfig.defaults(), ...);
```

**Einschränkung:** Prozess-Tod = Datenverlust. Optional später: Room/JSON-Persistenz für Sessions.

### 3.2 File-Access

**Vorhanden:** `FileSystem`-Port (`ReadTool`, `WriteTool`, `EditTool`, `GlobTool`, `GrepTool` hängen daran).

**Zu bauen:**
- `AndroidFileSystem implements FileSystem`:
  - Root = `context.getFilesDir()` (app-intern, kein Permission-Dialog)
  - Optional: SAF-Ordner (`DocumentFile`) für nutzerwählbare Workspaces
  - `stat`, `list`, `readText`, `write`, `delete`, `realPath`
- `FileAccess`-Grenzen auf den App-Root setzen.

**Aufwand:** **3–5 Tage** (inkl. Tests).

**Achtung:** `java.nio.file` ist auf Android ab API 26 teilweise vorhanden; `Path.of`/`Files.readString` sind Java-11-APIs. Zwei Optionen:
1. **minSdk 33/34** und prüfen, ob libcore die Methoden enthält, oder
2. **Compat-Shim**: `Path.of(x)` → `Paths.get(x)`, `Files.readString(p)` → `new String(Files.readAllBytes(p), UTF_8)`.
   - 57 + 37 Stellen, mechanisch, ~2–3 Tage.

### 3.3 OkHttp statt `java.net.http`

**Vorhanden:** `HttpTransport`-Port (`postJson`, `get`, `openChannel`).

**Zu bauen:**
- `OkHttpTransport implements HttpTransport` (~200–300 Zeilen):
  - `postJson` → `OkHttpClient.newCall(...)`
  - `get` → dito
  - `openChannel` → WebSocket/SSE (OkHttp `EventSource` oder eigenes SSE-Parsing)
- Provider-Adapter (`OpenAiCompatibleProvider`):
  - Request → OpenAI-Chat-Completions-JSON
  - Response/SSE → `ModelEvent`-Stream (`TextDelta`, `ToolCallRequested`, `Finished`, `ProviderFailed`)
  - ~400–600 Zeilen (abhängig von Streaming/Tool-Calls)

**Direkte `java.net.http`-Stellen** (nicht über den Port):
| Datei | Nutzung | Lösung |
|---|---|---|
| `runtime/resilience/WebhookAlerter.java` | Webhook | OkHttp oder deaktivieren |
| `runtime/resilience/DefaultPreflightChecker.java` | Preflight | OkHttp oder deaktivieren |
| `runtime/resilience/DefaultErrorClassifier.java` | `HttpTimeoutException` | auf eigenen Fehlertyp mappen |
| `runtime/provider/client/SystemOneHttpClient.java` | Decision-API | deaktivieren (Lite) |
| `workflow-runner/.../DefaultNodeDispatcher.java` | `rest_call`/`mcp_call` | OkHttp oder Node deaktivieren |
| `workflow-runner/.../PrCreator.java` | GitHub-PR | deaktivieren (Lite) |

**Aufwand:** **1–2 Wochen** (Adapter + Provider + Tests).

### 3.4 ThreadPool statt Virtual Threads

**Betroffene Dateien (9 Stellen):**
- `runtime/step/Step.java` (`PARALLEL_EXECUTOR`)
- `runtime/tool/runtime/ToolRuntime.java`
- `runtime/tool/subagent/SubagentTool.java`
- `runtime/tool/shell/ProcessRegistry.java`
- `adapter/process/JdkProcessRunner.java`

**Lösung:**
- `Executors.newFixedThreadPool(N)` oder `newCachedThreadPool()` mit benannten Threads.
- `Thread.ofVirtual()` → `new Thread(...)` / Executor.
- `newVirtualThreadPerTaskExecutor()` → `new ThreadPoolExecutor(...)`.
- Parallelität bleibt erhalten (Tool Calls laufen weiterhin parallel, nur mit OS-Threads).

**Aufwand:** **2–3 Tage** (mechanisch + Tests).

---

## 4. Weitere Android-Baustellen

| Thema | Aufwand | Lösung |
|---|---|---|
| **Build-Setup** | 3–5 Tage | Android-Modul, minSdk 26/34, multidex, R8 keep rules, core library desugaring |
| **R8/Jackson/SnakeYAML** | 2–4 Tage | Keep-Regeln für Jackson-Modelle, ServiceLoader, SnakeYAML |
| **Method Count / APK-Größe** | 1–2 Tage | Multidex; ggf. Swagger/Javaparser ausschließen |
| **Provider/Streaming** | s. 3.3 | OkHttp SSE |
| **Foreground Service** | 3–5 Tage | `FOREGROUND_SERVICE_DATA_SYNC`, Notification, Coroutine-Scope |
| **Datei-Picker/SAF** | 3–5 Tage | `ACTION_OPEN_DOCUMENT_TREE`, persistable URI permissions |
| **API-Key-Speicher** | 1–2 Tage | EncryptedSharedPreferences / Android Keystore |
| **Berechtigungen/Approval-UI** | 3–5 Tage | Compose-Dialoge, Permission-Gate |
| **Tests** | 1–2 Wochen | JVM-Unit-Tests für Adapter + Instrumented Tests |
| **Härtung** | 1–2 Wochen | Memory-Profiling, OEM-Background-Kills, Security-Review |

---

## 5. Aufwandsschätzung

### Variante 1 — „QOC Lite MVP" (1 erfahrener Dev)
Scope: Chat, Sessions, read/write/glob/grep, OpenAI-Provider, Memory, Foreground Service, einfache UI.

| Phase | Aufwand |
|---|---|
| Build-Setup + R8 | 1 Woche |
| Adapter (FileSystem, OkHttp, ThreadPool) | 2 Wochen |
| Provider + Streaming | 1–2 Wochen |
| Engine-Wiring + Tool-Set | 1 Woche |
| UI (Chat, Approval, Settings) | 1–2 Wochen |
| Tests/Härtung | 1–2 Wochen |
| **Gesamt** | **7–10 Wochen** |

### Variante 2 — „QOC Lite solide" (2–3 Devs)
Zusätzlich: SAF-Workspaces, Room-Persistenz, Notification-Push, bessere UI, Security-Review.

| Phase | Aufwand |
|---|---|
| Wie Variante 1 | 7–10 Wochen |
| SAF + Persistenz | 1–2 Wochen |
| Security/Härtung/Store-Vorbereitung | 2–3 Wochen |
| **Gesamt (parallelisiert)** | **2–4 Monate** |

### Variante 3 — „Volle Factory auf Android"
**Nicht realistisch.** Shell/Git/Maven/Gates fehlen; selbst mit Portierung bleibt es ein anderes Produkt. Aufwand 6+ Monate und dauerhaft eingeschränkter Funktionsumfang.

---

## 6. Konkrete Reihenfolge (How-to)

1. **Android-Projekt** anlegen (Kotlin, Compose, minSdk 26/34, multidex, desugaring).
2. **Engine-Module** als Gradle-Dependency/AAR einbinden; A2A/SSHD/Swagger/Javaparser für Lite ausschließen.
3. **R8-Keep-Regeln** für Jackson/SnakeYAML/ServiceLoader.
4. **`AndroidFileSystem`** implementieren (filesDir + SAF).
5. **`OkHttpTransport`** implementieren; `HttpTransport`-Port injizieren.
6. **Provider-Adapter** (OpenAI-kompatibel, SSE) implementieren.
7. **Virtual Threads** durch `ThreadPoolExecutor` ersetzen (5 Dateien).
8. **`Path.of`/`Files.readString/writeString`** shimmen (oder minSdk prüfen).
9. **`QocEngine.create(...)`** mit `MemoryStores` + `StorageConfig(MEMORY)` wiren.
10. **Tool-Set** registrieren: read/write/edit/glob/grep; Shell/Process/Git/Worktree deaktivieren.
11. **Foreground Service** für Runs; **Compose-UI** für Chat/Approval/Dateien.
12. **Tests**: JVM-Adapter-Tests + Instrumented Smoke-Test auf Emulator/Gerät.
13. **Härtung**: R8-Minify, Memory-Profiling, OEM-Background-Test, Security-Review.

---

## 7. Risiken

| Risiko | Schwere | Mitigation |
|---|---|---|
| `java.nio.file`-API-Lücken | Mittel | Compat-Shim oder minSdk 33/34 |
| Jackson/R8-Reflection | Mittel | Keep-Regeln + Tests |
| Method Count/APK-Größe | Mittel | Multidex, Lite-Abhängigkeiten |
| OEM-Background-Kills | Hoch | Foreground Service + Battery-Optimization-Hinweis |
| API-Key-Sicherheit | Hoch | Keystore/EncryptedSharedPreferences, kein Logging |
| Prompt-Injection/Tool-Missbrauch | Hoch | Permission-Gate, Tool-Allow-List, Approval-UI |
| Fehlende Factory-Fähigkeiten | Akzeptiert | Scope klar als „QOC Lite" definieren |

---

## 8. Fazit

**Machbar:** Ja — als **eingebettete „QOC Lite"-Engine** mit
`MemoryStores` + `AndroidFileSystem` + `OkHttpTransport` + `ThreadPoolExecutor`.
Die Engine ist bereits framework-frei; die vier Adapter sind überschaubar.

**Aufwand:** 7–10 Wochen (1 Dev, MVP) bzw. 2–4 Monate (Team, solide).
**Nicht machbar:** die volle Factory (Maven/Git/Shell/Gates) auf Android — dafür fehlen
die Prozess- und Tooling-Voraussetzungen.

**Empfehlung:** Zuerst **Szenario A/B** (Client/PWA) für den vollen QOC-Funktionsumfang.
„QOC Lite" nur, wenn **Offline-Betrieb** oder **On-Device-Chat** ein echtes Produktziel ist.