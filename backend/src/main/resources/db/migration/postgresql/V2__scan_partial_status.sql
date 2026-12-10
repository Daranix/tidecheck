-- A scan where at least one scanner failed but another succeeded is COMPLETED
-- with partial = true, so the UI can show an intermediate "Partial" state.

alter table scan_jobs add column partial boolean not null default false;
