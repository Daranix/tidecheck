-- Identity of the node that claimed a RUNNING job. With several nodes sharing the
-- database, startup recovery must never fail a job owned by a live peer.
alter table scan_jobs add column worker_id text;

create index scan_jobs_status_worker_idx on scan_jobs (status, worker_id);
