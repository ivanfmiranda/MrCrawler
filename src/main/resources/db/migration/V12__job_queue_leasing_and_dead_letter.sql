alter table job_queue add column if not exists locked_until timestamptz null;

create index if not exists ix_job_queue_status_locked_until
    on job_queue(status, locked_until);

create table if not exists job_dead_letter (
    job_id uuid primary key references job_queue(job_id) on delete cascade,
    job_type varchar(32) not null,
    job_key varchar(255) null,
    tenant_id uuid null references tenant(tenant_id),
    payload_json text not null,
    attempts integer not null,
    max_attempts integer not null,
    last_error text null,
    failed_at timestamptz not null default now(),
    requeue_count integer not null default 0,
    last_requeue_at timestamptz null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_job_dead_letter_failed_at
    on job_dead_letter(failed_at desc);

create index if not exists ix_job_dead_letter_type
    on job_dead_letter(job_type);
