-- Admin-only API keys for external MCP and REST automation.
create table api_keys (
    id integer primary key autoincrement,
    user_id integer not null references users (id) on delete cascade,
    name text not null,
    key_prefix text not null,
    key_hash text not null,
    expires_at timestamp,
    last_used_at timestamp,
    created_at timestamp not null default current_timestamp,
    revoked_at timestamp,
    constraint api_keys_key_hash_key unique (key_hash)
);

create index api_keys_user_id_idx on api_keys (user_id);
create index api_keys_key_prefix_idx on api_keys (key_prefix);
