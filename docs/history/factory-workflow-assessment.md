# Factory-Workflow — Kritische Analyse und Bewertung

**Datum:** 2026-12-01  
**Scope:** `qoc-config/` (Workflows, Subworkflows, Agents, Policies, Registries)  
**Bewerteter Stand:** nach Plan-7-Implementierung (P0–P7.8), `qoc-config` Commit `c8ab0c6`

---

## 1. Executive Summary

Der Factory-Workflow-Stack (Greenfield, Migration, Brownfield-Extension plus Subworkflows) ist ein **ambitioniertes, agentengetriebenes Orchestrierungs-Experiment** mit einem guten architektonischen Ansatz: deterministische Transformationen (Scaffolding, Patching, Gates) werden von agentischem Judgment (Contracts, Build-Loop, Blocker-Resolution, PR-Dokumentation) getrennt, HITL-Gates schützen kritische Entscheidungen, und ein 6-Stufen-Verification-Cascade sichert Qualität.

**Dennoch ist der Stack nicht produktionsreif.** Die Lücke zwischen „strukturell grün" (347 Konnektivitäts-Tests) und „semantisch korrekt" ist groß. Die Routing-Logik beruht auf **impliziten Zustandskonventionen** und **load-bearing Edge-Reihenfolge**, die Agents setzen müssen, ohne dass ein Vertrag sie erzwingt. Registry, Duplikate und Backups erzeugen Inkonsistenzen. Fehlerpfade sind punktuell vorhanden, aber nicht durchgängig.

**Verdict: Für interne Experimente/Prototypen geeignet; für autonomen Factory-Einsatz fehlen Verträge, Fehlerpfade und Nachvollziehbarkeit.**

---

## 2. Was bewertet wurde

### 2.1 Artefakte

| Artefakt | Datei(en) | Größe |
|---|---|---|
| Main Workflows | `workflows/wf_greenfield.json`, `wf_migration.json`, `wf_brownfield_extension.json` | 18–23 KB |
| Subworkflows | `sub_test_authoring.json`, `sub_verification_cascade.json`, `sub_blocker_and_error_recovery.json`, `sub_contract_and_risk_gate.json`, `sub_delivery_and_audit.json`, `sub_increment_build_loop.json`, `sub_intake_and_context.json` | 2–3 KB |
| Weitere Workflows | `wf_spec_authoring.json`, `wf_system_orchestration.json`, `wf_all_tools.json`, `wf_hallos_20s.json`, `wf_memory_demo.json`, `wf_greenfield_modular.json`, `wf_idea_loop.json` | 1.5–4.9 KB |
| Duplikat/Backup | `wf_greenfield_01_14.json` (Root), `wf_brownfield_extension_backup.json`, `wf_migration_backup.json` | 8–24 KB |
| Agents | `agents/agent_*.json` (23 Profile) | 1.3–7 KB |
| Policies | `policies/factory-policy.yaml`, `execution_policy.yaml`, `error_catalog.yaml` | 0.9–2.4 KB |
| Registries | `node_registry.yaml`, `workflow_registry.yaml`, `agent_registry.yaml`, `artifact_registry.yaml`, `tool_registry.yaml` | 1.2–11.2 KB |

### 2.2 Tooling / Guards

- `AllWorkflowsStructuralValidationTest` (workflow-runner) — 1 Test-Methode, validiert alle Workflows im `qoc-config/workflows/`-Verzeichnis (347 interne Assertions).
- `GraphCompiler.validate()` + `GraphSemanticsValidator` (L1–L7) — Reachability, Dead Ends, Fallback-Hazard, Decision-Branch-Edges, Loop-Constraints, Refs.
- `ConditionEvaluator` — rekursiv-deszendenter Parser (`==`, `!=`, `&&`, `||`, `!`, Klammern, Legacy-String-Operatoren).

---

## 3. Architekturübersicht

### 3.1 Greenfield-Flow (vereinfacht)

