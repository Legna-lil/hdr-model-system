package com.hdr.backend.config;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;

/** SQLite table rebuild is required to allow historical models to outlive their creator. */
public final class UserDeletionMigration {
    private UserDeletionMigration() {}

    public static void migrate(DataSource source) throws SQLException {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            // Startup only, on this connection. Foreign-key checks are restored and verified below.
            statement.execute("PRAGMA foreign_keys = OFF");
            connection.setAutoCommit(false);
            try {
                boolean required = false;
                try (var columns = statement.executeQuery("PRAGMA table_info(model)")) {
                    while (columns.next()) if (columns.getString("name").equals("created_by")) required = columns.getInt("notnull") == 1;
                }
                if (required) rebuildModel(connection);
                statement.executeUpdate("UPDATE model SET created_by = NULL WHERE created_by IN (SELECT id FROM sys_user WHERE deleted = 1)");
                statement.executeUpdate("UPDATE recognition_record SET user_id = NULL WHERE user_id IN (SELECT id FROM sys_user WHERE deleted = 1)");
                statement.executeUpdate("DELETE FROM sys_user WHERE deleted = 1");
                try (var violations = statement.executeQuery("PRAGMA foreign_key_check")) {
                    if (violations.next()) throw new SQLException("账号删除迁移发现无效外键，已回滚，请检查数据库引用");
                }
                connection.commit();
            } catch (SQLException | RuntimeException error) {
                connection.rollback();
                throw error;
            } finally {
                connection.setAutoCommit(true);
                statement.execute("PRAGMA foreign_keys = ON");
            }
        }
    }

    private static void rebuildModel(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            String original;
            try (var rows = statement.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='model'")) {
                if (!rows.next()) throw new SQLException("model 表不存在");
                original = rows.getString(1);
            }
            String nullable = original.replaceFirst("(?i)\\bcreated_by\\s+INTEGER\\s+NOT\\s+NULL", "created_by INTEGER NULL");
            if (nullable.equals(original)) throw new SQLException("model.created_by 的旧定义无法安全迁移");
            String replacement = nullable.replaceFirst("(?i)^CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?[\"`\\[]?model[\"`\\]]?", "CREATE TABLE model_account_migration");
            if (replacement.equals(nullable)) throw new SQLException("model 表名无法安全迁移");
            long sequence;
            try (var rows = statement.executeQuery("SELECT max(coalesce((SELECT seq FROM sqlite_sequence WHERE name='model'),0),coalesce(max(id),0)) FROM model")) {
                rows.next(); sequence = rows.getLong(1);
            }
            var extraSchema = new ArrayList<String>();
            try (var rows = statement.executeQuery("SELECT sql FROM sqlite_master WHERE tbl_name='model' AND type IN ('index','trigger') AND sql IS NOT NULL")) {
                while (rows.next()) extraSchema.add(rows.getString(1));
            }
            statement.execute(replacement);
            statement.executeUpdate("INSERT INTO model_account_migration SELECT * FROM model");
            statement.execute("DROP TABLE model");
            statement.execute("ALTER TABLE model_account_migration RENAME TO model");
            statement.executeUpdate("DELETE FROM sqlite_sequence WHERE name='model'");
            try (var insert = connection.prepareStatement("INSERT INTO sqlite_sequence(name,seq) VALUES('model',?)")) {
                insert.setLong(1, sequence); insert.executeUpdate();
            }
            for (String sql : extraSchema) statement.execute(sql);
        }
    }
}
