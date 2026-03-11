create table if not exists tenant (
    tenant_id uuid primary key,
    slug varchar(64) not null unique,
    name varchar(128) not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists tenant_owner (
    owner varchar(255) primary key,
    tenant_id uuid not null references tenant(tenant_id) on delete cascade,
    created_at timestamptz not null default now()
);

create index if not exists ix_tenant_owner_tenant on tenant_owner(tenant_id);

alter table billing_customer add column if not exists tenant_id uuid null references tenant(tenant_id);
alter table api_key add column if not exists tenant_id uuid null references tenant(tenant_id);

create index if not exists ix_billing_customer_tenant on billing_customer(tenant_id);
create index if not exists ix_api_key_tenant on api_key(tenant_id);

create table if not exists source_registry (
    id bigserial primary key,
    host varchar(255) not null unique,
    source_terms_url text null,
    source_attribution text null,
    tos_url text null,
    allow_crawl boolean not null default false,
    require_robots boolean not null default true,
    legal_basis varchar(64) null,
    takedown_status varchar(32) not null default 'NONE',
    takedown_requested_at timestamptz null,
    takedown_resolved_at timestamptz null,
    notes text null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_source_registry_allow on source_registry(allow_crawl);
create index if not exists ix_source_registry_takedown on source_registry(takedown_status);

create table if not exists job_queue (
    job_id uuid primary key,
    job_type varchar(32) not null,
    tenant_id uuid null references tenant(tenant_id),
    status varchar(32) not null,
    payload_json text not null,
    result_json text null,
    error text null,
    max_attempts integer not null default 3,
    attempts integer not null default 0,
    created_at timestamptz not null default now(),
    queued_at timestamptz not null default now(),
    started_at timestamptz null,
    timeout_at timestamptz null,
    heartbeat_at timestamptz null,
    finished_at timestamptz null,
    worker_id varchar(128) null
);

create index if not exists ix_job_queue_status_queued_at on job_queue(status, queued_at asc);
create index if not exists ix_job_queue_type_status on job_queue(job_type, status);
create index if not exists ix_job_queue_tenant_status on job_queue(tenant_id, status);
