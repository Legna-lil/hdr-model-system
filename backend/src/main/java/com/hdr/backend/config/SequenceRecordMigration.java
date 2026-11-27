package com.hdr.backend.config;

import javax.sql.DataSource;
import java.sql.SQLException;

/** Additive, idempotent upgrade; existing single-digit rows remain intact. */
public final class SequenceRecordMigration {
    private SequenceRecordMigration() {}
    public static void migrate(DataSource source) throws SQLException {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            boolean exists = false;
            boolean hasSubmissionId = false;
            try (var columns = statement.executeQuery("PRAGMA table_info(recognition_record)")) {
                while (columns.next()) {
                    String name = columns.getString("name");
                    if ("predicted_text".equals(name)) exists = true;
                    if ("submission_id".equals(name)) hasSubmissionId = true;
                }
            }
            if (!exists) statement.execute("ALTER TABLE recognition_record ADD COLUMN predicted_text TEXT NULL");
            if (!hasSubmissionId) statement.execute("ALTER TABLE recognition_record ADD COLUMN submission_id TEXT NULL");
            statement.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_recognition_submission ON recognition_record (user_id, submission_id)");
            record Average(long id, double value) {}
            var updates = new java.util.ArrayList<Average>();
            var mapper = new tools.jackson.databind.ObjectMapper();
            try (var rows = statement.executeQuery("SELECT id,predicted_text,probabilities FROM recognition_record WHERE success=1 AND predicted_text IS NOT NULL AND confidence IS NULL")) {
                while (rows.next()) {
                    try {
                        String text = rows.getString("predicted_text");
                        var digits = mapper.readTree(rows.getString("probabilities"));
                        if (!text.matches("[0-9]{1,8}") || !digits.isArray() || digits.size()!=text.length()) continue;
                        double sum=0; boolean valid=true;
                        for (var digit : digits) {
                            var value=digit.get("confidence");
                            if (value==null || !value.isNumber() || !Double.isFinite(value.doubleValue()) || value.doubleValue()<0 || value.doubleValue()>1) { valid=false; break; }
                            sum+=value.doubleValue();
                        }
                        if (valid) updates.add(new Average(rows.getLong("id"),sum/digits.size()));
                    } catch (RuntimeException ignored) { /* Leave malformed legacy details untouched. */ }
                }
            }
            try (var update=connection.prepareStatement("UPDATE recognition_record SET confidence=? WHERE id=? AND confidence IS NULL")) {
                for (var row : updates) { update.setDouble(1,row.value()); update.setLong(2,row.id()); update.executeUpdate(); }
            }
        }
    }
}
