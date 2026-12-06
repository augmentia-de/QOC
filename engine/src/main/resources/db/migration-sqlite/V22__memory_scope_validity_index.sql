-- Scope-first validity index for normal active queries and as-of lookups.
create index if not exists memory_fact_scope_validity_idx
    on memory_fact (scope_tenant, scope_project, scope_owner, valid_to, valid_from);
