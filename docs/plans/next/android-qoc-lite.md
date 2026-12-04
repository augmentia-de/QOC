# QOC Lite for Android — Embedded Engine with In-Memory, File Access, OkHttp, ThreadPool

**Date:** 2026-12-01  
**Question:** Is QOC feasible as an embedded Android engine if it uses in-memory storage, Android file access, OkHttp instead of `java.net.http`, and a thread pool instead of virtual threads?  
**Answer:** **Yes, feasible as "QOC Lite".** Effort: **6–10 weeks (1 experienced dev, reduced scope)** to **2–4 months (2–3 devs, solid MVP)**. The full factory (Maven/Git/shell/gates) remains out of scope.

---

## 1. Why This Is Fundamentally Possible

QOC is already built so that the engine can run without Quarkus:

| Component | Status | Relevance for Android |
|---|---|---|
| `engine` — "Pure-Java session engine (no Quarkus/CDI/HTTP)" | ✅ | no Quarkus required |
| `MemoryStores.create(state, clock, fileSystem)` | ✅ | in-memory is already supported |
| `HttpTransport` port + `JdkHttpTransport` adapter | ✅ | OkHttp adapter is a drop-in |
| `FileSystem` port | ✅ | Android adapter (filesDir/SAF) is a drop-in |
| `ProcessRunner` port | ⚠️ | disable on Android (no shell/Git) |
| Virtual threads | ❌ | 9 places in 5 files → thread pool |
| `java.net.http` | ❌ | port + 4 direct places → OkHttp |
| `java.nio.file` (Java 11 APIs) | ⚠️ | 57× `Path.of`, 37× `Files.readString/writeString` → shim/minSdk |
| JDBC/Postgres/Flyway | ✅ not needed | in-memory instead of DB |
| A2A/gRPC, SSHD | ✅ not needed | exclude from the Lite build |

**Key point:** You do **not** port Quarkus; you embed the engine directly and replace four adapters.

---

## 2. What "QOC Lite" Can Do (Scope)

### Included
- Chat/sessions (in-memory)
- Agents with tools: `read`, `write`, `edit`, `glob`, `grep`
- LLM provider via OkHttp (OpenAI-compatible, streaming)
- Permissions/approval (simplified)
- Simple workflows: `start`, `agent`, `decision`, `loop`, `end`, `file_reader/writer`, `json_validator`
- File workspace in app storage (`filesDir`) + optional SAF folder
- Foreground service for long runs + notification
- Question/HITL UI (Compose)

### Not Included (Intentional)
- Shell, Git, Maven, worktrees
- Factory gates (compile/test/ArchUnit/security)
- Patch applier/OpenRewrite/scaffolder
- A2A/gRPC, SSHD/SFTP
- Full `workflow-runner` with factory nodes
- Durable sessions/journal (memory only; optionally Room later)

---

## 3. The Four Substitutions in Detail

### 3.1 In-Memory Storage

**Available:** `MemoryStores` + `InMemorySessionStore`, `InMemoryConversationStore`, `InMemoryJournal`, `InMemoryClaimStore`, `InMemoryToolOutputStore`, no-op adapters.

**Effort:** **0 days** (already available).

```java
RuntimeState state = new RuntimeState();
Stores stores = MemoryStores.create(state, new SystemClock(), androidFileSystem);
QocEngine engine = QocEngine.create(
    stores, new StorageConfig(StorageKind.MEMORY), new SystemClock(),
    false, provider, EngineConfig.defaults(), ...);
```

**Limitation:** Process death = data loss. Optional later: Room/JSON persistence for sessions.

### 3.2 File Access

**Available:** `FileSystem` port (`ReadTool`, `WriteTool`, `EditTool`, `GlobTool`, `GrepTool` depend on it).

**To build:**
- `AndroidFileSystem implements FileSystem`:
  - root = `context.getFilesDir()` (app-internal, no permission dialog)
  - optional: SAF folder (`DocumentFile`) for user-selectable workspaces
  - `stat`, `list`, `readText`, `write`, `delete`, `realPath`
