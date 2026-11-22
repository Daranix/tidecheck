-- Allow schedules.image_id to be NULL when a schedule targets all active images.
create table schedules_new (
    id integer primary key autoincrement,
    name text not null,
    image_id integer references images (id) on delete cascade,
    cron text not null,
    scanners text not null,
    enabled integer not null default 1,
    next_run_at timestamp,
    last_run_at timestamp,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp,
    constraint schedules_name_key unique (name)
);

insert into schedules_new (id, name, image_id, cron, scanners, enabled, next_run_at, last_run_at, created_at, updated_at)
    select id, name, image_id, cron, scanners, enabled, next_run_at, last_run_at, created_at, updated_at from schedules;

drop table schedules;
alter table schedules_new rename to schedules;

create index schedules_image_id_idx on schedules (image_id);
create index schedules_enabled_next_run_idx on schedules (enabled, next_run_at)
    where enabled = 1;
