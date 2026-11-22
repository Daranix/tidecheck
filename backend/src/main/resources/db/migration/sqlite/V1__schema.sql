-- Consolidated Tidecheck SQLite schema (V1..V7).

create table images (
    id integer primary key autoincrement,
    reference text not null,
    digest text,
    source_type text not null default 'REGISTRY'
        check (source_type in ('REGISTRY', 'ARCHIVE')),
    architecture text not null default 'amd64'
        check (architecture in ('amd64', 'arm64')),
    size_bytes integer,
    status text not null default 'ACTIVE'
        check (status in ('ACTIVE', 'DELETED')),
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp
);

create index images_status_created_idx on images (status, created_at desc);
create unique index idx_images_active_reference
    on images (reference)
    where status = 'ACTIVE';

create table repositories (
    id integer primary key autoincrement,
    name text not null,
    url text not null,
    repository_type text not null default 'GENERIC'
        check (repository_type in (
            'DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA',
            'GENERIC', 'NEXUS3', 'AZURE', 'GAR')),
    credentials_encrypted blob,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    constraint repositories_name_key unique (name)
);

create table schedules (
    id integer primary key autoincrement,
    name text not null,
    image_id integer references images (id) on delete cascade,
    cron text not null,
    scanners text not null,
    enabled integer not null default 1,
    next_run_at timestamp,
    last_run_at timestamp,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    constraint schedules_name_key unique (name)
);

create index schedules_image_id_idx on schedules (image_id);
create index schedules_enabled_next_run_idx on schedules (enabled, next_run_at)
    where enabled = 1;

create table scan_jobs (
    id integer primary key autoincrement,
    image_id integer not null references images (id) on delete cascade,
    schedule_id integer references schedules (id) on delete set null,
    status text not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    scanners text not null,
    triggered_by text not null default 'user',
    raw_report blob,
    error_message text,
    worker_id text,
    created_at timestamp not null default current_timestamp,
    started_at timestamp,
    finished_at timestamp
);

create index scan_jobs_image_id_idx on scan_jobs (image_id);
create index scan_jobs_schedule_id_idx on scan_jobs (schedule_id);
create index scan_jobs_status_created_idx on scan_jobs (status, created_at);
create index idx_scan_jobs_status_id on scan_jobs (status, id);
create index idx_scan_jobs_schedule_id_desc on scan_jobs (schedule_id, id desc);
create index scan_jobs_status_worker_idx on scan_jobs (status, worker_id);

create table findings (
    id integer primary key autoincrement,
    scan_job_id integer not null references scan_jobs (id) on delete cascade,
    scanner text not null
        check (scanner in ('trivy', 'grype', 'syft', 'dockle')),
    vuln_id text not null,
    severity text not null
        check (severity in ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN')),
    component text not null,
    version text,
    detail text,
    status text not null default 'OPEN'
        check (status in ('OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED')),
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp
);

create index findings_scan_job_id_idx on findings (scan_job_id);
create index findings_severity_status_idx on findings (severity, status);
create index findings_vuln_id_idx on findings (vuln_id);
create index idx_findings_status_severity on findings (status, severity);
create unique index findings_job_scanner_vuln_component_idx
    on findings (scan_job_id, scanner, vuln_id, component);

create table users (
    id integer primary key autoincrement,
    username text not null,
    password_hash text,
    email text,
    display_name text,
    role text not null default 'MEMBER'
        check (role in ('ADMIN', 'MEMBER')),
    status text not null default 'ACTIVE'
        check (status in ('ACTIVE', 'DISABLED')),
    session_epoch integer not null default 0,
    last_login_at timestamp,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    constraint users_username_key unique (username)
);

create unique index users_email_key on users (lower(email)) where email is not null;

create table user_identities (
    id integer primary key autoincrement,
    user_id integer not null references users (id) on delete cascade,
    issuer text not null,
    subject text not null,
    email text,
    display_name text,
    created_at timestamp not null default current_timestamp,
    last_login_at timestamp,
    constraint user_identities_issuer_subject_key unique (issuer, subject)
);

create index user_identities_user_id_idx on user_identities (user_id);

create table app_settings (
    setting_key text primary key,
    setting_value text not null,
    updated_at timestamp not null default current_timestamp,
    updated_by text
);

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
