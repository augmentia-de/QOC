# QOC als Android-App — Umsetzbarkeitsanalyse

**Datum:** 2026-12-01  
**Frage:** Kann QOC als App auf Android betrieben werden?  
**Kurzantwort:** Als **native On-Device-Engine** nein (ohne monatelangen Port). Als **Android-Client** gegen einen QOC-Server **ja, kurzfristig**. Als **eingebettete Engine (AAR)** **teilweise**, mit erheblichem Aufwand und Funktionsverlust.

---

## 1. Ausgangslage: Was ist QOC technisch?

| Aspekt | Stand |
|---|---|
| Sprache | Java 21 |
| Runtime | JVM (Quarkus 3.40) oder GraalVM Native Image |
| Native Binary | Linux-ELF (glibc/musl), x86_64/aarch64 |
| UI | React 19 SPA (Vite), gebündelt in `META-INF/resources` |
| API | HTTP/JSON + SSE (`/api/event`, `/api/events`) |
| Storage | memory / file / SQLite / PostgreSQL |
| Auth | OIDC (PKCE), HTTP Basic, none |
| Engine-Kern | `engine.core` = reines Java (keine Quarkus/Jackson/CDI/HTTP-Abhängigkeiten im Kern) |
| Engine-Modul | `engine` mit A2A gRPC, PostgreSQL, Flyway, SQLite JDBC |
| Workflow-Runner | Jackson, `java.net.http`, `ProcessBuilder`, JDBC |
| Concurrency | **Virtual Threads** (`Step`, `ToolRuntime`, `SubagentTool`, `JdkProcessRunner`) |
| Prozesse | `ProcessBuilder` (Shell, Maven, Git, Gates) |
| Dateisystem | `java.nio.file` (`Path.of`, `Files.readString`, `Files.writeString`) |

---

## 2. Android-Constraints (die harten Fakten)

| # | Constraint | Auswirkung auf QOC |
|---|---|---|
| 1 | **Keine JVM** — Android nutzt ART/Dalvik, kein `java`-Launcher, kein `-jar` | Quarkus-JAR läuft nicht |
| 2 | **Kein glibc** — Android nutzt Bionic libc | GraalVM-Native-Binary (glibc) läuft nicht |
| 3 | **Kein `exec` beliebiger ELF-Binaries** aus App-Daten (SELinux, W^X) | Native Binary kann nicht als Subprozess gestartet werden |
| 4 | **Keine Virtual Threads** in ART | `Step.PARALLEL_EXECUTOR`, `ToolRuntime`, `SubagentTool`, `JdkProcessRunner` brechen |
| 5 | **Kein `java.net.http.HttpClient`** (Java 11 API) in Android | LLM-Provider, Webhooks, HTTP-Nodes brauchen OkHttp/Retrofit |
| 6 | **`java.nio.file` nur teilweise** (API 26+; `Path.of`/`Files.readString` fehlen) | 13 Core-Dateien + Adapter brauchen Shim (`Paths.get`, `readAllBytes`) |
| 7 | **Keine Shell/Git/Maven** | Factory-Gates (`mvn test`, `ArchitectureTest`), Patch-Applier, Worktrees, OpenRewrite nicht nutzbar |
| 8 | **Scoped Storage / SAF** | Kein frei wählbarer Workspace-Pfad; Datei-API muss über SAF laufen |
| 9 | **Background-Limits** (Doze, App-Standby, Foreground-Service-Pflicht) | Lange Workflow-Runs brauchen Foreground Service + Notification |
| 10 | **Records/Java-21-Features** | 91 Records im Engine-Core; Desugaring oder minSdk 34+ nötig |
| 11 | **Kein JDBC/PostgreSQL/Flyway** | Storage muss auf Room/SQLite oder Remote-API umgestellt werden |
| 12 | **Kein A2A gRPC** | A2A-Integration entfällt |
| 13 | **APK-Größe / RAM** | Native Binary ~50–150 MB; Android-Geräte mit 4–8 GB RAM limitieren parallele Agents |

---

## 3. Warum nicht einfach `android.app.Service`?

`android.app.Service` ist ein **Android-Komponenten-Lifecycle**, keine Runtime. Er löst das
„läuft im Hintergrund weiter"-Problem, aber **nicht** das „Quarkus/GraalVM läuft auf Android"-Problem.

### Was ein Service leistet

