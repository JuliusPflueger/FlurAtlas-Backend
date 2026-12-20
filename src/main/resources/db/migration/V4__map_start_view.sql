alter table map_preferences
    add column start_longitude double precision,
    add column start_latitude double precision,
    add column start_zoom double precision,
    add constraint map_preferences_start_view_valid check (
        (start_longitude is null and start_latitude is null and start_zoom is null)
        or (start_longitude is not null and start_latitude is not null and start_zoom is not null
            and start_longitude between -180 and 180
            and start_latitude between -85.05 and 85.05
            and start_zoom between 2 and 21)
    );