- Set `FileAccess` boundaries to the app root.

**Effort:** **3–5 days** (incl. tests).

**Note:** `java.nio.file` is partially available on Android from API 26; `Path.of`/`Files.readString` are Java 11 APIs. Two options:
1. **minSdk 33/34** and check whether libcore contains the methods, or
2. **compat shim**: `Path.of(x)` → `Paths.get(x)`, `Files.readString(p)` → `new String(Files.readAllBytes(p), UTF_8)`.
   - 57 + 37 places, mechanical, ~2–3 days.

### 3.3 OkHttp Instead of `java.net.http`

**Available:** `HttpTransport` port (`postJson`, `get`, `openChannel`).

**To build:**
- `OkHttpTransport implements HttpTransport` (~200–300 lines):
  - `postJson` → `OkHttpClient.newCall(...)`
  - `get` → ditto
  - `openChannel` → WebSocket/SSE (OkHttp `EventSource` or custom SSE parsing)
- Provider adapter (`OpenAiCompatibleProvider`):
  - request → OpenAI chat completions JSON
  - response/SSE → `ModelEvent` stream (`TextDelta`, `ToolCallRequested`, `Finished`, `ProviderFailed`)
  - ~400–600 lines (depending on streaming/tool calls)

**Direct `java.net.http` places** (not via the port):
| File | Use | Solution |
|---|---|---|
| `runtime/resilience/WebhookAlerter.java` | webhook | OkHttp or disable |
| `runtime/resilience/DefaultPreflightChecker.java` | preflight | OkHttp or disable |
| `runtime/resilience/DefaultErrorClassifier.java` | `HttpTimeoutException` | map to custom error type |
| `runtime/provider/client/SystemOneHttpClient.java` | decision API | disable (Lite) |
| `workflow-runner/.../DefaultNodeDispatcher.java` | `rest_call`/`mcp_call` | OkHttp or disable node |
| `workflow-runner/.../PrCreator.java` | GitHub PR | disable (Lite) |

**Effort:** **1–2 weeks** (adapter + provider + tests).

### 3.4 Thread Pool Instead of Virtual Threads

**Affected files (9 places):**
- `runtime/step/Step.java` (`PARALLEL_EXECUTOR`)
- `runtime/tool/runtime/ToolRuntime.java`
- `runtime/tool/subagent/SubagentTool.java`
- `runtime/tool/shell/ProcessRegistry.java`
- `adapter/process/JdkProcessRunner.java`

**Solution:**
- `Executors.newFixedThreadPool(N)` or `newCachedThreadPool()` with named threads.
- `Thread.ofVirtual()` → `new Thread(...)` / executor.
- `newVirtualThreadPerTaskExecutor()` → `new ThreadPoolExecutor(...)`.
- Parallelism remains (tool calls still run in parallel, just with OS threads).

**Effort:** **2–3 days** (mechanical + tests).

---

## 4. Other Android Work Items

| Topic | Effort | Solution |
|---|---|---|
| **Build setup** | 3–5 days | Android module, minSdk 26/34, multidex, R8 keep rules, core library desugaring |
| **R8/Jackson/SnakeYAML** | 2–4 days | keep rules for Jackson models, ServiceLoader, SnakeYAML |
| **Method count / APK size** | 1–2 days | multidex; exclude Swagger/Javaparser if needed |
| **Provider/streaming** | see 3.3 | OkHttp SSE |
| **Foreground service** | 3–5 days | `FOREGROUND_SERVICE_DATA_SYNC`, notification, coroutine scope |
| **File picker/SAF** | 3–5 days | `ACTION_OPEN_DOCUMENT_TREE`, persistable URI permissions |
| **API key storage** | 1–2 days | EncryptedSharedPreferences / Android Keystore |
| **Permissions/approval UI** | 3–5 days | Compose dialogs, permission gate |
| **Tests** | 1–2 weeks | JVM unit tests for adapters + instrumented tests |
| **Hardening** | 1–2 weeks | memory profiling, OEM background kills, security review |

