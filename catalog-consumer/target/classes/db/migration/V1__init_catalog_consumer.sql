create extension if not exists pgcrypto;

create table if not exists dataset_version (
    id uuid primary key default gen_random_uuid(),
    dataset_name varchar(255) not null,
    dataset_version integer not null,
    mode varchar(32) not null,
    source_path varchar(1024) not null,
    source_hash varchar(128) not null,
    lineage_json text null,
    imported_at timestamptz not null,
    constraint ux_dataset_version_name_ver_mode unique (dataset_name, dataset_version, mode)
);

create index if not exists ix_dataset_version_name_ver on dataset_version(dataset_name, dataset_version);

create table if not exists import_run (
    id uuid primary key default gen_random_uuid(),
    dataset_version_id uuid not null references dataset_version(id) on delete cascade,
    status varchar(32) not null,
    input_path varchar(1024) not null,
    started_at timestamptz not null,
    ended_at timestamptz null,
    lines_read bigint not null default 0,
    records_parsed bigint not null default 0,
    records_rejected bigint not null default 0,
    canonical_parts bigint not null default 0,
    rows_out_all bigint not null default 0,
    rows_out_ready bigint not null default 0,
    report_json text null,
    error_message text null
);

create index if not exists ix_import_run_started_at on import_run(started_at desc);
create index if not exists ix_import_run_status on import_run(status);

create table if not exists raw_record (
    id uuid primary key default gen_random_uuid(),
    import_run_id uuid not null references import_run(id) on delete cascade,
    source_record_id varchar(128) null,
    url varchar(1024) null,
    title varchar(2000) null,
    chunk_preview varchar(2000) null,
    content_type varchar(64) null,
    quality_score double precision null,
    merge_key varchar(512) null,
    normalized_title varchar(1024) null,
    signals_json text null,
    has_useful_code boolean not null default false,
    has_complete_dimensions boolean not null default false,
    created_at timestamptz not null
);

create index if not exists ix_raw_record_import_run on raw_record(import_run_id);
create index if not exists ix_raw_record_merge_key on raw_record(merge_key);

create table if not exists part (
    id varchar(80) primary key,
    canonical_name varchar(2000) not null,
    brand varchar(255) null,
    model varchar(255) null,
    category varchar(255) null,
    global_confidence double precision not null,
    ready_ml boolean not null default false,
    source_count integer not null default 0,
    last_import_run_id uuid not null references import_run(id) on delete restrict,
    created_at timestamptz not null,
    updated_at timestamptz not null
);

create index if not exists ix_part_brand on part(brand);
create index if not exists ix_part_category on part(category);
create index if not exists ix_part_ready_ml on part(ready_ml);
create index if not exists ix_part_name_lower on part(lower(canonical_name));

create table if not exists part_code (
    id varchar(80) primary key,
    part_id varchar(80) not null references part(id) on delete cascade,
    type varchar(64) not null,
    raw_value varchar(255) not null,
    normalized_value varchar(255) not null,
    brand varchar(255) null,
    confidence double precision not null,
    provenance varchar(512) null,
    source_count integer not null default 0,
    created_at timestamptz not null,
    constraint ux_part_code_key unique (part_id, type, normalized_value)
);

create index if not exists ix_part_code_part on part_code(part_id);
create index if not exists ix_part_code_norm_value on part_code(normalized_value);

create table if not exists part_dimension (
    id uuid primary key default gen_random_uuid(),
    part_id varchar(80) not null references part(id) on delete cascade,
    length_mm integer null,
    width_mm integer null,
    height_mm integer null,
    weight_g integer null,
    source varchar(255) null,
    confidence double precision not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    constraint ux_part_dimension_part unique(part_id)
);

create index if not exists ix_part_dimension_part on part_dimension(part_id);

create table if not exists vehicle_compatibility (
    id varchar(80) primary key,
    part_id varchar(80) not null references part(id) on delete cascade,
    make varchar(255) null,
    model varchar(255) null,
    year_start integer null,
    year_end integer null,
    engine varchar(255) null,
    confidence double precision not null,
    created_at timestamptz not null,
    constraint ux_vehicle_comp unique (part_id, make, model, year_start, year_end, engine)
);

create index if not exists ix_vehicle_part on vehicle_compatibility(part_id);
create index if not exists ix_vehicle_lookup on vehicle_compatibility(make, model, year_start, year_end);

create table if not exists source_evidence (
    id uuid primary key default gen_random_uuid(),
    part_id varchar(80) not null references part(id) on delete cascade,
    import_run_id uuid not null references import_run(id) on delete cascade,
    source_record_id varchar(128) null,
    attribute_name varchar(255) not null,
    attribute_value varchar(2000) not null,
    source_url varchar(1024) null,
    provenance varchar(512) null,
    confidence double precision not null,
    created_at timestamptz not null
);

create index if not exists ix_source_evidence_part_attr on source_evidence(part_id, attribute_name);
create index if not exists ix_source_evidence_import_run on source_evidence(import_run_id);

create table if not exists merge_decision (
    id uuid primary key default gen_random_uuid(),
    import_run_id uuid not null references import_run(id) on delete cascade,
    source_record_id varchar(128) null,
    merge_key varchar(512) not null,
    part_id varchar(80) not null references part(id) on delete cascade,
    decision_type varchar(32) not null,
    reason varchar(512) null,
    confidence double precision not null,
    created_at timestamptz not null
);

create index if not exists ix_merge_decision_import_run on merge_decision(import_run_id);
create index if not exists ix_merge_decision_part on merge_decision(part_id);

create table if not exists gate_result (
    id uuid primary key default gen_random_uuid(),
    import_run_id uuid not null references import_run(id) on delete cascade,
    target varchar(64) not null,
    total_parts bigint not null,
    passed_parts bigint not null,
    failed_parts bigint not null,
    complete_dimensions_rate double precision not null,
    useful_code_rate double precision not null,
    product_ready_rate double precision not null,
    top_reasons_json text null,
    samples_json text null,
    created_at timestamptz not null,
    constraint ux_gate_result_import_target unique(import_run_id, target)
);

create index if not exists ix_gate_result_import_run on gate_result(import_run_id);
create index if not exists ix_gate_result_created_at on gate_result(created_at desc);
