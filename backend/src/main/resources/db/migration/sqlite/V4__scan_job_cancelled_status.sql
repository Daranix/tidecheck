-- Superseded scans end as CANCELLED, and at most one QUEUED/RUNNING scan may exist
-- per image. SQLite cannot alter a CHECK constraint, so scan_jobs is rebuilt with the
-- documented table-rebuild procedure.
--
-- PRAGMA foreign_keys is executed by Flyway outside the migration transaction (the
-- SQLite parser detects it). With enforcement disabled, dropping the old table does
-- not cascade-delete findings: their foreign key keeps the scan_jobs name and resolves
-- to the recreated table.

pragma foreign_keys = off;

create table scan_jobs_new (
    id text primary key,
    image_id text not null references images (id) on delete cascade,
    schedule_id text references schedules (id) on delete set null,
    status text not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED')),
    scanners text not null,
    triggered_by text not null default 'user',
    raw_report blob,
    error_message text,
    worker_id text,
    created_at timestamp not null default current_timestamp,
    started_at timestamp,
    finished_at timestamp,
    partial integer not null default 0
);

insert into scan_jobs_new (id, image_id, schedule_id, status, scanners, triggered_by,
                           raw_report, error_message, worker_id, created_at, started_at,
                           finished_at, partial)
    select id, image_id, schedule_id, status, scanners, triggered_by,
           raw_report, error_message, worker_id, created_at, started_at,
           finished_at, partial
    from scan_jobs;

drop table scan_jobs;

alter table scan_jobs_new rename to scan_jobs;

create index scan_jobs_image_id_idx on scan_jobs (image_id);
create index scan_jobs_schedule_id_idx on scan_jobs (schedule_id);
create index scan_jobs_status_created_idx on scan_jobs (status, created_at);
create index idx_scan_jobs_status_id on scan_jobs (status, id);
create index idx_scan_jobs_schedule_id_desc on scan_jobs (schedule_id, id desc);
create index scan_jobs_status_worker_idx on scan_jobs (status, worker_id);

-- Reconcile pre-existing duplicates before the unique guard: keep the newest job
-- (UUIDv7 ids are monotonic) and cancel the rest. Their findings are incomplete.
update scan_jobs
set status = 'CANCELLED',
    finished_at = coalesce(finished_at, current_timestamp),
    error_message = coalesce(error_message, 'superseded: duplicate active scan reconciled by migration')
where status in ('QUEUED', 'RUNNING')
  and exists (
      select 1
      from scan_jobs newer
      where newer.image_id = scan_jobs.image_id
        and newer.status in ('QUEUED', 'RUNNING')
        and newer.id > scan_jobs.id
  );

create unique index scan_jobs_one_active_per_image_idx
    on scan_jobs (image_id)
    where status in ('QUEUED', 'RUNNING');

pragma foreign_keys = on;
