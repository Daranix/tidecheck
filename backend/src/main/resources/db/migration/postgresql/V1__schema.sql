-- Consolidated Tidecheck PostgreSQL schema (V1..V12).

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
    updated_at timestamptz not null default now()
);

create index images_status_created_idx on images (status, created_at desc);
create unique index idx_images_active_reference
    on images (reference)
    where status = 'ACTIVE';

create table repositories (
    id bigint generated always as identity primary key,
    name text not null,
    url text not null,
    repository_type text not null default 'GENERIC'
        check (repository_type in (
            'DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA',
            'GENERIC', 'NEXUS3', 'AZURE', 'GAR')),
    credentials_encrypted bytea,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint repositories_name_key unique (name)
);

create table schedules (
    id bigint generated always as identity primary key,
    name text not null,
    image_id bigint references images (id) on delete cascade,
    cron text not null,
    scanners text not null,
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
    scanners text not null,
    triggered_by text not null default 'user',
    raw_report bytea,
    error_message text,
    worker_id text,
    created_at timestamptz not null default now(),
    started_at timestamptz,
    finished_at timestamptz
);

create index scan_jobs_image_id_idx on scan_jobs (image_id);
create index scan_jobs_schedule_id_idx on scan_jobs (schedule_id);
create index scan_jobs_status_created_idx on scan_jobs (status, created_at);
create index idx_scan_jobs_status_id on scan_jobs (status, id);
create index idx_scan_jobs_schedule_id_desc on scan_jobs (schedule_id, id desc);
create index scan_jobs_status_worker_idx on scan_jobs (status, worker_id);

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
create index idx_findings_status_severity on findings (status, severity);
create unique index findings_job_scanner_vuln_component_idx
    on findings (scan_job_id, scanner, vuln_id, component);

create table users (
    id bigint generated always as identity primary key,
    username text not null,
    password_hash text,
    email text,
    display_name text,
    role text not null default 'MEMBER'
        check (role in ('ADMIN', 'MEMBER')),
    status text not null default 'ACTIVE'
        check (status in ('ACTIVE', 'DISABLED')),
    session_epoch integer not null default 0,
    last_login_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint users_username_key unique (username)
);

create unique index users_email_key on users (lower(email)) where email is not null;

create table user_identities (
    id bigint generated always as identity primary key,
    user_id bigint not null references users (id) on delete cascade,
    issuer text not null,
    subject text not null,
    email text,
    display_name text,
    created_at timestamptz not null default now(),
    last_login_at timestamptz,
    constraint user_identities_issuer_subject_key unique (issuer, subject)
);

create index user_identities_user_id_idx on user_identities (user_id);

create table app_settings (
    setting_key varchar(120) primary key,
    setting_value text not null,
    updated_at timestamptz not null default now(),
    updated_by varchar(120)
);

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

-- Quartz JDBC job store (Quartz 2.5, PostgreSQL dialect).
create table qrtz_job_details (
    sched_name text not null,
    job_name text not null,
    job_group text not null,
    description text,
    job_class_name text not null,
    is_durable boolean not null,
    is_nonconcurrent boolean not null,
    is_update_data boolean not null,
    requests_recovery boolean not null,
    job_data bytea,
    primary key (sched_name, job_name, job_group)
);

create table qrtz_triggers (
    sched_name text not null,
    trigger_name text not null,
    trigger_group text not null,
    job_name text not null,
    job_group text not null,
    description text,
    next_fire_time bigint,
    prev_fire_time bigint,
    priority integer,
    trigger_state text not null,
    trigger_type text not null,
    start_time bigint not null,
    end_time bigint,
    calendar_name text,
    misfire_instr smallint,
    job_data bytea,
    primary key (sched_name, trigger_name, trigger_group),
    foreign key (sched_name, job_name, job_group)
        references qrtz_job_details (sched_name, job_name, job_group)
);

create table qrtz_simple_triggers (
    sched_name text not null,
    trigger_name text not null,
    trigger_group text not null,
    repeat_count bigint not null,
    repeat_interval bigint not null,
    times_triggered bigint not null,
    primary key (sched_name, trigger_name, trigger_group),
    foreign key (sched_name, trigger_name, trigger_group)
        references qrtz_triggers (sched_name, trigger_name, trigger_group)
);

