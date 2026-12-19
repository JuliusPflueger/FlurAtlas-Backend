create sequence app_user_seq;
create table app_user (
    id bigint primary key default nextval('app_user_seq'),
    username varchar(20) not null,
    email varchar(255) not null unique,
    password_hash varchar(255) not null,
    email_verified boolean not null default false,
    role varchar(255) not null,
    token_version integer not null default 0,
    created_at timestamptz not null,
    updated_at timestamptz not null
);
create unique index app_user_username_ci on app_user (lower(username));
create sequence refresh_token_seq;
create table refresh_token (
    id bigint primary key default nextval('refresh_token_seq'),
    user_id bigint not null references app_user on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    revoked_at timestamptz,
    session_id uuid not null,
    replaced_by_token_hash varchar(64),
    created_at timestamptz not null,
    updated_at timestamptz not null
);
create index refresh_token_user on refresh_token(user_id);
create index refresh_token_session on refresh_token(session_id);
create index refresh_token_expiry on refresh_token(expires_at);

create sequence email_verification_token_seq;
create table email_verification_token (
    id bigint primary key default nextval('email_verification_token_seq'),
    user_id bigint not null references app_user on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    used_at timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null
);
create index email_verification_token_user on email_verification_token(user_id);

create sequence password_reset_token_seq;
create table password_reset_token (
    id bigint primary key default nextval('password_reset_token_seq'),
    user_id bigint not null references app_user on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    used_at timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null
);
create index password_reset_token_user on password_reset_token(user_id);
