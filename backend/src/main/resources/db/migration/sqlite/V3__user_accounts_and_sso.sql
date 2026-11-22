-- Operator accounts gain roles, status, email, revocation and external identities.
-- SQLite cannot drop the NOT NULL constraint in place, so the table is rebuilt. Rows that
-- already existed were created by operators who had full access, so they become ADMIN.
create table users_new (
    id integer primary key autoincrement,
    username text not null,
    password_hash text,
    email text,
    role text not null default 'MEMBER'
        check (role in ('ADMIN', 'MEMBER')),
    status text not null default 'ACTIVE'
        check (status in ('ACTIVE', 'DISABLED')),
    session_epoch integer not null default 0,
    last_login_at timestamp,
    created_at timestamp not null default current_timestamp,
    updated_at timestamp not null default current_timestamp
);

insert into users_new (id, username, password_hash, created_at, updated_at, role, status, session_epoch)
    select id, username, password_hash, created_at, updated_at, 'ADMIN', 'ACTIVE', 0 from users;

drop table users;
alter table users_new rename to users;

-- The original unique constraint lived on the dropped table; recreate it with the same name.
create unique index users_username_key on users (username);
create unique index users_email_key on users (lower(email)) where email is not null;

-- Created after the rebuild so the foreign key points at the final table.
create table user_identities (
    id integer primary key autoincrement,
    user_id integer not null references users (id) on delete cascade,
    issuer text not null,
    subject text not null,
    email text,
    display_name text,
    created_at timestamp not null default current_timestamp,
    last_login_at timestamp,
    constraint user_identities_issuer_subject_key unique (issuer, subject)
);

create index user_identities_user_id_idx on user_identities (user_id);
