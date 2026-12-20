create table land_label (
    id bigserial primary key,
    user_id bigint not null references app_user on delete cascade,
    kind varchar(5) not null check (kind in ('GROUP', 'TAG')),
    name varchar(80) not null check (length(trim(name)) > 0),
    version bigint not null default 0,
    unique (id, user_id),
    unique (id, user_id, kind)
);
create unique index land_label_user_name on land_label(user_id, kind, lower(name));
insert into land_label(user_id, kind, name) select id, 'GROUP', 'Allgemein' from app_user;
alter table land_marking add column display_name varchar(120) not null default '';
alter table land_marking add column group_id bigint;
update land_marking m set group_id = l.id from land_label l where l.user_id=m.user_id and l.kind='GROUP';
alter table land_marking alter column group_id set not null;
alter table land_marking add column group_kind varchar(5) not null default 'GROUP' check (group_kind='GROUP');
alter table land_marking add foreign key (group_id,user_id,group_kind) references land_label(id,user_id,kind);
create index land_marking_group on land_marking(user_id,group_id);
create table land_marking_tag (
    marking_id bigint not null references land_marking on delete cascade,
    tag_id bigint not null references land_label on delete cascade,
    primary key(marking_id,tag_id)
);
create index land_marking_tag_label on land_marking_tag(tag_id);
