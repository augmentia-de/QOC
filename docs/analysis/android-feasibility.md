# QOC as an Android App — Feasibility Analysis

**Date:** 2026-12-01  
**Question:** Can QOC be operated as an app on Android?  
**Short answer:** As a **native on-device engine**, no (without a months-long port). As an **Android client** against a QOC server, **yes, in the short term**. As an **embedded engine (AAR)**, **partially**, with considerable effort and loss of functionality.

---

## 1. Starting Point: What Is QOC Technically?

| Aspect | State |
|---|---|
| Language | Java 21 |
| Runtime | JVM (Quarkus 3.40) or GraalVM Native Image |
| Native binary | Linux ELF (glibc/musl), x86_64/aarch64 |
| UI | React 19 SPA (Vite), bundled in `META-INF/resources` |
| API | HTTP/JSON + SSE (`/api/event`, `/api/events`) |
| Storage | memory / file / SQLite / PostgreSQL |
| Auth | OIDC (PKCE), HTTP Basic, none |
| Engine core | `engine.core` = pure Java (no Quarkus/Jackson/CDI/HTTP dependencies in the core) |
| Engine module | `engine` with A2A gRPC, PostgreSQL, Flyway, SQLite JDBC |
| Workflow runner | Jackson, `java.net.http`, `ProcessBuilder`, JDBC |
| Concurrency | **virtual threads** (`Step`, `ToolRuntime`, `SubagentTool`, `JdkProcessRunner`) |
| Processes | `ProcessBuilder` (shell, Maven, Git, gates) |
| File system | `java.nio.file` (`Path.of`, `Files.readString`, `Files.writeString`) |

---

## 2. Android Constraints (the Hard Facts)

| # | Constraint | Impact on QOC |
|---|---|---|
| 1 | **No JVM** — Android uses ART/Dalvik, no `java` launcher, no `-jar` | Quarkus JAR does not run |
| 2 | **No glibc** — Android uses Bionic libc | GraalVM native binary (glibc) does not run |
| 3 | **No `exec` of arbitrary ELF binaries** from app data (SELinux, W^X) | Native binary cannot be started as a subprocess |
| 4 | **No virtual threads** in ART | `Step.PARALLEL_EXECUTOR`, `ToolRuntime`, `SubagentTool`, `JdkProcessRunner` break |
| 5 | **No `java.net.http.HttpClient`** (Java 11 API) on Android | LLM provider, webhooks, HTTP nodes need OkHttp/Retrofit |
| 6 | **`java.nio.file` only partially** (API 26+; `Path.of`/`Files.readString` missing) | 13 core files + adapters need a shim (`Paths.get`, `readAllBytes`) |
| 7 | **No shell/Git/Maven** | Factory gates (`mvn test`, `ArchitectureTest`), patch applier, worktrees, OpenRewrite unusable |
| 8 | **Scoped storage / SAF** | No freely selectable workspace path; file API must go through SAF |
| 9 | **Background limits** (Doze, app standby, foreground service requirement) | Long workflow runs need a foreground service + notification |
| 10 | **Records/Java 21 features** | 91 records in the engine core; desugaring or minSdk 34+ required |
| 11 | **No JDBC/PostgreSQL/Flyway** | Storage must move to Room/SQLite or a remote API |
| 12 | **No A2A gRPC** | A2A integration is dropped |
| 13 | **APK size / RAM** | Native binary ~50–150 MB; Android devices with 4–8 GB RAM limit parallel agents |

---

## 3. Why Not Simply Use `android.app.Service`?

`android.app.Service` is an **Android component lifecycle**, not a runtime. It solves the
"keeps running in the background" problem, but **not** the "Quarkus/GraalVM runs on Android" problem.

### What a Service Does

| Capability | Yes/No |
|---|---|
| Keep the process alive (with a foreground service) | ✅ |
| Decouple work from the UI thread | ✅ |
| Bind the UI via `bindService` | ✅ |
| Host a local HTTP server (Ktor/NanoHTTPD) | ✅ (if the code is Android-compatible) |
| Notifications / foreground notification | ✅ |
| WorkManager/JobScheduler integration | ✅ |

### What a Service Does Not Do

| Blocker | Why a Service Does Not Help |
|---|---|
| **No JVM** | A service runs in the app process ART, not in a JVM. Quarkus JARs do not run there. |
| **No glibc** | Android uses Bionic. A GraalVM native binary (glibc ELF) is not an Android `.so` and cannot be loaded via `System.loadLibrary`. |
| **No `exec`** | A service may not start arbitrary ELF binaries from app data (SELinux, W^X, Android 10+). |
| **No virtual threads** | ART does not know `Thread.ofVirtual()` / `newVirtualThreadPerTaskExecutor()`. |
| **No `java.net.http`** | The Java 11 HTTP API is missing on Android; a service does not change that. |
| **No full `java.nio.file`** | `Path.of`/`Files.readString` are missing; a service does not change that. |
| **No shell/Git/Maven** | A service has no access to `mvn`, `git`, shell tools; factory gates remain impossible. |
| **No JDBC/Postgres/Flyway** | A service brings no JDBC drivers/Flyway; storage would have to be Room/SQLite/remote. |
| **Scoped storage** | A service is subject to the same SAF/storage rules. |
| **Background limits** | From Android 8, background services are killed; foreground service + notification is mandatory; from Android 12, start restrictions apply, from Android 14, FGS types/permissions. |

