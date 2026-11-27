# End-to-End-Analyse: Factory-Workflow `wf_greenfield_01_14`

**Status:** Analyse (2026-11-27)
**Bezug:** `docs/factory/end-to-end-test-result.md`, `docs/factory-spec/05`–`17`,
`qoc-config/`, `workflow-runner/src/`

---

## 1. Zusammenfassung

Der Workflow `wf_greenfield_01_14` (31 Nodes, 54 Edges) wurde end-to-end getestet.
Die deterministische Infrastruktur (Intake → Scaffolding → Contracts → Gates)
funktioniert. Der **LLM-Agent** (`agent_domain_builder`) ist der Flaschenhals:
er exploriert zu viel und produziert keinen anwendbaren Diff innerhalb des
Step-Limits. Der Service wurde manuell erstellt und ist lauffähig.

**Kernproblem:** Der Agent erhält unfüllbare Platzhalter (`{{INCREMENT_ID}}`),
keine klare Inkrement-Zuweisung und keinen Zwangs-Stop nach Exploration.
Er liest pom.xml, Spec, Contracts, Source-Tree und erreicht das Step-Limit
(15–80 Turns) ohne `submit_result` aufzurufen.

---

## 2. Root-Cause-Analyse

### RC-1: Ungefüllte Platzhalter in Agent-Prompts

**Betroffen:** `agent_domain_builder`, `agent_contract_designer`,
`agent_test_writer`, `agent_quality_evaluator`, `agent_pr_documenter`

**Problem:** System-Prompts enthalten `{{INCREMENT_ID}}`, `{{TARGET_JAVA_VERSION}}`,
`{{POLICY_CONSTRAINTS}}`, etc. Diese werden von der Engine **nie** aufgelöst.
Der Agent erhält den rohen Prompt mit Platzhaltern und ist verwirrt.

**Evidenz:** `agent_domain_builder` rationale: „No increment was actually
dispatched: `{{INCREMENT_ID}}` and the approved `target_packages` were not
delivered."

**Betroffene Dateien:**
- `qoc-config/agents/agent_domain_builder.json` (systemPrompt)
- `qoc-config/agents/agent_contract_designer.json`
- `qoc-config/agents/agent_test_writer.json`
- `qoc-config/agents/agent_quality_evaluator.json`
- `qoc-config/agents/agent_pr_documenter.json`

**Maßnahme:** Entweder (a) Platzhalter durch die Engine auflösen (ContextAssembler
füllt `{{...}}` aus Node-Outputs), oder (b) Platzhalter aus Prompts entfernen
und statischen Text + Kontext-Referenz verwenden.

### RC-2: Inkrement-Kontext nicht zugestellt

**Problem:** `n_build_loop` hat `contextRefs: [n_slicer, n_contracts, n_assets,
n_increment_dispatcher]`. Der `ContextAssembler` (FOCUSED-Policy) liefert diese
Node-Outputs als XML-Blöcke. Aber der Agent extrahiert die Inkrement-ID nicht
zuverlässig aus dem Kontext.

**Ursache:** Der Agent-Prompt sagt „implement ONE isolated business increment
(`{{INCREMENT_ID}}`)". Der Platzhalter ist nie gefüllt. Der Agent weiß nicht,
welches Inkrement er implementieren soll.

**Maßnahme:** Den aktiven Inkrement-ID explizit als `task`-Parameter (nicht
nur als contextRef) an den Agenten übergeben. Der Runner baut den Task aus
`n_increment_dispatcher.output.active_increment_id`.

### RC-3: Agent exploriert zu viel (Step-Limit)

**Problem:** Trotz `EXPLORATION GUARD` im Prompt liest der Agent
pom.xml, Spec, Contracts, Source-Tree und erreicht das Step-Limit.

**Ursache:** Der Prompt sagt „Do not explore beyond the provided context", aber
der Agent ignoriert dies, weil er den Kontext als unvollständig empfindet
(Platzhalter, fehlende Inkrement-ID).

