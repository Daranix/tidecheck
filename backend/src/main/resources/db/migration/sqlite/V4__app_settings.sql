-- SQLite equivalent of PostgreSQL V9: persisted application settings.
create table app_settings (
    setting_key text primary key,
    setting_value text not null,
    updated_at timestamp not null default current_timestamp,
    updated_by text
);
