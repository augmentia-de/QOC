# 16 — Idea-Loop App Guide

> **Status:** Implemented app bundle (`idea-loop-app/`); verify the workflow and agent files before production use.

Die Idea-Loop-App ist eine unabhängige QOC-Anwendung für iterative Ideenentwicklung
(Human → Researcher → Validator → Critic → Human) mit Markdown/Mermaid-Artefakten.

## Artefakte

Unter `<ENGINE_WORKSPACE>/ideas/active/<slug>/`:

- `idea-state.md` — lebender Stand (Rahmenbedingungen, Arbeitsmodell, Runden-Historie)
- `human-gate.json` — Human-Entscheidung (action: NEXT/APPROVE/STOP, round, instruction, notes)
- `round-NN.md` — Runde mit Human-Anweisung (Abschnitt 1) + Platzhalter für 2–4
- `round-NN-research.md` — Researcher-Ergebnis
- `round-NN-validation.md` — Validator-Ergebnis
- `round-NN-critique.md` — Kritiker-Ergebnis
- `idea-brief.md` (bei APPROVE) / `kill-log.md` (bei STOP)

## Starten

```bash
cd qoc
./idea-loop-app/run.sh up
# oder
ENV_FILE=idea-loop-app/.env.example ./start-host.sh up
```

UI: `http://localhost:<PORT>/app/` (Standard-Port aus `.env.example`: 8080).

## Konfiguration

Siehe `idea-loop-app/.env.example`. Wichtige Variablen:

- `ENGINE_FACTORY_DATA_DIR` / `ENGINE_CONFIG_DIR` → `idea-loop-app/config`
- `ENGINE_WORKSPACE` → `idea-loop-app/workspace`
- `ENGINE_UI_DIR` → `idea-loop-app/ui`
- `ENGINE_STORAGE=memory` (dev, kein DB)
- `ENGINE_WORKFLOW_MAX_STEPS=1000`, `ENGINE_WORKFLOW_NODE_MAX_REPETITIONS=60`

## Ablauf

1. „Neue Idee" → Slug, Titel, erste Anweisung → legt `idea-state.md` + `human-gate.json` an, startet `wf_idea_loop`.
2. Run pausiert am `hitl`-Node → UI zeigt alle Dateien + Lagebild + Gate-Formular.
3. Human schreibt Anweisung und wählt **Nächste Runde / Freigeben / Stoppen**.
4. UI schreibt `human-gate.json` und sendet `decision: "continue"` an `POST /api/hitl/tasks/{runId}/decision`.
5. Researcher → Validator → Critic → State Updater → zurück zum Human-Gate.
6. Bei **Freigeben** schreibt der Finalizer `idea-brief.md`; bei **Stoppen** der Killer `kill-log.md`.

## Rollen (Agenten)

- `agent_idea_researcher` — Markt, Wettbewerber, Belege, `[ANNAHME]`
- `agent_idea_validator` — Problem-Fit, ICP, MVP, Zahlungslogik
- `agent_idea_critic` — Top-3-Scheiternsgründe, ungelöste Kritik, Empfehlung
- `agent_idea_state_updater` — pflegt `idea-state.md` + Lagebild
- `agent_idea_finalizer` — `idea-brief.md`
- `agent_idea_killer` — `kill-log.md`

## Limits

- `max_rounds` Default 30 (im Workflow-Input / `human-gate.json`).
- Policy: 500 Iterationen, 8 h, 2M Tokens, $40, 600 Tool-Calls.

## Mehr

- Plan: `docs/plans/active/qoc-app-plugin-platform.md`
- Ideen-Loop-Plan: `docs/plans/next/ideen2.md`, `docs/plans/next/ideen-summary.md`
EOF
echo done
