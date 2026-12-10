-- A scan where at least one scanner failed but another succeeded is COMPLETED
-- with partial = 1, so the UI can show an intermediate "Partial" state.

alter table scan_jobs add column partial integer not null default 0;
