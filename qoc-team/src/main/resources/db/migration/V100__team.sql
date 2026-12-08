-- Team module schema (PostgreSQL).
-- The team module is optional; these tables are inert while qoc.team.enabled=false.

create table if not exists team (
  id              text primary key,
  project_id      text not null,
  name            text not null,
  description     text,
  lead_agent_id   text not null,
  policy_json     text not null,
  workspace_hint  text,
  created_at      text not null,
  archived_at     text
);

create unique index if not exists team_project_name
  on team (project_id, lower(name)) where archived_at is null;

create table if not exists team_member (
  team_id    text not null references team(id) on delete cascade,
  agent_id   text not null,
  role       text not null default '',
  position   integer not null,
  is_lead    integer not null default 0,
  primary key (team_id, agent_id)
);

-- A team chat and its archive state. No FK to the engine session table: the
-- team module stays removable without touching the engine schema.
create table if not exists team_session (
  session_id  text primary key,
  team_id     text not null references team(id) on delete cascade,
  created_at  text not null,
  archived_at text
);
create index if not exists team_session_by_team on team_session (team_id);

create table if not exists team_creation (
  id              text primary key,
  project_id      text not null,
  idempotency_key text,
  request_sha256  text not null,
  team_id         text not null,
  result_json     text,
  status          text not null check (status in ('pending','applied','undone','failed')),
  undo_until      text,
  created_at      text not null
);

create unique index if not exists team_creation_idem
  on team_creation (project_id, idempotency_key)
  where idempotency_key is not null;

create table if not exists team_delegation (
  id                  text primary key,
  team_id             text not null references team(id) on delete cascade,
  lead_agent_id       text not null,
  specialist_agent_id text not null,
  parent_session_id   text,
  child_session_id    text,
  task                text not null,
  status              text not null check (status in ('queued','running','done','failed','cancelled')),
  result_text         text,
  input_tokens        integer not null default 0,
  output_tokens       integer not null default 0,
  error_code          text,
  created_at          text not null,
  updated_at          text not null
);
create index if not exists team_delegation_by_team on team_delegation (team_id, created_at);

create table if not exists team_hire (
  id               text primary key,
  team_id          text not null references team(id) on delete cascade,
  proposed_by      text not null,
  name             text not null,
  role             text not null,
  instructions     text not null,
  model            text not null,
  tools_json       text not null,
  evidence_json    text not null,
  status           text not null check (status in ('pending','accepted','denied','auto_accepted','undone')),
  created_agent_id text,
  created_at       text not null,
  decided_at       text,
  decided_by       text
);

create table if not exists team_policy_denial (
  team_id     text not null references team(id) on delete cascade,
  role_key    text not null,
  name        text not null,
  denied_at   text not null,
  primary key (team_id, role_key)
);
