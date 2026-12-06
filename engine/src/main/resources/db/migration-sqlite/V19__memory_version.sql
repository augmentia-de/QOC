create table if not exists memory_version (
    id integer primary key,
    version integer not null default 0
);

insert into memory_version (id, version) values (1, 0)
on conflict (id) do nothing;