| Fähigkeit | Ja/Nein |
|---|---|
| Prozess am Leben halten (mit Foreground Service) | ✅ |
| Arbeit vom UI-Thread entkoppeln | ✅ |
| UI per `bindService` anbinden | ✅ |
| Lokalen HTTP-Server hosten (Ktor/NanoHTTPD) | ✅ (wenn der Code Android-kompatibel ist) |
| Benachrichtigungen / Foreground-Notification | ✅ |
| WorkManager/JobScheduler-Integration | ✅ |

### Was ein Service nicht leistet

| Blocker | Warum ein Service nicht hilft |
|---|---|
| **Keine JVM** | Ein Service läuft in der App-Prozess-ART, nicht in einer JVM. Quarkus-JARs laufen dort nicht. |
| **Kein glibc** | Android nutzt Bionic. Ein GraalVM-Native-Binary (glibc-ELF) ist kein Android-`.so` und nicht per `System.loadLibrary` ladbar. |
| **Kein `exec`** | Ein Service darf keine beliebigen ELF-Binaries aus App-Daten starten (SELinux, W^X, Android 10+). |
| **Keine Virtual Threads** | ART kennt `Thread.ofVirtual()` / `newVirtualThreadPerTaskExecutor()` nicht. |
| **Kein `java.net.http`** | Die Java-11-HTTP-API fehlt in Android; Service ändert das nicht. |
| **Kein volles `java.nio.file`** | `Path.of`/`Files.readString` fehlen; Service ändert das nicht. |
| **Keine Shell/Git/Maven** | Ein Service hat keinen Zugriff auf `mvn`, `git`, Shell-Tools; Factory-Gates bleiben unmöglich. |
| **Kein JDBC/Postgres/Flyway** | Ein Service bringt keine JDBC-Treiber/Flyway mit; Storage müsste Room/SQLite/Remote sein. |
| **Scoped Storage** | Ein Service unterliegt denselben SAF-/Storage-Regeln. |
| **Background-Limits** | Ab Android 8 werden Hintergrund-Services gekillt; Foreground Service + Notification ist Pflicht; ab Android 12 gelten Start-Restriktionen, ab Android 14 FGS-Typen/Permissions. |

### Wo ein Service tatsächlich sinnvoll ist

1. **Client-Szenario (A):** Ein Foreground Service hält die SSE-Verbindung und
   Push-/HITL-Benachrichtigungen am Leben, während die UI im Hintergrund ist.
2. **Embedded-Szenario (C):** Wenn die Engine auf Android portiert wurde (ART-kompatibel,
   OkHttp statt `java.net.http`, FixedThreadPool statt Virtual Threads, Room statt JDBC),
   ist ein **Foreground Service** der richtige Host für den lokalen HTTP-Server/die Engine.
   Der Service ist dann die **Verpackung**, nicht die **Portierung**.

### Fazit

`android.app.Service` ist **notwendig, aber nicht hinreichend**. Er ist der richtige
Lebenszyklus-Rahmen für eine lokal laufende Engine — die Engine selbst muss aber zuerst
Android-kompatibel gemacht werden (Szenario C) oder auf einem Server bleiben (Szenario A/B).

---

## 4. Vier Szenarien

### Szenario A — Android-Client gegen QOC-Server (empfohlen)

**Idee:** QOC läuft unverändert auf Server/NAS/Cloud. Die Android-App ist ein Client:
Run-Liste, Chat, HITL-Gates, Dateien, Benachrichtigungen.

**Umsetzbarkeit:** ✅ **Hoch** — heute möglich.

**Bausteine:**
- Kotlin + Jetpack Compose (oder Flutter/React Native)
- OkHttp/Retrofit für `/api/*`
- OkHttp EventSource für SSE (`/api/event?session=…&live=true`)
- AppAuth-Android für OIDC (PKCE) oder Basic Auth
- Datei-Upload/Download über `/api/file/upload`, `/api/file/download`
- FCM-Push für HITL/Question-Events (serverseitig zu ergänzen)
- Optional: WebView für die bestehende React-UI (schneller MVP)

**Aufwand:** 2–6 Wochen für einen soliden MVP (Run-Liste, Chat, HITL, Dateien).
**Risiken:** Netzwerkabhängigkeit, keine Offline-Engine, Auth-Konfiguration.
**Änderungen in QOC:** OpenAPI-Spec, CORS/Token-Doku, FCM-Hook, ggf. mobile UI.

---

### Szenario B — PWA / Trusted Web Activity (schnellster Weg)

**Idee:** Die bestehende React-UI als PWA installierbar machen und/oder via
Bubblewrap als TWA in den Play Store bringen.

