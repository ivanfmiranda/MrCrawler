create table if not exists normalization_run (
    normalization_run_id uuid primary key,
    source_run_id uuid null references crawl_run(run_id) on delete set null,
    profile varchar(64) not null,
    extractors_json text null,
    status varchar(32) not null,
    sample_size integer not null default 0,
    input_count integer not null default 0,
    entities_count integer not null default 0,
    relations_count integer not null default 0,
    merges_count integer not null default 0,
    duplicates_skipped integer not null default 0,
    rejected_by_validators integer not null default 0,
    validations_total integer not null default 0,
    average_confidence double precision not null default 0,
    quality_score double precision not null default 0,
    quality_gate_passed boolean not null default false,
    quality_gate_json text null,
    manifest_json text null,
    report_json text null,
    artifact_path text null,
    artifact_sha256 varchar(64) null,
    notes_json text null,
    started_at timestamptz null,
    finished_at timestamptz null,
    created_at timestamptz not null default now()
);

create index if not exists ix_normalization_run_source
    on normalization_run(source_run_id, created_at desc);
create index if not exists ix_normalization_run_status
    on normalization_run(status, created_at desc);
