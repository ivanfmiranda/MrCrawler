create table if not exists admin_crawl_config (
    config_id uuid primary key,
    config_name varchar(120) not null unique,
    config_json text not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists ix_admin_crawl_config_updated_at
    on admin_crawl_config(updated_at desc, config_name asc);
