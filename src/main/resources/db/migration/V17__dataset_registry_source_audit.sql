alter table dataset_version add column if not exists source varchar(32) not null default 'CRAWLER_RUN';
alter table dataset_version add column if not exists source_ref text null;

create index if not exists ix_dataset_version_source
    on dataset_version(source, dataset_name, dataset_version desc);
