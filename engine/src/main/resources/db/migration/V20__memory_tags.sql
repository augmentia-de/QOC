alter table memory_fact add column if not exists tags_json text not null default '[]';
create index if not exists memory_fact_tags_idx on memory_fact (tags_json);
