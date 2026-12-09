# SDLC / AISDLC Referenz

Dieser Ordner bündelt die AISDLC-Artefakte für den QOC-Workflow.

## Inhalt

| Pfad | Beschreibung |
|---|---|
| `Workflow-SDLC.md` | Kanonische Beschreibung des AISDLC-Workflows (Kopie aus `docs/architecture/`). |
| `workflow-aisdlc.json` | JSON-Definition des `aisdlc`-Workflows aus der QOC-DB. |
| `SUPERAGENT.md` | System-Prompt für einen Superagenten über alle Stadien (0s–9). |
| `SKILLS.md` | Stage → Skill-Mapping und importierte Skill-Liste. |
| `agents/` | JSON-Repräsentationen der AISDLC-Agenten aus `agent_definition`. |
| `agents/workflow-inline-agents.json` | Inline-Agenten (`ag_req`, `ag_arch`, `ag_exec`, `ag_qa`) aus der Workflow-Definition. |
| `skills/` | Strukturierte Kopie der AISDLC-Skills: `process/`, `migration/`, `stack/java/`, `stack/quarkus/`, `stack/architecture/`, `stack/jpa-sql/`, `stack/security/`, `stack/technologies/`, `stack/analysis/`, `stack/regulations/`. |
| `diagrams/` | Drei Läufe als Mermaid + SVG + Graphviz-DOT: Greenfield, Migration/Brownfield, Delta. |
| `sdlc-opencode/` | Kopie des AISDLC-Framework-Ordners (`.agent`, `.opencode`, `.sdlc`, Docs, Templates). |

## Superagent

`SUPERAGENT.md` ist der System-Prompt für einen einzelnen Agenten, der aus
einer kurzen Anforderung ein lauffähiges Programm erzeugt:

1. Bootstrap (Workspace, Framework, Stack, State, Spec)
2. Spec Review (0s)
3. Requirements (1)
4. Architecture + Gate 1 (2)
5. Simplify (3) + Stress/Contract Freeze (4)
6. TDD (5) + Implementation (6) + Refactoring (7)
7. Security/QA + Gate 2 (8)
8. Deploy (9)

Skills werden **on demand** über `skill` geladen; die Zuordnung steht in
`SKILLS.md`.

## Bekannte Lücken (Stand 2026-11-20)

1. Die Loop-Nodes `n_impl` und `n_tdd_delta` verweisen über `bodySteps` auf
   `n_impl_body`, `n_check`, `n_impl_body_delta`, `n_check_delta`, aber es gibt
   keine Edges. Die UI zeigt diese Nodes isoliert; der Dispatcher führt
   `bodySteps` nicht aus.
2. `n_check` und `n_check_delta` haben `mcpServer: ""` statt `"builtin"`;
   dadurch wird `check_result` nie gesetzt.
3. Decision-Branches (`n_route`, `n_route_stress`, `n_route_qa`) werden nicht
   auf `nextNode` angewendet; die Navigation folgt den Edges.
4. Die AISDLC-Agenten haben `tools: []` und `model: ""`; sie können im
   QOC-Workflow keine Dateien lesen/schreiben und keine Shell ausführen.
5. Der Workflow `aisdlc` besteht die Gate-Bypass-Validierung nicht
   (Delta-Pfad ohne konsistente Delta-Edge).

## Nächste Schritte

- Minimalen `aisdlc-simple`-Workflow (Start → SPEC-HITL → Requirements → End)
  mit Inline-Agenten inkl. `tools: ["*"]` anlegen.
- Danach den vollen `aisdlc`-Workflow reparieren (Loop-Edges,
  `mcpServer: "builtin"`, Decision-Navigation, Agent-Tools).
