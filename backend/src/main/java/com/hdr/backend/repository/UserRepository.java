package com.hdr.backend.repository;

import com.hdr.backend.dto.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

@Repository
public class UserRepository {

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record UserAuth(long id, String username, String nickname, String role, int status, String passwordHash, int deleted) {}

    public List<User> findAll(String search) {
        return jdbc.query(
                "SELECT id, username, nickname, role, status, created_at FROM sys_user WHERE deleted = 0 AND lower(username) LIKE lower(?) ORDER BY id",
                (rs, rowNum) -> new User(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("nickname"),
                        rs.getString("role"),
                        rs.getInt("status"),
                        rs.getString("created_at")),
                "%" + search + "%");
    }

    public UserAuth findByUsernameForAuth(String username) {
        List<UserAuth> rows = jdbc.query(
                "SELECT id, username, nickname, role, status, password_hash, deleted FROM sys_user WHERE username = ?",
                (rs, rowNum) -> new UserAuth(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("nickname"),
                        rs.getString("role"),
                        rs.getInt("status"),
                        rs.getString("password_hash"),
                        rs.getInt("deleted")),
                username);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public User insert(String username, String passwordHash, String nickname) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO sys_user (username, password_hash, nickname, role, status, deleted) VALUES (?, ?, ?, 'USER', 1, 0)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, nickname);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) throw new IllegalStateException("注册后未获得用户 ID");
        return jdbc.queryForObject(
                "SELECT id, username, nickname, role, status, created_at FROM sys_user WHERE id = ?",
                (rs, rowNum) -> new User(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("nickname"),
                        rs.getString("role"),
                        rs.getInt("status"),
                        rs.getString("created_at")),
                key.longValue());
    }

    public UserAuth findByIdForAuth(long id) {
        List<UserAuth> rows = jdbc.query(
                "SELECT id, username, nickname, role, status, password_hash, deleted FROM sys_user WHERE id = ?",
                (rs, rowNum) -> new UserAuth(rs.getLong("id"), rs.getString("username"), rs.getString("nickname"),
                        rs.getString("role"), rs.getInt("status"), rs.getString("password_hash"), rs.getInt("deleted")), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public boolean updatePassword(long id, String previousHash, String newHash) {
        return jdbc.update("UPDATE sys_user SET password_hash = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE id = ? AND password_hash = ? AND deleted = 0 AND status = 1", newHash, id, previousHash) == 1;
    }

    public boolean updateNickname(long id, String nickname) {
        return jdbc.update("UPDATE sys_user SET nickname = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE id = ? AND deleted = 0 AND status = 1", nickname, id) == 1;
    }

    @Transactional
    public boolean deactivateSelf(long id, String passwordHash) {
        jdbc.execute("PRAGMA defer_foreign_keys = ON");
        boolean removed = jdbc.update("DELETE FROM sys_user WHERE id = ? AND password_hash = ? AND deleted = 0 AND status = 1", id, passwordHash) == 1;
        if (removed) detachHistory(id);
        return removed;
    }

    @Transactional
    public boolean deactivateOrdinaryUser(long id) {
        jdbc.execute("PRAGMA defer_foreign_keys = ON");
        boolean removed = jdbc.update("DELETE FROM sys_user WHERE id = ? AND role = 'USER' AND deleted = 0", id) == 1;
        if (removed) detachHistory(id);
        return removed;
    }

    private void detachHistory(long id) {
        jdbc.update("UPDATE model SET created_by = NULL WHERE created_by = ?", id);
        jdbc.update("UPDATE recognition_record SET user_id = NULL WHERE user_id = ?", id);
    }
}
