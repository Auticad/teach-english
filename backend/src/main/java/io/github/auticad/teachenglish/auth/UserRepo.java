package io.github.auticad.teachenglish.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class UserRepo {

    public record UserRow(long id, String username, String passwordHash, String role, String displayName,
                          boolean enabled, OffsetDateTime createdAt) {
    }

    private final JdbcClient jdbc;

    public UserRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static UserRow map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new UserRow(rs.getLong("id"), rs.getString("username"), rs.getString("password_hash"),
                rs.getString("role"), rs.getString("display_name"), rs.getBoolean("enabled"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    public Optional<UserRow> findByUsername(String username) {
        return jdbc.sql("SELECT * FROM app_user WHERE LOWER(username) = LOWER(:u)").param("u", username)
                .query(UserRepo::map).optional();
    }

    public Optional<UserRow> findById(long id) {
        return jdbc.sql("SELECT * FROM app_user WHERE id = :id").param("id", id).query(UserRepo::map).optional();
    }

    public List<UserRow> findAll() {
        return jdbc.sql("SELECT * FROM app_user ORDER BY id").query(UserRepo::map).list();
    }

    public long countByRole(String role) {
        return jdbc.sql("SELECT COUNT(*) FROM app_user WHERE role = :r AND enabled = TRUE").param("r", role)
                .query(Long.class).single();
    }

    public long insert(String username, String passwordHash, String role, String displayName) {
        var keys = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO app_user (username, password_hash, role, display_name) VALUES (:u, :p, :r, :d)")
                .param("u", username).param("p", passwordHash).param("r", role).param("d", displayName)
                .update(keys, "id");
        long id = keys.getKey().longValue();
        jdbc.sql("INSERT INTO learner_profile (user_id) VALUES (:id)").param("id", id).update();
        return id;
    }

    public void setEnabled(long id, boolean enabled) {
        jdbc.sql("UPDATE app_user SET enabled = :e WHERE id = :id").param("e", enabled).param("id", id).update();
    }

    public void setPassword(long id, String passwordHash) {
        jdbc.sql("UPDATE app_user SET password_hash = :p WHERE id = :id").param("p", passwordHash).param("id", id)
                .update();
    }
}
