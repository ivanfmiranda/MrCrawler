create table if not exists dataset (
    dataset_name varchar(255) primary key,
    description text null,
    domain varchar(255) null,
    owner varchar(255) null,
    crawl_frequency varchar(64) null,
    last_update timestamptz null,
    latest_version integer not null default 0,
    quality_score double precision null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists dataset_version (
    id bigserial primary key,
    dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade,
    dataset_version integer not null,
    run_id uuid not null unique references crawl_run(run_id) on delete cascade,
    status varchar(32) not null,
    output_path text null,
    pages_fetched integer not null default 0,
    chunks_written integer not null default 0,
    quality_score double precision null,
    started_at timestamptz null,
    finished_at timestamptz null,
    created_at timestamptz not null default now(),
    unique(dataset_name, dataset_version)
);

create index if not exists ix_dataset_version_dataset
    on dataset_version(dataset_name, dataset_version desc);

create index if not exists ix_dataset_version_status
    on dataset_version(status);

create table if not exists dataset_stats (
    id bigserial primary key,
    dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade,
    dataset_version integer not null,
    run_id uuid not null unique references crawl_run(run_id) on delete cascade,
    pages_fetched integer not null default 0,
    chunks_written integer not null default 0,
    quality_score double precision null,
    stats_json text null,
    recorded_at timestamptz not null default now()
);

create index if not exists ix_dataset_stats_dataset
    on dataset_stats(dataset_name, dataset_version desc);