create table qrtz_cron_triggers (
    sched_name text not null,
    trigger_name text not null,
    trigger_group text not null,
    cron_expression text not null,
    time_zone_id text,
    primary key (sched_name, trigger_name, trigger_group),
    foreign key (sched_name, trigger_name, trigger_group)
        references qrtz_triggers (sched_name, trigger_name, trigger_group)
);

create table qrtz_simprop_triggers (
    sched_name text not null,
    trigger_name text not null,
    trigger_group text not null,
    str_prop_1 text,
    str_prop_2 text,
    str_prop_3 text,
    int_prop_1 integer,
    int_prop_2 integer,
    long_prop_1 bigint,
    long_prop_2 bigint,
    dec_prop_1 numeric(13, 4),
    dec_prop_2 numeric(13, 4),
    bool_prop_1 boolean,
    bool_prop_2 boolean,
    primary key (sched_name, trigger_name, trigger_group),
    foreign key (sched_name, trigger_name, trigger_group)
        references qrtz_triggers (sched_name, trigger_name, trigger_group)
);

create table qrtz_blob_triggers (
    sched_name text not null,
    trigger_name text not null,
    trigger_group text not null,
    blob_data bytea,
    primary key (sched_name, trigger_name, trigger_group),
    foreign key (sched_name, trigger_name, trigger_group)
        references qrtz_triggers (sched_name, trigger_name, trigger_group)
);

create table qrtz_calendars (
    sched_name text not null,
    calendar_name text not null,
    calendar bytea not null,
    primary key (sched_name, calendar_name)
);

create table qrtz_paused_trigger_grps (
    sched_name text not null,
    trigger_group text not null,
    primary key (sched_name, trigger_group)
);

create table qrtz_fired_triggers (
    sched_name text not null,
    entry_id text not null,
    trigger_name text not null,
    trigger_group text not null,
    instance_name text not null,
    fired_time bigint not null,
    sched_time bigint not null,
    priority integer not null,
    state text not null,
    job_name text,
    job_group text,
    is_nonconcurrent boolean,
    requests_recovery boolean,
    primary key (sched_name, entry_id)
);

create table qrtz_scheduler_state (
    sched_name text not null,
    instance_name text not null,
    last_checkin_time bigint not null,
    checkin_interval bigint not null,
    primary key (sched_name, instance_name)
);

create table qrtz_locks (
    sched_name text not null,
    lock_name text not null,
    primary key (sched_name, lock_name)
);

create index idx_qrtz_j_req_recovery on qrtz_job_details (sched_name, requests_recovery);
create index idx_qrtz_j_grp on qrtz_job_details (sched_name, job_group);

create index idx_qrtz_t_j on qrtz_triggers (sched_name, job_name, job_group);
create index idx_qrtz_t_jg on qrtz_triggers (sched_name, job_group);
create index idx_qrtz_t_c on qrtz_triggers (sched_name, calendar_name);
create index idx_qrtz_t_g on qrtz_triggers (sched_name, trigger_group);
create index idx_qrtz_t_state on qrtz_triggers (sched_name, trigger_state);
create index idx_qrtz_t_n_state on qrtz_triggers (sched_name, trigger_name, trigger_group, trigger_state);
create index idx_qrtz_t_n_g_state on qrtz_triggers (sched_name, trigger_group, trigger_state);
create index idx_qrtz_t_next_fire_time on qrtz_triggers (sched_name, next_fire_time);
create index idx_qrtz_t_nft_st on qrtz_triggers (sched_name, trigger_state, next_fire_time);
create index idx_qrtz_t_nft_misfire on qrtz_triggers (sched_name, misfire_instr, next_fire_time);
create index idx_qrtz_t_nft_st_misfire on qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_state);
create index idx_qrtz_t_nft_st_misfire_grp
    on qrtz_triggers (sched_name, misfire_instr, next_fire_time, trigger_group, trigger_state);

create index idx_qrtz_ft_trig_inst_name on qrtz_fired_triggers (sched_name, instance_name);
create index idx_qrtz_ft_inst_job_req_rcvry
    on qrtz_fired_triggers (sched_name, instance_name, requests_recovery);
create index idx_qrtz_ft_j_g on qrtz_fired_triggers (sched_name, job_name, job_group);
create index idx_qrtz_ft_jg on qrtz_fired_triggers (sched_name, job_group);
create index idx_qrtz_ft_t_g on qrtz_fired_triggers (sched_name, trigger_name, trigger_group);
create index idx_qrtz_ft_tg on qrtz_fired_triggers (sched_name, trigger_group);
