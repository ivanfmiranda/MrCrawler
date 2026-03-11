create table if not exists billing_plan (
    plan_id varchar(32) primary key,
    display_name varchar(64) not null,
    monthly_price_cents integer not null,
    requests_per_day integer not null,
    searches_per_day integer not null,
    exports_per_day integer not null,
    max_results_per_request integer not null,
    bytes_out_per_day bigint not null,
    concurrent_requests integer not null,
    requests_per_minute integer not null,
    burst_capacity integer not null,
    export_allowed boolean not null,
    stripe_price_id varchar(128) null,
    enabled boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

insert into billing_plan (
    plan_id, display_name, monthly_price_cents, requests_per_day, searches_per_day, exports_per_day,
    max_results_per_request, bytes_out_per_day, concurrent_requests, requests_per_minute, burst_capacity, export_allowed
) values
    ('free', 'Free', 0, 10000, 8000, 0, 50, 500000000, 2, 30, 60, false),
    ('basic', 'Basic', 4900, 50000, 40000, 200, 100, 2000000000, 4, 90, 180, true),
    ('pro', 'Pro', 14900, 200000, 160000, 1500, 200, 10000000000, 8, 180, 360, true),
    ('enterprise', 'Enterprise', 49900, 1000000, 900000, 20000, 500, 50000000000, 20, 600, 1200, true)
on conflict (plan_id) do update set
    display_name = excluded.display_name,
    monthly_price_cents = excluded.monthly_price_cents,
    requests_per_day = excluded.requests_per_day,
    searches_per_day = excluded.searches_per_day,
    exports_per_day = excluded.exports_per_day,
    max_results_per_request = excluded.max_results_per_request,
    bytes_out_per_day = excluded.bytes_out_per_day,
    concurrent_requests = excluded.concurrent_requests,
    requests_per_minute = excluded.requests_per_minute,
    burst_capacity = excluded.burst_capacity,
    export_allowed = excluded.export_allowed,
    updated_at = now();

create table if not exists billing_customer (
    customer_id uuid primary key,
    owner varchar(255) not null unique,
    plan_id varchar(32) not null references billing_plan(plan_id),
    stripe_customer_id varchar(128) null,
    subscription_status varchar(32) not null default 'active',
    current_period_start timestamptz not null,
    current_period_end timestamptz not null,
    grace_until timestamptz null,
    cancel_at_period_end boolean not null default false,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_billing_customer_plan on billing_customer(plan_id);
create index if not exists ix_billing_customer_status on billing_customer(subscription_status);

alter table api_key add column if not exists customer_id uuid null references billing_customer(customer_id);
alter table api_key add column if not exists plan_id varchar(32) null references billing_plan(plan_id);
alter table api_key add column if not exists bytes_out_per_day bigint not null default 500000000;
alter table api_key add column if not exists concurrent_requests integer not null default 2;

update api_key
set plan_id = coalesce(plan_id, plan)
where plan_id is null;

create index if not exists ix_api_key_customer on api_key(customer_id);
create index if not exists ix_api_key_plan_id on api_key(plan_id);

create table if not exists billing_event (
    id bigserial primary key,
    event_id varchar(128) not null unique,
    provider varchar(32) not null,
    event_type varchar(128) not null,
    payload_json text not null,
    status varchar(32) not null,
    error_message text null,
    received_at timestamptz not null default now(),
    processed_at timestamptz null
);

create index if not exists ix_billing_event_status on billing_event(status, received_at desc);

create table if not exists billing_subscription_change (
    id bigserial primary key,
    customer_id uuid not null references billing_customer(customer_id) on delete cascade,
    old_plan_id varchar(32) null,
    new_plan_id varchar(32) not null,
    apply_mode varchar(32) not null,
    reason varchar(64) null,
    effective_at timestamptz not null,
    created_at timestamptz not null default now()
);

create index if not exists ix_billing_subscription_change_customer
    on billing_subscription_change(customer_id, created_at desc);
