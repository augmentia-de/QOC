# Plan: Frontend Output Limit and Consistent Tool Checkbox Behavior

> **Status:** Draft (2026-11-23)  
> **Project:** `qoc`  
> **Area:** `reactflow` frontend, optional backend `SessionDtos`/`SessionMessageResource`

---

## 1. Goal

1. Limit frontend output (e.g. 100 outputs or 1000 lines), but keep older
   messages accessible.
2. Fix the tool checkbox (`showDetails`) so that:
   - with the checkbox disabled, no tool calls are shown, including after
     reload/session switch;
   - with the checkbox enabled, historical and live tool calls are shown.

---

## 2. Current State

### 2.1 Frontend

- `events` is already limited to 10 entries:
  `setEvents((prev) => [text, ...prev].slice(0, 10))`.
- `messages` is loaded completely in `loadMessages` and rendered in full.
- Tool results are truncated to 800 characters in the backend.
- Tool call/input are truncated to 1500/4000 characters in the frontend.
- `showDetails` starts as `false` and is not persisted.
- `loadMessages` always renders tool rows, regardless of `showDetails`.
- Live SSE hides `ToolCallRequested`/`ToolResultProvided` when
  `showDetails === false`.

### 2.2 Backend

- `GET /session/{id}/messages` returns all messages.
- `GET /session/{id}/message?limit=...&cursor=...` returns paginated
  messages.
- `SessionDtos.message(...)` always includes `tools`, regardless of any
  details setting.

---

## 3. Problem 1: Unbounded Frontend Output

### Symptoms
- Long sessions can render a very large number of messages.
- Tool outputs and events can slow down the UI.
- After a reload, all historical messages are rendered again.

### Plan

#### 3.1 Frontend Windowing
- Keep `messages` fully in state.
- Render only the last `N` messages, e.g. 200.
- A "Show older messages" button increases the window.
- Optional: virtual list for very long histories.

#### 3.2 Limit Tool Outputs
- Tool call/input is already limited to 1500 characters.
- Tool result is already limited to 4000/800 characters.
- Optional configurable limits.

#### 3.3 Use Backend Paging
- Frontend uses `/session/{id}/message?limit=...` instead of `/messages`.
- Cursor/`after` for incremental loading.

#### 3.4 Limit SSE Events
- Keep `events` at 10 or make it configurable.
- Older events optionally via "Show all events".

### Acceptance
- No unbounded render list.
- User can load older messages.
- Tool outputs remain readable.
- No data loss.

---

## 4. Problem 2: Tool Checkbox Behavior

### Symptoms
- With the checkbox disabled, tool calls still appear after a reload.
- Tools can be missing or inconsistent in an existing session.
- Live and historical rendering follow different rules.

### Plan

#### 4.1 Persistence
- Store `showDetails` and `showLlm` in `localStorage`.
- Load them from `localStorage` on app start.

#### 4.2 Make Historical Rendering Consistent
- In `loadMessages`, add tool rows only when `showDetails === true`.
- When the checkbox is off, render no tool rows, including after a reload.

#### 4.3 Unify Live and Historical Rendering
- Use a central function `renderMessageWithTools(message, showDetails)`.
- SSE and initial load use the same rule.

#### 4.4 Optional Backend Filtering
- Introduce `/session/{id}/messages?details=true|false` or
  use `SessionDtos.message(..., includeTools)`.
- When `details=false`, the backend sends no `tools`.
- Reduces payload and prevents client-side inconsistency.

#### 4.5 UX Improvement
- Checkbox label: "Show tool details".
- Hint: "Tool details are hidden; enable to see tool calls."
- Optional: separate toggle for "Show tool output".

### Acceptance
- With the checkbox disabled, no tool calls are shown, including after a
  reload.
- With the checkbox enabled, historical and live tool calls are shown.
- The setting survives page reload and session switch.

---

## 5. Prioritized Implementation

1. Frontend persistence of `showDetails`/`showLlm`.
2. `loadMessages` respects `showDetails`.
3. Optional backend `details` flag.
4. Output windowing for `messages`.
5. Tests:
   - Unit: `loadMessages` with/without details.
   - E2E: checkbox off → reload → no tools.
   - E2E: checkbox on → reload → tools visible.

---

## 6. Non-Goals

- No change to backend tool execution.
- No change to the SSE protocol structure.
- No complete UI redesign.

---

## 7. Open Decisions

1. Should `showDetails` be stored globally or per session?
2. Should the output window default to 100, 200, or 500 messages?
3. When `details=false`, should the backend omit tool data entirely or only
   hide it in the frontend?
