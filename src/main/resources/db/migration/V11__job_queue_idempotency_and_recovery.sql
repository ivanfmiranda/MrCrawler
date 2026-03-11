alter table job_queue add column if not exists job_key varchar(255) null;

create unique index if not exists ux_job_queue_type_key
    on job_queue(job_type, job_key)
    where job_key is not null;

create index if not exists ix_job_queue_status_timeout
    on job_queue(status, timeout_at);

create index if not exists ix_job_queue_status_heartbeat
    on job_queue(status, heartbeat_at);
