-- Relational ownership for workflow and agent specifications.
-- The JSON payload keeps the full definition; owner_id is the indexed
-- authorization column used for list/get filters.

alter table workflow_definition add column owner_id text not null default '';
alter table agent_definition add column owner_id text not null default '';

update workflow_definition
   set owner_id = coalesce(definition ->> 'ownerId', '')
 where owner_id = '';

update agent_definition
   set owner_id = coalesce(agent ->> 'ownerId', '')
 where owner_id = '';

create index workflow_definition_owner_updated
    on workflow_definition (owner_id, updated_at desc);

create index agent_definition_owner_updated
    on agent_definition (owner_id, updated_at desc);