```mermaid
flowchart TD
    S[start] --> I[n_intake: Policy Intake]
    I -->|VALID| SL[n_slicer: Spec Completeness]
    I -->|REJECTED_POLICY| EPR[end_policy_rejected]
    I -->|MISSING_INPUT| EAI[end_awaiting_input]
    SL -->|SPEC_COMPLETE| AM[n_agents_md: Project Context Writer]
    SL -->|SPEC_INCOMPLETE| EAI
    AM --> AS[n_assets: Shared Asset Discovery]
    AS --> SC[n_scaffold: Scaffolder]
    SC --> RW[n_rewrite: OpenRewrite]
    RW --> SN[n_snapshot: Test Integrity]
    SN --> CT[n_contracts: Agent]
    CT --> DCR{decision_contract_risk}
    DCR -->|CONTRACT_DEFINED && !HIGH_RISK| AC[n_apply_contracts: Patch]
    DCR -->|HIGH_RISK| HC[n_hitl_contracts: HITL]
    HC -->|APPROVED| AC
    HC -->|REJECTED| EPR
    AC --> CW[n_context_writer: Patch]
    CW --> CV[n_contract_validate: Contract Validator]
    CV -->|VALID| ID[n_increment_dispatcher]
    CV -->|INVALID && retries<2| CT
    CV -->|INVALID && retries>=2| ENR[end_non_retryable]
    ID -->|DISPATCHED| BL[n_build_loop: Agent]
    ID -->|ALL_COMPLETED| NV[n_verify: Subworkflow]
    BL -->|PATCH_READY| AP[n_apply_code: Patch]
    BL -->|BLOCKED| BH[n_blocker_handler: Agent]
    AP -->|PATCH_APPLIED| T[n_tests: Subworkflow]
    AP -->|PATCH_CONFLICT| BH
    AP -->|default| ENR
    T -->|FAIL| ENR
    T --> FP[n_fast_probe: Gate]
    FP -->|!=PASS| BL
    FP -->|PASS && !all_done| ID
    FP -->|PASS && all_done| NV
    NV --> DV{decision_verification}
    DV -->|PASS| RK[n_risk: Risk Classifier]
    DV -->|FAIL_RECOVERABLE recoverable| T
    DV -->|FAIL_RECOVERABLE other| BL
    DV -->|FAIL_RECOVERABLE exhausted| DE{decision_escalation}
    DV -->|None/fallback| ENR
    DE -->|budget_ok && fp<2| BL
    DE -->|!budget_ok && fp>=2| HE[n_hitl_escalation: HITL]
    HE -->|APPROVED| BL
    HE -->|REJECTED| EPR
    DE -->|default| ENR
    BH -->|RESCOPED| ID
    BH -->|REPAIR| BL
    BH -->|NEEDS_HUMAN| HE
    BH -->|UNRECOVERABLE| ENR
    RK -->|CLASSIFIED && !hitl| PD[n_pr_doc: Agent]
    RK -->|CLASSIFIED && hitl| HP[n_hitl_pr: HITL]
    HP -->|APPROVED| PD
    HP -->|REJECTED| EPR
    PD --> NA[n_audit: Audit+PR]
    NA --> NT[n_telemetry: Telemetry]
    NT --> ESC[end_success_with_changes]
```

### 3.2 Verwendete Subworkflows

| Subworkflow | Nodes | Zweck |
|---|---|---|
| `sub_test_authoring` | 7 | Coverage-Baseline → Test-Generierung → Compile-Check → Quality-Guard |
| `sub_verification_cascade` | 9 | 6-Stufen-Gate-Kaskade (Test-Integrity, Compile, Persistence, Contract, Arch, Security) |
| `sub_blocker_and_error_recovery` | 7 | Blocker-Resolver → Recovery-Applier → Routing (Rescoped/Needs-Human/Unrecoverable) |

---

## 4. Stärken (detailliert)

### 4.1 End-to-End-Abdeckung

Der Greenfield-Workflow deckt den gesamten Lebenszyklus ab: Policy-Intake, Spec-Vollständigkeit, AGENTS.md-Generierung, Shared-Asset-Discovery, Scaffolding, OpenRewrite-Transformationen, Test-Integrity-Snapshot, Contract-Design (agentisch), Contract-Validation, inkrementeller Build-Loop mit Fast-Probe, 6-Stufen-Verification, Risk-Classification, HITL-Gates, PR-Dokumentation, Audit, Telemetry. Das ist für einen deklarativen JSON-Workflow bemerkenswert vollständig.

