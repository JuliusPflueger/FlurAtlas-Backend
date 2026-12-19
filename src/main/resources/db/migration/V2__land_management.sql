create sequence land_marking_seq;
create table land_marking (
    id bigint primary key default nextval('land_marking_seq'),
    user_id bigint not null references app_user on delete cascade,
    feature_type varchar(255) not null,
    source varchar(40) not null,
    source_feature_id varchar(120) not null,
    reference_year integer,
    area_square_meters numeric(16,4) check (area_square_meters >= 0),
    metadata jsonb not null,
    geometry_snapshot jsonb not null,
    status varchar(255) not null check (status in ('OWNED', 'LEASED', 'INTERESTED')),
    note varchar(4000) not null,
    version bigint not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    check ((feature_type = 'CADASTRAL_PARCEL' and reference_year is null) or
           (feature_type = 'AGRICULTURAL_FIELD' and reference_year is not null and reference_year between 2000 and 2100))
);
create unique index land_marking_user_feature on land_marking(user_id, feature_type, source, source_feature_id, coalesce(reference_year, 0));
create index land_marking_user_updated on land_marking(user_id, updated_at desc);
create table map_preferences (
    user_id bigint primary key references app_user on delete cascade,
    longitude double precision not null,
    latitude double precision not null,
    zoom double precision not null,
    base varchar(12) not null,
    parcels boolean not null,
    labels boolean not null,
    fields boolean not null,
    markings boolean not null,
    opacity double precision not null,
    year integer
);
