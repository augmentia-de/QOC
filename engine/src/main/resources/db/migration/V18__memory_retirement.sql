create table if not exists memory_retirement (
    retirement_id varchar(255) primary key,
    storage_id varchar(1024) not null,
    fact_id varchar(255) not null,
    scope_tenant varchar(255) not null default '',
    scope_project varchar(255) not null default '',
    scope_owner varchar(255) not null default '',
    reason text not null default '',
    superseded_by varchar(255) not null default '',
    retired_at timestamp not null
);

create index if not exists memory_retirement_scope_idx
    on memory_retirement (scope_tenant, scope_project, scope_owner, retired_at);
create index if not exists memory_retirement_fact_idx on memory_retirement (storage_id);