### 4.2 HITL-Gates an den richtigen Stellen

- `n_hitl_contracts` — bei High-Risk-Contract-Änderungen (vor Patch-Applikation).
- `n_hitl_pr` — bei Risk-Classification `hitl_required` (vor PR-Erstellung).
- `n_hitl_escalation` — bei Budget-Exhaustion oder Ping-Pong (vor weiterem Retry).

Das Prinzip „automatisch solange möglich, HITL nur bei Eskalation" ist konsistent umgesetzt.

### 4.3 Recovery-Design

`n_blocker_handler` (Agent) liefert vier Outcomes:
- `RESCOPED` → zurück zum Increment-Dispatcher (Scope reduziert)
- `REPAIR` → zurück zum Build-Loop
- `NEEDS_HUMAN` → HITL-Eskalation
- `UNRECOVERABLE` → harter Abbruch

Separater Subworkflow `sub_blocker_and_error_recovery` mit Recovery-Applier. Das ist ein durchdachtes Fehlerbehandlungsmodell.

### 4.4 Retry-Budgets und Ping-Pong-Erkennung

`decision_verification` prüft:
- `budget_ok` (Wall-Clock, Iterationen, Tokens, Kosten, Tool-Calls, Subagents)
- `fingerprint_count < 2` (keine identischen Fehler in Folge)
- `!ping_pong` (kein Agent-Ping-Pong)

Bei Erschöpfung → `decision_escalation` → HITL oder Abbruch. Das verhindert endlose Retry-Loops.

### 4.5 Deterministisch vs. agentisch

Klare Trennung:
- **Deterministisch:** Scaffolding, OpenRewrite, Patch-Applier, Contract-Validator, Gates, Risk-Classifier, Audit, Telemetry.
- **Agentisch:** Contract-Designer, Build-Loop (Patch-Generierung), Blocker-Handler, PR-Dokumentation.

Das ist architektonisch sauber und nutzt die Stärken beider Ansätze.

### 4.6 Context-Writing

`n_agents_md` (Project Context Writer) generiert AGENTS.md aus Spec + Job-Descriptor. `n_context_writer` (Patch-Applier) schreibt den Kontext in den Workspace. Das integriert die Spec als lebendes Artefakt in den Flow.

### 4.7 Strukturelle Guards

`AllWorkflowsStructuralValidationTest` prüft:
- Reachability von `start`
- Erreichbarkeit eines `end` von jedem Node
- Dead Ends (nicht-End ohne Outgoing)
- Fallback-Hazard (bedingte Kante vor unbedingter Default)
- Single-Conditional-Edge (nie evaluiert)
- Decision-Branch-Edges (müssen existieren)
- Loop-Constraints (maxIterations, start/out-Handles)

Das ist ein solides Sicherheitsnetz gegen strukturelle Fehler.

---

## 5. Kritische Schwächen (detailliert)

### 5.1 Fragile, implizite Zustandskonventionen

**Problem:** Die Routing-Logik beruht auf State-Keys, die Agents setzen müssen, ohne dass ein Vertrag (Schema/Output-Contract) sie erzwingt.

**Belege:**

