create table images (
    id bigint generated always as identity primary key,
    reference text not null,
    digest text,
    source_type text not null default 'REGISTRY'
        check (source_type in ('REGISTRY', 'ARCHIVE')),
    architecture text not null default 'amd64'
        check (architecture in ('amd64', 'arm64')),
    size_bytes bigint,
    status text not null default 'ACTIVE'
        check (status in ('ACTIVE', 'DELETED')),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint images_reference_key unique (reference)
);

create index images_status_created_idx on images (status, created_at desc);

create table repositories (
    id bigint generated always as identity primary key,
    name text not null,
    url text not null,
    repository_type text not null default 'REGISTRY'
        check (repository_type in ('REGISTRY', 'OCI')),
    credentials_encrypted bytea,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint repositories_name_key unique (name)
);

create table schedules (
    id bigint generated always as identity primary key,
    name text not null,
    image_id bigint not null references images (id) on delete cascade,
    cron text not null,
    scanners text[] not null,
    enabled boolean not null default true,
    next_run_at timestamptz,
    last_run_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint schedules_name_key unique (name)
);

create index schedules_image_id_idx on schedules (image_id);
create index schedules_enabled_next_run_idx on schedules (enabled, next_run_at)
    where enabled;

create table scan_jobs (
    id bigint generated always as identity primary key,
    image_id bigint not null references images (id) on delete cascade,
    schedule_id bigint references schedules (id) on delete set null,
    status text not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    scanners text[] not null,
    triggered_by text not null default 'user',
    raw_report bytea,
    error_message text,
    created_at timestamptz not null default now(),
    started_at timestamptz,
    finished_at timestamptz
);

create index scan_jobs_image_id_idx on scan_jobs (image_id);
create index scan_jobs_schedule_id_idx on scan_jobs (schedule_id);
create index scan_jobs_status_created_idx on scan_jobs (status, created_at);

create table findings (
    id bigint generated always as identity primary key,
    scan_job_id bigint not null references scan_jobs (id) on delete cascade,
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
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index findings_scan_job_id_idx on findings (scan_job_id);
create index findings_severity_status_idx on findings (severity, status);
create index findings_vuln_id_idx on findings (vuln_id);
create unique index findings_job_scanner_vuln_component_idx
    on findings (scan_job_id, scanner, vuln_id, component);
