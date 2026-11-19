-- Align repository_type default with V2 check constraint, allow re-registering soft-deleted
-- image references, and add hot-path query indexes.
alter table repositories alter column repository_type set default 'GENERIC';

alter table images drop constraint if exists images_reference_key;
create unique index if not exists idx_images_active_reference
    on images (reference)
    where status = 'ACTIVE';

create index if not exists idx_findings_status_severity
    on findings (status, severity);

create index if not exists idx_scan_jobs_status_id
    on scan_jobs (status, id);

create index if not exists idx_scan_jobs_schedule_id_desc
    on scan_jobs (schedule_id, id desc);