| State-Key | Gesetzt von | Gelesen in | Risiko |
|---|---|---|---|
| `n_contracts.output.outcome` | Agent `n_contracts` | `decision_contract_risk` | Wenn Agent `outcome` nicht setzt → `"null"` → alle Bedingungen false → Fallback |
| `n_contracts.output.risk_tier` | Agent `n_contracts` | `decision_contract_risk` | Wenn leer → `"null" != 'HIGH_RISK'` → true → apply_contracts (High-Risk-Bypass!) |
| `n_verify.output.gate_status` | Subworkflow `n_verify` | `decision_verification` | Wenn leer → Fallback → `end_non_retryable` |
| `n_verify.output.failed_stage` | Subworkflow `n_verify` | `decision_verification` | Wenn leer → keine Retry-Routing |
| `n_verify.output.budget_ok` | Subworkflow `n_verify` | `decision_verification` | Wenn leer → kein Budget-Check |
| `n_verify.output.fingerprint_count` | Subworkflow `n_verify` | `decision_verification` | Wenn leer → kein Ping-Pong-Schutz |
| `n_verify.output.ping_pong` | Subworkflow `n_verify` | `decision_verification` | Wenn leer → kein Ping-Pong-Schutz |
| `n_blocker_handler.output.outcome` | Agent `n_blocker_handler` | `n_blocker_handler` Edges | Wenn leer → Fallback → `n_increment_dispatcher` (RESCOPED) |
| `all_increments_completed` | Agent `n_build_loop`? | `n_fast_probe` Edge | Wenn leer → `!all_increments_completed` → true → n_increment_dispatcher (Endlosschleife?) |
| `contract_retries` | Agent `n_contracts`? | `n_contract_validate` Edges | Wenn leer → `contract_retries < 2` → true → Retry (Endlosschleife?) |
| `hitl_required` | Agent `n_risk` | `n_risk` Edges | Wenn leer → `!hitl_required` → true → auto-merge (HITL-Bypass!) |

**Kritisch:** Die Agents haben `responseSchema`, aber die Workflows prüfen nicht, ob das Schema die routing-relevanten Felder enthält. Es gibt keine `outputContract`-Validierung im Graph. Ein Agent, der ein Feld vergisst, routet lautlos falsch.

**Beispiel — High-Risk-Bypass:** Wenn `n_contracts` (Agent) `risk_tier` nicht setzt, dann `"null" != 'HIGH_RISK'` → wahr → `n_apply_contracts` wird ausgeführt, obwohl die Änderung High-Risk sein könnte. Das ist ein **Sicherheitsproblem**.

### 5.2 Edge-Reihenfolge ist load-bearing

`getNextNodeId` evaluiert Kanten in Listenreihenfolge und fällt auf `outgoing.get(0)` zurück. Korrekte Route hängt von der JSON-Reihenfolge ab.

**Beispiel — Greenfield `decision_verification`:**

```json
"edges": [
  { "source": "decision_verification", "target": "end_non_retryable", "condition": "None" },
  { "source": "decision_verification", "target": "n_risk", "condition": "n_verify.output.gate_status == 'PASS'" },
  { "source": "decision_verification", "target": "n_tests", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && (...)" },
  { "source": "decision_verification", "target": "n_build_loop", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && !(...)" },
  { "source": "decision_verification", "target": "decision_escalation", "condition": "n_verify.output.gate_status == 'FAIL_RECOVERABLE' && (...)" }
]
```

- `"None"` ist keine gültige Bedingung → ConditionEvaluator gibt `false` zurück.
- Bei `gate_status == 'FAIL_HARD'` (nicht PASS, nicht FAIL_RECOVERABLE): alle Bedingungen false → Fallback = `outgoing.get(0)` = `end_non_retryable`.
- **Zufällige Korrektheit durch Fallback**, nicht durch explizite Logik.
- Wenn jemand die Kantenreihenfolge ändert (z. B. beim Refactoring), bricht das Routing lautlos.

**Weitere Beispiele:**
- Brownfield `risk_classification`: unbedingte Kante `-> implementation_retry_loop` zuerst, dann bedingte. Funktioniert nur wegen der Reihenfolge.
- Migration `compile_check`: unbedingte `-> step_4_pattern_triage` zuerst, dann `-> step_6_full_verification` (cond PASS). Auf PASS überspringt es Pattern-Triage — gewollt, aber implizit.

**L4-Prüfung** warnt nur bei „bedingte Kante vor unbedingter Default". Sie erkennt nicht, dass der Fallback selbst ein impliziter Default ist.

### 5.3 Tote/implizite Branches

- `decision_verification` hat einen Branch mit Condition `"None"` — nie matchend, aber als Branch deklariert. Im UI/Editor sieht das aus wie ein valider Pfad.
- `decision_contract_risk` in greenfield: `n_contracts.output.risk_tier != 'HIGH_RISK'` — aber was, wenn `risk_tier` null/leer ist? Dann `"null" != 'HIGH_RISK'` → true → apply_contracts (High-Risk-Bypass).
- Brownfield `quality_result -> step_6_full_verification` (unbedingt) und `-> implementation_retry_loop` (cond NEEDS_REFACTORING). Wenn `quality_status` weder noch → full_verification. OK, aber implizit.

