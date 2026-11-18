-- Replace the two legacy registry kinds with concrete provider types.
-- GENERIC is the OCI-compatible catch-all, so existing rows keep working.
update repositories set repository_type = 'GENERIC'
 where repository_type in ('REGISTRY', 'OCI');

alter table repositories drop constraint repositories_repository_type_check;

alter table repositories add constraint repositories_repository_type_check
    check (repository_type in (
        'DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA',
        'GENERIC', 'NEXUS3', 'AZURE', 'GAR'));
