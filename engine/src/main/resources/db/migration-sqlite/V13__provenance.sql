create table if not exists provenance_record (
    id integer primary key autoincrement,
    session_id text not null,
    assistant_message_id text not null,
    context_blocks_json text not null default '{}',
    tool_result_ids_json text not null default '[]',
    sources_json text not null default '{}',
    model_ref text,
    prompt_hash text,
    created_at text not null
);

create index if not exists provenance_session_idx on provenance_record (session_id);
create index if not exists provenance_message_idx on provenance_record (session_id, assistant_message_id);
create index if not exists provenance_created_idx on provenance_record (created_at);