**Maßnahme:** (a) Prompt verschärfen mit konkretem Turn-Budget
(„max 5 tool calls, dann submit_result"), (b) `maxTurns` reduzieren auf 15,
(c) Explorations-Guard als hartes Limit im `ToolRuntime` durchsetzen.

### RC-4: Fehlende Dependencies im Scaffold

**Problem:** Das Scaffold-Template (`pom.xml.tmpl`) enthielt keine
JPA/PostgreSQL/Flyway/Kafka-Dependencies. Der Domain Builder kann daher keine
Persistenz- oder Messaging-Schicht implementieren.

**Ursache:** Das Template war für ein minimales Spring-Boot-Projekt gedacht.

**Status:** ✅ Template aktualisiert (JPA, PG, Flyway, Kafka hinzugefügt).
**Verbleibend:** ArchUnit-Template hat nur 1 von 8 Regeln (R6 als Custom
Condition gefixt, aber R2–R8 fehlen im Template).

### RC-5: Leere Contract-Dateien

**Problem:** `docs/contracts/transaction-boundary-plan.md` und
`payment-authorization-transaction-boundary-plan.md` waren leer (Platzhalter
„# Contract artifact").

**Ursache:** Der `node_patch_applier` (CONTRACT_BUNDLE) erstellt Platzhalter
für fehlende Dateien. Die echten Contract-Dateien wurden nicht vor dem
Workflow-Lauf befüllt.

**Maßnahme:** Contract-Dateien vor dem Workflow-Lauf befüllen (✅ manuell
umgesetzt). Langfristig: Contract-Designer-Agent füllt sie, oder der
Slicer validiert ihre Existenz.

### RC-6: Kein Recovery bei PATCH_CONFLICT

**Problem:** `n_apply_code` scheiterte mit `PATCH_CONFLICT`, aber es gab keinen
Recovery-Pfad. Der Fingerprint-Guard stoppte den Lauf.

**Status:** ✅ Edge `e10_fail` → `n_blocker_handler` umgeleitet.
**Verbleibend:** `n_blocker_handler` ist ein Agent-Node (kein echter
Recovery-Applier). Der `agent_blocker_resolver` ist vorhanden, aber der
`node_recovery_applier` ist nicht in den Workflow eingebunden.

### RC-7: Condition-Evaluation (behoben)

**Status:** ✅ Boolescher Parser (`&&`, `||`, `!`, `()`, `<`, `>`, `<=`,
`>=`), `outcome`-Alias, Bare-Identifiers, Syntax-Validierung.

**Verbleibend:** `all_increments_completed` wird im Dispatcher gesetzt, aber
nicht zuverlässig im Workflow-State propagiert.

### RC-8: Subworkflow-Ergebnis-Propagation (behoben)

**Status:** ✅ `mergeSubworkflowResult()` in `DefaultNodeDispatcher`.

**Verbleibend:** Subworkflow-End-Nodes setzen kein `outcome`/`status`, daher
fehlen diese Felder im gemergten Output.

### RC-9: Agent-Step-Limit

**Problem:** Der Agent hat ein `maxTurns`-Limit (15–80). Bei komplexen
Aufgaben reicht das nicht. Es gibt keinen Mechanismus, um den Agenten
vorzeitig zu stoppen und ein Teil-Ergebnis zu speichern.

**Maßnahme:** (a) `maxTurns` auf 30 erhöhen (✅), (b) Explorations-Guard
verschärfen (✅), (c) Zwischen-Ergebnisse als `submit_result` erzwingen,
(d) `ContextBudgetGate` für Token-Limits.

### RC-10: Build-Dependencies

**Problem:** Der Agent darf `pom.xml` nicht ändern (`MODIFY_POM_OR_GRADLE`
ist verboten). Fehlende Dependencies blockieren die gesamte Implementierung.

**Maßnahme:** (a) Scaffold-Template um alle nötigen Dependencies erweitern
(✅), (b) `agent_blocker_resolver` für `MISSING_DEPENDENCY`-Klassifikation
(✅), (c) HITL für Dependency-Freigabe.

---

## 3. Verbesserungskategorien

### A. Prompt Engineering (höchste Priorität)

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| A1 | `{{...}}`-Platzhalter durch Engine auflösen (ContextAssembler füllt aus Node-Outputs) | `ContextAssembler.java` | 2–3 Tage |
| A2 | Agent-Prompt: Inkrement-ID als expliziter Task-Parameter (nicht nur contextRef) | `DefaultNodeDispatcher.java` | 1 Tag |
| A3 | Agent-Prompt: „max 5 Tool-Calls, dann submit_result" als harte Regel | `agent_domain_builder.json` | 1 Tag |
| A4 | Explorations-Guard als hartes Limit im `ToolRuntime` (max N Tool-Calls pro Agent) | `ToolRuntime.java` | 2–3 Tage |
| A5 | `{{INCREMENT_ID}}` durch statischen Text + Kontext-Referenz ersetzen | `agent_*.json` | 1 Tag |

### B. Kontext-Zustellung

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| B1 | `n_increment_dispatcher`-Output als Task-Parameter an `n_build_loop` | `WorkflowStepProviderImpl.java` | 1 Tag |
| B2 | `contextRefs` → `contextInclude` automatisch setzen (FOCUSED-Policy) | `ContextAssembler.java` | 1 Tag |
| B3 | Artefakt-Referenzen (`artifact:`) für große Outputs | `ContextRefResolver.java` | 1 Tag |

### C. Scaffold-Template

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| C1 | ArchUnit-Template: alle 8 Regeln (✅ 8, aber R6 als Custom Condition) | `ArchitectureTest.java.tmpl` | 1 Tag |
| C2 | Domain-Package-Struktur im Template (domain/, application/, persistence/, api/) | `Scaffolder.java` / Templates | 2–3 Tage |
| C3 | `application.properties`-Template (DB, Flyway, Kafka) | `application.properties.tmpl` | 1 Tag |

### D. Agent-Step-Management

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| D1 | Zwischen-Ergebnisse als `submit_result` erzwingen (bei Step-Limit) | `Step.java` / `QocEngine` | 2–3 Tage |
| D2 | `ContextBudgetGate` für Token-Limits pro Agent | `ContextBudgetGate.java` | 1 Tag |
| D3 | `maxTurns` dynamisch (basierend auf Kontextgröße) | `AgentConfig` | 1 Tag |

### E. Dependency-Management

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| E1 | Scaffold-Template um alle nötigen Dependencies (✅ JPA/PG/Flyway/Kafka) | `pom.xml.tmpl` | ✅ erledigt |
| E2 | `agent_blocker_resolver` für `MISSING_DEPENDENCY`-Klassifikation (✅) | `agent_blocker_resolver.json` | ✅ erledigt |
| E3 | HITL für Dependency-Freigabe | `wf_greenfield_01_14.json` | 1 Tag |

### F. Contract-Pipeline

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| F1 | Contract-Dateien vor Workflow-Lauf befüllen (✅ manuell) | Workspace | ✅ |
| F2 | Contract-Designer-Agent füllt Contract-Dateien automatisch | `agent_contract_designer` | 1–2 Tage |
| F3 | Slicer validiert Existenz der Contract-Dateien | `SpecCompletenessAndSlicer` | 1 Tag |

### G. Recovery

| # | Maßnahme | Datei | Aufwand |
|---|---|---|---|
| G1 | `node_recovery_applier` in Combined-Workflow einbauen | `wf_greenfield_01_14.json` | 1 Tag |
| G2 | `e10_fail` → `n_blocker_handler` (✅) | `wf_greenfield_01_14.json` | ✅ erledigt |
| G3 | Subworkflow `sub_blocker_and_error_recovery` testen | `SubBlockerRecoveryValidationTest` | ✅ (validiert) |

---

## 4. Empfohlene Reihenfolge (kritischer Pfad)

```
A1 (Platzhalter auflösen) ──► A2 (Inkrement als Task) ──► B1 (Kontext-Zustellung)
                                                              │
                                                              ▼
                                                        A3 (Prompt verschärfen)
                                                              │
                                                              ▼
                                                        C2 (Domain-Package-Struktur)
                                                              │
                                                              ▼
                                                        D1 (Zwischen-Ergebnisse erzwingen)
                                                              │
                                                              ▼
                                                        F2 (Contracts automatisch füllen)
                                                              │
                                                              ▼
                                                        G1 (Recovery einbauen)
                                                              │
                                                              ▼
                                                        Tests + Re-Run
```

**A1 + A2 sind Voraussetzung für alles andere.** Ohne sie erhält der Agent
keinen klaren Auftrag und kann keinen Diff produzieren.

## 5. Aufwand (Schätzung)

| Kategorie | Aufwand |
|---|---|
| A. Prompt Engineering | 5–8 Tage |
| B. Kontext-Zustellung | 3 Tage |
| C. Scaffold-Template | 3–4 Tage |
| D. Agent-Step-Management | 4–5 Tage |
| E. Dependency-Management | ✅ erledigt |
| F. Contract-Pipeline | 2–3 Tage |
| G. Recovery | ✅ teilweise |
| **Summe** | **~17–23 Tage** |

## 6. Kurzfristige Maßnahmen (1–2 Tage)

Für einen schnellen Erfolg (laufähiger Service aus dem Workflow):

1. **Agent-Prompt minimal fixen:** `{{INCREMENT_ID}}` durch „Implement INC-01
   (domain layer: PaymentAuthorization, Money, AuthorizationStatus, ports)"
   ersetzen. Keine Exploration, sofort Diff.
2. **maxTurns auf 10** reduzieren (zwingt zum schnellen Ergebnis).
3. **Task-Parameter:** den aktiven Inkrement-ID als `task` in den Prompt
   einbetten (nicht nur als contextRef).
4. **Contract-Dateien** sind bereits befüllt.

Mit diesen 3 Maßnahmen sollte der Agent einen Diff für INC-01 (Domain-Layer)
produzieren, der vom Patch-Applier angewendet werden kann.

## 7. Referenzen

| Dokument | Inhalt |
|---|---|
| `docs/factory/end-to-end-test-result.md` | Testbericht + manuell erstellter Service |
| `docs/factory-spec/06-agent-definitions.md` | Agent-JSON, Rollen, Tools |
| `docs/factory-spec/07-handoff-formats.md` | Envelope + Handoff-Schemas |
| `docs/factory-spec/12-execution-flow.md` | 22 Schritte, Bedingungs-Semantik |
| `docs/factory-spec/14-context-execution-policy.md` | ContextAssembler, ExecutionPolicy |
| `docs/factory-spec/16-blocker-recovery.md` | Blocker-Analyse + Recovery-Plan |
| `docs/factory-spec/17-test-infrastructure.md` | Test-Strategie |
| `docs/factory/systemweites_fehlerhandling_blocker_recovery.md` | Architektur-Entwurf |
| `docs/engineering/Unified-Storage.md` | Speicher-Konfiguration |
