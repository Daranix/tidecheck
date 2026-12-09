-- Normalize the descriptions duplicated across findings into catalog tables.
-- One description per scanner and vulnerability, one message per code rule.
-- SQLite cannot add foreign keys to an existing table; the references are enforced in PostgreSQL.

create table vulnerability_descriptions (
    vuln_id text not null,
    scanner text not null,
    description text,
    primary key (vuln_id, scanner)
);

insert into vulnerability_descriptions (vuln_id, scanner, description)
select vuln_id, scanner, max(detail)
from findings
group by vuln_id, scanner;

alter table findings drop column detail;

create table code_rules (
    rule_id text primary key,
    message text not null
);

insert into code_rules (rule_id, message)
select rule_id, max(message)
from code_analysis_findings
group by rule_id;

alter table code_analysis_findings drop column message;