### 5.4 Stale/inkonsistente Registry

`workflow_registry.yaml` listet nur 6 Workflows + 2 Subworkflows. Tatsächlich existieren 19 Workflows + 7 Subworkflows.

**Fehlend in der Registry:**
- `wf_idea_loop`, `wf_all_tools`, `wf_hallos_20s`, `wf_memory_demo`, `wf_greenfield_modular`, `wf_system_orchestration`
- `sub_blocker_and_error_recovery`, `sub_contract_and_risk_gate`, `sub_delivery_and_audit`, `sub_increment_build_loop`, `sub_intake_and_context`
- `wf_brownfield_extension_backup`, `wf_migration_backup`

**Folge:** Die Registry ist kein verlässlicher Index. Neue Workflows/Agents sind nicht auffindbar über die Registry. Die strukturelle Validierung validiert alle Dateien im Verzeichnis, aber die Registry selbst ist stale.

### 5.5 Duplikation und Unklarheit

| Problem | Details |
|---|---|
| `wf_greenfield_01_14.json` im Root | Nicht in `workflows/`, aber von `AllWorkflowsStructuralValidationTest` explizit geladen. Zwei Greenfield-Varianten, unklar welche kanonisch ist. |
| Backup-Dateien im Workflow-Ordner | `wf_brownfield_extension_backup.json`, `wf_migration_backup.json` werden von der strukturellen Validierung mitvalidiert (347 Tests). Das verfälscht die Testzahl und kann veraltete Strukturen als „grün" markieren. |
| `sub_*`-Duplikate | `sub_test_authoring.json` und `sub_verification_cascade.json` liegen zusätzlich im Root von `qoc-config/`. |
| `n_context_writer` (patch_applier) | Name suggeriert AGENTS.md-Schreiben, Implementierung ist Patch-Applikation. Unklar, was genau gepatcht wird. |

### 5.6 Agent-Store-Precedence als stille Fehlerquelle

Agents werden aus `qoc-config/agents/*.json` **nur importiert, wenn sie nicht schon im Store sind** (DB gewinnt). In einer Dev-Umgebung mit Postgres bleiben alte Agent-Definitionen erhalten, auch nach JSON-Änderungen. Das führt zu subtilen Inkonsistenzen, die schwer zu debuggen sind. Es gibt keinen „force reload"-Mechanismus (außer DB leeren).

**Beispiel:** `agent_data_producer` wird in `wf_followup_example.json` referenziert, existiert aber nicht in `qoc-config/agents/`. Der Workflow würde zur Laufzeit mit „Agent not found" scheitern — aber die strukturelle Validierung fängt das nicht (sie prüft nur Konnektivität, nicht Agent-Existenz).

### 5.7 Fehlende Fehlerpfade für Agent-Nodes

| Node | Routing bei Erfolg | Routing bei Fehler |
|---|---|---|
| `n_contracts` (agent) | `decision_contract_risk` | **Run bricht ab** (kein Retry, kein Fallback) |
| `n_build_loop` (agent) | `n_apply_code` / `n_blocker_handler` | **Run bricht ab** |
| `n_pr_doc` (agent) | `n_audit` (nur bei `outcome == 'PR_DOC_READY'`) | **Run bricht ab** |
| `n_contract_validate` (deterministisch) | Retry-Logik (`contract_retries < 2`) | Fallback zu `end_non_retryable` |

**Inkonsistenz:** Deterministische Nodes haben Retry-Logik, Agent-Nodes nicht. Ein Agent-Fehler (z. B. LLM-Timeout) bricht den ganzen Run ab, obwohl ein Retry sinnvoll wäre.

### 5.8 Telemetrie/Audit als terminale, fehleranfällige Schritte

`n_audit -> n_telemetry -> end_success_with_changes`. Wenn Telemetrie oder Audit fehlschlägt, scheitert der Run **nach** erfolgreichem Build. Der Erfolg geht verloren. Kein „best-effort"-Handling (z. B. „log warning, continue to end").