### Where a Service Actually Makes Sense

1. **Client scenario (A):** A foreground service keeps the SSE connection and
   push/HITL notifications alive while the UI is in the background.
2. **Embedded scenario (C):** If the engine has been ported to Android (ART-compatible,
   OkHttp instead of `java.net.http`, fixed thread pool instead of virtual threads, Room instead of JDBC),
   a **foreground service** is the right host for the local HTTP server/engine.
   The service is then the **wrapper**, not the **port**.

### Conclusion

`android.app.Service` is **necessary but not sufficient**. It is the right
lifecycle frame for a locally running engine — but the engine itself must first be made
Android-compatible (scenario C) or remain on a server (scenario A/B).

---

## 4. Four Scenarios

### Scenario A — Android Client Against a QOC Server (Recommended)

**Idea:** QOC runs unchanged on a server/NAS/cloud. The Android app is a client:
run list, chat, HITL gates, files, notifications.

**Feasibility:** ✅ **High** — possible today.

**Building blocks:**
- Kotlin + Jetpack Compose (or Flutter/React Native)
- OkHttp/Retrofit for `/api/*`
- OkHttp EventSource for SSE (`/api/event?session=…&live=true`)
- AppAuth-Android for OIDC (PKCE) or basic auth
- File upload/download via `/api/file/upload`, `/api/file/download`
- FCM push for HITL/question events (to be added server-side)
- Optional: WebView for the existing React UI (faster MVP)

**Effort:** 2–6 weeks for a solid MVP (run list, chat, HITL, files).
**Risks:** Network dependency, no offline engine, auth configuration.
**Changes in QOC:** OpenAPI spec, CORS/token docs, FCM hook, possibly mobile UI.

---

### Scenario B — PWA / Trusted Web Activity (Fastest Path)

**Idea:** Make the existing React UI installable as a PWA and/or
bring it to the Play Store as a TWA via Bubblewrap.

**Feasibility:** ✅ **High** — days to 2 weeks.

**Building blocks:**
- `manifest.webmanifest` + service worker
- Responsive layout (React Flow is desktop-oriented; mobile view needed)
- TWA wrapper (Bubblewrap) for the Play Store
- Push via Web Push (VAPID) or FCM

**Effort:** 1–2 weeks (PWA), 2–4 weeks (TWA + store).
**Risks:** No native integrations; React Flow editor impractical on small screens; offline only limited.
**Changes in QOC:** PWA manifest, service worker, responsive UI, push.

---

### Scenario C — Embedded Engine as an Android Library (AAR)

**Idea:** `engine.core` + a reduced workflow runner run directly in the app.

**Feasibility:** ⚠️ **Partial** — 3–6+ months, high risk.

**What Would Need Porting:**
| Component | Problem | Solution |
|---|---|---|
| Virtual threads | ART does not know them | fixed thread pool / coroutines |
| `java.net.http` | missing | OkHttp adapter |
| `java.nio.file` | partial | `java.io`/SAF shim |
| JDBC/Postgres/Flyway | missing | Room/SQLite or remote API |
| `ProcessBuilder`/shell | missing | drop (no factory gates) |
| Records (91) | desugaring/minSdk | minSdk 34+ or Lombok/POJO |
| A2A gRPC | missing | drop |
| Quarkus/CDI | missing | pure Java wiring layer |

**What Would Remain:** Chat, sessions, simple agent workflows, memory, file tools (SAF), LLM calls.
**What Would Be Lost:** Factory workflows (Maven/Git/shell/gates), worktrees, native builds, A2A.
**Effort:** 3–6+ months; afterwards a **different product** ("QOC Lite for Android").

---

### Scenario D — Termux/proot + Native Binary

**Idea:** Install Termux, proot-distro (Ubuntu), start the QOC native binary, UI in the browser.

**Feasibility:** ⚠️ **Technically yes, as a product no.**

**Procedure:**
```bash
pkg install proot-distro
proot-distro install ubuntu
proot-distro login ubuntu
# mount QOC native binary (glibc) + qoc-config
./qoc-runner
# browser: http://localhost:8080
```

**Effort:** Days (for technically savvy users).
**Risks:** No Play Store app character, battery/thermal, security, updates, missing sandbox isolation.
**Target group:** Power users/tinkerers, not end users.

---

## 5. Technical Blocker Matrix