**Umsetzbarkeit:** ✅ **Hoch** — Tage bis 2 Wochen.

**Bausteine:**
- `manifest.webmanifest` + Service Worker
- Responsive Layout (React Flow ist desktop-orientiert; Mobile-Ansicht nötig)
- TWA-Wrapper (Bubblewrap) für Play Store
- Push via Web Push (VAPID) oder FCM

**Aufwand:** 1–2 Wochen (PWA), 2–4 Wochen (TWA + Store).
**Risiken:** Keine nativen Integrationen; React-Flow-Editor auf kleinen Screens unpraktisch; Offline nur eingeschränkt.
**Änderungen in QOC:** PWA-Manifest, Service Worker, responsive UI, Push.

---

### Szenario C — Eingebettete Engine als Android Library (AAR)

**Idee:** `engine.core` + ein reduzierter Workflow-Runner laufen direkt in der App.

**Umsetzbarkeit:** ⚠️ **Teilweise** — 3–6+ Monate, hohes Risiko.

**Was portiert werden müsste:**
| Komponente | Problem | Lösung |
|---|---|---|
| Virtual Threads | ART kennt sie nicht | FixedThreadPool / Coroutines |
| `java.net.http` | fehlt | OkHttp-Adapter |
| `java.nio.file` | teilweise | `java.io`/SAF-Shim |
| JDBC/Postgres/Flyway | fehlt | Room/SQLite oder Remote-API |
| `ProcessBuilder`/Shell | fehlt | streichen (keine Factory-Gates) |
| Records (91) | Desugaring/minSdk | minSdk 34+ oder Lombok/POJO |
| A2A gRPC | fehlt | streichen |
| Quarkus/CDI | fehlt | reine Java-Wiring-Schicht |

