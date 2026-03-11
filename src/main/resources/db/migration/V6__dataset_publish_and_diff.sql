alter table dataset add column if not exists latest_published_version integer not null default 0;

alter table dataset_version add column if not exists publish_status varchar(32) not null default 'PUBLISHED';
alter table dataset_version add column if not exists publish_reason text null;
alter table dataset_version add column if not exists published_at timestamptz null;
alter table dataset_version add column if not exists quality_gate_json text null;

create index if not exists ix_dataset_version_publish_status
    on dataset_version(dataset_name, publish_status, dataset_version desc);