| Blocker | Scenario A | B | C | D |
|---|---|---|---|---|
| No JVM/ART | ✅ irrelevant | ✅ | ⚠️ port needed | ✅ (proot) |
| No glibc | ✅ | ✅ | ✅ | ✅ (proot) |
| No `exec` | ✅ | ✅ | ✅ (no shell) | ⚠️ proot |
| Virtual threads | ✅ | ✅ | ❌ port needed | ✅ |
| `java.net.http` | ✅ | ✅ | ❌ adapter | ✅ |
| `java.nio.file` | ✅ | ✅ | ⚠️ shim | ✅ |
| Shell/Git/Maven | ✅ (server) | ✅ (server) | ❌ dropped | ✅ |
| Scoped storage | ✅ (API) | ✅ | ⚠️ SAF | ✅ |
| Background limits | ⚠️ push/service | ⚠️ push | ❌ service | ❌ |
| JDBC/Postgres | ✅ (server) | ✅ (server) | ❌ Room/remote | ✅ |
| APK/RAM | ✅ small | ✅ small | ❌ large | ⚠️ |

**Legend:** ✅ no problem · ⚠️ limitation · ❌ blocker/port needed

---

## 6. Effort/Risk Matrix

| Scenario | Effort | Risk | Feature Set | Play Store | Recommendation |
|---|---|---|---|---|---|
| A — Client | 2–6 weeks | Low | full QOC access (remote) | ✅ | **Primary** |
| B — PWA/TWA | 1–4 weeks | Low | remote UI, limited mobile | ✅ | **Fastest MVP** |
| C — Embedded | 3–6+ months | High | only "QOC Lite" (no factory) | ✅ | only for offline needs |
| D — Termux | Days | Medium | full QOC (local) | ❌ | niche |

---

## 7. Recommendation

### Primary: Scenario A (Android Client) + B (PWA as Fallback)

1. **The server remains QOC** (native or JVM) — no engine changes required.
2. **Android app** as a Compose client:
   - run list (`/api/workflows/runs`)
   - chat (`/api/session/{id}/prompt`, SSE)
   - HITL (`/api/workflows/runs/{id}/resume` + file gate)
   - files (`/api/file*`)
   - push for HITL/questions
3. **PWA** as a quick intermediate step: manifest + service worker + responsive UI + TWA.

### Only for Real Offline Needs: Scenario C as "QOC Lite"

- `engine.core` is portable (no framework dependencies, ports for FileSystem/ProcessRunner/InstructionLoader).
- But: virtual threads, `java.net.http`, JDBC, shell/Git/Maven, A2A must be replaced or dropped.
- The result is **not** the full factory, but a chat/session/simple-workflow client with a local engine.

### Not Recommended as a Product: Scenario D (Termux)

- Technically feasible, but no app experience, no store distribution, security/battery problems.

---

## 8. What Would Need to Be Added in QOC (for A/B)

| # | Extension | Benefit | Effort |
|---|---|---|---|
| 1 | **OpenAPI spec** (`quarkus-smallrye-openapi`) | stable client generation (Kotlin/TS) | low |
| 2 | **CORS/token docs** for mobile origins | secure client integration | low |
| 3 | **FCM/Web Push hook** for HITL/questions | push instead of polling | medium |
| 4 | **Responsive mobile UI** (or Compose screens) | usability on small screens | medium |
| 5 | **PWA manifest + service worker** | installable, offline-capable (UI) | low |
| 6 | **File upload/download docs** | workspace access from the device | low |
| 7 | **SSE reconnect/docs** | stable live events on mobile | low |

**Not needed for A/B:** engine port, virtual thread replacement, JDBC Room, Quarkus Android.

---

## 9. Verdict

| Question | Answer |
|---|---|
| Can QOC run **natively on Android** (engine on the device)? | **No** — not without a 3–6+ month port and loss of functionality |
| Can QOC be used as an **Android app**? | **Yes** — as a client against a server (scenario A) |
| Is there a **fast path**? | **Yes** — PWA/TWA (scenario B), 1–4 weeks |
| Does an **embedded-engine Android** make sense? | **Only as "QOC Lite"** for offline chat/workflows, not for the factory |
| Is **Termux** an option? | Technically yes, as a product no |

**Bottom line:** QOC is architecturally **server-centric**. The realistic Android path is a **thin client** (Compose or PWA/TWA) against the existing HTTP/SSE API. A native on-device QOC would be its own product with considerable porting effort and without factory capabilities (Maven/Git/shell/gates).

---

*Sources: `qoc/pom.xml`, `qoc/engine/pom.xml`, `qoc/engine/src/main/java/.../Step.java`, `ToolRuntime.java`, `SubagentTool.java`, `JdkProcessRunner.java`, `quarkus/src/main/java/.../HttpApi.java`, `apps/reactflow/package.json`, `qoc/docs/BUILD_AND_RUN_CONFIG.md`, `qoc/deploy/AGENTS.native.md`*
