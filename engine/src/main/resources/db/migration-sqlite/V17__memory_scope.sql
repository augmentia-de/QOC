-- Memory scope and historical storage key (SQLite table rebuild).
-- Existing facts migrate to the global scope (all scope columns empty).

alter table memory_fact rename to memory_fact_old;

create table memory_fact (
    fact_id text not null,
    scope_tenant text not null default '',
    scope_project text not null default '',
    scope_owner text not null default '',
    storage_id text primary key,
    entity text not null,
    relation text not null,
    value_json text not null,
    event_time text not null,
    valid_from text not null,
    valid_to text,
    provenance_json text not null default '[]',
    confidence real not null default 1.0,
    tier integer not null default 0
);

insert into memory_fact (fact_id, scope_tenant, scope_project, scope_owner, storage_id,
                         entity, relation, value_json, event_time, valid_from, valid_to,
                         provenance_json, confidence, tier)
select fact_id, '', '', '', '|||' || fact_id,
       entity, relation, value_json, event_time, valid_from, valid_to,
       provenance_json, confidence, tier
from memory_fact_old;

drop table memory_fact_old;

create index if not exists memory_fact_entity_idx on memory_fact (entity);
create index if not exists memory_fact_entity_relation_idx on memory_fact (entity, relation);
create index if not exists memory_fact_validity_idx on memory_fact (valid_from, valid_to);
create index if not exists memory_fact_event_time_idx on memory_fact (event_time);
create index if not exists memory_fact_scope_idx
    on memory_fact (scope_tenant, scope_project, scope_owner);
create index if not exists memory_fact_scope_entity_idx
    on memory_fact (scope_tenant, scope_project, scope_owner, entity, relation);
create index if not exists memory_fact_fact_id_idx on memory_fact (fact_id);
