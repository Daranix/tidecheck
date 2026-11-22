-- Admin-only API keys for external MCP and REST automation.
create table api_keys (
    id bigint generated always as identity primary key,
    user_id bigint not null references users (id) on delete cascade,
    name text not null,
    key_prefix text not null,
    key_hash text not null,
    expires_at timestamptz,
    last_used_at timestamptz,
    created_at timestamptz not null default now(),
    revoked_at timestamptz,
    constraint api_keys_key_hash_key unique (key_hash)
);

create index api_keys_user_id_idx on api_keys (user_id);
create index api_keys_key_prefix_idx on api_keys (key_prefix);
