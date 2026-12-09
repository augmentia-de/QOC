# 16 — Idea Loop App Guide

> **Status:** Implemented app bundle (`apps/idea-loop-app/`); verify the workflow and agent files before production use.

The Idea Loop app is an independent QOC application for iterative idea development
(Human → Researcher → Validator → Critic → Human) with Markdown/Mermaid artifacts.

## Artifacts

Under `<ENGINE_WORKSPACE>/ideas/active/<slug>/`:

- `idea-state.md` — living state (constraints, working model, round history)
- `human-gate.json` — human decision (action: NEXT/APPROVE/STOP, round, instruction, notes)
- `round-NN.md` — round with human instruction (section 1) + placeholders for 2–4
- `round-NN-research.md` — researcher result
- `round-NN-validation.md` — validator result
- `round-NN-critique.md` — critic result
- `idea-brief.md` (on APPROVE) / `kill-log.md` (on STOP)

## Starting

```bash
cd qoc
cp apps/idea-loop-app/.env.example apps/idea-loop-app/.env
# enter OPENAI_API_KEY in apps/idea-loop-app/.env
./apps/idea-loop-app/run.sh up
```

`run.sh` prefers `apps/idea-loop-app/.env`; without this file it falls back to
`.env.example` and warns. Alternatively:

```bash
ENV_FILE=apps/idea-loop-app/.env ./start-host.sh up
```

UI: `http://localhost:<PORT>/app/` (default port from `.env.example`: 8080).

## Configuration

See `apps/idea-loop-app/.env.example`. Important variables currently in effect:

- `ENGINE_FACTORY_DATA_DIR` / `ENGINE_QOC_CONFIG_DIR` → `apps/idea-loop-app/config`
- `ENGINE_DATA_DIR` → `apps/idea-loop-app/data` (writable store)
- `ENGINE_WORKSPACE` → `apps/idea-loop-app/workspace`
- `ENGINE_UI_DIR` → `apps/idea-loop-app/ui`
- `ENGINE_STORAGE=memory` (dev, no DB)
- `ENGINE_WORKFLOW_MAX_STEPS=1000`, `ENGINE_WORKFLOW_NODE_MAX_REPETITIONS=60`

`app.yaml`, `ENGINE_APP_DIR`, and `ENGINE_CONFIG_DIR` belong to the planned
app manifest loader (P1) and are not yet read by the current engine start. Until then,
the app runs via the explicit roots above.

## Flow

1. "New idea" → slug, title, first instruction → creates `idea-state.md` + `human-gate.json`, starts `wf_idea_loop`.
2. Run pauses at the `hitl` node → UI shows all files + situation overview + gate form.
3. Human writes an instruction and selects **Next Round / Approve / Stop**.
4. UI writes `human-gate.json` and sends `decision: "continue"` to `POST /api/hitl/tasks/{runId}/decision`.
5. Researcher → Validator → Critic → State Updater → back to the human gate.
6. On **Approve**, the finalizer writes `idea-brief.md`; on **Stop**, the killer writes `kill-log.md`.

## Roles (Agents)

- `agent_idea_researcher` — market, competitors, evidence, `[ANNAHME]`
- `agent_idea_validator` — problem fit, ICP, MVP, payment logic
- `agent_idea_critic` — top 3 reasons for failure, unresolved criticism, recommendation
- `agent_idea_state_updater` — maintains `idea-state.md` + situation overview
- `agent_idea_finalizer` — `idea-brief.md`
- `agent_idea_killer` — `kill-log.md`

## Limits

- `max_rounds` default 30 (in workflow input / `human-gate.json`).
- Policy: 500 iterations, 8 h, 2M tokens, $40, 600 tool calls.

## More

- Plan: `docs/plans/active/qoc-app-plugin-platform.md`
- Idea loop plan: `docs/plans/next/ideen2.md`, `docs/plans/next/ideen-summary.md`
