package com.hdr.backend;

import com.hdr.backend.config.RecognitionRecordMigration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class RecognitionRecordMigrationTests {
    @Test
    void backfillsSequenceMeanAndLeavesInvalidDetailsUntouched() throws Exception {
        var source=legacyDatabase();
        RecognitionRecordMigration.migrate(source);
        try (var connection=source.getConnection(); var statement=connection.createStatement()) {
            statement.execute("INSERT INTO recognition_record(model_id,client_type,predicted_text,probabilities,latency_ms) VALUES(1,'WEB','01','[{\"confidence\":0.6},{\"confidence\":1.0}]',1)");
            statement.execute("INSERT INTO recognition_record(model_id,client_type,predicted_text,probabilities,latency_ms) VALUES(1,'WEB','02','broken-json',1)");
        }
        com.hdr.backend.config.SequenceRecordMigration.migrate(source);
        com.hdr.backend.config.SequenceRecordMigration.migrate(source);
        try (var connection=source.getConnection(); var statement=connection.createStatement()) {
            try (var rows=statement.executeQuery("SELECT confidence FROM recognition_record WHERE predicted_text='01'")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getDouble(1)).isEqualTo(0.8);
            }
            assertThat(number(connection,"SELECT COUNT(*) FROM recognition_record WHERE predicted_text='02' AND confidence IS NULL")).isEqualTo(1);
            assertThat(number(connection,"SELECT COUNT(*) FROM recognition_record WHERE predicted_digit=7 AND confidence=0.9")).isEqualTo(1);
        }
    }
    @Test
    void sequenceUpgradePreservesLegacyRowsAndIsIdempotent() throws Exception {
        var source = legacyDatabase();
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE recognition_record DROP COLUMN predicted_text");
        }
        RecognitionRecordMigration.migrate(source);
        com.hdr.backend.config.SequenceRecordMigration.migrate(source);
        com.hdr.backend.config.SequenceRecordMigration.migrate(source);
        try (var connection = source.getConnection()) {
            assertThat(number(connection,"SELECT COUNT(*) FROM recognition_record WHERE predicted_digit=7 AND predicted_text IS NULL")).isEqualTo(1);
            assertThat(number(connection,"SELECT COUNT(*) FROM pragma_table_info('recognition_record') WHERE name='predicted_text'")).isEqualTo(1);
            assertThat(number(connection,"SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name='idx_user_time'")).isEqualTo(1);
        }
    }

    private SQLiteDataSource legacyDatabase() throws Exception {
        var dataSource = new SQLiteDataSource();
        var config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        dataSource.setConfig(config);
        dataSource.setUrl("jdbc:sqlite:" + Files.createTempFile(Path.of("target"), "legacy-records-", ".db").toAbsolutePath());
        String schema = new ClassPathResource("schema.sql").getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("predicted_digit\\s+INTEGER\\s+NULL", "predicted_digit INTEGER NOT NULL")
                .replaceAll("confidence\\s+NUMERIC\\s+NULL", "confidence NUMERIC NOT NULL");
        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8))));
            try (var statement = connection.createStatement()) {
                statement.execute("INSERT INTO model(id,name,version,architecture,dataset_id) VALUES(1,'LeNet','lenet-mnist-001','LeNet','MNIST')");
                statement.execute("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,confidence,latency_ms,success) VALUES(NULL,1,'WEB',7,0.9,5,1)");
            }
        }
        return dataSource;
    }

    private long number(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    @Test
    void rebuildsToNullableAndPreservesRows() throws Exception {
        var dataSource = legacyDatabase();
        RecognitionRecordMigration.migrate(dataSource);
        RecognitionRecordMigration.migrate(dataSource);
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            assertThat(number(connection, "SELECT COUNT(*) FROM recognition_record WHERE predicted_digit=7 AND confidence=0.9")).isEqualTo(1);
            assertThat(number(connection, "SELECT \"notnull\" FROM pragma_table_info('recognition_record') WHERE name='predicted_digit'")).isZero();
            assertThat(number(connection, "SELECT \"notnull\" FROM pragma_table_info('recognition_record') WHERE name='confidence'")).isZero();
            statement.execute("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,confidence,latency_ms,success,error_code) VALUES(NULL,1,'WEB',NULL,NULL,2,0,'503')");
            try (var rows = statement.executeQuery("PRAGMA foreign_key_check")) { assertThat(rows.next()).isFalse(); }
            assertThat(number(connection, "PRAGMA foreign_keys")).isEqualTo(1);
        }
    }
}