### 5.9 Technologie-Neutralität ist deklarativ, nicht umgesetzt

`factory-policy.yaml` definiert ein einziges `technology`-Profil (`qoc-java`, Maven, Java 21, Quarkus). Die Spec (`docs/factory-spec/18-technology-neutrality.md`) verspricht Neutralität, aber es gibt keine Mechanismen für andere Stacks (Gradle, Kotlin, Spring Boot). Das Profil ist ein Dokument, keine Abstraktion. Es gibt keine Profile für `qoc-kotlin`, `spring-boot-java`, `gradle-java`.

### 5.10 Keine Rollback/Undo-Integration

`engine-addon-undo` existiert, aber kein Workflow referenziert es. Ein fehlgeschlagener Patch (`n_apply_code -> end_non_retryable`) lässt den Workspace in einem undefinierten Zustand. Kein automatisches Revert. Der `Recovery Applier` (`n_recovery_applier`) existiert als Node, wird aber nur in `sub_blocker_and_error_recovery` verwendet — nicht im Hauptflow.

### 5.11 Komplexität ohne Modellierungshilfe

Greenfield: 33 Nodes, 56 Edges. Die strukturelle Validierung prüft Konnektivität, aber nicht:
- Ob alle referenzierten State-Keys jemals gesetzt werden.
- Ob Agent-Outputs die erwarteten Felder enthalten.
- Ob Conditions semantisch sinnvoll sind (nur Syntax, nicht Semantik).
- Ob HITL-Gates an sinnvollen Punkten stehen.
- Ob es zirkuläre Abhängigkeiten zwischen Nodes gibt (außer explizite Loops).

---

## 6. Architektur-/Wartungsrisiken

| # | Risiko | Auswirkung | Wahrscheinlichkeit |
|---|---|---|---|
| 1 | Implizite State-Konventionen | Agent-Änderungen brechen Routing lautlos | Hoch |
| 2 | Edge-Reihenfolge-Abhängigkeit | Refactoring der JSON-Datei kann Routing ändern | Mittel |
| 3 | Registry-Staleness | Neue Workflows/Agents nicht auffindbar | Hoch (bereits eingetreten) |
| 4 | Duplikate/Backups | Unklare Kanonizität, verfälschte Testzahlen | Mittel |
| 5 | Agent-Store-Precedence | Stille Inkonsistenzen in Dev | Hoch |
| 6 | Fehlende Fehlerpfade | Einzelne Agent-Fehler brechen den ganzen Run | Mittel |
| 7 | Telemetrie als terminales Gate | Erfolgreiche Builds gehen bei Telemetrie-Fehler verloren | Niedrig |
| 8 | Technologie-Neutralität nicht implementiert | Factory nicht auf andere Stacks übertragbar | Hoch (für Multi-Stack) |
| 9 | Keine Rollback-Integration | Workspace in undefiniertem Zustand nach Fehlern | Mittel |
| 10 | Komplexität ohne Semantik-Prüfung | Fehler werden erst zur Laufzeit sichtbar | Hoch |

---

## 7. Konkrete Empfehlungen (priorisiert)

### P0 (vor produktivem Einsatz)

| # | Empfehlung | Begründung | Aufwand |
|---|---|---|---|
| 1 | **State-Verträge formalisieren**: `outputSchema` in Agent-Definitionen + `outputContract` in Nodes; `GraphSemanticsValidator` prüft, dass Conditions nur auf deklarierte Felder zugreifen | Verhindert lautloses Fehlrouting durch fehlende Felder | Mittel |
| 2 | **Explizite Defaults in Decision-Nodes**: Ersetze `"None"` durch echte Bedingungen; entferne Abhängigkeit vom Fallback | Verhindert zufällige Korrektheit durch Edge-Reihenfolge | Niedrig |
| 3 | **Registry konsolidieren**: alle Workflows/Subworkflows registrieren; Backups aus `workflows/` entfernen oder in `backups/` verschieben; `wf_greenfield_01_14.json`-Duplikat auflösen | Registry wird zum verlässlichen Index | Niedrig |
| 4 | **Agent-Store-Precedence**: `ENGINE_CONFIG_PRECEDENCE=file` für Dev; Force-Reload-Endpoint | Verhindert stille Inkonsistenzen | Mittel |

