create table if not exists provenance_record (
    id bigserial primary key,
    session_id varchar(255) not null,
    assistant_message_id varchar(255) not null,
    context_blocks_json text not null default '{}',
    tool_result_ids_json text not null default '[]',
    sources_json text not null default '{}',
    model_ref varchar(255),
    prompt_hash varchar(255),
    created_at timestamp not null
);

create index if not exists provenance_session_idx on provenance_record (session_id);
create index if not exists provenance_message_idx on provenance_record (session_id, assistant_message_id);
create index if not exists provenance_created_idx on provenance_record (created_at);