---

## 5. Effort Estimate

### Variant 1 — "QOC Lite MVP" (1 experienced dev)
Scope: chat, sessions, read/write/glob/grep, OpenAI provider, memory, foreground service, simple UI.

| Phase | Effort |
|---|---|
| Build setup + R8 | 1 week |
| Adapters (FileSystem, OkHttp, ThreadPool) | 2 weeks |
| Provider + streaming | 1–2 weeks |
| Engine wiring + tool set | 1 week |
| UI (chat, approval, settings) | 1–2 weeks |
| Tests/hardening | 1–2 weeks |
| **Total** | **7–10 weeks** |

### Variant 2 — "QOC Lite Solid" (2–3 devs)
Additional: SAF workspaces, Room persistence, notification push, better UI, security review.

| Phase | Effort |
|---|---|
| Same as Variant 1 | 7–10 weeks |
| SAF + persistence | 1–2 weeks |
| Security/hardening/store preparation | 2–3 weeks |
| **Total (parallelized)** | **2–4 months** |

### Variant 3 — "Full Factory on Android"
**Not realistic.** Shell/Git/Maven/gates are missing; even with porting it remains a different product. Effort 6+ months and permanently reduced functionality.

---

## 6. Concrete Order (How-to)

1. **Create the Android project** (Kotlin, Compose, minSdk 26/34, multidex, desugaring).
2. **Integrate engine modules** as a Gradle dependency/AAR; exclude A2A/SSHD/Swagger/Javaparser for Lite.
3. **R8 keep rules** for Jackson/SnakeYAML/ServiceLoader.
4. **Implement `AndroidFileSystem`** (filesDir + SAF).
5. **Implement `OkHttpTransport`**; inject the `HttpTransport` port.
6. **Implement the provider adapter** (OpenAI-compatible, SSE).
7. **Replace virtual threads** with `ThreadPoolExecutor` (5 files).
8. **Shim `Path.of`/`Files.readString/writeString`** (or check minSdk).
9. **Wire `QocEngine.create(...)`** with `MemoryStores` + `StorageConfig(MEMORY)`.
10. **Register the tool set**: read/write/edit/glob/grep; disable shell/process/Git/worktree.
11. **Foreground service** for runs; **Compose UI** for chat/approval/files.
12. **Tests**: JVM adapter tests + instrumented smoke test on emulator/device.
13. **Hardening**: R8 minify, memory profiling, OEM background test, security review.

---

## 7. Risks

| Risk | Severity | Mitigation |
|---|---|---|
| `java.nio.file` API gaps | Medium | compat shim or minSdk 33/34 |
| Jackson/R8 reflection | Medium | keep rules + tests |
| Method count/APK size | Medium | multidex, Lite dependencies |
| OEM background kills | High | foreground service + battery optimization note |
| API key security | High | Keystore/EncryptedSharedPreferences, no logging |
| Prompt injection/tool abuse | High | permission gate, tool allowlist, approval UI |
| Missing factory capabilities | Accepted | define scope clearly as "QOC Lite" |

---

## 8. Conclusion

**Feasible:** Yes — as an **embedded "QOC Lite" engine** with
`MemoryStores` + `AndroidFileSystem` + `OkHttpTransport` + `ThreadPoolExecutor`.
The engine is already framework-free; the four adapters are manageable.

**Effort:** 7–10 weeks (1 dev, MVP) or 2–4 months (team, solid).
**Not feasible:** the full factory (Maven/Git/shell/gates) on Android — the
process and tooling prerequisites are missing.

**Recommendation:** First **Scenario A/B** (client/PWA) for the full QOC feature set.
"QOC Lite" only if **offline operation** or **on-device chat** is a real product goal.
