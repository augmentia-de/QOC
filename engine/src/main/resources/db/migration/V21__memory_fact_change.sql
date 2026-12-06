create table if not exists memory_fact_change (
    change_id varchar(255) primary key,
    fact_id varchar(255) not null,
    storage_id varchar(1024) not null,
    scope_tenant varchar(255) not null default '',
    scope_project varchar(255) not null default '',
    scope_owner varchar(255) not null default '',
    entity varchar(255) not null,
    relation varchar(255) not null,
    value_json text not null,
    event_time timestamp not null,
    valid_from timestamp not null,
    valid_to timestamp,
    provenance_json text not null default '[]',
    confidence double precision not null default 1.0,
    tier int not null default 0,
    tags_json text not null default '[]',
    changed_at timestamp not null
);

create index if not exists memory_fact_change_scope_idx
    on memory_fact_change (scope_tenant, scope_project, scope_owner, changed_at);
