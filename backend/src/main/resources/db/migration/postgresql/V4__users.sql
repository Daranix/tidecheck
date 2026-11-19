-- Operator accounts. Credentials live in the database instead of environment variables so the
-- bootstrap admin can be seeded on startup and its password reset without a redeploy.
create table users (
    id bigint generated always as identity primary key,
    username text not null,
    password_hash text not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint users_username_key unique (username)
);