### P1 (Robustheit)

| # | Empfehlung | Begründung | Aufwand |
|---|---|---|---|
| 5 | **Fehlerpfade für Agents**: Retry/Blocker-Routing auch für `n_contracts`, `n_build_loop`, `n_pr_doc` | Konsistente Fehlerbehandlung | Mittel |
| 6 | **Telemetrie/Audit best-effort**: bei Fehler loggen, nicht failen | Verhindert Verlust erfolgreicher Builds | Niedrig |
| 7 | **Undo-Integration**: `node_patch_applier`-Fehler → automatisches Revert | Workspace-Konsistenz nach Fehlern | Mittel |
| 8 | **Agent-Output-Validierung**: `node_json_validator` nach jedem Agent-Node vor der Decision | Erkennt fehlende Felder früh | Niedrig |

### P2 (Skalierung/Wartbarkeit)

| # | Empfehlung | Begründung | Aufwand |
|---|---|---|---|
| 9 | **Workflow-Modularisierung**: Greenfield (33 Nodes) in Subworkflows zerlegen | Wartbarkeit | Hoch |
| 10 | **Technologie-Profil real implementieren**: austauschbare Profile | Multi-Stack-Fähigkeit | Hoch |
| 11 | **Semantische Validierung erweitern**: State-Key-Referenzen, Agent-Field-Referenzen, HITL-Platzierung | Fehler werden beim Laden erkannt, nicht zur Laufzeit | Mittel |

---

## 8. Verdict: Reife

| Aspekt | Bewertung | Begründung |
|---|---|---|
| Struktur / Konnektivität | ✅ Gut | 347 strukturelle Tests grün, L1–L7 geprüft |
| Routing-Semantik | ⚠️ Fragil | Implizite State-Konventionen, Fallback-Abhängigkeit |
| Fehlerbehandlung | ⚠️ Inkonsistent | Retry nur an manchen Stellen, Agent-Nodes ohne Retry |
| Registry-/Doku-Konsistenz | ❌ Stale | Registry unvollständig, Backups im Workflow-Ordner |
| Agent-Verträge | ❌ Keine | Keine Output-Validierung gegen routing-relevante Felder |
| Technologie-Neutralität | ❌ Deklarativ | Ein hardcodiertes Profil, keine Abstraktion |
| Rollback/Undo | ❌ Nicht integriert | Addon existiert, wird aber nicht genutzt |
| Produktionsreife | **Nein** | Für interne Experimente/Prototypen geeignet |

### Bottom Line

Der Factory-Workflow ist ein **beeindruckendes Orchestrierungs-Experiment** mit gutem architektonischem Ansatz (deterministisch vs. agentisch, HITL-Gates, Recovery, 6-Stufen-Verification). Aber er ist **kein zuverlässiges Produktionssystem**. Die Lücke zwischen „struktural grün" und „semantisch korrekt" ist groß und wird durch implizite State-Konventionen, Fallback-Abhängigkeit und fehlende Verträge verschärft.

Vor produktivem Einsatz sind **P0.1–P0.4** zwingend:
1. State-Verträge (Output-Schema-Enforcement)
2. Explizite Defaults (kein `"None"`, kein Fallback-Routing)
3. Registry-Konsolidierung (alle Workflows registriert, keine Backups im Workflow-Ordner)
4. Agent-Store-Precedence (file-first für Dev, Force-Reload)

Ohne diese vier Punkte bleibt der Factory-Workflow ein **Prototyp, der im Happy Path funktioniert, aber bei Edge Cases lautlos falsch routet**.

---

*Quellen: `qoc-config/workflows/*.json`, `qoc-config/registries/*.yaml`, `qoc-config/policies/*.yaml`, `qoc/docs/factory/factory-p7-guidance-and-validation.md`, `qoc/workflow-runner/src/main/java/.../GraphCompiler.java`, `ConditionEvaluator.java`, `WorkflowStepProviderImpl.java`*