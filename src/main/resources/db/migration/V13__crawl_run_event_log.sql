create table if not exists crawl_run_event (
    id bigserial primary key,
    run_id uuid not null references crawl_run(run_id) on delete cascade,
    level varchar(16) not null,
    code varchar(64) not null,
    message text not null,
    details_json text null,
    created_at timestamptz not null default now()
);

create index if not exists ix_crawl_run_event_run_id
    on crawl_run_event(run_id, id desc);

create index if not exists ix_crawl_run_event_created_at
    on crawl_run_event(created_at desc);
