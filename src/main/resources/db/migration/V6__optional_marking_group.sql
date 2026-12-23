-- Keep existing assignments; new markings may be saved without a group.
alter table land_marking alter column group_id drop not null;
