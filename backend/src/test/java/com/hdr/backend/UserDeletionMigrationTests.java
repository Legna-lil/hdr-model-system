package com.hdr.backend;

import com.hdr.backend.config.UserDeletionMigration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import static org.assertj.core.api.Assertions.*;

class UserDeletionMigrationTests {
    private SQLiteDataSource legacyDatabase() throws Exception {
        var dataSource = new SQLiteDataSource();
        var config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        dataSource.setConfig(config);
        dataSource.setUrl("jdbc:sqlite:" + Files.createTempFile(Path.of("target"), "legacy-deletion-", ".db").toAbsolutePath());
        String schema = new ClassPathResource("schema.sql").getContentAsString(StandardCharsets.UTF_8)
                .replaceAll("created_by\\s+INTEGER\\s+NULL", "created_by INTEGER NOT NULL");
        try (var connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8))));
            try (var statement = connection.createStatement()) {
                for (String sql : new String[]{
                    "INSERT INTO sys_user(id,username,password_hash) VALUES(1,'active_user','fixture')",
                    "INSERT INTO sys_user(id,username,password_hash,deleted,status) VALUES(80,'legacy_deleted','fixture',1,0)",
                    "INSERT INTO model(id,name,version,architecture,dataset_id,created_by) VALUES(90,'history','1','LENET','MNIST',80)",
                    "INSERT INTO model(id,name,version,architecture,dataset_id,created_by) VALUES(120,'removed','1','LENET','MNIST',1)",
                    "DELETE FROM model WHERE id=120",
                    "UPDATE sys_user SET active_model_id=90 WHERE id=1",
                    "INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,confidence,latency_ms) VALUES(80,90,'WEB',7,0.9,0)",
                    "CREATE INDEX fixture_model_creator ON model(created_by)",
                    "CREATE TRIGGER fixture_model_update AFTER UPDATE ON model BEGIN SELECT 1; END"
                }) statement.execute(sql);
            }
        }
        return dataSource;
    }
    private long number(Connection connection, String sql) throws Exception {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    @Test void migratesReferencesAndLegacyRowsWithoutLosingHistoryOrReusingIds() throws Exception {
        var dataSource = legacyDatabase();
        UserDeletionMigration.migrate(dataSource);
        UserDeletionMigration.migrate(dataSource);
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            assertThat(number(connection, "SELECT count(*) FROM sys_user WHERE id=80")).isZero();
            assertThat(number(connection, "SELECT active_model_id FROM sys_user WHERE id=1")).isEqualTo(90);
            assertThat(number(connection, "SELECT count(*) FROM model WHERE id=90 AND created_by IS NULL")).isEqualTo(1);
            assertThat(number(connection, "SELECT count(*) FROM recognition_record WHERE model_id=90 AND user_id IS NULL")).isEqualTo(1);
            assertThat(number(connection, "SELECT count(*) FROM sqlite_master WHERE name IN ('fixture_model_creator','fixture_model_update')")).isEqualTo(2);
            statement.execute("INSERT INTO sys_user(username,password_hash) VALUES('legacy_deleted','new-fixture')");
            assertThat(number(connection, "SELECT id FROM sys_user WHERE username='legacy_deleted'")).isGreaterThan(80);
            statement.execute("INSERT INTO model(name,version,architecture,dataset_id,created_by) VALUES('new','1','LENET','MNIST',NULL)");
            assertThat(number(connection, "SELECT id FROM model WHERE name='new'")).isGreaterThan(120);
            try (var rows = statement.executeQuery("PRAGMA foreign_key_check")) { assertThat(rows.next()).isFalse(); }
            assertThat(number(connection, "PRAGMA foreign_keys")).isEqualTo(1);
        }
    }

    @Test void invalidExistingReferencesRollBackBothSchemaAndCleanup() throws Exception {
        var dataSource = legacyDatabase();
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=OFF");
            statement.execute("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_digit,confidence,latency_ms) VALUES(9999,90,'WEB',0,0.8,0)");
        }
        assertThatThrownBy(() -> UserDeletionMigration.migrate(dataSource)).isInstanceOf(SQLException.class);
        try (var connection = dataSource.getConnection()) {
            assertThat(number(connection, "SELECT count(*) FROM sys_user WHERE id=80")).isEqualTo(1);
            assertThat(number(connection, "SELECT created_by FROM model WHERE id=90")).isEqualTo(80);
            assertThat(number(connection, "SELECT \"notnull\" FROM pragma_table_info('model') WHERE name='created_by'")).isEqualTo(1);
        }
    }
}
