create table if not exists memory_fact_change (
    change_id text primary key,
    fact_id text not null,
    storage_id text not null,
    scope_tenant text not null default '',
    scope_project text not null default '',
    scope_owner text not null default '',
    entity text not null,
    relation text not null,
    value_json text not null,
    event_time text not null,
    valid_from text not null,
    valid_to text,
    provenance_json text not null default '[]',
    confidence real not null default 1.0,
    tier integer not null default 0,
    tags_json text not null default '[]',
    changed_at text not null
);

create index if not exists memory_fact_change_scope_idx
    on memory_fact_change (scope_tenant, scope_project, scope_owner, changed_at);
