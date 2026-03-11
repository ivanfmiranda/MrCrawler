alter table dataset add column if not exists visibility varchar(32) not null default 'private';
alter table dataset add column if not exists license varchar(64) null;
alter table dataset add column if not exists terms_of_use_url text null;
alter table dataset add column if not exists source_attribution text null;

create table if not exists dataset_chunk (
    id bigserial primary key,
    dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade,
    dataset_version integer not null,
    run_id uuid not null references crawl_run(run_id) on delete cascade,
    chunk_id varchar(64) not null,
    url text not null,
    title text null,
    chunk_text text not null,
    terms_json text null,
    chunk_sha varchar(64) not null,
    created_at timestamptz not null default now(),
    unique(dataset_name, dataset_version, chunk_sha)
);

create index if not exists ix_dataset_chunk_dataset_version
    on dataset_chunk(dataset_name, dataset_version, id desc);

create index if not exists ix_dataset_chunk_url
    on dataset_chunk(dataset_name, dataset_version, url);

create index if not exists ix_dataset_chunk_run
    on dataset_chunk(run_id);

create index if not exists ix_dataset_chunk_fts
    on dataset_chunk using gin (to_tsvector('simple', chunk_text));
