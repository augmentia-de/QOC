# Factory Spec — Detail-Spezifikation der Java Software Factory auf QOC

> **Status:** 2026-12-04 · Implementierungsstand dokumentiert (nicht Wunschdenken); V2-Workflows ergänzt
> **Geltung:** `qoc/` — Engine, Workflow-Runner, `qoc-config/`
> **Übergeordnet:** [`../factory.md`](../../../factory.md) (Gesamtdokument QOC + Factory)

## Zweck dieser Reihe

`../factory.md` gibt den Überblick. Diese Reihe zerlegt ihn in **17 prüfbare
Teil-Spezifikationen** — von der Architektur (01) bis zur Testinfrastruktur
(17). Jede Datei:

1. nennt ihre **Quelle der Wahrheit** (Code-Pfad oder Konfigurationsdatei),
2. trennt **„implementiert"** von **„geplant/spec"**,
3. listet **Ein-/Ausgaben, Statuswerte und Fehlercodes**,
4. verlinkt **Abhängigkeiten** (was man vorher lesen muss).

Grundsatz: Bei Widerspruch zwischen Prosa-Spec und Code gewinnt der Code;
Abweichungen werden in der jeweiligen Datei unter „Bekannte Abweichungen"
explizit ausgewiesen.

## Dateien

### Teil A — QOC-Grundlagen (01–04)

| Nr. | Datei | Thema | Primärquelle |
|---|---|---|---|
| 01 | [01-architecture.md](01-architecture.md) | Module, Schichten, Architekturregeln, Storage-Linie | `pom.xml`, `engine/**` |
| 02 | [02-session-engine.md](02-session-engine.md) | Sessions, Journal, Tools, Permissions, Provider | `runtime/session|tool|permission` |
| 03 | [03-workflow-engine.md](03-workflow-engine.md) | Graph-Modell, Executor, Kontext, Recovery, UI | `workflow-runner/runner/**` |
| 04 | [04-factory-and-terms.md](04-factory-and-terms.md) | Einordnung, Namenssystem, Workflow-Familien | `qoc-config/registries`, `docs/reference/factory/` |

### Teil B — Factory im Detail (05–17)

| Nr. | Datei | Thema | Primärquelle |
|---|---|---|---|
| 05 | [05-workflow-overview.md](05-workflow-overview.md) | 31 Nodes, 54 Edges, 6 Phasen | `qoc-config/wf_greenfield_01_14.json` |
| 06 | [06-agent-definitions.md](06-agent-definitions.md) | Agent-JSON, Rollen, Tools, Guardrails | `qoc-config/agents/*.json` |
| 07 | [07-handoff-formats.md](07-handoff-formats.md) | Envelope + 4 Handoff-Typen | `qoc-config/schemas/*.json`, `factory/*` |
| 08 | [08-deterministic-nodes.md](08-deterministic-nodes.md) | Node-Katalog mit I/O und Exit-Codes | `factory/**`, Registries |
| 09 | [09-error-handling.md](09-error-handling.md) | 11 Status, 11 Fehlercodes, Budgets, Retries | `model/GlobalStatus.java`, `model/ErrorCode.java` |
| 10 | [10-quality-gates.md](10-quality-gates.md) | `factory-policy.yaml` und 6 Gates | `qoc-config/policies/`, `factory/gate/*` |
| 11 | [11-archunit-rules.md](11-archunit-rules.md) | 8 Architektur-Fitness-Regeln | `GateArchitectureAndQuality`, Templates |
| 12 | [12-execution-flow.md](12-execution-flow.md) | 22 Schritte End-to-End | Kombination 05/08/09/13 |
| 13 | [13-subworkflows.md](13-subworkflows.md) | `sub_test_authoring`, `sub_verification_cascade` | `qoc-config/workflows/sub_*.json` |
| 14 | [14-context-execution-policy.md](14-context-execution-policy.md) | ContextAssembler, ExecutionPolicy, Guards | `runner/ContextAssembler.java`, `policy/` |
| 15 | [15-configuration.md](15-configuration.md) | `qoc-config/`-Struktur + Fallback-Kette | `config/FactoryData`, `qoc-config/` |
| 16 | [16-blocker-recovery.md](16-blocker-recovery.md) | BLOCKED-Pfad, geplante Recovery | `wf_greenfield_01_14.json`, `blocker-analysis.md` |
| 17 | [17-test-infrastructure.md](17-test-infrastructure.md) | 7 Kern-Tests + 3 geplante | `workflow-runner/src/test/**` |

### V2-Workflows (2026-12-04)

| Workflow | Datei | Nodes | Edges | Zweck |
|---|---|---|---|---|
| Greenfield V2 | `wf_greenfield_v2.json` | 42 | 73 | Agentische Spec-Zerlegung und Shared-Asset-Analyse mit deterministischer Plan-/Schema-Validierung |
| Brownfield Extension V2 | `wf_brownfield_extension_v2.json` | 35 | 62 | Agentische Impact-Analyse mit deterministischer Plan- und Change-Surface-Validierung |

Beide V2-Workflows ersetzen die starren Fixture-Nodes durch Agenten und
begrenzte Validator-Loops. Die Details stehen in
[04 §5.6](04-factory-and-terms.md), die neuen Nodes in
[08 §8](08-deterministic-nodes.md) und die Agenten in
[06 §3.3](06-agent-definitions.md).

