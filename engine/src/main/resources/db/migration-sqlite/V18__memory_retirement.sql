create table if not exists memory_retirement (
    retirement_id text primary key,
    storage_id text not null,
    fact_id text not null,
    scope_tenant text not null default '',
    scope_project text not null default '',
    scope_owner text not null default '',
    reason text not null default '',
    superseded_by text not null default '',
    retired_at text not null
);

create index if not exists memory_retirement_scope_idx
    on memory_retirement (scope_tenant, scope_project, scope_owner, retired_at);
create index if not exists memory_retirement_fact_idx on memory_retirement (storage_id);
