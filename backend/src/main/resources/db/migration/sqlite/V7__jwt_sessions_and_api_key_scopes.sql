-- Stateless JWT auth: one row per refresh-token family ("session"), keyed by a stable jtid.
create table sessions (
    jtid text primary key,
    user_id integer not null references users (id) on delete cascade,
    current_refresh_hash text not null,
    previous_refresh_hash text,
    created_at timestamp not null default current_timestamp,
    last_seen_at timestamp not null default current_timestamp,
    expires_at timestamp not null,
    revoked_at timestamp,
    constraint sessions_current_refresh_hash_key unique (current_refresh_hash)
);

create index sessions_user_id_idx on sessions (user_id);
create index sessions_expires_at_idx on sessions (expires_at);
create index sessions_previous_refresh_hash_idx on sessions (previous_refresh_hash);

-- API keys become PAT-like: scopes are chosen by the user, and every existing key is retired.
alter table api_keys add column scopes text not null default '';

delete from api_keys;
