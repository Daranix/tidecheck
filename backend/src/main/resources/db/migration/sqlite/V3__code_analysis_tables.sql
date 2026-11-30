create table if not exists code_analysis_jobs (
    id integer primary key autoincrement,
    repository_id integer not null references repositories (id) on delete cascade,
    status text not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    branch text not null,
    commit_hash text,
    error_message text,
    created_at timestamp not null default current_timestamp,
    started_at timestamp,
    finished_at timestamp
);

create index if not exists code_analysis_jobs_repository_created_idx
    on code_analysis_jobs (repository_id, created_at desc, id desc);
create index if not exists code_analysis_jobs_status_created_idx
    on code_analysis_jobs (status, created_at);

create table if not exists code_analysis_findings (
    id integer primary key autoincrement,
    job_id integer not null references code_analysis_jobs (id) on delete cascade,
    rule_id text not null,
    severity text not null
        check (severity in ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN')),
    file_path text not null,
    start_line integer not null,
    end_line integer not null,
    message text not null,
    code_snippet text,
    status text not null default 'OPEN'
        check (status in ('OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED')),
    created_at timestamp not null default current_timestamp
);

create index if not exists code_analysis_findings_job_id_idx
    on code_analysis_findings (job_id);
create index if not exists code_analysis_findings_severity_idx
    on code_analysis_findings (severity);
