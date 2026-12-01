-- Split the former "repositories" aggregate into container registries and code repositories.

create table code_repositories (
    id bigint generated always as identity primary key,
    name text not null,
    git_url text not null,
    branch text not null default 'main',
    credentials_encrypted bytea,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint code_repositories_name_key unique (name)
);

-- Ids are preserved so existing code analysis jobs keep their repository association.
insert into code_repositories (id, name, git_url, branch, credentials_encrypted, created_at, updated_at)
overriding system value
select id,
       name,
       code_source_url,
       coalesce(nullif(trim(code_source_branch), ''), 'main'),
       code_source_credentials_encrypted,
       created_at,
       updated_at
from repositories
where code_source_url is not null and trim(code_source_url) <> '';

select setval(
    pg_get_serial_sequence('code_repositories', 'id'),
    greatest(coalesce((select max(id) from code_repositories), 0), 1)
);

alter table code_analysis_jobs
    drop constraint code_analysis_jobs_repository_id_fkey;
alter table code_analysis_jobs rename column repository_id to code_repository_id;
alter table code_analysis_jobs
    add constraint code_analysis_jobs_code_repository_id_fkey
    foreign key (code_repository_id) references code_repositories (id) on delete cascade;
alter index code_analysis_jobs_repository_created_idx
    rename to code_analysis_jobs_code_repository_created_idx;

alter table repositories rename to container_registries;
alter table container_registries rename column repository_type to registry_type;
alter table container_registries
    rename constraint repositories_name_key to container_registries_name_key;
alter table container_registries drop column code_source_url;
alter table container_registries drop column code_source_branch;
alter table container_registries drop column code_source_credentials_encrypted;
