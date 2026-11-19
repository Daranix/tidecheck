-- Store scanner lists as comma-separated text so Hibernate uses one portable mapping across PostgreSQL and SQLite.
alter table schedules
    alter column scanners type text using array_to_string(scanners, ',');

alter table scan_jobs
    alter column scanners type text using array_to_string(scanners, ',');
