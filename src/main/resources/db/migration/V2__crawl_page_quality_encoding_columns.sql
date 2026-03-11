alter table crawl_page add column if not exists response_bytes bigint null;
alter table crawl_page add column if not exists quality_score double precision null;
alter table crawl_page add column if not exists reason_skipped varchar(128) null;
alter table crawl_page add column if not exists original_bytes_sha varchar(64) null;
alter table crawl_page add column if not exists decoded_text_sha varchar(64) null;
alter table crawl_page add column if not exists detected_charset varchar(64) null;
alter table crawl_page add column if not exists decode_fallback_used boolean null;

create index if not exists ix_crawl_page_reason on crawl_page(reason_skipped);
