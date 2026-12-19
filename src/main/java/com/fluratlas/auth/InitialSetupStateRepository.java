package com.fluratlas.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class InitialSetupStateRepository {
    private final JdbcTemplate jdbc;

    public InitialSetupStateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isComplete() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select completed from app_setup_state where id = 1", Boolean.class));
    }

    public boolean lockAndIsComplete() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select completed from app_setup_state where id = 1 for update", Boolean.class));
    }

    public void complete() {
        jdbc.update("update app_setup_state set completed = true where id = 1");
    }
}
