# Plan: Core-Runtime-Extraktion und Engine-Aufteilung

> **Status:** Entwurf (2026-12-10)
> **Goal:** Den Multi-Step-Drain-Loop in den Engine-Kern portieren (Teil A) und
> danach die Quarkus-`Engine`-God-Class entlang der extrahierten Nahtstellen
> aufteilen (Teil B).
> **Basis:** [`../../architecture/core.md`](../../architecture/core.md) §7/§9,
> [`../../spec/session-engine/12-execution-model.md`](../../spec/session-engine/12-execution-model.md),
> [`../../spec/session-engine/04-algorithms.md`](../../spec/session-engine/04-algorithms.md),
> [`../../spec/session-engine/07-invariants.md`](../../spec/session-engine/07-invariants.md),
> [`../../spec/module-plan.md`](../../spec/module-plan.md)
> **Reihenfolge:** Teil A zuerst. Teil B setzt voraus, dass der Prompt-Loop aus
> der Skin verschwunden ist; sonst werden nur Methoden hin- und hergeschoben.

---

## 0. Ausgangslage (belegt)

| Befund | Beleg |
|---|---|
| Drain-Loop fehlt im Kern | `ExecutionRunner` ist nur ein Interface (`engine/.../runtime/execution/ExecutionRunner.java`); `Coordinator` wird produktiv nicht genutzt |
| Prompt-Loop lebt in der Skin | `quarkus/.../http/Engine.java`, `runPrompt`-Überladungen ab Z. 2247, der große Block Z. 2306–2729 |
| God Class | `Engine.java` 3.968 Zeilen; `QocEngine.java` 2.093; `DefaultNodeDispatcher.java` 2.054 |
| TurnPolicy unbenutzt | `docs/architecture/core.md` §7.1 |
| Kernsemantik nur über HTTP getestet | `docs/architecture/core.md` §7.2 |

Zielbild nach Teil A:

```
quarkus (HTTP-Ressourcen, CDI, Security)  ──►  Admission / Coordinator / ExecutionRunner (engine.runtime.execution)
                                                      │
                                                      ├── Step
                                                      ├── Delivery / Revert
                                                      ├── Compaction
                                                      └── TurnPersistence
```

---

## Teil A – Drain-Loop in den Kern

### A0. Baseline und Invarianten-Matrix

**Ziel:** Den heutigen Ist-Zustand des Loops konservieren, bevor Code bewegt wird.

**Schritte:**
1. Für jede Invariante aus `docs/spec/session-engine/07-invariants.md`
   (X-1…X-8, G-01…G-08) den heute abdeckenden Test notieren. Lücken explizit
   als Lücke markieren.
2. Den Verhaltensteil von `Engine.runPrompt` kartieren: Retry/Triage,
   Compaction, Pause (Approval/Question), Persistenz, Doorbell, Step-Budget,
   Interrupt, `directExecutions`/Claim.
3. Baseline-Läufe festhalten: `mvn -pl engine test`, betroffene Quarkus-Tests
   (`EngineHttpTest`, `QuestionResumeE2ETest`, Chat-/HITL-Tests) und
   `./run/ci.sh`.

**Ergebnis:** `docs/plans/next/…` bleibt der Plan; die Matrix wird in Teil A0
als Abschnitt in diesem Dokument oder als Test-Kommentar gepflegt. Keine
Codeänderung.

**Exit:** Matrix vollständig, Baseline grün oder Abweichung dokumentiert.

### A1. `ExecutionRunner` implementieren

**Ziel:** `run(session, execution, scope)` im Kern implementieren, ohne
Quarkus-Abhängigkeit.

**Schritte:**
1. Neue Implementierung in `engine/.../runtime/execution/` (z. B.
   `DrainRunner`), aufgebaut aus den vorhandenen Bausteinen `Step`,
   `Delivery`, `Revert`, `CompactionService`, `SessionService`,
   `TurnPersistence`.