**Was übrig bliebe:** Chat, Sessions, einfache Agent-Workflows, Memory, Datei-Tools (SAF), LLM-Calls.
**Was wegfällt:** Factory-Workflows (Maven/Git/Shell/Gates), Worktrees, native Builds, A2A.
**Aufwand:** 3–6+ Monate; danach ein **anderes Produkt** („QOC Lite für Android").

---

### Szenario D — Termux/proot + native Binary

**Idee:** Termux installieren, proot-distro (Ubuntu), QOC-Native-Binary starten, UI im Browser.

**Umsetzbarkeit:** ⚠️ **Technisch ja, als Produkt nein.**

**Vorgehen:**
```bash
pkg install proot-distro
proot-distro install ubuntu
proot-distro login ubuntu
# QOC-Native-Binary (glibc) + qoc-config mounten
./qoc-runner
# Browser: http://localhost:8080
```

**Aufwand:** Tage (für technisch versierte Nutzer).
**Risiken:** Kein Play-Store-App-Charakter, Akku/Thermal, Sicherheit, Updates, fehlende Sandbox-Isolation.
**Zielgruppe:** Power-User/Tüftler, nicht Endnutzer.

---

## 5. Technische Blocker-Matrix

| Blocker | Szenario A | B | C | D |
|---|---|---|---|---|
| Keine JVM/ART | ✅ irrelevant | ✅ | ⚠️ Port nötig | ✅ (proot) |
| Kein glibc | ✅ | ✅ | ✅ | ✅ (proot) |
| Kein `exec` | ✅ | ✅ | ✅ (keine Shell) | ⚠️ proot |
| Virtual Threads | ✅ | ✅ | ❌ Port nötig | ✅ |
| `java.net.http` | ✅ | ✅ | ❌ Adapter | ✅ |
| `java.nio.file` | ✅ | ✅ | ⚠️ Shim | ✅ |
| Shell/Git/Maven | ✅ (Server) | ✅ (Server) | ❌ entfällt | ✅ |
| Scoped Storage | ✅ (API) | ✅ | ⚠️ SAF | ✅ |
| Background-Limits | ⚠️ Push/Service | ⚠️ Push | ❌ Service | ❌ |
| JDBC/Postgres | ✅ (Server) | ✅ (Server) | ❌ Room/Remote | ✅ |
| APK/RAM | ✅ klein | ✅ klein | ❌ groß | ⚠️ |

**Legende:** ✅ kein Problem · ⚠️ Einschränkung · ❌ Blocker/Port nötig

---

## 6. Aufwands-/Risiko-Matrix

| Szenario | Aufwand | Risiko | Funktionsumfang | Play Store | Empfehlung |
|---|---|---|---|---|---|
| A — Client | 2–6 Wochen | Niedrig | Voller QOC-Zugriff (Remote) | ✅ | **Primär** |
| B — PWA/TWA | 1–4 Wochen | Niedrig | Remote-UI, eingeschränkt mobil | ✅ | **Schnellster MVP** |
| C — Embedded | 3–6+ Monate | Hoch | Nur „QOC Lite" (keine Factory) | ✅ | Nur bei Offline-Bedarf |
| D — Termux | Tage | Mittel | Voller QOC (lokal) | ❌ | Nische |

---

## 7. Empfehlung

### Primär: Szenario A (Android-Client) + B (PWA als Fallback)

1. **Server bleibt QOC** (native oder JVM) — keine Engine-Änderungen nötig.
2. **Android-App** als Compose-Client:
   - Run-Liste (`/api/workflows/runs`)
   - Chat (`/api/session/{id}/prompt`, SSE)
   - HITL (`/api/workflows/runs/{id}/resume` + Datei-Gate)
   - Dateien (`/api/file*`)
   - Push für HITL/Questions
3. **PWA** als schneller Zwischenschritt: Manifest + Service Worker + responsive UI + TWA.

### Nur bei echtem Offline-Bedarf: Szenario C als „QOC Lite"

- `engine.core` ist portierbar (keine Framework-Abhängigkeiten, Ports für FileSystem/ProcessRunner/InstructionLoader).
- Aber: Virtual Threads, `java.net.http`, JDBC, Shell/Git/Maven, A2A müssen ersetzt oder gestrichen werden.
- Ergebnis ist **nicht** die volle Factory, sondern ein Chat-/Session-/einfacher-Workflow-Client mit lokaler Engine.

### Nicht empfehlenswert als Produkt: Szenario D (Termux)

- Technisch machbar, aber kein App-Erlebnis, keine Store-Distribution, Sicherheits-/Akku-Probleme.

---

## 8. Was in QOC ergänzt werden müsste (für A/B)

| # | Erweiterung | Nutzen | Aufwand |
|---|---|---|---|
| 1 | **OpenAPI-Spec** (`quarkus-smallrye-openapi`) | Stabile Client-Generierung (Kotlin/TS) | Niedrig |
| 2 | **CORS/Token-Doku** für mobile Origins | Sichere Client-Anbindung | Niedrig |
| 3 | **FCM/Web-Push-Hook** für HITL/Questions | Push statt Polling | Mittel |
| 4 | **Responsive Mobile-UI** (oder Compose-Screens) | Nutzbarkeit auf kleinen Screens | Mittel |
| 5 | **PWA-Manifest + Service Worker** | Installierbar, offline-fähig (UI) | Niedrig |
| 6 | **Datei-Upload/-Download-Doku** | Workspace-Zugriff vom Gerät | Niedrig |
| 7 | **SSE-Reconnect/Doku** | Stabile Live-Events mobil | Niedrig |

**Nicht nötig für A/B:** Engine-Port, Virtual-Thread-Ersatz, JDBC-Room, Quarkus-Android.

---

## 9. Verdict

| Frage | Antwort |
|---|---|
| Kann QOC **nativ auf Android** laufen (Engine auf dem Gerät)? | **Nein** — ohne 3–6+ Monate Port und Funktionsverlust |
| Kann QOC als **Android-App** genutzt werden? | **Ja** — als Client gegen Server (Szenario A) |
| Gibt es einen **schnellen Weg**? | **Ja** — PWA/TWA (Szenario B), 1–4 Wochen |
| Ist ein **Embedded-Engine-Android** sinnvoll? | **Nur als „QOC Lite"** für Offline-Chat/Workflows, nicht für die Factory |
| Ist **Termux** eine Option? | Technisch ja, als Produkt nein |

**Bottom line:** QOC ist architektonisch **server-zentriert**. Der realistische Android-Weg ist ein **dünner Client** (Compose oder PWA/TWA) gegen die bestehende HTTP/SSE-API. Ein natives On-Device-QOC wäre ein eigenes Produkt mit erheblichem Port-Aufwand und ohne Factory-Fähigkeiten (Maven/Git/Shell/Gates).

---

*Quellen: `qoc/pom.xml`, `qoc/engine/pom.xml`, `qoc/engine/src/main/java/.../Step.java`, `ToolRuntime.java`, `SubagentTool.java`, `JdkProcessRunner.java`, `quarkus/src/main/java/.../HttpApi.java`, `reactflow/package.json`, `qoc/docs/BUILD_AND_RUN_CONFIG.md`, `qoc/deploy/AGENTS.native.md`*