package com.hdr.backend.config;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Creates the first administrator on an empty database. Existing installations
 * are left untouched so a deployment never overwrites an administrator password.
 */
public final class InitialAdminMigration {
    private InitialAdminMigration() {}

    public static void ensure(DataSource source, String username, String password) {
        String name = username == null ? "" : username.trim();
        String secret = password == null ? "" : password;
        if (!name.matches("[A-Za-z0-9_]{3,32}"))
            throw new IllegalStateException("初始管理员用户名必须为 3–32 位字母、数字或下划线");
        if (secret.isBlank() || secret.length() < 6 || secret.length() > 64
                || secret.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalStateException("初始管理员密码必须为 6–64 位且 UTF-8 编码不超过 72 字节");

        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (hasAdministrator(connection)) {
                    connection.commit();
                    return;
                }
                String hash = new BCryptPasswordEncoder().encode(secret);
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO sys_user (username, password_hash, nickname, role, status, deleted) "
                                + "VALUES (?, ?, '系统管理员', 'ADMIN', 1, 0)")) {
                    insert.setString(1, name);
                    insert.setString(2, hash);
                    insert.executeUpdate();
                } catch (java.sql.SQLException conflict) {
                    // A user with the configured name may already exist without an ADMIN row.
                    try (PreparedStatement promote = connection.prepareStatement(
                            "UPDATE sys_user SET role='ADMIN', status=1, deleted=0, updated_at=CURRENT_TIMESTAMP "
                                    + "WHERE username=? AND deleted=0")) {
                        promote.setString(1, name);
                        if (promote.executeUpdate() != 1) throw conflict;
                    }
                }
                connection.commit();
            } catch (Exception error) {
                connection.rollback();
                throw error;
            }
        } catch (Exception error) {
            throw new IllegalStateException("初始管理员创建失败", error);
        }
    }

    private static boolean hasAdministrator(Connection connection) throws java.sql.SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT 1 FROM sys_user WHERE role='ADMIN' AND deleted=0 LIMIT 1");
             ResultSet rows = query.executeQuery()) {
            return rows.next();
        }
    }
}