2. `reachBoundary` umsetzen:
   - Control-Elemente (Compaction/Move) haben Vorrang,
   - Delivery: Steers sofort, Queue nur an ruhiger Grenze,
   - Abort, wenn nichts mehr anliegt (`Done`),
   - Step-Reset bei neuem Input.
3. Stop/Doorbell/Interrupt aus `SessionExecution` an jeder Schleifengrenze
   beobachten (X-6, G-08).
4. Fehlerklassifikation: `NeedsCompaction`, `Failed`, `Paused` als typisierte
   `StepResult`-Pfade erhalten; keine String-Klassifikation neu einführen
   (`QocEngine.classifyFailureKind` bleibt die Quelle).
5. Persistenz über `TurnPersistence` (inkl. `AtomicProjectionJournal`, wenn
   vorhanden), kein direkter Store-Zugriff im Runner.

**Tests:** Modultests mit In-Memory-Ports/Fakes nach `module-plan.md` §7
(kein Mocking-Framework), plus die Invarianten-Tests aus A0. Kein Quarkus im
Testpfad.

**Exit:** Runner-Tests grün; `engine`-ArchUnit grün; kein Import aus
`runtime.execution` nach `adapter.*` oder Quarkus.

### A2. Coordinator produktiv schalten

**Ziel:** `Engine.prompt` ruft nicht mehr den eigenen Loop, sondern
`Admission` + `Coordinator.wake`.

**Schritte:**
1. `SessionWake`-Port mit dem `Coordinator` verbinden.
2. Die synchrone HTTP-Semantik erhalten: `PromptResult` bleibt das Ergebnis;
   dafür einen Completion-Handle/Outcome pro Execution einführen, auf den der
   HTTP-Aufrufer wartet (Interrupt/Timeout sauber abbilden). Entscheidung
   dokumentieren, nicht implizit im Code verstecken.
3. Den direkten Workflow-Pfad (`QocEngine.runPrompt(existingSession, …)` mit
   eigenem Claim) weiter unterstützen; `isActive`/`directExecutions` bleiben
   korrekt (siehe `.ai/ARCHITECTURE.md`, 2026-12-03).
4. Doppelausführung ausschließen: Doorbell koalesziert, Claim bleibt die
   einzige Ausführungsgenehmigung.

**Tests:** Chat- und Resume-E2E, HITL-Pause/Resume, Workflow-Run, Interrupt,
zwei parallele Prompts auf derselben Session.

**Exit:** Keine Verhaltensänderung in den HTTP-Tests; `Executor`-Loop in
`Engine` ersetzt; Claim-/Doorbell-Tests grün.

### A3. `TurnPolicy` aktivieren

**Ziel:** Step-/Tool-/Token-/Wall-Time-Budgets zentral im Kern statt als
Ad-hoc-Zähler in der Skin.

**Schritte:**
1. Bestehende Budget-Grenzen in der Skin inventarisieren (maxSteps, Tool-Calls,
   Token, Wandzeit, Circuit Breaker).
2. `TurnPolicy` im Runner auswerten; Überschreitung liefert ein typisiertes
   Ergebnis, keinen stillen Abbruch.
3. Konfigurationspfade unverändert halten (Quarkus-Config → Kern-Parameter).

**Exit:** Budget-Tests; bestehende Limits verhalten sich identisch.

### A4. Restliche Turn-Persistenz in den Kern ziehen

**Ziel:** Assistant-/User-/Synthetic-Projektionen und Terminal-Events werden
vom Runner veröffentlicht, nicht vom HTTP-Handler.

**Schritte:**
1. Verbleibende Persistenzaufrufe aus `Engine` in `TurnPersistence` bzw. den
   Runner verschieben.
2. Startup-Outbox-Recovery und Projektions-Verify unverändert lassen; sie sind
   die operative Absicherung, nicht Teil des Loops.
3. `EventBus`/Journal-Reihenfolge prüfen (G-03/G-04).

**Exit:** Projektions-Verify-Tests grün; atomarer und best-effort Pfad gedeckt.

### A5. Rückbau in der Skin

