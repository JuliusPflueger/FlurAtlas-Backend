package com.fluratlas.marking;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
class LandLabelRepository {
    private final JdbcTemplate jdbc;
    private static final RowMapper<LabelUseCase.Label> MAPPER = (row, index) -> new LabelUseCase.Label(
            row.getLong("id"), LabelUseCase.Kind.valueOf(row.getString("kind")), row.getString("name"), row.getLong("version"));

    List<LabelUseCase.Label> list(long user) {
        return jdbc.query("select id,kind,name,version from land_label where user_id=? order by kind,name,id", MAPPER, user);
    }

    Optional<LabelUseCase.Label> find(long user, long id) {
        return jdbc.query("select id,kind,name,version from land_label where user_id=? and id=?", MAPPER, user, id).stream().findFirst();
    }

    Optional<Long> firstGroup(long user) {
        return jdbc.queryForList("select id from land_label where user_id=? and kind='GROUP' order by id limit 1", Long.class, user).stream().findFirst();
    }

    long insert(long user, LabelUseCase.Kind kind, String name) {
        return jdbc.queryForObject("insert into land_label(user_id,kind,name) values (?,?,?) returning id", Long.class, user, kind.name(), name);
    }

    boolean rename(long user, long id, long version, String name) {
        return jdbc.update("update land_label set name=?,version=version+1 where id=? and user_id=? and version=?", name, id, user, version) == 1;
    }

    void moveGroup(long user, long id, long replacement) {
        jdbc.update("update land_marking set group_id=?,version=version+1,updated_at=now() where user_id=? and group_id=?", replacement, user, id);
    }

    void removeTag(long user, long id) {
        jdbc.update("update land_marking set version=version+1,updated_at=now() where user_id=? and id in (select marking_id from land_marking_tag where tag_id=?)", user, id);
        jdbc.update("delete from land_marking_tag where tag_id=? and marking_id in (select id from land_marking where user_id=?)", id, user);
    }

    void delete(long user, long id) {
        jdbc.update("delete from land_label where id=? and user_id=?", id, user);
    }
}
