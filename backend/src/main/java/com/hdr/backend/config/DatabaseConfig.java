package com.hdr.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class DatabaseConfig {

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
