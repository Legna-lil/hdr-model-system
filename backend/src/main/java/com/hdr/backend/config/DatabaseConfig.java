package com.hdr.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class DatabaseConfig {

    @Bean
    @DependsOnDatabaseInitialization
    public InitializingBean userDeletionMigration(DataSource source) {
        return () -> UserDeletionMigration.migrate(source);
    }

    @Bean
    @DependsOnDatabaseInitialization
    public InitializingBean recognitionRecordMigration(DataSource source) {
        return () -> {
            RecognitionRecordMigration.migrate(source);
            SequenceRecordMigration.migrate(source);
            RecognitionVerificationMigration.migrate(source);
        };
    }

    @Bean
    @DependsOnDatabaseInitialization
    public InitializingBean initialAdmin(DataSource source,
                                         @Value("${app.initial-admin.username:admin}") String username,
                                         @Value("${app.initial-admin.password:admin123}") String password) {
        return () -> InitialAdminMigration.ensure(source, username, password);
    }

    @Bean
    public DataSource dataSource(@Value("${app.db.path:data/hdr-users.db}") String dbPath) throws IOException {
        Path db = Path.of(dbPath).toAbsolutePath().normalize();
        Path parent = db.getParent();
        if (parent != null) Files.createDirectories(parent);
        String url = "jdbc:sqlite:" + db.toString().replace('\\', '/');
        SQLiteDataSource dataSource = new SQLiteDataSource();
        SQLiteConfig config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        dataSource.setConfig(config);
        dataSource.setUrl(url);
        return dataSource;
    }
}
