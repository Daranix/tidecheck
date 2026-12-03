-- Source of the flagged files, so the UI can open a whole file with its findings marked.
-- Only files with findings are stored; the checkout is deleted once the analysis ends.

create table if not exists code_analysis_file_contents (
    id bigint generated always as identity primary key,
    job_id bigint not null references code_analysis_jobs (id) on delete cascade,
    file_path text not null,
    content text not null,
    truncated boolean not null default false
);

create unique index if not exists code_analysis_file_contents_job_path_idx
    on code_analysis_file_contents (job_id, file_path);