**Ziel:** Den alten Loop löschen, nicht hinter Flag lassen.

**Schritte:**
1. Toten Code in `Engine` entfernen (Step-Schleife, Retry-Sonderpfade, die der
   Runner übernimmt).
2. `QocEngine`-Methoden prüfen, die nur noch der Skin-Loop nutzte
   (`setWorkflowNodeMaxRepetitions` o. ä. nicht blind löschen, sie können vom
   Workflow-Pfad genutzt werden).
3. `docs/architecture/core.md` §7/§9 auf den neuen Stand bringen.

**Exit:** `./run/ci.sh` grün; `Engine` deutlich kleiner; kein ungenutzter
Loop-Rest.

---

## Teil B – `Engine.java` aufteilen

### Leitplanken

- Reine Strukturänderung: **keine** Semantikänderung.
- `Engine` bleibt vorerst die CDI-Fassade (es wird überall injiziert); die
  neuen Klassen sind `@ApplicationScoped`-Beans im `quarkus`-Modul.
- Jeder Schritt endet grün (`mvn -pl quarkus test` plus betroffene Tests) und
  umfasst höchstens ~15 Dateien / ~800 Zeilen Änderung.
- Keine Paketumbenennung in diesem Plan (separates Vorhaben).

### B0. Ist-Aufnahme der Verantwortlichkeiten

Aus der Methodenliste von `Engine.java` (grep, 120+ Treffer):

| Gruppe | Beispielmethoden |
|---|---|
| Session-Lifecycle | `createSession`, `deleteSession`, `fork`, `renameSession`, `moveSession`, `switchAgent`, `tree`, `todos`, `messages`, `events` |
| Prompt-Ausführung | `prompt`, `runPrompt`, `resume`, `command`, `compact`, `contextTokens`, `generateTitle`, `interrupt`, `isRunning` |
| HITL/Permissions | `pendingPermissions*`, `replyPermission`, `resolvePermission`, `pendingQuestion`, `replyQuestion`, `purge*` |
| Subagent/Hintergrund | `runSubagent`, `accumulateSubagentUsage`, `tasks`, `cancelTask`, `processes`, `killProcess` |
| Agent/Skill/MCP-Katalog | `agents`, `agentContent`, `hasAgent`, `skills`, `mcp*`, `availableTools`, `a2aToolNames` |
| Projektion/Audit | `audit`, `rebuildConversationProjection`, `verifyConversationProjection`, `scanProjectionDrift` |
| Wiring/Reload | `reloadConfig`, `reloadWorkspace`, `buildWorkspaceRuntime`, `buildExtensionPorts`, `createMemoryStore`, `createProvenanceStore`, `startProjectionMonitor`, `startMemoryMaintenance` |

**Exit:** Tabelle mit Zielklasse pro Gruppe und Basiszahl der Zeilen/Methoden.

### B1. HITL-/Permission-Service

**Ziel:** `HitlService` (`quarkus/.../http/hitl/`) kapselt offene
Approvals/Fragen, Reply und Purge.

**Schritte:** Methoden verschieben, `Engine` delegiert; `SessionResource` und
`HitlResource` auf den Service umstellen; Tests verschieben, nicht duplizieren.

**Exit:** HITL- und Approval-Tests grün; `Engine` delegiert nur noch.

### B2. Session-Lifecycle-Service

**Ziel:** `SessionLifecycleService` für Anlegen, Löschen, Fork, Rename, Move,
Agent-Wechsel und Lesezugriffe.

**Randbedingung:** Ownership-/Principal-Prüfungen bleiben an der HTTP-Grenze
(`SessionAccessGuard`), nicht im Service verstecken.

**Exit:** `SessionResource`- und Ownership-Tests grün.

### B3. Agent-, Skill- und MCP-Katalog-Service

**Ziel:** `AgentCatalogService` + `McpService` für Katalog, Transient-Agenten,
Skills und MCP-Status/-Auth.

**Exit:** `AgentConfigRoundTripTest`, MCP-Tests, `UiConfigResourceTest` grün.

