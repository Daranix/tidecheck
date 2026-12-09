-- Rebuild the two finding tables to add the catalog foreign keys, which SQLite
-- cannot add with ALTER TABLE. Foreign key enforcement is enabled for every
-- connection through the JDBC URL (foreign_keys=on).
--
-- The rebuild follows SQLite's documented procedure. The data is already
-- consistent (the catalogs were backfilled from these very rows in V3), so no
-- orphan row can abort the copy even with enforcement active.

create table findings_rebuilt (
    id text primary key,
    scan_job_id text not null references scan_jobs (id) on delete cascade,
    scanner text not null
        check (scanner in ('trivy', 'grype', 'syft', 'dockle')),
    vuln_id text not null,
    severity text not null
        check (severity in ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN')),
    component text not null,
    version text,
    ignored integer not null default 0,
    note text,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    foreign key (vuln_id, scanner) references vulnerability_descriptions (vuln_id, scanner)
);

insert into findings_rebuilt
    (id, scan_job_id, scanner, vuln_id, severity, component, version, ignored, note, created_at, updated_at)
select id, scan_job_id, scanner, vuln_id, severity, component, version, ignored, note, created_at, updated_at
from findings;

drop table findings;
alter table findings_rebuilt rename to findings;

create index findings_scan_job_id_idx on findings (scan_job_id);
create index findings_vuln_id_idx on findings (vuln_id);
create unique index findings_job_scanner_vuln_component_idx
    on findings (scan_job_id, scanner, vuln_id, component);
create index findings_ignored_severity_idx on findings (ignored, severity);

create table code_analysis_findings_rebuilt (
    id text primary key,
    job_id text not null references code_analysis_jobs (id) on delete cascade,
    rule_id text not null,
    severity text not null
        check (severity in ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN')),
    file_path text not null,
    start_line integer not null,
    end_line integer not null,
    code_snippet text,
    ignored integer not null default 0,
    note text,
    created_at timestamp not null default current_timestamp,
    foreign key (rule_id) references code_rules (rule_id)
);

insert into code_analysis_findings_rebuilt
    (id, job_id, rule_id, severity, file_path, start_line, end_line, code_snippet, ignored, note, created_at)
select id, job_id, rule_id, severity, file_path, start_line, end_line, code_snippet, ignored, note, created_at
from code_analysis_findings;

drop table code_analysis_findings;
alter table code_analysis_findings_rebuilt rename to code_analysis_findings;

create index code_analysis_findings_job_id_idx on code_analysis_findings (job_id);
create index code_analysis_findings_severity_idx on code_analysis_findings (severity);
create index code_analysis_findings_ignored_severity_idx
    on code_analysis_findings (ignored, severity);
