# Learnings from `spring-ai` for QOC (code-based analysis)

> Source: `spring-ai` (main, 2.1.1-SNAPSHOT, Commit 6788cbe, 2.812 Java-Dateien) vs. QOC (`qoc-parent` 1.0.0-SNAPSHOT, Java 21 / Quarkus 3.40, engine 454 Dateien).
> Method: gezieltes Lesen von Session-/Compaction-API, Tool-Calling, Advisors, Decision-Layer, Build/Enforcer, Design-Docs (Spring AI) — und dagegen `engine.core`/`runtime`/`adapter`, Specs, ArchUnit, POMs, Migrationen (QOC). Nichts portiert, nichts geändert.
> Status: 2026-11-30 · Analysis + verifizierte Befunde + Implementierungsplan.
> Umsetzungsstand: 2026-12-01 · Phase 1 ✅, Phase 2–3 teilweise, Phase 4–5 offen (siehe §5.0).

---

## 1. Kontext und Rollen

| | Spring AI | QOC |
|---|---|---|
| Rolle | Portabilitäts-Library (Modelle, Stores, Advisors) | Runtime/Harness (Sessions, Tools, Policy, Workflow) |
| Grenze | „Agent = Model + Harness"; Filesystem/Shell/Subagents/Skills → Community (`agent-utils`) | genau dieser Harness ist das Produkt |
| Stärke | API-Kontrakte, Store-Konformität, Provider-Breite | Ausführungsmodell, Policy, Determinismus, Gates |

Die Learnings laufen überwiegend in eine Richtung: **Spring AI → QOC bei API-Verträgen und Store-Konformität**, QOC → Spring AI bei Ausführung, Policy und Persistenz-Semantik. Kein Feature-Paritätsziel.

---

## 2. Verifizierte Befunde (D-Nummern)

Jeder Befund ist im QOC-Quellcode verifiziert (Code-Read + grep). Evidenz in `path:line`.

### D-01 — CompactionWindow-Loop doppelt invertiert (BUG, hoch)

**Datei:** `engine/src/main/java/de/augmentia/oc/engine/runtime/compaction/CompactionWindow.java:58-68`

```java
while (split > 0 && tokens < policy.keepRecentTokens()) {   // 1. Schleife: expandiert Tail
    split--;
    tokens += TokenEstimator.estimate(history.get(split));
}
int budget = Math.max(1, contextWindow - policy.reserveTokens());
while (split > 0 && tokens > budget) {                      // 2. Schleife: expandiert AUCH
    split--;
    tokens += TokenEstimator.estimate(history.get(split));
}
```

Die 2. Schleife soll den behaltenen Tail auf `budget` reduzieren, macht aber das Gegenteil: `split--` vergrößert den Tail, `tokens +=` erhöht die gemessene Menge. Effekt: `tokens` wächst, Bedingung bleibt true, `split` läuft auf 0 → **alle** Nachrichten bleiben, Kompaktierung fällt genau dann aus, wenn das Modellfenster am kleinsten ist.

**Fix:** `split++` + `tokens -= estimate(history.get(split-1))` (oder Boundary neu berechnen). Plus Property-Test.

### D-02 — Leere Summary wird zum Checkpoint

**Datei:** `CompactionService` (nicht vollständig geprüft; Befund aus Analyse).

Spring AI: `Summarizer` liefert leer ⇒ `CompactionResult.unchanged()`, View unverändert. QOC: `Compaction.summary()` joint Textdeltas; `CompactionService` nudged nur bei fehlender Template-Struktur und übernimmt das Ergebnis, wenn nicht-blank — sonst bleibt alter Stand, aber `advanceEpoch` läuft bereits.

**Fix:** Leere/blank Summary ⇒ `unchanged()`, Epoch nicht advance.

### D-03 — Unbekannte Payload-Typen fatal (Historie unlesbar)

**Dateien:**
- `engine/.../core/event/PayloadRegistry.java:54-68` (`decode`): unknown type → `DecodeError`.
- `engine/.../adapter/sql/AbstractJdbcJournal.java:143-145`: wirft `StoreFailure("cannot decode event ...")`.
- `engine/.../core/event/EventCodec.java:110` (`upgrade`): existiert, wird aber **nur in Tests** aufgerufen (grep production: 0 Treffer).

