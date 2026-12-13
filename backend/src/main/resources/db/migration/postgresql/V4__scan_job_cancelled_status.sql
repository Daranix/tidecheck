-- Superseded scans end as CANCELLED, and at most one QUEUED/RUNNING scan may exist
-- per image. Additive: the check is widened, no column or row is removed.

alter table scan_jobs drop constraint scan_jobs_status_check;
alter table scan_jobs add constraint scan_jobs_status_check
    check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'));

-- Reconcile pre-existing duplicates before the unique guard: keep the newest job
-- (UUIDv7 ids are monotonic) and cancel the rest. Their findings are incomplete.
update scan_jobs
set status = 'CANCELLED',
    finished_at = coalesce(finished_at, now()),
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
