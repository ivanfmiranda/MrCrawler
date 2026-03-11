create table if not exists portal_user_role (
    owner varchar(255) primary key,
    role varchar(32) not null,
    tenant_id uuid null references tenant(tenant_id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_portal_user_role_role on portal_user_role(role);
create index if not exists ix_portal_user_role_tenant on portal_user_role(tenant_id);

create table if not exists source_compliance_snapshot (
    id bigserial primary key,
    run_id uuid not null references crawl_run(run_id) on delete cascade,
    host varchar(255) not null,
    snapshot_type varchar(32) not null,
    source_url text null,
    policy_json text null,
    http_status integer null,
    content_sha256 varchar(64) null,
    content_excerpt text null,
    captured_at timestamptz not null default now()
);

create index if not exists ix_source_compliance_snapshot_run
    on source_compliance_snapshot(run_id, id desc);
create index if not exists ix_source_compliance_snapshot_host
    on source_compliance_snapshot(host, captured_at desc);

create table if not exists billing_fulfillment (
    id bigserial primary key,
    event_id varchar(128) not null unique,
    customer_id uuid null references billing_customer(customer_id),
    owner varchar(255) null,
    tenant_id uuid null references tenant(tenant_id),
    plan_id varchar(32) null references billing_plan(plan_id),
    api_key_id uuid null references api_key(key_id),
    status varchar(32) not null,
    message text null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_billing_fulfillment_status
    on billing_fulfillment(status, updated_at desc);
create index if not exists ix_billing_fulfillment_customer
    on billing_fulfillment(customer_id, updated_at desc);

alter table job_queue add column if not exists dataset_name varchar(255) null;
create index if not exists ix_job_queue_dataset_status
    on job_queue(dataset_name, status, queued_at asc);
