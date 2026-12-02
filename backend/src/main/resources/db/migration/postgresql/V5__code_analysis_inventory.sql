-- Source inventory per analysis: the files that were checked out and scanned.

alter table code_analysis_jobs
    add column file_count integer not null default 0;
alter table code_analysis_jobs
    add column line_count bigint not null default 0;

create table if not exists code_analysis_files (
    id bigint generated always as identity primary key,
    job_id bigint not null references code_analysis_jobs (id) on delete cascade,
    file_path text not null,
    language text not null,
    line_count integer not null default 0
);

create index if not exists code_analysis_files_job_id_idx
    on code_analysis_files (job_id, file_path);
