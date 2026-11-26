# Factory Spec — Detail-Spezifikation der Java Software Factory auf QOC

> **Status:** 2026-11-26 · Implementierungsstand dokumentiert (nicht Wunschdenken)
> **Geltung:** `qoc/` — Workflow-Runner, `qoc-config/`, Engine
> **Übergeordnet:** [`../factory.md`](../factory.md) (Gesamtdokument QOC + Factory)

## Zweck dieser Reihe

`../factory.md` gibt den Überblick. Diese Reihe zerlegt ihn in **13
prüfbare Teil-Spezifikationen**. Jede Datei:

1. nennt ihre **Quelle der Wahrheit** (Code-Pfad oder Konfigurationsdatei),
2. trennt **„implementiert"** von **„geplant/spec"**,
3. listet **Ein-/Ausgaben, Statuswerte und Fehlercodes**,
4. verlinkt **Abhängigkeiten** (was man vorher lesen muss).

Grundsatz: Bei Widerspruch zwischen Prosa-Spec und Code gewinnt der Code;
Abweichungen werden in der jeweiligen Datei unter „Bekannte Abweichungen"
explizit ausgewiesen.

## Dateien

| Nr. | Datei | Thema | Primärquelle |
|---|---|---|---|
| 05 | [05-workflow-overview.md](05-workflow-overview.md) | 30 Nodes, 51 Edges, 6 Phasen | `qoc-config/wf_greenfield_01_14.json` |
| 06 | [06-agent-definitions.md](06-agent-definitions.md) | Agent-JSON, Modell-Tiers, Tools, Forbidden Actions | `qoc-config/agents/*.json` |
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
| 17 | [17-test-infrastructure.md](17-test-infrastructure.md) | 7 implementierte + 3 geplante Tests | `workflow-runner/src/test/**` |

## Abhängigkeitsgraph (Lesereihenfolge)

```
                        ┌────────────────┐
                        │ 09 Error-Handling │◄──────────────┐
                        └────────┬───────┘                │
                                 │ definiert Status/Codes   │
        ┌────────────────────────┼─────────────────────────┤
        ▼                        ▼                         ▼
┌───────────────┐       ┌─────────────────┐       ┌────────────────┐
│ 05 Workflow   │       │ 08 Determinist. │       │ 14 Context &   │
│    Overview   │       │    Nodes        │       │    Policy      │
└───────┬───────┘       └────────┬────────┘       └───────┬────────┘
        │ referenziert           │ nutzt                   │ begrenzt
        ▼                        ▼                         │
┌───────────────┐       ┌─────────────────┐                │
│ 06 Agents     │       │ 10 Quality Gates│◄── 11 ArchUnit │
└───────┬───────┘       └────────┬────────┘                │
        │ erzeugen               │ prüfen                  │
        ▼                        ▼                         │
┌───────────────┐       ┌─────────────────┐                │
│ 07 Handoffs   │       │ 13 Subworkflows │                │
└───────┬───────┘       └────────┬────────┘                │
        │                        │                         │
        └──────────┬─────────────┴─────────────┬───────────┘
                   ▼                           ▼
          ┌─────────────────┐         ┌─────────────────┐
          │ 12 Execution    │         │ 15 Configuration│
          │    Flow         │         │                 │
          └────────┬────────┘         └────────┬────────┘
                   │                           │
                   ▼                           ▼
          ┌─────────────────┐         ┌─────────────────┐
          │ 16 Blocker-     │         │ 17 Test-        │
          │    Recovery     │         │    Infrastruktur│
          └─────────────────┘         └─────────────────┘
```

**Minimalpfad für neue Leser:** 09 → 05 → 08 → 12.
**Pfad für Agent-Entwickler:** 06 → 07 → 09 → 14.
**Pfad für Gate-/CI-Entwickler:** 10 → 11 → 13 → 17.

## Konventionen

- **Node-IDs:** kanonisch mit `node_`-Präfix; Kurzform ist ein Alias
  (`qoc-config/registries/node_registry.yaml`).
- **Agent-IDs:** `agent_*`. **Workflows:** `wf_*`. **Subworkflows:** `sub_*`.
- **Statuswerte:** ausschließlich `GlobalStatus` (11 Werte, Datei 09).
- **Fehlercodes:** ausschließlich `ErrorCode` (`ERR_*`, Datei 09).
- **„Implementiert"** = im Repo vorhanden, kompiliert, test-covered.
- **„Geplant"** = in Spec/Plan dokumentiert, aber nicht im Code.

## Verwandte Dokumente (nicht dupliziert)

- [`../factory.md`](../factory.md) — Gesamtübersicht
- [`../factory/`](../factory/) — Design-Phase P0–P6 (historisch)
- [`../temp/factory/`](../temp/factory/) — Master-Spec, Node-Katalog, JSON-Schemas
- [`../engineering/Workflow.md`](../engineering/Workflow.md) — Workflow-Runner-Architektur
- [`../engineering/Unified-Storage.md`](../engineering/Unified-Storage.md) — Storage-Linie
- [`../CONFIG.md`](../CONFIG.md) — Betriebs-Konfiguration