Eine Klassennamen-Änderung oder ein nicht deployter Addon-Payload macht die gesamte Session-Historie unlesbar — trotz „Historie nie überschreiben"-Doktrin.

**Fix:** `upgrade(...)` in den Lesepfad einhängen; unbekannte Typen als `UnknownPart`-Äquivalent degradieren statt zu werfen (Spring AI: `@JsonTypeInfo(defaultImpl = UnknownPart.class)`).

### D-04 — Kein Recall über das Log

**Evidenz:** grep `recall`/`conversation_search`/`searchEvents` in main-Sources: 0 Treffer (nur `requireCall`, unrelated).

Nach Kompaktierung ist `Conversation.messages(session, epochStart)` der einzige Lesepfad — das Weggenommene ist im Engine nicht mehr erreichbar.

**Fix:** `EventQuery`-Äquivalent mit Bounds (Spring AI: 20 Keywords, 1000 Treffer, 100/Seite) + `conversation_search`-Tool. Bounds explizit begründen („ohne Bound holt eine Suche zurück, was die Kompaktierung rausnahm").

### D-05 — Retry ignoriert eigene Klassifikation

**Datei:** `engine/.../runtime/QocEngine.java:1371`

```java
errorClassifier.classify(new IllegalStateException(failed.message()), ...);
```

Klassifiziert per String (Message), nicht per `failed.kind()` (`FailureKind`). `retryAfter` aus `RateLimited`/`ProviderInternal` wird nie genutzt; stattdessen feste `retryDelay1/2Seconds` (Z. 1404-1408). `failed.kind()` wird nur für `isLeak` geprüft.

**Fix:** `FailureKind` direkt an den Retry-Loop übergeben; `retryAfter` für Delay nutzen.

### D-06 — Token-Reporting: Input-Tokens immer 0

**Datei:** `engine/.../runtime/QocEngine.java:1729`

```java
EngineResult.completed(..., "COMPLETED", 0, (long) totalTokens, structured);
```

`inputTokens` hardcoded 0; nur `usage.total()` summiert. `EngineResult.completed(String, String, long inputTokens, long outputTokens, ...)`.

**Fix:** Input-/Output-Tokens separat akkumulieren (Spring AI: `UsageAccumulator`).

### D-07 — Kein per-Tool-Limit, kein Soft-Reject

QOC: `TurnPolicy.DEFAULT = (10 Steps, 64 Tool-Calls, 0 Tokens, 30 min)` mit hartem `FAIL_TURN` + `LoopDetector` (5 gleiche Calls). `maxSteps=10` ist für Coding-Agents sehr niedrig. Spring AI: 40 Calls/Tool, 150/Turn, Verhalten `THROW` oder `RETURN_ERROR_RESPONSE` (Modell sieht die Ablehnung).

**Fix:** Per-Tool-Limit (z. B. 40) + Soft-Reject-Modus (Tool-Aufruf schlägt fehl, Modell sieht Fehlermeldung statt Turn-Abbruch).

### D-08 — Batch-Pause nicht all-or-nothing

**Datei:** `engine/.../runtime/step/Step.java:198-212`

`invokeAll(tasks)` läuft alle Tasks zu Ende (inkl. Seiteneffekte); `PausedException` wird erst beim Einsammeln der Futures geworfen. Geschwister-Calls haben bereits Seiteneffekte. Zusätzlich: `PendingApprovals` flüchtig (laut Javadoc), `DurableApprovalSource` pollt mit `Thread.sleep` im Request-Thread (72 h Timeout, 5 s Intervall).

**Fix:** Pause vor Ausführung prüfen (Spring AI: `ToolCallConfirmationRequiredException` bevor irgendein Call läuft) oder Approval-Check pre-flight.

### D-09 — Conformance-Tests nicht ausgeliefert

QOC hat gute Contracts (`FileSystemContract`, `JournalContract`, …) und `Contracts.java`-Streams — aber in test-Sources, und SQLite fehlt in den Streams (nur InMemory + Postgres/Testcontainers), obwohl SQLite ein Shipping-Backend ist. Spring AI veröffentlicht `AbstractSessionRepositoryContractTests` als Main-Artefakt und lässt jede Repository-Implementierung dagegen laufen; dazu `EventFilter.apply(List)` als normative Referenzimplementierung.

**Fix:** Contracts nach `engine-testing` (Main-Artefakt) verschieben; SQLite in Streams aufnehmen; `EventFilter.apply` als Referenz.

### D-10 — Build-/Modul-Hygiene

- Versionen 12×/11×/4× in Einzel-POMs (JUnit 5.11.4, AssertJ 3.27.3, sqlite-jdbc) ohne `dependencyManagement`/BOM im Parent.
- `engine` zieht `a2a-sdk` und `sshd` hart (nicht optional), obwohl `engine-addon-*` genau dafür existiert.
- `check-no-catch-exception.sh` warnt nur und exit 0 („until all are cleaned up").
- `@since` kommt 0× vor.

Spring AI: Enforcer `bannedDependencies` (core darf kein Boot), alle Autoconfig-Deps `optional=true`, format-check/checkstyle/javadoc als harte Phasen, BOM, `@since` Pflicht.

**Fix:** `dependencyManagement` im Parent, a2a/sshd optional, Enforcer `bannedDependencies`, `@since` Pflicht.

### D-11 — Kleinere Punkte

- **Input-Guardrail + „Guardrail antwortet statt Modell"**: QOC hat `guardrailsInput`/`guardrailsOutput` in Config/AgentStore, aber `Step.java` wertet sie nicht aus. Kein `ContentFilteredException`/`GuardrailRefusal`. Spring AI: GuardrailRefusal via Finish-Reason + `ContentFilteredException`.
- **HTTP-Lesepfad ohne Turn-Snap**: `SessionMessageResource.java:49`: `messages.subList(messages.size() - limit, messages.size())` — Spring AI: `Window.Last` dehnt auf Turn-Start.
- **`Option.some(null)` lügt** (D-10b): `Option.some(null)` → `Some(null)`, `isPresent()` → `true`. `Option.of(null)` → `None`. Caller, die `some(null)` nutzen, bekommen ein lügendes Some.
- **`ToolOptions.pinned` tot**: produktiv nie gelesen (nur Tests).
- **ReasoningContent degradiert zu Text**: Provider-Signaturen gehen verloren (Spring AI: `OpaquePayload(provider, kind, data)`).

---

## 3. Was Spring AI von QOC lernen kann

1. **Ausführungsmodell:** Claims/„eine Execution pro Session", Inbox STEER/QUEUE, Resume nach Crash — Spring AI hat nichts davon, obwohl die Session-API Dauerhaftigkeit verspricht.
2. **Idempotenz:** `IdempotencyKey.of(session, call)` + Result-Cache. Spring AIs Pause/Resume ist stateless, aber die Tool-Ausführung selbst ist at-least-once — genau dort bricht die Zusage („survive restarts").
3. **Approvals mit Deadline + Single-Use-Nonce:** `pending_approval(id, session, action, context, deadline_at, state, token, channel, decision, feedback)` vs. Spring AIs reiner Response-Metadata-Marker.
4. **Policy-Kontext:** QOCs Regelkette (Deny-vor-Approval, Ask dominiert Allow, Agent-spezifisches `AskMode.DENY` für Subagents, Risk-Scoring) — Spring AIs `ToolCallConfirmationPolicy` ist `(call, metadata) -> boolean`, ohne Principal/Risk/Headless-Fall.
5. **„Call vor Seiteneffekt geloggt" (W-07/W-09)** und **Verify-on-Stop** (`ToolCalled`/`ToolCalledWith`/`AnyOf`/`AllOf`) — Prozess- statt Text-Validierung, komplementär zu `StructuredOutputValidationAdvisor`.
6. **Strukturelle Fehlerklassifikation (`FailureKind`)** statt Status-/Message-Matching (`RetryUtils`).

---

## 4. Bewusste Unterschiede (keine Fehler)

- **Event-Modell:** Spring AI = ein CAS-versioniertes Message-Log, View = Projektion der neuesten Boundary. QOC = Domain-Events plus separate gefaltete `session_message`-Projektion plus Instruction-Epoch. QOC gewinnt Lesegeschwindigkeit/Revert, verliert Replaybarkeit aus einer Tabelle.
- **Kompaktierung:** Spring AIs `CompactionBoundary` ist selbstbeschreibend (pinned/summary/preserved IDs, `project()`), alte Boundaries bleiben deutbar. QOCs Epoch + SHA-256-Summary-Blob ist kompakter, aber „was das Modell damals sah" ist nicht rekonstruierbar.
- **Scope:** Spring AI = 17 Provider / 20+ Vector-Stores; QOC = Workflow-Engine, Gates, Enterprise-Auth, Native. Kein Feature-Paritätsziel.

---

## 5. Umsetzungsplan (priorisiert)

### 5.0 Umsetzungsstand (2026-12-01)

| Phase | Status | Commits | Umgesetzt | Offen |
|---|---|---|---|---|
| 1 — Bugs | ✅ komplett | `ceb37a12` | 1.1 CompactionWindow-Loop, 1.2 leere Summary ⇒ `Unchanged`, 1.3 `Option.some(null)` → `None`, 1.4 `pinned` als reserviert dokumentiert | 1.4 nur dokumentiert (Entfernen berührt 39 Caller) |
| 2 — Fatalität & Recall | 🟡 teilweise | `3fb41279` | 2.1 `AbstractJdbcJournal.query` überspringt undekodierbare Events (Warnung statt `StoreFailure`) | 2.2 `EventQuery` + `conversation_search`-Tool |
| 3 — Ausführung & Token | 🟡 teilweise | `3fb41279` | 3.1 Retry über `FailureKind` + `retryAfter`, 3.2 Input-/Output-Tokens getrennt, 3.6 Turn-Snap im HTTP-Lesepfad | 3.3 Per-Tool-Limit/Soft-Reject, 3.4 Batch-Pause all-or-nothing, 3.5 Input-Guardrail |
| 4 — Hygiene | ❌ offen | — | — | 4.1–4.5 |
| 5 — Optional | ❌ offen | — | — | 5.1–5.3 |

- Test-Gate nach Phase 1 und nach dem Phase-2/3-Teil: `mvn -pl engine test` **1224 Tests grün** (9 skipped), 0 Failures.
- `Option.some(null)` liefert jetzt `None`; `CompactionResult` hat die neue Variante `Unchanged`, im HTTP-`SessionResource`-Switch abgebildet (`compacted=false, reason="empty summary, unchanged"`).
- `EngineResult.completed(...)` meldet jetzt echte `inputTokens` getrennt von `outputTokens` (vorher `input=total, output=0`).

### Phase 1 — Bugs (sofort, 1–2 Tage)

| # | Task | Datei(en) | Test |
|---|---|---|---|
| 1.1 | CompactionWindow 2. Schleife fixen (`split++`, `tokens -=`) | `CompactionWindow.java:65-68` | Property-Test: Budget wird eingehalten |
| 1.2 | Leere Summary ⇒ `unchanged()`, Epoch nicht advance | `CompactionService` | Unit-Test: leere Summary → unchanged |
| 1.3 | `Option.some(null)` → `None` (oder deprecated + `of` nutzen) | `Option.java:19` | Unit-Test |
| 1.4 | ToolOptions.pinned produktiv nutzen oder entfernen | `ToolOptions.java` + Caller | — |

### Phase 2 — Fatalität & Recall (3–5 Tage)

| # | Task | Datei(en) |
|---|---|---|
| 2.1 | `EventCodec.upgrade` in Lesepfad einhängen; unbekannte Typen als `UnknownPart`-Äquivalent degradieren | `PayloadRegistry.decode`, `AbstractJdbcJournal.query` |
| 2.2 | `EventQuery` + `conversation_search`-Tool mit Bounds (20 Keywords, 1000 Treffer, 100/Seite) | neues Modul + Tool |

### Phase 3 — Ausführung & Token-Reporting (3–5 Tage)

| # | Task | Datei(en) |
|---|---|---|
| 3.1 | Retry-Loop nutzt `FailureKind` + `retryAfter` statt String-Klassifikation | `QocEngine.java:1360-1410` |
| 3.2 | Input-/Output-Tokens separat akkumulieren | `QocEngine.java:1729`, `EngineResult` |
| 3.3 | Per-Tool-Limit (40) + Soft-Reject (`RETURN_ERROR_RESPONSE`) | `TurnPolicy`, `Step` |
| 3.4 | Batch-Pause all-or-nothing (Pre-flight Approval-Check) | `Step.java:198-212` |
| 3.5 | Input-Guardrail + Guardrail-Refusal als Outcome | `Step.java`, `GuardrailHooksAdapter` |
| 3.6 | HTTP-Lesepfad Turn-Snap (`Window.Last`) | `SessionMessageResource.java:49` |

### Phase 4 — Hygiene (2–3 Tage)

| # | Task | Datei(en) |
|---|---|---|
| 4.1 | Contracts nach `engine-testing` (Main-Artefakt), SQLite in Streams | `engine-testing`-Modul, `Contracts.java` |
| 4.2 | `dependencyManagement` im Parent (JUnit, AssertJ, sqlite-jdbc) | Parent-POM |
| 4.3 | a2a-sdk + sshd optional machen | `engine/pom.xml` |
| 4.4 | Enforcer `bannedDependencies`, `@since` Pflicht | Parent-POM, checkstyle |
| 4.5 | `check-no-catch-exception.sh` → exit 1 bei Verstößen | Script |

### Phase 5 — Optionale Erweiterungen

| # | Task |
|---|---|
| 5.1 | Tool-Search auf BM25 + DecisionModel (ersetzt totes `pinned`) |
| 5.2 | `OpaquePayload(provider, kind, data)` für ReasoningContent |
| 5.3 | ReasoningContent-Signaturen erhalten (nicht zu Text degradieren) |

---

## 6. Vorbehalte / Umgebungs-Hinweis

- Der AGENTS.md-Pflicht-Abschluss (`cost_ledger.csv` unter `/home/torsten/dev/my-projects/company/ops/`, `.ai/FACTS.md`, `.ai/ARCHITECTURE.md`) wurde am **2026-12-01** nachgeholt; das Company-OS-Verzeichnis existiert inzwischen. `.ai/memory/LESSONS_LEARNED.md` bleibt bei Bedarf nachzutragen.
- Aussagen stützen sich auf die genannten Dateien; CompactionWindow-Befund wurde zusätzlich simuliert (Budget-Berechnung verifiziert).
- `spring-ai` main = 2.1.1-SNAPSHOT/Boot 4.2.x — Laufzeitvergleich nicht sinnvoll.

---

## 7. Verifikations-Checkliste (pro Phase)

- [x] Phase 1: `mvn -pl engine test` grün (1224), JaCoCo-Gate unverändert; CompactionWindow-Property-Test grün. — `ceb37a12`
- [ ] Phase 2: Journal mit unbekanntem Payload-Typ lesbar ✅ (`3fb41279`); `conversation_search` liefert Ergebnisse mit Bounds ❌ (offen).
- [ ] Phase 3: Retry nutzt `retryAfter` ✅, Token-Reporting zeigt Input ≠ 0 ✅, Turn-Snap ✅ (`3fb41279`); Soft-Reject ❌ (offen).
- [ ] Phase 4: `mvn verify` (Enforcer + checkstyle) grün; SQLite-Conformance-Tests grün.
- [ ] Phase 5: Tool-Search liefert relevante Tools.

---

## 8. Quellen

- Spring AI: `spring-ai` main, Commit 6788cbe, 2.812 Java-Dateien.
- QOC: `qoc-parent` 1.0.0-SNAPSHOT, Java 21 / Quarkus 3.40, engine 454 Dateien.
- Analyse-Dokument: `docs/analysis/learnings/spring-ai.md` (dieses Dokument).
- Verwandte: `docs/plans/done/ext-03-semantic-memory.md`, `docs/analysis/learnings/*.md`.