### B4. Subagent-/Hintergrund-Service

**Ziel:** `SubagentOrchestrator` für `runSubagent`, Usage-Akkumulation,
Hintergrund-Tasks und Prozesse.

**Randbedingung:** Parallel-Batch-Semantik und der Parent-Token-Lock bleiben
unverändert (`docs/architecture` „Parallel Subagent Batches").

**Exit:** Subagent- und Background-Tests grün.

### B5. Prompt-Service (Rest)

**Ziel:** Nach Teil A bleibt ein dünner `PromptService` für die HTTP-Fassade
(`prompt`, `resume`, `command`, `compact`, `interrupt`).

**Exit:** `Engine` ist im Wesentlichen Wiring + Delegation.

### B6. Fassade abschließend verkleinern

1. Delegationsmethoden entfernen, Aufrufer direkt umstellen (kein
   Parallel-API dauerhaft).
2. `Engine` auf Wiring, `@PostConstruct`/`@PreDestroy`, Reload beschränken.
3. `docs/architecture` und `.ai/FACTS.md` aktualisieren.

**Exit:** `Engine.java` unter ~1.000 Zeilen (Richtwert, kein hartes Gate);
`./run/ci.sh` grün; keine Verhaltensänderung.

---

## Tests und Gates

| Ebene | Kommando |
|---|---|
| Kern-Modultests | `mvn -pl engine test` |
| Host-Tests | `mvn -pl quarkus test` |
| Team/Addons (betroffen) | `mvn -Pteam,addons-full verify` |
| Gesamtgate | `./run/ci.sh` |
| Docs | `node docs/tools/check-docs.mjs` |

Jeder Meilenstein (A0–A5, B0–B6) endet grün. Kein Commit ohne
JaCoCo ≥ 0.80 und grünes `mvn verify`.

## Risiken und Gegenmaßnahmen

| Risiko | Gegenmaßnahme |
|---|---|
| Synchrones HTTP-Verhalten ändert sich durch den Coordinator | A2: Completion-Handle, Interrupt-/Timeout-Tests vor dem Umbau |
| Zwei Ausführungspfade (Coordinator + direkter Workflow-Pfad) driften | `isActive` deckt beide; Test mit parallelem Prompt und Workflow-Run |
| Persistenz wandert, aber Projektion und Journal entkoppeln | `TurnPersistence` als einziger Schreibpfad, Projektions-Verify-Tests |
| CDI-Reihenfolge beim Aufteilen (`@PostConstruct`) | Ein Bean nach dem anderen, Reload-/Startup-Tests |
| „Aufteilen" erzeugt nur Delegationshülle | B6 erzwingt das Entfernen der Delegation; Richtwert Zeilen |
| Coverage fällt in neuen kleinen Klassen | Tests verschieben (nicht löschen), Floor 0.80 bleibt |

## Nicht Teil dieses Plans

- Paketumbenennung `de.augmentia.oc.engine.http` → `de.augmentia.qoc.*`.
- Frontend-Bundle-Splitting (`EditorPage`/`ChatPage`).
- Echter Maven-Modulschnitt für den engine-only-Build.
- Konfigurations-Audit (tote Policy-Keys, `BuildToolDetector`).

Diese Punkte bleiben eigenständige Vorhaben und werden nach Teil A neu
bewertet.

## Tracking

| Schritt | Status | Datum |
|---|---|---|
| A0 Baseline | offen | |
| A1 DrainRunner | offen | |
| A2 Coordinator produktiv | offen | |
| A3 TurnPolicy | offen | |
| A4 Turn-Persistenz | offen | |
| A5 Skin-Rückbau | offen | |
| B0 Ist-Aufnahme | offen | |
| B1 HitlService | offen | |
| B2 SessionLifecycleService | offen | |
| B3 AgentCatalog/Mcp | offen | |
| B4 SubagentOrchestrator | offen | |
| B5 PromptService | offen | |
| B6 Fassade | offen | |
