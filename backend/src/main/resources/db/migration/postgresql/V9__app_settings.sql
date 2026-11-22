-- Closed key/value registry owned by io.tidecheck.settings.SettingsService.
-- Secrets (such as ai.provider.apiKey) are stored here but never serialized by the API.
create table app_settings (
    setting_key varchar(120) primary key,
    setting_value text not null,
    updated_at timestamptz not null default now(),
    updated_by varchar(120)
);