## Abhängigkeitsgraph (Lesereihenfolge)

```
┌──────────────────┐
│ 01 Architektur   │
└────────┬─────────┘
         ▼
┌──────────────────┐     ┌──────────────────┐
│ 02 Session       │────►│ 03 Workflow      │
│    Engine        │     │    Engine        │
└──────────────────┘     └────────┬─────────┘
                                  ▼
                         ┌──────────────────┐
                         │ 04 Factory &     │
                         │    Begriffe      │
                         └────────┬─────────┘
                                  ▼
                         ┌──────────────────┐
                         │ 09 Error-Handling│◄─────────────┐
                         └────────┬─────────┘              │
                                  │                        │
        ┌─────────────────────────┼────────────────────────┤
        ▼                         ▼                        ▼
┌───────────────┐        ┌─────────────────┐      ┌────────────────┐
│ 05 Workflow   │        │ 08 Determinist. │      │ 14 Context &   │
│    Overview   │        │    Nodes        │      │    Policy      │
└───────┬───────┘        └────────┬────────┘      └───────┬────────┘
        │                         │                       │
        ▼                         ▼                       │
┌───────────────┐        ┌─────────────────┐              │
│ 06 Agents     │        │ 10 Quality Gates│◄─ 11 ArchUnit│
└───────┬───────┘        └────────┬────────┘              │
        │                         │                       │
        ▼                         ▼                       │
┌───────────────┐        ┌─────────────────┐              │
│ 07 Handoffs   │        │ 13 Subworkflows │              │
└───────┬───────┘        └────────┬────────┘              │
        │                         │                       │
        └──────────┬──────────────┴───────────┬───────────┘
                   ▼                          ▼
          ┌─────────────────┐        ┌─────────────────┐
          │ 12 Execution    │        │ 15 Configuration│
          │    Flow         │        │                 │
          └────────┬────────┘        └────────┬────────┘
                   │                          │
                   ▼                          ▼
          ┌─────────────────┐        ┌─────────────────┐
          │ 16 Blocker-     │        │ 17 Test-        │
          │    Recovery     │        │    Infrastruktur│
          └─────────────────┘        └─────────────────┘
```

## Lesepfade

| Zielgruppe | Pfad |
|---|---|
| **Neu im Projekt** | 01 → 02 → 03 → 04 → 09 → 05 → 12 |
| **Agent-Entwickler** | 04 → 06 → 07 → 09 → 14 |
| **Gate-/CI-Entwickler** | 09 → 10 → 11 → 13 → 17 |
| **Workflow-Editor** | 03 → 05 → 08 → 12 |
| **Betrieb/Debug** | 09 → 15 → 16 → 17 |
| **Schnellstart** | 04 → 05 → 12 |

## Konventionen

- **Node-IDs:** kanonisch mit `node_`-Präfix; Kurzform ist ein Alias
  (`qoc-config/registries/node_registry.yaml`).
- **Agent-IDs:** `agent_*`. **Workflows:** `wf_*`. **Subworkflows:** `sub_*`.
- **Statuswerte:** ausschließlich `GlobalStatus` (11 Werte, Datei 09).
- **Fehlercodes:** ausschließlich `ErrorCode` (`ERR_*`, Datei 09).
- **„Implementiert"** = im Repo vorhanden, kompiliert, test-covered.
- **„Geplant"** = in Spec/Plan dokumentiert, aber nicht im Code.

## Dokument-Kennzahlen

| Kennzahl | Wert |
|---|---|
| Dateien | 18 (README + 17 Specs) |
| Zeilen | ~4 700 |
| Nodes dokumentiert | 30 (Greenfield) + 6 Gates + 21 Typen |
| Agenten dokumentiert | 12 + 2 Baseline |
| V2-Workflows | 2 (42/73 und 35/62) |
| V2-Agenten | 5 (Spec, Assets, Impact, Implementer, Quality) |
| V2-Validatoren | 2 (`node_plan_validator`, `node_change_surface_validator`) |
| Fehlercodes | 11 |
| Statuswerte | 11 |
| Graph-Edges | 54 (historisch) + 73/62 (V2) |
| Getestete Klassen (Runner) | 75 Klassen / 416 Tests (3 skipped) |

## Konsolidierte Fassung

| Datei | Zweck |
|---|---|
| [`FACTORY-COMPLETE.md`](FACTORY-COMPLETE.md) | Alle 18 Dateien in **einem** Dokument (~5 200 Zeilen) |
| [`build-complete.py`](build-complete.py) | Generator: `python3 build-complete.py` |

**Regel:** `FACTORY-COMPLETE.md` ist ein Build-Artefakt. Inhaltliche Änderungen
immer in den Einzeldateien machen und den Generator erneut ausführen.

---

## Verwandte Dokumente (nicht dupliziert)

- [`../factory.md`](../../../factory.md) — Gesamtübersicht
- [`../factory/`](../) — Design-Phase P0–P6 (historisch)
- [`../temp/factory/`](../../../archive/temp/factory/) — Master-Spec, Node-Katalog, JSON-Schemas
- [`../engineering/Workflow.md`](../../../architecture/Workflow.md) — Workflow-Runner-Architektur
- [`../engineering/Unified-Storage.md`](../../../architecture/Unified-Storage.md) — Storage-Linie
- [`../CONFIG.md`](../../../CONFIG.md) — Betriebs-Konfiguration
