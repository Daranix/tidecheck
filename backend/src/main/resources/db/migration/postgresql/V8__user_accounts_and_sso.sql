-- Operator accounts gain roles, status, email, revocation and external identities.
-- The bootstrap seeder always creates an ADMIN; rows that already existed were created by
-- operators who had full access, so they keep it.
alter table users add column email text;
alter table users add column role text not null default 'MEMBER';
alter table users add column status text not null default 'ACTIVE';
alter table users add column session_epoch integer not null default 0;
alter table users add column last_login_at timestamptz;
alter table users alter column password_hash drop not null;

alter table users add constraint users_role_check check (role in ('ADMIN', 'MEMBER'));
alter table users add constraint users_status_check check (status in ('ACTIVE', 'DISABLED'));

update users set role = 'ADMIN';

create unique index users_email_key on users (lower(email)) where email is not null;

-- One external identity per (issuer, subject). A user may keep a local password and several
-- provider links; only the configured issuer is ever trusted by the application.
create table user_identities (
    id bigint generated always as identity primary key,
    user_id bigint not null references users (id) on delete cascade,
    issuer text not null,
    subject text not null,
    email text,
    display_name text,
    created_at timestamptz not null default now(),
    last_login_at timestamptz,
    constraint user_identities_issuer_subject_key unique (issuer, subject)
);

create index user_identities_user_id_idx on user_identities (user_id);
