package com.fluratlas.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/preferences")
class PreferencesController {
    private final CurrentUserService currentUser;
    private final JdbcClient jdbc;

    PreferencesController(CurrentUserService currentUser, JdbcClient jdbc) {
        this.currentUser = currentUser;
        this.jdbc = jdbc;
    }

    enum BaseMap { AERIAL, SATELLITE, STREET }

    record Preferences(@NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
                       @NotNull @DecimalMin("-85.05") @DecimalMax("85.05") Double latitude,
                       @NotNull @DecimalMin("2") @DecimalMax("21") Double zoom,
                       @NotNull BaseMap base, boolean parcels, boolean labels, boolean fields, boolean markings,
                       @NotNull @DecimalMin("0") @DecimalMax("1") Double opacity,
                       @Min(2000) @Max(2100) Integer year,
                       @DecimalMin("-180") @DecimalMax("180") Double startLongitude,
                       @DecimalMin("-85.05") @DecimalMax("85.05") Double startLatitude,
                       @DecimalMin("2") @DecimalMax("21") Double startZoom) {
        @AssertTrue
        public boolean isStartViewComplete() {
            return (startLongitude == null && startLatitude == null && startZoom == null)
                    || (startLongitude != null && startLatitude != null && startZoom != null);
        }
    }

    @GetMapping
    Preferences get() {
        return jdbc.sql("select * from map_preferences where user_id = ?")
                .param(currentUser.getCurrentUser().getId()).query(Preferences.class).optional().orElse(null);
    }

    @PutMapping
    Preferences update(@Valid @RequestBody Preferences p) {
        jdbc.sql("""
                insert into map_preferences(user_id, longitude, latitude, zoom, base, parcels, labels, fields, markings, opacity, year,
                                            start_longitude, start_latitude, start_zoom)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict(user_id) do update set longitude=excluded.longitude, latitude=excluded.latitude, zoom=excluded.zoom,
                base=excluded.base, parcels=excluded.parcels, labels=excluded.labels, fields=excluded.fields,
                markings=excluded.markings, opacity=excluded.opacity, year=excluded.year,
                start_longitude=excluded.start_longitude, start_latitude=excluded.start_latitude, start_zoom=excluded.start_zoom
                """).param(currentUser.getCurrentUser().getId()).param(p.longitude()).param(p.latitude()).param(p.zoom())
                .param(p.base().name()).param(p.parcels()).param(p.labels()).param(p.fields()).param(p.markings())
                .param(p.opacity()).param(p.year()).param(p.startLongitude()).param(p.startLatitude()).param(p.startZoom()).update();
        return p;
    }
}
