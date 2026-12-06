-- Durable A2A task ownership across restarts and instances.

create table a2a_task_owner (
  task_id    text primary key,
  owner_id   text    not null,
  created_at text    not null default (datetime('now'))
);

create index a2a_task_owner_owner
  on a2a_task_owner (owner_id, created_at);
