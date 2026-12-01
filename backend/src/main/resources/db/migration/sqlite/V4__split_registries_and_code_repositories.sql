-- Split the former "repositories" aggregate into container registries and code repositories.
-- SQLite cannot rename a column that participates in a foreign key, so the code analysis
-- jobs table is rebuilt with the new column and foreign key.

create table code_repositories (
    id integer primary key,
    name text not null,
    git_url text not null,
    branch text not null default 'main',
    credentials_encrypted blob,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    constraint code_repositories_name_key unique (name)
);

-- Ids are preserved so existing code analysis jobs keep their repository association.
insert into code_repositories (id, name, git_url, branch, credentials_encrypted, created_at, updated_at)
select id,
       name,
       code_source_url,
       coalesce(nullif(trim(code_source_branch), ''), 'main'),
       code_source_credentials_encrypted,
       created_at,
       updated_at
from repositories
where code_source_url is not null and trim(code_source_url) <> '';

create table code_analysis_jobs_new (
    id integer primary key autoincrement,
    code_repository_id integer not null references code_repositories (id) on delete cascade,
    status text not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    branch text not null,
    commit_hash text,
    error_message text,
    created_at timestamp not null default current_timestamp,
    started_at timestamp,
    finished_at timestamp
);

insert into code_analysis_jobs_new
    (id, code_repository_id, status, branch, commit_hash, error_message,
     created_at, started_at, finished_at)
select id, repository_id, status, branch, commit_hash, error_message,
       created_at, started_at, finished_at
from code_analysis_jobs;

drop table code_analysis_jobs;
alter table code_analysis_jobs_new rename to code_analysis_jobs;

create index code_analysis_jobs_code_repository_created_idx
    on code_analysis_jobs (code_repository_id, created_at desc, id desc);
create index code_analysis_jobs_status_created_idx
    on code_analysis_jobs (status, created_at);

alter table repositories rename to container_registries;
alter table container_registries rename column repository_type to registry_type;
alter table container_registries drop column code_source_url;
alter table container_registries drop column code_source_branch;
alter table container_registries drop column code_source_credentials_encrypted;
