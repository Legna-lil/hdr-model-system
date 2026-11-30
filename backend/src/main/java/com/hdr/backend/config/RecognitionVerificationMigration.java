package com.hdr.backend.config;

import javax.sql.DataSource;
import java.sql.SQLException;

/** Additive upgrade for manual result verification; existing rows stay unverified (NULL). */
public final class RecognitionVerificationMigration {
    private RecognitionVerificationMigration() {}

    public static void migrate(DataSource source) throws SQLException {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            boolean hasVerified = false;
            boolean hasVerifiedAt = false;
            try (var columns = statement.executeQuery("PRAGMA table_info(recognition_record)")) {
                while (columns.next()) {
                    String name = columns.getString("name");
                    if ("verified".equals(name)) hasVerified = true;
                    if ("verified_at".equals(name)) hasVerifiedAt = true;
                }
            }
            if (!hasVerified) statement.execute("ALTER TABLE recognition_record ADD COLUMN verified INTEGER NULL");
            if (!hasVerifiedAt) statement.execute("ALTER TABLE recognition_record ADD COLUMN verified_at DATETIME NULL");
            statement.execute("CREATE INDEX IF NOT EXISTS idx_recognition_verified ON recognition_record (verified)");
        }
    }
}
