alter table crawl_run add column if not exists cancel_requested_at timestamptz null;
alter table crawl_run add column if not exists pause_requested_at timestamptz null;
alter table crawl_run add column if not exists stopped_at timestamptz null;

create index if not exists ix_crawl_run_status on crawl_run(status);
