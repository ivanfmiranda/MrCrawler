create table if not exists dataset_version_counter (
    dataset_name varchar(255) primary key,
    last_version integer not null
);

create table if not exists crawl_run (
    run_id uuid primary key,
    dataset_name varchar(255) not null,
    dataset_version integer not null,
    request_json text not null,
    status varchar(32) not null,
    started_at timestamptz not null,
    finished_at timestamptz null,
    output_path text null,
    pages_fetched integer not null default 0,
    chunks_written integer not null default 0,
    error text null,
    stats_json text null
);

create unique index if not exists ux_crawl_run_dataset_version
    on crawl_run(dataset_name, dataset_version);

create table if not exists crawl_page (
    id bigserial primary key,
    run_id uuid not null references crawl_run(run_id) on delete cascade,
    url text not null,
    fetch_status integer not null,
    fetch_ok boolean not null,
    latency_ms bigint not null default 0,
    response_bytes bigint null,
    raw_path text null,
    text_chars integer null,
    content_hash varchar(64) null,
    chunks_written integer not null default 0,
    quality_score double precision null,
    reason_skipped varchar(128) null,
    original_bytes_sha varchar(64) null,
    decoded_text_sha varchar(64) null,
    detected_charset varchar(64) null,
    decode_fallback_used boolean null,
    recorded_at timestamptz not null
);

create index if not exists ix_crawl_page_run_id on crawl_page(run_id);
create index if not exists ix_crawl_page_url on crawl_page(url);
create index if not exists ix_crawl_page_reason on crawl_page(reason_skipped);
