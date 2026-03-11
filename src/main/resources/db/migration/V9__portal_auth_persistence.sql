create table if not exists portal_magic_link (
    id bigserial primary key,
    token_hash varchar(64) not null unique,
    email varchar(255) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    consumed_at timestamptz null,
    ip varchar(128) null,
    user_agent varchar(512) null
);

create index if not exists ix_portal_magic_link_email on portal_magic_link(email);
create index if not exists ix_portal_magic_link_expires on portal_magic_link(expires_at);
create index if not exists ix_portal_magic_link_consumed on portal_magic_link(consumed_at);

create table if not exists portal_session (
    id bigserial primary key,
    session_hash varchar(64) not null unique,
    csrf_hash varchar(64) not null,
    user_id varchar(255) not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    last_seen_at timestamptz not null,
    ip varchar(128) null,
    user_agent varchar(512) null,
    revoked_at timestamptz null
);

create index if not exists ix_portal_session_user_id on portal_session(user_id);
create index if not exists ix_portal_session_expires on portal_session(expires_at);
create index if not exists ix_portal_session_revoked on portal_session(revoked_at);

create table if not exists portal_auth_attempt (
    id bigserial primary key,
    action varchar(32) not null,
    email varchar(255) null,
    ip varchar(128) null,
    success boolean not null,
    created_at timestamptz not null
);

create index if not exists ix_portal_auth_attempt_action_time
    on portal_auth_attempt(action, created_at desc);
create index if not exists ix_portal_auth_attempt_ip_time
    on portal_auth_attempt(action, ip, created_at desc);
create index if not exists ix_portal_auth_attempt_email_time
    on portal_auth_attempt(action, email, created_at desc);
