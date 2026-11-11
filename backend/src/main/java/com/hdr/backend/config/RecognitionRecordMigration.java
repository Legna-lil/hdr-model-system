package com.hdr.backend.config;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;

/** SQLite table rebuild to allow failed recognition rows to omit digit and confidence. */
public final class RecognitionRecordMigration {
    private RecognitionRecordMigration() {}

    public static void migrate(DataSource source) throws SQLException {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = OFF");
            connection.setAutoCommit(false);
            try {
                boolean required = false;
                try (var columns = statement.executeQuery("PRAGMA table_info(recognition_record)")) {
                    while (columns.next()) {
                        String name = columns.getString("name");
                        if ((name.equals("predicted_digit") || name.equals("confidence")) && columns.getInt("notnull") == 1)
                            required = true;
                    }
                }
                if (required) rebuildRecognitionRecord(connection);
                try (var violations = statement.executeQuery("PRAGMA foreign_key_check")) {
                    if (violations.next()) throw new SQLException("识别记录迁移发现无效外键，已回滚，请检查数据库引用");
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

    private static void rebuildRecognitionRecord(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            String original;
            try (var rows = statement.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='recognition_record'")) {
                if (!rows.next()) throw new SQLException("recognition_record 表不存在");
                original = rows.getString(1);
            }
            String nullable = original
                    .replaceFirst("(?i)\\bpredicted_digit\\s+INTEGER\\s+NOT\\s+NULL", "predicted_digit INTEGER NULL")
                    .replaceFirst("(?i)\\bconfidence\\s+NUMERIC\\s+NOT\\s+NULL", "confidence NUMERIC NULL");
            if (nullable.equals(original)) throw new SQLException("recognition_record 的旧定义无法安全迁移");
            String replacement = nullable.replaceFirst("(?i)^CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?[\"`\\[]?recognition_record[\"`\\]]?", "CREATE TABLE recognition_record_migration");
            if (replacement.equals(nullable)) throw new SQLException("recognition_record 表名无法安全迁移");
            long sequence;
            try (var rows = statement.executeQuery("SELECT max(coalesce((SELECT seq FROM sqlite_sequence WHERE name='recognition_record'),0),coalesce(max(id),0)) FROM recognition_record")) {
                rows.next(); sequence = rows.getLong(1);
            }
            var extraSchema = new ArrayList<String>();
            try (var rows = statement.executeQuery("SELECT sql FROM sqlite_master WHERE tbl_name='recognition_record' AND type IN ('index','trigger') AND sql IS NOT NULL")) {
                while (rows.next()) extraSchema.add(rows.getString(1));
            }
            statement.execute(replacement);
            statement.executeUpdate("INSERT INTO recognition_record_migration SELECT * FROM recognition_record");
            statement.execute("DROP TABLE recognition_record");
            statement.execute("ALTER TABLE recognition_record_migration RENAME TO recognition_record");
            statement.executeUpdate("DELETE FROM sqlite_sequence WHERE name='recognition_record'");
            try (var insert = connection.prepareStatement("INSERT INTO sqlite_sequence(name,seq) VALUES('recognition_record',?)")) {
                insert.setLong(1, sequence); insert.executeUpdate();
            }
            for (String sql : extraSchema) statement.execute(sql);
        }
    }
}
