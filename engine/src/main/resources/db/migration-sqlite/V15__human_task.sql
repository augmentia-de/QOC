-- Durable workflow HITL tasks.

create table human_task (
  id           text primary key,
  run_id       text    not null,
  session_id   text    not null,
  workflow_id  text    not null,
  node_id      text    not null,
  title        text,
  assignee     text,
  status       text    not null,
  created_at   integer not null,
  deadline_at  integer,
  decision     text,
  feedback     text,
  channel      text,
  decided_at   integer
);

create index human_task_open
  on human_task (status, run_id, node_id);
