create table if not exists api_key (
    key_id uuid primary key,
    key_prefix varchar(32) not null,
    key_hash varchar(64) not null unique,
    name varchar(128) null,
    owner varchar(255) not null,
    plan varchar(32) not null,
    enabled boolean not null default true,
    daily_request_quota integer not null,
    daily_search_quota integer not null,
    daily_export_quota integer not null,
    requests_per_minute integer not null,
    burst_capacity integer not null,
    max_results_per_request integer not null,
    export_allowed boolean not null,
    created_at timestamptz not null default now(),
    rotated_at timestamptz null,
    revoked_at timestamptz null,
    last_used_at timestamptz null
);

create index if not exists ix_api_key_owner on api_key(owner);
create index if not exists ix_api_key_enabled on api_key(enabled);

create table if not exists api_usage_daily (
    id bigserial primary key,
    key_id uuid not null references api_key(key_id) on delete cascade,
    usage_date date not null,
    endpoint_group varchar(32) not null,
    request_count bigint not null default 0,
    bytes_out bigint not null default 0,
    export_request_count bigint not null default 0,
    last_request_at timestamptz not null default now(),
    unique(key_id, usage_date, endpoint_group)
);

create index if not exists ix_api_usage_daily_key_date on api_usage_daily(key_id, usage_date);
