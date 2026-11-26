# Blocker-Analyse: Factory-Workflow `wf_greenfield_01_14`

**Status:** Analyse + Planung (2026-11-26)
**Betroffene Datei:** `qoc-config/workflows/wf_greenfield_01_14.json`
**Betroffener Node:** `n_build_loop` (`agent_domain_builder`)
**Verwandte Dokumente:** `docs/blocker-recovery.md`, `docs/temp/todo.md`, `docs/temp/factory/*`, `docs/temp/greenfield.md`

---

## 1. Aktueller Blocker

### 1.1 Symptom

Im Combined-Workflow `wf_greenfield_01_14` führt ein `BLOCKED`-Ergebnis des
Domain Builders (`n_build_loop`) direkt in einen harten Stop:

```
n_build_loop --[outcome == 'BLOCKED']--> end_non_retryable
```

Es gibt keinen Recovery-Pfad. Jeder Blocker (fehlende Dependencies, nicht
kompilierbarer Adapter, Scope-Konflikt) bricht den gesamten Run ab.

**Beobachtetes Symptom (Testlauf 2026-11-24):**
- `n_build_loop` → `BLOCKED` („pom.xml lacks spring-boot-starter-data-jpa,
  flyway-core, postgresql driver")
- Workflow-Status: `FAILED`, `completedNodes` endet bei `n_build_loop`
- Kein Zurück, keine HITL-Eskalation, kein Re-Scope

### 1.2 Ursachen

#### A. Workflow-Design: Kein Recovery-Pfad bei BLOCKED

Die Edge-Definition in `wf_greenfield_01_14.json`:

```json
{
  "id": "e9b",
  "source": "n_build_loop",
  "target": "end_non_retryable",
  "type": "default",
  "condition": "outcome == 'BLOCKED'"
}
```

Es gibt **keine** alternative Route. Der Agent `agent_domain_builder` liefert
`BLOCKED` mit einem `rationale`, der den konkreten Blocker benennt, aber
der Workflow nutzt diese Information nicht für eine Recovery-Entscheidung.

#### B. Agent: Kein Re-Scope-Mechanismus

`agent_domain_builder` hat keine Logik, um bei Blockern selbstständig
zu re-scopen (z. B. von `DOMAIN + PERSISTENCE` auf pure `DOMAIN`). Er
meldet `BLOCKED` und wartet auf externe Intervention.

#### C. Fehlende Dependencies im Scaffold

Der Scaffold (Step 03) erzeugt ein Basis-Projekt ohne JPA/Flyway/PostgreSQL-
Dependencies. Wenn ein Inkrement `PERSISTENCE` als `layer_focus` hat, kann
der Domain Builder nicht kompilieren, weil die benötigten Libraries fehlen.

#### D. Kein Blocker-Handler-Agent

Es existiert kein Agent, der Blocker analysiert und eine Recovery-Entscheidung
trifft. Der bestehende `agent_gap_fixer` ist für Compiler/Test-Fehler
zuständig, nicht für Architektur-Blocker.

#### E. Workspace-Pfad-Probleme (behoben)

Die uncommitted Fixes zeigen, dass `ENGINE_WORKSPACE` auf einen falschen
Pfad zeigte (`/app/qoc` statt `/app/docs/temp/project-workspace`). Der
Scaffolder und Contract-Validator konnten nicht auf den realen Workspace
zugreifen. Dies wurde durch die uncommitted Changes behoben.

---

## 2. Betroffene Dateien und Komponenten

### 2.1 Workflow-Definition

- `qoc-config/workflows/wf_greenfield_01_14.json` — Combined-Workflow mit 30 Nodes, 51 Edges
  - Node `n_build_loop` (agent, `maxIterations: 36`, `exitCondition: ALL_INCREMENTS_COMPLETED`)
  - Edge `e9b`: `n_build_loop` → `end_non_retryable` bei `outcome == 'BLOCKED'`

### 2.2 Agent-Definitionen

- `qoc-config/agents/agent_domain_builder.json` — Domain Builder (coding-high, 60 Turns, 64k Tokens)
  - `forbiddenActions`: `MODIFY_CONTRACT_FILES`, `MODIFY_ARCHUNIT_TESTS`, `MODIFY_EXISTING_TESTS`, `ADD_DISABLED_TEST_ANNOTATIONS`, `MODIFY_POM_OR_GRADLE`, `USE_FIELD_INJECTION_OR_SYSTEM_OUT`
  - Kein Re-Scope-Mechanismus

- `qoc-config/agents/agent_gap_fixer.json` — Gap Fixer (bestehender Agent für Compiler/Test-Fehler)

### 2.3 Deterministische Handler

- `Scaffolder.java` — Projektgerüst-Generierung (idempotent nach Fix)
- `SpecCompletenessAndSlicer.java` — Spec-Slicing (nested `validated_job_descriptor` nach Fix)
- `DefaultNodeDispatcher.java` — Contract-Validator Input-Fallback, Workspace-Pfad-Fix

### 2.4 Uncommitted Changes (6 Dateien)

| Datei | Änderung | Status |
|---|---|---|
| `Scaffolder.java` | Idempotente Datei-Generierung | ✅ Fix |
| `DefaultNodeDispatcher.java` | Contract-Validator Fallback + Workspace-Pfad | ✅ Fix |
| `Engine.java` | FileSystem/Workspace-Pfad | ✅ Fix |
| `docker-compose.yml` | `ENGINE_WORKSPACE=/app/docs/temp/project-workspace` | ✅ Fix |
| `start-host.sh` | Workspace-Pfad angepasst | ✅ Fix |
| `.gitignore` | `qoc-config.bak/` ignoriert | ✅ Fix |

---

## 3. Geplante Maßnahmen

### 3.1 Maßnahme 1: Neuer Agent `agent_blocker_resolver`

**Analog zu `agent_gap_fixer`, aber für Architektur-Blocker.**

**Agent-Definition:** `qoc-config/agents/agent_blocker_resolver.json`

```json
{
  "id": "agent_blocker_resolver",
  "name": "Blocker Resolver",
  "version": "1.0.0",
  "category": "factory",
  "model": "",
  "modelTier": "reasoning-high",
  "temperature": 0.1,
  "maxTokens": 16000,
  "topP": 1.0,
  "maxTurns": 20,
  "maxCost": 0.5,
  "mode": "all",
  "active": true,
  "requiresHITL": false,
  "rolesAllowed": ["*"],
  "tools": ["read", "grep", "glob"],
  "forbiddenActions": [
    "WRITE_OR_PATCH_ANY_FILE",
    "MODIFY_POM_OR_GRADLE"
  ],
  "jsonOutput": true,
  "systemPromptRef": "prompts/agent_blocker_resolver.system.md"
}
```

**Blocker-Klassifikation:**

| Klasse | Bedeutung | Recovery |
|---|---|---|
| `MISSING_DEPENDENCY` | Fehlende Build-Dependencies (JPA, Flyway, PG) | HITL (Dependency-Änderungen brauchen Freigabe) |
| `SCOPE_TOO_BROAD` | Inkrement verlangt mehr als möglich (PERSISTENCE ohne JPA) | Re-Scope (z. B. `layer_focus: [DOMAIN]`) |
| `CONTRACT_MISMATCH` | Vertrag passt nicht zum Inkrement | Re-Scope oder Contract-Update |
| `UNRECOVERABLE` | Fundamentaler Blocker | Stop |

**Output-Schema:**

```json
{
  "outcome": "RESCOPED" | "NEEDS_HUMAN" | "UNRECOVERABLE",
  "blocker_class": "MISSING_DEPENDENCY" | "SCOPE_TOO_BROAD" | "CONTRACT_MISMATCH" | "UNRECOVERABLE",
  "recovery_plan": {
    "increment_id": "...",
    "new_layer_focus": [...],
    "note": "..."
  } | null,
  "rationale": "..."
}
```

**Entscheidungsregel:**
- `SCOPE_TOO_BROAD` → `RESCOPED` (re-scoped Inkrement)
- `MISSING_DEPENDENCY` → `NEEDS_HUMAN` (HITL)
- `UNRECOVERABLE` → `UNRECOVERABLE` (Stop)

### 3.2 Maßnahme 2: Workflow-Änderungen in `wf_greenfield_01_14.json`

Neuer Node `n_blocker_handler` (Typ `agent`, `agentRef: agent_blocker_resolver`)
nach `n_build_loop` auf der `BLOCKED`-Kante:

| Von | Nach | Bedingung |
|---|---|---|
| `n_build_loop` | `n_blocker_handler` | `outcome == 'BLOCKED'` |
| `n_blocker_handler` | `n_increment_dispatcher` | `outcome == 'RESCOPED'` |
| `n_blocker_handler` | `n_hitl_escalation` | `outcome == 'NEEDS_HUMAN'` |
| `n_blocker_handler` | `end_non_retryable` | `outcome == 'UNRECOVERABLE'` |

### 3.3 Maßnahme 3: Guardrails

- `recovery_count` pro Inkrement zählen (analog `retry_count`)
- Bei `recovery_count >= 2` → `NEEDS_HUMAN` statt erneutem Re-Scope
- `n_build_loop.maxIterations=36` und `ExecutionPolicy.max_total_workflow_iterations=100`
  berücksichtigen
- `n_hitl_escalation` wiederverwenden (APPROVED → zurück zu `n_build_loop`,
  REJECTED → `end_policy_rejected`)

### 3.4 Maßnahme 4: Scaffold-Dependencies erweitern (optional)

Der Scaffold sollte JPA/Flyway/PostgreSQL-Dependencies bei `db_engine_profile != NONE`
automatisch hinzufügen, um `MISSING_DEPENDENCY`-Blocker zu vermeiden.

### 3.5 Maßnahme 5: Uncommitted Changes committen

Die 6 uncommitted Fixes (Scaffolder, DefaultNodeDispatcher, Engine, docker-compose,
start-host.sh, .gitignore) sollten committet werden, bevor die Blocker-Recovery
implementiert wird.

---

## 4. Alternative: `agent_gap_fixer` wiederverwenden

Statt eines neuen Agents könnte `agent_gap_fixer` (bereits text-mode,
governance-bereinigt) um einen Blocker-Resolver-Abschnitt erweitert werden.

| Kriterium | Neuer Agent | Erweiterung |
|---|---|---|
| Klarheit | ✅ Eigene Rolle | ❌ Verantwortung verschwimmt |
| Implementierungsaufwand | Mittel (neue Datei) | Gering (bestehende Datei erweitern) |
| Wiederverwendbarkeit | ✅ In anderen Workflows nutzbar | ❌ Nur in Greenfield |
| Testbarkeit | ✅ Isoliert testbar | ❌ Coupling mit Gap-Fixer |

**Empfehlung:** Neuer Agent `agent_blocker_resolver` (klare Trennung).

---

## 5. Offene Fragen

1. Soll bei `MISSING_DEPENDENCY` automatisch re-scoped werden (pure DOMAIN)
   oder immer HITL? (Empfehlung: re-scope bei `SCOPE_TOO_BROAD`, HITL bei
   `MISSING_DEPENDENCY`.)
2. Soll `agent_gap_fixer` als Fallback dienen, falls der neue Agent nicht
   rechtzeitig verfügbar ist?

---

## 6. Nächste Schritte (Priorität)

1. **Uncommitted Changes committen** (Scaffolder, DefaultNodeDispatcher, Engine, etc.)
2. **`agent_blocker_resolver.json`** anlegen (qoc-config/agents/)
3. **System-Prompt** für Blocker-Resolver schreiben (prompts/)
4. **`n_blocker_handler`** in `wf_greenfield_01_14.json` einfügen + Edges anpassen
5. **Combined-Workflow-Testlauf** (erwartet: BLOCKED → Handler → RESCOPED/NEEDS_HUMAN/UNRECOVERABLE)
6. **Scaffold-Dependencies** erweitern (JPA/Flyway/PG bei db_engine_profile != NONE)
7. **Tests** für Blocker-Recovery (GreenfieldWorkflowValidationTest, etc.)

---

## 7. Referenzen

| Datei | Inhalt |
|---|---|
| `docs/blocker-recovery.md` | Ursprüngliche Blocker-Analyse (2026-11-24) |
| `docs/temp/todo.md` | TODO-Liste (Phasen 1-5, alle abgeschlossen) |
| `docs/temp/greenfield.md` | Greenfield-Workflow-Spezifikation (Handoffs, Prompts) |
| `docs/temp/factory/katalog_der_deterministischen_workflow_nodes_und_funktionen.md` | Node-Katalog |
| `docs/temp/factory/phase_0_konsolidierte_master_spezifikation_offene_punkte_p0_vertr_ge.md` | Phase 0 Master-Spec |
| `docs/temp/factory/detaillierte_workflow_definitionen_hauptworkflows_subworkflows_subagents.md` | Detaillierte Workflow-Definitionen |
| `docs/temp/factory/best_practice_regeln_und_quality_gate_konfiguration_java_maven_jpa_kafka_quarkus_spring_boot.md` | Best Practices & Quality Gates |
| `docs/temp/factory/inkrementelle_test_matrix_und_fixture_liste.md` | Test-Matrix & Fixtures |
| `docs/temp/project-log/execution-log.md` | Ausführungs-Log (Testläufe) |
| `docs/temp/wf-steps/*.json` | Einzelschritt-Ergebnisse (01-14) |
| `qoc-config/workflows/wf_greenfield_01_14.json` | Combined-Workflow-Definition |
| `qoc-config/agents/agent_domain_builder.json` | Domain Builder Agent |
| `qoc-config/agents/agent_gap_fixer.json` | Gap Fixer Agent |
