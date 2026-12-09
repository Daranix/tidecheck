-- Replace the triage status of findings with an ignored flag and an optional note.
-- Existing statuses are preserved: IGNORED becomes ignored = true, and any other
-- non-OPEN status is recorded in the note so no information is lost.

alter table findings add column ignored boolean not null default false;
alter table findings add column note text;
update findings set ignored = true where status = 'IGNORED';
update findings set note = 'Migrated triage status: ' || status
    where status in ('TRIAGED', 'RESOLVED');
drop index if exists findings_severity_status_idx;
drop index if exists idx_findings_status_severity;
alter table findings drop column status;
create index findings_ignored_severity_idx on findings (ignored, severity);

alter table code_analysis_findings add column ignored boolean not null default false;
alter table code_analysis_findings add column note text;
update code_analysis_findings set ignored = true where status = 'IGNORED';
update code_analysis_findings set note = 'Migrated triage status: ' || status
    where status in ('TRIAGED', 'RESOLVED');
alter table code_analysis_findings drop column status;
create index code_analysis_findings_ignored_severity_idx
    on code_analysis_findings (ignored, severity);
