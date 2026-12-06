-- Memory scope and historical storage key.
-- Existing facts migrate to the global scope (all scope columns empty).

alter table memory_fact add column if not exists scope_tenant varchar(255) not null default '';
alter table memory_fact add column if not exists scope_project varchar(255) not null default '';
alter table memory_fact add column if not exists scope_owner varchar(255) not null default '';
alter table memory_fact add column if not exists storage_id varchar(1024);

update memory_fact
set storage_id = scope_tenant || '|' || scope_project || '|' || scope_owner || '|' || fact_id
where storage_id is null;

alter table memory_fact alter column storage_id set not null;
alter table memory_fact drop constraint if exists memory_fact_pkey;
alter table memory_fact add primary key (storage_id);

create index if not exists memory_fact_scope_idx
    on memory_fact (scope_tenant, scope_project, scope_owner);
create index if not exists memory_fact_scope_entity_idx
    on memory_fact (scope_tenant, scope_project, scope_owner, entity, relation);
create index if not exists memory_fact_fact_id_idx on memory_fact (fact_id);
