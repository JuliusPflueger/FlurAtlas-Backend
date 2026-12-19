create table app_setup_state (
    id smallint primary key check (id = 1),
    completed boolean not null default false
);
insert into app_setup_state (id, completed) values (1, false);
